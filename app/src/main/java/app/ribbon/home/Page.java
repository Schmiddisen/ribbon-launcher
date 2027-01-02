package app.ribbon.home;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** A page that is drawn in one go and remembers which areas can be tapped or held. All sizes are {@link Ink} units. */
abstract class Page extends View {
    interface Action { void run(float x); }

    interface Setter { boolean to(int value); }

    private static final class Zone {
        final float x, y, w, h;
        final Action tap, hold;
        Zone(float x, float y, float w, float h, Action tap, Action hold) { this.x = x; this.y = y; this.w = w; this.h = h; this.tap = tap; this.hold = hold; }
        boolean has(float px, float py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    /** Margin and content width. */
    static final float M = 36, W = 632 - 2 * M;
    final Ink ink;
    private final Light light;
    private final List<Zone> zones = new ArrayList<>();
    /** Height of the page. */
    float H;
    /** How many pages there are to turn. */
    int pages = 1;
    private float downX, downY;
    private boolean held, down;
    private final Runnable hold = () -> {
        held = true;
        Zone z = at(downX, downY);
        if (z != null && z.hold != null) z.hold.run(downX);
    };

    Page(Context c, Ink ink, Light light) {
        super(c);
        this.ink = ink;
        this.light = light;
    }

    abstract void paint();

    /** Next page (1) or previous page (-1). */
    abstract void turn(int by);

    /** Closes the sheet at the bottom. */
    abstract void close();

    @Override protected void onDraw(Canvas c) {
        zones.clear();
        H = getHeight() / ink.u;
        ink.begin(c);
        paint();
    }

    final void zone(float x, float y, float w, float h, Action tap) { zone(x, y, w, h, tap, null); }

    final void zone(float x, float y, float w, float h, Action tap, Action hold) { zones.add(new Zone(x, y, w, h, tap, hold)); }

    final void clear() { zones.clear(); }

    final void back(Action a) { zone(0, 16, 84, 76, a); }

    final void header(String title, Action onBack) {
        ink.icon("back", M + 13, 53, 28, Ink.BLACK);
        back(onBack);
        ink.font(Ink.TITLE, 34).text(ink.fit(title, 380), M + 48, 65, Ink.BLACK);
    }

    /** The open one of these pages, counted from 0. */
    int page() { return 0; }

    final void pager() {
        if (pages < 2) return;
        float y = H - 34;
        ink.font(Ink.BOLD, 18).text(getContext().getString(R.string.page_of, page() + 1, pages), 316, y + 6, Ink.BLACK, .5f);
        if (page() > 0) { ink.icon("prev", 316 - 100, y, 30, Ink.BLACK); zone(130, H - 66, 150, 66, z -> turn(-1)); }
        if (page() < pages - 1) { ink.icon("next", 316 + 100, y, 30, Ink.BLACK); zone(352, H - 66, 150, 66, z -> turn(1)); }
    }

    /** Underlined text that can be tapped, ending at x. */
    final void link(String s, float x, float baseline, Action a) { link(s, x, baseline, 1, a); }

    final void link(String s, float x, float baseline, float align, Action a) {
        ink.font(Ink.REGULAR, align == 0 ? 16 : 18).text(s, x, baseline, Ink.BLACK, align);
        float w = ink.width(s), left = x - w * align;
        ink.line(left, baseline + 6, left + w, baseline + 6, 1.5f, Ink.BLACK);
        zone(left - 10, baseline - 36, w + 20, 58, a);
    }

    /** A switch, centred on y. */
    final void knob(float x, float y, boolean on) {
        ink.box(x, y - 15, 58, 30, 15, on ? Ink.BLACK : Ink.WHITE, Ink.BLACK, 2.5f);
        ink.box(on ? x + 32 : x + 6, y - 10, 20, 20, 10, on ? Ink.WHITE : Ink.BLACK, 0, 0);
    }

    /** A panel at the bottom; touching the page above it closes it. */
    final void sheet(float h) {
        zones.clear();
        zone(0, 0, 632, H, z -> close());
        ink.rect(0, H - h, 632, h, Ink.WHITE);
        ink.rect(0, H - h, 632, 4, Ink.BLACK);
        zone(0, H - h, 632, h, z -> { });
    }

    final void row(String s, float y, Action a) {
        ink.rect(M, y, W, 1.5f, Ink.GREY);
        ink.font(Ink.BOLD, 20).text(s, M, y + 38, Ink.BLACK);
        zone(0, y, 632, 60, z -> { a.run(z); invalidate(); });
    }

    // ---------- Light

    final void lightPanel() {
        boolean warm = light.hasWarmth();
        float h = warm ? 300 : 206, y = H - h;
        sheet(h);
        int b = light.brightness();
        slider(R.string.brightness, y + 26, b, 100, b <= 10 ? 1 : 5, light::setBrightness);
        if (warm) slider(R.string.warmth, y + 120, light.warmth(), 10, 1, light::setWarmth);
        ink.font(Ink.BOLD, 20).text(getContext().getString(R.string.done), 632 - M, H - 30, Ink.BLACK, 1);
        zone(632 - 160, H - 66, 160, 66, z -> close());
    }

    private void slider(int name, float y, int value, int max, int step, Setter set) {
        ink.font(Ink.BOLD, 19).text(getContext().getString(name), M, y + 18, Ink.BLACK);
        ink.text("" + value, 632 - M, y + 18, Ink.BLACK, 1);
        float x = M + 56, w = W - 112, cy = y + 54;
        ink.icon("minus", M + 14, cy, 30, Ink.BLACK);
        ink.icon("plus", 632 - M - 14, cy, 30, Ink.BLACK);
        ink.box(x, cy - 13, w, 26, 13, Ink.WHITE, Ink.BLACK, 2.5f);
        if (value > 0) ink.box(x, cy - 13, Math.max(26, w * value / max), 26, 13, Ink.BLACK, 0, 0);
        Action to = v -> {
            if (!set.to(Math.max(0, Math.min(max, Math.round(v))))) Toast.makeText(getContext(), R.string.no_write, Toast.LENGTH_LONG).show();
            invalidate(0, ink.px(y), getWidth(), ink.px(y + 90));
        };
        zone(0, cy - 34, x - 6, 68, z -> to.run(value - step));
        zone(x + w + 6, cy - 34, 632 - x - w, 68, z -> to.run(value + (value < 10 && max > 10 ? 1 : step)));
        zone(x - 6, cy - 34, w + 12, 68, z -> to.run((z - x) / w * max));
    }

    // ---------- Touch

    private Zone at(float x, float y) {
        for (int i = zones.size() - 1; i >= 0; i--) if (zones.get(i).has(x, y)) return zones.get(i);
        return null;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() / ink.u, y = e.getY() / ink.u;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                held = false;
                down = true;
                Zone z = at(x, y);
                if (z != null && z.hold != null) postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(x - downX, y - downY) > 14) removeCallbacks(hold);
                break;
            case MotionEvent.ACTION_UP:
                removeCallbacks(hold);
                if (!down || held) break;
                down = false;
                float dx = x - downX, dy = y - downY;
                if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5f) turn(dx < 0 ? 1 : -1);
                else if (Math.hypot(dx, dy) <= 24) {
                    Zone t = at(downX, downY);
                    if (t != null) t.tap.run(downX);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                down = false;
                removeCallbacks(hold);
                break;
            default:
        }
        return true;
    }
}
