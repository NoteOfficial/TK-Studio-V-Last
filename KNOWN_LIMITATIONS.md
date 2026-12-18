# TK Studio (`0.6.8`) — Known Limitations & Scope Boundaries

TK Studio strictly reports real runtime capabilities without fake tool binaries, template `NativeAppActivity` stub APKs, or simulated successes. Below are the verified architectural, platform, and environment boundaries confirmed in this audit.

---

## 1. On-Device Real APK Compilation vs. Native Gradle Boundary
- **On-Device Installable APK/AAB Compilation (`WEB_APP`, `WEB_TO_APK`, `NEXT_JS` static/SSR-wrapped, `PYTHON` browser-wrapped, `HTML BLANK`)**:
  - TK Studio compiles real, ZipAligned, v1+v2 signed `.apk` and `.aab` binaries offline on-device by linking binary `AndroidManifest.xml` (AXML), `resources.arsc` (`RES_TABLE_TYPE`), pre-compiled `WebWrapperActivity` bytecode (`assets/webwrapper/classes.dex`), project/default launcher icon (`res/mipmap-xxxhdpi-v4/ic_launcher.png`), and sanitized web assets, verified against Android SDK `36.0.0` `aapt2`, `zipalign`, and `apksigner`.
- **On-Device Native Kotlin / Java / Compose / Gradle Boundary (Honest Blocking)**:
  - TK Studio **does not** emit placeholder `NativeAppActivity` / `UI-AST Layout Preview` APKs for native Kotlin, Java, Compose, NDK, or Gradle projects.
  - Because Android OS (`targetSdk 36` W^X/SELinux + Play DCL prohibition) does not provide desktop `kotlinc`, `javac`, `d8`, `android.jar`, or an executable Gradle daemon on-device, native builds fail honestly with `ERR_NATIVE_TOOLCHAIN_UNAVAILABLE` / `ERR_GRADLE_CI_REQUIRED`, exact root-cause diagnostics, and direct handoff to GitHub Actions CI (`/.github/workflows/android-ci.yml`).
- **APK Tool / AntiSplit / Compression Engines**:
  - Pure-Java engines (`AntiSplitMergeEngine`, `ApkSizeCompressorEngine`, `ArscTableMerger`, `BinaryXmlEditorEngine`, `BinaryXmlSplitCleaner`, `ApkDexToolkitJavaEngine`, `ApkModOperationsEngine`) merge `.apks`/`.xapk`/`.apkm` split bundles, remap `resources.arsc` (including `ENTRY_FLAG_COMPACT` and styled string pools), preserve `extractNativeLibs="false"` `.so` storage + 4KB alignment, strip bloat safely, batch-edit binary XML, deduplicate DEX files, and sign via v1/v2 `ApkSignerEngine`.

## 2. Live Preview Scope
- **Web Projects (`HTML`/`CSS`/`JS`/`Web-to-APK`/`Next.js`/`Python` script runner)**: Live preview renders real content inside an origin-confined `WebView` (`https://tkpreview.local/`) reading unsaved open tabs and confined workspace files. Projects requiring external Node/Vite/Webpack native compilation report that limitation explicitly.
- **Native Kotlin/Compose Projects**: Native Compose UI cannot execute inside Android `WebView`; syntax/manifest diagnostics run locally while APK/AAB compilation uses GitHub Actions CI.

## 3. Release Signing Keystore (`:app:assembleRelease`)
- **Blocked Without Developer Secrets**: Generating a Play Store signed release APK/AAB fails by design unless the developer supplies `my-upload-key.jks` (or `KEYSTORE_PATH`) plus `STORE_PASSWORD` and `KEY_PASSWORD` environment variables.

## 4. Networked GitHub & Test Execution Runtime
- **Live Network Endpoints Not Exercised Locally**: Local `.tkstudio_git` commit/diff/branch/merge/conflict/stash/backup workflows execute completely offline (`108/108` unit & Robolectric tests passed locally with pre-cached offline Robolectric Android-all runtime JARs). Live GitHub OAuth Device Flow, remote clone/push/pull, and remote GitHub Actions execution require internet connectivity and user credentials (`NOT TESTED` in this offline sandbox).
- **Offline Robolectric Configuration**: Running Robolectric SDK 36 tests without outbound Maven access requires `-Drobolectric.offline=true -Drobolectric.dependency.dir=<cached_android_all_dir>` (or CI runner online/cached `~/.m2`).

## 5. Missing Emulator / ADB Runtime in Container
- **Instrumented Android Tests (`androidTest/`)**: Cannot execute inside the cloud build container because no Android emulator daemon or `adb` bridge exists (`BLOCKED`).
- **Physical Device Verification**: Custom launcher icon masking (`tk_studio_logo.png`), dark-theme contrast (`#080A12`), touch ergonomics, Live WebView viewport scrolling, AntiSplit installation of merged third-party bundles on physical OEM ROMs, and Android 13+ notification dialogs should be smoke-tested on physical Android hardware using `app-debug.apk`.

## 6. Firebase Configuration Strategy
- `app/google-services.json` is absent (`MissingGoogleServicesStrategy.WARN`). Because TK Studio operates offline-first using Room v2 (`tk_studio_core.db`), Preferences DataStore, and `EncryptedSharedPreferences`, zero Firebase API calls are made and this Gradle notice is non-blocking.

