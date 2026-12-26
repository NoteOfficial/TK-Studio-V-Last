package com.example.buildsystem.core

import java.io.File

/**
 * Core domain models and honest capability contracts for the modular TK Studio Build System.
 * Never fabricates unavailable hardware, missing toolchains, or unverified build results.
 */

enum class PerformanceMode(
    val displayName: String,
    val description: String,
    val ramBudgetFraction: Float,
    val maxWorkerCap: Int,
    val allowParallelTasks: Boolean
) {
    LITE("Lite", "Minimal memory & single worker for low-RAM devices", 0.30f, 1, false),
    BALANCED("Balanced", "Adaptive CPU & memory balance for daily builds", 0.50f, 2, true),
    PERFORMANCE("Performance", "Maximum safe parallelism on high-RAM devices", 0.70f, 4, true),
    THERMAL_SAFE("Thermal Safe", "Throttled single worker when device runs warm", 0.35f, 1, false),
    BATTERY_SAFE("Battery Safe", "Low power draw & conservative caching", 0.35f, 1, false)
}

enum class WorkflowMode(val displayName: String, val description: String) {
    AUTO("Auto Build", "Planner chooses optimal steps and runs preflight + build automatically"),
    MANUAL("Manual Build", "User confirms target, variant, and runs each validated phase"),
    CUSTOM("Full Custom", "Custom task sequence with per-step toggles and failure policy")
}

enum class BuildTargetType(
    val id: String,
    val displayName: String,
    val outputExtension: String,
    val requiredToolchains: List<String>,
    val offlineWrapperCapable: Boolean,
    val hostToolchainRequired: Boolean
) {
    STATIC_WEB("static_web", "HTML / CSS / JS Static Output", ".zip", listOf("zip_packager"), true, false),
    WEB_WRAPPER_APK("web_wrapper_apk", "Web-to-APK Wrapper Bundle", ".apk", listOf("aapt2", "zipalign", "apksigner", "zip_packager"), true, false),
    WEB_WRAPPER_AAB("web_wrapper_aab", "Web-to-AAB Wrapper Bundle", ".aab", listOf("aapt2", "apksigner", "zip_packager"), true, false),
    JAVA_JAR("java_jar", "Java to JAR", ".jar", listOf("javac", "jar_tool"), false, true),
    KOTLIN_JAR("kotlin_jar", "Kotlin / JVM to JAR", ".jar", listOf("kotlinc", "javac", "jar_tool"), false, true),
    ANDROID_JAVA_APK("android_java_apk", "Android Java to APK", ".apk", listOf("javac", "gradle", "android_sdk", "d8", "aapt2", "zipalign", "apksigner"), false, true),
    ANDROID_JAVA_AAB("android_java_aab", "Android Java to AAB", ".aab", listOf("javac", "gradle", "android_sdk", "d8", "aapt2", "bundletool", "apksigner"), false, true),
    ANDROID_KOTLIN_APK("android_kotlin_apk", "Android Kotlin to APK", ".apk", listOf("kotlinc", "javac", "gradle", "android_sdk", "d8", "aapt2", "zipalign", "apksigner"), false, true),
    ANDROID_KOTLIN_AAB("android_kotlin_aab", "Android Kotlin to AAB", ".aab", listOf("kotlinc", "javac", "gradle", "android_sdk", "d8", "aapt2", "bundletool", "apksigner"), false, true),
    ANDROID_LIBRARY_AAR("android_library_aar", "Android Library to AAR", ".aar", listOf("javac", "gradle", "android_sdk", "aapt2"), false, true),
    NATIVE_SO("native_so", "Android C/C++ to .so", ".so", listOf("clang_llvm", "cmake", "ninja", "android_sysroot"), false, true),
    ARCHIVE_PACKAGE("archive_package", "ZIP / Archive Package", ".zip", listOf("zip_packager"), true, false),
    APK_SIGN_VERIFY("apk_sign_verify", "APK Sign & Verify", ".apk", listOf("zipalign", "apksigner"), true, false),
    STATIC_FRAMEWORK_WEB("static_framework_web", "Static Web Framework Build", ".zip", listOf("nodejs_runtime", "zip_packager"), false, true)
}

