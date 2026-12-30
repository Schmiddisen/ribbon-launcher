package app.ribbon.home;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Installed apps, including the stock Tolino home screen, which hides itself from app lists. */
final class Apps {
    static final class Entry {
        ComponentName component;
        String label;
        boolean stockHome;
    }

    private final Context c;
    private final PackageManager pm;
    final SharedPreferences prefs;
    List<Entry> all = new ArrayList<>();
    private final Map<String, Bitmap> icons = new HashMap<>();

    Apps(Context c, SharedPreferences prefs) {
        this.c = c;
        this.prefs = prefs;
        pm = c.getPackageManager();
        reload();
    }

    void reload() {
        icons.clear();
        List<Entry> out = new ArrayList<>();
        Set<String> packages = new HashSet<>();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) add(out, packages, r, false);
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            boolean fallback = r.activityInfo.packageName.equals("com.android.settings") || r.activityInfo.packageName.equals("com.android.tv.settings");
            if (!fallback) add(out, packages, r, (r.activityInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0);
        }
        Collator order = Collator.getInstance();
        Collections.sort(out, (a, b) -> order.compare(a.label, b.label));
        all = out;
    }

    private void add(List<Entry> out, Set<String> packages, ResolveInfo r, boolean home) {
        String p = r.activityInfo.packageName;
        if (p.equals(c.getPackageName())) return;
        if (home) for (Entry e : out) if (e.component.getPackageName().equals(p)) { e.stockHome = true; return; }
        Entry e = new Entry();
        e.component = new ComponentName(p, r.activityInfo.name);
        e.label = String.valueOf(r.loadLabel(pm)).trim();
        e.stockHome = home;
        if (home && onTolino()) e.label = "Tolino";
        out.add(e);
        packages.add(p);
    }

    static boolean onTolino() { return Build.MODEL.toLowerCase(Locale.ROOT).contains("tolino"); }

    Entry koreader() {
        for (Entry e : all) if (e.component.getPackageName().startsWith("org.koreader.launcher")) return e;
        return null;
    }

    Set<String> hidden() { return prefs.getStringSet("hidden", Collections.<String>emptySet()); }

    List<Entry> visible(boolean hidden) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) if (hidden().contains(e.component.flattenToString()) == hidden) out.add(e);
        return out;
    }

    void setHidden(Entry e, boolean hide) {
        Set<String> s = new HashSet<>(hidden());
        if (hide) s.add(e.component.flattenToString()); else s.remove(e.component.flattenToString());
        prefs.edit().putStringSet("hidden", s).apply();
        if (hide) setPinned(e, false);
    }

    /** Up to three apps on the home screen. Starts with the Tolino app and KOReader. */
    List<Entry> pinned() {
        List<Entry> out = new ArrayList<>();
        String saved = prefs.getString("pinned", null);
        if (saved == null) {
            for (Entry e : all) if (e.stockHome && out.isEmpty()) out.add(e);
            if (koreader() != null) out.add(koreader());
            return out;
        }
        for (String s : saved.split("\n")) for (Entry e : all) if (e.component.flattenToString().equals(s)) out.add(e);
        return out;
    }

    void setPinned(Entry e, boolean pin) {
        List<Entry> now = pinned();
        now.remove(e);
        if (pin) {
            while (now.size() > 2) now.remove(0);
            now.add(e);
        }
        StringBuilder b = new StringBuilder();
        for (Entry k : now) b.append(k.component.flattenToString()).append('\n');
        prefs.edit().putString("pinned", b.toString().trim()).apply();
    }

    Bitmap icon(Entry e, int size) {
        String key = e.component.flattenToString() + size;
        Bitmap b = icons.get(key);
        if (b == null) {
            Drawable d;
            try {
                d = pm.getActivityIcon(e.component);
            } catch (PackageManager.NameNotFoundException x) {
                d = pm.getDefaultActivityIcon();
            }
            Bitmap raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas k = new Canvas(raw);
            k.drawColor(0xffffffff);
            d.setBounds(0, 0, size, size);
            d.draw(k);
            b = Covers.ink(raw, size, size);
            icons.put(key, b);
        }
        return b;
    }

    /** Ends a KOReader that waits in the background; it has saved everything when it left the screen. Not for the main thread. */
    void stopKoreader() {
        Entry ko = koreader();
        if (ko == null) return;
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).killBackgroundProcesses(ko.component.getPackageName());
        SystemClock.sleep(300);
    }

    boolean open(Entry e) {
        try {
            c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(e.stockHome ? Intent.CATEGORY_HOME : Intent.CATEGORY_LAUNCHER)
                    .setComponent(e.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            return true;
        } catch (RuntimeException x) {
            return false;
        }
    }

    boolean open(Book b) {
        Entry ko = koreader();
        if (ko == null) return false;
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(new File(b.path)), "application/octet-stream")
                    .setComponent(ko.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            return true;
        } catch (RuntimeException x) {
            return false;
        }
    }
}
