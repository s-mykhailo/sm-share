package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * Inline HSV color picker: a saturation/value square you drag directly, plus a hue strip below it.
 * Matches the concept's .sv/.hue controls — no system color dialog.
 */
final class HsvPickerView extends View {
    interface Listener { void onColorChanged(int color); }

    private final float svHeight, gap, hueHeight, thumbR, hueThumbR, corner;
    private float curH = 0.49f, curS = 0.7f, curV = 0.88f;
    private Listener listener;
    private boolean draggingSv, draggingHue;

    HsvPickerView(Context ctx) {
        super(ctx);
        svHeight = Gfx.dpf(ctx, 92);
        gap = Gfx.dpf(ctx, 10);
        hueHeight = Gfx.dpf(ctx, 16);
        thumbR = Gfx.dpf(ctx, 7);
        hueThumbR = Gfx.dpf(ctx, 8);
        corner = Gfx.dpf(ctx, 12);
    }

    void setListener(Listener l) { listener = l; }

    void setColor(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        curH = hsv[0] / 360f; curS = hsv[1]; curV = hsv[2];
        invalidate();
    }

    int getColor() {
        return Color.HSVToColor(new float[]{curH * 360f, curS, curV});
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, Math.round(svHeight + gap + hueHeight));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth();
        int hueColor = Color.HSVToColor(new float[]{curH * 360f, 1f, 1f});

        RectF svRect = new RectF(0, 0, w, svHeight);
        Paint satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        satPaint.setShader(new LinearGradient(0, 0, w, 0, Color.WHITE, hueColor, Shader.TileMode.CLAMP));
        c.drawRoundRect(svRect, corner, corner, satPaint);

        Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        valPaint.setShader(new LinearGradient(0, 0, 0, svHeight, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
        c.drawRoundRect(svRect, corner, corner, valPaint);

        float thumbX = curS * w, thumbY = (1 - curV) * svHeight;
        drawThumb(c, thumbX, thumbY, thumbR);

        float hueTop = svHeight + gap;
        RectF hueRect = new RectF(0, hueTop, w, hueTop + hueHeight);
        int[] rainbow = {0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000};
        Paint huePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        huePaint.setShader(new LinearGradient(0, 0, w, 0, rainbow, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(hueRect, hueHeight / 2f, hueHeight / 2f, huePaint);

        drawThumb(c, curH * w, hueTop + hueHeight / 2f, hueThumbR);
    }

    private void drawThumb(Canvas c, float x, float y, float r) {
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setColor(0x73000000);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Gfx.dpf(getContext(), 1));
        c.drawCircle(x, y, r + Gfx.dpf(getContext(), 1), ring);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.WHITE);
        fill.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, r, fill);
        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setColor(Color.WHITE);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Gfx.dpf(getContext(), 2));
        c.drawCircle(x, y, r, border);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (y <= svHeight + gap / 2f) draggingSv = true; else draggingHue = true;
                updateFrom(x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                updateFrom(x, y);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                draggingSv = draggingHue = false;
                break;
            default: break;
        }
        return true;
    }

    private void updateFrom(float x, float y) {
        int w = getWidth();
        if (w == 0) return;
        float cx = clamp(x, 0, w);
        if (draggingSv) {
            curS = cx / w;
            curV = 1 - clamp(y, 0, svHeight) / svHeight;
        } else if (draggingHue) {
            curH = cx / w;
        }
        invalidate();
        if (listener != null) listener.onColorChanged(getColor());
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
