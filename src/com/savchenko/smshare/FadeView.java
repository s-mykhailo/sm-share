package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** The --fade-top vignette behind a label sitting on the animated background (UI-STYLE.md section 4). */
final class FadeView extends View {
    private final Paint paint = new Paint();
    private final int[] colors = new int[4];
    private final float[] stops = {0f, 0.28f, 0.6f, 1f};
    private Palette palette;
    private LinearGradient shader;
    private int shaderW, shaderH;

    FadeView(Context ctx) { super(ctx); }

    void setPalette(Palette p) {
        if (p == palette) return;
        palette = p;
        buildShader();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        buildShader();
    }

    private void buildShader() {
        int w = getWidth(), h = getHeight();
        if (palette == null || w == 0 || h == 0) return;
        colors[0] = palette.fadeFrom;
        colors[1] = palette.fadeMid1;
        colors[2] = palette.fadeMid2;
        colors[3] = 0;
        shader = new LinearGradient(0, 0, 0, h, colors, stops, Shader.TileMode.CLAMP);
        paint.setShader(shader);
        shaderW = w; shaderH = h;
    }

    @Override protected void onDraw(Canvas c) {
        if (palette == null) return;
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        if (shader == null || w != shaderW || h != shaderH) buildShader();
        c.drawRect(0, 0, w, h, paint);
    }
}
