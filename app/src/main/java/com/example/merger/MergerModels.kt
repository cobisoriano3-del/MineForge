package com.example.merger

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.example.model.PackType

enum class MergerStage(val stepNumber: Int, val label: String) {
    SELECT(1, "Select"),
    PREFLIGHT_WIZARD(2, "Pre-Flight"),
    CONFIRM_NAME(3, "Confirm"),
    REPORT(4, "Merge"),
}

enum class ConflictAction(val label: String) {
    KEEP_FIRST("Keep First"),
    KEEP_LAST("Keep Last"),
    KEEP_ALL_RENAMED("Keep All Renamed"),
    SKIP("Skip"),
}

enum class ScriptConflictMode(val label: String, val wireValue: String) {
    ISOLATE_BARREL("Isolate & Unified Barrel", "ISOLATE_BARREL"),
    SKIP_SCRIPTS("Skip All Scripts", "SKIP_SCRIPTS"),
}

@Immutable
data class SelectedPackItem(
    val id: String,
    val uri: Uri,
    val name: String,
    val extension: String,
    val packType: PackType,
    val sizeBytes: Long,
    val detectedRole: String? = null,
    val minEngineVersion: String? = null,
    val iconDataUri: String? = null,
    val subpackCount: Int = 0,
    val scriptDeps: List<String> = emptyList(),
)

@Immutable
data class ConflictCandidateUi(
    val packIndex: Int,
    val packName: String,
    val sizeBytes: Long = 0L,
    val relPath: String = "",
    val previewDataUri: String? = null,
)

@Immutable
data class FileConflictUi(
    val conflictId: String,
    val scope: String,
    val relativePath: String,
    val category: String,
    val candidates: List<ConflictCandidateUi>,
    /** "PACK:<packIndex>", "KEEP_ALL_RENAMED", or "SKIP" */
    val resolution: String,
)

@Immutable
data class IdConflictUi(
    val conflictId: String,
    val scope: String,
    val kind: String,
    val identifier: String,
    val candidates: List<ConflictCandidateUi>,
    /** "PACK:<packIndex>" or "AUTO_PREFIX" */
    val resolution: String,
)

@Immutable
data class ScriptPackInfoUi(
    val packIndex: Int,
    val packName: String,
    val entryFile: String?,
    val jsFileCount: Int,
    val dependencies: List<String>,
)

@Immutable
data class PlannedFixUi(
    val id: String,
    val category: String,
    val title: String,
    val description: String,
    val affectedCount: Int,
    val enabled: Boolean = true,
)

@Immutable
data class PreflightReportUi(
    val totalCompressedBytes: Long,
    val totalUncompressedBytes: Long,
    val highestEngineVersion: List<Int>,
    val autoDedupedCount: Int,
    val fileConflicts: List<FileConflictUi>,
    val idConflicts: List<IdConflictUi>,
    val scriptPacks: List<ScriptPackInfoUi>,
    val hasMajorScriptMismatch: Boolean,
    val hasMinorScriptDifference: Boolean,
    val scriptWarnings: List<String>,
    val plannedFixes: List<PlannedFixUi>,
    val warnings: List<String>,
    val compatibleCount: Int,
    val autoFixableCount: Int,
    val needsChoiceCount: Int,
)

@Immutable
data class MergeReportUi(
    val savedUri: Uri,
    val savedFileName: String,
    val savedFolderLabel: String,
    val packsMerged: Int,
    val mergedJsonCount: Int,
    val deepMergedRegistries: List<String>,
    val textureWinnersChosen: Int,
    val idWinnersChosen: Int,
    val renamedConflictsCount: Int,
    val skippedConflictsCount: Int,
    val autoDedupedCount: Int,
    val appliedAutoFixes: List<String>,
    val warnings: List<String>,
    val scriptBarrelGenerated: Boolean,
    val hasBehaviorPack: Boolean,
    val hasResourcePack: Boolean,
    val writtenEntryCount: Int,
    val outputSizeBytes: Long,
)

@Immutable
data class MergerUiState(
    val stage: MergerStage = MergerStage.SELECT,
    val selectedPacks: List<SelectedPackItem> = emptyList(),
    val isScanning: Boolean = false,
    val isMerging: Boolean = false,
    val progressPercent: Int = 0,
    val progressMessage: String = "",
    val errorMessage: String? = null,
    val preflightReport: PreflightReportUi? = null,
    val makeCompatibleEnabled: Boolean = true,
    val targetEngineVersion: List<Int> = listOf(1, 21, 0),
    val scriptResolution: String = "ISOLATE_BARREL",
    val outputFileName: String = "",
    val hasCustomOutputName: Boolean = false,
    val mergeReport: MergeReportUi? = null,
    val showSavedDownloadsPicker: Boolean = false,
) {
    val totalSelectedCompressedBytes: Long
        get() = selectedPacks.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    /** Heuristic estimate: compressed pack archives expand ~2.4x; exact value arrives from preflight. */
    val estimatedUncompressedBytes: Long
        get() = preflightReport?.totalUncompressedBytes ?: (totalSelectedCompressedBytes * 24L / 10L)

    val exceedsMemoryAdvisory: Boolean
        get() = estimatedUncompressedBytes > 80L * 1024L * 1024L

    val canStartScan: Boolean
        get() = selectedPacks.size >= 2 && !isScanning && !isMerging

    val availableEngineTargets: List<List<Int>>
        get() {
            val base = listOf(
                listOf(1, 20, 60),
                listOf(1, 20, 80),
                listOf(1, 21, 0),
                listOf(1, 21, 20),
                listOf(1, 21, 40),
                listOf(1, 21, 50),
                listOf(1, 21, 60),
            )
            val highest = preflightReport?.highestEngineVersion
            return if (highest != null && highest !in base) {
                (base + listOf(highest)).sortedWith(
                    compareBy<List<Int>> { it.getOrElse(0) { 1 } }
                        .thenBy { it.getOrElse(1) { 0 } }
                        .thenBy { it.getOrElse(2) { 0 } },
                )
            } else {
                base
            }
        }
}
