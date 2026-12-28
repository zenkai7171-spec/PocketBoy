package com.mgba.android.emu

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import com.mgba.android.data.AppSettings
import com.mgba.android.data.BiosManager
import com.mgba.android.data.RomEntry
import com.mgba.android.data.RomLibrary
import com.mgba.android.data.SaveStateManager
import com.mgba.android.data.SaveStateSlot
import com.mgba.android.data.SaveSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

data class EmulationStatus(
    val isLoaded: Boolean = false,
    val isPaused: Boolean = false,
    val isFastForward: Boolean = false,
    val rom: RomEntry? = null,
    val gameTitle: String = "",
    val gameCode: String = "",
    val width: Int = 240,
    val height: Int = 160,
    val platform: Int = MgbaNative.PLATFORM_GBA,
    val hasRtc: Boolean = false,
    val fpsEstimate: Double = 0.0,
    val statusBanner: String? = null,
    val lastSyncMessage: String? = null,
    val error: String? = null,
)

class EmulationEngine(
    private val settings: AppSettings,
    private val romLibrary: RomLibrary,
    private val biosManager: BiosManager,
    private val saveSyncManager: SaveSyncManager,
    val saveStateManager: SaveStateManager,
) {
    val native = MgbaNative()

    private val coreLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(EmulationStatus())
    val status: StateFlow<EmulationStatus> = _status.asStateFlow()

    private val _frameCounter = MutableStateFlow(0L)
    val frameCounter: StateFlow<Long> = _frameCounter.asStateFlow()

    private val keysMask = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private val fastForwardToggle = AtomicBoolean(false)
    private val fastForwardHold = AtomicBoolean(false)

    private var emuThread: Thread? = null
    private var audioTrack: AudioTrack? = null
    private var debouncedSyncJob: Job? = null
    private var bannerClearJob: Job? = null

    @Volatile
    private var frameListener: (() -> Unit)? = null

    fun setFrameListener(listener: (() -> Unit)?) {
        frameListener = listener
    }

    fun getCoreVersion(): String = runCatching { native.getVersion() }.getOrDefault("0.11.0")

    suspend fun loadRom(entry: RomEntry): Boolean = withContext(Dispatchers.IO) {
        unloadRom()

        // Pull newer .sav from SAF sync folder if configured (with automatic local backup).
        val syncResult = saveSyncManager.prepareSaveBeforeLaunch(entry.baseName)
        val saveFile = saveSyncManager.localSaveFile(entry.baseName)
        val s = settings.state.value
        val biosPath = if (s.useBios) biosManager.getActiveBiosPath() else null

        val ok = if (entry.isZip) {
            val cached = romLibrary.extractZipToCache(entry)
            if (cached == null) {
                _status.value = EmulationStatus(error = "No .gba, .gb, or .gbc ROM found in zip.")
                return@withContext false
            }
            synchronized(coreLock) {
                native.loadRom(
                    romPath = cached.absolutePath,
                    savePath = saveFile.absolutePath,
                    biosPath = biosPath,
                    useBios = s.useBios && biosPath != null,
                    skipBios = s.skipBios,
                    sampleRate = SAMPLE_RATE,
                )
            }
        } else {
            val fd = romLibrary.openRomFd(entry)
            if (fd < 0) {
                _status.value = EmulationStatus(error = "Could not open ROM from storage folder. Try re-selecting the folder.")
                return@withContext false
            }
            synchronized(coreLock) {
                native.loadRomFd(
                    romFd = fd,
                    savePath = saveFile.absolutePath,
                    biosPath = biosPath,
                    useBios = s.useBios && biosPath != null,
                    skipBios = s.skipBios,
                    sampleRate = SAMPLE_RATE,
                )
            }
        }

        if (!ok) {
            val err = synchronized(coreLock) { native.getLastError() }
            romLibrary.cleanCachedRom()
            _status.value = EmulationStatus(error = err)
            return@withContext false
        }

        val width = synchronized(coreLock) { native.getWidth() }
        val height = synchronized(coreLock) { native.getHeight() }
        val platform = synchronized(coreLock) { native.getPlatform() }
        val hasRtc = synchronized(coreLock) { native.hasRtc() }
        val title = synchronized(coreLock) { native.getGameTitle() }
        val code = synchronized(coreLock) { native.getGameCode() }
        val detectedPlat = when {
            platform == MgbaNative.PLATFORM_GBA -> com.mgba.android.data.RomPlatform.GBA
            entry.platform == com.mgba.android.data.RomPlatform.GBC -> com.mgba.android.data.RomPlatform.GBC
            entry.platform == com.mgba.android.data.RomPlatform.GB -> com.mgba.android.data.RomPlatform.GB
            else -> com.mgba.android.data.RomPlatform.GBC
        }

        romLibrary.markPlayed(entry.id, hasRtc = hasRtc, detectedPlatform = detectedPlat)
        fastForwardToggle.set(false)
        fastForwardHold.set(false)
        keysMask.set(0)

        _status.value = EmulationStatus(
            isLoaded = true,
            isPaused = false,
            isFastForward = false,
            rom = entry.copy(hasRtc = hasRtc, platform = detectedPlat),
            gameTitle = title,
            gameCode = code,
            width = width,
            height = height,
            platform = platform,
            hasRtc = hasRtc,
            lastSyncMessage = syncResult.message,
        )
        if (syncResult.changed) {
            showBanner(syncResult.message)
        }
        startLoop()
        true
    }

    fun startLoop() {
        if (!_status.value.isLoaded || running.getAndSet(true)) return
        _status.value = _status.value.copy(isPaused = false)

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            runEmulationLoop()
        }, "mGBA-EmuThread")
        emuThread = thread
        thread.start()
    }

    fun pauseLoop(flushAndSync: Boolean = true) {
        val wasRunning = running.getAndSet(false)
        val thread = emuThread
        emuThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(600) }
        }
        releaseAudio()
        if (_status.value.isLoaded) {
            _status.value = _status.value.copy(isPaused = true)
            if (flushAndSync) {
                flushAndSyncNow(async = true)
            }
        }
    }

    /**
     * Synchronously flushes battery savedata + RTC to the local .sav file,
     * then optionally pushes to the SAF sync folder. Safe to call from Activity.onPause().
     */
    fun flushAndSyncNow(async: Boolean = false) {
        val rom = _status.value.rom ?: return
        synchronized(coreLock) {
            if (native.isLoaded()) {
                native.flushSave()
            }
        }
        if (!settings.state.value.autoSyncOnPause) return
        if (async) {
            scope.launch {
                val res = saveSyncManager.pushSaveToSyncFolder(rom.baseName)
                _status.value = _status.value.copy(lastSyncMessage = res.message)
            }
        } else {
            val res = saveSyncManager.pushSaveToSyncFolder(rom.baseName)
            _status.value = _status.value.copy(lastSyncMessage = res.message)
        }
    }

    fun unloadRom() {
        pauseLoop(flushAndSync = false)
        val rom = _status.value.rom
        synchronized(coreLock) {
            if (native.isLoaded()) {
                native.flushSave()
                native.unloadRom()
            }
        }
        romLibrary.cleanCachedRom()
        if (rom != null) {
            scope.launch {
                saveSyncManager.pushSaveToSyncFolder(rom.baseName)
            }
        }
        keysMask.set(0)
        fastForwardToggle.set(false)
        fastForwardHold.set(false)
        _status.value = EmulationStatus()
    }

    fun destroy() {
        unloadRom()
        synchronized(coreLock) { native.destroy() }
        scope.cancel()
    }

    fun setKeys(mask: Int) {
        keysMask.set(mask)
    }

    fun toggleFastForward(): Boolean {
        val next = !fastForwardToggle.get()
        fastForwardToggle.set(next)
        updateFfStatus()
        return isFastForwardActive()
    }

    fun setFastForwardHold(active: Boolean) {
        fastForwardHold.set(active)
        updateFfStatus()
    }

    fun isFastForwardActive(): Boolean = fastForwardToggle.get() || fastForwardHold.get()

    private fun updateFfStatus() {
        val active = isFastForwardActive()
        _status.value = _status.value.copy(isFastForward = active)
    }

    fun reset() {
        synchronized(coreLock) {
            if (native.isLoaded()) {
                native.reset()
                native.clearAudio()
            }
        }
        showBanner("Game reset")
    }

    fun listSaveStates(): List<SaveStateSlot> {
        val rom = _status.value.rom ?: return emptyList()
        return saveStateManager.listSlots(rom.baseName)
    }

    fun saveState(slot: Int): Boolean {
        val rom = _status.value.rom ?: return false
        val path = saveStateManager.stateFile(rom.baseName, slot).absolutePath
        var ok = false
        var w = 0
        var h = 0
        var pixels: IntArray? = null
        synchronized(coreLock) {
            if (native.isLoaded()) {
                ok = native.saveState(path)
                if (ok) {
                    w = native.getWidth()
                    h = native.getHeight()
                    if (w > 0 && h > 0) {
                        val buf = IntArray(w * h)
                        if (native.copyFrameRgba(buf)) {
                            pixels = buf
                        }
                    }
                }
            }
        }
        if (ok) {
            pixels?.let { buf ->
                scope.launch {
                    saveStateManager.writeThumbnail(rom.baseName, slot, buf, w, h)
                }
            }
            showBanner("Saved state to Slot ${slot + 1}")
        } else {
            showBanner("Failed to save state")
        }
        return ok
    }

    fun loadState(slot: Int): Boolean {
        val rom = _status.value.rom ?: return false
        val file = saveStateManager.stateFile(rom.baseName, slot)
        if (!file.exists()) {
            showBanner("Slot ${slot + 1} is empty")
            return false
        }
        val ok = synchronized(coreLock) {
            if (native.isLoaded()) {
                native.loadState(file.absolutePath).also { success ->
                    if (success) native.clearAudio()
                }
            } else {
                false
            }
        }
        showBanner(if (ok) "Loaded state from Slot ${slot + 1}" else "Failed to load state")
        return ok
    }

    fun deleteState(slot: Int) {
        val rom = _status.value.rom ?: return
        saveStateManager.deleteSlot(rom.baseName, slot)
    }

    suspend fun forcePushSync(): String = withContext(Dispatchers.IO) {
        val rom = _status.value.rom ?: return@withContext "No game loaded"
        synchronized(coreLock) {
            if (native.isLoaded()) native.flushSave()
        }
        val res = saveSyncManager.pushSaveToSyncFolder(rom.baseName, force = true)
        _status.value = _status.value.copy(lastSyncMessage = res.message)
        showBanner(res.message)
        res.message
    }

    suspend fun forcePullAndReload(): Boolean = withContext(Dispatchers.IO) {
        val rom = _status.value.rom ?: return@withContext false
        pauseLoop(flushAndSync = false)
        val res = saveSyncManager.forcePullFromSyncFolder(rom.baseName)
        if (!res.ok) {
            _status.value = _status.value.copy(lastSyncMessage = res.message)
            showBanner(res.message)
            startLoop()
            return@withContext false
        }
        val reloaded = loadRom(rom)
        showBanner(if (reloaded) res.message else "Failed to reload ROM")
        reloaded
    }

    private fun runEmulationLoop() {
        val audioBuf = ShortArray(AUDIO_BUFFER_FRAMES * 2)
        val targetFps = synchronized(coreLock) { native.getFps() }.takeIf { it in 30.0..120.0 } ?: 59.7275
        val baseFrameNanos = (1_000_000_000.0 / targetFps).toLong()

        var nextFrameTime = System.nanoTime()
        var fpsWindowStart = nextFrameTime
        var fpsWarmupUntil = nextFrameTime + FPS_WARMUP_NANOS
        var fpsFrames = 0
        var smoothedFps = 0.0
        var lastWasMuted = false
        var lastWasFf = false

        while (running.get()) {
            val s = settings.state.value
            val isFf = isFastForwardActive()
            val shouldMute = !s.audioEnabled || (isFf && s.muteOnFastForward)
            val ffMult = if (isFf) s.fastForwardSpeed else 1

            if (isFf != lastWasFf) {
                lastWasFf = isFf
                val resetNow = System.nanoTime()
                fpsWindowStart = resetNow
                fpsWarmupUntil = resetNow + FPS_WARMUP_NANOS
                fpsFrames = 0
                smoothedFps = 0.0
            }

            var readFrames = 0
            synchronized(coreLock) {
                if (!native.isLoaded()) return
                native.setKeys(keysMask.get())
                native.runFrame()
                readFrames = native.readAudio(audioBuf, AUDIO_BUFFER_FRAMES)
                if (native.consumeSaveDirty()) {
                    scheduleDebouncedSync()
                }
            }

            if (!shouldMute && readFrames > 0) {
                val track = ensureAudioTrack()
                if (track != null) {
                    if (lastWasMuted || track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        if (lastWasMuted) track.flush()
                        track.play()
                    }
                    val mode = if (!isFf) AudioTrack.WRITE_BLOCKING else AudioTrack.WRITE_NON_BLOCKING
                    val written = track.write(audioBuf, 0, readFrames * 2, mode)
                    if (written < 0) {
                        android.util.Log.w("mGBA-Audio", "AudioTrack.write error: $written")
                    }
                }
            } else if (shouldMute && !lastWasMuted) {
                audioTrack?.pause()
                audioTrack?.flush()
            }
            lastWasMuted = shouldMute

            frameListener?.invoke()
            val now = System.nanoTime()
            if (now >= fpsWarmupUntil) {
                fpsFrames++
                val elapsed = now - fpsWindowStart
                if (elapsed >= FPS_WINDOW_NANOS) {
                    val instantFps = fpsFrames * 1_000_000_000.0 / elapsed
                    smoothedFps = if (smoothedFps == 0.0) {
                        instantFps
                    } else {
                        smoothedFps * 0.65 + instantFps * 0.35
                    }
                    _status.value = _status.value.copy(fpsEstimate = smoothedFps)
                    fpsFrames = 0
                    fpsWindowStart = now
                }
            } else {
                fpsWindowStart = now
                fpsFrames = 0
            }

            // When unmuted at 1x speed, blocking AudioTrack writes pace playback to the DAC clock.
            // Use monotonic pacing only when muted or fast-forwarding to avoid DAC drift crackles.
            if (!shouldMute && !isFf && audioTrack != null) {
                nextFrameTime = System.nanoTime()
            } else if (ffMult != 0) {
                val frameBudget = baseFrameNanos / ffMult.coerceAtLeast(1)
                nextFrameTime += frameBudget
                val sleepNanos = nextFrameTime - System.nanoTime()
                if (sleepNanos > 500_000L) {
                    LockSupport.parkNanos(sleepNanos)
                } else if (sleepNanos < -frameBudget * 4) {
                    nextFrameTime = System.nanoTime()
                }
            } else {
                nextFrameTime = System.nanoTime()
            }
        }
    }

    private fun scheduleDebouncedSync() {
        val rom = _status.value.rom ?: return
        if (!saveSyncManager.hasSyncFolder()) return
        debouncedSyncJob?.cancel()
        debouncedSyncJob = scope.launch {
            delay(1500L)
            val res = saveSyncManager.pushSaveToSyncFolder(rom.baseName)
            _status.value = _status.value.copy(lastSyncMessage = res.message)
        }
    }

    private fun showBanner(message: String) {
        bannerClearJob?.cancel()
        _status.value = _status.value.copy(statusBanner = message)
        bannerClearJob = scope.launch {
            delay(2400L)
            if (_status.value.statusBanner == message) {
                _status.value = _status.value.copy(statusBanner = null)
            }
        }
    }

    private fun buildAudioTrack(performanceMode: Int): AudioTrack? {
        return runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) return null
            val bufBytes = maxOf(minBuf * 2, SAMPLE_RATE / 15 * 4)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(performanceMode)
                .build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track
            } else {
                track.release()
                null
            }
        }.getOrNull()
    }

    private fun ensureAudioTrack(): AudioTrack? {
        audioTrack?.let { return it }
        val track = buildAudioTrack(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            ?: buildAudioTrack(AudioTrack.PERFORMANCE_MODE_NONE)
        if (track == null) {
            android.util.Log.e("mGBA-Audio", "Failed to initialize AudioTrack")
            return null
        }
        track.play()
        audioTrack = track
        return track
    }

    private fun releaseAudio() {
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null
    }

    companion object {
        const val SAMPLE_RATE = 48000
        private const val AUDIO_BUFFER_FRAMES = 4096
        private const val FPS_WINDOW_NANOS = 500_000_000L
        private const val FPS_WARMUP_NANOS = 300_000_000L
    }
}
