package app.ribbon.home;

import android.graphics.Bitmap;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import java.text.DateFormatSymbols;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Draws the start page: the bar at the top, the blocks chosen in {@link Home}, and the bar at the bottom. */
final class StartPage {
    private static final float M = Page.M, W = Page.W, TOP = 104, GAP = 20, HALF = 268, BAR = 112;
    static final int MOST_IN_BAR = 6, MOST_BUTTONS = 5;

    private final MainActivity app;
    private final Page page;
    private final Ink ink;
    /** How often "Another" was tapped in each block today. */
    private final Map<String, Integer> skipped = new HashMap<>();
    private int skippedOn;
    /** Goes up each time the start page is opened. */
    int visits;
    /** Holding this block changes it. */
    private String type;
    private float scale = 1;
    private boolean titles = true;
    private String clock = "";

    StartPage(MainActivity app, Page page) {
        this.app = app;
        this.page = page;
        ink = page.ink;
    }

    void draw() {
        Home home = app.home();
        scale = home.look("text").equals("large") ? 1.13f : 1;
        titles = (Boolean) home.look("titles");
        List<List<Home.Spot>> all = home.pages();
        page.pages = Math.max(1, all.size());
        app.page = Math.min(app.page, page.pages - 1);
        topBar(home);
        float bar = page.H - BAR, rowH = (bar - 14 - TOP - GAP * (Home.ROWS - 1)) / Home.ROWS;
        if (all.isEmpty()) {
            float y = message(app.getString(R.string.nothing_on), app.getString(R.string.nothing_on_info), M, TOP + 50, 34);
            button(app.getString(R.string.start_page), M, y, 250, 58, false, z -> app.settings.open("blocks"));
        } else if (app.data == null) {
            ink.font(Ink.REGULAR, 20).text(app.getString(R.string.scanning), M, TOP + 40, Ink.TEXT2);
        } else for (Home.Spot s : all.get(app.page)) {
            float[] at = area(s, rowH);
            block(s.block, at[0], at[1], at[2], at[3]);
        }
        if (app.editing != null) { editor(all, rowH, bar); return; }
        if (page.pages > 1) pager(bar);
        bar(home, bar);
        if (app.store.problem() != null && !app.hiddenProblem.equals(problem())) banner();
    }

    private static float[] area(Home.Spot s, float rowH) {
        int n = s.block.rows();
        return new float[]{s.column == 0 ? M : 632 - M - HALF, TOP + s.row * (rowH + GAP), s.block.wide() ? W : HALF, n * rowH + (n - 1) * GAP};
    }

    // ---------- Around the blocks

    /** What the top bar says about the time, to redraw it only when that changes. */
    boolean clockChanged() { return !clock.equals(clock(app.home())); }

