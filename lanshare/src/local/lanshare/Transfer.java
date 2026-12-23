package local.lanshare;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The connection behind one request. Runs on its own thread. Nothing is saved before it is accepted. */
final class Transfer {
    /** Something to send. */
    interface Source {
        String name();
        /** Bytes, or -1 if unknown. */
        long size();
        boolean isText();
        InputStream open() throws IOException;
    }

    /** Where received files go. */
    interface Storage {
        Sink create(String name) throws IOException;
    }

    interface Sink {
        OutputStream stream();
        /** Returns where the file is. */
        String commit() throws IOException;
        void abort();
    }

    interface Connector {
        void connect(Transfer transfer) throws IOException;
    }

    interface Gate {
        /** Adds the request to the log. False if this phone does not take it. */
        boolean enter(Request request);
    }

    /** A problem on this phone, not on the network. */
    private static final class LocalException extends IOException {
        LocalException(Exception cause) {
            super(cause.getMessage() == null ? cause.toString() : cause.getMessage(), cause);
        }
    }

    static final int MAX_ITEMS = 500, MAX_TEXT = 1 << 20;
    /** Milliseconds until a request without an answer ends. The host test makes it shorter. */
    static int answerTime = 120000;
    private static final int OFFER = 1, ACCEPT = 2, DECLINE = 3, EXPIRE = 4, BUSY = 5, DATA = 6, END = 7, FINISH = 8, SAVED = 9;
    private static final int BLOCK = 1 << 18, IDLE_TIME = 60000;

    final Request request;
    private final Engine.Host host;
    private Socket socket;
    private boolean cancelled;
    private volatile Boolean answer;

    Transfer(Request request, Engine.Host host) {
        this.request = request;
        this.host = host;
        request.transfer = this;
    }

    void accept() {
        if (answer == null) answer = true;
    }

    /** Declines a request that waits here, or stops a transfer. */
    void cancel() {
        if (request.asking() && answer == null) {
            answer = false;
            return;
        }
        synchronized (this) {
            cancelled = true;
        }
        closeSocket();
    }

    /** Call before connecting, so that cancel also works while connecting. */
    synchronized void attach(Socket socket) throws IOException {
        this.socket = socket;
        if (cancelled) throw new SocketException("Cancelled");
    }

    private void closeSocket() {
        Socket open;
        synchronized (this) {
            open = socket;
        }
        try {
            if (open != null) open.close();
        } catch (IOException ignored) {
            // Nothing left to do with it.
        }
    }

    private void set(Request.State next) {
        request.state = next;
        try {
            host.record(request);
        } catch (IOException | RuntimeException ignored) {
            // The line is still on the screen.
        }
        host.changed();
    }

    private void end(Request.State state) {
        closeSocket();
        set(state);
    }

    private void end(IOException e) {
        boolean stopped;
        synchronized (this) {
            stopped = cancelled;
        }
        boolean lost = e instanceof EOFException || e instanceof SocketException || e instanceof SocketTimeoutException;
        if (stopped || lost && request.asking()) {
            end(Request.State.CANCELLED);
        } else if (lost) {
            end(Request.State.LOST);
        } else {
            request.error = String.valueOf(e.getMessage());
            end(Request.State.FAILED);
        }
    }

    // Sending

    void send(Connector connector, String myName, List<Source> items) {
        try {
            connector.connect(this);
            socket.setSoTimeout(10000);
            Channel channel = new Channel(socket, true);
            byte[] offer = offer(myName, items);
            channel.send(OFFER, offer, offer.length);
            set(Request.State.WAITING);
            // The other phone ends it first.
            socket.setSoTimeout(answerTime + 15000);
            switch (channel.receive()) {
                case ACCEPT: break;
                case DECLINE: end(Request.State.DECLINED); return;
                case EXPIRE: end(Request.State.EXPIRED); return;
                case BUSY: end(Request.State.BUSY); return;
                default: throw new IOException("Expected an answer");
            }
            set(Request.State.RUNNING);
            watch();
            byte[] block = new byte[BLOCK];
            for (Source item : items) {
                try (InputStream in = open(item)) {
                    for (int n; (n = read(in, block)) >= 0; ) {
                        channel.send(DATA, block, n);
                        request.done += n;
                        host.changed();
                    }
                }
                channel.send(END);
                request.finished++;
            }
            channel.send(FINISH);
            socket.setSoTimeout(IDLE_TIME);
            if (channel.receive() != SAVED) throw new IOException("Unexpected reply");
            end(Request.State.DONE);
        } catch (IOException e) {
            end(e);
        }
    }

    /** Fills in what the log shows about these items. */
    static void describe(Request request, List<Source> items) {
        request.count = items.size();
        request.isText = items.size() == 1 && items.get(0).isText();
        request.name = Names.file(items.get(0).name());
        long sum = 0;
        for (Source item : items) sum = sum < 0 || item.size() < 0 ? -1 : sum + item.size();
        request.total = sum;
    }

    private static InputStream open(Source item) throws IOException {
        try {
            return item.open();
        } catch (IOException | RuntimeException e) {
            throw new LocalException(e);
        }
    }

