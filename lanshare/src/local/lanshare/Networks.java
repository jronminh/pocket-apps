package local.lanshare;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Finds Wi-Fi, Ethernet and this phone's own hotspot. Never the mobile network or a VPN. */
final class Networks {
    private Networks() { }

    static List<Link> find(Context context) {
        List<Link> links = new ArrayList<>();
        Set<String> known = new HashSet<>();
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities can = manager.getNetworkCapabilities(network);
            LinkProperties properties = manager.getLinkProperties(network);
            if (can == null || properties == null) continue;
            known.add(String.valueOf(properties.getInterfaceName()));
            if (can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !can.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue;
            for (LinkAddress address : properties.getLinkAddresses()) {
                add(links, address.getAddress(), address.getPrefixLength(), network);
            }
        }
        // Android does not list the hotspot as a network.
        try {
            for (NetworkInterface device : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (known.contains(device.getName()) || !device.isUp() || device.isLoopback() || device.isPointToPoint()
                        || device.getName().matches("(v4-)?(rmnet|ccmni|pdp|seth|tun|ppp|ipsec|wwan|clat|dummy).*")) continue;
                for (InterfaceAddress address : device.getInterfaceAddresses()) {
                    if (address.getAddress().isSiteLocalAddress()) {
                        add(links, address.getAddress(), address.getNetworkPrefixLength(), null);
                    }
                }
            }
        } catch (SocketException ignored) {
            // Use the networks found so far.
        }
        return links;
    }

    private static void add(List<Link> links, InetAddress address, int prefix, Network network) {
        if (address.getAddress().length != 4 || prefix < 8 || prefix > 30) return;
        try {
            InetAddress broadcast = Link.fromInt(Link.toInt(address) | -1 >>> prefix);
            links.add(new Link(address, broadcast, prefix) {
                @Override void bind(Socket socket) throws IOException {
                    if (network != null) network.bindSocket(socket);
                }

                @Override void bind(DatagramSocket socket) throws IOException {
                    if (network != null) network.bindSocket(socket);
                }
            });
        } catch (IOException ignored) {
            // Not an IPv4 address.
        }
    }
}
