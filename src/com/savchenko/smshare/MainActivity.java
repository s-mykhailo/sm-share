package com.savchenko.smshare;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.IntentFilter;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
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
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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

    // Bottom chrome geometry, all in dp, applied on top of the navigation-bar inset exactly once.
    private static final int TAB_BAR_HEIGHT_DP = 72;
    private static final int TAB_BAR_BOTTOM_DP = 11;   // bar sits 10-12dp above the nav inset
    private static final int FAB_SIZE_DP = 74;
    private static final int FAB_BOTTOM_DP = 27;       // so its top rises ~18dp above the bar
    private static final int FAB_PAD_DP = 22;          // 30dp plus icon inside the 74dp button
    private static final int FILES_GRID_COLUMNS = 4;
    private static final float FILE_GRID_MAX_ROWS = 2.4f;
    private static final int TILE_RADIUS_DP = 18;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private NfcAdapter nfc;
    private int pendingBt;
    private Palette palette;

    // views
    private BgView bg;
    private FrameLayout mainLayer;
    private View scrim;
    private FadeView fade;
    private FrameLayout root, activeOverlayHost;
    private LinearLayout modesList, homePane, recvPane, topBar, tabBar;
    private LinearLayout filesHost;
    private FileGrid filesGrid;
    private FileScroller filesScroll;
    private View detachTile;
    private final List<TileEntry> tileEntries = new ArrayList<>();
    private boolean settingsOpen;
    private TextView modeDesc[] = new TextView[3];
    private View dotLocal, dotDirect, dotBt;
    private View tabHome, tabReceive;
    private final TextView[] tabLabels = new TextView[2];
    private final ImageView[] tabIcons = new ImageView[2];
    private final ValueAnimator[] tabTextAnims = new ValueAnimator[2];
    private final ValueAnimator[] tabIconAnims = new ValueAnimator[2];
    private FabView fab;
    private FrameLayout.LayoutParams fabLp;
    private PanePager pager;
    private FrameLayout paneStack;
    private SettingsView settings;
    private ActiveMode activeLocal, activeDirect, activeBt;
    private ValueAnimator paneAnim, paletteAnim;
    private int screenW, screenH;
    private int paneIdx = 0;
    private String activeMode; // "local" | "direct" | "bt" | null
    private TextView topBarBrand;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        nfc = NfcAdapter.getDefaultAdapter(this);
        Shapes.load(this);
        palette = Palette.of(Prefs.accent(this), resolveLight());
        buildUi();
        applySystemBars();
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
        if (mainLayer.getVisibility() == View.VISIBLE) bg.start();
        if (settingsOpen) settings.bg.start();
        refresh();
        refreshPermissionRows();
        // A press animation can be cut short when the file picker opens; never leave the FAB
        // scaled/asymmetric after coming back.
        if (fab != null) {
            fab.animate().cancel();
            fab.setScaleX(1f);
            fab.setScaleY(1f);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            if (nfc != null) CardEmulation.getInstance(nfc).unsetPreferredService(this);
        } catch (Exception ignored) {}
        bg.stop();
        settings.bg.stop();
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (pager != null) pager.requestLayout();
        root.requestApplyInsets();
        if (Prefs.themeMode(this) == Prefs.MODE_AUTO) {
            animatePaletteTo(Palette.of(Prefs.accent(this), resolveLight()));
        } else {
            applyPaletteToAll();
        }
    }

    private boolean resolveLight() {
        int mode = Prefs.themeMode(this);
        if (mode == Prefs.MODE_LIGHT) return true;
        if (mode == Prefs.MODE_DARK) return false;
        int flags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return flags != Configuration.UI_MODE_NIGHT_YES;
    }

    private int dp(int v) { return Gfx.dp(this, v); }

    // ---------- UI build ----------

    private void buildUi() {
        root = new FrameLayout(this);

        bg = new BgView(this);
        bg.setPalette(palette);
        bg.setEffect(Prefs.effect(this));
        mainLayer = new FrameLayout(this);
        root.addView(mainLayer, new FrameLayout.LayoutParams(-1, -1));
        mainLayer.addView(bg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout content = new FrameLayout(this);
        // The FAB straddles the tab bar; never let the parent clip its ring/icon.
        content.setClipChildren(false);
        bg.setGlassRoot(content);
        mainLayer.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        paneStack = buildPaneStack();
        content.addView(paneStack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        fade = new FadeView(this);
        fade.setPalette(palette);
        content.addView(fade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)));

        topBar = buildTopBar();
        content.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tabBar = buildTabBar();
        content.addView(tabBar, bottomTabBarLp());

        fab = new FabView(this, FAB_PAD_DP);
        fab.setOnClickListener(x -> addFile());
        Gfx.pressScale(fab, 0.93f);
        fabLp = new FrameLayout.LayoutParams(dp(FAB_SIZE_DP), dp(FAB_SIZE_DP));
        fabLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        fabLp.bottomMargin = dp(FAB_BOTTOM_DP);
        content.addView(fab, fabLp);

        activeOverlayHost = new FrameLayout(this);
        content.addView(activeOverlayHost, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activeLocal = buildActiveMode(Icons.LOCAL, "Прикладіть другий пристрій",
                "Піднесіть телефони одна до одної спинками. NFC передасть посилання, завантаження почнеться автоматично.");
        activeDirect = buildActiveMode(Icons.DIRECT, "Мережа готова",
                "Прикладіть другий телефон (SM Share відкритий) — він підключиться сам і збереже файли у Завантаження.");
        activeBt = buildActiveMode(Icons.BT, "Шукаю пристрій",
                "Обери пристрій зі списку спарених або поруч — передача почнеться одразу після підтвердження на ньому.");

        settings = new SettingsView(this, this);
        scrim = new View(this);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0f);
        scrim.setVisibility(View.GONE);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        settings.bg.setEffect(Prefs.effect(this));
        root.addView(settings, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        final int topBarPadL = topBar.getPaddingLeft(), topBarPadT = topBar.getPaddingTop(),
                topBarPadR = topBar.getPaddingRight(), topBarPadB = topBar.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            topBar.setPadding(topBarPadL, topBarPadT + top, topBarPadR, topBarPadB);
            FrameLayout.LayoutParams tlp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
            tlp.bottomMargin = dp(TAB_BAR_BOTTOM_DP) + bottom;
            tabBar.setLayoutParams(tlp);
            fabLp.bottomMargin = dp(FAB_BOTTOM_DP) + bottom;
            fab.setLayoutParams(fabLp);
            updatePanePadding(bottom);
            ActiveMode[] modes = {activeLocal, activeDirect, activeBt};
            for (ActiveMode a : modes) {
                if (a == null) continue;
                a.col.setPadding(dp(32), dp(26) + top, dp(32), dp(26) + bottom);
            }
            settings.applyInsets(top, bottom);
            return insets;
        });
        root.requestApplyInsets();
        setContentView(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            screenW = root.getWidth();
            screenH = root.getHeight();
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
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TAB_BAR_HEIGHT_DP));
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = dp(14); lp.rightMargin = dp(14); lp.bottomMargin = dp(TAB_BAR_BOTTOM_DP);
        return lp;
    }

    private LinearLayout buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(16), dp(16), dp(2));

        TextView brand = new ThemedTextView(this, ThemedTextView.FG);
        brand.setText("SM Share");
        brand.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        brand.setTextSize(27f);
        bar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));

        View settingsBtn = new GlassIconView(this, Icons.SETTINGS, 11, GlassIconView.CIRCLE, GlassIconView.FG_DIM);
        settingsBtn.setOnClickListener(v -> openSettings());
        Gfx.pressScale(settingsBtn, 0.93f);
        bar.addView(settingsBtn, dp(46), dp(46));
        this.topBarBrand = brand;
        return bar;
    }

    private FrameLayout buildPaneStack() {
        pager = new PanePager(this);
        homePane = buildHomePane();
        recvPane = buildReceivePane();
        pager.addView(wrapScroll(homePane), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pager.addView(wrapScroll(recvPane), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updatePanePadding(0);
        return pager;
    }

    private ScrollView wrapScroll(LinearLayout pane) {
        PaneViewport sv = new PaneViewport(this);
        sv.addView(pane, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /**
     * Outer pane scroll. Leaves vertical drags to the file grid's own scroller while it can still
     * scroll in that direction (and never touches horizontal drags, which belong to the pager).
     */
    private final class PaneViewport extends ScrollView {
        private final int slop = ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
        private boolean downInFiles;
        private float downX, downY;

        PaneViewport(Context c) {
            super(c);
            setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
            setClipToPadding(false);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY();
                    downInFiles = overFilesScroll(e);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (downInFiles && filesScroll != null && filesScroll.getVisibility() == View.VISIBLE) {
                        float dx = e.getX() - downX, dy = e.getY() - downY;
                        if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                            int dir = dy < 0 ? 1 : -1;
                            if (filesScroll.canScrollVertically(dir)) return false;
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    downInFiles = false;
                    break;
                default:
                    break;
            }
            return super.onInterceptTouchEvent(e);
        }

        private boolean overFilesScroll(MotionEvent e) {
            if (filesScroll == null || filesScroll.getVisibility() != View.VISIBLE
                    || !filesScroll.isAttachedToWindow()) return false;
            int[] loc = new int[2];
            filesScroll.getLocationOnScreen(loc);
            float x = e.getRawX(), y = e.getRawY();
            return x >= loc[0] && x < loc[0] + filesScroll.getWidth()
                    && y >= loc[1] && y < loc[1] + filesScroll.getHeight();
        }
    }

    /** Bottom padding so pane content can scroll clear of the bar and the FAB rising over it. */
    private int paneBottomPad() {
        int chrome = Math.max(TAB_BAR_HEIGHT_DP + TAB_BAR_BOTTOM_DP, FAB_BOTTOM_DP + FAB_SIZE_DP);
        return dp(chrome + 8);
    }

    private void updatePanePadding(int bottomInset) {
        int padBottom = paneBottomPad() + bottomInset;
        if (homePane != null) homePane.setPadding(dp(16), dp(8), dp(16), padBottom);
        if (recvPane != null) recvPane.setPadding(dp(16), dp(8), dp(16), padBottom);
    }

    /**
     * Two full-viewport panes side by side. Children are measured at the viewport width and the
     * pager scrolls by exactly one viewport per pane.
     */
    private final class PanePager extends FrameLayout {
        private final int slop;
        private float downX, downY;
        private boolean intercepting;
        private int startScroll, lastW;

        PanePager(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            int ew = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
            int eh = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(ew, eh);
            setMeasuredDimension(resolveSize(w, ws), resolveSize(h, hs));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            if (w != lastW) {
                lastW = w;
                scrollTo(paneIdx * w, 0);
                if (bg != null) bg.setParallax(-getScrollX() * 0.22f);
            }
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.layout(i * w, 0, (i + 1) * w, h);
            }
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startScroll = getScrollX();
                    intercepting = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!intercepting) {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) intercepting = true;
                    }
                    if (intercepting) dragTo(e);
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
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startScroll = getScrollX();
                    intercepting = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float mx = e.getRawX() - downX, my = e.getRawY() - downY;
                    if (Math.abs(mx) > slop && Math.abs(mx) > Math.abs(my)) dragTo(e);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float moved = e.getRawX() - downX;
                    int w = getWidth();
                    int target = paneIdx;
                    if (w > 0) {
                        if (moved < -w * 0.16f) target = paneIdx + 1;
                        else if (moved > w * 0.16f) target = paneIdx - 1;
                    }
                    setPane(target, true);
                    intercepting = false;
                    return true;
                }
                default:
                    return false;
            }
        }

        private void dragTo(MotionEvent e) {
            int w = getWidth();
            if (w <= 0) return;
            float dx = e.getRawX() - downX;
            int x = Math.round(startScroll - dx);
            if (x < 0) x = 0;
            if (x > w) x = w;
            scrollTo(x, 0);
            bg.setParallax(-x * 0.22f);
        }
    }

    private void setPane(int idx) { setPane(idx, true); }

    private void setPane(int idx, boolean animate) {
        paneIdx = Math.max(0, Math.min(1, idx));
        if (pager == null) return;
        int w = pager.getWidth();
        final int target = paneIdx * w;
        if (paneAnim != null) { paneAnim.cancel(); paneAnim = null; }
        if (!animate || w == 0) {
            pager.scrollTo(target, 0);
            bg.setParallax(-target * 0.22f);
        } else {
            final int from = pager.getScrollX();
            if (from == target) {
                bg.setParallax(-target * 0.22f);
            } else {
                paneAnim = ValueAnimator.ofInt(from, target);
                paneAnim.setDuration(320);
                paneAnim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
                paneAnim.addUpdateListener(a -> {
                    int x = (int) a.getAnimatedValue();
                    pager.scrollTo(x, 0);
                    bg.setParallax(-x * 0.22f);
                });
                paneAnim.start();
            }
        }
        setTabActive(tabHome, paneIdx == 0, animate);
        setTabActive(tabReceive, paneIdx == 1, animate);
    }

    private void setTabActive(View tab, boolean active, boolean animate) {
        int idx = tab == tabHome ? 0 : 1;
        int to = active ? palette.acc : palette.fgMute;
        animateColor(idx, tabLabels[idx], to, animate);
        animateIcon(idx, tabIcons[idx], to, animate);
    }

    private void animateColor(int idx, TextView t, int to, boolean animate) {
        if (t == null) return;
        if (!animate || t.getCurrentTextColor() == to) {
            cancelTabAnim(tabTextAnims, idx);
            t.setTextColor(to);
            return;
        }
        int from = t.getCurrentTextColor();
        cancelTabAnim(tabTextAnims, idx);
        ValueAnimator va = ValueAnimator.ofArgb(from, to);
        va.setDuration(250);
        va.addUpdateListener(a -> t.setTextColor((int) a.getAnimatedValue()));
        tabTextAnims[idx] = va;
        va.start();
    }

    private void animateIcon(int idx, ImageView iv, int to, boolean animate) {
        if (iv == null) return;
        Drawable d = iv.getDrawable();
        int from = Icons.tint(d);
        if (!animate || from == 0 || from == to) {
            cancelTabAnim(tabIconAnims, idx);
            Icons.setTint(d, to);
            iv.invalidate();
            return;
        }
        cancelTabAnim(tabIconAnims, idx);
        ValueAnimator va = ValueAnimator.ofArgb(from, to);
        va.setDuration(250);
        va.addUpdateListener(a -> {
            Icons.setTint(d, (int) a.getAnimatedValue());
            iv.invalidate();
        });
        tabIconAnims[idx] = va;
        va.start();
    }

    private void cancelTabAnim(ValueAnimator[] anims, int idx) {
        if (anims[idx] != null) {
            anims[idx].cancel();
            anims[idx] = null;
        }
    }

    // ---------- home pane ----------

    private LinearLayout buildHomePane() {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setPadding(dp(16), dp(8), dp(16), paneBottomPad());

        pane.addView(sectionLabel("Файли", dp(4)));

        filesHost = new LinearLayout(this);
        filesHost.setOrientation(LinearLayout.VERTICAL);
        filesHost.setClipChildren(false);
        pane.addView(filesHost, new LinearLayout.LayoutParams(-1, -2));

        filesGrid = new FileGrid(this);
        filesScroll = new FileScroller(this);
        filesScroll.addView(filesGrid,
                new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        filesScroll.setVisibility(View.GONE);
        filesHost.addView(filesScroll, new LinearLayout.LayoutParams(-1, -2));

        pane.addView(sectionLabel("Як передати", dp(16)));

        modesList = new LinearLayout(this);
        modesList.setOrientation(LinearLayout.VERTICAL);
        modesList.addView(buildModeCard(Icons.LOCAL, "Локальна мережа", "NFC-дотик + Wi-Fi, без налаштувань", 0, "local"));
        modesList.addView(buildModeCard(Icons.DIRECT, "Wi-Fi Direct", "Найшвидше, 10–30 МБ/с, без роутера", 1, "direct"));
        modesList.addView(buildModeCard(Icons.BT, "Bluetooth", "Без Wi-Fi, повільніше (~0.2 МБ/с)", 2, "bt"));
        pane.addView(modesList);
        return pane;
    }

    private TextView sectionLabel(String text, int topMargin) {
        TextView t = new ThemedTextView(this, ThemedTextView.MUTE);
        t.setText(text.toUpperCase());
        t.setTextSize(13f);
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
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setMinimumHeight(dp(88));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = idx == 0 ? 0 : dp(12);
        card.setLayoutParams(lp);
        card.setTag("modecard");
        card.setBackground(Gfx.glass(this, palette, 22, false));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View ic = new GlassIconView(this, icon, 10, GlassIconView.CHIP, GlassIconView.ACCENT);
        row.addView(ic, dp(44), dp(44));
        TextView t = new ThemedTextView(this, ThemedTextView.FG);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(18f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = dp(12);
        row.addView(t, tlp);

        View dot = new View(this);
        row.addView(dot, dp(9), dp(9));
        if (idx == 0) dotLocal = dot; else if (idx == 1) dotDirect = dot; else dotBt = dot;

        card.addView(row);
        TextView d = new ThemedTextView(this, ThemedTextView.MUTE);
        d.setText(desc);
        d.setTextSize(14f);
        d.setMaxLines(2);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(6);
        d.setLayoutParams(dlp);
        card.addView(d);
        modeDesc[idx] = d;

        card.setOnClickListener(v -> onModeTap(key));
        Gfx.pressScale(card, 0.97f);
        return card;
    }

    // ---------- receive pane ----------

    private LinearLayout buildReceivePane() {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setPadding(dp(16), dp(8), dp(16), paneBottomPad());
        pane.addView(sectionLabel("Отримати файл", dp(4)));
        pane.addView(recvHint("Роздача вимикається автоматично. Обери, як приймаєш.", dp(0), dp(12)));
        pane.addView(recvItem(Icons.DIRECT, "По Wi-Fi Direct", "Прикладіть пристрої — підключення саме", () -> activate("direct")));
        pane.addView(recvItem(Icons.BT, "По Bluetooth", "Телефон видимий 5 хв для парного", this::startBtReceive));
        pane.addView(recvHint("Передача по NFC/локальній мережі — приймати окремо не треба, просто розблокуй і піднеси телефон.", dp(4), 0));
        return pane;
    }

    private TextView recvHint(String text, int topMargin, int bottomMargin) {
        TextView t = new ThemedTextView(this, ThemedTextView.MUTE);
        t.setText(text);
        t.setTextSize(14f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = topMargin; lp.bottomMargin = bottomMargin;
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout recvItem(String icon, String title, String desc, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(18), dp(18), dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        row.setLayoutParams(lp);
        row.setTag("recvitem");
        row.setBackground(Gfx.glass(this, palette, 22, false));

        View ic = new GlassIconView(this, icon, 11, GlassIconView.CHIP, GlassIconView.ACCENT);
        row.addView(ic, dp(46), dp(46));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(-2, -2);
        txtLp.leftMargin = dp(12);
        TextView t = new ThemedTextView(this, ThemedTextView.FG);
        t.setText(title); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(17f);
        TextView d = new ThemedTextView(this, ThemedTextView.MUTE);
        d.setText(desc); d.setTextSize(14f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.topMargin = dp(2);
        d.setLayoutParams(dlp);
        txt.addView(t); txt.addView(d);
        row.addView(txt, txtLp);

        row.setOnClickListener(v -> onClick.run());
        Gfx.pressScale(row, 0.97f);
        return row;
    }

    // ---------- tab bar ----------

    private LinearLayout buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), 0, dp(18), 0);
        bar.setBackground(Gfx.glass(this, palette, 26, false));

        tabHome = tab(Icons.HOME, "Головна");
        tabHome.setOnClickListener(v -> setPane(0));
        bar.addView(tabHome, new LinearLayout.LayoutParams(-2, -1));
        tabIcons[0] = (ImageView) ((LinearLayout) tabHome).getChildAt(0);
        tabLabels[0] = (TextView) ((LinearLayout) tabHome).getChildAt(1);

        View space1 = new View(this);
        bar.addView(space1, new LinearLayout.LayoutParams(0, -1, 1f));

        View space2 = new View(this);
        bar.addView(space2, new LinearLayout.LayoutParams(0, -1, 2f));

        tabReceive = tab(Icons.RECEIVE, "Отримати");
        tabReceive.setOnClickListener(v -> setPane(1));
        bar.addView(tabReceive, new LinearLayout.LayoutParams(-2, -1));
        tabIcons[1] = (ImageView) ((LinearLayout) tabReceive).getChildAt(0);
        tabLabels[1] = (TextView) ((LinearLayout) tabReceive).getChildAt(1);
        return bar;
    }

    private LinearLayout tab(String icon, String label) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        // CENTER (not CENTER_HORIZONTAL): the icon+label group must sit in the middle of the bar.
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), 0, dp(6), 0);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.drawable(icon, palette.fgMute));
        t.addView(iv, dp(27), dp(27));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setSingleLine(true);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(palette.fgMute);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(2);
        tv.setLayoutParams(lp);
        t.addView(tv);
        return t;
    }

    // ---------- active mode (fullscreen pulse) ----------

    private final class ActiveMode {
        FrameLayout root;
        LinearLayout col;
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
        a.root.setBackgroundColor(palette.bg);
        a.root.setClickable(true);
        a.root.setFocusable(true);

        LinearLayout col = new LinearLayout(this);
        a.col = col;
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(32), dp(26), dp(32), dp(26));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        a.root.setClipChildren(false);
        activeOverlayHost.setClipChildren(false);

        a.pulse = new PulseIconView(this);
        a.pulse.setPalette(palette);
        a.pulse.setIcon(icon);
        FrameLayout pulseWrap = new FrameLayout(this);
        pulseWrap.setClipChildren(false);
        pulseWrap.setClipToPadding(false);
        pulseWrap.addView(a.pulse, new FrameLayout.LayoutParams(dp(180), dp(180), Gravity.CENTER));
        col.addView(pulseWrap, dp(92), dp(92));

        a.title = new ThemedTextView(this, ThemedTextView.FG);
        a.title.setText(title);
        a.title.setTypeface(Typeface.DEFAULT_BOLD);
        a.title.setTextSize(15.5f);
        a.title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = dp(20); tlp.bottomMargin = dp(6);
        col.addView(a.title, tlp);

        a.desc = new ThemedTextView(this, ThemedTextView.MUTE);
        a.desc.setText(desc);
        a.desc.setTextSize(11.3f);
        a.desc.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(230), -2);
        col.addView(a.desc, dlp);

        a.meta = new ThemedTextView(this, ThemedTextView.DIM);
        a.meta.setTextSize(10.3f);
        a.meta.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.topMargin = dp(14);
        col.addView(a.meta, mlp);

        TextView stop = new ThemedTextView(this, ThemedTextView.FG, 15f);
        stop.setText("Зупинити");
        stop.setTypeface(Typeface.DEFAULT_BOLD);
        stop.setTextSize(12.3f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, dp(42));
        slp.topMargin = dp(22);
        stop.setPadding(dp(24), 0, dp(24), 0);
        stop.setOnClickListener(v -> stopTransfer());
        col.addView(stop, slp);
        a.stop = stop;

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
        setActiveMeta(null);
        fab.setVisibility(View.INVISIBLE);
        activeOverlayHost.setElevation(dp(12));
        a.root.setVisibility(View.VISIBLE);
        a.root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
                .setInterpolator(new OvershootInterpolator(1.1f)).start();
        a.pulse.startPulsing();
        if ("direct".equals(key)) startFast();
        else if ("bt".equals(key)) { if (Share.active()) startBtSend(); }
        refresh();
    }

    private void deactivate() {
        if (activeMode == null) return;
        ActiveMode a = activeModeFor(activeMode);
        a.root.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(220)
                .withEndAction(() -> {
                    a.root.setVisibility(View.GONE);
                    activeOverlayHost.setElevation(0f);
                    if (!settingsOpen) fab.setVisibility(View.VISIBLE);
                }).start();
        a.pulse.stopPulsing();
        activeMode = null;
    }

    private void stopTransfer() {
        Direct.stop(); Share.stop(); Bt.stopListen();
        deactivate();
        refresh();
    }

    /**
     * Active-transfer caption: always leads with the selection summary (file count + total size),
     * followed by the live status line when there is one.
     */
    private void setActiveMeta(String text) {
        if (activeMode == null) return;
        String summary = selectionSummary();
        TextView meta = activeModeFor(activeMode).meta;
        if (summary == null) meta.setText(text == null ? "" : text);
        else if (text == null || text.isEmpty()) meta.setText(summary);
        else meta.setText(summary + "\n" + text);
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

        if (filesHost != null) syncFiles(Share.items());
    }

    private static String itemKey(Share.Item it) {
        String base = it.uri != null ? it.uri.toString()
                : (it.file != null ? it.file.getAbsolutePath() : "");
        return base + '|' + it.name + '|' + it.size;
    }

    private static final class TileEntry {
        final String key;
        final View view;
        TileEntry(String key, View view) { this.key = key; this.view = view; }
    }

    /**
     * Diffs the selection against the tiles already on screen: unchanged tiles are reused (and
     * never replay the entrance animation), new ones pop in, removed ones shrink and fade out.
     * The scroller itself is never recreated, so its scroll position survives removals.
     */
    private void syncFiles(List<Share.Item> items) {
        if (filesGrid == null || filesScroll == null) return;
        if (items.isEmpty()) {
            for (TileEntry e : tileEntries) animateTileOut(e.view);
            tileEntries.clear();
            if (detachTile != null) {
                filesGrid.removeView(detachTile);
                detachTile = null;
            }
            if (filesScroll.getVisibility() == View.VISIBLE) {
                // Hide only once the last exit animation is done and nothing was re-added.
                filesScroll.postDelayed(() -> {
                    if (Share.items().isEmpty() && tileEntries.isEmpty()
                            && filesGrid.getChildCount() == 0) filesScroll.setVisibility(View.GONE);
                }, 200);
            }
            return;
        }
        if (filesScroll.getVisibility() != View.VISIBLE) filesScroll.setVisibility(View.VISIBLE);
        if (detachTile == null) detachTile = buildDetachTile();

        boolean[] used = new boolean[tileEntries.size()];
        List<TileEntry> ordered = new ArrayList<>();
        List<View> fresh = new ArrayList<>();
        for (Share.Item it : items) {
            String k = itemKey(it);
            int found = -1;
            for (int j = 0; j < tileEntries.size(); j++) {
                if (!used[j] && tileEntries.get(j).key.equals(k)) { found = j; break; }
            }
            if (found >= 0) {
                used[found] = true;
                ordered.add(tileEntries.get(found));
            } else {
                View v = buildThumb(it, k);
                ordered.add(new TileEntry(k, v));
                fresh.add(v);
            }
        }
        for (int j = 0; j < tileEntries.size(); j++) {
            if (!used[j]) animateTileOut(tileEntries.get(j).view);
        }
        tileEntries.clear();
        tileEntries.addAll(ordered);

        if (detachTile.getParent() == filesGrid) filesGrid.removeView(detachTile);
        for (View v : fresh) filesGrid.addView(v);
        filesGrid.addView(detachTile);

        for (View v : fresh) popIn(v);
        Themed.applyTree(filesGrid, palette);
    }

    private void popIn(View v) {
        v.setAlpha(0f);
        v.setScaleX(0.5f);
        v.setScaleY(0.5f);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(250)
                .setInterpolator(new OvershootInterpolator(1.5f)).start();
    }

    private void animateTileOut(View v) {
        v.animate().cancel();
        v.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(180)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                .withEndAction(() -> {
                    if (v.getParent() == filesGrid) filesGrid.removeView(v);
                    if (tileEntries.isEmpty() && filesGrid.getChildCount() == 0)
                        filesScroll.setVisibility(View.GONE);
                }).start();
    }

    private void setDot(View dot, boolean ok) {
        if (dot == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(ok ? palette.ok : palette.warn);
        dot.setBackground(d);
    }

    private View buildThumb(final Share.Item item, final String key) {
        FrameLayout t = new FrameLayout(this);
        t.setClipChildren(false);
        t.setClipToPadding(false);
        t.setBackground(Gfx.glass(this, palette, TILE_RADIUS_DP, true));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView extTv = new ThemedTextView(this, ThemedTextView.FG);
        extTv.setText(extOf(item.name));
        extTv.setTypeface(Typeface.DEFAULT_BOLD);
        extTv.setTextSize(14f);
        extTv.setGravity(Gravity.CENTER);
        extTv.setSingleLine(true);
        extTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(extTv);
        TextView szTv = new ThemedTextView(this, ThemedTextView.MUTE);
        szTv.setText(item.size >= 0 ? human(item.size) : "");
        szTv.setTextSize(11f);
        szTv.setGravity(Gravity.CENTER);
        szTv.setSingleLine(true);
        col.addView(szTv);
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        colLp.leftMargin = dp(12);
        colLp.rightMargin = dp(12);
        t.addView(col, colLp);

        // 24dp remove button in a 32dp touch target. Removal is by key, not index, because
        // unchanged tile views are reused across refreshes.
        FrameLayout rmHit = new FrameLayout(this);
        GlassIconView rm = new GlassIconView(this, Icons.CLOSE, 5, GlassIconView.CIRCLE, GlassIconView.FG_DIM);
        rmHit.addView(rm, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        rmHit.setOnClickListener(v -> removeItemByKey(key));
        FrameLayout.LayoutParams rmLp = new FrameLayout.LayoutParams(dp(32), dp(32));
        rmLp.gravity = Gravity.TOP | Gravity.END;
        t.addView(rmHit, rmLp);

        t.setClickable(true); // consume taps so press-scale always gets its ACTION_UP
        t.setLayoutParams(filesGrid.defaultTileParams());
        Gfx.pressScale(t, 0.95f);
        return t;
    }

    private void removeItemByKey(String key) {
        List<Share.Item> current = Share.items();
        for (int i = 0; i < current.size(); i++) {
            if (itemKey(current.get(i)).equals(key)) { removeItem(i); return; }
        }
    }

    /** Last grid tile: same glass tile with a cross, detaches the whole selection. */
    private View buildDetachTile() {
        FrameLayout t = new FrameLayout(this);
        t.setClipChildren(false);
        t.setClipToPadding(false);
        t.setBackground(Gfx.glass(this, palette, TILE_RADIUS_DP, true));
        GlassIconView cross = new GlassIconView(this, Icons.CLOSE, 0, GlassIconView.NONE, GlassIconView.FG_DIM);
        t.addView(cross, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
        t.setOnClickListener(v -> confirmDetachAll());
        Gfx.pressScale(t, 0.95f);
        t.setLayoutParams(filesGrid.defaultTileParams());
        return t;
    }

    /** 4 equal columns that fill the available width; gap only between tiles. */
    private final class FileGrid extends GridLayout {
        private int tilePx, gapPx;

        FileGrid(Context c) {
            super(c);
            setColumnCount(FILES_GRID_COLUMNS);
            setClipChildren(false);
            setClipToPadding(false);
            // Reserve a gutter on the right for the 4dp scrollbar so it never covers a tile.
            setPadding(0, 0, dp(8), 0);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
            if (w > 0) {
                gapPx = dp(8);
                tilePx = Math.max(dp(40), (w - (FILES_GRID_COLUMNS - 1) * gapPx) / FILES_GRID_COLUMNS);
                for (int i = 0; i < getChildCount(); i++) {
                    ViewGroup.LayoutParams lp = getChildAt(i).getLayoutParams();
                    if (lp instanceof GridLayout.LayoutParams) {
                        GridLayout.LayoutParams g = (GridLayout.LayoutParams) lp;
                        g.width = tilePx;
                        g.height = tilePx;
                        g.leftMargin = (i % FILES_GRID_COLUMNS == 0) ? 0 : gapPx;
                        g.rightMargin = 0;
                        g.topMargin = i >= FILES_GRID_COLUMNS ? gapPx : 0;
                        g.bottomMargin = 0;
                    }
                }
            }
            super.onMeasure(ws, hs);
        }

        GridLayout.LayoutParams defaultTileParams() {
            return (GridLayout.LayoutParams) generateDefaultLayoutParams();
        }

        int rowPitch() { return tilePx + gapPx; }
    }

    /**
     * The file grid's own vertical scroller: height capped at ~2.4 rows, a permanent 4dp accent
     * scrollbar and soft fading edges on the sides that still have content.
     */
    private final class FileScroller extends ScrollView {
        private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();
        private final PorterDuffXfermode dstOut = new PorterDuffXfermode(PorterDuff.Mode.DST_OUT);
        private final int fadePx = dp(18), barW = dp(4), barInset = dp(2), barMin = dp(24);
        private LinearGradient topShader, bottomShader;

        FileScroller(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
            setVerticalFadingEdgeEnabled(false);
            setFillViewport(false);
            setClipToPadding(false);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            topShader = new LinearGradient(0, 0, 0, fadePx,
                    new int[]{0xFFFFFFFF, 0}, null, Shader.TileMode.CLAMP);
            bottomShader = new LinearGradient(0, h - fadePx, 0, h,
                    new int[]{0, 0xFFFFFFFF}, null, Shader.TileMode.CLAMP);
        }

        @Override protected void onMeasure(int ws, int hs) {
            super.onMeasure(ws, hs);
            int pitch = filesGrid != null ? filesGrid.rowPitch() : 0;
            if (pitch > 0) {
                int cap = Math.round(pitch * FILE_GRID_MAX_ROWS);
                if (getMeasuredHeight() > cap) setMeasuredDimension(getMeasuredWidth(), cap);
            }
        }

        @Override protected void dispatchDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            int range = computeVerticalScrollRange();
            int extent = computeVerticalScrollExtent();
            // The canvas already carries this view's scroll translation, so the viewport occupies
            // [scrollY, scrollY + height] in canvas space. Clip and mask exactly that rect.
            int sy = getScrollY();
            if (w <= 0 || h <= 0 || range <= extent + 1 || topShader == null) {
                super.dispatchDraw(c);
                return;
            }
            int layer = c.saveLayer(0, sy, w, sy + h, null);
            super.dispatchDraw(c);
            int fadeSave = c.save();
            c.translate(0, sy);
            fadePaint.setXfermode(dstOut); // erase to transparent so the background shows through
            if (sy > 0) {
                fadePaint.setShader(topShader);
                c.drawRect(0, 0, w, fadePx, fadePaint);
            }
            if (sy + extent < range) {
                fadePaint.setShader(bottomShader);
                c.drawRect(0, h - fadePx, w, h, fadePaint);
            }
            fadePaint.setShader(null);
            c.restoreToCount(fadeSave);
            c.restoreToCount(layer);

            float thumb = Math.max(barMin, extent * (float) extent / range);
            int max = range - extent;
            float frac = max > 0 ? sy / (float) max : 0f;
            float topY = sy + frac * (extent - thumb);
            float left = w - barInset - barW;
            barRect.set(left, topY, left + barW, topY + thumb);
            barPaint.setColor(palette != null ? palette.accAlpha(30) : 0x4D888888);
            c.drawRoundRect(barRect, barW / 2f, barW / 2f, barPaint);
        }

        @Override protected void onScrollChanged(int l, int t, int ol, int ot) {
            super.onScrollChanged(l, t, ol, ot);
            invalidate(); // keep the viewport clip, fades and scrollbar in sync while scrolling
        }
    }

    private void removeItem(int index) {
        List<Share.Item> current = Share.items();
        if (index < 0 || index >= current.size()) return;
        List<Share.Item> next = new ArrayList<>(current);
        next.remove(index);
        Share.setAll(this, next);
        if (next.isEmpty() && activeMode != null) stopTransfer();
        else refresh();
    }

    private void confirmDetachAll() {
        if (Share.items().isEmpty()) return;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Відкріпити всі файли?")
                .setNegativeButton("Скасувати", null)
                .setPositiveButton("Відкріпити", (d, w) -> detachAll())
                .show();
    }

    private void detachAll() {
        Share.setAll(this, new ArrayList<>());
        if (activeMode != null) stopTransfer();
        else refresh();
    }

    /** "3 файли · 12,4 МБ" for the active-transfer caption. Null when nothing is selected. */
    private String selectionSummary() {
        List<Share.Item> items = Share.items();
        if (items.isEmpty()) return null;
        long total = 0;
        boolean anySize = false;
        for (Share.Item it : items) {
            if (it.size >= 0) {
                total += it.size;
                anySize = true;
            }
        }
        String word;
        int n = items.size(), m10 = n % 10, m100 = n % 100;
        if (m10 == 1 && m100 != 11) word = "файл";
        else if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) word = "файли";
        else word = "файлів";
        return anySize ? n + " " + word + " · " + human(total) : n + " " + word;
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
        // Never leave a half-finished press-scale behind when the picker takes focus.
        if (fab != null) {
            fab.animate().cancel();
            fab.setScaleX(1f);
            fab.setScaleY(1f);
        }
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
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, PICK_FILE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DISC) { beginListen(); return; }
        if (req == PICK_FILE && res == RESULT_OK && data != null) {
            List<Uri> uris = new ArrayList<>();
            ClipData cd = data.getClipData();
            if (cd != null) {
                for (int k = 0; k < cd.getItemCount(); k++) {
                    Uri u = cd.getItemAt(k).getUri();
                    if (u != null) uris.add(u);
                }
            }
            if (uris.isEmpty()) {
                Uri u = data.getData();
                if (u != null) uris.add(u);
            }
            if (!uris.isEmpty()) addUris(uris, true);
        }
    }

    private void handleIntent(Intent i) {
        if (Receiver.isP2p(i)) { Receiver.receive(this, i); return; }
        if (i == null) return;
        String action = i.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            List<Uri> uris = new ArrayList<>();
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
            if (uris.isEmpty()) collectClipUris(i, uris);
            if (!uris.isEmpty()) addUris(uris, false);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            List<Uri> uris = new ArrayList<>();
            ArrayList<Uri> extra = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (extra != null) {
                for (Uri u : extra) if (u != null) uris.add(u);
            }
            if (uris.isEmpty()) collectClipUris(i, uris);
            if (!uris.isEmpty()) addUris(uris, false);
        }
    }

    private static void collectClipUris(Intent i, List<Uri> out) {
        ClipData cd = i.getClipData();
        if (cd == null) return;
        for (int k = 0; k < cd.getItemCount(); k++) {
            Uri u = cd.getItemAt(k).getUri();
            if (u != null) out.add(u);
        }
    }

    /** Resolves names/sizes/types off the UI thread; the selection itself is applied on the UI thread. */
    private void addUris(List<Uri> uris, final boolean add) {
        final List<Uri> src = new ArrayList<>(uris);
        new Thread(() -> {
            List<Share.Item> resolved = new ArrayList<>();
            for (Uri u : src) {
                if (u == null) continue;
                try {
                    getContentResolver().takePersistableUriPermission(
                            u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {}
                resolved.add(resolveItem(u));
            }
            ui.post(() -> commitItems(resolved, add));
        }, "sm-share-pick").start();
    }

    private Share.Item resolveItem(Uri u) {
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
        String m = null;
        try { m = getContentResolver().getType(u); } catch (Exception ignored) {}
        if (n.toLowerCase().endsWith(".apk")) m = APK_MIME;
        if (m == null) m = "application/octet-stream";
        return new Share.Item(u, null, n, m, sz);
    }

    private void commitItems(List<Share.Item> resolved, boolean add) {
        if (resolved.isEmpty()) return;
        List<Share.Item> all = new ArrayList<>();
        if (add) all.addAll(Share.items());
        all.addAll(resolved);
        boolean truncated = all.size() > Share.MAX_FILES;
        if (truncated) all = new ArrayList<>(all.subList(0, Share.MAX_FILES));
        Share.setAll(this, all);
        if (truncated) {
            Toast.makeText(this, "Можна вибрати до " + Share.MAX_FILES + " файлів. Залишено перші "
                    + Share.MAX_FILES + ".", Toast.LENGTH_SHORT).show();
        }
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
                    List<Share.Item> one = new ArrayList<>();
                    one.add(new Share.Item(null, f, n, APK_MIME, f.length()));
                    Share.setAll(this, one);
                    refresh();
                    setPane(0);
                })
                .show();
    }

    // ---------- settings overlay ----------

    private void openSettings() {
        settings.setThemeMode(Prefs.themeMode(this));
        settings.setAccent(Prefs.accent(this));
        settings.setEffect(Prefs.effect(this));
        refreshPermissionRows();
        settingsOpen = true;
        settings.open(palette, screenW > 0 ? screenW : root.getWidth());
    }

    /** The main screen stays put under the settings layer, drifting a little and dimming. */
    @Override public void onSlide(float progress) {
        boolean covered = progress >= 1f;
        if (covered != (mainLayer.getVisibility() != View.VISIBLE)) {
            mainLayer.setVisibility(covered ? View.INVISIBLE : View.VISIBLE);
            if (covered) bg.stop(); else bg.start();
        }
        mainLayer.setTranslationX(-mainLayer.getWidth() * 0.25f * progress);
        scrim.setAlpha(0.35f * progress);
        scrim.setVisibility(progress > 0f && !covered ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onBackPressed() {
        if (settingsOpen) { onClose(); return; }
        if (activeMode != null) { stopTransfer(); return; }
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
        if (!settingsOpen) return;
        settingsOpen = false;
        settings.animateClose(screenW > 0 ? screenW : root.getWidth());
    }

    @Override public void onThemeMode(int mode) {
        Prefs.setThemeMode(this, mode);
        animatePaletteTo(Palette.of(Prefs.accent(this), resolveLight()));
    }

    @Override public void onAccent(int color) {
        Prefs.setAccent(this, color);
        animatePaletteTo(Palette.of(color, resolveLight()));
    }

    @Override public void onEffect(int effect) {
        Prefs.setEffect(this, effect);
        bg.setEffect(effect);
    }

    @Override public void onShape() {
        applyPaletteToAll();
        bg.refreshShapes();
        settings.refreshShapes();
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

    // ---------- palette ----------

    private void animatePaletteTo(Palette target) {
        if (paletteAnim != null) {
            paletteAnim.removeAllListeners();
            paletteAnim.cancel();
            paletteAnim = null;
        }
        final Palette from = palette;
        if (from.rawAcc == target.rawAcc && from.light == target.light) {
            palette = target;
            applyPaletteToAll();
            return;
        }
        paletteAnim = ValueAnimator.ofFloat(0f, 1f);
        paletteAnim.setDuration(450);
        paletteAnim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        paletteAnim.addUpdateListener(a -> {
            palette = Palette.lerp(from, target, (float) a.getAnimatedValue());
            applyPaletteToAll();
        });
        paletteAnim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                palette = target;
                applyPaletteToAll();
            }
        });
        paletteAnim.start();
    }

    private void applyPaletteToAll() {
        if (bg != null) bg.setPalette(palette);
        if (fade != null) fade.setPalette(palette);
        if (tabBar != null) tabBar.setBackground(Gfx.glass(this, palette, 26, false));
        if (modesList != null) {
            for (int i = 0; i < modesList.getChildCount(); i++) {
                modesList.getChildAt(i).setBackground(Gfx.glass(this, palette, 22, false));
            }
        }
        if (recvPane != null) {
            for (int i = 0; i < recvPane.getChildCount(); i++) {
                View v = recvPane.getChildAt(i);
                if ("recvitem".equals(v.getTag())) v.setBackground(Gfx.glass(this, palette, 22, false));
            }
        }
        if (filesGrid != null) {
            for (int i = 0; i < filesGrid.getChildCount(); i++) {
                filesGrid.getChildAt(i).setBackground(Gfx.glass(this, palette, TILE_RADIUS_DP, true));
            }
        }
        if (filesScroll != null) filesScroll.invalidate();
        ActiveMode[] modes = {activeLocal, activeDirect, activeBt};
        for (ActiveMode a : modes) {
            if (a == null) continue;
            a.root.setBackgroundColor(palette.bg);
            a.pulse.setPalette(palette);
        }
        if (root != null) Themed.applyTree(root, palette);
        setDot(dotLocal, nfc == null || nfc.isEnabled());
        setDot(dotDirect, true);
        setDot(dotBt, true);
        if (tabLabels[0] != null) setTabActive(tabHome, paneIdx == 0, false);
        if (tabLabels[1] != null) setTabActive(tabReceive, paneIdx == 1, false);
        if (fab != null) fab.applyPalette(palette);
        if (settings != null) settings.applyPalette(palette);
        applySystemBars();
        if (root != null) root.invalidate();
    }

    private void applySystemBars() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        View dec = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(palette.light ? mask : 0, mask);
            }
        } else {
            int flags = dec.getSystemUiVisibility();
            flags |= View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (palette.light) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
            dec.setSystemUiVisibility(flags);
        }
    }
}
