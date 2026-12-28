package com.example.merger

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.example.model.PackType

enum class MergerStage(val stepNumber: Int, val label: String) {
    SELECT(1, "Select"),
    PREFLIGHT_WIZARD(2, "Options"),
    CONFIRM_NAME(3, "Name"),
    REPORT(4, "Merge"),
}

enum class ConflictAction(val label: String) {
    KEEP_FIRST("Top Pack Wins"),
    KEEP_LAST("Bottom Pack Wins"),
    KEEP_ALL_RENAMED("Keep Both"),
    SKIP("Skip"),
}

enum class SmartMergePreset(val label: String) {
    AUTO_SAFE("Auto-Safe"),
    VISUALS_FIRST("Visuals First"),
    MODS_PROTECTED("Keep Both Safe"),
}

enum class SmartLayerPreset(val label: String) {
    KEEP_ALL("Keep All"),
    SMART_SPLIT("Smart Split"),
    PURE_ADDONS("Pure Add-ons"),
    VISUALS_ONLY("Visuals Only"),
}

enum class PackOptionLayer(
    val wireKey: String,
    val label: String,
    val shortHint: String,
) {
    WORLD_TEXTURES("WORLD_TEXTURES", "World Textures", "Blocks, sky, water & terrain"),
    TEXTURES("TEXTURES", "Textures", "Items, swords, armor & mobs"),
    ANIMATIONS("ANIMATIONS", "Animations", "Player/mob poses & models"),
    USER_TEXTURE_INTERFACE("USER_TEXTURE_INTERFACE", "User Texture Interface", "Inventory, HUD & settings menus"),
    SCRIPT("SCRIPT", "Script", "Custom gameplay & leveling code"),
    SOUNDS("SOUNDS", "Sounds", "World, weapon & mob audio"),
    PLAYER_ABILITY_SCRIPT("PLAYER_ABILITY_SCRIPT", "Player Ability Movements (Script)", "Player-only ability moves & animations"),
    MOD_OBJECTS("MOD_OBJECTS", "Mod Objects", "Custom items, blocks & own assets");

    companion object {
        fun fromWireKey(key: String): PackOptionLayer? =
            entries.firstOrNull { it.wireKey.equals(key.trim(), ignoreCase = true) }
    }
}

enum class BundleScenario(
    val wireKey: String,
    val headline: String,
    val explanation: String,
) {
    TEXTURE_PLUS_TEXTURE(
        wireKey = "TEXTURE_PLUS_TEXTURE",
        headline = "Textures + Textures (Visual Mix)",
        explanation = "Overlapping textures or sounds follow your layer order (#1 Top Wins) or your Option 1 vs Option 2 picks below.",
    ),
    MOD_PLUS_MOD(
        wireKey = "MOD_PLUS_MOD",
        headline = "Add-on + Add-on (Auto-Compatible)",
        explanation = "Each mod keeps its own custom textures, animations, sounds, and creative '+' groups while Make Compatible resolves file/ID clashes.",
    ),
    TEXTURE_PLUS_MOD(
        wireKey = "TEXTURE_PLUS_MOD",
        headline = "Add-on + Texture Pack (Safe Split)",
        explanation = "Your add-on keeps its own objects untouched while your texture pack updates vanilla world blocks, items, sounds, or UI.",
    ),
    MIXED_BUNDLE(
        wireKey = "MIXED_BUNDLE",
        headline = "Mods + Textures + Extras (Smart Modpack)",
        explanation = "Keep or remove specific layers inside each pack below; Make Compatible fixes mod files & creative sections automatically.",
    );

    companion object {
        fun fromWireKey(key: String): BundleScenario =
            entries.firstOrNull { it.wireKey.equals(key.trim(), ignoreCase = true) } ?: MIXED_BUNDLE
    }
}

enum class ScriptConflictMode(val label: String, val wireValue: String) {
    ISOLATE_BARREL("Keep All Mod Scripts Working", "ISOLATE_BARREL"),
    SKIP_SCRIPTS("Turn Off Custom Scripts", "SKIP_SCRIPTS"),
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
    val detectedOptions: List<PackOptionLayer> = emptyList(),
    val keptOptions: Set<PackOptionLayer> = emptySet(),
    val layerCounts: Map<PackOptionLayer, Int> = emptyMap(),
)

