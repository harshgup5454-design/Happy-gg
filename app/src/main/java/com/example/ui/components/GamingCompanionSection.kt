package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.companion.CompanionNotificationType
import com.example.companion.GamingCompanionMessages
import com.example.companion.GamingCompanionNotifier
import com.example.companion.GamingCompanionPolicy
import com.example.companion.GamingCompanionPreferences
import com.example.companion.GamingCompanionScheduler
import com.example.companion.GamingCompanionSettings
import com.example.companion.formatCompanionTime
import com.example.data.PermissionManager
import com.example.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class CompanionTimeEditTarget {
    REMINDER,
    MOTIVATION,
    QUIET_START,
    QUIET_END
}

enum class PendingCompanionAction {
    ENABLE_OPT_IN_DEFAULTS,
    ENABLE_REMINDER,
    ENABLE_MOTIVATION,
    SEND_TEST
}

@Stable
class GamingCompanionController(
    val context: Context,
    val activity: Activity?,
    val scope: CoroutineScope,
    val previewSdkInt: Int,
    private val permissionLauncher: ActivityResultLauncher<String>
) {
    var settings by mutableStateOf(GamingCompanionSettings())
    var hasNotifPermission by mutableStateOf(
        GamingCompanionNotifier.hasNotificationPermission(context, previewSdkInt)
    )
    var statusFeedback by mutableStateOf<String?>(null)
    var previewMotivationIndex by mutableIntStateOf(0)
    var pendingActionAfterPermission by mutableStateOf<PendingCompanionAction?>(null)
    var showRationaleDialog by mutableStateOf(false)
    var timeEditTarget by mutableStateOf<CompanionTimeEditTarget?>(null)

    fun refreshPermissionAndSync() {
        hasNotifPermission = GamingCompanionNotifier.hasNotificationPermission(context, previewSdkInt)
        GamingCompanionScheduler.syncAllSchedules(context, settings)
    }

    fun applySettingUpdate(transform: (GamingCompanionSettings) -> GamingCompanionSettings) {
        scope.launch {
            val updated = GamingCompanionPreferences.updateSettings(context, transform)
            settings = updated
            GamingCompanionNotifier.ensureNotificationChannels(context)
            GamingCompanionScheduler.syncAllSchedules(context, updated)
        }
    }

    fun executePendingAction(action: PendingCompanionAction) {
        when (action) {
            PendingCompanionAction.ENABLE_OPT_IN_DEFAULTS -> {
                applySettingUpdate {
                    GamingCompanionSettings.optInDefaults().copy(
                        lastSentDateKey = it.lastSentDateKey,
                        dailySentCount = it.dailySentCount,
                        lastReminderSentDateKey = it.lastReminderSentDateKey,
                        lastMotivationSentDateKey = it.lastMotivationSentDateKey,
                        lastSentTimestampMs = it.lastSentTimestampMs,
                        lastMotivationMessageIndex = it.lastMotivationMessageIndex
                    )
                }
                statusFeedback = "Gaming Companion enabled (7:00 PM reminder, 5:00 PM check-in)."
            }
            PendingCompanionAction.ENABLE_REMINDER -> {
                applySettingUpdate {
                    it.copy(
                        hasOptedIn = true,
                        smartReminderEnabled = true,
                        ignoredStreakCount = 0
                    )
                }
                statusFeedback = "Smart Gaming Reminders enabled."
            }
            PendingCompanionAction.ENABLE_MOTIVATION -> {
                applySettingUpdate {
                    it.copy(
                        hasOptedIn = true,
                        dailyMotivationEnabled = true,
                        ignoredStreakCount = 0
                    )
                }
                statusFeedback = "Daily Session Check-In enabled."
            }
            PendingCompanionAction.SEND_TEST -> {
                val targetType = if (!settings.smartReminderEnabled && settings.dailyMotivationEnabled) {
                    CompanionNotificationType.DAILY_MOTIVATION
                } else {
                    CompanionNotificationType.SMART_REMINDER
                }
                val res = GamingCompanionNotifier.sendTestNotification(context, settings, targetType)
                statusFeedback = res.message
            }
        }
    }

    fun ensurePermissionThen(action: PendingCompanionAction) {
        val currentPerm = GamingCompanionNotifier.hasNotificationPermission(context, previewSdkInt)
        hasNotifPermission = currentPerm
        if (currentPerm) {
            executePendingAction(action)
        } else {
            pendingActionAfterPermission = action
            showRationaleDialog = true
        }
    }

    fun requestPermissionOrOpenSettings() {
        val permDeniedPermanently = isPermanentlyDenied()
        if (previewSdkInt >= Build.VERSION_CODES.TIRAMISU) {
            if (permDeniedPermanently) {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }.onFailure {
                    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(fallback) }
                }
            } else {
                PermissionManager.markNotificationPermissionRequested(context)
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else if (previewSdkInt >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        } else {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }

    fun isPermanentlyDenied(): Boolean {
        if (hasNotifPermission || previewSdkInt < Build.VERSION_CODES.TIRAMISU) return false
        val wasRequested = PermissionManager.wasNotificationPermissionRequested(context)
        return wasRequested && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS
        )
    }

    fun restoreDefaults() {
        scope.launch {
            val restored = GamingCompanionPreferences.restoreDefaults(context, keepOptIn = true)
            settings = restored
            GamingCompanionScheduler.syncAllSchedules(context, restored)
            statusFeedback = "Default schedule restored (7 PM reminder, 5 PM check-in, 10 PM–7 AM quiet hours)."
        }
    }
}

