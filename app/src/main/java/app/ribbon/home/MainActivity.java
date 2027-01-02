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
    static final int HOME = 0, LIBRARY = 1, APPS = 2, SETTINGS = 3, START = 4, SEARCH = 5;
    private static final int COLUMNS = 4;
    /** Library views, in the order of their buttons. */
    private static final int FOLDERS = 0, ALL = 1, READING = 2, NEW = 3, FINISHED = 4;

    private SharedPreferences prefs;
    Apps apps;
    private Light light;
    private Library library;
    Covers covers;
    Updater updater;
    HomeStore store;
    StartPage start;
    StartSettings settings;
    private Search search;
    private Screen view;
    private Ink ink;
    private Home home;
    Library.Snapshot data;
    private String shown = "";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    int screen = HOME, page, battery = 100;
    boolean charging;
    private int filter, sort;
    private boolean lightOpen, showHidden, started, scanning;
    /** The page button that is down and may still become a hold, and what the hold would do. */
    private int pressed, heldAction;
    /** What the sheet at the bottom is about: an Apps.Entry, Book, Folder, Marked or SAVING. */
    Object menu;
    /** The block on the start page a held book stands in, or null. */
    String menuBlock;
    /** The block that is being changed on the start page, or null. */
    String editing;
    /** The mistake in home.json that was already read. */
    String hiddenProblem = "";
    private static final Object SAVING = new Object();
    Object opening;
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
        store = new HomeStore(this, apps.oldBar());
        home = store.home();
        view = new Screen(this);
        start = new StartPage(this, view);
        settings = new StartSettings(this, view);
        search = new Search(this, view);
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
        start.visits++;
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
        if (menu != null || editing != null) { menu = null; editing = null; view.invalidate(); }
        else if (screen == START) settings.back();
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
            if (Intent.ACTION_TIME_TICK.equals(i.getAction())) {
                if (data != null && data.days.today != Days.today()) refresh();
                if (screen != HOME || !start.clockChanged()) return;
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
            store.load();
            Home h = store.home();
            Json.Wrong wrong = store.problem();
            Library.Snapshot s = library.scan(h);
            String signature = s.signature() + (wrong == null ? "" : wrong.line + ":" + wrong.text);
            ui.post(() -> {
                scanning = false;
                Home now = store.home(); // may be newer than h, if it was changed on the screen in the meantime
                boolean same = now.toString().equals(home.toString());
                home = now;
                if (same && signature.equals(shown) && data != null) return;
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
     * Teaches KOReader the same button holds, and to save chapters if a server asks. It reads both when it starts, so one that waits in the
     * background is ended once it has had time to save. Remembered in case you leave before that.
     */
    private void syncButtons() {
        worker.execute(() -> {
            if (Buttons.sync(this, prefs) | Progress.sync(this, prefs)) prefs.edit().putBoolean("restart_koreader", true).apply();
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

    String count(int plural, int n) { return getResources().getQuantityString(plural, n, n); }

    /** The start page as it is on the screen. */
    Home home() { return home; }

    interface Edit { void to(Home h); }

    /** Changes the start page, in the file and on the screen. */
    void change(Edit e) {
        Home h = store.home().copy();
        e.to(h);
        if (!store.save(h)) say(R.string.cannot_save);
        changed();
    }

    void changed() {
        home = store.home();
        view.invalidate();
        // A block that was just switched on may need more than the last scan looked for. Once is enough after several taps.
        ui.removeCallbacks(rescan);
        ui.postDelayed(rescan, 800);
    }

    private final Runnable rescan = this::scan;

    void redraw() {
        view.clean();
        view.invalidate();
    }

    void edit(String block) {
        menu = null;
        editing = block;
        view.invalidate();
    }

    WifiManager wifi() { return (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE); }

    /** Does what a button or an entry of the bottom bar stands for; see {@link Home#ACTION_NAMES}. */
    void run(String action) {
        if (action.startsWith("folder:")) { openFolder(Library.folder(action.substring(7))); return; }
        switch (action) {
            case "library": go(LIBRARY); break;
            case "apps": go(APPS); break;
            case "light": lightOpen = true; view.invalidate(); break;
            case "search": search.query = ""; go(SEARCH); break;
            case "surprise": start.surprise(); break;
            case "wifi": wifi().setWifiEnabled(!wifi().isWifiEnabled()); break;
            case "night": night(); break;
            case "articles":
                if (data != null && data.articles != null) openFolder(data.articles); else say(R.string.no_articles_folder);
                break;
            case "settings": go(SETTINGS); if (updater.available()) page = 1; break;
            default:
                Apps.Entry e = start.entry(action);
                if (e != null) open(e); else say(action.equals("koreader") ? R.string.no_koreader : R.string.cannot_open);
        }
    }

    /** A dim, warm light, and back to what it was. */
    private void night() {
        String before = prefs.getString("before_night", null);
        boolean ok;
        if (before == null) {
            prefs.edit().putString("before_night", light.brightness() + " " + light.warmth()).apply();
            ok = light.setBrightness(Math.min(8, Math.max(1, light.brightness())));
            if (light.hasWarmth()) ok &= light.setWarmth(10);
        } else {
            prefs.edit().remove("before_night").apply();
            String[] v = before.split(" ");
            ok = light.setBrightness(Integer.parseInt(v[0]));
            if (light.hasWarmth()) ok &= light.setWarmth(Integer.parseInt(v[1]));
        }
        if (!ok) prefs.edit().remove("before_night").apply();
        say(!ok ? R.string.no_write : before == null ? R.string.night_on : R.string.night_off);
    }

    void go(int to) {
        editing = null;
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

    /** Null is the top folder. From another screen, back leads to the top folder first. */
    void openFolder(String path) {
        if (screen != LIBRARY) {
            go(LIBRARY);
            filter = FOLDERS;
        }
        if (path == null) { redraw(); return; }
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

    void open(Book b) {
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

    void say(int text) { say(getString(text)); }

    void say(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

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

    /** The start page and the library read like one book: forward from the last start page opens the library, back returns. */
    private void turn(int by) {
        if (lightOpen || menu != null) { view.close(); return; }
        if (page + by < 0) {
            if (screen != LIBRARY || folderUp()) return;
            go(HOME);
            page = Math.max(0, home().pages().size() - 1);
            return;
        }
        if (page + by >= view.pages) {
            if (screen == HOME && by > 0 && editing == null) go(LIBRARY);
            return;
        }
        page += by;
        view.clean();
        view.invalidate();
    }

    String duration(long minutes) {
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
            if (screen == HOME) start.draw();
            else if (screen == START) settings.draw();
            else if (screen == SEARCH) search.draw();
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

        @Override int page() { return page; }

        @Override void turn(int by) { MainActivity.this.turn(by); }

        @Override void close() { menu = null; lightOpen = false; invalidate(); }

        // ---------- Library

        private void header(String title) { header(title, z -> { if (!folderUp()) go(HOME); }); }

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
                    start.folder(f, bx, by, w, h);
                    zone(bx - gap / 2, by, w + gap, rowH, z -> openFolder(f.path), z -> { menu = f; invalidate(); });
                    continue;
                }
                Book b = (Book) items.get(page * per + i);
                Bitmap art = covers.get(b, ink.px(w), ink.px(h));
                float[] s = ink.coverSize(art, w, h);
                ink.cover(b, art, covers.loading(), bx, by + h - s[1], w, h);
                if (opening == b) start.veil(bx, by + h - s[1], s[0], s[1]);
                ink.font(Ink.BOLD, 15.5f).text(ink.fit(b.title, w), bx, by + h + 21, Ink.BLACK);
                String sub = b.state == Book.READING ? getString(R.string.percent, b.percent()) : b.author;
                ink.font(Ink.REGULAR, 14.5f).text(ink.fit(sub, w), bx, by + h + 40, Ink.TEXT2);
                zone(bx - gap / 2, by, w + gap, rowH, z -> open(b), z -> { menu = b; invalidate(); });
            }
            pager();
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
            String action = e.stockHome ? "tolino" : e == apps.koreader() ? "koreader" : Apps.action(e);
            boolean pinned = home().bar().contains(action), hidden = apps.visible(true).contains(e);
            sheet(266);
            float y = H - 266;
            sheetTitle(e.label, null, 266);
            row(getString(pinned ? R.string.unpin : R.string.pin), y + 74, z -> { pin(action, !pinned); menu = null; });
            row(getString(hidden ? R.string.unhide : R.string.hide), y + 134, z -> { apps.setHidden(e, !hidden); if (!hidden && pinned) pin(action, false); if (apps.visible(true).isEmpty()) showHidden = false; menu = null; });
            row(getString(R.string.cancel), y + 194, z -> menu = null);
        }

        /** New ones go before the last two, which usually are the apps and the light. */
        private void pin(String action, boolean on) {
            change(h -> {
                List<String> bar = h.bar();
                bar.remove(action);
                if (on && bar.size() >= StartPage.MOST_IN_BAR) { say(getString(R.string.most_items, StartPage.MOST_IN_BAR)); return; }
                if (on) bar.add(Math.max(0, bar.size() - 2), action);
                h.bar(bar);
            });
        }

        private void bookMenu(Book b) {
            boolean read = b.state == Book.FINISHED, block = screen == HOME && menuBlock != null;
            float h = block ? 352 : 292, y = H - h;
            sheet(h);
            sheetTitle(b.title, b.author, h);
            row(getString(R.string.open), y + 100, z -> { menu = null; open(b); });
            row(getString(read ? R.string.mark_unread : R.string.mark_read), y + 160, z -> mark(Collections.singletonList(b), !read, false));
            if (block) row(getString(R.string.change_block), y + 220, z -> edit(menuBlock));
            row(getString(R.string.cancel), y + h - 72, z -> menu = null);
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
                link(R.string.start_page, R.string.start_page_info, 0, z -> MainActivity.this.settings.open("blocks"));
                toggle(R.string.start_koreader, 0, "autostart", false);
                if (Buttons.hasSensor(MainActivity.this)) toggle(R.string.turn_screen, R.string.turn_screen_info, Buttons.TURN, true);
                hold(R.string.hold_next, Buttons.NEXT);
                hold(R.string.hold_previous, Buttons.PREVIOUS);
                toggle(R.string.floating, R.string.floating_info, "floating", true);
                link(R.string.back_button, R.string.back_info, BackService.running != null ? R.string.on : R.string.off, z -> systemScreen(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } else {
                if (Apps.onTolino()) toggle(R.string.clean_refresh, 0, "clean", true);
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
                if (key.equals(Courier.SETTING)) { Courier.start(MainActivity.this); syncButtons(); }
                invalidate();
            });
            knob(632 - M - 58, y + 32, on);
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
