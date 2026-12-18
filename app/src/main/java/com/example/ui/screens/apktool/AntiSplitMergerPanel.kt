package com.example.ui.screens.apktool

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.example.data.TechnicalLtrText
import com.example.data.tr
import com.example.model.AntiSplitMergeReport
import com.example.model.ApkToolLogLine
import com.example.model.AppSettingsState
import com.example.model.InstalledAppEntry
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSearchBar
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File

@Composable
fun AntiSplitMergerPanel(
    state: StudioUiState,
    settings: AppSettingsState,
    apkRepo: ApkToolRepository,
    onPickSplitArchiveUri: (Uri) -> Unit,
    onLoadInstalledApps: (Boolean, Boolean) -> Unit,
    onMergeInstalledApp: (InstalledAppEntry) -> Unit,
    onCompressMergedApk: (File) -> Unit,
    onDownloadApk: (File, () -> Unit) -> Unit,
    onSaveApkAs: (File) -> Unit,
    onInstallApk: ((File) -> Unit)?,
    onUpdateSettings: ((AppSettingsState) -> AppSettingsState) -> Unit,
    onToggleSignOutput: (Boolean) -> Unit,
    onToggleSplitModule: (String) -> Unit,
    onConfirmSplitMerge: () -> Unit,
    onDismissSplitPicker: () -> Unit,
    onShowMessage: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    var showAppsPicker by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var splitOnlyFilter by remember { mutableStateOf(true) }
    var includeSystemApps by remember { mutableStateOf(false) }
    var appSearchQuery by remember { mutableStateOf("") }

    val bundlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickSplitArchiveUri(uri)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("antisplit_merger_panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("AntiSplit M Split APK Merger"), style = MaterialTheme.typography.titleMedium, color = p.text)
                    Text(
                        tr("Merges .apks, .xapk, .apkm & installed split APKs into one clean standalone .apk"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(text = "Java Core", color = p.cyan)
                    IconButton(
                        onClick = { showSettingsDialog = true },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.elevated)
                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                            .testTag("antisplit_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = tr("AntiSplit Settings"),
                            tint = p.cyan
                        )
                    }
                }
            }

            if (!state.pendingExternalArchiveName.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                StatusPill(text = "Open-With / Share: ${state.pendingExternalArchiveName}", color = p.primary)
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioPrimaryButton(
                    text = "Pick Bundle (.apks/.xapk/.apkm)",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = {
                        bundlePicker.launch(
                            arrayOf(
                                "application/zip",
                                "application/octet-stream",
                                "application/x-apks",
                                "application/x-xapk",
                                "application/vnd.apkm",
                                "*/*"
                            )
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("antisplit_pick_bundle_button")
                )
                StudioSecondaryButton(
                    text = "From Installed Apps",
                    icon = Icons.Rounded.Apps,
                    onClick = {
                        showAppsPicker = true
                        onLoadInstalledApps(splitOnlyFilter, includeSystemApps)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("antisplit_installed_apps_button")
                )
            }
        }

        if (state.isInspectingApk || state.antiSplitReport != null || state.apkExecutionLogs.isNotEmpty()) {
            AntiSplitLiveLogsCard(
                logs = state.apkExecutionLogs,
                isRunning = state.isInspectingApk,
                stageLabel = state.apkTaskLabel,
                progress = state.apkTaskProgress
            )
        }

        state.antiSplitReport?.let { rep ->
            AntiSplitResultCard(
                report = rep,
                apkRepo = apkRepo,
                onCompress = { onCompressMergedApk(File(rep.outputFilePath)) },
                onDownload = onDownloadApk,
                onSaveAs = onSaveApkAs,
                onInstall = { file ->
                    if (onInstallApk != null) onInstallApk(file)
                    else apkRepo.launchApkInstaller(context, file).onFailure {
                        onShowMessage("System installer unavailable: ${it.message}", true)
                    }
                },
                onShowMessage = onShowMessage
            )
        }
    }

    if (showSettingsDialog) {
        AntiSplitSettingsDialog(
            settings = settings,
            onUpdateSettings = onUpdateSettings,
            onToggleSignOutput = onToggleSignOutput,
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (state.pendingSplitBundleFile != null && state.pendingSplitModules.isNotEmpty()) {
        SplitModulesPickerDialog(
            modules = state.pendingSplitModules,
            onToggleModule = onToggleSplitModule,
            onConfirm = onConfirmSplitMerge,
            onDismiss = onDismissSplitPicker
        )
    }

    if (showAppsPicker) {
        val filtered = remember(state.installedAppsList, appSearchQuery, splitOnlyFilter) {
            state.installedAppsList.filter { item ->
                val matchesSplit = !splitOnlyFilter || item.isSplitApp
                val q = appSearchQuery.trim()
                val matchesQuery = q.isEmpty() ||
                    item.appName.contains(q, ignoreCase = true) ||
                    item.packageName.contains(q, ignoreCase = true)
                matchesSplit && matchesQuery
            }
        }
        StudioDialog(
            title = "Select Installed Split App",
            onDismiss = { showAppsPicker = false },
            dismissText = "Close"
        ) {
            StudioSearchBar(
                query = appSearchQuery,
                onQueryChange = { appSearchQuery = it },
                placeholder = "Search app name or package...",
                modifier = Modifier.testTag("installed_apps_search_bar")
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftChip(
                    label = "Splits Only",
                    selected = splitOnlyFilter,
                    onClick = {
                        splitOnlyFilter = !splitOnlyFilter
                        onLoadInstalledApps(splitOnlyFilter, includeSystemApps)
                    }
                )
                SoftChip(
                    label = "Include System",
                    selected = includeSystemApps,
                    onClick = {
                        includeSystemApps = !includeSystemApps
                        onLoadInstalledApps(splitOnlyFilter, includeSystemApps)
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
            if (state.isLoadingInstalledApps) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(color = p.cyan)
                }
            } else if (filtered.isEmpty()) {
                Text(
                    text = tr("No matching installed packages found. Try turning off 'Splits Only' or include system apps."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(p.elevated)
                                .border(1.dp, if (app.isSplitApp) p.cyan.copy(alpha = 0.45f) else p.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    showAppsPicker = false
                                    onMergeInstalledApp(app)
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = p.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TechnicalLtrText(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.cyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "v${app.versionName} • ${formatBytes(app.totalSizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.textSecondary
                                )
                            }
                            StatusPill(
                                text = if (app.isSplitApp) "${app.splitApkPaths.size} Splits" else "Single",
                                color = if (app.isSplitApp) p.cyan else p.success
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AntiSplitResultCard(
    report: AntiSplitMergeReport,
    apkRepo: ApkToolRepository,
    onCompress: () -> Unit,
    onDownload: (File, () -> Unit) -> Unit,
    onSaveAs: (File) -> Unit,
    onInstall: (File) -> Unit,
    onShowMessage: (String, Boolean) -> Unit
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    val outFile = File(report.outputFilePath)

    GlassCard(
        glowAccent = p.success,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("antisplit_result_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Merged APK Ready"), style = MaterialTheme.typography.titleMedium, color = p.text)
                TechnicalLtrText(
                    text = report.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.cyan
                )
            }
            StatusPill(
                text = if (report.signed) "Signed v1+v2" else "Unsigned",
                color = if (report.signed) p.success else p.warning
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "${tr("Package:")} ${report.packageName} • ${report.mergedSplitCount} ${tr("split(s)")} • ${report.dexCount} DEX",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = p.text
        )
        Text(
            text = "${tr("Size:")} ${formatBytes(report.outputSizeBytes)} • ${tr("Manifest fixes:")} ${report.cleanedManifestAttrs} • ABIs: ${report.mergedAbis.ifEmpty { listOf("universal") }.joinToString(", ")}",
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary
        )
        report.savedToPublicLabel?.let { savedPath ->
            Text(
                text = "${tr("Saved:")} $savedPath",
                style = MaterialTheme.typography.labelSmall,
                color = p.success,
                fontFamily = JetBrainsMonoFontFamily
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SoftChip(
                label = "Compress Size",
                selected = true,
                icon = Icons.Rounded.Compress,
                onClick = onCompress,
                modifier = Modifier.testTag("antisplit_compress_now_button")
            )
            SoftChip(
                label = "Download",
                selected = false,
                icon = Icons.Rounded.Download,
                onClick = { onDownload(outFile) { onSaveAs(outFile) } }
            )
            SoftChip(
                label = "Save As...",
                selected = false,
                icon = Icons.AutoMirrored.Rounded.MergeType,
                onClick = { onSaveAs(outFile) }
            )
            SoftChip(
                label = "Share",
                selected = false,
                icon = Icons.Rounded.Share,
                onClick = {
                    runCatching {
                        val share = apkRepo.createShareApkIntent(outFile)
                        context.startActivity(Intent.createChooser(share, "Share Merged APK"))
                    }.onFailure { onShowMessage("Share unavailable: ${it.message}", true) }
                }
            )
            SoftChip(
                label = "Install",
                selected = false,
                icon = Icons.Rounded.InstallMobile,
                onClick = { onInstall(outFile) }
            )
        }
    }
}

@Composable
private fun AntiSplitLiveLogsCard(
    logs: List<ApkToolLogLine>,
    isRunning: Boolean,
    stageLabel: String,
    progress: Float?
) {
    val p = StudioTheme.palette
    val clipboard = LocalClipboardManager.current
    val visibleLogs = remember(logs) { logs.takeLast(120) }
    val scrollState = rememberScrollState()

    LaunchedEffect(visibleLogs.size) {
        if (visibleLogs.isNotEmpty()) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    GlassCard(
        glowAccent = if (isRunning) p.cyan else p.primary,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("antisplit_live_logs_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = p.cyan, modifier = Modifier.size(18.dp))
                Text(
                    text = if (isRunning) stageLabel.ifBlank { tr("Live Merge Progress") } else "${tr("Merge Log")} (${visibleLogs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.text
                )
            }
            if (visibleLogs.isNotEmpty()) {
                SoftChip(
                    label = "Copy Log",
                    selected = false,
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        clipboard.setText(AnnotatedString(visibleLogs.joinToString("\n") { it.message }))
                    }
                )
            }
        }

        if (isRunning) {
            Spacer(Modifier.height(6.dp))
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = p.cyan,
                    trackColor = p.elevated
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = p.cyan,
                    trackColor = p.elevated
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp, max = 260.dp)
                .background(p.background.copy(alpha = 0.82f), RoundedCornerShape(12.dp))
                .border(1.dp, p.border, RoundedCornerShape(12.dp))
                .verticalScroll(scrollState)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (visibleLogs.isEmpty()) {
                Text(
                    text = tr("Searching apk files..."),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = p.cyan
                )
            } else {
                visibleLogs.forEach { line ->
                    val lineColor = when {
                        line.level == "ERR" -> p.error
                        line.level == "WARN" -> p.warning
                        line.message.contains("File saved successfully", ignoreCase = true) ||
                            line.level == "SIGN" -> p.success
                        line.message.startsWith("Removed-") ||
                            line.message.startsWith("Attributes on") ||
                            line.message.startsWith("Sanitizing") -> p.cyan
                        line.level == "MERGE" -> p.text
                        else -> p.textSecondary
                    }
                    TechnicalLtrText(
                        text = line.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = lineColor
                    )
                }
            }
        }
    }
}

