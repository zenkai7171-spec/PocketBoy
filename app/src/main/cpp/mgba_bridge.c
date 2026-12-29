#include "mgba_bridge.h"

#include <android/log.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include <mgba/core/cheats.h>
#include <mgba/core/config.h>
#include <mgba/core/core.h>
#include <mgba/core/interface.h>
#include <mgba/core/log.h>
#include <mgba/core/rewind.h>
#include <mgba/core/serialize.h>
#include <mgba/core/version.h>
#include <mgba/gba/interface.h>
#include <mgba/internal/gba/cheats.h>
#include <mgba/internal/gba/gba.h>
#include <mgba/internal/gba/savedata.h>
#include <mgba/internal/gb/cheats.h>
#include <mgba/internal/gb/gb.h>
#include <mgba/internal/gb/mbc.h>
#include <mgba/internal/gb/video.h>
#include <mgba-util/audio-buffer.h>
#include <mgba-util/audio-resampler.h>
#include <mgba-util/vfs.h>

#define LOG_TAG "mGBA-Bridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define REWIND_MAX_ENTRIES 300
#define REWIND_FRAME_INTERVAL 4

struct MgbaBridgeRumble {
    struct mRumbleIntegrator d;
    atomic_int strengthMilli;
};

struct MgbaBridgeRotation {
    struct mRotationSource d;
    atomic_int tiltX;
    atomic_int tiltY;
    atomic_int gyroZ;
};

struct MgbaBridgeLuminance {
    struct GBALuminanceSource d;
    atomic_int level; // 0..10
    uint8_t sampledValue;
};

struct MgbaBridge {
    struct mCore* core;
    struct mCoreCallbacks callbacks;
    struct mAVStream avStream;

    pthread_mutex_t videoMutex;
    mColor* workBuffer;     // Written by core->runFrame
    uint32_t* frontBuffer;  // Read by GL renderer / thumbnail capture

    struct mAudioBuffer resampledBuffer;
    struct mAudioResampler resampler;
    unsigned lastSourceRate;
    bool audioInit;

    struct MgbaBridgeRumble rumble;
    struct MgbaBridgeRotation rotation;
    struct MgbaBridgeLuminance luminance;

    struct mCoreRewindContext rewind;
    bool rewindInit;
    int rewindFrameTick;

    int pendingPatchFd;
    bool patchApplied;

    char gbModel[16];
    int gbPaletteIndex;
    bool sgbBorders;

    unsigned width;
    unsigned height;
    int platform;
    int sampleRate;
    bool loaded;
    bool hasSaveFile;
    char savePath[1024];
    char lastError[256];

    atomic_bool saveDirtyFlag;
};

static struct mLogger g_logger;
static bool g_loggerInstalled = false;

static void android_log_handler(struct mLogger* logger, int category, enum mLogLevel level,
                                const char* format, va_list args) {
    (void) logger;
    int prio = ANDROID_LOG_INFO;
    switch (level) {
        case mLOG_FATAL:
        case mLOG_ERROR:
            prio = ANDROID_LOG_ERROR;
            break;
        case mLOG_WARN:
            prio = ANDROID_LOG_WARN;
            break;
        case mLOG_DEBUG:
        case mLOG_STUB:
            prio = ANDROID_LOG_DEBUG;
            break;
        default:
            prio = ANDROID_LOG_INFO;
            break;
    }
    char msg[512];
    vsnprintf(msg, sizeof(msg), format, args);
    __android_log_print(prio, LOG_TAG, "[%s] %s", mLogCategoryName(category), msg);
}

static void ensure_logger_installed(void) {
    if (!g_loggerInstalled) {
        memset(&g_logger, 0, sizeof(g_logger));
        g_logger.log = android_log_handler;
        mLogSetDefaultLogger(&g_logger);
        g_loggerInstalled = true;
    }
}

static void on_savedata_updated(void* context) {
    MgbaBridge* bridge = (MgbaBridge*) context;
    if (bridge) {
        atomic_store(&bridge->saveDirtyFlag, true);
    }
}

static void set_error(MgbaBridge* bridge, const char* msg) {
    if (!bridge) return;
    snprintf(bridge->lastError, sizeof(bridge->lastError), "%s", msg ? msg : "Unknown error");
    LOGE("%s", bridge->lastError);
}

static void sync_audio_source_rate(MgbaBridge* bridge, unsigned srcRate) {
    if (!bridge || !bridge->core || !bridge->audioInit || srcRate == 0 || bridge->sampleRate <= 0) return;
    if (bridge->lastSourceRate == srcRate && bridge->resampler.source != NULL) return;
    struct mAudioBuffer* src = bridge->core->getAudioBuffer(bridge->core);
    if (!src) return;
    mAudioResamplerSetDestination(&bridge->resampler, &bridge->resampledBuffer, (double) bridge->sampleRate);
    mAudioResamplerSetSource(&bridge->resampler, src, (double) srcRate, true);
    unsigned prev = bridge->lastSourceRate;
    bridge->lastSourceRate = srcRate;
    LOGI("Audio resampler rate: %u Hz -> %u Hz (out %d Hz)", prev, srcRate, bridge->sampleRate);
}

static void configure_audio_rates(MgbaBridge* bridge) {
    if (!bridge || !bridge->core || !bridge->audioInit) return;
    bridge->lastSourceRate = 0;
    unsigned srcRate = bridge->core->audioSampleRate(bridge->core);
    sync_audio_source_rate(bridge, srcRate);
}

static void on_audio_rate_changed(struct mAVStream* stream, unsigned rate) {
    // mAVStream is embedded inside MgbaBridge.
    MgbaBridge* bridge = (MgbaBridge*) ((char*) stream - offsetof(MgbaBridge, avStream));
    sync_audio_source_rate(bridge, rate);
}

