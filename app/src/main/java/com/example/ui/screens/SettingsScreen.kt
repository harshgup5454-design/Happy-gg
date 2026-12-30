package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.ads.AdConsentStatus
import com.example.ads.AdLoadStatus
import com.example.ads.AdManager
import com.example.ads.AdMobConfig
import com.example.ads.AdScreenLocation
import com.example.ads.AdSdkInitStatus
import com.example.ads.GoogleAdMobManager
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.ui.components.*
import com.example.ui.theme.*
import com.google.android.gms.ads.AdRequest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatAdLoadWallTime(wallTimeMs: Long?): String {
    if (wallTimeMs == null || wallTimeMs <= 0L) return "Never"
    return try {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(wallTimeMs))
    } catch (_: Throwable) {
        "Recorded"
    }
}

private fun formatPipelineTelemetryLine(
    adState: com.example.ads.AdManagerState,
    location: AdScreenLocation
): String {
    val diag = adState.diagnosticsFor(location)
    val pipelineState = adState.evaluatePlacementPipelineState(location)
    val codePart = diag.lastErrorCode?.let { code ->
        val domainPart = diag.lastErrorDomain?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        " · Err $code$domainPart"
    }.orEmpty()
    val retryPart = if (diag.retryAttempt > 0) {
        val retryTime = diag.nextRetryWallTimeMs?.let { " @ ${formatAdLoadWallTime(it)}" }.orEmpty()
        " · Retry #${diag.retryAttempt}$retryTime"
    } else ""
    val viewSize = if (diag.adViewWidthPx > 0 || diag.adViewHeightPx > 0) {
        "${diag.adViewWidthPx}x${diag.adViewHeightPx}px"
    } else "0px"
    return "  └ State ${pipelineState.code}: ${pipelineState.label} · Req ${if (diag.adRequestCreated) "Y" else "N"}/${if (diag.adRequestSubmitted) "Y" else "N"} (${diag.lastRequestResult}) · Att ${if (diag.adViewAttachedToWindow) "Y" else "N"} $viewSize · Box ${if (diag.containerVisible) "Vis" else "Hid"} ${diag.containerHeightPx}px$codePart$retryPart"
}

