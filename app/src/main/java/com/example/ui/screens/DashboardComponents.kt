package com.example.ui.screens

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.*
import com.example.ui.components.GameBoostSurfaceCard
import com.example.ui.components.PrimaryGradientButton
import com.example.ui.components.SectionLabel
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.TacticalProgressBar
import com.example.ui.components.TelemetryArcGauge
import com.example.ui.components.ZeroXButtonTone
import com.example.ui.components.ZeroXShadedButton
import com.example.ui.components.rememberReducedMotionEnabled
import com.example.ui.theme.*

/**
 * Selectable gaming profile cards (Stability, Balanced, Battery) with smooth selection state,
 * distinct icons, and honest thermal/pacing descriptions without false FPS promises.
 */
@Composable
fun PerformanceProfileSelectorCards(
    selectedProfile: ProfileType,
    onSelectProfile: (ProfileType) -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()

    data class ProfileCardMeta(
        val type: ProfileType,
        val title: String,
        val description: String,
        val icon: ImageVector,
        val accent: Color
    )

    val profiles = remember {
        listOf(
            ProfileCardMeta(
                type = ProfileType.SMOOTHNESS_FOCUS,
                title = "Stability",
                description = "Steady pace",
                icon = Icons.Default.VerifiedUser,
                accent = ZeroXAccentBright
            ),
            ProfileCardMeta(
                type = ProfileType.BALANCED,
                title = "Balanced",
                description = "Adaptive mix",
                icon = Icons.Default.Tune,
                accent = MetallicSilver
            ),
            ProfileCardMeta(
                type = ProfileType.BATTERY_FRIENDLY,
                title = "Battery",
                description = "Cool & light",
                icon = Icons.Default.BatteryChargingFull,
                accent = NeonGreen
            )
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        profiles.forEach { item ->
            val isSelected = item.type == selectedProfile
            val interactionSource = remember { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()

            val scale by animateFloatAsState(
                targetValue = if (isPressed && !reducedMotion) 0.965f else 1f,
                animationSpec = spring(stiffness = 600f),
                label = "profile_card_scale"
            )

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isSelected) Color(0xFF0A0F1A) else Color(0xFF080C15))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = item.accent),
                        onClick = { onSelectProfile(item.type) }
                    )
                    .semantics(mergeDescendants = true) {}
                    .testTag("dashboard_profile_${item.type.name.lowercase()}"),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                border = BorderStroke(if (isSelected) 1.dp else 0.8.dp, if (isSelected) item.accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        item.accent.copy(alpha = 0.24f),
                                        Color(0xFF141B2B)
                                    )
                                )
                            } else {
                                Brush.verticalGradient(
                                    colors = listOf(Color(0xFF161D2D), Color(0xFF0E1320))
                                )
                            }
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                if (isSelected) {
                                    Brush.horizontalGradient(
                                        listOf(Color.Transparent, item.accent.copy(alpha = 0.85f), Color.Transparent)
                                    )
                                } else {
                                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                }
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.title,
                                tint = if (isSelected) item.accent else MetallicSilverMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                color = if (isSelected) TextPrimary else MetallicSilverMuted,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = item.accent,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Text(
                            text = item.description,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = if (isSelected) item.accent.copy(alpha = 0.94f) else TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Premium Device Health Intelligence card surfacing ZeroXSmartIntelligenceEngine's honest
 * 0-100 readiness score, measured vs estimated indicators, and expandable factor breakdown.
 */
@Composable
fun DashboardDeviceHealthCard(
    report: DeviceHealthReport?,
    stats: DeviceStats,
    networkStats: NetworkStats,
    modifier: Modifier = Modifier
) {
    val resolvedReport = remember(report, stats, networkStats) {
        report ?: ZeroXSmartIntelligenceEngine.evaluateCondition(
            stats = stats,
            netStats = networkStats,
            batterySamples = emptyList()
        )
    }
    var factorsExpanded by remember { mutableStateOf(false) }

    val tierColor = when (resolvedReport.conditionTier) {
        DeviceConditionTier.OPTIMAL -> NeonGreen
        DeviceConditionTier.GOOD -> MetallicSilver
        DeviceConditionTier.CAUTION -> NeonOrange
        DeviceConditionTier.CONSTRAINED -> ZeroXAccentBright
    }

    val measuredCount = remember(resolvedReport.factors) {
        resolvedReport.factors.count { it.measurementKind == MeasurementKind.MEASURED }
    }
    val estimatedCount = remember(resolvedReport.factors) {
        resolvedReport.factors.count { it.measurementKind == MeasurementKind.ESTIMATED }
    }

    GameBoostSurfaceCard(
        modifier = modifier.testTag("dashboard_health_score_card"),
        containerColor = SurfaceTitanium,
        borderColor = SurfaceTitaniumBorderBright.copy(alpha = 0.78f),
        hudCornerAccent = ZeroXAccentBright,
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(13.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { factorsExpanded = !factorsExpanded },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryArcGauge(
                progress = (resolvedReport.score / 100f).coerceIn(0.03f, 1f),
                accentColor = tierColor,
                strokeWidth = 5.dp,
                modifier = Modifier.size(64.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${resolvedReport.score}",
                        style = TelemetryMonoStyle.copy(fontSize = 18.sp, lineHeight = 20.sp),
                        color = TextPrimary,
                        modifier = Modifier.testTag("dashboard_health_score_value")
                    )
                    Text(
                        text = "/100",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                        color = MetallicSilverMuted
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DEVICE HEALTH",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp),
                        color = MetallicSilver,
                        fontWeight = FontWeight.Bold
                    )
                    StatusPillBadge(
                        text = resolvedReport.conditionTier.label.uppercase(),
                        color = tierColor,
                        showDot = true
                    )
                }

                Text(
                    text = resolvedReport.summaryHeadline,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$measuredCount live · $estimatedCount est.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = TextMuted
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (factorsExpanded) "Hide" else "Breakdown",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = ZeroXAccentSoft,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = if (factorsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle health factors",
                            tint = ZeroXAccentSoft,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = factorsExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HorizontalDivider(color = SurfaceTitaniumBorder)
                resolvedReport.factors.forEach { factor ->
                    val factorColor = when {
                        factor.measurementKind == MeasurementKind.UNAVAILABLE -> MetallicSilverMuted
                        factor.isHealthy -> NeonGreen
                        factor.penaltyPoints >= 12 -> ZeroXAccentBright
                        else -> NeonOrange
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = factor.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MetallicSilver,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = factor.measurementKind.badgeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                    color = TextMuted
                                )
                            }
                            Text(
                                text = factor.statusText,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${factor.earnedPoints}/${factor.maxPoints}",
                            style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                            color = factorColor
                        )
                    }
                }
                Text(
                    text = resolvedReport.scoreDisclaimer,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = TextMuted
                )
            }
        }
    }
}