@Immutable
data class ConflictCandidateUi(
    val packIndex: Int,
    val packName: String,
    val sizeBytes: Long = 0L,
    val relPath: String = "",
    val previewDataUri: String? = null,
    val sourceLayer: String = "",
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
    val sourceLayer: String = "",
) {
    val isSoundConflict: Boolean
        get() = category == "sound" || category == "sound_key"

    val isVisualTextureOrUi: Boolean
        get() = category == "texture" || category == "ui"

    val isPlayerMovementConflict: Boolean
        get() = category == "vanilla_override"
}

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
    val scriptRole: String = "SCRIPT",
    val playerAbilityFileCount: Int = 0,
    val objectOnlyFileCount: Int = 0,
) {
    val plainRoleLabel: String
        get() = when (scriptRole) {
            "PLAYER_ABILITY_SCRIPT" -> "Player Ability Movements (Script)"
            "MIXED_SCRIPTS" -> "Abilities + Gameplay Scripts"
            "OBJECT_ONLY_SCRIPT" -> "Object-Only Script (Protected)"
            else -> "Gameplay Script"
        }
}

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
    val bundleScenario: BundleScenario = BundleScenario.MIXED_BUNDLE,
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
    val compatibilityScore: Int = 100,
    val smartInsights: List<String> = emptyList(),
    val recommendedPackOrder: List<Int>? = null,
    val recommendedOrderReason: String = "",
) {
    fun activeFileConflicts(selectedPacks: List<SelectedPackItem>): List<FileConflictUi> {
        if (selectedPacks.isEmpty()) return fileConflicts
        return fileConflicts.filter { conflict ->
            val keptCount = conflict.candidates.count { cand ->
                val pack = selectedPacks.getOrNull(cand.packIndex) ?: return@count true
                if (pack.keptOptions.isEmpty()) return@count true
                val layer = PackOptionLayer.fromWireKey(
                    cand.sourceLayer.ifBlank { conflict.sourceLayer },
                ) ?: return@count true
                layer in pack.keptOptions
            }
            keptCount >= 2
        }
    }

    fun activeIdConflicts(selectedPacks: List<SelectedPackItem>): List<IdConflictUi> {
        if (selectedPacks.isEmpty()) return idConflicts
        return idConflicts.filter { conflict ->
            val keptCount = conflict.candidates.count { cand ->
                val pack = selectedPacks.getOrNull(cand.packIndex) ?: return@count true
                if (pack.keptOptions.isEmpty()) return@count true
                PackOptionLayer.MOD_OBJECTS in pack.keptOptions
            }
            keptCount >= 2
        }
    }

    fun activeScriptPacks(selectedPacks: List<SelectedPackItem>): List<ScriptPackInfoUi> {
        if (selectedPacks.isEmpty()) return scriptPacks
        return scriptPacks.filter { sp ->
            val pack = selectedPacks.getOrNull(sp.packIndex) ?: return@filter true
            if (pack.keptOptions.isEmpty()) return@filter true
            when (sp.scriptRole) {
                "PLAYER_ABILITY_SCRIPT" -> PackOptionLayer.PLAYER_ABILITY_SCRIPT in pack.keptOptions
                "OBJECT_ONLY_SCRIPT" -> PackOptionLayer.MOD_OBJECTS in pack.keptOptions
                "MIXED_SCRIPTS" -> PackOptionLayer.SCRIPT in pack.keptOptions || PackOptionLayer.PLAYER_ABILITY_SCRIPT in pack.keptOptions
                else -> PackOptionLayer.SCRIPT in pack.keptOptions
            }
        }
    }
}

@Immutable
data class MergeReportUi(
    val savedUri: Uri,
    val savedFileName: String,
    val savedFolderLabel: String,
    val packsMerged: Int,
    val mergedJsonCount: Int,
    val deepMergedRegistries: List<String>,
    val textureWinnersChosen: Int,
    val soundWinnersChosen: Int = 0,
    val idWinnersChosen: Int,
    val renamedConflictsCount: Int,
    val skippedConflictsCount: Int,
    val autoDedupedCount: Int,
    val appliedAutoFixes: List<String>,
    val warnings: List<String>,
    val scriptBarrelGenerated: Boolean,
    val scriptIsolationMode: String = "NONE",
    val tickFunctionsMerged: Int = 0,
    val atlasIconsSeparated: Int = 0,
    val mcfunctionsPatched: Int = 0,
    val healedScriptDeps: List<String> = emptyList(),
    val legacyScriptsModernized: Int = 0,
    val recipesDeduplicated: Int = 0,
    val soundDefsRepaired: Int = 0,
    val uiDefsRepaired: Int = 0,
    val jsoncSanitizedCount: Int = 0,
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
