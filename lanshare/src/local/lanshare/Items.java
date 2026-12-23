package local.lanshare;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The files and texts that can be sent. */
final class Items {
    private Items() { }

    static Transfer.Source text(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new Transfer.Source() {
            @Override public String name() {
                return "text";
            }

            @Override public long size() {
                return bytes.length;
            }

            @Override public boolean isText() {
                return true;
            }

            @Override public InputStream open() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }

    static Transfer.Source file(ContentResolver resolver, Uri uri) {
        String name = null;
        long size = -1;
        try (Cursor row = resolver.query(uri, null, null, null, null)) {
            if (row != null && row.moveToFirst()) {
                int nameAt = row.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeAt = row.getColumnIndex(OpenableColumns.SIZE);
                if (nameAt >= 0) name = row.getString(nameAt);
                if (sizeAt >= 0 && !row.isNull(sizeAt)) size = row.getLong(sizeAt);
            }
        } catch (RuntimeException ignored) {
            // Some apps only let the content be read.
        }
        if (name == null) name = uri.getLastPathSegment() == null ? "file" : uri.getLastPathSegment();
        String finalName = name;
        long finalSize = size;
        return new Transfer.Source() {
            @Override public String name() {
                return finalName;
            }

            @Override public long size() {
                return finalSize;
            }

            @Override public boolean isText() {
                return false;
            }

            @Override public InputStream open() throws IOException {
                InputStream in = resolver.openInputStream(uri);
                if (in == null) throw new IOException("Cannot read " + finalName);
                return in;
            }
        };
    }
}
