package com.example.ui.screens.tkgit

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.tr
import com.example.data.db.TkGitBuildHistoryEntity
import com.example.data.tkgit.TkGitController
import com.example.data.tkgit.TkGitKeystoreProfile
import com.example.data.tkgit.TkGitRepairTier
import com.example.data.tkgit.TkGitUiState
import com.example.model.ProjectMetadata
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftControl
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioTheme
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun TkGitProjectsAndAnalysisSection(
    tkGitState: TkGitUiState,
    projects: List<ProjectMetadata>,
    controller: TkGitController,
    onImportZip: () -> Unit,
    onOpenExplorer: (ProjectMetadata) -> Unit
) {
    val p = StudioTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("Project Manager (${projects.size})"), style = MaterialTheme.typography.titleMedium, color = p.text)
                StudioPrimaryButton(text = "Import ZIP", icon = Icons.Rounded.FolderOpen, onClick = onImportZip)
            }
            Spacer(Modifier.height(8.dp))
            projects.forEach { proj ->
                val isSel = proj.id == tkGitState.selectedProjectId
                SoftControl(
                    onClick = { controller.selectProject(proj) },
                    accent = if (isSel) p.cyan else null,
                    contentPadding = PaddingValues(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(proj.name, style = MaterialTheme.typography.titleSmall, color = p.text)
                            Text("${tr(proj.type.label)} • ${proj.fileCount} ${tr("files")} • ${formatBytes(proj.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                        SoftChip(label = "Files", selected = false, onClick = { onOpenExplorer(proj) })
                    }
                }
            }
        }

        tkGitState.analysis?.let { a ->
            GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
                Text(tr("Project Analysis Report"), style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(6.dp))
                Text("${tr("Build Kind:")} ${tr(a.buildTypeKind.label)}", style = MaterialTheme.typography.bodySmall, color = p.text)
                Text("${tr("Gradle DSL:")} ${a.gradleDslLabel} • ${tr("Wrapper:")} ${a.gradleWrapperVersion ?: tr("None")} • ${tr("Version Catalog:")} ${if (a.hasVersionCatalog) tr("Yes") else tr("No")}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                Text("AGP: ${a.agpVersion ?: tr("None")} • Kotlin: ${a.kotlinPluginVersion ?: tr("None")} • Java: ${a.requiredJavaVersion ?: "?"}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                Text("${tr("Sources:")} ${a.totalKotlinFiles} .kt, ${a.totalJavaFiles} .java, ${a.totalXmlFiles} .xml, ${a.totalAssetFiles} ${tr("assets")} • NDK: ${if (a.hasNativeNdk) tr("Yes") else tr("No")}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                Text("${tr("Package ID:")} ${a.manifestPackageId ?: tr("Not declared")} • ${tr("Main Module:")} ${a.mainAppModule ?: tr("Single Workspace")}", style = MaterialTheme.typography.bodySmall, color = p.cyan)

                if (a.modules.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Detected Modules (${a.modules.size})"), style = MaterialTheme.typography.titleSmall, color = p.text)
                    a.modules.forEach { mod ->
                        Text(
                            "• ${mod.gradlePath} (${if (mod.isApplication) "App" else if (mod.isLibrary) "Library" else "Module"}, compileSdk=${mod.compileSdk ?: "?"}, min=${mod.minSdk ?: "?"}, target=${mod.targetSdk ?: "?"}, deps=${mod.declaredDependencies.size})",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                }
                val activeSelProj = projects.firstOrNull { it.id == a.projectId }
                if (activeSelProj != null && tkGitState.missingBuildFiles.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${tr("Missing build/CI files:")} ${tkGitState.missingBuildFiles.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.warning
                    )
                    Spacer(Modifier.height(6.dp))
                    StudioPrimaryButton(
                        text = "Add Gradle & CI Build Files",
                        icon = Icons.Rounded.Build,
                        onClick = { controller.scaffoldGradleAndCiFiles(activeSelProj) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (activeSelProj != null) {
                    Spacer(Modifier.height(6.dp))
                    StatusPill(text = tr("Build Files Ready"), color = p.success)
                }
            }
        }
    }
}

@Composable
fun TkGitToolchainAndCacheSection(
    tkGitState: TkGitUiState,
    controller: TkGitController
) {
    val p = StudioTheme.palette
    val report = tkGitState.toolchainReport
    val cachedList = remember(tkGitState.analysis?.analyzedAt) {
        controller.toolchainEngine.inspectCachedPackages()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (report != null) {
            GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(14.dp)) {
                Text(tr("Toolchain Managers (JDK / Gradle / SDK / Build Tools / Kotlin)"), style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(8.dp))
                report.slots.forEach { slot ->
                    val statusColor = when (slot.status) {
                        "AVAILABLE" -> p.success
                        "PARTIAL" -> p.warning
                        else -> p.error
                    }
                    SoftControl(
                        onClick = {},
                        contentPadding = PaddingValues(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr(slot.title), style = MaterialTheme.typography.titleSmall, color = p.text, modifier = Modifier.weight(1f))
                                StatusPill(text = slot.status, color = statusColor)
                            }
                            Text("${tr("Required:")} ${slot.requiredByProject} | ${tr("Detected:")} ${slot.installedVersion}", style = MaterialTheme.typography.bodySmall, color = p.cyan)
                            Text(tr(slot.detail), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                    }
                }
            }

            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Text(tr("Compatibility Matrix"), style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(6.dp))
                report.compatibilityMatrix.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.componentPair, style = MaterialTheme.typography.titleSmall, color = p.text)
                            Text(tr(row.explanation), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                        StatusPill(
                            text = if (row.compatible) "OK" else "CONFLICT",
                            color = if (row.compatible) p.success else p.error
                        )
                    }
                }
            }

            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Text(tr("Dependency Cache & Missing Artifacts"), style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(6.dp))
                Text("${tr("Local cache dir:")} TK_Git/Dependencies/ (${cachedList.size} ${tr("cached files")})", style = MaterialTheme.typography.bodySmall, color = p.cyan)
                Text("${tr("Declared plugins:")} ${report.declaredPlugins.size} • ${tr("Declared artifacts:")} ${report.declaredDependencies.size} • ${tr("Missing:")} ${report.missingDependencies.size}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                if (report.versionConflicts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Version Conflicts:"), style = MaterialTheme.typography.titleSmall, color = p.error)
                    report.versionConflicts.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = p.error) }
                }
                if (report.missingDependencies.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Missing Local Dependencies:"), style = MaterialTheme.typography.titleSmall, color = p.warning)
                    report.missingDependencies.take(20).forEach {
                        Text("• $it", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                StudioSecondaryButton(
                    text = "Clean Temporary Staging",
                    onClick = { controller.cleanTempWorkspace() }
                )
            }
        }
    }
}

