# DRAFT — OPPO Developer Platform Supporting Evidence Checklist

> **STATUS: DRAFT — For review by the actual rights owner.**  
> Clearly separates **genuine supporting evidence** you can compile yourself from **official documents** that can only be issued by a government office or OPPO.

---

## Pre-Submission Fixes to Check First

- [ ] **Name consistency:** Align `Zero X boost` (your prompt) with `ZeroX Boost` (`app/src/main/res/values/strings.xml` and `metadata.json`).
- [ ] **Complete & sign draft declaration:** Replace every `[TO BE COMPLETED]` / `[UNVERIFIED]` field in `01_SOFTWARE_OWNERSHIP_DECLARATION_DRAFT.md`.
- [ ] **Verify media origins:** Confirm commercial rights for `app/src/main/res/raw/zerox_startup_intro.mp4` and all 12 raster images in `app/src/main/res/drawable/`.
- [ ] **V1 `.RSA` certificate (for OPPO Hyper Boost):** Existing `ZeroX-Boost-v1.0.0-Signed.apk` is V2-only (no `META-INF/*.RSA`). Sign a release build with **V1 + V2** using your genuine release keystore (`my-upload-key.jks`, never `debug.keystore`) and extract the genuine `META-INF/CERT.RSA`. *(Confirm whether Play App Signing key or upload key applies.)*
- [ ] **Check local Git history:** `.git` is not stored inside this cloud container; export commit history from your GitHub repository.

---

## Part A — Genuine Supporting Evidence (Can Be Supplied Directly by You)

- [ ] **Signed Software Ownership Declaration** (`01_SOFTWARE_OWNERSHIP_DECLARATION_DRAFT.md`, filled & signed)
- [ ] **Software Description Document** (`02_SOFTWARE_DESCRIPTION_DRAFT.md`)
- [ ] **Third-Party Licences & Assets Inventory** (`03_THIRD_PARTY_LICENSES_AND_ASSETS_INVENTORY.md`) + receipts/licences for any stock/commissioned artwork or video
- [ ] **Git / GitHub Commit History Export** (e.g., `git log --stat`) and repository ownership screenshot linking your developer account to the codebase
- [ ] **Source Code Excerpts** (project directory tree, `app/build.gradle.kts` showing `com.aistudio.gameboost.gmqxw`, and key Kotlin module excerpts)
- [ ] **CI/CD Build Logs** (GitHub Actions build output demonstrating independent builds from source)
- [ ] **Signed Release APK + Public Certificate Fingerprint** (`SHA-256` / `SHA-1` and genuine `META-INF/*.RSA` once V1+V2 signed) — **never share your `.jks` keystore file or passwords**
- [ ] **Google Play Console Listing Screenshot** *(if published on Play)* linking your developer account to `com.aistudio.gameboost.gmqxw`
- [ ] **Developer Identity Verification** (government-issued ID for individual developer, or business registration for company, matching your OPPO Developer account)

---

## Part B — Requires Official Registration or OPPO Approval (Cannot Be Self-Created)

- [ ] **Official Software Copyright Registration Certificate** — Must be issued by a recognized national copyright office (e.g., **Copyright Office of India**, **U.S. Copyright Office**, or **CPCC / National Copyright Administration of China** for mainland China distribution, depending on target OPPO region). A self-written declaration does **not** replace a government certificate where OPPO requires official registration.
- [ ] **Trademark Registration Certificate** *(if requested)* — Issued solely by an official trademark office for the `ZeroX Boost` brand name.
- [ ] **OPPO Hyper Boost / SDK Permission Approval** — Granted solely by OPPO after evaluating your application, package name, genuine `META-INF/*.RSA` signature, privacy policy, and ownership documents.
