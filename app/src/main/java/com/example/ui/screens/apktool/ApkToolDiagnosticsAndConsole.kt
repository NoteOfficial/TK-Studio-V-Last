package com.example.ui.screens.apktool

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.TechnicalLtrText
import com.example.data.tr
import com.example.model.ApkToolDiagnostic
import com.example.model.ApkToolLogLine
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import com.example.ui.components.GlassCard
import com.example.ui.components.NeuSurfaceCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ApkToolDiagnosticIndicatorCard(
    diagnostic: ApkToolDiagnostic?,
    onDismiss: () -> Unit,
    onGrantFolder: () -> Unit,
    onAllowInstallPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    AnimatedVisibility(visible = diagnostic != null) {
        if (diagnostic != null) {
            val accent = if (diagnostic.isError) p.error else p.warning
            val pulse = rememberInfiniteTransition(label = "diag_border_pulse")
            val glowAlpha by pulse.animateFloat(
                initialValue = 0.4f,
                targetValue = 0.85f,
                animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
                label = "diag_alpha"
            )
            NeuSurfaceCard(
                cornerRadius = 20.dp,
                accent = accent.copy(alpha = glowAlpha),
                contentPadding = PaddingValues(14.dp),
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("apk_tool_diagnostic_card")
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
                            imageVector = if (diagnostic.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.Warning,
                            contentDescription = tr("Error & Diagnostic Indicator"),
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = tr("Diagnostic Error Indicator"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = p.text
                        )
                    }
                    StatusPill(text = diagnostic.failedStep, color = accent)
                }

                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.background.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${tr("Missing / Invalid Item:")} ${diagnostic.missingOrInvalidItem}",
                        style = MaterialTheme.typography.labelMedium,
                        color = p.cyan,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                    Text(
                        text = "${tr("What went wrong:")} ${diagnostic.whatWentWrong}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text
                    )
                    Text(
                        text = "${tr("Why it happened:")} ${diagnostic.whyItHappened}",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                    Text(
                        text = "${tr("Suggested fix:")} ${diagnostic.suggestedFix}",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.success
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (diagnostic.failedStep.contains("Permission", ignoreCase = true) ||
                        diagnostic.failedStep.contains("URI", ignoreCase = true) ||
                        diagnostic.failedStep.contains("Storage", ignoreCase = true)
                    ) {
                        StudioSecondaryButton(
                            text = "Choose Output Folder",
                            icon = Icons.Rounded.FolderOpen,
                            onClick = onGrantFolder
                        )
                    }
                    if (diagnostic.failedStep.contains("Install", ignoreCase = true)) {
                        StudioSecondaryButton(
                            text = "Allow Install",
                            icon = Icons.Rounded.Security,
                            onClick = onAllowInstallPermission
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text(tr("Dismiss"), color = p.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun ApkToolOutputAndSigningCard(
    state: StudioUiState,
    selectedSigningKey: SigningKeyInfo?,
    signingPassword: String,
    onSelectSigningKey: (SigningKeyInfo?) -> Unit,
    onSigningPasswordChange: (String) -> Unit,
    onToggleSignOutput: (Boolean) -> Unit,
    onUpdateSigningSchemes: (SigningSchemeSelection) -> Unit = {},
    onFolderGranted: (Uri?) -> Unit,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val context = LocalContext.current
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderGranted(uri)
    }
    val unknownSourcesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefreshPermissions()
    }

    val outputFolderText = state.activeDownloadFolderLabel
        ?: tr("Downloads/TK Studio & App Vault")
    val schemes = state.apkSigningSchemes

    GlassCard(
        glowAccent = if (state.apkSignOutputEnabled) p.cyan else p.warning,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_tool_output_signing_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${tr("Sign Output APK")} (${schemes.summaryLabel()})",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.text
                )
                Text(
                    tr(
                        if (state.apkSignOutputEnabled) {
                            "ON: ZipAligns and signs output APK ready to install"
                        } else {
                            "OFF: Outputs clean unsigned APK (ideal for patching tools)"
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            }
            SoftSwitch(
                checked = state.apkSignOutputEnabled,
                onCheckedChange = onToggleSignOutput,
                modifier = Modifier.testTag("apk_sign_output_switch")
            )
        }

        if (state.apkSignOutputEnabled) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftChip(
                    label = "v1 JAR",
                    selected = schemes.v1,
                    onClick = { onUpdateSigningSchemes(schemes.copy(v1 = !schemes.v1)) },
                    modifier = Modifier.testTag("apk_scheme_v1_chip")
                )
                SoftChip(
                    label = "v2 Block",
                    selected = schemes.v2,
                    onClick = { onUpdateSigningSchemes(schemes.copy(v2 = !schemes.v2)) },
                    modifier = Modifier.testTag("apk_scheme_v2_chip")
                )
                SoftChip(
                    label = "v3 Rotation",
                    selected = schemes.v3,
                    onClick = { onUpdateSigningSchemes(schemes.copy(v3 = !schemes.v3)) },
                    modifier = Modifier.testTag("apk_scheme_v3_chip")
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftChip(
                    label = "Quick Dev EC-P256",
                    selected = selectedSigningKey == null,
                    icon = Icons.Rounded.Key,
                    onClick = { onSelectSigningKey(null) },
                    modifier = Modifier.testTag("apk_key_quick_dev")
                )
                state.signingKeys.forEach { key ->
                    SoftChip(
                        label = key.alias,
                        selected = selectedSigningKey?.keystoreFileName == key.keystoreFileName,
                        icon = Icons.Rounded.Key,
                        onClick = { onSelectSigningKey(key) }
                    )
                }
            }
            if (selectedSigningKey != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = signingPassword,
                    onValueChange = onSigningPasswordChange,
                    label = { Text(tr("Password for ${selectedSigningKey.alias}")) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Output Save Location"), style = MaterialTheme.typography.labelLarge, color = p.cyan)
                TechnicalLtrText(
                    text = outputFolderText,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            }
            SoftChip(
                label = "Pick Folder",
                selected = state.persistedFolderUris.isNotEmpty(),
                icon = Icons.Rounded.FolderOpen,
                onClick = { folderLauncher.launch(null) },
                modifier = Modifier.testTag("apk_pick_output_folder_button")
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                text = if (state.isInstallPermissionGranted) "Install Perm Ready" else "Install Perm Needed",
                color = if (state.isInstallPermissionGranted) p.success else p.warning
            )
            if (!state.isInstallPermissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                SoftChip(
                    label = "Allow Install",
                    selected = false,
                    icon = Icons.Rounded.Security,
                    onClick = {
                        runCatching {
                            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            unknownSourcesLauncher.launch(intent)
                        }
                    },
                    modifier = Modifier.testTag("apk_allow_install_button")
                )
            }
            StatusPill(
                text = if (state.persistedFolderUris.isNotEmpty()) "SAF Folder Linked" else "MediaStore + Vault",
                color = p.cyan
            )
        }
    }
}

@Composable
fun ApkToolExecutionConsoleCard(
    logs: List<ApkToolLogLine>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val clipboard = LocalClipboardManager.current
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    val scrollState = rememberScrollState()
    val visibleLogs = logs.takeLast(80)

    LaunchedEffect(visibleLogs.size) {
        if (visibleLogs.isNotEmpty()) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    GlassCard(
        glowAccent = p.primary,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_execution_console_card")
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
                    text = "${tr("Live Execution Console")} (${logs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.text
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (logs.isNotEmpty()) {
                    SoftChip(
                        label = "Copy",
                        selected = false,
                        icon = Icons.Rounded.ContentCopy,
                        onClick = {
                            val dump = logs.joinToString("\n") { "[${timeFmt.format(Date(it.timestamp))}][${it.level}] ${it.message}" }
                            clipboard.setText(AnnotatedString(dump))
                        }
                    )
                    SoftChip(
                        label = "Clear",
                        selected = false,
                        icon = Icons.Rounded.DeleteSweep,
                        onClick = onClear
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 110.dp, max = 300.dp)
                .background(p.background.copy(alpha = 0.78f), RoundedCornerShape(12.dp))
                .border(1.dp, p.border, RoundedCornerShape(12.dp))
                .verticalScroll(scrollState)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (visibleLogs.isEmpty()) {
                Text(
                    text = tr("Ready — run AntiSplit Merge, Compressor, or Inspect to stream real-time engine logs."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            } else {
                visibleLogs.forEach { line ->
                    val lvlColor = when (line.level) {
                        "ERR" -> p.error
                        "WARN" -> p.warning
                        "SIGN", "COMPRESS" -> p.success
                        "MERGE" -> p.cyan
                        else -> p.textSecondary
                    }
                    TechnicalLtrText(
                        text = "[${timeFmt.format(Date(line.timestamp))}][${line.level}] ${line.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = lvlColor
                    )
                }
            }
        }
    }
}
