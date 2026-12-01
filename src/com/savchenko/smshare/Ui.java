package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Shared, allocation-free themed views for the programmatic Pulse UI. */
interface Themed {
    void applyPalette(Palette p);

    static void applyTree(View v, Palette p) {
        if (v instanceof Themed) ((Themed) v).applyPalette(p);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) applyTree(g.getChildAt(i), p);
        }
    }
}

/** TextView that owns a semantic color token and is re-tinted whenever the palette changes. */
class ThemedTextView extends TextView implements Themed {
    static final int FG = 0, MUTE = 1, DIM = 2, ACC = 3;

    private final int role;
    private final float glassRadiusDp;

    ThemedTextView(Context ctx, int role) { this(ctx, role, 0f); }

    ThemedTextView(Context ctx, int role, float glassRadiusDp) {
        super(ctx);
        this.role = role;
        this.glassRadiusDp = glassRadiusDp;
        if (glassRadiusDp > 0) setGravity(Gravity.CENTER);
    }

    static int color(Palette p, int role) {
        switch (role) {
            case MUTE: return p.fgMute;
            case DIM: return p.fgDim;
            case ACC: return p.acc;
            default: return p.fg;
        }
    }

    @Override public void applyPalette(Palette p) {
        setTextColor(color(p, role));
        if (glassRadiusDp > 0) setBackground(Gfx.glass(getContext(), p, glassRadiusDp, false));
    }
}

/** A glass circle/chip with a pre-built vector icon; no drawable or paint allocation per frame. */
class GlassIconView extends View implements Themed {
    static final int CIRCLE = 0, CHIP = 1, NONE = 2;
    static final int ACCENT = 0, FG_DIM = 1, FG = 2;

    private final Drawable icon;
    private final int padDp, style, tint;

    GlassIconView(Context ctx, String name, int padDp, int style, int tint) {
        super(ctx);
        this.padDp = padDp;
        this.style = style;
        this.tint = tint;
        icon = Icons.drawable(name, Prefs.DEFAULT_ACCENT);
    }

    @Override public void applyPalette(Palette p) {
        int color = tint == ACCENT ? p.acc : tint == FG ? p.fg : p.fgDim;
        Icons.setTint(icon, color);
        Context ctx = getContext();
        if (style == CIRCLE) {
            setBackground(Gfx.glassCircle(ctx, p));
        } else if (style == CHIP) {
            setBackground(Shapes.fill(ctx, p.accAlpha(20), 9));
        } else {
            setBackground(null);
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        int pad = Gfx.dp(getContext(), padDp);
        icon.setBounds(pad, pad, w - pad, h - pad);
        icon.draw(c);
    }
}

/** The floating "+" action button: 74dp glass circle, accent ring and 30dp plus. */
class FabView extends View implements Themed {
    private final Drawable plus;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int plusPadDp;
    private final android.graphics.RectF ringRect = new android.graphics.RectF();
    private final android.graphics.Path ringPath = new android.graphics.Path();
    private Palette palette;

    FabView(Context ctx, int plusPadDp) {
        super(ctx);
        this.plusPadDp = plusPadDp;
        plus = Icons.drawable(Icons.PLUS, Prefs.DEFAULT_ACCENT);
        ring.setStyle(Paint.Style.STROKE);
        setElevation(Gfx.dpf(ctx, 9));
    }

    @Override public void applyPalette(Palette p) {
        palette = p;
        Context ctx = getContext();
        setBackground(Gfx.glassCircle(ctx, p));
        Icons.setTint(plus, p.acc);
        ring.setColor(p.accAlpha(38));
        ring.setStrokeWidth(Gfx.dpf(ctx, 1f));
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        int pad = Gfx.dp(getContext(), plusPadDp);
        plus.setBounds(pad, pad, w - pad, h - pad);
        plus.draw(c);
        if (palette != null) {
            float inset = Gfx.dpf(getContext(), 0.8f);
            ringRect.set(inset, inset, w - inset, h - inset);
            Shapes.draw(c, ringPath, ringRect, Shapes.pill(ringRect), ring);
        }
    }
}
