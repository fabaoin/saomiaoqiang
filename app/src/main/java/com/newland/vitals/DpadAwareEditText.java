package com.newland.vitals;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * EditText that intercepts only physical DPAD keys (UP/DOWN/LEFT/RIGHT) before
 * the IME can swallow them, while explicitly passing digit/backspace/other keys through.
 */
public class DpadAwareEditText extends AppCompatEditText {

    public interface OnDpadKeyListener {
        void onDpadKey(int keyCode);
    }

    private OnDpadKeyListener dpadKeyListener;

    public DpadAwareEditText(Context context) {
        super(context);
    }

    public DpadAwareEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public DpadAwareEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setOnDpadKeyListener(OnDpadKeyListener listener) {
        this.dpadKeyListener = listener;
    }

    @Override
    public boolean onKeyPreIme(int keyCode, KeyEvent event) {
        // Explicitly allow digits, numpad digits, and backspace to pass straight through
        if (isDigitOrBackspace(keyCode)) {
            return super.onKeyPreIme(keyCode, event);
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && dpadKeyListener != null) {
                dpadKeyListener.onDpadKey(keyCode);
            }
            return true;
        }
        return super.onKeyPreIme(keyCode, event);
    }

    static boolean isDigitOrBackspace(int keyCode) {
        return (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9)
                || (keyCode >= KeyEvent.KEYCODE_NUMPAD_0 && keyCode <= KeyEvent.KEYCODE_NUMPAD_9)
                || keyCode == KeyEvent.KEYCODE_DEL
                || keyCode == KeyEvent.KEYCODE_FORWARD_DEL;
    }
}
