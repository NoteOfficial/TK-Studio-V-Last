package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BuildBoundaryKind
import com.example.data.BuildDiagnosticsReport
import com.example.data.tr
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme

@Composable
fun BuildDiagnosticsCard(
    report: BuildDiagnosticsReport,
    modifier: Modifier = Modifier,
    testTagName: String = "build_diagnostics_card"
) {
    val p = StudioTheme.palette
    var showEngineLedger by remember { mutableStateOf(false) }

    val accent = when (report.boundaryKind) {
        BuildBoundaryKind.ON_DEVICE_READY -> p.success
        BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED -> p.warning
        BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG -> p.error
    }

    NeuSurfaceCard(
        cornerRadius = 20.dp,
        accent = accent,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTagName)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = when (report.boundaryKind) {
                        BuildBoundaryKind.ON_DEVICE_READY -> Icons.Rounded.VerifiedUser
                        BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED -> Icons.Rounded.CloudUpload
                        BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG -> Icons.Rounded.ErrorOutline
                    },
                    contentDescription = report.boundaryKind.label,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = tr("Build Diagnostics & Capability Indicator"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = p.text
                )
            }
            StatusPill(
                text = report.boundaryKind.label,
                color = accent
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = tr(report.headline),
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary
        )

        if (report.items.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                report.items.take(5).forEach { item ->
                    val itemColor = when {
                        item.isBlocking && item.boundary == BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG -> p.error
                        item.boundary == BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED -> p.warning
                        else -> p.cyan
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.background.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
                            .border(1.dp, itemColor.copy(alpha = 0.36f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr(item.title),
                                style = MaterialTheme.typography.labelLarge,
                                color = itemColor,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = item.location,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = p.cyan
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${tr("Cause:")} ${item.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.text
                        )
                        Text(
                            text = "${tr("Fix:")} ${tr(item.solution)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tr("${report.verifiedEngines.count { it.available }}/${report.verifiedEngines.size} verified build engines ready"),
                style = MaterialTheme.typography.labelSmall,
                color = p.success
            )
            SoftChip(
                label = if (showEngineLedger) "Hide Engine Ledger" else "Engine Ledger",
                selected = showEngineLedger,
                onClick = { showEngineLedger = !showEngineLedger }
            )
        }

        if (showEngineLedger) {
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                report.verifiedEngines.forEach { eng ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (eng.available) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (eng.available) p.success else p.warning,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr(eng.name), style = MaterialTheme.typography.labelMedium, color = p.text)
                            Text(tr(eng.detail), style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                    }
                }
            }
        }
    }
}
