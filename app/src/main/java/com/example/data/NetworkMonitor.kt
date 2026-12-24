package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.*
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import androidx.annotation.VisibleForTesting
import kotlin.math.abs

data class NetworkStats(
    val isConnected: Boolean = false,
    val connectionType: String = "Disconnected",
    val wifiBandLabel: String? = null, // e.g., "5 GHz", "2.4 GHz", "6 GHz" when reported by OS
    val pingMs: Int = -1, // Gateway Connection Latency (8.8.8.8:53)
    val secondaryPingMs: Int = -1, // Secondary Test Endpoint Latency (1.1.1.1:53)
    val minPingMs: Int = -1,
    val maxPingMs: Int = -1,
    val jitterMs: Int = 0,
    val dnsResolutionMs: Long = -1L,
    val packetLossPercent: Int = 0,
    val timeoutCount: Int = 0,
    val connectionSuccessRate: Float = 100f,
    val signalQuality: String = "Unknown",
    val stabilityRating: String = "Not Tested",
    val downloadSpeedMbps: Float = 0f,
    val uploadSpeedMbps: Float = 0f,
    val isDownloadMeasured: Boolean = false,
    val isUploadMeasured: Boolean = false,
    val linkDownstreamEstMbps: Float? = null,
    val linkUpstreamEstMbps: Float? = null,
    val throughputNote: String = "Run HTTP download probe to measure payload transfer rate (no upload probe server)",
    val testTargetNote: String = "Measures gateway/resolver TCP handshake latency (8.8.8.8:53 & 1.1.1.1:53), not specific game-match servers."
)

data class NetworkHistoryRecord(
    val id: String,
    val timestamp: Long,
    val connectionType: String,
    val avgPingMs: Int,
    val jitterMs: Int,
    val packetLossPercent: Int = 0,
    val downloadMbps: Float,
    val uploadMbps: Float,
    val rating: String
)

object NetworkMonitor {

    private val networkHistory = mutableListOf<NetworkHistoryRecord>()

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var getNetworkStatsCountForTesting: Int = 0

    fun getNetworkStats(context: Context): NetworkStats {
        getNetworkStatsCountForTesting++
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(network)

        if (network == null || caps == null) {
            return NetworkStats(
                isConnected = false,
                connectionType = "Offline",
                wifiBandLabel = null,
                pingMs = -1,
                signalQuality = "None",
                stabilityRating = "No Internet"
            )
        }

        val isConnected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val type = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data / Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        val wifiBand = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
        ) {
            try {
                val info = caps.transportInfo as? android.net.wifi.WifiInfo
                val freq = info?.frequency ?: -1
                when {
                    freq in 2400..2500 -> "2.4 GHz"
                    freq in 4900..5900 -> "5 GHz"
                    freq in 5925..7125 -> "6 GHz"
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val signal = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val downstreamKbps = caps.linkDownstreamBandwidthKbps
                val bandPart = if (wifiBand != null) " $wifiBand" else ""
                if (downstreamKbps > 0) "Wi-Fi$bandPart (Link est. ${downstreamKbps / 1000} Mbps)" else "Wi-Fi$bandPart Connected"
            }
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular Data Active"
            else -> "Standard"
        }

        val linkDownEst = caps.linkDownstreamBandwidthKbps.takeIf { it > 0 }?.let { it / 1000f }
        val linkUpEst = caps.linkUpstreamBandwidthKbps.takeIf { it > 0 }?.let { it / 1000f }

        return NetworkStats(
            isConnected = isConnected,
            connectionType = type,
            wifiBandLabel = wifiBand,
            signalQuality = signal,
            stabilityRating = if (isConnected) "Idle" else "Offline",
            linkDownstreamEstMbps = linkDownEst,
            linkUpstreamEstMbps = linkUpEst
        )
    }

