package app.ribbon.home;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds the books on the reader and KOReader's progress for them. Only {@link Sidecar} ever writes there. */
final class Library {
    static final Set<String> TYPES = new HashSet<>(Arrays.asList("epub", "pdf", "mobi", "azw", "azw3", "fb2", "cbz", "cbr", "djvu"));

    /** One consistent result of a scan. */
    static final class Snapshot {
        final List<Book> books = new ArrayList<>();
        Book current;
        int minutesToday;
        /** Seconds left in the current book at the reader's own pace, 0 if unknown. */
        long secondsLeft;

        String signature() {
            StringBuilder b = new StringBuilder().append(minutesToday).append('|').append(secondsLeft / 300).append('|');
            for (Book k : books) b.append(k.signature()).append('\n');
            return b.toString();
        }
    }

    private final Context context;
    private final File root = Environment.getExternalStorageDirectory();
    private final File ko = new File(root, "koreader");
    private final Sidecar sidecar = new Sidecar(root, ko);
    /** path -> {modified, size, title, author}; saves opening every EPUB again. */
    private final Map<String, String[]> details = new HashMap<>();
    private boolean detailsLoaded, detailsChanged;

    Library(Context c) { context = c; }

    Snapshot scan() {
        if (!detailsLoaded) loadDetails();
        Snapshot out = new Snapshot();
        walk(root, 0, out.books);
        Map<String, Long> history = history();
        for (Book b : out.books) {
            describe(b);
            progress(b);
            Long t = history.get(real(b.path));
            if (t != null) {
                b.lastRead = t * 1000;
                if (b.state == Book.NEW) b.state = Book.READING;
            }
            if (b.lastRead > 0 && b.state != Book.FINISHED && (out.current == null || b.lastRead > out.current.lastRead)) out.current = b;
        }
        if (details.size() > out.books.size() * 2 + 50) details.clear();
        if (detailsChanged) saveDetails();
        statistics(out);
        return out;
    }

    /** Returns what changed; shorter than the list if some books could not be saved. */
    List<Sidecar.Change> mark(List<Book> books, boolean read) {
        List<Sidecar.Change> out = new ArrayList<>();
        for (Book b : books) {
            try {
                out.add(sidecar.mark(b.path, read));
            } catch (IOException | IllegalArgumentException | StackOverflowError ignored) { }
        }
        return out;
    }

    boolean undo(List<Sidecar.Change> changes) {
        boolean ok = true;
        for (Sidecar.Change c : changes) {
            try {
                sidecar.undo(c);
            } catch (IOException | IllegalArgumentException | StackOverflowError e) {
                ok = false;
            }
        }
        return ok;
    }

