package com.example.merger

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.SafFolderRepository
import com.example.model.DownloadedFile
import com.example.model.PackType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

class MergerCoordinator(
    private val context: Context,
    private val safRepository: SafFolderRepository,
    private val scope: CoroutineScope,
) {
    private val bridge = OfflineMergerBridge(context, safRepository)

    private val _state = MutableStateFlow(MergerUiState())
    val state: StateFlow<MergerUiState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun addPickedUris(uris: List<Uri>): Int {
        if (uris.isEmpty()) return 0
        val resolver = context.contentResolver
        val existingUris = _state.value.selectedPacks.map { it.uri.toString() }.toSet()
        val added = mutableListOf<SelectedPackItem>()
        var rejectedUnsupported = 0

        uris.forEach { uri ->
            if (uri.toString() in existingUris) return@forEach
            val meta = queryUriMeta(resolver, uri)
            val displayName = meta.first?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                ?: "pack_${added.size + 1}.mcpack"
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext !in SUPPORTED_MERGE_EXTENSIONS) {
                rejectedUnsupported++
                return@forEach
            }
            added.add(
                SelectedPackItem(
                    id = UUID.randomUUID().toString(),
                    uri = uri,
                    name = displayName,
                    extension = ext,
                    packType = PackType.fromExtension(ext),
                    sizeBytes = meta.second.coerceAtLeast(0L),
                ),
            )
        }

        if (added.isNotEmpty()) {
            _state.update { current ->
                val updatedPacks = (current.selectedPacks + added).distinctBy { it.uri.toString() }
                current.copy(
                    selectedPacks = updatedPacks,
                    preflightReport = null,
                    outputFileName = if (current.hasCustomOutputName) current.outputFileName else "",
                    errorMessage = if (rejectedUnsupported > 0) {
                        "Skipped $rejectedUnsupported unsupported file(s). Only .mcaddon, .mcpack, and .zip can be merged."
                    } else {
                        null
                    },
                )
            }
        } else if (rejectedUnsupported > 0) {
            _state.update {
                it.copy(errorMessage = "Only .mcaddon, .mcpack, and .zip files can be merged.")
            }
        }
        return added.size
    }

    fun addSavedDownloads(files: List<DownloadedFile>): Int {
        if (files.isEmpty()) return 0
        val existingUris = _state.value.selectedPacks.map { it.uri.toString() }.toSet()
        val toAdd = files.mapNotNull { f ->
            val ext = f.extension.lowercase(Locale.US)
            if (ext !in SUPPORTED_MERGE_EXTENSIONS) return@mapNotNull null
            if (f.uri.toString() in existingUris) return@mapNotNull null
            SelectedPackItem(
                id = UUID.randomUUID().toString(),
                uri = f.uri,
                name = f.name,
                extension = ext,
                packType = f.packType,
                sizeBytes = f.sizeBytes.coerceAtLeast(0L),
            )
        }
        if (toAdd.isNotEmpty()) {
            _state.update { current ->
                current.copy(
                    selectedPacks = (current.selectedPacks + toAdd).distinctBy { it.uri.toString() },
                    preflightReport = null,
                    outputFileName = if (current.hasCustomOutputName) current.outputFileName else "",
                    showSavedDownloadsPicker = false,
                    errorMessage = null,
                )
            }
        } else {
            _state.update { it.copy(showSavedDownloadsPicker = false) }
        }
        return toAdd.size
    }

    fun setSavedDownloadsPickerVisible(visible: Boolean) {
        _state.update { it.copy(showSavedDownloadsPicker = visible) }
    }

    fun removePack(packId: String) {
        _state.update { current ->
            current.copy(
                selectedPacks = current.selectedPacks.filterNot { it.id == packId },
                preflightReport = null,
                outputFileName = if (current.hasCustomOutputName) current.outputFileName else "",
                errorMessage = null,
            )
        }
    }

    fun movePack(packId: String, delta: Int) {
        _state.update { current ->
            val list = current.selectedPacks.toMutableList()
            val index = list.indexOfFirst { it.id == packId }
            val target = index + delta
            if (index < 0 || target !in list.indices) return@update current
            val item = list.removeAt(index)
            list.add(target, item)
            current.copy(
                selectedPacks = list,
                preflightReport = null,
                outputFileName = if (current.hasCustomOutputName) current.outputFileName else "",
            )
        }
    }

    fun startPreflightScan() {
        val packs = _state.value.selectedPacks
        if (packs.size < 2 || _state.value.isScanning || _state.value.isMerging) return

        activeJob?.cancel()
        _state.update {
            it.copy(
                isScanning = true,
                progressPercent = 2,
                progressMessage = "Starting read-only archive inspection...",
                errorMessage = null,
            )
        }

        activeJob = scope.launch {
            try {
                val reportJson = bridge.runPreflightScan(packs) { pct, msg ->
                    _state.update { it.copy(progressPercent = pct, progressMessage = msg) }
                }
                val parsed = parsePreflightResult(reportJson, packs)
                val autoName = buildAutoMergedFileName(parsed.updatedPacks)
                _state.update { current ->
                    current.copy(
                        stage = MergerStage.PREFLIGHT_WIZARD,
                        selectedPacks = parsed.updatedPacks,
                        isScanning = false,
                        progressPercent = 100,
                        progressMessage = "Scan complete",
                        preflightReport = parsed.report,
                        makeCompatibleEnabled = true,
                        targetEngineVersion = parsed.report.highestEngineVersion,
                        scriptResolution = "ISOLATE_BARREL",
                        outputFileName = if (current.hasCustomOutputName && current.outputFileName.isNotBlank()) {
                            current.outputFileName
                        } else {
                            autoName
                        },
                        errorMessage = null,
                    )
                }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(isScanning = false, progressPercent = 0, progressMessage = "")
                }
            } catch (ex: Exception) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        progressPercent = 0,
                        progressMessage = "",
                        errorMessage = ex.localizedMessage ?: "Pre-flight scan failed.",
                    )
                }
            }
        }
    }

    fun setMakeCompatibleEnabled(enabled: Boolean) {
        _state.update { current ->
            val updatedReport = current.preflightReport?.let { rep ->
                rep.copy(
                    idConflicts = rep.idConflicts.map { idc ->
                        idc.copy(
                            resolution = if (enabled) {
                                "AUTO_PREFIX"
                            } else {
                                "PACK:${idc.candidates.firstOrNull()?.packIndex ?: 0}"
                            },
                        )
                    },
                )
            }
            current.copy(
                makeCompatibleEnabled = enabled,
                preflightReport = updatedReport,
            )
        }
    }

    fun togglePlannedFix(fixId: String) {
        _state.update { current ->
            val rep = current.preflightReport ?: return@update current
            val nextFixes = rep.plannedFixes.map { fix ->
                if (fix.id == fixId) fix.copy(enabled = !fix.enabled) else fix
            }
            current.copy(preflightReport = rep.copy(plannedFixes = nextFixes))
        }
    }

    fun enableAllAutoFixes() {
        _state.update { current ->
            val rep = current.preflightReport ?: return@update current
            current.copy(
                makeCompatibleEnabled = true,
                scriptResolution = "ISOLATE_BARREL",
                preflightReport = rep.copy(
                    plannedFixes = rep.plannedFixes.map { it.copy(enabled = true) },
                    idConflicts = rep.idConflicts.map { it.copy(resolution = "AUTO_PREFIX") },
                ),
                errorMessage = null,
            )
        }
    }

    fun setTargetEngineVersion(version: List<Int>) {
        _state.update { it.copy(targetEngineVersion = version) }
    }

    fun setScriptResolution(resolution: String) {
        _state.update { it.copy(scriptResolution = resolution) }
    }

    fun togglePackOptionLayer(packId: String, option: PackOptionLayer) {
        _state.update { current ->
            val packIdx = current.selectedPacks.indexOfFirst { it.id == packId }
            if (packIdx < 0) return@update current
            val targetPack = current.selectedPacks[packIdx]
            val baseKept = if (targetPack.keptOptions.isNotEmpty()) {
                targetPack.keptOptions
            } else {
                targetPack.detectedOptions.toSet()
            }
            if (option in baseKept && baseKept.size <= 1) {
                return@update current.copy(
                    errorMessage = "Keep at least 1 option inside '${targetPack.name}', or edit packs in Step 1.",
                )
            }
            val nextKept = if (option in baseKept) baseKept - option else baseKept + option
            val nextPacks = current.selectedPacks.toMutableList().apply {
                this[packIdx] = targetPack.copy(keptOptions = nextKept)
            }
            val hasAnyActiveScriptOpt =
                PackOptionLayer.SCRIPT in nextKept || PackOptionLayer.PLAYER_ABILITY_SCRIPT in nextKept
            val nextScriptRes = if (
                !hasAnyActiveScriptOpt &&
                current.scriptResolution == "KEEP_PACK:$packIdx"
            ) {
                "ISOLATE_BARREL"
            } else {
                current.scriptResolution
            }
            current.copy(
                selectedPacks = nextPacks,
                scriptResolution = nextScriptRes,
                errorMessage = null,
            )
        }
    }

    fun applySmartLayerPreset(preset: SmartLayerPreset) {
        _state.update { current ->
            var nextScriptRes = current.scriptResolution
            val nextPacks = current.selectedPacks.mapIndexed { idx, pack ->
                if (pack.detectedOptions.isEmpty()) return@mapIndexed pack
                val detected = pack.detectedOptions.toSet()
                val modCore = setOf(
                    PackOptionLayer.MOD_OBJECTS,
                    PackOptionLayer.SCRIPT,
                    PackOptionLayer.PLAYER_ABILITY_SCRIPT,
                )
                val visualLayers = setOf(
                    PackOptionLayer.WORLD_TEXTURES,
                    PackOptionLayer.TEXTURES,
                    PackOptionLayer.ANIMATIONS,
                    PackOptionLayer.USER_TEXTURE_INTERFACE,
                    PackOptionLayer.SOUNDS,
                    PackOptionLayer.PLAYER_ABILITY_SCRIPT,
                )
                val target = when (preset) {
                    SmartLayerPreset.KEEP_ALL -> detected
                    SmartLayerPreset.PURE_ADDONS -> detected.intersect(modCore)
                    SmartLayerPreset.VISUALS_ONLY -> detected.intersect(visualLayers)
                    SmartLayerPreset.SMART_SPLIT -> {
                        val hasModContent = detected.any { it in modCore }
                        val hasVanillaOverrides = detected.any {
                            it == PackOptionLayer.WORLD_TEXTURES ||
                                it == PackOptionLayer.TEXTURES ||
                                it == PackOptionLayer.USER_TEXTURE_INTERFACE ||
                                it == PackOptionLayer.SOUNDS
                        }
                        if (hasModContent && hasVanillaOverrides) {
                            detected.intersect(modCore + PackOptionLayer.ANIMATIONS)
                        } else {
                            detected
                        }
                    }
                }
                val finalKept = target.ifEmpty { detected }
                val hasActiveScript =
                    PackOptionLayer.SCRIPT in finalKept || PackOptionLayer.PLAYER_ABILITY_SCRIPT in finalKept
                if (!hasActiveScript && nextScriptRes == "KEEP_PACK:$idx") {
                    nextScriptRes = "ISOLATE_BARREL"
                }
                pack.copy(keptOptions = finalKept)
            }
            current.copy(
                selectedPacks = nextPacks,
                scriptResolution = nextScriptRes,
                errorMessage = null,
            )
        }
    }

    fun setFileConflictResolution(conflictId: String, resolution: String) {
        _state.update { current ->
            val rep = current.preflightReport ?: return@update current
            val updated = rep.fileConflicts.map { c ->
                if (c.conflictId == conflictId) c.copy(resolution = resolution) else c
            }
            current.copy(preflightReport = rep.copy(fileConflicts = updated))
        }
    }

    fun setIdConflictResolution(conflictId: String, resolution: String) {
        _state.update { current ->
            val rep = current.preflightReport ?: return@update current
            val updated = rep.idConflicts.map { c ->
                if (c.conflictId == conflictId) c.copy(resolution = resolution) else c
            }
            current.copy(preflightReport = rep.copy(idConflicts = updated))
        }
    }

    fun applyGlobalConflictAction(action: ConflictAction) {
        _state.update { current ->
            val rep = current.preflightReport ?: return@update current
            val nextFiles = rep.fileConflicts.map { fc ->
                val newRes = when (action) {
                    ConflictAction.KEEP_FIRST -> "PACK:${fc.candidates.firstOrNull()?.packIndex ?: 0}"
                    ConflictAction.KEEP_LAST -> "PACK:${fc.candidates.lastOrNull()?.packIndex ?: 0}"
                    ConflictAction.KEEP_ALL_RENAMED -> "KEEP_ALL_RENAMED"
                    ConflictAction.SKIP -> "SKIP"
                }
                fc.copy(resolution = newRes)
            }
            val nextIds = rep.idConflicts.map { ic ->
                val newRes = when (action) {
                    ConflictAction.KEEP_FIRST -> "PACK:${ic.candidates.firstOrNull()?.packIndex ?: 0}"
                    ConflictAction.KEEP_LAST -> "PACK:${ic.candidates.lastOrNull()?.packIndex ?: 0}"
                    ConflictAction.KEEP_ALL_RENAMED -> "AUTO_PREFIX"
                    ConflictAction.SKIP -> ic.resolution
                }
                ic.copy(resolution = newRes)
            }
            current.copy(preflightReport = rep.copy(fileConflicts = nextFiles, idConflicts = nextIds))
        }
    }

    fun applySmartPreset(preset: SmartMergePreset) {
        _state.update { current ->
            val rep = current.preflightReport ?: return@update current
            val nextFixes = rep.plannedFixes.map { it.copy(enabled = true) }
            val nextFiles = rep.fileConflicts.map { fc ->
                val newRes = when (preset) {
                    SmartMergePreset.AUTO_SAFE -> "PACK:${fc.candidates.firstOrNull()?.packIndex ?: 0}"
                    SmartMergePreset.VISUALS_FIRST -> if (fc.isVisualTextureOrUi || fc.isSoundConflict || fc.isPlayerMovementConflict) {
                        "PACK:${fc.candidates.firstOrNull()?.packIndex ?: 0}"
                    } else {
                        "KEEP_ALL_RENAMED"
                    }
                    SmartMergePreset.MODS_PROTECTED -> if (fc.isPlayerMovementConflict) {
                        "PACK:${fc.candidates.firstOrNull()?.packIndex ?: 0}"
                    } else {
                        "KEEP_ALL_RENAMED"
                    }
                }
                fc.copy(resolution = newRes)
            }
            val nextIds = rep.idConflicts.map { ic -> ic.copy(resolution = "AUTO_PREFIX") }
            current.copy(
                makeCompatibleEnabled = true,
                scriptResolution = "ISOLATE_BARREL",
                preflightReport = rep.copy(
                    plannedFixes = nextFixes,
                    fileConflicts = nextFiles,
                    idConflicts = nextIds,
                ),
                errorMessage = null,
            )
        }
    }

    fun applySmartPackOrder(order: List<Int>) {
        val currentPacks = _state.value.selectedPacks
        if (order.size != currentPacks.size) return
        if (order.toSet().size != currentPacks.size) return
        if (order.any { it !in currentPacks.indices }) return
        val reordered = order.map { currentPacks[it] }
        _state.update {
            it.copy(
                selectedPacks = reordered,
                preflightReport = null,
                errorMessage = null,
            )
        }
        startPreflightScan()
    }

    fun proceedToConfirmName() {
        _state.update { current ->
            val fallbackName = buildAutoMergedFileName(current.selectedPacks)
            current.copy(
                stage = MergerStage.CONFIRM_NAME,
                outputFileName = if (current.hasCustomOutputName && current.outputFileName.isNotBlank()) {
                    current.outputFileName
                } else {
                    current.outputFileName.ifBlank { fallbackName }
                },
                errorMessage = null,
            )
        }
    }

    fun updateOutputFileName(name: String) {
        _state.update {
            it.copy(
                outputFileName = name,
                hasCustomOutputName = name.isNotBlank(),
            )
        }
    }

    fun navigateStepBack() {
        _state.update { current ->
            when (current.stage) {
                MergerStage.SELECT -> current
                MergerStage.PREFLIGHT_WIZARD -> current.copy(stage = MergerStage.SELECT, errorMessage = null)
                MergerStage.CONFIRM_NAME -> current.copy(stage = MergerStage.PREFLIGHT_WIZARD, errorMessage = null)
                MergerStage.REPORT -> current
            }
        }
    }

    fun executeMerge(
        treeUriString: String,
        folderDisplayName: String,
        onSavedSuccess: (String) -> Unit,
    ) {
        val snapshot = _state.value
        val report = snapshot.preflightReport ?: return
        if (snapshot.isMerging || snapshot.selectedPacks.size < 2) return

        val finalBaseName = sanitizeOutputAddonBaseName(
            snapshot.outputFileName.ifBlank { buildAutoMergedFileName(snapshot.selectedPacks) },
        )
        val desiredFileName = "$finalBaseName.mcaddon"

        activeJob?.cancel()
        _state.update {
            it.copy(
                stage = MergerStage.REPORT,
                isMerging = true,
                progressPercent = 3,
                progressMessage = "Preparing offline merge pipeline...",
                mergeReport = null,
                errorMessage = null,
            )
        }

        val configJson = buildExecuteConfigJson(
            outputPackName = finalBaseName,
            packCount = snapshot.selectedPacks.size,
            targetEngineVersion = snapshot.targetEngineVersion,
            makeCompatibleEnabled = snapshot.makeCompatibleEnabled,
            plannedFixes = report.plannedFixes,
            fileConflicts = report.fileConflicts,
            idConflicts = report.idConflicts,
            scriptResolution = snapshot.scriptResolution,
            selectedPacks = snapshot.selectedPacks,
        )

        activeJob = scope.launch {
            try {
                val (reportJson, createdDoc) = bridge.executeMergeToSaf(
                    packs = snapshot.selectedPacks,
                    treeUriString = treeUriString,
                    desiredOutputFileName = desiredFileName,
                    configJson = configJson,
                ) { pct, msg ->
                    _state.update { it.copy(progressPercent = pct, progressMessage = msg) }
                }

                val parsedReport = parseMergeReportJson(
                    rawJson = reportJson,
                    savedUri = createdDoc.uri,
                    savedFileName = createdDoc.fileName,
                    savedFolderLabel = createdDoc.subfolderName?.let { "$folderDisplayName / $it" }
                        ?: folderDisplayName,
                )

                _state.update {
                    it.copy(
                        isMerging = false,
                        progressPercent = 100,
                        progressMessage = "Merged successfully!",
                        mergeReport = parsedReport,
                        errorMessage = null,
                    )
                }
                onSavedSuccess(createdDoc.fileName)
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        isMerging = false,
                        stage = MergerStage.CONFIRM_NAME,
                        progressPercent = 0,
                        progressMessage = "",
                    )
                }
            } catch (ex: Exception) {
                _state.update {
                    it.copy(
                        isMerging = false,
                        stage = MergerStage.CONFIRM_NAME,
                        progressPercent = 0,
                        progressMessage = "",
                        errorMessage = ex.localizedMessage ?: "Merge failed.",
                    )
                }
            }
        }
    }

    fun startNewMerge() {
        activeJob?.cancel()
        bridge.cancelActiveJobs()
        _state.value = MergerUiState()
    }

    fun cancelAndReset() {
        activeJob?.cancel()
        bridge.cancelActiveJobs()
        _state.update { current ->
            when {
                current.stage == MergerStage.REPORT && current.mergeReport != null && !current.isMerging -> {
                    MergerUiState()
                }
                current.stage == MergerStage.REPORT && current.isMerging -> {
                    current.copy(
                        stage = MergerStage.CONFIRM_NAME,
                        isScanning = false,
                        isMerging = false,
                        progressPercent = 0,
                        progressMessage = "",
                        showSavedDownloadsPicker = false,
                    )
                }
                else -> {
                    current.copy(
                        isScanning = false,
                        isMerging = false,
                        progressPercent = 0,
                        progressMessage = "",
                        showSavedDownloadsPicker = false,
                    )
                }
            }
        }
    }

    fun destroy() {
        activeJob?.cancel()
        bridge.destroy()
    }

    private fun queryUriMeta(
        resolver: android.content.ContentResolver,
        uri: Uri,
    ): Pair<String?, Long> {
        return try {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    name to size
                } else {
                    null to 0L
                }
            } ?: (null to 0L)
        } catch (_: Exception) {
            null to 0L
        }
    }

    data class ParsedPreflightBundle(
        val updatedPacks: List<SelectedPackItem>,
        val report: PreflightReportUi,
    )

    companion object {
        val SUPPORTED_MERGE_EXTENSIONS = setOf("mcaddon", "mcpack", "zip")

        fun formatEngineVersion(ver: List<Int>): String {
            val major = ver.getOrElse(0) { 1 }
            val minor = ver.getOrElse(1) { 21 }
            val patch = ver.getOrElse(2) { 0 }
            return "$major.$minor.$patch"
        }

        fun buildAutoMergedFileName(packs: List<SelectedPackItem>): String {
            if (packs.isEmpty()) return "MCForge_Merged_Addon"
            val cleanedParts = packs.take(3).map { pack ->
                pack.name
                    .replace(Regex("""\.(mcaddon|mcpack|zip)$""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""[^A-Za-z0-9_+ -]"""), " ")
                    .trim()
                    .replace(Regex("""\s+"""), "_")
                    .take(18)
            }.filter { it.isNotBlank() }
            val suffix = if (packs.size > 3) "_Plus${packs.size - 3}" else ""
            val joined = cleanedParts.joinToString("_x_")
            return (joined.ifBlank { "MCForge_Merged" } + suffix + "_Merged").take(64)
        }

        fun sanitizeOutputAddonBaseName(raw: String): String {
            val stripped = raw.trim()
                .replace(Regex("""\.mcaddon$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\.zip$""", RegexOption.IGNORE_CASE), "")
            return SafFolderRepository.sanitizeFileName(stripped).ifBlank { "MCForge_Merged_Addon" }
        }

        fun buildExecuteConfigJson(
            outputPackName: String,
            packCount: Int,
            targetEngineVersion: List<Int>,
            makeCompatibleEnabled: Boolean,
            plannedFixes: List<PlannedFixUi>,
            fileConflicts: List<FileConflictUi>,
            idConflicts: List<IdConflictUi>,
            scriptResolution: String,
            selectedPacks: List<SelectedPackItem> = emptyList(),
        ): JSONObject {
            val orderArr = JSONArray()
            for (i in 0 until packCount) orderArr.put(i)

            val engineArr = JSONArray().apply {
                put(targetEngineVersion.getOrElse(0) { 1 })
                put(targetEngineVersion.getOrElse(1) { 21 })
                put(targetEngineVersion.getOrElse(2) { 0 })
            }

            val enabledFixesArr = JSONArray()
            if (makeCompatibleEnabled) {
                plannedFixes.filter { it.enabled }.forEach { enabledFixesArr.put(it.id) }
            }

            val fileResObj = JSONObject()
            fileConflicts.forEach { fileResObj.put(it.conflictId, it.resolution) }

            val idResObj = JSONObject()
            idConflicts.forEach { idResObj.put(it.conflictId, it.resolution) }

            val keptOptsObj = JSONObject()
            selectedPacks.forEachIndexed { idx, p ->
                val activeOpts = if (p.keptOptions.isNotEmpty()) p.keptOptions else p.detectedOptions.toSet()
                if (activeOpts.isNotEmpty()) {
                    val arr = JSONArray()
                    activeOpts.forEach { arr.put(it.wireKey) }
                    keptOptsObj.put(idx.toString(), arr)
                }
            }

            return JSONObject().apply {
                put("outputPackName", outputPackName)
                put("packOrder", orderArr)
                put("targetEngineVersion", engineArr)
                put("enabledFixIds", enabledFixesArr)
                put("fileResolutions", fileResObj)
                put("idResolutions", idResObj)
                put("scriptResolution", scriptResolution)
                put("packKeptOptions", keptOptsObj)
            }
        }

        fun parsePreflightResult(
            rawJson: String,
            originalPacks: List<SelectedPackItem>,
        ): ParsedPreflightBundle {
            val root = JSONObject(rawJson)
            val packSummariesArr = root.optJSONArray("packs") ?: JSONArray()
            val updatedPacks = originalPacks.mapIndexed { idx, item ->
                val summary = (0 until packSummariesArr.length())
                    .map { packSummariesArr.getJSONObject(it) }
                    .firstOrNull { it.optInt("packIndex", -1) == idx }
                if (summary != null) {
                    val engArr = summary.optJSONArray("minEngineVersion")
                    val engText = if (engArr != null && engArr.length() >= 3) {
                        "${engArr.optInt(0, 1)}.${engArr.optInt(1, 20)}.${engArr.optInt(2, 0)}"
                    } else {
                        null
                    }
                    val depsArr = summary.optJSONArray("scriptDependencies") ?: JSONArray()
                    val depsList = (0 until depsArr.length()).map { depsArr.optString(it) }.filter { it.isNotBlank() }
                    val optsArr = summary.optJSONArray("detectedOptions") ?: JSONArray()
                    val detectedOpts = (0 until optsArr.length())
                        .mapNotNull { PackOptionLayer.fromWireKey(optsArr.optString(it)) }
                        .distinct()
                    val countsObj = summary.optJSONObject("layerCounts")
                    val layerCountsMap = mutableMapOf<PackOptionLayer, Int>()
                    if (countsObj != null) {
                        val iter = countsObj.keys()
                        while (iter.hasNext()) {
                            val k = iter.next()
                            val layer = PackOptionLayer.fromWireKey(k)
                            val v = countsObj.optInt(k, 0)
                            if (layer != null && v > 0) layerCountsMap[layer] = v
                        }
                    }
                    item.copy(
                        detectedRole = summary.optString("detectedType").takeIf { it.isNotBlank() },
                        minEngineVersion = engText,
                        iconDataUri = summary.optString("iconDataUri").takeIf { it.startsWith("data:image") },
                        subpackCount = summary.optInt("subpackCount", 0),
                        scriptDeps = depsList,
                        detectedOptions = detectedOpts,
                        keptOptions = detectedOpts.toSet(),
                        layerCounts = layerCountsMap,
                    )
                } else {
                    item
                }
            }

            val highestArr = root.optJSONArray("highestEngineVersion")
            val highestEng = if (highestArr != null && highestArr.length() >= 3) {
                listOf(highestArr.optInt(0, 1), highestArr.optInt(1, 21), highestArr.optInt(2, 0))
            } else {
                listOf(1, 21, 0)
            }

            val fileConflicts = mutableListOf<FileConflictUi>()
            val fcArr = root.optJSONArray("fileConflicts") ?: JSONArray()
            for (i in 0 until fcArr.length()) {
                val obj = fcArr.getJSONObject(i)
                val candsArr = obj.optJSONArray("candidates") ?: JSONArray()
                val candidates = (0 until candsArr.length()).map { ci ->
                    val cObj = candsArr.getJSONObject(ci)
                    ConflictCandidateUi(
                        packIndex = cObj.optInt("packIndex", 0),
                        packName = cObj.optString("packName", "Pack ${ci + 1}"),
                        sizeBytes = cObj.optLong("sizeBytes", 0L),
                        previewDataUri = cObj.optString("previewDataUri").takeIf { it.startsWith("data:image") },
                        sourceLayer = cObj.optString("sourceLayer", ""),
                    )
                }
                val defaultRes = "PACK:${candidates.firstOrNull()?.packIndex ?: 0}"
                fileConflicts.add(
                    FileConflictUi(
                        conflictId = obj.getString("conflictId"),
                        scope = obj.optString("scope", "RP"),
                        relativePath = obj.optString("relativePath", ""),
                        category = obj.optString("category", "definition"),
                        candidates = candidates,
                        resolution = defaultRes,
                        sourceLayer = obj.optString("sourceLayer", ""),
                    ),
                )
            }

            val idConflicts = mutableListOf<IdConflictUi>()
            val idArr = root.optJSONArray("idConflicts") ?: JSONArray()
            for (i in 0 until idArr.length()) {
                val obj = idArr.getJSONObject(i)
                val candsArr = obj.optJSONArray("candidates") ?: JSONArray()
                val candidates = (0 until candsArr.length()).map { ci ->
                    val cObj = candsArr.getJSONObject(ci)
                    ConflictCandidateUi(
                        packIndex = cObj.optInt("packIndex", 0),
                        packName = cObj.optString("packName", "Pack ${ci + 1}"),
                        relPath = cObj.optString("relPath", ""),
                    )
                }
                idConflicts.add(
                    IdConflictUi(
                        conflictId = obj.getString("conflictId"),
                        scope = obj.optString("scope", "BP"),
                        kind = obj.optString("kind", "definition"),
                        identifier = obj.optString("identifier", ""),
                        candidates = candidates,
                        resolution = "AUTO_PREFIX",
                    ),
                )
            }

            val scriptObj = root.optJSONObject("scriptAnalysis") ?: JSONObject()
            val scriptPacksArr = scriptObj.optJSONArray("packs") ?: JSONArray()
            val scriptPacks = (0 until scriptPacksArr.length()).map { si ->
                val sp = scriptPacksArr.getJSONObject(si)
                val depArr = sp.optJSONArray("dependencies") ?: JSONArray()
                val deps = (0 until depArr.length()).map { di ->
                    val d = depArr.getJSONObject(di)
                    "${d.optString("moduleName")}@${d.optString("version")}"
                }
                ScriptPackInfoUi(
                    packIndex = sp.optInt("packIndex", 0),
                    packName = sp.optString("packName", "Pack"),
                    entryFile = sp.optString("entryFile").takeIf { it.isNotBlank() },
                    jsFileCount = sp.optInt("jsFileCount", 0),
                    dependencies = deps,
                    scriptRole = sp.optString("scriptRole", "SCRIPT"),
                    playerAbilityFileCount = sp.optInt("playerAbilityFileCount", 0),
                    objectOnlyFileCount = sp.optInt("objectOnlyFileCount", 0),
                )
            }
            val scriptWarningsArr = scriptObj.optJSONArray("warnings") ?: JSONArray()
            val scriptWarnings = (0 until scriptWarningsArr.length()).map { scriptWarningsArr.optString(it) }

            val fixesArr = root.optJSONArray("plannedFixes") ?: JSONArray()
            val plannedFixes = (0 until fixesArr.length()).map { fi ->
                val fObj = fixesArr.getJSONObject(fi)
                PlannedFixUi(
                    id = fObj.getString("id"),
                    category = fObj.optString("category", "Compatibility"),
                    title = fObj.optString("title", ""),
                    description = fObj.optString("description", ""),
                    affectedCount = fObj.optInt("affectedCount", 1),
                    enabled = fObj.optBoolean("enabledByDefault", true),
                )
            }

            val warnArr = root.optJSONArray("warnings") ?: JSONArray()
            val warnings = (0 until warnArr.length()).map { warnArr.optString(it) }.filter { it.isNotBlank() }

            val recOrderArr = root.optJSONArray("recommendedPackOrder")
            val recommendedOrder = if (recOrderArr != null && recOrderArr.length() == updatedPacks.size) {
                (0 until recOrderArr.length()).map { recOrderArr.optInt(it, -1) }
                    .takeIf { list -> list.all { it in updatedPacks.indices } && list.toSet().size == updatedPacks.size }
            } else {
                null
            }
            val insightsArr = root.optJSONArray("smartInsights") ?: JSONArray()
            val smartInsights = (0 until insightsArr.length()).map { insightsArr.optString(it) }.filter { it.isNotBlank() }

            val report = PreflightReportUi(
                bundleScenario = BundleScenario.fromWireKey(root.optString("bundleScenario", "MIXED_BUNDLE")),
                totalCompressedBytes = root.optLong("totalCompressedBytes", 0L),
                totalUncompressedBytes = root.optLong("totalUncompressedBytes", 0L),
                highestEngineVersion = highestEng,
                autoDedupedCount = root.optInt("autoDedupedCount", 0),
                fileConflicts = fileConflicts,
                idConflicts = idConflicts,
                scriptPacks = scriptPacks,
                hasMajorScriptMismatch = scriptObj.optBoolean("hasMajorMismatch", false),
                hasMinorScriptDifference = scriptObj.optBoolean("hasMinorDifference", false),
                scriptWarnings = scriptWarnings,
                plannedFixes = plannedFixes,
                warnings = warnings,
                compatibleCount = root.optInt("compatibleCount", updatedPacks.size),
                autoFixableCount = root.optInt("autoFixableCount", plannedFixes.size),
                needsChoiceCount = root.optInt("needsChoiceCount", 0),
                compatibilityScore = root.optInt("compatibilityScore", 100).coerceIn(0, 100),
                smartInsights = smartInsights,
                recommendedPackOrder = recommendedOrder,
                recommendedOrderReason = root.optString("recommendedOrderReason", ""),
            )
            return ParsedPreflightBundle(updatedPacks = updatedPacks, report = report)
        }

        fun parseMergeReportJson(
            rawJson: String,
            savedUri: Uri,
            savedFileName: String,
            savedFolderLabel: String,
        ): MergeReportUi {
            val root = JSONObject(rawJson)
            fun strList(key: String): List<String> {
                val arr = root.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            }
            return MergeReportUi(
                savedUri = savedUri,
                savedFileName = savedFileName,
                savedFolderLabel = savedFolderLabel,
                packsMerged = root.optInt("packsMerged", 0),
                mergedJsonCount = root.optInt("mergedJsonCount", 0),
                deepMergedRegistries = strList("deepMergedRegistries"),
                textureWinnersChosen = root.optInt("textureWinnersChosen", 0),
                soundWinnersChosen = root.optInt("soundWinnersChosen", 0),
                idWinnersChosen = root.optInt("idWinnersChosen", 0),
                renamedConflictsCount = root.optInt("renamedConflictsCount", 0),
                skippedConflictsCount = root.optInt("skippedConflictsCount", 0),
                autoDedupedCount = root.optInt("autoDedupedCount", 0),
                appliedAutoFixes = strList("appliedAutoFixes"),
                warnings = strList("warnings"),
                scriptBarrelGenerated = root.optBoolean("scriptBarrelGenerated", false),
                scriptIsolationMode = root.optString("scriptIsolationMode", "NONE"),
                tickFunctionsMerged = root.optInt("tickFunctionsMerged", 0),
                atlasIconsSeparated = root.optInt("atlasIconsSeparated", 0),
                mcfunctionsPatched = root.optInt("mcfunctionsPatched", 0),
                healedScriptDeps = strList("healedScriptDeps"),
                legacyScriptsModernized = root.optInt("legacyScriptsModernized", 0),
                recipesDeduplicated = root.optInt("recipesDeduplicated", 0),
                soundDefsRepaired = root.optInt("soundDefsRepaired", 0),
                uiDefsRepaired = root.optInt("uiDefsRepaired", 0),
                jsoncSanitizedCount = root.optInt("jsoncSanitizedCount", 0),
                hasBehaviorPack = root.optBoolean("hasBehaviorPack", false),
                hasResourcePack = root.optBoolean("hasResourcePack", false),
                writtenEntryCount = root.optInt("writtenEntryCount", 0),
                outputSizeBytes = root.optLong("outputSizeBytes", 0L),
            )
        }
    }
}
