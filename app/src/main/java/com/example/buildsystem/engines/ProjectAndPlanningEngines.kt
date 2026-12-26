package com.example.buildsystem.engines

import com.example.buildsystem.core.BuildPlan
import com.example.buildsystem.core.BuildStepSpec
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.BuildTargetType
import com.example.buildsystem.core.DeviceCapabilities
import com.example.buildsystem.core.ProjectAnalysisReport
import com.example.buildsystem.core.ScannedProjectSummary
import com.example.buildsystem.core.ToolchainDescriptor
import com.example.buildsystem.core.ToolchainStatus
import com.example.buildsystem.core.WorkflowMode
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Engine 03: Safe project scanning, indexing, and ZIP extraction with Zip-Slip & Zip-Bomb guards.
 */
class ProjectScannerEngine {

    private val ignoredDirs = setOf(".git", ".gradle", "build", "node_modules", ".tkstudio_git", "builds", ".next")
    private val suspiciousScriptRegex = Regex(
        """(curl\s+[^|\n]+\|\s*(sh|bash)|wget\s+[^|\n]+\|\s*(sh|bash)|rm\s+-rf\s+/(\s|$)|powershell\s+-enc|eval\s*\(\s*atob\()""",
        RegexOption.IGNORE_CASE
    )

    fun scanDirectory(rootDir: File): ScannedProjectSummary {
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return ScannedProjectSummary(
                rootDirPath = rootDir.absolutePath,
                fileCount = 0,
                totalSizeBytes = 0L,
                indexedFiles = emptyList(),
                hasAndroidManifest = false,
                manifestPaths = emptyList(),
                hasGradleRoot = false,
                hasGradleWrapperJar = false,
                gradleFiles = emptyList(),
                hasKotlinSources = false,
                hasJavaSources = false,
                hasNativeSources = false,
                hasWebEntry = false,
                hasPackageJson = false,
                hasPythonSources = false,
                suspiciousEntries = emptyList()
            )
        }

        val indexed = mutableListOf<String>()
        val manifests = mutableListOf<String>()
        val gradleFiles = mutableListOf<String>()
        val suspicious = mutableListOf<String>()
        var totalSize = 0L
        var hasGradleWrapperJar = false
        var hasKotlin = false
        var hasJava = false
        var hasNative = false
        var hasWebEntry = false
        var hasPackageJson = false
        var hasPython = false

        rootDir.walkTopDown()
            .onEnter { dir -> dir == rootDir || dir.name !in ignoredDirs }
            .filter { it.isFile }
            .forEach { file ->
                val rel = file.relativeTo(rootDir).path.replace(File.separatorChar, '/')
                indexed += rel
                totalSize += file.length()
                val lower = rel.lowercase()
                val name = file.name.lowercase()

                if (name == "androidmanifest.xml") manifests += rel
                if (name == "build.gradle" || name == "build.gradle.kts" || name == "settings.gradle" || name == "settings.gradle.kts") {
                    gradleFiles += rel
                }
                if (lower.endsWith("gradle/wrapper/gradle-wrapper.jar")) hasGradleWrapperJar = true
                if (lower.endsWith(".kt") || lower.endsWith(".kts") && !name.contains("gradle")) hasKotlin = true
                if (lower.endsWith(".java")) hasJava = true
                if (lower.endsWith(".c") || lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".h") || name == "cmakelists.txt" || name == "android.mk") {
                    hasNative = true
                }
                if (name == "index.html" || name == "index.htm") hasWebEntry = true
                if (name == "package.json") hasPackageJson = true
                if (lower.endsWith(".py")) hasPython = true

