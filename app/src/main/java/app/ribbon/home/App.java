package app.ribbon.home;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.StrictMode;

public class App extends Application {
    FloatingButtons floating;

    @Override public void onCreate() {
        super.onCreate();
        // KOReader needs the real file path, or it would lose track of the book's progress.
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        floating = new FloatingButtons(this);
        Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                giveUpAfterRepeatedCrashes();
            } catch (Throwable ignored) { }
            system.uncaughtException(t, e);
        });
    }

    /** A home screen that keeps crashing would lock you out, so step down after three crashes in two minutes. */
    private void giveUpAfterRepeatedCrashes() {
        SharedPreferences p = getSharedPreferences("safety", MODE_PRIVATE);
        long now = System.currentTimeMillis(), since = p.getLong("since", 0);
        int count = now - since > 120_000 || now < since ? 1 : p.getInt("count", 0) + 1;
        if (count == 1) since = now;
        p.edit().putLong("since", since).putInt("count", count).commit();
        if (count >= 3) {
            getPackageManager().clearPackagePreferredActivities(getPackageName());
            getSharedPreferences("ribbon", MODE_PRIVATE).edit().putBoolean("autostart", false).commit();
        }
    }
}