/**
 * Prominent Dashboard Quick Boost deck backed directly by QuickBoostEngine.
 */
@Composable
fun DashboardQuickBoostCard(
    quickBoostState: QuickBoostUiState,
    onApplyQuickBoost: (enableDnd: Boolean, reduceBrightness: Boolean, lockAutoRotate: Boolean) -> Unit,
    onRestoreQuickBoost: () -> Unit,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    var enableDnd by remember(quickBoostState.canAccessDnd) { mutableStateOf(quickBoostState.canAccessDnd) }
    var reduceBrightness by remember(quickBoostState.canWriteSettings) { mutableStateOf(quickBoostState.canWriteSettings) }
    var lockAutoRotate by remember(quickBoostState.canWriteSettings) { mutableStateOf(quickBoostState.isAutoRotateLocked) }

    val isActive = quickBoostState.hasActiveReversibleChanges
    val accent = if (isActive) NeonGreen else ZeroXAccentBright

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_quick_boost_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.85f),
                    SurfaceTitaniumBorderBright,
                    MetallicSilverBorder.copy(alpha = 0.55f)
                )
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.12f, 0f),
                            radius = size.width * 0.65f
                        ),
                        radius = size.width * 0.65f,
                        center = Offset(size.width * 0.12f, 0f)
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(accent, MetallicSilver.copy(alpha = 0.6f), Color.Transparent)
                        ),
                        start = Offset(12.dp.toPx(), 1.dp.toPx()),
                        end = Offset(size.width * 0.88f, 1.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = accent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = "Quick Boost",
                                    tint = accent,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "QUICK BOOST",
                                    style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.7.sp),
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                StatusPillBadge(
                                    text = if (isActive) "ACTIVE" else if (quickBoostState.hasAnySupportedAction) "READY" else "SETUP",
                                    color = accent,
                                    showDot = true
                                )
                            }
                            val conciseSubtitle = when {
                                !quickBoostState.hasAnySupportedAction -> "Permissions needed for system toggles"
                                isActive -> "Temporary session settings active"
                                !quickBoostState.noUsefulActionReason.isNullOrBlank() -> "Selected settings already active"
                                else -> "DND, Brightness & Rotation Lock"
                            }
                            Text(
                                text = conciseSubtitle,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Compact Condition & Control Chips
                if (quickBoostState.actionResults.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickBoostState.actionResults.forEach { item ->
                            val selected = when (item.id) {
                                "dnd" -> enableDnd
                                "brightness" -> reduceBrightness
                                "auto_rotate" -> lockAutoRotate
                                else -> false
                            }
                            val shortTitle = when (item.id) {
                                "dnd" -> "DND"
                                "brightness" -> "Bright 35%"
                                "auto_rotate" -> "Rot Lock"
                                else -> item.title
                            }
                            val chipTint = when {
                                !item.isSupported -> TextMuted
                                item.outcome == QuickBoostOutcome.APPLIED -> NeonGreen
                                selected -> ZeroXAccentBright
                                else -> MetallicSilverMuted
                            }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = item.isSupported) {
                                        when (item.id) {
                                            "dnd" -> enableDnd = !enableDnd
                                            "brightness" -> reduceBrightness = !reduceBrightness
                                            "auto_rotate" -> lockAutoRotate = !lockAutoRotate
                                        }
                                    },
                                shape = RoundedCornerShape(10.dp),
                                color = if (item.isSupported && selected) chipTint.copy(alpha = 0.14f) else GlassSteel,
                                border = BorderStroke(
                                    1.dp,
                                    if (item.isSupported && selected) chipTint.copy(alpha = 0.65f) else SurfaceTitaniumBorder
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Text(
                                        text = shortTitle,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (item.isSupported) TextPrimary else TextMuted,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (!item.isSupported) "Locked" else item.outcome.badgeLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                        color = chipTint,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Action Buttons
                if (quickBoostState.hasAnySupportedAction) {
                    val anySelected = enableDnd || reduceBrightness || lockAutoRotate
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PrimaryGradientButton(
                            text = if (isActive) "Re-Apply Boost" else "Quick Boost",
                            icon = Icons.Default.Bolt,
                            enabled = anySelected,
                            onClick = { onApplyQuickBoost(enableDnd, reduceBrightness, lockAutoRotate) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_quick_boost_apply_button")
                        )
                        if (isActive) {
                            ZeroXShadedButton(
                                text = "Restore",
                                icon = Icons.Default.Restore,
                                tone = ZeroXButtonTone.STEEL_DARK,
                                fullWidth = false,
                                minHeight = 48.dp,
                                bevelDepth = 3.dp,
                                cornerRadius = 13.dp,
                                horizontalPadding = 14.dp,
                                fontSize = 12.5.sp,
                                onClick = onRestoreQuickBoost,
                                modifier = Modifier.testTag("dashboard_quick_boost_restore_button")
                            )
                        }
                    }
                } else {
                    ZeroXShadedButton(
                        text = "Grant Boost Access",
                        icon = Icons.Default.Security,
                        tone = ZeroXButtonTone.CYAN_PULSE,
                        minHeight = 48.dp,
                        bevelDepth = 3.dp,
                        cornerRadius = 13.dp,
                        fontSize = 13.sp,
                        onClick = onOpenPermissions,
                        modifier = Modifier.testTag("dashboard_quick_boost_grant_button")
                    )
                }
            }
        }
    }
}