static void on_video_dimensions_changed(struct mAVStream* stream, unsigned width, unsigned height) {
    MgbaBridge* bridge = (MgbaBridge*) ((char*) stream - offsetof(MgbaBridge, avStream));
    if (width > 0 && width <= MGBA_BRIDGE_MAX_WIDTH && height > 0 && height <= MGBA_BRIDGE_MAX_HEIGHT) {
        pthread_mutex_lock(&bridge->videoMutex);
        bridge->width = width;
        bridge->height = height;
        pthread_mutex_unlock(&bridge->videoMutex);
        LOGI("Video dimensions changed: %ux%u", width, height);
    }
}

static void on_rumble_integrated(struct mRumbleIntegrator* integrator, float value) {
    struct MgbaBridgeRumble* r = (struct MgbaBridgeRumble*) integrator;
    int milli = (int) (value * 1000.0f);
    if (milli < 0) milli = 0;
    if (milli > 1000) milli = 1000;
    int prev = atomic_load(&r->strengthMilli);
    if (milli > prev) {
        atomic_store(&r->strengthMilli, milli);
    }
}

static int32_t on_read_tilt_x(struct mRotationSource* src) {
    struct MgbaBridgeRotation* r = (struct MgbaBridgeRotation*) src;
    return (int32_t) atomic_load(&r->tiltX);
}

static int32_t on_read_tilt_y(struct mRotationSource* src) {
    struct MgbaBridgeRotation* r = (struct MgbaBridgeRotation*) src;
    return (int32_t) atomic_load(&r->tiltY);
}

static int32_t on_read_gyro_z(struct mRotationSource* src) {
    struct MgbaBridgeRotation* r = (struct MgbaBridgeRotation*) src;
    return (int32_t) atomic_load(&r->gyroZ);
}

static void on_sample_luminance(struct GBALuminanceSource* src) {
    struct MgbaBridgeLuminance* lum = (struct MgbaBridgeLuminance*) src;
    int level = atomic_load(&lum->level);
    if (level < 0) level = 0;
    if (level > 10) level = 10;
    int value = 0x16;
    if (level > 0) {
        value += GBA_LUX_LEVELS[level - 1];
    }
    if (value > 0xFF) value = 0xFF;
    lum->sampledValue = (uint8_t) (0xFF - value);
}

static uint8_t on_read_luminance(struct GBALuminanceSource* src) {
    struct MgbaBridgeLuminance* lum = (struct MgbaBridgeLuminance*) src;
    return lum->sampledValue;
}

static void apply_gb_palette_to_config(struct mCore* core, int paletteIndex) {
    const struct GBColorPreset* presets = NULL;
    size_t count = GBColorPresetList(&presets);
    if (!presets || paletteIndex < 0 || (size_t) paletteIndex >= count) return;
    char key[16];
    for (int i = 0; i < 12; ++i) {
        snprintf(key, sizeof(key), "gb.pal[%d]", i);
        mCoreConfigSetIntValue(&core->config, key, (int) presets[paletteIndex].colors[i]);
    }
}

static void apply_gb_config_to_core(MgbaBridge* bridge, struct mCore* core) {
    if (!bridge || !core || core->platform(core) != mPLATFORM_GB) return;
    if (bridge->gbModel[0] != '\0') {
        mCoreConfigSetValue(&core->config, "gb.model", bridge->gbModel);
        mCoreConfigSetValue(&core->config, "sgb.model", bridge->gbModel);
        mCoreConfigSetValue(&core->config, "cgb.model", bridge->gbModel);
        mCoreConfigSetValue(&core->config, "cgb.hybridModel", bridge->gbModel);
        mCoreConfigSetValue(&core->config, "cgb.sgbModel", bridge->gbModel);
    }
    mCoreConfigSetIntValue(&core->config, "sgb.borders", bridge->sgbBorders ? 1 : 0);
    if (bridge->gbPaletteIndex >= 0) {
        apply_gb_palette_to_config(core, bridge->gbPaletteIndex);
    }
    core->loadConfig(core, &core->config);
}

static bool detect_rtc(const MgbaBridge* bridge) {
    if (!bridge || !bridge->core || !bridge->loaded) return false;
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        const struct GBA* gba = (const struct GBA*) bridge->core->board;
        return gba && (gba->memory.hw.devices & HW_RTC) != 0;
    } else if (bridge->platform == MGBA_PLATFORM_GB) {
        const struct GB* gb = (const struct GB*) bridge->core->board;
        if (!gb) return false;
        return gb->memory.mbcType == GB_MBC3_RTC ||
               gb->memory.mbcType == GB_HuC3 ||
               gb->memory.mbcType == GB_TAMA5;
    }
    return false;
}

