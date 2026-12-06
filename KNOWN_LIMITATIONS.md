# TK Studio (`0.6.8`) — Known Limitations & Scope Boundaries

TK Studio strictly reports real runtime capabilities without fake tool binaries or simulated successes. Below are the verified architectural, platform, and environment boundaries confirmed in this final audit.

---

## 1. On-Device Real APK Compilation vs. Native Gradle Boundary
- **On-Device Installable APK Compilation (`WEB_APP`, `WEB_TO_APK`, `HTML BLANK`)**:
  - TK Studio compiles real, ZipAligned, v1+v2 signed `.apk` binaries offline on-device by linking binary `AndroidManifest.xml` (AXML), `resources.arsc` (`RES_TABLE_TYPE`), pre-compiled `WebWrapperActivity` bytecode (`assets/webwrapper/classes.dex`), project/default launcher icon (`res/mipmap-xxxhdpi-v4/ic_launcher.png`), and all project web assets, verified against Android SDK 36.0.0 `aapt2`, `zipalign`, and `apksigner`.
- **Active Pure-Kotlin Engines (`10/10`) & Compact App Size (~20.6 MB)**:
  - TK Studio runs 10 pure-Kotlin / ART engines natively inside Android's Play-compliant sandbox without duplicating the ~1 GB desktop Android SDK, Kotlin/Gradle daemon, or Chromium engine (which Android OS already provides), keeping TK Studio fast (~20.6 MB) and Play Policy compliant.
- **Remaining Native Kotlin/Compose Boundary**:
  - Arbitrary multi-module Gradle / AGP / Jetpack Compose Kotlin compilation cannot execute inside an unprivileged Android app sandbox and uses TK Studio's verified **1-tap GitHub Actions CI (`/.github/workflows/android-ci.yml`)** to produce native APKs.

## 2. Live Preview Scope
- **Web Projects (`HTML`/`CSS`/`JS`/`Web-to-APK`)**: Live preview renders real HTML/CSS/JS inside an origin-confined `WebView` (`https://tkpreview.local/`) reading unsaved open tabs and confined workspace files. Projects requiring external Node/Vite/Webpack bundling report that limitation explicitly (`WebToApkWrapperEngine`).
- **Native Kotlin/Compose Projects**: Native Compose UI cannot render inside Android `WebView`; the preview pane directs users to Build Center & GitHub CI.

## 3. Release Signing Keystore (`:app:assembleRelease`)
- **Blocked Without Developer Secrets**: Generating a Play Store signed release APK/AAB fails by design unless the developer supplies `my-upload-key.jks` (or `KEYSTORE_PATH`) plus `STORE_PASSWORD` and `KEY_PASSWORD` environment variables.

## 4. Networked GitHub & Offline Robolectric Runtime
- **Live Network Endpoints Not Exercised Locally**: Local `.tkstudio_git` commit/diff/branch/merge/conflict/stash/backup workflows execute completely offline (`40/40` pure-JVM tests passed). Live GitHub OAuth Device Flow, remote clone/push/pull, and remote GitHub Actions execution require internet connectivity and user credentials (`NOT TESTED` in this offline sandbox).
- **Robolectric Offline Block in Sandbox**: `ExampleRobolectricTest` requires downloading `org.robolectric:android-all` SDK 36 runtime JARs on first run (`MavenArtifactFetcher IOException` at `HttpURLConnection.java:2034` offline), so Compose Robolectric execution is `BLOCKED` locally in the build container and runs remotely on GitHub Actions CI (`~/.m2/repository` cached).

## 5. Missing Emulator / ADB Runtime in Container
- **Instrumented Android Tests (`androidTest/`)**: Cannot execute inside the cloud build container because no Android emulator daemon or `adb` bridge exists (`BLOCKED`).
- **Physical Device Verification**: Custom launcher icon masking (`tk_studio_logo.png`), Dark-theme contrast (`#080A12`), touch ergonomics, Live WebView viewport scrolling, and Android 13+ notification dialogs should be smoke-tested on physical Android hardware or the streaming emulator using `app-debug.apk`.

## 6. Firebase Configuration Strategy
- `app/google-services.json` is absent (`MissingGoogleServicesStrategy.WARN`). Because TK Studio operates offline-first using Room v2 (`tk_studio_core.db`), Preferences DataStore, and `EncryptedSharedPreferences`, zero Firebase API calls are made and this Gradle notice is non-blocking.
