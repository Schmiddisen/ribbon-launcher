package app.ribbon.home;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Updates from the project's GitHub releases. Looks at one small file at most once a day, and
 * installs only after a tap. Android itself refuses any APK that isn't signed with Ribbon's key.
 */
final class Updater {
    static final int IDLE = 0, CHECKING = 1, CURRENT = 2, AVAILABLE = 3, LOADING = 4, FAILED = 5, CONFIRM = 6;
    static final String ACTION = "app.ribbon.home.INSTALL";
    private static final long DAY = 24 * 60 * 60_000L;

    private final Context c;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    int state = IDLE;
    String newName;
    private String hash;

    Updater(Context c, SharedPreferences prefs, Runnable changed) {
        this.c = c;
        this.prefs = prefs;
        this.changed = changed;
        if (prefs.getInt("update_code", 0) > installed(c)) {
            newName = prefs.getString("update_name", "");
            hash = prefs.getString("update_hash", "");
            state = AVAILABLE;
        }
    }

    static int installed(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    /** Never switches Wi-Fi on; it only uses a connection that is already there. */
    void daily() {
        long now = System.currentTimeMillis(), last = prefs.getLong("update_checked", 0);
        if (state != IDLE && state != CURRENT || !prefs.getBoolean("updates", true) || now > last && now - last < DAY || !online()) return;
        check(false);
    }

    void check(boolean asked) {
        if (state == CHECKING || state == LOADING) return;
        if (asked) set(CHECKING);
        worker.execute(() -> {
            try {
                JSONObject j = new JSONObject(new String(download(BuildConfig.UPDATES + "version.json", 16 << 10), "UTF-8"));
                int code = j.getInt("versionCode");
                String name = j.getString("versionName"), sha = j.getString("sha256");
                ui.post(() -> {
                    prefs.edit().putLong("update_checked", System.currentTimeMillis()).putInt("update_code", code).putString("update_name", name).putString("update_hash", sha).apply();
                    newName = name;
                    hash = sha;
                    set(code > installed(c) ? AVAILABLE : CURRENT);
                });
            } catch (Exception e) {
                if (asked) ui.post(() -> set(FAILED));
            }
        });
    }

    void install() {
        if (state == CHECKING || state == LOADING) return;
        set(LOADING);
        String expected = hash;
        worker.execute(() -> {
            try {
                byte[] apk = download(BuildConfig.UPDATES + "Ribbon.apk", 32 << 20);
                StringBuilder got = new StringBuilder();
                for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) got.append(String.format("%02x", b));
                if (!got.toString().equalsIgnoreCase(expected)) throw new IOException("damaged download");
                PackageInstaller installer = c.getPackageManager().getPackageInstaller();
                for (PackageInstaller.SessionInfo old : installer.getMySessions()) installer.abandonSession(old.getSessionId());
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(c.getPackageName());
                p.setSize(apk.length);
                int id = installer.createSession(p);
                try (PackageInstaller.Session s = installer.openSession(id)) {
                    try (OutputStream o = s.openWrite("ribbon", 0, apk.length)) {
                        o.write(apk);
                        s.fsync(o);
                    }
                    Intent result = new Intent(c, MainActivity.class).setAction(ACTION);
                    s.commit(PendingIntent.getActivity(c, id, result, PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
                }
            } catch (Exception e) {
                ui.post(() -> set(FAILED));
            }
        });
    }

    /** Android's answer: either "ask the person" or a final result. A successful update restarts Ribbon. */
    void result(Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            set(CONFIRM);
            try {
                c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                set(FAILED);
            }
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) set(AVAILABLE);
        else if (status != PackageInstaller.STATUS_SUCCESS) set(FAILED);
    }

    boolean available() { return state == AVAILABLE || state == CONFIRM; }

    private boolean online() {
        NetworkInfo n = ((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    private void set(int s) {
        state = s;
        changed.run();
    }

    private static byte[] download(String url, int limit) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        h.setUseCaches(false);
        try (InputStream in = h.getInputStream()) {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[1 << 14];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                if (out.size() > limit) throw new IOException("too large");
            }
            return out.toByteArray();
        } finally {
            h.disconnect();
        }
    }
}
