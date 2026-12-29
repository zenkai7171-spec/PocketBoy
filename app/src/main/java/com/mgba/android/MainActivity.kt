package com.mgba.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.mgba.android.emu.EmulationEngine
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
    private lateinit var engine: EmulationEngine

    private var currentScreen by mutableStateOf(AppScreen.HOME)
    private var previousScreen by mutableStateOf(AppScreen.HOME)
    private var emuMenuOpen by mutableStateOf(false)
    private var statusMessage by mutableStateOf<String?>(null)
    private var legacyCopyBytes by mutableLongStateOf(0L)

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

        legacyCopyBytes = romLibrary.legacyStorageBytes()
        if (appSettings.state.value.romFolders.isNotEmpty()) {
            rescanRomFolders(prefix = null)
        }

        val coreVersion = engine.getCoreVersion()
        val gbPalettePresets = engine.getGbPalettePresets()

        setContent {
            MgbaTheme {
                val settings by appSettings.state.collectAsState()
                val roms by romLibrary.roms.collectAsState()
                val scope = rememberCoroutineScope()

                when (currentScreen) {
                    AppScreen.HOME -> {
                        HomeScreen(
                            roms = roms,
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
                                scope.launch {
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
                            },
                            onDeleteLegacyRom = { entry ->
                                romLibrary.removeLegacyCopy(entry.id)
                                legacyCopyBytes = romLibrary.legacyStorageBytes()
                                statusMessage = "Removed local copy of \"${entry.displayName}\""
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
        if (currentScreen == AppScreen.EMULATOR && !emuMenuOpen) {
            engine.startLoop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        engine.destroy()
    }
}
