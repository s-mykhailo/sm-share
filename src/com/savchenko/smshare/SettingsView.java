package com.savchenko.smshare;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Settings overlay: theme, accent (palette + HSV picker), matrix toggle, permissions, about.
 * Slides in from the right over the whole screen; main screen content is fully hidden while open
 * (only BgView keeps animating behind it), per the approved concept.
 */
final class SettingsView extends FrameLayout {

    interface Callbacks {
        void onClose();
        void onThemeMode(int mode);
        void onAccent(int color);
        void onMatrixToggle(boolean on);
        void onPermissionTap(String key);
        void onCheckUpdates(Runnable onDone);
    }

    static final class PermRow {
        final String key, title, desc;
        final boolean granted;
        final boolean actionable;
        PermRow(String key, String title, String desc, boolean granted, boolean actionable) {
            this.key = key; this.title = title; this.desc = desc; this.granted = granted; this.actionable = actionable;
        }
    }

    private static final int[] SWATCHES = {
            0xFF45E0D4, 0xFF8B6BF2, 0xFFF28B5B, 0xFF5FA8F2, 0xFFF25B8E, 0xFF9AD94A,
            0xFFF2CD5B, 0xFF5BE0A0, 0xFFC45BF2, 0xFF5BC4F2, 0xFFF25B5B, 0xFFB0B6C4,
    };

    private final Callbacks cb;
    private Palette palette;

    private final LinearLayout topBar;
    private final int topPad, contentPad, contentBaseBottomPad;
    private final GlassIconView backBtn;
    private final View[] socialDots;
    private final View autoUpdateSwitch;
    private final LinearLayout content;
    private final SegControl segRow;
    private final LinearLayout paletteRow = new LinearLayout(getContext());
    private final View[] swatchViews = new View[SWATCHES.length];
    private final ScrollView scroll;
    private final FrameLayout.LayoutParams scrollLp;
    private HsvPickerView hsv;
    private View matrixSwitch;
    private boolean matrixOn = true;
    private final LinearLayout permsContainer = new LinearLayout(getContext());
    private final TextView aboutCheckBtn;
    private int selectedSwatch = 0;

    private List<PermRow> lastPerms;
    private TextView aboutVersionBadge;

    SettingsView(Context ctx, Callbacks cb) {
        super(ctx);
        this.cb = cb;
        int pad = Gfx.dp(ctx, 16);

        FadeView fade = new FadeView(ctx);
        addView(fade, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Gfx.dp(ctx, 110)));

        topPad = pad;
        topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(pad, pad, pad, 0);
        backBtn = new GlassIconView(ctx, Icons.BACK, 8, GlassIconView.CIRCLE, GlassIconView.FG_DIM);
        backBtn.setOnClickListener(v -> cb.onClose());
        topBar.addView(backBtn, Gfx.dp(ctx, 32), Gfx.dp(ctx, 32));
        TextView title = new ThemedTextView(ctx, ThemedTextView.FG);
        title.setText("Налаштування");
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextSize(16.8f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = Gfx.dp(ctx, 10);
        topBar.addView(title, tlp);
        FrameLayout.LayoutParams topBarLp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        addView(topBar, topBarLp);

        scroll = new ScrollView(ctx);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        contentPad = Gfx.dp(ctx, 10);
        contentBaseBottomPad = Gfx.dp(ctx, 28);
        content.setPadding(contentPad, contentPad, contentPad, contentBaseBottomPad);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        scrollLp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        scrollLp.topMargin = Gfx.dp(ctx, 56);
        addView(scroll, scrollLp);

        // --- theme card ---
        LinearLayout themeCard = card(ctx);
        themeCard.addView(cardTitle(ctx, "Тема"));
        segRow = new SegControl(ctx);
        themeCard.addView(segRow);
        content.addView(themeCard);

        // --- accent card ---
        LinearLayout accentCard = card(ctx);
        accentCard.addView(cardTitle(ctx, "Акцентний колір"));
        paletteRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout paletteWrap = new LinearLayout(ctx);
        paletteWrap.setOrientation(LinearLayout.VERTICAL);
        int cols = 6;
        LinearLayout row = null;
        for (int i = 0; i < SWATCHES.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = Gfx.dp(ctx, 8);
                paletteWrap.addView(row, rlp);
            }
            final int idx = i;
            View sw = new View(ctx) {
                @Override protected void onMeasure(int wSpec, int hSpec) {
                    super.onMeasure(wSpec, wSpec);
                }
            };
            sw.setOnClickListener(v -> {
                selectedSwatch = idx;
                refreshSwatchSelection();
                hsv.setColor(SWATCHES[idx]);
                cb.onAccent(SWATCHES[idx]);
            });
            LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(0, Gfx.dp(ctx, 28), 1f);
            if (i % cols != 0) swlp.leftMargin = Gfx.dp(ctx, 8);
            row.addView(sw, swlp);
            swatchViews[i] = sw;
        }
        accentCard.addView(paletteWrap);

