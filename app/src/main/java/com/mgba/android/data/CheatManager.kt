package com.mgba.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class CheatType(val nativeCode: Int, val label: String) {
    AUTO(0, "Auto"),
    GAMESHARK(1, "GameShark"),
    ACTION_REPLAY(2, "Action Replay"),
    CODEBREAKER(3, "CodeBreaker"),
    GAME_GENIE(4, "Game Genie");

    companion object {
        fun fromName(name: String?): CheatType =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

data class CheatEntry(
    val id: String,
    val name: String,
    val code: String,
    val type: CheatType,
    val enabled: Boolean,
)

class CheatManager(context: Context) {
    private val cheatsDir = File(context.filesDir, "cheats").apply { mkdirs() }

    private fun cheatFile(baseName: String): File {
        val safe = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(cheatsDir, "$safe.json")
    }

    fun listCheats(baseName: String): List<CheatEntry> {
        val file = cheatFile(baseName)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        CheatEntry(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            name = o.optString("name", "Cheat ${i + 1}"),
                            code = o.optString("code", ""),
                            type = CheatType.fromName(o.optString("type", "AUTO")),
                            enabled = o.optBoolean("enabled", true),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCheats(baseName: String, entries: List<CheatEntry>) {
        val file = cheatFile(baseName)
        if (entries.isEmpty()) {
            file.delete()
            return
        }
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("name", e.name)
                    put("code", e.code)
                    put("type", e.type.name)
                    put("enabled", e.enabled)
                }
            )
        }
        file.writeText(arr.toString())
    }

    fun addCheat(
        baseName: String,
        name: String,
        code: String,
        type: CheatType,
        enabled: Boolean = true,
    ): List<CheatEntry> {
        val cleanName = name.trim().ifEmpty { "Cheat" }
        val cleanCode = code.trim()
        if (cleanCode.isEmpty()) return listCheats(baseName)
        val entry = CheatEntry(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            code = cleanCode,
            type = type,
            enabled = enabled,
        )
        val updated = listCheats(baseName) + entry
        saveCheats(baseName, updated)
        return updated
    }

    fun toggleCheat(baseName: String, id: String, enabled: Boolean): List<CheatEntry> {
        val updated = listCheats(baseName).map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        saveCheats(baseName, updated)
        return updated
    }

    fun deleteCheat(baseName: String, id: String): List<CheatEntry> {
        val updated = listCheats(baseName).filterNot { it.id == id }
        saveCheats(baseName, updated)
        return updated
    }
}
