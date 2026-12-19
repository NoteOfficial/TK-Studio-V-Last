package com.example.ui.screens

import android.annotation.SuppressLint
import android.net.http.SslError
import android.webkit.ConsoleMessage
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.example.ui.components.StudioSearchablePickerSheet
import com.example.ui.components.resolveStudioFileVisual
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.KotlinUiAstCompilerEngine
import com.example.data.LanguageExecutionResult
import com.example.data.LiveCodingLanguage
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.NativeUiNode
import com.example.data.tr
import com.example.model.AppSettingsState
import com.example.model.BuildConfigSpec
import com.example.model.LiveCodingLayoutMode
import com.example.model.OpenEditorTab
import com.example.model.PreviewViewport
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.WorkspaceNode
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.SoftSlider
import com.example.ui.components.SoftSwitch
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioPalette
import com.example.ui.theme.StudioTheme
import com.example.viewmodel.StudioUiState
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicReference

object LivePreviewSecurityCore {
    const val PREVIEW_HOST = "tkpreview.local"
    const val PREVIEW_ORIGIN = "https://tkpreview.local"

    fun resolveMimeType(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js", "mjs", "cjs" -> "text/javascript"
            "json", "map" -> "application/json"
            "wasm" -> "application/wasm"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "gif" -> "image/gif"
            "ico" -> "image/x-icon"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "xml" -> "application/xml"
            "txt", "md" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    fun isTextMimeType(mime: String): Boolean {
        return mime.startsWith("text/") ||
            mime == "application/json" ||
            mime == "image/svg+xml" ||
            mime == "application/xml"
    }

    fun isAllowedNavigationUrl(url: String?, safeMode: Boolean): Boolean {
        val clean = url?.trim() ?: return false
        if (clean.isEmpty()) return false
        val lower = clean.lowercase()
        if (lower.startsWith("file://") || lower.startsWith("content://") || lower.startsWith("javascript:")) {
            return false
        }
        if (lower == "about:blank") return true
        if (lower == PREVIEW_ORIGIN || lower.startsWith("$PREVIEW_ORIGIN/")) return true
        return !safeMode && lower.startsWith("https://")
    }

    fun resolveConfinedPreviewFile(
        entryBaseDir: File,
        projectRoot: File,
        rawPath: String
    ): File? {
        val rootCanonical = runCatching { projectRoot.canonicalFile }.getOrNull() ?: return null
        val baseCanonical = runCatching { entryBaseDir.canonicalFile }.getOrNull() ?: rootCanonical
        val cleanRaw = rawPath.substringBefore('?').substringBefore('#')
        val decoded = runCatching { URLDecoder.decode(cleanRaw, "UTF-8") }.getOrDefault(cleanRaw)
        val trimmed = decoded.trimStart('/')
        if (trimmed.isEmpty() || '\u0000' in trimmed || '\\' in trimmed) return null
        val segments = trimmed.split('/')
        if (segments.any { it == ".." || it.isEmpty() }) return null

        val prefix = rootCanonical.path + File.separator
        val searchBases = listOf(
            baseCanonical,
            rootCanonical,
            File(rootCanonical, "public"),
            File(rootCanonical, "out"),
            File(rootCanonical, "dist"),
            File(rootCanonical, "www"),
            File(rootCanonical, "build")
        )
        for (base in searchBases) {
            val candidate = runCatching { File(base, trimmed).canonicalFile }.getOrNull() ?: continue
            if ((candidate.path.startsWith(prefix) || candidate == rootCanonical) && candidate.exists() && candidate.isFile) {
                return candidate
            }
        }
        return null
    }
}

private data class LivePreviewSnapshot(
    val projectRoot: File,
    val entryBaseDir: File,
    val entryFileRel: String,
    val entryContent: String,
    val openTabsByCanonicalPath: Map<String, String>
)

@Composable
fun LiveCodingScreen(
    state: StudioUiState,
    settings: AppSettingsState,
    onSelectProject: (String) -> Unit,
    onOpenFile: (String, WorkspaceNode) -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onSaveAndCloseTab: (String) -> Unit,
    onUpdateText: (String) -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onReplace: (String, String, Boolean) -> Unit,
    onSetLayoutMode: (LiveCodingLayoutMode) -> Unit,
    onSetSplitRatio: (Float) -> Unit,
    onSetViewport: (PreviewViewport) -> Unit,
    onToggleFullscreen: (Boolean) -> Unit,
    onRefreshPreview: () -> Unit,
    onConsoleLog: (String, String, String) -> Unit,
    onClearConsole: () -> Unit,
    onNavigateProjects: () -> Unit,
    onNavigateBuildCenter: () -> Unit,
    onSelectLanguage: (LiveCodingLanguage) -> Unit = {},
    onCreateLanguageProject: (LiveCodingLanguage, String) -> Unit = { _, _ -> },
    onConfirmLiveSetup: () -> Unit = {},
    onRunLiveCode: () -> Unit = onRefreshPreview,
    onCreateNewFile: (String, String) -> Unit = { _, _ -> },
    onEditPreviewUiLiteral: (String, String, String?, Int) -> Unit = { _, _, _, _ -> },
    onOpenFileByRelPath: (String, String) -> Unit = { _, _ -> },
    onRunPythonWithInputs: (List<String>) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    var showProjectDropdown by remember { mutableStateOf(false) }
    var showFileDropdown by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showFindReplace by remember { mutableStateOf(false) }
    var showConsole by remember(settings.previewShowConsoleByDefault) { mutableStateOf(settings.previewShowConsoleByDefault) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var pendingCloseTab by remember { mutableStateOf<OpenEditorTab?>(null) }
    var showLanguageSetupDialog by remember { mutableStateOf(!state.hasConfirmedLiveSetup) }

    val activeProject = state.projects.firstOrNull { it.id == state.liveProjectId }
    val projectOpenTabs = remember(state.openTabs, activeProject?.id) {
        if (activeProject == null) emptyList() else state.openTabs.filter { it.projectId == activeProject.id }
    }
    val activeTab = projectOpenTabs.firstOrNull { it.absolutePath == state.activeTabPath } ?: projectOpenTabs.lastOrNull()
    val effectiveLanguage = remember(
        state.liveSelectedLanguage,
        activeProject?.type,
        activeTab?.relativePath,
        activeProject?.entryFile
    ) {
        state.liveSelectedLanguage ?: activeProject?.let {
            MultiLanguageLiveRuntime.detectLanguage(it.type, activeTab?.relativePath ?: it.entryFile)
        } ?: LiveCodingLanguage.HTML5
    }

    if (state.isFullscreenPreview) {
        BackHandler { onToggleFullscreen(false) }
    }

    if (showLanguageSetupDialog) {
        LiveLanguageSetupDialog(
            initialLanguage = effectiveLanguage,
            projects = state.projects.filterNot { it.isArchived },
            activeProjectId = activeProject?.id,
            onSelectExistingProject = { lang, projId ->
                onSelectLanguage(lang)
                onSelectProject(projId)
                onConfirmLiveSetup()
                showLanguageSetupDialog = false
            },
            onCreateNewProject = { lang, projName ->
                onCreateLanguageProject(lang, projName)
                onConfirmLiveSetup()
                showLanguageSetupDialog = false
            },
            onDismiss = {
                onConfirmLiveSetup()
                showLanguageSetupDialog = false
            }
        )
    }

    if (activeProject == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp)
                .testTag("live_coding_screen"),
            contentAlignment = Alignment.Center
        ) {
            EmptyStateView(
                title = "Choose Coding Language & Project",
                description = "Pick HTML5, Next.js, Kotlin, Java, or Python to code with live instant preview and error diagnostics.",
                actionLabel = "Select Language / Project",
                onAction = { showLanguageSetupDialog = true }
            )
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("live_coding_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!state.isFullscreenPreview) {
            // Project & File Picker + Layout Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SoftChip(
                        label = activeProject.name,
                        selected = true,
                        onClick = { showProjectDropdown = true },
                        modifier = Modifier.fillMaxWidth().testTag("live_project_picker_chip")
                    )
                    if (showProjectDropdown) {
                        StudioSearchablePickerSheet(
                            title = tr("Switch Project"),
                            subtitle = tr("Select any active workspace to live code"),
                            items = state.projects.filterNot { it.isArchived },
                            onDismiss = { showProjectDropdown = false },
                            itemKey = { it.id },
                            itemTitle = { it.name },
                            itemSubtitle = { "${it.fileCount} files • ${it.packageId.ifBlank { it.entryFile }}" },
                            itemBadge = { it.type.badge },
                            itemIcon = { Icons.Rounded.Code },
                            itemAccent = { proj ->
                                when (proj.type) {
                                    com.example.model.ProjectType.ANDROID_KOTLIN -> p.violet
                                    com.example.model.ProjectType.JAVA_ANDROID -> Color(0xFFFB923C)
                                    com.example.model.ProjectType.NEXT_JS -> p.cyan
                                    com.example.model.ProjectType.PYTHON -> p.success
                                    else -> p.primary
                                }
                            },
                            isSelected = { it.id == activeProject.id },
                            onSelect = { proj -> onSelectProject(proj.id) },
                            searchPlaceholder = tr("Filter projects..."),
                            headerIcon = Icons.Rounded.FolderOpen,
                            sheetTestTag = "live_project_picker_sheet"
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    SoftChip(
                        label = activeTab?.fileName ?: "Open File",
                        selected = false,
                        onClick = { showFileDropdown = true },
                        modifier = Modifier.fillMaxWidth().testTag("live_file_picker_chip")
                    )
                    if (showFileDropdown) {
                        StudioSearchablePickerSheet(
                            title = activeProject.name,
                            subtitle = tr("Tap any file to open in editor • color-coded by type"),
                            items = state.liveProjectFiles,
                            onDismiss = { showFileDropdown = false },
                            itemKey = { it.relativePath },
                            itemTitle = { it.name },
                            itemSubtitle = { it.relativePath.substringBeforeLast('/', "root") },
                            itemBadge = { resolveStudioFileVisual(it.name, p).badge },
                            itemIcon = { resolveStudioFileVisual(it.name, p).icon },
                            itemAccent = { resolveStudioFileVisual(it.name, p).color },
                            isSelected = { it.relativePath == activeTab?.relativePath },
                            onSelect = { file -> onOpenFile(activeProject.id, file) },
                            searchPlaceholder = tr("Search files (e.g. Main, xml, gradle)..."),
                            headerIcon = Icons.Rounded.FolderOpen,
                            headerActionLabel = tr("New Project File..."),
                            headerActionIcon = Icons.Rounded.Add,
                            onHeaderAction = { showNewFileDialog = true },
                            emptyMessage = tr("No matching files in project"),
                            sheetTestTag = "live_file_picker_sheet"
                        )
                    }
                }
                SoftChip(
                    label = "New File",
                    selected = false,
                    icon = Icons.Rounded.Add,
                    onClick = { showNewFileDialog = true },
                    modifier = Modifier.testTag("live_new_file_button")
                )
            }

            // Open Tabs Strip (strictly scoped to active project)
            if (projectOpenTabs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    projectOpenTabs.forEach { tab ->
                        val isActive = tab.absolutePath == activeTab?.absolutePath
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isActive) p.primary.copy(alpha = 0.22f) else p.raised)
                                .border(1.dp, if (isActive) p.primary else p.border, RoundedCornerShape(12.dp))
                                .clickable { onSelectTab(tab.absolutePath) }
                                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (tab.isDirty) "• ${tab.fileName}" else tab.fileName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) p.text else p.textSecondary,
                                maxLines = 1
                            )
                            IconButton(
                                onClick = {
                                    if (tab.isDirty) pendingCloseTab = tab
                                    else onCloseTab(tab.absolutePath)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close ${tab.fileName}", tint = p.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Language + Action Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SoftChip(
                    label = "Lang: ${effectiveLanguage.badge}",
                    selected = true,
                    icon = Icons.Rounded.Code,
                    onClick = { showLanguageSetupDialog = true },
                    modifier = Modifier.testTag("live_language_setup_button")
                )
                SoftChip(
                    label = "Run",
                    selected = true,
                    icon = Icons.Rounded.PlayArrow,
                    onClick = onRunLiveCode,
                    modifier = Modifier.testTag("live_run_button")
                )
                SoftChip(
                    label = "Save",
                    selected = activeTab?.isDirty == true,
                    icon = Icons.Rounded.Save,
                    onClick = onSave
                )
                SoftChip(
                    label = "Undo",
                    selected = false,
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    onClick = onUndo
                )
                SoftChip(
                    label = "Redo",
                    selected = false,
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    onClick = onRedo
                )
                SoftChip(
                    label = "Find",
                    selected = showFindReplace,
                    icon = Icons.Rounded.FindReplace,
                    onClick = { showFindReplace = !showFindReplace }
                )
                LiveCodingLayoutMode.entries.forEach { mode ->
                    SoftChip(
                        label = mode.label,
                        selected = state.liveLayoutMode == mode,
                        onClick = { onSetLayoutMode(mode) }
                    )
                }
                SoftChip(
                    label = "Console (${state.consoleLogs.size})",
                    selected = showConsole,
                    icon = Icons.Rounded.Terminal,
                    onClick = { showConsole = !showConsole }
                )
                SoftChip(
                    label = "Refresh",
                    selected = false,
                    icon = Icons.Rounded.Refresh,
                    onClick = onRefreshPreview
                )
                SoftChip(
                    label = "Full",
                    selected = false,
                    icon = Icons.Rounded.Fullscreen,
                    onClick = { onToggleFullscreen(true) }
                )
            }

