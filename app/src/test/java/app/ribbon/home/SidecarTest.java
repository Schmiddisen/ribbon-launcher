package app.ribbon.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SidecarTest {
    private static final Charset UTF8 = StandardCharsets.UTF_8;
    private static final String OPENED = "-- /sdcard/Books/Käfer.epub.lua\nreturn {\n    [\"annotations\"] = {\n        [1] = {\n            [\"text\"] = \"a \\\"summary\\\" = {\\\nnext\",\n        },\n    },\n"
            + "    [\"percent_finished\"] = 0.4,\n    [\"summary\"] = {\n        [\"modified\"] = \"2020-01-01\",\n        [\"note\"] = \"schön \\\\ \\\"gut\\\"\",\n        [\"rating\"] = 4,\n        [\"status\"] = \"reading\",\n    },\n    [\"z\"] = math.huge,\n}\n";

    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private File root, ko, book, beside;
    private Sidecar sidecar;

    @Before public void setUp() throws IOException {
        root = folder.getRoot();
        ko = new File(root, "koreader");
        book = new File(root, "Books/Käfer.epub");
        beside = new File(root, "Books/Käfer.sdr/metadata.epub.lua");
        Sidecar.write(book, "not really a book", UTF8);
        assertTrue(ko.mkdirs());
        sidecar = new Sidecar(root, ko);
    }

    private String status(File f) throws IOException { return Lua.str(Lua.sub(Lua.table(Sidecar.read(f, UTF8)), "summary"), "status"); }

    @Test public void marksAnOpenedBookAndTouchesNothingElse() throws IOException {
        Sidecar.write(beside, OPENED, UTF8);
        Sidecar.Change c = sidecar.mark(book.getPath(), true);
        String now = Sidecar.read(beside, UTF8);
        Map<?, ?> s = Lua.sub(Lua.table(now), "summary");
        assertEquals("complete", Lua.str(s, "status"));
        assertEquals("schön \\ \"gut\"", Lua.str(s, "note"));
        assertEquals(4, Lua.num(s, "rating", 0), 0);
        assertEquals(OPENED.substring(0, OPENED.indexOf("[\"summary\"] =")), now.substring(0, now.indexOf("[\"summary\"] =")));
        assertTrue(now.endsWith("    },\n    [\"z\"] = math.huge,\n}\n"));
        sidecar.undo(c);
        assertEquals(OPENED, Sidecar.read(beside, UTF8));
    }

    @Test public void addsAMissingSummary() throws IOException {
        Sidecar.write(beside, "return {\n    [\"percent_finished\"] = 1,\n}\n", UTF8);
        sidecar.mark(book.getPath(), true);
        assertEquals("complete", status(beside));
        sidecar.mark(book.getPath(), false);
        assertEquals("reading", status(beside));
    }

    @Test public void marksANewBookAndMakesItNewAgain() throws IOException {
        Sidecar.Change c = sidecar.mark(book.getPath(), true);
        assertEquals("complete", status(beside));
        assertEquals(book.getPath(), Lua.str(Lua.table(Sidecar.read(beside, UTF8)), "doc_path"));
        sidecar.undo(c);
        assertFalse(beside.getParentFile().exists());
        sidecar.mark(book.getPath(), true);
        Sidecar.Change unread = sidecar.mark(book.getPath(), false);
        assertNull(sidecar.find(book.getPath()));
        sidecar.undo(unread);
        assertEquals("complete", status(beside));
    }

    @Test public void usesKoreadersOtherFolders() throws IOException {
        File settings = new File(ko, "settings.reader.lua");
        Sidecar.write(settings, "return { [\"document_metadata_folder\"] = \"dir\" }", UTF8);
        assertEquals(new File(ko, "docsettings" + beside), sidecar.mark(book.getPath(), true).file);
        assertFalse(beside.exists());
        sidecar.mark(book.getPath(), false);
        Sidecar.write(settings, "return { [\"document_metadata_folder\"] = \"hash\" }", UTF8);
        File hashed = sidecar.mark(book.getPath(), true).file;
        assertTrue(hashed.getPath(), hashed.getPath().matches(".*/hashdocsettings/(..)/\\1.{30}\\.sdr/metadata\\.epub\\.lua"));
        assertEquals(hashed, sidecar.find(book.getPath()));
    }

    @Test public void refusesABrokenFile() throws IOException {
        Sidecar.write(beside, "return {\n    [\"summary\"] = {", UTF8);
        try {
            sidecar.mark(book.getPath(), true);
        } catch (IllegalArgumentException expected) {
            assertEquals("return {\n    [\"summary\"] = {", Sidecar.read(beside, UTF8));
            return;
        }
        throw new AssertionError();
    }
}
