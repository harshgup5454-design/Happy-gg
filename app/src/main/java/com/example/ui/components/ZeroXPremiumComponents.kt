package com.example.ui.components

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DeviceStats
import com.example.data.GameProfile
import com.example.data.GameSpaceManager
import com.example.data.NetworkStats
import com.example.data.ProfileType
import com.example.ui.theme.*

/**
 * Clean, modern ZeroX Boost hero banner inspired by the midnight black, metallic silver,
 * and crimson red direction. Uses honest, non-exaggerated copy (zero fake FPS claims).
 */
@Composable
fun ZeroXHomeHeroSection(
    isSessionActive: Boolean,
    isQuickBoostActive: Boolean,
    formattedSessionTime: String,
    onQuickBoostClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val ctaScale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.97f else 1f,
        animationSpec = tween(120),
        label = "hero_quick_boost_scale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 150.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(CanvasMidnightDeep)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ZeroXAccent.copy(alpha = 0.24f),
                            ZeroXAccentDeep.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.72f, size.height * 0.45f),
                        radius = size.width * 0.56f
                    ),
                    radius = size.width * 0.56f,
                    center = Offset(size.width * 0.72f, size.height * 0.45f)
                )
            }
            .testTag("dashboard_hero_banner")
    ) {
        // Right-aligned esports hero artwork blended cleanly into midnight black
        // Wrapped in matchParentSize() so the drawable's intrinsic size never inflates hero height.
        Box(modifier = Modifier.matchParentSize()) {
            Image(
                painter = painterResource(id = R.drawable.img_esports_player_bg),
                contentDescription = "ZeroX Boost gaming hero",
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.66f)
                    .alpha(0.92f)
            )
        }

        // Smooth horizontal and bottom gradient scrims so left typography stays razor-sharp
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to CanvasMidnight,
                        0.40f to CanvasMidnight.copy(alpha = 0.94f),
                        0.66f to CanvasMidnight.copy(alpha = 0.36f),
                        1.0f to Color.Transparent
                    )
                )
                .background(
                    Brush.verticalGradient(
                        0.0f to CanvasMidnight.copy(alpha = 0.20f),
                        0.72f to Color.Transparent,
                        1.0f to CanvasMidnight.copy(alpha = 0.92f)
                    )
                )
        )

        // Left hero headline, honest subtitle, and prominent crimson Quick Boost pill CTA
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.66f)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = TextPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            fontStyle = FontStyle.Italic
                        )
                    ) { append("Game ") }
                    withStyle(
                        SpanStyle(
                            color = ZeroXAccentBright,
                            fontWeight = FontWeight.ExtraBold,
                            fontStyle = FontStyle.Italic
                        )
                    ) { append(if (isSessionActive) "Live!" else "Ready!") }
                },
                fontFamily = SpaceGroteskFontFamily,
                fontSize = 24.sp,
                lineHeight = 27.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = if (isSessionActive) {
                    "Session active · $formattedSessionTime"
                } else {
                    "Prepare your device for distraction-free play."
                },
                color = MetallicSilverMuted,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(1.dp))

            Surface(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .graphicsLayer {
                        scaleX = ctaScale
                        scaleY = ctaScale
                    }
                    .drawBehind {
                        drawRoundRect(
                            color = ZeroXAccent.copy(alpha = 0.28f),
                            size = size,
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx())
                        )
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = Color.White),
                        onClick = onQuickBoostClick
                    )
                    .testTag("dashboard_hero_quick_boost_button"),
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, ZeroXAccentSoft.copy(alpha = 0.85f))
            ) {
                Row(
                    modifier = Modifier
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(ZeroXAccent, ZeroXAccentDeep)
                            )
                        )
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FlashOn,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isQuickBoostActive) "Boost Active" else "Quick Boost",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Unified 4-shortcut charcoal dock bar: Game Space, Boost Center, Insights, and HUD (with live ON pill).
 * Preserves existing testTags (`dashboard_summary_library`, `dashboard_summary_tools`).
 */
