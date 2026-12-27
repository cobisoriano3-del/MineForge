package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.DownloadClassifier
import com.example.data.PreferencesRepository
import com.example.data.SafFolderRepository
import com.example.model.DownloadSection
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
}
