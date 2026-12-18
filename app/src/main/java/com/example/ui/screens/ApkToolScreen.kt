package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ApkToolRepository
import com.example.data.LocalStrings
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.data.tr
import com.example.model.ApkInspectionReport
import com.example.model.ApkToolSubSection
import com.example.model.ApkToolkitTool
import com.example.model.AppSettingsState
import com.example.model.InstalledAppEntry
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ErrorStateView
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.TaskLoadingCard
import com.example.ui.components.VerificationCheckCanvas
import com.example.ui.components.formatBytes
import com.example.ui.screens.apktool.AntiSplitMergerPanel
import com.example.ui.screens.apktool.ApkCompressorPanel
import com.example.ui.screens.apktool.ApkToolDiagnosticIndicatorCard
import com.example.ui.screens.apktool.ApkToolExecutionConsoleCard
import com.example.ui.screens.apktool.ApkToolOutputAndSigningCard
import com.example.ui.screens.apktool.ApkToolkitFolderScreen
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File

@Composable
fun ApkToolScreen(
    state: StudioUiState,
    settings: AppSettingsState = AppSettingsState(),
    apkRepo: ApkToolRepository,
    onInspectSelfApk: () -> Unit,
    onInspectApkUri: (Uri, Boolean) -> Unit,
    onExtractPrimaryApk: () -> Unit,
    onAlignPrimaryApk: () -> Unit,
    onSignPrimaryApk: (SigningKeyInfo?, String) -> Unit,
    onSaveApkToUri: (File, Uri) -> Unit,
    onDownloadApkToDownloads: (File, () -> Unit) -> Unit,
    onNavigateSigningWizard: () -> Unit,
    onNavigateBuildCenter: () -> Unit,
    onSelectSection: (ApkToolSubSection) -> Unit = {},
    onToggleSignOutput: (Boolean) -> Unit = {},
    onUpdateSigningSchemes: (SigningSchemeSelection) -> Unit = {},
    onToggleStripJunk: (Boolean) -> Unit = {},
    onMergeSplitArchiveUri: (Uri, SigningKeyInfo?, String) -> Unit = { _, _, _ -> },
    onLoadInstalledApps: (Boolean, Boolean) -> Unit = { _, _ -> },
    onMergeInstalledApp: (InstalledAppEntry, SigningKeyInfo?, String) -> Unit = { _, _, _ -> },
    onCompressApkUri: (Uri, SigningKeyInfo?, String) -> Unit = { _, _, _ -> },
    onCompressApkFile: (File, SigningKeyInfo?, String) -> Unit = { _, _, _ -> },
    onClearExecutionLogs: () -> Unit = {},
    onDismissDiagnostic: () -> Unit = {},
    onFolderPermissionGranted: (Uri?) -> Unit = {},
    onRefreshPermissions: () -> Unit = {},
    onInstallApk: ((File) -> Unit)? = null,
    onUpdateSettings: ((AppSettingsState) -> AppSettingsState) -> Unit = {},
    onToggleSplitModule: (String) -> Unit = {},
    onConfirmSplitMerge: (SigningKeyInfo?, String) -> Unit = { _, _ -> },
    onDismissSplitPicker: () -> Unit = {},
    onSelectToolkitTool: (ApkToolkitTool?) -> Unit = {},
    onLoadToolkitApkUri: (Uri) -> Unit = {},
    onPickQuickEditIcon: (Uri) -> Unit = {},
    onClearQuickEditIcon: () -> Unit = {},
    onApplyQuickEdit: (BinaryXmlEditorEngine.QuickEditSpec, Boolean, SigningKeyInfo?, String, String) -> Unit = { _, _, _, _, _ -> },
    onReloadQuickEdit: () -> Unit = {},
    onOptimizeApk: (Boolean, Boolean, SigningKeyInfo?, String) -> Unit = { _, _, _, _ -> },
    onRedivideDex: (Boolean, Boolean, Boolean, SigningKeyInfo?, String) -> Unit = { _, _, _, _, _ -> },
    onScanDexStrings: (String) -> Unit = {},
    onLoadXmlEntry: (String) -> Unit = {},
    onBatchPatchXml: (Map<String, String>, Boolean, Boolean, SigningKeyInfo?, String) -> Unit = { _, _, _, _, _ -> },
    onShowMessage: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val str = LocalStrings.current
    val context = LocalContext.current
    var inspectorTab by remember { mutableIntStateOf(0) }
    var compareMode by remember { mutableStateOf(false) }
    var showSignDialog by remember { mutableStateOf(false) }
    var selectedVaultKey by remember { mutableStateOf<SigningKeyInfo?>(null) }
    var keyPassword by remember { mutableStateOf("") }

    val primaryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onInspectApkUri(uri, false)
    }
    val secondaryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onInspectApkUri(uri, true)
    }
    val diagFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderPermissionGranted(uri)
    }
    val diagUnknownSourcesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefreshPermissions()
    }

    var pendingSaveFile by remember { mutableStateOf<File?>(null) }
    val saveApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { destUri ->
        val src = pendingSaveFile
        pendingSaveFile = null
        if (destUri != null && src != null) onSaveApkToUri(src, destUri)
    }

    val report = state.primaryApkReport
    val tabs = listOf("Overview", "Permissions", "Components", "Files", "Signature")

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("apk_tool_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(str.navApkTool, style = MaterialTheme.typography.headlineSmall, color = p.text)
                    Text(tr("AntiSplit M • Compressor • Inspector • Sign • Align"), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
                if (state.apkToolSection == ApkToolSubSection.INSPECTOR) {
                    SoftChip(
                        label = if (compareMode) "Compare On" else "Compare",
                        selected = compareMode,
                        icon = Icons.AutoMirrored.Rounded.CompareArrows,
                        onClick = { compareMode = !compareMode }
                    )
                }
            }
        }

        // Section Switcher Pills: Inspector & Sign | AntiSplit Merger | APK Compressor
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftChip(
                    label = ApkToolSubSection.INSPECTOR.label,
                    selected = state.apkToolSection == ApkToolSubSection.INSPECTOR,
                    icon = Icons.Rounded.VerifiedUser,
                    onClick = { onSelectSection(ApkToolSubSection.INSPECTOR) },
                    modifier = Modifier.testTag("apk_section_inspector")
                )
                SoftChip(
                    label = ApkToolSubSection.ANTISPLIT.label,
                    selected = state.apkToolSection == ApkToolSubSection.ANTISPLIT,
                    icon = Icons.AutoMirrored.Rounded.MergeType,
                    onClick = { onSelectSection(ApkToolSubSection.ANTISPLIT) },
                    modifier = Modifier.testTag("apk_section_antisplit")
                )
                SoftChip(
                    label = ApkToolSubSection.COMPRESSOR.label,
                    selected = state.apkToolSection == ApkToolSubSection.COMPRESSOR,
                    icon = Icons.Rounded.Compress,
                    onClick = { onSelectSection(ApkToolSubSection.COMPRESSOR) },
                    modifier = Modifier.testTag("apk_section_compressor")
                )
                SoftChip(
                    label = ApkToolSubSection.TOOLKIT_FOLDER.label,
                    selected = state.apkToolSection == ApkToolSubSection.TOOLKIT_FOLDER,
                    icon = Icons.Rounded.Build,
                    onClick = { onSelectSection(ApkToolSubSection.TOOLKIT_FOLDER) },
                    modifier = Modifier.testTag("apk_section_toolkit")
                )
            }
        }

        // Diagnostic Error Indicator (always surfaced cleanly when an error occurs)
        if (state.apkDiagnostic != null) {
            item {
                ApkToolDiagnosticIndicatorCard(
                    diagnostic = state.apkDiagnostic,
                    onDismiss = onDismissDiagnostic,
                    onGrantFolder = { diagFolderLauncher.launch(null) },
                    onAllowInstallPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            runCatching {
                                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                diagUnknownSourcesLauncher.launch(intent)
                            }
                        }
                    }
                )
            }
        }

        if (state.isInspectingApk) {
            item {
                TaskLoadingCard(
                    stageLabel = state.apkTaskLabel,
                    detailText = "Running native Java APK engine pipeline & verification...",
                    progressFraction = state.apkTaskProgress
                )
            }
        }

        // Shared Output Folder, Signing Toggle (ON/OFF), & Device Permission Card in AntiSplit & Compressor modes
        if (state.apkToolSection != ApkToolSubSection.INSPECTOR) {
            item {
                ApkToolOutputAndSigningCard(
                    state = state,
                    selectedSigningKey = selectedVaultKey,
                    signingPassword = keyPassword,
                    onSelectSigningKey = { selectedVaultKey = it },
                    onSigningPasswordChange = { keyPassword = it },
                    onToggleSignOutput = onToggleSignOutput,
                    onUpdateSigningSchemes = onUpdateSigningSchemes,
                    onFolderGranted = onFolderPermissionGranted,
                    onRefreshPermissions = onRefreshPermissions
                )
            }
        }

        when (state.apkToolSection) {
            ApkToolSubSection.ANTISPLIT -> {
                item {
                    AntiSplitMergerPanel(
                        state = state,
                        settings = settings,
                        apkRepo = apkRepo,
                        onPickSplitArchiveUri = { uri -> onMergeSplitArchiveUri(uri, selectedVaultKey, keyPassword) },
                        onLoadInstalledApps = onLoadInstalledApps,
                        onMergeInstalledApp = { app -> onMergeInstalledApp(app, selectedVaultKey, keyPassword) },
                        onCompressMergedApk = { mergedFile ->
                            onSelectSection(ApkToolSubSection.COMPRESSOR)
                            onCompressApkFile(mergedFile, selectedVaultKey, keyPassword)
                        },
                        onDownloadApk = onDownloadApkToDownloads,
                        onSaveApkAs = { file ->
                            pendingSaveFile = file
                            saveApkLauncher.launch(file.name)
                        },
                        onInstallApk = onInstallApk,
                        onUpdateSettings = onUpdateSettings,
                        onToggleSignOutput = onToggleSignOutput,
                        onToggleSplitModule = onToggleSplitModule,
                        onConfirmSplitMerge = { onConfirmSplitMerge(selectedVaultKey, keyPassword) },
                        onDismissSplitPicker = onDismissSplitPicker,
                        onShowMessage = onShowMessage
                    )
                }
            }

            ApkToolSubSection.COMPRESSOR -> {
                item {
                    ApkCompressorPanel(
                        state = state,
                        apkRepo = apkRepo,
                        onPickApkToCompressUri = { uri -> onCompressApkUri(uri, selectedVaultKey, keyPassword) },
                        onCompressLoadedApk = { file -> onCompressApkFile(file, selectedVaultKey, keyPassword) },
                        onToggleStripJunk = onToggleStripJunk,
                        onDownloadApk = onDownloadApkToDownloads,
                        onSaveApkAs = { file ->
                            pendingSaveFile = file
                            saveApkLauncher.launch(file.name)
                        },
                        onInstallApk = onInstallApk,
                        onShowMessage = onShowMessage
                    )
                }
            }

            ApkToolSubSection.TOOLKIT_FOLDER -> {
                item {
                    ApkToolkitFolderScreen(
                        state = state,
                        apkRepo = apkRepo,
                        selectedVaultKey = selectedVaultKey,
                        keyPassword = keyPassword,
                        onSelectSigningKey = { selectedVaultKey = it },
                        onSigningPasswordChange = { keyPassword = it },
                        onInspectSelfApk = onInspectSelfApk,
                        onLoadApkFromUri = onLoadToolkitApkUri,
                        onSelectTool = onSelectToolkitTool,
                        onPickQuickEditIcon = onPickQuickEditIcon,
                        onClearQuickEditIcon = onClearQuickEditIcon,
                        onApplyQuickEdit = onApplyQuickEdit,
                        onReloadQuickEdit = onReloadQuickEdit,
                        onSignPrimaryApk = onSignPrimaryApk,
                        onToggleStripJunk = onToggleStripJunk,
                        onOptimizeApk = onOptimizeApk,
                        onRedivideDex = onRedivideDex,
                        onScanDexStrings = onScanDexStrings,
                        onLoadXmlEntry = onLoadXmlEntry,
                        onBatchPatchXml = onBatchPatchXml,
                        onNavigateSigningWizard = onNavigateSigningWizard,
                        onDownloadApk = onDownloadApkToDownloads,
                        onSaveApkAs = { file ->
                            pendingSaveFile = file
                            saveApkLauncher.launch(file.name)
                        },
                        onInstallApk = onInstallApk,
                        onShowMessage = onShowMessage
                    )
                }
            }

            ApkToolSubSection.INSPECTOR -> {
                // Hub Action Bar
                item {
                    GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioPrimaryButton(
                                text = "Inspect This App",
                                icon = Icons.Rounded.Android,
                                onClick = onInspectSelfApk,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("apk_inspect_self_button")
                            )
                            StudioSecondaryButton(
                                text = "Pick APK",
                                icon = Icons.Rounded.FolderOpen,
                                onClick = { primaryPicker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("apk_pick_file_button")
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SoftChip(label = str.buildCenter, selected = false, onClick = onNavigateBuildCenter)
                            SoftChip(label = str.signingKeys, selected = false, icon = Icons.Rounded.VerifiedUser, onClick = onNavigateSigningWizard)
                            if (report != null) {
                                SoftChip(
                                    label = "ZipAlign",
                                    selected = false,
                                    icon = Icons.Rounded.Compress,
                                    onClick = onAlignPrimaryApk,
                                    modifier = Modifier.testTag("apk_zipalign_button")
                                )
                                SoftChip(
                                    label = "Compress",
                                    selected = false,
                                    icon = Icons.Rounded.Compress,
                                    onClick = {
                                        onSelectSection(ApkToolSubSection.COMPRESSOR)
                                        onCompressApkFile(File(report.filePath), selectedVaultKey, keyPassword)
                                    },
                                    modifier = Modifier.testTag("apk_quick_compress_button")
                                )
                                SoftChip(
                                    label = "Sign APK",
                                    selected = false,
                                    icon = Icons.Rounded.Key,
                                    onClick = {
                                        selectedVaultKey = state.signingKeys.firstOrNull()
                                        keyPassword = ""
                                        showSignDialog = true
                                    },
                                    modifier = Modifier.testTag("apk_sign_button")
                                )
                                SoftChip(label = "Extract", selected = false, icon = Icons.Rounded.Unarchive, onClick = onExtractPrimaryApk)
                                SoftChip(
                                    label = "Download APK",
                                    selected = true,
                                    icon = Icons.Rounded.Download,
                                    onClick = {
                                        val src = File(report.filePath)
                                        onDownloadApkToDownloads(src) {
                                            pendingSaveFile = src
                                            saveApkLauncher.launch(src.name)
                                        }
                                    },
                                    modifier = Modifier.testTag("apk_download_button")
                                )
                                SoftChip(
                                    label = "Save As...",
                                    selected = false,
                                    icon = Icons.Rounded.Download,
                                    onClick = {
                                        val src = File(report.filePath)
                                        pendingSaveFile = src
                                        saveApkLauncher.launch(src.name)
                                    }
                                )
                                SoftChip(
                                    label = "Share",
                                    selected = false,
                                    icon = Icons.Rounded.Share,
                                    onClick = {
                                        runCatching {
                                            val intent = apkRepo.createShareApkIntent(File(report.filePath))
                                            context.startActivity(Intent.createChooser(intent, "Share APK"))
                                        }.onFailure { onShowMessage("Share unavailable: ${it.message}", true) }
                                    }
                                )
                                if (report.isValidApk) {
                                    SoftChip(
                                        label = "Install Handoff",
                                        selected = false,
                                        icon = Icons.Rounded.InstallMobile,
                                        onClick = {
                                            val targetFile = File(report.filePath)
                                            if (onInstallApk != null) {
                                                onInstallApk(targetFile)
                                            } else {
                                                apkRepo.launchApkInstaller(context, targetFile).onFailure {
                                                    onShowMessage("System installer unavailable: ${it.message}", true)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.apkError != null && state.apkDiagnostic == null) {
                    item {
                        ErrorStateView(
                            title = "APK Inspection Failed",
                            reason = state.apkError,
                            onRetry = onInspectSelfApk
                        )
                    }
                }

                // Compare Mode Section
                if (compareMode) {
                    item {
                        GlassCard(glowAccent = p.violet, contentPadding = PaddingValues(14.dp)) {
                            Text(tr("Compare Two APKs"), style = MaterialTheme.typography.titleMedium, color = p.text)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                StudioSecondaryButton(
                                    text = report?.fileName?.take(14) ?: "Select Left APK",
                                    onClick = { primaryPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f)
                                )
                                StudioSecondaryButton(
                                    text = state.secondaryApkReport?.fileName?.take(14) ?: "Select Right APK",
                                    onClick = { secondaryPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            state.apkComparison?.let { cmp ->
                                Spacer(Modifier.height(10.dp))
                                val sign = if (cmp.sizeDeltaBytes >= 0) "+" else ""
                                Text(
                                    tr("Size Delta: $sign${formatBytes(cmp.sizeDeltaBytes)} • SHA Match: ${cmp.sha256Match} • Sig Match: ${cmp.signatureMatch}"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.cyan
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    tr("Added: ${cmp.addedFiles.size} • Removed: ${cmp.removedFiles.size} • Modified: ${cmp.modifiedFiles.size}"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.text
                                )
                                if (cmp.addedPermissions.isNotEmpty() || cmp.removedPermissions.isNotEmpty()) {
                                    Text(
                                        "+${tr("Perms")}: ${cmp.addedPermissions.size} | -${tr("Perms")}: ${cmp.removedPermissions.size}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.warning
                                    )
                                }
                            }
                        }
                    }
                }

                if (report == null) {
                    item {
                        EmptyStateView(
                            title = "No APK Loaded",
                            description = "Tap 'Inspect This App' or pick an .apk archive.",
                            actionLabel = "Inspect This App",
                            onAction = onInspectSelfApk
                        )
                    }
                } else {
                    // 5 Inspector Tabs
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            tabs.forEachIndexed { idx, label ->
                                SoftChip(
                                    label = label,
                                    selected = inspectorTab == idx,
                                    onClick = { inspectorTab = idx },
                                    modifier = Modifier.testTag("apk_tab_${label.lowercase()}")
                                )
                            }
                        }
                    }

                    when (inspectorTab) {
                        0 -> item { ApkOverviewTab(report) }
                        1 -> {
                            if (report.permissions.isEmpty()) {
                                item {
                                    GlassCard {
                                        Text(tr("No requested permissions found in AndroidManifest.xml."), color = p.textSecondary)
                                    }
                                }
                            } else {
                                items(report.permissions) { perm ->
                                    GlassCard(contentPadding = PaddingValues(12.dp)) {
                                        Text(perm, style = MaterialTheme.typography.bodyMedium, fontFamily = JetBrainsMonoFontFamily, color = p.text)
                                    }
                                }
                            }
                        }
                        2 -> item { ApkComponentsTab(report) }
                        3 -> {
                            items(report.entries.take(120), key = { it.path }) { entry ->
                                GlassCard(contentPadding = PaddingValues(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(entry.path, style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFontFamily, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${entry.method} • ${formatBytes(entry.uncompressedSize)}", style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
                                        }
                                        StatusPill(
                                            text = if (entry.isAligned) "Aligned" else "Unaligned",
                                            color = if (entry.isAligned) p.success else p.warning
                                        )
                                    }
                                }
                            }
                        }
                        4 -> item { ApkSignatureTab(report) }
                    }
                }
            }
        }

        // Live Execution Console shown whenever logs exist or inside AntiSplit/Compressor
        if (state.apkExecutionLogs.isNotEmpty() || state.apkToolSection != ApkToolSubSection.INSPECTOR) {
            item {
                ApkToolExecutionConsoleCard(
                    logs = state.apkExecutionLogs,
                    onClear = onClearExecutionLogs
                )
            }
        }
    }

    if (showSignDialog && report != null) {
        val schemes = state.apkSigningSchemes
        StudioDialog(
            title = "Sign APK (${schemes.summaryLabel()})",
            onDismiss = { showSignDialog = false },
            confirmText = "Sign & Align",
            onConfirm = {
                val chosenKey = selectedVaultKey
                val pwd = keyPassword
                if (chosenKey != null && pwd.isBlank()) {
                    onShowMessage("Enter password for key '${chosenKey.alias}'.", true)
                } else {
                    showSignDialog = false
                    onSignPrimaryApk(chosenKey, pwd)
                }
            }
        ) {
            Text(
                tr("ZipAligns (4B/4KB) and signs using your selected schemes:"),
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftChip(label = "v1 JAR", selected = schemes.v1, onClick = { onUpdateSigningSchemes(schemes.copy(v1 = !schemes.v1)) })
                SoftChip(label = "v2 Block", selected = schemes.v2, onClick = { onUpdateSigningSchemes(schemes.copy(v2 = !schemes.v2)) })
                SoftChip(label = "v3 Rotation", selected = schemes.v3, onClick = { onUpdateSigningSchemes(schemes.copy(v3 = !schemes.v3)) })
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftChip(
                    label = "Quick Dev EC-P256",
                    selected = selectedVaultKey == null,
                    onClick = { selectedVaultKey = null }
                )
                state.signingKeys.forEach { key ->
                    SoftChip(
                        label = key.alias,
                        selected = selectedVaultKey?.keystoreFileName == key.keystoreFileName,
                        onClick = { selectedVaultKey = key }
                    )
                }
            }
            if (selectedVaultKey != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = keyPassword,
                    onValueChange = { keyPassword = it },
                    label = { Text(tr("Password for ${selectedVaultKey?.alias}")) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ApkOverviewTab(report: ApkInspectionReport) {
    val p = StudioTheme.palette
    val clipboard = LocalClipboardManager.current
    val sdkCompat = remember(report.minSdk, report.targetSdk) {
        ApkToolRepository.assessSdkCompatibility(report.minSdk, report.targetSdk)
    }
    GlassCard(contentPadding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(report.fileName, style = MaterialTheme.typography.titleLarge, color = p.text)
                Text(report.packageName, style = MaterialTheme.typography.bodyMedium, color = p.cyan)
            }
            StatusPill(
                text = if (report.isValidApk) "Valid APK" else "Archive",
                color = if (report.isValidApk) p.success else p.warning
            )
        }
        Spacer(Modifier.height(10.dp))
        StatusPill(
            text = sdkCompat.statusLabel,
            color = if (sdkCompat.isInstallableOnDevice) p.success else p.error
        )
        Spacer(Modifier.height(4.dp))
        Text(tr(sdkCompat.guidance), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        Spacer(Modifier.height(10.dp))
        InfoKV("Version", "${report.versionName} (${tr("code")} ${report.versionCode})")
        InfoKV("SDK", "minSdk ${report.minSdk ?: "?"} • targetSdk ${report.targetSdk ?: "?"}")
        InfoKV("Size", "${formatBytes(report.sizeBytes)} (${report.entries.size} ${tr("files")})")
        InfoKV("DEX / ABIs", "${report.dexCount} DEX • ${report.abis.ifEmpty { listOf("universal") }.joinToString(", ")}")
        InfoKV("ZipAlign", if (report.isZipAligned) tr("Verified") else tr("Unaligned STORED entries"))
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Cryptographic Hashes"), style = MaterialTheme.typography.titleSmall, color = p.text)
            SoftChip(
                label = "Copy SHA-256",
                selected = false,
                onClick = { clipboard.setText(AnnotatedString(report.sha256)) }
            )
        }
        Spacer(Modifier.height(4.dp))
        Text("SHA-256: ${report.sha256}", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.textSecondary)
        Text("SHA-1:   ${report.sha1}", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.textSecondary)
        Text("MD5:     ${report.md5}", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.textSecondary)
        if (report.parseNotes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            report.parseNotes.forEach { note ->
                Text("• ${tr(note)}", style = MaterialTheme.typography.bodySmall, color = p.warning)
            }
        }
    }
}

@Composable
private fun ApkComponentsTab(report: ApkInspectionReport) {
    val p = StudioTheme.palette
    GlassCard(contentPadding = PaddingValues(16.dp)) {
        ComponentGroup("Activities", report.activities)
        Spacer(Modifier.height(10.dp))
        ComponentGroup("Services", report.services)
        Spacer(Modifier.height(10.dp))
        ComponentGroup("Receivers", report.receivers)
        Spacer(Modifier.height(10.dp))
        ComponentGroup("Providers", report.providers)
        if (report.activities.isEmpty() && report.services.isEmpty() && report.receivers.isEmpty() && report.providers.isEmpty()) {
            Text(tr("No exported/declared manifest components parsed."), color = p.textSecondary)
        }
    }
}

@Composable
private fun ComponentGroup(title: String, items: List<String>) {
    val p = StudioTheme.palette
    Text("${tr(title)} (${items.size})", style = MaterialTheme.typography.titleSmall, color = p.cyan)
    items.take(20).forEach { c ->
        Text("• $c", style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFontFamily, color = p.text)
    }
}

@Composable
private fun ApkSignatureTab(report: ApkInspectionReport) {
    val p = StudioTheme.palette
    GlassCard(
        glowAccent = if (report.isVerifiedSignature) p.success else p.warning,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VerificationCheckCanvas(verified = report.isVerifiedSignature, size = 44.dp)
            Column {
                Text(
                    tr(if (report.isVerifiedSignature) "Signature Verified" else "Unsigned / Unverified"),
                    style = MaterialTheme.typography.titleMedium,
                    color = p.text
                )
                Text(
                    report.signatureSchemes.ifEmpty { listOf(tr("No signature schemes found")) }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        report.signingCerts.forEach { cert ->
            Text("${tr("Subject:")} ${cert.subject}", style = MaterialTheme.typography.bodySmall, color = p.text)
            Text("${tr("Algorithm:")} ${cert.algorithm}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            Text("SHA-256: ${cert.sha256Fingerprint}", style = MaterialTheme.typography.labelSmall, color = p.cyan)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun InfoKV(label: String, value: String) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(tr(label), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = p.text)
    }
}
