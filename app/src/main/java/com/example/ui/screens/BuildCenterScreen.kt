package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ApkToolRepository
import com.example.data.ManualBuildValidator
import com.example.data.tr
import com.example.model.AppSettingsState
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.BuildRecord
import com.example.model.BuildReportFormat
import com.example.model.CiArtifactInfo
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.ui.components.BuildDiagnosticsCard
import com.example.ui.components.CircuitBuildLoader
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GitHubCloudBuildCard
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioIconButton
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSearchablePickerSheet
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.TaskLoadingCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File

private val MANUAL_BUILD_PROFILES = listOf(
    BuildProfile.DEBUG,
    BuildProfile.RELEASE,
    BuildProfile.FAST,
    BuildProfile.LOW_RAM,
    BuildProfile.CLEAN
)

@Composable
fun BuildCenterScreen(
    state: StudioUiState,
    apkRepo: ApkToolRepository,
    onSelectProject: (String) -> Unit,
    onSelectMode: (BuildMode) -> Unit,
    onSelectProfile: (BuildProfile) -> Unit,
    onUpdateConfig: (BuildConfigSpec) -> Unit,
    onPickCustomIconUri: (Uri) -> Unit = {},
    onApplyAutoConfig: () -> Unit,
    onApplyNativeSafeRepair: (String) -> Unit,
    onSetupAndroidCiWorkflow: (String) -> Unit,
    onRefreshPreflight: () -> Unit,
    onStartBuild: (signingPassword: String) -> Unit,
    onCancelBuild: () -> Unit,
    onExportReport: (BuildRecord, BuildReportFormat) -> Unit,
    onSaveArtifactToUri: (File, Uri) -> Unit,
    onDownloadArtifactToDownloads: (File, () -> Unit) -> Unit,
    onInspectApkFile: (File) -> Unit,
    onOpenToolchain: () -> Unit,
    onInstallApk: ((File) -> Unit)? = null,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    settings: AppSettingsState = AppSettingsState(),
    onAutoSetupBuildFiles: (ProjectMetadata) -> Unit = {},
    onPushAndBuildOnGitHub: (ProjectMetadata) -> Unit = {},
    onOpenGitHubHub: (String) -> Unit = onSetupAndroidCiWorkflow,
    onRefreshGitHubRemote: () -> Unit = {},
    onFetchCiRunLogs: (Long) -> Unit = {},
    onDownloadCiArtifact: (CiArtifactInfo) -> Unit = {},
    onResetManualConfig: () -> Unit = {},
    onOpenBuildSystemHub: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    BackHandler { onBack() }

    // Keep Build Center strictly in Manual Build mode (no legacy AUTO mode clutter).
    LaunchedEffect(Unit) {
        if (state.selectedBuildMode != BuildMode.MANUAL) {
            onSelectMode(BuildMode.MANUAL)
        }
        if (state.selectedBuildProfile !in MANUAL_BUILD_PROFILES) {
            onSelectProfile(BuildProfile.DEBUG)
        }
    }

    var activeTab by remember { mutableIntStateOf(0) } // 0=Configure, 1=Preflight & Run, 2=Output
    var wasBuilding by remember { mutableStateOf(state.isBuilding) }
    LaunchedEffect(state.isBuilding) {
        if (state.isBuilding && !wasBuilding) {
            activeTab = 1
        } else if (!state.isBuilding && wasBuilding && state.completedBuildRecord?.success == true) {
            activeTab = 2
        }
        wasBuilding = state.isBuilding
    }

    var pendingSaveFile by remember { mutableStateOf<File?>(null) }
    val pickCustomIconLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickCustomIconUri(uri) }
    val saveApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { destUri ->
        val src = pendingSaveFile
        pendingSaveFile = null
        if (destUri != null && src != null) onSaveArtifactToUri(src, destUri)
    }
    val saveZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { destUri ->
        val src = pendingSaveFile
        pendingSaveFile = null
        if (destUri != null && src != null) onSaveArtifactToUri(src, destUri)
    }

    LaunchedEffect(state.selectedBuildProjectId) {
        onRefreshPreflight()
    }

    val selectedProj = state.projects.firstOrNull { it.id == state.selectedBuildProjectId }
    val activeProjects = remember(state.projects) { state.projects.filterNot { it.isArchived } }
    val cfg = state.buildConfigSpec
    val activeProfile = state.selectedBuildProfile.takeIf { it in MANUAL_BUILD_PROFILES } ?: BuildProfile.DEBUG

    var showWebWrapperDialog by remember { mutableStateOf(false) }
    var showNativeCompatDialog by remember { mutableStateOf(false) }
    var reportDialogRecord by remember { mutableStateOf<BuildRecord?>(null) }
    var showPasswordUnlockDialog by remember { mutableStateOf(false) }
    var showAllSteps by remember { mutableStateOf(false) }
    var showProjectPicker by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf("ALL") }
    var logSearch by remember { mutableStateOf("") }

    val manualValidation = remember(cfg, activeProfile, state.signingKeys) {
        ManualBuildValidator.validate(cfg, activeProfile, state.signingKeys)
    }
    val outputPreview = remember(cfg, selectedProj?.name) {
        ManualBuildValidator.previewOutputFiles(cfg, selectedProj?.name ?: "tk_app")
    }
    val isNativeProject = selectedProj != null && (
        selectedProj.type == ProjectType.JAVA_ANDROID ||
            selectedProj.type == ProjectType.ANDROID_KOTLIN ||
            state.nativeCompatReport?.hasGradleFiles == true
        )

    fun triggerBuildFlow() {
        if (!manualValidation.isValid) {
            activeTab = 0
            onShowMessage("Fix Manual Build error: ${manualValidation.errorSummary}")
            return
        }
        if (cfg.signingAlias.isNotBlank()) {
            showPasswordUnlockDialog = true
        } else {
            activeTab = 1
            onStartBuild("")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("build_center_screen")
    ) {
        // Clean Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                StudioIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack
                )
                Column {
                    Text(
                        text = tr("Manual Build"),
                        style = MaterialTheme.typography.headlineSmall,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tr("Validated Config • Real Offline & CI"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StudioIconButton(
                    icon = Icons.Rounded.Hub,
                    contentDescription = "Open 20-Engine Build Hub",
                    tint = p.cyan,
                    onClick = onOpenBuildSystemHub,
                    modifier = Modifier.testTag("open_build_system_hub_card")
                )
                StudioIconButton(
                    icon = Icons.Rounded.Build,
                    contentDescription = "Open Toolchain",
                    onClick = onOpenToolchain
                )
            }
        }

        if (state.projects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                EmptyStateView(
                    title = tr("No Projects Found"),
                    description = tr("Create or import a project first to configure Manual Build.")
                )
            }
            return@Column
        }

        // Single Sleek Target Project Selector Card
        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
            GlassCard(
                glowAccent = p.cyan,
                onClick = { showProjectPicker = true },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.testTag("build_center_project_picker_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = p.cyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedProj?.name ?: tr("Select Project"),
                                style = MaterialTheme.typography.titleSmall,
                                color = p.text,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = selectedProj?.let {
                                    "${it.packageId.ifBlank { "No package ID" }} • ${it.type.label}"
                                } ?: tr("Tap to choose target project"),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        selectedProj?.let {
                            StatusPill(it.type.badge, if (isNativeProject) p.warning else p.success)
                        }
                        if (activeProjects.size > 1) {
                            Icon(
                                Icons.Rounded.UnfoldMore,
                                contentDescription = "Switch project",
                                tint = p.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Crisp 3-Tab Segmented Bar
        val tabItems = listOf(
            if (manualValidation.isValid) "Configure" else "Configure (${manualValidation.fieldErrors.size}!)",
            if (state.isBuilding) "Run • Live" else "Preflight & Run",
            "Output (${state.buildHistory.size})"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabItems.forEachIndexed { idx, label ->
                SoftChip(
                    label = label,
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    modifier = Modifier.testTag(
                        when (idx) {
                            0 -> "manual_tab_configure"
                            1 -> "manual_tab_preflight"
                            else -> "manual_tab_output"
                        }
                    )
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Main Scrollable Tab Body
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("build_center_lazy_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (activeTab) {
                0 -> {
                    // Output Format Card
                    item {
                        GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(14.dp)) {
                            Text(tr("Output Format"), style = MaterialTheme.typography.titleSmall, color = p.text, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BuildOutputFormat.entries.forEach { fmt ->
                                    SoftChip(
                                        label = fmt.extLabel,
                                        selected = cfg.outputFormat == fmt,
                                        onClick = { onUpdateConfig(cfg.copy(outputFormat = fmt)) },
                                        modifier = Modifier.testTag("build_format_${fmt.name.lowercase()}")
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr(
                                    when (cfg.outputFormat) {
                                        BuildOutputFormat.APK -> "Signed installable Android .apk package"
                                        BuildOutputFormat.AAB -> "Signed Android App Bundle (.aab) for Play distribution"
                                        BuildOutputFormat.APK_AND_AAB -> "Builds signed .apk + signed .aab together"
                                        BuildOutputFormat.DEX_ZIP -> "Offline classes.dex + binary AXML + resources.arsc ZIP"
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary
                            )
                        }
                    }

                    // Clean 5-Profile Selector (No duplicate Debug/Release/Clean inside ManualBuildPanel!)
                    item {
                        GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Build Profile"), style = MaterialTheme.typography.titleSmall, color = p.text, fontWeight = FontWeight.SemiBold)
                                StatusPill(
                                    text = "${activeProfile.workers}w • ${if (activeProfile.cleanCacheFirst) "Clean" else "Cached"}",
                                    color = p.cyan
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MANUAL_BUILD_PROFILES.forEach { prof ->
                                    SoftChip(
                                        label = prof.label,
                                        selected = activeProfile == prof,
                                        onClick = { onSelectProfile(prof) },
                                        modifier = Modifier.testTag(
                                            when (prof) {
                                                BuildProfile.DEBUG -> "manual_variant_debug"
                                                BuildProfile.RELEASE -> "manual_variant_release"
                                                else -> "manual_profile_${prof.name.lowercase()}"
                                            }
                                        )
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr(activeProfile.description),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary
                            )
                        }
                    }

                    // Sectioned Manual Build Configuration
                    item {
                        ManualBuildPanel(
                            selectedProject = selectedProj,
                            profile = activeProfile,
                            cfg = cfg,
                            signingKeys = state.signingKeys,
                            validation = manualValidation,
                            onUpdateConfig = onUpdateConfig,
                            onResetDefaults = onResetManualConfig,
                            onPickCustomIcon = { req -> pickCustomIconLauncher.launch(req) },
                            onOpenPreflightTab = { activeTab = 1 }
                        )
                    }
                }

                1 -> {
                    // Web-to-APK Compiler Ready OR Native GitHub CI Card
                    state.webWrapperPreview?.let { wp ->
                        item {
                            GlassCard(
                                onClick = { showWebWrapperDialog = true },
                                glowAccent = p.success,
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Code, contentDescription = null, tint = p.success)
                                        Column {
                                            Text(tr("Web-to-APK Compiler Ready"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                            Text(
                                                tr("${wp.assetRefs.size} assets • ${wp.missingAssets.size} missing • Real DEX+ARSC"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = p.textSecondary
                                            )
                                        }
                                    }
                                    StatusPill("Inspect", p.cyan)
                                }
                            }
                        }
                    }

                    if (isNativeProject) {
                        item {
                            GitHubCloudBuildCard(
                                project = selectedProj,
                                state = state,
                                settings = settings,
                                onAutoSetupBuildFiles = onAutoSetupBuildFiles,
                                onPushAndBuildOnGitHub = onPushAndBuildOnGitHub,
                                onOpenGitHubHub = onOpenGitHubHub,
                                onRefreshRemote = onRefreshGitHubRemote,
                                onFetchRunLogs = onFetchCiRunLogs,
                                onDownloadArtifact = onDownloadCiArtifact,
                                onInstallApk = onInstallApk,
                                onDownloadLocalArtifact = { file ->
                                    onDownloadArtifactToDownloads(file) {
                                        pendingSaveFile = file
                                        if (file.extension.equals("apk", ignoreCase = true)) {
                                            saveApkLauncher.launch(file.name)
                                        } else {
                                            saveZipLauncher.launch(file.name)
                                        }
                                    }
                                },
                                onInspectApk = onInspectApkFile
                            )
                        }
                    }

                    state.nativeCompatReport?.let { rep ->
                        item {
                            val needsCiForRealApk = rep.hasGradleFiles || !rep.isLocallyCompilable || rep.issues.any { it.severity == "BLOCKING" }
                            val cardAccent = if (needsCiForRealApk) p.warning else p.success
                            GlassCard(
                                onClick = { showNativeCompatDialog = true },
                                glowAccent = cardAccent,
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = cardAccent)
                                        Column {
                                            Text(tr("Native Android Toolchain Check"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                            Text(
                                                tr("${rep.issues.size} diagnostic(s) • kotlinc/javac/Gradle runs via GitHub Actions CI"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = p.textSecondary
                                            )
                                        }
                                    }
                                    StatusPill(if (needsCiForRealApk) "CI Required" else "Ready", cardAccent)
                                }
                                if (needsCiForRealApk && selectedProj != null) {
                                    Spacer(Modifier.height(10.dp))
                                    StudioSecondaryButton(
                                        text = tr("Setup / Repair Gradle & CI Workflow"),
                                        icon = Icons.Rounded.CloudUpload,
                                        onClick = { onSetupAndroidCiWorkflow(selectedProj.id) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    // Unified Build Diagnostics
                    state.buildDiagnosticsReport?.let { diagRep ->
                        item {
                            BuildDiagnosticsCard(
                                report = diagRep,
                                testTagName = "build_center_diagnostics_card"
                            )
                        }
                    }

                    // Preflight Checklist
                    item {
                        GlassCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Preflight Checklist"), style = MaterialTheme.typography.titleSmall, color = p.text, fontWeight = FontWeight.SemiBold)
                                StudioIconButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh preflight",
                                    onClick = onRefreshPreflight
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            state.preflightChecks.forEach { (label, ok) ->
                                Row(
                                    modifier = Modifier.padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = if (ok) p.success else p.warning,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(tr(label), style = MaterialTheme.typography.bodySmall, color = p.text)
                                }
                            }
                        }
                    }

                    // 18-Step Pipeline Progress & Redacted Build Logs
                    item {
                        GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("18-Step Pipeline Circuit"), style = MaterialTheme.typography.titleSmall, color = p.text, fontWeight = FontWeight.SemiBold)
                                StatusPill(
                                    text = state.activeBuildStage.label,
                                    color = if (state.isBuilding) p.cyan else p.primary
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (state.lastCacheHitSummary.isNotBlank()) {
                                    "${state.lastCacheHitSummary} • ${state.incrementalCacheCount} cached"
                                } else {
                                    tr("SHA-256 Cache: ${state.incrementalCacheCount} entries indexed")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary
                            )
                            Spacer(Modifier.height(8.dp))
                            CircuitBuildLoader(activeStage = state.activeBuildStage, isRunning = state.isBuilding)

                            if (state.isBuilding) {
                                Spacer(Modifier.height(10.dp))
                                TaskLoadingCard(
                                    stageLabel = state.activeBuildStage.label,
                                    detailText = state.activeBuildStatusText,
                                    progressFraction = state.activeBuildProgress,
                                    onCancel = onCancelBuild
                                )
                            }

                            if (state.activeBuildSteps.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(tr("Step Timeline (${state.activeBuildSteps.size}/18)"), style = MaterialTheme.typography.labelLarge, color = p.cyan)
                                    SoftChip(
                                        label = if (showAllSteps) "Recent" else "All",
                                        selected = showAllSteps,
                                        onClick = { showAllSteps = !showAllSteps }
                                    )
                                }
                                val shownSteps = if (showAllSteps) state.activeBuildSteps else state.activeBuildSteps.takeLast(6)
                                shownSteps.forEach { st ->
                                    val col = when (st.status) {
                                        "PASS" -> p.success
                                        "WARN" -> p.warning
                                        "FAIL" -> p.error
                                        "RUNNING" -> p.cyan
                                        else -> p.textSecondary
                                    }
                                    Text(
                                        "[${st.stepNumber.toString().padStart(2, '0')}] ${st.status} • ${st.title} (${st.durationMs}ms)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = col
                                    )
                                }
                            }

                            if (state.activeBuildLogs.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(tr("Build Log (${state.activeBuildLogs.size})"), style = MaterialTheme.typography.labelLarge, color = p.cyan)
                                    StudioIconButton(
                                        icon = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy build log",
                                        onClick = {
                                            clipboard.setText(AnnotatedString(state.activeBuildLogs.joinToString("\n")))
                                            onShowMessage("Copied redacted build logs")
                                        }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("ALL", "WARN", "FAILED").forEach { flt ->
                                        SoftChip(flt, logFilter == flt, onClick = { logFilter = flt })
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = logSearch,
                                    onValueChange = { logSearch = it },
                                    label = { Text(tr("Filter logs...")) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                val visibleLogs = state.activeBuildLogs.filter { line ->
                                    val matchesSeverity = when (logFilter) {
                                        "ALL" -> true
                                        "FAILED" -> line.contains("FAIL", ignoreCase = true) || line.contains("ERROR", ignoreCase = true)
                                        else -> line.contains(logFilter, ignoreCase = true)
                                    }
                                    matchesSeverity && (logSearch.isBlank() || line.contains(logSearch, ignoreCase = true))
                                }
                                visibleLogs.takeLast(18).forEach { line ->
                                    Text(line, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.textSecondary)
                                }
                            }
                        }
                    }
                }

                2 -> {
                    val latestBuilt = state.buildHistory.firstOrNull {
                        it.success && it.outputPath != null && (selectedProj == null || it.projectId == selectedProj.id)
                    } ?: state.buildHistory.firstOrNull { it.success && it.outputPath != null }

                    if (latestBuilt != null && latestBuilt.outputPath != null) {
                        val builtFile = File(latestBuilt.outputPath)
                        val secondaryAabFile = latestBuilt.secondaryOutputPath?.let { File(it) }?.takeIf { it.exists() }
                        if (builtFile.exists()) {
                            val isApk = builtFile.extension.equals("apk", ignoreCase = true)
                            val isAab = builtFile.extension.equals("aab", ignoreCase = true)
                            item {
                                GlassCard(glowAccent = p.success, contentPadding = PaddingValues(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.Android, contentDescription = null, tint = p.success)
                                            Column {
                                                Text(
                                                    tr(
                                                        when {
                                                            isApk && secondaryAabFile != null -> "Signed APK + AAB Ready"
                                                            isApk -> "Signed APK Ready"
                                                            isAab -> "Signed App Bundle (.aab) Ready"
                                                            else -> "Verified Output Ready"
                                                        }
                                                    ),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = p.text
                                                )
                                                Text(
                                                    "${builtFile.name} • ${formatBytes(builtFile.length())}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = p.cyan
                                                )
                                                if (secondaryAabFile != null) {
                                                    Text(
                                                        "${tr("Bundle:")} ${secondaryAabFile.name} • ${formatBytes(secondaryAabFile.length())}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = p.primary
                                                    )
                                                }
                                            }
                                        }
                                        StatusPill(
                                            when {
                                                isApk && secondaryAabFile != null -> "APK+AAB"
                                                isApk -> ".APK"
                                                isAab -> ".AAB"
                                                else -> ".ZIP"
                                            },
                                            p.success
                                        )
                                    }
                                    if (state.completedBuildRecord?.id == latestBuilt.id && state.completedBuildSavedPath != null) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = "${tr("Saved:")} ${state.completedBuildSavedPath}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = p.success
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (isApk) {
                                            SoftChip(
                                                label = "Install APK",
                                                selected = true,
                                                icon = Icons.Rounded.InstallMobile,
                                                onClick = {
                                                    if (onInstallApk != null) {
                                                        onInstallApk(builtFile)
                                                    } else {
                                                        apkRepo.launchApkInstaller(context, builtFile).onFailure { err ->
                                                            onShowMessage("System installer failed: ${err.message}")
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.testTag("build_install_apk_button")
                                            )
                                        }
                                        SoftChip(
                                            label = when {
                                                isApk -> "Download APK"
                                                isAab -> "Download AAB"
                                                else -> "Download"
                                            },
                                            selected = true,
                                            icon = Icons.Rounded.Download,
                                            onClick = {
                                                onDownloadArtifactToDownloads(builtFile) {
                                                    pendingSaveFile = builtFile
                                                    if (isApk) saveApkLauncher.launch(builtFile.name) else saveZipLauncher.launch(builtFile.name)
                                                }
                                            },
                                            modifier = Modifier.testTag("build_download_apk_button")
                                        )
                                        if (secondaryAabFile != null) {
                                            SoftChip(
                                                label = "Download AAB",
                                                selected = true,
                                                icon = Icons.Rounded.Download,
                                                onClick = {
                                                    onDownloadArtifactToDownloads(secondaryAabFile) {
                                                        pendingSaveFile = secondaryAabFile
                                                        saveZipLauncher.launch(secondaryAabFile.name)
                                                    }
                                                },
                                                modifier = Modifier.testTag("build_download_aab_button")
                                            )
                                        }
                                        SoftChip(
                                            label = "Save As...",
                                            selected = false,
                                            icon = Icons.Rounded.Download,
                                            onClick = {
                                                pendingSaveFile = builtFile
                                                if (isApk) saveApkLauncher.launch(builtFile.name) else saveZipLauncher.launch(builtFile.name)
                                            },
                                            modifier = Modifier.testTag("build_save_artifact_button")
                                        )
                                        SoftChip(
                                            label = "Share",
                                            selected = false,
                                            icon = Icons.Rounded.Share,
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(Intent.createChooser(apkRepo.createShareApkIntent(builtFile), "Share ${builtFile.name}"))
                                                }.onFailure { err ->
                                                    onShowMessage("Share unavailable: ${err.message}")
                                                }
                                            }
                                        )
                                        if (isApk) {
                                            SoftChip(
                                                label = "Inspect APK",
                                                selected = false,
                                                icon = Icons.Rounded.VerifiedUser,
                                                onClick = { onInspectApkFile(builtFile) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.buildHistory.isEmpty()) {
                        item {
                            EmptyStateView(
                                title = tr("No Builds Yet"),
                                description = tr("Configure your Manual Build settings and tap Build to generate signed artifacts and reports.")
                            )
                        }
                    } else {
                        item {
                            Text(tr("Build History & Reports (${state.buildHistory.size})"), style = MaterialTheme.typography.titleMedium, color = p.text)
                        }
                        items(state.buildHistory, key = { it.id }) { rec ->
                            val recFile = rec.outputPath?.let { File(it) }?.takeIf { it.exists() }
                            val isRecApk = recFile?.extension.equals("apk", ignoreCase = true)
                            GlassCard(
                                onClick = { reportDialogRecord = rec },
                                glowAccent = if (rec.success) p.success else p.error,
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rec.projectName, style = MaterialTheme.typography.titleSmall, color = p.text, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${tr(rec.profile.label)} • ${rec.durationMs}ms",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.textSecondary
                                        )
                                    }
                                    StatusPill(rec.stage.label, if (rec.success) p.success else p.error)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${rec.artifactKind}${recFile?.let { " • ${formatBytes(it.length())}" } ?: ""} • Report #${rec.reportId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.cyan
                                )
                                rec.errorCode?.let { err ->
                                    Text("${tr("Error:")} $err (${rec.failedStage ?: ""})", style = MaterialTheme.typography.labelSmall, color = p.error)
                                }
                                rec.outputSha256?.let { sha ->
                                    Text("SHA-256: ${sha.take(36)}...", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.textSecondary)
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (recFile != null) {
                                        if (isRecApk) {
                                            SoftChip(
                                                label = "Install",
                                                selected = true,
                                                icon = Icons.Rounded.InstallMobile,
                                                onClick = {
                                                    if (onInstallApk != null) {
                                                        onInstallApk(recFile)
                                                    } else {
                                                        apkRepo.launchApkInstaller(context, recFile).onFailure { err ->
                                                            onShowMessage("Installer unavailable: ${err.message}")
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        SoftChip(
                                            label = if (isRecApk) "Download APK" else if (recFile.extension.equals("aab", true)) "Download AAB" else "Download",
                                            selected = !isRecApk,
                                            icon = Icons.Rounded.Download,
                                            onClick = {
                                                onDownloadArtifactToDownloads(recFile) {
                                                    pendingSaveFile = recFile
                                                    if (isRecApk) saveApkLauncher.launch(recFile.name) else saveZipLauncher.launch(recFile.name)
                                                }
                                            }
                                        )
                                        if (isRecApk) {
                                            SoftChip(
                                                label = "Inspect",
                                                selected = false,
                                                icon = Icons.Rounded.VerifiedUser,
                                                onClick = { onInspectApkFile(recFile) }
                                            )
                                        }
                                    }
                                    SoftChip(
                                        label = "Report",
                                        selected = false,
                                        icon = Icons.Rounded.Description,
                                        onClick = { reportDialogRecord = rec }
                                    )
                                    SoftChip(
                                        label = "Rebuild",
                                        selected = false,
                                        icon = Icons.Rounded.Refresh,
                                        onClick = {
                                            onSelectProject(rec.projectId)
                                            if (rec.profile in MANUAL_BUILD_PROFILES) {
                                                onSelectProfile(rec.profile)
                                            }
                                            triggerBuildFlow()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Build Action Bar (Always reachable on Configure & Preflight tabs)
        if (!state.isBuilding && activeTab != 2) {
            val buttonLabel = when (cfg.outputFormat) {
                BuildOutputFormat.APK -> tr("Build Signed APK")
                BuildOutputFormat.AAB -> tr("Build Signed AAB")
                BuildOutputFormat.APK_AND_AAB -> tr("Build APK + AAB")
                BuildOutputFormat.DEX_ZIP -> tr("Build DEX + ZIP")
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (manualValidation.isValid) outputPreview else manualValidation.errorSummary,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = if (manualValidation.isValid) JetBrainsMonoFontFamily else MaterialTheme.typography.labelSmall.fontFamily,
                        color = if (manualValidation.isValid) p.cyan else p.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.size(8.dp))
                    StatusPill(
                        text = if (manualValidation.isValid) activeProfile.label.uppercase() else "${manualValidation.fieldErrors.size} ERR",
                        color = if (manualValidation.isValid) p.success else p.error
                    )
                }
                StudioPrimaryButton(
                    text = buttonLabel,
                    icon = Icons.Rounded.PlayArrow,
                    onClick = { triggerBuildFlow() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("start_build_button")
                )
            }
        }
    }

    if (showWebWrapperDialog) {
        state.webWrapperPreview?.let { prev ->
            WebWrapperPreviewDialog(preview = prev, onDismiss = { showWebWrapperDialog = false })
        }
    }

    if (showNativeCompatDialog) {
        state.nativeCompatReport?.let { rep ->
            NativeCompatDialog(
                report = rep,
                onApplySafeRepair = {
                    showNativeCompatDialog = false
                    selectedProj?.let { onApplyNativeSafeRepair(it.id) }
                },
                onOpenToolchain = {
                    showNativeCompatDialog = false
                    onOpenToolchain()
                },
                onDismiss = { showNativeCompatDialog = false }
            )
        }
    }

    reportDialogRecord?.let { rec ->
        BuildReportDialog(
            record = rec,
            onExport = { fmt -> onExportReport(rec, fmt) },
            onDismiss = { reportDialogRecord = null }
        )
    }

    if (showPasswordUnlockDialog) {
        BuildSigningUnlockDialog(
            alias = cfg.signingAlias,
            onDismiss = { showPasswordUnlockDialog = false },
            onUnlockAndBuild = { pwd ->
                showPasswordUnlockDialog = false
                activeTab = 1
                onStartBuild(pwd)
            }
        )
    }

    if (showProjectPicker) {
        StudioSearchablePickerSheet(
            title = "Select Target Project",
            items = activeProjects,
            itemKey = { it.id },
            isSelected = { it.id == selectedProj?.id },
            itemTitle = { it.name },
            itemSubtitle = { "${it.type.label} • ${it.packageId.ifBlank { "No package ID" }}" },
            itemBadge = { it.type.badge },
            onSelect = { proj ->
                onSelectProject(proj.id)
                showProjectPicker = false
            },
            onDismiss = { showProjectPicker = false }
        )
    }
}
