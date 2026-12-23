package local.lanshare;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Two engines on loopback addresses. Run by test.sh, without a phone. */
public class HostTest {
    static class Keys implements Identity {
        final java.security.KeyPair pair; byte[] shown; final Map<String, String> known = new java.util.concurrent.ConcurrentHashMap<>();
        Keys() throws Exception {
            java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("EC");
            g.initialize(new java.security.spec.ECGenParameterSpec("secp256r1")); pair = g.generateKeyPair(); shown = pair.getPublic().getEncoded();
        }
        public byte[] key() { return shown; }
        public byte[] sign(byte[] d) throws IOException {
            try { java.security.Signature s = java.security.Signature.getInstance("SHA256withECDSA"); s.initSign(pair.getPrivate()); s.update(d); return s.sign(); }
            catch (java.security.GeneralSecurityException e) { throw new IOException(e); }
        }
        public boolean knows(byte[] k) { return known.containsKey(Channel.fingerprint(k)); }
        public void trust(byte[] k, String n) { known.put(Channel.fingerprint(k), n); }
        public boolean usesName(String n) { return known.containsValue(n); }
    }

    static class Side implements Engine.Host {
        final Keys keys = new Keys(); public Identity identity() { return keys; }
        final String name; final Path dir; final Engine engine; final Link link; volatile boolean full;
        Side(String name, String own, String other) throws Exception {
            this.name = name; dir = Files.createTempDirectory("lanshare");
            link = new Link(InetAddress.getByName(own), InetAddress.getByName(other), 8);
            engine = new Engine(this, link.address); engine.setReceiving(true);
        }
        public List<Link> links() { return Collections.singletonList(link); }
        public String name() { return name; }
        public void changed() { }
        public Transfer.Storage storage() {
            return n -> {
                Path p = dir.resolve(n);
                OutputStream o = full ? new OutputStream() {
                    public void write(int b) throws IOException { throw new IOException("disk full"); }
                } : Files.newOutputStream(p);
                return new Transfer.Sink() {
                    public OutputStream stream() { return o; }
                    public void commit() throws IOException { o.close(); }
                    public void abort() { try { o.close(); Files.deleteIfExists(p); } catch (IOException e) { } }
                };
            };
        }
    }

    static Transfer.Source source(String name, byte[] data, boolean text, long size, int delay) {
        return new Transfer.Source() {
            public String name() { return name; }
            public long size() { return size; }
            public boolean isText() { return text; }
            public InputStream open() {
                return new ByteArrayInputStream(data) {
                    public int read(byte[] b) throws IOException {
                        try { Thread.sleep(delay); } catch (InterruptedException e) { }
                        return super.read(b, 0, b.length);
                    }
                };
            }
        };
    }