            // Find & Replace Bar
            AnimatedVisibility(visible = showFindReplace) {
                GlassCard(contentPadding = PaddingValues(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = findQuery,
                            onValueChange = { findQuery = it },
                            label = { Text(tr("Find")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            label = { Text(tr("Replace")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioSecondaryButton(text = "Replace 1", onClick = { onReplace(findQuery, replaceQuery, false) })
                        StudioPrimaryButton(text = "Replace All", onClick = { onReplace(findQuery, replaceQuery, true) })
                    }
                }
            }

            // Split ratio control when in SPLIT mode
            if (state.liveLayoutMode == LiveCodingLayoutMode.SPLIT) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr("Split ${(state.splitRatio * 100).toInt()}%"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.textSecondary
                    )
                    SoftSlider(
                        value = state.splitRatio,
                        onValueChange = onSetSplitRatio,
                        valueRange = 0.25f..0.75f,
                        modifier = Modifier.weight(1f)
                    )
                    if (settings.editorAutosave) {
                        StatusPill("Autosave", p.success)
                    }
                }
            }
        } else {
            // Fullscreen Preview Exit Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill("Fullscreen Preview • ${activeProject.name}", p.cyan)
                SoftChip(
                    label = "Exit Full",
                    selected = true,
                    icon = Icons.Rounded.FullscreenExit,
                    onClick = { onToggleFullscreen(false) }
                )
            }
        }

        // Main Workspace Area (Stacked vertically on compact, side-by-side on wide >= 720dp)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val isWide = maxWidth >= 720.dp
            val effectiveMode = if (state.isFullscreenPreview) LiveCodingLayoutMode.PREVIEW_ONLY else state.liveLayoutMode