@Composable
fun SettingsScreen(
    overlayConfig: OverlayConfig = OverlayConfig(),
    adManager: AdManager = GoogleAdMobManager,
    lowEndModeState: LowEndModeState = LowEndModeManager.state.collectAsState().value,
    selfBenchmarkReport: SelfOverheadBenchmarkReport? = null,
    onUpdateOverlayConfig: ((OverlayConfig) -> OverlayConfig) -> Unit = {},
    onSelectLowEndPreference: (LowEndModePreference) -> Unit = {},
    onRunSelfBenchmark: () -> Unit = {},
    onNavigateToPremium: () -> Unit = {},
    onOpenPermissionCenter: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenHelpFaq: () -> Unit = {},
    onOpenProfile: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val adState by adManager.adState.collectAsState()
    val entitlement by MembershipManager.entitlement.collectAsState()
    var showPrivacyPolicyDialog by remember { mutableStateOf(false) }
    var privacyActionFeedback by remember { mutableStateOf<String?>(null) }
    var themeGateFeedback by remember { mutableStateOf<String?>(null) }
    var overlayActionFeedback by remember { mutableStateOf<String?>(null) }

    fun readOverlayPerm(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun readNotificationPerm(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

    var canDrawOverlay by remember { mutableStateOf(readOverlayPerm()) }
    var hasNotificationPerm by remember { mutableStateOf(readNotificationPerm()) }
    var permissionAudit by remember { mutableStateOf(PermissionManager.auditPermissions(context, activity)) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPerm = granted
        permissionAudit = PermissionManager.auditPermissions(context, activity)
    }

    val serviceRunningState by GamingOverlayService.isServiceRunning.collectAsState()
    val lastOverlayError by GamingOverlayService.lastOverlayError.collectAsState()
    val overlayLogs by GamingOverlayService.diagnosticLogs.collectAsState()
    var showLogsExpanded by remember { mutableStateOf(false) }
    val companionController = rememberGamingCompanionController()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlay = readOverlayPerm()
                hasNotificationPerm = readNotificationPerm()
                permissionAudit = PermissionManager.auditPermissions(context, activity)
                if (canDrawOverlay) {
                    overlayActionFeedback = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    GameBoostAppBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                GameBoostScreenHeader(
                    title = "Settings",
                    subtitle = "HUD overlay, permissions & app preferences",
                    icon = Icons.Default.Settings,
                    iconTint = ZeroXSkyBlue,
                    trailingContent = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedIconButton(
                                onClick = onOpenProfile,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("settings_profile_button"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ZeroXSkyBlue.copy(alpha = 0.50f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = "Player Profile",
                                    tint = ZeroXSkyBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            OutlinedButton(
                                onClick = onNavigateToPremium,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_pro_button"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.50f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberWarning)
                            ) {
                                Icon(Icons.Default.Stars, contentDescription = "ZeroX Boost Pro", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (entitlement.isPremium) "Pro Active" else "ZeroX Pro",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_SETTINGS,
                    title = "Customize ZeroX",
                    message = "Manage permissions, overlay appearance, Low-End Mode, and safe session preferences anytime.",
                    accentColor = ZeroXSkyBlue
                )
            }

            // Permission Center Card
            item {
                GameBoostSurfaceCard(
                    modifier = Modifier.testTag("settings_permission_center_card"),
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
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ZeroXAccent.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.40f)),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Security, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(19.dp))
                                }
                            }
                            Column {
                                Text(
                                    text = "Permissions",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${permissionAudit.grantedCount}/${permissionAudit.totalApplicableCount} granted",
                                    color = if (permissionAudit.hasOverlayPermission) NeonGreen else NeonOrange,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenPermissionCenter,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_permission_center_button")
                        ) {
                            Text(
                                text = "Manage",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // Floating Sidebar Service Card
            item {
                GameBoostSurfaceCard(
                    contentPadding = PaddingValues(14.dp),
                    hudCornerAccent = if (serviceRunningState) ZeroXAccentBright else null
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
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = (if (canDrawOverlay) ZeroXAccentBright else NeonOrange).copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, (if (canDrawOverlay) ZeroXAccentBright else NeonOrange).copy(alpha = 0.35f)),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.Layers,
                                        contentDescription = null,
                                        tint = if (canDrawOverlay) ZeroXAccentBright else NeonOrange,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Overlay",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (canDrawOverlay) "Granted" else "Required",
                                    color = if (canDrawOverlay) NeonGreen else NeonOrange,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        if (!canDrawOverlay) {
                            Button(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        val opened = PermissionManager.openPermissionSettings(
                                            context,
                                            AppPermissionType.OVERLAY
                                        )
                                        if (!opened) {
                                            overlayActionFeedback = "Open Android Settings > Apps > Display over other apps."
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_overlay_grant_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent)
                            ) {
                                Text(text = "Grant", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPerm) {
                        HorizontalDivider(color = SurfaceTitaniumBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Notifications", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text("Session and reminder alerts", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            TextButton(
                                onClick = {
                                    PermissionManager.markNotificationPermissionRequested(context)
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Allow", color = ZeroXAccentSoft, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (canDrawOverlay) {
                        HorizontalDivider(color = SurfaceTitaniumBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = "Sidebar", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    text = if (serviceRunningState) "Active" else "Off",
                                    color = if (serviceRunningState) NeonGreen else TextSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(
                                checked = serviceRunningState,
                                modifier = Modifier.testTag("settings_overlay_service_switch"),
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        val res = GamingOverlayService.startOverlay(context)
                                        overlayActionFeedback = if (res.started) null else res.reason
                                        if (!res.started && !readOverlayPerm() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            canDrawOverlay = false
                                        }
                                    } else {
                                        GamingOverlayService.stopOverlayFromUserControl(context)
                                        overlayActionFeedback = null
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = ZeroXAccent,
                                    uncheckedTrackColor = SurfaceTitaniumVariant
                                )
                            )
                        }
                    }

                    val visibleError = overlayActionFeedback ?: lastOverlayError
                    if (!visibleError.isNullOrBlank()) {
                        Text(
                            text = visibleError,
                            color = NeonOrange,
                            fontSize = 11.sp,
                            modifier = Modifier.testTag("settings_overlay_error_text")
                        )
                    }
                }
            }

            item { SectionLabel("Sidebar", accentColor = ZeroXAccentBright) }

            // Overlay Appearance & Trigger Customization Card
            item {
                GameBoostSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = "Position", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Top", "Center", "Bottom").forEach { pos ->
                                FilterChip(
                                    selected = overlayConfig.triggerPosition == pos,
                                    onClick = { onUpdateOverlayConfig { it.copy(triggerPosition = pos) } },
                                    label = { Text(pos) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ZeroXAccent.copy(alpha = 0.24f),
                                        selectedLabelColor = ZeroXAccentSoft
                                    )
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = "Width", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(16 to "Slim", 24 to "Standard", 32 to "Wide").forEach { (width, label) ->
                                FilterChip(
                                    selected = overlayConfig.triggerWidthDp == width,
                                    onClick = { onUpdateOverlayConfig { it.copy(triggerWidthDp = width) } },
                                    label = { Text(label, fontSize = 11.5.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ZeroXAccent.copy(alpha = 0.24f),
                                        selectedLabelColor = ZeroXAccentSoft
                                    )
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Theme",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("Cyan", "Purple", "Green", "OLED").forEach { accent ->
                                val isProTheme = accent != "Cyan"
                                val isUnlocked = !isProTheme || entitlement.allowOverlayTheming
                                val swatchColor = when (accent) {
                                    "Cyan" -> NeonCyan
                                    "Purple" -> NeonPurple
                                    "Green" -> NeonGreen
                                    else -> ZeroXAccentBright
                                }
                                FilterChip(
                                    selected = overlayConfig.accentTheme == accent,
                                    onClick = {
                                        if (isUnlocked) {
                                            themeGateFeedback = null
                                            onUpdateOverlayConfig { it.copy(accentTheme = accent) }
                                        } else {
                                            themeGateFeedback = "$accent requires ZeroX Pro."
                                        }
                                    },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = if (isProTheme && !entitlement.allowOverlayTheming) "$accent Pro" else accent,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ZeroXAccent.copy(alpha = 0.24f),
                                        selectedLabelColor = ZeroXAccentSoft
                                    )
                                )
                            }
                        }
                        if (!themeGateFeedback.isNullOrBlank()) {
                            Text(
                                text = themeGateFeedback.orEmpty(),
                                color = AmberWarning,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Opacity", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            Text(
                                text = "${(overlayConfig.panelOpacity * 100).toInt()}%",
                                style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                                color = TextPrimary
                            )
                        }
                        Slider(
                            value = overlayConfig.panelOpacity,
                            onValueChange = { alpha -> onUpdateOverlayConfig { it.copy(panelOpacity = alpha) } },
                            valueRange = 0.5f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = ZeroXAccentBright,
                                activeTrackColor = ZeroXAccent
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Compact HUD", style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = overlayConfig.defaultCompactMode,
                            onCheckedChange = { compact -> onUpdateOverlayConfig { it.copy(defaultCompactMode = compact) } },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ZeroXAccent,
                                uncheckedTrackColor = SurfaceTitaniumVariant
                            )
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = "Break Reminder", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(30, 45, 60).forEach { mins ->
                                FilterChip(
                                    selected = overlayConfig.longSessionReminderMinutes == mins,
                                    onClick = { onUpdateOverlayConfig { it.copy(longSessionReminderMinutes = mins) } },
                                    label = { Text("${mins}m") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ZeroXAccent.copy(alpha = 0.24f),
                                        selectedLabelColor = ZeroXAccentSoft
                                    )
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = SurfaceTitaniumBorder)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Overlay Logs", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        TextButton(
                            onClick = { showLogsExpanded = !showLogsExpanded },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(if (showLogsExpanded) "Hide" else "View (${overlayLogs.size})", color = ZeroXAccentSoft, fontSize = 12.sp)
                        }
                    }

                    if (showLogsExpanded) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = GlassSteel,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (overlayLogs.isEmpty()) {
                                    Text("No events recorded.", color = TextMuted, fontSize = 11.sp)
                                } else {
                                    overlayLogs.take(12).forEach { entry ->
                                        Text(entry, style = TelemetryMonoStyle.copy(fontSize = 10.sp), color = TextPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            gamingCompanionItems(companionController)

            item { SectionLabel("Privacy", accentColor = MetallicSilver) }

            // Privacy & Consent Card
            item {
                GameBoostSurfaceCard {
                    Text(
                        text = "Privacy & Ads",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = if (entitlement.isPremium) {
                            "Pro Active (Sponsored cards hidden) · ${adState.consentStatusMessage} · ${adState.sdkStatusMessage}"
                        } else {
                            "${adState.consentStatusMessage} · ${adState.sdkStatusMessage}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ZeroXShadedButton(
                            text = "Privacy Policy",
                            onClick = { showPrivacyPolicyDialog = true },
                            tone = ZeroXButtonTone.STEEL_DARK,
                            fontSize = 12.sp,
                            cornerRadius = 11.dp,
                            bevelDepth = 2.5.dp,
                            horizontalPadding = 10.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_privacy_policy_button")
                        )

                        ZeroXShadedButton(
                            text = "Ad Consent",
                            onClick = {
                                val act = context.findActivity()
                                if (act != null && adState.isPrivacyOptionsRequired) {
                                    adManager.showPrivacyOptionsForm(act) { err ->
                                        privacyActionFeedback = err ?: "Preferences updated."
                                    }
                                } else {
                                    privacyActionFeedback = if (adState.isPrivacyOptionsRequired) {
                                        "Open this option from the main Settings screen."
                                    } else {
                                        "Not required in your region."
                                    }
                                }
                            },
                            tone = ZeroXButtonTone.STEEL_DARK,
                            fontSize = 12.sp,
                            cornerRadius = 11.dp,
                            bevelDepth = 2.5.dp,
                            horizontalPadding = 10.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_ad_privacy_options_button")
                        )
                    }

                    if (!privacyActionFeedback.isNullOrBlank()) {
                        Text(
                            text = privacyActionFeedback.orEmpty(),
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }

                    // Read-only live AdMob status visible in both debug & release builds
                    val effectiveSdkStatus = if (adState.isSdkInitialized) AdSdkInitStatus.INITIALIZED else adState.sdkInitStatus
                    val effectiveConsentStatus = if (adState.canRequestAds) AdConsentStatus.GRANTED else adState.consentStatus
                    val homeDiag = adState.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD)
                    val reportsDiag = adState.diagnosticsFor(AdScreenLocation.REPORTS_BANNER)
                    val nativeDiag = adState.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED)
                    val otherLocations = listOf(
                        AdScreenLocation.GAME_SPACE to "Games",
                        AdScreenLocation.TOOLS_HUB to "Tools",
                        AdScreenLocation.AIM_TRAINER to "Aim",
                        AdScreenLocation.BENCHMARK_LAB to "Lab",
                        AdScreenLocation.DEVICE_DIAGNOSTICS to "Scan",
                        AdScreenLocation.NETWORK_TOOLS to "Net"
                    )
                    val activeOtherSummary = otherLocations.mapNotNull { (loc, label) ->
                        val d = adState.diagnosticsFor(loc)
                        if (d.status != AdLoadStatus.IDLE || d.requestsCount > 0 || !d.suppressionReason.isNullOrBlank()) {
                            "$label: ${d.status.name} (Req ${d.requestsCount}/Ok ${d.loadedCount}/NF ${d.noFillCount}/Err ${d.failedCount})"
                        } else null
                    }
                    val activeSuppressions = buildList {
                        homeDiag.suppressionReason?.let { add("Home: $it") }
                        reportsDiag.suppressionReason?.let { add("Reports: $it") }
                        nativeDiag.suppressionReason?.let { add("Native: $it") }
                        otherLocations.forEach { (loc, label) ->
                            adState.diagnosticsFor(loc).suppressionReason?.let { add("$label: $it") }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = GlassSteel,
                        border = BorderStroke(1.dp, SurfaceTitaniumBorder.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_ad_status_summary")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            val sdkReleaseLabel = when (effectiveSdkStatus) {
                                AdSdkInitStatus.INITIALIZED -> if (adState.totalAdaptersCount > 0 && adState.readyAdaptersCount == 0) {
                                    "Ready (0/${adState.totalAdaptersCount} adapters)"
                                } else {
                                    "Ready"
                                }
                                AdSdkInitStatus.INITIALIZING -> "Initializing"
                                AdSdkInitStatus.FAILED -> "Failed"
                                AdSdkInitStatus.PENDING -> "Pending"
                            }
                            val consentReleaseLabel = when (effectiveConsentStatus) {
                                AdConsentStatus.GRANTED -> "OK"
                                AdConsentStatus.CHECKING -> "Checking"
                                AdConsentStatus.NOT_GRANTED -> "Not Granted"
                                AdConsentStatus.ERROR -> "Error"
                                AdConsentStatus.PENDING -> "Pending"
                            }
                            val netLabel = when {
                                !adState.isNetworkAvailable -> "Offline"
                                adState.isNetworkValidated -> "Online"
                                else -> "Unvalidated"
                            }
                            val homeEligible = adState.evaluatePlacementEligibility(AdScreenLocation.HOME_DASHBOARD, entitlement.isPremium) == null
                            val reportsEligible = adState.evaluatePlacementEligibility(AdScreenLocation.REPORTS_BANNER, entitlement.isPremium) == null
                            val nativeEligible = adState.evaluatePlacementEligibility(AdScreenLocation.REPORTS_NATIVE_SPONSORED, entitlement.isPremium) == null
                            val lastGlobalLoadMs = listOfNotNull(
                                homeDiag.lastSuccessfulLoadWallTimeMs,
                                reportsDiag.lastSuccessfulLoadWallTimeMs,
                                nativeDiag.lastSuccessfulLoadWallTimeMs,
                                *otherLocations.mapNotNull { (loc, _) ->
                                    adState.diagnosticsFor(loc).lastSuccessfulLoadWallTimeMs
                                }.toTypedArray()
                            ).maxOrNull()

                            Text(
                                text = "Ad Status · SDK: $sdkReleaseLabel · Consent: $consentReleaseLabel · Net: $netLabel",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = TextSecondary
                            )
                            Text(
                                text = "Session: ${adState.appSessionId} · Last Successful Load: ${formatAdLoadWallTime(lastGlobalLoadMs)}",
                                style = TelemetryMonoStyle.copy(fontSize = 9.sp),
                                color = if (lastGlobalLoadMs != null) NeonGreen else TextMuted
                            )
                            Text(
                                text = "Home: ${homeDiag.status.name} (Req ${homeDiag.requestsCount} · Ok ${homeDiag.loadedCount} · NoFill ${homeDiag.noFillCount} · Err ${homeDiag.failedCount})",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = MetallicSilver
                            )
                            Text(
                                text = "  └ Eligible: ${if (homeEligible) "Yes" else "No"} · Last Load: ${formatAdLoadWallTime(homeDiag.lastSuccessfulLoadWallTimeMs)} · ${adState.describePlacementDisplayReason(AdScreenLocation.HOME_DASHBOARD, entitlement.isPremium)}",
                                style = TelemetryMonoStyle.copy(fontSize = 8.5.sp),
                                color = TextMuted,
                                lineHeight = 12.sp
                            )
                            Text(
                                text = formatPipelineTelemetryLine(adState, AdScreenLocation.HOME_DASHBOARD),
                                style = TelemetryMonoStyle.copy(fontSize = 8.sp),
                                color = TextMuted,
                                lineHeight = 11.sp
                            )
                            Text(
                                text = "Reports: ${reportsDiag.status.name} (Req ${reportsDiag.requestsCount} · Ok ${reportsDiag.loadedCount} · NoFill ${reportsDiag.noFillCount} · Err ${reportsDiag.failedCount})",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = MetallicSilver
                            )
                            Text(
                                text = "  └ Eligible: ${if (reportsEligible) "Yes" else "No"} · Last Load: ${formatAdLoadWallTime(reportsDiag.lastSuccessfulLoadWallTimeMs)} · ${adState.describePlacementDisplayReason(AdScreenLocation.REPORTS_BANNER, entitlement.isPremium)}",
                                style = TelemetryMonoStyle.copy(fontSize = 8.5.sp),
                                color = TextMuted,
                                lineHeight = 12.sp
                            )
                            Text(
                                text = formatPipelineTelemetryLine(adState, AdScreenLocation.REPORTS_BANNER),
                                style = TelemetryMonoStyle.copy(fontSize = 8.sp),
                                color = TextMuted,
                                lineHeight = 11.sp
                            )
                            Text(
                                text = "Native: ${nativeDiag.status.name} (Req ${nativeDiag.requestsCount} · Ok ${nativeDiag.loadedCount} · NoFill ${nativeDiag.noFillCount} · Err ${nativeDiag.failedCount})",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = MetallicSilver
                            )
                            Text(
                                text = "  └ Eligible: ${if (nativeEligible) "Yes" else "No"} · Last Load: ${formatAdLoadWallTime(nativeDiag.lastSuccessfulLoadWallTimeMs)} · ${adState.describePlacementDisplayReason(AdScreenLocation.REPORTS_NATIVE_SPONSORED, entitlement.isPremium)}",
                                style = TelemetryMonoStyle.copy(fontSize = 8.5.sp),
                                color = TextMuted,
                                lineHeight = 12.sp
                            )
                            Text(
                                text = formatPipelineTelemetryLine(adState, AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                                style = TelemetryMonoStyle.copy(fontSize = 8.sp),
                                color = TextMuted,
                                lineHeight = 11.sp
                            )
                            if (activeOtherSummary.isNotEmpty()) {
                                Text(
                                    text = "Other: ${activeOtherSummary.joinToString(" · ")}",
                                    style = TelemetryMonoStyle.copy(fontSize = 9.sp),
                                    color = TextMuted
                                )
                            }
                            Text(
                                text = "All Placements Total: Req ${adState.totalRequestsCount} · Ok ${adState.totalLoadedCount} · NoFill ${adState.noFillCount} · Err ${adState.failedCount}",
                                style = TelemetryMonoStyle.copy(fontSize = 9.sp),
                                color = TextMuted
                            )
                            if (activeSuppressions.isNotEmpty()) {
                                Text(
                                    text = "Suppressed · ${activeSuppressions.joinToString(" | ")}",
                                    color = ZeroXAccentSoft,
                                    fontSize = 9.5.sp,
                                    lineHeight = 13.sp
                                )
                            } else if (!adState.lastSuppressionReason.isNullOrBlank()) {
                                Text(
                                    text = "Suppressed: ${adState.lastSuppressionReason}",
                                    color = ZeroXAccentSoft,
                                    fontSize = 9.5.sp,
                                    lineHeight = 13.sp
                                )
                            }
                            if (!homeDiag.lastErrorMessage.isNullOrBlank() || homeDiag.lastErrorCode != null) {
                                val homeIsNoFill = homeDiag.lastErrorIsNoFill ||
                                    homeDiag.lastErrorCode == AdRequest.ERROR_CODE_NO_FILL
                                Text(
                                    text = buildString {
                                        append(if (homeIsNoFill) "Home Inventory Note (NO_FILL)" else "Home App/SDK Error")
                                        homeDiag.lastErrorCode?.let { append(" [$it]") }
                                        append(": ")
                                        append(homeDiag.lastErrorMessage ?: if (homeIsNoFill) "No inventory available" else "Unknown load error")
                                    },
                                    color = if (homeIsNoFill) AmberWarning else ErrorRedBright,
                                    fontSize = 9.5.sp,
                                    lineHeight = 13.sp
                                )
                            }
                            if (!adState.lastAdError.isNullOrBlank() || adState.lastErrorCode != null) {
                                val globalIsNoFill = adState.isLastGlobalErrorNoFill()
                                Text(
                                    text = buildString {
                                        append(if (globalIsNoFill) "Last Inventory Note (NO_FILL)" else "Last App/SDK Error")
                                        adState.lastErrorCode?.let { append(" [$it]") }
                                        append(": ")
                                        append(adState.lastAdError ?: if (globalIsNoFill) "No inventory available" else "Unknown load error")
                                    },
                                    color = if (globalIsNoFill) AmberWarning else ErrorRedBright,
                                    fontSize = 9.5.sp,
                                    lineHeight = 13.sp
                                )
                            }
                            TextButton(
                                onClick = {
                                    val act = context.findActivity()
                                    if (act != null) {
                                        adManager.refreshNetworkStatus(context)
                                        adManager.retryConsentAndSdkFlow(act)
                                        privacyActionFeedback = "Refreshing ad status..."
                                    } else {
                                        privacyActionFeedback = "Activity unavailable."
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_refresh_ads_button")
                            ) {
                                Text(
                                    text = "Refresh Ad Status",
                                    color = ZeroXAccentSoft,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Developer AdMob Diagnostics & Live Status Section (Debug builds only)
            if (BuildConfig.DEBUG) {
                item {
                    val effectiveSdkStatus = if (adState.isSdkInitialized) AdSdkInitStatus.INITIALIZED else adState.sdkInitStatus
                    val effectiveConsentStatus = if (adState.canRequestAds) AdConsentStatus.GRANTED else adState.consentStatus
                    val homeDiag = adState.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD)
                    val reportsDiag = adState.diagnosticsFor(AdScreenLocation.REPORTS_BANNER)
                    val nativeDiag = adState.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED)
                    val otherDiags = listOf(
                        AdScreenLocation.GAME_SPACE to "Games",
                        AdScreenLocation.TOOLS_HUB to "Tools",
                        AdScreenLocation.AIM_TRAINER to "Aim",
                        AdScreenLocation.BENCHMARK_LAB to "Lab",
                        AdScreenLocation.DEVICE_DIAGNOSTICS to "Scan",
                        AdScreenLocation.NETWORK_TOOLS to "Net"
                    ).mapNotNull { (loc, label) ->
                        val d = adState.diagnosticsFor(loc)
                        if (d.status != AdLoadStatus.IDLE || d.requestsCount > 0 || !d.suppressionReason.isNullOrBlank()) {
                            "$label: ${d.status.name} (${d.requestsCount}/${d.loadedCount}/${d.noFillCount}/${d.failedCount})"
                        } else null
                    }

                    GameBoostSurfaceCard(
                        modifier = Modifier.testTag("settings_admob_diagnostics_card")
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
                                Icon(Icons.Default.BugReport, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "AdMob Diagnostics & Status",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            StatusPillBadge(
                                text = if (adState.isTestMode) "TEST MODE" else "PRODUCTION",
                                color = if (adState.isTestMode) NeonGreen else TextSecondary,
                                showDot = false
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("SDK:", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            val sdkLabel = when (effectiveSdkStatus) {
                                AdSdkInitStatus.INITIALIZED -> if (adState.totalAdaptersCount > 0) {
                                    "Initialized (${adState.readyAdaptersCount}/${adState.totalAdaptersCount} ready)"
                                } else {
                                    "Initialized (Core SDK)"
                                }
                                AdSdkInitStatus.INITIALIZING -> "Initializing"
                                AdSdkInitStatus.FAILED -> "Failed"
                                AdSdkInitStatus.PENDING -> "Pending"
                            }
                            Text(
                                text = sdkLabel,
                                color = when (effectiveSdkStatus) {
                                    AdSdkInitStatus.INITIALIZED -> NeonGreen
                                    AdSdkInitStatus.FAILED -> ErrorRedBright
                                    else -> NeonOrange
                                },
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Consent:", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            val consentLabel = when (effectiveConsentStatus) {
                                AdConsentStatus.GRANTED -> "Ready"
                                AdConsentStatus.CHECKING -> "Checking"
                                AdConsentStatus.NOT_GRANTED -> "Not Granted"
                                AdConsentStatus.ERROR -> "Error"
                                AdConsentStatus.PENDING -> "Pending"
                            }
                            Text(
                                text = consentLabel,
                                color = if (effectiveConsentStatus == AdConsentStatus.GRANTED) NeonGreen else NeonOrange,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Network:", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            val netDebugLabel = when {
                                !adState.isNetworkAvailable -> "Offline"
                                adState.isNetworkValidated -> "Online (Validated)"
                                else -> "Online (Unvalidated)"
                            }
                            Text(
                                text = netDebugLabel,
                                color = if (adState.isNetworkAvailable) NeonGreen else ErrorRedBright,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("All Slots Total:", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Text(
                                text = "Req ${adState.totalRequestsCount} · Ok ${adState.totalLoadedCount} · NoFill ${adState.noFillCount} · Err ${adState.failedCount}",
                                style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                                color = TextPrimary
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Home: ${homeDiag.status.name} (Req ${homeDiag.requestsCount} · Ok ${homeDiag.loadedCount} · NoFill ${homeDiag.noFillCount} · Err ${homeDiag.failedCount})",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = MetallicSilver
                            )
                            Text(
                                text = "Reports: ${reportsDiag.status.name} (Req ${reportsDiag.requestsCount} · Ok ${reportsDiag.loadedCount} · NoFill ${reportsDiag.noFillCount} · Err ${reportsDiag.failedCount})",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = MetallicSilver
                            )
                            Text(
                                text = "Native: ${nativeDiag.status.name} (Req ${nativeDiag.requestsCount} · Ok ${nativeDiag.loadedCount} · NoFill ${nativeDiag.noFillCount} · Err ${nativeDiag.failedCount})",
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = MetallicSilver
                            )
                            if (otherDiags.isNotEmpty()) {
                                Text(
                                    text = "Other: ${otherDiags.joinToString(" · ")}",
                                    style = TelemetryMonoStyle.copy(fontSize = 9.sp),
                                    color = TextMuted
                                )
                            }
                        }

                        if (!adState.lastAdError.isNullOrBlank() || adState.lastErrorCode != null) {
                            val globalIsNoFill = adState.isLastGlobalErrorNoFill()
                            val boxColor = if (globalIsNoFill) AmberWarning else NeonRed
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = boxColor.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, boxColor.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = buildString {
                                        append(if (globalIsNoFill) "Last Inventory Note (NO_FILL)" else "Last App/SDK Error")
                                        adState.lastErrorCode?.let { append(" [$it]") }
                                        append(": ")
                                        append(adState.lastAdError ?: "Unknown load error")
                                    },
                                    color = if (globalIsNoFill) AmberWarning else ErrorRedBright,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        ZeroXShadedButton(
                            text = "Retry SDK",
                            icon = Icons.Default.Refresh,
                            tone = ZeroXButtonTone.CRIMSON_EMBER,
                            fontSize = 12.5.sp,
                            cornerRadius = 11.dp,
                            bevelDepth = 3.dp,
                            onClick = {
                                val act = context.findActivity()
                                if (act != null) {
                                    adManager.retryConsentAndSdkFlow(act)
                                    privacyActionFeedback = "Retrying SDK initialization..."
                                } else {
                                    privacyActionFeedback = "Activity unavailable."
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_retry_admob_button")
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(GlassSteel, RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(text = "App: ${AdMobConfig.currentAppId}", color = TextSecondary, fontSize = 10.sp)
                            Text(text = "Banner: ${AdMobConfig.currentBannerAdUnitId}", color = TextSecondary, fontSize = 10.sp)
                            Text(text = "Native: ${AdMobConfig.currentNativeAdUnitId}", color = TextSecondary, fontSize = 10.sp)
                        }

                        ZeroXShadedButton(
                            text = if (adState.isTestMode) "Use Production IDs" else "Use Test IDs",
                            tone = ZeroXButtonTone.CYAN_PULSE,
                            fontSize = 12.sp,
                            cornerRadius = 11.dp,
                            bevelDepth = 2.5.dp,
                            onClick = {
                                val isTest = adManager.toggleAdMobTestMode()
                                privacyActionFeedback = if (isTest) "Test ads enabled" else "Production ads enabled"
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_toggle_test_mode_button")
                        )
                    }
                }
            }

            item { SectionLabel("Low-End Mode & Self-Overhead", accentColor = ZeroXAccentBright) }

            item {
                GameBoostSurfaceCard(
                    modifier = Modifier.testTag("settings_low_end_mode_card"),
                    hudCornerAccent = if (lowEndModeState.isActive) NeonGreen else null
                ) {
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
                                text = "Low-End Device Mode (2–4 GB RAM)",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = lowEndModeState.tierReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPillBadge(
                            text = if (lowEndModeState.isActive) "ACTIVE" else "STANDARD",
                            color = if (lowEndModeState.isActive) NeonGreen else MetallicSilver,
                            showDot = lowEndModeState.isActive
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            LowEndModePreference.AUTO to "Auto",
                            LowEndModePreference.FORCE_ON to "Force On",
                            LowEndModePreference.FORCE_OFF to "Force Off"
                        ).forEach { (pref, label) ->
                            val selected = lowEndModeState.preference == pref
                            OutlinedButton(
                                onClick = { onSelectLowEndPreference(pref) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_low_end_pref_${pref.name}"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) ZeroXAccentBright else SurfaceTitaniumBorderBright
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) ZeroXAccent.copy(alpha = 0.22f) else Color.Transparent,
                                    contentColor = if (selected) TextPrimary else TextSecondary
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (lowEndModeState.suspendedOptionalFeatures.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "Reduced optional visuals & cadence:",
                                style = MaterialTheme.typography.labelMedium,
                                color = ZeroXAccentSoft,
                                fontWeight = FontWeight.SemiBold
                            )
                            lowEndModeState.suspendedOptionalFeatures.forEach { note ->
                                Text("• $note", fontSize = 11.sp, color = TextSecondary)
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Preserved core features:",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                        lowEndModeState.preservedCoreFeatures.forEach { itemText ->
                            Text("• $itemText", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                }
            }

            item {
                GameBoostSurfaceCard(
                    modifier = Modifier.testTag("settings_self_benchmark_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "App Overhead Self-Benchmark",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Measures ZeroX Boost heap, CPU time & skip counters",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onRunSelfBenchmark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_run_self_benchmark_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Self-Benchmark", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    if (selfBenchmarkReport != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_self_benchmark_report"),
                            shape = RoundedCornerShape(10.dp),
                            color = GlassSteel,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Wall: ${"%.2f".format(selfBenchmarkReport.benchmarkDurationMs)} ms · Thread CPU: ${"%.2f".format(selfBenchmarkReport.threadCpuTimeDeltaMs)} ms [${selfBenchmarkReport.cpuAndWallProvenance.badgeLabel}]",
                                    style = TelemetryMonoStyle.copy(fontSize = 10.5.sp),
                                    color = NeonGreen
                                )
                                Text(
                                    text = "Java Heap: ${selfBenchmarkReport.afterSnapshot.javaHeapUsedKb} KB (Δ ${selfBenchmarkReport.javaHeapDeltaKb} KB) · Native: ${selfBenchmarkReport.afterSnapshot.nativeHeapAllocatedKb} KB [${selfBenchmarkReport.heapProvenance.badgeLabel}]",
                                    style = TelemetryMonoStyle.copy(fontSize = 10.5.sp),
                                    color = TextPrimary
                                )
                                val pssText = selfBenchmarkReport.afterSnapshot.processTotalPssKb?.let { "$it KB" } ?: "Unavailable"
                                Text(
                                    text = "Process PSS: $pssText [${selfBenchmarkReport.afterSnapshot.pssProvenance.badgeLabel}] · Proc CPU Δ: ${selfBenchmarkReport.processCpuDeltaMs} ms",
                                    style = TelemetryMonoStyle.copy(fontSize = 10.5.sp),
                                    color = TextSecondary
                                )
                                val w = selfBenchmarkReport.workloadCounters
                                Text(
                                    text = "Avoided work: Coalesced ${w.refreshStatsCoalescedSkips} · Gyro skips ${w.gyroThrottledSkips} · Notify skips ${w.overlayNotificationSkips} · Thermal reuse ${w.overlayThermalReuseSkips} · Batched DB ${w.dbBatchedProfileTransactions} · Backdrop skips ${w.lowEndBackdropBitmapsSkipped} [Measured]",
                                    fontSize = 10.sp,
                                    color = MetallicSilverMuted
                                )
                                Text(
                                    text = "[${selfBenchmarkReport.batteryImpactProvenance.badgeLabel}] ${selfBenchmarkReport.batteryImpactSummary}",
                                    fontSize = 10.sp,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            }

            item { SectionLabel("About", accentColor = ZeroXAccentBright) }

            item {
                GameBoostSurfaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenAbout,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_about_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("About", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        OutlinedButton(
                            onClick = onOpenHelpFaq,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_help_faq_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Help & FAQ", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    HorizontalDivider(color = SurfaceTitaniumBorder)

                    SettingRow(
                        icon = Icons.Default.Info,
                        title = "Version",
                        subtitle = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    )

                    SettingRow(
                        icon = Icons.Default.Security,
                        title = "Privacy",
                        subtitle = "Device telemetry stays local; ads/Pro use Google Mobile Ads, UMP & Play Billing."
                    )
                }
            }
        }
    }

    if (showPrivacyPolicyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyPolicyDialog = false },
            containerColor = SurfaceTitaniumElevated,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = "ZeroX Boost Privacy Policy",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "• Hardware telemetry, game profiles, and session logs are stored locally on your device.\n" +
                        "• ZeroX Boost does not inject game code or sell personal data.\n" +
                        "• Optional ads use Google Mobile Ads SDK & UMP consent; Pro purchases use Google Play Billing. Active sessions and the floating HUD are always ad-free.",
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { showPrivacyPolicyDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Close", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
    GamingCompanionDialogs(companionController)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(19.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}
