package com.mgba.android.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

enum class TouchConsoleProfile(val key: String, val label: String) {
    GBA("GBA", "GBA"),
    GB("GB", "GB/GBC"),
}

enum class TouchControlId(val label: String) {
    DPAD("D-Pad / Stick"),
    AB("A / B"),
    L("L"),
    R("R"),
    SELECT("SELECT"),
    START("START"),
}

data class ControlPlacement(
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val scale: Float = 1.0f,
)

class TouchLayoutStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun profileKey(console: TouchConsoleProfile, isLandscape: Boolean): String {
        val orient = if (isLandscape) "LANDSCAPE" else "PORTRAIT"
        return "${console.key}_$orient"
    }

    fun getAllProfiles(): Map<String, Map<TouchControlId, ControlPlacement>> {
        val raw = prefs.getString(KEY_LAYOUTS, null) ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = LinkedHashMap<String, Map<TouchControlId, ControlPlacement>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val pKey = keys.next()
                val pObj = root.optJSONObject(pKey) ?: continue
                val map = LinkedHashMap<TouchControlId, ControlPlacement>()
                for (cid in TouchControlId.entries) {
                    val cObj = pObj.optJSONObject(cid.name) ?: continue
                    map[cid] = ControlPlacement(
                        offsetXFraction = cObj.optDouble("ox", 0.0).toFloat().coerceIn(-0.48f, 0.48f),
                        offsetYFraction = cObj.optDouble("oy", 0.0).toFloat().coerceIn(-0.48f, 0.48f),
                        scale = cObj.optDouble("s", 1.0).toFloat().coerceIn(0.65f, 1.55f),
                    )
                }
                result[pKey] = map
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun getProfile(
        console: TouchConsoleProfile,
        isLandscape: Boolean,
    ): Map<TouchControlId, ControlPlacement> {
        val key = profileKey(console, isLandscape)
        return getAllProfiles()[key] ?: emptyMap()
    }

    fun getPlacement(
        console: TouchConsoleProfile,
        isLandscape: Boolean,
        controlId: TouchControlId,
    ): ControlPlacement {
        return getProfile(console, isLandscape)[controlId] ?: ControlPlacement()
    }

    fun savePlacement(
        console: TouchConsoleProfile,
        isLandscape: Boolean,
        controlId: TouchControlId,
        placement: ControlPlacement,
    ) {
        val key = profileKey(console, isLandscape)
        val root = runCatching {
            JSONObject(prefs.getString(KEY_LAYOUTS, "{}") ?: "{}")
        }.getOrDefault(JSONObject())

        val pObj = root.optJSONObject(key) ?: JSONObject()
        pObj.put(
            controlId.name,
            JSONObject().apply {
                put("ox", placement.offsetXFraction.coerceIn(-0.48f, 0.48f).toDouble())
                put("oy", placement.offsetYFraction.coerceIn(-0.48f, 0.48f).toDouble())
                put("s", placement.scale.coerceIn(0.65f, 1.55f).toDouble())
            }
        )
        root.put(key, pObj)
        prefs.edit().putString(KEY_LAYOUTS, root.toString()).apply()
    }

    fun saveProfile(
        console: TouchConsoleProfile,
        isLandscape: Boolean,
        placements: Map<TouchControlId, ControlPlacement>,
    ) {
        val key = profileKey(console, isLandscape)
        val root = runCatching {
            JSONObject(prefs.getString(KEY_LAYOUTS, "{}") ?: "{}")
        }.getOrDefault(JSONObject())

        val pObj = JSONObject()
        for ((cid, p) in placements) {
            pObj.put(
                cid.name,
                JSONObject().apply {
                    put("ox", p.offsetXFraction.coerceIn(-0.48f, 0.48f).toDouble())
                    put("oy", p.offsetYFraction.coerceIn(-0.48f, 0.48f).toDouble())
                    put("s", p.scale.coerceIn(0.65f, 1.55f).toDouble())
                }
            )
        }
        root.put(key, pObj)
        prefs.edit().putString(KEY_LAYOUTS, root.toString()).apply()
    }

    fun resetProfile(console: TouchConsoleProfile, isLandscape: Boolean) {
        val key = profileKey(console, isLandscape)
        val root = runCatching {
            JSONObject(prefs.getString(KEY_LAYOUTS, "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        root.remove(key)
        prefs.edit().putString(KEY_LAYOUTS, root.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "mgba_android_prefs"
        private const val KEY_LAYOUTS = "touch_layouts_json"
    }
}
