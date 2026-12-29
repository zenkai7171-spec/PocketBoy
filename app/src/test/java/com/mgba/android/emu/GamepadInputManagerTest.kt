package com.mgba.android.emu

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadInputManagerTest {

    @Test
    fun defaultKeyMapCoversAllTenButtonsUniquely() {
        val map = GamepadInputManager.DEFAULT_KEY_MAP
        assertEquals(10, map.size)
        val expectedBits = setOf(
            MgbaKeys.A, MgbaKeys.B,
            MgbaKeys.L, MgbaKeys.R,
            MgbaKeys.SELECT, MgbaKeys.START,
            MgbaKeys.UP, MgbaKeys.DOWN, MgbaKeys.LEFT, MgbaKeys.RIGHT,
        )
        assertEquals(expectedBits, map.keys)
        // Ensure no two GBA buttons collide onto the same default physical keycode.
        assertEquals(map.size, map.values.toSet().size)
    }

    @Test
    fun keyCodeLabelsAreReadable() {
        assertEquals("BTN A", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals("BTN B", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals("L1", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals("R1", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals("SELECT", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_SELECT))
        assertEquals("START", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_START))
        assertEquals("DPAD UP", GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(GamepadInputManager.keyCodeLabel(KeyEvent.KEYCODE_BUTTON_X).isNotBlank())
    }
}
