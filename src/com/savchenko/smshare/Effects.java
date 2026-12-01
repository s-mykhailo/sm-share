package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.Random;

/** Particle backgrounds (everything except the matrix rain), tinted with the accent color. */
final class Effects {
    static final int OFF = 0, MATRIX = 1, BUBBLES = 2, SNOW = 3, LEAVES = 4, RAIN = 5, FIREFLIES = 6;
    static final String[] NAMES = {"Вимкнено", "Матриця", "Бульбашки", "Сніг", "Листя", "Дощ", "Світлячки"};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leaf = new Path();
    private final Random rnd = new Random();
    private final float dp;

    private int type = OFF, w, h, n;
    private float[] x, y, size, speed, phase, spin;
    private float time;

    Effects(Context ctx) {
        dp = Gfx.dpf(ctx, 1);
        paint.setStrokeCap(Paint.Cap.ROUND);
        // Unit leaf pointing up, scaled per particle.
        leaf.moveTo(0, -1f);
        leaf.cubicTo(0.75f, -0.55f, 0.7f, 0.35f, 0, 0.85f);
        leaf.cubicTo(-0.7f, 0.35f, -0.75f, -0.55f, 0, -1f);
        leaf.close();
    }

    void set(int newType, int width, int height) {
        if (newType == type && width == w && height == h) return;
        type = newType; w = width; h = height;
        n = type == BUBBLES ? 26 : type == SNOW ? 90 : type == LEAVES ? 22
                : type == RAIN ? 110 : type == FIREFLIES ? 34 : 0;
        if (w <= 0 || h <= 0) n = 0;
        x = new float[n]; y = new float[n]; size = new float[n];
        speed = new float[n]; phase = new float[n]; spin = new float[n];
        for (int i = 0; i < n; i++) spawn(i, rnd.nextFloat() * h);
    }

    private void spawn(int i, float atY) {
        x[i] = rnd.nextFloat() * w;
        y[i] = atY;
        float k = rnd.nextFloat();
        phase[i] = rnd.nextFloat() * 6.283f;
        spin[i] = (rnd.nextFloat() - 0.5f) * 90f;
        switch (type) {
            case BUBBLES: size[i] = (4 + 14 * k * k) * dp; speed[i] = (22 + 40 * k) * dp; break;
            case SNOW: size[i] = (1.2f + 3.6f * k * k) * dp; speed[i] = (18 + 40 * k) * dp; break;
            case LEAVES: size[i] = (7 + 8 * k) * dp; speed[i] = (28 + 30 * k) * dp; break;
            case RAIN: size[i] = (9 + 16 * k) * dp; speed[i] = (420 + 300 * k) * dp; break;
            default: size[i] = (1.6f + 2f * k) * dp; speed[i] = (8 + 14 * k) * dp; break;
        }
    }

    void advance(float dt) {
        time += dt;
        for (int i = 0; i < n; i++) {
            float margin = size[i] * 2;
            if (type == FIREFLIES) {
                phase[i] += dt * (0.3f + (i % 5) * 0.1f);
                x[i] += (float) Math.cos(phase[i] * 1.7f + i) * speed[i] * dt;
                y[i] += (float) Math.sin(phase[i] * 1.3f + i) * speed[i] * dt;
                x[i] = (x[i] + w) % w;
                y[i] = (y[i] + h) % h;
                continue;
            }
            if (type == BUBBLES) {
                y[i] -= speed[i] * dt;
                if (y[i] < -margin) spawn(i, h + margin);
            } else {
                y[i] += speed[i] * dt;
                if (type == RAIN) x[i] -= speed[i] * 0.18f * dt;
                if (y[i] > h + margin) spawn(i, -margin);
                if (x[i] < -margin) x[i] += w + margin * 2;
            }
            if (type != RAIN) x[i] += (float) Math.sin(time * 1.3f + phase[i]) * (type == LEAVES ? 28 : 11) * dp * dt;
        }
    }

    void draw(Canvas c, Palette p) {
        int rgb = p.acc & 0x00FFFFFF;
        // Highlights lean towards white on dark; on light they stay the (darkened) accent.
        int pale = p.light ? rgb : Palette.mix(p.acc, 0xFFFFFFFF, 40) & 0x00FFFFFF;
        float boost = p.light ? 1.25f : 1f;
        for (int i = 0; i < n; i++) {
            float px = x[i], py = y[i], s = size[i];
            switch (type) {
                case BUBBLES:
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(argb(0.10f * boost, rgb));
                    c.drawCircle(px, py, s, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.3f * dp);
                    paint.setColor(argb(0.52f * boost, rgb));
                    c.drawCircle(px, py, s, paint);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(argb(0.6f * boost, pale));
                    c.drawCircle(px - s * 0.38f, py - s * 0.38f, s * 0.17f, paint);
                    break;
                case SNOW:
                    paint.setColor(argb((0.35f + s / (12 * dp)) * boost, pale));
                    if (s > 3.4f * dp) {
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(1.1f * dp);
                        for (int k = 0; k < 3; k++) {
                            double a = k * Math.PI / 3 + phase[i] + time * 0.4f;
                            float dx = (float) Math.cos(a) * s * 1.5f, dy = (float) Math.sin(a) * s * 1.5f;
                            c.drawLine(px - dx, py - dy, px + dx, py + dy, paint);
                        }
                    } else {
                        paint.setStyle(Paint.Style.FILL);
                        c.drawCircle(px, py, s, paint);
                    }
                    break;
                case LEAVES:
                    c.save();
                    c.translate(px, py);
                    c.rotate((float) Math.sin(time * 1.1f + phase[i]) * 55f + spin[i]);
                    c.scale(s, s);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(argb((i % 3 == 0 ? 0.30f : 0.48f) * boost, rgb));
                    c.drawPath(leaf, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1f * dp / s);
                    paint.setColor(argb(0.55f * boost, pale));
                    c.drawLine(0, -0.7f, 0, 1.15f, paint);
                    c.restore();
                    break;
                case RAIN:
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.2f * dp);
                    paint.setColor(argb((0.22f + s / (90 * dp)) * boost, pale));
                    c.drawLine(px, py, px - s * 0.18f, py + s, paint);
                    break;
                default: {
                    float glow = 0.5f + 0.5f * (float) Math.sin(phase[i] * 4f + i);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(argb(0.10f * glow * boost, rgb));
                    c.drawCircle(px, py, s * 4f, paint);
                    paint.setColor(argb(0.20f * glow * boost, rgb));
                    c.drawCircle(px, py, s * 2.2f, paint);
                    paint.setColor(argb((0.25f + 0.65f * glow) * boost, pale));
                    c.drawCircle(px, py, s, paint);
                    break;
                }
            }
        }
    }

    private static int argb(float a, int rgb) {
        return (Math.round(Math.max(0f, Math.min(1f, a)) * 255) << 24) | rgb;
    }
}
