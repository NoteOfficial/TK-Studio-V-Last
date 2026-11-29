# TK Studio (`0.6.8`) — Known Limitations & Scope Boundaries

TK Studio strictly reports real runtime capabilities without fake tool binaries or simulated successes. Below are the verified architectural, platform, and environment boundaries.

---

## 1. On-Device Native Android Compilation Boundaries
- **Constraint**: Android apps running inside standard user-space do not bundle `aapt2`, `kotlinc`, `d8`, `apksigner` desktop JDK toolchains, or a full Gradle daemon capable of compiling arbitrary multi-module Jetpack Compose / AGP projects natively on-device.
- **Current Behavior**:
  - **Build Center** provides genuine project inspection, profile configuration (`Fast`, `Stable`, `Clean`, `Low RAM`, `Debug`, `Release`, `Web`, `Native`), AndroidManifest & XML validation, **Web-to-APK hardened Android wrapper generation**, **Native Compatibility Analysis** (flagging AGP/SDK/Gradle wrapper constraints + optional reversible manifest repairs), and exportable Android source/CI bundles.
  - Full APK compilation is cleanly delegated to host JDK/Gradle tooling or GitHub Actions (`/.github/workflows/android-ci.yml`).

## 2. Live Preview Scope
- **Web Projects (`HTML`/`CSS`/`JS`/`Web-to-APK`)**: Live preview renders real HTML/CSS/JS inside an origin-confined `WebView` (`https://tkpreview.local/`) reading unsaved open tabs and workspace files. Projects that require external Node/Vite/Webpack compilation steps report those framework limitations explicitly.
- **Native Kotlin/Compose Projects**: Cannot execute native Jetpack Compose UI directly inside the Android WebView sandbox; the preview pane explains this constraint and links directly to Build Center.

## 3. Release Signing Keystore (`:app:assembleRelease`)
- **Blocked in Sandbox**: Generating a production-signed release APK/AAB fails by design unless the developer supplies `my-upload-key.jks` (or `KEYSTORE_PATH`) alongside `STORE_PASSWORD` and `KEY_PASSWORD` environment variables configured in `app/build.gradle.kts`.

## 4. Networked GitHub & Git Operations
- **Live Network Flows Not Exercised Locally**: Local `.tkstudio_git` commit/diff/branch/stash/backup workflows work completely offline and are tested. Remote GitHub OAuth sign-in, repository cloning, push/pull, and live GitHub Actions workflow runs require user authorization/credentials and real internet connectivity, and therefore remain `NOT TESTED` against live `api.github.com` endpoints in this offline build container.

## 5. Missing Emulator / ADB Runtime in Container
- **Instrumented Android Tests (`androidTest/`)**: Cannot execute inside the cloud build container because no Android emulator or `adb` bridge exists here (`BLOCKED`). UI verification, navigation tabs, Profile header, theme selection, and project creation smoke flows were verified instead using **Robolectric (SDK 36) + Compose Test Rules**.
- **Physical Device Verification**: GPU backdrop blur aesthetics, physical touch gestures, WebView viewport rendering, and Android 13+ notification runtime dialogs should still be smoke-tested on physical Android hardware or a streaming emulator using `app-debug.apk`.

## 6. Firebase Configuration Strategy
- `app/google-services.json` is absent (`MissingGoogleServicesStrategy.WARN` in `app/build.gradle.kts`). Because TK Studio operates offline-first using local Room + DataStore + Encrypted storage, no Firebase backend calls are triggered and this Gradle warning is non-blocking.
