package com.example.ui.screens

import android.app.NotificationManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.*
import com.example.ui.components.ZeroXArtworkRegistry
import com.example.ui.components.ZeroXButtonTone
import com.example.ui.components.ZeroXLayeredMascotPanel
import com.example.ui.components.ZeroXMascotPlacement
import com.example.ui.components.ZeroXShadedButton
import com.example.ui.theme.*
import java.util.Locale

/**
 * First-time onboarding introduction shown once after ZeroX Game Preparation is installed.
 * Never repeatedly interrupts the user once any action is selected.
 */
@Composable
fun GamePreparationIntroDialog(
    onPrepareMyPhone: () -> Unit,
    onCustomizeSettings: () -> Unit,
    onSkipForNow: () -> Unit
) {
    Dialog(
        onDismissRequest = onSkipForNow,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 28.dp)
                    .zIndex(1f)
                    .testTag("game_prep_intro_dialog"),
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF101521),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 94.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Game prep",
                            color = ZeroXEmeraldBright,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Before you jump in",
                            fontFamily = SpaceGroteskFontFamily,
                            color = TextPrimary,
                            fontSize = 20.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp
                        )
                    }

                Text(
                    text = "Quiet notifications, keep your screen awake, and tone down background noise while you play. Everything goes back to normal when you finish.",
                    color = TextSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceTitaniumElevated,
                    border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IntroBullet("Reversible DND, screen timeout & optional brightness")
                        IntroBullet("Reduces ZeroX's own polling while you play")
                        IntroBullet("All changes restore safely when your session ends")
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    ZeroXShadedButton(
                        text = "Prepare My Phone",
                        icon = Icons.Default.FlashOn,
                        tone = ZeroXButtonTone.EMERALD_READY,
                        minHeight = 50.dp,
                        bevelDepth = 3.5.dp,
                        cornerRadius = 13.dp,
                        fontSize = 14.5.sp,
                        onClick = onPrepareMyPhone,
                        modifier = Modifier.testTag("game_prep_intro_prepare_button")
                    )

                    ZeroXShadedButton(
                        text = "Customize Settings",
                        tone = ZeroXButtonTone.STEEL_DARK,
                        minHeight = 48.dp,
                        bevelDepth = 2.5.dp,
                        cornerRadius = 13.dp,
                        fontSize = 13.5.sp,
                        onClick = onCustomizeSettings,
                        modifier = Modifier.testTag("game_prep_intro_customize_button")
                    )

                    TextButton(
                        onClick = onSkipForNow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("game_prep_intro_skip_button")
                    ) {
                        Text("Skip for Now", color = MetallicSilverMuted, fontSize = 13.sp)
                    }
                }
            }
            }

            // Layered transparent ZeroX mascot emerging over the top-right edge of the intro dialog
            Image(
                painter = painterResource(id = ZeroXArtworkRegistry.MASCOT_BUST_CUTOUT),
                contentDescription = "Official ZeroX Mascot",
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-2).dp, y = 0.dp)
                    .size(width = 112.dp, height = 136.dp)
                    .zIndex(2f)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ZeroXEmeraldBright.copy(alpha = 0.24f),
                                    ZeroXAccent.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.55f, size.height * 0.45f),
                                radius = size.width * 0.54f
                            ),
                            radius = size.width * 0.54f,
                            center = Offset(size.width * 0.55f, size.height * 0.45f)
                        )
                    }
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Black,
                                0.78f to Color.Black,
                                1.0f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            )
        }
    }
}

@Composable
private fun IntroBullet(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(ZeroXAccentBright)
        )
        Text(
            text = text,
            color = MetallicSilverMuted,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
    }
}

