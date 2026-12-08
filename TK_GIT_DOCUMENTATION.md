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
5. **Dependency Resolution (Strict Offline Gate)** — Audits declared dependencies against `TK_Git/Dependencies/`, checks version conflicts across modules, and halts honestly if external dependencies or upstream AGP/Gradle execution privileges are unavailable.
6. **Resource Processing** — Compiles `AndroidManifest.xml` to binary AXML and builds `resources.arsc` using `Aapt2ResourceEngine`.
7. **Kotlin Compilation / AST Analysis** — Runs syntax/delimiter diagnostics and `KotlinUiAstCompilerEngine`.
8. **Java Compilation / Check** — Analyzes `.java` syntax and structure.
9. **DEX Generation & Validation** — Loads/validates runtime `classes.dex` header, Adler32 checksum, and SHA-1 signature.
10. **APK Packaging** — Packages manifest, `resources.arsc`, launcher icons, `classes.dex`, and assets.
11. **APK Alignment** — 4-byte ZIP alignment for STORED assets (and 4KB for `.so` libs).
12. **APK Signing** — Applies v1 JAR + v2 APK Signature Scheme v2 using persistent Debug EC key or selected Release Keystore.
13. **Signature Verification** — Verifies ZIP integrity, binary manifest, ZipAlign, v1/v2/v3 blocks, and X.509 certificate before marking success.
14. **Build Report Generation** — Writes `.log` and `report_*.txt` plus Room `tk_git_build_history` row.
15. **APK Export** — Exposes `Download` (Downloads/`TK Studio`), `Install` (Android installer handoff), `Share`, `Verify`, `Inspect`, `Rename`, and `Delete`.

---

## 3. Supported vs Blocked Targets (Honest Runtime Boundaries)
| Target Category | Status | Reason |
|---|---|---|
| **Web-to-APK / HTML5 / CSS / JS** | Supported Offline | Compiled locally to binary AXML + `resources.arsc` + WebWrapper DEX + 4-byte ZipAlign + v1/v2 APK Signature. |
| **Opt-In On-Device UI-AST (`Advanced` toggle)** | Supported Offline | Extracts Compose/Android UI AST + manifests into signed NativeApp runtime APKs; syntax errors halt cleanly. |
| **Standard Multi-Module AGP / Compose / Material / NDK** | Blocked by Android OS Sandbox (`targetSdk 36` W^X + No desktop `javac`/jmods + No Cloud/Termux) | Project analysis, compatibility matrix, missing dependency audit, error diagnostics, and repair diffs work completely locally; compilation fails cleanly with exact diagnostics instead of emitting fake APKs. |
