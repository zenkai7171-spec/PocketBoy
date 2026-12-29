package com.mgba.android.data

import android.content.Context
import android.content.SharedPreferences
import com.mgba.android.emu.GamepadInputManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class RomFolder(
    val uri: String,
    val label: String,
)

data class SettingsState(
    val romFolders: List<RomFolder> = emptyList(),
    val saveSyncTreeUri: String? = null,
    val saveSyncFolderLabel: String? = null,
    val useBios: Boolean = true,
    val skipBios: Boolean = true,
    val biosFileName: String? = null,
    val biosSha1: String? = null,
    val biosIsRetail: Boolean = false,
    val audioEnabled: Boolean = true,
    val muteOnFastForward: Boolean = true,
    val fastForwardSpeed: Int = 3, // 2, 3, 4, or 0 for uncapped
    val hapticsEnabled: Boolean = true,
    val nearestFilter: Boolean = true,
    val shaderFilter: String = "NEAREST", // "NEAREST", "LINEAR", "SHARP_BILINEAR", "FXAA"
    val lcdGrid: Boolean = false,
    val gbaColorCorrection: Boolean = false,
    val vsyncEnabled: Boolean = false,
    val controlOpacity: Float = 0.72f,
    val buttonScale: Float = 1.0f,
    val keepScreenOn: Boolean = true,
    val autoSyncOnPause: Boolean = true,
    val gbModel: String = "AUTO", // "AUTO", "DMG", "CGB", "AGB"
    val gbPaletteIndex: Int = -1, // -1 = default, 0..N-1 = libmgba GBColorPresetList index
    val sgbBorders: Boolean = true,
    val rewindEnabled: Boolean = true,
    val solarLevel: Int = 5, // 0..10
    // New UI, input, and display preferences
    val autoHideTouchOnGamepad: Boolean = true,
    val gamepadKeyMap: Map<Int, Int> = GamepadInputManager.DEFAULT_KEY_MAP,
    val useVirtualJoystick: Boolean = false,
    val touchAutoHideSeconds: Int = 0, // 0 = Off, 3, 5, 10
    val libraryViewMode: String = "GRID", // "GRID", "LIST"
    val resumeLastGame: Boolean = false,
    val lastPlayedRomId: String? = null,
    val themeMode: String = "SYSTEM", // "SYSTEM", "LIGHT", "DARK"
    val orientationLock: String = "AUTO", // "AUTO", "PORTRAIT", "LANDSCAPE"
    val portraitScaleMode: String = "FIT", // "FIT", "INTEGER", "STRETCH"
    val landscapeScaleMode: String = "FIT", // "FIT", "INTEGER", "STRETCH"
)

class AppSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private fun readRomFolders(): List<RomFolder> {
        val raw = prefs.getString(KEY_ROM_FOLDERS, null) ?: return emptyList()
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .map { line ->
                val idx = line.indexOf('\t')
                if (idx >= 0) RomFolder(line.substring(0, idx), line.substring(idx + 1))
                else RomFolder(line, "ROM Folder")
            }
            .toList()
    }

    private fun readGamepadKeyMap(): Map<Int, Int> {
        val defaults = GamepadInputManager.DEFAULT_KEY_MAP
        val raw = prefs.getString(KEY_GAMEPAD_KEY_MAP, null) ?: return defaults
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<Int, Int>(defaults)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val bitStr = keys.next()
                val bit = bitStr.toIntOrNull() ?: continue
                map[bit] = obj.getInt(bitStr)
            }
            map
        }.getOrDefault(defaults)
    }

    private fun readShaderFilter(): String {
        val saved = prefs.getString(KEY_SHADER_FILTER, null)
        if (saved != null) return saved
        return if (prefs.getBoolean(KEY_NEAREST_FILTER, true)) "NEAREST" else "LINEAR"
    }

    private fun readState(): SettingsState {
        val shader = readShaderFilter()
        return SettingsState(
            romFolders = readRomFolders(),
            saveSyncTreeUri = prefs.getString(KEY_SAVE_SYNC_URI, null),
            saveSyncFolderLabel = prefs.getString(KEY_SAVE_SYNC_LABEL, null),
            useBios = prefs.getBoolean(KEY_USE_BIOS, true),
            skipBios = prefs.getBoolean(KEY_SKIP_BIOS, true),
            biosFileName = prefs.getString(KEY_BIOS_NAME, null),
            biosSha1 = prefs.getString(KEY_BIOS_SHA1, null),
            biosIsRetail = prefs.getBoolean(KEY_BIOS_RETAIL, false),
            audioEnabled = prefs.getBoolean(KEY_AUDIO_ENABLED, true),
            muteOnFastForward = prefs.getBoolean(KEY_MUTE_ON_FF, true),
            fastForwardSpeed = prefs.getInt(KEY_FF_SPEED, 3),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            nearestFilter = shader == "NEAREST",
            shaderFilter = shader,
            lcdGrid = prefs.getBoolean(KEY_LCD_GRID, false),
            gbaColorCorrection = prefs.getBoolean(KEY_GBA_COLOR_CORRECTION, false),
            vsyncEnabled = prefs.getBoolean(KEY_VSYNC, false),
            controlOpacity = prefs.getFloat(KEY_CONTROL_OPACITY, 0.72f).coerceIn(0.25f, 1.0f),
            buttonScale = prefs.getFloat(KEY_BUTTON_SCALE, 1.0f).coerceIn(0.75f, 1.35f),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true),
            autoSyncOnPause = prefs.getBoolean(KEY_AUTO_SYNC_ON_PAUSE, true),
            gbModel = prefs.getString(KEY_GB_MODEL, "AUTO") ?: "AUTO",
            gbPaletteIndex = prefs.getInt(KEY_GB_PALETTE_INDEX, -1),
            sgbBorders = prefs.getBoolean(KEY_SGB_BORDERS, true),
            rewindEnabled = prefs.getBoolean(KEY_REWIND_ENABLED, true),
            solarLevel = prefs.getInt(KEY_SOLAR_LEVEL, 5).coerceIn(0, 10),
            autoHideTouchOnGamepad = prefs.getBoolean(KEY_AUTO_HIDE_GAMEPAD, true),
            gamepadKeyMap = readGamepadKeyMap(),
            useVirtualJoystick = prefs.getBoolean(KEY_USE_VIRTUAL_JOYSTICK, false),
            touchAutoHideSeconds = prefs.getInt(KEY_TOUCH_AUTO_HIDE_SECONDS, 0),
            libraryViewMode = prefs.getString(KEY_LIBRARY_VIEW_MODE, "GRID") ?: "GRID",
            resumeLastGame = prefs.getBoolean(KEY_RESUME_LAST_GAME, false),
            lastPlayedRomId = prefs.getString(KEY_LAST_PLAYED_ROM_ID, null),
            themeMode = prefs.getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM",
            orientationLock = prefs.getString(KEY_ORIENTATION_LOCK, "AUTO") ?: "AUTO",
            portraitScaleMode = prefs.getString(KEY_PORTRAIT_SCALE_MODE, "FIT") ?: "FIT",
            landscapeScaleMode = prefs.getString(KEY_LANDSCAPE_SCALE_MODE, "FIT") ?: "FIT",
        )
    }

    private fun update(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        _state.value = readState()
    }

    fun addRomFolder(uri: String, label: String) = update {
        val current = readRomFolders().filterNot { it.uri == uri } + RomFolder(uri, label.replace('\t', ' ').replace('\n', ' '))
        putString(KEY_ROM_FOLDERS, current.joinToString("\n") { "${it.uri}\t${it.label}" })
    }

    fun removeRomFolder(uri: String) = update {
        val current = readRomFolders().filterNot { it.uri == uri }
        putString(KEY_ROM_FOLDERS, current.joinToString("\n") { "${it.uri}\t${it.label}" })
    }

    fun setSaveSyncFolder(uri: String?, label: String?) = update {
        if (uri == null) {
            remove(KEY_SAVE_SYNC_URI)
            remove(KEY_SAVE_SYNC_LABEL)
        } else {
            putString(KEY_SAVE_SYNC_URI, uri)
            putString(KEY_SAVE_SYNC_LABEL, label)
        }
    }

    fun setBiosInfo(fileName: String?, sha1: String?, isRetail: Boolean) = update {
        if (fileName == null) {
            remove(KEY_BIOS_NAME)
            remove(KEY_BIOS_SHA1)
            putBoolean(KEY_BIOS_RETAIL, false)
        } else {
            putString(KEY_BIOS_NAME, fileName)
            putString(KEY_BIOS_SHA1, sha1)
            putBoolean(KEY_BIOS_RETAIL, isRetail)
        }
    }

    fun setUseBios(enabled: Boolean) = update { putBoolean(KEY_USE_BIOS, enabled) }
    fun setSkipBios(skip: Boolean) = update { putBoolean(KEY_SKIP_BIOS, skip) }
    fun setAudioEnabled(enabled: Boolean) = update { putBoolean(KEY_AUDIO_ENABLED, enabled) }
    fun setMuteOnFastForward(mute: Boolean) = update { putBoolean(KEY_MUTE_ON_FF, mute) }
    fun setFastForwardSpeed(speed: Int) = update { putInt(KEY_FF_SPEED, speed) }
    fun setHapticsEnabled(enabled: Boolean) = update { putBoolean(KEY_HAPTICS, enabled) }
    fun setNearestFilter(nearest: Boolean) = update {
        putBoolean(KEY_NEAREST_FILTER, nearest)
        putString(KEY_SHADER_FILTER, if (nearest) "NEAREST" else "LINEAR")
    }
    fun setShaderFilter(filter: String) = update {
        putString(KEY_SHADER_FILTER, filter)
        putBoolean(KEY_NEAREST_FILTER, filter == "NEAREST")
    }
    fun setLcdGrid(enabled: Boolean) = update { putBoolean(KEY_LCD_GRID, enabled) }
    fun setGbaColorCorrection(enabled: Boolean) = update { putBoolean(KEY_GBA_COLOR_CORRECTION, enabled) }
    fun setVsyncEnabled(enabled: Boolean) = update { putBoolean(KEY_VSYNC, enabled) }
    fun setControlOpacity(opacity: Float) = update {
        putFloat(KEY_CONTROL_OPACITY, opacity.coerceIn(0.25f, 1.0f))
    }
    fun setButtonScale(scale: Float) = update {
        putFloat(KEY_BUTTON_SCALE, scale.coerceIn(0.75f, 1.35f))
    }
    fun setKeepScreenOn(enabled: Boolean) = update { putBoolean(KEY_KEEP_SCREEN_ON, enabled) }
    fun setAutoSyncOnPause(enabled: Boolean) = update { putBoolean(KEY_AUTO_SYNC_ON_PAUSE, enabled) }
    fun setGbModel(model: String) = update { putString(KEY_GB_MODEL, model) }
    fun setGbPaletteIndex(index: Int) = update { putInt(KEY_GB_PALETTE_INDEX, index) }
    fun setSgbBorders(enabled: Boolean) = update { putBoolean(KEY_SGB_BORDERS, enabled) }
    fun setRewindEnabled(enabled: Boolean) = update { putBoolean(KEY_REWIND_ENABLED, enabled) }
    fun setSolarLevel(level: Int) = update { putInt(KEY_SOLAR_LEVEL, level.coerceIn(0, 10)) }

    fun setAutoHideTouchOnGamepad(enabled: Boolean) = update { putBoolean(KEY_AUTO_HIDE_GAMEPAD, enabled) }
    fun setGamepadButtonMapping(keyBit: Int, keyCode: Int) = update {
        val updated = LinkedHashMap(readGamepadKeyMap())
        updated[keyBit] = keyCode
        val obj = JSONObject()
        for ((k, v) in updated) obj.put(k.toString(), v)
        putString(KEY_GAMEPAD_KEY_MAP, obj.toString())
    }
    fun resetGamepadKeyMap() = update { remove(KEY_GAMEPAD_KEY_MAP) }

    fun setUseVirtualJoystick(enabled: Boolean) = update { putBoolean(KEY_USE_VIRTUAL_JOYSTICK, enabled) }
    fun setTouchAutoHideSeconds(seconds: Int) = update { putInt(KEY_TOUCH_AUTO_HIDE_SECONDS, seconds) }
    fun setLibraryViewMode(mode: String) = update { putString(KEY_LIBRARY_VIEW_MODE, mode) }
    fun setResumeLastGame(enabled: Boolean) = update { putBoolean(KEY_RESUME_LAST_GAME, enabled) }
    fun setLastPlayedRomId(romId: String?) = update {
        if (romId == null) remove(KEY_LAST_PLAYED_ROM_ID) else putString(KEY_LAST_PLAYED_ROM_ID, romId)
    }
    fun setThemeMode(mode: String) = update { putString(KEY_THEME_MODE, mode) }
    fun setOrientationLock(lock: String) = update { putString(KEY_ORIENTATION_LOCK, lock) }
    fun setPortraitScaleMode(mode: String) = update { putString(KEY_PORTRAIT_SCALE_MODE, mode) }
    fun setLandscapeScaleMode(mode: String) = update { putString(KEY_LANDSCAPE_SCALE_MODE, mode) }

    fun getLastSyncedHash(baseName: String): String? =
        prefs.getString("sync_hash_$baseName", null)

    fun getLastSyncedSafMtime(baseName: String): Long =
        prefs.getLong("sync_mtime_$baseName", 0L)

    fun setSyncMeta(baseName: String, hash: String, safMtime: Long) {
        prefs.edit()
            .putString("sync_hash_$baseName", hash)
            .putLong("sync_mtime_$baseName", safMtime)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "mgba_android_prefs"
        private const val KEY_ROM_FOLDERS = "rom_folders"
        private const val KEY_SAVE_SYNC_URI = "save_sync_uri"
        private const val KEY_SAVE_SYNC_LABEL = "save_sync_label"
        private const val KEY_USE_BIOS = "use_bios"
        private const val KEY_SKIP_BIOS = "skip_bios"
        private const val KEY_BIOS_NAME = "bios_name"
        private const val KEY_BIOS_SHA1 = "bios_sha1"
        private const val KEY_BIOS_RETAIL = "bios_retail"
        private const val KEY_AUDIO_ENABLED = "audio_enabled"
        private const val KEY_MUTE_ON_FF = "mute_on_ff"
        private const val KEY_FF_SPEED = "ff_speed"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_NEAREST_FILTER = "nearest_filter"
        private const val KEY_SHADER_FILTER = "shader_filter"
        private const val KEY_LCD_GRID = "lcd_grid"
        private const val KEY_GBA_COLOR_CORRECTION = "gba_color_correction"
        private const val KEY_VSYNC = "vsync_enabled"
        private const val KEY_CONTROL_OPACITY = "control_opacity"
        private const val KEY_BUTTON_SCALE = "button_scale"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_AUTO_SYNC_ON_PAUSE = "auto_sync_on_pause"
        private const val KEY_GB_MODEL = "gb_model"
        private const val KEY_GB_PALETTE_INDEX = "gb_palette_index"
        private const val KEY_SGB_BORDERS = "sgb_borders"
        private const val KEY_REWIND_ENABLED = "rewind_enabled"
        private const val KEY_SOLAR_LEVEL = "solar_level"
        private const val KEY_AUTO_HIDE_GAMEPAD = "auto_hide_touch_gamepad"
        private const val KEY_GAMEPAD_KEY_MAP = "gamepad_key_map_json"
        private const val KEY_USE_VIRTUAL_JOYSTICK = "use_virtual_joystick"
        private const val KEY_TOUCH_AUTO_HIDE_SECONDS = "touch_auto_hide_seconds"
        private const val KEY_LIBRARY_VIEW_MODE = "library_view_mode"
        private const val KEY_RESUME_LAST_GAME = "resume_last_game"
        private const val KEY_LAST_PLAYED_ROM_ID = "last_played_rom_id"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ORIENTATION_LOCK = "orientation_lock"
        private const val KEY_PORTRAIT_SCALE_MODE = "portrait_scale_mode"
        private const val KEY_LANDSCAPE_SCALE_MODE = "landscape_scale_mode"
    }
}
