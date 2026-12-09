package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.ApkToolRepository
import com.example.data.LocalStrings
import com.example.model.AutoBuildProposal
import com.example.model.BuildRecord
import com.example.model.BuildRepairProposal
import com.example.model.BuildReportFormat
import com.example.model.NativeCompatibilityReport
import com.example.model.WebWrapperPreview
import com.example.ui.components.GlassCard
import com.example.ui.components.ScannerBeamBar
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioBrandMark
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

@Composable
fun AutoBuildPlanDialog(
    proposal: AutoBuildProposal,
    onDismiss: () -> Unit,
    onConfirmAndBuild: () -> Unit
) {
    val p = StudioTheme.palette
    StudioDialog(
        title = "Auto Build Plan & Config Diff",
        onDismiss = onDismiss,
        confirmText = "Confirm & Build",
        onConfirm = onConfirmAndBuild
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                text = proposal.targetArtifactLabel,
                color = if (proposal.canCompileBinaryApkLocally) p.success else p.cyan
            )
            Text(proposal.summaryNote, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            if (proposal.diffItems.isEmpty()) {
                Text("No configuration overrides needed; existing manifest & config match target.", style = MaterialTheme.typography.bodySmall, color = p.success)
            } else {
                Text("Proposed Changes (${proposal.diffItems.size}):", style = MaterialTheme.typography.titleSmall, color = p.text)
                proposal.diffItems.forEach { d ->
                    Text(
                        "• ${d.setting}: '${d.currentValue}' → '${d.proposedValue}' (${d.reason})",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = p.cyan
                    )
                }
            }
        }
    }
}

