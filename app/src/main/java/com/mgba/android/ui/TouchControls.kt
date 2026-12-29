package com.mgba.android.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mgba.android.emu.MgbaKeys
import com.mgba.android.ui.theme.AccentCyan
import com.mgba.android.ui.theme.AccentViolet
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Multi-touch 8-way D-Pad with invisible touch slop padding and continuous
 * slide tracking (including diagonals) without lifting.
 */
@Composable
fun TouchDPad(
    size: Dp,
    opacity: Float,
    hapticsEnabled: Boolean,
    onMaskChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    touchSlop: Dp = 14.dp,
) {
    val view = LocalView.current
    var activeMask by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose {
            if (activeMask != 0) {
                activeMask = 0
                onMaskChanged(0)
            }
        }
    }

    Box(
        modifier = modifier
            .size(size + touchSlop * 2)
            .pointerInput(hapticsEnabled, size, touchSlop) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val cx = this.size.width / 2f
                        val cy = this.size.height / 2f
                        val visualRadius = size.toPx() / 2f
                        val deadzone = visualRadius * 0.20f
                        var newMask = 0

                        for (change in event.changes) {
                            if (change.pressed) {
                                val dx = change.position.x - cx
                                val dy = change.position.y - cy
                                val dist = hypot(dx, dy)
                                if (dist >= deadzone) {
                                    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
                                    newMask = newMask or sectorToDpadMask(angleDeg)
                                }
                                change.consume()
                            }
                        }

                        if (newMask != activeMask) {
                            if (hapticsEnabled && (newMask and activeMask.inv()) != 0) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            activeMask = newMask
                            onMaskChanged(newMask)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(size)
                .alpha(opacity),
        ) {
            val w = this.size.width
            val h = this.size.height
            val armThick = w * 0.34f
            val corner = CornerRadius(armThick * 0.26f, armThick * 0.26f)
            val baseColor = Color(0xFF23283B)
            val rimColor = Color(0xFF3E4663)
            val activeColor = AccentViolet
            val arrowIdle = Color(0x8894A3B8)
            val arrowActive = Color(0xFF0D0B1E)

            val upPressed = (activeMask and MgbaKeys.UP) != 0
            val downPressed = (activeMask and MgbaKeys.DOWN) != 0
            val leftPressed = (activeMask and MgbaKeys.LEFT) != 0
            val rightPressed = (activeMask and MgbaKeys.RIGHT) != 0

            // Base circular well for ergonomic visual guide.
            drawCircle(
                color = Color(0x66121520),
                radius = w * 0.495f,
            )

            // Diagonal purple glow pads between adjacent active arms.
            val diagRadius = w * 0.088f
            val diagOffset = w * 0.26f
            if (upPressed && rightPressed) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.52f),
                    radius = diagRadius,
                    center = Offset(w / 2f + diagOffset, h / 2f - diagOffset),
                )
            }
            if (upPressed && leftPressed) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.52f),
                    radius = diagRadius,
                    center = Offset(w / 2f - diagOffset, h / 2f - diagOffset),
                )
            }
            if (downPressed && rightPressed) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.52f),
                    radius = diagRadius,
                    center = Offset(w / 2f + diagOffset, h / 2f + diagOffset),
                )
            }
            if (downPressed && leftPressed) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.52f),
                    radius = diagRadius,
                    center = Offset(w / 2f - diagOffset, h / 2f + diagOffset),
                )
            }

            // Cross silhouette.
            drawRoundRect(
                color = baseColor,
                topLeft = Offset((w - armThick) / 2f, h * 0.04f),
                size = Size(armThick, h * 0.92f),
                cornerRadius = corner,
            )
            drawRoundRect(
                color = baseColor,
                topLeft = Offset(w * 0.04f, (h - armThick) / 2f),
                size = Size(w * 0.92f, armThick),
                cornerRadius = corner,
            )

            // Active purple press highlights on directional arms.
            val pad = armThick * 0.80f
            val padCorner = CornerRadius(pad * 0.28f, pad * 0.28f)
            if (upPressed) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset((w - pad) / 2f, h * 0.065f),
                    size = Size(pad, h * 0.30f),
                    cornerRadius = padCorner,
                )
            }
            if (downPressed) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset((w - pad) / 2f, h * 0.635f),
                    size = Size(pad, h * 0.30f),
                    cornerRadius = padCorner,
                )
            }
            if (leftPressed) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(w * 0.065f, (h - pad) / 2f),
                    size = Size(w * 0.30f, pad),
                    cornerRadius = padCorner,
                )
            }
            if (rightPressed) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(w * 0.635f, (h - pad) / 2f),
                    size = Size(w * 0.30f, pad),
                    cornerRadius = padCorner,
                )
            }

            // Subtle directional arrow triangles on each arm.
            val aw = w * 0.068f
            val ah = h * 0.060f
            val cx = w / 2f
            val cy = h / 2f
            val arrowDist = w * 0.30f

            val upPath = Path().apply {
                moveTo(cx, cy - arrowDist - ah * 0.55f)
                lineTo(cx - aw, cy - arrowDist + ah * 0.55f)
                lineTo(cx + aw, cy - arrowDist + ah * 0.55f)
                close()
            }
            drawPath(upPath, color = if (upPressed) arrowActive else arrowIdle)

            val downPath = Path().apply {
                moveTo(cx, cy + arrowDist + ah * 0.55f)
                lineTo(cx - aw, cy + arrowDist - ah * 0.55f)
                lineTo(cx + aw, cy + arrowDist - ah * 0.55f)
                close()
            }
            drawPath(downPath, color = if (downPressed) arrowActive else arrowIdle)

            val leftPath = Path().apply {
                moveTo(cx - arrowDist - ah * 0.55f, cy)
                lineTo(cx - arrowDist + ah * 0.55f, cy - aw)
                lineTo(cx - arrowDist + ah * 0.55f, cy + aw)
                close()
            }
            drawPath(leftPath, color = if (leftPressed) arrowActive else arrowIdle)

            val rightPath = Path().apply {
                moveTo(cx + arrowDist + ah * 0.55f, cy)
                lineTo(cx + arrowDist - ah * 0.55f, cy - aw)
                lineTo(cx + arrowDist - ah * 0.55f, cy + aw)
                close()
            }
            drawPath(rightPath, color = if (rightPressed) arrowActive else arrowIdle)

            // Center dish.
            drawCircle(
                color = rimColor,
                radius = armThick * 0.25f,
                center = Offset(cx, cy),
            )
            // Subtle inner glow dot when pressing a diagonal.
            if ((upPressed || downPressed) && (leftPressed || rightPressed)) {
                drawCircle(
                    color = activeColor,
                    radius = armThick * 0.11f,
                    center = Offset(cx, cy),
                )
            }
        }
    }
}

