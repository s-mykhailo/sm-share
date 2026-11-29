package com.savchenko.smshare;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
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
        final boolean actionable; // true = tapping does something even when granted-looking differs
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
    private final View backBtn;
    private final View[] socialDots;
    private final View autoUpdateSwitch;
    private final LinearLayout content;
    private final LinearLayout segRow = new LinearLayout(getContext());
    private final TextView[] segItems = new TextView[3];
    private final LinearLayout paletteRow = new LinearLayout(getContext());
    private final View[] swatchViews = new View[SWATCHES.length];
    private HsvPickerView hsv;
    private final View matrixSwitch;
    private boolean matrixOn = true;
    private final LinearLayout permsContainer = new LinearLayout(getContext());
    private final TextView aboutCheckBtn;
    private int selectedSwatch = 0;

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
        backBtn = new IconBtn(ctx, Icons.BACK);
        backBtn.setOnClickListener(v -> cb.onClose());
        topBar.addView(backBtn, Gfx.dp(ctx, 32), Gfx.dp(ctx, 32));
        TextView title = new TextView(ctx);
        title.setText("Налаштування");
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextSize(16.8f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = Gfx.dp(ctx, 10);
        topBar.addView(title, tlp);
        FrameLayout.LayoutParams topBarLp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        addView(topBar, topBarLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        contentPad = Gfx.dp(ctx, 10);
        contentBaseBottomPad = Gfx.dp(ctx, 28);
        content.setPadding(contentPad, contentPad, contentPad, contentBaseBottomPad);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        scrollLp.topMargin = Gfx.dp(ctx, 56);
        addView(scroll, scrollLp);

        // --- theme card ---
        LinearLayout themeCard = card(ctx);
        themeCard.addView(cardTitle(ctx, "Тема"));
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        segRow.setPadding(Gfx.dp(ctx, 3), Gfx.dp(ctx, 3), Gfx.dp(ctx, 3), Gfx.dp(ctx, 3));
        String[] labels = {"Авто", "Світла", "Темна"};
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView seg = new TextView(ctx);
            seg.setText(labels[i]);
            seg.setGravity(Gravity.CENTER);
            seg.setTextSize(11.5f);
            seg.setTypeface(Typeface.DEFAULT_BOLD);
            seg.setPadding(0, Gfx.dp(ctx, 7), 0, Gfx.dp(ctx, 7));
            seg.setOnClickListener(v -> { cb.onThemeMode(mode); setSelectedMode(mode); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            segRow.addView(seg, lp);
            segItems[i] = seg;
        }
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
            // LinearLayout weight gives this a flexible width but the layout height below is a
            // fixed dp value, so the OVAL background below would render as a stretched ellipse,
            // not a circle, unless height is forced to track whatever width weight assigns it.
            View sw = new View(ctx) {
                @Override protected void onMeasure(int wSpec, int hSpec) {
                    super.onMeasure(wSpec, wSpec);
                }
            };
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(SWATCHES[i]);
            sw.setBackground(d);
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
        TextView ver = smallTitle(ctx, "SM Share · 2.0.1");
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

        aboutCheckBtn = new TextView(ctx);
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
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(13.1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.bottomMargin = Gfx.dp(ctx, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView smallTitle(Context ctx, String s) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(12.5f);
        return t;
    }

    private TextView desc(Context ctx, String s) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(10.9f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Gfx.dp(ctx, 1);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView sectionLabel(Context ctx, String s) {
        TextView t = new TextView(ctx);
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

    /** Small circular glass button with a centered icon (used for the back arrow). */
    private final class IconBtn extends View {
        private final String icon;
        private Palette lastPalette;
        IconBtn(Context ctx, String icon) { super(ctx); this.icon = icon; }
        @Override protected void onDraw(android.graphics.Canvas c) {
            if (lastPalette != palette) { setBackground(Gfx.glassCircle(getContext(), Color())); lastPalette = palette; }
            int w = getWidth(), h = getHeight();
            int pad = Gfx.dp(getContext(), 8);
            android.graphics.drawable.Drawable d = Icons.drawable(icon, Color().fgDim);
            d.setBounds(pad, pad, w - pad, h - pad);
            d.draw(c);
        }
    }

    private View switchView(Context ctx, boolean on) {
        View v = new SwitchDot(ctx);
        v.setTag(on ? "on" : "off");
        return v;
    }

    private void setSwitchOn(View v, boolean on) {
        v.setTag(on ? "on" : "off");
        ((SwitchDot) v).setOn(on);
    }

    private View circleIconLink(Context ctx, String icon) {
        SocialDot v = new SocialDot(ctx, icon);
        v.setOnClickListener(x -> {}); // href="#" placeholders, owner will wire real links later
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

    private List<PermRow> lastPerms;
    private TextView aboutVersionBadge;

    void setPermissions(List<PermRow> rows) {
        lastPerms = rows;
        rebuildPermissionViews();
    }

    /** Re-tints existing permission rows in place, without tearing them down (see {@link #rebuildPermissionViews}). */
    private void retintPermissionViews() {
        if (lastPerms == null) return;
        Context ctx = getContext();
        for (int i = 0; i < permsContainer.getChildCount() && i < lastPerms.size(); i++) {
            LinearLayout row = (LinearLayout) permsContainer.getChildAt(i);
            PermRow r = lastPerms.get(i);
            row.setBackground(Gfx.glass(ctx, Color(), 17, false));
            LinearLayout txt = (LinearLayout) row.getChildAt(0);
            ((TextView) txt.getChildAt(0)).setTextColor(Color().fg);
            ((TextView) txt.getChildAt(1)).setTextColor(Color().fgMute);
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
    }

    void setThemeMode(int mode) { setSelectedMode(mode); }
    void setAccent(int color) {
        hsv.setColor(color);
        selectedSwatch = -1;
        for (int i = 0; i < SWATCHES.length; i++) if (SWATCHES[i] == color) selectedSwatch = i;
        refreshSwatchSelection();
    }
    void setMatrixOn(boolean on) { matrixOn = on; setSwitchOn(matrixSwitch, on); }

    private void setSelectedMode(int mode) {
        for (int i = 0; i < 3; i++) {
            boolean on = i == mode;
            segItems[i].setBackground(on ? Gfx.glass(getContext(), Color(), 9, false) : null);
            segItems[i].setTextColor(on ? Color().fg : Color().fgMute);
        }
    }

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
    }

    void applyPalette(Palette p) {
        this.palette = p;
        Context ctx = getContext();
        ((FadeView) getChildAt(0)).setPalette(p);
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v instanceof ScrollView) tintTree((ViewGroup) v, p);
        }
        for (int i = 0; i < 3; i++) {
            boolean on = segItems[i].getBackground() != null;
            segItems[i].setBackground(on ? Gfx.glass(ctx, p, 9, false) : null);
            segItems[i].setTextColor(on ? p.fg : p.fgMute);
        }
        segRow.setBackground(roundFill(ctx, p.withAlpha(p.fg, 7), 12));
        hsv.invalidate();
        for (int i = 0; i < swatchViews.length; i++) if (swatchViews[i] != null) refreshSwatchSelection();
        if (matrixSwitch instanceof SwitchDot) ((SwitchDot) matrixSwitch).setAccent(p.acc);
        if (autoUpdateSwitch instanceof SwitchDot) ((SwitchDot) autoUpdateSwitch).setAccent(p.acc);
        backBtn.invalidate();
        for (View s : socialDots) s.invalidate();
        retintPermissionViews();
        if (aboutVersionBadge != null) {
            aboutVersionBadge.setTextColor(p.ok);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setCornerRadius(Gfx.dpf(ctx, 20));
            d.setColor(p.withAlpha(p.ok, 18));
            aboutVersionBadge.setBackground(d);
        }
    }

    private android.graphics.drawable.GradientDrawable roundFill(Context ctx, int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(Gfx.dpf(ctx, radiusDp));
        d.setColor(color);
        return d;
    }

    private void tintTree(ViewGroup group, Palette p) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if ("card".equals(v.getTag()) || "permrow".equals(v.getTag())) {
                v.setBackground(Gfx.glass(getContext(), p, 17, false));
            }
            if (v instanceof TextView && !"badge".equals(v.getTag()) && !segItemsContains(v)) {
                TextView t = (TextView) v;
                boolean muted = t.getTextSize() <= Gfx.dpf(getContext(), 11.5f) && t != aboutCheckBtn;
                t.setTextColor(muted ? p.fgMute : p.fg);
            }
            if (v instanceof ViewGroup) tintTree((ViewGroup) v, p);
        }
    }

    private boolean segItemsContains(View v) {
        for (TextView t : segItems) if (t == v) return true;
        return false;
    }

    /** A tiny pill switch, drawn directly (no XML drawable states needed). */
    private final class SwitchDot extends View {
        private boolean on = true;
        private int accent = Prefs.DEFAULT_ACCENT;
        SwitchDot(Context ctx) { super(ctx); }
        void setOn(boolean v) { on = v; invalidate(); }
        void setAccent(int a) { accent = a; invalidate(); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            android.graphics.Paint bg = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            bg.setColor(on ? accent : Color().withAlpha(Color().fg, 14));
            c.drawRoundRect(new android.graphics.RectF(0, 0, w, h), h / 2f, h / 2f, bg);
            android.graphics.Paint kn = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            kn.setColor(0xFFFFFFFF);
            float r = h / 2f - Gfx.dpf(getContext(), 2.5f);
            float cx = on ? w - r - Gfx.dpf(getContext(), 2.5f) : r + Gfx.dpf(getContext(), 2.5f);
            c.drawCircle(cx, h / 2f, r, kn);
        }
    }

    private final class SocialDot extends View {
        private final String icon;
        private Palette lastPalette;
        SocialDot(Context ctx, String icon) { super(ctx); this.icon = icon; }
        @Override protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            if (lastPalette != palette) { setBackground(Gfx.glassCircle(getContext(), Color())); lastPalette = palette; }
            int pad = Gfx.dp(getContext(), 9);
            android.graphics.drawable.Drawable d = Icons.drawable(icon, Color().fgDim);
            d.setBounds(pad, pad, w - pad, h - pad);
            d.draw(c);
        }
    }
}
