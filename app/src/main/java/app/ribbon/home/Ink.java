package app.ribbon.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import java.util.ArrayList;
import java.util.List;

/**
 * Drawing for e-ink. All sizes are in units of 1/632 of the screen width, so the layout is the
 * same whatever density the reader reports. Lines are pure black; there are no greys lighter
 * than the panel can show cleanly.
 */
final class Ink {
    static final int BLACK = 0xff000000, WHITE = 0xffffffff, TEXT2 = 0xff444444, GREY = 0xff888888, PALE = 0xffdddddd;
    static final int TITLE = 0, REGULAR = 1, BOLD = 2;
    private static Typeface[] faces;

    final float u;
    private Canvas c;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint();
    final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF r = new RectF();

    Ink(Context ctx) {
        DisplayMetrics m = new DisplayMetrics();
        ((android.view.WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        u = Math.min(m.widthPixels, m.heightPixels) / 632f;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        if (faces == null) faces = new Typeface[]{face(ctx, "title"), face(ctx, "text"), face(ctx, "bold")};
    }

    private static Typeface face(Context c, String n) { return Typeface.createFromAsset(c.getAssets(), "fonts/" + n + ".ttf"); }

    void begin(Canvas canvas) { c = canvas; }

    int px(float units) { return Math.round(units * u); }

    Ink font(int face, float size) {
        text.setTypeface(faces[face]);
        text.setTextSize(size * u);
        text.setFontFeatureSettings(face == TITLE ? "lnum" : "tnum");
        return this;
    }

    float width(String s) { return text.measureText(s) / u; }

    void text(String s, float x, float baseline, int color) { text(s, x, baseline, color, 0); }

    /** align: 0 left, .5 centre, 1 right. */
    void text(String s, float x, float baseline, int color, float align) {
        text.setColor(color);
        c.drawText(s, x * u - text.measureText(s) * align, baseline * u, text);
    }

    String fit(String s, float w) {
        if (width(s) <= w) return s;
        int n = text.breakText(s, true, Math.max(0, w * u - text.measureText("…")), null);
        return s.substring(0, n).trim() + "…";
    }

    List<String> wrap(String s, float w, int max) {
        List<String> out = new ArrayList<>();
        s = s.trim();
        while (!s.isEmpty()) {
            if (out.size() == max - 1 || width(s) <= w) { out.add(fit(s, w)); break; }
            int n = Math.max(1, text.breakText(s, true, w * u, null));
            int cut = s.lastIndexOf(' ', n);
            if (cut <= 0) cut = n;
            out.add(s.substring(0, cut).trim());
            s = s.substring(cut).trim();
        }
        return out;
    }

    void box(float x, float y, float w, float h, float radius, int fillColor, int strokeColor, float line) {
        float i = line / 2;
        r.set((x + i) * u, (y + i) * u, (x + w - i) * u, (y + h - i) * u);
        if (fillColor != 0) { fill.setColor(fillColor); c.drawRoundRect(r, radius * u, radius * u, fill); }
        if (line > 0) { pen(line, strokeColor); c.drawRoundRect(r, radius * u, radius * u, stroke); }
    }

    /** Edges land on whole pixels, so straight lines stay crisp. */
    void rect(float x, float y, float w, float h, int color) {
        fill.setColor(color);
        c.drawRect(Math.round(x * u), Math.round(y * u), Math.round((x + w) * u), Math.round((y + h) * u), fill);
    }

    void line(float x1, float y1, float x2, float y2, float w, int color) {
        pen(w, color);
        c.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, stroke);
    }

    /** Drawn one to one: scaling would destroy the dithering. */
    void bitmap(Bitmap b, float x, float y) { c.drawBitmap(b, Math.round(x * u), Math.round(y * u), image); }

    /** A cover's height in units, whether or not its picture is ready. */
    float[] coverSize(Bitmap b, float w, float h) { return b == null ? new float[]{Math.min(w, h * .7f), h} : new float[]{b.getWidth() / u, b.getHeight() / u}; }

    /** A cover with the bookmark ribbon: it hangs down as far as you have read. */
    float[] cover(Book book, Bitmap b, boolean loading, float x, float y, float w, float h) {
        float[] s = coverSize(b, w, h);
        if (b != null) bitmap(b, x, y);
        else {
            box(x, y, s[0], s[1], 0, WHITE, 0, 0);
            if (!loading) {
                rect(x, y, s[0] * .07f, s[1], BLACK);
                float pad = s[0] * .16f, size = Math.max(13, s[0] * .1f), ty = y + s[1] * .16f + size;
                font(TITLE, size);
                for (String l : wrap(book.title, s[0] - pad * 1.6f, 6)) { text(l, x + pad, ty, BLACK); ty += size * 1.25f; }
                font(REGULAR, Math.max(11, size * .7f));
                text(fit(book.author, s[0] - pad * 1.6f), x + pad, y + s[1] - s[0] * .1f, TEXT2);
            }
        }
        box(x, y, s[0], s[1], 0, 0, BLACK, 1.5f);
        if (book.state != Book.NEW) ribbon(x + s[0] * .76f, y - 1, s[0] * .13f, Math.max(s[0] * .16f, (s[1] + 2) * (book.state == Book.FINISHED ? 1 : book.percent() / 100f)));
        return s;
    }

    /** A hanging bookmark ribbon. */
    void ribbon(float x, float y, float w, float h) {
        Path p = new Path();
        p.moveTo(x * u, y * u);
        p.lineTo((x + w) * u, y * u);
        p.lineTo((x + w) * u, (y + h) * u);
        p.lineTo((x + w / 2) * u, (y + h - w * .5f) * u);
        p.lineTo(x * u, (y + h) * u);
        p.close();
        // White edge, so the ribbon stays visible on dark covers.
        pen(3.5f, WHITE);
        c.drawPath(p, stroke);
        fill.setColor(BLACK);
        c.drawPath(p, fill);
    }

    void dot(float x, float y, float radius, int color) {
        fill.setColor(color);
        c.drawCircle(x * u, y * u, radius * u, fill);
    }

    void dashes(float x1, float x2, float y, float w, int color) {
        for (float x = x1; x < x2; x += 11) line(x, y, Math.min(x + 6, x2), y, w, color);
    }

    /** The back of a book on a shelf. The title runs down it if there is room. */
    void spine(String title, float x, float bottom, float w, float h, boolean dark) {
        box(x, bottom - h, w, h + 4, 0, dark ? BLACK : WHITE, BLACK, 2.5f);
        if (title == null || w < 20) return;
        font(BOLD, Math.min(15, w * .5f));
        c.save();
        c.rotate(90, (x + w / 2) * u, (bottom - h / 2) * u);
        text(fit(title, h - 14), x + w / 2, bottom - h / 2 + text.getTextSize() / u * .35f, dark ? WHITE : BLACK, .5f);
        c.restore();
    }

    private void pen(float w, int color) {
        stroke.setStrokeWidth(w * u);
        stroke.setColor(color);
    }

    private void path(float... v) {
        Path p = new Path();
        p.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) p.lineTo(v[i], v[i + 1]);
        c.drawPath(p, stroke);
    }

