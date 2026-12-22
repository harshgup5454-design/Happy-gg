package com.example

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.commandcenter.*
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.ui.components.setThermalOrLowMemoryMotionSuppression
import com.example.ui.screens.CommandCenterScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommandCenterComprehensiveTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: GameBoostDatabase
    private val defaultGames = GameProfilesRepository.getDefaultProfiles()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        resetAllSingletons()
    }

    @After
    fun tearDown() {
        resetAllSingletons()
        db.close()
    }

    private fun resetAllSingletons() {
        DeviceControlEngine.systemIntWriteOverrideForTesting = null
        DeviceControlEngine.restoreOrderHook = null
        PowerEfficiencyEngine.resetForTesting(app)
        LowEndModeManager.resetForTesting(app)
        CommandCenterHistoryStore.resetForTesting(app)
        CommandVoiceAnnouncer.resetForTesting(app)
        GamePreparationManager.resetForTesting(app)
        QuickBoostEngine.resetForTesting(app)
        SessionLifecycleMarker.resetForTesting(app)
        OverlayPreferences.resetForTesting(app)
        DeviceMonitor.invalidateCache()
        DeviceCapabilityProbe.resetAllTestOverrides(app)
        NetworkMonitor.resetForTesting()
        NetworkMonitor.pingStabilityOverrideForTesting = NetworkBurstResult(
            avgPing = 24,
            minPing = 20,
            maxPing = 30,
            jitter = 3,
            dnsTimeMs = 12L,
            packetLossPercent = 0,
            timeoutCount = 0,
            successRate = 100f,
            rating = "Excellent Connection Stability"
        )
        setThermalOrLowMemoryMotionSuppression(false)
        GamingOverlayService.setViewModelTelemetryActive(false)
        GamingOverlayService.stopOverlay(app)
        ShadowSettings.setCanDrawOverlays(false)

        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        shadowOf(pm).setIsPowerSaveMode(false)
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        shadowOf(am).setIsLowRamDevice(false)

        setWriteSettingsAccess(true)
        setDndAccess(true)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 180)
        Settings.System.putInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        setWriteSettingsAccess(false)
        setDndAccess(false)
        drainMainLooper()
    }

    private fun setWriteSettingsAccess(granted: Boolean) {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED
        shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS,
            Process.myUid(),
            app.packageName,
            mode
        )
    }

    private fun setDndAccess(granted: Boolean) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(nm).setNotificationPolicyAccessGranted(granted)
    }

    private fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun makeCapabilityProfile(
        ramGb: Float,
        isLowRam: Boolean = ramGb <= 4.0f,
        tier: CapabilityTier = if (ramGb <= 3.5f) CapabilityTier.LOW_END else CapabilityTier.BALANCED
    ): DeviceCapabilityProfile {
        return DeviceCapabilityProfile(
            buildFingerprint = "test/device/$ramGb",
            tier = tier,
            confidenceScore = 88,
            classificationEvidence = listOf("RAM ${ramGb}GB"),
            ram = RamCapability(
                totalRamGb = ramGb,
                availableRamGb = ramGb * 0.45f,
                isLowRamDevice = isLowRam,
                isLowMemory = false,
                memoryClassMb = if (isLowRam) 192 else 512,
                largeMemoryClassMb = if (isLowRam) 256 else 512,
                summary = "$ramGb GB Total"
            ),
            cpu = CpuCapability(
                socModel = "Test SoC",
                socManufacturer = "Qualcomm",
                supportedAbis = listOf("arm64-v8a"),
                availableProcessors = 8,
                cpuFrequencyInfoAvailable = true,
                summary = "8 Cores",
                clustersSummary = listOf("Cluster 0: 2000 MHz"),
                peakReadableMaxMhz = 2400,
                adpfHeadroomSupported = false
            ),
            gpu = GpuCapability(
                glRenderer = "Adreno 640",
                glVendor = "Qualcomm",
                glVersion = "OpenGL ES 3.2",
                vulkanHardwareLevel = "Vulkan 1.1",
                isProbeSuccess = true,
                probeError = null,
                summary = "Adreno 640",
                gpuFamily = GpuFamily.ADRENO,
                gpuTier = GpuPerformanceTier.MID_RANGE,
                isVulkanSupported = true,
                vulkanLevelInt = 0,
                vulkanVersionText = "Vulkan 1.1"
            ),
            display = DisplayCapability(60f, listOf(60f), "1080 x 2400 px", "60 Hz", 60f),
            thermal = ThermalCapability(0, "None", false, -1f, emptyList(), "SUPPORTED_READABLE", "Normal"),
            oemGamingApps = emptyList(),
            probedAtMs = 1L
        )
    }

    private fun makeThermalSnapshot(
        code: Int,
        label: String,
        tempC: Float,
        headroom: Float = 1.0f
    ): ThermalSnapshot = ThermalSnapshot(
        thermalStatusCode = code,
        thermalStatusLabel = label,
        isEventDrivenSupported = true,
        thermalHeadroom = headroom,
        isThermalHeadroomSupported = true,
        thermalThresholds = listOf(0.8f, 1.0f),
        batteryTemperatureC = tempC,
        isBatteryTempFallback = false,
        batteryTrend = BatteryTemperatureTrend.STABLE,
        sourceDescription = "$label / ${tempC}C"
    )

    // -------------------------------------------------------------------------
    // 1. Java-style command parser tests
    // -------------------------------------------------------------------------
    @Test
    fun `java parser supports multi statement commands comments and strict booleans`() {
        val cmd = """
            // Prepare tournament session
            ZeroX.workWithGameBooster("Free Fire");
            ZeroX.setMode("MAXIMUM_STABILITY");
            ZeroX.enableThermalGuard(true);
            ZeroX.setDnd(true);
            ZeroX.setScreenTimeout(300);
            ZeroX.execute();
        """.trimIndent()

        val parsed = ThreeLanguageCommandParser.parse(cmd, defaultGames)
        assertFalse(parsed.hasSyntaxErrors)
        assertEquals(CommandInputLanguage.JAVA_SYNTAX, parsed.language)
        assertEquals(CommandIntentType.WORK_WITH_GAME_BOOSTER, parsed.primaryIntent)
        assertEquals("Free Fire MAX", parsed.targetGameQuery)
        assertEquals(ZeroXOperatingMode.MAXIMUM_STABILITY, parsed.requestedMode)
        assertEquals(true, parsed.requestedThermalGuard)
        assertEquals(true, parsed.requestedDnd)
        assertEquals(300, parsed.requestedTimeoutSec)
        assertTrue(parsed.shouldExecuteImmediately)

        // Reject Python boolean literal inside Java syntax
        val badBool = ThreeLanguageCommandParser.parse("""ZeroX.enableThermalGuard(True);""", defaultGames)
        assertTrue(badBool.hasSyntaxErrors)
        assertTrue(badBool.syntaxErrors.first().contains("Java syntax expects 'true' or 'false'"))
    }

    // -------------------------------------------------------------------------
    // 2. Python-style command parser tests
    // -------------------------------------------------------------------------
    @Test
    fun `python parser supports snake case named args comments and single quotes`() {
        val cmd = """
            # Low resource python workflow
            zerox.work_with_game_booster(game='BGMI')
            zerox.set_mode('MAXIMUM_EFFICIENCY')
            zerox.enable_thermal_guard(True)
            zerox.enable_battery_guard(True)
            zerox.set_no_hud_mode(True)
            zerox.execute()
        """.trimIndent()

        val parsed = ThreeLanguageCommandParser.parse(cmd, defaultGames)
        assertFalse(parsed.hasSyntaxErrors)
        assertEquals(CommandInputLanguage.PYTHON_SYNTAX, parsed.language)
        assertEquals("BGMI / PUBG Mobile", parsed.targetGameQuery)
        assertEquals(ZeroXOperatingMode.MAXIMUM_EFFICIENCY, parsed.requestedMode)
        assertEquals(true, parsed.requestedThermalGuard)
        assertEquals(true, parsed.requestedBatteryGuard)
        assertEquals(true, parsed.requestedNoHudMode)
        assertTrue(parsed.shouldExecuteImmediately)

        // Reject lowercase Java boolean in Python syntax
        val badBool = ThreeLanguageCommandParser.parse("""zerox.enable_thermal_guard(true)""", defaultGames)
        assertTrue(badBool.hasSyntaxErrors)
        assertTrue(badBool.syntaxErrors.first().contains("Python syntax expects 'True' or 'False'"))
    }

    // -------------------------------------------------------------------------
    // 3. Normal English intent recognition & 4. Cross-language equivalence
    // -------------------------------------------------------------------------
    @Test
    fun `all three languages map equivalent multi instruction workflows to equivalent plans`() {
        val javaCmd = """
            ZeroX.workWithGameBooster("Free Fire");
            ZeroX.setMode("MAXIMUM_STABILITY");
            ZeroX.enableThermalGuard(true);
            ZeroX.reduceBackgroundWork();
        """.trimIndent()
        val pythonCmd = """
            zerox.work_with_game_booster("Free Fire")
            zerox.set_mode("MAXIMUM_STABILITY")
            zerox.enable_thermal_guard(True)
            zerox.reduce_background_work()
        """.trimIndent()
        val englishCmd = "Prepare my phone for Free Fire. Prioritize stable performance, reduce unnecessary background work and protect my phone from overheating."

        val pJava = ThreeLanguageCommandParser.parse(javaCmd, defaultGames)
        val pPy = ThreeLanguageCommandParser.parse(pythonCmd, defaultGames)
        val pEn = ThreeLanguageCommandParser.parse(englishCmd, defaultGames)

        assertFalse(pJava.hasSyntaxErrors)
        assertFalse(pPy.hasSyntaxErrors)
        assertFalse(pEn.hasSyntaxErrors)
        assertEquals(CommandInputLanguage.ENGLISH_NATURAL, pEn.language)

        listOf(pJava, pPy, pEn).forEach { parsed ->
            assertEquals(CommandIntentType.WORK_WITH_GAME_BOOSTER, parsed.primaryIntent)
            assertEquals("Free Fire MAX", parsed.targetGameQuery)
            assertEquals(ZeroXOperatingMode.MAXIMUM_STABILITY, parsed.requestedMode)
            assertEquals(true, parsed.requestedThermalGuard)
            assertTrue(parsed.requestedReduceBackgroundWorkload)
        }
    }

    // -------------------------------------------------------------------------
    // 5. Invalid syntax, blocked shell/root/eval, and ambiguous clarification
    // -------------------------------------------------------------------------
    @Test
    fun `parser safely blocks unsafe tokens rejects broken syntax and flags ambiguity`() {
        val blocked = ThreeLanguageCommandParser.parse("Runtime.getRuntime().exec(\"su -c am force-stop com.game\")", defaultGames)
        assertEquals(CommandIntentType.UNSUPPORTED_OPERATION, blocked.primaryIntent)
        assertTrue(blocked.unsupportedReasons.isNotEmpty())

        val syntaxErr = ThreeLanguageCommandParser.parse("ZeroX.setScreenTimeout(\"invalid\")", defaultGames)
        assertTrue(syntaxErr.hasSyntaxErrors)

        val ambiguous = ThreeLanguageCommandParser.parse("optimize", defaultGames)
        assertTrue(ambiguous.isAmbiguous)
        assertTrue(ambiguous.clarificationOptions.size >= 2)
    }

    // -------------------------------------------------------------------------
    // 6. Master command orchestration & 7. Permission handling & 13. Verification
    // -------------------------------------------------------------------------
    @Test
    fun `master command orchestration handles missing permissions safely and verifies once granted`() = runBlocking {
        val parsed = ThreeLanguageCommandParser.parse(
            """
            zerox.work_with_game_booster("Free Fire")
            zerox.set_mode("MAXIMUM_STABILITY")
            zerox.set_dnd(True)
            zerox.set_screen_timeout(300)
            zerox.set_brightness(210)
            zerox.set_auto_rotate_lock(True)
            zerox.check_network()
            zerox.execute()
            """.trimIndent(),
            defaultGames
        )

        // Missing WRITE_SETTINGS + DND_ACCESS -> actions marked PERMISSION_DEPENDENT, skipped on execute
        val planWithoutPerms = MasterCommandOrchestrator.buildExecutionPlan(app, parsed, defaultGames)
        assertTrue(planWithoutPerms.permissionBlockedCount >= 4)
        assertTrue(planWithoutPerms.requiredPermissions.any { it.type == AppPermissionType.WRITE_SETTINGS && !it.isGranted })
        assertTrue(planWithoutPerms.requiredPermissions.any { it.type == AppPermissionType.DND_ACCESS && !it.isGranted })
        assertNotNull(planWithoutPerms.deviceIqReport)
        assertNotNull(planWithoutPerms.fpsReport)
        assertTrue(planWithoutPerms.proposedActions.any { it.supportLevel == ActionSupportLevel.MANUAL_ONLY })

        val skippedReport = MasterCommandOrchestrator.executePlan(app, planWithoutPerms, db)
        assertEquals(CommandExecutionState.PARTIALLY_COMPLETED, skippedReport.executionState)
        assertTrue(skippedReport.skippedCount >= 4)
        // Ensure settings were NOT modified without permission
        assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))

        // Grant WRITE_SETTINGS and DND_ACCESS -> execute and verify real system readback
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val planWithPerms = MasterCommandOrchestrator.buildExecutionPlan(app, parsed, defaultGames)
        assertEquals(0, planWithPerms.permissionBlockedCount)

        var bgSuspendedCallback = false
        val reportWithPerms = MasterCommandOrchestrator.executePlan(
            context = app,
            plan = planWithPerms,
            database = db,
            onSuspendZeroXWorkload = { bgSuspendedCallback = true }
        )

        assertTrue(bgSuspendedCallback)
        assertTrue(reportWithPerms.verifiedCount >= 7)
        assertEquals(0, reportWithPerms.failedCount)
        assertEquals(300_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(210, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(0, Settings.System.getInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION))
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALARMS, nm.currentInterruptionFilter)

        // Room baseline exists
        assertNotNull(db.deviceControlDao().getSavedSystemState())
    }

    // -------------------------------------------------------------------------
    // 8. Capability restrictions & 9. Four operating modes & 10. Low-end policies
    // -------------------------------------------------------------------------
    @Test
    fun `four operating modes and low end memory policy adapt cadence and flags accurately`() = runBlocking {
        // Default must be SMART_ADAPTIVE
        assertEquals(ZeroXOperatingMode.SMART_ADAPTIVE, PowerEfficiencyEngine.getSelectedMode(app))

        val highRamCap = makeCapabilityProfile(ramGb = 8.0f, isLowRam = false, tier = CapabilityTier.HIGH_PERFORMANCE)
        val normalStats = DeviceStats(totalMemoryGb = 8.0f, availableMemoryGb = 4.5f, batteryLevelPercent = 85)

        val balancedEval = PowerEfficiencyEngine.setOperatingMode(app, ZeroXOperatingMode.BALANCED_PERFORMANCE, highRamCap, normalStats)
        assertEquals(ZeroXOperatingMode.BALANCED_PERFORMANCE, balancedEval.effectiveMode)

        val effEval = PowerEfficiencyEngine.setOperatingMode(app, ZeroXOperatingMode.MAXIMUM_EFFICIENCY, highRamCap, normalStats)
        assertEquals(ZeroXOperatingMode.MAXIMUM_EFFICIENCY, effEval.effectiveMode)
        assertTrue(effEval.recommendedPollingIntervalMs >= 30_000L)
        assertTrue(effEval.suppressAnimations)
        assertTrue(effEval.suppressHeavyGraphics)
        assertTrue(effEval.deferNetworkProbes)

        val stabEval = PowerEfficiencyEngine.setOperatingMode(app, ZeroXOperatingMode.MAXIMUM_STABILITY, highRamCap, normalStats)
        assertEquals(ZeroXOperatingMode.MAXIMUM_STABILITY, stabEval.effectiveMode)
        assertTrue(stabEval.recommendedPollingIntervalMs >= 20_000L)

        // Low-RAM (3 GB) + Smart Adaptive resolves automatically to MAXIMUM_EFFICIENCY & lowEndPolicyActive
        PowerEfficiencyEngine.setOperatingMode(app, ZeroXOperatingMode.SMART_ADAPTIVE, highRamCap, normalStats)
        val lowRamCap = makeCapabilityProfile(ramGb = 3.0f, isLowRam = true, tier = CapabilityTier.LOW_END)
        val lowRamStats = DeviceStats(totalMemoryGb = 3.0f, availableMemoryGb = 0.8f, batteryLevelPercent = 80)
        val lowEndEval = PowerEfficiencyEngine.evaluate(app, lowRamCap, lowRamStats)
        assertEquals(ZeroXOperatingMode.MAXIMUM_EFFICIENCY, lowEndEval.effectiveMode)
        assertTrue(lowEndEval.lowEndPolicyActive)
        assertTrue(lowEndEval.suppressHeavyGraphics)

        // Lifecycle background suspension
        val bgEval = PowerEfficiencyEngine.onAppLifecycleChanged(app, isBackgrounded = true, capabilityProfile = highRamCap, stats = normalStats)
        assertTrue(bgEval.isAppBackgrounded)
        assertTrue(bgEval.suspendNonEssentialMonitoring)
        assertTrue(bgEval.recommendedPollingIntervalMs >= 45_000L)
    }

    // -------------------------------------------------------------------------
    // 11. Thermal and battery adaptation
    // -------------------------------------------------------------------------
    @Test
    fun `battery saver and thermal stress cause smart adaptive backoff and warnings`() = runBlocking {
        val midCap = makeCapabilityProfile(ramGb = 8.0f, isLowRam = false, tier = CapabilityTier.BALANCED)
        val hotBatteryStats = DeviceStats(
            totalMemoryGb = 8.0f,
            availableMemoryGb = 4.0f,
            batteryLevelPercent = 14,
            isPowerSaveMode = true,
            batteryTemperatureC = 43.2f,
            powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_SEVERE,
            powerManagerThermalStatus = "Severe",
            isThermalStatusSupported = true
        )
        val hotThermal = makeThermalSnapshot(PowerManager.THERMAL_STATUS_SEVERE, "Severe", 43.2f, 1.0f)

        val eval = PowerEfficiencyEngine.evaluate(app, midCap, hotBatteryStats, hotThermal)
        assertEquals(ZeroXOperatingMode.MAXIMUM_EFFICIENCY, eval.effectiveMode)
        assertTrue(eval.batteryBackoffActive)
        assertTrue(eval.deferNetworkProbes)
        assertTrue(eval.deferWifiLock)
        assertEquals(ProtectionSeverity.CRITICAL, eval.thermalRiskLevel)

        // Anti-thrash hysteresis keeps MAXIMUM_STABILITY across ADVISORY thermal fluctuations
        PowerEfficiencyEngine.resetForTesting(app)
        val warmStats = DeviceStats(totalMemoryGb = 8.0f, availableMemoryGb = 4.5f, batteryLevelPercent = 75)
        val warningThermal = makeThermalSnapshot(2, "Moderate", 40.5f, 0.9f)
        val firstWarm = PowerEfficiencyEngine.evaluate(app, midCap, warmStats, warningThermal)
        assertEquals(ZeroXOperatingMode.MAXIMUM_STABILITY, firstWarm.effectiveMode)
        val advisoryThermal = makeThermalSnapshot(1, "Light", 38.2f, 0.7f)
        val stillStable = PowerEfficiencyEngine.evaluate(app, midCap, warmStats, advisoryThermal)
        assertEquals(ZeroXOperatingMode.MAXIMUM_STABILITY, stillStable.effectiveMode)
    }

    // -------------------------------------------------------------------------
    // 12. Session restoration via SessionRestorationCoordinator
    // -------------------------------------------------------------------------
    @Test
    fun `restore command reverts system settings and clears room baseline via coordinator`() = runBlocking {
        setWriteSettingsAccess(true)
        setDndAccess(true)

        val prepCmd = ThreeLanguageCommandParser.parse(
            """
            ZeroX.workWithGameBooster("Free Fire");
            ZeroX.setDnd(true);
            ZeroX.setScreenTimeout(600);
            ZeroX.setBrightness(220);
            ZeroX.setAutoRotateLock(true);
            """.trimIndent(),
            defaultGames
        )
        val prepPlan = MasterCommandOrchestrator.buildExecutionPlan(app, prepCmd, defaultGames)
        MasterCommandOrchestrator.executePlan(app, prepPlan, db)
        assertNotNull(db.deviceControlDao().getSavedSystemState())
        assertEquals(600_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))

        // Execute restore command
        val restoreCmd = ThreeLanguageCommandParser.parse("Restore my phone settings and end session", defaultGames)
        val restorePlan = MasterCommandOrchestrator.buildExecutionPlan(app, restoreCmd, defaultGames)
        val restoreReport = MasterCommandOrchestrator.executePlan(app, restorePlan, db)

        assertEquals(CommandExecutionState.COMPLETED, restoreReport.executionState)
        assertNull(db.deviceControlDao().getSavedSystemState())
        assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(180, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(1, Settings.System.getInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION))
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    // -------------------------------------------------------------------------
    // 14. Unsupported operations honestly rejected & 15. Bounded History & Saved Configs
    // -------------------------------------------------------------------------
    @Test
    fun `history stays bounded saved configs validate against thermal and unsupported methods stay rejected`() = runBlocking {
        val unsupported = ThreeLanguageCommandParser.parse("zerox.overclock()", defaultGames)
        val plan = MasterCommandOrchestrator.buildExecutionPlan(app, unsupported, defaultGames)
        assertEquals(CommandExecutionState.UNSUPPORTED, plan.state)
        val rep = MasterCommandOrchestrator.executePlan(app, plan, db)
        assertEquals(CommandExecutionState.UNSUPPORTED, rep.executionState)
        assertEquals(1, rep.unsupportedCount)

        // Bounded history <= 25
        for (i in 1..30) {
            CommandCenterHistoryStore.recordHistory(
                app,
                CommandHistoryEntry(
                    commandId = "cmd_$i",
                    rawCommand = "zerox.analyze_device($i)",
                    language = CommandInputLanguage.PYTHON_SYNTAX,
                    primaryIntent = CommandIntentType.ANALYZE_DEVICE,
                    targetGameTitle = "Device $i",
                    executionState = CommandExecutionState.COMPLETED,
                    timestampMs = 1000L + i
                )
            )
        }
        assertEquals(CommandCenterHistoryStore.MAX_HISTORY_ENTRIES, CommandCenterHistoryStore.loadHistory(app).size)
        CommandCenterHistoryStore.clearHistory(app)
        assertTrue(CommandCenterHistoryStore.loadHistory(app).isEmpty())

        // Saved Config validation under severe thermal pressure adjusts Maximum Stability -> Maximum Efficiency
        val cfg = SavedGamingConfig(
            id = "cfg_1",
            name = "Tournament Stable",
            targetGameTitle = "Free Fire MAX",
            targetPackageName = "com.dts.freefiremax",
            operatingMode = ZeroXOperatingMode.MAXIMUM_STABILITY,
            enableThermalGuard = true,
            enableBatteryGuard = true,
            enableDnd = true,
            adjustScreenTimeoutSec = 300,
            adjustBrightness = null,
            lockAutoRotate = true,
            preferNoHudMode = false,
            reduceBackgroundWorkload = true,
            createdAtMs = 1234L
        )
        CommandCenterHistoryStore.saveConfig(app, cfg)
        assertEquals(1, CommandCenterHistoryStore.loadSavedConfigs(app).size)

        val hotValidation = CommandCenterHistoryStore.validateSavedConfig(
            config = cfg,
            capabilityProfile = makeCapabilityProfile(3.0f, isLowRam = true),
            thermalSnapshot = makeThermalSnapshot(3, "Severe", 43.0f, 1.0f),
            lowEndActive = true,
            canWriteSettings = false,
            canAccessDnd = false
        )
        assertFalse(hotValidation.isCompatible)
        assertEquals(ZeroXOperatingMode.MAXIMUM_EFFICIENCY, hotValidation.adjustedMode)
        assertTrue(hotValidation.requiresPermissions.contains("Do Not Disturb Access"))
        assertTrue(hotValidation.requiresPermissions.contains("Modify System Settings"))
        assertTrue(hotValidation.warnings.any { it.contains("Low-RAM") })
    }

    // -------------------------------------------------------------------------
    // 16. Failure recovery when Settings write declines & Cancellation handling
    // -------------------------------------------------------------------------
    @Test
    fun `failed system write never reports verified success and cancellation is handled cleanly`() = runBlocking {
        setWriteSettingsAccess(true)
        DeviceControlEngine.systemIntWriteOverrideForTesting = { _, _ -> false }

        val parsed = ThreeLanguageCommandParser.parse("""ZeroX.setAutoRotateLock(true); ZeroX.setScreenTimeout(300);""", defaultGames)
        val plan = MasterCommandOrchestrator.buildExecutionPlan(app, parsed, defaultGames)
        val report = MasterCommandOrchestrator.executePlan(app, plan, db)

        assertTrue(report.failedCount >= 1)
        assertEquals(0, report.verifiedCount)
        assertEquals(CommandExecutionState.FAILED, report.executionState)
        assertEquals(1, Settings.System.getInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION))

        // Controller cancel before execute records CANCELLED
        val controller = CommandCenterController(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main), db)
        controller.analyzeCommand(app, """ZeroX.analyzeDevice();""", defaultGames)
        drainMainLooper()
        Thread.sleep(60)
        drainMainLooper()
        controller.cancelActivePlanOrExecution(app)
        Thread.sleep(40)
        drainMainLooper()
        assertEquals(CommandExecutionState.CANCELLED, controller.uiState.value.executionState)
        controller.cancelActiveJobs()
    }

    // -------------------------------------------------------------------------
    // 17. Compose UI tests on CommandCenterScreen, Dashboard & ToolsHub entry cards
    // -------------------------------------------------------------------------
    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
    fun `command center ui accepts commands shows preview executes verifies switches modes and clears history`() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val viewModel = GameBoostViewModel(app)

        composeTestRule.setContent {
            val state by viewModel.commandCenterState.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(Unit) {
                viewModel.ensureCommandCenterLoaded(app)
            }
            GameBoostTheme {
                CommandCenterScreen(
                    uiState = state,
                    onBackClick = {},
                    onInputChanged = { viewModel.updateCommandCenterInput(app, it) },
                    onAnalyzeCommand = { viewModel.analyzeCommandCenterInput(app, it) },
                    onExecutePlan = { viewModel.executeActiveCommandCenterPlan(app) },
                    onCancelPlan = { viewModel.cancelCommandCenterExecution(app) },
                    onRestoreSessionSettings = { viewModel.restoreFromCommandCenter(app) },
                    onSelectOperatingMode = { viewModel.selectCommandCenterMode(app, it) },
                    onToggleThermalGuard = { viewModel.setCommandCenterThermalGuard(app, it) },
                    onToggleBatteryGuard = { viewModel.setCommandCenterBatteryGuard(app, it) },
                    onSaveConfig = { viewModel.saveCommandCenterConfig(app) },
                    onLoadConfig = { viewModel.loadSavedCommandCenterConfig(app, it) },
                    onDeleteConfig = { viewModel.deleteSavedCommandCenterConfig(app, it) },
                    onClearHistory = { viewModel.clearCommandCenterHistory(app) },
                    onDismissBanner = { viewModel.clearCommandCenterBanner() },
                    onOpenPermissionSettings = {},
                    onNavigateRoute = {}
                )
            }
        }

        composeTestRule.waitForIdle()

        // 1. Enter Python command and verify language detection badge + plan preview
        composeTestRule.onNodeWithTag("command_center_input")
            .performTextReplacement("zerox.work_with_game_booster(\"Free Fire\")\nzerox.set_mode(\"balanced\")\nzerox.execute()")
        composeTestRule.onNodeWithText("PYTHON SYNTAX", ignoreCase = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("command_center_lazy_column")
            .performScrollToNode(hasTestTag("command_center_analyze_button"))
        composeTestRule.onNodeWithTag("command_center_analyze_button").performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(hasTestTag("command_center_plan_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("command_center_plan_card").assertIsDisplayed()

        // 2. Approve & Execute -> Verification Report appears
        composeTestRule.onNodeWithTag("command_center_lazy_column")
            .performScrollToNode(hasTestTag("command_center_execute_button"))
        composeTestRule.onNodeWithTag("command_center_execute_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(hasTestTag("command_center_report_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("command_center_report_card").assertIsDisplayed()

        // 3. Scroll down to Power mode selector and switch to MAXIMUM_EFFICIENCY
        composeTestRule.onNodeWithTag("command_center_lazy_column")
            .performScrollToNode(hasTestTag("mode_chip_maximum_efficiency"))
        composeTestRule.onNodeWithTag("mode_chip_maximum_efficiency").performClick()
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            viewModel.commandCenterState.value.powerEfficiency?.selectedMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY
        }

        // 4. Clear history button works
        composeTestRule.onNodeWithTag("command_center_lazy_column")
            .performScrollToNode(hasTestTag("command_center_clear_history_button"))
        composeTestRule.onNodeWithTag("command_center_clear_history_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            viewModel.commandCenterState.value.history.isEmpty()
        }
    }

    @Test
    fun `dashboard and tools hub expose working command center entry cards`() {
        var dashboardNavigated = false
        var toolsNavigated = false
        var showTools by mutableStateOf(false)

        composeTestRule.setContent {
            GameBoostTheme {
                if (!showTools) {
                    DashboardScreen(
                        stats = DeviceStats(totalMemoryGb = 8f, availableMemoryGb = 4f),
                        networkStats = NetworkStats(),
                        bottleneckAnalysis = null,
                        onRunScanClick = {},
                        onOpenChecklistClick = {},
                        onNavigateToCommandCenter = { dashboardNavigated = true }
                    )
                } else {
                    ToolsHubScreen(
                        onNavigateToScan = {},
                        onNavigateToNetwork = {},
                        onNavigateToAim = {},
                        onNavigateToLab = {},
                        onNavigateToDeviceControl = {},
                        onNavigateToCommandCenter = { toolsNavigated = true }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_command_center_card"))
        composeTestRule.onNodeWithTag("dashboard_command_center_card").performClick()
        assertTrue(dashboardNavigated)

        showTools = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_command_center_card").assertIsDisplayed().performClick()
        assertTrue(toolsNavigated)
    }

    @Test
    fun `voice announcer speaks running the command deduplicates and respects mute toggle`() {
        val spoken = mutableListOf<String>()
        CommandVoiceAnnouncer.testObserver = { spoken.add(it) }

        assertTrue(CommandVoiceAnnouncer.isEnabled(app))
        CommandVoiceAnnouncer.announceRunning(app)
        CommandVoiceAnnouncer.announceRunning(app)
        assertEquals(listOf("Running the command"), spoken)

        CommandVoiceAnnouncer.announceCompleted(app, CommandExecutionState.COMPLETED)
        assertEquals(listOf("Running the command", "Command completed"), spoken)

        CommandVoiceAnnouncer.setEnabled(app, false)
        assertFalse(CommandVoiceAnnouncer.isEnabled(app))
        CommandVoiceAnnouncer.announceRunning(app)
        assertEquals(2, spoken.size)
    }
}