            when (effectiveMode) {
                LiveCodingLayoutMode.EDITOR_ONLY -> {
                    CodeEditorPane(
                        tab = activeTab,
                        settings = settings,
                        onTextChange = onUpdateText,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                LiveCodingLayoutMode.PREVIEW_ONLY -> {
                    PreviewPane(
                        language = effectiveLanguage,
                        projectId = activeProject.id,
                        projectType = activeProject.type,
                        projectDirPath = activeProject.directoryPath,
                        entryFile = activeProject.entryFile,
                        activeTab = activeTab,
                        openTabs = projectOpenTabs,
                        liveExecutionResult = state.liveExecutionResult,
                        pythonInputs = state.livePythonInputs,
                        revision = state.previewRevision,
                        viewport = state.previewViewport,
                        safeMode = settings.webViewSafeMode,
                        enableJs = settings.previewEnableJs,
                        isFullscreenPreview = state.isFullscreenPreview,
                        onViewportChange = onSetViewport,
                        onRunLiveCode = onRunLiveCode,
                        onRunPythonWithInputs = onRunPythonWithInputs,
                        onEditUiLiteral = onEditPreviewUiLiteral,
                        onOpenSourceFile = { rel -> onOpenFileByRelPath(activeProject.id, rel) },
                        onConsoleLog = onConsoleLog,
                        onNavigateBuildCenter = onNavigateBuildCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                LiveCodingLayoutMode.SPLIT -> {
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CodeEditorPane(
                                tab = activeTab,
                                settings = settings,
                                onTextChange = onUpdateText,
                                modifier = Modifier
                                    .weight(state.splitRatio)
                                    .fillMaxHeight()
                            )
                            PreviewPane(
                                language = effectiveLanguage,
                                projectId = activeProject.id,
                                projectType = activeProject.type,
                                projectDirPath = activeProject.directoryPath,
                                entryFile = activeProject.entryFile,
                                activeTab = activeTab,
                                openTabs = projectOpenTabs,
                                liveExecutionResult = state.liveExecutionResult,
                                pythonInputs = state.livePythonInputs,
                                revision = state.previewRevision,
                                viewport = state.previewViewport,
                                safeMode = settings.webViewSafeMode,
                                enableJs = settings.previewEnableJs,
                                isFullscreenPreview = state.isFullscreenPreview,
                                onViewportChange = onSetViewport,
                                onRunLiveCode = onRunLiveCode,
                                onRunPythonWithInputs = onRunPythonWithInputs,
                                onEditUiLiteral = onEditPreviewUiLiteral,
                                onOpenSourceFile = { rel -> onOpenFileByRelPath(activeProject.id, rel) },
                                onConsoleLog = onConsoleLog,
                                onNavigateBuildCenter = onNavigateBuildCenter,
                                modifier = Modifier
                                    .weight(1f - state.splitRatio)
                                    .fillMaxHeight()
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CodeEditorPane(
                                tab = activeTab,
                                settings = settings,
                                onTextChange = onUpdateText,
                                modifier = Modifier
                                    .weight(state.splitRatio)
                                    .fillMaxWidth()
                            )
                            PreviewPane(
                                language = effectiveLanguage,
                                projectId = activeProject.id,
                                projectType = activeProject.type,
                                projectDirPath = activeProject.directoryPath,
                                entryFile = activeProject.entryFile,
                                activeTab = activeTab,
                                openTabs = projectOpenTabs,
                                liveExecutionResult = state.liveExecutionResult,
                                pythonInputs = state.livePythonInputs,
                                revision = state.previewRevision,
                                viewport = state.previewViewport,
                                safeMode = settings.webViewSafeMode,
                                enableJs = settings.previewEnableJs,
                                isFullscreenPreview = state.isFullscreenPreview,
                                onViewportChange = onSetViewport,
                                onRunLiveCode = onRunLiveCode,
                                onRunPythonWithInputs = onRunPythonWithInputs,
                                onEditUiLiteral = onEditPreviewUiLiteral,
                                onOpenSourceFile = { rel -> onOpenFileByRelPath(activeProject.id, rel) },
                                onConsoleLog = onConsoleLog,
                                onNavigateBuildCenter = onNavigateBuildCenter,
                                modifier = Modifier
                                    .weight(1f - state.splitRatio)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Console Drawer
        AnimatedVisibility(visible = showConsole && !state.isFullscreenPreview) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                glowAccent = p.cyan,
                contentPadding = PaddingValues(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("Console & Errors (${state.consoleLogs.size})"), style = MaterialTheme.typography.titleSmall, color = p.text)
                    SoftChip(label = "Clear", selected = false, onClick = onClearConsole)
                }
                Spacer(Modifier.height(6.dp))
                if (state.consoleLogs.isEmpty()) {
                    Text(tr("No console output yet."), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(state.consoleLogs, key = { it.id }) { log ->
                            val col = when (log.level) {
                                "ERROR" -> p.error
                                "WARN" -> p.warning
                                else -> p.success
                            }
                            Text(
                                text = "[${log.level}] ${log.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = col,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNewFileDialog) {
        NewLiveFileDialog(
            language = effectiveLanguage,
            activeRelPath = activeTab?.relativePath,
            onCreateFile = { path ->
                onCreateNewFile(activeProject.id, path)
                showNewFileDialog = false
            },
            onDismiss = { showNewFileDialog = false }
        )
    }

    pendingCloseTab?.let { closingTab ->
        StudioDialog(
            title = "Unsaved Changes",
            onDismiss = { pendingCloseTab = null },
            confirmText = "Save & Close",
            onConfirm = {
                onSaveAndCloseTab(closingTab.absolutePath)
                pendingCloseTab = null
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    tr("'${closingTab.fileName}' has unsaved edits. Save before closing?"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textSecondary
                )
                StudioSecondaryButton(
                    text = "Discard Changes & Close",
                    onClick = {
                        onCloseTab(closingTab.absolutePath)
                        pendingCloseTab = null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun applyAutoIndentIfNewline(
    previous: TextFieldValue,
    incoming: TextFieldValue
): TextFieldValue {
    if (incoming.text.length != previous.text.length + 1) return incoming
    val cursor = incoming.selection.start
    if (cursor <= 0 || cursor > incoming.text.length || incoming.text[cursor - 1] != '\n') return incoming
    val prevLineStart = incoming.text.lastIndexOf('\n', startIndex = (cursor - 2).coerceAtLeast(0))
        .let { if (it < 0) 0 else it + 1 }
    val prevLineEnd = cursor - 1
    if (prevLineEnd <= prevLineStart) return incoming
    val indent = buildString {
        for (i in prevLineStart until prevLineEnd) {
            val ch = incoming.text[i]
            if (ch == ' ' || ch == '\t') append(ch) else break
        }
    }
    if (indent.isEmpty()) return incoming
    val updatedText = buildString {
        append(incoming.text, 0, cursor)
        append(indent)
        append(incoming.text, cursor, incoming.text.length)
    }
    return incoming.copy(
        text = updatedText,
        selection = TextRange(cursor + indent.length)
    )
}

@Composable
private fun CodeEditorPane(
    tab: OpenEditorTab?,
    settings: AppSettingsState,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    GlassCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp)
    ) {
        if (tab == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("Select a file to begin editing."), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            }
            return@GlassCard
        }

        var fieldValue by remember(tab.absolutePath) {
            mutableStateOf(TextFieldValue(tab.content, TextRange(tab.content.length)))
        }
        var lastEmittedText by remember(tab.absolutePath) { mutableStateOf(tab.content) }
        if (tab.content != lastEmittedText && tab.content != fieldValue.text) {
            val safeEnd = fieldValue.selection.end.coerceIn(0, tab.content.length)
            val safeStart = fieldValue.selection.start.coerceIn(0, safeEnd)
            fieldValue = TextFieldValue(tab.content, TextRange(safeStart, safeEnd))
            lastEmittedText = tab.content
        }

        val lineCount = remember(tab.content) { countNewlinesInRange(tab.content, tab.content.length) + 1 }
        val lineNumbersText = remember(lineCount) {
            (1..lineCount).joinToString("\n")
        }
        val cursorOffset = fieldValue.selection.start.coerceIn(0, fieldValue.text.length)
        val activeLineNum = remember(fieldValue.text, cursorOffset) {
            countNewlinesInRange(fieldValue.text, cursorOffset) + 1
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tab.relativePath,
                style = MaterialTheme.typography.labelSmall,
                color = p.cyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (settings.editorHighlightCurrentLine) {
                    tr("Ln $activeLineNum • $lineCount lines • ${tab.content.length} chars")
                } else {
                    tr("$lineCount lines • ${tab.content.length} chars")
                },
                style = MaterialTheme.typography.labelSmall,
                color = p.textSecondary
            )
        }
        Spacer(Modifier.height(6.dp))

        val vScroll = rememberScrollState()
        val hScroll = rememberScrollState()
        val fontSize = settings.editorFontSizeSp.sp
        val lineHeight = (settings.editorFontSizeSp + 6).sp
        val activeBorderColor = if (settings.editorHighlightCurrentLine) p.cyan.copy(alpha = 0.45f) else p.border

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.background.copy(alpha = 0.85f))
                .border(1.dp, activeBorderColor, RoundedCornerShape(12.dp))
                .verticalScroll(vScroll)
                .padding(8.dp)
        ) {
            if (settings.editorLineNumbers) {
                Text(
                    text = lineNumbersText,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        color = p.textSecondary.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            val isLargeFile = (settings.editorLargeFileMode && tab.content.length > 20_000) || tab.content.length > 80_000
            val transformation = remember(p, tab.fileName, settings.editorSyntaxHighlight, isLargeFile) {
                if (settings.editorSyntaxHighlight && !isLargeFile) SyntaxHighlightTransformation(p)
                else VisualTransformation.None
            }
            BasicTextField(
                value = fieldValue,
                onValueChange = { incoming ->
                    val nextVal = if (settings.editorAutoIndent) {
                        applyAutoIndentIfNewline(fieldValue, incoming)
                    } else incoming
                    val textChanged = nextVal.text != fieldValue.text
                    fieldValue = nextVal
                    if (textChanged) {
                        lastEmittedText = nextVal.text
                        onTextChange(nextVal.text)
                    }
                },
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    color = p.text
                ),
                cursorBrush = SolidColor(p.cyan),
                visualTransformation = transformation,
                modifier = Modifier
                    .weight(1f)
                    .then(if (!settings.editorWordWrap) Modifier.horizontalScroll(hScroll) else Modifier)
                    .testTag("live_code_editor")
            )
        }
    }
}

private fun countNewlinesInRange(text: String, endExclusive: Int): Int {
    val limit = endExclusive.coerceIn(0, text.length)
    var count = 0
    for (i in 0 until limit) {
        if (text[i] == '\n') count++
    }
    return count
}

private class SyntaxHighlightTransformation(private val palette: StudioPalette) : VisualTransformation {
    private var cachedRaw: String? = null
    private var cachedResult: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw == cachedRaw) {
            cachedResult?.let { return it }
        }
        if (raw.length > 15_000) {
            val plain = TransformedText(text, OffsetMapping.Identity)
            cachedRaw = raw
            cachedResult = plain
            return plain
        }
        val highlighted = buildAnnotatedString {
            append(raw)
            KEYWORDS_REGEX.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = palette.violet, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
            }
            TAGS_REGEX.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = palette.cyan), m.range.first, m.range.last + 1)
            }
            STRINGS_REGEX.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = palette.success), m.range.first, m.range.last + 1)
            }
            COMMENTS_REGEX.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = palette.textSecondary.copy(alpha = 0.7f)), m.range.first, m.range.last + 1)
            }
        }
        val out = TransformedText(highlighted, OffsetMapping.Identity)
        cachedRaw = raw
        cachedResult = out
        return out
    }

    private companion object {
        val KEYWORDS_REGEX = Regex("\\b(const|let|var|function|return|if|else|for|while|class|import|package|fun|val|override|true|false|null|export|default)\\b")
        val TAGS_REGEX = Regex("</?[A-Za-z0-9\\-]+|>")
        val STRINGS_REGEX = Regex("\"[^\"]*\"|'[^']*'|`[^`]*`")
        val COMMENTS_REGEX = Regex("//.*|/\\*[\\s\\S]*?\\*/|<!--.*?-->")
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewPane(
    language: LiveCodingLanguage,
    projectId: String,
    projectType: ProjectType,
    projectDirPath: String,
    entryFile: String,
    activeTab: OpenEditorTab?,
    openTabs: List<OpenEditorTab>,
    liveExecutionResult: LanguageExecutionResult?,
    pythonInputs: List<String>,
    revision: Int,
    viewport: PreviewViewport,
    safeMode: Boolean,
    enableJs: Boolean,
    isFullscreenPreview: Boolean,
    onViewportChange: (PreviewViewport) -> Unit,
    onRunLiveCode: () -> Unit,
    onRunPythonWithInputs: (List<String>) -> Unit,
    onEditUiLiteral: (String, String, String?, Int) -> Unit,
    onOpenSourceFile: (String) -> Unit,
    onConsoleLog: (String, String, String) -> Unit,
    onNavigateBuildCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val clipboard = LocalClipboardManager.current
    val projectRoot = remember(projectDirPath) { File(projectDirPath).canonicalFile }
    val canonicalPathCache = remember { HashMap<String, String>() }
    val tabsMap = remember(openTabs) {
        buildMap(openTabs.size) {
            openTabs.forEach { tab ->
                val canonical = canonicalPathCache.getOrPut(tab.absolutePath) {
                    runCatching { File(tab.absolutePath).canonicalPath }.getOrDefault(tab.absolutePath)
                }
                put(canonical, tab.content)
            }
        }
    }

    var isVisualEditMode by remember(projectId) { mutableStateOf(false) }
    var pendingEditTarget by remember { mutableStateOf<EditableUiLiteralRequest?>(null) }
    var showQuickEditSheet by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(isVisualEditMode, webViewRef) {
        if (language == LiveCodingLanguage.NEXT_JS || language == LiveCodingLanguage.HTML5) {
            webViewRef?.evaluateJavascript(
                "window.__TK_EDIT_MODE = $isVisualEditMode; if (!window.__tkHtmlEditAttached && $isVisualEditMode) { window.__tkHtmlEditAttached = true; document.addEventListener('click', function(ev) { if (!window.__TK_EDIT_MODE) return; var t = ev.target; if (!t || !t.innerText) return; var s = String(t.innerText || '').trim(); if (!s || s.length > 180) return; ev.preventDefault(); ev.stopPropagation(); console.log('__TK_EDIT__:' + JSON.stringify({ tag: String(t.tagName || 'TEXT'), text: s.split('\\n')[0].trim() })); }, true); }",
                null
            )
        }
    }

    GlassCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        glowAccent = p.cyan,
        contentPadding = PaddingValues(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(text = language.badge, color = p.cyan)
            PreviewViewport.entries.forEach { vp ->
                SoftChip(
                    label = vp.label,
                    selected = viewport == vp,
                    onClick = { onViewportChange(vp) }
                )
            }
            if (language != LiveCodingLanguage.PYTHON) {
                SoftChip(
                    label = if (isVisualEditMode) "Edit On" else "Edit UI",
                    selected = isVisualEditMode,
                    icon = Icons.Rounded.Edit,
                    onClick = { isVisualEditMode = !isVisualEditMode },
                    modifier = Modifier.testTag("live_preview_edit_mode_chip")
                )
            }
            if (language == LiveCodingLanguage.NEXT_JS || language == LiveCodingLanguage.HTML5) {
                SoftChip(
                    label = "Quick Edit",
                    selected = false,
                    onClick = { showQuickEditSheet = true },
                    modifier = Modifier.testTag("live_preview_quick_edit_button")
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // 1. PYTHON LIVE TERMINAL, INPUT() & DIAGNOSTICS
        if (language == LiveCodingLanguage.PYTHON) {
            val activeSource = activeTab?.content ?: remember(revision, projectDirPath, entryFile) {
                runCatching { File(projectDirPath, entryFile).readText() }.getOrDefault("")
            }
            val expectedPyHash = remember(activeSource, pythonInputs) {
                activeSource.hashCode() * 31 + pythonInputs.hashCode()
            }
            val exec = if (liveExecutionResult?.language == LiveCodingLanguage.PYTHON && liveExecutionResult.sourceHash == expectedPyHash) {
                liveExecutionResult
            } else {
                remember(expectedPyHash) {
                    MultiLanguageLiveRuntime.executePython(activeSource, pythonInputs)
                }
            }
            var inputDrafts by remember(exec.detectedInputPrompts, pythonInputs) {
                mutableStateOf(
                    List(exec.detectedInputPrompts.size) { i -> pythonInputs.getOrElse(i) { "" } }
                )
            }
            PreviewViewportFrame(
                viewport = viewport,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (exec.success) "Python Ready • ${exec.executionMs}ms" else "Python Error (${exec.diagnostics.count { it.severity == "ERROR" }})",
                        color = if (exec.success) p.success else p.error
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SoftChip(label = "Run", selected = true, icon = Icons.Rounded.PlayArrow, onClick = onRunLiveCode)
                        SoftChip(
                            label = "Copy Out",
                            selected = false,
                            onClick = {
                                clipboard.setText(AnnotatedString(exec.outputLines.joinToString("\n")))
                                onConsoleLog("INFO", "Copied Python output", "PY")
                            }
                        )
                    }
                }

                if (exec.detectedInputPrompts.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.raised)
                            .border(1.dp, p.cyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("Interactive input() values"), style = MaterialTheme.typography.labelSmall, color = p.cyan)
                            exec.detectedInputPrompts.forEachIndexed { idx, promptLabel ->
                                OutlinedTextField(
                                    value = inputDrafts.getOrElse(idx) { "" },
                                    onValueChange = { v ->
                                        inputDrafts = inputDrafts.toMutableList().also { list ->
                                            if (idx in list.indices) list[idx] = v
                                        }
                                    },
                                    label = { Text(promptLabel) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            StudioPrimaryButton(
                                text = "Run with Inputs",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = { onRunPythonWithInputs(inputDrafts) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("live_python_run_inputs")
                            )
                        }
                    }
                }

                if (exec.diagnostics.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.error.copy(alpha = 0.12f))
                            .border(1.dp, p.error.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            exec.diagnostics.forEach { d ->
                                Text(
                                    text = "[${d.severity}] ${tr("Line ${d.line}")}: ${d.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (d.severity == "ERROR") p.error else p.warning
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.background.copy(alpha = 0.9f))
                        .border(1.dp, p.border, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("STDOUT / TERMINAL"), style = MaterialTheme.typography.labelSmall, color = p.cyan)
                        val body = if (exec.outputLines.isEmpty()) tr("(No print output)") else exec.outputLines.joinToString("\n")
                        Text(
                            text = body,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = p.text
                            )
                        )
                    }
                }

                StudioSecondaryButton(
                    text = "Build Installable APK / AAB",
                    icon = Icons.Rounded.Build,
                    onClick = onNavigateBuildCenter,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            }
            return@GlassCard
        }

        // 2. JAVA LIVE EXECUTION CONSOLE + ANDROID UI AST
        if (language == LiveCodingLanguage.JAVA) {
            var javaTab by remember { mutableStateOf("Combined") }
            val activeSource = activeTab?.content ?: remember(revision, projectDirPath, entryFile) {
                runCatching { File(projectDirPath, entryFile).readText() }.getOrDefault("")
            }
            val preferredRel = activeTab?.relativePath ?: entryFile
            val expectedJavaHash = remember(activeSource, preferredRel, tabsMap) {
                var h = activeSource.hashCode() * 31 + preferredRel.hashCode()
                tabsMap.entries.sortedBy { it.key }.forEach { (k, v) -> h = h * 31 + k.hashCode() + v.hashCode() }
                h
            }
            val exec = if (liveExecutionResult?.language == LiveCodingLanguage.JAVA && liveExecutionResult.sourceHash == expectedJavaHash) {
                liveExecutionResult
            } else {
                remember(expectedJavaHash, projectDirPath) {
                    MultiLanguageLiveRuntime.executeJava(
                        source = activeSource,
                        projectDir = projectRoot,
                        appName = projectRoot.name.ifBlank { "Java App" },
                        unsavedTabsByCanonicalPath = tabsMap,
                        preferredFileRel = preferredRel
                    )
                }
            }
            PreviewViewportFrame(
                viewport = viewport,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (exec.success) "Java Ready • ${exec.uiNodes.size} widgets" else "Java Diagnostics (${exec.diagnostics.size})",
                        color = if (exec.success) p.success else p.warning
                    )
                    SoftChip(label = "Run main()", selected = true, icon = Icons.Rounded.PlayArrow, onClick = onRunLiveCode)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Combined", "Console", "Android UI").forEach { mode ->
                        SoftChip(label = mode, selected = javaTab == mode, onClick = { javaTab = mode })
                    }
                }

                if (exec.diagnostics.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.warning.copy(alpha = 0.12f))
                            .border(1.dp, p.warning.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            exec.diagnostics.forEach { d ->
                                Text(
                                    text = "[${d.severity}] Ln ${d.line}: ${d.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (d.severity == "ERROR") p.error else p.warning
                                )
                            }
                        }
                    }
                }

                if (javaTab == "Combined" || javaTab == "Console") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.background.copy(alpha = 0.9f))
                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("JAVA OUTPUT"), style = MaterialTheme.typography.labelSmall, color = p.cyan)
                            Text(
                                text = exec.outputLines.joinToString("\n"),
                                style = TextStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = p.text
                                )
                            )
                        }
                    }
                }

                if (javaTab == "Combined" || javaTab == "Android UI") {
                    NativeUiAstWidgetPreview(
                        nodes = exec.uiNodes,
                        revisionKey = "$revision:$expectedJavaHash",
                        editMode = isVisualEditMode,
                        onEditNode = { node ->
                            pendingEditTarget = EditableUiLiteralRequest(
                                tagLabel = node.kind.uppercase(),
                                rawLiteral = node.rawLiteral.ifBlank { node.text },
                                sourceRelPath = node.sourceRelPath.ifBlank { preferredRel },
                                lineNumber = node.lineNumber
                            )
                        },
                        onConsoleLog = { level, msg, src -> onConsoleLog(level, msg, src) }
                    )
                }

                StudioSecondaryButton(
                    text = "Build APK / GitHub CI",
                    icon = Icons.Rounded.Build,
                    onClick = onNavigateBuildCenter,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            }
            pendingEditTarget?.let { req ->
                EditPreviewLiteralDialog(
                    request = req,
                    onSave = { newVal ->
                        onEditUiLiteral(req.rawLiteral, newVal, req.sourceRelPath, req.lineNumber)
                        pendingEditTarget = null
                    },
                    onOpenSource = { rel ->
                        onOpenSourceFile(rel)
                        pendingEditTarget = null
                    },
                    onDismiss = { pendingEditTarget = null }
                )
            }
            return@GlassCard
        }

        // 3. KOTLIN / COMPOSE NATIVE UI AST PREVIEW
        if (language == LiveCodingLanguage.KOTLIN || projectType == ProjectType.ANDROID_KOTLIN) {
            val preferredRel = activeTab?.relativePath
            val compilePreview = remember(revision, projectDirPath, tabsMap, preferredRel) {
                val syntheticMeta = ProjectMetadata(
                    id = "preview",
                    name = projectRoot.name.ifBlank { "Native App" },
                    directoryPath = projectRoot.absolutePath,
                    type = ProjectType.ANDROID_KOTLIN,
                    createdAt = 0L,
                    updatedAt = 0L,
                    sizeBytes = 0L,
                    fileCount = 0,
                    entryFile = entryFile
                )
                KotlinUiAstCompilerEngine.compileProject(
                    projectDir = projectRoot,
                    project = syntheticMeta,
                    config = BuildConfigSpec(),
                    unsavedTabsByCanonicalPath = tabsMap,
                    preferredFileRel = preferredRel
                )
            }

            PreviewViewportFrame(
                viewport = viewport,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = "Native UI AST • ${compilePreview.nodes.size} widgets",
                        color = if (compilePreview.syntaxErrors.isEmpty()) p.success else p.warning
                    )
                    Text(
                        tr("${compilePreview.declaredSymbols.size} symbols"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.cyan
                    )
                }

                if (compilePreview.syntaxErrors.isNotEmpty()) {
                    Text(
                        "${tr("Syntax Note:")} ${compilePreview.syntaxErrors.first()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.warning
                    )
                }

                NativeUiAstWidgetPreview(
                    nodes = compilePreview.nodes,
                    revisionKey = "$revision:$projectDirPath:${tabsMap.hashCode()}",
                    editMode = isVisualEditMode,
                    onEditNode = { node ->
                        pendingEditTarget = EditableUiLiteralRequest(
                            tagLabel = node.kind.uppercase(),
                            rawLiteral = node.rawLiteral.ifBlank { node.text },
                            sourceRelPath = node.sourceRelPath.ifBlank { preferredRel },
                            lineNumber = node.lineNumber
                        )
                    },
                    onConsoleLog = onConsoleLog
                )

                Spacer(Modifier.height(4.dp))
                StudioSecondaryButton(
                    text = "Build APK / GitHub CI",
                    icon = Icons.Rounded.Build,
                    onClick = onNavigateBuildCenter,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            }
            pendingEditTarget?.let { req ->
                EditPreviewLiteralDialog(
                    request = req,
                    onSave = { newVal ->
                        onEditUiLiteral(req.rawLiteral, newVal, req.sourceRelPath, req.lineNumber)
                        pendingEditTarget = null
                    },
                    onOpenSource = { rel ->
                        onOpenSourceFile(rel)
                        pendingEditTarget = null
                    },
                    onDismiss = { pendingEditTarget = null }
                )
            }
            return@GlassCard
        }

        // 4. HTML5 & NEXT.JS / REACT LIVE WEBVIEW (served cleanly at https://tkpreview.local/)
        val entryFileObj = remember(projectDirPath, entryFile) { File(projectDirPath, entryFile).canonicalFile }
        val entryBaseDir = remember(entryFileObj) { entryFileObj.parentFile ?: projectRoot }
        val entryAbs = entryFileObj.absolutePath
        val nextTabsHash = remember(projectDirPath, tabsMap, activeTab?.relativePath, language) {
            if (language == LiveCodingLanguage.NEXT_JS) {
                MultiLanguageLiveRuntime.computeNextJsTabsHash(projectRoot, tabsMap, activeTab?.relativePath)
            } else 0
        }
        val nextBundled = if (language == LiveCodingLanguage.NEXT_JS) {
            val rememberedBundle = remember(revision, nextTabsHash) {
                MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(
                    projectDir = projectRoot,
                    appTitle = projectRoot.name.ifBlank { "Next.js App" },
                    unsavedTabsByCanonicalPath = tabsMap,
                    preferredSourceFile = activeTab?.let { File(it.absolutePath) }
                )
            }
            if (liveExecutionResult?.language == LiveCodingLanguage.NEXT_JS &&
                !liveExecutionResult.generatedHtml.isNullOrBlank() &&
                liveExecutionResult.sourceHash == rememberedBundle.sourceHash
            ) {
                liveExecutionResult
            } else {
                rememberedBundle
            }
        } else null

        if (nextBundled != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = if (nextBundled.success) "Next.js Offline JSX Bundler • Live" else "Next.js Warning (${nextBundled.diagnostics.size})",
                    color = if (nextBundled.success) p.success else p.warning
                )
                if (nextBundled.diagnostics.isNotEmpty()) {
                    Text(
                        nextBundled.diagnostics.first().let { "Ln ${it.line}: ${it.message}" },
                        style = MaterialTheme.typography.labelSmall,
                        color = p.warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        val entryContent = remember(revision, entryAbs, entryFileObj, nextBundled?.generatedHtml, tabsMap, language) {
            val bundledHtml = nextBundled?.generatedHtml
            if (language == LiveCodingLanguage.NEXT_JS && !bundledHtml.isNullOrBlank()) {
                bundledHtml
            } else {
                tabsMap[entryAbs] ?: runCatching { entryFileObj.readText() }.getOrElse {
                    "<html><body><h3>No entry HTML found ($entryFile)</h3></body></html>"
                }
            }
        }
        val snapshotRef = remember {
            AtomicReference(
                LivePreviewSnapshot(
                    projectRoot = projectRoot,
                    entryBaseDir = entryBaseDir,
                    entryFileRel = entryFile,
                    entryContent = entryContent,
                    openTabsByCanonicalPath = tabsMap
                )
            )
        }
        snapshotRef.set(
            LivePreviewSnapshot(
                projectRoot = projectRoot,
                entryBaseDir = entryBaseDir,
                entryFileRel = entryFile,
                entryContent = entryContent,
                openTabsByCanonicalPath = tabsMap
            )
        )

        BackHandler(enabled = !isFullscreenPreview && (webViewRef?.canGoBack() == true)) {
            webViewRef?.goBack()
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White),
            contentAlignment = Alignment.TopCenter
        ) {
            val widthMod = if (viewport.widthDp != null) {
                Modifier.widthIn(max = viewport.widthDp.dp).fillMaxSize()
            } else {
                Modifier.fillMaxSize()
            }

            AndroidView(
                modifier = widthMod.testTag("live_webview_preview"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        settings.javaScriptEnabled = enableJs
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.setSupportZoom(false)
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        settings.textZoom = 100
                        setOnTouchListener { v, ev ->
                            if (ev != null && ev.action == android.view.MotionEvent.ACTION_UP) {
                                v.performClick()
                            }
                            ev != null && ev.pointerCount > 1
                        }
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        disableLegacyFileUrlAccess(settings)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                if (consoleMessage != null) {
                                    val msg = consoleMessage.message().orEmpty()
                                    if (msg.startsWith("__TK_EDIT__:")) {
                                        val payload = msg.removePrefix("__TK_EDIT__:")
                                        val obj = runCatching { org.json.JSONObject(payload) }.getOrNull()
                                        val tappedText = obj?.optString("text", "")?.trim().orEmpty()
                                        val tappedTag = obj?.optString("tag", "TEXT")?.trim().orEmpty()
                                        if (tappedText.isNotEmpty()) {
                                            pendingEditTarget = EditableUiLiteralRequest(
                                                tagLabel = tappedTag,
                                                rawLiteral = tappedText,
                                                sourceRelPath = activeTab?.relativePath ?: entryFile,
                                                lineNumber = 0
                                            )
                                        }
                                        return true
                                    }
                                    val lvl = when (consoleMessage.messageLevel()) {
                                        ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                                        ConsoleMessage.MessageLevel.WARNING -> "WARN"
                                        else -> "LOG"
                                    }
                                    onConsoleLog(lvl, msg, consoleMessage.sourceId() ?: "preview")
                                }
                                return true
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val targetUrl = request?.url?.toString()
                                val allowed = LivePreviewSecurityCore.isAllowedNavigationUrl(targetUrl, safeMode)
                                if (!allowed) {
                                    onConsoleLog("WARN", "Blocked navigation outside safe preview origin: $targetUrl", "WebView")
                                }
                                return !allowed
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                val url = request?.url ?: return null
                                val scheme = url.scheme?.lowercase() ?: return null
                                if (scheme == "file" || scheme == "content" || scheme == "javascript") {
                                    return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                                }
                                if (url.host.equals(LivePreviewSecurityCore.PREVIEW_HOST, ignoreCase = true)) {
                                    val snap = snapshotRef.get()
                                    val reqPath = url.path.orEmpty()
                                    val headers = mapOf(
                                        "Access-Control-Allow-Origin" to "*",
                                        "Cache-Control" to "no-cache"
                                    )
                                    if (reqPath.isBlank() || reqPath == "/") {
                                        return WebResourceResponse(
                                            "text/html",
                                            "UTF-8",
                                            200,
                                            "OK",
                                            headers,
                                            ByteArrayInputStream(snap.entryContent.toByteArray(Charsets.UTF_8))
                                        )
                                    }
                                    val resolved = LivePreviewSecurityCore.resolveConfinedPreviewFile(snap.entryBaseDir, snap.projectRoot, reqPath)
                                    if (resolved != null) {
                                        val unsaved = snap.openTabsByCanonicalPath[resolved.canonicalPath]
                                        val mime = LivePreviewSecurityCore.resolveMimeType(resolved.name)
                                        val encoding = if (LivePreviewSecurityCore.isTextMimeType(mime)) "UTF-8" else null
                                        if (unsaved != null) {
                                            return WebResourceResponse(mime, "UTF-8", 200, "OK", headers, ByteArrayInputStream(unsaved.toByteArray(Charsets.UTF_8)))
                                        }
                                        val stream = runCatching { FileInputStream(resolved) }.getOrNull()
                                        if (stream != null) {
                                            return WebResourceResponse(mime, encoding, 200, "OK", headers, stream)
                                        }
                                    }
                                    if (!reqPath.substringAfterLast('/').contains('.')) {
                                        val htmlSibling = LivePreviewSecurityCore.resolveConfinedPreviewFile(
                                            snap.entryBaseDir,
                                            snap.projectRoot,
                                            "${reqPath.trimEnd('/')}.html"
                                        )
                                        if (htmlSibling != null) {
                                            val stream = runCatching { FileInputStream(htmlSibling) }.getOrNull()
                                            if (stream != null) {
                                                return WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, stream)
                                            }
                                        }
                                    }
                                    return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", headers, ByteArrayInputStream(ByteArray(0)))
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (isVisualEditMode) {
                                    view?.evaluateJavascript("window.__TK_EDIT_MODE = true;", null)
                                }
                            }

                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                handler?.cancel()
                                onConsoleLog("ERROR", "Cancelled untrusted SSL handshake in preview", "WebView")
                            }

                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                onConsoleLog("ERROR", error?.description?.toString() ?: "Resource load error", "WebView")
                            }
                        }
                        webViewRef = this
                    }
                },
                update = { webView ->
                    webViewRef = webView
                    val tagKey = "$revision:$safeMode:$enableJs:$entryAbs:${language.name}:${entryContent.hashCode()}:${tabsMap.hashCode()}"
                    if (webView.tag != tagKey) {
                        webView.tag = tagKey
                        webView.settings.javaScriptEnabled = enableJs
                        webView.settings.allowFileAccess = false
                        webView.settings.allowContentAccess = false
                        disableLegacyFileUrlAccess(webView.settings)
                        webView.loadUrl("${LivePreviewSecurityCore.PREVIEW_ORIGIN}/?rev=$revision&lang=${language.name}&safe=$safeMode")
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.destroy()
                    if (webViewRef === webView) webViewRef = null
                }
            )
        }
        Spacer(Modifier.height(6.dp))
        StudioSecondaryButton(
            text = "Build Installable APK / AAB",
            icon = Icons.Rounded.Build,
            onClick = onNavigateBuildCenter,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("live_web_build_apk_button")
        )

        if (showQuickEditSheet) {
            val activeSrc = activeTab?.content ?: entryContent
            val snippets = remember(activeSrc) { MultiLanguageLiveRuntime.extractEditableUiSnippets(activeSrc) }
            StudioDialog(
                title = "Quick Edit UI Copy",
                onDismiss = { showQuickEditSheet = false },
                confirmText = "Done",
                onConfirm = { showQuickEditSheet = false }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (snippets.isEmpty()) {
                        Text(
                            tr("No inline JSX/HTML text literals detected in this file."),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    } else {
                        snippets.forEach { (lineNum, literal) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(p.raised)
                                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                                    .clickable {
                                        showQuickEditSheet = false
                                        pendingEditTarget = EditableUiLiteralRequest(
                                            tagLabel = "Ln $lineNum",
                                            rawLiteral = literal,
                                            sourceRelPath = activeTab?.relativePath ?: entryFile,
                                            lineNumber = lineNum
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(literal, style = MaterialTheme.typography.bodyMedium, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(tr("Line $lineNum"), style = MaterialTheme.typography.labelSmall, color = p.cyan)
                                }
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit $literal", tint = p.cyan)
                            }
                        }
                    }
                }
            }
        }

        pendingEditTarget?.let { req ->
            EditPreviewLiteralDialog(
                request = req,
                onSave = { newVal ->
                    onEditUiLiteral(req.rawLiteral, newVal, req.sourceRelPath, req.lineNumber)
                    pendingEditTarget = null
                },
                onOpenSource = { rel ->
                    onOpenSourceFile(rel)
                    pendingEditTarget = null
                },
                onDismiss = { pendingEditTarget = null }
            )
        }
    }
}

