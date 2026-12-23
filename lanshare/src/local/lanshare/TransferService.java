package local.lanshare;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the phone reachable while the switch is on, and finishes transfers. Main thread only.
 * Every notification only opens the main screen, where requests are answered.
 */
public final class TransferService extends Service {
    private static final String READY = "transfers", REQUESTS = "requests";
    private static final int RUNNING = 1;

    private static TransferService instance;
    private int lastStart;
    /** The state last announced for each request that has not ended. */
    private final Map<Request, Request.State> announced = new HashMap<>();
    private PowerManager.WakeLock awake;
    private WifiManager.WifiLock wifi;

    static boolean running() {
        return instance != null;
    }

    static void update() {
        if (instance != null && instance.lastStart != 0) instance.refresh();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onCreate() {
        super.onCreate();
        instance = this;
        manager().createNotificationChannel(new NotificationChannel(
                READY, getText(R.string.channel_ready), NotificationManager.IMPORTANCE_LOW));
        manager().createNotificationChannel(new NotificationChannel(
                REQUESTS, getText(R.string.channel_requests), NotificationManager.IMPORTANCE_HIGH));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lanshare:transfer");
        wifi = getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lanshare");
        awake.setReferenceCounted(false);
        wifi.setReferenceCounted(false);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStart = startId;
        Hub hub = Hub.get(this);
        // Required after startForegroundService, even if there is nothing left to do.
        try {
            startForeground(RUNNING, ongoing(hub));
        } catch (IllegalStateException e) {
            // Android 12 and later may not allow it after they ended the app. It waits for the user to open it.
            android.util.Log.w("LanShare", "Cannot run in the background now", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        // Android ended the app and started the service again.
        if (intent == null && hub.on()) hub.start();
        refresh();
        return hub.on() ? START_STICKY : START_NOT_STICKY;
    }

    private void refresh() {
        Hub hub = Hub.get(this);
        List<Request> active = hub.engine.active();
        stayAwake(!active.isEmpty());
        for (Request r : active) announced.putIfAbsent(r, Request.State.CONNECTING);
        boolean visible = hub.visible();
        if (visible) {
            for (StatusBarNotification shown : manager().getActiveNotifications()) {
                if (REQUESTS.equals(shown.getTag())) manager().cancel(REQUESTS, shown.getId());
            }
        }
        announced.entrySet().removeIf(entry -> {
            Request r = entry.getKey();
            Request.State state = r.state;
            if (state != entry.getValue()) {
                entry.setValue(state);
                // An answer or the end replaces the question.
                if (!visible && (r.asking() || !r.active())) manager().notify(REQUESTS, number(r), notification(r));
                else manager().cancel(REQUESTS, number(r));
            }
            return !r.active();
        });
        if (!active.isEmpty() || hub.on()) {
            manager().notify(RUNNING, ongoing(hub));
            return;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        // Has no effect if another start is on its way.
        stopSelf(lastStart);
    }

    private static int number(Request r) {
        return Long.hashCode(r.id);
    }

    private Notification.Builder builder(String channel) {
        return new Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_transfer).setColor(getColor(R.color.icon))
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN), PendingIntent.FLAG_IMMUTABLE));
    }

    private Notification notification(Request r) {
        String what = Words.what(this, r);
        return builder(REQUESTS).setAutoCancel(true).setOnlyAlertOnce(!r.incoming || !r.asking())
                .setContentTitle(r.asking() ? getString(R.string.wants_to_send, r.peer) : what)
                .setContentText(r.asking() ? getString(R.string.offer, what, Words.state(this, r)) : Words.detail(this, r)).build();
    }

    /** The first running transfer, or that this phone is ready. */
    private Notification ongoing(Hub hub) {
        Notification.Builder builder = builder(READY).setOngoing(true).setOnlyAlertOnce(true);
        for (Request r : hub.engine.active()) {
            if (r.state != Request.State.RUNNING) continue;
            return builder.setContentTitle(Words.what(this, r)).setContentText(Words.detail(this, r))
                    .setProgress(1000, Words.progress(r), r.total < 0).build();
        }
        return builder.setContentTitle(getText(hub.on() ? R.string.ready : R.string.sending))
                .setContentText(getString(R.string.as, hub.name())).build();
    }

    private void stayAwake(boolean on) {
        if (on == awake.isHeld()) return;
        if (on) {
            awake.acquire();
            wifi.acquire();
        } else {
            awake.release();
            wifi.release();
        }
    }

    private NotificationManager manager() {
        return getSystemService(NotificationManager.class);
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        stayAwake(false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
