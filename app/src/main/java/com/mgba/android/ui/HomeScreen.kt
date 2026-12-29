package com.mgba.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mgba.android.R
import com.mgba.android.data.RomEntry
import com.mgba.android.data.RomLibrary
import com.mgba.android.data.RomPlatform
import com.mgba.android.data.SaveStateManager
import com.mgba.android.data.SettingsState
import com.mgba.android.ui.theme.AccentAmber
import com.mgba.android.ui.theme.AccentCyan
import com.mgba.android.ui.theme.AccentEmerald
import com.mgba.android.ui.theme.AccentViolet
import com.mgba.android.ui.theme.BgDeep
import com.mgba.android.ui.theme.OutlineSubtle
import com.mgba.android.ui.theme.SurfaceCard
import com.mgba.android.ui.theme.SurfaceElevated
import com.mgba.android.ui.theme.TextMuted
import com.mgba.android.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    roms: List<RomEntry>,
    romLibrary: RomLibrary,
    saveStateManager: SaveStateManager,
    settings: SettingsState,
    coreVersion: String,
    statusMessage: String?,
    onAddRomFolder: () -> Unit,
    onRescanFolders: () -> Unit,
    onPlayRom: (RomEntry) -> Unit,
    onDeleteLegacyRom: (RomEntry) -> Unit,
    onRenameRom: (RomEntry, String) -> Unit,
    onPickCustomCover: (RomEntry) -> Unit,
    onRemoveCustomCover: (RomEntry) -> Unit,
    onPinShortcut: (RomEntry) -> Unit,
    onToggleViewMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickSyncFolder: () -> Unit,
    onPickBios: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<RomEntry?>(null) }
    var optionsRom by remember { mutableStateOf<RomEntry?>(null) }
    var renamingRom by remember { mutableStateOf<RomEntry?>(null) }
    var selectedFilter by remember { mutableStateOf<RomPlatform?>(null) }
    val coverRevision by romLibrary.coverRevision.collectAsState()
    val isGrid = settings.libraryViewMode.uppercase() != "LIST"

    val countsByPlatform = remember(roms) {
        roms.groupingBy { it.platform }.eachCount()
    }
    val filteredRoms = remember(roms, selectedFilter) {
        if (selectedFilter == null) roms else roms.filter { it.platform == selectedFilter }
    }

    Scaffold(
        containerColor = BgDeep,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgDeep,
                    titleContentColor = TextPrimary,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(listOf(AccentViolet, AccentCyan))
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_gamepad),
                                contentDescription = null,
                                tint = Color(0xFF0A0B14),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Pocket Boy",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Text(
                                text = "Powered by libmgba $coreVersion • GBA / GB / GBC",
                                fontSize = 11.sp,
                                color = TextMuted,
                            )
                        }
                    }
                },
                actions = {
                    if (roms.isNotEmpty()) {
                        IconButton(onClick = onToggleViewMode) {
                            Icon(
                                painter = painterResource(
                                    if (isGrid) R.drawable.ic_view_list else R.drawable.ic_grid_view
                                ),
                                contentDescription = if (isGrid) "Switch to list view" else "Switch to grid view",
                                tint = TextPrimary,
                            )
                        }
                    }
                    if (settings.romFolders.isNotEmpty()) {
                        IconButton(onClick = onRescanFolders) {
                            Icon(
                                painter = painterResource(R.drawable.ic_refresh),
                                contentDescription = "Rescan ROM folders",
                                tint = TextPrimary,
                            )
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = "Settings",
                            tint = TextPrimary,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            if (roms.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onAddRomFolder,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null) },
                    text = { Text("Add Folder", fontWeight = FontWeight.SemiBold) },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusPill(
                    iconRes = if (settings.saveSyncTreeUri != null) R.drawable.ic_cloud_done else R.drawable.ic_cloud_off,
                    label = if (settings.saveSyncTreeUri != null) {
                        "Sync: ${settings.saveSyncFolderLabel ?: "On"}"
                    } else {
                        ".sav Sync"
                    },
                    accent = if (settings.saveSyncTreeUri != null) AccentEmerald else TextMuted,
                    onClick = onPickSyncFolder,
                )
                StatusPill(
                    iconRes = R.drawable.ic_memory,
                    label = if (settings.biosFileName != null && settings.useBios) {
                        if (settings.biosIsRetail) "BIOS: Retail" else "BIOS: Custom"
                    } else {
                        "BIOS: HLE"
                    },
                    accent = if (settings.biosFileName != null && settings.useBios) AccentCyan else TextMuted,
                    onClick = onPickBios,
                )
                StatusPill(
                    iconRes = R.drawable.ic_schedule,
                    label = "RTC: Live",
                    accent = AccentAmber,
                    onClick = onOpenSettings,
                )
            }

            if (!statusMessage.isNullOrBlank()) {
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = statusMessage,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            if (roms.isEmpty()) {
                EmptyLibraryState(
                    onAddRomFolder = onAddRomFolder,
                    onPickSyncFolder = onPickSyncFolder,
                    hasSyncFolder = settings.saveSyncTreeUri != null,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformFilterChip(
                        label = "All (${roms.size})",
                        selected = selectedFilter == null,
                        onClick = { selectedFilter = null },
                    )
                    RomPlatform.entries.forEach { plat ->
                        val count = countsByPlatform[plat] ?: 0
                        PlatformFilterChip(
                            label = if (count > 0) "${plat.label} ($count)" else plat.label,
                            selected = selectedFilter == plat,
                            onClick = {
                                selectedFilter = if (selectedFilter == plat) null else plat
                            },
                        )
                    }
                }

                if (filteredRoms.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 32.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No ${selectedFilter?.label ?: ""} games found",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { selectedFilter = null }) {
                            Text("Show all games", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else if (isGrid) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = 96.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(filteredRoms, key = { it.id }) { rom ->
                            RomGridCard(
                                rom = rom,
                                romLibrary = romLibrary,
                                saveStateManager = saveStateManager,
                                coverRevision = coverRevision,
                                onPlay = { onPlayRom(rom) },
                                onOpenOptions = { optionsRom = rom },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = 96.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filteredRoms, key = { it.id }) { rom ->
                            RomListRow(
                                rom = rom,
                                romLibrary = romLibrary,
                                saveStateManager = saveStateManager,
                                coverRevision = coverRevision,
                                onPlay = { onPlayRom(rom) },
                                onOpenOptions = { optionsRom = rom },
                            )
                        }
                    }
                }
            }
        }
    }

    optionsRom?.let { rom ->
        val hasCustomCover = remember(rom.baseName, coverRevision) { romLibrary.hasCustomCover(rom) }
        AlertDialog(
            onDismissRequest = { optionsRom = null },
            containerColor = SurfaceElevated,
            title = {
                Text(
                    text = rom.displayName,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    GameOptionRow(R.drawable.ic_play_arrow, "Play game") {
                        optionsRom = null
                        onPlayRom(rom)
                    }
                    HorizontalDivider(color = OutlineSubtle.copy(alpha = 0.6f))
                    GameOptionRow(R.drawable.ic_edit, "Rename game") {
                        optionsRom = null
                        renamingRom = rom
                    }
                    GameOptionRow(R.drawable.ic_image, "Set custom cover") {
                        optionsRom = null
                        onPickCustomCover(rom)
                    }
                    if (hasCustomCover) {
                        GameOptionRow(R.drawable.ic_delete_outline, "Remove custom cover") {
                            optionsRom = null
                            onRemoveCustomCover(rom)
                        }
                    }
                    GameOptionRow(R.drawable.ic_push_pin, "Pin shortcut to home screen") {
                        optionsRom = null
                        onPinShortcut(rom)
                    }
                    if (rom.isLocalLegacy) {
                        HorizontalDivider(color = OutlineSubtle.copy(alpha = 0.6f))
                        GameOptionRow(
                            R.drawable.ic_delete_outline,
                            "Remove local copy",
                            tint = MaterialTheme.colorScheme.error,
                        ) {
                            optionsRom = null
                            pendingDelete = rom
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { optionsRom = null }) {
                    Text("Close", color = TextMuted)
                }
            },
        )
    }

    renamingRom?.let { rom ->
        var text by remember(rom.id) { mutableStateOf(rom.displayName) }
        AlertDialog(
            onDismissRequest = { renamingRom = null },
            containerColor = SurfaceElevated,
            title = { Text("Rename game", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Display title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = { text = rom.baseName },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Reset to filename", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameRom(rom, text)
                    renamingRom = null
                }) {
                    Text("Save", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingRom = null }) {
                    Text("Cancel", color = TextMuted)
                }
            },
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = SurfaceElevated,
            title = { Text("Remove copied ROM?", color = TextPrimary) },
            text = {
                Text(
                    "Delete the local copy of \"${entry.displayName}\" from app data to free space? Your .sav files are kept safe.",
                    color = TextMuted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteLegacyRom(entry)
                    pendingDelete = null
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel", color = TextPrimary)
                }
            },
        )
    }
}

@Composable
private fun GameOptionRow(
    @DrawableRes iconRes: Int,
    label: String,
    tint: Color = TextPrimary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (tint == TextPrimary) MaterialTheme.colorScheme.primary else tint,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(text = label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun rememberRomArtwork(
    rom: RomEntry,
    romLibrary: RomLibrary,
    saveStateManager: SaveStateManager,
    coverRevision: Int,
): Pair<Bitmap?, Boolean> {
    val pair by produceState<Pair<Bitmap?, Boolean>>(
        initialValue = null to false,
        rom.baseName,
        rom.lastPlayedMs,
        coverRevision,
    ) {
        value = withContext(Dispatchers.IO) {
            val customFile = romLibrary.customCoverFile(rom.baseName)
            if (customFile.exists()) {
                val bmp = runCatching { BitmapFactory.decodeFile(customFile.absolutePath) }.getOrNull()
                if (bmp != null) return@withContext bmp to true
            }
            val thumbFile = saveStateManager.latestThumbnailFile(rom.baseName) ?: return@withContext null to false
            runCatching { BitmapFactory.decodeFile(thumbFile.absolutePath) }.getOrNull() to false
        }
    }
    return pair
}

@Composable
private fun PlatformFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = SurfaceCard,
            labelColor = TextMuted,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = OutlineSubtle,
            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
            borderWidth = 1.dp,
        ),
    )
}

