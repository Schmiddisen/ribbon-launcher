package app.ribbon.home;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Brings new books to the reader as soon as a server or phone has them (docs/PUSH.md). Also works while
 * KOReader is in front. Everything stops when the screen goes off, so a sleeping reader is left alone.
 */
public class Courier extends Service {
    static final String SETTING = "courier";
    /** Longest pause between attempts, in seconds: for the home server, and for a phone that may start sharing later. */
    private static final int SERVER_PAUSE = 120, GATEWAY_PAUSE = 60;
    private static final int MOST_LINKS = 6;

    /** Where KOReader's cloud storage keeps its books, and the password both sides know. */
    static final class Account {
        String host, password;
        File folder;
    }

    /** For the open settings and library pages; both on the main thread. */
    static Runnable changed;
    static String connected;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Object saving = new Object();
    private final Map<String, Link> links = new HashMap<>();
    private Received received;
    private Account account;
    private Progress progress;
    /** The sender that asked for progress, or null. */
    private volatile Sender reader;
    private boolean active;
    private int network;
    private DatagramSocket ear;
    private WifiManager.MulticastLock broadcasts;

    static void start(Context c) {
        SharedPreferences p = c.getSharedPreferences("ribbon", MODE_PRIVATE);
        try {
            if (p.getBoolean(SETTING, true)) c.startService(new Intent(c, Courier.class));
            else c.stopService(new Intent(c, Courier.class));
        } catch (IllegalStateException ignored) { } // newer Androids may refuse this just after the screen came on
    }

