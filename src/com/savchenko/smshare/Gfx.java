package com.savchenko.smshare;

import android.content.Context;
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

    /** A translucent rounded "glass" panel background: fill + 1dp border, matching Palette tokens. */
    static GradientDrawable glass(Context c, Palette p, float radiusDp, boolean strong) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dpf(c, radiusDp));
        d.setColor(strong ? p.panelBgStrong : p.panelBg);
        d.setStroke(dp(c, 1), p.panelBd);
        return d;
    }

    static GradientDrawable glassCircle(Context c, Palette p) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(p.panelBg);
        d.setStroke(dp(c, 1), p.panelBd);
        return d;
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
