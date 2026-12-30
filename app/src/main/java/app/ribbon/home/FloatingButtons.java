package app.ribbon.home;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/** The Home (and optional Back) button shown over apps that were opened from Ribbon. */
final class FloatingButtons {
    private final Context c;
    private final WindowManager wm;
    private final SharedPreferences prefs;
    private Tab view;

    FloatingButtons(Context c) {
        this.c = c;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        prefs = c.getSharedPreferences("ribbon", Context.MODE_PRIVATE);
    }

    void show() {
        if (view != null || !prefs.getBoolean("floating", true)) return;
        Tab t = new Tab(c, BackService.running != null);
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(t.w, t.h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.RIGHT;
        p.y = prefs.getInt("tab_y", Math.round(c.getResources().getDisplayMetrics().heightPixels * .78f));
        try {
            wm.addView(t, p);
            view = t;
        } catch (RuntimeException ignored) {
            // The person took the overlay permission away; everything else still works.
        }
    }

    void hide() {
        if (view == null) return;
        try {
            wm.removeViewImmediate(view);
        } catch (RuntimeException ignored) { }
        view = null;
    }

    private void press(boolean back) {
        BackService s = BackService.running;
        if (back && s != null) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        else c.startActivity(new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @SuppressLint("ViewConstructor")
    private final class Tab extends View {
        private final Ink ink;
        private final boolean back;
        final int w, h;
        private float downY;
        private int startY;
        private boolean moved;

        Tab(Context c, boolean back) {
            super(c);
            this.back = back;
            ink = new Ink(c);
            w = Math.round(ink.u * 52);
            h = Math.round(ink.u * (back ? 112 : 60));
            setContentDescription(c.getString(R.string.home));
        }

        @Override protected void onDraw(Canvas k) {
            ink.begin(k);
            float hu = h / ink.u;
            ink.box(0, 1, 70, hu - 2, 14, Ink.WHITE, Ink.BLACK, 2.5f);
            ink.icon("home", 27, 30, 26, Ink.BLACK);
            if (back) {
                ink.line(12, 57, 44, 57, 1.5f, Ink.GREY);
                ink.icon("back", 27, 84, 26, Ink.BLACK);
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) getLayoutParams();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = e.getRawY();
                    startY = p.y;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getRawY() - downY) > ink.u * 14) moved = true;
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved) { // Jump once on release: following the finger would smear on e-ink.
                        int max = c.getResources().getDisplayMetrics().heightPixels - h;
                        p.y = Math.max(0, Math.min(max, startY + Math.round(e.getRawY() - downY)));
                        wm.updateViewLayout(this, p);
                        prefs.edit().putInt("tab_y", p.y).apply();
                    } else press(back && e.getY() > h / 2f);
                    return true;
                default:
                    return true;
            }
        }
    }
}