@Composable
fun WebWrapperPreviewDialog(
    preview: WebWrapperPreview,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    var tab by remember { mutableIntStateOf(0) }
    StudioDialog(
        title = "Web-to-APK Wrapper Preview",
        onDismiss = onDismiss,
        confirmText = "Close",
        onConfirm = onDismiss
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SoftChip("MainActivity.kt", tab == 0, onClick = { tab = 0 })
                SoftChip("Manifest.xml", tab == 1, onClick = { tab = 1 })
                SoftChip("Security & Limits", tab == 2, onClick = { tab = 2 })
            }
            when (tab) {
                0 -> Text(
                    preview.generatedKotlin,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = p.cyan
                )
                1 -> Text(
                    preview.generatedManifest,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = p.text
                )
                else -> {
                    Text("Hardened WebView Defaults:", style = MaterialTheme.typography.titleSmall, color = p.success)
                    preview.securityDefaults.forEach { sec ->
                        Text("✓ $sec", style = MaterialTheme.typography.bodySmall, color = p.text)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Framework & Runtime Scope:", style = MaterialTheme.typography.titleSmall, color = p.warning)
                    preview.frameworkLimitations.forEach { lim ->
                        Text("• $lim", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                    if (preview.missingAssets.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Missing Local Asset Refs:", style = MaterialTheme.typography.titleSmall, color = p.error)
                        preview.missingAssets.forEach { ref ->
                            Text("✗ $ref", style = MaterialTheme.typography.labelSmall, color = p.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NativeCompatDialog(
    report: NativeCompatibilityReport,
    onApplySafeRepair: () -> Unit,
    onOpenToolchain: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    StudioDialog(
        title = "Native Android Compatibility",
        onDismiss = onDismiss,
        confirmText = if (report.canSafeRepairManifest) "Apply Safe Manifest Repair" else "Open Toolchain",
        onConfirm = {
            if (report.canSafeRepairManifest) onApplySafeRepair() else onOpenToolchain()
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                text = if (report.isLocallyCompilable) "On-Device APK Ready" else "GitHub CI Recommended",
                color = if (report.isLocallyCompilable) p.success else p.warning
            )
            Text(report.recommendation, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            if (report.missingToolchainItems.isNotEmpty()) {
                Text(
                    "Missing SDK Binaries: ${report.missingToolchainItems.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = p.warning
                )
            }
            if (report.detectedPlugins.isNotEmpty()) {
                Text(
                    "Gradle Plugins (${report.detectedPlugins.size}): ${report.detectedPlugins.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.cyan
                )
            }
            if (report.issues.isNotEmpty()) {
                Text("Diagnostics (${report.issues.size}):", style = MaterialTheme.typography.titleSmall, color = p.text)
                report.issues.forEach { iss ->
                    val col = when (iss.severity) {
                        "BLOCKING" -> p.error
                        "WARNING" -> p.warning
                        else -> p.textSecondary
                    }
                    val loc = iss.line?.let { "${iss.file}:$it" } ?: iss.file
                    Text(
                        "[${iss.severity}] $loc — ${iss.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = col
                    )
                }
            }
            if (report.canSafeRepairManifest) {
                Text(
                    "Safe Repair creates a timestamped .bak backup before adding android:exported or disabling cleartext traffic.",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.success
                )
            }
            StudioSecondaryButton(text = "Inspect Toolchain & SDK", onClick = onOpenToolchain)
        }
    }
}

@Composable
fun BuildReportDialog(
    record: BuildRecord,
    onExport: (BuildReportFormat) -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    StudioDialog(
        title = "Build Report #${record.reportId}",
        onDismiss = onDismiss,
        confirmText = "Done",
        onConfirm = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${record.projectName} • ${record.mode.label} • ${record.profile.label}",
                style = MaterialTheme.typography.titleSmall,
                color = p.text
            )
            Text(
                "Status: ${record.stage.label} (${record.durationMs}ms) • Artifact: ${record.artifactKind}",
                style = MaterialTheme.typography.bodySmall,
                color = if (record.success) p.success else p.error
            )
            record.errorCode?.let { code ->
                Text(
                    "Error: $code at ${record.failedStage ?: "Pipeline"} ${record.sourceLocation?.let { "($it)" } ?: ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.error
                )
            }
            Text("Export Redacted Report:", style = MaterialTheme.typography.labelLarge, color = p.cyan)
            BuildReportFormat.entries.forEach { fmt ->
                StudioSecondaryButton(
                    text = "Export ${fmt.label}",
                    onClick = { onExport(fmt) }
                )
            }
        }
    }
}

@Composable
fun BuildSigningUnlockDialog(
    alias: String,
    onDismiss: () -> Unit,
    onUnlockAndBuild: (String) -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    StudioDialog(
        title = "Unlock Signing Key '$alias'",
        onDismiss = onDismiss,
        confirmText = "Sign & Build",
        onConfirm = { onUnlockAndBuild(pwd) }
    ) {
        Text(
            "Enter keystore password in memory for this build only. Password is never saved to build logs or reports.",
            style = MaterialTheme.typography.bodySmall,
            color = StudioTheme.palette.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pwd,
            onValueChange = { pwd = it },
            label = { Text("Keystore Password") },
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (visible) "Hide password" else "Show password"
                    )
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun androidSdkDisplayLabel(api: Int): String {
    val androidVer = when (api) {
        21 -> "Android 5"
        22 -> "Android 5.1"
        23 -> "Android 6"
        24 -> "Android 7"
        25 -> "Android 7.1"
        26 -> "Android 8"
        27 -> "Android 8.1"
        28 -> "Android 9"
        29 -> "Android 10"
        30 -> "Android 11"
        31 -> "Android 12"
        32 -> "Android 12L"
        33 -> "Android 13"
        34 -> "Android 14"
        35 -> "Android 15"
        36 -> "Android 16"
        else -> "Android API $api"
    }
    return "$androidVer (API $api)"
}

@Composable
private fun rememberApkIconBitmap(apkFile: File): ImageBitmap? {
    val iconState by produceState<ImageBitmap?>(initialValue = null, key1 = apkFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ZipFile(apkFile).use { zip ->
                    val entry = zip.getEntry("res/mipmap-xxxhdpi-v4/ic_launcher.png")
                        ?: zip.entries().asSequence().firstOrNull { ze ->
                            !ze.isDirectory &&
                                ze.name.endsWith(".png", ignoreCase = true) &&
                                ze.name.contains("ic_launcher")
                        }
                    entry?.let { ze ->
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                }
            }.getOrNull()
        }
    }
    return iconState
}

@Composable
fun BuildCompletedDialog(
    record: BuildRecord,
    savedPublicPath: String?,
    isDownloading: Boolean = false,
    downloadError: String? = null,
    apkRepo: ApkToolRepository,
    onSaveAs: (File) -> Unit,
    onDownloadToDownloads: (File) -> Unit,
    onInspectApk: (File) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    val str = LocalStrings.current
    val context = LocalContext.current
    val outFile = record.outputPath?.let { File(it) }?.takeIf { it.exists() } ?: return
    val isApk = outFile.extension.equals("apk", ignoreCase = true)
    val apkIcon = if (isApk) rememberApkIconBitmap(outFile) else null

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            cornerRadius = 22.dp,
            glowAccent = p.primary,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("build_completed_dialog")
        ) {
            // MT-style Top Header: Rounded App Icon + App Name + Version Name + subtle Share button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.elevated)
                        .border(1.dp, p.border, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (apkIcon != null) {
                        Image(
                            bitmap = apkIcon,
                            contentDescription = record.appName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        StudioBrandMark(size = 44.dp)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.appName.ifBlank { record.projectName },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = record.versionName.ifBlank { "1.0.0" },
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(apkRepo.createShareApkIntent(outFile), "Share ${outFile.name}")
                            )
                        }.onFailure { err ->
                            onShowMessage("Share unavailable: ${err.message}")
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("dialog_share_apk_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share APK",
                        tint = p.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Aligned 2-column Metadata Table
            val isAab = outFile.extension.equals("aab", ignoreCase = true)
            val secondaryAab = record.secondaryOutputPath?.let { File(it) }?.takeIf { it.exists() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ApkSpecRow("Package name", record.packageId.ifBlank { "com.tkofficial.app" }, p.textSecondary, p.text)
                ApkSpecRow("Format", if (secondaryAab != null) "APK + AAB" else outFile.extension.uppercase(), p.textSecondary, p.cyan, boldValue = true)
                ApkSpecRow("Version code", record.versionCode.toString(), p.textSecondary, p.text)
                ApkSpecRow("File size", formatBytes(outFile.length()), p.textSecondary, p.text)
                ApkSpecRow("Signature", if (isAab) "JAR v1 Verified" else "v1+v2 Verified", p.textSecondary, p.success, boldValue = true)
                ApkSpecRow("Signing key", record.signingAlias.ifBlank { "TK Studio Debug Key" }, p.textSecondary, p.text)
                ApkSpecRow("Target SDK", androidSdkDisplayLabel(record.targetSdk), p.textSecondary, p.text)
                ApkSpecRow("Minimum SDK", androidSdkDisplayLabel(record.minSdk), p.textSecondary, p.text)
            }

            if (isDownloading || savedPublicPath != null || downloadError != null) {
                Spacer(Modifier.height(12.dp))
                val statusTint = when {
                    downloadError != null -> p.error
                    savedPublicPath != null -> p.success
                    else -> p.cyan
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(statusTint.copy(alpha = 0.14f))
                        .border(1.dp, statusTint.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            isDownloading -> "Saving ${outFile.name} to device Downloads..."
                            savedPublicPath != null -> "Saved to $savedPublicPath"
                            else -> downloadError ?: "Download error"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = statusTint,
                        modifier = Modifier.weight(1f)
                    )
                    if (downloadError != null) {
                        TextButton(
                            onClick = { onSaveAs(outFile) },
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Text("Save As", color = p.cyan, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Bottom Action Row: DOWNLOAD (left)   VIEW/SAVE   INSTALL/AAB (right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    enabled = !isDownloading,
                    onClick = { onDownloadToDownloads(outFile) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("dialog_download_apk_button")
                ) {
                    Text(
                        text = when {
                            isDownloading -> "..."
                            savedPublicPath != null -> str.downloadedLabel.uppercase()
                            else -> str.downloadLabel.uppercase()
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (savedPublicPath != null) p.success else p.cyan
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (secondaryAab != null) {
                        TextButton(
                            enabled = !isDownloading,
                            onClick = { onDownloadToDownloads(secondaryAab) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("dialog_download_aab_button")
                        ) {
                            Text(
                                text = "AAB",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = p.cyan
                            )
                        }
                    }
                    if (isApk) {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onInspectApk(outFile)
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("dialog_inspect_apk_button")
                        ) {
                            Text(
                                text = str.inspectLabel.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = p.cyan
                            )
                        }
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(apkRepo.createInstallHandoffIntent(outFile))
                                }.onFailure { err ->
                                    onShowMessage("System installer failed: ${err.message}")
                                }
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("dialog_install_apk_button")
                        ) {
                            Text(
                                text = str.installLabel.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = p.primary
                            )
                        }
                    } else {
                        TextButton(
                            onClick = { onSaveAs(outFile) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(
                                text = "SAVE AS",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = p.cyan
                            )
                        }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(
                            text = "CLOSE",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = p.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkSpecRow(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
    boldValue: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = labelColor,
            modifier = Modifier.width(108.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (boldValue) FontWeight.SemiBold else FontWeight.Normal,
            color = valueColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun AutoFixBuildErrorDialog(
    proposal: BuildRepairProposal,
    isRepairing: Boolean,
    onToggleIssue: (String) -> Unit,
    onConfirmOk: () -> Unit,
    onCancelNo: () -> Unit
) {
    val p = StudioTheme.palette
    Dialog(onDismissRequest = onCancelNo) {
        GlassCard(
            cornerRadius = 24.dp,
            glowAccent = p.warning,
            contentPadding = PaddingValues(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("autofix_build_dialog")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Auto Fix", tint = p.cyan)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Fix Build Errors", style = MaterialTheme.typography.titleLarge, color = p.text)
                    Text(proposal.projectName, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
                StatusPill(proposal.buildErrorCode, p.warning)
            }
            Spacer(Modifier.height(10.dp))
            ScannerBeamBar(isScanning = isRepairing)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Found ${proposal.issues.size} fixable issue(s). Select fixes and tap OK to repair & rebuild:",
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                proposal.issues.forEach { issue ->
                    val loc = issue.line?.let { "${issue.filePath}:$it" } ?: issue.filePath
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.elevated.copy(alpha = 0.7f))
                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                            .clickable { onToggleIssue(issue.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Checkbox(
                            checked = issue.selected,
                            onCheckedChange = { onToggleIssue(issue.id) },
                            colors = CheckboxDefaults.colors(checkedColor = p.primary, uncheckedColor = p.textSecondary)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = loc,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = p.cyan
                            )
                            Text(issue.problem, style = MaterialTheme.typography.bodySmall, color = p.text)
                            Text("Fix: ${issue.fixSummary}", style = MaterialTheme.typography.labelSmall, color = p.success)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioSecondaryButton(
                    text = "NO",
                    onClick = onCancelNo,
                    enabled = !isRepairing,
                    modifier = Modifier.testTag("autofix_no_button")
                )
                Spacer(Modifier.width(10.dp))
                StudioPrimaryButton(
                    text = "OK",
                    onClick = onConfirmOk,
                    enabled = !isRepairing && proposal.issues.any { it.selected },
                    modifier = Modifier.testTag("autofix_ok_button")
                )
            }
        }
    }
}

