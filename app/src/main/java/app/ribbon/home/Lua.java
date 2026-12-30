package app.ribbon.home;

import java.util.LinkedHashMap;
import java.util.Map;

/** Reads and edits the plain data tables KOReader saves ("return { ... }"). It never runs any Lua. */
final class Lua {
    private final String s;
    private int i;
    /** Where the outermost table starts, and where the value of {@link #wanted} lies in it. */
    private int inside = -1, from = -1, to;
    private String wanted;

    private Lua(String s) { this.s = s; }

    /** Tables become maps; positional entries get Long keys starting at 1. */
    @SuppressWarnings("unchecked")
    static Map<Object, Object> table(String source) {
        Lua p = new Lua(source);
        p.space();
        if (p.s.startsWith("return", p.i)) p.i += 6;
        Object v = p.value(0);
        if (!(v instanceof Map)) throw new IllegalArgumentException("not a table");
        return (Map<Object, Object>) v;
    }

    /** Replaces one entry of the outermost table, or adds it. Everything else stays exactly as it was. */
    static String put(String source, String key, Map<?, ?> value) {
        Lua p = new Lua(source);
        p.wanted = key;
        p.space();
        if (p.s.startsWith("return", p.i)) p.i += 6;
        p.value(0);
        String v = write(value, "    ");
        if (p.from >= 0) return source.substring(0, p.from) + v + source.substring(p.to);
        return source.substring(0, p.inside) + "\n    [" + quote(key) + "] = " + v + "," + source.substring(p.inside);
    }

    /** A new file with these entries. */
    static String fresh(Map<?, ?> entries) { return "return " + write(entries, "") + "\n"; }

    private static String write(Object v, String indent) {
        if (v instanceof String) return quote((String) v);
        if (!(v instanceof Map)) return String.valueOf(v);
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
            b.append('\n').append(indent).append("    [").append(write(e.getKey(), "")).append("] = ").append(write(e.getValue(), indent + "    ")).append(',');
        }
        return b.append(b.length() > 1 ? "\n" + indent : "").append('}').toString();
    }

    private static String quote(String s) {
        return '"' + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\0", "\\000") + '"';
    }

    private Object value(int depth) {
        if (depth > 60) throw fail();
        space();
        char c = peek();
        if (c == '{') return map(depth);
        if (c == '"' || c == '\'') return string();
        if (c == '[' && i + 1 < s.length() && (s.charAt(i + 1) == '[' || s.charAt(i + 1) == '=')) return longString();
        int from = i;
        while (i < s.length() && ",;}] \t\r\n=".indexOf(s.charAt(i)) < 0) i++;
        String w = s.substring(from, i);
        switch (w) {
            case "true": return Boolean.TRUE;
            case "false": return Boolean.FALSE;
            case "nil": return null;
            case "": throw fail();
            default:
        }
        if (w.startsWith("math.") || w.contains("inf") || w.contains("nan")) return null;
        try {
            if (w.matches("-?\\d{1,18}")) return Long.valueOf(w);
            if (w.matches("-?0[xX][0-9a-fA-F]{1,15}")) return Long.decode(w);
            return Double.valueOf(w);
        } catch (NumberFormatException e) {
            throw fail();
        }
    }

    private Map<Object, Object> map(int depth) {
        Map<Object, Object> out = new LinkedHashMap<>();
        i++;
        if (depth == 0) inside = i;
        long index = 1;
        while (true) {
            space();
            char c = peek();
            if (c == '}') { i++; return out; }
            Object key = null;
            if (c == '[' && s.charAt(i + 1) != '[' && s.charAt(i + 1) != '=') {
                i++;
                key = value(depth + 1);
                expect(']');
                expect('=');
            } else if (Character.isLetter(c) || c == '_') {
                int from = i;
                while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
                String word = s.substring(from, i);
                space();
                if (peek() == '=') { i++; key = word; } else i = from;
            }
            space();
            int start = i;
            Object v = value(depth + 1);
            if (depth == 0 && wanted != null && wanted.equals(key)) { from = start; to = i; }
            if (key == null) key = index++;
            if (v != null) out.put(key, v);
            space();
            c = peek();
            if (c == ',' || c == ';') i++;
            else if (c != '}') throw fail();
        }
    }

    private String string() {
        char quote = s.charAt(i++);
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = peek();
            i++;
            if (c == quote) return b.toString();
            if (c != '\\') { b.append(c); continue; }
            c = peek();
            i++;
            switch (c) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                default:
                    if (c >= '0' && c <= '9') {
                        int n = c - '0';
                        for (int k = 0; k < 2 && peek() >= '0' && peek() <= '9'; k++) n = n * 10 + s.charAt(i++) - '0';
                        b.append((char) n);
                    } else b.append(c);
            }
        }
    }

    private String longString() {
        int eq = 0;
        i++;
        while (peek() == '=') { eq++; i++; }
        expect('[');
        StringBuilder end = new StringBuilder("]");
        for (int k = 0; k < eq; k++) end.append('=');
        end.append(']');
        int to = s.indexOf(end.toString(), i);
        if (to < 0) throw fail();
        String out = s.substring(i, to);
        i = to + end.length();
        return out;
    }

    private void space() {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c <= ' ') i++;
            else if (c == '-' && s.startsWith("--", i)) {
                int n = s.indexOf('\n', i);
                i = n < 0 ? s.length() : n;
            } else return;
        }
    }

    private void expect(char c) {
        space();
        if (peek() != c) throw fail();
        i++;
    }

    private char peek() {
        if (i >= s.length()) throw fail();
        return s.charAt(i);
    }

    private IllegalArgumentException fail() { return new IllegalArgumentException("bad Lua data at " + i); }

    static String str(Map<?, ?> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v instanceof String && !((String) v).trim().isEmpty() ? ((String) v).trim() : null;
    }

    static double num(Map<?, ?> m, String k, double fallback) {
        Object v = m == null ? null : m.get(k);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    static Map<?, ?> sub(Map<?, ?> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v instanceof Map ? (Map<?, ?>) v : null;
    }
}
