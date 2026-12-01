package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Horizontal 0..1 slider; keeps the page from scrolling while it is being dragged. */
final class SliderView extends View implements Themed {
    interface Listener { void onValue(float v); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private Palette palette;
    private Listener listener;
    private float value;

    SliderView(Context ctx) { super(ctx); }

    void setListener(Listener l) { listener = l; }

    void setValue(float v) { value = Math.max(0f, Math.min(1f, v)); invalidate(); }

    @Override public void applyPalette(Palette p) { palette = p; invalidate(); }

    @Override protected void onMeasure(int ws, int hs) {
        setMeasuredDimension(MeasureSpec.getSize(ws), Gfx.dp(getContext(), 32));
    }

    @Override protected void onDraw(Canvas c) {
        if (palette == null) return;
        float w = getWidth(), cy = getHeight() / 2f;
        float r = Gfx.dpf(getContext(), 11), half = Gfx.dpf(getContext(), 3);
        float x = r + (w - 2 * r) * value;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(palette.withAlpha(palette.fg, 20));
        rect.set(0, cy - half, w, cy + half);
        Shapes.draw(c, path, rect, Shapes.pill(rect), paint);
        paint.setColor(palette.acc);
        rect.set(0, cy - half, x, cy + half);
        Shapes.draw(c, path, rect, Shapes.pill(rect), paint);

        // Knob: plain white on dark; on light an accent knob with a white rim.
        paint.setColor(0xFFFFFFFF);
        rect.set(x - r, cy - r, x + r, cy + r);
        Shapes.draw(c, path, rect, Shapes.pill(rect), paint);
        if (palette.light) {
            paint.setColor(palette.acc);
            rect.inset(Gfx.dpf(getContext(), 2), Gfx.dpf(getContext(), 2));
            Shapes.draw(c, path, rect, Shapes.pill(rect), paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            float r = Gfx.dpf(getContext(), 11);
            float span = getWidth() - 2 * r;
            if (span > 0) {
                setValue((e.getX() - r) / span);
                if (listener != null) listener.onValue(value);
            }
        }
        return true;
    }
}
