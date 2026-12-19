package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.ApkToolRepository
import com.example.data.LocalStrings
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
import com.example.model.SigningSchemeSelection
import com.example.ui.components.BuildDiagnosticsCard
import com.example.ui.components.CircuitBuildLoader
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GitHubCloudBuildCard
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioIconButton
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.TaskLoadingCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.File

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
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val str = LocalStrings.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    BackHandler { onBack() }

    var pendingSaveFile by remember { mutableStateOf<File?>(null) }
    val pickCustomIconLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickCustomIconUri(uri)
        }
    }
    val saveApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { destUri ->
        val src = pendingSaveFile
        pendingSaveFile = null
        if (destUri != null && src != null) {
            onSaveArtifactToUri(src, destUri)
        }
    }
    val saveZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { destUri ->
        val src = pendingSaveFile
        pendingSaveFile = null
        if (destUri != null && src != null) {
            onSaveArtifactToUri(src, destUri)
        }
    }

    LaunchedEffect(state.selectedBuildProjectId) {
        onRefreshPreflight()
    }

    val selectedProj = state.projects.firstOrNull { it.id == state.selectedBuildProjectId }
    val cfg = state.buildConfigSpec

    var showAutoPlanDialog by remember { mutableStateOf(false) }
    var showWebWrapperDialog by remember { mutableStateOf(false) }
    var showNativeCompatDialog by remember { mutableStateOf(false) }
    var reportDialogRecord by remember { mutableStateOf<BuildRecord?>(null) }
    var showPasswordUnlockDialog by remember { mutableStateOf(false) }

    var showAllSteps by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf("ALL") }
    var logSearch by remember { mutableStateOf("") }

    fun triggerBuildFlow() {
        val activeCfg = if (state.selectedBuildMode == BuildMode.AUTO) {
            state.autoBuildProposal?.proposedConfig ?: cfg
        } else cfg
        if (activeCfg.signingAlias.isNotBlank()) {
            showPasswordUnlockDialog = true
        } else {
            onStartBuild("")
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("build_center_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioIconButton(icon = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", onClick = onBack)
                    Column {
                        Text(str.buildCenter, style = MaterialTheme.typography.headlineSmall, color = p.text)
                        Text(tr("18-Step Pipeline • Web-to-APK • Compatibility"), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                }
                StudioIconButton(icon = Icons.Rounded.Build, contentDescription = "Open Toolchain", onClick = onOpenToolchain)
            }
        }

        if (state.projects.isEmpty()) {
            item {
                EmptyStateView(
                    title = str.noProjectsTitle,
                    description = str.noProjectsDesc
                )
            }
            return@LazyColumn
        }

        // Project Selector
        item {
            Text(tr("Target Project"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.projects.filterNot { it.isArchived }.forEach { proj ->
                    SoftChip(
                        label = "${proj.name} (${proj.type.badge})",
                        selected = proj.id == selectedProj?.id,
                        onClick = { onSelectProject(proj.id) }
                    )
                }
            }
        }

        // Build Mode Selector (Auto / Manual / Custom)
        item {
            Text(tr("Build Mode"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuildMode.entries.forEach { mode ->
                    SoftChip(
                        label = mode.label,
                        selected = state.selectedBuildMode == mode,
                        onClick = { onSelectMode(mode) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(tr(state.selectedBuildMode.description), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        }

        // Profile Selector (Real mapped settings)
        item {
            Text(tr("Build Profile"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuildProfile.entries.forEach { prof ->
                    SoftChip(
                        label = prof.label,
                        selected = state.selectedBuildProfile == prof,
                        onClick = { onSelectProfile(prof) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            val prof = state.selectedBuildProfile
            Text(
                tr("Workers: ${prof.workers} • Cache: ${if (prof.cleanCacheFirst) "Clean" else if (prof.useIncrementalCache) "Incremental" else "Off"}"),
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
            Spacer(Modifier.height(10.dp))
            Text(tr("Output Format"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuildOutputFormat.entries.forEach { fmt ->
                    SoftChip(
                        label = fmt.label,
                        selected = cfg.outputFormat == fmt,
                        onClick = { onUpdateConfig(cfg.copy(outputFormat = fmt)) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                tr(
                    when (cfg.outputFormat) {
                        BuildOutputFormat.APK -> "Signed installable Android .apk package"
                        BuildOutputFormat.AAB -> "Signed Android App Bundle (.aab) with BundleConfig.pb, proto manifest & resources"
                        BuildOutputFormat.APK_AND_AAB -> "Builds both signed .apk + signed .aab together"
                        BuildOutputFormat.DEX_ZIP -> "Offline classes.dex + binary AXML + resources.arsc + SHA256SUMS ZIP bundle"
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
        }

        // Mode-Specific Config Card (Auto Proposal vs Manual/Custom Form)
        item {
            if (state.selectedBuildMode == BuildMode.AUTO) {
                state.autoBuildProposal?.let { prop ->
                    GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(tr("Auto Build Analysis"), style = MaterialTheme.typography.titleMedium, color = p.text)
                            StatusPill(
                                text = prop.detectedType.badge,
                                color = if (prop.canCompileBinaryApkLocally) p.success else p.cyan
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(tr(prop.targetArtifactLabel), style = MaterialTheme.typography.bodySmall, color = p.cyan)
                        Spacer(Modifier.height(4.dp))
                        Text(tr(prop.summaryNote), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudioSecondaryButton(
                                text = "Review Plan (${prop.diffItems.size} diffs)",
                                icon = Icons.Rounded.Description,
                                onClick = { showAutoPlanDialog = true },
                                modifier = Modifier.weight(1f)
                            )
                            StudioSecondaryButton(
                                text = "Apply Config",
                                onClick = onApplyAutoConfig,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            } else {
                GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(14.dp)) {
                    Text("${tr(state.selectedBuildMode.label)} ${tr("Configuration")}", style = MaterialTheme.typography.titleMedium, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.appName,
                        onValueChange = { onUpdateConfig(cfg.copy(appName = it)) },
                        label = { Text(tr("Application Name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = cfg.packageId,
                        onValueChange = { onUpdateConfig(cfg.copy(packageId = it)) },
                        label = { Text(tr("Android Package ID")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    var versionCodeText by remember(selectedProj?.id, state.selectedBuildMode) {
                        mutableStateOf(cfg.versionCode.toString())
                    }
                    var minSdkText by remember(selectedProj?.id, state.selectedBuildMode) {
                        mutableStateOf(cfg.minSdk.toString())
                    }
                    var targetSdkText by remember(selectedProj?.id, state.selectedBuildMode) {
                        mutableStateOf(cfg.targetSdk.toString())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cfg.versionName,
                            onValueChange = { onUpdateConfig(cfg.copy(versionName = it)) },
                            label = { Text(tr("Version Name")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = versionCodeText,
                            onValueChange = { v ->
                                val digits = v.filter { it.isDigit() }.take(9)
                                versionCodeText = digits
                                digits.toIntOrNull()?.takeIf { it >= 1 }?.let { valid ->
                                    onUpdateConfig(cfg.copy(versionCode = valid))
                                }
                            },
                            label = { Text(tr("Version Code")) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_version_code_input")
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minSdkText,
                            onValueChange = { v ->
                                val digits = v.filter { it.isDigit() }.take(2)
                                minSdkText = digits
                                digits.toIntOrNull()?.takeIf { it in 21..36 }?.let { valid ->
                                    val fixedTarget = cfg.targetSdk.coerceAtLeast(valid)
                                    targetSdkText = fixedTarget.toString()
                                    onUpdateConfig(cfg.copy(minSdk = valid, targetSdk = fixedTarget))
                                }
                            },
                            label = { Text(tr("minSdk (21–36)")) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_min_sdk_input")
                        )
                        OutlinedTextField(
                            value = targetSdkText,
                            onValueChange = { v ->
                                val digits = v.filter { it.isDigit() }.take(2)
                                targetSdkText = digits
                                digits.toIntOrNull()?.takeIf { it in 24..36 }?.let { valid ->
                                    onUpdateConfig(cfg.copy(targetSdk = valid.coerceAtLeast(cfg.minSdk)))
                                }
                            },
                            label = { Text(tr("targetSdk (24–36)")) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_target_sdk_input")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Orientation"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("unspecified", "portrait", "landscape").forEach { ori ->
                            SoftChip(label = ori, selected = cfg.orientation == ori, onClick = { onUpdateConfig(cfg.copy(orientation = ori)) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("WebView JavaScript & DOM Storage"), style = MaterialTheme.typography.bodySmall, color = p.text)
                        SoftSwitch(
                            checked = cfg.enableJs && cfg.domStorage,
                            onCheckedChange = { on -> onUpdateConfig(cfg.copy(enableJs = on, domStorage = on)) }
                        )
                    }
                    OutlinedTextField(
                        value = cfg.allowlistDomains,
                        onValueChange = { onUpdateConfig(cfg.copy(allowlistDomains = it)) },
                        label = { Text(tr("HTTPS Allowlist Domains (comma-separated)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = cfg.wapUrl,
                        onValueChange = { onUpdateConfig(cfg.copy(wapUrl = it)) },
                        label = { Text(tr("Live HTTPS Website URL (Web-to-APK, optional)")) },
                        placeholder = { Text("https://example.com") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("build_wap_url_input")
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = cfg.outputFileName,
                        onValueChange = { onUpdateConfig(cfg.copy(outputFileName = it)) },
                        label = { Text(tr("Custom Output Filename (optional)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Custom App Icon (512px PNG)"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    val customIconBitmap = remember(cfg.customIconPath) {
                        cfg.customIconPath.takeIf { it.isNotBlank() }?.let { path ->
                            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (customIconBitmap != null) {
                            Image(
                                bitmap = customIconBitmap,
                                contentDescription = tr("Custom launcher icon preview"),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, p.cyan, RoundedCornerShape(12.dp))
                            )
                        }
                        SoftChip(
                            label = if (customIconBitmap != null) "Change Icon" else "Pick Icon",
                            selected = customIconBitmap != null,
                            icon = Icons.Rounded.Image,
                            onClick = {
                                pickCustomIconLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("build_pick_custom_icon_button")
                        )
                        if (cfg.customIconPath.isNotBlank()) {
                            SoftChip(
                                label = "Reset Icon",
                                selected = false,
                                icon = Icons.Rounded.Clear,
                                onClick = { onUpdateConfig(cfg.copy(customIconPath = "")) },
                                modifier = Modifier.testTag("build_reset_custom_icon_button")
                            )
                        }
                    }
                    if (cfg.outputFormat != BuildOutputFormat.DEX_ZIP) {
                        Spacer(Modifier.height(8.dp))
                        Text(tr("APK Signature Schemes (v1 / v2 / v3)"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SoftChip(
                                label = "v1 JAR",
                                selected = cfg.signingSchemes.v1,
                                onClick = {
                                    val next = cfg.signingSchemes.copy(v1 = !cfg.signingSchemes.v1)
                                    if (next.hasAny()) onUpdateConfig(cfg.copy(signingSchemes = next))
                                },
                                modifier = Modifier.testTag("build_scheme_v1")
                            )
                            SoftChip(
                                label = "v2 Block",
                                selected = cfg.signingSchemes.v2,
                                onClick = {
                                    val next = cfg.signingSchemes.copy(v2 = !cfg.signingSchemes.v2)
                                    if (next.hasAny()) onUpdateConfig(cfg.copy(signingSchemes = next))
                                },
                                modifier = Modifier.testTag("build_scheme_v2")
                            )
                            SoftChip(
                                label = "v3 Rotation",
                                selected = cfg.signingSchemes.v3,
                                onClick = {
                                    val next = cfg.signingSchemes.copy(v3 = !cfg.signingSchemes.v3)
                                    if (next.hasAny()) onUpdateConfig(cfg.copy(signingSchemes = next))
                                },
                                modifier = Modifier.testTag("build_scheme_v3")
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Manifest Permissions"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                    val availablePerms = remember {
                        listOf(
                            "android.permission.INTERNET" to "INTERNET",
                            "android.permission.ACCESS_NETWORK_STATE" to "NETWORK_STATE",
                            "android.permission.CAMERA" to "CAMERA",
                            "android.permission.RECORD_AUDIO" to "RECORD_AUDIO",
                            "android.permission.ACCESS_FINE_LOCATION" to "FINE_LOCATION",
                            "android.permission.POST_NOTIFICATIONS" to "NOTIFICATIONS",
                            "android.permission.VIBRATE" to "VIBRATE"
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availablePerms.forEach { (permFull, shortLbl) ->
                            val active = permFull in cfg.customPermissions
                            SoftChip(
                                label = shortLbl,
                                selected = active,
                                onClick = {
                                    val nextList = if (active) {
                                        cfg.customPermissions - permFull
                                    } else {
                                        (cfg.customPermissions + permFull).distinct()
                                    }
                                    onUpdateConfig(cfg.copy(customPermissions = nextList))
                                },
                                modifier = Modifier.testTag("build_perm_${shortLbl.lowercase()}")
                            )
                        }
                    }
                    if (state.signingKeys.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(tr("Signing Key Identity"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SoftChip("Local Debug Key (Auto APK)", cfg.signingAlias.isBlank(), onClick = { onUpdateConfig(cfg.copy(signingAlias = "")) })
                            state.signingKeys.forEach { k ->
                                SoftChip(k.alias, cfg.signingAlias == k.alias, onClick = { onUpdateConfig(cfg.copy(signingAlias = k.alias)) })
                            }
                        }
                    }
                    if (state.selectedBuildMode == BuildMode.CUSTOM) {
                        Spacer(Modifier.height(8.dp))
                        Text(tr("ZIP Compression Level"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "Store (0)", 6 to "Balanced (6)", 9 to "Best (9)").forEach { (lvl, lbl) ->
                                SoftChip(lbl, cfg.compressionLevel == lvl, onClick = { onUpdateConfig(cfg.copy(compressionLevel = lvl)) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = cfg.customCompilerFlags,
                            onValueChange = { onUpdateConfig(cfg.copy(customCompilerFlags = it)) },
                            label = { Text(tr("Compiler / Validator Flags")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Web-to-APK Wrapper Preview OR Native Compatibility Report Card
        state.webWrapperPreview?.let { wp ->
            item {
                GlassCard(onClick = { showWebWrapperDialog = true }, glowAccent = p.success, contentPadding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Code, contentDescription = null, tint = p.success)
                            Column {
                                Text(tr("Web-to-APK Compiler Ready"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                Text(
                                    tr("${wp.assetRefs.size} asset refs • ${wp.missingAssets.size} missing • Real DEX+ARSC APK"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.textSecondary
                                )
                            }
                        }
                        StatusPill("Inspect Code", p.cyan)
                    }
                }
            }
        }

        // In-App GitHub Actions Cloud Build Card (prominent for Java/Kotlin/Gradle projects)
        if (selectedProj != null && (selectedProj.type == ProjectType.JAVA_ANDROID || selectedProj.type == ProjectType.ANDROID_KOTLIN || state.nativeCompatReport?.hasGradleFiles == true)) {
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = cardAccent)
                            Column {
                                Text(tr("Native Android Toolchain Check"), style = MaterialTheme.typography.titleSmall, color = p.text)
                                Text(
                                    tr("${rep.issues.size} diagnostic(s) • Native kotlinc/javac/d8/Gradle build requires GitHub Actions CI"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.textSecondary
                                )
                            }
                        }
                        StatusPill(
                            text = if (needsCiForRealApk) "CI Required" else "APK Ready",
                            color = cardAccent
                        )
                    }
                    if (needsCiForRealApk && selectedProj != null) {
                        Spacer(Modifier.height(10.dp))
                        StudioSecondaryButton(
                            text = "Setup / Repair Gradle & CI Workflow",
                            icon = Icons.Rounded.CloudUpload,
                            onClick = { onSetupAndroidCiWorkflow(selectedProj.id) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Unified Build Diagnostics & Capability Indicator
        state.buildDiagnosticsReport?.let { diagRep ->
            item {
                BuildDiagnosticsCard(
                    report = diagRep,
                    testTagName = "build_center_diagnostics_card"
                )
            }
        }

        // Preflight Checks
        item {
            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("Preflight Checklist"), style = MaterialTheme.typography.titleMedium, color = p.text)
                    StudioIconButton(icon = Icons.Rounded.Refresh, contentDescription = "Refresh preflight", onClick = onRefreshPreflight)
                }
                Spacer(Modifier.height(8.dp))
                state.preflightChecks.forEach { (label, ok) ->
                    Row(
                        modifier = Modifier.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (ok) p.success else p.warning
                        )
                        Text(tr(label), style = MaterialTheme.typography.bodySmall, color = p.text)
                    }
                }
            }
        }

        // Latest Built Output Quick Actions (Install / Download / Save / Share / Inspect) - pinned prominently above pipeline logs
        val latestBuilt = state.buildHistory.firstOrNull {
            it.success && it.outputPath != null && (selectedProj == null || it.projectId == selectedProj.id)
        } ?: state.buildHistory.firstOrNull { it.success && it.outputPath != null }

        if (latestBuilt != null && latestBuilt.outputPath != null && !state.isBuilding) {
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
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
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
                                        "${builtFile.name} • ${formatBytes(builtFile.length())} • ${latestBuilt.signingAlias.ifBlank { tr("SHA-256 Verified") }}",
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
                                text = "${tr("Saved to device storage:")} ${state.completedBuildSavedPath}",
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

        // 18-Step Pipeline Circuit + Start/Cancel + Searchable Log Viewer
        item {
            GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("18-Step Pipeline Circuit"), style = MaterialTheme.typography.titleMedium, color = p.text)
                    StatusPill(
                        text = state.activeBuildStage.label,
                        color = if (state.isBuilding) p.cyan else p.primary
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.lastCacheHitSummary.isNotBlank()) {
                        "${state.lastCacheHitSummary} • ${tr("${state.incrementalCacheCount} cached entries")}"
                    } else {
                        tr("Incremental SHA-256 Cache: ${state.incrementalCacheCount} entries indexed")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
                Spacer(Modifier.height(8.dp))
                CircuitBuildLoader(activeStage = state.activeBuildStage, isRunning = state.isBuilding)
                Spacer(Modifier.height(10.dp))
                if (state.isBuilding) {
                    TaskLoadingCard(
                        stageLabel = state.activeBuildStage.label,
                        detailText = state.activeBuildStatusText,
                        progressFraction = state.activeBuildProgress,
                        onCancel = onCancelBuild
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val buttonText = when {
                            cfg.outputFormat == BuildOutputFormat.DEX_ZIP -> "Build DEX + ZIP"
                            state.selectedBuildMode == BuildMode.AUTO && cfg.outputFormat == BuildOutputFormat.APK -> str.planAndBuildLabel
                            cfg.outputFormat == BuildOutputFormat.AAB -> "Build Signed AAB"
                            cfg.outputFormat == BuildOutputFormat.APK_AND_AAB -> "Build APK + AAB"
                            else -> str.buildApkLabel
                        }
                        StudioPrimaryButton(
                            text = buttonText,
                            icon = Icons.Rounded.PlayArrow,
                            onClick = {
                                if (state.selectedBuildMode == BuildMode.AUTO && state.autoBuildProposal != null) {
                                    showAutoPlanDialog = true
                                } else {
                                    triggerBuildFlow()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("start_build_button")
                        )
                        if (state.nativeCompatReport != null && state.selectedBuildProfile == BuildProfile.NATIVE) {
                            StudioSecondaryButton(
                                text = "Compat Setup",
                                onClick = { showNativeCompatDialog = true }
                            )
                        }
                    }
                }

                if (state.activeBuildSteps.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("Step Timeline (${state.activeBuildSteps.size}/18)"), style = MaterialTheme.typography.titleSmall, color = p.cyan)
                        SoftChip(if (showAllSteps) "Show Recent" else "Show All", selected = showAllSteps, onClick = { showAllSteps = !showAllSteps })
                    }
                    val shownSteps = if (showAllSteps) state.activeBuildSteps else state.activeBuildSteps.takeLast(5)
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
                        Text(tr("Redacted Build Log (${state.activeBuildLogs.size})"), style = MaterialTheme.typography.titleSmall, color = p.cyan)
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
                    visibleLogs.takeLast(14).forEach { line ->
                        Text(line, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.textSecondary)
                    }
                }
            }
        }

        // Build History & Reports
        item {
            Text(tr("Build History & Reports (${state.buildHistory.size})"), style = MaterialTheme.typography.titleLarge, color = p.text)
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
                        Text(rec.projectName, style = MaterialTheme.typography.titleMedium, color = p.text)
                        Text(
                            "${tr(rec.mode.label)} • ${tr(rec.profile.label)} • ${rec.durationMs}ms",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                    StatusPill(rec.stage.label, if (rec.success) p.success else p.error)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${tr("Artifact:")} ${rec.artifactKind}${recFile?.let { " • ${formatBytes(it.length())}" } ?: ""} • ${tr("Report #${rec.reportId}")}",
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
                                label = "Install APK",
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
                        rec.secondaryOutputPath?.let { aabPath -> File(aabPath) }?.takeIf { it.exists() }?.let { secFile ->
                            SoftChip(
                                label = "Download AAB",
                                selected = false,
                                icon = Icons.Rounded.Download,
                                onClick = {
                                    onDownloadArtifactToDownloads(secFile) {
                                        pendingSaveFile = secFile
                                        saveZipLauncher.launch(secFile.name)
                                    }
                                }
                            )
                        }
                        SoftChip(
                            label = "Save As...",
                            selected = false,
                            icon = Icons.Rounded.Download,
                            onClick = {
                                pendingSaveFile = recFile
                                if (isRecApk) saveApkLauncher.launch(recFile.name) else saveZipLauncher.launch(recFile.name)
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
                            onSelectProfile(rec.profile)
                            triggerBuildFlow()
                        }
                    )
                }
            }
        }
    }

    if (showAutoPlanDialog) {
        state.autoBuildProposal?.let { prop ->
            AutoBuildPlanDialog(
                proposal = prop,
                onDismiss = { showAutoPlanDialog = false },
                onConfirmAndBuild = {
                    showAutoPlanDialog = false
                    onApplyAutoConfig()
                    triggerBuildFlow()
                }
            )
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
                onStartBuild(pwd)
            }
        )
    }
}
