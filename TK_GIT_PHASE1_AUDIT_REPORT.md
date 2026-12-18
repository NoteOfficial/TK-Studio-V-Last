# TK Studio — TK Git Phase 1 Audit & Feasibility Report

**Project Owner:** MR TK (`TK OFFICIAL`)  
**Application:** TK Studio (`com.tkofficial.tkstudio`, version `0.6.8`, `compileSdk 36`, `targetSdk 36`, `minSdk 24`)  
**Audit Scope:** Phase 1 Verification of Genuine Local On-Device Android Gradle Build Feasibility inside `TK Studio` (Offline-First, No Termux, No Cloud Build, No GitHub Server)

---

## 1. Executive Verdict — Phase 1 Gate Status: **BLOCKED FOR ON-DEVICE NATIVE GRADLE (OPTION A/B ADOPTED LATER)**

> **Post-Phase Update (`v0.6.8` Final Audit):** This historical Phase 1 feasibility audit blocked fake on-device Gradle builds. TK Studio subsequently implemented Option A + Option B honestly: native Kotlin/Java/Compose/Gradle compilation remains **explicitly blocked** offline (`ERR_GRADLE_CI_REQUIRED` / `ERR_NATIVE_TOOLCHAIN_UNAVAILABLE`, zero fake `NativeAppActivity` stub APKs), while local project/dependency inspection, scaffolding, error diagnostics, Web-to-APK compilation, and 1-tap GitHub Actions CI dispatch (`android-ci.yml`) are implemented and verified.

Per **Section 3** and **Section 30** (*"If the selected architecture cannot run a genuine Android Gradle build on the target device, STOP and report the blocker. Do not build a large decorative interface before proving the central compilation engine works. Do not replace the engine with a fake build simulation"*):

**A genuine upstream Android Gradle build (`gradlew` + Android Gradle Plugin + Kotlin Gradle Compiler + `javac` + native `aapt2` + `d8`/`r8` + multi-module AndroidX dependency resolution) CANNOT run locally inside an unprivileged `targetSdk 36` Android APK offline without Termux, a cloud runner, or GitHub Actions.**

---

## 2. Verified TK Studio Project Inventory

Inspected directly from source files in the workspace:

- **Gradle & SDK Configuration (`/build.gradle.kts`, `/settings.gradle.kts`, `/app/build.gradle.kts`, `/gradle/libs.versions.toml`, `/gradle/wrapper/gradle-wrapper.properties`):**
  - `applicationId`: `com.tkofficial.tkstudio` (`versionCode = 1`, `versionName = "0.6.8"`)
  - AGP `9.1.1`, Gradle `9.3.1`, Kotlin `2.4.21`, KSP `2.3.5`, Compose BOM `2024.09.00`
  - Navigation Compose `2.8.9`, Room `2.7.0`, DataStore `1.1.7`, Coroutines `1.10.2`, OkHttp `4.10.0`, Robolectric `4.16.1`
  - Java target `VERSION_11`
- **Manifest & Permissions (`/app/src/main/AndroidManifest.xml`, `/app/src/main/res/xml/file_paths.xml`):**
  - Declared permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`
  - No legacy broad storage permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`) and no `REQUEST_INSTALL_PACKAGES`
  - `FileProvider` exposes `files/tkstudio/` and `cache/`
- **Database (`/app/src/main/java/com/example/data/db/StudioDatabase.kt`):**
  - Room `tk_studio_core.db` schema version `2` with `ProjectEntity`, `BuildQueueEntity`, `IncrementalCacheEntity`, `CrashRecoveryEntity`
