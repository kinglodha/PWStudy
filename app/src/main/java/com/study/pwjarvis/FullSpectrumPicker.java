package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.*;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.*;
import java.util.Locale;

/** Continuous HSV picker for interface preferences only, never launcher icons. */
final class FullSpectrumPicker {
    interface OnColour { void accept(int colour); }
    private FullSpectrumPicker() {}

    static void show(Activity activity, String title, int initial, OnColour apply) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = TweakControls.dp(activity, 16);
        content.setPadding(pad, pad / 2, pad, pad);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        Wheel wheel = new Wheel(activity, initial);
        content.addView(wheel, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = new TextView(activity);
        hint.setText("Drag around the ring for hue, then inside the square for saturation and brightness.");
        content.addView(hint);
        View swatch = new View(activity);
        content.addView(swatch, new LinearLayout.LayoutParams(-1, TweakControls.dp(activity, 28)));
        EditText hex = new EditText(activity);
        hex.setSingleLine(true);
        hex.setHint("#RRGGBB");
        hex.setContentDescription("Exact RGB colour in hexadecimal");
        content.addView(hex);
        boolean[] syncing = {false};
        OnColour refresh = colour -> {
            syncing[0] = true;
            hex.setText(String.format(Locale.ROOT, "#%06X", colour & 0xffffff));
            hex.setError(null);
            swatch.setBackgroundColor(colour);
            syncing[0] = false;
        };
        wheel.listener = refresh;
        refresh.accept(wheel.colour());
        hex.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                if (syncing[0]) return;
                Integer parsed = parse(value.toString());
                if (parsed == null) return;
                hex.setError(null);
                wheel.setColour(parsed);
                swatch.setBackgroundColor(parsed);
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title)
                .setView(scroll).setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", null).create();
        dialog.setOnShowListener(d -> {
            if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                Integer chosen = parse(hex.getText().toString());
                if (chosen == null) { hex.setError("Enter six hexadecimal digits"); return; }
                apply.accept(chosen);
                dialog.dismiss();
            });
        });
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        dialog.show();
    }

    private static Integer parse(String input) {
        String text = input.trim();
        if (text.startsWith("#")) text = text.substring(1);
        if (!text.matches("[0-9a-fA-F]{6}")) return null;
        return 0xff000000 | Integer.parseInt(text, 16);
    }

    private static final class Wheel extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] hsv = new float[3];
        private final RectF square = new RectF();
        private float cx, cy, outer, ring;
        private int dragMode;
        private int activePointer = -1;
        OnColour listener;

        Wheel(Context context, int initial) {
            super(context);
            setColour(initial);
            setContentDescription("Hue ring and saturation brightness square. Alternatively enter exact RGB below.");
            setFocusable(true);
        }

        int colour() { return Color.HSVToColor(hsv); }
        void setColour(int colour) {
            Color.colorToHSV(colour, hsv);
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            int max = TweakControls.dp(getContext(), 340);
            int side = Math.min(max, MeasureSpec.getSize(w));
            setMeasuredDimension(resolveSize(side, w), resolveSize(side, h));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            cx = getWidth() / 2f;
            cy = getHeight() / 2f;
            outer = Math.min(cx, cy) - TweakControls.dp(getContext(), 7);
            if (outer <= 0) return;
            ring = outer * .84f;
            float width = outer * .32f;
            float half = outer * .44f;
            square.set(cx - half, cy - half, cx + half, cy + half);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width);
            paint.setShader(new SweepGradient(cx, cy, new int[]{
                    Color.RED, Color.MAGENTA, Color.BLUE, Color.CYAN,
                    Color.GREEN, Color.YELLOW, Color.RED}, null));
            canvas.save();
            canvas.rotate(-90, cx, cy);
            canvas.drawCircle(cx, cy, ring, paint);
            canvas.restore();
            paint.setStyle(Paint.Style.FILL);
            int hue = Color.HSVToColor(new float[]{hsv[0], 1f, 1f});
            paint.setShader(new LinearGradient(square.left, square.top, square.right, square.top,
                    Color.WHITE, hue, Shader.TileMode.CLAMP));
            canvas.drawRect(square, paint);
            paint.setShader(new LinearGradient(square.left, square.top, square.left, square.bottom,
                    Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
            canvas.drawRect(square, paint);
            paint.setShader(null);
            double angle = Math.toRadians(-90 - hsv[0]);
            marker(canvas, cx + ring * (float)Math.cos(angle),
                    cy + ring * (float)Math.sin(angle), width * .43f, hue);
            marker(canvas, square.left + hsv[1] * square.width(),
                    square.top + (1f - hsv[2]) * square.height(),
                    TweakControls.dp(getContext(), 9), colour());
        }

        private void marker(Canvas c, float x, float y, float radius, int fill) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            c.drawCircle(x, y, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(TweakControls.dp(getContext(), 3));
            paint.setColor(Color.BLACK);
            c.drawCircle(x, y, radius, paint);
            paint.setStrokeWidth(TweakControls.dp(getContext(), 2));
            paint.setColor(Color.WHITE);
            c.drawCircle(x, y, radius - 1, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private float clamp(float value) { return Math.max(0f, Math.min(1f, value)); }
        private void move(float x, float y) {
            if (dragMode == 1) {
                double angle = Math.toDegrees(Math.atan2(y - cy, x - cx));
                hsv[0] = (float)((270 - angle) % 360);
            } else if (dragMode == 2) {
                hsv[1] = clamp((x - square.left) / square.width());
                hsv[2] = 1f - clamp((y - square.top) / square.height());
            }
            invalidate();
            if (listener != null) listener.accept(colour());
        }
        @Override public boolean performClick() { super.performClick(); return true; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (outer <= 0) return false;
                    float x = e.getX(), y = e.getY();
                    float distance = (float)Math.hypot(x - cx, y - cy);
                    if (square.contains(x, y)) dragMode = 2;
                    else if (distance >= outer * .66f && distance <= outer * 1.07f) dragMode = 1;
                    else return false;
                    activePointer = e.getPointerId(0);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    move(x, y);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int index = e.findPointerIndex(activePointer);
                    if (index >= 0 && dragMode != 0) move(e.getX(index), e.getY(index));
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    if (e.getPointerId(e.getActionIndex()) != activePointer) return true;
                    // Active pointer lifted; finish rather than jump to a second finger.
                    break;
                case MotionEvent.ACTION_UP:
                    if (dragMode != 0) {
                        move(e.getX(), e.getY());
                        performClick();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    break;
                default: return true;
            }
            dragMode = 0;
            activePointer = -1;
            getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
    }
}
