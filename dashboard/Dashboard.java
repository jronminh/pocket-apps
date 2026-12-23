package local.dashboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A home screen for a phone used as a hotspot, after the Samsung SCR01: download and upload with
 * their five-minute peaks, two data-usage rings and a 2x2 grid of app cards.
 * Tap to use; hold to change (reassign a card, set a quota). Works only while on screen.
 */
public class Dashboard extends Activity {
    private static final long TICK = 2000;
    /**
     * Tethered traffic bypasses the kernel's counters; Android adds it to TrafficStats in steps about
     * 6 s apart. An average over two steps keeps the speed from jumping between zero and double.
     */
    private static final long WINDOW = 12_000;
    private static final int PEAK_N = 150; // 150 x 2 s = the last five minutes
    private static final long GB = 1_000_000_000L;
    private static final String[] SLOT = {"slot0", "slot1", "slot2", "slot3"};
    /**
     * With another app as home, Recents still belongs to One UI Home: coming back from it swaps two
     * launchers' windows, and this screen is drawn long before One UI's Recents has closed over it.
     * A cover hides it until the system says its transition is over, then SETTLE more as a margin.
     * The system says after 280-380 ms on this phone; COVER_MAX is in case it never does.
     */
    private static final long SETTLE = 150, COVER_MAX = 1000, FADE = 150;

