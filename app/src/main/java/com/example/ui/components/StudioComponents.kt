package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.tr
import com.example.model.TopBannerNotification
import com.example.model.TutorialLesson
import com.example.model.WorkspaceNode
import com.example.ui.theme.StudioTheme

@Composable
fun StudioBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val glowMult = if (motion.lowPerformanceMode) 0.5f else motion.glowIntensity
    val primaryGlowAlpha = ((if (p.isDark) 0.14f else 0.06f) * glowMult).coerceIn(0f, 0.35f)
    val cyanGlowAlpha = ((if (p.isDark) 0.09f else 0.04f) * glowMult).coerceIn(0f, 0.25f)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(p.background)
            .drawWithCache {
                val primaryCenter = Offset(size.width * 0.85f, size.height * 0.10f)
                val primaryRadius = size.maxDimension * 0.55f
                val primaryBrush = Brush.radialGradient(
                    colors = listOf(p.primary.copy(alpha = primaryGlowAlpha), Color.Transparent),
                    center = primaryCenter,
                    radius = primaryRadius
                )
                val cyanCenter = Offset(size.width * 0.12f, size.height * 0.85f)
                val cyanRadius = size.maxDimension * 0.45f
                val cyanBrush = Brush.radialGradient(
                    colors = listOf(p.cyan.copy(alpha = cyanGlowAlpha), Color.Transparent),
                    center = cyanCenter,
                    radius = cyanRadius
                )
                onDrawBehind {
                    drawCircle(brush = primaryBrush, center = primaryCenter, radius = primaryRadius)
                    drawCircle(brush = cyanBrush, center = cyanCenter, radius = cyanRadius)
                }
            },
        content = content
    )
}

/**
 * 1. GlassCard: Translucent surface, fine outline, gentle gradient/top highlight, readable contrast.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    glowAccent: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val shape: Shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val borderAlpha = ((if (p.isDark) 0.42f else 0.36f) * motion.glowIntensity).coerceIn(0.18f, 0.78f)
    val borderColor = glowAccent?.copy(alpha = borderAlpha)
        ?: if (p.isDark) p.border else p.primary.copy(alpha = 0.18f)
    val bgBrush = remember(p.glassSurface, p.card, p.isDark, motion.glassOpacity) {
        val topAlpha = if (p.isDark) motion.glassOpacity.coerceIn(0.55f, 1f) else (motion.glassOpacity + 0.08f).coerceIn(0.65f, 1f)
        val bottomAlpha = (topAlpha - 0.10f).coerceIn(0.5f, 0.98f)
        Brush.verticalGradient(
            colors = listOf(
                p.glassSurface.copy(alpha = topAlpha),
                p.card.copy(alpha = bottomAlpha)
            )
        )
    }
    val topHighlightBrush = remember(glowAccent, p.primary, p.highlight, p.isDark) {
        val accentEdge = (glowAccent ?: p.primary).copy(alpha = if (p.isDark) 0.38f else 0.24f)
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                accentEdge,
                p.highlight,
                accentEdge,
                Color.Transparent
            )
        )
    }
    val effectivePadding = if (motion.compactMode && contentPadding == PaddingValues(16.dp)) {
        PaddingValues(12.dp)
    } else contentPadding

    val interactiveMod = if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scaleMod = if (!motion.reduceMotion && !motion.lowPerformanceMode) {
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.980f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "glassScale"
            )
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
        } else Modifier
        scaleMod.then(
            Modifier.clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = glowAccent ?: p.primary),
                onClick = onClick
            )
        )
    } else Modifier

    val shadowMod = if (!motion.lowPerformanceMode && (p.isDark && glowAccent != null || !p.isDark)) {
        Modifier.shadow(
            elevation = if (glowAccent != null) 7.dp else 4.dp,
            shape = shape,
            ambientColor = (glowAccent ?: p.primary).copy(alpha = if (p.isDark) 0.45f else 0.14f),
            spotColor = p.neuShadowDark
        )
    } else Modifier

    Box(
        modifier = modifier
            .then(shadowMod)
            .clip(shape)
            .background(bgBrush, shape)
            .border(width = 1.dp, color = borderColor, shape = shape)
            .then(interactiveMod)
    ) {
        // Subtle top glass specular highlight blended with theme accent
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(topHighlightBrush)
                .align(Alignment.TopCenter)
        )
        Column(
            modifier = Modifier.padding(effectivePadding),
            content = content
        )
    }
}

/**
 * 1b. NeuSurfaceCard: Soft-Neumorphic + Glassmorphic container with subtle inner bevel & crisp edge.
 */
