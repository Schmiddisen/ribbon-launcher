package app.ribbon.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class CourierTest {
    @Rule public TemporaryFolder dir = new TemporaryFolder();

    private File book(String name, int size) throws IOException {
        File f = new File(dir.getRoot(), name);
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(new byte[size]); }
        return f;
    }

    @Test public void deletedBooksStayDeleted() throws IOException {
        File store = dir.newFile("received"), a = new File(dir.getRoot(), "Ein Artikel – über X.epub");
        Received r = new Received(store);
        assertTrue(r.wants(a, 10, 100));
        r.add(a.getName(), 100);
        r = new Received(store); // after a restart
        assertFalse(r.wants(a, 10, 100));
        assertFalse(r.wants(a, 10, 90));
        assertTrue("sent again on purpose", r.wants(a, 10, 101));
    }

    @Test public void onlyNewerVersionsReplaceABook() throws IOException {
        Received r = new Received(dir.newFile("received"));
        File day = book("Articles 2026-12-31.epub", 30);
        r.add(day.getName(), 300);
        assertFalse("an older version from another sender", r.wants(day, 20, 200));
        assertTrue(r.wants(day, 40, 400));
        r.add(day.getName(), 200);
        assertFalse("the older one must not count as the newest", r.wants(day, 30, 300));
    }

    @Test public void booksAlreadyThereAreNotFetched() throws IOException {
        Received r = new Received(dir.newFile("received"));
        File a = book("a.epub", 10);
        assertFalse(r.wants(a, 10, 100));
        assertTrue(r.wants(a, 12, 100));
    }

    @Test public void refusesNamesThatLeaveTheFolder() {
        for (String bad : new String[]{"", "../a.epub", "a/b.epub", ".a.epub", "a.apk", "a.epub.part", "a\n.epub"}) assertFalse(bad, Received.safe(bad));
        assertTrue(Received.safe("What now? “Yes”.epub"));
    }

    /** The same values as in server/test_ribbon_push.py, so both sides agree. */
    @Test public void signsLikeTheServer() {
        assertEquals("a%20%C3%BC%2B.epub", Sender.encode("a ü+.epub"));
        assertEquals("188c9862b99129b0ceb875daa110e7152191b512f72324b67d4d9f08d817b1dd", Sender.sign("pässword".getBytes(java.nio.charset.StandardCharsets.UTF_8), "GET\n/ribbon/1/list\n00112233445566778899aabbccddeeff"));
    }
}
