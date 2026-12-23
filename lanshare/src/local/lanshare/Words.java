package local.lanshare;

import android.content.Context;
import android.text.format.Formatter;

/** Describes a transfer for the screen and the notification. */
final class Words {
    private Words() { }

    static String title(Context context, Transfer t) {
        switch (t.state) {
            case CONNECTING: return context.getString(R.string.connecting, t.peer);
            case PAIRING: return context.getString(t.asking() ? R.string.pair_with : R.string.pairing, t.peer);
            case DECLINED: return context.getString(R.string.declined);
            case IMPOSTOR: return context.getString(R.string.impostor, t.peer);
            case RUNNING: return context.getString(t.incoming ? R.string.receiving : R.string.sending, t.peer);
            case DONE: return context.getString(t.incoming ? R.string.received : R.string.sent, t.peer);
            case BUSY: return context.getString(R.string.busy, t.peer);
            case CANCELLED: return context.getString(R.string.cancelled);
            case LOST: return context.getString(R.string.lost, t.peer);
            default: return context.getString(R.string.failed);
        }
    }

    static String code(Transfer t) {
        return t.code.substring(0, 3) + " " + t.code.substring(3);
    }

    static String detail(Context context, Transfer t) {
        if (t.state == Transfer.State.PAIRING) {
            return t.nameUsed ? context.getString(R.string.name_used, t.peer) : "";
        }
        if (t.state == Transfer.State.IMPOSTOR) return context.getString(R.string.impostor_help);
        // It ended before the other phone said what it wants to send.
        if (t.count == 0) return t.error;
        String what = t.isText ? context.getString(R.string.a_text) : t.count == 1 ? t.firstName : files(context, t.count);
        switch (t.state) {
            case RUNNING:
                return what + "\n" + (t.total < 0 ? size(context, t.done)
                        : context.getString(R.string.progress, size(context, t.done), size(context, t.total)));
            case DONE:
                if (t.text != null && t.isText) return t.text;
                return t.incoming ? what + "\n" + context.getString(R.string.saved_in) : what;
            case FAILED:
                return t.error;
            case LOST:
            case CANCELLED:
                return t.incoming && t.finished > 0 ? context.getString(R.string.some_saved, t.finished) : what;
            default:
                return t.total < 0 || t.isText ? what : context.getString(R.string.with_size, what, size(context, t.total));
        }
    }

    static String files(Context context, int count) {
        return count == 1 ? context.getString(R.string.one_file) : context.getString(R.string.files, count);
    }

    static String size(Context context, long bytes) {
        return Formatter.formatShortFileSize(context, bytes);
    }

    /** Out of 1000. */
    static int progress(Transfer t) {
        return t.total <= 0 ? 0 : (int) Math.min(1000, t.done * 1000.0 / t.total);
    }
}
