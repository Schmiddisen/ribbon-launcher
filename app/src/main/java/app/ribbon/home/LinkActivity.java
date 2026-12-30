package app.ribbon.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/**
 * Opens ribbon://light, the light panel on top of whatever is on screen, and ribbon://home.
 * KOReader calls these when a page button is held; other apps may use them too.
 */
public class LinkActivity extends Activity {
    private int pressed;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri link = getIntent().getData();
        if (link == null || !"light".equals(link.getHost())) {
            startActivity(home(this));
            finish();
            return;
        }
        Page panel = new Page(this, new Ink(this), new Light(this)) {
            @Override void paint() { lightPanel(); }
            @Override void turn(int by) { }
            @Override void close() { finish(); }
        };
        panel.setBackgroundColor(Color.TRANSPARENT);
        panel.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        setContentView(panel);
    }

    static Intent home(android.content.Context c) {
        return new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    /** The button that opened the panel is still down and repeating; only a new press closes the panel. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (!Buttons.isPageKey(e.getKeyCode())) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) pressed = e.getKeyCode();
        else if (e.getAction() == KeyEvent.ACTION_UP && pressed == e.getKeyCode()) finish();
        return true;
    }

    /** Leaving the app underneath takes the panel along. */
    @Override protected void onStop() {
        super.onStop();
        finish();
    }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }
}
