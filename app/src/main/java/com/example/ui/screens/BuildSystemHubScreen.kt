package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.buildsystem.controller.TkBuildSystemController
import com.example.buildsystem.core.ArtifactTestReport
import com.example.buildsystem.core.BuildJobResult
import com.example.buildsystem.core.BuildTargetType
import com.example.buildsystem.core.DeviceCapabilities
import com.example.buildsystem.core.EngineDescriptor
import com.example.buildsystem.core.EngineHealthState
import com.example.buildsystem.core.OfflineKitReport
import com.example.buildsystem.core.PerformanceMode
import com.example.buildsystem.core.ResourceBudget
import com.example.buildsystem.core.ToolchainDescriptor
import com.example.buildsystem.core.WorkflowMode
import com.example.model.ProjectMetadata
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioIconButton
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSearchablePickerSheet
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun BuildSystemHubScreen(
    projects: List<ProjectMetadata>,
    initialProjectId: String?,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val p = StudioTheme.palette
    val scope = rememberCoroutineScope()
    val controller = remember { TkBuildSystemController(context.applicationContext) }

    BackHandler { onBack() }

    var activeTab by remember { mutableIntStateOf(0) }
    var selectedPerfMode by remember { mutableStateOf(PerformanceMode.BALANCED) }
    var selectedWorkflow by remember { mutableStateOf(WorkflowMode.AUTO) }
    var selectedTarget by remember { mutableStateOf(BuildTargetType.STATIC_WEB) }
    var selectedProjectId by remember { mutableStateOf(initialProjectId ?: projects.firstOrNull()?.id) }
    var showProjectPicker by remember { mutableStateOf(false) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    var caps by remember { mutableStateOf<DeviceCapabilities?>(null) }
    var budget by remember { mutableStateOf<ResourceBudget?>(null) }
    var toolchains by remember { mutableStateOf<List<ToolchainDescriptor>>(emptyList()) }
    var engines by remember { mutableStateOf<List<EngineDescriptor>>(emptyList()) }
    var offlineKit by remember { mutableStateOf<OfflineKitReport?>(null) }
    var preflight by remember { mutableStateOf<TkBuildSystemController.PreflightBundle?>(null) }
    var lastBuild by remember { mutableStateOf<BuildJobResult?>(null) }
    var lastVerify by remember { mutableStateOf<ArtifactTestReport?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var recoveredCount by remember { mutableIntStateOf(0) }

    val artifacts by controller.artifactsFlow.collectAsState(initial = emptyList())
    val recoveryEntries by controller.recoveryFlow.collectAsState(initial = emptyList())
    val selectedProject = projects.firstOrNull { it.id == selectedProjectId } ?: projects.firstOrNull()

    fun refreshTelemetry() {
        scope.launch {
            isBusy = true
            val (c, b, t) = controller.inspectEnvironmentAndPersist(selectedPerfMode)
            val kit = controller.offlineKitManager.verifyKit()
            caps = c
            budget = b
            toolchains = t
            offlineKit = kit
            engines = controller.getEngineMatrix(c, b, t, kit)
            isBusy = false
        }
    }

    LaunchedEffect(Unit) {
        recoveredCount = controller.recoverInterruptedJobsOnStartup()
        refreshTelemetry()
    }

    LaunchedEffect(selectedPerfMode) {
        if (caps != null) refreshTelemetry()
    }

    val tabs = listOf("Overview", "20 Engines", "Build Plan", "Offline Kit", "Artifacts")

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("build_system_hub_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                StudioIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier.testTag("build_hub_back_button")
                )
                Column {
                    Text(
                        text = "TK Build System v2",
                        style = MaterialTheme.typography.headlineSmall,
                        color = p.text
                    )
                    Text(
                        text = "20 Modular Engines • Honest Offline Verification",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
            }
            StudioIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = "Refresh telemetry",
                onClick = { refreshTelemetry() },
                modifier = Modifier.testTag("build_hub_refresh_button")
            )
        }

        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = p.primary,
                trackColor = p.border
            )
            if (statusText.isNotBlank()) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = p.cyan,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                SoftChip(
                    label = label,
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    modifier = Modifier.testTag("build_hub_tab_$idx")
                )
            }
        }

        when (activeTab) {
            0 -> OverviewTab(
                caps = caps,
                budget = budget,
                selectedPerfMode = selectedPerfMode,
                onSelectPerfMode = { selectedPerfMode = it },
                offlineKit = offlineKit,
                recoveredCount = recoveredCount,
                onOpenEngines = { activeTab = 1 },
                onOpenBuildPlan = { activeTab = 2 }
            )
            1 -> EnginesTab(engines = engines)
            2 -> BuildPlanTab(
                selectedProject = selectedProject,
                selectedTarget = selectedTarget,
                selectedWorkflow = selectedWorkflow,
                preflight = preflight,
                lastBuild = lastBuild,
                isBusy = isBusy,
                onOpenProjectPicker = { showProjectPicker = true },
                onOpenTargetPicker = { showTargetPicker = true },
                onSelectWorkflow = { selectedWorkflow = it },
                onRunPreflight = {
                    val proj = selectedProject
                    if (proj == null) {
                        onShowMessage("Create or import a project first.")
                        return@BuildPlanTab
                    }
                    scope.launch {
                        isBusy = true
                        statusText = "Scanning & running 20-engine preflight..."
                        preflight = controller.preflightProject(
                            projectDir = File(proj.directoryPath),
                            projectId = proj.id,
                            projectName = proj.name,
                            target = selectedTarget,
                            variant = if (proj.type.name.contains("ANDROID") || proj.type.name.contains("JAVA")) "debug" else "default",
                            workflowMode = selectedWorkflow,
                            requestedPerfMode = selectedPerfMode
                        )
                        isBusy = false
                        statusText = ""
                    }
                },
                onExecuteBuild = {
                    val proj = selectedProject
                    if (proj == null) {
                        onShowMessage("Select a project first.")
                        return@BuildPlanTab
                    }
                    scope.launch {
                        isBusy = true
                        statusText = "Starting ${selectedTarget.displayName}..."
                        val result = controller.executeBuild(
                            projectDir = File(proj.directoryPath),
                            projectId = proj.id,
                            projectName = proj.name,
                            packageName = proj.packageId,
                            target = selectedTarget,
                            variant = "debug",
                            workflowMode = selectedWorkflow,
                            requestedPerfMode = selectedPerfMode,
                            useForegroundService = true,
                            onProgress = { msg, pct -> statusText = "$pct% • $msg" }
                        )
                        lastBuild = result
                        isBusy = false
                        statusText = ""
                        onShowMessage(result.summaryMessage)
                        refreshTelemetry()
                    }
                }
            )
            3 -> OfflineKitTab(
                offlineKit = offlineKit,
                showLicenses = showLicenses,
                licensesText = remember(showLicenses) {
                    if (showLicenses) controller.offlineKitManager.readLicensesText() else ""
                },
                onToggleLicenses = { showLicenses = !showLicenses },
                onVerifyKit = {
                    offlineKit = controller.offlineKitManager.verifyKit()
                    onShowMessage(offlineKit?.summary ?: "Verification complete")
                }
            )
            4 -> ArtifactsRecoveryTab(
                artifacts = artifacts,
                recoveryEntries = recoveryEntries,
                lastVerify = lastVerify,
                onVerifyArtifact = { path, kind ->
                    lastVerify = controller.testingEngine.testArtifact(File(path), kind)
                    onShowMessage(if (lastVerify?.allPassed == true) "Artifact verification passed" else "Artifact verification found issues")
                },
                onDeleteArtifact = { artId, path ->
                    scope.launch {
                        val deleted = controller.artifactEngine.deleteArtifact(path)
                        controller.dao.deleteArtifact(artId)
                        onShowMessage(if (deleted) "Artifact deleted" else "Removed database record")
                    }
                },
                onClearStaging = {
                    val freed = controller.recoveryEngine.detectAndCleanupOrphanedStaging()
                    onShowMessage("Cleaned ${formatBytes(freed)} of orphaned staging data")
                },
                onClearRecovery = {
                    scope.launch {
                        controller.dao.clearRecoveryEntries()
                        onShowMessage("Recovery notices cleared")
                    }
                }
            )
        }
    }

    if (showProjectPicker) {
        StudioSearchablePickerSheet(
            title = "Select Workspace Project",
            items = projects,
            itemKey = { it.id },
            isSelected = { it.id == selectedProject?.id },
            itemTitle = { it.name },
            itemSubtitle = { "${it.type.label} • ${it.packageId.ifBlank { "No package ID" }}" },
            itemBadge = { it.type.badge },
            onSelect = {
                selectedProjectId = it.id
                preflight = null
                showProjectPicker = false
            },
            onDismiss = { showProjectPicker = false }
        )
    }

    if (showTargetPicker) {
        StudioSearchablePickerSheet(
            title = "Select Build Target",
            items = BuildTargetType.entries,
            itemKey = { it.id },
            isSelected = { it == selectedTarget },
            itemTitle = { it.displayName },
            itemSubtitle = {
                if (it.offlineWrapperCapable) "Offline ready on device (${it.outputExtension})"
                else "Host toolchain gated: ${it.requiredToolchains.joinToString(", ")}"
            },
            itemBadge = { if (it.offlineWrapperCapable) "OFFLINE" else "GATED" },
            onSelect = {
                selectedTarget = it
                preflight = null
                showTargetPicker = false
            },
            onDismiss = { showTargetPicker = false }
        )
    }
}

