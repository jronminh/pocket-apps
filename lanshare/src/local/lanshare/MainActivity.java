package local.lanshare;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The only screen. Other phones can find this one while it is open and a while after. */
public final class MainActivity extends Activity {
    private static final int PICK = 1;
    private static final long SWEEP_AFTER = 5000;

    static boolean visible;

    private final Runnable screen = this::refresh;
    private final List<Transfer.Source> items = new ArrayList<>();
    private Hub hub;
    private String chosenText;
    private ClipData files;
    private String shownPeers;
    private Transfer shownTransfer;
    private long openedAt;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        hub = Hub.get(this);
        findViewById(R.id.files).setOnClickListener(v -> pick());
        findViewById(R.id.text).setOnClickListener(v -> ask(R.string.write_text, chosenText, true, this::choose));
        findViewById(R.id.clear).setOnClickListener(v -> choose(""));
        findViewById(R.id.rename).setOnClickListener(v -> ask(R.string.rename, hub.name(), false, hub::rename));
        findViewById(R.id.known).setOnClickListener(v -> showKnown());
        findViewById(R.id.sweep).setOnClickListener(v -> {
            hub.engine.sweep();
            openedAt = System.currentTimeMillis();
            refresh();
        });
        if (state == null) take(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        take(intent);
        refresh();
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        openedAt = System.currentTimeMillis();
        getSystemService(NotificationManager.class).cancel(2);
        // Broadcasts are not heard reliably with the screen off.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hub.show(screen);
        findViewById(R.id.sweep).postDelayed(screen, SWEEP_AFTER);
    }

    @Override
    protected void onStop() {
        visible = false;
        hub.hide(screen);
        super.onStop();
    }

    // What to send

