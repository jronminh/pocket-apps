package local.pyrunner;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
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
    private static final int COPY_LIMIT = 16 * 1024 * 1024;
    private static final int NAME_LIMIT = 80;
    static final String UNKNOWN = "script.py";
    private static boolean cleaned;

    final File file;
    /** True when the original could not be reached by path, or storage was denied. */
    final boolean copy;

    private Script(File file, boolean copy) {
        this.file = file;
        this.copy = copy;
    }

    /** True if scripts can use the files next to them. */
    static boolean hasStorage(Context context) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    /** Reads the document. Not for the main thread. */
    static Script open(Context context, Uri uri) throws IOException {
        if (hasStorage(context)) {
            File original = locate(context, uri);
            if (original != null && sameFile(context, uri, original)) return new Script(original, false);
        }
        // Each document has its own folder, which keeps what the script wrote there.
        File folder = new File(copies(context), Integer.toHexString(uri.toString().hashCode()));
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
        File file = new File(folder, name(context, uri));
        File partial = File.createTempFile("script", null, context.getCacheDir());
        try {
            try (InputStream in = input(context, uri); OutputStream out = new FileOutputStream(partial)) {
                byte[] buffer = new byte[64 * 1024];
                int size = 0;
                for (int n; (n = in.read(buffer)) != -1; ) {
                    size += n;
                    if (size > COPY_LIMIT) throw new IOException("The file is too large for a script.");
                    out.write(buffer, 0, n);
                }
            }
            if (!partial.renameTo(file)) throw new IOException("Cannot create " + file);
        } finally {
            partial.delete();
        }
        return new Script(file, true);
    }

    /** Copies from an earlier run of the app are removed, because none can be in use. */
    private static synchronized File copies(Context context) {
        File folder = new File(context.getCacheDir(), "script");
        if (!cleaned) PythonHome.delete(folder);
        cleaned = true;
        return folder;
    }

    private static InputStream input(Context context, Uri uri) throws IOException {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new FileNotFoundException(uri.toString());
        return in;
    }

    private static File locate(Context context, Uri uri) throws IOException {
        File file;
        if ("file".equals(uri.getScheme())) {
            // Only from the list of recent scripts.
            file = new File(uri.getPath());
        } else if ("com.android.externalstorage.documents".equals(uri.getAuthority())) {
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

    /** A name that is safe to use for a file. Not for the main thread. */
    static String name(Context context, Uri uri) {
        if ("file".equals(uri.getScheme())) return new File(uri.getPath()).getName();
        String name = null;
        ContentResolver resolver = context.getContentResolver();
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        }
        if (name == null) return UNKNOWN;
        // Also without marks that hide text or change its direction.
        name = name.replaceAll("[/\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", "_");
        if (name.length() > NAME_LIMIT) name = name.substring(name.length() - NAME_LIMIT);
        return name.isEmpty() || name.startsWith(".") ? UNKNOWN : name;
    }
}
