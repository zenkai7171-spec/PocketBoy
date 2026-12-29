package com.mgba.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mgba.android.R
import com.mgba.android.data.AppSettings
import com.mgba.android.data.RomFolder
import com.mgba.android.data.SettingsState
import com.mgba.android.emu.GbPalettePreset
import com.mgba.android.ui.theme.AccentAmber
import com.mgba.android.ui.theme.AccentViolet
import com.mgba.android.ui.theme.BgDeep
import com.mgba.android.ui.theme.OutlineSubtle
import com.mgba.android.ui.theme.SurfaceCard
import com.mgba.android.ui.theme.SurfaceElevated
import com.mgba.android.ui.theme.TextMuted
import com.mgba.android.ui.theme.TextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: SettingsState,
    appSettings: AppSettings,
    coreVersion: String,
    legacyCopyBytes: Long,
    gbPalettePresets: List<GbPalettePreset>,
    onGbPaletteSelected: (Int) -> Unit,
    onSgbBordersChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    onAddRomFolder: () -> Unit,
    onRemoveRomFolder: (String) -> Unit,
    onClearLegacyCopies: () -> Unit,
    onPickSyncFolder: () -> Unit,
    onClearSyncFolder: () -> Unit,
    onPickBios: () -> Unit,
    onClearBios: () -> Unit,
) {
    var pendingRemoveFolder by remember { mutableStateOf<RomFolder?>(null) }
    var paletteDialogOpen by remember { mutableStateOf(false) }
    val hasBios = settings.biosFileName != null

    val tonalButtonColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    val outlinedButtonBorder = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.45f))
    val outlinedButtonColors = ButtonDefaults.outlinedButtonColors(
        contentColor = MaterialTheme.colorScheme.primary,
    )
    val buttonShape = RoundedCornerShape(10.dp)

    Scaffold(
        containerColor = BgDeep,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgDeep,
                    titleContentColor = TextPrimary,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "Back",
                            tint = TextPrimary,
                        )
                    }
                },
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SettingsSection(title = "ROM Folders (In-Place)") {
                    if (settings.romFolders.isEmpty()) {
                        Text(
                            text = "No folders selected. Choose folders containing your GB, GBC, or GBA ROMs — files are read directly without inflating app data.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                    } else {
                        settings.romFolders.forEachIndexed { index, folder ->
                            if (index > 0) RowDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_folder_open),
                                    contentDescription = null,
                                    tint = AccentViolet,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = folder.label,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { pendingRemoveFolder = folder },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_delete_outline),
                                        contentDescription = "Remove folder",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onAddRomFolder,
                        colors = tonalButtonColors,
                        shape = buttonShape,
                    ) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add ROM Folder")
                    }
                    if (legacyCopyBytes > 0L) {
                        RowDivider(verticalPadding = 10.dp)
                        val mb = "%.1f MB".format(legacyCopyBytes / (1024.0 * 1024.0))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Legacy copied ROMs ($mb)", color = AccentAmber, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text("Clear old private ROM copies to shrink App Data. Saves are kept.", color = TextMuted, fontSize = 11.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onClearLegacyCopies,
                                colors = outlinedButtonColors,
                                border = outlinedButtonBorder,
                                shape = buttonShape,
                            ) {
                                Text("Clean", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item {
                SettingsSection(title = "Desktop mGBA Save Sync (.sav)") {
                    if (settings.saveSyncTreeUri != null) {
                        SelectedBadgeRow(
                            primaryText = settings.saveSyncFolderLabel ?: "Sync Folder",
                            secondaryText = "Ready for desktop mGBA .sav sync",
                        )
                    } else {
                        Text(
                            text = "No folder selected. Choose a Syncthing, Drive, or local folder shared with desktop mGBA.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onPickSyncFolder,
                            colors = tonalButtonColors,
                            shape = buttonShape,
                        ) {
                            Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (settings.saveSyncTreeUri != null) "Change Folder" else "Choose Folder")
                        }
                        if (settings.saveSyncTreeUri != null) {
                            OutlinedButton(
                                onClick = onClearSyncFolder,
                                colors = outlinedButtonColors,
                                border = outlinedButtonBorder,
                                shape = buttonShape,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete_outline),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Clear")
                            }
                        }
                    }
                    RowDivider(verticalPadding = 10.dp)
                    SwitchRow(
                        title = "Auto-flush & sync on pause",
                        subtitle = "Flushes SRAM and RTC footer to .sav and pushes to sync folder whenever you pause or leave the app.",
                        checked = settings.autoSyncOnPause,
                        onCheckedChange = appSettings::setAutoSyncOnPause,
                    )
                }
            }

            item {
                SettingsSection(title = "GBA BIOS (Optional)") {
                    if (hasBios) {
                        SelectedBadgeRow(
                            primaryText = settings.biosFileName.orEmpty(),
                            secondaryText = if (settings.biosIsRetail) "Verified retail BIOS" else "Custom 16 KB BIOS",
                            monoDetail = settings.biosSha1?.let { "SHA-1: ${it.take(16)}…" },
                        )
                    } else {
                        Text(
                            text = "Using mGBA's built-in HLE BIOS. You can optionally pick a 16 KB gba_bios.bin for maximum accuracy.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onPickBios,
                            colors = tonalButtonColors,
                            shape = buttonShape,
                        ) {
                            Icon(painterResource(R.drawable.ic_memory), contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (hasBios) "Replace BIOS" else "Select gba_bios.bin")
                        }
                        if (hasBios) {
                            OutlinedButton(
                                onClick = onClearBios,
                                colors = outlinedButtonColors,
                                border = outlinedButtonBorder,
                                shape = buttonShape,
                            ) {
                                Text("Remove")
                            }
                        }
                    }
                    RowDivider(verticalPadding = 10.dp)
                    SwitchRow(
                        title = "Use GBA BIOS when available",
                        subtitle = "Takes effect next time a GBA ROM is launched.",
                        checked = settings.useBios,
                        enabled = hasBios,
                        onCheckedChange = appSettings::setUseBios,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Skip BIOS boot intro",
                        subtitle = if (hasBios) {
                            "Jump directly to the game title screen."
                        } else {
                            "Load a gba_bios.bin file first to enable this option."
                        },
                        checked = settings.skipBios,
                        enabled = hasBios,
                        onCheckedChange = appSettings::setSkipBios,
                    )
                }
            }

            item {
                SettingsSection(title = "Audio & Fast-Forward") {
                    SwitchRow(
                        title = "Enable audio",
                        subtitle = "Stereo 48 kHz low-latency output.",
                        checked = settings.audioEnabled,
                        onCheckedChange = appSettings::setAudioEnabled,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Mute on fast-forward",
                        subtitle = "Automatically silence crackling audio while fast-forwarding.",
                        checked = settings.muteOnFastForward,
                        onCheckedChange = appSettings::setMuteOnFastForward,
                    )
                    RowDivider(verticalPadding = 8.dp)
                    Text("Fast-forward speed", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2 to "2×", 3 to "3×", 4 to "4×", 0 to "Max").forEach { (speed, label) ->
                            FilterChip(
                                selected = settings.fastForwardSpeed == speed,
                                onClick = { appSettings.setFastForwardSpeed(speed) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            )
                        }
                    }
                }
            }

            item {
                SettingsSection(title = "Game Boy / Game Boy Color") {
                    Text("Hardware model", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "Applies on next game launch or reset.",
                        color = TextMuted,
                        fontSize = 11.5.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("AUTO" to "Auto", "DMG" to "DMG", "CGB" to "CGB", "AGB" to "AGB").forEach { (model, label) ->
                            FilterChip(
                                selected = settings.gbModel.equals(model, ignoreCase = true),
                                onClick = { appSettings.setGbModel(model) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            )
                        }
                    }
                    RowDivider(verticalPadding = 8.dp)
                    val selectedPreset = gbPalettePresets.firstOrNull { it.index == settings.gbPaletteIndex }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { paletteDialogOpen = true }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("DMG color palette", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = selectedPreset?.name ?: "Default",
                                color = TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        if (selectedPreset != null && selectedPreset.swatch.size >= 4) {
                            PaletteSwatchRow(selectedPreset.swatch)
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(
                            onClick = { paletteDialogOpen = true },
                            colors = outlinedButtonColors,
                            border = outlinedButtonBorder,
                            shape = buttonShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("Choose", fontSize = 12.sp)
                        }
                    }
                    RowDivider()
                    SwitchRow(
                        title = "Super Game Boy borders",
                        subtitle = "Show cartridge borders on supported GB titles (256×224).",
                        checked = settings.sgbBorders,
                        onCheckedChange = onSgbBordersChanged,
                    )
                }
            }

            item {
                SettingsSection(title = "Display") {
                    SwitchRow(
                        title = "Crisp nearest-neighbor pixels",
                        subtitle = "Disable for smoother bilinear scaling.",
                        checked = settings.nearestFilter,
                        onCheckedChange = appSettings::setNearestFilter,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "LCD pixel grid overlay",
                        subtitle = "Subtle retro handheld subpixel borders.",
                        checked = settings.lcdGrid,
                        onCheckedChange = appSettings::setLcdGrid,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "GBA color correction",
                        subtitle = "Soften oversaturated colors to match original GBA LCD hardware.",
                        checked = settings.gbaColorCorrection,
                        onCheckedChange = appSettings::setGbaColorCorrection,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "VSync (display sync)",
                        subtitle = "Sets EGL swap interval on the render thread (0 during Fast-Forward). Audio sync stays master clock.",
                        checked = settings.vsyncEnabled,
                        onCheckedChange = appSettings::setVsyncEnabled,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Enable rewind buffer",
                        subtitle = "Records a ring buffer so you can hold Rewind in-game to step backward.",
                        checked = settings.rewindEnabled,
                        onCheckedChange = appSettings::setRewindEnabled,
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Keep screen awake while playing",
                        subtitle = "Prevents screen timeout during gameplay.",
                        checked = settings.keepScreenOn,
                        onCheckedChange = appSettings::setKeepScreenOn,
                    )
                }
            }

            item {
                SettingsSection(title = "Touch Controls") {
                    SwitchRow(
                        title = "Haptic feedback",
                        subtitle = "Subtle vibration on button presses.",
                        checked = settings.hapticsEnabled,
                        onCheckedChange = appSettings::setHapticsEnabled,
                    )
                    RowDivider(verticalPadding = 8.dp)
                    RoundSliderRow(
                        title = "Control opacity",
                        valueLabel = "${(settings.controlOpacity * 100).toInt()}%",
                        value = settings.controlOpacity,
                        valueRange = 0.30f..1.0f,
                        onValueChange = appSettings::setControlOpacity,
                    )
                    RowDivider(verticalPadding = 8.dp)
                    RoundSliderRow(
                        title = "Button scale",
                        valueLabel = "${(settings.buttonScale * 100).toInt()}%",
                        value = settings.buttonScale,
                        valueRange = 0.75f..1.35f,
                        onValueChange = appSettings::setButtonScale,
                    )
                }
            }

            item {
                SettingsSection(title = "About") {
                    Text(
                        text = "Powered by libmgba $coreVersion (MPL-2.0).",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Live wall-clock RTC is enabled automatically for supported GBA and GB/GBC cartridges. Battery saves (.sav) include mGBA-compatible RTC footers.",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
    }

    if (paletteDialogOpen) {
        AlertDialog(
            onDismissRequest = { paletteDialogOpen = false },
            containerColor = SurfaceElevated,
            title = { Text("DMG Color Palette", color = TextPrimary) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item {
                        val isSelected = settings.gbPaletteIndex == -1
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    onGbPaletteSelected(-1)
                                    paletteDialogOpen = false
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Default (Core)",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check_circle),
                                    contentDescription = "Selected",
                                    tint = AccentViolet,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    items(gbPalettePresets, key = { it.index }) { preset ->
                        val isSelected = settings.gbPaletteIndex == preset.index
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    onGbPaletteSelected(preset.index)
                                    paletteDialogOpen = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = preset.name,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            if (preset.swatch.size >= 4) {
                                PaletteSwatchRow(preset.swatch)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { paletteDialogOpen = false }) {
                    Text("Close", color = MaterialTheme.colorScheme.primary)
                }
            },
        )
    }

    pendingRemoveFolder?.let { folder ->
        AlertDialog(
            onDismissRequest = { pendingRemoveFolder = null },
            containerColor = SurfaceElevated,
            title = { Text("Remove ROM folder?", color = TextPrimary) },
            text = {
                Text(
                    "Stop scanning \"${folder.label}\" in Pocket Boy? Your ROM files will not be deleted from storage.",
                    color = TextMuted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveRomFolder(folder.uri)
                    pendingRemoveFolder = null
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveFolder = null }) {
                    Text("Cancel", color = TextMuted)
                }
            },
        )
    }
}

@Composable
private fun PaletteSwatchRow(colors: IntArray) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, OutlineSubtle, RoundedCornerShape(4.dp)),
    ) {
        colors.take(4).forEach { argb ->
            Box(
                modifier = Modifier
                    .size(width = 12.dp, height = 16.dp)
                    .background(Color(argb)),
            )
        }
    }
}

@Composable
private fun SelectedBadgeRow(
    primaryText: String,
    secondaryText: String,
    monoDetail: String? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_check_circle),
                contentDescription = "Configured",
                tint = AccentViolet,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = primaryText,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = secondaryText,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                )
                if (!monoDetail.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = monoDetail,
                        color = TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoundSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                valueLabel,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(4.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            interactionSource = interactionSource,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(AccentViolet),
                )
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.height(6.dp),
                    drawStopIndicator = null,
                    thumbTrackGapSize = 0.dp,
                    colors = SliderDefaults.colors(
                        activeTrackColor = AccentViolet,
                        inactiveTrackColor = OutlineSubtle,
                    ),
                )
            },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, OutlineSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = AccentViolet,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.48f)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF0D0B1E),
                checkedTrackColor = AccentViolet,
                disabledCheckedThumbColor = Color(0xFF0D0B1E).copy(alpha = 0.6f),
                disabledCheckedTrackColor = AccentViolet.copy(alpha = 0.4f),
                disabledUncheckedTrackColor = OutlineSubtle.copy(alpha = 0.5f),
            ),
        )
    }
}

@Composable
private fun RowDivider(verticalPadding: androidx.compose.ui.unit.Dp = 4.dp) {
    HorizontalDivider(
        color = OutlineSubtle.copy(alpha = 0.7f),
        thickness = 1.dp,
        modifier = Modifier.padding(vertical = verticalPadding),
    )
}
