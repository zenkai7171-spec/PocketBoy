package com.mgba.android.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchLayoutStoreTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String?, defValue: String?): String? =
            data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }

    private fun testContext(prefs: SharedPreferences): Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    @Test
    fun profilesAreIsolatedPerConsoleAndOrientation() {
        val store = TouchLayoutStore(testContext(InMemorySharedPreferences()))

        store.savePlacement(TouchConsoleProfile.GBA, isLandscape = true, TouchControlId.DPAD, ControlPlacement(0.12f, -0.05f, 1.25f))
        store.savePlacement(TouchConsoleProfile.GB, isLandscape = false, TouchControlId.DPAD, ControlPlacement(-0.20f, 0.10f, 0.90f))

        val gbaLand = store.getPlacement(TouchConsoleProfile.GBA, isLandscape = true, TouchControlId.DPAD)
        val gbaPort = store.getPlacement(TouchConsoleProfile.GBA, isLandscape = false, TouchControlId.DPAD)
        val gbPort = store.getPlacement(TouchConsoleProfile.GB, isLandscape = false, TouchControlId.DPAD)

        assertEquals(0.12f, gbaLand.offsetXFraction, 0.001f)
        assertEquals(1.25f, gbaLand.scale, 0.001f)
        assertEquals(0f, gbaPort.offsetXFraction, 0.001f)
        assertEquals(-0.20f, gbPort.offsetXFraction, 0.001f)
        assertEquals(0.90f, gbPort.scale, 0.001f)
    }

    @Test
    fun valuesAreClampedAndResetOnlyClearsTargetProfile() {
        val store = TouchLayoutStore(testContext(InMemorySharedPreferences()))

        store.saveProfile(
            TouchConsoleProfile.GBA,
            isLandscape = true,
            mapOf(TouchControlId.AB to ControlPlacement(offsetXFraction = 2.5f, offsetYFraction = -3.0f, scale = 5.0f)),
        )
        store.savePlacement(TouchConsoleProfile.GB, isLandscape = true, TouchControlId.AB, ControlPlacement(0.1f, 0.1f, 1.1f))

        val clamped = store.getPlacement(TouchConsoleProfile.GBA, isLandscape = true, TouchControlId.AB)
        assertEquals(0.48f, clamped.offsetXFraction, 0.001f)
        assertEquals(-0.48f, clamped.offsetYFraction, 0.001f)
        assertEquals(1.55f, clamped.scale, 0.001f)

        store.resetProfile(TouchConsoleProfile.GBA, isLandscape = true)
        assertTrue(store.getProfile(TouchConsoleProfile.GBA, isLandscape = true).isEmpty())
        assertEquals(1.1f, store.getPlacement(TouchConsoleProfile.GB, isLandscape = true, TouchControlId.AB).scale, 0.001f)
    }
}
