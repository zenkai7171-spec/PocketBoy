package com.mgba.android

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.mgba.android.data.AppSettings
import com.mgba.android.data.BiosImportResult
import com.mgba.android.data.BiosManager
import com.mgba.android.data.CheatManager
import com.mgba.android.data.RomEntry
import com.mgba.android.data.RomLibrary
import com.mgba.android.data.SaveStateManager
import com.mgba.android.data.SaveSyncManager
import com.mgba.android.data.ScreenshotManager
import com.mgba.android.data.TouchLayoutStore
import com.mgba.android.emu.EmulationEngine
import com.mgba.android.emu.GamepadInputManager
import com.mgba.android.ui.EmulatorScreen
import com.mgba.android.ui.HomeScreen
import com.mgba.android.ui.SettingsScreen
import com.mgba.android.ui.theme.MgbaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppScreen {
    HOME,
    EMULATOR,
    SETTINGS,
}

class MainActivity : ComponentActivity() {
    private lateinit var appSettings: AppSettings
    private lateinit var romLibrary: RomLibrary
    private lateinit var biosManager: BiosManager
    private lateinit var saveSyncManager: SaveSyncManager
    private lateinit var saveStateManager: SaveStateManager
    private lateinit var cheatManager: CheatManager
    private lateinit var screenshotManager: ScreenshotManager
    private lateinit var touchLayoutStore: TouchLayoutStore
    private lateinit var gamepadInputManager: GamepadInputManager
    private lateinit var engine: EmulationEngine

    private var currentScreen by mutableStateOf(AppScreen.HOME)
    private var previousScreen by mutableStateOf(AppScreen.HOME)
    private var emuMenuOpen by mutableStateOf(false)
    private var statusMessage by mutableStateOf<String?>(null)
    private var legacyCopyBytes by mutableLongStateOf(0L)
    private var pendingCoverRom: RomEntry? = null
    private var pendingLaunchRomId: String? = null
    private var autoResumedOnce = false

