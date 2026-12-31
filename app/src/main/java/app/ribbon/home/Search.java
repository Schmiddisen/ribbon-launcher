package app.ribbon.home;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds books by title or author, with its own keyboard, because a home screen can't count on one being installed. */
final class Search {
    private static final String[] KEYS = {"1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm"}, GERMAN = {"1234567890", "qwertzuiop", "asdfghjkl", "yxcvbnm"};
    private static final float M = Page.M, W = Page.W, KEY = 58;
    private final MainActivity app;
    private final Page page;
    String query = "";

    Search(MainActivity app, Page page) {
        this.app = app;
        this.page = page;
    }

    void draw() {
        Ink ink = page.ink;
        page.header(app.getString(R.string.search), z -> app.go(MainActivity.HOME));
        ink.box(M, 100, W, 56, 10, Ink.WHITE, Ink.BLACK, 2.5f);
        ink.font(Ink.BOLD, 22).text(ink.fit(query, W - 50), M + 18, 136, Ink.BLACK);
        float at = M + 20 + ink.width(ink.fit(query, W - 50));
        ink.rect(at, 114, 2.5f, 28, Ink.BLACK);

        float keys = page.H - 5 * (KEY + 8) - 14, y = 172;
        List<Book> found = app.data == null || query.trim().isEmpty() ? new ArrayList<>() : find(app.data.books, query);
        if (found.isEmpty() && !query.trim().isEmpty()) ink.font(Ink.REGULAR, 19).text(app.getString(R.string.nothing_found), M, y + 36, Ink.TEXT2);
        for (Book b : found) {
            if (y + 58 > keys) break;
            ink.font(Ink.BOLD, 18).text(ink.fit(app.opening == b ? app.getString(R.string.opening) : b.title, W), M, y + 25, Ink.BLACK);
            ink.font(Ink.REGULAR, 15).text(ink.fit(b.author, W), M, y + 46, Ink.TEXT2);
            ink.rect(M, y + 58, W, 1.5f, Ink.GREY);
            page.zone(0, y, 632, 59, z -> app.open(b), z -> { app.menu = b; page.invalidate(); });
            y += 59;
        }

        String[] rows = Locale.getDefault().getLanguage().equals("de") ? GERMAN : KEYS;
        float w = (632 - 24) / 10f;
        for (int r = 0; r < rows.length; r++) {
            float ky = keys + r * (KEY + 8), kx = 316 - rows[r].length() * w / 2;
            for (int i = 0; i < rows[r].length(); i++) {
                String k = rows[r].substring(i, i + 1);
                key(k, kx + i * w, ky, w, z -> type(query + k));
            }
        }
        float ky = keys + 4 * (KEY + 8);
        key(app.getString(R.string.clear), 12, ky, 3 * w, z -> type(""));
        key(app.getString(R.string.space), 12 + 3 * w, ky, 4 * w, z -> type(query + " "));
        key(app.getString(R.string.delete), 12 + 7 * w, ky, 3 * w, z -> { if (!query.isEmpty()) type(query.substring(0, query.length() - 1)); });
    }

    private void key(String label, float x, float y, float w, Page.Action a) {
        page.ink.box(x + 3, y, w - 6, KEY, 8, Ink.WHITE, Ink.BLACK, 2);
        page.ink.font(Ink.BOLD, label.length() == 1 ? 22 : 17).text(page.ink.fit(label, w - 10), x + w / 2, y + KEY / 2 + 7, Ink.BLACK, .5f);
        page.zone(x, y - 4, w, KEY + 8, a);
    }

    private void type(String s) {
        query = s.length() > 40 ? s.substring(0, 40) : s;
        page.invalidate();
    }

    /** Books with every word, those where the title starts with the first one at the top. */
    static List<Book> find(List<Book> books, String query) {
        String[] words = plain(query).trim().split("\\s+");
        List<Book> first = new ArrayList<>(), rest = new ArrayList<>();
        for (Book b : books) {
            String title = plain(b.title), all = title + " " + plain(b.author);
            boolean has = true;
            for (String w : words) has &= all.contains(w);
            if (has) (title.startsWith(words[0]) ? first : rest).add(b);
        }
        first.addAll(rest);
        return first;
    }

    /** Without accents: "kafer" finds "Käfer". */
    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace("ß", "ss").toLowerCase(Locale.ROOT); }
}
