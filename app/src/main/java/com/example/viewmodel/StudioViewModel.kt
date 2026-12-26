package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ApkToolAdvancedBridge
import com.example.data.ApkToolRepository
import com.example.data.AssetStudioEngine
import com.example.data.BackupRepository
import com.example.data.BuildAutoRepairEngine
import com.example.data.BuildPipelineEngine
import com.example.data.CodeMapReport
import com.example.data.CodeMapScannerEngine
import com.example.data.EnvironmentHealthEngine
import com.example.data.EnvironmentHealthReport
import com.example.data.GitHubApiDiagnostics
import com.example.data.GitHubRepository
import com.example.data.LanguageExecutionResult
import com.example.data.LiveCodingLanguage
import com.example.data.LocalGitEngine
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.MyApplicationsEngine
import com.example.data.NativeCompatibilityAnalyzer
import com.example.data.ProjectWorkspaceRepository
import com.example.data.QaCheckResult
import com.example.data.SecureCredentialStore
import com.example.data.SecurityDiagnosticsEngine
import com.example.data.SettingsDataStore
import com.example.data.SigningRepository
import com.example.data.StorageBreakdown
import com.example.data.StudioNotificationManager
import com.example.data.TestQaEngine
import com.example.data.ToolchainRepository
import com.example.data.tkgit.TkGitController
import com.example.data.UtilityToolsEngine
import com.example.data.WebToApkWrapperEngine
import com.example.data.WorkflowBuilderEngine
import com.example.data.WorkspaceSecurityCore
import com.example.data.ZipInspectSummary
import com.example.data.db.BuildQueueEntity
import com.example.data.db.CrashRecoveryEntity
import com.example.data.db.DatabaseIntegrityManager
import com.example.data.db.IncrementalCacheEntity
import com.example.data.db.StudioDatabase
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.model.AntiSplitMergeReport
import com.example.model.ApkComparisonResult
import com.example.model.ApkCompressReport
import com.example.model.ApkInspectionReport
import com.example.model.ApkModOperationReport
import com.example.model.ApkQuickEditData
import com.example.model.ApkSdkCompatibilityReport
import com.example.model.ApkToolDiagnostic
import com.example.model.ApkToolLogLine
import com.example.model.ApkToolSubSection
import com.example.model.ApkToolkitTool
import com.example.model.DexToolkitReport
import com.example.model.InstalledAppEntry
import com.example.model.SplitModuleEntry
import com.example.model.AppLockPolicyConfig
import com.example.model.AppSettingsState
import com.example.model.AutoBuildProposal
import com.example.model.BackupSnapshot
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildProfile
import com.example.model.BuildRecord
import com.example.model.BuildRepairProposal
import com.example.model.BuildReportFormat
import com.example.model.BuildStage
import com.example.model.BuildStepRecord
import com.example.model.CiArtifactInfo
import com.example.model.ConsoleLogEntry
import com.example.model.DownloadedArtifactRecord
import com.example.model.ExplorerSortMode
import com.example.model.GitCommitRecord
import com.example.model.GitDiffFile
import com.example.model.GitHubAccountProfile
import com.example.model.GitHubDeviceCodeResponse
import com.example.model.GitHubRemoteRepo
import com.example.model.GitMergePreview
import com.example.model.GitRepoConfig
import com.example.model.GitStatusSummary
import com.example.model.LiveCodingLayoutMode
import com.example.model.MyApplicationRecord
import com.example.model.NativeCompatibilityReport
import com.example.model.OpenEditorTab
import com.example.model.PreviewViewport
import com.example.model.ProjectFilter
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.ResourceAuditItem
import com.example.model.SecurityFinding
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import com.example.model.StudioEventLogger
import com.example.model.ToolchainEnvironmentReport
import com.example.model.ToolchainItem
import com.example.model.TopBannerNotification
import com.example.model.WebWrapperPreview
import com.example.model.WorkflowDiffPreview
import com.example.model.WorkspaceNode
import com.example.ui.theme.StudioThemeId
import com.example.ui.theme.ThemeBrightnessMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class TaskNotification(
    val id: String,
    val title: String,
    val detail: String,
    val timestamp: Long,
    val isError: Boolean = false
)

