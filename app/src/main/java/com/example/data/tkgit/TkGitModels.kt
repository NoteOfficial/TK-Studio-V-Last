package com.example.data.tkgit

import com.example.model.BuildOutputFormat

enum class TkGitBuildMode(val label: String, val description: String) {
    AUTOMATIC("Automatic", "Auto-detects project type, enforces real toolchain checks, builds Web/Next/Python locally & routes Gradle/Compose projects to GitHub Actions CI"),
    MANUAL("Manual", "Choose target module, Debug/Release variant, signing keystore, and build options"),
    ADVANCED("Advanced", "Full control over Gradle task hints, SDK targets, strict offline mode, QA & AST fallback")
}

enum class TkGitVariant(val label: String) {
    DEBUG("Debug"),
    RELEASE("Release")
}

enum class TkGitOfflineReadiness(val label: String, val shortNote: String) {
    READY_FOR_OFFLINE_BUILD("READY FOR OFFLINE BUILD", "All required local components and assets are present for offline build."),
    PARTIALLY_READY("PARTIALLY READY", "Local analyzers, resource/signing & AST engines ready; upstream Gradle/Maven tools absent."),
    MISSING_REQUIRED_COMPONENTS("MISSING REQUIRED COMPONENTS", "Required dependencies, keystore, or SDK entries are missing locally."),
    INCOMPATIBLE_TOOLCHAIN("INCOMPATIBLE TOOLCHAIN", "Project toolchain or Android platform sandbox cannot execute requested build natively.")
}

enum class TkGitBuildTypeKind(val label: String) {
    KOTLIN_ANDROID("Kotlin Android"),
    JAVA_ANDROID("Java Android"),
    MIXED_KOTLIN_JAVA("Mixed Kotlin + Java"),
    MULTI_MODULE_GRADLE("Multi-Module Gradle"),
    ANDROID_LIBRARY("Android Library"),
    NATIVE_NDK("Native C/C++ (NDK)"),
    WEB_TO_APK("Web / HTML5 APK"),
    BLANK_OR_CUSTOM("Workspace / Custom")
}

data class TkGitModuleInfo(
    val gradlePath: String, // e.g. ":app"
    val directoryRelPath: String,
    val isApplication: Boolean,
    val isLibrary: Boolean,
    val usesKotlinDsl: Boolean,
    val namespaceOrAppId: String?,
    val compileSdk: Int?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val versionName: String?,
    val versionCode: Int?,
    val buildTypes: List<String>,
    val productFlavors: List<String>,
    val signingConfigs: List<String>,
    val declaredDependencies: List<String>,
    val declaredPlugins: List<String>,
    val kotlinFileCount: Int,
    val javaFileCount: Int,
    val xmlResourceCount: Int,
    val assetFileCount: Int,
    val hasNativeCode: Boolean
)

data class TkGitProjectAnalysis(
    val projectId: String,
    val projectName: String,
    val projectRootPath: String,
    val buildTypeKind: TkGitBuildTypeKind,
    val gradleDslLabel: String, // "Kotlin DSL (.kts)", "Groovy (.gradle)", "No Gradle Files"
    val hasGradleWrapper: Boolean,
    val gradleWrapperVersion: String?,
    val hasVersionCatalog: Boolean,
    val agpVersion: String?,
    val kotlinPluginVersion: String?,
    val requiredJavaVersion: String?,
    val modules: List<TkGitModuleInfo>,
    val mainAppModule: String?,
    val isMultiModule: Boolean,
    val hasAndroidManifest: Boolean,
    val manifestPackageId: String?,
    val manifestPermissions: List<String>,
    val totalKotlinFiles: Int,
    val totalJavaFiles: Int,
    val totalXmlFiles: Int,
    val totalAssetFiles: Int,
    val hasNativeNdk: Boolean,
    val isOnDeviceUiAstSupported: Boolean,
    val isOnDeviceWebApkSupported: Boolean,
    val requiresUpstreamGradleDaemon: Boolean,
    val securityWarnings: List<String>,
    val analyzedAt: Long,
    val externalFrameworkImports: List<String> = emptyList()
)