@Composable
fun NeuSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    accent: Color? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val solidElevated = p.elevated.copy(alpha = 1f)
    val solidCard = p.card.copy(alpha = 1f)
    val bgBrush = remember(solidElevated, solidCard, p.isDark) {
        Brush.linearGradient(
            colors = listOf(
                solidElevated,
                solidCard
            )
        )
    }
    val edgeColor = accent?.copy(alpha = 0.48f) ?: p.border
    val shadowMod = if (!motion.lowPerformanceMode) {
        Modifier.shadow(
            elevation = 16.dp,
            shape = shape,
            ambientColor = (accent ?: p.primary).copy(alpha = if (p.isDark) 0.30f else 0.16f),
            spotColor = p.neuShadowDark
        )
    } else Modifier

    Box(
        modifier = modifier
            .then(shadowMod)
            .clip(shape)
            .background(solidCard, shape)
            .background(bgBrush, shape)
            .border(1.dp, edgeColor, shape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.neuShadowLight.copy(alpha = if (p.isDark) 0.65f else 0.9f))
                .align(Alignment.TopCenter)
        )
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * 2. SoftControl: Tactile raised/inset neumorphic container with clear pressed state.
 */
@Composable
fun SoftControl(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    inset: Boolean = false,
    cornerRadius: Dp = 16.dp,
    accent: Color? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleMod = if (!motion.reduceMotion && !motion.lowPerformanceMode) {
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.960f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "softScale"
        )
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else Modifier

    val effectiveInset = inset || pressed
    val bg = when {
        effectiveInset && accent != null -> accent.copy(alpha = if (p.isDark) 0.18f else 0.14f)
        effectiveInset -> p.elevated
        else -> p.raised
    }
    val borderTopLeft = if (effectiveInset) p.neuShadowDark else p.neuShadowLight
    val borderColor = accent?.copy(alpha = if (p.isDark) 0.62f else 0.55f)
        ?: if (p.isDark) borderTopLeft.copy(alpha = 0.65f) else p.primary.copy(alpha = 0.22f)
    val shadowMod = if (p.isDark && !motion.lowPerformanceMode && !effectiveInset) {
        Modifier.shadow(
            elevation = 4.dp,
            shape = shape,
            ambientColor = p.neuShadowDark,
            spotColor = p.neuShadowDark
        )
    } else Modifier

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .then(scaleMod)
            .then(shadowMod)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, borderColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = accent ?: p.primary),
                onClick = onClick
            )
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content
    )
}

@Composable
fun SoftSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.minimumInteractiveComponentSize(),
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = p.primary,
            uncheckedThumbColor = p.textSecondary,
            uncheckedTrackColor = p.elevated,
            uncheckedBorderColor = p.border
        )
    )
}

@Composable
fun SoftSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0
) {
    val p = StudioTheme.palette
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        modifier = modifier,
        colors = SliderDefaults.colors(
            thumbColor = p.cyan,
            activeTrackColor = p.primary,
            inactiveTrackColor = p.elevated
        )
    )
}

@Composable
fun SoftChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val p = StudioTheme.palette
    SoftControl(
        onClick = onClick,
        inset = selected,
        cornerRadius = 14.dp,
        accent = if (selected) p.primary else null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) p.primary else p.textSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = tr(label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) p.text else p.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 3. Primary, Secondary, Destructive & Icon Buttons (min 48dp touch targets)
 */
