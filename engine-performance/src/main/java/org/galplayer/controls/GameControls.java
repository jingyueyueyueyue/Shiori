package org.galplayer.controls;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** One control surface for all hosts. Only the engine-specific page varies. */
public final class GameControls {
    private final FrameLayout root;
    private final FrameLayout overlay;
    private final ScrollView rail;
    private final LinearLayout main;
    private final LinearLayout extras;
    private final Runnable onDismiss;
    private final Colors colors;
    private boolean dismissed;

    static final class Colors {
        final int surface, row, text, primary, onPrimary;

        Colors(FrameLayout root) {
            int[] values = root.getContext() instanceof Activity activity
                    ? activity.getIntent().getIntArrayExtra("control_colors") : null;
            if (values == null || values.length != 5) {
                values = new int[]{0xff182427, 0xff263639, 0xffeaf3ee, 0xff9cddbd, 0xff172522};
            }
            surface = values[0];
            row = values[1];
            text = values[2];
            primary = values[3];
            onPrimary = values[4];
        }
    }

    public GameControls(FrameLayout root, Runnable onDismiss) {
        this.root = root;
        colors = new Colors(root);
        this.onDismiss = onDismiss;
        overlay = new FrameLayout(root.getContext());
        overlay.setBackgroundColor(0x99000000);
        overlay.setElevation(dp(32));
        overlay.setOnClickListener(v -> dismiss());
        rail = new ScrollView(root.getContext());
        rail.setFillViewport(true);
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(colors.surface);
        float corner = dp(22);
        surface.setCornerRadii(new float[]{corner, corner, 0, 0, 0, 0, corner, corner});
        rail.setBackground(surface);
        rail.setClipToOutline(true);
        rail.setClickable(true);
        overlay.addView(rail, new FrameLayout.LayoutParams(dp(336), -1, Gravity.RIGHT));
        main = page("游戏控制");
        extras = page("游戏功能");
        overlay.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.max(1, Math.min(dp(336), Math.round((r - l) * .86f)));
            if (rail.getLayoutParams().width != width) {
                rail.getLayoutParams().width = width;
                rail.requestLayout();
            }
        });
    }

    private int dp(int value) {
        return Math.round(value * root.getResources().getDisplayMetrics().density);
    }

    private LinearLayout page(String heading) {
        LinearLayout page = new LinearLayout(root.getContext());
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(16), dp(16), dp(20));
        TextView title = new TextView(root.getContext());
        title.setText(heading);
        title.setTextColor(colors.text);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(6), 0, 0, dp(6));
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        page.addView(title);
        return page;
    }

    static RippleDrawable background(int radius, int color, int ink) {
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(radius);
        fill.setColor(color);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xffffffff);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(0x40000000 | (ink & 0xffffff)), fill, mask);
    }

    private Button button(LinearLayout page, String label, Runnable action, boolean accent, boolean close) {
        Button button = new Button(root.getContext());
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15);
        int ink = accent ? colors.onPrimary : colors.text;
        button.setTextColor(ink);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setBackground(background(dp(14), accent ? colors.primary : colors.row, ink));
        button.setMinimumHeight(dp(52));
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
        button.setOnClickListener(v -> {
            if (dismissed || rail.getChildAt(0) != page) return;
            if (close) dismiss();
            action.run();
        });
        return button;
    }

    private void row(LinearLayout page, String label, Runnable action, boolean accent, boolean close) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        page.addView(button(page, label, action, accent, close), params);
    }

    private void pair(String first, Runnable left, String second, Runnable right) {
        LinearLayout group = new LinearLayout(root.getContext());
        group.setBaselineAligned(false);
        group.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            boolean stack = r - l < dp(260) || root.getResources().getConfiguration().fontScale > 1.3f;
            int orientation = stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
            if (group.getOrientation() == orientation) return;
            group.setOrientation(orientation);
            for (int i = 0; i < group.getChildCount(); i++) {
                group.getChildAt(i).setLayoutParams(cellLayout(stack, i));
            }
        });
        Button a = button(main, first, left, false, true);
        Button b = button(main, second, right, false, true);
        for (Button item : new Button[]{a, b}) {
            item.setGravity(Gravity.CENTER);
            item.setMinimumWidth(0);
            item.setPadding(dp(6), dp(8), dp(6), dp(8));
            group.addView(item, cellLayout(false, group.getChildCount()));
        }
        main.addView(group, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout.LayoutParams cellLayout(boolean stack, int index) {
        LinearLayout.LayoutParams params = stack
                ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(0, -2, 1f);
        params.topMargin = dp(8);
        if (!stack && index == 1) params.setMarginStart(dp(8));
        return params;
    }

    public void input(Runnable rightClick, IntConsumer key, GameKeyPad pad) {
        row(main, "继续游戏", this::dismiss, false, false);
        row(main, "游戏内返回（右键）", rightClick, true, true);
        row(main, "游戏功能  ›", () -> switchPage(extras), false, false);
        row(extras, "‹  返回游戏控制", () -> switchPage(main), false, false);
        pair("确认 · Enter", () -> key.accept(13), "取消 · Esc", () -> key.accept(27));
        pair("上一页 · PgUp", () -> key.accept(33), "下一页 · PgDn", () -> key.accept(34));
        pair(pad.isCtrlHeld() ? "松开 Ctrl" : "按住 Ctrl", pad::toggleCtrl,
                pad.isEnabled() ? "隐藏触屏按键" : "显示触屏按键", pad::toggle);
    }

    public void display(boolean monitor, Runnable toggleMonitor, boolean fullscreen,
                        Runnable toggleFullscreen, boolean statusHidden, Runnable toggleStatus) {
        pair(monitor ? "关闭性能监控" : "显示性能监控", toggleMonitor,
                fullscreen ? "退出全屏" : "沉浸全屏", toggleFullscreen);
        if (!fullscreen) row(main, statusHidden ? "显示状态栏" : "隐藏状态栏", toggleStatus, false, true);
    }

    public void extra(String label, Runnable callback) {
        row(extras, label, callback, false, true);
    }

    public void status(String label) {
        TextView info = new TextView(root.getContext());
        info.setText(label);
        info.setTextColor(colors.text);
        info.setTextSize(14);
        info.setPadding(dp(6), dp(8), dp(6), dp(8));
        extras.addView(info);
    }

    public void show(Runnable exit) {
        row(main, "退出当前游戏", exit, false, true);
        Button leave = (Button)main.getChildAt(main.getChildCount() - 1);
        leave.setTextColor(android.graphics.Color.luminance(colors.surface) > .5f ? 0xffa52c36 : 0xffffacae);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        switchPage(main);
        rail.setTranslationX(dp(336));
        rail.animate().translationX(0).setDuration(190).start();
    }

    private void switchPage(LinearLayout page) {
        rail.removeAllViews();
        rail.addView(page);
        rail.scrollTo(0, 0);
        if (Build.VERSION.SDK_INT >= 28) {
            rail.setAccessibilityPaneTitle(((TextView) page.getChildAt(0)).getText());
        }
        page.getChildAt(1).requestFocus();
    }

    /** Keep keyboard navigation inside the panel even if SDL still has touch focus. */
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP ||
                event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN ||
                event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_MUTE) return false;
        if (!overlay.hasFocus()) {
            View first = ((LinearLayout)rail.getChildAt(0)).getChildAt(1);
            first.setFocusableInTouchMode(true);
            first.requestFocus();
        }
        if (overlay.hasFocus()) ((Activity)root.getContext()).getWindow().superDispatchKeyEvent(event);
        return true;
    }

    public void back() {
        if (rail.getChildAt(0) == extras) switchPage(main);
        else dismiss();
    }

    public void dismiss() {
        if (dismissed) return;
        dismissed = true;
        // Restore the game input session before invoking any row's callback.
        root.removeView(overlay);
        onDismiss.run();
    }

    public static void applyBars(Activity activity, boolean fullscreen, boolean hideStatus) {
        boolean hideTop = fullscreen || hideStatus;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = activity.getWindow().getInsetsController();
            if (controller == null) return;
            if (hideTop) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.statusBars());
            } else controller.show(WindowInsets.Type.statusBars());
            if (fullscreen) controller.hide(WindowInsets.Type.navigationBars());
            else controller.show(WindowInsets.Type.navigationBars());
        } else {
            View decor = activity.getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            if (hideTop) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            if (fullscreen) flags |= View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
            decor.setSystemUiVisibility(flags);
        }
    }

    /** Android may deliver both DOWN and BUTTON_PRESS for one physical click. */
    public static final class SecondaryButton {
        private boolean pressed;
        private boolean consumeUp;

        public void reset() {
            pressed = false;
            consumeUp = false;
        }

        public boolean handle(MotionEvent event, Runnable toggle) {
            if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean consumed = consumeUp;
                reset();
                return consumed;
            }
            if (action == MotionEvent.ACTION_BUTTON_RELEASE && event.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                pressed = false;
                return true;
            }
            boolean touch = action == MotionEvent.ACTION_DOWN
                    && (event.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0;
            boolean button = action == MotionEvent.ACTION_BUTTON_PRESS
                    && event.getActionButton() == MotionEvent.BUTTON_SECONDARY;
            if (!button && !touch) return consumeUp && action == MotionEvent.ACTION_MOVE;
            if (touch) consumeUp = true;
            if (!pressed) {
                pressed = true;
                toggle.run();
            }
            return true;
        }
    }
}