private fun sectorToDpadMask(angleDeg: Double): Int {
    // 0° = Right, 90° = Down, -90° = Up, ±180° = Left
    return when {
        angleDeg >= -22.5 && angleDeg < 22.5 -> MgbaKeys.RIGHT
        angleDeg >= 22.5 && angleDeg < 67.5 -> MgbaKeys.RIGHT or MgbaKeys.DOWN
        angleDeg >= 67.5 && angleDeg < 112.5 -> MgbaKeys.DOWN
        angleDeg >= 112.5 && angleDeg < 157.5 -> MgbaKeys.LEFT or MgbaKeys.DOWN
        angleDeg >= -67.5 && angleDeg < -22.5 -> MgbaKeys.RIGHT or MgbaKeys.UP
        angleDeg >= -112.5 && angleDeg < -67.5 -> MgbaKeys.UP
        angleDeg >= -157.5 && angleDeg < -112.5 -> MgbaKeys.LEFT or MgbaKeys.UP
        else -> MgbaKeys.LEFT
    }
}

/**
 * Multi-touch virtual analog joystick with smooth spring-back puck,
 * deadzone, haptic ticks on direction changes, and 8-way sector mapping.
 */
@Composable
fun TouchJoystick(
    size: Dp,
    opacity: Float,
    hapticsEnabled: Boolean,
    onMaskChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    touchSlop: Dp = 14.dp,
) {
    val view = LocalView.current
    var activeMask by remember { mutableIntStateOf(0) }
    var knobOffset by remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }

    DisposableEffect(Unit) {
        onDispose {
            if (activeMask != 0) {
                activeMask = 0
                knobOffset = Offset.Zero
                onMaskChanged(0)
            }
        }
    }

    Box(
        modifier = modifier
            .size(size + touchSlop * 2)
            .pointerInput(hapticsEnabled, size, touchSlop) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val cx = this.size.width / 2f
                        val cy = this.size.height / 2f
                        val maxTravel = size.toPx() * 0.30f
                        val deadzone = maxTravel * 0.28f
                        var newMask = 0
                        var newOffset = Offset.Zero

                        val activeChange = event.changes.firstOrNull { it.pressed }
                        if (activeChange != null) {
                            val dx = activeChange.position.x - cx
                            val dy = activeChange.position.y - cy
                            val dist = hypot(dx, dy)
                            if (dist > 0.001f) {
                                val clamped = dist.coerceAtMost(maxTravel)
                                newOffset = Offset(dx / dist * clamped, dy / dist * clamped)
                            }
                            if (dist >= deadzone) {
                                val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
                                newMask = sectorToDpadMask(angleDeg)
                            }
                            event.changes.forEach { if (it.pressed) it.consume() }
                        }

                        knobOffset = newOffset
                        if (newMask != activeMask) {
                            if (hapticsEnabled && (newMask and activeMask.inv()) != 0) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            activeMask = newMask
                            onMaskChanged(newMask)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(size)
                .alpha(opacity),
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val outerR = w * 0.46f
            val knobR = w * 0.22f
            val isPressed = activeMask != 0

            // Outer ring well
            drawCircle(
                color = Color(0x66121520),
                radius = outerR,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = if (isPressed) AccentViolet.copy(alpha = 0.55f) else Color(0xFF424B6B),
                radius = outerR,
                center = Offset(cx, cy),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.5f),
            )

            // Subtle cross guide ticks
            val tickColor = Color(0x4494A3B8)
            drawLine(tickColor, Offset(cx, cy - outerR + 8f), Offset(cx, cy - outerR + 22f), strokeWidth = 2.5f)
            drawLine(tickColor, Offset(cx, cy + outerR - 8f), Offset(cx, cy + outerR - 22f), strokeWidth = 2.5f)
            drawLine(tickColor, Offset(cx - outerR + 8f, cy), Offset(cx - outerR + 22f, cy), strokeWidth = 2.5f)
            drawLine(tickColor, Offset(cx + outerR - 8f, cy), Offset(cx + outerR - 22f, cy), strokeWidth = 2.5f)

            // Inner puck
            val knobCenter = Offset(cx + knobOffset.x, cy + knobOffset.y)
            drawCircle(
                color = if (isPressed) AccentViolet else Color(0xFF23283B),
                radius = knobR,
                center = knobCenter,
            )
            drawCircle(
                color = if (isPressed) Color.White.copy(alpha = 0.72f) else Color(0xFF566187),
                radius = knobR,
                center = knobCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f),
            )
            drawCircle(
                color = if (isPressed) Color(0xFF0D0B1E).copy(alpha = 0.35f) else Color(0x44FFFFFF),
                radius = knobR * 0.40f,
                center = knobCenter,
            )
        }
    }
}

