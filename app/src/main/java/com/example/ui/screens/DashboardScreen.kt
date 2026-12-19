package com.example.ui.screens

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ads.AdManager
import com.example.ads.AdScreenLocation
import com.example.ads.AdVisibilityContext
import com.example.ads.GoogleAdMobManager
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.smartgaming.AutopilotState
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.PendingRecoveryState
import com.example.viewmodel.SessionLaunchPrompt
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DashboardScreen(
    stats: DeviceStats,
    networkStats: NetworkStats,
    bottleneckAnalysis: BottleneckAnalysis?,
    activeRecommendations: List<AdvisorRecommendation> = emptyList(),
    installedGames: List<GameProfile> = emptyList(),
    benchmarkSessions: List<BenchmarkSessionReport> = emptyList(),
    isBenchmarking: Boolean = false,
    isScanning: Boolean = false,
    benchmarkSeconds: Int = 0,
    autopilotState: AutopilotState = AutopilotState(),
    smartAimControlState: SmartAimControlState = SmartAimControlState(),
    protectionStatus: GamingProtectionStatus = GamingProtectionStatus(),
    cpuTelemetry: CpuTelemetrySnapshot = CpuTelemetryEngine.initialSnapshot(stats),
    deviceHealthReport: DeviceHealthReport? = null,
    sessionLaunchPrompt: SessionLaunchPrompt? = null,
    pendingRecoveryState: PendingRecoveryState = PendingRecoveryState(),
    noHudModeEnabled: Boolean = false,
    isNoHudSessionActive: Boolean = false,
    isPremium: Boolean = false,
    adManager: AdManager = GoogleAdMobManager,
    onToggleAutopilot: (Boolean) -> Unit = {},
    onSelectAutopilotProfile: (ProfileType) -> Unit = {},
    onSetSmartAimMode: (AimOptimizationMode) -> Unit = {},
    onLaunchGame: (GameProfile) -> Unit = {},
    onOpenGameDetails: (GameProfile) -> Unit = {},
    onToggleGameFavorite: (GameProfile) -> Unit = {},
    onStartGamingSession: ((GameProfile?, String, ProfileType, Boolean, Boolean) -> Unit)? = null,
    onToggleNoHudMode: (Boolean) -> Unit = {},
    onEndActiveSession: () -> Unit = {},
    onRestorePendingRecovery: () -> Unit = {},
    onDismissSessionPrompt: () -> Unit = {},
    onOpenPermissionCenter: () -> Unit = {},
    onStartBenchmark: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onStopBenchmark: (Float?, Float?) -> Unit = { _, _ -> },
    onDismissRecommendation: (String) -> Unit = {},
    onResetDismissedRules: () -> Unit = {},
    onRunScanClick: () -> Unit,
    onOpenChecklistClick: () -> Unit,
    onNavigateToGamingSpace: () -> Unit = {},
    onNavigateToOverlay: () -> Unit = {},
    onNavigateToOverlaySettings: () -> Unit = {},
    onNavigateToNetwork: () -> Unit = {},
    onNavigateToBenchmark: () -> Unit = {},
    onNavigateToAim: () -> Unit = {},
    onNavigateToReports: () -> Unit = {},
    onNavigateToPremium: () -> Unit = {},
    onNavigateToSmartGaming: () -> Unit = {},
    onNavigateToSessionHud: () -> Unit = {},
    onNavigateToProfile: () -> Unit = {},
    onNavigateToDeviceIq: () -> Unit = {},
    onNavigateToCommandCenter: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val adState by adManager.adState.collectAsState()
    val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
    val lastOverlayError by GamingOverlayService.lastOverlayError.collectAsState()
    val quickBoostState by QuickBoostEngine.state.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    var hasOverlayPerm by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true
        )
    }
    var isMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (quickBoostState.actionResults.isEmpty()) {
            QuickBoostEngine.refreshStateAsync(
                context = context,
                statsOverride = stats,
                netStatsOverride = networkStats
            )
        }
    }

    DisposableEffect(lifecycleOwner, sessionLaunchPrompt) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Settings.canDrawOverlays(context)
                } else true
                if (hasOverlayPerm && sessionLaunchPrompt is SessionLaunchPrompt.MissingOverlayPermission) {
                    onDismissSessionPrompt()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val defaultGame = remember(installedGames, autopilotState.targetGameTitle) {
        val installedMatch = installedGames.firstOrNull {
            it.name == autopilotState.targetGameTitle && it.isInstalled
        }?.name
        installedMatch
            ?: installedGames.firstOrNull { it.isInLibrary && it.isInstalled }?.name
            ?: autopilotState.targetGameTitle.takeIf { it.isNotBlank() && installedGames.isEmpty() }
            ?: "Global Gaming Mode"
    }
    var selectedGameName by remember(defaultGame) { mutableStateOf(defaultGame) }
    var isGameSelectorExpanded by remember { mutableStateOf(false) }
    val selectedProfile = remember(selectedGameName, installedGames) {
        if (selectedGameName == "Global Gaming Mode") null
        else installedGames.firstOrNull { it.name == selectedGameName }
    }

    val installedCount = remember(installedGames) {
        installedGames.count { it.isInLibrary && it.isInstalled }
    }
    val savedCount = remember(installedGames) {
        installedGames.count { it.isInLibrary }
    }

    val formattedSessionTime = remember(benchmarkSeconds) {
        val mins = benchmarkSeconds / 60
        val secs = benchmarkSeconds % 60
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    val homeBannerVisibility = AdVisibilityContext(
        location = AdScreenLocation.HOME_DASHBOARD,
        isGamingSessionActive = isBenchmarking || autopilotState.isSessionActive,
        isAutopilotSessionActive = autopilotState.isSessionActive,
        isBenchmarking = isBenchmarking,
        isScanning = isScanning,
        thermalSeverity = protectionStatus.overallSeverity
    )
    val shouldShowBannerAd = remember(adState, homeBannerVisibility) {
        adManager.canDisplayAds(homeBannerVisibility)
    }

    val dashboardListState = rememberLazyListState()

    GameBoostAppBackground(showCharacterBackdrop = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = dashboardListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("dashboard_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 0. COLD-START RECOVERY BANNER (explicit user-initiated restoration only)
                if (pendingRecoveryState.hasUnfinishedBaseline) {
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cold_start_recovery_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.7f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = "Pending settings recovery",
                                        tint = NeonOrange,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Previous gaming settings may still be active — Restore now.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ZeroXShadedButton(
                                        text = if (pendingRecoveryState.isRestoring) "Restoring…" else "Restore",
                                        onClick = onRestorePendingRecovery,
                                        enabled = !pendingRecoveryState.isRestoring,
                                        tone = ZeroXButtonTone.STEEL_DARK,
                                        minHeight = 48.dp,
                                        cornerRadius = 11.dp,
                                        bevelDepth = 2.5.dp,
                                        horizontalPadding = 14.dp,
                                        fontSize = 12.sp,
                                        fullWidth = false,
                                        modifier = Modifier.testTag("cold_start_recovery_restore_button")
                                    )
                                }
                                if (!pendingRecoveryState.retryHint.isNullOrBlank()) {
                                    Text(
                                        text = pendingRecoveryState.retryHint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonOrange,
                                        modifier = Modifier.testTag("cold_start_recovery_retry_hint")
                                    )
                                }
                            }
                        }
                    }
                }

                // 1. TOP BRAND HEADER (ZeroX BOOST + Unleash the Power + Settings & Menu)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            ZeroXLogoMark(
                                size = 38.dp,
                                accentColor = ZeroXAccentBright,
                                modifier = Modifier.testTag("dashboard_brand_logo")
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(
                                            SpanStyle(
                                                color = TextPrimary,
                                                fontStyle = FontStyle.Italic
                                            )
                                        ) { append("ZeroX ") }
                                        withStyle(
                                            SpanStyle(
                                                color = ZeroXAccentBright,
                                                fontStyle = FontStyle.Italic
                                            )
                                        ) { append("BOOST") }
                                    },
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.2.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        isBenchmarking -> "Session live · $formattedSessionTime"
                                        isNoHudSessionActive -> "Quiet session running"
                                        else -> "Ready when you are"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.5.sp
                                    ),
                                    color = if (isBenchmarking || isNoHudSessionActive) ZeroXEmeraldBright else TextSecondary,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onNavigateToOverlaySettings,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("dashboard_header_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Settings",
                                    tint = MetallicSilver,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Box {
                                IconButton(
                                    onClick = { isMenuExpanded = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("dashboard_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Menu",
                                        tint = MetallicSilver,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = isMenuExpanded,
                                    onDismissRequest = { isMenuExpanded = false },
                                    containerColor = SurfaceTitaniumElevated
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Profile", color = TextPrimary) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Person, contentDescription = null, tint = MetallicSilver)
                                        },
                                        onClick = {
                                            isMenuExpanded = false
                                            onNavigateToProfile()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("HUD Preview", color = TextPrimary) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Layers, contentDescription = null, tint = ZeroXAccentBright)
                                        },
                                        onClick = {
                                            isMenuExpanded = false
                                            onNavigateToOverlay()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Command Center", color = TextPrimary) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Terminal, contentDescription = null, tint = ZeroXAccentBright)
                                        },
                                        modifier = Modifier.testTag("dashboard_menu_item_command_center"),
                                        onClick = {
                                            isMenuExpanded = false
                                            onNavigateToCommandCenter()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Device IQ", color = TextPrimary) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Memory, contentDescription = null, tint = ZeroXAccentBright)
                                        },
                                        modifier = Modifier.testTag("dashboard_menu_item_device_iq"),
                                        onClick = {
                                            isMenuExpanded = false
                                            onNavigateToDeviceIq()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Diagnostics", color = TextPrimary) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Security, contentDescription = null, tint = MetallicSilver)
                                        },
                                        onClick = {
                                            isMenuExpanded = false
                                            onRunScanClick()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Settings", color = TextPrimary) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Settings, contentDescription = null, tint = MetallicSilverMuted)
                                        },
                                        onClick = {
                                            isMenuExpanded = false
                                            onNavigateToOverlaySettings()
                                        }
                                    )
                                    HorizontalDivider(color = SurfaceTitaniumBorder)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isPremium) "Pro Active" else "ZeroX Pro",
                                                color = AmberWarning,
                                                fontWeight = FontWeight.Medium
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Default.Stars, contentDescription = null, tint = AmberWarning)
                                        },
                                        onClick = {
                                            isMenuExpanded = false
                                            onNavigateToPremium()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. FEATURED GAME LAUNCHER HERO (Game-Library-First above the fold)
                item {
                    val featuredGame = remember(installedGames) { selectFeaturedGame(installedGames) }
                    val quickBoostScrollIndex = if (pendingRecoveryState.hasUnfinishedBaseline) 9 else 8
                    TacticalCardEntrance(delayMillis = 0) {
                        ZeroXFeaturedGameHero(
                            featuredGame = featuredGame,
                            context = context,
                            isSessionActive = isBenchmarking || isNoHudSessionActive || autopilotState.isSessionActive,
                            formattedSessionTime = formattedSessionTime,
                            noHudModeEnabled = noHudModeEnabled,
                            onLaunchFeatured = onLaunchGame,
                            onToggleFavorite = onToggleGameFavorite,
                            onOpenDetails = onOpenGameDetails,
                            onAddGamesClick = onNavigateToGamingSpace,
                            onQuickBoostClick = {
                                coroutineScope.launch {
                                    dashboardListState.animateScrollToItem(quickBoostScrollIndex)
                                }
                            }
                        )
                    }
                }

                // 3. COMPACT GAMING TOOLS SHORTCUTS (Game Space, Boost Center, Insights, HUD)
                item {
                    ZeroXShortcutDockCard(
                        isHudRunning = isOverlayRunning,
                        onGameSpaceClick = onNavigateToGamingSpace,
                        onBoostCenterClick = onRunScanClick,
                        onInsightsClick = onNavigateToReports,
                        onHudClick = onNavigateToOverlaySettings
                    )
                }

                // 4. MINIMAL TELEMETRY (Battery / Temp / Ping) + GAMING MODE ROW
                item {
                    ZeroXTelemetryAndModeRow(
                        stats = stats,
                        networkStats = networkStats,
                        activeProfile = autopilotState.activeProfile,
                        onNetworkClick = onNavigateToNetwork,
                        onGamingModeClick = onNavigateToSmartGaming
                    )
                }

                // 4b. Lightweight contextual Device IQ nudge (no duplicate mascot sticker right below hero)
                item {
                    var tipDismissed by remember {
                        mutableStateOf(ZeroXGuidanceStore.isDismissed(context, ZeroXGuidanceTips.KEY_DASHBOARD))
                    }
                    AnimatedVisibility(visible = !tipDismissed) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(onClick = onNavigateToDeviceIq)
                                .testTag("mascot_guidance_${ZeroXGuidanceTips.KEY_DASHBOARD}"),
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF101521),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ZeroXCyan.copy(alpha = 0.12f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Memory,
                                            contentDescription = null,
                                            tint = ZeroXCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Text(
                                        text = "Check what your phone can handle",
                                        color = TextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Device IQ shows your real RAM, display & cooling",
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        ZeroXGuidanceStore.dismiss(context, ZeroXGuidanceTips.KEY_DASHBOARD)
                                        tipDismissed = true
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mascot_guidance_dismiss_${ZeroXGuidanceTips.KEY_DASHBOARD}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss tip",
                                        tint = TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. MY GAMES LIBRARY (Fixed 2-column vertical artwork grid)
                item {
                    ZeroXLauncherLibrarySection(
                        installedGames = installedGames,
                        context = context,
                        onLaunchGame = onLaunchGame,
                        onOpenGameDetails = onOpenGameDetails,
                        onToggleFavorite = onToggleGameFavorite,
                        onNavigateToGamingSpace = onNavigateToGamingSpace
                    )
                }

                // 6. SESSION COMMAND DECK (Game selector, Auto switch, Profiles, Start/End Session)
                item {
                    val selectedGameIcon: ImageBitmap? = remember(selectedProfile?.packageName) {
                        selectedProfile?.packageName?.let { GameSpaceManager.getAppIcon(context, it) }
                    }
                    TacticalCardEntrance(delayMillis = 30) {
                        GameBoostSurfaceCard(
                            borderColor = SurfaceTitaniumBorder,
                            hudCornerAccent = ZeroXAccentBright,
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = ZeroXAccentBright,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Quick session",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = 13.5.sp
                                        ),
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                StatusPillBadge(
                                    text = when {
                                        isBenchmarking -> "Live"
                                        autopilotState.isAutopilotEnabled -> "Auto"
                                        else -> "Ready"
                                    },
                                    color = if (isBenchmarking) NeonGreen else ZeroXAccentSoft,
                                    showDot = true
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = GlassSteel.copy(alpha = 0.90f),
                                border = BorderStroke(1.dp, MetallicSilverBorder.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { isGameSelectorExpanded = !isGameSelectorExpanded }
                                            .padding(horizontal = 4.dp)
                                            .testTag("dashboard_game_selector"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = SurfaceTitaniumElevated,
                                                border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.45f)),
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (selectedGameIcon != null) {
                                                        Image(
                                                            bitmap = selectedGameIcon,
                                                            contentDescription = selectedGameName,
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .clip(RoundedCornerShape(8.dp))
                                                        )
                                                    } else {
                                                        Icon(
                                                            Icons.Default.SportsEsports,
                                                            contentDescription = null,
                                                            tint = ZeroXAccentBright,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Text(
                                                    text = "GAME",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.6.sp),
                                                    color = MetallicSilverMuted
                                                )
                                                Text(
                                                    text = selectedGameName,
                                                    color = TextPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = if (isGameSelectorExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = "Select Game",
                                            tint = MetallicSilver,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp)
                                            .width(1.dp)
                                            .height(26.dp)
                                            .background(SurfaceTitaniumBorder)
                                    )

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Auto",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (autopilotState.isAutopilotEnabled) ZeroXAccentSoft else TextSecondary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Switch(
                                            checked = autopilotState.isAutopilotEnabled,
                                            onCheckedChange = onToggleAutopilot,
                                            modifier = Modifier.testTag("dashboard_autopilot_switch"),
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = Color.White,
                                                checkedTrackColor = ZeroXAccent,
                                                uncheckedThumbColor = MetallicSilverMuted,
                                                uncheckedTrackColor = SurfaceTitaniumVariant
                                            )
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = isGameSelectorExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GlassSteel.copy(alpha = 0.96f))
                                        .border(1.dp, SurfaceTitaniumBorderBright, RoundedCornerShape(10.dp))
                                        .padding(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    val gameOptions = (listOf("Global Gaming Mode") + installedGames.map { it.name }).distinct().take(6)
                                    gameOptions.forEach { game ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    selectedGameName = game
                                                    isGameSelectorExpanded = false
                                                }
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = game,
                                                color = if (selectedGameName == game) ZeroXAccentBright else TextPrimary,
                                                fontSize = 12.5.sp,
                                                fontWeight = if (selectedGameName == game) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                            if (selectedGameName == game) {
                                                Icon(Icons.Default.Check, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            PerformanceProfileSelectorCards(
                                selectedProfile = autopilotState.activeProfile,
                                onSelectProfile = onSelectAutopilotProfile
                            )

                            val isNonHudSessionActive = !isBenchmarking && (isNoHudSessionActive || autopilotState.isSessionActive)
                            if (!isBenchmarking && !isNonHudSessionActive) {
                                PrimaryGradientButton(
                                    text = if (noHudModeEnabled) "Launch (No HUD)" else "Start Session",
                                    icon = Icons.Default.FlashOn,
                                    onClick = {
                                        if (onStartGamingSession != null) {
                                            onStartGamingSession(
                                                selectedProfile,
                                                selectedGameName,
                                                autopilotState.activeProfile,
                                                false,
                                                false
                                            )
                                        } else {
                                            onStartBenchmark(
                                                "Session",
                                                selectedGameName,
                                                autopilotState.activeProfile.displayName,
                                                "None (FPS Unavailable)",
                                                "Session started from ZeroX Boost"
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("dashboard_start_gaming_button")
                                )
                            } else if (isNonHudSessionActive) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dashboard_active_non_hud_session_card"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = GlassSteel.copy(alpha = 0.94f),
                                    border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(NeonGreen))
                                                Text(
                                                    text = if (isNoHudSessionActive) "No-HUD Session Active" else "Autopilot Session Active",
                                                    color = NeonGreen,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            Text(
                                                text = if (isNoHudSessionActive) {
                                                    "${autopilotState.activeProfile.displayName} · Overlay & polling off"
                                                } else {
                                                    "${autopilotState.activeProfile.displayName} active"
                                                },
                                                color = MetallicSilverMuted,
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        ZeroXShadedButton(
                                            text = "End Session",
                                            onClick = onEndActiveSession,
                                            icon = Icons.Default.Stop,
                                            tone = ZeroXButtonTone.CRIMSON_EMBER,
                                            minHeight = 48.dp,
                                            cornerRadius = 11.dp,
                                            bevelDepth = 2.5.dp,
                                            horizontalPadding = 12.dp,
                                            fontSize = 11.5.sp,
                                            fullWidth = false,
                                            modifier = Modifier.testTag("dashboard_end_active_session_button")
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = GlassSteel.copy(alpha = 0.94f),
                                    border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.55f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(11.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(NeonGreen))
                                                Text("Session Active", color = NeonGreen, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                            }
                                            Text(formattedSessionTime, style = TelemetryMonoStyle.copy(fontSize = 16.sp), color = TextPrimary)
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            ZeroXShadedButton(
                                                text = "Session HUD",
                                                onClick = onNavigateToSessionHud,
                                                tone = ZeroXButtonTone.STEEL_DARK,
                                                minHeight = 48.dp,
                                                cornerRadius = 11.dp,
                                                bevelDepth = 2.5.dp,
                                                horizontalPadding = 10.dp,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            ZeroXShadedButton(
                                                text = "End Session",
                                                onClick = { onStopBenchmark(null, null) },
                                                icon = Icons.Default.Stop,
                                                tone = ZeroXButtonTone.CRIMSON_EMBER,
                                                minHeight = 48.dp,
                                                cornerRadius = 11.dp,
                                                bevelDepth = 2.5.dp,
                                                horizontalPadding = 12.dp,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier
                                                    .weight(1.3f)
                                                    .testTag("dashboard_stop_gaming_button")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isBenchmarking && !isNoHudSessionActive && !autopilotState.isSessionActive) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = GlassSteel.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Quiet launch",
                                        color = TextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Play cleanly with the overlay and live tracking off.",
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = noHudModeEnabled,
                                    onCheckedChange = onToggleNoHudMode,
                                    modifier = Modifier.testTag("no_hud_mode_switch")
                                )
                            }
                        }
                    }
                }

                // 7. QUICK BOOST REVERSIBLE CONTROLS
                item {
                    TacticalCardEntrance(delayMillis = 50) {
                        DashboardQuickBoostCard(
                            quickBoostState = quickBoostState,
                            onApplyQuickBoost = { dnd, brightness, rotation ->
                                coroutineScope.launch {
                                    QuickBoostEngine.applyQuickBoostAsync(
                                        context = context,
                                        enableDnd = dnd,
                                        reduceBrightness = brightness,
                                        lockAutoRotate = rotation,
                                        statsOverride = stats,
                                        netStatsOverride = networkStats
                                    )
                                }
                            },
                            onRestoreQuickBoost = {
                                coroutineScope.launch {
                                    QuickBoostEngine.restoreQuickBoostAsync(
                                        context = context,
                                        statsOverride = stats,
                                        netStatsOverride = networkStats
                                    )
                                }
                            },
                            onOpenPermissions = onOpenPermissionCenter
                        )
                    }
                }

                // 8. DEVICE HEALTH SCORE CARD
                item {
                    TacticalCardEntrance(delayMillis = 70) {
                        DashboardDeviceHealthCard(
                            report = deviceHealthReport,
                            stats = stats,
                            networkStats = networkStats
                        )
                    }
                }

                // 8b. MASTER COMMAND CENTER PROMO CARD (Royal Violet + Artwork B)
                item {
                    val suppressHeavyGraphics = rememberSuppressHeavyGraphics()
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onNavigateToCommandCenter)
                            .testTag("dashboard_command_center_card"),
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFF101521),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f))
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (!suppressHeavyGraphics) {
                                Image(
                                    painter = painterResource(id = ZeroXArtworkRegistry.HUNTER_PROMO),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    alignment = Alignment.TopCenter,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .alpha(0.22f)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            0.0f to Color(0xFF101521).copy(alpha = 0.96f),
                                            0.62f to Color(0xFF151428).copy(alpha = 0.82f),
                                            1.0f to ZeroXVioletDeep.copy(alpha = 0.28f)
                                        )
                                    )
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(13.dp),
                                    color = ZeroXViolet.copy(alpha = 0.16f),
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Terminal,
                                            contentDescription = "Command Center",
                                            tint = ZeroXVioletBright,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = "Command Center",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Ask in plain English, Python, or Java. Review every tweak before it runs.",
                                        color = TextSecondary.copy(alpha = 0.90f),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = "Open Command Center",
                                    tint = MetallicSilverMuted
                                )
                            }
                        }
                    }
                }

                // 8b-2. COLOR-CODED GAMING TOOLS GRID
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_gaming_tools_grid"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionLabel(
                            text = "Gaming Tools",
                            accentColor = ZeroXCyan
                        )
                        val toolPairs = listOf(
                            listOf(
                                Triple("Device IQ", "Health & specs", Triple(Icons.Default.Memory, ZeroXCyan, onNavigateToDeviceIq)),
                                Triple("Network Lab", "Live ping & jitter", Triple(Icons.Default.Wifi, ZeroXSkyBlue, onNavigateToNetwork))
                            ),
                            listOf(
                                Triple("Aim Lab", "Sensitivity & drills", Triple(Icons.Default.GpsFixed, ZeroXAccentBright, onNavigateToAim)),
                                Triple("Benchmark Lab", "Thermal stress test", Triple(Icons.Default.Speed, ZeroXAmberBright, onNavigateToBenchmark))
                            ),
                            listOf(
                                Triple("Smart Modes", "Autopilot profiles", Triple(Icons.Default.AutoMode, ZeroXVioletBright, onNavigateToSmartGaming)),
                                Triple("Reports", "Session insights", Triple(Icons.Default.BarChart, ZeroXEmeraldBright, onNavigateToReports))
                            )
                        )
                        toolPairs.forEach { rowTools ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowTools.forEach { (title, subtitle, payload) ->
                                    val (iconVec, accent, action) = payload
                                    DashboardToolTile(
                                        title = title,
                                        subtitle = subtitle,
                                        icon = iconVec,
                                        accentColor = accent,
                                        onClick = action,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // 8c. FEATURED GAMING ARTWORK SHOWCASE (static 2x2 gallery — does not modify supported registry)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_artwork_showcase"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionLabel(
                            text = "Featured Artwork Showcase",
                            accentColor = ZeroXCyan
                        )
                        val showcaseRows = ZeroXArtworkRegistry.featuredArtworkGallery.chunked(2)
                        showcaseRows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { item ->
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(106.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = SurfaceTitaniumElevated,
                                        border = BorderStroke(1.dp, item.accentColor.copy(alpha = 0.55f))
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            Image(
                                                painter = androidx.compose.ui.res.painterResource(id = item.bannerResId),
                                                contentDescription = item.title,
                                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .matchParentSize()
                                                    .background(
                                                        androidx.compose.ui.graphics.Brush.verticalGradient(
                                                            0.0f to Color.Transparent,
                                                            0.55f to CanvasMidnight.copy(alpha = 0.48f),
                                                            1.0f to CanvasMidnight.copy(alpha = 0.94f)
                                                        )
                                                    )
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                                verticalArrangement = Arrangement.spacedBy(1.dp)
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    color = TextPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = item.tag,
                                                    color = item.accentColor,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 9. TACTICAL SIDEBAR HUD BAR
                item {
                    GameBoostSurfaceCard(
                        modifier = Modifier.testTag("dashboard_sidebar_quick_card"),
                        borderColor = if (isOverlayRunning) ZeroXAccentBright.copy(alpha = 0.65f) else SurfaceTitaniumBorder,
                        hudCornerAccent = if (isOverlayRunning) ZeroXAccentBright else MetallicSilverBorder.copy(alpha = 0.70f),
                        cornerRadius = 15.dp,
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 11.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isOverlayRunning) ZeroXAccent.copy(alpha = 0.22f) else SurfaceTitaniumElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isOverlayRunning) ZeroXAccentBright.copy(alpha = 0.65f) else MetallicSilverBorder.copy(alpha = 0.6f)
                                    ),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Layers,
                                            contentDescription = "Sidebar",
                                            tint = if (isOverlayRunning) ZeroXAccentBright else MetallicSilver,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Floating Sidebar",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when {
                                            isOverlayRunning -> "Active"
                                            hasOverlayPerm -> "Ready"
                                            else -> "Permission Needed"
                                        },
                                        color = when {
                                            isOverlayRunning -> NeonGreen
                                            hasOverlayPerm -> MetallicSilverMuted
                                            else -> NeonOrange
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ZeroXShadedButton(
                                    text = when {
                                        isOverlayRunning -> "Stop"
                                        hasOverlayPerm -> "Enable"
                                        else -> "Grant"
                                    },
                                    onClick = {
                                        if (!hasOverlayPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            if (!PermissionManager.openPermissionSettings(context, AppPermissionType.OVERLAY)) {
                                                onNavigateToOverlaySettings()
                                            }
                                        } else if (isOverlayRunning) {
                                            GamingOverlayService.stopOverlay(context)
                                            GamingOverlayService.clearLastOverlayError()
                                        } else {
                                            GamingOverlayService.startOverlay(context)
                                        }
                                    },
                                    tone = when {
                                        isOverlayRunning -> ZeroXButtonTone.STEEL_DARK
                                        hasOverlayPerm -> ZeroXButtonTone.CRIMSON_EMBER
                                        else -> ZeroXButtonTone.CYAN_PULSE
                                    },
                                    minHeight = 48.dp,
                                    cornerRadius = 11.dp,
                                    bevelDepth = 2.5.dp,
                                    horizontalPadding = 12.dp,
                                    fontSize = 11.5.sp,
                                    fullWidth = false,
                                    modifier = Modifier.testTag("dashboard_sidebar_toggle_button")
                                )

                                ZeroXShadedButton(
                                    text = "Preview",
                                    onClick = onNavigateToOverlay,
                                    tone = ZeroXButtonTone.STEEL_DARK,
                                    minHeight = 48.dp,
                                    cornerRadius = 11.dp,
                                    bevelDepth = 2.5.dp,
                                    horizontalPadding = 10.dp,
                                    fontSize = 11.5.sp,
                                    fullWidth = false,
                                    modifier = Modifier.testTag("dashboard_hud_button")
                                )

                                IconButton(
                                    onClick = onNavigateToOverlaySettings,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("dashboard_sidebar_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = "Sidebar Settings",
                                        tint = MetallicSilverMuted,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }

                        if (!lastOverlayError.isNullOrBlank()) {
                            GameBoostErrorBanner(
                                title = "Sidebar Unavailable",
                                message = lastOverlayError.orEmpty(),
                                isWarning = true,
                                actionLabel = "Permissions",
                                onActionClick = onOpenPermissionCenter,
                                secondaryActionLabel = "Dismiss",
                                onSecondaryActionClick = { GamingOverlayService.clearLastOverlayError() },
                                modifier = Modifier.testTag("dashboard_overlay_error_text")
                            )
                        }
                    }
                }

                // 10. CPU & THERMAL HARDWARE TELEMETRY CARD
                item {
                    DashboardCpuHardwareTelemetryCard(
                        stats = stats,
                        cpuTelemetry = cpuTelemetry,
                        onOpenDeviceIq = onNavigateToDeviceIq
                    )
                }

                // 11. EXPANDABLE DEVICE TELEMETRY & ADVISOR CARD
                item {
                    DashboardDeviceTelemetryCard(
                        stats = stats,
                        bottleneckAnalysis = bottleneckAnalysis,
                        activeRecommendations = activeRecommendations,
                        onInspectClick = onOpenChecklistClick,
                        onDismissRecommendation = onDismissRecommendation
                    )
                }

                item { Spacer(modifier = Modifier.height(6.dp)) }
            }

            if (shouldShowBannerAd) {
                ZeroXAdBannerDock(
                    visibilityContext = homeBannerVisibility,
                    adManager = adManager,
                    testTagName = "dashboard_ad_banner_slot"
                )
            }
        }
    }

    // Session Validation / Permission Guidance Dialogs
    when (sessionLaunchPrompt) {
        is SessionLaunchPrompt.MissingOverlayPermission -> {
            AlertDialog(
                onDismissRequest = onDismissSessionPrompt,
                containerColor = SurfaceTitaniumElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("session_missing_overlay_dialog"),
                title = {
                    Text(
                        text = "Overlay Permission",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Allow 'Display over other apps' for the floating sidebar over ${sessionLaunchPrompt.gameTitle}.",
                            color = TextSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                        TextButton(
                            onClick = {
                                onDismissSessionPrompt()
                                onOpenPermissionCenter()
                            },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Permission Center", color = ZeroXAccentSoft, fontWeight = FontWeight.Medium)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            PermissionManager.openPermissionSettings(context, AppPermissionType.OVERLAY)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("session_prompt_grant_overlay")
                    ) {
                        Text("Open Settings", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            onStartGamingSession?.invoke(
                                sessionLaunchPrompt.gameProfile,
                                sessionLaunchPrompt.gameTitle,
                                sessionLaunchPrompt.profileType,
                                true,
                                false
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("session_prompt_continue_no_overlay")
                    ) {
                        Text("Start Without Overlay", color = TextSecondary)
                    }
                }
            )
        }
        is SessionLaunchPrompt.GameNotInstalled -> {
            AlertDialog(
                onDismissRequest = onDismissSessionPrompt,
                containerColor = SurfaceTitaniumElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("session_game_not_installed_dialog"),
                title = {
                    Text(
                        text = "Game Not Installed",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                },
                text = {
                    Text(
                        text = "${sessionLaunchPrompt.gameTitle} is not installed on this device. Start Global Gaming Mode instead?",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            selectedGameName = "Global Gaming Mode"
                            onStartGamingSession?.invoke(
                                null,
                                "Global Gaming Mode",
                                sessionLaunchPrompt.profileType,
                                false,
                                true
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("session_prompt_start_global")
                    ) {
                        Text("Start Global", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissSessionPrompt,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            )
        }
        is SessionLaunchPrompt.OverlayStartFailed -> {
            AlertDialog(
                onDismissRequest = onDismissSessionPrompt,
                containerColor = SurfaceTitaniumElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("session_overlay_failed_dialog"),
                title = {
                    Text(
                        text = "Overlay Unavailable",
                        color = NeonOrange,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                },
                text = {
                    Text(
                        text = "${sessionLaunchPrompt.message} Session telemetry remains active.",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = onDismissSessionPrompt,
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("OK", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        }
        null -> Unit
    }
}

@Composable
private fun DashboardToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("dashboard_tool_tile_${title.lowercase(Locale.ROOT).replace(" ", "_")}"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0C1426),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.14f), Color.Transparent)
                    )
                )
                .padding(horizontal = 11.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = accentColor.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
