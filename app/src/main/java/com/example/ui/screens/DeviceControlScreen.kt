package com.example.ui.screens

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun DeviceControlScreen(
    capabilities: DeviceCapabilities,
    capabilityProfile: DeviceCapabilityProfile?,
    controlState: SystemControlState,
    savedSystemState: SavedSystemStateEntity?,
    profileApplyMessage: String?,
    onRefreshCapabilities: (Context) -> Unit,
    onProbeCapabilities: (Context) -> Unit,
    onApplyProfile: (Context, ProfileType, (String) -> Unit) -> Unit,
    onRestoreOriginals: (Context) -> Unit,
    onUpdateBrightness: (Context, Int, Int) -> Unit,
    onUpdateTimeout: (Context, Int) -> Unit,
    onUpdateAutoRotate: (Context, Int) -> Unit,
    onUpdateDndFilter: (Context, Int) -> Unit,
    onLaunchOemGamingSpace: (Context) -> Boolean,
    onClearMessage: () -> Unit,
    onBackClick: () -> Unit,
    onNavigateToDeviceIq: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedProfileForDialog by remember { mutableStateOf<ProfileType?>(null) }
    var expandedProfileCard by remember { mutableStateOf<ProfileType?>(ProfileType.SMOOTHNESS_FOCUS) }

    BackHandler { onBackClick() }

    LaunchedEffect(Unit) {
        onRefreshCapabilities(context)
        onProbeCapabilities(context)
    }

    LaunchedEffect(profileApplyMessage) {
        if (!profileApplyMessage.isNullOrBlank()) {
            Toast.makeText(context, profileApplyMessage, Toast.LENGTH_LONG).show()
            onClearMessage()
        }
    }

    GameBoostAppBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("device_control_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GameBoostScreenHeader(
                    title = "Device Control",
                    subtitle = "Thermal, battery & reversible system controls",
                    icon = Icons.Default.Tune,
                    iconTint = ZeroXAmberBright,
                    onBackClick = onBackClick,
                    backButtonTestTag = "device_control_back_button",
                    trailingContent = {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, ZeroXAmber.copy(alpha = 0.48f)),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onRefreshCapabilities(context)
                                    onProbeCapabilities(context)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Capabilities", tint = ZeroXAmberBright, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_DEVICE_CONTROL,
                    title = "Safe, Reversible Controls",
                    message = "Everything applied here is tracked so ZeroX can restore your previous brightness, DND, and rotation settings.",
                    accentColor = ZeroXAmberBright
                )
            }

            // PHASE 1: Device Capability & OEM Detection
            item {
                DeviceCapabilitiesHeaderCard(
                    capabilities = capabilities,
                    onLaunchOem = {
                        val launched = onLaunchOemGamingSpace(context)
                        if (!launched) {
                            Toast.makeText(context, "Could not launch OEM Gaming Space", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }

            // PHASE 4C: Deep Hardware & Device Capability Intelligence
            item {
                DeviceCapabilityIntelligenceCard(
                    profile = capabilityProfile,
                    onProbe = { onProbeCapabilities(context) },
                    onOpenDeviceIq = onNavigateToDeviceIq
                )
            }

            // PHASE 6: Safe Optimization Profiles
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel(
                        text = "Profiles",
                        accentColor = ZeroXAccentBright,
                        trailingAction = if (savedSystemState != null) {
                            {
                                OutlinedButton(
                                    onClick = { onRestoreOriginals(context) },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.5f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonOrange),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Restore", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        } else null
                    )

                    Text(
                        text = "Saves your current settings before applying a profile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    ProfileType.values().forEach { profileType ->
                        val profile = DeviceControlEngine.getProfileDefinition(profileType)
                        val isApplied = savedSystemState?.appliedProfileName == profile.displayName

                        OptimizationProfileCard(
                            profile = profile,
                            isApplied = isApplied,
                            isExpanded = expandedProfileCard == profileType,
                            onToggleExpand = {
                                expandedProfileCard = if (expandedProfileCard == profileType) null else profileType
                            },
                            onApplyClick = {
                                selectedProfileForDialog = profileType
                            }
                        )
                    }
                }
            }

            // PHASE 2: Authorized Settings Control Panel
            item {
                AuthorizedControlsPanelCard(
                    controlState = controlState,
                    capabilities = capabilities,
                    onUpdateBrightness = { mode, level -> onUpdateBrightness(context, mode, level) },
                    onUpdateTimeout = { timeoutMs -> onUpdateTimeout(context, timeoutMs) },
                    onUpdateAutoRotate = { rotate -> onUpdateAutoRotate(context, rotate) },
                    onUpdateDndFilter = { filter -> onUpdateDndFilter(context, filter) },
                    onGrantWriteSettings = {
                        try {
                            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                                data = android.net.Uri.parse("package:${context.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, "Open Settings > Apps > Special App Access > Modify System Settings", Toast.LENGTH_LONG).show()
                        }
                    },
                    onGrantDndAccess = {
                        try {
                            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, "Open Settings > Apps > Special Access > Do Not Disturb Access", Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }

            // PHASE 4: Display and Power Advisor
            item {
                DisplayPowerAdvisorCard(
                    capabilities = capabilities,
                    onOpenBatterySaverSettings = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Exception) {}
                        }
                    }
                )
            }

            // PHASE 3: Developer Options Assistant
            item {
                DeveloperOptionsAssistantCard(
                    onOpenDeveloperOptions = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                Toast.makeText(context, "Open System > Developer Options", Toast.LENGTH_LONG).show()
                            } catch (_: Exception) {}
                        }
                    }
                )
            }

            // PHASE 7: Transparency & Restoration Record
            item {
                RestoreTransparencyCard(
                    savedState = savedSystemState,
                    currentState = controlState,
                    onRestoreOriginals = { onRestoreOriginals(context) }
                )
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    selectedProfileForDialog?.let { profileType ->
        val overlayConfig by OverlayPreferences.config.collectAsState()
        val profile = DeviceControlEngine.getProfileDefinition(
            type = profileType,
            applySmoothnessBrightness = overlayConfig.smoothnessBrightnessOptIn
        )
        AlertDialog(
            onDismissRequest = { selectedProfileForDialog = null },
            containerColor = SurfaceTitaniumElevated,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = ZeroXAccentBright)
                    Text("Apply ${profile.displayName}?", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "ZeroX Boost will apply authorized system adjustments. Your original system baseline will be saved so you can revert anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    if (profileType == ProfileType.SMOOTHNESS_FOCUS) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Lock brightness at 80% (204/255)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Optional — default keeps your current brightness",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = overlayConfig.smoothnessBrightnessOptIn,
                                onCheckedChange = { enabled ->
                                    OverlayPreferences.update(context) { it.copy(smoothnessBrightnessOptIn = enabled) }
                                },
                                modifier = Modifier.testTag("smoothness_brightness_opt_in_switch")
                            )
                        }
                    }

                    HorizontalDivider(color = SurfaceTitaniumBorder)

                    Text("Settings to be changed:", style = MaterialTheme.typography.labelMedium, color = NeonGreen)
                    profile.appliedAuthorizedSettings.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(14.dp))
                            Text(item, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        }
                    }

                    if (profile.manualRecommendations.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Recommended Manual Actions:", style = MaterialTheme.typography.labelMedium, color = NeonOrange)
                        profile.manualRecommendations.forEach { item ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(14.dp))
                                Text(item, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = selectedProfileForDialog
                        selectedProfileForDialog = null
                        if (target != null) {
                            onApplyProfile(context, target) { missingPermission ->
                                Toast.makeText(context, "Permission Required: $missingPermission", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Confirm & Apply", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { selectedProfileForDialog = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
fun DeviceCapabilitiesHeaderCard(
    capabilities: DeviceCapabilities,
    onLaunchOem: () -> Unit
) {
    GameBoostHeroCard(
        accentStart = ZeroXAccentBright,
        accentEnd = MetallicSilver,
        backgroundResId = R.drawable.img_esports_pro_vip,
        rightAlignedArtwork = true,
        artworkAspectRatio = 16f / 9f,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${capabilities.manufacturer.uppercase()} ${capabilities.model}",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Android ${capabilities.androidVersion} (API ${capabilities.sdkInt})",
                    style = MaterialTheme.typography.labelMedium,
                    color = ZeroXAccentSoft
                )
            }

            StatusPillBadge(text = "${capabilities.currentRefreshRateHz.toInt()} Hz Current", color = NeonGreen, showDot = false)
        }

        HorizontalDivider(color = SurfaceTitaniumBorder)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CapChip(
                    modifier = Modifier.weight(1f),
                    label = "Supported Rates",
                    value = capabilities.supportedRefreshRates.joinToString("/") { "${it.toInt()}Hz" },
                    tint = MetallicSilver
                )
                CapChip(
                    modifier = Modifier.weight(1f),
                    label = "Battery Saver",
                    value = if (capabilities.isBatterySaverOn) "ACTIVE" else "OFF",
                    tint = if (capabilities.isBatterySaverOn) NeonOrange else NeonGreen
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CapChip(
                    modifier = Modifier.weight(1f),
                    label = "OS Thermal",
                    value = capabilities.thermalStatusDesc.substringBefore(" ("),
                    tint = if (capabilities.thermalStatusCode >= 2) NeonRed else NeonGreen
                )
                CapChip(
                    modifier = Modifier.weight(1f),
                    label = "Sustained Perf",
                    value = if (capabilities.isSustainedPerformanceSupported) "SUPPORTED" else "STANDARD",
                    tint = if (capabilities.isSustainedPerformanceSupported) ZeroXAccentBright else TextSecondary
                )
            }
        }

        val oem = capabilities.oemGamingSpace
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SurfaceTitaniumElevated,
            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (oem?.isAvailable == true) Icons.AutoMirrored.Filled.Launch else Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = if (oem?.isAvailable == true) ZeroXAccentSoft else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = if (oem?.isAvailable == true) "OEM Hub: ${oem.name}" else "Native Android Mode",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = if (oem?.isAvailable == true) "Manufacturer gaming hub detected" else "Using standard Android settings",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                if (oem?.isAvailable == true) {
                    Button(
                        onClick = onLaunchOem,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Open OEM Hub", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun CapChip(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    tint: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = TextSecondary)
            Text(value, style = TelemetryMonoStyle.copy(fontSize = 12.sp), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun OptimizationProfileCard(
    profile: OptimizationProfile,
    isApplied: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onApplyClick: () -> Unit
) {
    GameBoostSurfaceCard(
        containerColor = if (isApplied) SurfaceTitaniumElevated else SurfaceTitanium,
        borderColor = if (isApplied) ZeroXAccentBright else SurfaceTitaniumBorder,
        contentPadding = PaddingValues(14.dp)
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
                Icon(
                    imageVector = when (profile.type) {
                        ProfileType.BALANCED -> Icons.Default.Balance
                        ProfileType.SMOOTHNESS_FOCUS -> Icons.Default.Speed
                        ProfileType.BATTERY_FRIENDLY -> Icons.Default.BatterySaver
                    },
                    contentDescription = null,
                    tint = when (profile.type) {
                        ProfileType.BALANCED -> MetallicSilver
                        ProfileType.SMOOTHNESS_FOCUS -> NeonGreen
                        ProfileType.BATTERY_FRIENDLY -> NeonOrange
                    },
                    modifier = Modifier.size(22.dp)
                )

                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = profile.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        if (isApplied) {
                            StatusPillBadge(text = "ACTIVE", color = ZeroXAccentBright, showDot = false)
                        }
                    }
                    Text(text = profile.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onApplyClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isApplied) ZeroXAccent.copy(alpha = 0.2f) else ZeroXAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = if (isApplied) "Re-apply" else "Apply",
                        color = if (isApplied) ZeroXAccentSoft else Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                IconButton(onClick = onToggleExpand, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle Details",
                        tint = TextSecondary
                    )
                }
            }
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = SurfaceTitaniumBorder)

                Text("Applied Authorized Settings", style = MaterialTheme.typography.labelMedium, color = NeonGreen)
                profile.appliedAuthorizedSettings.forEach { setting ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(12.dp))
                        Text(setting, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    }
                }

                Text("Recommended Manual User Actions", style = MaterialTheme.typography.labelMedium, color = NeonOrange)
                profile.manualRecommendations.forEach { rec ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(12.dp))
                        Text(rec, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun AuthorizedControlsPanelCard(
    controlState: SystemControlState,
    capabilities: DeviceCapabilities,
    onUpdateBrightness: (Int, Int) -> Unit,
    onUpdateTimeout: (Int) -> Unit,
    onUpdateAutoRotate: (Int) -> Unit,
    onUpdateDndFilter: (Int) -> Unit,
    onGrantWriteSettings: () -> Unit,
    onGrantDndAccess: () -> Unit
) {
    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Build, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(18.dp))
                Text("System Controls", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            }
            StatusPillBadge(text = "Standard API", color = NeonGreen, showDot = false)
        }

        if (!capabilities.canWriteSettings) {
            PermissionRequestBanner(
                title = "Modify System Settings",
                description = "For brightness, timeout & rotation lock.",
                onClickGrant = onGrantWriteSettings
            )
        }

        if (!capabilities.canAccessDnd) {
            PermissionRequestBanner(
                title = "Do Not Disturb Access",
                description = "Silence alerts during gaming.",
                onClickGrant = onGrantDndAccess
            )
        }

        if (!capabilities.isIgnoringBatteryOptimizations) {
            val batteryContext = LocalContext.current
            PermissionRequestBanner(
                title = "Unrestricted Battery (Optional)",
                description = "Keeps telemetry active under Doze.",
                onClickGrant = {
                    if (!PermissionManager.openPermissionSettings(batteryContext, AppPermissionType.BATTERY_OPTIMIZATION)) {
                        Toast.makeText(
                            batteryContext,
                            "Open Settings > Apps > ZeroX Boost > Battery > Unrestricted",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            )
        }

        HorizontalDivider(color = SurfaceTitaniumBorder)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Auto-Rotate Lock", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text("Lock current screen orientation", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = controlState.autoRotate == 1,
                onCheckedChange = { isChecked -> onUpdateAutoRotate(if (isChecked) 1 else 0) },
                enabled = capabilities.canWriteSettings,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ZeroXAccent)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Screen Off Timeout", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(60000 to "1m", 120000 to "2m", 300000 to "5m", 1800000 to "30m").forEach { (ms, label) ->
                    FilterChip(
                        selected = controlState.screenTimeoutMs == ms,
                        onClick = { onUpdateTimeout(ms) },
                        enabled = capabilities.canWriteSettings,
                        label = { Text(label, fontSize = 10.5.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZeroXAccent.copy(alpha = 0.2f),
                            selectedLabelColor = ZeroXAccentSoft
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Screen Brightness", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    text = if (controlState.brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) "Auto-Brightness" else "${(controlState.brightnessLevel * 100) / 255}% Manual",
                    style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                    color = ZeroXAccentSoft
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = controlState.brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
                    onClick = { onUpdateBrightness(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, controlState.brightnessLevel) },
                    enabled = capabilities.canWriteSettings,
                    label = { Text("Auto", fontSize = 10.5.sp) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = controlState.brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                    onClick = { onUpdateBrightness(Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, controlState.brightnessLevel) },
                    enabled = capabilities.canWriteSettings,
                    label = { Text("Manual", fontSize = 10.5.sp) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (controlState.brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
                Slider(
                    value = controlState.brightnessLevel.toFloat(),
                    onValueChange = { newLevel -> onUpdateBrightness(Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, newLevel.toInt()) },
                    valueRange = 10f..255f,
                    enabled = capabilities.canWriteSettings,
                    colors = SliderDefaults.colors(thumbColor = ZeroXAccentBright, activeTrackColor = ZeroXAccent)
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("DND Filter", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    NotificationManager.INTERRUPTION_FILTER_ALL to "All",
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY to "Priority",
                    NotificationManager.INTERRUPTION_FILTER_ALARMS to "Alarms"
                ).forEach { (filter, label) ->
                    FilterChip(
                        selected = controlState.dndFilter == filter,
                        onClick = { onUpdateDndFilter(filter) },
                        enabled = capabilities.canAccessDnd,
                        label = { Text(label, fontSize = 10.5.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonGreen.copy(alpha = 0.2f),
                            selectedLabelColor = NeonGreen
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun PermissionRequestBanner(
    title: String,
    description: String,
    onClickGrant: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = NeonOrange.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = NeonOrange)
                Text(description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onClickGrant,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonOrange),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Grant", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun DisplayPowerAdvisorCard(
    capabilities: DeviceCapabilities,
    onOpenBatterySaverSettings: () -> Unit
) {
    var showHzNotes by remember { mutableStateOf(false) }

    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(18.dp))
                Text("Display & Power", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            }
            OutlinedButton(
                onClick = onOpenBatterySaverSettings,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ZeroXAccentSoft),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Power Settings", style = MaterialTheme.typography.labelSmall)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (capabilities.isBatterySaverOn) "Battery Saver ON (Caps CPU & Hz)" else "Battery Saver OFF · ${capabilities.currentRefreshRateHz.toInt()} Hz",
                style = MaterialTheme.typography.bodySmall,
                color = if (capabilities.isBatterySaverOn) NeonOrange else NeonGreen,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { showHzNotes = !showHzNotes },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(if (showHzNotes) "Hide Info" else "Hz vs FPS", fontSize = 11.sp, color = ZeroXAccentSoft)
            }
        }

        AnimatedVisibility(visible = showHzNotes) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceTitaniumElevated,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Text(
                    text = "Display Hz (${capabilities.currentRefreshRateHz.toInt()} Hz) is panel scan rate, while FPS is rendered by the game engine. High Hz will not raise a game's internal FPS cap.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
fun DeveloperOptionsAssistantCard(
    onOpenDeveloperOptions: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Code, contentDescription = null, tint = MetallicSilver, modifier = Modifier.size(18.dp))
                Column {
                    Text("Developer Options", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("Manual tuning guide", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = onOpenDeveloperOptions,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Open", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
                IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle guide",
                        tint = TextSecondary
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalDivider(color = SurfaceTitaniumBorder)

                DevOptionGuideItem(
                    title = "Window & Animator Scale (0.5x)",
                    explanation = "Speeds up system UI animations (does not affect game FPS).",
                    isRecommended = true
                )

                DevOptionGuideItem(
                    title = "Default USB: Charging Only",
                    explanation = "Prevents file-transfer popups when charging in-game.",
                    isRecommended = true
                )

                DevOptionGuideItem(
                    title = "Disable HW Overlays",
                    explanation = "Helpful only if screen-recorder overlays flicker.",
                    isRecommended = false
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NeonRed.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Avoid These Settings", style = MaterialTheme.typography.labelLarge, color = NeonRed)
                        Text(
                            "• Force 4x MSAA: Heavy GPU heat & battery drain.\n• Background Process Limit: Breaks background services.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DevOptionGuideItem(
    title: String,
    explanation: String,
    isRecommended: Boolean
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (isRecommended) Icons.Default.CheckCircle else Icons.Default.Info,
            contentDescription = null,
            tint = if (isRecommended) NeonGreen else NeonOrange,
            modifier = Modifier
                .size(16.dp)
                .padding(top = 2.dp)
        )
        Column {
            Text(title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            Text(explanation, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

@Composable
fun RestoreTransparencyCard(
    savedState: SavedSystemStateEntity?,
    currentState: SystemControlState,
    onRestoreOriginals: () -> Unit
) {
    GameBoostSurfaceCard(containerColor = SurfaceTitanium, borderColor = SurfaceTitaniumBorder) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Security, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(18.dp))
            Text("System Baseline", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        }

        if (savedState != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceTitaniumElevated,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Saved Baseline", style = MaterialTheme.typography.labelLarge, color = ZeroXAccentSoft)
                    SpecRow("Profile", savedState.appliedProfileName)
                    SpecRow("Timeout", "${savedState.originalScreenTimeoutMs / 1000}s")
                    SpecRow("Auto-Rotate", if (savedState.originalAutoRotate == 1) "ON" else "LOCKED")
                    SpecRow("Brightness", "${savedState.originalBrightnessLevel} / 255")
                }
            }

            Button(
                onClick = onRestoreOriginals,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonOrange),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Restore System Baseline", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        } else {
            Text(
                text = "No active profile. Your original settings are saved automatically when a profile is applied.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}


@Composable
fun DeviceCapabilityIntelligenceCard(
    profile: DeviceCapabilityProfile?,
    onProbe: () -> Unit,
    onOpenDeviceIq: (() -> Unit)? = null
) {
    val context = LocalContext.current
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
                Icon(Icons.Default.Memory, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(20.dp))
                Text("Device Capabilities", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            }
            if (profile != null) {
                StatusPillBadge(
                    text = profile.tier.displayName,
                    color = when (profile.tier) {
                        CapabilityTier.HIGH_PERFORMANCE -> NeonGreen
                        CapabilityTier.BALANCED -> ZeroXAccentBright
                        CapabilityTier.LOW_END -> NeonOrange
                        CapabilityTier.UNKNOWN -> TextMuted
                    },
                    showDot = true
                )
            }
        }

        if (profile == null) {
            Text("Checking device hardware...", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            PrimaryGradientButton(
                text = "Check Hardware",
                icon = Icons.Default.Search,
                onClick = onProbe
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            SpecRow("SoC", "${profile.cpu.socManufacturer} ${profile.cpu.socModel} (${profile.cpu.availableProcessors} Cores)")
            SpecRow("RAM", profile.ram.summary)
            SpecRow("GPU Renderer", profile.gpu.glRenderer ?: "Not Available / Offscreen EGL")
            SpecRow("Vulkan Level", profile.gpu.vulkanHardwareLevel)
            SpecRow("Display", profile.display.summary)
            SpecRow("Thermal API", profile.thermal.summary)
            SpecRow("Confidence", "${profile.confidenceScore}% (${profile.classificationEvidence.size} signals)")

            if (profile.oemGamingApps.any { it.isAvailable }) {
                HorizontalDivider(color = SurfaceTitaniumBorder)
                Text("Detected OEM Features", style = MaterialTheme.typography.labelMedium, color = ZeroXAccentSoft)
                profile.oemGamingApps.filter { it.isAvailable }.forEach { oem ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(oem.name, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text(oem.packageName, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        OutlinedButton(
                            onClick = {
                                val launched = OemGamingLauncher.launchOemTool(context, oem)
                                if (!launched) {
                                    Toast.makeText(context, OemGamingLauncher.getGuidanceForOem(oem), Toast.LENGTH_LONG).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Launch", fontSize = 10.sp)
                        }
                    }
                }
            }

            HorizontalDivider(color = SurfaceTitaniumBorder)
            var showOemGuidance by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { showOemGuidance = !showOemGuidance }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Battery & Background Restrictions",
                    style = MaterialTheme.typography.labelMedium,
                    color = ZeroXAccentSoft
                )
                Icon(
                    imageVector = if (showOemGuidance) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = ZeroXAccentSoft,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (showOemGuidance) {
                Surface(
                    color = SurfaceTitanium.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Why background services may stop:",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "On devices with 2–4 GB of RAM, strict manufacturer battery management may close background overlays. Allowing unrestricted battery usage helps keep the HUD running during games, though it can slightly increase standby drain.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            "Xiaomi / Redmi / POCO devices:\n" +
                            "• Set Battery Saver to 'No restrictions' in App Info.\n" +
                            "• Enable 'Autostart' in Security app > Permissions.\n" +
                            "• Allow 'Display pop-up windows while running in the background'.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 10.5.sp
                        )
                        Text(
                            "Samsung devices:\n" +
                            "• Settings > Battery > Background usage limits > Add ZeroX Boost to 'Never sleeping apps'.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 10.5.sp
                        )
                        Text(
                            "Note: Keep system security features turned on. Background services can still be stopped by the system when memory is low.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            fontSize = 9.sp
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        })
                                    } catch (_: Exception) {}
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Battery Saver Settings", fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
            if (onOpenDeviceIq != null) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenDeviceIq,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("device_control_open_device_iq_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MetallicSilver)
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = ZeroXAccentBright,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Full Device IQ", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
            }
        }
    }
}
