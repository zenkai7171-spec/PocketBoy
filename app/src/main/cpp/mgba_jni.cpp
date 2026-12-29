#include <jni.h>
#include <GLES2/gl2.h>
#include <stdint.h>
#include <string>

#include "mgba_bridge.h"
#include "oboe_audio.h"

struct NativeSession {
    static constexpr int kAudioScratchFrames = 4096;

    MgbaBridge* bridge = nullptr;
    OboeAudioOutput audio;
    int16_t audioScratch[kAudioScratchFrames * 2]{};
    int pendingAudioFrames = 0;

    NativeSession() : bridge(mgba_bridge_create()) {}
    ~NativeSession() {
        audio.close();
        if (bridge) {
            mgba_bridge_destroy(bridge);
            bridge = nullptr;
        }
    }
};

static NativeSession* fromSession(jlong handle) {
    return reinterpret_cast<NativeSession*>(handle);
}

static MgbaBridge* fromHandle(jlong handle) {
    NativeSession* s = fromSession(handle);
    return s ? s->bridge : nullptr;
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeCreate(JNIEnv*, jobject) {
    auto* session = new NativeSession();
    if (!session->bridge) {
        delete session;
        return 0L;
    }
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    delete fromSession(handle);
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeLoadRom(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring romPath,
    jstring savePath,
    jstring biosPath,
    jboolean useBios,
    jboolean skipBios,
    jint sampleRate
) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || !romPath) return JNI_FALSE;

    const char* romC = env->GetStringUTFChars(romPath, nullptr);
    const char* saveC = savePath ? env->GetStringUTFChars(savePath, nullptr) : nullptr;
    const char* biosC = biosPath ? env->GetStringUTFChars(biosPath, nullptr) : nullptr;

    bool ok = mgba_bridge_load_rom(
        bridge,
        romC,
        saveC,
        biosC,
        useBios == JNI_TRUE,
        skipBios == JNI_TRUE,
        static_cast<int>(sampleRate)
    );

    if (romC) env->ReleaseStringUTFChars(romPath, romC);
    if (saveC) env->ReleaseStringUTFChars(savePath, saveC);
    if (biosC) env->ReleaseStringUTFChars(biosPath, biosC);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeLoadRomFd(
    JNIEnv* env,
    jobject,
    jlong handle,
    jint romFd,
    jstring savePath,
    jstring biosPath,
    jboolean useBios,
    jboolean skipBios,
    jint sampleRate
) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || romFd < 0) return JNI_FALSE;

    const char* saveC = savePath ? env->GetStringUTFChars(savePath, nullptr) : nullptr;
    const char* biosC = biosPath ? env->GetStringUTFChars(biosPath, nullptr) : nullptr;

    bool ok = mgba_bridge_load_rom_fd(
        bridge,
        static_cast<int>(romFd),
        saveC,
        biosC,
        useBios == JNI_TRUE,
        skipBios == JNI_TRUE,
        static_cast<int>(sampleRate)
    );

    if (saveC) env->ReleaseStringUTFChars(savePath, saveC);
    if (biosC) env->ReleaseStringUTFChars(biosPath, biosC);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeUnloadRom(JNIEnv*, jobject, jlong handle) {
    NativeSession* session = fromSession(handle);
    if (!session) return;
    session->audio.pause();
    session->audio.clear();
    session->pendingAudioFrames = 0;
    mgba_bridge_unload_rom(session->bridge);
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeIsLoaded(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_is_loaded(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeReset(JNIEnv*, jobject, jlong handle) {
    NativeSession* session = fromSession(handle);
    if (!session) return;
    mgba_bridge_reset(session->bridge);
    session->audio.clear();
    session->pendingAudioFrames = 0;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetKeys(JNIEnv*, jobject, jlong handle, jint keys) {
    mgba_bridge_set_keys(fromHandle(handle), static_cast<uint32_t>(keys));
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeRunFrame(JNIEnv*, jobject, jlong handle) {
    mgba_bridge_run_frame(fromHandle(handle));
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeReadAudio(
    JNIEnv* env,
    jobject,
    jlong handle,
    jshortArray outSamples,
    jint maxFrames
) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || !outSamples || maxFrames <= 0) return 0;
    jsize len = env->GetArrayLength(outSamples);
    if (len < maxFrames * 2) return 0;

    jshort* ptr = static_cast<jshort*>(env->GetPrimitiveArrayCritical(outSamples, nullptr));
    if (!ptr) return 0;
    int read = mgba_bridge_read_audio(bridge, reinterpret_cast<int16_t*>(ptr), static_cast<int>(maxFrames));
    env->ReleasePrimitiveArrayCritical(outSamples, ptr, 0);
    return static_cast<jint>(read);
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeClearAudio(JNIEnv*, jobject, jlong handle) {
    NativeSession* session = fromSession(handle);
    if (!session) return;
    mgba_bridge_clear_audio(session->bridge);
    session->audio.clear();
    session->pendingAudioFrames = 0;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeStartAudio(JNIEnv*, jobject, jlong handle) {
    NativeSession* session = fromSession(handle);
    if (!session) return JNI_FALSE;
    return session->audio.start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativePauseAudio(JNIEnv*, jobject, jlong handle) {
    NativeSession* session = fromSession(handle);
    if (!session) return;
    session->audio.pause();
    session->pendingAudioFrames = 0;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetAudioMuted(JNIEnv*, jobject, jlong handle, jboolean muted) {
    NativeSession* session = fromSession(handle);
    if (!session) return;
    session->audio.setMuted(muted == JNI_TRUE);
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeProduceAudio(JNIEnv*, jobject, jlong handle, jboolean mute) {
    NativeSession* session = fromSession(handle);
    if (!session || !session->bridge) return 0;
    if (mute == JNI_TRUE) {
        mgba_bridge_clear_audio(session->bridge);
        session->pendingAudioFrames = 0;
        return 0;
    }
    int frames = mgba_bridge_read_audio(
        session->bridge,
        session->audioScratch,
        NativeSession::kAudioScratchFrames
    );
    session->pendingAudioFrames = frames > 0 ? frames : 0;
    return static_cast<jint>(session->pendingAudioFrames);
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeFlushAudioToOboe(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean blocking
) {
    NativeSession* session = fromSession(handle);
    if (!session) return JNI_FALSE;
    const int frames = session->pendingAudioFrames;
    session->pendingAudioFrames = 0;
    return session->audio.writeFrames(session->audioScratch, frames, blocking == JNI_TRUE)
        ? JNI_TRUE
        : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeFlushSave(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_flush_save(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeConsumeSaveDirty(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_consume_save_dirty(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSaveState(JNIEnv* env, jobject, jlong handle, jstring path) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || !path) return JNI_FALSE;
    const char* pathC = env->GetStringUTFChars(path, nullptr);
    bool ok = mgba_bridge_save_state(bridge, pathC);
    env->ReleaseStringUTFChars(path, pathC);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeLoadState(JNIEnv* env, jobject, jlong handle, jstring path) {
    NativeSession* session = fromSession(handle);
    if (!session || !session->bridge || !path) return JNI_FALSE;
    const char* pathC = env->GetStringUTFChars(path, nullptr);
    bool ok = mgba_bridge_load_state(session->bridge, pathC);
    env->ReleaseStringUTFChars(path, pathC);
    if (ok) {
        session->audio.clear();
        session->pendingAudioFrames = 0;
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeUploadTexture(JNIEnv*, jobject, jlong handle, jint textureId) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || textureId == 0) return JNI_FALSE;

    int w = 0, h = 0;
    const uint32_t* pixels = mgba_bridge_lock_video(bridge, &w, &h);
    if (!pixels || w <= 0 || h <= 0) {
        if (pixels) mgba_bridge_unlock_video(bridge);
        return JNI_FALSE;
    }

    glBindTexture(GL_TEXTURE_2D, static_cast<GLuint>(textureId));
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    // Row stride is MGBA_BRIDGE_MAX_WIDTH (256). We allocate a 256x256 texture in Java
    // and sample only [0..w/256, 0..h/256], so a single glTexSubImage2D uploads directly!
    glTexSubImage2D(
        GL_TEXTURE_2D,
        0,
        0,
        0,
        MGBA_BRIDGE_MAX_WIDTH,
        h,
        GL_RGBA,
        GL_UNSIGNED_BYTE,
        pixels
    );

    mgba_bridge_unlock_video(bridge);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeCopyFrameRgba(JNIEnv* env, jobject, jlong handle, jintArray outPixels) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || !outPixels) return JNI_FALSE;
    int w = mgba_bridge_get_width(bridge);
    int h = mgba_bridge_get_height(bridge);
    if (w <= 0 || h <= 0 || env->GetArrayLength(outPixels) < w * h) return JNI_FALSE;

    jint* ptr = env->GetIntArrayElements(outPixels, nullptr);
    if (!ptr) return JNI_FALSE;
    bool ok = mgba_bridge_copy_video_rgba(bridge, reinterpret_cast<uint32_t*>(ptr), nullptr, nullptr);
    env->ReleaseIntArrayElements(outPixels, ptr, 0);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetPlatform(JNIEnv*, jobject, jlong handle) {
    return static_cast<jint>(mgba_bridge_get_platform(fromHandle(handle)));
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetWidth(JNIEnv*, jobject, jlong handle) {
    return static_cast<jint>(mgba_bridge_get_width(fromHandle(handle)));
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetHeight(JNIEnv*, jobject, jlong handle) {
    return static_cast<jint>(mgba_bridge_get_height(fromHandle(handle)));
}

JNIEXPORT jdouble JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetFps(JNIEnv*, jobject, jlong handle) {
    return static_cast<jdouble>(mgba_bridge_get_fps(fromHandle(handle)));
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeHasRtc(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_has_rtc(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetGameTitle(JNIEnv* env, jobject, jlong handle) {
    char buf[64] = {0};
    mgba_bridge_get_game_title(fromHandle(handle), buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

JNIEXPORT jstring JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetGameCode(JNIEnv* env, jobject, jlong handle) {
    char buf[32] = {0};
    mgba_bridge_get_game_code(fromHandle(handle), buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

JNIEXPORT jstring JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetLastError(JNIEnv* env, jobject, jlong handle) {
    const char* err = mgba_bridge_get_last_error(fromHandle(handle));
    return env->NewStringUTF(err ? err : "");
}

JNIEXPORT jstring JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetVersion(JNIEnv* env, jobject) {
    char buf[64] = {0};
    mgba_bridge_get_version(buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetPendingPatchFd(JNIEnv*, jobject, jlong handle, jint patchFd) {
    mgba_bridge_set_pending_patch_fd(fromHandle(handle), static_cast<int>(patchFd));
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeWasPatchApplied(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_was_patch_applied(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeClearCheats(JNIEnv*, jobject, jlong handle) {
    mgba_bridge_clear_cheats(fromHandle(handle));
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeAddCheat(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring name,
    jstring code,
    jint type,
    jboolean enabled
) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || !code) return JNI_FALSE;
    const char* nameC = name ? env->GetStringUTFChars(name, nullptr) : nullptr;
    const char* codeC = env->GetStringUTFChars(code, nullptr);
    bool ok = mgba_bridge_add_cheat(bridge, nameC, codeC, static_cast<int>(type), enabled == JNI_TRUE);
    if (nameC) env->ReleaseStringUTFChars(name, nameC);
    if (codeC) env->ReleaseStringUTFChars(code, codeC);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeHasRumble(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_has_rumble(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeHasRotation(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_has_rotation(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeHasSolar(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_has_solar(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloat JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeConsumeRumble(JNIEnv*, jobject, jlong handle) {
    return static_cast<jfloat>(mgba_bridge_consume_rumble(fromHandle(handle)));
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetRotation(
    JNIEnv*,
    jobject,
    jlong handle,
    jint tiltX,
    jint tiltY,
    jint gyroZ
) {
    mgba_bridge_set_rotation(
        fromHandle(handle),
        static_cast<int32_t>(tiltX),
        static_cast<int32_t>(tiltY),
        static_cast<int32_t>(gyroZ)
    );
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetSolarLevel(JNIEnv*, jobject, jlong handle, jint level) {
    mgba_bridge_set_solar_level(fromHandle(handle), static_cast<int>(level));
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetGbOptions(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring model,
    jint paletteIndex,
    jboolean sgbBorders
) {
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge) return;
    const char* modelC = model ? env->GetStringUTFChars(model, nullptr) : nullptr;
    mgba_bridge_set_gb_options(bridge, modelC, static_cast<int>(paletteIndex), sgbBorders == JNI_TRUE);
    if (modelC) env->ReleaseStringUTFChars(model, modelC);
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetGbPalette(JNIEnv*, jobject, jlong handle, jint paletteIndex) {
    mgba_bridge_set_gb_palette(fromHandle(handle), static_cast<int>(paletteIndex));
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeSetSgbBorders(JNIEnv*, jobject, jlong handle, jboolean enabled) {
    mgba_bridge_set_sgb_borders(fromHandle(handle), enabled == JNI_TRUE);
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetGbPaletteCount(JNIEnv*, jobject) {
    return static_cast<jint>(mgba_bridge_get_gb_palette_count());
}

JNIEXPORT jstring JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetGbPaletteName(JNIEnv* env, jobject, jint index) {
    char buf[64] = {0};
    if (!mgba_bridge_get_gb_palette_name(static_cast<int>(index), buf, sizeof(buf))) {
        return env->NewStringUTF("");
    }
    return env->NewStringUTF(buf);
}

JNIEXPORT jintArray JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeGetGbPaletteSwatch(JNIEnv* env, jobject, jint index) {
    uint32_t colors[4] = {0};
    if (!mgba_bridge_get_gb_palette_swatch(static_cast<int>(index), colors)) {
        return nullptr;
    }
    jintArray out = env->NewIntArray(4);
    if (!out) return nullptr;
    jint tmp[4];
    for (int i = 0; i < 4; ++i) tmp[i] = static_cast<jint>(colors[i]);
    env->SetIntArrayRegion(out, 0, 4, tmp);
    return out;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeRewindAppend(JNIEnv*, jobject, jlong handle) {
    mgba_bridge_rewind_append(fromHandle(handle));
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeRewindStep(JNIEnv*, jobject, jlong handle, jint count) {
    if (count <= 0) return JNI_FALSE;
    return mgba_bridge_rewind_step(fromHandle(handle), static_cast<unsigned>(count)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeRewindAvailable(JNIEnv*, jobject, jlong handle) {
    return static_cast<jint>(mgba_bridge_rewind_available(fromHandle(handle)));
}

} // extern "C"