@Composable
fun StudioPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleMod = if (!motion.reduceMotion && !motion.lowPerformanceMode && enabled) {
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.970f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "primaryBtnScale"
        )
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else Modifier
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, p.cyan.copy(alpha = if (enabled) (if (p.isDark) 0.35f else 0.25f) else 0.10f)),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = p.primary,
            contentColor = Color.White,
            disabledContainerColor = p.raised,
            disabledContentColor = p.textSecondary
        ),
        modifier = modifier
            .then(scaleMod)
            .defaultMinSize(minHeight = 48.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(tr(text), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun StudioSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val p = StudioTheme.palette
    val motion = StudioTheme.motion
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleMod = if (!motion.reduceMotion && !motion.lowPerformanceMode && enabled) {
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "secondaryBtnScale"
        )
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else Modifier
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, p.primary.copy(alpha = if (p.isDark) 0.32f else 0.26f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = p.raised.copy(alpha = if (p.isDark) 0.72f else 0.85f),
            contentColor = p.text
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier
            .then(scaleMod)
            .defaultMinSize(minHeight = 48.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = p.cyan, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(tr(text), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun StudioDestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val p = StudioTheme.palette
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = p.error, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(tr(text), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun StudioIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null
) {
    val p = StudioTheme.palette
    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(CircleShape)
            .background(p.raised.copy(alpha = 0.72f))
            .border(1.dp, p.border, CircleShape)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint ?: p.text)
    }
}

/**
 * 4. FolderTile: code-drawn folder, label, real count only.
 */
@Composable
fun FolderTile(
    node: WorkspaceNode,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    GlassCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        glowAccent = if (selected) p.cyan else null,
        onClick = onClick,
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FolderCanvasIcon(isOpen = selected, size = 40.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tr("${node.childCount} items"),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            }
            if (onLongClick != null) {
                IconButton(onClick = onLongClick, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = tr("Folder actions"),
                        tint = p.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * 5. FileRow: code-drawn icon based on file type, name, actual size/status, actions.
 */
@Composable
fun FileRow(
    node: WorkspaceNode,
    selected: Boolean,
    multiSelectMode: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        glowAccent = if (selected) p.primary else null,
        onClick = if (multiSelectMode) onToggleSelect else onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (multiSelectMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(checkedColor = p.primary, uncheckedColor = p.textSecondary)
                )
            }
            if (node.isDirectory) {
                FolderCanvasIcon(isOpen = selected, size = 34.dp)
            } else {
                FileTypeCanvasBadge(extension = node.extension, size = 34.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = if (node.isDirectory) {
                    tr("${node.childCount} items")
                } else {
                    "${formatBytes(node.sizeBytes)} • ${node.extension.uppercase().ifBlank { "FILE" }}"
                }
                Text(meta, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            }
            trailingAction?.invoke()
        }
    }
}

/**
 * 6. StatusPill: dot + text, never color-only.
 */
@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = tr(text),
                style = MaterialTheme.typography.labelMedium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 7. StudioSearchBar: expand, filter, clear, cancel.
 */
@Composable
fun StudioSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    expanded: Boolean = true,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    AnimatedVisibility(visible = expanded) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.elevated)
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, contentDescription = tr("Search"), tint = p.cyan, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(tr(placeholder), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.text),
                    cursorBrush = SolidColor(p.cyan),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Rounded.Close, contentDescription = tr("Clear search"), tint = p.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
            if (onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text(tr("Cancel"), color = p.primary)
                }
            }
        }
    }
}

/**
 * 8. StudioDialog: Glassmorphic dialog with 24dp radius and explicit Cancel/Confirm labels.
 */
@Composable
fun StudioDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    isDestructive: Boolean = false,
    dismissText: String = "Cancel",
    content: @Composable ColumnScope.() -> Unit
) {
    val p = StudioTheme.palette
    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        NeuSurfaceCard(
            cornerRadius = 24.dp,
            accent = if (isDestructive) p.error else p.primary,
            contentPadding = PaddingValues(22.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 500.dp)
        ) {
            Text(tr(title), style = MaterialTheme.typography.titleLarge, color = p.text)
            Spacer(Modifier.height(12.dp))
            content()
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text(tr(dismissText), color = p.textSecondary)
                }
                if (confirmText != null && onConfirm != null) {
                    Spacer(Modifier.width(8.dp))
                    if (isDestructive) {
                        StudioDestructiveButton(text = confirmText, onClick = onConfirm)
                    } else {
                        StudioPrimaryButton(text = confirmText, onClick = onConfirm)
                    }
                }
            }
        }
    }
}

