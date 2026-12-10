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
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    var showProjectDropdown by remember { mutableStateOf(false) }
    var showFileDropdown by remember { mutableStateOf(false) }
    var showFindReplace by remember { mutableStateOf(false) }
    var showConsole by remember(settings.previewShowConsoleByDefault) { mutableStateOf(settings.previewShowConsoleByDefault) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var pendingCloseTab by remember { mutableStateOf<OpenEditorTab?>(null) }
    var showLanguageSetupDialog by remember { mutableStateOf(!state.hasConfirmedLiveSetup) }

    val activeProject = state.projects.firstOrNull { it.id == state.liveProjectId }
    val activeTab = state.openTabs.firstOrNull { it.absolutePath == state.activeTabPath }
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
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(expanded = showProjectDropdown, onDismissRequest = { showProjectDropdown = false }) {
                        state.projects.filterNot { it.isArchived }.forEach { proj ->
                            DropdownMenuItem(
                                text = { Text("${proj.name} (${proj.type.badge})") },
                                onClick = {
                                    showProjectDropdown = false
                                    onSelectProject(proj.id)
                                }
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    SoftChip(
                        label = activeTab?.fileName ?: "Open File",
                        selected = false,
                        onClick = { showFileDropdown = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(expanded = showFileDropdown, onDismissRequest = { showFileDropdown = false }) {
                        state.liveProjectFiles.forEach { file ->
                            DropdownMenuItem(
                                text = { Text(file.relativePath) },
                                onClick = {
                                    showFileDropdown = false
                                    onOpenFile(activeProject.id, file)
                                }
                            )
                        }
                    }
                }
            }

            // Open Tabs Strip
            if (state.openTabs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.openTabs.forEach { tab ->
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
                            label = { Text("Find") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            label = { Text("Replace") },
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
                        "Split ${(state.splitRatio * 100).toInt()}%",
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
                        projectType = activeProject.type,
                        projectDirPath = activeProject.directoryPath,
                        entryFile = activeProject.entryFile,
                        activeTab = activeTab,
                        openTabs = state.openTabs,
                        liveExecutionResult = state.liveExecutionResult,
                        revision = state.previewRevision,
                        viewport = state.previewViewport,
                        safeMode = settings.webViewSafeMode,
                        enableJs = settings.previewEnableJs,
                        isFullscreenPreview = state.isFullscreenPreview,
                        onViewportChange = onSetViewport,
                        onRunLiveCode = onRunLiveCode,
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
                                projectType = activeProject.type,
                                projectDirPath = activeProject.directoryPath,
                                entryFile = activeProject.entryFile,
                                activeTab = activeTab,
                                openTabs = state.openTabs,
                                liveExecutionResult = state.liveExecutionResult,
                                revision = state.previewRevision,
                                viewport = state.previewViewport,
                                safeMode = settings.webViewSafeMode,
                                enableJs = settings.previewEnableJs,
                                isFullscreenPreview = state.isFullscreenPreview,
                                onViewportChange = onSetViewport,
                                onRunLiveCode = onRunLiveCode,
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
                                projectType = activeProject.type,
                                projectDirPath = activeProject.directoryPath,
                                entryFile = activeProject.entryFile,
                                activeTab = activeTab,
                                openTabs = state.openTabs,
                                liveExecutionResult = state.liveExecutionResult,
                                revision = state.previewRevision,
                                viewport = state.previewViewport,
                                safeMode = settings.webViewSafeMode,
                                enableJs = settings.previewEnableJs,
                                isFullscreenPreview = state.isFullscreenPreview,
                                onViewportChange = onSetViewport,
                                onRunLiveCode = onRunLiveCode,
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
                    Text("Console & Errors (${state.consoleLogs.size})", style = MaterialTheme.typography.titleSmall, color = p.text)
                    SoftChip(label = "Clear", selected = false, onClick = onClearConsole)
                }
                Spacer(Modifier.height(6.dp))
                if (state.consoleLogs.isEmpty()) {
                    Text("No console output yet.", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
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
                    "'${closingTab.fileName}' has unsaved edits. Save before closing?",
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
                Text("Select a file to begin editing.", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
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
                    "Ln $activeLineNum • $lineCount lines • ${tab.content.length} chars"
                } else {
                    "$lineCount lines • ${tab.content.length} chars"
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
    projectType: ProjectType,
    projectDirPath: String,
    entryFile: String,
    activeTab: OpenEditorTab?,
    openTabs: List<OpenEditorTab>,
    liveExecutionResult: LanguageExecutionResult?,
    revision: Int,
    viewport: PreviewViewport,
    safeMode: Boolean,
    enableJs: Boolean,
    isFullscreenPreview: Boolean,
    onViewportChange: (PreviewViewport) -> Unit,
    onRunLiveCode: () -> Unit,
    onConsoleLog: (String, String, String) -> Unit,
    onNavigateBuildCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val clipboard = LocalClipboardManager.current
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
        }
        Spacer(Modifier.height(8.dp))

        // 1. PYTHON LIVE TERMINAL & DIAGNOSTICS
        if (language == LiveCodingLanguage.PYTHON) {
            val activeSource = activeTab?.content ?: remember(revision, projectDirPath, entryFile) {
                runCatching { File(projectDirPath, entryFile).readText() }.getOrDefault("")
            }
            val exec = if (liveExecutionResult?.language == LiveCodingLanguage.PYTHON) {
                liveExecutionResult
            } else {
                remember(revision, projectDirPath, activeTab?.content) {
                    MultiLanguageLiveRuntime.executePython(activeSource)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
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
                                    text = "[${d.severity}] Line ${d.line}: ${d.message}",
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
                        Text("STDOUT / TERMINAL", style = MaterialTheme.typography.labelSmall, color = p.cyan)
                        val body = if (exec.outputLines.isEmpty()) "(No print output)" else exec.outputLines.joinToString("\n")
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
            return@GlassCard
        }

        // 2. JAVA LIVE EXECUTION CONSOLE + ANDROID UI AST
        if (language == LiveCodingLanguage.JAVA) {
            var javaTab by remember { mutableStateOf("Combined") }
            val activeSource = activeTab?.content ?: remember(revision, projectDirPath, entryFile) {
                runCatching { File(projectDirPath, entryFile).readText() }.getOrDefault("")
            }
            val rootDir = remember(projectDirPath) { File(projectDirPath) }
            val exec = if (liveExecutionResult?.language == LiveCodingLanguage.JAVA) {
                liveExecutionResult
            } else {
                remember(revision, projectDirPath, activeTab?.content) {
                    MultiLanguageLiveRuntime.executeJava(activeSource, rootDir, rootDir.name.ifBlank { "Java App" })
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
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
                            Text("JAVA OUTPUT", style = MaterialTheme.typography.labelSmall, color = p.cyan)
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
                        revisionKey = "$revision:$projectDirPath",
                        onConsoleLog = { level, msg, src -> onConsoleLog(level, msg, src) }
                    )
                }

                StudioSecondaryButton(
                    text = "Build Installable APK / AAB",
                    icon = Icons.Rounded.Build,
                    onClick = onNavigateBuildCenter,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            return@GlassCard
        }

        // 3. KOTLIN / COMPOSE NATIVE UI AST PREVIEW
        if (language == LiveCodingLanguage.KOTLIN || projectType == ProjectType.ANDROID_KOTLIN) {
            val rootDir = remember(projectDirPath) { File(projectDirPath) }
            val compilePreview = remember(revision, projectDirPath, openTabs.size, activeTab?.content) {
                val syntheticMeta = ProjectMetadata(
                    id = "preview",
                    name = rootDir.name.ifBlank { "Native App" },
                    directoryPath = rootDir.absolutePath,
                    type = ProjectType.ANDROID_KOTLIN,
                    createdAt = 0L,
                    updatedAt = 0L,
                    sizeBytes = 0L,
                    fileCount = 0,
                    entryFile = entryFile
                )
                KotlinUiAstCompilerEngine.compileProject(rootDir, syntheticMeta, BuildConfigSpec())
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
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
                        "${compilePreview.declaredSymbols.size} symbols",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.cyan
                    )
                }

                if (compilePreview.syntaxErrors.isNotEmpty()) {
                    Text(
                        "Syntax Note: ${compilePreview.syntaxErrors.first()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.warning
                    )
                }

                NativeUiAstWidgetPreview(
                    nodes = compilePreview.nodes,
                    revisionKey = "$revision:$projectDirPath",
                    onConsoleLog = onConsoleLog
                )

                Spacer(Modifier.height(4.dp))
                StudioSecondaryButton(
                    text = "Build Installable APK / AAB",
                    icon = Icons.Rounded.Build,
                    onClick = onNavigateBuildCenter,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            return@GlassCard
        }

        // 4. HTML5 & NEXT.JS / REACT LIVE WEBVIEW (served cleanly at https://tkpreview.local/)
        val projectRoot = remember(projectDirPath) { File(projectDirPath).canonicalFile }
        val entryFileObj = remember(projectDirPath, entryFile) { File(projectDirPath, entryFile).canonicalFile }
        val entryBaseDir = remember(entryFileObj) { entryFileObj.parentFile ?: projectRoot }
        val canonicalPathCache = remember { HashMap<String, String>() }
        val entryAbs = entryFileObj.absolutePath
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
        val nextBundled = if (language == LiveCodingLanguage.NEXT_JS) {
            if (liveExecutionResult?.language == LiveCodingLanguage.NEXT_JS && !liveExecutionResult.generatedHtml.isNullOrBlank()) {
                liveExecutionResult
            } else {
                remember(revision, projectDirPath, activeTab?.absolutePath, activeTab?.content) {
                    MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(
                        projectDir = projectRoot,
                        appTitle = projectRoot.name.ifBlank { "Next.js App" },
                        unsavedTabsByCanonicalPath = tabsMap,
                        preferredSourceFile = activeTab?.let { File(it.absolutePath) }
                    )
                }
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

        val entryContent = remember(revision, entryAbs, entryFileObj, nextBundled?.generatedHtml, language) {
            if (language == LiveCodingLanguage.NEXT_JS && !nextBundled?.generatedHtml.isNullOrBlank()) {
                nextBundled!!.generatedHtml!!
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

        var webViewRef by remember { mutableStateOf<WebView?>(null) }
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
                        setOnTouchListener { _, ev -> ev != null && ev.pointerCount > 1 }
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        disableLegacyFileUrlAccess(settings)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                if (consoleMessage != null) {
                                    val lvl = when (consoleMessage.messageLevel()) {
                                        ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                                        ConsoleMessage.MessageLevel.WARNING -> "WARN"
                                        else -> "LOG"
                                    }
                                    onConsoleLog(lvl, consoleMessage.message(), consoleMessage.sourceId() ?: "preview")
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
                    val tagKey = "$revision:$safeMode:$enableJs:$entryAbs:${language.name}:${entryContent.hashCode()}"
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
    }
}

@Composable
private fun NativeUiAstWidgetPreview(
    nodes: List<NativeUiNode>,
    revisionKey: String,
    onConsoleLog: (String, String, String) -> Unit
) {
    val p = StudioTheme.palette
    var previewBanner by remember(revisionKey) {
        mutableStateOf("Interactive Native UI Preview • Tap widgets below")
    }
    var switchStates by remember(revisionKey) {
        mutableStateOf<Map<Int, Boolean>>(emptyMap())
    }
    var inputStates by remember(revisionKey) {
        mutableStateOf<Map<Int, String>>(emptyMap())
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(previewBanner, style = MaterialTheme.typography.labelSmall, color = p.cyan)
        if (nodes.isEmpty()) {
            Text(
                "Add Compose/XML/View elements or Button/Text statements to inspect interactive Android UI widgets.",
                style = MaterialTheme.typography.bodySmall,
                color = p.textSecondary
            )
        }
        nodes.forEachIndexed { idx, node ->
            when (node.kind) {
                "section" -> Text(node.text, style = MaterialTheme.typography.labelLarge, color = p.cyan)
                "heading" -> Text(node.text, style = MaterialTheme.typography.titleMedium, color = p.text)
                "text" -> Text(node.text, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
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
                        val msg = node.detail.ifBlank { "${node.text} executed on NativeApp runtime" }
                        previewBanner = msg
                        onConsoleLog("INFO", "Preview Action: $msg", "NativeAST")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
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
                "1. Pick Language",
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
            Text(selectedLang.subtitle, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)

            Spacer(Modifier.height(2.dp))
            Text(
                "2. Create New ${selectedLang.badge} Project",
                style = MaterialTheme.typography.labelLarge,
                color = p.cyan
            )
            OutlinedTextField(
                value = newProjectName,
                onValueChange = { newProjectName = it },
                label = { Text("New Project Name") },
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
                    "Or Open Existing Project",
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
