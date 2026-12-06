package com.example.companion

import kotlin.random.Random

/**
 * Curated bank of 32 original, encouraging gaming messages for Gaming Companion.
 * Strictly avoids misleading FPS, latency, or guaranteed-win claims.
 */
object GamingCompanionMessages {

    val motivationMessages: List<String> = listOf(
        "PLAYER, YOUR NEXT LEVEL AWAITS!",
        "Ready for another adventure?",
        "Your squad might be waiting!",
        "Stay sharp, play smart and enjoy every match.",
        "New session, new memories. Play smart!",
        "Your gaming journey continues!",
        "Take a deep breath, lock in, and have a great session.",
        "Every match is a fresh map and a fresh start.",
        "Good positioning beats rushed plays every single time.",
        "Warm up your aim, trust your instincts, enjoy the grind.",
        "Great sessions start with a calm mind and steady hands.",
        "Win or learn, every round adds to your game sense.",
        "Hydrate, reset your posture, and jump in ready.",
        "Teamwork turns tough lobbies into unforgettable games.",
        "Play at your own pace and make this session count.",
        "Focus on clean plays and good vibes with your squad.",
        "Consistency builds confidence one match at a time.",
        "Step into the arena focused, patient, and ready to adapt.",
        "A smart rotation can change the whole match.",
        "Keep your comms clear and your reactions steady.",
        "Your best highlights happen when you stay composed.",
        "Take five minutes to warm up before queuing ranked.",
        "Enjoy the challenge — sharp habits pay off over time.",
        "Reset between matches and keep your momentum positive.",
        "Scout the map, read the play, and enjoy the moment.",
        "Play smart today, celebrate the small improvements.",
        "Time to drop in with a clear head and steady focus.",
        "Patience under pressure is an underrated gaming skill.",
        "Protect your focus, mute the noise, and enjoy the game.",
        "Fresh lobby, fresh energy — have fun out there!",
        "Know when to push, know when to hold, always enjoy the run.",
        "Show up ready, learn one new detail today, and play well."
    )

    val smartReminderTitles: List<String> = listOf(
        "Gaming Window Open",
        "Time for Your Gaming Session",
        "ZeroX Companion Reminder",
        "Ready for Your Scheduled Session?"
    )

    fun buildSmartReminderTitle(indexSeed: Int = 0): String {
        val safeIdx = (indexSeed.coerceAtLeast(0)) % smartReminderTitles.size
        return smartReminderTitles[safeIdx]
    }

    fun buildSmartReminderBody(hour: Int, minute: Int): String {
        val formatted = formatCompanionTime(hour, minute)
        return "It's around your $formatted gaming time. Open ZeroX Boost whenever you're ready to gear up."
    }

    fun pickNextMotivationIndex(
        lastIndex: Int,
        random: Random = Random.Default
    ): Int {
        val count = motivationMessages.size
        if (count <= 1) return 0
        val candidate = random.nextInt(count)
        return if (candidate == lastIndex) {
            (candidate + 1 + random.nextInt(count - 1)) % count
        } else {
            candidate
        }
    }

    fun getMotivationMessage(index: Int): String {
        val safeIndex = ((index % motivationMessages.size) + motivationMessages.size) % motivationMessages.size
        return motivationMessages[safeIndex]
    }
}
