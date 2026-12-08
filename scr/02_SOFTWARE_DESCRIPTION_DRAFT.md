# DRAFT — Software Description: ZeroX Boost

> **STATUS: DRAFT — Review and verify before submission to the OPPO Developer Platform.**

---

## 1. Application Overview

- **Listing Name:** `Zero X boost` *(in-app name: `ZeroX Boost` — align before submission)*
- **Package Name:** `com.aistudio.gameboost.gmqxw`
- **Version:** `1.0.0` (`versionCode: 1`)
- **Supported OS:** Android 7.0+ (`minSdk = 24`, `targetSdk = 35`, `compileSdk = 36`)
- **Category:** Gaming Launcher / Utility & Device Diagnostics

**ZeroX Boost** is a native Android gaming launcher and device-preparation utility written in Kotlin and Jetpack Compose for ordinary, non-root Android devices. It helps users organize installed games, apply reversible pre-game system settings authorized by the user, monitor OS-reported device status, and safely restore original settings when gameplay ends.

---

## 2. Verified Core Features (Standard Non-Root Android APIs)

1. **Game Library & Launcher:** Displays installed games, favorites, search/filtering, and per-game detail pages.
2. **One-Tap Game Preparation:** Guides users through optional, authorized, reversible adjustments to Do Not Disturb (`ACCESS_NOTIFICATION_POLICY`), screen brightness, and screen timeout (`WRITE_SETTINGS`), while suspending nonessential internal ZeroX background tasks.
3. **Reversible Single-Owner Restoration:** Saves baseline system settings in a local Room SQLite database and restores only ZeroX-modified settings (never overwriting manual user changes) through `SessionRestorationCoordinator`, including process-death recovery prompts.
4. **No-HUD Maximum-Performance Mode:** Launches games with ZeroX's overlay service and continuous telemetry polling stopped to minimize app overhead.
5. **Adaptive HUD 2.0 (Optional Overlay):** User-authorized floating overlay (`SYSTEM_ALERT_WINDOW`) offering quick brightness/profile controls, session timer, OS-reported battery/thermal status, and optional crosshair and edge-touch guard overlays.
6. **Low-Battery & Battery Saver Backoff:** Automatically suspends optional network ping probes, lengthens internal telemetry polling intervals, and defers ZeroX's optional process-scoped Wi-Fi low-latency lock when Android Battery Saver is active or battery level is at/below the configured threshold (default `30%`).
7. **Diagnostics, Network Monitor & Benchmark Lab:** Reports OS-provided memory, battery, `PowerManager` thermal status, display refresh rate, and on-demand network latency/jitter checks.
8. **Companion Reminders & Monetization:** Optional local WorkManager reminders, Google AdMob ads with UMP consent gating (never shown during active gameplay), and Google Play Billing for optional Pro entitlements.

---

## 3. Technical Boundaries & Honesty Statement

- Requires **no root access** and uses **no hidden Android APIs** or security bypasses.
- Does **not** force-stop, modify, inject into, or read internal FPS of third-party games.
- Does **not** perform fake RAM cleaning or claim guaranteed FPS/CPU/GPU overclocking.
- Does **not** include cloud AI/ML services (Firebase dependencies are unused/commented out).