    private static int read(InputStream in, byte[] block) throws IOException {
        try {
            return in.read(block);
        } catch (IOException | RuntimeException e) {
            throw new LocalException(e);
        }
    }

    /** Writes have no timeout of their own, so give up when nothing moves. */
    private void watch() {
        Thread thread = new Thread(() -> {
            long last = -1;
            try {
                while (request.active()) {
                    if (request.done == last) closeSocket();
                    last = request.done;
                    for (int i = 0; i < IDLE_TIME / 1000 && request.active(); i++) Thread.sleep(1000);
                }
            } catch (InterruptedException ignored) {
                // Nobody interrupts this thread.
            }
        }, "watch");
        thread.setDaemon(true);
        thread.start();
    }

    private static byte[] offer(String myName, List<Source> items) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeUTF(Names.display(myName));
        out.writeInt(items.size());
        for (Source item : items) {
            out.writeBoolean(item.isText());
            out.writeUTF(Names.file(item.name()));
            out.writeLong(item.size());
        }
        return bytes.toByteArray();
    }

    // Receiving

    void receive(Gate gate, Storage storage) {
        boolean entered = false;
        try {
            socket.setSoTimeout(10000);
            Channel channel = new Channel(socket, false);
            if (channel.receive() != OFFER) throw new IOException("Expected an offer");
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(channel.body, 0, channel.length));
            String from = Names.display(in.readUTF());
            request.peer = from.isEmpty() ? "Android" : from;
            int items = in.readInt();
            if (items < 1 || items > MAX_ITEMS) throw new IOException("Bad offer");
            boolean[] texts = new boolean[items];
            String[] names = new String[items];
            long sum = 0;
            for (int i = 0; i < items; i++) {
                texts[i] = in.readBoolean();
                names[i] = Names.file(in.readUTF());
                // A text is sent alone, and is the only thing kept in memory.
                if (texts[i] && items > 1) throw new IOException("Bad offer");
                long size = in.readLong();
                sum = sum < 0 || size < 0 || sum + size < 0 ? -1 : sum + size;
            }
            request.count = items;
            request.total = sum;
            request.isText = texts[0];
            request.name = names[0];
            request.state = Request.State.WAITING;
            if (!gate.enter(request)) {
                request.state = Request.State.BUSY;
                channel.send(BUSY);
                closeSocket();
                return;
            }
            entered = true;

            long deadline = System.nanoTime() + answerTime * 1000000L;
            while (answer == null) {
                if (System.nanoTime() > deadline) {
                    channel.send(EXPIRE);
                    end(Request.State.EXPIRED);
                    return;
                }
                if (channel.waiting()) throw new IOException("Expected to wait");
            }
            if (!answer) {
                try {
                    channel.send(DECLINE);
                } catch (IOException ignored) {
                    // Declined here, whether or not the sender hears it.
                }
                end(Request.State.DECLINED);
                return;
            }
            channel.send(ACCEPT);
            set(Request.State.RUNNING);
            socket.setSoTimeout(IDLE_TIME);
            if (request.isText) {
                receiveText(channel);
            } else {
                for (String name : names) {
                    String place = receiveFile(channel, create(storage, name));
                    request.finished++;
                    if (items == 1) request.place = place;
                }
            }
            if (channel.receive() != FINISH) throw new IOException("Expected the end");
            try {
                channel.send(SAVED);
            } catch (IOException ignored) {
                // Everything is saved here, whether or not the sender hears it.
            }
            end(Request.State.DONE);
        } catch (IOException e) {
            if (entered) end(e);
            else closeSocket();
        }
    }

    private static Sink create(Storage storage, String name) throws IOException {
        try {
            return storage.create(name);
        } catch (IOException | RuntimeException e) {
            throw new LocalException(e);
        }
    }

    private void receiveText(Channel channel) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        while (nextBlock(channel)) {
            if (all.size() + channel.length > MAX_TEXT) throw new IOException("Text too long");
            all.write(channel.body, 0, channel.length);
        }
        request.text = new String(all.toByteArray(), StandardCharsets.UTF_8);
        try {
            // The log is the only place a text is kept, so the sender is told after this.
            host.record(request);
        } catch (IOException | RuntimeException e) {
            throw new LocalException(e);
        }
        request.finished++;
    }

    private String receiveFile(Channel channel, Sink sink) throws IOException {
        String place = null;
        try {
            while (nextBlock(channel)) {
                try {
                    sink.stream().write(channel.body, 0, channel.length);
                } catch (IOException e) {
                    throw new LocalException(e);
                }
            }
            try {
                place = sink.commit();
            } catch (IOException | RuntimeException e) {
                throw new LocalException(e);
            }
            return place;
        } finally {
            if (place == null) sink.abort();
        }
    }

    private boolean nextBlock(Channel channel) throws IOException {
        int type = channel.receive();
        if (type == END) return false;
        if (type != DATA) throw new IOException("Expected data");
        request.done += channel.length;
        // The user agreed to the size that was shown.
        if (request.total >= 0 && request.done > request.total) throw new IOException("Larger than announced");
        host.changed();
        return true;
    }
}
