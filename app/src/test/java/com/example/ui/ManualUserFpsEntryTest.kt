package com.example.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkRepository
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceStats
import com.example.data.GameBoostDatabase
import com.example.data.GameSpaceDao
import com.example.data.ManualFpsValidationResult
import com.example.data.ManualFpsValidator
import com.example.data.SessionReportEntity
import com.example.data.TelemetrySnapshot
import com.example.ui.screens.ManualUserFpsDialog
import com.example.ui.screens.ReportsScreen
import com.example.ui.theme.GameBoostTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManualUserFpsEntryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: GameBoostDatabase
    private lateinit var dao: GameSpaceDao

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.gameSpaceDao()
        BenchmarkRepository.clearHistory()
    }

    @After
    fun teardown() {
        db.close()
        BenchmarkRepository.clearHistory()
    }

    @Test
    fun testManualFpsValidatorRejectsInvalidAndAcceptsSupportedRange() {
        val invalidInputs = listOf("", "   ", "abc", "59fps", "0", "0.0", "-15", "NaN", "Infinity", "-Infinity", "0.5", "240.5", "999")
        for (raw in invalidInputs) {
            val result = ManualFpsValidator.validateInput(raw)
            assertTrue("Expected invalid for '$raw'", result is ManualFpsValidationResult.Invalid)
        }

        assertTrue(ManualFpsValidator.validateNumber(null) is ManualFpsValidationResult.Invalid)
        assertTrue(ManualFpsValidator.validateNumber(Float.NaN) is ManualFpsValidationResult.Invalid)
        assertTrue(ManualFpsValidator.validateNumber(Float.POSITIVE_INFINITY) is ManualFpsValidationResult.Invalid)
        assertTrue(ManualFpsValidator.validateNumber(Float.NEGATIVE_INFINITY) is ManualFpsValidationResult.Invalid)
        assertTrue(ManualFpsValidator.validateNumber(0f) is ManualFpsValidationResult.Invalid)
        assertTrue(ManualFpsValidator.validateNumber(-1f) is ManualFpsValidationResult.Invalid)
        assertTrue(ManualFpsValidator.validateNumber(241f) is ManualFpsValidationResult.Invalid)

        val valid1 = ManualFpsValidator.validateInput("1")
        val valid595 = ManualFpsValidator.validateInput("59.5")
        val valid240 = ManualFpsValidator.validateInput("240")
        assertTrue(valid1 is ManualFpsValidationResult.Valid && valid1.fps == 1.0f)
        assertTrue(valid595 is ManualFpsValidationResult.Valid && valid595.fps == 59.5f)
        assertTrue(valid240 is ManualFpsValidationResult.Valid && valid240.fps == 240.0f)
    }

    @Test
    fun testRoomPersistenceSaveEditRemovePreservesSessionIdentityAndOtherMetrics() = runBlocking {
        val snapshot = TelemetrySnapshot(60, 36.2f, "Normal", 3.1f, 24, 3, 90f)
        val sessionA = sampleReport(
            id = "sess_a",
            label = "Match A",
            durationSec = 420,
            peakTemp = 38.4f,
            startBatt = 88,
            endBatt = 80,
            avgPing = 26,
            userFps = null,
            snapshots = listOf(snapshot)
        )
        val sessionB = sampleReport(
            id = "sess_b",
            label = "Match B",
            durationSec = 310,
            peakTemp = 36.0f,
            startBatt = 95,
            endBatt = 90,
            avgPing = 30,
            userFps = null
        )

        dao.insertSessionReport(SessionReportEntity.fromDomain(sessionA))
        dao.insertSessionReport(SessionReportEntity.fromDomain(sessionB))

        // Save valid User-Reported FPS to sessionA
        val updatedRows = dao.updateUserReportedFps("sess_a", 58.5f)
        assertEquals(1, updatedRows)

        val afterSave = dao.getAllSessionReports().map { it.toDomain() }.associateBy { it.id }
        val reloadedA = afterSave["sess_a"]!!
        val reloadedB = afterSave["sess_b"]!!

        assertEquals(58.5f, reloadedA.userReportedFps!!, 0.01f)
        assertNull(reloadedB.userReportedFps)
        // Unrelated metrics preserved intact
        assertEquals(420, reloadedA.durationSeconds)
        assertEquals(38.4f, reloadedA.peakTempC, 0.01f)
        assertEquals(88, reloadedA.startBatteryLevel)
        assertEquals(80, reloadedA.endBatteryLevel)
        assertEquals(26, reloadedA.avgPingMs)
        assertEquals(1, reloadedA.snapshots.size)
        assertEquals("Match A", reloadedA.sessionLabel)

        // Edit User-Reported FPS
        dao.updateUserReportedFps("sess_a", 60.0f)
        val flowReloaded = dao.getAllSessionReportsFlow().first().map { it.toDomain() }
        assertEquals(60.0f, flowReloaded.first { it.id == "sess_a" }.userReportedFps!!, 0.01f)

        // Delete (set back to null)
        dao.updateUserReportedFps("sess_a", null)
        val afterRemove = dao.getAllSessionReports().map { it.toDomain() }.first { it.id == "sess_a" }
        assertNull(afterRemove.userReportedFps)
        assertEquals(420, afterRemove.durationSeconds)

        // Non-existent session updates 0 rows
        assertEquals(0, dao.updateUserReportedFps("missing_id", 60f))
    }

    @Test
    fun testManualFpsDialogValidationAndCancelDoNotSave() {
        var savedValue: Float? = -999f
        var dismissCount = 0
        val report = sampleReport(id = "r_valid", label = "Ranked Run", userFps = null)

        composeTestRule.setContent {
            GameBoostTheme {
                ManualUserFpsDialog(
                    report = report,
                    onSave = { savedValue = it },
                    onDismiss = { dismissCount++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("User-Reported FPS").assertIsDisplayed()
        composeTestRule.onNodeWithText("ZeroX Boost does not measure external game FPS", substring = true).assertIsDisplayed()

        // Empty input rejected
        composeTestRule.onNodeWithTag("manual_fps_save_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("manual_fps_validation_error").assertIsDisplayed()
        assertEquals(-999f, savedValue)

        // Zero / negative / non-numeric / out-of-range rejected
        for (badInput in listOf("0", "-10", "abc", "NaN", "300")) {
            composeTestRule.onNodeWithTag("manual_fps_input").performTextClearance()
            composeTestRule.onNodeWithTag("manual_fps_input").performTextInput(badInput)
            composeTestRule.onNodeWithTag("manual_fps_save_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("manual_fps_validation_error").assertIsDisplayed()
            assertEquals(-999f, savedValue)
        }

        // Cancel dismisses without saving
        composeTestRule.onNodeWithTag("manual_fps_input").performTextClearance()
        composeTestRule.onNodeWithTag("manual_fps_input").performTextInput("60")
        composeTestRule.onNodeWithTag("manual_fps_cancel_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
        assertEquals(-999f, savedValue)
    }

    @Test
    fun testOverwriteAndRemoveRequireConfirmation() {
        var savedResult: Float? = -1f
        val report = sampleReport(id = "r_edit", label = "Turbo Match", userFps = 55.0f)

        composeTestRule.setContent {
            GameBoostTheme {
                ManualUserFpsDialog(
                    report = report,
                    onSave = { savedResult = it },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Changing existing value requires explicit overwrite confirmation
        composeTestRule.onNodeWithTag("manual_fps_input").performTextClearance()
        composeTestRule.onNodeWithTag("manual_fps_input").performTextInput("60")
        composeTestRule.onNodeWithTag("manual_fps_save_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("manual_fps_overwrite_confirm_box").assertIsDisplayed()
        assertEquals(-1f, savedResult)

        composeTestRule.onNodeWithTag("manual_fps_confirm_overwrite_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(60.0f, savedResult!!, 0.01f)
    }

    @Test
    fun testReportsScreenSaveEditRemoveRefreshesIntelligenceDashboardAndCorrectSession() {
        val s1 = sampleReport(id = "sess_1", label = "Session One", userFps = null, peakTemp = 37.0f)
        val s2 = sampleReport(id = "sess_2", label = "Session Two", userFps = null, peakTemp = 36.5f)

        composeTestRule.setContent {
            GameBoostTheme {
                var sessions by remember { mutableStateOf(listOf(s1, s2)) }
                ReportsScreen(
                    stats = DeviceStats(deviceModel = "Redmi A7"),
                    isBenchmarking = false,
                    benchmarkSeconds = 0,
                    benchmarkSessions = sessions,
                    onStartBenchmark = { _, _, _, _, _ -> },
                    onStopBenchmark = { _, _ -> },
                    onUpdateUserReportedFps = { targetId, newFps ->
                        sessions = sessions.map {
                            if (it.id == targetId) it.copy(userReportedFps = newFps) else it
                        }
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Initially no User-Reported FPS insight on dashboard
        composeTestRule.onNodeWithTag("insight_card_user_reported_fps").assertDoesNotExist()

        // Add FPS from dashboard primary action -> associates with sess_1
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_edit_user_fps_button"))
        composeTestRule.onNodeWithTag("dashboard_edit_user_fps_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("manual_fps_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("manual_fps_input").performTextInput("59.5")
        composeTestRule.onNodeWithTag("manual_fps_save_button").performClick()
        composeTestRule.waitForIdle()

        // Dashboard refreshes immediately with User-Reported FPS insight
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("insight_card_user_reported_fps"))
        composeTestRule.onNodeWithTag("insight_card_user_reported_fps").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("59.5 FPS (Reported)").assertExists()

        // Session One card shows 59.5 FPS while Session Two stays Not Provided
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("session_user_fps_section_sess_1"))
        composeTestRule.onNodeWithTag("session_remove_user_fps_sess_1").assertExists()
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("session_user_fps_section_sess_2"))
        composeTestRule.onNodeWithTag("session_remove_user_fps_sess_2").assertDoesNotExist()

        // Remove User-Reported FPS from Session One with confirmation
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("session_remove_user_fps_sess_1"))
        composeTestRule.onNodeWithTag("session_remove_user_fps_sess_1").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("manual_fps_remove_confirm_box").assertIsDisplayed()
        composeTestRule.onNodeWithTag("manual_fps_confirm_remove_button").performClick()
        composeTestRule.waitForIdle()

        // Dashboard hides User-Reported FPS insight once removed (null)
        composeTestRule.onNodeWithTag("insight_card_user_reported_fps").assertDoesNotExist()
        assertFalse(ManualFpsValidator.validateNumber(null) is ManualFpsValidationResult.Valid)
    }

    @Test
    fun testGameSpaceRepositoryValidatesAndPersistsUserReportedFps() = runBlocking {
        val repo = com.example.data.GameSpaceRepository(context)
        repo.clearSessions()

        val original = sampleReport(
            id = "repo_sess_1",
            label = "Repo Session",
            durationSec = 540,
            peakTemp = 39.1f,
            startBatt = 85,
            endBatt = 77,
            avgPing = 22,
            userFps = null
        )
        repo.saveSessionReport(original)

        // Reject invalid floats at repository boundary without altering saved null
        for (bad in listOf(0f, -10f, Float.NaN, Float.POSITIVE_INFINITY, 241f)) {
            assertFalse(repo.updateSessionUserReportedFps("repo_sess_1", bad))
            val reloaded = repo.sessionsFlow.first().first { it.id == "repo_sess_1" }
            assertNull(reloaded.userReportedFps)
        }

        // Persist valid value through repository
        assertTrue(repo.updateSessionUserReportedFps("repo_sess_1", 59.8f))
        val afterSave = repo.sessionsFlow.first().first { it.id == "repo_sess_1" }
        assertEquals(59.8f, afterSave.userReportedFps!!, 0.01f)
        assertEquals(540, afterSave.durationSeconds)
        assertEquals(39.1f, afterSave.peakTempC, 0.01f)

        // Clear back to null
        assertTrue(repo.updateSessionUserReportedFps("repo_sess_1", null))
        val afterClear = repo.sessionsFlow.first().first { it.id == "repo_sess_1" }
        assertNull(afterClear.userReportedFps)

        repo.clearSessions()
    }

    private fun sampleReport(
        id: String,
        label: String,
        durationSec: Int = 300,
        peakTemp: Float = 36.5f,
        startBatt: Int = 90,
        endBatt: Int = 82,
        avgPing: Int = 25,
        userFps: Float? = null,
        snapshots: List<TelemetrySnapshot> = emptyList()
    ): BenchmarkSessionReport {
        return BenchmarkSessionReport(
            id = id,
            sessionLabel = label,
            gameTitle = "Free Fire MAX",
            packageName = "com.dts.freefiremax",
            durationSeconds = durationSec,
            startTempC = 32.0f,
            peakTempC = peakTemp,
            startBatteryLevel = startBatt,
            endBatteryLevel = endBatt,
            startThermalStatus = "Normal",
            peakThermalStatus = "Normal",
            avgAvailRamGb = 3.2f,
            minAvailRamGb = 2.8f,
            avgPingMs = avgPing,
            avgJitterMs = 4,
            displayRefreshRateHz = 90f,
            userReportedFps = userFps,
            throttlingObserved = false,
            conclusion = "Stable",
            snapshots = snapshots
        )
    }
}
