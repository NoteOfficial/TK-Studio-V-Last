package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ManualBuildValidationResult
import com.example.data.ManualBuildValidator
import com.example.data.tr
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.ProjectMetadata
import com.example.model.SigningKeyInfo
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioIconButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme

@Composable
fun ManualBuildPanel(
    selectedProject: ProjectMetadata?,
    mode: BuildMode,
    profile: BuildProfile,
    cfg: BuildConfigSpec,
    signingKeys: List<SigningKeyInfo>,
    validation: ManualBuildValidationResult,
    onUpdateConfig: (BuildConfigSpec) -> Unit,
    onSelectProfile: (BuildProfile) -> Unit,
    onResetDefaults: () -> Unit,
    onPickCustomIcon: (PickVisualMediaRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette

    var versionCodeText by remember(selectedProject?.id, mode) { mutableStateOf(cfg.versionCode.toString()) }
    var minSdkText by remember(selectedProject?.id, mode) { mutableStateOf(cfg.minSdk.toString()) }
    var targetSdkText by remember(selectedProject?.id, mode) { mutableStateOf(cfg.targetSdk.toString()) }

    // Keep numeric text fields in sync if config is reset or updated externally (e.g. +1 stepper / Apply Config).
    LaunchedEffect(cfg.versionCode) {
        if (versionCodeText.toIntOrNull() != cfg.versionCode) {
            versionCodeText = cfg.versionCode.toString()
        }
    }
    LaunchedEffect(cfg.minSdk) {
        if (minSdkText.toIntOrNull() != cfg.minSdk) {
            minSdkText = cfg.minSdk.toString()
        }
    }
    LaunchedEffect(cfg.targetSdk) {
        if (targetSdkText.toIntOrNull() != cfg.targetSdk) {
            targetSdkText = cfg.targetSdk.toString()
        }
    }

    val errors = validation.fieldErrors

    GlassCard(
        glowAccent = if (validation.isValid) p.primary else p.error,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("manual_build_panel")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${tr(mode.label)} ${tr("Configuration")}",
                    style = MaterialTheme.typography.titleMedium,
                    color = p.text
                )
                Text(
                    text = tr("Full control over identity, SDKs, permissions, compression & signing"),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.textSecondary
                )
            }
            StatusPill(
                text = if (validation.isValid) "READY" else "${errors.size} ERR",
                color = if (validation.isValid) p.success else p.error
            )
        }

        Spacer(Modifier.height(10.dp))

        // Build Variant Quick Toggle (Debug / Release) + Reset Defaults
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SoftChip(
                    label = "Debug",
                    selected = profile != BuildProfile.RELEASE,
                    onClick = { onSelectProfile(BuildProfile.DEBUG) },
                    modifier = Modifier.testTag("manual_variant_debug")
                )
                SoftChip(
                    label = "Release",
                    selected = profile == BuildProfile.RELEASE,
                    onClick = { onSelectProfile(BuildProfile.RELEASE) },
                    modifier = Modifier.testTag("manual_variant_release")
                )
            }
            StudioSecondaryButton(
                text = "Reset",
                icon = Icons.Rounded.RestartAlt,
                onClick = onResetDefaults,
                modifier = Modifier.testTag("manual_reset_defaults_button")
            )
        }

        Spacer(Modifier.height(10.dp))

        // App Name
        OutlinedTextField(
            value = cfg.appName,
            onValueChange = { onUpdateConfig(cfg.copy(appName = it)) },
            label = { Text(tr("Application Name")) },
            isError = errors.containsKey("appName"),
            supportingText = errors["appName"]?.let { err -> { Text(err, color = p.error) } },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_app_name_input")
        )

        Spacer(Modifier.height(6.dp))

        // Package ID + Auto-Fix button if invalid
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = cfg.packageId,
                onValueChange = { onUpdateConfig(cfg.copy(packageId = it.trim())) },
                label = { Text(tr("Android Package ID")) },
                isError = errors.containsKey("packageId"),
                supportingText = errors["packageId"]?.let { err -> { Text(err, color = p.error) } },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("manual_package_id_input")
            )
            if (errors.containsKey("packageId")) {
                StudioIconButton(
                    icon = Icons.Rounded.AutoFixHigh,
                    contentDescription = "Auto-fix package ID",
                    tint = p.cyan,
                    onClick = {
                        onUpdateConfig(cfg.copy(packageId = ManualBuildValidator.sanitizePackageId(cfg.packageId)))
                    },
                    modifier = Modifier.testTag("manual_fix_package_button")
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Version Name + Version Code + +1 stepper
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            OutlinedTextField(
                value = cfg.versionName,
                onValueChange = { onUpdateConfig(cfg.copy(versionName = it)) },
                label = { Text(tr("Version Name")) },
                isError = errors.containsKey("versionName"),
                supportingText = errors["versionName"]?.let { err -> { Text(err, color = p.error) } },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("manual_version_name_input")
            )
            OutlinedTextField(
                value = versionCodeText,
                onValueChange = { v ->
                    val digits = v.filter { it.isDigit() }.take(9)
                    versionCodeText = digits
                    val parsed = digits.toIntOrNull()
                    if (parsed != null && parsed >= 1) {
                        onUpdateConfig(cfg.copy(versionCode = parsed))
                    } else if (digits.isEmpty()) {
                        onUpdateConfig(cfg.copy(versionCode = 0))
                    }
                },
                label = { Text(tr("Version Code")) },
                isError = errors.containsKey("versionCode"),
                supportingText = errors["versionCode"]?.let { err -> { Text(err, color = p.error) } },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("manual_version_code_input")
            )
            StudioIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Increment version code",
                tint = p.cyan,
                onClick = {
                    val next = (cfg.versionCode.coerceAtLeast(0) + 1)
                    onUpdateConfig(cfg.copy(versionCode = next))
                },
                modifier = Modifier.testTag("manual_version_code_inc")
            )
        }

        Spacer(Modifier.height(6.dp))

        // minSdk + targetSdk
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = minSdkText,
                onValueChange = { v ->
                    val digits = v.filter { it.isDigit() }.take(2)
                    minSdkText = digits
                    digits.toIntOrNull()?.let { parsed ->
                        onUpdateConfig(cfg.copy(minSdk = parsed))
                    }
                },
                label = { Text(tr("minSdk (21–36)")) },
                isError = errors.containsKey("minSdk"),
                supportingText = errors["minSdk"]?.let { err -> { Text(err, color = p.error) } },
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
                    digits.toIntOrNull()?.let { parsed ->
                        onUpdateConfig(cfg.copy(targetSdk = parsed))
                    }
                },
                label = { Text(tr("targetSdk (24–36)")) },
                isError = errors.containsKey("targetSdk"),
                supportingText = errors["targetSdk"]?.let { err -> { Text(err, color = p.error) } },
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
                SoftChip(
                    label = ori,
                    selected = cfg.orientation == ori,
                    onClick = { onUpdateConfig(cfg.copy(orientation = ori)) },
                    modifier = Modifier.testTag("manual_orientation_$ori")
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Clean cache toggle directly wired to BuildProfile.CLEAN
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Clean Cache Before Build"), style = MaterialTheme.typography.bodySmall, color = p.text)
                Text(tr("Forces fresh verification without reusing old cache"), style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
            }
            SoftSwitch(
                checked = profile.cleanCacheFirst,
                onCheckedChange = { clean ->
                    onSelectProfile(if (clean) BuildProfile.CLEAN else BuildProfile.MANUAL)
                }
            )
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

        Spacer(Modifier.height(6.dp))

        OutlinedTextField(
            value = cfg.allowlistDomains,
            onValueChange = { onUpdateConfig(cfg.copy(allowlistDomains = it)) },
            label = { Text(tr("HTTPS Allowlist Domains (comma-separated)")) },
            isError = errors.containsKey("allowlistDomains"),
            supportingText = errors["allowlistDomains"]?.let { err -> { Text(err, color = p.error) } },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_allowlist_input")
        )

        Spacer(Modifier.height(6.dp))

        OutlinedTextField(
            value = cfg.wapUrl,
            onValueChange = { onUpdateConfig(cfg.copy(wapUrl = it)) },
            label = { Text(tr("Live HTTPS Website URL (Web-to-APK, optional)")) },
            placeholder = { Text("https://example.com") },
            isError = errors.containsKey("wapUrl"),
            supportingText = errors["wapUrl"]?.let { err -> { Text(err, color = p.error) } },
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
            isError = errors.containsKey("outputFileName"),
            supportingText = errors["outputFileName"]?.let { err -> { Text(err, color = p.error) } },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_output_filename_input")
        )

        Spacer(Modifier.height(8.dp))

        Text(tr("ZIP Compression Level"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Store (0)", 6 to "Balanced (6)", 9 to "Best (9)").forEach { (lvl, lbl) ->
                SoftChip(
                    label = lbl,
                    selected = cfg.compressionLevel == lvl,
                    onClick = { onUpdateConfig(cfg.copy(compressionLevel = lvl)) },
                    modifier = Modifier.testTag("manual_compression_$lvl")
                )
            }
        }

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
                    onPickCustomIcon(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Manifest Permissions"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
            StatusPill("${cfg.customPermissions.size} Active", p.cyan)
        }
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

        Spacer(Modifier.height(8.dp))

        Text(tr("Signing Key Identity"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SoftChip(
                label = "Local Debug Key",
                selected = cfg.signingAlias.isBlank(),
                onClick = { onUpdateConfig(cfg.copy(signingAlias = "")) },
                modifier = Modifier.testTag("manual_signing_debug")
            )
            signingKeys.forEach { k ->
                SoftChip(
                    label = k.alias,
                    selected = cfg.signingAlias == k.alias,
                    onClick = { onUpdateConfig(cfg.copy(signingAlias = k.alias)) },
                    modifier = Modifier.testTag("manual_signing_${k.alias}")
                )
            }
        }
        if (cfg.signingAlias.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = tr("Vault key password will be requested before signing (no silent fallback)."),
                style = MaterialTheme.typography.labelSmall,
                color = p.cyan
            )
        }

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = cfg.customCompilerFlags,
            onValueChange = { onUpdateConfig(cfg.copy(customCompilerFlags = it)) },
            label = { Text(tr("Compiler / Validator Flags")) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_compiler_flags_input")
        )

        // Inline Warnings
        if (validation.warnings.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            validation.warnings.forEach { warn ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = p.warning, modifier = Modifier.size(16.dp))
                    Text(warn, style = MaterialTheme.typography.labelSmall, color = p.warning)
                }
            }
        }

        // Live Pre-Build Review Summary
        Spacer(Modifier.height(10.dp))
        GlassCard(
            glowAccent = if (validation.isValid) p.cyan else p.error,
            contentPadding = PaddingValues(12.dp),
            modifier = Modifier.testTag("manual_build_summary_card")
        ) {
            Text(tr("Pre-Build Summary"), style = MaterialTheme.typography.labelLarge, color = p.text, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            SummaryRow("Output", ManualBuildValidator.previewOutputFiles(cfg, selectedProject?.name ?: "tk_app"))
            SummaryRow("Variant / Format", "${profile.label} • ${cfg.outputFormat.extLabel}")
            SummaryRow("SDK / Version", "API ${cfg.minSdk}–${cfg.targetSdk} • v${cfg.versionName} (${cfg.versionCode})")
            SummaryRow("Signing", "${cfg.signingAlias.ifBlank { "Local Debug Key" }} (${cfg.signingSchemes.summaryLabel()})")
            SummaryRow("Compression / Cache", "Level ${cfg.compressionLevel} • ${if (profile.cleanCacheFirst) "Clean" else "Incremental"}")
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
        Text(value, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, color = p.cyan)
    }
}
