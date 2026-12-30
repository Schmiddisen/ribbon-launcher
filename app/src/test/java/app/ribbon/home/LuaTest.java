package app.ribbon.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.util.Map;
import org.junit.Test;

public class LuaTest {
    @Test public void readsHistory() {
        Map<Object, Object> m = Lua.table("-- /storage/emulated/0/koreader/history.lua\nreturn {\n"
                + "    [1] = {\n        [\"time\"] = 1700000000,\n        [\"file\"] = \"/sdcard/Ein \\\"Buch\\\" für \\\\.epub\",\n    },\n}\n");
        Map<?, ?> first = (Map<?, ?>) m.get(1L);
        assertEquals("/sdcard/Ein \"Buch\" für \\.epub", Lua.str(first, "file"));
        assertEquals(1700000000, Lua.num(first, "time", 0), 0);
    }

    @Test public void readsProgress() {
        Map<Object, Object> m = Lua.table("return {\n    [\"percent_finished\"] = 0.6216,\n    [\"summary\"] = { [\"status\"] = \"complete\", },\n    [\"copt_x\"] = {},\n}\n");
        assertEquals(.6216, Lua.num(m, "percent_finished", 0), 1e-9);
        assertEquals("complete", Lua.str(Lua.sub(m, "summary"), "status"));
        assertEquals(7, Lua.num(m, "doc_pages", 7), 0);
    }

    @Test public void readsEveryKindOfValue() {
        Map<Object, Object> m = Lua.table("return { true, nil, -1.5e3, 0x1F, 'a\\\nb\\065', [[x]y]], [==[z]]]==], word = false, inf = math.huge }");
        assertEquals("{1=true, 3=-1500.0, 4=31, 5=a\nbA, 6=x]y, 7=z]], word=false}", m.toString());
    }

    @Test public void refusesBrokenFilesAndCode() {
        for (String bad : new String[]{"", "return {", "return 5", "return {[1]=}", "return {\"a", "os.exit()", "return { os.exit() }"}) {
            try {
                Lua.table(bad);
                fail(bad);
            } catch (IllegalArgumentException expected) { }
        }
    }
}
