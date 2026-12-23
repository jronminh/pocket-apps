package local.pyrunner;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** The standard library and certificates that Python needs as plain files. */
final class PythonHome {
    private static PythonHome ready;

    final File root;
    final File certificates;

    private PythonHome(File root, File certificates) {
        this.root = root;
        this.certificates = certificates;
    }

    /** Slow the first time after an install or update. Not for the main thread. */
    static synchronized PythonHome prepare(Context context) throws IOException {
        if (ready == null) ready = new PythonHome(installLibrary(context), writeCertificates(context));
        return ready;
    }

    private static File installLibrary(Context context) throws IOException {
        ByteArrayOutputStream id = new ByteArrayOutputStream();
        try (InputStream in = context.getAssets().open("python.id")) {
            copy(in, id);
        }
        File parent = new File(context.getFilesDir(), "python");
        File target = new File(parent, id.toString("UTF-8"));
        if (!target.isDirectory()) {
            // Only a complete copy gets the final name.
            File partial = new File(parent, "partial");
            delete(partial);
            unzip(context, partial);
            if (!partial.renameTo(target)) throw new IOException("Cannot create " + target);
        }
        File[] installed = parent.listFiles();
        if (installed != null) {
            for (File old : installed) if (!old.equals(target)) delete(old);
        }
        return target;
    }

    private static void unzip(Context context, File root) throws IOException {
        String inside = root.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(context.getAssets().open("python.zip"))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                File file = new File(root, entry.getName());
                if (!file.getCanonicalPath().startsWith(inside)) throw new IOException("Bad entry " + entry.getName());
                File folder = file.getParentFile();
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
                try (OutputStream out = new FileOutputStream(file)) {
                    copy(zip, out);
                }
            }
        }
    }

    /** OpenSSL cannot search Android's certificate folder, so give it one file. */
    private static File writeCertificates(Context context) throws IOException {
        ByteArrayOutputStream pem = new ByteArrayOutputStream();
        try {
            KeyStore store = KeyStore.getInstance("AndroidCAStore");
            store.load(null, null);
            for (String alias : Collections.list(store.aliases())) {
                if (!alias.startsWith("system:")) continue;
                pem.write("-----BEGIN CERTIFICATE-----\n".getBytes(StandardCharsets.US_ASCII));
                pem.write(Base64.encode(store.getCertificate(alias).getEncoded(), Base64.DEFAULT));
                pem.write("-----END CERTIFICATE-----\n".getBytes(StandardCharsets.US_ASCII));
            }
        } catch (GeneralSecurityException error) {
            throw new IOException("Cannot read the system certificates", error);
        }
        File file = new File(context.getFilesDir(), "certificates.pem");
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream out = atomic.startWrite();
        try {
            pem.writeTo(out);
            atomic.finishWrite(out);
        } catch (IOException error) {
            atomic.failWrite(out);
            throw error;
        }
        return file;
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
    }

    static void delete(File file) {
        // A link is removed, not followed.
        File[] children = java.nio.file.Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
