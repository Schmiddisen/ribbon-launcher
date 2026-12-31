package app.ribbon.home;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers the newest version of every file that arrived. So a file you deleted stays deleted, and an
 * older version from another sender never replaces a newer one.
 */
final class Received {
    private static final int MOST = 5000;
    private final File store;
    /** Name -> when the version we had was last changed, in seconds. Oldest arrival first. */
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

    /** A file we never had, unless it came another way, such as KOReader's own sync, or a newer version. */
    boolean wants(File local, long size, long modified) {
        Long had = seen.get(local.getName());
        return had == null ? !local.isFile() || local.length() != size : modified > had;
    }

    void add(String name, long modified) throws IOException {
        Long had = seen.get(name);
        if (had != null && had >= modified) return;
        seen.remove(name);
        seen.put(name, modified);
        while (seen.size() > MOST) seen.remove(seen.keySet().iterator().next());
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Long> e : seen.entrySet()) b.append(e.getValue()).append(' ').append(e.getKey()).append('\n');
        Sidecar.write(store, b.toString(), StandardCharsets.UTF_8);
    }

    /** Names come from outside, so they must stay inside the folder and be a book. */
    static boolean safe(String name) {
        if (name.isEmpty() || name.startsWith(".") || name.getBytes(StandardCharsets.UTF_8).length > 230) return false;
        for (char c : name.toCharArray()) if (c < ' ' || c == '/') return false;
        return Library.isBook(name);
    }
}
