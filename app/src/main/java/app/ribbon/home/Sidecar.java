package app.ribbon.home;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The metadata file KOReader keeps for each book. Finds the one KOReader would use and sets whether the
 * book is read, the way KOReader's own book status page does. Everything else in it is left alone.
 */
final class Sidecar {
    /** Edits treat text as raw bytes, so names in any encoding survive. */
    private static final Charset RAW = StandardCharsets.ISO_8859_1;

    static final class Change {
        final File file;
        /** The "summary" entry before the change; null if there was no file. */
        final Map<?, ?> before;
        private Change(File file, Map<?, ?> before) { this.file = file; this.before = before; }
    }

    private final File root, ko;

    Sidecar(File root, File ko) { this.root = root; this.ko = ko; }

    /** The newest of the places KOReader knows, or null if the book was never opened. */
    File find(String book) {
        File best = null;
        String rest = rest(book);
        File[] places = {new File(rest), new File(ko, "docsettings" + rest),
                book.startsWith(root + "/") ? new File(ko, "docsettings/sdcard" + rest.substring(root.getPath().length())) : null,
                new File(ko, "hashdocsettings").isDirectory() ? hashed(book) : null};
        for (File f : places) {
            if (f == null) continue;
            // KOReader falls back to the ".old" copy when the file itself is missing.
            for (File g : new File[]{f, new File(f + ".old")}) {
                if (g.length() > 0 && (best == null || g.lastModified() > best.lastModified())) best = g;
            }
        }
        return best;
    }

    Change mark(String book, boolean read) throws IOException {
        File from = find(book);
        if (from == null) {
            File f = fresh(book);
            Map<String, Object> path = new LinkedHashMap<>();
            String raw = new String(book.getBytes(StandardCharsets.UTF_8), RAW);
            path.put("doc_path", raw);
            save(f, Lua.fresh(path), summary(null, read));
            return new Change(f, null);
        }
        String text = read(from, RAW);
        Map<Object, Object> all = Lua.table(text);
        Map<?, ?> before = Lua.sub(all, "summary");
        if (before == null) before = new LinkedHashMap<>();
        File f = from.getName().endsWith(".old") ? new File(from.getPath().substring(0, from.getPath().length() - 4)) : from;
        // A book that was only ever marked, never opened, becomes a new book again.
        if (!read && onlyMarked(all)) delete(f);
        else save(f, text, summary(before, read));
        return new Change(f, before);
    }

    void undo(Change c) throws IOException {
        if (c.before == null) {
            if (onlyMarked(Lua.table(read(c.file, RAW)))) delete(c.file);
            return;
        }
        if (!c.file.isFile()) save(c.file, "return {\n}\n", c.before);
        else save(c.file, read(c.file, RAW), c.before);
    }

    private static Map<Object, Object> summary(Map<?, ?> before, boolean read) {
        Map<Object, Object> out = new LinkedHashMap<>();
        if (before != null) out.putAll(before);
        out.put("status", read ? "complete" : "reading");
        out.put("modified", new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()));
        return out;
    }

    private static boolean onlyMarked(Map<Object, Object> all) {
        Set<Object> keys = new HashSet<>(all.keySet());
        keys.removeAll(Arrays.asList("doc_path", "summary"));
        Map<?, ?> s = Lua.sub(all, "summary");
        return keys.isEmpty() && (s == null || !s.containsKey("rating") && !s.containsKey("note"));
    }

    private static void save(File f, String text, Map<?, ?> summary) throws IOException {
        Map<Object, Object> expected = Lua.table(text);
        expected.put("summary", summary);
        String out = Lua.put(text, "summary", summary);
        if (!Lua.table(out).equals(expected)) throw new IOException("edit would change more than the status");
        write(f, out, RAW);
    }

    private static void delete(File f) throws IOException {
        if (!f.delete()) throw new IOException("cannot delete");
        new File(f + ".old").delete();
        f.getParentFile().delete(); // only works when it is empty
    }

    /** Where KOReader would put the file of a book it has not opened yet. */
    private File fresh(String book) {
        String folder = null;
        try {
            folder = Lua.str(Lua.table(read(new File(ko, "settings.reader.lua"), RAW)), "document_metadata_folder");
        } catch (IOException | IllegalArgumentException ignored) { }
        if ("dir".equals(folder)) return new File(ko, "docsettings" + rest(book));
        File hashed = "hash".equals(folder) ? hashed(book) : null;
        return hashed != null ? hashed : new File(rest(book));
    }

    private static String rest(String book) {
        int dot = book.lastIndexOf('.');
        return book.substring(0, dot) + ".sdr/metadata." + book.substring(dot + 1) + ".lua";
    }

    /** KOReader's "partial MD5": 1 KB samples at 0, 1K, 4K, 16K and so on. */
    private File hashed(String book) {
        try (RandomAccessFile in = new RandomAccessFile(book, "r")) {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            byte[] b = new byte[1024];
            for (int i = -1; i <= 10; i++) {
                long at = i < 0 ? 0 : 1024L << 2 * i;
                if (at >= in.length()) break;
                in.seek(at);
                int n = (int) Math.min(b.length, in.length() - at);
                in.readFully(b, 0, n);
                md5.update(b, 0, n);
            }
            StringBuilder hex = new StringBuilder();
            for (byte x : md5.digest()) hex.append(String.format("%02x", x));
            return new File(ko, "hashdocsettings/" + hex.substring(0, 2) + "/" + hex + ".sdr/metadata." + book.substring(book.lastIndexOf('.') + 1) + ".lua");
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }

    static String read(File f, Charset set) throws IOException {
        if (f.length() > 4 << 20) throw new IOException("too large");
        byte[] b = new byte[(int) f.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) { in.readFully(b); }
        return new String(b, set);
    }

    /** Writes beside the file first, so a crash or an empty battery never leaves half a file. */
    static void write(File f, String text, Charset set) throws IOException {
        File dir = f.getParentFile(), tmp = new File(f + ".ribbon");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder " + dir);
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(text.getBytes(set));
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("cannot replace " + f);
        }
    }
}