enum class EngineHealthState {
    ACTIVE,
    PARTIAL,
    GATED,
    WARNING,
    ERROR
}

data class EngineDescriptor(
    val number: Int,
    val id: String,
    val name: String,
    val state: EngineHealthState,
    val summary: String,
    val detail: String
)

data class DeviceCapabilities(
    val androidRelease: String,
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
    val supportedAbis: List<String>,
    val primaryAbi: String,
    val cpuArchitecture: String,
    val cpuCores: Int,
    val totalRamBytes: Long?,
    val availableRamBytes: Long?,
    val lowMemory: Boolean,
    val appMemoryClassMb: Int,
    val appLargeMemoryClassMb: Int,
    val maxJvmHeapBytes: Long,
    val usedJvmHeapBytes: Long,
    val internalFreeBytes: Long,
    val internalTotalBytes: Long,
    val cacheFreeBytes: Long,
    val thermalStatusCode: Int?,
    val thermalStatusLabel: String,
    val batteryPercent: Int?,
    val isCharging: Boolean?,
    val capturedAt: Long = System.currentTimeMillis()
)

data class ResourceBudget(
    val requestedMode: PerformanceMode,
    val effectiveMode: PerformanceMode,
    val ramBudgetMb: Long,
    val maxWorkers: Int,
    val allowParallelTasks: Boolean,
    val incrementalCacheEnabled: Boolean,
    val maxCacheSizeMb: Long,
    val throttledReason: String?
)

data class ScannedProjectSummary(
    val rootDirPath: String,
    val fileCount: Int,
    val totalSizeBytes: Long,
    val indexedFiles: List<String>,
    val hasAndroidManifest: Boolean,
    val manifestPaths: List<String>,
    val hasGradleRoot: Boolean,
    val hasGradleWrapperJar: Boolean,
    val gradleFiles: List<String>,
    val hasKotlinSources: Boolean,
    val hasJavaSources: Boolean,
    val hasNativeSources: Boolean,
    val hasWebEntry: Boolean,
    val hasPackageJson: Boolean,
    val hasPythonSources: Boolean,
    val suspiciousEntries: List<String>
)

data class ProjectAnalysisReport(
    val projectId: String,
    val projectName: String,
    val detectedKind: String,
    val modules: List<String>,
    val packageName: String?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val compileSdk: Int?,
    val usesKotlin: Boolean,
    val usesJava: Boolean,
    val usesCompose: Boolean,
    val usesNativeCxx: Boolean,
    val hasPackageJson: Boolean,
    val declaredDependencies: List<String>,
    val nativeConfigs: List<String>,
    val buildVariants: List<String>,
    val recommendedTarget: BuildTargetType,
    val compatibilityIssues: List<String>,
    val compatibleOffline: Boolean,
    val analyzedAt: Long = System.currentTimeMillis()
)

data class BuildStepSpec(
    val order: Int,
    val stepId: String,
    val title: String,
    val engineId: String,
    val mandatory: Boolean = true,
    val enabled: Boolean = true,
    val condition: String = "ALWAYS"
)

data class BuildPlan(
    val planId: String,
    val projectId: String,
    val target: BuildTargetType,
    val variant: String,
    val workflowMode: WorkflowMode,
    val requiredToolchains: List<String>,
    val missingToolchains: List<String>,
    val requiredDependencies: List<String>,
    val missingDependencies: List<String>,
    val steps: List<BuildStepSpec>,
    val estimatedRamMb: Long,
    val minRequiredStorageMb: Long,
    val outputFormat: String,
    val canStartOffline: Boolean,
    val blockingReasons: List<String>
)

enum class ToolchainStatus {
    AVAILABLE_VERIFIED,
    PARTIAL_ANALYZER_ONLY,
    MISSING,
    INCOMPATIBLE_ABI
}

data class ToolchainDescriptor(
    val id: String,
    val name: String,
    val category: String,
    val version: String,
    val source: String,
    val license: String,
    val abi: String,
    val minAndroidApi: Int,
    val status: ToolchainStatus,
    val sha256: String,
    val executableOnAndroid: Boolean,
    val installedPath: String?,
    val compatibilityNote: String,
    val testStatus: String
)

