package com.example.export

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceStats
import com.example.data.ManualFpsValidator
import com.example.data.TelemetrySnapshot
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ReportCardProvenance(val label: String) {
    MEASURED("Measured"),
    ESTIMATED("Estimated"),
    USER_REPORTED("User-Reported"),
    UNAVAILABLE("Unavailable")
}

enum class ReportCardAccent {
    NEUTRAL,
    POSITIVE,
    WARNING,
    CRITICAL,
    CRIMSON,
    MUTED
}

data class ReportCardMetricItem(
    val title: String,
    val primaryValue: String,
    val secondaryDetail: String,
    val provenance: ReportCardProvenance,
    val accent: ReportCardAccent = ReportCardAccent.NEUTRAL
)

data class ReportCardContentModel(
    val brandTitle: String,
    val cardSubtitle: String,
    val gameTitle: String,
    val sessionLabel: String,
    val sessionDateText: String,
    val statusBadgeText: String,
    val isThrottled: Boolean,
    val graphicsSummary: String,
    val metrics: List<ReportCardMetricItem>,
    val userReportedFpsCard: ReportCardMetricItem?,
    val tempSnapshots: List<Float>,
    val deviceSummary: String,
    val disclaimerText: String
)

sealed class ReportCardExportResult {
    data class Success(
        val file: File,
        val contentUri: Uri,
        val shareIntent: Intent,
        val chooserIntent: Intent,
        val contentModel: ReportCardContentModel
    ) : ReportCardExportResult()

    data class Failure(
        val userMessage: String,
        val cause: Throwable? = null
    ) : ReportCardExportResult()
}

object ReportCardExporter {

    const val CARD_WIDTH = 1080
    const val CARD_HEIGHT = 1350
    const val REPORT_CARDS_DIR = "report_cards"
    const val MAX_CACHED_FILES = 5
    const val STALE_FILE_AGE_MS = 24L * 60L * 60L * 1000L

    fun buildContentModel(
        report: BenchmarkSessionReport,
        deviceStats: DeviceStats? = null
    ): ReportCardContentModel {
        val timestampMs = when {
            report.endTimeMs > 0L -> report.endTimeMs
            report.startTimeMs > 0L -> report.startTimeMs
            else -> 0L
        }
        val dateText = if (timestampMs > 0L) {
            SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.US).format(Date(timestampMs))
        } else {
            "Date Unavailable"
        }

        val durationText = formatDuration(report.durationSeconds)
        val durationMetric = ReportCardMetricItem(
            title = "SESSION DURATION",
            primaryValue = durationText,
            secondaryDetail = report.graphicsSettings.takeIf { it.isNotBlank() } ?: "Standard profile",
            provenance = if (report.durationSeconds > 0) {
                ReportCardProvenance.MEASURED
            } else {
                ReportCardProvenance.UNAVAILABLE
            },
            accent = if (report.durationSeconds > 0) ReportCardAccent.NEUTRAL else ReportCardAccent.MUTED
        )

        val batteryMetric = buildBatteryMetric(report)
        val tempMetric = buildTemperatureMetric(report)
        val thermalMetric = buildThermalMetric(report, deviceStats)
        val networkMetric = buildNetworkMetric(report)
        val memoryMetric = buildMemoryMetric(report)

        val validUserFps = report.userReportedFps?.takeIf {
            !it.isNaN() && !it.isInfinite() && it > 0f
        }
        val userFpsCard = validUserFps?.let { fps ->
            ReportCardMetricItem(
                title = "USER-REPORTED FPS",
                primaryValue = "${ManualFpsValidator.formatFps(fps)} FPS",
                secondaryDetail = "Entered manually (e.g. Game Turbo) · Not measured by ZeroX",
                provenance = ReportCardProvenance.USER_REPORTED,
                accent = ReportCardAccent.CRIMSON
            )
        }

        val tempTrend = report.snapshots
            .sortedBy(TelemetrySnapshot::elapsedSeconds)
            .map { it.batteryTempC }
            .filter { !it.isNaN() && it > 0f }

        val refreshRateHz = report.displayRefreshRateHz.takeIf { it > 0f }?.toInt()
            ?: deviceStats?.displayRefreshRate?.takeIf { it > 0f }?.toInt()
        val deviceSummary = buildString {
            append(deviceStats?.deviceModel?.takeIf { it.isNotBlank() } ?: "Android Device")
            if (deviceStats != null && deviceStats.androidVersion.isNotBlank()) {
                append(" · Android ${deviceStats.androidVersion}")
            }
            if (refreshRateHz != null) {
                append(" · ${refreshRateHz} Hz")
            }
        }

