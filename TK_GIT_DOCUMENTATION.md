# TK Git — Offline Android Local Build System Documentation

**Owner:** MR TK · **Brand:** TK OFFICIAL · **Module:** `TK Git` inside **TK Studio** (`com.tkofficial.tkstudio`)

---

## 1. Architecture Overview
`TK Git` is an offline-first, Room-backed local Android build workspace accessible directly from the **Home** screen Quick Actions grid (`TK Git` folder badge tile, replacing the Home `APK Inspector` tile while keeping `APK Tool` available in the bottom bar and navigation).

### Storage Hierarchy
All TK Git artifacts live inside app-private storage under `filesDir/tkstudio/TK_Git/`:
- `Projects/` — Imported or managed project workspaces
- `Toolchains/` — Detected local runtime/compiler capability metadata
- `Gradle/` — Local Gradle configuration metadata
- `AndroidSDK/` — Detected API level / SDK capability metadata
- `Dependencies/` — Offline dependency cache directory scanned before any build
- `Keystores/` — Encrypted `.tkkey` vaults and imported PKCS12/BKS/JKS stores
- `Builds/` — Per-project isolated final signed+aligned APK outputs (`Builds/<projectId>/`)
- `Logs/` — Per-build full plain-text build logs
- `Reports/` — Structured plain-text build verification & error diagnostic reports
- `Backups/` — Original ZIP archives (`imports/`), pre-repair source snapshots, and keystore backups
- `Temporary/` — Isolated per-build staging dirs (cleaned after build or cancellation)

---

## 2. How the 15-Stage Pipeline Works
1. **Checkout / Project Preparation** — Validates workspace directory, free disk space, and JVM heap headroom.
2. **Project Validation** — Parses `settings.gradle(.kts)`, `gradle-wrapper.properties`, `gradle/libs.versions.toml`, module `build.gradle(.kts)`, `AndroidManifest.xml`, and `.kt`/`.java`/`.xml`/assets/NDK files.
3. **Toolchain Validation** — Checks JDK, Gradle, Android SDK, Build Tools, and Kotlin compatibility matrix (`AGP ↔ Gradle ↔ JDK ↔ Kotlin ↔ compileSdk`).
4. **Build Configuration** — Enforces Debug/Release variant rules, SDK bounds, and mandatory Release Keystore + password check.
5. **Dependency & Toolchain Readiness Audit (Strict Offline Honesty)** — Audits declared dependencies against `TK_Git/Dependencies/`, checks version conflicts across modules, and halts native Kotlin/Java/Gradle builds honestly (`blockedByPlatformLimit=true`) when host compilers (`kotlinc`, `javac`, `d8`, `android.jar`, Gradle daemon) are absent on Android OS.
6. **Resource Processing** — Compiles `AndroidManifest.xml` to binary AXML and builds `resources.arsc` using `Aapt2ResourceEngine`.
7. **Kotlin Source Diagnostics (`KotlinSourceAnalyzerEngine`)** — Runs syntax/delimiter diagnostics for Kotlin files cleanly offline (no fake bytecode emission).
8. **Java Source Diagnostics** — Analyzes `.java` syntax and structure (no fake bytecode emission).
9. **DEX Generation & Validation** — Packages verified pre-compiled `WebWrapperActivity` runtime DEX for Web-to-APK projects and validates DEX 035/039 headers, Adler32 checksums, and SHA-1 signatures.
10. **APK Packaging** — Packages manifest, `resources.arsc`, launcher icons, `classes.dex`, and sanitized assets.
11. **APK Alignment** — 4-byte ZIP alignment for STORED assets (and 4KB for `.so` libs).
12. **APK Signing** — Applies v1 JAR + v2 APK Signature Scheme v2 using persistent Debug EC key or selected Release Keystore.
13. **Signature Verification** — Verifies ZIP integrity, binary manifest, ZipAlign, v1/v2/v3 blocks, and X.509 certificate before marking success.
14. **Build Report Generation** — Writes `.log` and `report_*.txt` plus Room `tk_git_build_history` row.
15. **APK / AAB Export** — Exposes `Download` (Downloads/`TK Studio`), `Install` (Android installer handoff), `Share`, `Verify`, `Inspect`, `Rename`, and `Delete`.

---

## 3. Supported vs Blocked Targets (Honest Runtime Boundaries)
| Target Category | Status | Reason |
|---|---|---|
| **Web-to-APK / HTML5 / CSS / JS / Next.js / Python-wrapped** | Supported Offline | Compiled locally to binary AXML + `resources.arsc` + WebWrapper DEX + 4-byte ZipAlign + v1/v2 APK Signature (or `.aab`). |
| **Native Kotlin / Java / Compose / Multi-Module AGP / NDK** | Blocked Honestly On-Device (`ERR_GRADLE_CI_REQUIRED`) | Project analysis, compatibility matrix, dependency conflict audit, error diagnostics, scaffolding (`app/build.gradle.kts`, `libs.versions.toml`, CI YAML), and repair diffs run completely locally; APK/AAB compilation fails cleanly with exact diagnostics instead of emitting fake `NativeAppActivity` / UI-AST template APKs. Dispatch via **GitHub Actions CI**. |
