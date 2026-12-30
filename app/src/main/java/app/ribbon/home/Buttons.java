package app.ribbon.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Environment;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.Surface;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * What holding a page button does. Ribbon handles its own screens; for KOReader it installs a small
 * user patch (res/raw/buttons.lua), because Android gives page buttons only to the app on screen.
 */
final class Buttons {
    static final int NOTHING = 0, LIGHT = 1, HOME = 2;
    /** Setting names, one for each button. */
    static final String NEXT = "hold_next", PREVIOUS = "hold_previous";
    static final int HOLD_MS = 500;
    /** Setting: the screen turns when the reader is held upside down. */
    static final String TURN = "turn_screen";

    private Buttons() { }

    static int action(SharedPreferences p, String button) { return p.getInt(button, button.equals(NEXT) ? LIGHT : HOME); }

    static boolean isPageKey(int k) {
        return k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_PAGE_DOWN
                || k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    /**
     * Next page (1), previous page (-1) or 0 for any other key. On a turned screen the buttons change
     * places, so the upper one stays the upper one. Some readers' Android already swaps the key codes then,
     * others don't. The scan code never changes, so it tells which button it really was.
     */
    static int direction(KeyEvent e, int rotation, SharedPreferences p) {
        int k = e.getKeyCode(), scan = e.getScanCode();
        if (!isPageKey(k)) return 0;
        if (rotation != Surface.ROTATION_180) {
            if (rotation == Surface.ROTATION_0 && scan != 0 && p.getInt("scan_" + scan, 0) != k) p.edit().putInt("scan_" + scan, k).apply();
            return direction(k);
        }
        int upright = p.getInt("scan_" + scan, 0);
        boolean swapped = upright != 0 ? upright != k : androidSwaps(p);
        if (upright != 0 && swapped != androidSwaps(p)) p.edit().putBoolean(SWAPS, swapped).apply();
        return swapped ? direction(k) : -direction(k);
    }

    private static final String SWAPS = "android_swaps_buttons";

    /** Seen when a button was pressed on a turned screen; until then, what the button's own settings file says. */
    private static boolean androidSwaps(SharedPreferences p) {
        if (p.contains(SWAPS)) return p.getBoolean(SWAPS, false);
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual() || !d.hasKeys(KeyEvent.KEYCODE_DPAD_LEFT)[0]) continue;
            String name = d.getName().replaceAll("[^A-Za-z0-9_-]", "_");
            for (String dir : new String[]{"/odm", "/vendor", "/system"}) {
                File f = new File(dir + "/usr/idc/" + name + ".idc");
                try {
                    if (f.isFile()) return Pattern.compile("(?m)^\\s*keyboard\\.orientationAware\\s*=\\s*1").matcher(Sidecar.read(f, StandardCharsets.UTF_8)).find();
                } catch (IOException ignored) { }
            }
        }
        return false;
    }

    /** The Vision 6's page buttons arrive as D-pad left (next page) and right (previous page). */
    private static int direction(int k) {
        if (k == KeyEvent.KEYCODE_PAGE_DOWN || k == KeyEvent.KEYCODE_VOLUME_DOWN) return 1;
        if (k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_VOLUME_UP) return -1;
        return (k == KeyEvent.KEYCODE_DPAD_LEFT) == Apps.onTolino() ? 1 : -1;
    }

    static boolean hasSensor(Context c) { return ((SensorManager) c.getSystemService(Context.SENSOR_SERVICE)).getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null; }

    /** Brings KOReader's patch in line with the settings. True if it changed, so KOReader has to start again. */
    static boolean sync(Context c, SharedPreferences p) {
        File ko = new File(Environment.getExternalStorageDirectory(), "koreader"), patch = new File(ko, "patches/2-ribbon-buttons.lua");
        if (!ko.isDirectory()) return false;
        boolean swapped = Apps.onTolino();
        String keys = keys(action(p, NEXT), swapped ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN)
                + keys(action(p, PREVIOUS), swapped ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP);
        boolean turn = p.getBoolean(TURN, true) && hasSensor(c);
        if (keys.isEmpty() && !turn) return patch.delete();
        try (InputStream in = c.getResources().openRawResource(R.raw.buttons)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            for (int n; (n = in.read(part)) > 0; ) b.write(part, 0, n);
            String text = b.toString("UTF-8").replace("    -- KEYS\n", keys)
                    .replace("TURN_SCREEN", "" + turn).replace("ANDROID_SWAPS", "" + androidSwaps(p));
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
