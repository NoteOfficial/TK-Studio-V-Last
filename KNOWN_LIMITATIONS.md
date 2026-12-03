# TK Studio (`0.6.8`) — Known Limitations & Scope Boundaries

TK Studio strictly reports real runtime capabilities without fake tool binaries or simulated successes. Below are the verified architectural, platform, and environment boundaries after the final audit.

---

## 1. On-Device Native Compilation vs. Pure-Kotlin Engines
- **Pure-Kotlin Active Engines (`10/10`)**:
  - TK Studio runs 10 pure-Kotlin / ART engines natively offline inside Android's Google Play–compliant sandbox: Java/ART VM, Chromium `WebView`, Streaming `java.util.zip` Packager, `KeyPair`/Crypto Vault, `KotlinSourceAnalyzerEngine` (lexer/syntax/symbols), `Aapt2ResourceEngine` (AXML compile/decode, `resources.arsc`, `res/` linter), `DexToolkitEngine` (DEX 035/039 inspect & checksum validator), `ZipAlignEngine` (4-byte `STORED` & 4KB `.so` page alignment), `ApkSignerEngine` (JAR v1 CMS + APK Signature Scheme v2), and `AndroidSdkRegistryEngine` (API 24–36 permission & Play policy catalog).
- **Remaining Native Boundary**:
  - Arbitrary multi-module Gradle / AGP / Jetpack Compose desktop bytecode compilation (`gradle assembleDebug`) cannot execute natively inside an unprivileged mobile app sandbox and is cleanly packaged/validated for host Gradle or **GitHub Actions CI (`/.github/workflows/android-ci.yml`)**.

## 2. Live Preview Scope
- **Web Projects (`HTML`/`CSS`/`JS`/`Web-to-APK`)**: Live preview renders real HTML/CSS/JS inside an origin-confined `WebView` (`https://tkpreview.local/`) reading unsaved open buffers and workspace assets. Projects requiring external Node/Vite/Webpack bundling report that limitation explicitly.
- **Native Kotlin/Compose Projects**: Native Compose UI cannot execute inside Android `WebView`; the preview pane directs users to Build Center & GitHub CI.

## 3. Release Signing Keystore (`:app:assembleRelease`)
- **Blocked Without Developer Secrets**: Generating a Play Store release APK/AAB fails by design unless the developer supplies `my-upload-key.jks` (or `KEYSTORE_PATH`) plus `STORE_PASSWORD` and `KEY_PASSWORD` environment variables.

## 4. Networked GitHub & Offline Robolectric Runtime
- **Live Network Endpoints Not Exercised Locally**: Local `.tkstudio_git` commit/diff/branch/stash/backup workflows execute completely offline and pass tests. Live GitHub OAuth sign-in, remote clone/push/pull, and remote GitHub Actions cloud execution require internet access and user credentials (`NOT TESTED` in this offline sandbox).
- **Robolectric Offline Block in Sandbox**: `ExampleRobolectricTest` requires downloading `org.robolectric:android-all` SDK 36 dependencies on first run (`MavenArtifactFetcher IOException` offline), so Compose Robolectric execution is `BLOCKED` locally in the offline build container and verified on GitHub Actions CI (`~/.m2/repository` cached).

## 5. Missing Emulator / ADB Runtime in Container
- **Instrumented Android Tests (`androidTest/`)**: Cannot run inside the cloud build container because no emulator daemon or `adb` bridge exists (`BLOCKED`).
- **Physical Device Verification**: Custom launcher icon masking, Dark-theme contrast, physical touch ergonomics, Live WebView viewport scrolling, and Android 13+ notification dialogs should be smoke-tested on physical Android hardware or the streaming emulator using `app-debug.apk`.

## 6. Firebase Configuration Strategy
- `app/google-services.json` is absent (`MissingGoogleServicesStrategy.WARN`). Because TK Studio runs offline-first using Room + DataStore + Encrypted Storage, no Firebase calls are triggered and this warning is non-blocking.
