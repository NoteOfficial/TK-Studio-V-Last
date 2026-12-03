# TK Studio (`0.6.8`) — Known Limitations & Scope Boundaries

TK Studio strictly reports real runtime capabilities without fake tool binaries or simulated successes. Below are the verified architectural, platform, and environment boundaries confirmed in this final audit.

---

## 1. On-Device Pure-Kotlin Toolchain (`10/10`) vs. Native Gradle Boundary
- **Active Pure-Kotlin Engines (`10/10`)**:
  - TK Studio executes 10 pure-Kotlin / ART engines natively offline inside Android's Play-compliant sandbox: Java/ART VM, Chromium `WebView`, Streaming `java.util.zip` Packager, `KeyPair`/Crypto Vault, `KotlinSourceAnalyzerEngine` (lexer/syntax/symbols), `Aapt2ResourceEngine` (AXML compile/decode, `resources.arsc`, `res/` linter), `DexToolkitEngine` (DEX 035/039 inspect & Adler32/SHA-1 validator), `ZipAlignEngine` (4-byte `STORED` & 4KB `.so` page alignment), `ApkSignerEngine` (JAR v1 CMS + APK Signature Scheme v2), and `AndroidSdkRegistryEngine` (API 24–36 permission & Play policy catalog).
- **Remaining Native Boundary**:
  - Arbitrary multi-module Gradle / AGP / Jetpack Compose desktop bytecode compilation (`gradle assembleDebug`) cannot run inside an unprivileged Android app sandbox and is packaged/validated for host Gradle or **GitHub Actions CI (`/.github/workflows/android-ci.yml`)**.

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