MgbaBridge* mgba_bridge_create(void) {
    ensure_logger_installed();
    MgbaBridge* bridge = (MgbaBridge*) calloc(1, sizeof(MgbaBridge));
    if (!bridge) return NULL;

    pthread_mutex_init(&bridge->videoMutex, NULL);
    bridge->workBuffer = (mColor*) calloc(MGBA_BRIDGE_MAX_WIDTH * MGBA_BRIDGE_MAX_HEIGHT, sizeof(mColor));
    bridge->frontBuffer = (uint32_t*) calloc(MGBA_BRIDGE_MAX_WIDTH * MGBA_BRIDGE_MAX_HEIGHT, sizeof(uint32_t));
    if (!bridge->workBuffer || !bridge->frontBuffer) {
        mgba_bridge_destroy(bridge);
        return NULL;
    }

    bridge->platform = MGBA_PLATFORM_NONE;
    bridge->sampleRate = MGBA_BRIDGE_AUDIO_RATE;
    bridge->pendingPatchFd = -1;
    bridge->patchApplied = false;
    bridge->gbModel[0] = '\0';
    bridge->gbPaletteIndex = -1;
    bridge->sgbBorders = true;

    mRumbleIntegratorInit(&bridge->rumble.d);
    bridge->rumble.d.setRumble = on_rumble_integrated;
    atomic_init(&bridge->rumble.strengthMilli, 0);

    bridge->rotation.d.sample = NULL;
    bridge->rotation.d.readTiltX = on_read_tilt_x;
    bridge->rotation.d.readTiltY = on_read_tilt_y;
    bridge->rotation.d.readGyroZ = on_read_gyro_z;
    atomic_init(&bridge->rotation.tiltX, 0);
    atomic_init(&bridge->rotation.tiltY, 0);
    atomic_init(&bridge->rotation.gyroZ, 0);

    bridge->luminance.d.sample = on_sample_luminance;
    bridge->luminance.d.readLuminance = on_read_luminance;
    atomic_init(&bridge->luminance.level, 5);
    on_sample_luminance(&bridge->luminance.d);

    mAudioBufferInit(&bridge->resampledBuffer, 8192, 2);
    mAudioResamplerInit(&bridge->resampler, mINTERPOLATOR_SINC);
    mAudioResamplerSetDestination(&bridge->resampler, &bridge->resampledBuffer, (double) bridge->sampleRate);
    bridge->audioInit = true;
    atomic_init(&bridge->saveDirtyFlag, false);
    return bridge;
}

void mgba_bridge_destroy(MgbaBridge* bridge) {
    if (!bridge) return;
    mgba_bridge_unload_rom(bridge);
    if (bridge->pendingPatchFd >= 0) {
        close(bridge->pendingPatchFd);
        bridge->pendingPatchFd = -1;
    }
    if (bridge->rewindInit) {
        mCoreRewindContextDeinit(&bridge->rewind);
        bridge->rewindInit = false;
    }
    if (bridge->audioInit) {
        mAudioResamplerDeinit(&bridge->resampler);
        mAudioBufferDeinit(&bridge->resampledBuffer);
        bridge->audioInit = false;
    }
    free(bridge->workBuffer);
    free(bridge->frontBuffer);
    pthread_mutex_destroy(&bridge->videoMutex);
    free(bridge);
}

static void close_pending_patch_fd(MgbaBridge* bridge) {
    if (bridge && bridge->pendingPatchFd >= 0) {
        close(bridge->pendingPatchFd);
        bridge->pendingPatchFd = -1;
    }
}

