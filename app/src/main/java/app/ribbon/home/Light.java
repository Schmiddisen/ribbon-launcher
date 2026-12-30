package app.ribbon.home;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;

/**
 * Front light. On B300 Tolinos (Vision 6, Shine 4, Epos 3) brightness runs 0-100 and warmth 0-10,
 * where the Vision 6 and Shine 4 count warmth backwards. Values as documented by KOReader's driver.
 */
final class Light {
    private static final String WARMTH = "screen_brightness_color";
    private final ContentResolver r;
    private final boolean b300 = Build.MODEL.toLowerCase(java.util.Locale.ROOT).matches("tolino (vision 6|shine 4|epos 3)");
    private final boolean inverted = b300 && !Build.MODEL.endsWith("3");

    Light(Context c) { r = c.getContentResolver(); }

    boolean hasWarmth() { return b300; }

    int brightness() {
        int v = Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS, 0);
        return Math.min(100, b300 ? v : Math.round(v * 100 / 255f));
    }

    int warmth() {
        int v = Settings.System.getInt(r, WARMTH, inverted ? 10 : 0);
        return Math.max(0, Math.min(10, inverted ? 10 - v : v));
    }

    boolean setBrightness(int v) {
        try {
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            return Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, b300 ? v : Math.round(v * 255 / 100f));
        } catch (RuntimeException e) {
            return false;
        }
    }

    boolean setWarmth(int v) {
        try {
            Settings.System.putInt(r, WARMTH, inverted ? 10 - v : v);
            // The driver only picks up a new warmth together with a brightness change.
            int b = Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS, 0);
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, b < 100 ? b + 1 : b - 1);
            return Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, b);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
