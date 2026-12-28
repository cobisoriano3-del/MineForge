package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.merger.ConflictAction
import com.example.merger.SmartLayerPreset
import com.example.merger.SmartMergePreset
import com.example.merger.MergeReportUi
import com.example.merger.MergerCoordinator
import com.example.merger.MergerStage
import com.example.merger.MergerUiState
import com.example.merger.PackOptionLayer
import com.example.merger.SelectedPackItem
import com.example.model.DownloadedFile
import com.example.ui.components.FormatUtils
import com.example.ui.theme.AmethystBright
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusAmberContainer
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusEmeraldContainer
import com.example.ui.theme.StatusRose
import com.example.ui.theme.StatusRoseContainer

@Composable
fun MergerScreen(
    state: MergerUiState,
    savedDownloads: List<DownloadedFile>,
    folderDisplayName: String?,
    onExitToHome: () -> Unit,
    onPickFromStorage: () -> Unit,
    onShowDownloadsPicker: (Boolean) -> Unit,
    onAddSavedDownloads: (List<DownloadedFile>) -> Unit,
    onRemovePack: (String) -> Unit,
    onMovePack: (String, Int) -> Unit,
    onStartScan: () -> Unit,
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
    onOutputFileNameChange: (String) -> Unit,
    onConfirmAndMerge: () -> Unit,
    onOpenMinecraft: (MergeReportUi) -> Unit,
    onViewInDownloads: () -> Unit,
    onStartNewMerge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Full-Screen Header with prominent Top-Left Back Arrow exiting straight to Home Browser
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onExitToHome,
                        modifier = Modifier.testTag("merger_exit_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AmethystContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = AmethystBright,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.merger_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = "Offline Multi-Pack Engine • Step ${state.stage.stepNumber} of 4",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                MergerStepPillStrip(currentStage = state.stage)
            }
        }

        // Error Banner (non-blocking)
        if (!state.errorMessage.isNullOrBlank()) {
            Surface(
                color = StatusRoseContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .border(1.dp, StatusRose.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = StatusRose,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Stage Body
        AnimatedContent(
            targetState = state.stage,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            label = "merger_stage_content",
        ) { stage ->
            when (stage) {
                MergerStage.SELECT -> SelectPacksStage(
                    state = state,
                    onPickFromStorage = onPickFromStorage,
                    onOpenDownloadsPicker = { onShowDownloadsPicker(true) },
                    onRemovePack = onRemovePack,
                    onMovePack = onMovePack,
                    onStartScan = onStartScan,
                )

                MergerStage.PREFLIGHT_WIZARD -> {
                    val report = state.preflightReport
                    if (report != null) {
                        MergerPreflightStage(
                            state = state,
                            report = report,
                            onToggleMakeCompatible = onToggleMakeCompatible,
                            onTogglePlannedFix = onTogglePlannedFix,
                            onEnableAllFixes = onEnableAllFixes,
                            onTogglePackOption = onTogglePackOption,
                            onApplySmartLayerPreset = onApplySmartLayerPreset,
                            onSelectEngineVersion = onSelectEngineVersion,
                            onSelectScriptResolution = onSelectScriptResolution,
                            onApplyBulkStrategy = onApplyBulkStrategy,
                            onApplySmartPreset = onApplySmartPreset,
                            onApplySmartOrder = onApplySmartOrder,
                            onSetFileResolution = onSetFileResolution,
                            onSetIdResolution = onSetIdResolution,
                            onBackStep = onBackStep,
                            onProceedConfirm = onProceedConfirm,
                        )
                    }
                }

                MergerStage.CONFIRM_NAME -> ConfirmOutputStage(
                    state = state,
                    folderDisplayName = folderDisplayName,
                    onOutputFileNameChange = onOutputFileNameChange,
                    onBackStep = onBackStep,
                    onConfirmMerge = onConfirmAndMerge,
                )

                MergerStage.REPORT -> MergeReportStage(
                    state = state,
                    onOpenMinecraft = onOpenMinecraft,
                    onViewInDownloads = onViewInDownloads,
                    onStartNewMerge = onStartNewMerge,
                )
            }
        }
    }

    if (state.showSavedDownloadsPicker) {
        SavedDownloadsMultiPickerDialog(
            savedFiles = savedDownloads,
            alreadySelectedUris = state.selectedPacks.map { it.uri.toString() }.toSet(),
            onDismiss = { onShowDownloadsPicker(false) },
            onConfirmAdd = onAddSavedDownloads,
        )
    }
}

@Composable
private fun MergerStepPillStrip(currentStage: MergerStage) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MergerStage.entries.forEach { stage ->
            val reached = stage.stepNumber <= currentStage.stepNumber
            val active = stage == currentStage
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            active -> MaterialTheme.colorScheme.primaryContainer
                            reached -> MaterialTheme.colorScheme.surfaceContainerHigh
                            else -> MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                    )
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(
                            if (reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${stage.stepNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (reached) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stage.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SelectPacksStage(
    state: MergerUiState,
    onPickFromStorage: () -> Unit,
    onOpenDownloadsPicker: () -> Unit,
    onRemovePack: (String) -> Unit,
    onMovePack: (String, Int) -> Unit,
    onStartScan: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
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
            // Dual Source Cards
            item(key = "source_buttons") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SourcePickerTile(
                        title = "Phone Storage",
                        subtitle = "Multi-select .mcaddon, .mcpack, .zip",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onPickFromStorage,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("merger_pick_storage_button"),
                    )
                    SourcePickerTile(
                        title = "Saved Downloads",
                        subtitle = "Pick packs from MCForge vault",
                        icon = Icons.Rounded.Inventory2,
                        onClick = onOpenDownloadsPicker,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("merger_pick_downloads_button"),
                    )
                }
            }

            // Combined Size & Memory Meter
            if (state.selectedPacks.isNotEmpty()) {
                item(key = "memory_meter") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (state.exceedsMemoryAdvisory) StatusAmberContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (state.exceedsMemoryAdvisory) StatusAmber.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(16.dp),
                            ),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${state.selectedPacks.size} pack(s) queued • Priority #1 wins defaults",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = FormatUtils.formatBytes(state.totalSelectedCompressedBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            if (state.exceedsMemoryAdvisory) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Large pack bundle (~${FormatUtils.formatBytes(state.estimatedUncompressedBytes)} unpacked > 80 MB). Streaming mode will process carefully to guard WebView RAM.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusAmber,
                                )
                            }
                        }
                    }
                }
            }

            if (state.selectedPacks.isEmpty()) {
                item(key = "empty_pack_selection") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(36.dp),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Select 2 to N Packs to Merge",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Everything runs 100% offline. We inspect manifests, IDs, textures, player.json, and Script APIs first before writing anything.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(
                    items = state.selectedPacks,
                    key = { it.id },
                ) { pack ->
                    val idx = state.selectedPacks.indexOf(pack)
                    SelectedPackCard(
                        pack = pack,
                        priorityNumber = idx + 1,
                        canMoveUp = idx > 0,
                        canMoveDown = idx < state.selectedPacks.lastIndex,
                        onMoveUp = { onMovePack(pack.id, -1) },
                        onMoveDown = { onMovePack(pack.id, 1) },
                        onRemove = { onRemovePack(pack.id) },
                    )
                }
            }
        }

        // Scanning progress indicator + Primary Scan CTA
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (state.isScanning) {
                val animPct by animateFloatAsState(
                    targetValue = (state.progressPercent.coerceIn(0, 100)) / 100f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "scan_progress",
                )
                Text(
                    text = state.progressMessage.ifBlank { "Running read-only Pre-Flight scan..." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { animPct.coerceAtLeast(0.05f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(99.dp)),
                )
            } else {
                Button(
                    onClick = onStartScan,
                    enabled = state.canStartScan,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("merger_start_scan_button"),
                ) {
                    Text(
                        text = if (state.selectedPacks.size < 2) {
                            "Select at least 2 packs to scan"
                        } else {
                            "Run Pre-Flight Scan (${state.selectedPacks.size} packs)"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcePickerTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AmethystContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = AmethystBright,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun SelectedPackCard(
    pack: SelectedPackItem,
    priorityNumber: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val iconBmp = rememberDataUriBitmap(pack.iconDataUri)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AmethystContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (iconBmp != null) {
                    Image(
                        bitmap = iconBmp,
                        contentDescription = pack.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = pack.packType.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = AmethystBright,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "#$priorityNumber",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = pack.detectedRole ?: pack.extension.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = FormatUtils.formatBytes(pack.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = "Move pack higher priority",
                    tint = if (canMoveUp) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                )
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = "Move pack lower priority",
                    tint = if (canMoveDown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove pack",
                    tint = StatusRose,
                )
            }
        }
    }
}

@Composable
private fun ConfirmOutputStage(
    state: MergerUiState,
    folderDisplayName: String?,
    onOutputFileNameChange: (String) -> Unit,
    onBackStep: () -> Unit,
    onConfirmMerge: () -> Unit,
) {
    val report = state.preflightReport
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "name_prompt_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Name Your Merged Addon",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Auto-generated from your packs — edit freely before saving to ${folderDisplayName ?: "Downloads"} / Addons.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = state.outputFileName,
                            onValueChange = onOutputFileNameChange,
                            singleLine = true,
                            label = { Text("Output filename (.mcaddon)") },
                            suffix = { Text(".mcaddon") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("merger_output_name_input"),
                        )
                    }
                }
            }

            if (report != null) {
                item(key = "confirm_summary_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Confirm Merge Blueprint",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "• Packs: ${state.selectedPacks.joinToString(" + ") { it.name }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val activeFileCount = report.activeFileConflicts(state.selectedPacks).size
                            val activeIdCount = report.activeIdConflicts(state.selectedPacks).size
                            Text(
                                text = "• Mode: ${report.bundleScenario.headline}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            Text(
                                text = "• Target game version: ${MergerCoordinator.formatEngineVersion(state.targetEngineVersion)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "• Make Compatible: ${if (state.makeCompatibleEnabled) "ON (${report.plannedFixes.count { it.enabled }} active fixes)" else "OFF"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            Text(
                                text = "• Resolved choices: $activeFileCount visual/sound/file(s), $activeIdCount mod ID(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            state.selectedPacks.forEachIndexed { idx, p ->
                                if (p.detectedOptions.isNotEmpty()) {
                                    val kept = if (p.keptOptions.isNotEmpty()) p.keptOptions else p.detectedOptions.toSet()
                                    val keptText = p.detectedOptions.filter { it in kept }.joinToString { it.label }
                                    Text(
                                        text = "• #${idx + 1} ${p.name.take(20)}: Keeping $keptText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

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
                modifier = Modifier.height(48.dp),
            ) {
                Text("Back Step")
            }
            Button(
                onClick = onConfirmMerge,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("merger_confirm_merge_button"),
            ) {
                Text("Build Merged .mcaddon")
            }
        }
    }
}

@Composable
private fun MergeReportStage(
    state: MergerUiState,
    onOpenMinecraft: (MergeReportUi) -> Unit,
    onViewInDownloads: () -> Unit,
    onStartNewMerge: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.isMerging) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                val animPct by animateFloatAsState(
                    targetValue = (state.progressPercent.coerceIn(0, 100)) / 100f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "merge_progress",
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = "${state.progressPercent}%",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.progressMessage.ifBlank { "Merging addon..." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { animPct.coerceAtLeast(0.05f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(99.dp)),
                    )
                }
            }
        } else if (state.mergeReport != null) {
            val report = state.mergeReport
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "report_hero") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = StatusEmeraldContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, StatusEmerald.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = StatusEmerald,
                                    modifier = Modifier.size(26.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Merged .mcaddon Ready!",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = StatusEmerald,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = report.savedFileName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${report.savedFolderLabel} • ${FormatUtils.formatBytes(report.outputSizeBytes)} • ${report.writtenEntryCount} entries",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item(key = "report_details") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Merge & Compatibility Report",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text("• Packs merged: ${report.packsMerged}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• JSON files merged/processed: ${report.mergedJsonCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Auto-deduped identical files: ${report.autoDedupedCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Texture winners: ${report.textureWinnersChosen} • Sound winners: ${report.soundWinnersChosen} • ID choices: ${report.idWinnersChosen}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Renamed conflicts: ${report.renamedConflictsCount} • Skipped: ${report.skippedConflictsCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (report.deepMergedRegistries.isNotEmpty()) {
                                Text(
                                    text = "• Deep-merged registries: ${report.deepMergedRegistries.joinToString()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            if (report.tickFunctionsMerged > 0) {
                                Text(
                                    text = "• Tick loops merged safely (tick.json): ${report.tickFunctionsMerged} entries",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.atlasIconsSeparated > 0) {
                                Text(
                                    text = "• Custom atlas icons auto-separated (BP ↔ RP): ${report.atlasIconsSeparated}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.mcfunctionsPatched > 0) {
                                Text(
                                    text = "• Command functions patched for renamed IDs: ${report.mcfunctionsPatched}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.healedScriptDeps.isNotEmpty()) {
                                Text(
                                    text = "• Missing script APIs auto-declared: ${report.healedScriptDeps.joinToString()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.legacyScriptsModernized > 0) {
                                Text(
                                    text = "• Legacy scripts modernized (imports/events): ${report.legacyScriptsModernized}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.recipesDeduplicated > 0) {
                                Text(
                                    text = "• Duplicate crafting recipe IDs separated: ${report.recipesDeduplicated}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.soundDefsRepaired > 0) {
                                Text(
                                    text = "• Silent sound_definitions paths repaired: ${report.soundDefsRepaired}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.uiDefsRepaired > 0) {
                                Text(
                                    text = "• UI definition entries synced/pruned: ${report.uiDefsRepaired}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.jsoncSanitizedCount > 0) {
                                Text(
                                    text = "• Commented JSONC files repaired: ${report.jsoncSanitizedCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.scriptBarrelGenerated) {
                                val modeLabel = if (report.scriptIsolationMode == "FAULT_TOLERANT_DYNAMIC") {
                                    "Fault-tolerant isolated dynamic loader (scripts/mcforge_entry.js)"
                                } else {
                                    "Unified script entry barrel generated (scripts/mcforge_entry.js)"
                                }
                                Text(
                                    text = "• $modeLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusEmerald,
                                )
                            }
                            if (report.appliedAutoFixes.isNotEmpty()) {
                                Text(
                                    text = "• Make Compatible actions: ${report.appliedAutoFixes.joinToString()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            report.warnings.forEach { w ->
                                Text(
                                    text = "⚠ $w",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusAmber,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onOpenMinecraft(report) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("merger_open_minecraft_button"),
                ) {
                    Icon(Icons.Rounded.SportsEsports, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open with Minecraft")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onViewInDownloads,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("merger_view_downloads_button"),
                    ) {
                        Text("View Downloads")
                    }
                    OutlinedButton(
                        onClick = onStartNewMerge,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Merge")
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedDownloadsMultiPickerDialog(
    savedFiles: List<DownloadedFile>,
    alreadySelectedUris: Set<String>,
    onDismiss: () -> Unit,
    onConfirmAdd: (List<DownloadedFile>) -> Unit,
) {
    val mergeable = remember(savedFiles) {
        savedFiles.filter { it.extension.lowercase() in MergerCoordinator.SUPPORTED_MERGE_EXTENSIONS }
    }
    val checkedUris = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = "Pick From Saved Downloads",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            if (mergeable.isEmpty()) {
                Text(
                    text = "No .mcaddon, .mcpack, or .zip packs found in your saved download folder yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(mergeable, key = { it.uri.toString() }) { file ->
                        val uriStr = file.uri.toString()
                        val alreadyAdded = uriStr in alreadySelectedUris
                        val isChecked = alreadyAdded || uriStr in checkedUris
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable(enabled = !alreadyAdded) {
                                    if (uriStr in checkedUris) checkedUris.remove(uriStr) else checkedUris.add(uriStr)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isChecked,
                                enabled = !alreadyAdded,
                                onCheckedChange = {
                                    if (!alreadyAdded) {
                                        if (uriStr in checkedUris) checkedUris.remove(uriStr) else checkedUris.add(uriStr)
                                    }
                                },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (alreadyAdded) "Already added" else "${file.packType.label} • ${FormatUtils.formatBytes(file.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = mergeable.filter { it.uri.toString() in checkedUris }
                    onConfirmAdd(chosen)
                },
                enabled = checkedUris.isNotEmpty(),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add (${checkedUris.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
