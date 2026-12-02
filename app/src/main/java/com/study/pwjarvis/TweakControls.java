package com.study.pwjarvis;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;

/** Shared pressed-state and accessible rounded controls, without changing screen structure. */
public final class TweakControls {
    private TweakControls() {}

    public static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    static void fitSafeArea(android.app.Activity activity, View root) {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        final int left=root.getPaddingLeft(),top=root.getPaddingTop(),right=root.getPaddingRight(),bottom=root.getPaddingBottom();
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout() | androidx.core.view.WindowInsetsCompat.Type.ime());
            view.setPadding(left+safe.left, top+safe.top, right+safe.right, bottom+safe.bottom);
            return insets;
        });
        if (androidx.core.view.ViewCompat.isAttachedToWindow(root)) {
            applySystemBars(activity, root);
        } else {
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {
                    view.removeOnAttachStateChangeListener(this);
                    applySystemBars(activity, view);
                }
                @Override public void onViewDetachedFromWindow(View view) {}
            });
        }
    }

    private static void applySystemBars(android.app.Activity activity, View root) {
        // On Android 15 the window cannot provide an insets controller until its decor exists.
        androidx.core.view.WindowInsetsControllerCompat bars =
                androidx.core.view.WindowCompat.getInsetsController(activity.getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    public static RippleDrawable surface(Context c, int fill, int border, int radius) {
        GradientDrawable base = new GradientDrawable();
        base.setColor(fill);
        base.setCornerRadius(dp(c, radius));
        if (border != Color.TRANSPARENT) base.setStroke(dp(c, 1), border);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(c, radius));
        return new RippleDrawable(ColorStateList.valueOf(0x337faeff), base, mask);
    }

    public static void button(Button b, boolean light, boolean selected) {
        int fill = selected ? (light ? 0xffdce8ff : 0xff254d83) :
                (light ? 0xfff2f5fa : 0xff253044);
        int border = selected ? 0xff649afa : (light ? 0xffcdd6e2 : 0xff455773);
        b.setBackgroundTintList(null);
        b.setBackground(surface(b.getContext(), fill, border, 12));
        b.setTextColor(light ? 0xff20324e : 0xfff2f6ff);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setPadding(dp(b.getContext(), 8), 0, dp(b.getContext(), 8), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(b.getContext(), 40));
    }

    public static void icon(View v, boolean light) {
        v.setBackground(surface(v.getContext(), light ? 0xffe8eef9 : 0xff253650,
                light ? 0xffc9d6eb : 0xff466184, 12));
        v.setFocusable(true);
    }
}
