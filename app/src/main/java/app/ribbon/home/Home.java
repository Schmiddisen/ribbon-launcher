package app.ribbon.home;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the start page shows, as written in ribbon/home.json (docs/START-PAGE.md). The tables below say
 * which blocks and options exist. Reading the file, the settings screens and the guide that Ribbon
 * writes next to the file all follow them. Entries Ribbon doesn't know are kept.
 */
final class Home {
    static final int SWITCH = 0, CHOICE = 1, SET = 2, NUMBER = 3, FOLDER = 4, FOLDERS = 5, ACTIONS = 6, FILE = 7;

    static final class Option {
        final String key;
        final int kind, title;
        final Object fallback;
        String[] values = {};
        int[] names = {};
        int step, max, unit;

        Option(String key, int kind, int title, Object fallback) { this.key = key; this.kind = kind; this.title = title; this.fallback = fallback; }

        Option values(String... v) { values = v; return this; }

        Option names(int... n) { names = n; return this; }

        /** From 0 to max. The unit is a text with a place for the number. */
        Option range(int step, int max, int unit) { this.step = step; this.max = max; this.unit = unit; return this; }

        Object get(Map<String, Object> from) {
            Object v = from.get(key);
            return v == null ? fallback : v;
        }

        /** The value if it is allowed here. */
        private void check(Map<String, Object> in, Json at) throws Json.Wrong {
            Object v = in.get(key);
            if (v == null) return;
            int line = at.line(in, key);
            switch (kind) {
                case SWITCH:
                    if (!(v instanceof Boolean)) throw new Json.Wrong(line, R.string.want_switch, key);
                    return;
                case NUMBER:
                    if (!(v instanceof Long) || (Long) v < 0 || (Long) v > max) throw new Json.Wrong(line, R.string.want_number, key, max);
                    return;
                case CHOICE:
                    if (!Arrays.asList(values).contains(v)) throw new Json.Wrong(line, R.string.want_choice, key, join(values));
                    return;
                case FILE:
                    if (!(v instanceof String) || ((String) v).contains("/") || ((String) v).startsWith(".")) throw new Json.Wrong(line, R.string.want_file, key);
                    return;
                case FOLDER:
                    if (!(v instanceof String)) throw new Json.Wrong(line, R.string.want_text, key);
                    return;
                default:
                    if (!(v instanceof List)) throw new Json.Wrong(line, R.string.want_list, key);
                    for (Object o : (List<?>) v) {
                        if (!(o instanceof String)) throw new Json.Wrong(line, R.string.want_list, key);
                        if (kind == SET && !Arrays.asList(values).contains(o)) throw new Json.Wrong(line, R.string.want_items, o, key, join(values));
                        if (kind == ACTIONS && !isAction((String) o)) throw new Json.Wrong(line, R.string.want_items, o, key, join(ACTION_NAMES) + ", app:…, folder:…");
                    }
            }
        }
    }

    static final class Kind {
        final String type;
        final int title;
        /** "width size", the usual one first. */
        final String[] variants;
        final Option[] options;

        Kind(String type, int title, String[] variants, Option... options) { this.type = type; this.title = title; this.variants = variants; this.options = options; }
    }

    /** What buttons and the bottom bar can do. Also "app:" with a package name and "folder:" with a path. */
    static final String[] ACTION_NAMES = {"library", "tolino", "koreader", "apps", "light", "search", "surprise", "wifi", "night", "articles", "settings"};

    static boolean isAction(String a) { return Arrays.asList(ACTION_NAMES).contains(a) || a.startsWith("app:") && a.length() > 4 || a.startsWith("folder:") && a.length() > 7; }

    private static Option changes() { return new Option("change", CHOICE, R.string.opt_change, "daily").values("daily", "visit").names(R.string.val_daily, R.string.val_visit); }

