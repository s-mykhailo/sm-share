package com.savchenko.smshare;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Animated "Glass Drift" background: tinted screen fill + 4 independently-drifting color blobs
 * + dense columnar matrix rain, all keyed off one accent color. See UI-STYLE.md section 3 and
 * the approved concept for exact tokens (mock canvas ~268x578dp, scaled to the real screen here).
 */
final class BgView extends View {
    private static final float MOCK_W = 268f, MOCK_H = 578f;

    private static final class Blob {
        float wFrac, hFrac, leftFrac, topFrac; // null-handled via NaN for right/bottom anchoring
        boolean fromRight, fromBottom;
        int alphaPct;
        int durationMs;
        float dx, dy, dScale; // travel target at animation end
        float t; // 0..1 animated progress
        ValueAnimator anim;
    }

    private final List<Blob> blobs = new ArrayList<>();
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Palette palette;
    private boolean matrixOn = true;

    private float[] cols;
    private float[] speeds;
    private char[][] glyphs;
    private float cellPx;
    private final Paint matrixPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final Paint bgPaint = new Paint();
    private boolean running = false;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    public BgView(Context ctx) { this(ctx, null); }
    public BgView(Context ctx, AttributeSet a) {
        super(ctx, a);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null); // BlurMaskFilter needs a software layer
        blobPaint.setMaskFilter(new BlurMaskFilter(Gfx.dpf(ctx, 26), BlurMaskFilter.Blur.NORMAL));
        matrixPaint.setTextAlign(Paint.Align.CENTER);
        matrixPaint.setTypeface(android.graphics.Typeface.MONOSPACE);

        addBlob(190, 190, -32, 66, false, false, 46, 16000, 30, 24, 1.15f);
        addBlob(170, 170, -37, 136, true, true, 38, 20000, -24, -30, 1.1f);
        addBlob(130, 130, 85, -22, false, false, 34, 19000, -22, 38, 1.2f);
        addBlob(150, 150, 18, 286, true, false, 30, 23000, 26, -34, 0.9f);
    }

    private void addBlob(float w, float h, float leftOrRight, float topOrBottom, boolean fromRight, boolean fromBottom,
                          int alphaPct, int durationMs, float dx, float dy, float dScale) {
        Blob b = new Blob();
        b.wFrac = w / MOCK_W; b.hFrac = h / MOCK_H;
        b.leftFrac = leftOrRight / MOCK_W; b.topFrac = topOrBottom / MOCK_H;
        b.fromRight = fromRight; b.fromBottom = fromBottom;
        b.alphaPct = alphaPct; b.durationMs = durationMs;
        b.dx = dx; b.dy = dy; b.dScale = dScale;
        blobs.add(b);
    }

    void setPalette(Palette p) {
        this.palette = p;
        invalidate();
    }

    void setMatrixOn(boolean on) {
        matrixOn = on;
        invalidate();
    }

    void start() {
        if (running) return;
        running = true;
        TimeInterpolator ease = new AccelerateDecelerateInterpolator();
        for (Blob b : blobs) {
            if (b.anim != null) continue;
            ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
            va.setDuration(b.durationMs);
            va.setRepeatCount(ValueAnimator.INFINITE);
            va.setRepeatMode(ValueAnimator.REVERSE);
            va.setInterpolator(ease);
            va.addUpdateListener(a -> { b.t = (float) a.getAnimatedValue(); invalidate(); });
            va.start();
            b.anim = va;
        }
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    void stop() {
        running = false;
        for (Blob b : blobs) if (b.anim != null) { b.anim.cancel(); b.anim = null; }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        setupMatrix();
    }

    private void setupMatrix() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        cellPx = Gfx.dpf(getContext(), 9);
        int n = Math.max(1, (int) Math.ceil(w / cellPx));
        int rows = (int) Math.ceil(h / cellPx) + 7;
        cols = new float[n];
        speeds = new float[n];
        glyphs = new char[n][rows];
        for (int i = 0; i < n; i++) {
            cols[i] = rnd.nextFloat() * rows;
            speeds[i] = 0.4f + rnd.nextFloat() * 0.6f;
            for (int r = 0; r < rows; r++) glyphs[i][r] = rnd.nextFloat() > 0.5f ? '1' : '0';
        }
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (palette == null || w == 0 || h == 0) return;

        bgPaint.setColor(palette.screenBg);
        c.drawRect(0, 0, w, h, bgPaint);

        float mockWPx = Gfx.dpf(getContext(), MOCK_W), mockHPx = Gfx.dpf(getContext(), MOCK_H);
        float sx = w / mockWPx, sy = h / mockHPx;
        float sBlob = Math.min(sx, sy);
        for (Blob b : blobs) {
            float bw = b.wFrac * MOCK_W * sBlob, bh = b.hFrac * MOCK_H * sBlob;
            float left = b.fromRight ? w - (b.leftFrac * MOCK_W * sx) - bw : b.leftFrac * MOCK_W * sx;
            float top = b.fromBottom ? h - (b.topFrac * MOCK_H * sy) - bh : b.topFrac * MOCK_H * sy;
            float scale = 1f + (b.dScale - 1f) * b.t;
            float cx = left + bw / 2f + b.dx * sBlob * b.t;
            float cy = top + bh / 2f + b.dy * sBlob * b.t;
            float radius = (bw / 2f) * scale;
            blobPaint.setColor(palette.accAlpha(b.alphaPct));
            c.drawCircle(cx, cy, radius, blobPaint);
        }

        if (matrixOn && glyphs != null) drawMatrix(c, w, h);
    }

    private void drawMatrix(Canvas c, int w, int h) {
        float baseA = palette.light ? 0.46f : 0.38f;
        matrixPaint.setTextSize(cellPx);
        matrixPaint.setColor(palette.acc);
        int rows = glyphs.length == 0 ? 0 : glyphs[0].length;
        for (int i = 0; i < cols.length; i++) {
            int head = (int) cols[i];
            for (int k = 0; k < 7; k++) {
                int row = head - k;
                if (row < 0 || row >= rows) continue;
                float y = row * cellPx;
                if (y < -cellPx || y > h + cellPx) continue;
                float a = baseA * (1 - k / 7f) * (k == 0 ? 1f : 0.75f);
                matrixPaint.setAlpha(Math.round(a * 255));
                if (rnd.nextFloat() > 0.985f) glyphs[i][row] = rnd.nextFloat() > 0.5f ? '1' : '0';
                c.drawText(String.valueOf(glyphs[i][row]), i * cellPx + cellPx / 2f, y + cellPx, matrixPaint);
            }
            cols[i] += speeds[i] * 0.12f;
            if (cols[i] - 7 > rows && rnd.nextFloat() > 0.98f) cols[i] = (int) -(rnd.nextFloat() * 8);
        }
    }
}