static bool load_rom_vf(
    MgbaBridge* bridge,
    struct VFile* romVf,
    const char* savePath,
    const char* biosPath,
    bool useBios,
    bool skipBios,
    int sampleRate
) {
    if (!bridge || !romVf) {
        if (romVf) romVf->close(romVf);
        close_pending_patch_fd(bridge);
        set_error(bridge, "Could not open ROM file");
        return false;
    }

    bridge->lastError[0] = '\0';
    bridge->sampleRate = sampleRate > 0 ? sampleRate : MGBA_BRIDGE_AUDIO_RATE;

    struct mCore* core = mCoreFindVF(romVf);
    if (!core) {
        romVf->close(romVf);
        close_pending_patch_fd(bridge);
        set_error(bridge, "Unsupported or corrupted ROM file");
        return false;
    }

    if (!core->init(core)) {
        romVf->close(romVf);
        core->deinit(core);
        close_pending_patch_fd(bridge);
        set_error(bridge, "Failed to initialize mGBA core");
        return false;
    }

    mCoreInitConfig(core, "android");

    // Live system wall-clock RTC (matches desktop mGBA default behavior).
    core->rtc.override = RTC_NO_OVERRIDE;

    struct mCoreOptions opts = {
        .useBios = useBios,
        .skipBios = skipBios,
        .logLevel = mLOG_WARN | mLOG_ERROR | mLOG_FATAL,
        .rewindEnable = false,
        .audioBuffers = 4096,
        .sampleRate = (unsigned) bridge->sampleRate,
        .volume = 0x100,
        .mute = false,
    };
    if (biosPath && biosPath[0] != '\0' && useBios) {
        opts.bios = strdup(biosPath);
    }
    mCoreConfigLoadDefaults(&core->config, &opts);
    // Match desktop mGBA's safe idle-loop detection for full accuracy and lower CPU usage.
    mCoreConfigSetDefaultValue(&core->config, "idleOptimization", "detect");
    // mCoreLoadForeignConfig maps config defaults into core->opts (volume, mute, BIOS flags, etc.)
    // before invoking core->loadConfig(). Calling core->loadConfig() directly leaves masterVolume=0!
    mCoreLoadForeignConfig(core, &core->config);
    if (opts.bios) {
        free(opts.bios);
    }
    core->setAudioBufferSize(core, 4096);

    // Explicitly attach valid GBA BIOS if requested and provided.
    enum mPlatform platform = core->platform(core);
    if (platform == mPLATFORM_GBA && useBios && biosPath && biosPath[0] != '\0') {
        struct VFile* biosVf = VFileOpen(biosPath, O_RDONLY);
        if (biosVf) {
            if (GBAIsBIOS(biosVf)) {
                if (!core->loadBIOS(core, biosVf, 0)) {
                    LOGW("loadBIOS returned false for %s", biosPath);
                    biosVf->close(biosVf);
                } else {
                    LOGI("Loaded GBA BIOS from %s (skipBios=%d)", biosPath, skipBios ? 1 : 0);
                }
            } else {
                LOGW("Provided BIOS file failed GBAIsBIOS check: %s", biosPath);
                biosVf->close(biosVf);
            }
        } else {
            LOGW("Failed to open GBA BIOS file: %s", biosPath);
        }
    }

    memset(bridge->workBuffer, 0, MGBA_BRIDGE_MAX_WIDTH * MGBA_BRIDGE_MAX_HEIGHT * sizeof(mColor));
    memset(bridge->frontBuffer, 0, MGBA_BRIDGE_MAX_WIDTH * MGBA_BRIDGE_MAX_HEIGHT * sizeof(uint32_t));
    core->setVideoBuffer(core, bridge->workBuffer, MGBA_BRIDGE_MAX_WIDTH);

    bridge->patchApplied = false;
    if (!core->loadROM(core, romVf)) {
        romVf->close(romVf);
        core->deinit(core);
        if (bridge->pendingPatchFd >= 0) {
            close(bridge->pendingPatchFd);
            bridge->pendingPatchFd = -1;
        }
        set_error(bridge, "Failed to load ROM into mGBA core");
        return false;
    }

    // Apply optional IPS/UPS/BPS soft patch in memory (never modifies the original ROM).
    if (bridge->pendingPatchFd >= 0) {
        int pfd = bridge->pendingPatchFd;
        bridge->pendingPatchFd = -1;
        struct VFile* patchVf = VFileFromFD(pfd);
        if (patchVf) {
            if (core->loadPatch(core, patchVf)) {
                bridge->patchApplied = true;
                LOGI("Soft-patch applied successfully from FD %d", pfd);
            } else {
                LOGW("core->loadPatch returned false for FD %d", pfd);
            }
            // _GBACoreLoadPatch / _GBCoreLoadPatch do not close patchVf.
            patchVf->close(patchVf);
        } else {
            close(pfd);
        }
    }

    // Attach writable .sav file (handles SRAM/Flash/EEPROM + RTC footer identically to desktop mGBA).
    bridge->hasSaveFile = false;
    bridge->savePath[0] = '\0';
    if (savePath && savePath[0] != '\0') {
        struct VFile* saveVf = VFileOpen(savePath, O_CREAT | O_RDWR);
        if (saveVf) {
            if (core->loadSave(core, saveVf)) {
                snprintf(bridge->savePath, sizeof(bridge->savePath), "%s", savePath);
                bridge->hasSaveFile = true;
            } else {
                LOGW("core->loadSave returned false for %s", savePath);
                saveVf->close(saveVf);
            }
        } else {
            LOGW("Could not open/create save file %s", savePath);
        }
    }

    memset(&bridge->callbacks, 0, sizeof(bridge->callbacks));
    bridge->callbacks.context = bridge;
    bridge->callbacks.savedataUpdated = on_savedata_updated;
    core->addCoreCallbacks(core, &bridge->callbacks);

    memset(&bridge->avStream, 0, sizeof(bridge->avStream));
    bridge->avStream.audioRateChanged = on_audio_rate_changed;
    bridge->avStream.videoDimensionsChanged = on_video_dimensions_changed;
    core->setAVStream(core, &bridge->avStream);

    // Attach cartridge peripherals (rumble, tilt/gyro, GBA solar sensor).
    mRumbleIntegratorReset(&bridge->rumble.d);
    atomic_store(&bridge->rumble.strengthMilli, 0);
    core->setPeripheral(core, mPERIPH_RUMBLE, &bridge->rumble.d.d);
    core->setPeripheral(core, mPERIPH_ROTATION, &bridge->rotation.d);
    if (platform == mPLATFORM_GBA) {
        on_sample_luminance(&bridge->luminance.d);
        core->setPeripheral(core, mPERIPH_GBA_LUMINANCE, &bridge->luminance.d);
    }

    // Apply GB/GBC model, palette, and SGB border config before reset.
    apply_gb_config_to_core(bridge, core);

    bridge->core = core;
    bridge->platform = (int) platform;
    bridge->loaded = true;
    atomic_store(&bridge->saveDirtyFlag, false);

    core->reset(core);
    unsigned w = 0, h = 0;
    core->currentVideoSize(core, &w, &h);
    bridge->width = w > 0 ? w : (platform == mPLATFORM_GBA ? 240 : 160);
    bridge->height = h > 0 ? h : (platform == mPLATFORM_GBA ? 160 : 144);
    configure_audio_rates(bridge);

    // Initialize diff-compressed rewind ring buffer (~20 s at 15 snapshots/sec).
    if (bridge->rewindInit) {
        mCoreRewindContextDeinit(&bridge->rewind);
        bridge->rewindInit = false;
    }
    memset(&bridge->rewind, 0, sizeof(bridge->rewind));
    mCoreRewindContextInit(&bridge->rewind, REWIND_MAX_ENTRIES, false);
    bridge->rewindInit = true;
    bridge->rewindFrameTick = 0;

    LOGI("ROM loaded: platform=%d %ux%u rtc=%d rumble=%d rot=%d solar=%d patch=%d vol=%d mute=%d save=%s",
         bridge->platform, bridge->width, bridge->height,
         detect_rtc(bridge) ? 1 : 0,
         mgba_bridge_has_rumble(bridge) ? 1 : 0,
         mgba_bridge_has_rotation(bridge) ? 1 : 0,
         mgba_bridge_has_solar(bridge) ? 1 : 0,
         bridge->patchApplied ? 1 : 0,
         core->opts.volume, core->opts.mute ? 1 : 0,
         bridge->hasSaveFile ? bridge->savePath : "(none)");
    return true;
}

bool mgba_bridge_load_rom(
    MgbaBridge* bridge,
    const char* romPath,
    const char* savePath,
    const char* biosPath,
    bool useBios,
    bool skipBios,
    int sampleRate
) {
    if (!bridge || !romPath || romPath[0] == '\0') {
        close_pending_patch_fd(bridge);
        set_error(bridge, "Invalid ROM path");
        return false;
    }
    mgba_bridge_unload_rom(bridge);
    struct VFile* romVf = VFileOpen(romPath, O_RDONLY);
    return load_rom_vf(bridge, romVf, savePath, biosPath, useBios, skipBios, sampleRate);
}

