package com.study.pwjarvis;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import androidx.core.graphics.PathParser;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.switchmaterial.SwitchMaterial;

/** Shared dimensions, vector artwork and touch affordances for Documents. */
final class DocumentUi {
    final Activity host;
    final boolean light;
    final int bg, panel, raised, text, muted, accent, active, border, amber, danger;
    static final int FILL = -1, WRAP = -2;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    DocumentUi(Activity host, boolean light) {
        this.host = host;
        this.light = light;
        bg = light ? 0xfff4f7fb : 0xff080e17;
        panel = light ? 0xffffffff : 0xff141f30;
        raised = light ? 0xffe7eef6 : 0xff1e2c40;
        text = light ? 0xff172338 : 0xfff1f5f9;
        muted = light ? 0xff475569 : 0xff94a3b8;
        accent = light ? 0xff075dae : 0xff90c5ff;
        active = light ? 0xffd9ebff : 0xff193758;
        border = light ? 0xffc1cfde : 0xff42546b;
        amber = light ? 0xff884c07 : 0xffffc475;
        danger = light ? 0xffb42335 : 0xffff9caa;
    }

    int dp(int n) { return Math.round(n * host.getResources().getDisplayMetrics().density); }
    LinearLayout row() {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    LinearLayout column() {
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }
    LinearLayout.LayoutParams flex() { return new LinearLayout.LayoutParams(0, WRAP, 1); }
    GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(color);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }
    Drawable touch(int color) {
        return new RippleDrawable(ColorStateList.valueOf(0x3068adf9),
                shape(color, 12, 0), shape(Color.WHITE, 12, 0));
    }
    TextView label(String value, int size, int color) {
        TextView t = new TextView(host);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.SANS_SERIF);
        t.setIncludeFontPadding(false);
        return t;
    }
    TextView fittedLabel(String value, int minSp, int maxSp, int color) {
        TextView t = new androidx.appcompat.widget.AppCompatTextView(host);
        t.setText(value);
        t.setTextColor(color);
        t.setTypeface(MEDIUM);
        t.setIncludeFontPadding(false);
        // setSingleLine enables horizontal scrolling, so auto-size ignores the slot width.
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                t,minSp,maxSp,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return t;
    }
    TextView action(String value, String vector, int color, Runnable click) {
        TextView v = label(value, 15, color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setMinHeight(dp(48));
        v.setMinWidth(dp(48));
        v.setPadding(dp(12),dp(6),dp(12),dp(6));
        v.setTypeface(MEDIUM);
        v.setBackground(touch(Color.TRANSPARENT));
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(vector, color, 22), null, null, null);
        v.setCompoundDrawablePadding(dp(12));
        v.setFocusable(true);
        v.setOnClickListener(view -> click.run());
        return v;
    }
    ImageView iconButton(String path, String description, Runnable click) {
        ImageView v = new ImageView(host);
        v.setImageDrawable(icon(path, text, 23));
        v.setMinimumHeight(dp(48));
        v.setMinimumWidth(dp(48));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(description);
        v.setFocusable(true);
        v.setOnClickListener(view -> click.run());
        v.setBackground(touch(0));
        return v;
    }
    HorizontalScrollView scroll(LinearLayout body) {
        HorizontalScrollView sc = new HorizontalScrollView(host);
        sc.setHorizontalScrollBarEnabled(false);
        sc.setHorizontalFadingEdgeEnabled(true);
        sc.setFadingEdgeLength(dp(16));
        sc.setClipToPadding(false);
        sc.addView(body);
        return sc;
    }
    SwitchMaterial toggle(String name, boolean value, CompoundButton.OnCheckedChangeListener listener) {
        // Documents uses Theme.MaterialComponents. Use its switchStyle and keep the
        // label beside the thumb so SwitchCompat never measures missing on/off text.
        SwitchMaterial sw = new SwitchMaterial(host);
        sw.setShowText(false);
        sw.setText(name);
        sw.setTextSize(15);
        sw.setTextColor(text);
        sw.setMinHeight(dp(52));
        sw.setPadding(dp(12),0,dp(12),0);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener(listener);
        return sw;
    }
    ProgressBar progress(int percent) {
        ProgressBar progress = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(accent));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(raised));
        progress.setProgress(percent);
        progress.setMax(100);
        return progress;
    }
    final class Sheet {
        final BottomSheetDialog dialog = new BottomSheetDialog(host);
        final LinearLayout content = column();
        final NestedScrollView scroll = new NestedScrollView(host);
        Sheet(String name) {
            LinearLayout body = column();
            body.setBackground(shape(panel, 16, 0));
            body.setPadding(dp(16),dp(8),dp(16),dp(12));
            View handle = new View(host);
            handle.setBackground(shape(border, 2, 0));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(40),dp(4));
            params.gravity = Gravity.CENTER_HORIZONTAL;
            body.addView(handle,params);
            LinearLayout heading = row();
            TextView title = label(name,20,text);
            title.setTypeface(MEDIUM);
            title.setPadding(dp(12),dp(8),0,dp(8));
            androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
            heading.addView(title,flex());
            heading.addView(iconButton(CLOSE,"Close "+name,dialog::dismiss),dp(48),dp(48));
            body.addView(heading);
            scroll.addView(content);
            body.addView(scroll,new LinearLayout.LayoutParams(FILL, WRAP, 1));
            dialog.setContentView(body);
            dialog.setTitle(name);
            dialog.getBehavior().setMaxWidth(dp(600));
            dialog.getBehavior().setSkipCollapsed(true);
        }
        void add(String name, String vector, Runnable click) { add(name,vector,text,click); }
        void add(String name, String vector, int color, Runnable click) {
            content.addView(action(name,vector,color,() -> { dialog.dismiss(); click.run(); }));
        }
        void divider() {
            View line = new View(host); line.setBackgroundColor(border);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(FILL, dp(1));
            p.setMargins(dp(12),dp(8),dp(12),dp(8));
            content.addView(line,p);
        }
        void show() {
            if (host.isFinishing() || host.isDestroyed()) return;
            dialog.show();
            dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }

    // Each 24 by 24 path is scaled at draw time, including for high-density screens.
    Drawable icon(String data, int color, int size) {
        final Path path = PathParser.createPathFromPathData(data);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.85f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        return new Drawable() {
            @Override public int getIntrinsicHeight() { return dp(size); }
            @Override public int getIntrinsicWidth() { return dp(size); }
            @Override public void draw(Canvas c) {
                Rect r = getBounds();
                c.save();
                c.translate(r.left, r.top);
                c.scale(r.width()/24f, r.height()/24f);
                c.drawPath(path,p);
                c.restore();
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); invalidateSelf(); }
            @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); invalidateSelf(); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
    static final String HOME="M3 10L12 3L21 10V21H15V14H9V21H3Z";
    static final String LIBRARY="M4 4V20M9 4V20M14 5L20 20";
    static final String FOLDER="M2 6Q2 4 4 4H9L12 7H20Q22 7 22 9V18Q22 20 20 20H4Q2 20 2 18ZM2 10H22";
    static final String RECENT="M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12M12 7V12L16 14";
    static final String HEART="M12 20L4 12C-2 5 7 0 12 7C17 0 26 5 20 12Z";
    static final String STAR="M12 2L15 8L22 9L17 14L18 21L12 18L6 21L7 14L2 9L9 8Z";
    static final String BOOKMARK="M6 3H18V21L12 17L6 21Z";
    static final String SEARCH="M3 10A7 7 0 1 0 17 10A7 7 0 1 0 3 10M15 15L21 21";
    static final String CLEAR="M4 4L20 20M20 4L4 20";
    static final String CLOSE="M6 6L18 18M18 6L6 18";
    static final String MORE="M12 5V6M12 11.5V12.5M12 18V19";
    static final String REFRESH="M20 10A8 8 0 1 0 19 16M20 4V10H14";
    static final String SELECT="M20 12V20H4V4H15M8 10L12 14L21 4";
    static final String UNSELECT="M4 4H20V20H4Z";
    static final String SETTINGS="M3 7H7M11 7H21M3 17H13M17 17H21M7 5H11V9H7ZM13 15H17V19H13Z";
    static final String LIST="M3 5H7V9H3ZM11 7H21M3 15H7V19H3ZM11 17H21";
    static final String COMPACT="M3 5H21M3 10H21M3 15H21M3 20H21";
    static final String GRID="M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 14H21V21H14Z";
    static final String COVER="M4 3H20V21H4ZM8 3V21M11 8H17";
    static final String FILE="M5 3H14L20 9V21H5ZM14 3V9H20M9 13H16M9 17H13";
    static final String TOOLS="M4 3H9V8H4ZM15 3H20V8H15ZM4 15H9V20H4ZM17 14V21M14 17H21";
    static final String OPEN="M14 3H21V10M21 3L11 13M10 5H4V20H19V14";
    static final String EDIT="M4 16L17 3L21 7L8 20L3 21ZM14 6L18 10";
    static final String COPY="M9 8H20V21H9ZM5 16H3V3H15V5";
    static final String MOVE="M3 6H10L13 9H21V20H3ZM8 14H16M13 11L16 14L13 17";
    static final String PIN="M8 3H16M9 3L8 12L5 15H19L16 12L15 3M12 15V22";
    static final String MERGE="M4 21V17Q4 15 8 13L12 10V3M20 21V17Q20 15 16 13L12 10M7 8L12 3L17 8";
    static final String DELETE="M3 6H21M9 6V3H15V6M6 6L7 21H17L18 6M10 10V17M14 10V17";
    static final String HIDE="M3 3L21 21M5 7L2 12Q9 20 16 17M9 6Q17 4 22 12L19 15";
    static final String SHARE="M7 11L16 6M7 13L16 18M3 12A2.2 2.2 0 1 0 7.4 12A2.2 2.2 0 1 0 3 12M16 5A2.2 2.2 0 1 0 20.4 5A2.2 2.2 0 1 0 16 5M16 19A2.2 2.2 0 1 0 20.4 19A2.2 2.2 0 1 0 16 19";
    static final String TAG="M3 3H12L22 13L13 22L3 12ZM8 8L8 8.5";
    static final String LINK="M8 10L5 13C-1 19 6 25 12 19L15 16M16 14L19 11C25 5 18 -1 12 5L9 8M8 16L16 8";
    static final String INFO="M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12M12 11V17M12 7V7.5";
    static final String SORT="M4 6H18M4 12H14M4 18H9M19 10V20M16 17L19 20L22 17";
    static final String PLUS="M4 12H20M12 4V20";
}