private data class EditableUiLiteralRequest(
    val tagLabel: String,
    val rawLiteral: String,
    val sourceRelPath: String?,
    val lineNumber: Int
)

@Composable
private fun EditPreviewLiteralDialog(
    request: EditableUiLiteralRequest,
    onSave: (String) -> Unit,
    onOpenSource: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    var draftText by remember(request) { mutableStateOf(request.rawLiteral) }
    StudioDialog(
        title = "Edit UI Element (${request.tagLabel})",
        onDismiss = onDismiss,
        confirmText = "Apply to Code",
        onConfirm = { onSave(draftText) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val loc = buildString {
                if (!request.sourceRelPath.isNullOrBlank()) append(request.sourceRelPath)
                if (request.lineNumber > 0) append(" : Ln ${request.lineNumber}")
            }
            if (loc.isNotBlank()) {
                Text(loc, style = MaterialTheme.typography.labelSmall, color = p.cyan)
            }
            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it },
                label = { Text(tr("Display Text")) },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preview_edit_literal_input")
            )
            if (!request.sourceRelPath.isNullOrBlank()) {
                StudioSecondaryButton(
                    text = "Open Source File",
                    onClick = { onOpenSource(request.sourceRelPath) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun NewLiveFileDialog(
    language: LiveCodingLanguage,
    activeRelPath: String?,
    onCreateFile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    val parentPrefix = activeRelPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }?.let { "$it/" } ?: ""
    val defaultSuggestion = when (language) {
        LiveCodingLanguage.NEXT_JS -> "${parentPrefix}NewComponent.tsx"
        LiveCodingLanguage.KOTLIN -> "${parentPrefix}NewScreen.kt"
        LiveCodingLanguage.JAVA -> "${parentPrefix}HelperClass.java"
        LiveCodingLanguage.PYTHON -> "${parentPrefix}module_helper.py"
        LiveCodingLanguage.HTML5 -> "${parentPrefix}page.html"
    }
    var pathInput by remember(language, activeRelPath) { mutableStateOf(defaultSuggestion) }
    val presets = when (language) {
        LiveCodingLanguage.KOTLIN -> listOf(
            "app/src/main/java/FeatureScreen.kt",
            "app/src/main/java/UiState.kt",
            "app/src/main/res/layout/activity_feature.xml",
            "app/src/main/res/values/strings.xml"
        )
        LiveCodingLanguage.JAVA -> listOf(
            "app/src/main/java/FeatureActivity.java",
            "app/src/main/java/Helper.java",
            "app/src/main/res/layout/activity_feature.xml"
        )
        LiveCodingLanguage.NEXT_JS -> listOf(
            "src/components/Card.tsx",
            "src/app/about/page.tsx",
            "src/app/globals.css",
            "src/lib/helpers.ts"
        )
        LiveCodingLanguage.PYTHON -> listOf(
            "utils.py",
            "models.py",
            "config.json"
        )
        LiveCodingLanguage.HTML5 -> listOf(
            "about.html",
            "styles.css",
            "app.js"
        )
    }
    StudioDialog(
        title = "Add Project Source File",
        onDismiss = onDismiss,
        confirmText = "Create File",
        onConfirm = { onCreateFile(pathInput) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                tr("Enter file name or nested path (for example src/components/Header.tsx)."),
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
            OutlinedTextField(
                value = pathInput,
                onValueChange = { pathInput = it },
                label = { Text(tr("Relative File Path")) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_new_file_path_input")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { preset ->
                    SoftChip(
                        label = preset.substringAfterLast('/'),
                        selected = pathInput == preset,
                        onClick = { pathInput = preset }
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewViewportFrame(
    viewport: PreviewViewport,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val p = StudioTheme.palette
    val frameWidthMod = if (viewport.widthDp != null) {
        Modifier.widthIn(max = viewport.widthDp.dp).fillMaxSize()
    } else {
        Modifier.fillMaxSize()
    }
    Box(
        modifier = modifier,
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = frameWidthMod
                .clip(RoundedCornerShape(14.dp))
                .background(p.background.copy(alpha = 0.45f))
                .border(
                    width = if (viewport == PreviewViewport.FULL) 1.dp else 1.5.dp,
                    color = if (viewport == PreviewViewport.FULL) p.border else p.primary.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            content()
        }
    }
}

@Composable
private fun NativeUiAstWidgetPreview(
    nodes: List<NativeUiNode>,
    revisionKey: String,
    editMode: Boolean = false,
    onEditNode: (NativeUiNode) -> Unit = {},
    onConsoleLog: (String, String, String) -> Unit
) {
    val p = StudioTheme.palette
    var previewBanner by remember(revisionKey, editMode) {
        mutableStateOf(if (editMode) "Edit UI Mode: Tap Edit on any widget" else "Interactive Native UI Preview • Tap widgets below")
    }
    var switchStates by remember(revisionKey) {
        mutableStateOf<Map<Int, Boolean>>(emptyMap())
    }
    var inputStates by remember(revisionKey) {
        mutableStateOf<Map<Int, String>>(emptyMap())
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr(previewBanner), style = MaterialTheme.typography.labelSmall, color = p.cyan)
        if (nodes.isEmpty()) {
            Text(
                tr("Add Compose/XML/View elements or Button/Text statements to inspect interactive Android UI widgets."),
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
        }
        nodes.forEachIndexed { idx, node ->
            val canEdit = node.kind != "section" && (node.rawLiteral.isNotBlank() || node.text.isNotBlank())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    when (node.kind) {
                        "section" -> Text(node.text, style = MaterialTheme.typography.labelLarge, color = p.cyan)
                        "heading" -> Text(node.text, style = MaterialTheme.typography.titleMedium, color = p.text)
                        "text", "listitem" -> Text(node.text, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        "chip" -> SoftChip(
                            label = node.text,
                            selected = false,
                            onClick = {
                                if (editMode && canEdit) onEditNode(node)
                                else {
                                    previewBanner = "Chip tapped: ${node.text}"
                                    onConsoleLog("INFO", previewBanner, "NativeAST")
                                }
                            }
                        )
                        "input" -> OutlinedTextField(
                            value = inputStates[idx] ?: "",
                            onValueChange = { v -> inputStates = inputStates + (idx to v) },
                            label = { Text(node.text) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        "switch" -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(node.text, style = MaterialTheme.typography.bodySmall, color = p.text)
                            SoftSwitch(
                                checked = switchStates[idx] ?: false,
                                onCheckedChange = { checked ->
                                    switchStates = switchStates + (idx to checked)
                                    previewBanner = "${node.text}: ${if (checked) "ON" else "OFF"}"
                                    onConsoleLog("INFO", previewBanner, "NativeAST")
                                }
                            )
                        }
                        "button" -> StudioPrimaryButton(
                            text = node.text,
                            onClick = {
                                if (editMode && canEdit) {
                                    onEditNode(node)
                                } else {
                                    val msg = node.detail.ifBlank { "${node.text} executed on NativeApp runtime" }
                                    previewBanner = msg
                                    onConsoleLog("INFO", "Preview Action: $msg", "NativeAST")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (canEdit && editMode) {
                    IconButton(
                        onClick = { onEditNode(node) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("native_preview_edit_$idx")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit ${node.text}",
                            tint = p.cyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveLanguageSetupDialog(
    initialLanguage: LiveCodingLanguage,
    projects: List<ProjectMetadata>,
    activeProjectId: String?,
    onSelectExistingProject: (LiveCodingLanguage, String) -> Unit,
    onCreateNewProject: (LiveCodingLanguage, String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = StudioTheme.palette
    var selectedLang by remember { mutableStateOf(initialLanguage) }
    var newProjectName by remember { mutableStateOf("") }
    val sortedProjects = remember(projects, selectedLang) {
        val (matching, others) = projects.partition { it.type == selectedLang.projectType }
        matching + others
    }

    StudioDialog(
        title = "Select Coding Language & Project",
        onDismiss = onDismiss,
        confirmText = "Create & Code",
        onConfirm = {
            onCreateNewProject(
                selectedLang,
                newProjectName.trim().ifBlank { "TK ${selectedLang.label.substringBefore(' ')} App" }
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                tr("1. Pick Language"),
                style = MaterialTheme.typography.labelLarge,
                color = p.cyan
            )
            LiveCodingLanguage.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { lang ->
                        SoftChip(
                            label = lang.label,
                            selected = selectedLang == lang,
                            onClick = { selectedLang = lang },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_lang_chip_${lang.name.lowercase()}")
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text(tr(selectedLang.subtitle), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)

            Spacer(Modifier.height(2.dp))
            Text(
                tr("2. Create New ${selectedLang.badge} Project"),
                style = MaterialTheme.typography.labelLarge,
                color = p.cyan
            )
            OutlinedTextField(
                value = newProjectName,
                onValueChange = { newProjectName = it },
                label = { Text(tr("New Project Name")) },
                placeholder = { Text("TK ${selectedLang.label.substringBefore(' ')} App") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_setup_new_project_input")
            )

            if (sortedProjects.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    tr("Or Open Existing Project"),
                    style = MaterialTheme.typography.labelLarge,
                    color = p.cyan
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    sortedProjects.take(6).forEach { proj ->
                        val isMatch = proj.type == selectedLang.projectType
                        val isCurr = proj.id == activeProjectId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isMatch) p.cyan.copy(alpha = 0.14f) else p.raised)
                                .border(1.dp, if (isCurr) p.primary else p.border, RoundedCornerShape(12.dp))
                                .clickable { onSelectExistingProject(selectedLang, proj.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(proj.name, style = MaterialTheme.typography.bodyMedium, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(proj.entryFile, style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusPill(
                                text = proj.type.badge,
                                color = if (isMatch) p.cyan else p.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun disableLegacyFileUrlAccess(settings: WebSettings) {
    settings.allowFileAccessFromFileURLs = false
    settings.allowUniversalAccessFromFileURLs = false
}
