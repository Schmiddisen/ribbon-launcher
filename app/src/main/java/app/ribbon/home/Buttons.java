package app.ribbon.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.view.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * What holding a page button does. Ribbon handles its own screens; for KOReader it installs a small
 * user patch (res/raw/buttons.lua), because Android gives page buttons only to the app on screen.
 */
final class Buttons {
    static final int NOTHING = 0, LIGHT = 1, HOME = 2;
    /** Setting names, one for each button. */
    static final String NEXT = "hold_next", PREVIOUS = "hold_previous";
    static final int HOLD_MS = 500;

    private Buttons() { }

    static int action(SharedPreferences p, String button) { return p.getInt(button, button.equals(NEXT) ? LIGHT : HOME); }

    static boolean isPageKey(int k) {
        return k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_PAGE_DOWN
                || k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    /** Brings KOReader's patch in line with the settings. True if it changed, so KOReader has to start again. */
    static boolean sync(Context c, SharedPreferences p) {
        File ko = new File(Environment.getExternalStorageDirectory(), "koreader"), patch = new File(ko, "patches/2-ribbon-buttons.lua");
        if (!ko.isDirectory()) return false;
        boolean swapped = Apps.onTolino();
        String keys = keys(action(p, NEXT), swapped ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN)
                + keys(action(p, PREVIOUS), swapped ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP);
        if (keys.isEmpty()) return patch.delete();
        try (InputStream in = c.getResources().openRawResource(R.raw.buttons)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            for (int n; (n = in.read(part)) > 0; ) b.write(part, 0, n);
            String text = b.toString("UTF-8").replace("    -- KEYS\n", keys);
            if (patch.isFile() && text.equals(Sidecar.read(patch, StandardCharsets.UTF_8))) return false;
            Sidecar.write(patch, text, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            return false; // tried again at the next visit
        }
    }

    private static String keys(int action, int... codes) {
        StringBuilder b = new StringBuilder();
        if (action != NOTHING) for (int k : codes) b.append("    [").append(k).append("] = \"ribbon://").append(action == LIGHT ? "light" : "home").append("\",\n");
        return b.toString();
    }
}
