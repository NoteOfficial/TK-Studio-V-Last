package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ProjectTemplateScaffolder
import com.example.data.tr
import com.example.model.ProjectCreationOptions
import com.example.model.ProjectType
import com.example.ui.components.SoftChip
import com.example.ui.components.StudioDialog
import com.example.ui.theme.StudioTheme

private val accentPresets = listOf(
    "Cyber Blue" to "#4169FF",
    "Emerald" to "#10B981",
    "Amber" to "#F59E0B",
    "Violet" to "#8B5CF6",
    "Crimson" to "#EF4444",
    "Teal" to "#14B8A6"
)

@Composable
fun NewProjectDialog(
    initialType: ProjectType,
    onDismiss: () -> Unit,
    onCreate: (String, ProjectType, String) -> Unit,
    onCreateWithOptions: ((String, ProjectType, String, ProjectCreationOptions) -> Unit)? = null
) {
    val p = StudioTheme.palette
    var name by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(initialType) }
    fun defaultPkgFor(projectName: String, type: ProjectType): String {
        val rawSlug = projectName.ifBlank { type.label }
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { "app" }
            .let { if (it.first().isDigit()) "app$it" else it }
        return "com.tkofficial.$rawSlug"
    }
    var customPackageEdited by remember { mutableStateOf(false) }
    var packageId by remember { mutableStateOf(defaultPkgFor("", initialType)) }
    var showAdvanced by remember { mutableStateOf(false) }
    var minSdk by remember { mutableIntStateOf(24) }
    var targetSdk by remember { mutableIntStateOf(35) }
    var useKotlinDsl by remember { mutableStateOf(true) }
    var accentHex by remember { mutableStateOf("#4169FF") }
    var includeCiWorkflow by remember { mutableStateOf(true) }
    var includeUnitTests by remember { mutableStateOf(true) }

    val isNativeAndroid = selectedType == ProjectType.ANDROID_KOTLIN || selectedType == ProjectType.JAVA_ANDROID
    val showPackageId = isNativeAndroid || selectedType == ProjectType.WEB_TO_APK || selectedType == ProjectType.NEXT_JS
    val options = remember(minSdk, targetSdk, useKotlinDsl, accentHex, includeCiWorkflow, includeUnitTests) {
        ProjectCreationOptions(
            minSdk = minSdk,
            targetSdk = targetSdk,
            useKotlinDsl = useKotlinDsl,
            accentHex = accentHex,
            includeCiWorkflow = includeCiWorkflow,
            includeUnitTests = includeUnitTests
        )
    }
    val fileEstimate = remember(selectedType, options) {
        ProjectTemplateScaffolder.expectedFileCountEstimate(selectedType, options)
    }

    StudioDialog(
        title = "Create Workspace Project",
        onDismiss = onDismiss,
        confirmText = "Create",
        onConfirm = {
            val resolvedName = name.ifBlank { "TK ${selectedType.label}" }
            val resolvedPkg = packageId.trim().ifBlank { defaultPkgFor(resolvedName, selectedType) }
            if (onCreateWithOptions != null) {
                onCreateWithOptions(resolvedName, selectedType, resolvedPkg, options)
            } else {
                onCreate(resolvedName, selectedType, resolvedPkg)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState())
        ) {
        OutlinedTextField(
            value = name,
            onValueChange = { next ->
                name = next
                if (!customPackageEdited) {
                    packageId = defaultPkgFor(next, selectedType)
                }
            },
            label = { Text(tr("Project Name")) },
            placeholder = { Text("My Android App") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_project_name_input")
        )
        Spacer(Modifier.height(10.dp))
        Text(tr("Project Template"), style = MaterialTheme.typography.labelLarge, color = p.text)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ProjectType.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { t ->
                        SoftChip(
                            label = t.label,
                            selected = selectedType == t,
                            onClick = {
                                selectedType = t
                                if (!customPackageEdited) {
                                    packageId = defaultPkgFor(name, t)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("new_project_type_${t.name.lowercase()}")
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        // Honest Build Mode Banner
        val badgeColor = if (isNativeAndroid) p.warning else p.success
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(badgeColor.copy(alpha = 0.12f))
                .border(1.dp, badgeColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isNativeAndroid) Icons.Rounded.CloudUpload else Icons.Rounded.OfflineBolt,
                contentDescription = if (isNativeAndroid) "Cloud CI Build" else "Offline Build",
                tint = badgeColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr(
                        if (isNativeAndroid) "Real Gradle Project • Builds APK + AAB via GitHub CI"
                        else "Builds Real Signed APK/AAB Offline on Device"
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor
                )
                Text(
                    text = tr(
                        if (isNativeAndroid) "Auto-sets up Gradle, res/, Local Git & GitHub CI (~$fileEstimate files)"
                        else "Auto-generates ~$fileEstimate structured IDE files"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
            }
        }

        if (showPackageId) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = packageId,
                onValueChange = {
                    customPackageEdited = true
                    packageId = it
                },
                label = { Text(tr("Package ID")) },
                placeholder = { Text("com.example.myapp") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("new_project_package_input")
            )
        }

        Spacer(Modifier.height(10.dp))
        // Expandable Advanced IDE Setup
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(12.dp))
                .background(p.elevated)
                .clickable { showAdvanced = !showAdvanced }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("new_project_advanced_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                tr("Advanced IDE Setup (SDK, DSL, Theme, CI)"),
                style = MaterialTheme.typography.labelMedium,
                color = p.text,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = tr("Toggle advanced options"),
                tint = p.textSecondary
            )
        }

        AnimatedVisibility(visible = showAdvanced) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isNativeAndroid) {
                    Text(tr("Gradle Build DSL"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SoftChip(
                            label = "Kotlin DSL (.kts)",
                            selected = useKotlinDsl,
                            onClick = { useKotlinDsl = true },
                            modifier = Modifier.weight(1f).testTag("new_project_dsl_kts")
                        )
                        SoftChip(
                            label = "Groovy (.gradle)",
                            selected = !useKotlinDsl,
                            onClick = { useKotlinDsl = false },
                            modifier = Modifier.weight(1f).testTag("new_project_dsl_groovy")
                        )
                    }
                }

                if (isNativeAndroid || selectedType == ProjectType.WEB_TO_APK) {
                    Text(tr("Minimum SDK"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(24, 26, 28).forEach { sdk ->
                            SoftChip(
                                label = "API $sdk",
                                selected = minSdk == sdk,
                                onClick = { minSdk = sdk },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(tr("Target SDK"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(35, 36).forEach { sdk ->
                            SoftChip(
                                label = "API $sdk",
                                selected = targetSdk == sdk,
                                onClick = { targetSdk = sdk },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Text(tr("Brand Accent Color"), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    accentPresets.forEach { (label, hex) ->
                        val swatchColor = remember(hex) { Color(android.graphics.Color.parseColor(hex)) }
                        val selected = accentHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) p.text else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable { accentHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = label,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                if (selectedType != ProjectType.PYTHON && selectedType != ProjectType.BLANK) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(tr("Include GitHub CI Workflow"), style = MaterialTheme.typography.bodySmall, color = p.text)
                        Switch(checked = includeCiWorkflow, onCheckedChange = { includeCiWorkflow = it })
                    }
                }
                if (isNativeAndroid) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(tr("Include JUnit Unit Tests"), style = MaterialTheme.typography.bodySmall, color = p.text)
                        Switch(checked = includeUnitTests, onCheckedChange = { includeUnitTests = it })
                    }
                }
            }
        }
        }
    }
}
