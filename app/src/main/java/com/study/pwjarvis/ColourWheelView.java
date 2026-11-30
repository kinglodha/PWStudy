package com.study.pwjarvis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Touch and keyboard picker. The Names tab also exposes every shade as a labelled list item. */
final class ColourWheelView extends View {
    interface Listener { void selected(int index); }
    private static final float[] EDGES = {.25f, .46f, .635f, .782f, .90f, 1f};
    private static final float STEP = 360f / NamedPalette.SECTORS;
    private static final float START = -90f - STEP / 2f;
    private final NamedPalette palette;
    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path segment = new Path();
    private final RectF oval = new RectF();
    private final int slop;
    private int selected = -1;
    private float downX, downY, downPanX, downPanY, panX, panY;
    private boolean zoomed;

    ColourWheelView(Context context, NamedPalette palette, Listener listener) {
        super(context);
        this.palette = palette;
        this.listener = listener;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setFocusable(true);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void setSelection(int index) {
        selected = index;
        setContentDescription(index >= 0 ? "Colour wheel, " + palette.names[index] : "Colour wheel");
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int size = Math.min(MeasureSpec.getSize(widthSpec), TweakControls.dp(getContext(), 400));
        setMeasuredDimension(resolveSize(size, widthSpec), resolveSize(size, heightSpec));
    }

    boolean isZoomed() { return zoomed; }

    void setZoomed(boolean value) {
        zoomed = value;
        panX = panY = 0;
        if (value) {
            int index = selected >= 0 ? selected : 2;
            int ring = index % NamedPalette.RINGS;
            double angle = Math.toRadians(-90 + index / NamedPalette.RINGS * STEP);
            float distance = radius() * (EDGES[ring] + EDGES[ring + 1]) / 2f;
            pan((float) -Math.cos(angle) * distance, (float) -Math.sin(angle) * distance);
        }
        invalidate();
    }

    private float radius() {
        float fit = Math.min(getWidth(), getHeight()) / 2f - TweakControls.dp(getContext(), 4);
        return fit * (zoomed ? 3f : 1f);
    }

    private void pan(float x, float y) {
        float limitX = Math.max(0, radius() - getWidth() / 2f + TweakControls.dp(getContext(), 4));
        float limitY = Math.max(0, radius() - getHeight() / 2f + TweakControls.dp(getContext(), 4));
        panX = Math.max(-limitX, Math.min(limitX, x));
        panY = Math.max(-limitY, Math.min(limitY, y));
    }

    private void drawName(Canvas canvas, int index, float radius) {
        int ring = index % NamedPalette.RINGS;
        float degrees = -90 + index / NamedPalette.RINGS * STEP;
        double angle = Math.toRadians(degrees);
        float distance = radius * (EDGES[ring] + EDGES[ring + 1]) / 2f;
        float radial = radius * (EDGES[ring + 1] - EDGES[ring]);
        float tangent = 2 * radius * EDGES[ring] * (float) Math.sin(Math.toRadians(STEP / 2f));
        float rotation = radial > tangent ? degrees : degrees + 90;
        rotation = (rotation + 360) % 360;
        if (rotation > 90 && rotation < 270) rotation += 180;
        canvas.save();
        canvas.translate((float) Math.cos(angle) * distance, (float) Math.sin(angle) * distance);
        canvas.rotate(rotation);
        paint.setColor(AdvancedColours.readableText(palette.colours[index]));
        paint.setTextAlign(Paint.Align.CENTER);
        float size = 13 * getResources().getDisplayMetrics().scaledDensity;
        paint.setTextSize(size);
        float room = Math.max(radial, tangent) - TweakControls.dp(getContext(), 6);
        float ratio = Math.min(1, room / paint.measureText(palette.names[index]));
        paint.setTextSize(Math.max(1, size * ratio));
        canvas.drawText(palette.names[index], 0, -(paint.ascent() + paint.descent()) / 2, paint);
        canvas.restore();
    }

    private void traceSegment(float radius, int sector, int ring) {
        float start = START + sector * STEP;
        float outer = radius * EDGES[ring + 1], inner = radius * EDGES[ring];
        segment.reset();
        oval.set(-outer, -outer, outer, outer);
        segment.arcTo(oval, start, STEP, true);
        oval.set(-inner, -inner, inner, inner);
        segment.arcTo(oval, start + STEP, -STEP);
        segment.close();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float radius = radius();
        if (radius <= 0) return;
        canvas.save();
        canvas.translate(getWidth() / 2f + panX, getHeight() / 2f + panY);
        for (int i = 0; i < palette.colours.length; i++) {
            traceSegment(radius, i / NamedPalette.RINGS, i % NamedPalette.RINGS);
            paint.setColor(palette.colours[i]);
            canvas.drawPath(segment, paint);
            if (zoomed) drawName(canvas, i, radius);
        }
        if (selected >= 0) {
            traceSegment(radius, selected / NamedPalette.RINGS, selected % NamedPalette.RINGS);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(TweakControls.dp(getContext(), 4));
            paint.setColor(Color.BLACK);
            canvas.drawPath(segment, paint);
            paint.setStrokeWidth(TweakControls.dp(getContext(), 2));
            paint.setColor(Color.WHITE);
            canvas.drawPath(segment, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(palette.colours[selected]);
            canvas.drawCircle(0, 0, radius * .16f, paint);
        }
        canvas.restore();
    }

    static int hit(float dx, float dy, float radius) {
        if (radius <= 0) return -1;
        double r = Math.hypot(dx, dy) / radius;
        if (r < EDGES[0] || r > 1) return -1;
        double angle = (Math.toDegrees(Math.atan2(dy, dx)) - START + 360d) % 360d;
        int ring = 0;
        while (ring + 1 < NamedPalette.RINGS && r >= EDGES[ring + 1]) ring++;
        return (int) (angle / STEP) * NamedPalette.RINGS + ring;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX(); downY = event.getY();
                downPanX = panX; downPanY = panY;
                if (zoomed) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (zoomed) {
                    pan(downPanX + event.getX() - downX, downPanY + event.getY() - downY);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                if (Math.hypot(event.getX() - downX, event.getY() - downY) <= slop) {
                    int index = hit(event.getX() - getWidth() / 2f - panX, event.getY() - getHeight() / 2f - panY, radius());
                    if (index >= 0) { listener.selected(index); performClick(); }
                }
                return true;
            case MotionEvent.ACTION_CANCEL: getParent().requestDisallowInterceptTouchEvent(false); return true;
            default: return true;
        }
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    @Override public boolean onKeyDown(int key, KeyEvent event) {
        int index = selected >= 0 ? selected : 2;
        int sector = index / NamedPalette.RINGS, ring = index % NamedPalette.RINGS;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: sector = (sector + NamedPalette.SECTORS - 1) % NamedPalette.SECTORS; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: sector = (sector + 1) % NamedPalette.SECTORS; break;
            case KeyEvent.KEYCODE_DPAD_UP: ring = Math.min(NamedPalette.RINGS - 1, ring + 1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: ring = Math.max(0, ring - 1); break;
            default: return super.onKeyDown(key, event);
        }
        listener.selected(sector * NamedPalette.RINGS + ring);
        return true;
    }
}