@Composable
fun TkGitSecurityAndKeystoreSection(
    tkGitState: TkGitUiState,
    controller: TkGitController
) {
    val p = StudioTheme.palette
    var showCreateDialog by remember { mutableStateOf(false) }
    var importPasswordPrompt by remember { mutableStateOf(false) }
    var importPassText by remember { mutableStateOf("") }
    var importAliasText by remember { mutableStateOf("") }
    var validateTarget by remember { mutableStateOf<TkGitKeystoreProfile?>(null) }
    var validatePassText by remember { mutableStateOf("") }

    val ksPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            controller.importKeystoreUri(uri, importPassText, importAliasText)
            importPassText = ""
            importAliasText = ""
        }
    }
    val apkVerifyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.verifyApkUri(uri)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Keystore Manager
        GlassCard(glowAccent = p.primary, contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("Keystore Manager (${tkGitState.keystoreProfiles.size})"), style = MaterialTheme.typography.titleMedium, color = p.text)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioSecondaryButton(text = "Import", icon = Icons.Rounded.Key, onClick = { importPasswordPrompt = true })
                    StudioPrimaryButton(text = "New Key", onClick = { showCreateDialog = true })
                }
            }
            Spacer(Modifier.height(8.dp))
            if (tkGitState.keystoreProfiles.isEmpty()) {
                Text(tr("No release keystores imported or generated yet."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            } else {
                tkGitState.keystoreProfiles.forEach { ks ->
                    val selected = tkGitState.buildConfig.selectedKeystoreId == ks.id
                    SoftControl(
                        onClick = { controller.updateBuildConfig { it.copy(selectedKeystoreId = ks.id) } },
                        accent = if (selected) p.cyan else null,
                        contentPadding = PaddingValues(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${ks.alias} (${ks.format})", style = MaterialTheme.typography.titleSmall, color = p.text, modifier = Modifier.weight(1f))
                                StatusPill(text = "${ks.algorithm}-${ks.keySize}", color = if (selected) p.success else p.cyan)
                            }
                            Text("SHA-256: ${ks.sha256Fingerprint.take(29)}...", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SoftChip(label = "Validate", selected = false, onClick = { validateTarget = ks })
                                SoftChip(label = "Backup", selected = false, icon = Icons.Rounded.Backup, onClick = { controller.backupKeystore(ks) })
                                SoftChip(label = "Delete", selected = false, icon = Icons.Rounded.Delete, onClick = { controller.deleteKeystore(ks) })
                            }
                        }
                    }
                }
            }
        }

        // APK Signature Verification
        GlassCard(glowAccent = p.cyan, contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("APK Signature Verification"), style = MaterialTheme.typography.titleMedium, color = p.text)
                StudioSecondaryButton(
                    text = "Verify APK",
                    icon = Icons.Rounded.VerifiedUser,
                    onClick = { apkVerifyPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) }
                )
            }
            Spacer(Modifier.height(8.dp))
            tkGitState.activeVerificationReport?.let { v ->
                StatusPill(
                    text = if (v.allPassed) "VERIFIED (${v.signingSchemes.joinToString("+")})" else "VERIFICATION FAILED",
                    color = if (v.allPassed) p.success else p.error
                )
                Spacer(Modifier.height(6.dp))
                Text("${tr("Package:")} ${v.packageName} • ${tr("Version:")} ${v.versionName} (${v.versionCode})", style = MaterialTheme.typography.bodySmall, color = p.text)
                Text("SDK: min=${v.minSdk ?: "?"} target=${v.targetSdk ?: "?"} • ZipAlign=${v.isZipAligned} • ${tr("Size")}=${formatBytes(v.fileSizeBytes)}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                Text("APK SHA-256: ${v.apkSha256}", style = MaterialTheme.typography.bodySmall, color = p.cyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                v.certFingerprints.forEach { fp ->
                    Text("Cert SHA-256: $fp", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
            } ?: Text(tr("Build an APK or select an existing APK to run manifest + ZipAlign + v1/v2/v3 verification."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        }

        // Project Security Scanner
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = p.violet)
                Text(tr("Project Security Scanner (${tkGitState.securityFindings.size})"), style = MaterialTheme.typography.titleMedium, color = p.text)
            }
            Spacer(Modifier.height(6.dp))
            if (tkGitState.securityFindings.isEmpty()) {
                Text(tr("No high-risk script or secret warnings found in selected workspace."), style = MaterialTheme.typography.bodySmall, color = p.success)
            } else {
                tkGitState.securityFindings.forEach { w ->
                    Text("• $w", style = MaterialTheme.typography.bodySmall, color = p.warning)
                }
            }
        }
    }

    if (showCreateDialog) {
        var alias by remember { mutableStateOf("tkgit_release") }
        var cn by remember { mutableStateOf("MR TK") }
        var org by remember { mutableStateOf("TK OFFICIAL") }
        var algo by remember { mutableStateOf("EC") }
        var pass by remember { mutableStateOf("") }
        StudioDialog(
            title = "Generate Encrypted Keystore",
            onDismiss = { showCreateDialog = false },
            confirmText = "Generate",
            onConfirm = {
                if (pass.length >= 6) {
                    controller.generateKeystore(alias, cn, org, algo, if (algo == "EC") 256 else 2048, 25, pass)
                    showCreateDialog = false
                }
            }
        ) {
            OutlinedTextField(value = alias, onValueChange = { alias = it }, label = { Text(tr("Key Alias")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = cn, onValueChange = { cn = it }, label = { Text(tr("Owner / CN")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = org, onValueChange = { org = it }, label = { Text(tr("Organization")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftChip(label = "EC P-256", selected = algo == "EC", onClick = { algo = "EC" })
                SoftChip(label = "RSA 2048", selected = algo == "RSA", onClick = { algo = "RSA" })
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text(tr("Keystore Password (min 6 chars)")) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            if (pass.length < 6) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = tr("Enter at least 6 characters to encrypt the private key."),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pass.isEmpty()) p.textSecondary else p.warning
                )
            }
        }
    }

    if (importPasswordPrompt) {
        StudioDialog(
            title = "Import JKS / PKCS12 / BKS Keystore",
            onDismiss = { importPasswordPrompt = false },
            confirmText = "Choose File",
            onConfirm = {
                importPasswordPrompt = false
                ksPicker.launch(arrayOf("*/*"))
            }
        ) {
            OutlinedTextField(value = importPassText, onValueChange = { importPassText = it }, label = { Text(tr("Keystore Password")) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = importAliasText, onValueChange = { importAliasText = it }, label = { Text(tr("Key Alias (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
    }

    validateTarget?.let { target ->
        StudioDialog(
            title = "Validate '${target.alias}'",
            onDismiss = { validateTarget = null },
            confirmText = "Verify Password",
            onConfirm = {
                controller.validateKeystore(target, validatePassText)
                validatePassText = ""
                validateTarget = null
            }
        ) {
            OutlinedTextField(
                value = validatePassText,
                onValueChange = { validatePassText = it },
                label = { Text(tr("Keystore Password")) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun TkGitReportsHistoryAndQaSection(
    tkGitState: TkGitUiState,
    buildHistory: List<TkGitBuildHistoryEntity>,
    selectedProject: ProjectMetadata?,
    controller: TkGitController,
    onSaveLogs: () -> Unit
) {
    val p = StudioTheme.palette
    var historyQuery by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Error Analyzer & 3-Tier Controlled Auto Repair
        GlassCard(glowAccent = p.warning, contentPadding = PaddingValues(14.dp)) {
            Text(tr("Error Analyzer & Controlled Repair"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            val errs = tkGitState.lastResult?.errorDiagnostics.orEmpty()
            if (errs.isEmpty()) {
                Text(tr("No build failures recorded for current run."), style = MaterialTheme.typography.bodySmall, color = p.success)
            } else {
                errs.forEach { d ->
                    Text("• [${d.category}] ${tr(d.message)}", style = MaterialTheme.typography.bodySmall, color = p.error)
                    Text("  ${tr("Fix:")} ${tr(d.recommendedSolution)}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
            }
            if (tkGitState.repairProposals.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(tr("Repair Proposals (${tkGitState.repairProposals.size})"), style = MaterialTheme.typography.titleSmall, color = p.cyan)
                tkGitState.repairProposals.forEach { prop ->
                    SoftControl(
                        onClick = { controller.previewRepair(prop) },
                        contentPadding = PaddingValues(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(tr(prop.title), style = MaterialTheme.typography.titleSmall, color = p.text, modifier = Modifier.weight(1f))
                                StatusPill(
                                    text = prop.tier.label,
                                    color = when (prop.tier) {
                                        TkGitRepairTier.SAFE_AUTO_FIX -> p.success
                                        TkGitRepairTier.APPROVAL_REQUIRED -> p.cyan
                                        TkGitRepairTier.MANUAL_REPAIR -> p.warning
                                    }
                                )
                            }
                            Text(tr(prop.summary), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StudioSecondaryButton(text = "Export Console Logs (.txt)", onClick = onSaveLogs)
        }

        // Room Build History
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            Text(tr("Room Build History (${buildHistory.size})"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = historyQuery,
                onValueChange = { historyQuery = it },
                label = { Text(tr("Filter builds...")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            val filtered = remember(buildHistory, historyQuery) {
                if (historyQuery.isBlank()) buildHistory
                else buildHistory.filter {
                    it.projectName.contains(historyQuery, true) ||
                        it.buildStatus.contains(historyQuery, true) ||
                        it.packageName.contains(historyQuery, true)
                }
            }
            if (filtered.isEmpty()) {
                Text(tr("No saved TK Git build records."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            } else {
                filtered.take(20).forEach { rec ->
                    val statusColor = when (rec.buildStatus) {
                        "COMPLETED" -> p.success
                        "BLOCKED" -> p.warning
                        else -> p.error
                    }
                    SoftControl(
                        onClick = {
                            if (rec.apkLocation.isNotBlank()) controller.verifyApkFile(File(rec.apkLocation))
                        },
                        contentPadding = PaddingValues(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${rec.projectName} (${rec.buildVariant})", style = MaterialTheme.typography.titleSmall, color = p.text, modifier = Modifier.weight(1f))
                                StatusPill(text = rec.buildStatus, color = statusColor)
                            }
                            Text(
                                "${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(rec.buildDate))} • ${rec.buildDurationMs}ms • Sig=${rec.signingVerified}",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                SoftChip(label = "Delete", selected = false, onClick = { controller.deleteHistoryEntry(rec.buildId) })
                            }
                        }
                    }
                }
            }
        }

        // TK Git Settings
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            val s = tkGitState.buildSettings
            Text(tr("TK Git Engine Settings"), style = MaterialTheme.typography.titleMedium, color = p.text)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Strict Offline Mode Default"), style = MaterialTheme.typography.bodyMedium, color = p.text)
                SoftSwitch(checked = s.strictOfflineDefault, onCheckedChange = { c -> controller.updateSettings { it.copy(strictOfflineDefault = c) } })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Untrusted Gradle Script Prompt"), style = MaterialTheme.typography.bodyMedium, color = p.text)
                SoftSwitch(checked = s.warnUntrustedGradleScripts, onCheckedChange = { c -> controller.updateSettings { it.copy(warnUntrustedGradleScripts = c) } })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Allow On-Device UI-AST Fallback Packaging"), style = MaterialTheme.typography.bodyMedium, color = p.text)
                SoftSwitch(checked = s.preferUiAstPackagingWhenCompatible, onCheckedChange = { c -> controller.updateSettings { it.copy(preferUiAstPackagingWhenCompatible = c) } })
            }
            Text("${tr("Storage Workspace:")} ${tkGitState.storageRootPath}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        }

        // 20-Item Functional Test Matrix
        if (tkGitState.testMatrixResults.isNotEmpty()) {
            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Text(tr("20-Item Functional Test Matrix"), style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(6.dp))
                tkGitState.testMatrixResults.forEach { row ->
                    val col = when (row.status) {
                        "PASSED", "VERIFIED_IN_TEST_SUITE" -> p.success
                        "BLOCKED_PLATFORM" -> p.warning
                        else -> p.error
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${row.testNumber}. ${tr(row.title)}", style = MaterialTheme.typography.bodySmall, color = p.text)
                            Text(tr(row.actualResult), style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
                        }
                        StatusPill(text = row.status, color = col)
                    }
                }
            }
        }
    }
}
