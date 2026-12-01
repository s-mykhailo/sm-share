package com.savchenko.smshare;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Settings overlay: theme, accent (palette + HSV picker), background effect, corners, permissions, about.
 * Slides in from the right as its own layer (with its own background) on top of the main screen,
 * and can be swiped away to the right.
 */
final class SettingsView extends FrameLayout {

    interface Callbacks {
        void onClose();
        void onThemeMode(int mode);
        void onAccent(int color);
        void onEffect(int effect);
        void onShape(); // corner style or radius changed
        void onSlide(float progress); // 0 = closed, 1 = fully covering the main screen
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
    private final TextView[] effectChips = new TextView[Effects.NAMES.length];
    private int effect;
    private final SegControl styleSeg;
    private final SliderView radiusSlider;
    private final TextView radiusValue;
    final BgView bg;
    private final FadeView fade;
    private final int slop;
    private float downX, downY, dragStartX;
    private boolean dragging;
    private VelocityTracker velocity;
    private final LinearLayout permsContainer = new LinearLayout(getContext());
    private final TextView aboutCheckBtn;
    private int selectedSwatch = 0;

    private List<PermRow> lastPerms;
    private TextView aboutVersionBadge;

    SettingsView(Context ctx, Callbacks cb) {
        super(ctx);
        this.cb = cb;
        int pad = Gfx.dp(ctx, 16);

        slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        setClickable(true); // never let touches fall through to the screen underneath
        bg = new BgView(ctx);
        bg.setGlassRoot(this);
        addView(bg, new FrameLayout.LayoutParams(-1, -1));

        fade = new FadeView(ctx);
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
        title.setTextSize(17.8f);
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
        segRow = new SegControl(ctx, new String[]{"Авто", "Світла", "Темна"}, cb::onThemeMode);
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

        // --- background effect card ---
        LinearLayout fxCard = card(ctx);
        fxCard.addView(cardTitle(ctx, "Ефект на фоні"));
        LinearLayout fxRow = null;
        int fxCols = 3;
        for (int i = 0; i < Effects.NAMES.length; i++) {
            if (i % fxCols == 0) {
                fxRow = new LinearLayout(ctx);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = Gfx.dp(ctx, 8);
                fxCard.addView(fxRow, rlp);
            }
            final int idx = i;
            TextView chip = new TextView(ctx);
            chip.setText(Effects.NAMES[i]);
            chip.setTextSize(12.5f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setOnClickListener(v -> { setEffect(idx); cb.onEffect(idx); });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Gfx.dp(ctx, 36), 1f);
            if (i % fxCols != 0) clp.leftMargin = Gfx.dp(ctx, 8);
            fxRow.addView(chip, clp);
            effectChips[i] = chip;
        }
        // Keep the last row's chips the same width as the others.
        for (int i = Effects.NAMES.length; i % fxCols != 0; i++) {
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, 1, 1f);
            clp.leftMargin = Gfx.dp(ctx, 8);
            fxRow.addView(new View(ctx), clp);
        }
        content.addView(fxCard);

        // --- corners card ---
        LinearLayout cornerCard = card(ctx);
        cornerCard.addView(cardTitle(ctx, "Кути"));
        styleSeg = new SegControl(ctx, new String[]{"Округлі", "Зрізані"}, style -> {
            Shapes.style = style;
            Prefs.setCornerStyle(ctx, style);
            cb.onShape();
        });
        cornerCard.addView(styleSeg);
        LinearLayout radiusRow = new LinearLayout(ctx);
        LinearLayout.LayoutParams rrlp = new LinearLayout.LayoutParams(-1, -2);
        rrlp.topMargin = Gfx.dp(ctx, 12);
        radiusRow.addView(smallTitle(ctx, "Радіус"), new LinearLayout.LayoutParams(0, -2, 1f));
        radiusValue = new ThemedTextView(ctx, ThemedTextView.MUTE);
        radiusValue.setTextSize(12.5f);
        radiusRow.addView(radiusValue);
        cornerCard.addView(radiusRow, rrlp);
        radiusSlider = new SliderView(ctx);
        radiusSlider.setListener(v -> {
            // Snap to 100% so the original look is easy to get back.
            float scale = v * Shapes.MAX_SCALE;
            if (Math.abs(scale - 1f) < 0.08f) scale = 1f;
            Shapes.scale = scale;
            Prefs.setCornerScale(ctx, scale);
            showRadius();
            cb.onShape();
        });
        cornerCard.addView(radiusSlider);
        content.addView(cornerCard);

