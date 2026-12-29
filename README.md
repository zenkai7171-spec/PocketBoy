# Pocket Boy

A lightweight Kotlin + Jetpack Compose (Material 3) Android frontend for **GBA, Game Boy, and Game Boy Color**, powered by **`libmgba` `0.11.0`** (pinned git submodule under `third_party/mgba`).

- **Package ID:** `com.rklabs.pocketboy`
- **Target:** Android 9+ (`minSdk 28`, `compileSdk 35`, `targetSdk 35`), `arm64-v8a`

## Features

- **Systems:** GBA, Game Boy, and Game Boy Color (full `libmgba` `0.11.0` core support).
- **Zero-Copy ROM Library:** Scans user-selected folders in place via Android's Storage Access Framework (SAF) without copying ROMs into App Data. Supports `.gba`, `.gb`, `.gbc`, and `.zip` archives containing a supported ROM (detected system badge shown instead of `ZIP`). Includes a **List / 2-column cover grid** toggle, system filter chips (`All`, `GBA`, `GB`, `GBC`), **custom cover image picker**, persistent **game rename** dialog, optional **Resume last game on launch**, and **pinned Android home-screen shortcuts** per game.
- **Desktop mGBA Save Sync (SAF):** Pick any persistent Android folder (e.g., Syncthing, Drive, or local shared storage). Battery saves use exact `<romBaseName>.sav` naming with desktop-mGBA-compatible RTC footers, SHA-256 change detection, local `.sav.bak` backups before pulling newer remote saves, and manual **Flush & Push** / **Pull .sav** actions.
- **Auto-flush on Pause:** Immediately flushes SRAM/Flash/EEPROM and RTC footers to disk whenever the app pauses, opens the in-game menu, or closes a ROM.
- **RTC Clock Support:** Live system wall-clock RTC enabled automatically for supported GBA and GB/GBC cartridges, with an in-game `RTC Active` indicator.
- **Optional GBA BIOS Picker:** Import a 16 KB `gba_bios.bin` with size validation and SHA-1 verification (retail vs. custom), plus toggles for **Use GBA BIOS** and **Skip BIOS boot intro**.
- **Audio & Fast-Forward:** Low-latency 48 kHz stereo **Oboe (AAudio)** output in C++ (`PerformanceMode::LowLatency`, `SharingMode::Exclusive` with automatic `Shared` fallback) fed directly from `libmgba` via a lock-free ring buffer (master clock for accurate ~59.7275 Hz timing with dynamic `SOUNDBIAS` sample-rate tracking), **Mute on fast-forward** toggle, and selectable speed (`2×`, `3×`, `4×`, `Max`).
- **Cheats:** In-game **Cheats** menu stored per ROM with individual enable/disable toggles, supporting **GameShark**, **Action Replay**, **CodeBreaker**, and **Game Genie** codes (plus `Auto` detection).
- **Automatic Soft-Patching:** Automatically applies matching `.ips` or `.ups` patch files located next to the selected ROM in SAF without modifying the original ROM.
- **Cartridge Peripherals:** Maps `mPERIPH_RUMBLE` to Android `Vibrator` (amplitude-scaled pulses), `mPERIPH_ROTATION` to `SensorManager` accelerometer tilt & gyroscope Z, and adds a live **Solar sensor** brightness slider (`0–10`) in the pause menu when supported by the loaded game.
- **Game Boy / Game Boy Color:** Hardware model selector (`Auto`, `DMG`, `CGB`, `AGB`), DMG color palette presets with 4-color swatch previews, and optional live **Super Game Boy borders** (`256×224`).
- **Rewind & Screenshots:** Ring-buffer **Rewind** (holdable `Rew` button in the quick bar, toggleable in Settings) and one-tap PNG **Screenshot** capture saved to `Pictures/PocketBoy`.
- **Save States:** 6 slots per game in desktop-mGBA-compatible `.ss` format with native aspect-ratio PNG screenshot thumbnails (3:2 GBA / 10:9 GB/GBC), quick Save/Load actions, and delete confirmation dialogs.
- **Display & Themes:** Hardware-accelerated OpenGL ES 2.0 renderer with **Nearest**, **Linear**, **Sharp Bilinear**, and **FXAA** shader filters, separate **Portrait** & **Landscape** scaling modes (`Fit`, `Integer`, `Stretch`), subtle LCD pixel grid shader, GBA color correction shader, optional **VSync** toggle (default OFF; `eglSwapInterval` on the GL render thread only and `0` during Fast-Forward), **System / Light / Dark** Material 3 theme modes, and screen **orientation lock** (`Auto`, `Portrait`, `Landscape`).
- **Gamepad & Touch Controls:** Physical **Bluetooth/USB gamepad** support with D-pad hat & analog stick axes, live per-button remapping, and auto-hide touch controls when a controller is connected. On-screen controls support **per-console (`GB/GBC` vs `GBA`) and per-orientation (`Portrait` vs `Landscape`) drag-and-resize editing**, **D-Pad vs Virtual Joystick**, configurable **inactivity auto-hide** (`Off`, `3s`, `5s`, `10s`), `14.dp` invisible touch slop padding, 8-way diagonal D-pad sliding, adjustable opacity & button scale (`75%–135%`), and haptic feedback.