    /**
     * Measures real gateway/resolver TCP connectivity (8.8.8.8:53 & 1.1.1.1:53),
     * DNS resolution timing, RFC 3393 jitter variance, packet loss, and timeouts.
     */
    suspend fun measureAdvancedDiagnostics(): NetworkBurstResult = withContext(Dispatchers.IO) {
        val samples = mutableListOf<Int>()
        var timeouts = 0
        var dnsTime = -1L

        // Real DNS resolution timing (monotonic clock immune to NTP/clock shifts)
        val dnsStart = android.os.SystemClock.elapsedRealtime()
        try {
            InetAddress.getByName("dns.google")
            dnsTime = (android.os.SystemClock.elapsedRealtime() - dnsStart).coerceAtLeast(1L)
        } catch (_: Exception) {
            dnsTime = -1L
        }

        // 5-burst TCP handshake test to primary resolver (8.8.8.8:53)
        for (i in 1..5) {
            val startTime = android.os.SystemClock.elapsedRealtime()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("8.8.8.8", 53), 1500)
                }
                val duration = (android.os.SystemClock.elapsedRealtime() - startTime).toInt().coerceAtLeast(1)
                samples.add(duration)
            } catch (_: Exception) {
                timeouts++
            }
        }

        // Secondary test-server TCP handshake (1.1.1.1:53)
        val secondaryPing = try {
            val start = android.os.SystemClock.elapsedRealtime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress("1.1.1.1", 53), 1500)
            }
            (android.os.SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            -1
        }

        val totalAttempts = 5
        val successCount = samples.size
        val successRate = (successCount.toFloat() / totalAttempts.toFloat()) * 100f
        val packetLoss = ((timeouts.toFloat() / totalAttempts.toFloat()) * 100).toInt()

        if (samples.isEmpty()) {
            return@withContext NetworkBurstResult(
                avgPing = -1,
                secondaryPing = secondaryPing,
                minPing = -1,
                maxPing = -1,
                jitter = 0,
                dnsTimeMs = dnsTime,
                packetLossPercent = 100,
                timeoutCount = timeouts,
                successRate = 0f,
                rating = "Offline / Connection Timeout"
            )
        }

        val avg = samples.average().toInt()
        val min = samples.minOrNull() ?: avg
        val max = samples.maxOrNull() ?: avg

        val jitter = if (samples.size > 1) {
            var diffSum = 0
            for (i in 1 until samples.size) {
                diffSum += abs(samples[i] - samples[i - 1])
            }
            diffSum / (samples.size - 1)
        } else {
            0
        }

        val rating = when {
            avg in 1..40 && jitter <= 8 && packetLoss == 0 -> "Excellent Connection Stability"
            avg in 41..85 && jitter <= 20 && packetLoss <= 20 -> "Good Gaming Stability"
            else -> "Unstable Latency (Jitter / Packet Loss Risk)"
        }

        NetworkBurstResult(
            avgPing = avg,
            secondaryPing = secondaryPing,
            minPing = min,
            maxPing = max,
            jitter = jitter,
            dnsTimeMs = dnsTime,
            packetLossPercent = packetLoss,
            timeoutCount = timeouts,
            successRate = successRate,
            rating = rating
        )
    }

    /**
     * Real HTTP download throughput measurement using a compact public test payload.
     * Upload throughput is never fabricated from ConnectivityManager's theoretical
     * linkUpstreamBandwidthKbps; OS link capacity estimates are returned separately.
     */
    suspend fun runSpeedTest(
        context: Context? = null,
        onProgress: (Float) -> Unit,
        isActive: () -> Boolean
    ): SpeedTestResult = withContext(Dispatchers.IO) {
        if (!isActive()) {
            return@withContext SpeedTestResult(
                downloadMbps = 0f,
                uploadMbps = 0f,
                isCancelled = true,
                note = "Cancelled"
            )
        }

        var measuredDownMbps = 0f
        var isDownloadMeasured = false
        var note = "HTTP download probe completed."

        onProgress(0.15f)
        try {
            // Measure real HTTPS download throughput over a compact public payload
            val url = URL("https://speed.cloudflare.com/__down?bytes=250000")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 6000
                requestMethod = "GET"
                useCaches = false
            }
            val startNs = System.nanoTime()
            var totalBytes = 0L
            try {
                conn.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (isActive()) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        val prog = (0.15f + (totalBytes / 250000f) * 0.65f).coerceIn(0.15f, 0.80f)
                        onProgress(prog)
                    }
                }
            } finally {
                conn.disconnect()
            }
            val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
            if (isActive() && totalBytes > 0 && elapsedSec > 0.0) {
                val bitsPerSec = (totalBytes * 8.0) / elapsedSec
                measuredDownMbps = (bitsPerSec / 1_000_000.0).toFloat()
                isDownloadMeasured = measuredDownMbps > 0f
            }
        } catch (_: Exception) {
            measuredDownMbps = 0f
            isDownloadMeasured = false
            note = "HTTP download probe unavailable (offline or blocked)."
        }

        onProgress(0.9f)
        // Read ConnectivityManager theoretical link capacity strictly as separate metadata,
        // NEVER substituting it for measured upload/download transfer speeds.
        var linkDownEst: Float? = null
        var linkUpEst: Float? = null
        if (context != null && isActive()) {
            try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
                linkUpEst = caps?.linkUpstreamBandwidthKbps?.takeIf { it > 0 }?.let { it / 1000f }
                linkDownEst = caps?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }?.let { it / 1000f }
            } catch (_: Exception) {}
        }

        val finalNote = when {
            isDownloadMeasured && linkUpEst != null ->
                "Download measured via HTTP payload. Upload not measured (no upload probe server); OS upstream link cap est: ~${linkUpEst.toInt()} Mbps."
            isDownloadMeasured ->
                "Download measured via live HTTP payload fetch. Upload throughput is not measured."
            linkDownEst != null || linkUpEst != null ->
                "HTTP download probe failed or offline. OS link capacity estimates are not measured speeds."
            else -> note
        }

        onProgress(1.0f)
        SpeedTestResult(
            downloadMbps = String.format(java.util.Locale.US, "%.1f", measuredDownMbps).toFloat(),
            uploadMbps = 0f,
            isCancelled = !isActive(),
            note = finalNote,
            isDownloadMeasured = isDownloadMeasured,
            isUploadMeasured = false,
            linkDownstreamEstMbps = linkDownEst,
            linkUpstreamEstMbps = linkUpEst
        )
    }

    fun getHistory(): List<NetworkHistoryRecord> = networkHistory.toList()

    fun setHistory(records: List<NetworkHistoryRecord>) {
        networkHistory.clear()
        networkHistory.addAll(records.take(30))
    }

    fun addHistoryRecord(record: NetworkHistoryRecord) {
        networkHistory.add(0, record)
        if (networkHistory.size > 30) networkHistory.removeAt(networkHistory.size - 1)
    }

    @VisibleForTesting
    internal var pingStabilityOverrideForTesting: NetworkBurstResult? = null

    internal fun hasPingStabilityOverride(): Boolean = pingStabilityOverrideForTesting != null

    fun resetForTesting() {
        pingStabilityOverrideForTesting = null
        networkHistory.clear()
    }

    suspend fun measurePingStability(): NetworkBurstResult {
        pingStabilityOverrideForTesting?.let { return it }
        return measureAdvancedDiagnostics()
    }
}

data class NetworkBurstResult(
    val avgPing: Int,
    val secondaryPing: Int = -1,
    val minPing: Int,
    val maxPing: Int,
    val jitter: Int,
    val dnsTimeMs: Long,
    val packetLossPercent: Int,
    val timeoutCount: Int,
    val successRate: Float,
    val rating: String
)

data class SpeedTestResult(
    val downloadMbps: Float,
    val uploadMbps: Float,
    val isCancelled: Boolean,
    val note: String = "",
    val isDownloadMeasured: Boolean = false,
    val isUploadMeasured: Boolean = false,
    val linkDownstreamEstMbps: Float? = null,
    val linkUpstreamEstMbps: Float? = null
)
