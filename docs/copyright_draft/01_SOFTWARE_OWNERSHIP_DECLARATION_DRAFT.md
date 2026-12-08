# DRAFT — Software Ownership and Authorship Declaration

> **STATUS: DRAFT — NOT FOR SUBMISSION UNTIL REVIEWED, VERIFIED, AND SIGNED BY THE ACTUAL RIGHTS OWNER.**  
> **Notice:** This is a self-declared draft statement of authorship prepared from verified project metadata. It is **NOT** a government-issued copyright registration certificate. Do not submit until every `[TO BE COMPLETED]` / `[UNVERIFIED]` field is replaced with accurate legal information.

---

**Date:** `[TO BE COMPLETED: YYYY-MM-DD]`

- **Application Name (OPPO Store Listing):** `Zero X boost` *(Flag: in-app `app_name` in `app/src/main/res/values/strings.xml` and `metadata.json` is `ZeroX Boost` — align spelling/spacing before submission)*
- **Android Package Name (`applicationId`):** `com.aistudio.gameboost.gmqxw`
- **Internal Kotlin Namespace:** `com.example`
- **Current Version:** `1.0.0` (`versionCode: 1`)
- **Platform:** Android (`minSdk = 24`, `targetSdk = 35`, `compileSdk = 36`)
- **Developer / Rights Holder Name:** `[TO BE COMPLETED: Full Legal Individual or Company Name]`
- **Contact Email:** `[TO BE COMPLETED: Official Developer Account Email]`
- **Country / Jurisdiction:** `[TO BE COMPLETED]`
- **Official Copyright Registration Number:** `[NONE / UNREGISTERED — insert ONLY if officially issued by a government copyright office]`

---

## 1. Declaration of Original Authorship

I, `[TO BE COMPLETED: Full Legal Name / Authorized Representative]`, declare that I am the developer / authorized rights holder of the Android software application identified above (**ZeroX Boost** / **Zero X boost**, package name `com.aistudio.gameboost.gmqxw`).

## 2. Scope of Original Software Components

Based on the project source tree inspected in `app/src/main/java/com/example/`:

- **Primary Programming Language:** Kotlin `2.2.10` (with Android XML resources)
- **Build System:** Gradle `9.3.1` (Kotlin DSL) + Android Gradle Plugin `9.1.1` + KSP `2.3.5`
- **Architecture:** Single-activity MVVM (`MainActivity` + `GameBoostViewModel`) using Jetpack Compose (Material Design 3), Kotlin Coroutines/Flow, Room SQLite, DataStore Preferences, and WorkManager
- **Verified Codebase Size:** `81` Kotlin source files (`47,545` lines of code) and `45` unit test files (`app/src/test/java/`)
- **Major Original Modules:**
  - `com.example` (`MainActivity.kt`)
  - `com.example.viewmodel` (`GameBoostViewModel.kt`)
  - `com.example.data` (26 files — `DeviceMonitor`, `DeviceControlEngine`, `GamePreparationManager`, `QuickBoostEngine`, `SessionRestorationCoordinator`, `SessionLifecycleMarker`, `SystemSettingsLock`, `GamingProtectionEngine`, `NetworkMonitor`, `ConnectionAlertEngine`, `CpuTelemetryEngine`, `BenchmarkLabEngine`, `BenchmarkRecorder`, `GameSpaceManager`, `GameSpaceRepository`, `GameBoostDatabase`, etc.)
  - `com.example.service` (2 files — `GamingOverlayService.kt`, `OverlayAssistWindows.kt`)
  - `com.example.smartgaming` (1 file — `SmartGamingManager.kt`)
  - `com.example.companion` (8 files — WorkManager companion reminders & scheduling)
  - `com.example.ads` (3 files — `AdManager.kt`, `ConsentManager.kt`, `InterstitialAdManager.kt`)
  - `com.example.billing` (3 files — `BillingCatalogConfig.kt`, `PlayBillingManager.kt`, `PurchaseVerifier.kt`)
  - `com.example.ui` (36 files — launcher, game details, preparation, HUD sidebar, network, lab, reports, settings, theme)

- **Development Start Date:** `[TO BE COMPLETED — UNVERIFIED]`
- **Completion / Current Build Date:** `[TO BE COMPLETED — UNVERIFIED]`
- **AI-Assisted / Contractor Code Disclosure (if applicable):** `[TO BE COMPLETED — UNVERIFIED]`

## 3. Third-Party Components & Bundled Assets

This declaration does **not** claim exclusive copyright over third-party open-source libraries, commercial SDKs, or fonts (see `03_THIRD_PARTY_LICENSES_AND_ASSETS_INVENTORY.md`), nor over any third-party game names, icons, or trademarks installed on a user's device.

I confirm that all bundled media assets — including `app/src/main/res/raw/zerox_startup_intro.mp4` (`26 MB`) and the 12 raster image files in `app/src/main/res/drawable/` — are `[CHOOSE ONE AND VERIFY: wholly original works created by me / properly licensed for commercial distribution with receipts retained]`.

## 4. Signing Certificate Identity

The release APK (`ZeroX-Boost-v1.0.0-Signed.apk`) currently in the workspace carries the following public signing certificate *(verify whether this key or a Google Play App Signing key applies to your OPPO submission)*:

- **Distinguished Name (DN):** `CN=ZeroX Boost, OU=Mobile Engineering, O=ZeroX Boost, L=San Francisco, ST=CA, C=US` *(confirm accuracy with rights owner)*
- **SHA-256:** `f25744e29c70a447f79e0141165d789b9d987c30e85df6bfbd2ac19fc9c73246`
- **SHA-1:** `b03039c460b57d5fe89d887018377064f46f67ab`

## 5. No Government Registration Claim

Unless an official copyright registration number issued by a recognized national authority is explicitly entered at the top of this document and attached separately, this document is strictly a self-declared statement of authorship and **does not** claim that government copyright registration has been granted.

---

**Signature:** `_____________________________________`  
**Printed Name:** `[TO BE COMPLETED]`  
**Title / Capacity:** `[TO BE COMPLETED: Independent Developer / Owner / Director]`  
**Date:** `[TO BE COMPLETED: YYYY-MM-DD]`
