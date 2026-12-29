#ifndef MGBA_ANDROID_BRIDGE_H
#define MGBA_ANDROID_BRIDGE_H

#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

// Max native framebuffer dimensions across GBA (240x160) and GB/GBC (160x144).
#define MGBA_BRIDGE_MAX_WIDTH  256
#define MGBA_BRIDGE_MAX_HEIGHT 256
#define MGBA_BRIDGE_AUDIO_RATE 48000

// Platform constants matching mPlatform.
#define MGBA_PLATFORM_NONE -1
#define MGBA_PLATFORM_GBA   0
#define MGBA_PLATFORM_GB    1

typedef struct MgbaBridge MgbaBridge;

MgbaBridge* mgba_bridge_create(void);
void mgba_bridge_destroy(MgbaBridge* bridge);

/**
 * Loads a GBA/GB/GBC ROM from a filesystem path.
 * - savePath: writable local .sav path (mGBA reads/writes SRAM + RTC footer directly).
 * - biosPath: optional path to gba_bios.bin (used only for GBA when useBios is true).
 * - useBios: whether to load the GBA BIOS file if provided and valid.
 * - skipBios: whether to skip the BIOS boot animation.
 * - sampleRate: desired output audio sample rate (e.g. 48000).
 */
bool mgba_bridge_load_rom(
    MgbaBridge* bridge,
    const char* romPath,
    const char* savePath,
    const char* biosPath,
    bool useBios,
    bool skipBios,
    int sampleRate
);

/**
 * Loads a GBA/GB/GBC ROM directly from an open file descriptor (e.g. SAF ParcelFileDescriptor.detachFd()).
 * Takes ownership of romFd and closes it on failure or unload.
 */
bool mgba_bridge_load_rom_fd(
    MgbaBridge* bridge,
    int romFd,
    const char* savePath,
    const char* biosPath,
    bool useBios,
    bool skipBios,
    int sampleRate
);

void mgba_bridge_unload_rom(MgbaBridge* bridge);
bool mgba_bridge_is_loaded(const MgbaBridge* bridge);

void mgba_bridge_reset(MgbaBridge* bridge);
void mgba_bridge_set_keys(MgbaBridge* bridge, uint32_t keys);
void mgba_bridge_run_frame(MgbaBridge* bridge);

/**
 * Drains interleaved stereo PCM16 samples produced by mAudioResampler.
 * Returns number of stereo frames read (each frame = 2 int16_t samples).
 */
int mgba_bridge_read_audio(MgbaBridge* bridge, int16_t* outSamples, int maxFrames);

/**
 * Clears queued audio samples (useful when pausing or toggling mute).
 */
void mgba_bridge_clear_audio(MgbaBridge* bridge);

/**
 * Immediately flushes dirty battery savedata and RTC footer to the backing .sav file.
 * Returns true if a save file is backed and flushed without error.
 */
bool mgba_bridge_flush_save(MgbaBridge* bridge);

/**
 * Returns true (and clears the flag) if libmgba updated savedata since last poll.
 */
bool mgba_bridge_consume_save_dirty(MgbaBridge* bridge);

/**
 * Save/load a state file compatible with desktop mGBA (includes RTC + savedata + metadata).
 */
bool mgba_bridge_save_state(MgbaBridge* bridge, const char* statePath);
bool mgba_bridge_load_state(MgbaBridge* bridge, const char* statePath);

/**
 * Copies the latest frame pixels (little-endian RGBA8888 / XBGR8, alpha forced to 0xFF).
 * Returns true if a frame was copied.
 */
bool mgba_bridge_copy_video_rgba(MgbaBridge* bridge, uint32_t* dst, int* outWidth, int* outHeight);

/**
 * Returns a pointer to the latest frame buffer (stride = MGBA_BRIDGE_MAX_WIDTH) while locked.
 * Pair with mgba_bridge_unlock_video().
 */
const uint32_t* mgba_bridge_lock_video(MgbaBridge* bridge, int* outWidth, int* outHeight);
void mgba_bridge_unlock_video(MgbaBridge* bridge);

int mgba_bridge_get_platform(const MgbaBridge* bridge);
int mgba_bridge_get_width(const MgbaBridge* bridge);
int mgba_bridge_get_height(const MgbaBridge* bridge);
double mgba_bridge_get_fps(const MgbaBridge* bridge);
bool mgba_bridge_has_rtc(const MgbaBridge* bridge);
bool mgba_bridge_get_game_title(const MgbaBridge* bridge, char* out, size_t outSize);
bool mgba_bridge_get_game_code(const MgbaBridge* bridge, char* out, size_t outSize);
const char* mgba_bridge_get_last_error(const MgbaBridge* bridge);
void mgba_bridge_get_version(char* out, size_t outSize);

// Soft-patching (IPS / UPS / BPS applied in memory; never modifies original ROM).
void mgba_bridge_set_pending_patch_fd(MgbaBridge* bridge, int patchFd);
bool mgba_bridge_was_patch_applied(const MgbaBridge* bridge);

// Cheats (0=Auto, 1=GameShark, 2=Action Replay, 3=CodeBreaker, 4=Game Genie).
void mgba_bridge_clear_cheats(MgbaBridge* bridge);
bool mgba_bridge_add_cheat(MgbaBridge* bridge, const char* name, const char* code, int type, bool enabled);

// Cartridge peripherals.
bool mgba_bridge_has_rumble(const MgbaBridge* bridge);
bool mgba_bridge_has_rotation(const MgbaBridge* bridge);
bool mgba_bridge_has_solar(const MgbaBridge* bridge);
float mgba_bridge_consume_rumble(MgbaBridge* bridge);
void mgba_bridge_set_rotation(MgbaBridge* bridge, int32_t tiltX, int32_t tiltY, int32_t gyroZ);
void mgba_bridge_set_solar_level(MgbaBridge* bridge, int level);

// Game Boy / Game Boy Color model, DMG palette presets, and SGB borders.
void mgba_bridge_set_gb_options(MgbaBridge* bridge, const char* model, int paletteIndex, bool sgbBorders);
void mgba_bridge_set_gb_palette(MgbaBridge* bridge, int paletteIndex);
void mgba_bridge_set_sgb_borders(MgbaBridge* bridge, bool enabled);
int mgba_bridge_get_gb_palette_count(void);
bool mgba_bridge_get_gb_palette_name(int index, char* out, size_t outSize);
bool mgba_bridge_get_gb_palette_swatch(int index, uint32_t outColors[4]);

// Rewind ring buffer (diff-compressed snapshots).
void mgba_bridge_rewind_append(MgbaBridge* bridge);
bool mgba_bridge_rewind_step(MgbaBridge* bridge, unsigned count);
int mgba_bridge_rewind_available(const MgbaBridge* bridge);

#ifdef __cplusplus
}
#endif

#endif // MGBA_ANDROID_BRIDGE_H
