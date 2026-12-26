package com.example.buildsystem.controller

import android.content.Context
import com.example.buildsystem.core.ArtifactTestReport
import com.example.buildsystem.core.BuildDiagnosticLine
import com.example.buildsystem.core.BuildJobResult
import com.example.buildsystem.core.BuildPlan
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.BuildTargetType
import com.example.buildsystem.core.DependencyReport
import com.example.buildsystem.core.DeviceCapabilities
import com.example.buildsystem.core.EngineDescriptor
import com.example.buildsystem.core.EngineHealthState
import com.example.buildsystem.core.OfflineKitReport
import com.example.buildsystem.core.PerformanceMode
import com.example.buildsystem.core.ProjectAnalysisReport
import com.example.buildsystem.core.ResourceBudget
import com.example.buildsystem.core.SecurityAuditReport
import com.example.buildsystem.core.ToolchainDescriptor
import com.example.buildsystem.core.ToolchainStatus
import com.example.buildsystem.core.WorkflowMode
import com.example.buildsystem.data.BuildArtifactEntity
import com.example.buildsystem.data.BuildCacheRecordEntity
import com.example.buildsystem.data.BuildJobEntity
import com.example.buildsystem.data.BuildLogEntity
import com.example.buildsystem.data.BuildRecoveryEntity
import com.example.buildsystem.data.BuildStepEntity
import com.example.buildsystem.data.BuildSystemDao
import com.example.buildsystem.data.DependencyEntity
import com.example.buildsystem.data.DeviceProfileEntity
import com.example.buildsystem.data.SecurityReportEntity
import com.example.buildsystem.data.ToolchainEntity
import com.example.buildsystem.engines.AndroidBuildEngine
import com.example.buildsystem.engines.ArtifactEngine
import com.example.buildsystem.engines.BuildPlannerEngine
import com.example.buildsystem.engines.CacheEngine
import com.example.buildsystem.engines.DependencyEngine
import com.example.buildsystem.engines.DeviceDetectionEngine
import com.example.buildsystem.engines.LogDiagnosticsEngine
import com.example.buildsystem.engines.NativeBuildEngine
import com.example.buildsystem.engines.PerformanceEngine
import com.example.buildsystem.engines.ProjectAnalyzerEngine
import com.example.buildsystem.engines.ProjectScannerEngine
import com.example.buildsystem.engines.RecoveryEngine
import com.example.buildsystem.engines.RuntimeEngine
import com.example.buildsystem.engines.SchedulerEngine
import com.example.buildsystem.engines.SecurityEngine
import com.example.buildsystem.engines.SigningEngine
import com.example.buildsystem.engines.TestingEngine
import com.example.buildsystem.engines.ToolchainManagerEngine
import com.example.buildsystem.engines.WebBuildEngine
import com.example.buildsystem.engines.WorkflowEngine
import com.example.buildsystem.offlinekit.OfflineKitManager
import com.example.data.db.StudioDatabase
import com.example.data.tkgit.TkGitBuildService
import com.example.model.SigningKeyInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Unified orchestrator wiring all 20 modular Build System engines, Offline Kit verification,
 * Room v4 persistence, and Play-compliant Foreground Service notifications.
 */