    private String clock(Home home) {
        Date now = new Date();
        String c = "";
        if (home.look("clock").equals("digits")) c = DateFormat.getTimeFormat(app).format(now);
        else if (home.look("clock").equals("words")) c = words(now);
        return c + "\n" + ((Boolean) home.look("date") ? DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), now) : "");
    }

    /** "Ten past seven", to the nearest five minutes. */
    private String words(Date now) {
        Calendar c = Calendar.getInstance();
        c.setTime(now);
        int fives = Math.round(c.get(Calendar.MINUTE) / 5f), hour = c.get(Calendar.HOUR);
        String[] forms = app.getResources().getStringArray(R.array.clock_forms), hours = app.getResources().getStringArray(R.array.clock_hours);
        String s;
        if (fives % 12 == 0) s = app.getResources().getStringArray(R.array.clock_full)[(hour + fives / 12) % 12];
        else {
            // Each language decides from which form on it names the next hour, marked with a +.
            boolean next = forms[fives].startsWith("+");
            s = String.format(next ? forms[fives].substring(1) : forms[fives], hours[(hour + (next ? 1 : 0)) % 12]);
        }
        return s.substring(0, 1).toUpperCase(Locale.getDefault()) + s.substring(1);
    }

    private void topBar(Home home) {
        clock = clock(home);
        String[] parts = clock.split("\n", -1);
        float r = 632 - M, x = M, right = r - 178;
        if (!parts[0].isEmpty()) {
            ink.font(Ink.TITLE, home.look("clock").equals("words") ? 28 : 38).text(ink.fit(parts[0], right - x), x, home.look("clock").equals("words") ? 62 : 64, Ink.BLACK);
            x += ink.width(parts[0]) + 16;
        }
        boolean only = parts[0].isEmpty();
        ink.font(only ? Ink.TITLE : Ink.REGULAR, only ? 28 : 18);
        String date = parts[1];
        if (ink.width(date) > right - x) date = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM"), new Date()).toString();
        if (!parts[1].isEmpty() && right - x > 60) ink.text(ink.fit(date, right - x), x, only ? 62 : 63, only ? Ink.BLACK : Ink.TEXT2);
        ink.battery(r - 29, 45, app.battery, app.charging);
        if ((Boolean) home.look("battery")) ink.font(Ink.BOLD, 16).text(app.battery + "", r - 36, 58, Ink.BLACK, 1);
        ink.icon(app.wifi().isWifiEnabled() ? "wifi" : "wifi_off", r - 90, 52, 26, Ink.BLACK);
        page.zone(r - 114, 20, 48, 64, z -> app.run("wifi"));
        ink.icon("settings", r - 138, 52, 25, Ink.BLACK);
        if (app.updater.available()) ink.box(r - 129, 34, 12, 12, 6, Ink.BLACK, Ink.WHITE, 2);
        page.zone(r - 164, 20, 50, 64, z -> app.run("settings"));
    }

    private void bar(Home home, float y) {
        List<String> items = new ArrayList<>();
        for (String a : home.bar()) if (items.size() < MOST_IN_BAR && icon(a) != null) items.add(a);
        boolean names = (Boolean) home.look("bar_names");
        float w = 632f / Math.max(1, items.size());
        for (int i = 0; i < items.size(); i++) {
            String a = items.get(i);
            Apps.Entry e = entry(a);
            float cx = w * (i + .5f), cy = y + (names ? 40 : 56);
            if (e != null && !e.stockHome) ink.bitmap(app.apps.icon(e, ink.px(42)), cx - 21, cy - 21);
            else ink.icon(icon(a), cx, cy, 34, Ink.BLACK);
            boolean busy = e != null && app.opening == e;
            if (names || busy) ink.font(Ink.BOLD, 15).text(ink.fit(busy ? app.getString(R.string.opening) : label(a), w - 8), cx, y + (names ? 84 : 98), Ink.BLACK, .5f);
            page.zone(w * i, y, w, BAR, z -> app.run(a), e == null ? z -> app.settings.open("bar") : z -> { app.menu = e; page.invalidate(); });
        }
    }

    private void pager(float bar) {
        ink.font(Ink.BOLD, 15).text(app.getString(R.string.start_page_of, app.page + 1, page.pages), 316, bar + 6, Ink.BLACK, .5f);
        page.zone(216, bar - 18, 200, 40, z -> { app.page = (app.page + 1) % page.pages; app.redraw(); });
    }

    /** The app behind an action, or null. */
    Apps.Entry entry(String action) {
        if (action.equals("koreader")) return app.apps.koreader();
        for (Apps.Entry e : app.apps.all) {
            if (action.equals("tolino") ? e.stockHome : action.startsWith("app:") && Apps.action(e).equals(action)) return e;
        }
        return null;
    }

    /** Null if this reader can't do it. */
    String icon(String action) {
        if (action.startsWith("folder:")) return "folder";
        if (action.equals("tolino")) return entry(action) == null ? null : "home";
        if (action.equals("koreader") || action.startsWith("app:")) return entry(action) == null ? null : "apps";
        return action;
    }

    String label(String action) {
        Apps.Entry e = entry(action);
        if (e != null) return e.label;
        if (action.startsWith("folder:")) return Library.folder(action.substring(7)).replaceFirst(".*/", "");
        switch (action) {
            case "library": return app.getString(R.string.library);
            case "apps": return app.getString(R.string.apps);
            case "light": return app.getString(R.string.light);
            case "search": return app.getString(R.string.search);
            case "surprise": return app.getString(R.string.surprise);
            case "wifi": return app.getString(R.string.wifi);
            case "night": return app.getString(R.string.night);
            case "articles": return app.getString(R.string.block_articles);
            case "settings": return app.getString(R.string.settings);
            default: return action.startsWith("app:") ? action.substring(4) : action;
        }
    }

    private String problem() {
        Json.Wrong p = app.store.problem();
        return p == null ? "" : app.getString(R.string.file_line, p.line, app.getString(p.text, p.args));
    }

    /** Instead of the top bar, so the page below stays complete. */
    private void banner() {
        String text = problem();
        ink.rect(0, 0, 632, TOP - 8, Ink.WHITE);
        ink.box(M - 14, 8, W + 28, 86, 10, Ink.BLACK, 0, 0);
        ink.font(Ink.BOLD, 17);
        List<String> lines = ink.wrap(text, W - 90, 2);
        float y = lines.size() == 1 ? 45 : 34;
        for (String l : lines) { ink.text(l, M + 4, y, Ink.WHITE); y += 21; }
        ink.font(Ink.REGULAR, 15).text(ink.fit(app.getString(R.string.file_kept), W - 90), M + 4, y + 2, Ink.WHITE);
        ink.box(632 - M - 70, 30, 72, 42, 10, Ink.BLACK, Ink.WHITE, 2.5f);
        ink.font(Ink.BOLD, 18).text(app.getString(R.string.ok), 632 - M - 34, 57, Ink.WHITE, .5f);
        page.zone(0, 0, 632, TOP - 8, z -> { app.hiddenProblem = text; page.invalidate(); });
    }

    // ---------- Changing the page

    private void editor(List<List<Home.Spot>> all, float rowH, float bar) {
        page.clear();
        button(app.getString(R.string.done), M, bar + 26, W, 58, false, z -> { app.editing = null; app.redraw(); });
        if (page.pages > 1) pager(bar);
        if (all.isEmpty()) return;
        for (Home.Spot s : all.get(app.page)) {
            float[] a = area(s, rowH);
            String t = s.block.kind.type;
            page.zone(a[0] - 10, a[1] - 10, a[2] + 20, a[3] + 20, z -> { app.editing = t; page.invalidate(); });
        }
        for (Home.Spot s : all.get(app.page)) {
            if (!s.block.kind.type.equals(app.editing)) continue;
            float[] a = area(s, rowH);
            ink.box(a[0] - 12, a[1] - 10, a[2] + 24, a[3] + 20, 12, 0, Ink.BLACK, 5);
            float h = 84, y = a[1] + a[3] + 18;
            if (y + h > bar + 4) y = a[1] - 18 - h;
            if (y < 4) y = bar - h - 8; // a block as tall as the page
            ink.box(M - 12, y, W + 24, h, 12, Ink.WHITE, Ink.BLACK, 2.5f);
            page.zone(M - 12, y, W + 24, h, z -> { });
            String t = app.editing;
            tool(0, y, "up", R.string.move_up, p -> p.moveOnPage(p.block(t), -1));
            tool(1, y, "down", R.string.move_down, p -> p.moveOnPage(p.block(t), 1));
            tool(2, y, "apps", R.string.size, p -> p.block(t).nextVariant());
            tool(3, y, "settings", R.string.options, null);
            tool(4, y, "hide", R.string.hide, p -> p.block(t).raw.put("on", false));
        }
    }

    private void tool(int i, float y, String icon, int label, MainActivity.Edit e) {
        float w = (W + 24) / 5, x = M - 12 + i * w;
        ink.icon(icon, x + w / 2, y + 32, 26, Ink.BLACK);
        ink.font(Ink.BOLD, 14).text(ink.fit(app.getString(label), w - 6), x + w / 2, y + 68, Ink.BLACK, .5f);
        String t = app.editing;
        page.zone(x, y, w, 84, z -> {
            if (e == null) { app.settings.open("block:" + t); return; }
            app.change(e);
            List<List<Home.Spot>> all = app.home().pages();
            for (int p = 0; p < all.size(); p++) for (Home.Spot s : all.get(p)) if (s.block.kind.type.equals(t)) app.page = p;
            page.invalidate();
        });
    }

    // ---------- Blocks

    void block(Home.Block b, float x, float y, float w, float h) {
        type = b.kind.type;
        page.zone(x - 10, y - 8, w + 20, h + 16, z -> { }, z -> app.edit(b.kind.type));
        switch (type) {
            case "reading": reading(b, x, y, w, h); break;
            case "books": books(b, x, y, w, h); break;
            case "articles": articles(b, x, y, w, h); break;
            case "today": today(b, x, y, w, h); break;
            case "rhythm": if (b.wide()) months(b, x, y, w, h); else month(b, x, y, w, h); break;
            case "highlight": highlight(b, x, y, w, h); break;
            case "word": word(b, x, y, w, h); break;
            case "pick": pick(b, x, y, w, h); break;
            case "year": year(b, x, y, w, h); break;
            case "folders": folders(b, x, y, w, h); break;
            case "buttons": buttons(b, x, y, w, h); break;
            case "note": note(b, x, y, w, h); break;
            default:
        }
    }

    private Ink font(int face, float size) { return ink.font(face, size * scale); }

    /** Everything inside a block still opens the editor when held, unless it has its own menu. */
    private void tap(float x, float y, float w, float h, Page.Action a) {
        String t = type;
        page.zone(x, y, w, h, a, z -> app.edit(t));
    }

    private void tap(Book b, float x, float y, float w, float h) {
        String t = type;
        page.zone(x, y, w, h, z -> app.open(b), z -> { app.menu = b; app.menuBlock = t; page.invalidate(); });
    }

    /** On one line, in smaller type if it needs to. */
    private void squeeze(String s, int face, float size, float smallest, float x, float y, float w, int color, float align) {
        ink.font(face, size);
        while (ink.width(s) > w && size > smallest) ink.font(face, size -= .5f);
        ink.text(ink.fit(s, w), x, y, color, align);
    }

    private void heading(String left, String right, float x, float y, float w, Page.Action a) {
        float rw = 0;
        if (right != null) {
            font(Ink.REGULAR, 15).text(right, x + w, y + 17, Ink.TEXT2, 1);
            rw = ink.width(right) + 10;
        }
        if (titles) font(Ink.BOLD, 17).text(ink.fit(left, w - rw), x, y + 17, Ink.BLACK);
        if (a != null) tap(x - 6, y - 8, w + 12, 32, a);
    }

    /** For a block that has nothing to show yet. */
    private void hint(int text, float x, float y, float w, float h) { paragraph(app.getString(text), Ink.REGULAR, 18, 14, x, y, w, h, Ink.TEXT2, false); }

    /** Text in the largest size that fits, down to the smallest one, where the rest is cut off. Returns the last baseline. */
    private float paragraph(String s, int face, float largest, float smallest, float x, float y, float w, float h, int color, boolean draftOnly) {
        float size = largest * scale;
        while (true) {
            ink.font(face, size);
            float lh = size * 1.36f;
            int fit = Math.max(1, (int) ((h + lh - size * 1.1f) / lh));
            List<String> lines = ink.wrap(s, w, size <= smallest ? fit : fit + 1);
            if (lines.size() > fit) { size = Math.max(smallest, size - 1); continue; }
            float by = y + size * .95f;
            for (String l : lines) { if (!draftOnly) ink.text(l, x, by, color); by += lh; }
            return by - lh;
        }
    }

    private float message(String title, String text, float x, float y, float size) {
        ink.font(Ink.TITLE, size);
        for (String l : ink.wrap(title, W, 2)) { ink.text(l, x, y, Ink.BLACK); y += size * 1.2f; }
        ink.font(Ink.REGULAR, 20);
        for (String l : ink.wrap(text, 460, 3)) { ink.text(l, x, y, Ink.TEXT2); y += 28; }
        return y;
    }

    void button(String label, float x, float y, float w, float h, boolean busy, Page.Action a) {
        ink.box(x, y, w, h, 10, busy ? Ink.WHITE : Ink.BLACK, Ink.BLACK, 2.5f);
        float size = h > 54 ? 21 : 19;
        String s = busy ? app.getString(R.string.opening) : label;
        ink.font(Ink.BOLD, size);
        while (ink.width(s) > w - 20 && size > 13) ink.font(Ink.BOLD, size -= 1);
        ink.text(s, x + w / 2, y + h / 2 + size * .35f, busy ? Ink.BLACK : Ink.WHITE, .5f);
        if (a != null) page.zone(x, y, w, h, a);
    }

    // Now reading

    private void reading(Home.Block block, float x, float y, float w, float h) {
        Book b = app.data.current;
        if (b == null) { noBook(block, x, y, w, h); return; }
        String size = block.size();
        boolean large = size.equals("large"), small = size.equals("small"), half = !block.wide();
        float coverH = large ? Math.min(h, 380) : h, coverW = coverH * (large ? .72f : .67f);
        Bitmap art = app.covers.get(b, ink.px(coverW), ink.px(coverH));
        float[] s = ink.cover(b, art, app.covers.loading(), x, y, coverW, coverH);
        float tx = x + s[0] + (large ? 30 : half ? 16 : 24), tw = x + w - tx;
        tap(b, x, y, w, coverH);

        List<String> show = block.list("show"), lines = new ArrayList<>();
        long left = app.data.secondsLeft;
        String percent = show.contains("percent") ? app.getString(R.string.percent_read, b.percent()) : null;
        if (show.contains("time_left") && left > 60) lines.add(app.getString(R.string.time_left, app.duration(left / 60)));
        int done = show.contains("finish_date") ? app.data.days.finish(left) : -1;
        if (done >= 0 && !small && !half) lines.add(finish(done));
        int today = app.data.days.minutes(app.data.days.today);
        if (show.contains("today") && today > 0 && !small && !half) lines.add(app.getString(R.string.read_today, app.duration(today)));
        String author = show.contains("author") ? b.author : "";
        String go = app.getString(large ? R.string.continue_reading : R.string.go_on);

        if (small) {
            float bw = 132, room = tw - bw - 20;
            font(Ink.TITLE, 22).text(ink.fit(b.title, room), tx, y + h / 2 - 5, Ink.BLACK);
            String line = percent == null ? "" : percent;
            for (String l : lines) line += (line.isEmpty() ? "" : ", ") + (percent == null ? l : l.substring(0, 1).toLowerCase(Locale.getDefault()) + l.substring(1));
            font(Ink.REGULAR, 17).text(ink.fit(line, room), tx, y + h / 2 + 22, Ink.TEXT2);
            button(go, x + w - bw, y + (h - 52) / 2, bw, 52, app.opening == b, z -> app.open(b));
            return;
        }
        // Long German compounds get smaller type instead of being chopped.
        float type = (large ? 36 : half ? 21 : 28) * scale;
        ink.font(Ink.TITLE, type);
        for (String word : b.title.split(" ")) while (ink.width(word) > tw && type > (half ? 15 : 20)) ink.font(Ink.TITLE, type -= 1);
        float ty = y + type * .9f;
        for (String l : ink.wrap(b.title, tw, large ? 4 : half ? 3 : 2)) { ink.text(l, tx, ty, Ink.BLACK); ty += type * 1.17f; }
        if (!author.isEmpty()) {
            float a = (large ? 20 : half ? 15 : 18) * scale;
            ink.font(Ink.REGULAR, a);
            ty += large ? 2 : -3;
            for (String l : ink.wrap(author, tw, large ? 2 : 1)) { ink.text(l, tx, ty, Ink.TEXT2); ty += a * 1.3f; }
        }
        if (half) {
            float line = y + h - 5;
            font(Ink.REGULAR, 15);
            if (!lines.isEmpty()) { squeeze(app.getString(R.string.left, app.duration(left / 60)), Ink.REGULAR, 15 * scale, 12, tx, line, tw, Ink.TEXT2, 0); line -= 24 * scale; }
            if (app.opening == b) ink.font(Ink.BOLD, 17).text(ink.fit(app.getString(R.string.opening), tw), tx, line, Ink.BLACK);
            else if (percent != null) font(Ink.BOLD, 26).text(app.getString(R.string.percent, b.percent()), tx, line, Ink.BLACK);
            return;
        }
        float bw = large ? tw : 132, bh = large ? 58 : 52, by = y + coverH - bh, line = large ? by - 22 : y + h - 6, room = large ? tw : tw - bw - 16, step = 25 * scale;
        // What doesn't fit under the title goes first, starting with the least important.
        int most = Math.max(1, (int) ((line - ty) / step) + 1) - (percent == null ? 0 : 1);
        while (lines.size() > Math.max(0, most)) lines.remove(lines.size() - 1);
        for (int i = lines.size() - 1; i >= 0; i--) { font(Ink.REGULAR, large ? 18 : 17).text(ink.fit(lines.get(i), room), tx, line, Ink.TEXT2); line -= step; }
        if (percent != null) font(Ink.BOLD, large ? 20 : 18).text(ink.fit(percent, room), tx, line, Ink.BLACK);
        button(go, large ? tx : x + w - bw, by, bw, bh, app.opening == b, z -> app.open(b));
    }

    private String finish(int day) {
        int in = day - app.data.days.today;
        if (in == 0) return app.getString(R.string.done_today);
        String when = DateFormat.format(in < 7 ? "EEEE" : DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM"), Days.noon(day)).toString();
        return app.getString(R.string.done_by, when);
    }

    private void noBook(Home.Block block, float x, float y, float w, float h) {
        boolean none = app.data.books.isEmpty(), small = block.size().equals("small");
        String title = app.getString(none ? R.string.empty_title : R.string.no_history_title), label = app.getString(none ? R.string.open_koreader : R.string.open_library);
        Page.Action a = z -> app.run(none ? "koreader" : "library");
        if (small) {
            font(Ink.TITLE, 22).text(ink.fit(title, w - 190), x, y + h / 2 + 8, Ink.BLACK);
            button(label, x + w - 180, y + (h - 52) / 2, 180, 52, app.opening != null, a);
            return;
        }
        float below = paragraph(title, Ink.TITLE, block.wide() ? 32 : 24, 18, x, y, w, 80, Ink.BLACK, false);
        if (block.wide()) paragraph(app.getString(none ? R.string.empty_text : R.string.no_history_text), Ink.REGULAR, 18, 15, x, below + 14, w * .85f, 56, Ink.TEXT2, false);
        button(label, x, y + Math.min(h, 240) - 54, block.wide() ? 240 : w, 52, app.opening != null, a);
    }

    // Book shelf

    private void books(Home.Block block, float x, float y, float w, float h) {
        List<Book> books = new ArrayList<>();
        String folder = block.is("from", "folder") && !block.text("folder").isEmpty() ? Library.folder(block.text("folder")) : null;
        boolean fresh = block.is("from", "new"), reading = app.home().shows("reading"), spines = block.is("style", "spines");
        for (Book b : app.data.books) {
            if (folder != null ? !b.path.startsWith(folder + "/") : b.state == Book.FINISHED || fresh && b.state != Book.NEW || !app.data.isBook(b) && app.home().shows("articles")) continue;
            if (reading && b == app.data.current) continue;
            books.add(b);
        }
        Collections.sort(books, (a, b) -> Long.compare(b.freshness(), a.freshness()));
        float shelf = y + h - 5;
        ink.rect(x - 10, shelf, w + 20, 5, Ink.BLACK);
        boolean titled = !block.wide() || spines;
        if (titled) {
            String name = folder != null ? folder.replaceFirst(".*/", "") : app.getString(fresh ? R.string.val_new : R.string.val_recent);
            heading(name, null, x, y, w, z -> { if (folder != null) app.openFolder(folder); else app.run("library"); });
        }
        if (books.isEmpty()) { hint(R.string.no_books, x, y + 32, w, h - 50); return; }
        float top = y + (titled ? 29 : 0);
        if (spines) { spines(books, x, shelf, w, shelf - top - 8); return; }
        int n = block.wide() ? 4 : 2;
        float gap = 24, cw = Math.min(118, (w - gap * (n - 1)) / n);
        if (!block.wide()) cw = Math.min(cw, (shelf - top) * .72f);
        for (int i = 0; i < Math.min(n, books.size()); i++) cover(books.get(i), x + i * (w + gap) / n, shelf, cw, shelf - top);
    }

    private void cover(Book b, float x, float shelf, float w, float h) {
        Bitmap art = app.covers.get(b, ink.px(w), ink.px(h));
        float[] s = ink.coverSize(art, w, h);
        ink.cover(b, art, app.covers.loading(), x, shelf - s[1], w, h);
        if (app.opening == b) veil(x, shelf - s[1], s[0], s[1]);
        tap(b, x - 6, shelf - h, w + 12, h + 5);
    }

    void veil(float x, float y, float w, float h) {
        ink.font(Ink.BOLD, 14);
        ink.rect(x, y + h / 2 - 16, w, 32, Ink.BLACK);
        ink.text(ink.fit(app.getString(R.string.opening), w - 4), x + w / 2, y + h / 2 + 5, Ink.WHITE, .5f);
    }

    /** Thicker spines for longer books. Heights only vary to look like a shelf. */
    private void spines(List<Book> books, float x, float shelf, float w, float h) {
        float at = x;
        for (int i = 0; i < books.size(); i++) {
            Book b = books.get(i);
            float t = thickness(b), high = h * (.8f + .2f * (Math.abs(b.path.hashCode()) % 100) / 100f);
            if (at + t > x + w) break;
            ink.spine(app.opening == b ? app.getString(R.string.opening) : b.title, at, shelf, t, high, i % 2 == 0);
            tap(b, at - 6, shelf - h, t + 12, h + 5);
            at += t + 12;
        }
    }

    private static float thickness(Book b) { return b.pages == 0 ? 36 : Math.max(28, Math.min(74, 24 + b.pages / 14f)); }

    // Articles

    private void articles(Home.Block block, float x, float y, float w, float h) {
        List<Book> list = new ArrayList<>();
        int fresh = 0, unread = 0, minutes = 0;
        for (Book b : app.data.books) {
            if (!app.data.isArticle(b)) continue;
            if (b.state == Book.NEW) fresh++;
            if (b.state != Book.FINISHED) { unread++; minutes += b.minutes(); }
            else if (block.is("hide_finished")) continue;
            list.add(b);
        }
        boolean large = block.size().equals("large"), time = block.is("reading_time");
        String right = null;
        if (large && unread > 0) right = minutes > 0 && time ? app.getString(R.string.unread_time, unread, app.duration(minutes)) : app.getString(R.string.unread_count, unread);
        else if (fresh > 0) right = app.getString(R.string.new_count, fresh);
        String folder = app.data.articles;
        heading(app.getString(R.string.block_articles), right, x, y, w, folder == null ? null : z -> app.openFolder(folder));
        boolean shortest = block.is("first", "shortest"), oldest = block.is("first", "oldest");
        Collections.sort(list, (a, b) -> {
            if (shortest) return Integer.compare(a.words == 0 ? Integer.MAX_VALUE : a.words, b.words == 0 ? Integer.MAX_VALUE : b.words);
            return oldest ? Long.compare(a.modified, b.modified) : Long.compare(b.modified, a.modified);
        });
        if (list.isEmpty()) { hint(folder == null ? R.string.no_articles_folder : R.string.no_articles, x, y + 32, w, h - 34); return; }
        int n = Math.max(1, Math.round((h - 24) / 54));
        float rowH = (h - 24) / n, big = block.wide() ? 19 : 16, small = block.wide() ? 15 : 14;
        for (int i = 0; i < Math.min(n, list.size()); i++) {
            Book b = list.get(i);
            float ry = y + 24 + i * rowH;
            ink.rect(x, ry, w, 1.5f, Ink.GREY);
            String sub = b.author, length = time && b.minutes() > 0 ? app.duration(b.minutes()) : "";
            if (b.state == Book.READING) length = app.getString(R.string.percent, b.percent());
            if (app.opening == b) length = app.getString(R.string.opening);
            float room = w;
            if (block.wide() && !length.isEmpty()) {
                font(Ink.REGULAR, 17).text(length, x + w, ry + rowH / 2 + 6, Ink.BLACK, 1);
                room -= ink.width(length) + 16;
            } else if (!length.isEmpty()) sub = length + (sub.isEmpty() ? "" : ", " + sub);
            float base = ry + rowH / 2 - (sub.isEmpty() ? -6 : 3);
            font(b.state == Book.FINISHED ? Ink.REGULAR : Ink.BOLD, big).text(ink.fit(b.title, room), x, base, Ink.BLACK);
            font(Ink.REGULAR, small).text(ink.fit(sub, room), x, base + 19.5f * scale, Ink.TEXT2);
            tap(b, x - 6, ry, w + 12, rowH);
        }
    }

    // Today's goal

    private void today(Home.Block block, float x, float y, float w, float h) {
        Days d = app.data.days;
        int now = d.minutes(d.today), goal = block.number("goal_minutes"), row = d.streak();
        String streak = block.is("streak") && row > 1 ? app.getString(R.string.streak, row) : null;
        if (block.size().equals("small")) {
            String text = goal == 0 ? app.getString(R.string.read_today, minutes(now)) : app.getString(block.wide() ? R.string.of_goal_today : R.string.of_goal, now, goal);
            float rw = 0;
            if (streak != null) {
                font(Ink.REGULAR, block.wide() ? 17 : 15).text(streak, x + w, y + 36, Ink.TEXT2, 1);
                rw = ink.width(streak) + 10;
            }
            font(Ink.BOLD, block.wide() ? 20 : 18).text(ink.fit(text, w - rw), x, y + 36, Ink.BLACK);
            float part = goal == 0 ? 0 : Math.min(1, now / (float) goal);
            ink.box(x, y + 52, w, 16, 8, Ink.WHITE, Ink.BLACK, 2.5f);
            if (part > 0) ink.box(x, y + 52, Math.max(16, w * part), 16, 8, Ink.BLACK, 0, 0);
            return;
        }
        String big = minutes(now), of = goal == 0 ? app.getString(R.string.today_word) : app.getString(R.string.of_today, goal);
        font(Ink.BOLD, 28).text(big, x, y + 27, Ink.BLACK);
        float at = ink.width(big) + 10;
        font(Ink.REGULAR, 16).text(ink.fit(of, w - at), x + at, y + 27, Ink.TEXT2);
        at += ink.width(ink.fit(of, w - at)) + 14;
        if (streak != null && ink.width(streak) < w - at) ink.text(streak, x + w, y + 27, Ink.TEXT2, 1);

        float rod = y + 46, room = h - 46 - 24;
        int most = Math.max(20, goal * 5 / 4);
        for (int i = 0; i < 7; i++) most = Math.max(most, d.minutes(d.today - i));
        String[] names = new DateFormatSymbols().getShortWeekdays();
        float step = (w - 12) / 7;
        // Behind the ribbons, so reaching it looks different from missing it.
        if (goal > 0) ink.dashes(x, x + w, rod + 5 + room * goal / most, 2, Ink.GREY);
        for (int i = 0; i < 7; i++) {
            int day = d.today - 6 + i, m = d.minutes(day);
            float cx = x + 6 + step * (i + .5f);
            if (m > 0) ink.ribbon(cx - 10, rod + 5, 20, Math.max(12, room * m / most));
            font(day == d.today ? Ink.BOLD : Ink.REGULAR, 14).text(names[Days.weekday(day) + 1].replace(".", ""), cx, y + h - 3, Ink.BLACK, .5f);
        }
        ink.rect(x, rod, w, 5, Ink.BLACK);
    }

    private String minutes(int m) { return m == 0 ? app.getString(R.string.min, 0) : app.duration(m); }

    // Reading rhythm

    /** The size of a dot, not its shade: e-ink shows few greys, and small differences between them get lost. */
    private static float dot(int minutes, float largest) { return minutes == 0 ? 1.8f : largest * (minutes < 15 ? .48f : minutes < 45 ? .73f : 1); }

    private void months(Home.Block block, float x, float y, float w, float h) {
        Days d = app.data.days;
        int best = d.bestStreak(), first = Calendar.getInstance().getFirstDayOfWeek() - 1, weeks = 24;
        heading(app.getString(R.string.block_rhythm), block.is("streak") && best > 1 ? app.getString(R.string.best_streak, best) : null, x, y, w, null);
        float top = y + 42, step = (h - 42 - 24) / 6.4f, left = x + 52, col = (w - 52) / weeks;
        String[] names = new DateFormatSymbols().getShortWeekdays();
        int start = d.today - Math.floorMod(Days.weekday(d.today) - first, 7) - 7 * (weeks - 1);
        font(Ink.REGULAR, 14);
        for (int r = 0; r < 7; r += 3) ink.text(names[(first + r) % 7 + 1].replace(".", ""), x, top + r * step + 5, Ink.TEXT2);
        float labelled = 0;
        for (int day = start; day <= d.today; day++) {
            int c = (day - start) / 7, r = (day - start) % 7;
            float cx = left + col * (c + .5f);
            ink.dot(cx, top + r * step, dot(d.minutes(day), 8.2f), Ink.BLACK);
            String date = DateFormat.format("d", Days.noon(day)).toString();
            if ((date.equals("1") || day == start) && cx > labelled) {
                String name = DateFormat.format("MMM", Days.noon(day)).toString().replace(".", "");
                if (day == start && Integer.parseInt(DateFormat.format("d", Days.noon(day)).toString()) > 14) continue; // the next one needs the space
                font(Ink.REGULAR, 14);
                float lx = Math.min(cx - 8, x + w - ink.width(name));
                ink.text(name, lx, y + h - 3, Ink.TEXT2);
                labelled = lx + ink.width(name) + 14;
            }
        }
    }

    private void month(Home.Block block, float x, float y, float w, float h) {
        Days d = app.data.days;
        Calendar c = Calendar.getInstance();
        int first = c.getFirstDayOfWeek() - 1, length = c.getActualMaximum(Calendar.DAY_OF_MONTH), one = d.today - c.get(Calendar.DAY_OF_MONTH) + 1, total = 0;
        for (int i = 0; i < length; i++) total += d.minutes(one + i);
        int offset = Math.floorMod(Days.weekday(one) - first, 7), rows = (offset + length + 6) / 7;
        heading(DateFormat.format("LLLL", c).toString(), total > 0 ? app.duration(total) : null, x, y, w, null);
        String[] names = new DateFormatSymbols().getShortWeekdays();
        float step = (w - 28) / 6, top = y + 62, rowH = (h - 62 - 10) / Math.max(1, rows - 1);
        rowH = Math.min(rowH, 29);
        font(Ink.REGULAR, 14);
        for (int i = 0; i < 7; i++) ink.text(names[(first + i) % 7 + 1].substring(0, 1), x + 14 + i * step, y + 42, Ink.TEXT2, .5f);
        for (int i = 0; i < length; i++) {
            float cx = x + 14 + (offset + i) % 7 * step, cy = top + (offset + i) / 7 * rowH;
            if (one + i <= d.today) ink.dot(cx, cy, dot(d.minutes(one + i), Math.min(11, rowH * .46f)), Ink.BLACK);
            else ink.dot(cx, cy, 1.8f, Ink.GREY);
        }
    }

    // Highlight, word, pick

    /** The same choice all day or until the next visit, and another one for each tap on "Another". */
    private int choice(Home.Block block, int n) {
        if (skippedOn != app.data.days.today) skipped.clear();
        skippedOn = app.data.days.today;
        Integer skip = skipped.get(block.kind.type);
        long seed = block.is("change", "visit") ? visits * 31L + 7 : app.data.days.today;
        return (new Random(seed * 1_000_003 + block.kind.type.hashCode()).nextInt(n) + (skip == null ? 0 : skip)) % n;
    }

    private void another(Home.Block block) {
        Integer n = skipped.get(block.kind.type);
        skipped.put(block.kind.type, n == null ? 1 : n + 1);
        page.invalidate();
    }

    private void highlight(Home.Block block, float x, float y, float w, float h) {
        List<Library.Quote> all = new ArrayList<>();
        Book now = app.data.current;
        for (Library.Quote q : app.data.marks) if (block.is("book", "all") || now != null && now.title.equals(q.book)) all.add(q);
        if (all.isEmpty()) {
            heading(app.getString(R.string.block_highlight), null, x, y, w, null);
            if (app.data.hasMarks) hint(R.string.no_marks, x, y + 32, w, h - 34);
            return;
        }
        Library.Quote q = all.get(choice(block, all.size()));
        String text = q.text.matches("[\"“„»«‘‚].*") ? q.text : app.getString(R.string.quoted, q.text);
        paragraph(text, Ink.TITLE, block.wide() ? 36 : 22, block.wide() ? 17 : 15, x, y + 4, w, h - 40, Ink.BLACK, false);
        String another = app.getString(R.string.another);
        float room = w;
        if (all.size() > 1) {
            float aw = another(another, x + w, y + h - 6);
            room -= aw + 14;
            tap(x + w - aw - 14, y + h - 36, aw + 24, 46, z -> another(block));
        }
        String from = q.time == 0 ? q.book : q.book + ", " + DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMMyyyy"), q.time);
        font(Ink.REGULAR, block.wide() ? 16 : 15).text(ink.fit(from, room), x, y + h - 6, Ink.TEXT2);
    }

    private float another(String s, float right, float y) {
        font(Ink.BOLD, 15).text(s, right, y, Ink.BLACK, 1);
        float w = ink.width(s);
        ink.line(right - w, y + 5, right, y + 5, 1.5f, Ink.BLACK);
        return w;
    }

    private void word(Home.Block block, float x, float y, float w, float h) {
        List<Library.Quote> all = app.data.words;
        heading(app.getString(R.string.block_word), null, x, y, w, null);
        if (all.size() > 1) tap(x, y, w, h, z -> another(block));
        if (all.isEmpty()) { if (app.data.hasWords) hint(R.string.no_words, x, y + 32, w, h - 34); return; }
        Library.Quote q = all.get(choice(block, all.size()));
        float size = 30 * scale;
        ink.font(Ink.TITLE, size);
        while (ink.width(q.text) > w && size > 18) ink.font(Ink.TITLE, size -= 1);
        ink.text(ink.fit(q.text, w), x, y + 58, Ink.BLACK);
        if (q.sentence != null) paragraph("…" + around(q.sentence, q.text) + "…", Ink.TITLE, 17, 14, x, y + 72, w, h - 72 - 30, Ink.BLACK, false);
        String when = DateUtils.getRelativeTimeSpanString(q.time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString();
        font(Ink.REGULAR, 15).text(ink.fit(q.book == null ? when : q.book + ", " + when, w), x, y + h - 6, Ink.TEXT2);
    }

    /** The part of a long sentence next to the word. */
    private static String around(String sentence, String word) {
        int at = sentence.indexOf(word), from = Math.max(0, at - 45), to = Math.min(sentence.length(), Math.max(0, at) + word.length() + 60);
        if (from > 0) from = Math.max(from, sentence.indexOf(' ', from) + 1);
        if (to < sentence.length()) to = Math.max(at + word.length(), sentence.lastIndexOf(' ', to));
        return sentence.substring(from, to).trim();
    }

    /** An unread book, or null. Prefers any order but the shelf's, which shows the newest anyway. */
    private Book unread(Home.Block block) {
        List<Book> all = new ArrayList<>();
        String folder = block.text("folder").isEmpty() ? null : Library.folder(block.text("folder"));
        for (Book b : app.data.books) if (b.state == Book.NEW && (folder == null ? app.data.isBook(b) : b.path.startsWith(folder + "/"))) all.add(b);
        return all.isEmpty() ? null : all.get(choice(block, all.size()));
    }

    private void pick(Home.Block block, float x, float y, float w, float h) {
        Book b = unread(block);
        if (b == null) {
            heading(app.getString(R.string.block_pick), null, x, y, w, null);
            hint(R.string.no_unread, x, y + 32, w, h - 34);
            return;
        }
        Bitmap art = app.covers.get(b, ink.px(h * .67f), ink.px(h));
        float[] s = ink.cover(b, art, app.covers.loading(), x, y, h * .67f, h);
        if (app.opening == b) veil(x, y, s[0], s[1]);
        float tx = x + s[0] + 16, tw = x + w - tx;
        tap(b, x, y, w, h);
        float ty = y + 17;
        if (titles) { font(Ink.REGULAR, 15).text(ink.fit(app.getString(R.string.block_pick), tw), tx, ty, Ink.TEXT2); ty += 28 * scale; }
        float below = paragraph(b.title, Ink.TITLE, 20, 14, tx, ty - 17, tw, 74, Ink.BLACK, false);
        font(Ink.REGULAR, 14).text(ink.fit(b.author, tw), tx, below + 21, Ink.TEXT2);
        String label = app.getString(R.string.another);
        ink.box(tx, y + h - 44, tw, 44, 10, Ink.WHITE, Ink.BLACK, 2.5f);
        ink.font(Ink.BOLD, 16).text(ink.fit(label, tw - 10), tx + tw / 2, y + h - 16, Ink.BLACK, .5f);
        tap(tx, y + h - 50, tw, 56, z -> another(block));
    }

    /** Opens any unread book. */
    void surprise() {
        List<Book> all = new ArrayList<>();
        if (app.data != null) for (Book b : app.data.books) if (b.state == Book.NEW && app.data.isBook(b)) all.add(b);
        if (all.isEmpty()) app.say(R.string.no_unread); else app.open(all.get(new Random().nextInt(all.size())));
    }

    // Books this year

    private void year(Home.Block block, float x, float y, float w, float h) {
        Calendar c = Calendar.getInstance();
        String year = "" + c.get(Calendar.YEAR);
        List<Book> done = new ArrayList<>();
        for (Book b : app.data.books) if (b.state == Book.FINISHED && b.marked != null && b.marked.startsWith(year) && app.data.isBook(b)) done.add(b);
        Collections.sort(done, (a, b) -> a.marked.compareTo(b.marked));
        int n = done.size(), goal = block.number("goal_books"), left = Math.max(0, goal - n);
        if (!block.wide()) {
            heading(year, null, x, y, w, null);
            font(Ink.TITLE, 72).text("" + n, x, y + 112, Ink.BLACK);
            float at = x + ink.width("" + n) + 14;
            paragraph(goal > 0 ? app.getString(R.string.of_books_finished, goal) : app.getResources().getQuantityString(R.plurals.books_finished, n), Ink.REGULAR, 17, 14, at, y + 66, x + w - at, 50, Ink.TEXT2, false);
            int days = c.getActualMaximum(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR) + 1;
            String last = goal == 0 ? null : left == 0 ? app.getString(R.string.goal_reached) : app.getString(R.string.to_go, left, app.getResources().getQuantityString(R.plurals.days_left, days, days));
            if (last != null) font(Ink.BOLD, 16).text(ink.fit(last, w), x, y + h - 8, Ink.BLACK);
            return;
        }
        heading(app.getResources().getQuantityString(R.plurals.books_in_year, n, n, year), goal > 0 ? app.getString(R.string.goal_books, goal) : null, x, y, w, null);
        float shelf = y + h - 5, room = shelf - y - 34, sum = 0;
        ink.rect(x - 10, shelf, w + 20, 5, Ink.BLACK);
        if (n == 0) { hint(R.string.none_this_year, x, y + 34, w, 60); }
        for (Book b : done) sum += thickness(b) + 2;
        sum += Math.min(left, 60) * 16;
        float shrink = Math.min(1, w / Math.max(1, sum)), at = x;
        for (int i = 0; i < n; i++) {
            Book b = done.get(i);
            float t = thickness(b) * shrink, high = room * (.75f + .25f * (Math.abs(b.path.hashCode()) % 100) / 100f);
            ink.spine(b.title, at, shelf, t, high, i % 2 == 0);
            tap(b, at, shelf - room, t, room);
            at += t + 2 * shrink;
        }
        if (n > 0) for (int i = 0; i < Math.min(left, 60); i++) {
            float t = 13 * shrink;
            for (float dy = shelf - room * .75f; dy < shelf; dy += 11) for (int side = 0; side < 2; side++) ink.line(at + 1 + side * t, dy, at + 1 + side * t, Math.min(shelf, dy + 6), 1.5f, Ink.GREY);
            ink.line(at + 1, shelf - room * .75f, at + 1 + t, shelf - room * .75f, 1.5f, Ink.GREY);
            at += t + 3 * shrink;
        }
    }

    // Folders, buttons, note

    private void folders(Home.Block block, float x, float y, float w, float h) {
        List<Folder> show = new ArrayList<>();
        for (String p : block.list("folders")) {
            Folder f = Folder.of(Library.folder(p), app.data.books);
            if (!f.all.isEmpty() && show.size() < 4) show.add(f);
        }
        if (show.isEmpty()) for (Folder f : Folder.of(Folder.top(app.data.books), app.data.books).folders()) if (show.size() < 4) show.add(f);
        heading(app.getString(R.string.block_folders), app.getString(R.string.all_folders), x, y, w, z -> app.openFolder(null));
        if (show.isEmpty()) { hint(R.string.no_folders, x, y + 32, w, h - 34); return; }
        float gap = 24, fw = (w - 3 * gap) / 4, fh = h - 24 - 10 - 44;
        for (int i = 0; i < show.size(); i++) {
            Folder f = show.get(i);
            float fx = x + i * (fw + gap);
            folder(f, fx, y + 32, fw, fh);
            tap(fx - 8, y + 28, fw + 16, h - 26, z -> app.openFolder(f.path));
        }
    }

    /** A folder with up to four of its covers peeking out, its name and number of books below. */
    void folder(Folder f, float x, float y, float w, float h) {
        float tab = 12, gap = 6, cw = (w - 3 * gap - 6) / 2, ch = (h - tab - 3 * gap - 6) / 2;
        ink.box(x, y, w * .46f, tab + 12, 5, Ink.BLACK, 0, 0);
        ink.box(x, y + tab, w, h - tab, 5, Ink.WHITE, Ink.BLACK, 2.5f);
        List<Book> inside = f.newest(4);
        for (int i = 0; i < inside.size(); i++) {
            Book b = inside.get(i);
            Bitmap art = app.covers.get(b, ink.px(cw), ink.px(ch));
            float[] s = ink.coverSize(art, cw, ch);
            float cx = x + gap + 3 + i % 2 * (cw + gap) + (cw - s[0]) / 2, cy = y + tab + gap + 3 + i / 2 * (ch + gap);
            if (art != null) ink.bitmap(art, cx, cy);
            ink.box(cx, cy, s[0], s[1], 0, 0, Ink.BLACK, 1.2f);
        }
        ink.font(Ink.BOLD, 15.5f).text(ink.fit(f.name(), w), x, y + h + 21, Ink.BLACK);
        ink.font(Ink.REGULAR, 14.5f).text(app.count(R.plurals.books, f.all.size()), x, y + h + 40, Ink.TEXT2);
    }

    private void buttons(Home.Block block, float x, float y, float w, float h) {
        List<String> items = new ArrayList<>();
        for (String a : block.list("items")) if (icon(a) != null) items.add(a);
        if (items.isEmpty()) { hint(R.string.no_buttons, x, y, w, h); return; }
        int most = block.wide() ? MOST_BUTTONS : 4, n = Math.min(most, items.size());
        float gap = block.wide() ? 15 : 16, bw = block.wide() ? (w - gap * (most - 1)) / most : (w - gap) / 2, bh = block.wide() ? h : (h - GAP) / 2;
        for (int i = 0; i < n; i++) {
            String a = items.get(i);
            float bx = x + (block.wide() ? i : i % 2) * (bw + gap), by = y + (block.wide() ? 0 : i / 2) * (bh + GAP);
            Apps.Entry e = entry(a);
            ink.box(bx, by, bw, bh, 10, Ink.WHITE, Ink.BLACK, 2.5f);
            if (e != null && !e.stockHome) ink.bitmap(app.apps.icon(e, ink.px(32)), bx + bw / 2 - 16, by + bh / 2 - 29);
            else ink.icon(a.equals("wifi") && !app.wifi().isWifiEnabled() ? "wifi_off" : icon(a), bx + bw / 2, by + bh / 2 - 13, 28, Ink.BLACK);
            squeeze(e != null && app.opening == e ? app.getString(R.string.opening) : label(a), Ink.BOLD, 15, 12, bx + bw / 2, by + bh / 2 + 25, bw - 10, Ink.BLACK, .5f);
            tap(bx, by, bw, bh, z -> app.run(a));
        }
    }

    private void note(Home.Block block, float x, float y, float w, float h) {
        String text = app.data.note, title = null, from = null;
        boolean small = block.size().equals("small");
        ink.box(x, y, w, h, 10, Ink.WHITE, Ink.BLACK, 2.5f);
        if (!app.data.hasNote) return;
        if (text == null || text.isEmpty()) { paragraph(app.getString(R.string.no_note, block.text("file")), Ink.REGULAR, 17, 14, x + 16, y + 14, w - 32, h - 26, Ink.TEXT2, false); return; }
        if (text.startsWith("# ")) {
            int end = text.indexOf('\n');
            title = text.substring(2, end < 0 ? text.length() : end).trim();
            text = end < 0 ? "" : text.substring(end).trim();
        }
        int last = text.lastIndexOf('\n') + 1;
        if (text.startsWith("-- ", last)) {
            from = text.substring(last + 3).trim();
            text = text.substring(0, last).trim();
        }
        text = text.replaceAll("\\s*\n\\s*", " ");
        String when = (app.data.days.today == Days.of(app.data.noteTime, java.util.TimeZone.getDefault()) ? DateFormat.getTimeFormat(app) : DateFormat.getDateFormat(app)).format(new Date(app.data.noteTime));
        if (small) {
            font(Ink.REGULAR, 15).text(when, x + w - 18, y + h / 2 + 5, Ink.TEXT2, 1);
            float room = w - 36 - ink.width(when) - 16;
            String all = title == null ? text : text.isEmpty() ? title : title + ". " + text;
            // Drawn in the middle: measure first.
            float end = paragraph(all, Ink.REGULAR, 18, 14, x + 18, y, room, h - 16, 0, true);
            paragraph(all, Ink.REGULAR, 18, 14, x + 18, y + (h - (end - y)) / 2 - 3, room, h - 16, Ink.BLACK, false);
            return;
        }
        float ty = y + 14;
        if (title != null) { font(Ink.BOLD, 18).text(ink.fit(title, w - 32), x + 16, ty + 17, Ink.BLACK); ty += 28 * scale; }
        paragraph(text, Ink.REGULAR, 17, 13, x + 16, ty, w - 32, y + h - 36 - ty, Ink.BLACK, false);
        font(Ink.REGULAR, 14).text(ink.fit(from == null ? when : from + ", " + when, w - 32), x + 16, y + h - 14, Ink.TEXT2);
    }
}