    static final Kind[] KINDS = {
            new Kind("reading", R.string.block_reading, new String[]{"wide medium", "wide large", "wide small", "half medium"},
                    new Option("show", SET, R.string.opt_show, Arrays.<Object>asList("author", "percent", "time_left", "finish_date", "today"))
                            .values("author", "percent", "time_left", "finish_date", "today")
                            .names(R.string.val_author, R.string.val_percent, R.string.val_time_left, R.string.val_finish_date, R.string.val_today)),
            new Kind("articles", R.string.block_articles, new String[]{"half medium", "wide medium", "wide large"},
                    new Option("folder", FOLDER, R.string.opt_folder, ""),
                    new Option("first", CHOICE, R.string.opt_first, "newest").values("newest", "shortest", "oldest").names(R.string.val_newest, R.string.val_shortest, R.string.val_oldest),
                    new Option("reading_time", SWITCH, R.string.opt_reading_time, true),
                    new Option("hide_finished", SWITCH, R.string.opt_hide_finished, true)),
            new Kind("books", R.string.block_books, new String[]{"half medium", "wide medium"},
                    new Option("from", CHOICE, R.string.opt_from, "recent").values("recent", "new", "folder").names(R.string.val_recent, R.string.val_new, R.string.val_folder),
                    new Option("folder", FOLDER, R.string.opt_folder, ""),
                    new Option("style", CHOICE, R.string.opt_style, "covers").values("covers", "spines").names(R.string.val_covers, R.string.val_spines)),
            new Kind("today", R.string.block_today, new String[]{"half medium", "wide small", "half small"},
                    new Option("goal_minutes", NUMBER, R.string.opt_goal_minutes, 30L).range(5, 600, R.string.min),
                    new Option("streak", SWITCH, R.string.opt_streak, true)),
            new Kind("rhythm", R.string.block_rhythm, new String[]{"half medium", "wide medium"},
                    new Option("streak", SWITCH, R.string.opt_best_streak, true)),
            new Kind("highlight", R.string.block_highlight, new String[]{"wide medium", "half medium"},
                    changes(),
                    new Option("book", CHOICE, R.string.opt_book, "all").values("all", "current").names(R.string.val_all_books, R.string.val_current_book)),
            new Kind("word", R.string.block_word, new String[]{"half medium"}, changes()),
            new Kind("pick", R.string.block_pick, new String[]{"half medium"}, changes(),
                    new Option("folder", FOLDER, R.string.opt_folder, "")),
            new Kind("year", R.string.block_year, new String[]{"wide medium", "half medium"},
                    new Option("goal_books", NUMBER, R.string.opt_goal_books, 0L).range(1, 500, R.string.unit_books)),
            new Kind("folders", R.string.block_folders, new String[]{"wide medium"},
                    new Option("folders", FOLDERS, R.string.opt_folders, Collections.emptyList())),
            new Kind("buttons", R.string.block_buttons, new String[]{"wide small", "half medium"},
                    new Option("items", ACTIONS, R.string.opt_items, Arrays.<Object>asList("surprise", "search", "articles", "wifi", "night"))),
            new Kind("note", R.string.block_note, new String[]{"wide small", "half medium"},
                    new Option("file", FILE, R.string.opt_file, "note.txt")),
    };

    static final Option[] LOOK = {
            new Option("text", CHOICE, R.string.opt_text, "normal").values("normal", "large").names(R.string.val_normal, R.string.val_large),
            new Option("clock", CHOICE, R.string.opt_clock, "digits").values("digits", "words", "off").names(R.string.val_digits, R.string.val_words, R.string.off),
            new Option("date", SWITCH, R.string.opt_date, true),
            new Option("battery", SWITCH, R.string.opt_battery, true),
            new Option("titles", SWITCH, R.string.opt_titles, true),
            new Option("bar_names", SWITCH, R.string.opt_bar_names, true),
    };

    /** Ready pages. The first is what a new reader starts with. */
    static final int[] READY_NAMES = {R.string.ready_overview, R.string.ready_calm, R.string.ready_morning, R.string.ready_log, R.string.ready_rediscover};
    static final String[][] READY = {
            {"reading wide medium", "articles half medium", "books half medium", "today half medium", "rhythm half medium"},
            {"reading wide large", "books wide medium"},
            {"note wide small", "articles wide large", "reading wide small"},
            {"reading wide medium", "rhythm wide medium", "today half medium", "year half medium"},
            {"highlight wide medium", "word half medium", "pick half medium", "reading wide medium"},
    };

    static final class Block {
        final Kind kind;
        final Map<String, Object> raw;

        private Block(Kind kind, Map<String, Object> raw) { this.kind = kind; this.raw = raw; }

        boolean on() { return !Boolean.FALSE.equals(raw.get("on")); }

        boolean wide() { return variant().startsWith("wide"); }

        String size() { return variant().substring(5); }

        /** Rows of the grid. */
        int rows() { return size().equals("large") ? 4 : size().equals("medium") ? 2 : 1; }

        /** The first variant that agrees with what the file says. */
        String variant() {
            for (String v : kind.variants) if (fits(v, 0, "width") && fits(v, 1, "size")) return v;
            return null;
        }

        private boolean fits(String variant, int part, String key) { return !raw.containsKey(key) || variant.split(" ")[part].equals(raw.get(key)); }

