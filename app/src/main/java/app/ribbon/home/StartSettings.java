package app.ribbon.home;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The settings of the start page: which blocks it has, their options, its look, and ready pages. Every
 * change goes through {@link MainActivity#change}, so it also ends up in home.json.
 */
final class StartSettings {
    private static final float M = Page.M, W = Page.W, TOP = 100, ROW = 66;

    private interface Row { void draw(float y); }

    private final MainActivity app;
    private final Page page;
    private final Ink ink;
    /** The open screens, the last one in front: "blocks", "look", "ready", "bar", "block:articles", "pick:articles:folder". */
    private final ArrayDeque<String> open = new ArrayDeque<>();
    /** The page to return to in each screen below. */
    private final ArrayDeque<Integer> pages = new ArrayDeque<>();
    private final List<Row> rows = new ArrayList<>();
    private int from;

    StartSettings(MainActivity app, Page page) {
        this.app = app;
        this.page = page;
        ink = page.ink;
    }

    void open(String what) {
        if (app.screen != MainActivity.START) {
            open.clear();
            pages.clear();
            from = app.screen;
        }
        pages.push(app.page);
        open.push(what);
        app.screen = MainActivity.START;
        app.page = 0;
        app.menu = null;
        app.redraw();
    }

    void back() {
        open.poll();
        app.page = pages.isEmpty() ? 0 : pages.pop();
        if (open.isEmpty()) app.screen = from;
        app.redraw();
    }

    void draw() {
        String now = open.peek();
        rows.clear();
        if (now == null || now.equals("blocks")) blocks();
        else if (now.equals("look")) look();
        else if (now.equals("ready")) ready();
        else if (now.equals("bar")) actions(app.getString(R.string.opt_bar), app.home().bar(), StartPage.MOST_IN_BAR, Home::bar);
        else if (now.startsWith("block:")) options(app.home().block(now.substring(6)));
        else {
            String[] p = now.split(":");
            Home.Block b = app.home().block(p[1]);
            for (Home.Option o : b.kind.options) {
                if (!o.key.equals(p[2])) continue;
                if (o.kind == Home.FOLDER) folder(b, o);
                else if (o.kind == Home.FOLDERS) folders(b, o);
                else actions(app.getString(o.title), b.list(o.key), StartPage.MOST_BUTTONS, (h, items) -> h.block(p[1]).raw.put(p[2], new ArrayList<Object>(items)));
            }
        }
    }

    /** The rows that fit from here down; the rest goes to further pages. */
    private void list(float top, float rowH) {
        int per = Math.max(1, (int) ((page.H - 66 - top) / rowH));
        page.pages = Math.max(1, (rows.size() + per - 1) / per);
        app.page = Math.min(app.page, page.pages - 1);
        for (int i = 0; i < per && app.page * per + i < rows.size(); i++) {
            float y = top + i * rowH;
            rows.get(app.page * per + i).draw(y);
            ink.rect(M, y + rowH, W, 1.5f, Ink.GREY);
        }
        page.pager();
    }

    // ---------- Screens

    private void blocks() {
        page.header(app.getString(R.string.start_page), z -> back());
        page.link(app.getString(R.string.look), 632 - M, 62, z -> open("look"));
        float h = Math.min(58, (page.H - TOP - 40) / Home.KINDS.length);
        // All of them on one page, so nothing seems to be missing.
        List<Home.Block> all = app.home().blocks;
        for (int i = 0; i < all.size(); i++) {
            Home.Block b = all.get(i);
            String t = b.kind.type;
            float y = TOP + i * h, mid = y + h / 2;
            ink.font(Ink.BOLD, 18.5f).text(ink.fit(app.getString(b.kind.title), 226), M, mid + 7, b.on() ? Ink.BLACK : Ink.TEXT2);
            page.zone(0, y, M + 230, h, z -> open("block:" + t));
            if (b.kind.variants.length > 1) page.link(variant(b.variant()), M + 236, mid + 6, 0, z -> app.change(p -> p.block(t).nextVariant()));
            else ink.font(Ink.REGULAR, 16).text(variant(b.variant()), M + 236, mid + 6, Ink.TEXT2);
            arrows(M + 378, mid, i > 0, i < all.size() - 1, z -> app.change(p -> p.move(p.block(t), -1)), z -> app.change(p -> p.move(p.block(t), 1)));
            page.knob(632 - M - 58, mid, b.on());
            page.zone(632 - M - 70, y, 106, h, z -> app.change(p -> p.block(t).raw.put("on", !b.on())));
            ink.rect(M, y + h, W, 1.5f, Ink.GREY);
        }
    }

    private void arrows(float x, float y, boolean up, boolean down, Page.Action onUp, Page.Action onDown) {
        if (up) { ink.icon("up", x + 26, y, 22, Ink.BLACK); page.zone(x, y - 28, 52, 56, onUp); }
        if (down) { ink.icon("down", x + 78, y, 22, Ink.BLACK); page.zone(x + 52, y - 28, 52, 56, onDown); }
    }

    private String variant(String v) { return app.getString(R.string.width_size, app.getString(v.startsWith("wide") ? R.string.wide : R.string.half), size(v)); }

    private String size(String v) { return app.getString(v.endsWith("large") ? R.string.large : v.endsWith("medium") ? R.string.medium : R.string.small); }

    private void options(Home.Block b) {
        String t = b.kind.type;
        page.header(app.getString(b.kind.title), z -> back());
        float top = TOP;
        if (b.rows() <= 2 && app.data != null) {
            float h = b.rows() * 85 + (b.rows() - 1) * 20;
            app.start.block(b, M, TOP + 4, b.wide() ? W : 268, h);
            page.clear(); // only a preview
            page.back(z -> back());
            top += h + 20;
            ink.rect(M, top, W, 1.5f, Ink.GREY);
        }
        rows.add(y -> toggle(R.string.show_block, b.on(), y, z -> app.change(p -> p.block(t).raw.put("on", !b.on()))));
        String v = b.variant(), size = v.substring(5);
        List<String> widths = new ArrayList<>(), sizes = new ArrayList<>();
        for (String k : b.kind.variants) {
            if (!widths.contains(k.substring(0, 4))) widths.add(k.substring(0, 4));
            if (k.startsWith(v.substring(0, 4))) sizes.add(k);
        }
        if (widths.size() > 1) {
            String[] names = {app.getString(R.string.wide), app.getString(R.string.half)};
            rows.add(y -> choice(app.getString(R.string.width), names, v.startsWith("wide") ? 0 : 1, y, i -> app.change(p -> {
                String w = i == 0 ? "wide" : "half", first = null;
                for (String k : b.kind.variants) if (k.startsWith(w) && (first == null || k.endsWith(size))) first = k;
                p.block(t).variant(first);
            })));
        }
        if (sizes.size() > 1) {
            String[] names = new String[sizes.size()];
            for (int i = 0; i < names.length; i++) names[i] = size(sizes.get(i));
            rows.add(y -> choice(app.getString(R.string.size), names, sizes.indexOf(v), y, i -> app.change(p -> p.block(t).variant(sizes.get(i)))));
        }
        for (Home.Option o : b.kind.options) {
            if (t.equals("books") && o.kind == Home.FOLDER && !b.is("from", "folder")) continue;
            if (o.kind == Home.SET) for (int i = 0; i < o.values.length; i++) {
                String item = o.values[i];
                int name = o.names[i];
                rows.add(y -> toggle(name, b.list(o.key).contains(item), y, z -> app.change(p -> {
                    List<Object> now = new ArrayList<Object>(p.block(t).list(o.key));
                    if (!now.remove(item)) now.add(item);
                    p.block(t).raw.put(o.key, now);
                })));
            }
            else rows.add(y -> option(o, o.get(b.raw), y, "pick:" + t + ":" + o.key, (p, value) -> p.block(t).raw.put(o.key, value)));
        }
        list(top, ROW);
    }

    private interface Put { void to(Home h, Object value); }

    private void option(Home.Option o, Object now, float y, String picker, Put put) {
        switch (o.kind) {
            case Home.SWITCH:
                toggle(o.title, (Boolean) now, y, z -> app.change(p -> put.to(p, !(Boolean) now)));
                break;
            case Home.CHOICE: {
                String[] names = new String[o.names.length];
                for (int i = 0; i < names.length; i++) names[i] = app.getString(o.names[i]);
                choice(app.getString(o.title), names, Arrays.asList(o.values).indexOf(now), y, i -> app.change(p -> put.to(p, o.values[i])));
                break;
            }
            case Home.NUMBER: {
                int n = ((Long) now).intValue();
                title(app.getString(o.title), y, W - 240);
                String s = n == 0 ? app.getString(R.string.no_goal) : app.getString(o.unit, n);
                ink.font(Ink.BOLD, 18).text(ink.fit(s, 120), 632 - M - 108, y + 40, Ink.BLACK, .5f);
                ink.icon("minus", 632 - M - 200, y + 33, 26, Ink.BLACK);
                ink.icon("plus", 632 - M - 14, y + 33, 26, Ink.BLACK);
                page.zone(632 - M - 240, y, 80, ROW, z -> app.change(p -> put.to(p, (long) Math.max(0, n - o.step))));
                page.zone(632 - M - 50, y, 86, ROW, z -> app.change(p -> put.to(p, (long) Math.min(o.max, n + o.step))));
                break;
            }
            case Home.FILE:
                title(app.getString(o.title), y, W);
                ink.font(Ink.REGULAR, 17).text(ink.fit("ribbon/" + now, 300), 632 - M, y + 40, Ink.TEXT2, 1);
                break;
            default: {
                title(app.getString(o.title), y, 220);
                String s;
                if (o.kind == Home.FOLDER) s = ((String) now).isEmpty() ? app.getString(R.string.automatic) : (String) now;
                else if (((List<?>) now).isEmpty()) s = app.getString(R.string.automatic);
                else {
                    List<String> names = new ArrayList<>();
                    for (Object a : (List<?>) now) names.add(o.kind == Home.ACTIONS ? app.start.label((String) a) : ((String) a).replaceFirst(".*/", ""));
                    s = Home.join(names.toArray(new String[0]));
                }
                ink.font(Ink.REGULAR, 18);
                page.link(ink.fit(s, 320), 632 - M, y + 40, z -> open(picker));
                page.zone(0, y, 632, ROW, z -> open(picker));
            }
        }
    }

    private void look() {
        page.header(app.getString(R.string.look), z -> back());
        rows.add(y -> next(R.string.ready_pages, app.getString(R.string.choose), y, z -> open("ready")));
        for (Home.Option o : Home.LOOK) rows.add(y -> option(o, o.get(app.home().look), y, null, (p, value) -> p.look.put(o.key, value)));
        rows.add(y -> next(R.string.opt_bar, app.getString(R.string.choose), y, z -> open("bar")));
        rows.add(y -> {
            boolean can = app.store.canUndo();
            next(R.string.undo_last, can ? app.getString(R.string.undo) : null, y, z -> { if (can) { app.store.undo(); app.changed(); } });
        });
        list(TOP, ROW);
    }

    private void ready() {
        page.header(app.getString(R.string.ready_pages), z -> back());
        for (int i = 0; i < Home.READY.length; i++) {
            String[] r = Home.READY[i];
            int name = Home.READY_NAMES[i];
            List<String> names = new ArrayList<>();
            for (String s : r) names.add(app.getString(Home.kind(s.substring(0, s.indexOf(' '))).title));
            rows.add(y -> two(app.getString(name), Home.join(names.toArray(new String[0])), y, z -> { app.change(p -> p.ready(r)); app.go(MainActivity.HOME); }));
        }
        Home own = app.store.own();
        if (own != null) rows.add(y -> two(app.getString(R.string.my_page), app.getString(R.string.my_page_info), y, z -> { app.store.save(own); app.changed(); app.go(MainActivity.HOME); }));
        rows.add(y -> two(app.getString(R.string.save_page), app.getString(own == null ? R.string.save_page_info : R.string.save_page_again), y, z -> { if (!app.store.keepOwn()) app.say(R.string.cannot_save); page.invalidate(); }));
        list(TOP, 78);
    }

    private interface Items { void to(Home h, List<String> items); }

    /** What is chosen comes first, in its order. */
    private void actions(String title, List<String> chosen, int most, Items put) {
        page.header(title, z -> back());
        List<String> all = new ArrayList<>(chosen);
        for (String a : Home.ACTION_NAMES) if (!all.contains(a) && app.start.icon(a) != null) all.add(a);
        for (Apps.Entry e : app.apps.visible(false)) {
            String a = Apps.action(e);
            if (!e.stockHome && e != app.apps.koreader() && !all.contains(a)) all.add(a);
        }
        for (String a : all) {
            int i = chosen.indexOf(a);
            boolean missing = app.start.icon(a) == null;
            rows.add(y -> {
                title(app.start.label(a) + (missing ? " (" + app.getString(R.string.not_here) + ")" : ""), y, 330);
                if (i >= 0) arrows(M + 378, y + ROW / 2, i > 0, i < chosen.size() - 1, z -> app.change(p -> put.to(p, swapped(chosen, i, i - 1))), z -> app.change(p -> put.to(p, swapped(chosen, i, i + 1))));
                page.knob(632 - M - 58, y + ROW / 2, i >= 0);
                page.zone(632 - M - 70, y, 106, ROW, z -> {
                    List<String> now = new ArrayList<>(chosen);
                    if (!now.remove(a)) now.add(a);
                    if (i < 0 && now.size() > most) app.say(app.getString(R.string.most_items, most));
                    else app.change(p -> put.to(p, now));
                });
            });
        }
        list(TOP, ROW);
    }

    private static List<String> swapped(List<String> in, int a, int b) {
        List<String> out = new ArrayList<>(in);
        java.util.Collections.swap(out, a, b);
        return out;
    }

    /** Every folder with books in it, as paths from the main storage. */
    private List<String> places() {
        List<String> out = new ArrayList<>();
        if (app.data != null) collect(Folder.of(Library.folder(""), app.data.books), out);
        return out;
    }

    private void collect(Folder f, List<String> out) {
        for (Folder k : f.folders()) {
            out.add(k.path.substring(Library.folder("").length() + 1));
            collect(k, out);
        }
    }

    private void folder(Home.Block b, Home.Option o) {
        page.header(app.getString(o.title), z -> back());
        List<String> all = places();
        String now = b.text(o.key);
        all.add(0, "");
        if (!all.contains(now)) all.add(1, now);
        for (String p : all) rows.add(y -> {
            title(p.isEmpty() ? app.getString(R.string.automatic) : p, y, W - 80);
            boolean on = p.equals(now);
            ink.box(632 - M - 28, y + ROW / 2 - 14, 28, 28, 14, Ink.WHITE, Ink.BLACK, 2.5f);
            if (on) ink.box(632 - M - 21, y + ROW / 2 - 7, 14, 14, 7, Ink.BLACK, 0, 0);
            page.zone(0, y, 632, ROW, z -> app.change(h -> h.block(b.kind.type).raw.put(o.key, p)));
        });
        list(TOP, ROW);
    }

    private void folders(Home.Block b, Home.Option o) {
        page.header(app.getString(o.title), z -> back());
        List<String> chosen = b.list(o.key), all = new ArrayList<>(chosen);
        for (String p : places()) if (!all.contains(p)) all.add(p);
        for (String p : all) {
            boolean on = chosen.contains(p);
            rows.add(y -> toggle(p, on, y, z -> app.change(h -> {
                List<Object> now = new ArrayList<Object>(chosen);
                if (!now.remove(p)) now.add(p);
                h.block(b.kind.type).raw.put(o.key, now);
            })));
        }
        list(TOP, ROW);
    }

    // ---------- Rows

    private void title(String s, float y, float w) { ink.font(Ink.BOLD, 19).text(ink.fit(s, w), M, y + 40, Ink.BLACK); }

    private void toggle(int title, boolean on, float y, Page.Action a) { toggle(app.getString(title), on, y, a); }

    private void toggle(String title, boolean on, float y, Page.Action a) {
        title(title, y, W - 80);
        page.knob(632 - M - 58, y + ROW / 2, on);
        page.zone(0, y, 632, ROW, a);
    }

    private void next(int title, String value, float y, Page.Action a) {
        title(app.getString(title), y, W - 160);
        if (value != null) page.link(value, 632 - M, y + 40, a);
        page.zone(0, y, 632, ROW, a);
    }

    private void two(String title, String info, float y, Page.Action a) {
        ink.font(Ink.BOLD, 20).text(ink.fit(title, W), M, y + 34, Ink.BLACK);
        ink.font(Ink.REGULAR, 16).text(ink.fit(info, W), M, y + 59, Ink.TEXT2);
        page.zone(0, y, 632, 78, a);
    }

    private interface Pick { void of(int i); }

    private void choice(String title, String[] names, int now, float y, Pick pick) {
        float size = 16, right = 632 - M, total;
        while (true) { // German names can be long
            ink.font(Ink.BOLD, size);
            total = 0;
            for (String n : names) total += ink.width(n) + 28;
            if (total < W - 130 || size <= 12) break;
            size -= 1;
        }
        title(title, y, W - total - 10);
        float x = right - total;
        for (int i = 0; i < names.length; i++) {
            int k = i;
            ink.font(Ink.BOLD, size);
            float w = ink.width(names[i]) + 28;
            if (i == now) ink.box(x, y + ROW / 2 - 19, w, 38, 19, Ink.BLACK, 0, 0);
            ink.text(names[i], x + 14, y + ROW / 2 + size * .35f, i == now ? Ink.WHITE : Ink.BLACK);
            page.zone(x, y, w, ROW, z -> pick.of(k));
            x += w;
        }
    }
}