@Composable
fun rememberGamingCompanionController(
    previewSdkInt: Int = Build.VERSION.SDK_INT
): GamingCompanionController {
    val context = LocalContext.current
    val activity = remember(context) { context.findCompanionActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val controllerHolder = remember { arrayOfNulls<GamingCompanionController>(1) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val ctrl = controllerHolder[0] ?: return@rememberLauncherForActivityResult
        ctrl.hasNotifPermission = granted || GamingCompanionNotifier.hasNotificationPermission(context, previewSdkInt)
        val pending = ctrl.pendingActionAfterPermission
        ctrl.pendingActionAfterPermission = null
        if (ctrl.hasNotifPermission) {
            if (pending != null) {
                ctrl.executePendingAction(pending)
            } else {
                ctrl.statusFeedback = "Notifications permission granted."
                GamingCompanionScheduler.syncAllSchedules(context, ctrl.settings)
            }
        } else {
            ctrl.statusFeedback = "Notification permission denied. Reminders stay paused until allowed."
            GamingCompanionScheduler.cancelAll(context)
        }
    }

    val controller = remember(context, previewSdkInt) {
        GamingCompanionController(
            context = context,
            activity = activity,
            scope = scope,
            previewSdkInt = previewSdkInt,
            permissionLauncher = permissionLauncher
        ).also { controllerHolder[0] = it }
    }

    val flowSettings by GamingCompanionPreferences.settingsFlow(context)
        .collectAsState(initial = GamingCompanionSettings())

    LaunchedEffect(flowSettings) {
        controller.settings = flowSettings
        if (flowSettings.lastMotivationMessageIndex >= 0) {
            controller.previewMotivationIndex = flowSettings.lastMotivationMessageIndex
        }
    }

    DisposableEffect(lifecycleOwner, previewSdkInt) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                controller.refreshPermissionAndSync()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return controller
}

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.gamingCompanionItems(controller: GamingCompanionController) {
    item(key = "gaming_companion_header") {
        Box(modifier = Modifier.testTag("gaming_companion_header")) {
            SectionLabel("GAMING COMPANION", accentColor = ZeroXAccentBright)
        }
    }

    // Overview, Permission Status, Opt-In & Notification Frequency
    item(key = "gaming_companion_overview") {
        val settings = controller.settings
        val hasNotifPermission = controller.hasNotifPermission
        val isPermanentlyDenied = controller.isPermanentlyDenied()
        val areCloseTogether = GamingCompanionPolicy.areSchedulesTooClose(settings)
        var showFrequencyNotes by remember { mutableStateOf(false) }

        GameBoostSurfaceCard(
            modifier = Modifier.testTag("companion_overview_card"),
            hudCornerAccent = if (hasNotifPermission && (settings.smartReminderEnabled || settings.dailyMotivationEnabled)) {
                NeonGreen
            } else {
                ZeroXAccentBright
            }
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
                        border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.45f)),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = ZeroXAccentBright,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.gaming_companion_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.gaming_companion_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                StatusPillBadge(
                    text = when {
                        !hasNotifPermission -> "PERMISSION OFF"
                        settings.smartReminderEnabled || settings.dailyMotivationEnabled -> "ACTIVE"
                        else -> "PAUSED"
                    },
                    color = when {
                        !hasNotifPermission -> NeonOrange
                        settings.smartReminderEnabled || settings.dailyMotivationEnabled -> NeonGreen
                        else -> TextMuted
                    },
                    modifier = Modifier.testTag("companion_permission_status")
                )
            }

            if (!hasNotifPermission) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeonOrange.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Notifications Disabled",
                                style = MaterialTheme.typography.labelMedium,
                                color = NeonOrange,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isPermanentlyDenied) {
                                    "Allow notifications in Android App Settings to receive reminders."
                                } else {
                                    "Optional Android notification permission is needed for companion alerts."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                controller.pendingActionAfterPermission = if (!settings.hasOptedIn) {
                                    PendingCompanionAction.ENABLE_OPT_IN_DEFAULTS
                                } else {
                                    null
                                }
                                controller.showRationaleDialog = true
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("companion_enable_permission_button"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZeroXAccent,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Enable", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            } else if (!settings.hasOptedIn && !settings.smartReminderEnabled && !settings.dailyMotivationEnabled) {
                Button(
                    onClick = { controller.ensurePermissionThen(PendingCompanionAction.ENABLE_OPT_IN_DEFAULTS) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("companion_opt_in_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZeroXAccent,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Enable Companion", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = GlassSteel,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showFrequencyNotes = !showFrequencyNotes }
                    .testTag("companion_frequency_info")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Frequency Cap",
                            style = MaterialTheme.typography.labelMedium,
                            color = ZeroXAccentSoft,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Max ${GamingCompanionSettings.MAX_DAILY_NOTIFICATIONS}/day",
                                style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                                color = AmberWarning,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = if (showFrequencyNotes) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    AnimatedVisibility(visible = showFrequencyNotes) {
                        Text(
                            text = "• Scheduled locally on this device.\n" +
                                "• Paused during gaming sessions and spaced ${GamingCompanionSettings.MIN_SPACING_MINUTES}m apart.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    if (areCloseTogether) {
                        Text(
                            text = "Schedules staggered (${GamingCompanionSettings.MIN_SPACING_MINUTES}m gap).",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberWarning
                        )
                    }
                    if (settings.ignoredStreakCount >= GamingCompanionSettings.MAX_IGNORED_STREAK) {
                        Text(
                            text = "Auto-paused after ignored alerts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonOrange
                        )
                    }
                }
            }
        }
    }

    // 1 & 3: Smart Gaming Reminders Toggle + Time Selection
    item(key = "gaming_companion_smart_reminders") {
        val settings = controller.settings
        val hasNotifPermission = controller.hasNotifPermission

        GameBoostSurfaceCard(
            modifier = Modifier.testTag("companion_smart_reminder_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Smart Gaming Reminders",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Near ${formatCompanionTime(settings.smartReminderHour, settings.smartReminderMinute)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = settings.smartReminderEnabled && hasNotifPermission,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            controller.ensurePermissionThen(PendingCompanionAction.ENABLE_REMINDER)
                        } else {
                            controller.applySettingUpdate { it.copy(smartReminderEnabled = false) }
                            controller.statusFeedback = "Smart Gaming Reminders turned off."
                        }
                    },
                    modifier = Modifier.testTag("companion_smart_reminder_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ZeroXAccent,
                        uncheckedTrackColor = SurfaceTitaniumVariant
                    )
                )
            }

            HorizontalDivider(color = SurfaceTitaniumBorder)

            Text(
                text = "Reminder Time",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(17 to 0, 19 to 0, 21 to 0).forEach { (h, m) ->
                    val selected = settings.smartReminderHour == h && settings.smartReminderMinute == m
                    FilterChip(
                        selected = selected,
                        onClick = {
                            controller.applySettingUpdate {
                                it.copy(smartReminderHour = h, smartReminderMinute = m)
                            }
                            controller.statusFeedback = "Reminder window updated to ${formatCompanionTime(h, m)}."
                        },
                        label = { Text(formatCompanionTime(h, m), fontSize = 11.5.sp) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("companion_reminder_preset_${h}_${m}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZeroXAccent.copy(alpha = 0.25f),
                            selectedLabelColor = ZeroXAccentSoft
                        )
                    )
                }

                OutlinedButton(
                    onClick = { controller.timeEditTarget = CompanionTimeEditTarget.REMINDER },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("companion_reminder_time_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ZeroXAccentSoft)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = formatCompanionTime(settings.smartReminderHour, settings.smartReminderMinute),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    // 2 & 4: Daily Gaming Motivation Toggle + Time Selection
    item(key = "gaming_companion_daily_motivation") {
        val settings = controller.settings
        val hasNotifPermission = controller.hasNotifPermission

        GameBoostSurfaceCard(
            modifier = Modifier.testTag("companion_daily_motivation_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Daily Session Check-In",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Once daily · ${formatCompanionTime(settings.dailyMotivationHour, settings.dailyMotivationMinute)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = settings.dailyMotivationEnabled && hasNotifPermission,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            controller.ensurePermissionThen(PendingCompanionAction.ENABLE_MOTIVATION)
                        } else {
                            controller.applySettingUpdate { it.copy(dailyMotivationEnabled = false) }
                            controller.statusFeedback = "Daily Session Check-In turned off."
                        }
                    },
                    modifier = Modifier.testTag("companion_daily_motivation_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ZeroXAccent,
                        uncheckedTrackColor = SurfaceTitaniumVariant
                    )
                )
            }

            HorizontalDivider(color = SurfaceTitaniumBorder)

            Text(
                text = "Check-In Time",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(12 to 0, 17 to 0, 20 to 0).forEach { (h, m) ->
                    val selected = settings.dailyMotivationHour == h && settings.dailyMotivationMinute == m
                    FilterChip(
                        selected = selected,
                        onClick = {
                            controller.applySettingUpdate {
                                it.copy(dailyMotivationHour = h, dailyMotivationMinute = m)
                            }
                            controller.statusFeedback = "Daily check-in time set to ${formatCompanionTime(h, m)}."
                        },
                        label = { Text(formatCompanionTime(h, m), fontSize = 11.5.sp) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("companion_motivation_preset_${h}_${m}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZeroXAccent.copy(alpha = 0.25f),
                            selectedLabelColor = ZeroXAccentSoft
                        )
                    )
                }

                OutlinedButton(
                    onClick = { controller.timeEditTarget = CompanionTimeEditTarget.MOTIVATION },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("companion_motivation_time_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ZeroXAccentSoft)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = formatCompanionTime(settings.dailyMotivationHour, settings.dailyMotivationMinute),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    // 5: Quiet Hours Configuration
    item(key = "gaming_companion_quiet_hours") {
        val settings = controller.settings

        GameBoostSurfaceCard(
            modifier = Modifier.testTag("companion_quiet_hours_card")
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
                    Icon(Icons.Default.Bedtime, contentDescription = null, tint = MetallicSilver, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = "Quiet Hours",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (settings.quietHoursEnabled) {
                                "Silenced ${formatCompanionTime(settings.quietStartHour, settings.quietStartMinute)} – ${formatCompanionTime(settings.quietEndHour, settings.quietEndMinute)}"
                            } else {
                                "Quiet hours disabled"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                Switch(
                    checked = settings.quietHoursEnabled,
                    onCheckedChange = { enabled ->
                        controller.applySettingUpdate { it.copy(quietHoursEnabled = enabled) }
                        controller.statusFeedback = if (enabled) "Quiet hours enabled." else "Quiet hours disabled."
                    },
                    modifier = Modifier.testTag("companion_quiet_hours_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ZeroXAccent,
                        uncheckedTrackColor = SurfaceTitaniumVariant
                    )
                )
            }

            if (settings.quietHoursEnabled) {
                HorizontalDivider(color = SurfaceTitaniumBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { controller.timeEditTarget = CompanionTimeEditTarget.QUIET_START },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("companion_quiet_start_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Starts", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = formatCompanionTime(settings.quietStartHour, settings.quietStartMinute),
                                style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                                color = MetallicSilver,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { controller.timeEditTarget = CompanionTimeEditTarget.QUIET_END },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("companion_quiet_end_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Ends", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = formatCompanionTime(settings.quietEndHour, settings.quietEndMinute),
                                style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                                color = MetallicSilver,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    // Notification Preview Cards
    item(key = "gaming_companion_previews") {
        val settings = controller.settings

        GameBoostSurfaceCard(
            modifier = Modifier.testTag("companion_preview_cards"),
            containerColor = SurfaceTitaniumElevated
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Notification Previews",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = {
                        controller.previewMotivationIndex =
                            GamingCompanionMessages.pickNextMotivationIndex(controller.previewMotivationIndex)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("companion_shuffle_preview_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = ZeroXAccentSoft)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Next Line", fontSize = 12.sp, color = ZeroXAccentSoft)
                }
            }

            CompanionNotificationPreviewCard(
                channelBadge = "SMART REMINDER",
                accentColor = MetallicSilver,
                title = GamingCompanionMessages.buildSmartReminderTitle(0),
                body = GamingCompanionMessages.buildSmartReminderBody(
                    settings.smartReminderHour,
                    settings.smartReminderMinute
                ),
                scheduledTimeLabel = formatCompanionTime(settings.smartReminderHour, settings.smartReminderMinute)
            )

            CompanionNotificationPreviewCard(
                channelBadge = "DAILY CHECK-IN",
                accentColor = ZeroXAccentBright,
                title = "Daily Session Check-In",
                body = GamingCompanionMessages.getMotivationMessage(controller.previewMotivationIndex),
                scheduledTimeLabel = formatCompanionTime(settings.dailyMotivationHour, settings.dailyMotivationMinute)
            )
        }
    }

    // 7 & 8: Test Notification & Restore Defaults Controls
    item(key = "gaming_companion_actions") {
        GameBoostSurfaceCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { controller.ensurePermissionThen(PendingCompanionAction.SEND_TEST) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("companion_test_notification_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZeroXAccent,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Test Alert", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = { controller.restoreDefaults() },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("companion_restore_defaults_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Defaults", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (!controller.statusFeedback.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ZeroXAccent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.30f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("companion_feedback_banner")
                ) {
                    Text(
                        text = controller.statusFeedback.orEmpty(),
                        color = ZeroXAccentSoft,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GamingCompanionDialogs(controller: GamingCompanionController) {
    if (controller.showRationaleDialog) {
        val isPermDeniedPermanently = controller.isPermanentlyDenied()
        AlertDialog(
            onDismissRequest = {
                controller.showRationaleDialog = false
                controller.pendingActionAfterPermission = null
            },
            containerColor = SurfaceTitaniumElevated,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.testTag("companion_permission_rationale_dialog"),
            title = {
                Text(
                    text = "Enable Gaming Companion Alerts?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "ZeroX Boost uses optional notifications only for:\n" +
                        "• Your chosen Smart Gaming Reminder time\n" +
                        "• One daily session check-in message\n\n" +
                        "Quiet hours (10 PM – 7 AM by default) and active gaming sessions are always respected, with a cap of 2 notifications per day. Tapping an alert opens ZeroX Boost without launching games.",
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.showRationaleDialog = false
                        controller.requestPermissionOrOpenSettings()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("companion_rationale_confirm")
                ) {
                    Text(
                        text = if (isPermDeniedPermanently) "Open App Settings" else "Allow Notifications",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        controller.showRationaleDialog = false
                        controller.pendingActionAfterPermission = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("companion_rationale_cancel")
                ) {
                    Text("Not Now", color = TextSecondary)
                }
            }
        )
    }

    val activeTarget = controller.timeEditTarget
    if (activeTarget != null) {
        val settings = controller.settings
        val (initHour, initMinute, dialogTitle) = when (activeTarget) {
            CompanionTimeEditTarget.REMINDER ->
                Triple(settings.smartReminderHour, settings.smartReminderMinute, "Select Reminder Time")
            CompanionTimeEditTarget.MOTIVATION ->
                Triple(settings.dailyMotivationHour, settings.dailyMotivationMinute, "Select Check-In Time")
            CompanionTimeEditTarget.QUIET_START ->
                Triple(settings.quietStartHour, settings.quietStartMinute, "Quiet Hours Start")
            CompanionTimeEditTarget.QUIET_END ->
                Triple(settings.quietEndHour, settings.quietEndMinute, "Quiet Hours End")
        }
        val timePickerState = rememberTimePickerState(
            initialHour = initHour,
            initialMinute = initMinute,
            is24Hour = false
        )

        AlertDialog(
            onDismissRequest = { controller.timeEditTarget = null },
            containerColor = SurfaceTitaniumElevated,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.testTag("companion_time_picker_dialog"),
            title = {
                Text(
                    text = dialogTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                TimePicker(
                    state = timePickerState,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = GlassSteel,
                        selectorColor = ZeroXAccentBright,
                        timeSelectorSelectedContainerColor = ZeroXAccent.copy(alpha = 0.28f),
                        timeSelectorUnselectedContainerColor = SurfaceTitanium,
                        timeSelectorSelectedContentColor = TextPrimary,
                        timeSelectorUnselectedContentColor = TextSecondary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val h = timePickerState.hour
                        val m = timePickerState.minute
                        controller.applySettingUpdate { current ->
                            when (activeTarget) {
                                CompanionTimeEditTarget.REMINDER -> current.copy(smartReminderHour = h, smartReminderMinute = m)
                                CompanionTimeEditTarget.MOTIVATION -> current.copy(dailyMotivationHour = h, dailyMotivationMinute = m)
                                CompanionTimeEditTarget.QUIET_START -> current.copy(quietStartHour = h, quietStartMinute = m)
                                CompanionTimeEditTarget.QUIET_END -> current.copy(quietEndHour = h, quietEndMinute = m)
                            }
                        }
                        controller.statusFeedback = "$dialogTitle updated to ${formatCompanionTime(h, m)}."
                        controller.timeEditTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("companion_time_picker_confirm")
                ) {
                    Text("Save", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { controller.timeEditTarget = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun CompanionNotificationPreviewCard(
    channelBadge: String,
    accentColor: Color,
    title: String,
    body: String,
    scheduledTimeLabel: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPillBadge(text = channelBadge, color = accentColor, showDot = false)
                Text(
                    text = scheduledTimeLabel,
                    style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                    color = TextMuted
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

private tailrec fun Context.findCompanionActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findCompanionActivity()
    else -> null
}
