package app.ribbon.home;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class FolderTest {
    private static List<Book> library(String... paths) {
        List<Book> out = new ArrayList<>();
        for (String p : paths) out.add(new Book(new File(p)));
        return out;
    }

    @Test public void startsAtTheDeepestSharedFolder() {
        assertEquals("/s/Books", Folder.top(library("/s/Books/Novels/a.epub", "/s/Books/News/b.epub")));
        assertEquals("/s", Folder.top(library("/s/Books/a.epub", "/s/Books 2/b.epub")));
        assertEquals("/s/Books", Folder.top(library("/s/Books/a.epub")));
        assertEquals("", Folder.top(Collections.<Book>emptyList()));
    }

    @Test public void separatesFoldersFromBooks() {
        Folder f = Folder.of("/s/Books", library("/s/Books/a.epub", "/s/Books/B/b.epub", "/s/Books/A/x/c.epub", "/s/Books/A/d.epub", "/s/Other/e.epub"));
        assertEquals(1, f.books.size());
        assertEquals(4, f.all.size());
        assertEquals(2, f.folders().size());
        assertEquals("A", f.folders().get(0).name());
        assertEquals(2, f.folders().get(0).all.size());
        assertEquals("x", f.folders().get(0).folders().get(0).name());
    }
}