@Composable
private fun OverviewTab(
    caps: DeviceCapabilities?,
    budget: ResourceBudget?,
    selectedPerfMode: PerformanceMode,
    onSelectPerfMode: (PerformanceMode) -> Unit,
    offlineKit: OfflineKitReport?,
    recoveredCount: Int,
    onOpenEngines: () -> Unit,
    onOpenBuildPlan: () -> Unit
) {
    val p = StudioTheme.palette
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (recoveredCount > 0) {
            item {
                GlassCard(glowAccent = p.warning) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconFallbackWarning(p.warning)
                        Text(
                            text = "Recovered $recoveredCount interrupted build(s) and marked them INTERRUPTED (never faked as completed).",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.text
                        )
                    }
                }
            }
        }

        item {
            GlassCard(glowAccent = p.cyan) {
                Text("Real Device Telemetry", style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(6.dp))
                if (caps == null) {
                    Text("Inspecting device...", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                } else {
                    MetricLine("Android", "${caps.androidRelease} (API ${caps.sdkInt})")
                    MetricLine("Device", "${caps.manufacturer} ${caps.model}")
                    MetricLine("ABI / Arch", "${caps.primaryAbi} (${caps.supportedAbis.joinToString(", ")})")
                    MetricLine("CPU Cores", "${caps.cpuCores}")
                    MetricLine("RAM (Avail / Total)", "${caps.availableRamBytes?.let { formatBytes(it) } ?: "Unavailable"} / ${caps.totalRamBytes?.let { formatBytes(it) } ?: "Unavailable"}")
                    MetricLine("JVM Heap", "${formatBytes(caps.usedJvmHeapBytes)} / ${formatBytes(caps.maxJvmHeapBytes)}")
                    MetricLine("Internal Free", formatBytes(caps.internalFreeBytes))
                    MetricLine("Thermal", caps.thermalStatusLabel)
                    MetricLine("Battery", caps.batteryPercent?.let { "$it%${if (caps.isCharging == true) " (Charging)" else ""}" } ?: "Unavailable")
                }
            }
        }

        item {
            GlassCard {
                Text("Performance Engine Mode", style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PerformanceMode.entries.forEach { mode ->
                        SoftChip(
                            label = mode.displayName,
                            selected = selectedPerfMode == mode,
                            onClick = { onSelectPerfMode(mode) },
                            modifier = Modifier.testTag("perf_mode_${mode.name.lowercase()}")
                        )
                    }
                }
                budget?.let { b ->
                    Spacer(Modifier.height(10.dp))
                    MetricLine("Effective Mode", "${b.effectiveMode.displayName} (${b.maxWorkers} worker${if (b.maxWorkers == 1) "" else "s"})")
                    MetricLine("RAM / Cache Budget", "${b.ramBudgetMb} MB / ${b.maxCacheSizeMb} MB cap")
                    b.throttledReason?.let { reason ->
                        Spacer(Modifier.height(4.dp))
                        Text(reason, style = MaterialTheme.typography.bodySmall, color = p.warning)
                    }
                }
            }
        }

        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Offline Kit Summary", style = MaterialTheme.typography.titleMedium, color = p.text)
                    StatusPill(
                        text = "${offlineKit?.verifiedCount ?: 0} Built-in",
                        color = p.success
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = offlineKit?.summary ?: "Manifest pending verification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StudioSecondaryButton(
                        text = "View 20 Engines",
                        icon = Icons.Rounded.Memory,
                        onClick = onOpenEngines,
                        modifier = Modifier.weight(1f)
                    )
                    StudioPrimaryButton(
                        text = "Open Build Plan",
                        icon = Icons.Rounded.Build,
                        onClick = onOpenBuildPlan,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EnginesTab(engines: List<EngineDescriptor>) {
    val p = StudioTheme.palette
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(engines, key = { it.id }) { engine ->
            val pillColor = when (engine.state) {
                EngineHealthState.ACTIVE -> p.success
                EngineHealthState.PARTIAL -> p.warning
                EngineHealthState.GATED -> p.error
                EngineHealthState.WARNING -> p.warning
                EngineHealthState.ERROR -> p.error
            }
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "%02d. %s".format(engine.number, engine.name),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(text = engine.state.name, color = pillColor)
                }
                Spacer(Modifier.height(4.dp))
                Text(engine.summary, style = MaterialTheme.typography.bodySmall, color = p.cyan)
                Text(engine.detail, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
            }
        }
    }
}