bool mgba_bridge_load_rom_fd(
    MgbaBridge* bridge,
    int romFd,
    const char* savePath,
    const char* biosPath,
    bool useBios,
    bool skipBios,
    int sampleRate
) {
    if (!bridge || romFd < 0) {
        if (romFd >= 0) close(romFd);
        close_pending_patch_fd(bridge);
        set_error(bridge, "Invalid ROM file descriptor");
        return false;
    }
    mgba_bridge_unload_rom(bridge);
    // VFileFromFD takes ownership of romFd and closes it on error or VFile->close().
    struct VFile* romVf = VFileFromFD(romFd);
    return load_rom_vf(bridge, romVf, savePath, biosPath, useBios, skipBios, sampleRate);
}

void mgba_bridge_unload_rom(MgbaBridge* bridge) {
    if (!bridge || !bridge->core) return;
    if (bridge->rewindInit) {
        mCoreRewindContextDeinit(&bridge->rewind);
        bridge->rewindInit = false;
    }
    bridge->rewindFrameTick = 0;
    bridge->core->setPeripheral(bridge->core, mPERIPH_RUMBLE, NULL);
    bridge->core->setPeripheral(bridge->core, mPERIPH_ROTATION, NULL);
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        bridge->core->setPeripheral(bridge->core, mPERIPH_GBA_LUMINANCE, NULL);
    }
    atomic_store(&bridge->rumble.strengthMilli, 0);
    bridge->core->setAVStream(bridge->core, NULL);
    if (bridge->audioInit) {
        mAudioResamplerSetSource(&bridge->resampler, NULL, 0, true);
        mAudioBufferClear(&bridge->resampledBuffer);
        bridge->lastSourceRate = 0;
    }
    if (bridge->loaded) {
        mgba_bridge_flush_save(bridge);
        bridge->core->unloadROM(bridge->core);
    }
    bridge->core->clearCoreCallbacks(bridge->core);
    mCoreConfigDeinit(&bridge->core->config);
    bridge->core->deinit(bridge->core);
    bridge->core = NULL;
    bridge->loaded = false;
    bridge->hasSaveFile = false;
    bridge->patchApplied = false;
    bridge->platform = MGBA_PLATFORM_NONE;
    bridge->width = 0;
    bridge->height = 0;
    bridge->savePath[0] = '\0';
}

bool mgba_bridge_is_loaded(const MgbaBridge* bridge) {
    return bridge && bridge->loaded && bridge->core != NULL;
}

void mgba_bridge_reset(MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return;
    apply_gb_config_to_core(bridge, bridge->core);
    bridge->core->reset(bridge->core);
    unsigned w = 0, h = 0;
    bridge->core->currentVideoSize(bridge->core, &w, &h);
    if (w > 0 && h > 0) {
        pthread_mutex_lock(&bridge->videoMutex);
        bridge->width = w;
        bridge->height = h;
        pthread_mutex_unlock(&bridge->videoMutex);
    }
    mRumbleIntegratorReset(&bridge->rumble.d);
    atomic_store(&bridge->rumble.strengthMilli, 0);
    if (bridge->rewindInit) {
        mCoreRewindContextDeinit(&bridge->rewind);
        memset(&bridge->rewind, 0, sizeof(bridge->rewind));
        mCoreRewindContextInit(&bridge->rewind, REWIND_MAX_ENTRIES, false);
        bridge->rewindFrameTick = 0;
    }
    configure_audio_rates(bridge);
}

void mgba_bridge_set_keys(MgbaBridge* bridge, uint32_t keys) {
    if (!mgba_bridge_is_loaded(bridge)) return;
    bridge->core->setKeys(bridge->core, keys);
}

void mgba_bridge_run_frame(MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return;
    bridge->core->runFrame(bridge->core);

    if (bridge->rumble.d.d.integrate) {
        int32_t cycles = bridge->core->frameCycles(bridge->core);
        if (cycles > 0) {
            bridge->rumble.d.d.integrate(&bridge->rumble.d.d, (uint32_t) cycles);
        }
    }

    unsigned h = bridge->height;
    pthread_mutex_lock(&bridge->videoMutex);
#ifdef COLOR_16_BIT
    unsigned w = bridge->width;
    for (unsigned y = 0; y < h; ++y) {
        const mColor* srcRow = bridge->workBuffer + (y * MGBA_BRIDGE_MAX_WIDTH);
        uint32_t* dstRow = bridge->frontBuffer + (y * MGBA_BRIDGE_MAX_WIDTH);
        for (unsigned x = 0; x < w; ++x) {
            mColor c = srcRow[x];
            uint32_t r = M_R8(c);
            uint32_t g = M_G8(c);
            uint32_t b = M_B8(c);
            dstRow[x] = 0xFF000000u | (b << 16) | (g << 8) | r;
        }
    }
#else
    // mGBA 32-bit mColor is XBGR8 (GL_RGBA byte order). Shader forces alpha=1.0;
    // copy_video_rgba forces alpha=0xFF for PNG thumbnails. Single memcpy is SIMD-fast.
    memcpy(bridge->frontBuffer, bridge->workBuffer, (size_t) h * MGBA_BRIDGE_MAX_WIDTH * sizeof(uint32_t));
#endif
    pthread_mutex_unlock(&bridge->videoMutex);
}

int mgba_bridge_read_audio(MgbaBridge* bridge, int16_t* outSamples, int maxFrames) {
    if (!mgba_bridge_is_loaded(bridge) || !bridge->audioInit || !outSamples || maxFrames <= 0) return 0;

    // Always match current hardware sample rate (e.g. GBA SOUNDBIAS 32768 -> 65536 Hz).
    unsigned srcRate = bridge->core->audioSampleRate(bridge->core);
    sync_audio_source_rate(bridge, srcRate);

    mAudioResamplerProcess(&bridge->resampler);
    size_t avail = mAudioBufferAvailable(&bridge->resampledBuffer);
    if (avail == 0) return 0;

    size_t toRead = avail < (size_t) maxFrames ? avail : (size_t) maxFrames;
    return (int) mAudioBufferRead(&bridge->resampledBuffer, outSamples, toRead);
}

