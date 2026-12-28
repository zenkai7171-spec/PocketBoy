# Pocket Boy

A lightweight Kotlin + Jetpack Compose (Material 3) Android frontend for **GBA, Game Boy, and Game Boy Color**, powered by **`libmgba` `0.11.0`** (pinned git submodule under `third_party/mgba`).

- **Package ID:** `com.rklabs.pocketboy`
- **Target:** Android 9+ (`minSdk 28`, `compileSdk 35`, `targetSdk 35`), `arm64-v8a`

## Features

- **Systems:** GBA, Game Boy, and Game Boy Color (full `libmgba` `0.11.0` core support).
- **Zero-Copy ROM Library:** Scans user-selected folders in place via Android's Storage Access Framework (SAF) without copying ROMs into App Data. Supports `.gba`, `.gb`, `.gbc`, and `.zip` archives containing a supported ROM (detected system badge shown instead of `ZIP`). Includes a 2-column card grid with system filter chips (`All`, `GBA`, `GB`, `GBC`) and latest save-state screenshot thumbnails.
- **Desktop mGBA Save Sync (SAF):** Pick any persistent Android folder (e.g., Syncthing, Drive, or local shared storage). Battery saves use exact `<romBaseName>.sav` naming with desktop-mGBA-compatible RTC footers, SHA-256 change detection, local `.sav.bak` backups before pulling newer remote saves, and manual **Flush & Push** / **Pull .sav** actions.
- **Auto-flush on Pause:** Immediately flushes SRAM/Flash/EEPROM and RTC footers to disk whenever the app pauses, opens the in-game menu, or closes a ROM.
- **RTC Clock Support:** Live system wall-clock RTC enabled automatically for supported GBA and GB/GBC cartridges, with an in-game `RTC Active` indicator.
- **Optional GBA BIOS Picker:** Import a 16 KB `gba_bios.bin` with size validation and SHA-1 verification (retail vs. custom), plus toggles for **Use GBA BIOS** and **Skip BIOS boot intro**.
- **Audio & Fast-Forward:** Low-latency 48 kHz stereo `AudioTrack` output (master clock for accurate ~59.7 fps timing with dynamic `SOUNDBIAS` sample-rate tracking), **Mute on fast-forward** toggle, and selectable speed (`2×`, `3×`, `4×`, `Max`).
- **Save States:** 6 slots per game in desktop-mGBA-compatible `.ss` format with native aspect-ratio PNG screenshot thumbnails (3:2 GBA / 10:9 GB/GBC), quick Save/Load actions, and delete confirmation dialogs.
- **Display:** Hardware-accelerated OpenGL ES 2.0 renderer with centered native aspect ratio (3:2 / 10:9), nearest-neighbor or bilinear filtering, subtle LCD pixel grid shader, GBA color correction shader, and optional **VSync** toggle (default OFF; sets `eglSwapInterval` on the GL render thread only and `0` during Fast-Forward).
- **Controls:** Responsive multi-touch gamepad with portrait handheld and immersive fullscreen landscape overlay layouts, full-sized thumb-friendly controls (168.dp D-pad, diagonally staggered 72.dp A/B buttons, 112×48.dp GBA shoulders, 88×36.dp SELECT/START) inside `safeDrawingPadding()`, invisible `14.dp` touch slop padding, continuous 8-way diagonal D-pad sliding, adjustable opacity & button scale (`75%–135%`), and haptic feedback.

## Architecture

- `third_party/mgba/` — Upstream mGBA `0.11.0` submodule built via `CMakeLists.txt` (`LIBMGBA_ONLY=ON`, dependency-free static library, `-O3`, 16 KB page-aligned).
- `app/src/main/cpp/mgba_bridge.{h,c}` — Native C bridge wrapping `mCore`, `mAudioBuffer` + `mAudioResampler`, `mCoreLoadForeignConfig`, live RTC, battery save + RTC flush, save states, and double-buffered RGBA video.
- `app/src/main/cpp/mgba_jni.cpp` — JNI exports including `nativeLoadRomFd` (`VFileFromFD`) and zero-allocation `glTexSubImage2D` texture upload.
- `app/src/main/java/com/mgba/android/` *(namespace kept for JNI compatibility)*
  - `emu/` — `MgbaNative`, `EmulationEngine`, `EmulationSurfaceView`
  - `data/` — `AppSettings`, `BiosManager`, `RomLibrary`, `SaveSyncManager`, `SaveStateManager`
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

The single `arm64-v8a` release APK (R8-shrunk, resource-shrunk, 16 KB page-aligned) is generated at `app/build/outputs/apk/release/app-release.apk` (~3.5 MB).

> Note: The `release` build type currently uses the debug signing keystore for convenient sideloading; replace `signingConfig` with your own keystore before public distribution.

## License

This repository and `libmgba` are licensed under the **Mozilla Public License 2.0 (MPL-2.0)** — see [LICENSE](LICENSE).
