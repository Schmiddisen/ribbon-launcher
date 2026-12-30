package app.ribbon.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Covers, prepared once for e-ink: scaled to the exact size they are drawn at and dithered to the
 * panel's 16 greys, then kept on disk. Later visits only load a small finished picture.
 */
final class Covers {
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(10 << 20) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final Set<String> busy = new HashSet<>(), missing = new HashSet<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, "covers");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final File dir;
    private final Runnable changed;

    Covers(Context c, Runnable changed) {
        dir = new File(c.getCacheDir(), "covers");
        dir.mkdirs();
        this.changed = changed;
    }

    /** The finished cover, or null while it is being prepared or when the book has none. */
    Bitmap get(Book b, int maxW, int maxH) {
        String key = Integer.toHexString(b.path.hashCode()) + Long.toHexString(b.modified ^ b.size << 20) + "_" + maxW + "x" + maxH;
        Bitmap hit = memory.get(key);
        if (hit != null || missing.contains(key) || !busy.add(key)) return hit;
        worker.execute(() -> {
            Bitmap made = null;
            try {
                made = load(b, new File(dir, key), maxW, maxH);
            } catch (Throwable ignored) { }
            Bitmap done = made;
            ui.post(() -> {
                busy.remove(key);
                if (done == null) missing.add(key);
                else memory.put(key, done);
                // Wait for the whole batch: one redraw instead of a flicker per cover.
                if (busy.isEmpty()) changed.run();
            });
        });
        return null;
    }

    boolean loading() { return !busy.isEmpty(); }

    void trim() { memory.evictAll(); }

    private Bitmap load(Book b, File cached, int maxW, int maxH) throws Exception {
        File none = new File(cached + ".none");
        if (none.exists()) return null;
        if (cached.exists()) {
            Bitmap ready = BitmapFactory.decodeFile(cached.getPath());
            if (ready != null) return ready;
        }
        // Written first and removed on success: a file that crashes a decoder is tried only once.
        none.createNewFile();
        Bitmap raw = raw(b, maxW, maxH);
        if (raw == null || raw.getWidth() < 8 || raw.getHeight() < 8) return null;
        float s = Math.min(maxW / (float) raw.getWidth(), maxH / (float) raw.getHeight());
        int w = Math.max(1, Math.round(raw.getWidth() * s)), h = Math.max(1, Math.round(raw.getHeight() * s));
        Bitmap out = ink(raw, w, h);
        File tmp = new File(cached + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) { out.compress(Bitmap.CompressFormat.PNG, 100, o); }
        tmp.renameTo(cached);
        none.delete();
        return out;
    }

    private static Bitmap raw(Book b, int w, int h) throws Exception {
        switch (b.extension()) {
            case "epub":
                try (Epub e = new Epub(new File(b.path))) { return decode(e.coverBytes(), w, h); }
            case "cbz":
                try (ZipFile z = new ZipFile(b.path)) {
                    List<String> names = new ArrayList<>();
                    for (ZipEntry e : Collections.list(z.entries())) {
                        String n = e.getName().toLowerCase(java.util.Locale.ROOT);
                        if (n.matches(".*\\.(jpe?g|png|webp)") && !n.startsWith("__macosx")) names.add(e.getName());
                    }
                    if (names.isEmpty()) return null;
                    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                    return decode(Epub.bytes(z, z.getEntry(names.get(0)), 24 << 20), w, h);
                }
            case "pdf":
                try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(new File(b.path), ParcelFileDescriptor.MODE_READ_ONLY);
                     PdfRenderer r = new PdfRenderer(fd); PdfRenderer.Page p = r.openPage(0)) {
                    float s = Math.min(w / (float) p.getWidth(), h / (float) p.getHeight());
                    Bitmap out = Bitmap.createBitmap(Math.max(8, Math.round(p.getWidth() * s)), Math.max(8, Math.round(p.getHeight() * s)), Bitmap.Config.ARGB_8888);
                    out.eraseColor(Color.WHITE);
                    p.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return out;
                }
            default:
                return null;
        }
    }

    private static Bitmap decode(byte[] data, int w, int h) {
        if (data == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    /** Greyscale, stretched contrast, Floyd-Steinberg dither to the 16 greys e-ink can show. */
    static Bitmap ink(Bitmap src, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Color.WHITE);
        c.drawBitmap(src, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[w * h];
        out.getPixels(px, 0, w, 0, 0, w, h);
        int[] hist = new int[256];
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int g = (299 * (p >> 16 & 255) + 587 * (p >> 8 & 255) + 114 * (p & 255)) / 1000;
            px[i] = g;
            hist[g]++;
        }
        int lo = 0, hi = 255, cut = px.length / 100;
        for (int n = 0; lo < 90 && (n += hist[lo]) < cut; ) lo++;
        for (int n = 0; hi > 165 && (n += hist[hi]) < cut; ) hi--;
        float[] row = new float[w + 2], next = new float[w + 2];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float v = (px[y * w + x] - lo) * 255f / (hi - lo) + row[x + 1];
                int level = Math.max(0, Math.min(15, Math.round(v / 17f)));
                float err = Math.max(-40, Math.min(40, v - level * 17));
                row[x + 2] += err * 7 / 16;
                next[x] += err * 3 / 16;
                next[x + 1] += err * 5 / 16;
                next[x + 2] += err / 16;
                px[y * w + x] = 0xff000000 | level * 0x111111;
            }
            float[] t = row;
            row = next;
            next = t;
            java.util.Arrays.fill(next, 0);
        }
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }
}