    private void walk(File dir, int depth, List<Book> out) {
        File[] files = dir.listFiles();
        if (files == null || depth > 8 || new File(dir, ".nomedia").exists() && depth == 1 && !hasBooks(files)) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (n.endsWith(".sdr") || depth == 0 && (n.equals("Android") || n.equals("koreader"))) continue;
                walk(f, depth + 1, out);
            } else if (isBook(n) && f.length() > 0) out.add(new Book(f));
        }
    }

    private static boolean hasBooks(File[] files) {
        for (File f : files) if (f.isDirectory() || isBook(f.getName())) return true;
        return false;
    }

    static boolean isBook(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".fb2.zip") || TYPES.contains(n.substring(n.lastIndexOf('.') + 1));
    }

    private void describe(Book b) {
        String[] d = details.get(b.path);
        String stamp = b.modified + ":" + b.size;
        if (d == null || !d[0].equals(stamp)) {
            d = new String[]{stamp, "", ""};
            if (b.extension().equals("epub")) {
                try (Epub e = new Epub(new File(b.path))) {
                    if (e.title != null) d[1] = e.title;
                    if (e.author != null) d[2] = e.author;
                } catch (Exception | OutOfMemoryError ignored) { }
            }
            details.put(b.path, d);
            detailsChanged = true;
        }
        if (!d[1].isEmpty()) b.title = d[1];
        b.author = d[2];
    }

    private void progress(Book b) {
        File f = sidecar.find(b.path);
        if (f == null) return;
        try {
            Map<Object, Object> m = Lua.table(Sidecar.read(f, StandardCharsets.UTF_8));
            b.progress = Lua.num(m, "percent_finished", 0);
            b.pages = (int) Lua.num(m, "doc_pages", 0);
            b.md5 = Lua.str(m, "partial_md5_checksum");
            String status = Lua.str(Lua.sub(m, "summary"), "status");
            b.state = "complete".equals(status) ? Book.FINISHED : Book.READING;
            Map<?, ?> props = Lua.sub(m, "doc_props");
            String[] d = details.get(b.path);
            if (d != null && d[1].isEmpty()) {
                String t = Lua.str(props, "title"), a = Lua.str(props, "authors");
                if (t != null) b.title = t;
                if (a != null) b.author = a.replace('\n', ',').replace(",", ", ").trim();
            }
        } catch (Exception | StackOverflowError ignored) {
            // KOReader may be writing the file right now; the next visit reads it again.
        }
    }

    private Map<String, Long> history() {
        Map<String, Long> out = new HashMap<>();
        try {
            for (Object o : Lua.table(Sidecar.read(new File(ko, "history.lua"), StandardCharsets.UTF_8)).values()) {
                if (!(o instanceof Map)) continue;
                String f = Lua.str((Map<?, ?>) o, "file");
                if (f != null) out.put(real(f), (long) Lua.num((Map<?, ?>) o, "time", 0));
            }
        } catch (Exception | StackOverflowError ignored) { }
        return out;
    }

    /** KOReader may know the same file as /sdcard/... or /storage/emulated/0/... */
    private String real(String p) {
        for (String alias : new String[]{"/sdcard/", "/mnt/sdcard/", "/storage/self/primary/", "/storage/emulated/legacy/"}) {
            if (p.startsWith(alias)) return root.getPath() + "/" + p.substring(alias.length());
        }
        return p;
    }

    /** Works on a private copy, so KOReader's own database is never locked. */
    private void statistics(Snapshot out) {
        File src = new File(ko, "settings/statistics.sqlite3");
        if (!src.isFile() || src.length() > 64 << 20) return;
        File copy = new File(context.getCacheDir(), "statistics.sqlite3");
        try {
            long stamp = Math.max(src.lastModified(), new File(src + "-wal").lastModified());
            if (copy.lastModified() != stamp) {
                copy(src, copy);
                File wal = new File(src + "-wal"), walCopy = new File(copy + "-wal");
                if (wal.isFile()) copy(wal, walCopy); else walCopy.delete();
                new File(copy + "-shm").delete();
            }
            SQLiteDatabase db = SQLiteDatabase.openDatabase(copy.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
            try {
                Calendar c = Calendar.getInstance();
                c.set(Calendar.HOUR_OF_DAY, 0);
                c.set(Calendar.MINUTE, 0);
                c.set(Calendar.SECOND, 0);
                out.minutesToday = (int) (one(db, "SELECT sum(duration) FROM page_stat_data WHERE start_time >= ?", "" + c.getTimeInMillis() / 1000) / 60);
                Book b = out.current;
                if (b != null && b.md5 != null && b.progress > 0) {
                    long secs = one(db, "SELECT total_read_time FROM book WHERE md5 = ?", b.md5);
                    long read = one(db, "SELECT total_read_pages FROM book WHERE md5 = ?", b.md5);
                    long pages = one(db, "SELECT pages FROM book WHERE md5 = ?", b.md5);
                    if (read >= 5 && pages > 0) out.secondsLeft = (long) (secs / (double) read * pages * (1 - b.progress));
                }
            } finally {
                db.close();
            }
            copy.setLastModified(stamp);
        } catch (Exception ignored) { }
    }

    private static long one(SQLiteDatabase db, String sql, String arg) {
        try (Cursor c = db.rawQuery(sql, new String[]{arg})) { return c.moveToFirst() ? c.getLong(0) : 0; }
    }

    private static void copy(File from, File to) throws IOException {
        try (FileInputStream in = new FileInputStream(from); FileOutputStream o = new FileOutputStream(to)) {
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        }
    }

    private void loadDetails() {
        detailsLoaded = true;
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(new File(context.getFilesDir(), "books"))))) {
            for (int n = in.readInt(); n > 0; n--) details.put(in.readUTF(), new String[]{in.readUTF(), in.readUTF(), in.readUTF()});
        } catch (IOException e) {
            details.clear();
        }
    }

    private void saveDetails() {
        detailsChanged = false;
        File tmp = new File(context.getFilesDir(), "books.tmp");
        try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(tmp)))) {
            o.writeInt(details.size());
            for (Map.Entry<String, String[]> e : details.entrySet()) {
                o.writeUTF(e.getKey());
                for (String v : e.getValue()) o.writeUTF(v.length() > 5000 ? v.substring(0, 5000) : v);
            }
        } catch (IOException e) {
            return;
        }
        tmp.renameTo(new File(context.getFilesDir(), "books"));
    }
}
