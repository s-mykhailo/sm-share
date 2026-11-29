package com.savchenko.smshare;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Filled vector icons re-drawn from the approved "Pulse" concept's inline SVGs (24x24 viewBox),
 * as plain android.graphics.Path shapes — no XML vector drawables, no resources needed.
 */
final class Icons {
    static final String HOME = "home", RECEIVE = "receive", SETTINGS = "settings", PLUS = "plus",
            LOCAL = "local", DIRECT = "direct", BT = "bt", BACK = "back",
            TG = "tg", GH = "gh", GLOBE = "globe";

    static Drawable drawable(String name, int color) {
        return new IconDrawable(name, color);
    }

    private static final class IconDrawable extends Drawable {
        private final String name;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconDrawable(String name, int color) {
            this.name = name;
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(color);
        }

        @Override public void draw(Canvas c) {
            RectF b = new RectF(getBounds());
            if (b.width() <= 0 || b.height() <= 0) return;
            int save = c.save();
            c.translate(b.left, b.top);
            float s = b.width() / 24f;
            c.scale(s, s);
            draw24(c, name, fill, stroke);
            c.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); stroke.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { fill.setColorFilter(cf); stroke.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        void setColor(int color) { fill.setColor(color); stroke.setColor(color); }
    }

    static void setTint(Drawable d, int color) {
        if (d instanceof IconDrawable) ((IconDrawable) d).setColor(color);
    }

    /** Draws the given icon into a 24x24 coordinate space (caller has already scaled the canvas). */
    private static void draw24(Canvas c, String name, Paint fill, Paint stroke) {
        switch (name) {
            case HOME: {
                Path p = new Path();
                p.moveTo(12, 2.8f); p.lineTo(2.5f, 11); p.lineTo(5.2f, 11); p.lineTo(5.2f, 20.2f);
                p.lineTo(10.3f, 20.2f); p.lineTo(10.3f, 14); p.lineTo(13.7f, 14); p.lineTo(13.7f, 20.2f);
                p.lineTo(18.8f, 20.2f); p.lineTo(18.8f, 11); p.lineTo(21.5f, 11); p.close();
                c.drawPath(p, fill);
                break;
            }
            case RECEIVE: {
                Path p = new Path();
                p.moveTo(11, 3); p.lineTo(13, 3); p.lineTo(13, 11.3f);
                p.lineTo(15.9f, 8.4f); p.lineTo(17.3f, 9.8f); p.lineTo(12, 15.1f);
                p.lineTo(6.7f, 9.8f); p.lineTo(8.1f, 8.4f); p.lineTo(11, 11.3f); p.close();
                c.drawPath(p, fill);
                c.drawRect(4.5f, 17, 19.5f, 19.2f, fill);
                break;
            }
            case PLUS: {
                RectF v = new RectF(10.6f, 4.5f, 13.4f, 19.5f);
                c.drawRoundRect(v, 1.4f, 1.4f, fill);
                RectF h = new RectF(4.5f, 10.6f, 19.5f, 13.4f);
                c.drawRoundRect(h, 1.4f, 1.4f, fill);
                break;
            }
            case SETTINGS: {
                int a = fill.getAlpha();
                fill.setAlpha(Math.round(a * 0.35f));
                c.drawRoundRect(new RectF(4, 6.2f, 20, 8.2f), 1, 1, fill);
                c.drawRoundRect(new RectF(4, 15.2f, 20, 17.2f), 1, 1, fill);
                fill.setAlpha(a);
                c.drawCircle(9, 7.2f, 2.6f, fill);
                c.drawCircle(16, 16.2f, 2.6f, fill);
                break;
            }
            case BACK: {
                Path p = new Path();
                p.moveTo(14.7f, 4.7f); p.lineTo(7.4f, 12); p.lineTo(14.7f, 19.3f);
                p.lineTo(16.1f, 17.9f); p.lineTo(10.2f, 12); p.lineTo(16.1f, 6.1f); p.close();
                c.drawPath(p, fill);
                break;
            }
            case LOCAL: {
                c.drawCircle(12, 17, 1.7f, fill);
                stroke.setStrokeWidth(2.3f);
                RectF r1 = new RectF(6.9f, 9.6f, 17.1f, 19.8f);
                c.drawArc(r1, 200, 140, false, stroke);
                RectF r2 = new RectF(3.4f, 4.6f, 20.6f, 21.8f);
                c.drawArc(r2, 205, 130, false, stroke);
                break;
            }
            case DIRECT: {
                int a = fill.getAlpha();
                fill.setAlpha(Math.round(a * 0.55f));
                c.drawRoundRect(new RectF(3, 9.2f, 14, 14.8f), 2.8f, 2.8f, fill);
                fill.setAlpha(a);
                c.drawRoundRect(new RectF(10, 9.2f, 21, 14.8f), 2.8f, 2.8f, fill);
                break;
            }
            case BT: {
                Path p = new Path();
                p.moveTo(11, 2.3f); p.lineTo(11, 9.4f); p.lineTo(7.6f, 6); p.lineTo(6.2f, 7.4f);
                p.lineTo(10.8f, 12); p.lineTo(6.2f, 16.6f); p.lineTo(7.6f, 18); p.lineTo(11, 14.6f);
                p.lineTo(11, 21.7f); p.lineTo(17.1f, 16.7f); p.lineTo(12.7f, 13); p.lineTo(17.1f, 9.3f); p.close();
                c.drawPath(p, fill);
                break;
            }
            case TG: {
                Path p = new Path();
                p.moveTo(21, 4); p.lineTo(3, 11.3f); p.lineTo(7.4f, 12.7f); p.lineTo(9.1f, 18);
                p.lineTo(11.1f, 15.5f); p.lineTo(15.7f, 18.9f); p.close();
                c.drawPath(p, fill);
                break;
            }
            case GH: {
                c.drawCircle(12, 11.3f, 8.4f, fill);
                Path ears = new Path();
                ears.addCircle(7.3f, 18.5f, 1.6f, Path.Direction.CW);
                ears.addCircle(16.7f, 18.5f, 1.6f, Path.Direction.CW);
                c.drawPath(ears, fill);
                break;
            }
            case GLOBE: {
                stroke.setStrokeWidth(1.5f);
                c.drawCircle(12, 12, 9, stroke);
                c.drawLine(3, 12, 21, 12, stroke);
                c.drawOval(new RectF(7.2f, 3, 16.8f, 21), stroke);
                break;
            }
            default: break;
        }
    }
}
