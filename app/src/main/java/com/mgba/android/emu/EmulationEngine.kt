package com.mgba.android.emu

import android.content.Context
import android.os.Process
import com.mgba.android.data.AppSettings
import com.mgba.android.data.BiosManager
import com.mgba.android.data.CheatEntry
import com.mgba.android.data.CheatManager
import com.mgba.android.data.CheatType
import com.mgba.android.data.RomEntry
import com.mgba.android.data.RomLibrary
import com.mgba.android.data.SaveStateManager
import com.mgba.android.data.SaveStateSlot
import com.mgba.android.data.SaveSyncManager
import com.mgba.android.data.ScreenshotManager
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

data class GbPalettePreset(
    val index: Int,
    val name: String,
    val swatch: IntArray,
)

data class EmulationStatus(
    val isLoaded: Boolean = false,
    val isPaused: Boolean = false,
    val isFastForward: Boolean = false,
    val isRewinding: Boolean = false,
    val rom: RomEntry? = null,
    val gameTitle: String = "",
    val gameCode: String = "",
    val width: Int = 240,
    val height: Int = 160,
    val platform: Int = MgbaNative.PLATFORM_GBA,
    val hasRtc: Boolean = false,
    val hasRumble: Boolean = false,
    val hasRotation: Boolean = false,
    val hasSolar: Boolean = false,
    val patchAppliedName: String? = null,
    val rewindAvailable: Int = 0,
    val fpsEstimate: Double = 0.0,
    val statusBanner: String? = null,
    val lastSyncMessage: String? = null,
    val error: String? = null,
)

