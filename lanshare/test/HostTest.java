package local.lanshare;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/** Two engines on loopback addresses. Run by test.sh, without a phone. */
public class HostTest {
    static class Side implements Engine.Host {
        final String name; final Path dir; final Engine engine; final Link link;
        final List<Request> log = new CopyOnWriteArrayList<>();
        volatile boolean full, forgetful;

        Side(String name, String own, String other, long id) throws Exception {
            this.name = name;
            dir = Files.createTempDirectory("lanshare");
            link = new Link(InetAddress.getByName(own), InetAddress.getByName(other), 8);
            engine = new Engine(this, link.address, id);
            engine.setReceiving(true);
        }

        public List<Link> links() { return Collections.singletonList(link); }
        public String name() { return name; }
        public void changed() { }
        public synchronized void record(Request r) throws IOException {
            if (forgetful && r.text != null && r.active()) throw new IOException("log full");
            if (!log.contains(r)) log.add(r);
        }
        public Transfer.Storage storage() {
            return n -> {
                Path p = dir.resolve(n);
                OutputStream o = full ? new OutputStream() {
                    public void write(int b) throws IOException { throw new IOException("disk full"); }
                } : Files.newOutputStream(p);
                return new Transfer.Sink() {
                    public OutputStream stream() { return o; }
                    public String commit() throws IOException { o.close(); return p.toString(); }
                    public void abort() { try { o.close(); Files.deleteIfExists(p); } catch (IOException e) { } }
                };
            };
        }
        Request last() { return log.get(log.size() - 1); }
        int files() { return dir.toFile().list().length; }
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

    static Transfer.Source file(String name, byte[] data) { return source(name, data, false, data.length, 0); }
    static Transfer.Source text(String text) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        return source("text", raw, true, raw.length, 0);
    }

