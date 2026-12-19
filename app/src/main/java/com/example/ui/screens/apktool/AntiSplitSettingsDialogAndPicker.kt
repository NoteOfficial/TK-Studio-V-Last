package com.example.ui.screens.apktool

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.example.ui.components.StudioDropdownMenu
import com.example.ui.components.StudioMenuOptionRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.StudioLanguage
import com.example.data.TechnicalLtrText
import com.example.data.tr
import com.example.model.AppSettingsState
import com.example.model.SplitModuleEntry
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioTheme
import com.example.ui.theme.ThemeBrightnessMode

@Composable
fun AntiSplitSettingsDialog(
    settings: AppSettingsState,
    onUpdateSettings: ((AppSettingsState) -> AppSettingsState) -> Unit,
    onToggleSignOutput: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    var suffixDraft by remember(settings.antiSplitSuffix) {
        mutableStateOf(settings.antiSplitSuffix.ifBlank { "_antisplit" })
    }
    var showLanguageMenu by remember { mutableStateOf(false) }
    val activeLang = StudioLanguage.entries.firstOrNull { it.code == settings.languageCode }
        ?: StudioLanguage.ENGLISH

    StudioDialog(
        title = "AntiSplit Settings",
        onDismiss = onDismiss,
        confirmText = "Save",
        onConfirm = {
            val cleanSuffix = suffixDraft.trim().ifBlank { "_antisplit" }
            onUpdateSettings { it.copy(antiSplitSuffix = cleanSuffix) }
            onDismiss()
        },
        dismissText = "Cancel"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Theme quick switcher row (Light / Dark / Auto)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(16.dp))
                    .padding(10.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SoftChip(
                    label = "Light",
                    selected = settings.brightnessMode == ThemeBrightnessMode.LIGHT,
                    icon = Icons.Rounded.LightMode,
                    onClick = { onUpdateSettings { it.copy(brightnessMode = ThemeBrightnessMode.LIGHT) } }
                )
                SoftChip(
                    label = "Dark",
                    selected = settings.brightnessMode == ThemeBrightnessMode.DARK,
                    icon = Icons.Rounded.DarkMode,
                    onClick = { onUpdateSettings { it.copy(brightnessMode = ThemeBrightnessMode.DARK) } }
                )
                SoftChip(
                    label = "System",
                    selected = settings.brightnessMode == ThemeBrightnessMode.SYSTEM,
                    icon = Icons.Rounded.BrightnessAuto,
                    onClick = { onUpdateSettings { it.copy(brightnessMode = ThemeBrightnessMode.SYSTEM) } }
                )
            }

            AntiSplitToggleRow(
                label = tr("Enable logs"),
                checked = settings.antiSplitEnableLogs,
                onCheckedChange = { v -> onUpdateSettings { it.copy(antiSplitEnableLogs = v) } },
                tag = "antisplit_setting_logs"
            )
            AntiSplitToggleRow(
                label = tr("Show dialog allowing selection of which splits to include"),
                checked = settings.antiSplitSelectSplitsDialog,
                onCheckedChange = { v -> onUpdateSettings { it.copy(antiSplitSelectSplitsDialog = v) } },
                tag = "antisplit_setting_split_dialog"
            )
            AntiSplitToggleRow(
                label = tr("Automatically select splits for your device specifications"),
                checked = settings.antiSplitAutoMatchDevice,
                onCheckedChange = { v -> onUpdateSettings { it.copy(antiSplitAutoMatchDevice = v) } },
                tag = "antisplit_setting_auto_device"
            )
            AntiSplitToggleRow(
                label = tr("Sign the APK after merging"),
                checked = settings.antiSplitSignAfterMerge,
                onCheckedChange = { v -> onToggleSignOutput(v) },
                tag = "antisplit_setting_sign"
            )
            AntiSplitToggleRow(
                label = tr("Force merging mismatched splits (with different versionCode or package name)"),
                checked = settings.antiSplitForceMismatched,
                onCheckedChange = { v -> onUpdateSettings { it.copy(antiSplitForceMismatched = v) } },
                tag = "antisplit_setting_force_mismatch"
            )
            AntiSplitToggleRow(
                label = tr("Auto compatibility check"),
                checked = settings.antiSplitAutoVerifyCompat,
                onCheckedChange = { v -> onUpdateSettings { it.copy(antiSplitAutoVerifyCompat = v) } },
                tag = "antisplit_setting_compat"
            )

            // Language picker button
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.elevated)
                        .border(1.dp, p.border, RoundedCornerShape(14.dp))
                        .clickable { showLanguageMenu = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("Language"), style = MaterialTheme.typography.bodyMedium, color = p.text)
                    StatusPill(text = activeLang.displayName, color = p.cyan)
                }
                StudioDropdownMenu(
                    expanded = showLanguageMenu,
                    onDismissRequest = { showLanguageMenu = false },
                    headerTitle = tr("Language"),
                    headerIcon = Icons.Rounded.Language,
                    headerBadge = "${StudioLanguage.entries.size}",
                    headerAccent = p.cyan
                ) {
                    StudioLanguage.entries.forEachIndexed { idx, lang ->
                        StudioMenuOptionRow(
                            title = lang.displayName,
                            leadingIcon = Icons.Rounded.Language,
                            badge = lang.code.uppercase(),
                            accent = p.cyan,
                            selected = lang.code == activeLang.code,
                            index = idx,
                            onClick = {
                                showLanguageMenu = false
                                onUpdateSettings { it.copy(languageCode = lang.code) }
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = suffixDraft,
                onValueChange = { suffixDraft = it },
                label = { Text(tr("Output File Suffix")) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("antisplit_setting_suffix_input")
            )
        }
    }
}

@Composable
private fun AntiSplitToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.elevated.copy(alpha = 0.72f))
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = p.text,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        SoftSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
fun SplitModulesPickerDialog(
    modules: List<SplitModuleEntry>,
    onToggleModule: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    StudioDialog(
        title = "Select Split Modules",
        onDismiss = onDismiss,
        confirmText = "Confirm Merge",
        onConfirm = onConfirm,
        dismissText = "Cancel"
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(modules, key = { it.fileName }) { mod ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.elevated)
                        .border(
                            1.dp,
                            if (mod.isBase) p.primary.copy(alpha = 0.65f) else if (mod.selected) p.cyan.copy(alpha = 0.55f) else p.border,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = !mod.isBase) { onToggleModule(mod.fileName) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = mod.selected || mod.isBase,
                        enabled = !mod.isBase,
                        onCheckedChange = { if (!mod.isBase) onToggleModule(mod.fileName) },
                        colors = CheckboxDefaults.colors(
                            checkedColor = p.cyan,
                            uncheckedColor = p.textSecondary
                        )
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        TechnicalLtrText(
                            text = mod.fileName,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = formatBytes(mod.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary
                            )
                            if (mod.isBase) {
                                StatusPill(text = "Base (Required)", color = p.primary)
                            }
                            if (mod.abiTag.isNotBlank()) {
                                StatusPill(text = mod.abiTag, color = p.violet)
                            }
                            if (mod.densityTag.isNotBlank()) {
                                StatusPill(text = mod.densityTag, color = p.cyan)
                            }
                            if (mod.localeTag.isNotBlank()) {
                                StatusPill(text = mod.localeTag, color = p.warning)
                            }
                            if (mod.matchesDevice && !mod.isBase) {
                                StatusPill(text = "Matches Device", color = p.success)
                            }
                        }
                    }
                }
            }
        }
    }
}
