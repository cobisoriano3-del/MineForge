package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.DownloadClassifier
import com.example.data.PreferencesRepository
import com.example.data.SafFolderRepository
import com.example.merger.MergerCoordinator
import com.example.merger.MergerUiState
import com.example.merger.SelectedPackItem
import com.example.model.DownloadSection
import com.example.model.PackType
import com.example.model.SiteSource
import com.example.network.AdBlockFilter
import com.example.network.DownloadEngine
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MCForgeCoreTest {

    @Test
    fun adBlockFilter_blocksKnownAdHostsAndAllowsCoreSites() {
        assertTrue(AdBlockFilter.shouldBlock(Uri.parse("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js")))
        assertTrue(AdBlockFilter.shouldBlock(Uri.parse("https://cdn.popads.net/pop.js")))
        assertTrue(AdBlockFilter.shouldBlock(Uri.parse("https://ads.doubleclick.net/gampad/ads")))

        assertFalse(AdBlockFilter.shouldBlock(Uri.parse("https://mcpedl.com/")))
        assertFalse(AdBlockFilter.shouldBlock(Uri.parse("https://www.curseforge.com/minecraft-bedrock/addons")))
        assertFalse(AdBlockFilter.shouldBlock(Uri.parse("https://mediafilez.forgecdn.net/files/123/456/pack.mcaddon")))
        assertFalse(AdBlockFilter.shouldBlock(Uri.parse("https://challenges.cloudflare.com/turnstile/v0/api.js")))
    }

    @Test
    fun safRepository_sanitizesAndDeduplicatesFilenames() {
        assertEquals("my_cool_pack.mcaddon", SafFolderRepository.sanitizeFileName("my/cool:pack.mcaddon"))
        assertEquals("mcforge_pack.mcaddon", SafFolderRepository.sanitizeFileName("   ...  "))

        val existing = setOf("shader.mcpack", "shader (1).mcpack")
        assertEquals("shader (2).mcpack", SafFolderRepository.resolveUniqueName("shader.mcpack", existing))
        assertEquals("world.mcworld", SafFolderRepository.resolveUniqueName("world.mcworld", existing))
    }

    @Test
    fun downloadEngine_extractsRfc5987AndPlainFilenames() {
        assertEquals(
            "Better Skies.mcpack",
            DownloadEngine.extractBestFileName(
                url = "https://example.com/download?id=42",
                contentDisposition = "attachment; filename*=UTF-8''Better%20Skies.mcpack",
                mimeType = "application/octet-stream",
            ),
        )
        assertEquals(
            "RealismCraft.mcworld",
            DownloadEngine.extractBestFileName(
                url = "https://mediafilez.forgecdn.net/files/1/2/RealismCraft.mcworld",
                contentDisposition = null,
                mimeType = "application/octet-stream",
            ),
        )
        assertTrue(DownloadEngine.isLikelyDownloadUrl("https://example.com/files/pack.mcaddon?token=abc"))
        assertFalse(DownloadEngine.isLikelyDownloadUrl("https://mcpedl.com/awesome-addon/"))
    }

    @Test
    fun downloadEngine_detectsUnexpectedHtmlResponsesForPacks() {
        assertTrue(
            DownloadEngine.isUnexpectedHtmlPage(
                fileName = "cool_addon.mcaddon",
                mimeType = "text/html; charset=utf-8",
                contentDisposition = null,
            ),
        )
        assertFalse(
            DownloadEngine.isUnexpectedHtmlPage(
                fileName = "cool_addon.mcaddon",
                mimeType = "application/octet-stream",
                contentDisposition = "attachment; filename=cool_addon.mcaddon",
            ),
        )
        assertFalse(
            DownloadEngine.isUnexpectedHtmlPage(
                fileName = "cool_addon.mcaddon",
                mimeType = "text/html",
                contentDisposition = "attachment; filename=cool_addon.mcaddon",
            ),
        )
    }

    @Test
    fun preferencesRepository_persistsAppStateAndDownloadMetadata() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)

        repo.saveDownloadFolder("content://com.android.externalstorage.documents/tree/primary%3AMCForge", "MCForge")
        repo.setAdBlockerEnabled(false)
        repo.saveBlockedRequestsCount(42)
        repo.saveActiveSite(SiteSource.CURSEFORGE.name)
        repo.saveLastUrl(isMcpedl = true, url = "https://mcpedl.com/cool-addon/")
        repo.saveLastUrl(isMcpedl = false, url = "https://www.curseforge.com/minecraft-bedrock/addons")
        val total = repo.recordDownloadSaved("cool_addon.mcaddon", 123456789L)

        val saved = repo.preferencesFlow.first()
        assertEquals("MCForge", saved.folderName)
        assertEquals("content://com.android.externalstorage.documents/tree/primary%3AMCForge", saved.folderUri)
        assertFalse(saved.adBlockerEnabled)
        assertEquals(42, saved.blockedRequestsCount)
        assertEquals(SiteSource.CURSEFORGE.name, saved.activeSiteName)
        assertEquals("https://mcpedl.com/cool-addon/", saved.mcpedlLastUrl)
        assertEquals("https://www.curseforge.com/minecraft-bedrock/addons", saved.curseForgeLastUrl)
        assertEquals(total, saved.totalDownloadsSaved)
        assertEquals("cool_addon.mcaddon", saved.lastSavedFileName)
        assertEquals(123456789L, saved.lastSavedAtMs)

        repo.resetLastUrls()
        val afterReset = repo.preferencesFlow.first()
        assertNull(afterReset.mcpedlLastUrl)
        assertNull(afterReset.curseForgeLastUrl)
        assertEquals("MCForge", afterReset.folderName)
    }

    @Test
    fun downloadClassifier_routesPacksAndScriptsToExpectedSubfolders() {
        assertEquals(
            listOf("All", "Addons", "Texture Packs", "Skins", "Maps/Worlds"),
            DownloadSection.entries.map { it.label },
        )
        assertEquals(DownloadSection.ADDONS, DownloadClassifier.classifyDownload("cool.mcaddon"))
        assertEquals(DownloadSection.MAPS_WORLDS, DownloadClassifier.classifyDownload("city.mcworld"))
        assertEquals(DownloadSection.MAPS_WORLDS, DownloadClassifier.classifyDownload("sky.mctemplate"))
        assertEquals(DownloadSection.SKINS, DownloadClassifier.classifyDownload("hero.mcskin"))
        assertEquals(DownloadSection.TEXTURE_PACKS, DownloadClassifier.classifyDownload("vanilla.mcpack"))

        // Scripts route into Addons (no separate Scripts section)
        assertEquals(
            DownloadSection.ADDONS,
            DownloadClassifier.classifyDownload(
                fileName = "helper.zip",
                refererUrl = "https://mcpedl.com/scripts/super-helper/",
            ),
        )
        assertEquals(
            DownloadSection.TEXTURE_PACKS,
            DownloadClassifier.classifyDownload(
                fileName = "pack.zip",
                refererUrl = "https://www.curseforge.com/minecraft-bedrock/texture-packs/fresh-ui",
            ),
        )
        assertEquals(
            DownloadSection.SKINS,
            DownloadClassifier.classifyDownload(
                fileName = "bundle.mcpack",
                refererUrl = "https://mcpedl.com/skins/anime-pack/",
            ),
        )
        assertEquals(
            DownloadSection.MAPS_WORLDS,
            DownloadClassifier.classifyDownload("survival_skyblock_v2.zip"),
        )
        assertNull(DownloadClassifier.classifyDownload("random_archive.zip"))

        // manifest.json disambiguation
        val skinManifest = """{"modules":[{"type":"skin_pack","version":[1,0,0]}]}"""
        val addonManifest = """{"modules":[{"type":"resources"},{"type":"data"},{"type":"script"}]}"""
        val rpManifest = """{"modules":[{"type":"resources"}]}"""
        val worldManifest = """{"modules":[{"type":"world_template"}]}"""
        assertEquals(DownloadSection.SKINS, DownloadClassifier.classifyFromManifestJson(skinManifest))
        assertEquals(DownloadSection.ADDONS, DownloadClassifier.classifyFromManifestJson(addonManifest))
        assertEquals(DownloadSection.TEXTURE_PACKS, DownloadClassifier.classifyFromManifestJson(rpManifest))
        assertEquals(DownloadSection.MAPS_WORLDS, DownloadClassifier.classifyFromManifestJson(worldManifest))
    }

    @Test
    fun formatUtils_resolvesSearchQueriesAndUrls() {
        assertEquals(
            "https://mcpedl.com/?s=vibrant%20visuals",
            FormatUtils.resolveSearchOrUrl("vibrant visuals", SiteSource.MCPEDL),
        )
        assertEquals(
            "https://www.curseforge.com/minecraft-bedrock/search?page=1&pageSize=20&sortBy=relevancy&search=dynamic%20lights",
            FormatUtils.resolveSearchOrUrl("dynamic lights", SiteSource.CURSEFORGE),
        )
        assertEquals(
            "https://mcpedl.com/test",
            FormatUtils.resolveSearchOrUrl("http://mcpedl.com/test", SiteSource.MCPEDL),
        )
        assertEquals("1.5 MB", FormatUtils.formatBytes(1_572_864L))
    }

    @Test
    fun mergerCoordinator_buildsCleanNamesAndParsesPreflightAndConfig() {
        val packs = listOf(
            SelectedPackItem(
                id = "1",
                uri = Uri.parse("content://test/a"),
                name = "Dragon Knight.mcaddon",
                extension = "mcaddon",
                packType = PackType.MCADDON,
                sizeBytes = 20L * 1024L * 1024L,
            ),
            SelectedPackItem(
                id = "2",
                uri = Uri.parse("content://test/b"),
                name = "Magic Weapons.mcpack",
                extension = "mcpack",
                packType = PackType.MCPACK,
                sizeBytes = 20L * 1024L * 1024L,
            ),
        )

        val autoName = MergerCoordinator.buildAutoMergedFileName(packs)
        assertTrue(autoName.contains("Dragon_Knight"))
        assertTrue(autoName.contains("Magic_Weapons"))
        assertEquals("My_Merged_Pack", MergerCoordinator.sanitizeOutputAddonBaseName("  My/Merged_Pack.mcaddon "))

        // Combined ~40MB * 2.4x estimate = ~96MB > 80MB advisory
        val initialState = MergerUiState(selectedPacks = packs)
        assertTrue(initialState.exceedsMemoryAdvisory)
        assertTrue(initialState.canStartScan)
        assertTrue(initialState.makeCompatibleEnabled)

        val preflightJson = """
            {
              "packs": [
                {"packIndex":0,"detectedType":"Add-on (BP + RP)","subpackCount":2,"minEngineVersion":[1,20,80],"scriptDependencies":["@minecraft/server@1.9.0"]},
                {"packIndex":1,"detectedType":"Behavior Pack","subpackCount":1,"minEngineVersion":[1,21,40],"scriptDependencies":["@minecraft/server@1.11.0"]}
              ],
              "totalCompressedBytes": 41943040,
              "totalUncompressedBytes": 62914560,
              "highestEngineVersion": [1, 21, 40],
              "autoDedupedCount": 3,
              "fileConflicts": [
                {
                  "conflictId": "RP::textures/items/sword.png",
                  "scope": "RP",
                  "relativePath": "textures/items/sword.png",
                  "category": "texture",
                  "candidates": [
                    {"packIndex":0,"packName":"Dragon Knight.mcaddon","sizeBytes":512},
                    {"packIndex":1,"packName":"Magic Weapons.mcpack","sizeBytes":768}
                  ]
                }
              ],
              "idConflicts": [
                {
                  "conflictId": "BP::item::demo:ruby_sword",
                  "scope": "BP",
                  "kind": "item",
                  "identifier": "demo:ruby_sword",
                  "candidates": [
                    {"packIndex":0,"packName":"Dragon Knight.mcaddon","relPath":"items/ruby_sword.json"},
                    {"packIndex":1,"packName":"Magic Weapons.mcpack","relPath":"items/ruby_sword.json"}
                  ]
                }
              ],
              "scriptAnalysis": {
                "scriptPackCount": 2,
                "hasMajorMismatch": false,
                "hasMinorDifference": true,
                "warnings": ["Minor version diff"],
                "packs": []
              },
              "plannedFixes": [
                {"id":"MANIFEST_UUID_LINK","category":"Manifest","title":"Regenerate UUID","description":"desc","affectedCount":2,"enabledByDefault":true},
                {"id":"PLAYER_VANILLA_MERGE","category":"Vanilla","title":"Merge player.json","description":"desc","affectedCount":2,"enabledByDefault":true}
              ],
              "warnings": [],
              "compatibleCount": 2,
              "autoFixableCount": 2,
              "needsChoiceCount": 2
            }
        """.trimIndent()

        val parsed = MergerCoordinator.parsePreflightResult(preflightJson, packs)
        assertEquals(listOf(1, 21, 40), parsed.report.highestEngineVersion)
        assertEquals(3, parsed.report.autoDedupedCount)
        assertEquals("PACK:0", parsed.report.fileConflicts.first().resolution)
        assertEquals("AUTO_PREFIX", parsed.report.idConflicts.first().resolution)
        assertEquals(2, parsed.report.plannedFixes.size)
        assertEquals("Add-on (BP + RP)", parsed.updatedPacks[0].detectedRole)

        val configEnabled = MergerCoordinator.buildExecuteConfigJson(
            outputPackName = "MergedPack",
            packCount = 2,
            targetEngineVersion = parsed.report.highestEngineVersion,
            makeCompatibleEnabled = true,
            plannedFixes = parsed.report.plannedFixes,
            fileConflicts = parsed.report.fileConflicts,
            idConflicts = parsed.report.idConflicts,
            scriptResolution = "ISOLATE_BARREL",
        )
        assertEquals(2, configEnabled.getJSONArray("enabledFixIds").length())
        assertEquals("AUTO_PREFIX", configEnabled.getJSONObject("idResolutions").getString("BP::item::demo:ruby_sword"))

        val configDisabled = MergerCoordinator.buildExecuteConfigJson(
            outputPackName = "MergedPack",
            packCount = 2,
            targetEngineVersion = parsed.report.highestEngineVersion,
            makeCompatibleEnabled = false,
            plannedFixes = parsed.report.plannedFixes,
            fileConflicts = parsed.report.fileConflicts,
            idConflicts = parsed.report.idConflicts,
            scriptResolution = "SKIP_SCRIPTS",
        )
        assertEquals(0, configDisabled.getJSONArray("enabledFixIds").length())

        val mergeReport = MergerCoordinator.parseMergeReportJson(
            rawJson = """
                {
                  "packsMerged": 2,
                  "mergedJsonCount": 5,
                  "deepMergedRegistries": ["texts/en_US.lang", "blocks.json"],
                  "textureWinnersChosen": 1,
                  "idWinnersChosen": 1,
                  "renamedConflictsCount": 1,
                  "skippedConflictsCount": 0,
                  "autoDedupedCount": 3,
                  "appliedAutoFixes": ["MANIFEST_UUID_LINK", "SCRIPT_ISOLATE_BARREL"],
                  "warnings": [],
                  "scriptBarrelGenerated": true,
                  "hasBehaviorPack": true,
                  "hasResourcePack": true,
                  "writtenEntryCount": 18,
                  "outputSizeBytes": 4096
                }
            """.trimIndent(),
            savedUri = Uri.parse("content://test/merged.mcaddon"),
            savedFileName = "MergedPack.mcaddon",
            savedFolderLabel = "Downloads / Addons",
        )
        assertEquals(2, mergeReport.packsMerged)
        assertEquals(5, mergeReport.mergedJsonCount)
        assertTrue(mergeReport.scriptBarrelGenerated)
        assertEquals(listOf("texts/en_US.lang", "blocks.json"), mergeReport.deepMergedRegistries)
        assertEquals(4096L, mergeReport.outputSizeBytes)
    }

    @Test
    fun mergerCoordinator_supportsLayerOptionsScenariosAndSoundReport() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SafFolderRepository(context)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val coordinator = MergerCoordinator(context, repo, scope)

        val uriA = Uri.parse("content://test/mod_a.mcaddon")
        val uriB = Uri.parse("content://test/tex_b.mcpack")
        val packs = listOf(
            SelectedPackItem(
                id = "a",
                uri = uriA,
                name = "ModA.mcaddon",
                extension = "mcaddon",
                packType = PackType.MCADDON,
                sizeBytes = 1024L,
            ),
            SelectedPackItem(
                id = "b",
                uri = uriB,
                name = "TexB.mcpack",
                extension = "mcpack",
                packType = PackType.MCPACK,
                sizeBytes = 1024L,
            ),
        )

        val preflightJson = """
            {
              "bundleScenario": "TEXTURE_PLUS_MOD",
              "packs": [
                {
                  "packIndex":0,
                  "detectedType":"Add-on + Texture Mix",
                  "detectedOptions":["MOD_OBJECTS","WORLD_TEXTURES","TEXTURES","ANIMATIONS","SCRIPT"],
                  "subpackCount":2,
                  "minEngineVersion":[1,21,60],
                  "scriptDependencies":["@minecraft/server@1.11.0"]
                },
                {
                  "packIndex":1,
                  "detectedType":"Animations + Textures",
                  "detectedOptions":["TEXTURES","ANIMATIONS","SOUNDS"],
                  "subpackCount":1,
                  "minEngineVersion":[1,21,0],
                  "scriptDependencies":[]
                }
              ],
              "totalCompressedBytes": 2048,
              "totalUncompressedBytes": 4096,
              "highestEngineVersion": [1, 21, 60],
              "autoDedupedCount": 1,
              "fileConflicts": [
                {
                  "conflictId": "RP::textures/items/diamond_sword.png",
                  "scope": "RP",
                  "relativePath": "textures/items/diamond_sword.png",
                  "category": "texture",
                  "sourceLayer": "TEXTURES",
                  "candidates": [
                    {"packIndex":0,"packName":"ModA.mcaddon","sizeBytes":256,"sourceLayer":"TEXTURES"},
                    {"packIndex":1,"packName":"TexB.mcpack","sizeBytes":512,"sourceLayer":"TEXTURES"}
                  ]
                },
                {
                  "conflictId": "RP::sound_def::mob.cow.say",
                  "scope": "RP",
                  "relativePath": "Sound: mob.cow.say",
                  "category": "sound_key",
                  "sourceLayer": "SOUNDS",
                  "candidates": [
                    {"packIndex":0,"packName":"ModA.mcaddon","sizeBytes":64,"sourceLayer":"SOUNDS"},
                    {"packIndex":1,"packName":"TexB.mcpack","sizeBytes":80,"sourceLayer":"SOUNDS"}
                  ]
                }
              ],
              "idConflicts": [],
              "scriptAnalysis": {
                "scriptPackCount": 1,
                "hasMajorMismatch": false,
                "hasMinorDifference": false,
                "warnings": [],
                "packs": [
                  {"packIndex":0,"packName":"ModA.mcaddon","entryFile":"scripts/main.js","jsFileCount":1,"dependencies":[]}
                ]
              },
              "plannedFixes": [],
              "warnings": [],
              "compatibleCount": 2,
              "autoFixableCount": 1,
              "needsChoiceCount": 2
            }
        """.trimIndent()

        val parsed = MergerCoordinator.parsePreflightResult(preflightJson, packs)
        assertEquals(com.example.merger.BundleScenario.TEXTURE_PLUS_MOD, parsed.report.bundleScenario)
        assertEquals(
            listOf(
                com.example.merger.PackOptionLayer.MOD_OBJECTS,
                com.example.merger.PackOptionLayer.WORLD_TEXTURES,
                com.example.merger.PackOptionLayer.TEXTURES,
                com.example.merger.PackOptionLayer.ANIMATIONS,
                com.example.merger.PackOptionLayer.SCRIPT,
            ),
            parsed.updatedPacks[0].detectedOptions,
        )
        assertEquals(parsed.updatedPacks[0].detectedOptions.toSet(), parsed.updatedPacks[0].keptOptions)

        // When Pack 1 unchecks SOUNDS, sound conflict disappears from activeFileConflicts
        val pack1NoSound = parsed.updatedPacks[1].copy(
            keptOptions = setOf(
                com.example.merger.PackOptionLayer.TEXTURES,
                com.example.merger.PackOptionLayer.ANIMATIONS,
            ),
        )
        val filteredFiles = parsed.report.activeFileConflicts(listOf(parsed.updatedPacks[0], pack1NoSound))
        assertEquals(1, filteredFiles.size)
        assertEquals("RP::textures/items/diamond_sword.png", filteredFiles.first().conflictId)

        // Unchecking SCRIPT hides pack from activeScriptPacks
        val pack0NoScript = parsed.updatedPacks[0].copy(
            keptOptions = setOf(com.example.merger.PackOptionLayer.MOD_OBJECTS),
        )
        assertTrue(parsed.report.activeScriptPacks(listOf(pack0NoScript, pack1NoSound)).isEmpty())

        val cfg = MergerCoordinator.buildExecuteConfigJson(
            outputPackName = "MergedCustom",
            packCount = 2,
            targetEngineVersion = listOf(1, 21, 60),
            makeCompatibleEnabled = true,
            plannedFixes = emptyList(),
            fileConflicts = parsed.report.fileConflicts,
            idConflicts = emptyList(),
            scriptResolution = "ISOLATE_BARREL",
            selectedPacks = listOf(pack0NoScript, pack1NoSound),
        )
        val packKept = cfg.getJSONObject("packKeptOptions")
        assertEquals("[\"MOD_OBJECTS\"]", packKept.getJSONArray("0").toString())

        val soundReport = MergerCoordinator.parseMergeReportJson(
            rawJson = """
                {
                  "packsMerged": 2,
                  "mergedJsonCount": 2,
                  "deepMergedRegistries": ["item_catalog/crafting_item_catalog.json"],
                  "textureWinnersChosen": 1,
                  "soundWinnersChosen": 2,
                  "idWinnersChosen": 0,
                  "renamedConflictsCount": 0,
                  "skippedConflictsCount": 0,
                  "autoDedupedCount": 0,
                  "appliedAutoFixes": ["CRAFTING_CATALOG_MERGE"],
                  "warnings": [],
                  "scriptBarrelGenerated": false,
                  "hasBehaviorPack": true,
                  "hasResourcePack": true,
                  "writtenEntryCount": 10,
                  "outputSizeBytes": 2048
                }
            """.trimIndent(),
            savedUri = Uri.parse("content://test/out.mcaddon"),
            savedFileName = "MergedCustom.mcaddon",
            savedFolderLabel = "Downloads / Addons",
        )
        assertEquals(2, soundReport.soundWinnersChosen)
        assertEquals(listOf("item_catalog/crafting_item_catalog.json"), soundReport.deepMergedRegistries)
        coordinator.destroy()
    }

    @Test
    fun mergerCoordinator_supportsPlayerAbilityScriptAndMovementSplit() {
        assertEquals(
            "Player Ability Movements (Script)",
            com.example.merger.PackOptionLayer.PLAYER_ABILITY_SCRIPT.label,
        )
        assertEquals(
            com.example.merger.PackOptionLayer.PLAYER_ABILITY_SCRIPT,
            com.example.merger.PackOptionLayer.fromWireKey("PLAYER_ABILITY_SCRIPT"),
        )

        val packs = listOf(
            SelectedPackItem(
                id = "a",
                uri = Uri.parse("content://test/actions.mcpack"),
                name = "Actions.mcpack",
                extension = "mcpack",
                packType = PackType.MCPACK,
                sizeBytes = 1024L,
            ),
            SelectedPackItem(
                id = "b",
                uri = Uri.parse("content://test/skills.mcaddon"),
                name = "Skills.mcaddon",
                extension = "mcaddon",
                packType = PackType.MCADDON,
                sizeBytes = 1024L,
            ),
        )

        val preflightJson = """
            {
              "bundleScenario": "TEXTURE_PLUS_MOD",
              "packs": [
                {
                  "packIndex":0,
                  "detectedType":"Animation Pack",
                  "detectedOptions":["ANIMATIONS"],
                  "subpackCount":1,
                  "minEngineVersion":[1,21,0],
                  "scriptDependencies":[]
                },
                {
                  "packIndex":1,
                  "detectedType":"Add-on + Texture Mix",
                  "detectedOptions":["MOD_OBJECTS","ANIMATIONS","PLAYER_ABILITY_SCRIPT","SCRIPT"],
                  "subpackCount":2,
                  "minEngineVersion":[1,21,40],
                  "scriptDependencies":["@minecraft/server@1.11.0"]
                }
              ],
              "totalCompressedBytes": 2048,
              "totalUncompressedBytes": 4096,
              "highestEngineVersion": [1, 21, 40],
              "autoDedupedCount": 0,
              "fileConflicts": [
                {
                  "conflictId": "RP::entity/player.entity.json",
                  "scope": "RP",
                  "relativePath": "entity/player.entity.json",
                  "category": "vanilla_override",
                  "sourceLayer": "ANIMATIONS",
                  "candidates": [
                    {"packIndex":0,"packName":"Actions.mcpack","sizeBytes":200,"sourceLayer":"ANIMATIONS"},
                    {"packIndex":1,"packName":"Skills.mcaddon","sizeBytes":300,"sourceLayer":"ANIMATIONS"}
                  ]
                }
              ],
              "idConflicts": [],
              "scriptAnalysis": {
                "scriptPackCount": 1,
                "hasMajorMismatch": false,
                "hasMinorDifference": false,
                "warnings": [],
                "packs": [
                  {
                    "packIndex":1,
                    "packName":"Skills.mcaddon",
                    "entryFile":"scripts/main.js",
                    "jsFileCount":2,
                    "scriptRole":"MIXED_SCRIPTS",
                    "playerAbilityFileCount":1,
                    "objectOnlyFileCount":0,
                    "dependencies":[]
                  }
                ]
              },
              "plannedFixes": [],
              "warnings": [],
              "compatibleCount": 2,
              "autoFixableCount": 1,
              "needsChoiceCount": 1
            }
        """.trimIndent()

        val parsed = MergerCoordinator.parsePreflightResult(preflightJson, packs)
        assertTrue(parsed.report.fileConflicts.first().isPlayerMovementConflict)
        assertEquals("MIXED_SCRIPTS", parsed.report.scriptPacks.first().scriptRole)
        assertEquals(1, parsed.report.scriptPacks.first().playerAbilityFileCount)

        // Unchecking SCRIPT while keeping PLAYER_ABILITY_SCRIPT leaves the script pack active
        val pack1AbilityOnly = parsed.updatedPacks[1].copy(
            keptOptions = setOf(
                com.example.merger.PackOptionLayer.MOD_OBJECTS,
                com.example.merger.PackOptionLayer.PLAYER_ABILITY_SCRIPT,
            ),
        )
        assertEquals(1, parsed.report.activeScriptPacks(listOf(parsed.updatedPacks[0], pack1AbilityOnly)).size)

        // Unchecking BOTH SCRIPT and PLAYER_ABILITY_SCRIPT hides the mixed script pack
        val pack1NoScripts = parsed.updatedPacks[1].copy(
            keptOptions = setOf(com.example.merger.PackOptionLayer.MOD_OBJECTS),
        )
        assertTrue(parsed.report.activeScriptPacks(listOf(parsed.updatedPacks[0], pack1NoScripts)).isEmpty())
    }
}