@Composable
private fun StatusPill(
    @DrawableRes iconRes: Int,
    label: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        color = SurfaceCard,
        shape = CircleShape,
        border = BorderStroke(1.dp, OutlineSubtle),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                fontSize = 12.sp,
                color = TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RomListRow(
    rom: RomEntry,
    romLibrary: RomLibrary,
    saveStateManager: SaveStateManager,
    coverRevision: Int,
    onPlay: () -> Unit,
    onOpenOptions: () -> Unit,
) {
    val badgeColor = when (rom.platform) {
        RomPlatform.GBA -> AccentViolet
        RomPlatform.GBC -> AccentCyan
        RomPlatform.GB -> AccentEmerald
    }
    val (bmp, isCustomCover) = rememberRomArtwork(rom, romLibrary, saveStateManager, coverRevision)
    val metaText = rememberRomMeta(rom)

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, OutlineSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onOpenOptions,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0D101B)),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = rom.displayName,
                        contentScale = ContentScale.Crop,
                        filterQuality = if (isCustomCover) FilterQuality.Medium else FilterQuality.None,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CartridgeBanner(platform = rom.platform, accent = badgeColor)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rom.displayName,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = rom.platform.label,
                        color = badgeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    if (rom.hasRtc) {
                        Text(
                            text = "RTC",
                            color = AccentAmber,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = metaText,
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onOpenOptions,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_more_vert),
                    contentDescription = "Game options",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RomGridCard(
    rom: RomEntry,
    romLibrary: RomLibrary,
    saveStateManager: SaveStateManager,
    coverRevision: Int,
    onPlay: () -> Unit,
    onOpenOptions: () -> Unit,
) {
    val badgeColor = when (rom.platform) {
        RomPlatform.GBA -> AccentViolet
        RomPlatform.GBC -> AccentCyan
        RomPlatform.GB -> AccentEmerald
    }
    val (bmp, isCustomCover) = rememberRomArtwork(rom, romLibrary, saveStateManager, coverRevision)
    val metaText = rememberRomMeta(rom)

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, OutlineSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onOpenOptions,
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top artwork: custom cover, latest save-state screenshot, or styled cartridge banner.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 2f)
                    .background(BgDeep),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = rom.displayName,
                        contentScale = ContentScale.Crop,
                        filterQuality = if (isCustomCover) FilterQuality.Medium else FilterQuality.None,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x99000000), Color.Transparent)
                                )
                            ),
                    )
                } else {
                    CartridgeBanner(
                        platform = rom.platform,
                        accent = badgeColor,
                    )
                }

                // System badge (top-left)
                Surface(
                    color = Color(0xCC0D101B),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                ) {
                    Text(
                        text = rom.platform.label,
                        color = badgeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                // RTC badge + Options button cluster (top-right)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (rom.hasRtc) {
                        Surface(
                            color = Color(0xCC1E170A),
                            shape = RoundedCornerShape(7.dp),
                            border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = "RTC",
                                color = AccentAmber,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Surface(
                        color = Color(0xAA0D101B),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenOptions),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_more_vert),
                                contentDescription = "Game options",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            // Bottom metadata area
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 10.dp),
            ) {
                Text(
                    text = rom.displayName,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = metaText,
                        fontSize = 11.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (rom.isLocalLegacy) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "LOCAL",
                            color = AccentCyan,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberRomMeta(rom: RomEntry): String {
    val sizeLabel = remember(rom.sizeBytes) {
        when {
            rom.sizeBytes <= 0L -> ""
            rom.sizeBytes >= 1024L * 1024L -> "%.1f MB".format(rom.sizeBytes / (1024.0 * 1024.0))
            else -> "${rom.sizeBytes / 1024L} KB"
        }
    }
    val lastPlayed = remember(rom.lastPlayedMs) {
        if (rom.lastPlayedMs > 0L) {
            DateUtils.getRelativeTimeSpanString(rom.lastPlayedMs).toString()
        } else {
            "Unplayed"
        }
    }
    return remember(sizeLabel, lastPlayed, rom.lastPlayedMs) {
        if (sizeLabel.isNotEmpty() && rom.lastPlayedMs > 0L) {
            "$sizeLabel • $lastPlayed"
        } else if (sizeLabel.isNotEmpty()) {
            "$sizeLabel • New"
        } else {
            lastPlayed
        }
    }
}

@Composable
private fun CartridgeBanner(
    platform: RomPlatform,
    accent: Color,
) {
    val bgTop = accent.copy(alpha = 0.24f)
    val bgBottom = Color(0xFF10131F)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom))),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            repeat(2) {
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.22f)),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.72f)
                .aspectRatio(2.0f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF1B2032),
                            accent.copy(alpha = 0.18f),
                        )
                    )
                )
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_gamepad),
                    contentDescription = null,
                    tint = accent.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = when (platform) {
                        RomPlatform.GBA -> "GAME BOY ADVANCE"
                        RomPlatform.GBC -> "GAME BOY COLOR"
                        RomPlatform.GB -> "GAME BOY"
                    },
                    color = accent.copy(alpha = 0.9f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(0.55f)
                .height(3.dp)
                .background(accent.copy(alpha = 0.28f), RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
        )
    }
}

@Composable
private fun EmptyLibraryState(
    onAddRomFolder: () -> Unit,
    onPickSyncFolder: () -> Unit,
    hasSyncFolder: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_gamepad),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Choose your ROM folders",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Games (.gba, .gb, .gbc, .zip) are scanned in place without copying them into app data.",
            fontSize = 14.sp,
            color = TextMuted,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onAddRomFolder,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
        ) {
            Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add ROM Folder", fontWeight = FontWeight.Bold)
        }
        if (!hasSyncFolder) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onPickSyncFolder) {
                Icon(
                    painterResource(R.drawable.ic_cloud_done),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Set Desktop .sav Sync Folder", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
