package com.example.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.example.model.DownloadSection
import com.example.model.DownloadedFile
import com.example.model.FolderInfo
import com.example.model.PackType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class SafFolderRepository(private val context: Context) {

    private val resolver = context.contentResolver

    fun persistTreePermission(treeUri: Uri): Result<FolderInfo> = runCatching {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(treeUri, flags)
        inspectFolder(treeUri.toString(), fallbackName = null)
            ?: error("Selected folder could not be accessed.")
    }

    fun inspectFolder(uriString: String?, fallbackName: String?): FolderInfo? {
        if (uriString.isNullOrBlank()) return null
        val treeUri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        val hasPermission = resolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
        }
        val (queriedName, queryOk) = if (hasPermission) {
            queryTreeDisplayName(treeUri)
        } else {
            null to false
        }
        val readablePath = formatReadablePath(treeUri)
        val displayName = queriedName?.takeIf { it.isNotBlank() }
            ?: fallbackName?.takeIf { it.isNotBlank() }
            ?: readablePath.substringAfterLast('/').trim().ifBlank { "MCForge Folder" }
        return FolderInfo(
            uriString = uriString,
            displayName = displayName,
            displayPath = readablePath,
            isAccessible = hasPermission && queryOk,
        )
    }

    private fun queryTreeDisplayName(treeUri: Uri): Pair<String?, Boolean> {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val docResult = resolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val name = if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                    name to true
                } else {
                    null to false
                }
            }
            if (docResult?.second == true) {
                docResult
            } else {
                // Some OEM/emulator document providers return an empty cursor on the root doc
                // while still allowing listing and creating files inside the tree.
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val canQueryChildren = resolver.query(
                    childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                    null,
                    null,
                    null,
                )?.use { true } ?: false
                null to canQueryChildren
            }
        } catch (_: SecurityException) {
            null to false
        } catch (_: IllegalArgumentException) {
            null to false
        } catch (_: Exception) {
            null to false
        }
    }

    fun queryDocumentDisplayName(documentUri: Uri): String? {
        return try {
            resolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun formatReadablePath(treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parts = docId.split(":", limit = 2)
            if (parts.size == 2) {
                val volume = parts[0]
                val subPath = parts[1].trim('/')
                val rootLabel = if (volume.equals("primary", ignoreCase = true)) {
                    "Internal Storage"
                } else {
                    "Storage ($volume)"
                }
                if (subPath.isBlank()) rootLabel else "$rootLabel / ${subPath.replace("/", " / ")}"
            } else {
                docId
            }
        } catch (_: Exception) {
            treeUri.lastPathSegment ?: "Selected Folder"
        }
    }

    suspend fun ensureCategoryFolders(treeUriString: String): Unit = withContext(Dispatchers.IO) {
        runCatching {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val existingDirs = queryChildDirectories(treeUri, rootDocId)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            DownloadSection.folderSections.forEach { section ->
                val folderName = section.folderName ?: return@forEach
                if (existingDirs.keys.none { it.equals(folderName, ignoreCase = true) }) {
                    runCatching {
                        DocumentsContract.createDocument(
                            resolver,
                            rootUri,
                            DocumentsContract.Document.MIME_TYPE_DIR,
                            folderName,
                        )
                    }
                }
            }
        }
    }

    suspend fun listFiles(treeUriString: String): Result<List<DownloadedFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val files = mutableListOf<DownloadedFile>()

            // 1. Scan root folder files + discover matching category subfolders
            val childDirs = mutableListOf<Triple<String, DownloadSection, String>>()
            queryDirectoryEntries(treeUri, rootDocId).forEach { entry ->
                if (entry.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val matchedSection = DownloadSection.fromFolderName(entry.name)
                    if (matchedSection != null) {
                        childDirs.add(Triple(entry.docId, matchedSection, entry.name))
                    }
                } else {
                    if (entry.name.startsWith(".") || entry.name.endsWith(".part")) return@forEach
                    val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
                    files.add(
                        DownloadedFile(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.docId),
                            name = entry.name,
                            extension = ext,
                            packType = PackType.fromExtension(ext),
                            mimeType = entry.mimeType,
                            sizeBytes = entry.sizeBytes,
                            lastModifiedMs = entry.lastModifiedMs,
                            section = DownloadClassifier.classifyExistingFile(entry.name),
                            subfolderName = null,
                        ),
                    )
                }
            }

            // 2. Scan each category subfolder (Addons, Texture Packs, Skins, Maps)
            childDirs.forEach { (dirDocId, section, actualFolderName) ->
                runCatching {
                    queryDirectoryEntries(treeUri, dirDocId).forEach { entry ->
                        if (entry.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) return@forEach
                        if (entry.name.startsWith(".") || entry.name.endsWith(".part")) return@forEach
                        val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
                        files.add(
                            DownloadedFile(
                                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.docId),
                                name = entry.name,
                                extension = ext,
                                packType = PackType.fromExtension(ext),
                                mimeType = entry.mimeType,
                                sizeBytes = entry.sizeBytes,
                                lastModifiedMs = entry.lastModifiedMs,
                                section = section,
                                subfolderName = actualFolderName,
                            ),
                        )
                    }
                }
            }

            files.distinctBy { it.uri.toString() }.sortedByDescending { it.lastModifiedMs }
        }
    }

    data class CreatedDocument(
        val uri: Uri,
        val fileName: String,
        val subfolderName: String?,
        val parentDocId: String,
    )

    fun createUniqueDocument(
        treeUriString: String,
        desiredFileName: String,
        mimeType: String,
        subfolderName: String? = null,
    ): CreatedDocument {
        val treeUri = Uri.parse(treeUriString)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)

        val (targetDocId, actualSubfolder) = if (!subfolderName.isNullOrBlank()) {
            val subDocId = runCatching {
                findOrCreateSubfolder(treeUri, rootDocId, subfolderName)
            }.getOrNull()
            if (subDocId != null) subDocId to subfolderName else rootDocId to null
        } else {
            rootDocId to null
        }

        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocId)
        val safeName = sanitizeFileName(desiredFileName)
        val existingNames = fetchExistingNames(treeUri, targetDocId)
        val finalName = resolveUniqueName(safeName, existingNames)

        val effectiveMime = resolveSafeMimeType(finalName, mimeType)
        val created = DocumentsContract.createDocument(resolver, parentUri, effectiveMime, finalName)
            ?: throw IllegalStateException("Could not create file in the selected folder.")
        val actualName = queryDocumentDisplayName(created)?.takeIf { it.isNotBlank() } ?: finalName
        return CreatedDocument(
            uri = created,
            fileName = actualName,
            subfolderName = actualSubfolder,
            parentDocId = targetDocId,
        )
    }

    fun moveDocumentToSubfolder(
        treeUriString: String,
        documentUri: Uri,
        sourceParentDocId: String,
        targetSubfolderName: String,
        fileName: String,
    ): Pair<Uri, String>? {
        return try {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val targetDocId = findOrCreateSubfolder(treeUri, rootDocId, targetSubfolderName) ?: return null
            if (targetDocId == sourceParentDocId) return documentUri to fileName

            // Skip move if a file with the same name already exists in the target subfolder
            val existingInTarget = fetchExistingNames(treeUri, targetDocId)
            if (fileName.lowercase(Locale.US) in existingInTarget) return null

            val sourceParentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, sourceParentDocId)
            val targetParentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocId)
            val movedUri = DocumentsContract.moveDocument(resolver, documentUri, sourceParentUri, targetParentUri)
                ?: return null
            val actualName = queryDocumentDisplayName(movedUri)?.takeIf { it.isNotBlank() } ?: fileName
            movedUri to actualName
        } catch (_: Exception) {
            null
        }
    }

    private data class DirEntry(
        val docId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    private fun queryDirectoryEntries(treeUri: Uri, parentDocId: String): List<DirEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val entries = mutableListOf<DirEntry>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            if (idIdx < 0 || nameIdx < 0) return@use

            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val mime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) {
                    cursor.getString(mimeIdx) ?: "application/octet-stream"
                } else {
                    "application/octet-stream"
                }
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                entries.add(DirEntry(docId, name, mime, size, lastMod))
            }
        }
        return entries
    }

    private fun queryChildDirectories(treeUri: Uri, parentDocId: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        runCatching {
            queryDirectoryEntries(treeUri, parentDocId).forEach { entry ->
                if (entry.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    result[entry.name] = entry.docId
                }
            }
        }
        return result
    }

    private fun findOrCreateSubfolder(treeUri: Uri, rootDocId: String, folderName: String): String? {
        val existingDirs = queryChildDirectories(treeUri, rootDocId)
        existingDirs.entries.firstOrNull { it.key.equals(folderName, ignoreCase = true) }?.let {
            return it.value
        }
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val created = DocumentsContract.createDocument(
            resolver,
            rootUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            folderName,
        ) ?: return null
        return runCatching { DocumentsContract.getDocumentId(created) }.getOrNull()
    }

    fun deleteDocument(documentUri: Uri): Boolean {
        return try {
            DocumentsContract.deleteDocument(resolver, documentUri)
        } catch (_: Exception) {
            false
        }
    }

    private fun fetchExistingNames(treeUri: Uri, parentDocId: String): Set<String> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val names = HashSet<String>()
        return try {
            resolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.let { names.add(it.lowercase(Locale.US)) }
                    }
                }
            }
            names
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun openWithMinecraft(file: DownloadedFile): OpenResult {
        val intentMime = minecraftIntentMime(file.extension, file.mimeType)
        val directIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(file.uri, intentMime)
            setPackage(MINECRAFT_PACKAGE)
            clipData = ClipData.newRawUri(file.name, file.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(directIntent)
            OpenResult.Opened
        } catch (_: ActivityNotFoundException) {
            // Fall back to system chooser so the user can import via another app if needed
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(file.uri, intentMime)
                clipData = ClipData.newRawUri(file.name, file.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(fallback, "Open ${file.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                context.startActivity(chooser)
                OpenResult.FallbackUsed("Minecraft not found — showing app chooser.")
            } catch (_: ActivityNotFoundException) {
                OpenResult.Failed("Minecraft is not installed on this device.")
            }
        } catch (_: Exception) {
            OpenResult.Failed("Could not open ${file.name} with Minecraft.")
        }
    }

    fun openWithFileManager(file: DownloadedFile): OpenResult {
        val intentMime = when (file.extension) {
            "zip", "mcaddon", "mcpack", "mcworld", "mctemplate" -> "application/zip"
            else -> file.mimeType.ifBlank { "*/*" }
        }
        val zArchiverPackages = listOf(ZARCHIVER_PACKAGE, ZARCHIVER_PRO_PACKAGE)
        for (pkg in zArchiverPackages) {
            val zIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(file.uri, intentMime)
                setPackage(pkg)
                clipData = ClipData.newRawUri(file.name, file.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(zIntent)
                return OpenResult.Opened
            } catch (_: ActivityNotFoundException) {
                // Try next package or chooser
            } catch (_: Exception) {
                // Continue to chooser
            }
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(file.uri, intentMime)
            clipData = ClipData.newRawUri(file.name, file.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(viewIntent, "Open with File Manager").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(chooser)
            OpenResult.Opened
        } catch (_: ActivityNotFoundException) {
            OpenResult.Failed("No file manager found to open this file.")
        } catch (_: Exception) {
            OpenResult.Failed("Could not launch file manager.")
        }
    }

    sealed class OpenResult {
        data object Opened : OpenResult()
        data class FallbackUsed(val message: String) : OpenResult()
        data class Failed(val message: String) : OpenResult()
    }

    companion object {
        private const val MINECRAFT_PACKAGE = "com.mojang.minecraftpe"
        private const val ZARCHIVER_PACKAGE = "ru.zdevs.zarchiver"
        private const val ZARCHIVER_PRO_PACKAGE = "ru.zdevs.zarchiver.pro"

        private val MINECRAFT_EXTENSIONS = setOf("mcaddon", "mcpack", "mcworld", "mctemplate", "mcskin", "mcproject")

        fun sanitizeFileName(raw: String): String {
            val cleaned = raw
                .replace('\\', '_')
                .replace('/', '_')
                .replace(Regex("""[<>:"|?*\u0000-\u001F]"""), "_")
                .trim()
                .trim('.')
            val collapsed = cleaned.replace(Regex("""\s+"""), " ")
            return when {
                collapsed.isBlank() -> "mcforge_pack.mcaddon"
                collapsed.length > 140 -> {
                    val ext = collapsed.substringAfterLast('.', "")
                    if (ext.isNotEmpty() && ext.length <= 12) {
                        "${collapsed.substring(0, 125)}.$ext"
                    } else {
                        collapsed.substring(0, 140)
                    }
                }
                else -> collapsed
            }
        }

        fun resolveUniqueName(desired: String, existingLowercase: Set<String>): String {
            if (desired.lowercase(Locale.US) !in existingLowercase) return desired
            val dotIndex = desired.lastIndexOf('.')
            val base = if (dotIndex > 0) desired.substring(0, dotIndex) else desired
            val ext = if (dotIndex > 0) desired.substring(dotIndex) else ""
            for (counter in 1..999) {
                val candidate = "$base ($counter)$ext"
                if (candidate.lowercase(Locale.US) !in existingLowercase) return candidate
            }
            return "${base}_${System.currentTimeMillis()}$ext"
        }

        private fun resolveSafeMimeType(fileName: String, hintedMime: String): String {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext in MINECRAFT_EXTENSIONS) return "application/octet-stream"
            if (ext == "zip") return "application/zip"
            val guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            return when {
                !guessed.isNullOrBlank() -> guessed
                hintedMime.isNotBlank() && hintedMime != "application/unknown" -> hintedMime
                else -> "application/octet-stream"
            }
        }

        private fun minecraftIntentMime(ext: String, fallbackMime: String): String {
            return if (ext in MINECRAFT_EXTENSIONS) {
                "application/octet-stream"
            } else {
                fallbackMime.ifBlank { "*/*" }
            }
        }
    }
}