data class TkGitToolchainSlot(
    val id: String,
    val title: String,
    val category: String,
    val requiredByProject: String,
    val installedVersion: String,
    val status: String, // AVAILABLE, PARTIAL, MISSING, INCOMPATIBLE
    val executableOnDevice: Boolean,
    val sourcePath: String,
    val detail: String,
    val licenseNotice: String
)

data class TkGitCompatibilityRow(
    val componentPair: String,
    val expectedSpec: String,
    val detectedSpec: String,
    val compatible: Boolean,
    val explanation: String
)

data class TkGitDependencyStatus(
    val coordinate: String,
    val sourceModule: String,
    val cachedLocally: Boolean,
    val cachePath: String?,
    val conflictNote: String? = null
)

data class TkGitToolchainAuditReport(
    val readiness: TkGitOfflineReadiness,
    val slots: List<TkGitToolchainSlot>,
    val compatibilityMatrix: List<TkGitCompatibilityRow>,
    val declaredPlugins: List<TkGitDependencyStatus>,
    val declaredDependencies: List<TkGitDependencyStatus>,
    val missingDependencies: List<String>,
    val versionConflicts: List<String>,
    val offlineSummary: String,
    val platformBlockerDetail: String?
)

enum class TkGitStageState { PENDING, RUNNING, COMPLETED, FAILED, CANCELLED, SKIPPED }

data class TkGitWorkflowStage(
    val stepIndex: Int,
    val name: String,
    val gradleTaskHint: String,
    val state: TkGitStageState,
    val durationMs: Long = 0L,
    val detail: String = ""
)

enum class TkGitRepairTier(val label: String) {
    SAFE_AUTO_FIX("Safe Auto Fix"),
    APPROVAL_REQUIRED("Approval Required"),
    MANUAL_REPAIR("Manual Repair")
}

data class TkGitErrorDiagnostic(
    val id: String,
    val category: String,
    val message: String,
    val sourceFile: String?,
    val lineNumber: Int?,
    val gradleTask: String?,
    val possibleCause: String,
    val recommendedSolution: String
)

data class TkGitRepairProposal(
    val id: String,
    val tier: TkGitRepairTier,
    val title: String,
    val summary: String,
    val targetFileRelPath: String?,
    val originalSnippet: String,
    val patchedSnippet: String,
    val canApplyInApp: Boolean
)

data class TkGitApkVerificationResult(
    val apkPath: String,
    val fileExists: Boolean,
    val fileSizeBytes: Long,
    val structureValid: Boolean,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val isZipAligned: Boolean,
    val signingVerified: Boolean,
    val signingSchemes: List<String>,
    val certFingerprints: List<String>,
    val apkSha256: String,
    val notes: List<String>
) {
    val allPassed: Boolean
        get() = fileExists && fileSizeBytes > 0L && structureValid && signingVerified && isZipAligned
}

data class TkGitKeystoreProfile(
    val id: String,
    val alias: String,
    val fileName: String,
    val format: String, // TKKEY_VAULT, PKCS12, JKS, BKS
    val algorithm: String,
    val keySize: Int,
    val commonName: String,
    val sha256Fingerprint: String,
    val createdAt: Long,
    val isDebugProfile: Boolean = false
)

