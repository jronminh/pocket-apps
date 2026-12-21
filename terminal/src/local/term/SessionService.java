package local.term;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

public final class SessionService extends Service {
    private static final String CHANNEL = "session";
    private static final String STOP = "local.term.action.STOP_SESSION";
    private static final int NOTIFICATION_ID = 1;

    // Service and terminal callbacks run on the same main thread.
    private static SessionService instance;
    private ShellSession session;
    private PowerManager.WakeLock wakeLock;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        createChannel(this);
    }

    static void createChannel(android.content.Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, context.getString(R.string.session_channel), NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            if (session == null) {
                stopSelf(startId);
            } else if (session.terminal.mHandle.equals(intent.getIdentifier())) {
                session.terminal.finishIfRunning();
            }
            return START_NOT_STICKY;
        }

        ShellSession running = MainActivity.runningSession();
        // Satisfy startForegroundService even if the command has already exited.
        startForeground(NOTIFICATION_ID, notification(running));
        if (session != running) {
            releaseWakeLock();
            session = running;
        }
        updateWakeLock();
        if (session == null) stopSessionService();
        return START_NOT_STICKY;
    }

    // Called on the main thread after the preference changes.
    static void onKeepCpuAwakeChanged() {
        if (instance != null) instance.updateWakeLock();
    }

    private void updateWakeLock() {
        boolean keepAwake = session != null && SettingsActivity.preferences(this)
                .getBoolean(SettingsActivity.KEEP_CPU_AWAKE, false);
        if (!keepAwake) {
            releaseWakeLock();
        } else if (wakeLock == null) {
            PowerManager power = getSystemService(PowerManager.class);
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "local.term:session");
            wakeLock.acquire();
        }
    }

    private Notification notification(ShellSession running) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_session)
                .setContentTitle(getText(R.string.app_name))
                .setContentText(getText(R.string.shell_running))
                .setContentIntent(content)
                .setOngoing(true);
        if (running != null) {
            Intent stop = new Intent(this, SessionService.class)
                    .setAction(STOP)
                    .setIdentifier(running.terminal.mHandle);
            PendingIntent action = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(null, getText(R.string.stop), action).build());
        }
        return builder.build();
    }

    static void onShellFinished(ShellSession finished) {
        if (instance != null && instance.session == finished) instance.stopSessionService();
    }

    private void stopSessionService() {
        session = null;
        releaseWakeLock();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void releaseWakeLock() {
        if (wakeLock != null) {
            wakeLock.release();
            wakeLock = null;
        }
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
