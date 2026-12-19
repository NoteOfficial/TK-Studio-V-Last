package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.example.ui.components.StudioDropdownMenu
import com.example.ui.components.StudioMenuDivider
import com.example.ui.components.StudioMenuOptionRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LocalStrings
import com.example.data.tr
import com.example.data.tkgit.TkGitBuildScaffolderEngine
import com.example.model.ExplorerSortMode
import com.example.model.ProjectCreationOptions
import com.example.model.ProjectFilter
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.WorkspaceNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import com.example.ui.components.EmptyStateView
import com.example.ui.components.FileRow
import com.example.ui.components.FolderTile
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioIconButton
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSearchBar
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.TaskLoadingCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.text.DateFormat
import java.util.Date

@Composable
fun ProjectScreen(
    state: StudioUiState,
    onCreateProject: (String, ProjectType, String) -> Unit,
    onCreateProjectWithOptions: ((String, ProjectType, String, ProjectCreationOptions) -> Unit)? = null,
    onImportZip: (Uri) -> Unit,
    onCancelImport: () -> Unit,
    onExportZip: (ProjectMetadata, Uri) -> Unit,
    onSetFilter: (ProjectFilter) -> Unit,
    onSetTypeFilter: (ProjectType?) -> Unit,
    onSetSearch: (String) -> Unit,
    onToggleGridView: () -> Unit,
    onOpenExplorer: (ProjectMetadata, String) -> Unit,
    onCloseExplorer: () -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleArchive: (String) -> Unit,
    onBackupProject: (ProjectMetadata) -> Unit,
    onDeleteProject: (String) -> Unit,
    onBuildProject: (ProjectMetadata) -> Unit = {},
    onOpenFileInLiveCoding: (String, WorkspaceNode) -> Unit,
    onSetExplorerSearch: (String) -> Unit,
    onSetExplorerSort: (ExplorerSortMode) -> Unit,
    onToggleMultiSelect: () -> Unit,
    onToggleNodeSelect: (String) -> Unit,
    onCreateExplorerEntry: (String, Boolean) -> Unit,
    onCreateExplorerEntryInDir: (String, String, Boolean) -> Unit = { _, n, d -> onCreateExplorerEntry(n, d) },
    onRenameExplorerNode: (String, String) -> Unit,
    onDeleteSelectedNodes: () -> Unit,
    onDeleteExplorerNode: (String) -> Unit = {},
    onScaffoldProjectBuildFiles: (ProjectMetadata) -> Unit = {},
    onGitHubBuildProject: (ProjectMetadata) -> Unit = {},
    onImportFileToExplorer: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val explorerProj = state.explorerProject
    if (explorerProj != null) {
        BackHandler {
            if (state.explorerRelativePath.isNotBlank()) {
                val parent = state.explorerRelativePath.substringBeforeLast('/', "")
                onOpenExplorer(explorerProj, parent)
            } else {
                onCloseExplorer()
            }
        }
        ProjectExplorerView(
            project = explorerProj,
            state = state,
            onNavigateDir = { rel -> onOpenExplorer(explorerProj, rel) },
            onClose = onCloseExplorer,
            onOpenFile = { node -> onOpenFileInLiveCoding(explorerProj.id, node) },
            onSetSearch = onSetExplorerSearch,
            onSetSort = onSetExplorerSort,
            onToggleMultiSelect = onToggleMultiSelect,
            onToggleNodeSelect = onToggleNodeSelect,
            onCreateEntry = onCreateExplorerEntry,
            onCreateEntryInDir = onCreateExplorerEntryInDir,
            onRenameNode = onRenameExplorerNode,
            onDeleteSelected = onDeleteSelectedNodes,
            onDeleteNode = onDeleteExplorerNode,
            onScaffoldBuildFiles = { onScaffoldProjectBuildFiles(explorerProj) },
            onGitHubBuild = { onGitHubBuildProject(explorerProj) },
            onImportFile = onImportFileToExplorer,
            modifier = modifier
        )
        return
    }

    val p = StudioTheme.palette
    val str = LocalStrings.current
    var showNewDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ProjectMetadata?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectMetadata?>(null) }
    var exportTarget by remember { mutableStateOf<ProjectMetadata?>(null) }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportZip(uri)
    }
    val zipSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val target = exportTarget
        if (uri != null && target != null) {
            onExportZip(target, uri)
        }
        exportTarget = null
    }

    val filtered = remember(state.projects, state.projectFilter, state.projectTypeFilter, state.projectSearchQuery) {
        state.projects.filter { proj ->
            val matchesFilter = when (state.projectFilter) {
                ProjectFilter.ALL -> !proj.isArchived
                ProjectFilter.RECENT -> !proj.isArchived
                ProjectFilter.FAVORITE -> proj.isFavorite && !proj.isArchived
                ProjectFilter.ARCHIVED -> proj.isArchived
            }
            val matchesType = state.projectTypeFilter == null || proj.type == state.projectTypeFilter
            val matchesQuery = state.projectSearchQuery.isBlank() || proj.name.contains(state.projectSearchQuery, ignoreCase = true)
            matchesFilter && matchesType && matchesQuery
        }.let { list ->
            if (state.projectFilter == ProjectFilter.RECENT) list.sortedByDescending { it.updatedAt } else list
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("project_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(str.navProject, style = MaterialTheme.typography.headlineSmall, color = p.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioIconButton(
                        icon = if (state.projectGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = tr("Toggle list or grid layout"),
                        onClick = onToggleGridView
                    )
                    StudioPrimaryButton(
                        text = str.newProject,
                        icon = Icons.Rounded.Add,
                        onClick = { showNewDialog = true }
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StudioSearchBar(
                    query = state.projectSearchQuery,
                    onQueryChange = onSetSearch,
                    placeholder = str.searchPlaceholder,
                    modifier = Modifier.weight(1f)
                )
                StudioSecondaryButton(
                    text = str.importZip,
                    icon = Icons.Rounded.FolderOpen,
                    onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) }
                )
            }
        }

        if (state.isImportingProject) {
            item {
                TaskLoadingCard(
                    stageLabel = state.importStageLabel,
                    detailText = state.importDetailText,
                    onCancel = onCancelImport
                )
            }
        }

        // Filter row: All / Recent / Favorite / Archived
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProjectFilter.entries.forEach { f ->
                    SoftChip(
                        label = f.name.lowercase().replaceFirstChar { it.uppercase() },
                        selected = state.projectFilter == f,
                        onClick = { onSetFilter(f) }
                    )
                }
                Spacer(Modifier.width(4.dp))
                SoftChip(
                    label = "All Types",
                    selected = state.projectTypeFilter == null,
                    onClick = { onSetTypeFilter(null) }
                )
                ProjectType.entries.forEach { t ->
                    SoftChip(
                        label = t.label,
                        selected = state.projectTypeFilter == t,
                        onClick = { onSetTypeFilter(if (state.projectTypeFilter == t) null else t) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateView(
                    title = "No Matching Projects",
                    description = "Create a new workspace project or import a ZIP archive to manage files and builds.",
                    actionLabel = "New Project",
                    onAction = { showNewDialog = true }
                )
            }
        } else if (state.projectGridView) {
            items(filtered.chunked(2), key = { pair -> pair.joinToString(":") { it.id } }) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { proj ->
                        ProjectTileCard(
                            project = proj,
                            onOpen = { onOpenExplorer(proj, "") },
                            onBuild = { onBuildProject(proj) },
                            onGitHubBuild = { onGitHubBuildProject(proj) },
                            onToggleFavorite = { onToggleFavorite(proj.id) },
                            onRename = { renameTarget = proj },
                            onDuplicate = { onDuplicateProject(proj.id) },
                            onExport = {
                                exportTarget = proj
                                zipSaver.launch("${proj.name.replace(" ", "_")}.zip")
                            },
                            onBackup = { onBackupProject(proj) },
                            onArchive = { onToggleArchive(proj.id) },
                            onDelete = { deleteTarget = proj },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            items(filtered, key = { it.id }) { proj ->
                ProjectTileCard(
                    project = proj,
                    onOpen = { onOpenExplorer(proj, "") },
                    onBuild = { onBuildProject(proj) },
                    onGitHubBuild = { onGitHubBuildProject(proj) },
                    onToggleFavorite = { onToggleFavorite(proj.id) },
                    onRename = { renameTarget = proj },
                    onDuplicate = { onDuplicateProject(proj.id) },
                    onExport = {
                        exportTarget = proj
                        zipSaver.launch("${proj.name.replace(" ", "_")}.zip")
                    },
                    onBackup = { onBackupProject(proj) },
                    onArchive = { onToggleArchive(proj.id) },
                    onDelete = { deleteTarget = proj }
                )
            }
        }
    }

    if (showNewDialog) {
        NewProjectDialog(
            initialType = ProjectType.JAVA_ANDROID,
            onDismiss = { showNewDialog = false },
            onCreate = { name, type, pkg ->
                showNewDialog = false
                onCreateProject(name, type, pkg)
            },
            onCreateWithOptions = if (onCreateProjectWithOptions != null) { name, type, pkg, opts ->
                showNewDialog = false
                onCreateProjectWithOptions(name, type, pkg, opts)
            } else null
        )
    }

    renameTarget?.let { proj ->
        var newName by remember(proj) { mutableStateOf(proj.name) }
        StudioDialog(
            title = "Rename Project",
            onDismiss = { renameTarget = null },
            confirmText = "Save",
            onConfirm = {
                onRenameProject(proj.id, newName)
                renameTarget = null
            }
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(tr("Project Name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    deleteTarget?.let { proj ->
        StudioDialog(
            title = "Delete '${proj.name}'?",
            onDismiss = { deleteTarget = null },
            confirmText = "Delete",
            isDestructive = true,
            onConfirm = {
                onDeleteProject(proj.id)
                deleteTarget = null
            }
        ) {
            Text(
                tr("This permanently removes ${proj.fileCount} files (${formatBytes(proj.sizeBytes)}) from disk."),
                style = MaterialTheme.typography.bodyMedium,
                color = p.textSecondary
            )
        }
    }
}

@Composable
private fun ProjectTileCard(
    project: ProjectMetadata,
    onOpen: () -> Unit,
    onBuild: () -> Unit,
    onGitHubBuild: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onBackup: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    var menuOpen by remember { mutableStateOf(false) }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onOpen,
        glowAccent = if (project.isFavorite) p.warning else null,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(project.type.badge, p.primary)
                    StatusPill(project.lastBuildStatus, if (project.lastBuildStatus == "Verified" || project.lastBuildStatus == "APK Built") p.success else p.cyan)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (project.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = tr("Favorite project"),
                        tint = if (project.isFavorite) p.warning else p.textSecondary
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = tr("Project menu"), tint = p.textSecondary)
                    }
                    StudioDropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        headerTitle = project.name,
                        headerIcon = Icons.Rounded.FolderOpen,
                        headerBadge = tr(project.type.badge),
                        headerAccent = p.cyan
                    ) {
                        StudioMenuOptionRow(
                            title = tr("Build APK"),
                            subtitle = tr("Run studio build pipeline"),
                            leadingIcon = Icons.Rounded.Build,
                            accent = p.cyan,
                            index = 0,
                            onClick = { menuOpen = false; onBuild() }
                        )
                        StudioMenuOptionRow(
                            title = tr("GitHub CI Build"),
                            subtitle = tr("Push & compile APK + AAB"),
                            leadingIcon = Icons.Rounded.CloudUpload,
                            accent = p.success,
                            badge = "CI",
                            index = 1,
                            onClick = { menuOpen = false; onGitHubBuild() }
                        )
                        StudioMenuOptionRow(
                            title = tr("Open Explorer"),
                            subtitle = tr("Browse project tree & files"),
                            leadingIcon = Icons.Rounded.FolderOpen,
                            accent = p.primary,
                            index = 2,
                            onClick = { menuOpen = false; onOpen() }
                        )
                        StudioMenuDivider(accent = p.cyan)
                        StudioMenuOptionRow(
                            title = tr("Rename"),
                            leadingIcon = Icons.Rounded.Edit,
                            accent = p.primary,
                            index = 3,
                            onClick = { menuOpen = false; onRename() }
                        )
                        StudioMenuOptionRow(
                            title = tr("Duplicate"),
                            leadingIcon = Icons.Rounded.ContentCopy,
                            accent = p.violet,
                            index = 4,
                            onClick = { menuOpen = false; onDuplicate() }
                        )
                        StudioMenuOptionRow(
                            title = tr("Export ZIP"),
                            leadingIcon = Icons.Rounded.FolderZip,
                            accent = p.warning,
                            index = 5,
                            onClick = { menuOpen = false; onExport() }
                        )
                        StudioMenuOptionRow(
                            title = tr("Create Backup"),
                            leadingIcon = Icons.Rounded.Backup,
                            accent = p.success,
                            index = 6,
                            onClick = { menuOpen = false; onBackup() }
                        )
                        StudioMenuOptionRow(
                            title = tr(if (project.isArchived) "Unarchive" else "Archive"),
                            leadingIcon = if (project.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                            accent = p.textSecondary,
                            index = 7,
                            onClick = { menuOpen = false; onArchive() }
                        )
                        StudioMenuDivider(accent = p.error)
                        StudioMenuOptionRow(
                            title = tr("Delete"),
                            leadingIcon = Icons.Rounded.Delete,
                            destructive = true,
                            index = 8,
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(project.updatedAt))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${tr("${project.fileCount} files")} • ${formatBytes(project.sizeBytes)} • $dateStr",
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary,
                modifier = Modifier.weight(1f)
            )
            SoftChip(
                label = "Build APK",
                selected = true,
                onClick = onBuild,
                modifier = Modifier.testTag("project_build_apk_${project.id}")
            )
        }
    }
}

@Composable
private fun ProjectExplorerView(
    project: ProjectMetadata,
    state: StudioUiState,
    onNavigateDir: (String) -> Unit,
    onClose: () -> Unit,
    onOpenFile: (WorkspaceNode) -> Unit,
    onSetSearch: (String) -> Unit,
    onSetSort: (ExplorerSortMode) -> Unit,
    onToggleMultiSelect: () -> Unit,
    onToggleNodeSelect: (String) -> Unit,
    onCreateEntry: (String, Boolean) -> Unit,
    onCreateEntryInDir: (String, String, Boolean) -> Unit,
    onRenameNode: (String, String) -> Unit,
    onDeleteSelected: () -> Unit,
    onDeleteNode: (String) -> Unit,
    onScaffoldBuildFiles: () -> Unit,
    onGitHubBuild: () -> Unit = {},
    onImportFile: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    var createDialogTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var renameNodeTarget by remember { mutableStateOf<WorkspaceNode?>(null) }
    var deleteNodeTarget by remember { mutableStateOf<WorkspaceNode?>(null) }
    var treeViewMode by remember(project.id) { mutableStateOf(true) }
    var treeMap by remember(project.id) { mutableStateOf<Map<String, List<WorkspaceNode>>>(emptyMap()) }
    var expandedDirs by remember(project.id) {
        mutableStateOf(
            setOf("app", "app/src", "app/src/main", "gradle", "src", "src/app", "www", ".github")
        )
    }
    var missingBuildFiles by remember(project.id) { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(project.id, project.directoryPath, state.explorerRevision, state.explorerNodes.size) {
        val loaded = withContext(Dispatchers.IO) {
            val dir = File(project.directoryPath)
            val tree = scanProjectTreeNodes(dir)
            val missing = if (project.type == ProjectType.JAVA_ANDROID || project.type == ProjectType.ANDROID_KOTLIN) {
                TkGitBuildScaffolderEngine.inspectMissingBuildFiles(dir, project.type)
            } else emptyList()
            tree to missing
        }
        treeMap = loaded.first
        missingBuildFiles = loaded.second
    }

    val allTreeDirs = remember(treeMap) {
        treeMap.values.flatten().filter { it.isDirectory }.map { it.relativePath }.toSet()
    }
    val totalTreeFiles = remember(treeMap) {
        treeMap.values.flatten().count { !it.isDirectory }
    }
    val treeRows = remember(treeMap, expandedDirs, state.explorerSearchQuery) {
        flattenVisibleTree(treeMap, expandedDirs, state.explorerSearchQuery)
    }

    val fileImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportFile(uri)
    }

    val segments = remember(state.explorerRelativePath) {
        if (state.explorerRelativePath.isBlank()) emptyList()
        else state.explorerRelativePath.split('/').filter { it.isNotBlank() }
    }

    val visibleNodes = remember(state.explorerNodes, state.explorerSearchQuery) {
        if (state.explorerSearchQuery.isBlank()) state.explorerNodes
        else state.explorerNodes.filter { it.name.contains(state.explorerSearchQuery, ignoreCase = true) }
    }
    val dirs = visibleNodes.filter { it.isDirectory }
    val files = visibleNodes.filterNot { it.isDirectory }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("project_explorer"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    StudioIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("Back"),
                        onClick = {
                            if (!treeViewMode && state.explorerRelativePath.isNotBlank()) {
                                onNavigateDir(state.explorerRelativePath.substringBeforeLast('/', ""))
                            } else onClose()
                        }
                    )
                    Column {
                        Text(project.name, style = MaterialTheme.typography.titleLarge, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            tr(
                                if (treeViewMode) "$totalTreeFiles files • ${allTreeDirs.size} folders"
                                else "${visibleNodes.size} items in folder"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioIconButton(
                        icon = Icons.AutoMirrored.Rounded.NoteAdd,
                        contentDescription = tr("New File"),
                        onClick = { createDialogTarget = state.explorerRelativePath to false }
                    )
                    StudioIconButton(
                        icon = Icons.Rounded.CreateNewFolder,
                        contentDescription = tr("New Folder"),
                        onClick = { createDialogTarget = state.explorerRelativePath to true }
                    )
                    StudioIconButton(
                        icon = Icons.Rounded.UploadFile,
                        contentDescription = tr("Import File"),
                        onClick = { fileImporter.launch(arrayOf("*/*")) }
                    )
                }
            }
        }

        // Legacy project repair banner (e.g. older Java/Kotlin projects missing Gradle/res/CI files)
        if (missingBuildFiles.isNotEmpty()) {
            item {
                GlassCard(
                    glowAccent = p.warning,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = tr("Scaffold missing Gradle files"),
                            tint = p.warning,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                tr("Missing ${missingBuildFiles.size} Android Gradle/CI files"),
                                style = MaterialTheme.typography.titleSmall,
                                color = p.text
                            )
                            Text(
                                tr("Generate settings.gradle.kts, build.gradle.kts, version catalog, res/ & GitHub CI workflow."),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    StudioPrimaryButton(
                        text = tr("Auto-Generate Missing Gradle Files"),
                        onClick = onScaffoldBuildFiles,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("explorer_scaffold_gradle_button")
                    )
                }
            }
        } else if (project.type == ProjectType.JAVA_ANDROID || project.type == ProjectType.ANDROID_KOTLIN) {
            item {
                GlassCard(
                    glowAccent = p.cyan,
                    contentPadding = PaddingValues(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                tr("Gradle & GitHub Actions CI Ready"),
                                style = MaterialTheme.typography.titleSmall,
                                color = p.text
                            )
                            Text(
                                tr("Push and build real APK + AAB inside TK Studio."),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary
                            )
                        }
                        SoftChip(
                            label = "GitHub Build",
                            selected = true,
                            onClick = onGitHubBuild,
                            modifier = Modifier.testTag("explorer_github_build_button")
                        )
                    }
                }
            }
        }

        // Mode Switcher & Search
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioSearchBar(
                    query = state.explorerSearchQuery,
                    onQueryChange = onSetSearch,
                    placeholder = if (treeViewMode) "Search all project files..." else "Filter files in folder..."
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SoftChip(
                        label = "Tree View",
                        selected = treeViewMode,
                        icon = Icons.Rounded.AccountTree,
                        onClick = { treeViewMode = true },
                        modifier = Modifier.testTag("explorer_mode_tree")
                    )
                    SoftChip(
                        label = "Folders",
                        selected = !treeViewMode,
                        icon = Icons.Rounded.GridView,
                        onClick = { treeViewMode = false },
                        modifier = Modifier.testTag("explorer_mode_folders")
                    )
                    if (treeViewMode) {
                        SoftChip(
                            label = "Expand All",
                            selected = false,
                            icon = Icons.Rounded.UnfoldMore,
                            onClick = { expandedDirs = allTreeDirs }
                        )
                        SoftChip(
                            label = "Collapse",
                            selected = false,
                            icon = Icons.Rounded.UnfoldLess,
                            onClick = { expandedDirs = emptySet() }
                        )
                    } else {
                        SoftChip(
                            label = if (state.explorerMultiSelect) "Selected (${state.explorerSelectedPaths.size})" else "Select",
                            selected = state.explorerMultiSelect,
                            icon = Icons.Rounded.CheckBox,
                            onClick = onToggleMultiSelect
                        )
                        if (state.explorerMultiSelect && state.explorerSelectedPaths.isNotEmpty()) {
                            SoftChip(
                                label = "Delete (${state.explorerSelectedPaths.size})",
                                selected = true,
                                icon = Icons.Rounded.Delete,
                                onClick = onDeleteSelected
                            )
                        }
                        ExplorerSortMode.entries.forEach { m ->
                            SoftChip(
                                label = m.label,
                                selected = state.explorerSortMode == m,
                                onClick = { onSetSort(m) }
                            )
                        }
                    }
                }
            }
        }

        if (treeViewMode) {
            if (treeRows.isEmpty()) {
                item {
                    EmptyStateView(
                        title = if (state.explorerSearchQuery.isBlank()) "Empty Workspace" else "No Matching Files",
                        description = if (state.explorerSearchQuery.isBlank()) {
                            "Create a new file or folder to start building your project."
                        } else {
                            "No files match '${state.explorerSearchQuery}'."
                        },
                        actionLabel = "Create File",
                        onAction = { createDialogTarget = "" to false }
                    )
                }
            } else {
                item {
                    GlassCard(
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
                        modifier = Modifier.fillMaxWidth().testTag("explorer_file_tree_card")
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            treeRows.forEach { row ->
                                ProjectFileTreeItemRow(
                                    row = row,
                                    onToggleFolder = {
                                        val path = row.node.relativePath
                                        expandedDirs = if (path in expandedDirs) expandedDirs - path else expandedDirs + path
                                    },
                                    onOpenFile = { onOpenFile(row.node) },
                                    onNewFileInFolder = {
                                        expandedDirs = expandedDirs + row.node.relativePath
                                        createDialogTarget = row.node.relativePath to false
                                    },
                                    onNewFolderInFolder = {
                                        expandedDirs = expandedDirs + row.node.relativePath
                                        createDialogTarget = row.node.relativePath to true
                                    },
                                    onRename = { renameNodeTarget = row.node },
                                    onDelete = { deleteNodeTarget = row.node }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Breadcrumbs
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SoftChip(label = "root", selected = segments.isEmpty(), onClick = { onNavigateDir("") })
                    segments.forEachIndexed { idx, seg ->
                        val targetRel = segments.take(idx + 1).joinToString("/")
                        Text("/", color = p.textSecondary)
                        SoftChip(label = seg, selected = idx == segments.lastIndex, onClick = { onNavigateDir(targetRel) })
                    }
                }
            }

            if (visibleNodes.isEmpty()) {
                item {
                    EmptyStateView(
                        title = "Empty Folder",
                        description = "Create a new file, subfolder, or import an asset into this directory.",
                        actionLabel = "Create File",
                        onAction = { createDialogTarget = state.explorerRelativePath to false }
                    )
                }
            } else {
                if (dirs.isNotEmpty()) {
                    items(dirs.chunked(2), key = { pair -> pair.joinToString(":") { it.absolutePath } }) { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { dir ->
                                FolderTile(
                                    node = dir,
                                    selected = dir.absolutePath in state.explorerSelectedPaths,
                                    onClick = {
                                        if (state.explorerMultiSelect) onToggleNodeSelect(dir.absolutePath)
                                        else onNavigateDir(dir.relativePath)
                                    },
                                    onLongClick = { renameNodeTarget = dir },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                items(files, key = { it.absolutePath }) { file ->
                    FileRow(
                        node = file,
                        selected = file.absolutePath in state.explorerSelectedPaths,
                        multiSelectMode = state.explorerMultiSelect,
                        onClick = { onOpenFile(file) },
                        onToggleSelect = { onToggleNodeSelect(file.absolutePath) },
                        trailingAction = {
                            IconButton(onClick = { renameNodeTarget = file }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Rename ${file.name}", tint = p.textSecondary)
                            }
                        }
                    )
                }
            }
        }
    }

    createDialogTarget?.let { (targetRelDir, isDir) ->
        var newName by remember { mutableStateOf("") }
        val locationLabel = targetRelDir.ifBlank { "root" }
        StudioDialog(
            title = if (isDir) "New Folder in $locationLabel" else "New File in $locationLabel",
            onDismiss = { createDialogTarget = null },
            confirmText = "Create",
            onConfirm = {
                if (newName.isNotBlank()) {
                    if (targetRelDir == state.explorerRelativePath && !treeViewMode) {
                        onCreateEntry(newName, isDir)
                    } else {
                        onCreateEntryInDir(targetRelDir, newName, isDir)
                    }
                }
                createDialogTarget = null
            }
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(tr(if (isDir) "Folder Name" else "File Name (e.g. HomeScreen.kt)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    renameNodeTarget?.let { node ->
        var newName by remember(node) { mutableStateOf(node.name) }
        StudioDialog(
            title = "Rename '${node.name}'",
            onDismiss = { renameNodeTarget = null },
            confirmText = "Rename",
            onConfirm = {
                if (newName.isNotBlank()) onRenameNode(node.absolutePath, newName)
                renameNodeTarget = null
            }
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(tr("New Name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    deleteNodeTarget?.let { node ->
        StudioDialog(
            title = "Delete '${node.name}'?",
            onDismiss = { deleteNodeTarget = null },
            confirmText = "Delete",
            isDestructive = true,
            onConfirm = {
                onDeleteNode(node.absolutePath)
                deleteNodeTarget = null
            }
        ) {
            Text(
                tr(if (node.isDirectory) "This deletes the folder and all files inside it." else "This permanently deletes '${node.relativePath}'."),
                style = MaterialTheme.typography.bodyMedium,
                color = p.textSecondary
            )
        }
    }
}