/**
 * 9. EmptyStateView: drawn symbol, clear explanation, single helpful action.
 */
@Composable
fun EmptyStateView(
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EmptyStateCanvasArt(size = 84.dp)
            Text(tr(title), style = MaterialTheme.typography.titleMedium, color = p.text)
            Text(
                text = tr(description),
                style = MaterialTheme.typography.bodyMedium,
                color = p.textSecondary
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                StudioPrimaryButton(text = actionLabel, onClick = onAction)
            }
        }
    }
}

/**
 * 10. ErrorStateView: plain-language reason + retry/diagnostics actions.
 */
@Composable
fun ErrorStateView(
    title: String,
    reason: String,
    onRetry: (() -> Unit)? = null,
    onDiagnostics: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        glowAccent = p.error,
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = "Error", tint = p.error)
            Text(tr(title), style = MaterialTheme.typography.titleMedium, color = p.text)
        }
        Spacer(Modifier.height(8.dp))
        Text(tr(reason), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onRetry != null) {
                StudioPrimaryButton(text = "Retry", onClick = onRetry)
            }
            if (onDiagnostics != null) {
                StudioSecondaryButton(text = "Diagnostics", onClick = onDiagnostics)
            }
        }
    }
}

/**
 * 11 & 13. TaskLoadingCard: task-specific label, determinate ONLY when credible progress is provided,
 * otherwise animated indeterminate stage + Cancel button.
 */
@Composable
fun TaskLoadingCard(
    stageLabel: String,
    detailText: String,
    progressFraction: Float? = null,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        glowAccent = p.cyan,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(text = stageLabel, color = p.cyan)
            if (progressFraction != null) {
                Text(
                    text = "${(progressFraction.coerceIn(0f, 1f) * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = p.text
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (progressFraction != null) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progressFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = p.primary,
                trackColor = p.elevated
            )
        } else {
            ScannerBeamBar(isScanning = true)
        }
        Spacer(Modifier.height(8.dp))
        Text(tr(detailText), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        if (onCancel != null) {
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                StudioSecondaryButton(text = "Cancel Task", onClick = onCancel)
            }
        }
    }
}

/**
 * 14. TutorialStepCard with code-drawn diagram, guided objectives, checkpoint & interactive step checklist.
 */
