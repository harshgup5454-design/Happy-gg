package com.example.data

enum class ConnectionStabilityLevel(val badgeLabel: String) {
    OPTIMAL("Stable"),
    ELEVATED("Elevated"),
    SPIKE("Spike Alert"),
    OFFLINE("Offline"),
    UNKNOWN("Checking")
}

data class ConnectionAlertStatus(
    val level: ConnectionStabilityLevel = ConnectionStabilityLevel.UNKNOWN,
    val transportLabel: String = "Checking",
    val latencyLabel: String = "N/A",
    val alertHeadline: String = "Tap to probe latency",
    val advice: String? = null,
    val isAlertActive: Boolean = false
)

/**
 * Evaluates live gateway ping, jitter, packet loss, and transport type
 * for the Gaming Sidebar's Live Ping & Connection Alert Pill.
 */
object ConnectionAlertEngine {

    const val ELEVATED_PING_THRESHOLD_MS = 85
    const val SPIKE_PING_THRESHOLD_MS = 140
    const val ELEVATED_JITTER_THRESHOLD_MS = 15
    const val SPIKE_JITTER_THRESHOLD_MS = 30

    fun evaluate(
        isConnected: Boolean,
        connectionType: String,
        wifiBandLabel: String?,
        pingMs: Int,
        jitterMs: Int,
        packetLossPercent: Int = 0
    ): ConnectionAlertStatus {
        val compactTransport = when {
            !isConnected || connectionType.equals("Offline", ignoreCase = true) -> "Offline"
            connectionType.contains("Wi-Fi", ignoreCase = true) ->
                if (!wifiBandLabel.isNullOrBlank()) "Wi-Fi • $wifiBandLabel" else "Wi-Fi"
            connectionType.contains("Cellular", ignoreCase = true) ||
                connectionType.contains("Mobile", ignoreCase = true) -> "Mobile"
            connectionType.contains("Ethernet", ignoreCase = true) -> "Ethernet"
            else -> connectionType.ifBlank { "Online" }
        }

        if (!isConnected || connectionType.equals("Offline", ignoreCase = true)) {
            return ConnectionAlertStatus(
                level = ConnectionStabilityLevel.OFFLINE,
                transportLabel = "Offline",
                latencyLabel = "No Net",
                alertHeadline = "Connection offline",
                advice = "Reconnect Wi-Fi or Mobile Data before starting a match.",
                isAlertActive = true
            )
        }

        if (pingMs < 0) {
            return ConnectionAlertStatus(
                level = ConnectionStabilityLevel.UNKNOWN,
                transportLabel = compactTransport,
                latencyLabel = "N/A",
                alertHeadline = "Latency not measured",
                advice = null,
                isAlertActive = false
            )
        }

        val latencyText = if (jitterMs > 0) "${pingMs}ms ±${jitterMs}ms" else "${pingMs}ms"

        if (packetLossPercent >= 25) {
            return ConnectionAlertStatus(
                level = ConnectionStabilityLevel.SPIKE,
                transportLabel = compactTransport,
                latencyLabel = latencyText,
                alertHeadline = "Packet loss ($packetLossPercent%)",
                advice = if (wifiBandLabel == "2.4 GHz") {
                    "Switch to 5 GHz Wi-Fi or move closer to your router."
                } else {
                    "Move closer to your router or pause background downloads."
                },
                isAlertActive = true
            )
        }

        if (pingMs >= SPIKE_PING_THRESHOLD_MS || jitterMs >= SPIKE_JITTER_THRESHOLD_MS) {
            val headline = if (jitterMs >= SPIKE_JITTER_THRESHOLD_MS && pingMs < SPIKE_PING_THRESHOLD_MS) {
                "Jitter spike (±${jitterMs}ms)"
            } else {
                "Ping spike (${pingMs}ms)"
            }
            val advice = when {
                wifiBandLabel == "2.4 GHz" -> "2.4 GHz interference likely — try 5 GHz Wi-Fi."
                compactTransport == "Mobile" -> "Cellular latency fluctuating — check signal bars."
                else -> "High variance detected — pause downloads or check Wi-Fi range."
            }
            return ConnectionAlertStatus(
                level = ConnectionStabilityLevel.SPIKE,
                transportLabel = compactTransport,
                latencyLabel = latencyText,
                alertHeadline = headline,
                advice = advice,
                isAlertActive = true
            )
        }

        if (pingMs >= ELEVATED_PING_THRESHOLD_MS || jitterMs >= ELEVATED_JITTER_THRESHOLD_MS) {
            return ConnectionAlertStatus(
                level = ConnectionStabilityLevel.ELEVATED,
                transportLabel = compactTransport,
                latencyLabel = latencyText,
                alertHeadline = "Moderate latency (${pingMs}ms)",
                advice = "Playable, but minor ping variance may occur.",
                isAlertActive = true
            )
        }

        return ConnectionAlertStatus(
            level = ConnectionStabilityLevel.OPTIMAL,
            transportLabel = compactTransport,
            latencyLabel = latencyText,
            alertHeadline = "Connection stable",
            advice = null,
            isAlertActive = false
        )
    }
}
