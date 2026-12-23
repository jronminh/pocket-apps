package local.lanshare;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Every request, newest first, kept in the app's own storage. */
final class Log {
    private static final int MOST = 50;

    private final AtomicFile file;
    private final List<Request> lines = new ArrayList<>();

    Log(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "log.json"));
        if (!file.getBaseFile().exists()) return;
        try {
            JSONArray all = new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
            for (int i = 0; i < all.length(); i++) lines.add(read(all.getJSONObject(i)));
        } catch (IOException | JSONException | IllegalArgumentException e) {
            android.util.Log.w("LanShare", "The log cannot be read", e);
        }
    }

    synchronized List<Request> all() {
        return new ArrayList<>(lines);
    }

    /** Adds the line if it is new. Returns after the log is on the disk. */
    synchronized void record(Request request) throws IOException {
        // A line removed by the user does not come back.
        if (!lines.contains(request)) {
            if (!request.active()) return;
            int at = 0;
            while (at < lines.size() && lines.get(at).id > request.id) at++;
            lines.add(at, request);
            for (int i = lines.size() - 1; i >= 0 && lines.size() > MOST; i--) if (!lines.get(i).active()) lines.remove(i);
        }
        write();
    }

    synchronized void remove(Request request) throws IOException {
        lines.remove(request);
        write();
    }

    private static Request read(JSONObject o) throws JSONException {
        Request r = new Request(o.getLong("id"), o.getBoolean("incoming"));
        r.peer = o.getString("peer");
        r.name = o.getString("name");
        r.error = o.getString("error");
        r.isText = o.getBoolean("isText");
        r.count = o.getInt("count");
        r.finished = o.getInt("finished");
        r.total = o.getLong("total");
        r.text = o.has("text") ? o.getString("text") : null;
        r.place = o.has("place") ? o.getString("place") : null;
        r.state = Request.State.valueOf(o.getString("state"));
        // The app ended before the transfer did.
        if (r.active()) r.state = r.text != null ? Request.State.DONE : Request.State.LOST;
        return r;
    }

    private void write() throws IOException {
        JSONArray all = new JSONArray();
        try {
            for (Request r : lines) {
                all.put(new JSONObject().put("id", r.id).put("incoming", r.incoming).put("peer", r.peer).put("name", r.name)
                        .put("error", r.error).put("isText", r.isText).put("count", r.count).put("finished", r.finished)
                        .put("total", r.total).putOpt("text", r.text).putOpt("place", r.place).put("state", r.state.name()));
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        FileOutputStream out = file.startWrite();
        try {
            out.write(all.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            file.failWrite(out);
            throw e;
        }
        file.finishWrite(out);
    }
}
