package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.tkgit.TkGitBuildScaffolderEngine
import com.example.data.tr
import com.example.model.AppSettingsState
import com.example.model.CiArtifactInfo
import com.example.model.ProjectMetadata
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File

@Composable
fun GitHubCloudBuildCard(
    project: ProjectMetadata,
    state: StudioUiState,
    settings: AppSettingsState,
    onAutoSetupBuildFiles: (ProjectMetadata) -> Unit,
    onPushAndBuildOnGitHub: (ProjectMetadata) -> Unit,
    onOpenGitHubHub: (String) -> Unit,
    onRefreshRemote: () -> Unit,
    onFetchRunLogs: (Long) -> Unit,
    onDownloadArtifact: (CiArtifactInfo) -> Unit,
    onInstallApk: ((File) -> Unit)?,
    onDownloadLocalArtifact: (File) -> Unit,
    onInspectApk: (File) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val isConnected = settings.hasGitHubToken &&
        settings.githubOwner.isNotBlank() &&
        settings.githubRepo.isNotBlank()

    val missingFiles = remember(project.directoryPath, project.type, project.fileCount, project.updatedAt) {
        val dir = File(project.directoryPath)
        if (dir.exists()) TkGitBuildScaffolderEngine.inspectMissingBuildFiles(dir, project.type) else emptyList()
    }
    val hasLocalGit = remember(project.directoryPath, project.updatedAt, state.localGitStatus.initialized) {
        File(project.directoryPath, ".tkstudio_git").exists()
    }
    val latestRun = state.githubOverview?.runs?.firstOrNull()
    val buildArtifacts = state.githubOverview?.artifacts?.filter { !it.expired }.orEmpty()
    val apkArtifacts = state.downloadedArtifacts.filter { it.extractedApkPath != null }.take(2)
    val aabArtifacts = state.downloadedArtifacts.filter { it.extractedAabPath != null }.take(2)
    var showLogs by remember { mutableStateOf(false) }

    val accent = when {
        state.isCloudBuildingGitHub || state.isPollingCi -> p.cyan
        !isConnected -> p.warning
        missingFiles.isNotEmpty() -> p.warning
        latestRun?.conclusion == "success" -> p.success
        latestRun?.conclusion == "failure" -> p.error
        else -> p.primary
    }

    GlassCard(
        glowAccent = accent,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("github_cloud_build_card")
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
                Icon(
                    imageVector = if (isConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                    contentDescription = if (isConnected) "GitHub connected" else "GitHub not connected",
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        tr("GitHub Actions Cloud Build"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text
                    )
                    Text(
                        text = if (isConnected) {
                            "${settings.githubOwner}/${settings.githubRepo}@${settings.githubBranch.ifBlank { "main" }}"
                        } else {
                            tr("Connect GitHub repo + token for real APK & AAB builds")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
            }
            StatusPill(
                text = when {
                    state.isCloudBuildingGitHub -> "Pushing"
                    state.isPollingCi -> "Building"
                    isConnected -> "Connected"
                    else -> "Setup"
                },
                color = accent
            )
        }

        Spacer(Modifier.height(10.dp))

        // Readiness Strip (Gradle + Workflow + Local Git)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.elevated)
                .border(1.dp, p.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (missingFiles.isEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = if (missingFiles.isEmpty()) p.success else p.warning,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = tr(
                        if (missingFiles.isEmpty()) {
                            if (hasLocalGit) "Gradle, Git & CI workflow auto-configured"
                            else "Gradle & GitHub CI workflow ready"
                        } else {
                            "Missing ${missingFiles.size} build/CI file(s) for GitHub build"
                        }
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.text
                )
            }
            if (missingFiles.isNotEmpty()) {
                SoftChip(
                    label = "Auto-Setup",
                    selected = true,
                    icon = Icons.Rounded.AutoFixHigh,
                    onClick = { onAutoSetupBuildFiles(project) },
                    modifier = Modifier.testTag("github_card_auto_setup_button")
                )
            }
        }

        if (state.isCloudBuildingGitHub || state.cloudBuildStatusText.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            if (state.isCloudBuildingGitHub) {
                TaskLoadingCard(
                    stageLabel = "GitHub Cloud Build",
                    detailText = state.cloudBuildStatusText.ifBlank { "Uploading project & triggering CI..." }
                )
            } else {
                Text(
                    text = state.cloudBuildStatusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = p.cyan
                )
            }
        }

        if (!state.isCloudBuildingGitHub) {
            Spacer(Modifier.height(10.dp))
            StudioPrimaryButton(
                text = if (isConnected) "Push & Build APK + AAB on GitHub" else "Connect GitHub to Build Real APK",
                icon = Icons.Rounded.CloudUpload,
                onClick = {
                    if (isConnected) onPushAndBuildOnGitHub(project)
                    else onOpenGitHubHub(project.id)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("github_push_and_build_button")
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioSecondaryButton(
                    text = "Open GitHub Hub",
                    icon = Icons.Rounded.OpenInNew,
                    onClick = { onOpenGitHubHub(project.id) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_github_hub_button")
                )
                if (isConnected) {
                    StudioSecondaryButton(
                        text = "Refresh",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRefreshRemote,
                        modifier = Modifier.testTag("github_card_refresh_button")
                    )
                }
            }
        }

        if (latestRun != null) {
            Spacer(Modifier.height(10.dp))
            val runActive = latestRun.status == "queued" || latestRun.status == "in_progress"
            val runColor = when {
                runActive -> p.cyan
                latestRun.conclusion == "success" -> p.success
                latestRun.conclusion == "failure" -> p.error
                else -> p.warning
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(runColor.copy(alpha = 0.08f))
                    .border(1.dp, runColor.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "#${latestRun.runNumber} ${latestRun.name}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text
                    )
                    Text(
                        "${latestRun.branch} • ${latestRun.commitSha}",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.textSecondary
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(latestRun.conclusion ?: latestRun.status, runColor)
                    StudioIconButton(
                        icon = Icons.Rounded.Terminal,
                        contentDescription = tr("View GitHub CI logs"),
                        onClick = {
                            showLogs = !showLogs
                            if (showLogs) onFetchRunLogs(latestRun.id)
                        }
                    )
                }
            }
        }

        AnimatedVisibility(visible = showLogs && state.ciRunLogs.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                state.ciRunLogs.takeLast(12).forEach { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = p.textSecondary
                    )
                }
            }
        }

        if (buildArtifacts.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(tr("Remote CI Artifacts"), style = MaterialTheme.typography.labelMedium, color = p.cyan)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                buildArtifacts.take(4).forEach { art ->
                    SoftChip(
                        label = "${art.name} (${formatBytes(art.sizeBytes)})",
                        selected = false,
                        icon = Icons.Rounded.Download,
                        onClick = { onDownloadArtifact(art) }
                    )
                }
            }
        }

        if (apkArtifacts.isNotEmpty() || aabArtifacts.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(tr("Ready to Install / Save"), style = MaterialTheme.typography.labelMedium, color = p.success)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                apkArtifacts.forEach { rec ->
                    val apkFile = rec.extractedApkPath?.let { File(it) }?.takeIf { it.exists() }
                    if (apkFile != null) {
                        if (onInstallApk != null) {
                            SoftChip(
                                label = "Install APK",
                                selected = true,
                                icon = Icons.Rounded.InstallMobile,
                                onClick = { onInstallApk(apkFile) }
                            )
                        }
                        SoftChip(
                            label = "Inspect APK",
                            selected = false,
                            icon = Icons.Rounded.VerifiedUser,
                            onClick = { onInspectApk(apkFile) }
                        )
                    }
                }
                aabArtifacts.forEach { rec ->
                    val aabFile = rec.extractedAabPath?.let { File(it) }?.takeIf { it.exists() }
                    if (aabFile != null) {
                        SoftChip(
                            label = "Save AAB",
                            selected = true,
                            icon = Icons.Rounded.Download,
                            onClick = { onDownloadLocalArtifact(aabFile) }
                        )
                    }
                }
            }
        }

        if (state.gitCiError != null && !isConnected) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = tr(state.gitCiError),
                style = MaterialTheme.typography.labelSmall,
                color = p.warning
            )
        }
    }
}
