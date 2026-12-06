package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ConnectionAlertStatus
import com.example.data.ConnectionStabilityLevel
import com.example.ui.theme.*

@Composable
fun ConnectionAlertPill(
    status: ConnectionAlertStatus,
    isAutoAlertEnabled: Boolean,
    accentColor: Color,
    onRefreshPing: (() -> Unit)?,
    onToggleAutoAlerts: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val statusColor = when (status.level) {
        ConnectionStabilityLevel.OPTIMAL -> NeonGreen
        ConnectionStabilityLevel.ELEVATED -> NeonOrange
        ConnectionStabilityLevel.SPIKE, ConnectionStabilityLevel.OFFLINE -> ZeroXAccentBright
        ConnectionStabilityLevel.UNKNOWN -> TextMuted
    }
    val borderColor = if (status.isAlertActive) {
        statusColor.copy(alpha = 0.65f)
    } else {
        SurfaceTitaniumBorder
    }
    val containerColor = if (status.isAlertActive) {
        statusColor.copy(alpha = 0.11f)
    } else {
        SurfaceTitanium.copy(alpha = 0.90f)
    }

    val transportIcon = when {
        status.level == ConnectionStabilityLevel.OFFLINE -> Icons.Default.WifiOff
        status.transportLabel.contains("Mobile", ignoreCase = true) -> Icons.Default.SignalCellularAlt
        else -> Icons.Default.Wifi
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = onRefreshPing != null) { onRefreshPing?.invoke() }
            .testTag("overlay_connection_alert_pill"),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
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
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Icon(
                        imageVector = transportIcon,
                        contentDescription = status.transportLabel,
                        tint = if (status.isAlertActive) statusColor else accentColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = status.transportLabel,
                        color = TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = status.latencyLabel,
                        style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                        color = if (status.isAlertActive) statusColor else NeonPurpleBright,
                        maxLines = 1
                    )
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = statusColor.copy(alpha = 0.16f),
                        border = BorderStroke(0.8.dp, statusColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = status.level.badgeLabel,
                            color = statusColor,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (onToggleAutoAlerts != null) {
                        IconButton(
                            onClick = { onToggleAutoAlerts(!isAutoAlertEnabled) },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("overlay_ping_alert_toggle")
                        ) {
                            Icon(
                                imageVector = if (isAutoAlertEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                                contentDescription = if (isAutoAlertEnabled) "Disable live ping alerts" else "Enable live ping alerts",
                                tint = if (isAutoAlertEnabled) accentColor else TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    } else if (onRefreshPing != null) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh ping",
                            tint = TextMuted,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            if (status.isAlertActive) {
                Text(
                    text = buildString {
                        append(status.alertHeadline)
                        if (!status.advice.isNullOrBlank()) {
                            append(" — ")
                            append(status.advice)
                        }
                    },
                    color = statusColor,
                    fontSize = 8.5.sp,
                    lineHeight = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("overlay_connection_alert_message")
                )
            }
        }
    }
}
