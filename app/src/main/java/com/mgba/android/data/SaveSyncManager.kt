package com.mgba.android.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.security.MessageDigest

data class SaveSyncResult(
    val ok: Boolean,
    val message: String,
    val changed: Boolean = false,
)

/**
 * Manages local battery saves (<romBaseName>.sav) and bidirectional sync with a
 * user-selected SAF folder compatible with desktop mGBA (including RTC footers).
 */
class SaveSyncManager(
    private val context: Context,
    private val settings: AppSettings,
) {
    val savesDir = File(context.filesDir, "saves").apply { mkdirs() }

    fun localSaveFile(baseName: String): File = File(savesDir, "$baseName.sav")
    private fun localBackupFile(baseName: String): File = File(savesDir, "$baseName.sav.bak")

    fun hasSyncFolder(): Boolean = getSyncTree() != null

    fun prepareSaveBeforeLaunch(baseName: String): SaveSyncResult {
        val local = localSaveFile(baseName)
        val tree = getSyncTree()
            ?: return SaveSyncResult(ok = true, message = "Local save (no sync folder)")

        return try {
            val remote = findSaveInTree(tree, "$baseName.sav")
            if (remote == null) {
                return if (local.exists() && local.length() > 0L) {
                    pushSaveToSyncFolder(baseName, force = true)
                } else {
                    SaveSyncResult(ok = true, message = "Ready to sync new .sav on save")
                }
            }

            val remoteBytes = readUriBytes(remote.uri)
                ?: return SaveSyncResult(ok = false, message = "Could not read sync folder .sav")
            val remoteHash = sha256Hex(remoteBytes)
            val remoteMtime = remote.lastModified()

            if (!local.exists() || local.length() == 0L) {
                local.writeBytes(remoteBytes)
                settings.setSyncMeta(baseName, remoteHash, remoteMtime)
                return SaveSyncResult(ok = true, message = "Pulled .sav from sync folder", changed = true)
            }

            val localBytes = local.readBytes()
            val localHash = sha256Hex(localBytes)
            if (localHash == remoteHash) {
                settings.setSyncMeta(baseName, remoteHash, remoteMtime)
                return SaveSyncResult(ok = true, message = "Save is in sync with desktop folder")
            }

            val lastSafMtime = settings.getLastSyncedSafMtime(baseName)
            val lastSyncedHash = settings.getLastSyncedHash(baseName)

            val remoteChangedSinceSync = remoteHash != lastSyncedHash && remoteMtime >= lastSafMtime
            val localNewerThanRemote = local.lastModified() > remoteMtime + MTIME_SLACK_MS

            if (localNewerThanRemote && !remoteChangedSinceSync) {
                SaveSyncResult(ok = true, message = "Using newer local .sav (will push on pause)")
            } else {
                backupLocal(baseName, localBytes)
                local.writeBytes(remoteBytes)
                settings.setSyncMeta(baseName, remoteHash, remoteMtime)
                SaveSyncResult(
                    ok = true,
                    message = "Pulled newer .sav from sync folder (local backed up)",
                    changed = true,
                )
            }
        } catch (e: Exception) {
            SaveSyncResult(ok = false, message = "Sync check failed: ${e.message}")
        }
    }

    fun pushSaveToSyncFolder(baseName: String, force: Boolean = false): SaveSyncResult {
        val local = localSaveFile(baseName)
        if (!local.exists() || local.length() == 0L) {
            return SaveSyncResult(ok = true, message = "No battery save to sync yet")
        }

        val tree = getSyncTree()
            ?: return SaveSyncResult(ok = true, message = "Saved locally (no sync folder)")

        return try {
            val localBytes = local.readBytes()
            val localHash = sha256Hex(localBytes)
            if (!force && localHash == settings.getLastSyncedHash(baseName)) {
                return SaveSyncResult(ok = true, message = "Save already synced")
            }

            val fileName = "$baseName.sav"
            var target = findSaveInTree(tree, fileName)
            if (target == null) {
                target = createSaveDocument(tree, fileName)
                    ?: return SaveSyncResult(ok = false, message = "Could not create $fileName in sync folder")
            }

            context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                out.write(localBytes)
                out.flush()
            } ?: return SaveSyncResult(ok = false, message = "Could not open sync file for writing")

            val updatedMtime = findSaveInTree(tree, fileName)?.lastModified() ?: System.currentTimeMillis()
            settings.setSyncMeta(baseName, localHash, updatedMtime)
            SaveSyncResult(ok = true, message = "Synced $fileName", changed = true)
        } catch (e: Exception) {
            SaveSyncResult(ok = false, message = "Failed to sync .sav: ${e.message}")
        }
    }

    fun forcePullFromSyncFolder(baseName: String): SaveSyncResult {
        val tree = getSyncTree()
            ?: return SaveSyncResult(ok = false, message = "No sync folder configured")

        return try {
            val remote = findSaveInTree(tree, "$baseName.sav")
                ?: return SaveSyncResult(ok = false, message = "$baseName.sav not found in sync folder")
            val remoteBytes = readUriBytes(remote.uri)
                ?: return SaveSyncResult(ok = false, message = "Could not read $baseName.sav")
            val local = localSaveFile(baseName)
            if (local.exists() && local.length() > 0L) {
                backupLocal(baseName, local.readBytes())
            }
            local.writeBytes(remoteBytes)
            settings.setSyncMeta(baseName, sha256Hex(remoteBytes), remote.lastModified())
            SaveSyncResult(ok = true, message = "Pulled $baseName.sav from sync folder", changed = true)
        } catch (e: Exception) {
            SaveSyncResult(ok = false, message = "Pull failed: ${e.message}")
        }
    }

    private fun getSyncTree(): DocumentFile? {
        val uriStr = settings.state.value.saveSyncTreeUri ?: return null
        return runCatching {
            val uri = Uri.parse(uriStr)
            DocumentFile.fromTreeUri(context, uri)?.takeIf { it.exists() && it.isDirectory && it.canRead() }
        }.getOrNull()
    }

    private fun findSaveInTree(tree: DocumentFile, fileName: String): DocumentFile? {
        val exact = tree.findFile(fileName)
        if (exact != null && exact.isFile) return exact
        return tree.listFiles().firstOrNull {
            it.isFile && it.name.equals(fileName, ignoreCase = true)
        }
    }

    private fun createSaveDocument(tree: DocumentFile, fileName: String): DocumentFile? {
        val created = tree.createFile("application/octet-stream", fileName)
        if (created != null) {
            // Some SAF providers append ".bin" when creating unknown extensions; rename back if needed.
            if (created.name != fileName) {
                runCatching {
                    DocumentsContract.renameDocument(context.contentResolver, created.uri, fileName)
                }.getOrNull()?.let { renamedUri ->
                    return DocumentFile.fromSingleUri(context, renamedUri)
                }
            }
            return created
        }
        return null
    }

    private fun backupLocal(baseName: String, bytes: ByteArray) {
        runCatching { localBackupFile(baseName).writeBytes(bytes) }
    }

    private fun readUriBytes(uri: Uri): ByteArray? =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MTIME_SLACK_MS = 2000L
    }
}
