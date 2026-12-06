package com.example.data

import kotlinx.coroutines.sync.Mutex

/**
 * Shared synchronization coordinator for reversible Android system settings managed by
 * [DeviceControlEngine] and [QuickBoostEngine].
 *
 * **Strict lock acquisition order (deadlock prevention):**
 * 1. [mutex] (outer, suspending coroutine lock) — serializes cross-engine workflows such as
 *    `DeviceControlEngine.applyProfileDetailed`, `DeviceControlEngine.restoreOriginalSettingsDetailed`,
 *    and `QuickBoostEngine.*Async` coroutine entry points.
 * 2. [engineLock] (inner, non-suspending monitor) — guards synchronous `QuickBoostEngine`
 *    baseline/SharedPreferences mutations and `StateFlow` publication.
 *
 * **Rules:**
 * - NEVER acquire [mutex] while holding [engineLock].
 * - NEVER suspend inside [withEngineLock].
 * - NEVER use `runBlocking` to bridge between [engineLock] and [mutex] in production code.
 */
internal object SystemSettingsLock {
    val mutex: Mutex = Mutex()
    val engineLock: Any = Any()

    inline fun <T> withEngineLock(block: () -> T): T = synchronized(engineLock, block)
}