/**
 * Tactical three-tile quick navigation & status strip: Library, Tools, and Thermal status.
 */
@Composable
fun DashboardSummaryRow(
    installedGamesCount: Int,
    savedGamesCount: Int,
    toolsCount: Int,
    protectionStatus: GamingProtectionStatus,
    batteryTempC: Float,
    onOpenGameLibrary: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSmartGaming: () -> Unit
) {
    var alertsExpanded by remember { mutableStateOf(false) }

    val thermalTint = when (protectionStatus.overallSeverity) {
        ProtectionSeverity.CRITICAL -> NeonRed
        ProtectionSeverity.WARNING -> NeonOrange
        ProtectionSeverity.ADVISORY -> MetallicSilver
        ProtectionSeverity.SAFE -> NeonGreen
    }
    val thermalShortStatus = when (protectionStatus.overallSeverity) {
        ProtectionSeverity.CRITICAL -> "Throttling"
        ProtectionSeverity.WARNING -> "Warm"
        ProtectionSeverity.ADVISORY -> "Advisory"
        ProtectionSeverity.SAFE -> "Normal"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryBentoTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_summary_library"),
                title = "Library",
                value = if (installedGamesCount > 0) "$installedGamesCount Ready" else "$savedGamesCount Saved",
                icon = Icons.Default.SportsEsports,
                accentColor = MetallicSilver,
                onClick = onOpenGameLibrary
            )

            SummaryBentoTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_summary_tools"),
                title = "Tools",
                value = "$toolsCount Ready",
                icon = Icons.Default.Build,
                accentColor = ZeroXAccentBright,
                onClick = onOpenTools
            )

            SummaryBentoTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_protection_card"),
                title = "Thermal",
                value = thermalShortStatus,
                icon = if (protectionStatus.overallSeverity == ProtectionSeverity.SAFE) {
                    Icons.Default.VerifiedUser
                } else {
                    Icons.Default.HealthAndSafety
                },
                accentColor = thermalTint,
                borderAccent = if (protectionStatus.overallSeverity == ProtectionSeverity.SAFE) {
                    SurfaceTitaniumBorder
                } else {
                    thermalTint.copy(alpha = 0.45f)
                },
                onClick = {
                    if (protectionStatus.alerts.isNotEmpty()) alertsExpanded = !alertsExpanded
                    else onOpenSmartGaming()
                }
            )
        }

        AnimatedVisibility(visible = alertsExpanded && protectionStatus.alerts.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceTitanium,
                border = BorderStroke(1.dp, thermalTint.copy(alpha = 0.40f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = protectionStatus.headline,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusPillBadge(text = thermalShortStatus, color = thermalTint)
                    }
                    protectionStatus.alerts.forEach { alert ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(alert.title, color = thermalTint, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text(alert.recommendation, color = TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(
                        onClick = onOpenSmartGaming,
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Autopilot", color = ZeroXAccentSoft, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryBentoTile(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    borderAccent: Color = SurfaceTitaniumBorder,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(13.dp),
        color = SurfaceTitanium,
        border = BorderStroke(
            1.dp,
            if (borderAccent == DarkSurfaceBorder || borderAccent == SurfaceTitaniumBorder) {
                SurfaceTitaniumBorderBright.copy(alpha = 0.72f)
            } else {
                borderAccent
            }
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.85f), Color.Transparent)
                        )
                    )
            )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = title.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.5.sp),
                    color = MetallicSilverMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        }
    }
}

