package app.ribbon.home;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A strict JSON reader that can say on which line something is wrong, which Android's own can't. Objects
 * become maps that keep their order, so a file that is read and written again looks the same.
 */
final class Json {
    /** What is wrong and where, as a text resource, so the reader sees it in their language. */
    static final class Wrong extends Exception {
        final int line, text;
        final Object[] args;

        Wrong(int line, int text, Object... args) {
            super("line " + line);
            this.line = line;
            this.text = text;
            this.args = args;
        }
    }

    private static final int DEEPEST = 30;
    private final String s;
    private int i;
    /** The line on which each object and list starts, and each entry of an object. */
    private final Map<Object, Integer> starts = new IdentityHashMap<>();
    private final Map<Object, Map<String, Integer>> entries = new IdentityHashMap<>();

    Json(String s) { this.s = s.startsWith("\ufeff") ? s.substring(1) : s; }

    Object read() throws Wrong {
        Object v = value(0);
        space();
        if (i < s.length()) throw wrong(R.string.json_extra);
        return v;
    }

    int line(Object container) {
        Integer n = starts.get(container);
        return n == null ? 1 : n;
    }

    int line(Object map, String key) {
        Map<String, Integer> m = entries.get(map);
        Integer n = m == null ? null : m.get(key);
        return n == null ? line(map) : n;
    }

    private Object value(int depth) throws Wrong {
        if (depth > DEEPEST) throw wrong(R.string.json_bad);
        space();
        if (i >= s.length()) throw wrong(R.string.json_end);
        char c = s.charAt(i);
        if (c == '{') return object(depth);
        if (c == '[') return list(depth);
        if (c == '"') return string();
        int from = i;
        while (i < s.length() && ",:}]\" \t\r\n".indexOf(s.charAt(i)) < 0) i++;
        String w = s.substring(from, i);
        if (w.equals("true")) return Boolean.TRUE;
        if (w.equals("false")) return Boolean.FALSE;
        if (w.equals("null")) return null;
        if (w.matches("-?(0|[1-9]\\d{0,17})")) return Long.valueOf(w);
        if (w.matches("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")) return Double.valueOf(w);
        i = from;
        throw w.isEmpty() ? wrong(R.string.json_missing_value) : wrong(R.string.json_word, w.length() > 20 ? w.substring(0, 20) + "…" : w);
    }

    private Map<String, Object> object(int depth) throws Wrong {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Integer> lines = new LinkedHashMap<>();
        starts.put(out, line());
        entries.put(out, lines);
        i++;
        space();
        if (next('}')) return out;
        while (true) {
            space();
            if (i < s.length() && s.charAt(i) == '}') throw wrong(R.string.json_comma_extra);
            if (i >= s.length()) throw wrong(R.string.json_end);
            if (s.charAt(i) != '"') throw wrong(R.string.json_quote);
            int line = line();
            String key = string();
            space();
            if (!next(':')) throw wrong(R.string.json_colon, key);
            Object v = value(depth + 1);
            if (out.containsKey(key)) throw new Wrong(line, R.string.json_twice, key);
            out.put(key, v);
            lines.put(key, line);
            if (more('}')) return out;
        }
    }

    private List<Object> list(int depth) throws Wrong {
        List<Object> out = new ArrayList<>();
        starts.put(out, line());
        i++;
        space();
        if (next(']')) return out;
        while (true) {
            space();
            if (i < s.length() && s.charAt(i) == ']') throw wrong(R.string.json_comma_extra);
            out.add(value(depth + 1));
            if (more(']')) return out;
        }
    }

    /** After an entry: true at the end of the container. A missing comma belongs to the line before it. */
    private boolean more(char end) throws Wrong {
        int line = line();
        space();
        if (next(end)) return true;
        if (next(',')) return false;
        if (i >= s.length()) throw wrong(R.string.json_end);
        throw new Wrong(line, R.string.json_comma);
    }

    private String string() throws Wrong {
        int line = line();
        StringBuilder b = new StringBuilder();
        for (i++; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') { i++; return b.toString(); }
            if (c == '\n') break;
            if (c != '\\') { b.append(c); continue; }
            if (++i >= s.length()) break;
            c = s.charAt(i);
            int k = "\"\\/bfnrt".indexOf(c);
            if (k >= 0) b.append("\"\\/\b\f\n\r\t".charAt(k));
            else if (c == 'u' && i + 4 < s.length() && s.substring(i + 1, i + 5).matches("[0-9a-fA-F]{4}")) {
                b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                i += 4;
            } else throw wrong(R.string.json_escape);
        }
        throw new Wrong(line, R.string.json_open_text);
    }

    private boolean next(char c) {
        if (i >= s.length() || s.charAt(i) != c) return false;
        i++;
        return true;
    }

    private void space() { while (i < s.length() && " \t\r\n".indexOf(s.charAt(i)) >= 0) i++; }

    private int line() {
        int n = 1;
        for (int k = 0; k < i && k < s.length(); k++) if (s.charAt(k) == '\n') n++;
        return n;
    }

    private Wrong wrong(int text, Object... args) { return new Wrong(line(), text, args); }

    // ---------- Writing

    /** On one line. */
    static String write(Object v) {
        StringBuilder b = new StringBuilder();
        if (v instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) b.append(b.length() == 0 ? "{ " : ", ").append(quote((String) e.getKey())).append(": ").append(write(e.getValue()));
            return b.length() == 0 ? "{}" : b.append(" }").toString();
        }
        if (v instanceof List) {
            for (Object o : (List<?>) v) b.append(b.length() == 0 ? "[" : ", ").append(write(o));
            return b.length() == 0 ? "[]" : b.append(']').toString();
        }
        return v instanceof String ? quote((String) v) : String.valueOf(v);
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            int k = "\"\\\n\r\t".indexOf(c);
            if (k >= 0) b.append('\\').append("\"\\nrt".charAt(k));
            else if (c < ' ') b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
}