                if (file.length() <= 256L * 1024L && isTextInspectable(name)) {
                    runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.let { text ->
                        if (suspiciousScriptRegex.containsMatchIn(text)) {
                            suspicious += "$rel: potentially risky shell/eval command pattern"
                        }
                    }
                }
                if (lower.endsWith(".exe") || lower.endsWith(".bat") && name != "gradlew.bat" || lower.endsWith(".dll")) {
                    suspicious += "$rel: foreign desktop executable/library detected"
                }
            }

        val hasGradleRoot = gradleFiles.any { !it.contains('/') || it.endsWith("settings.gradle") || it.endsWith("settings.gradle.kts") }

        return ScannedProjectSummary(
            rootDirPath = rootDir.absolutePath,
            fileCount = indexed.size,
            totalSizeBytes = totalSize,
            indexedFiles = indexed.sorted(),
            hasAndroidManifest = manifests.isNotEmpty(),
            manifestPaths = manifests.sorted(),
            hasGradleRoot = hasGradleRoot,
            hasGradleWrapperJar = hasGradleWrapperJar,
            gradleFiles = gradleFiles.sorted(),
            hasKotlinSources = hasKotlin,
            hasJavaSources = hasJava,
            hasNativeSources = hasNative,
            hasWebEntry = hasWebEntry,
            hasPackageJson = hasPackageJson,
            hasPythonSources = hasPython,
            suspiciousEntries = suspicious
        )
    }

    fun extractZipSafely(zipFile: File, destDir: File): Result<Int> = runCatching {
        require(zipFile.exists() && zipFile.isFile) { "ZIP archive not found: ${zipFile.absolutePath}" }
        destDir.mkdirs()
        var entryCount = 0
        var totalBytes = 0L
        val buffer = ByteArray(16 * 1024)

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > BuildSystemSecurity.MAX_ZIP_ENTRIES) {
                    throw SecurityException("Archive exceeds max entry limit (${BuildSystemSecurity.MAX_ZIP_ENTRIES}).")
                }
                val name = entry.name
                if (!BuildSystemSecurity.isSafeArchiveEntry(name)) {
                    throw SecurityException("Blocked unsafe archive entry: $name")
                }
                val outFile = BuildSystemSecurity.resolveConfinedFile(destDir, name)
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                        var r = zis.read(buffer)
                        while (r != -1) {
                            totalBytes += r
                            if (totalBytes > BuildSystemSecurity.MAX_EXTRACTED_BYTES) {
                                throw SecurityException("Archive exceeds safe uncompressed limit (512 MB).")
                            }
                            bos.write(buffer, 0, r)
                            r = zis.read(buffer)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        entryCount
    }

    private fun isTextInspectable(lowerName: String): Boolean =
        lowerName.endsWith(".sh") || lowerName.endsWith(".gradle") || lowerName.endsWith(".kts") ||
            lowerName.endsWith(".js") || lowerName.endsWith(".mjs") || lowerName.endsWith(".json") ||
            lowerName.endsWith(".py") || lowerName.endsWith(".yml") || lowerName.endsWith(".yaml")
}

/**
 * Engine 04: Parses manifests, Gradle scripts, native build files, and package.json into structured analysis.
 */
class ProjectAnalyzerEngine {

