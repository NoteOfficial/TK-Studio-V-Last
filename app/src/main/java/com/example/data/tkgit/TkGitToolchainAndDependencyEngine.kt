package com.example.data.tkgit

import android.content.Context
import android.os.Build
import com.example.data.Aapt2ResourceEngine
import com.example.data.AndroidSdkRegistryEngine
import com.example.data.ApkSignerEngine
import com.example.data.DexToolkitEngine
import com.example.data.KotlinSourceAnalyzerEngine
import com.example.data.ToolchainRepository
import com.example.data.ZipAlignEngine
import java.io.File
import java.security.MessageDigest

/**
 * Real Toolchain, SDK, Dependency Cache, and Compatibility Matrix Engine for TK Git.
 * Never fabricates missing JDK/Gradle/Maven components or pretends offline readiness
 * when required tools or artifacts are absent.
 */
class TkGitToolchainAndDependencyEngine(
    private val context: Context,
    private val storage: TkGitStorageManager
) {

    fun auditProjectToolchainAndDependencies(
        analysis: TkGitProjectAnalysis,
        hasKeystoreSelected: Boolean = true,
        isReleaseVariant: Boolean = false
    ): TkGitToolchainAuditReport {
        storage.ensureHierarchyInitialized()

        val artVm = System.getProperty("java.vm.name") ?: "ART"
        val rawJavaVer = System.getProperty("java.version")?.trim().orEmpty()
        val effectiveRuntimeJava = if (rawJavaVer.isEmpty() || rawJavaVer == "0") "ART (Java 11/17 Library Subset)" else "Java $rawJavaVer ($artVm)"
        val hasSystemJavac = probeSystemJavaCompiler()

        val requiredJava = analysis.requiredJavaVersion ?: "11"
        val projectGradleVer = analysis.gradleWrapperVersion
        val projectAgpVer = analysis.agpVersion
        val projectKotlinVer = analysis.kotlinPluginVersion

        val maxCompileSdk = analysis.modules.mapNotNull { it.compileSdk }.maxOrNull()
        val minDeclaredSdk = analysis.modules.mapNotNull { it.minSdk }.minOrNull()
        val maxTargetSdk = analysis.modules.mapNotNull { it.targetSdk }.maxOrNull()

        val hasLocalGradleDist = storage.gradleDir.listFiles()?.any { it.isDirectory || it.extension == "zip" } == true
        val hasLocalSdkPack = storage.androidSdkDir.listFiles()?.isNotEmpty() == true
        val hasCustomToolPack = storage.toolchainsDir.listFiles()?.isNotEmpty() == true

        // Real scan of cached dependencies in TK_Git/Dependencies/
        val cachedArtifactFiles = storage.dependenciesDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in setOf("jar", "aar", "pom", "module") }
            .toList()
        val cachedNamesLower = cachedArtifactFiles.map { it.relativeTo(storage.dependenciesDir).path.lowercase() }

        val declaredPluginStatuses = analysis.modules.flatMap { mod ->
            mod.declaredPlugins.map { plugin ->
                val found = findMatchingCachedArtifact(plugin, cachedArtifactFiles, cachedNamesLower)
                TkGitDependencyStatus(
                    coordinate = plugin,
                    sourceModule = mod.gradlePath,
                    cachedLocally = found != null,
                    cachePath = found?.absolutePath
                )
            }
        }.distinctBy { "${it.sourceModule}:${it.coordinate}" }

        val declaredDepStatuses = analysis.modules.flatMap { mod ->
            mod.declaredDependencies.map { dep ->
                val found = findMatchingCachedArtifact(dep, cachedArtifactFiles, cachedNamesLower)
                TkGitDependencyStatus(
                    coordinate = dep,
                    sourceModule = mod.gradlePath,
                    cachedLocally = found != null,
                    cachePath = found?.absolutePath
                )
            }
        }.distinctBy { "${it.sourceModule}:${it.coordinate}" }

        // Check cross-module version conflicts on shared group:artifact coordinates
        val versionConflicts = detectDependencyVersionConflicts(declaredDepStatuses)
        val detectedFrameworkMissing = if (declaredDepStatuses.isEmpty() && analysis.externalFrameworkImports.isNotEmpty()) {
            analysis.externalFrameworkImports.map { "$it (imported in source)" }
        } else {
            emptyList()
        }
        val missingDeps = ((declaredPluginStatuses + declaredDepStatuses)
            .filterNot { it.cachedLocally }
            .map { "${it.coordinate} (${it.sourceModule})" } + detectedFrameworkMissing)
            .distinct()

        // Evaluate Compatibility Matrix honestly
        val matrix = mutableListOf<TkGitCompatibilityRow>()

        // Row 1: AGP <-> Gradle
        if (projectAgpVer != null || projectGradleVer != null) {
            val agpMajor = projectAgpVer?.substringBefore('.')?.toIntOrNull()
            val gradleMajor = projectGradleVer?.substringBefore('.')?.toIntOrNull()
            val pairOk = when {
                agpMajor == null || gradleMajor == null -> true
                agpMajor >= 9 -> gradleMajor >= 9
                agpMajor == 8 -> gradleMajor >= 8
                agpMajor == 7 -> gradleMajor in 7..8
                else -> gradleMajor >= 6
            }
            val expected = when {
                agpMajor == null -> "Declared in Gradle wrapper"
                agpMajor >= 9 -> "Gradle 9.0+"
                agpMajor == 8 -> "Gradle 8.x"
                else -> "Gradle 7.x"
            }
            matrix.add(
                TkGitCompatibilityRow(
                    componentPair = "AGP ↔ Gradle Wrapper",
                    expectedSpec = expected,
                    detectedSpec = "AGP ${projectAgpVer ?: "unspecified"} / Gradle ${projectGradleVer ?: "none"}",
                    compatible = pairOk,
                    explanation = if (pairOk) "Version pair aligns with Android Gradle Plugin requirements."
                    else "AGP ${projectAgpVer} requires $expected, but project wrapper pins Gradle ${projectGradleVer}."
                )
            )
        }

        // Row 2: AGP <-> JDK Requirement
        if (projectAgpVer != null) {
            val agpMajor = projectAgpVer.substringBefore('.').toIntOrNull() ?: 8
            val reqJdkInt = requiredJava.toIntOrNull() ?: 11
            val minJdkNeeded = if (agpMajor >= 8) 17 else 11
            val jdkMatch = reqJdkInt >= minJdkNeeded
            matrix.add(
                TkGitCompatibilityRow(
                    componentPair = "AGP ↔ JDK Compatibility",
                    expectedSpec = "JDK $minJdkNeeded+ for AGP $agpMajor.x",
                    detectedSpec = "Project requests Java $requiredJava (On-device: $effectiveRuntimeJava)",
                    compatible = jdkMatch && hasSystemJavac,
                    explanation = when {
                        !hasSystemJavac -> "Android OS ART lacks desktop javac / jmods required by AGP $projectAgpVer."
                        !jdkMatch -> "AGP $projectAgpVer requires JDK $minJdkNeeded+ source/toolchain compatibility."
                        else -> "Compatible JDK version configured."
                    }
                )
            )
        }

        // Row 3: Kotlin <-> Gradle/AGP
        if (projectKotlinVer != null) {
            val ktMajor = projectKotlinVer.substringBefore('.').toIntOrNull() ?: 2
            val gradleMajor = projectGradleVer?.substringBefore('.')?.toIntOrNull()
            val ktCompat = !(ktMajor >= 2 && gradleMajor != null && gradleMajor < 8)
            matrix.add(
                TkGitCompatibilityRow(
                    componentPair = "Kotlin ↔ Gradle Plugin",
                    expectedSpec = if (ktMajor >= 2) "Gradle 8.0+ / AGP 8.0+" else "Gradle 7.3+",
                    detectedSpec = "Kotlin $projectKotlinVer / Gradle ${projectGradleVer ?: "?"}",
                    compatible = ktCompat,
                    explanation = if (ktCompat) "Kotlin $projectKotlinVer plugin aligns with Gradle version."
                    else "Kotlin $projectKotlinVer requires Gradle 8.0+ (detected ${projectGradleVer})."
                )
            )
        }

        // Row 4: SDK range
        if (minDeclaredSdk != null && maxTargetSdk != null) {
            val sdkOk = minDeclaredSdk <= maxTargetSdk && (maxCompileSdk == null || maxTargetSdk <= maxCompileSdk)
            matrix.add(
                TkGitCompatibilityRow(
                    componentPair = "compileSdk ↔ min/targetSdk",
                    expectedSpec = "minSdk <= targetSdk <= compileSdk (API <= 36)",
                    detectedSpec = "min=$minDeclaredSdk, target=$maxTargetSdk, compile=${maxCompileSdk ?: "?"}",
                    compatible = sdkOk,
                    explanation = if (sdkOk) "SDK target bounds are valid." else "Invalid SDK bounds detected (minSdk exceeds targetSdk or compileSdk)."
                )
            )
        }

        // Row 5: Android Sandbox Execution Check
        matrix.add(
            TkGitCompatibilityRow(
                componentPair = "Execution Target ↔ Android W^X Sandbox",
                expectedSpec = "Pure-Kotlin/ART (Web-to-APK, UI-AST, AXML/DEX/ZipAlign/Sign)",
                detectedSpec = if (analysis.requiresUpstreamGradleDaemon) "Upstream Multi-Process Gradle + AGP + Maven" else "On-Device Pure-Kotlin Pipeline",
                compatible = !analysis.requiresUpstreamGradleDaemon,
                explanation = if (analysis.requiresUpstreamGradleDaemon) {
                    "Android API ${Build.VERSION.SDK_INT} SELinux/W^X sandbox & missing desktop JDK block upstream Gradle/AGP execution inside app."
                } else {
                    "Project runs directly via TK Studio's pure-Kotlin APK pipeline offline."
                }
            )
        )

        val slots = listOf(
            TkGitToolchainSlot(
                id = "jdk",
                title = "JDK / Java Runtime",
                category = "JDK Manager",
                requiredByProject = "Java $requiredJava",
                installedVersion = effectiveRuntimeJava,
                status = if (hasSystemJavac) "AVAILABLE" else "PARTIAL",
                executableOnDevice = hasSystemJavac,
                sourcePath = System.getProperty("java.home") ?: "/system/framework",
                detail = if (hasSystemJavac) {
                    "System JavaCompiler available."
                } else {
                    "Android ART JVM active for packaging/crypto; desktop javac compiler (`ToolProvider`) is absent on Android OS."
                },
                licenseNotice = "Android AOSP ART / OpenJDK subset"
            ),
            TkGitToolchainSlot(
                id = "gradle",
                title = "Gradle Manager",
                category = "Gradle",
                requiredByProject = projectGradleVer?.let { "Gradle $it (${analysis.gradleDslLabel})" } ?: analysis.gradleDslLabel,
                installedVersion = if (hasLocalGradleDist) "Cached archive(s) in TK_Git/Gradle" else "Not executable on-device (Daemon blocked)",
                status = if (!analysis.requiresUpstreamGradleDaemon) "AVAILABLE" else "INCOMPATIBLE",
                executableOnDevice = false,
                sourcePath = storage.gradleDir.absolutePath,
                detail = "Upstream Gradle daemon requires desktop JDK + writable binary exec (blocked by Android W^X & missing Termux/cloud).",
                licenseNotice = "Gradle Apache-2.0 (Inspector Active)"
            ),
            TkGitToolchainSlot(
                id = "android_sdk",
                title = "Android SDK Manager",
                category = "Android SDK",
                requiredByProject = maxCompileSdk?.let { "API $it" } ?: "API 24–36",
                installedVersion = "API 24–${AndroidSdkRegistryEngine.TARGET_COMPILE_SDK} Spec Catalog" +
                    if (hasLocalSdkPack) " + Local Pack" else "",
                status = if (maxCompileSdk == null || maxCompileSdk <= AndroidSdkRegistryEngine.TARGET_COMPILE_SDK) "AVAILABLE" else "PARTIAL",
                executableOnDevice = true,
                sourcePath = "com.example.data.AndroidSdkRegistryEngine",
                detail = "${AndroidSdkRegistryEngine.listFrameworkCoreClassesCount()} framework/policy specs ready offline; desktop `android.jar` compilation requires host SDK.",
                licenseNotice = "AOSP SDK Metadata"
            ),
            TkGitToolchainSlot(
                id = "build_tools",
                title = "Build Tools (AAPT2 / D8 / ZipAlign / Signer)",
                category = "Build Tools",
                requiredByProject = "Resource + DEX + Align + Sign",
                installedVersion = "TK Pure-Kotlin AAPT2, DEX 035/039, 4B/4KB ZipAlign, v1+v2 ApkSigner",
                status = "AVAILABLE",
                executableOnDevice = true,
                sourcePath = storage.tkGitRoot.absolutePath,
                detail = "Verified built-in binary AXML compiler, resources.arsc builder, DEX header/checksum verifier, 4-byte aligner, and X.509 v1+v2 signer.",
                licenseNotice = "TK Studio Built-In / Apache-2.0"
            ),
            TkGitToolchainSlot(
                id = "kotlinc",
                title = "Kotlin Compiler Manager",
                category = "Kotlin Compiler",
                requiredByProject = projectKotlinVer?.let { "Kotlin $it" } ?: if (analysis.totalKotlinFiles > 0) "Kotlin Source" else "None",
                installedVersion = "Lexer/Analyzer Only (kotlinc compiler absent)",
                status = if (analysis.totalKotlinFiles == 0 && analysis.totalJavaFiles == 0) "AVAILABLE" else "UNAVAILABLE",
                executableOnDevice = false,
                sourcePath = "com.example.data.KotlinSourceAnalyzerEngine",
                detail = "Syntax/delimiter/symbol diagnostics run offline; real Kotlin/Compose IR compilation to bytecode requires host JVM / GitHub Actions CI.",
                licenseNotice = "TK Pure-Kotlin Analyzer / Apache-2.0"
            ),
            TkGitToolchainSlot(
                id = "custom_packs",
                title = "Imported Offline Toolchain Packs",
                category = "Storage",
                requiredByProject = "Optional local packs",
                installedVersion = if (hasCustomToolPack) "${storage.toolchainsDir.listFiles()?.size ?: 0} file(s)" else "0 imported packs",
                status = if (hasCustomToolPack) "AVAILABLE" else "PARTIAL",
                executableOnDevice = false,
                sourcePath = storage.toolchainsDir.absolutePath,
                detail = "Validated manifests/archives stored under TK_Git/Toolchains (checksum verified; DCL execution remains prohibited).",
                licenseNotice = "User Imported"
            )
        )

        val hasMatrixConflict = matrix.any {
            !it.compatible && (it.componentPair.contains("AGP ↔ Gradle") || it.componentPair.contains("Kotlin ↔") || it.componentPair.contains("compileSdk"))
        }

        val hasNativeSource = analysis.totalKotlinFiles > 0 || analysis.totalJavaFiles > 0
        val blockerDetail: String? = when {
            analysis.hasNativeNdk ->
                "Project contains C/C++ native code (CMakeLists.txt / NDK), which requires ARM64 clang/cmake toolchains blocked by Android W^X sandbox."
            analysis.requiresUpstreamGradleDaemon || hasNativeSource ->
                "Project requires native Kotlin/Java/Gradle compilation (${analysis.gradleDslLabel}, ${declaredDepStatuses.size} dep(s), ${declaredPluginStatuses.size} plugin(s))" +
                    (if (analysis.externalFrameworkImports.isNotEmpty()) " (${analysis.externalFrameworkImports.take(4).joinToString(", ")})" else "") +
                    ". On-device kotlinc/javac/d8/Gradle daemons are unavailable on Android OS; dispatch build via GitHub Actions CI for a real APK/AAB."
            else -> null
        }

        val readiness = when {
            hasMatrixConflict || analysis.hasNativeNdk -> TkGitOfflineReadiness.INCOMPATIBLE_TOOLCHAIN
            isReleaseVariant && !hasKeystoreSelected -> TkGitOfflineReadiness.MISSING_REQUIRED_COMPONENTS
            missingDeps.isNotEmpty() || (hasNativeSource && !hasSystemJavac) -> TkGitOfflineReadiness.MISSING_REQUIRED_COMPONENTS
            analysis.requiresUpstreamGradleDaemon -> TkGitOfflineReadiness.PARTIALLY_READY
            analysis.isOnDeviceWebApkSupported ->
                TkGitOfflineReadiness.READY_FOR_OFFLINE_BUILD
            else -> TkGitOfflineReadiness.PARTIALLY_READY
        }

        val summary = when (readiness) {
            TkGitOfflineReadiness.READY_FOR_OFFLINE_BUILD ->
                "READY FOR OFFLINE WEB-TO-APK BUILD — Built-in AAPT2, WebView Container DEX, ZipAlign, v1+v2 ApkSigner, and web assets are ready locally."
            TkGitOfflineReadiness.PARTIALLY_READY ->
                "PARTIALLY READY — Syntax diagnostics, signing, and packaging engines are active, but upstream Gradle/AGP execution requires GitHub Actions CI."
            TkGitOfflineReadiness.MISSING_REQUIRED_COMPONENTS ->
                if (hasNativeSource && !hasSystemJavac) {
                    "MISSING NATIVE COMPILER — On-device kotlinc/javac/d8 compilers are unavailable on Android (missingDeps=${missingDeps.size}); use GitHub Actions CI."
                } else {
                    "MISSING REQUIRED COMPONENTS — ${missingDeps.size} uncached dependency/plugin artifact(s) or missing release keystore detected in local cache."
                }
            TkGitOfflineReadiness.INCOMPATIBLE_TOOLCHAIN ->
                "INCOMPATIBLE TOOLCHAIN — Version conflict or unsupported NDK/sandbox constraint detected before build."
        }

        return TkGitToolchainAuditReport(
            readiness = readiness,
            slots = slots,
            compatibilityMatrix = matrix,
            declaredPlugins = declaredPluginStatuses,
            declaredDependencies = declaredDepStatuses,
            missingDependencies = missingDeps,
            versionConflicts = versionConflicts,
            offlineSummary = summary,
            platformBlockerDetail = blockerDetail
        )
    }

    fun probeSystemJavaCompiler(): Boolean {
        return runCatching {
            val tp = Class.forName("javax.tools.ToolProvider")
            val method = tp.getMethod("getSystemJavaCompiler")
            method.invoke(null) != null
        }.getOrDefault(false)
    }

    fun inspectCachedPackages(): List<Pair<String, String>> {
        storage.ensureHierarchyInitialized()
        return storage.dependenciesDir.walkTopDown()
            .filter { it.isFile }
            .sortedBy { it.name }
            .map { f ->
                val sha = runCatching {
                    MessageDigest.getInstance("SHA-256").digest(f.readBytes())
                        .joinToString("") { "%02x".format(it) }.take(16)
                }.getOrDefault("err")
                f.relativeTo(storage.dependenciesDir).path to "${f.length() / 1024} KB • sha256:$sha"
            }.toList()
    }

    private fun findMatchingCachedArtifact(
        coordinate: String,
        cachedFiles: List<File>,
        cachedPathsLower: List<String>
    ): File? {
        if (cachedFiles.isEmpty()) return null
        val parts = coordinate.split(':')
        val group = parts.getOrNull(0)?.lowercase().orEmpty()
        val artifact = parts.getOrNull(1)?.lowercase().orEmpty()
        val version = parts.getOrNull(2)?.lowercase().orEmpty()
        val key = artifact.ifBlank { group }
        if (key.isBlank()) return null

        val idx = cachedPathsLower.indexOfFirst { p ->
            p.contains(key) && (version.isBlank() || p.contains(version))
        }
        return if (idx >= 0) cachedFiles[idx] else null
    }

    private fun detectDependencyVersionConflicts(deps: List<TkGitDependencyStatus>): List<String> {
        val byGroupArtifact = linkedMapOf<String, MutableSet<String>>()
        deps.forEach { d ->
            val parts = d.coordinate.split(':')
            if (parts.size >= 3) {
                val ga = "${parts[0]}:${parts[1]}"
                val ver = parts[2]
                byGroupArtifact.getOrPut(ga) { linkedSetOf() }.add(ver)
            }
        }
        return byGroupArtifact.entries
            .filter { it.value.size > 1 }
            .map { (ga, vers) -> "$ga has conflicting versions: ${vers.joinToString(" vs ")}" }
    }
}
