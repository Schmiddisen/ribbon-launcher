package app.ribbon.home;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Environment;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The folder "ribbon" on the reader, where people, scripts and AI agents can change the start page. A file with
 * a mistake changes nothing: the last good page stays, and status.json says what is wrong. Ribbon also
 * keeps the last good page and earlier ones in its own storage, for undo.
 */
final class HomeStore {
    private static final Charset UTF8 = StandardCharsets.UTF_8;
    private static final int VERSIONS = 10, LARGEST = 200_000;

    private final Context english;
    private final File dir, file, own, good, history;
    private final List<String> versions = new ArrayList<>();
    /** The file as last read, to do nothing while it stays the same. */
    private String seen;
    private Home home;
    private Json.Wrong problem;

    HomeStore(Context c, List<String> oldBar) {
        Configuration en = new Configuration(c.getResources().getConfiguration());
        en.setLocale(Locale.ENGLISH);
        english = c.createConfigurationContext(en);
        dir = new File(Environment.getExternalStorageDirectory(), "ribbon");
        file = new File(dir, "home.json");
        own = new File(dir, "my-page.json");
        good = new File(c.getFilesDir(), "home.json");
        history = new File(c.getFilesDir(), "home-history.json");
        try {
            home = Home.parse(Sidecar.read(good, UTF8));
        } catch (IOException | Json.Wrong e) {
            home = Home.fresh(oldBar);
        }
        try {
            for (Object o : (List<?>) new Json(Sidecar.read(history, UTF8)).read()) versions.add((String) o);
        } catch (IOException | Json.Wrong | ClassCastException ignored) { }
    }

    /** Never change this one; copy it, and {@link #save} the copy. */
    synchronized Home home() { return home; }

    /** What is wrong with the file, or null. */
    synchronized Json.Wrong problem() { return problem; }

    File folder() { return dir; }

    /** Reads the file if it changed. */
    synchronized void load() {
        if (!Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) return;
        String text;
        try {
            if (!file.isFile()) { // the first start, or someone deleted it to start again
                if (good.isFile()) save(Home.fresh(null)); else write(home);
                guide();
                return;
            }
            if (file.length() > LARGEST) throw new IOException("too large");
            text = Sidecar.read(file, UTF8);
        } catch (IOException e) {
            return;
        }
        if (text.equals(seen)) return;
        guide();
        seen = text;
        try {
            Home h = Home.parse(text);
            problem = null;
            keep(h);
        } catch (Json.Wrong e) {
            problem = e;
        }
        status();
    }

    /** Takes over a page that was changed on the reader. */
    synchronized boolean save(Home h) {
        // Whatever is in the broken file may be someone's work.
        if (problem != null) file.renameTo(new File(dir, "home.broken.json"));
        problem = null;
        keep(h);
        return write(h);
    }

    private boolean write(Home h) {
        try {
            seen = h.toString();
            Sidecar.write(file, seen, UTF8);
            status();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void keep(Home h) {
        String now = h.toString(), before = home.toString();
        home = h;
        try {
            Sidecar.write(good, now, UTF8);
            if (now.equals(before)) return;
            versions.add(before);
            while (versions.size() > VERSIONS) versions.remove(0);
            Sidecar.write(history, Json.write(versions), UTF8);
        } catch (IOException ignored) { }
    }

    synchronized boolean canUndo() { return !versions.isEmpty(); }

    /** Back to the page before the last change, whoever made it. */
    synchronized void undo() {
        if (versions.isEmpty()) return;
        try {
            Home before = Home.parse(versions.remove(versions.size() - 1));
            List<String> rest = new ArrayList<>(versions);
            save(before);
            versions.clear();
            versions.addAll(rest);
            Sidecar.write(history, Json.write(versions), UTF8);
        } catch (IOException | Json.Wrong ignored) { }
    }

    /** Your own ready page. */
    synchronized boolean keepOwn() {
        try {
            Sidecar.write(own, home.toString(), UTF8);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    synchronized Home own() {
        try {
            return own.length() > LARGEST ? null : Home.parse(Sidecar.read(own, UTF8));
        } catch (IOException | Json.Wrong e) {
            return null;
        }
    }

    private void status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", problem == null);
        if (problem != null) {
            out.put("line", (long) problem.line);
            out.put("error", english.getString(problem.text, problem.args));
            out.put("showing", "the last page without a mistake");
        }
        List<Object> pages = new ArrayList<>();
        for (List<Home.Spot> p : home.pages()) {
            List<Object> names = new ArrayList<>();
            for (Home.Spot s : p) names.add(s.block.kind.type + " " + s.block.variant());
            pages.add(names);
        }
        out.put("pages", pages);
        if (problem == null && !home.unknown.isEmpty()) {
            List<Object> ignored = new ArrayList<>();
            for (Map.Entry<String, Integer> e : home.unknown.entrySet()) ignored.add("line " + e.getValue() + ", " + e.getKey());
            out.put("ignored", ignored);
        }
        out.put("read_at", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ROOT).format(new Date()));
        try {
            Sidecar.write(new File(dir, "status.json"), Json.write(out) + "\n", UTF8);
        } catch (IOException ignored) { }
    }

    /** Explains the file to whoever finds the folder, always for the installed version. */
    private void guide() {
        File f = new File(dir, "AGENTS.md");
        String text = Guide.write(english);
        try {
            if (!f.isFile() || !Sidecar.read(f, UTF8).equals(text)) Sidecar.write(f, text, UTF8);
        } catch (IOException ignored) { }
    }
}
