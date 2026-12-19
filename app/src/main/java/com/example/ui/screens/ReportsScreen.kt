package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ads.AdManager
import com.example.ads.AdScreenLocation
import com.example.ads.AdVisibilityContext
import com.example.ads.GoogleAdMobManager
import com.example.data.BenchmarkLabRunResult
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceIqReport
import com.example.data.DeviceStats
import com.example.data.GameProfile
import com.example.data.GamingProtectionStatus
import com.example.data.ManualFpsValidationResult
import com.example.data.ManualFpsValidator
import com.example.data.MembershipManager
import com.example.data.SessionAnalyticsAggregator
import com.example.data.ZeroXFpsIntelligenceEngine
import com.example.export.ReportCardExportResult
import com.example.export.ReportCardExporter
import com.example.ui.components.*
import com.example.ui.theme.*
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun ReportsScreen(
    stats: DeviceStats,
    isBenchmarking: Boolean,
    benchmarkSeconds: Int,
    benchmarkSessions: List<BenchmarkSessionReport>,
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    isScanning: Boolean = false,
    protectionStatus: GamingProtectionStatus = GamingProtectionStatus(),
    adManager: AdManager = GoogleAdMobManager,
    deviceIqReport: DeviceIqReport? = null,
    benchmarkLabResults: List<BenchmarkLabRunResult> = emptyList(),
    gameProfiles: List<GameProfile> = emptyList(),
    onNavigateToDeviceIq: (() -> Unit)? = null,
    onEnsureDeviceIq: () -> Unit = {},
    onStartBenchmark: (String, String, String, String, String) -> Unit,
    onStopBenchmark: (Float?, Float?) -> Unit,
    onUpdateUserReportedFps: (String, Float?) -> Unit = { _, _ -> },
    onNavigateToPremium: () -> Unit = {},
    reportCardShareAction: suspend (Context, BenchmarkSessionReport, DeviceStats) -> ReportCardExportResult = { ctx, report, deviceStats ->
        ReportCardExporter.exportReportCard(ctx, report, deviceStats)
    },
    onLaunchShareIntent: (Context, Intent) -> Unit = { ctx, intent ->
        ctx.startActivity(intent)
    }
) {
    var sessionLabel by remember { mutableStateOf("") }
    var selectedGame by remember { mutableStateOf("BGMI / PUBG Mobile") }
    var graphicsSettings by remember { mutableStateOf("Smooth + Ultra (Shadows OFF)") }
    var selectedFpsSource by remember { mutableStateOf("None (FPS Unavailable)") }
    var userNotes by remember { mutableStateOf("") }
    var showSessionOptions by remember { mutableStateOf(false) }

    var showStopDialog by remember { mutableStateOf(false) }
    var inputAvgFpsText by remember { mutableStateOf("") }
    var inputMinFpsText by remember { mutableStateOf("") }
    var stopDialogFpsError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(deviceIqReport == null) {
        if (deviceIqReport == null) {
            onEnsureDeviceIq()
        }
    }

    val context = LocalContext.current
    val entitlement by MembershipManager.entitlement.collectAsState()
    val effectiveIsPremium = isPremium || entitlement.isPremium
    val maxHistoryCount = if (effectiveIsPremium) 50 else 10
    val visibleSessions = remember(benchmarkSessions, maxHistoryCount) {
        benchmarkSessions.take(maxHistoryCount)
    }
    var exportedFeedback by remember { mutableStateOf<String?>(null) }
    var showFpsNote by remember { mutableStateOf(false) }

    val sessionSummary = remember(benchmarkSessions) {
        SessionAnalyticsAggregator.summarize(benchmarkSessions)
    }
    var selectedPrimaryId by remember(visibleSessions) {
        mutableStateOf(visibleSessions.firstOrNull()?.id)
    }
    var selectedBaselineId by remember(visibleSessions) {
        mutableStateOf<String?>(null)
    }
    val resolvedSelection = remember(visibleSessions, selectedPrimaryId, selectedBaselineId) {
        resolveSessionSelection(visibleSessions, selectedPrimaryId, selectedBaselineId)
    }
    var editingFpsSessionId by remember { mutableStateOf<String?>(null) }
    var editingFpsStartInRemove by remember { mutableStateOf(false) }
    val shareScope = rememberCoroutineScope()
    var sharingReportId by remember { mutableStateOf<String?>(null) }
    var shareErrorById by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    val nativeAdVisibility = AdVisibilityContext(
        location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
        isGamingSessionActive = isBenchmarking || isAutopilotActive,
        isAutopilotSessionActive = isAutopilotActive,
        isBenchmarking = isBenchmarking,
        isScanning = isScanning,
        hasWarningOrErrorDialog = showStopDialog,
        thermalSeverity = protectionStatus.overallSeverity
    )
    val reportsBannerVisibility = nativeAdVisibility.copy(location = AdScreenLocation.REPORTS_BANNER)
    val shouldShowSponsoredCard = !effectiveIsPremium && adManager.canDisplayAds(nativeAdVisibility)
    val shouldShowReportsBanner = adManager.canDisplayAds(reportsBannerVisibility)

    val formattedBenchmarkTime = remember(benchmarkSeconds) {
        val mins = benchmarkSeconds / 60
        val secs = benchmarkSeconds % 60
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    val contextTitle = resolvedSelection.primary?.gameTitle ?: selectedGame
    val contextPackage = resolvedSelection.primary?.packageName?.takeIf { it.isNotBlank() }
        ?: gameProfiles.firstOrNull { it.name.equals(contextTitle, ignoreCase = true) }?.packageName
    val matchingGameProfile = remember(gameProfiles, contextTitle, contextPackage) {
        gameProfiles.firstOrNull {
            (!contextPackage.isNullOrBlank() && it.packageName.equals(contextPackage, ignoreCase = true)) ||
                it.name.equals(contextTitle, ignoreCase = true)
        }
    }
    val fpsIntelligenceReport = remember(
        contextTitle,
        contextPackage,
        matchingGameProfile,
        deviceIqReport,
        stats,
        benchmarkSessions,
        benchmarkLabResults
    ) {
        ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = contextTitle,
            packageName = contextPackage,
            selectedGameProfile = matchingGameProfile,
            deviceIqReport = deviceIqReport,
            deviceStats = stats,
            sessions = benchmarkSessions,
            benchmarkLabResults = benchmarkLabResults
        )
    }

    GameBoostAppBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideLayout = maxWidth >= 600.dp

            Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("reports_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            item {
                GameBoostScreenHeader(
                    title = "Reports & Insights",
                    subtitle = "Session logs, stability & thermal trends",
                    icon = Icons.Default.BarChart,
                    iconTint = ZeroXEmeraldBright
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_REPORTS,
                    title = "Track Real Progress",
                    message = "Review your battery drain, temperature peaks, and throttling history across real gaming sessions.",
                    accentColor = ZeroXEmeraldBright
                )
            }

            // Tactical Live Session Recorder Console
            item {
                GameBoostHeroCard(
                    accentStart = ZeroXEmeraldBright,
                    accentEnd = ZeroXCyan,
                    backgroundResId = ZeroXArtworkRegistry.HUNTER_PROMO,
                    rightAlignedArtwork = true,
                    artworkAspectRatio = 0.85f
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ZeroXAccent.copy(alpha = 0.20f),
                                border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.50f)),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Timeline,
                                        contentDescription = null,
                                        tint = ZeroXAccentBright,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Live Session",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isBenchmarking) "Recording telemetry" else "Real-time monitor",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        if (isBenchmarking) {
                            StatusPillBadge(
                                text = "REC $formattedBenchmarkTime",
                                color = NeonRed
                            )
                        } else {
                            OutlinedButton(
                                onClick = { showSessionOptions = !showSessionOptions },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = GlassSteel.copy(alpha = 0.80f),
                                    contentColor = if (showSessionOptions) ZeroXAccentSoft else TextSecondary
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (showSessionOptions) "Less" else "Config",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (!isBenchmarking) {
                        OutlinedTextField(
                            value = selectedGame,
                            onValueChange = { selectedGame = it },
                            label = { Text("Game", fontSize = 12.sp) },
                            placeholder = { Text("e.g. BGMI / Call of Duty", fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.SportsEsports, contentDescription = null, tint = ZeroXAccentSoft, modifier = Modifier.size(18.dp))
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reports_game_title_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ZeroXAccentBright,
                                unfocusedBorderColor = SurfaceTitaniumBorder,
                                focusedContainerColor = GlassSteel.copy(alpha = 0.88f),
                                unfocusedContainerColor = GlassSteel.copy(alpha = 0.88f)
                            )
                        )

                        AnimatedVisibility(visible = showSessionOptions) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = sessionLabel,
                                    onValueChange = { sessionLabel = it },
                                    label = { Text("Session Label", fontSize = 12.sp) },
                                    placeholder = { Text("e.g. Test Run A", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ZeroXAccentBright,
                                        unfocusedBorderColor = SurfaceTitaniumBorder,
                                        focusedContainerColor = GlassSteel.copy(alpha = 0.88f),
                                        unfocusedContainerColor = GlassSteel.copy(alpha = 0.88f)
                                    )
                                )

                                OutlinedTextField(
                                    value = graphicsSettings,
                                    onValueChange = { graphicsSettings = it },
                                    label = { Text("Graphics Preset", fontSize = 12.sp) },
                                    placeholder = { Text("e.g. Smooth + High FPS", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ZeroXAccentBright,
                                        unfocusedBorderColor = SurfaceTitaniumBorder,
                                        focusedContainerColor = GlassSteel.copy(alpha = 0.88f),
                                        unfocusedContainerColor = GlassSteel.copy(alpha = 0.88f)
                                    )
                                )

                                OutlinedTextField(
                                    value = userNotes,
                                    onValueChange = { userNotes = it },
                                    label = { Text("Notes (Optional)", fontSize = 12.sp) },
                                    placeholder = { Text("e.g. Off-charger, Wi-Fi", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reports_notes_input"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ZeroXAccentBright,
                                        unfocusedBorderColor = SurfaceTitaniumBorder,
                                        focusedContainerColor = GlassSteel.copy(alpha = 0.88f),
                                        unfocusedContainerColor = GlassSteel.copy(alpha = 0.88f)
                                    )
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "FPS Source",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            "None (FPS Unavailable)" to "Standard",
                                            "OEM Game Turbo / Space" to "OEM Overlay",
                                            "ADB gfxinfo / Perfetto" to "ADB Profiler"
                                        ).forEach { (sourceKey, label) ->
                                            FilterChip(
                                                selected = selectedFpsSource == sourceKey,
                                                onClick = { selectedFpsSource = sourceKey },
                                                label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = ZeroXAccent.copy(alpha = 0.25f),
                                                    selectedLabelColor = ZeroXAccentSoft
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PrimaryGradientButton(
                            text = "Start Benchmark",
                            icon = Icons.Default.PlayArrow,
                            onClick = {
                                onStartBenchmark(
                                    sessionLabel.ifBlank { "Test Session" },
                                    selectedGame,
                                    graphicsSettings,
                                    selectedFpsSource,
                                    userNotes
                                )
                            },
                            modifier = Modifier.testTag("reports_start_benchmark_button")
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Sampling battery temp, thermal status, RAM & latency...",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )

                            Button(
                                onClick = { showStopDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.18f)),
                                border = BorderStroke(1.dp, NeonRed),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("reports_stop_benchmark_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, tint = NeonRed)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "Stop & Save", color = NeonRed, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Daily/Weekly Session Analytics Summary
            item {
                SessionAnalyticsOverviewCard(summary = sessionSummary)
            }

            // Four-Pillar ZeroX FPS Intelligence Card
            item {
                ZeroXFpsIntelligenceCard(
                    report = fpsIntelligenceReport,
                    isWideLayout = isWideLayout,
                    canEditUserReportedFps = resolvedSelection.primary != null,
                    onAddOrEditUserReportedFps = {
                        resolvedSelection.primary?.let { primary ->
                            editingFpsSessionId = primary.id
                            editingFpsStartInRemove = false
                        }
                    },
                    onOpenDeviceIq = onNavigateToDeviceIq
                )
            }

            // Performance Intelligence Dashboard (Engine-driven, compatible-session aware)
            item {
                PerformanceIntelligenceDashboardCard(
                    sessions = visibleSessions,
                    primarySession = resolvedSelection.primary,
                    baselineSession = resolvedSelection.baseline,
                    candidates = resolvedSelection.candidates,
                    deviceStats = stats,
                    onEditUserReportedFps = { session ->
                        editingFpsSessionId = session.id
                        editingFpsStartInRemove = false
                    }
                )
            }

            // Temperature Curve & Compatible 2-Session Comparison (up to 10 Free / 50 Pro)
            if (visibleSessions.isNotEmpty()) {
                item {
                    SessionComparisonAndChartCard(
                        sessions = visibleSessions,
                        maxSessionsCount = maxHistoryCount,
                        selectedPrimaryId = resolvedSelection.primary?.id,
                        selectedBaselineId = resolvedSelection.baseline?.id,
                        onSelectPrimaryId = { newId ->
                            selectedPrimaryId = newId
                            selectedBaselineId = null
                        },
                        onSelectBaselineId = { newBaselineId ->
                            selectedBaselineId = newBaselineId
                        }
                    )
                }
            }

            // Pro Advanced Session Insights & Structured Export Card
            item {
                GameBoostSurfaceCard(
                    modifier = Modifier.testTag("reports_pro_insights_card"),
                    borderColor = if (effectiveIsPremium) AmberWarning.copy(alpha = 0.50f) else SurfaceTitaniumBorder
                ) {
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
                            Icon(Icons.Default.Stars, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(18.dp))
                            Text(
                                text = "History & Export",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        StatusPillBadge(
                            text = if (effectiveIsPremium) "PRO (50)" else "FREE (10)",
                            color = if (effectiveIsPremium) AmberWarning else TextSecondary,
                            showDot = false
                        )
                    }

                    if (effectiveIsPremium) {
                        val stableCount = visibleSessions.count { !it.throttlingObserved }
                        val stabilityPct = if (visibleSessions.isEmpty()) 100 else ((stableCount * 100f) / visibleSessions.size).toInt()
                        val avgRamFree = if (visibleSessions.isEmpty()) stats.availableMemoryGb else visibleSessions.map { it.avgAvailRamGb }.average().toFloat()
                        val peakTempC = visibleSessions.maxOfOrNull { it.peakTempC } ?: stats.batteryTemperatureC
                        val totalMins = (visibleSessions.sumOf { it.durationSeconds } / 60).coerceAtLeast(0)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HardwareChip(
                                modifier = Modifier.weight(1f),
                                label = "RUNS",
                                value = "${visibleSessions.size}/${benchmarkSessions.size}",
                                sub = "${totalMins}m logged",
                                tint = ZeroXAccentSoft
                            )
                            HardwareChip(
                                modifier = Modifier.weight(1f),
                                label = "STABILITY",
                                value = "$stabilityPct%",
                                sub = "${String.format(Locale.US, "%.1f", avgRamFree)} GB RAM",
                                tint = NeonGreen
                            )
                            HardwareChip(
                                modifier = Modifier.weight(1f),
                                label = "PEAK TEMP",
                                value = if (peakTempC > 0f) String.format(Locale.US, "%.1f°C", peakTempC) else "N/A",
                                sub = "Max recorded",
                                tint = if (peakTempC >= 41f) NeonRed else AmberWarning
                            )
                        }

                        Button(
                            onClick = {
                                val reportText = buildProTelemetryReportSummary(stats, visibleSessions, stabilityPct)
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("ZeroX Boost Telemetry Report", reportText))
                                exportedFeedback = "Copied ${visibleSessions.size}-session report."
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("reports_pro_export_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Report", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                        if (!exportedFeedback.isNullOrBlank()) {
                            Text(text = exportedFeedback.orEmpty(), color = NeonGreen, fontSize = 11.sp)
                        }
                    } else {
                        Text(
                            text = "Free: 10 sessions · Pro: 50 sessions + report export",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        OutlinedButton(
                            onClick = onNavigateToPremium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("reports_upgrade_pro_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberWarning)
                        ) {
                            Icon(Icons.Default.Stars, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ZeroX Pro", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Section Title: Validation History & Comparisons
            item {
                SectionLabel("Sessions (${visibleSessions.size})", accentColor = ZeroXAccentBright)
            }

            // Clearly-labelled AdMob Native Sponsored Content
            if (shouldShowSponsoredCard) {
                item {
                    AdMobNativeSponsoredCard(
                        visibilityContext = nativeAdVisibility,
                        adManager = adManager,
                        testTagName = "reports_native_sponsored_card"
                    )
                }
            }

            if (visibleSessions.isEmpty()) {
                item {
                    GameBoostEmptyState(
                        icon = Icons.Default.Timeline,
                        title = "No Sessions Yet",
                        description = "Start a benchmark session above to log temp, RAM, and thermal status."
                    )
                }
            } else {
                items(visibleSessions, key = { it.id }) { report ->
                    BenchmarkReportCard(
                        report = report,
                        isSharingReportCard = sharingReportId == report.id,
                        shareErrorMessage = shareErrorById[report.id],
                        onEditUserReportedFps = {
                            editingFpsSessionId = report.id
                            editingFpsStartInRemove = false
                        },
                        onRemoveUserReportedFps = {
                            editingFpsSessionId = report.id
                            editingFpsStartInRemove = true
                        },
                        onShareReportCard = {
                            if (sharingReportId != null) return@BenchmarkReportCard
                            sharingReportId = report.id
                            shareErrorById = shareErrorById - report.id
                            shareScope.launch {
                                when (val result = reportCardShareAction(context, report, stats)) {
                                    is ReportCardExportResult.Success -> {
                                        sharingReportId = null
                                        try {
                                            onLaunchShareIntent(context, result.chooserIntent)
                                        } catch (t: Throwable) {
                                            shareErrorById = shareErrorById + (
                                                report.id to "Unable to open share sheet: ${t.message ?: "No app available to share"}"
                                                )
                                        }
                                    }
                                    is ReportCardExportResult.Failure -> {
                                        sharingReportId = null
                                        shareErrorById = shareErrorById + (report.id to result.userMessage)
                                    }
                                }
                            }
                        },
                        onDismissShareError = {
                            shareErrorById = shareErrorById - report.id
                        }
                    )
                }
            }

            // Hardware Profile Summary
            item {
                GameBoostSurfaceCard {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Assessment, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(18.dp))
                        Text(text = "Device Baseline", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }

                    HorizontalDivider(color = SurfaceTitaniumBorder)

                    ReportRow(label = "Model", value = stats.deviceModel)
                    ReportRow(label = "Chipset", value = stats.cpuModel)
                    ReportRow(label = "Board", value = stats.cpuBoard)
                    ReportRow(label = "Refresh Rate", value = "${stats.displayRefreshRate.toInt()} Hz")
                    ReportRow(label = "Thermal Headroom", value = if (stats.isThermalHeadroomSupported) "${(stats.thermalHeadroom * 100).toInt()}%" else "Unsupported")
                    ReportRow(label = "Thermal Status API", value = if (stats.isThermalStatusSupported) "Supported" else "Unsupported")
                    ReportRow(label = "Total RAM", value = "${stats.totalMemoryGb} GB")
                    ReportRow(label = "Android", value = "${stats.androidVersion} (API ${stats.sdkInt})")
                }
            }

            // Transparent FPS Testing Guide Card (collapsed by default)
            item {
                GameBoostSurfaceCard(containerColor = SurfaceTitanium) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                            Text(text = "FPS Validation Note", style = MaterialTheme.typography.titleSmall, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = { showFpsNote = !showFpsNote },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(if (showFpsNote) "Hide" else "Info", color = ZeroXAccentSoft, fontSize = 12.sp)
                        }
                    }
                    AnimatedVisibility(visible = showFpsNote) {
                        Text(
                            text = "Android sandboxes external game frame buffers without root or ADB. Log observed FPS from OEM overlays above while tracking battery temp and thermal throttling.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

        }
            if (shouldShowReportsBanner) {
                ZeroXAdBannerDock(
                    visibilityContext = reportsBannerVisibility,
                    adManager = adManager,
                    testTagName = "reports_ad_banner_slot"
                )
            }
            }
        }
    }

    // Dialog when completing benchmark session
    if (showStopDialog) {
        AlertDialog(
            onDismissRequest = {
                showStopDialog = false
                stopDialogFpsError = null
            },
            containerColor = SurfaceTitaniumElevated,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Log Final Session Metrics", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Optional: enter FPS observed from Game Turbo or an external overlay as User-Reported FPS (saved separately from device telemetry).",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = inputAvgFpsText,
                        onValueChange = {
                            inputAvgFpsText = it
                            stopDialogFpsError = null
                        },
                        label = { Text("User-Reported FPS (Optional, 1–240)", fontSize = 11.sp) },
                        placeholder = { Text("e.g. 59.5", fontSize = 11.sp) },
                        isError = stopDialogFpsError != null,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stop_dialog_user_fps_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ZeroXAccentBright,
                            unfocusedBorderColor = SurfaceTitaniumBorder,
                            errorBorderColor = NeonRed
                        )
                    )
                    OutlinedTextField(
                        value = inputMinFpsText,
                        onValueChange = {
                            inputMinFpsText = it
                            stopDialogFpsError = null
                        },
                        label = { Text("Observed 1% Low Note (Optional, 1–240)", fontSize = 11.sp) },
                        placeholder = { Text("e.g. 42.0", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ZeroXAccentBright,
                            unfocusedBorderColor = SurfaceTitaniumBorder
                        )
                    )
                    if (stopDialogFpsError != null) {
                        Text(
                            text = stopDialogFpsError!!,
                            color = NeonRed,
                            fontSize = 11.sp,
                            modifier = Modifier.testTag("stop_dialog_validation_error")
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val avgRes = if (inputAvgFpsText.isBlank()) null else ManualFpsValidator.validateInput(inputAvgFpsText)
                        val minRes = if (inputMinFpsText.isBlank()) null else ManualFpsValidator.validateInput(inputMinFpsText)
                        if (avgRes is ManualFpsValidationResult.Invalid) {
                            stopDialogFpsError = avgRes.errorMessage
                            return@Button
                        }
                        if (minRes is ManualFpsValidationResult.Invalid) {
                            stopDialogFpsError = minRes.errorMessage
                            return@Button
                        }
                        val validAvg = (avgRes as? ManualFpsValidationResult.Valid)?.fps
                        val validMin = (minRes as? ManualFpsValidationResult.Valid)?.fps
                        showStopDialog = false
                        stopDialogFpsError = null
                        onStopBenchmark(validAvg, validMin)
                        inputAvgFpsText = ""
                        inputMinFpsText = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("stop_dialog_save_button")
                ) {
                    Text("Save Report", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showStopDialog = false
                        stopDialogFpsError = null
                        onStopBenchmark(null, null)
                        inputAvgFpsText = ""
                        inputMinFpsText = ""
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("stop_dialog_skip_fps_button")
                ) {
                    Text("Skip FPS", color = TextSecondary)
                }
            }
        )
    }

    val editingFpsTarget = visibleSessions.firstOrNull { it.id == editingFpsSessionId }
    if (editingFpsTarget != null) {
        ManualUserFpsDialog(
            report = editingFpsTarget,
            initialRemoveConfirmation = editingFpsStartInRemove,
            onSave = { updatedFps ->
                val targetId = editingFpsTarget.id
                editingFpsSessionId = null
                editingFpsStartInRemove = false
                onUpdateUserReportedFps(targetId, updatedFps)
            },
            onDismiss = {
                editingFpsSessionId = null
                editingFpsStartInRemove = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BenchmarkReportCard(
    report: BenchmarkSessionReport,
    isSharingReportCard: Boolean = false,
    shareErrorMessage: String? = null,
    onEditUserReportedFps: (() -> Unit)? = null,
    onRemoveUserReportedFps: (() -> Unit)? = null,
    onShareReportCard: (() -> Unit)? = null,
    onDismissShareError: (() -> Unit)? = null
) {
    val hasTemp = report.startTempC > 0f && report.peakTempC > 0f
    val deltaTemp = report.peakTempC - report.startTempC
    val deltaSign = if (deltaTemp >= 0) "+" else ""
    val tempSummary = if (hasTemp) {
        "${report.startTempC}°→${report.peakTempC}°C ($deltaSign${String.format(Locale.US, "%.1f", deltaTemp)}°)"
    } else "N/A"
    val batDelta = report.endBatteryLevel - report.startBatteryLevel

    GameBoostSurfaceCard(
        borderColor = if (report.throttlingObserved) NeonRed.copy(alpha = 0.45f) else SurfaceTitaniumBorder,
        hudCornerAccent = if (report.throttlingObserved) NeonRed else NeonGreen
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = report.sessionLabel, style = MaterialTheme.typography.titleSmall, color = TextPrimary, fontWeight = FontWeight.Bold)
                Text(
                    text = "${report.gameTitle} · ${report.graphicsSettings}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            StatusPillBadge(
                text = if (report.throttlingObserved) "THROTTLED" else "STABLE",
                color = if (report.throttlingObserved) NeonRed else NeonGreen
            )
        }

        val isAmbiguousLegacy = remember(report) {
            ZeroXFpsIntelligenceEngine.isAmbiguousLegacyMeasuredRow(report)
        }
        val isGenuineMeasured = remember(report) {
            report.measuredAvgFps != null &&
                ZeroXFpsIntelligenceEngine.isGenuineMeasuredExternalSource(report.fpsMeasurementSource)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "MEASURED FPS",
                value = when {
                    isGenuineMeasured -> "${report.measuredAvgFps} FPS"
                    isAmbiguousLegacy -> "${report.measuredAvgFps} FPS?"
                    else -> "Unavailable"
                },
                sub = when {
                    isGenuineMeasured -> report.measuredMinFps?.let { "Min $it" } ?: "External Profiler"
                    isAmbiguousLegacy -> "Legacy Unverified Source"
                    else -> "${report.displayRefreshRateHz.toInt()}Hz Display"
                },
                tint = when {
                    isGenuineMeasured -> ZeroXAccentSoft
                    isAmbiguousLegacy -> AmberWarning
                    else -> TextSecondary
                }
            )
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "TEMP",
                value = if (hasTemp) "${report.peakTempC}°C" else "N/A",
                sub = if (hasTemp) tempSummary else report.peakThermalStatus,
                tint = if (hasTemp && report.peakTempC >= 41f) NeonRed else NeonGreen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "BATTERY",
                value = "${report.startBatteryLevel}% → ${report.endBatteryLevel}%",
                sub = "${if (batDelta >= 0) "+" else ""}$batDelta% · ${report.minAvailRamGb}GB RAM",
                tint = TextPrimary
            )
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "PING",
                value = if (report.avgPingMs > 0) "${report.avgPingMs} ms" else "N/A",
                sub = if (report.avgPingMs > 0) "Jitter ${report.avgJitterMs}ms" else report.peakThermalStatus,
                tint = if (report.avgPingMs > 0) MetallicSilver else TextSecondary
            )
        }

        // Dedicated User-Reported FPS section (strictly manual, separate from measured device telemetry)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("session_user_fps_section_${report.id}"),
            shape = RoundedCornerShape(12.dp),
            color = GlassSteel,
            border = BorderStroke(
                1.dp,
                if (hasUserReportedFps(report)) ZeroXAccentBright.copy(alpha = 0.42f) else SurfaceTitaniumBorder
            )
        ) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "USER-REPORTED FPS · MANUAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasUserReportedFps(report)) ZeroXAccentSoft else TextMuted,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = report.userReportedFps?.takeIf { it > 0f }?.let {
                            "${com.example.data.ManualFpsValidator.formatFps(it)} FPS"
                        } ?: "Not Provided",
                        style = TelemetryMonoStyle.copy(fontSize = 14.sp),
                        color = if (hasUserReportedFps(report)) TextPrimary else TextSecondary
                    )
                    Text(
                        text = "Entered manually from an external overlay (not measured by ZeroX Boost)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }

                if (onEditUserReportedFps != null || (onRemoveUserReportedFps != null && hasUserReportedFps(report))) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onEditUserReportedFps != null) {
                            OutlinedButton(
                                onClick = onEditUserReportedFps,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("session_edit_user_fps_${report.id}"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = if (hasUserReportedFps(report)) "Edit" else "Add FPS",
                                    color = ZeroXAccentSoft,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (onRemoveUserReportedFps != null && hasUserReportedFps(report)) {
                            TextButton(
                                onClick = onRemoveUserReportedFps,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("session_remove_user_fps_${report.id}")
                            ) {
                                Text(
                                    text = "Remove",
                                    color = NeonRed,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        val comparisonDetails = remember(report) {
            com.example.data.PerformanceAdvisorEngine.generateSessionComparisonReport(report)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isAmbiguousLegacy) {
                        "Source: ${report.fpsMeasurementSource} (Legacy Unverified)"
                    } else {
                        "Source: ${report.fpsMeasurementSource}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isAmbiguousLegacy) AmberWarning else TextMuted
                )
                StatusPillBadge(
                    text = comparisonDetails.confidenceTag,
                    color = MetallicSilver,
                    showDot = false
                )
            }
            Text(
                text = comparisonDetails.evaluationVerdict,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
        }

        if (onShareReportCard != null) {
            OutlinedButton(
                onClick = onShareReportCard,
                enabled = !isSharingReportCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("session_share_report_card_${report.id}"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (isSharingReportCard) SurfaceTitaniumBorderBright else ZeroXAccentBright.copy(alpha = 0.65f)
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = GlassSteel.copy(alpha = 0.85f),
                    contentColor = MetallicSilver
                )
            ) {
                if (isSharingReportCard) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(16.dp)
                            .testTag("session_share_loading_${report.id}"),
                        strokeWidth = 2.dp,
                        color = ZeroXAccentSoft
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Generating Report Card...",
                        color = MetallicSilver,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        tint = ZeroXAccentSoft,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Share Report Card",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                }
            }
        }

        if (!shareErrorMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("session_share_error_${report.id}"),
                shape = RoundedCornerShape(10.dp),
                color = NeonRed.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.48f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = shareErrorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRedBright,
                        modifier = Modifier.weight(1f)
                    )
                    if (onDismissShareError != null) {
                        TextButton(
                            onClick = onDismissShareError,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Dismiss", color = MetallicSilver, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReportRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(text = value, style = TelemetryMonoStyle.copy(fontSize = 12.sp), color = TextPrimary)
    }
}

internal fun buildProTelemetryReportSummary(
    stats: DeviceStats,
    sessions: List<BenchmarkSessionReport>,
    stabilityPct: Int
): String {
    val sb = StringBuilder()
    sb.appendLine("ZeroX Boost Pro — Session & Stability Report")
    sb.appendLine("Device: ${stats.deviceModel} | SoC: ${stats.cpuModel} | Android ${stats.androidVersion} (API ${stats.sdkInt})")
    sb.appendLine("Sessions Analyzed: ${sessions.size} | Thermal Stability Rate: $stabilityPct%")
    sb.appendLine("---")
    sessions.take(10).forEachIndexed { idx, s ->
        val avgFpsStr = s.measuredAvgFps?.let { "${it} FPS" } ?: "FPS N/A"
        val tempStr = if (s.startTempC > 0f && s.peakTempC > 0f) "Temp ${s.startTempC}°C->${s.peakTempC}°C" else "Temp N/A"
        val pingStr = if (s.avgPingMs > 0) "Ping ${s.avgPingMs}ms" else "Ping N/A"
        sb.appendLine(
            "${idx + 1}. ${s.sessionLabel} (${s.gameTitle}) | ${s.durationSeconds}s | " +
                "$tempStr | Bat ${s.startBatteryLevel}%->${s.endBatteryLevel}% | " +
                "$avgFpsStr | $pingStr | Throttled=${s.throttlingObserved}"
        )
    }
    return sb.toString().trim()
}
