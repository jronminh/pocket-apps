package local.pyrunner;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The scripts that ran last, newest first. Main thread only. */
final class Recents {
    private static final int LIMIT = 6;
    private static final String KEY = "recent";

    static final class Entry {
        final Uri uri;
        final String name;

        Entry(Uri uri, String name) {
            this.uri = uri;
            this.name = name;
        }

        /** The folder tells apart scripts with the same name. Empty for a script without a path. */
        String folder() {
            return "file".equals(uri.getScheme()) ? new File(uri.getPath()).getParent() : "";
        }
    }

    private Recents() {}

    static List<Entry> load(Context context) {
        List<Entry> entries = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(preferences(context).getString(KEY, "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject entry = saved.getJSONObject(i);
                entries.add(new Entry(Uri.parse(entry.getString("uri")), entry.getString("name")));
            }
        } catch (JSONException error) {
            entries.clear();
        }
        return entries;
    }

    static void add(Context context, Uri uri, Script script) {
        Uri kept = uri;
        if (!script.copy) {
            kept = Uri.fromFile(script.file);
        } else {
            try {
                context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException error) {
                // The app that sent it allows reading only this time.
                return;
            }
        }
        List<Entry> entries = load(context);
        for (int i = entries.size() - 1; i >= 0; i--) if (entries.get(i).uri.equals(kept)) entries.remove(i);
        entries.add(0, new Entry(kept, script.file.getName()));
        while (entries.size() > LIMIT) release(context, entries.remove(LIMIT));
        save(context, entries);
    }

    static void clear(Context context) {
        for (Entry entry : load(context)) release(context, entry);
        save(context, new ArrayList<>());
    }

    private static void release(Context context, Entry entry) {
        if (!"content".equals(entry.uri.getScheme())) return;
        try {
            context.getContentResolver().releasePersistableUriPermission(entry.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException error) {
            // It was already gone.
        }
    }

    private static void save(Context context, List<Entry> entries) {
        JSONArray saved = new JSONArray();
        try {
            for (Entry entry : entries) {
                saved.put(new JSONObject().put("uri", entry.uri.toString()).put("name", entry.name));
            }
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
        preferences(context).edit().putString(KEY, saved.toString()).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("recents", Context.MODE_PRIVATE);
    }
}
