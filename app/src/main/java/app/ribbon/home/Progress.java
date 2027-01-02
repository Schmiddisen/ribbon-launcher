package app.ribbon.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * How far you got in the books that came from your server, for a server that asks for it
 * (docs/PUSH.md). Nothing else on the reader is reported.
 */
final class Progress {
    /** Remembered once a server has asked; only then does KOReader get the patch. */
    static final String WANTED = "progress_wanted";

    private final Context context;
    private final File folder, statistics;
    private final Sidecar sidecar;
    private long reported;

    Progress(Context c, File folder) {
        context = c;
        this.folder = folder;
        File root = Environment.getExternalStorageDirectory(), ko = new File(root, "koreader");
        sidecar = new Sidecar(root, ko);
        statistics = new File(ko, "settings/statistics.sqlite3");
    }

    /** Installs or removes the patch that saves where chapters start. True if KOReader has to start again. */
    static boolean sync(Context c, SharedPreferences p) {
        File ko = new File(Environment.getExternalStorageDirectory(), "koreader"), patch = new File(ko, "patches/2-ribbon-progress.lua");
        if (!ko.isDirectory()) return false;
        if (!p.getBoolean(WANTED, false) || !p.getBoolean(Courier.SETTING, true)) return patch.delete();
        try (InputStream in = c.getResources().openRawResource(R.raw.progress)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            for (int n; (n = in.read(part)) > 0; ) b.write(part, 0, n);
            String text = b.toString("UTF-8");
            if (patch.isFile() && text.equals(Sidecar.read(patch, StandardCharsets.UTF_8))) return false;
            Sidecar.write(patch, text, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            return false; // tried again at the next visit
        }
    }

    /** Sends a report if KOReader saved something since the last one. */
    synchronized void report(Sender to) throws IOException, JSONException {
        File[] files = folder.listFiles((d, name) -> Received.safe(name));
        if (files == null) return;
        File[] saved = new File[files.length];
        long[] stamps = new long[files.length + 2];
        for (int i = 0; i < files.length; i++) {
            saved[i] = sidecar.find(files[i].getPath());
            if (saved[i] != null) stamps[i] = saved[i].getPath().hashCode() * 31L + saved[i].lastModified();
        }
        stamps[files.length] = statistics.lastModified();
        stamps[files.length + 1] = new File(statistics + "-wal").lastModified();
        Arrays.sort(stamps);
        long now = Arrays.hashCode(stamps);
        if (now == reported) return;

        JSONArray books = new JSONArray();
        SQLiteDatabase db = null;
        try {
            db = Library.openCopy(statistics, new File(context.getCacheDir(), "progress.sqlite3"));
        } catch (IOException | RuntimeException ignored) { } // without statistics there is still the position
        try {
            for (int i = 0; i < files.length; i++) {
                if (saved[i] == null) continue;
                try {
                    Map<Object, Object> m = Lua.table(Sidecar.read(saved[i], StandardCharsets.UTF_8));
                    JSONObject b = book(files[i].getName(), m, saved[i].lastModified() / 1000);
                    String md5 = Lua.str(m, "partial_md5_checksum");
                    if (db != null && md5 != null) times(b, db, md5);
                    books.put(b);
                } catch (IOException | RuntimeException | StackOverflowError ignored) { } // KOReader may be writing it right now
            }
        } finally {
            if (db != null) db.close();
        }
        if (books.length() > 0) to.progress(new JSONObject().put("sent", System.currentTimeMillis() / 1000).put("books", books).toString());
        reported = now;
    }

    static JSONObject book(String name, Map<Object, Object> m, long saved) throws JSONException {
        JSONObject b = new JSONObject().put("name", name).put("last_read", saved).put("progress", Lua.num(m, "percent_finished", 0)).put("pages", (long) Lua.num(m, "doc_pages", 0));
        String status = Lua.str(Lua.sub(m, "summary"), "status"), position = Lua.str(m, "last_xpointer");
        b.put("status", status == null ? "reading" : status);
        if (position != null) b.put("position", position);
        Map<?, ?> chapters = Lua.sub(m, "ribbon_chapters");
        JSONArray out = new JSONArray();
        if (chapters != null) for (Object o : chapters.values()) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> c = (Map<?, ?>) o;
            String title = Lua.str(c, "title");
            out.put(new JSONObject().put("title", title == null ? "" : title).put("page", (long) Lua.num(c, "page", 1)));
        }
        return b.put("chapters", out);
    }

    /** Seconds on each page. What was read with another font size is spread over the pages it fills today. */
    private static void times(JSONObject b, SQLiteDatabase db, String md5) throws JSONException {
        int pages = (int) Math.min(b.getLong("pages"), 100_000);
        long last = 0;
        if (pages <= 0) return;
        double[] seconds = new double[pages + 1];
        try (Cursor c = db.rawQuery("SELECT s.page, s.total_pages, sum(s.duration), max(s.start_time + s.duration) FROM page_stat_data s"
                + " JOIN book ON book.id = s.id_book WHERE book.md5 = ? AND s.page > 0 AND s.total_pages >= s.page GROUP BY 1, 2", new String[]{md5})) {
            while (c.moveToNext()) {
                spread(seconds, c.getLong(0), c.getLong(1), c.getDouble(2));
                last = Math.max(last, c.getLong(3));
            }
        }
        JSONObject out = new JSONObject();
        for (int p = 1; p <= pages; p++) if (seconds[p] >= 0.5) out.put(String.valueOf(p), Math.round(seconds[p]));
        b.put("seconds", out);
        if (last > 0) b.put("last_read", last);
    }

    static void spread(double[] seconds, long page, long of, double time) {
        int pages = seconds.length - 1, first = (int) ((page - 1) * pages / of) + 1, end = Math.max(first, (int) (page * pages / of));
        for (int p = first; p <= end; p++) seconds[p] += time / (end - first + 1);
    }
}
