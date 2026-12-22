package com.example.commandcenter

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, offline-first on-device voice announcer powered by Android's built-in
 * [TextToSpeech] engine. Requires zero permissions, zero network calls, and zero API keys.
 *
 * Gracefully no-ops on headless devices, emulators without TTS voices, or JVM unit tests.
 */
object CommandVoiceAnnouncer {

    private const val PREFS_NAME = "zerox_command_center_prefs"
    private const val KEY_VOICE_ENABLED = "voice_feedback_enabled"

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var isInitializing = false

    @Volatile
    private var isReady = false

    @Volatile
    private var pendingUtterance: String? = null

    private val shutdownLock = Any()
    private val lastAnnouncementMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val hasInitFailed = AtomicBoolean(false)

    /**
     * Optional hook for unit tests to inspect announced phrases without invoking OS TTS.
     */
    @Volatile
    internal var testObserver: ((String) -> Unit)? = null

    fun isEnabled(context: Context): Boolean {
        return try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_VOICE_ENABLED, true)
        } catch (_: Exception) {
            true
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_VOICE_ENABLED, enabled)
                .apply()
        } catch (_: Exception) {
            // Best-effort preference persistence
        }
        if (!enabled) {
            stopSpeaking()
        }
    }

    fun announceRunning(context: Context) {
        val now = System.currentTimeMillis()
        val prev = lastAnnouncementMs.get()
        // Avoid double-speaking if analyze and execute trigger within 900 ms
        if (now - prev < 900L && lastAnnouncementMs.compareAndSet(prev, now)) {
            return
        }
        lastAnnouncementMs.set(now)
        speak(context, "Running the command", flushQueue = true)
    }

    fun announceCompleted(context: Context, state: CommandExecutionState) {
        val phrase = when (state) {
            CommandExecutionState.COMPLETED -> "Command completed"
            CommandExecutionState.PARTIALLY_COMPLETED -> "Command partially completed"
            CommandExecutionState.WAITING_FOR_PERMISSION -> "Permission needed to finish command"
            CommandExecutionState.UNSUPPORTED -> "Command not supported on this device"
            CommandExecutionState.FAILED -> "Command could not be completed"
            CommandExecutionState.CANCELLED -> "Command cancelled"
            else -> return
        }
        speak(context, phrase, flushQueue = false)
    }

    fun speak(context: Context, text: String, flushQueue: Boolean = true) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        if (!isEnabled(context)) return

        testObserver?.invoke(cleanText)

        if (hasInitFailed.get()) return
        val appContext = context.applicationContext

        synchronized(shutdownLock) {
            val engine = tts
            if (isReady && engine != null) {
                speakInternal(engine, cleanText, flushQueue)
                return
            }

            pendingUtterance = cleanText
            if (isInitializing) return
            isInitializing = true

            try {
                tts = TextToSpeech(appContext) { status ->
                    synchronized(shutdownLock) {
                        isInitializing = false
                        val active = tts
                        if (status == TextToSpeech.SUCCESS && active != null) {
                            try {
                                val langResult = active.setLanguage(Locale.US)
                                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                                ) {
                                    active.language = Locale.getDefault()
                                }
                                active.setSpeechRate(1.02f)
                                active.setPitch(1.0f)
                                isReady = true
                                val queued = pendingUtterance
                                pendingUtterance = null
                                if (!queued.isNullOrBlank()) {
                                    speakInternal(active, queued, flushQueue = true)
                                }
                            } catch (_: Exception) {
                                isReady = false
                                hasInitFailed.set(true)
                                pendingUtterance = null
                            }
                        } else {
                            isReady = false
                            hasInitFailed.set(true)
                            pendingUtterance = null
                        }
                    }
                }
            } catch (_: Exception) {
                isInitializing = false
                isReady = false
                hasInitFailed.set(true)
                pendingUtterance = null
            }
        }
    }

    private fun speakInternal(engine: TextToSpeech, text: String, flushQueue: Boolean) {
        try {
            val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(text, queueMode, null, "zerox_cmd_${System.currentTimeMillis()}")
        } catch (_: Exception) {
            // Silently ignore vendor TTS failures
        }
    }

    fun stopSpeaking() {
        synchronized(shutdownLock) {
            pendingUtterance = null
            try {
                if (isReady) {
                    tts?.stop()
                }
            } catch (_: Exception) {
                // Ignore
            }
        }
    }

    fun shutdown() {
        synchronized(shutdownLock) {
            pendingUtterance = null
            isReady = false
            isInitializing = false
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
                // Ignore
            } finally {
                tts = null
            }
        }
    }

    internal fun resetForTesting(context: Context) {
        testObserver = null
        hasInitFailed.set(false)
        lastAnnouncementMs.set(0L)
        shutdown()
        setEnabled(context, true)
    }
}