    @SuppressWarnings("deprecation")
    private void take(Intent intent) {
        String action = intent.getAction();
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            List<Uri> several = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (several != null) uris.addAll(several);
        } else {
            return;
        }
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (uris.isEmpty() && text != null) choose(text.toString());
        else choose(uris);
    }

    private void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, PICK);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_app));
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || result != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        for (int i = 0; clip != null && i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        if (clip == null) uris.add(data.getData());
        choose(uris);
    }

    private void choose(List<Uri> uris) {
        items.clear();
        chosenText = null;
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
        if (items.isEmpty()) toast(getString(R.string.cannot_read));
        refresh();
    }

    private void choose(String text) {
        Transfer.Source item = Items.text(text);
        if (item.size() > Transfer.MAX_TEXT) {
            toast(getString(R.string.text_too_long));
            return;
        }
        items.clear();
        files = null;
        chosenText = text.trim().isEmpty() ? null : text;
        if (chosenText != null) items.add(item);
        refresh();
    }

    private void send(Peer peer) {
        if (items.isEmpty()) toast(getString(R.string.choose_first));
        else if (!hub.send(peer, new ArrayList<>(items), files)) toast(getString(R.string.busy_here));
    }

    // What is shown

    private void refresh() {
        if (!visible) return;
        showTransfer(hub.engine.current());

        String chosen = getString(R.string.nothing_chosen);
        if (chosenText != null) {
            chosen = chosenText;
        } else if (!items.isEmpty()) {
            long size = 0;
            for (Transfer.Source item : items) size = size < 0 || item.size() < 0 ? -1 : size + item.size();
            chosen = items.size() == 1 ? items.get(0).name() : Words.files(this, items.size());
            if (size >= 0) chosen = getString(R.string.with_size, chosen, Words.size(this, size));
        }
        text(R.id.chosen, chosen);
        show(R.id.clear, !items.isEmpty());

        List<Peer> peers = hub.engine.peers();
        StringBuilder key = new StringBuilder();
        for (Peer peer : peers) key.append(hub.known.knows(peer)).append(peer.id).append(peer.address).append(peer.port).append(peer.name).append('\n');
        // Rebuild only when needed, so that a tap is not lost.
        if (!key.toString().equals(shownPeers)) {
            shownPeers = key.toString();
            LinearLayout list = findViewById(R.id.peers);
            list.removeAllViews();
            for (Peer peer : peers) {
                TextView row = (TextView) LayoutInflater.from(this).inflate(R.layout.peer, list, false);
                row.setText(hub.known.knows(peer) ? peer.name : getString(R.string.new_phone, peer.name));
                row.setOnClickListener(v -> send(peer));
                list.addView(row);
            }
        }
        boolean offline = hub.links().isEmpty();
        text(R.id.status, getString(hub.cannotListen ? R.string.cannot_listen
                : offline ? R.string.no_network : R.string.searching));
        show(R.id.status, peers.isEmpty());
        show(R.id.sweep, peers.isEmpty() && !offline && !hub.cannotListen
                && System.currentTimeMillis() - openedAt >= SWEEP_AFTER);
        text(R.id.own_name, getString(R.string.this_phone, hub.name()));
    }

    private void showTransfer(Transfer t) {
        show(R.id.transfer, t != null);
        if (t == null) return;
        Transfer.State state = t.state;
        boolean done = state == Transfer.State.DONE && t.incoming, gotText = done && t.isText;
        text(R.id.title, Words.title(this, t));
        text(R.id.detail, Words.detail(this, t));
        boolean pairing = state == Transfer.State.PAIRING, asking = t.asking();
        show(R.id.detail, !Words.detail(this, t).isEmpty());
        show(R.id.code, pairing);
        show(R.id.code_help, pairing);
        if (pairing) text(R.id.code, Words.code(t));
        show(R.id.progress, state == Transfer.State.RUNNING);
        ProgressBar progress = findViewById(R.id.progress);
        progress.setIndeterminate(t.total < 0);
        progress.setProgress(Words.progress(t));

        Button no = findViewById(R.id.no);
        Button yes = findViewById(R.id.yes);
        no.setText(t.active() ? R.string.cancel : R.string.close);
        no.setOnClickListener(v -> {
            if (asking) t.answer(false);
            else if (t.active()) t.cancel();
            else hub.engine.dismiss();
        });
        show(R.id.copy, gotText);
        findViewById(R.id.copy).setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(null, t.text));
            toast(getString(R.string.copied));
        });
        show(R.id.yes, asking || done && (!gotText || link(t.text) != null));
        yes.setText(asking ? R.string.codes_match : R.string.open);
        yes.setOnClickListener(v -> {
            if (asking) t.answer(true);
            else open(t);
        });
        if (t != shownTransfer) {
            shownTransfer = t;
            ScrollView scroll = findViewById(R.id.scroll);
            scroll.post(() -> scroll.smoothScrollTo(0, 0));
        }
    }

    /** The text as a web address, or null. */
    private static Uri link(String text) {
        String trimmed = text.trim();
        return trimmed.matches("(?i)https?://\\S+") ? Uri.parse(trimmed) : null;
    }

    private void open(Transfer t) {
        Intent folder = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
        Uri file = hub.downloads.last;
        try {
            if (t.isText) {
                startActivity(new Intent(Intent.ACTION_VIEW, link(t.text)));
            } else if (t.count > 1 || file == null || t.firstName.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                // Installing needs a permission this app does not have. The Files app can do it.
                startActivity(folder);
            } else {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(file, Downloads.type(t.firstName))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            }
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_app));
        }
    }

    /** Tap a paired phone to forget it. */
    private void showKnown() {
        List<String> keys = new ArrayList<>(), names = new ArrayList<>();
        hub.known.all().forEach((key, name) -> {
            keys.add(key);
            names.add(getString(R.string.known_row, name, key.substring(0, 8)));
        });
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setNegativeButton(R.string.close, null);
        if (keys.isEmpty()) {
            dialog.setTitle(R.string.known).setMessage(R.string.none_known).show();
            return;
        }
        dialog.setTitle(R.string.known_help).setItems(names.toArray(new String[0]), (d, which) ->
                new AlertDialog.Builder(this).setMessage(getString(R.string.forget_question, names.get(which)))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.forget, (d2, w) -> {
                            hub.known.forget(keys.get(which));
                            refresh();
                        }).show()).show();
    }

    // Small helpers

    private void ask(int title, String value, boolean lines, Consumer<String> done) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (lines ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        input.setMaxLines(8);
        input.setText(value);
        FrameLayout frame = new FrameLayout(this);
        int side = (int) (20 * getResources().getDisplayMetrics().density);
        frame.setPadding(side, 0, side, 0);
        frame.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(frame)
                .setPositiveButton(android.R.string.ok, (d, which) -> done.accept(input.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        input.requestFocus();
    }

    private void text(int id, String value) {
        TextView view = findViewById(id);
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private void show(int id, boolean show) {
        findViewById(id).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
