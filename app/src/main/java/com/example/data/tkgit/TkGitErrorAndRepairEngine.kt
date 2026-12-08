package com.example.data.tkgit

import java.io.File
import java.util.UUID

/**
 * Real Build Error Analyzer & 3-Tier Controlled Auto Repair Engine.
 * - Safe Auto Fix: cleans stale temporary dirs / fixes local.properties
 * - Approval Required: creates diff preview + mandatory backup before patching config/Gradle
 * - Manual Repair: actionable engineering guidance without deleting user code
 */
class TkGitErrorAndRepairEngine(private val storage: TkGitStorageManager) {

    fun analyzeErrors(
        logs: List<String>,
        analysis: TkGitProjectAnalysis?,
        toolchainAudit: TkGitToolchainAuditReport?,
        rawFailures: List<TkGitErrorDiagnostic> = emptyList()
    ): List<TkGitErrorDiagnostic> {
        val out = rawFailures.toMutableList()

        // Inspect logs for structured error patterns
        logs.forEach { line ->
            when {
                line.contains("OutOfMemoryError", ignoreCase = true) -> out.add(
                    TkGitErrorDiagnostic(
                        id = "err_oom_${out.size}",
                        category = "Out-of-Memory Failure",
                        message = line,
                        sourceFile = null,
                        lineNumber = null,
                        gradleTask = "JVM Heap",
                        possibleCause = "Android app process heap limit exceeded while reading/packaging large archive.",
                        recommendedSolution = "Enable Low-Memory throttle in TK Git Settings and clean Temporary workspace files."
                    )
                )
                line.contains("ENOSPC", ignoreCase = true) || line.contains("Insufficient free storage", ignoreCase = true) -> out.add(
                    TkGitErrorDiagnostic(
                        id = "err_space_${out.size}",
                        category = "Insufficient Storage",
                        message = line,
                        sourceFile = null,
                        lineNumber = null,
                        gradleTask = "Preflight",
                        possibleCause = "Device internal storage is below minimum headroom for staging APKs.",
                        recommendedSolution = "Clean TK_Git/Temporary cache or delete old build artifacts in Output Manager."
                    )
                )
                line.contains("duplicate class", ignoreCase = true) -> out.add(
                    TkGitErrorDiagnostic(
                        id = "err_dup_${out.size}",
                        category = "Duplicate Classes",
                        message = line,
                        sourceFile = null,
                        lineNumber = null,
                        gradleTask = "dexing",
                        possibleCause = "Two dependencies expose identical class descriptors.",
                        recommendedSolution = "Exclude the conflicting transitive artifact in build.gradle(.kts)."
                    )
                )
            }
        }

        // Inspect toolchain compatibility matrix & dependency status
        toolchainAudit?.compatibilityMatrix?.filterNot { it.compatible }?.forEach { row ->
            val cat = when {
                row.componentPair.contains("JDK", true) -> "JDK Incompatibility"
                row.componentPair.contains("Gradle", true) -> "Gradle Compatibility Error"
                row.componentPair.contains("compileSdk", true) -> "Manifest / SDK Error"
                row.componentPair.contains("W^X", true) -> "Android Sandbox Platform Limit"
                else -> "Toolchain Error"
            }
            out.add(
                TkGitErrorDiagnostic(
                    id = "err_matrix_${out.size}",
                    category = cat,
                    message = "${row.componentPair}: ${row.explanation}",
                    sourceFile = "gradle/wrapper/gradle-wrapper.properties",
                    lineNumber = null,
                    gradleTask = "Toolchain Validation",
                    possibleCause = "Detected '${row.detectedSpec}' vs required '${row.expectedSpec}'.",
                    recommendedSolution = row.explanation
                )
            )
        }

        if (toolchainAudit != null && toolchainAudit.missingDependencies.isNotEmpty()) {
            out.add(
                TkGitErrorDiagnostic(
                    id = "err_deps",
                    category = "Missing Dependencies / Plugins",
                    message = "${toolchainAudit.missingDependencies.size} declared artifact(s) absent in local TK_Git/Dependencies cache.",
                    sourceFile = "build.gradle.kts / libs.versions.toml",
                    lineNumber = null,
                    gradleTask = ":dependencyResolution",
                    possibleCause = "Offline mode strictly disables remote Maven/Google downloads when local cache is incomplete.",
                    recommendedSolution = "Inspect missing coordinates (${toolchainAudit.missingDependencies.take(4).joinToString(", ")}) and verify whether target project requires external Gradle host."
                )
            )
        }

        if (analysis?.hasNativeNdk == true) {
            out.add(
                TkGitErrorDiagnostic(
                    id = "err_ndk",
                    category = "Unsupported Native Component (NDK)",
                    message = "CMakeLists.txt or C/C++ native sources detected.",
                    sourceFile = "CMakeLists.txt",
                    lineNumber = null,
                    gradleTask = "externalNativeBuild",
                    possibleCause = "Android W^X sandbox prevents running clang/cmake/ninja binaries on unprivileged devices.",
                    recommendedSolution = "Compile native C/C++ `.so` libraries on a desktop host or build pure-Kotlin/Web targets on device."
                )
            )
        }

        return out.distinctBy { "${it.category}:${it.message}" }
    }

