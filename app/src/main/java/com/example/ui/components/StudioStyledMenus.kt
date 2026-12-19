package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Javascript
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.StudioPalette
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay

data class StudioFileVisual(
    val icon: ImageVector,
    val color: Color,
    val badge: String
)

fun resolveStudioFileVisual(fileName: String, p: StudioPalette): StudioFileVisual {
    val lower = fileName.lowercase()
    return when {
        lower.endsWith(".kt") || lower.endsWith(".kts") -> {
            if (lower.endsWith(".gradle.kts")) StudioFileVisual(Icons.Rounded.Settings, p.cyan, "KTS")
            else StudioFileVisual(Icons.Rounded.Code, Color(0xFFA78BFA), "KT")
        }
        lower.endsWith(".java") -> StudioFileVisual(Icons.Rounded.Code, Color(0xFFFB923C), "JAVA")
        lower.endsWith(".gradle") -> StudioFileVisual(Icons.Rounded.Settings, p.cyan, "GRD")
        lower.endsWith(".yml") || lower.endsWith(".yaml") -> StudioFileVisual(Icons.Rounded.AccountTree, p.success, "YML")
        lower.endsWith(".xml") -> StudioFileVisual(Icons.Rounded.Description, Color(0xFF38BDF8), "XML")
        lower.endsWith(".json") -> StudioFileVisual(Icons.Rounded.DataObject, p.warning, "JSON")
        lower.endsWith(".toml") || lower.endsWith(".properties") -> StudioFileVisual(Icons.Rounded.Settings, p.primary, "CFG")
        lower.endsWith(".tsx") || lower.endsWith(".ts") -> StudioFileVisual(Icons.Rounded.Code, Color(0xFF60A5FA), "TSX")
        lower.endsWith(".jsx") || lower.endsWith(".js") || lower.endsWith(".mjs") -> StudioFileVisual(Icons.Rounded.Javascript, p.warning, "JS")
        lower.endsWith(".html") || lower.endsWith(".htm") -> StudioFileVisual(Icons.Rounded.Language, Color(0xFFF97316), "HTML")
        lower.endsWith(".css") || lower.endsWith(".scss") -> StudioFileVisual(Icons.Rounded.Style, Color(0xFF38BDF8), "CSS")
        lower.endsWith(".py") -> StudioFileVisual(Icons.Rounded.Terminal, Color(0xFF34D399), "PY")
        lower.endsWith(".md") -> StudioFileVisual(Icons.Rounded.Description, p.textSecondary, "MD")
        lower == "gradlew" || lower == "gradlew.bat" || lower.endsWith(".sh") -> StudioFileVisual(Icons.Rounded.Terminal, p.success, "SH")
        lower == ".gitignore" || lower.endsWith(".pro") -> StudioFileVisual(Icons.Rounded.Shield, p.textSecondary, "RULE")
        lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".svg") ->
            StudioFileVisual(Icons.Rounded.Image, p.violet, "IMG")
        else -> StudioFileVisual(Icons.Rounded.InsertDriveFile, p.textSecondary, lower.substringAfterLast('.', "FILE").uppercase().take(4))
    }
}

@Composable
fun StudioDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    headerTitle: String? = null,
    headerIcon: ImageVector? = null,
    headerBadge: String? = null,
    headerAccent: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = StudioTheme.palette
    val accent = headerAccent ?: p.cyan
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier
            .widthIn(min = 236.dp, max = 330.dp)
            .heightIn(max = 420.dp)
            .background(
                Brush.verticalGradient(
                    listOf(
                        p.raised.copy(alpha = 0.98f),
                        p.card.copy(alpha = 0.98f)
                    )
                )
            ),
        shape = RoundedCornerShape(18.dp),
        containerColor = p.card,
        tonalElevation = 10.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.34f))
    ) {
        if (!headerTitle.isNullOrBlank()) {
            StudioMenuHeader(
                title = headerTitle,
                icon = headerIcon,
                badge = headerBadge,
                accent = accent
            )
            Spacer(Modifier.height(4.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
    }
}

@Composable
fun StudioMenuHeader(
    title: String,
    icon: ImageVector? = null,
    badge: String? = null,
    accent: Color = StudioTheme.palette.cyan
) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .padding(top = 6.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.11f))
            .border(1.dp, accent.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
fun StudioMenuDivider(accent: Color = StudioTheme.palette.border) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        accent.copy(alpha = 0.45f),
                        Color.Transparent
                    )
                )
            )
    )
}

