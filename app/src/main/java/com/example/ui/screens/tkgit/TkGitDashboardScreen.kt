package com.example.ui.screens.tkgit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ApkToolRepository
import com.example.data.GitHubRepository
import com.example.data.LocalStrings
import com.example.data.tr
import com.example.data.db.TkGitBuildHistoryEntity
import com.example.data.tkgit.TkGitBuildConfig
import com.example.data.tkgit.TkGitBuildMode
import com.example.data.tkgit.TkGitController
import com.example.data.tkgit.TkGitOfflineReadiness
import com.example.data.tkgit.TkGitRepairProposal
import com.example.data.tkgit.TkGitStageState
import com.example.data.tkgit.TkGitUiState
import com.example.data.tkgit.TkGitVariant
import com.example.model.CiArtifactInfo
import com.example.model.ProjectMetadata
import com.example.ui.components.BuildDiagnosticsCard
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftControl
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioIconButton
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioTheme
import java.io.File

@Composable
fun TkGitFolderBadgeIcon(modifier: Modifier = Modifier) {
    val p = StudioTheme.palette
    Canvas(modifier = modifier.size(36.dp)) {
        val w = size.width
        val h = size.height
        // Back folder tab
        drawRoundRect(
            color = p.primary.copy(alpha = 0.85f),
            topLeft = Offset(w * 0.06f, h * 0.14f),
            size = Size(w * 0.42f, h * 0.24f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        // Main folder body
        drawRoundRect(
            brush = Brush.linearGradient(listOf(p.primary, p.cyan)),
            topLeft = Offset(w * 0.06f, h * 0.24f),
            size = Size(w * 0.88f, h * 0.62f),
            cornerRadius = CornerRadius(10f, 10f)
        )
        // Inner code circuit highlight
        drawLine(
            color = Color.White.copy(alpha = 0.9f),
            start = Offset(w * 0.28f, h * 0.54f),
            end = Offset(w * 0.46f, h * 0.54f),
            strokeWidth = 3f
        )
        drawCircle(
            color = Color.White,
            radius = 3.2f,
            center = Offset(w * 0.66f, h * 0.54f)
        )
    }
}

@Composable
fun TkGitDashboardScreen(
    tkGitState: TkGitUiState,
    buildHistory: List<TkGitBuildHistoryEntity>,
    projects: List<ProjectMetadata>,
    controller: TkGitController,
    apkRepo: ApkToolRepository,
    onOpenSettings: () -> Unit,
    onOpenApkTool: (File) -> Unit,
    onDownloadApk: (File, () -> Unit) -> Unit,
    onSaveApkToUri: (File, Uri) -> Unit,
    onOpenExplorer: (ProjectMetadata) -> Unit,
    onInstallApk: ((File) -> Unit)? = null,
    onBuildViaGitCi: ((ProjectMetadata) -> Unit)? = null,
    githubRepoSlug: String = "",
    githubOverview: GitHubRepository.RepoOverview? = null,
    isLoadingGitCi: Boolean = false,
    isDownloadingArtifact: Boolean = false,
    onTriggerCiWorkflow: ((Long) -> Unit)? = null,
    onRefreshCiOverview: (() -> Unit)? = null,
    onDownloadCiArtifact: ((CiArtifactInfo) -> Unit)? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val str = LocalStrings.current
    val context = LocalContext.current
    var keystorePasswordInput by remember { mutableStateOf("") }
    var renameApkTarget by remember { mutableStateOf<File?>(null) }
    var renameText by remember { mutableStateOf("") }
    var pendingSaveApk by remember { mutableStateOf<File?>(null) }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.importZipProject(uri)
    }
    val saveApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val f = pendingSaveApk
        if (uri != null && f != null) onSaveApkToUri(f, uri)
        pendingSaveApk = null
    }
    val saveAabLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val f = pendingSaveApk
        if (uri != null && f != null) onSaveApkToUri(f, uri)
        pendingSaveApk = null
    }
    val saveZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val f = pendingSaveApk
        if (uri != null && f != null) onSaveApkToUri(f, uri)
        pendingSaveApk = null
    }
    val saveLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) controller.saveLogsToUri(uri)
    }

    val selectedProject = projects.firstOrNull { it.id == tkGitState.selectedProjectId } ?: projects.firstOrNull()
    val readiness = tkGitState.toolchainReport?.readiness ?: TkGitOfflineReadiness.PARTIALLY_READY
    val readinessColor = when (readiness) {
        TkGitOfflineReadiness.READY_FOR_OFFLINE_BUILD -> p.success
        TkGitOfflineReadiness.PARTIALLY_READY -> p.cyan
        TkGitOfflineReadiness.MISSING_REQUIRED_COMPONENTS -> p.warning
        TkGitOfflineReadiness.INCOMPATIBLE_TOOLCHAIN -> p.error
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tk_git_dashboard")
    ) {
        // Dedicated TK Git Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                StudioIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier.testTag("tk_git_back_button")
                )
                TkGitFolderBadgeIcon()
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str.tkGitLabel,
                        style = MaterialTheme.typography.headlineSmall,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StatusPill(
                        text = readiness.label,
                        color = readinessColor,
                        modifier = Modifier.testTag("tk_git_readiness_pill")
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Refresh Toolchain",
                    onClick = { controller.refreshEnvironment(projects) }
                )
                StudioIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "TK Git Settings",
                    onClick = { controller.setSection(4) }
                )
            }
        }

        // Section Switcher Pills
        val sectionLabels = listOf(
            "Build & Console",
            "Projects & Analysis",
            "Toolchain & Cache",
            "Security & Keys",
            "Reports, History & QA"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sectionLabels.forEachIndexed { idx, label ->
                SoftChip(
                    label = label,
                    selected = tkGitState.activeSection == idx,
                    onClick = {
                        controller.setSection(idx)
                        if (idx == 4) controller.refreshTestMatrixSummary()
                    },
                    modifier = Modifier.testTag("tk_git_tab_$idx")
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.CenterHorizontally),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (tkGitState.activeSection) {
                0 -> {
                    // Quick Project + Import Bar
                    item {
                        GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedProject?.name ?: tr("No Project Selected"),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = p.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaSub = tkGitState.analysis?.let { a ->
                                        "${tr(a.buildTypeKind.label)} • ${a.gradleDslLabel} • Kt:${a.totalKotlinFiles} Java:${a.totalJavaFiles}"
                                    } ?: tr("Import a project ZIP or choose an existing project below.")
                                    Text(
                                        text = metaSub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.textSecondary
                                    )
                                }
                                StatusPill(
                                    text = tkGitState.buildConfig.variant.label.uppercase(),
                                    color = if (tkGitState.buildConfig.variant == TkGitVariant.RELEASE) p.violet else p.cyan
                                )
                            }

                            if (tkGitState.isImportingZip) {
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(tkGitState.importStatusText, style = MaterialTheme.typography.bodySmall, color = p.cyan)
                            }

                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StudioPrimaryButton(
                                    text = str.importZip,
                                    icon = Icons.Rounded.FolderOpen,
                                    onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tk_git_import_zip_button")
                                )
                                StudioSecondaryButton(
                                    text = "${str.navProject} (${projects.size})",
                                    onClick = { controller.setSection(1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (selectedProject != null) {
                                Spacer(Modifier.height(8.dp))
                                StudioSecondaryButton(
                                    text = "Export Clean Source ZIP",
                                    icon = Icons.Rounded.Save,
                                    onClick = { controller.exportProjectSourceZip(selectedProject) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tk_git_export_source_zip_button")
                                )
                                if (tkGitState.missingBuildFiles.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "${tr("Missing build/CI files:")} ${tkGitState.missingBuildFiles.take(4).joinToString(", ")}" +
                                            if (tkGitState.missingBuildFiles.size > 4) " (+${tkGitState.missingBuildFiles.size - 4})" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.warning
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    StudioSecondaryButton(
                                        text = "Add Gradle & CI Build Files",
                                        icon = Icons.Rounded.Build,
                                        onClick = { controller.scaffoldGradleAndCiFiles(selectedProject) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tk_git_scaffold_build_files_button")
                                    )
                                }
                            }
                        }
                    }

                    // Unified Build Diagnostics & Capability Indicator
                    tkGitState.diagnosticsReport?.let { diagRep ->
                        item {
                            BuildDiagnosticsCard(
                                report = diagRep,
                                testTagName = "tk_git_diagnostics_card"
                            )
                        }
                    }

                    // Offline Readiness Honest Status
                    item {
                        val report = tkGitState.toolchainReport
                        GlassCard(glowAccent = readinessColor, contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Offline Readiness Check"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                StatusPill(text = readiness.label, color = readinessColor)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr(report?.offlineSummary ?: "Inspecting local build environment..."),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary
                            )
                            if (report?.platformBlockerDetail != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "${tr("Platform Notice:")} ${tr(report.platformBlockerDetail)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.warning
                                )
                            }
                            val ciProject = selectedProject
                            val needsCloudCi = ciProject != null &&
                                !tkGitState.isBuilding &&
                                (tkGitState.analysis?.requiresUpstreamGradleDaemon == true ||
                                    readiness == TkGitOfflineReadiness.MISSING_REQUIRED_COMPONENTS ||
                                    tkGitState.lastResult?.blockedByPlatformLimit == true)
                            if (needsCloudCi && ciProject != null) {
                                if (onBuildViaGitCi != null) {
                                    Spacer(Modifier.height(10.dp))
                                    StudioPrimaryButton(
                                        text = "Build Real APK via GitHub Actions CI",
                                        icon = Icons.Rounded.CloudUpload,
                                        onClick = { onBuildViaGitCi(ciProject) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tk_git_build_ci_button")
                                    )
                                }
                                val canOfferOfflinePackage = !tkGitState.buildConfig.allowOnDeviceUiAstFallback ||
                                    tkGitState.buildConfig.mode == TkGitBuildMode.AUTOMATIC
                                if (canOfferOfflinePackage && (tkGitState.analysis?.isOnDeviceUiAstSupported == true || tkGitState.analysis?.isOnDeviceWebApkSupported == true || tkGitState.buildConfig.outputFormat == com.example.model.BuildOutputFormat.DEX_ZIP)) {
                                    Spacer(Modifier.height(8.dp))
                                    StudioSecondaryButton(
                                        text = "Build Offline Package (${tkGitState.buildConfig.outputFormat.label})",
                                        icon = Icons.Rounded.Build,
                                        onClick = { controller.enableOnDeviceUiAstAndBuild(ciProject, keystorePasswordInput) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tk_git_enable_ui_ast_button")
                                    )
                                }
                            }
                        }
                    }

                    // Embedded GitHub Actions Cloud CI Runner (APK + AAB + .DEX ZIP)
                    item {
                        GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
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
                                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = p.cyan)
                                    Column {
                                        Text(tr("GitHub Actions Cloud CI"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                        Text(
                                            text = if (githubRepoSlug.isNotBlank()) githubRepoSlug else tr("Generates APK + AAB + .DEX ZIP on GitHub"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.textSecondary
                                        )
                                    }
                                }
                                if (onRefreshCiOverview != null) {
                                    StudioIconButton(
                                        icon = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh CI",
                                        onClick = onRefreshCiOverview
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (selectedProject != null && onBuildViaGitCi != null) {
                                    SoftChip(
                                        label = "Setup & Open Git CI",
                                        selected = true,
                                        icon = Icons.Rounded.CloudUpload,
                                        onClick = { onBuildViaGitCi(selectedProject) }
                                    )
                                }
                                val dispatchWf = githubOverview?.workflows?.firstOrNull {
                                    it.path.contains("android", true) || it.name.contains("android", true)
                                } ?: githubOverview?.workflows?.firstOrNull()
                                if (dispatchWf != null && onTriggerCiWorkflow != null) {
                                    SoftChip(
                                        label = "Run ${dispatchWf.name}",
                                        selected = false,
                                        icon = Icons.Rounded.PlayArrow,
                                        onClick = { onTriggerCiWorkflow(dispatchWf.id) }
                                    )
                                }
                            }
                            if (isLoadingGitCi) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            githubOverview?.runs?.take(2)?.forEach { run ->
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${run.runNumber} ${run.name}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.text,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    StatusPill(
                                        text = run.conclusion ?: run.status,
                                        color = when (run.conclusion) {
                                            "success" -> p.success
                                            "failure" -> p.error
                                            else -> p.cyan
                                        }
                                    )
                                }
                            }
                            val cloudArtifacts = githubOverview?.artifacts.orEmpty()
                            if (cloudArtifacts.isNotEmpty() && onDownloadCiArtifact != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(tr("Cloud CI Artifacts (.APK / .AAB / .DEX ZIP)"), style = MaterialTheme.typography.labelMedium, color = p.cyan)
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    cloudArtifacts.take(6).forEach { art ->
                                        SoftChip(
                                            label = if (isDownloadingArtifact) "Downloading..." else art.name,
                                            selected = false,
                                            icon = Icons.Rounded.Download,
                                            onClick = { onDownloadCiArtifact(art) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Build Modes + Variant + Keystore + BUILD APK
                    item {
                        val cfg = tkGitState.buildConfig
                        GlassCard(contentPadding = PaddingValues(16.dp)) {
                            Text(tr("Build Configuration"), style = MaterialTheme.typography.titleMedium, color = p.text)
                            Spacer(Modifier.height(8.dp))

                            // Modes: Automatic / Manual / Advanced
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TkGitBuildMode.entries.forEach { mode ->
                                    SoftChip(
                                        label = mode.label,
                                        selected = cfg.mode == mode,
                                        onClick = { controller.updateBuildConfig { it.copy(mode = mode) } },
                                        modifier = Modifier.testTag("tk_git_mode_${mode.name.lowercase()}")
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(tr(cfg.mode.description), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)

                            Spacer(Modifier.height(10.dp))
                            // Debug vs Release Variant
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TkGitVariant.entries.forEach { variant ->
                                    SoftChip(
                                        label = "${variant.label} Build",
                                        selected = cfg.variant == variant,
                                        onClick = {
                                            controller.updateBuildConfig {
                                                it.copy(
                                                    variant = variant,
                                                    selectedTask = "assemble${variant.label}"
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tk_git_variant_${variant.name.lowercase()}")
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Text(tr("Output Package Format"), style = MaterialTheme.typography.labelLarge, color = p.cyan)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                com.example.model.BuildOutputFormat.entries.forEach { fmt ->
                                    SoftChip(
                                        label = fmt.label,
                                        selected = cfg.outputFormat == fmt,
                                        onClick = { controller.updateBuildConfig { it.copy(outputFormat = fmt) } },
                                        modifier = Modifier.testTag("tk_git_format_${fmt.name.lowercase()}")
                                    )
                                }
                            }
                            Text(
                                text = tr(
                                    when (cfg.outputFormat) {
                                        com.example.model.BuildOutputFormat.APK -> "Signed & ZipAligned Android APK package."
                                        com.example.model.BuildOutputFormat.AAB -> "Signed Android App Bundle (.aab) with protobuf base module."
                                        com.example.model.BuildOutputFormat.APK_AND_AAB -> "Builds both signed APK and signed AAB together."
                                        com.example.model.BuildOutputFormat.DEX_ZIP -> "Offline classes.dex + AXML + ARSC + SHA256SUMS ZIP bundle."
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary
                            )

                            if (cfg.outputFormat != com.example.model.BuildOutputFormat.DEX_ZIP) {
                                Spacer(Modifier.height(8.dp))
                                Text(tr("APK Signature Schemes (v1 / v2 / v3)"), style = MaterialTheme.typography.labelLarge, color = p.text)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SoftChip(
                                        label = "v1 JAR",
                                        selected = cfg.signingSchemes.v1,
                                        onClick = {
                                            controller.updateBuildConfig { cur ->
                                                val nextV1 = !cur.signingSchemes.v1
                                                val updated = cur.signingSchemes.copy(v1 = nextV1)
                                                cur.copy(signingSchemes = if (updated.hasAny()) updated else cur.signingSchemes)
                                            }
                                        },
                                        modifier = Modifier.testTag("tk_git_scheme_v1")
                                    )
                                    SoftChip(
                                        label = "v2 Block",
                                        selected = cfg.signingSchemes.v2,
                                        onClick = {
                                            controller.updateBuildConfig { cur ->
                                                val nextV2 = !cur.signingSchemes.v2
                                                val updated = cur.signingSchemes.copy(v2 = nextV2)
                                                cur.copy(signingSchemes = if (updated.hasAny()) updated else cur.signingSchemes)
                                            }
                                        },
                                        modifier = Modifier.testTag("tk_git_scheme_v2")
                                    )
                                    SoftChip(
                                        label = "v3 Rotation",
                                        selected = cfg.signingSchemes.v3,
                                        onClick = {
                                            controller.updateBuildConfig { cur ->
                                                val nextV3 = !cur.signingSchemes.v3
                                                val updated = cur.signingSchemes.copy(v3 = nextV3)
                                                cur.copy(signingSchemes = if (updated.hasAny()) updated else cur.signingSchemes)
                                            }
                                        },
                                        modifier = Modifier.testTag("tk_git_scheme_v3")
                                    )
                                }
                            }

                            // Manual / Advanced Target Module
                            if (cfg.mode != TkGitBuildMode.AUTOMATIC) {
                                Spacer(Modifier.height(10.dp))
                                val modules = tkGitState.analysis?.modules.orEmpty()
                                if (modules.isNotEmpty()) {
                                    Text(tr("Target Module"), style = MaterialTheme.typography.labelLarge, color = p.text)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        modules.forEach { m ->
                                            SoftChip(
                                                label = m.gradlePath,
                                                selected = cfg.selectedModule == m.gradlePath,
                                                onClick = { controller.updateBuildConfig { it.copy(selectedModule = m.gradlePath) } }
                                            )
                                        }
                                    }
                                }
                            }

                            // Signing Keystore selector (shown in Manual/Advanced AND whenever Release is chosen in Automatic)
                            if (cfg.mode != TkGitBuildMode.AUTOMATIC || cfg.variant == TkGitVariant.RELEASE) {
                                Spacer(Modifier.height(8.dp))
                                Text(tr("Signing Keystore Profile"), style = MaterialTheme.typography.labelLarge, color = p.text)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (cfg.variant == TkGitVariant.DEBUG) {
                                        SoftChip(
                                            label = "Auto Debug Key",
                                            selected = cfg.selectedKeystoreId == null,
                                            onClick = { controller.updateBuildConfig { it.copy(selectedKeystoreId = null) } }
                                        )
                                    }
                                    tkGitState.keystoreProfiles.forEach { ks ->
                                        SoftChip(
                                            label = "${ks.alias} (${ks.format})",
                                            selected = cfg.selectedKeystoreId == ks.id,
                                            onClick = { controller.updateBuildConfig { it.copy(selectedKeystoreId = ks.id) } }
                                        )
                                    }
                                }
                                if (cfg.variant == TkGitVariant.RELEASE && tkGitState.keystoreProfiles.isEmpty()) {
                                    Text(
                                        text = tr("No keystore found. Create or import a keystore in Security & Keys."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.warning
                                    )
                                }
                            }

                            if (cfg.selectedKeystoreId != null || cfg.variant == TkGitVariant.RELEASE) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = keystorePasswordInput,
                                    onValueChange = { keystorePasswordInput = it },
                                    label = { Text(tr("Keystore Password (Required to unlock key)")) },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (cfg.mode != TkGitBuildMode.AUTOMATIC) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(tr("Allow On-Device UI Preview Packaging"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                        Text(tr("Builds an interactive on-device UI preview APK/AAB (Kotlin/Java UI AST or WebWrapper runtime) without source code dumps. Use GitHub Actions CI for full Gradle bytecode."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                                    }
                                    SoftSwitch(
                                        checked = cfg.allowOnDeviceUiAstFallback,
                                        onCheckedChange = { c -> controller.updateBuildConfig { it.copy(allowOnDeviceUiAstFallback = c) } }
                                    )
                                }
                            }
                            if (cfg.mode == TkGitBuildMode.ADVANCED) {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(tr("Strict Offline Dependency Audit"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                        Text(tr("Stops build immediately if remote Gradle artifacts are absent locally."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                                    }
                                    SoftSwitch(
                                        checked = cfg.strictOfflineMode,
                                        onCheckedChange = { c -> controller.updateBuildConfig { it.copy(strictOfflineMode = c) } }
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!tkGitState.isBuilding) {
                                    val primaryBuildLabel = when (cfg.outputFormat) {
                                        com.example.model.BuildOutputFormat.APK -> str.buildApkLabel.uppercase()
                                        com.example.model.BuildOutputFormat.AAB -> "BUILD AAB"
                                        com.example.model.BuildOutputFormat.APK_AND_AAB -> "BUILD APK + AAB"
                                        com.example.model.BuildOutputFormat.DEX_ZIP -> "BUILD DEX + ZIP"
                                    }
                                    StudioPrimaryButton(
                                        text = primaryBuildLabel,
                                        icon = Icons.Rounded.PlayArrow,
                                        enabled = selectedProject != null,
                                        onClick = {
                                            if (selectedProject != null) {
                                                controller.requestOrStartBuild(selectedProject, keystorePasswordInput)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tk_git_build_apk_button")
                                    )
                                } else {
                                    StudioSecondaryButton(
                                        text = "STOP BUILD",
                                        icon = Icons.Rounded.Stop,
                                        onClick = { controller.cancelActiveBuild() },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tk_git_stop_build_button")
                                    )
                                }
                            }
                        }
                    }

                    // Live 15-Stage Pipeline Progress & Console
                    if (tkGitState.isBuilding || tkGitState.activeStages.isNotEmpty() || tkGitState.consoleLogs.isNotEmpty()) {
                        item {
                            GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${tr("Pipeline:")} ${tr(tkGitState.currentStageName)} (${tkGitState.progressPercent}%)",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = p.text
                                        )
                                        Text(
                                            text = tr(tkGitState.currentTaskName),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.textSecondary,
                                            maxLines = 2
                                        )
                                    }
                                    StatusPill(
                                        text = "E:${tkGitState.errorCount} W:${tkGitState.warningCount}",
                                        color = if (tkGitState.errorCount > 0) p.error else p.cyan
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { (tkGitState.progressPercent.coerceIn(0, 100)) / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(10.dp))

                                // Stage rows
                                tkGitState.activeStages.forEach { st ->
                                    val stColor = when (st.state) {
                                        TkGitStageState.COMPLETED -> p.success
                                        TkGitStageState.RUNNING -> p.cyan
                                        TkGitStageState.FAILED -> p.error
                                        TkGitStageState.CANCELLED -> p.warning
                                        else -> p.textSecondary
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${st.stepIndex}. ${tr(st.name)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (st.state == TkGitStageState.PENDING) p.textSecondary else p.text,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (st.durationMs > 0) "${tr(st.state.name)} (${st.durationMs}ms)" else tr(st.state.name),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = stColor
                                        )
                                    }
                                }

                                if (tkGitState.consoleLogs.isNotEmpty()) {
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(tr("Live Console Output"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StudioIconButton(
                                                icon = Icons.Rounded.ContentCopy,
                                                contentDescription = "Copy Log",
                                                onClick = {
                                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cb.setPrimaryClip(ClipData.newPlainText("TK Git Logs", tkGitState.consoleLogs.joinToString("\n")))
                                                }
                                            )
                                            StudioIconButton(
                                                icon = Icons.Rounded.Save,
                                                contentDescription = "Save Log",
                                                onClick = { saveLogLauncher.launch("tkgit_build_log.txt") }
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(p.background.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                                            .padding(10.dp)
                                    ) {
                                        Text(
                                            text = tkGitState.consoleLogs.takeLast(14).joinToString("\n"),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                            color = p.textSecondary
                                        )
                                    }
                                    if (!tkGitState.isBuilding && tkGitState.lastResult?.success == false && tkGitState.repairProposals.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        val firstFix = tkGitState.repairProposals.first()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tr("${tkGitState.repairProposals.size} repair option(s) available"),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = p.warning,
                                                modifier = Modifier.weight(1f)
                                            )
                                            SoftChip(
                                                label = "Review Repair",
                                                selected = true,
                                                onClick = { controller.previewRepair(firstFix) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Built APK Outputs Manager (`TK_Git/Builds/`)
                    item {
                        GlassCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Build Outputs (${tkGitState.buildOutputs.size})"), style = MaterialTheme.typography.titleMedium, color = p.text)
                                Text("TK_Git/Builds/", style = MaterialTheme.typography.labelSmall, color = p.cyan)
                            }
                            Spacer(Modifier.height(8.dp))
                            if (tkGitState.buildOutputs.isEmpty()) {
                                Text(tr("No built APKs in TK_Git/Builds/ yet."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                            } else {
                                tkGitState.buildOutputs.forEach { path ->
                                    val file = File(path)
                                    if (file.exists()) {
                                        SoftControl(
                                            onClick = { controller.verifyApkFile(file) },
                                            cornerRadius = 14.dp,
                                            contentPadding = PaddingValues(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp)
                                        ) {
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(file.name, style = MaterialTheme.typography.titleSmall, color = p.text, modifier = Modifier.weight(1f))
                                                    Text(formatBytes(file.length()), style = MaterialTheme.typography.labelSmall, color = p.cyan)
                                                }
                                                val isOutApk = file.extension.equals("apk", ignoreCase = true)
                                                val isOutZip = file.extension.equals("zip", ignoreCase = true)
                                                Spacer(Modifier.height(6.dp))
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    SoftChip(
                                                        label = str.downloadLabel,
                                                        selected = true,
                                                        icon = Icons.Rounded.Download,
                                                        onClick = {
                                                            onDownloadApk(file) {
                                                                pendingSaveApk = file
                                                                when {
                                                                    isOutApk -> saveApkLauncher.launch(file.name)
                                                                    isOutZip -> saveZipLauncher.launch(file.name)
                                                                    else -> saveAabLauncher.launch(file.name)
                                                                }
                                                            }
                                                        }
                                                    )
                                                    if (isOutApk) {
                                                        SoftChip(
                                                            label = str.installLabel,
                                                            selected = false,
                                                            icon = Icons.Rounded.InstallMobile,
                                                            onClick = {
                                                                if (onInstallApk != null) {
                                                                    onInstallApk(file)
                                                                } else {
                                                                    apkRepo.launchApkInstaller(context, file)
                                                                }
                                                            }
                                                        )
                                                    }
                                                    if ((isOutApk || file.extension.equals("aab", true)) && selectedProject != null) {
                                                        SoftChip(
                                                            label = ".DEX ZIP",
                                                            selected = false,
                                                            icon = Icons.Rounded.Save,
                                                            onClick = { controller.exportDexBundleZip(selectedProject.id, file) }
                                                        )
                                                    }
                                                    SoftChip(
                                                        label = str.shareLabel,
                                                        selected = false,
                                                        icon = Icons.Rounded.Share,
                                                        onClick = {
                                                            runCatching {
                                                                context.startActivity(
                                                                    Intent.createChooser(apkRepo.createShareApkIntent(file), "Share ${file.name}")
                                                                )
                                                            }
                                                        }
                                                    )
                                                    if (isOutApk) {
                                                        SoftChip(
                                                            label = "Verify",
                                                            selected = false,
                                                            icon = Icons.Rounded.VerifiedUser,
                                                            onClick = {
                                                                controller.verifyApkFile(file)
                                                                controller.setSection(3)
                                                            }
                                                        )
                                                        SoftChip(
                                                            label = "Inspect",
                                                            selected = false,
                                                            onClick = { onOpenApkTool(file) }
                                                        )
                                                    }
                                                    SoftChip(
                                                        label = "Rename",
                                                        selected = false,
                                                        onClick = {
                                                            renameText = file.nameWithoutExtension
                                                            renameApkTarget = file
                                                        }
                                                    )
                                                    SoftChip(
                                                        label = "Delete",
                                                        selected = false,
                                                        icon = Icons.Rounded.Delete,
                                                        onClick = { controller.deleteBuiltApk(file) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    item {
                        TkGitProjectsAndAnalysisSection(
                            tkGitState = tkGitState,
                            projects = projects,
                            controller = controller,
                            onImportZip = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                            onOpenExplorer = onOpenExplorer
                        )
                    }
                }
                2 -> {
                    item {
                        TkGitToolchainAndCacheSection(
                            tkGitState = tkGitState,
                            controller = controller
                        )
                    }
                }
                3 -> {
                    item {
                        TkGitSecurityAndKeystoreSection(
                            tkGitState = tkGitState,
                            controller = controller
                        )
                    }
                }
                4 -> {
                    item {
                        TkGitReportsHistoryAndQaSection(
                            tkGitState = tkGitState,
                            buildHistory = buildHistory,
                            selectedProject = selectedProject,
                            controller = controller,
                            onSaveLogs = { saveLogLauncher.launch("tkgit_logs.txt") }
                        )
                    }
                }
            }
        }
    }

    // Untrusted Gradle Script Execution Security Warning Dialog (Section 25)
    val warnProjId = tkGitState.pendingUntrustedWarningProjectId
    if (warnProjId != null && selectedProject?.id == warnProjId) {
        StudioDialog(
            title = "Untrusted Project Script Check",
            onDismiss = { controller.dismissUntrustedWarning() },
            confirmText = "Proceed Locally",
            dismissText = "Cancel",
            onConfirm = { controller.confirmUntrustedAndBuild(selectedProject, keystorePasswordInput) }
        ) {
            Text(
                text = tr("Gradle scripts and imported ZIPs can declare plugins or security flags (${tkGitState.securityFindings.size} warning(s)). Offline mode does not replace script inspection. Continue local build verification?"),
                style = MaterialTheme.typography.bodyMedium,
                color = p.textSecondary
            )
        }
    }

    // Repair Diff Preview Dialog (Section 15)
    tkGitState.activeRepairDiff?.let { repair ->
        StudioDialog(
            title = "${repair.tier.label}: ${repair.title}",
            onDismiss = { controller.dismissRepairPreview() },
            confirmText = if (repair.canApplyInApp && selectedProject != null) "Backup & Apply" else "OK",
            dismissText = "Close",
            onConfirm = {
                if (repair.canApplyInApp && selectedProject != null) {
                    controller.applyRepair(selectedProject, repair)
                } else {
                    controller.dismissRepairPreview()
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr(repair.summary), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                repair.targetFileRelPath?.let { path ->
                    Text("${tr("Target:")} $path", style = MaterialTheme.typography.labelSmall, color = p.cyan)
                }
                Text(tr("Before:"), style = MaterialTheme.typography.labelSmall, color = p.error)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.background.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    Text(repair.originalSnippet, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = p.textSecondary)
                }
                Text(tr("Proposed Change:"), style = MaterialTheme.typography.labelSmall, color = p.success)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.background.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    Text(repair.patchedSnippet, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = p.text)
                }
            }
        }
    }

    // Rename Output Dialog
    renameApkTarget?.let { targetFile ->
        StudioDialog(
            title = "Rename Build Output",
            onDismiss = { renameApkTarget = null },
            confirmText = "Rename",
            dismissText = "Cancel",
            onConfirm = {
                controller.renameBuiltApk(targetFile, renameText)
                renameApkTarget = null
            }
        ) {
            OutlinedTextField(
                value = renameText,
                onValueChange = { renameText = it },
                label = { Text(tr("Output Filename")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
