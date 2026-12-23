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
import java.security.SecureRandom;
import java.util.List;

/** Connects the engine to the screen, the log and the service. Main thread, except the Host methods. */
final class Hub implements Engine.Host {
    private static final int GRACE = 1500;
    private static Hub instance;

    final Engine engine;
    final Log log;
    private final Downloads downloads;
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

    static Hub get(Context context) {
        if (instance == null) instance = new Hub(context.getApplicationContext());
        return instance;
    }

    private Hub(Context context) {
        this.context = context;
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        log = new Log(context);
        downloads = new Downloads(context);
        // Only tells phones apart in the list, so a random number is enough.
        if (!settings.contains("id")) settings.edit().putLong("id", new SecureRandom().nextLong()).apply();
        engine = new Engine(this, null, settings.getLong("id", 0));
        hearing = context.getSystemService(WifiManager.class).createMulticastLock("lanshare");
        hearing.setReferenceCounted(false);
    }

    boolean visible() {
        return screen != null;
    }

    /** Other phones can find this one and send requests to it. On from the first time the app is opened. */
    boolean on() {
        return settings.getBoolean("on", false);
    }

    /** True the first time. */
    boolean firstOpen() {
        if (settings.contains("on")) return false;
        setOn(true);
        return true;
    }

    void setOn(boolean on) {
        if (settings.contains("on") && on == on()) return;
        settings.edit().putBoolean("on", on).apply();
        engine.setReceiving(on);
        if (on) start();
        else leave();
        update();
    }

    /** Also when Android ended the app and started only the service again. */
    void start() {
        engine.setReceiving(on());
        main.removeCallbacks(leave);
        try {
            hearing.acquire();
            engine.start();
            cannotListen = false;
        } catch (IOException e) {
            cannotListen = true;
        }
    }

    void show(Runnable screen) {
        this.screen = screen;
        start();
        update();
    }

    void hide(Runnable screen) {
        if (this.screen != screen) return;
        this.screen = null;
        main.postDelayed(leave, GRACE);
        update();
    }

    /** Stops searching when nobody looks and the switch is off. A running transfer goes on. */
    private void leave() {
        if (on() || screen != null) return;
        engine.stop();
        if (hearing.isHeld()) hearing.release();
        update();
    }

    /** The files are passed to the service, so it can read them after the screen is closed. */
    void send(Peer peer, List<Transfer.Source> items, ClipData files) {
        engine.send(peer, items);
        try {
            context.startForegroundService(service(files));
        } catch (RuntimeException e) {
            // Some apps do not let their files be passed on. They stay readable while the screen exists.
            context.startForegroundService(service(null));
        }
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
        if ((on() || !engine.active().isEmpty()) && !TransferService.running()) {
            try {
                context.startForegroundService(service(null));
            } catch (IllegalStateException e) {
                // Android 12 and later do not allow this in the background. The screen starts it again.
                android.util.Log.w("LanShare", "The service cannot start now", e);
            }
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
    public void record(Request request) throws IOException {
        log.record(request);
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
        String name = Settings.Global.getString(context.getContentResolver(), "device_name");
        return name == null || name.trim().isEmpty() ? Build.MODEL : name;
    }

    @Override
    public Transfer.Storage storage() {
        return downloads;
    }
}
