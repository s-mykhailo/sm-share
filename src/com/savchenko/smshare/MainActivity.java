package com.savchenko.smshare;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * "Pulse / Glass Drift" UI, built programmatically (no XML layouts, no AndroidX), per the
 * approved concept at UI-STYLE.md. Transfer logic (Share/Direct/Bt/Receiver/NdefHceService)
 * is untouched; this class only owns presentation + wiring user taps to that logic.
 */
public class MainActivity extends Activity implements SettingsView.Callbacks {

    private static final int PICK_FILE = 1;
    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final int REQ_PERM = 2, REQ_BT = 3, REQ_DISC = 4, REQ_INSTALL_PERM = 5;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private NfcAdapter nfc;
    private int pendingBt;
    private Palette palette;

    // views
    private BgView bg;
    private FrameLayout root, activeOverlayHost;
    private LinearLayout track, thumbsGrid, modesList, recvList, homePane, recvPane;
    private FrameLayout thumbsWrap;
    private boolean settingsOpen;
    private TextView thumbSingle, modeDesc[] = new TextView[3];
    private View dotLocal, dotDirect, dotBt;
    private View tabHome, tabReceive, fab;
    private LinearLayout topBar, tabBar;
    private FrameLayout paneStack;
    private SettingsView settings;
    private ActiveMode activeLocal, activeDirect, activeBt;
    private int screenW, screenH;
    private int paneIdx = 0;
    private float dragStartX, dragCurX;
    private boolean dragging;
    private String activeMode; // "local" | "direct" | "bt" | null

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        nfc = NfcAdapter.getDefaultAdapter(this);
        palette = Palette.of(Prefs.accent(this), resolveLight());
        buildUi();
        Share.listener = text -> ui.post(() -> setActiveMeta(text));
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleIntent(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            if (nfc != null) CardEmulation.getInstance(nfc)
                    .setPreferredService(this, new ComponentName(this, NdefHceService.class));
        } catch (Exception ignored) {}
        bg.start();
        refresh();
        refreshPermissionRows();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            if (nfc != null) CardEmulation.getInstance(nfc).unsetPreferredService(this);
        } catch (Exception ignored) {}
        bg.stop();
    }

    private boolean resolveLight() {
        int mode = Prefs.themeMode(this);
        if (mode == Prefs.MODE_LIGHT) return true;
        if (mode == Prefs.MODE_DARK) return false;
        int flags = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return flags != android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private int dp(int v) { return Gfx.dp(this, v); }

    // ---------- UI build ----------

    private void buildUi() {
        root = new FrameLayout(this);

        bg = new BgView(this);
        bg.setPalette(palette);
        bg.setMatrixOn(Prefs.matrixOn(this));
        root.addView(bg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        paneStack = buildPaneStack();
        content.addView(paneStack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FadeView fade = new FadeView(this);
        fade.setPalette(palette);
        FrameLayout.LayoutParams fadeLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110));
        content.addView(fade, fadeLp);

        topBar = buildTopBar();
        content.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        activeOverlayHost = new FrameLayout(this);
        content.addView(activeOverlayHost, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activeLocal = buildActiveMode(Icons.LOCAL, "Прикладіть другий пристрій",
                "Піднесіть телефони одна до одної спинками. NFC передасть посилання, завантаження почнеться автоматично.");
        activeDirect = buildActiveMode(Icons.DIRECT, "Мережа готова",
                "Прикладіть другий телефон (SM Share відкритий) — він підключиться сам і збереже файли у Завантаження.");
        activeBt = buildActiveMode(Icons.BT, "Шукаю пристрій",
                "Обери пристрій зі списку спарених або поруч — передача почнеться одразу після підтвердження на ньому.");

        tabBar = buildTabBar();
        content.addView(tabBar, bottomTabBarLp());

        settings = new SettingsView(this, this);
        content.addView(settings, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        final int topBarPadL = topBar.getPaddingLeft(), topBarPadT = topBar.getPaddingTop(),
                topBarPadR = topBar.getPaddingRight(), topBarPadB = topBar.getPaddingBottom();
        final int tabBarMarginB = bottomTabBarLp().bottomMargin;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            topBar.setPadding(topBarPadL, topBarPadT + top, topBarPadR, topBarPadB);
            FrameLayout.LayoutParams tlp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
            tlp.bottomMargin = tabBarMarginB + bottom;
            tabBar.setLayoutParams(tlp);
            settings.applyInsets(top, bottom);
            return insets;
        });
        root.requestApplyInsets();
        setContentView(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            screenW = root.getWidth();
            screenH = root.getHeight();
            if (screenW > 0 && homePane.getLayoutParams().width != screenW) {
                homePane.getLayoutParams().width = screenW;
                recvPane.getLayoutParams().width = screenW;
                homePane.requestLayout();
                recvPane.requestLayout();
                track.setTranslationX(-paneIdx * screenW);
            }
            int barH = topBar.getHeight();
            FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) paneStack.getLayoutParams();
            if (barH > 0 && plp.topMargin != barH) {
                plp.topMargin = barH;
                paneStack.setLayoutParams(plp);
            }
        });
        applyPaletteToAll();
    }

    private FrameLayout.LayoutParams bottomTabBarLp() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = dp(14); lp.rightMargin = dp(14); lp.bottomMargin = dp(26);
        return lp;
    }

    private LinearLayout buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(16), dp(16), dp(2));

        TextView brand = new TextView(this);
        brand.setText("SM Share");
        brand.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        brand.setTextSize(19f);
        bar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));

        View settingsBtn = iconBtn(Icons.SETTINGS);
        settingsBtn.setOnClickListener(v -> openSettings());
        bar.addView(settingsBtn, dp(32), dp(32));
        this.topBarBrand = brand;
        return bar;
    }

    private TextView topBarBrand;

    private View iconBtn(String icon) {
        View v = new View(this) {
            private Palette lastPalette;
            @Override protected void onDraw(android.graphics.Canvas c) {
                if (lastPalette != palette) { setBackground(Gfx.glassCircle(getContext(), palette)); lastPalette = palette; }
                int w = getWidth(), h = getHeight(), pad = dp(8);
                android.graphics.drawable.Drawable d = Icons.drawable(icon, palette.fgDim);
                d.setBounds(pad, pad, w - pad, h - pad);
                d.draw(c);
            }
        };
        Gfx.pressScale(v, 0.93f);
        return v;
    }

    private FrameLayout buildPaneStack() {
        SwipeStack stack = new SwipeStack(this);
        track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);

        homePane = buildHomePane();
        recvPane = buildReceivePane();
        track.addView(homePane, new LinearLayout.LayoutParams(-2, -1));
        track.addView(recvPane, new LinearLayout.LayoutParams(-2, -1));

        // track is intentionally wider than its parent (2 full-width panes side by side);
        // paneStack clips to its own bounds by default, giving the sliding viewport effect.
        stack.addView(track, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return stack;
    }

    /**
     * Mode cards and receive rows are clickable, so a plain OnTouchListener on the parent never
     * sees a drag that starts over them - the child consumes ACTION_DOWN for its own click
     * handling and the parent's listener is never invoked for the rest of that gesture. Only
     * intercepting from onInterceptTouchEvent (like ViewPager does) lets a real horizontal drag
     * take over mid-gesture while taps on cards still reach their own click listeners.
     */
    private final class SwipeStack extends FrameLayout {
        private float downX, downY;
        private boolean intercepting;
        SwipeStack(Context c) { super(c); }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY(); intercepting = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!intercepting) {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (Math.abs(dx) > dp(8) && Math.abs(dx) > Math.abs(dy)) {
                            intercepting = true;
                            dragging = true; dragStartX = dragCurX = e.getRawX();
                        }
                    }
                    return intercepting;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    intercepting = false;
                    return false;
                default:
                    return false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            return onPaneTouch(this, e);
        }
    }

    private boolean onPaneTouch(View v, MotionEvent e) {
        int w = v.getWidth();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true; dragStartX = dragCurX = e.getRawX();
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                dragCurX = e.getRawX();
                float dx = dragCurX - dragStartX;
                track.setTranslationX(-paneIdx * w + dx);
                bg.setTranslationX((-paneIdx * w + dx) * 0.22f);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                float moved = dragCurX - dragStartX;
                if (Math.abs(moved) > w * 0.16f) setPane(moved < 0 ? 1 : 0);
                else setPane(paneIdx);
                return true;
            default: return false;
        }
    }

    private void setPane(int idx) {
        paneIdx = Math.max(0, Math.min(1, idx));
        int w = track.getWidth() > 0 ? track.getWidth() / 2 : screenW;
        track.animate().translationX(-paneIdx * w).setDuration(320).setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f)).start();
        bg.animate().translationX(-paneIdx * w * 0.22f).setDuration(320).setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f)).start();
        setTabActive(tabHome, paneIdx == 0);
        setTabActive(tabReceive, paneIdx == 1);
    }

    private void setTabActive(View tab, boolean active) {
        TextView label = (TextView) ((LinearLayout) tab).getChildAt(1);
        label.setTextColor(active ? palette.acc : palette.fgMute);
        android.graphics.drawable.Drawable icon = ((android.widget.ImageView) ((LinearLayout) tab).getChildAt(0)).getDrawable();
        Icons.setTint(icon, active ? palette.acc : palette.fgMute);
        ((android.widget.ImageView) ((LinearLayout) tab).getChildAt(0)).invalidate();
    }

    // ---------- home pane ----------

    private LinearLayout buildHomePane() {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setPadding(dp(16), dp(8), dp(16), dp(96));

        pane.addView(sectionLabel("Файли", dp(4)));

        thumbsWrap = new FrameLayout(this);
        thumbsWrap.setBackground(Gfx.glass(this, palette, 16, false));
        thumbsWrap.setPadding(dp(6), dp(6), dp(6), dp(6));
        ScrollView thumbsScroll = new ScrollView(this);
        thumbsScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        thumbsGrid = new LinearLayout(this); // simple single-row/column grid via GridLayout below
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        thumbSingleGrid = grid;
        thumbsScroll.addView(grid, new ScrollView.LayoutParams(-1, -2));
        thumbsWrap.addView(thumbsScroll, new FrameLayout.LayoutParams(-1, dp(104)));
        pane.addView(thumbsWrap, new LinearLayout.LayoutParams(-1, dp(104)));

        pane.addView(sectionLabel("Як передати", dp(16)));

        modesList = new LinearLayout(this);
        modesList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams modesLp = new LinearLayout.LayoutParams(-1, -2);
        modesLp.topMargin = dp(0);
        modesList.addView(buildModeCard(Icons.LOCAL, "Локальна мережа", "NFC-дотик + Wi-Fi, без налаштувань", 0, "local"));
        modesList.addView(buildModeCard(Icons.DIRECT, "Wi-Fi Direct", "Найшвидше, 10–30 МБ/с, без роутера", 1, "direct"));
        modesList.addView(buildModeCard(Icons.BT, "Bluetooth", "Без Wi-Fi, повільніше (~0.2 МБ/с)", 2, "bt"));
        pane.addView(modesList);
        return pane;
    }

    private GridLayout thumbSingleGrid;

    private TextView sectionLabel(String text, int topMargin) {
        TextView t = new TextView(this);
        t.setText(text.toUpperCase());
        t.setTextSize(10.3f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = topMargin; lp.bottomMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout buildModeCard(String icon, String title, String desc, int idx, String key) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(11), dp(13), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = idx == 0 ? 0 : dp(7);
        card.setLayoutParams(lp);
        card.setTag("modecard");
        card.setBackground(Gfx.glass(this, palette, 17, false));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View ic = iconChip(icon);
        row.addView(ic, dp(28), dp(28));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(12.8f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = dp(9);
        row.addView(t, tlp);

        View dot = new View(this);
        row.addView(dot, dp(6), dp(6));
        if (idx == 0) dotLocal = dot; else if (idx == 1) dotDirect = dot; else dotBt = dot;

        card.addView(row);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(10.5f);
        d.setMaxLines(1);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(4);
        d.setLayoutParams(dlp);
        card.addView(d);
        modeDesc[idx] = d;

        card.setOnClickListener(v -> onModeTap(key));
        Gfx.pressScale(card, 0.97f);
        return card;
    }

    private View iconChip(String icon) {
        View v = new View(this) {
            private Palette lastPalette;
            @Override protected void onDraw(android.graphics.Canvas c) {
                if (lastPalette != palette) {
                    GradientDrawable d = new GradientDrawable();
                    d.setCornerRadius(Gfx.dpf(getContext(), 9));
                    d.setColor(palette.accAlpha(20));
                    setBackground(d);
                    lastPalette = palette;
                }
                int w = getWidth(), h = getHeight(), pad = dp(6);
                android.graphics.drawable.Drawable icn = Icons.drawable(icon, palette.acc);
                icn.setBounds(pad, pad, w - pad, h - pad);
                icn.draw(c);
            }
        };
        return v;
    }

    // ---------- receive pane ----------

    private LinearLayout buildReceivePane() {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setPadding(dp(16), dp(8), dp(16), dp(96));
        pane.addView(sectionLabel("Отримати файл", dp(4)));
        pane.addView(recvHint("Роздача вимикається автоматично. Обери, як приймаєш.", dp(0), dp(12)));
        pane.addView(recvItem(Icons.DIRECT, "По Wi-Fi Direct", "Прикладіть пристрої — підключення саме", () -> activate("direct")));
        pane.addView(recvItem(Icons.BT, "По Bluetooth", "Телефон видимий 5 хв для парного", this::startBtReceive));
        pane.addView(recvHint("Передача по NFC/локальній мережі — приймати окремо не треба, просто розблокуй і піднеси телефон.", dp(4), 0));
        return pane;
    }

    private TextView recvHint(String text, int topMargin, int bottomMargin) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(10.9f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = topMargin; lp.bottomMargin = bottomMargin;
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout recvItem(String icon, String title, String desc, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(13), dp(13), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setTag("recvitem");
        row.setBackground(Gfx.glass(this, palette, 16, false));

        View ic = iconChip32(icon);
        row.addView(ic, dp(32), dp(32));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(-2, -2);
        txtLp.leftMargin = dp(10);
        TextView t = new TextView(this);
        t.setText(title); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(12.3f);
        TextView d = new TextView(this);
        d.setText(desc); d.setTextSize(10.2f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.topMargin = dp(2);
        d.setLayoutParams(dlp);
        txt.addView(t); txt.addView(d);
        row.addView(txt, txtLp);

        row.setOnClickListener(v -> onClick.run());
        Gfx.pressScale(row, 0.97f);
        return row;
    }

    private View iconChip32(String icon) {
        View v = new View(this) {
            private Palette lastPalette;
            @Override protected void onDraw(android.graphics.Canvas c) {
                if (lastPalette != palette) {
                    GradientDrawable d = new GradientDrawable();
                    d.setCornerRadius(Gfx.dpf(getContext(), 9));
                    d.setColor(palette.accAlpha(20));
                    setBackground(d);
                    lastPalette = palette;
                }
                int w = getWidth(), h = getHeight(), pad = dp(8);
                android.graphics.drawable.Drawable icn = Icons.drawable(icon, palette.acc);
                icn.setBounds(pad, pad, w - pad, h - pad);
                icn.draw(c);
            }
        };
        return v;
    }

    // ---------- tab bar ----------

    private LinearLayout buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), 0, dp(18), 0);
        bar.setBackground(Gfx.glass(this, palette, 20, false));
        // the floating "+" FAB pokes 40dp above this bar via a negative margin (see fab below);
        // LinearLayout clips children to its own bounds by default, which would cut it in half.
        bar.setClipChildren(false);
        bar.setClipToPadding(false);

        tabHome = tab(Icons.HOME, "Головна");
        tabHome.setOnClickListener(v -> setPane(0));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(54), -1);
        bar.addView(tabHome, tlp);

        View space1 = new View(this);
        bar.addView(space1, new LinearLayout.LayoutParams(0, -1, 1f));

        fab = fabButton();
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(62), dp(62));
        flp.topMargin = dp(-40);
        bar.addView(fab, flp);

        View space2 = new View(this);
        bar.addView(space2, new LinearLayout.LayoutParams(0, -1, 1f));

        tabReceive = tab(Icons.RECEIVE, "Отримати");
        tabReceive.setOnClickListener(v -> setPane(1));
        bar.addView(tabReceive, new LinearLayout.LayoutParams(dp(54), -1));
        return bar;
    }

    private LinearLayout tab(String icon, String label) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setImageDrawable(Icons.drawable(icon, palette.fgMute));
        t.addView(iv, dp(18), dp(18));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(9.3f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(3);
        tv.setLayoutParams(lp);
        t.addView(tv);
        return t;
    }

    private View fabButton() {
        View v = new View(this) {
            private Palette lastPalette;
            @Override protected void onDraw(android.graphics.Canvas c) {
                if (lastPalette != palette) { setBackground(Gfx.glass(getContext(), palette, 31, false)); lastPalette = palette; }
                int w = getWidth(), h = getHeight(), pad = dp(19);
                android.graphics.drawable.Drawable icn = Icons.drawable(Icons.PLUS, palette.acc);
                icn.setBounds(pad, pad, w - pad, h - pad);
                icn.draw(c);
            }
        };
        v.setOnClickListener(x -> addFile());
        Gfx.pressScale(v, 0.93f);
        return v;
    }

    // ---------- active mode (fullscreen pulse) ----------

    private final class ActiveMode {
        FrameLayout root;
        PulseIconView pulse;
        TextView title, desc, meta;
        View stop;
    }

    private ActiveMode buildActiveMode(String icon, String title, String desc) {
        ActiveMode a = new ActiveMode();
        a.root = new FrameLayout(this);
        a.root.setVisibility(View.GONE);
        a.root.setAlpha(0f);
        a.root.setScaleX(0.94f); a.root.setScaleY(0.94f);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(32), dp(26), dp(32), dp(26));

        a.pulse = new PulseIconView(this);
        a.pulse.setPalette(palette);
        a.pulse.setIcon(icon);
        col.addView(a.pulse, dp(92), dp(92));

        a.title = new TextView(this);
        a.title.setText(title);
        a.title.setTypeface(Typeface.DEFAULT_BOLD);
        a.title.setTextSize(15.5f);
        a.title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = dp(20); tlp.bottomMargin = dp(6);
        col.addView(a.title, tlp);

        a.desc = new TextView(this);
        a.desc.setText(desc);
        a.desc.setTextSize(11.3f);
        a.desc.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(230), -2);
        col.addView(a.desc, dlp);

        a.meta = new TextView(this);
        a.meta.setTextSize(10.3f);
        a.meta.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.topMargin = dp(14);
        col.addView(a.meta, mlp);

        a.stop = new TextView(this) {
            private Palette lastPalette;
            @Override protected void onDraw(android.graphics.Canvas c) {
                if (lastPalette != palette) { setBackground(Gfx.glass(getContext(), palette, 15, false)); lastPalette = palette; }
            }
        };
        ((TextView) a.stop).setText("Зупинити");
        ((TextView) a.stop).setGravity(Gravity.CENTER);
        ((TextView) a.stop).setTypeface(Typeface.DEFAULT_BOLD);
        ((TextView) a.stop).setTextSize(12.3f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, dp(42));
        slp.topMargin = dp(22);
        a.stop.setPadding(dp(24), 0, dp(24), 0);
        a.stop.setOnClickListener(v -> stopTransfer());
        col.addView(a.stop, slp);

        a.root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activeOverlayHost.addView(a.root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return a;
    }

    private ActiveMode activeModeFor(String key) {
        if ("local".equals(key)) return activeLocal;
        if ("direct".equals(key)) return activeDirect;
        return activeBt;
    }

    private void activate(String key) {
        activeMode = key;
        ActiveMode a = activeModeFor(key);
        a.root.setVisibility(View.VISIBLE);
        a.root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.1f)).start();
        a.pulse.startPulsing();
        if ("direct".equals(key)) startFast();
        else if ("bt".equals(key)) { if (Share.active()) startBtSend(); }
        refresh();
    }

    private void deactivate() {
        if (activeMode == null) return;
        ActiveMode a = activeModeFor(activeMode);
        a.root.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(220)
                .withEndAction(() -> a.root.setVisibility(View.GONE)).start();
        a.pulse.stopPulsing();
        activeMode = null;
    }

    private void stopTransfer() {
        Direct.stop(); Share.stop(); Bt.stopListen();
        deactivate();
        refresh();
    }

    private void setActiveMeta(String text) {
        if (activeMode != null) activeModeFor(activeMode).meta.setText(text);
    }

    private void onModeTap(String key) {
        activate(key);
    }

    // ---------- refresh / files ----------

    private void refresh() {
        boolean nfcOff = nfc == null || !nfc.isEnabled();
        setDot(dotLocal, !nfcOff);
        setDot(dotDirect, true);
        setDot(dotBt, true);

        if (Bt.listening) {
            modeDesc[2].setText("Чекаю файл по Bluetooth…");
        } else {
            modeDesc[2].setText("Без Wi-Fi, повільніше (~0.2 МБ/с)");
        }

        boolean hasFile = Share.active();
        thumbSingleGrid.removeAllViews();
        if (hasFile) {
            thumbSingleGrid.addView(buildThumb(extOf(Share.name), Share.size >= 0 ? MainActivity.human(Share.size) : ""));
        }

        if (activeMode == null && Receiver.busy) {
            // passive NFC receive in progress; no dedicated overlay key for it, status goes through Share.listener
        }
    }

    private void setDot(View dot, boolean ok) {
        if (dot == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(ok ? palette.ok : palette.warn);
        dot.setBackground(d);
    }

    private View buildThumb(String ext, String size) {
        FrameLayout t = new FrameLayout(this);
        // the "rm" (x) button below pokes 5dp past this view's own edge via a negative margin;
        // FrameLayout clips children to its own bounds by default, which cut it off.
        t.setClipChildren(false);
        t.setClipToPadding(false);
        GradientDrawable bgd = Gfx.glass(this, palette, 13, true);
        t.setBackground(bgd);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView extTv = new TextView(this);
        extTv.setText(ext);
        extTv.setTextColor(palette.fg);
        extTv.setTypeface(Typeface.DEFAULT_BOLD);
        extTv.setTextSize(9.2f);
        extTv.setGravity(Gravity.CENTER);
        col.addView(extTv);
        TextView szTv = new TextView(this);
        szTv.setText(size);
        szTv.setTextColor(palette.fgMute);
        szTv.setTextSize(7.8f);
        szTv.setGravity(Gravity.CENTER);
        col.addView(szTv);
        t.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        View rm = new View(this) {
            private Palette lastPalette;
            @Override protected void onDraw(android.graphics.Canvas c) {
                if (lastPalette != palette) { setBackground(Gfx.glassCircle(getContext(), palette)); lastPalette = palette; }
                android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                p.setColor(palette.fgDim);
                p.setStrokeWidth(Gfx.dpf(getContext(), 1.4f));
                int w = getWidth(), h = getHeight(), pad = dp(4);
                c.drawLine(pad, pad, w - pad, h - pad, p);
                c.drawLine(w - pad, pad, pad, h - pad, p);
            }
        };
        rm.setOnClickListener(v -> { Direct.stop(); Share.stop(); Bt.stopListen(); refresh(); });
        FrameLayout.LayoutParams rmLp = new FrameLayout.LayoutParams(dp(16), dp(16));
        rmLp.gravity = Gravity.TOP | Gravity.END;
        rmLp.topMargin = dp(-5); rmLp.rightMargin = dp(-5);
        t.addView(rm, rmLp);

        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
        glp.width = dp(56); glp.height = dp(56);
        glp.setMargins(dp(3), dp(3), dp(3), dp(3));
        t.setLayoutParams(glp);
        return t;
    }

    private static String extOf(String name) {
        if (name == null) return "FILE";
        int i = name.lastIndexOf('.');
        return i < 0 || i == name.length() - 1 ? "FILE" : name.substring(i + 1).toUpperCase();
    }

    static String human(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1024 * 1024) return String.format("%.1f КБ", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format("%.1f МБ", b / 1048576.0);
        return String.format("%.2f ГБ", b / 1073741824.0);
    }

    private void addFile() {
        pickFile();
    }

    // ---------- швидкий режим (Wi-Fi Direct) ----------

    private void startFast() {
        if (!Share.active()) return;
        String perm = Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.NEARBY_WIFI_DEVICES
                : android.Manifest.permission.ACCESS_FINE_LOCATION;
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, REQ_PERM);
            return;
        }
        setActiveMeta("Створюю швидку мережу...");
        Direct.start(this, (ok, msg) -> ui.post(() -> {
            if (!ok) setActiveMeta(msg);
            refresh();
        }));
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_PERM && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startFast();
        else if (req == REQ_PERM) setActiveMeta("Без дозволу швидкий режим не працює");
        else if (req == REQ_BT) {
            boolean all = res.length > 0;
            for (int r : res) if (r != PackageManager.PERMISSION_GRANTED) all = false;
            if (!all) setActiveMeta("Без дозволу Bluetooth не працює");
            else if (pendingBt == 1) startBtSend();
            else if (pendingBt == 2) startBtReceive();
        }
        refreshPermissionRows();
    }

    // ---------- Bluetooth між двома SM Share ----------

    private boolean ensureBt(int action) {
        String[] want = Build.VERSION.SDK_INT >= 31
                ? new String[]{android.Manifest.permission.BLUETOOTH_SCAN,
                android.Manifest.permission.BLUETOOTH_CONNECT,
                android.Manifest.permission.BLUETOOTH_ADVERTISE}
                : new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION};
        List<String> need = new ArrayList<>();
        for (String p : want) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (need.isEmpty()) return true;
        pendingBt = action;
        requestPermissions(need.toArray(new String[0]), REQ_BT);
        return false;
    }

    private void startBtReceive() {
        activate("bt");
        if (!ensureBt(2)) return;
        Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
        try { startActivityForResult(i, REQ_DISC); } catch (Exception e) { beginListen(); }
    }

    private void beginListen() {
        Bt.listen(this, this::askAccept);
        refresh();
    }

    /** Викликається з фонового потоку: питає, чи приймати файл. */
    private boolean askAccept(String name, long size, String from) {
        final boolean[] ans = new boolean[1];
        final CountDownLatch latch = new CountDownLatch(1);
        ui.post(() -> new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Прийняти файл?")
                .setMessage(name + "\n" + human(size) + (from.isEmpty() ? "" : "\nВід: " + from))
                .setCancelable(false)
                .setPositiveButton("Прийняти", (d, w) -> { ans[0] = true; latch.countDown(); })
                .setNegativeButton("Відхилити", (d, w) -> latch.countDown())
                .show());
        try { latch.await(90, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return ans[0];
    }

    private void startBtSend() {
        if (!Share.active()) return;
        if (!ensureBt(1)) return;
        BluetoothAdapter a = Bt.adapter(this);
        if (a == null) { setActiveMeta("На цьому телефоні нема Bluetooth"); return; }
        if (!a.isEnabled()) {
            try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (Exception ignored) {}
            setActiveMeta("Увімкни Bluetooth і натисни ще раз");
            return;
        }
        showDevicePicker(a);
    }

    private void showDevicePicker(BluetoothAdapter a) {
        final List<BluetoothDevice> devs = new ArrayList<>();
        final ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1,
                new ArrayList<String>());
        ad.add("Телефон без SM Share (системний обмін)");
        devs.add(null);
        try {
            for (BluetoothDevice d : a.getBondedDevices()) {
                devs.add(d);
                String n = null;
                try { n = d.getName(); } catch (Exception ignored) {}
                ad.add(n != null ? n : d.getAddress());
            }
        } catch (Exception ignored) {}
        final BroadcastReceiver rc = new FoundReceiver(devs, ad);
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rc, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rc, f);
        try { a.startDiscovery(); } catch (Exception ignored) {}
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Кому передати? (на ньому: Отримати по Bluetooth)")
                .setAdapter(ad, (d, which) -> {
                    try { a.cancelDiscovery(); } catch (Exception ignored) {}
                    if (which == 0) sendBluetooth();
                    else Bt.send(this, devs.get(which));
                })
                .setOnDismissListener(d -> {
                    try { unregisterReceiver(rc); } catch (Exception ignored) {}
                    try { a.cancelDiscovery(); } catch (Exception ignored) {}
                })
                .show();
    }

    // ---------- Bluetooth: системний обмін (для телефона без SM Share) ----------

    private void sendBluetooth() {
        if (!Share.active()) return;
        PackageManager pm = getPackageManager();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(Share.mime != null ? Share.mime : "application/octet-stream");
        send.putExtra(Intent.EXTRA_STREAM, ShareProvider.uriFor(Share.name));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        String btPkg = null;
        for (ResolveInfo ri : pm.queryIntentActivities(send, 0)) {
            String p = ri.activityInfo.packageName;
            if (p.toLowerCase().contains("bluetooth")) { btPkg = p; break; }
        }
        try {
            if (btPkg != null) {
                send.setPackage(btPkg);
                startActivity(send);
            } else {
                startActivity(Intent.createChooser(send, "Передати через Bluetooth"));
            }
        } catch (Exception e) {
            setActiveMeta("Не вдалося відкрити Bluetooth-обмін");
        }
    }

    // ---------- вибір ----------

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, PICK_FILE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DISC) { beginListen(); return; }
        if (req == PICK_FILE && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (Exception ignored) {}
            useUri(u);
        }
    }

    private void handleIntent(Intent i) {
        if (Receiver.isP2p(i)) { Receiver.receive(this, i); return; }
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) useUri(u);
        }
    }

    private void useUri(Uri u) {
        String n = "file";
        long sz = -1;
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && c.getString(ni) != null) n = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) sz = c.getLong(si);
            }
        } catch (Exception ignored) {}
        String m = getContentResolver().getType(u);
        if (n.toLowerCase().endsWith(".apk")) m = APK_MIME;
        if (m == null) m = "application/octet-stream";
        Share.set(this, u, null, n, sz, m);
        refresh();
        setPane(0);
    }

    private void pickApp() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            boolean split = ai.splitSourceDirs != null && ai.splitSourceDirs.length > 0;
            if (!system && !split && ai.sourceDir != null) apps.add(ai);
        }
        Collections.sort(apps, (x, y) -> pm.getApplicationLabel(x).toString()
                .compareToIgnoreCase(pm.getApplicationLabel(y).toString()));
        String[] labels = new String[apps.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = pm.getApplicationLabel(apps.get(i)).toString();

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Який додаток передати?")
                .setItems(labels, (d, which) -> {
                    ApplicationInfo ai = apps.get(which);
                    File f = new File(ai.sourceDir);
                    String n = labels[which].replaceAll("[\\\\/:*?\"<>|]", "_") + ".apk";
                    Share.set(this, null, f, n, f.length(), APK_MIME);
                    refresh();
                    setPane(0);
                })
                .show();
    }

    // ---------- settings overlay ----------

    private void openSettings() {
        settings.setThemeMode(Prefs.themeMode(this));
        settings.setAccent(palette.acc);
        settings.setMatrixOn(Prefs.matrixOn(this));
        refreshPermissionRows();
        topBar.setVisibility(View.INVISIBLE);
        paneStack.setVisibility(View.INVISIBLE);
        tabBar.setVisibility(View.INVISIBLE);
        settingsOpen = true;
        settings.open(palette, screenW > 0 ? screenW : root.getWidth());
    }

    @Override
    public void onBackPressed() {
        if (settingsOpen) { onClose(); return; }
        super.onBackPressed();
    }

    private void refreshPermissionRows() {
        List<SettingsView.PermRow> rows = new ArrayList<>();
        boolean nfcOn = nfc != null && nfc.isEnabled();
        rows.add(new SettingsView.PermRow("nfc", "NFC", "Передача дотиком", nfcOn, true));

        boolean btGranted;
        if (Build.VERSION.SDK_INT >= 31) {
            btGranted = checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(android.Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
        } else {
            btGranted = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
        rows.add(new SettingsView.PermRow("bt", "Bluetooth", "Передача/приймання", btGranted, true));

        String nearbyPerm = Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.NEARBY_WIFI_DEVICES
                : android.Manifest.permission.ACCESS_FINE_LOCATION;
        boolean nearbyGranted = checkSelfPermission(nearbyPerm) == PackageManager.PERMISSION_GRANTED;
        rows.add(new SettingsView.PermRow("wifi", "Пристрої поруч (Wi-Fi)", "Для Wi-Fi Direct", nearbyGranted, true));

        boolean installGranted = Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
        rows.add(new SettingsView.PermRow("install", "Встановлення застосунків", "Щоб поставити отриманий APK", installGranted, true));

        settings.setPermissions(rows);
    }

    @Override public void onClose() {
        settingsOpen = false;
        settings.animateClose(screenW > 0 ? screenW : root.getWidth(), () -> {
            topBar.setVisibility(View.VISIBLE);
            paneStack.setVisibility(View.VISIBLE);
            tabBar.setVisibility(View.VISIBLE);
        });
    }

    @Override public void onThemeMode(int mode) {
        Prefs.setThemeMode(this, mode);
        applyThemeChange();
    }

    @Override public void onAccent(int color) {
        Prefs.setAccent(this, color);
        palette = Palette.of(color, palette.light);
        applyPaletteToAll();
    }

    @Override public void onMatrixToggle(boolean on) {
        Prefs.setMatrixOn(this, on);
        bg.setMatrixOn(on);
    }

    @Override public void onPermissionTap(String key) {
        switch (key) {
            case "nfc":
                startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
                break;
            case "bt":
                ensureBt(0);
                break;
            case "wifi": {
                String perm = Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.NEARBY_WIFI_DEVICES
                        : android.Manifest.permission.ACCESS_FINE_LOCATION;
                requestPermissions(new String[]{perm}, REQ_PERM);
                break;
            }
            case "install": {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                try { startActivityForResult(i, REQ_INSTALL_PERM); } catch (Exception ignored) {}
                break;
            }
            default: break;
        }
    }

    @Override public void onCheckUpdates(Runnable onDone) {
        ui.postDelayed(onDone, 700);
    }

    private void applyThemeChange() {
        palette = Palette.of(palette.acc, resolveLight());
        applyPaletteToAll();
    }

    private void applyPaletteToAll() {
        bg.setPalette(palette);
        refresh();
        tabBar.setBackground(Gfx.glass(this, palette, 20, false));
        setTabActive(tabHome, paneIdx == 0);
        setTabActive(tabReceive, paneIdx == 1);
        thumbsWrap.setBackground(Gfx.glass(this, palette, 16, false));
        for (int i = 0; i < modesList.getChildCount(); i++) {
            modesList.getChildAt(i).setBackground(Gfx.glass(this, palette, 17, false));
        }
        for (int i = 0; i < recvPane.getChildCount(); i++) {
            View v = recvPane.getChildAt(i);
            if ("recvitem".equals(v.getTag())) v.setBackground(Gfx.glass(this, palette, 16, false));
        }
        if (settings != null) settings.applyPalette(palette);
        // most custom views pull `palette` live in onDraw(); a redraw pass is enough to re-skin them.
        root.invalidate();
        invalidateTree(root);
    }

    private void invalidateTree(View v) {
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) invalidateTree(g.getChildAt(i));
        }
    }
}
