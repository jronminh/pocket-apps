package local.dashboard;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.net.ConnectivityManager;

import java.util.Calendar;

/** Slow to read: call it off the main thread. */
class Stats {
    /** Mobile bytes in [from, to], tethered traffic included. -1 without Usage access. */
    static long mobileBytes(Context c, long from, long to) {
        try {
            NetworkStats.Bucket b = c.getSystemService(NetworkStatsManager.class)
                    .querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, from, to);
            return b.getRxBytes() + b.getTxBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    /** Midnight of the cycle's first day; if today is before the cycle day, the cycle began last month. */
    static long monthStart(int cycleDay) {
        Calendar c = midnight();
        int today = c.get(Calendar.DAY_OF_MONTH);
        c.set(Calendar.DAY_OF_MONTH, Math.min(cycleDay, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
        if (today < cycleDay) c.add(Calendar.MONTH, -1);
        return c.getTimeInMillis();
    }

    static int dailyQuotaGb(int monthGb, Calendar today) {
        int days = today.getActualMaximum(Calendar.DAY_OF_MONTH);
        return Math.max(1, Math.round((float) monthGb / days));
    }

    static Calendar midnight() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c;
    }
}
