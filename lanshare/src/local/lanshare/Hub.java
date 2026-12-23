package local.lanshare;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.IOException;
import java.util.List;

/** Connects the engine to the screen and the service. Main thread, except the Host methods. */
final class Hub implements Engine.Host {
    private static final int STAY = 10 * 60000;
    private static Hub instance;

    final Engine engine;
    final Downloads downloads;
    final KnownPhones known;
    private final Context context;
    private final SharedPreferences settings;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WifiManager.MulticastLock hearing;
    private final Runnable update = this::update, leave = this::leave;

    /** The visible screen, or null. */
    private Runnable screen;
    private List<Link> links;
    private long linksAt;
    boolean cannotListen;
    /** Other phones can find this one. */
    private boolean open;

    static Hub get(Context context) {
        if (instance == null) instance = new Hub(context.getApplicationContext());
        return instance;
    }

    private Hub(Context context) {
        this.context = context;
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        downloads = new Downloads(context);
        known = new KnownPhones(context);
        engine = new Engine(this, null);
        hearing = context.getSystemService(WifiManager.class).createMulticastLock("lanshare");
        hearing.setReferenceCounted(false);
    }

    boolean visible() {
        return screen != null;
    }

    boolean open() {
        return open;
    }

    /** Other phones can find this one from now on. */
    void show(Runnable screen) {
        this.screen = screen;
        main.removeCallbacks(leave);
        try {
            hearing.acquire();
            engine.start();
            cannotListen = false;
            open = true;
        } catch (IOException e) {
            cannotListen = true;
        }
        update();
    }

    /** Stays findable for a while, so that changing to another app does not lose the phones. */
    void hide(Runnable screen) {
        if (this.screen != screen) return;
        this.screen = null;
        main.postDelayed(leave, STAY);
        update();
    }

    /** Stops being findable. A running transfer goes on. */
    void leave() {
        main.removeCallbacks(leave);
        open = false;
        engine.stop();
        if (hearing.isHeld()) hearing.release();
        update();
    }

    /** The files are passed to the service, so it can read them after the screen is closed. */
    boolean send(Peer peer, List<Transfer.Source> items, ClipData files) {
        if (engine.send(peer, items) == null) return false;
        try {
            context.startForegroundService(service(files));
        } catch (RuntimeException e) {
            // Some apps do not let their files be passed on. They stay readable while the screen exists.
            context.startForegroundService(service(null));
        }
        return true;
    }

    private Intent service(ClipData files) {
        Intent intent = new Intent(context, TransferService.class);
        if (files != null) {
            intent.setClipData(files);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        return intent;
    }

    private void update() {
        main.removeCallbacks(update);
        Transfer transfer = engine.current();
        if ((open || transfer != null && transfer.active()) && !TransferService.running()) {
            context.startForegroundService(service(null));
        }
        TransferService.update();
        if (screen != null) screen.run();
    }

    // Engine.Host, on any thread

    @Override
    public void changed() {
        if (!main.hasCallbacks(update)) main.postDelayed(update, 100);
    }

    @Override
    public synchronized List<Link> links() {
        long now = System.nanoTime();
        if (links == null || now - linksAt > 1500000000L) {
            links = Networks.find(context);
            linksAt = now;
        }
        return links;
    }

    @Override
    public String name() {
        String name = settings.getString("name", null);
        if (name == null) name = Settings.Global.getString(context.getContentResolver(), "device_name");
        return name == null || name.trim().isEmpty() ? Build.MODEL : name;
    }

    @Override
    public Identity identity() {
        return known;
    }

    void rename(String name) {
        name = Names.cut(Names.display(name), 60);
        if (name.isEmpty()) settings.edit().remove("name").apply();
        else settings.edit().putString("name", name).apply();
        changed();
    }

    @Override
    public Transfer.Storage storage() {
        return downloads;
    }
}
