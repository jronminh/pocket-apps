package local.nfcpoc;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.location.LocationManager;
import android.net.NetworkInfo;
import android.net.wifi.p2p.*;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.cardemulation.CardEmulation;
import android.nfc.tech.IsoDep;
import android.os.*;
import android.util.Log;
import android.widget.*;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

/** Proof of concept: touch, then a direct Wi-Fi link, then 50 MB of test data. No real files. */
public class Main extends Activity {
    static volatile Main shown;
    static final int SIZE = 50_000_000;
    static final byte[] AID = {(byte) 0xF0, 0x4C, 0x41, 0x4E, 0x53, 0x48, 0x52};

    TextView log; Button send;
    NfcAdapter nfc; WifiP2pManager p2p; WifiP2pManager.Channel channel;
    ServerSocket server;
    final Handler main = new Handler(Looper.getMainLooper());
    volatile long t0; volatile boolean reader, busy, connecting, linked, direct; volatile int port; int tries;
    String ssid, pass; String[] addresses = {}; Runnable wanted;

    final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(i.getAction())) {
                boolean on = i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, 0) == WifiP2pManager.WIFI_P2P_STATE_ENABLED;
                if (on != direct) say("Wi-Fi Direct is now " + (on ? "ready" : "off"));
                direct = on;
                if (on && wanted != null) { Runnable w = wanted; wanted = null; main.postDelayed(w, 500); }
                return;
            }
            NetworkInfo info = i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO);
            if (info != null && info.isConnected() && connecting) p2p.requestConnectionInfo(channel, x -> {
                if (x == null || !x.groupFormed || x.isGroupOwner || !connecting) return;
                connecting = false; say("Wi-Fi Direct connected, other phone " + x.groupOwnerAddress.getHostAddress());
                p2p.requestGroupInfo(channel, g -> { if (g != null) say("frequency " + g.getFrequency() + " MHz"); });
                new Thread(() -> push(x.groupOwnerAddress)).start();
            });
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout all = new LinearLayout(this); all.setOrientation(LinearLayout.VERTICAL); all.setPadding(32, 32, 32, 32);
        send = new Button(this); send.setOnClickListener(v -> { reader = !reader; mode(); });
        Button reset = new Button(this); reset.setText("Reset"); reset.setOnClickListener(v -> { reset(); log.setText(""); state(); });
        log = new TextView(this); log.setTextIsSelectable(true); log.setTypeface(android.graphics.Typeface.MONOSPACE); log.setTextSize(12);
        ScrollView s = new ScrollView(this); s.addView(log);
        all.addView(send); all.addView(reset); all.addView(s); setContentView(all);
        nfc = NfcAdapter.getDefaultAdapter(this);
        p2p = getSystemService(WifiP2pManager.class);
        if (p2p != null) channel = p2p.initialize(this, getMainLooper(), null);
        IntentFilter f = new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION); registerReceiver(events, f);
        if (checkSelfPermission(need()) != 0)
            requestPermissions(Build.VERSION.SDK_INT >= 33 ? new String[] {need()} : new String[] {need(), Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        else state();
        // Without NFC, from adb: --ez go true makes the network; --es ssid X --es pass Y --ei port N joins it.
        Intent i = getIntent(); t0 = SystemClock.elapsedRealtime();
        if (i.getBooleanExtra("go", false)) main.postDelayed(() -> { credentials(); makeGroup(); }, 500);
        if (i.hasExtra("ssid")) main.postDelayed(() -> { ssid = i.getStringExtra("ssid"); pass = i.getStringExtra("pass"); port = i.getIntExtra("port", 0); join(); }, 500);
    }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { state(); }
    @Override protected void onResume() { super.onResume(); shown = this; mode(); }
    @Override protected void onPause() {
        super.onPause(); shown = null;
        if (nfc != null) { nfc.disableReaderMode(this); try { CardEmulation.getInstance(nfc).unsetPreferredService(this); } catch (RuntimeException e) { } }
    }
    @Override protected void onDestroy() { reset(); unregisterReceiver(events); super.onDestroy(); }

    void state() {
        say(Build.MODEL + ", Android " + Build.VERSION.RELEASE);
        say("NFC " + (nfc == null ? "MISSING" : nfc.isEnabled() ? "on" : "OFF, turn it on")
            + ", card mode " + has("android.hardware.nfc.hce") + ", Wi-Fi Direct " + has("android.hardware.wifi.direct"));
        say((Build.VERSION.SDK_INT >= 33 ? "Nearby devices" : "Location") + " permission " + (checkSelfPermission(need()) == 0)
            + ", Location " + (getSystemService(LocationManager.class).isLocationEnabled() ? "on" : Build.VERSION.SDK_INT >= 33 ? "off, not needed" : "OFF, turn it on"));
    }
    static String need() { return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION; }
    boolean has(String f) { return getPackageManager().hasSystemFeature(f); }

    void mode() {
        send.setText(reader ? "This phone SENDS. Touch the other one" : "This phone RECEIVES (tap here to send)");
        if (nfc == null) return;
        if (reader) nfc.enableReaderMode(this, this::tag, NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null);
        else {
            nfc.disableReaderMode(this);
            try { CardEmulation.getInstance(nfc).setPreferredService(this, new ComponentName(this, Card.class)); } catch (RuntimeException e) { say("card mode: " + e); }
        }
    }

    /** Sender: talk to the phone that acts as a card. */
    void tag(Tag tag) {
        if (busy) return;
        t0 = SystemClock.elapsedRealtime();
        try (IsoDep card = IsoDep.get(tag)) {
            if (card == null) { say("touched something that is not a phone"); return; }
            card.connect(); card.setTimeout(2000);
            byte[] select = ByteBuffer.allocate(6 + AID.length).put(new byte[] {0, (byte) 0xA4, 4, 0, (byte) AID.length}).put(AID).array();
            if (!ok(card.transceive(select))) { say("other phone: app not open or not receiving"); return; }
            byte[] key = random(91);
            byte[] reply = card.transceive(ByteBuffer.allocate(6 + key.length).put(new byte[] {(byte) 0x80, 1, 0, 0, (byte) key.length}).put(key).array());
            if (!ok(reply)) { say("bad reply"); return; }
            busy = true;
            say("NFC done. Sent key " + hex(key) + ", got key " + hex(reply));
            String[] p = new String(reply, 91, reply.length - 93, StandardCharsets.US_ASCII).split("\n");
            ssid = p[0]; pass = p[1]; port = Integer.parseInt(p[2]);
            addresses = p.length > 3 ? p[3].split(",") : new String[0];
            new Thread(this::lan).start();
        } catch (IOException | RuntimeException e) { say("NFC broke off, touch again: " + e); }
    }
    static boolean ok(byte[] r) { return r.length >= 2 && r[r.length - 2] == (byte) 0x90; }
    static byte[] random(int n) { byte[] b = new byte[n]; new SecureRandom().nextBytes(b); return b; }
    static String hex(byte[] b) { return String.format("%02x%02x%02x%02x", b[0], b[1], b[2], b[3]); }

    /** Wi-Fi Direct needs Wi-Fi switched on, even without a network. */
    void needWifi(Runnable then) {
        if (direct) { then.run(); return; }
        wanted = then; say("Wi-Fi is OFF here. Turn it on to go on");
        startActivity(new Intent(android.provider.Settings.Panel.ACTION_WIFI));
    }
    static String own() {
        StringBuilder b = new StringBuilder();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || n.getName().matches("(rmnet|ccmni|tun|p2p|v4-).*")) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) b.append(b.length() == 0 ? "" : ",").append(a.getHostAddress());
            }
        } catch (SocketException e) { }
        return b.toString();
    }
    /** Sender: a shared network first, Wi-Fi Direct only without one. */
    void lan() {
        for (String a : addresses) if (!a.isEmpty()) try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(a, port), 700); say("same network, no Wi-Fi Direct needed"); give(s); return;
        } catch (IOException e) { say("not reachable at " + a); }
        main.postDelayed(() -> { if (busy) needWifi(this::join); }, 1500);
    }

    /** Receiver: choose the network name and password, answer at once, then make the network. */
    byte[] touched(byte[] apdu) {
        t0 = SystemClock.elapsedRealtime();
        if (!busy) { busy = true; credentials(); linked = false; main.postDelayed(() -> { if (!linked && busy) needWifi(this::makeGroup); }, 1500); }
        byte[] key = random(91), text = (ssid + "\n" + pass + "\n" + port + "\n" + own()).getBytes(StandardCharsets.US_ASCII);
        say("NFC done. Got key " + hex(Arrays.copyOfRange(apdu, 5, 9)) + ", sent key " + hex(key));
        return ByteBuffer.allocate(93 + text.length).put(key).put(text).put((byte) 0x90).put((byte) 0).array();
    }
    void credentials() {
        String r = UUID.randomUUID().toString().replace("-", "");
        ssid = "DIRECT-" + r.substring(0, 2) + "-poc"; pass = r.substring(2, 18);
        try { if (server != null) server.close(); server = new ServerSocket(0); port = server.getLocalPort(); } catch (IOException e) { say("" + e); }
        ServerSocket s = server; new Thread(() -> pull(s)).start();
    }
    WifiP2pConfig config() { return new WifiP2pConfig.Builder().setNetworkName(ssid).setPassphrase(pass).build(); }

    void makeGroup() {
        // One may be left from an app that was stopped.
        p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { main.postDelayed(Main.this::newGroup, 500); }
            @Override public void onFailure(int r) { newGroup(); }
        });
    }
    void newGroup() {
        try {
            p2p.createGroup(channel, config(), new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { say("making network " + ssid); main.postDelayed(() -> waitGroup(0), 200); }
                @Override public void onFailure(int r) { say("cannot make network: " + reason(r)); }
            });
        } catch (RuntimeException e) { say("cannot make network: " + e); }
    }
    void waitGroup(int n) {
        p2p.requestGroupInfo(channel, g -> {
            if (g != null) { say("network ready, " + g.getFrequency() + " MHz"); Log.i("NfcPoc", "JOIN " + ssid + " " + pass + " " + port); }
            else if (n < 50) main.postDelayed(() -> waitGroup(n + 1), 200); else say("network did not appear");
        });
    }

    void join() {
        connecting = true; tries++;
        try {
            p2p.connect(channel, config(), new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { say("joining " + ssid + ", try " + tries); main.postDelayed(Main.this::again, 8000); }
                @Override public void onFailure(int r) { say("cannot join: " + reason(r)); main.postDelayed(Main.this::again, 1500); }
            });
        } catch (RuntimeException e) { say("cannot join: " + e); }
    }
    void again() {
        if (!connecting) return;
        if (tries >= 5) { say("FAILED: gave up joining"); connecting = false; return; }
        p2p.cancelConnect(channel, null); main.postDelayed(() -> { if (connecting) join(); }, 500);
    }
    static String reason(int r) { return r == 0 ? "error" : r == 1 ? "not supported" : r == 2 ? "busy" : "code " + r; }

    void push(InetAddress to) {
        for (int i = 0; i < 10; i++) try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(to, port), 2000); give(s); return;
        } catch (IOException e) { if (i == 9) say("FAILED: " + e); SystemClock.sleep(300); }
    }
    void give(Socket s) throws IOException {
            s.setSoTimeout(60000);
            say("TCP connected, sending 50 MB");
            byte[] b = new byte[1 << 18]; long t = SystemClock.elapsedRealtime(); OutputStream o = s.getOutputStream();
            for (int left = SIZE; left > 0; left -= Math.min(left, b.length)) o.write(b, 0, Math.min(left, b.length));
            s.shutdownOutput(); int r = s.getInputStream().read(); done(r == 1, t);
    }
    void pull(ServerSocket s) {
        try (Socket c = s.accept()) {
            linked = true; say("other phone connected from " + c.getInetAddress().getHostAddress());
            c.setSoTimeout(60000); long n = 0, t = SystemClock.elapsedRealtime(); byte[] b = new byte[1 << 18];
            for (int k; (k = c.getInputStream().read(b)) > 0; ) n += k;
            c.getOutputStream().write(n == SIZE ? 1 : 0); done(n == SIZE, t);
        } catch (IOException e) { if (!s.isClosed()) say("FAILED: " + e); }
    }
    void done(boolean good, long since) {
        long ms = Math.max(1, SystemClock.elapsedRealtime() - since);
        say((good ? "OK" : "FAILED") + ": 50 MB in " + ms + " ms = " + SIZE / 1000 / ms + " MB/s. Reset before the next try");
        main.postDelayed(this::reset, 3000);
    }
    void reset() {
        busy = connecting = false; tries = 0; wanted = null;
        try { if (server != null) server.close(); } catch (IOException e) { }
        if (channel != null) p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { say("network removed"); }
            @Override public void onFailure(int r) { }
        });
    }
    void say(String s) {
        String line = t0 == 0 ? s : String.format(Locale.ROOT, "%5.1fs %s", (SystemClock.elapsedRealtime() - t0) / 1000.0, s);
        Log.i("NfcPoc", line); main.post(() -> log.append(line + "\n"));
    }
}