/**
 * ZeroX Game Preparation — One-Tap Gaming Setup (Native Android, No AI).
 * Lightweight, zero continuous polling: refreshes device state only on open, ON_RESUME, or manual tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GamePreparationScreen(
    uiState: GamePreparationUiState,
    availableGames: List<GameProfile>,
    noHudModeEnabled: Boolean,
    openConfirmationInitially: Boolean = false,
    onRefreshSnapshot: () -> Unit,
    onUpdateConfig: ((GamePreparationConfig) -> GamePreparationConfig) -> Unit,
    onConfirmApply: () -> Unit,
    onRestoreSettings: () -> Unit,
    onLaunchGame: (GameProfile) -> Unit,
    onOpenDndSettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onOpenDeveloperOptions: () -> Boolean,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showConfirmDialog by remember { mutableStateOf(openConfirmationInitially) }
    var devOptionsNotice by remember { mutableStateOf<String?>(null) }
    var selectedGameId by remember(availableGames) {
        mutableStateOf(
            availableGames.firstOrNull { it.isInLibrary && it.isInstalled }?.id
                ?: availableGames.firstOrNull { it.isInLibrary }?.id
        )
    }
    val selectedGame = remember(availableGames, selectedGameId) {
        availableGames.firstOrNull { it.id == selectedGameId }
    }

    // One-shot refresh on screen entry and when returning from Android Settings screens
    LaunchedEffect(Unit) {
        onRefreshSnapshot()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshSnapshot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val config = uiState.config
    val snapshot = uiState.snapshot
    val plannedChanges = remember(config, snapshot) {
        GamePreparationManager.buildPlannedChanges(config, snapshot)
    }
    val needsRetryRestore = uiState.lastRestoreResult?.let {
        it.failedRetryable.isNotEmpty() || it.permissionUnavailable.isNotEmpty()
    } == true

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("game_preparation_screen"),
        containerColor = CanvasMidnight,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Game Preparation",
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "One-Tap Gaming Setup",
                            fontSize = 11.sp,
                            color = MetallicSilverMuted,
                            maxLines = 1
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("game_prep_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MetallicSilver
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefreshSnapshot,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("game_prep_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh device status",
                            tint = MetallicSilver
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CanvasMidnight)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .testTag("game_prep_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Layered Mascot Hero Introduction (RIGHT_CORNER_HERO)
                item {
                    ZeroXLayeredMascotPanel(
                        eyebrow = "Before you play",
                        title = "Play uninterrupted",
                        message = "Mute alerts, dial in brightness, and keep your phone focused on the game. Your original settings come right back afterward.",
                        placement = ZeroXMascotPlacement.RIGHT_CORNER_HERO,
                        accentColor = ZeroXEmeraldBright,
                        secondaryAccent = ZeroXCyan,
                        foregroundChipText = "Auto-restores after play",
                        testTagName = "game_prep_layered_hero"
                    )
                }

                // Device Info Card (Memory & Battery Saver via official Android APIs)
                item {
                    DeviceInfoSummaryCard(snapshot = snapshot, noHudModeEnabled = noHudModeEnabled)
                }

                // Active Status / Feedback Banner
                if (!uiState.statusMessage.isNullOrBlank()) {
                    item {
                        StatusBannerCard(
                            message = uiState.statusMessage,
                            isWarning = needsRetryRestore
                        )
                    }
                }

                // Supported Settings Section Header
                item {
                    SectionLabel("SUPPORTED PHONE SETTINGS")
                }

                // A. Do Not Disturb
                item {
                    PreparationToggleCard(
                        icon = Icons.Default.DoNotDisturbOn,
                        title = "Do Not Disturb",
                        subtitle = if (snapshot.isDndSupported) {
                            "Mute non-priority alerts during gameplay. Restores previous DND state when session ends."
                        } else {
                            "Not supported on this Android version."
                        },
                        checked = config.enableDnd,
                        enabled = snapshot.isDndSupported,
                        permissionGranted = snapshot.canAccessDnd,
                        permissionExplanation = "Android requires Do Not Disturb access to change notification filter modes.",
                        permissionButtonLabel = "Grant DND Access",
                        onToggle = { enabled -> onUpdateConfig { it.copy(enableDnd = enabled) } },
                        onRequestPermission = onOpenDndSettings,
                        switchTestTag = "game_prep_dnd_switch",
                        permButtonTestTag = "game_prep_dnd_perm_button"
                    ) {
                        if (config.enableDnd && snapshot.isDndSupported) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ModeChip(
                                    label = "Priority Only",
                                    selected = config.dndFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                                    onClick = {
                                        onUpdateConfig {
                                            it.copy(dndFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    tag = "game_prep_dnd_priority_chip"
                                )
                                ModeChip(
                                    label = "Alarms Only",
                                    selected = config.dndFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS,
                                    onClick = {
                                        onUpdateConfig {
                                            it.copy(dndFilter = NotificationManager.INTERRUPTION_FILTER_ALARMS)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    tag = "game_prep_dnd_alarms_chip"
                                )
                            }
                        }
                    }
                }

                // B. Screen Brightness (Optional)
                item {
                    val pct = GamePreparationManager.brightnessToPercent(config.targetBrightnessLevel)
                    PreparationToggleCard(
                        icon = Icons.Default.BrightnessMedium,
                        title = "Screen Brightness (Optional)",
                        subtitle = if (config.adjustBrightness) {
                            "Set manual brightness to $pct%. Original brightness is recorded and restored."
                        } else {
                            "Off — keeps your current display brightness unchanged."
                        },
                        checked = config.adjustBrightness,
                        enabled = snapshot.isWriteSettingsSupported,
                        permissionGranted = snapshot.canWriteSettings,
                        permissionExplanation = "Modify System Settings (WRITE_SETTINGS) lets ZeroX adjust brightness and restore your original level later.",
                        permissionButtonLabel = "Allow System Settings",
                        onToggle = { enabled -> onUpdateConfig { it.copy(adjustBrightness = enabled) } },
                        onRequestPermission = onOpenWriteSettings,
                        switchTestTag = "game_prep_brightness_switch",
                        permButtonTestTag = "game_prep_brightness_perm_button"
                    ) {
                        if (config.adjustBrightness) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Target Brightness", color = MetallicSilverMuted, fontSize = 11.5.sp)
                                    Text(
                                        "$pct%",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = config.targetBrightnessLevel.toFloat(),
                                    onValueChange = { raw ->
                                        onUpdateConfig { it.copy(targetBrightnessLevel = raw.toInt().coerceIn(1, 255)) }
                                    },
                                    valueRange = 25f..255f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = ZeroXAccentBright,
                                        activeTrackColor = ZeroXAccent,
                                        inactiveTrackColor = SurfaceTitaniumBorder
                                    ),
                                    modifier = Modifier.testTag("game_prep_brightness_slider")
                                )
                            }
                        }
                    }
                }

                // C. Screen Timeout
                item {
                    PreparationToggleCard(
                        icon = Icons.Default.Timer,
                        title = "Screen Timeout",
                        subtitle = "Choose how long the screen stays awake during gaming. Previous timeout is restored afterward.",
                        checked = config.adjustScreenTimeout,
                        enabled = snapshot.isWriteSettingsSupported,
                        permissionGranted = snapshot.canWriteSettings,
                        permissionExplanation = "Modify System Settings (WRITE_SETTINGS) is required to update and restore Android screen timeout.",
                        permissionButtonLabel = "Allow System Settings",
                        onToggle = { enabled -> onUpdateConfig { it.copy(adjustScreenTimeout = enabled) } },
                        onRequestPermission = onOpenWriteSettings,
                        switchTestTag = "game_prep_timeout_switch",
                        permButtonTestTag = "game_prep_timeout_perm_button"
                    ) {
                        if (config.adjustScreenTimeout) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(GamePreparationConfig.ALLOWED_TIMEOUTS_MS) { ms ->
                                    val label = GamePreparationManager.formatTimeoutLabel(ms)
                                    ModeChip(
                                        label = label,
                                        selected = config.targetTimeoutMs == ms,
                                        onClick = { onUpdateConfig { it.copy(targetTimeoutMs = ms) } },
                                        tag = "game_prep_timeout_${ms / 60_000}m"
                                    )
                                }
                            }
                        }
                    }
                }

                // D. ZeroX Background Workload
                item {
                    PreparationToggleCard(
                        icon = Icons.Default.Speed,
                        title = "ZeroX Background Workload",
                        subtitle = "Pauses nonessential ZeroX polling and clears transient in-app UI caches. Does not stop other apps or interrupt restoration.",
                        checked = config.reduceZeroXBackgroundWorkload,
                        enabled = true,
                        permissionGranted = true,
                        permissionExplanation = "",
                        permissionButtonLabel = "",
                        onToggle = { enabled -> onUpdateConfig { it.copy(reduceZeroXBackgroundWorkload = enabled) } },
                        onRequestPermission = {},
                        switchTestTag = "game_prep_workload_switch",
                        permButtonTestTag = "game_prep_workload_perm_button"
                    )
                }

                // Primary Actions: Prepare My Phone & Restore Settings
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ZeroXShadedButton(
                            text = if (uiState.isApplying) "Applying..." else "Prepare My Phone",
                            icon = Icons.Default.FlashOn,
                            enabled = !uiState.isApplying && !uiState.isRestoring && plannedChanges.isNotEmpty(),
                            tone = ZeroXButtonTone.EMERALD_READY,
                            minHeight = 52.dp,
                            bevelDepth = 3.5.dp,
                            cornerRadius = 14.dp,
                            fontSize = 15.sp,
                            onClick = { showConfirmDialog = true },
                            modifier = Modifier.testTag("game_prep_apply_button")
                        )

                        if (uiState.isActive || uiState.hasPendingBaseline || needsRetryRestore) {
                            ZeroXShadedButton(
                                text = when {
                                    uiState.isRestoring -> "Restoring..."
                                    needsRetryRestore -> "Retry Restoration"
                                    else -> "Restore Original Settings"
                                },
                                icon = Icons.Default.Restore,
                                enabled = !uiState.isRestoring && !uiState.isApplying,
                                tone = ZeroXButtonTone.STEEL_DARK,
                                contentColor = if (needsRetryRestore) NeonOrange else TextPrimary,
                                minHeight = 48.dp,
                                bevelDepth = 3.dp,
                                cornerRadius = 14.dp,
                                fontSize = 14.sp,
                                onClick = onRestoreSettings,
                                modifier = Modifier.testTag("game_prep_restore_button")
                            )
                        }
                    }
                }

                // Per-Setting Apply Results Card
                val applyResult = uiState.lastApplyResult
                if (applyResult != null) {
                    item {
                        SectionLabel("PREPARATION RESULTS")
                    }
                    item {
                        PreparationResultsCard(results = applyResult.results)
                    }
                }

                // Launch Selected Game Card
                if (availableGames.any { it.isInLibrary }) {
                    item {
                        LaunchGameAfterPrepCard(
                            games = availableGames.filter { it.isInLibrary },
                            selectedGame = selectedGame,
                            noHudModeEnabled = noHudModeEnabled,
                            onSelectGame = { selectedGameId = it.id },
                            onLaunch = { game -> onLaunchGame(game) }
                        )
                    }
                }

                // Optional Developer Options Guidance Card
                item {
                    SectionLabel("OPTIONAL MANUAL REVIEW")
                }
                item {
                    DeveloperOptionsGuidanceCard(
                        isSupported = snapshot.isDeveloperOptionsSupported,
                        notice = devOptionsNotice,
                        onOpenDeveloperOptions = {
                            val opened = onOpenDeveloperOptions()
                            devOptionsNotice = if (opened) {
                                null
                            } else {
                                "Developer Options screen is not enabled or unavailable on this device. Enable it in Android About Phone settings if you want to inspect options manually."
                            }
                        }
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }

    // Pre-apply confirmation dialog
    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            containerColor = SurfaceTitaniumElevated,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.testTag("game_prep_confirm_dialog"),
            title = {
                Text(
                    text = "Confirm Game Preparation",
                    color = TextPrimary,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "ZeroX Boost will apply only the authorized settings listed below and record your original values for safe restoration:",
                        color = MetallicSilverMuted,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                    plannedChanges.forEach { change ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            val dotColor = when {
                                !change.isSupported -> MetallicSilverMuted
                                change.permissionReady -> NeonGreen
                                else -> NeonOrange
                            }
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = change.title,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (!change.isSupported) {
                                        "Unsupported on this device"
                                    } else if (!change.permissionReady) {
                                        "Permission required — will be skipped until granted"
                                    } else {
                                        change.targetDescription
                                    },
                                    color = MetallicSilverMuted,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                    Text(
                        text = "ZeroX never force-stops other apps or modifies Developer Options automatically.",
                        color = MetallicSilverMuted,
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        onConfirmApply()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("game_prep_confirm_apply_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZeroXAccent,
                        contentColor = Color.White
                    )
                ) {
                    Text("Confirm & Apply", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("game_prep_confirm_cancel_button")
                ) {
                    Text("Cancel", color = MetallicSilver)
                }
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = MetallicSilverMuted,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 4.dp, start = 2.dp)
    )
}

@Composable
private fun DeviceInfoSummaryCard(
    snapshot: GamePreparationDeviceSnapshot,
    noHudModeEnabled: Boolean
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("game_prep_device_info_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DEVICE SNAPSHOT (ESTIMATED BY OS)",
                    color = MetallicSilverMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = SurfaceTitaniumElevated,
                    border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                ) {
                    Text(
                        text = if (noHudModeEnabled) "No-HUD Mode" else "HUD Enabled",
                        color = MetallicSilver,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val ramValue = if (snapshot.isMemoryAvailable) {
                    String.format(Locale.US, "%.1f / %.1f GB", snapshot.availableRamGb, snapshot.totalRamGb)
                } else {
                    "Unavailable"
                }
                val ramHint = when {
                    !snapshot.isMemoryAvailable -> "Android memory API unavailable"
                    snapshot.isLowMemory -> "Low memory state reported"
                    else -> "Available RAM (ActivityManager)"
                }
                InfoTile(
                    label = "Available Memory",
                    value = ramValue,
                    hint = ramHint,
                    valueColor = if (snapshot.isLowMemory) NeonOrange else TextPrimary,
                    modifier = Modifier.weight(1f)
                )

                val saverValue = when {
                    !snapshot.isPowerSaveAvailable -> "Unavailable"
                    snapshot.isPowerSaveMode -> "ON"
                    else -> "OFF"
                }
                val battHint = if (snapshot.batteryLevelPercent >= 0) {
                    "${snapshot.batteryLevelPercent}%${if (snapshot.isCharging) " · Charging" else " · Battery"}"
                } else {
                    "Battery level unavailable"
                }
                InfoTile(
                    label = "Battery Saver",
                    value = saverValue,
                    hint = battHint,
                    valueColor = if (snapshot.isPowerSaveMode) NeonOrange else NeonGreen,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun InfoTile(
    label: String,
    value: String,
    hint: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceTitaniumElevated)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = MetallicSilverMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = valueColor, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(hint, color = MetallicSilverMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusBannerCard(message: String, isWarning: Boolean) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("game_prep_status_banner"),
        shape = RoundedCornerShape(12.dp),
        color = if (isWarning) NeonOrange.copy(alpha = 0.12f) else ZeroXAccent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, if (isWarning) NeonOrange.copy(alpha = 0.55f) else ZeroXAccent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isWarning) Icons.Default.Warning else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (isWarning) NeonOrange else NeonGreen,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                color = TextPrimary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun PreparationToggleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    permissionGranted: Boolean,
    permissionExplanation: String,
    permissionButtonLabel: String,
    onToggle: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
    switchTestTag: String,
    permButtonTestTag: String,
    extraContent: @Composable ColumnScope.() -> Unit = {}
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(
            1.dp,
            if (checked && enabled) ZeroXAccent.copy(alpha = 0.35f) else SurfaceTitaniumBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceTitaniumElevated),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (checked && enabled) ZeroXAccentBright else MetallicSilver,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = subtitle,
                        color = MetallicSilverMuted,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Switch(
                    checked = checked && enabled,
                    onCheckedChange = onToggle,
                    enabled = enabled,
                    modifier = Modifier.testTag(switchTestTag),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ZeroXAccent,
                        uncheckedThumbColor = MetallicSilver,
                        uncheckedTrackColor = SurfaceTitaniumElevated
                    )
                )
            }

            if (checked && enabled && !permissionGranted && permissionButtonLabel.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceTitaniumElevated,
                    border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = permissionExplanation,
                            color = MetallicSilver,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                        OutlinedButton(
                            onClick = onRequestPermission,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(permButtonTestTag),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.65f))
                        ) {
                            Text(
                                text = permissionButtonLabel,
                                color = NeonOrange,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            extraContent()
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) ZeroXAccent.copy(alpha = 0.18f) else SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, if (selected) ZeroXAccentBright else SurfaceTitaniumBorder)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                color = if (selected) TextPrimary else MetallicSilverMuted,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PreparationResultsCard(results: List<GamePreparationSettingResult>) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("game_prep_results_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            results.forEach { item ->
                val badgeColor = when (item.status) {
                    PreparationSettingStatus.APPLIED -> NeonGreen
                    PreparationSettingStatus.PERMISSION_REQUIRED -> NeonOrange
                    PreparationSettingStatus.FAILED -> NeonRed
                    PreparationSettingStatus.UNSUPPORTED -> MetallicSilverMuted
                    PreparationSettingStatus.SKIPPED -> MetallicSilverMuted
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceTitaniumElevated)
                        .padding(10.dp)
                        .testTag("game_prep_result_${item.key.name.lowercase(Locale.ROOT)}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(item.summary, color = MetallicSilver, fontSize = 11.5.sp)
                        Text(item.detail, color = MetallicSilverMuted, fontSize = 10.5.sp, lineHeight = 14.sp)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                        border = BorderStroke(0.8.dp, badgeColor.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = item.status.label,
                            color = badgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchGameAfterPrepCard(
    games: List<GameProfile>,
    selectedGame: GameProfile?,
    noHudModeEnabled: Boolean,
    onSelectGame: (GameProfile) -> Unit,
    onLaunch: (GameProfile) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("game_prep_launch_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "LAUNCH SELECTED GAME",
                color = MetallicSilverMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(games, key = { it.id }) { game ->
                    ModeChip(
                        label = game.name,
                        selected = selectedGame?.id == game.id,
                        onClick = { onSelectGame(game) },
                        tag = "game_prep_game_chip_${game.id}"
                    )
                }
            }
            if (selectedGame != null) {
                Button(
                    onClick = { onLaunch(selectedGame) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("game_prep_launch_game_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceTitaniumElevated,
                        contentColor = TextPrimary
                    ),
                    border = BorderStroke(1.dp, ZeroXAccent.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = ZeroXAccentBright)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Launch ${selectedGame.name}${if (noHudModeEnabled) " (No-HUD)" else ""}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DeveloperOptionsGuidanceCard(
    isSupported: Boolean,
    notice: String?,
    onOpenDeveloperOptions: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("game_prep_dev_options_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DeveloperMode,
                    contentDescription = null,
                    tint = MetallicSilver,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Developer Options Guidance",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "ZeroX never modifies protected Developer Options automatically. Review and change any option below manually only if you understand its trade-offs:",
                color = MetallicSilverMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )

            GamePreparationManager.developerOptionsGuidance.forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceTitaniumElevated)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(item.title, color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(item.whatItDoes, color = MetallicSilver, fontSize = 11.sp, lineHeight = 15.sp)
                    Text(
                        text = "Possible drawback: ${item.possibleDrawback}",
                        color = NeonOrange.copy(alpha = 0.9f),
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }

            if (!notice.isNullOrBlank()) {
                Text(
                    text = notice,
                    color = NeonOrange,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.testTag("game_prep_dev_options_notice")
                )
            }

            OutlinedButton(
                onClick = onOpenDeveloperOptions,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("game_prep_open_dev_options_button"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SurfaceTitaniumBorderBright)
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = MetallicSilver, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isSupported) "Open Developer Options" else "Open Developer Options (Check Support)",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
