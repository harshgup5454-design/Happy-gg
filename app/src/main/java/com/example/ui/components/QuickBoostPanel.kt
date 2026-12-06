package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoNotDisturb
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DeviceConditionTier
import com.example.data.ProtectionSeverity
import com.example.data.QuickBoostActionItem
import com.example.data.QuickBoostOutcome
import com.example.data.QuickBoostUiState
import com.example.ui.theme.*

@Composable
fun QuickBoostPanel(
    state: QuickBoostUiState,
    accentColor: Color,
    onApply: (enableDnd: Boolean, reduceBrightness: Boolean) -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
    onApplyWithRotation: ((enableDnd: Boolean, reduceBrightness: Boolean, lockAutoRotate: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var enableDnd by remember(state.canAccessDnd) { mutableStateOf(state.canAccessDnd) }
    var reduceBrightness by remember(state.canWriteSettings) { mutableStateOf(state.canWriteSettings) }
    var lockAutoRotate by remember(state.canWriteSettings) { mutableStateOf(state.isAutoRotateLocked) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overlay_quick_boost_panel"),
        shape = RoundedCornerShape(10.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Compact X-themed Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    ZeroXLogoMark(
                        size = 24.dp,
                        accentColor = accentColor,
                        containerColor = GlassSteel,
                        contentDescriptionText = null
                    )
                    Column {
                        Text(
                            text = "Quick Boost",
                            fontFamily = SpaceGroteskFontFamily,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "System Toggles",
                            color = TextMuted,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("quick_boost_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Quick Boost",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Genuine Battery, Temperature & Smart Health Readout
            val snapshot = state.thermalSnapshot
            val healthColor = when (state.healthTier) {
                DeviceConditionTier.OPTIMAL -> NeonGreen
                DeviceConditionTier.GOOD -> MetallicSilver
                DeviceConditionTier.CAUTION -> NeonOrange
                DeviceConditionTier.CONSTRAINED -> NeonRed
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = GlassSteel.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_boost_thermal_card")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (snapshot.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                contentDescription = null,
                                tint = if (snapshot.batteryLevelPercent < 20) NeonOrange else NeonGreen,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${snapshot.batteryLevelPercent}% ${if (snapshot.isCharging) "CHG" else "Batt"}",
                                style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                                color = TextPrimary
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (snapshot.hasBatteryTemp) {
                                val tempColor = when {
                                    snapshot.batteryTempC >= 42.0f -> NeonRed
                                    snapshot.batteryTempC >= 39.5f -> NeonOrange
                                    else -> NeonGreen
                                }
                                Text(
                                    text = "${snapshot.batteryTempC}°C",
                                    style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                                    color = tempColor
                                )
                            } else {
                                Text(
                                    text = "Temp N/A",
                                    style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                                    color = TextMuted
                                )
                            }
                            QuickBoostBadge(
                                label = "Health ${state.healthScore}",
                                color = healthColor,
                                modifier = Modifier.testTag("quick_boost_health_score")
                            )
                        }
                    }
                    if (snapshot.statusSummary.isNotBlank()) {
                        Text(
                            text = snapshot.statusSummary,
                            color = TextSecondary,
                            fontSize = 9.sp,
                            lineHeight = 12.sp
                        )
                    }
                    if (state.memorySummary.isNotBlank() || state.drainSummary.isNotBlank()) {
                        val subLine = listOf(state.memorySummary, state.drainSummary)
                            .filter { it.isNotBlank() }
                            .joinToString(" • ")
                        Text(
                            text = subLine,
                            color = TextMuted,
                            fontSize = 8.5.sp,
                            lineHeight = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!state.hasAnySupportedAction) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = GlassSteel,
                    border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_boost_unavailable_notice")
                ) {
                    Text(
                        text = state.noUsefulActionReason
                            ?: "No actions authorized. Grant access in System Settings.",
                        color = NeonOrange,
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        modifier = Modifier.padding(7.dp)
                    )
                }
            }

            // Action Rows (Supported Controls + Honest Skipped / Unavailable / Failed Explanations)
            state.actionResults.forEach { item ->
                val checked = when (item.id) {
                    "dnd" -> enableDnd
                    "brightness" -> reduceBrightness
                    "auto_rotate" -> lockAutoRotate
                    else -> false
                }
                val icon = when (item.id) {
                    "dnd" -> Icons.Default.DoNotDisturb
                    "brightness" -> Icons.Default.BrightnessLow
                    "auto_rotate" -> Icons.Default.ScreenLockRotation
                    else -> Icons.Default.Bolt
                }
                QuickBoostActionRow(
                    item = item,
                    icon = icon,
                    checked = checked,
                    accentColor = accentColor,
                    onToggle = { next ->
                        when (item.id) {
                            "dnd" -> enableDnd = next
                            "brightness" -> reduceBrightness = next
                            "auto_rotate" -> lockAutoRotate = next
                        }
                    }
                )
            }

            if (state.hasAnySupportedAction && state.summaryMessage.isNotBlank()) {
                Text(
                    text = state.summaryMessage,
                    color = if (state.noUsefulActionReason == null) TextSecondary else NeonOrange,
                    fontSize = 9.5.sp,
                    lineHeight = 12.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("quick_boost_status_message")
                )
            }

            if (state.hasAnySupportedAction) {
                val anySelected = enableDnd || reduceBrightness || lockAutoRotate
                Button(
                    onClick = {
                        if (onApplyWithRotation != null) {
                            onApplyWithRotation(enableDnd, reduceBrightness, lockAutoRotate)
                        } else {
                            onApply(enableDnd, reduceBrightness)
                        }
                    },
                    enabled = anySelected,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("quick_boost_apply_button"),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (anySelected) accentColor.copy(alpha = 0.60f) else SurfaceTitaniumBorder),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZeroXAccent,
                        contentColor = Color.White,
                        disabledContainerColor = SurfaceTitaniumVariant,
                        disabledContentColor = TextMuted
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Apply Quick Boost",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (state.hasActiveReversibleChanges) {
                OutlinedButton(
                    onClick = onRestore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("quick_boost_restore_button"),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Restore Settings",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Compact Device Condition Advisories (Thermal / Battery / Screen / Connectivity / Prep)
            if (state.advisories.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = GlassSteel.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_boost_advisories")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        state.advisories.take(2).forEach { adv ->
                            val advColor = when (adv.severity) {
                                ProtectionSeverity.CRITICAL -> NeonRed
                                ProtectionSeverity.WARNING -> NeonOrange
                                ProtectionSeverity.ADVISORY -> accentColor
                                ProtectionSeverity.SAFE -> NeonGreen
                            }
                            Text(
                                text = "• ${adv.category.label}: ${adv.title}",
                                color = advColor,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = adv.detail,
                                color = TextMuted,
                                fontSize = 8.sp,
                                lineHeight = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickBoostActionRow(
    item: QuickBoostActionItem,
    icon: ImageVector,
    checked: Boolean,
    accentColor: Color,
    onToggle: (Boolean) -> Unit
) {
    val badgeColor = when (item.outcome) {
        QuickBoostOutcome.APPLIED -> NeonGreen
        QuickBoostOutcome.RESTORED -> accentColor
        QuickBoostOutcome.SKIPPED -> NeonOrange
        QuickBoostOutcome.UNAVAILABLE -> NeonOrange
        QuickBoostOutcome.FAILED -> NeonRed
        QuickBoostOutcome.READY -> TextSecondary
    }
    val rowTag = when {
        !item.isSupported -> "quick_boost_${item.id}_unavailable"
        else -> "quick_boost_${item.id}_toggle"
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = GlassSteel.copy(alpha = 0.78f),
        border = BorderStroke(
            1.dp,
            when (item.outcome) {
                QuickBoostOutcome.APPLIED -> NeonGreen.copy(alpha = 0.45f)
                QuickBoostOutcome.FAILED -> NeonRed.copy(alpha = 0.45f)
                else -> SurfaceTitaniumBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (item.isSupported) {
                    Modifier.clickable { onToggle(!checked) }
                } else {
                    Modifier
                }
            )
            .testTag(rowTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (item.isSupported) accentColor else TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = item.title,
                        color = if (item.isSupported) TextPrimary else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))
                QuickBoostBadge(label = item.outcome.badgeLabel, color = badgeColor)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.detail,
                    color = TextMuted,
                    fontSize = 8.5.sp,
                    lineHeight = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (item.isSupported) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = checked,
                        onCheckedChange = onToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = ZeroXAccent,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceTitaniumVariant
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickBoostBadge(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(4.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
fun QuickBoostTriggerButton(
    isExpanded: Boolean,
    hasActiveChanges: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBorder = when {
        hasActiveChanges -> NeonGreen.copy(alpha = 0.72f)
        isExpanded -> ZeroXAccentBright
        else -> accentColor.copy(alpha = 0.55f)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("overlay_quick_boost_button"),
        shape = RoundedCornerShape(10.dp),
        color = if (isExpanded) ZeroXAccentDeep.copy(alpha = 0.45f) else SurfaceTitanium.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, activeBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                ZeroXLogoMark(
                    size = 20.dp,
                    accentColor = accentColor,
                    containerColor = GlassSteel,
                    contentDescriptionText = null
                )
                Text(
                    text = "Quick Boost",
                    fontFamily = SpaceGroteskFontFamily,
                    color = TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (hasActiveChanges) {
                QuickBoostBadge(label = "Active", color = NeonGreen)
            } else {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = null,
                    tint = if (isExpanded) ZeroXAccentBright else accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
