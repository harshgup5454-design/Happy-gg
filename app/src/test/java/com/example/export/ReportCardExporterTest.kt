package com.example.export

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceStats
import com.example.data.TelemetrySnapshot
import com.example.ui.screens.ReportsScreen
import com.example.ui.theme.GameBoostTheme
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportCardExporterTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, ReportCardExporter.REPORT_CARDS_DIR).deleteRecursively()
        resetFileProviderCacheForTest()
    }

    private fun resetFileProviderCacheForTest() {
        try {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val cache = field.get(null) as? MutableMap<*, *>
            cache?.clear()
        } catch (_: Throwable) {
        }
    }

    @After
    fun teardown() {
        File(context.cacheDir, ReportCardExporter.REPORT_CARDS_DIR).deleteRecursively()
    }

    private fun sampleReport(
        id: String = "sess_card_1",
        userReportedFps: Float? = 59.5f
    ): BenchmarkSessionReport = BenchmarkSessionReport(
        id = id,
        sessionLabel = "Erangel Ranked",
        gameTitle = "BGMI / PUBG Mobile",
        packageName = "com.pubg.imobile",
        graphicsSettings = "Smooth + Extreme",
        startTimeMs = 1_735_000_000_000L,
        endTimeMs = 1_735_001_800_000L,
        durationSeconds = 1800,
        startTempC = 35.4f,
        peakTempC = 39.8f,
        startBatteryLevel = 84,
        endBatteryLevel = 76,
        startThermalStatus = "Normal",
        peakThermalStatus = "Light",
        avgAvailRamGb = 3.4f,
        minAvailRamGb = 3.1f,
        avgPingMs = 28,
        avgJitterMs = 4,
        displayRefreshRateHz = 90f,
        fpsMeasurementSource = "None (FPS Unavailable)",
        userReportedFps = userReportedFps,
        throttlingObserved = false,
        conclusion = "Thermal status remained Light",
        snapshots = listOf(
            TelemetrySnapshot(0, 35.4f, "Normal", 3.5f, 26, 3, 90f),
            TelemetrySnapshot(900, 38.0f, "Light", 3.3f, 29, 4, 90f),
            TelemetrySnapshot(1800, 39.8f, "Light", 3.1f, 28, 4, 90f)
        )
    )

    private fun sampleDeviceStats(headroomSupported: Boolean = true): DeviceStats = DeviceStats(
        deviceModel = "Redmi A7",
        androidVersion = "15",
        displayRefreshRate = 90f,
        isThermalHeadroomSupported = headroomSupported,
        thermalHeadroom = if (headroomSupported) 0.68f else -1f
    )

    @Test
    fun testExportCreatesValid1080x1350PngAndFileProviderShareIntent() = runTest {
        val report = sampleReport(userReportedFps = 59.5f)
        val result = ReportCardExporter.exportReportCard(
            context = context,
            report = report,
            deviceStats = sampleDeviceStats(headroomSupported = true),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            nowMsProvider = { 1_735_001_900_000L }
        )

        assertTrue("Expected Success but got $result", result is ReportCardExportResult.Success)
        val success = result as ReportCardExportResult.Success

        // 1. Valid non-empty PNG file inside cacheDir/report_cards/
        assertTrue(success.file.exists())
        assertTrue(success.file.length() > 1024L)
        assertEquals(ReportCardExporter.REPORT_CARDS_DIR, success.file.parentFile?.name)

        val header = success.file.inputStream().use { input ->
            ByteArray(8).also { buf -> input.read(buf) }
        }
        val expectedPngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        assertTrue("Generated file must have PNG header", header.contentEquals(expectedPngHeader))

        // 2. Exact 1080x1350 PNG dimensions
        val decoded = BitmapFactory.decodeFile(success.file.absolutePath)
        assertNotNull(decoded)
        try {
            assertEquals(1080, decoded.width)
            assertEquals(1350, decoded.height)
        } finally {
            decoded.recycle()
        }

        // 3. FileProvider URI & temporary read permissions
        assertEquals("content", success.contentUri.scheme)
        assertEquals("${context.packageName}.fileprovider", success.contentUri.authority)

        // Verify URI resolves to readable PNG bytes via ContentResolver
        val uriBytes = context.contentResolver.openInputStream(success.contentUri)?.use { it.readBytes() }
        assertNotNull("FileProvider URI must open via ContentResolver", uriBytes)
        assertEquals(success.file.length(), uriBytes!!.size.toLong())

        assertEquals(Intent.ACTION_SEND, success.shareIntent.action)
        assertEquals("image/png", success.shareIntent.type)
        assertTrue((success.shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertNotNull(success.shareIntent.clipData)
        assertEquals(success.contentUri, success.shareIntent.clipData!!.getItemAt(0).uri)

        @Suppress("DEPRECATION")
        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            success.shareIntent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            success.shareIntent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        assertEquals(success.contentUri, streamUri)
        assertEquals(Intent.ACTION_CHOOSER, success.chooserIntent.action)
        assertTrue((success.chooserIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    }

    @Test
    fun testContentModelProvenanceAndManualFpsInclusionAndOmission() {
        val withManualFps = sampleReport(userReportedFps = 59.5f)
        val modelWithFps = ReportCardExporter.buildContentModel(withManualFps, sampleDeviceStats(headroomSupported = true))

        assertEquals("ZeroX BOOST", modelWithFps.brandTitle)
        assertEquals("BGMI / PUBG Mobile", modelWithFps.gameTitle)
        assertEquals("Erangel Ranked", modelWithFps.sessionLabel)
        assertFalse(modelWithFps.sessionDateText.contains("Unavailable"))

        val duration = modelWithFps.metrics.first { it.title == "SESSION DURATION" }
        assertEquals("30m 0s", duration.primaryValue)
        assertEquals(ReportCardProvenance.MEASURED, duration.provenance)

        val battery = modelWithFps.metrics.first { it.title == "BATTERY & EST. DRAIN" }
        assertEquals("84% → 76%", battery.primaryValue)
        assertTrue(battery.secondaryDetail.contains("Est. -8%"))
        assertEquals(ReportCardProvenance.ESTIMATED, battery.provenance)

        val temp = modelWithFps.metrics.first { it.title == "PEAK BATTERY TEMP" }
        assertEquals("39.8°C", temp.primaryValue)
        assertEquals(ReportCardProvenance.MEASURED, temp.provenance)

        val thermal = modelWithFps.metrics.first { it.title == "THERMAL OBSERVATION" }
        assertEquals("Light", thermal.primaryValue)
        assertTrue(thermal.secondaryDetail.contains("Headroom 68%"))
        assertEquals(ReportCardProvenance.MEASURED, thermal.provenance)

        val net = modelWithFps.metrics.first { it.title == "NETWORK PING & JITTER" }
        assertEquals("28 ms", net.primaryValue)
        assertEquals("Jitter 4 ms", net.secondaryDetail)
        assertEquals(ReportCardProvenance.MEASURED, net.provenance)

        val userFps = modelWithFps.userReportedFpsCard
        assertNotNull(userFps)
        assertEquals("59.5 FPS", userFps!!.primaryValue)
        assertEquals(ReportCardProvenance.USER_REPORTED, userFps.provenance)
        assertTrue(userFps.secondaryDetail.contains("Not measured by ZeroX"))

        // Without manual FPS -> must be omitted completely
        val withoutManualFps = sampleReport(userReportedFps = null)
        val modelWithoutFps = ReportCardExporter.buildContentModel(withoutManualFps, sampleDeviceStats(headroomSupported = false))
        assertNull(modelWithoutFps.userReportedFpsCard)
        val thermalUnsupported = modelWithoutFps.metrics.first { it.title == "THERMAL OBSERVATION" }
        assertTrue(thermalUnsupported.secondaryDetail.contains("Headroom API unsupported"))
    }

    @Test
    fun testMissingMetricsAndChargingSessionRenderGracefullyAsUnavailable() = runTest {
        val incompleteChargingReport = BenchmarkSessionReport(
            id = "sess_charging",
            sessionLabel = "Quick Run",
            gameTitle = "COD Mobile",
            startTimeMs = 0L,
            endTimeMs = 0L,
            durationSeconds = 0,
            startTempC = 0f,
            peakTempC = 0f,
            startBatteryLevel = 42,
            endBatteryLevel = 68,
            startThermalStatus = "Unknown",
            peakThermalStatus = "Unknown",
            avgAvailRamGb = 0f,
            minAvailRamGb = 0f,
            avgPingMs = -1,
            avgJitterMs = -1,
            displayRefreshRateHz = 60f,
            userReportedFps = null,
            conclusion = "Incomplete"
        )

        val model = ReportCardExporter.buildContentModel(incompleteChargingReport)
        assertNull(model.userReportedFpsCard)
        assertEquals("Date Unavailable", model.sessionDateText)

        val battery = model.metrics.first { it.title == "BATTERY & EST. DRAIN" }
        assertEquals("42% → 68%", battery.primaryValue)
        assertTrue(battery.secondaryDetail.contains("Charging (+26%)"))
        assertEquals(ReportCardProvenance.UNAVAILABLE, battery.provenance)

        val temp = model.metrics.first { it.title == "PEAK BATTERY TEMP" }
        assertEquals("Unavailable", temp.primaryValue)
        assertEquals(ReportCardProvenance.UNAVAILABLE, temp.provenance)

        val net = model.metrics.first { it.title == "NETWORK PING & JITTER" }
        assertEquals("Unavailable", net.primaryValue)
        assertEquals(ReportCardProvenance.UNAVAILABLE, net.provenance)

        val result = ReportCardExporter.exportReportCard(
            context = context,
            report = incompleteChargingReport,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertTrue(result is ReportCardExportResult.Success)
    }

    @Test
    fun testRenderingFailureReturnsCleanFailureWithoutCrashingOrLeakingFiles() = runTest {
        val result = ReportCardExporter.exportReportCard(
            context = context,
            report = sampleReport(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            bitmapFactory = { _, _ -> throw OutOfMemoryError("Simulated low-memory allocation failure") }
        )

        assertTrue(result is ReportCardExportResult.Failure)
        val failure = result as ReportCardExportResult.Failure
        assertTrue(failure.userMessage.contains("Could not generate report card PNG"))

        val dir = File(context.cacheDir, ReportCardExporter.REPORT_CARDS_DIR)
        val files = dir.listFiles().orEmpty()
        assertTrue("No partial files should remain on failure", files.isEmpty())
    }

    @Test
    fun testStaleAndExcessCacheCleanupPreservesCurrentExport() = runTest {
        val dir = File(context.cacheDir, ReportCardExporter.REPORT_CARDS_DIR).apply { mkdirs() }
        val nowMs = 2_000_000_000_000L

        val veryOld = File(dir, "zerox_report_old_1.png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(nowMs - ReportCardExporter.STALE_FILE_AGE_MS - 10_000L)
        }
        val staleTmp = File(dir, "zerox_report_partial.tmp").apply {
            writeBytes(byteArrayOf(1, 2))
            setLastModified(nowMs - 1_000L)
        }
        val recentFiles = (1..6).map { idx ->
            File(dir, "zerox_report_recent_$idx.png").apply {
                writeBytes(byteArrayOf(1, 2, 3))
                setLastModified(nowMs - (10 - idx) * 1000L)
            }
        }

        val result = ReportCardExporter.exportReportCard(
            context = context,
            report = sampleReport(id = "fresh_card"),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            nowMsProvider = { nowMs }
        )

        assertTrue(result is ReportCardExportResult.Success)
        val success = result as ReportCardExportResult.Success
        assertTrue(success.file.exists())
        assertFalse("Old expired file must be deleted", veryOld.exists())
        assertFalse("Temp file must be deleted", staleTmp.exists())

        val remaining = dir.listFiles().orEmpty()
        assertTrue(
            "Remaining cached files (${remaining.size}) must stay within MAX_CACHED_FILES",
            remaining.size <= ReportCardExporter.MAX_CACHED_FILES
        )
        assertTrue(recentFiles.last().exists())
    }

    @Test
    fun testReportsScreenShareButtonLoadingAndErrorStates() {
        val report = sampleReport(id = "ui_share_1")
        val deferred = CompletableDeferred<ReportCardExportResult>()
        var launchedChooser: Intent? = null

        composeTestRule.setContent {
            GameBoostTheme {
                ReportsScreen(
                    stats = sampleDeviceStats(),
                    isBenchmarking = false,
                    benchmarkSeconds = 0,
                    benchmarkSessions = listOf(report),
                    onStartBenchmark = { _, _, _, _, _ -> },
                    onStopBenchmark = { _, _ -> },
                    reportCardShareAction = { _, _, _ -> deferred.await() },
                    onLaunchShareIntent = { _, intent -> launchedChooser = intent }
                )
            }
        }

        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("session_share_report_card_ui_share_1"))
        composeTestRule.onNodeWithTag("session_share_report_card_ui_share_1")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        // While export suspends, loading indicator & text must appear
        composeTestRule.onNodeWithTag("session_share_loading_ui_share_1")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Generating Report Card...")
            .performScrollTo()
            .assertIsDisplayed()

        // Complete with failure -> clear inline error appears
        deferred.complete(ReportCardExportResult.Failure("Disk full during PNG export"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("session_share_error_ui_share_1"))
        composeTestRule.onNodeWithTag("session_share_error_ui_share_1")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Disk full during PNG export").assertIsDisplayed()
        assertNull(launchedChooser)

        // Dismiss error
        composeTestRule.onNodeWithText("Dismiss").performClick()
        composeTestRule.onNodeWithTag("session_share_error_ui_share_1").assertDoesNotExist()
    }

    @Test
    fun testReportsScreenShareSuccessLaunchesChooserAndHandlesActivityError() {
        val report = sampleReport(id = "ui_share_ok")
        var launchedChooser: Intent? = null
        var shouldThrowOnLaunch = false

        composeTestRule.setContent {
            GameBoostTheme {
                ReportsScreen(
                    stats = sampleDeviceStats(),
                    isBenchmarking = false,
                    benchmarkSeconds = 0,
                    benchmarkSessions = listOf(report),
                    onStartBenchmark = { _, _, _, _, _ -> },
                    onStopBenchmark = { _, _ -> },
                    onLaunchShareIntent = { _, intent ->
                        if (shouldThrowOnLaunch) {
                            throw android.content.ActivityNotFoundException("No share target")
                        }
                        launchedChooser = intent
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("session_share_report_card_ui_share_ok"))
        composeTestRule.onNodeWithTag("session_share_report_card_ui_share_ok")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) { launchedChooser != null }
        assertEquals(Intent.ACTION_CHOOSER, launchedChooser?.action)

        // Now simulate no share target available when launching chooser
        shouldThrowOnLaunch = true
        composeTestRule.onNodeWithTag("session_share_report_card_ui_share_ok")
            .performScrollTo()
            .performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            try {
                composeTestRule.onNodeWithTag("session_share_error_ui_share_ok").fetchSemanticsNode()
                true
            } catch (_: Throwable) {
                false
            }
        }
        composeTestRule.onNodeWithTag("session_share_error_ui_share_ok")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