/**
 * Cockpit-style radial telemetry dial card with consistent sizing, animated arc ring,
 * tabular numeric readout, and micro-bar.
 */
@Composable
fun VisualGaugeCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    progress: Float
) {
    Surface(
        modifier = modifier
            .heightIn(min = 60.dp)
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(14.dp),
        color = SurfaceTitanium,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    SurfaceTitaniumBorderBright.copy(alpha = 0.85f),
                    SurfaceTitaniumBorder.copy(alpha = 0.72f)
                )
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(TitaniumSheen, Color.Transparent)
                    )
                )
                .background(
                    Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.10f), Color.Transparent)
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryArcGauge(
                    progress = progress,
                    accentColor = accentColor,
                    strokeWidth = 3.2.dp,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                letterSpacing = 0.25.sp
                            ),
                            color = MetallicSilverMuted,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = value,
                            style = TelemetryMonoStyle.copy(fontSize = 13.sp, lineHeight = 15.sp),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TacticalProgressBar(
                        progress = progress,
                        accentColor = accentColor,
                        height = 2.8.dp
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 11.5.sp),
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Expandable Device Telemetry & Bottleneck Advisor card with clear status indicator and Inspect action.
 */
@Composable
fun DashboardDeviceTelemetryCard(
    stats: DeviceStats,
    bottleneckAnalysis: BottleneckAnalysis?,
    activeRecommendations: List<AdvisorRecommendation>,
    onInspectClick: () -> Unit,
    onDismissRecommendation: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val statusTint = if (bottleneckAnalysis != null) {
        Color(bottleneckAnalysis.primaryBottleneck.badgeColorHex)
    } else if (stats.powerManagerThermalStatusCode >= 2) {
        NeonRed
    } else if (stats.powerManagerThermalStatusCode == 1) {
        NeonOrange
    } else {
        NeonGreen
    }

    val statusLabel = when (bottleneckAnalysis?.primaryBottleneck) {
        BottleneckType.THERMAL_THROTTLE -> "THROTTLE"
        BottleneckType.ELEVATED_BATTERY_TEMP -> "WARM"
        BottleneckType.MEMORY_PRESSURE -> "RAM HIGH"
        BottleneckType.NETWORK_JITTER -> "JITTER"
        BottleneckType.STORAGE_CONSTRAINED -> "STORAGE"
        BottleneckType.OPTIMAL -> "OPTIMAL"
        null -> when {
            stats.powerManagerThermalStatusCode >= 2 -> "THROTTLING"
            stats.powerManagerThermalStatusCode == 1 -> "WARM"
            else -> "NOMINAL"
        }
    }

    GameBoostSurfaceCard(
        modifier = Modifier.testTag("dashboard_telemetry_advisor_card"),
        containerColor = SurfaceTitanium,
        borderColor = SurfaceTitaniumBorderBright.copy(alpha = 0.72f),
        cornerRadius = 15.dp,
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded },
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
                    color = statusTint.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusTint.copy(alpha = 0.38f)),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Analytics,
                            contentDescription = "Device Telemetry",
                            tint = statusTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = bottleneckAnalysis?.primaryBottleneck?.title ?: "Device Telemetry",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusPillBadge(text = statusLabel, color = statusTint, showDot = true)
                    }
                    Text(
                        text = "${stats.deviceModel.ifBlank { "Android" }} · ${stats.totalMemoryGb} GB RAM · ${if (stats.displayRefreshRate > 0f) "${stats.displayRefreshRate.toInt()}Hz" else "Display"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onInspectClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dashboard_telemetry_inspect_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Inspect", color = ZeroXAccentSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse Telemetry" else "Expand Telemetry",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded || activeRecommendations.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (expanded) {
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryMicroBadge(
                            label = "CPU / SoC",
                            value = stats.cpuModel.ifBlank { "SoC" },
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMicroBadge(
                            label = "Thermal API",
                            value = stats.powerManagerThermalStatus,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                activeRecommendations.take(2).forEach { rec ->
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = rec.title,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rec.suggestedAction,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onDismissRecommendation(rec.id) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Dismiss tip",
                                tint = TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryMicroBadge(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = TextMuted)
            Text(value, style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Game Showcase carousel cards with prominent app artwork, refresh-rate badge, favorite state, and launch trigger.
 */
@Composable
fun DashboardInstalledGamesRow(
    installedGames: List<GameProfile>,
    latestSession: BenchmarkSessionReport?,
    context: Context,
    onLaunchGame: (GameProfile) -> Unit,
    onNavigateToGamingSpace: () -> Unit,
    onNavigateToReports: () -> Unit
) {
    val libraryGames = remember(installedGames) {
        installedGames
            .filter { it.isInLibrary }
            .sortedWith(compareByDescending<GameProfile> { it.isInstalled }.thenByDescending { it.isFavorite })
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(
            text = "Gaming Library",
            accentColor = ZeroXAccentBright,
            trailingAction = {
                TextButton(
                    onClick = onNavigateToGamingSpace,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dashboard_see_all_games_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "See All",
                        color = ZeroXAccentSoft,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "See all games",
                        tint = ZeroXAccentSoft,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        )

        if (libraryGames.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_games_empty_state"),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceTitanium,
                border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.72f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                            color = ZeroXAccent.copy(alpha = 0.16f),
                            border = BorderStroke(0.8.dp, ZeroXAccentBright.copy(alpha = 0.40f)),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.SportsEsports,
                                    contentDescription = "No games",
                                    tint = ZeroXAccentBright,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = "No games in library",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onNavigateToGamingSpace,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Add Games",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
                modifier = Modifier.testTag("dashboard_installed_games_row")
            ) {
                items(libraryGames, key = { it.id }) { game ->
                    val appIcon: ImageBitmap? = remember(game.packageName) {
                        GameSpaceManager.getAppIcon(context, game.packageName)
                    }
                    Surface(
                        modifier = Modifier
                            .width(156.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = game.isInstalled) { onLaunchGame(game) }
                            .testTag("dashboard_game_card_${game.id}"),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceTitanium,
                        border = BorderStroke(
                            1.dp,
                            if (game.isFavorite) ZeroXAccentBright.copy(alpha = 0.62f) else SurfaceTitaniumBorderBright.copy(alpha = 0.72f)
                        )
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Image(
                                painter = painterResource(id = R.drawable.img_steel_weave),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .matchParentSize()
                                    .alpha(0.22f)
                            )
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Surface(
                                        modifier = Modifier.size(46.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        color = SurfaceTitaniumElevated,
                                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.75f))
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (appIcon != null) {
                                                Image(
                                                    bitmap = appIcon,
                                                    contentDescription = game.name,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(RoundedCornerShape(12.dp))
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Default.SportsEsports,
                                                    contentDescription = game.name,
                                                    tint = MetallicSilver,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                    }
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (game.isFavorite) {
                                            Icon(
                                                imageVector = Icons.Default.Favorite,
                                                contentDescription = "Favorite",
                                                tint = AmberWarning,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = GlassSteel.copy(alpha = 0.90f),
                                            border = BorderStroke(0.8.dp, SurfaceTitaniumBorderBright)
                                        ) {
                                            Text(
                                                text = if (game.fpsLock > 0) "${game.fpsLock} Target" else "Auto",
                                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                                color = MetallicSilver,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = game.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = game.performanceMode.displayName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = { onLaunchGame(game) },
                                    enabled = game.isInstalled,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ZeroXAccent,
                                        disabledContainerColor = SurfaceTitaniumVariant
                                    ),
                                    border = BorderStroke(
                                        0.9.dp,
                                        if (game.isInstalled) ZeroXAccentSoft.copy(alpha = 0.55f) else SurfaceTitaniumBorder
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .then(
                                            if (game.id == libraryGames.firstOrNull()?.id) {
                                                Modifier.testTag("dashboard_quick_launch_button")
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Play ${game.name}",
                                        tint = if (game.isInstalled) Color.White else TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (game.isInstalled) "Play" else "Missing",
                                        color = if (game.isInstalled) Color.White else TextMuted,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontSize = 12.sp,
                                            letterSpacing = 0.2.sp
                                        ),
                                        fontWeight = FontWeight.Bold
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

/**
 * Compact CPU & Thermal Hardware Telemetry card with metallic silver and crimson accents.
 * Separates CPU Frequency, CPU Headroom, CPU Utilization, and Thermal State into distinct sections,
 * with honest MeasurementKind badges and explicit explanations for restricted/unsupported readings.
 */
@Composable
fun DashboardCpuHardwareTelemetryCard(
    stats: DeviceStats,
    cpuTelemetry: CpuTelemetrySnapshot,
    onOpenDeviceIq: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showAllClusters by remember { mutableStateOf(false) }

    val thermal = cpuTelemetry.thermalSection
    val freq = cpuTelemetry.frequencySection
    val headroom = cpuTelemetry.headroomSection
    val utilization = cpuTelemetry.utilizationSection

    val logicalCores = cpuTelemetry.logicalCoreCount.takeIf { it > 0 } ?: stats.cpuCores
    val onlineCores = cpuTelemetry.onlineCoreCount.takeIf { it > 0 } ?: logicalCores

    val thermalAccent = when {
        !thermal.isThermalStatusSupported -> MetallicSilverMuted
        thermal.statusCode >= 2 -> ZeroXAccentBright
        thermal.statusCode == 1 -> NeonOrange
        else -> NeonGreen
    }
    val thermalBadgeText = when {
        !thermal.isThermalStatusSupported -> "N/A"
        thermal.statusCode >= 2 -> "THROTTLE"
        thermal.statusCode == 1 -> "WARM"
        else -> "NOMINAL"
    }

    GameBoostSurfaceCard(
        modifier = modifier.testTag("dashboard_cpu_hardware_card"),
        containerColor = SurfaceTitanium,
        borderColor = MetallicSilverBorder.copy(alpha = 0.72f),
        hudCornerAccent = ZeroXAccentBright,
        cornerRadius = 15.dp,
        contentPadding = PaddingValues(0.dp)
    ) {
        // Metallic silver & crimson top trim bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            MetallicSilver.copy(alpha = 0.85f),
                            ZeroXAccentBright,
                            ZeroXAccentDeep,
                            MetallicSilverMuted.copy(alpha = 0.65f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ZeroXAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MetallicSilver.copy(alpha = 0.48f)),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.DeveloperBoard,
                                contentDescription = "CPU and Thermal Hardware",
                                tint = ZeroXAccentBright,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "CPU & Thermal",
                            style = MaterialTheme.typography.titleSmall,
                            color = MetallicSilver,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${cpuTelemetry.socModel.ifBlank { stats.cpuModel }} · $onlineCores/$logicalCores cores",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onOpenDeviceIq != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ZeroXAccent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenDeviceIq)
                                .testTag("dashboard_open_device_iq_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Memory,
                                    contentDescription = "Open Device IQ",
                                    tint = ZeroXAccentBright,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Device IQ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    StatusPillBadge(
                        text = thermalBadgeText,
                        color = thermalAccent,
                        showDot = thermal.isThermalStatusSupported
                    )
                }
            }

            // 1. CPU FREQUENCY SECTION
            CpuTelemetrySubPanel(
                title = "CPU Frequency",
                measurementKind = freq.measurementKind,
                accentColor = ZeroXAccentBright,
                icon = Icons.Default.Speed,
                modifier = Modifier.testTag("cpu_section_frequency")
            ) {
                Text(
                    text = freq.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (freq.measurementKind == MeasurementKind.MEASURED) TextPrimary else TextSecondary,
                    fontWeight = FontWeight.Medium
                )
                if (freq.clusters.isNotEmpty()) {
                    val visibleClusters = if (showAllClusters || freq.clusters.size <= 3) {
                        freq.clusters
                    } else {
                        freq.clusters.take(2)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        visibleClusters.forEach { cluster ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = cluster.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MetallicSilverMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = cluster.statusNote,
                                    style = TelemetryMonoStyle.copy(fontSize = 10.5.sp),
                                    color = when {
                                        cluster.currentFreqMhz != null -> MetallicSilver
                                        !cluster.isOnline -> NeonOrange
                                        else -> TextMuted
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (freq.clusters.size > 3) {
                        TextButton(
                            onClick = { showAllClusters = !showAllClusters },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cpu_clusters_expand_button")
                        ) {
                            Text(
                                text = if (showAllClusters) "Show fewer clusters" else "Show all ${freq.clusters.size} clusters",
                                color = ZeroXAccentSoft,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else if (!freq.restrictionReason.isNullOrBlank()) {
                    Text(
                        text = freq.restrictionReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // 2. CPU HEADROOM SECTION (Android 16+ ADPF)
            CpuTelemetrySubPanel(
                title = "CPU Headroom",
                measurementKind = headroom.measurementKind,
                accentColor = MetallicSilver,
                icon = Icons.Default.Tune,
                modifier = Modifier.testTag("cpu_section_headroom")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = headroom.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (headroom.headroomPercent != null) TextPrimary else TextSecondary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (headroom.headroomPercent != null) {
                        Text(
                            text = "${headroom.headroomPercent.toInt()}%",
                            style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                            color = MetallicSilver
                        )
                    }
                }
                if (headroom.headroomPercent != null) {
                    TacticalProgressBar(
                        progress = (headroom.headroomPercent / 100f).coerceIn(0f, 1f),
                        accentColor = ZeroXAccentBright,
                        height = 3.dp
                    )
                } else if (!headroom.unavailableReason.isNullOrBlank()) {
                    Text(
                        text = headroom.unavailableReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // 3. CPU UTILIZATION SECTION (Separate from Frequency & Headroom)
            CpuTelemetrySubPanel(
                title = "CPU Utilization",
                measurementKind = utilization.measurementKind,
                accentColor = ZeroXAccentSoft,
                icon = Icons.Default.Analytics,
                modifier = Modifier.testTag("cpu_section_utilization")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = utilization.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (utilization.systemUsagePercent != null) TextPrimary else TextSecondary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (utilization.systemUsagePercent != null) {
                        Text(
                            text = "${utilization.systemUsagePercent}%",
                            style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                            color = ZeroXAccentBright
                        )
                    }
                }
                if (!utilization.restrictionReason.isNullOrBlank()) {
                    Text(
                        text = utilization.restrictionReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // 4. THERMAL STATUS & HEADROOM SECTION (PowerManager reuse, no duplicate polling)
            CpuTelemetrySubPanel(
                title = "Thermal State",
                measurementKind = thermal.measurementKind,
                accentColor = thermalAccent,
                icon = Icons.Default.Thermostat,
                modifier = Modifier.testTag("cpu_section_thermal")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = thermal.statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (thermal.isThermalStatusSupported) TextPrimary else TextSecondary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val batteryText = if (thermal.batteryTempC > 0f) {
                        "${thermal.batteryTempC}°C"
                    } else {
                        "N/A"
                    }
                    Text(
                        text = batteryText,
                        style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                        color = if (thermal.batteryTempC >= 39.5f) ZeroXAccentBright else MetallicSilver
                    )
                }
                val headroomText = if (thermal.isThermalHeadroomSupported && thermal.thermalHeadroom >= 0f) {
                    "Headroom ${(thermal.thermalHeadroom * 100f).toInt()}%"
                } else {
                    "Headroom Unavailable"
                }
                Text(
                    text = headroomText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun CpuTelemetrySubPanel(
    title: String,
    measurementKind: MeasurementKind,
    accentColor: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val badgeColor = when (measurementKind) {
        MeasurementKind.MEASURED -> NeonGreen
        MeasurementKind.ESTIMATED -> AmberWarning
        MeasurementKind.UNAVAILABLE -> MetallicSilverMuted
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(11.dp),
        color = GlassSteel.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = title.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            letterSpacing = 0.5.sp
                        ),
                        color = MetallicSilver,
                        fontWeight = FontWeight.Bold
                    )
                }
                StatusPillBadge(
                    text = measurementKind.badgeLabel,
                    color = badgeColor,
                    showDot = measurementKind != MeasurementKind.UNAVAILABLE
                )
            }
            content()
        }
    }
}

