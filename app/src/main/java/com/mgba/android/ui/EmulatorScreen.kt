package com.mgba.android.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.text.format.DateUtils
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mgba.android.R
import com.mgba.android.data.AppSettings
import com.mgba.android.data.CheatEntry
import com.mgba.android.data.CheatType
import com.mgba.android.data.ControlPlacement
import com.mgba.android.data.SaveStateSlot
import com.mgba.android.data.SettingsState
import com.mgba.android.data.TouchConsoleProfile
import com.mgba.android.data.TouchControlId
import com.mgba.android.data.TouchLayoutStore
import com.mgba.android.emu.EmulationEngine
import com.mgba.android.emu.EmulationSurfaceView
import com.mgba.android.emu.MgbaKeys
import com.mgba.android.emu.MgbaNative
import com.mgba.android.ui.theme.AccentAmber
import com.mgba.android.ui.theme.AccentViolet
import com.mgba.android.ui.theme.BgDeep
import com.mgba.android.ui.theme.OutlineSubtle
import com.mgba.android.ui.theme.SurfaceCard
import com.mgba.android.ui.theme.SurfaceElevated
import com.mgba.android.ui.theme.TextMuted
import com.mgba.android.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmulatorScreen(
    engine: EmulationEngine,
    settings: SettingsState,
    appSettings: AppSettings,
    touchLayoutStore: TouchLayoutStore,
    gamepadConnected: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onExitToLibrary: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val status by engine.status.collectAsState()
    val scope = rememberCoroutineScope()

    var dpadMask by remember { mutableIntStateOf(0) }
    var actionMask by remember { mutableIntStateOf(0) }
    var lPressed by remember { mutableStateOf(false) }
    var rPressed by remember { mutableStateOf(false) }
    var selectPressed by remember { mutableStateOf(false) }
    var startPressed by remember { mutableStateOf(false) }

    var editLayoutMode by remember { mutableStateOf(false) }
    var selectedControlId by remember { mutableStateOf<TouchControlId?>(TouchControlId.DPAD) }
    var layoutRevision by remember { mutableIntStateOf(0) }

    var lastTouchMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var controlsIdleHidden by remember { mutableStateOf(false) }

    LaunchedEffect(settings.touchAutoHideSeconds, lastTouchMs, editLayoutMode, menuOpen) {
        val timeoutSec = settings.touchAutoHideSeconds
        if (timeoutSec <= 0 || editLayoutMode || menuOpen) {
            controlsIdleHidden = false
            return@LaunchedEffect
        }
        controlsIdleHidden = false
        delay(timeoutSec * 1000L)
        controlsIdleHidden = true
    }

    val hideForGamepad = settings.autoHideTouchOnGamepad && gamepadConnected && !editLayoutMode
    val touchControlsTargetAlpha = when {
        hideForGamepad -> 0f
        controlsIdleHidden -> 0f
        else -> 1f
    }
    val touchControlsAlpha by animateFloatAsState(
        targetValue = touchControlsTargetAlpha,
        animationSpec = tween(durationMillis = if (touchControlsTargetAlpha > 0.5f) 140 else 360),
        label = "touchControlsAlpha",
    )

    LaunchedEffect(dpadMask, actionMask, lPressed, rPressed, selectPressed, startPressed) {
        var mask = dpadMask or actionMask
        if (lPressed) mask = mask or MgbaKeys.L
        if (rPressed) mask = mask or MgbaKeys.R
        if (selectPressed) mask = mask or MgbaKeys.SELECT
        if (startPressed) mask = mask or MgbaKeys.START
        engine.setKeys(mask)
    }

    // Keep screen awake while actively playing.
    DisposableEffect(settings.keepScreenOn) {
        val window = (context as? Activity)?.window
        if (settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Immersive fullscreen: hide status & navigation bars with transient swipe reveal.
    DisposableEffect(context, view) {
        val window = (context as? Activity)?.window
        val prevCutoutMode = window?.attributes?.layoutInDisplayCutoutMode
        if (window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && prevCutoutMode != null) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = prevCutoutMode
                    }
                }
                WindowCompat.getInsetsController(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Re-hide system bars cleanly when closing the pause sheet.
    LaunchedEffect(menuOpen, isLandscape) {
        if (!menuOpen) {
            val window = (context as? Activity)?.window ?: return@LaunchedEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    val openPauseMenu = {
        engine.pauseLoop(flushAndSync = true)
        onMenuOpenChange(true)
    }
    val resumeFromMenu = {
        onMenuOpenChange(false)
        engine.startLoop()
    }
    val showQuickToast: (String) -> Unit = { message ->
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(hideForGamepad) {
        if (hideForGamepad) {
            dpadMask = 0
            actionMask = 0
            lPressed = false
            rPressed = false
            selectPressed = false
            startPressed = false
            engine.setKeys(0)
        }
    }

    BackHandler {
        when {
            editLayoutMode -> {
                editLayoutMode = false
                engine.startLoop()
            }
            menuOpen -> resumeFromMenu()
            else -> openPauseMenu()
        }
    }

    val isGba = status.platform == MgbaNative.PLATFORM_GBA
    val consoleProfile = if (isGba) TouchConsoleProfile.GBA else TouchConsoleProfile.GB
    val activeScaleMode = if (isLandscape) settings.landscapeScaleMode else settings.portraitScaleMode
    val frameAspect = remember(status.width, status.height) {
        if (status.width > 0 && status.height > 0) status.width.toFloat() / status.height.toFloat() else 3f / 2f
    }

    val surfaceHolder = remember { mutableStateOf<EmulationSurfaceView?>(null) }

    DisposableEffect(engine) {
        engine.setFrameListener { surfaceHolder.value?.notifyNewFrame() }
        onDispose {
            engine.setRewindHold(false)
            engine.setFrameListener(null)
        }
    }

    val btnScale = settings.buttonScale.coerceIn(0.75f, 1.35f)
    val density = LocalDensity.current

    val getPlacement: (TouchControlId) -> ControlPlacement = { cid ->
        // Re-read when layoutRevision / profile / orientation change.
        layoutRevision.let {
            touchLayoutStore.getPlacement(consoleProfile, isLandscape, cid)
        }
    }

    val glViewport: @Composable (Modifier) -> Unit = { mod ->
        AndroidView(
            modifier = mod,
            factory = { ctx ->
                EmulationSurfaceView(ctx, engine).also { view ->
                    view.updateDisplayOptions(
                        shaderFilter = settings.shaderFilter,
                        scaleMode = activeScaleMode,
                        lcdGrid = settings.lcdGrid,
                        gbaColorCorrection = settings.gbaColorCorrection,
                        vsyncEnabled = settings.vsyncEnabled,
                    )
                    surfaceHolder.value = view
                }
            },
            update = { view ->
                view.updateDisplayOptions(
                    shaderFilter = settings.shaderFilter,
                    scaleMode = activeScaleMode,
                    lcdGrid = settings.lcdGrid,
                    gbaColorCorrection = settings.gbaColorCorrection,
                    vsyncEnabled = settings.vsyncEnabled,
                )
            },
        )
    }

    val wakeTouchControlsModifier = Modifier.pointerInput(settings.touchAutoHideSeconds) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed }) {
                    lastTouchMs = System.currentTimeMillis()
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(wakeTouchControlsModifier),
    ) {
        if (isLandscape) {
            // Full-screen two-layer landscape layout:
            // Layer 1: Full-surface GL viewport (Fit / Integer / Stretch handled accurately in GL).
            // Layer 2: Full-screen translucent control overlay inside safeDrawingPadding().
            var topBarActive by remember { mutableStateOf(true) }
            var topBarTouchTick by remember { mutableIntStateOf(0) }
            LaunchedEffect(topBarTouchTick, menuOpen, editLayoutMode) {
                if (!menuOpen && !editLayoutMode) {
                    topBarActive = true
                    delay(2800)
                    topBarActive = false
                } else {
                    topBarActive = true
                }
            }
            val topBarAlpha by animateFloatAsState(
                targetValue = if (topBarActive || status.isFastForward || status.isRewinding || menuOpen || editLayoutMode) 1f else 0.38f,
                animationSpec = tween(durationMillis = 280),
                label = "topBarAlpha",
            )

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                val screenWPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val screenHPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

                glViewport(Modifier.fillMaxSize())

                // Overlay layer: full-sized thumb-friendly controls (never clamped to pillarbox width).
                val dpadBaseSize = 168.dp * btnScale
                val actionBtnBaseSize = 72.dp * btnScale
                val shoulderBaseW = 112.dp * btnScale
                val shoulderBaseH = 48.dp * btnScale
                val metaPillBaseW = 88.dp
                val metaPillBaseH = 36.dp

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(2f)
                        .safeDrawingPadding()
                        .graphicsLayer { alpha = if (editLayoutMode) 1f else touchControlsAlpha },
                ) {
                    val dpadP = getPlacement(TouchControlId.DPAD)
                    EditableControlBox(
                        controlId = TouchControlId.DPAD,
                        placement = dpadP,
                        screenWPx = screenWPx,
                        screenHPx = screenHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.DPAD,
                        onSelect = { selectedControlId = TouchControlId.DPAD },
                        onDragDelta = { dx, dy ->
                            val next = dpadP.copy(
                                offsetXFraction = (dpadP.offsetXFraction + dx / screenWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (dpadP.offsetYFraction + dy / screenHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, true, TouchControlId.DPAD, next)
                            layoutRevision++
                        },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(bottom = 54.dp)
                            .systemGestureExclusion(),
                    ) {
                        if (settings.useVirtualJoystick) {
                            TouchJoystick(
                                size = dpadBaseSize * dpadP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onMaskChanged = { if (!editLayoutMode) dpadMask = it },
                                touchSlop = 14.dp,
                            )
                        } else {
                            TouchDPad(
                                size = dpadBaseSize * dpadP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onMaskChanged = { if (!editLayoutMode) dpadMask = it },
                                touchSlop = 14.dp,
                            )
                        }
                    }

                    val abP = getPlacement(TouchControlId.AB)
                    EditableControlBox(
                        controlId = TouchControlId.AB,
                        placement = abP,
                        screenWPx = screenWPx,
                        screenHPx = screenHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.AB,
                        onSelect = { selectedControlId = TouchControlId.AB },
                        onDragDelta = { dx, dy ->
                            val next = abP.copy(
                                offsetXFraction = (abP.offsetXFraction + dx / screenWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (abP.offsetYFraction + dy / screenHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, true, TouchControlId.AB, next)
                            layoutRevision++
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = 56.dp)
                            .systemGestureExclusion(),
                    ) {
                        TouchActionCluster(
                            buttonSize = actionBtnBaseSize * abP.scale,
                            opacity = settings.controlOpacity,
                            hapticsEnabled = settings.hapticsEnabled,
                            onMaskChanged = { if (!editLayoutMode) actionMask = it },
                            touchSlop = 14.dp,
                        )
                    }

                    if (isGba) {
                        val lP = getPlacement(TouchControlId.L)
                        EditableControlBox(
                            controlId = TouchControlId.L,
                            placement = lP,
                            screenWPx = screenWPx,
                            screenHPx = screenHPx,
                            editMode = editLayoutMode,
                            selected = editLayoutMode && selectedControlId == TouchControlId.L,
                            onSelect = { selectedControlId = TouchControlId.L },
                            onDragDelta = { dx, dy ->
                                val next = lP.copy(
                                    offsetXFraction = (lP.offsetXFraction + dx / screenWPx).coerceIn(-0.48f, 0.48f),
                                    offsetYFraction = (lP.offsetYFraction + dy / screenHPx).coerceIn(-0.48f, 0.48f),
                                )
                                touchLayoutStore.savePlacement(consoleProfile, true, TouchControlId.L, next)
                                layoutRevision++
                            },
                            modifier = Modifier.align(Alignment.TopStart),
                        ) {
                            TouchPillButton(
                                label = "L",
                                keyBit = MgbaKeys.L,
                                width = shoulderBaseW * lP.scale,
                                height = shoulderBaseH * lP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onPressedChanged = { if (!editLayoutMode) lPressed = it },
                                touchSlop = 14.dp,
                            )
                        }

                        val rP = getPlacement(TouchControlId.R)
                        EditableControlBox(
                            controlId = TouchControlId.R,
                            placement = rP,
                            screenWPx = screenWPx,
                            screenHPx = screenHPx,
                            editMode = editLayoutMode,
                            selected = editLayoutMode && selectedControlId == TouchControlId.R,
                            onSelect = { selectedControlId = TouchControlId.R },
                            onDragDelta = { dx, dy ->
                                val next = rP.copy(
                                    offsetXFraction = (rP.offsetXFraction + dx / screenWPx).coerceIn(-0.48f, 0.48f),
                                    offsetYFraction = (rP.offsetYFraction + dy / screenHPx).coerceIn(-0.48f, 0.48f),
                                )
                                touchLayoutStore.savePlacement(consoleProfile, true, TouchControlId.R, next)
                                layoutRevision++
                            },
                            modifier = Modifier.align(Alignment.TopEnd),
                        ) {
                            TouchPillButton(
                                label = "R",
                                keyBit = MgbaKeys.R,
                                width = shoulderBaseW * rP.scale,
                                height = shoulderBaseH * rP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onPressedChanged = { if (!editLayoutMode) rPressed = it },
                                touchSlop = 14.dp,
                            )
                        }
                    }

                    val selP = getPlacement(TouchControlId.SELECT)
                    EditableControlBox(
                        controlId = TouchControlId.SELECT,
                        placement = selP,
                        screenWPx = screenWPx,
                        screenHPx = screenHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.SELECT,
                        onSelect = { selectedControlId = TouchControlId.SELECT },
                        onDragDelta = { dx, dy ->
                            val next = selP.copy(
                                offsetXFraction = (selP.offsetXFraction + dx / screenWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (selP.offsetYFraction + dy / screenHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, true, TouchControlId.SELECT, next)
                            layoutRevision++
                        },
                        modifier = Modifier.align(Alignment.BottomStart),
                    ) {
                        TouchPillButton(
                            label = "SELECT",
                            keyBit = MgbaKeys.SELECT,
                            width = metaPillBaseW * selP.scale,
                            height = metaPillBaseH * selP.scale,
                            opacity = settings.controlOpacity,
                            hapticsEnabled = settings.hapticsEnabled,
                            onPressedChanged = { if (!editLayoutMode) selectPressed = it },
                            touchSlop = 14.dp,
                        )
                    }

                    val stP = getPlacement(TouchControlId.START)
                    EditableControlBox(
                        controlId = TouchControlId.START,
                        placement = stP,
                        screenWPx = screenWPx,
                        screenHPx = screenHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.START,
                        onSelect = { selectedControlId = TouchControlId.START },
                        onDragDelta = { dx, dy ->
                            val next = stP.copy(
                                offsetXFraction = (stP.offsetXFraction + dx / screenWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (stP.offsetYFraction + dy / screenHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, true, TouchControlId.START, next)
                            layoutRevision++
                        },
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) {
                        TouchPillButton(
                            label = "START",
                            keyBit = MgbaKeys.START,
                            width = metaPillBaseW * stP.scale,
                            height = metaPillBaseH * stP.scale,
                            opacity = settings.controlOpacity,
                            hapticsEnabled = settings.hapticsEnabled,
                            onPressedChanged = { if (!editLayoutMode) startPressed = it },
                            touchSlop = 14.dp,
                        )
                    }

                    // Compact auto-dimming quick-bar strip along the very top edge.
                    if (!editLayoutMode) {
                        Surface(
                            color = Color(0x880B0D14),
                            shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .zIndex(5f)
                                .wrapContentWidth(unbounded = true)
                                .graphicsLayer { alpha = topBarAlpha }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            if (event.changes.any { it.pressed }) {
                                                topBarTouchTick++
                                            }
                                        }
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .wrapContentWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TopStripPill(R.drawable.ic_pause, "Menu", onClick = {
                                    topBarTouchTick++
                                    openPauseMenu()
                                })
                                TopStripPill(
                                    R.drawable.ic_fast_forward,
                                    if (status.isFastForward) "FF ON" else "FF",
                                    active = status.isFastForward,
                                    onClick = {
                                        topBarTouchTick++
                                        engine.toggleFastForward()
                                    },
                                )
                                if (settings.rewindEnabled) {
                                    TopStripHoldPill(
                                        R.drawable.ic_fast_rewind,
                                        "Rew",
                                        active = status.isRewinding,
                                        onHoldChanged = { held ->
                                            topBarTouchTick++
                                            engine.setRewindHold(held)
                                        },
                                    )
                                }
                                TopStripPill(R.drawable.ic_bookmark_add, "Save", onClick = {
                                    topBarTouchTick++
                                    val ok = engine.saveState(0)
                                    showQuickToast(if (ok) "Saved to Slot 1" else "Save state failed")
                                })
                                TopStripPill(R.drawable.ic_restore, "Load", onClick = {
                                    topBarTouchTick++
                                    val ok = engine.loadState(0)
                                    showQuickToast(if (ok) "Loaded Slot 1" else "Slot 1 is empty")
                                })
                                TopStripIconPill(
                                    iconRes = R.drawable.ic_camera,
                                    contentDescription = "Screenshot",
                                    onClick = {
                                        topBarTouchTick++
                                        engine.takeScreenshot()
                                    },
                                )
                                if (status.fpsEstimate > 0.0) {
                                    Text(
                                        text = "%.1f".format(status.fpsEstimate),
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .wrapContentWidth()
                                            .widthIn(min = 32.dp)
                                            .padding(horizontal = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Portrait handheld layout
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BgDeep)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, start = 4.dp, end = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.Black)
                        .border(1.dp, OutlineSubtle, RoundedCornerShape(2.dp))
                        .then(
                            if (activeScaleMode.equals("STRETCH", ignoreCase = true)) {
                                Modifier.fillMaxHeight(0.45f)
                            } else {
                                Modifier.aspectRatio(frameAspect)
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    glViewport(Modifier.fillMaxSize())
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactChipButton(R.drawable.ic_pause, "Menu", onClick = openPauseMenu)
                    CompactChipButton(R.drawable.ic_bookmark_add, "S1", onClick = {
                        val ok = engine.saveState(0)
                        showQuickToast(if (ok) "Saved to Slot 1" else "Save state failed")
                    })
                    CompactChipButton(R.drawable.ic_restore, "L1", onClick = {
                        val ok = engine.loadState(0)
                        showQuickToast(if (ok) "Loaded Slot 1" else "Slot 1 is empty")
                    })
                    if (settings.rewindEnabled) {
                        CompactHoldChipButton(
                            R.drawable.ic_fast_rewind,
                            "Rew",
                            active = status.isRewinding,
                            onHoldChanged = { engine.setRewindHold(it) },
                        )
                    }
                    CompactIconChipButton(
                        iconRes = R.drawable.ic_camera,
                        contentDescription = "Screenshot",
                        onClick = { engine.takeScreenshot() },
                    )
                    CompactChipButton(
                        R.drawable.ic_fast_forward,
                        if (status.isFastForward) "FF ON" else "FF",
                        active = status.isFastForward,
                        onClick = { engine.toggleFastForward() },
                    )
                    if (status.fpsEstimate > 0.0) {
                        Text(
                            text = "%.1f fps".format(status.fpsEstimate),
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 6.dp, vertical = 0.dp)
                        .graphicsLayer { alpha = if (editLayoutMode) 1f else touchControlsAlpha },
                ) {
                    val areaWPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                    val areaHPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

                    if (isGba) {
                        val lP = getPlacement(TouchControlId.L)
                        EditableControlBox(
                            controlId = TouchControlId.L,
                            placement = lP,
                            screenWPx = areaWPx,
                            screenHPx = areaHPx,
                            editMode = editLayoutMode,
                            selected = editLayoutMode && selectedControlId == TouchControlId.L,
                            onSelect = { selectedControlId = TouchControlId.L },
                            onDragDelta = { dx, dy ->
                                val next = lP.copy(
                                    offsetXFraction = (lP.offsetXFraction + dx / areaWPx).coerceIn(-0.48f, 0.48f),
                                    offsetYFraction = (lP.offsetYFraction + dy / areaHPx).coerceIn(-0.48f, 0.48f),
                                )
                                touchLayoutStore.savePlacement(consoleProfile, false, TouchControlId.L, next)
                                layoutRevision++
                            },
                            modifier = Modifier.align(Alignment.TopStart),
                        ) {
                            TouchPillButton(
                                label = "L",
                                keyBit = MgbaKeys.L,
                                width = 96.dp * btnScale * lP.scale,
                                height = 40.dp * btnScale * lP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onPressedChanged = { if (!editLayoutMode) lPressed = it },
                            )
                        }

                        val rP = getPlacement(TouchControlId.R)
                        EditableControlBox(
                            controlId = TouchControlId.R,
                            placement = rP,
                            screenWPx = areaWPx,
                            screenHPx = areaHPx,
                            editMode = editLayoutMode,
                            selected = editLayoutMode && selectedControlId == TouchControlId.R,
                            onSelect = { selectedControlId = TouchControlId.R },
                            onDragDelta = { dx, dy ->
                                val next = rP.copy(
                                    offsetXFraction = (rP.offsetXFraction + dx / areaWPx).coerceIn(-0.48f, 0.48f),
                                    offsetYFraction = (rP.offsetYFraction + dy / areaHPx).coerceIn(-0.48f, 0.48f),
                                )
                                touchLayoutStore.savePlacement(consoleProfile, false, TouchControlId.R, next)
                                layoutRevision++
                            },
                            modifier = Modifier.align(Alignment.TopEnd),
                        ) {
                            TouchPillButton(
                                label = "R",
                                keyBit = MgbaKeys.R,
                                width = 96.dp * btnScale * rP.scale,
                                height = 40.dp * btnScale * rP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onPressedChanged = { if (!editLayoutMode) rPressed = it },
                            )
                        }
                    }

                    val dpadP = getPlacement(TouchControlId.DPAD)
                    EditableControlBox(
                        controlId = TouchControlId.DPAD,
                        placement = dpadP,
                        screenWPx = areaWPx,
                        screenHPx = areaHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.DPAD,
                        onSelect = { selectedControlId = TouchControlId.DPAD },
                        onDragDelta = { dx, dy ->
                            val next = dpadP.copy(
                                offsetXFraction = (dpadP.offsetXFraction + dx / areaWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (dpadP.offsetYFraction + dy / areaHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, false, TouchControlId.DPAD, next)
                            layoutRevision++
                        },
                        modifier = Modifier.align(Alignment.CenterStart),
                    ) {
                        if (settings.useVirtualJoystick) {
                            TouchJoystick(
                                size = 152.dp * btnScale * dpadP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onMaskChanged = { if (!editLayoutMode) dpadMask = it },
                                touchSlop = 10.dp,
                            )
                        } else {
                            TouchDPad(
                                size = 152.dp * btnScale * dpadP.scale,
                                opacity = settings.controlOpacity,
                                hapticsEnabled = settings.hapticsEnabled,
                                onMaskChanged = { if (!editLayoutMode) dpadMask = it },
                                touchSlop = 10.dp,
                            )
                        }
                    }

                    val abP = getPlacement(TouchControlId.AB)
                    EditableControlBox(
                        controlId = TouchControlId.AB,
                        placement = abP,
                        screenWPx = areaWPx,
                        screenHPx = areaHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.AB,
                        onSelect = { selectedControlId = TouchControlId.AB },
                        onDragDelta = { dx, dy ->
                            val next = abP.copy(
                                offsetXFraction = (abP.offsetXFraction + dx / areaWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (abP.offsetYFraction + dy / areaHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, false, TouchControlId.AB, next)
                            layoutRevision++
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    ) {
                        TouchActionCluster(
                            buttonSize = 62.dp * btnScale * abP.scale,
                            opacity = settings.controlOpacity,
                            hapticsEnabled = settings.hapticsEnabled,
                            onMaskChanged = { if (!editLayoutMode) actionMask = it },
                            touchSlop = 10.dp,
                        )
                    }

                    val selP = getPlacement(TouchControlId.SELECT)
                    EditableControlBox(
                        controlId = TouchControlId.SELECT,
                        placement = selP,
                        screenWPx = areaWPx,
                        screenHPx = areaHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.SELECT,
                        onSelect = { selectedControlId = TouchControlId.SELECT },
                        onDragDelta = { dx, dy ->
                            val next = selP.copy(
                                offsetXFraction = (selP.offsetXFraction + dx / areaWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (selP.offsetYFraction + dy / areaHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, false, TouchControlId.SELECT, next)
                            layoutRevision++
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(end = 98.dp, bottom = 4.dp),
                    ) {
                        TouchPillButton(
                            label = "SELECT",
                            keyBit = MgbaKeys.SELECT,
                            width = 76.dp * btnScale * selP.scale,
                            height = 30.dp * btnScale * selP.scale,
                            opacity = settings.controlOpacity,
                            hapticsEnabled = settings.hapticsEnabled,
                            onPressedChanged = { if (!editLayoutMode) selectPressed = it },
                        )
                    }

                    val stP = getPlacement(TouchControlId.START)
                    EditableControlBox(
                        controlId = TouchControlId.START,
                        placement = stP,
                        screenWPx = areaWPx,
                        screenHPx = areaHPx,
                        editMode = editLayoutMode,
                        selected = editLayoutMode && selectedControlId == TouchControlId.START,
                        onSelect = { selectedControlId = TouchControlId.START },
                        onDragDelta = { dx, dy ->
                            val next = stP.copy(
                                offsetXFraction = (stP.offsetXFraction + dx / areaWPx).coerceIn(-0.48f, 0.48f),
                                offsetYFraction = (stP.offsetYFraction + dy / areaHPx).coerceIn(-0.48f, 0.48f),
                            )
                            touchLayoutStore.savePlacement(consoleProfile, false, TouchControlId.START, next)
                            layoutRevision++
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 98.dp, bottom = 4.dp),
                    ) {
                        TouchPillButton(
                            label = "START",
                            keyBit = MgbaKeys.START,
                            width = 76.dp * btnScale * stP.scale,
                            height = 30.dp * btnScale * stP.scale,
                            opacity = settings.controlOpacity,
                            hapticsEnabled = settings.hapticsEnabled,
                            onPressedChanged = { if (!editLayoutMode) startPressed = it },
                        )
                    }
                }
            }
        }

        // Floating toolbar when editing touch control layout.
        if (editLayoutMode) {
            val activeCid = selectedControlId ?: TouchControlId.DPAD
            val activePlacement = getPlacement(activeCid)
            Surface(
                color = Color(0xEE151926),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(20f)
                    .padding(top = 18.dp, start = 16.dp, end = 16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Editing ${consoleProfile.label} • ${if (isLandscape) "Landscape" else "Portrait"} (${activeCid.label})",
                        color = Color(0xFFF1F5F9),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Size", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        Slider(
                            value = activePlacement.scale,
                            onValueChange = { s ->
                                touchLayoutStore.savePlacement(
                                    consoleProfile,
                                    isLandscape,
                                    activeCid,
                                    activePlacement.copy(scale = s.coerceIn(0.65f, 1.55f)),
                                )
                                layoutRevision++
                            },
                            valueRange = 0.65f..1.55f,
                            modifier = Modifier.width(120.dp),
                        )
                        TextButton(
                            onClick = {
                                touchLayoutStore.resetProfile(consoleProfile, isLandscape)
                                layoutRevision++
                            },
                        ) {
                            Text("Reset", color = AccentAmber, fontSize = 12.sp)
                        }
                        FilledTonalButton(
                            onClick = {
                                editLayoutMode = false
                                engine.startLoop()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Done", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !status.statusBanner.isNullOrBlank() && !editLayoutMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .zIndex(10f)
                .align(Alignment.TopCenter)
                .padding(top = if (isLandscape) 34.dp else 44.dp),
        ) {
            Surface(
                color = Color(0xEE151926),
                shape = CircleShape,
                border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = status.statusBanner.orEmpty(),
                    color = Color(0xFFF1F5F9),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (menuOpen) {
        var slots by remember(menuOpen, status.rom) { mutableStateOf(engine.listSaveStates()) }
        var pendingDeleteSlot by remember { mutableStateOf<SaveStateSlot?>(null) }
        var cheatsDialogOpen by remember { mutableStateOf(false) }
        var cheats by remember(menuOpen, status.rom) { mutableStateOf(engine.listCheats()) }
        val refreshSlots = { slots = engine.listSaveStates() }
        val hasSyncFolder = !settings.saveSyncTreeUri.isNullOrBlank()
        val enabledCheatsCount = cheats.count { it.enabled }

        val tonalButtonColors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            disabledContainerColor = SurfaceElevated.copy(alpha = 0.6f),
            disabledContentColor = TextMuted.copy(alpha = 0.55f),
        )
        val outlinedButtonBorder = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.45f))
        val disabledOutlinedBorder = BorderStroke(1.dp, OutlineSubtle.copy(alpha = 0.6f))
        val outlinedButtonColors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = TextMuted.copy(alpha = 0.55f),
        )

        val saveStatesBlock: @Composable (Modifier) -> Unit = { mod ->
            val topRow = slots.take(3)
            val bottomRow = slots.drop(3).take(3)
            Column(
                modifier = mod,
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp),
                ) {
                    topRow.forEach { slot ->
                        StateSlotCard(
                            slot = slot,
                            frameAspect = frameAspect,
                            compact = isLandscape,
                            bitmap = remember(slot.timestampMs, slot.exists) {
                                if (slot.exists) engine.saveStateManager.loadThumbnail(slot) else null
                            },
                            onSave = {
                                engine.saveState(slot.slot)
                                scope.launch {
                                    delay(180)
                                    refreshSlots()
                                }
                            },
                            onLoad = {
                                if (engine.loadState(slot.slot)) {
                                    resumeFromMenu()
                                }
                            },
                            onDelete = { pendingDeleteSlot = slot },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp),
                ) {
                    bottomRow.forEach { slot ->
                        StateSlotCard(
                            slot = slot,
                            frameAspect = frameAspect,
                            compact = isLandscape,
                            bitmap = remember(slot.timestampMs, slot.exists) {
                                if (slot.exists) engine.saveStateManager.loadThumbnail(slot) else null
                            },
                            onSave = {
                                engine.saveState(slot.slot)
                                scope.launch {
                                    delay(180)
                                    refreshSlots()
                                }
                            },
                            onLoad = {
                                if (engine.loadState(slot.slot)) {
                                    resumeFromMenu()
                                }
                            },
                            onDelete = { pendingDeleteSlot = slot },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        val controlsBlock: @Composable (Modifier) -> Unit = { mod ->
            Column(
                modifier = mod,
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 7.dp else 10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = if (isLandscape) 5.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(
                            if (settings.muteOnFastForward) R.drawable.ic_volume_off else R.drawable.ic_volume_up
                        ),
                        contentDescription = null,
                        tint = AccentViolet,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isLandscape) "Mute on FF" else "Mute audio on fast-forward",
                        fontSize = if (isLandscape) 12.sp else 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.muteOnFastForward,
                        onCheckedChange = appSettings::setMuteOnFastForward,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF0D0B1E),
                            checkedTrackColor = AccentViolet,
                        ),
                    )
                }

                if (status.hasSolar) {
                    val solarInteraction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceElevated)
                            .padding(horizontal = 12.dp, vertical = if (isLandscape) 6.dp else 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_wb_sunny),
                                contentDescription = null,
                                tint = AccentAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Solar sensor",
                                fontSize = if (isLandscape) 12.sp else 13.sp,
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${settings.solarLevel} / 10",
                                fontSize = 12.sp,
                                color = AccentAmber,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = settings.solarLevel.toFloat(),
                            onValueChange = { engine.setSolarLevel(it.roundToInt()) },
                            valueRange = 0f..10f,
                            steps = 9,
                            interactionSource = solarInteraction,
                            thumb = {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(AccentAmber),
                                )
                            },
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier = Modifier.height(5.dp),
                                    drawStopIndicator = null,
                                    thumbTrackGapSize = 0.dp,
                                    colors = SliderDefaults.colors(
                                        activeTrackColor = AccentAmber,
                                        inactiveTrackColor = OutlineSubtle,
                                    ),
                                )
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { cheatsDialogOpen = true },
                        colors = tonalButtonColors,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_code),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (enabledCheatsCount > 0) "Cheats ($enabledCheatsCount)" else "Cheats",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OutlinedButton(
                        onClick = { engine.takeScreenshot() },
                        colors = outlinedButtonColors,
                        border = outlinedButtonBorder,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_camera),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("Screenshot", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { scope.launch { engine.forcePushSync() } },
                            enabled = hasSyncFolder,
                            colors = tonalButtonColors,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_cloud_upload),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Flush & Push", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (engine.forcePullAndReload()) {
                                        onMenuOpenChange(false)
                                    }
                                }
                            },
                            enabled = hasSyncFolder,
                            colors = outlinedButtonColors,
                            border = if (hasSyncFolder) outlinedButtonBorder else disabledOutlinedBorder,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_cloud_download),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Pull .sav", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    if (!hasSyncFolder) {
                        Text(
                            text = "Set a .sav sync folder in Settings to enable push/pull.",
                            color = TextMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SheetActionButton(
                        iconRes = R.drawable.ic_edit,
                        label = "Layout",
                        compact = isLandscape,
                        onClick = {
                            onMenuOpenChange(false)
                            editLayoutMode = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SheetActionButton(
                        iconRes = R.drawable.ic_restart_alt,
                        label = "Reset",
                        compact = isLandscape,
                        onClick = {
                            engine.reset()
                            resumeFromMenu()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SheetActionButton(
                        iconRes = R.drawable.ic_settings,
                        label = "Settings",
                        compact = isLandscape,
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                    )
                    SheetActionButton(
                        iconRes = R.drawable.ic_exit_to_app,
                        label = "Quit",
                        tint = AccentAmber,
                        borderColor = AccentAmber.copy(alpha = 0.4f),
                        compact = isLandscape,
                        onClick = {
                            onMenuOpenChange(false)
                            onExitToLibrary()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        ModalBottomSheet(
            onDismissRequest = resumeFromMenu,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            sheetMaxWidth = if (isLandscape) Dp.Unspecified else BottomSheetDefaults.SheetMaxWidth,
            dragHandle = if (isLandscape) {
                {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 6.dp)
                            .width(34.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(OutlineSubtle),
                    )
                }
            } else {
                { BottomSheetDefaults.DragHandle() }
            },
            containerColor = SurfaceCard,
            contentColor = TextPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = if (isLandscape) 16.dp else 18.dp)
                    .padding(bottom = if (isLandscape) 14.dp else 26.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = status.rom?.displayName ?: status.gameTitle,
                            fontSize = if (isLandscape) 15.sp else 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = listOfNotNull(
                                    status.rom?.platform?.label,
                                    status.gameCode.takeIf { it.isNotBlank() },
                                ).joinToString(" • "),
                                fontSize = 11.sp,
                                color = TextMuted,
                            )
                            if (status.hasRtc) {
                                Surface(
                                    color = AccentAmber.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_schedule),
                                            contentDescription = null,
                                            tint = AccentAmber,
                                            modifier = Modifier.size(10.dp),
                                        )
                                        Text(
                                            text = "RTC Active",
                                            color = AccentAmber,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                            if (status.patchAppliedName != null) {
                                Surface(
                                    color = AccentViolet.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "Patched",
                                        color = AccentViolet,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            if (isLandscape && !status.lastSyncMessage.isNullOrBlank()) {
                                Text(
                                    text = status.lastSyncMessage.orEmpty(),
                                    color = if (hasSyncFolder) MaterialTheme.colorScheme.onPrimaryContainer else TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Surface(
                        color = AccentViolet,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = resumeFromMenu),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = if (isLandscape) 7.dp else 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_play_arrow),
                                contentDescription = null,
                                tint = Color(0xFF0D0B1E),
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Resume", color = Color(0xFF0D0B1E), fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }

                if (isLandscape) {
                    Spacer(Modifier.height(10.dp))
                    val slotsWeight = if (frameAspect < 1.25f) 1.05f else 1.32f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        saveStatesBlock(Modifier.weight(slotsWeight))
                        controlsBlock(Modifier.weight(1f))
                    }
                } else {
                    status.lastSyncMessage?.let { msg ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = msg,
                            color = if (hasSyncFolder) MaterialTheme.colorScheme.onPrimaryContainer else TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Save States", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentViolet)
                    Spacer(Modifier.height(8.dp))
                    saveStatesBlock(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    controlsBlock(Modifier.fillMaxWidth())
                }
            }
        }

        if (cheatsDialogOpen) {
            CheatsDialog(
                cheats = cheats,
                onDismiss = { cheatsDialogOpen = false },
                onAddCheat = { name, code, type ->
                    cheats = engine.addCheat(name, code, type)
                },
                onToggleCheat = { id, enabled ->
                    cheats = engine.toggleCheat(id, enabled)
                },
                onDeleteCheat = { id ->
                    cheats = engine.deleteCheat(id)
                },
            )
        }

        pendingDeleteSlot?.let { slot ->
            AlertDialog(
                onDismissRequest = { pendingDeleteSlot = null },
                containerColor = SurfaceElevated,
                title = { Text("Delete Slot ${slot.slot + 1}?", color = TextPrimary) },
                text = {
                    Text(
                        "Permanently delete this save state and its screenshot? Your battery save (.sav) is not affected.",
                        color = TextMuted,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        engine.deleteState(slot.slot)
                        refreshSlots()
                        pendingDeleteSlot = null
                    }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteSlot = null }) {
                        Text("Cancel", color = TextMuted)
                    }
                },
            )
        }
    }
}

@Composable
private fun CheatsDialog(
    cheats: List<CheatEntry>,
    onDismiss: () -> Unit,
    onAddCheat: (name: String, code: String, type: CheatType) -> Unit,
    onToggleCheat: (id: String, enabled: Boolean) -> Unit,
    onDeleteCheat: (id: String) -> Unit,
) {
    var nameInput by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(CheatType.AUTO) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text("Cheats", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (cheats.isEmpty()) {
                    Text(
                        text = "No cheats saved for this ROM yet. Supports GameShark, Action Replay, CodeBreaker, and Game Genie.",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                } else {
                    cheats.forEach { entry ->
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, OutlineSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${entry.type.label} • ${entry.code.replace("\n", " ")}",
                                        color = TextMuted,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = entry.enabled,
                                    onCheckedChange = { onToggleCheat(entry.id, it) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color(0xFF0D0B1E),
                                        checkedTrackColor = AccentViolet,
                                    ),
                                )
                                IconButton(
                                    onClick = { onDeleteCheat(entry.id) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_delete_outline),
                                        contentDescription = "Delete cheat",
                                        tint = TextMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = OutlineSubtle.copy(alpha = 0.7f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(vertical = 2.dp),
                )

                Text("Add Cheat", color = AccentViolet, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    label = { Text("Code (one per line)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CheatType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(type.label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
                FilledTonalButton(
                    onClick = {
                        if (codeInput.isNotBlank()) {
                            onAddCheat(nameInput, codeInput, selectedType)
                            nameInput = ""
                            codeInput = ""
                        }
                    },
                    enabled = codeInput.isNotBlank(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Cheat")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = MaterialTheme.colorScheme.primary)
            }
        },
    )
}

@Composable
private fun EditableControlBox(
    controlId: TouchControlId,
    placement: ControlPlacement,
    screenWPx: Float,
    screenHPx: Float,
    editMode: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val latestOnDrag by androidx.compose.runtime.rememberUpdatedState(onDragDelta)
    val latestOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelect)

    Box(
        modifier = modifier
            .offset {
                IntOffset(
                    x = (placement.offsetXFraction * screenWPx).roundToInt(),
                    y = (placement.offsetYFraction * screenHPx).roundToInt(),
                )
            }
            .then(
                if (editMode) {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) AccentViolet.copy(alpha = 0.22f)
                            else Color(0x440B0D14)
                        )
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) AccentViolet else Color.White.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .pointerInput(controlId) {
                            detectTapGestures { latestOnSelect() }
                        }
                        .pointerInput(controlId) {
                            detectDragGestures(
                                onDragStart = { latestOnSelect() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    latestOnDrag(dragAmount.x, dragAmount.y)
                                },
                            )
                        }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun SheetActionButton(
    @DrawableRes iconRes: Int,
    label: String,
    tint: Color = MaterialTheme.colorScheme.primary,
    borderColor: Color = AccentViolet.copy(alpha = 0.4f),
    compact: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = tint),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        modifier = modifier.height(if (compact) 52.dp else 60.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier.size(if (compact) 17.dp else 19.dp),
            )
            Text(
                text = label,
                fontSize = if (compact) 11.sp else 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TopStripPill(
    @DrawableRes iconRes: Int,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        color = if (active) AccentViolet else Color(0x6623283B),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) Color.White.copy(alpha = 0.45f) else Color(0x33FFFFFF)),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = if (active) Color(0xFF0D0B1E) else Color(0xFFE2E8F0),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) Color(0xFF0D0B1E) else Color(0xFFE2E8F0),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TopStripHoldPill(
    @DrawableRes iconRes: Int,
    label: String,
    active: Boolean = false,
    onHoldChanged: (Boolean) -> Unit,
) {
    Surface(
        color = if (active) AccentAmber else Color(0x6623283B),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) Color.White.copy(alpha = 0.45f) else Color(0x33FFFFFF)),
        modifier = Modifier
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onHoldChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onHoldChanged(false)
                        }
                    }
                )
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = if (active) Color(0xFF0D0B1E) else Color(0xFFE2E8F0),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) Color(0xFF0D0B1E) else Color(0xFFE2E8F0),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TopStripIconPill(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0x6623283B),
        shape = CircleShape,
        border = BorderStroke(1.dp, Color(0x33FFFFFF)),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = Color(0xFFE2E8F0),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun CompactChipButton(
    @DrawableRes iconRes: Int,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        color = if (active) AccentViolet else Color(0xCC1D2233),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) Color.White.copy(alpha = 0.5f) else OutlineSubtle),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = if (active) Color(0xFF0D0B1E) else TextPrimary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) Color(0xFF0D0B1E) else TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CompactHoldChipButton(
    @DrawableRes iconRes: Int,
    label: String,
    active: Boolean = false,
    onHoldChanged: (Boolean) -> Unit,
) {
    Surface(
        color = if (active) AccentAmber else Color(0xCC1D2233),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) Color.White.copy(alpha = 0.5f) else OutlineSubtle),
        modifier = Modifier
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onHoldChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onHoldChanged(false)
                        }
                    }
                )
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = if (active) Color(0xFF0D0B1E) else TextPrimary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) Color(0xFF0D0B1E) else TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CompactIconChipButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0xCC1D2233),
        shape = CircleShape,
        border = BorderStroke(1.dp, OutlineSubtle),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = TextPrimary,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun StateSlotCard(
    slot: SaveStateSlot,
    frameAspect: Float,
    compact: Boolean = false,
    bitmap: Bitmap?,
    onSave: () -> Unit,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(SurfaceElevated)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(9.dp))
            .padding(if (compact) 4.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(frameAspect)
                .clip(RoundedCornerShape(5.dp))
                .background(BgDeep)
                .clickable { if (slot.exists) onLoad() else onSave() },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Slot ${slot.slot + 1}",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "Slot ${slot.slot + 1}",
                    color = TextMuted,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (slot.exists) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp)
                        .background(Color(0x99000000), CircleShape),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_delete_outline),
                        contentDescription = "Delete",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (slot.exists) {
                    DateUtils.getRelativeTimeSpanString(slot.timestampMs).toString()
                        .replace(" minutes ago", "m")
                        .replace(" minute ago", "m")
                        .replace(" seconds ago", "s")
                } else {
                    "Empty"
                },
                color = TextMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "SAVE",
                color = AccentViolet,
                fontSize = if (compact) 9.5.sp else 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onSave)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}