/**
 * Multi-touch diagonally staggered A / B button cluster with invisible touch slop padding,
 * supporting comfortable thumb rolling and simultaneous A+B presses.
 */
@Composable
fun TouchActionCluster(
    buttonSize: Dp,
    opacity: Float,
    hapticsEnabled: Boolean,
    onMaskChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    touchSlop: Dp = 14.dp,
) {
    val view = LocalView.current
    var activeMask by remember { mutableIntStateOf(0) }
    val clusterW = buttonSize * 2.25f
    val clusterH = buttonSize * 1.62f
    val labelSize = (buttonSize.value * 0.30f).coerceIn(17f, 24f).sp

    DisposableEffect(Unit) {
        onDispose {
            if (activeMask != 0) {
                activeMask = 0
                onMaskChanged(0)
            }
        }
    }

    Box(
        modifier = modifier
            .width(clusterW + touchSlop * 2)
            .height(clusterH + touchSlop * 2)
            .pointerInput(hapticsEnabled, buttonSize, touchSlop) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val w = this.size.width.toFloat()
                        val h = this.size.height.toFloat()
                        val slopPx = touchSlop.toPx()
                        val r = buttonSize.toPx() / 2f
                        val hitR = r + slopPx
                        val centerB = Offset(slopPx + r, h - slopPx - r)
                        val centerA = Offset(w - slopPx - r, slopPx + r)
                        var newMask = 0

                        for (change in event.changes) {
                            if (change.pressed) {
                                val distA = hypot(change.position.x - centerA.x, change.position.y - centerA.y)
                                val distB = hypot(change.position.x - centerB.x, change.position.y - centerB.y)
                                if (distA <= hitR) newMask = newMask or MgbaKeys.A
                                if (distB <= hitR) newMask = newMask or MgbaKeys.B
                                change.consume()
                            }
                        }

                        if (newMask != activeMask) {
                            if (hapticsEnabled && (newMask and activeMask.inv()) != 0) {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            }
                            activeMask = newMask
                            onMaskChanged(newMask)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(clusterW)
                .height(clusterH)
                .alpha(opacity),
        ) {
            val bPressed = (activeMask and MgbaKeys.B) != 0
            val aPressed = (activeMask and MgbaKeys.A) != 0

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(buttonSize)
                    .background(
                        if (bPressed) AccentCyan else Color(0xFF23283B),
                        CircleShape,
                    )
                    .border(
                        width = 2.dp,
                        color = if (bPressed) Color.White.copy(alpha = 0.75f) else Color(0xFF424B6B),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "B",
                    color = if (bPressed) Color(0xFF041C2A) else Color(0xFFE2E8F0),
                    fontSize = labelSize,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(buttonSize)
                    .background(
                        if (aPressed) AccentViolet else Color(0xFF23283B),
                        CircleShape,
                    )
                    .border(
                        width = 2.dp,
                        color = if (aPressed) Color.White.copy(alpha = 0.75f) else Color(0xFF424B6B),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "A",
                    color = if (aPressed) Color(0xFF0D0B1E) else Color(0xFFE2E8F0),
                    fontSize = labelSize,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

@Composable
fun TouchPillButton(
    label: String,
    keyBit: Int,
    width: Dp,
    height: Dp,
    opacity: Float,
    hapticsEnabled: Boolean,
    accent: Color = AccentViolet,
    onPressedChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    touchSlop: Dp = 14.dp,
) {
    val view = LocalView.current
    var pressed by remember { mutableIntStateOf(0) }
    val isPressed = pressed != 0

    DisposableEffect(Unit) {
        onDispose {
            if (pressed != 0) {
                pressed = 0
                onPressedChanged(false)
            }
        }
    }

    Box(
        modifier = modifier
            .width(width + touchSlop * 2)
            .height(height + touchSlop * 2)
            .pointerInput(keyBit, hapticsEnabled) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val anyDown = event.changes.any { it.pressed }
                        event.changes.forEach { if (it.pressed) it.consume() }
                        val next = if (anyDown) 1 else 0
                        if (next != pressed) {
                            if (hapticsEnabled && anyDown) {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            }
                            pressed = next
                            onPressedChanged(anyDown)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(width)
                .height(height)
                .alpha(opacity)
                .background(
                    if (isPressed) accent else Color(0xFF23283B),
                    RoundedCornerShape(height / 2),
                )
                .border(
                    width = 1.5.dp,
                    color = if (isPressed) Color.White.copy(alpha = 0.7f) else Color(0xFF424B6B),
                    shape = RoundedCornerShape(height / 2),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (isPressed) Color(0xFF0D0B1E) else Color(0xFFE2E8F0),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