    private final Handler handler = new Handler();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayDeque<long[]> samples = new ArrayDeque<>(); // {time, received, sent}
    private final float[] peakDown = new float[PEAK_N], peakUp = new float[PEAK_N];
    private int peakPos;
    private final ImageView[] icons = new ImageView[SLOT.length];
    private final TextView[] labels = new TextView[SLOT.length];
    private int ticks;
    private float dp;
    private boolean usageAllowed;
    private SharedPreferences prefs;
    private View cover;
    private View appList;
    private static final String ALL_APPS = "all_apps"; // never a flattened component
    private static final int BROWSE = -1;
    private final Runnable uncover = this::uncover;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            speed();
            if (ticks++ % 5 == 0) usage();
            handler.postDelayed(this, TICK);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.dashboard);
        cover = new View(this);
        cover.setBackgroundColor(getColor(R.color.surface));
        cover.setClickable(true); // nothing under it takes a tap meanwhile
        cover.setVisibility(View.GONE);
        addContentView(cover, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dp = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("dash", MODE_PRIVATE);
        String name = Settings.Global.getString(getContentResolver(), Settings.Global.DEVICE_NAME);
        text(R.id.title, name == null || name.isEmpty() ? Build.MODEL : name);
        ring(R.id.ring_month).setOnLongClickListener(v -> configure(true));
        ring(R.id.ring_day).setOnLongClickListener(v -> configure(false));
        buildButtons();
    }

    // One UI sends this before the Recents transition, sometimes twice. Focus loss
    // alone also happens for dialogs and the notification shade.
    private final BroadcastReceiver recents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(intent.getAction())
                    && "recentapps".equals(intent.getStringExtra("reason")) && hasWindowFocus()) {
                showCover();
            }
        }
    };

    /** Back from another app or Recents (not the first start): cover the screen. */
    @Override
    protected void onRestart() {
        super.onRestart();
        showCover();
    }

    private void showCover() {
        cover.animate().cancel();
        cover.setAlpha(1f);
        cover.setVisibility(View.VISIBLE);
        cover.removeCallbacks(uncover);
        cover.postDelayed(uncover, COVER_MAX);
    }

    /** The system's transition that brought this screen back is over: wait SETTLE more, then lift. */
    @Override
    public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        cover.removeCallbacks(uncover);
        cover.postDelayed(uncover, SETTLE);
    }

    private void uncover() {
        cover.removeCallbacks(uncover);
        if (cover.getVisibility() != View.VISIBLE) return;
        cover.animate().alpha(0f).setDuration(FADE).withEndAction(() -> cover.setVisibility(View.GONE)).start();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Android 14 wants to know who may send it. Only the system can since Android 12.
        registerReceiver(recents, new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS),
                Build.VERSION.SDK_INT >= 33 ? RECEIVER_EXPORTED : 0);
        refreshButtons();
        samples.clear();
        Arrays.fill(peakDown, 0);
        Arrays.fill(peakUp, 0);
        peakPos = 0;
        ticks = 0;
        handler.post(tick);
    }

    @Override
    protected void onStop() {
        unregisterReceiver(recents);
        handler.removeCallbacks(tick);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeApps(false);
    }

    @Override
    public void onBackPressed() {
        if (appList != null) {
            closeApps(true);
            return;
        }
        if (!getIntent().hasCategory(Intent.CATEGORY_HOME)) super.onBackPressed();
    }

    // App cards (a 2x2 grid)

    private void buildButtons() {
        LinearLayout container = findViewById(R.id.buttons);
        int margin = getResources().getDimensionPixelSize(R.dimen.card_margin);
        LinearLayout row = null;
        for (int i = 0; i < SLOT.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                container.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            }
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackgroundResource(R.drawable.card);
            card.setPadding(px(18), 0, px(12), 0);
            ImageView icon = new ImageView(this);
            TextView label = new TextView(this);
            label.setTextColor(getColor(R.color.text));
            label.setTextSize(15);
            label.setSingleLine(true);
            card.addView(icon, new LinearLayout.LayoutParams(px(36), px(36)));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            ll.setMarginStart(px(12));
            card.addView(label, ll);
            icons[i] = icon;
            labels[i] = label;
            final int slot = i;
            card.setOnClickListener(v -> tapSlot(slot));
            card.setOnLongClickListener(v -> showApps(slot));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            cp.setMargins(margin, margin, margin, margin);
            row.addView(card, cp);
        }
    }

    /** Tap a slot: open its app, or pick one if the slot is empty. */
    private void tapSlot(int slot) {
        String flat = prefs.getString(SLOT[slot], null);
        if (flat == null) {
            showApps(slot);
            return;
        }
        if (ALL_APPS.equals(flat)) {
            showApps(BROWSE);
            return;
        }
        launch(ComponentName.unflattenFromString(flat));
    }

    private void launch(ComponentName app) {
        open(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app));
    }

    private void refreshButtons() {
        PackageManager pm = getPackageManager();
        for (int i = 0; i < SLOT.length; i++) {
            String flat = prefs.getString(SLOT[i], null);
            Drawable icon = getDrawable(R.drawable.add);
            CharSequence label = getString(R.string.add);
            boolean empty = true;
            if (ALL_APPS.equals(flat)) {
                icon = OneUiIcons.allApps(this);
                label = getString(R.string.all_apps);
                empty = false;
            } else if (flat != null) {
                try {
                    ActivityInfo a = pm.getActivityInfo(ComponentName.unflattenFromString(flat), 0);
                    icon = OneUiIcons.app(this, a.packageName, a.loadIcon(pm));
                    label = a.loadLabel(pm);
                    empty = false;
                } catch (PackageManager.NameNotFoundException e) {
                    prefs.edit().remove(SLOT[i]).apply(); // the pinned app is gone
                }
            }
            icons[i].setImageDrawable(icon);
            icons[i].setAlpha(empty ? 0.5f : 1f);
            labels[i].setText(label);
            labels[i].setTextColor(getColor(empty ? R.color.text_dim : R.color.text));
        }
    }

    /** The picker adds two choices above the same launcher list used for browsing. */
    private boolean showApps(int slot) {
        if (appList != null) return true;
        boolean picking = slot != BROWSE;
        ViewGroup content = findViewById(android.R.id.content);
        appList = getLayoutInflater().inflate(R.layout.app_list, content, false);
        ((TextView) appList.findViewById(R.id.list_title)).setText(picking ? R.string.pick_app : R.string.all_apps);
        appList.findViewById(R.id.back).setOnClickListener(v -> closeApps(true));
        ListView list = appList.findViewById(R.id.app_rows);
        if (picking) {
            list.addHeaderView(appRow(null, list, getString(R.string.no_app), OneUiIcons.noApp(this)), null, true);
            list.addHeaderView(appRow(null, list, getString(R.string.all_apps), OneUiIcons.allApps(this)), ALL_APPS, true);
            list.addHeaderView(getLayoutInflater().inflate(R.layout.app_divider, list, false), null, false);
        }
        PackageManager pm = getPackageManager();
        List<ResolveInfo> all = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        all.removeIf(a -> a.activityInfo.packageName.equals(getPackageName()));
        all.sort(new ResolveInfo.DisplayNameComparator(pm));
        list.setAdapter(new ArrayAdapter<ResolveInfo>(this, R.layout.app_row, all) {
            @Override
            public View getView(int position, View old, ViewGroup parent) {
                ResolveInfo app = getItem(position);
                Drawable icon = OneUiIcons.app(Dashboard.this, app.activityInfo.packageName, app.loadIcon(pm));
                return appRow(old, parent, app.loadLabel(pm), icon);
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            closeApps(picking); // Launching an app already has a system transition.
            if (item instanceof ResolveInfo) {
                ActivityInfo a = ((ResolveInfo) item).activityInfo;
                ComponentName component = new ComponentName(a.packageName, a.name);
                if (!picking) {
                    launch(component);
                    return;
                }
                item = component.flattenToString();
            }
            // A null value (No app) clears the slot.
            prefs.edit().putString(SLOT[slot], (String) item).apply();
            refreshButtons();
        });
        findViewById(R.id.home).setVisibility(View.GONE);
        content.addView(appList, content.indexOfChild(cover));
        enterPage(appList, 16);
        return true;
    }

    private TextView appRow(View old, ViewGroup parent, CharSequence label, Drawable icon) {
        TextView row = old == null ? (TextView) getLayoutInflater().inflate(R.layout.app_row, parent, false)
                : (TextView) old;
        row.setText(label);
        icon.setBounds(0, 0, px(38), px(38));
        row.setCompoundDrawablesRelative(icon, null, null, null);
        return row;
    }

    private void enterPage(View page, int offsetDp) {
        page.animate().cancel();
        page.setTranslationY(px(offsetDp));
        page.setAlpha(0.6f);
        page.animate().translationY(0f).alpha(1f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void closeApps(boolean animate) {
        if (appList == null) return;
        appList.animate().cancel();
        ((ViewGroup) appList.getParent()).removeView(appList);
        appList = null;
        View home = findViewById(R.id.home);
        home.setVisibility(View.VISIBLE);
        if (animate) enterPage(home, -10);
    }

    // Speed and its five-minute peaks

    private static long[] sample() {
        return new long[]{SystemClock.elapsedRealtime(), TrafficStats.getMobileRxBytes(), TrafficStats.getMobileTxBytes()};
    }

    private static float rate(long[] from, long[] to, int which) {
        return Math.max(0, to[which] - from[which]) * 1000f / Math.max(1, to[0] - from[0]);
    }

    private void speed() {
        long[] now = sample();
        samples.addLast(now);
        // Measure from the newest sample that is at least WINDOW old, also across a pause.
        while (samples.size() > 2) {
            long[] oldest = samples.removeFirst();
            if (now[0] - samples.peekFirst()[0] < WINDOW) {
                samples.addFirst(oldest);
                break;
            }
        }
        long[] first = samples.peekFirst();
        float down = rate(first, now, 1), up = rate(first, now, 2);
        peakDown[peakPos] = down;
        peakUp[peakPos] = up;
        peakPos = (peakPos + 1) % PEAK_N;
        float pd = 0, pu = 0;
        for (int i = 0; i < PEAK_N; i++) {
            pd = Math.max(pd, peakDown[i]);
            pu = Math.max(pu, peakUp[i]);
        }
        text(R.id.down, getString(R.string.rate, size((long) down)));
        text(R.id.up, getString(R.string.rate, size((long) up)));
        text(R.id.down_peak, getString(R.string.peak, size((long) pd)));
        text(R.id.up_peak, getString(R.string.peak, size((long) pu)));
    }

    // Data usage

    private void usage() {
        int cycleDay = prefs.getInt("cycle", 1);
        int monthGb = prefs.getInt("month_gb", 15);
        int dailyOverride = prefs.getInt("daily_gb", 0);
        worker.execute(() -> {
            long now = System.currentTimeMillis();
            Calendar today = Stats.midnight();
            long monthFrom = Stats.monthStart(cycleDay), dayFrom = today.getTimeInMillis();
            int dailyGb = dailyOverride > 0 ? dailyOverride : Stats.dailyQuotaGb(monthGb, today);
            long monthUsed = Stats.mobileBytes(this, monthFrom, now);
            long dayUsed = Stats.mobileBytes(this, dayFrom, now);
            runOnUiThread(() -> {
                usageAllowed = monthUsed >= 0;
                fillRing(ring(R.id.ring_month), monthUsed, monthGb * GB);
                fillRing(ring(R.id.ring_day), dayUsed, dailyGb * GB);
                text(R.id.month_range, range(monthFrom, monthEnd(monthFrom)));
                text(R.id.day_range, new SimpleDateFormat("dd.MM", Locale.US).format(new Date(dayFrom)));
            });
        });
    }

    private void fillRing(Ring ring, long used, long quota) {
        if (used < 0) {
            ring.set(0, getString(R.string.na), getString(R.string.allow), getColor(R.color.grid));
            return;
        }
        float fraction = quota > 0 ? (float) used / quota : 0;
        int color = getColor(quota > 0 && used >= quota ? R.color.over : R.color.accent);
        ring.set(fraction, gb(used), "/" + quota / GB + " GB", color);
    }

    /** Hold a usage ring: grant access if it is missing, else set the quota. */
    private boolean configure(boolean month) {
        if (!usageAllowed) {
            open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            return true;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(24), px(8), px(24), 0);
        int monthGb = prefs.getInt("month_gb", 15);
        int current = month ? monthGb : prefs.getInt("daily_gb", Stats.dailyQuotaGb(monthGb, Calendar.getInstance()));
        EditText quota = number(current);
        box.addView(caption(R.string.quota_gb));
        box.addView(quota);
        EditText day = month ? number(prefs.getInt("cycle", 1)) : null;
        if (month) {
            box.addView(caption(R.string.reset_day));
            box.addView(day);
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(this);
        if (!month) {
            dialog.setNeutralButton(R.string.auto_quota, (d, w) -> {
                prefs.edit().remove("daily_gb").apply();
                usage();
            });
        }
        dialog.setTitle(month ? R.string.edit_month : R.string.edit_day)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    SharedPreferences.Editor e = prefs.edit();
                    e.putInt(month ? "month_gb" : "daily_gb", clamp(quota, 1, 100000, month ? 15 : current));
                    if (month) e.putInt("cycle", clamp(day, 1, 28, 1));
                    e.apply();
                    usage();
                }).show();
        return true;
    }

    private EditText number(int value) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(value));
        return e;
    }

    private TextView caption(int text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(R.color.text_dim));
        t.setTextSize(13);
        t.setPadding(0, px(8), 0, 0);
        return t;
    }

    private static int clamp(EditText field, int low, int high, int fallback) {
        try {
            return Math.max(low, Math.min(high, Integer.parseInt(field.getText().toString().trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private long monthEnd(long from) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(from);
        c.add(Calendar.MONTH, 1);
        c.add(Calendar.DAY_OF_YEAR, -1);
        return c.getTimeInMillis();
    }

    private String range(long from, long to) {
        SimpleDateFormat f = new SimpleDateFormat("dd.MM", Locale.US);
        return f.format(new Date(from)) + "\u2013" + f.format(new Date(to));
    }

    private String gb(long bytes) {
        return String.format(Locale.US, "%.2f GB", (double) bytes / GB);
    }

    // Shared

    private void open(Intent intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }

    private Ring ring(int id) {
        return findViewById(id);
    }

    private int px(int size) {
        return Math.round(size * dp);
    }

    private String size(long bytes) {
        return Formatter.formatFileSize(this, bytes);
    }

    private void text(int id, CharSequence value) {
        ((TextView) findViewById(id)).setText(value);
    }
}
