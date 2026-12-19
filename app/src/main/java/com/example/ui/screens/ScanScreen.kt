package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ads.*
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.DiagnosticItem
import com.example.viewmodel.DiagnosticStatus
import kotlin.math.hypot

@Composable
fun ScanScreen(
    isScanning: Boolean,
    results: List<DiagnosticItem>,
    bottleneckAnalysis: BottleneckAnalysis?,
    checklist: List<PreGameChecklistItem>,
    storageData: StorageDiagnosticData?,
    displayData: DisplayDiagnosticData?,
    batteryData: BatteryDiagnosticData?,
    systemData: SystemCompatibilityData?,
    diagnosticReport: DeviceDiagnosticReport?,
    edgeResponseState: EdgeResponseState,
    lastSwipeResult: SwipeMetricResult?,
    onToggleChecklistItem: (String) -> Unit,
    onStartScan: () -> Unit,
    onRecordSwipe: (SwipeMetricResult) -> Unit,
    onRecordEdgeHit: (String) -> Unit,
    onResetEdgeTests: () -> Unit,
    onClearAppCache: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    isStorageAnalyzing: Boolean = false,
    storageAnalysisError: String? = null,
    onRefreshStorageAnalysis: () -> Unit = onRefreshDiagnostics,
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    onBackClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) }
    var showDisplayNote by remember { mutableStateOf(false) }
    var showBatteryNote by remember { mutableStateOf(false) }
    var showSystemNotes by remember { mutableStateOf(false) }

    if (onBackClick != null) {
        BackHandler { onBackClick() }
    }

    LaunchedEffect(displayData == null, batteryData == null, systemData == null) {
        if (displayData == null || batteryData == null || systemData == null) {
            onRefreshDiagnostics()
        }
    }

    LaunchedEffect(selectedTab, storageData == null, storageAnalysisError == null) {
        if (selectedTab == 1 && storageData == null && !isStorageAnalyzing && storageAnalysisError == null) {
            onRefreshStorageAnalysis()
        }
    }

    val adState by adManager.adState.collectAsState()
    val scanVisibility = AdVisibilityContext(
        location = AdScreenLocation.DEVICE_DIAGNOSTICS,
        isGamingSessionActive = isAutopilotActive,
        isAutopilotSessionActive = isAutopilotActive,
        isScanning = isScanning,
        thermalSeverity = thermalSeverity
    )
    val shouldShowScanBanner = remember(adState, scanVisibility) {
        adManager.canDisplayAds(scanVisibility)
    }

    GameBoostAppBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("scan_screen_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

            item {
                GameBoostScreenHeader(
                    title = "Diagnostics",
                    subtitle = "Hardware, memory & storage checks",
                    icon = Icons.Default.Security,
                    iconTint = ZeroXCyan,
                    onBackClick = onBackClick,
                    backButtonTestTag = "scan_back_button",
                    trailingContent = {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, ZeroXCyan.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (selectedTab == 1) onRefreshStorageAnalysis() else onRefreshDiagnostics()
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = ZeroXCyan, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_SCAN,
                    title = "Quick Health Scan",
                    message = "Check background pressure, free storage, and sensor readiness before launching heavy games.",
                    accentColor = ZeroXCyan
                )
            }

            // Styled Sub-Navigation Tabs
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceTitanium,
                    border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                ) {
                    ScrollableTabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = Color.Transparent,
                        contentColor = ZeroXAccentBright,
                        edgePadding = 6.dp,
                        divider = {}
                    ) {
                        listOf("Scanner", "Storage", "Touch", "Display", "System").forEachIndexed { idx, title ->
                            Tab(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                text = {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selectedTab == idx) ZeroXAccentSoft else TextSecondary,
                                        fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            )
                        }
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    // TAB 0: HARDWARE SCANNER
                    item {
                        GameBoostHeroCard(
                            accentStart = ZeroXAccentBright,
                            accentEnd = MetallicSilver,
                            backgroundResId = R.drawable.img_network_cyber_banner,
                            contentPadding = PaddingValues(20.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                TelemetryArcGauge(
                                    progress = if (isScanning) 0.65f else if (results.isNotEmpty()) 1f else 0.35f,
                                    accentColor = if (results.isNotEmpty()) ZeroXAccentBright else MetallicSilver,
                                    strokeWidth = 4.5.dp,
                                    modifier = Modifier.size(84.dp)
                                ) {
                                    Surface(
                                        modifier = Modifier.size(62.dp),
                                        shape = CircleShape,
                                        color = GlassSteel,
                                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (isScanning) {
                                                CircularProgressIndicator(color = ZeroXAccentBright, modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Default.VerifiedUser,
                                                    contentDescription = null,
                                                    tint = if (results.isNotEmpty()) ZeroXAccentBright else ZeroXAccentSoft,
                                                    modifier = Modifier.size(30.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = if (isScanning) "Checking device status..." else if (results.isNotEmpty()) "Check Complete" else "Device Check",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Thermal, RAM & network check",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }

                                PrimaryGradientButton(
                                    text = if (isScanning) "Scanning..." else "Start Scan",
                                    icon = Icons.Default.Refresh,
                                    enabled = !isScanning,
                                    onClick = onStartScan,
                                    modifier = Modifier.testTag("scan_start_button")
                                )
                            }
                        }
                    }

                    if (bottleneckAnalysis != null) {
                        item {
                            val badgeColor = Color(bottleneckAnalysis.primaryBottleneck.badgeColorHex)
                            GameBoostSurfaceCard(
                                containerColor = SurfaceTitanium,
                                borderColor = badgeColor.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.Analytics, contentDescription = null, tint = badgeColor, modifier = Modifier.size(20.dp))
                                    Text(
                                        text = "Primary Limiter: ${bottleneckAnalysis.primaryBottleneck.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = badgeColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Text(
                                    text = bottleneckAnalysis.technicalCause,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )

                                HorizontalDivider(color = SurfaceTitaniumBorder)

                                Text(
                                    text = "Suggested Action",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NeonGreen
                                )
                                Text(
                                    text = bottleneckAnalysis.conditionalStrategy,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    // Pre-Game Preparation Checklist Card
                    item {
                        GameBoostSurfaceCard(
                            containerColor = SurfaceTitanium,
                            borderColor = SurfaceTitaniumBorder
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Checklist, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(20.dp))
                                    Text(text = "Pre-Game Checklist", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                }

                                StatusPillBadge(
                                    text = "${checklist.count { it.isCompleted }}/${checklist.size}",
                                    color = NeonGreen,
                                    showDot = false
                                )
                            }

                            checklist.forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = SurfaceTitaniumElevated,
                                    border = BorderStroke(1.dp, if (item.isCompleted) NeonGreen.copy(alpha = 0.35f) else SurfaceTitaniumBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onToggleChecklistItem(item.id) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Checkbox(
                                            checked = item.isCompleted,
                                            onCheckedChange = { onToggleChecklistItem(item.id) },
                                            colors = CheckboxDefaults.colors(checkedColor = ZeroXAccentBright, checkmarkColor = Color.White)
                                        )
                                        Column(
                                            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(text = item.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                            Text(
                                                text = item.whyItMayHelp,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = SurfaceTitaniumBorder)
                            Text(text = "Shortcuts", style = MaterialTheme.typography.labelMedium, color = TextSecondary)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    "DND Setup" to Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
                                    "Display (Hz)" to Settings.ACTION_DISPLAY_SETTINGS,
                                    "Battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS
                                ).forEach { (label, action) ->
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                context.startActivity(Intent(action))
                                            } catch (_: Exception) {
                                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                    ) {
                                        Text(text = label, style = MaterialTheme.typography.labelSmall, color = ZeroXAccentSoft, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    if (results.isNotEmpty()) {
                        item {
                            SectionLabel(text = "Findings", accentColor = ZeroXAccentBright)
                        }
                        items(results) { item ->
                            DiagnosticResultCard(item = item)
                        }
                    }
                }

                1 -> {
                    // TAB 1: STORAGE ANALYZER (On-demand recursive scan only when tab is opened or rescanned)
                    item {
                        val storage = storageData
                        if (isStorageAnalyzing && storage == null) {
                            GameBoostLoadingSkeleton(
                                itemCount = 3,
                                statusLabel = "Scanning app storage & cache..."
                            )
                        } else if (storageAnalysisError != null && storage == null) {
                            GameBoostErrorBanner(
                                title = "Storage Scan Failed",
                                message = storageAnalysisError,
                                isWarning = true,
                                actionLabel = "Retry Scan",
                                onActionClick = onRefreshStorageAnalysis
                            )
                        } else if (storage != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                if (isStorageAnalyzing) {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = ZeroXAccentBright,
                                        trackColor = SurfaceTitaniumBorder
                                    )
                                }
                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = SurfaceTitaniumBorder
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Storage, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(20.dp))
                                            Text("Storage", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        }
                                        StatusPillBadge(
                                            text = "${storage.usagePercent}% Used",
                                            color = if (storage.usagePercent > 88) NeonOrange else ZeroXAccentBright,
                                            showDot = false
                                        )
                                    }

                                    LinearProgressIndicator(
                                        progress = { storage.usagePercent / 100f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
                                            .clip(RoundedCornerShape(5.dp)),
                                        color = if (storage.usagePercent > 88) NeonOrange else ZeroXAccentBright,
                                        trackColor = SurfaceTitaniumBorder
                                    )

                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${storage.usedInternalGb} GB Used", style = TelemetryMonoStyle.copy(fontSize = 11.5.sp), color = TextSecondary)
                                        Text("${storage.availableInternalGb} GB Free", style = TelemetryMonoStyle.copy(fontSize = 11.5.sp), color = NeonGreen)
                                        Text("${storage.totalInternalGb} GB Total", style = TelemetryMonoStyle.copy(fontSize = 11.5.sp), color = TextSecondary)
                                    }
                                }

                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = SurfaceTitaniumBorder
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("App Footprint", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        TextButton(
                                            onClick = onRefreshStorageAnalysis,
                                            enabled = !isStorageAnalyzing,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, tint = ZeroXAccentSoft, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Rescan", color = ZeroXAccentSoft, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }

                                    SpecRow("Internal Cache", DeviceDiagnosticsEngine.formatBytes(storage.appInternalCacheBytes))
                                    SpecRow("External Cache", DeviceDiagnosticsEngine.formatBytes(storage.appExternalCacheBytes))
                                    SpecRow("Database & Files", DeviceDiagnosticsEngine.formatBytes(storage.appFilesBytes))

                                    HorizontalDivider(color = SurfaceTitaniumBorder)

                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Total", style = MaterialTheme.typography.labelLarge, color = ZeroXAccentSoft)
                                        Text(storage.totalAppFootprintFormatted, style = TelemetryMonoStyle.copy(fontSize = 13.sp), color = ZeroXAccentSoft)
                                    }

                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                onClearAppCache()
                                                Toast.makeText(context, "App cache cleared", Toast.LENGTH_SHORT).show()
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.18f)),
                                            border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.45f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = NeonRed, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Clear Cache", color = NeonRed, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                try {
                                                    context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                                                } catch (_: Exception) {
                                                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Text("System Storage", color = ZeroXAccentSoft, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }

                                if (storage.largestAccessibleFiles.isNotEmpty()) {
                                    SectionLabel(text = "Largest Files", accentColor = ZeroXAccentBright)
                                    storage.largestAccessibleFiles.forEach { file ->
                                        GameBoostSurfaceCard(
                                            containerColor = SurfaceTitaniumElevated,
                                            borderColor = SurfaceTitaniumBorder,
                                            contentPadding = PaddingValues(12.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(file.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(file.directoryCategory, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                                }
                                                Text(file.sizeFormatted, style = TelemetryMonoStyle.copy(fontSize = 12.sp), color = ZeroXAccentSoft)
                                            }
                                        }
                                    }
                                }

                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitaniumElevated,
                                    borderColor = NeonGreen.copy(alpha = 0.25f),
                                    contentPadding = PaddingValues(12.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                        Icon(Icons.Default.Info, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = storage.cleanupGuidance,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        } else {
                            GameBoostSurfaceCard(
                                containerColor = SurfaceTitanium,
                                borderColor = SurfaceTitaniumBorder
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Storage, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(28.dp))
                                    Text("App Storage Analyzer", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text(
                                        "Scans ZeroX Boost's app cache and sandbox files on demand.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    PrimaryGradientButton(
                                        text = "Scan Storage",
                                        icon = Icons.Default.Search,
                                        onClick = onRefreshStorageAnalysis
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // TAB 2: TOUCHSCREEN TEST LAB
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            SectionLabel(text = "Touch Canvas", accentColor = ZeroXAccentBright)

                            TouchTestCanvas(
                                edgeState = edgeResponseState,
                                onRecordSwipe = onRecordSwipe,
                                onRecordEdgeHit = onRecordEdgeHit
                            )

                            GameBoostSurfaceCard(
                                containerColor = SurfaceTitanium,
                                borderColor = SurfaceTitaniumBorder
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Edge Check", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    TextButton(onClick = onResetEdgeTests, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text("Reset", color = ZeroXAccentSoft, style = MaterialTheme.typography.labelMedium)
                                    }
                                }

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    EdgeStatusBadge(modifier = Modifier.weight(1f), label = "Left", passed = edgeResponseState.leftEdgeHit)
                                    EdgeStatusBadge(modifier = Modifier.weight(1f), label = "Right", passed = edgeResponseState.rightEdgeHit)
                                    EdgeStatusBadge(modifier = Modifier.weight(1f), label = "Top", passed = edgeResponseState.topEdgeHit)
                                    EdgeStatusBadge(modifier = Modifier.weight(1f), label = "Bottom", passed = edgeResponseState.bottomEdgeHit)
                                }

                                Text(
                                    text = if (edgeResponseState.allEdgesTested)
                                        "All 4 edges verified."
                                    else
                                        "Touch all four highlighted edges on the pad above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (edgeResponseState.allEdgesTested) NeonGreen else TextSecondary
                                )
                            }

                            if (lastSwipeResult != null) {
                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = ZeroXAccentBright.copy(alpha = 0.35f)
                                ) {
                                    Text("Last Swipe", style = MaterialTheme.typography.titleSmall, color = ZeroXAccentSoft)
                                    SpecRow("Distance", "${lastSwipeResult.distancePx.toInt()} px")
                                    SpecRow("Duration", "${lastSwipeResult.durationMs} ms")
                                    SpecRow("Velocity", "${lastSwipeResult.velocityPxPerSec.toInt()} px/sec")
                                    SpecRow("Event", if (lastSwipeResult.wasInterrupted) "Interrupted" else "Clean")
                                }
                            }
                        }
                    }
                }

                3 -> {
                    // TAB 3: DISPLAY & BATTERY ANALYZER
                    item {
                        val display = displayData
                        val battery = batteryData

                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (display != null) {
                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = SurfaceTitaniumBorder
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.DisplaySettings, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(20.dp))
                                            Text("Display", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        }
                                        StatusPillBadge(text = "${display.currentRefreshRateHz.toInt()} Hz", color = NeonGreen, showDot = false)
                                    }

                                    SpecRow("Resolution", display.resolutionPx)
                                    SpecRow("Layout Size", display.resolutionDp)
                                    SpecRow("Density", "${display.densityDpi} DPI (${display.densityCategory})")
                                    SpecRow("HDR / Gamut", display.hdrTypes)

                                    HorizontalDivider(color = SurfaceTitaniumBorder)

                                    Text("Refresh Modes", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        display.supportedModes.take(4).forEach { mode ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = SurfaceTitaniumElevated,
                                                border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text("${mode.refreshRateHz.toInt()} Hz", style = TelemetryMonoStyle.copy(fontSize = 13.sp), color = ZeroXAccentSoft)
                                                    Text("${mode.widthPx}p", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showDisplayNote = !showDisplayNote },
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Panel Note", style = MaterialTheme.typography.labelSmall, color = ZeroXAccentSoft)
                                        Icon(
                                            imageVector = if (showDisplayNote) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = ZeroXAccentSoft,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = showDisplayNote) {
                                        Text(
                                            text = display.educationalNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            } else {
                                GameBoostLoadingSkeleton(itemCount = 2)
                            }

                            if (battery != null) {
                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = SurfaceTitaniumBorder
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.BatteryChargingFull, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(20.dp))
                                            Text("Battery", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        }
                                        StatusPillBadge(text = "${battery.levelPercent}%", color = NeonGreen, showDot = false)
                                    }

                                    SpecRow("Power", "${battery.status} (${battery.powerSource})")
                                    val hasTemp = battery.temperatureC > 0f
                                    SpecRow("Temperature", if (hasTemp) "${battery.temperatureC}°C" else "N/A")
                                    SpecRow("Voltage", if (battery.voltageVolts != null) "${battery.voltageVolts} V" else "N/A")
                                    SpecRow("Current", if (battery.currentMilliAmperes != null) "${battery.currentMilliAmperes} mA" else "N/A")
                                    SpecRow("Health", battery.healthCategory)

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showBatteryNote = !showBatteryNote },
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Sensor Note", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                        Icon(
                                            imageVector = if (showBatteryNote) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = showBatteryNote) {
                                        Text(text = battery.healthDisclaimer, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                    }
                                }
                            }
                        }
                    }
                }

                4 -> {
                    // TAB 4: SYSTEM COMPATIBILITY & EXPORTABLE REPORT
                    item {
                        val system = systemData
                        val report = diagnosticReport

                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (system != null) {
                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = SurfaceTitaniumBorder
                                ) {
                                    Text("Platform", style = MaterialTheme.typography.titleSmall, color = TextPrimary)

                                    SpecRow("Android", "Android ${system.androidVersion} (API ${system.sdkInt})")
                                    SpecRow("Security Patch", system.securityPatch)
                                    SpecRow("Thermal API", if (system.thermalStatusApiAvailable) "Supported" else "Unsupported")
                                    SpecRow("Headroom API", if (system.thermalHeadroomApiAvailable) "Supported" else "Unsupported")
                                    SpecRow("Overlay", if (system.overlayPermissionGranted) "Granted" else "Not Granted")

                                    if (!system.overlayPermissionGranted) {
                                        PrimaryGradientButton(
                                            text = "Grant Overlay",
                                            onClick = {
                                                try {
                                                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                                                } catch (_: Exception) {
                                                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                                }
                                            }
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showSystemNotes = !showSystemNotes },
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Platform Notes", style = MaterialTheme.typography.labelSmall, color = ZeroXAccentSoft)
                                        Icon(
                                            imageVector = if (showSystemNotes) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = ZeroXAccentSoft,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = showSystemNotes) {
                                        Text(system.sandboxExplanations, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                }
                            } else {
                                GameBoostLoadingSkeleton(itemCount = 2)
                            }

                            if (report != null) {
                                GameBoostSurfaceCard(
                                    containerColor = SurfaceTitanium,
                                    borderColor = ZeroXAccentBright.copy(alpha = 0.35f)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Summary Report", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            IconButton(
                                                onClick = {
                                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    clipboard.setPrimaryClip(ClipData.newPlainText("ZeroX Boost Report", report.exportableText))
                                                    Toast.makeText(context, "Report copied to clipboard", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = ZeroXAccentSoft)
                                            }
                                            IconButton(
                                                onClick = {
                                                    val sendIntent = Intent().apply {
                                                        action = Intent.ACTION_SEND
                                                        putExtra(Intent.EXTRA_TEXT, report.exportableText)
                                                        type = "text/plain"
                                                    }
                                                    try {
                                                        context.startActivity(Intent.createChooser(sendIntent, "Share Diagnostic Report"))
                                                    } catch (_: Exception) {
                                                        Toast.makeText(context, "No app available to share this report", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Default.Share, contentDescription = "Share", tint = ZeroXAccentSoft)
                                            }
                                        }
                                    }

                                    Text(report.storageSummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    Text(report.displaySummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    Text(report.batterySummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    Text(report.thermalSummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)

                                    HorizontalDivider(color = SurfaceTitaniumBorder)

                                    Text("Recommended Actions", style = MaterialTheme.typography.labelMedium, color = NeonGreen)
                                    report.recommendedActions.forEach { act ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("•", color = ZeroXAccentBright)
                                            Text(act, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
            if (shouldShowScanBanner) {
                ZeroXAdBannerDock(
                    visibilityContext = scanVisibility,
                    adManager = adManager,
                    testTagName = "device_diagnostics_ad_banner_slot"
                )
            }
        }
    }
}

@Composable
fun EdgeStatusBadge(modifier: Modifier = Modifier, label: String, passed: Boolean) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (passed) NeonGreen.copy(alpha = 0.14f) else SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, if (passed) NeonGreen.copy(alpha = 0.45f) else SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (passed) Icons.Default.CheckCircle else Icons.Default.Cancel,
                contentDescription = null,
                tint = if (passed) NeonGreen else TextMuted,
                modifier = Modifier.size(16.dp)
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (passed) NeonGreen else TextSecondary, fontWeight = FontWeight.Bold)
        }
    }
}

internal fun detectEdgesHit(
    position: Offset,
    canvasWidth: Float,
    canvasHeight: Float,
    edgeThresholdPx: Float
): List<String> {
    if (canvasWidth <= 0f || canvasHeight <= 0f || edgeThresholdPx <= 0f) return emptyList()
    val hits = mutableListOf<String>()
    if (position.x <= edgeThresholdPx) hits.add("left")
    if (position.x >= canvasWidth - edgeThresholdPx) hits.add("right")
    if (position.y <= edgeThresholdPx) hits.add("top")
    if (position.y >= canvasHeight - edgeThresholdPx) hits.add("bottom")
    return hits
}

@Composable
fun TouchTestCanvas(
    edgeState: EdgeResponseState,
    onRecordSwipe: (SwipeMetricResult) -> Unit,
    onRecordEdgeHit: (String) -> Unit
) {
    var touchPositions by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var swipeStartTime by remember { mutableLongStateOf(0L) }
    var totalSwipeDist by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(SurfaceTitanium)
            .border(
                1.5.dp,
                if (edgeState.allEdgesTested) NeonGreen else SurfaceTitaniumBorderBright,
                RoundedCornerShape(18.dp)
            )
            .pointerInput(Unit) {
                val edgeThreshold = 24.dp.toPx()
                detectDragGestures(
                    onDragStart = { offset ->
                        swipeStartTime = System.currentTimeMillis()
                        totalSwipeDist = 0f
                        touchPositions = listOf(offset)

                        detectEdgesHit(
                            position = offset,
                            canvasWidth = size.width.toFloat(),
                            canvasHeight = size.height.toFloat(),
                            edgeThresholdPx = edgeThreshold
                        ).forEach(onRecordEdgeHit)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        touchPositions = listOf(change.position)
                        totalSwipeDist += hypot(dragAmount.x, dragAmount.y)

                        detectEdgesHit(
                            position = change.position,
                            canvasWidth = size.width.toFloat(),
                            canvasHeight = size.height.toFloat(),
                            edgeThresholdPx = edgeThreshold
                        ).forEach(onRecordEdgeHit)
                    },
                    onDragEnd = {
                        val duration = (System.currentTimeMillis() - swipeStartTime).coerceAtLeast(1L)
                        val velocity = (totalSwipeDist / (duration.toFloat() / 1000f))
                        onRecordSwipe(
                            SwipeMetricResult(
                                distancePx = totalSwipeDist,
                                durationMs = duration,
                                velocityPxPerSec = velocity,
                                wasInterrupted = false
                            )
                        )
                        touchPositions = emptyList()
                    },
                    onDragCancel = {
                        val duration = (System.currentTimeMillis() - swipeStartTime).coerceAtLeast(1L)
                        onRecordSwipe(
                            SwipeMetricResult(
                                distancePx = totalSwipeDist,
                                durationMs = duration,
                                velocityPxPerSec = 0f,
                                wasInterrupted = true
                            )
                        )
                        touchPositions = emptyList()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val edgeThickness = 24.dp.toPx()

            drawRect(
                color = if (edgeState.leftEdgeHit) NeonGreen.copy(alpha = 0.35f) else ZeroXAccentBright.copy(alpha = 0.16f),
                topLeft = Offset(0f, 0f),
                size = androidx.compose.ui.geometry.Size(edgeThickness, h)
            )
            drawRect(
                color = if (edgeState.rightEdgeHit) NeonGreen.copy(alpha = 0.35f) else ZeroXAccentBright.copy(alpha = 0.16f),
                topLeft = Offset(w - edgeThickness, 0f),
                size = androidx.compose.ui.geometry.Size(edgeThickness, h)
            )
            drawRect(
                color = if (edgeState.topEdgeHit) NeonGreen.copy(alpha = 0.35f) else ZeroXAccentBright.copy(alpha = 0.16f),
                topLeft = Offset(0f, 0f),
                size = androidx.compose.ui.geometry.Size(w, edgeThickness)
            )
            drawRect(
                color = if (edgeState.bottomEdgeHit) NeonGreen.copy(alpha = 0.35f) else ZeroXAccentBright.copy(alpha = 0.16f),
                topLeft = Offset(0f, h - edgeThickness),
                size = androidx.compose.ui.geometry.Size(w, edgeThickness)
            )

            val gridStep = 40.dp.toPx()
            var x = gridStep
            while (x < w) {
                drawLine(color = SurfaceTitaniumBorder.copy(alpha = 0.45f), start = Offset(x, 0f), end = Offset(x, h), strokeWidth = 1f)
                x += gridStep
            }
            var y = gridStep
            while (y < h) {
                drawLine(color = SurfaceTitaniumBorder.copy(alpha = 0.45f), start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f)
                y += gridStep
            }

            touchPositions.forEach { pos ->
                drawCircle(color = ZeroXAccentBright.copy(alpha = 0.35f), radius = 48.dp.toPx(), center = pos)
                drawCircle(color = ZeroXAccentBright, radius = 24.dp.toPx(), center = pos, style = Stroke(width = 3.dp.toPx()))
                drawCircle(color = Color.White, radius = 6.dp.toPx(), center = pos)
                drawLine(color = ZeroXAccentBright, start = Offset(pos.x - 32.dp.toPx(), pos.y), end = Offset(pos.x + 32.dp.toPx(), pos.y), strokeWidth = 1.5f)
                drawLine(color = ZeroXAccentBright, start = Offset(pos.x, pos.y - 32.dp.toPx()), end = Offset(pos.x, pos.y + 32.dp.toPx()), strokeWidth = 1.5f)
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = GlassSteel.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text(
                        text = if (touchPositions.isNotEmpty())
                            "X: ${touchPositions[0].x.toInt()} px | Y: ${touchPositions[0].y.toInt()} px"
                        else
                            "Touch or drag across canvas to test",
                        style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                        color = ZeroXAccentSoft
                    )
                    Text(
                        text = "Edges Registered: ${listOf(edgeState.leftEdgeHit, edgeState.rightEdgeHit, edgeState.topEdgeHit, edgeState.bottomEdgeHit).count { it }}/4",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (edgeState.allEdgesTested) NeonGreen else TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun DiagnosticResultCard(item: DiagnosticItem) {
    val (color, icon) = when (item.status) {
        DiagnosticStatus.GOOD -> NeonGreen to Icons.Default.CheckCircle
        DiagnosticStatus.WARNING -> NeonOrange to Icons.Default.Warning
        DiagnosticStatus.CRITICAL -> NeonRed to Icons.Default.Error
    }

    GameBoostSurfaceCard(
        containerColor = SurfaceTitanium,
        borderColor = color.copy(alpha = 0.35f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = color.copy(alpha = 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(text = item.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(text = item.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
