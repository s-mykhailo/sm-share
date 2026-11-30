package com.savchenko.smshare;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Animated "Glass Drift" background: tinted screen fill + 4 independently-drifting color blobs
 * + dense columnar matrix rain, all keyed off one accent color. See UI-STYLE.md section 3.
 *
 * Hardware-friendly: soft blobs are pre-rendered alpha masks (tinted at draw time), so there is
 * no per-frame blur, and one Choreographer callback drives both the blobs and the time-based rain.
 * Matrix digits are clipped out of every on-screen glass panel so they never show sharply
 * through the frosted cards.
 */
final class BgView extends View {
    private static final String[] BITS = {"0", "1"};
    private static final int TAIL = 7;
    private static final float SOFT_FRAC = 0.10f; // soft edge radius, fraction of screen width

    private static final class Blob {
        final float diameterFrac, cxFrac, cyFrac;
        final int alphaPct, durationMs;
        final float dxFrac, dyFrac, dScale;
        float t;
        Bitmap mask;
        PorterDuffColorFilter filter;

        Blob(float diameterFrac, float cxFrac, float cyFrac, int alphaPct, int durationMs,
             float dxFrac, float dyFrac, float dScale) {
            this.diameterFrac = diameterFrac; this.cxFrac = cxFrac; this.cyFrac = cyFrac;
            this.alphaPct = alphaPct; this.durationMs = durationMs;
            this.dxFrac = dxFrac; this.dyFrac = dyFrac; this.dScale = dScale;
        }
    }

    /** Cached rounded/oval rect of a visible glass panel, in this View's coordinates. */
    private static final class GlassRegion {
        final RectF rect = new RectF();
        float radius;
        boolean oval;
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

    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int maskW;

    private final ArrayList<View> glassViews = new ArrayList<>();
    private final ArrayList<GlassRegion> glassRegions = new ArrayList<>();
    private int glassCount = 0;
    private final Path glassClip = new Path();
    private boolean structureDirty = true;
    private boolean positionDirty = true;
    private int frameNo;
    private final Rect visRect = new Rect();
    private final Rect fullRect = new Rect();
    private final int[] bgLoc = new int[2];
    private final int[] viewLoc = new int[2];
    private final int[] rootLoc = new int[2];
    private final float[] cornerRadii = new float[8];
    private final RectF fullLocal = new RectF();
    private final Path tmpClipPath = new Path();
    private final Path viewportPath = new Path();
    private ViewTreeObserver.OnScrollChangedListener scrollListener;
    private ViewTreeObserver.OnGlobalLayoutListener layoutListener;
    private boolean listenersAttached;

    private long startNanos = 0, lastNanos = 0;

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

        // Diameters are fractions of the screen WIDTH, so they stay huge on real phones.
        // Centres are placed over the upper/middle area where the glass cards live.
        blobs.add(new Blob(0.71f, 0.30f, 0.22f, 46, 16000, 0.11f, 0.05f, 1.15f));
        blobs.add(new Blob(0.63f, 0.79f, 0.47f, 38, 20000, -0.09f, 0.11f, 1.10f));
        blobs.add(new Blob(0.49f, 0.56f, 0.11f, 34, 19000, -0.08f, 0.07f, 1.20f));
        blobs.add(new Blob(0.56f, 0.43f, 0.62f, 30, 23000, 0.10f, -0.09f, 1.12f));
    }

