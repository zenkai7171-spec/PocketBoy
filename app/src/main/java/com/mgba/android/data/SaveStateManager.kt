package com.mgba.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class SaveStateSlot(
    val slot: Int,
    val exists: Boolean,
    val statePath: String,
    val thumbnailPath: String,
    val timestampMs: Long,
    val sizeBytes: Long,
)

class SaveStateManager(context: Context) {
    private val statesRoot = File(context.filesDir, "states").apply { mkdirs() }

    fun romStatesDir(baseName: String): File = File(statesRoot, baseName).apply { mkdirs() }

    fun stateFile(baseName: String, slot: Int): File = File(romStatesDir(baseName), "slot_$slot.ss")

    fun thumbnailFile(baseName: String, slot: Int): File = File(romStatesDir(baseName), "slot_$slot.png")

    fun listSlots(baseName: String): List<SaveStateSlot> {
        return (0 until SLOT_COUNT).map { slot ->
            val ss = stateFile(baseName, slot)
            val png = thumbnailFile(baseName, slot)
            SaveStateSlot(
                slot = slot,
                exists = ss.exists() && ss.length() > 0L,
                statePath = ss.absolutePath,
                thumbnailPath = png.absolutePath,
                timestampMs = if (ss.exists()) ss.lastModified() else 0L,
                sizeBytes = if (ss.exists()) ss.length() else 0L,
            )
        }
    }

    fun writeThumbnail(baseName: String, slot: Int, rgbaIntPixels: IntArray, width: Int, height: Int) {
        if (width <= 0 || height <= 0 || rgbaIntPixels.size < width * height) return
        runCatching {
            // Native buffer holds little-endian bytes [R, G, B, A] per 32-bit int.
            // Copy directly into ARGB_8888 Bitmap via ByteBuffer to match Android's RGBA memory order.
            val buffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            buffer.asIntBuffer().put(rgbaIntPixels, 0, width * height)
            buffer.rewind()
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(buffer)
            FileOutputStream(thumbnailFile(baseName, slot)).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 92, out)
            }
            bmp.recycle()
        }
    }

    fun loadThumbnail(slot: SaveStateSlot): Bitmap? {
        val f = File(slot.thumbnailPath)
        if (!f.exists()) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    fun latestThumbnailFile(baseName: String): File? {
        val dir = File(statesRoot, baseName)
        if (!dir.exists() || !dir.isDirectory) return null
        return (0 until SLOT_COUNT)
            .map { File(dir, "slot_$it.png") }
            .filter { it.exists() && it.length() > 0L }
            .maxByOrNull { it.lastModified() }
    }

    fun deleteSlot(baseName: String, slot: Int) {
        stateFile(baseName, slot).delete()
        thumbnailFile(baseName, slot).delete()
    }

    companion object {
        const val SLOT_COUNT = 6
    }
}
