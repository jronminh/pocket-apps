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
    private static final int GRACE = 1500;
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
    /** Other phones can find this one and send to it. */
    private boolean receiving;
    private boolean mainVisible;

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

    /** The main screen shows every transfer. */
    boolean mainVisible() {
        return screen != null && mainVisible;
    }

    boolean receiving() {
        return receiving;
    }

    /** The main screen makes this phone ready to receive. The send screen only looks for others. */
    void show(Runnable screen, boolean isMain) {
        this.screen = screen;
        mainVisible = isMain;
        if (isMain) receiving = true;
        engine.setReceiving(receiving);
        main.removeCallbacks(leave);
        try {
            hearing.acquire();
            engine.start();
            cannotListen = false;
        } catch (IOException e) {
            cannotListen = true;
        }
        update();
    }

    /** Stays ready for a while, so that changing to another app does not lose this phone. */
    void hide(Runnable screen) {
        if (this.screen != screen) return;
        this.screen = null;
        main.postDelayed(leave, receiving ? Math.max(GRACE, stay() * 60000L) : GRACE);
        update();
    }

    /** Stops receiving and searching. A running transfer goes on. */
    void leave() {
        main.removeCallbacks(leave);
        receiving = false;
        engine.setReceiving(false);
        engine.stop();
        if (hearing.isHeld()) hearing.release();
        update();
    }

    /** The files are passed to the service, so it can read them after the screen is closed. */
    Transfer send(Peer peer, List<Transfer.Source> items, ClipData files) {
        Transfer transfer = engine.send(peer, items);
        if (transfer == null) return null;
        try {
            context.startForegroundService(service(files));
        } catch (RuntimeException e) {
            // Some apps do not let their files be passed on. They stay readable while the screen exists.
            context.startForegroundService(service(null));
        }
        return transfer;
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
        if ((receiving || transfer != null && transfer.active()) && !TransferService.running()) {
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

    /** Minutes to stay ready after leaving the app. */
    int stay() {
        return settings.getInt("stay", 10);
    }

    void setStay(int minutes) {
        settings.edit().putInt("stay", minutes).apply();
        changed();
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
