package com.savchenko.smshare;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** The active-mode "pulse-ic": a glass circle with icon, plus two expanding/fading ping rings. */
final class PulseIconView extends View {
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint circleBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float circleRadius;
    private Drawable icon;
    private String iconName;
    private Palette palette;
    private ValueAnimator anim;
    private float phase; // 0..1 over 2.2s, second ring offset by 0.5 (1.1s of 2.2s)

    PulseIconView(Context ctx) {
        super(ctx);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Gfx.dpf(ctx, 1.5f));
        circleRadius = Gfx.dpf(ctx, 46f);
    }

    void setPalette(Palette p) {
        this.palette = p;
        if (icon != null) Icons.setTint(icon, p.acc);
        invalidate();
    }

    void setIcon(String name) {
        iconName = name;
        icon = Icons.drawable(name, palette != null ? palette.acc : Prefs.DEFAULT_ACCENT);
        invalidate();
    }

    void startPulsing() {
        if (anim != null) return;
        if (iconName != null && icon == null) setIcon(iconName);
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(2200);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { phase = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    void stopPulsing() {
        if (anim != null) { anim.cancel(); anim = null; }
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (palette == null || w == 0 || h == 0) return;
        float cx = w / 2f, cy = h / 2f, r = Math.min(circleRadius, Math.min(w, h) / 2f);

        circleBg.setColor(palette.accAlpha(16));
        c.drawCircle(cx, cy, r, circleBg);

        ringPaint.setColor(palette.accAlpha(55));
        drawRing(c, cx, cy, r, phase);
        drawRing(c, cx, cy, r, (phase + 0.5f) % 1f);

        if (icon != null) {
            int iw = Math.round(r * 0.74f), ih = iw;
            icon.setBounds(Math.round(cx - iw / 2f), Math.round(cy - ih / 2f), Math.round(cx + iw / 2f), Math.round(cy + ih / 2f));
            icon.draw(c);
        }
    }

    private void drawRing(Canvas c, float cx, float cy, float r, float t) {
        float scale = 1f + 0.9f * t;
        float alpha = 0.8f * (1f - t);
        ringPaint.setAlpha(Math.round(alpha * 255));
        c.drawCircle(cx, cy, r * scale, ringPaint);
    }
}