        void variant(String v) {
            raw.put("width", v.split(" ")[0]);
            raw.put("size", v.split(" ")[1]);
        }

        void nextVariant() { variant(kind.variants[(Arrays.asList(kind.variants).indexOf(variant()) + 1) % kind.variants.length]); }

        Object get(String key) {
            for (Option o : kind.options) if (o.key.equals(key)) return o.get(raw);
            throw new IllegalArgumentException(key);
        }

        boolean is(String key) { return (Boolean) get(key); }

        boolean is(String key, String value) { return value.equals(get(key)); }

        String text(String key) { return (String) get(key); }

        int number(String key) { return ((Long) get(key)).intValue(); }

        List<String> list(String key) { return strings(get(key)); }
    }

    /** Where a block stands: column 0 or 1, and the first of its rows. */
    static final class Spot {
        final Block block;
        final int column, row;
        Spot(Block block, int column, int row) { this.block = block; this.column = column; this.row = row; }
    }

    static final int ROWS = 6;

    final Map<String, Object> raw, look;
    /** Every kind of block once, also those the file leaves out. */
    final List<Block> blocks = new ArrayList<>();
    /** Entries that don't mean anything to Ribbon: the line, and what is there. */
    final Map<String, Integer> unknown = new LinkedHashMap<>();

    @SuppressWarnings("unchecked")
    private Home(Object top, Json at) throws Json.Wrong {
        if (!(top instanceof Map)) throw new Json.Wrong(1, R.string.want_object);
        raw = (Map<String, Object>) top;
        note(raw, at, "", "version", "look", "bar", "blocks");
        Object l = raw.get("look");
        if (l == null) raw.put("look", l = new LinkedHashMap<String, Object>());
        if (!(l instanceof Map)) throw new Json.Wrong(at.line(raw, "look"), R.string.want_settings, "look");
        look = (Map<String, Object>) l;
        Set<String> keys = new HashSet<>();
        for (Option o : LOOK) { o.check(look, at); keys.add(o.key); }
        note(look, at, "look: ", keys.toArray(new String[0]));
        BAR.check(raw, at);

        Object list = raw.get("blocks");
        if (!(list instanceof List)) throw new Json.Wrong(at.line(raw, "blocks"), R.string.want_blocks);
        Set<String> seen = new HashSet<>();
        for (Object o : (List<Object>) list) {
            if (!(o instanceof Map)) throw new Json.Wrong(at.line(raw, "blocks"), R.string.want_blocks);
            Map<String, Object> m = (Map<String, Object>) o;
            Kind k = kind(m.get("type"));
            if (k == null) throw new Json.Wrong(at.line(m, "type"), R.string.no_such_block, m.get("type"), types());
            if (!seen.add(k.type)) throw new Json.Wrong(at.line(m, "type"), R.string.block_twice, k.type);
            if (m.get("on") != null && !(m.get("on") instanceof Boolean)) throw new Json.Wrong(at.line(m, "on"), R.string.want_switch, "on");
            Block b = new Block(k, m);
            if (b.variant() == null) throw new Json.Wrong(at.line(m, m.containsKey("size") ? "size" : "width"), R.string.no_such_size, k.type, join(k.variants));
            keys = new HashSet<>(Arrays.asList("type", "on", "width", "size"));
            for (Option p : k.options) { p.check(m, at); keys.add(p.key); }
            note(m, at, k.type + ": ", keys.toArray(new String[0]));
            blocks.add(b);
        }
        for (Kind k : KINDS) if (!seen.contains(k.type)) blocks.add(fresh(k, false));
    }

    private void note(Map<String, Object> m, Json at, String where, String... known) {
        for (String k : m.keySet()) if (!Arrays.asList(known).contains(k)) unknown.put(where + k, at.line(m, k));
    }

    private static final Option BAR = new Option("bar", ACTIONS, R.string.opt_bar, Arrays.<Object>asList("library", "tolino", "koreader", "apps", "light"));

    static Home parse(String text) throws Json.Wrong {
        Json j = new Json(text);
        return new Home(j.read(), j);
    }

    /** The start page of a new reader. */
    static Home fresh(List<String> bar) {
        try {
            Home h = parse("{\"version\":1,\"blocks\":[]}");
            for (Option o : LOOK) h.look.put(o.key, o.fallback);
            h.bar(bar != null ? bar : strings(BAR.fallback));
            h.ready(READY[0]);
            return h;
        } catch (Json.Wrong e) {
            throw new IllegalStateException(e);
        }
    }