void mgba_bridge_clear_audio(MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return;
    struct mAudioBuffer* src = bridge->core->getAudioBuffer(bridge->core);
    if (src) mAudioBufferClear(src);
    if (bridge->audioInit) mAudioBufferClear(&bridge->resampledBuffer);
}

bool mgba_bridge_flush_save(MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return false;

    bool flushed = false;
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        struct GBA* gba = (struct GBA*) bridge->core->board;
        if (gba && gba->memory.savedata.vf) {
            struct GBASavedata* sd = &gba->memory.savedata;
            if (sd->maskWriteback) {
                GBASavedataUnmask(sd);
            }
            if ((sd->mapMode & MAP_WRITE) && sd->data) {
                size_t size = GBASavedataSize(sd);
                if (size > 0 && sd->vf->sync(sd->vf, sd->data, size)) {
                    GBASavedataRTCWrite(sd);
                    sd->dirty = 0;
                    flushed = true;
                } else if (size == 0 && (gba->memory.hw.devices & HW_RTC)) {
                    GBASavedataRTCWrite(sd);
                    sd->dirty = 0;
                    flushed = true;
                }
            }
        }
    } else if (bridge->platform == MGBA_PLATFORM_GB) {
        struct GB* gb = (struct GB*) bridge->core->board;
        if (gb && gb->sramVf) {
            if (gb->sramMaskWriteback) {
                GBSavedataUnmask(gb);
            }
            if (gb->memory.mbcType == GB_MBC3_RTC) {
                GBMBCRTCWrite(gb);
            } else if (gb->memory.mbcType == GB_HuC3) {
                GBMBCHuC3Write(gb);
            } else if (gb->memory.mbcType == GB_TAMA5) {
                GBMBCTAMA5Write(gb);
            }
            if (gb->sramVf == gb->sramRealVf && gb->memory.sram && gb->sramSize > 0) {
                if (gb->sramVf->sync(gb->sramVf, gb->memory.sram, gb->sramSize)) {
                    gb->sramDirty = 0;
                    flushed = true;
                }
            } else if (gb->memory.mbcType == GB_MBC3_RTC ||
                       gb->memory.mbcType == GB_HuC3 ||
                       gb->memory.mbcType == GB_TAMA5) {
                gb->sramDirty = 0;
                flushed = true;
            }
        }
    }

    if (flushed) {
        atomic_store(&bridge->saveDirtyFlag, false);
        LOGI("Flushed battery save & RTC to %s", bridge->savePath);
    }
    return flushed;
}

bool mgba_bridge_consume_save_dirty(MgbaBridge* bridge) {
    if (!bridge) return false;
    return atomic_exchange(&bridge->saveDirtyFlag, false);
}

bool mgba_bridge_save_state(MgbaBridge* bridge, const char* statePath) {
    if (!mgba_bridge_is_loaded(bridge) || !statePath || statePath[0] == '\0') return false;
    struct VFile* vf = VFileOpen(statePath, O_CREAT | O_TRUNC | O_RDWR);
    if (!vf) {
        set_error(bridge, "Could not open save state file for writing");
        return false;
    }
    int flags = SAVESTATE_SAVEDATA | SAVESTATE_RTC | SAVESTATE_METADATA;
    bool ok = mCoreSaveStateNamed(bridge->core, vf, flags);
    vf->close(vf);
    if (!ok) {
        set_error(bridge, "Failed to serialize save state");
    }
    return ok;
}

bool mgba_bridge_load_state(MgbaBridge* bridge, const char* statePath) {
    if (!mgba_bridge_is_loaded(bridge) || !statePath || statePath[0] == '\0') return false;
    struct VFile* vf = VFileOpen(statePath, O_RDONLY);
    if (!vf) {
        set_error(bridge, "Save state file not found");
        return false;
    }
    int flags = SAVESTATE_RTC | SAVESTATE_SAVEDATA;
    bool ok = mCoreLoadStateNamed(bridge->core, vf, flags);
    vf->close(vf);
    if (ok) {
        configure_audio_rates(bridge);
    } else {
        set_error(bridge, "Failed to load save state");
    }
    return ok;
}

bool mgba_bridge_copy_video_rgba(MgbaBridge* bridge, uint32_t* dst, int* outWidth, int* outHeight) {
    if (!bridge || !dst || !bridge->loaded) return false;
    pthread_mutex_lock(&bridge->videoMutex);
    int w = (int) bridge->width;
    int h = (int) bridge->height;
    for (int y = 0; y < h; ++y) {
        const uint32_t* srcRow = bridge->frontBuffer + (y * MGBA_BRIDGE_MAX_WIDTH);
        uint32_t* dstRow = dst + (y * w);
        for (int x = 0; x < w; ++x) {
            dstRow[x] = srcRow[x] | 0xFF000000u;
        }
    }
    pthread_mutex_unlock(&bridge->videoMutex);
    if (outWidth) *outWidth = w;
    if (outHeight) *outHeight = h;
    return true;
}

const uint32_t* mgba_bridge_lock_video(MgbaBridge* bridge, int* outWidth, int* outHeight) {
    if (!bridge || !bridge->loaded) return NULL;
    pthread_mutex_lock(&bridge->videoMutex);
    if (outWidth) *outWidth = (int) bridge->width;
    if (outHeight) *outHeight = (int) bridge->height;
    return bridge->frontBuffer;
}

void mgba_bridge_unlock_video(MgbaBridge* bridge) {
    if (!bridge) return;
    pthread_mutex_unlock(&bridge->videoMutex);
}

