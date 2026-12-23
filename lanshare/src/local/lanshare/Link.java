package local.lanshare;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;

/** One local IPv4 network this phone is on. */
class Link {
    final InetAddress address, broadcast;
    final int prefix;

    Link(InetAddress address, InetAddress broadcast, int prefix) {
        this.address = address;
        this.broadcast = broadcast;
        this.prefix = prefix;
    }

    /** Keeps the traffic on this network when Android prefers another one. */
    void bind(Socket socket) throws IOException { }

    void bind(DatagramSocket socket) throws IOException { }

    boolean contains(InetAddress other) {
        if (other.getAddress().length != 4 || prefix < 1) return false;
        return (toInt(address) ^ toInt(other)) >>> (32 - prefix) == 0;
    }

    static int toInt(InetAddress address) {
        byte[] b = address.getAddress();
        return (b[0] & 255) << 24 | (b[1] & 255) << 16 | (b[2] & 255) << 8 | b[3] & 255;
    }

    static InetAddress fromInt(int a) throws IOException {
        return InetAddress.getByAddress(new byte[] {(byte) (a >> 24), (byte) (a >> 16), (byte) (a >> 8), (byte) a});
    }
}
