package local.lanshare;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Chooses the phone for something shared from another app, and closes when it is sent. */
public final class SendActivity extends Activity {
    private static final int LOOK_AGAIN = 1000, FIRST_SWEEP = 5000, NEXT_SWEEP = 20000;

    private final Runnable screen = this::refresh, look = this::look;
    private final List<Transfer.Source> items = new ArrayList<>();
    private ClipData files;
    private Hub hub;
    private TransferCard card;
    private LinearLayout list;
    private TextView status;
    private Transfer mine;
    private String shownPeers;
    private long sweepAt;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String text = take(getIntent());
        if (items.isEmpty()) {
            finish();
            return;
        }
        setContentView(R.layout.send);
        hub = Hub.get(this);
        card = new TransferCard(this, () -> {
            mine = null;
            hub.engine.dismiss();
        });
        list = findViewById(R.id.peers);
        status = findViewById(R.id.status);

        long size = 0;
        for (Transfer.Source item : items) size = size < 0 || item.size() < 0 ? -1 : size + item.size();
        String what = Words.files(this, items.size());
        if (size >= 0) what = getString(R.string.with_size, what, Words.size(this, size));
        setTitle(text != null ? getString(R.string.send_text) : getString(R.string.send_what, what));
        this.<TextView>findViewById(R.id.preview).setText(text != null ? text : items.get(0).name()
                + (items.size() > 1 ? ", \u2026" : ""));
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (hub == null) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sweepAt = SystemClock.elapsedRealtime() + FIRST_SWEEP;
        hub.show(screen, false);
        look();
    }

    @Override
    protected void onStop() {
        if (hub != null) {
            status.removeCallbacks(look);
            hub.hide(screen);
        }
        super.onStop();
    }

    /** Fills the items. Returns the text if there is one and no files. */
    @SuppressWarnings("deprecation")
    private String take(Intent intent) {
        List<Uri> uris = new ArrayList<>();
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (Intent.ACTION_PROCESS_TEXT.equals(intent.getAction())) {
            text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            List<Uri> several = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (several != null) uris.addAll(several);
        } else {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
        }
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
        if (!items.isEmpty()) return null;
        if (!uris.isEmpty() || text == null || text.toString().trim().isEmpty()) {
            toast(getString(R.string.cannot_read));
            return null;
        }
        Transfer.Source item = Items.text(text.toString());
        if (item.size() > Transfer.MAX_TEXT) toast(getString(R.string.text_too_long));
        else items.add(item);
        return text.toString();
    }

    private void send(Peer peer) {
        mine = hub.send(peer, new ArrayList<>(items), files);
        if (mine == null) toast(getString(R.string.busy_here));
        refresh();
    }

    private void look() {
        long now = SystemClock.elapsedRealtime();
        if (now >= sweepAt && hub.engine.peers().isEmpty()) {
            hub.engine.sweep();
            sweepAt = now + NEXT_SWEEP;
        }
        refresh();
        status.postDelayed(look, LOOK_AGAIN);
    }

    private void refresh() {
        if (isFinishing()) return;
        if (mine != null && mine.state == Transfer.State.DONE) {
            toast(Words.title(this, mine));
            hub.engine.dismiss();
            finish();
            return;
        }
        // Another phone may ask to pair while this screen is open.
        Transfer current = hub.engine.current();
        Transfer shown = mine != null ? mine : current != null && current.active() ? current : null;
        card.show(shown);
        findViewById(R.id.choose).setVisibility(shown == null ? View.VISIBLE : View.GONE);

        List<Peer> peers = hub.engine.peers();
        StringBuilder key = new StringBuilder();
        for (Peer peer : peers) {
            key.append(hub.known.knows(peer)).append(peer.id).append(peer.address).append(peer.port).append(peer.name).append('\n');
        }
        // Rebuild only when needed, so that a tap is not lost.
        if (!key.toString().equals(shownPeers)) {
            shownPeers = key.toString();
            list.removeAllViews();
            for (Peer peer : peers) {
                TextView row = (TextView) LayoutInflater.from(this).inflate(R.layout.peer, list, false);
                row.setText(hub.known.knows(peer) ? peer.name : getString(R.string.new_phone, peer.name));
                row.setOnClickListener(v -> send(peer));
                list.addView(row);
            }
        }
        status.setText(hub.cannotListen ? R.string.cannot_listen
                : hub.links().isEmpty() ? R.string.no_network : R.string.searching);
        status.setVisibility(peers.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