    private val depRegex = Regex("""\b(?:implementation|api|compileOnly|runtimeOnly|testImplementation|androidTestImplementation)\s*\(?\s*["']([A-Za-z0-9._-]+:[A-Za-z0-9._-]+:[^"'\s)]+)["']""")
    private val compileSdkRegex = Regex("""compileSdk(?:Version)?\s*=?\s*(\d+)""")
    private val minSdkRegex = Regex("""minSdk(?:Version)?\s*=?\s*(\d+)""")
    private val targetSdkRegex = Regex("""targetSdk(?:Version)?\s*=?\s*(\d+)""")
    private val includeModuleRegex = Regex("""include\s*\(?\s*["'](:[^"']+)["']""")
    private val pkgAttrRegex = Regex("""package\s*=\s*["']([^"']+)["']""")
    private val namespaceRegex = Regex("""namespace\s*=?\s*["']([^"']+)["']""")
    private val appIdRegex = Regex("""applicationId\s*=?\s*["']([^"']+)["']""")
    private val jsonDepBlockRegex = Regex(""""(?:dependencies|devDependencies)"\s*:\s*\{([^}]*)\}""")
    private val jsonPairRegex = Regex(""""([^"]+)"\s*:\s*"([^"]+)"""")

    fun analyze(projectId: String, projectName: String, summary: ScannedProjectSummary): ProjectAnalysisReport {
        val rootDir = File(summary.rootDirPath)
        val issues = mutableListOf<String>()
        val deps = linkedSetOf<String>()
        val modules = linkedSetOf<String>()
        val nativeConfigs = mutableListOf<String>()

        var packageName: String? = null
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var compileSdk: Int? = null
        var usesCompose = false

        // Inspect manifests
        summary.manifestPaths.forEach { rel ->
            val xml = runCatching { File(rootDir, rel).readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
            if (packageName == null) packageName = pkgAttrRegex.find(xml)?.groupValues?.get(1)
            if (minSdk == null) minSdk = minSdkRegex.find(xml)?.groupValues?.get(1)?.toIntOrNull()
            if (targetSdk == null) targetSdk = targetSdkRegex.find(xml)?.groupValues?.get(1)?.toIntOrNull()
            if (pkgAttrRegex.containsMatchIn(xml)) {
                issues += "$rel uses deprecated manifest package= attribute; prefer Gradle namespace."
            }
        }

        // Inspect Gradle files
        summary.gradleFiles.forEach { rel ->
            val content = runCatching { File(rootDir, rel).readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
            if (compileSdk == null) compileSdk = compileSdkRegex.find(content)?.groupValues?.get(1)?.toIntOrNull()
            if (minSdk == null) minSdk = minSdkRegex.find(content)?.groupValues?.get(1)?.toIntOrNull()
            if (targetSdk == null) targetSdk = targetSdkRegex.find(content)?.groupValues?.get(1)?.toIntOrNull()
            if (packageName == null) {
                packageName = appIdRegex.find(content)?.groupValues?.get(1)
                    ?: namespaceRegex.find(content)?.groupValues?.get(1)
            }
            if (content.contains("compose = true") || content.contains("composeOptions") || content.contains("androidx.compose")) {
                usesCompose = true
            }
            depRegex.findAll(content).forEach { deps += it.groupValues[1] }
            includeModuleRegex.findAll(content).forEach { modules += it.groupValues[1] }
        }

        // Inspect native build configs
        summary.indexedFiles.filter {
            val n = File(it).name.lowercase()
            n == "cmakelists.txt" || n == "android.mk" || n == "application.mk"
        }.forEach { nativeConfigs += it }

        // Inspect package.json dependencies
        if (summary.hasPackageJson) {
            val pkgJson = runCatching { File(rootDir, "package.json").readText(Charsets.UTF_8) }.getOrNull()
            if (pkgJson != null) {
                jsonDepBlockRegex.findAll(pkgJson).forEach { block ->
                    jsonPairRegex.findAll(block.groupValues[1]).forEach { pair ->
                        deps += "npm:${pair.groupValues[1]}@${pair.groupValues[2]}"
                    }
                }
            }
        }

        if (summary.hasGradleRoot && !summary.hasGradleWrapperJar) {
            issues += "Missing gradle/wrapper/gradle-wrapper.jar (GitHub Actions / host Gradle needs wrapper bootstrap)."
        }
        if (summary.suspiciousEntries.isNotEmpty()) {
            issues += "${summary.suspiciousEntries.size} suspicious file/script pattern(s) flagged by scanner."
        }
        if (summary.hasAndroidManifest && compileSdk != null && compileSdk < 33) {
            issues += "compileSdk ($compileSdk) is outdated for modern Play policy targets (35+)."
        }

        val detectedKind = when {
            summary.hasAndroidManifest && summary.hasKotlinSources -> "Android Kotlin"
            summary.hasAndroidManifest && summary.hasJavaSources -> "Android Java"
            summary.hasNativeSources && !summary.hasAndroidManifest -> "Native C/C++"
            summary.hasPackageJson -> "Web / Node.js Framework"
            summary.hasWebEntry -> "Static HTML/CSS/JS Web"
            summary.hasPythonSources -> "Python Script App"
            summary.hasKotlinSources -> "Kotlin JVM"
            summary.hasJavaSources -> "Java JVM"
            else -> "Archive / Generic Workspace"
        }

        val recommendedTarget = when {
            summary.hasAndroidManifest && summary.hasKotlinSources -> BuildTargetType.ANDROID_KOTLIN_APK
            summary.hasAndroidManifest && summary.hasJavaSources -> BuildTargetType.ANDROID_JAVA_APK
            summary.hasNativeSources && nativeConfigs.isNotEmpty() -> BuildTargetType.NATIVE_SO
            summary.hasPackageJson && !summary.hasWebEntry -> BuildTargetType.STATIC_FRAMEWORK_WEB
            summary.hasWebEntry -> BuildTargetType.WEB_WRAPPER_APK
            summary.hasKotlinSources -> BuildTargetType.KOTLIN_JAR
            summary.hasJavaSources -> BuildTargetType.JAVA_JAR
            else -> BuildTargetType.ARCHIVE_PACKAGE
        }

        val compatibleOffline = recommendedTarget.offlineWrapperCapable
        if (!compatibleOffline) {
            issues += "Target '${recommendedTarget.displayName}' requires host/ported compiler toolchain (${recommendedTarget.requiredToolchains.joinToString(", ")})."
        }

        val variants = if (summary.hasAndroidManifest || summary.hasGradleRoot) {
            listOf("debug", "release")
        } else {
            listOf("default")
        }

        return ProjectAnalysisReport(
            projectId = projectId,
            projectName = projectName,
            detectedKind = detectedKind,
            modules = if (modules.isEmpty() && summary.hasAndroidManifest) listOf(":app") else modules.toList(),
            packageName = packageName,
            minSdk = minSdk,
            targetSdk = targetSdk,
            compileSdk = compileSdk,
            usesKotlin = summary.hasKotlinSources,
            usesJava = summary.hasJavaSources,
            usesCompose = usesCompose,
            usesNativeCxx = summary.hasNativeSources,
            hasPackageJson = summary.hasPackageJson,
            declaredDependencies = deps.toList(),
            nativeConfigs = nativeConfigs,
            buildVariants = variants,
            recommendedTarget = recommendedTarget,
            compatibilityIssues = issues,
            compatibleOffline = compatibleOffline
        )
    }
}

/**
 * Engine 05: Constructs an honest 20-step execution plan checking toolchains, offline deps, RAM, and storage.
 */
class BuildPlannerEngine {

    fun createPlan(
        analysis: ProjectAnalysisReport,
        target: BuildTargetType,
        variant: String,
        workflowMode: WorkflowMode,
        caps: DeviceCapabilities,
        toolchains: List<ToolchainDescriptor>,
        missingDependencies: List<String> = emptyList(),
        customStepToggles: Map<String, Boolean> = emptyMap()
    ): BuildPlan {
        val toolMap = toolchains.associateBy { it.id }
        val missingTools = target.requiredToolchains.filter { reqId ->
            val tool = toolMap[reqId]
            tool == null || (tool.status != ToolchainStatus.AVAILABLE_VERIFIED)
        }

        val estimatedRamMb = when (target) {
            BuildTargetType.STATIC_WEB, BuildTargetType.ARCHIVE_PACKAGE -> 48L
            BuildTargetType.APK_SIGN_VERIFY -> 64L
            BuildTargetType.WEB_WRAPPER_APK, BuildTargetType.WEB_WRAPPER_AAB -> 128L
            BuildTargetType.JAVA_JAR, BuildTargetType.KOTLIN_JAR -> 256L
            BuildTargetType.NATIVE_SO -> 512L
            BuildTargetType.STATIC_FRAMEWORK_WEB -> 384L
            else -> 768L
        }
        val minStorageMb = when (target) {
            BuildTargetType.STATIC_WEB, BuildTargetType.ARCHIVE_PACKAGE -> 20L
            BuildTargetType.WEB_WRAPPER_APK, BuildTargetType.WEB_WRAPPER_AAB, BuildTargetType.APK_SIGN_VERIFY -> 50L
            else -> 200L
        }

        val freeStorageMb = caps.internalFreeBytes / (1024L * 1024L)
        val blockers = mutableListOf<String>()
        if (missingTools.isNotEmpty()) {
            blockers += "Missing verified offline toolchain(s): ${missingTools.joinToString(", ")}"
        }
        if (target.hostToolchainRequired && missingDependencies.isNotEmpty()) {
            blockers += "Missing ${missingDependencies.size} offline dependency artifact(s) in local kit repository."
        }
        if (freeStorageMb < minStorageMb) {
            blockers += "Insufficient storage: ${freeStorageMb} MB free, requires at least ${minStorageMb} MB."
        }

        val rawSteps = listOf(
            BuildStepSpec(1, "detect_device", "Detect device capabilities", "device_detection", mandatory = true),
            BuildStepSpec(2, "performance_budget", "Select performance mode & budget", "performance", mandatory = true),
            BuildStepSpec(3, "scan_project", "Scan project directory safely", "project_scanner", mandatory = true),
            BuildStepSpec(4, "analyze_project", "Analyze structure, manifests & configs", "project_analyzer", mandatory = true),
            BuildStepSpec(5, "validate_toolchains", "Check toolchain availability & ABI", "toolchain_manager", mandatory = true),
            BuildStepSpec(6, "resolve_dependencies", "Verify offline dependencies & checksums", "dependency", mandatory = true),
            BuildStepSpec(7, "security_preflight", "Run secret, ZIP & script security scan", "security", mandatory = true),
            BuildStepSpec(8, "build_plan", "Lock build plan & output format", "build_planner", mandatory = true),
            BuildStepSpec(9, "cache_check", "Check SHA-256 incremental cache", "cache", mandatory = false),
            BuildStepSpec(10, "prepare_runtime", "Prepare isolated workspace & runtime", "runtime", mandatory = true),
            BuildStepSpec(11, "compile_sources", "Compile / process project sources", targetEngineId(target), mandatory = true),
            BuildStepSpec(12, "compile_resources", "Process resources & assets", targetEngineId(target), mandatory = true, condition = "IF_ANDROID_OR_WEB"),
            BuildStepSpec(13, "package_output", "Package output artifact (${target.outputExtension})", "artifact", mandatory = true),
            BuildStepSpec(14, "align_archive", "Align archive (4-byte / 4KB page)", "signing", mandatory = false, condition = "IF_APK"),
            BuildStepSpec(15, "sign_artifact", "Sign artifact with selected keystore", "signing", mandatory = false, condition = "IF_SIGNED"),
            BuildStepSpec(16, "verify_artifact", "Verify structure, signatures & checksum", "testing", mandatory = true),
            BuildStepSpec(17, "run_tests", "Run post-build structural tests", "testing", mandatory = false),
            BuildStepSpec(18, "record_diagnostics", "Persist structured logs & exit code", "log_diagnostics", mandatory = true),
            BuildStepSpec(19, "store_artifact", "Index artifact & SHA-256 metadata", "artifact", mandatory = true),
            BuildStepSpec(20, "update_recovery", "Finalize queue & recovery checkpoint", "recovery", mandatory = true)
        ).map { spec ->
            if (workflowMode == WorkflowMode.CUSTOM && !spec.mandatory) {
                val enabled = customStepToggles[spec.stepId] ?: spec.enabled
                spec.copy(enabled = enabled)
            } else {
                spec
            }
        }

        return BuildPlan(
            planId = "plan_${UUID.randomUUID().toString().take(8)}",
            projectId = analysis.projectId,
            target = target,
            variant = variant,
            workflowMode = workflowMode,
            requiredToolchains = target.requiredToolchains,
            missingToolchains = missingTools,
            requiredDependencies = analysis.declaredDependencies,
            missingDependencies = missingDependencies,
            steps = rawSteps,
            estimatedRamMb = estimatedRamMb,
            minRequiredStorageMb = minStorageMb,
            outputFormat = target.outputExtension.removePrefix(".").uppercase(),
            canStartOffline = blockers.isEmpty(),
            blockingReasons = blockers
        )
    }

    private fun targetEngineId(target: BuildTargetType): String = when (target) {
        BuildTargetType.NATIVE_SO -> "native_build"
        BuildTargetType.STATIC_WEB, BuildTargetType.ARCHIVE_PACKAGE, BuildTargetType.STATIC_FRAMEWORK_WEB -> "web_build"
        else -> "android_build"
    }
}
