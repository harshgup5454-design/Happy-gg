package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.BenchmarkLabRunResult
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceIqReport
import com.example.data.DeviceStats
import com.example.data.GameProfile
import com.example.data.GameSpaceManager
import com.example.data.ManualFpsValidator
import com.example.data.PerformanceMode
import com.example.data.ZeroXFpsIntelligenceEngine
import com.example.data.ZeroXWorkloadCounters
import com.example.ui.components.GameBoostAppBackground
import com.example.ui.components.ZeroXArtworkRegistry
import com.example.ui.components.formatLastPlayedLabel
import com.example.ui.components.rememberSuppressHeavyGraphics
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated premium Game Detail screen for the ZeroX Boost Gaming Launcher.
 *
 * Strictly displays only real persisted [GameProfile] data and recorded [BenchmarkSessionReport]
 * entries from Room. Never invents FPS, playtimes, win rates, or unmeasured telemetry.
 * Adapts to a 2-pane console layout on wide/landscape screens (>= 600dp).
 */
@Composable
fun GameDetailScreen(
    game: GameProfile?,
    recordedSessions: List<BenchmarkSessionReport>,
    noHudModeEnabled: Boolean,
    isHudRunning: Boolean,
    deviceStats: DeviceStats = DeviceStats(),
    deviceIqReport: DeviceIqReport? = null,
    benchmarkLabResults: List<BenchmarkLabRunResult> = emptyList(),
    onUpdateUserReportedFps: ((String, Float?) -> Unit)? = null,
    onNavigateToDeviceIq: (() -> Unit)? = null,
    onEnsureDeviceIq: () -> Unit = {},
    onLaunchGame: (GameProfile) -> Unit,
    onToggleFavorite: (GameProfile) -> Unit,
    onSelectPerformanceMode: (GameProfile, PerformanceMode) -> Unit,
    onOpenHudSettings: () -> Unit,
    onRemoveFromLibrary: (GameProfile) -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    var showRemoveDialog by remember { mutableStateOf(false) }
    var isNotesExpanded by remember { mutableStateOf(false) }
    var editingFpsSessionId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(deviceIqReport == null) {
        if (deviceIqReport == null) {
            onEnsureDeviceIq()
        }
    }

    GameBoostAppBackground {
        if (game == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(24.dp)
                    .testTag("game_detail_not_found"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.SportsEsports,
                    contentDescription = null,
                    tint = MetallicSilverMuted,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Game not found",
                    fontFamily = SpaceGroteskFontFamily,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "This title may have been removed from your library.",
                    color = MetallicSilverMuted,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onBackClick,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent)
                ) {
                    Text("Back to Library", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
            return@GameBoostAppBackground
        }

        val matchingSessions = remember(recordedSessions, game.packageName, game.name) {
            recordedSessions
                .filter { session ->
                    (game.packageName.isNotBlank() && session.packageName == game.packageName) ||
                        session.gameTitle.equals(game.name, ignoreCase = true)
                }
                .sortedByDescending { it.startTimeMs }
        }
        val iconBitmap: ImageBitmap? = remember(game.packageName) {
            GameSpaceManager.getAppIcon(context, game.packageName)
        }
        val lastPlayedLabel = remember(game.lastPlayedTimestamp, matchingSessions) {
            val newest = maxOf(
                game.lastPlayedTimestamp,
                matchingSessions.firstOrNull()?.startTimeMs ?: 0L
            )
            formatLastPlayedLabel(newest)
        }
        val fpsIntelligenceReport = remember(
            game,
            deviceIqReport,
            deviceStats,
            matchingSessions,
            benchmarkLabResults
        ) {
            ZeroXFpsIntelligenceEngine.evaluate(
                selectedGameProfile = game,
                deviceIqReport = deviceIqReport,
                deviceStats = deviceStats,
                sessions = matchingSessions,
                benchmarkLabResults = benchmarkLabResults
            )
        }
        val latestSessionForFps = matchingSessions.firstOrNull()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("game_detail_screen")
        ) {
            // Compact minimal top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("game_detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "Game Details",
                    color = MetallicSilver,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = { onToggleFavorite(game) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("game_detail_favorite_button")
                ) {
                    Icon(
                        imageVector = if (game.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (game.isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (game.isFavorite) ZeroXAccentBright else MetallicSilver
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 600.dp

                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(0.95f),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GameDetailHeroCard(
                                game = game,
                                iconBitmap = iconBitmap,
                                lastPlayedLabel = lastPlayedLabel,
                                noHudModeEnabled = noHudModeEnabled
                            )
                            GameDetailActionRow(
                                game = game,
                                isHudRunning = isHudRunning,
                                onLaunchGame = { onLaunchGame(game) },
                                onOpenHudSettings = onOpenHudSettings
                            )
                        }
                        LazyColumn(
                            modifier = Modifier
                                .weight(1.05f)
                                .testTag("game_detail_right_list"),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            item {
                                GameDetailProfileSection(
                                    activeMode = game.performanceMode,
                                    onSelect = { onSelectPerformanceMode(game, it) }
                                )
                            }
                            item {
                                GameDetailSessionsSection(
                                    sessions = matchingSessions,
                                    onEditSessionUserFps = if (onUpdateUserReportedFps != null) {
                                        { session -> editingFpsSessionId = session.id }
                                    } else {
                                        null
                                    }
                                )
                            }
                            item {
                                ZeroXFpsIntelligenceCard(
                                    report = fpsIntelligenceReport,
                                    isWideLayout = false,
                                    canEditUserReportedFps = onUpdateUserReportedFps != null && latestSessionForFps != null,
                                    onAddOrEditUserReportedFps = {
                                        latestSessionForFps?.let { editingFpsSessionId = it.id }
                                    },
                                    onOpenDeviceIq = onNavigateToDeviceIq
                                )
                            }
                            item {
                                GameDetailGuidanceCard(
                                    game = game,
                                    expanded = isNotesExpanded,
                                    onToggle = { isNotesExpanded = !isNotesExpanded }
                                )
                            }
                            item {
                                RemoveFromLibraryButton(onClick = { showRemoveDialog = true })
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("game_detail_portrait_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            GameDetailHeroCard(
                                game = game,
                                iconBitmap = iconBitmap,
                                lastPlayedLabel = lastPlayedLabel,
                                noHudModeEnabled = noHudModeEnabled
                            )
                        }
                        item {
                            GameDetailActionRow(
                                game = game,
                                isHudRunning = isHudRunning,
                                onLaunchGame = { onLaunchGame(game) },
                                onOpenHudSettings = onOpenHudSettings
                            )
                        }
                        item {
                            GameDetailProfileSection(
                                activeMode = game.performanceMode,
                                onSelect = { onSelectPerformanceMode(game, it) }
                            )
                        }
                        item {
                            GameDetailSessionsSection(
                                sessions = matchingSessions,
                                onEditSessionUserFps = if (onUpdateUserReportedFps != null) {
                                    { session -> editingFpsSessionId = session.id }
                                } else {
                                    null
                                }
                            )
                        }
                        item {
                            ZeroXFpsIntelligenceCard(
                                report = fpsIntelligenceReport,
                                isWideLayout = false,
                                canEditUserReportedFps = onUpdateUserReportedFps != null && latestSessionForFps != null,
                                onAddOrEditUserReportedFps = {
                                    latestSessionForFps?.let { editingFpsSessionId = it.id }
                                },
                                onOpenDeviceIq = onNavigateToDeviceIq
                            )
                        }
                        item {
                            GameDetailGuidanceCard(
                                game = game,
                                expanded = isNotesExpanded,
                                onToggle = { isNotesExpanded = !isNotesExpanded }
                            )
                        }
                        item {
                            RemoveFromLibraryButton(onClick = { showRemoveDialog = true })
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
            }
        }
    }

    if (showRemoveDialog && game != null) {
        AlertDialog(
            onDismissRequest = { showRemoveDialog = false },
            containerColor = SurfaceTitaniumElevated,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text("Remove from Library?", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Remove ${game.name} from ZeroX Boost? This does not uninstall the app from your device.",
                    color = MetallicSilverMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRemoveDialog = false
                        onRemoveFromLibrary(game)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent)
                ) {
                    Text("Remove", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveDialog = false }) {
                    Text("Cancel", color = MetallicSilver)
                }
            }
        )
    }

    val editingSessionTarget = recordedSessions.firstOrNull { it.id == editingFpsSessionId }
    if (editingSessionTarget != null && onUpdateUserReportedFps != null) {
        ManualUserFpsDialog(
            report = editingSessionTarget,
            onSave = { updatedFps ->
                val targetId = editingSessionTarget.id
                editingFpsSessionId = null
                onUpdateUserReportedFps(targetId, updatedFps)
            },
            onDismiss = { editingFpsSessionId = null }
        )
    }
}

@Composable
private fun GameDetailHeroCard(
    game: GameProfile,
    iconBitmap: ImageBitmap?,
    lastPlayedLabel: String?,
    noHudModeEnabled: Boolean
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 168.dp),
        shape = RoundedCornerShape(18.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        val suppressHeavyGraphics = rememberSuppressHeavyGraphics()
        LaunchedEffect(suppressHeavyGraphics) {
            if (suppressHeavyGraphics) {
                ZeroXWorkloadCounters.lowEndBackdropBitmapsSkipped.incrementAndGet()
            }
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.matchParentSize()) {
                if (!suppressHeavyGraphics) {
                    val detailBanner = remember(game.name, game.packageName) {
                        ZeroXArtworkRegistry.resolveGameBannerResId(game, alternate = true)
                            ?: ZeroXArtworkRegistry.BATTLE_CYAN
                    }
                    Image(
                        painter = painterResource(id = detailBanner),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.54f)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to CanvasMidnight.copy(alpha = 0.40f),
                                0.55f to CanvasMidnight.copy(alpha = 0.80f),
                                1.0f to CanvasMidnight.copy(alpha = 0.96f)
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(64.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceTitaniumElevated,
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.7f))
                    ) {
                        if (iconBitmap != null) {
                            Image(
                                bitmap = iconBitmap,
                                contentDescription = game.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.SportsEsports,
                                    contentDescription = game.name,
                                    tint = MetallicSilver,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = game.name,
                            fontFamily = SpaceGroteskFontFamily,
                            color = TextPrimary,
                            fontSize = 20.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("game_detail_title")
                        )
                        Text(
                            text = game.packageName,
                            color = MetallicSilverMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DetailTagChip(
                        label = if (game.isInstalled) "Installed" else "Not Installed",
                        dotColor = if (game.isInstalled) NeonGreen else MetallicSilverMuted
                    )
                    if (lastPlayedLabel != null) {
                        DetailTagChip(label = "Played $lastPlayedLabel")
                    }
                    if (noHudModeEnabled) {
                        DetailTagChip(label = "No-HUD Mode")
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailTagChip(
    label: String,
    dotColor: Color? = null
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = SurfaceTitaniumElevated.copy(alpha = 0.90f),
        border = BorderStroke(0.8.dp, SurfaceTitaniumBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                text = label,
                color = MetallicSilver,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GameDetailActionRow(
    game: GameProfile,
    isHudRunning: Boolean,
    onLaunchGame: () -> Unit,
    onOpenHudSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onLaunchGame,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .testTag("game_detail_launch_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ZeroXAccent,
                contentColor = Color.White
            )
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (game.isInstalled) "Launch Game" else "Launch (Check Install)",
                fontWeight = FontWeight.Bold,
                fontSize = 14.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        OutlinedButton(
            onClick = onOpenHudSettings,
            modifier = Modifier
                .heightIn(min = 52.dp)
                .testTag("game_detail_hud_settings_button"),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
            contentPadding = PaddingValues(horizontal = 14.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "HUD settings",
                tint = if (isHudRunning) ZeroXAccentBright else MetallicSilver,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isHudRunning) "HUD ON" else "HUD",
                color = TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun GameDetailProfileSection(
    activeMode: PerformanceMode,
    onSelect: (PerformanceMode) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "GAME PROFILE",
                color = MetallicSilverMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.9.sp
            )
            PerformanceMode.entries.forEach { mode ->
                val isSelected = mode == activeMode
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(mode) }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "${mode.displayName} profile${if (isSelected) ", selected" else ""}"
                        }
                        .testTag("game_detail_profile_${mode.name.lowercase(Locale.ROOT)}"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) ZeroXAccent.copy(alpha = 0.14f) else SurfaceTitaniumElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) ZeroXAccentBright.copy(alpha = 0.72f) else SurfaceTitaniumBorder
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = mode.displayName,
                                color = TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = mode.description,
                                color = MetallicSilverMuted,
                                fontSize = 11.sp,
                                lineHeight = 14.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) ZeroXAccentBright else MetallicSilverMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GameDetailSessionsSection(
    sessions: List<BenchmarkSessionReport>,
    onEditSessionUserFps: ((BenchmarkSessionReport) -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("game_detail_sessions_section"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "RECORDED SESSIONS",
                color = MetallicSilverMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.9.sp
            )

            if (sessions.isEmpty()) {
                Text(
                    text = "No recorded sessions yet. Launch a tracked session to log real duration, battery temperature, and measured ping.",
                    color = MetallicSilverMuted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.testTag("game_detail_sessions_empty")
                )
            } else {
                val totalSeconds = sessions.sumOf { it.durationSeconds.coerceAtLeast(0) }
                val peakTemp = sessions.map { it.peakTempC }.filter { it > 0f }.maxOrNull()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SessionStatPill("Sessions", "${sessions.size}", Modifier.weight(1f))
                    SessionStatPill("Logged Time", formatDurationCompact(totalSeconds), Modifier.weight(1f))
                    SessionStatPill(
                        "Peak Temp",
                        if (peakTemp != null) "${String.format(Locale.US, "%.1f", peakTemp)}°C" else "N/A",
                        Modifier.weight(1f)
                    )
                }

                sessions.take(3).forEach { session ->
                    val dateStr = SimpleDateFormat("MMM d · HH:mm", Locale.US).format(Date(session.startTimeMs))
                    val tempStr = if (session.peakTempC > 0f) "${session.peakTempC.toInt()}°C peak" else "Temp N/A"
                    val pingStr = if (session.avgPingMs >= 0) "${session.avgPingMs}ms avg" else "Ping N/A"
                    val userFpsStr = session.userReportedFps?.takeIf { it > 0f }?.let {
                        " · User-Reported ${ManualFpsValidator.formatFps(it)} FPS"
                    }.orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceTitaniumElevated)
                            .let { mod ->
                                if (onEditSessionUserFps != null) {
                                    mod.clickable { onEditSessionUserFps(session) }
                                } else {
                                    mod
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dateStr,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$tempStr · $pingStr$userFpsStr",
                                color = if (userFpsStr.isNotEmpty()) ZeroXAccentSoft else MetallicSilverMuted,
                                fontSize = 10.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = formatDurationCompact(session.durationSeconds),
                            style = TelemetryMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                            color = MetallicSilver
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceTitaniumElevated)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = TelemetryMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            color = MetallicSilverMuted,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GameDetailGuidanceCard(
    game: GameProfile,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "IN-GAME SETTINGS GUIDE",
                    color = MetallicSilverMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse guide" else "Expand guide",
                    tint = MetallicSilverMuted
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GuidanceRow("Graphics Preset", game.recommendedGraphics)
                    GuidanceRow("Shadows", game.shadowSetting)
                    GuidanceRow("Anti-Aliasing", game.antiAliasing)
                    if (game.customNotes.isNotBlank()) {
                        GuidanceRow("Notes", game.customNotes)
                    }
                    GuidanceRow("Thermal Tip", game.thermalAdvice)
                    GuidanceRow("Network Tip", game.networkAdvice)
                }
            }
        }
    }
}

@Composable
private fun GuidanceRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = MetallicSilver, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = MetallicSilverMuted, fontSize = 11.5.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun RemoveFromLibraryButton(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("game_detail_remove_button")
    ) {
        Icon(
            imageVector = Icons.Default.DeleteOutline,
            contentDescription = null,
            tint = MetallicSilverMuted,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("Remove from Library", color = MetallicSilverMuted, fontSize = 12.5.sp)
    }
}

private fun formatDurationCompact(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val hours = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return when {
        hours > 0 -> "${hours}h ${mins}m"
        mins > 0 -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}