@Composable
fun ZeroXShortcutDockCard(
    isHudRunning: Boolean,
    onGameSpaceClick: () -> Unit,
    onBoostCenterClick: () -> Unit,
    onInsightsClick: () -> Unit,
    onHudClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_shortcut_dock"),
        shape = RoundedCornerShape(18.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShortcutDockItem(
                label = "Game Space",
                icon = Icons.Default.RocketLaunch,
                onClick = onGameSpaceClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_summary_library")
            )
            ShortcutDockDivider()
            ShortcutDockItem(
                label = "Boost Center",
                icon = Icons.Default.Memory,
                onClick = onBoostCenterClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_summary_tools")
            )
            ShortcutDockDivider()
            ShortcutDockItem(
                label = "Insights",
                icon = Icons.Default.BarChart,
                onClick = onInsightsClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_shortcut_insights")
            )
            ShortcutDockDivider()
            ShortcutDockItem(
                label = "HUD",
                icon = Icons.Default.SportsEsports,
                badgeText = if (isHudRunning) "ON" else null,
                onClick = onHudClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag("dashboard_shortcut_hud")
            )
        }
    }
}

@Composable
private fun ShortcutDockDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(34.dp)
            .background(SurfaceTitaniumBorder.copy(alpha = 0.70f))
    )
}

