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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** Finds the books on the reader and KOReader's progress for them. Only {@link Sidecar} ever writes there. */
final class Library {
    static final Set<String> TYPES = new HashSet<>(Arrays.asList("epub", "pdf", "mobi", "azw", "azw3", "fb2", "cbz", "cbr", "djvu"));

    /** One consistent result of a scan. */
    static final class Snapshot {
        final List<Book> books = new ArrayList<>();
        Book current;
        Days days = new Days(Days.today());
        /** The folder for articles, or null. */
        String articles;
        /** Passages you marked and words you looked up. Empty while no block shows them. */
        final List<Quote> marks = new ArrayList<>(), words = new ArrayList<>();
        /** The text file for the start page, or null, and when it was written. */
        String note;
        long noteTime;
        /** Seconds left in the current book at the reader's own pace, 0 if unknown. */
        long secondsLeft;

        /** False if the articles share their folder with every other book. */
        boolean separate;

        /** A book for the shelf, the yearly count and so on, rather than an article. */
        boolean isBook(Book b) { return !separate || !isArticle(b); }

        boolean isArticle(Book b) { return articles != null && b.path.startsWith(articles + "/"); }

        /** What this scan looked for. A block switched on since then waits instead of claiming there is nothing. */
        boolean hasMarks, hasWords, hasNote;

        String signature() {
            StringBuilder b = new StringBuilder().append(days).append(hasMarks).append(hasWords).append(hasNote).append(secondsLeft / 300).append('|').append(articles).append('|')
                    .append(marks.size()).append('|').append(words.size()).append('|').append(note).append(noteTime);
            for (Book k : books) b.append(k.signature()).append('\n');
            return b.toString();
        }
    }

    /** A marked passage, or a word with the sentence it stood in. */
    static final class Quote {
        final String text, book, sentence;
        final long time;
        Quote(String text, String sentence, String book, long time) { this.text = text; this.sentence = sentence; this.book = book; this.time = time; }
    }

    private static final int MOST_QUOTES = 2000;
    private final Context context;
    private final File root = Environment.getExternalStorageDirectory();
    private final File ko = new File(root, "koreader");
    private final Sidecar sidecar = new Sidecar(root, ko);
    /** path -> {modified and size, title, author, words}; saves opening every EPUB again. */
    private final Map<String, String[]> details = new HashMap<>();
    private boolean detailsLoaded, detailsChanged;

    Library(Context c) { context = c; }

