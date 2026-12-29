package com.mgba.android.emu

object MgbaKeys {
    const val A      = 1 shl 0
    const val B      = 1 shl 1
    const val SELECT = 1 shl 2
    const val START  = 1 shl 3
    const val RIGHT  = 1 shl 4
    const val LEFT   = 1 shl 5
    const val UP     = 1 shl 6
    const val DOWN   = 1 shl 7
    const val R      = 1 shl 8
    const val L      = 1 shl 9
}

class MgbaNative {
    private var handle: Long = 0L

    init {
        System.loadLibrary("mgba_android")
    }

    fun ensureCreated() {
        if (handle == 0L) {
            handle = nativeCreate()
        }
    }

    fun destroy() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    fun loadRom(
        romPath: String,
        savePath: String?,
        biosPath: String?,
        useBios: Boolean,
        skipBios: Boolean,
        sampleRate: Int,
    ): Boolean {
        ensureCreated()
        return nativeLoadRom(handle, romPath, savePath, biosPath, useBios, skipBios, sampleRate)
    }

    fun loadRomFd(
        romFd: Int,
        savePath: String?,
        biosPath: String?,
        useBios: Boolean,
        skipBios: Boolean,
        sampleRate: Int,
    ): Boolean {
        ensureCreated()
        return nativeLoadRomFd(handle, romFd, savePath, biosPath, useBios, skipBios, sampleRate)
    }

    fun unloadRom() {
        if (handle != 0L) nativeUnloadRom(handle)
    }

    fun isLoaded(): Boolean = handle != 0L && nativeIsLoaded(handle)
    fun reset() { if (handle != 0L) nativeReset(handle) }
    fun setKeys(keys: Int) { if (handle != 0L) nativeSetKeys(handle, keys) }
    fun runFrame() { if (handle != 0L) nativeRunFrame(handle) }
    fun readAudio(outSamples: ShortArray, maxFrames: Int): Int =
        if (handle != 0L) nativeReadAudio(handle, outSamples, maxFrames) else 0
    fun clearAudio() { if (handle != 0L) nativeClearAudio(handle) }
    fun startAudio(): Boolean = handle != 0L && nativeStartAudio(handle)
    fun pauseAudio() { if (handle != 0L) nativePauseAudio(handle) }
    fun setAudioMuted(muted: Boolean) { if (handle != 0L) nativeSetAudioMuted(handle, muted) }
    fun produceAudio(mute: Boolean): Int = if (handle != 0L) nativeProduceAudio(handle, mute) else 0
    fun flushAudioToOboe(blocking: Boolean): Boolean =
        handle != 0L && nativeFlushAudioToOboe(handle, blocking)
    fun flushSave(): Boolean = handle != 0L && nativeFlushSave(handle)
    fun consumeSaveDirty(): Boolean = handle != 0L && nativeConsumeSaveDirty(handle)
    fun saveState(path: String): Boolean = handle != 0L && nativeSaveState(handle, path)
    fun loadState(path: String): Boolean = handle != 0L && nativeLoadState(handle, path)
    fun uploadTexture(textureId: Int): Boolean = handle != 0L && nativeUploadTexture(handle, textureId)
    fun copyFrameRgba(outPixels: IntArray): Boolean = handle != 0L && nativeCopyFrameRgba(handle, outPixels)
    fun getPlatform(): Int = if (handle != 0L) nativeGetPlatform(handle) else PLATFORM_NONE
    fun getWidth(): Int = if (handle != 0L) nativeGetWidth(handle) else 0
    fun getHeight(): Int = if (handle != 0L) nativeGetHeight(handle) else 0
    fun getFps(): Double = if (handle != 0L) nativeGetFps(handle) else 59.7275
    fun hasRtc(): Boolean = handle != 0L && nativeHasRtc(handle)
    fun getGameTitle(): String = if (handle != 0L) nativeGetGameTitle(handle) else ""
    fun getGameCode(): String = if (handle != 0L) nativeGetGameCode(handle) else ""
    fun getLastError(): String = if (handle != 0L) nativeGetLastError(handle) else "Not initialized"
    fun getVersion(): String = nativeGetVersion()

    fun setPendingPatchFd(patchFd: Int) { if (handle != 0L) nativeSetPendingPatchFd(handle, patchFd) }
    fun wasPatchApplied(): Boolean = handle != 0L && nativeWasPatchApplied(handle)

    fun clearCheats() { if (handle != 0L) nativeClearCheats(handle) }
    fun addCheat(name: String, code: String, type: Int, enabled: Boolean): Boolean =
        handle != 0L && nativeAddCheat(handle, name, code, type, enabled)

    fun hasRumble(): Boolean = handle != 0L && nativeHasRumble(handle)
    fun hasRotation(): Boolean = handle != 0L && nativeHasRotation(handle)
    fun hasSolar(): Boolean = handle != 0L && nativeHasSolar(handle)
    fun consumeRumble(): Float = if (handle != 0L) nativeConsumeRumble(handle) else 0f
    fun setRotation(tiltX: Int, tiltY: Int, gyroZ: Int) {
        if (handle != 0L) nativeSetRotation(handle, tiltX, tiltY, gyroZ)
    }
    fun setSolarLevel(level: Int) { if (handle != 0L) nativeSetSolarLevel(handle, level) }

