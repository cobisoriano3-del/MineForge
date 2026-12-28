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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Tune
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
import com.example.merger.BundleScenario
import com.example.merger.ConflictAction
import com.example.merger.FileConflictUi
import com.example.merger.IdConflictUi
import com.example.merger.MergerCoordinator
import com.example.merger.MergerUiState
import com.example.merger.PackOptionLayer
import com.example.merger.PlannedFixUi
import com.example.merger.PreflightReportUi
import com.example.merger.SelectedPackItem
import com.example.merger.SmartLayerPreset
import com.example.merger.SmartMergePreset
import com.example.ui.components.FormatUtils
import com.example.ui.theme.AmethystBright
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusAmberContainer
import com.example.ui.theme.StatusCyan
import com.example.ui.theme.StatusCyanContainer
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusEmeraldContainer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MergerPreflightStage(
    state: MergerUiState,
    report: PreflightReportUi,
    onToggleMakeCompatible: (Boolean) -> Unit,
    onTogglePlannedFix: (String) -> Unit,
    onEnableAllFixes: () -> Unit = {},
    onTogglePackOption: (String, PackOptionLayer) -> Unit,
    onApplySmartLayerPreset: (SmartLayerPreset) -> Unit = {},
    onSelectEngineVersion: (List<Int>) -> Unit,
    onSelectScriptResolution: (String) -> Unit,
    onApplyBulkStrategy: (ConflictAction) -> Unit,
    onApplySmartPreset: (SmartMergePreset) -> Unit = {},
    onApplySmartOrder: (List<Int>) -> Unit = {},
    onSetFileResolution: (String, String) -> Unit,
    onSetIdResolution: (String, String) -> Unit,
    onBackStep: () -> Unit,
    onProceedConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fixesExpanded by rememberSaveable { mutableStateOf(true) }
    var technicalNotesExpanded by rememberSaveable { mutableStateOf(false) }

    val activeFiles = remember(report.fileConflicts, state.selectedPacks) {
        report.activeFileConflicts(state.selectedPacks)
    }
    val activeIds = remember(report.idConflicts, state.selectedPacks) {
        report.activeIdConflicts(state.selectedPacks)
    }
    val activeScripts = remember(report.scriptPacks, state.selectedPacks) {
        report.activeScriptPacks(state.selectedPacks)
    }
    val activeChoicesCount = activeFiles.size + activeIds.size
    val allTechnicalNotes = remember(report.warnings, report.scriptWarnings) {
        (report.warnings + report.scriptWarnings).distinct()
    }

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
            // 1. Plain-English Bundle Scenario Hero Card
            item(key = "bundle_scenario_card") {
                val (accentColor, containerColor) = when (report.bundleScenario) {
                    BundleScenario.MOD_PLUS_MOD, BundleScenario.TEXTURE_PLUS_MOD -> StatusEmerald to StatusEmeraldContainer
                    BundleScenario.TEXTURE_PLUS_TEXTURE -> StatusCyan to StatusCyanContainer
                    BundleScenario.MIXED_BUNDLE -> AmethystBright to AmethystContainer
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = containerColor.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = report.bundleScenario.headline,
                                style = MaterialTheme.typography.titleSmall,
                                color = accentColor,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = report.bundleScenario.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // 2. 4-Chip Summary Strip (Updates Live when toggling pack options!)
            item(key = "compat_summary_strip") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SummaryMetricChip(
                        label = "Packs Ready",
                        value = "${report.compatibleCount}/${state.selectedPacks.size}",
                        accent = StatusEmerald,
                        container = StatusEmeraldContainer,
                    )
                    SummaryMetricChip(
                        label = "Auto-Fixes",
                        value = "${if (state.makeCompatibleEnabled) report.plannedFixes.count { it.enabled } else 0}",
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
                        label = "Your Picks",
                        value = "$activeChoicesCount",
                        accent = if (activeChoicesCount > 0) StatusAmber else StatusEmerald,
                        container = if (activeChoicesCount > 0) StatusAmberContainer else StatusEmeraldContainer,
                    )
                }
            }

            // 2b. Mark-II Smart Compatibility Health & Load-Order Advisor
            item(key = "smart_diagnostics_card") {
                val score = report.compatibilityScore.coerceIn(0, 100)
                val (scoreAccent, scoreContainer, scoreVerdict) = when {
                    score >= 85 -> Triple(StatusEmerald, StatusEmeraldContainer, "Rock Solid")
                    score >= 65 -> Triple(StatusCyan, StatusCyanContainer, "Auto-Fix Ready")
                    else -> Triple(StatusAmber, StatusAmberContainer, "Check Details")
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, scoreAccent.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(scoreContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "$score",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = scoreAccent,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Compatibility Score • $scoreVerdict",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Mark-II engine analyzed registries, atlases, scripts & load order offline.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (report.smartInsights.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                report.smartInsights.forEach { insight ->
                                    Text(
                                        text = "• $insight",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        val recOrder = report.recommendedPackOrder
                        if (recOrder != null && recOrder.size == state.selectedPacks.size &&
                            recOrder != state.selectedPacks.indices.toList()
                        ) {
                            Spacer(modifier = Modifier.height(2.dp))
                            OutlinedButton(
                                onClick = { onApplySmartOrder(recOrder) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("merger_apply_smart_order_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoFixHigh,
                                    contentDescription = "Apply recommended pack order",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Apply Smart Load Order")
                            }
                            if (report.recommendedOrderReason.isNotBlank()) {
                                Text(
                                    text = report.recommendedOrderReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 3. Per-Pack Modular Layer Options ("Choose What To Keep From Each Pack")
            if (state.selectedPacks.any { it.detectedOptions.isNotEmpty() }) {
                item(key = "pack_layer_mixer_header") {
                    Column(
                        modifier = Modifier.padding(top = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "What To Keep From Each Pack",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SmartLayerPreset.entries.forEach { preset ->
                                Surface(
                                    onClick = { onApplySmartLayerPreset(preset) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (preset == SmartLayerPreset.SMART_SPLIT) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .border(
                                            width = 1.dp,
                                            color = if (preset == SmartLayerPreset.SMART_SPLIT) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .testTag("smart_layer_preset_${preset.name.lowercase()}"),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                    ) {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (preset == SmartLayerPreset.SMART_SPLIT) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                items(
                    count = state.selectedPacks.size,
                    key = { idx -> "pack_opts_${state.selectedPacks[idx].id}" },
                ) { idx ->
                    val pack = state.selectedPacks[idx]
                    if (pack.detectedOptions.isNotEmpty()) {
                        PackLayerOptionsCard(
                            priorityNumber = idx + 1,
                            pack = pack,
                            onToggleOption = { opt -> onTogglePackOption(pack.id, opt) },
                        )
                    }
                }
            }

            // 4. Hero Card: Make Compatible (Auto-Fix) + Planned Changes Preview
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
                                        "Active — safely links mods, fixes IDs & preserves creative '+' sections."
                                    } else {
                                        "Paused — packs combine without automatic ID or catalog repairs."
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
                            val enabledCount = if (state.makeCompatibleEnabled) report.plannedFixes.count { it.enabled } else 0
                            val allArmed = state.makeCompatibleEnabled && enabledCount == report.plannedFixes.size
                            Spacer(modifier = Modifier.height(10.dp))
                            if (!allArmed) {
                                OutlinedButton(
                                    onClick = onEnableAllFixes,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("merger_enable_all_fixes_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoFixHigh,
                                        contentDescription = "Enable all automatic fixes",
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Enable All Auto-Fixes (${report.plannedFixes.size})")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            }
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
                                    text = "Auto-Fix Preview ($enabledCount/${report.plannedFixes.size} Armed)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (fixesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle auto-fix preview",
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

            // 5. Plain-English Script Choice Card (shown only when kept packs actually use scripts)
            if (activeScripts.isNotEmpty()) {
                item(key = "script_api_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(18.dp),
                            ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = null,
                                    tint = StatusCyan,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Mod Scripts (${activeScripts.size} pack${if (activeScripts.size == 1) "" else "s"})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Scripts add custom powers, leveling, or UI popups. Choose how they load together:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            activeScripts.forEach { sp ->
                                Text(
                                    text = "• ${sp.packName} — ${sp.plainRoleLabel} (${sp.jsFileCount} script file${if (sp.jsFileCount == 1) "" else "s"})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (activeScripts.any { it.scriptRole == "PLAYER_ABILITY_SCRIPT" || it.scriptRole == "OBJECT_ONLY_SCRIPT" }) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Player-only ability scripts and object-only scripts stay safe automatically even if you pick another pack's walking/jumping animations.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusEmerald,
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SelectablePill(
                                    label = "Keep All Mod Scripts Working (Recommended)",
                                    selected = state.scriptResolution == "ISOLATE_BARREL",
                                    onClick = { onSelectScriptResolution("ISOLATE_BARREL") },
                                )
                                activeScripts.forEach { sp ->
                                    val value = "KEEP_PACK:${sp.packIndex}"
                                    SelectablePill(
                                        label = "Only ${sp.packName.take(15)}'s Scripts",
                                        selected = state.scriptResolution == value,
                                        onClick = { onSelectScriptResolution(value) },
                                    )
                                }
                                SelectablePill(
                                    label = "Turn Off Scripts",
                                    selected = state.scriptResolution == "SKIP_SCRIPTS",
                                    onClick = { onSelectScriptResolution("SKIP_SCRIPTS") },
                                )
                            }
                        }
                    }
                }
            }

            // 6. Visual & Audio Conflict Center (Filtered Live by Per-Pack Options)
            if (activeFiles.isNotEmpty() || activeIds.isNotEmpty()) {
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
                                text = "Choose Your Winners (${activeFiles.size} visual/sound • ${activeIds.size} mod IDs)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Picking a sword, block, UI, or sound look changes ONLY that look/sound—mod powers and animations keep working.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SmartMergePreset.entries.forEach { preset ->
                                    SelectablePill(
                                        label = preset.label,
                                        selected = false,
                                        onClick = { onApplySmartPreset(preset) },
                                    )
                                }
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
                    count = activeFiles.size,
                    key = { "fc_${activeFiles[it].conflictId}" },
                ) { idx ->
                    val fc = activeFiles[idx]
                    FileConflictCard(
                        conflict = fc,
                        onSelectResolution = { res -> onSetFileResolution(fc.conflictId, res) },
                    )
                }

                items(
                    count = activeIds.size,
                    key = { "ic_${activeIds[it].conflictId}" },
                ) { idx ->
                    val ic = activeIds[idx]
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
                                    text = "Zero Clashing Files Remaining",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StatusEmerald,
                                )
                                Text(
                                    text = "Everything you kept merges cleanly without overwriting each other.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // 7. Target Minecraft Version selector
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
                                text = "Minecraft Target Version",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Defaults to ${MergerCoordinator.formatEngineVersion(report.highestEngineVersion)} (highest required by your packs & catalogs).",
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
                                    label = MergerCoordinator.formatEngineVersion(ver) + if (isHighest) " (Auto)" else "",
                                    selected = selected,
                                    onClick = { onSelectEngineVersion(ver) },
                                )
                            }
                        }
                    }
                }
            }

            // 8. Collapsed-by-default Technical Notes & Advisories Drawer
            if (allTechnicalNotes.isNotEmpty()) {
                item(key = "warnings_card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { technicalNotesExpanded = !technicalNotesExpanded }
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = StatusAmber,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Technical Notes (${allTechnicalNotes.size}) • Optional",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (technicalNotesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle technical notes",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            AnimatedVisibility(visible = technicalNotesExpanded) {
                                Column(
                                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    allTechnicalNotes.take(12).forEach { w ->
                                        Text(
                                            text = "• $w",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PackLayerOptionsCard(
    priorityNumber: Int,
    pack: SelectedPackItem,
    onToggleOption: (PackOptionLayer) -> Unit,
) {
    val kept = if (pack.keptOptions.isNotEmpty()) pack.keptOptions else pack.detectedOptions.toSet()
    val removed = pack.detectedOptions.filter { it !in kept }
    val keptFileTotal = pack.detectedOptions.filter { it in kept }.sumOf { pack.layerCounts[it] ?: 0 }
    val removedFileTotal = removed.sumOf { pack.layerCounts[it] ?: 0 }
    val hasCounts = pack.layerCounts.isNotEmpty()
    val statusText = if (removed.isEmpty()) {
        if (hasCounts && keptFileTotal > 0) {
            "Keeping all $keptFileTotal detected files • Tap any chip to filter it out"
        } else {
            "Keeping all detected layers • Tap any chip to filter it out"
        }
    } else if (hasCounts) {
        "Keeping $keptFileTotal files • Removing $removedFileTotal (${removed.joinToString { it.label }})"
    } else {
        "Keeping: ${pack.detectedOptions.filter { it in kept }.joinToString(" + ") { it.label }} (Removing: ${removed.joinToString { it.label }})"
    }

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
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "#$priorityNumber",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                pack.detectedRole?.let { role ->
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = role,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (removed.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else StatusCyan,
            )

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pack.detectedOptions.forEach { opt ->
                    val isKept = opt in kept
                    val accent = when (opt) {
                        PackOptionLayer.WORLD_TEXTURES, PackOptionLayer.MOD_OBJECTS -> StatusEmerald
                        PackOptionLayer.TEXTURES, PackOptionLayer.SOUNDS, PackOptionLayer.PLAYER_ABILITY_SCRIPT -> StatusCyan
                        PackOptionLayer.ANIMATIONS, PackOptionLayer.USER_TEXTURE_INTERFACE -> AmethystBright
                        PackOptionLayer.SCRIPT -> StatusAmber
                    }
                    Surface(
                        onClick = { onToggleOption(opt) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isKept) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier
                            .height(48.dp)
                            .border(
                                width = 1.dp,
                                color = if (isKept) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isKept) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            val count = pack.layerCounts[opt]
                            Text(
                                text = if (count != null && count > 0) "${opt.label} · $count" else opt.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isKept) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (isKept) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (PackOptionLayer.MOD_OBJECTS in kept) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Custom mod items stay complete with their own textures, models, animations, sounds & object-only scripts.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusEmerald,
                )
            }
            if (PackOptionLayer.PLAYER_ABILITY_SCRIPT in kept) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Player Ability Movements (Script) affects only players — not mobs around them.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusCyan,
                )
            }
            if (PackOptionLayer.SCRIPT in pack.detectedOptions && PackOptionLayer.SCRIPT !in kept && PackOptionLayer.MOD_OBJECTS in kept) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Heads up: Script is off — custom items that rely on gameplay scripts may become cosmetic.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusAmber,
                )
            }
            if (PackOptionLayer.MOD_OBJECTS in pack.detectedOptions && PackOptionLayer.MOD_OBJECTS !in kept &&
                (PackOptionLayer.SCRIPT in kept || PackOptionLayer.PLAYER_ABILITY_SCRIPT in kept)
            ) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Heads up: Mod Objects is off — kept scripts may reference removed custom items or entities.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusAmber,
                )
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
    val badgeLabel = when {
        conflict.isPlayerMovementConflict -> "PLAYER MOVEMENT"
        conflict.isSoundConflict -> "SOUND PICK"
        conflict.category == "ui" -> "UI MENU"
        conflict.category == "texture" -> "TEXTURE LOOK"
        else -> conflict.category.uppercase()
    }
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
                    color = when {
                        conflict.isPlayerMovementConflict -> StatusEmeraldContainer
                        conflict.isSoundConflict -> AmethystContainer
                        else -> StatusCyanContainer
                    },
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            conflict.isPlayerMovementConflict -> StatusEmerald
                            conflict.isSoundConflict -> AmethystBright
                            else -> StatusCyan
                        },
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
            if (conflict.isPlayerMovementConflict) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Winner controls walking, jumping & idle — other mods' custom skill/ability animations stay preserved automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Side-by-side Option 1 vs Option 2 selector cards
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                conflict.candidates.forEachIndexed { candIdx, cand ->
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
                                .height(58.dp)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap,
                                    contentDescription = cand.packName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.background),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            } else if (conflict.isSoundConflict) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else AmethystBright,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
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
                                    text = "Option ${candIdx + 1}: ${cand.packName.take(16)}",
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

            if (conflict.category != "sound_key") {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SelectablePill(
                        label = "Keep Both",
                        selected = conflict.resolution == "KEEP_ALL_RENAMED",
                        onClick = { onSelectResolution("KEEP_ALL_RENAMED") },
                    )
                    SelectablePill(
                        label = "Skip",
                        selected = conflict.resolution == "SKIP",
                        onClick = { onSelectResolution("SKIP") },
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
                SelectablePill(
                    label = "Mute / Skip Sound",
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
                    text = "Shared ${conflict.kind.replaceFirstChar { it.uppercase() }} ID: ${conflict.identifier}",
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
                    label = "Keep Both Safely (Auto-Rename)",
                    selected = conflict.resolution == "AUTO_PREFIX",
                    onClick = { onSelectResolution("AUTO_PREFIX") },
                )
                conflict.candidates.forEachIndexed { candIdx, cand ->
                    val key = "PACK:${cand.packIndex}"
                    SelectablePill(
                        label = "Option ${candIdx + 1}: ${cand.packName.take(15)}",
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