        content.addView(sectionLabel(ctx, "Дозволи"));
        permsContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(permsContainer);

        content.addView(sectionLabel(ctx, "Про застосунок"));
        LinearLayout aboutCard = card(ctx);
        LinearLayout verRow = new LinearLayout(ctx);
        verRow.setOrientation(LinearLayout.HORIZONTAL);
        verRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ver = smallTitle(ctx, "SM Share · 2.2.1-beta");
        verRow.addView(ver, new LinearLayout.LayoutParams(0, -2, 1f));
        aboutVersionBadge = badge(ctx, "Актуальна", Color().ok);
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
        aboutCheckBtn.setTextSize(13.2f);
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

        styleSeg.setSelected(Shapes.style, false);
        radiusSlider.setValue(Shapes.scale / Shapes.MAX_SCALE);
        showRadius();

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
        t.setTextSize(14.1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.bottomMargin = Gfx.dp(ctx, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView smallTitle(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.FG);
        t.setText(s);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(13.5f);
        return t;
    }

    private TextView desc(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.MUTE);
        t.setText(s);
        t.setTextSize(11.9f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Gfx.dp(ctx, 1);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView sectionLabel(Context ctx, String s) {
        TextView t = new ThemedTextView(ctx, ThemedTextView.MUTE);
        t.setText(s.toUpperCase());
        t.setTextSize(12.5f);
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

    private TextView badge(Context ctx, String text, int fg) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextColor(fg);
        t.setTextSize(10.6f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        int px = Gfx.dp(ctx, 8), py = Gfx.dp(ctx, 4);
        t.setPadding(px, py, px, py);
        t.setBackground(Gfx.glass(ctx, Color(), 20, false));
        t.setTag("badge");
        return t;
    }

    // ---------- public API ----------

    void setPermissions(List<PermRow> rows) {
        // Opening settings refreshes the permission rows; rebuild them only when something
        // actually changed, otherwise just re-tint the existing views.
        if (!samePerms(lastPerms, rows) || permsContainer.getChildCount() != rows.size()) {
            lastPerms = rows;
            rebuildPermissionViews();
        } else {
            lastPerms = rows;
        }
        retintPermissionViews();
    }

    private static boolean samePerms(List<PermRow> a, List<PermRow> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            PermRow x = a.get(i), y = b.get(i);
            if (!x.key.equals(y.key) || !x.title.equals(y.title) || !x.desc.equals(y.desc)
                    || x.granted != y.granted || x.actionable != y.actionable) return false;
        }
        return true;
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
            b.setBackground(Gfx.glass(ctx, Color(), 20, false));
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
                    ? badge(ctx, "Надано", Color().ok)
                    : badge(ctx, "Надати", Color().acc);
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

    void setEffect(int e) {
        effect = e;
        bg.setEffect(e);
        tintChips(Color());
    }

    private void tintChips(Palette p) {
        for (int i = 0; i < effectChips.length; i++) {
            boolean on = i == effect;
            effectChips[i].setTextColor(on ? p.onAcc : p.fg);
            effectChips[i].setBackground(on ? Shapes.fill(getContext(), p.acc, 12)
                    : Gfx.glass(getContext(), p, 12, false));
        }
    }

    private void showRadius() { radiusValue.setText(Math.round(Shapes.scale * 100) + "%"); }

    /** Redraws every shaped element after the corner settings changed. */
    void refreshShapes() {
        invalidateTree(this);
        bg.refreshShapes();
    }

    private static void invalidateTree(View v) {
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) invalidateTree(g.getChildAt(i));
        }
    }

    private void refreshSwatchSelection() {
        for (int i = 0; i < swatchViews.length; i++) {
            View v = swatchViews[i];
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(SWATCHES[i]);
            if (i != selectedSwatch) {
                v.setBackground(d);
                continue;
            }
            // Selected: a white ring inside the swatch.
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            ring.setStroke(Gfx.dp(getContext(), 3), 0xFFFFFFFF);
            android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{d, ring});
            int in = Gfx.dp(getContext(), 3);
            layers.setLayerInset(1, in, in, in, in);
            v.setBackground(layers);
        }
    }