    static int checks;
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
        System.out.println("ok   " + what);
    }
    static void await(BooleanSupplier c, String what) throws Exception {
        for (int i = 0; i < 600 && !c.getAsBoolean(); i++) Thread.sleep(50);
        check(c.getAsBoolean(), what);
    }
    static boolean wait(BooleanSupplier c) throws Exception {
        for (int i = 0; i < 200 && !c.getAsBoolean(); i++) Thread.sleep(50);
        return c.getAsBoolean();
    }

    /** Sends, and returns both sides of the request once it waits for an answer. */
    static Request[] ask(Side from, Side to, Transfer.Source... items) throws Exception {
        if (!wait(() -> from.engine.peers().size() == 1)) throw new AssertionError("no peer");
        int before = to.log.size();
        Request out = from.engine.send(from.engine.peers().get(0), Arrays.asList(items));
        if (!wait(() -> to.log.size() > before && out.state == Request.State.WAITING)) throw new AssertionError("no request: " + out.state + " " + out.error);
        return new Request[] {out, to.last()};
    }

    static boolean ended(Request[] r, Request.State out, Request.State in) { return r[0].state == out && r[1].state == in; }

    public static void main(String[] args) throws Exception {
        Side a = new Side("Máy A", "127.0.0.2", "127.0.0.3", 1), b = new Side("B\u202E\n", "127.0.0.3", "127.0.0.2", 2);
        a.engine.start(); b.engine.start();
        await(() -> a.engine.peers().size() == 1 && b.engine.peers().size() == 1, "both sides find each other");
        check(a.engine.peers().get(0).name.equals("B"), "peer name is cleaned");
        byte[] small = {1, 2, 3};

        Request[] r = ask(a, b, file("../../ảnh.jpg", small));
        check(r[1].asking() && r[1].incoming && r[1].peer.equals("Máy A") && r[1].name.equals("_.._ảnh.jpg") && r[1].total == 3
                && !r[0].asking(), "the request is described, without a folder in the name");
        Thread.sleep(700);
        check(r[1].asking() && b.files() == 0 && r[1].done == 0, "nothing is sent or saved without an answer");
        r[1].transfer.cancel();
        Request[] no = r;
        await(() -> ended(no, Request.State.DECLINED, Request.State.DECLINED), "declined on both sides");
        check(b.files() == 0, "and leaves nothing");

        Request[] yes = ask(a, b, file("one", small));
        yes[1].transfer.accept();
        await(() -> ended(yes, Request.State.DONE, Request.State.DONE), "accepted and sent");
        check(Arrays.equals(small, Files.readAllBytes(b.dir.resolve("one"))) && b.dir.resolve("one").toString().equals(yes[1].place), "the file is there");

        Request[] first = ask(b, a, text("A")), second = ask(b, a, text("B"));
        check(first[1].asking() && second[1].asking() && first[1] != second[1] && first[1].text == null, "two requests wait side by side");
        second[1].transfer.accept();
        await(() -> ended(second, Request.State.DONE, Request.State.DONE), "the second can be accepted first");
        check(first[1].asking(), "the first still waits");
        first[1].transfer.accept();
        await(() -> ended(first, Request.State.DONE, Request.State.DONE), "then the first");
        check("A".equals(first[1].text) && "B".equals(second[1].text), "both texts are kept");

        byte[] big = new byte[64 << 20];
        new Random(1).nextBytes(big);
        Request[] many = ask(a, b, file("big", big), file("empty", new byte[0]), source("unknown.bin", small, false, -1, 0));
        check(many[1].count == 3 && many[1].total == -1, "several files are one request");
        long t0 = System.nanoTime();
        many[1].transfer.accept();
        await(() -> ended(many, Request.State.DONE, Request.State.DONE), "all files sent");
        System.out.println("     64 MiB in " + (System.nanoTime() - t0) / 1000000 + " ms");
        check(Arrays.equals(big, Files.readAllBytes(b.dir.resolve("big"))) && Files.size(b.dir.resolve("empty")) == 0
                && Files.size(b.dir.resolve("unknown.bin")) == 3, "and are identical");

        Request[] taken = ask(a, b, file("withdrawn", small));
        taken[0].transfer.cancel();
        await(() -> ended(taken, Request.State.CANCELLED, Request.State.CANCELLED), "the sender can withdraw it");

        Request[] slow = ask(a, b, source("slow.bin", big, false, big.length, 50));
        slow[1].transfer.accept();
        await(() -> slow[1].done > 0, "slow transfer runs");
        Request[] beside = ask(a, b, text("beside"));
        beside[1].transfer.accept();
        await(() -> ended(beside, Request.State.DONE, Request.State.DONE) && slow[1].state == Request.State.RUNNING, "another one goes on beside it");
        a.engine.stop(); b.engine.stop();
        long at = slow[1].done;
        await(() -> slow[1].done > at + (1 << 20), "it goes on after both sides stop searching");
        slow[1].transfer.cancel();
        await(() -> ended(slow, Request.State.LOST, Request.State.CANCELLED), "the receiver stops it");
        check(!Files.exists(b.dir.resolve("slow.bin")), "partial file removed");
        a.engine.start(); b.engine.start();

        Request[] more = ask(a, b, source("more", new byte[1000], false, 10, 0));
        more[1].transfer.accept();
        await(() -> more[1].state == Request.State.FAILED && !more[0].active(), "more than announced is refused");
        check(!Files.exists(b.dir.resolve("more")), "and removed");

        b.full = true;
        Request[] disk = ask(a, b, file("f", small));
        disk[1].transfer.accept();
        await(() -> disk[1].state == Request.State.FAILED && disk[1].error.equals("disk full") && !disk[0].active()
                && disk[0].state != Request.State.DONE, "storage error is reported");
        b.full = false;
        b.forgetful = true;
        Request[] lost = ask(a, b, text("lost"));
        lost[1].transfer.accept();
        await(() -> lost[1].state == Request.State.FAILED && !lost[0].active() && lost[0].state != Request.State.DONE, "a text that cannot be kept is not reported as sent");
        b.forgetful = false;

        Transfer.answerTime = 1000;
        Request[] late = ask(a, b, file("late", small));
        await(() -> ended(late, Request.State.EXPIRED, Request.State.EXPIRED), "no answer ends it");
        late[1].transfer.accept();
        Thread.sleep(300);
        check(late[1].state == Request.State.EXPIRED && !Files.exists(b.dir.resolve("late")), "and a late answer does nothing");
        Transfer.answerTime = 120000;

        List<Request[]> crowd = new ArrayList<>();
        for (int i = 0; i < 5; i++) crowd.add(ask(a, b, text("" + i)));
        int lines = b.log.size();
        Request sixth = a.engine.send(a.engine.peers().get(0), Arrays.asList(text("6")));
        await(() -> sixth.state == Request.State.BUSY, "one phone cannot fill the log");
        check(b.log.size() == lines, "the refused one is not in it");
        for (Request[] one : crowd) one[1].transfer.cancel();
        await(() -> b.engine.active().isEmpty() && a.engine.active().isEmpty(), "all ended");

        eavesdrop(a, b);

        int port = a.engine.peers().get(0).port;
        for (int i = 0; i < 6; i++) try (Socket junk = new Socket("127.0.0.3", port)) {
            junk.getOutputStream().write(new byte[200]);
        }
        try (DatagramSocket u = new DatagramSocket()) {
            u.send(new DatagramPacket(new byte[] {1, 2}, 2, InetAddress.getByName("127.0.0.3"), Engine.PORT));
        }
        Thread.sleep(300);
        lines = b.log.size();
        Request[] after = ask(a, b, file("after", small));
        check(b.log.size() == lines + 1, "junk makes no lines and does not block a request");
        after[1].transfer.accept();
        await(() -> ended(after, Request.State.DONE, Request.State.DONE), "which can be accepted");

        a.engine.setReceiving(false);
        await(() -> b.engine.peers().isEmpty() && a.engine.peers().size() == 1, "a phone that is off is not listed");
        Request[] off = ask(a, b, file("only-sends", small));
        off[1].transfer.accept();
        await(() -> ended(off, Request.State.DONE, Request.State.DONE), "but it can send");
        b.engine.setReceiving(false);
        lines = b.log.size();
        Request refused = a.engine.send(new Peer(2, "B", b.link.address, port), Arrays.asList(file("no", small)));
        await(() -> refused.state == Request.State.BUSY, "a phone that is off takes no request");
        check(b.log.size() == lines, "and shows none");
        a.engine.setReceiving(true); b.engine.setReceiving(true);
        await(() -> a.engine.peers().size() == 1, "listed again");
        b.engine.stop();
        await(() -> a.engine.peers().isEmpty(), "a phone that stops disappears");
        System.out.println(checks + " checks passed");
        System.exit(0);
    }

    /** Passes everything on and keeps a copy, like another device on the network. */
    static void eavesdrop(Side a, Side b) throws Exception {
        Peer real = a.engine.peers().get(0);
        ServerSocket relay = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.4"));
        ByteArrayOutputStream heard = new ByteArrayOutputStream();
        new Thread(() -> {
            try {
                Socket in = relay.accept(), out = new Socket();
                out.bind(new InetSocketAddress("127.0.0.2", 0));
                out.connect(new InetSocketAddress(real.address, real.port));
                for (Socket[] way : new Socket[][] {{in, out}, {out, in}}) new Thread(() -> {
                    byte[] part = new byte[4096];
                    try {
                        for (int n; (n = way[0].getInputStream().read(part)) >= 0; way[1].getOutputStream().write(part, 0, n)) {
                            synchronized (heard) { heard.write(part, 0, n); }
                        }
                        way[1].shutdownOutput();
                    } catch (IOException e) { }
                }).start();
            } catch (IOException e) { }
        }).start();
        int before = b.log.size();
        Request out = a.engine.send(new Peer(2, "B", relay.getInetAddress(), relay.getLocalPort()), Arrays.asList(text("my secret words")));
        if (!wait(() -> b.log.size() > before)) throw new AssertionError("relay failed: " + out.state);
        b.last().transfer.accept();
        await(() -> out.state == Request.State.DONE && "my secret words".equals(b.last().text), "sent past an eavesdropper");
        String all;
        synchronized (heard) { all = new String(heard.toByteArray(), StandardCharsets.ISO_8859_1); }
        check(all.contains("LANSHARE5") && !all.contains("secret"), "who cannot read it");
        relay.close();
    }
}
