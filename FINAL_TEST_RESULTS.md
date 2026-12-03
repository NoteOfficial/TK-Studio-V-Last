# TK Studio (`0.6.8`) — Final Test Results

All tests and binary verifications below were executed **after the final branding, Dark-theme restoration, UX fix, and documentation/test updates**.

---

## 1. Automated Execution Summary

| Metric | Count | Notes |
|---|---:|---|
| **Total Automated Pure-JVM Tests Executed** | **36** | `ExampleUnitTest` (23) + `AuditVerificationTest` (6) + `ToolchainEnginesTest` (7) |
| **Passed** | **36** | Zero failures and zero skipped tests across all 36 pure-JVM tests |
| **Failed** | **0** | Pure-JVM, security, CI workflow, branding, and toolchain suites all green |
| **Fixed & Added in Final Audit** | **7** | Added & verified 7 `ToolchainEnginesTest` tests covering ZipAlign, ApkSigner, AAPT2, DEX, Kotlin Analyzer, SDK/Dark Theme, and PNG/Mipmap Logo integrity |
| **Blocked Locally (Offline Sandbox / Missing Runtime)** | **3** | `ExampleRobolectricTest` (3 tests blocked by offline `MavenArtifactFetcher` `IOException`), Emulator/ADB `androidTest` (`BLOCKED`), `:app:assembleRelease` (`my-upload-key.jks` & passwords absent) |
| **Not Tested (Live Network / Device Hardware)** | **4** | Live GitHub OAuth & push/pull endpoints, remote GitHub Actions cloud runner execution, physical device WebView touch gestures, Android 13+ notification permission dialog |

---

## 2. Exact Commands & Verified Outcomes

### A. Applet Build Check
- **Command**: `compile_applet`
- **Outcome**: **PASS** (`Build succeeded - the applet is compiled`)

### B. Full Pure-JVM Unit, Security, CI & Toolchain Suite + Debug APK Build (Exact CI Flags)
- **Command**: `gradle :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.example.ExampleUnitTest" --tests "com.example.AuditVerificationTest" --tests "com.example.ToolchainEnginesTest" :app:assembleDebug --rerun-tasks "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" -Dorg.gradle.workers.max=2 --no-configuration-cache --console=plain`
- **Outcome**: **PASS** (`BUILD SUCCESSFUL in 2m 58s`, 49 actionable tasks executed)

| Test Suite | Passed | Failed | Skipped | Scope Verified |
|---|---:|---:|---:|---|
| `com.example.ExampleUnitTest` | **23** | 0 | 0 | 7 Glow Themes & Cyber Blue dark/light tokens, 266 Tutorials, 5 Languages (`en`, `bn`, `zh`, `ar` RTL, `ur` RTL), Workflow YAML generator/validator, Utility tools, Secret redaction, Build profiles, Web-to-APK wrapper codegen/limits, Native compat & safe manifest repair, Local `.tkstudio_git` flows, APK SDK compat, KeyVault & PinVault crypto, Resource audit, Settings JSON export |
| `com.example.AuditVerificationTest` | **6** | 0 | 0 | `WorkspaceSecurityCore` (ZIP Slip/empty/self-descendant), `BackupRestoreCore` (2-phase staged restore + rollback), `ApkToolRepository.inspectZipArchiveAlignment`, `LivePreviewSecurityCore` (`https://tkpreview.local/` origin & confinement), `WebToApkWrapperEngine` + `NativeCompatibilityAnalyzer`, and `/.github/workflows/android-ci.yml` security & secret audit |
| `com.example.ToolchainEnginesTest` | **7** | 0 | 0 | `ZipAlignEngine` (4-byte `STORED` & 4096-byte `.so` alignment), `ApkSignerEngine` (EC & RSA JAR v1 + APK Sig Block v2 `"APK Sig Block 42"`), `Aapt2ResourceEngine` (AXML compile/decode, `resources.arsc`, `res/` naming lint), `DexToolkitEngine` (DEX 035 build + Adler32/SHA-1 corruption check), `KotlinSourceAnalyzerEngine` (nested comments, raw strings, syntax diagnostics), `AndroidSdkRegistryEngine` + `ThemeBrightnessMode.DARK` default, and `tk_studio_logo.png` / adaptive XML / `mipmap-{mdpi..xxxhdpi}` / `themes.xml` dark config |

### C. Robolectric UI Test Status in Offline Container
- **Command**: `gradle :app:testDebugUnitTest --tests "com.example.ExampleRobolectricTest" --console=plain`
- **Outcome**: **BLOCKED** — `ExampleRobolectricTest > classMethod FAILED` with `MavenArtifactFetcher.java:129` -> `java.io.IOException at HttpURLConnection.java:2034` because the offline container blocks outbound Maven downloads required by Robolectric for Android SDK 36 runtime JARs. Runs remotely on GitHub Actions CI where network access and `~/.m2/repository` cache exist.

### D. Debug APK Binary Artifact Verification
- **Artifact Path**: `app/build/outputs/apk/debug/app-debug.apk`
- **File Size**: `20,256,877` bytes (~19.32 MB)
- **SHA-256**: `84463c568c344d01b590ab9e5d814d21f1de83ccd25b231b595d3512e6e06d45`
- **Signature Verification** (`apksigner verify --verbose app/build/outputs/apk/debug/app-debug.apk`):
  - **Exit Code**: `0` (**PASS** — `Verified using v2 scheme (APK Signature Scheme v2): true`, `Number of signers: 1`)
- **Alignment Verification** (`zipalign -c -v 4 app/build/outputs/apk/debug/app-debug.apk`):
  - **Exit Code**: `0` (**PASS** — `Verification successful`)

---

## 3. Blocked & Untested Scenarios (Explicit Disclosure)

1. **Robolectric SDK 36 UI Tests (`ExampleRobolectricTest`)**: **BLOCKED** offline inside build container (`MavenArtifactFetcher IOException`). Execute on GitHub Actions CI or online workstation to re-verify all 3 Compose UI tests (`verifyAppIdentityAndVersion`, `verifyBottomNavOrderAndProfileSettingsGear`, `verifyCreateProjectAndNavigateAllCoreTabs`).
2. **Android Emulator / ADB Instrumented Tests (`app/src/androidTest/`)**: **BLOCKED** — No emulator daemon or `adb` bridge exists inside this container.
3. **Signed Release APK (`gradle :app:assembleRelease`)**: **BLOCKED** — Developer's private `my-upload-key.jks` and `STORE_PASSWORD`/`KEY_PASSWORD` secrets are not in the workspace.
4. **Live GitHub OAuth + Push/Pull + Remote Cloud CI + Physical Device Smoke**: **NOT TESTED** — Requires developer's live GitHub push/credentials and physical device / streaming emulator interaction with `app-debug.apk`.
