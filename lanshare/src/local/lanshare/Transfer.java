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
import java.util.Arrays;
import java.util.List;

/** One batch of files or one text, sent or received. Runs on its own thread. */
final class Transfer {
    enum State { CONNECTING, PAIRING, RUNNING, DONE, DECLINED, BUSY, IMPOSTOR, CANCELLED, LOST, FAILED }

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
        void commit() throws IOException;
        void abort();
    }

    /** A problem on this phone, not on the network. */
    private static final class LocalException extends IOException {
        LocalException(Exception cause) {
            super(cause.getMessage() == null ? cause.toString() : cause.getMessage(), cause);
        }
    }

    static final int MAX_ITEMS = 500, MAX_TEXT = 1 << 20;
    private static final int OFFER = 1, ACCEPT = 2, IS_BUSY = 4, DATA = 5, END = 6, FINISH = 7, SAVED = 8,
            ID = 9, KNOWN = 10, CONFIRM = 11, DECLINE = 12;
    private static final int BLOCK = 1 << 18, IDLE_TIME = 60000, PAIR_TIME = 60000;

    final boolean incoming;
    volatile State state = State.CONNECTING;
    volatile String peer = "", code = "", error = "", firstName = "";
    volatile int count, finished;
    /** Total is -1 when a size is unknown. */
    volatile long done, total;
    /** True for one text and no files. */
    volatile boolean isText;
    /** While pairing: a paired phone with another key has this name. */
    volatile boolean nameUsed;
    /** The received text. */
    volatile String text;

    private final Runnable changed;
    private Socket socket;
    private boolean cancelled;
    private Boolean answer;

    Transfer(boolean incoming, Runnable changed) {
        this.incoming = incoming;
        this.changed = changed;
    }

    boolean active() {
        return state.compareTo(State.RUNNING) <= 0;
    }

    /** The answer to the pairing question. */
    void answer(boolean codesMatch) {
        synchronized (this) {
            if (answer == null) answer = codesMatch;
        }
        changed.run();
    }

    private synchronized Boolean answer() {
        return answer;
    }

    /** True while this phone has to answer the pairing question. */
    boolean asking() {
        return state == State.PAIRING && answer() == null;
    }

    void cancel() {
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

    private void set(State next) {
        state = next;
        changed.run();
    }

    private void end(IOException e) {
        boolean stopped;
        synchronized (this) {
            stopped = cancelled;
        }
        closeSocket();
        if (stopped) {
            set(State.CANCELLED);
        } else if (e instanceof LocalException) {
            error = e.getMessage();
            set(State.FAILED);
        } else if (e instanceof EOFException || e instanceof SocketException || e instanceof SocketTimeoutException) {
            set(State.LOST);
        } else {
            error = String.valueOf(e.getMessage());
            set(State.FAILED);
        }
    }

    // Knowing each other

    /** Checks who the other phone is, and pairs if one side does not know the other. False if it ended here. */
    private boolean meet(Channel channel, boolean caller, String myName, Identity me, long expected, Gate gate)
            throws IOException {
        if (caller) introduce(channel, true, myName, me);
        int type = channel.receive();
        if (caller && type == IS_BUSY) return stop(State.BUSY);
        if (type != ID) throw new IOException("Expected an identity");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(channel.body, 0, channel.length));
        String name = Names.display(in.readUTF());
        byte[] key = new byte[in.readUnsignedByte()], signature = new byte[in.readUnsignedByte()];
        in.readFully(key);
        in.readFully(signature);
        channel.verify(key, signature, !caller);
        if (Arrays.equals(key, me.key())) throw new IOException("Same phone");
        if (caller && Channel.id(key) != expected) return stop(State.IMPOSTOR);
        peer = name.isEmpty() ? "Android" : name;
        if (!caller) {
            if (!gate.enter(this)) {
                channel.send(IS_BUSY);
                return stop(State.BUSY);
            }
            introduce(channel, false, myName, me);
        }
        boolean known = me.knows(key);
        channel.send(KNOWN, new byte[] {(byte) (known ? 1 : 0)}, 1);
        if (channel.receive() != KNOWN || channel.length != 1) throw new IOException("Expected an answer");
        if (known && channel.body[0] == 1) return true;

        // Each side that does not know the other asks its user. The other side shows the code to compare.
        code = channel.code;
        nameUsed = !known && me.usesName(peer);
        if (known) answer(true);
        set(State.PAIRING);
        boolean mine = false, theirs = false;
        long deadline = System.nanoTime() + PAIR_TIME * 1000000L;
        while (!mine || !theirs) {
            if (System.nanoTime() > deadline) answer(false);
            Boolean answer = answer();
            if (!mine && answer != null) {
                channel.send(answer ? CONFIRM : DECLINE);
                if (!answer) return stop(State.DECLINED);
                mine = true;
            } else if (channel.waiting()) {
                int reply = channel.receive();
                if (reply == DECLINE) return stop(State.DECLINED);
                if (reply != CONFIRM || theirs) throw new IOException("Expected an answer");
                theirs = true;
            } else if (mine && System.nanoTime() > deadline + 10000000000L) {
                throw new SocketTimeoutException();
            }
        }
        if (!known) me.trust(key, peer);
        set(State.CONNECTING);
        return true;
    }

    private static void introduce(Channel channel, boolean caller, String myName, Identity me) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        byte[] signature = me.sign(channel.proof(caller));
        out.writeUTF(Names.display(myName));
        out.writeByte(me.key().length);
        out.writeByte(signature.length);
        out.write(me.key());
        out.write(signature);
        channel.send(ID, bytes.toByteArray(), bytes.size());
    }

    private boolean stop(State end) {
        closeSocket();
        set(end);
        return false;
    }

    // Sending

    interface Connector {
        void connect(Transfer transfer) throws IOException;
    }

    void send(Connector connector, String myName, Identity me, long expected, List<Source> items) {
        try {
            count = items.size();
            isText = count == 1 && items.get(0).isText();
            firstName = items.get(0).name();
            long sum = 0;
            for (Source item : items) sum = sum < 0 || item.size() < 0 ? -1 : sum + item.size();
            total = sum;
            connector.connect(this);
            socket.setSoTimeout(10000);
            Channel channel = new Channel(socket, true);
            if (!meet(channel, true, myName, me, expected, null)) return;
            byte[] offer = offer(items);
            channel.send(OFFER, offer, offer.length);
            if (channel.receive() != ACCEPT) throw new IOException("Expected an answer");
            set(State.RUNNING);
            watch();
            byte[] block = new byte[BLOCK];
            for (Source item : items) {
                try (InputStream in = open(item)) {
                    for (int n; (n = read(in, block)) >= 0; ) {
                        channel.send(DATA, block, n);
                        done += n;
                        changed.run();
                    }
                }
                channel.send(END);
                finished++;
            }
            channel.send(FINISH);
            socket.setSoTimeout(IDLE_TIME);
            if (channel.receive() != SAVED) throw new IOException("Unexpected reply");
            closeSocket();
            set(State.DONE);
        } catch (IOException e) {
            end(e);
        }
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
                while (active()) {
                    if (done == last) closeSocket();
                    last = done;
                    for (int i = 0; i < IDLE_TIME / 1000 && active(); i++) Thread.sleep(1000);
                }
            } catch (InterruptedException ignored) {
                // Nobody interrupts this thread.
            }
        }, "watch");
        thread.setDaemon(true);
        thread.start();
    }

    private static byte[] offer(List<Source> items) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(items.size());
        for (Source item : items) {
            out.writeBoolean(item.isText());
            out.writeUTF(Names.file(item.name()));
            out.writeLong(item.size());
        }
        return bytes.toByteArray();
    }

    // Receiving

    interface Gate {
        /** Makes this the current transfer. False if another one is active. */
        boolean enter(Transfer transfer);
    }

    void receive(Gate gate, String myName, Identity me, Storage storage) {
        try {
            socket.setSoTimeout(10000);
            Channel channel = new Channel(socket, false);
            if (!meet(channel, false, myName, me, 0, gate)) return;
            if (channel.receive() != OFFER) throw new IOException("Expected an offer");
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(channel.body, 0, channel.length));
            int items = in.readInt();
            if (items < 1 || items > MAX_ITEMS) throw new IOException("Bad offer");
            boolean[] texts = new boolean[items];
            String[] names = new String[items];
            long sum = 0;
            for (int i = 0; i < items; i++) {
                texts[i] = in.readBoolean();
                names[i] = Names.file(in.readUTF());
                long size = in.readLong();
                sum = sum < 0 || size < 0 || sum + size < 0 ? -1 : sum + size;
            }
            count = items;
            total = sum;
            isText = items == 1 && texts[0];
            firstName = names[0];
            channel.send(ACCEPT);
            set(State.RUNNING);
            socket.setSoTimeout(IDLE_TIME);
            for (int i = 0; i < items; i++) {
                if (texts[i]) receiveText(channel);
                else receiveFile(channel, create(storage, names[i]));
                finished++;
            }
            if (channel.receive() != FINISH) throw new IOException("Expected the end");
            try {
                channel.send(SAVED);
            } catch (IOException ignored) {
                // Everything is saved here, whether or not the sender hears it.
            }
            closeSocket();
            set(State.DONE);
        } catch (IOException e) {
            end(e);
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
        text = new String(all.toByteArray(), StandardCharsets.UTF_8);
    }

    private void receiveFile(Channel channel, Sink sink) throws IOException {
        boolean saved = false;
        try {
            while (nextBlock(channel)) {
                try {
                    sink.stream().write(channel.body, 0, channel.length);
                } catch (IOException e) {
                    throw new LocalException(e);
                }
            }
            try {
                sink.commit();
            } catch (IOException | RuntimeException e) {
                throw new LocalException(e);
            }
            saved = true;
        } finally {
            if (!saved) sink.abort();
        }
    }

    private boolean nextBlock(Channel channel) throws IOException {
        int type = channel.receive();
        if (type == END) return false;
        if (type != DATA) throw new IOException("Expected data");
        done += channel.length;
        changed.run();
        return true;
    }
}