- **Existing On-Device Engines (`/app/src/main/java/com/example/data/` — 30 files):**
  - **Real APK Assembly & Signing Engines:** `Aapt2ResourceEngine.kt` (binary AXML encode/decode + minimal `resources.arsc`), `DexToolkitEngine.kt` (DEX 035/039 validation/emission), `ZipAlignEngine.kt` (4B / 4KB alignment), `ApkSignerEngine.kt` (JAR v1 CMS/PKCS#7 + APK Sig Block v2), `ApkToolRepository.kt` (inspection, alignment audit, export), `SigningRepository.kt` (PBKDF2WithHmacSHA256 + AES/GCM key vault)
  - **Real Workspace & Versioning:** `ProjectWorkspaceRepository.kt` (`WorkspaceSecurityCore` Zip-Slip & 100 MB / 3000-entry Zip-bomb guards), `LocalGitEngine.kt` (pure-Kotlin `.tkstudio_git` snapshots, branches, diffs, 3-way conflict tracking, stash), `ToolchainRepository.kt`, `EnvironmentHealthEngine.kt`, `BuildPipelineEngine.kt`, `KotlinUiAstCompilerEngine.kt`, `WebToApkWrapperEngine.kt`, `BuildAutoRepairEngine.kt`
- **Bundled Runtime Assets (`/app/src/main/assets/`):**
  - `assets/webwrapper/classes.dex`
  - `assets/nativeruntime/classes.dex`
  - **Absent:** No JDK/OpenJDK runtime, no Gradle distribution, no ARM64 `aapt2`, no `kotlinc` compiler JARs, no `r8`/`d8` distribution, no `android.jar` compilation SDK stubs, and no offline Maven repository cache.

---

## 3. Exact Technical Blockers Preventing Local Android Gradle Execution

| Blocker | Technical Cause | Impact on Requested TK Git Architecture |
|---|---|---|
| **1. Android W^X & SELinux (`targetSdk 36`)** | Since Android 10 (API 29+), SELinux blocks unprivileged apps from calling `execve` / `ProcessBuilder` on binaries inside writable app storage (`filesDir`, `cacheDir`). | Extracted or imported ARM64 JDK, Gradle wrapper scripts, native `aapt2`, `ndk`, or `clang` executables cannot be executed inside TK Studio. |
| **2. Google Play System Integrity Policy (DCL Ban)** | Google Play strictly forbids Dynamic Code Loading (downloading/unpacking and executing `.dex`, `.jar`, `.so`, or native executables at runtime). | Shipping or importing downloadable build toolchains/compilers to run inside the app violates Play compliance. |
| **3. No Desktop JDK / `javac` / `jmods` on Android ART** | Android executes ART bytecode (`java.*`/`android.*` runtime subset). `javax.tools.ToolProvider.getSystemJavaCompiler()` is `null`; desktop `javac`, `jmods`, and JVM Tooling API classes required by Gradle `9.3.1` & AGP `9.1.1` do not exist on Android OS. | Gradle Wrapper (`gradlew`), AGP Groovy/Kotlin DSL evaluation, Kotlin daemon (`kotlinc`), KSP/KAPT annotation processors, and Jetpack Compose compiler plugin cannot start. |
| **4. Device Memory & Multi-Process JVM Constraints** | `EnvironmentHealthEngine` reflects Android app VM heap limits (typically `256 MB`–`512 MB` max heap). Upstream Gradle + AGP + Kotlin compiler daemons spawn multi-process JVMs consuming `1.5 GB`–`4+ GB` RAM. | Attempting to run Gradle + AGP + R8 inside a single Android app process causes immediate `OutOfMemoryError` or Android LMK termination. |
| **5. Multi-GB Offline Dependency Graph Missing** | Modern Android/Compose projects depend on dozens/hundreds of Maven/Google artifacts (`androidx.*`, `compose`, `material3`, `kotlin-stdlib`, AGP plugins) plus `android.jar` API platforms. | Completely offline arbitrary project compilation fails dependency resolution unless hundreds of MB / multiple GB of `.jar`/`.aar`/`.module` caches are pre-bundled. |
| **6. Prompt Prohibitions Close External Runners** | The specification explicitly sets `CLOUD BUILD: PROHIBITED`, `TERMUX: PROHIBITED`, `GITHUB SERVER: PROHIBITED`, and forbids simulated builds. | Neither Termux PRoot nor GitHub Actions / Cloud runners can be used to execute Gradle on the project's behalf. |

---

## 4. What Actually Works Offline Inside TK Studio Today vs. Blocked Scope

- **Working & Verifiable Pure-Kotlin Capabilities Already in TK Studio:**
  1. Safe ZIP import/export with canonical confinement and Zip-Slip/Zip-bomb protection (`WorkspaceSecurityCore`).
  2. Pure-Kotlin AXML binary manifest encoding/decoding, minimal `resources.arsc`, `WebToApkWrapperEngine`, and `KotlinUiAstCompilerEngine` producing real ZipAligned, v1+v2 signed APKs.
  3. Static Kotlin/Java source syntax & delimiter diagnostics (`KotlinSourceAnalyzerEngine`), project structure & dependency detection, SDK/permission auditing (`AndroidSdkRegistryEngine`), APK inspection (`ApkToolRepository`), PBKDF2/AES-GCM key vault (`SigningRepository`), and local snapshot versioning (`LocalGitEngine`).
- **Blocked Without Violating Sandbox or Honesty Rules:**
  - Running `gradlew assembleDebug` / `assembleRelease`, AGP plugins, `kotlinc` Compose compiler IR lowering, KSP codegen, CMake/NDK native builds, or R8 full-app shrinking inside TK Studio offline.

---

## 5. Recommended Real Engineering Paths Forward (Awaiting Owner Decision)

Before any `TK Git` files or UI are written, please choose one of these honest architectures:

1. **Option A — Honest Pure-Kotlin TK Git Workspace & Supported-Subset Builder (100% Play-Compliant Offline):**
   - Build the `TK Git` Home workspace, safe multi-module ZIP importer, real Gradle/TOML/Manifest/Dependency inspector & offline readiness validator, Keystore & APK v1/v2 signer + verifier, Room build history, Foreground notification workflow, and **real on-device compilation strictly for TK Studio's verified offline targets** (`Web-to-APK`, `UI-AST Kotlin Screens`, and resource/AXML/DEX/align/sign repackaging) — while transparently marking upstream multi-module AGP/Compose Gradle projects as requiring external/CI execution rather than faking a Gradle run.
2. **Option B — Lift One External Runner Constraint for Full Gradle Builds:**
   - Permit **GitHub Actions CI** (already scaffolded in TK Studio) or a **Local Desktop/Companion Build Agent** over local Wi-Fi/USB where a genuine Desktop JDK + Gradle + AGP + Android SDK executes `gradlew` and returns real signed APKs.
3. **Option C — Pure Standalone Java Bytecode Subset Research (No Gradle/AGP):**
   - Evaluate bundling an embedded Java source compiler library (e.g., Eclipse `ecj`) + bundled `android.jar` API stub + `d8` library *only* for standalone plain-Java Android source apps (no Kotlin, no Gradle/AGP, no Jetpack Compose, no AndroidX AAR merging).
