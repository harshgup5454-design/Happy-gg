package com.example

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.screens.ScanScreen
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4BSelfOverheadOptimizationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DeviceMonitor.invalidateCache(includeStorageCache = true)
        DeviceMonitor.storageFetchCountForTesting = 0
        DeviceDiagnosticsEngine.storageWalkCountForTesting = 0
        GamingProtectionEngine.evaluateCountForTesting = 0
        NetworkMonitor.getNetworkStatsCountForTesting = 0
        PerformanceAdvisorEngine.evaluateAllRulesCountForTesting = 0
        ZeroXSmartIntelligenceEngine.clearHistoryForTesting(app)
        GameSpaceManager.clearIconCache()
        GameSpaceManager.iconDecodeCountForTesting = 0
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).setIsLowRamDevice(false)
    }

    @After
    fun tearDown() {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).setIsLowRamDevice(false)
        GameSpaceManager.clearIconCache()
        GameSpaceManager.iconDecodeCountForTesting = 0
        ZeroXSmartIntelligenceEngine.clearHistoryForTesting(app)
        DeviceMonitor.invalidateCache(includeStorageCache = true)
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition did not complete within ${timeoutMs}ms", predicate())
    }

    @Test
    fun `routine refreshStats and diagnosticScan run zero recursive storage walks and eliminate duplicate engine passes`() {
        val vm = GameBoostViewModel(app)

        // Reset after ViewModel creation so only refreshStats work is measured
        DeviceDiagnosticsEngine.storageWalkCountForTesting = 0
        GamingProtectionEngine.evaluateCountForTesting = 0
        NetworkMonitor.getNetworkStatsCountForTesting = 0
        PerformanceAdvisorEngine.evaluateAllRulesCountForTesting = 0

        vm.refreshStats(app)
        waitUntil { vm.deviceHealthReport.value != null && vm.diagnosticReport.value != null }

        assertEquals(
            "Routine refreshStats must not run recursive walkTopDown storage scans",
            0,
            DeviceDiagnosticsEngine.storageWalkCountForTesting
        )
        assertNull("Storage breakdown remains unscanned during routine refreshStats", vm.storageData.value)
        assertNotNull("Fast display diagnostics remain populated", vm.displayData.value)
        assertNotNull("Fast battery diagnostics remain populated", vm.batteryData.value)
        assertNotNull("Fast system diagnostics remain populated", vm.systemData.value)
        assertEquals(
            "GamingProtectionEngine.evaluate must run once per refresh cycle",
            1,
            GamingProtectionEngine.evaluateCountForTesting
        )
        assertEquals(
            "NetworkMonitor.getNetworkStats must run once per refresh cycle",
            1,
            NetworkMonitor.getNetworkStatsCountForTesting
        )
        assertEquals(
            "PerformanceAdvisorEngine.evaluateAllRules must run once per refresh cycle",
            1,
            PerformanceAdvisorEngine.evaluateAllRulesCountForTesting
        )

        // Running the Hardware Scanner must also NOT recursively walk files
        vm.runDiagnosticScan(app)
        waitUntil { !vm.isScanning.value && vm.diagnosticResults.value.isNotEmpty() }
        assertEquals(
            "Hardware scanner must not trigger recursive file walks",
            0,
            DeviceDiagnosticsEngine.storageWalkCountForTesting
        )

        // Explicit Storage Analyzer scan executes analyzeStorage once and populates storageData
        vm.refreshStorageAnalysis(app)
        waitUntil { vm.storageData.value != null && !vm.isStorageAnalyzing.value }
        assertEquals(1, DeviceDiagnosticsEngine.storageWalkCountForTesting)
        assertNull(vm.storageAnalysisError.value)

        // Clear cache triggers an updated on-demand storage analysis
        vm.clearAppCache(app)
        waitUntil { DeviceDiagnosticsEngine.storageWalkCountForTesting >= 2 && !vm.isStorageAnalyzing.value }
        assertEquals(2, DeviceDiagnosticsEngine.storageWalkCountForTesting)
    }

    @Test
    fun `syncActiveAdvisorRecommendations and battery history skip redundant Room and SharedPreferences writes`() = runBlocking {
        val db = GameBoostDatabase.getDatabase(app)
        val repo = GameSpaceRepository(app)
        repo.clearAdvisorRecommendations()
        repo.advisorWriteCountForTesting = 0

        val rec1 = AdvisorRecommendation(
            id = "rec_test_1",
            ruleId = "test_rule_1",
            title = "Moderate Heat",
            measuredFact = "Battery at 39.5°C",
            possibleCausesAndOutcomes = "Extended load",
            suggestedAction = "Improve airflow",
            severity = RuleSeverity.WARNING,
            confidenceLabel = "MEASURED",
            timestamp = 1_000L
        )
        repo.syncActiveAdvisorRecommendations(listOf(rec1))
        val writesAfterInitial = repo.advisorWriteCountForTesting
        assertEquals(1, writesAfterInitial)

        // Same content with new timestamp must NOT touch Room
        repo.syncActiveAdvisorRecommendations(listOf(rec1.copy(timestamp = 99_000L)))
        assertEquals(
            "Unchanged advisor recommendations must perform zero Room writes",
            writesAfterInitial,
            repo.advisorWriteCountForTesting
        )

        // Changed content updates cleanly
        repo.syncActiveAdvisorRecommendations(listOf(rec1.copy(measuredFact = "Battery at 41.2°C", timestamp = 100_000L)))
        assertEquals(writesAfterInitial + 1, repo.advisorWriteCountForTesting)

        // Verify Room contains expected row cleanly
        assertEquals(1, db.gameSpaceDao().getAllAdvisorRecommendations().size)

        // Verify battery history prefs write skipping
        ZeroXSmartIntelligenceEngine.clearHistoryForTesting(app)
        val stats = DeviceStats(batteryLevelPercent = 77, isCharging = false, batteryTemperatureC = 34.0f)
        ZeroXSmartIntelligenceEngine.recordBatterySample(app, stats, timestampMs = 10_000L)
        assertEquals(1, ZeroXSmartIntelligenceEngine.batteryPrefsWriteCountForTesting)

        ZeroXSmartIntelligenceEngine.recordBatterySample(app, stats, timestampMs = 12_000L)
        assertEquals(
            "Redundant battery sample within interval must skip SharedPreferences write",
            1,
            ZeroXSmartIntelligenceEngine.batteryPrefsWriteCountForTesting
        )
    }

    @Test
    fun `trimTransientCachesForMemoryLevel clears icon and diagnostic caches while preserving StatFs and active session`() {
        val vm = GameBoostViewModel(app)

        // Warm StatFs cache and icon cache
        DeviceMonitor.getDeviceStatsCached(app, maxAgeMs = 5_000L)
        assertEquals(1, DeviceMonitor.storageFetchCountForTesting)

        vm.refreshStats(app)
        vm.refreshStorageAnalysis(app)
        waitUntil { vm.storageData.value != null && vm.displayData.value != null }

        // Start a No-HUD active session to verify trim never cancels active session state
        val started = vm.startGamingSessionNoHud(
            context = app,
            selectedProfile = null,
            selectedGameTitle = "BGMI",
            profileType = ProfileType.BALANCED,
            allowWithoutGameLaunch = true
        )
        assertTrue(started)
        assertTrue(vm.isNoHudSessionActive.value)

        assertFalse(
            MainActivity.trimTransientCachesForMemoryLevel(
                ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
                vm
            )
        )
        assertNotNull(vm.storageData.value)

        assertTrue(
            MainActivity.trimTransientCachesForMemoryLevel(
                ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
                vm
            )
        )
        assertEquals(0, GameSpaceManager.cachedIconCount())
        assertTrue(vm.installedApps.value.isEmpty())
        assertNull(vm.storageData.value)
        assertNull(vm.displayData.value)
        assertNull(vm.batteryData.value)
        assertNull(vm.systemData.value)
        assertNull(vm.diagnosticReport.value)

        // Active session remains untouched
        assertTrue(vm.isNoHudSessionActive.value)

        // StatFs cache remains warm across default invalidateCache()
        DeviceMonitor.getDeviceStatsCached(app, maxAgeMs = 5_000L)
        assertEquals(
            "Memory trim must preserve StatFs storage cache",
            1,
            DeviceMonitor.storageFetchCountForTesting
        )
    }

    @Test
    fun `isAdSdkStartupEligible defers ads during onboarding, splash, and background while staying eligible during foreground Game Mode and HUD`() {
        assertFalse(MainActivity.isAdSdkStartupEligible(false, false, false, false, false, isAppInForeground = true))
        assertFalse(MainActivity.isAdSdkStartupEligible(true, true, false, false, false, isAppInForeground = true))
        assertFalse(MainActivity.isAdSdkStartupEligible(true, false, false, false, false, isAppInForeground = false))
        assertTrue(MainActivity.isAdSdkStartupEligible(true, false, true, false, false, isAppInForeground = true))
        assertTrue(MainActivity.isAdSdkStartupEligible(true, false, false, true, false, isAppInForeground = true))
        assertTrue(MainActivity.isAdSdkStartupEligible(true, false, false, false, true, isAppInForeground = true))
        assertTrue(MainActivity.isAdSdkStartupEligible(true, false, false, false, false, isAppInForeground = true))
    }

    @Test
    fun `GameSpaceManager skips bulk icon decoding, bounds dimensions with alpha preserved, and adapts to low RAM`() {
        val pm = app.packageManager
        val shadowPm = Shadows.shadowOf(pm)

        val pkg = "com.example.testgame"
        val activityInfo = ActivityInfo().apply {
            packageName = pkg
            name = "com.example.testgame.MainActivity"
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                name = "Test Game"
                category = ApplicationInfo.CATEGORY_GAME
            }
        }
        val resolveInfo = ResolveInfo().apply {
            this.activityInfo = activityInfo
        }
        shadowPm.addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
            resolveInfo
        )

        // Default eagerIconDecode = false performs ZERO icon decodes
        val apps = GameSpaceManager.getInstalledLaunchableApps(app)
        assertEquals(0, GameSpaceManager.iconDecodeCountForTesting)
        val item = apps.firstOrNull { it.packageName == pkg }
        assertNotNull(item)
        assertNull(item?.iconBitmap)

        // Large non-square bitmap (512x256) with transparent corners scales down cleanly & keeps alpha
        val largeBitmap = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.RED)
            setPixel(0, 0, AndroidColor.TRANSPARENT)
        }
        val largeDrawable = BitmapDrawable(app.resources, largeBitmap)
        val boundedStandard = GameSpaceManager.decodeBoundedDrawableBitmap(
            largeDrawable,
            GameSpaceManager.MAX_ICON_DIMENSION_PX
        )
        assertNotNull(boundedStandard)
        val boundedAndroid = boundedStandard!!.asAndroidBitmap()
        assertEquals(96, boundedAndroid.width)
        assertEquals(48, boundedAndroid.height)
        assertEquals(ImageBitmapConfig.Argb8888, boundedStandard.config)
        assertEquals(0, AndroidColor.alpha(boundedAndroid.getPixel(0, 0)))

        // Small bitmap (64x48) is reused without re-allocating a new bitmap
        val smallBitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        val smallDrawable = BitmapDrawable(app.resources, smallBitmap)
        val reused = GameSpaceManager.decodeBoundedDrawableBitmap(
            smallDrawable,
            GameSpaceManager.MAX_ICON_DIMENSION_PX
        )
        assertNotNull(reused)
        assertSame(smallBitmap, reused!!.asAndroidBitmap())

        // Low-RAM device tightens icon size cap to 72px and LRU cache capacity to 24
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).setIsLowRamDevice(true)
        val (maxPx, maxCache) = GameSpaceManager.resolveIconPolicy(app)
        assertEquals(72, maxPx)
        assertEquals(24, maxCache)

        GameSpaceManager.getInstalledLaunchableApps(app)
        assertEquals(24, GameSpaceManager.cacheMaxSizeForTesting())
    }

    @Test
    fun `ScanScreen triggers storage analysis only when Storage tab is selected`() {
        var diagCalls = 0
        var storageCalls = 0
        val display = DeviceDiagnosticsEngine.analyzeDisplay(app)
        val battery = DeviceDiagnosticsEngine.analyzeBattery(app)
        val system = DeviceDiagnosticsEngine.analyzeSystemCompatibility(app)

        composeTestRule.setContent {
            ScanScreen(
                isScanning = false,
                results = emptyList(),
                bottleneckAnalysis = null,
                checklist = emptyList(),
                storageData = null,
                displayData = display,
                batteryData = battery,
                systemData = system,
                diagnosticReport = null,
                edgeResponseState = EdgeResponseState(),
                lastSwipeResult = null,
                onToggleChecklistItem = {},
                onStartScan = {},
                onRecordSwipe = {},
                onRecordEdgeHit = {},
                onResetEdgeTests = {},
                onClearAppCache = {},
                onRefreshDiagnostics = { diagCalls++ },
                isStorageAnalyzing = false,
                storageAnalysisError = null,
                onRefreshStorageAnalysis = { storageCalls++ }
            )
        }

        composeTestRule.waitForIdle()
        assertEquals("Opening Tab 0 must NOT scan storage", 0, storageCalls)

        composeTestRule.onNodeWithText("Storage").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Opening Storage tab must trigger on-demand storage scan", 1, storageCalls)
    }

    @Test
    fun `ScanScreen renders storage loading skeleton and error banner cleanly`() {
        val display = DeviceDiagnosticsEngine.analyzeDisplay(app)
        val battery = DeviceDiagnosticsEngine.analyzeBattery(app)
        val system = DeviceDiagnosticsEngine.analyzeSystemCompatibility(app)

        composeTestRule.setContent {
            ScanScreen(
                isScanning = false,
                results = emptyList(),
                bottleneckAnalysis = null,
                checklist = emptyList(),
                storageData = null,
                displayData = display,
                batteryData = battery,
                systemData = system,
                diagnosticReport = null,
                edgeResponseState = EdgeResponseState(),
                lastSwipeResult = null,
                onToggleChecklistItem = {},
                onStartScan = {},
                onRecordSwipe = {},
                onRecordEdgeHit = {},
                onResetEdgeTests = {},
                onClearAppCache = {},
                onRefreshDiagnostics = {},
                isStorageAnalyzing = false,
                storageAnalysisError = "Permission check interrupted",
                onRefreshStorageAnalysis = {}
            )
        }

        composeTestRule.onNodeWithText("Storage").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Storage Scan Failed").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry Scan").assertIsDisplayed()
    }
}
