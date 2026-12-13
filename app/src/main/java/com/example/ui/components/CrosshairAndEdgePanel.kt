package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.OverlayConfig
import com.example.ui.theme.*

internal fun resolveCrosshairColor(name: String): Color = when (name) {
    "Cyan" -> NeonCyan
    "Green" -> NeonGreen
    "White" -> Color.White
    else -> ZeroXAccentBright
}

@Composable
fun CrosshairReticleCanvas(
    style: String,
    colorName: String,
    sizeDp: Int,
    opacity: Float,
    modifier: Modifier = Modifier
) {
    val tint = resolveCrosshairColor(colorName).copy(alpha = opacity.coerceIn(0.25f, 1.0f))
    val reticleSize = sizeDp.coerceIn(12, 40).dp
    Canvas(modifier = modifier.size(reticleSize)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f
        val strokeW = (r * 0.14f).coerceIn(1.5.dp.toPx(), 3.dp.toPx())
        val dotR = (r * 0.15f).coerceIn(1.8.dp.toPx(), 3.5.dp.toPx())

        when (style) {
            "Dot" -> {
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f * opacity),
                    radius = dotR + 1.4.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = tint,
                    radius = dotR * 1.25f,
                    center = Offset(cx, cy)
                )
            }
            "Circle" -> {
                drawCircle(
                    color = tint,
                    radius = r * 0.68f,
                    center = Offset(cx, cy),
                    style = Stroke(width = strokeW * 0.85f)
                )
                val tick = r * 0.28f
                drawLine(tint, Offset(cx - r, cy), Offset(cx - r + tick, cy), strokeW * 0.85f, StrokeCap.Round)
                drawLine(tint, Offset(cx + r - tick, cy), Offset(cx + r, cy), strokeW * 0.85f, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy - r), Offset(cx, cy - r + tick), strokeW * 0.85f, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy + r - tick), Offset(cx, cy + r), strokeW * 0.85f, StrokeCap.Round)
                drawCircle(color = tint, radius = dotR * 0.85f, center = Offset(cx, cy))
            }
            else -> { // "Cross"
                val gap = r * 0.28f
                drawLine(tint, Offset(cx - r, cy), Offset(cx - gap, cy), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + gap, cy), Offset(cx + r, cy), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy - r), Offset(cx, cy - gap), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy + gap), Offset(cx, cy + r), strokeW, StrokeCap.Round)
                drawCircle(color = tint, radius = dotR * 0.75f, center = Offset(cx, cy))
            }
        }
    }
}