int mgba_bridge_get_platform(const MgbaBridge* bridge) {
    return bridge ? bridge->platform : MGBA_PLATFORM_NONE;
}

int mgba_bridge_get_width(const MgbaBridge* bridge) {
    return bridge ? (int) bridge->width : 0;
}

int mgba_bridge_get_height(const MgbaBridge* bridge) {
    return bridge ? (int) bridge->height : 0;
}

double mgba_bridge_get_fps(const MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return 59.7275;
    int32_t freq = bridge->core->frequency(bridge->core);
    int32_t cycles = bridge->core->frameCycles(bridge->core);
    if (freq > 0 && cycles > 0) {
        return (double) freq / (double) cycles;
    }
    return 59.7275;
}

bool mgba_bridge_has_rtc(const MgbaBridge* bridge) {
    return detect_rtc(bridge);
}

bool mgba_bridge_get_game_title(const MgbaBridge* bridge, char* out, size_t outSize) {
    if (!mgba_bridge_is_loaded(bridge) || !out || outSize == 0) return false;
    struct mGameInfo info = {0};
    bridge->core->getGameInfo(bridge->core, &info);
    snprintf(out, outSize, "%s", info.title);
    return true;
}

bool mgba_bridge_get_game_code(const MgbaBridge* bridge, char* out, size_t outSize) {
    if (!mgba_bridge_is_loaded(bridge) || !out || outSize == 0) return false;
    struct mGameInfo info = {0};
    bridge->core->getGameInfo(bridge->core, &info);
    snprintf(out, outSize, "%s", info.code);
    return true;
}

const char* mgba_bridge_get_last_error(const MgbaBridge* bridge) {
    return bridge ? bridge->lastError : "Bridge is null";
}

void mgba_bridge_get_version(char* out, size_t outSize) {
    if (!out || outSize == 0) return;
    snprintf(out, outSize, "%s", projectVersion);
}

void mgba_bridge_set_pending_patch_fd(MgbaBridge* bridge, int patchFd) {
    if (!bridge) {
        if (patchFd >= 0) close(patchFd);
        return;
    }
    if (bridge->pendingPatchFd >= 0) {
        close(bridge->pendingPatchFd);
    }
    bridge->pendingPatchFd = patchFd;
}

bool mgba_bridge_was_patch_applied(const MgbaBridge* bridge) {
    return bridge && bridge->patchApplied;
}

void mgba_bridge_clear_cheats(MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge) || !bridge->core->cheatDevice) return;
    struct mCheatDevice* device = bridge->core->cheatDevice(bridge->core);
    if (device) {
        mCheatDeviceClear(device);
    }
}

bool mgba_bridge_add_cheat(MgbaBridge* bridge, const char* name, const char* code, int type, bool enabled) {
    if (!mgba_bridge_is_loaded(bridge) || !bridge->core->cheatDevice || !code) return false;
    struct mCheatDevice* device = bridge->core->cheatDevice(bridge->core);
    if (!device || !device->createSet) return false;

    int nativeType = 0;
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        switch (type) {
            case 1: nativeType = GBA_CHEAT_GAMESHARK; break;
            case 2: nativeType = GBA_CHEAT_PRO_ACTION_REPLAY; break;
            case 3: nativeType = GBA_CHEAT_CODEBREAKER; break;
            default: nativeType = GBA_CHEAT_AUTODETECT; break;
        }
    } else if (bridge->platform == MGBA_PLATFORM_GB) {
        switch (type) {
            case 1: nativeType = GB_CHEAT_GAMESHARK; break;
            case 4: nativeType = GB_CHEAT_GAME_GENIE; break;
            default: nativeType = GB_CHEAT_AUTODETECT; break;
        }
    } else {
        return false;
    }

    struct mCheatSet* set = device->createSet(device, (name && name[0]) ? name : "Cheat");
    if (!set) return false;
    set->enabled = enabled;

    char* copy = strdup(code);
    if (!copy) {
        if (set->deinit) set->deinit(set);
        free(set);
        return false;
    }

    bool anyAdded = false;
    char* saveptr = NULL;
    char* token = strtok_r(copy, "\n\r+;", &saveptr);
    while (token) {
        while (*token == ' ' || *token == '\t') ++token;
        size_t len = strlen(token);
        while (len > 0 && (token[len - 1] == ' ' || token[len - 1] == '\t')) {
            token[--len] = '\0';
        }
        if (len > 0) {
            if (mCheatAddLine(set, token, nativeType)) {
                anyAdded = true;
            }
        }
        token = strtok_r(NULL, "\n\r+;", &saveptr);
    }
    free(copy);

    if (!anyAdded) {
        if (set->deinit) set->deinit(set);
        free(set);
        return false;
    }

    mCheatAddSet(device, set);
    mCheatRefresh(device, set);
    return true;
}

bool mgba_bridge_has_rumble(const MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return false;
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        const struct GBA* gba = (const struct GBA*) bridge->core->board;
        return gba && (gba->memory.hw.devices & HW_RUMBLE) != 0;
    } else if (bridge->platform == MGBA_PLATFORM_GB) {
        const struct GB* gb = (const struct GB*) bridge->core->board;
        return gb && (gb->memory.mbcType == GB_MBC5_RUMBLE || gb->gbx.rumble);
    }
    return false;
}

bool mgba_bridge_has_rotation(const MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return false;
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        const struct GBA* gba = (const struct GBA*) bridge->core->board;
        return gba && (gba->memory.hw.devices & (HW_TILT | HW_GYRO)) != 0;
    } else if (bridge->platform == MGBA_PLATFORM_GB) {
        const struct GB* gb = (const struct GB*) bridge->core->board;
        return gb && gb->memory.mbcType == GB_MBC7;
    }
    return false;
}

