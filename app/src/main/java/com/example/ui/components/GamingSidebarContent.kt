package com.example.ui.components

import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.ConnectionAlertEngine
import com.example.data.ConnectionAlertStatus
import com.example.data.DeviceControlEngine
import com.example.service.ElapsedSessionTimer
import com.example.data.ConnectionStabilityLevel
import com.example.data.MembershipManager
import com.example.data.OverlayConfig
import com.example.data.OverlayPreferences
import com.example.data.QuickBoostEngine
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun GamingSidebarContent(
    isOpen: Boolean,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    memoryUsage: Int,
    availMemory: Float,
    batteryTemp: Float,
    batteryLevel: Int,
    thermalStatus: String,
    thermalHeadroom: Float = -1f,
    pingMs: Int,
    jitterMs: Int = 0,
    isNetworkConnected: Boolean = true,
    connectionType: String = "Wi-Fi",
    wifiBandLabel: String? = null,
    packetLossPercent: Int = 0,
    refreshRateHz: Float = 60f,
    isCharging: Boolean = false,
    triggerPosition: String = "Center",
    triggerWidthDp: Int = 24,
    initialCompactMode: Boolean = false,
    initialAccentTheme: String = "Cyan",
    initialPanelOpacity: Float = 0.94f,
    autopilotStatusLabel: String = "Manual Control",
    targetGameTitle: String = "",
    activeProfileLabel: String = "Balanced",
    protectionAlertHeadline: String? = null,
    sessionSeconds: Long? = null,
    isTimerRunning: Boolean = true,
    onToggleTimer: (() -> Unit)? = null,
    onResetTimer: (() -> Unit)? = null,
    onSelectProfile: ((String) -> Unit)? = null,
    onRefreshPing: (() -> Unit)? = null,
    onOpenNetworkTools: (() -> Unit)? = null,
    onOpenSensitivityCalc: (() -> Unit)? = null,
    onRequestAimTrainer: (() -> Unit)? = null,
    isAimTrainerQueued: Boolean = false,
    aimTrainerStatusHint: String? = null,
    onCancelAimTrainerQueue: (() -> Unit)? = null,
    onPersistAppearance: ((accent: String, opacity: Float, compact: Boolean) -> Unit)? = null,
    onUpdateOverlayConfig: (((OverlayConfig) -> OverlayConfig) -> Unit)? = null,
    onModeChange: ((isCompact: Boolean) -> Unit)? = null,
    onStopService: (() -> Unit)? = null,
    onEndSession: (() -> Unit)? = null,
    onDragHandleY: ((Float) -> Unit)? = null,
    canWriteBrightnessOverride: Boolean? = null,
    brightnessLevelOverride: Int? = null,
    onAdjustBrightness: ((Int) -> Unit)? = null,
    isSystemOverlay: Boolean = onDragHandleY != null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val localTimer = remember { ElapsedSessionTimer().apply { start() } }
    var localSeconds by remember { mutableStateOf(0L) }
    var localTimerRunning by remember { mutableStateOf(true) }
    val effectiveSeconds = sessionSeconds ?: localSeconds
    val effectiveTimerRunning = if (sessionSeconds != null) isTimerRunning else localTimerRunning

    DisposableEffect(lifecycleOwner, sessionSeconds == null) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleResumed = true
                    if (sessionSeconds == null && localTimerRunning) {
                        localTimer.start()
                        localSeconds = localTimer.elapsedSeconds()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleResumed = false
                    if (sessionSeconds == null) {
                        localTimer.pause()
                        localSeconds = localTimer.elapsedSeconds()
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var isCompactMode by remember(initialCompactMode) { mutableStateOf(initialCompactMode) }
    var handleOffsetY by remember { mutableFloatStateOf(0f) }
    var selectedProfileMode by remember(activeProfileLabel) { mutableStateOf(activeProfileLabel) }
    var showAppearanceMenu by remember { mutableStateOf(false) }
    var showQuickBoostPanel by remember { mutableStateOf(false) }
    var showCrosshairPanel by remember { mutableStateOf(false) }

    val entitlement by MembershipManager.entitlement.collectAsState()
    val quickBoostState by QuickBoostEngine.state.collectAsState()
    val quickBoostScope = rememberCoroutineScope()
    val overlayConfig by OverlayPreferences.config.collectAsState()
    var selectedAccent by remember(initialAccentTheme) { mutableStateOf(initialAccentTheme) }
    var overlayAlpha by remember(initialPanelOpacity) { mutableFloatStateOf(initialPanelOpacity) }
    var proThemeHint by remember { mutableStateOf<String?>(null) }

    val applyOverlayConfigUpdate: ((OverlayConfig) -> OverlayConfig) -> Unit = remember(onUpdateOverlayConfig, context) {
        { transform ->
            if (onUpdateOverlayConfig != null) {
                onUpdateOverlayConfig(transform)
            } else {
                OverlayPreferences.update(context, transform)
            }
        }
    }

    val hasOverlayPermission = remember(isOpen, showCrosshairPanel, isSystemOverlay) {
        isSystemOverlay || Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }

    val connectionAlert = remember(
        isNetworkConnected,
        connectionType,
        wifiBandLabel,
        pingMs,
        jitterMs,
        packetLossPercent
    ) {
        ConnectionAlertEngine.evaluate(
            isConnected = isNetworkConnected,
            connectionType = connectionType,
            wifiBandLabel = wifiBandLabel,
            pingMs = pingMs,
            jitterMs = jitterMs,
            packetLossPercent = packetLossPercent
        )
    }

    val effectiveAccent = if (selectedAccent != "Cyan" && !entitlement.allowOverlayTheming) {
        "Cyan"
    } else {
        selectedAccent
    }

    // HUD 2.0 default tactical accent: Crimson Red with Midnight Black & Metallic Silver surfaces
    val accentColor = when (effectiveAccent) {
        "Purple" -> NeonPurple
        "Green" -> NeonGreen
        "OLED" -> MetallicSilver
        else -> ZeroXAccentBright
    }

    // Permission-gated inline brightness state (read-only on expand; never writes silently)
    var localCanWriteBrightness by remember {
        mutableStateOf(
            canWriteBrightnessOverride ?: (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(context)
            )
        )
    }
    var localBrightnessLevel by remember(brightnessLevelOverride) {
        mutableIntStateOf((brightnessLevelOverride ?: 128).coerceIn(1, 255))
    }
    val effectiveCanWriteBrightness = canWriteBrightnessOverride ?: localCanWriteBrightness
    val effectiveBrightnessLevel = brightnessLevelOverride ?: localBrightnessLevel

    LaunchedEffect(isOpen, isCompactMode, canWriteBrightnessOverride) {
        if (isOpen && !isCompactMode && canWriteBrightnessOverride == null) {
            val (writable, level) = withContext(Dispatchers.IO) {
                val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.System.canWrite(context)
                val current = if (allowed) {
                    try {
                        Settings.System.getInt(
                            context.contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS,
                            localBrightnessLevel
                        ).coerceIn(1, 255)
                    } catch (_: Throwable) {
                        localBrightnessLevel
                    }
                } else {
                    localBrightnessLevel
                }
                allowed to current
            }
            localCanWriteBrightness = writable
            if (writable) localBrightnessLevel = level
        }
    }

    val handleBrightnessAdjust: (Int) -> Unit = remember(onAdjustBrightness, context, quickBoostScope) {
        { level ->
            val clamped = level.coerceIn(1, 255)
            localBrightnessLevel = clamped
            if (onAdjustBrightness != null) {
                onAdjustBrightness(clamped)
            } else {
                quickBoostScope.launch {
                    DeviceControlEngine.applyManualBrightnessAdjustment(
                        context = context,
                        database = com.example.data.GameBoostDatabase.getDatabase(context),
                        mode = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                        level = clamped
                    )
                }
            }
        }
    }

    // Only tick the in-app sidebar timer when expanded, running, and Activity lifecycle is RESUMED
    LaunchedEffect(sessionSeconds == null, localTimerRunning, isOpen, isLifecycleResumed) {
        if (sessionSeconds == null && isOpen && isLifecycleResumed) {
            localSeconds = localTimer.elapsedSeconds()
            while (localTimerRunning) {
                delay(1000L)
                localSeconds = localTimer.elapsedSeconds()
            }
        }
    }

    // Adaptive HUD 2.0: refresh Quick Boost engine state ONLY when the Quick Boost panel is visible
    LaunchedEffect(
        isOpen,
        isCompactMode,
        showQuickBoostPanel,
        batteryTemp,
        batteryLevel,
        isCharging,
        thermalStatus,
        memoryUsage,
        availMemory,
        refreshRateHz,
        pingMs,
        jitterMs,
        packetLossPercent,
        isNetworkConnected,
        connectionType,
        wifiBandLabel
    ) {
        if (isOpen && !isCompactMode && showQuickBoostPanel) {
            QuickBoostEngine.refreshStateAsync(
                context = context,
                batteryTempC = batteryTemp,
                batteryLevelPercent = batteryLevel,
                isCharging = isCharging,
                thermalStatus = thermalStatus,
                memoryUsagePercent = memoryUsage,
                availableMemoryGb = availMemory,
                displayRefreshRate = refreshRateHz,
                pingMs = pingMs,
                jitterMs = jitterMs,
                packetLossPercent = packetLossPercent,
                isNetworkConnected = isNetworkConnected,
                connectionType = connectionType,
                wifiBandLabel = wifiBandLabel
            )
        }
    }


    val triggerAlignment = when (triggerPosition) {
        "Top" -> Alignment.TopEnd
        "Bottom" -> Alignment.BottomEnd
        else -> Alignment.CenterEnd
    }

    BoxWithConstraints(
        modifier = if (isSystemOverlay && (!isOpen || isCompactMode)) {
            modifier.wrapContentSize()
        } else {
            modifier.fillMaxSize()
        }
    ) {
        val isDualWingLandscape = maxWidth >= 520.dp && maxWidth > maxHeight

        // Collapsed Floating Edge Handle
        if (!isOpen) {
            val handleWidth = triggerWidthDp.coerceAtLeast(24).dp
            val touchModifier = if (isSystemOverlay) {
                Modifier
            } else {
                Modifier
                    .align(triggerAlignment)
                    .offset(y = handleOffsetY.dp)
                    .padding(vertical = 36.dp)
                    .pointerInput(Unit) {
                        val touchSlop = viewConfiguration.touchSlop
                        val swipeOpenPx = with(density) { 24.dp.toPx() }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var totalDx = 0f
                            var totalDy = 0f
                            var isDragging = false
                            var openedBySwipe = false
                            var cancelled = false
                            var lastPos = down.position

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed && !isDragging) {
                                    cancelled = true
                                    break
                                }
                                if (!change.pressed) break
                                val dx = change.position.x - lastPos.x
                                val dy = change.position.y - lastPos.y
                                lastPos = change.position
                                totalDx += dx
                                totalDy += dy

                                if (!isDragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                                    if (abs(totalDx) > swipeOpenPx && abs(totalDx) > abs(totalDy) * 1.15f) {
                                        openedBySwipe = true
                                        change.consume()
                                        onOpen()
                                        break
                                    } else {
                                        isDragging = true
                                    }
                                }
                                if (isDragging) {
                                    change.consume()
                                    handleOffsetY = (handleOffsetY + (dy / density.density)).coerceIn(-260f, 260f)
                                }
                            }
                            if (!cancelled && !isDragging && !openedBySwipe) {
                                onOpen()
                            }
                        }
                    }
            }

            val edgeShape = remember {
                GenericShape { size, _ ->
                    val w = size.width
                    val h = size.height
                    moveTo(w, 0f)
                    lineTo(w * 0.35f, h * 0.14f)
                    lineTo(0f, h * 0.32f)
                    lineTo(0f, h * 0.68f)
                    lineTo(w * 0.35f, h * 0.86f)
                    lineTo(w, h)
                    close()
                }
            }

            Box(
                modifier = touchModifier
                    .widthIn(min = 44.dp)
                    .heightIn(min = 80.dp)
                    .padding(start = 16.dp)
                    .testTag("overlay_edge_handle"),
                contentAlignment = Alignment.CenterEnd
            ) {
                Surface(
                    modifier = Modifier
                        .width(handleWidth.coerceIn(16.dp, 26.dp))
                        .height(74.dp),
                    shape = edgeShape,
                    color = CanvasMidnightDeep.copy(alpha = 0.90f),
                    border = BorderStroke(1.2.dp, accentColor.copy(alpha = 0.88f)),
                    shadowElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(4.5.dp)
                                .clip(CircleShape)
                                .background(if (effectiveTimerRunning) accentColor else MetallicSilverMuted)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .height(26.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Brush.verticalGradient(listOf(MetallicSilver, accentColor)))
                        )
                    }
                }
            }
        }

        // Expanded View: Compact Pill OR Landscape Dual-Wing HUD OR Portrait Single-Wing HUD
        if (isCompactMode) {
            AnimatedVisibility(
                visible = isOpen,
                enter = slideInHorizontally(animationSpec = tween(180), initialOffsetX = { it / 2 }) + fadeIn(tween(150)),
                exit = slideOutHorizontally(animationSpec = tween(150), targetOffsetX = { it / 2 }) + fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                CompactHudPill(
                    formattedTime = formatSessionTime(effectiveSeconds),
                    batteryTemp = batteryTemp,
                    thermalStatus = thermalStatus,
                    pingMs = pingMs,
                    batteryLevel = batteryLevel,
                    connectionAlert = connectionAlert,
                    accentColor = accentColor,
                    onExpand = {
                        isCompactMode = false
                        onModeChange?.invoke(false)
                    },
                    onClose = onClose
                )
            }
        } else if (isDualWingLandscape) {
            AnimatedVisibility(
                visible = isOpen,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(130)),
                modifier = Modifier.fillMaxSize()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("overlay_sidebar_panel"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LandscapeLeftWing(
                        accentColor = accentColor,
                        overlayAlpha = overlayAlpha,
                        targetGameTitle = targetGameTitle,
                        refreshRateHz = refreshRateHz,
                        memoryUsage = memoryUsage,
                        availMemory = availMemory,
                        batteryTemp = batteryTemp,
                        thermalStatus = thermalStatus,
                        protectionAlertHeadline = protectionAlertHeadline,
                        autopilotStatusLabel = autopilotStatusLabel,
                        selectedProfileMode = selectedProfileMode,
                        isAimTrainerQueued = isAimTrainerQueued,
                        aimTrainerStatusHint = aimTrainerStatusHint,
                        onSelectProfile = { mode ->
                            selectedProfileMode = mode
                            onSelectProfile?.invoke(mode)
                        },
                        onRefreshPing = onRefreshPing,
                        onOpenNetworkTools = onOpenNetworkTools,
                        onOpenSensitivityCalc = onOpenSensitivityCalc,
                        onRequestAimTrainer = onRequestAimTrainer,
                        onCancelAimTrainerQueue = onCancelAimTrainerQueue,
                        connectionAlertStatus = connectionAlert,
                        isLivePingAlertsEnabled = overlayConfig.livePingAlertsEnabled,
                        onToggleLivePingAlerts = { enabled ->
                            applyOverlayConfigUpdate { it.copy(livePingAlertsEnabled = enabled) }
                        },
                        modifier = Modifier
                            .widthIn(min = 216.dp, max = 252.dp)
                            .fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .animateEnterExit(
                                enter = slideInHorizontally(initialOffsetX = { -it }),
                                exit = slideOutHorizontally(targetOffsetX = { -it })
                            )
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose
                            )
                            .testTag("overlay_center_passthrough")
                    )

                    LandscapeRightWing(
                        context = context,
                        accentColor = accentColor,
                        overlayAlpha = overlayAlpha,
                        formattedTime = formatSessionTime(effectiveSeconds),
                        effectiveTimerRunning = effectiveTimerRunning,
                        pingMs = pingMs,
                        jitterMs = jitterMs,
                        batteryLevel = batteryLevel,
                        isCharging = isCharging,
                        showAppearanceMenu = showAppearanceMenu,
                        effectiveAccent = effectiveAccent,
                        entitlement = entitlement,
                        proThemeHint = proThemeHint,
                        onToggleCompact = {
                            isCompactMode = true
                            onModeChange?.invoke(true)
                        },
                        onClose = onClose,
                        onToggleTimer = {
                            if (onToggleTimer != null) onToggleTimer()
                            else {
                                localTimerRunning = localTimer.toggle()
                                localSeconds = localTimer.elapsedSeconds()
                            }
                        },
                        onResetTimer = {
                            if (onResetTimer != null) onResetTimer()
                            else {
                                localTimer.reset()
                                localSeconds = 0L
                            }
                        },
                        onRefreshPing = onRefreshPing,
                        onToggleAppearanceMenu = { showAppearanceMenu = !showAppearanceMenu },
                        onSelectAccent = { accent ->
                            val isProTheme = accent != "Cyan"
                            if (!isProTheme || entitlement.allowOverlayTheming) {
                                proThemeHint = null
                                selectedAccent = accent
                                onPersistAppearance?.invoke(accent, overlayAlpha, isCompactMode)
                            } else {
                                proThemeHint = "$accent theme requires Pro."
                            }
                        },
                        onChangeAlpha = { alpha ->
                            overlayAlpha = alpha
                            onPersistAppearance?.invoke(selectedAccent, alpha, isCompactMode)
                        },
                        onStopService = onStopService,
                        onEndSession = onEndSession,
                        showQuickBoostPanel = showQuickBoostPanel,
                        quickBoostState = quickBoostState,
                        onToggleQuickBoostPanel = {
                            val next = !showQuickBoostPanel
                            showQuickBoostPanel = next
                            if (next) {
                                quickBoostScope.launch {
                                    QuickBoostEngine.refreshStateAsync(
                                        context = context,
                                        batteryTempC = batteryTemp,
                                        batteryLevelPercent = batteryLevel,
                                        isCharging = isCharging,
                                        thermalStatus = thermalStatus,
                                        memoryUsagePercent = memoryUsage,
                                        availableMemoryGb = availMemory,
                                        displayRefreshRate = refreshRateHz,
                                        pingMs = pingMs,
                                        jitterMs = jitterMs,
                                        packetLossPercent = packetLossPercent,
                                        isNetworkConnected = isNetworkConnected,
                                        connectionType = connectionType,
                                        wifiBandLabel = wifiBandLabel
                                    )
                                }
                            }
                        },
                        onApplyQuickBoost = { enableDnd, reduceBrightness ->
                            quickBoostScope.launch {
                                QuickBoostEngine.applyQuickBoostAsync(
                                    context = context,
                                    enableDnd = enableDnd,
                                    reduceBrightness = reduceBrightness,
                                    batteryTempC = batteryTemp,
                                    batteryLevelPercent = batteryLevel,
                                    isCharging = isCharging,
                                    thermalStatus = thermalStatus,
                                    memoryUsagePercent = memoryUsage,
                                    availableMemoryGb = availMemory,
                                    displayRefreshRate = refreshRateHz,
                                    pingMs = pingMs,
                                    jitterMs = jitterMs,
                                    packetLossPercent = packetLossPercent,
                                    isNetworkConnected = isNetworkConnected,
                                    connectionType = connectionType,
                                    wifiBandLabel = wifiBandLabel
                                )
                            }
                        },
                        onApplyQuickBoostWithRotation = { enableDnd, reduceBrightness, lockAutoRotate ->
                            quickBoostScope.launch {
                                QuickBoostEngine.applyQuickBoostAsync(
                                    context = context,
                                    enableDnd = enableDnd,
                                    reduceBrightness = reduceBrightness,
                                    lockAutoRotate = lockAutoRotate,
                                    batteryTempC = batteryTemp,
                                    batteryLevelPercent = batteryLevel,
                                    isCharging = isCharging,
                                    thermalStatus = thermalStatus,
                                    memoryUsagePercent = memoryUsage,
                                    availableMemoryGb = availMemory,
                                    displayRefreshRate = refreshRateHz,
                                    pingMs = pingMs,
                                    jitterMs = jitterMs,
                                    packetLossPercent = packetLossPercent,
                                    isNetworkConnected = isNetworkConnected,
                                    connectionType = connectionType,
                                    wifiBandLabel = wifiBandLabel
                                )
                            }
                        },
                        onRestoreQuickBoost = {
                            quickBoostScope.launch {
                                QuickBoostEngine.restoreQuickBoostAsync(
                                    context = context,
                                    batteryTempC = batteryTemp,
                                    batteryLevelPercent = batteryLevel,
                                    isCharging = isCharging,
                                    thermalStatus = thermalStatus,
                                    memoryUsagePercent = memoryUsage,
                                    availableMemoryGb = availMemory,
                                    displayRefreshRate = refreshRateHz,
                                    pingMs = pingMs,
                                    jitterMs = jitterMs,
                                    packetLossPercent = packetLossPercent,
                                    isNetworkConnected = isNetworkConnected,
                                    connectionType = connectionType,
                                    wifiBandLabel = wifiBandLabel
                                )
                            }
                        },
                        overlayConfig = overlayConfig,
                        showCrosshairPanel = showCrosshairPanel,
                        isSystemOverlay = isSystemOverlay,
                        hasOverlayPermission = hasOverlayPermission,
                        onToggleCrosshairPanel = { showCrosshairPanel = !showCrosshairPanel },
                        onUpdateOverlayConfig = applyOverlayConfigUpdate,
                        canWriteBrightness = effectiveCanWriteBrightness,
                        brightnessLevel = effectiveBrightnessLevel,
                        onAdjustBrightness = handleBrightnessAdjust,
                        modifier = Modifier
                            .widthIn(min = 198.dp, max = 232.dp)
                            .fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .animateEnterExit(
                                enter = slideInHorizontally(animationSpec = tween(180), initialOffsetX = { it }),
                                exit = slideOutHorizontally(animationSpec = tween(150), targetOffsetX = { it })
                            )
                    )
                }
            }
        } else {
            // Portrait / Narrow viewport: Chamfered Single-Wing Tactical Panel
            AnimatedVisibility(
                visible = isOpen,
                enter = slideInHorizontally(animationSpec = tween(180), initialOffsetX = { it / 2 }) + fadeIn(tween(150)),
                exit = slideOutHorizontally(animationSpec = tween(150), targetOffsetX = { it / 2 }) + fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                val wingShape = rememberChamferedWingShape(WingSide.RIGHT)
                Box(
                    modifier = Modifier
                        .widthIn(min = 280.dp, max = 330.dp)
                        .fillMaxWidth()
                        .heightIn(max = 580.dp)
                        .padding(vertical = 8.dp)
                        .clip(wingShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    CanvasMidnightDeep.copy(alpha = (overlayAlpha - 0.03f).coerceAtLeast(0.85f)),
                                    GlassSteel.copy(alpha = overlayAlpha.coerceAtLeast(0.92f))
                                )
                            )
                        )
                        .tacticalWingFrame(WingSide.RIGHT, accentColor)
                        .testTag("overlay_sidebar_panel")
                ) {
                    val portraitListState = rememberLazyListState()
                    val quickBoostPanelIndex = if (!protectionAlertHeadline.isNullOrBlank()) 6 else 5
                    LaunchedEffect(showQuickBoostPanel, showCrosshairPanel) {
                        if (showCrosshairPanel) {
                            val crosshairIdx = quickBoostPanelIndex + (if (showQuickBoostPanel) 1 else 0)
                            portraitListState.animateScrollToItem(crosshairIdx)
                        } else if (showQuickBoostPanel) {
                            portraitListState.animateScrollToItem(quickBoostPanelIndex)
                        }
                    }
                    LazyColumn(
                        state = portraitListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 14.dp)
                            .testTag("overlay_sidebar_lazy_column"),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    ZeroXLogoMark(
                                        size = 28.dp,
                                        accentColor = accentColor,
                                        containerColor = GlassSteel,
                                        contentDescriptionText = "ZeroX BOOST"
                                    )
                                    Column {
                                        Text(
                                            text = "ZeroX BOOST",
                                            fontFamily = SpaceGroteskFontFamily,
                                            color = accentColor,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp,
                                            letterSpacing = 1.1.sp
                                        )
                                        Text(
                                            text = targetGameTitle.ifBlank { "Gaming Session" },
                                            color = TextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            isCompactMode = true
                                            onModeChange?.invoke(true)
                                        },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("overlay_compact_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PictureInPicture,
                                            contentDescription = "Compact HUD",
                                            tint = NeonGreen,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = onClose,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("overlay_close_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Minimize Sidebar",
                                            tint = TextPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Session Timer + Refresh Rate
                        item {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceTitanium.copy(alpha = 0.90f),
                                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(if (effectiveTimerRunning) NeonGreen else TextMuted)
                                        )
                                        Column {
                                            Text(text = "SESSION", color = TextMuted, fontSize = 9.sp, letterSpacing = 0.8.sp)
                                            Text(text = formatSessionTime(effectiveSeconds), style = TelemetryMonoStyle.copy(fontSize = 15.sp), color = TextPrimary)
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = NeonGreen.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = "${refreshRateHz.toInt()} Hz",
                                                style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                                                color = NeonGreen,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (onToggleTimer != null) onToggleTimer()
                                                else {
                                                    localTimerRunning = localTimer.toggle()
                                                    localSeconds = localTimer.elapsedSeconds()
                                                }
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (effectiveTimerRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = "Pause or Resume Timer",
                                                tint = accentColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (onResetTimer != null) onResetTimer()
                                                else {
                                                    localTimer.reset()
                                                    localSeconds = 0L
                                                }
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.RestartAlt,
                                                contentDescription = "Reset Timer",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (!protectionAlertHeadline.isNullOrBlank()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = NeonOrange.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(14.dp))
                                        Text(
                                            text = protectionAlertHeadline,
                                            color = NeonOrange,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Tactical Telemetry Gauges + Ping/Battery Strip
                        item {
                            val hasBatteryTemp = batteryTemp > 0f
                            val tempProgress = if (hasBatteryTemp) ((batteryTemp - 25f) / 22f).coerceIn(0.12f, 1f) else 0.05f
                            val tempTint = if (!hasBatteryTemp) TextSecondary else if (batteryTemp >= 39.5f || thermalStatus.contains("Severe") || thermalStatus.contains("Critical")) NeonRed else NeonGreen
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    TacticalArcGauge(
                                        label = "RAM",
                                        valueText = "$memoryUsage%",
                                        subText = "${availMemory} GB Free",
                                        progress = memoryUsage / 100f,
                                        accentColor = if (memoryUsage > 85) NeonOrange else accentColor,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TacticalArcGauge(
                                        label = "TEMP",
                                        valueText = if (hasBatteryTemp) "${batteryTemp}°C" else "N/A",
                                        subText = "OS: ${thermalStatus.substringBefore(" (")}",
                                        progress = tempProgress,
                                        accentColor = tempTint,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SidebarStatTile(
                                        modifier = Modifier.weight(1f),
                                        icon = Icons.Default.Wifi,
                                        label = "Gateway Ping",
                                        value = if (!isNetworkConnected) "Offline" else if (pingMs < 0) "N/A" else "${pingMs}ms",
                                        sub = if (!isNetworkConnected) "No network" else if (jitterMs > 0) "±${jitterMs}ms Jitter" else "Tap Net",
                                        tint = if (!isNetworkConnected) ZeroXAccentBright else if (jitterMs > 25) NeonOrange else MetallicSilver
                                    )
                                    SidebarStatTile(
                                        modifier = Modifier.weight(1f),
                                        icon = if (isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                        label = "Battery",
                                        value = "$batteryLevel%",
                                        sub = if (isCharging) "Charging" else "On Battery",
                                        tint = if (batteryLevel < 20) ZeroXAccentBright else MetallicSilver
                                    )
                                }
                                ConnectionAlertPill(
                                    status = connectionAlert,
                                    isAutoAlertEnabled = overlayConfig.livePingAlertsEnabled,
                                    accentColor = accentColor,
                                    onRefreshPing = onRefreshPing,
                                    onToggleAutoAlerts = { enabled ->
                                        applyOverlayConfigUpdate { it.copy(livePingAlertsEnabled = enabled) }
                                    }
                                )
                            }
                        }

                        // Profile Switcher
                        item {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceTitanium.copy(alpha = 0.90f),
                                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "PROFILE • $autopilotStatusLabel",
                                        color = TextSecondary,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("Stability", "Balanced", "Battery").forEach { mode ->
                                            val selected = selectedProfileMode.equals(mode, ignoreCase = true)
                                            Surface(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(34.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        selectedProfileMode = mode
                                                        onSelectProfile?.invoke(mode)
                                                    },
                                                color = if (selected) accentColor.copy(alpha = 0.22f) else SurfaceTitaniumVariant,
                                                border = BorderStroke(1.dp, if (selected) accentColor else SurfaceTitaniumBorder),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = mode,
                                                        color = if (selected) accentColor else TextSecondary,
                                                        fontSize = 10.sp,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Gaming Tools + Quick Utilities (including Brightness / Display shortcut)
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    QuickToolButton(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("overlay_network_button"),
                                        icon = Icons.Default.NetworkCheck,
                                        label = "Ping / Net",
                                        accentColor = accentColor,
                                        onClick = {
                                            onRefreshPing?.invoke()
                                            onOpenNetworkTools?.invoke()
                                        }
                                    )
                                    QuickToolButton(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("overlay_sensitivity_button"),
                                        icon = Icons.Default.Calculate,
                                        label = "Sensitivity",
                                        accentColor = MetallicSilver,
                                        onClick = { onOpenSensitivityCalc?.invoke() }
                                    )
                                    QuickToolButton(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("overlay_aim_trainer_button"),
                                        icon = Icons.Default.GpsFixed,
                                        label = if (isAimTrainerQueued) "Queued" else "Aim Trainer",
                                        accentColor = if (isAimTrainerQueued) NeonOrange else ZeroXAccentBright,
                                        onClick = { onRequestAimTrainer?.invoke() }
                                    )
                                }

                                if (isAimTrainerQueued || !aimTrainerStatusHint.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = NeonOrange.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = aimTrainerStatusHint ?: "Aim Trainer opens when you leave the game.",
                                                color = NeonOrange,
                                                fontSize = 9.5.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (isAimTrainerQueued && onCancelAimTrainerQueue != null) {
                                                Text(
                                                    text = "Cancel",
                                                    color = accentColor,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clickable { onCancelAimTrainerQueue() }
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Permission-gated inline brightness control (shown ONLY when WRITE_SETTINGS is granted)
                                if (effectiveCanWriteBrightness) {
                                    HudBrightnessControlCard(
                                        brightnessLevel = effectiveBrightnessLevel,
                                        accentColor = accentColor,
                                        onBrightnessChange = handleBrightnessAdjust
                                    )
                                }

                                QuickBoostTriggerButton(
                                    isExpanded = showQuickBoostPanel,
                                    hasActiveChanges = quickBoostState.hasActiveReversibleChanges,
                                    accentColor = accentColor,
                                    onClick = { showQuickBoostPanel = !showQuickBoostPanel }
                                )

                                CrosshairAndEdgeTriggerButton(
                                    isExpanded = showCrosshairPanel,
                                    isCrosshairActive = overlayConfig.crosshairEnabled,
                                    isEdgeGuardActive = overlayConfig.edgeTouchGuardEnabled,
                                    accentColor = accentColor,
                                    onClick = { showCrosshairPanel = !showCrosshairPanel }
                                )

                                if (overlayConfig.edgeTouchGuardEnabled || overlayConfig.crosshairEnabled) {
                                    OutlinedButton(
                                        onClick = {
                                            applyOverlayConfigUpdate {
                                                it.copy(edgeTouchGuardEnabled = false, crosshairEnabled = false)
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("overlay_quick_disable_edge_guard_button"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.7f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ZeroXAccentBright)
                                    ) {
                                        Text(
                                            text = "Turn Off Edge & Aim",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    QuickToolButton(
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                                        label = "Vol +",
                                        accentColor = accentColor,
                                        onClick = { adjustMusicVolume(context, AudioManager.ADJUST_RAISE) }
                                    )
                                    QuickToolButton(
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        icon = Icons.AutoMirrored.Filled.VolumeDown,
                                        label = "Vol -",
                                        accentColor = accentColor,
                                        onClick = { adjustMusicVolume(context, AudioManager.ADJUST_LOWER) }
                                    )
                                    QuickToolButton(
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        icon = Icons.Default.Brightness6,
                                        label = "Bright",
                                        accentColor = accentColor,
                                        onClick = { openDisplayBrightnessSettings(context) }
                                    )
                                    QuickToolButton(
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        icon = Icons.Default.DoNotDisturb,
                                        label = "DND",
                                        accentColor = accentColor,
                                        onClick = { openDndSettings(context) }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    QuickToolButton(
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        icon = Icons.Default.Palette,
                                        label = "Style",
                                        accentColor = MetallicSilver,
                                        onClick = { showAppearanceMenu = !showAppearanceMenu }
                                    )
                                    if (onStopService != null) {
                                        QuickToolButton(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("overlay_stop_service_button"),
                                            icon = Icons.Default.VisibilityOff,
                                            label = "Hide HUD",
                                            accentColor = MetallicSilver,
                                            onClick = onStopService
                                        )
                                    }
                                    if (onEndSession != null) {
                                        QuickToolButton(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("overlay_end_session_button"),
                                            icon = Icons.Default.PowerSettingsNew,
                                            label = "End",
                                            accentColor = ZeroXAccentBright,
                                            onClick = onEndSession
                                        )
                                    }
                                }
                            }
                        }

                        if (showQuickBoostPanel) {
                            item {
                                QuickBoostPanel(
                                    state = quickBoostState,
                                    accentColor = accentColor,
                                    onApply = { enableDnd, reduceBrightness ->
                                        quickBoostScope.launch {
                                            QuickBoostEngine.applyQuickBoostAsync(
                                                context = context,
                                                enableDnd = enableDnd,
                                                reduceBrightness = reduceBrightness,
                                                batteryTempC = batteryTemp,
                                                batteryLevelPercent = batteryLevel,
                                                isCharging = isCharging,
                                                thermalStatus = thermalStatus,
                                                memoryUsagePercent = memoryUsage,
                                                availableMemoryGb = availMemory,
                                                displayRefreshRate = refreshRateHz,
                                                pingMs = pingMs,
                                                jitterMs = jitterMs,
                                                packetLossPercent = packetLossPercent,
                                                isNetworkConnected = isNetworkConnected,
                                                connectionType = connectionType,
                                                wifiBandLabel = wifiBandLabel
                                            )
                                        }
                                    },
                                    onApplyWithRotation = { enableDnd, reduceBrightness, lockAutoRotate ->
                                        quickBoostScope.launch {
                                            QuickBoostEngine.applyQuickBoostAsync(
                                                context = context,
                                                enableDnd = enableDnd,
                                                reduceBrightness = reduceBrightness,
                                                lockAutoRotate = lockAutoRotate,
                                                batteryTempC = batteryTemp,
                                                batteryLevelPercent = batteryLevel,
                                                isCharging = isCharging,
                                                thermalStatus = thermalStatus,
                                                memoryUsagePercent = memoryUsage,
                                                availableMemoryGb = availMemory,
                                                displayRefreshRate = refreshRateHz,
                                                pingMs = pingMs,
                                                jitterMs = jitterMs,
                                                packetLossPercent = packetLossPercent,
                                                isNetworkConnected = isNetworkConnected,
                                                connectionType = connectionType,
                                                wifiBandLabel = wifiBandLabel
                                            )
                                        }
                                    },
                                    onRestore = {
                                        quickBoostScope.launch {
                                            QuickBoostEngine.restoreQuickBoostAsync(
                                                context = context,
                                                batteryTempC = batteryTemp,
                                                batteryLevelPercent = batteryLevel,
                                                isCharging = isCharging,
                                                thermalStatus = thermalStatus,
                                                memoryUsagePercent = memoryUsage,
                                                availableMemoryGb = availMemory,
                                                displayRefreshRate = refreshRateHz,
                                                pingMs = pingMs,
                                                jitterMs = jitterMs,
                                                packetLossPercent = packetLossPercent,
                                                isNetworkConnected = isNetworkConnected,
                                                connectionType = connectionType,
                                                wifiBandLabel = wifiBandLabel
                                            )
                                        }
                                    },
                                    onDismiss = { showQuickBoostPanel = false }
                                )
                            }
                        }

                        if (showCrosshairPanel) {
                            item {
                                CrosshairAndEdgePanel(
                                    config = overlayConfig,
                                    isSystemOverlay = isSystemOverlay,
                                    hasOverlayPermission = hasOverlayPermission,
                                    accentColor = accentColor,
                                    onUpdateConfig = applyOverlayConfigUpdate,
                                    onDismiss = { showCrosshairPanel = false }
                                )
                            }
                        }

                        if (showAppearanceMenu) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SurfaceTitanium,
                                    border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf("Cyan", "Purple", "Green", "OLED").forEach { accent ->
                                                val isProTheme = accent != "Cyan"
                                                val isUnlocked = !isProTheme || entitlement.allowOverlayTheming
                                                FilterChip(
                                                    selected = effectiveAccent == accent,
                                                    onClick = {
                                                        if (isUnlocked) {
                                                            proThemeHint = null
                                                            selectedAccent = accent
                                                            onPersistAppearance?.invoke(accent, overlayAlpha, isCompactMode)
                                                        } else {
                                                            proThemeHint = "$accent theme requires Pro."
                                                        }
                                                    },
                                                    label = {
                                                        Text(
                                                            text = if (isProTheme && !entitlement.allowOverlayTheming) "$accent★" else accent,
                                                            fontSize = 9.sp
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        if (!proThemeHint.isNullOrBlank()) {
                                            Text(text = proThemeHint.orEmpty(), color = NeonPurpleBright, fontSize = 9.sp)
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Opacity ${(overlayAlpha * 100).toInt()}%", color = TextSecondary, fontSize = 10.sp)
                                            Slider(
                                                value = overlayAlpha,
                                                onValueChange = {
                                                    overlayAlpha = it
                                                    onPersistAppearance?.invoke(selectedAccent, it, isCompactMode)
                                                },
                                                valueRange = 0.55f..1.0f,
                                                modifier = Modifier.width(150.dp),
                                                colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSessionTime(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60
    val secs = safe % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@Composable
fun CompactHudPill(
    formattedTime: String,
    batteryTemp: Float,
    thermalStatus: String,
    pingMs: Int,
    connectionAlert: ConnectionAlertStatus = ConnectionAlertStatus(),
    accentColor: Color,
    batteryLevel: Int = -1,
    onExpand: () -> Unit,
    onClose: () -> Unit
) {
    val alertTint = when (connectionAlert.level) {
        ConnectionStabilityLevel.SPIKE, ConnectionStabilityLevel.OFFLINE -> ZeroXAccentBright
        ConnectionStabilityLevel.ELEVATED -> NeonOrange
        ConnectionStabilityLevel.OPTIMAL -> NeonGreen
        ConnectionStabilityLevel.UNKNOWN -> MetallicSilverMuted
    }
    Surface(
        modifier = Modifier
            .width(176.dp)
            .padding(top = 12.dp, end = 4.dp)
            .clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 6.dp, bottomEnd = 6.dp))
            .clickable(onClick = onExpand)
            .testTag("overlay_compact_pill"),
        color = CanvasMidnightDeep.copy(alpha = 0.92f),
        shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 6.dp, bottomEnd = 6.dp),
        shadowElevation = 10.dp,
        border = BorderStroke(1.2.dp, if (connectionAlert.isAlertActive) alertTint.copy(alpha = 0.88f) else accentColor.copy(alpha = 0.78f))
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(accentColor))
                    Text(text = formattedTime, style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = MetallicSilver)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onExpand, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.OpenInFull, contentDescription = "Expand", tint = accentColor, modifier = Modifier.size(13.dp))
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = MetallicSilverMuted, modifier = Modifier.size(13.dp))
                    }
                }
            }

            HorizontalDivider(color = MetallicSilverBorder.copy(alpha = 0.35f))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = if (batteryLevel >= 0) "Battery" else "Batt Temp", color = MetallicSilverMuted, fontSize = 9.5.sp)
                val hasTemp = batteryTemp > 0f
                val tempLabel = if (hasTemp) "${batteryTemp}°C" else "N/A"
                val combined = if (batteryLevel >= 0) "$batteryLevel% • $tempLabel" else tempLabel
                Text(
                    text = combined,
                    style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                    color = if (hasTemp && batteryTemp >= 39.5f) ZeroXAccentBright else MetallicSilver
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = "OS Thermal", color = MetallicSilverMuted, fontSize = 9.5.sp)
                Text(
                    text = thermalStatus.substringBefore(" ("),
                    style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (thermalStatus.contains("Severe") || thermalStatus.contains("Critical")) ZeroXAccentBright else NeonGreen
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = connectionAlert.transportLabel.take(12),
                    color = TextSecondary,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (pingMs < 0) connectionAlert.latencyLabel else "${pingMs}ms",
                    style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                    color = alertTint
                )
            }

            if (connectionAlert.isAlertActive) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = alertTint.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, alertTint.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("compact_pill_connection_alert")
                ) {
                    Text(
                        text = connectionAlert.alertHeadline,
                        color = alertTint,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SidebarStatTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    sub: String,
    tint: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceTitanium.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
                Text(text = label, color = TextSecondary, fontSize = 9.5.sp, maxLines = 1)
            }
            Text(text = value, style = TelemetryMonoStyle.copy(fontSize = 13.5.sp), color = TextPrimary, maxLines = 1)
            Text(text = sub, color = TextMuted, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun QuickToolButton(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    accentColor: Color = NeonCyan,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = SurfaceTitanium.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = accentColor, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                color = TextPrimary,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