    static int lastPort;
    static int checks;
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++; System.out.println("ok   " + what);
    }
    static void await(BooleanSupplier c, String what) throws Exception {
        for (int i = 0; i < 1000 && !c.getAsBoolean(); i++) Thread.sleep(10);
        check(c.getAsBoolean(), what);
    }
    static Transfer offer(Side a, Side b, Transfer.Source... items) throws Exception {
        Transfer before = b.engine.current(); lastPort = a.engine.peers().get(0).port;
        Transfer t = a.engine.send(a.engine.peers().get(0), Arrays.asList(items));
        for (int i = 0; i < 500 && b.engine.current() == before; i++) Thread.sleep(10);
        return t;
    }

    public static void main(String[] args) throws Exception {
        Side a = new Side("Máy A", "127.0.0.2", "127.0.0.3"), b = new Side("B\u202E\n", "127.0.0.3", "127.0.0.2");
        a.engine.start(); b.engine.start();
        await(() -> a.engine.peers().size() == 1 && b.engine.peers().size() == 1, "both sides find each other");
        check(a.engine.peers().get(0).name.equals("B"), "peer name is cleaned");

        byte[] small = {1, 2, 3};
        Transfer p = offer(a, b, source("first", small, false, 3, 0)); Transfer q = b.engine.current();
        await(() -> p.asking() && q.asking(), "both sides ask the first time");
        check(p.code.length() == 6 && p.code.equals(q.code), "codes match");
        q.answer(true); Thread.sleep(700);
        check(p.asking() && !q.asking() && b.dir.toFile().list().length == 0 && a.keys.known.isEmpty() && b.keys.known.isEmpty(), "one answer is not enough");
        p.answer(true);
        await(() -> p.state == Transfer.State.DONE && q.state == Transfer.State.DONE, "sent after pairing");
        check(a.keys.known.size() == 1 && b.keys.known.size() == 1, "both sides remember");
        a.keys.known.clear();
        Transfer p2 = offer(a, b, source("second", small, false, 3, 0)); Transfer q2 = b.engine.current();
        await(() -> p2.asking() && q2.state == Transfer.State.PAIRING && !q2.asking() && q2.code.equals(p2.code), "only the side that forgot asks");
        p2.answer(false);
        await(() -> p2.state == Transfer.State.DECLINED && q2.state == Transfer.State.DECLINED && a.keys.known.isEmpty(), "declined");
        Transfer p3 = offer(a, b, source("third", small, false, 3, 0)); Transfer q3 = b.engine.current();
        await(() -> p3.asking(), "asks again"); p3.cancel();
        await(() -> p3.state == Transfer.State.CANCELLED && q3.state == Transfer.State.LOST, "cancelled while pairing");
        Transfer p4 = offer(a, b, source("fourth", small, false, 3, 0));
        await(() -> p4.asking(), "asks once more"); p4.answer(true); await(() -> p4.state == Transfer.State.DONE, "paired again");
        Peer real = a.engine.peers().get(0);
        Transfer p5 = a.engine.send(new Peer(real.id + 1, "B", real.address, real.port), Collections.singletonList(source("x", small, false, 3, 0)));
        await(() -> p5.state == Transfer.State.IMPOSTOR, "a phone with another key gets nothing");
        await(() -> b.engine.current() == null || !b.engine.current().active(), "and the other side ends");
        Keys thief = new Keys(); thief.shown = a.keys.shown;
        Transfer p6 = new Transfer(false, () -> { });
        p6.send(x -> x.attach(new Socket(real.address, real.port, a.link.address, 0)), "Máy A", thief, real.id, Collections.singletonList(source("stolen", small, false, 3, 0)));
        check(p6.state != Transfer.State.DONE && !Files.exists(b.dir.resolve("stolen")), "a copied public key is refused");
        Keys other = new Keys(); Transfer p7 = new Transfer(false, () -> { });
        new Thread(() -> p7.send(x -> x.attach(new Socket(real.address, real.port, a.link.address, 0)), "Máy A", other, real.id, Collections.singletonList(source("fake", small, false, 3, 0)))).start();
        await(() -> p7.asking() && b.engine.current().asking() && b.engine.current().nameUsed, "warns about a known name with a new key");
        b.engine.current().answer(false); await(() -> p7.state == Transfer.State.DECLINED, "and can be refused");

        byte[] big = new byte[64 << 20]; new Random(1).nextBytes(big);
        Transfer s = offer(a, b, source("../../ảnh.jpg", big, false, big.length, 0), source("empty", new byte[0], false, 0, 0),
                source("unknown.bin", new byte[] {1, 2, 3}, false, -1, 0));
        Transfer r = b.engine.current();
        await(() -> r.count > 0 || !r.active(), "paired phones do not ask");
        check(r.count == 3 && r.total == -1 && r.code.isEmpty() && r.peer.equals("Máy A"), "offer is described");
        long t0 = System.nanoTime();
        await(() -> s.state == Transfer.State.DONE && r.state == Transfer.State.DONE, "files sent");
        System.out.println("     64 MiB in " + (System.nanoTime() - t0) / 1000000 + " ms");
        check(Arrays.equals(big, Files.readAllBytes(b.dir.resolve("_.._ảnh.jpg"))), "large file is identical, path removed");
        check(Files.size(b.dir.resolve("empty")) == 0 && Files.size(b.dir.resolve("unknown.bin")) == 3, "empty and unknown sizes");

        String text = "Xin chào 👋 https://example.org";
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        Transfer s2 = offer(b, a, source("text", raw, true, raw.length, 0));
        await(() -> s2.state == Transfer.State.DONE && text.equals(a.engine.current().text), "text sent the other way");

        Transfer s3 = offer(a, b, source("again", raw, false, raw.length, 0));
        await(() -> s3.state == Transfer.State.DONE, "sent again without a question");

        Transfer s5 = offer(a, b, source("slow.bin", big, false, big.length, 50));
        Transfer r5 = b.engine.current();
        await(() -> r5.done > 0, "slow transfer runs");
        check(b.engine.send(b.engine.peers().get(0), Collections.singletonList(source("x", raw, false, 1, 0))) == null, "one transfer at a time");
        a.engine.stop(); b.engine.stop();
        long at = r5.done; await(() -> r5.done > at + (1 << 20), "transfer goes on after both apps stop searching");
        r5.cancel();
        await(() -> r5.state == Transfer.State.CANCELLED && s5.state == Transfer.State.LOST, "receiver cancels");
        check(!Files.exists(b.dir.resolve("slow.bin")), "partial file removed");

        a.engine.start(); b.engine.start();
        await(() -> a.engine.peers().size() == 1, "found again after restart");
        b.full = true;
        Transfer s6 = offer(a, b, source("f", raw, false, raw.length, 0));
        Transfer r6 = b.engine.current();
        await(() -> r6.state == Transfer.State.FAILED && r6.error.equals("disk full") && !s6.active(), "storage error is reported");
        b.full = false;

        for (int i = 0; i < 6; i++) try (Socket junk = new Socket("127.0.0.3", a.engine.peers().get(0).port)) {
            junk.getOutputStream().write(new byte[200]);
        }
        try (DatagramSocket u = new DatagramSocket()) {
            u.send(new DatagramPacket(new byte[] {1, 2}, 2, InetAddress.getByName("127.0.0.3"), Engine.PORT));
        }
        Thread.sleep(300);
        Transfer s7 = offer(a, b, source("after", raw, false, raw.length, 0));
        await(() -> s7.state == Transfer.State.DONE, "still works after junk connections and packets");

        a.engine.setReceiving(false);
        await(() -> b.engine.peers().isEmpty() && a.engine.peers().size() == 1, "a phone that only sends is not listed");
        Transfer s8 = offer(a, b, source("only-sends", raw, false, raw.length, 0));
        await(() -> s8.state == Transfer.State.DONE, "but it can send");
        b.engine.setReceiving(false);
        Transfer s9 = a.engine.send(new Peer(Channel.id(b.keys.key()), "B", b.link.address, lastPort), Collections.singletonList(source("no", raw, false, raw.length, 0)));
        await(() -> s9.state == Transfer.State.BUSY, "a phone that is not ready refuses");
        a.engine.setReceiving(true); b.engine.setReceiving(true);
        await(() -> a.engine.peers().size() == 1, "listed again");
        middle(b);
        b.engine.stop();
        await(() -> a.engine.peers().isEmpty(), "a phone that closes the app disappears");
        System.out.println(checks + " checks passed");
    }

    /** A phone in the middle that makes its own keys ends up with different codes. */
    static void middle(Side unused) throws Exception {
        ServerSocket one = new ServerSocket(0), two = new ServerSocket(0);
        Channel[] c = new Channel[4];
        Thread[] t = {
            new Thread(() -> { try { c[0] = new Channel(new Socket("127.0.0.1", one.getLocalPort()), true); } catch (IOException e) { } }),
            new Thread(() -> { try { c[1] = new Channel(one.accept(), false); c[2] = new Channel(new Socket("127.0.0.1", two.getLocalPort()), true); } catch (IOException e) { } }),
            new Thread(() -> { try { c[3] = new Channel(two.accept(), false); } catch (IOException e) { } })};
        for (Thread x : t) x.start();
        for (Thread x : t) x.join();
        check(c[0].code.equals(c[1].code) && !c[0].code.equals(c[3].code), "codes differ with a phone in the middle");
    }
}