    void setPalette(Palette p) {
        this.palette = p;
        matrixPaint.setColor(p.acc);
        int rgb = p.acc & 0x00FFFFFF;
        for (int i = 0; i < blobs.size(); i++) {
            Blob b = blobs.get(i);
            int col = (Math.round(b.alphaPct / 100f * 255f) << 24) | rgb;
            b.filter = new PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN);
        }
        invalidate();
    }

    void setMatrixOn(boolean on) {
        matrixOn = on;
        if (on) { structureDirty = true; positionDirty = true; }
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
            if (cols[i] - TAIL > rows && rnd.nextFloat() > 0.98f) cols[i] = (int) -(rnd.nextFloat() * 8);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        setupMatrix();
        if (w > 0) buildBlobMasks(w);
        structureDirty = true;
        positionDirty = true;
    }

    private void setupMatrix() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        cellPx = Gfx.dpf(getContext(), 15);
        int n = Math.max(1, (int) Math.ceil(w / cellPx));
        int rows = (int) Math.ceil(h / cellPx) + TAIL;
        cols = new float[n];
        speeds = new float[n];
        glyphs = new int[n][rows];
        for (int i = 0; i < n; i++) {
            cols[i] = rnd.nextFloat() * rows;
            speeds[i] = 0.4f + rnd.nextFloat() * 0.6f;
            for (int r = 0; r < rows; r++) glyphs[i][r] = rnd.nextFloat() > 0.5f ? 1 : 0;
        }
    }

    /** Pre-render each soft blob once per screen width into a white alpha mask. */
    private void buildBlobMasks(int w) {
        for (int i = 0; i < blobs.size(); i++) {
            Blob b = blobs.get(i);
            if (b.mask != null) { b.mask.recycle(); b.mask = null; }
            float d = b.diameterFrac * w;
            float soft = SOFT_FRAC * w;
            int px = (int) Math.max(64, Math.min(512, Math.round(d * 0.5f)));
            Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            Canvas mc = new Canvas(bmp);
            float r = px / 2f;
            float solid = Math.max(0.25f, 1f - soft / (d / 2f));
            maskPaint.setShader(new RadialGradient(r, r, r,
                    new int[]{0xFFFFFFFF, 0xF0FFFFFF, 0x00FFFFFF},
                    new float[]{0f, solid, 1f}, Shader.TileMode.CLAMP));
            mc.drawCircle(r, r, r, maskPaint);
            maskPaint.setShader(null);
            b.mask = bmp;
        }
        maskW = w;
    }

    // ---------- glass-panel holes ----------

    private void collectGlassViews() {
        glassViews.clear();
        View root = getRootView();
        if (root != null) collectGlass(root, 1f);
    }

    private void collectGlass(View v, float parentAlpha) {
        if (v.getVisibility() != VISIBLE) return;
        float a = parentAlpha * v.getAlpha();
        if (a < 0.02f) return;
        if (v != this && v.getBackground() instanceof Gfx.GlassDrawable) glassViews.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectGlass(g.getChildAt(i), a);
        }
    }

    private GlassRegion regionAt(int i) {
        while (glassRegions.size() <= i) glassRegions.add(new GlassRegion());
        return glassRegions.get(i);
    }

    /**
     * Recomputes cached panel rects and the clip path without allocating (after warm-up).
     * Each rect is intersected with the view's visible portion, so nested ScrollView/GridLayout
     * content is clipped to its actual viewport instead of its unscrolled bounds.
     */
    private void refreshGlassRegions() {
        View root = getRootView();
        if (root != null) root.getLocationOnScreen(rootLoc);
        else { rootLoc[0] = 0; rootLoc[1] = 0; }
        getLocationOnScreen(bgLoc);
        glassClip.reset();
        int out = 0;
        for (int i = 0; i < glassViews.size(); i++) {
            View v = glassViews.get(i);
            Drawable d = v.getBackground();
            if (!(d instanceof Gfx.GlassDrawable)) continue;
            if (!v.isShown() || v.getAlpha() < 0.02f) continue;
            if (!v.getGlobalVisibleRect(visRect)) continue;
            // getGlobalVisibleRect is in the root's coordinates; map it to screen coords.
            visRect.offset(rootLoc[0], rootLoc[1]);
            v.getLocationOnScreen(viewLoc);
            fullRect.set(viewLoc[0], viewLoc[1],
                    viewLoc[0] + v.getWidth(), viewLoc[1] + v.getHeight());
            if (!visRect.intersect(fullRect)) continue;
            if (coveredByOpaqueSibling(v, visRect)) continue;
            Gfx.GlassDrawable gd = (Gfx.GlassDrawable) d;
            GlassRegion r = regionAt(out);
            r.rect.set(visRect.left - bgLoc[0], visRect.top - bgLoc[1],
                    visRect.right - bgLoc[0], visRect.bottom - bgLoc[1]);
            r.radius = gd.cornerRadiusPx();
            r.oval = gd.isOvalShape();
            boolean clipped = visRect.left > fullRect.left || visRect.top > fullRect.top
                    || visRect.right < fullRect.right || visRect.bottom < fullRect.bottom;
            float rad = Math.min(r.radius,
                    Math.min(r.rect.width(), r.rect.height()) * 0.5f);
            if (r.oval && clipped) {
                fullLocal.set(fullRect.left - bgLoc[0], fullRect.top - bgLoc[1],
                        fullRect.right - bgLoc[0], fullRect.bottom - bgLoc[1]);
                tmpClipPath.reset();
                tmpClipPath.addOval(fullLocal, Path.Direction.CW);
                viewportPath.reset();
                viewportPath.addRect(r.rect, Path.Direction.CW);
                tmpClipPath.op(viewportPath, Path.Op.INTERSECT);
                glassClip.addPath(tmpClipPath);
            } else if (r.oval) {
                glassClip.addOval(r.rect, Path.Direction.CW);
            } else if (clipped) {
                // Square off the corners that the viewport cut, keep the real rounded ones.
                boolean leftCut = visRect.left > fullRect.left;
                boolean topCut = visRect.top > fullRect.top;
                boolean rightCut = visRect.right < fullRect.right;
                boolean bottomCut = visRect.bottom < fullRect.bottom;
                cornerRadii[0] = cornerRadii[1] = (leftCut || topCut) ? 0f : rad;
                cornerRadii[2] = cornerRadii[3] = (rightCut || topCut) ? 0f : rad;
                cornerRadii[4] = cornerRadii[5] = (rightCut || bottomCut) ? 0f : rad;
                cornerRadii[6] = cornerRadii[7] = (leftCut || bottomCut) ? 0f : rad;
                glassClip.addRoundRect(r.rect, cornerRadii, Path.Direction.CW);
            } else {
                glassClip.addRoundRect(r.rect, rad, rad, Path.Direction.CW);
            }
            out++;
        }
        glassCount = out;
    }

    /** True when a later-drawn sibling (or its subtree) is an opaque view covering this one. */
    private boolean coveredByOpaqueSibling(View v, Rect screenRect) {
        View child = v;
        ViewParent parent = v.getParent();
        while (parent instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) parent;
            int idx = g.indexOfChild(child);
            for (int i = idx + 1; i < g.getChildCount(); i++) {
                if (subtreeCovers(g.getChildAt(i), screenRect)) return true;
            }
            child = g;
            parent = g.getParent();
        }
        return false;
    }

    private boolean subtreeCovers(View v, Rect target) {
        if (v.getVisibility() != VISIBLE || v.getAlpha() < 0.92f) return false;
        // Cheap bounds test first: off-screen siblings (pager pages, scrolled items) are skipped
        // without walking their subtrees.
        v.getLocationOnScreen(viewLoc);
        int l = viewLoc[0], t = viewLoc[1];
        if (l >= target.right || t >= target.bottom
                || l + v.getWidth() <= target.left || t + v.getHeight() <= target.top) return false;
        Drawable d = v.getBackground();
        if (d instanceof ColorDrawable) {
            int col = ((ColorDrawable) d).getColor();
            if ((col >>> 24) == 0xFF && l <= target.left && t <= target.top
                    && l + v.getWidth() >= target.right && t + v.getHeight() >= target.bottom) {
                return true;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (subtreeCovers(g.getChildAt(i), target)) return true;
            }
        }
        return false;
    }

    /** Scroll (any view, including nested ScrollViews) and layout invalidate the cached rects. */
    private void attachListeners() {
        if (listenersAttached) return;
        ViewTreeObserver vto = getViewTreeObserver();
        if (!vto.isAlive()) return;
        if (scrollListener == null) scrollListener = () -> positionDirty = true;
        if (layoutListener == null) layoutListener = () -> { structureDirty = true; positionDirty = true; };
        vto.addOnScrollChangedListener(scrollListener);
        vto.addOnGlobalLayoutListener(layoutListener);
        listenersAttached = true;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attachListeners();
        structureDirty = true;
        positionDirty = true;
    }

    @Override protected void onDetachedFromWindow() {
        if (listenersAttached) {
            ViewTreeObserver vto = getViewTreeObserver();
            if (vto.isAlive()) {
                vto.removeOnScrollChangedListener(scrollListener);
                vto.removeOnGlobalLayoutListener(layoutListener);
            }
            listenersAttached = false;
        }
        glassViews.clear();
        glassRegions.clear();
        glassCount = 0;
        glassClip.reset();
        for (int i = 0; i < blobs.size(); i++) {
            Blob b = blobs.get(i);
            if (b.mask != null) { b.mask.recycle(); b.mask = null; }
        }
        maskW = 0;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (palette == null || w == 0 || h == 0) return;
        if (maskW != w) buildBlobMasks(w);

        bgPaint.setColor(palette.screenBg);
        c.drawRect(0, 0, w, h, bgPaint);

        int save = c.save();
        c.translate(parallax, 0);
        for (int bi = 0; bi < blobs.size(); bi++) {
            Blob b = blobs.get(bi);
            if (b.mask == null) continue;
            float d = b.diameterFrac * w;
            float cx = b.cxFrac * w + b.dxFrac * w * b.t;
            float cy = b.cyFrac * h + b.dyFrac * w * b.t;
            float scale = 1f + (b.dScale - 1f) * b.t;
            blobPaint.setColorFilter(b.filter);
            float mw = b.mask.getWidth(), mh = b.mask.getHeight();
            c.save();
            c.translate(cx, cy);
            c.scale(scale * d / mw, scale * d / mh);
            c.drawBitmap(b.mask, -mw / 2f, -mh / 2f, blobPaint);
            c.restore();
        }
        c.restoreToCount(save);

        if (matrixOn && glyphs != null) {
            frameNo++;
            attachListeners();
            // Re-collect on every layout change (runtime-added trees, e.g. the file grid after
            // the picker returns) and periodically as a fallback.
            if (structureDirty || frameNo % 15 == 0) {
                collectGlassViews();
                structureDirty = false;
                positionDirty = true;
            }
            // Safety refresh also catches translation animations (settings slide, overlays)
            // that do not fire scroll/layout callbacks.
            if (positionDirty || frameNo % 4 == 0) { refreshGlassRegions(); positionDirty = false; }
            drawMatrix(c, w, h);
        }
    }

    private void drawMatrix(Canvas c, int w, int h) {
        float baseA = palette.light ? 0.46f : 0.38f;
        matrixPaint.setTextSize(cellPx);
        matrixPaint.setColor(palette.acc);
        int rows = glyphs.length == 0 ? 0 : glyphs[0].length;
        float span = cols.length * cellPx;
        float off = parallax % span;
        if (off > 0) off -= span;
        int layer = glassCount > 0 ? c.save() : -1;
        if (layer >= 0) c.clipOutPath(glassClip);
        for (int i = 0; i < cols.length; i++) {
            float x = i * cellPx + off;
            x = ((x % span) + span) % span;
            if (x < -cellPx || x > w) continue;
            int head = (int) cols[i];
            for (int k = 0; k < TAIL; k++) {
                int row = head - k;
                if (row < 0 || row >= rows) continue;
                float y = row * cellPx;
                if (y < -cellPx || y > h + cellPx) continue;
                float a = baseA * (1 - k / (float) TAIL) * (k == 0 ? 1f : 0.75f);
                matrixPaint.setAlpha(Math.round(a * 255));
                if (rnd.nextFloat() > 0.985f) glyphs[i][row] ^= 1;
                c.drawText(BITS[glyphs[i][row]], x + cellPx / 2f, y + cellPx, matrixPaint);
            }
        }
        if (layer >= 0) c.restoreToCount(layer);
    }
}