data class RuntimeExecutionResult(
    val command: List<String>,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean,
    val cancelled: Boolean,
    val durationMs: Long,
    val failureReason: String? = null
) {
    val succeeded: Boolean get() = exitCode == 0 && !timedOut && !cancelled && failureReason == null
}

data class DependencyCheckItem(
    val coordinates: String,
    val ecosystem: String, // MAVEN / NPM
    val version: String,
    val resolvedOffline: Boolean,
    val sha256: String?,
    val localPath: String?,
    val license: String,
    val transitiveDependencies: List<String> = emptyList(),
    val note: String
)

data class DependencyReport(
    val projectId: String,
    val items: List<DependencyCheckItem>,
    val missingCount: Int,
    val allSatisfiedOffline: Boolean,
    val offlineRepoPaths: List<String>,
    val summary: String
)

data class SecurityFinding(
    val severity: String, // CRITICAL, HIGH, MEDIUM, LOW, INFO
    val category: String,
    val filePath: String,
    val line: Int?,
    val message: String
)

data class SecurityAuditReport(
    val projectId: String,
    val riskLevel: String, // LOW, MEDIUM, HIGH, CRITICAL
    val findings: List<SecurityFinding>,
    val permissionsFound: List<String>,
    val secretHits: Int,
    val scriptWarnings: Int,
    val unsafeZipEntries: Int,
    val isolationNotice: String,
    val scannedAt: Long = System.currentTimeMillis()
)

data class TestAssertionResult(
    val testName: String,
    val passed: Boolean,
    val detail: String
)

data class ArtifactTestReport(
    val targetPath: String,
    val targetKind: String,
    val executed: Boolean,
    val allPassed: Boolean,
    val checks: List<TestAssertionResult>,
    val executedAt: Long = System.currentTimeMillis()
)

data class BuildDiagnosticLine(
    val level: String, // INFO, WARN, ERROR, STEP, EXIT
    val category: String,
    val message: String,
    val filePath: String? = null,
    val lineNumber: Int? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class BuildJobResult(
    val jobId: String,
    val projectId: String,
    val projectName: String,
    val target: BuildTargetType,
    val variant: String,
    val workflowMode: WorkflowMode,
    val status: String, // COMPLETED, FAILED, BLOCKED, CANCELLED, INTERRUPTED
    val startedAt: Long,
    val finishedAt: Long,
    val outputPath: String?,
    val outputSha256: String?,
    val outputSizeBytes: Long,
    val exitCode: Int,
    val signatureVerified: Boolean,
    val summaryMessage: String,
    val blockingReasons: List<String>,
    val diagnostics: List<BuildDiagnosticLine>,
    val testReport: ArtifactTestReport?
)

data class StoredArtifactInfo(
    val id: String,
    val jobId: String,
    val projectId: String,
    val projectName: String,
    val kind: String, // APK, AAB, JAR, AAR, ZIP, WEB, SO
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val signatureVerified: Boolean,
    val versionLabel: String,
    val createdAt: Long
)

data class RecoveryEntry(
    val id: String,
    val jobId: String,
    val projectId: String,
    val projectName: String,
    val previousStatus: String,
    val recoveryStatus: String, // NEEDS_REVIEW, CLEANED, RETRY_READY
    val reason: String,
    val tempBytesCleaned: Long,
    val detectedAt: Long
)

data class OfflineKitComponent(
    val id: String,
    val name: String,
    val category: String,
    val version: String,
    val provenance: String,
    val license: String,
    val architecture: String,
    val minAndroidApi: Int,
    val compatibility: String,
    val expectedSha256: String,
    val status: String, // VERIFIED_ON_DEVICE, NOT_BUNDLED_REQUIRES_PORT, INSTALLED_AND_VERIFIED, CHECKSUM_MISMATCH
    val testStatus: String,
    val relativePath: String
)

data class OfflineKitReport(
    val kitVersion: String,
    val kitRootPath: String,
    val components: List<OfflineKitComponent>,
    val verifiedCount: Int,
    val missingCount: Int,
    val mismatchCount: Int,
    val summary: String
)
