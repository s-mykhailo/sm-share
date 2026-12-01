# TODO — sm-share

## 2.0.1 patch released (2026-11-29)

Owner tested 2.0 on a real device and found the settings overlay rendering
on top of the home screen (both screens superimposed) and flat mode/receive
cards with no glass background. Root causes: `openSettings()`/`onClose()`
never hid `paneStack`/`topBar`/`tabBar` behind the overlay (and `SettingsView`
had no opaque background of its own), and `buildModeCard()`/`recvItem()`
never called `Gfx.glass(...)` on the card itself. Fixed, plus picked up
3 earlier uncommitted-at-release-time fixes (signing key, edge-to-edge,
tab bar background) that had been committed after the v2.0 tag but weren't
in the published release. Released as `v2.0.1` / `SM-Share-2.0.1.apk`.
Still needs a real-device/emulator click-through beyond this round of fixes.

## Pulse / Glass Drift UI rework (2026-11-29)

Status: **first full pass done, builds and installs.** Source of truth for exact values:
concept artifact https://claude.ai/code/artifact/b3f40541-8252-432c-8bce-e5fdbe2e6806 + ~/Projects/UI-STYLE.md.

### Done
- All-programmatic Java UI (no XML layouts, no AndroidX), matches the concept's structure:
  - `BgView` — tinted screen bg + 4 independently-animated blobs + matrix rain (toggleable).
  - `Icons` — filled vector icons drawn via `Path`/`Canvas`, no resources.
  - `Palette` / `Prefs` — theme (auto/light/dark), accent color, matrix toggle persistence.
  - `HsvPickerView` — inline SV square + hue strip, drag-to-pick, no system color dialog.
  - `PulseIconView` — active-mode ping-ring animation.
  - `SettingsView` — full overlay: theme segmented control, accent palette + HSV picker,
    matrix toggle, live permission rows (NFC/BT/Nearby-Wi-Fi/install-unknown-apps), about card
    with social placeholders (`href="#"`, owner to fill real links) + update check stub.
  - `MainActivity` rewritten: top bar, swipeable Home/Receive panes (drag + parallax bg),
    file thumb (single, see below), 3 mode cards with status dot, bottom tabbar + floating
    glass "+" FAB, 3 fullscreen active-transfer pulse states, settings overlay wiring.
  - Verified: `javac` + `d8` + full `build.sh` (aapt2 → javac → d8 → apksigner) all succeed;
    produced an installable signed APK with the real key (`keys/sm-share.jks`).

### Known simplifications (flag to owner, didn't silently decide these away)
- **Single file, not a queue.** `Share.java`'s model holds exactly one file; the concept's
  thumbs *grid* is UI-only — in practice it shows 0 or 1 thumb. "+" replaces the current pick.
  Multi-file queueing would need changes to `Share.java` (explicitly out of scope this round).
- **No real backdrop blur**, any API level. True `backdrop-filter`-style blur (blurring what's
  *behind* a view) isn't natively supported outside Compose/RenderNode snapshotting; doing it
  properly would mean re-rendering `BgView` into a bitmap and re-blurring it per glass panel
  every frame — expensive given the background is already continuously animating (blobs +
  matrix). Glass panels are translucent-only on all API levels (26–35), which is what the
  task explicitly allowed as the 26-30 fallback — I just used it everywhere for consistency
  and to keep the matrix rain smooth. Worth reconsidering later if the owner wants real blur
  specifically on 31+, but it's a real engineering lift, not a toggle.
- **No inset highlight line** on glass panels (CSS `box-shadow: inset 0 1px 0 ...`). Skipped —
  minor polish, would need either a second hairline View per panel or a custom Drawable.
- **Fonts**: no Inter/Manrope `.ttf` bundled (no network fetch in this session, and the project
  has no existing font-asset convention). Using system `sans-serif`/`sans-serif-medium`/
  `sans-serif-black` as the nearest available weights. Drop real `.ttf` files into a `res/font/`
  dir later if pixel-perfect typography matters — `res/font` + an XML font-family resource works
  fine with plain aapt2, no AndroidX needed.
