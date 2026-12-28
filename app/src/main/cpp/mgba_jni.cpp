#include <jni.h>
#include <GLES2/gl2.h>
#include <stdint.h>
#include <string>

#include "mgba_bridge.h"

static MgbaBridge* fromHandle(jlong handle) {
    return reinterpret_cast<MgbaBridge*>(handle);
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeCreate(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(mgba_bridge_create());
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    mgba_bridge_destroy(fromHandle(handle));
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
    mgba_bridge_unload_rom(fromHandle(handle));
}

JNIEXPORT jboolean JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeIsLoaded(JNIEnv*, jobject, jlong handle) {
    return mgba_bridge_is_loaded(fromHandle(handle)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mgba_android_emu_MgbaNative_nativeReset(JNIEnv*, jobject, jlong handle) {
    mgba_bridge_reset(fromHandle(handle));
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
    mgba_bridge_clear_audio(fromHandle(handle));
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
    MgbaBridge* bridge = fromHandle(handle);
    if (!bridge || !path) return JNI_FALSE;
    const char* pathC = env->GetStringUTFChars(path, nullptr);
    bool ok = mgba_bridge_load_state(bridge, pathC);
    env->ReleaseStringUTFChars(path, pathC);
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

} // extern "C"