class EmulationEngine(
    context: Context,
    private val settings: AppSettings,
    private val romLibrary: RomLibrary,
    private val biosManager: BiosManager,
    private val saveSyncManager: SaveSyncManager,
    val saveStateManager: SaveStateManager,
    val cheatManager: CheatManager,
    val screenshotManager: ScreenshotManager,
) {
    val native = MgbaNative()

    private val peripheralController = PeripheralController(context) { tiltX, tiltY, gyroZ ->
        native.setRotation(tiltX, tiltY, gyroZ)
    }

    private val coreLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(EmulationStatus())
    val status: StateFlow<EmulationStatus> = _status.asStateFlow()

    private val _frameCounter = MutableStateFlow(0L)
    val frameCounter: StateFlow<Long> = _frameCounter.asStateFlow()

    private val touchKeysMask = AtomicInteger(0)
    private val gamepadKeysMask = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private val fastForwardToggle = AtomicBoolean(false)
    private val fastForwardHold = AtomicBoolean(false)
    private val rewindHold = AtomicBoolean(false)

    private var emuThread: Thread? = null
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
        val patchPair = romLibrary.openMatchingPatchFd(entry)
        val patchName = patchPair?.first
        val patchFd = patchPair?.second

        val ok = if (entry.isZip) {
            val cached = romLibrary.extractZipToCache(entry)
            if (cached == null) {
                patchFd?.let { runCatching { android.os.ParcelFileDescriptor.adoptFd(it).close() } }
                _status.value = EmulationStatus(error = "No .gba, .gb, or .gbc ROM found in zip.")
                return@withContext false
            }
            synchronized(coreLock) {
                native.ensureCreated()
                native.setGbOptions(s.gbModel, s.gbPaletteIndex, s.sgbBorders)
                native.setSolarLevel(s.solarLevel)
                if (patchFd != null) native.setPendingPatchFd(patchFd)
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
                patchFd?.let { runCatching { android.os.ParcelFileDescriptor.adoptFd(it).close() } }
                _status.value = EmulationStatus(error = "Could not open ROM from storage folder. Try re-selecting the folder.")
                return@withContext false
            }
            synchronized(coreLock) {
                native.ensureCreated()
                native.setGbOptions(s.gbModel, s.gbPaletteIndex, s.sgbBorders)
                native.setSolarLevel(s.solarLevel)
                if (patchFd != null) native.setPendingPatchFd(patchFd)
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

        val width: Int
        val height: Int
        val platform: Int
        val hasRtc: Boolean
        val hasRumble: Boolean
        val hasRotation: Boolean
        val hasSolar: Boolean
        val patchApplied: Boolean
        val rewindAvail: Int
        val title: String
        val code: String
        synchronized(coreLock) {
            width = native.getWidth()
            height = native.getHeight()
            platform = native.getPlatform()
            hasRtc = native.hasRtc()
            hasRumble = native.hasRumble()
            hasRotation = native.hasRotation()
            hasSolar = native.hasSolar()
            patchApplied = native.wasPatchApplied()
            rewindAvail = native.rewindAvailable()
            title = native.getGameTitle()
            code = native.getGameCode()
            syncCheatsLocked(entry.baseName)
        }
        val detectedPlat = when {
            platform == MgbaNative.PLATFORM_GBA -> com.mgba.android.data.RomPlatform.GBA
            entry.platform == com.mgba.android.data.RomPlatform.GBC -> com.mgba.android.data.RomPlatform.GBC
            entry.platform == com.mgba.android.data.RomPlatform.GB -> com.mgba.android.data.RomPlatform.GB
            else -> com.mgba.android.data.RomPlatform.GBC
        }

        romLibrary.markPlayed(entry.id, hasRtc = hasRtc, detectedPlatform = detectedPlat)
        settings.setLastPlayedRomId(entry.id)
        fastForwardToggle.set(false)
        fastForwardHold.set(false)
        rewindHold.set(false)
        touchKeysMask.set(0)

        val appliedPatchName = if (patchApplied && patchName != null) patchName else null
        _status.value = EmulationStatus(
            isLoaded = true,
            isPaused = false,
            isFastForward = false,
            isRewinding = false,
            rom = entry.copy(hasRtc = hasRtc, platform = detectedPlat),
            gameTitle = title,
            gameCode = code,
            width = width,
            height = height,
            platform = platform,
            hasRtc = hasRtc,
            hasRumble = hasRumble,
            hasRotation = hasRotation,
            hasSolar = hasSolar,
            patchAppliedName = appliedPatchName,
            rewindAvailable = rewindAvail,
            lastSyncMessage = syncResult.message,
        )
        when {
            appliedPatchName != null && syncResult.changed ->
                showBanner("Patched with $appliedPatchName • ${syncResult.message}")
            appliedPatchName != null ->
                showBanner("Patched with $appliedPatchName")
            syncResult.changed ->
                showBanner(syncResult.message)
        }
        startLoop()
        true
    }

    fun startLoop() {
        if (!_status.value.isLoaded || running.getAndSet(true)) return
        _status.value = _status.value.copy(isPaused = false)
        if (_status.value.hasRotation) {
            peripheralController.startRotationSensors()
        }

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            runEmulationLoop()
        }, "mGBA-EmuThread")
        emuThread = thread
        thread.start()
    }

    fun pauseLoop(flushAndSync: Boolean = true) {
        rewindHold.set(false)
        running.getAndSet(false)
        peripheralController.stopRotationSensors()
        peripheralController.stopRumble()
        // Wake any blocking Oboe watermark wait immediately.
        native.pauseAudio()
        val thread = emuThread
        emuThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(600) }
        }
        // Ensure stream remains paused if emuThread raced past its loop check.
        native.pauseAudio()
        if (_status.value.isLoaded) {
            _status.value = _status.value.copy(isPaused = true, isRewinding = false)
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
        peripheralController.stopRotationSensors()
        peripheralController.stopRumble()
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
        touchKeysMask.set(0)
        gamepadKeysMask.set(0)
        fastForwardToggle.set(false)
        fastForwardHold.set(false)
        rewindHold.set(false)
        _status.value = EmulationStatus()
    }

    fun destroy() {
        unloadRom()
        synchronized(coreLock) { native.destroy() }
        scope.cancel()
    }

    fun setKeys(mask: Int) {
        touchKeysMask.set(mask)
    }

    fun setGamepadKeys(mask: Int) {
        gamepadKeysMask.set(mask)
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
        rewindHold.set(false)
        peripheralController.stopRumble()
        val rom = _status.value.rom
        val s = settings.state.value
        var w = _status.value.width
        var h = _status.value.height
        synchronized(coreLock) {
            if (native.isLoaded()) {
                native.setGbOptions(s.gbModel, s.gbPaletteIndex, s.sgbBorders)
                native.reset()
                native.clearAudio()
                if (rom != null) syncCheatsLocked(rom.baseName)
                w = native.getWidth()
                h = native.getHeight()
            }
        }
        _status.value = _status.value.copy(isRewinding = false, width = w, height = h)
        showBanner("Game reset")
    }

    fun setRewindHold(active: Boolean) {
        val enabled = settings.state.value.rewindEnabled
        rewindHold.set(active && enabled)
    }

    fun takeScreenshot() {
        val rom = _status.value.rom ?: return
        var w = 0
        var h = 0
        var pixels: IntArray? = null
        synchronized(coreLock) {
            if (native.isLoaded()) {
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
        val buf = pixels
        if (buf == null) {
            showBanner("No frame available to capture")
            return
        }
        scope.launch {
            val res = screenshotManager.savePng(rom.baseName, buf, w, h)
            showBanner(if (res.ok) "Screenshot saved to Pictures/PocketBoy" else res.message)
        }
    }

    fun setSolarLevel(level: Int) {
        val clamped = level.coerceIn(0, 10)
        settings.setSolarLevel(clamped)
        synchronized(coreLock) {
            native.setSolarLevel(clamped)
        }
    }

    fun applyGbPalette(index: Int) {
        settings.setGbPaletteIndex(index)
        synchronized(coreLock) {
            native.setGbPalette(index)
        }
    }

    fun applySgbBorders(enabled: Boolean) {
        settings.setSgbBorders(enabled)
        var w = _status.value.width
        var h = _status.value.height
        synchronized(coreLock) {
            native.setSgbBorders(enabled)
            if (native.isLoaded()) {
                w = native.getWidth()
                h = native.getHeight()
            }
        }
        if (_status.value.isLoaded && (w != _status.value.width || h != _status.value.height)) {
            _status.value = _status.value.copy(width = w, height = h)
        }
    }

    fun getGbPalettePresets(): List<GbPalettePreset> {
        val count = runCatching { native.getGbPaletteCount() }.getOrDefault(0)
        return buildList(count) {
            for (i in 0 until count) {
                val name = runCatching { native.getGbPaletteName(i) }.getOrDefault("Palette ${i + 1}")
                val swatch = runCatching { native.getGbPaletteSwatch(i) }.getOrNull() ?: IntArray(4)
                add(GbPalettePreset(index = i, name = name, swatch = swatch))
            }
        }
    }

    fun listCheats(): List<CheatEntry> {
        val rom = _status.value.rom ?: return emptyList()
        return cheatManager.listCheats(rom.baseName)
    }

    fun addCheat(name: String, code: String, type: CheatType): List<CheatEntry> {
        val rom = _status.value.rom ?: return emptyList()
        val updated = cheatManager.addCheat(rom.baseName, name, code, type, enabled = true)
        syncCheats(rom.baseName)
        return updated
    }

    fun toggleCheat(id: String, enabled: Boolean): List<CheatEntry> {
        val rom = _status.value.rom ?: return emptyList()
        val updated = cheatManager.toggleCheat(rom.baseName, id, enabled)
        syncCheats(rom.baseName)
        return updated
    }

    fun deleteCheat(id: String): List<CheatEntry> {
        val rom = _status.value.rom ?: return emptyList()
        val updated = cheatManager.deleteCheat(rom.baseName, id)
        syncCheats(rom.baseName)
        return updated
    }

    fun syncCheats(baseName: String) {
        synchronized(coreLock) {
            if (native.isLoaded()) {
                syncCheatsLocked(baseName)
            }
        }
    }

    private fun syncCheatsLocked(baseName: String) {
        native.clearCheats()
        val cheats = cheatManager.listCheats(baseName)
        for (c in cheats) {
            native.addCheat(c.name, c.code, c.type.nativeCode, c.enabled)
        }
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
        val targetFps = synchronized(coreLock) { native.getFps() }.takeIf { it in 30.0..120.0 } ?: 59.7275
        val baseFrameNanos = (1_000_000_000.0 / targetFps).toLong()
        val hasRumble = _status.value.hasRumble

        var nextFrameTime = System.nanoTime()
        var fpsWindowStart = nextFrameTime
        var fpsWarmupUntil = nextFrameTime + FPS_WARMUP_NANOS
        var fpsFrames = 0
        var smoothedFps = 0.0
        var lastWasMuted = true
        var lastWasFf = false
        var lastWasRewinding = false

        val initialSettings = settings.state.value
        val initialMuted = !initialSettings.audioEnabled || (isFastForwardActive() && initialSettings.muteOnFastForward)
        native.setAudioMuted(initialMuted)
        if (!initialMuted && running.get()) {
            native.startAudio()
            lastWasMuted = false
        } else {
            native.pauseAudio()
            lastWasMuted = true
        }

        while (running.get()) {
            val s = settings.state.value
            val isRewinding = rewindHold.get() && s.rewindEnabled
            val isFf = !isRewinding && isFastForwardActive()
            val shouldMute = isRewinding || !s.audioEnabled || (isFf && s.muteOnFastForward)
            val ffMult = if (isFf) s.fastForwardSpeed else 1

            if (isRewinding != lastWasRewinding) {
                lastWasRewinding = isRewinding
                if (!isRewinding) {
                    val resetNow = System.nanoTime()
                    nextFrameTime = resetNow
                    fpsWindowStart = resetNow
                    fpsWarmupUntil = resetNow + FPS_WARMUP_NANOS
                    fpsFrames = 0
                    smoothedFps = 0.0
                } else {
                    peripheralController.stopRumble()
                }
                _status.value = _status.value.copy(isRewinding = isRewinding)
            }

            if (isFf != lastWasFf) {
                lastWasFf = isFf
                val resetNow = System.nanoTime()
                fpsWindowStart = resetNow
                fpsWarmupUntil = resetNow + FPS_WARMUP_NANOS
                fpsFrames = 0
                smoothedFps = 0.0
            }

            if (shouldMute != lastWasMuted) {
                if (shouldMute) {
                    native.setAudioMuted(true)
                    native.pauseAudio()
                } else {
                    synchronized(coreLock) {
                        native.clearAudio()
                    }
                    native.setAudioMuted(false)
                    if (running.get()) {
                        native.startAudio()
                    }
                }
                lastWasMuted = shouldMute
            }

            if (isRewinding) {
                var stepped = false
                var curW = 0
                var curH = 0
                var avail = 0
                synchronized(coreLock) {
                    if (!native.isLoaded()) return
                    stepped = native.rewindStep(2)
                    if (stepped) {
                        native.runFrame()
                        native.clearAudio()
                    }
                    curW = native.getWidth()
                    curH = native.getHeight()
                    avail = native.rewindAvailable()
                }
                if (stepped) {
                    frameListener?.invoke()
                }
                val prev = _status.value
                if (prev.width != curW || prev.height != curH || prev.rewindAvailable != avail || !prev.isRewinding) {
                    _status.value = prev.copy(
                        isRewinding = true,
                        width = if (curW > 0) curW else prev.width,
                        height = if (curH > 0) curH else prev.height,
                        rewindAvailable = avail,
                    )
                }
                LockSupport.parkNanos(33_333_333L)
                continue
            }

            var audioFrames = 0
            var rumbleIntensity = 0f
            var curW = 0
            var curH = 0
            var avail = 0
            synchronized(coreLock) {
                if (!native.isLoaded()) return
                native.setKeys(touchKeysMask.get() or gamepadKeysMask.get())
                native.runFrame()
                if (s.rewindEnabled) {
                    native.rewindAppend()
                }
                audioFrames = native.produceAudio(shouldMute)
                if (native.consumeSaveDirty()) {
                    scheduleDebouncedSync()
                }
                if (hasRumble) {
                    rumbleIntensity = native.consumeRumble()
                }
                curW = native.getWidth()
                curH = native.getHeight()
                avail = native.rewindAvailable()
            }

            if (hasRumble) {
                peripheralController.updateRumble(rumbleIntensity, s.hapticsEnabled)
            }

            // Push resampled frames directly from C++ into Oboe's lock-free ring buffer outside coreLock.
            // Blocking watermark sync locks 1x unmuted speed to the 48 kHz DAC clock (~59.7275 Hz).
            val dacPaced = if (!shouldMute && audioFrames > 0) {
                native.flushAudioToOboe(blocking = !isFf)
            } else {
                false
            }

            frameListener?.invoke()
            val prevStatus = _status.value
            if (curW > 0 && curH > 0 && (prevStatus.width != curW || prevStatus.height != curH)) {
                _status.value = prevStatus.copy(width = curW, height = curH, rewindAvailable = avail)
            }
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
                    _status.value = _status.value.copy(
                        fpsEstimate = smoothedFps,
                        rewindAvailable = avail,
                    )
                    fpsFrames = 0
                    fpsWindowStart = now
                }
            } else {
                fpsWindowStart = now
                fpsFrames = 0
            }

            if (dacPaced && !shouldMute && !isFf) {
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

    companion object {
        const val SAMPLE_RATE = 48000
        private const val FPS_WINDOW_NANOS = 500_000_000L
        private const val FPS_WARMUP_NANOS = 300_000_000L
    }
}