@Composable
fun CrosshairAndEdgeTriggerButton(
    isExpanded: Boolean,
    isCrosshairActive: Boolean,
    isEdgeGuardActive: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val anyActive = isCrosshairActive || isEdgeGuardActive
    val border = when {
        anyActive -> accentColor.copy(alpha = 0.75f)
        isExpanded -> ZeroXAccentBright
        else -> SurfaceTitaniumBorder
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("overlay_crosshair_button"),
        shape = RoundedCornerShape(10.dp),
        color = if (isExpanded) ZeroXAccentDeep.copy(alpha = 0.28f) else SurfaceTitanium.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, border)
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
                Icon(
                    imageVector = Icons.Default.GpsFixed,
                    contentDescription = null,
                    tint = if (anyActive) accentColor else ZeroXAccentBright,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Crosshair & Edge",
                    fontFamily = SpaceGroteskFontFamily,
                    color = TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (anyActive) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = buildString {
                            if (isCrosshairActive && isEdgeGuardActive) append("2 On")
                            else if (isCrosshairActive) append("Aim")
                            else append("Edge")
                        },
                        color = accentColor,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun CrosshairAndEdgePanel(
    config: OverlayConfig,
    isSystemOverlay: Boolean,
    hasOverlayPermission: Boolean,
    accentColor: Color,
    onUpdateConfig: ((OverlayConfig) -> OverlayConfig) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overlay_crosshair_panel"),
        shape = RoundedCornerShape(10.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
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
                        size = 22.dp,
                        accentColor = ZeroXAccentBright,
                        containerColor = GlassSteel,
                        contentDescriptionText = null
                    )
                    Column {
                        Text(
                            text = "Crosshair & Edge",
                            fontFamily = SpaceGroteskFontFamily,
                            color = TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "On-screen aim reticle (touch-through)",
                            color = TextMuted,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("crosshair_panel_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Crosshair Panel",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Custom Crosshair Toggle + Preview
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = GlassSteel.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.dp,
                    if (config.crosshairEnabled) ZeroXAccent.copy(alpha = 0.55f) else SurfaceTitaniumBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        onUpdateConfig { it.copy(crosshairEnabled = !it.crosshairEnabled) }
                    }
                    .testTag("crosshair_toggle_row")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceTitaniumVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            CrosshairReticleCanvas(
                                style = config.crosshairStyle,
                                colorName = config.crosshairColor,
                                sizeDp = config.crosshairSizeDp.coerceIn(14, 26),
                                opacity = config.crosshairOpacity
                            )
                        }
                        Column {
                            Text(
                                text = "Custom Crosshair",
                                color = TextPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                text = "${config.crosshairStyle} • ${config.crosshairColor} • ${config.crosshairSizeDp}dp",
                                color = TextMuted,
                                fontSize = 8.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Switch(
                        checked = config.crosshairEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(crosshairEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("crosshair_enable_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextPrimary,
                            checkedTrackColor = ZeroXAccent,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceTitaniumVariant
                        )
                    )
                }
            }

            // Style Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Dot", "Cross", "Circle").forEach { style ->
                    val selected = config.crosshairStyle == style
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .clickable { onUpdateConfig { it.copy(crosshairStyle = style) } }
                            .testTag("crosshair_style_$style"),
                        color = if (selected) ZeroXAccent.copy(alpha = 0.22f) else GlassSteel,
                        border = BorderStroke(1.dp, if (selected) ZeroXAccentBright else SurfaceTitaniumBorder),
                        shape = RoundedCornerShape(7.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = style,
                                color = if (selected) TextPrimary else TextSecondary,
                                fontSize = 9.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Color Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Crimson", "Cyan", "Green", "White").forEach { colorName ->
                    val selected = config.crosshairColor == colorName
                    val dotColor = resolveCrosshairColor(colorName)
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .clickable { onUpdateConfig { it.copy(crosshairColor = colorName) } }
                            .testTag("crosshair_color_$colorName"),
                        color = if (selected) dotColor.copy(alpha = 0.18f) else GlassSteel,
                        border = BorderStroke(1.dp, if (selected) dotColor else SurfaceTitaniumBorder),
                        shape = RoundedCornerShape(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = colorName.take(4),
                                color = if (selected) TextPrimary else TextSecondary,
                                fontSize = 8.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Size & Opacity Sliders
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Size", color = TextSecondary, fontSize = 9.sp)
                    Text(text = "${config.crosshairSizeDp} dp", style = TelemetryMonoStyle.copy(fontSize = 9.sp), color = TextPrimary)
                }
                Slider(
                    value = config.crosshairSizeDp.toFloat(),
                    onValueChange = { next ->
                        onUpdateConfig { it.copy(crosshairSizeDp = next.toInt().coerceIn(14, 34)) }
                    },
                    valueRange = 14f..34f,
                    colors = SliderDefaults.colors(thumbColor = ZeroXAccentBright, activeTrackColor = ZeroXAccent)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Opacity", color = TextSecondary, fontSize = 9.sp)
                    Text(text = "${(config.crosshairOpacity * 100).toInt()}%", style = TelemetryMonoStyle.copy(fontSize = 9.sp), color = TextPrimary)
                }
                Slider(
                    value = config.crosshairOpacity,
                    onValueChange = { next ->
                        onUpdateConfig { it.copy(crosshairOpacity = next.coerceIn(0.35f, 1.0f)) }
                    },
                    valueRange = 0.35f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
                )
            }

            HorizontalDivider(color = SurfaceTitaniumBorder)

            // Edge-Touch Blocker Section
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = GlassSteel.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.dp,
                    if (config.edgeTouchGuardEnabled) accentColor.copy(alpha = 0.55f) else SurfaceTitaniumBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        onUpdateConfig {
                            val next = !it.edgeTouchGuardEnabled
                            it.copy(
                                edgeTouchGuardEnabled = next,
                                edgeTouchGuardManualConfirmed = next
                            )
                        }
                    }
                    .testTag("edge_guard_toggle_row")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = if (config.edgeTouchGuardEnabled) accentColor else TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Column {
                            Text(
                                text = "Edge Guard (Manual)",
                                color = TextPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                text = "Blocks ${config.edgeTouchGuardWidthDp}dp outer-edge touches during active sessions. Does not detect which app is active.",
                                color = TextMuted,
                                fontSize = 8.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Switch(
                        checked = config.edgeTouchGuardEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig {
                                it.copy(
                                    edgeTouchGuardEnabled = enabled,
                                    edgeTouchGuardManualConfirmed = enabled
                                )
                            }
                        },
                        modifier = Modifier.testTag("edge_guard_enable_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextPrimary,
                            checkedTrackColor = accentColor,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceTitaniumVariant
                        )
                    )
                }
            }

            if (config.edgeTouchGuardEnabled) {
                Surface(
                    color = accentColor.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                ) {
                    Text(
                        text = "Note: Manual mode does not check which app is in the foreground. Turn off anytime from the notification or sidebar.",
                        color = TextSecondary,
                        fontSize = 8.sp,
                        lineHeight = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            // Edge Width Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(10 to "10dp", 16 to "16dp", 22 to "22dp").forEach { (widthDp, label) ->
                    val selected = config.edgeTouchGuardWidthDp == widthDp
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .clickable { onUpdateConfig { it.copy(edgeTouchGuardWidthDp = widthDp) } }
                            .testTag("edge_guard_width_$widthDp"),
                        color = if (selected) accentColor.copy(alpha = 0.20f) else GlassSteel,
                        border = BorderStroke(1.dp, if (selected) accentColor else SurfaceTitaniumBorder),
                        shape = RoundedCornerShape(7.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 5.dp)) {
                            Text(
                                text = label,
                                color = if (selected) accentColor else TextSecondary,
                                fontSize = 9.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (config.crosshairEnabled || config.edgeTouchGuardEnabled) {
                OutlinedButton(
                    onClick = {
                        onUpdateConfig {
                            it.copy(edgeTouchGuardEnabled = false, crosshairEnabled = false)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("crosshair_edge_quick_disable_button"),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ZeroXAccentBright)
                ) {
                    Text(
                        text = "Turn Off Edge Guard & Crosshair",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (!isSystemOverlay && !hasOverlayPermission) {
                Text(
                    text = "Allow Display Over Other Apps permission to show the crosshair and Edge Guard over games.",
                    color = NeonOrange,
                    fontSize = 8.5.sp,
                    lineHeight = 11.5.sp,
                    modifier = Modifier.testTag("crosshair_overlay_permission_note")
                )
            } else {
                Text(
                    text = "Active only during a gaming session outside ZeroX Boost. Turn off anytime from the sidebar or notification.",
                    color = TextMuted,
                    fontSize = 8.5.sp,
                    lineHeight = 11.5.sp,
                    modifier = Modifier.testTag("edge_guard_scope_note")
                )
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SurfaceTitaniumVariant.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("crosshair_fair_play_notice")
            ) {
                Text(
                    text = "Fair-play notice: The crosshair is a visual overlay only and does not interact with game inputs. ZeroX Boost is not affiliated with any game publisher—follow each game's rules.",
                    color = TextSecondary,
                    fontSize = 8.5.sp,
                    lineHeight = 11.5.sp,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
    }
}
