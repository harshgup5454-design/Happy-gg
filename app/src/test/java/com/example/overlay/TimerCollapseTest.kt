package com.example.overlay

import android.app.Application
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.service.ElapsedSessionTimer
import com.example.service.GamingOverlayService
import com.example.ui.components.GamingSidebarContent
import com.example.ui.theme.GameBoostTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSystemClock
import java.lang.reflect.Proxy
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TimerCollapseTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        GamingOverlayService.testWindowManagerOverride = null
    }

    @Test
    fun elapsedSessionTimerHandlesStartPauseResumeAndResetAccurately() {
        var fakeClockMs = 1_000L
        val timer = ElapsedSessionTimer(nowMs = { fakeClockMs })

        assertFalse(timer.isRunning)
        assertEquals(0L, timer.elapsedSeconds())

        timer.start()
        assertTrue(timer.isRunning)
        fakeClockMs += 65_400L // 65.4s elapsed while collapsed
        assertEquals(65L, timer.elapsedSeconds())

        // Pause for 30s — paused span must NOT be counted
        assertFalse(timer.toggle())
        fakeClockMs += 30_000L
        assertEquals(65L, timer.elapsedSeconds())

        // Resume for 10s
        assertTrue(timer.toggle())
        fakeClockMs += 10_000L
        assertEquals(75L, timer.elapsedSeconds())

        // Reset while running restarts from 0
        timer.reset()
        assertTrue(timer.isRunning)
        assertEquals(0L, timer.elapsedSeconds())
        fakeClockMs += 5_000L
        assertEquals(5L, timer.elapsedSeconds())

        // Reset while paused stays paused at 0
        timer.pause()
        timer.reset()
        assertFalse(timer.isRunning)
        fakeClockMs += 12_000L
        assertEquals(0L, timer.elapsedSeconds())
    }

    @Test
    fun overlayServicePausesTimerTicksWhileMinimizedAndResumesWithExactElapsedDuration() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)
        GamingOverlayService.testWindowManagerOverride = noOpWindowManager()

        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        val service = controller.get()

        try {
            // Starts minimized: zero active timer tick or telemetry polling job
            assertFalse("Timer tick job must be inactive while minimized", service.isSessionTimerTickActiveForTesting())
            assertFalse("Telemetry polling job must be inactive while minimized", service.isTelemetryPollingActiveForTesting())
            assertEquals(0L, service.sessionSecondsForTesting())

            // Advance monotonic clock by 65 seconds while collapsed — state must NOT update in background
            ShadowSystemClock.advanceBy(Duration.ofSeconds(65))
            Shadows.shadowOf(app.mainLooper).idle()
            assertFalse(service.isSessionTimerTickActiveForTesting())
            assertEquals(0L, service.sessionSecondsForTesting())

            // Expanding syncs immediately to 65s and starts tick loop
            service.expandSidebarForTesting()
            assertTrue("Timer tick job should be active while expanded", service.isSessionTimerTickActiveForTesting())
            assertEquals(65L, service.sessionSecondsForTesting())

            // Collapsing immediately cancels tick loop and telemetry polling
            service.collapseSidebarForTesting()
            assertFalse("Timer tick job must stop on collapse", service.isSessionTimerTickActiveForTesting())
            assertFalse("Telemetry polling job must stop on collapse", service.isTelemetryPollingActiveForTesting())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun mainActivitySidebarTimerStopsOnPauseAndPreventsHiddenLoop() {
        val fakeOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        var isOpen by mutableStateOf(true)
        val startElapsed = SystemClock.elapsedRealtime()

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides fakeOwner) {
                GameBoostTheme {
                    GamingSidebarContent(
                        isOpen = isOpen,
                        onClose = { isOpen = false },
                        onOpen = { isOpen = true },
                        memoryUsage = 45,
                        availMemory = 2.4f,
                        batteryTemp = 34.0f,
                        batteryLevel = 80,
                        thermalStatus = "Normal",
                        pingMs = 30,
                        isSystemOverlay = false
                    )
                }
            }
        }

        composeRule.onNodeWithText("00:00").assertIsDisplayed()

        // Pause Activity lifecycle (ON_PAUSE)
        composeRule.runOnUiThread {
            fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        // Advance monotonic clock by 45s while paused
        ShadowSystemClock.advanceBy(Duration.ofSeconds(45))
        composeRule.mainClock.advanceTimeBy(45_000L)
        composeRule.waitForIdle()

        // Timer paused at 00:00 — paused background time was NOT counted
        composeRule.runOnUiThread {
            fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeRule.waitForIdle()
        assertTrue(SystemClock.elapsedRealtime() - startElapsed >= 45_000L)
        composeRule.onNodeWithText("00:00").assertIsDisplayed()
    }

    private fun noOpWindowManager(): WindowManager {
        return Proxy.newProxyInstance(
            WindowManager::class.java.classLoader,
            arrayOf(WindowManager::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "addView", "updateViewLayout", "removeView", "removeViewImmediate" -> null
                "getCurrentWindowMetrics" -> null
                "getDefaultDisplay" -> null
                "toString" -> "NoOpWindowManager"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as WindowManager
    }
}
