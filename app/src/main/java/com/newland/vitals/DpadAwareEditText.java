package com.newland.vitals;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * EditText that intercepts DPAD UP/DOWN before the IME can swallow them
 * and forwards them to the Activity's focus navigation handler.
 */
public class DpadAwareEditText extends AppCompatEditText {

    public interface OnDpadVerticalListener {
        void onDpadVertical(int keyCode);
    }

    private OnDpadVerticalListener dpadVerticalListener;

    public DpadAwareEditText(Context context) {
        super(context);
    }

    public DpadAwareEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public DpadAwareEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setOnDpadVerticalListener(OnDpadVerticalListener listener) {
        this.dpadVerticalListener = listener;
    }

    @Override
    public boolean onKeyPreIme(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && dpadVerticalListener != null) {
                dpadVerticalListener.onDpadVertical(keyCode);
            }
            return true;
        }
        return super.onKeyPreIme(keyCode, event);
    }
}
