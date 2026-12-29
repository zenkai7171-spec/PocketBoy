package com.mgba.android.emu

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GamepadButtonSpec(
    val id: String,
    val label: String,
    val keyBit: Int,
    val defaultKeyCode: Int,
)

/**
 * Handles Bluetooth / USB physical gamepads with live hot-plug detection,
 * per-button keycode remapping, and D-pad hat + analog stick support.
 */
class GamepadInputManager(
    context: Context,
    private val getKeyMap: () -> Map<Int, Int>,
    private val onKeysChanged: (Int) -> Unit,
) : InputManager.InputDeviceListener {

    private val inputManager = context.applicationContext.getSystemService(Context.INPUT_SERVICE) as? InputManager

    private val _isGamepadConnected = MutableStateFlow(false)
    val isGamepadConnected: StateFlow<Boolean> = _isGamepadConnected.asStateFlow()

    private val _connectedName = MutableStateFlow<String?>(null)
    val connectedName: StateFlow<String?> = _connectedName.asStateFlow()

    private var buttonMask = 0
    private var axisMask = 0

    // Optional one-shot capture callback used by the Settings remap dialog.
    @Volatile
    private var remapCaptureCallback: ((Int) -> Unit)? = null

    init {
        inputManager?.registerInputDeviceListener(this, null)
        refreshConnectedDevices()
    }

    fun destroy() {
        inputManager?.unregisterInputDeviceListener(this)
        buttonMask = 0
        axisMask = 0
        remapCaptureCallback = null
    }

    fun startRemapCapture(onCaptured: (keyCode: Int) -> Unit) {
        remapCaptureCallback = onCaptured
    }

    fun cancelRemapCapture() {
        remapCaptureCallback = null
    }

    fun refreshConnectedDevices() {
        val ids = InputDevice.getDeviceIds()
        var foundName: String? = null
        for (id in ids) {
            val device = InputDevice.getDevice(id) ?: continue
            if (isPhysicalGamepad(device)) {
                foundName = device.name
                break
            }
        }
        _isGamepadConnected.value = foundName != null
        _connectedName.value = foundName
        if (foundName == null && (buttonMask != 0 || axisMask != 0)) {
            buttonMask = 0
            axisMask = 0
            onKeysChanged(0)
        }
    }

    private fun isPhysicalGamepad(device: InputDevice): Boolean {
        if (device.isVirtual) return false
        val src = device.sources
        val hasGamepad = (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        val hasJoystick = (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        return hasGamepad || hasJoystick
    }

    private fun isFromGamepad(event: KeyEvent): Boolean {
        val dev = event.device ?: return false
        return isPhysicalGamepad(dev)
    }

    private fun isFromGamepad(event: MotionEvent): Boolean {
        val dev = event.device ?: return false
        return isPhysicalGamepad(dev)
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val capture = remapCaptureCallback
        if (capture != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                return false
            }
            if (isFromGamepad(event) || event.keyCode in REMAP_ALLOWED_EXTRA_KEYS) {
                remapCaptureCallback = null
                capture(event.keyCode)
                return true
            }
        }

        if (!isFromGamepad(event)) return false
        val keyCode = event.keyCode
        val map = getKeyMap()
        var matchedBit = 0
        for ((bit, mappedKey) in map) {
            if (mappedKey == keyCode) {
                matchedBit = matchedBit or bit
            }
        }
        if (matchedBit == 0) return false

        if (!_isGamepadConnected.value) {
            refreshConnectedDevices()
        }

        val next = when (event.action) {
            KeyEvent.ACTION_DOWN -> buttonMask or matchedBit
            KeyEvent.ACTION_UP -> buttonMask and matchedBit.inv()
            else -> return true
        }
        if (next != buttonMask) {
            buttonMask = next
            onKeysChanged(buttonMask or axisMask)
        }
        return true
    }

    fun handleGenericMotionEvent(event: MotionEvent): Boolean {
        if (!isFromGamepad(event)) return false
        if (event.action != MotionEvent.ACTION_MOVE) return false

        if (!_isGamepadConnected.value) {
            refreshConnectedDevices()
        }

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val stickX = event.getAxisValue(MotionEvent.AXIS_X)
        val stickY = event.getAxisValue(MotionEvent.AXIS_Y)

        val x = if (kotlin.math.abs(hatX) > 0.25f) hatX else stickX
        val y = if (kotlin.math.abs(hatY) > 0.25f) hatY else stickY

        var next = 0
        if (x < -DEADZONE) next = next or MgbaKeys.LEFT
        if (x > DEADZONE) next = next or MgbaKeys.RIGHT
        if (y < -DEADZONE) next = next or MgbaKeys.UP
        if (y > DEADZONE) next = next or MgbaKeys.DOWN

        if (next != axisMask) {
            axisMask = next
            onKeysChanged(buttonMask or axisMask)
        }
        return true
    }

    override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedDevices()
    override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedDevices()
    override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedDevices()

    companion object {
        private const val DEADZONE = 0.35f

        private val REMAP_ALLOWED_EXTRA_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_SPACE,
        )

        val BUTTON_SPECS = listOf(
            GamepadButtonSpec("A", "A Button", MgbaKeys.A, KeyEvent.KEYCODE_BUTTON_A),
            GamepadButtonSpec("B", "B Button", MgbaKeys.B, KeyEvent.KEYCODE_BUTTON_B),
            GamepadButtonSpec("L", "L Shoulder", MgbaKeys.L, KeyEvent.KEYCODE_BUTTON_L1),
            GamepadButtonSpec("R", "R Shoulder", MgbaKeys.R, KeyEvent.KEYCODE_BUTTON_R1),
            GamepadButtonSpec("SELECT", "SELECT", MgbaKeys.SELECT, KeyEvent.KEYCODE_BUTTON_SELECT),
            GamepadButtonSpec("START", "START", MgbaKeys.START, KeyEvent.KEYCODE_BUTTON_START),
            GamepadButtonSpec("UP", "D-Pad Up", MgbaKeys.UP, KeyEvent.KEYCODE_DPAD_UP),
            GamepadButtonSpec("DOWN", "D-Pad Down", MgbaKeys.DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
            GamepadButtonSpec("LEFT", "D-Pad Left", MgbaKeys.LEFT, KeyEvent.KEYCODE_DPAD_LEFT),
            GamepadButtonSpec("RIGHT", "D-Pad Right", MgbaKeys.RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
        )

        val DEFAULT_KEY_MAP: Map<Int, Int> = BUTTON_SPECS.associate { it.keyBit to it.defaultKeyCode }

        fun keyCodeLabel(keyCode: Int): String {
            return when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> "BTN A"
                KeyEvent.KEYCODE_BUTTON_B -> "BTN B"
                KeyEvent.KEYCODE_BUTTON_X -> "BTN X"
                KeyEvent.KEYCODE_BUTTON_Y -> "BTN Y"
                KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
                KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
                KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
                KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
                KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
                KeyEvent.KEYCODE_BUTTON_START -> "START"
                KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
                KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
                KeyEvent.KEYCODE_DPAD_UP -> "DPAD UP"
                KeyEvent.KEYCODE_DPAD_DOWN -> "DPAD DOWN"
                KeyEvent.KEYCODE_DPAD_LEFT -> "DPAD LEFT"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "DPAD RIGHT"
                else -> KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
            }
        }
    }
}
