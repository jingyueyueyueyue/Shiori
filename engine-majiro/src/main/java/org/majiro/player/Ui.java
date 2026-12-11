package org.majiro.player;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/* JADX INFO: loaded from: classes.dex */
final class Ui {

    static final class Colors {
        final int accent;
        final int accentSoft;
        final int alternate;
        final int background;
        final int ink;
        final int muted;
        final int onAccent;
        final int outline;
        final int ripple;
        final int surface;

        Colors(boolean z) {
            this.background = z ? -15722989 : -657421;
            this.surface = z ? -15130082 : -1;
            this.alternate = z ? -14537176 : -1182995;
            this.ink = z ? -1182481 : -15194850;
            this.muted = z ? -5786196 : -9930899;
            this.accent = z ? -7220555 : -14521516;
            this.onAccent = z ? -15715546 : -1;
            this.accentSoft = z ? -14270925 : -1839129;
            this.outline = z ? -13285827 : -2300450;
            this.ripple = z ? 848417461 : 606235476;
        }
    }

    /**
     * Shared geometry for every in-game action row.
     *
     * The drawer rows and the right-click entry used to be built by different
     * helpers with different padding, corner radius and gravity, so the same
     * visual role drifted between engines and screen sizes. Keeping the values
     * here means a row is the same height and shape everywhere.
     */
    static final float ROW_RADIUS = 14f;
    static final float ROW_MIN_HEIGHT = 52f;
    static final float ROW_PADDING_H = 18f;
    static final float ROW_PADDING_V = 12f;
    static final float ROW_TEXT_SIZE = 15f;

    /**
     * Shared geometry for the in-game entry button.
     *
     * Majiro and CatSystem2 both expose one small button on the right edge, so
     * both build it from these numbers: the same 48dp touch target, the same
     * fully rounded silhouette, the same hairline and shadow. Only the glyph
     * differs, because the two engines open different menus.
     */
    static final float ENTRY_SIZE = 48f;
    static final float ENTRY_RADIUS = 24f;
    static final float ENTRY_ICON_SIZE = 20f;
    static final float ENTRY_ELEVATION = 6f;
    static final float ENTRY_MARGIN = 8f;
    static final float ENTRY_STROKE = 1f;

    /** Rail slide-in duration; short enough to feel immediate, long enough to read. */
    static final long RAIL_ANIM_MS = 220L;
    /** Dimmed backdrop fades a little faster than the rail travels. */
    static final long RAIL_SCRIM_MS = 160L;

    private Ui() {
    }

    static int dp(Context context, float f) {
        return (int) ((f * context.getResources().getDisplayMetrics().density) + 0.5f);
    }

    static Colors colors(Context context) {
        return new Colors(AppearanceSettings.isDark(context));
    }

    static GradientDrawable shape(Context context, int i, float f) {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(i);
        gradientDrawable.setCornerRadius(dp(context, f));
        return gradientDrawable;
    }

    static GradientDrawable outlined(Context context, Colors colors, int i, float f) {
        GradientDrawable gradientDrawableShape = shape(context, i, f);
        gradientDrawableShape.setStroke(dp(context, 1.0f), colors.outline);
        return gradientDrawableShape;
    }

    static RippleDrawable ripple(Context context, Colors colors, int i, float f, boolean z) {
        return new RippleDrawable(ColorStateList.valueOf(colors.ripple), z ? outlined(context, colors, i, f) : shape(context, i, f), shape(context, -1, f));
    }

    static TextView text(Context context, String str, float f, int i, boolean z) {
        TextView textView = new TextView(context);
        textView.setText(str);
        textView.setTextSize(f);
        textView.setTextColor(i);
        textView.setFontFeatureSettings("kern");
        textView.setLineSpacing(0.0f, 1.08f);
        if (z) {
            textView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return textView;
    }

    static TextView button(Context context, String str, Colors colors, boolean z) {
        TextView textViewText = text(context, str, 14.0f, z ? colors.onAccent : colors.accent, true);
        textViewText.setGravity(17);
        textViewText.setMinHeight(dp(context, 48.0f));
        textViewText.setMinWidth(dp(context, 48.0f));
        textViewText.setPadding(dp(context, 18.0f), dp(context, 10.0f), dp(context, 18.0f), dp(context, 10.0f));
        textViewText.setBackground(ripple(context, colors, z ? colors.accent : colors.surface, 18.0f, !z));
        textViewText.setFocusable(true);
        return textViewText;
    }

    /**
     * A full-width action row for the in-game drawer.
     *
     * Every row — including the right-click entry — shares one geometry, so
     * the list reads as a single column instead of a pile of differently sized
     * buttons. Emphasized rows use the accent fill for the one action that
     * matters most in game; regular rows stay quiet with a hairline outline.
     *
     * Labels are capped at two lines with an ellipsis so a long label cannot
     * stretch a row to an unpredictable height on a narrow screen.
     */
    static TextView actionRow(Context context, String label, Colors colors, boolean emphasized) {
        TextView row = text(context, label, ROW_TEXT_SIZE,
            emphasized ? colors.onAccent : colors.ink, true);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(context, ROW_MIN_HEIGHT));
        row.setMinWidth(dp(context, ROW_MIN_HEIGHT));
        row.setPadding(dp(context, ROW_PADDING_H), dp(context, ROW_PADDING_V),
            dp(context, ROW_PADDING_H), dp(context, ROW_PADDING_V));
        row.setMaxLines(2);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setBackground(actionBackground(context, colors, emphasized));
        row.setFocusable(true);
        return row;
    }

