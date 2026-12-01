package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** Small view/drawable helpers shared across the Pulse UI. */
final class Gfx {
    private Gfx() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /** A translucent "glass" panel background that follows the user's corner settings. */
    static Drawable glass(Context c, Palette p, float radiusDp, boolean strong) {
        return new GlassDrawable(c, p, radiusDp, strong, false);
    }

    static Drawable glassCircle(Context c, Palette p) {
        return new GlassDrawable(c, p, 0f, false, true);
    }

    /**
     * Layered glass finish: fill, diagonal sheen, light-catching border and inset highlight.
     * Draws nothing outside its shape: an outer shadow only showed up as dark corner wedges.
     */
    static final class GlassDrawable extends Drawable {
        private final boolean pill, light;
        private final float radiusPx, hairline;
        private final int highlight;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final RectF tmp = new RectF();
        private final Path path = new Path();

        private GlassDrawable(Context c, Palette p, float radiusDp, boolean strong, boolean pill) {
            this.pill = pill;
            this.light = p.light;
            radiusPx = dpf(c, radiusDp);
            hairline = dpf(c, 1.2f);
            highlight = p.panelHi;
            fillPaint.setColor(strong ? p.panelBgStrong : p.panelBg);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(hairline);
            highlightPaint.setStyle(Paint.Style.STROKE);
            highlightPaint.setStrokeWidth(hairline);
        }

        /** Corner size for the given rect under the current corner settings. */
        float corner(RectF r) { return pill ? Shapes.pill(r) : Shapes.radius(radiusPx, r); }

        @Override protected void onBoundsChange(Rect b) {
            bounds.set(b);
            int sheenHi = (light ? 0x3C : 0x26) << 24 | 0x00FFFFFF;
            int sheenMid = (light ? 0x16 : 0x0C) << 24 | 0x00FFFFFF;
            sheenPaint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{sheenHi, sheenMid, 0x00FFFFFF}, new float[]{0f, 0.42f, 1f},
                    Shader.TileMode.CLAMP));
            // Light theme gets a violet lower edge so panels stay separated without a shadow.
            borderPaint.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    new int[]{light ? 0xF0FFFFFF : 0x5CFFFFFF, light ? 0x2E4C35A0 : 0x12FFFFFF},
                    null, Shader.TileMode.CLAMP));
            highlightPaint.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * 0.62f,
                    new int[]{highlight, highlight & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            if (bounds.isEmpty()) return;
            float r = corner(bounds);
            Shapes.draw(c, path, bounds, r, fillPaint);
            Shapes.draw(c, path, bounds, r, sheenPaint);
            tmp.set(bounds);
            tmp.inset(hairline / 2f, hairline / 2f);
            Shapes.draw(c, path, tmp, Math.max(0f, r - hairline / 2f), borderPaint);
            tmp.set(bounds);
            tmp.inset(hairline * 1.5f, hairline * 1.5f);
            Shapes.draw(c, path, tmp, Math.max(0f, r - hairline * 1.5f), highlightPaint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        // No elevation shadow either: it would show through the translucent fill.
        @Override public void getOutline(Outline outline) { outline.setEmpty(); }
    }

    /** scale(.93-.97) press feedback used throughout the concept (.mode:active, .fab:active). */
    static void pressScale(View v, float downScale) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(downScale).scaleY(downScale).setDuration(100).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
                    break;
                default: break;
            }
            return false;
        });
    }
}
