package com.example.ui.screens.apktool

import android.content.Intent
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.example.ui.components.StudioSearchablePickerSheet
import com.example.ui.components.resolveStudioFileVisual
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ApkToolRepository
import com.example.data.TechnicalLtrText
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.data.tr
import com.example.model.ApkModOperationReport
import com.example.model.ApkQuickEditData
import com.example.model.DexToolkitReport
import com.example.model.SigningKeyInfo
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import java.io.File

@Composable
fun ApkCloneToolPanel(
    data: ApkQuickEditData,
    signingKeys: List<SigningKeyInfo>,
    signEnabled: Boolean,
    selectedKey: SigningKeyInfo? = null,
    password: String = "",
    onSelectKey: (SigningKeyInfo?) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onCloneSave: (BinaryXmlEditorEngine.QuickEditSpec, Boolean, SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit
) {
    val p = StudioTheme.palette
    var newPkg by remember(data.packageName) { mutableStateOf("${data.packageName}.clone") }
    var newLabel by remember(data.appName) {
        mutableStateOf(
            if (data.appName.isBlank() || data.appName.trim().startsWith("@0x")) {
                "Cloned App"
            } else {
                "${data.appName} Clone"
            }
        )
    }
    var rewriteProviders by remember { mutableStateOf(true) }

    GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(tr("Clone APK Configuration"), style = MaterialTheme.typography.titleMedium, color = p.text)
        Spacer(Modifier.height(6.dp))
        Text("Source Package: ${data.packageName}", style = MaterialTheme.typography.bodySmall, color = p.cyan)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = newPkg,
            onValueChange = { newPkg = it },
            label = { Text(tr("Package name")) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("clone_apk_package_input")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newLabel,
            onValueChange = { newLabel = it },
            label = { Text(tr("App name")) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("clone_apk_label_input")
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                tr("Rewrite Provider Authorities (Avoid Conflict)"),
                style = MaterialTheme.typography.bodySmall,
                color = p.text,
                modifier = Modifier.weight(1f)
            )
            SoftSwitch(checked = rewriteProviders, onCheckedChange = { rewriteProviders = it })
        }
        Spacer(Modifier.height(10.dp))
        SigningKeyRowPicker(
            signingKeys = signingKeys,
            selectedKey = selectedKey,
            password = password,
            onSelectKey = onSelectKey,
            onPasswordChange = onPasswordChange
        )
        Spacer(Modifier.height(12.dp))
        StudioPrimaryButton(
            text = tr("Clone APK"),
            icon = Icons.Rounded.ContentCopy,
            onClick = {
                val pkg = newPkg.trim()
                if (!Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(pkg)) {
                    onShowMessage("Invalid clone package ID.", true)
                    return@StudioPrimaryButton
                }
                if (pkg == data.packageName) {
                    onShowMessage("Use a different package ID than original (${data.packageName}).", true)
                    return@StudioPrimaryButton
                }
                if (selectedKey != null && password.isBlank()) {
                    onShowMessage("Enter keystore password.", true)
                    return@StudioPrimaryButton
                }
                val spec = BinaryXmlEditorEngine.QuickEditSpec().apply {
                    packageName = pkg
                    appName = newLabel.trim()
                    originalPackageName = data.packageName
                    rewriteAuthoritiesForClone = rewriteProviders
                }
                onCloneSave(spec, signEnabled, selectedKey, password)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("clone_apk_execute_btn")
        )
    }
}

@Composable
fun ApkSignToolPanel(
    loadedApkName: String,
    isSigned: Boolean,
    signingKeys: List<SigningKeyInfo>,
    selectedKey: SigningKeyInfo? = null,
    password: String = "",
    onSelectKey: (SigningKeyInfo?) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onSignApk: (SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit
) {
    val p = StudioTheme.palette

    GlassCard(glowAccent = p.success, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Sign APK"), style = MaterialTheme.typography.titleMedium, color = p.text)
            StatusPill(
                text = if (isSigned) "Signature Present" else "Unsigned",
                color = if (isSigned) p.success else p.warning
            )
        }
        Spacer(Modifier.height(6.dp))
        TechnicalLtrText(loadedApkName, style = MaterialTheme.typography.bodySmall, color = p.cyan)
        Spacer(Modifier.height(10.dp))
        SigningKeyRowPicker(
            signingKeys = signingKeys,
            selectedKey = selectedKey,
            password = password,
            onSelectKey = onSelectKey,
            onPasswordChange = onPasswordChange
        )
        Spacer(Modifier.height(12.dp))
        StudioPrimaryButton(
            text = tr("Sign & Align Output APK"),
            icon = Icons.Rounded.Key,
            onClick = {
                if (selectedKey != null && password.isBlank()) {
                    onShowMessage("Enter password for key '${selectedKey.alias}'.", true)
                } else {
                    onSignApk(selectedKey, password)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("toolkit_sign_apk_btn")
        )
    }
}

@Composable
fun ApkOptimizeResourcesPanel(
    loadedApkName: String,
    stripJunk: Boolean,
    signEnabled: Boolean,
    signingKeys: List<SigningKeyInfo>,
    selectedKey: SigningKeyInfo? = null,
    password: String = "",
    onSelectKey: (SigningKeyInfo?) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onToggleStripJunk: (Boolean) -> Unit,
    onOptimize: (Boolean, Boolean, SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit = { _, _ -> }
) {
    val p = StudioTheme.palette

    GlassCard(glowAccent = p.violet, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(tr("Optimize & Resources"), style = MaterialTheme.typography.titleMedium, color = p.text)
        Spacer(Modifier.height(4.dp))
        Text(
            "Scans obfuscated/short res/ names, detects duplicate asset payloads via CRC32+size, strips junk, recompresses at Deflate L9 & ZipAligns.",
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        TechnicalLtrText("Target: $loadedApkName", style = MaterialTheme.typography.labelSmall, color = p.cyan)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Strip Junk & Temp Metadata"), style = MaterialTheme.typography.bodySmall, color = p.text)
            SoftSwitch(checked = stripJunk, onCheckedChange = onToggleStripJunk)
        }
        Spacer(Modifier.height(10.dp))
        SigningKeyRowPicker(signingKeys, selectedKey, password, onSelectKey, onPasswordChange)
        Spacer(Modifier.height(12.dp))
        StudioPrimaryButton(
            text = tr("Optimize & Audit APK"),
            icon = Icons.Rounded.AutoFixHigh,
            onClick = {
                if (signEnabled && selectedKey != null && password.isBlank()) {
                    onShowMessage("Enter keystore password for '${selectedKey.alias}'.", true)
                } else {
                    onOptimize(stripJunk, signEnabled, selectedKey, password)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("toolkit_optimize_apk_btn")
        )
    }
}

@Composable
fun ApkDexRedivisionPanel(
    report: DexToolkitReport?,
    signEnabled: Boolean,
    signingKeys: List<SigningKeyInfo>,
    selectedKey: SigningKeyInfo? = null,
    password: String = "",
    onSelectKey: (SigningKeyInfo?) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onRedivide: (Boolean, Boolean, Boolean, SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit = { _, _ -> }
) {
    val p = StudioTheme.palette
    var deduplicate by remember { mutableStateOf(true) }
    var repairHeaders by remember { mutableStateOf(true) }

    GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(tr("Dex Redivision"), style = MaterialTheme.typography.titleMedium, color = p.text)
        Spacer(Modifier.height(6.dp))
        report?.let { rep ->
            Text(
                "${rep.dexFiles.size} DEX file(s) • ${rep.totalClasses} classes • ${rep.totalMethods} methods • ${rep.obfuscatedClassCount} short/obfuscated",
                style = MaterialTheme.typography.bodySmall,
                color = p.cyan
            )
            Spacer(Modifier.height(6.dp))
            rep.dexFiles.forEach { df ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TechnicalLtrText(
                        "${df.entryName} (v${df.version})",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.text
                    )
                    StatusPill(
                        text = if (df.checksumValid && df.sha1Valid) "CRC+SHA1 OK" else "Repair Needed",
                        color = if (df.checksumValid && df.sha1Valid) p.success else p.warning
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Deduplicate Identical DEX Files"), style = MaterialTheme.typography.bodySmall, color = p.text)
            SoftSwitch(checked = deduplicate, onCheckedChange = { deduplicate = it })
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Repair Adler32 & SHA-1 Checksums"), style = MaterialTheme.typography.bodySmall, color = p.text)
            SoftSwitch(checked = repairHeaders, onCheckedChange = { repairHeaders = it })
        }
        Spacer(Modifier.height(10.dp))
        SigningKeyRowPicker(signingKeys, selectedKey, password, onSelectKey, onPasswordChange)
        Spacer(Modifier.height(12.dp))
        StudioPrimaryButton(
            text = tr("Run DEX Redivision"),
            icon = Icons.Rounded.Code,
            onClick = {
                if (signEnabled && selectedKey != null && password.isBlank()) {
                    onShowMessage("Enter keystore password for '${selectedKey.alias}'.", true)
                } else {
                    onRedivide(deduplicate, repairHeaders, signEnabled, selectedKey, password)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("toolkit_dex_redivision_btn")
        )
    }
}

@Composable
fun ApkDexStringsAndAuditPanel(
    report: DexToolkitReport?,
    onScanDex: (String) -> Unit
) {
    val p = StudioTheme.palette
    var filterQuery by remember { mutableStateOf("") }
    var showDecodedTab by remember { mutableStateOf(true) }

    GlassCard(glowAccent = p.warning, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(tr("DEX Strings & Audit"), style = MaterialTheme.typography.titleMedium, color = p.text)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                label = { Text("Filter strings / Base64 / URLs...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            SoftChip(
                label = "Scan DEX Pool",
                selected = true,
                icon = Icons.Rounded.Search,
                onClick = { onScanDex(filterQuery.trim()) },
                modifier = Modifier.testTag("toolkit_scan_dex_btn")
            )
        }

        if (report != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(text = "${report.dexFiles.size} DEX", color = p.cyan)
                StatusPill(text = "${report.obfuscatedClassCount} Short Classes", color = p.warning)
                if (report.protectionsFound.isEmpty()) {
                    StatusPill(text = "No Packer Stubs", color = p.success)
                } else {
                    report.protectionsFound.forEach { prot ->
                        StatusPill(text = prot, color = p.error)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftChip(
                    label = "Decoded (${report.decodedStrings.size})",
                    selected = showDecodedTab,
                    onClick = { showDecodedTab = true }
                )
                SoftChip(
                    label = "String Pool (${report.sampleStrings.size})",
                    selected = !showDecodedTab,
                    onClick = { showDecodedTab = false }
                )
            }

            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showDecodedTab) {
                    items(report.decodedStrings) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.elevated)
                                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(item.dexEntry, style = MaterialTheme.typography.labelSmall, color = p.cyan)
                                StatusPill(text = item.encodingKind, color = p.violet)
                            }
                            TechnicalLtrText(item.rawValue, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
                            TechnicalLtrText("-> ${item.decodedValue}", style = MaterialTheme.typography.bodySmall, color = p.success)
                        }
                    }
                } else {
                    items(report.sampleStrings) { strVal ->
                        TechnicalLtrText(
                            text = strVal,
                            style = MaterialTheme.typography.labelSmall,
                            color = p.text,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.elevated)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ApkXmlBatchEditPanel(
    xmlEntries: List<String>,
    selectedStrings: List<String>,
    signEnabled: Boolean,
    signingKeys: List<SigningKeyInfo>,
    selectedKey: SigningKeyInfo? = null,
    password: String = "",
    onSelectKey: (SigningKeyInfo?) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onLoadXmlEntry: (String) -> Unit,
    onBatchPatch: (Map<String, String>, Boolean, Boolean, SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit
) {
    val p = StudioTheme.palette
    var activeEntry by remember(xmlEntries) { mutableStateOf(xmlEntries.firstOrNull().orEmpty()) }
    var showEntryMenu by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var exactMatch by remember { mutableStateOf(false) }

    GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(tr("XML Batch & Translate"), style = MaterialTheme.typography.titleMedium, color = p.text)
        Spacer(Modifier.height(8.dp))

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .clickable(enabled = xmlEntries.isNotEmpty()) { showEntryMenu = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TechnicalLtrText(
                    text = activeEntry.ifBlank { "No binary XML entries" },
                    style = MaterialTheme.typography.bodySmall,
                    color = p.cyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = p.cyan)
            }
            if (showEntryMenu) {
                StudioSearchablePickerSheet(
                    title = tr("Binary XML Entries"),
                    subtitle = tr("Select a compiled XML file to inspect & batch edit"),
                    items = xmlEntries,
                    onDismiss = { showEntryMenu = false },
                    itemKey = { it },
                    itemTitle = { it.substringAfterLast('/') },
                    itemSubtitle = { it.substringBeforeLast('/', "root") },
                    itemBadge = { resolveStudioFileVisual(it, p).badge },
                    itemIcon = { resolveStudioFileVisual(it, p).icon },
                    itemAccent = { resolveStudioFileVisual(it, p).color },
                    isSelected = { it == activeEntry },
                    onSelect = { entry ->
                        activeEntry = entry
                        onLoadXmlEntry(entry)
                    },
                    searchPlaceholder = tr("Filter XML entries..."),
                    headerIcon = Icons.Rounded.Code,
                    sheetTestTag = "xml_entry_picker_sheet"
                )
            }
        }

        if (selectedStrings.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Tap any string below to load into Find box:", style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                selectedStrings.take(20).forEach { s ->
                    SoftChip(
                        label = s.take(26),
                        selected = findText == s,
                        onClick = { findText = s }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = findText,
            onValueChange = { findText = it },
            label = { Text("Find text across binary XML pools") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("xml_batch_find_input")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = replaceText,
            onValueChange = { replaceText = it },
            label = { Text("Replace / Translate with") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("xml_batch_replace_input")
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Exact String Match"), style = MaterialTheme.typography.bodySmall, color = p.text)
            SoftSwitch(checked = exactMatch, onCheckedChange = { exactMatch = it })
        }
        Spacer(Modifier.height(8.dp))
        SigningKeyRowPicker(signingKeys, selectedKey, password, onSelectKey, onPasswordChange)
        Spacer(Modifier.height(12.dp))
        StudioPrimaryButton(
            text = tr("Patch All Binary XMLs"),
            icon = Icons.Rounded.AutoFixHigh,
            onClick = {
                if (findText.isBlank()) {
                    onShowMessage("Enter search text to replace.", true)
                } else if (signEnabled && selectedKey != null && password.isBlank()) {
                    onShowMessage("Enter keystore password for '${selectedKey.alias}'.", true)
                } else {
                    onBatchPatch(mapOf(findText to replaceText), exactMatch, signEnabled, selectedKey, password)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("toolkit_xml_patch_btn")
        )
    }
}

@Composable
fun ApkManifestFlagsPanel(
    data: ApkQuickEditData,
    signEnabled: Boolean,
    signingKeys: List<SigningKeyInfo>,
    selectedKey: SigningKeyInfo? = null,
    password: String = "",
    onSelectKey: (SigningKeyInfo?) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onApplyFlags: (BinaryXmlEditorEngine.QuickEditSpec, Boolean, SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit = { _, _ -> }
) {
    val p = StudioTheme.palette
    var debuggable by remember(data.sourceApkPath, data.debuggable) { mutableStateOf(data.debuggable) }
    var allowBackup by remember(data.sourceApkPath, data.allowBackup) { mutableStateOf(data.allowBackup) }
    var cleartext by remember(data.sourceApkPath, data.usesCleartextTraffic) { mutableStateOf(data.usesCleartextTraffic) }
    var androidTv by remember(data.sourceApkPath, data.androidTvAdapted) { mutableStateOf(data.androidTvAdapted) }
    var docsProvider by remember(data.sourceApkPath, data.hasDocumentsProvider) { mutableStateOf(data.hasDocumentsProvider) }

    GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(tr("Manifest & Provider"), style = MaterialTheme.typography.titleMedium, color = p.text)
        Spacer(Modifier.height(8.dp))
        FlagToggleRow(tr("Set APK as debuggable"), debuggable) { debuggable = it }
        FlagToggleRow("android:allowBackup", allowBackup) { allowBackup = it }
        FlagToggleRow("android:usesCleartextTraffic", cleartext) { cleartext = it }
        FlagToggleRow(tr("Adapt for Android TV"), androidTv) { androidTv = it }
        FlagToggleRow(tr("Export DocumentsProvider (If present in DEX)"), docsProvider) { docsProvider = it }
        if (docsProvider && !data.hasDocumentsProvider) {
            Text(
                tr("Exports existing DocumentsProvider tags safely without injecting missing DEX classes."),
                style = MaterialTheme.typography.labelSmall,
                color = p.warning,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        SigningKeyRowPicker(signingKeys, selectedKey, password, onSelectKey, onPasswordChange)
        Spacer(Modifier.height(12.dp))
        StudioPrimaryButton(
            text = tr("Apply Manifest Flags"),
            icon = Icons.Rounded.Shield,
            onClick = {
                if (signEnabled && selectedKey != null && password.isBlank()) {
                    onShowMessage("Enter keystore password for '${selectedKey.alias}'.", true)
                    return@StudioPrimaryButton
                }
                val spec = BinaryXmlEditorEngine.QuickEditSpec().apply {
                    this.debuggable = debuggable
                    this.allowBackup = allowBackup
                    this.usesCleartextTraffic = cleartext
                    this.androidTvAdapted = androidTv
                    this.enableDocumentsProvider = docsProvider
                    this.originalPackageName = data.packageName
                }
                onApplyFlags(spec, signEnabled, selectedKey, password)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("toolkit_apply_flags_btn")
        )
    }
}

@Composable
private fun FlagToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.elevated)
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = p.text, modifier = Modifier.weight(1f))
        SoftSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SigningKeyRowPicker(
    signingKeys: List<SigningKeyInfo>,
    selectedKey: SigningKeyInfo?,
    password: String,
    onSelectKey: (SigningKeyInfo?) -> Unit,
    onPasswordChange: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SoftChip(
            label = "Quick Dev EC-P256",
            selected = selectedKey == null,
            icon = Icons.Rounded.Key,
            onClick = { onSelectKey(null) }
        )
        signingKeys.forEach { key ->
            SoftChip(
                label = key.alias,
                selected = selectedKey?.keystoreFileName == key.keystoreFileName,
                icon = Icons.Rounded.Key,
                onClick = { onSelectKey(key) }
            )
        }
    }
    if (selectedKey != null) {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { Text("Password for ${selectedKey.alias}") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun ApkModOperationResultCard(
    report: ApkModOperationReport,
    apkRepo: ApkToolRepository,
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
            .testTag("apk_mod_operation_result_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(report.operationTitle, style = MaterialTheme.typography.titleMedium, color = p.text)
                TechnicalLtrText(report.outputFileName, style = MaterialTheme.typography.bodySmall, color = p.cyan)
            }
            StatusPill(
                text = if (report.signed) "Signed v1+v2" else "Unsigned",
                color = if (report.signed) p.success else p.warning
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(report.summaryDetail, style = MaterialTheme.typography.bodySmall, color = p.text, fontWeight = FontWeight.SemiBold)
        Text("${tr("Size:")} ${formatBytes(report.outputSizeBytes)}", style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
        report.savedToPublicLabel?.let { saved ->
            Text("${tr("Saved:")} $saved", style = MaterialTheme.typography.labelSmall, color = p.success, fontFamily = JetBrainsMonoFontFamily)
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
                        context.startActivity(Intent.createChooser(share, "Share Modified APK"))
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