@Composable
private fun BuildPlanTab(
    selectedProject: ProjectMetadata?,
    selectedTarget: BuildTargetType,
    selectedWorkflow: WorkflowMode,
    preflight: TkBuildSystemController.PreflightBundle?,
    lastBuild: BuildJobResult?,
    isBusy: Boolean,
    onOpenProjectPicker: () -> Unit,
    onOpenTargetPicker: () -> Unit,
    onSelectWorkflow: (WorkflowMode) -> Unit,
    onRunPreflight: () -> Unit,
    onExecuteBuild: () -> Unit
) {
    val p = StudioTheme.palette
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard {
                Text("Project & Target Selection", style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(8.dp))
                StudioSecondaryButton(
                    text = selectedProject?.name ?: "Select Workspace Project",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = onOpenProjectPicker,
                    modifier = Modifier.fillMaxWidth().testTag("build_hub_pick_project")
                )
                Spacer(Modifier.height(8.dp))
                StudioSecondaryButton(
                    text = "Target: ${selectedTarget.displayName}",
                    icon = Icons.Rounded.SettingsSuggest,
                    onClick = onOpenTargetPicker,
                    modifier = Modifier.fillMaxWidth().testTag("build_hub_pick_target")
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkflowMode.entries.forEach { wf ->
                        SoftChip(
                            label = wf.displayName,
                            selected = selectedWorkflow == wf,
                            onClick = { onSelectWorkflow(wf) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StudioSecondaryButton(
                        text = "Run Preflight",
                        icon = Icons.Rounded.Security,
                        enabled = !isBusy,
                        onClick = onRunPreflight,
                        modifier = Modifier.weight(1f).testTag("build_hub_preflight_button")
                    )
                    StudioPrimaryButton(
                        text = "Execute Build",
                        icon = Icons.Rounded.PlayArrow,
                        enabled = !isBusy,
                        onClick = onExecuteBuild,
                        modifier = Modifier.weight(1f).testTag("build_hub_execute_button")
                    )
                }
            }
        }

        preflight?.let { pf ->
            item {
                val gateColor = if (pf.plan.canStartOffline) p.success else p.error
                GlassCard(glowAccent = gateColor) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Preflight Analysis", style = MaterialTheme.typography.titleMedium, color = p.text)
                        StatusPill(if (pf.plan.canStartOffline) "READY OFFLINE" else "BLOCKED", gateColor)
                    }
                    Spacer(Modifier.height(6.dp))
                    MetricLine("Detected Kind", pf.analysis.detectedKind)
                    MetricLine("Modules", pf.analysis.modules.joinToString(", ").ifBlank { "None" })
                    MetricLine("Dependencies", "${pf.dependencies.items.size} (${pf.dependencies.missingCount} missing offline)")
                    MetricLine("Security Risk", "${pf.security.riskLevel} (${pf.security.secretHits} secret hit(s), ${pf.security.scriptWarnings} warning(s))")
                    MetricLine("Est. RAM / Storage", "${pf.plan.estimatedRamMb} MB / ${pf.plan.minRequiredStorageMb} MB")
                    if (pf.plan.blockingReasons.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        pf.plan.blockingReasons.forEach { reason ->
                            Text("• $reason", style = MaterialTheme.typography.bodySmall, color = p.error)
                        }
                    }
                }
            }
        }

        lastBuild?.let { res ->
            item {
                val color = when (res.status) {
                    "COMPLETED" -> p.success
                    "BLOCKED" -> p.warning
                    else -> p.error
                }
                GlassCard(glowAccent = color) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Last Job Result", style = MaterialTheme.typography.titleMedium, color = p.text)
                        StatusPill(res.status, color)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(res.summaryMessage, style = MaterialTheme.typography.bodySmall, color = p.text)
                    res.outputPath?.let { path ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${File(path).name} (${formatBytes(res.outputSizeBytes)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = p.cyan
                        )
                    }
                    res.testReport?.let { tr ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Verification: ${tr.checks.count { it.passed }}/${tr.checks.size} checks passed",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (tr.allPassed) p.success else p.error
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    res.diagnostics.takeLast(12).forEach { line ->
                        Text(
                            text = "[${line.level}] ${line.category}: ${line.message}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = if (line.level == "ERROR") p.error else p.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineKitTab(
    offlineKit: OfflineKitReport?,
    showLicenses: Boolean,
    licensesText: String,
    onToggleLicenses: () -> Unit,
    onVerifyKit: () -> Unit
) {
    val p = StudioTheme.palette
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GlassCard {
                Text("TKStudio_Offline_Kit", style = MaterialTheme.typography.titleMedium, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(offlineKit?.summary ?: "Not verified yet.", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StudioPrimaryButton(
                        text = "Verify Kit",
                        icon = Icons.Rounded.VerifiedUser,
                        onClick = onVerifyKit,
                        modifier = Modifier.weight(1f).testTag("verify_offline_kit_button")
                    )
                    StudioSecondaryButton(
                        text = if (showLicenses) "Hide Licenses" else "View Licenses",
                        icon = Icons.Rounded.Inventory2,
                        onClick = onToggleLicenses,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showLicenses) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = licensesText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = p.textSecondary
                    )
                }
            }
        }

        items(offlineKit?.components.orEmpty(), key = { it.id }) { comp ->
            val col = when (comp.status) {
                "VERIFIED_ON_DEVICE", "INSTALLED_AND_VERIFIED" -> p.success
                "CHECKSUM_MISMATCH" -> p.error
                else -> p.warning
            }
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(comp.name, style = MaterialTheme.typography.titleSmall, color = p.text, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = if (comp.status == "VERIFIED_ON_DEVICE") "VERIFIED" else "NOT BUNDLED",
                        color = col
                    )
                }
                Text("${comp.category} • ${comp.version} • ${comp.license}", style = MaterialTheme.typography.labelSmall, color = p.cyan)
                Text(comp.provenance, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
            }
        }
    }
}

@Composable
private fun ArtifactsRecoveryTab(
    artifacts: List<com.example.buildsystem.data.BuildArtifactEntity>,
    recoveryEntries: List<com.example.buildsystem.data.BuildRecoveryEntity>,
    lastVerify: ArtifactTestReport?,
    onVerifyArtifact: (String, String) -> Unit,
    onDeleteArtifact: (String, String) -> Unit,
    onClearStaging: () -> Unit,
    onClearRecovery: () -> Unit
) {
    val p = StudioTheme.palette
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recovery & Cleanup", style = MaterialTheme.typography.titleMedium, color = p.text)
                    StatusPill("${recoveryEntries.size} Open", if (recoveryEntries.isEmpty()) p.success else p.warning)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StudioSecondaryButton("Clean Staging", onClick = onClearStaging, modifier = Modifier.weight(1f))
                    if (recoveryEntries.isNotEmpty()) {
                        StudioSecondaryButton("Clear Notices", onClick = onClearRecovery, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        items(recoveryEntries, key = { it.recoveryId }) { rec ->
            GlassCard(glowAccent = p.warning) {
                Text("${rec.projectName} (${rec.previousStatus} → INTERRUPTED)", style = MaterialTheme.typography.titleSmall, color = p.text)
                Text(rec.reason, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
            }
        }

        lastVerify?.let { tr ->
            item {
                GlassCard(glowAccent = if (tr.allPassed) p.success else p.error) {
                    Text("Re-Verification: ${File(tr.targetPath).name}", style = MaterialTheme.typography.titleSmall, color = p.text)
                    tr.checks.forEach { c ->
                        Text(
                            text = "${if (c.passed) "✓" else "✗"} ${c.testName}: ${c.detail}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = if (c.passed) p.success else p.error
                        )
                    }
                }
            }
        }

        if (artifacts.isEmpty()) {
            item {
                GlassCard {
                    Text("No build artifacts recorded yet. Run a real offline build from Build Plan.", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                }
            }
        } else {
            items(artifacts, key = { it.artifactId }) { art ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(art.fileName, style = MaterialTheme.typography.titleSmall, color = p.text)
                            Text("${art.kind} • ${formatBytes(art.sizeBytes)} • SHA256: ${art.sha256.take(12)}…", style = MaterialTheme.typography.labelSmall, color = p.cyan)
                        }
                        StatusPill(if (art.signatureVerified) "SIGNED" else art.kind, if (art.signatureVerified) p.success else p.textSecondary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioSecondaryButton(
                            text = "Re-Verify",
                            icon = Icons.Rounded.CheckCircle,
                            onClick = { onVerifyArtifact(art.filePath, art.kind) },
                            modifier = Modifier.weight(1f)
                        )
                        StudioIconButton(
                            icon = Icons.Rounded.Delete,
                            contentDescription = "Delete artifact",
                            tint = p.error,
                            onClick = { onDeleteArtifact(art.artifactId, art.filePath) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricLine(label: String, value: String) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = p.text)
    }
}

@Composable
private fun IconFallbackWarning(tint: androidx.compose.ui.graphics.Color) {
    androidx.compose.material3.Icon(
        imageVector = Icons.Rounded.Warning,
        contentDescription = "Warning",
        tint = tint
    )
}
