package local.lanshare;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/** Saves received files in Download/LAN Share, which needs no storage permission. */
final class Downloads implements Transfer.Storage {
    private final ContentResolver resolver;
    /** The last file saved, for the Open button. */
    volatile Uri last;

    Downloads(Context context) {
        resolver = context.getContentResolver();
    }

    static String type(String name) {
        String end = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(end);
        return type == null ? "application/octet-stream" : type;
    }

    @Override
    public Transfer.Sink create(String name) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, type(name));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LAN Share");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Cannot create " + name);
        OutputStream out;
        try {
            out = resolver.openOutputStream(uri);
            if (out == null) throw new IOException("Cannot write " + name);
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null);
            throw e;
        }
        return new Transfer.Sink() {
            @Override public OutputStream stream() {
                return out;
            }

            @Override public void commit() throws IOException {
                out.close();
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(uri, ready, null, null);
                last = uri;
            }

            @Override public void abort() {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // The file is deleted next.
                }
                try {
                    resolver.delete(uri, null, null);
                } catch (RuntimeException ignored) {
                    // Android removes unfinished files after a week.
                }
            }
        };
    }
}
