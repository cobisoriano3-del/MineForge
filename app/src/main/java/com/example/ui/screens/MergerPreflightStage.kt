package com.example.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.merger.ConflictAction
import com.example.merger.FileConflictUi
import com.example.merger.IdConflictUi
import com.example.merger.MergerCoordinator
import com.example.merger.MergerUiState
import com.example.merger.PlannedFixUi
import com.example.merger.PreflightReportUi
import com.example.ui.components.FormatUtils
import com.example.ui.theme.AmethystBright
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusAmberContainer
import com.example.ui.theme.StatusCyan
import com.example.ui.theme.StatusCyanContainer
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusEmeraldContainer
import com.example.ui.theme.StatusRose
import com.example.ui.theme.StatusRoseContainer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MergerPreflightStage(
    state: MergerUiState,
    report: PreflightReportUi,
    onToggleMakeCompatible: (Boolean) -> Unit,
    onTogglePlannedFix: (String) -> Unit,
    onSelectEngineVersion: (List<Int>) -> Unit,
    onSelectScriptResolution: (String) -> Unit,
    onApplyBulkStrategy: (ConflictAction) -> Unit,
    onSetFileResolution: (String, String) -> Unit,
    onSetIdResolution: (String, String) -> Unit,
    onBackStep: () -> Unit,
    onProceedConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fixesExpanded by rememberSaveable { mutableStateOf(true) }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 4-Chip Compatibility Summary Strip
            item(key = "compat_summary_strip") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SummaryMetricChip(
                        label = "Compatible",
                        value = "${report.compatibleCount}/${state.selectedPacks.size}",
                        accent = StatusEmerald,
                        container = StatusEmeraldContainer,
                    )
                    SummaryMetricChip(
                        label = "Auto-Fix",
                        value = "${report.plannedFixes.count { it.enabled }}",
                        accent = AmethystBright,
                        container = AmethystContainer,
                    )
                    SummaryMetricChip(
                        label = "Deduped",
                        value = "${report.autoDedupedCount}",
                        accent = StatusCyan,
                        container = StatusCyanContainer,
                    )
                    SummaryMetricChip(
                        label = "Choices",
                        value = "${report.needsChoiceCount}",
                        accent = if (report.needsChoiceCount > 0) StatusAmber else StatusEmerald,
                        container = if (report.needsChoiceCount > 0) StatusAmberContainer else StatusEmeraldContainer,
                    )
                }
            }

            // 2. Hero Card: Make Compatible (Auto-Fix) + Planned Changes Audit Log
            item(key = "make_compatible_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            color = if (state.makeCompatibleEnabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(20.dp),
                        ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(AmethystContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoFixHigh,
                                    contentDescription = null,
                                    tint = AmethystBright,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Make Compatible (Auto-Fix)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (state.makeCompatibleEnabled) {
                                        "Active — repairs manifests, IDs, player.json, paths & script barrel."
                                    } else {
                                        "Paused — packs will merge with minimal manifest links only."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = state.makeCompatibleEnabled,
                                onCheckedChange = onToggleMakeCompatible,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("merger_make_compatible_switch"),
                            )
                        }

                        if (report.plannedFixes.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable { fixesExpanded = !fixesExpanded }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Planned Compatibility Changes (${report.plannedFixes.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (fixesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle planned changes",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            AnimatedVisibility(visible = fixesExpanded) {
                                Column(
                                    modifier = Modifier.padding(top = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    report.plannedFixes.forEach { fix ->
                                        PlannedFixRow(
                                            fix = fix,
                                            masterEnabled = state.makeCompatibleEnabled,
                                            onToggle = { onTogglePlannedFix(fix.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Target Bedrock min_engine_version selector
            item(key = "engine_version_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Target Bedrock Engine Version",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Defaults to ${MergerCoordinator.formatEngineVersion(report.highestEngineVersion)} (highest required across selected packs).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.availableEngineTargets.forEach { ver ->
                                val selected = ver == state.targetEngineVersion
                                val isHighest = ver == report.highestEngineVersion
                                SelectablePill(
                                    label = MergerCoordinator.formatEngineVersion(ver) + if (isHighest) " (Max)" else "",
                                    selected = selected,
                                    onClick = { onSelectEngineVersion(ver) },
                                )
                            }
                        }
                    }
                }
            }

            // 4. Script API Compatibility & Barrel card (if any pack uses scripts)
            if (report.scriptPacks.isNotEmpty()) {
                item(key = "script_api_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (report.hasMajorScriptMismatch) {
                                    StatusRose.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(18.dp),
                            ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = null,
                                    tint = if (report.hasMajorScriptMismatch) StatusRose else StatusCyan,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Script API (${report.scriptPacks.size} pack${if (report.scriptPacks.size == 1) "" else "s"})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            report.scriptPacks.forEach { sp ->
                                Text(
                                    text = "• ${sp.packName}: ${sp.jsFileCount} file(s) ${if (sp.dependencies.isNotEmpty()) "→ ${sp.dependencies.joinToString()}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (report.scriptWarnings.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                report.scriptWarnings.forEach { warn ->
                                    Text(
                                        text = "⚠ $warn",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (report.hasMajorScriptMismatch) StatusRose else StatusAmber,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SelectablePill(
                                    label = "Isolate & Unified Barrel",
                                    selected = state.scriptResolution == "ISOLATE_BARREL",
                                    onClick = { onSelectScriptResolution("ISOLATE_BARREL") },
                                )
                                report.scriptPacks.forEach { sp ->
                                    val value = "KEEP_PACK:${sp.packIndex}"
                                    SelectablePill(
                                        label = "Only ${sp.packName.take(16)}",
                                        selected = state.scriptResolution == value,
                                        onClick = { onSelectScriptResolution(value) },
                                    )
                                }
                                SelectablePill(
                                    label = "Skip Scripts",
                                    selected = state.scriptResolution == "SKIP_SCRIPTS",
                                    onClick = { onSelectScriptResolution("SKIP_SCRIPTS") },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Conflict Center Bulk Strategy Bar + File / Texture & ID Conflicts
            if (report.fileConflicts.isNotEmpty() || report.idConflicts.isNotEmpty()) {
                item(key = "conflict_center_header") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "Conflict Center (${report.fileConflicts.size} files • ${report.idConflicts.size} IDs)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Apply a bulk strategy or pick a winner per conflict below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ConflictAction.entries.forEach { action ->
                                    SelectablePill(
                                        label = action.label,
                                        selected = false,
                                        onClick = { onApplyBulkStrategy(action) },
                                    )
                                }
                            }
                        }
                    }
                }

                items(
                    count = report.fileConflicts.size,
                    key = { "fc_${report.fileConflicts[it].conflictId}" },
                ) { idx ->
                    val fc = report.fileConflicts[idx]
                    FileConflictCard(
                        conflict = fc,
                        onSelectResolution = { res -> onSetFileResolution(fc.conflictId, res) },
                    )
                }

                items(
                    count = report.idConflicts.size,
                    key = { "ic_${report.idConflicts[it].conflictId}" },
                ) { idx ->
                    val ic = report.idConflicts[idx]
                    IdConflictCard(
                        conflict = ic,
                        onSelectResolution = { res -> onSetIdResolution(ic.conflictId, res) },
                    )
                }
            } else {
                item(key = "zero_conflicts_banner") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = StatusEmeraldContainer.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, StatusEmerald.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = StatusEmerald,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Zero Clashing Files or IDs",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StatusEmerald,
                                )
                                Text(
                                    text = "Every overlapping asset was cleanly merged or auto-deduplicated.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // 6. Advisory Warnings Card
            if (report.warnings.isNotEmpty()) {
                item(key = "warnings_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = StatusAmberContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, StatusAmber.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = StatusAmber,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Pre-Flight Advisories (${report.warnings.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StatusAmber,
                                )
                            }
                            report.warnings.take(10).forEach { w ->
                                Text(
                                    text = "• $w",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Wizard Action Bar
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onBackStep,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("merger_back_to_select_button"),
            ) {
                Text("Edit Packs")
            }
            Button(
                onClick = onProceedConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("merger_proceed_confirm_button"),
            ) {
                Text("Review & Name Output")
            }
        }
    }
}

@Composable
private fun SummaryMetricChip(
    label: String,
    value: String,
    accent: Color,
    container: Color,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        modifier = Modifier.border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun PlannedFixRow(
    fix: PlannedFixUi,
    masterEnabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = fix.category.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${fix.affectedCount} item${if (fix.affectedCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = fix.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = fix.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = masterEnabled && fix.enabled,
            enabled = masterEnabled,
            onCheckedChange = { onToggle() },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileConflictCard(
    conflict: FileConflictUi,
    onSelectResolution: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StatusCyanContainer,
                ) {
                    Text(
                        text = "${conflict.scope} • ${conflict.category.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = conflict.relativePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Side-by-side candidate preview row
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                conflict.candidates.forEach { cand ->
                    val resKey = "PACK:${cand.packIndex}"
                    val selected = conflict.resolution == resKey
                    val previewBitmap = rememberDataUriBitmap(cand.previewDataUri)

                    Surface(
                        onClick = { onSelectResolution(resKey) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.border(
                            width = 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(14.dp),
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .height(56.dp)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap,
                                    contentDescription = cand.packName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.background),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            } else if (conflict.category == "texture") {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Column {
                                Text(
                                    text = cand.packName.take(18),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                )
                                Text(
                                    text = FormatUtils.formatBytes(cand.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectablePill(
                    label = "Keep All Renamed",
                    selected = conflict.resolution == "KEEP_ALL_RENAMED",
                    onClick = { onSelectResolution("KEEP_ALL_RENAMED") },
                )
                SelectablePill(
                    label = "Skip",
                    selected = conflict.resolution == "SKIP",
                    onClick = { onSelectResolution("SKIP") },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdConflictCard(
    conflict: IdConflictUi,
    onSelectResolution: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = StatusAmber,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${conflict.kind.uppercase()} ID: ${conflict.identifier}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectablePill(
                    label = "Auto-Prefix All (Safe)",
                    selected = conflict.resolution == "AUTO_PREFIX",
                    onClick = { onSelectResolution("AUTO_PREFIX") },
                )
                conflict.candidates.forEach { cand ->
                    val key = "PACK:${cand.packIndex}"
                    SelectablePill(
                        label = "${cand.packName.take(15)} Wins",
                        selected = conflict.resolution == key,
                        onClick = { onSelectResolution(key) },
                    )
                }
            }
        }
    }
}

@Composable
fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = modifier
            .height(48.dp)
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp),
            ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
fun rememberDataUriBitmap(dataUri: String?): ImageBitmap? {
    return remember(dataUri) {
        if (dataUri.isNullOrBlank() || !dataUri.contains(",")) {
            null
        } else {
            runCatching {
                val b64 = dataUri.substringAfter(',')
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
}
