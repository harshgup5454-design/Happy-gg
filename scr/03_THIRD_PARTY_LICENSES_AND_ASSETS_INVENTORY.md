# DRAFT — Third-Party Libraries, Fonts, Media & Assets Inventory

> **STATUS: DRAFT — Rights owner must verify the origin and commercial licence of every asset marked `[UNVERIFIED]`.**  
> Copyright in third-party libraries, SDKs, fonts, and external media remains with their respective owners.

---

## 1. Active Third-Party Dependencies (`app/build.gradle.kts` & `gradle/libs.versions.toml`)

| Library / SDK | Version | Typical Licence | Owner / Publisher |
| :--- | :--- | :--- | :--- |
| AndroidX Core KTX (`androidx.core:core-ktx`) | `1.18.0` | Apache License 2.0 | Google / AOSP |
| AndroidX Activity Compose | `1.10.1` | Apache License 2.0 | Google / AOSP |
| AndroidX Lifecycle (`runtime`, `runtime-compose`, `viewmodel-compose`) | `2.8.7` | Apache License 2.0 | Google / AOSP |
| AndroidX Navigation Compose | `2.8.9` | Apache License 2.0 | Google / AOSP |
| Jetpack Compose BOM (`ui`, `graphics`, `material3`, `material-icons-*`, `preview`) | `2024.09.00` | Apache License 2.0 | Google / AOSP |
| AndroidX Room (`room-runtime`, `room-ktx`, `room-compiler`) | `2.7.0` | Apache License 2.0 | Google / AOSP |
| AndroidX DataStore Preferences | `1.1.7` | Apache License 2.0 | Google / AOSP |
| AndroidX WorkManager (`work-runtime-ktx`) | `2.10.0` | Apache License 2.0 | Google / AOSP |
| Kotlin & `kotlinx-coroutines` (`core`, `android`) | `2.2.10` / `1.10.2` | Apache License 2.0 | JetBrains |
| `desugar_jdk_libs` | `2.1.5` | GPLv2 w/ Classpath Exception | Google / OpenJDK |
| Google Mobile Ads SDK (`play-services-ads`) | `25.5.0` | Proprietary (Google APIs ToS) | Google LLC |
| Google User Messaging Platform (`user-messaging-platform`) | `4.0.0` | Proprietary (Google APIs ToS) | Google LLC |
| Google Play Billing (`billing-ktx`) | `9.1.0` | Proprietary (Play Billing ToS) | Google LLC |

### Test-Only Dependencies (Not Shipped in Release APK)
- JUnit 4 (`4.13.2`, EPL 1.0)
- Robolectric (`4.16.1`, MIT / Apache 2.0)
- Espresso Core (`3.7.0`, Apache 2.0)
- AndroidX Test Core (`1.6.1`), Runner (`1.6.2`), JUnit (`1.3.0`, Apache 2.0)
- `kotlinx-coroutines-test` (`1.10.2`, Apache 2.0)
- `androidx.work:work-testing` (`2.10.0`, Apache 2.0)

### Commented-Out / Unused Dependencies in `app/build.gradle.kts`
`firebase-bom`, `firebase-ai`, `firebase-firestore`, `firebase-auth`, `firebase-appcheck-*`, `credentials`, `googleid`, `coil-compose`, `retrofit`, `converter-moshi`, `okhttp`, `logging-interceptor`, `moshi-*`, `camera-*`, `play-services-location`, `accompanist-permissions`.

---

## 2. Bundled Fonts (`app/src/main/res/font/`)

| File | Size | Font Family | Licence Status |
| :--- | :---: | :--- | :--- |
| `jetbrains_mono.ttf` | 57 KB | JetBrains Mono | Typically SIL OFL 1.1 *(verify exact licence & include notice if required)* |
| `plus_jakarta_sans.ttf` | 29 KB | Plus Jakarta Sans | Typically SIL OFL 1.1 *(verify exact licence)* |
| `space_grotesk.ttf` | 32 KB | Space Grotesk | Typically SIL OFL 1.1 *(verify exact licence)* |

---

## 3. Audio, Music & Video Assets (`app/src/main/res/raw/`)

- **Standalone audio / music files (`.mp3`, `.ogg`, `.wav`):** None present in `app/src/main/res/`.
- **Video file:**
  - `zerox_startup_intro.mp4` (`26 MB`) — **`[UNVERIFIED ORIGIN]`** *(confirm whether video and any embedded audio track are original, AI-generated, stock-licensed, or third-party before declaring ownership)*.

---

## 4. Drawable Images & Icons (`app/src/main/res/drawable/`)

### Raster Images (12 files — **`[UNVERIFIED ORIGIN]`** — verify ownership/licence for each)
- `gameboost_logo.png`
- `img_zerox_logo.png`
- `img_cockpit_titanium.jpg`
- `img_esports_player_bg.jpg`
- `img_esports_pro_vip.jpg`
- `img_gaming_arena_banner.jpg`
- `img_hero_cockpit.jpg`
- `img_network_cyber_banner.jpg`
- `img_profile_banner.png`
- `img_pro_gear_banner.jpg`
- `img_steel_weave.jpg`
- `img_tactical_grid.jpg`

### Vector XML Drawables (3 files)
- `ic_launcher_background.xml`
- `ic_launcher_foreground.xml`
- `ic_notification_gamepad.xml`

---

## 5. Third-Party Trademarks & Package References

`AndroidManifest.xml` and `GameSpaceManager.kt` reference optional third-party game/OEM package names (e.g., `com.dts.freefiremax`, `com.pubg.imobile`, `com.tencent.ig`, OEM game-space packages) strictly for local launcher detection and compatibility guidance. All third-party trademarks, app names, and icons remain the property of their respective owners.

---

## 6. Root Repository License / Notice Files

- No `LICENSE`, `NOTICE`, or `README` file currently exists in the workspace root.
