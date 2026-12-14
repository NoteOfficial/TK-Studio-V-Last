package com.example.ui.screens.apktool

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ApkToolRepository
import com.example.data.TechnicalLtrText
import com.example.data.tr
import com.example.model.ApkCompressReport
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File
import java.util.Locale

@Composable
fun ApkCompressorPanel(
    state: StudioUiState,
    apkRepo: ApkToolRepository,
    onPickApkToCompressUri: (Uri) -> Unit,
    onCompressLoadedApk: (File) -> Unit,
    onToggleStripJunk: (Boolean) -> Unit,
    onDownloadApk: (File, () -> Unit) -> Unit,
    onSaveApkAs: (File) -> Unit,
    onInstallApk: ((File) -> Unit)?,
    onShowMessage: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickApkToCompressUri(uri)
    }

    val loadedApk = state.primaryApkReport?.let { File(it.filePath) }?.takeIf { it.isFile }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_compressor_panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(glowAccent = p.violet, contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Maximum Safe APK Size Compressor"), style = MaterialTheme.typography.titleMedium, color = p.text)
                    Text(
                        tr("Recompresses DEX, assets, XML & strips junk safely while keeping resources.arsc & .so aligned"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
                StatusPill(text = "Deflate L9", color = p.violet)
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Strip Junk & Temp Metadata"), style = MaterialTheme.typography.labelLarge, color = p.text)
                    Text(
                        tr("Removes __MACOSX, .DS_Store, proguard maps & stale signatures cleanly"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
                SoftSwitch(
                    checked = state.apkStripJunkEnabled,
                    onCheckedChange = onToggleStripJunk,
                    modifier = Modifier.testTag("compressor_strip_junk_switch")
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioPrimaryButton(
                    text = "Pick APK to Compress",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("compressor_pick_apk_button")
                )
                if (loadedApk != null) {
                    StudioSecondaryButton(
                        text = "Compress Loaded",
                        icon = Icons.Rounded.Compress,
                        onClick = { onCompressLoadedApk(loadedApk) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("compressor_run_loaded_button")
                    )
                }
            }
        }

        state.apkCompressReport?.let { rep ->
            ApkCompressionStatsCard(
                report = rep,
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

@Composable
private fun ApkCompressionStatsCard(
    report: ApkCompressReport,
    apkRepo: ApkToolRepository,
    onDownload: (File, () -> Unit) -> Unit,
    onSaveAs: (File) -> Unit,
    onInstall: (File) -> Unit,
    onShowMessage: (String, Boolean) -> Unit
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    val outFile = File(report.outputFilePath)
    val savedSign = if (report.savedBytes >= 0) "" else "+"

    GlassCard(
        glowAccent = p.success,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("apk_compression_stats_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Compression Report"), style = MaterialTheme.typography.titleMedium, color = p.text)
                TechnicalLtrText(
                    text = report.outputFileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.cyan
                )
            }
            StatusPill(
                text = String.format(Locale.US, "Saved %.1f%%", report.savedPercent),
                color = if (report.savedBytes > 0) p.success else p.cyan
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "${tr("Original Size:")} ${formatBytes(report.originalBytes)}  →  ${tr("Compressed Size:")} ${formatBytes(report.compressedBytes)}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = p.text
        )
        Text(
            text = "${tr("Space Saved:")} $savedSign${formatBytes(report.savedBytes)} • ${tr("Kept:")} ${report.entriesKept} • ${tr("Stripped:")} ${report.entriesStripped}",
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
            StatusPill(
                text = if (report.integrityVerified) "Integrity Verified" else "Check Failed",
                color = if (report.integrityVerified) p.success else p.error
            )
            StatusPill(
                text = if (report.zipAligned) "ZipAligned" else "Unaligned",
                color = if (report.zipAligned) p.cyan else p.warning
            )
            StatusPill(
                text = if (report.signed) "Signed v1+v2" else "Unsigned",
                color = if (report.signed) p.success else p.warning
            )
        }

        report.savedToPublicLabel?.let { savedPath ->
            Spacer(Modifier.height(6.dp))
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
                label = "Download",
                selected = true,
                icon = Icons.Rounded.Download,
                onClick = { onDownload(outFile) { onSaveAs(outFile) } }
            )
            SoftChip(
                label = "Save As...",
                selected = false,
                icon = Icons.Rounded.VerifiedUser,
                onClick = { onSaveAs(outFile) }
            )
            SoftChip(
                label = "Share",
                selected = false,
                icon = Icons.Rounded.Share,
                onClick = {
                    runCatching {
                        val share = apkRepo.createShareApkIntent(outFile)
                        context.startActivity(Intent.createChooser(share, "Share Compressed APK"))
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
