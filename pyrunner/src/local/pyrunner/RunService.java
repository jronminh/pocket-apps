package local.pyrunner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import com.termux.terminal.TerminalSession;

/** Keeps Android from ending the app while a script runs. Main thread only. */
public final class RunService extends Service {
    private static final String CHANNEL = "running";
    private static final String STOP = "local.pyrunner.action.STOP";
    private static final int NOTIFICATION = 1;

    private static RunService instance;
    private int lastStart;

    /** Call when a script has started. */
    static void start(Context context) {
        context.startForegroundService(new Intent(context, RunService.class));
    }

    /** Call when a script has ended and no other one follows. */
    static void finished() {
        if (instance != null) instance.finish();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                CHANNEL, getText(R.string.running_channel), NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStart = startId;
        TerminalSession running = MainActivity.runningSession();
        if (intent != null && STOP.equals(intent.getAction())) {
            // An old notification must not stop a newer script.
            if (running != null && running.mHandle.equals(intent.getIdentifier())) running.finishIfRunning();
        } else {
            // Required after startForegroundService, even if the script has already ended.
            startForeground(NOTIFICATION, notification(running));
        }
        if (running == null) finish();
        return START_NOT_STICKY;
    }

    private void finish() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        // Has no effect if another start is on its way.
        stopSelf(lastStart);
    }

    private Notification notification(TerminalSession running) {
        PendingIntent open = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_running)
                .setContentTitle(getText(R.string.script_running))
                .setContentText(MainActivity.scriptName())
                .setContentIntent(open)
                .setOngoing(true);
        if (running != null) {
            Intent stop = new Intent(this, RunService.class).setAction(STOP).setIdentifier(running.mHandle);
            builder.addAction(new Notification.Action.Builder(null, getText(R.string.stop),
                    PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE)).build());
        }
        return builder.build();
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
