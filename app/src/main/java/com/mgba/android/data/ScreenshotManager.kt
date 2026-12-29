package com.mgba.android.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScreenshotResult(
    val ok: Boolean,
    val message: String,
)

class ScreenshotManager(private val context: Context) {

    fun savePng(baseName: String, argbPixels: IntArray, width: Int, height: Int): ScreenshotResult {
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) {
            return ScreenshotResult(false, "No frame available to capture")
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeBase = baseName.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim().ifEmpty { "PocketBoy" }
        val fileName = "${safeBase}_$stamp.png"

        // libmgba outputs XBGR8 bytes (GL_RGBA); Android Bitmap expects ARGB8888 (swap R and B).
        val converted = IntArray(width * height)
        for (i in converted.indices) {
            val p = argbPixels[i]
            val r = p and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = (p ushr 16) and 0xFF
            converted[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val bitmap = Bitmap.createBitmap(converted, width, height, Bitmap.Config.ARGB_8888)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PocketBoy")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return ScreenshotResult(false, "Could not create screenshot entry")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            resolver.delete(uri, null, null)
                            return ScreenshotResult(false, "PNG compression failed")
                        }
                    } ?: run {
                        resolver.delete(uri, null, null)
                        return ScreenshotResult(false, "Could not open screenshot stream")
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    ScreenshotResult(true, "Saved to Pictures/PocketBoy/$fileName")
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    ScreenshotResult(false, "Screenshot failed: ${e.message ?: "error"}")
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "PocketBoy",
                )
                if (!dir.exists() && !dir.mkdirs()) {
                    return ScreenshotResult(false, "Could not create Pictures/PocketBoy")
                }
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        return ScreenshotResult(false, "PNG compression failed")
                    }
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("image/png"), null)
                ScreenshotResult(true, "Saved to Pictures/PocketBoy/$fileName")
            }
        } catch (e: Exception) {
            ScreenshotResult(false, "Screenshot failed: ${e.message ?: "error"}")
        } finally {
            bitmap.recycle()
        }
    }
}
