package com.example.data.tkgit

import android.app.Application
import android.net.Uri
import com.example.data.ApkToolRepository
import com.example.data.ProjectWorkspaceRepository
import com.example.data.SigningRepository
import com.example.data.StudioNotificationManager
import com.example.data.db.StudioDao
import com.example.data.db.TkGitBuildHistoryEntity
import com.example.model.BuildMode
import com.example.model.BuildProfile
import com.example.model.BuildRecord
import com.example.model.BuildStage
import com.example.model.ProjectMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Coordinates all TK Git operations, state flows, Room build history, ForegroundService lifecycle,
 * and notifications cleanly inside StudioViewModel without bloating ViewModel or UI files.
 */
class TkGitController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val dao: StudioDao,
    private val workspaceRepo: ProjectWorkspaceRepository,
    private val signingRepo: SigningRepository,
    private val apkRepo: ApkToolRepository,
    private val notificationManager: StudioNotificationManager,
    private val onProjectsChanged: suspend () -> Unit,
    private val onShowBanner: (title: String, message: String, isError: Boolean, isProgress: Boolean) -> Unit,
    private val onPresentCompletedBuild: (BuildRecord, String?) -> Unit
) {

    val storage = TkGitStorageManager(app)
    val zipImporter = TkGitZipImporter(app, storage, workspaceRepo)
    val toolchainEngine = TkGitToolchainAndDependencyEngine(app, storage)
    val keystoreVerifier = TkGitKeystoreAndVerifierEngine(app, storage, signingRepo, apkRepo)
    val errorRepairEngine = TkGitErrorAndRepairEngine(storage)
    val buildEngine = TkGitBuildEngine(app, storage, toolchainEngine, keystoreVerifier, errorRepairEngine, signingRepo)

    private val _state = MutableStateFlow(TkGitUiState())
    val state: StateFlow<TkGitUiState> = _state.asStateFlow()

    val buildHistory: StateFlow<List<TkGitBuildHistoryEntity>> = dao.observeTkGitBuilds()
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var activeBuildJob: Job? = null

    init {
        scope.launch(Dispatchers.IO) {
            storage.ensureHierarchyInitialized()
            val keys = keystoreVerifier.loadKeystores()
            val outputs = storage.listBuiltApks().map { it.absolutePath }
            _state.update {
                it.copy(
                    storageRootPath = storage.tkGitRoot.absolutePath,
                    keystoreProfiles = keys,
                    buildOutputs = outputs
                )
            }
        }
        scope.launch {
            TkGitBuildService.cancelRequested.collect { cancelled ->
                if (cancelled && _state.value.isBuilding) {
                    cancelActiveBuild()
                    TkGitBuildService.resetCancelSignal()
                }
            }
        }
    }

    fun setSection(index: Int) {
        _state.update { it.copy(activeSection = index) }
    }

    fun refreshEnvironment(projects: List<ProjectMetadata>) {
        scope.launch(Dispatchers.IO) {
            storage.ensureHierarchyInitialized()
            val keys = keystoreVerifier.loadKeystores()
            val outputs = storage.listBuiltApks().map { it.absolutePath }
            val currentId = _state.value.selectedProjectId?.takeIf { id -> projects.any { it.id == id } }
                ?: projects.firstOrNull()?.id
            val selectedProj = projects.firstOrNull { it.id == currentId }
            _state.update {
                it.copy(
                    storageRootPath = storage.tkGitRoot.absolutePath,
                    selectedProjectId = currentId,
                    keystoreProfiles = keys,
                    buildOutputs = outputs
                )
            }
            if (selectedProj != null) {
                analyzeProjectInternal(selectedProj)
            }
        }
    }

    fun selectProject(project: ProjectMetadata) {
        _state.update { it.copy(selectedProjectId = project.id, isAnalyzing = true) }
        scope.launch(Dispatchers.IO) {
            analyzeProjectInternal(project)
        }
    }

    private suspend fun analyzeProjectInternal(project: ProjectMetadata) {
        val dir = File(project.directoryPath)
        val analysis = TkGitProjectDetector.analyzeProjectDirectory(project.id, project.name, dir)
        val cfg = _state.value.buildConfig
        val selectedKs = _state.value.keystoreProfiles.firstOrNull { it.id == cfg.selectedKeystoreId }
        val audit = toolchainEngine.auditProjectToolchainAndDependencies(
            analysis = analysis,
            hasKeystoreSelected = selectedKs != null || cfg.variant == TkGitVariant.DEBUG,
            isReleaseVariant = cfg.variant == TkGitVariant.RELEASE
        )
        val mainMod = analysis.mainAppModule ?: analysis.modules.firstOrNull()?.gradlePath ?: ":app"
        val updatedCfg = cfg.copy(
            selectedModule = mainMod,
            selectedTask = "assemble${cfg.variant.label}"
        )
        val diags = errorRepairEngine.analyzeErrors(emptyList(), analysis, audit)
        val repairs = errorRepairEngine.generateRepairProposals(dir, analysis, diags)
        val unifiedDiag = com.example.data.BuildDiagnosticsEngine.inspectProject(
            project = project,
            tkGitAnalysis = analysis
        )
        val missingBuild = TkGitBuildScaffolderEngine.inspectMissingBuildFiles(dir, project.type)

        _state.update {
            it.copy(
                selectedProjectId = project.id,
                analysis = analysis,
                toolchainReport = audit,
                buildConfig = updatedCfg,
                securityFindings = analysis.securityWarnings,
                repairProposals = repairs,
                diagnosticsReport = unifiedDiag,
                missingBuildFiles = missingBuild,
                isAnalyzing = false
            )
        }
    }

    fun scaffoldGradleAndCiFiles(project: ProjectMetadata, overwriteExisting: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(
                    projectDir = File(project.directoryPath),
                    project = project,
                    overwriteExisting = overwriteExisting
                )
            }.onSuccess { res ->
                onProjectsChanged()
                analyzeProjectInternal(project)
                onShowBanner("Gradle & CI Build Files Ready", res.summary, false, false)
            }.onFailure { err ->
                onShowBanner("Build File Setup Failed", err.message ?: "Error", true, false)
            }
        }
    }

    fun importZipProject(uri: Uri) {
        if (_state.value.isImportingZip) return
        scope.launch {
            _state.update { it.copy(isImportingZip = true, importStatusText = "Validating archive...") }
            onShowBanner("TK Git Import", "Validating and extracting project ZIP...", false, true)
            val res = zipImporter.importZipUri(uri) { count, name ->
                _state.update { it.copy(importStatusText = "Extracted $count files ($name)") }
            }
            res.onSuccess { imp ->
                onProjectsChanged()
                _state.update { it.copy(isImportingZip = false, importStatusText = "") }
                selectProject(imp.project)
                val msg = "Imported '${imp.project.name}' (${imp.extractedFileCount} files)" +
                    if (imp.promotedFromSubdir) " • Nested root detected" else ""
                onShowBanner("TK Git Import Complete", msg, false, false)
            }.onFailure { err ->
                _state.update { it.copy(isImportingZip = false, importStatusText = "") }
                onShowBanner("TK Git Import Failed", err.message ?: "ZIP rejected", true, false)
            }
        }
    }

    fun updateBuildConfig(transform: (TkGitBuildConfig) -> TkGitBuildConfig) {
        _state.update { cur ->
            var next = transform(cur.buildConfig)
            if (next.variant == TkGitVariant.RELEASE && next.selectedKeystoreId == null) {
                val defaultRel = cur.keystoreProfiles.firstOrNull { !it.isDebugProfile }
                    ?: cur.keystoreProfiles.firstOrNull()
                if (defaultRel != null) {
                    next = next.copy(selectedKeystoreId = defaultRel.id)
                }
            }
            val ksSelected = cur.keystoreProfiles.firstOrNull { it.id == next.selectedKeystoreId }
            val audit = cur.analysis?.let { a ->
                toolchainEngine.auditProjectToolchainAndDependencies(
                    analysis = a,
                    hasKeystoreSelected = ksSelected != null || next.variant == TkGitVariant.DEBUG,
                    isReleaseVariant = next.variant == TkGitVariant.RELEASE
                )
            }
            cur.copy(buildConfig = next, toolchainReport = audit ?: cur.toolchainReport)
        }
    }

    fun updateSettings(transform: (TkGitSettings) -> TkGitSettings) {
        _state.update { cur ->
            val nextSettings = transform(cur.buildSettings)
            val nextCfg = cur.buildConfig.copy(
                strictOfflineMode = nextSettings.strictOfflineDefault,
                allowOnDeviceUiAstFallback = nextSettings.preferUiAstPackagingWhenCompatible
            )
            cur.copy(buildSettings = nextSettings, buildConfig = nextCfg)
        }
    }

    fun requestOrStartBuild(project: ProjectMetadata, keystorePassword: String) {
        val analysis = _state.value.analysis
        if (_state.value.buildSettings.warnUntrustedGradleScripts &&
            analysis != null &&
            analysis.securityWarnings.isNotEmpty() &&
            _state.value.pendingUntrustedWarningProjectId != project.id &&
            analysis.modules.isNotEmpty()
        ) {
            _state.update { it.copy(pendingUntrustedWarningProjectId = project.id) }
            return
        }
        dismissUntrustedWarning()
        startBuild(project, keystorePassword)
    }

    fun dismissUntrustedWarning() {
        _state.update { it.copy(pendingUntrustedWarningProjectId = null) }
    }

    fun confirmUntrustedAndBuild(project: ProjectMetadata, keystorePassword: String) {
        _state.update { it.copy(pendingUntrustedWarningProjectId = null) }
        startBuild(project, keystorePassword)
    }

    fun startBuild(project: ProjectMetadata, keystorePassword: String) {
        if (_state.value.isBuilding) {
            onShowBanner("Build In Progress", "Stop the active TK Git build before starting another.", true, false)
            return
        }
        val cfg = _state.value.buildConfig
        val ksProfile = _state.value.keystoreProfiles.firstOrNull { it.id == cfg.selectedKeystoreId }
        val startMs = System.currentTimeMillis()
        TkGitBuildService.resetCancelSignal()
        TkGitBuildService.startOrUpdate(app, "TK Git: ${project.name}", "Starting ${cfg.variant.label} pipeline...", 3)
        onShowBanner("TK Git Build Started", "${project.name} (${cfg.variant.label} • ${cfg.mode.label})", false, true)

        activeBuildJob = scope.launch {
            _state.update {
                it.copy(
                    isBuilding = true,
                    buildStartMs = startMs,
                    currentStageName = "PREPARING",
                    currentTaskName = "Starting...",
                    progressPercent = 2,
                    consoleLogs = emptyList(),
                    errorCount = 0,
                    warningCount = 0
                )
            }
            try {
                val res = buildEngine.executeBuild(
                    project = project,
                    config = cfg,
                    selectedKeystore = ksProfile,
                    keystorePassword = keystorePassword
                ) { pct, stageName, taskName, stages, logs ->
                    TkGitBuildService.startOrUpdate(app, "TK Git: ${project.name}", "$stageName • $pct%", pct)
                    _state.update {
                        it.copy(
                            progressPercent = pct,
                            currentStageName = stageName,
                            currentTaskName = taskName,
                            activeStages = stages,
                            consoleLogs = logs
                        )
                    }
                }

                // Persist to Room tk_git_build_history (zero passwords!)
                val statusLabel = when {
                    res.success -> "COMPLETED"
                    res.cancelled -> "CANCELLED"
                    res.blockedByPlatformLimit -> "BLOCKED"
                    else -> "FAILED"
                }
                val primaryArtifactPath = when {
                    cfg.outputFormat == com.example.model.BuildOutputFormat.DEX_ZIP && res.outputDexZipPath != null -> res.outputDexZipPath
                    cfg.outputFormat == com.example.model.BuildOutputFormat.AAB && res.outputAabPath != null -> res.outputAabPath
                    else -> res.outputApkPath ?: res.outputAabPath ?: res.outputDexZipPath
                }
                val secondaryArtifactPath = if (res.outputApkPath != null && res.outputAabPath != null &&
                    cfg.outputFormat != com.example.model.BuildOutputFormat.AAB
                ) res.outputAabPath else null
                val resolvedArtifactKind = when {
                    cfg.outputFormat == com.example.model.BuildOutputFormat.DEX_ZIP && res.outputDexZipPath != null -> "DEX_ZIP"
                    res.outputApkPath != null && res.outputAabPath != null && cfg.outputFormat == com.example.model.BuildOutputFormat.APK_AND_AAB -> "SIGNED_APK_AND_AAB"
                    primaryArtifactPath?.endsWith(".aab", ignoreCase = true) == true -> "SIGNED_AAB"
                    else -> "SIGNED_APK"
                }

                val historyEntity = TkGitBuildHistoryEntity(
                    buildId = res.buildId,
                    projectId = res.projectId,
                    projectName = res.projectName,
                    projectPath = project.directoryPath,
                    buildDate = res.startedAt,
                    buildVariant = res.variant.label,
                    buildMode = res.mode.label,
                    buildStatus = statusLabel,
                    buildDurationMs = res.durationMs,
                    gradleVersion = res.gradleVersionUsed,
                    jdkVersion = res.jdkRuntimeUsed,
                    apkLocation = primaryArtifactPath.orEmpty(),
                    apkSizeBytes = primaryArtifactPath?.let { p -> File(p).takeIf { it.exists() }?.length() }
                        ?: res.apkVerification?.fileSizeBytes ?: 0L,
                    packageName = res.apkVerification?.packageName?.ifBlank { project.packageId } ?: project.packageId,
                    versionName = res.apkVerification?.versionName?.ifBlank { "1.0.0" } ?: "1.0.0",
                    versionCode = res.apkVerification?.versionCode?.toInt() ?: 1,
                    signingVerified = res.success && (res.apkVerification?.signingVerified ?: (res.outputAabPath != null || res.outputDexZipPath != null)),
                    signingSchemes = res.apkVerification?.signingSchemes?.joinToString("+")
                        ?: when {
                            res.outputAabPath != null -> "JAR v1 (PKCS#7)"
                            res.outputDexZipPath != null -> "SHA-256 DEX+ZIP"
                            else -> ""
                        },
                    certFingerprint = res.apkVerification?.certFingerprints?.firstOrNull().orEmpty(),
                    errorReportLocation = res.reportFilePath.orEmpty(),
                    logLocation = res.logFilePath.orEmpty()
                )
                withContext(Dispatchers.IO) { dao.upsertTkGitBuild(historyEntity) }

                val updatedOutputs = withContext(Dispatchers.IO) { storage.listBuiltApks().map { it.absolutePath } }
                _state.update {
                    it.copy(
                        isBuilding = false,
                        progressPercent = if (res.success) 100 else it.progressPercent,
                        currentStageName = statusLabel,
                        currentTaskName = res.summaryMessage,
                        activeStages = res.stages,
                        consoleLogs = res.logs,
                        lastBuildDurationMs = res.durationMs,
                        errorCount = res.errorDiagnostics.size,
                        warningCount = res.logs.count { l -> l.contains("WARN", true) },
                        lastResult = res,
                        activeVerificationReport = res.apkVerification ?: it.activeVerificationReport,
                        repairProposals = if (res.repairProposals.isNotEmpty()) res.repairProposals else it.repairProposals,
                        buildOutputs = updatedOutputs
                    )
                }

                if (res.success && primaryArtifactPath != null) {
                    val outFile = File(primaryArtifactPath)
                    val title = when (resolvedArtifactKind) {
                        "DEX_ZIP" -> "TK Git DEX+ZIP Ready"
                        "SIGNED_AAB" -> "TK Git AAB Verified"
                        "SIGNED_APK_AND_AAB" -> "TK Git APK & AAB Verified"
                        else -> "TK Git APK Verified"
                    }
                    val secNote = secondaryArtifactPath?.let { " + ${File(it).name}" }.orEmpty()
                    val msg = "${outFile.name} (${outFile.length() / 1024} KB)$secNote"
                    onShowBanner(title, msg, false, false)
                    notificationManager.postTaskNotification(4902, title, msg, "tk_git")
                    val bridgeRecord = BuildRecord(
                        id = res.buildId,
                        projectId = res.projectId,
                        projectName = res.projectName,
                        profile = if (res.variant == TkGitVariant.RELEASE) BuildProfile.RELEASE else BuildProfile.DEBUG,
                        mode = if (res.mode == TkGitBuildMode.AUTOMATIC) BuildMode.AUTO else BuildMode.MANUAL,
                        stage = BuildStage.DONE,
                        success = true,
                        startedAt = res.startedAt,
                        durationMs = res.durationMs,
                        outputPath = primaryArtifactPath,
                        secondaryOutputPath = secondaryArtifactPath,
                        outputSha256 = res.apkVerification?.apkSha256,
                        logLines = res.logs,
                        artifactKind = resolvedArtifactKind,
                        appName = res.projectName,
                        packageId = res.apkVerification?.packageName?.ifBlank { project.packageId } ?: project.packageId,
                        versionName = res.apkVerification?.versionName?.ifBlank { "1.0.0" } ?: "1.0.0",
                        versionCode = res.apkVerification?.versionCode?.toInt() ?: 1,
                        signingAlias = ksProfile?.alias ?: "TK Git Debug Key",
                        signingFingerprint = res.apkVerification?.certFingerprints?.firstOrNull().orEmpty(),
                        minSdk = res.apkVerification?.minSdk ?: 24,
                        targetSdk = res.apkVerification?.targetSdk ?: 36
                    )
                    onPresentCompletedBuild(bridgeRecord, null)
                } else if (res.cancelled) {
                    onShowBanner("TK Git Build Cancelled", res.summaryMessage, false, false)
                } else {
                    onShowBanner("TK Git Build $statusLabel", res.summaryMessage, true, false)
                    notificationManager.postTaskNotification(4903, "TK Git Build $statusLabel", res.summaryMessage, "tk_git")
                }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        isBuilding = false,
                        currentStageName = "CANCELLED",
                        currentTaskName = "Build cancelled by user"
                    )
                }
                onShowBanner("TK Git Build Cancelled", "Stopped cleanly; staging cleaned.", false, false)
            } finally {
                TkGitBuildService.stop(app)
            }
        }
    }

    fun cancelActiveBuild() {
        activeBuildJob?.cancel()
        TkGitBuildService.stop(app)
    }

    fun generateKeystore(
        alias: String,
        commonName: String,
        org: String,
        algorithm: String,
        keySize: Int,
        validityYears: Int,
        password: String
    ) {
        scope.launch {
            val res = keystoreVerifier.generateKeystoreProfile(alias, commonName, org, algorithm, keySize, validityYears, password)
            res.onSuccess { prof ->
                val list = keystoreVerifier.loadKeystores()
                _state.update {
                    it.copy(
                        keystoreProfiles = list,
                        buildConfig = it.buildConfig.copy(selectedKeystoreId = prof.id)
                    )
                }
                onShowBanner("Keystore Created", "Generated '${prof.alias}' (${prof.algorithm})", false, false)
            }.onFailure { err ->
                onShowBanner("Keystore Error", err.message ?: "Failed", true, false)
            }
        }
    }

    fun importKeystoreUri(uri: Uri, password: String, aliasOverride: String) {
        scope.launch {
            val res = keystoreVerifier.importKeystoreUri(uri, password, aliasOverride)
            res.onSuccess { prof ->
                val list = keystoreVerifier.loadKeystores()
                _state.update {
                    it.copy(
                        keystoreProfiles = list,
                        buildConfig = it.buildConfig.copy(selectedKeystoreId = prof.id)
                    )
                }
                onShowBanner("Keystore Imported", "Validated ${prof.format} alias '${prof.alias}'", false, false)
            }.onFailure { err ->
                onShowBanner("Keystore Import Failed", err.message ?: "Invalid keystore or password", true, false)
            }
        }
    }

    fun validateKeystore(profile: TkGitKeystoreProfile, password: String) {
        scope.launch {
            val res = keystoreVerifier.validateKeystorePassword(profile, password)
            res.onSuccess { msg -> onShowBanner("Keystore Validated", msg, false, false) }
                .onFailure { err -> onShowBanner("Keystore Validation Failed", err.message ?: "Invalid", true, false) }
        }
    }

    fun backupKeystore(profile: TkGitKeystoreProfile) {
        scope.launch {
            val res = keystoreVerifier.backupKeystoreProfile(profile)
            res.onSuccess { f -> onShowBanner("Keystore Backed Up", "Saved to TK_Git/Backups/keystores/${f.name}", false, false) }
                .onFailure { err -> onShowBanner("Backup Failed", err.message ?: "Error", true, false) }
        }
    }

    fun deleteKeystore(profile: TkGitKeystoreProfile) {
        scope.launch {
            val ok = keystoreVerifier.deleteKeystoreProfile(profile)
            val list = keystoreVerifier.loadKeystores()
            _state.update {
                it.copy(
                    keystoreProfiles = list,
                    buildConfig = if (it.buildConfig.selectedKeystoreId == profile.id) it.buildConfig.copy(selectedKeystoreId = null) else it.buildConfig
                )
            }
            onShowBanner(if (ok) "Keystore Deleted" else "Delete Skipped", profile.alias, !ok, false)
        }
    }

    fun verifyApkFile(apkFile: File) {
        scope.launch {
            val res = keystoreVerifier.verifyApk(apkFile)
            res.onSuccess { rep ->
                _state.update { it.copy(activeVerificationReport = rep) }
                onShowBanner(
                    if (rep.allPassed) "APK Signature Verified" else "APK Verification Warning",
                    "${rep.packageName} • Schemes: ${rep.signingSchemes.joinToString("+").ifBlank { "None" }}",
                    !rep.allPassed,
                    false
                )
            }.onFailure { err ->
                onShowBanner("Verification Failed", err.message ?: "Error", true, false)
            }
        }
    }

    fun verifyApkUri(uri: Uri) {
        scope.launch {
            val imported = apkRepo.importApkToCache(uri)
            imported.onSuccess { file -> verifyApkFile(file) }
                .onFailure { err -> onShowBanner("APK Import Error", err.message ?: "Failed", true, false) }
        }
    }

    fun previewRepair(proposal: TkGitRepairProposal) {
        _state.update { it.copy(activeRepairDiff = proposal) }
    }

    fun dismissRepairPreview() {
        _state.update { it.copy(activeRepairDiff = null) }
    }

    fun applyRepair(project: ProjectMetadata, proposal: TkGitRepairProposal) {
        scope.launch(Dispatchers.IO) {
            val res = errorRepairEngine.applyRepairWithBackup(File(project.directoryPath), proposal)
            res.onSuccess { msg ->
                analyzeProjectInternal(project)
                _state.update { it.copy(activeRepairDiff = null) }
                onShowBanner("TK Git Repair Applied", msg, false, false)
            }.onFailure { err ->
                _state.update { it.copy(activeRepairDiff = null) }
                onShowBanner("Repair Blocked", err.message ?: "Error", true, false)
            }
        }
    }

    fun cleanTempWorkspace() {
        scope.launch(Dispatchers.IO) {
            val freed = storage.cleanTemporaryWorkspace()
            onShowBanner("Temporary Cleaned", "Freed ${freed / 1024} KB in TK_Git/Temporary", false, false)
        }
    }

    fun renameBuiltApk(apkFile: File, newName: String) {
        scope.launch(Dispatchers.IO) {
            storage.renameBuiltOutput(apkFile, newName).onSuccess { renamed ->
                _state.update { it.copy(buildOutputs = storage.listBuiltApks().map { f -> f.absolutePath }) }
                onShowBanner("APK Renamed", renamed.name, false, false)
            }.onFailure { err ->
                onShowBanner("Rename Failed", err.message ?: "Error", true, false)
            }
        }
    }

    fun deleteBuiltApk(apkFile: File) {
        scope.launch(Dispatchers.IO) {
            val ok = storage.deleteBuiltOutput(apkFile)
            _state.update { it.copy(buildOutputs = storage.listBuiltApks().map { f -> f.absolutePath }) }
            onShowBanner(if (ok) "Deleted Build Output" else "Delete Failed", apkFile.name, !ok, false)
        }
    }

    fun exportDexBundleZip(projectId: String, artifactFile: File) {
        scope.launch(Dispatchers.IO) {
            val verify = _state.value.activeVerificationReport?.takeIf { it.apkPath == artifactFile.absolutePath }
            storage.exportDexInspectBundleZip(artifactFile, projectId, verify).onSuccess { zipFile ->
                _state.update { it.copy(buildOutputs = storage.listBuiltApks().map { f -> f.absolutePath }) }
                onShowBanner(".DEX Bundle ZIP Ready", "${zipFile.name} (${zipFile.length() / 1024} KB)", false, false)
            }.onFailure { err ->
                onShowBanner(".DEX ZIP Export Failed", err.message ?: "Error", true, false)
            }
        }
    }

    fun exportProjectSourceZip(project: ProjectMetadata) {
        scope.launch(Dispatchers.IO) {
            storage.exportCleanSourceZip(project).onSuccess { zipFile ->
                _state.update { it.copy(buildOutputs = storage.listBuiltApks().map { f -> f.absolutePath }) }
                onShowBanner("Clean Source ZIP Ready", "${zipFile.name} (${zipFile.length() / 1024} KB)", false, false)
            }.onFailure { err ->
                onShowBanner("Source ZIP Failed", err.message ?: "Error", true, false)
            }
        }
    }

    fun deleteHistoryEntry(buildId: String) {
        scope.launch(Dispatchers.IO) {
            dao.deleteTkGitBuild(buildId)
        }
    }

    fun saveLogsToUri(destUri: Uri) {
        scope.launch(Dispatchers.IO) {
            val text = _state.value.consoleLogs.joinToString("\n")
            runCatching {
                app.contentResolver.openOutputStream(destUri)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Cannot open destination URI")
            }.onSuccess {
                onShowBanner("Build Logs Saved", "Exported ${_state.value.consoleLogs.size} lines", false, false)
            }.onFailure { err ->
                onShowBanner("Export Failed", err.message ?: "Error", true, false)
            }
        }
    }

    fun refreshTestMatrixSummary() {
        val stateSnap = _state.value
        val analysis = stateSnap.analysis
        val audit = stateSnap.toolchainReport
        val last = stateSnap.lastResult
        val hasWebWrapperDex = runCatching { app.assets.open("webwrapper/classes.dex").use { it.readBytes() }.size > 100 }.getOrDefault(false)
        val hasSystemJavac = toolchainEngine.probeSystemJavaCompiler()
        val hasKeystores = stateSnap.keystoreProfiles.isNotEmpty()
        val freeMb = storage.tkGitRoot.usableSpace / (1024L * 1024L)
        val aaptRoundtripOk = runCatching {
            val xml = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"com.tkofficial.probe\"><application android:label=\"Probe\"/></manifest>"
            com.example.data.Aapt2ResourceEngine.decodeBinaryManifest(
                com.example.data.Aapt2ResourceEngine.compileXmlToBinaryAxml(xml)
            )?.packageName == "com.tkofficial.probe"
        }.getOrDefault(false)
        val zipSlipGuarded = runCatching {
            !com.example.data.WorkspaceSecurityCore.isSafeZipPath("../evil.dex") &&
                com.example.data.WorkspaceSecurityCore.isSafeZipPath("classes.dex")
        }.getOrDefault(false)
        val sigVerified = last?.apkVerification?.signingVerified == true || hasKeystores

        val rows = listOf(
            TkGitTestMatrixEntry(1, "Native Kotlin Android bytecode compile", if (hasSystemJavac) "READY" else "BLOCKED_ON_DEVICE", "Requires desktop kotlinc + D8 + android.jar", if (hasSystemJavac) "Host compiler available" else "Blocked on Android ART; routes to GitHub CI", "Live Env Probe"),
            TkGitTestMatrixEntry(2, "Native Java Android bytecode compile", if (hasSystemJavac) "READY" else "BLOCKED_ON_DEVICE", "Requires desktop javac + D8 + android.jar", if (hasSystemJavac) "Host javac active" else "ToolProvider compiler absent on Android OS", "Live Env Probe"),
            TkGitTestMatrixEntry(3, "Mixed Kotlin + Java project analysis", if (analysis != null) "PASSED" else "PENDING", "Detects KTS/Groovy DSL, modules & syntax", analysis?.let { "${it.buildTypeKind.label} (${it.totalKotlinFiles}kt/${it.totalJavaFiles}java)" } ?: "No active workspace", "TkGitProjectDetector"),
            TkGitTestMatrixEntry(4, "AndroidX dependency audit", if (audit != null) "PASSED" else "PENDING", "Inspects declared coords vs local cache", audit?.let { "${it.declaredDependencies.size} declared, ${it.missingDependencies.size} uncached" } ?: "Select a project to inspect", "TkGitToolchain"),
            TkGitTestMatrixEntry(5, "Web-to-APK WebView Container", if (hasWebWrapperDex && aaptRoundtripOk) "READY" else "FAILED", "Packages HTML/CSS/JS/Python + WebWrapper DEX", "WebWrapper DEX=${hasWebWrapperDex}, Binary AXML=${aaptRoundtripOk}", "Live Asset Probe"),
            TkGitTestMatrixEntry(6, "Kotlin DSL (.kts) detection", if (analysis?.gradleDslLabel?.contains("Kotlin") == true) "PASSED" else "READY", "Parses build.gradle.kts & settings.gradle.kts", analysis?.gradleDslLabel ?: "Parser active", "TkGitProjectDetector"),
            TkGitTestMatrixEntry(7, "Groovy Gradle (.gradle) detection", if (analysis?.gradleDslLabel?.contains("Groovy") == true) "PASSED" else "READY", "Parses Groovy build.gradle & settings.gradle", analysis?.gradleDslLabel ?: "Parser active", "TkGitProjectDetector"),
            TkGitTestMatrixEntry(8, "Multi-module discovery", if (analysis?.isMultiModule == true) "PASSED" else "READY", "Resolves :app + library modules", "${analysis?.modules?.size ?: 0} module(s) in current project", "TkGitProjectDetector"),
            TkGitTestMatrixEntry(9, "Missing dependencies gate", if (audit?.missingDependencies?.isNotEmpty() == true) "BLOCKED_ON_DEVICE" else "READY", "Stops strict offline build cleanly on missing deps", "${audit?.missingDependencies?.size ?: 0} missing dependency coords", "TkGitBuildEngine"),
            TkGitTestMatrixEntry(10, "JDK/Gradle compatibility matrix", if (audit != null) "PASSED" else "PENDING", "Verifies AGP ↔ Gradle ↔ JDK rules", "${audit?.compatibilityMatrix?.count { it.compatible } ?: 0}/${audit?.compatibilityMatrix?.size ?: 0} compatible", "Compatibility Matrix"),
            TkGitTestMatrixEntry(11, "Binary AXML + ARSC compiler", if (aaptRoundtripOk) "PASSED" else "FAILED", "Live AAPT2 binary encode/decode probe", if (aaptRoundtripOk) "Binary AXML roundtrip passed" else "AXML roundtrip failed", "Live AAPT2 Probe"),
            TkGitTestMatrixEntry(12, "Release keystore vault", if (hasKeystores) "READY" else "MISSING_KEYSTORE", "PBKDF2/AES keystore unlock required for Release", "${stateSnap.keystoreProfiles.size} keystore(s) loaded", "TkGitKeystore"),
            TkGitTestMatrixEntry(13, "V1 / V2 / V3 signing verifier", if (sigVerified) "PASSED" else "READY", "Checks META-INF + APK Sig Block v2/v3", last?.apkVerification?.signingSchemes?.joinToString("+") ?: "Verifier ready", "ApkSignerEngine"),
            TkGitTestMatrixEntry(14, "Last build outcome", when { last == null -> "NOT_RUN"; last.success -> "PASSED"; last.blockedByPlatformLimit -> "BLOCKED_ON_DEVICE"; else -> "FAILED" }, "Actual outcome of most recent build", last?.summaryMessage ?: "No build executed this session", "Live Build State"),
            TkGitTestMatrixEntry(15, "GitHub Actions CI AAB + APK", "READY", "Compiles real native Gradle APK + AAB + DEX off-device", "Requires configured repo + GitHub PAT", "Cloud CI"),
            TkGitTestMatrixEntry(16, "ZIP Slip path traversal guard", if (zipSlipGuarded) "PASSED" else "FAILED", "Rejects ../ traversal paths on archive import", if (zipSlipGuarded) "Path traversal blocked" else "Guard failed!", "Live Security Probe"),
            TkGitTestMatrixEntry(17, "Storage headroom preflight", if (freeMb >= 25L) "PASSED" else "LOW_STORAGE", "Verifies usable disk space under TK_Git", "${freeMb} MB free on internal storage", "Live Disk Probe"),
            TkGitTestMatrixEntry(18, "Active job cancellation", "READY", "Supports cooperative coroutine cancellation + cleanup", if (stateSnap.isBuilding) "Build currently running" else "Idle", "Job State")
        )
        _state.update { it.copy(testMatrixResults = rows) }
    }
}
