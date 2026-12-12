package org.galplayer.controls;

import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.function.Consumer;

/** Touch keys have independent pointer lifetimes. The Ctrl latch is a separate owner. */
public final class GameKeyPad {
    public interface Sink {
        boolean send(int key, boolean down, boolean cancelled, long downTime);
    }

    private final FrameLayout root;
    private final Sink sink;
    private final Consumer<Boolean> preference;
    private final boolean psp;
    private final GameControls.Colors colors;
    private final ArrayList<TouchKey> keys = new ArrayList<>();
    private LinearLayout panel;
    private boolean enabled;
    private boolean active;
    private boolean ctrlHeld;
    private long ctrlDownTime;

    public GameKeyPad(FrameLayout root, Sink sink, boolean psp, boolean enabled, Consumer<Boolean> preference) {
        this.root = root;
        this.colors = new GameControls.Colors(root);
        this.sink = sink;
        this.psp = psp;
        this.enabled = enabled;
        this.preference = preference;
    }

    public boolean isEnabled() { return enabled; }
    public boolean isCtrlHeld() { return ctrlHeld; }

    public void toggleCtrl() {
        if (ctrlHeld) {
            sink.send(KeyEvent.KEYCODE_CTRL_LEFT, false, false, ctrlDownTime);
            ctrlHeld = false;
        } else if (active) {
            ctrlDownTime = SystemClock.uptimeMillis();
            ctrlHeld = sink.send(KeyEvent.KEYCODE_CTRL_LEFT, true, false, ctrlDownTime);
        }
    }

    public void releasePointers() {
        for (TouchKey key : keys) key.release(true);
    }

    public void releaseAll() {
        releasePointers();
        if (ctrlHeld) toggleCtrl();
    }

    public void toggle() {
        enabled = !enabled;
        preference.accept(enabled);
        setActive(active);
    }

    public void setActive(boolean active) {
        this.active = active;
        if (!active) releaseAll();
        if (!enabled) releasePointers();
        if (enabled && active && panel == null) buildPanel();
        if (panel != null) panel.setVisibility(enabled && active ? View.VISIBLE : View.GONE);
    }

    private int dp(int value) {
        return Math.round(value * root.getResources().getDisplayMetrics().density);
    }

    private void buildPanel() {
        panel = new LinearLayout(root.getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setMotionEventSplittingEnabled(true);
        panel.setPadding(dp(4), dp(4), dp(4), dp(4));
        panel.setElevation(dp(8));
        panel.setBackgroundColor(colors.surface);
        LinearLayout header = row();
        button(header, "收起触屏按键").setOnClickListener(view -> toggle());
        LinearLayout top = row();
        add(top, "↑", KeyEvent.KEYCODE_DPAD_UP);
        add(top, "回车", KeyEvent.KEYCODE_ENTER);
        add(top, "空格", KeyEvent.KEYCODE_SPACE);
        add(top, "Ctrl", KeyEvent.KEYCODE_CTRL_LEFT);
        LinearLayout bottom = row();
        add(bottom, "←", KeyEvent.KEYCODE_DPAD_LEFT);
        add(bottom, "↓", KeyEvent.KEYCODE_DPAD_DOWN);
        add(bottom, "→", KeyEvent.KEYCODE_DPAD_RIGHT);
        add(bottom, "Shift", KeyEvent.KEYCODE_SHIFT_LEFT);
        if (psp) {
            LinearLayout shoulders = row();
            add(shoulders, "L", KeyEvent.KEYCODE_Q);
            add(shoulders, "R", KeyEvent.KEYCODE_W);
            add(shoulders, "△", KeyEvent.KEYCODE_S);
            add(shoulders, "□", KeyEvent.KEYCODE_A);
            LinearLayout system = row();
            add(system, "○", KeyEvent.KEYCODE_Z);
            add(system, "×", KeyEvent.KEYCODE_X);
            add(system, "START", KeyEvent.KEYCODE_TAB);
            add(system, "SELECT", KeyEvent.KEYCODE_DEL);
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(336), -2, Gravity.LEFT | Gravity.BOTTOM);
        params.setMargins(dp(8), dp(8), dp(8), dp(8));
        root.addView(panel, params);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> fit());
        fit();
    }

    private void fit() {
        if (root.getWidth() == 0) return;
        int available = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight() - dp(16);
        int width = Math.max(1, Math.min(dp(336), available));
        if (panel.getLayoutParams().width != width) {
            panel.getLayoutParams().width = width;
            panel.requestLayout();
        }
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(root.getContext());
        row.setMotionEventSplittingEnabled(true);
        panel.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private Button button(LinearLayout row, String label) {
        Button button = new Button(root.getContext());
        button.setText(label);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setTextColor(colors.text);
        button.setBackground(GameControls.background(dp(10), colors.row, colors.text));
        button.setMinimumHeight(dp(48));
        button.setMinimumWidth(0);
        button.setPadding(0, dp(4), 0, dp(4));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        row.addView(button, params);
        return button;
    }

    private void add(LinearLayout row, String label, int code) {
        Button button = button(row, label);
        TouchKey key = new TouchKey(button, code);
        keys.add(key);
        button.setOnTouchListener(key);
        button.setOnClickListener(v -> {
            if (key.pointer != -1 || !active || !enabled) return;
            long time = SystemClock.uptimeMillis();
            if (code == KeyEvent.KEYCODE_CTRL_LEFT && ctrlHeld) return;
            if (sink.send(code, true, false, time)) sink.send(code, false, false, time);
        });
    }

    private final class TouchKey implements View.OnTouchListener {
        final Button button;
        final int code;
        int pointer = -1;
        long downTime;

        TouchKey(Button button, int code) {
            this.button = button;
            this.code = code;
        }

        void release(boolean cancelled) {
            if (pointer == -1) return;
            pointer = -1;
            button.setPressed(false);
            sink.send(code, false, cancelled, downTime);
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    release(true);
                    if (!active || !enabled || (code == KeyEvent.KEYCODE_CTRL_LEFT && ctrlHeld)) break;
                    downTime = event.getDownTime();
                    if (sink.send(code, true, false, downTime)) {
                        pointer = event.getPointerId(0);
                        button.setPressed(true);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    int i = event.findPointerIndex(pointer);
                    if (i < 0 || event.getX(i) < 0 || event.getY(i) < 0
                            || event.getX(i) >= view.getWidth() || event.getY(i) >= view.getHeight()) release(true);
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_UP:
                    if (event.getPointerId(event.getActionIndex()) == pointer) release(false);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    release(true);
                    break;
            }
            return true;
        }
    }
}
