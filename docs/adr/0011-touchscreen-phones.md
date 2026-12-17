# ADR 0011 — Touchscreen phones as a second, additive target

**Status:** Accepted · **Date:** 2026-12

## Context

MatChat is built for keypad flip phones, and AGENTS.md §0 used to say "do not
write touch code". By explicit user direction it must now also work on
ordinary touchscreen Android phones, with **no change that hinders a button
phone** — keypad phones stay the focus.

An audit of the touch paths found:

- Taps already worked on rows and buttons (each focusable row's
  `OnClickListener` is what CENTER fires), and the softkey cells were tappable.
- **Sending a message was impossible by touch**: a quick CENTER is ignored while
  composing (keypad phones send with a held CENTER or CALL), and a tap on the
  centre cell is a CENTER.
- **Answering a call by tapping "Answer" did nothing** (`CallFragment.onCenter`
  ignored RINGING — a keypad bug too: only the CALL key answered).
- targetSdk 35 forces edge-to-edge on Android 15+: the title bar sat under the
  status bar and the keyboard could cover the compose strip.
- The system navigation bar was hidden everywhere (right for keypad phones,
  where it only shows stale softkey labels; wrong for a touch phone, where it
  is Home/Recents).
- Targets were 24–36 dp; no pinch/drag in the image viewer; no pressed-state
  highlight; returning focus to the compose field popped the keyboard up.

## Decision

Touch support is **additive and gated**, so a keypad phone runs exactly the
code it ran before:

- **Gate:** `Touchscreen.isPresent()` (`PackageManager.FEATURE_TOUCHSCREEN`) for
  device-level choices; `View.isInTouchMode` for per-interaction ones. Keypad
  phones report no touchscreen and never enter touch mode.
- **Send:** `SoftkeyFragment.onCenterTap()` — a tap on the centre cell — defaults
  to `onCenter()`; S9 overrides it to send. Hardware CENTER is unchanged.
- **Answer:** CENTER while ringing answers (fixes both kinds of phone).
- **Edge-to-edge:** `android:windowOptOutEdgeToEdgeEnforcement` on the app and
  menu themes (ignored below API 35). Targeting API 36 will need real inset
  handling instead.
- **Touchscreen phones only:** navigation bar left visible
  (`SystemBars.hideNavigation` no-ops); `Theme.MatChat.Touch` overlay raises the
  softkey bar (and Small-size rows) to 48 dp; `SOFT_INPUT_ADJUST_RESIZE`; the
  #44 "Back before any softkey moves Options left" rule is skipped (Back there
  is the system bar or gesture).
- **Touch mode only:** `FocusEngine.requestInitialFocus`/`restoreFocus` don't
  move focus (no highlight to place, and it would pop the keyboard up).
- **Everywhere, harmless on keypads:** `focus_selector` highlights
  `state_pressed`; `ZoomPanImageView` adds pinch/drag/double-tap on top of its
  keys.

## Consequences

- Keypad behaviour, layout and screenshots are unchanged (Paparazzi reports no
  touchscreen feature, so the touch overlay never applies there).
- Risk: a keypad phone that wrongly declares `android.hardware.touchscreen`
  would get the visible navigation bar and 48 dp softkey bar. Check the
  reference device (`adb shell pm list features | grep touchscreen`).
- AGENTS.md §0 rule 2 now reads "keys first; touch is only ever an extra".
