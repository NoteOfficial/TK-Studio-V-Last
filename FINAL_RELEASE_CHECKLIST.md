# TK Studio (`0.6.8`) — Final Release Checklist

| # | Release Gate | Status | Evidence / Required Action |
|---|---|---|---|
| 1 | App Identity (`com.tkofficial.tkstudio`, `0.6.8`, `versionCode = 1`) | **PASS** | Verified in `app/build.gradle.kts` and `ExampleRobolectricTest`. |
| 2 | Developer Attribution & Contact (`TK OFFICIAL`, email, Telegram) | **PASS** | Present across Profile/Settings/About UI screens. |
| 3 | Edge-to-Edge, 5 Bottom Tabs, Profile Brand Mark & Settings Gear | **PASS** | Verified in `MainActivity.kt`, `ProfileScreen.kt`, and `ExampleRobolectricTest`. |
| 4 | 7 Glow Themes + Light/Dark/System + Reduce Motion Honor | **PASS** | Verified in `ExampleUnitTest` + `ExampleRobolectricTest` + `SettingsScreen.kt` pulse gate. |
| 5 | 5 Languages (`en`, `bn`, `zh`, `ar` RTL, `ur` RTL) & 266 Tutorials | **PASS** | Verified via `ExampleUnitTest`. |
| 6 | Least-Privilege Manifest Permissions & Google Play Storage Compliance | **PASS** | `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` only; Photo Picker / SAF used instead of broad storage permissions. |
| 7 | Cloud Backup Exclusion (`allowBackup=false`, vault/keystore/DataStore excluded) | **PASS** | Verified in `AndroidManifest.xml`, `backup_rules.xml`, and `data_extraction_rules.xml`. |
| 8 | Path Traversal / ZIP Slip / XML Entity / WebView Origin Security | **PASS** | Verified across `WorkspaceSecurityCore`, `BackupRestoreCore`, `LivePreviewSecurityCore`, and XML validators (`AuditVerificationTest`). |
| 9 | Full JVM Unit & Robolectric Suite (`32/32`) | **PASS** | `gradle :app:testDebugUnitTest --rerun-tasks` exited `0`. |
| 10 | Debug APK Build, v2 Signature & 4-Byte Zipalign | **PASS** | `app-debug.apk` (`20,862,486` bytes, `apksigner` + `zipalign` exit `0`). |
| 11 | GitHub Actions Automatic Build Workflow (`/.github/workflows/android-ci.yml`) | **PASS** | Workflow passes YAML, audit, and secret scans (`AuditVerificationTest`). |
| 12 | Physical Device / Streaming Emulator Interactive Smoke Test | **NOT TESTED** | Install `app-debug.apk` on Android hardware/emulator and test Live Coding WebView, SAF file picker, and PIN lock lifecycle. |
| 13 | Release Keystore Signing (`:app:assembleRelease`) | **BLOCKED** | Developer must supply `my-upload-key.jks` + `STORE_PASSWORD` & `KEY_PASSWORD` secrets before Play Store / production distribution. |
| 14 | GitHub Cloud CI Remote Execution & Live OAuth Smoke Test | **NOT TESTED** | Developer must push to GitHub (`main`/`master`), confirm `Actions` workflow completes cleanly, and configure optional GitHub OAuth `clientId` if OAuth device/web flow is used. |
| 15 | Remaining P3 Cleanup Warnings (`BackupRepository` `!!`, deprecated icon names) | **PARTIAL** | Non-blocking warnings documented in `FINAL_BUG_FIX_TRACKER.md`; schedule for `0.6.9`. |
