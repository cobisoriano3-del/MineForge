package com.example.data

import android.net.Uri
import com.example.model.DownloadSection
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

object DownloadClassifier {

    /**
     * Determines the target subfolder category for a download before writing it to storage.
     * Note: Scripts are treated as Addons per app design (no separate Scripts folder).
     */
    fun classifyDownload(
        fileName: String,
        refererUrl: String? = null,
        downloadUrl: String? = null,
    ): DownloadSection? {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)

        // 1. Unambiguous Minecraft Bedrock file extensions
        when (ext) {
            "mcworld", "mctemplate", "mcproject" -> return DownloadSection.MAPS_WORLDS
            "mcskin" -> return DownloadSection.SKINS
            "mcaddon" -> return DownloadSection.ADDONS
        }

        // 2. Source page URL path hints (captures MCPEDL / CurseForge categories reliably)
        classifyFromUrl(refererUrl)?.let { return it }
        classifyFromUrl(downloadUrl)?.let { return it }

        // 3. Filename keyword hints (helps for .mcpack and .zip from third-party hosts like MediaFire)
        classifyFromFileName(fileName)?.let { return it }

        // 4. Ambiguous extension fallbacks
        return when (ext) {
            "mcpack" -> DownloadSection.TEXTURE_PACKS
            "js", "ts" -> DownloadSection.ADDONS
            "png" -> DownloadSection.SKINS
            else -> null
        }
    }

    /**
     * Lightweight fallback classification for files placed directly in the root download folder.
     */
    fun classifyExistingFile(fileName: String): DownloadSection? {
        return classifyDownload(fileName = fileName, refererUrl = null, downloadUrl = null)
    }

    /**
     * Returns true when a file's extension could represent multiple Bedrock pack types
     * (e.g., .mcpack or .zip) so inspecting manifest.json can disambiguate it.
     */
    fun shouldPeekManifest(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext == "mcpack" || ext == "zip"
    }

    /**
     * Scans a zip-formatted pack stream for manifest.json (bounded entries/bytes)
     * to determine the true Bedrock category from modules[].type.
     */
    fun classifyFromZipManifest(inputStream: InputStream): DownloadSection? {
        return try {
            ZipInputStream(inputStream).use { zis ->
                var entriesScanned = 0
                while (entriesScanned < MAX_ZIP_ENTRIES) {
                    val entry = zis.nextEntry ?: break
                    entriesScanned++
                    if (entry.isDirectory) continue
                    val entryName = entry.name.replace('\\', '/').lowercase(Locale.US)
                    val isRootManifest = entryName == "manifest.json"
                    val isShallowManifest = entryName.endsWith("/manifest.json") &&
                        entryName.count { it == '/' } == 1
                    if (isRootManifest || isShallowManifest) {
                        val jsonText = readBoundedUtf8(zis, MAX_MANIFEST_BYTES)
                        classifyFromManifestJson(jsonText)?.let { return it }
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun classifyFromManifestJson(jsonText: String): DownloadSection? {
        return runCatching {
            val root = JSONObject(jsonText)
            val modules = root.optJSONArray("modules") ?: return@runCatching null
            var sawResources = false
            for (i in 0 until modules.length()) {
                val type = modules.optJSONObject(i)?.optString("type")?.lowercase(Locale.US).orEmpty()
                when (type) {
                    "world_template" -> return@runCatching DownloadSection.MAPS_WORLDS
                    "skin_pack" -> return@runCatching DownloadSection.SKINS
                    "data", "script", "javascript" -> return@runCatching DownloadSection.ADDONS
                    "resources" -> sawResources = true
                }
            }
            if (sawResources) DownloadSection.TEXTURE_PACKS else null
        }.getOrNull()
    }

    private fun classifyFromUrl(rawUrl: String?): DownloadSection? {
        if (rawUrl.isNullOrBlank()) return null
        val path = runCatching {
            Uri.parse(rawUrl).path?.lowercase(Locale.US)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null

        return when {
            path.contains("/skins/") || path.contains("/skin-packs/") || path.contains("-skin") ->
                DownloadSection.SKINS
            path.contains("/maps/") || path.contains("/worlds/") || path.contains("/world-templates/") ->
                DownloadSection.MAPS_WORLDS
            path.contains("/texture-packs/") || path.contains("/resource-packs/") || path.contains("/shaders/") ->
                DownloadSection.TEXTURE_PACKS
            path.contains("/addons/") || path.contains("/addon/") || path.contains("/mods/") ||
                path.contains("/scripts/") || path.contains("/behavior-packs/") || path.contains("/data-packs/") ->
                DownloadSection.ADDONS
            else -> null
        }
    }

    private fun classifyFromFileName(fileName: String): DownloadSection? {
        val stem = fileName.substringBeforeLast('.').lowercase(Locale.US)
        val tokens = stem.split(Regex("""[\s_\-.\[\]()]+""")).filter { it.isNotBlank() }.toSet()
        return when {
            tokens.any { it in SKIN_KEYWORDS } -> DownloadSection.SKINS
            tokens.any { it in MAP_KEYWORDS } -> DownloadSection.MAPS_WORLDS
            tokens.any { it in TEXTURE_KEYWORDS } -> DownloadSection.TEXTURE_PACKS
            tokens.any { it in ADDON_KEYWORDS } -> DownloadSection.ADDONS
            else -> null
        }
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
        val buffer = ByteArray(4096)
        val out = ByteArrayOutputStream()
        while (out.size() < maxBytes) {
            val remaining = maxBytes - out.size()
            val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private const val MAX_ZIP_ENTRIES = 64
    private const val MAX_MANIFEST_BYTES = 64 * 1024

    private val SKIN_KEYWORDS = setOf("skin", "skins", "skinpack")
    private val MAP_KEYWORDS = setOf("map", "maps", "world", "worlds", "skyblock", "parkour", "template")
    private val TEXTURE_KEYWORDS = setOf("texture", "textures", "resource", "resources", "shader", "shaders", "rtx", "ui", "rp")
    private val ADDON_KEYWORDS = setOf("addon", "addons", "mod", "mods", "behavior", "behaviour", "bp", "script", "scripts")
}