    fun generateRepairProposals(
        projectDir: File,
        analysis: TkGitProjectAnalysis?,
        diagnostics: List<TkGitErrorDiagnostic>
    ): List<TkGitRepairProposal> {
        val proposals = mutableListOf<TkGitRepairProposal>()

        // Tier A: Safe Auto Fix — clean temporary files or stale local.properties sdk.dir
        val localProps = File(projectDir, "local.properties")
        if (localProps.exists() && localProps.readText().contains("sdk.dir=")) {
            val orig = localProps.readText()
            val cleaned = orig.lines().filterNot { it.trim().startsWith("sdk.dir=") }.joinToString("\n")
            proposals.add(
                TkGitRepairProposal(
                    id = "fix_local_props",
                    tier = TkGitRepairTier.SAFE_AUTO_FIX,
                    title = "Remove Hardcoded Desktop sdk.dir Path",
                    summary = "Strips machine-specific Windows/macOS sdk.dir from local.properties and keeps backup in TK_Git/Backups/.",
                    targetFileRelPath = "local.properties",
                    originalSnippet = orig.take(300),
                    patchedSnippet = cleaned.ifBlank { "# Managed by TK Git local SDK metadata" },
                    canApplyInApp = true
                )
            )
        }

        if (storage.temporaryDir.walkTopDown().any { it.isFile }) {
            proposals.add(
                TkGitRepairProposal(
                    id = "fix_clean_temp",
                    tier = TkGitRepairTier.SAFE_AUTO_FIX,
                    title = "Clean Stale Temporary Build Staging",
                    summary = "Safely purges temporary staging files under TK_Git/Temporary without touching project sources.",
                    targetFileRelPath = null,
                    originalSnippet = "TK_Git/Temporary (stale staging entries)",
                    patchedSnippet = "Cleaned 0 temporary staging files",
                    canApplyInApp = true
                )
            )
        }

        // Tier B: Approval Required — patch Gradle wrapper version alignment or AndroidManifest usesCleartextTraffic
        val wrapperFile = File(projectDir, "gradle/wrapper/gradle-wrapper.properties")
        val agpMajor = analysis?.agpVersion?.substringBefore('.')?.toIntOrNull()
        val gradleMajor = analysis?.gradleWrapperVersion?.substringBefore('.')?.toIntOrNull()
        if (wrapperFile.exists() && agpMajor != null && gradleMajor != null && agpMajor > gradleMajor) {
            val orig = wrapperFile.readText()
            val targetVer = if (agpMajor >= 9) "9.3.1" else "8.11.1"
            val patched = orig.replace(Regex("gradle-[0-9.]+"), "gradle-$targetVer")
            proposals.add(
                TkGitRepairProposal(
                    id = "fix_gradle_wrapper",
                    tier = TkGitRepairTier.APPROVAL_REQUIRED,
                    title = "Align Gradle Wrapper to $targetVer for AGP ${analysis.agpVersion}",
                    summary = "Updates gradle-wrapper.properties distributionUrl after creating a full project backup in TK_Git/Backups/.",
                    targetFileRelPath = "gradle/wrapper/gradle-wrapper.properties",
                    originalSnippet = orig,
                    patchedSnippet = patched,
                    canApplyInApp = true
                )
            )
        }

        val manifestFile = File(projectDir, "app/src/main/AndroidManifest.xml")
            .takeIf { it.exists() }
            ?: File(projectDir, "AndroidManifest.xml").takeIf { it.exists() }
        if (manifestFile != null && manifestFile.readText().contains("usesCleartextTraffic=\"true\"")) {
            val orig = manifestFile.readText()
            val rel = manifestFile.relativeTo(projectDir).path.replace('\\', '/')
            val patched = orig.replace("android:usesCleartextTraffic=\"true\"", "android:usesCleartextTraffic=\"false\"")
            proposals.add(
                TkGitRepairProposal(
                    id = "fix_cleartext_manifest",
                    tier = TkGitRepairTier.APPROVAL_REQUIRED,
                    title = "Harden Manifest Cleartext Traffic Flag",
                    summary = "Sets android:usesCleartextTraffic=\"false\" in $rel with full pre-edit backup.",
                    targetFileRelPath = rel,
                    originalSnippet = orig.take(600),
                    patchedSnippet = patched.take(600),
                    canApplyInApp = true
                )
            )
        }

        // Tier C: Manual Repair — source code / missing dependencies / upstream Gradle
        diagnostics.filter {
            it.category.contains("Dependency", true) ||
                it.category.contains("Kotlin", true) ||
                it.category.contains("Java", true) ||
                it.category.contains("NDK", true) ||
                it.category.contains("Sandbox", true)
        }.forEach { diag ->
            proposals.add(
                TkGitRepairProposal(
                    id = "manual_${UUID.randomUUID().toString().take(6)}",
                    tier = TkGitRepairTier.MANUAL_REPAIR,
                    title = "${diag.category} (Manual Action)",
                    summary = "${diag.message}\nFix: ${diag.recommendedSolution}",
                    targetFileRelPath = diag.sourceFile,
                    originalSnippet = diag.message,
                    patchedSnippet = diag.recommendedSolution,
                    canApplyInApp = false
                )
            )
        }

        return proposals.distinctBy { it.id }
    }