        hsv = new HsvPickerView(ctx);
        hsv.setListener(color -> { selectedSwatch = -1; refreshSwatchSelection(); cb.onAccent(color); });
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(-1, -2);
        hsvLp.topMargin = Gfx.dp(ctx, 14);
        accentCard.addView(hsv, hsvLp);
        content.addView(accentCard);

        // --- matrix toggle card ---
        LinearLayout matrixCard = card(ctx);
        LinearLayout matrixRow = new LinearLayout(ctx);
        matrixRow.setOrientation(LinearLayout.HORIZONTAL);
        matrixRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout matrixText = new LinearLayout(ctx);
        matrixText.setOrientation(LinearLayout.VERTICAL);
        TextView mt = smallTitle(ctx, "Анімована матриця");
        TextView md = desc(ctx, "Цифровий дощ поверх плям на фоні");
        matrixText.addView(mt);
        matrixText.addView(md);
        matrixRow.addView(matrixText, new LinearLayout.LayoutParams(0, -2, 1f));
        matrixSwitch = switchView(ctx, true);
        matrixSwitch.setOnClickListener(v -> {
            matrixOn = !matrixOn;
            setSwitchOn(matrixSwitch, matrixOn);
            cb.onMatrixToggle(matrixOn);
        });
        matrixRow.addView(matrixSwitch, Gfx.dp(ctx, 40), Gfx.dp(ctx, 23));
        matrixCard.addView(matrixRow);
        content.addView(matrixCard);

        content.addView(sectionLabel(ctx, "Дозволи"));
        permsContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(permsContainer);

        content.addView(sectionLabel(ctx, "Про застосунок"));
        LinearLayout aboutCard = card(ctx);
        LinearLayout verRow = new LinearLayout(ctx);
        verRow.setOrientation(LinearLayout.HORIZONTAL);
        verRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ver = smallTitle(ctx, "SM Share · 2.0.2-beta");
        verRow.addView(ver, new LinearLayout.LayoutParams(0, -2, 1f));
        aboutVersionBadge = badge(ctx, "Актуальна", Color().ok, Color().withAlpha(Color().ok, 18));
        verRow.addView(aboutVersionBadge);
        aboutCard.addView(verRow);