    /** The first WebDAV entry in KOReader's cloud storage that has a folder to sync to, or null. */
    static Account account() {
        File root = Environment.getExternalStorageDirectory();
        try {
            Map<?, ?> servers = Lua.sub(Lua.table(Sidecar.read(new File(root, "koreader/settings/cloudstorage.lua"), StandardCharsets.UTF_8)), "cs_servers");
            if (servers != null) for (Object o : servers.values()) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                String to = Lua.str(m, "sync_dest_folder"), address = Lua.str(m, "address");
                Account a = new Account();
                a.password = Lua.str(m, "password");
                if (!"webdav".equals(Lua.str(m, "type")) || to == null || to.isEmpty() || address == null || a.password == null || a.password.isEmpty()) continue;
                a.host = URI.create(address.trim()).getHost();
                a.folder = new File(to);
                if (a.host != null) return a;
            }
        } catch (IOException | IllegalArgumentException | StackOverflowError ignored) { }
        return null;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        received = new Received(new File(getFilesDir(), "received"));
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        registerReceiver(state, f);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        look();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        unregisterReceiver(state);
        rest();
        super.onDestroy();
    }

    private final BroadcastReceiver state = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                if (active && reader != null) goodnight(progress, reader);
                rest();
            } else look();
        }
    };

    /** Compares the situation with what is running. Called often, does nothing if nothing changed. */
    private void look() {
        NetworkInfo n = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
        boolean awake = ((PowerManager) getSystemService(POWER_SERVICE)).isInteractive();
        Account now = awake && n != null && n.isConnected() ? account() : null;
        if (now == null) { rest(); return; }
        int gateway = wifi().getDhcpInfo() == null ? 0 : wifi().getDhcpInfo().gateway;
        boolean same = active && gateway == network && now.host.equals(account.host) && now.password.equals(account.password) && now.folder.equals(account.folder);
        if (same) return;
        rest();
        active = true;
        account = now;
        progress = new Progress(this, now.folder);
        network = gateway;
        link(now.host, SERVER_PAUSE);
        if (gateway != 0) link((gateway & 255) + "." + (gateway >> 8 & 255) + "." + (gateway >> 16 & 255) + "." + (gateway >>> 24), GATEWAY_PAUSE);
        listen();
    }

    /** KOReader saves when the screen goes off. Stays up for 15 seconds more to report that. */
    private void goodnight(Progress p, Sender to) {
        PowerManager.WakeLock lock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ribbon:progress");
        lock.setReferenceCounted(false);
        lock.acquire(30_000);
        new Thread(() -> {
            try {
                for (int i = 0; i < 5; i++) {
                    Thread.sleep(3_000);
                    p.report(to); // does nothing until KOReader has saved
                }
            } catch (InterruptedException | IOException | JSONException | RuntimeException ignored) { // sent at the next wake-up instead
            } finally {
                lock.release();
            }
        }, "courier-goodnight").start();
    }

    private void rest() {
        active = false;
        reader = null;
        for (Link l : links.values()) l.end();
        links.clear();
        if (ear != null) ear.close();
        ear = null;
        if (broadcasts != null) broadcasts.release();
        broadcasts = null;
        show(null);
    }

    private WifiManager wifi() { return (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE); }

    private void link(String host, int pause) {
        Link old = links.get(host);
        if (old != null && old.isAlive()) { old.hurry(); return; }
        if (links.size() >= MOST_LINKS) return;
        Link l = new Link(account, host, pause);
        links.put(host, l);
        l.start();
    }

    /** Senders that announce themselves. A false announcement only leads to a failed proof. */
    private void listen() {
        try {
            DatagramSocket s = new DatagramSocket(null);
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(Sender.PORT));
            ear = s;
            broadcasts = wifi().createMulticastLock("ribbon");
            broadcasts.acquire();
            Thread t = new Thread(() -> {
                byte[] b = new byte[64];
                try {
                    while (true) {
                        DatagramPacket p = new DatagramPacket(b, b.length);
                        s.receive(p);
                        if (!new String(b, 0, p.getLength(), StandardCharsets.UTF_8).trim().equals("RIBBON1 " + Sender.PORT)) continue;
                        String from = p.getAddress().getHostAddress();
                        ui.post(() -> { if (ear == s) link(from, 0); });
                    }
                } catch (IOException ignored) { } // closed
            }, "courier-ear");
            t.setDaemon(true);
            t.start();
        } catch (IOException | RuntimeException ignored) { } // the server and the gateway still work
    }

    private void show(String host) {
        if (host == null ? connected == null : host.equals(connected)) return;
        connected = host;
        if (changed != null) changed.run();
    }

    /** One sender: holds the connection, fetches what is new, and tries again when it breaks. */
    private final class Link extends Thread {
        private final Account account;
        private final Sender sender;
        private final Progress progress;
        private final int longest;
        private volatile boolean over;
        private boolean hurried;
        private HttpURLConnection open;

        /** A longest pause of 0 means: give up after a few failures, because the sender will announce itself again. */
        Link(Account a, String host, int longest) {
            super("courier-" + host);
            setDaemon(true);
            account = a;
            progress = Courier.this.progress;
            sender = new Sender(host, Sender.PORT, a.password);
            this.longest = longest;
        }

        synchronized void hurry() {
            hurried = true;
            notifyAll();
        }

        void end() {
            over = true;
            hurry();
            HttpURLConnection h;
            synchronized (this) { h = open; }
            // Closing a connection may touch the network, which Android forbids on the main thread.
            if (h != null) new Thread(h::disconnect, "courier-end").start();
        }

        @Override public void run() {
            int failures = 0;
            while (!over) {
                boolean worked = false;
                try {
                    HttpURLConnection h = sender.waiting();
                    synchronized (this) { open = h; }
                    try (InputStream in = h.getInputStream()) {
                        ui.post(() -> { if (!over) show(sender.host); });
                        collect(); // after connecting, so nothing falls between the two
                        worked = true;
                        failures = 0;
                        int length = 0;
                        for (int c; !over && (c = in.read()) >= 0; ) {
                            if (c != '\n') { length++; continue; }
                            if (length > 0) collect(); else if (reader == sender) progress.report(sender);
                            length = 0;
                        }
                    } finally {
                        h.disconnect();
                    }
                } catch (IOException | JSONException | RuntimeException ignored) { }
                synchronized (this) { open = null; }
                ui.post(() -> { if (!over && sender.host.equals(connected)) show(null); });
                if (over || !worked && ++failures > 4 && longest == 0) return;
                pause(Math.min(longest == 0 ? 10 : longest, 2 << Math.min(failures, 8)));
            }
        }

        private synchronized void pause(int seconds) {
            try {
                if (!hurried) wait(seconds * 1000L);
            } catch (InterruptedException ignored) { }
            hurried = false;
        }

        private void collect() throws IOException, JSONException {
            JSONObject list = new JSONObject(sender.list());
            JSONArray files = list.getJSONArray("files");
            IOException failed = null;
            int fresh = 0;
            for (int i = 0; i < files.length() && !over; i++) {
                JSONObject f = files.getJSONObject(i);
                String name = f.getString("name");
                long size = f.getLong("size"), modified = f.optLong("modified");
                if (!Received.safe(name) || size <= 0) continue;
                try {
                    synchronized (saving) { // two senders may offer the same file at the same time
                        if (received.wants(new File(account.folder, name), size, modified)) {
                            save(name, size);
                            fresh++;
                        }
                        received.add(name, modified);
                    }
                    if (f.optBoolean("waiting")) sender.done(name);
                } catch (IOException e) {
                    failed = e; // one bad file must not hold up the others
                }
            }
            if (fresh > 0) ui.post(() -> { if (changed != null) changed.run(); });
            if (failed != null) throw failed;
            if (list.optBoolean("progress") && !over) {
                reader = sender;
                SharedPreferences p = getSharedPreferences("ribbon", MODE_PRIVATE);
                p.edit().putBoolean(Progress.WANTED, true).apply();
                if (Progress.sync(Courier.this, p)) p.edit().putBoolean("restart_koreader", true).apply(); // at the next visit to Ribbon
                progress.report(sender);
            }
        }

        private void save(String name, long size) throws IOException {
            if (!account.folder.isDirectory() && !account.folder.mkdirs()) throw new IOException("no folder");
            File part = new File(account.folder, ".courier.part");
            try {
                sender.file(name, size, part);
                if (!part.renameTo(new File(account.folder, name))) throw new IOException("cannot save");
            } finally {
                part.delete();
            }
        }
    }
}
