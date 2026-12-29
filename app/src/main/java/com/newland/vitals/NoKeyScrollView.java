package com.newland.vitals;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;

/**
 * ScrollView that keeps normal finger touch scrolling enabled while
 * blocking physical DPAD UP/DOWN from scrolling the page.
 */
public class NoKeyScrollView extends ScrollView {

    public NoKeyScrollView(Context context) {
        super(context);
    }

    public NoKeyScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public NoKeyScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public boolean executeKeyEvent(KeyEvent event) {
        if (event != null) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                return false;
            }
        }
        return super.executeKeyEvent(event);
    }

    @Override
    public boolean arrowScroll(int direction) {
        if (direction == View.FOCUS_UP || direction == View.FOCUS_DOWN) {
            return false;
        }
        return super.arrowScroll(direction);
    }
}