- **Pixel mapping**: the concept's phone mockup is a scaled-down preview (~268×578dp inner
  screen); blob positions are stored as *fractions* of that mock canvas and rescaled to the
  real screen in `BgView`. All other sizes (radii, paddings, font sizes, component heights)
  are used as literal dp, matching how UI-STYLE.md documents them elsewhere.
- Icons for `tg`/`gh`/`globe` (About screen social buttons) are simplified approximations,
  not literal path-for-path SVG ports — fine since those links are placeholders (`href="#"`)
  anyway.
- `Receiver.java`'s passive NFC/local-network receive flow has no dedicated active-mode overlay
  of its own; it's silent/automatic as before (status text goes through `Share.listener`).
  The "По Wi-Fi Direct" row on the Receive tab just shows the `direct` pulse overlay for visual
  feedback — no new backend hook was added (would require touching `Direct.java`/`Receiver.java`,
  out of scope).

### Not done yet / next session
- Visual QA pass on an actual device/emulator (only compiled + packaged so far, not run/clicked
  through — "test the golden path in a browser" instruction doesn't apply to a native app build
  without Gradle; there's no `preview_start`-style harness for this project, so this needs the
  owner's device or an AVD).
- Swap the About screen's `href="#"` social links for the owner's real Telegram/GitHub/site URLs.
- Consider the inset-highlight glass detail and real backdrop blur (see above) if the owner
  cares enough to justify the engineering cost.
- `UI-STYLE.md` Android addendum: done this session (see "Android (native) notes" section).

### If resuming this later
Read `MainActivity.java`, `SettingsView.java`, `BgView.java` first — that's the whole UI.
Business logic files (`Share/Direct/Bt/Receiver/NdefHceService/ShareProvider`) were not touched.

## UI fix (2026-11-30), merged, released as pre-release 2.0.2-beta
- Done by DeepSeek worker: light-theme text, panes/swipe/scroll, FAB, active-transfer overlay, settings header, theme switch without recreate, BgView perf, animations. New file Ui.java.
- Checked on emulator pixel8test (debug key): builds, no crashes, main screens OK.
- Not checked: animations by eye, file pick/thumbnails, real transfer, scroll on a short screen, smoothness on a real phone. Code not reviewed line by line.
- Next: owner tests 2.0.2-beta on a real phone, then final 2.0.2.

## 2.1.0-beta (2026-11-30), pre-release
- DeepSeek branches bugs-glass, bugs-multi, bugs-ui: up to 30 files, detach-all tile, glass look, lower bottom bar, "+" and settings-exit fixes.
- Diff reviewed by Claude; builds and signs. Not run on emulator or device.
- To check: settings exit speed, "+" shape, multi-file transfer in all three modes, old version <-> new version, light theme badges and switch.
- Known: with many files the grid has no height limit, the whole pane scrolls; old versions cannot receive several files; no real backdrop blur.
- Next: owner tests on a real phone.

## 2.1.1-beta (2026-11-30), pre-release
- DeepSeek branches scale-layout, scale-glass: rescaled UI (concept was 268px wide), file grid, glass, blobs, matrix.
- Checked on emulator pixel8test (dark theme): main screen, 9 files, grid scroll, settings.
- Not checked: smoothness on a real phone (priority, background is heavier), animations, light theme, Receive pane, 30 files, real transfer.
- Next: owner tests on the phone.

## 2.2.0-beta (2026-12-01), pre-release, branch pulse-2.2
- Done: background effects (Effects.java), corner style/radius (Shapes.java, SliderView.java), settings as a separate layer with swipe back, accent contrast, light-theme corner fix (outer shadow removed), color picker keeps scroll.
- Checked on emulator pixel8test: settings, swipe back, picker drag, white accent, effects, round/cut/sharp corners, light and dark.
- Not checked: smoothness on a real phone (two animated backgrounds during the settings slide), file tiles and active-transfer screens with the new corners, real transfer.
- Next: owner tests on the phone, then merge pulse-2.2 into main.


## 2.2.1-beta (2026-12-01)
- White text/knobs on accent in dark theme, black rings removed. Sent to owner via smtg; dark settings checked on emulator.
- Owner tested and approved; merged into main.

## 2.2.1 released (2026-12-01)
- Stable GitHub release v2.2.1 (versionCode 10), same code as the tested 2.2.1-beta.
