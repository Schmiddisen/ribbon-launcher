package app.ribbon.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;
import java.text.Collator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int HOME = 0, LIBRARY = 1, APPS = 2, SETTINGS = 3;
    private static final int COLUMNS = 4;
    /** Library views, in the order of their buttons. */
    private static final int FOLDERS = 0, ALL = 1, READING = 2, NEW = 3, FINISHED = 4;

    private SharedPreferences prefs;
    private Apps apps;
    private Light light;
    private Library library;
    private Covers covers;
    private Updater updater;
    private Screen view;
    private Ink ink;
    private Library.Snapshot data;
    private String shown = "";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private int screen = HOME, page, filter, sort, battery = 100;
    private boolean charging, lightOpen, showHidden, started, scanning;
    /** The page button that is down and may still become a hold, and what the hold would do. */
    private int pressed, heldAction;
    /** What the sheet at the bottom is about: an Apps.Entry, Book, Folder, Marked or SAVING. */
    private Object menu;
    private static final Object SAVING = new Object();
    private Object opening;
    /** The open folder in the library, or null for the top one. */
    private String folder;
    /** The page to return to in each folder above the open one. */
    private final ArrayDeque<Integer> pagesAbove = new ArrayDeque<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("ribbon", MODE_PRIVATE);
        apps = new Apps(this, prefs);
        light = new Light(this);
        library = new Library(getApplicationContext());
        ink = new Ink(this);
        view = new Screen(this);
        covers = new Covers(this, view::invalidate);
        updater = new Updater(this, prefs, view::invalidate);
        sort = prefs.getInt("sort", 0);
        filter = prefs.getInt("filter", FOLDERS);
        setContentView(view);
        fullscreen();
        startKoreaderAfterBoot();
    }

    /** Upright or upside down, for reading with either hand. */
    private void followSensor() {
        setRequestedOrientation(prefs.getBoolean(Buttons.TURN, true) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    private DisplayManager displays() { return (DisplayManager) getSystemService(DISPLAY_SERVICE); }

    private final DisplayManager.DisplayListener turned = new DisplayManager.DisplayListener() {
        private int rotation = -1;
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) { // also called for other changes, such as the light
            int now = getWindowManager().getDefaultDisplay().getRotation();
            if (now == rotation) return;
            rotation = now;
            view.fullRefresh();
            view.invalidate();
        }
    };

    private void fullscreen() {
        view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    /** Once per boot only, so leaving KOReader always brings you here. */
    private void startKoreaderAfterBoot() {
        int boot = Settings.Global.getInt(getContentResolver(), "boot_count", -1);
        boolean fresh = boot != prefs.getInt("boot", -2) && SystemClock.elapsedRealtime() < 10 * 60_000;
        prefs.edit().putInt("boot", boot).apply();
        if (fresh && prefs.getBoolean("autostart", false) && apps.koreader() != null) apps.open(apps.koreader());
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        opening = null;
        ((App) getApplication()).floating.hide();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        registerReceiver(status, f);
        IntentFilter p = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        p.addAction(Intent.ACTION_PACKAGE_REMOVED);
        p.addAction(Intent.ACTION_PACKAGE_CHANGED);
        p.addDataScheme("package");
        registerReceiver(packages, p);
        followSensor();
        displays().registerDisplayListener(turned, ui);
        apps.reload();
        syncButtons();
        Courier.changed = () -> { refresh(); if (screen == SETTINGS) view.invalidate(); };
        Courier.start(this);
        refresh();
        ui.postDelayed(updater::daily, 8000);
        ui.postDelayed(this::refresh, 4000); // KOReader saves its progress a moment after you leave it
        view.clean();
        view.invalidate();
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        Courier.changed = null;
        displays().unregisterDisplayListener(turned);
        unregisterReceiver(status);
        unregisterReceiver(packages);
        ui.removeCallbacksAndMessages(null);
        pressed = 0;
        scanning = false;
        if (menu == SAVING) menu = null;
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // Hand the memory to KOReader; the prepared covers load again in a moment.
        if (level >= TRIM_MEMORY_UI_HIDDEN) covers.trim();
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Updater.ACTION.equals(i.getAction())) { updater.result(i); return; }
        if (i.hasCategory(Intent.CATEGORY_HOME)) go(HOME);
    }

    @Override public void onBackPressed() {
        if (menu != null) { menu = null; view.invalidate(); }
        else if (lightOpen) { lightOpen = false; view.invalidate(); }
        else if (!folderUp() && screen != HOME) go(HOME);
    }

    private final BroadcastReceiver status = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())) {
                int now = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                boolean plug = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
                if (now == battery && plug == charging) return;
                if (charging && !plug) ui.postDelayed(MainActivity.this::refresh, 3000); // USB unplugged: maybe new books
                battery = now;
                charging = plug;
            }
            view.invalidate(0, 0, view.getWidth(), ink.px(84));
        }
    };

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { apps.reload(); view.invalidate(); }
    };

    private void refresh() {
        if (scanning || !started) return;
        scanning = true;
        scan();
    }

    private void scan() {
        worker.execute(() -> {
            Library.Snapshot s = library.scan();
            String signature = s.signature();
            ui.post(() -> {
                scanning = false;
                if (signature.equals(shown) && data != null) return;
                data = s;
                shown = signature;
                if (started) view.invalidate();
            });
        });
    }

    /** What was just marked, kept until its sheet closes so it can be undone. */
    private static final class Marked {
        final List<Sidecar.Change> changes;
        final boolean read;
        Marked(List<Sidecar.Change> changes, boolean read) { this.changes = changes; this.read = read; }
    }

    private void mark(List<Book> books, boolean read, boolean offerUndo) {
        menu = SAVING;
        worker.execute(() -> {
            // A paused KOReader would later write its own older status over ours.
            apps.stopKoreader();
            List<Sidecar.Change> done = library.mark(books, read);
            ui.post(() -> {
                boolean failed = done.size() < books.size();
                if (failed) say(R.string.cannot_save);
                menu = offerUndo && !done.isEmpty() ? new Marked(done, read) : null;
                view.invalidate();
            });
        });
        scan();
    }

    private void undo(Marked m) {
        menu = SAVING;
        worker.execute(() -> {
            apps.stopKoreader();
            boolean ok = library.undo(m.changes);
            ui.post(() -> {
                if (!ok) say(R.string.cannot_save);
                menu = null;
                view.invalidate();
            });
        });
        scan();
    }

    /**
     * Teaches KOReader the same button holds. It reads them when it starts, so one that waits in the
     * background is ended once it has had time to save. Remembered in case you leave before that.
     */
    private void syncButtons() {
        worker.execute(() -> {
            if (Buttons.sync(this, prefs)) prefs.edit().putBoolean("restart_koreader", true).apply();
            if (prefs.getBoolean("restart_koreader", false)) ui.post(() -> {
                ui.removeCallbacks(restartKoreader);
                if (started) ui.postDelayed(restartKoreader, 4000);
            });
        });
    }

    private final Runnable restartKoreader = () -> worker.execute(() -> {
        apps.stopKoreader();
        prefs.edit().remove("restart_koreader").apply();
    });

    private String count(int plural, int n) { return getResources().getQuantityString(plural, n, n); }

    private void go(int to) {
        boolean changed = to != screen || page != 0 || lightOpen || menu != null;
        screen = to;
        page = 0;
        lightOpen = false;
        menu = null;
        showHidden = false;
        folder = null;
        pagesAbove.clear();
        if (changed) { view.clean(); view.invalidate(); }
    }

    private void openFolder(String path) {
        pagesAbove.push(page);
        folder = path;
        page = 0;
        view.clean();
        view.invalidate();
    }

    private boolean folderUp() {
        if (screen != LIBRARY || folder == null) return false;
        page = pagesAbove.isEmpty() ? 0 : pagesAbove.pop();
        folder = pagesAbove.isEmpty() ? null : folder.substring(0, folder.lastIndexOf('/'));
        view.clean();
        view.invalidate();
        return true;
    }

    /** What the library shows: Folder and Book objects, folders first. */
    private List<Object> shelfItems() {
        List<Object> out = new ArrayList<>();
        if (data == null) return out;
        if (filter != FOLDERS) {
            List<Book> books = new ArrayList<>();
            for (Book b : data.books) if (filter == ALL || filter == READING && b.state == Book.READING || filter == NEW && b.state == Book.NEW || filter == FINISHED && b.state == Book.FINISHED) books.add(b);
            out.addAll(sorted(books));
            return out;
        }
        Folder f = Folder.of(folder == null ? Folder.top(data.books) : folder, data.books);
        if (f.all.isEmpty() && folder != null) { // deleted over USB in the meantime
            folder = null;
            pagesAbove.clear();
            page = 0;
            f = Folder.of(Folder.top(data.books), data.books);
        }
        out.addAll(f.folders());
        out.addAll(sorted(f.books));
        return out;
    }

    private List<Book> sorted(List<Book> in) {
        List<Book> out = new ArrayList<>(in);
        Collator order = Collator.getInstance();
        Collections.sort(out, (a, b) -> {
            int r = sort == 0 ? Long.compare(b.freshness(), a.freshness()) : sort == 2 ? order.compare(surname(a.author), surname(b.author)) : 0;
            return r != 0 ? r : order.compare(a.title, b.title);
        });
        return out;
    }

    private static String surname(String author) {
        String first = author.split("[,;&]")[0].trim();
        if (author.indexOf(',') > 0 && !first.contains(" ")) return first;
        return author.isEmpty() ? "\uffff" : first.substring(first.lastIndexOf(' ') + 1);
    }

    private void open(Book b) {
        if (opening != null) return;
        if (apps.koreader() == null) { say(R.string.no_koreader); return; }
        opening = b;
        view.invalidate();
        // Give the panel a moment to show "Opening…" before KOReader takes over the processor.
        ui.postDelayed(() -> { if (!apps.open(b)) failed(); else ui.postDelayed(this::notOpening, 15000); }, 60);
    }

    private void open(Apps.Entry e) {
        if (opening != null) return;
        opening = e;
        view.invalidate();
        ui.postDelayed(() -> {
            if (!apps.open(e)) { failed(); return; }
            if (e != apps.koreader()) ((App) getApplication()).floating.show();
            ui.postDelayed(this::notOpening, 15000);
        }, 60);
    }

    private void notOpening() { opening = null; view.invalidate(); }

    private void failed() { notOpening(); say(R.string.cannot_open); }

    private void say(int text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void systemScreen(String action) {
        try {
            startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            ((App) getApplication()).floating.show();
        } catch (RuntimeException e) {
            say(R.string.cannot_open);
        }
    }

    private boolean isDefaultHome() {
        ResolveInfo r = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return r != null && r.activityInfo.packageName.equals(getPackageName());
    }

    /** With no default left, Android asks which home screen to use. */
    private void chooseHome() {
        getPackageManager().clearPackagePreferredActivities(getPackageName());
        ResolveInfo r = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        boolean asks = r != null && r.activityInfo.name.contains("ResolverActivity");
        if (asks) startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        else systemScreen(Settings.ACTION_HOME_SETTINGS);
        view.invalidate();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode(), turn = Buttons.direction(e, getWindowManager().getDefaultDisplay().getRotation(), prefs);
        if (turn == 0) return super.dispatchKeyEvent(e);
        int action = Buttons.action(prefs, turn > 0 ? Buttons.NEXT : Buttons.PREVIOUS);
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            ui.removeCallbacks(holdSoon);
            ui.removeCallbacks(holdButton);
            pressed = 0;
            if (action == Buttons.NOTHING) { turn(turn); return true; }
            pressed = k;
            heldAction = action;
            ui.postDelayed(holdSoon, Buttons.HOLD_MS);
        } else if (e.getAction() == KeyEvent.ACTION_UP && pressed == k) {
            ui.removeCallbacks(holdSoon);
            ui.removeCallbacks(holdButton);
            pressed = 0;
            turn(turn);
        }
        return true;
    }

    private final Runnable holdButton = () -> {
        pressed = 0;
        if (heldAction == Buttons.HOME) { go(HOME); return; }
        menu = null;
        lightOpen = true;
        view.invalidate();
    };

    /** After a slow redraw the release may still be waiting; it gets its turn before the hold counts. */
    private final Runnable holdSoon = () -> ui.postDelayed(holdButton, 50);

    /** Home and the library read like one book: forward from Home opens page 1, back from page 1 returns. */
    private void turn(int by) {
        if (lightOpen || menu != null) { view.close(); return; }
        if (screen == HOME) { if (by > 0) go(LIBRARY); return; }
        if (page + by < 0) { if (screen == LIBRARY && !folderUp()) go(HOME); return; }
        if (page + by >= view.pages) return;
        page += by;
        view.clean();
        view.invalidate();
    }

    private String duration(long minutes) {
        if (minutes < 60) return getString(R.string.min, (int) Math.max(1, minutes));
        long h = minutes / 60, m = minutes % 60;
        return m == 0 || h >= 10 ? getString(R.string.hours_only, (int) h) : getString(R.string.hours, (int) h, (int) m);
    }

    /** One flat view: a page is drawn once and then stays still, which is what e-ink is good at. */
    @SuppressLint("ViewConstructor")
    private final class Screen extends Page {
        /** GC16 waveform (4) with the "don't merge" flag, as in KOReader's driver for these panels. */
        private static final int FULL_REFRESH = 0x80000004;
        private int turns;
        int pages = 1;

        Screen(Context c) { super(c, MainActivity.this.ink, light); setBackgroundColor(Ink.WHITE); }

        /**
         * Asks the e-ink panel for one full refresh, which removes ghosts of the last page.
         * Tolinos add a View.postInvalidateDelayed with a waveform argument; other Androids don't.
         */
        void clean() {
            if (!Apps.onTolino() || !prefs.getBoolean("clean", true)) return;
            if (screen != HOME && turns++ % 4 != 0) return;
            fullRefresh();
        }

        void fullRefresh() {
            if (!Apps.onTolino()) return;
            try {
                View.class.getMethod("postInvalidateDelayed", long.class, int.class, int.class, int.class, int.class, int.class)
                        .invoke(this, 0L, 0, 0, getWidth(), getHeight(), FULL_REFRESH);
            } catch (Exception ignored) { }
        }

        @Override void paint() {
            pages = 1;
            if (screen == HOME) home();
            else if (screen == LIBRARY) library();
            else if (screen == APPS) apps();
            else settings();
            if (lightOpen) lightPanel();
            if (menu instanceof Apps.Entry) appMenu((Apps.Entry) menu);
            else if (menu instanceof Book) bookMenu((Book) menu);
            else if (menu instanceof Folder) folderMenu((Folder) menu);
            else if (menu instanceof Marked) markedMenu((Marked) menu);
            else if (menu == SAVING) { sheet(84); sheetTitle(getString(R.string.saving), null, 84); }
        }

        @Override void turn(int by) { MainActivity.this.turn(by); }

        @Override void close() { menu = null; lightOpen = false; invalidate(); }

        // ---------- Home

        private void home() {
            topBar();
            float dock = H - 112;
            List<Book> recent = new ArrayList<>();
            if (data != null) for (Book b : data.books) if (b != data.current && b.state != Book.FINISHED) recent.add(b);
            Collections.sort(recent, (a, b) -> Long.compare(b.freshness(), a.freshness()));

            float shelfH = 176, shelf = dock - 30;
            float top = 104, heroH = Math.min(380, shelf - shelfH - 40 - top);
            if (data == null) {
                ink.font(Ink.REGULAR, 20).text(getString(R.string.scanning), M, top + 40, Ink.TEXT2);
            } else if (data.current != null) hero(data.current, top, heroH);
            else {
                boolean none = data.books.isEmpty();
                ink.font(Ink.TITLE, 40);
                float y = top + 60;
                for (String l : ink.wrap(getString(none ? R.string.empty_title : R.string.no_history_title), W, 2)) { ink.text(l, M, y, Ink.BLACK); y += 48; }
                ink.font(Ink.REGULAR, 21);
                for (String l : ink.wrap(getString(none ? R.string.empty_text : R.string.no_history_text), 440, 3)) { ink.text(l, M, y, Ink.TEXT2); y += 30; }
                button(none ? R.string.open_koreader : R.string.open_library, M, y + 16, 250, opening != null, x -> {
                    if (!none) go(LIBRARY); else if (apps.koreader() != null) open(apps.koreader()); else say(R.string.no_koreader);
                });
            }
            shelf(recent, shelf, shelfH);
            dock(dock);
        }

        private void topBar() {
            Date now = new Date();
            ink.font(Ink.TITLE, 38);
            String time = DateFormat.getTimeFormat(MainActivity.this).format(now);
            ink.text(time, M, 64, Ink.BLACK);
            float x = M + ink.width(time) + 16;
            String day = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), now).toString();
            ink.font(Ink.REGULAR, 18).text(ink.fit(day, 632 - M - 178 - x), x, 63, Ink.TEXT2);
            float r = 632 - M;
            ink.battery(r - 29, 45, battery, charging);
            ink.font(Ink.BOLD, 16).text(battery + "", r - 36, 58, Ink.BLACK, 1);
            WifiManager w = wifi();
            ink.icon(w.isWifiEnabled() ? "wifi" : "wifi_off", r - 90, 52, 26, Ink.BLACK);
            zone(r - 114, 20, 48, 64, z -> { w.setWifiEnabled(!w.isWifiEnabled()); });
            ink.icon("settings", r - 138, 52, 25, Ink.BLACK);
            if (updater.available()) ink.box(r - 129, 34, 12, 12, 6, Ink.BLACK, Ink.WHITE, 2);
            zone(r - 164, 20, 50, 64, z -> { go(SETTINGS); if (updater.available()) page = 1; });
        }

        private WifiManager wifi() { return (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE); }

        private void hero(Book b, float y, float h) {
            Bitmap art = covers.get(b, ink.px(h * .72f), ink.px(h));
            float[] s = ink.cover(b, art, covers.loading(), M, y, h * .72f, h);
            float x = M + s[0] + 30, w = 632 - M - x, ty = y + 32;
            float size = 36;
            ink.font(Ink.TITLE, size);
            // Long German compounds get smaller type instead of being chopped.
            for (String word : b.title.split(" ")) while (ink.width(word) > w && size > 22) ink.font(Ink.TITLE, size -= 1);
            List<String> title = ink.wrap(b.title, w, 4);
            for (String l : title) { ink.text(l, x, ty, Ink.BLACK); ty += size * 1.17f; }
            ink.font(Ink.REGULAR, 20);
            ty += 2;
            for (String l : ink.wrap(b.author, w, 2)) { if (!l.isEmpty()) ink.text(l, x, ty, Ink.TEXT2); ty += 26; }

            zone(M, y, W, h, z -> open(b), z -> { menu = b; invalidate(); });
            float by = y + h - 58, line = by - 22;
            ink.font(Ink.REGULAR, 18);
            if (data.minutesToday > 0) { ink.text(ink.fit(getString(R.string.read_today, duration(data.minutesToday)), w), x, line, Ink.TEXT2); line -= 26; }
            if (data.secondsLeft > 60) { ink.text(ink.fit(getString(R.string.time_left, duration(data.secondsLeft / 60)), w), x, line, Ink.TEXT2); line -= 26; }
            ink.font(Ink.BOLD, 20).text(getString(R.string.percent_read, b.percent()), x, line, Ink.BLACK);
            button(R.string.continue_reading, x, by, w, opening == b, z -> open(b));
            
        }

        private void button(int label, float x, float y, float w, boolean busy, Action a) {
            ink.box(x, y, w, 58, 10, busy ? Ink.WHITE : Ink.BLACK, Ink.BLACK, 2.5f);
            float size = 21;
            String s = getString(busy ? R.string.opening : label);
            ink.font(Ink.BOLD, size);
            while (ink.width(s) > w - 24 && size > 14) ink.font(Ink.BOLD, size -= 1);
            ink.text(s, x + w / 2, y + 36, busy ? Ink.BLACK : Ink.WHITE, .5f);
            zone(x, y, w, 58, a);
        }

        /** Other books stand on a shelf in their real proportions. */
        private void shelf(List<Book> books, float line, float h) {
            if (!books.isEmpty()) {
                int n = 4;
                float gap = 24, w = (W - gap * (n - 1)) / n;
                for (int i = 0; i < Math.min(n, books.size()); i++) {
                    Book b = books.get(i);
                    Bitmap art = covers.get(b, ink.px(w), ink.px(h));
                    float[] s = ink.coverSize(art, w, h);
                    float x = M + i * (w + gap);
                    ink.cover(b, art, covers.loading(), x, line - s[1], w, h);
                    if (opening == b) veil(x, line - s[1], s[0], s[1]);
                    zone(x, line - h, w, h + 10, z -> open(b), z -> { menu = b; invalidate(); });
                }
            }
            if (data != null && !data.books.isEmpty()) ink.rect(M - 10, line, W + 20, 5, Ink.BLACK);
        }

        private void veil(float x, float y, float w, float h) {
            ink.font(Ink.BOLD, 14);
            ink.rect(x, y + h / 2 - 16, w, 32, Ink.BLACK);
            ink.text(ink.fit(getString(R.string.opening), w - 4), x + w / 2, y + h / 2 + 5, Ink.WHITE, .5f);
        }

        private void dock(float y) {
            List<Apps.Entry> pins = apps.pinned();
            int n = 3 + pins.size();
            float w = 632f / n;
            dockItem(0, w, y, "library", null, getString(R.string.library), z -> go(LIBRARY));
            for (int i = 0; i < pins.size(); i++) {
                Apps.Entry e = pins.get(i);
                dockItem(1 + i, w, y, null, e, opening == e ? getString(R.string.opening) : e.label, z -> open(e));
            }
            dockItem(n - 2, w, y, "apps", null, getString(R.string.apps), z -> go(APPS));
            dockItem(n - 1, w, y, "light", null, getString(R.string.light), z -> { lightOpen = true; invalidate(); });
        }

        private void dockItem(int i, float w, float y, String icon, Apps.Entry e, String label, Action a) {
            float cx = w * (i + .5f);
            if (e == null) ink.icon(icon, cx, y + 40, 34, Ink.BLACK);
            else ink.bitmap(apps.icon(e, ink.px(42)), cx - 21, y + 19);
            ink.font(Ink.BOLD, 15).text(ink.fit(label, w - 8), cx, y + 84, Ink.BLACK, .5f);
            zone(w * i, y, w, 112, a, e == null ? null : z -> { menu = e; invalidate(); });
        }

        // ---------- Library

        private void header(String title) {
            ink.icon("back", M + 13, 53, 28, Ink.BLACK);
            zone(0, 16, 84, 76, z -> { if (!folderUp()) go(HOME); });
            ink.font(Ink.TITLE, 34).text(ink.fit(title, 340), M + 48, 65, Ink.BLACK);
        }

        private void library() {
            List<Object> items = shelfItems();
            header(folder == null ? getString(R.string.library) : folder.substring(folder.lastIndexOf('/') + 1));
            int[] sorts = {R.string.sort_recent, R.string.sort_title, R.string.sort_author};
            String sortName = getString(sorts[sort]);
            ink.font(Ink.BOLD, 17).text(sortName, 632 - M, 62, Ink.BLACK, 1);
            float sw = ink.width(sortName);
            ink.line(632 - M - sw, 69, 632 - M, 69, 1.5f, Ink.BLACK);
            zone(632 - M - sw - 20, 24, sw + 56, 64, z -> { sort = (sort + 1) % 3; prefs.edit().putInt("sort", sort).apply(); page = 0; invalidate(); });

            int[] names = {R.string.folders, R.string.all, R.string.reading, R.string.unread, R.string.finished};
            float x = M;
            for (int i = 0; i < names.length; i++) {
                int f = i;
                String s = getString(names[i]);
                ink.font(i == filter ? Ink.BOLD : Ink.REGULAR, 18.5f);
                float w = ink.width(s) + 30;
                if (i == filter) ink.box(x, 96, w, 40, 20, Ink.BLACK, 0, 0);
                ink.text(s, x + 15, 122.5f, i == filter ? Ink.WHITE : Ink.BLACK);
                zone(x, 88, w, 56, z -> {
                    filter = f;
                    page = 0;
                    folder = null;
                    pagesAbove.clear();
                    if (f <= ALL) prefs.edit().putInt("filter", f).apply();
                    invalidate();
                });
                x += w + 5;
            }

            float top = 156, bottom = H - 62, gap = 24, w = (W - gap * (COLUMNS - 1)) / COLUMNS, text = 46;
            int rows = Math.max(1, Math.round((bottom - top) / 206));
            float rowH = (bottom - top) / rows, h = rowH - text - 8;
            int per = rows * COLUMNS;
            pages = Math.max(1, (items.size() + per - 1) / per);
            page = Math.min(page, pages - 1);
            if (items.isEmpty()) ink.font(Ink.REGULAR, 21).text(getString(data == null ? R.string.scanning : R.string.nothing_here), M, top + 40, Ink.TEXT2);
            for (int i = 0; i < per && page * per + i < items.size(); i++) {
                float bx = M + i % COLUMNS * (w + gap), by = top + i / COLUMNS * rowH;
                if (items.get(page * per + i) instanceof Folder) {
                    Folder f = (Folder) items.get(page * per + i);
                    folderTile(f, bx, by, w, h);
                    zone(bx - gap / 2, by, w + gap, rowH, z -> openFolder(f.path), z -> { menu = f; invalidate(); });
                    continue;
                }
                Book b = (Book) items.get(page * per + i);
                Bitmap art = covers.get(b, ink.px(w), ink.px(h));
                float[] s = ink.coverSize(art, w, h);
                ink.cover(b, art, covers.loading(), bx, by + h - s[1], w, h);
                if (opening == b) veil(bx, by + h - s[1], s[0], s[1]);
                ink.font(Ink.BOLD, 15.5f).text(ink.fit(b.title, w), bx, by + h + 21, Ink.BLACK);
                String sub = b.state == Book.READING ? getString(R.string.percent, b.percent()) : b.author;
                ink.font(Ink.REGULAR, 14.5f).text(ink.fit(sub, w), bx, by + h + 40, Ink.TEXT2);
                zone(bx - gap / 2, by, w + gap, rowH, z -> open(b), z -> { menu = b; invalidate(); });
            }
            pager();
        }

        /** A folder with up to four of its covers peeking out. */
        private void folderTile(Folder f, float x, float y, float w, float h) {
            float tab = 12, gap = 6, cw = (w - 3 * gap - 6) / 2, ch = (h - tab - 3 * gap - 6) / 2;
            ink.box(x, y, w * .46f, tab + 12, 5, Ink.BLACK, 0, 0);
            ink.box(x, y + tab, w, h - tab, 5, Ink.WHITE, Ink.BLACK, 2.5f);
            List<Book> inside = f.newest(4);
            for (int i = 0; i < inside.size(); i++) {
                Book b = inside.get(i);
                Bitmap art = covers.get(b, ink.px(cw), ink.px(ch));
                float[] s = ink.coverSize(art, cw, ch);
                float cx = x + gap + 3 + i % 2 * (cw + gap) + (cw - s[0]) / 2, cy = y + tab + gap + 3 + i / 2 * (ch + gap);
                if (art != null) ink.bitmap(art, cx, cy);
                ink.box(cx, cy, s[0], s[1], 0, 0, Ink.BLACK, 1.2f);
            }
            ink.font(Ink.BOLD, 15.5f).text(ink.fit(f.name(), w), x, y + h + 21, Ink.BLACK);
            int n = f.all.size();
            ink.font(Ink.REGULAR, 14.5f).text(count(R.plurals.books, n), x, y + h + 40, Ink.TEXT2);
        }

        private void pager() {
            if (pages < 2) return;
            float y = H - 34;
            ink.font(Ink.BOLD, 18).text(getString(R.string.page_of, page + 1, pages), 316, y + 6, Ink.BLACK, .5f);
            if (page > 0) { ink.icon("prev", 316 - 100, y, 30, Ink.BLACK); zone(130, H - 66, 150, 66, z -> turn(-1)); }
            if (page < pages - 1) { ink.icon("next", 316 + 100, y, 30, Ink.BLACK); zone(352, H - 66, 150, 66, z -> turn(1)); }
        }

        // ---------- Apps

        private void apps() {
            header(getString(R.string.apps));
            List<Apps.Entry> list = apps.visible(showHidden);
            float top = 120, cell = W / 4, rowH = 142;
            int rows = Math.max(1, (int) ((H - 130 - top) / rowH)), per = rows * 4;
            pages = Math.max(1, (list.size() + per - 1) / per);
            page = Math.min(page, pages - 1);
            for (int i = 0; i < per && page * per + i < list.size(); i++) {
                Apps.Entry e = list.get(page * per + i);
                float x = M + i % 4 * cell, y = top + i / 4 * rowH;
                ink.bitmap(apps.icon(e, ink.px(72)), x + (cell - 72) / 2, y + 8);
                ink.font(Ink.BOLD, 16).text(ink.fit(opening == e ? getString(R.string.opening) : e.label, cell - 10), x + cell / 2, y + 108, Ink.BLACK, .5f);
                zone(x, y, cell, rowH, z -> open(e), z -> { menu = e; invalidate(); });
            }
            if (!showHidden && !apps.visible(true).isEmpty()) {
                ink.font(Ink.REGULAR, 17).text(getString(R.string.show_hidden), M, H - 88, Ink.TEXT2);
                zone(M, H - 116, 260, 48, z -> { showHidden = true; page = 0; invalidate(); });
            }
            pager();
        }

        // ---------- Menus

        private void sheetTitle(String title, String sub, float h) {
            float y = H - h;
            ink.font(Ink.TITLE, 26).text(ink.fit(title, W), M, y + 48, Ink.BLACK);
            if (sub != null && !sub.isEmpty()) ink.font(Ink.REGULAR, 18).text(ink.fit(sub, W), M, y + 74, Ink.TEXT2);
        }

        private void appMenu(Apps.Entry e) {
            boolean pinned = apps.pinned().contains(e), hidden = apps.visible(true).contains(e);
            sheet(266);
            float y = H - 266;
            sheetTitle(e.label, null, 266);
            row(getString(pinned ? R.string.unpin : R.string.pin), y + 74, z -> { apps.setPinned(e, !pinned); menu = null; });
            row(getString(hidden ? R.string.unhide : R.string.hide), y + 134, z -> { apps.setHidden(e, !hidden); if (apps.visible(true).isEmpty()) showHidden = false; menu = null; });
            row(getString(R.string.cancel), y + 194, z -> menu = null);
        }

        private void bookMenu(Book b) {
            boolean read = b.state == Book.FINISHED;
            float h = 292, y = H - h;
            sheet(h);
            sheetTitle(b.title, b.author, h);
            row(getString(R.string.open), y + 100, z -> { menu = null; open(b); });
            row(getString(read ? R.string.mark_unread : R.string.mark_read), y + 160, z -> mark(Collections.singletonList(b), !read, false));
            row(getString(R.string.cancel), y + 220, z -> menu = null);
        }

        /** One tap can change many books here, so each choice says how many. */
        private void folderMenu(Folder f) {
            List<Book> read = new ArrayList<>(), unread = new ArrayList<>();
            for (Book b : f.all) (b.state == Book.FINISHED ? read : unread).add(b);
            float h = 292 + (read.isEmpty() || unread.isEmpty() ? 0 : 60), y = H - h + 100;
            sheet(h);
            sheetTitle(f.name(), getString(R.string.read_of, read.size(), f.all.size()), h);
            row(getString(R.string.open), y, z -> { menu = null; openFolder(f.path); });
            if (!unread.isEmpty()) row(count(R.plurals.mark_read, unread.size()), y += 60, z -> mark(unread, true, true));
            if (!read.isEmpty()) row(count(R.plurals.mark_unread, read.size()), y += 60, z -> mark(read, false, true));
            row(getString(R.string.cancel), y + 60, z -> menu = null);
        }

        private void markedMenu(Marked m) {
            float h = 206, y = H - h;
            sheet(h);
            sheetTitle(count(m.read ? R.plurals.marked_read : R.plurals.marked_unread, m.changes.size()), null, h);
            row(getString(R.string.undo), y + 74, z -> undo(m));
            row(getString(R.string.done), y + 134, z -> menu = null);
        }

        // ---------- Settings

        private float sy;

        private void settings() {
            header(getString(R.string.settings));
            sy = 118;
            pages = 2;
            if (page == 0) {
                toggle(R.string.start_koreader, 0, "autostart", false);
                if (Buttons.hasSensor(MainActivity.this)) toggle(R.string.turn_screen, R.string.turn_screen_info, Buttons.TURN, true);
                hold(R.string.hold_next, Buttons.NEXT);
                hold(R.string.hold_previous, Buttons.PREVIOUS);
                toggle(R.string.floating, R.string.floating_info, "floating", true);
                link(R.string.back_button, R.string.back_info, BackService.running != null ? R.string.on : R.string.off, z -> systemScreen(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                if (Apps.onTolino()) toggle(R.string.clean_refresh, 0, "clean", true);
            } else {
                if (isDefaultHome()) link(R.string.undo_default, R.string.undo_default_info, 0, z -> chooseHome());
                else link(R.string.make_default, R.string.make_default_info, 0, z -> chooseHome());
                link(R.string.android_settings, 0, 0, z -> systemScreen(Settings.ACTION_SETTINGS));
                courier();
                toggle(R.string.updates, R.string.updates_info, "updates", true);
                update();
            }
            pager();
        }

        private void hold(int title, String button) {
            int[] names = {R.string.nothing, R.string.light, R.string.home};
            int now = Buttons.action(prefs, button);
            link(title, R.string.hold_info, names[now], z -> {
                prefs.edit().putInt(button, (now + 1) % names.length).apply();
                syncButtons();
                invalidate();
            });
        }

        private void courier() {
            String info = getString(R.string.courier_info);
            if (prefs.getBoolean(Courier.SETTING, true)) {
                if (Courier.connected != null) info = getString(R.string.courier_connected, Courier.connected);
                else if (Courier.account() == null) info = getString(R.string.courier_setup);
                else info = getString(R.string.courier_waiting);
            }
            toggle(R.string.courier, info, Courier.SETTING, true);
        }

        private void update() {
            int[] labels = {R.string.check_now, R.string.checking, R.string.up_to_date, 0, R.string.loading, R.string.update_failed, R.string.confirm_update};
            boolean ready = updater.state == Updater.AVAILABLE;
            String info = ready ? getString(R.string.install_version, updater.newName) : getString(labels[updater.state]);
            float y = sy;
            ink.font(Ink.BOLD, 20).text(getString(R.string.version, BuildConfig.VERSION_NAME), M, y + 38, Ink.BLACK);
            ink.font(ready ? Ink.BOLD : Ink.REGULAR, 17).text(ink.fit(info, W - 8), M, y + 62, ready ? Ink.BLACK : Ink.TEXT2);
            zone(0, y, 632, 88, z -> { if (updater.available() || updater.state == Updater.FAILED && updater.newName != null) updater.install(); else updater.check(true); });
        }

        private void toggle(int title, int info, String key, boolean fallback) { toggle(title, info == 0 ? null : getString(info), key, fallback); }

        private void toggle(int title, String info, String key, boolean fallback) {
            boolean on = prefs.getBoolean(key, fallback);
            float y = link(title, info, 0, z -> { prefs.edit().putBoolean(key, !on).apply();
                if (key.equals(Buttons.TURN)) { followSensor(); syncButtons(); }
                if (key.equals(Courier.SETTING)) Courier.start(MainActivity.this);
                invalidate();
            });
            float x = 632 - M - 58, cy = y + 32;
            ink.box(x, cy - 15, 58, 30, 15, on ? Ink.BLACK : Ink.WHITE, Ink.BLACK, 2.5f);
            ink.box(on ? x + 32 : x + 6, cy - 10, 20, 20, 10, on ? Ink.WHITE : Ink.BLACK, 0, 0);
        }

        private float link(int title, int info, int value, Action a) { return link(title, info == 0 ? null : getString(info), value, a); }

        private float link(int title, String info, int value, Action a) {
            float y = sy, ty = y + 38;
            ink.font(Ink.BOLD, 20).text(ink.fit(getString(title), W - 80), M, ty, Ink.BLACK);
            if (value != 0) ink.font(Ink.REGULAR, 19).text(getString(value), 632 - M, ty, Ink.TEXT2, 1);
            if (info != null) {
                ink.font(Ink.REGULAR, 17);
                for (String l : ink.wrap(info, W - 90, 2)) { ty += 24; ink.text(l, M, ty, Ink.TEXT2); }
            }
            sy = ty + 26;
            ink.rect(M, sy, W, 1.5f, Ink.GREY);
            zone(0, y, 632, sy - y, a);
            return y;
        }
    }
}