    /** Looks only for what this start page shows. */
    Snapshot scan(Home home) {
        if (!detailsLoaded) loadDetails();
        Snapshot out = new Snapshot();
        walk(root, 0, out.books);
        out.articles = articles(home.block("articles").text("folder"));
        Map<String, Long> history = history();
        for (Book b : out.books) out.separate |= !out.isArticle(b);
        for (Book b : out.books) {
            describe(b, home.shows("articles") && out.isArticle(b));
            progress(b, home.shows("highlight") ? out.marks : null);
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
        out.hasMarks = home.shows("highlight");
        out.hasWords = home.shows("word");
        out.hasNote = home.shows("note");
        if (out.hasWords) words(out);
        if (out.hasNote) note(out, home.block("note").text("file"));
        return out;
    }

    /** The chosen folder, the one new articles are delivered to, or a folder with the usual name. */
    private String articles(String chosen) {
        if (!chosen.isEmpty()) return folder(chosen);
        Courier.Account a = Courier.account();
        if (a != null) return real(a.folder.getPath());
        for (String n : new String[]{"Articles", "Artikel"}) if (new File(root, n).isDirectory()) return root + "/" + n;
        return null;
    }

    /** A folder from home.json: a path inside the main storage, or a full one. */
    static String folder(String path) {
        String p = path.startsWith("/") ? path : Environment.getExternalStorageDirectory() + "/" + path;
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p;
    }

    private void note(Snapshot out, String name) {
        File f = new File(root, "ribbon/" + name);
        try {
            if (!f.isFile() || f.length() > 20_000) return;
            out.note = Sidecar.read(f, StandardCharsets.UTF_8).replace("\r", "").trim();
            out.noteTime = f.lastModified();
        } catch (IOException ignored) { }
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

    private void describe(Book b, boolean article) {
        String[] d = details.get(b.path);
        String stamp = b.modified + ":" + b.size;
        if (d == null || !d[0].equals(stamp)) {
            d = new String[]{stamp, "", "", ""};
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
        if (article && d[3].isEmpty()) {
            d[3] = "0";
            if (b.extension().equals("epub") && b.size < 40 << 20) {
                try (Epub e = new Epub(new File(b.path))) { d[3] = "" + e.words(); } catch (Exception | OutOfMemoryError ignored) { }
            }
            detailsChanged = true;
        }
        if (article) b.words = Integer.parseInt(d[3]);
    }

    private void progress(Book b, List<Quote> marks) {
        File f = sidecar.find(b.path);
        if (f == null) return;
        try {
            Map<Object, Object> m = Lua.table(Sidecar.read(f, StandardCharsets.UTF_8));
            b.progress = Lua.num(m, "percent_finished", 0);
            b.pages = (int) Lua.num(m, "doc_pages", 0);
            b.md5 = Lua.str(m, "partial_md5_checksum");
            String status = Lua.str(Lua.sub(m, "summary"), "status");
            b.marked = Lua.str(Lua.sub(m, "summary"), "modified");
            b.state = "complete".equals(status) ? Book.FINISHED : Book.READING;
            Map<?, ?> props = Lua.sub(m, "doc_props");
            String[] d = details.get(b.path);
            if (d != null && d[1].isEmpty()) {
                String t = Lua.str(props, "title"), a = Lua.str(props, "authors");
                if (t != null) b.title = t;
                if (a != null) b.author = a.replace('\n', ',').replace(",", ", ").trim();
            }
            if (marks != null) marks(m, b, marks);
        } catch (Exception | StackOverflowError ignored) {
            // KOReader may be writing the file right now; the next visit reads it again.
        }
    }

    /** Marked passages: a list since KOReader 2024.07, before that one table for each page. */
    private static void marks(Map<?, ?> sidecar, Book b, List<Quote> out) {
        List<Object> all = new ArrayList<>();
        Map<?, ?> now = Lua.sub(sidecar, "annotations"), old = Lua.sub(sidecar, "highlight");
        if (now != null) all.addAll(now.values());
        else if (old != null) for (Object page : old.values()) if (page instanceof Map) all.addAll(((Map<?, ?>) page).values());
        for (Object o : all) {
            if (!(o instanceof Map) || out.size() >= MOST_QUOTES) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            String text = Lua.str(m, "text");
            // Without a drawing style it is a bookmark, whose text is only the chapter.
            if (text == null || text.length() < 12 || Lua.str(m, "drawer") == null) continue;
            text = text.replaceAll("\\s+", " ");
            out.add(new Quote(text.length() > 500 ? text.substring(0, 500) : text, null, b.title, time(Lua.str(m, "datetime"))));
        }
    }

    private static long time(String date) {
        try {
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).parse(date).getTime();
        } catch (java.text.ParseException | NullPointerException e) {
            return 0;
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

    /** Opens a private copy of one of KOReader's databases, so its own is never locked. Null if there is none. */
    private SQLiteDatabase database(String name) throws IOException { return openCopy(new File(ko, "settings/" + name), new File(context.getCacheDir(), name)); }

    static SQLiteDatabase openCopy(File src, File copy) throws IOException {
        if (!src.isFile() || src.length() > 64 << 20) return null;
        File wal = new File(src + "-wal"), walCopy = new File(copy + "-wal");
        // Our own marker, because opening the copy changes its date.
        File marker = new File(copy + ".from");
        long stamp = Math.max(src.lastModified(), wal.lastModified());
        if (!copy.isFile() || marker.lastModified() != stamp) {
            copy(src, copy);
            if (wal.isFile()) copy(wal, walCopy); else walCopy.delete();
            new File(copy + "-shm").delete();
            marker.createNewFile();
            marker.setLastModified(stamp);
        }
        return SQLiteDatabase.openDatabase(copy.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
    }

    private void statistics(Snapshot out) {
        try (SQLiteDatabase db = database("statistics.sqlite3")) {
            if (db == null) return;
            TimeZone zone = TimeZone.getDefault();
            // Quarters of an hour, because time zones and midnight are easier to get right here than in SQL.
            try (Cursor c = db.rawQuery("SELECT start_time / 900, sum(duration) FROM page_stat_data GROUP BY 1", null)) {
                while (c.moveToNext()) out.days.add(Days.of(c.getLong(0) * 900_000, zone), c.getInt(1));
            }
            Book b = out.current;
            if (b != null && b.md5 != null && b.progress > 0) {
                long secs = one(db, "SELECT total_read_time FROM book WHERE md5 = ?", b.md5);
                long read = one(db, "SELECT total_read_pages FROM book WHERE md5 = ?", b.md5);
                long pages = one(db, "SELECT pages FROM book WHERE md5 = ?", b.md5);
                if (read >= 5 && pages > 0) out.secondsLeft = (long) (secs / (double) read * pages * (1 - b.progress));
            }
        } catch (Exception ignored) { }
    }

    /** The newest words in KOReader's vocabulary builder. */
    private void words(Snapshot out) {
        try (SQLiteDatabase db = database("vocabulary_builder.sqlite3")) {
            if (db == null) return;
            try (Cursor c = db.rawQuery("SELECT word, prev_context, next_context, name, create_time FROM vocabulary LEFT JOIN title ON title_id = title.id ORDER BY create_time DESC LIMIT 500", null)) {
                while (c.moveToNext()) {
                    String word = c.getString(0), before = c.getString(1), after = c.getString(2);
                    String sentence = before == null && after == null ? null : ((before == null ? "" : before.trim() + " ") + word + (after == null ? "" : !after.isEmpty() && Character.isLetterOrDigit(after.charAt(0)) ? " " + after : after)).replaceAll("\\s+", " ").trim();
                    out.words.add(new Quote(word, sentence, c.getString(3), c.getLong(4) * 1000));
                }
            }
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
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(new File(context.getFilesDir(), "details"))))) {
            for (int n = in.readInt(); n > 0; n--) details.put(in.readUTF(), new String[]{in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF()});
        } catch (IOException e) {
            details.clear();
            new File(context.getFilesDir(), "books").delete(); // the same without the number of words, up to 1.3
        }
    }

    private void saveDetails() {
        detailsChanged = false;
        File tmp = new File(context.getFilesDir(), "details.tmp");
        try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(tmp)))) {
            o.writeInt(details.size());
            for (Map.Entry<String, String[]> e : details.entrySet()) {
                o.writeUTF(e.getKey());
                for (String v : e.getValue()) o.writeUTF(v.length() > 5000 ? v.substring(0, 5000) : v);
            }
        } catch (IOException e) {
            return;
        }
        tmp.renameTo(new File(context.getFilesDir(), "details"));
    }
}
