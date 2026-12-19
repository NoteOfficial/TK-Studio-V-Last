package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.tr
import com.example.model.WorkspaceNode
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioTheme
import java.io.File

data class FileTreeRow(
    val node: WorkspaceNode,
    val depth: Int,
    val isExpanded: Boolean
)

fun scanProjectTreeNodes(projectDir: File): Map<String, List<WorkspaceNode>> {
    if (!projectDir.exists() || !projectDir.isDirectory) return emptyMap()
    val ignored = setOf(".tkstudio_git", ".tkstudio_repair_backups")
    val childrenByParent = mutableMapOf<String, MutableList<WorkspaceNode>>()

    fun walk(dir: File, parentRel: String) {
        val entries = (dir.listFiles() ?: emptyArray())
            .filter { it.name !in ignored }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        val list = mutableListOf<WorkspaceNode>()
        for (f in entries) {
            val rel = if (parentRel.isBlank()) f.name else "$parentRel/${f.name}"
            val childCount = if (f.isDirectory) (f.listFiles()?.count { it.name !in ignored } ?: 0) else 0
            list += WorkspaceNode(
                name = f.name,
                relativePath = rel,
                absolutePath = f.absolutePath,
                isDirectory = f.isDirectory,
                sizeBytes = if (f.isDirectory) 0L else f.length(),
                lastModified = f.lastModified(),
                extension = if (f.isDirectory) "" else f.extension.lowercase(),
                childCount = childCount
            )
            if (f.isDirectory) walk(f, rel)
        }
        childrenByParent[parentRel] = list
    }

    walk(projectDir, "")
    return childrenByParent
}

fun flattenVisibleTree(
    childrenByParent: Map<String, List<WorkspaceNode>>,
    expandedDirs: Set<String>,
    searchQuery: String
): List<FileTreeRow> {
    val q = searchQuery.trim().lowercase()
    val matchingAncestors = if (q.isNotEmpty()) {
        val set = mutableSetOf<String>()
        childrenByParent.values.flatten().forEach { node ->
            if (node.name.lowercase().contains(q) || node.relativePath.lowercase().contains(q)) {
                var cur = node.relativePath.substringBeforeLast('/', "")
                while (cur.isNotEmpty()) {
                    set += cur
                    cur = cur.substringBeforeLast('/', "")
                }
            }
        }
        set
    } else emptySet()

    val rows = mutableListOf<FileTreeRow>()
    fun appendChildren(parentRel: String, depth: Int) {
        val items = childrenByParent[parentRel] ?: return
        for (node in items) {
            val isMatch = q.isEmpty() ||
                node.name.lowercase().contains(q) ||
                node.relativePath.lowercase().contains(q) ||
                node.relativePath in matchingAncestors
            if (!isMatch) continue

            val expanded = node.isDirectory && (node.relativePath in expandedDirs || node.relativePath in matchingAncestors)
            rows += FileTreeRow(node = node, depth = depth, isExpanded = expanded)
            if (expanded) appendChildren(node.relativePath, depth + 1)
        }
    }
    appendChildren("", 0)
    return rows
}