data class StudioUiState(
    val isInitializing: Boolean = true,
    val projects: List<ProjectMetadata> = emptyList(),
    val projectFilter: ProjectFilter = ProjectFilter.ALL,
    val projectTypeFilter: ProjectType? = null,
    val projectSearchQuery: String = "",
    val projectGridView: Boolean = false,
    val explorerProject: ProjectMetadata? = null,
    val explorerRelativePath: String = "",
    val explorerNodes: List<WorkspaceNode> = emptyList(),
    val explorerSearchQuery: String = "",
    val explorerSortMode: ExplorerSortMode = ExplorerSortMode.NAME_ASC,
    val explorerSelectedPaths: Set<String> = emptySet(),
    val explorerMultiSelect: Boolean = false,
    val explorerRevision: Int = 0,
    val isImportingProject: Boolean = false,
    val importStageLabel: String = "",
    val importDetailText: String = "",

    // Live Coding & Crash Recovery
    val liveProjectId: String? = null,
    val liveProjectFiles: List<WorkspaceNode> = emptyList(),
    val openTabs: List<OpenEditorTab> = emptyList(),
    val activeTabPath: String? = null,
    val liveLayoutMode: LiveCodingLayoutMode = LiveCodingLayoutMode.SPLIT,
    val splitRatio: Float = 0.5f,
    val previewViewport: PreviewViewport = PreviewViewport.MOBILE,
    val isFullscreenPreview: Boolean = false,
    val previewRevision: Int = 0,
    val consoleLogs: List<ConsoleLogEntry> = emptyList(),
    val recoveryDrafts: List<CrashRecoveryEntity> = emptyList(),
    val hasConfirmedLiveSetup: Boolean = false,
    val liveSelectedLanguage: LiveCodingLanguage? = null,
    val liveExecutionResult: LanguageExecutionResult? = null,
    val livePythonInputs: List<String> = emptyList(),

    // APK Tool
    val primaryApkReport: ApkInspectionReport? = null,
    val secondaryApkReport: ApkInspectionReport? = null,
    val primaryApkSdkCompat: ApkSdkCompatibilityReport? = null,
    val apkComparison: ApkComparisonResult? = null,
    val isInspectingApk: Boolean = false,
    val apkTaskLabel: String = "",
    val apkTaskProgress: Float? = null,
    val apkError: String? = null,
    val apkToolSection: ApkToolSubSection = ApkToolSubSection.INSPECTOR,
    val apkSignOutputEnabled: Boolean = true,
    val apkSigningSchemes: SigningSchemeSelection = SigningSchemeSelection(),
    val apkStripJunkEnabled: Boolean = true,
    val apkExecutionLogs: List<ApkToolLogLine> = emptyList(),
    val apkDiagnostic: ApkToolDiagnostic? = null,
    val installedAppsList: List<InstalledAppEntry> = emptyList(),
    val isLoadingInstalledApps: Boolean = false,
    val antiSplitReport: AntiSplitMergeReport? = null,
    val apkCompressReport: ApkCompressReport? = null,
    val pendingExternalArchiveName: String? = null,
    val activeToolkitTool: ApkToolkitTool? = null,
    val quickEditData: ApkQuickEditData? = null,
    val quickEditCustomIconFile: File? = null,
    val dexToolkitReport: DexToolkitReport? = null,
    val apkXmlEntries: List<String> = emptyList(),
    val selectedXmlEntryStrings: List<String> = emptyList(),
    val apkModReport: ApkModOperationReport? = null,
    val pendingSplitBundleFile: File? = null,
    val pendingSplitModules: List<SplitModuleEntry> = emptyList(),

    // Build Center & Incremental Cache
    val selectedBuildProjectId: String? = null,
    val selectedBuildMode: BuildMode = BuildMode.AUTO,
    val selectedBuildProfile: BuildProfile = BuildProfile.AUTO,
    val buildConfigSpec: BuildConfigSpec = BuildConfigSpec(),
    val autoBuildProposal: AutoBuildProposal? = null,
    val webWrapperPreview: WebWrapperPreview? = null,
    val nativeCompatReport: NativeCompatibilityReport? = null,
    val buildDiagnosticsReport: com.example.data.BuildDiagnosticsReport? = null,
    val preflightChecks: List<Pair<String, Boolean>> = emptyList(),
    val isBuilding: Boolean = false,
    val activeBuildStage: BuildStage = BuildStage.IDLE,
    val activeBuildProgress: Float? = null,
    val activeBuildStatusText: String = "Ready",
    val activeBuildLogs: List<String> = emptyList(),
    val activeBuildSteps: List<BuildStepRecord> = emptyList(),
    val buildHistory: List<BuildRecord> = emptyList(),
    val lastExportedReportPath: String? = null,
    val completedBuildRecord: BuildRecord? = null,
    val completedBuildSavedPath: String? = null,
    val isDownloadingBuiltApk: Boolean = false,
    val completedBuildDownloadError: String? = null,
    val autoRepairProposal: BuildRepairProposal? = null,
    val isRunningAutoRepair: Boolean = false,
    val incrementalCacheCount: Int = 0,
    val lastCacheHitSummary: String = "",

    // Toolchain
    val toolchainItems: List<ToolchainItem> = emptyList(),
    val toolchainEnvReport: ToolchainEnvironmentReport? = null,
    val isScanningToolchain: Boolean = false,

    // Signing
    val signingKeys: List<SigningKeyInfo> = emptyList(),

    // Git, Workflows & GitHub CI
    val localGitStatus: GitStatusSummary = GitStatusSummary(),
    val localGitDiffs: List<GitDiffFile> = emptyList(),
    val localGitCommits: List<GitCommitRecord> = emptyList(),
    val gitMergePreview: GitMergePreview? = null,
    val workflowDiffPreview: WorkflowDiffPreview? = null,
    val githubAccount: GitHubAccountProfile? = null,
    val githubAccessibleRepos: List<GitHubRemoteRepo> = emptyList(),
    val githubDeviceCode: GitHubDeviceCodeResponse? = null,
    val isPollingDeviceAuth: Boolean = false,
    val githubOverview: GitHubRepository.RepoOverview? = null,
    val githubRateLimitInfo: String? = null,
    val ciRunLogs: List<String> = emptyList(),
    val isPollingCi: Boolean = false,
    val isLoadingGitCi: Boolean = false,
    val isPushingOrCloningGit: Boolean = false,
    val isCloudBuildingGitHub: Boolean = false,
    val cloudBuildStatusText: String = "",
    val gitCiInitialTab: Int = 0,
    val selectedGitProjectId: String? = null,
    val gitCiError: String? = null,
    val downloadedArtifacts: List<DownloadedArtifactRecord> = emptyList(),
    val isDownloadingArtifact: Boolean = false,

    // Security, App Lock & Diagnostics
    val securityFindings: List<SecurityFinding> = emptyList(),
    val isScanningSecurity: Boolean = false,
    val declaredPermissions: List<String> = emptyList(),
    val threatModelChecklist: List<Pair<String, String>> = emptyList(),
    val lastPrivacyExportPath: String? = null,
    val appLockPolicy: AppLockPolicyConfig = AppLockPolicyConfig(),
    val isAppLocked: Boolean = false,
    val pinLockError: String? = null,

    // Backups
    val backups: List<BackupSnapshot> = emptyList(),
    val isBackupBusy: Boolean = false,
    val backupDiffPreview: List<String>? = null,
    val backupIntegrityMessage: String? = null,

    // QA, Code Map, Environment Health, Storage Breakdown, My Apps & Asset Audit
    val qaResults: List<QaCheckResult> = emptyList(),
    val codeMapReport: CodeMapReport? = null,
    val envHealth: EnvironmentHealthReport? = null,
    val storageBreakdown: StorageBreakdown? = null,
    val dbIntegritySummary: String? = null,
    val myApplications: List<MyApplicationRecord> = emptyList(),
    val resourceAuditItems: List<ResourceAuditItem> = emptyList(),
    val lastSettingsExportPath: String? = null,

    // Storage & Notifications & Device Permissions
    val storageUsageBytes: Long = 0L,
    val isNotificationPermissionGranted: Boolean = false,
    val isInstallPermissionGranted: Boolean = false,
    val pendingInstallPromptFile: File? = null,
    val persistedFolderUris: List<String> = emptyList(),
    val activeDownloadFolderLabel: String? = null,
    val notifications: List<TaskNotification> = emptyList(),
    val topBanner: TopBannerNotification? = null,
    val snackbarMessage: String? = null
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsDataStore(application)
    private val credentialStore = SecureCredentialStore(application)
    private val notificationManager = StudioNotificationManager(application)
    private val db = StudioDatabase.getInstance(application)
    private val dao = db.studioDao()
    private val dbIntegrity = DatabaseIntegrityManager(application)

    val workspaceRepo = ProjectWorkspaceRepository(application)
    val apkRepo = ApkToolRepository(application)
    val apkAdvancedBridge = ApkToolAdvancedBridge(application, apkRepo)
    private val buildEngine = BuildPipelineEngine(application)
    private val toolchainRepo = ToolchainRepository(application)
    private val signingRepo = SigningRepository(application)
    private val githubRepo = GitHubRepository()
    private val securityEngine = SecurityDiagnosticsEngine(application)
    private val backupRepo = BackupRepository(application)
    private val codeMapEngine = CodeMapScannerEngine(application)
    private val envHealthEngine = EnvironmentHealthEngine(application)
    private val assetStudioEngine = AssetStudioEngine(application)
    private val testQaEngine = TestQaEngine(application)

    val settings: StateFlow<AppSettingsState> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, settingsStore.readInitialSync())

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var activeBuildJob: Job? = null
    private var activeImportJob: Job? = null
    private var ciPollingJob: Job? = null
    private var editorSaveJob: Job? = null
    private var previewReloadJob: Job? = null
    private var bannerDismissJob: Job? = null
    private var lastUndoPushMs: Long = 0L
    private var lastBackgroundTimestampMs: Long = 0L
    private var lastBuildSigningPassword: String = ""
    private val artifactHashCache = ConcurrentHashMap<String, String>()
    private val savedTabsByProject = LinkedHashMap<String, Pair<List<OpenEditorTab>, String?>>()

    private val artifactsDir: File
        get() = File(getApplication<Application>().filesDir, "tkstudio/ci_artifacts").apply { mkdirs() }

    val tkGit: TkGitController by lazy {
        TkGitController(
            app = getApplication(),
            scope = viewModelScope,
            dao = dao,
            workspaceRepo = workspaceRepo,
            signingRepo = signingRepo,
            apkRepo = apkRepo,
            notificationManager = notificationManager,
            onProjectsChanged = { refreshProjectsOnly() },
            onShowBanner = { title, message, isError, isProgress ->
                showTopBanner(title = title, message = message, isError = isError, isProgress = isProgress)
            },
            onPresentCompletedBuild = { record, savedPath ->
                _uiState.update {
                    it.copy(
                        completedBuildRecord = record,
                        completedBuildSavedPath = savedPath
                    )
                }
            }
        )
    }

    init {
        notificationManager.ensureChannels()
        refreshDevicePermissionsStatus()
        tkGit
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                settingsStore.migrateLegacyTokenIfNeeded(credentialStore)
                coroutineScope {
                    val toolsD = async { toolchainRepo.inspectToolchain() }
                    val permsD = async { securityEngine.getDeclaredPermissions() }
                    val envD = async { envHealthEngine.inspectHealth() }
                    val cacheCountD = async { runCatching { dao.countCacheEntries() }.getOrDefault(0) }
                    val cleanupD = async {
                        runCatching {
                            dao.getPendingOrInterruptedBuilds()
                                .filter { it.status == "RUNNING" }
                                .forEach { stale ->
                                    dao.upsertBuildQueue(
                                        stale.copy(status = "INTERRUPTED", updatedAt = System.currentTimeMillis())
                                    )
                                }
                        }
                    }
                    val recoveryD = async { runCatching { dao.getAllRecoveryRecords() }.getOrDefault(emptyList()) }
                    val dbReportD = async { runCatching { dbIntegrity.inspectAndVerify(db) }.getOrNull() }
                    val settingsD = async { settings.first() }
                    val projectsD = async { workspaceRepo.loadProjects() }
                    val buildsD = async { buildEngine.loadHistory() }
                    val keysD = async { signingRepo.loadKeys() }
                    val snapsD = async { backupRepo.loadSnapshots() }
                    val breakdownD = async { envHealthEngine.computeStorageBreakdown() }
                    val artsD = async { loadDownloadedArtifactsFromDisk() }

                    cleanupD.await()
                    val tools = toolsD.await()
                    val toolEnv = toolchainRepo.inspectEnvironment(tools)
                    val currentSettings = settingsD.await()
                    val lockPolicy = credentialStore.loadPinLockStatus(
                        enabled = currentSettings.pinLockEnabled,
                        autoLockSeconds = currentSettings.autoLockSeconds
                    )
                    val breakdown = breakdownD.await()
                    StartupSnapshot(
                        tools = tools,
                        toolEnv = toolEnv,
                        perms = permsD.await(),
                        env = envD.await(),
                        cacheCount = cacheCountD.await(),
                        recovery = recoveryD.await(),
                        dbReport = dbReportD.await(),
                        currentSettings = currentSettings,
                        lockPolicy = lockPolicy,
                        projects = projectsD.await(),
                        builds = buildsD.await(),
                        keys = keysD.await(),
                        snaps = snapsD.await(),
                        storage = breakdown.projectsBytes,
                        breakdown = breakdown,
                        downloadedArts = artsD.await()
                    )
                }
            }

            StudioEventLogger.log(
                "INFO",
                "Startup",
                "Initialized workspace (${loaded.projects.size} projects, DB v${loaded.dbReport?.schemaVersion ?: 2} ${loaded.dbReport?.integrityMessage ?: "checked"})"
            )

            _uiState.update { state ->
                val effectiveProjects = (state.projects + loaded.projects).distinctBy { it.id }
                val defaultProject = effectiveProjects.firstOrNull()
                val liveId = state.liveProjectId?.takeIf { id -> effectiveProjects.any { it.id == id } }
                    ?: if (loaded.currentSettings.openLastProjectOnStartup) defaultProject?.id else null
                val buildId = state.selectedBuildProjectId?.takeIf { id -> effectiveProjects.any { it.id == id } } ?: defaultProject?.id
                val myApps = MyApplicationsEngine.deriveApplications(effectiveProjects, loaded.builds, loaded.keys, loaded.downloadedArts)
                state.copy(
                    isInitializing = false,
                    projects = effectiveProjects,
                    buildHistory = loaded.builds,
                    toolchainItems = loaded.tools,
                    toolchainEnvReport = loaded.toolEnv,
                    signingKeys = loaded.keys,
                    backups = loaded.snaps,
                    declaredPermissions = loaded.perms,
                    threatModelChecklist = securityEngine.getThreatModelChecklist(),
                    appLockPolicy = loaded.lockPolicy,
                    isAppLocked = loaded.lockPolicy.enabled && loaded.lockPolicy.hasPinConfigured && state.isInitializing,
                    downloadedArtifacts = loaded.downloadedArts,
                    myApplications = myApps,
                    storageUsageBytes = loaded.storage,
                    envHealth = loaded.env,
                    storageBreakdown = loaded.breakdown,
                    dbIntegritySummary = loaded.dbReport?.let { "Room DB v${it.schemaVersion}: ${it.integrityMessage}" },
                    incrementalCacheCount = loaded.cacheCount,
                    recoveryDrafts = loaded.recovery,
                    liveProjectId = liveId,
                    selectedBuildProjectId = buildId,
                    splitRatio = loaded.currentSettings.defaultSplitRatio,
                    previewViewport = loaded.currentSettings.defaultPreviewViewport,
                    selectedBuildProfile = loaded.currentSettings.defaultBuildProfile
                )
            }
            val activeBuildId = _uiState.value.selectedBuildProjectId
            val activeBuildProj = _uiState.value.projects.firstOrNull { it.id == activeBuildId }
                ?: _uiState.value.projects.firstOrNull()
            activeBuildProj?.let { proj ->
                if (loaded.currentSettings.openLastProjectOnStartup &&
                    _uiState.value.liveProjectId == null &&
                    _uiState.value.activeTabPath == null &&
                    _uiState.value.liveProjectFiles.isEmpty()
                ) {
                    selectLiveCodingProject(proj.id)
                }
                selectBuildProject(proj.id)
                refreshLocalGit(proj)
            }
            tkGit.refreshEnvironment(_uiState.value.projects)
        }
    }

    private data class StartupSnapshot(
        val tools: List<ToolchainItem>,
        val toolEnv: ToolchainEnvironmentReport,
        val perms: List<String>,
        val env: EnvironmentHealthReport,
        val cacheCount: Int,
        val recovery: List<CrashRecoveryEntity>,
        val dbReport: DatabaseIntegrityManager.DbHealthReport?,
        val currentSettings: AppSettingsState,
        val lockPolicy: AppLockPolicyConfig,
        val projects: List<ProjectMetadata>,
        val builds: List<BuildRecord>,
        val keys: List<SigningKeyInfo>,
        val snaps: List<BackupSnapshot>,
        val storage: Long,
        val breakdown: StorageBreakdown,
        val downloadedArts: List<DownloadedArtifactRecord>
    )

    fun dismissTopBanner() {
        bannerDismissJob?.cancel()
        _uiState.update { it.copy(topBanner = null, snackbarMessage = null) }
    }

    fun clearSnackbar() = dismissTopBanner()

    private fun showTopBanner(
        title: String,
        message: String,
        isError: Boolean = false,
        isProgress: Boolean = false,
        autoDismissMs: Long = 3500L
    ) {
        val banner = TopBannerNotification(
            id = UUID.randomUUID().toString().take(8),
            title = title,
            message = message,
            isError = isError,
            isProgress = isProgress
        )
        _uiState.update { it.copy(topBanner = banner, snackbarMessage = null) }
        bannerDismissJob?.cancel()
        if (!isProgress && autoDismissMs > 0L) {
            bannerDismissJob = viewModelScope.launch {
                delay(autoDismissMs)
                _uiState.update { st ->
                    if (st.topBanner?.id == banner.id) st.copy(topBanner = null) else st
                }
            }
        }
    }

    fun showMessage(
        msg: String,
        isError: Boolean = false,
        title: String = if (isError) "Action Failed" else "TK Studio"
    ) {
        val safeMsg = StudioEventLogger.redact(msg)
        StudioEventLogger.log(if (isError) "WARN" else "INFO", "StudioUI", safeMsg)
        val note = TaskNotification(
            id = UUID.randomUUID().toString().take(8),
            title = title,
            detail = safeMsg,
            timestamp = System.currentTimeMillis(),
            isError = isError
        )
        _uiState.update {
            it.copy(notifications = (listOf(note) + it.notifications).take(25))
        }
        showTopBanner(title = title, message = safeMsg, isError = isError, isProgress = false)
    }

    // --- Settings & Theme (never resets editor/build state) ---
    fun updateSettings(transform: (AppSettingsState) -> AppSettingsState) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun setTheme(themeId: StudioThemeId) = updateSettings { it.copy(themeId = themeId) }
    fun setBrightness(mode: ThemeBrightnessMode) = updateSettings { it.copy(brightnessMode = mode) }

    fun toggleTutorialBookmark(lessonId: String) {
        updateSettings {
            val next = if (lessonId in it.bookmarkedTutorials) it.bookmarkedTutorials - lessonId else it.bookmarkedTutorials + lessonId
            it.copy(bookmarkedTutorials = next)
        }
    }

    fun toggleTutorialStep(stepKey: String) {
        updateSettings {
            val next = if (stepKey in it.completedTutorialSteps) it.completedTutorialSteps - stepKey else it.completedTutorialSteps + stepKey
            it.copy(completedTutorialSteps = next)
        }
    }

    fun resetAllSettingsToDefaults() {
        viewModelScope.launch {
            settingsStore.resetAllToDefaultsPreserveAuth()
            showMessage("Reset all settings to defaults (GitHub auth, PIN & tutorial progress preserved)")
        }
    }

    fun exportSanitizedSettingsJsonFile() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(getApplication<Application>().filesDir, "tkstudio/exports").apply { mkdirs() }
                    val file = File(dir, "tkstudio_settings_${System.currentTimeMillis()}.json")
                    file.writeText(SettingsDataStore.exportSanitizedSettingsJson(settings.value))
                    file
                }
            }.onSuccess { file ->
                _uiState.update { it.copy(lastSettingsExportPath = file.absolutePath) }
                showMessage("Exported sanitized settings: ${file.name}")
            }.onFailure { err ->
                showMessage("Settings export failed: ${err.message}", isError = true)
            }
        }
    }

    // --- Crash / Draft Recovery (#47) ---
    fun dismissRecoveryDraft(id: String) {
        viewModelScope.launch {
            dao.deleteRecovery(id)
            _uiState.update { it.copy(recoveryDrafts = dao.getAllRecoveryRecords()) }
        }
    }

    fun restoreRecoveryDraft(draft: CrashRecoveryEntity) {
        viewModelScope.launch {
            if (draft.kind == "BUILD_TASK") {
                dao.deleteRecovery(draft.id)
                selectBuildProject(draft.projectId)
                _uiState.update { it.copy(recoveryDrafts = dao.getAllRecoveryRecords()) }
                showMessage("Restored interrupted build context for ${File(draft.targetPath).name}")
                return@launch
            }
            val written = withContext(Dispatchers.IO) {
                val target = File(draft.targetPath)
                if (!target.isDirectory && target.parentFile?.exists() == true) {
                    target.writeText(draft.payload)
                    true
                } else false
            }
            dao.deleteRecovery(draft.id)
            _uiState.update { st ->
                val nextTabs = if (written) {
                    st.openTabs.map { t ->
                        if (t.absolutePath == draft.targetPath) t.copy(content = draft.payload, savedContent = draft.payload) else t
                    }
                } else st.openTabs
                st.copy(
                    recoveryDrafts = dao.getAllRecoveryRecords(),
                    openTabs = nextTabs,
                    previewRevision = st.previewRevision + 1
                )
            }
            showMessage(
                if (written) "Recovered draft for ${File(draft.targetPath).name}"
                else "Cleared unavailable draft record",
                isError = !written
            )
        }
    }

    // --- Projects & Explorer ---
    fun setProjectFilter(filter: ProjectFilter) = _uiState.update { it.copy(projectFilter = filter) }
    fun setProjectTypeFilter(type: ProjectType?) = _uiState.update { it.copy(projectTypeFilter = type) }
    fun setProjectSearch(q: String) = _uiState.update { it.copy(projectSearchQuery = q) }
    fun toggleProjectGridView() = _uiState.update { it.copy(projectGridView = !it.projectGridView) }

    fun createProject(name: String, type: ProjectType, packageId: String = "com.tkofficial.app") {
        createProjectWithOptions(name, type, packageId, com.example.model.ProjectCreationOptions())
    }

    fun createProjectWithOptions(
        name: String,
        type: ProjectType,
        packageId: String = "com.tkofficial.app",
        options: com.example.model.ProjectCreationOptions = com.example.model.ProjectCreationOptions()
    ) {
        viewModelScope.launch {
            val created = workspaceRepo.createProject(name, type, packageId, options)
            if (type == ProjectType.JAVA_ANDROID || type == ProjectType.ANDROID_KOTLIN) {
                withContext(Dispatchers.IO) {
                    val dir = File(created.directoryPath)
                    val branch = settings.value.githubBranch.ifBlank { "main" }
                    LocalGitEngine.initRepo(dir, branch)
                    LocalGitEngine.commitStaged(
                        projectDir = dir,
                        message = "Initial ${type.label} scaffold with Gradle & CI",
                        authorName = settings.value.gitAuthorName.ifBlank { "TK Studio" },
                        authorEmail = settings.value.gitAuthorEmail.ifBlank { "dev@tkstudio.local" },
                        stageAllIfEmpty = true
                    )
                }
            }
            val projects = workspaceRepo.loadProjects()
            val breakdown = envHealthEngine.computeStorageBreakdown()
            _uiState.update {
                it.copy(
                    projects = projects,
                    storageUsageBytes = breakdown.projectsBytes,
                    storageBreakdown = breakdown,
                    selectedBuildProjectId = created.id,
                    selectedGitProjectId = created.id
                )
            }
            selectBuildProject(created.id)
            selectLiveCodingProject(created.id)
            if (type == ProjectType.JAVA_ANDROID || type == ProjectType.ANDROID_KOTLIN) {
                refreshLocalGit(created)
            }
            tkGit.refreshEnvironment(projects)
            tkGit.selectProject(created)
            val gitNote = if (type == ProjectType.JAVA_ANDROID || type == ProjectType.ANDROID_KOTLIN) {
                " • Git & GitHub CI ready"
            } else {
                ""
            }
            showMessage(
                "Created '${created.name}' (${created.fileCount} files)$gitNote",
                title = "Project Ready"
            )
        }
    }

    fun importZipProject(uri: Uri) {
        activeImportJob?.cancel()
        activeImportJob = viewModelScope.launch {
            showTopBanner("Importing ZIP", "Scanning and extracting project archive...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 1004,
                title = "Importing Project ZIP",
                message = "Extracting archive safely into workspace...",
                deepLinkRoute = "project"
            )
            _uiState.update {
                it.copy(
                    isImportingProject = true,
                    importStageLabel = "Scanning Archive",
                    importDetailText = "Validating ZIP entries..."
                )
            }
            val result = workspaceRepo.importZipProject(
                uri = uri,
                zipSlipGuard = settings.value.zipSlipGuardEnabled
            ) { count, entry ->
                _uiState.update {
                    it.copy(importStageLabel = "Extracting ($count files)", importDetailText = entry)
                }
            }
            result.onSuccess { proj ->
                val projects = workspaceRepo.loadProjects()
                val breakdown = envHealthEngine.computeStorageBreakdown()
                _uiState.update {
                    it.copy(
                        isImportingProject = false,
                        projects = projects,
                        storageUsageBytes = breakdown.projectsBytes,
                        storageBreakdown = breakdown
                    )
                }
                selectBuildProject(proj.id)
                selectLiveCodingProject(proj.id)
                tkGit.refreshEnvironment(projects)
                tkGit.selectProject(proj)
                val doneMsg = "Imported '${proj.name}' (${proj.fileCount} files)"
                showMessage(doneMsg, title = "Import Complete")
                notificationManager.postTaskNotification(
                    id = 1004,
                    title = "Import Complete",
                    message = doneMsg,
                    deepLinkRoute = "project"
                )
            }.onFailure { err ->
                _uiState.update { it.copy(isImportingProject = false) }
                val failMsg = "Import failed: ${err.message}"
                showMessage(failMsg, isError = true, title = "Import Failed")
                notificationManager.postTaskNotification(
                    id = 1004,
                    title = "Import Failed",
                    message = err.message ?: "ZIP import error",
                    deepLinkRoute = "project"
                )
            }
        }
    }

    fun cancelImport() {
        activeImportJob?.cancel()
        _uiState.update { it.copy(isImportingProject = false) }
        showMessage("Archive import cancelled")
    }

    fun exportProjectZip(project: ProjectMetadata, destUri: Uri) {
        viewModelScope.launch {
            showTopBanner("Exporting ZIP", "Packing ${project.name}...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 1005,
                title = "Exporting ${project.name}",
                message = "Compressing project archive...",
                deepLinkRoute = "project"
            )
            workspaceRepo.exportProjectZip(project, destUri).onSuccess { bytes ->
                val msg = "Exported ${project.name} (${bytes / 1024} KB)"
                showMessage(msg, title = "Export Complete")
                notificationManager.postTaskNotification(
                    id = 1005,
                    title = "ZIP Export Complete",
                    message = msg,
                    deepLinkRoute = "project"
                )
            }.onFailure {
                val msg = "Export failed: ${it.message}"
                showMessage(msg, isError = true, title = "Export Failed")
                notificationManager.postTaskNotification(
                    id = 1005,
                    title = "ZIP Export Failed",
                    message = it.message ?: "Export error",
                    deepLinkRoute = "project"
                )
            }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            workspaceRepo.renameProject(projectId, newName)
            refreshProjectsOnly()
            showMessage("Project renamed")
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch {
            val copy = workspaceRepo.duplicateProject(projectId)
            refreshProjectsOnly()
            if (copy != null) showMessage("Duplicated as '${copy.name}'")
        }
    }

    fun toggleFavoriteProject(projectId: String) {
        viewModelScope.launch {
            workspaceRepo.toggleFavorite(projectId)
            refreshProjectsOnly()
        }
    }

    fun toggleArchiveProject(projectId: String) {
        viewModelScope.launch {
            workspaceRepo.toggleArchive(projectId)
            refreshProjectsOnly()
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            workspaceRepo.deleteProject(projectId)
            dao.clearProjectCache(projectId)
            _uiState.update { state ->
                val remainingTabs = state.openTabs.filterNot { it.projectId == projectId }
                val nextActive = if (state.activeTabPath != null && remainingTabs.none { it.absolutePath == state.activeTabPath }) {
                    remainingTabs.lastOrNull()?.absolutePath
                } else state.activeTabPath
                state.copy(
                    explorerProject = if (state.explorerProject?.id == projectId) null else state.explorerProject,
                    openTabs = remainingTabs,
                    activeTabPath = nextActive,
                    liveProjectId = if (state.liveProjectId == projectId) null else state.liveProjectId,
                    liveProjectFiles = if (state.liveProjectId == projectId) emptyList() else state.liveProjectFiles,
                    selectedBuildProjectId = if (state.selectedBuildProjectId == projectId) null else state.selectedBuildProjectId,
                    incrementalCacheCount = dao.countCacheEntries()
                )
            }
            refreshProjectsOnly()
            showMessage("Project deleted")
        }
    }

    fun openProjectExplorer(project: ProjectMetadata, relativePath: String = "") {
        if (_uiState.value.selectedBuildProjectId != project.id) {
            selectBuildProject(project.id)
        }
        viewModelScope.launch {
            val nodes = workspaceRepo.listDirectory(project, relativePath)
            _uiState.update {
                it.copy(
                    explorerProject = project,
                    explorerRelativePath = relativePath,
                    explorerNodes = sortNodes(nodes, it.explorerSortMode),
                    explorerSelectedPaths = emptySet(),
                    explorerMultiSelect = false
                )
            }
        }
    }

    fun closeProjectExplorer() {
        _uiState.update {
            it.copy(explorerProject = null, explorerRelativePath = "", explorerNodes = emptyList(), explorerMultiSelect = false)
        }
    }

    fun setExplorerSearch(q: String) = _uiState.update { it.copy(explorerSearchQuery = q) }

    fun setExplorerSort(mode: ExplorerSortMode) {
        _uiState.update { state ->
            state.copy(explorerSortMode = mode, explorerNodes = sortNodes(state.explorerNodes, mode))
        }
    }

    fun toggleExplorerMultiSelect() {
        _uiState.update { it.copy(explorerMultiSelect = !it.explorerMultiSelect, explorerSelectedPaths = emptySet()) }
    }

    fun toggleExplorerNodeSelection(absPath: String) {
        _uiState.update { state ->
            val next = if (absPath in state.explorerSelectedPaths) state.explorerSelectedPaths - absPath
            else state.explorerSelectedPaths + absPath
            state.copy(explorerSelectedPaths = next)
        }
    }

    fun createExplorerEntry(name: String, isDirectory: Boolean) {
        createExplorerEntryInDir(_uiState.value.explorerRelativePath, name, isDirectory)
    }

    fun createExplorerEntryInDir(relativeDir: String, name: String, isDirectory: Boolean) {
        val proj = _uiState.value.explorerProject ?: return
        val currentRel = _uiState.value.explorerRelativePath
        viewModelScope.launch {
            workspaceRepo.createFileOrFolder(proj, relativeDir, name, isDirectory).onSuccess {
                openProjectExplorer(proj, currentRel)
                refreshProjectsOnly()
                _uiState.update { it.copy(explorerRevision = it.explorerRevision + 1) }
                if (_uiState.value.liveProjectId == proj.id) {
                    _uiState.update { it.copy(liveProjectFiles = workspaceRepo.listAllEditableFiles(proj)) }
                }
            }.onFailure {
                showMessage("Create failed: ${it.message}", isError = true)
            }
        }
    }

    fun deleteExplorerNode(absPath: String) {
        val proj = _uiState.value.explorerProject ?: return
        val currentRel = _uiState.value.explorerRelativePath
        viewModelScope.launch {
            workspaceRepo.deleteNodes(proj.id, listOf(absPath))
            openProjectExplorer(proj, currentRel)
            refreshProjectsOnly()
            _uiState.update { st ->
                val remainingTabs = st.openTabs.filterNot { it.absolutePath == absPath || it.absolutePath.startsWith("$absPath${File.separator}") }
                val nextActive = if (st.activeTabPath == absPath || st.activeTabPath?.startsWith("$absPath${File.separator}") == true) {
                    remainingTabs.firstOrNull()?.absolutePath
                } else st.activeTabPath
                st.copy(
                    explorerRevision = st.explorerRevision + 1,
                    openTabs = remainingTabs,
                    activeTabPath = nextActive,
                    liveProjectFiles = if (st.liveProjectId == proj.id) workspaceRepo.listAllEditableFiles(proj) else st.liveProjectFiles
                )
            }
            showMessage("Deleted '${File(absPath).name}'")
        }
    }

    fun scaffoldExplorerProjectBuildFiles(project: ProjectMetadata) {
        viewModelScope.launch {
            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                com.example.data.tkgit.TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(
                    projectDir = File(project.directoryPath),
                    project = project,
                    overwriteExisting = false
                )
            }
            val updatedProjects = workspaceRepo.loadProjects()
            openProjectExplorer(project, _uiState.value.explorerRelativePath)
            _uiState.update { st ->
                st.copy(
                    projects = updatedProjects,
                    explorerRevision = st.explorerRevision + 1,
                    liveProjectFiles = if (st.liveProjectId == project.id) workspaceRepo.listAllEditableFiles(project) else st.liveProjectFiles
                )
            }
            tkGit.refreshEnvironment(updatedProjects)
            tkGit.selectProject(project)
            showMessage(result.summary, title = "Gradle & CI Ready")
        }
    }

    fun renameExplorerNode(absPath: String, newName: String) {
        val proj = _uiState.value.explorerProject ?: return
        val rel = _uiState.value.explorerRelativePath
        viewModelScope.launch {
            val ok = workspaceRepo.renameNode(proj.id, absPath, newName)
            if (!ok) {
                showMessage("Rename failed: invalid name, duplicate, or protected path.", isError = true)
                return@launch
            }
            val cleanName = newName.trim()
            val oldFile = File(absPath)
            val renamedFile = File(oldFile.parentFile, cleanName)
            val projRoot = File(proj.directoryPath)
            val renamedRel = runCatching {
                renamedFile.relativeTo(projRoot).path.replace(File.separatorChar, '/')
            }.getOrNull()
            _uiState.update { st ->
                val updatedTabs = st.openTabs.map { t ->
                    if (t.absolutePath == absPath) {
                        t.copy(
                            absolutePath = renamedFile.absolutePath,
                            relativePath = renamedRel ?: t.relativePath,
                            fileName = renamedFile.name
                        )
                    } else t
                }
                val nextActive = if (st.activeTabPath == absPath) renamedFile.absolutePath else st.activeTabPath
                st.copy(
                    openTabs = updatedTabs,
                    activeTabPath = nextActive,
                    liveProjectFiles = if (st.liveProjectId == proj.id) workspaceRepo.listAllEditableFiles(proj) else st.liveProjectFiles
                )
            }
            openProjectExplorer(proj, rel)
            refreshProjectsOnly()
        }
    }

    fun deleteSelectedExplorerNodes() {
        val proj = _uiState.value.explorerProject ?: return
        val rel = _uiState.value.explorerRelativePath
        val paths = _uiState.value.explorerSelectedPaths.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            workspaceRepo.deleteNodes(proj.id, paths)
            val deletedSet = paths.toSet()
            _uiState.update { st ->
                val remainingTabs = st.openTabs.filterNot { tab ->
                    tab.absolutePath in deletedSet || deletedSet.any { dirPath ->
                        tab.absolutePath.startsWith(dirPath + File.separator)
                    }
                }
                val nextActive = if (st.activeTabPath != null && remainingTabs.none { it.absolutePath == st.activeTabPath }) {
                    remainingTabs.lastOrNull()?.absolutePath
                } else st.activeTabPath
                st.copy(
                    openTabs = remainingTabs,
                    activeTabPath = nextActive,
                    liveProjectFiles = if (st.liveProjectId == proj.id) workspaceRepo.listAllEditableFiles(proj) else st.liveProjectFiles
                )
            }
            openProjectExplorer(proj, rel)
            refreshProjectsOnly()
            showMessage("Deleted ${paths.size} item(s)")
        }
    }

    fun importFileIntoExplorer(uri: Uri) {
        val proj = _uiState.value.explorerProject ?: return
        val rel = _uiState.value.explorerRelativePath
        viewModelScope.launch {
            workspaceRepo.importDocumentIntoDir(proj, rel, uri).onSuccess { node ->
                if (_uiState.value.liveProjectId == proj.id) {
                    _uiState.update { it.copy(liveProjectFiles = workspaceRepo.listAllEditableFiles(proj)) }
                }
                openProjectExplorer(proj, rel)
                refreshProjectsOnly()
                showMessage("Imported ${node.name}")
            }.onFailure {
                showMessage("File import failed: ${it.message}", isError = true)
            }
        }
    }

    // --- Live Coding ---
    fun markLiveSetupConfirmed(confirmed: Boolean = true) {
        _uiState.update { it.copy(hasConfirmedLiveSetup = confirmed) }
    }

    fun selectLiveCodingLanguage(language: LiveCodingLanguage) {
        _uiState.update { it.copy(liveSelectedLanguage = language, hasConfirmedLiveSetup = true) }
        evaluateLiveCodingRuntime(logToConsole = false)
    }

    fun createLiveLanguageProject(
        language: LiveCodingLanguage,
        projectName: String,
        packageId: String = "com.tkofficial.app"
    ) {
        val cleanName = projectName.trim().ifBlank { "TK ${language.label.substringBefore(' ')}" }
        val cleanPkg = packageId.ifBlank {
            "com.tkofficial." + cleanName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
        }
        viewModelScope.launch {
            val created = workspaceRepo.createProject(cleanName, language.projectType, cleanPkg)
            val projects = workspaceRepo.loadProjects()
            val breakdown = envHealthEngine.computeStorageBreakdown()
            _uiState.update {
                it.copy(
                    projects = projects,
                    storageUsageBytes = breakdown.projectsBytes,
                    storageBreakdown = breakdown,
                    selectedBuildProjectId = created.id,
                    liveSelectedLanguage = language,
                    hasConfirmedLiveSetup = true
                )
            }
            selectBuildProject(created.id)
            selectLiveCodingProject(created.id)
            tkGit.refreshEnvironment(projects)
            tkGit.selectProject(created)
            showMessage("Ready: '${created.name}' (${language.label})", title = "Workspace Ready")
        }
    }

    fun selectLiveCodingProject(projectId: String) {
        if (_uiState.value.selectedBuildProjectId != projectId) {
            selectBuildProject(projectId)
        }
        viewModelScope.launch {
            flushPendingEditorSave(null)
            val prevState = _uiState.value
            val prevProjectId = prevState.liveProjectId
            if (prevProjectId != null && prevProjectId != projectId) {
                val prevTabs = prevState.openTabs.filter { it.projectId == prevProjectId }
                val prevActive = prevState.activeTabPath?.takeIf { path -> prevTabs.any { it.absolutePath == path } }
                savedTabsByProject[prevProjectId] = prevTabs to prevActive
            }

            val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return@launch
            val files = withContext(Dispatchers.IO) { workspaceRepo.listAllEditableFiles(proj) }
            val detectedLang = MultiLanguageLiveRuntime.detectLanguage(proj.type, proj.entryFile)

            val savedPair = savedTabsByProject[projectId]
            val existingScopedTabs = (savedPair?.first ?: _uiState.value.openTabs.filter { it.projectId == projectId })
                .filter { File(it.absolutePath).isFile }
            val restoredActive = savedPair?.second?.takeIf { p -> existingScopedTabs.any { it.absolutePath == p } }
                ?: existingScopedTabs.lastOrNull()?.absolutePath

            _uiState.update {
                it.copy(
                    liveProjectId = projectId,
                    liveProjectFiles = files,
                    openTabs = existingScopedTabs,
                    activeTabPath = restoredActive,
                    liveSelectedLanguage = detectedLang,
                    livePythonInputs = if (prevProjectId != projectId) emptyList() else it.livePythonInputs
                )
            }
            if (existingScopedTabs.isEmpty()) {
                val entry = files.firstOrNull { it.relativePath == proj.entryFile } ?: files.firstOrNull()
                if (entry != null) openFileInLiveCoding(proj.id, entry)
            } else {
                evaluateLiveCodingRuntime(logToConsole = false)
            }
        }
    }

    fun openFileInLiveCoding(projectId: String, node: WorkspaceNode) {
        viewModelScope.launch {
            val scopedTabs = _uiState.value.openTabs.filter { it.projectId == projectId }
            val existing = scopedTabs.firstOrNull { it.absolutePath == node.absolutePath }
            if (existing != null) {
                val proj = _uiState.value.projects.firstOrNull { it.id == projectId }
                val lang = if (proj != null) MultiLanguageLiveRuntime.detectLanguage(proj.type, existing.relativePath) else null
                _uiState.update {
                    it.copy(
                        openTabs = scopedTabs,
                        activeTabPath = existing.absolutePath,
                        liveSelectedLanguage = lang ?: it.liveSelectedLanguage
                    )
                }
                savedTabsByProject[projectId] = scopedTabs to existing.absolutePath
                evaluateLiveCodingRuntime(logToConsole = false)
                return@launch
            }
            val text = withContext(Dispatchers.IO) { workspaceRepo.readFileText(node.absolutePath) }
            val tab = OpenEditorTab(
                projectId = projectId,
                relativePath = node.relativePath,
                absolutePath = node.absolutePath,
                fileName = node.name,
                content = text,
                savedContent = text
            )
            val proj = _uiState.value.projects.firstOrNull { it.id == projectId }
            val lang = if (proj != null) MultiLanguageLiveRuntime.detectLanguage(proj.type, tab.relativePath) else null
            _uiState.update { st ->
                val base = if (st.liveProjectId == projectId) st.openTabs.filter { it.projectId == projectId } else emptyList()
                val nextTabs = base.filterNot { it.absolutePath == tab.absolutePath } + tab
                savedTabsByProject[projectId] = nextTabs to tab.absolutePath
                st.copy(
                    liveProjectId = projectId,
                    openTabs = nextTabs,
                    activeTabPath = tab.absolutePath,
                    liveSelectedLanguage = lang ?: st.liveSelectedLanguage
                )
            }
            evaluateLiveCodingRuntime(logToConsole = false)
        }
    }

    fun selectEditorTab(absPath: String) {
        val currentActive = _uiState.value.activeTabPath
        if (currentActive != null && currentActive != absPath) {
            viewModelScope.launch { flushPendingEditorSave(currentActive) }
        }
        val tab = _uiState.value.openTabs.firstOrNull { it.absolutePath == absPath }
        val proj = _uiState.value.projects.firstOrNull { it.id == tab?.projectId }
        val lang = if (proj != null && tab != null) MultiLanguageLiveRuntime.detectLanguage(proj.type, tab.relativePath) else null
        _uiState.update { it.copy(activeTabPath = absPath, liveSelectedLanguage = lang ?: it.liveSelectedLanguage) }
        evaluateLiveCodingRuntime(logToConsole = false)
    }

    fun closeEditorTab(absPath: String) {
        editorSaveJob?.cancel()
        previewReloadJob?.cancel()
        _uiState.update { state ->
            val next = state.openTabs.filterNot { it.absolutePath == absPath }
            val nextActive = if (state.activeTabPath == absPath) next.lastOrNull()?.absolutePath else state.activeTabPath
            state.copy(openTabs = next, activeTabPath = nextActive)
        }
    }

    fun saveAndCloseEditorTab(absPath: String) {
        editorSaveJob?.cancel()
        previewReloadJob?.cancel()
        val tab = _uiState.value.openTabs.firstOrNull { it.absolutePath == absPath } ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    workspaceRepo.writeFileText(tab.projectId, tab.absolutePath, tab.content)
                    dao.deleteRecovery("draft:${tab.absolutePath}")
                }
            }.onSuccess {
                _uiState.update { state ->
                    val next = state.openTabs.filterNot { it.absolutePath == absPath }
                    val nextActive = if (state.activeTabPath == absPath) next.lastOrNull()?.absolutePath else state.activeTabPath
                    state.copy(
                        openTabs = next,
                        activeTabPath = nextActive,
                        previewRevision = state.previewRevision + 1
                    )
                }
                showMessage("Saved and closed ${tab.fileName}")
            }.onFailure { err ->
                showMessage("Save failed: ${err.message}", isError = true)
            }
        }
    }

    fun updateActiveEditorText(newText: String) {
        val activePath = _uiState.value.activeTabPath ?: return
        val now = System.currentTimeMillis()
        var changed = false
        _uiState.update { state ->
            val nextTabs = state.openTabs.map { tab ->
                if (tab.absolutePath == activePath && tab.content != newText) {
                    changed = true
                    val shouldPushUndo = tab.undoStack.isEmpty() ||
                        (now - lastUndoPushMs >= 650L) ||
                        abs(newText.length - tab.content.length) >= 12 ||
                        newText.endsWith('\n')
                    val nextUndo = if (shouldPushUndo) {
                        lastUndoPushMs = now
                        (tab.undoStack + tab.content).takeLast(40)
                    } else tab.undoStack
                    tab.copy(
                        content = newText,
                        undoStack = nextUndo,
                        redoStack = emptyList()
                    )
                } else tab
            }
            if (changed) state.copy(openTabs = nextTabs) else state
        }
        if (!changed) return

        editorSaveJob?.cancel()
        editorSaveJob = viewModelScope.launch {
            delay(350L)
            persistTabContent(activePath)
        }
        if (settings.value.previewAutoRefresh) {
            previewReloadJob?.cancel()
            previewReloadJob = viewModelScope.launch {
                delay(220L)
                evaluateLiveCodingRuntime(logToConsole = false)
            }
        }
    }

    private suspend fun persistTabContent(absPath: String) {
        val tab = _uiState.value.openTabs.firstOrNull { it.absolutePath == absPath } ?: return
        withContext(Dispatchers.IO) {
            if (settings.value.editorAutosave) {
                workspaceRepo.writeFileText(tab.projectId, tab.absolutePath, tab.content)
                markTabSaved(tab.absolutePath, tab.content)
                dao.deleteRecovery("draft:${tab.absolutePath}")
            } else {
                dao.upsertRecovery(
                    CrashRecoveryEntity(
                        id = "draft:${tab.absolutePath}",
                        kind = "EDITOR_DRAFT",
                        projectId = tab.projectId,
                        targetPath = tab.absolutePath,
                        payload = tab.content,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private suspend fun flushPendingEditorSave(targetPath: String?) {
        val hadPending = editorSaveJob?.isActive == true
        editorSaveJob?.cancel()
        previewReloadJob?.cancel()
        val path = targetPath ?: _uiState.value.activeTabPath ?: return
        if (hadPending) {
            persistTabContent(path)
        }
    }

    fun saveActiveEditorTab() {
        editorSaveJob?.cancel()
        previewReloadJob?.cancel()
        val activePath = _uiState.value.activeTabPath ?: return
        val tab = _uiState.value.openTabs.firstOrNull { it.absolutePath == activePath } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workspaceRepo.writeFileText(tab.projectId, tab.absolutePath, tab.content)
                dao.deleteRecovery("draft:${tab.absolutePath}")
            }
            markTabSaved(tab.absolutePath, tab.content)
            _uiState.update { it.copy(previewRevision = it.previewRevision + 1) }
            showMessage("Saved ${tab.fileName}")
        }
    }

    fun undoActiveEditor() {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { state ->
            val next = state.openTabs.map { tab ->
                if (tab.absolutePath == activePath && tab.undoStack.isNotEmpty()) {
                    val prev = tab.undoStack.last()
                    tab.copy(
                        content = prev,
                        undoStack = tab.undoStack.dropLast(1),
                        redoStack = (tab.redoStack + tab.content).takeLast(40)
                    )
                } else tab
            }
            state.copy(openTabs = next)
        }
    }

    fun redoActiveEditor() {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { state ->
            val next = state.openTabs.map { tab ->
                if (tab.absolutePath == activePath && tab.redoStack.isNotEmpty()) {
                    val nxt = tab.redoStack.last()
                    tab.copy(
                        content = nxt,
                        undoStack = (tab.undoStack + tab.content).takeLast(40),
                        redoStack = tab.redoStack.dropLast(1)
                    )
                } else tab
            }
            state.copy(openTabs = next)
        }
    }

    fun replaceInActiveEditor(findText: String, replaceText: String, replaceAll: Boolean) {
        if (findText.isEmpty()) return
        val activePath = _uiState.value.activeTabPath ?: return
        val tab = _uiState.value.openTabs.firstOrNull { it.absolutePath == activePath } ?: return
        val updated = if (replaceAll) tab.content.replace(findText, replaceText)
        else tab.content.replaceFirst(findText, replaceText)
        if (updated != tab.content) {
            updateActiveEditorText(updated)
            showMessage("Replaced text in ${tab.fileName}")
        }
    }

    fun setLiveLayoutMode(mode: LiveCodingLayoutMode) = _uiState.update { it.copy(liveLayoutMode = mode) }
    fun setSplitRatio(ratio: Float) = _uiState.update { it.copy(splitRatio = ratio.coerceIn(0.25f, 0.75f)) }
    fun setPreviewViewport(vp: PreviewViewport) = _uiState.update { it.copy(previewViewport = vp) }
    fun setFullscreenPreview(full: Boolean) = _uiState.update { it.copy(isFullscreenPreview = full) }
    fun refreshWebPreview() {
        evaluateLiveCodingRuntime(logToConsole = true)
    }

    fun runLiveCodeNow() {
        evaluateLiveCodingRuntime(logToConsole = true)
    }

    fun updatePythonInputsAndRun(inputs: List<String>) {
        _uiState.update { it.copy(livePythonInputs = inputs) }
        evaluateLiveCodingRuntime(logToConsole = true)
    }

    fun openProjectFileByRelPath(projectId: String, relPath: String) {
        val state = _uiState.value
        val existingNode = state.liveProjectFiles.firstOrNull { it.relativePath == relPath }
        if (existingNode != null) {
            openFileInLiveCoding(projectId, existingNode)
            return
        }
        val proj = state.projects.firstOrNull { it.id == projectId } ?: return
        val file = File(proj.directoryPath, relPath)
        if (file.isFile) {
            openFileInLiveCoding(
                projectId,
                WorkspaceNode(
                    name = file.name,
                    relativePath = relPath,
                    absolutePath = file.absolutePath,
                    isDirectory = false,
                    sizeBytes = file.length(),
                    lastModified = file.lastModified(),
                    extension = file.extension.lowercase()
                )
            )
        }
    }

    fun createNewFileInLiveCoding(projectId: String, relativePathInput: String) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        val cleanRel = relativePathInput.trim().replace('\\', '/').trimStart('/')
        if (cleanRel.isBlank() || cleanRel.endsWith('/') || cleanRel.split('/').any { it.isBlank() || it == "." || it == ".." }) {
            showMessage("Invalid file name or path.", isError = true)
            return
        }
        val relParent = if ('/' in cleanRel) cleanRel.substringBeforeLast('/') else ""
        val fileName = cleanRel.substringAfterLast('/')
        viewModelScope.launch {
            val targetExists = withContext(Dispatchers.IO) {
                runCatching { WorkspaceSecurityCore.resolveConfinedChild(File(proj.directoryPath), relParent, fileName).exists() }.getOrDefault(false)
            }
            if (targetExists) {
                showMessage("File '$cleanRel' already exists in project.", isError = true)
                return@launch
            }
            val starter = buildStarterCodeForLiveFile(cleanRel, proj.packageId, proj.name)
            workspaceRepo.createFileOrFolder(
                project = proj,
                relativeParent = relParent,
                name = fileName,
                isDirectory = false,
                initialContent = starter
            ).onSuccess { createdNode ->
                val files = withContext(Dispatchers.IO) { workspaceRepo.listAllEditableFiles(proj) }
                val refreshedProjects = withContext(Dispatchers.IO) { workspaceRepo.loadProjects() }
                _uiState.update {
                    it.copy(
                        projects = refreshedProjects,
                        liveProjectFiles = files,
                        previewRevision = it.previewRevision + 1
                    )
                }
                openFileInLiveCoding(proj.id, createdNode)
                showMessage("Added '${createdNode.relativePath}'", title = "File Created")
            }.onFailure { err ->
                showMessage("Create file failed: ${err.message}", isError = true)
            }
        }
    }

    private fun buildStarterCodeForLiveFile(relPath: String, packageId: String, projectName: String): String {
        val fileName = relPath.substringAfterLast('/')
        val base = fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_]"), "").ifBlank { "Component" }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val pkg = packageId.ifBlank { "com.tkofficial.app" }
        return when (ext) {
            "kt" -> """package $pkg

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ${base}Screen() {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("$base")
        Button(onClick = {}) {
            Text("Continue")
        }
    }
}
""".trimIndent()
            "java" -> """package $pkg;

public class $base {
    public static void main(String[] args) {
        System.out.println("Hello from $base in $projectName");
    }
}
""".trimIndent()
            "tsx", "jsx" -> """'use client';

import React, { useState } from 'react';

export default function ${base}() {
  const [count, setCount] = useState(0);
  return (
    <div className="p-4 rounded-xl bg-slate-900 border">
      <h2 className="text-xl font-bold">$base</h2>
      <p className="text-sm text-slate-300">Ready to edit in TK Studio.</p>
      <button onClick={() => setCount(count + 1)}>
        Clicks: {count}
      </button>
    </div>
  );
}
""".trimIndent()
            "ts", "js" -> """export function helper(input) {
  return String(input || '').trim();
}
""".trimIndent()
            "py" -> """def run_module(label="$base"):
    print(f"Module active: {label}")

run_module()
""".trimIndent()
            "html", "htm" -> """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>$base</title>
</head>
<body>
  <main>
    <h1>$base</h1>
    <p>Created in TK Studio Live Coding.</p>
  </main>
</body>
</html>
""".trimIndent()
            "css" -> """/* $fileName */
.card {
  padding: 16px;
  border-radius: 14px;
}
""".trimIndent()
            "xml" -> """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="16dp">
    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="$base" />
</LinearLayout>
""".trimIndent()
            "json" -> """{
  "name": "$base"
}
""".trimIndent()
            else -> ""
        }
    }

    fun updateLiveUiNodeTextInCode(
        rawLiteral: String,
        newText: String,
        targetRelPath: String? = null,
        nearLineNumber: Int = 0
    ) {
        val state = _uiState.value
        val proj = state.projects.firstOrNull { it.id == state.liveProjectId } ?: return
        val cleanOld = rawLiteral.trim()
        val safeNew = newText.replace('\n', ' ').trim()
        if (cleanOld.isEmpty() || safeNew.isEmpty() || cleanOld == safeNew) return

        val relNormalized = targetRelPath?.replace('\\', '/')?.trimStart('/')?.takeIf { it.isNotBlank() }
        val openTarget = if (relNormalized != null) {
            state.openTabs.firstOrNull { it.projectId == proj.id && it.relativePath == relNormalized }
        } else {
            state.openTabs.firstOrNull { it.absolutePath == state.activeTabPath }
        }

        val targetAbsPath: String
        val currentText: String
        val wasOpenTab: Boolean
        if (openTarget != null) {
            targetAbsPath = openTarget.absolutePath
            currentText = openTarget.content
            wasOpenTab = true
        } else {
            val file = if (relNormalized != null) File(proj.directoryPath, relNormalized)
            else File(proj.directoryPath, proj.entryFile)
            if (!file.isFile) return
            targetAbsPath = file.absolutePath
            currentText = runCatching { file.readText() }.getOrDefault("")
            wasOpenTab = false
        }

        val updatedText = replaceUiLiteralNearLine(currentText, cleanOld, safeNew, nearLineNumber)
        if (updatedText == null || updatedText == currentText) {
            showMessage("Could not locate editable literal '$cleanOld' in ${relNormalized ?: "active file"}.", isError = true)
            return
        }

        if (targetAbsPath == state.activeTabPath) {
            updateActiveEditorText(updatedText)
            showMessage("Updated preview & code: $safeNew")
            return
        }

        viewModelScope.launch {
            if (wasOpenTab) {
                _uiState.update { st ->
                    st.copy(
                        openTabs = st.openTabs.map { t ->
                            if (t.absolutePath == targetAbsPath) {
                                t.copy(content = updatedText, undoStack = (t.undoStack + t.content).takeLast(40), redoStack = emptyList())
                            } else t
                        }
                    )
                }
            }
            withContext(Dispatchers.IO) {
                workspaceRepo.writeFileText(proj.id, targetAbsPath, updatedText)
            }
            if (wasOpenTab) {
                markTabSaved(targetAbsPath, updatedText)
            } else if (relNormalized != null) {
                openProjectFileByRelPath(proj.id, relNormalized)
            }
            evaluateLiveCodingRuntime(logToConsole = false)
            showMessage("Updated '${relNormalized ?: File(targetAbsPath).name}': $safeNew")
        }
    }

    private fun replaceUiLiteralNearLine(
        source: String,
        oldLiteral: String,
        newLiteral: String,
        nearLineNumber: Int
    ): String? {
        val escapedNewForQuotes = newLiteral.replace("\"", "'")
        fun replaceInLine(line: String): String? {
            if (line.contains("\"$oldLiteral\"")) return line.replaceFirst("\"$oldLiteral\"", "\"$escapedNewForQuotes\"")
            if (line.contains("'$oldLiteral'")) return line.replaceFirst("'$oldLiteral'", "'${newLiteral.replace("'", "")}'")
            if (line.contains(">$oldLiteral<")) return line.replaceFirst(">$oldLiteral<", ">$newLiteral<")
            val looseTagRegex = Regex(">\\s*${Regex.escape(oldLiteral)}\\s*<")
            if (looseTagRegex.containsMatchIn(line)) return looseTagRegex.replaceFirst(line, ">$newLiteral<")
            return null
        }

        val lines = source.lines().toMutableList()
        if (nearLineNumber in 1..lines.size) {
            val startIdx = (nearLineNumber - 4).coerceAtLeast(0)
            val endIdx = (nearLineNumber + 3).coerceAtMost(lines.lastIndex)
            for (idx in startIdx..endIdx) {
                val replaced = replaceInLine(lines[idx])
                if (replaced != null) {
                    lines[idx] = replaced
                    return lines.joinToString("\n")
                }
            }
        }
        for (idx in lines.indices) {
            val replaced = replaceInLine(lines[idx])
            if (replaced != null) {
                lines[idx] = replaced
                return lines.joinToString("\n")
            }
        }
        return null
    }

    private fun evaluateLiveCodingRuntime(logToConsole: Boolean) {
        val state = _uiState.value
        val proj = state.projects.firstOrNull { it.id == state.liveProjectId }
        val scopedTabs = if (proj != null) state.openTabs.filter { it.projectId == proj.id } else state.openTabs
        val activeTab = scopedTabs.firstOrNull { it.absolutePath == state.activeTabPath } ?: scopedTabs.lastOrNull()
        if (proj == null) {
            _uiState.update { it.copy(previewRevision = it.previewRevision + 1) }
            return
        }
        val lang = state.liveSelectedLanguage
            ?: MultiLanguageLiveRuntime.detectLanguage(proj.type, activeTab?.relativePath ?: proj.entryFile)
        val projectDir = File(proj.directoryPath)
        val activeSource = activeTab?.content ?: runCatching {
            File(projectDir, proj.entryFile).takeIf { it.isFile }?.readText()
        }.getOrNull().orEmpty()
        val tabsByCanonical = buildMap {
            scopedTabs.forEach { tab ->
                val canon = runCatching { File(tab.absolutePath).canonicalPath }.getOrDefault(tab.absolutePath)
                put(canon, tab.content)
            }
        }
        val preferredRel = activeTab?.relativePath ?: proj.entryFile
        val pyInputs = state.livePythonInputs
        viewModelScope.launch {
            val execResult = withContext(Dispatchers.Default) {
                when (lang) {
                    LiveCodingLanguage.NEXT_JS -> MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(
                        projectDir = projectDir,
                        appTitle = proj.name,
                        unsavedTabsByCanonicalPath = tabsByCanonical,
                        preferredSourceFile = activeTab?.let { File(it.absolutePath) }
                    )
                    LiveCodingLanguage.JAVA -> MultiLanguageLiveRuntime.executeJava(
                        source = activeSource,
                        projectDir = projectDir,
                        appName = proj.name,
                        packageId = proj.packageId.ifBlank { "com.tkofficial.javaapp" },
                        unsavedTabsByCanonicalPath = tabsByCanonical,
                        preferredFileRel = preferredRel
                    )
                    LiveCodingLanguage.PYTHON -> MultiLanguageLiveRuntime.executePython(
                        source = activeSource,
                        inputs = pyInputs
                    )
                    LiveCodingLanguage.KOTLIN, LiveCodingLanguage.HTML5 -> null
                }
            }
            _uiState.update { st ->
                st.copy(
                    liveExecutionResult = execResult,
                    previewRevision = st.previewRevision + 1
                )
            }
            if (logToConsole && execResult != null) {
                execResult.diagnostics.forEach { d ->
                    appendConsoleLog(
                        level = if (d.severity == "ERROR") "ERROR" else "WARN",
                        message = "Line ${d.line}: ${d.message}",
                        source = lang.badge
                    )
                }
                execResult.outputLines.forEach { line ->
                    appendConsoleLog("LOG", line, lang.badge)
                }
            } else if (logToConsole) {
                appendConsoleLog("LOG", "Refreshed ${lang.label} preview for ${proj.name}", lang.badge)
            }
        }
    }

    fun appendConsoleLog(level: String, message: String, source: String) {
        val entry = ConsoleLogEntry(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            level = level,
            message = securityEngine.redactLogLine(message),
            source = source
        )
        _uiState.update { it.copy(consoleLogs = (it.consoleLogs + entry).takeLast(120)) }
    }

    fun clearConsoleLogs() = _uiState.update { it.copy(consoleLogs = emptyList()) }

    private fun markTabSaved(absPath: String, savedText: String) {
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map {
                    if (it.absolutePath == absPath) it.copy(savedContent = savedText) else it
                }
            )
        }
    }

    // --- APK Tool ---
    fun inspectSelfApk() {
        val file = apkRepo.getSelfApkFile()
        if (file == null) {
            _uiState.update { it.copy(apkError = "Installed APK path not accessible in current runtime.") }
            return
        }
        inspectApkFile(file, isSecondary = false)
    }

    fun inspectApkUri(uri: Uri, isSecondary: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Scanning Archive",
                    apkTaskProgress = null,
                    apkError = null
                )
            }
            apkRepo.importApkToCache(uri).onSuccess { file ->
                inspectApkFile(file, isSecondary)
            }.onFailure { err ->
                _uiState.update { it.copy(isInspectingApk = false, apkError = err.message) }
            }
        }
    }

    fun inspectApkFile(file: File, isSecondary: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Parsing Manifest & Digests",
                    apkTaskProgress = null,
                    apkError = null,
                    quickEditData = if (!isSecondary) null else it.quickEditData
                )
            }
            apkRepo.inspectApk(file).onSuccess { report ->
                val compat = ApkToolRepository.assessSdkCompatibility(report.minSdk, report.targetSdk)
                val qeData = if (!isSecondary) {
                    apkAdvancedBridge.inspectApkForQuickEdit(file).getOrNull()
                } else null
                _uiState.update { state ->
                    val nextPrimary = if (!isSecondary) report else state.primaryApkReport
                    val nextSecondary = if (isSecondary) report else state.secondaryApkReport
                    state.copy(
                        isInspectingApk = false,
                        primaryApkReport = nextPrimary,
                        secondaryApkReport = nextSecondary,
                        primaryApkSdkCompat = if (!isSecondary) compat else state.primaryApkSdkCompat,
                        quickEditData = if (!isSecondary) (qeData ?: state.quickEditData) else state.quickEditData,
                        storageBreakdown = envHealthEngine.computeStorageBreakdown()
                    )
                }
                val p = _uiState.value.primaryApkReport
                val s = _uiState.value.secondaryApkReport
                if (p != null && s != null) {
                    val diff = apkRepo.compareApks(p, s)
                    _uiState.update { it.copy(apkComparison = diff) }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isInspectingApk = false, apkError = err.message ?: "Unable to parse APK.") }
            }
        }
    }

    fun extractPrimaryApk() {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingApk = true, apkTaskLabel = "Extracting APK", apkTaskProgress = 0f) }
            apkRepo.extractApkToFolder(File(path)) { done, total, _ ->
                _uiState.update { it.copy(apkTaskProgress = done.toFloat() / total) }
            }.onSuccess { outDir ->
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        storageBreakdown = envHealthEngine.computeStorageBreakdown()
                    )
                }
                showMessage("Extracted to ${outDir.name}")
            }.onFailure { err ->
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null) }
                showMessage("Extract failed: ${err.message}", isError = true)
            }
        }
    }

    fun alignPrimaryApk() {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "ZipAlign 4-Byte / 4KB Page Aligning",
                    apkTaskProgress = null,
                    apkError = null
                )
            }
            apkRepo.alignApkFile(File(path)).onSuccess { alignedFile ->
                inspectApkFile(alignedFile, isSecondary = false)
                showMessage("Aligned APK written: ${alignedFile.name}")
            }.onFailure { err ->
                _uiState.update { it.copy(isInspectingApk = false, apkError = err.message) }
                showMessage("ZipAlign failed: ${err.message}", isError = true)
            }
        }
    }

    fun signPrimaryApk(key: SigningKeyInfo?, password: String) {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        val schemes = _uiState.value.apkSigningSchemes
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Signing APK (${schemes.summaryLabel()})",
                    apkTaskProgress = null,
                    apkError = null
                )
            }
            apkRepo.signApkFile(File(path), key, password, schemes).onSuccess { summary ->
                appendApkLog("SIGN", "Signed ${summary.outputFile.name} (${summary.schemesApplied.joinToString(" + ")})")
                inspectApkFile(summary.outputFile, isSecondary = false)
                showMessage("Signed ${summary.outputFile.name} (${summary.schemesApplied.joinToString(" + ")})")
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "APK Signing", File(path).name)
                _uiState.update { it.copy(isInspectingApk = false, apkError = err.message, apkDiagnostic = diag) }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage("APK signing failed: ${err.message}", isError = true)
            }
        }
    }

    fun setApkToolSection(section: ApkToolSubSection) {
        _uiState.update { it.copy(apkToolSection = section) }
    }

    fun setApkSignOutputEnabled(enabled: Boolean) {
        _uiState.update { it.copy(apkSignOutputEnabled = enabled) }
        updateSettings { it.copy(antiSplitSignAfterMerge = enabled) }
    }

    fun setApkSigningSchemes(schemes: SigningSchemeSelection) {
        if (!schemes.hasAny()) {
            showMessage("Keep at least one APK signature scheme enabled (v1, v2, or v3).", isError = true)
            return
        }
        _uiState.update { it.copy(apkSigningSchemes = schemes) }
    }

    fun setApkStripJunkEnabled(enabled: Boolean) {
        _uiState.update { it.copy(apkStripJunkEnabled = enabled) }
    }

    fun clearApkExecutionLogs() {
        _uiState.update { it.copy(apkExecutionLogs = emptyList()) }
    }

    fun dismissApkDiagnostic() {
        _uiState.update { it.copy(apkDiagnostic = null, apkError = null) }
    }

    fun reportApkDiagnostic(diagnostic: ApkToolDiagnostic) {
        appendApkLog(if (diagnostic.isError) "ERR" else "WARN", "${diagnostic.failedStep}: ${diagnostic.whatWentWrong}")
        _uiState.update { it.copy(apkDiagnostic = diagnostic) }
    }

    private fun appendApkLog(level: String, message: String) {
        if (!settings.value.antiSplitEnableLogs && level == "INFO") return
        val redacted = securityEngine.redactLogLine(message)
        val entry = ApkToolLogLine(timestamp = System.currentTimeMillis(), level = level, message = redacted)
        _uiState.update { it.copy(apkExecutionLogs = (it.apkExecutionLogs + entry).takeLast(160)) }
    }

    fun loadInstalledAppsForSplitMerge(splitOnly: Boolean = false, includeSystem: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingInstalledApps = true) }
            apkAdvancedBridge.loadInstalledApps(splitOnly = splitOnly, includeSystem = includeSystem).onSuccess { list ->
                _uiState.update { it.copy(isLoadingInstalledApps = false, installedAppsList = list) }
                val splitCount = list.count { it.isSplitApp }
                appendApkLog("INFO", "Scanned ${list.size} installed app(s) ($splitCount split APK app(s))")
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Installed Apps Query", "PackageManager")
                _uiState.update { it.copy(isLoadingInstalledApps = false, apkDiagnostic = diag) }
                appendApkLog("ERR", diag.whatWentWrong)
            }
        }
    }

    fun handleIncomingExternalArchiveUri(uri: Uri, hintName: String? = null) {
        viewModelScope.launch {
            appendApkLog("INFO", "Received Share / Open-With URI: $uri")
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Importing External Archive",
                    apkTaskProgress = null,
                    apkDiagnostic = null
                )
            }
            apkAdvancedBridge.copyIncomingUriToWorkFile(uri, hintName).onSuccess { file ->
                val isSplitBundle = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ApkToolAdvancedBridge.isSplitBundleArchive(file)
                }
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        pendingExternalArchiveName = file.name,
                        apkToolSection = if (isSplitBundle) ApkToolSubSection.ANTISPLIT else ApkToolSubSection.INSPECTOR
                    )
                }
                if (isSplitBundle) {
                    if (settings.value.antiSplitSelectSplitsDialog) {
                        apkAdvancedBridge.inspectSplitBundleModules(file).onSuccess { mods ->
                            val autoDevice = settings.value.antiSplitAutoMatchDevice
                            val initializedMods = mods.map { m ->
                                m.copy(selected = m.isBase || !autoDevice || m.matchesDevice)
                            }
                            _uiState.update {
                                it.copy(
                                    pendingSplitBundleFile = file,
                                    pendingSplitModules = initializedMods
                                )
                            }
                        }.onFailure {
                            appendApkLog("MERGE", "Auto-starting AntiSplit Merger for ${file.name}")
                            mergeSplitBundleFile(file, key = null, password = "")
                        }
                    } else {
                        appendApkLog("MERGE", "Auto-starting AntiSplit Merger for ${file.name}")
                        mergeSplitBundleFile(file, key = null, password = "")
                    }
                } else {
                    inspectApkFile(file, isSecondary = false)
                }
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "External Intent Open", uri.toString())
                _uiState.update { it.copy(isInspectingApk = false, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    fun mergeSplitArchiveUri(uri: Uri, key: SigningKeyInfo?, password: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Importing Split Bundle",
                    apkTaskProgress = 0.05f,
                    apkDiagnostic = null,
                    apkError = null,
                    apkExecutionLogs = emptyList(),
                    apkToolSection = ApkToolSubSection.ANTISPLIT
                )
            }
            apkAdvancedBridge.copyIncomingUriToWorkFile(uri).onSuccess { file ->
                if (settings.value.antiSplitSelectSplitsDialog) {
                    apkAdvancedBridge.inspectSplitBundleModules(file).onSuccess { mods ->
                        val autoDevice = settings.value.antiSplitAutoMatchDevice
                        val initializedMods = mods.map { m ->
                            m.copy(selected = m.isBase || !autoDevice || m.matchesDevice)
                        }
                        _uiState.update {
                            it.copy(
                                isInspectingApk = false,
                                apkTaskProgress = null,
                                pendingSplitBundleFile = file,
                                pendingSplitModules = initializedMods
                            )
                        }
                    }.onFailure {
                        mergeSplitBundleFile(file, key, password)
                    }
                } else {
                    mergeSplitBundleFile(file, key, password)
                }
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Split Archive Import", uri.toString())
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    fun togglePendingSplitModule(fileName: String) {
        _uiState.update { state ->
            state.copy(
                pendingSplitModules = state.pendingSplitModules.map { m ->
                    if (m.fileName == fileName && !m.isBase) m.copy(selected = !m.selected) else m
                }
            )
        }
    }

    fun dismissPendingSplitPicker() {
        _uiState.update { it.copy(pendingSplitBundleFile = null, pendingSplitModules = emptyList()) }
    }

    fun confirmPendingSplitMerge(key: SigningKeyInfo?, password: String) {
        val file = _uiState.value.pendingSplitBundleFile ?: return
        val selectedNames = _uiState.value.pendingSplitModules
            .filter { it.selected }
            .map { it.fileName }
            .toSet()
        _uiState.update { it.copy(pendingSplitBundleFile = null, pendingSplitModules = emptyList()) }
        mergeSplitBundleFile(file, key, password, selectedSplitNames = selectedNames)
    }

    fun mergeSplitBundleFile(
        bundleFile: File,
        key: SigningKeyInfo?,
        password: String,
        selectedSplitNames: Set<String>? = null
    ) {
        viewModelScope.launch {
            val signEnabled = _uiState.value.apkSignOutputEnabled
            val cfg = settings.value

            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Running AntiSplit Merge",
                    apkTaskProgress = 0.06f,
                    apkDiagnostic = null,
                    apkError = null,
                    antiSplitReport = null,
                    apkExecutionLogs = emptyList(),
                    apkToolSection = ApkToolSubSection.ANTISPLIT
                )
            }

            val effectiveSelected = selectedSplitNames ?: if (cfg.antiSplitAutoMatchDevice) {
                val inspectedMods = apkAdvancedBridge.inspectSplitBundleModules(bundleFile).getOrNull()
                if (inspectedMods != null && inspectedMods.isNotEmpty()) {
                    val matched = inspectedMods.filter { it.isBase || it.matchesDevice }.map { it.fileName }.toSet()
                    appendApkLog(
                        "INFO",
                        "Auto device match: keeping ${matched.size}/${inspectedMods.size} module(s)"
                    )
                    matched
                } else null
            } else null

            apkAdvancedBridge.mergeSplitBundleFile(
                bundleFile = bundleFile,
                signOutput = signEnabled,
                signingKey = key,
                signingPassword = password,
                schemes = _uiState.value.apkSigningSchemes,
                selectedSplitNames = effectiveSelected,
                forceMergeMismatched = cfg.antiSplitForceMismatched,
                customSuffix = cfg.antiSplitSuffix,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { label, frac ->
                    _uiState.update { it.copy(apkTaskLabel = label, apkTaskProgress = frac) }
                }
            ).onSuccess { report ->
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        antiSplitReport = report,
                        pendingExternalArchiveName = null
                    )
                }
                inspectApkFile(File(report.outputFilePath), isSecondary = false)
                showMessage("Merged ${report.mergedSplitCount} split(s) -> ${report.fileName}", title = "AntiSplit Merge Complete")
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "AntiSplit Merge", bundleFile.name)
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        apkDiagnostic = diag,
                        apkError = diag.whatWentWrong
                    )
                }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    fun mergeInstalledAppSplits(app: InstalledAppEntry, key: SigningKeyInfo?, password: String) {
        viewModelScope.launch {
            val signEnabled = _uiState.value.apkSignOutputEnabled
            val cfg = settings.value
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Extracting ${app.appName}",
                    apkTaskProgress = 0.08f,
                    apkDiagnostic = null,
                    apkError = null,
                    antiSplitReport = null,
                    apkExecutionLogs = emptyList(),
                    apkToolSection = ApkToolSubSection.ANTISPLIT
                )
            }
            apkAdvancedBridge.mergeInstalledApp(
                app = app,
                signOutput = signEnabled,
                signingKey = key,
                signingPassword = password,
                schemes = _uiState.value.apkSigningSchemes,
                forceMergeMismatched = cfg.antiSplitForceMismatched,
                customSuffix = cfg.antiSplitSuffix,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { label, frac ->
                    _uiState.update { it.copy(apkTaskLabel = label, apkTaskProgress = frac) }
                }
            ).onSuccess { report ->
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        antiSplitReport = report
                    )
                }
                inspectApkFile(File(report.outputFilePath), isSecondary = false)
                showMessage("Built standalone APK for ${app.appName}", title = "Installed App Merged")
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Installed App Merge", app.packageName)
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        apkDiagnostic = diag,
                        apkError = diag.whatWentWrong
                    )
                }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    fun compressApkUri(uri: Uri, key: SigningKeyInfo?, password: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Loading APK for Compression",
                    apkTaskProgress = 0.05f,
                    apkDiagnostic = null,
                    apkError = null,
                    apkToolSection = ApkToolSubSection.COMPRESSOR
                )
            }
            apkAdvancedBridge.copyIncomingUriToWorkFile(uri).onSuccess { file ->
                compressApkFile(file, key, password)
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "APK Compressor Import", uri.toString())
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    fun compressApkFile(inputFile: File, key: SigningKeyInfo?, password: String) {
        viewModelScope.launch {
            val signEnabled = _uiState.value.apkSignOutputEnabled
            val stripJunk = _uiState.value.apkStripJunkEnabled
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = "Compressing APK Archive",
                    apkTaskProgress = 0.1f,
                    apkDiagnostic = null,
                    apkError = null,
                    apkToolSection = ApkToolSubSection.COMPRESSOR
                )
            }
            apkAdvancedBridge.compressApkFile(
                inputApk = inputFile,
                signOutput = signEnabled,
                stripJunk = stripJunk,
                signingKey = key,
                signingPassword = password,
                schemes = _uiState.value.apkSigningSchemes,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { label, frac ->
                    _uiState.update { it.copy(apkTaskLabel = label, apkTaskProgress = frac) }
                }
            ).onSuccess { report ->
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        apkCompressReport = report
                    )
                }
                inspectApkFile(File(report.outputFilePath), isSecondary = false)
                showMessage(
                    String.format(java.util.Locale.US, "Saved %.1f%% (%s)", report.savedPercent, report.outputFileName),
                    title = "APK Compressed"
                )
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "APK Compressor", inputFile.name)
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        apkDiagnostic = diag,
                        apkError = diag.whatWentWrong
                    )
                }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    // --- APK Studio Toolkit Folder Operations ---
    fun selectApkToolkitTool(tool: ApkToolkitTool?) {
        _uiState.update { it.copy(activeToolkitTool = tool, apkModReport = null) }
        val loadedPath = _uiState.value.primaryApkReport?.filePath ?: return
        val file = File(loadedPath)
        if (!file.isFile) return
        when (tool) {
            ApkToolkitTool.QUICK_EDIT, ApkToolkitTool.CLONE_APK, ApkToolkitTool.MANIFEST_FLAGS -> loadQuickEditFromFile(file)
            ApkToolkitTool.DEX_INSPECT_STRINGS, ApkToolkitTool.DEX_REDIVISION -> inspectDexToolkit("")
            ApkToolkitTool.XML_BATCH_EDIT -> loadXmlEntriesForApk(file)
            else -> Unit
        }
    }

    fun loadApkIntoToolkitFromUri(uri: Uri) {
        viewModelScope.launch {
            apkAdvancedBridge.copyIncomingUriToWorkFile(uri).onSuccess { file ->
                inspectApkFile(file, isSecondary = false)
                loadQuickEditFromFile(file)
                when (_uiState.value.activeToolkitTool) {
                    ApkToolkitTool.DEX_INSPECT_STRINGS, ApkToolkitTool.DEX_REDIVISION -> inspectDexToolkitForFile(file, "")
                    ApkToolkitTool.XML_BATCH_EDIT -> loadXmlEntriesForApk(file)
                    else -> Unit
                }
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Toolkit File Import", uri.toString())
                _uiState.update { it.copy(apkDiagnostic = diag, apkError = diag.whatWentWrong) }
            }
        }
    }

    fun reloadToolkitQuickEdit() {
        val path = _uiState.value.primaryApkReport?.filePath ?: run {
            showMessage("Load an APK first using Inspect Self or Pick APK.", isError = true)
            return
        }
        loadQuickEditFromFile(File(path))
    }

    fun loadQuickEditFromFile(apkFile: File) {
        viewModelScope.launch {
            _uiState.update { it.copy(apkError = null) }
            apkAdvancedBridge.inspectApkForQuickEdit(apkFile).onSuccess { qe ->
                _uiState.update { it.copy(quickEditData = qe, apkError = null) }
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Quick Edit Read", apkFile.name)
                _uiState.update { it.copy(quickEditData = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
            }
        }
    }

    fun pickQuickEditCustomIcon(uri: Uri) {
        viewModelScope.launch {
            apkAdvancedBridge.copyAndTranscodeIconToPng(uri).onSuccess { f ->
                _uiState.update { it.copy(quickEditCustomIconFile = f) }
                appendApkLog("INFO", "Prepared PNG launcher icon: ${f.name}")
            }.onFailure { err ->
                showMessage("Icon read failed: ${err.message}", isError = true)
            }
        }
    }

    fun clearQuickEditCustomIcon() {
        _uiState.update { it.copy(quickEditCustomIconFile = null) }
    }

    fun applyQuickEditSave(
        spec: BinaryXmlEditorEngine.QuickEditSpec,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        outputTag: String = "edited"
    ) {
        val path = _uiState.value.quickEditData?.sourceApkPath ?: _uiState.value.primaryApkReport?.filePath ?: return
        val inputFile = File(path)
        val iconFile = _uiState.value.quickEditCustomIconFile
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingApk = true,
                    apkTaskLabel = if (outputTag == "cloned") "Cloning APK" else "Applying Quick Edit",
                    apkTaskProgress = 0.1f,
                    apkDiagnostic = null,
                    apkError = null
                )
            }
            apkAdvancedBridge.applyQuickEdit(
                inputApk = inputFile,
                spec = spec,
                customIconFile = iconFile,
                signOutput = signOutput,
                signingKey = signingKey,
                signingPassword = signingPassword,
                schemes = _uiState.value.apkSigningSchemes,
                outputTag = outputTag,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { lbl, frac -> _uiState.update { it.copy(apkTaskLabel = lbl, apkTaskProgress = frac) } }
            ).onSuccess { modReport ->
                _uiState.update {
                    it.copy(
                        isInspectingApk = false,
                        apkTaskProgress = null,
                        apkModReport = modReport,
                        quickEditCustomIconFile = null
                    )
                }
                val outFile = File(modReport.outputFilePath)
                inspectApkFile(outFile, isSecondary = false)
                loadQuickEditFromFile(outFile)
                showMessage(modReport.outputFileName, title = modReport.operationTitle)
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Quick Edit", inputFile.name)
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
                appendApkLog("ERR", diag.whatWentWrong)
                showMessage(diag.whatWentWrong, isError = true)
            }
        }
    }

    fun inspectDexToolkit(query: String = "") {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        inspectDexToolkitForFile(File(path), query)
    }

    private fun inspectDexToolkitForFile(file: File, query: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingApk = true, apkTaskLabel = "Inspecting DEX String Pools", apkTaskProgress = 0.4f) }
            apkAdvancedBridge.inspectDexToolkit(file, query).onSuccess { report ->
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, dexToolkitReport = report) }
                appendApkLog("INFO", "DEX scan: ${report.dexFiles.size} file(s), ${report.totalClasses} classes, ${report.decodedStrings.size} decoded literal(s)")
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "DEX Analysis", file.name)
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
            }
        }
    }

    fun redivideDexInLoadedApk(
        deduplicate: Boolean,
        repairHeaders: Boolean,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String
    ) {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        val file = File(path)
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingApk = true, apkTaskLabel = "Running DEX Redivision", apkTaskProgress = 0.1f, apkDiagnostic = null) }
            apkAdvancedBridge.redivideDex(
                inputApk = file,
                deduplicateDex = deduplicate,
                repairChecksums = repairHeaders,
                signOutput = signOutput,
                signingKey = signingKey,
                signingPassword = signingPassword,
                schemes = _uiState.value.apkSigningSchemes,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { lbl, frac -> _uiState.update { it.copy(apkTaskLabel = lbl, apkTaskProgress = frac) } }
            ).onSuccess { modReport ->
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkModReport = modReport) }
                val out = File(modReport.outputFilePath)
                inspectApkFile(out, isSecondary = false)
                inspectDexToolkitForFile(out, "")
                showMessage(modReport.summaryDetail, title = modReport.operationTitle)
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "DEX Redivision", file.name)
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
            }
        }
    }

    private fun loadXmlEntriesForApk(file: File) {
        viewModelScope.launch {
            apkAdvancedBridge.listBinaryXmlEntries(file).onSuccess { list ->
                _uiState.update { it.copy(apkXmlEntries = list) }
                if (list.isNotEmpty()) {
                    loadXmlStringsForEntry(list.first())
                }
            }
        }
    }

    fun loadXmlStringsForEntry(entryName: String) {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        viewModelScope.launch {
            apkAdvancedBridge.extractXmlStrings(File(path), entryName).onSuccess { strings ->
                _uiState.update { it.copy(selectedXmlEntryStrings = strings) }
            }.onFailure { err ->
                showMessage("XML read error: ${err.message}", isError = true)
            }
        }
    }

    fun batchReplaceXmlInLoadedApk(
        replacements: Map<String, String>,
        exactMatch: Boolean,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String
    ) {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        val file = File(path)
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingApk = true, apkTaskLabel = "Batch Patching Binary XML", apkTaskProgress = 0.1f, apkDiagnostic = null) }
            apkAdvancedBridge.batchEditXml(
                inputApk = file,
                replacements = replacements,
                exactMatch = exactMatch,
                signOutput = signOutput,
                signingKey = signingKey,
                signingPassword = signingPassword,
                schemes = _uiState.value.apkSigningSchemes,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { lbl, frac -> _uiState.update { it.copy(apkTaskLabel = lbl, apkTaskProgress = frac) } }
            ).onSuccess { modReport ->
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkModReport = modReport) }
                val out = File(modReport.outputFilePath)
                inspectApkFile(out, isSecondary = false)
                showMessage(modReport.summaryDetail, title = modReport.operationTitle)
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "XML Batch Edit", file.name)
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
            }
        }
    }

    fun optimizeAndAnalyzeLoadedApk(
        stripJunk: Boolean,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String
    ) {
        val path = _uiState.value.primaryApkReport?.filePath ?: return
        val file = File(path)
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingApk = true, apkTaskLabel = "Optimizing Resources & Multiplexing", apkTaskProgress = 0.1f, apkDiagnostic = null) }
            apkAdvancedBridge.optimizeAndAnalyzeResources(
                inputApk = file,
                stripJunk = stripJunk,
                signOutput = signOutput,
                signingKey = signingKey,
                signingPassword = signingPassword,
                schemes = _uiState.value.apkSigningSchemes,
                onLog = { lvl, msg -> appendApkLog(lvl, msg) },
                onProgress = { lbl, frac -> _uiState.update { it.copy(apkTaskLabel = lbl, apkTaskProgress = frac) } }
            ).onSuccess { modReport ->
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkModReport = modReport) }
                inspectApkFile(File(modReport.outputFilePath), isSecondary = false)
                showMessage(modReport.summaryDetail, title = modReport.operationTitle)
            }.onFailure { err ->
                val diag = ApkToolAdvancedBridge.mapExceptionToDiagnostic(err, "Resource Optimization", file.name)
                _uiState.update { it.copy(isInspectingApk = false, apkTaskProgress = null, apkDiagnostic = diag, apkError = diag.whatWentWrong) }
            }
        }
    }

    // --- Build Center + Incremental Cache (#17, #18, #22) ---
    fun dismissCompletedBuildDialog() {
        _uiState.update {
            it.copy(
                completedBuildRecord = null,
                completedBuildSavedPath = null,
                isDownloadingBuiltApk = false,
                completedBuildDownloadError = null
            )
        }
    }

    fun selectBuildProject(projectId: String) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId }
        _uiState.update { st ->
            val projectChanged = st.selectedBuildProjectId != projectId ||
                st.buildConfigSpec.appName == "TK App" ||
                st.buildConfigSpec.appName.isBlank()
            st.copy(
                selectedBuildProjectId = projectId,
                buildConfigSpec = if (proj != null && projectChanged) {
                    st.buildConfigSpec.copy(
                        appName = proj.name,
                        packageId = proj.packageId.ifBlank {
                            "com.tkofficial." + proj.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
                        },
                        versionName = "1.0.0",
                        versionCode = 1,
                        outputFileName = ""
                    )
                } else st.buildConfigSpec
            )
        }
        refreshBuildDiagnostics(projectId)
    }

    fun selectBuildMode(mode: BuildMode) {
        _uiState.update { it.copy(selectedBuildMode = mode) }
    }

    fun selectBuildProfile(profile: BuildProfile) {
        _uiState.update { it.copy(selectedBuildProfile = profile) }
    }

    fun updateBuildConfigSpec(spec: BuildConfigSpec) {
        _uiState.update { it.copy(buildConfigSpec = spec) }
        refreshBuildDiagnostics(_uiState.value.selectedBuildProjectId)
    }

    fun copyCustomBuildIcon(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val iconDir = File(ctx.filesDir, "tkstudio/build_icons").apply { mkdirs() }
                    val outFile = File(iconDir, "icon_${System.currentTimeMillis()}.png")
                    val decoded = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream)
                    } ?: throw IllegalArgumentException("Unable to decode selected image")
                    val size = 512
                    val scaled = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(scaled)
                    val srcW = decoded.width.coerceAtLeast(1)
                    val srcH = decoded.height.coerceAtLeast(1)
                    val scale = maxOf(size.toFloat() / srcW, size.toFloat() / srcH)
                    val drawW = srcW * scale
                    val drawH = srcH * scale
                    val left = (size - drawW) / 2f
                    val top = (size - drawH) / 2f
                    canvas.drawBitmap(
                        decoded,
                        null,
                        android.graphics.RectF(left, top, left + drawW, top + drawH),
                        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                    )
                    java.io.FileOutputStream(outFile).use { fos ->
                        scaled.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
                    }
                    decoded.recycle()
                    scaled.recycle()
                    outFile
                }
            }
            savedPath.onSuccess { file ->
                _uiState.update { st ->
                    st.copy(buildConfigSpec = st.buildConfigSpec.copy(customIconPath = file.absolutePath))
                }
                refreshBuildDiagnostics(_uiState.value.selectedBuildProjectId)
                showMessage("Custom app icon ready (${file.length() / 1024} KB)")
            }.onFailure { err ->
                showMessage("Custom icon failed: ${err.message}", isError = true)
            }
        }
    }

    fun refreshPreflight(projectId: String? = _uiState.value.selectedBuildProjectId) {
        refreshBuildDiagnostics(projectId)
    }

    fun refreshBuildDiagnostics(projectId: String? = _uiState.value.selectedBuildProjectId) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        viewModelScope.launch {
            val tools = _uiState.value.toolchainItems.ifEmpty { toolchainRepo.inspectToolchain() }
            val checks = buildEngine.runPreflight(proj, tools)
            val cfg = _uiState.value.buildConfigSpec.let { c ->
                if (c.appName == "TK App" || c.appName.isBlank()) {
                    c.copy(
                        appName = proj.name,
                        packageId = proj.packageId.ifBlank {
                            "com.tkofficial." + proj.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
                        }
                    )
                } else c
            }
            val proposal = buildEngine.buildAutoProposal(proj, cfg, tools)
            val dir = File(proj.directoryPath)
            val hasHtml = withContext(Dispatchers.IO) {
                WebToApkWrapperEngine.resolveHtmlEntryFile(dir, proj.entryFile) != null
            }
            val webPrev = if (proj.type == ProjectType.WEB_APP ||
                proj.type == ProjectType.WEB_TO_APK ||
                proj.type == ProjectType.NEXT_JS ||
                proj.type == ProjectType.PYTHON ||
                (proj.type != ProjectType.ANDROID_KOTLIN && proj.type != ProjectType.JAVA_ANDROID && hasHtml)
            ) {
                withContext(Dispatchers.IO) {
                    WebToApkWrapperEngine.inspectAndGeneratePreview(dir, proj, proposal.proposedConfig)
                }
            } else null
            val nativeRep = if (webPrev == null) {
                withContext(Dispatchers.IO) {
                    NativeCompatibilityAnalyzer.analyze(dir, proj, tools)
                }
            } else null
            val lastProjBuild = _uiState.value.buildHistory.firstOrNull { it.projectId == proj.id }
            val tkAnalysis = tkGit.state.value.analysis?.takeIf { it.projectId == proj.id }
            val unifiedDiag = withContext(Dispatchers.IO) {
                com.example.data.BuildDiagnosticsEngine.inspectProject(
                    project = proj,
                    toolchainItems = tools,
                    nativeReport = nativeRep,
                    tkGitAnalysis = tkAnalysis,
                    lastBuildRecord = lastProjBuild
                )
            }

            _uiState.update {
                it.copy(
                    preflightChecks = checks,
                    autoBuildProposal = proposal,
                    webWrapperPreview = webPrev,
                    nativeCompatReport = nativeRep,
                    buildDiagnosticsReport = unifiedDiag,
                    buildConfigSpec = cfg
                )
            }
        }
    }

    fun applyProposedAutoConfig() {
        val prop = _uiState.value.autoBuildProposal ?: return
        _uiState.update { it.copy(buildConfigSpec = prop.proposedConfig) }
        showMessage("Applied proposed Auto Build configuration")
    }

    fun applyNativeSafeManifestRepair(projectId: String) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                NativeCompatibilityAnalyzer.applyConfirmedSafeManifestRepair(File(proj.directoryPath))
            }
            res.onSuccess { (backup, count) ->
                refreshBuildDiagnostics(proj.id)
                refreshProjectsOnly()
                reloadLiveTabsForProject(proj)
                showMessage("Applied $count safe manifest fix(es); backup saved (${backup.name})")
            }.onFailure { err ->
                showMessage("Safe repair failed: ${err.message}", isError = true)
            }
        }
    }

    fun prepareManualBuild() {
        val state = _uiState.value
        val targetId = state.selectedBuildProjectId ?: state.liveProjectId ?: state.projects.firstOrNull { !it.isArchived }?.id
        if (targetId != null) {
            selectBuildProject(targetId)
        }
        _uiState.update { st ->
            st.copy(
                selectedBuildMode = BuildMode.MANUAL,
                selectedBuildProfile = if (st.selectedBuildProfile == BuildProfile.AUTO) BuildProfile.MANUAL else st.selectedBuildProfile
            )
        }
    }

    fun resetManualBuildConfig() {
        val state = _uiState.value
        val proj = state.projects.firstOrNull { it.id == state.selectedBuildProjectId }
        val defaultPkg = proj?.packageId?.ifBlank {
            "com.tkofficial." + proj.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
        } ?: "com.tkofficial.app"
        val resetSpec = BuildConfigSpec(
            appName = proj?.name ?: "TK App",
            packageId = defaultPkg,
            versionName = "1.0.0",
            versionCode = 1,
            minSdk = 24,
            targetSdk = 36,
            outputFormat = state.buildConfigSpec.outputFormat
        )
        _uiState.update {
            it.copy(
                buildConfigSpec = resetSpec,
                selectedBuildProfile = BuildProfile.MANUAL
            )
        }
        refreshBuildDiagnostics(proj?.id)
        showMessage("Reset Manual Build settings to project defaults.")
    }

    fun quickBuildActiveProject() {
        val state = _uiState.value
        val targetId = state.selectedBuildProjectId ?: state.liveProjectId ?: state.projects.firstOrNull()?.id
        val proj = state.projects.firstOrNull { it.id == targetId }
        if (proj == null) {
            showMessage("Create or select a project first.", isError = true)
            return
        }
        selectBuildProject(proj.id)
        viewModelScope.launch {
            val dir = File(proj.directoryPath)
            val isWebApk = proj.type in setOf(
                ProjectType.WEB_APP,
                ProjectType.WEB_TO_APK,
                ProjectType.NEXT_JS,
                ProjectType.PYTHON
            ) || (proj.type != ProjectType.ANDROID_KOTLIN && proj.type != ProjectType.JAVA_ANDROID &&
                withContext(Dispatchers.IO) { WebToApkWrapperEngine.resolveHtmlEntryFile(dir, proj.entryFile) != null })
            if (isWebApk) {
                startBuild()
            } else {
                refreshBuildDiagnostics(proj.id)
                showMessage(
                    "Native Kotlin/Java/Gradle APK compilation requires GitHub Actions CI (no on-device kotlinc/javac/d8).",
                    title = "GitHub CI Required"
                )
            }
        }
    }

    fun startBuild(signingPassword: String = "") {
        val projId = _uiState.value.selectedBuildProjectId ?: _uiState.value.projects.firstOrNull()?.id
        val proj = _uiState.value.projects.firstOrNull { it.id == projId }
        if (proj == null) {
            showMessage("Create or select a project first.", isError = true)
            return
        }
        val stateNow = _uiState.value
        if (stateNow.selectedBuildMode == BuildMode.MANUAL || stateNow.selectedBuildMode == BuildMode.CUSTOM) {
            val validation = com.example.data.ManualBuildValidator.validate(
                spec = stateNow.buildConfigSpec,
                profile = stateNow.selectedBuildProfile,
                availableKeys = stateNow.signingKeys
            )
            if (!validation.isValid) {
                showMessage("Manual Build validation failed: ${validation.errorSummary}", isError = true)
                return
            }
        }
        lastBuildSigningPassword = signingPassword
        activeBuildJob?.cancel()
        activeBuildJob = viewModelScope.launch {
            val queueId = UUID.randomUUID().toString().take(8)
            val mode = _uiState.value.selectedBuildMode
            val profile = _uiState.value.selectedBuildProfile
            val tools = _uiState.value.toolchainItems.ifEmpty { toolchainRepo.inspectToolchain() }
            val cfg = if (mode == BuildMode.AUTO) {
                buildEngine.buildAutoProposal(proj, _uiState.value.buildConfigSpec, tools).proposedConfig
            } else {
                _uiState.value.buildConfigSpec
            }
            val selectedKey = _uiState.value.signingKeys.firstOrNull { it.alias == cfg.signingAlias }

            showTopBanner("Build Started", "Building ${proj.name} (${cfg.outputFormat.label} • ${profile.label})...", isProgress = true)
            if (settings.value.notifyBuildComplete) {
                notificationManager.postProgressNotification(
                    id = 1001,
                    title = "Building ${proj.name}",
                    message = "Running 18-step ${cfg.outputFormat.label} pipeline (${profile.label})...",
                    deepLinkRoute = "build"
                )
            }

            dao.upsertBuildQueue(
                BuildQueueEntity(
                    id = queueId,
                    projectId = proj.id,
                    projectName = proj.name,
                    profile = profile.name,
                    priority = 1,
                    status = "RUNNING",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            dao.upsertRecovery(
                CrashRecoveryEntity(
                    id = "build:$queueId",
                    kind = "BUILD_TASK",
                    projectId = proj.id,
                    targetPath = proj.directoryPath,
                    payload = "Active build ${proj.name} (${profile.label})",
                    updatedAt = System.currentTimeMillis()
                )
            )

            val cacheSummary = computeAndUpdateIncrementalCache(proj)
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    autoRepairProposal = null,
                    activeBuildStage = BuildStage.PREPARING,
                    activeBuildProgress = 0.02f,
                    activeBuildStatusText = "Preparing 18-step pipeline ($cacheSummary)...",
                    activeBuildLogs = listOf("[START] ${proj.name} • Mode=${mode.label} • Profile=${profile.label} • $cacheSummary"),
                    activeBuildSteps = emptyList(),
                    lastCacheHitSummary = cacheSummary
                )
            }
            var record: BuildRecord? = null
            var buildError: Throwable? = null
            try {
                record = buildEngine.executeBuildWithConfig(
                    project = proj,
                    mode = mode,
                    profile = profile,
                    config = cfg,
                    toolchainItems = tools,
                    signingKey = selectedKey,
                    signingPassword = signingPassword,
                    signingRepo = signingRepo,
                    onStageUpdate = { stage, progress, text ->
                        _uiState.update { st ->
                            st.copy(
                                activeBuildStage = stage,
                                activeBuildProgress = progress,
                                activeBuildStatusText = text,
                                activeBuildLogs = st.activeBuildLogs + "[${stage.label}] $text"
                            )
                        }
                    },
                    onStepUpdate = { steps ->
                        _uiState.update { it.copy(activeBuildSteps = steps) }
                    }
                )
            } catch (ce: CancellationException) {
                runCatching {
                    dao.deleteRecovery("build:$queueId")
                    dao.upsertBuildQueue(
                        BuildQueueEntity(
                            id = queueId,
                            projectId = proj.id,
                            projectName = proj.name,
                            profile = profile.name,
                            priority = 1,
                            status = "CANCELLED",
                            createdAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        activeBuildStage = BuildStage.CANCELLED,
                        activeBuildStatusText = "Build cancelled"
                    )
                }
                throw ce
            } catch (t: Throwable) {
                buildError = t
            }

            dao.deleteRecovery("build:$queueId")

            if (record != null) {
                dao.upsertBuildQueue(
                    BuildQueueEntity(
                        id = queueId,
                        projectId = proj.id,
                        projectName = proj.name,
                        profile = profile.name,
                        priority = 1,
                        status = if (record.success) "COMPLETED" else record.stage.name,
                        createdAt = record.startedAt,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                val statusTag = when {
                    record.success && record.artifactKind == "SIGNED_APK_AND_AAB" -> "APK + AAB Built"
                    record.success && record.artifactKind == "SIGNED_AAB" -> "AAB Built"
                    record.success && record.artifactKind == "SIGNED_APK" -> "APK Built"
                    record.success && record.artifactKind == "WEB_TO_APK_WRAPPER_BUNDLE" -> "Web Wrapper Ready"
                    record.success -> "Source Verified"
                    else -> record.stage.label
                }
                workspaceRepo.updateBuildStatus(proj.id, statusTag)
                val history = buildEngine.loadHistory()
                refreshProjectsOnly()
                val repairProposal = if (!record.success) {
                    withContext(Dispatchers.IO) {
                        BuildAutoRepairEngine.diagnoseBuildFailure(proj, cfg, record, null)
                    }.takeIf { it.issues.isNotEmpty() }
                } else null
                val breakdown = envHealthEngine.computeStorageBreakdown()
                _uiState.update { st ->
                    val apps = MyApplicationsEngine.deriveApplications(st.projects, history, st.signingKeys, st.downloadedArtifacts)
                    st.copy(
                        isBuilding = false,
                        selectedBuildProjectId = proj.id,
                        activeBuildStage = record.stage,
                        activeBuildLogs = record.logLines,
                        activeBuildSteps = record.steps,
                        buildHistory = history,
                        myApplications = apps,
                        completedBuildRecord = if (record.success && record.outputPath != null) record else null,
                        completedBuildSavedPath = null,
                        isDownloadingBuiltApk = false,
                        completedBuildDownloadError = null,
                        autoRepairProposal = repairProposal,
                        incrementalCacheCount = dao.countCacheEntries(),
                        storageUsageBytes = breakdown.projectsBytes,
                        storageBreakdown = breakdown,
                        recoveryDrafts = dao.getAllRecoveryRecords()
                    )
                }
                val isBuiltPkg = record.artifactKind in setOf("SIGNED_APK", "SIGNED_AAB", "SIGNED_APK_AND_AAB")
                val statusMsg = when {
                    record.success && isBuiltPkg ->
                        "${File(record.outputPath.orEmpty()).name} (${record.durationMs}ms) — tap Download to save"
                    record.success -> "Verified ${record.artifactKind} (${record.durationMs}ms)"
                    else -> "Build ${record.stage.label}: ${record.errorCode ?: "Check logs"}"
                }
                val readyTitle = when (record.artifactKind) {
                    "SIGNED_AAB" -> "AAB Build Ready"
                    "SIGNED_APK_AND_AAB" -> "APK + AAB Ready"
                    else -> "APK Build Ready"
                }
                val notifReadyTitle = when (record.artifactKind) {
                    "SIGNED_AAB" -> "AAB Ready: ${proj.name}"
                    "SIGNED_APK_AND_AAB" -> "APK + AAB Ready: ${proj.name}"
                    else -> "APK Ready: ${proj.name}"
                }
                showMessage(
                    msg = statusMsg,
                    isError = !record.success,
                    title = if (record.success) readyTitle else "Build Failed"
                )
                if (settings.value.notifyBuildComplete) {
                    notificationManager.postTaskNotification(
                        id = 1001,
                        title = if (record.success) notifReadyTitle else "Build Failed: ${proj.name}",
                        message = statusMsg,
                        deepLinkRoute = "build"
                    )
                }
            } else {
                val errText = buildError?.message ?: "Build failed unexpectedly"
                dao.upsertBuildQueue(
                    BuildQueueEntity(
                        id = queueId,
                        projectId = proj.id,
                        projectName = proj.name,
                        profile = profile.name,
                        priority = 1,
                        status = "FAILED",
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                val repairProposal = withContext(Dispatchers.IO) {
                    BuildAutoRepairEngine.diagnoseBuildFailure(proj, cfg, null, errText)
                }.takeIf { it.issues.isNotEmpty() }
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        activeBuildStage = BuildStage.FAILED,
                        activeBuildStatusText = "Build failed: $errText",
                        activeBuildLogs = it.activeBuildLogs + "[FAILED] $errText",
                        autoRepairProposal = repairProposal,
                        recoveryDrafts = dao.getAllRecoveryRecords()
                    )
                }
                showMessage("Build failed: $errText", isError = true, title = "Build Failed")
                if (settings.value.notifyBuildComplete) {
                    notificationManager.postTaskNotification(
                        id = 1001,
                        title = "Build Failed: ${proj.name}",
                        message = errText,
                        deepLinkRoute = "build"
                    )
                }
            }
        }
    }

    fun toggleRepairIssueSelection(issueId: String) {
        _uiState.update { st ->
            val prop = st.autoRepairProposal ?: return@update st
            val nextIssues = prop.issues.map { iss ->
                if (iss.id == issueId) iss.copy(selected = !iss.selected) else iss
            }
            st.copy(autoRepairProposal = prop.copy(issues = nextIssues))
        }
    }

    fun dismissAutoRepairProposal() {
        _uiState.update { it.copy(autoRepairProposal = null) }
    }

    fun confirmAndRunAutoRepair() {
        val prop = _uiState.value.autoRepairProposal ?: return
        val proj = _uiState.value.projects.firstOrNull { it.id == prop.projectId } ?: return
        if (prop.issues.none { it.selected }) {
            showMessage("Select at least one issue to repair.", isError = true, title = "Auto Repair")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningAutoRepair = true) }
            showTopBanner("Auto Repair Started", "Fixing build issues in ${proj.name}...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 1003,
                title = "Auto Repair Running",
                message = "Applying fixes to ${proj.name}...",
                deepLinkRoute = "build"
            )
            val result = withContext(Dispatchers.IO) {
                BuildAutoRepairEngine.applySelectedRepairs(proj, _uiState.value.buildConfigSpec, prop)
            }
            _uiState.update {
                it.copy(
                    isRunningAutoRepair = false,
                    autoRepairProposal = null,
                    buildConfigSpec = result.updatedConfig
                )
            }
            refreshProjectsOnly()
            reloadLiveTabsForProject(proj)
            val summary = if (result.appliedCount > 0) {
                "Fixed ${result.appliedCount} issue(s) across ${result.modifiedFiles.size} item(s). Rebuilding..."
            } else {
                "No automatic edits matched; check Build Log for details."
            }
            showMessage(summary, isError = result.appliedCount == 0, title = "Auto Repair Complete")
            notificationManager.postTaskNotification(
                id = 1003,
                title = "Auto Repair Complete",
                message = summary,
                deepLinkRoute = "build"
            )
            if (result.appliedCount > 0) {
                startBuild(lastBuildSigningPassword)
            }
        }
    }

    fun exportBuildReport(record: BuildRecord, format: BuildReportFormat) {
        viewModelScope.launch {
            buildEngine.exportBuildReport(record, format).onSuccess { file ->
                _uiState.update { it.copy(lastExportedReportPath = file.absolutePath) }
                showMessage("Exported report: ${file.name}")
            }.onFailure { err ->
                showMessage("Report export failed: ${err.message}", isError = true)
            }
        }
    }

    fun cancelBuild() {
        activeBuildJob?.cancel()
        _uiState.update {
            it.copy(
                isBuilding = false,
                activeBuildStage = BuildStage.CANCELLED,
                activeBuildStatusText = "Cancelled by user"
            )
        }
        showMessage("Build cancelled", title = "Build Cancelled")
        if (settings.value.notifyBuildComplete) {
            notificationManager.postTaskNotification(
                id = 1001,
                title = "Build Cancelled",
                message = "APK build was cancelled.",
                deepLinkRoute = "build"
            )
        }
    }

    fun saveArtifactToUri(sourceFile: File, destUri: Uri) {
        viewModelScope.launch {
            _uiState.update { st ->
                if (st.completedBuildRecord?.outputPath == sourceFile.absolutePath) {
                    st.copy(isDownloadingBuiltApk = true, completedBuildDownloadError = null)
                } else st
            }
            showTopBanner("Saving APK", "Writing ${sourceFile.name}...", isProgress = true)
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    require(sourceFile.exists() && sourceFile.isFile) { "Artifact file missing: ${sourceFile.name}" }
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Cannot write to selected destination.")
                }
            }
            res.onSuccess {
                _uiState.update { st ->
                    if (st.completedBuildRecord?.outputPath == sourceFile.absolutePath) {
                        st.copy(
                            completedBuildSavedPath = "Device Storage (${sourceFile.name})",
                            isDownloadingBuiltApk = false,
                            completedBuildDownloadError = null
                        )
                    } else st
                }
                showMessage("Saved ${sourceFile.name} to device storage", title = "Download Complete")
                notificationManager.postTaskNotification(
                    id = 1002,
                    title = "APK Saved",
                    message = "Saved ${sourceFile.name} to device storage.",
                    deepLinkRoute = "build"
                )
            }.onFailure { err ->
                _uiState.update { st ->
                    if (st.completedBuildRecord?.outputPath == sourceFile.absolutePath) {
                        st.copy(
                            isDownloadingBuiltApk = false,
                            completedBuildDownloadError = err.message ?: "Save failed"
                        )
                    } else st
                }
                showMessage("Save failed: ${err.message}", isError = true, title = "Download Failed")
            }
        }
    }

    fun downloadApkToDownloads(
        sourceFile: File,
        onNeedsSafFallback: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            _uiState.update { st ->
                if (st.completedBuildRecord?.outputPath == sourceFile.absolutePath) {
                    st.copy(isDownloadingBuiltApk = true, completedBuildDownloadError = null)
                } else st
            }
            val artifactExt = if (sourceFile.extension.equals("aab", true)) "AAB" else "APK"
            showTopBanner("Downloading $artifactExt", "Saving ${sourceFile.name} to Downloads...", isProgress = true)
            if (settings.value.notifyBuildComplete) {
                notificationManager.postProgressNotification(
                    id = 1002,
                    title = "Downloading $artifactExt",
                    message = "Saving ${sourceFile.name} to Downloads/TK Studio...",
                    deepLinkRoute = "build"
                )
            }
            apkRepo.downloadArtifactToPublicDownloads(sourceFile)
                .onSuccess { (savedLabel, _) ->
                    _uiState.update { st ->
                        if (st.completedBuildRecord?.outputPath == sourceFile.absolutePath) {
                            st.copy(
                                completedBuildSavedPath = savedLabel,
                                isDownloadingBuiltApk = false,
                                completedBuildDownloadError = null
                            )
                        } else st
                    }
                    showMessage("Saved to $savedLabel", title = "Download Complete")
                    if (settings.value.notifyBuildComplete) {
                        notificationManager.postTaskNotification(
                            id = 1002,
                            title = "$artifactExt Downloaded",
                            message = "Saved ${sourceFile.name} to $savedLabel",
                            deepLinkRoute = "build"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { st ->
                        if (st.completedBuildRecord?.outputPath == sourceFile.absolutePath) {
                            st.copy(
                                isDownloadingBuiltApk = false,
                                completedBuildDownloadError = if (onNeedsSafFallback != null) null else (err.message ?: "Unable to save to Downloads")
                            )
                        } else st
                    }
                    if (onNeedsSafFallback != null) {
                        dismissTopBanner()
                        onNeedsSafFallback()
                    } else {
                        val msg = "Download failed: ${err.message}"
                        showMessage(msg, isError = true, title = "Download Failed")
                        notificationManager.postTaskNotification(
                            id = 1002,
                            title = "Download Failed",
                            message = err.message ?: "Unable to save file to Downloads",
                            deepLinkRoute = "build"
                        )
                    }
                }
        }
    }

    fun openGitHubBuildHub(projectId: String? = null) {
        val resolvedId = projectId
            ?: _uiState.value.selectedBuildProjectId
            ?: _uiState.value.liveProjectId
            ?: _uiState.value.projects.firstOrNull()?.id
        _uiState.update {
            it.copy(
                gitCiInitialTab = 2,
                selectedGitProjectId = resolvedId
            )
        }
        val targetProj = _uiState.value.projects.firstOrNull { it.id == resolvedId }
        if (targetProj != null) {
            refreshLocalGit(targetProj)
        }
        if (settings.value.hasGitHubToken && settings.value.githubOwner.isNotBlank() && settings.value.githubRepo.isNotBlank()) {
            fetchGitHubRemote()
        }
    }

    fun consumeGitCiInitialTab() {
        _uiState.update { it.copy(gitCiInitialTab = 0) }
    }

    fun setupAndroidCiWorkflow(projectId: String) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        _uiState.update {
            it.copy(
                gitCiInitialTab = 2,
                selectedGitProjectId = proj.id
            )
        }
        viewModelScope.launch {
            val branch = settings.value.githubBranch.ifBlank { "main" }
            val projDir = File(proj.directoryPath)
            val isTkStudioSelf = proj.packageId == "com.tkofficial.tkstudio" ||
                proj.name.replace("_", " ").contains("tk studio", ignoreCase = true)

            if (!isTkStudioSelf && (proj.type == ProjectType.JAVA_ANDROID || proj.type == ProjectType.ANDROID_KOTLIN)) {
                val scaffoldRes = withContext(Dispatchers.IO) {
                    val res = com.example.data.tkgit.TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(
                        projectDir = projDir,
                        project = proj,
                        overwriteExisting = false
                    )
                    if (!File(projDir, ".tkstudio_git").exists()) {
                        LocalGitEngine.initRepo(projDir, branch)
                    }
                    res
                }
                refreshLocalGit(proj)
                refreshProjectsOnly()
                val msg = if (scaffoldRes.createdFiles.isEmpty()) {
                    "Gradle + .github/workflows/tk_android_ci.yml ready for '${proj.name}'"
                } else {
                    "Auto-set up ${scaffoldRes.createdFiles.size} build/CI file(s) for '${proj.name}'"
                }
                showMessage(msg, title = "GitHub CI Ready")
                return@launch
            }

            val existingTkCi = File(projDir, ".github/workflows/tk_android_ci.yml")
            if (existingTkCi.exists() && !isTkStudioSelf) {
                refreshLocalGit(proj)
                showMessage("Existing .github/workflows/tk_android_ci.yml ready for '${proj.name}'", title = "GitHub CI Ready")
                return@launch
            }

            val yaml = withContext(Dispatchers.IO) {
                WorkflowBuilderEngine.buildWorkflowYaml(
                    template = WorkflowBuilderEngine.WorkflowTemplate.ANDROID_GRADLE,
                    branch = branch,
                    enablePushTrigger = true,
                    enablePullRequest = true,
                    javaVersion = if (isTkStudioSelf) "21" else "17",
                    aabOnly = false
                )
            }
            WorkflowBuilderEngine.writeWorkflowSafely(
                projDir,
                WorkflowBuilderEngine.WorkflowTemplate.ANDROID_GRADLE.fileName,
                yaml
            ).onSuccess {
                refreshLocalGit(proj)
                refreshProjectsOnly()
                showMessage("Created .github/workflows/android-ci.yml for '${proj.name}'")
            }.onFailure { err ->
                showMessage("Workflow setup failed: ${err.message}", isError = true)
            }
        }
    }

    fun pushAndTriggerGitHubBuild(
        project: ProjectMetadata,
        onNeedsGitHubSetup: (() -> Unit)? = null
    ) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val owner = s.githubOwner.trim()
            val repo = s.githubRepo.trim()
            val branch = s.githubBranch.trim().ifBlank { "main" }
            if (token.isBlank() || owner.isBlank() || repo.isBlank()) {
                val errMsg = "Connect your GitHub account or configure owner/repo + token first to run cloud builds."
                _uiState.update {
                    it.copy(
                        isCloudBuildingGitHub = false,
                        cloudBuildStatusText = "",
                        gitCiInitialTab = 2,
                        selectedGitProjectId = project.id,
                        gitCiError = errMsg
                    )
                }
                showMessage(errMsg, isError = true, title = "GitHub Setup Required")
                onNeedsGitHubSetup?.invoke()
                return@launch
            }

            val projDir = File(project.directoryPath)
            if (!projDir.exists() || !projDir.isDirectory) {
                val errMsg = "Project directory not found on disk: ${project.name}"
                _uiState.update { it.copy(isCloudBuildingGitHub = false, cloudBuildStatusText = "", gitCiError = errMsg) }
                showMessage(errMsg, isError = true, title = "Build Failed")
                return@launch
            }

            _uiState.update {
                it.copy(
                    isCloudBuildingGitHub = true,
                    isPushingOrCloningGit = true,
                    cloudBuildStatusText = "Preparing Gradle & GitHub Actions workflow files...",
                    selectedGitProjectId = project.id,
                    gitCiError = null
                )
            }
            showTopBanner("GitHub Cloud Build", "Preparing ${project.name} for CI build...", isProgress = true)

            val missingBefore = withContext(Dispatchers.IO) {
                com.example.data.tkgit.TkGitBuildScaffolderEngine.inspectMissingBuildFiles(projDir, project.type)
            }
            if (missingBefore.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    com.example.data.tkgit.TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(
                        projectDir = projDir,
                        project = project,
                        overwriteExisting = false
                    )
                }
                refreshProjectsOnly()
            }
            withContext(Dispatchers.IO) {
                if (!File(projDir, ".tkstudio_git").exists()) {
                    LocalGitEngine.initRepo(projDir, branch)
                }
            }

            _uiState.update { it.copy(cloudBuildStatusText = "Pushing project source to $owner/$repo@$branch...") }
            val commitMsg = "Build ${project.name} via TK Studio GitHub CI"
            val pushRes = githubRepo.pushDirectoryViaGitTreeApi(
                owner = owner,
                repo = repo,
                branch = branch,
                token = token,
                rootDir = projDir,
                commitMessage = commitMsg,
                onProgress = { done, total, rel ->
                    if (done == 1 || done == total || done % 4 == 0) {
                        val status = "Uploading $done/$total: $rel"
                        _uiState.update { it.copy(cloudBuildStatusText = status) }
                        showTopBanner("Pushing $done/$total", rel, isProgress = true)
                    }
                }
            )

            pushRes.onSuccess { (count, commitSha) ->
                withContext(Dispatchers.IO) {
                    LocalGitEngine.commitStaged(
                        projectDir = projDir,
                        message = commitMsg,
                        authorName = s.gitAuthorName.ifBlank { "TK Studio" },
                        authorEmail = s.gitAuthorEmail.ifBlank { "dev@tkstudio.local" },
                        stageAllIfEmpty = true
                    )
                }
                refreshLocalGit(project)
                _uiState.update {
                    it.copy(
                        isPushingOrCloningGit = false,
                        cloudBuildStatusText = "Pushed $count files ($commitSha). Checking GitHub Actions runner..."
                    )
                }
                val config = GitRepoConfig(owner, repo, branch, true)
                val overviewRes = githubRepo.fetchRepoOverview(config, token)
                overviewRes.onSuccess { overview ->
                    val rl = githubRepo.lastRateLimitRemaining?.let { r -> "Rate Limit: $r/${githubRepo.lastRateLimitTotal ?: 5000}" }
                    _uiState.update { it.copy(githubOverview = overview, githubRateLimitInfo = rl) }
                    val hasActiveRun = overview.runs.any { it.status == "queued" || it.status == "in_progress" }
                    if (!hasActiveRun) {
                        val targetWf = overview.workflows.firstOrNull {
                            it.path.endsWith("tk_android_ci.yml", ignoreCase = true) ||
                                it.path.endsWith("android-ci.yml", ignoreCase = true)
                        } ?: overview.workflows.firstOrNull()
                        if (targetWf != null) {
                            githubRepo.triggerWorkflowDispatch(config, token, targetWf.id)
                            _uiState.update {
                                it.copy(cloudBuildStatusText = "Triggered '${targetWf.name}' on $owner/$repo. Polling status...")
                            }
                        } else {
                            _uiState.update {
                                it.copy(cloudBuildStatusText = "Pushed $count files. Waiting for GitHub Actions workflow registration...")
                            }
                        }
                    } else {
                        _uiState.update {
                            it.copy(cloudBuildStatusText = "GitHub Actions build running on $owner/$repo@$branch. Polling status...")
                        }
                    }
                }
                _uiState.update { it.copy(isCloudBuildingGitHub = false) }
                toggleCiPolling(true)
                val msg = "Pushed $count file(s) to $owner/$repo@$branch ($commitSha) — GitHub Actions CI started."
                showMessage(msg, title = "Cloud Build Started")
                notificationManager.postTaskNotification(2007, "GitHub CI Started", msg, "git")
            }.onFailure { err ->
                val errMsg = err.message ?: "Failed to push project to GitHub."
                _uiState.update {
                    it.copy(
                        isCloudBuildingGitHub = false,
                        isPushingOrCloningGit = false,
                        cloudBuildStatusText = "",
                        gitCiError = errMsg
                    )
                }
                showMessage("Cloud build push failed: $errMsg", isError = true, title = "Cloud Build Failed")
                notificationManager.postTaskNotification(2007, "GitHub CI Failed", errMsg, "git")
            }
        }
    }

    private suspend fun computeAndUpdateIncrementalCache(proj: ProjectMetadata): String = withContext(Dispatchers.IO) {
        val root = File(proj.directoryPath)
        val prevMap = dao.getProjectCache(proj.id).associateBy { it.relativePath }
        var hits = 0
        var misses = 0
        val newEntries = mutableListOf<IncrementalCacheEntity>()
        val now = System.currentTimeMillis()
        val buf = ByteArray(65536)
        root.walkTopDown()
            .filter { file ->
                if (!file.isFile) return@filter false
                val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
                !BuildPipelineEngine.run { com.example.data.BuildVerificationUtils.isIgnoredSourcePath(rel) }
            }
            .forEach { file ->
                val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
                val md = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        md.update(buf, 0, r)
                    }
                }
                val sha = md.digest().joinToString("") { "%02x".format(it) }
                val prev = prevMap[rel]
                if (prev != null && prev.sha256 == sha) hits++ else misses++
                newEntries.add(
                    IncrementalCacheEntity(
                        cacheKey = "${proj.id}:$rel",
                        projectId = proj.id,
                        relativePath = rel,
                        sha256 = sha,
                        lastSizeBytes = file.length(),
                        lastVerifiedAt = now
                    )
                )
            }
        dao.upsertCacheEntries(newEntries)
        "Cache hits: $hits, changed: $misses"
    }

    fun clearIncrementalCache() {
        viewModelScope.launch {
            dao.clearAllCache()
            _uiState.update { it.copy(incrementalCacheCount = 0) }
            showMessage("Cleared incremental build cache")
        }
    }

    // --- Toolchain ---
    fun refreshToolchain() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningToolchain = true) }
            val items = toolchainRepo.inspectToolchain()
            val env = toolchainRepo.inspectEnvironment(items)
            _uiState.update {
                it.copy(
                    toolchainItems = items,
                    toolchainEnvReport = env,
                    isScanningToolchain = false
                )
            }
            refreshBuildDiagnostics(_uiState.value.selectedBuildProjectId)
        }
    }

    fun runToolchainSelfTest(itemId: String) {
        val item = _uiState.value.toolchainItems.firstOrNull { it.id == itemId } ?: return
        viewModelScope.launch {
            val result = toolchainRepo.runSelfTest(item)
            _uiState.update { state ->
                state.copy(
                    toolchainItems = state.toolchainItems.map {
                        if (it.id == itemId) it.copy(lastTestResult = result) else it
                    }
                )
            }
            showMessage(result)
        }
    }

    fun importToolchainFile(uri: Uri) {
        viewModelScope.launch {
            toolchainRepo.importToolchainBinary(uri).onSuccess { (file, note) ->
                refreshToolchain()
                showMessage("Imported ${file.name} • $note")
            }.onFailure {
                showMessage("Tool import failed: ${it.message}", isError = true)
            }
        }
    }

    // --- Signing ---
    fun createSigningKey(
        alias: String,
        cn: String,
        ou: String,
        org: String,
        locality: String,
        state: String,
        country: String,
        algorithm: String,
        keySize: Int,
        validityYears: Int,
        password: String,
        onDone: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            signingRepo.createSigningKey(alias, cn, ou, org, locality, state, country, algorithm, keySize, validityYears, password)
                .onSuccess { key ->
                    val nextKeys = signingRepo.loadKeys()
                    _uiState.update { st ->
                        st.copy(
                            signingKeys = nextKeys,
                            myApplications = MyApplicationsEngine.deriveApplications(st.projects, st.buildHistory, nextKeys, st.downloadedArtifacts)
                        )
                    }
                    showMessage("Created signing key '${key.alias}'")
                    onDone(true)
                }
                .onFailure { err ->
                    showMessage("Key creation failed: ${err.message}", isError = true)
                    onDone(false)
                }
        }
    }

    fun verifySigningKeyPassword(key: SigningKeyInfo, password: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            signingRepo.verifyKeyPassword(key, password).onSuccess { ok ->
                val msg = if (ok) "Password verified for '${key.alias}'" else "Password mismatch"
                showMessage(msg, isError = !ok)
                onResult(ok, msg)
            }.onFailure {
                val msg = "Wrong password or unreadable key vault for '${key.alias}'"
                showMessage(msg, isError = true)
                onResult(false, msg)
            }
        }
    }

    fun exportEncryptedSigningKey(key: SigningKeyInfo, password: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            signingRepo.exportEncryptedKeyBackup(key, password).onSuccess { file ->
                val msg = "Exported encrypted vault backup: ${file.name}"
                showMessage(msg)
                onResult(msg)
            }.onFailure { err ->
                val msg = "Encrypted backup failed: ${err.message}"
                showMessage(msg, isError = true)
                onResult(msg)
            }
        }
    }

    fun deleteSigningKey(key: SigningKeyInfo) {
        viewModelScope.launch {
            signingRepo.deleteKey(key)
            val nextKeys = signingRepo.loadKeys()
            _uiState.update { st ->
                st.copy(
                    signingKeys = nextKeys,
                    myApplications = MyApplicationsEngine.deriveApplications(st.projects, st.buildHistory, nextKeys, st.downloadedArtifacts)
                )
            }
            showMessage("Removed key '${key.alias}'")
        }
    }

    // --- Local Git, Workflow Builder & GitHub CI ---
    fun initLocalGit(project: ProjectMetadata) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.initRepo(File(project.directoryPath), settings.value.githubBranch.ifBlank { "main" })
            }.onSuccess {
                refreshLocalGit(project)
                showMessage("Initialized local Git repository in '${project.name}'")
            }.onFailure { showMessage("Git init failed: ${it.message}", isError = true) }
        }
    }

    fun refreshLocalGit(project: ProjectMetadata? = _uiState.value.projects.firstOrNull()) {
        val proj = project ?: return
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) { LocalGitEngine.inspectStatus(File(proj.directoryPath)) }
            val commits = withContext(Dispatchers.IO) { LocalGitEngine.loadCommits(File(proj.directoryPath)) }
            val allDiffs = (status.stagedFiles + status.unstagedFiles).sortedBy { it.relativePath }
            _uiState.update {
                it.copy(
                    localGitStatus = status,
                    localGitDiffs = allDiffs,
                    localGitCommits = commits
                )
            }
        }
    }

    fun stageLocalFile(project: ProjectMetadata, relativePath: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { LocalGitEngine.stageFile(File(project.directoryPath), relativePath) }
                .onSuccess { refreshLocalGit(project) }
                .onFailure { showMessage("Stage failed: ${it.message}", isError = true) }
        }
    }

    fun unstageLocalFile(project: ProjectMetadata, relativePath: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { LocalGitEngine.unstageFile(File(project.directoryPath), relativePath) }
                .onSuccess { refreshLocalGit(project) }
                .onFailure { showMessage("Unstage failed: ${it.message}", isError = true) }
        }
    }

    fun stageAllLocalFiles(project: ProjectMetadata) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { LocalGitEngine.stageAll(File(project.directoryPath)) }
                .onSuccess { count ->
                    refreshLocalGit(project)
                    showMessage("Staged $count change(s)")
                }
                .onFailure { showMessage("Stage all failed: ${it.message}", isError = true) }
        }
    }

    fun commitLocalGit(project: ProjectMetadata, message: String) {
        val s = settings.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.commitStaged(
                    projectDir = File(project.directoryPath),
                    message = message,
                    authorName = s.gitAuthorName,
                    authorEmail = s.gitAuthorEmail,
                    stageAllIfEmpty = true
                )
            }.onSuccess { record ->
                refreshLocalGit(project)
                showMessage("Committed ${record.id} on ${record.branch}")
            }.onFailure { showMessage("Commit failed: ${it.message}", isError = true) }
        }
    }

    fun createGitBranch(project: ProjectMetadata, branchName: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.createBranch(File(project.directoryPath), branchName, switchToIt = true)
            }.onSuccess { branch ->
                refreshLocalGit(project)
                showMessage("Switched to new branch '$branch'")
            }.onFailure { showMessage("Create branch failed: ${it.message}", isError = true) }
        }
    }

    fun switchGitBranch(project: ProjectMetadata, branchName: String, discardUncommitted: Boolean = false) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.switchBranch(File(project.directoryPath), branchName, discardUncommitted)
            }.onSuccess {
                refreshLocalGit(project)
                refreshProjectsOnly()
                if (_uiState.value.liveProjectId == project.id) selectLiveCodingProject(project.id)
                showMessage("Checked out branch '$branchName'")
            }.onFailure { showMessage("Branch switch blocked: ${it.message}", isError = true) }
        }
    }

    fun deleteGitBranch(project: ProjectMetadata, branchName: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.deleteBranch(File(project.directoryPath), branchName)
            }.onSuccess {
                refreshLocalGit(project)
                showMessage("Deleted branch '$branchName'")
            }.onFailure { showMessage("Delete branch failed: ${it.message}", isError = true) }
        }
    }

    fun previewGitMerge(project: ProjectMetadata, sourceBranch: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.previewMerge(File(project.directoryPath), sourceBranch)
            }.onSuccess { preview ->
                _uiState.update { it.copy(gitMergePreview = preview) }
            }.onFailure { showMessage("Merge preview failed: ${it.message}", isError = true) }
        }
    }

    fun dismissGitMergePreview() = _uiState.update { it.copy(gitMergePreview = null) }

    fun applyGitMerge(project: ProjectMetadata, sourceBranch: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.applyMerge(File(project.directoryPath), sourceBranch)
            }.onSuccess { res ->
                _uiState.update { it.copy(gitMergePreview = null) }
                refreshLocalGit(project)
                refreshProjectsOnly()
                reloadLiveTabsForProject(project)
                if (res.conflictingFiles.isEmpty()) {
                    showMessage("Merged '$sourceBranch' cleanly (${res.cleanFiles.size} file(s))")
                } else {
                    showMessage("Merge has ${res.conflictingFiles.size} conflict(s) to resolve", isError = true)
                }
            }.onFailure { showMessage("Merge failed: ${it.message}", isError = true) }
        }
    }

    fun resolveGitConflict(project: ProjectMetadata, relativePath: String, keepOurs: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.resolveConflict(File(project.directoryPath), relativePath, keepOurs)
            }.onSuccess {
                refreshLocalGit(project)
                refreshProjectsOnly()
                reloadLiveTabsForProject(project)
                showMessage("Resolved conflict in $relativePath (${if (keepOurs) "kept ours" else "accepted theirs"})")
            }.onFailure { showMessage("Resolve conflict failed: ${it.message}", isError = true) }
        }
    }

    fun stashLocalChanges(project: ProjectMetadata, label: String = "WIP") {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.stashChanges(File(project.directoryPath), label)
            }.onSuccess { entry ->
                refreshLocalGit(project)
                refreshProjectsOnly()
                showMessage("Stashed ${entry.fileCount} file(s) as ${entry.id}")
            }.onFailure { showMessage("Stash failed: ${it.message}", isError = true) }
        }
    }

    fun popLocalStash(project: ProjectMetadata, stashId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.popStash(File(project.directoryPath), stashId)
            }.onSuccess { count ->
                refreshLocalGit(project)
                refreshProjectsOnly()
                reloadLiveTabsForProject(project)
                showMessage("Applied stash ($count file(s))")
            }.onFailure { showMessage("Pop stash failed: ${it.message}", isError = true) }
        }
    }

    fun resetLocalWorkingTree(project: ProjectMetadata) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                LocalGitEngine.resetWorkingTreeToHead(File(project.directoryPath))
            }.onSuccess { count ->
                refreshLocalGit(project)
                refreshProjectsOnly()
                if (_uiState.value.liveProjectId == project.id) selectLiveCodingProject(project.id)
                showMessage("Reset workspace to branch HEAD ($count file(s) restored)")
            }.onFailure { showMessage("Reset failed: ${it.message}", isError = true) }
        }
    }

    fun previewWorkflowYaml(project: ProjectMetadata, fileName: String, yaml: String) {
        viewModelScope.launch {
            val preview = withContext(Dispatchers.IO) {
                WorkflowBuilderEngine.previewWorkflowDiff(File(project.directoryPath), fileName, yaml)
            }
            _uiState.update { it.copy(workflowDiffPreview = preview) }
        }
    }

    fun dismissWorkflowDiffPreview() = _uiState.update { it.copy(workflowDiffPreview = null) }

    fun saveWorkflowYamlToProject(project: ProjectMetadata, fileName: String, yaml: String) {
        viewModelScope.launch {
            WorkflowBuilderEngine.writeWorkflowSafely(File(project.directoryPath), fileName, yaml)
                .onSuccess {
                    _uiState.update { it.copy(workflowDiffPreview = null) }
                    refreshLocalGit(project)
                    refreshProjectsOnly()
                    showMessage("Saved .github/workflows/$fileName (with .bak backup if existing)")
                }
                .onFailure { showMessage("Workflow save failed: ${it.message}", isError = true) }
        }
    }

    fun saveGitHubConfig(
        owner: String,
        repo: String,
        branch: String,
        tokenInput: String,
        clientId: String = settings.value.githubClientId
    ) {
        viewModelScope.launch {
            if (tokenInput.isNotBlank()) {
                credentialStore.saveGitHubToken(tokenInput.trim())
            }
            val hasEncryptedToken = credentialStore.hasGitHubToken()
            updateSettings {
                it.copy(
                    githubOwner = owner.trim(),
                    githubRepo = repo.trim(),
                    githubBranch = branch.trim().ifEmpty { "main" },
                    githubClientId = clientId.trim(),
                    hasGitHubToken = hasEncryptedToken
                )
            }
            _uiState.value.projects.firstOrNull()?.let { proj ->
                withContext(Dispatchers.IO) {
                    LocalGitEngine.saveRemoteConfig(File(proj.directoryPath), owner, repo, branch)
                }
                refreshLocalGit(proj)
            }
            showMessage(if (tokenInput.isNotBlank()) "GitHub token encrypted in Keystore & config saved" else "GitHub repository config saved")
        }
    }

    fun disconnectGitHub() {
        viewModelScope.launch {
            ciPollingJob?.cancel()
            credentialStore.clearGitHubToken()
            updateSettings { it.copy(hasGitHubToken = false) }
            _uiState.update {
                it.copy(
                    githubAccount = null,
                    githubAccessibleRepos = emptyList(),
                    githubOverview = null,
                    githubDeviceCode = null,
                    isPollingDeviceAuth = false,
                    isPollingCi = false,
                    ciRunLogs = emptyList()
                )
            }
            showMessage("Disconnected GitHub account & wiped encrypted token")
        }
    }

    fun startGitHubDeviceFlow(clientId: String) {
        viewModelScope.launch {
            updateSettings { it.copy(githubClientId = clientId.trim()) }
            _uiState.update { it.copy(gitCiError = null, isLoadingGitCi = true) }
            githubRepo.requestDeviceCode(clientId.trim()).onSuccess { codeResp ->
                _uiState.update { it.copy(githubDeviceCode = codeResp, isLoadingGitCi = false) }
                showMessage("Enter code ${codeResp.userCode} at github.com/login/device")
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingGitCi = false, gitCiError = err.message) }
                showMessage("Device Flow failed: ${err.message}", isError = true)
            }
        }
    }

    fun pollGitHubDeviceToken() {
        val codeResp = _uiState.value.githubDeviceCode ?: return
        val clientId = settings.value.githubClientId
        viewModelScope.launch {
            _uiState.update { it.copy(isPollingDeviceAuth = true, gitCiError = null) }
            githubRepo.pollDeviceAccessToken(clientId, codeResp.deviceCode).onSuccess { res ->
                when {
                    res.accessToken != null -> {
                        credentialStore.saveGitHubToken(res.accessToken)
                        updateSettings { it.copy(hasGitHubToken = true) }
                        _uiState.update { it.copy(githubDeviceCode = null, isPollingDeviceAuth = false) }
                        fetchGitHubAccountAndRepos()
                        showMessage("Authorized via GitHub OAuth Device Flow")
                    }
                    res.pending -> {
                        _uiState.update { it.copy(isPollingDeviceAuth = false) }
                        showMessage("Waiting for authorization on GitHub (${codeResp.userCode})...")
                    }
                    else -> {
                        _uiState.update { it.copy(isPollingDeviceAuth = false, gitCiError = res.error) }
                        showMessage(res.error ?: "OAuth error", isError = true)
                    }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isPollingDeviceAuth = false, gitCiError = err.message) }
                showMessage("OAuth poll error: ${err.message}", isError = true)
            }
        }
    }

    fun fetchGitHubAccountAndRepos() {
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            if (token.isBlank()) {
                _uiState.update { it.copy(gitCiError = "Authorize GitHub via Device Flow or scoped PAT first.") }
                return@launch
            }
            _uiState.update { it.copy(isLoadingGitCi = true, gitCiError = null) }
            githubRepo.fetchAuthenticatedUserAndScopes(token).onSuccess { account ->
                val repos = githubRepo.fetchAccessibleRepos(token).getOrDefault(emptyList())
                val rl = githubRepo.lastRateLimitRemaining?.let { rem ->
                    "Rate Limit: $rem/${githubRepo.lastRateLimitTotal ?: 5000}"
                }
                _uiState.update {
                    it.copy(
                        githubAccount = account,
                        githubAccessibleRepos = repos,
                        githubRateLimitInfo = rl,
                        isLoadingGitCi = false
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingGitCi = false, gitCiError = err.message) }
            }
        }
    }

    fun createRemoteGitHubRepo(name: String, description: String, isPrivate: Boolean) {
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            if (token.isBlank()) {
                showMessage("Authorize GitHub account first.", isError = true)
                return@launch
            }
            _uiState.update { it.copy(isLoadingGitCi = true, gitCiError = null) }
            githubRepo.createRemoteRepository(token, name, description, isPrivate).onSuccess { created ->
                updateSettings {
                    it.copy(
                        githubOwner = created.owner,
                        githubRepo = created.name,
                        githubBranch = created.defaultBranch
                    )
                }
                val repos = githubRepo.fetchAccessibleRepos(token).getOrDefault(emptyList())
                _uiState.update { it.copy(githubAccessibleRepos = repos, isLoadingGitCi = false) }
                showMessage("Created repository ${created.fullName}")
                fetchGitHubRemote()
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingGitCi = false, gitCiError = err.message) }
                showMessage("Create repo failed: ${err.message}", isError = true)
            }
        }
    }

    fun cloneGitHubRepoToWorkspace(owner: String, repo: String, branch: String) {
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            if (token.isBlank()) {
                showMessage("Authorize GitHub account first.", isError = true)
                return@launch
            }
            showTopBanner("Cloning Repository", "Cloning $owner/$repo@$branch...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 2001,
                title = "Cloning $owner/$repo",
                message = "Downloading repository snapshot ($branch)...",
                deepLinkRoute = "git"
            )
            _uiState.update { it.copy(isPushingOrCloningGit = true, gitCiError = null) }
            val destDir = workspaceRepo.allocateProjectDir(repo)
            githubRepo.cloneRepoToDirectory(owner, repo, branch, token, destDir).onSuccess { fileCount ->
                val meta = workspaceRepo.registerClonedWorkspaceDir(destDir, repo)
                withContext(Dispatchers.IO) {
                    LocalGitEngine.initRepo(destDir, branch)
                    LocalGitEngine.saveRemoteConfig(destDir, owner, repo, branch)
                    LocalGitEngine.commitStaged(
                        destDir,
                        "Initial clone from $owner/$repo@$branch",
                        settings.value.gitAuthorName,
                        settings.value.gitAuthorEmail,
                        stageAllIfEmpty = true
                    )
                }
                refreshProjectsOnly()
                selectBuildProject(meta.id)
                selectLiveCodingProject(meta.id)
                refreshLocalGit(meta)
                _uiState.update { it.copy(isPushingOrCloningGit = false) }
                val msg = "Cloned $owner/$repo ($fileCount files)"
                showMessage(msg, title = "Clone Complete")
                notificationManager.postTaskNotification(2001, "Clone Complete", msg, "git")
            }.onFailure { err ->
                destDir.deleteRecursively()
                _uiState.update { it.copy(isPushingOrCloningGit = false, gitCiError = err.message) }
                showMessage("Clone failed: ${err.message}", isError = true, title = "Clone Failed")
                notificationManager.postTaskNotification(2001, "Clone Failed", err.message ?: "Git clone error", "git")
            }
        }
    }

    fun pullRemoteBranchToProject(project: ProjectMetadata) {
        val s = settings.value
        if (s.githubOwner.isBlank() || s.githubRepo.isBlank()) {
            showMessage("Select or configure a GitHub owner/repo first.", isError = true)
            return
        }
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            if (token.isBlank()) {
                showMessage("Authorize GitHub token first.", isError = true)
                return@launch
            }
            showTopBanner("Pulling Branch", "Syncing ${s.githubOwner}/${s.githubRepo}@${s.githubBranch}...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 2004,
                title = "Pulling ${s.githubOwner}/${s.githubRepo}",
                message = "Syncing ${s.githubBranch} into ${project.name}...",
                deepLinkRoute = "git"
            )
            _uiState.update { it.copy(isPushingOrCloningGit = true, gitCiError = null) }
            backupRepo.createSnapshot(project, "Pre-pull (${s.githubBranch})", null).onSuccess {
                _uiState.update { it.copy(backups = backupRepo.loadSnapshots()) }
            }
            githubRepo.cloneRepoToDirectory(s.githubOwner, s.githubRepo, s.githubBranch, token, File(project.directoryPath))
                .onSuccess { count ->
                    refreshProjectsOnly()
                    refreshLocalGit(project)
                    if (_uiState.value.liveProjectId == project.id) selectLiveCodingProject(project.id)
                    _uiState.update { it.copy(isPushingOrCloningGit = false) }
                    val msg = "Pulled $count file(s) from ${s.githubOwner}/${s.githubRepo}@${s.githubBranch}"
                    showMessage(msg, title = "Pull Complete")
                    notificationManager.postTaskNotification(2004, "Pull Complete", msg, "git")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isPushingOrCloningGit = false, gitCiError = err.message) }
                    showMessage("Pull failed: ${err.message}", isError = true, title = "Pull Failed")
                    notificationManager.postTaskNotification(2004, "Pull Failed", err.message ?: "Git pull error", "git")
                }
        }
    }

    fun pushProjectToGitHub(project: ProjectMetadata, commitMessage: String) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            if (!config.isConfigured) {
                showMessage("Configure GitHub repository and authorize token first.", isError = true)
                return@launch
            }
            val status = withContext(Dispatchers.IO) { LocalGitEngine.inspectStatus(File(project.directoryPath)) }
            val paths = (status.stagedFiles + status.unstagedFiles).map { it.relativePath }.distinct()
            if (paths.isEmpty()) {
                showMessage("No local changed files to push via Contents API.")
                return@launch
            }
            showTopBanner("Pushing Changes", "Pushing ${paths.size} file(s) to ${config.owner}/${config.repo}...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 2005,
                title = "Pushing to GitHub",
                message = "Uploading ${paths.size} file(s) to ${config.owner}/${config.repo}...",
                deepLinkRoute = "git"
            )
            _uiState.update { it.copy(isPushingOrCloningGit = true, gitCiError = null) }
            githubRepo.pushFilesViaContentsApi(config, token, File(project.directoryPath), paths, commitMessage)
                .onSuccess { count ->
                    withContext(Dispatchers.IO) {
                        LocalGitEngine.commitStaged(
                            File(project.directoryPath),
                            commitMessage.ifBlank { "Push $count file(s) to GitHub" },
                            s.gitAuthorName,
                            s.gitAuthorEmail,
                            stageAllIfEmpty = true
                        )
                    }
                    refreshLocalGit(project)
                    _uiState.update { it.copy(isPushingOrCloningGit = false) }
                    val msg = "Pushed $count file(s) to ${config.owner}/${config.repo}"
                    showMessage(msg, title = "Push Complete")
                    notificationManager.postTaskNotification(2005, "Push Complete", msg, "git")
                    fetchGitHubRemote()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isPushingOrCloningGit = false, gitCiError = err.message) }
                    showMessage("Push failed: ${err.message}", isError = true, title = "Push Failed")
                    notificationManager.postTaskNotification(2005, "Push Failed", err.message ?: "Git push error", "git")
                }
        }
    }

    fun uploadZipAndPushToGitHub(
        zipUri: Uri,
        repoUrlOrSlug: String,
        branch: String,
        tokenOverride: String,
        commitMessage: String
    ) {
        viewModelScope.launch {
            if (tokenOverride.isNotBlank()) {
                credentialStore.saveGitHubToken(tokenOverride.trim())
            }
            val token = credentialStore.readGitHubToken()
            val s = settings.value
            val parsed = GitHubApiDiagnostics.parseGitRepoInput(repoUrlOrSlug)
            val owner = parsed?.first ?: s.githubOwner.trim()
            val repo = parsed?.second ?: s.githubRepo.trim()
            val cleanBranch = branch.trim().ifBlank { s.githubBranch.ifBlank { "main" } }
            if (owner.isBlank() || repo.isBlank() || token.isBlank()) {
                showMessage("Connect GitHub account or paste Repo URL + Token first.", isError = true, title = "GitHub Required")
                return@launch
            }
            updateSettings {
                it.copy(
                    githubOwner = owner,
                    githubRepo = repo,
                    githubBranch = cleanBranch,
                    hasGitHubToken = true
                )
            }
            showTopBanner("Extracting ZIP", "Preparing archive for $owner/$repo...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 2006,
                title = "Uploading ZIP to GitHub",
                message = "Extracting archive & pushing to $owner/$repo...",
                deepLinkRoute = "git"
            )
            _uiState.update { it.copy(isPushingOrCloningGit = true, gitCiError = null) }

            val stagingDir = File(getApplication<Application>().cacheDir, "tk_zip_push_${UUID.randomUUID().toString().take(8)}")
            try {
                val extractedCount = withContext(Dispatchers.IO) {
                    stagingDir.mkdirs()
                    val resolver = getApplication<Application>().contentResolver
                    val stream = resolver.openInputStream(zipUri)
                        ?: throw IllegalStateException("Unable to read selected ZIP archive.")
                    stream.use { input ->
                        WorkspaceSecurityCore.extractZipSafely(
                            inputStream = input,
                            targetDir = stagingDir,
                            zipSlipGuard = settings.value.zipSlipGuardEnabled
                        )
                    }
                }
                showTopBanner("Pushing to GitHub", "Uploading $extractedCount extracted file(s) to $owner/$repo...", isProgress = true)
                val res = githubRepo.pushDirectoryViaGitTreeApi(
                    owner = owner,
                    repo = repo,
                    branch = cleanBranch,
                    token = token,
                    rootDir = stagingDir,
                    commitMessage = commitMessage,
                    onProgress = { done, total, rel ->
                        if (done == 1 || done == total || done % 5 == 0) {
                            showTopBanner("Pushing $done/$total", rel, isProgress = true)
                        }
                    }
                )
                res.onSuccess { (count, commitSha) ->
                    _uiState.update { it.copy(isPushingOrCloningGit = false) }
                    val msg = "Extracted & pushed $count file(s) to $owner/$repo@$cleanBranch ($commitSha)"
                    showMessage(msg, title = "ZIP Pushed to GitHub")
                    notificationManager.postTaskNotification(2006, "GitHub Push Complete", msg, "git")
                    fetchGitHubRemote()
                }.onFailure { err ->
                    _uiState.update { it.copy(isPushingOrCloningGit = false, gitCiError = err.message) }
                    val errMsg = err.message ?: "ZIP push failed"
                    showMessage(errMsg, isError = true, title = "ZIP Push Failed")
                    notificationManager.postTaskNotification(2006, "ZIP Push Failed", errMsg, "git")
                }
            } catch (err: Throwable) {
                _uiState.update { it.copy(isPushingOrCloningGit = false, gitCiError = err.message) }
                val errMsg = err.message ?: "ZIP extraction failed"
                showMessage(errMsg, isError = true, title = "ZIP Push Failed")
                notificationManager.postTaskNotification(2006, "ZIP Push Failed", errMsg, "git")
            } finally {
                withContext(Dispatchers.IO) { stagingDir.deleteRecursively() }
            }
        }
    }

    fun fetchGitHubRemote() {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            _uiState.update { it.copy(isLoadingGitCi = true, gitCiError = null) }
            githubRepo.fetchRepoOverview(config, token).onSuccess { overview ->
                val rl = githubRepo.lastRateLimitRemaining?.let { rem ->
                    "Rate Limit: $rem/${githubRepo.lastRateLimitTotal ?: 5000}"
                }
                _uiState.update { it.copy(githubOverview = overview, githubRateLimitInfo = rl, isLoadingGitCi = false) }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingGitCi = false, gitCiError = err.message) }
            }
        }
    }

    fun toggleCiPolling(enabled: Boolean) {
        ciPollingJob?.cancel()
        _uiState.update { it.copy(isPollingCi = enabled) }
        if (!enabled) return
        ciPollingJob = viewModelScope.launch {
            while (true) {
                val rem = githubRepo.lastRateLimitRemaining
                if (rem != null && rem < 25) {
                    showMessage("Paused CI auto-polling to preserve GitHub rate limit ($rem left)", isError = true)
                    _uiState.update { it.copy(isPollingCi = false) }
                    break
                }
                val s = settings.value
                val token = credentialStore.readGitHubToken()
                val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
                if (!config.isConfigured) {
                    _uiState.update { it.copy(isPollingCi = false) }
                    break
                }
                githubRepo.fetchRepoOverview(config, token).onSuccess { overview ->
                    val rl = githubRepo.lastRateLimitRemaining?.let { r -> "Rate Limit: $r/${githubRepo.lastRateLimitTotal ?: 5000}" }
                    _uiState.update { it.copy(githubOverview = overview, githubRateLimitInfo = rl) }
                    val hasActive = overview.runs.any { it.status == "queued" || it.status == "in_progress" }
                    if (!hasActive) {
                        val latest = overview.runs.firstOrNull()
                        if (latest != null && settings.value.notifyBuildComplete) {
                            notificationManager.postTaskNotification(
                                id = 2002,
                                title = "Remote CI: ${latest.name}",
                                message = "Status: ${latest.conclusion ?: latest.status} on ${latest.branch}",
                                deepLinkRoute = "git"
                            )
                        }
                        _uiState.update { it.copy(isPollingCi = false) }
                        return@launch
                    }
                }.onFailure {
                    _uiState.update { it.copy(isPollingCi = false) }
                    return@launch
                }
                delay(8000L)
            }
        }
    }

    fun fetchCiRunLogs(runId: Long) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            githubRepo.fetchRunJobLogsSummary(config, token, runId).onSuccess { lines ->
                _uiState.update { it.copy(ciRunLogs = lines) }
            }.onFailure { showMessage("Log fetch failed: ${it.message}", isError = true) }
        }
    }

    fun downloadCiArtifact(artifact: CiArtifactInfo) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            _uiState.update { it.copy(isDownloadingArtifact = true) }
            githubRepo.downloadArtifactZipAndVerify(config, token, artifact, artifactsDir).onSuccess { rec ->
            val list = loadDownloadedArtifactsFromDisk()
                val breakdown = envHealthEngine.computeStorageBreakdown()
                _uiState.update {
                    it.copy(
                        downloadedArtifacts = list,
                        isDownloadingArtifact = false,
                        storageBreakdown = breakdown,
                        storageUsageBytes = breakdown.projectsBytes
                    )
                }
                val apkNote = if (rec.extractedApkPath != null) " • APK ready to inspect" else ""
                showMessage("Downloaded ${rec.name} (SHA-256 ${rec.sha256.take(10)}...)$apkNote", title = "Artifact Ready")
                if (settings.value.notifyBuildComplete) {
                    notificationManager.postTaskNotification(
                        id = 2003,
                        title = "Artifact Downloaded",
                        message = "${rec.name} (${rec.sizeBytes / 1024} KB) verified on disk.",
                        deepLinkRoute = "git"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isDownloadingArtifact = false) }
                showMessage("Artifact download failed: ${err.message}", isError = true, title = "Download Failed")
            }
        }
    }

    fun deleteDownloadedArtifact(record: DownloadedArtifactRecord) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                File(record.localPath).delete()
                record.extractedDirPath?.let { File(it).deleteRecursively() }
            }
            val breakdown = envHealthEngine.computeStorageBreakdown()
            _uiState.update {
                it.copy(
                    downloadedArtifacts = loadDownloadedArtifactsFromDisk(),
                    storageBreakdown = breakdown,
                    storageUsageBytes = breakdown.projectsBytes
                )
            }
            showMessage("Deleted local artifact '${record.name}'")
        }
    }

    fun publishGitHubRelease(
        tagName: String,
        releaseName: String,
        changelog: String,
        draft: Boolean,
        assetFilePath: String? = null
    ) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            val asset = assetFilePath?.let { File(it) }?.takeIf { it.exists() }
            githubRepo.createRelease(config, token, tagName, releaseName, changelog, draft, asset)
                .onSuccess { url -> showMessage("Release created: $url") }
                .onFailure { showMessage("Release failed: ${it.message}", isError = true) }
        }
    }

    fun triggerWorkflow(workflowId: Long) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            githubRepo.triggerWorkflowDispatch(config, token, workflowId).onSuccess {
                showMessage("Workflow dispatch queued")
                fetchGitHubRemote()
                toggleCiPolling(true)
            }.onFailure {
                showMessage("Dispatch failed: ${it.message}", isError = true)
            }
        }
    }

    fun rerunOrCancelCiRun(runId: Long, cancel: Boolean) {
        val s = settings.value
        viewModelScope.launch {
            val token = credentialStore.readGitHubToken()
            val config = GitRepoConfig(s.githubOwner, s.githubRepo, s.githubBranch, token.isNotBlank())
            githubRepo.rerunOrCancelRun(config, token, runId, cancel).onSuccess {
                showMessage(if (cancel) "Cancellation requested" else "Rerun requested")
                fetchGitHubRemote()
            }.onFailure {
                showMessage("CI action failed: ${it.message}", isError = true)
            }
        }
    }

    private suspend fun loadDownloadedArtifactsFromDisk(): List<DownloadedArtifactRecord> = withContext(Dispatchers.IO) {
        if (!artifactsDir.exists()) return@withContext emptyList()
        (artifactsDir.listFiles()?.filter { it.isFile && it.extension.equals("zip", ignoreCase = true) } ?: emptyList())
            .sortedByDescending { it.lastModified() }
            .map { zip ->
                val base = zip.nameWithoutExtension
                val id = base.substringAfterLast('_').toLongOrNull() ?: zip.lastModified()
                val name = base.substringBeforeLast('_', base)
                val extractDir = File(artifactsDir, "extracted_$base")
                val apkInside = if (extractDir.exists()) {
                    extractDir.walkTopDown().firstOrNull { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                } else null
                val aabInside = if (extractDir.exists()) {
                    extractDir.walkTopDown().firstOrNull { it.isFile && it.extension.equals("aab", ignoreCase = true) }
                } else null
                val cacheKey = "${zip.absolutePath}:${zip.lastModified()}:${zip.length()}"
                val sha = artifactHashCache.getOrPut(cacheKey) {
                    val md = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(16384)
                    FileInputStream(zip).use { fis ->
                        var r = fis.read(buf)
                        while (r != -1) {
                            md.update(buf, 0, r)
                            r = fis.read(buf)
                        }
                    }
                    md.digest().joinToString("") { "%02x".format(it) }
                }
                DownloadedArtifactRecord(
                    id = id,
                    name = name,
                    localPath = zip.absolutePath,
                    sizeBytes = zip.length(),
                    sha256 = sha,
                    downloadedAt = zip.lastModified(),
                    extractedDirPath = extractDir.takeIf { it.exists() }?.absolutePath,
                    extractedApkPath = apkInside?.absolutePath,
                    extractedAabPath = aabInside?.absolutePath
                )
            }
    }

    // --- Security, App Lock PIN & Diagnostics ---
    fun runSecurityAudit() {
        viewModelScope.launch {
            showTopBanner("Security Audit Started", "Scanning workspace & manifests...", isProgress = true)
            notificationManager.postProgressNotification(
                id = 3001,
                title = "Security Audit Running",
                message = "Scanning projects for secrets & manifest risks...",
                deepLinkRoute = "security"
            )
            _uiState.update { it.copy(isScanningSecurity = true) }
            val findings = securityEngine.runAudit(_uiState.value.projects, settings.value)
            val highCount = findings.count { it.severity == com.example.model.FindingSeverity.HIGH }
            _uiState.update { it.copy(securityFindings = findings, isScanningSecurity = false) }
            val summary = if (highCount > 0) "$highCount high-risk finding(s) detected" else "Workspace security check clean"
            showMessage(summary, isError = highCount > 0, title = "Security Audit Complete")
            if (settings.value.notifySecurityAlerts) {
                notificationManager.postTaskNotification(
                    id = 3001,
                    title = if (highCount > 0) "Security Audit: $highCount High-Risk" else "Security Audit Passed",
                    message = summary,
                    deepLinkRoute = "security",
                    isSecurityAlert = highCount > 0
                )
            }
        }
    }

    fun applySecurityRepair(finding: SecurityFinding) {
        viewModelScope.launch {
            securityEngine.applyRepair(finding).onSuccess { ok ->
                if (ok) {
                    showMessage("Applied repair to ${File(finding.filePath ?: "").name}")
                    runSecurityAudit()
                } else {
                    showMessage("Line changed since scan; re-run audit.", isError = true)
                }
            }
        }
    }

    fun exportPrivacyMetadata() {
        viewModelScope.launch {
            securityEngine.exportPrivacyMetadataSummary(_uiState.value.projects, settings.value)
                .onSuccess { file ->
                    _uiState.update { it.copy(lastPrivacyExportPath = file.absolutePath) }
                    showMessage("Exported sanitized privacy report: ${file.name}")
                }
                .onFailure { showMessage("Privacy export failed: ${it.message}", isError = true) }
        }
    }

    fun setAppLockPin(pin: String, autoLockSeconds: Int) {
        viewModelScope.launch {
            credentialStore.saveAppPin(pin).onSuccess {
                updateSettings { it.copy(pinLockEnabled = true, autoLockSeconds = autoLockSeconds) }
                val policy = credentialStore.loadPinLockStatus(enabled = true, autoLockSeconds = autoLockSeconds)
                _uiState.update { it.copy(appLockPolicy = policy, pinLockError = null) }
                showMessage("App Lock PIN configured (auto-lock ${autoLockSeconds}s)")
            }.onFailure { err ->
                showMessage("PIN setup failed: ${err.message}", isError = true)
            }
        }
    }

    fun disableAppLockPin() {
        viewModelScope.launch {
            credentialStore.clearAppPin()
            updateSettings { it.copy(pinLockEnabled = false) }
            _uiState.update {
                it.copy(
                    appLockPolicy = AppLockPolicyConfig(enabled = false, autoLockSeconds = settings.value.autoLockSeconds),
                    isAppLocked = false,
                    pinLockError = null
                )
            }
            showMessage("App Lock PIN disabled and cleared")
        }
    }

    fun lockAppNow() {
        if (credentialStore.hasAppPin() && settings.value.pinLockEnabled) {
            _uiState.update { it.copy(isAppLocked = true, pinLockError = null) }
        }
    }

    fun attemptPinUnlock(pin: String) {
        viewModelScope.launch {
            val res = credentialStore.attemptUnlockWithPin(pin)
            val updatedPolicy = credentialStore.loadPinLockStatus(
                enabled = settings.value.pinLockEnabled,
                autoLockSeconds = settings.value.autoLockSeconds
            )
            _uiState.update {
                it.copy(
                    appLockPolicy = updatedPolicy,
                    isAppLocked = !res.unlocked,
                    pinLockError = if (res.unlocked) null else res.message
                )
            }
        }
    }

    fun onAppBackgrounded() {
        lastBackgroundTimestampMs = System.currentTimeMillis()
        viewModelScope.launch { flushPendingEditorSave(null) }
    }

    fun checkAutoLockOnResume() {
        refreshDevicePermissionsStatus()
        val s = settings.value
        if (!s.pinLockEnabled || !credentialStore.hasAppPin()) return
        val timeoutSec = s.autoLockSeconds
        if (timeoutSec == 0 || (lastBackgroundTimestampMs > 0L && System.currentTimeMillis() - lastBackgroundTimestampMs >= timeoutSec * 1000L)) {
            _uiState.update { it.copy(isAppLocked = true, pinLockError = null) }
        }
        lastBackgroundTimestampMs = 0L
    }

    @Volatile
    private var awaitingInstallSettingsFile: File? = null

    fun refreshDevicePermissionsStatus() {
        val notifGranted = notificationManager.hasNotificationPermission()
        val installGranted = apkRepo.canRequestPackageInstalls()
        val app = getApplication<Application>()
        val persisted = runCatching {
            app.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission || it.isWritePermission }
                .map { it.uri }
        }.getOrDefault(emptyList())
        val primaryWritable = runCatching {
            app.contentResolver.persistedUriPermissions
                .firstOrNull { it.isWritePermission }
                ?.uri
        }.getOrNull() ?: persisted.firstOrNull()
        val label = primaryWritable?.let { apkRepo.formatSafTreeLabel(it) }
        _uiState.update {
            it.copy(
                isNotificationPermissionGranted = notifGranted,
                isInstallPermissionGranted = installGranted,
                persistedFolderUris = persisted.map { u -> u.toString() },
                activeDownloadFolderLabel = label
            )
        }
    }

    fun requestApkInstall(activityContext: android.content.Context, file: File) {
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            showMessage("APK file not found or empty: ${file.name}", isError = true)
            return
        }
        if (apkRepo.canRequestPackageInstalls()) {
            apkRepo.launchApkInstaller(activityContext, file).onFailure { err ->
                showMessage("System installer failed: ${err.message}", isError = true)
            }
        } else {
            _uiState.update { it.copy(pendingInstallPromptFile = file) }
        }
    }

    fun markAwaitingInstallPermissionFromSettings() {
        awaitingInstallSettingsFile = _uiState.value.pendingInstallPromptFile
        _uiState.update { it.copy(pendingInstallPromptFile = null) }
    }

    fun dismissInstallPermissionPrompt() {
        awaitingInstallSettingsFile = null
        _uiState.update { it.copy(pendingInstallPromptFile = null) }
    }

    fun onUnknownAppSourcesSettingsReturned(activityContext: android.content.Context) {
        refreshDevicePermissionsStatus()
        val queued = awaitingInstallSettingsFile
        if (queued != null && apkRepo.canRequestPackageInstalls()) {
            awaitingInstallSettingsFile = null
            apkRepo.launchApkInstaller(activityContext, queued).onFailure { err ->
                showMessage("System installer failed: ${err.message}", isError = true)
            }
        } else if (queued != null) {
            awaitingInstallSettingsFile = null
            showMessage("Enable 'Allow from this source' in Settings to install built APKs", isError = true)
        }
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        refreshDevicePermissionsStatus()
        if (granted) {
            showMessage("Notification alerts enabled", title = "Notifications Ready")
        } else {
            showMessage("Notifications denied — enable anytime in Settings > Permissions", isError = true)
        }
    }

    fun onFolderPermissionGranted(uri: Uri?) {
        if (uri == null) return
        val app = getApplication<Application>()
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { app.contentResolver.takePersistableUriPermission(uri, flags) }
            .onSuccess {
                refreshDevicePermissionsStatus()
                val label = apkRepo.formatSafTreeLabel(uri)
                showMessage("Granted persistent folder access: $label", title = "Folder Permission Granted")
                if (settings.value.notifyStorageAlerts) {
                    notificationManager.postTaskNotification(
                        id = 5001,
                        title = "Device Folder Connected",
                        message = "Built APKs & AABs can now save directly to $label.",
                        deepLinkRoute = "settings"
                    )
                }
            }
            .onFailure { err ->
                showMessage("Folder access failed: ${err.message}", isError = true)
            }
    }

    fun revokeFolderPermission(uriString: String) {
        val app = getApplication<Application>()
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(uriString), flags)
        }
        refreshDevicePermissionsStatus()
        showMessage("Folder permission revoked")
    }

    fun dismissPermissionsSetupPrompt() {
        updateSettings { it.copy(permissionsSetupDismissed = true) }
    }

    fun resetPermissionsSetupPrompt() {
        updateSettings { it.copy(permissionsSetupDismissed = false) }
    }

    // --- Backup & Revision ---
    fun createBackupSnapshot(project: ProjectMetadata, label: String, password: String?) {
        viewModelScope.launch {
            showTopBanner("Backup Started", "Creating snapshot for ${project.name}...", isProgress = true)
            if (settings.value.notifyBackupAlerts) {
                notificationManager.postProgressNotification(
                    id = 4001,
                    title = "Creating Backup",
                    message = "Snapshotting ${project.name}...",
                    deepLinkRoute = "backup"
                )
            }
            _uiState.update { it.copy(isBackupBusy = true) }
            backupRepo.createSnapshot(project, label, password).onSuccess { snap ->
                val list = backupRepo.loadSnapshots()
                val breakdown = envHealthEngine.computeStorageBreakdown()
                _uiState.update {
                    it.copy(
                        backups = list,
                        isBackupBusy = false,
                        storageUsageBytes = breakdown.projectsBytes,
                        storageBreakdown = breakdown
                    )
                }
                val msg = "Created snapshot '${snap.name}'"
                showMessage(msg, title = "Backup Complete")
                if (settings.value.notifyBackupAlerts) {
                    notificationManager.postTaskNotification(4001, "Backup Complete", msg, "backup")
                }
            }.onFailure {
                _uiState.update { it.copy(isBackupBusy = false) }
                showMessage("Backup failed: ${it.message}", isError = true, title = "Backup Failed")
                if (settings.value.notifyBackupAlerts) {
                    notificationManager.postTaskNotification(4001, "Backup Failed", it.message ?: "Snapshot failed", "backup")
                }
            }
        }
    }

    fun verifyBackup(snapshot: BackupSnapshot) {
        viewModelScope.launch {
            val (_, msg) = backupRepo.verifyIntegrity(snapshot)
            _uiState.update { it.copy(backupIntegrityMessage = msg) }
            showMessage(msg)
        }
    }

    fun previewBackupDiff(snapshot: BackupSnapshot, project: ProjectMetadata, password: String?) {
        viewModelScope.launch {
            backupRepo.inspectDiffAgainstCurrent(snapshot, project, password).onSuccess { diff ->
                _uiState.update { it.copy(backupDiffPreview = diff) }
            }.onFailure {
                showMessage("Diff failed: ${it.message}", isError = true)
            }
        }
    }

    fun previewBackupBundle(snapshot: BackupSnapshot, password: String?) {
        viewModelScope.launch {
            backupRepo.inspectBundleSummary(snapshot, password).onSuccess { summary ->
                _uiState.update { it.copy(backupDiffPreview = summary) }
            }.onFailure {
                showMessage("Bundle inspect failed: ${it.message}", isError = true)
            }
        }
    }

    fun restoreBackup(snapshot: BackupSnapshot, project: ProjectMetadata, password: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBackupBusy = true) }
            backupRepo.restoreSnapshot(snapshot, project, password).onSuccess { count ->
                val list = backupRepo.loadSnapshots()
                refreshProjectsOnly()
                reloadLiveTabsForProject(project)
                _uiState.update { it.copy(backups = list, isBackupBusy = false, backupDiffPreview = null) }
                showMessage("Restored $count files (pre-rollback backup saved)")
            }.onFailure {
                _uiState.update { it.copy(isBackupBusy = false) }
                showMessage("Restore failed: ${it.message}", isError = true)
            }
        }
    }

    fun restoreBackupAsNewProject(snapshot: BackupSnapshot, password: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBackupBusy = true) }
            backupRepo.restoreSnapshotAsNewProject(snapshot, password, workspaceRepo).onSuccess { (meta, count) ->
                refreshProjectsOnly()
                selectBuildProject(meta.id)
                _uiState.update { it.copy(isBackupBusy = false, backupDiffPreview = null) }
                showMessage("Restored '${meta.name}' ($count files) as new workspace")
            }.onFailure {
                _uiState.update { it.copy(isBackupBusy = false) }
                showMessage("Restore failed: ${it.message}", isError = true)
            }
        }
    }

    fun restoreBackupBundle(snapshot: BackupSnapshot, password: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBackupBusy = true) }
            backupRepo.restoreStudioBundle(snapshot, password, workspaceRepo).onSuccess { (projCount, fileCount) ->
                refreshProjectsOnly()
                _uiState.update { it.copy(isBackupBusy = false, backupDiffPreview = null) }
                showMessage("Restored $projCount project(s) ($fileCount files) from Studio bundle")
            }.onFailure {
                _uiState.update { it.copy(isBackupBusy = false) }
                showMessage("Bundle restore failed: ${it.message}", isError = true)
            }
        }
    }

    fun deleteBackup(snapshot: BackupSnapshot) {
        viewModelScope.launch {
            backupRepo.deleteSnapshot(snapshot)
            val breakdown = envHealthEngine.computeStorageBreakdown()
            _uiState.update {
                it.copy(
                    backups = backupRepo.loadSnapshots(),
                    storageUsageBytes = breakdown.projectsBytes,
                    storageBreakdown = breakdown
                )
            }
            showMessage("Snapshot deleted")
        }
    }

    // --- Asset Studio (#26), QA Suite (#42), Code Map (#10/#11/#13), Storage Cleanup (#36), DB Backup (#43) ---
    fun resizeAndSaveAsset(
        uri: Uri,
        project: ProjectMetadata,
        outputName: String,
        targetSize: Int,
        quality: Int,
        format: AssetStudioEngine.AssetOutputFormat
    ) {
        viewModelScope.launch {
            assetStudioEngine.resizeAndSaveAsset(uri, project, outputName, targetSize, quality, format)
                .onSuccess { file ->
                    refreshProjectsOnly()
                    showMessage("Saved asset ${file.name}")
                }
                .onFailure { showMessage("Asset failed: ${it.message}", isError = true) }
        }
    }

    fun generateCodedAsset(project: ProjectMetadata, label: String, bgArgb: Int, accentArgb: Int, sizePx: Int) {
        viewModelScope.launch {
            assetStudioEngine.generateCodedBrandAsset(project, label, bgArgb, accentArgb, sizePx)
                .onSuccess { file ->
                    refreshProjectsOnly()
                    showMessage("Generated ${file.name}")
                }
                .onFailure { showMessage("Generation failed: ${it.message}", isError = true) }
        }
    }

    fun runQaSuite() {
        viewModelScope.launch {
            val st = _uiState.value
            val results = testQaEngine.runFullSuite(
                projects = st.projects,
                settings = settings.value,
                db = db,
                buildHistory = st.buildHistory,
                signingKeys = st.signingKeys,
                selectedProjectId = st.selectedBuildProjectId ?: st.liveProjectId
            )
            _uiState.update {
                it.copy(
                    qaResults = results,
                    envHealth = envHealthEngine.inspectHealth(),
                    storageBreakdown = envHealthEngine.computeStorageBreakdown(),
                    incrementalCacheCount = dao.countCacheEntries()
                )
            }
        }
    }

    fun scanProjectCodeMap(project: ProjectMetadata) {
        viewModelScope.launch {
            val report = codeMapEngine.scanProject(project)
            _uiState.update { it.copy(codeMapReport = report) }
        }
    }

    fun toggleProjectPermission(project: ProjectMetadata, permission: String, add: Boolean) {
        viewModelScope.launch {
            codeMapEngine.toggleProjectPermission(project, permission, add)
                .onSuccess {
                    scanProjectCodeMap(project)
                    showMessage(if (add) "Added $permission" else "Removed $permission")
                }
                .onFailure { err ->
                    showMessage("Permission update failed: ${err.message}", isError = true)
                }
        }
    }

    fun cleanSafeCaches() {
        viewModelScope.launch {
            val freed = envHealthEngine.cleanSafeCaches()
            val breakdown = envHealthEngine.computeStorageBreakdown()
            _uiState.update {
                it.copy(
                    storageUsageBytes = breakdown.projectsBytes,
                    storageBreakdown = breakdown
                )
            }
            showMessage("Cleaned ${freed / 1024} KB temporary cache", title = "Cache Cleaned")
        }
    }

    fun backupRoomDatabase() {
        viewModelScope.launch {
            dbIntegrity.backupDatabaseFile()
                .onSuccess { file ->
                    runQaSuite()
                    showMessage("Database backed up (${file.name})")
                }
                .onFailure { err ->
                    showMessage("Database backup failed: ${err.message}", isError = true)
                }
        }
    }

    private suspend fun reloadLiveTabsForProject(project: ProjectMetadata) {
        val refreshedFiles = withContext(Dispatchers.IO) { workspaceRepo.listAllEditableFiles(project) }
        val reloadedTabText = withContext(Dispatchers.IO) {
            _uiState.value.openTabs
                .filter { it.projectId == project.id && File(it.absolutePath).isFile }
                .associate { it.absolutePath to workspaceRepo.readFileText(it.absolutePath) }
        }
        _uiState.update { st ->
            val updatedTabs = st.openTabs.mapNotNull { tab ->
                if (tab.projectId != project.id) tab
                else {
                    val fresh = reloadedTabText[tab.absolutePath] ?: return@mapNotNull null
                    tab.copy(content = fresh, savedContent = fresh)
                }
            }
            val nextActive = if (st.activeTabPath != null && updatedTabs.none { it.absolutePath == st.activeTabPath }) {
                updatedTabs.lastOrNull()?.absolutePath
            } else st.activeTabPath
            st.copy(
                openTabs = updatedTabs,
                activeTabPath = nextActive,
                liveProjectFiles = if (st.liveProjectId == project.id) refreshedFiles else st.liveProjectFiles,
                previewRevision = st.previewRevision + 1
            )
        }
    }

    // --- Part 5: My Applications, Full Workspace+Settings Bundle, Asset Audit & ZIP Explorer ---
    fun upgradeApplicationVersion(
        projectId: String,
        appName: String,
        packageId: String,
        versionName: String,
        versionCode: Int
    ) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                MyApplicationsEngine.updateProjectVersionSpec(proj, appName, packageId, versionName, versionCode)
            }.onSuccess {
                _uiState.update { st ->
                    st.copy(
                        selectedBuildProjectId = proj.id,
                        buildConfigSpec = st.buildConfigSpec.copy(
                            appName = appName,
                            packageId = packageId,
                            versionName = versionName,
                            versionCode = versionCode
                        )
                    )
                }
                refreshProjectsOnly()
                showMessage("Updated $appName to v$versionName ($versionCode)")
            }.onFailure { err ->
                showMessage("Version update failed: ${err.message}", isError = true)
            }
        }
    }

    fun prepareAppRebuild(app: MyApplicationRecord) {
        val proj = app.sourceProjectId?.let { id -> _uiState.value.projects.firstOrNull { it.id == id } } ?: return
        _uiState.update { st ->
            st.copy(
                selectedBuildProjectId = proj.id,
                selectedBuildMode = BuildMode.MANUAL,
                buildConfigSpec = st.buildConfigSpec.copy(
                    appName = app.appName,
                    packageId = app.packageId,
                    versionName = app.versionName,
                    versionCode = app.versionCode + 1,
                    signingAlias = app.signingAlias
                )
            )
        }
        refreshBuildDiagnostics(proj.id)
    }

    fun createFullWorkspaceAndSettingsBackup(label: String, password: String?) {
        viewModelScope.launch {
            showTopBanner("Studio Backup Started", "Archiving projects & settings...", isProgress = true)
            if (settings.value.notifyBackupAlerts) {
                notificationManager.postProgressNotification(
                    id = 4002,
                    title = "Creating Studio Backup",
                    message = "Archiving all projects and settings...",
                    deepLinkRoute = "backup"
                )
            }
            _uiState.update { it.copy(isBackupBusy = true) }
            val json = SettingsDataStore.exportSanitizedSettingsJson(settings.value)
            backupRepo.createStudioBundleSnapshot(_uiState.value.projects, json, label, password).onSuccess { snap ->
                val list = backupRepo.loadSnapshots()
                val breakdown = envHealthEngine.computeStorageBreakdown()
                _uiState.update {
                    it.copy(
                        backups = list,
                        isBackupBusy = false,
                        storageUsageBytes = breakdown.projectsBytes,
                        storageBreakdown = breakdown
                    )
                }
                val msg = "Created bundle '${snap.name}'"
                showMessage(msg, title = "Backup Complete")
                if (settings.value.notifyBackupAlerts) {
                    notificationManager.postTaskNotification(4002, "Studio Backup Complete", msg, "backup")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBackupBusy = false) }
                showMessage("Studio bundle failed: ${err.message}", isError = true, title = "Backup Failed")
                if (settings.value.notifyBackupAlerts) {
                    notificationManager.postTaskNotification(4002, "Studio Backup Failed", err.message ?: "Bundle failed", "backup")
                }
            }
        }
    }

    fun scanAssetResources(project: ProjectMetadata) {
        viewModelScope.launch {
            val items = assetStudioEngine.scanProjectResources(project)
            _uiState.update { it.copy(resourceAuditItems = items) }
            showMessage("Asset scan complete: ${items.size} finding(s) in '${project.name}'")
        }
    }

    fun deleteAuditedAsset(project: ProjectMetadata, item: ResourceAuditItem) {
        viewModelScope.launch {
            val deleted = runCatching { assetStudioEngine.deleteProjectAsset(project, item.absolutePath) }.getOrDefault(false)
            if (deleted) {
                refreshProjectsOnly()
                scanAssetResources(project)
                showMessage("Deleted '${item.relativePath}'")
            } else {
                showMessage("Unable to delete '${item.relativePath}'", isError = true)
            }
        }
    }

    fun inspectUtilityZipUri(uri: Uri, onResult: (Result<ZipInspectSummary>) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Cannot open selected ZIP URI.")
                    stream.use { UtilityToolsEngine.inspectZipStream(it).getOrThrow() }
                }
            }
            onResult(res)
        }
    }

    fun exportUtilityOutputToUri(destUri: Uri, content: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Cannot write to destination file.")
                }
            }
            res.onSuccess { showMessage("Exported output file") }
                .onFailure { showMessage("Export failed: ${it.message}", isError = true) }
        }
    }

    private suspend fun refreshProjectsOnly() {
        val projects = workspaceRepo.loadProjects()
        val breakdown = envHealthEngine.computeStorageBreakdown()
        _uiState.update {
            it.copy(
                projects = projects,
                myApplications = MyApplicationsEngine.deriveApplications(projects, it.buildHistory, it.signingKeys, it.downloadedArtifacts),
                storageUsageBytes = breakdown.projectsBytes,
                storageBreakdown = breakdown
            )
        }
        tkGit.refreshEnvironment(projects)
    }

    private fun sortNodes(nodes: List<WorkspaceNode>, mode: ExplorerSortMode): List<WorkspaceNode> {
        val dirs = nodes.filter { it.isDirectory }
        val files = nodes.filterNot { it.isDirectory }
        val sortedDirs = dirs.sortedBy { it.name.lowercase() }
        val sortedFiles = when (mode) {
            ExplorerSortMode.NAME_ASC -> files.sortedBy { it.name.lowercase() }
            ExplorerSortMode.SIZE_DESC -> files.sortedByDescending { it.sizeBytes }
            ExplorerSortMode.MODIFIED_DESC -> files.sortedByDescending { it.lastModified }
            ExplorerSortMode.TYPE -> files.sortedBy { it.extension }
        }
        return sortedDirs + sortedFiles
    }
}