    fun setGbOptions(model: String, paletteIndex: Int, sgbBorders: Boolean) {
        if (handle != 0L) nativeSetGbOptions(handle, model, paletteIndex, sgbBorders)
    }
    fun setGbPalette(paletteIndex: Int) { if (handle != 0L) nativeSetGbPalette(handle, paletteIndex) }
    fun setSgbBorders(enabled: Boolean) { if (handle != 0L) nativeSetSgbBorders(handle, enabled) }
    fun getGbPaletteCount(): Int = nativeGetGbPaletteCount()
    fun getGbPaletteName(index: Int): String = nativeGetGbPaletteName(index)
    fun getGbPaletteSwatch(index: Int): IntArray? = nativeGetGbPaletteSwatch(index)

    fun rewindAppend() { if (handle != 0L) nativeRewindAppend(handle) }
    fun rewindStep(count: Int): Boolean = handle != 0L && nativeRewindStep(handle, count)
    fun rewindAvailable(): Int = if (handle != 0L) nativeRewindAvailable(handle) else 0

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeLoadRom(
        handle: Long,
        romPath: String,
        savePath: String?,
        biosPath: String?,
        useBios: Boolean,
        skipBios: Boolean,
        sampleRate: Int,
    ): Boolean
    private external fun nativeLoadRomFd(
        handle: Long,
        romFd: Int,
        savePath: String?,
        biosPath: String?,
        useBios: Boolean,
        skipBios: Boolean,
        sampleRate: Int,
    ): Boolean
    private external fun nativeUnloadRom(handle: Long)
    private external fun nativeIsLoaded(handle: Long): Boolean
    private external fun nativeReset(handle: Long)
    private external fun nativeSetKeys(handle: Long, keys: Int)
    private external fun nativeRunFrame(handle: Long)
    private external fun nativeReadAudio(handle: Long, outSamples: ShortArray, maxFrames: Int): Int
    private external fun nativeClearAudio(handle: Long)
    private external fun nativeStartAudio(handle: Long): Boolean
    private external fun nativePauseAudio(handle: Long)
    private external fun nativeSetAudioMuted(handle: Long, muted: Boolean)
    private external fun nativeProduceAudio(handle: Long, mute: Boolean): Int
    private external fun nativeFlushAudioToOboe(handle: Long, blocking: Boolean): Boolean
    private external fun nativeFlushSave(handle: Long): Boolean
    private external fun nativeConsumeSaveDirty(handle: Long): Boolean
    private external fun nativeSaveState(handle: Long, path: String): Boolean
    private external fun nativeLoadState(handle: Long, path: String): Boolean
    private external fun nativeUploadTexture(handle: Long, textureId: Int): Boolean
    private external fun nativeCopyFrameRgba(handle: Long, outPixels: IntArray): Boolean
    private external fun nativeGetPlatform(handle: Long): Int
    private external fun nativeGetWidth(handle: Long): Int
    private external fun nativeGetHeight(handle: Long): Int
    private external fun nativeGetFps(handle: Long): Double
    private external fun nativeHasRtc(handle: Long): Boolean
    private external fun nativeGetGameTitle(handle: Long): String
    private external fun nativeGetGameCode(handle: Long): String
    private external fun nativeGetLastError(handle: Long): String
    private external fun nativeGetVersion(): String
    private external fun nativeSetPendingPatchFd(handle: Long, patchFd: Int)
    private external fun nativeWasPatchApplied(handle: Long): Boolean
    private external fun nativeClearCheats(handle: Long)
    private external fun nativeAddCheat(handle: Long, name: String, code: String, type: Int, enabled: Boolean): Boolean
    private external fun nativeHasRumble(handle: Long): Boolean
    private external fun nativeHasRotation(handle: Long): Boolean
    private external fun nativeHasSolar(handle: Long): Boolean
    private external fun nativeConsumeRumble(handle: Long): Float
    private external fun nativeSetRotation(handle: Long, tiltX: Int, tiltY: Int, gyroZ: Int)
    private external fun nativeSetSolarLevel(handle: Long, level: Int)
    private external fun nativeSetGbOptions(handle: Long, model: String, paletteIndex: Int, sgbBorders: Boolean)
    private external fun nativeSetGbPalette(handle: Long, paletteIndex: Int)
    private external fun nativeSetSgbBorders(handle: Long, enabled: Boolean)
    private external fun nativeGetGbPaletteCount(): Int
    private external fun nativeGetGbPaletteName(index: Int): String
    private external fun nativeGetGbPaletteSwatch(index: Int): IntArray?
    private external fun nativeRewindAppend(handle: Long)
    private external fun nativeRewindStep(handle: Long, count: Int): Boolean
    private external fun nativeRewindAvailable(handle: Long): Int

    companion object {
        const val PLATFORM_NONE = -1
        const val PLATFORM_GBA = 0
        const val PLATFORM_GB = 1
        const val MAX_TEX_SIZE = 256
    }
}
