package app.ribbon.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class HomeTest {
    private static String file(String... blocks) { return "{\n  \"blocks\": [\n    " + String.join(",\n    ", blocks) + "\n  ]\n}"; }

    private static String pages(Home h) {
        StringBuilder b = new StringBuilder();
        for (List<Home.Spot> p : h.pages()) {
            b.append(b.length() > 0 ? "| " : "");
            for (Home.Spot s : p) b.append(s.block.kind.type).append(s.row).append(s.column).append(' ');
        }
        return b.toString().trim();
    }

    private static void wrong(int line, int text, String file) {
        try {
            Home.parse(file);
        } catch (Json.Wrong e) {
            assertEquals(file, text, e.text);
            assertEquals(file, line, e.line);
            return;
        }
        fail("accepted " + file);
    }

    @Test public void everyReadyPageFitsOnOnePage() {
        for (String[] r : Home.READY) {
            Home h = Home.fresh(null);
            h.ready(r);
            assertEquals(Arrays.toString(r), 1, h.pages().size());
            assertEquals(r.length, h.pages().get(0).size());
        }
        assertEquals("reading00 articles20 books21 today40 rhythm41", pages(Home.fresh(null)));
    }

    @Test public void smallBlocksFillGapsAndTheRestMovesOn() throws Json.Wrong {
        assertEquals("today00 articles10 reading50 | books00 pick01", pages(Home.parse(file(
                "{\"type\":\"today\",\"width\":\"half\",\"size\":\"small\"}",
                "{\"type\":\"articles\",\"width\":\"wide\",\"size\":\"large\"}",
                "{\"type\":\"books\",\"width\":\"half\"}",
                "{\"type\":\"reading\",\"size\":\"small\"}",
                "{\"type\":\"word\",\"on\":false}",
                "{\"type\":\"pick\"}"))));
        assertEquals("", pages(Home.parse(file())));
    }

    @Test public void keepsWhatItDoesNotKnow() throws Json.Wrong {
        String text = "{ \"version\": 1, \"mine\": { \"a\": [1, 2.5, null] }, \"blocks\": [ { \"type\": \"note\", \"colour\": \"red\", \"file\": \"a \\\"b\\\".txt\" } ] }";
        Home h = Home.parse(text);
        assertEquals("[mine, note: colour]", h.unknown.keySet().toString());
        h.block("note").raw.put("on", false);
        Home again = Home.parse(h.toString());
        assertEquals(h.raw.get("mine"), again.raw.get("mine"));
        assertEquals("red", again.block("note").raw.get("colour"));
        assertEquals("a \"b\".txt", again.block("note").text("file"));
        assertFalse(again.shows("note"));
        assertEquals(h.toString(), again.toString());
    }

    @Test public void missingEntriesHaveTheirUsualValues() throws Json.Wrong {
        Home h = Home.parse(file("{\"type\":\"today\"}"));
        assertTrue(h.shows("today"));
        assertFalse(h.shows("reading"));
        assertEquals("half medium", h.block("today").variant());
        assertEquals(30, h.block("today").number("goal_minutes"));
        assertEquals("digits", h.look("clock"));
        assertEquals("library", h.bar().get(0));
        assertEquals(Home.KINDS.length, h.blocks.size());
    }

    @Test public void namesTheLineOfAMistake() {
        wrong(3, R.string.json_comma, "{\n \"version\": 1,\n \"look\": {}\n \"blocks\": []\n}");
        wrong(4, R.string.json_comma, file("{\"type\":\"today\"}", "{\"type\":\"note\" \"on\":true}"));
        wrong(3, R.string.json_comma_extra, "{\n \"blocks\": [],\n}");
        wrong(1, R.string.json_word, "{\"blocks\": [], \"a\": True}");
        wrong(2, R.string.json_open_text, "{\n\"blocks: []}\n");
        wrong(1, R.string.json_twice, "{\"blocks\": [], \"blocks\": []}");
        wrong(2, R.string.json_end, "{\"blocks\": [\n");
        wrong(1, R.string.json_end, "");
        wrong(1, R.string.json_extra, "{\"blocks\": []} x");
        wrong(1, R.string.want_blocks, "{}");
        wrong(1, R.string.want_object, "[]");
        wrong(4, R.string.no_such_block, file("{\"type\":\"today\"}", "{\"type\":\"weather\"}"));
        wrong(4, R.string.block_twice, file("{\"type\":\"today\"}", "{\"type\":\"today\"}"));
        wrong(3, R.string.no_such_size, file("{\"type\":\"rhythm\",\"size\":\"large\"}"));
        wrong(3, R.string.want_switch, file("{\"type\":\"today\",\"on\":\"yes\"}"));
        wrong(3, R.string.want_number, file("{\"type\":\"today\",\"goal_minutes\":-5}"));
        wrong(3, R.string.want_number, file("{\"type\":\"today\",\"goal_minutes\":4.5}"));
        wrong(3, R.string.want_choice, file("{\"type\":\"articles\",\"first\":\"best\"}"));
        wrong(3, R.string.want_items, file("{\"type\":\"buttons\",\"items\":[\"run\"]}"));
        wrong(3, R.string.want_file, file("{\"type\":\"note\",\"file\":\"../secret.txt\"}"));
        wrong(1, R.string.want_items, "{\"bar\": [\"library\", \"app:\"], \"blocks\": []}");
        wrong(1, R.string.json_bad, String.join("", Collections.nCopies(5000, "[")));
    }

    @Test public void readyPagesKeepOptions() throws Json.Wrong {
        Home h = Home.parse(file("{\"type\":\"today\",\"goal_minutes\":45}", "{\"type\":\"note\"}"));
        h.ready(Home.READY[3]);
        assertEquals("reading00 rhythm20 today40 year41", pages(h));
        assertEquals(45, h.block("today").number("goal_minutes"));
        assertFalse(h.shows("note"));
        h.moveOnPage(h.block("year"), -1);
        assertEquals("reading00 rhythm20 year40 today41", pages(h));
        h.moveOnPage(h.block("reading"), -1); // already first
        assertEquals("reading", h.blocks.get(0).kind.type);
    }

    @Test public void findsBooksWithoutAccents() {
        Book a = book("Der Käfer", "Franz Müller"), b = book("Kafka am Strand", "Haruki Murakami"), c = book("Straße", "Kafka");
        List<Book> all = Arrays.asList(a, b, c);
        assertEquals(Collections.singletonList(a), Search.find(all, "kafer mull"));
        assertEquals(Arrays.asList(b, c), Search.find(all, "KAFKA"));
        assertEquals(Collections.singletonList(c), Search.find(all, "strasse"));
    }

    private static Book book(String title, String author) {
        Book b = new Book(new java.io.File("/" + title + ".epub"));
        b.title = title;
        b.author = author;
        return b;
    }

    @Test public void countsWordsBetweenTags() {
        assertEquals(5, Epub.words("<html><head><title>not this</title><style>a b</style></head><body class=\"x y\"><p>One, two</p><p>three<br/>four</p><script>no no</script><i>five</i> - </body></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