@Composable
private fun ShortcutDockItem(
    label: String,
    icon: ImageVector,
    badgeText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MetallicSilver,
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .size(22.dp)
                )
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ZeroXAccent,
                        modifier = Modifier.offset(x = 6.dp, y = (-3).dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Text(
                text = label,
                color = MetallicSilver,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Clean horizontal "My Games" section matching the reference image with rounded app-artwork
 * cards and an "+ Add Game" tile. Preserves `dashboard_see_all_games_button`,
 * `dashboard_game_card_<id>`, `dashboard_games_empty_state`, and "Add Games" CTA.
 */
@Composable
fun ZeroXMyGamesSection(
    installedGames: List<GameProfile>,
    context: Context,
    onLaunchGame: (GameProfile) -> Unit,
    onNavigateToGamingSpace: () -> Unit,
    modifier: Modifier = Modifier
) {
    val libraryGames = remember(installedGames) {
        installedGames.filter { it.isInLibrary }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(ZeroXAccentBright)
                )
                Icon(
                    imageVector = Icons.Default.SportsEsports,
                    contentDescription = null,
                    tint = MetallicSilver,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "My Games",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onNavigateToGamingSpace)
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("dashboard_see_all_games_button"),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "See All",
                    color = MetallicSilverMuted,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "See all games",
                    tint = MetallicSilverMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (libraryGames.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_games_empty_state"),
                shape = RoundedCornerShape(16.dp),
                color = SurfaceTitanium,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MetallicSilver,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "No games added yet",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Add your favorites for quick launch",
                                color = MetallicSilverMuted,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Button(
                        onClick = onNavigateToGamingSpace,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text("Add Games", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                items(libraryGames.take(8), key = { it.id }) { game ->
                    val iconBitmap: ImageBitmap? = remember(game.packageName) {
                        GameSpaceManager.getAppIcon(context, game.packageName)
                    }
                    Surface(
                        modifier = Modifier
                            .size(width = 100.dp, height = 100.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onLaunchGame(game) }
                            .testTag("dashboard_game_card_${game.id}"),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceTitaniumElevated,
                        border = BorderStroke(
                            1.dp,
                            if (game.isFavorite) ZeroXAccentBright.copy(alpha = 0.48f) else SurfaceTitaniumBorder
                        )
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = game.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(SurfaceTitaniumElevated, CanvasMidnightDeep)
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SportsEsports,
                                        contentDescription = game.name,
                                        tint = MetallicSilver,
                                        modifier = Modifier
                                            .padding(bottom = 14.dp)
                                            .size(34.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, CanvasMidnight.copy(alpha = 0.94f))
                                        )
                                    )
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = game.name,
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                item(key = "add_game_tile") {
                    Surface(
                        modifier = Modifier
                            .size(width = 100.dp, height = 100.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onNavigateToGamingSpace)
                            .testTag("dashboard_add_game_card"),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceTitanium,
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.70f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add Game",
                                tint = MetallicSilver,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Add Game",
                                color = MetallicSilver,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sleek side-by-side Telemetry strip (Battery, Temp, Ping) + Gaming Mode card.
 * Carries `dashboard_protection_card` so existing above-the-fold status assertions remain satisfied.
 */
@Composable
fun ZeroXTelemetryAndModeRow(
    stats: DeviceStats,
    networkStats: NetworkStats,
    activeProfile: ProfileType,
    onNetworkClick: () -> Unit,
    onGamingModeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasTemp = stats.batteryTemperatureC > 0f
    val tempColor = when {
        !hasTemp -> MetallicSilverMuted
        stats.batteryTemperatureC >= 39.5f -> ZeroXAccentBright
        else -> MetallicSilver
    }
    val modeLabel = when (activeProfile) {
        ProfileType.SMOOTHNESS_FOCUS -> "Stability"
        ProfileType.BALANCED -> "Balanced"
        ProfileType.BATTERY_FRIENDLY -> "Battery"
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Battery / Temp / Ping strip
        Surface(
            modifier = Modifier
                .weight(1.42f)
                .heightIn(min = 56.dp)
                .testTag("dashboard_protection_card"),
            shape = RoundedCornerShape(16.dp),
            color = SurfaceTitanium,
            border = BorderStroke(1.dp, ZeroXAccent.copy(alpha = 0.42f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryInlineItem(
                    icon = if (stats.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                    iconTint = if (stats.batteryLevelPercent < 20) ZeroXAccentBright else NeonGreen,
                    value = "${stats.batteryLevelPercent}%",
                    label = "Battery",
                    accessibilityLabel = "Measured battery ${stats.batteryLevelPercent} percent${if (stats.isCharging) ", charging" else ""}",
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(SurfaceTitaniumBorder)
                )
                TelemetryInlineItem(
                    icon = Icons.Default.Thermostat,
                    iconTint = tempColor,
                    value = if (hasTemp) "${stats.batteryTemperatureC.toInt()}°C" else "N/A",
                    label = "Temp",
                    accessibilityLabel = if (hasTemp) "Measured battery temperature ${stats.batteryTemperatureC.toInt()} degrees Celsius" else "Battery temperature unavailable",
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(SurfaceTitaniumBorder)
                )
                val pingA11y = when {
                    !networkStats.isConnected -> "Network offline. Tap to open network tools"
                    networkStats.pingMs < 0 -> "Ping not measured yet. Tap to run live TCP ping test"
                    else -> "Measured TCP ping ${networkStats.pingMs} milliseconds. Tap to retest"
                }
                TelemetryInlineItem(
                    icon = Icons.Default.Wifi,
                    iconTint = if (!networkStats.isConnected) ZeroXAccentBright else NeonGreen,
                    value = if (!networkStats.isConnected) "Off" else if (networkStats.pingMs < 0) "Test" else "${networkStats.pingMs}ms",
                    label = "Ping",
                    accessibilityLabel = pingA11y,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onNetworkClick)
                        .testTag("dashboard_telemetry_ping_action")
                )
            }
        }

        // Gaming Mode selector card with subtle crimson border highlight
        Surface(
            modifier = Modifier
                .weight(0.95f)
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onGamingModeClick)
                .testTag("dashboard_gaming_mode_card"),
            shape = RoundedCornerShape(16.dp),
            color = SurfaceTitaniumElevated,
            border = BorderStroke(1.2.dp, ZeroXAccentBright.copy(alpha = 0.72f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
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
                        contentDescription = "Gaming Mode",
                        tint = MetallicSilver,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Gaming Mode",
                            color = MetallicSilverMuted,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = modeLabel,
                            color = ZeroXAccentBright,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                    contentDescription = null,
                    tint = MetallicSilverMuted,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

@Composable
private fun TelemetryInlineItem(
    icon: ImageVector,
    iconTint: Color,
    value: String,
    label: String,
    accessibilityLabel: String = "$label $value",
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityLabel
            }
            .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = value,
                style = TelemetryMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = MetallicSilverMuted,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Premium midnight-black bottom navigation bar with 4 side destinations (Home, Games, Stats, Settings)
 * and a centered circular ZX crimson-ring emblem for Boost Center / Tools.
 * Preserves all 5 `nav_tab_<route>` testTags.
 */
data class ZeroXBottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
)

@Composable
fun ZeroXPremiumBottomBar(
    leftItems: List<ZeroXBottomNavItem>,
    centerItem: ZeroXBottomNavItem,
    rightItems: List<ZeroXBottomNavItem>,
    currentRoute: String?,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isCenterSelected = currentRoute == centerItem.route

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CanvasMidnightDeep,
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            // Subtle crimson-to-silver top accent hairline
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                ZeroXAccent.copy(alpha = 0.50f),
                                SurfaceTitaniumBorder,
                                ZeroXAccentBright.copy(alpha = 0.90f),
                                SurfaceTitaniumBorder,
                                ZeroXAccent.copy(alpha = 0.50f)
                            )
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                leftItems.forEach { item ->
                    PremiumNavTabSlot(
                        item = item,
                        isSelected = currentRoute == item.route,
                        onClick = { onSelectRoute(item.route) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Centered elevated circular ZX emblem (Boost Center / Tools)
                Box(
                    modifier = Modifier
                        .weight(1.05f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .size(54.dp)
                            .drawBehind {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            ZeroXAccent.copy(alpha = if (isCenterSelected) 0.42f else 0.24f),
                                            Color.Transparent
                                        ),
                                        radius = size.minDimension * 0.72f
                                    ),
                                    radius = size.minDimension * 0.72f
                                )
                            }
                            .clip(CircleShape)
                            .clickable { onSelectRoute(centerItem.route) }
                            .testTag("nav_tab_${centerItem.route}"),
                        shape = CircleShape,
                        color = SurfaceTitaniumElevated,
                        border = BorderStroke(
                            width = if (isCenterSelected) 2.2.dp else 1.6.dp,
                            color = if (isCenterSelected) ZeroXAccentBright else ZeroXAccent.copy(alpha = 0.85f)
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Image(
                                painter = painterResource(id = R.drawable.img_zerox_logo),
                                contentDescription = centerItem.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }

                rightItems.forEach { item ->
                    PremiumNavTabSlot(
                        item = item,
                        isSelected = currentRoute == item.route,
                        onClick = { onSelectRoute(item.route) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PremiumNavTabSlot(
    item: ZeroXBottomNavItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconColor by animateColorAsState(
        targetValue = if (isSelected) ZeroXAccentBright else MetallicSilverMuted,
        animationSpec = tween(160),
        label = "nav_icon_color"
    )
    val labelColor by animateColorAsState(
        targetValue = if (isSelected) TextPrimary else MetallicSilverMuted,
        animationSpec = tween(160),
        label = "nav_label_color"
    )

    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .drawBehind {
                if (isSelected) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ZeroXAccent.copy(alpha = 0.20f),
                                Color.Transparent
                            ),
                            center = Offset(size.width / 2f, size.height * 0.48f),
                            radius = size.minDimension * 0.85f
                        ),
                        radius = size.minDimension * 0.85f,
                        center = Offset(size.width / 2f, size.height * 0.48f)
                    )
                }
            }
            .testTag("nav_tab_${item.route}"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = if (isSelected) item.selectedIcon else item.icon,
                contentDescription = item.label,
                tint = iconColor,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = item.label,
                color = labelColor,
                fontSize = 10.5.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