data class TkGitBuildConfig(
    val mode: TkGitBuildMode = TkGitBuildMode.AUTOMATIC,
    val variant: TkGitVariant = TkGitVariant.DEBUG,
    val selectedModule: String = ":app",
    val selectedTask: String = "assembleDebug",
    val selectedFlavor: String = "default",
    val selectedKeystoreId: String? = null,
    val strictOfflineMode: Boolean = true,
    val allowOnDeviceUiAstFallback: Boolean = false,
    val runUnitTestPrecheck: Boolean = false,
    val runLintPrecheck: Boolean = false,
    val overrideMinSdk: Int? = null,
    val overrideTargetSdk: Int? = null,
    val customFlags: String = "--offline",
    val outputFormat: BuildOutputFormat = BuildOutputFormat.APK,
    val signingSchemes: com.example.model.SigningSchemeSelection = com.example.model.SigningSchemeSelection()
)

data class TkGitBuildExecutionResult(
    val buildId: String,
    val projectId: String,
    val projectName: String,
    val variant: TkGitVariant,
    val mode: TkGitBuildMode,
    val success: Boolean,
    val blockedByPlatformLimit: Boolean,
    val cancelled: Boolean,
    val startedAt: Long,
    val durationMs: Long,
    val stages: List<TkGitWorkflowStage>,
    val logs: List<String>,
    val errorDiagnostics: List<TkGitErrorDiagnostic>,
    val repairProposals: List<TkGitRepairProposal>,
    val apkVerification: TkGitApkVerificationResult?,
    val outputApkPath: String?,
    val logFilePath: String?,
    val reportFilePath: String?,
    val gradleVersionUsed: String,
    val jdkRuntimeUsed: String,
    val summaryMessage: String,
    val outputAabPath: String? = null,
    val outputDexZipPath: String? = null
)

data class TkGitTestMatrixEntry(
    val testNumber: Int,
    val title: String,
    val status: String, // PASSED, FAILED, BLOCKED_PLATFORM, READY_TO_RUN
    val expectedResult: String,
    val actualResult: String,
    val verificationNote: String
)

data class TkGitSettings(
    val strictOfflineDefault: Boolean = true,
    val preferUiAstPackagingWhenCompatible: Boolean = false,
    val warnUntrustedGradleScripts: Boolean = true,
    val lowMemoryThrottle: Boolean = false,
    val maxWorkerThreads: Int = 2,
    val autoVerifyAfterSign: Boolean = true
)

data class TkGitUiState(
    val activeSection: Int = 0, // 0=Dashboard, 1=Projects&Analysis, 2=Toolchain&Deps, 3=Security&Keys, 4=Logs&History
    val storageRootPath: String = "",
    val selectedProjectId: String? = null,
    val analysis: TkGitProjectAnalysis? = null,
    val toolchainReport: TkGitToolchainAuditReport? = null,
    val buildConfig: TkGitBuildConfig = TkGitBuildConfig(),
    val buildSettings: TkGitSettings = TkGitSettings(),
    val keystoreProfiles: List<TkGitKeystoreProfile> = emptyList(),
    val isImportingZip: Boolean = false,
    val importStatusText: String = "",
    val isAnalyzing: Boolean = false,
    val isBuilding: Boolean = false,
    val currentStageName: String = "Idle",
    val currentTaskName: String = "",
    val progressPercent: Int = 0,
    val activeStages: List<TkGitWorkflowStage> = emptyList(),
    val consoleLogs: List<String> = emptyList(),
    val buildStartMs: Long = 0L,
    val lastBuildDurationMs: Long = 0L,
    val errorCount: Int = 0,
    val warningCount: Int = 0,
    val lastResult: TkGitBuildExecutionResult? = null,
    val activeVerificationReport: TkGitApkVerificationResult? = null,
    val securityFindings: List<String> = emptyList(),
    val repairProposals: List<TkGitRepairProposal> = emptyList(),
    val activeRepairDiff: TkGitRepairProposal? = null,
    val buildOutputs: List<String> = emptyList(),
    val testMatrixResults: List<TkGitTestMatrixEntry> = emptyList(),
    val pendingUntrustedWarningProjectId: String? = null,
    val diagnosticsReport: com.example.data.BuildDiagnosticsReport? = null,
    val missingBuildFiles: List<String> = emptyList()
)