@Composable
fun StudioMenuOptionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    badge: String? = null,
    accent: Color = StudioTheme.palette.cyan,
    selected: Boolean = false,
    destructive: Boolean = false,
    index: Int = 0
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val effectiveAccent = if (destructive) p.error else accent
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    var revealed by remember(title, index) { mutableStateOf(motion.reduceMotion) }
    LaunchedEffect(title, index) {
        if (!motion.reduceMotion) {
            delay((index.coerceAtMost(8) * 18L))
            revealed = true
        }
    }
    val revealAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(durationMillis = if (motion.reduceMotion) 0 else 180),
        label = "menuRowAlpha"
    )
    val revealOffsetY by animateDpAsState(
        targetValue = if (revealed) 0.dp else 8.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "menuRowOffset"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "menuRowPress"
    )

    val rowBg = when {
        selected -> effectiveAccent.copy(alpha = 0.16f)
        destructive -> p.error.copy(alpha = 0.09f)
        index % 2 == 0 -> p.elevated.copy(alpha = 0.72f)
        else -> p.raised.copy(alpha = 0.45f)
    }
    val rowBorder = when {
        selected -> effectiveAccent.copy(alpha = 0.62f)
        destructive -> p.error.copy(alpha = 0.34f)
        else -> p.border.copy(alpha = 0.42f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = revealAlpha
                translationY = revealOffsetY.toPx()
            }
            .scale(pressScale)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(1.dp, rowBorder, RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = effectiveAccent),
                onClick = onClick
            )
            .heightIn(min = 48.dp)
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left line-by-line indicator stripe
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(if (subtitle != null) 34.dp else 24.dp)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                .background(
                    when {
                        selected -> effectiveAccent
                        destructive -> p.error.copy(alpha = 0.85f)
                        else -> effectiveAccent.copy(alpha = 0.32f)
                    }
                )
        )
        Spacer(Modifier.width(9.dp))

        if (leadingIcon != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(effectiveAccent.copy(alpha = if (selected) 0.22f else 0.14f))
                    .border(0.75.dp, effectiveAccent.copy(alpha = 0.32f), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = effectiveAccent,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 7.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = when {
                    destructive -> p.error
                    selected -> p.text
                    else -> p.text
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) effectiveAccent.copy(alpha = 0.92f) else p.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!badge.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = FontWeight.Bold,
                color = effectiveAccent,
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(effectiveAccent.copy(alpha = 0.15f))
                    .border(0.75.dp, effectiveAccent.copy(alpha = 0.30f), RoundedCornerShape(7.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        if (selected) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Selected",
                tint = effectiveAccent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> StudioSearchablePickerSheet(
    title: String,
    subtitle: String? = null,
    items: List<T>,
    onDismiss: () -> Unit,
    itemKey: (T) -> String,
    itemTitle: (T) -> String,
    itemSubtitle: (T) -> String? = { null },
    itemBadge: (T) -> String? = { null },
    itemIcon: (T) -> ImageVector = { Icons.Rounded.InsertDriveFile },
    itemAccent: ((T) -> Color)? = null,
    isSelected: (T) -> Boolean = { false },
    onSelect: (T) -> Unit,
    searchPlaceholder: String = "Filter list...",
    headerIcon: ImageVector = Icons.Rounded.Folder,
    headerActionLabel: String? = null,
    headerActionIcon: ImageVector? = null,
    onHeaderAction: (() -> Unit)? = null,
    emptyMessage: String = "No matching items found",
    sheetTestTag: String = "studio_picker_sheet"
) {
    val p = StudioTheme.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val filtered by remember(items, query) {
        derivedStateOf {
            val q = query.trim().lowercase()
            if (q.isEmpty()) items
            else items.filter { item ->
                itemTitle(item).lowercase().contains(q) ||
                    itemSubtitle(item)?.lowercase()?.contains(q) == true ||
                    itemBadge(item)?.lowercase()?.contains(q) == true
            }
        }
    }

    val scrollProgress by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val visible = listState.layoutInfo.visibleItemsInfo.size
            if (total <= visible || total == 0) 0f
            else (listState.firstVisibleItemIndex.toFloat() / (total - visible).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = p.card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(44.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(p.cyan.copy(alpha = 0.48f))
            )
        },
        modifier = Modifier.testTag(sheetTestTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 14.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(listOf(p.primary.copy(alpha = 0.28f), p.cyan.copy(alpha = 0.20f)))
                        )
                        .border(1.dp, p.cyan.copy(alpha = 0.42f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(headerIcon, contentDescription = null, tint = p.cyan, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${filtered.size}/${items.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = p.cyan,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cyan.copy(alpha = 0.14f))
                                .border(0.75.dp, p.cyan.copy(alpha = 0.34f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = p.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = p.textSecondary)
                }
            }

            // Optional Prominent Action Card (e.g. "+ New Project File...")
            if (!headerActionLabel.isNullOrBlank() && onHeaderAction != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    p.primary.copy(alpha = 0.24f),
                                    p.cyan.copy(alpha = 0.16f)
                                )
                            )
                        )
                        .border(1.dp, p.cyan.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                        .clickable {
                            onDismiss()
                            onHeaderAction()
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("${sheetTestTag}_header_action"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (headerActionIcon != null) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cyan.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(headerActionIcon, contentDescription = null, tint = p.cyan, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = headerActionLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "NEW",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = p.cyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.cyan.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Search Filter Field
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(searchPlaceholder, color = p.textSecondary) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = p.cyan, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = p.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = p.cyan,
                    unfocusedBorderColor = p.border.copy(alpha = 0.65f),
                    focusedContainerColor = p.elevated.copy(alpha = 0.85f),
                    unfocusedContainerColor = p.elevated.copy(alpha = 0.65f),
                    focusedTextColor = p.text,
                    unfocusedTextColor = p.text,
                    cursorColor = p.cyan
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${sheetTestTag}_search")
            )

            // Smooth Scroll Progress Indicator
            AnimatedVisibility(visible = listState.canScrollForward || listState.canScrollBackward, enter = fadeIn()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(p.border.copy(alpha = 0.25f))
                ) {
                    val fraction by animateFloatAsState(
                        targetValue = (0.22f + 0.78f * scrollProgress).coerceIn(0.22f, 1f),
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
                        label = "pickerScrollProgress"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(p.primary, p.cyan)))
                    )
                }
            }

            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(32.dp).alpha(0.6f))
                    Text(emptyMessage, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(filtered, key = { _, item -> itemKey(item) }) { idx, item ->
                        StudioMenuOptionRow(
                            title = itemTitle(item),
                            subtitle = itemSubtitle(item),
                            leadingIcon = itemIcon(item),
                            badge = itemBadge(item),
                            accent = itemAccent?.invoke(item) ?: p.cyan,
                            selected = isSelected(item),
                            index = idx,
                            modifier = Modifier.animateItem(),
                            onClick = {
                                onSelect(item)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }
}
