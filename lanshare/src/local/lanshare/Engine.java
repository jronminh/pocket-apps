package local.lanshare;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Finds other phones and connects to them while the app is open.
 *
 * Every two seconds it broadcasts a question on UDP port 47820. Phones with the
 * app ready to receive answer with their name and the TCP port for transfers.
 */
final class Engine {
    static final int PORT = 47820;
    private static final int MAGIC = 0x4C534832, ASK = 1, HERE = 2, BYE = 3;
    private static final long PEER_LIFE = 7000000000L;

    interface Host {
        List<Link> links();
        String name();
        Identity identity();
        Transfer.Storage storage();
        /** Something to show has changed. Called on any thread. */
        void changed();
    }

    private final Host host;
    private final InetAddress listen;
    private final long id;
    private final Map<Long, Peer> peers = new ConcurrentHashMap<>();
    /** Connections that have not proved who they are yet. */
    private final Semaphore newcomers = new Semaphore(4);

    private volatile Session session;
    private volatile boolean receiving;
    private Transfer current;

    /** Listen is null for all addresses. The host test uses one address for each side. */
    Engine(Host host, InetAddress listen) {
        this.host = host;
        this.listen = listen;
        id = Channel.id(host.identity().key());
    }

    /** Only a phone that is ready to receive is listed on other phones. */
    void setReceiving(boolean receiving) {
        this.receiving = receiving;
    }

    synchronized void start() throws IOException {
        if (session == null) session = new Session();
    }

    synchronized void stop() {
        if (session != null) session.close();
        session = null;
        peers.clear();
        host.changed();
    }

    List<Peer> peers() {
        List<Peer> list = new ArrayList<>(peers.values());
        list.sort((a, b) -> a.name.equals(b.name) ? Long.compare(a.id, b.id) : a.name.compareToIgnoreCase(b.name));
        return list;
    }

    synchronized Transfer current() {
        return current;
    }

    synchronized void dismiss() {
        if (current != null && !current.active()) current = null;
        host.changed();
    }

    private synchronized boolean enter(Transfer transfer) {
        if (current != null && current.active() || transfer.incoming && (session == null || !receiving)) return false;
        current = transfer;
        return true;
    }

    /** Null if another transfer is active. */
    Transfer send(Peer peer, List<Transfer.Source> items) {
        Transfer transfer = new Transfer(false, host::changed);
        transfer.peer = peer.name;
        if (!enter(transfer)) return null;
        run("send", () -> transfer.send(t -> {
            Link link = linkTo(peer.address);
            if (link == null) throw new java.net.SocketException("No network");
            Socket socket = new Socket();
            t.attach(socket);
            link.bind(socket);
            socket.bind(new InetSocketAddress(link.address, 0));
            socket.connect(new InetSocketAddress(peer.address, peer.port), 8000);
            socket.setTcpNoDelay(true);
        }, host.name(), host.identity(), peer.id, items));
        host.changed();
        return transfer;
    }

    /** Asks every address, for networks that drop broadcasts. At most 254 for each network. */
    void sweep() {
        Session now = session;
        if (now == null) return;
        run("sweep", () -> {
            for (Link link : host.links()) {
                int own = Link.toInt(link.address), mask = -1 << (32 - Math.max(24, Math.min(30, link.prefix)));
                for (int a = (own & mask) + 1; a < (own | ~mask) && now == session; a++) {
                    try {
                        if (a != own) now.tell(ASK, link, Link.fromInt(a));
                        Thread.sleep(4);
                    } catch (IOException | InterruptedException ignored) {
                        // An address without a phone.
                    }
                }
            }
        });
    }

    private Link linkTo(InetAddress address) {
        for (Link link : host.links()) if (link.contains(address)) return link;
        return null;
    }

    private static void run(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }

    /** The open sockets between start and stop. */
    private final class Session {
        private final DatagramSocket udp = new DatagramSocket(null);
        private final ServerSocket tcp = new ServerSocket();

        Session() throws IOException {
            try {
                udp.setReuseAddress(true);
                udp.bind(new InetSocketAddress(listen, PORT));
                tcp.bind(new InetSocketAddress(listen, 0));
            } catch (IOException e) {
                udp.close();
                tcp.close();
                throw e;
            }
            run("listen", this::listen);
            run("accept", this::accept);
            run("ask", this::ask);
        }

        void close() {
            run("bye", () -> {
                for (Link link : host.links()) quietly(BYE, link, link.broadcast);
            });
            udp.close();
            try {
                tcp.close();
            } catch (IOException ignored) {
                // Nothing left to do with it.
            }
        }

        private void ask() {
            while (!udp.isClosed()) {
                for (Link link : host.links()) quietly(ASK, link, link.broadcast);
                long now = System.nanoTime();
                if (peers.values().removeIf(peer -> now - peer.seen > PEER_LIFE)) host.changed();
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }

        private void quietly(int type, Link link, InetAddress to) {
            try {
                tell(type, link, to);
            } catch (IOException ignored) {
                // The network went away. The next round asks again.
            }
        }

        void tell(int type, Link link, InetAddress to) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeByte(type);
            out.writeLong(id);
            // Zero means: only looking for phones.
            out.writeShort(receiving ? tcp.getLocalPort() : 0);
            out.writeUTF(Names.display(host.name()));
            try (DatagramSocket socket = new DatagramSocket(null)) {
                link.bind(socket);
                socket.bind(new InetSocketAddress(link.address, 0));
                socket.setBroadcast(true);
                socket.send(new DatagramPacket(bytes.toByteArray(), bytes.size(), to, PORT));
            }
        }

        private void listen() {
            byte[] buffer = new byte[600];
            while (!udp.isClosed()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    udp.receive(packet);
                    heard(packet);
                } catch (IOException | RuntimeException ignored) {
                    // Closed, or a packet that is not ours.
                }
            }
        }

        private void heard(DatagramPacket packet) throws IOException {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet.getData(), 0, packet.getLength()));
            if (in.readInt() != MAGIC) return;
            int type = in.readByte();
            long from = in.readLong();
            int port = in.readUnsignedShort();
            String name = Names.display(in.readUTF());
            Link link = linkTo(packet.getAddress());
            if (from == id || link == null) return;
            if (type == BYE) {
                if (peers.remove(from) != null) host.changed();
                return;
            }
            if (type == ASK && receiving) quietly(HERE, link, packet.getAddress());
            if (port == 0) {
                if (peers.remove(from) != null) host.changed();
                return;
            }
            if (!peers.containsKey(from) && peers.size() >= 50) return;
            peers.put(from, new Peer(from, name.isEmpty() ? "Android" : name, packet.getAddress(), port));
            if (session != this) peers.clear();
            host.changed();
        }

        private void accept() {
            while (!tcp.isClosed()) {
                try {
                    Socket socket = tcp.accept();
                    // Not from the mobile network or a VPN.
                    if (linkTo(socket.getInetAddress()) == null || !newcomers.tryAcquire()) {
                        socket.close();
                        continue;
                    }
                    socket.setTcpNoDelay(true);
                    Transfer transfer = new Transfer(true, host::changed);
                    transfer.attach(socket);
                    run("receive", () -> receive(transfer));
                } catch (IOException ignored) {
                    // Closed, or the other side left at once.
                }
            }
        }

        private void receive(Transfer transfer) {
            boolean[] waiting = {true};
            try {
                transfer.receive(t -> {
                    newcomers.release();
                    waiting[0] = false;
                    return enter(t);
                }, host.name(), host.identity(), host.storage());
            } finally {
                if (waiting[0]) newcomers.release();
            }
        }
    }
}
