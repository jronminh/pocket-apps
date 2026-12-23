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

/** Keeps the phone ready to receive for a while and finishes transfers. Main thread only. */
public final class TransferService extends Service {
    private static final String CHANNEL = "transfers", RECEIVED = "received";
    private static final String CANCEL = "local.lanshare.action.CANCEL", STOP = "local.lanshare.action.STOP";
    private static final int RUNNING = 1;
    static final int RESULT = 2;

    private static TransferService instance;
    private int lastStart;
    /** The last transfer whose end was handled. */
    private Transfer ended;
    /** The last transfer that asked to pair in a notification. */
    private Transfer asked;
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
                CHANNEL, getText(R.string.channel), NotificationManager.IMPORTANCE_LOW));
        manager().createNotificationChannel(new NotificationChannel(
                RECEIVED, getText(R.string.channel_received), NotificationManager.IMPORTANCE_DEFAULT));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lanshare:transfer");
        wifi = getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lanshare");
        awake.setReferenceCounted(false);
        wifi.setReferenceCounted(false);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStart = startId;
        Transfer transfer = Hub.get(this).engine.current();
        // Required after startForegroundService, even if the transfer has already ended.
        startForeground(RUNNING, notification(
                transfer != null && transfer.active() && !transfer.asking() ? transfer : null));
        if (intent != null && CANCEL.equals(intent.getAction()) && transfer != null
                && intent.getIntExtra("id", 0) == System.identityHashCode(transfer)) transfer.cancel();
        if (intent != null && STOP.equals(intent.getAction()) && !Hub.get(this).mainVisible()) Hub.get(this).leave();
        refresh();
        return START_NOT_STICKY;
    }

    private void refresh() {
        Hub hub = Hub.get(this);
        Transfer transfer = hub.engine.current();
        boolean active = transfer != null && transfer.active();
        stayAwake(active);
        if (transfer != null && !active && transfer != ended) {
            ended = transfer;
            if (!hub.mainVisible() && (transfer.incoming || !hub.visible())) manager().notify(RESULT, notification(transfer));
        }
        if (active && transfer.asking() && !hub.visible() && asked != transfer) {
            asked = transfer;
            manager().notify(RESULT, notification(transfer));
        } else if (active && !transfer.asking() && asked == transfer) {
            asked = null;
            manager().cancel(RESULT);
        }
        if (active || hub.receiving()) {
            manager().notify(RUNNING, notification(active && !transfer.asking() ? transfer : null));
            return;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        // Has no effect if another start is on its way.
        stopSelf(lastStart);
    }

    private Notification notification(Transfer t) {
        Notification.Builder builder = new Notification.Builder(
                this, t != null && t.incoming && (!t.active() || t.asking()) ? RECEIVED : CHANNEL)
                .setSmallIcon(R.drawable.ic_transfer)
                .setColor(getColor(R.color.icon))
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE));
        if (t == null) {
            builder.setContentTitle(getText(R.string.ready)).setOngoing(true);
            if (Hub.get(this).mainVisible()) return builder.build();
            Intent stop = new Intent(this, TransferService.class).setAction(STOP);
            return builder.setContentText(getString(R.string.ready_help, Hub.get(this).stay())).addAction(new Notification.Action.Builder(
                    null, getText(R.string.stop),
                    PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE)).build()).build();
        }
        builder.setContentTitle(Words.title(this, t));
        if (!t.active()) return builder.setContentText(Words.detail(this, t)).setAutoCancel(true).build();
        if (t.asking()) return builder.setContentText(getString(R.string.pair_open, Words.code(t))).setAutoCancel(true).build();
        builder.setOngoing(true);
        if (t.state == Transfer.State.RUNNING) {
            builder.setProgress(1000, Words.progress(t), t.total < 0);
        }
        Intent cancel = new Intent(this, TransferService.class).setAction(CANCEL).putExtra("id", System.identityHashCode(t));
        return builder.addAction(new Notification.Action.Builder(null, getText(R.string.cancel),
                PendingIntent.getService(this, 0, cancel,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build()).build();
    }

    /** Swiped away from Recents. */
    @Override
    public void onTaskRemoved(Intent intent) {
        Hub.get(this).leave();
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
