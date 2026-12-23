package local.lanshare;

import java.net.InetAddress;

/** Another phone that answered on the local network. */
final class Peer {
    final long id;
    final String name;
    final InetAddress address;
    final int port;
    final long seen = System.nanoTime();

    Peer(long id, String name, InetAddress address, int port) {
        this.id = id;
        this.name = name;
        this.address = address;
        this.port = port;
    }
}