    private static Block fresh(Kind k, boolean on) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", k.type);
        m.put("on", on);
        Block b = new Block(k, m);
        b.variant(k.variants[0]);
        for (Option o : k.options) m.put(o.key, o.fallback);
        return b;
    }

    static Kind kind(Object type) {
        for (Kind k : KINDS) if (k.type.equals(type)) return k;
        return null;
    }

    private static String types() {
        String[] t = new String[KINDS.length];
        for (int i = 0; i < t.length; i++) t[i] = KINDS[i].type;
        return join(t);
    }

    Block block(String type) {
        for (Block b : blocks) if (b.kind.type.equals(type)) return b;
        throw new IllegalArgumentException(type);
    }

    boolean shows(String type) { return block(type).on(); }

    Object look(String key) {
        for (Option o : LOOK) if (o.key.equals(key)) return o.get(look);
        throw new IllegalArgumentException(key);
    }

    List<String> bar() { return strings(BAR.get(raw)); }

    void bar(List<String> items) { raw.put("bar", new ArrayList<Object>(items)); }

    private static List<String> strings(Object list) {
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) list) out.add((String) o);
        return out;
    }

    void move(Block b, int by) {
        int i = blocks.indexOf(b), to = i + by;
        if (to >= 0 && to < blocks.size()) Collections.swap(blocks, i, to);
    }

    /** Past blocks that are off, so that every step on the page can be seen. */
    void moveOnPage(Block b, int by) {
        int i = blocks.indexOf(b), to = i + by;
        while (to >= 0 && to < blocks.size() && !blocks.get(to).on()) to += by;
        if (to < 0 || to >= blocks.size()) return;
        blocks.remove(i);
        blocks.add(to, b);
    }

    /** Switches to these blocks. Options such as your goal stay as they are. */
    void ready(String[] page) {
        List<Block> old = new ArrayList<>(blocks);
        blocks.clear();
        for (String s : page) {
            for (Block b : old) if (s.startsWith(b.kind.type + " ")) {
                b.raw.put("on", true);
                b.variant(s.substring(b.kind.type.length() + 1));
                blocks.add(b);
            }
        }
        old.removeAll(blocks);
        for (Block b : old) b.raw.put("on", false);
        blocks.addAll(old);
    }

    /** The pages, filled from the top in the order of the file. Later small blocks may fill earlier gaps. */
    List<List<Spot>> pages() {
        List<List<Spot>> out = new ArrayList<>();
        List<boolean[][]> taken = new ArrayList<>();
        for (Block b : blocks) {
            if (!b.on()) continue;
            Spot s = null;
            for (int p = 0; s == null; p++) {
                if (p == out.size()) {
                    out.add(new ArrayList<Spot>());
                    taken.add(new boolean[ROWS][2]);
                }
                s = place(b, taken.get(p));
                if (s != null) out.get(p).add(s);
            }
        }
        return out;
    }

    private static Spot place(Block b, boolean[][] taken) {
        int rows = b.rows();
        for (int r = 0; r + rows <= ROWS; r++) {
            for (int c = 0; c < (b.wide() ? 1 : 2); c++) {
                boolean free = true;
                for (int i = r; i < r + rows; i++) free &= !taken[i][c] && !(b.wide() && taken[i][1]);
                if (!free) continue;
                for (int i = r; i < r + rows; i++) {
                    taken[i][c] = true;
                    if (b.wide()) taken[i][1] = true;
                }
                return new Spot(b, c, r);
            }
        }
        return null;
    }

    Home copy() {
        try {
            return parse(toString());
        } catch (Json.Wrong e) {
            throw new IllegalStateException(e);
        }
    }

    /** The file: one line for each block, so it is easy to read and to compare. */
    @Override public String toString() {
        List<Object> list = new ArrayList<>();
        for (Block b : blocks) list.add(b.raw);
        Map<String, Object> all = new LinkedHashMap<>(raw);
        all.remove("blocks");
        all.put("blocks", list);
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<String, Object> e : all.entrySet()) {
            b.append(b.length() > 1 ? "," : "").append("\n  ").append(Json.quote(e.getKey())).append(": ");
            if (e.getValue() != list) { b.append(Json.write(e.getValue())); continue; }
            b.append('[');
            for (int i = 0; i < list.size(); i++) b.append(i > 0 ? "," : "").append("\n    ").append(Json.write(list.get(i)));
            b.append("\n  ]");
        }
        return b.append("\n}\n").toString();
    }

    static String join(String... s) {
        StringBuilder b = new StringBuilder();
        for (String x : s) b.append(b.length() > 0 ? ", " : "").append(x);
        return b.toString();
    }
}
