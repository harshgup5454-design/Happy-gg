package com.example

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceControlEngine
import com.example.data.GameBoostDatabase
import com.example.data.ProfileType
import com.example.data.QuickBoostEngine
import com.example.data.QuickBoostUiState
import com.example.data.SystemSettingsLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Gate0QuickBoostConcurrencyTest {

    private lateinit var app: Application
    private lateinit var database: GameBoostDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        QuickBoostEngine.ioDispatcher = Dispatchers.IO
        QuickBoostEngine.resetForTesting(app)
        database = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        setWriteSettingsAccess(true)
        setDndAccess(true)

        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 195)
        Settings.System.putInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @After
    fun tearDown() {
        QuickBoostEngine.resetForTesting(app)
        QuickBoostEngine.ioDispatcher = Dispatchers.IO
        database.close()
        setWriteSettingsAccess(false)
        setDndAccess(false)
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
        if (granted) {
            shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SETTINGS)
        }
    }

    private fun setDndAccess(granted: Boolean) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(nm).setNotificationPolicyAccessGranted(granted)
    }

    @Test
    fun interleavedRefreshApplyAndRestorePreserveOriginalBaselineAndConsistentState() = runBlocking {
        withTimeout(15_000L) {
            val jobs = (0 until 24).map { idx ->
                async(Dispatchers.Default) {
                    when (idx % 3) {
                        0 -> QuickBoostEngine.applyQuickBoostAsync(
                            context = app,
                            enableDnd = true,
                            reduceBrightness = true,
                            lockAutoRotate = true,
                            batteryTempC = 38.0f + (idx % 4)
                        )
                        1 -> QuickBoostEngine.refreshStateAsync(
                            context = app,
                            batteryTempC = 37.0f + (idx % 5)
                        )
                        else -> QuickBoostEngine.restoreQuickBoostAsync(
                            context = app,
                            batteryTempC = 36.0f
                        )
                    }
                }
            }
            jobs.awaitAll()

            // Final state in prefs and StateFlow must stay consistent
            assertEquals(
                QuickBoostEngine.hasActiveChanges(app),
                QuickBoostEngine.state.value.hasActiveReversibleChanges
            )

            // Final restore must return brightness and rotation to original pre-test baseline
            QuickBoostEngine.restoreQuickBoostAsync(app)
            assertFalse(QuickBoostEngine.hasActiveChanges(app))
            assertFalse(QuickBoostEngine.state.value.hasActiveReversibleChanges)
            assertEquals(
                195,
                Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            )
            assertEquals(
                1,
                Settings.System.getInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION)
            )
        }
    }

    @Test
    fun concurrentQuickBoostAndDeviceControlProfileOperationsDoNotDeadlockAndPreserveBaseline() = runBlocking {
        withTimeout(15_000L) {
            // Seed Quick Boost changes first so DeviceControlEngine must hand off baseline 195
            QuickBoostEngine.applyQuickBoostAsync(
                context = app,
                enableDnd = true,
                reduceBrightness = true,
                lockAutoRotate = true
            )
            assertEquals(
                QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL,
                Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            )

            val ops = listOf(
                async(Dispatchers.Default) {
                    DeviceControlEngine.applyProfileDetailed(app, ProfileType.BALANCED, database) {}
                },
                async(Dispatchers.Default) {
                    QuickBoostEngine.refreshStateAsync(app, batteryTempC = 39.0f)
                },
                async(Dispatchers.Default) {
                    QuickBoostEngine.applyQuickBoostAsync(
                        context = app,
                        enableDnd = true,
                        reduceBrightness = true
                    )
                },
                async(Dispatchers.Default) {
                    QuickBoostEngine.refreshStateAsync(app, batteryTempC = 40.0f)
                }
            )
            ops.awaitAll()

            // Restore through DeviceControlEngine and verify original 195 baseline is intact
            DeviceControlEngine.restoreOriginalSettingsDetailed(app, database)
            QuickBoostEngine.restoreIfActiveAsync(app)

            assertFalse(QuickBoostEngine.hasActiveChanges(app))
            assertEquals(
                195,
                Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            )
        }
    }

    @Test
    fun lockOrderMutexThenEngineLockAndProfileHandoffPreservesOriginals() = runBlocking {
        withTimeout(5_000L) {
            QuickBoostEngine.applyQuickBoostAsync(
                context = app,
                enableDnd = true,
                reduceBrightness = true,
                lockAutoRotate = true
            )

            val handoff = SystemSettingsLock.mutex.withLock {
                QuickBoostEngine.consumeOriginalsForProfileHandoff(app)
            }

            assertNotNull(handoff)
            assertTrue(handoff!!.brightnessApplied)
            assertEquals(195, handoff.origBrightnessLevel)
            assertTrue(handoff.autoRotateApplied)
            assertEquals(1, handoff.origAutoRotate)
            assertFalse(QuickBoostEngine.hasActiveChanges(app))
            assertFalse(QuickBoostEngine.state.value.hasActiveReversibleChanges)
        }
    }

    @Test
    fun staleGenerationPublicationDoesNotOverwriteNewerState() {
        val initialGen = QuickBoostEngine.currentStateGenerationForTesting()
        QuickBoostEngine.applyQuickBoost(
            context = app,
            enableDnd = false,
            reduceBrightness = true
        )
        assertTrue(QuickBoostEngine.state.value.isBrightnessReduced)

        val staleState = QuickBoostUiState(
            isBrightnessReduced = false,
            hasActiveReversibleChanges = false,
            summaryMessage = "stale"
        )
        val published = SystemSettingsLock.withEngineLock {
            QuickBoostEngine.publishStateIfCurrentLocked(staleState, expectedGeneration = initialGen)
        }

        assertTrue(published.isBrightnessReduced)
        assertTrue(QuickBoostEngine.state.value.isBrightnessReduced)
    }

    @Test
    fun asyncWrapperRunsOnInjectedDispatcher() = runBlocking {
        var executedOnCustomDispatcher = false
        val trackingDispatcher = Dispatchers.IO.limitedParallelism(1)
        val wrapped = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                executedOnCustomDispatcher = true
                trackingDispatcher.dispatch(context, block)
            }
        }
        QuickBoostEngine.ioDispatcher = wrapped

        QuickBoostEngine.refreshStateAsync(app, batteryTempC = 35.0f)
        assertTrue(executedOnCustomDispatcher)
    }
}
