package app.ribbon.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.json.JSONObject;
import org.junit.Test;

public class ProgressTest {
    @Test public void readsPositionAndChapters() throws Exception {
        JSONObject b = Progress.book("Käfer.epub", Lua.table("return {\n    [\"doc_pages\"] = 120,\n    [\"last_xpointer\"] = \"/body/DocFragment[3]/body/p[2]/text().0\",\n    [\"percent_finished\"] = 0.25,\n"
                + "    [\"ribbon_chapters\"] = {\n        [1] = {\n            [\"page\"] = 1,\n            [\"title\"] = \"Über \\\"uns\\\"\",\n        },\n        [2] = {\n            [\"page\"] = 31,\n            [\"title\"] = \"B\",\n        },\n    },\n}\n"), 1700000000);
        assertEquals("reading", b.getString("status"));
        assertEquals(120, b.getLong("pages"));
        assertEquals(0.25, b.getDouble("progress"), 0);
        assertEquals("Über \"uns\"", b.getJSONArray("chapters").getJSONObject(0).getString("title"));
        assertEquals(31, b.getJSONArray("chapters").getJSONObject(1).getLong("page"));
    }

    @Test public void worksWithoutThePatch() throws Exception {
        JSONObject b = Progress.book("a.epub", Lua.table("return { [\"percent_finished\"] = 1, [\"summary\"] = { [\"status\"] = \"complete\" } }"), 1);
        assertEquals("complete", b.getString("status"));
        assertEquals(0, b.getJSONArray("chapters").length());
        assertFalse(b.has("position"));
    }

    @Test public void movesTimesToTodaysPages() {
        double[] more = new double[16], fewer = new double[6];
        for (int p = 1; p <= 10; p++) { Progress.spread(more, p, 10, 30); Progress.spread(fewer, p, 10, 30); }
        for (int p = 1; p <= 15; p++) assertEquals(p % 3 == 1 ? 30 : 15, more[p], 0);
        for (int p = 1; p <= 5; p++) assertEquals(60, fewer[p], 0);
    }
}
