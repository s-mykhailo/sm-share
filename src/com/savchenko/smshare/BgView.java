package com.savchenko.smshare;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Animated "Glass Drift" background: tinted screen fill + 4 independently-drifting color blobs
 * + dense columnar matrix rain, all keyed off one accent color. See UI-STYLE.md section 3.
 *
 * Hardware-friendly: soft blobs are radial-gradient shader draws (no BlurMaskFilter, no software
 * layer), and one Choreographer callback drives both the blobs and the time-based rain.
 */
final class BgView extends View {
    private static final float MOCK_W = 268f, MOCK_H = 578f;
    private static final String[] BITS = {"0", "1"};

    private static final class Blob {
        float wFrac, hFrac, leftFrac, topFrac;
        boolean fromRight, fromBottom;
        int alphaPct;
        int durationMs;
        float dx, dy, dScale;
        float t;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    }

    private final List<Blob> blobs = new ArrayList<>();
    private final TimeInterpolator ease = new AccelerateDecelerateInterpolator();
    private Palette palette;
    private boolean matrixOn = true;
    private float parallax;

    private float[] cols;
    private float[] speeds;
    private int[][] glyphs;
    private float cellPx;
    private final Paint matrixPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final Paint bgPaint = new Paint();
    private boolean running = false;
    private boolean framePosted = false;

    private long startNanos = 0, lastNanos = 0;
    private float rainAccum = 0f;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            framePosted = false;
            if (!running) return;
            if (startNanos == 0) { startNanos = frameTimeNanos; lastNanos = frameTimeNanos; }
            float dt = Math.min(0.1f, (frameTimeNanos - lastNanos) / 1_000_000_000f);
            lastNanos = frameTimeNanos;
            advance((frameTimeNanos - startNanos) / 1_000_000_000f, dt);
            invalidate();
            postFrame();
        }
    };

    public BgView(Context ctx) { this(ctx, null); }
    public BgView(Context ctx, AttributeSet a) {
        super(ctx, a);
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
        matrixPaint.setColor(p.acc);
        for (Blob b : blobs) {
            int inner = p.accAlpha(b.alphaPct);
            int mid = p.accAlpha(Math.max(1, Math.round(b.alphaPct * 0.45f)));
            b.paint.setShader(new RadialGradient(0, 0, 100f, new int[]{inner, mid, 0},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }
        invalidate();
    }

    void setMatrixOn(boolean on) {
        matrixOn = on;
        invalidate();
    }

    /** Horizontal parallax of the internal art only; the screen fill stays put, so no edge gap. */
    void setParallax(float px) {
        if (px == parallax) return;
        parallax = px;
        invalidate();
    }

    void start() {
        if (running) return;
        running = true;
        startNanos = 0; lastNanos = 0;
        postFrame();
    }

    void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        framePosted = false;
    }

    private void postFrame() {
        if (running && !framePosted) {
            framePosted = true;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
    }

    private void advance(float elapsed, float dt) {
        for (int bi = 0; bi < blobs.size(); bi++) {
            Blob b = blobs.get(bi);
            float cycle = elapsed / (b.durationMs / 1000f);
            float ph = cycle % 2f;
            float raw = ph <= 1f ? ph : 2f - ph;
            b.t = ease.getInterpolation(raw);
        }
        if (!matrixOn || glyphs == null) return;
        int rows = glyphs.length == 0 ? 0 : glyphs[0].length;
        for (int i = 0; i < cols.length; i++) {
            // reference speed: speeds[i] * 0.12 rows per 60Hz frame => 7.2 rows per second
            cols[i] += speeds[i] * 7.2f * dt;
            if (cols[i] - 7 > rows && rnd.nextFloat() > 0.98f) cols[i] = (int) -(rnd.nextFloat() * 8);
        }
        rainAccum += dt;
        if (rainAccum >= 0.12f && rows > 0) {
            rainAccum = 0f;
            int flips = Math.max(1, cols.length / 12);
            for (int k = 0; k < flips; k++) {
                int ci = rnd.nextInt(cols.length);
                int row = rnd.nextInt(rows);
                glyphs[ci][row] ^= 1;
            }
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        setupMatrix();
    }

    private void setupMatrix() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        cellPx = Gfx.dpf(getContext(), 9);
        int n = Math.max(1, (int) Math.ceil(w / cellPx) + 2);
        int rows = (int) Math.ceil(h / cellPx) + 7;
        cols = new float[n];
        speeds = new float[n];
        glyphs = new int[n][rows];
        for (int i = 0; i < n; i++) {
            cols[i] = rnd.nextFloat() * rows;
            speeds[i] = 0.4f + rnd.nextFloat() * 0.6f;
            for (int r = 0; r < rows; r++) glyphs[i][r] = rnd.nextFloat() > 0.5f ? 1 : 0;
        }
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (palette == null || w == 0 || h == 0) return;

        bgPaint.setColor(palette.screenBg);
        c.drawRect(0, 0, w, h, bgPaint);

        c.save();
        c.translate(parallax, 0);

        float mockWPx = Gfx.dpf(getContext(), MOCK_W), mockHPx = Gfx.dpf(getContext(), MOCK_H);
        float sx = w / mockWPx, sy = h / mockHPx;
        float sBlob = Math.min(sx, sy);
        for (int bi = 0; bi < blobs.size(); bi++) {
            Blob b = blobs.get(bi);
            float bw = b.wFrac * MOCK_W * sBlob, bh = b.hFrac * MOCK_H * sBlob;
            float left = b.fromRight ? w - (b.leftFrac * MOCK_W * sx) - bw : b.leftFrac * MOCK_W * sx;
            float top = b.fromBottom ? h - (b.topFrac * MOCK_H * sy) - bh : b.topFrac * MOCK_H * sy;
            float scale = 1f + (b.dScale - 1f) * b.t;
            float cx = left + bw / 2f + b.dx * sBlob * b.t;
            float cy = top + bh / 2f + b.dy * sBlob * b.t;
            float radius = (bw / 2f) * scale;
            int sc = c.save();
            c.translate(cx, cy);
            float k = radius / 100f;
            c.scale(k, k);
            c.drawCircle(0, 0, 100f, b.paint);
            c.restoreToCount(sc);
        }
        c.restore();

        if (matrixOn && glyphs != null) drawMatrix(c, w, h);
    }

    private void drawMatrix(Canvas c, int w, int h) {
        float baseA = palette.light ? 0.46f : 0.38f;
        int rows = glyphs.length == 0 ? 0 : glyphs[0].length;
        float span = cols.length * cellPx;
        float off = parallax % span;
        if (off > 0) off -= span;
        for (int i = 0; i < cols.length; i++) {
            float x = i * cellPx + off;
            x = ((x % span) + span) % span;
            if (x < -cellPx || x > w) continue;
            int head = (int) cols[i];
            for (int k = 0; k < 7; k++) {
                int row = head - k;
                if (row < 0 || row >= rows) continue;
                float y = row * cellPx;
                if (y < -cellPx || y > h + cellPx) continue;
                float a = baseA * (1 - k / 7f) * (k == 0 ? 1f : 0.75f);
                matrixPaint.setAlpha(Math.round(a * 255));
                c.drawText(BITS[glyphs[i][row]], x + cellPx / 2f, y + cellPx, matrixPaint);
            }
        }
    }
}