    private val addRomFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val doc = DocumentFile.fromTreeUri(this, uri)
        val label = doc?.name ?: uri.lastPathSegment ?: "ROM Folder"
        appSettings.addRomFolder(uri.toString(), label)
        rescanRomFolders("Added \"$label\"")
    }

    private val pickSyncFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        val doc = DocumentFile.fromTreeUri(this, uri)
        val label = doc?.name ?: uri.lastPathSegment ?: "Sync Folder"
        appSettings.setSaveSyncFolder(uri.toString(), label)
        statusMessage = "Save sync folder set to \"$label\""
    }

    private val pickBiosLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        when (val result = biosManager.importBios(uri)) {
            is BiosImportResult.Success -> {
                val kind = if (result.isRetail) "verified retail BIOS" else "custom 16 KB BIOS"
                statusMessage = "Imported ${result.fileName} ($kind)"
            }
            is BiosImportResult.Error -> {
                statusMessage = result.message
            }
        }
    }

    private val pickCustomCoverLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val rom = pendingCoverRom
        pendingCoverRom = null
        if (uri == null || rom == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { romLibrary.importCustomCover(rom, uri) }
            statusMessage = if (ok) {
                "Updated cover for \"${rom.displayName}\""
            } else {
                "Could not import selected image"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appSettings = AppSettings(this)
        romLibrary = RomLibrary(this, appSettings)
        biosManager = BiosManager(this, appSettings)
        saveSyncManager = SaveSyncManager(this, appSettings)
        saveStateManager = SaveStateManager(this)
        cheatManager = CheatManager(this)
        screenshotManager = ScreenshotManager(this)
        touchLayoutStore = TouchLayoutStore(this)
        engine = EmulationEngine(
            context = this,
            settings = appSettings,
            romLibrary = romLibrary,
            biosManager = biosManager,
            saveSyncManager = saveSyncManager,
            saveStateManager = saveStateManager,
            cheatManager = cheatManager,
            screenshotManager = screenshotManager,
        )
        gamepadInputManager = GamepadInputManager(
            context = this,
            getKeyMap = { appSettings.state.value.gamepadKeyMap },
            onKeysChanged = { engine.setGamepadKeys(it) },
        )

        extractShortcutRomId(intent)?.let { pendingLaunchRomId = it }

        legacyCopyBytes = romLibrary.legacyStorageBytes()
        if (appSettings.state.value.romFolders.isNotEmpty()) {
            rescanRomFolders(prefix = null)
        }

        val coreVersion = engine.getCoreVersion()
        val gbPalettePresets = engine.getGbPalettePresets()

        setContent {
            val settings by appSettings.state.collectAsState()
            val roms by romLibrary.roms.collectAsState()
            val gamepadConnected by gamepadInputManager.isGamepadConnected.collectAsState()
            val scope = rememberCoroutineScope()

            LaunchedEffect(settings.orientationLock) {
                requestedOrientation = when (settings.orientationLock.uppercase()) {
                    "PORTRAIT" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    "LANDSCAPE" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }

            // Launch from pinned shortcut or resume last game on cold start.
            LaunchedEffect(roms, pendingLaunchRomId, settings.resumeLastGame) {
                if (currentScreen != AppScreen.HOME) return@LaunchedEffect
                val shortcutId = pendingLaunchRomId
                if (shortcutId != null) {
                    val match = roms.firstOrNull { it.id == shortcutId }
                    if (match != null) {
                        pendingLaunchRomId = null
                        autoResumedOnce = true
                        launchRom(match)
                    }
                } else if (!autoResumedOnce && settings.resumeLastGame) {
                    val lastId = settings.lastPlayedRomId
                    val match = if (lastId != null) roms.firstOrNull { it.id == lastId } else null
                    if (match != null) {
                        autoResumedOnce = true
                        launchRom(match)
                    }
                }
            }

            MgbaTheme(themeMode = settings.themeMode) {
                when (currentScreen) {
                    AppScreen.HOME -> {
                        HomeScreen(
                            roms = roms,
                            romLibrary = romLibrary,
                            saveStateManager = saveStateManager,
                            settings = settings,
                            coreVersion = coreVersion,
                            statusMessage = statusMessage,
                            onAddRomFolder = {
                                addRomFolderLauncher.launch(null)
                            },
                            onRescanFolders = {
                                rescanRomFolders(prefix = "Rescanned")
                            },
                            onPlayRom = { entry: RomEntry ->
                                scope.launch { launchRom(entry) }
                            },
                            onDeleteLegacyRom = { entry ->
                                romLibrary.removeLegacyCopy(entry.id)
                                legacyCopyBytes = romLibrary.legacyStorageBytes()
                                statusMessage = "Removed local copy of \"${entry.displayName}\""
                            },
                            onRenameRom = { entry, newName ->
                                romLibrary.renameRom(entry.id, newName)
                                statusMessage = "Renamed to \"${newName.trim().ifBlank { entry.baseName }}\""
                            },
                            onPickCustomCover = { entry ->
                                pendingCoverRom = entry
                                pickCustomCoverLauncher.launch(arrayOf("image/*"))
                            },
                            onRemoveCustomCover = { entry ->
                                romLibrary.removeCustomCover(entry)
                                statusMessage = "Removed custom cover for \"${entry.displayName}\""
                            },
                            onPinShortcut = { entry ->
                                pinGameShortcut(entry)
                            },
                            onToggleViewMode = {
                                val next = if (settings.libraryViewMode.uppercase() == "LIST") "GRID" else "LIST"
                                appSettings.setLibraryViewMode(next)
                            },
                            onOpenSettings = {
                                legacyCopyBytes = romLibrary.legacyStorageBytes()
                                previousScreen = AppScreen.HOME
                                currentScreen = AppScreen.SETTINGS
                            },
                            onPickSyncFolder = {
                                pickSyncFolderLauncher.launch(null)
                            },
                            onPickBios = {
                                pickBiosLauncher.launch(arrayOf("*/*"))
                            },
                        )
                    }

                    AppScreen.EMULATOR -> {
                        EmulatorScreen(
                            engine = engine,
                            settings = settings,
                            appSettings = appSettings,
                            touchLayoutStore = touchLayoutStore,
                            gamepadConnected = gamepadConnected,
                            menuOpen = emuMenuOpen,
                            onMenuOpenChange = { emuMenuOpen = it },
                            onOpenSettings = {
                                engine.pauseLoop(flushAndSync = true)
                                legacyCopyBytes = romLibrary.legacyStorageBytes()
                                previousScreen = AppScreen.EMULATOR
                                currentScreen = AppScreen.SETTINGS
                            },
                            onExitToLibrary = {
                                engine.unloadRom()
                                currentScreen = AppScreen.HOME
                            },
                        )
                    }

                    AppScreen.SETTINGS -> {
                        SettingsScreen(
                            settings = settings,
                            appSettings = appSettings,
                            gamepadInputManager = gamepadInputManager,
                            coreVersion = coreVersion,
                            legacyCopyBytes = legacyCopyBytes,
                            gbPalettePresets = gbPalettePresets,
                            onGbPaletteSelected = { engine.applyGbPalette(it) },
                            onSgbBordersChanged = { engine.applySgbBorders(it) },
                            onBack = {
                                currentScreen = previousScreen
                                if (currentScreen == AppScreen.EMULATOR && !emuMenuOpen) {
                                    engine.startLoop()
                                }
                            },
                            onAddRomFolder = {
                                addRomFolderLauncher.launch(null)
                            },
                            onRemoveRomFolder = { uri ->
                                appSettings.removeRomFolder(uri)
                                rescanRomFolders("Removed folder")
                            },
                            onClearLegacyCopies = {
                                val freed = romLibrary.clearAllLegacyCopies()
                                legacyCopyBytes = 0L
                                val mb = "%.1f MB".format(freed / (1024.0 * 1024.0))
                                statusMessage = "Freed $mb from app data"
                            },
                            onPickSyncFolder = {
                                pickSyncFolderLauncher.launch(null)
                            },
                            onClearSyncFolder = {
                                appSettings.setSaveSyncFolder(null, null)
                                statusMessage = "Cleared save sync folder"
                            },
                            onPickBios = {
                                pickBiosLauncher.launch(arrayOf("*/*"))
                            },
                            onClearBios = {
                                biosManager.clearBios()
                                statusMessage = "Removed GBA BIOS (using HLE)"
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val romId = extractShortcutRomId(intent) ?: return
        val match = romLibrary.roms.value.firstOrNull { it.id == romId }
        if (match != null) {
            lifecycleScope.launch { launchRom(match) }
        } else {
            pendingLaunchRomId = romId
        }
    }

    private fun extractShortcutRomId(intent: Intent?): String? {
        if (intent?.action == ACTION_LAUNCH_ROM) {
            return intent.getStringExtra(EXTRA_ROM_ID)?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private suspend fun launchRom(entry: RomEntry) {
        statusMessage = "Loading ${entry.displayName}…"
        val ok = withContext(Dispatchers.IO) { engine.loadRom(entry) }
        if (ok) {
            statusMessage = null
            emuMenuOpen = false
            currentScreen = AppScreen.EMULATOR
        } else {
            statusMessage = engine.status.value.error ?: "Failed to launch ROM."
        }
    }

    private fun pinGameShortcut(rom: RomEntry) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            statusMessage = "Home-screen shortcuts are not supported by your launcher"
            return
        }
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_LAUNCH_ROM
            putExtra(EXTRA_ROM_ID, rom.id)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val artworkBitmap: Bitmap? = runCatching {
            val custom = romLibrary.customCoverFile(rom.baseName)
            val src = if (custom.exists()) custom else saveStateManager.latestThumbnailFile(rom.baseName)
            src?.let { BitmapFactory.decodeFile(it.absolutePath) }?.let { raw ->
                val side = minOf(raw.width, raw.height)
                val x = (raw.width - side) / 2
                val y = (raw.height - side) / 2
                val sq = Bitmap.createBitmap(raw, x, y, side, side)
                val scaled = Bitmap.createScaledBitmap(sq, 192, 192, true)
                if (sq !== raw && sq !== scaled) sq.recycle()
                if (raw !== scaled) raw.recycle()
                scaled
            }
        }.getOrNull()

        val icon = if (artworkBitmap != null) {
            IconCompat.createWithBitmap(artworkBitmap)
        } else {
            IconCompat.createWithResource(this, R.mipmap.ic_launcher)
        }

        val info = ShortcutInfoCompat.Builder(this, "rom_${rom.baseName.hashCode()}")
            .setShortLabel(rom.displayName.take(24))
            .setLongLabel(rom.displayName)
            .setIcon(icon)
            .setIntent(launchIntent)
            .build()

        val ok = ShortcutManagerCompat.requestPinShortcut(this, info, null)
        statusMessage = if (ok) {
            "Requested shortcut for \"${rom.displayName}\""
        } else {
            "Could not pin shortcut"
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if ((currentScreen == AppScreen.EMULATOR && !emuMenuOpen) || currentScreen == AppScreen.SETTINGS) {
            if (gamepadInputManager.handleKeyEvent(event)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (currentScreen == AppScreen.EMULATOR && !emuMenuOpen) {
            if (gamepadInputManager.handleGenericMotionEvent(event)) {
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    private fun rescanRomFolders(prefix: String?) {
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { romLibrary.scanAllFolders() }
            legacyCopyBytes = romLibrary.legacyStorageBytes()
            if (prefix != null) {
                statusMessage = "$prefix — $count game${if (count == 1) "" else "s"} found"
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (currentScreen == AppScreen.EMULATOR) {
            engine.pauseLoop(flushAndSync = true)
        }
    }

    override fun onResume() {
        super.onResume()
        gamepadInputManager.refreshConnectedDevices()
        if (currentScreen == AppScreen.EMULATOR && !emuMenuOpen) {
            engine.startLoop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        gamepadInputManager.destroy()
        engine.destroy()
    }

    companion object {
        const val ACTION_LAUNCH_ROM = "com.rklabs.pocketboy.action.LAUNCH_ROM"
        const val EXTRA_ROM_ID = "com.rklabs.pocketboy.extra.ROM_ID"
    }
}