class TkBuildSystemController(
    private val context: Context,
    private val database: StudioDatabase = StudioDatabase.getInstance(context)
) {
    private val buildsRootDir = File(context.filesDir, "tkstudio/builds").apply { mkdirs() }
    private val cacheRootDir = File(context.filesDir, "tkstudio/apk_cache").apply { mkdirs() }
    private val keysDir = File(context.filesDir, "tkstudio/signing_keys").apply { mkdirs() }

    val offlineKitManager = OfflineKitManager(context)
    val dao: BuildSystemDao = database.buildSystemDao()

    // All 20 modular engines
    val deviceDetectionEngine = DeviceDetectionEngine(context)          // 01
    val performanceEngine = PerformanceEngine()                         // 02
    val projectScannerEngine = ProjectScannerEngine()                   // 03
    val projectAnalyzerEngine = ProjectAnalyzerEngine()                 // 04
    val buildPlannerEngine = BuildPlannerEngine()                       // 05
    val toolchainManagerEngine = ToolchainManagerEngine(context)        // 06
    val runtimeEngine = RuntimeEngine()                                 // 07
    val androidBuildEngine = AndroidBuildEngine(buildsRootDir)          // 08
    val nativeBuildEngine = NativeBuildEngine()                         // 09
    val webBuildEngine = WebBuildEngine(buildsRootDir)                  // 10
    val dependencyEngine = DependencyEngine(offlineKitManager.kitRootDir) // 11
    val workflowEngine = WorkflowEngine()                               // 12
    val schedulerEngine = SchedulerEngine()                             // 13
    val cacheEngine = CacheEngine(cacheRootDir)                         // 14
    val signingEngine = SigningEngine(keysDir)                          // 15
    val securityEngine = SecurityEngine()                               // 16
    val testingEngine = TestingEngine(signingEngine, nativeBuildEngine) // 17
    val logDiagnosticsEngine = LogDiagnosticsEngine()                   // 18
    val artifactEngine = ArtifactEngine(buildsRootDir)                  // 19
    val recoveryEngine = RecoveryEngine(buildsRootDir)                  // 20

    val jobsFlow: Flow<List<BuildJobEntity>> = dao.observeBuildJobs()
    val artifactsFlow: Flow<List<BuildArtifactEntity>> = dao.observeArtifacts()
    val recoveryFlow: Flow<List<BuildRecoveryEntity>> = dao.observeRecoveryEntries()

    fun getEngineMatrix(
        caps: DeviceCapabilities,
        budget: ResourceBudget,
        toolchains: List<ToolchainDescriptor>,
        offlineKit: OfflineKitReport?
    ): List<EngineDescriptor> {
        val verifiedTools = toolchains.count { it.status == ToolchainStatus.AVAILABLE_VERIFIED }
        val missingTools = toolchains.count { it.status == ToolchainStatus.MISSING }
        val kitSummary = offlineKit?.summary ?: "Tap Verify Kit to inspect manifests."
        return listOf(
            EngineDescriptor(1, "device_detection", "Device Detection Engine", EngineHealthState.ACTIVE,
                "Android ${caps.androidRelease} (API ${caps.sdkInt}) • ${caps.primaryAbi}",
                "${caps.cpuCores} cores • Thermal: ${caps.thermalStatusLabel}"),
            EngineDescriptor(2, "performance", "Performance Engine", if (budget.throttledReason != null) EngineHealthState.WARNING else EngineHealthState.ACTIVE,
                "${budget.effectiveMode.displayName} • ${budget.maxWorkers} worker(s)",
                budget.throttledReason ?: "RAM budget: ${budget.ramBudgetMb} MB • Cache cap: ${budget.maxCacheSizeMb} MB"),
            EngineDescriptor(3, "project_scanner", "Project Scanner Engine", EngineHealthState.ACTIVE,
                "Ready • Zip-Slip & Bomb guards active",
                "Max ${BuildSystemSecurity.MAX_ZIP_ENTRIES} entries / 512 MB uncompressed ceiling."),
            EngineDescriptor(4, "project_analyzer", "Project Analyzer Engine", EngineHealthState.ACTIVE,
                "Manifest, Gradle, CMake & package.json parser",
                "Extracts modules, SDKs, deps, native configs & variants."),
            EngineDescriptor(5, "build_planner", "Build Planner Engine", EngineHealthState.ACTIVE,
                "20-step planner & honest preflight gate",
                "Verifies toolchains, offline deps, RAM & storage before launch."),
            EngineDescriptor(6, "toolchain_manager", "Toolchain Manager Engine", EngineHealthState.PARTIAL,
                "$verifiedTools verified built-in • $missingTools host toolchains missing",
                "Pure-Kotlin AAPT2/ZipAlign/Signer/ZIP active; javac/kotlinc/clang/node absent."),
            EngineDescriptor(7, "runtime", "Runtime Engine", EngineHealthState.ACTIVE,
                "ProcessBuilder + ABI check + timeout guard",
                "Refuses incompatible ELF ABIs & non-executable W^X binaries."),
            EngineDescriptor(8, "android_build", "Android Build Engine", EngineHealthState.PARTIAL,
                "Web-Wrapper APK/AAB active • Native Gradle gated",
                "Uses pure-Kotlin AAPT2/DEX/ZipAlign/Signer; blocks uncompiled Java/Kotlin APK."),
            EngineDescriptor(9, "native_build", "Native Build Engine", EngineHealthState.GATED,
                "ELF .so inspector active • C/C++ compile gated",
                "Requires Android Clang/LLVM, CMake, Ninja & sysroot."),
            EngineDescriptor(10, "web_build", "Web Build Engine", EngineHealthState.ACTIVE,
                "Static HTML/CSS/JS & ZIP packager active",
                "Framework builds (Next.js/Vite) gated behind Node.js runtime."),
            EngineDescriptor(11, "dependency", "Dependency Engine", EngineHealthState.ACTIVE,
                "Offline Maven & npm repository scanner",
                "Checks local SHA-256 artifacts; halts on missing offline deps."),
            EngineDescriptor(12, "workflow", "Workflow Engine", EngineHealthState.ACTIVE,
                "Auto, Manual & Full Custom sequencing",
                "Conditional rules & mandatory-step failure short-circuit."),
            EngineDescriptor(13, "scheduler", "Scheduler Engine", EngineHealthState.ACTIVE,
                "Bounded queue (${budget.maxWorkers} max active) + cancel",
                "Tracks priority order & active coroutine jobs."),
            EngineDescriptor(14, "cache", "Cache Engine", EngineHealthState.ACTIVE,
                "SHA-256 incremental diff & cap (${budget.maxCacheSizeMb} MB)",
                "Current cache size: ${cacheEngine.cacheDirectorySize() / 1024L} KB"),
            EngineDescriptor(15, "signing", "Signing Engine", EngineHealthState.ACTIVE,
                "v1/v2/v3 APK & AAB signing + verify",
                "Zero password logging & no silent key substitution."),
            EngineDescriptor(16, "security", "Security Engine", EngineHealthState.ACTIVE,
                "Secret, permission & script audit active",
                "Sandboxed workspace • zero dynamic executable downloads."),
            EngineDescriptor(17, "testing", "Testing Engine", EngineHealthState.ACTIVE,
                "APK, AAB, JAR, AAR, ZIP & ELF .so verifier",
                "Structural integrity, alignment, signature & SHA-256 checks."),
            EngineDescriptor(18, "log_diagnostics", "Log & Diagnostics Engine", EngineHealthState.ACTIVE,
                "Structured collector + file:line parser",
                "Redacts tokens/passwords automatically before storage/export."),
            EngineDescriptor(19, "artifact", "Artifact Engine", EngineHealthState.ACTIVE,
                "Indexed builds under filesDir/tkstudio/builds",
                "${artifactEngine.listDiskArtifacts().size} artifact file(s) on disk."),
            EngineDescriptor(20, "recovery", "Recovery Engine", EngineHealthState.ACTIVE,
                "Interrupted build guard & staging cleanup",
                "$kitSummary")
        )
    }

    suspend fun inspectEnvironmentAndPersist(requestedMode: PerformanceMode = PerformanceMode.BALANCED): Triple<DeviceCapabilities, ResourceBudget, List<ToolchainDescriptor>> =
        withContext(Dispatchers.IO) {
            val caps = deviceDetectionEngine.detectCapabilities()
            val budget = performanceEngine.calculateBudget(caps, requestedMode)
            val tools = toolchainManagerEngine.inspectToolchains()

            runCatching {
                dao.upsertDeviceProfile(
                    DeviceProfileEntity(
                        id = "current",
                        androidRelease = caps.androidRelease,
                        sdkInt = caps.sdkInt,
                        model = "${caps.manufacturer} ${caps.model}".trim(),
                        primaryAbi = caps.primaryAbi,
                        cpuCores = caps.cpuCores,
                        totalRamBytes = caps.totalRamBytes,
                        availableRamBytes = caps.availableRamBytes,
                        internalFreeBytes = caps.internalFreeBytes,
                        thermalStatusLabel = caps.thermalStatusLabel,
                        batteryPercent = caps.batteryPercent,
                        isCharging = caps.isCharging,
                        effectivePerformanceMode = budget.effectiveMode.name,
                        capturedAt = caps.capturedAt
                    )
                )
                val now = System.currentTimeMillis()
                dao.upsertToolchains(
                    tools.map {
                        ToolchainEntity(
                            id = it.id,
                            name = it.name,
                            category = it.category,
                            version = it.version,
                            license = it.license,
                            abi = it.abi,
                            status = it.status.name,
                            executableOnAndroid = it.executableOnAndroid,
                            sha256 = it.sha256,
                            testStatus = it.testStatus,
                            note = it.compatibilityNote,
                            checkedAt = now
                        )
                    }
                )
            }
            Triple(caps, budget, tools)
        }

    suspend fun recoverInterruptedJobsOnStartup(): Int = withContext(Dispatchers.IO) {
        val cleanedBytes = recoveryEngine.detectAndCleanupOrphanedStaging()
        val incomplete = runCatching { dao.getIncompleteJobs() }.getOrDefault(emptyList())
        incomplete.forEach { job ->
            val updated = job.copy(
                status = "INTERRUPTED",
                exitCode = -1,
                summaryMessage = "Interrupted before completion; never marked successful.",
                finishedAt = System.currentTimeMillis()
            )
            dao.upsertJob(updated)
            val rec = recoveryEngine.createInterruptedEntry(
                jobId = job.jobId,
                projectId = job.projectId,
                projectName = job.projectName,
                previousStatus = job.status,
                tempBytesCleaned = cleanedBytes
            )
            dao.upsertRecoveryEntry(
                BuildRecoveryEntity(
                    recoveryId = rec.id,
                    jobId = rec.jobId,
                    projectId = rec.projectId,
                    projectName = rec.projectName,
                    previousStatus = rec.previousStatus,
                    recoveryStatus = rec.recoveryStatus,
                    reason = rec.reason,
                    tempBytesCleaned = rec.tempBytesCleaned,
                    detectedAt = rec.detectedAt
                )
            )
        }
        incomplete.size
    }

    suspend fun preflightProject(
        projectDir: File,
        projectId: String,
        projectName: String,
        target: BuildTargetType,
        variant: String,
        workflowMode: WorkflowMode,
        requestedPerfMode: PerformanceMode,
        customStepToggles: Map<String, Boolean> = emptyMap()
    ): PreflightBundle = withContext(Dispatchers.IO) {
        val (caps, budget, tools) = inspectEnvironmentAndPersist(requestedPerfMode)
        val scan = projectScannerEngine.scanDirectory(projectDir)
        val analysis = projectAnalyzerEngine.analyze(projectId, projectName, scan)
        val deps = dependencyEngine.checkOfflineDependencies(analysis)
        val security = securityEngine.auditProject(projectId, scan)
        val missingCoords = deps.items.filter { !it.resolvedOffline }.map { it.coordinates }
        val plan = buildPlannerEngine.createPlan(
            analysis = analysis,
            target = target,
            variant = variant,
            workflowMode = workflowMode,
            caps = caps,
            toolchains = tools,
            missingDependencies = missingCoords,
            customStepToggles = customStepToggles
        )

        runCatching {
            val now = System.currentTimeMillis()
            dao.clearProjectDependencies(projectId)
            dao.upsertDependencies(
                deps.items.map { item ->
                    DependencyEntity(
                        cacheId = "$projectId:${item.coordinates}",
                        projectId = projectId,
                        coordinates = item.coordinates,
                        ecosystem = item.ecosystem,
                        version = item.version,
                        resolvedOffline = item.resolvedOffline,
                        sha256 = item.sha256,
                        note = item.note,
                        checkedAt = now
                    )
                }
            )
            dao.upsertSecurityReport(
                SecurityReportEntity(
                    reportId = "sec_$projectId",
                    projectId = projectId,
                    riskLevel = security.riskLevel,
                    secretHits = security.secretHits,
                    scriptWarnings = security.scriptWarnings,
                    unsafeZipEntries = security.unsafeZipEntries,
                    permissionsCsv = security.permissionsFound.joinToString(","),
                    findingsSummary = "${security.findings.size} finding(s) • Risk: ${security.riskLevel}",
                    scannedAt = now
                )
            )
        }

        PreflightBundle(caps, budget, analysis, deps, security, plan, tools)
    }

    suspend fun executeBuild(
        projectDir: File,
        projectId: String,
        projectName: String,
        packageName: String,
        target: BuildTargetType,
        variant: String,
        workflowMode: WorkflowMode,
        requestedPerfMode: PerformanceMode,
        selectedKey: SigningKeyInfo? = null,
        signingPassword: String? = null,
        customStepToggles: Map<String, Boolean> = emptyMap(),
        useForegroundService: Boolean = false,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): BuildJobResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val jobId = "job_${UUID.randomUUID().toString().take(8)}"
        val diag = mutableListOf<BuildDiagnosticLine>()
        val stepEntities = mutableListOf<BuildStepEntity>()

        schedulerEngine.enqueue(jobId, projectId)
        schedulerEngine.updateStatus(jobId, "RUNNING")
        if (useForegroundService) {
            TkGitBuildService.resetCancelSignal()
            TkGitBuildService.startOrUpdate(context, "TK Build: $projectName", "Running preflight checks...", 10)
        }

        runCatching {
            dao.upsertJob(
                BuildJobEntity(
                    jobId = jobId,
                    projectId = projectId,
                    projectName = projectName,
                    targetId = target.id,
                    variant = variant,
                    workflowMode = workflowMode.name,
                    status = "RUNNING",
                    exitCode = -1,
                    outputPath = null,
                    outputSha256 = null,
                    outputSizeBytes = 0L,
                    signatureVerified = false,
                    summaryMessage = "Running...",
                    blockingReasons = "",
                    startedAt = started,
                    finishedAt = started
                )
            )
        }

        try {
            onProgress("Running 20-engine preflight...", 20)
            val preflight = preflightProject(
                projectDir = projectDir,
                projectId = projectId,
                projectName = projectName,
                target = target,
                variant = variant,
                workflowMode = workflowMode,
                requestedPerfMode = requestedPerfMode,
                customStepToggles = customStepToggles
            )
            diag += BuildDiagnosticLine("INFO", "DEVICE", "Android ${preflight.capabilities.androidRelease} • Mode: ${preflight.budget.effectiveMode.displayName}")
            diag += BuildDiagnosticLine("INFO", "ANALYZER", "Detected: ${preflight.analysis.detectedKind} • ${preflight.analysis.declaredDependencies.size} dep(s)")
            diag += BuildDiagnosticLine("INFO", "SECURITY", "Risk: ${preflight.security.riskLevel} • Secrets: ${preflight.security.secretHits}")

            val (cacheEval, _) = cacheEngine.evaluateIncrementalDiff(projectId, projectDir, emptyMap())
            runCatching {
                dao.upsertBuildCache(
                    BuildCacheRecordEntity(
                        cacheKey = cacheEval.cacheKey,
                        projectId = projectId,
                        changedFiles = cacheEval.changedFiles,
                        unchangedFiles = cacheEval.unchangedFiles,
                        invalidEntriesRemoved = cacheEval.invalidEntriesRemoved,
                        totalCacheBytes = cacheEval.totalCacheBytes,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            cacheEngine.enforceSizeCap(preflight.budget.maxCacheSizeMb * 1024L * 1024L)

            val executableSteps = workflowEngine.filterExecutableSteps(
                steps = preflight.plan.steps,
                workflowMode = workflowMode,
                isApkTarget = target.outputExtension == ".apk",
                isSignedTarget = target.outputExtension == ".apk" || target.outputExtension == ".aab",
                isAndroidOrWeb = target != BuildTargetType.NATIVE_SO
            )

            if (!preflight.plan.canStartOffline) {
                val blockedReason = preflight.plan.blockingReasons.joinToString(" | ")
                diag += BuildDiagnosticLine("ERROR", "PLANNER", "Build blocked honestly: $blockedReason")
                executableSteps.forEach { s ->
                    stepEntities += BuildStepEntity(
                        stepRecordId = "${jobId}_${s.order}",
                        jobId = jobId,
                        stepOrder = s.order,
                        stepId = s.stepId,
                        title = s.title,
                        engineId = s.engineId,
                        status = if (s.order <= 8) "COMPLETED" else "BLOCKED",
                        detail = if (s.order <= 8) "Preflight completed" else blockedReason,
                        updatedAt = System.currentTimeMillis()
                    )
                }
                val result = BuildJobResult(
                    jobId = jobId,
                    projectId = projectId,
                    projectName = projectName,
                    target = target,
                    variant = variant,
                    workflowMode = workflowMode,
                    status = "BLOCKED",
                    startedAt = started,
                    finishedAt = System.currentTimeMillis(),
                    outputPath = null,
                    outputSha256 = null,
                    outputSizeBytes = 0L,
                    exitCode = 78,
                    signatureVerified = false,
                    summaryMessage = "Blocked honestly: $blockedReason",
                    blockingReasons = preflight.plan.blockingReasons,
                    diagnostics = diag,
                    testReport = null
                )
                persistFinalResult(result, stepEntities)
                schedulerEngine.updateStatus(jobId, "BLOCKED")
                return@withContext result
            }

            if (useForegroundService) {
                TkGitBuildService.startOrUpdate(context, "TK Build: $projectName", "Building ${target.displayName}...", 55)
            }
            onProgress("Executing ${target.displayName}...", 55)
            val vaultDir = File(context.filesDir, "tkstudio/vault")
            val outcome = when (target) {
                BuildTargetType.STATIC_WEB, BuildTargetType.ARCHIVE_PACKAGE, BuildTargetType.STATIC_FRAMEWORK_WEB ->
                    webBuildEngine.buildWebOrArchive(projectDir, projectId, projectName, target)
                BuildTargetType.NATIVE_SO ->
                    nativeBuildEngine.buildNativeBlockedOutcome(projectScannerEngine.scanDirectory(projectDir))
                else ->
                    androidBuildEngine.buildTarget(
                        projectDir = projectDir,
                        projectId = projectId,
                        projectName = projectName,
                        packageName = packageName.ifBlank { preflight.analysis.packageName.orEmpty() },
                        target = target,
                        variant = variant,
                        keysDir = keysDir,
                        signingKey = selectedKey,
                        signingPassword = signingPassword,
                        vaultDir = vaultDir
                    )
            }
            diag += outcome.diagnostics

            onProgress("Running post-build artifact verification...", 85)
            val testReport: ArtifactTestReport? = outcome.outputFile?.let { file ->
                val report = testingEngine.testArtifact(file, preflight.plan.outputFormat)
                report.checks.forEach { chk ->
                    diag += BuildDiagnosticLine(if (chk.passed) "INFO" else "ERROR", "TESTING", "${chk.testName}: ${chk.detail}")
                }
                report
            }

            val finalStatus = when {
                outcome.status != "COMPLETED" -> outcome.status
                testReport != null && !testReport.allPassed -> "FAILED"
                else -> "COMPLETED"
            }

            var outputSha: String? = null
            var outputSize = 0L
            val outFile = outcome.outputFile
            if (outFile != null && outFile.exists() && finalStatus == "COMPLETED") {
                val info = artifactEngine.registerArtifact(
                    jobId = jobId,
                    projectId = projectId,
                    projectName = projectName,
                    file = outFile,
                    kind = preflight.plan.outputFormat,
                    signatureVerified = outcome.signatureVerified
                )
                outputSha = info.sha256
                outputSize = info.sizeBytes
                runCatching {
                    dao.upsertArtifact(
                        BuildArtifactEntity(
                            artifactId = info.id,
                            jobId = info.jobId,
                            projectId = info.projectId,
                            projectName = info.projectName,
                            kind = info.kind,
                            fileName = info.fileName,
                            filePath = info.filePath,
                            sizeBytes = info.sizeBytes,
                            sha256 = info.sha256,
                            signatureVerified = info.signatureVerified,
                            versionLabel = info.versionLabel,
                            createdAt = info.createdAt
                        )
                    )
                }
            }

            executableSteps.forEach { s ->
                stepEntities += BuildStepEntity(
                    stepRecordId = "${jobId}_${s.order}",
                    jobId = jobId,
                    stepOrder = s.order,
                    stepId = s.stepId,
                    title = s.title,
                    engineId = s.engineId,
                    status = finalStatus,
                    detail = if (finalStatus == "COMPLETED") "Verified" else outcome.summary,
                    updatedAt = System.currentTimeMillis()
                )
            }

            val result = BuildJobResult(
                jobId = jobId,
                projectId = projectId,
                projectName = projectName,
                target = target,
                variant = variant,
                workflowMode = workflowMode,
                status = finalStatus,
                startedAt = started,
                finishedAt = System.currentTimeMillis(),
                outputPath = outFile?.takeIf { finalStatus == "COMPLETED" }?.absolutePath,
                outputSha256 = outputSha,
                outputSizeBytes = outputSize,
                exitCode = if (finalStatus == "COMPLETED") 0 else outcome.exitCode.takeIf { it != 0 } ?: 1,
                signatureVerified = outcome.signatureVerified && finalStatus == "COMPLETED",
                summaryMessage = if (finalStatus == "COMPLETED") outcome.summary else "Build failed/blocked: ${outcome.summary}",
                blockingReasons = if (outcome.status == "BLOCKED") listOf(outcome.summary) else emptyList(),
                diagnostics = diag,
                testReport = testReport
            )
            persistFinalResult(result, stepEntities)
            schedulerEngine.updateStatus(jobId, finalStatus)
            onProgress(result.summaryMessage, 100)
            result
        } catch (ce: CancellationException) {
            diag += BuildDiagnosticLine("WARN", "SCHEDULER", "Build cancelled cleanly.")
            val cancelled = BuildJobResult(
                jobId = jobId,
                projectId = projectId,
                projectName = projectName,
                target = target,
                variant = variant,
                workflowMode = workflowMode,
                status = "CANCELLED",
                startedAt = started,
                finishedAt = System.currentTimeMillis(),
                outputPath = null,
                outputSha256 = null,
                outputSizeBytes = 0L,
                exitCode = 130,
                signatureVerified = false,
                summaryMessage = "Build cancelled by user.",
                blockingReasons = emptyList(),
                diagnostics = diag,
                testReport = null
            )
            persistFinalResult(cancelled, stepEntities)
            schedulerEngine.updateStatus(jobId, "CANCELLED")
            cancelled
        } finally {
            if (useForegroundService) {
                TkGitBuildService.stop(context)
            }
        }
    }

    private suspend fun persistFinalResult(result: BuildJobResult, steps: List<BuildStepEntity>) {
        runCatching {
            dao.upsertJob(
                BuildJobEntity(
                    jobId = result.jobId,
                    projectId = result.projectId,
                    projectName = result.projectName,
                    targetId = result.target.id,
                    variant = result.variant,
                    workflowMode = result.workflowMode.name,
                    status = result.status,
                    exitCode = result.exitCode,
                    outputPath = result.outputPath,
                    outputSha256 = result.outputSha256,
                    outputSizeBytes = result.outputSizeBytes,
                    signatureVerified = result.signatureVerified,
                    summaryMessage = result.summaryMessage,
                    blockingReasons = result.blockingReasons.joinToString(" | "),
                    startedAt = result.startedAt,
                    finishedAt = result.finishedAt
                )
            )
            if (steps.isNotEmpty()) dao.upsertSteps(steps)
            if (result.diagnostics.isNotEmpty()) {
                dao.insertLogs(
                    result.diagnostics.map { d ->
                        BuildLogEntity(
                            jobId = result.jobId,
                            level = d.level,
                            category = d.category,
                            message = BuildSystemSecurity.redactSecrets(d.message),
                            filePath = d.filePath,
                            lineNumber = d.lineNumber,
                            timestamp = d.timestamp
                        )
                    }
                )
            }
        }
    }

    data class PreflightBundle(
        val capabilities: DeviceCapabilities,
        val budget: ResourceBudget,
        val analysis: ProjectAnalysisReport,
        val dependencies: DependencyReport,
        val security: SecurityAuditReport,
        val plan: BuildPlan,
        val toolchains: List<ToolchainDescriptor>
    )
}
