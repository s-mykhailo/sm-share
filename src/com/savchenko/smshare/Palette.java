package com.savchenko.smshare;

import android.graphics.Color;

/**
 * "Pulse / Glass Drift" color tokens, ported from UI-STYLE.md / the approved concept.
 * One accent color drives every derived tint via {@link #mix}, matching CSS color-mix(in srgb, ...).
 */
final class Palette {
    final int acc;
    final boolean light;

    final int bg, fg, fgDim, fgMute;
    final int panelBg, panelBd, panelBgStrong;
    final int ok, warn, bad;
    final int fadeFrom, fadeMid1, fadeMid2; // fade-top gradient stops (alpha baked in), transparent end implicit
    final int screenBg; // --bg tinted 15% toward accent, like .screen{background}

    private Palette(int acc, boolean light) {
        this(acc, light, build(acc, light));
    }

    private Palette(int acc, boolean light, int[] c) {
        this.acc = acc;
        this.light = light;
        bg = c[0]; fg = c[1]; fgDim = c[2]; fgMute = c[3];
        panelBg = c[4]; panelBd = c[5]; panelBgStrong = c[6];
        ok = c[7]; warn = c[8]; bad = c[9];
        fadeFrom = c[10]; fadeMid1 = c[11]; fadeMid2 = c[12];
        screenBg = mix(bg, acc, 85);
    }

    private static int[] build(int acc, boolean light) {
        int bg, fg, fgDim, fgMute, panelBg, panelBd, panelBgStrong, ok, warn, bad, fadeFrom, fadeMid1, fadeMid2;
        if (light) {
            bg = 0xFFECEAF6; fg = 0xFF201C30;
            fgDim = argb(0xC7, fg); fgMute = argb(0x6B, fg);
            panelBg = argb(0x61, Color.WHITE); panelBd = argb(0x6B, Color.WHITE);
            panelBgStrong = argb(0x9E, Color.WHITE);
            ok = 0xFF1F9D55; warn = 0xFFB4790F; bad = 0xFFD6453F;
            fadeFrom = argb(0xEB, Color.WHITE); fadeMid1 = argb(0xD1, Color.WHITE); fadeMid2 = argb(0x6B, Color.WHITE);
        } else {
            bg = 0xFF0A0912; fg = Color.WHITE;
            fgDim = argb(0xB8, fg); fgMute = argb(0x75, fg);
            // the concept leans on backdrop-filter:blur to make an 8% fill read as "frosted glass";
            // Android has no real backdrop blur here (see TODO.md), so a flat 8% fill over the
            // animated background reads as no panel at all - bumped up to stay visible unblurred.
            panelBg = argb(0x3D, Color.WHITE); panelBd = argb(0x4A, Color.WHITE);
            panelBgStrong = argb(0x52, Color.WHITE);
            ok = 0xFF5FE08A; warn = 0xFFF2C14E; bad = 0xFFF06A6A;
            fadeFrom = argb(0xD9, Color.BLACK); fadeMid1 = argb(0xC7, Color.BLACK); fadeMid2 = argb(0x66, Color.BLACK);
        }
        return new int[]{bg, fg, fgDim, fgMute, panelBg, panelBd, panelBgStrong, ok, warn, bad,
                fadeFrom, fadeMid1, fadeMid2};
    }

    static Palette of(int acc, boolean light) { return new Palette(acc, light); }

    /** Linear blend between two palettes, used for the ~450ms theme/accent cross-fade. */
    static Palette lerp(Palette a, Palette b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int acc = lerpColor(a.acc, b.acc, t);
        int[] c = new int[13];
        int[] ac = {a.bg, a.fg, a.fgDim, a.fgMute, a.panelBg, a.panelBd, a.panelBgStrong,
                a.ok, a.warn, a.bad, a.fadeFrom, a.fadeMid1, a.fadeMid2};
        int[] bc = {b.bg, b.fg, b.fgDim, b.fgMute, b.panelBg, b.panelBd, b.panelBgStrong,
                b.ok, b.warn, b.bad, b.fadeFrom, b.fadeMid1, b.fadeMid2};
        for (int i = 0; i < c.length; i++) c[i] = lerpColor(ac[i], bc[i], t);
        return new Palette(acc, t < 0.5f ? a.light : b.light, c);
    }

    static int lerpColor(int a, int b, float t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg2 = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int oa = Math.round(aa + (ba - aa) * t);
        int or = Math.round(ar + (br - ar) * t);
        int og = Math.round(ag + (bg2 - ag) * t);
        int ob = Math.round(ab + (bb - ab) * t);
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }

    private static int argb(int alpha, int rgb) { return (alpha << 24) | (rgb & 0x00FFFFFF); }

    /** color-mix(in srgb, a pctA%, b (100-pctA)%) — linear per-channel blend including alpha. */
    static int mix(int a, int b, int pctA) {
        float t = pctA / 100f;
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg2 = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int oa = Math.round(aa * t + ba * (1 - t));
        int or = Math.round(ar * t + br * (1 - t));
        int og = Math.round(ag * t + bg2 * (1 - t));
        int ob = Math.round(ab * t + bb * (1 - t));
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }

    /** accent at a given alpha percent over transparent, i.e. color-mix(acc pct%, transparent). */
    int accAlpha(int pct) {
        int a = Math.round(255 * (pct / 100f));
        return (a << 24) | (acc & 0x00FFFFFF);
    }

    int withAlpha(int color, int pct) {
        int a = Math.round(255 * (pct / 100f));
        return (a << 24) | (color & 0x00FFFFFF);
    }
}