        return ReportCardContentModel(
            brandTitle = "ZeroX BOOST",
            cardSubtitle = "SESSION PERFORMANCE REPORT",
            gameTitle = report.gameTitle.ifBlank { "Gaming Session" },
            sessionLabel = report.sessionLabel.ifBlank { "Benchmark Run" },
            sessionDateText = dateText,
            statusBadgeText = if (report.throttlingObserved) "THROTTLED" else "THERMAL STABLE",
            isThrottled = report.throttlingObserved,
            graphicsSummary = report.graphicsSettings.ifBlank { "Graphics preset unspecified" },
            metrics = listOf(
                durationMetric,
                batteryMetric,
                tempMetric,
                thermalMetric,
                networkMetric,
                memoryMetric
            ),
            userReportedFpsCard = userFpsCard,
            tempSnapshots = tempTrend,
            deviceSummary = deviceSummary,
            disclaimerText = "Measured metrics use device sensors & network probes. Battery drain is estimated. ZeroX Boost never fabricates FPS."
        )
    }

    private fun buildBatteryMetric(report: BenchmarkSessionReport): ReportCardMetricItem {
        val start = report.startBatteryLevel
        val end = report.endBatteryLevel
        if (start <= 0 || end <= 0 || start > 100 || end > 100) {
            return ReportCardMetricItem(
                title = "BATTERY & EST. DRAIN",
                primaryValue = "Unavailable",
                secondaryDetail = "Battery telemetry not recorded",
                provenance = ReportCardProvenance.UNAVAILABLE,
                accent = ReportCardAccent.MUTED
            )
        }
        if (end > start) {
            val gained = end - start
            return ReportCardMetricItem(
                title = "BATTERY & EST. DRAIN",
                primaryValue = "$start% → $end%",
                secondaryDetail = "Charging (+$gained%) · Discharge unavailable",
                provenance = ReportCardProvenance.UNAVAILABLE,
                accent = ReportCardAccent.WARNING
            )
        }
        val drain = start - end
        val rateText = if (report.durationSeconds > 0) {
            val perHr = (drain.toFloat() / report.durationSeconds.toFloat()) * 3600f
            String.format(Locale.US, "Est. -%d%% (%.1f%%/hr)", drain, perHr)
        } else {
            "Est. -${drain}% (Duration N/A)"
        }
        return ReportCardMetricItem(
            title = "BATTERY & EST. DRAIN",
            primaryValue = "$start% → $end%",
            secondaryDetail = rateText,
            provenance = ReportCardProvenance.ESTIMATED,
            accent = if (drain >= 10) ReportCardAccent.WARNING else ReportCardAccent.NEUTRAL
        )
    }

    private fun buildTemperatureMetric(report: BenchmarkSessionReport): ReportCardMetricItem {
        if (report.peakTempC <= 0f || report.peakTempC.isNaN()) {
            return ReportCardMetricItem(
                title = "PEAK BATTERY TEMP",
                primaryValue = "Unavailable",
                secondaryDetail = "Temperature sensor unavailable",
                provenance = ReportCardProvenance.UNAVAILABLE,
                accent = ReportCardAccent.MUTED
            )
        }
        val detail = if (report.startTempC > 0f && !report.startTempC.isNaN()) {
            val delta = report.peakTempC - report.startTempC
            String.format(Locale.US, "Start %.1f°C (%+.1f°C)", report.startTempC, delta)
        } else {
            "Peak measured battery temperature"
        }
        val accent = when {
            report.peakTempC >= 42f -> ReportCardAccent.CRITICAL
            report.peakTempC >= 39f -> ReportCardAccent.WARNING
            else -> ReportCardAccent.POSITIVE
        }
        return ReportCardMetricItem(
            title = "PEAK BATTERY TEMP",
            primaryValue = String.format(Locale.US, "%.1f°C", report.peakTempC),
            secondaryDetail = detail,
            provenance = ReportCardProvenance.MEASURED,
            accent = accent
        )
    }

    private fun buildThermalMetric(
        report: BenchmarkSessionReport,
        deviceStats: DeviceStats?
    ): ReportCardMetricItem {
        val status = report.peakThermalStatus.trim()
        val hasStatus = status.isNotEmpty() &&
            !status.equals("Unknown", ignoreCase = true) &&
            !status.equals("Unavailable", ignoreCase = true) &&
            !status.equals("N/A", ignoreCase = true)

        val headroomText = when {
            deviceStats == null -> null
            deviceStats.isThermalHeadroomSupported && deviceStats.thermalHeadroom >= 0f -> {
                val pct = (deviceStats.thermalHeadroom * 100f).toInt().coerceIn(0, 100)
                "Headroom $pct%"
            }
            else -> "Headroom API unsupported"
        }

        if (!hasStatus) {
            return ReportCardMetricItem(
                title = "THERMAL OBSERVATION",
                primaryValue = "Unavailable",
                secondaryDetail = headroomText ?: "OS thermal status unavailable",
                provenance = ReportCardProvenance.UNAVAILABLE,
                accent = ReportCardAccent.MUTED
            )
        }

        val detail = buildString {
            append(if (report.throttlingObserved) "OS throttling observed" else "No throttling observed")
            if (headroomText != null) {
                append(" · ")
                append(headroomText)
            }
        }
        return ReportCardMetricItem(
            title = "THERMAL OBSERVATION",
            primaryValue = status,
            secondaryDetail = detail,
            provenance = ReportCardProvenance.MEASURED,
            accent = if (report.throttlingObserved) ReportCardAccent.CRITICAL else ReportCardAccent.POSITIVE
        )
    }

    private fun buildNetworkMetric(report: BenchmarkSessionReport): ReportCardMetricItem {
        if (report.avgPingMs < 0) {
            return ReportCardMetricItem(
                title = "NETWORK PING & JITTER",
                primaryValue = "Unavailable",
                secondaryDetail = "Offline or network probe unavailable",
                provenance = ReportCardProvenance.UNAVAILABLE,
                accent = ReportCardAccent.MUTED
            )
        }
        val jitterDetail = if (report.avgJitterMs >= 0) {
            "Jitter ${report.avgJitterMs} ms"
        } else {
            "Jitter Unavailable"
        }
        val accent = when {
            report.avgPingMs > 120 || report.avgJitterMs > 25 -> ReportCardAccent.WARNING
            else -> ReportCardAccent.POSITIVE
        }
        return ReportCardMetricItem(
            title = "NETWORK PING & JITTER",
            primaryValue = "${report.avgPingMs} ms",
            secondaryDetail = jitterDetail,
            provenance = ReportCardProvenance.MEASURED,
            accent = accent
        )
    }

    private fun buildMemoryMetric(report: BenchmarkSessionReport): ReportCardMetricItem {
        if (report.minAvailRamGb <= 0f || report.minAvailRamGb.isNaN()) {
            return ReportCardMetricItem(
                title = "FREE RAM FLOOR",
                primaryValue = "Unavailable",
                secondaryDetail = "Memory telemetry not recorded",
                provenance = ReportCardProvenance.UNAVAILABLE,
                accent = ReportCardAccent.MUTED
            )
        }
        val detail = if (report.avgAvailRamGb > 0f && !report.avgAvailRamGb.isNaN()) {
            String.format(Locale.US, "Avg %.1f GB free", report.avgAvailRamGb)
        } else {
            "Minimum free RAM observed"
        }
        return ReportCardMetricItem(
            title = "FREE RAM FLOOR",
            primaryValue = String.format(Locale.US, "%.1f GB", report.minAvailRamGb),
            secondaryDetail = detail,
            provenance = ReportCardProvenance.MEASURED,
            accent = ReportCardAccent.NEUTRAL
        )
    }

    fun cleanupStaleReportCards(
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = STALE_FILE_AGE_MS,
        maxFilesToKeep: Int = MAX_CACHED_FILES,
        excludeFileName: String? = null
    ): Int {
        val dir = File(cacheDir, REPORT_CARDS_DIR)
        if (!dir.exists() || !dir.isDirectory) return 0
        val files = dir.listFiles()?.filter { it.isFile } ?: return 0
        var deletedCount = 0
        val remaining = mutableListOf<File>()

        for (file in files) {
            if (excludeFileName != null && file.name == excludeFileName) {
                remaining.add(file)
                continue
            }
            val isTmp = file.name.endsWith(".tmp")
            val isTooOld = (nowMs - file.lastModified()) > maxAgeMs
            if (isTmp || isTooOld) {
                if (file.delete()) {
                    deletedCount++
                } else {
                    remaining.add(file)
                }
            } else {
                remaining.add(file)
            }
        }

        if (maxFilesToKeep >= 0 && remaining.size > maxFilesToKeep) {
            val candidates = remaining
                .filter { excludeFileName == null || it.name != excludeFileName }
                .sortedBy { it.lastModified() }
            var excess = remaining.size - maxFilesToKeep
            for (oldFile in candidates) {
                if (excess <= 0) break
                if (oldFile.delete()) {
                    deletedCount++
                    excess--
                }
            }
        }
        return deletedCount
    }

    suspend fun exportReportCard(
        context: Context,
        report: BenchmarkSessionReport,
        deviceStats: DeviceStats? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        nowMsProvider: () -> Long = { System.currentTimeMillis() },
        bitmapFactory: (Int, Int) -> Bitmap = { width, height ->
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        },
        uriProvider: (Context, String, File) -> Uri = { ctx, authority, file ->
            FileProvider.getUriForFile(ctx, authority, file)
        }
    ): ReportCardExportResult = withContext(ioDispatcher) {
        val appContext = context.applicationContext ?: context
        val contentModel = buildContentModel(report, deviceStats)
        val nowMs = nowMsProvider()

        var outFile: File? = null
        var bitmap: Bitmap? = null
        try {
            val reportDir = File(appContext.cacheDir, REPORT_CARDS_DIR)
            if (!reportDir.exists() && !reportDir.mkdirs()) {
                return@withContext ReportCardExportResult.Failure(
                    userMessage = "Unable to prepare cache folder for report card export.",
                    cause = IOException("Failed to create ${reportDir.absolutePath}")
                )
            }

            cleanupStaleReportCards(
                cacheDir = appContext.cacheDir,
                nowMs = nowMs,
                maxFilesToKeep = (MAX_CACHED_FILES - 1).coerceAtLeast(0)
            )

            val safeId = report.id
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .take(28)
                .ifBlank { "session" }
            val fileName = "zerox_report_${safeId}_$nowMs.png"
            outFile = File(reportDir, fileName)

            val createdBitmap = bitmapFactory(CARD_WIDTH, CARD_HEIGHT)
            bitmap = createdBitmap
            val canvas = Canvas(createdBitmap)
            ReportCardRenderer.draw(canvas, appContext, contentModel)

            FileOutputStream(outFile).use { stream ->
                val compressed = createdBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                if (!compressed) {
                    throw IOException("Bitmap.compress returned false for PNG output.")
                }
                stream.flush()
            }

            if (!outFile.exists() || outFile.length() <= 0L) {
                throw IOException("Generated PNG file is empty or missing.")
            }

            val authority = "${appContext.packageName}.fileprovider"
            val contentUri = uriProvider(appContext, authority, outFile)

            val shareText = buildString {
                append("${contentModel.gameTitle} — ${contentModel.sessionLabel} (${contentModel.sessionDateText})")
                contentModel.userReportedFpsCard?.let {
                    append(" | ${it.primaryValue} (User-Reported)")
                }
            }
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                putExtra(Intent.EXTRA_SUBJECT, "ZeroX Boost Report Card — ${contentModel.gameTitle}")
                putExtra(Intent.EXTRA_TEXT, shareText)
                clipData = ClipData.newUri(appContext.contentResolver, "ZeroX Boost Report Card", contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooserIntent = Intent.createChooser(shareIntent, "Share Performance Report Card").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            ReportCardExportResult.Success(
                file = outFile,
                contentUri = contentUri,
                shareIntent = shareIntent,
                chooserIntent = chooserIntent,
                contentModel = contentModel
            )
        } catch (t: Throwable) {
            try {
                outFile?.takeIf { it.exists() }?.delete()
            } catch (_: Throwable) {
            }
            ReportCardExportResult.Failure(
                userMessage = "Could not generate report card PNG: ${t.message ?: "unexpected error"}",
                cause = t
            )
        } finally {
            try {
                bitmap?.takeIf { !it.isRecycled }?.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    private fun formatDuration(totalSeconds: Int): String {
        if (totalSeconds <= 0) return "Unavailable"
        val hrs = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        val secs = totalSeconds % 60
        return when {
            hrs > 0 -> "${hrs}h ${mins}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }
}

private object ReportCardRenderer {

    private const val COLOR_BG_TOP = 0xFF05060B.toInt()
    private const val COLOR_BG_MID = 0xFF090D18.toInt()
    private const val COLOR_BG_BOTTOM = 0xFF030408.toInt()
    private const val COLOR_SURFACE = 0xFF0E1119.toInt()
    private const val COLOR_SURFACE_ELEVATED = 0xFF141824.toInt()
    private const val COLOR_GLASS = 0xFF0A0D14.toInt()
    private const val COLOR_BORDER = 0xFF262C3D.toInt()
    private const val COLOR_BORDER_BRIGHT = 0xFF3C445C.toInt()

    private const val COLOR_CRIMSON = 0xFFE11D48.toInt()
    private const val COLOR_CRIMSON_BRIGHT = 0xFFF43F5E.toInt()
    private const val COLOR_CRIMSON_SOFT = 0xFFFB7185.toInt()
    private const val COLOR_CRIMSON_GLOW = 0x3CE11D48

    private const val COLOR_TEXT_PRIMARY = 0xFFF8FAFC.toInt()
    private const val COLOR_TEXT_SILVER = 0xFFDCE4F0.toInt()
    private const val COLOR_TEXT_SECONDARY = 0xFFA8B5CB.toInt()
    private const val COLOR_TEXT_MUTED = 0xFF7B879E.toInt()

    private const val COLOR_GREEN = 0xFF10B981.toInt()
    private const val COLOR_AMBER = 0xFFFBBF24.toInt()
    private const val COLOR_RED = 0xFFEF4444.toInt()

    private class Palette(context: Context) {
        val displayBold: Typeface = loadFont(context, R.font.space_grotesk, Typeface.DEFAULT_BOLD)
        val bodyType: Typeface = loadFont(context, R.font.plus_jakarta_sans, Typeface.SANS_SERIF)
        val monoType: Typeface = loadFont(context, R.font.jetbrains_mono, Typeface.MONOSPACE)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()
        val path = Path()
    }

    fun draw(canvas: Canvas, context: Context, model: ReportCardContentModel) {
        val w = ReportCardExporter.CARD_WIDTH.toFloat()
        val h = ReportCardExporter.CARD_HEIGHT.toFloat()
        val p = Palette(context)

        p.fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(COLOR_BG_TOP, COLOR_BG_MID, COLOR_BG_BOTTOM),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, p.fillPaint)
        p.fillPaint.shader = null

        p.fillPaint.shader = RadialGradient(
            w * 0.86f, h * 0.11f, 520f,
            intArrayOf(COLOR_CRIMSON_GLOW, 0x100F172A, Color.TRANSPARENT),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h * 0.55f, p.fillPaint)
        p.fillPaint.shader = null

        p.strokePaint.color = 0x1494A3B8
        p.strokePaint.strokeWidth = 1f
        var gx = 90f
        while (gx < w) {
            canvas.drawLine(gx, 0f, gx, h, p.strokePaint)
            gx += 90f
        }
        var gy = 90f
        while (gy < h) {
            canvas.drawLine(0f, gy, w, gy, p.strokePaint)
            gy += 90f
        }

        val frameMargin = 36f
        p.rect.set(frameMargin, frameMargin, w - frameMargin, h - frameMargin)
        p.strokePaint.color = COLOR_BORDER
        p.strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(p.rect, 28f, 28f, p.strokePaint)

        p.fillPaint.color = COLOR_CRIMSON
        p.rect.set(frameMargin + 28f, frameMargin, w - frameMargin - 28f, frameMargin + 6f)
        canvas.drawRoundRect(p.rect, 3f, 3f, p.fillPaint)

        drawCornerBrackets(canvas, p, frameMargin, frameMargin, w - frameMargin, h - frameMargin)

        val padX = 72f
        val contentW = w - padX * 2f

        var cursorY = 104f
        p.fillPaint.color = 0x2AE11D48
        p.rect.set(padX, cursorY - 30f, padX + 216f, cursorY + 14f)
        canvas.drawRoundRect(p.rect, 10f, 10f, p.fillPaint)
        p.strokePaint.color = COLOR_CRIMSON_BRIGHT
        p.strokePaint.strokeWidth = 1.5f
        canvas.drawRoundRect(p.rect, 10f, 10f, p.strokePaint)

        p.textPaint.typeface = Typeface.create(p.displayBold, Typeface.BOLD)
        p.textPaint.textSize = 24f
        p.textPaint.letterSpacing = 0.12f
        p.textPaint.color = COLOR_TEXT_SILVER
        canvas.drawText(model.brandTitle, padX + 18f, cursorY, p.textPaint)

        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.BOLD)
        p.textPaint.textSize = 18f
        p.textPaint.letterSpacing = 0.08f
        p.textPaint.color = COLOR_CRIMSON_SOFT
        val subtitleW = p.textPaint.measureText(model.cardSubtitle)
        canvas.drawText(model.cardSubtitle, w - padX - subtitleW, cursorY - 2f, p.textPaint)
        p.textPaint.letterSpacing = 0f

        cursorY += 56f

        val heroHeight = 176f
        p.rect.set(padX, cursorY, padX + contentW, cursorY + heroHeight)
        p.fillPaint.color = COLOR_SURFACE
        canvas.drawRoundRect(p.rect, 22f, 22f, p.fillPaint)
        p.strokePaint.color = COLOR_BORDER_BRIGHT
        p.strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(p.rect, 22f, 22f, p.strokePaint)

        p.fillPaint.color = COLOR_CRIMSON
        val stripeRect = RectF(padX + 2f, cursorY + 24f, padX + 9f, cursorY + heroHeight - 24f)
        canvas.drawRoundRect(stripeRect, 4f, 4f, p.fillPaint)

        val statusColor = if (model.isThrottled) COLOR_RED else COLOR_GREEN
        drawPill(
            canvas = canvas,
            p = p,
            text = model.statusBadgeText,
            rightX = padX + contentW - 24f,
            topY = cursorY + 24f,
            tintColor = statusColor
        )

        p.textPaint.typeface = Typeface.create(p.displayBold, Typeface.BOLD)
        p.textPaint.textSize = 42f
        p.textPaint.color = COLOR_TEXT_PRIMARY
        val maxGameTitleW = contentW - 310f
        val clippedGame = TextUtils.ellipsize(model.gameTitle, p.textPaint, maxGameTitleW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedGame, padX + 28f, cursorY + 64f, p.textPaint)

        p.textPaint.typeface = Typeface.create(p.bodyType, Typeface.BOLD)
        p.textPaint.textSize = 25f
        p.textPaint.color = COLOR_TEXT_SILVER
        val clippedSession = TextUtils.ellipsize(model.sessionLabel, p.textPaint, contentW - 56f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedSession, padX + 28f, cursorY + 106f, p.textPaint)

        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.NORMAL)
        p.textPaint.textSize = 19f
        p.textPaint.color = COLOR_TEXT_SECONDARY
        val metaLine = "${model.sessionDateText}  ·  ${model.graphicsSummary}"
        val clippedMeta = TextUtils.ellipsize(metaLine, p.textPaint, contentW - 56f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedMeta, padX + 28f, cursorY + 146f, p.textPaint)

        cursorY += heroHeight + 24f

        val userFpsCard = model.userReportedFpsCard
        if (userFpsCard != null) {
            val fpsBannerHeight = 132f
            p.rect.set(padX, cursorY, padX + contentW, cursorY + fpsBannerHeight)
            p.fillPaint.color = 0xFF140D14.toInt()
            canvas.drawRoundRect(p.rect, 20f, 20f, p.fillPaint)
            p.strokePaint.color = COLOR_CRIMSON_BRIGHT
            p.strokePaint.strokeWidth = 2f
            canvas.drawRoundRect(p.rect, 20f, 20f, p.strokePaint)

            p.textPaint.typeface = Typeface.create(p.monoType, Typeface.BOLD)
            p.textPaint.textSize = 18f
            p.textPaint.color = COLOR_CRIMSON_SOFT
            canvas.drawText(userFpsCard.title, padX + 26f, cursorY + 38f, p.textPaint)

            drawPill(
                canvas = canvas,
                p = p,
                text = userFpsCard.provenance.label,
                rightX = padX + contentW - 24f,
                topY = cursorY + 18f,
                tintColor = COLOR_CRIMSON_SOFT
            )

            p.textPaint.typeface = Typeface.create(p.displayBold, Typeface.BOLD)
            p.textPaint.textSize = 42f
            p.textPaint.color = COLOR_TEXT_PRIMARY
            canvas.drawText(userFpsCard.primaryValue, padX + 26f, cursorY + 86f, p.textPaint)

            p.textPaint.typeface = Typeface.create(p.bodyType, Typeface.NORMAL)
            p.textPaint.textSize = 18f
            p.textPaint.color = COLOR_TEXT_SECONDARY
            val fpsNote = TextUtils.ellipsize(
                userFpsCard.secondaryDetail,
                p.textPaint,
                contentW - 52f,
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(fpsNote, padX + 26f, cursorY + 114f, p.textPaint)

            cursorY += fpsBannerHeight + 22f
        }

        val colGap = 22f
        val rowGap = 20f
        val tileW = (contentW - colGap) / 2f
        val hasSparkline = model.tempSnapshots.size >= 2
        val footerReserve = if (hasSparkline) 295f else 170f
        val availableForGrid = (h - frameMargin - footerReserve) - cursorY
        val rows = (model.metrics.size + 1) / 2
        val tileH = ((availableForGrid - rowGap * (rows - 1)) / rows.toFloat()).coerceIn(144f, 198f)

        model.metrics.forEachIndexed { index, metric ->
            val col = index % 2
            val row = index / 2
            val left = padX + col * (tileW + colGap)
            val top = cursorY + row * (tileH + rowGap)
            drawMetricTile(canvas, p, metric, left, top, tileW, tileH)
        }

        cursorY += rows * tileH + (rows - 1) * rowGap + 22f

        if (hasSparkline) {
            val chartH = 112f
            drawTemperatureTrendBox(canvas, p, model.tempSnapshots, padX, cursorY, contentW, chartH)
            cursorY += chartH + 20f
        }

        val footerTop = (h - frameMargin - 134f).coerceAtLeast(cursorY)
        p.strokePaint.color = COLOR_BORDER
        p.strokePaint.strokeWidth = 1.5f
        canvas.drawLine(padX, footerTop, padX + contentW, footerTop, p.strokePaint)

        val legendY = footerTop + 16f
        var legendX = padX
        listOf(
            ReportCardProvenance.MEASURED to COLOR_TEXT_SILVER,
            ReportCardProvenance.ESTIMATED to COLOR_AMBER,
            ReportCardProvenance.USER_REPORTED to COLOR_CRIMSON_SOFT,
            ReportCardProvenance.UNAVAILABLE to COLOR_TEXT_MUTED
        ).forEach { (prov, color) ->
            legendX += drawLeftPill(canvas, p, prov.label, legendX, legendY, color) + 12f
        }

        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.NORMAL)
        p.textPaint.textSize = 18f
        p.textPaint.color = COLOR_TEXT_SILVER
        val devText = TextUtils.ellipsize(model.deviceSummary, p.textPaint, contentW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(devText, padX, footerTop + 74f, p.textPaint)

        p.textPaint.typeface = Typeface.create(p.bodyType, Typeface.NORMAL)
        p.textPaint.textSize = 16.5f
        p.textPaint.color = COLOR_TEXT_MUTED
        val discText = TextUtils.ellipsize(model.disclaimerText, p.textPaint, contentW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(discText, padX, footerTop + 104f, p.textPaint)
    }

    private fun drawMetricTile(
        canvas: Canvas,
        p: Palette,
        metric: ReportCardMetricItem,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ) {
        p.rect.set(left, top, left + width, top + height)
        p.fillPaint.color = COLOR_SURFACE_ELEVATED
        canvas.drawRoundRect(p.rect, 18f, 18f, p.fillPaint)

        val borderColor = when (metric.accent) {
            ReportCardAccent.CRITICAL -> 0x66EF4444
            ReportCardAccent.CRIMSON -> 0x77F43F5E
            ReportCardAccent.POSITIVE -> 0x4410B981
            else -> COLOR_BORDER
        }
        p.strokePaint.color = borderColor
        p.strokePaint.strokeWidth = 1.6f
        canvas.drawRoundRect(p.rect, 18f, 18f, p.strokePaint)

        val provColor = provenanceColor(metric.provenance)
        drawPill(
            canvas = canvas,
            p = p,
            text = metric.provenance.label,
            rightX = left + width - 16f,
            topY = top + 14f,
            tintColor = provColor
        )

        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.BOLD)
        p.textPaint.textSize = 16.5f
        p.textPaint.color = COLOR_TEXT_SECONDARY
        val titleClipped = TextUtils.ellipsize(metric.title, p.textPaint, width - 160f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(titleClipped, left + 20f, top + 34f, p.textPaint)

        val valueColor = when (metric.accent) {
            ReportCardAccent.POSITIVE -> COLOR_GREEN
            ReportCardAccent.WARNING -> COLOR_AMBER
            ReportCardAccent.CRITICAL -> COLOR_RED
            ReportCardAccent.CRIMSON -> COLOR_CRIMSON_SOFT
            ReportCardAccent.MUTED -> COLOR_TEXT_MUTED
            ReportCardAccent.NEUTRAL -> COLOR_TEXT_PRIMARY
        }
        p.textPaint.typeface = Typeface.create(p.displayBold, Typeface.BOLD)
        p.textPaint.textSize = if (metric.primaryValue.length > 13) 28f else 33f
        p.textPaint.color = valueColor
        val valClipped = TextUtils.ellipsize(metric.primaryValue, p.textPaint, width - 40f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(valClipped, left + 20f, top + height * 0.57f, p.textPaint)

        p.textPaint.typeface = Typeface.create(p.bodyType, Typeface.NORMAL)
        p.textPaint.textSize = 17.5f
        p.textPaint.color = COLOR_TEXT_SECONDARY
        val detailClipped = TextUtils.ellipsize(metric.secondaryDetail, p.textPaint, width - 40f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(detailClipped, left + 20f, top + height - 22f, p.textPaint)
    }

    private fun drawTemperatureTrendBox(
        canvas: Canvas,
        p: Palette,
        temps: List<Float>,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ) {
        p.rect.set(left, top, left + width, top + height)
        p.fillPaint.color = COLOR_GLASS
        canvas.drawRoundRect(p.rect, 16f, 16f, p.fillPaint)
        p.strokePaint.color = COLOR_BORDER
        p.strokePaint.strokeWidth = 1.5f
        canvas.drawRoundRect(p.rect, 16f, 16f, p.strokePaint)

        val minT = temps.minOrNull() ?: 0f
        val maxT = temps.maxOrNull() ?: 0f
        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.BOLD)
        p.textPaint.textSize = 16.5f
        p.textPaint.color = COLOR_TEXT_SILVER
        canvas.drawText(
            String.format(Locale.US, "MEASURED BATTERY TEMP TREND  (%.1f°C – %.1f°C)", minT, maxT),
            left + 20f,
            top + 28f,
            p.textPaint
        )

        drawPill(canvas, p, ReportCardProvenance.MEASURED.label, left + width - 16f, top + 10f, COLOR_TEXT_SILVER)

        val chartLeft = left + 22f
        val chartRight = left + width - 22f
        val chartTop = top + 44f
        val chartBottom = top + height - 16f
        val span = (maxT - minT).coerceAtLeast(1f)
        val stepX = (chartRight - chartLeft) / (temps.size - 1).coerceAtLeast(1)

        p.path.reset()
        temps.forEachIndexed { idx, temp ->
            val x = chartLeft + idx * stepX
            val norm = ((temp - minT) / span).coerceIn(0f, 1f)
            val y = chartBottom - norm * (chartBottom - chartTop)
            if (idx == 0) p.path.moveTo(x, y) else p.path.lineTo(x, y)
        }
        p.strokePaint.color = COLOR_CRIMSON_BRIGHT
        p.strokePaint.strokeWidth = 3.5f
        p.strokePaint.strokeCap = Paint.Cap.ROUND
        p.strokePaint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(p.path, p.strokePaint)
    }

    private fun drawPill(
        canvas: Canvas,
        p: Palette,
        text: String,
        rightX: Float,
        topY: Float,
        tintColor: Int
    ) {
        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.BOLD)
        p.textPaint.textSize = 15f
        val textW = p.textPaint.measureText(text)
        val pillW = textW + 22f
        val pillH = 28f
        val leftX = rightX - pillW
        p.rect.set(leftX, topY, rightX, topY + pillH)
        p.fillPaint.color = (tintColor and 0x00FFFFFF) or 0x24000000
        canvas.drawRoundRect(p.rect, 8f, 8f, p.fillPaint)
        p.strokePaint.color = (tintColor and 0x00FFFFFF) or 0x70000000
        p.strokePaint.strokeWidth = 1.2f
        canvas.drawRoundRect(p.rect, 8f, 8f, p.strokePaint)

        p.textPaint.color = tintColor
        canvas.drawText(text, leftX + 11f, topY + 19f, p.textPaint)
    }

    private fun drawLeftPill(
        canvas: Canvas,
        p: Palette,
        text: String,
        leftX: Float,
        topY: Float,
        tintColor: Int
    ): Float {
        p.textPaint.typeface = Typeface.create(p.monoType, Typeface.BOLD)
        p.textPaint.textSize = 15f
        val textW = p.textPaint.measureText(text)
        val pillW = textW + 22f
        val pillH = 28f
        p.rect.set(leftX, topY, leftX + pillW, topY + pillH)
        p.fillPaint.color = (tintColor and 0x00FFFFFF) or 0x20000000
        canvas.drawRoundRect(p.rect, 8f, 8f, p.fillPaint)
        p.strokePaint.color = (tintColor and 0x00FFFFFF) or 0x60000000
        p.strokePaint.strokeWidth = 1.2f
        canvas.drawRoundRect(p.rect, 8f, 8f, p.strokePaint)
        p.textPaint.color = tintColor
        canvas.drawText(text, leftX + 11f, topY + 19f, p.textPaint)
        return pillW
    }

    private fun drawCornerBrackets(
        canvas: Canvas,
        p: Palette,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ) {
        p.strokePaint.color = COLOR_CRIMSON_BRIGHT
        p.strokePaint.strokeWidth = 3f
        val len = 26f
        canvas.drawLine(left, top + len, left, top, p.strokePaint)
        canvas.drawLine(left, top, left + len, top, p.strokePaint)
        canvas.drawLine(right - len, top, right, top, p.strokePaint)
        canvas.drawLine(right, top, right, top + len, p.strokePaint)
        canvas.drawLine(left, bottom - len, left, bottom, p.strokePaint)
        canvas.drawLine(left, bottom, left + len, bottom, p.strokePaint)
        canvas.drawLine(right - len, bottom, right, bottom, p.strokePaint)
        canvas.drawLine(right, bottom - len, right, bottom, p.strokePaint)
    }

    private fun provenanceColor(provenance: ReportCardProvenance): Int = when (provenance) {
        ReportCardProvenance.MEASURED -> COLOR_TEXT_SILVER
        ReportCardProvenance.ESTIMATED -> COLOR_AMBER
        ReportCardProvenance.USER_REPORTED -> COLOR_CRIMSON_SOFT
        ReportCardProvenance.UNAVAILABLE -> COLOR_TEXT_MUTED
    }

    private fun loadFont(context: Context, resId: Int, fallback: Typeface): Typeface {
        return try {
            ResourcesCompat.getFont(context, resId) ?: fallback
        } catch (_: Throwable) {
            fallback
        }
    }
}
