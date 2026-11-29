package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** The --fade-top vignette behind a label sitting on the animated background (UI-STYLE.md section 4). */
final class FadeView extends View {
    private Palette palette;

    FadeView(Context ctx) { super(ctx); }

    void setPalette(Palette p) { this.palette = p; invalidate(); }

    @Override protected void onDraw(Canvas c) {
        if (palette == null) return;
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        LinearGradient g = new LinearGradient(0, 0, 0, h,
                new int[]{palette.fadeFrom, palette.fadeMid1, palette.fadeMid2, 0},
                new float[]{0f, 0.28f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        Paint p = new Paint();
        p.setShader(g);
        c.drawRect(0, 0, w, h, p);
    }
}
