package local.lanshare;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The only screen: a switch, the phones on this network, and a log with one line for each request. */
public final class MainActivity extends Activity {
    private static final int LOOK_AGAIN = 1000, FIRST_SWEEP = 5000, NEXT_SWEEP = 20000, SETTLE = 600;

    private final Runnable screen = this::refresh, look = this::look;
    /** What another app shared, until a phone is tapped. */
    private final List<Transfer.Source> items = new ArrayList<>();
    private final Map<Request, View> rows = new HashMap<>();
    private ClipData files;
    private Hub hub;
    private Switch on;
    private TextView name, problem, searching;
    private LinearLayout phones, log;
    private String shownPhones;
    private int shownProblem = -1;
    private long sweepAt, movedAt;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        hub = Hub.get(this);
        if (hub.firstOpen() && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
        on = findViewById(R.id.on);
        name = findViewById(R.id.name);
        problem = findViewById(R.id.problem);
        searching = findViewById(R.id.searching);
        phones = findViewById(R.id.phones);
        log = findViewById(R.id.log);
        on.setChecked(hub.on());
        on.setOnCheckedChangeListener((view, checked) -> hub.setOn(checked));
        findViewById(R.id.drop).setOnClickListener(v -> drop());
        if ((getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) take(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        take(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Broadcasts are not heard reliably with the screen off.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sweepAt = SystemClock.elapsedRealtime() + FIRST_SWEEP;
        hub.show(screen);
        look();
    }

    @Override
    protected void onStop() {
        log.removeCallbacks(look);
        hub.hide(screen);
        super.onStop();
    }

    /** Nothing reports a lost network, so look for one now and then. */
    private void look() {
        long now = SystemClock.elapsedRealtime();
        if (now >= sweepAt && hub.engine.peers().isEmpty()) {
            hub.engine.sweep();
            sweepAt = now + NEXT_SWEEP;
        }
        refresh();
        log.postDelayed(look, LOOK_AGAIN);
    }

    // What to send

    @SuppressWarnings("deprecation")
    private void take(Intent intent) {
        String action = intent.getAction();
        List<Uri> uris = new ArrayList<>();
        CharSequence text = null;
        if (Intent.ACTION_PROCESS_TEXT.equals(action)) {
            text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            List<Uri> several = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (several != null) uris.addAll(several);
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        } else {
            return;
        }
        items.clear();
        files = null;
        for (Uri uri : uris) {
            // A file path could point at this app's own data.
            if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) continue;
            if (items.size() == Transfer.MAX_ITEMS) {
                toast(getString(R.string.too_many, Transfer.MAX_ITEMS));
                break;
            }
            items.add(Items.file(getContentResolver(), uri));
            if (files == null) files = ClipData.newRawUri(null, uri);
            else files.addItem(new ClipData.Item(uri));
        }
        if (items.isEmpty() && uris.isEmpty() && text != null && !text.toString().trim().isEmpty()) {
            Transfer.Source item = Items.text(text.toString());
            if (item.size() <= Transfer.MAX_TEXT) items.add(item);
            else toast(getString(R.string.text_too_long));
        } else if (items.isEmpty()) {
            toast(getString(R.string.cannot_read));
        }
        if (items.isEmpty()) return;
        this.<TextView>findViewById(R.id.what).setText(items.get(0).isText() ? text.toString().trim() : Words.offer(this, items));
        findViewById(R.id.outbox).setVisibility(View.VISIBLE);
        findViewById(R.id.scroll).scrollTo(0, 0);
    }

    private void drop() {
        items.clear();
        files = null;
        // Not again when the screen is made anew.
        setIntent(new Intent(this, MainActivity.class));
        findViewById(R.id.outbox).setVisibility(View.GONE);
    }

    private void send(Peer peer) {
        if (items.isEmpty()) {
            toast(getString(R.string.how_to_send));
            return;
        }
        hub.send(peer, new ArrayList<>(items), files);
        drop();
        refresh();
    }

    // The screen

    private void refresh() {
        on.setChecked(hub.on());
        text(name, getString(R.string.as, hub.name()));
        boolean silent = !getSystemService(NotificationManager.class).areNotificationsEnabled();
        int text = hub.cannotListen ? R.string.cannot_listen : hub.links().isEmpty() ? R.string.no_network
                : !hub.on() ? R.string.off : silent ? R.string.silent : 0;
        // Every change is told to accessibility services, so only when there is one.
        if (text != shownProblem) {
            shownProblem = text;
            problem.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
            if (text != 0) problem.setText(text);
            problem.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
            problem.setClickable(text == R.string.silent);
        }
        showPhones();
        showLog();
    }

    private void showPhones() {
        List<Peer> peers = hub.engine.peers();
        StringBuilder now = new StringBuilder();
        for (Peer peer : peers) now.append(peer.id).append(peer.address).append(peer.port).append(peer.name).append('\n');
        // Rebuild only when needed, so that a tap is not lost.
        if (now.toString().equals(shownPhones)) return;
        shownPhones = now.toString();
        movedAt = SystemClock.elapsedRealtime();
        phones.removeAllViews();
        for (Peer peer : peers) {
            TextView row = (TextView) getLayoutInflater().inflate(R.layout.phone, phones, false);
            row.setText(peer.name);
            row.setOnClickListener(v -> {
                if (settled()) send(peer);
            });
            phones.addView(row);
        }
        searching.setVisibility(peers.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** False just after lines moved, when a tap may be meant for another one. */
    private boolean settled() {
        return SystemClock.elapsedRealtime() - movedAt > SETTLE;
    }

    private void showLog() {
        List<Request> lines = hub.log.all();
        rows.entrySet().removeIf(row -> {
            if (lines.contains(row.getKey())) return false;
            log.removeView(row.getValue());
            movedAt = SystemClock.elapsedRealtime();
            return true;
        });
        for (int i = 0; i < lines.size(); i++) {
            Request r = lines.get(i);
            View row = rows.get(r);
            if (row == null) {
                row = getLayoutInflater().inflate(R.layout.request, log, false);
                rows.put(r, row);
                log.addView(row, i);
                movedAt = SystemClock.elapsedRealtime();
            }
            fill(row, r);
        }
        findViewById(R.id.nothing).setVisibility(lines.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void fill(View row, Request r) {
        Request.State state = r.state;
        // Progress changes often. Everything else changes with the state.
        text(row, R.id.detail, Words.detail(this, r));
        ProgressBar progress = row.findViewById(R.id.progress);
        progress.setProgress(Words.progress(r));
        if (state == row.getTag()) return;
        row.setTag(state);
        text(row, R.id.title, Words.what(this, r));
        ImageView way = row.findViewById(R.id.way);
        way.setRotation(r.incoming ? 180 : 0);
        progress.setIndeterminate(r.total < 0);
        progress.setVisibility(state == Request.State.RUNNING ? View.VISIBLE : View.GONE);

        boolean asking = r.asking(), arrived = r.incoming && state == Request.State.DONE;
        View yes = row.findViewById(R.id.yes), no = row.findViewById(R.id.no);
        yes.setVisibility(asking ? View.VISIBLE : View.GONE);
        yes.setOnClickListener(v -> {
            if (!settled()) return;
            yes.setEnabled(false);
            no.setEnabled(false);
            r.transfer.accept();
        });
        no.setEnabled(true);
        no.setVisibility(r.active() ? View.VISIBLE : View.GONE);
        no.setContentDescription(getText(asking ? R.string.decline : R.string.cancel));
        no.setOnClickListener(v -> {
            if (settled()) r.transfer.cancel();
        });
        TextView act = row.findViewById(R.id.act);
        Intent open = arrived ? Words.open(r) : null;
        act.setVisibility(arrived ? View.VISIBLE : View.GONE);
        act.setText(open != null ? R.string.open : R.string.copy);
        act.setOnClickListener(v -> {
            if (!settled()) return;
            if (open != null) open(open, !r.isText);
            else copy(r);
        });
        row.setOnClickListener(r.active() ? null : v -> {
            if (settled()) details(r);
        });
        row.setClickable(!r.active());
    }

    private void details(Request r) {
        String place = r.incoming && r.finished > 0 ? "\n" + getString(R.string.saved_in, r.finished, r.count) : "";
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(getString(r.incoming ? R.string.from : R.string.to, r.peer))
                .setMessage(r.text != null ? r.text : Words.what(this, r) + "\n" + Words.state(this, r) + place)
                .setNegativeButton(R.string.close, null)
                .setNeutralButton(R.string.remove, (d, w) -> {
                    try {
                        hub.log.remove(r);
                    } catch (IOException e) {
                        toast(getString(R.string.failed));
                    }
                    refresh();
                });
        if (r.text != null) dialog.setPositiveButton(R.string.copy, (d, w) -> copy(r));
        dialog.show();
    }

    private void copy(Request r) {
        try {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(null, r.text));
            toast(getString(R.string.copied));
        } catch (RuntimeException e) {
            toast(getString(R.string.text_too_long));
        }
    }

    /** A file that no app opens is still shown in the list of downloads. */
    private void open(Intent intent, boolean file) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            if (file) open(Words.downloads(), false);
            else toast(getString(R.string.no_app));
        }
    }

    private static void text(View row, int id, String value) {
        text(row.<TextView>findViewById(id), value);
    }

    private static void text(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
