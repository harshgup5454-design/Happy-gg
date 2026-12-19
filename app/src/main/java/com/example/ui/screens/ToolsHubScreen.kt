package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.ads.*
import com.example.data.ProtectionSeverity
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun ToolsHubScreen(
    isPremium: Boolean = false,
    isGamingSessionActive: Boolean = false,
    isAutopilotActive: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    onNavigateToScan: () -> Unit,
    onNavigateToNetwork: () -> Unit,
    onNavigateToAim: () -> Unit,
    onNavigateToLab: () -> Unit,
    onNavigateToDeviceControl: () -> Unit,
    onNavigateToSmartGaming: () -> Unit = {},
    onNavigateToGamePreparation: () -> Unit = {},
    onNavigateToPhoneCleanup: () -> Unit = {},
    onNavigateToPremium: () -> Unit = {},
    onNavigateToDeviceIq: () -> Unit = {},
    onNavigateToCommandCenter: () -> Unit = {}
) {
    val adState by adManager.adState.collectAsState()
    val toolsVisibility = AdVisibilityContext(
        location = AdScreenLocation.TOOLS_HUB,
        isGamingSessionActive = isGamingSessionActive || isAutopilotActive,
        isAutopilotSessionActive = isAutopilotActive,
        thermalSeverity = thermalSeverity
    )
    val shouldShowToolsBanner = remember(adState, toolsVisibility) {
        adManager.canDisplayAds(toolsVisibility)
    }

    GameBoostAppBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("tools_hub_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

            item {
                GameBoostScreenHeader(
                    title = "Gaming Tools",
                    subtitle = "Diagnostics, network, and device controls",
                    icon = Icons.Default.Memory,
                    iconTint = ZeroXCyan,
                    trailingContent = if (isAutopilotActive) {
                        {
                            StatusPillBadge(text = "Autopilot", color = NeonGreen)
                        }
                    } else null
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_TOOLS_HUB,
                    title = "Pick Your Tool",
                    message = "Every tool is color-coded: violet for Command Center, cyan for network & diagnostics, amber for device controls.",
                    accentColor = ZeroXVioletBright
                )
            }

            item {
                ToolLauncherCard(
                    title = "Master Command Center",
                    subtitle = "Java, Python & English orchestration · 4 Power Modes",
                    icon = Icons.Default.Terminal,
                    accentColor = ZeroXVioletBright,
                    badge = "CMD",
                    modifier = Modifier.testTag("tools_hub_command_center_card"),
                    onClick = onNavigateToCommandCenter
                )
            }

            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onNavigateToGamePreparation)
                        .testTag("tools_hub_game_preparation_card"),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceTitanium,
                    border = BorderStroke(1.dp, ZeroXAccent.copy(alpha = 0.48f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(ZeroXAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.FlashOn,
                                contentDescription = "ZeroX Game Preparation",
                                tint = ZeroXAccentBright,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Game Preparation",
                                fontFamily = SpaceGroteskFontFamily,
                                color = TextPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Reversible Do Not Disturb, brightness, and screen timeout",
                                color = MetallicSilverMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Open Game Preparation",
                            tint = MetallicSilver
                        )
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onNavigateToPhoneCleanup)
                        .testTag("tools_hub_phone_cleanup_card"),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceTitanium,
                    border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.48f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(NeonGreen.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CleaningServices,
                                contentDescription = "Clean Up Your Phone",
                                tint = NeonGreen,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Clean Up Your Phone",
                                fontFamily = SpaceGroteskFontFamily,
                                color = TextPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Safe developer options, background sync & storage guide",
                                color = MetallicSilverMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Open Clean Up Your Phone",
                            tint = MetallicSilver
                        )
                    }
                }
            }

            item {
                TacticalCardEntrance(delayMillis = 0) {
                    GameBoostHeroCard(
                        accentStart = ZeroXAccentBright,
                        accentEnd = MetallicSilverBorder,
                        cornerRadius = 16.dp,
                        backgroundResId = R.drawable.img_pro_gear_banner,
                        rightAlignedArtwork = true,
                        artworkAspectRatio = 16f / 9f,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        contentSpacing = 5.dp,
                        modifier = Modifier.testTag("tools_hub_gear_banner")
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Device Utility Suite",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            StatusPillBadge(
                                text = "TOOLS",
                                color = ZeroXAccentBright,
                                showDot = true
                            )
                        }
                        Text(
                            text = "System health, ping checks, sensitivity tools, and power profiles",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            item {
                TacticalCardEntrance(delayMillis = 35) {
                    ToolLauncherCard(
                        title = "ZeroX Device IQ",
                        subtitle = "RAM, SoC, GPU, Vulkan, Display, Storage & Thermals",
                        icon = Icons.Default.Memory,
                        accentColor = ZeroXAccentBright,
                        badge = "HARDWARE",
                        modifier = Modifier.testTag("tool_card_device_iq"),
                        onClick = onNavigateToDeviceIq
                    )
                }
            }

            item {
                SectionLabel(text = "Utilities", accentColor = ZeroXAccentBright)
            }

            item {
                TacticalCardEntrance(delayMillis = 50) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ToolBentoTile(
                                title = "Diagnostics",
                                subtitle = "Hardware scan",
                                tagCode = "SYS",
                                icon = Icons.Default.Security,
                                accentColor = ZeroXAccentBright,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tool_card_scan"),
                                onClick = onNavigateToScan
                            )
                            ToolBentoTile(
                                title = "Network",
                                subtitle = "Ping & speed",
                                tagCode = "NET",
                                icon = Icons.Default.Wifi,
                                accentColor = MetallicSilver,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tool_card_network"),
                                onClick = onNavigateToNetwork
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ToolBentoTile(
                                title = "Aim Lab",
                                subtitle = "Sens & gyro",
                                tagCode = "AIM",
                                icon = Icons.Default.GpsFixed,
                                accentColor = ZeroXAccentSoft,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tool_card_aim"),
                                onClick = onNavigateToAim
                            )
                            ToolBentoTile(
                                title = "Stress Lab",
                                subtitle = "CPU & RAM",
                                tagCode = "LAB",
                                icon = Icons.Default.Speed,
                                accentColor = NeonOrange,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tool_card_lab"),
                                onClick = onNavigateToLab
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ToolBentoTile(
                                title = "Autopilot",
                                subtitle = "Auto profiles",
                                tagCode = "AUTO",
                                icon = Icons.Default.AutoMode,
                                accentColor = NeonGreen,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tool_card_autopilot"),
                                onClick = onNavigateToSmartGaming
                            )
                            ToolBentoTile(
                                title = "Device Control",
                                subtitle = "OS controls",
                                tagCode = "DEV",
                                icon = Icons.Default.Tune,
                                accentColor = MetallicSilver,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tool_card_device_control"),
                                onClick = onNavigateToDeviceControl
                            )
                        }
                    }
                }
            }

            item {
                TacticalCardEntrance(delayMillis = 90) {
                    ToolLauncherCard(
                        title = if (isPremium) "Pro Active" else "ZeroX Pro",
                        subtitle = if (isPremium) "Pro presets & themes active" else "Additional presets, themes, and report exports",
                        icon = Icons.Default.Stars,
                        accentColor = AmberWarning,
                        badge = if (isPremium) "PRO" else "UPGRADE",
                        modifier = Modifier.testTag("tool_card_premium"),
                        onClick = onNavigateToPremium
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
            if (shouldShowToolsBanner) {
                ZeroXAdBannerDock(
                    visibilityContext = toolsVisibility,
                    adManager = adManager,
                    testTagName = "tools_hub_ad_banner_slot"
                )
            }
        }
    }
}

@Composable
private fun ToolBentoTile(
    title: String,
    subtitle: String,
    tagCode: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tool_bento_scale"
    )

    Surface(
        modifier = modifier
            .heightIn(min = 108.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = accentColor.copy(alpha = 0.25f)),
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.42f),
                    SurfaceTitaniumBorder
                )
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.13f), Color.Transparent),
                        radius = 260f
                    )
                )
                .drawWithContent {
                    drawContent()
                    val len = 10.dp.toPx()
                    val stroke = 1.6.dp.toPx()
                    val inset = 1.dp.toPx()
                    drawLine(accentColor.copy(alpha = 0.7f), Offset(inset, len), Offset(inset, inset), stroke)
                    drawLine(accentColor.copy(alpha = 0.7f), Offset(inset, inset), Offset(len, inset), stroke)
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = accentColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = GlassSteel.copy(alpha = 0.88f),
                        border = BorderStroke(0.8.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = tagCode,
                            style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.32f)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accentColor.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@Composable
fun ToolLauncherCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    badge: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(
            1.dp,
            Brush.horizontalGradient(
                colors = listOf(accentColor.copy(alpha = 0.55f), SurfaceTitaniumBorder)
            )
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_esports_pro_vip),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.CenterEnd,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.42f)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to SurfaceTitanium.copy(alpha = 0.94f),
                            0.55f to SurfaceTitanium.copy(alpha = 0.72f),
                            1.0f to Color.Transparent
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (badge.isNotBlank()) {
                            StatusPillBadge(text = badge, color = accentColor, showDot = false)
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
