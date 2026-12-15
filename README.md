<img src="assets/icon.svg" width="64" height="64" alt="">

# twitch-comment-overlay

[English](README.md) | [日本語](README.ja.md)

[![CI](https://github.com/zaochuan5854/twitch-comment-overlay/actions/workflows/ci.yml/badge.svg)](https://github.com/zaochuan5854/twitch-comment-overlay/actions/workflows/ci.yml)

## 1. What it is

A native Android app (Kotlin) that shows Twitch chat over other apps as a niconico-style scrolling comment overlay. Power efficiency is the top design goal: rendering, frame pacing, and settings are built to keep drawing and wakeups to a minimum.

Main features:

- Search Twitch channels by name (live channels first, ordered by viewers), pick a recent channel (up to 10), or start a channel directly by name if search fails.
- Read-only Twitch chat over anonymous IRC WebSocket; no login and no posting. Usernames are not displayed.
- Optional inline Twitch emotes with memory and disk caching.
- Appearance settings: flowing duration, text size, display area, text and outline colors (10 presets plus custom RGB hex), and opacity.
- Power presets (パフォーマンス / バランス / バッテリー / カスタム), refresh-divisor frame rates, ADPF CPU hints, and optional low-resolution GL rendering.
- Touch-through overlay window, pause/resume/stop notification actions, and drawing stops when there are no active comments or the screen is off.
- Optional compatibility mode (accessibility service) so taps still work in security-sensitive apps such as GitHub or banking apps that ignore touches under untrusted overlays.

## 2. Requirements

- Android 11 or later (minSdk 30; targetSdk 36).
- The overlay permission ("Display over other apps").
- Notification permission, requested so the foreground-service notification and its pause/resume/stop actions can be shown.
- Internet access for channel search, chat, and emote images.

## 3. Usage

Search for a channel by name. The search runs after 300 ms without input; live channels are listed first by descending viewer count, followed by offline channels. Tap a channel to start the overlay. When the search box is empty, recent channels are shown. If search fails, the entered name can be started directly as a channel login.

The overlay runs in a foreground service. The app shows a running banner with a Stop button, and the notification has Pause/Resume and Stop actions. Pausing or turning off the screen stops drawing and clears the comments currently on screen; chat reception continues. Taps pass through the overlay to the app underneath.

### Compatibility mode (tap through in security-sensitive apps)

- **Why it exists**: apps such as GitHub and banking apps use `filterTouchesWhenObscured` for safety and discard taps while an untrusted window is on top of them. Android marks those taps with `FLAG_WINDOW_IS_OBSCURED` for the normal overlay window (`TYPE_APPLICATION_OVERLAY`), and the normal window's alpha is capped (usually 0.8) for the same reason. While comments are flowing over those apps, taps can therefore stop working.
- **What it does**: enabling this app's accessibility service in system settings makes the overlay a `TYPE_ACCESSIBILITY_OVERLAY` window through that service. This is a trusted overlay: touches are not marked obscured, so taps work normally in those apps too, and opacity can be shown up to 100%. Rendering, frame pacing, presets, and touch-through behavior are otherwise unchanged. Compatibility mode is optional; without it everything works exactly as before.
- **What it does not do**: the service does not read or operate your screen. It only draws comments. It retrieves no window content, uses no gestures, no key-event filtering, and no touch exploration, handles no accessibility events, and uses no polling or wake locks.
- **How to enable**: the first time you return to the app after granting the overlay permission (and once on the next overlay start if you already had the permission before this feature), an explanation appears with 「有効にする」 and 「今はしない」. You can reopen the same explanation from Settings → 「タップを確実に通す (アクセシビリティ)」. 「有効にする」 opens the system accessibility settings; choose this app and turn it ON. The app cannot toggle the service itself.
- **Restricted settings on Android 13+**: if the app was installed outside a store (for example from a GitHub Releases APK), Android requires you to allow "restricted settings" before turning on accessibility. See [Google's help page](https://support.google.com/android/answer/12623953?hl=en) for how to allow it. The in-app explanation links to the same page.
- **Trade-offs**: Android shows its standard strong warning such as "full control of the device" for every app using this setting. Some banking or payment apps may show a warning while any accessibility app is enabled. You can use the app without compatibility mode, and you can turn the service off at any time in system settings. Normal mode still requires the overlay permission and the existing permission flow is unchanged; compatibility mode itself does not use that permission.

### Presets

- **パフォーマンス**: frame rate at the display's maximum (`divisor = 1`), up to 100 comments, emotes on, ADPF on with performance preference, low-resolution rendering off.
- **バランス** (default): largest frame-rate option at or below 72 fps, up to 50 comments, emotes on, ADPF on with power-efficiency preference, low-resolution rendering off.
- **バッテリー**: largest frame-rate option at or below 36 fps (or the smallest option if none), up to 30 comments, emotes on, ADPF on with power-efficiency preference, low-resolution rendering off.
- **カスタム**: freely choose frame rate, max comments (10–300), emotes, ADPF, and low-resolution rendering (GL only, default off, 0.75× buffer).

Editing a preset-managed item while a non-custom preset is selected switches to カスタム, starting from the resolved values of the current preset. Selecting a preset again restores that preset's values, while カスタム keeps its last edits. Visual settings (flowing duration, text size, colors, opacity, and display area) are not part of presets and do not change when switching presets. Settings changes apply to comments arriving after the change; opacity and display area take effect immediately.

### Frame-rate choices

Frame-rate choices are integer divisors of the display's maximum hardware refresh rate, limited to options at or above 28 fps:

- 120 Hz → 120 / 60 / 30 fps
- 90 Hz → 90 / 45 / 30 fps
- 60 Hz → 60 / 30 fps
- 144 Hz → 144 / 72 / 36 fps

Divisors 1, 2, and 4 are used when `hz / d >= 28`; divisor 3 is added only when `hz / 3` is between 28 and 32 and neither 2 nor 4 lands in that range. Non-integer rates such as 165 Hz → 165 / 82.5 / 41.25 are supported as well. カスタム stores the divisor, so if the display changes, the stored value is mapped to the nearest available option.

### Settings overview

The settings screen includes:

- Power preset.
- Flowing duration (2–10 s, default 4 s) and frame rate.
- Text size (12–64 sp, default 28 sp) and display area (10–100% from the top).
- Maximum simultaneous comments (10–300).
- Emotes on/off.
- Live preview of text color, outline color, opacity, and text size.
- Text color and outline color: 10 presets plus a custom 6-digit hex value.
- Opacity (10–100%), the compatibility-mode item 「タップを確実に通す (アクセシビリティ)」 with its current ON/OFF state and explanation/settings button, and ADPF hint on/off.
- Low-resolution rendering on/off, shown only in カスタム.

Low-resolution rendering shrinks the GL draw buffer to 0.75× in each dimension and lets the display scale it up; text becomes slightly softer.

In normal mode, the overlay window's alpha is capped by the system's maximum obscuring opacity for touch (normally 0.8) so that touches still reach the app below; the effective opacity is the setting multiplied by that cap. In compatibility mode (accessibility overlay) there is no cap, so the setting is applied as-is up to 100%.

## 4. How it works

- **OpenGL ES 3 renderer (default)**: comments are drawn with batched instanced drawing. Text bitmaps go into shelf-packed atlas pages (long comments get dedicated textures), and emotes go into a fixed-cell emote atlas with reference counting and LRU eviction. Motion is computed in the vertex shader; each frame sends a single relative-time uniform. `glDrawArraysInstanced` is issued once per texture page.
- **One wake per frame**: the engine schedules a single wake just before the target vsync and passes the presentation time with `EGL_ANDROID_presentation_time` (present pacing). The frame interval is rounded to an integer multiple of the measured vsync period, and `Surface.setFrameRate` informs the OS of the requested rate. If the EGL extension is unavailable, it falls back to Choreographer callbacks. The draw loop stops completely when no comments are active. ADPF reports per-frame work when enabled.
- **Touch-passthrough window design**: the overlay is normally a `TYPE_APPLICATION_OVERLAY` window with `FLAG_NOT_TOUCHABLE`, `FLAG_NOT_FOCUSABLE`, and `FLAG_LAYOUT_IN_SCREEN`, a translucent pixel format, a capped alpha, and a height matching the display area. When the optional compatibility mode is enabled, the same window is hosted through the accessibility service's context as a trusted `TYPE_ACCESSIBILITY_OVERLAY` with the same flags and uncapped alpha; enabling or disabling the service moves the window live while keeping the engine and renderer. The GL renderer draws into the window's own Surface obtained through a dedicated Dialog and `Window.takeSurface` instead of a SurfaceView, so there is only one input window and no extra composited layer. The Canvas renderer uses a normal View added by WindowManager.
- **Canvas renderer kept for comparison**: a hardware-accelerated View draws bitmaps in `onDraw`; the engine computes comment positions and hands them to the UI thread through `FrameHandoff`, and the frame rate is passed with `View.setRequestedFrameRate` (API 35+). It serves as the baseline for measuring the GL renderer.

See [docs/DESIGN.md](docs/DESIGN.md) for the detailed design.

## 5. Power measurements

Measured on **XIG05** (Android 16, 120 Hz panel) with the R8 **benchmark** build (release optimizations, non-debuggable), unplugged. Runs were 180 s each, 2 repeats, with synthetic comments at the listed rate. Values are power above the idle baseline of **944.9 mW**; app CPU is seconds per minute. The GL column uses present pacing.

| Renderer | Comments/s | Frame rate | Power above baseline | App CPU |
| --- | ---: | --- | ---: | ---: |
| GL | 1 | 60 fps (current バランス on 120 Hz) | +149 mW | 13.1 s/min |
| GL | 10 | 60 fps (current バランス on 120 Hz) | +258 mW | 21.6 s/min |
| GL | 30 | 60 fps (current バランス on 120 Hz) | +268 mW | 24.9 s/min |
| GL | 10 | 120 fps | +573 mW | 29.9 s/min |
| Canvas | 10 | 60 fps | +571 mW | 42.6 s/min |

- The display stayed at 120 Hz with the Canvas renderer.
- Low-resolution rendering showed no measurable saving on XIG05.

See [scripts/power/README.md](scripts/power/README.md) for how to run the measurements.

## 6. Building

Prerequisites:

- JDK: Android Studio's bundled JBR (source/target Java 17). Point `JAVA_HOME` at it if needed.
- Android SDK (compileSdk 37, targetSdk 36). Set `ANDROID_HOME` or put `sdk.dir` in a local `local.properties` (not committed).
- NDK 28.2.13676358 and CMake 3.22.1 for the `:overlay` native library.

Clone and build:

```bash
git clone https://github.com/zaochuan5854/twitch-comment-overlay.git
cd twitch-comment-overlay
./gradlew :app:assembleDebug
```

Tests and lint:

```bash
./gradlew :danmaku-core:test :twitch:test :overlay:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:lintDebug :overlay:lintDebug
```

The `benchmark` build type is a release-like build for power measurement (R8, resource shrinking, non-debuggable, debug-signed) that also includes the debug-only measurement activity and baseline profile. Build it and install it with:

```bash
./gradlew :app:assembleBenchmark
scripts/power/install_benchmark.sh --serial <XIG05 serial>
```

### Releases

Download the signed APK from [Releases](https://github.com/zaochuan5854/twitch-comment-overlay/releases).

To cut a release, tag the commit and push the tag:

```bash
git tag v1.0.0 && git push origin v1.0.0
```

The tag triggers the release workflow, which builds a signed APK with `versionName` and `versionCode` derived from the tag, verifies the signature, and publishes a GitHub Release with the APK and its SHA-256 checksum.

A dry run is available from the [Actions](https://github.com/zaochuan5854/twitch-comment-overlay/actions) tab: run the **Release** workflow manually with `dry_run` enabled. It builds and verifies the signed APK and uploads the APK and checksum as workflow artifacts without creating a Release.

Release signing uses repository secrets in GitHub Actions. Without the `ANDROID_KEYSTORE_*` environment variables set locally, `assembleRelease` produces an unsigned APK.

## 7. Project structure

- `app/...` — Jetpack Compose UI for channel search, recent channels, settings; permission flow and overlay start/stop.
- `overlay/...` — Foreground service, overlay window, settings/presets/frame-rate options, comment engine, rasterizer and emote cache.
- `overlay/.../engine/` — Comment engine, frame pacing, ADPF controller, synthetic comment source, pure math.
- `overlay/.../render/gl/` — OpenGL ES 3 renderer, text/emote atlases, shelf allocator, instanced drawing, presentation-time pacing.
- `overlay/.../render/canvas/` — Hardware-accelerated Canvas renderer kept for comparison.
- `overlay/.../cpp/` — JNI helper for `ANativeWindow_setBuffersGeometry` (low-resolution rendering).
- `twitch/...` — Pure JVM IRC-over-WebSocket chat client/parser and GQL channel search.
- `danmaku-core/...` — Pure JVM comment placement (`DanmakuField`) and overlap calculation.
- `docs/DESIGN.md` — Design document.
- `scripts/power/...` — XIG05 power measurement, matrix, benchmark install, and analysis scripts.

## 8. Notes and disclaimer

- Channel search uses Twitch's public web GQL endpoint (`https://gql.twitch.tv/gql`) with the public web Client-ID. It is unofficial and may change or stop working at any time. When search fails, the app lets you start a channel by entering its login name directly.
- Chat is read-only. It connects to Twitch IRC anonymously (`justinfan...`) over WebSocket; it does not log in or post messages.
- This app is not affiliated with Twitch.

## 9. License

License: TBD
