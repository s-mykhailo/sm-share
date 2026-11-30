package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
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

    /**
     * A translucent rounded "glass" panel background: fill + 1.2dp border, matching Palette tokens.
     * The concrete drawable layers a diagonal sheen, a bright top light edge, an inset highlight
     * and a light-catching border (bright top, faint bottom) so the low-alpha fill reads as frosted
     * glass without a per-frame backdrop blur. Gradients are rebuilt only when the bounds change.
     */
    static GradientDrawable glass(Context c, Palette p, float radiusDp, boolean strong) {
        return new GlassDrawable(c, p, radiusDp, strong, false);
    }

    static GradientDrawable glassCircle(Context c, Palette p) {
        return new GlassDrawable(c, p, 0f, false, true);
    }

    /** GradientDrawable subclass that paints the layered glass finish described in the concept. */
    static final class GlassDrawable extends GradientDrawable {
        private final boolean oval, light;
        private final float radiusPx, hairline, shadowDrop;
        private final int borderTop, borderBottom, highlight, shadowColor;

        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gleamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final RectF tmp = new RectF();
        private float builtLeft, builtTop, builtRight, builtBottom;
        private boolean built;
        private float gleamInset;

        private GlassDrawable(Context c, Palette p, float radiusDp, boolean strong, boolean oval) {
            this.oval = oval;
            this.light = p.light;
            radiusPx = dpf(c, radiusDp);
            hairline = dpf(c, 1.2f);
            shadowDrop = dpf(c, 2.5f);
            // Bright light-catching top border that fades to a faint bottom edge.
            borderTop = light ? 0xE8FFFFFF : 0x5CFFFFFF;
            borderBottom = light ? 0x26FFFFFF : 0x12FFFFFF;
            highlight = p.panelHi;
            shadowColor = p.panelShadow;

            setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
            setCornerRadius(radiusPx);
            setColor(strong ? p.panelBgStrong : p.panelBg);
            // keep the 1dp background padding / outline inset the old stroke provided;
            // the visible light-catching border is painted in draw() with a gradient.
            setStroke(dp(c, 1), 0x00000000);

            sheenPaint.setStyle(Paint.Style.FILL);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(hairline);
            highlightPaint.setStyle(Paint.Style.STROKE);
            highlightPaint.setStrokeWidth(hairline);
            gleamPaint.setStyle(Paint.Style.STROKE);
            gleamPaint.setStrokeWidth(dpf(c, 1.4f));
            gleamInset = hairline * 1.4f;
            shadowPaint.setStyle(Paint.Style.STROKE);
            shadowPaint.setColor(shadowColor);
        }

        /** Corner radius in pixels; 0 for the circular variant. Used to cut matrix holes. */
        float cornerRadiusPx() { return radiusPx; }

        /** True for the circular glass variant (e.g. the FAB / icon circles). */
        boolean isOvalShape() { return oval; }

        private void build(Rect b) {
            bounds.set(b);
            builtLeft = b.left; builtTop = b.top; builtRight = b.right; builtBottom = b.bottom;
            // noticeable diagonal sheen: strongest at the top-left, gone by the bottom-right
            int sheenHi = (light ? 0x3C : 0x26) << 24 | 0x00FFFFFF;
            int sheenMid = (light ? 0x16 : 0x0C) << 24 | 0x00FFFFFF;
            sheenPaint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{sheenHi, sheenMid, 0x00FFFFFF}, new float[]{0f, 0.42f, 1f},
                    Shader.TileMode.CLAMP));
            // border: brightest at the top edge, fainter towards the bottom
            borderPaint.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    new int[]{borderTop, borderBottom}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            // inner highlight hugging the top edge, fading out towards the middle
            highlightPaint.setShader(new LinearGradient(0, b.top, 0, b.top + (b.bottom - b.top) * 0.62f,
                    new int[]{highlight, highlight & 0x00FFFFFF}, new float[]{0f, 1f},
                    Shader.TileMode.CLAMP));
            // bright horizontal light edge just under the top border (rect panels only)
            float gr = Math.max(0f, radiusPx * 0.6f);
            int gleam = light ? 0xC0FFFFFF : 0x5AFFFFFF;
            if (b.right - gr > b.left + gr) {
                gleamPaint.setShader(new LinearGradient(b.left + gr, 0, b.right - gr, 0,
                        new int[]{0x00FFFFFF, gleam, gleam, 0x00FFFFFF},
                        new float[]{0f, 0.18f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            } else {
                gleamPaint.setShader(null);
                gleamPaint.setColor(gleam);
            }
            built = true;
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.width() == 0 || b.height() == 0) return;
            if (!built || builtLeft != b.left || builtTop != b.top
                    || builtRight != b.right || builtBottom != b.bottom) build(b);
            if ((shadowColor >>> 24) != 0) drawShadow(c);
            super.draw(c); // translucent fill

            if (oval) c.drawOval(bounds, sheenPaint);
            else c.drawRoundRect(bounds, radiusPx, radiusPx, sheenPaint);

            tmp.set(bounds);
            tmp.inset(hairline / 2f, hairline / 2f);
            float edgeRadius = Math.max(0f, radiusPx - hairline / 2f);
            if (oval) c.drawOval(tmp, borderPaint);
            else c.drawRoundRect(tmp, edgeRadius, edgeRadius, borderPaint);

            tmp.set(bounds);
            tmp.inset(hairline * 1.5f, hairline * 1.5f);
            float hiRadius = Math.max(0f, radiusPx - hairline * 1.5f);
            if (oval) c.drawOval(tmp, highlightPaint);
            else c.drawRoundRect(tmp, hiRadius, hiRadius, highlightPaint);

            if (!oval) {
                float y = bounds.top + gleamInset;
                c.drawLine(bounds.left + Math.max(0f, radiusPx * 0.6f), y,
                        bounds.right - Math.max(0f, radiusPx * 0.6f), y, gleamPaint);
            }
        }

        /** Soft violet shadow (light theme): a few expanding strokes just outside the shape edge. */
        private void drawShadow(Canvas c) {
            int baseAlpha = shadowColor >>> 24;
            shadowPaint.setAlpha(Math.max(2, baseAlpha / 4));
            float spread = hairline * 2.4f;
            for (int i = 3; i >= 1; i--) {
                float grow = spread * i;
                tmp.set(bounds);
                tmp.inset(-grow, -grow);
                tmp.offset(0f, shadowDrop);
                shadowPaint.setStrokeWidth(grow * 1.4f);
                float r = Math.max(0f, radiusPx + grow);
                if (oval) c.drawOval(tmp, shadowPaint);
                else c.drawRoundRect(tmp, r, r, shadowPaint);
            }
        }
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