    private static final PathInterpolator EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    void open(Palette p, int screenWidth) {
        applyPalette(p);
        scroll.scrollTo(0, 0);
        setVisibility(View.VISIBLE);
        setTranslationX(screenWidth);
        bg.start();
        slideTo(0, 340, null);
    }

    void animateClose(int screenWidth) {
        float left = screenWidth > 0 ? 1f - getTranslationX() / screenWidth : 1f;
        slideTo(screenWidth, Math.max(120, Math.round(320 * left)), () -> {
            setVisibility(View.GONE);
            bg.stop();
        });
    }

    private void slideTo(float x, int duration, Runnable onEnd) {
        animate().cancel();
        animate().translationX(x).setDuration(duration).setInterpolator(EASE)
                .setUpdateListener(a -> reportSlide())
                .withEndAction(() -> { reportSlide(); if (onEnd != null) onEnd.run(); })
                .start();
    }

    private void reportSlide() {
        int w = ((View) getParent()).getWidth();
        if (w > 0) cb.onSlide(Math.max(0f, Math.min(1f, 1f - getTranslationX() / w)));
    }

    // ---------- swipe right to go back ----------

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX(); downY = e.getRawY();
                dragging = false;
                track(e, true);
                break;
            case MotionEvent.ACTION_MOVE:
                track(e, false);
                startDragIfHorizontal(e);
                break;
            default:
                break;
        }
        return dragging;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                track(e, false);
                if (!dragging) startDragIfHorizontal(e);
                if (dragging) {
                    setTranslationX(Math.max(0f, e.getRawX() - dragStartX));
                    reportSlide();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    track(e, false);
                    velocity.computeCurrentVelocity(1000);
                    float vx = velocity.getXVelocity();
                    float fling = Gfx.dpf(getContext(), 600);
                    boolean close = e.getActionMasked() == MotionEvent.ACTION_UP
                            && (vx > fling || (vx > -fling && getTranslationX() > getWidth() * 0.35f));
                    dragging = false;
                    if (close) cb.onClose(); else slideTo(0, 220, null);
                }
                break;
            default:
                break;
        }
        return true;
    }

    private void startDragIfHorizontal(MotionEvent e) {
        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
        if (dx > slop && dx > Math.abs(dy) * 1.3f) {
            dragging = true;
            animate().cancel();
            dragStartX = e.getRawX() - getTranslationX();
            getParent().requestDisallowInterceptTouchEvent(true);
        }
    }

    /** Velocity in screen coordinates: this view moves together with the finger. */
    private void track(MotionEvent e, boolean reset) {
        if (velocity == null) velocity = VelocityTracker.obtain();
        if (reset) velocity.clear();
        MotionEvent copy = MotionEvent.obtain(e);
        copy.setLocation(e.getRawX(), e.getRawY());
        velocity.addMovement(copy);
        copy.recycle();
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
        bg.setPalette(p);
        fade.setPalette(p);
        Themed.applyTree(topBar, p);
        Themed.applyTree(content, p);
        segRow.applyPalette(p);
        styleSeg.applyPalette(p);
        tintChips(p);
        tintCards(content, p);
        hsv.invalidate();
        refreshSwatchSelection();
        if (aboutVersionBadge != null) {
            aboutVersionBadge.setTextColor(p.ok);
            aboutVersionBadge.setBackground(Gfx.glass(ctx, p, 20, false));
        }
        retintPermissionViews();
        invalidate();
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
        private final TextView[] items;
        private final int n;
        private final View indicator = new View(getContext());
        private final ArgbEvaluator argb = new ArgbEvaluator();
        private final int[] fromColors;
        private final int[] toColors;
        private int sel = 0;
        private float frac = 0f;
        private ValueAnimator anim;

        SegControl(Context ctx, String[] labels, IntConsumer onPick) {
            super(ctx);
            n = labels.length;
            items = new TextView[n];
            fromColors = new int[n];
            toColors = new int[n];
            int pad = Gfx.dp(ctx, 3);
            setPadding(pad, pad, pad, pad);
            addView(indicator, new FrameLayout.LayoutParams(0, 0));
            for (int i = 0; i < n; i++) {
                final int mode = i;
                TextView seg = new TextView(ctx);
                seg.setText(labels[i]);
                seg.setGravity(Gravity.CENTER);
                seg.setTextSize(12.5f);
                seg.setTypeface(Typeface.DEFAULT_BOLD);
                seg.setPadding(0, Gfx.dp(ctx, 7), 0, Gfx.dp(ctx, 7));
                seg.setOnClickListener(v -> { setSelected(mode, true); onPick.accept(mode); });
                addView(seg, new FrameLayout.LayoutParams(0, 0));
                items[i] = seg;
            }
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int ws = MeasureSpec.getSize(wSpec);
            int padL = getPaddingLeft(), padR = getPaddingRight();
            int padT = getPaddingTop(), padB = getPaddingBottom();
            int cw = Math.max(0, (ws - padL - padR) / n);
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
            int cw = Math.max(0, (r - l - padL - getPaddingRight()) / n);
            int h = b - t - padT - getPaddingBottom();
            int ix = padL + Math.round(frac * cw);
            indicator.layout(ix, padT, ix + cw, padT + h);
            for (int i = 0; i < n; i++) {
                items[i].layout(padL + i * cw, padT, padL + (i + 1) * cw, padT + h);
            }
        }

        void setSelected(int mode, boolean animate) {
            mode = Math.max(0, Math.min(n - 1, mode));
            sel = mode;
            float target = mode;
            if (anim != null) { anim.cancel(); anim = null; }
            for (int i = 0; i < n; i++) {
                fromColors[i] = items[i].getCurrentTextColor();
                toColors[i] = i == mode ? Color().onAcc : Color().fgDim;
            }
            if (!animate || getWidth() == 0) {
                frac = target;
                for (int i = 0; i < n; i++) items[i].setTextColor(toColors[i]);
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
                for (int i = 0; i < n; i++) {
                    items[i].setTextColor((Integer) argb.evaluate(tt, fromColors[i], toColors[i]));
                }
                requestLayout();
            });
            anim.start();
        }

        @Override public void applyPalette(Palette p) {
            setBackground(Gfx.glass(getContext(), p, 12, false));
            indicator.setBackground(Shapes.fill(getContext(), p.acc, 9));
            for (int i = 0; i < n; i++) items[i].setTextColor(i == sel ? p.onAcc : p.fgDim);
            invalidate();
        }
    }

    /** A tiny pill switch, drawn directly; the knob slides and the track color cross-fades. */
    private final class SwitchDot extends View implements Themed {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF knobRect = new RectF();
        private final Path path = new Path();
        private boolean on = true;
        private float pos = 1f;
        private ValueAnimator anim;
        private Palette p;

        SwitchDot(Context ctx) {
            super(ctx);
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
            // Track is the shared glass pill; the accent is painted over it on the "on" side.
            setBackground(Gfx.glass(getContext(), p != null ? p : Color(), 12, false));
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            Palette pal = p != null ? p : Color();
            trackRect.set(0, 0, w, h);
            if (pos > 0.02f) {
                trackPaint.setColor(pal.acc);
                trackPaint.setAlpha(Math.round(255 * pos));
                Shapes.draw(c, path, trackRect, Shapes.pill(trackRect), trackPaint);
            }
            float inset = Gfx.dpf(getContext(), 2.5f);
            float r = h / 2f - inset;
            float cx = r + inset + (w - 2f * (r + inset)) * pos;
            knobPaint.setColor(Palette.lerpColor(pal.light ? 0xFF6E6A80 : 0xFFFFFFFF, pal.onAcc, pos));
            knobRect.set(cx - r, h / 2f - r, cx + r, h / 2f + r);
            Shapes.draw(c, path, knobRect, Shapes.pill(knobRect), knobPaint);
        }
    }
}