@Composable
fun ProjectFileTreeItemRow(
    row: FileTreeRow,
    onToggleFolder: () -> Unit,
    onOpenFile: () -> Unit,
    onNewFileInFolder: () -> Unit,
    onNewFolderInFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    var menuOpen by remember { mutableStateOf(false) }
    val node = row.node
    val indentDp = (10 + row.depth * 18).dp
    val (icon, iconTint) = remember(node.isDirectory, row.isExpanded, node.name, node.extension) {
        resolveIdeIconAndColor(node, row.isExpanded, p.primary, p.cyan, p.warning, p.success, p.textSecondary)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (node.isDirectory && row.isExpanded) p.elevated.copy(alpha = 0.55f) else Color.Transparent)
            .clickable {
                if (node.isDirectory) onToggleFolder() else onOpenFile()
            }
            .padding(start = indentDp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            .testTag("tree_node_${node.relativePath.replace('/', '_')}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (node.isDirectory) {
            Icon(
                imageVector = if (row.isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = tr(if (row.isExpanded) "Collapse folder" else "Expand folder"),
                tint = p.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
        } else {
            Spacer(Modifier.width(22.dp))
        }

        Icon(
            imageVector = icon,
            contentDescription = node.name,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (node.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!node.isDirectory) {
                Text(
                    text = formatBytes(node.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.textSecondary
                )
            } else if (!row.isExpanded && node.childCount > 0) {
                Text(
                    text = tr("${node.childCount} items"),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.textSecondary
                )
            }
        }

        Box {
            IconButton(
                onClick = { menuOpen = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("tree_menu_${node.relativePath.replace('/', '_')}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = tr("Actions for ${node.name}"),
                    tint = p.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            StudioDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                headerTitle = node.name,
                headerIcon = if (node.isDirectory) Icons.Rounded.FolderOpen else Icons.Rounded.Code,
                headerBadge = if (node.isDirectory) "DIR" else node.extension.uppercase().ifBlank { "FILE" }.take(4),
                headerAccent = if (node.isDirectory) p.warning else p.cyan
            ) {
                var rowIdx = 0
                if (node.isDirectory) {
                    StudioMenuOptionRow(
                        title = tr("New File Here"),
                        subtitle = tr("Add code or resource file"),
                        leadingIcon = Icons.AutoMirrored.Rounded.NoteAdd,
                        accent = p.cyan,
                        index = rowIdx++,
                        onClick = { menuOpen = false; onNewFileInFolder() }
                    )
                    StudioMenuOptionRow(
                        title = tr("New Folder Here"),
                        subtitle = tr("Create nested directory"),
                        leadingIcon = Icons.Rounded.CreateNewFolder,
                        accent = p.warning,
                        index = rowIdx++,
                        onClick = { menuOpen = false; onNewFolderInFolder() }
                    )
                } else {
                    StudioMenuOptionRow(
                        title = tr("Open in Editor"),
                        subtitle = node.relativePath,
                        leadingIcon = Icons.Rounded.Code,
                        accent = p.cyan,
                        index = rowIdx++,
                        onClick = { menuOpen = false; onOpenFile() }
                    )
                }
                StudioMenuOptionRow(
                    title = tr("Rename"),
                    leadingIcon = Icons.Rounded.Edit,
                    accent = p.primary,
                    index = rowIdx++,
                    onClick = { menuOpen = false; onRename() }
                )
                StudioMenuDivider(accent = p.error)
                StudioMenuOptionRow(
                    title = tr("Delete"),
                    leadingIcon = Icons.Rounded.Delete,
                    destructive = true,
                    index = rowIdx,
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

private fun resolveIdeIconAndColor(
    node: WorkspaceNode,
    isExpanded: Boolean,
    primary: Color,
    cyan: Color,
    warning: Color,
    success: Color,
    muted: Color
): Pair<ImageVector, Color> {
    if (node.isDirectory) {
        val folderIcon = if (isExpanded) Icons.Rounded.FolderOpen else Icons.Rounded.Folder
        return folderIcon to when (node.name.lowercase()) {
            "app", "src", "www" -> cyan
            "gradle", ".github" -> primary
            "res", "assets", "public" -> success
            else -> warning
        }
    }
    val lower = node.name.lowercase()
    return when {
        lower == "gradlew" || lower == "gradlew.bat" || lower.endsWith(".sh") ->
            Icons.Rounded.Terminal to success
        lower.endsWith(".gradle") || lower.endsWith(".gradle.kts") ->
            Icons.Rounded.Settings to cyan
        lower.endsWith(".properties") || lower.endsWith(".toml") ->
            Icons.Rounded.Settings to primary
        lower.endsWith(".kt") ->
            Icons.Rounded.Code to Color(0xFFA78BFA)
        lower.endsWith(".java") ->
            Icons.Rounded.Code to Color(0xFFFB923C)
        lower.endsWith(".xml") ->
            Icons.Rounded.Code to Color(0xFF38BDF8)
        lower.endsWith(".json") || lower.endsWith(".yml") || lower.endsWith(".yaml") ->
            Icons.Rounded.DataObject to warning
        lower.endsWith(".tsx") || lower.endsWith(".ts") || lower.endsWith(".jsx") || lower.endsWith(".js") || lower.endsWith(".mjs") ->
            Icons.Rounded.Code to cyan
        lower.endsWith(".html") || lower.endsWith(".css") ->
            Icons.Rounded.Code to Color(0xFFF472B6)
        lower.endsWith(".py") ->
            Icons.Rounded.Code to success
        lower.endsWith(".pro") || lower == ".gitignore" ->
            Icons.Rounded.Shield to muted
        lower.endsWith(".md") || lower.endsWith(".txt") ->
            Icons.AutoMirrored.Rounded.Article to primary
        node.extension in setOf("png", "jpg", "jpeg", "webp", "svg", "ico") ->
            Icons.Rounded.Image to success
        else ->
            Icons.Rounded.Description to muted
    }
}
