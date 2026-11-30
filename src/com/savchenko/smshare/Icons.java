package com.savchenko.smshare;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Filled vector icons re-drawn from the approved "Pulse" concept's inline SVGs (24x24 viewBox),
 * as plain android.graphics.Path shapes — no XML vector drawables, no resources needed.
 * All geometry is built once per drawable so drawing never allocates.
 */
final class Icons {
    static final String HOME = "home", RECEIVE = "receive", SETTINGS = "settings", PLUS = "plus",
            LOCAL = "local", DIRECT = "direct", BT = "bt", BACK = "back",
            TG = "tg", GH = "gh", GLOBE = "globe", CLOSE = "close";

    static Drawable drawable(String name, int color) {
        return new IconDrawable(name, color);
    }

    static final class IconDrawable extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path fillPath = new Path();
        private final Path dimPath = new Path();
        private final Path strokePath = new Path();
        private float dimFactor;
        private int color, alpha = 255;

        IconDrawable(String name, int color) {
            fill.setStyle(Paint.Style.FILL);
            dim.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            build(name);
            setColor(color);
        }

        private void build(String name) {
            switch (name) {
                case HOME: {
                    Path p = fillPath;
                    p.moveTo(12, 2.8f); p.lineTo(2.5f, 11); p.lineTo(5.2f, 11); p.lineTo(5.2f, 20.2f);
                    p.lineTo(10.3f, 20.2f); p.lineTo(10.3f, 14); p.lineTo(13.7f, 14); p.lineTo(13.7f, 20.2f);
                    p.lineTo(18.8f, 20.2f); p.lineTo(18.8f, 11); p.lineTo(21.5f, 11); p.close();
                    break;
                }
                case RECEIVE: {
                    Path p = fillPath;
                    p.moveTo(11, 3); p.lineTo(13, 3); p.lineTo(13, 11.3f);
                    p.lineTo(15.9f, 8.4f); p.lineTo(17.3f, 9.8f); p.lineTo(12, 15.1f);
                    p.lineTo(6.7f, 9.8f); p.lineTo(8.1f, 8.4f); p.lineTo(11, 11.3f); p.close();
                    p.addRect(4.5f, 17, 19.5f, 19.2f, Path.Direction.CW);
                    break;
                }
                case PLUS: {
                    fillPath.addRoundRect(new RectF(10.6f, 4.5f, 13.4f, 19.5f), 1.4f, 1.4f, Path.Direction.CW);
                    fillPath.addRoundRect(new RectF(4.5f, 10.6f, 19.5f, 13.4f), 1.4f, 1.4f, Path.Direction.CW);
                    break;
                }
                case SETTINGS: {
                    dimPath.addRoundRect(new RectF(4, 6.2f, 20, 8.2f), 1, 1, Path.Direction.CW);
                    dimPath.addRoundRect(new RectF(4, 15.2f, 20, 17.2f), 1, 1, Path.Direction.CW);
                    fillPath.addCircle(9, 7.2f, 2.6f, Path.Direction.CW);
                    fillPath.addCircle(16, 16.2f, 2.6f, Path.Direction.CW);
                    dimFactor = 0.35f;
                    break;
                }
                case BACK: {
                    Path p = fillPath;
                    p.moveTo(14.7f, 4.7f); p.lineTo(7.4f, 12); p.lineTo(14.7f, 19.3f);
                    p.lineTo(16.1f, 17.9f); p.lineTo(10.2f, 12); p.lineTo(16.1f, 6.1f); p.close();
                    break;
                }
                case LOCAL: {
                    fillPath.addCircle(12, 17, 1.7f, Path.Direction.CW);
                    stroke.setStrokeWidth(2.3f);
                    strokePath.arcTo(new RectF(6.9f, 9.6f, 17.1f, 19.8f), 200, 140, true);
                    strokePath.arcTo(new RectF(3.4f, 4.6f, 20.6f, 21.8f), 205, 130, true);
                    break;
                }
                case DIRECT: {
                    dimPath.addRoundRect(new RectF(3, 9.2f, 14, 14.8f), 2.8f, 2.8f, Path.Direction.CW);
                    fillPath.addRoundRect(new RectF(10, 9.2f, 21, 14.8f), 2.8f, 2.8f, Path.Direction.CW);
                    dimFactor = 0.55f;
                    break;
                }
                case BT: {
                    Path p = fillPath;
                    p.moveTo(11, 2.3f); p.lineTo(11, 9.4f); p.lineTo(7.6f, 6); p.lineTo(6.2f, 7.4f);
                    p.lineTo(10.8f, 12); p.lineTo(6.2f, 16.6f); p.lineTo(7.6f, 18); p.lineTo(11, 14.6f);
                    p.lineTo(11, 21.7f); p.lineTo(17.1f, 16.7f); p.lineTo(12.7f, 13); p.lineTo(17.1f, 9.3f); p.close();
                    break;
                }
                case TG: {
                    Path p = fillPath;
                    p.moveTo(21, 4); p.lineTo(3, 11.3f); p.lineTo(7.4f, 12.7f); p.lineTo(9.1f, 18);
                    p.lineTo(11.1f, 15.5f); p.lineTo(15.7f, 18.9f); p.close();
                    break;
                }
                case GH: {
                    // GitHub mark (Octocat silhouette), 24x24.
                    Path p = fillPath;
                    p.moveTo(12.000f, 0.297f);
                    p.cubicTo(5.370f, 0.297f, 0.000f, 5.670f, 0.000f, 12.297f);
                    p.cubicTo(0.000f, 17.600f, 3.438f, 22.097f, 8.205f, 23.682f);
                    p.cubicTo(8.805f, 23.795f, 9.025f, 23.424f, 9.025f, 23.105f);
                    p.cubicTo(9.025f, 22.820f, 9.015f, 22.065f, 9.010f, 21.065f);
                    p.cubicTo(5.672f, 21.789f, 4.968f, 19.455f, 4.968f, 19.455f);
                    p.cubicTo(4.422f, 18.070f, 3.633f, 17.700f, 3.633f, 17.700f);
                    p.cubicTo(2.546f, 16.956f, 3.717f, 16.971f, 3.717f, 16.971f);
                    p.cubicTo(4.922f, 17.055f, 5.555f, 18.207f, 5.555f, 18.207f);
                    p.cubicTo(6.625f, 20.042f, 8.364f, 19.512f, 9.050f, 19.205f);
                    p.cubicTo(9.158f, 18.429f, 9.467f, 17.900f, 9.810f, 17.600f);
                    p.cubicTo(7.145f, 17.300f, 4.344f, 16.268f, 4.344f, 11.670f);
                    p.cubicTo(4.344f, 10.360f, 4.809f, 9.290f, 5.579f, 8.450f);
                    p.cubicTo(5.444f, 8.147f, 5.039f, 6.927f, 5.684f, 5.274f);
                    p.cubicTo(5.684f, 5.274f, 6.689f, 4.952f, 8.984f, 6.504f);
                    p.cubicTo(9.944f, 6.237f, 10.964f, 6.105f, 11.984f, 6.099f);
                    p.cubicTo(13.004f, 6.105f, 14.024f, 6.237f, 14.984f, 6.504f);
                    p.cubicTo(17.264f, 4.952f, 18.269f, 5.274f, 18.269f, 5.274f);
                    p.cubicTo(18.914f, 6.927f, 18.509f, 8.147f, 18.389f, 8.450f);
                    p.cubicTo(19.154f, 9.290f, 19.619f, 10.360f, 19.619f, 11.670f);
                    p.cubicTo(19.619f, 16.280f, 16.814f, 17.295f, 14.144f, 17.590f);
                    p.cubicTo(14.564f, 17.950f, 14.954f, 18.686f, 14.954f, 19.810f);
                    p.cubicTo(14.954f, 21.416f, 14.939f, 22.706f, 14.939f, 23.096f);
                    p.cubicTo(14.939f, 23.411f, 15.149f, 23.786f, 15.764f, 23.666f);
                    p.cubicTo(20.565f, 22.092f, 24.000f, 17.592f, 24.000f, 12.297f);
                    p.cubicTo(24.000f, 5.670f, 18.627f, 0.297f, 12.000f, 0.297f);
                    break;
                }
                case GLOBE: {
                    stroke.setStrokeWidth(1.5f);
                    strokePath.addCircle(12, 12, 9, Path.Direction.CW);
                    strokePath.moveTo(3, 12); strokePath.lineTo(21, 12);
                    strokePath.addOval(new RectF(7.2f, 3, 16.8f, 21), Path.Direction.CW);
                    break;
                }
                case CLOSE: {
                    stroke.setStrokeWidth(1.4f);
                    strokePath.moveTo(6, 6); strokePath.lineTo(18, 18);
                    strokePath.moveTo(18, 6); strokePath.lineTo(6, 18);
                    break;
                }
                default: break;
            }
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            // Always fit the 24x24 art in a centred square: a non-square (e.g. partially
            // re-measured) view must not stretch or clip the icon.
            float s = Math.min(b.width(), b.height()) / 24f;
            float dx = b.left + (b.width() - 24f * s) / 2f;
            float dy = b.top + (b.height() - 24f * s) / 2f;
            int save = c.save();
            c.translate(dx, dy);
            c.scale(s, s);
            if (!dimPath.isEmpty()) c.drawPath(dimPath, dim);
            if (!fillPath.isEmpty()) c.drawPath(fillPath, fill);
            if (!strokePath.isEmpty()) c.drawPath(strokePath, stroke);
            c.restoreToCount(save);
        }

        @Override public void setAlpha(int a) { alpha = a; applyAlpha(); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            fill.setColorFilter(cf); dim.setColorFilter(cf); stroke.setColorFilter(cf);
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        int tint() { return color; }

        void setColor(int c) {
            color = c;
            fill.setColor(c);
            dim.setColor(c);
            stroke.setColor(c);
            applyAlpha();
        }

        private void applyAlpha() {
            fill.setAlpha(alpha);
            stroke.setAlpha(alpha);
            dim.setAlpha(Math.round(alpha * dimFactor));
        }
    }

    static void setTint(Drawable d, int color) {
        if (d instanceof IconDrawable) ((IconDrawable) d).setColor(color);
    }

    static int tint(Drawable d) {
        return d instanceof IconDrawable ? ((IconDrawable) d).tint() : 0;
    }
}