## Architecture

- `third_party/mgba/` — Upstream mGBA `0.11.0` submodule built via `CMakeLists.txt` (`LIBMGBA_ONLY=ON`, dependency-free static library, `-O3 -flto=thin`, 16 KB page-aligned).
- `app/src/main/cpp/oboe_audio.{h,cpp}` — Google Oboe `1.11.2` (AAudio) low-latency stereo output stream and lock-free SPSC ring buffer.
- `app/src/main/cpp/mgba_bridge.{h,c}` — Native C bridge wrapping `mCore`, `mAudioBuffer` + `mAudioResampler`, cheats, IPS/UPS patching, rumble/rotation/solar peripherals, GB/GBC/SGB options, rewind ring buffer, live RTC, battery save + RTC flush, save states, and double-buffered RGBA video.
- `app/src/main/cpp/mgba_jni.cpp` — JNI exports including `nativeLoadRomFd` (`VFileFromFD`), Oboe audio lifecycle, and zero-allocation `glTexSubImage2D` texture upload.
- `app/src/main/java/com/mgba/android/` *(namespace kept for JNI compatibility)*
  - `emu/` — `MgbaNative`, `EmulationEngine`, `EmulationSurfaceView`, `GamepadInputManager`, `PeripheralController`
  - `data/` — `AppSettings`, `BiosManager`, `CheatManager`, `RomLibrary`, `SaveSyncManager`, `SaveStateManager`, `ScreenshotManager`, `TouchLayoutStore`
  - `ui/` — `HomeScreen`, `EmulatorScreen`, `SettingsScreen`, `TouchControls`, `theme/Theme`

## Build Requirements

- OpenJDK 17+ (tested with OpenJDK 21)
- Android SDK (`compileSdk 35`, `minSdk 28`, `targetSdk 35`)
- NDK `28.2.13676358`
- CMake `3.31.6`
- Gradle `8.8`

## Build

```bash
git submodule update --init --recursive
gradle assembleRelease
```

The single `arm64-v8a` release APK (R8-shrunk, resource-shrunk, ThinLTO, 16 KB page-aligned) is generated at `app/build/outputs/apk/release/app-release.apk` (~5.0 MB).

> Note: The `release` build type currently uses the debug signing keystore for convenient sideloading; replace `signingConfig` with your own keystore before public distribution.

## License

This repository and `libmgba` are licensed under the **Mozilla Public License 2.0 (MPL-2.0)** — see [LICENSE](LICENSE).
