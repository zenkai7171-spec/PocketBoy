package com.mgba.android.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

enum class RomPlatform(val label: String) {
    GBA("GBA"),
    GB("GB"),
    GBC("GBC"),
}

data class RomEntry(
    val id: String,
    val fileName: String,
    val baseName: String,
    val displayName: String,
    val platform: RomPlatform,
    val sizeBytes: Long,
    val sourceUri: String,
    val isZip: Boolean = false,
    val lastPlayedMs: Long = 0L,
    val hasRtc: Boolean = false,
    val isLocalLegacy: Boolean = false,
    val parentTreeUri: String = "",
    val parentDocId: String = "",
    val customTitle: String = "",
)

class RomLibrary(
    private val context: Context,
    private val settings: AppSettings,
) {
    private val legacyRomsDir = File(context.filesDir, "roms")
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "rom_library.json")
    private val cacheRomDir = File(context.cacheDir, "active_rom").apply { mkdirs() }

    private val _roms = MutableStateFlow(loadIndex())
    val roms: StateFlow<List<RomEntry>> = _roms.asStateFlow()

    private val _coverRevision = MutableStateFlow(0)
    val coverRevision: StateFlow<Int> = _coverRevision.asStateFlow()

    /**
     * Scans all configured SAF folders recursively in place (zero ROM bytes copied to App Data)
     * plus keeps any previously imported local ROMs until removed.
     */
    fun scanAllFolders(): Int {
        val prevById = _roms.value.associateBy { it.id }
        val discovered = LinkedHashMap<String, RomEntry>()

        // 1. Scan configured SAF folders in place using fast DocumentsContract cursor queries.
        for (folder in settings.state.value.romFolders) {
            val treeUri = runCatching { Uri.parse(folder.uri) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            scanFolderRecursive(treeUri, rootDocId, depth = 0, out = discovered, prevById = prevById)
        }

        // 2. Keep any legacy ROMs that were copied into filesDir/roms earlier.
        if (legacyRomsDir.exists()) {
            legacyRomsDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val lower = file.name.lowercase()
                val isZip = lower.endsWith(".zip")
                val id = "local:${file.name}"
                if (discovered.values.any { it.fileName.equals(file.name, ignoreCase = true) }) return@forEach
                val prev = prevById[id] ?: prevById[file.name]
                val platform = if (isZip) {
                    if (prev != null && prev.isZip && prev.sizeBytes == file.length()) {
                        prev.platform
                    } else {
                        detectPlatformInZip(Uri.fromFile(file)) ?: return@forEach
                    }
                } else {
                    detectRomPlatform(lower) ?: return@forEach
                }
                val baseName = file.nameWithoutExtension
                val customTitle = prev?.customTitle ?: ""
                discovered[id] = RomEntry(
                    id = id,
                    fileName = file.name,
                    baseName = baseName,
                    displayName = customTitle.ifBlank { baseName },
                    platform = platform,
                    sizeBytes = file.length(),
                    sourceUri = Uri.fromFile(file).toString(),
                    isZip = isZip,
                    lastPlayedMs = prev?.lastPlayedMs ?: 0L,
                    hasRtc = prev?.hasRtc ?: false,
                    isLocalLegacy = true,
                    customTitle = customTitle,
                )
            }
        }

        val sorted = discovered.values.sortedWith(
            compareByDescending<RomEntry> { it.lastPlayedMs }
                .thenBy { it.displayName.lowercase() }
        )
        persist(sorted)
        return sorted.size
    }

    /**
     * Opens a ROM file descriptor directly from SAF for zero-copy loading in libmgba.
     * Caller transfers FD ownership to nativeLoadRomFd (or closes it on failure).
     */
    fun openRomFd(entry: RomEntry): Int {
        if (entry.isZip) return -1
        val uri = Uri.parse(entry.sourceUri)
        val pfd = if (entry.isLocalLegacy) {
            android.os.ParcelFileDescriptor.open(
                File(uri.path ?: return -1),
                android.os.ParcelFileDescriptor.MODE_READ_ONLY,
            )
        } else {
            context.contentResolver.openFileDescriptor(uri, "r") ?: return -1
        }
        return pfd.detachFd()
    }

    /**
     * Looks for a matching `<romBaseName>.ips` or `<romBaseName>.ups` file next to the ROM
     * (case-insensitive) and returns Pair(fileName, detachedReadOnlyFd). Never modifies the ROM.
     */
    fun openMatchingPatchFd(entry: RomEntry): Pair<String, Int>? {
        val targets = listOf("${entry.baseName}.ips", "${entry.baseName}.ups")
        if (entry.isLocalLegacy) {
            for (target in targets) {
                val match = legacyRomsDir.listFiles()?.firstOrNull {
                    it.isFile && it.name.equals(target, ignoreCase = true)
                }
                if (match != null) {
                    val pfd = runCatching {
                        android.os.ParcelFileDescriptor.open(
                            match,
                            android.os.ParcelFileDescriptor.MODE_READ_ONLY,
                        )
                    }.getOrNull() ?: continue
                    return match.name to pfd.detachFd()
                }
            }
            return null
        }

        val treeStr = entry.parentTreeUri
        val parentDoc = entry.parentDocId
        if (treeStr.isBlank() || parentDoc.isBlank()) return null

        val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull() ?: return null
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDoc)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )

        return runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (targets.any { it.equals(name, ignoreCase = true) }) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val pfd = context.contentResolver.openFileDescriptor(docUri, "r") ?: continue
                        return@runCatching name to pfd.detachFd()
                    }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Extracts a single-ROM .zip archive into disposable cacheDir (never permanent App Data).
     */
    fun extractZipToCache(entry: RomEntry): File? {
        cleanCachedRom()
        val uri = Uri.parse(entry.sourceUri)
        val stream = context.contentResolver.openInputStream(uri) ?: return null
        stream.use { input ->
            ZipInputStream(input).use { zip ->
                var zipEntry = zip.nextEntry
                while (zipEntry != null) {
                    if (!zipEntry.isDirectory) {
                        val leaf = zipEntry.name.substringAfterLast('/')
                        val platform = detectRomPlatform(leaf.lowercase())
                        if (platform != null) {
                            val ext = leaf.substringAfterLast('.', "gba")
                            val outFile = File(cacheRomDir, "rom.$ext")
                            FileOutputStream(outFile).use { out -> zip.copyTo(out) }
                            zip.closeEntry()
                            return outFile
                        }
                    }
                    zip.closeEntry()
                    zipEntry = zip.nextEntry
                }
            }
        }
        return null
    }

    fun cleanCachedRom() {
        cacheRomDir.listFiles()?.forEach { it.delete() }
    }

    fun renameRom(entryId: String, newName: String) {
        val cleaned = newName.trim()
        val updated = _roms.value.map { entry ->
            if (entry.id == entryId) {
                val effective = cleaned.ifBlank { entry.baseName }
                entry.copy(
                    displayName = effective,
                    customTitle = if (cleaned.isBlank() || cleaned == entry.baseName) "" else cleaned,
                )
            } else {
                entry
            }
        }.sortedWith(
            compareByDescending<RomEntry> { it.lastPlayedMs }
                .thenBy { it.displayName.lowercase() }
        )
        persist(updated)
    }

    fun customCoverFile(baseName: String): File {
        val safe = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(coversDir, "$safe.jpg")
    }

    fun hasCustomCover(entry: RomEntry): Boolean = customCoverFile(entry.baseName).exists()

    fun importCustomCover(entry: RomEntry, uri: Uri): Boolean {
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return@runCatching false

            val maxDim = 512
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@runCatching false

            val target = customCoverFile(entry.baseName)
            FileOutputStream(target).use { out ->
                decoded.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
            }
            decoded.recycle()
            _coverRevision.value += 1
            true
        }.getOrDefault(false)
    }

    fun removeCustomCover(entry: RomEntry) {
        val f = customCoverFile(entry.baseName)
        if (f.exists()) {
            f.delete()
            _coverRevision.value += 1
        }
    }

    fun markPlayed(entryId: String, hasRtc: Boolean? = null, detectedPlatform: RomPlatform? = null) {
        val now = System.currentTimeMillis()
        val updated = _roms.value.map { entry ->
            if (entry.id == entryId) {
                entry.copy(
                    lastPlayedMs = now,
                    hasRtc = hasRtc ?: entry.hasRtc,
                    platform = detectedPlatform ?: entry.platform,
                )
            } else {
                entry
            }
        }.sortedWith(
            compareByDescending<RomEntry> { it.lastPlayedMs }
                .thenBy { it.displayName.lowercase() }
        )
        persist(updated)
    }

    /**
     * Deletes a legacy copied ROM from private storage to reclaim App Data.
     * For SAF in-place ROMs, this never touches the user's file.
     */
    fun removeLegacyCopy(entryId: String) {
        val entry = _roms.value.find { it.id == entryId } ?: return
        if (entry.isLocalLegacy) {
            File(legacyRomsDir, entry.fileName).delete()
            persist(_roms.value.filterNot { it.id == entryId })
        }
    }

    fun legacyStorageBytes(): Long {
        if (!legacyRomsDir.exists()) return 0L
        return legacyRomsDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun clearAllLegacyCopies(): Long {
        val freed = legacyStorageBytes()
        legacyRomsDir.listFiles()?.forEach { if (it.isFile) it.delete() }
        persist(_roms.value.filterNot { it.isLocalLegacy })
        return freed
    }

    private fun scanFolderRecursive(
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        out: MutableMap<String, RomEntry>,
        prevById: Map<String, RomEntry>,
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)

                    if (name.startsWith('.')) continue

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanFolderRecursive(treeUri, docId, depth + 1, out, prevById)
                    } else {
                        val lower = name.lowercase()
                        val isZip = lower.endsWith(".zip")
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val id = docUri.toString()
                        val prev = prevById[id]
                        val platform = if (isZip) {
                            if (prev != null && prev.isZip && prev.sizeBytes == size && size > 0L) {
                                prev.platform
                            } else {
                                detectPlatformInZip(docUri) ?: continue
                            }
                        } else {
                            detectRomPlatform(lower) ?: continue
                        }
                        val baseName = name.substringBeforeLast('.')
                        val customTitle = prev?.customTitle ?: ""
                        out[id] = RomEntry(
                            id = id,
                            fileName = name,
                            baseName = baseName,
                            displayName = customTitle.ifBlank { baseName },
                            platform = platform,
                            sizeBytes = size,
                            sourceUri = id,
                            isZip = isZip,
                            lastPlayedMs = prev?.lastPlayedMs ?: 0L,
                            hasRtc = prev?.hasRtc ?: false,
                            isLocalLegacy = false,
                            parentTreeUri = treeUri.toString(),
                            parentDocId = parentDocId,
                            customTitle = customTitle,
                        )
                    }
                }
            }
        }
    }

    private fun detectPlatformInZip(uri: Uri): RomPlatform? {
        return runCatching {
            val stream = if (uri.scheme == "file") {
                uri.path?.let { File(it).inputStream() }
            } else {
                context.contentResolver.openInputStream(uri)
            } ?: return@runCatching null
            stream.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val leaf = entry.name.substringAfterLast('/')
                            val detected = detectRomPlatform(leaf.lowercase())
                            if (detected != null) {
                                zip.closeEntry()
                                return@runCatching detected
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun detectRomPlatform(lowerName: String): RomPlatform? = detectPlatformByExtension(lowerName)

    private fun loadIndex(): List<RomEntry> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val fileName = o.getString("fileName")
                    val legacy = o.optBoolean("isLocalLegacy", !o.has("sourceUri"))
                    val sourceUri = o.optString("sourceUri", "")
                    val id = o.optString("id", if (legacy) "local:$fileName" else sourceUri)
                    if (legacy) {
                        val f = File(legacyRomsDir, fileName)
                        if (!f.exists()) continue
                        val plat = runCatching { RomPlatform.valueOf(o.getString("platform")) }.getOrNull() ?: continue
                        val base = o.optString("baseName", f.nameWithoutExtension)
                        val customTitle = o.optString("customTitle", "")
                        add(
                            RomEntry(
                                id = id,
                                fileName = fileName,
                                baseName = base,
                                displayName = customTitle.ifBlank { o.optString("displayName", base) },
                                platform = plat,
                                sizeBytes = f.length(),
                                sourceUri = Uri.fromFile(f).toString(),
                                isZip = o.optBoolean("isZip", false),
                                lastPlayedMs = o.optLong("lastPlayedMs", 0L),
                                hasRtc = o.optBoolean("hasRtc", false),
                                isLocalLegacy = true,
                                customTitle = customTitle,
                            )
                        )
                    } else if (sourceUri.isNotBlank()) {
                        val plat = runCatching { RomPlatform.valueOf(o.getString("platform")) }.getOrNull() ?: continue
                        val base = o.optString("baseName", fileName.substringBeforeLast('.'))
                        val customTitle = o.optString("customTitle", "")
                        add(
                            RomEntry(
                                id = id,
                                fileName = fileName,
                                baseName = base,
                                displayName = customTitle.ifBlank { o.optString("displayName", base) },
                                platform = plat,
                                sizeBytes = o.optLong("sizeBytes", 0L),
                                sourceUri = sourceUri,
                                isZip = o.optBoolean("isZip", false),
                                lastPlayedMs = o.optLong("lastPlayedMs", 0L),
                                hasRtc = o.optBoolean("hasRtc", false),
                                isLocalLegacy = false,
                                parentTreeUri = o.optString("parentTreeUri", ""),
                                parentDocId = o.optString("parentDocId", ""),
                                customTitle = customTitle,
                            )
                        )
                    }
                }
            }.sortedWith(
                compareByDescending<RomEntry> { it.lastPlayedMs }
                    .thenBy { it.displayName.lowercase() }
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(entries: List<RomEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("fileName", e.fileName)
                    put("baseName", e.baseName)
                    put("displayName", e.displayName)
                    put("platform", e.platform.name)
                    put("sizeBytes", e.sizeBytes)
                    put("sourceUri", e.sourceUri)
                    put("isZip", e.isZip)
                    put("lastPlayedMs", e.lastPlayedMs)
                    put("hasRtc", e.hasRtc)
                    put("isLocalLegacy", e.isLocalLegacy)
                    put("parentTreeUri", e.parentTreeUri)
                    put("parentDocId", e.parentDocId)
                    put("customTitle", e.customTitle)
                }
            )
        }
        indexFile.writeText(arr.toString())
        _roms.value = entries
    }

    companion object {
        private const val MAX_SCAN_DEPTH = 4

        internal fun detectPlatformByExtension(lowerName: String): RomPlatform? = when {
            lowerName.endsWith(".gba") || lowerName.endsWith(".agb") -> RomPlatform.GBA
            lowerName.endsWith(".gbc") || lowerName.endsWith(".cgb") -> RomPlatform.GBC
            lowerName.endsWith(".gb") || lowerName.endsWith(".dmg") -> RomPlatform.GB
            else -> null
        }
    }
}
