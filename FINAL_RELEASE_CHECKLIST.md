# TK Studio (`0.6.8`) — Final Release Readiness Checklist

| Status | # | Release Gate | Evidence / Required Developer Action |
|---|---|---|---|
| [x] | 1 | App Identity (`com.tkofficial.tkstudio`, `0.6.8`, `versionCode = 1`) | Verified in `app/build.gradle.kts`, `AndroidManifest.xml`, and `strings.xml`. |
| [x] | 2 | Custom PNG Brand Logo (`tk_studio_logo.png` + Full-Bleed Adaptive Icon + Mipmaps + In-App Headers) | Verified in `ToolchainEnginesTest` and `BrandAndCanvasArt.kt`. |
| [x] | 3 | Cyber Blue Dark Theme Default (`#080A12`) + 7 Themes + Light/System Switching + Reduce Motion | Verified in `ExampleUnitTest`, `ToolchainEnginesTest`, `SettingsScreen.kt`, and dark `themes.xml`. |
| [x] | 4 | Developer Attribution (`TK OFFICIAL`, `tkofficial68@gmail.com`, `@MR_TK_68`) | Verified in `ProfileScreen.kt` and `SettingsScreen.kt` (`About`). |
| [x] | 5 | 5 Bottom Tabs, Adaptive Tablet Rail & Sub-Screen `BackHandler` | Verified in `MainActivity.kt` and secondary screens. |
| [x] | 6 | 5 Languages (`en`, `bn`, `zh`, `ar` RTL, `ur` RTL) & 266 Tutorials (`23` Series) | Verified 100% key completeness in `ExampleUnitTest`. |
| [x] | 7 | Pure-Kotlin On-Device Toolchain (`10/10` Active + Self-Tests) & Real Web-to-APK Compiler | Verified in `ToolchainEnginesTest` (`fullWebApkPassesRealAndroidSdkToolsVerification`) and `EndToEndEnginesAuditTest`. |
| [x] | 8 | Least-Privilege Manifest (`INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`) & Play Storage Compliance | Verified in `AndroidManifest.xml`, `SettingsScreen.kt`, and `lintDebug`; SAF + Photo Picker used instead of broad storage permissions. |
| [x] | 9 | Cloud Backup Exclusion (`allowBackup=false`, vault/keystore/DataStore excluded) | Verified in `AndroidManifest.xml`, `backup_rules.xml`, and `data_extraction_rules.xml`. |
| [x] | 10 | Security Guards (ZIP-Slip, Atomic Restore, XXE Block, `https://tkpreview.local/` WebView, Secret Redaction, PIN Lockout) | Verified across `AuditVerificationTest`, `ExampleUnitTest`, and `EndToEndEnginesAuditTest`. |
| [x] | 11 | Android Lint (`:app:lintDebug` + `:app:lint`) & Zero Placeholder/Mock Code | `lint_applet` exited cleanly (`BUILD SUCCESSFUL`). |
| [x] | 12 | Pure-JVM Unit, Security, CI, Toolchain & End-to-End Test Suite (**41/41 PASS**) | Executed post-edit across all 4 suites; `0` failures, `0` skipped. |
| [x] | 13 | Debug APK Build, v2 Signature & 4-Byte ZipAlign | `app/build/outputs/apk/debug/app-debug.apk` (`21,615,263` bytes, SHA-256 `9b17d0f863ecd1f21f0422893769f02034319dedf1552d9485d0a5e4002e0f94`, `apksigner` + `zipalign` exit `0`). |
| [x] | 14 | GitHub Actions Automatic Build Workflow (`/.github/workflows/android-ci.yml`) | Passes `WorkflowBuilderEngine.auditWorkflow` & `SecretScannerCore` (`AuditVerificationTest`). |
| [ ] | 15 | **BLOCKED Locally**: Robolectric SDK 36 UI Compose Suite (`ExampleRobolectricTest`, 3 tests) | Offline sandbox blocks Maven Central SDK 36 download; verify remotely via GitHub Actions `unit-tests` job after push. |
| [ ] | 16 | **NOT TESTED Locally**: Physical Device / Emulator Interactive Smoke Test | Install `app-debug.apk` on physical device or streaming emulator to test launcher icon, dark UI, touch ergonomics, Live Coding WebView, SAF picker, and PIN lock. |
| [ ] | 17 | **BLOCKED Locally**: Signed Release APK/AAB (`:app:assembleRelease`) | Supply private `my-upload-key.jks` (or `KEYSTORE_PATH`) + `STORE_PASSWORD` & `KEY_PASSWORD` before Play Store release upload. |
| [ ] | 18 | **NOT TESTED Locally**: Live GitHub OAuth Device Flow, Remote Push/Pull & Cloud CI Run | Push code to `main`/`master` on GitHub, authorize live OAuth/PAT, and download `tk-studio-debug-apk` from Actions Artifacts. |
