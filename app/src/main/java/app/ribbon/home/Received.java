package app.ribbon.home;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Remembers which files arrived, so that one you deleted stays deleted, whoever offers it again. */
final class Received {
    private static final int MOST = 5000;
    private final File store;
    /** "size name" -> when that version was last changed, in seconds. Oldest entry first. */
    private final Map<String, Long> seen = new LinkedHashMap<>();

    Received(File store) {
        this.store = store;
        try {
            if (store.isFile()) for (String line : Sidecar.read(store, StandardCharsets.UTF_8).split("\n")) {
                int space = line.indexOf(' ');
                if (space > 0) seen.put(line.substring(space + 1), Long.valueOf(line.substring(0, space)));
            }
        } catch (IOException | NumberFormatException ignored) { }
    }

    /** False if this version is on the reader or was before. Two senders may offer the same file. */
    boolean wants(File local, long size, long modified) {
        if (local.isFile() && local.length() == size) return false;
        Long had = seen.get(key(local.getName(), size));
        return had == null || modified > had;
    }

    void add(String name, long size, long modified) throws IOException {
        String k = key(name, size);
        Long had = seen.get(k);
        if (had != null && had >= modified) return;
        seen.remove(k);
        seen.put(k, modified);
        while (seen.size() > MOST) seen.remove(seen.keySet().iterator().next());
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Long> e : seen.entrySet()) b.append(e.getValue()).append(' ').append(e.getKey()).append('\n');
        Sidecar.write(store, b.toString(), StandardCharsets.UTF_8);
    }

    private static String key(String name, long size) { return size + " " + name; }

    /** Names come from outside, so they must stay inside the folder and be a book. */
    static boolean safe(String name) {
        if (name.isEmpty() || name.startsWith(".") || name.getBytes(StandardCharsets.UTF_8).length > 230) return false;
        for (char c : name.toCharArray()) if (c < ' ' || c == '/') return false;
        return Library.isBook(name);
    }
}
