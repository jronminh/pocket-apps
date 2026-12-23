package local.lanshare;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Shows one transfer and its buttons, on either screen. */
final class TransferCard {
    private final Activity activity;
    private final Runnable close;

    /** Close runs when the user closes the card of a transfer that has ended. */
    TransferCard(Activity activity, Runnable close) {
        this.activity = activity;
        this.close = close;
    }

    void show(Transfer t) {
        show(R.id.transfer, t != null);
        if (t == null) return;
        Transfer.State state = t.state;
        boolean pairing = state == Transfer.State.PAIRING, asking = t.asking();
        boolean done = state == Transfer.State.DONE && t.incoming, gotText = done && t.isText;
        String detail = Words.detail(activity, t);
        text(R.id.title, Words.title(activity, t));
        text(R.id.detail, detail);
        show(R.id.detail, !detail.isEmpty());
        show(R.id.code, pairing);
        show(R.id.code_help, pairing);
        if (pairing) text(R.id.code, Words.code(t));
        show(R.id.progress, state == Transfer.State.RUNNING);
        ProgressBar progress = activity.findViewById(R.id.progress);
        progress.setIndeterminate(t.total < 0);
        progress.setProgress(Words.progress(t));

        Button no = activity.findViewById(R.id.no), yes = activity.findViewById(R.id.yes);
        no.setText(t.active() ? R.string.cancel : R.string.close);
        no.setOnClickListener(v -> {
            if (asking) t.answer(false);
            else if (t.active()) t.cancel();
            else close.run();
        });
        show(R.id.copy, gotText);
        activity.findViewById(R.id.copy).setOnClickListener(v -> {
            activity.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(null, t.text));
            toast(R.string.copied);
        });
        show(R.id.yes, asking || done && (!gotText || link(t.text) != null));
        yes.setText(asking ? R.string.codes_match : R.string.open);
        yes.setOnClickListener(v -> {
            if (asking) t.answer(true);
            else open(t);
        });
    }

    /** The text as a web address, or null. */
    private static Uri link(String text) {
        String trimmed = text.trim();
        return trimmed.matches("(?i)https?://\\S+") ? Uri.parse(trimmed) : null;
    }

    private void open(Transfer t) {
        Uri file = Hub.get(activity).downloads.last;
        try {
            if (t.isText) {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, link(t.text)));
            } else if (t.count > 1 || file == null || t.firstName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                // Installing needs a permission this app does not have. The Files app can do it.
                activity.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
            } else {
                activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(file, Downloads.type(t.firstName))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            }
        } catch (ActivityNotFoundException e) {
            toast(R.string.no_app);
        }
    }

    private void text(int id, String value) {
        TextView view = activity.findViewById(id);
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private void show(int id, boolean show) {
        activity.findViewById(id).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void toast(int text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
