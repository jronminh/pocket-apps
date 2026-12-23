package local.pyrunner;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** A picked document as a file that Python can open. */
final class Script {
    private static final int COMPARE_LIMIT = 1024 * 1024;

    final File file;
    /** True when the original could not be reached by path, or storage was denied. */
    final boolean copy;

    private Script(File file, boolean copy) {
        this.file = file;
        this.copy = copy;
    }

    /** Reads the document. Not for the main thread. */
    static Script open(Context context, Uri uri) throws IOException {
        if (context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            File original = locate(context, uri);
            if (original != null && sameFile(context, uri, original)) return new Script(original, false);
        }
        File folder = new File(context.getCacheDir(), "script");
        PythonHome.delete(folder);
        if (!folder.mkdirs()) throw new IOException("Cannot create " + folder);
        File file = new File(folder, name(context, uri));
        try (InputStream in = input(context, uri); OutputStream out = new FileOutputStream(file)) {
            PythonHome.copy(in, out);
        }
        return new Script(file, true);
    }

    private static InputStream input(Context context, Uri uri) throws IOException {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new FileNotFoundException(uri.toString());
        return in;
    }

    private static File locate(Context context, Uri uri) throws IOException {
        File file;
        if ("com.android.externalstorage.documents".equals(uri.getAuthority())) {
            String[] id = DocumentsContract.getDocumentId(uri).split(":", 2);
            if (id.length != 2) return null;
            File volume = "primary".equals(id[0]) ? Environment.getExternalStorageDirectory() : new File("/storage", id[0]);
            file = new File(volume, id[1]);
        } else {
            try (ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r")) {
                if (descriptor == null) return null;
                String path = Os.readlink("/proc/self/fd/" + descriptor.getFd());
                file = new File(path.replaceFirst("^/mnt/user/\\d+/", "/storage/"));
            } catch (ErrnoException error) {
                return null;
            }
        }
        return file.getCanonicalPath().startsWith("/storage/") && file.isFile() && file.canRead() ? file : null;
    }

    /** The path is a guess from the provider's data, so check that it leads to the same script. */
    private static boolean sameFile(Context context, Uri uri, File file) throws IOException {
        try (InputStream picked = new BufferedInputStream(input(context, uri));
             InputStream found = new BufferedInputStream(new FileInputStream(file))) {
            for (int i = 0; i < COMPARE_LIMIT; i++) {
                int b = picked.read();
                if (b != found.read()) return false;
                if (b == -1) return true;
            }
            return true;
        }
    }

    private static String name(Context context, Uri uri) {
        String name = null;
        ContentResolver resolver = context.getContentResolver();
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        }
        if (name == null) name = "";
        name = name.replaceAll("[/\\p{Cntrl}]", "_");
        return name.isEmpty() || name.startsWith(".") ? "script.py" : name;
    }
}