bool mgba_bridge_has_solar(const MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge)) return false;
    if (bridge->platform == MGBA_PLATFORM_GBA) {
        const struct GBA* gba = (const struct GBA*) bridge->core->board;
        return gba && (gba->memory.hw.devices & HW_LIGHT_SENSOR) != 0;
    }
    return false;
}

float mgba_bridge_consume_rumble(MgbaBridge* bridge) {
    if (!bridge) return 0.0f;
    int milli = atomic_exchange(&bridge->rumble.strengthMilli, 0);
    return (float) milli / 1000.0f;
}

void mgba_bridge_set_rotation(MgbaBridge* bridge, int32_t tiltX, int32_t tiltY, int32_t gyroZ) {
    if (!bridge) return;
    atomic_store(&bridge->rotation.tiltX, tiltX);
    atomic_store(&bridge->rotation.tiltY, tiltY);
    atomic_store(&bridge->rotation.gyroZ, gyroZ);
}

void mgba_bridge_set_solar_level(MgbaBridge* bridge, int level) {
    if (!bridge) return;
    if (level < 0) level = 0;
    if (level > 10) level = 10;
    atomic_store(&bridge->luminance.level, level);
    on_sample_luminance(&bridge->luminance.d);
}

void mgba_bridge_set_gb_options(MgbaBridge* bridge, const char* model, int paletteIndex, bool sgbBorders) {
    if (!bridge) return;
    if (!model || strcasecmp(model, "AUTO") == 0) {
        bridge->gbModel[0] = '\0';
    } else {
        snprintf(bridge->gbModel, sizeof(bridge->gbModel), "%s", model);
    }
    bridge->gbPaletteIndex = paletteIndex;
    bridge->sgbBorders = sgbBorders;
    if (mgba_bridge_is_loaded(bridge) && bridge->platform == MGBA_PLATFORM_GB) {
        mgba_bridge_set_gb_palette(bridge, paletteIndex);
        mgba_bridge_set_sgb_borders(bridge, sgbBorders);
    }
}

void mgba_bridge_set_gb_palette(MgbaBridge* bridge, int paletteIndex) {
    if (!bridge) return;
    bridge->gbPaletteIndex = paletteIndex;
    if (!mgba_bridge_is_loaded(bridge) || bridge->platform != MGBA_PLATFORM_GB) return;
    if (paletteIndex >= 0) {
        apply_gb_palette_to_config(bridge->core, paletteIndex);
        bridge->core->reloadConfigOption(bridge->core, "gb.pal", &bridge->core->config);
    }
}

void mgba_bridge_set_sgb_borders(MgbaBridge* bridge, bool enabled) {
    if (!bridge) return;
    bridge->sgbBorders = enabled;
    if (!mgba_bridge_is_loaded(bridge) || bridge->platform != MGBA_PLATFORM_GB) return;
    mCoreConfigSetIntValue(&bridge->core->config, "sgb.borders", enabled ? 1 : 0);
    bridge->core->reloadConfigOption(bridge->core, "sgb.borders", &bridge->core->config);
    unsigned w = 0, h = 0;
    bridge->core->currentVideoSize(bridge->core, &w, &h);
    if (w > 0 && h > 0 && w <= MGBA_BRIDGE_MAX_WIDTH && h <= MGBA_BRIDGE_MAX_HEIGHT) {
        pthread_mutex_lock(&bridge->videoMutex);
        bridge->width = w;
        bridge->height = h;
        pthread_mutex_unlock(&bridge->videoMutex);
    }
}

int mgba_bridge_get_gb_palette_count(void) {
    const struct GBColorPreset* presets = NULL;
    return (int) GBColorPresetList(&presets);
}

bool mgba_bridge_get_gb_palette_name(int index, char* out, size_t outSize) {
    if (!out || outSize == 0) return false;
    const struct GBColorPreset* presets = NULL;
    size_t count = GBColorPresetList(&presets);
    if (!presets || index < 0 || (size_t) index >= count) return false;
    snprintf(out, outSize, "%s", presets[index].name);
    return true;
}

bool mgba_bridge_get_gb_palette_swatch(int index, uint32_t outColors[4]) {
    if (!outColors) return false;
    const struct GBColorPreset* presets = NULL;
    size_t count = GBColorPresetList(&presets);
    if (!presets || index < 0 || (size_t) index >= count) return false;
    for (int i = 0; i < 4; ++i) {
        outColors[i] = presets[index].colors[i] | 0xFF000000u;
    }
    return true;
}

void mgba_bridge_rewind_append(MgbaBridge* bridge) {
    if (!mgba_bridge_is_loaded(bridge) || !bridge->rewindInit) return;
    bridge->rewindFrameTick++;
    if (bridge->rewindFrameTick >= REWIND_FRAME_INTERVAL) {
        bridge->rewindFrameTick = 0;
        mCoreRewindAppend(&bridge->rewind, bridge->core);
    }
}

bool mgba_bridge_rewind_step(MgbaBridge* bridge, unsigned count) {
    if (!mgba_bridge_is_loaded(bridge) || !bridge->rewindInit) return false;
    if (!mCoreRewindRestore(&bridge->rewind, bridge->core, count)) return false;
    mgba_bridge_clear_audio(bridge);
    bridge->rewindFrameTick = 0;
    unsigned w = 0, h = 0;
    bridge->core->currentVideoSize(bridge->core, &w, &h);
    if (w > 0 && h > 0 && w <= MGBA_BRIDGE_MAX_WIDTH && h <= MGBA_BRIDGE_MAX_HEIGHT) {
        pthread_mutex_lock(&bridge->videoMutex);
        bridge->width = w;
        bridge->height = h;
        pthread_mutex_unlock(&bridge->videoMutex);
    }
    configure_audio_rates(bridge);
    return true;
}

int mgba_bridge_rewind_available(const MgbaBridge* bridge) {
    if (!bridge || !bridge->rewindInit) return 0;
    return (int) bridge->rewind.size;
}