    fun applyRepairWithBackup(projectDir: File, proposal: TkGitRepairProposal): Result<String> = runCatching {
        if (proposal.id == "fix_clean_temp") {
            val freed = storage.cleanTemporaryWorkspace()
            return@runCatching "Cleaned ${freed / 1024} KB of temporary build files."
        }
        require(proposal.canApplyInApp && !proposal.targetFileRelPath.isNullOrBlank()) {
            "This repair requires manual editing and cannot be applied automatically."
        }
        val rel = proposal.targetFileRelPath!!
        val targetFile = File(projectDir, rel)
        require(targetFile.canonicalPath.startsWith(projectDir.canonicalPath + File.separator)) {
            "Path outside workspace rejected."
        }
        val backupDir = storage.backupProjectBeforeEdit(projectDir, proposal.id)
        if (proposal.id == "fix_gradle_wrapper" && targetFile.exists()) {
            val orig = targetFile.readText()
            val m = Regex("Align Gradle Wrapper to ([0-9.]+)").find(proposal.title)?.groupValues?.get(1) ?: "9.3.1"
            targetFile.writeText(orig.replace(Regex("gradle-[0-9.]+"), "gradle-$m"))
        } else if (proposal.id == "fix_cleartext_manifest" && targetFile.exists()) {
            targetFile.writeText(targetFile.readText().replace("android:usesCleartextTraffic=\"true\"", "android:usesCleartextTraffic=\"false\""))
        } else if (proposal.id == "fix_local_props") {
            val orig = if (targetFile.exists()) targetFile.readText() else ""
            val cleaned = orig.lines().filterNot { it.trim().startsWith("sdk.dir=") }.joinToString("\n")
            targetFile.writeText(cleaned.ifBlank { "# Managed by TK Git\n" })
        }
        "Applied '${proposal.title}' cleanly. Backup saved to ${backupDir.name}."
    }
}