    /** Icons on a 24-unit grid, centred on x/y. */
    void icon(String name, float x, float y, float size, int color) {
        c.save();
        c.translate(x * u, y * u);
        c.scale(size * u / 24, size * u / 24);
        c.translate(-12, -12);
        stroke.setColor(color);
        stroke.setStrokeWidth(2);
        fill.setColor(color);
        switch (name) {
            case "home":
                path(3, 11, 12, 3, 21, 11);
                path(5.5f, 9.5f, 5.5f, 20, 18.5f, 20, 18.5f, 9.5f);
                break;
            case "back":
                path(20, 12, 4, 12);
                path(11, 5, 4, 12, 11, 19);
                break;
            case "library":
                c.drawRect(3, 4, 8, 20, stroke);
                c.drawRect(8, 7, 13, 20, stroke);
                path(14.5f, 7.5f, 18, 6.5f, 21.5f, 19, 18, 20, 14.5f, 7.5f);
                break;
            case "apps":
                for (int i = 0; i < 4; i++) c.drawRect(4 + i % 2 * 10, 4 + i / 2 * 10, 10 + i % 2 * 10, 10 + i / 2 * 10, stroke);
                break;
            case "light":
                c.drawCircle(12, 12, 4.3f, stroke);
                for (int i = 0; i < 8; i++) { c.save(); c.rotate(i * 45, 12, 12); c.drawLine(12, 1.8f, 12, 4, stroke); c.restore(); }
                break;
            case "settings":
                float[] knob = {8, 16, 10};
                for (int i = 0; i < 3; i++) {
                    float ky = 5 + i * 7;
                    c.drawLine(3, ky, knob[i] - 2.5f, ky, stroke);
                    c.drawLine(knob[i] + 2.5f, ky, 21, ky, stroke);
                    c.drawCircle(knob[i], ky, 2.5f, stroke);
                }
                break;
            case "wifi":
            case "wifi_off":
                for (int i = 0; i < 2; i++) { float q = 6 + i * 6; r.set(12 - q, 19 - q, 12 + q, 19 + q); c.drawArc(r, 225, 90, false, stroke); }
                c.drawCircle(12, 18.5f, 1.8f, fill);
                if (name.equals("wifi_off")) {
                    stroke.setColor(WHITE); stroke.setStrokeWidth(6); c.drawLine(4, 4, 20, 21, stroke);
                    stroke.setColor(color); stroke.setStrokeWidth(2); c.drawLine(4, 4, 20, 21, stroke);
                }
                break;
            case "prev": path(15, 5, 8, 12, 15, 19); break;
            case "next": path(9, 5, 16, 12, 9, 19); break;
            case "minus": path(5, 12, 19, 12); break;
            case "plus": path(5, 12, 19, 12); path(12, 5, 12, 19); break;
            case "up": path(12, 20, 12, 4); path(5, 11, 12, 4, 19, 11); break;
            case "down": path(12, 4, 12, 20); path(5, 13, 12, 20, 19, 13); break;
            case "folder": path(3, 6, 10, 6, 12, 9, 21, 9, 21, 20, 3, 20, 3, 6); break;
            case "hide":
                r.set(2, 5, 22, 19);
                c.drawOval(r, stroke);
                c.drawCircle(12, 12, 2.5f, stroke);
                path(4, 21, 20, 3);
                break;
            case "search":
                c.drawCircle(10.5f, 10.5f, 6.5f, stroke);
                path(15.5f, 15.5f, 21, 21);
                break;
            case "surprise":
                path(3, 7, 7, 7, 17, 17, 21, 17);
                path(3, 17, 7, 17, 10, 14);
                path(14, 10, 17, 7, 21, 7);
                path(18.5f, 4.5f, 21, 7, 18.5f, 9.5f);
                path(18.5f, 14.5f, 21, 17, 18.5f, 19.5f);
                break;
            case "articles":
                path(4, 4, 17, 4, 17, 20, 4, 20, 4, 4);
                path(17, 9, 20, 9, 20, 20, 17, 20);
                path(7, 8, 14, 8);
                path(7, 12, 14, 12);
                path(7, 16, 11, 16);
                break;
            case "night": {
                Path moon = new Path(), bite = new Path();
                moon.addCircle(12, 12, 8.5f, Path.Direction.CW);
                bite.addCircle(16.5f, 8.5f, 7, Path.Direction.CW);
                moon.op(bite, Path.Op.DIFFERENCE);
                c.drawPath(moon, stroke);
                break;
            }
            default:
        }
        c.restore();
    }

    void battery(float x, float y, int percent, boolean charging) {
        box(x, y, 26, 14, 3, WHITE, BLACK, 2);
        rect(x + 26.5f, y + 4, 2.5f, 6, BLACK);
        rect(x + 4, y + 4, 18 * percent / 100f, 6, BLACK);
        if (charging) { c.save(); c.translate((x + 13) * u, (y + 7) * u); c.scale(u, u);
            Path p = new Path(); p.moveTo(2, -9); p.lineTo(-5, 1); p.lineTo(-.5f, 1); p.lineTo(-2, 9); p.lineTo(5, -1); p.lineTo(.5f, -1); p.close();
            stroke.setColor(WHITE); stroke.setStrokeWidth(3); c.drawPath(p, stroke); fill.setColor(BLACK); c.drawPath(p, fill); c.restore(); }
    }
}
