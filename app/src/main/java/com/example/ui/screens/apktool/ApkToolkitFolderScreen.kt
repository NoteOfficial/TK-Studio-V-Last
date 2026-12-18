package com.example.ui.screens.apktool

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ApkToolRepository
import com.example.data.TechnicalLtrText
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.data.tr
import com.example.model.ApkToolkitTool
import com.example.model.SigningKeyInfo
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File

@Composable
fun ApkToolkitFolderScreen(
    state: StudioUiState,
    apkRepo: ApkToolRepository,
    selectedVaultKey: SigningKeyInfo? = null,
    keyPassword: String = "",
    onSelectSigningKey: (SigningKeyInfo?) -> Unit = {},
    onSigningPasswordChange: (String) -> Unit = {},
    onInspectSelfApk: () -> Unit,
    onLoadApkFromUri: (Uri) -> Unit,
    onSelectTool: (ApkToolkitTool?) -> Unit,
    onPickQuickEditIcon: (Uri) -> Unit,
    onClearQuickEditIcon: () -> Unit,
    onApplyQuickEdit: (BinaryXmlEditorEngine.QuickEditSpec, Boolean, SigningKeyInfo?, String, String) -> Unit,
    onReloadQuickEdit: () -> Unit = {},
    onSignPrimaryApk: (SigningKeyInfo?, String) -> Unit,
    onToggleStripJunk: (Boolean) -> Unit,
    onOptimizeApk: (Boolean, Boolean, SigningKeyInfo?, String) -> Unit,
    onRedivideDex: (Boolean, Boolean, Boolean, SigningKeyInfo?, String) -> Unit,
    onScanDexStrings: (String) -> Unit,
    onLoadXmlEntry: (String) -> Unit,
    onBatchPatchXml: (Map<String, String>, Boolean, Boolean, SigningKeyInfo?, String) -> Unit,
    onNavigateSigningWizard: () -> Unit,
    onDownloadApk: (File, () -> Unit) -> Unit,
    onSaveApkAs: (File) -> Unit,
    onInstallApk: ((File) -> Unit)?,
    onShowMessage: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onLoadApkFromUri(uri)
    }

    val activeTool = state.activeToolkitTool
    BackHandler(enabled = activeTool != null) {
        onSelectTool(null)
    }

    val loadedReport = state.primaryApkReport
    val quickEditData = state.quickEditData

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_toolkit_folder_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Target APK Header Bar
        GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (activeTool == null) tr("APK Studio Tools Folder") else tr(activeTool.label),
                        style = MaterialTheme.typography.titleMedium,
                        color = p.text
                    )
                    if (loadedReport != null) {
                        TechnicalLtrText(
                            text = "${loadedReport.fileName} (${loadedReport.packageName})",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.cyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            tr("No APK loaded yet — tap 'Inspect Self' or 'Pick APK' to edit, clone, or analyze."),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                }
                if (activeTool != null) {
                    SoftChip(
                        label = "Back to Tools",
                        selected = true,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        onClick = { onSelectTool(null) },
                        modifier = Modifier.testTag("toolkit_back_to_folder_btn")
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioPrimaryButton(
                    text = tr("Inspect Self"),
                    icon = Icons.Rounded.Android,
                    onClick = onInspectSelfApk,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("toolkit_inspect_self_btn")
                )
                StudioSecondaryButton(
                    text = "Pick APK",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = {
                        apkPicker.launch(
                            arrayOf("application/vnd.android.package-archive", "application/zip", "*/*")
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("toolkit_pick_apk_btn")
                )
            }
        }

        if (activeTool == null) {
            Text(
                tr("Tap any tool below to open its full interactive workspace"),
                style = MaterialTheme.typography.labelMedium,
                color = p.textSecondary
            )
            val rows = ApkToolkitTool.entries.chunked(2)
            rows.forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { tool ->
                        ToolkitFolderTile(
                            tool = tool,
                            enabled = loadedReport != null,
                            onClick = {
                                if (loadedReport == null) {
                                    onShowMessage("Load an APK first using Inspect Self or Pick APK.", true)
                                } else {
                                    onSelectTool(tool)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            if (loadedReport == null) {
                GlassCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        tr("No APK loaded yet — tap 'Inspect Self' or 'Pick APK' to edit, clone, or analyze."),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
            } else {
                when (activeTool) {
                    ApkToolkitTool.QUICK_EDIT -> {
                        if (quickEditData != null) {
                            ApkQuickEditPanel(
                                data = quickEditData,
                                customIconFile = state.quickEditCustomIconFile,
                                signingKeys = state.signingKeys,
                                signEnabled = state.apkSignOutputEnabled,
                                sharedSelectedKey = selectedVaultKey,
                                sharedPassword = keyPassword,
                                onSelectSharedKey = onSelectSigningKey,
                                onSharedPasswordChange = onSigningPasswordChange,
                                onPickCustomIcon = onPickQuickEditIcon,
                                onClearCustomIcon = onClearQuickEditIcon,
                                onNavigateSigningWizard = onNavigateSigningWizard,
                                onCancel = { onSelectTool(null) },
                                onSave = { spec, sign, key, pwd ->
                                    onApplyQuickEdit(spec, sign, key, pwd, "edited")
                                },
                                onShowMessage = onShowMessage
                            )
                        } else {
                            QuickEditLoadingCard(
                                errorText = state.apkError,
                                onRetry = onReloadQuickEdit
                            )
                        }
                    }

                    ApkToolkitTool.CLONE_APK -> {
                        if (quickEditData != null) {
                            ApkCloneToolPanel(
                                data = quickEditData,
                                signingKeys = state.signingKeys,
                                signEnabled = state.apkSignOutputEnabled,
                                selectedKey = selectedVaultKey,
                                password = keyPassword,
                                onSelectKey = onSelectSigningKey,
                                onPasswordChange = onSigningPasswordChange,
                                onCloneSave = { spec, sign, key, pwd ->
                                    onApplyQuickEdit(spec, sign, key, pwd, "cloned")
                                },
                                onShowMessage = onShowMessage
                            )
                        } else {
                            QuickEditLoadingCard(
                                errorText = state.apkError,
                                onRetry = onReloadQuickEdit
                            )
                        }
                    }

                    ApkToolkitTool.SIGN_APK -> {
                        ApkSignToolPanel(
                            loadedApkName = loadedReport.fileName,
                            isSigned = loadedReport.isVerifiedSignature,
                            signingKeys = state.signingKeys,
                            selectedKey = selectedVaultKey,
                            password = keyPassword,
                            onSelectKey = onSelectSigningKey,
                            onPasswordChange = onSigningPasswordChange,
                            onSignApk = onSignPrimaryApk,
                            onShowMessage = onShowMessage
                        )
                    }

                    ApkToolkitTool.OPTIMIZE_APK -> {
                        ApkOptimizeResourcesPanel(
                            loadedApkName = loadedReport.fileName,
                            stripJunk = state.apkStripJunkEnabled,
                            signEnabled = state.apkSignOutputEnabled,
                            signingKeys = state.signingKeys,
                            selectedKey = selectedVaultKey,
                            password = keyPassword,
                            onSelectKey = onSelectSigningKey,
                            onPasswordChange = onSigningPasswordChange,
                            onToggleStripJunk = onToggleStripJunk,
                            onOptimize = onOptimizeApk,
                            onShowMessage = onShowMessage
                        )
                    }

                    ApkToolkitTool.DEX_REDIVISION -> {
                        ApkDexRedivisionPanel(
                            report = state.dexToolkitReport,
                            signEnabled = state.apkSignOutputEnabled,
                            signingKeys = state.signingKeys,
                            selectedKey = selectedVaultKey,
                            password = keyPassword,
                            onSelectKey = onSelectSigningKey,
                            onPasswordChange = onSigningPasswordChange,
                            onRedivide = onRedivideDex,
                            onShowMessage = onShowMessage
                        )
                    }

                    ApkToolkitTool.DEX_INSPECT_STRINGS -> {
                        ApkDexStringsAndAuditPanel(
                            report = state.dexToolkitReport,
                            onScanDex = onScanDexStrings
                        )
                    }

                    ApkToolkitTool.XML_BATCH_EDIT -> {
                        ApkXmlBatchEditPanel(
                            xmlEntries = state.apkXmlEntries,
                            selectedStrings = state.selectedXmlEntryStrings,
                            signEnabled = state.apkSignOutputEnabled,
                            signingKeys = state.signingKeys,
                            selectedKey = selectedVaultKey,
                            password = keyPassword,
                            onSelectKey = onSelectSigningKey,
                            onPasswordChange = onSigningPasswordChange,
                            onLoadXmlEntry = onLoadXmlEntry,
                            onBatchPatch = onBatchPatchXml,
                            onShowMessage = onShowMessage
                        )
                    }

                    ApkToolkitTool.MANIFEST_FLAGS -> {
                        if (quickEditData != null) {
                            ApkManifestFlagsPanel(
                                data = quickEditData,
                                signEnabled = state.apkSignOutputEnabled,
                                signingKeys = state.signingKeys,
                                selectedKey = selectedVaultKey,
                                password = keyPassword,
                                onSelectKey = onSelectSigningKey,
                                onPasswordChange = onSigningPasswordChange,
                                onApplyFlags = { spec, sign, key, pwd ->
                                    onApplyQuickEdit(spec, sign, key, pwd, "flags")
                                },
                                onShowMessage = onShowMessage
                            )
                        } else {
                            QuickEditLoadingCard(
                                errorText = state.apkError,
                                onRetry = onReloadQuickEdit
                            )
                        }
                    }
                }
            }

            state.apkModReport?.let { modRep ->
                ApkModOperationResultCard(
                    report = modRep,
                    apkRepo = apkRepo,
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
    }
}

@Composable
private fun QuickEditLoadingCard(
    errorText: String? = null,
    onRetry: () -> Unit
) {
    val p = StudioTheme.palette
    GlassCard(glowAccent = if (errorText.isNullOrBlank()) p.cyan else p.error, contentPadding = PaddingValues(14.dp)) {
        Text(
            text = if (errorText.isNullOrBlank()) {
                tr("Parsing AndroidManifest.xml for editing...")
            } else {
                tr("Manifest parse failed")
            },
            style = MaterialTheme.typography.titleSmall,
            color = if (errorText.isNullOrBlank()) p.text else p.error
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = errorText?.takeIf { it.isNotBlank() }
                ?: tr("If manifest metadata did not finish loading, tap Reload Manifest below."),
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary
        )
        Spacer(Modifier.height(10.dp))
        StudioSecondaryButton(
            text = "Reload Manifest",
            icon = Icons.Rounded.Android,
            onClick = onRetry,
            modifier = Modifier.testTag("toolkit_reload_manifest_btn")
        )
    }
}

@Composable
private fun ToolkitFolderTile(
    tool: ApkToolkitTool,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val (icon, accent) = toolIconAndAccent(tool, p.primary, p.cyan, p.violet, p.success, p.warning)
    GlassCard(
        glowAccent = if (enabled) accent else p.border,
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("apk_tool_tile_${tool.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = tr(tool.label),
                tint = accent,
                modifier = Modifier.size(24.dp)
            )
            StatusPill(
                text = if (enabled) "Open" else "Pick APK",
                color = if (enabled) accent else p.textSecondary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = tr(tool.label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = tool.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = p.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun toolIconAndAccent(
    tool: ApkToolkitTool,
    primary: Color,
    cyan: Color,
    violet: Color,
    success: Color,
    warning: Color
): Pair<ImageVector, Color> = when (tool) {
    ApkToolkitTool.QUICK_EDIT -> Icons.Rounded.Edit to cyan
    ApkToolkitTool.CLONE_APK -> Icons.Rounded.ContentCopy to primary
    ApkToolkitTool.SIGN_APK -> Icons.Rounded.Key to success
    ApkToolkitTool.OPTIMIZE_APK -> Icons.Rounded.AutoFixHigh to violet
    ApkToolkitTool.DEX_REDIVISION -> Icons.Rounded.Code to cyan
    ApkToolkitTool.DEX_INSPECT_STRINGS -> Icons.Rounded.Search to warning
    ApkToolkitTool.XML_BATCH_EDIT -> Icons.Rounded.Tune to primary
    ApkToolkitTool.MANIFEST_FLAGS -> Icons.Rounded.Shield to success
}
