package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.*
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.hypot
import kotlin.random.Random

import androidx.compose.ui.platform.LocalDensity
import kotlin.math.PI
import kotlin.math.sin

data class TargetNode(
    val id: Int,
    val initialX: Float,
    val initialY: Float,
    val radius: Float,
    val spawnTime: Long,
    val movementPattern: String,
    val baseRadius: Float = radius,
    val vx: Float = 0f,
    val vy: Float = 0f
)

@Composable
fun AimIntelligenceScreen(
    savedProfiles: List<SensitivityProfile>,
    trainingHistory: List<AimTrainingSessionStats>,
    calibrationHistory: List<RotationCalibrationAttempt>,
    onSaveProfile: (SensitivityProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onDuplicateProfile: (SensitivityProfile) -> Unit,
    onSaveCalibration: (RotationCalibrationAttempt) -> Unit,
    onSaveTrainingSession: (AimTrainingSessionStats) -> Unit,
    smartAimControlState: SmartAimControlState = SmartAimControlState(),
    gyroscopeState: GyroscopeTelemetry = GyroscopeTelemetry(),
    deviceSpecs: AimDeviceSpecs? = null,
    onMasterSwitchChanged: (Boolean) -> Unit = {},
    onModeSelected: (AimOptimizationMode) -> Unit = {},
    onGameSelected: (String) -> Unit = {},
    onApplyPreset: (String, AimOptimizationMode) -> Unit = { _, _ -> },
    onCalibrateGyro: () -> Unit = {},
    onSelectSavedProfile: (SensitivityProfile) -> Unit = {},
    onExportProfilesJson: () -> String = { "[]" },
    onImportProfilesJson: (String) -> Int = { 0 },
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    isBenchmarking: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    initialTab: Int = 0,
    onBackClick: (() -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, 5)) }
    LaunchedEffect(initialTab) {
        selectedTab = initialTab.coerceIn(0, 5)
    }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportedText by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var importInputText by remember { mutableStateOf("") }

    if (onBackClick != null) {
        BackHandler { onBackClick() }
    }

    GameBoostAppBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("aim_intelligence_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GameBoostScreenHeader(
                    title = "Aim Lab",
                    subtitle = "Sensitivity presets, calculator & rotation guides",
                    icon = Icons.Default.GpsFixed,
                    iconTint = ZeroXAccentBright,
                    onBackClick = onBackClick,
                    backButtonTestTag = "aim_back_button"
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_AIM,
                    title = "Dial In Your Aim",
                    message = "Test presets for your favorite shooters and fine-tune gyro or ADS comfort cleanly without altering game files.",
                    accentColor = ZeroXAccentBright
                )
            }

            // Styled Sub-Tabs (2 compact rows inside SurfaceTitanium card)
            item {
                GameBoostSurfaceCard(
                    containerColor = SurfaceTitanium,
                    borderColor = SurfaceTitaniumBorder,
                    contentPadding = PaddingValues(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AimTabPill("Presets", selectedTab == 0, ZeroXAccentBright, { selectedTab = 0 }, Modifier.weight(1f))
                        AimTabPill("Calculator", selectedTab == 1, ZeroXAccentBright, { selectedTab = 1 }, Modifier.weight(1f))
                        AimTabPill("Rotation", selectedTab == 2, ZeroXAccentBright, { selectedTab = 2 }, Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AimTabPill("Aim Lab", selectedTab == 3, ZeroXAccentBright, { selectedTab = 3 }, Modifier.weight(1f))
                        AimTabPill("Analytics", selectedTab == 4, ZeroXAccentBright, { selectedTab = 4 }, Modifier.weight(1f))
                        AimTabPill("HUD Guide", selectedTab == 5, ZeroXAccentBright, { selectedTab = 5 }, Modifier.weight(1f))
                    }
                }
            }

            item {
                when (selectedTab) {
                    0 -> SmartAimControlCenterSection(
                        controlState = smartAimControlState,
                        gyroState = gyroscopeState,
                        deviceSpecs = deviceSpecs,
                        savedProfiles = savedProfiles,
                        onMasterSwitchChanged = onMasterSwitchChanged,
                        onModeSelected = onModeSelected,
                        onGameSelected = onGameSelected,
                        onApplyPreset = onApplyPreset,
                        onCalibrateGyro = onCalibrateGyro,
                        onSelectProfile = onSelectSavedProfile,
                        onExportProfiles = {
                            exportedText = onExportProfilesJson()
                            showExportDialog = true
                        },
                        onImportProfiles = {
                            importInputText = ""
                            showImportDialog = true
                        }
                    )
                    1 -> SensitivityCalculatorSection(savedProfiles, onSaveProfile, onDeleteProfile, onDuplicateProfile)
                    2 -> RotationCalibrationSection(calibrationHistory, onSaveCalibration)
                    3 -> AimTrainerMiniGameSection(
                        isPremium = isPremium,
                        isAutopilotActive = isAutopilotActive,
                        isBenchmarking = isBenchmarking,
                        thermalSeverity = thermalSeverity,
                        adManager = adManager,
                        onSaveSession = onSaveTrainingSession
                    )
                    4 -> AccuracyAnalyticsSection(history = trainingHistory)
                    5 -> HudAdvisorSection()
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = SurfaceTitaniumElevated,
            title = { Text("Export Sensitivity Profiles", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Copy this JSON backup to share or restore your saved sensitivity profiles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = exportedText,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        textStyle = TelemetryMonoStyle.copy(color = TextPrimary, fontSize = 10.5.sp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(exportedText))
                        android.widget.Toast.makeText(context, "Profiles JSON copied to clipboard", android.widget.Toast.LENGTH_SHORT).show()
                        showExportDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Copy JSON", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showExportDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Close", color = TextSecondary)
                }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = SurfaceTitaniumElevated,
            title = { Text("Import Sensitivity Profiles", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste exported ZeroX Boost profile JSON below to save & apply.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = importInputText,
                        onValueChange = { importInputText = it },
                        placeholder = { Text("[{\"profileName\":\"My Profile\", ...}]", color = TextMuted, fontSize = 10.5.sp) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        textStyle = TelemetryMonoStyle.copy(color = TextPrimary, fontSize = 10.5.sp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val count = onImportProfilesJson(importInputText)
                        if (count > 0) {
                            android.widget.Toast.makeText(context, "Imported $count profile(s)", android.widget.Toast.LENGTH_SHORT).show()
                            showImportDialog = false
                        } else {
                            android.widget.Toast.makeText(context, "Invalid JSON profile format", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Import", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showImportDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun AimTabPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.20f) else SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, if (selected) accent.copy(alpha = 0.60f) else SurfaceTitaniumBorder)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) ZeroXAccentSoft else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SensitivityCalculatorSection(
    savedProfiles: List<SensitivityProfile>,
    onSaveProfile: (SensitivityProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onDuplicateProfile: (SensitivityProfile) -> Unit
) {
    var selectedGame by remember { mutableStateOf("BGMI / PUBG Mobile") }
    var selectedStyle by remember { mutableStateOf("Balanced") }
    var selectedDpi by remember { mutableStateOf(400) }
    var profileName by remember { mutableStateOf("Custom Pro Profile") }
    var showSavedProfiles by remember { mutableStateOf(false) }
    var showRationale by remember { mutableStateOf(false) }

    val games = listOf("BGMI / PUBG Mobile", "Free Fire MAX", "Call of Duty: Mobile")
    val styles = listOf(
        "Low Sensitivity / Arm Swipes" to "Low (Arm)",
        "Balanced" to "Balanced",
        "High Sensitivity / Thumb Swipes" to "High (Thumb)"
    )
    val dpiTiers = listOf(320, 400, 480, 560)

    val currentProfile = remember(selectedGame, selectedStyle, selectedDpi) {
        AimIntelligenceRepository.calculateSensitivity(selectedGame, selectedStyle, selectedDpi)
    }

    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Sensitivity Calculator", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            TextButton(onClick = { showSavedProfiles = !showSavedProfiles }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    text = if (showSavedProfiles) "Calculator" else "Saved (${savedProfiles.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = ZeroXAccentSoft
                )
            }
        }

        if (showSavedProfiles) {
            SectionLabel(text = "Saved Sensitivity Profiles", accentColor = ZeroXAccentBright)
            if (savedProfiles.isEmpty()) {
                GameBoostEmptyState(
                    icon = Icons.Default.Tune,
                    title = "No saved sensitivity profiles",
                    description = "Save your calculated sensitivity baseline to access it quickly.",
                    accentColor = ZeroXAccentBright
                )
            } else {
                savedProfiles.forEach { profile ->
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
                            Text(text = profile.profileName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                IconButton(onClick = { onDuplicateProfile(profile) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", tint = ZeroXAccentSoft, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteProfile(profile.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = NeonRed, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Text(text = "${profile.gameName} • ${profile.sensitivityStyle} • ${profile.dpiTier} DPI", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Gen: ${profile.general}", style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = ZeroXAccentSoft)
                            Text(text = "RedDot: ${profile.redDot}", style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = NeonGreen)
                            Text(text = "2x: ${profile.scope2x}", style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = MetallicSilver)
                            Text(text = "4x: ${profile.scope4x}", style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = NeonOrange)
                        }
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Game", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    games.forEach { game ->
                        val shortGameLabel = when (game) {
                            "BGMI / PUBG Mobile" -> "BGMI / PUBG"
                            "Free Fire MAX" -> "Free Fire"
                            "Call of Duty: Mobile" -> "COD Mobile"
                            else -> game
                        }
                        FilterChip(
                            selected = selectedGame == game,
                            onClick = { selectedGame = game },
                            label = { Text(shortGameLabel, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ZeroXAccent.copy(alpha = 0.2f), selectedLabelColor = ZeroXAccentSoft),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Aim Style", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    styles.forEach { (styleKey, styleLabel) ->
                        FilterChip(
                            selected = selectedStyle == styleKey,
                            onClick = { selectedStyle = styleKey },
                            label = { Text(styleLabel, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ZeroXAccent.copy(alpha = 0.2f), selectedLabelColor = ZeroXAccentSoft),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Screen DPI", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dpiTiers.forEach { dpi ->
                        FilterChip(
                            selected = selectedDpi == dpi,
                            onClick = { selectedDpi = dpi },
                            label = { Text("$dpi DPI", fontSize = 10.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonGreen.copy(alpha = 0.2f), selectedLabelColor = NeonGreen),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(color = SurfaceTitaniumBorder)

            Text(text = "Scopes", style = MaterialTheme.typography.titleSmall, color = ZeroXAccentSoft)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SensBox("General", "${currentProfile.general}", Modifier.weight(1f))
                SensBox("Red Dot", "${currentProfile.redDot}", Modifier.weight(1f))
                SensBox("2x Scope", "${currentProfile.scope2x}", Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SensBox("4x Scope", "${currentProfile.scope4x}", Modifier.weight(1f))
                SensBox("Sniper 8x", "${currentProfile.sniper}", Modifier.weight(1f))
                SensBox("Free Look", "${currentProfile.freeLook}", Modifier.weight(1f))
            }

            OutlinedTextField(
                value = profileName,
                onValueChange = { profileName = it },
                label = { Text("Profile Name", color = TextMuted, fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ZeroXAccentBright, unfocusedBorderColor = SurfaceTitaniumBorder),
                singleLine = true
            )

            PrimaryGradientButton(
                text = "Save Profile",
                icon = Icons.Default.Save,
                onClick = {
                    onSaveProfile(currentProfile.copy(profileName = profileName.ifBlank { "Custom Profile" }))
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showRationale = !showRationale },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Calculation Notes", style = MaterialTheme.typography.labelMedium, color = ZeroXAccentSoft)
                Icon(
                    imageVector = if (showRationale) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = ZeroXAccentSoft,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = showRationale) {
                Text(
                    text = "${currentProfile.mathematicalRationale}\n\nTest sensitivity in your in-game training room.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun SensBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(text = value, style = TelemetryMonoStyle.copy(fontSize = 16.sp), color = ZeroXAccentSoft)
        }
    }
}

internal fun evaluateRotationCalibrationSwipe(
    distancePx: Float,
    netDxPx: Float,
    durationMs: Long,
    density: Float,
    timestamp: Long = System.currentTimeMillis()
): RotationCalibrationAttempt? {
    val safeDensity = density.coerceAtLeast(1f)
    val safeDurationMs = durationMs.coerceAtLeast(1L)
    val distanceDp = distancePx / safeDensity
    // Require at least 10dp physical swipe so high-DPI and low-DPI screens reject jitter identically
    if (distanceDp < 10f) return null

    val speedPxPerSec = (distancePx / safeDurationMs) * 1000f
    val speedDpPerSec = (distanceDp / safeDurationMs) * 1000f
    val consistency = ((kotlin.math.abs(netDxPx) / distancePx.coerceAtLeast(1f)) * 100f)
        .coerceIn(10f, 100f)

    // Calibrated in density-independent dp/s (equivalent to 400 / 900 / 1500 px/s on 2.5x xxhdpi screens)
    val style = when {
        speedDpPerSec < 160f -> "Slow Precision Sweep"
        speedDpPerSec < 360f -> "Balanced Rotation"
        speedDpPerSec < 600f -> "Fast Swipe"
        else -> "Very Fast Flick"
    }

    val genSens = when {
        speedDpPerSec < 160f -> 95
        speedDpPerSec < 360f -> 75
        speedDpPerSec < 600f -> 55
        else -> 40
    }

    return RotationCalibrationAttempt(
        id = "cal_$timestamp",
        timestamp = timestamp,
        swipeDistancePx = distancePx,
        durationMs = safeDurationMs,
        avgSpeedPxPerSec = speedPxPerSec,
        consistencyScore = consistency,
        recommendedStyle = style,
        recommendedGeneralSensitivity = genSens,
        advice = "Measured ${distanceDp.toInt()} dp (${distancePx.toInt()} px) swipe (${speedDpPerSec.toInt()} dp/s • ${speedPxPerSec.toInt()} px/s over ${safeDurationMs}ms). Path straightness: ${consistency.toInt()}%. Recommended general sensitivity: $genSens."
    )
}

@Composable
fun RotationCalibrationSection(
    calibrationHistory: List<RotationCalibrationAttempt>,
    onSaveCalibration: (RotationCalibrationAttempt) -> Unit
) {
    val density = LocalDensity.current.density
    var isRecording by remember { mutableStateOf(false) }
    var startTime by remember { mutableStateOf(0L) }
    var lastAttempt by remember { mutableStateOf<RotationCalibrationAttempt?>(null) }
    var showHistory by remember { mutableStateOf(false) }

    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Rotation Calibration", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            TextButton(onClick = { showHistory = !showHistory }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    text = if (showHistory) "Calibrate" else "History (${calibrationHistory.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = NeonGreen
                )
            }
        }

        if (showHistory) {
            SectionLabel(text = "History", accentColor = NeonGreen)
            if (calibrationHistory.isEmpty()) {
                GameBoostEmptyState(
                    icon = Icons.Default.Swipe,
                    title = "No attempts yet",
                    description = "Swipe on the calibration pad to log flick speed.",
                    accentColor = NeonGreen
                )
            } else {
                calibrationHistory.forEach { att ->
                    GameBoostSurfaceCard(
                        containerColor = SurfaceTitaniumElevated,
                        borderColor = SurfaceTitaniumBorder,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = att.recommendedStyle, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(text = "${att.avgSpeedPxPerSec.toInt()} px/s", style = TelemetryMonoStyle.copy(fontSize = 12.5.sp), color = ZeroXAccentSoft)
                        }
                        Text(
                            text = "${att.durationMs}ms · Consistency ${att.consistencyScore.toInt()}% · Gen ${att.recommendedGeneralSensitivity}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        } else {
            Text(
                text = "Swipe horizontally at your natural aim speed.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            var trackedDistancePx by remember { mutableStateOf(0f) }
            var trackedNetDx by remember { mutableStateOf(0f) }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(185.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .pointerInput(density) {
                        detectDragGestures(
                            onDragStart = {
                                startTime = System.currentTimeMillis()
                                trackedDistancePx = 0f
                                trackedNetDx = 0f
                                isRecording = true
                            },
                            onDragEnd = {
                                if (isRecording) {
                                    val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                                    val attempt = evaluateRotationCalibrationSwipe(
                                        distancePx = trackedDistancePx,
                                        netDxPx = trackedNetDx,
                                        durationMs = duration,
                                        density = density
                                    )
                                    if (attempt != null) {
                                        lastAttempt = attempt
                                        onSaveCalibration(attempt)
                                    }
                                    isRecording = false
                                }
                            },
                            onDragCancel = { isRecording = false },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                trackedDistancePx += hypot(dragAmount.x, dragAmount.y)
                                trackedNetDx += dragAmount.x
                            }
                        )
                    },
                shape = RoundedCornerShape(14.dp),
                color = SurfaceTitaniumElevated,
                border = BorderStroke(1.5.dp, if (isRecording) NeonGreen else SurfaceTitaniumBorderBright)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Gesture else Icons.Default.Swipe,
                        contentDescription = null,
                        tint = if (isRecording) NeonGreen else ZeroXAccentBright,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isRecording) "Recording..." else "Swipe Horizontally",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isRecording) NeonGreen else TextPrimary
                    )
                }
            }

            lastAttempt?.let { res ->
                HorizontalDivider(color = SurfaceTitaniumBorder)
                Text(text = "Result", style = MaterialTheme.typography.titleSmall, color = NeonGreen)
                SpecRow("Style", res.recommendedStyle)
                SpecRow("Velocity", "${res.avgSpeedPxPerSec.toInt()} px/s (${res.durationMs}ms)")
                SpecRow("Consistency", "${res.consistencyScore.toInt()}%")
                SpecRow("Suggested Sens", "${res.recommendedGeneralSensitivity}")
            }
        }
    }
}

@Composable
fun AimTrainerMiniGameSection(
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    isBenchmarking: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    onSaveSession: (AimTrainingSessionStats) -> Unit
) {
    var isPlaying by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }
    var targetsHit by remember { mutableStateOf(0) }
    var targetsSpawned by remember { mutableStateOf(0) }
    var missCount by remember { mutableStateOf(0) }
    var currentStreak by remember { mutableStateOf(0) }
    var bestStreak by remember { mutableStateOf(0) }
    var durationSec by remember { mutableStateOf(30) }
    var timeLeft by remember { mutableStateOf(30) }
    var difficulty by remember { mutableStateOf("Medium") }
    var targetSize by remember { mutableStateOf("Medium") }
    var targetMovement by remember { mutableStateOf("Moving (Drift)") }

    val reactionTimes = remember { mutableStateListOf<Long>() }
    var currentTarget by remember { mutableStateOf<TargetNode?>(null) }
    var sessionFinished by remember { mutableStateOf(false) }
    var lastAccuracy by remember { mutableStateOf(0f) }
    var lastAvgReaction by remember { mutableStateOf(0) }

    val aimVisibility = AdVisibilityContext(
        location = AdScreenLocation.AIM_TRAINER,
        isGamingSessionActive = isBenchmarking || isAutopilotActive || isPlaying,
        isAutopilotSessionActive = isAutopilotActive,
        isBenchmarking = isBenchmarking,
        isAimTrainingActive = isPlaying,
        thermalSeverity = resolveAdThermalSeverity(
            overallSeverity = thermalSeverity,
            isHeavyWorkloadActive = isBenchmarking || isAutopilotActive || isPlaying
        )
    )

    val density = LocalDensity.current
    val baseRadiusPx = remember(targetSize, density) {
        val radiusDp = when (targetSize) {
            "Small" -> 14.dp
            "Large" -> 30.dp
            else -> 22.dp
        }
        with(density) { radiusDp.toPx() }
    }
    var arenaWidthPx by remember { mutableStateOf(0f) }
    var arenaHeightPx by remember { mutableStateOf(0f) }

    fun spawnTarget(nextId: Int): TargetNode {
        val margin = baseRadiusPx * 1.6f
        val safeW = if (arenaWidthPx > margin * 2f) arenaWidthPx else (margin * 4f + 360f)
        val safeH = if (arenaHeightPx > margin * 2f) arenaHeightPx else (margin * 4f + 260f)
        val usableW = (safeW - margin * 2f).coerceAtLeast(80f)
        val usableH = (safeH - margin * 2f).coerceAtLeast(80f)
        val speedFactor = when (difficulty) {
            "Expert" -> 3.6f
            "Hard" -> 2.7f
            "Medium" -> 1.9f
            else -> 1.2f
        } * density.density
        val angle = Random.nextFloat() * (2f * PI.toFloat())
        val vx = if (targetMovement == "Moving (Drift)") kotlin.math.cos(angle) * speedFactor else 0f
        val vy = if (targetMovement == "Moving (Drift)") kotlin.math.sin(angle) * speedFactor else 0f
        return TargetNode(
            id = nextId,
            initialX = margin + Random.nextFloat() * usableW,
            initialY = margin + Random.nextFloat() * usableH,
            radius = baseRadiusPx,
            spawnTime = System.currentTimeMillis(),
            movementPattern = targetMovement,
            baseRadius = baseRadiusPx,
            vx = vx,
            vy = vy
        )
    }

    LaunchedEffect(isPlaying, timeLeft) {
        if (isPlaying && timeLeft > 0) {
            delay(1000L)
            timeLeft--
            if (timeLeft == 0) {
                isPlaying = false
                sessionFinished = true
                val totalAttempts = (targetsHit + missCount).coerceAtLeast(1)
                lastAccuracy = if (targetsHit + missCount > 0) {
                    (targetsHit.toFloat() / totalAttempts.toFloat()) * 100f
                } else 0f
                lastAvgReaction = if (reactionTimes.isNotEmpty()) reactionTimes.average().toInt() else 0

                onSaveSession(
                    AimTrainingSessionStats(
                        id = "train_${System.currentTimeMillis()}",
                        timestamp = System.currentTimeMillis(),
                        durationSeconds = durationSec,
                        difficulty = difficulty,
                        targetSize = targetSize,
                        targetMovement = targetMovement,
                        targetsSpawned = targetsSpawned,
                        targetsHit = targetsHit,
                        accuracyPercent = lastAccuracy,
                        avgReactionTimeMs = lastAvgReaction,
                        bestStreak = bestStreak,
                        missCount = missCount,
                        score = score
                    )
                )
            }
        }
    }

    // Reposition initial target cleanly once actual Canvas bounds are measured, and drive Drift / Pulsing motion
    LaunchedEffect(isPlaying, targetMovement, difficulty, arenaWidthPx, arenaHeightPx) {
        if (!isPlaying || arenaWidthPx <= 0f || arenaHeightPx <= 0f) return@LaunchedEffect
        val existing = currentTarget
        val margin = baseRadiusPx * 1.6f
        if (existing == null || existing.initialX > arenaWidthPx - margin || existing.initialY > arenaHeightPx - margin) {
            currentTarget = spawnTarget(existing?.id ?: 1)
        }
        if (targetMovement == "Stationary") return@LaunchedEffect
        val pulseFreq = when (difficulty) {
            "Expert" -> 6.5f
            "Hard" -> 5.0f
            "Medium" -> 3.6f
            else -> 2.4f
        }
        while (isPlaying) {
            delay(16L)
            val node = currentTarget ?: continue
            val currentMargin = node.baseRadius * 1.6f
            val maxX = (arenaWidthPx - currentMargin).coerceAtLeast(currentMargin)
            val maxY = (arenaHeightPx - currentMargin).coerceAtLeast(currentMargin)
            when (node.movementPattern) {
                "Moving (Drift)" -> {
                    var nextX = node.initialX + node.vx
                    var nextY = node.initialY + node.vy
                    var nextVx = node.vx
                    var nextVy = node.vy
                    if (nextX <= currentMargin) {
                        nextX = currentMargin
                        nextVx = kotlin.math.abs(nextVx)
                    } else if (nextX >= maxX) {
                        nextX = maxX
                        nextVx = -kotlin.math.abs(nextVx)
                    }
                    if (nextY <= currentMargin) {
                        nextY = currentMargin
                        nextVy = kotlin.math.abs(nextVy)
                    } else if (nextY >= maxY) {
                        nextY = maxY
                        nextVy = -kotlin.math.abs(nextVy)
                    }
                    currentTarget = node.copy(initialX = nextX, initialY = nextY, vx = nextVx, vy = nextVy)
                }
                "Pulsing" -> {
                    val elapsedSec = (System.currentTimeMillis() - node.spawnTime) / 1000f
                    val scale = 0.92f + 0.28f * sin(elapsedSec * pulseFreq)
                    currentTarget = node.copy(radius = (node.baseRadius * scale).coerceAtLeast(node.baseRadius * 0.62f))
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AdMobAdaptiveBannerSlot(
            visibilityContext = aimVisibility,
            adManager = adManager,
            testTagName = "aim_trainer_ad_banner_slot"
        )

        GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Precision Aim Trainer", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                StatusPillBadge(
                    text = if (isPlaying) "TIME: ${timeLeft}s" else "READY",
                    color = if (isPlaying) AmberWarning else ZeroXAccentBright,
                    showDot = isPlaying
                )
            }

            if (!isPlaying && !sessionFinished) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Difficulty", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Easy", "Medium", "Hard", "Expert").forEach { diff ->
                            FilterChip(
                                selected = difficulty == diff,
                                onClick = { difficulty = diff },
                                label = { Text(diff, fontSize = 10.5.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ZeroXAccent.copy(alpha = 0.2f), selectedLabelColor = ZeroXAccentSoft),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Text(text = "Target", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Small", "Medium", "Large").forEach { sz ->
                            FilterChip(
                                selected = targetSize == sz,
                                onClick = { targetSize = sz },
                                label = { Text(sz, fontSize = 10.5.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonGreen.copy(alpha = 0.2f), selectedLabelColor = NeonGreen),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Stationary", "Moving (Drift)", "Pulsing").forEach { mv ->
                            FilterChip(
                                selected = targetMovement == mv,
                                onClick = { targetMovement = mv },
                                label = { Text(mv, fontSize = 10.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MetallicSilver.copy(alpha = 0.2f), selectedLabelColor = MetallicSilver),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Text(text = "Duration", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(15, 30, 60).forEach { sec ->
                            FilterChip(
                                selected = durationSec == sec,
                                onClick = { durationSec = sec; timeLeft = sec },
                                label = { Text("${sec}s", style = TelemetryMonoStyle.copy(fontSize = 11.sp)) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ZeroXAccent.copy(alpha = 0.2f), selectedLabelColor = ZeroXAccentSoft),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            score = 0
                            targetsHit = 0
                            targetsSpawned = 1
                            missCount = 0
                            currentStreak = 0
                            bestStreak = 0
                            timeLeft = durationSec
                            reactionTimes.clear()
                            sessionFinished = false
                            isPlaying = true
                            currentTarget = spawnTarget(1)
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Aim Training (${durationSec}s)", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (isPlaying) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Score: $score", style = TelemetryMonoStyle.copy(fontSize = 13.sp), color = ZeroXAccentSoft)
                    Text(text = "Streak: $currentStreak (Best $bestStreak)", style = TelemetryMonoStyle.copy(fontSize = 13.sp), color = NeonGreen)
                    Text(text = "Misses: $missCount", style = TelemetryMonoStyle.copy(fontSize = 13.sp), color = NeonOrange)
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = GlassSteel,
                    border = BorderStroke(1.5.dp, ZeroXAccentBright.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .onSizeChanged {
                            arenaWidthPx = it.width.toFloat()
                            arenaHeightPx = it.height.toFloat()
                        }
                        .pointerInput(difficulty, targetSize, targetMovement) {
                            detectTapGestures { offset ->
                                val target = currentTarget
                                if (target != null) {
                                    val distance = hypot(offset.x - target.initialX, offset.y - target.initialY)
                                    if (distance <= target.radius * 1.5f) {
                                        targetsHit++
                                        currentStreak++
                                        if (currentStreak > bestStreak) bestStreak = currentStreak
                                        score += when (difficulty) {
                                            "Expert" -> 200
                                            "Hard" -> 150
                                            "Medium" -> 100
                                            else -> 50
                                        }
                                        val reaction = System.currentTimeMillis() - target.spawnTime
                                        reactionTimes.add(reaction)

                                        targetsSpawned++
                                        currentTarget = spawnTarget(targetsSpawned)
                                    } else {
                                        missCount++
                                        currentStreak = 0
                                    }
                                }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        currentTarget?.let { t ->
                            drawCircle(color = NeonRed.copy(alpha = 0.25f), radius = t.radius * 1.5f, center = Offset(t.initialX, t.initialY))
                            drawCircle(color = NeonRed, radius = t.radius, center = Offset(t.initialX, t.initialY))
                            drawCircle(color = Color.White, radius = t.radius * 0.35f, center = Offset(t.initialX, t.initialY))
                        }
                    }
                }
            } else if (sessionFinished) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(44.dp))
                    Text(text = "Training Session Summary", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

                    SpecRow("Final Score", "$score")
                    SpecRow("Accuracy", "${String.format(Locale.US, "%.1f", lastAccuracy)}%")
                    SpecRow("Avg Reaction Time", if (targetsHit > 0 && lastAvgReaction > 0) "$lastAvgReaction ms" else "N/A (0 hits)")
                    SpecRow("Best Streak", "$bestStreak hits")
                    SpecRow("Targets Hit / Missed", "$targetsHit / $missCount")

                    PrimaryGradientButton(
                        text = "Train Again",
                        icon = Icons.Default.Refresh,
                        onClick = { sessionFinished = false }
                    )
                }
            }
        }
    }
}

@Composable
fun AccuracyAnalyticsSection(history: List<AimTrainingSessionStats>) {
    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Text(text = "Training History", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

        if (history.isEmpty()) {
            GameBoostEmptyState(
                icon = Icons.Default.GpsFixed,
                title = "No training sessions recorded yet",
                description = "Play a round in the Aim Lab tab to log accuracy, streak, and reaction time metrics.",
                accentColor = ZeroXAccentBright
            )
        } else {
            history.forEach { session ->
                GameBoostSurfaceCard(
                    containerColor = SurfaceTitaniumElevated,
                    borderColor = SurfaceTitaniumBorder,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${session.difficulty} • ${session.targetSize} (${session.targetMovement})",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(text = "Score: ${session.score}", style = TelemetryMonoStyle.copy(fontSize = 12.5.sp), color = ZeroXAccentSoft)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "Accuracy: ${String.format(Locale.US, "%.1f", session.accuracyPercent)}%", style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = NeonGreen)
                        Text(
                            text = if (session.targetsHit > 0 && session.avgReactionTimeMs > 0) "Reaction: ${session.avgReactionTimeMs}ms" else "Reaction: N/A",
                            style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                            color = MetallicSilver
                        )
                        Text(text = "Streak: ${session.bestStreak}", style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = NeonGreen)
                    }
                }
            }
        }
    }
}

@Composable
fun HudAdvisorSection() {
    val adviceList = remember { AimIntelligenceRepository.getHudAdviceList() }
    var expandedIdx by remember { mutableStateOf<Int?>(null) }

    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Text(text = "HUD Guide", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Text(
            text = "Tap a card for layout rationale.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )

        adviceList.forEachIndexed { idx, advice ->
            val expanded = expandedIdx == idx
            GameBoostSurfaceCard(
                containerColor = SurfaceTitaniumElevated,
                borderColor = if (expanded) ZeroXAccentBright.copy(alpha = 0.45f) else SurfaceTitaniumBorder,
                contentPadding = PaddingValues(12.dp),
                modifier = Modifier.clickable { expandedIdx = if (expanded) null else idx }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = advice.title, style = MaterialTheme.typography.titleSmall, color = ZeroXAccentSoft, modifier = Modifier.weight(1f))
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(text = advice.recommendation, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                AnimatedVisibility(visible = expanded) {
                    Text(text = advice.technicalRationale, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
    }
}
