package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** User-selected corner style (rounded or cut) and radius scale, shared by every panel. */
final class Shapes {
    static final int ROUND = 0, CUT = 1;
    static final float MAX_SCALE = 2.2f;

    static int style = ROUND;
    static float scale = 1f;

    private Shapes() {}

    static void load(Context c) {
        style = Prefs.cornerStyle(c);
        scale = Prefs.cornerScale(c);
    }

    /** Corner size of a panel whose design radius is basePx. */
    static float radius(float basePx, RectF r) {
        return Math.max(0f, Math.min(basePx * scale, Math.min(r.width(), r.height()) / 2f));
    }

    /** Corner size of a pill / circle: fully round at 100% and above, squarer below. */
    static float pill(RectF r) {
        return Math.max(0f, Math.min(r.width(), r.height()) / 2f * Math.min(1f, scale));
    }

    /** Appends the shape to path; corners marked in square (TL=1, TR=2, BR=4, BL=8) stay sharp. */
    static void add(Path path, RectF r, float rad, int square) {
        float tl = (square & 1) != 0 ? 0 : rad, tr = (square & 2) != 0 ? 0 : rad;
        float br = (square & 4) != 0 ? 0 : rad, bl = (square & 8) != 0 ? 0 : rad;
        if (style == CUT) {
            // A cut as long as the radius turns pills into diamonds, so keep it a bit shorter.
            tl *= 0.75f; tr *= 0.75f; br *= 0.75f; bl *= 0.75f;
            path.moveTo(r.left + tl, r.top);
            path.lineTo(r.right - tr, r.top);
            path.lineTo(r.right, r.top + tr);
            path.lineTo(r.right, r.bottom - br);
            path.lineTo(r.right - br, r.bottom);
            path.lineTo(r.left + bl, r.bottom);
            path.lineTo(r.left, r.bottom - bl);
            path.lineTo(r.left, r.top + tl);
            path.close();
        } else {
            path.addRoundRect(r, new float[]{tl, tl, tr, tr, br, br, bl, bl}, Path.Direction.CW);
        }
    }

    static void draw(Canvas c, Path scratch, RectF r, float rad, Paint paint) {
        scratch.rewind();
        add(scratch, r, rad, 0);
        c.drawPath(scratch, paint);
    }

    /** Flat fill following the current corner style (not a glass panel). */
    static Drawable fill(Context ctx, int color, float radiusDp) {
        final float base = Gfx.dpf(ctx, radiusDp);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        return new Drawable() {
            private final Path path = new Path();
            private final RectF r = new RectF();
            @Override public void draw(Canvas c) {
                r.set(getBounds());
                Shapes.draw(c, path, r, Shapes.radius(base, r), paint);
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
}
