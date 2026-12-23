package local.lanshare;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.format.DateFormat;
import android.text.format.Formatter;

import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Describes a request for the log and the notifications. */
final class Words {
    private static final int LONGEST_LINK = 2000, PREVIEW = 300;

    private Words() { }

    /** The received text, or what is offered. */
    static String what(Context context, Request r) {
        if (r.text != null) return r.text.trim().substring(0, Math.min(PREVIEW, r.text.trim().length()));
        return r.isText ? context.getString(R.string.a_text)
                : r.count == 1 ? r.name : context.getString(R.string.files, r.count);
    }

    /** What to send, before there is a request. */
    static String offer(Context context, List<Transfer.Source> items) {
        Request r = new Request(0, false);
        Transfer.describe(r, items);
        return join(what(context, r), size(context, r));
    }

    static String detail(Context context, Request r) {
        return join(DateFormat.getTimeFormat(context).format(new Date(r.id)),
                context.getString(r.incoming ? R.string.from : R.string.to, r.peer), state(context, r));
    }

    static String state(Context context, Request r) {
        switch (r.state) {
            case CONNECTING: return context.getString(R.string.connecting);
            case WAITING: return r.incoming ? size(context, r) : context.getString(R.string.waiting);
            case RUNNING: return r.total < 0 ? bytes(context, r.done)
                    : context.getString(R.string.progress, bytes(context, r.done), bytes(context, r.total));
            case DONE: return r.incoming ? r.isText ? "" : size(context, r) : context.getString(R.string.sent);
            case DECLINED: return context.getString(R.string.declined);
            case EXPIRED: return context.getString(R.string.expired);
            case BUSY: return context.getString(R.string.busy);
            case CANCELLED: return context.getString(R.string.cancelled);
            case LOST: return context.getString(R.string.lost);
            default: return r.error.isEmpty() ? context.getString(R.string.failed) : context.getString(R.string.failed_because, r.error);
        }
    }

    private static String join(String... parts) {
        StringBuilder all = new StringBuilder();
        for (String part : parts) if (!part.isEmpty()) all.append(all.length() == 0 ? "" : " \u00B7 ").append(part);
        return all.toString();
    }

    private static String size(Context context, Request r) {
        return r.total < 0 ? context.getString(R.string.unknown_size) : bytes(context, r.total);
    }

    private static String bytes(Context context, long bytes) {
        return Formatter.formatShortFileSize(context, bytes).replace(' ', '\u00A0');
    }

    /** Out of 1000. */
    static int progress(Request r) {
        return r.total <= 0 ? 0 : (int) Math.min(1000, r.done * 1000.0 / r.total);
    }

    /** Opens the received link or files. Null for a text that is not a link. */
    static Intent open(Context context, Request r) {
        if (r.isText) {
            String text = r.text == null ? "" : r.text.trim();
            return text.length() <= LONGEST_LINK && text.matches("(?i)https?://\\S+")
                    ? new Intent(Intent.ACTION_VIEW, Uri.parse(text)) : null;
        }
        Intent downloads = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
        // Installing needs a permission this app does not have. The Files app can do it.
        if (r.place == null || r.name.toLowerCase(Locale.ROOT).endsWith(".apk")) return downloads;
        Intent file = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(r.place), Downloads.type(r.name))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return file.resolveActivity(context.getPackageManager()) == null ? downloads : file;
    }
}