    /**
     * Ripple background for an action row.
     *
     * The emphasized variant uses a stronger ripple so the press is visible
     * even though the drawer closes immediately after the tap.
     */
    static RippleDrawable actionBackground(Context context, Colors colors, boolean emphasized) {
        int rippleColor = emphasized ? withAlpha(colors.onAccent, 0.32f) : colors.ripple;
        GradientDrawable content = emphasized
            ? shape(context, colors.accent, ROW_RADIUS)
            : outlined(context, colors, colors.surface, ROW_RADIUS);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content,
            shape(context, -1, ROW_RADIUS));
    }

    /**
     * Builds the in-game entry button.
     *
     * Both engines render this button from the same numbers, so its size,
     * silhouette, hairline, shadow and press feedback match. A filled accent
     * circle reads as the one control that opens the in-game menu, and the
     * resting alpha keeps it from competing with the game image.
     *
     * @param glyph single character drawn in the middle of the button
     * @param description accessibility label for the button
     */
    static TextView entryButton(Context context, Colors colors, String glyph, String description) {
        TextView button = text(context, glyph, ENTRY_ICON_SIZE, colors.onAccent, true);
        button.setGravity(Gravity.CENTER);
        button.setIncludeFontPadding(false);
        button.setBackground(entryBackground(context, colors));
        button.setElevation(dp(context, ENTRY_ELEVATION));
        button.setContentDescription(description);
        button.setFocusable(true);
        return button;
    }

    /**
     * Background for the entry button.
     *
     * The stroke and shadow separate the button from a bright game frame, and
     * the stronger ripple keeps the tap readable even though the rail opens
     * the moment the button is released.
     */
    static RippleDrawable entryBackground(Context context, Colors colors) {
        GradientDrawable content = shape(context, colors.accent, ENTRY_RADIUS);
        content.setStroke(dp(context, ENTRY_STROKE), withAlpha(colors.onAccent, 0.28f));
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(colors.onAccent, 0.34f)),
            content, shape(context, -1, ENTRY_RADIUS));
    }

    /**
     * Slides a rail in from the edge it is anchored to.
     *
     * The rail starts fully off-screen and travels to its resting position
     * while the backdrop fades in. Starting off-screen means the first frame
     * never shows a half-open panel, and the two timings are close enough that
     * the rail and the dim read as one motion.
     *
     * @param rail the sliding panel
     * @param scrim the dimmed backdrop behind it
     * @param fromRight true when the rail is anchored to the right edge
     */
    static void animateRailIn(View rail, View scrim, boolean fromRight) {
        int width = rail.getWidth() > 0 ? rail.getWidth() : rail.getMeasuredWidth();
        rail.setTranslationX(fromRight ? width : -width);
        rail.animate().translationX(0).setDuration(RAIL_ANIM_MS)
            .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(RAIL_SCRIM_MS).start();
    }

    /**
     * Slides a rail back out and removes its container afterwards.
     *
     * Removal waits for the animation so the panel does not vanish mid-travel.
     * The callback runs once the container is detached, which is what the
     * caller uses to clear its own reference.
     *
     * @param container view to remove once the rail has left the screen
     * @param rail the sliding panel
     * @param scrim the dimmed backdrop behind it
     * @param fromRight true when the rail is anchored to the right edge
     * @param onRemoved run after the container is detached
     */
    static void animateRailOut(View container, View rail, View scrim, boolean fromRight,
            Runnable onRemoved) {
        int width = rail.getWidth() > 0 ? rail.getWidth() : rail.getMeasuredWidth();
        rail.animate().translationX(fromRight ? width : -width).setDuration(RAIL_ANIM_MS)
            .setInterpolator(new android.view.animation.AccelerateInterpolator())
            .withEndAction(() -> {
                if (container.getParent() instanceof ViewGroup) {
                    ((ViewGroup) container.getParent()).removeView(container);
                }
                onRemoved.run();
            }).start();
        scrim.animate().alpha(0f).setDuration(RAIL_SCRIM_MS).start();
    }

    /** Replaces the alpha channel of an ARGB colour. */
    static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(((color >>> 24) & 0xff) * alpha)));
        return (a << 24) | (color & 0x00ffffff);
    }

    /**
     * Horizontal drawer padding that stays usable on narrow screens.
     *
     * A fixed 22dp gutter leaves almost no room for the label on a 320dp-wide
     * device, so the gutter shrinks with the available width while never
     * dropping below a readable minimum.
     */
    static int panelPadding(Context context, int widthPixels) {
        int preferred = dp(context, 20f);
        int minimum = dp(context, 12f);
        return Math.max(minimum, Math.min(preferred, widthPixels / 20));
    }

    /**
     * Drawer width that never swallows the whole screen.
     *
     * Capping at 86% of the width keeps a strip of dimmed backdrop visible, so
     * the tap-outside-to-dismiss affordance survives on small phones.
     */
    static int drawerWidth(Context context, int widthPixels) {
        return Math.max(1, Math.min(dp(context, 340f), Math.round(widthPixels * 0.86f)));
    }

    static void heading(View view) {
        if (Build.VERSION.SDK_INT >= 28) {
            view.setAccessibilityHeading(true);
        }
    }

    static void applyBars(Activity activity, Colors colors) {
        activity.getWindow().setStatusBarColor(colors.background);
        activity.getWindow().setNavigationBarColor(colors.background);
        activity.getWindow().getDecorView().setSystemUiVisibility(AppearanceSettings.isDark(activity) ? 0 : 8208);
    }
}
