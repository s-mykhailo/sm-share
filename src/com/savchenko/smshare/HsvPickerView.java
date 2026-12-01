package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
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

    private static final int[] RAINBOW = {0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
            0xFF0000FF, 0xFFFF00FF, 0xFFFF0000};

    private final float svHeight, gap, hueHeight, thumbR, hueThumbR, corner;
    private float curH = 0.49f, curS = 0.7f, curV = 0.88f;
    private Listener listener;
    private boolean draggingSv, draggingHue;

    private final Paint satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint huePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF svRect = new RectF();
    private final RectF hueRect = new RectF();
    private final float[] hsv = new float[3];
    private final Path path = new Path();
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient satShader, hueShader;
    private int shaderW = -1;
    private float shaderHue = -1f;

    HsvPickerView(Context ctx) {
        super(ctx);
        svHeight = Gfx.dpf(ctx, 92);
        gap = Gfx.dpf(ctx, 10);
        hueHeight = Gfx.dpf(ctx, 16);
        thumbR = Gfx.dpf(ctx, 7);
        hueThumbR = Gfx.dpf(ctx, 8);
        corner = Gfx.dpf(ctx, 12);

        valPaint.setShader(new LinearGradient(0, 0, 0, svHeight, Color.TRANSPARENT, Color.BLACK,
                Shader.TileMode.CLAMP));
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(Gfx.dpf(ctx, 1));
        outline.setColor(0x66808080);
        thumbRing.setColor(0x99000000);
        thumbRing.setStyle(Paint.Style.STROKE);
        thumbRing.setStrokeWidth(Gfx.dpf(ctx, 1));
        thumbBorder.setColor(Color.WHITE);
        thumbBorder.setStyle(Paint.Style.STROKE);
        thumbBorder.setStrokeWidth(Gfx.dpf(ctx, 2));
    }

    void setListener(Listener l) { listener = l; }

    void setColor(int color) {
        Color.colorToHSV(color, hsv);
        curH = hsv[0] / 360f; curS = hsv[1]; curV = hsv[2];
        rebuildShaders();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        rebuildShaders();
    }

    private void rebuildShaders() {
        int w = getWidth();
        if (w == 0) return;
        hsv[0] = curH * 360f; hsv[1] = 1f; hsv[2] = 1f;
        int hueColor = Color.HSVToColor(hsv);
        satShader = new LinearGradient(0, 0, w, 0, Color.WHITE, hueColor, Shader.TileMode.CLAMP);
        hueShader = new LinearGradient(0, 0, w, 0, RAINBOW, null, Shader.TileMode.CLAMP);
        satPaint.setShader(satShader);
        huePaint.setShader(hueShader);
        shaderW = w;
        shaderHue = curH;
    }

    int getColor() {
        hsv[0] = curH * 360f; hsv[1] = curS; hsv[2] = curV;
        return Color.HSVToColor(hsv);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, Math.round(svHeight + gap + hueHeight));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth();
        if (w == 0) return;
        if (w != shaderW || curH != shaderHue) rebuildShaders();

        svRect.set(0, 0, w, svHeight);
        float rad = Shapes.radius(corner, svRect);
        Shapes.draw(c, path, svRect, rad, satPaint);
        Shapes.draw(c, path, svRect, rad, valPaint);
        Shapes.draw(c, path, svRect, rad, outline);

        float hueTop = svHeight + gap;
        hueRect.set(0, hueTop, w, hueTop + hueHeight);
        Shapes.draw(c, path, hueRect, Shapes.pill(hueRect), huePaint);
        Shapes.draw(c, path, hueRect, Shapes.pill(hueRect), outline);

        thumbFill.setColor(getColor());
        drawThumb(c, curS * w, (1 - curV) * svHeight, thumbR);
        drawThumb(c, curH * w, hueTop + hueHeight / 2f, hueThumbR);
    }

    private void drawThumb(Canvas c, float x, float y, float r) {
        c.drawCircle(x, y, r, thumbFill);
        c.drawCircle(x, y, r, thumbBorder);
        c.drawCircle(x, y, r + Gfx.dpf(getContext(), 1.5f), thumbRing);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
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
        if (w != shaderW || curH != shaderHue) rebuildShaders();
        invalidate();
        if (listener != null) listener.onColorChanged(getColor());
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