@Composable
fun TutorialStepCard(
    lesson: TutorialLesson,
    completedSteps: Set<String>,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onToggleStep: (String) -> Unit,
    seriesLabel: String = lesson.category,
    bookmarkLabel: String = "Bookmark",
    savedLabel: String = "Saved",
    prerequisitesLabel: String = "Prerequisites",
    expectedResultLabel: String = "Expected result",
    commonErrorLabel: String = "Common mistake",
    checkpointLabel: String = "Quick check",
    openModuleLabel: String = "Open Module",
    onOpenModule: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    val doneCount = lesson.steps.indices.count { "${lesson.id}:$it" in completedSteps }
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        glowAccent = if (doneCount == lesson.steps.size) p.success else p.primary,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                StatusPill(
                    text = "$seriesLabel • ${lesson.durationMinutes} min",
                    color = p.cyan
                )
                Spacer(Modifier.height(6.dp))
                Text(lesson.title, style = MaterialTheme.typography.titleMedium, color = p.text)
            }
            SoftChip(
                label = if (isBookmarked) savedLabel else bookmarkLabel,
                selected = isBookmarked,
                onClick = onToggleBookmark
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(lesson.summary, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        Spacer(Modifier.height(10.dp))
        TutorialDiagramCanvas(
            diagramType = lesson.diagramType,
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.elevated.copy(alpha = 0.7f))
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "$prerequisitesLabel: ${lesson.prerequisites.joinToString(", ")}",
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary
        )
        if (lesson.expectedResult.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "$expectedResultLabel: ${lesson.expectedResult}",
                style = MaterialTheme.typography.bodySmall,
                color = p.success
            )
        }
        if (lesson.commonError.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                "$commonErrorLabel: ${lesson.commonError}",
                style = MaterialTheme.typography.bodySmall,
                color = p.warning
            )
        }
        lesson.safetyNote?.takeIf { it.isNotBlank() }?.let { note ->
            Spacer(Modifier.height(6.dp))
            StatusPill(text = note, color = p.error)
        }
        Spacer(Modifier.height(8.dp))
        lesson.steps.forEachIndexed { index, step ->
            val key = "${lesson.id}:$index"
            val checked = key in completedSteps
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onToggleStep(key) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.Top
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { onToggleStep(key) },
                    colors = CheckboxDefaults.colors(checkedColor = p.success, uncheckedColor = p.textSecondary)
                )
                TutorialStepSymbolCanvas(
                    stepIndex = index,
                    diagramType = lesson.diagramType,
                    size = 24.dp,
                    modifier = Modifier.padding(top = 10.dp, end = 8.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${index + 1}. ${step.title}",
                        style = MaterialTheme.typography.titleSmall,
                        color = p.text
                    )
                    Text(step.instruction, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                    Text(
                        "${tr("Target:")} ${step.targetScreenHint}",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.cyan
                    )
                }
            }
        }
        if (lesson.checkpointQuestion.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "$checkpointLabel: ${lesson.checkpointQuestion}",
                style = MaterialTheme.typography.labelMedium,
                color = p.text
            )
            if (lesson.checkpointAnswerHint.isNotBlank()) {
                Text(
                    text = lesson.checkpointAnswerHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            }
        }
        if (onOpenModule != null && lesson.targetRoute.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            StudioSecondaryButton(
                text = openModuleLabel,
                onClick = { onOpenModule(lesson.targetRoute) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun TopSoftGlassNotificationOverlay(
    banner: TopBannerNotification?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    AnimatedVisibility(
        visible = banner != null,
        enter = slideInVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            initialOffsetY = { -it - 32 }
        ) + fadeIn(tween(200)),
        exit = slideOutVertically(
            animationSpec = tween(180),
            targetOffsetY = { -it - 32 }
        ) + fadeOut(tween(160)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        if (banner != null) {
            val accent = when {
                banner.isError -> p.error
                banner.isProgress -> p.cyan
                else -> p.success
            }
            val toastShape = remember { RoundedCornerShape(18.dp) }
            val glowTransition = rememberInfiniteTransition(label = "notif_glow")
            val borderAlpha = if (banner.isProgress) {
                glowTransition.animateFloat(
                    initialValue = 0.28f,
                    targetValue = 0.68f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(950),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "border_alpha"
                ).value
            } else 0.45f
            val solidElevated = p.elevated.copy(alpha = 1f)
            val solidCard = p.card.copy(alpha = 1f)
            val bgBrush = remember(solidElevated, solidCard, accent, p.isDark) {
                Brush.horizontalGradient(
                    colors = listOf(solidElevated, solidCard)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .shadow(
                        elevation = 14.dp,
                        shape = toastShape,
                        ambientColor = accent.copy(alpha = 0.34f),
                        spotColor = p.neuShadowDark
                    )
                    .clip(toastShape)
                    .background(solidCard, toastShape)
                    .background(bgBrush, toastShape)
                    .border(1.2.dp, accent.copy(alpha = borderAlpha.coerceAtLeast(0.45f)), toastShape)
                    .testTag("top_soft_glass_notification")
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.32f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (banner.isProgress) {
                            CircularProgressIndicator(
                                strokeWidth = 2.2.dp,
                                color = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (banner.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = banner.title,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = banner.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = banner.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .testTag("top_notification_dismiss")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss notification",
                            tint = p.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
