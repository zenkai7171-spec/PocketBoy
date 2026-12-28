package com.mgba.android.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.security.MessageDigest

sealed class BiosImportResult {
    data class Success(val fileName: String, val sha1: String, val isRetail: Boolean) : BiosImportResult()
    data class Error(val message: String) : BiosImportResult()
}

class BiosManager(
    private val context: Context,
    private val settings: AppSettings,
) {
    private val biosDir = File(context.filesDir, "bios").apply { mkdirs() }
    val biosFile: File get() = File(biosDir, "gba_bios.bin")

    fun hasValidBios(): Boolean = biosFile.exists() && biosFile.length() == GBA_BIOS_SIZE.toLong()

    fun getActiveBiosPath(): String? = if (hasValidBios()) biosFile.absolutePath else null

    fun importBios(uri: Uri): BiosImportResult {
        return try {
            val displayName = resolveDisplayName(uri) ?: "gba_bios.bin"
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return BiosImportResult.Error("Could not read selected file.")

            if (bytes.size != GBA_BIOS_SIZE) {
                return BiosImportResult.Error(
                    "Invalid GBA BIOS size: ${bytes.size} bytes (expected exactly $GBA_BIOS_SIZE bytes / 16 KB)."
                )
            }

            val sha1 = sha1Hex(bytes)
            val isRetail = sha1.equals(RETAIL_GBA_BIOS_SHA1, ignoreCase = true)

            val tempFile = File(biosDir, "gba_bios.bin.tmp")
            tempFile.writeBytes(bytes)
            if (biosFile.exists()) biosFile.delete()
            if (!tempFile.renameTo(biosFile)) {
                biosFile.writeBytes(bytes)
                tempFile.delete()
            }

            settings.setBiosInfo(displayName, sha1, isRetail)
            settings.setUseBios(true)
            BiosImportResult.Success(displayName, sha1, isRetail)
        } catch (e: Exception) {
            BiosImportResult.Error(e.message ?: "Failed to import GBA BIOS.")
        }
    }

    fun clearBios() {
        if (biosFile.exists()) biosFile.delete()
        settings.setBiosInfo(null, null, false)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun sha1Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val GBA_BIOS_SIZE = 16384
        const val RETAIL_GBA_BIOS_SHA1 = "300c20df6731a33952ded8c436f7f186d25d3492"
    }
}
