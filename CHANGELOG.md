# Changelog

## 2.2.1 — 2026-12-01

Changes since 2.0.1.

- Send up to 30 files at once (Wi-Fi Direct, local network, Bluetooth, Share
  menu). Receiving several files needs 2.1 or newer on both phones.
- File grid with its own scrolling; the last tile detaches all files.
- New background effects: matrix, bubbles, snow, leaves, rain, fireflies or off.
- Corner settings: rounded or cut, from sharp to very round.
- Settings slide over the main screen; swipe right to go back.
- Larger interface and a stronger glass look.
- Better contrast for custom accent colors, in both light and dark themes.
- Fixes: light theme text and corners, the "+" button, slow return from
  settings, page scrolling while picking a color.

## 2.2.1-beta — 2026-12-01

Test build.

- Dark theme: white text and knobs on accent colors; dark only on an almost
  white accent.
- Removed the black rings from color circles, picker thumbs and the slider knob.

## 2.2.0-beta — 2026-12-01

Test build.

- Background effects: matrix, bubbles, snow, leaves, rain, fireflies or off.
- Corner settings: rounded or cut, radius from sharp to very round.
- Settings slide over the main screen; swipe right to go back.
- Accent colors are adjusted for contrast, so white or black stay visible on
  switches, buttons and text.
- Fix: dark corners on panels in the light theme.
- Fix: dragging in the color picker no longer scrolls the page.

## 2.1.1-beta — 2026-11-30

Test build.

- Larger interface: title, transfer cards, bottom bar, file tiles.
- File grid fills the screen width and scrolls on its own, with a scrollbar and
  add/remove animations.
- Stronger glass look, much larger background blobs and matrix digits.
- "Головна" and "Отримати" are centred in the bottom bar.

## 2.1.0-beta — 2026-11-30

Test build.

- Send up to 30 files at once (Wi-Fi Direct, local network, Bluetooth, Share
  menu). Receiving several files needs this version on both phones.
- Last tile in the file list detaches all files, with a confirmation.
- Glass look for panels and buttons.
- Lower bottom bar.
- Fix: distorted "+" button after adding a file.
- Fix: slow return from settings.
- Removed the "pick a file" button that appeared after removing all files.

## 2.0.2-beta — 2026-11-30

Test build.

- Fix: unreadable text in the light theme.
- Fix: Receive pane cut off, swipe on empty space, panes could not scroll.
- Fix: "+" button clipped; transfer screen drawn over the home screen; blank
  stop button; settings content overlapping the header.
- Fix: theme change no longer restarts the screen.
- Lighter background rendering; added missing animations.

## 2.0.1 — 2026-11-29

- Fix: release build was signed with an auto-generated keystore instead of
  the real signing key, causing install-over-1.1.0 to fail with a signature
  mismatch. Build now reads keys/sm-share.jks via keystore.properties.
- Fix: edge-to-edge (target SDK 35) made the top bar and section label draw
  under the status bar.
- Fix: background blobs were sized in raw px instead of dp, rendering
  oversized on most screens.
- Fix: bottom tab bar was missing its glass background.
- Fix: settings overlay didn't hide the home screen/topbar/tabbar behind it
  and had no opaque background, so both screens rendered superimposed.
- Fix: mode cards (home pane) and receive-list rows never got their glass
  panel background, leaving them flat against the animated blobs.

## 2.0 — 2026-11-29

- Pulse / Glass Drift UI rework: full programmatic Java rebuild of the UI
  (no XML layouts, no AndroidX) — animated background, themeable accent
  colors, inline HSV color picker, new settings overlay, pulse-style
  active-transfer screens.
- License changes to All Rights Reserved. Releases prior to 2.0 remain
  available under GPL-3.0-or-later.