        LinearLayout socials = new LinearLayout(ctx);
        socials.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams socialsLp = new LinearLayout.LayoutParams(-2, -2);
        socialsLp.topMargin = Gfx.dp(ctx, 12);
        socialsLp.bottomMargin = Gfx.dp(ctx, 12);
        String[] socialIcons = {Icons.TG, Icons.GH, Icons.GLOBE};
        socialDots = new View[socialIcons.length];
        for (int i = 0; i < socialIcons.length; i++) {
            View s = circleIconLink(ctx, socialIcons[i]);
            socialDots[i] = s;
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Gfx.dp(ctx, 34), Gfx.dp(ctx, 34));
            if (i > 0) slp.leftMargin = Gfx.dp(ctx, 8);
            socials.addView(s, slp);
        }
        aboutCard.addView(socials, socialsLp);

        LinearLayout updRow = new LinearLayout(ctx);
        updRow.setOrientation(LinearLayout.HORIZONTAL);
        updRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout updText = new LinearLayout(ctx);
        updText.setOrientation(LinearLayout.VERTICAL);
        updText.addView(smallTitle(ctx, "Перевіряти автоматично"));
        updText.addView(desc(ctx, "Раз на тиждень, через Wi-Fi"));
        updRow.addView(updText, new LinearLayout.LayoutParams(0, -2, 1f));
        autoUpdateSwitch = switchView(ctx, Prefs.autoUpdateCheck(ctx));
        autoUpdateSwitch.setOnClickListener(v -> {
            boolean on = !"on".equals(v.getTag());
            setSwitchOn(v, on);
            Prefs.setAutoUpdateCheck(ctx, on);
        });
        updRow.addView(autoUpdateSwitch, Gfx.dp(ctx, 40), Gfx.dp(ctx, 23));
        aboutCard.addView(updRow);

        aboutCheckBtn = new ThemedTextView(ctx, ThemedTextView.ACC);
        aboutCheckBtn.setText("Перевірити зараз");
        aboutCheckBtn.setGravity(Gravity.CENTER);
        aboutCheckBtn.setTextSize(12.2f);
        aboutCheckBtn.setTypeface(Typeface.DEFAULT_BOLD);
        aboutCheckBtn.setPadding(0, Gfx.dp(ctx, 12), 0, Gfx.dp(ctx, 12));
        aboutCheckBtn.setOnClickListener(v -> {
            String old = aboutCheckBtn.getText().toString();
            aboutCheckBtn.setText("Перевіряю…");
            cb.onCheckUpdates(() -> {
                aboutCheckBtn.setText("Оновлень не знайдено");
                aboutCheckBtn.postDelayed(() -> aboutCheckBtn.setText(old), 1600);
            });
        });
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(-1, -2);
        checkLp.topMargin = Gfx.dp(ctx, 10);
        aboutCard.addView(aboutCheckBtn, checkLp);
        content.addView(aboutCard);

        setTranslationX(9999);
        setVisibility(View.GONE);
        applyPalette(Color());
    }

    // ---------- building blocks ----------

    private LinearLayout card(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Gfx.dp(ctx, 13);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Gfx.dp(ctx, 12);
        l.setLayoutParams(lp);
        l.setTag("card");
        return l;
    }

    private TextView cardTitle(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.FG);
        t.setText(s);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(13.1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.bottomMargin = Gfx.dp(ctx, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView smallTitle(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.FG);
        t.setText(s);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(12.5f);
        return t;
    }

    private TextView desc(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.MUTE);
        t.setText(s);
        t.setTextSize(10.9f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Gfx.dp(ctx, 1);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView sectionLabel(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.MUTE);
        t.setText(s.toUpperCase());
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Gfx.dp(ctx, 4);
        lp.bottomMargin = Gfx.dp(ctx, 8);
        t.setLayoutParams(lp);
        return t;
    }

    private Palette Color() { return palette != null ? palette : Palette.of(Prefs.DEFAULT_ACCENT, false); }

    private View switchView(Context ctx, boolean on) {
        SwitchDot v = new SwitchDot(ctx);
        v.setTag(on ? "on" : "off");
        v.setOn(on, false);
        return v;
    }

    private void setSwitchOn(View v, boolean on) {
        v.setTag(on ? "on" : "off");
        ((SwitchDot) v).setOn(on, true);
    }

    private View circleIconLink(Context ctx, String icon) {
        GlassIconView v = new GlassIconView(ctx, icon, 9, GlassIconView.CIRCLE, GlassIconView.FG_DIM);
        v.setOnClickListener(x -> {});
        return v;
    }

    private TextView badge(Context ctx, String text, int fg, int bg) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextColor(fg);
        t.setTextSize(9.6f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        int px = Gfx.dp(ctx, 8), py = Gfx.dp(ctx, 4);
        t.setPadding(px, py, px, py);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(Gfx.dpf(ctx, 20));
        d.setColor(bg);
        t.setBackground(d);
        t.setTag("badge");
        return t;
    }

    // ---------- public API ----------

    void setPermissions(List<PermRow> rows) {
        lastPerms = rows;
        rebuildPermissionViews();
        retintPermissionViews();
    }

    private void retintPermissionViews() {
        if (lastPerms == null) return;
        Context ctx = getContext();
        for (int i = 0; i < permsContainer.getChildCount() && i < lastPerms.size(); i++) {
            LinearLayout row = (LinearLayout) permsContainer.getChildAt(i);
            PermRow r = lastPerms.get(i);
            TextView b = (TextView) row.getChildAt(1);
            int fg = r.granted ? Color().ok : Color().acc;
            b.setTextColor(fg);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setCornerRadius(Gfx.dpf(ctx, 20));
            d.setColor(Color().withAlpha(fg, 18));
            b.setBackground(d);
        }
    }

    private void rebuildPermissionViews() {
        if (lastPerms == null) return;
        List<PermRow> rows = lastPerms;
        permsContainer.removeAllViews();
        Context ctx = getContext();
        for (PermRow r : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int p = Gfx.dp(ctx, 11);
            row.setPadding(Gfx.dp(ctx, 12), p, Gfx.dp(ctx, 12), p);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.bottomMargin = Gfx.dp(ctx, 7);
            row.setLayoutParams(rowLp);
            row.setTag("permrow");

            LinearLayout txt = new LinearLayout(ctx);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(smallTitle(ctx, r.title));
            txt.addView(desc(ctx, r.desc));
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView b = r.granted
                    ? badge(ctx, "Надано", Color().ok, Color().withAlpha(Color().ok, 18))
                    : badge(ctx, "Надати", Color().acc, Color().withAlpha(Color().acc, 18));
            if (!r.granted) b.setOnClickListener(v -> cb.onPermissionTap(r.key));
            row.addView(b);
            permsContainer.addView(row);
        }
        Themed.applyTree(permsContainer, Color());
        tintCards(permsContainer, Color());
    }

    void setThemeMode(int mode) { segRow.setSelected(mode, false); }

    void setAccent(int color) {
        hsv.setColor(color);
        selectedSwatch = -1;
        for (int i = 0; i < SWATCHES.length; i++) if (SWATCHES[i] == color) selectedSwatch = i;
        refreshSwatchSelection();
    }

    void setMatrixOn(boolean on) { matrixOn = on; setSwitchOn(matrixSwitch, on); }

    private void refreshSwatchSelection() {
        for (int i = 0; i < swatchViews.length; i++) {
            View v = swatchViews[i];
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(SWATCHES[i]);
            if (i == selectedSwatch) d.setStroke(Gfx.dp(getContext(), 2), Color().fg);
            v.setBackground(d);
        }
    }

    void open(Palette p, int screenWidth) {
        applyPalette(p);
        setVisibility(View.VISIBLE);
        setTranslationX(screenWidth);
        animate().translationX(0).setDuration(340).setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f)).start();
    }

    void closeNow() {
        setVisibility(View.GONE);
    }

    void animateClose(int screenWidth, Runnable onEnd) {
        animate().translationX(screenWidth).setDuration(340).setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .withEndAction(() -> { setVisibility(View.GONE); if (onEnd != null) onEnd.run(); }).start();
    }

    /**
     * The main screen gets its own top/bottom system-bar insets from MainActivity's window insets
     * listener; this overlay is a sibling view that never received them, so with edge-to-edge
     * enabled its own top bar sat under the status bar and its bottom content under the nav bar.
     */
    void applyInsets(int top, int bottom) {
        topBar.setPadding(topPad, topPad + top, topPad, 0);
        content.setPadding(contentPad, contentPad, contentPad, contentBaseBottomPad + bottom);
        // Header grows by the status inset; move the scroll view down by the same amount so it
        // never slides under the header.
        scrollLp.topMargin = Gfx.dp(getContext(), 56) + top;
        scroll.setLayoutParams(scrollLp);
    }

    void applyPalette(Palette p) {
        this.palette = p;
        Context ctx = getContext();
        ((FadeView) getChildAt(0)).setPalette(p);
        Themed.applyTree(topBar, p);
        Themed.applyTree(content, p);
        segRow.applyPalette(p);
        tintCards(content, p);
        hsv.invalidate();
        refreshSwatchSelection();
        if (aboutVersionBadge != null) {
            aboutVersionBadge.setTextColor(p.ok);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setCornerRadius(Gfx.dpf(ctx, 20));
            d.setColor(p.withAlpha(p.ok, 18));
            aboutVersionBadge.setBackground(d);
        }
        retintPermissionViews();
        invalidate();
    }

    private android.graphics.drawable.GradientDrawable roundFill(Context ctx, int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        d.setCornerRadius(Gfx.dpf(ctx, radiusDp));
        d.setColor(color);
        return d;
    }

    private void tintCards(ViewGroup group, Palette p) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if ("card".equals(v.getTag()) || "permrow".equals(v.getTag())) {
                v.setBackground(Gfx.glass(getContext(), p, 17, false));
            }
            if (v instanceof ViewGroup) tintCards((ViewGroup) v, p);
        }
    }

    // ---------- animated theme segmented control ----------

    private final class SegControl extends FrameLayout implements Themed {
        private final TextView[] items = new TextView[3];
        private final View indicator = new View(getContext());
        private final ArgbEvaluator argb = new ArgbEvaluator();
        private final int[] fromColors = new int[3];
        private final int[] toColors = new int[3];
        private int sel = 0;
        private float frac = 0f;
        private ValueAnimator anim;

        SegControl(Context ctx) {
            super(ctx);
            int pad = Gfx.dp(ctx, 3);
            setPadding(pad, pad, pad, pad);
            addView(indicator, new FrameLayout.LayoutParams(0, 0));
            String[] labels = {"Авто", "Світла", "Темна"};
            for (int i = 0; i < 3; i++) {
                final int mode = i;
                TextView seg = new TextView(ctx);
                seg.setText(labels[i]);
                seg.setGravity(Gravity.CENTER);
                seg.setTextSize(11.5f);
                seg.setTypeface(Typeface.DEFAULT_BOLD);
                seg.setPadding(0, Gfx.dp(ctx, 7), 0, Gfx.dp(ctx, 7));
                seg.setOnClickListener(v -> { setSelected(mode, true); cb.onThemeMode(mode); });
                addView(seg, new FrameLayout.LayoutParams(0, 0));
                items[i] = seg;
            }
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int ws = MeasureSpec.getSize(wSpec);
            int padL = getPaddingLeft(), padR = getPaddingRight();
            int padT = getPaddingTop(), padB = getPaddingBottom();
            int cw = Math.max(0, (ws - padL - padR) / 3);
            int maxH = 0;
            int childW = MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY);
            int childH = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            for (TextView t : items) {
                t.measure(childW, childH);
                maxH = Math.max(maxH, t.getMeasuredHeight());
            }
            indicator.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY));
            setMeasuredDimension(ws, maxH + padT + padB);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int padL = getPaddingLeft(), padT = getPaddingTop();
            int cw = Math.max(0, (r - l - padL - getPaddingRight()) / 3);
            int h = b - t - padT - getPaddingBottom();
            int ix = padL + Math.round(frac * cw);
            indicator.layout(ix, padT, ix + cw, padT + h);
            for (int i = 0; i < 3; i++) {
                items[i].layout(padL + i * cw, padT, padL + (i + 1) * cw, padT + h);
            }
        }

        void setSelected(int mode, boolean animate) {
            mode = Math.max(0, Math.min(2, mode));
            sel = mode;
            float target = mode;
            if (anim != null) { anim.cancel(); anim = null; }
            for (int i = 0; i < 3; i++) {
                fromColors[i] = items[i].getCurrentTextColor();
                toColors[i] = i == mode ? Color().fg : Color().fgMute;
            }
            if (!animate || getWidth() == 0) {
                frac = target;
                for (int i = 0; i < 3; i++) items[i].setTextColor(toColors[i]);
                requestLayout();
                return;
            }
            final float start = frac;
            final float span = Math.abs(target - start);
            anim = ValueAnimator.ofFloat(start, target);
            anim.setDuration(250);
            anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
            anim.addUpdateListener(a -> {
                frac = (float) a.getAnimatedValue();
                float tt = span < 0.001f ? 1f : Math.min(1f, Math.abs(frac - start) / span);
                for (int i = 0; i < 3; i++) {
                    items[i].setTextColor((Integer) argb.evaluate(tt, fromColors[i], toColors[i]));
                }
                requestLayout();
            });
            anim.start();
        }

        @Override public void applyPalette(Palette p) {
            setBackground(roundFill(getContext(), p.withAlpha(p.fg, 7), 12));
            indicator.setBackground(Gfx.glass(getContext(), p, 9, false));
            for (int i = 0; i < 3; i++) items[i].setTextColor(i == sel ? p.fg : p.fgMute);
            invalidate();
        }
    }

    /** A tiny pill switch, drawn directly; the knob slides and the track color cross-fades. */
    private final class SwitchDot extends View implements Themed {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private boolean on = true;
        private float pos = 1f;
        private ValueAnimator anim;
        private Palette p;

        SwitchDot(Context ctx) {
            super(ctx);
            knobPaint.setColor(0xFFFFFFFF);
        }

        void setOn(boolean v, boolean animate) {
            on = v;
            float target = v ? 1f : 0f;
            if (anim != null) { anim.cancel(); anim = null; }
            if (!animate || getWidth() == 0) { pos = target; invalidate(); return; }
            anim = ValueAnimator.ofFloat(pos, target);
            anim.setDuration(250);
            anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
            anim.addUpdateListener(a -> { pos = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        @Override public void applyPalette(Palette p) {
            this.p = p;
            if (p != null) trackPaint.setColor(p.withAlpha(p.fg, 14));
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            Palette pal = p != null ? p : Color();
            int offColor = pal.withAlpha(pal.fg, 14);
            trackPaint.setColor(Palette.lerpColor(offColor, pal.acc, pos));
            trackRect.set(0, 0, w, h);
            c.drawRoundRect(trackRect, h / 2f, h / 2f, trackPaint);
            float inset = Gfx.dpf(getContext(), 2.5f);
            float r = h / 2f - inset;
            float cx = r + inset + (w - 2f * (r + inset)) * pos;
            c.drawCircle(cx, h / 2f, r, knobPaint);
        }
    }
}
