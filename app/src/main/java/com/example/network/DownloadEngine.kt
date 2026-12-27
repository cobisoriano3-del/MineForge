package com.example.network

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import com.example.data.DownloadClassifier
import com.example.data.SafFolderRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

class DownloadEngine(
    private val context: Context,
    private val safRepository: SafFolderRepository,
) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .cookieJar(WebViewCookieJar())
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    data class ProgressUpdate(
        val fileName: String,
        val bytesRead: Long,
        val totalBytes: Long,
    )

    data class DownloadOutcome(
        val savedUri: Uri,
        val finalName: String,
        val bytesWritten: Long,
        val subfolderName: String?,
    )

    suspend fun downloadHttpToSaf(
        url: String,
        treeUriString: String,
        contentDisposition: String?,
        mimeType: String?,
        userAgent: String?,
        referer: String?,
        onProgress: (ProgressUpdate) -> Unit,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val requestBuilder = Request.Builder().url(url)
        if (!userAgent.isNullOrBlank()) {
            requestBuilder.header("User-Agent", userAgent)
        }
        if (!referer.isNullOrBlank()) {
            requestBuilder.header("Referer", referer)
        }
        requestBuilder.header("Accept", "*/*")

        var createdUri: Uri? = null
        val call = client.newCall(requestBuilder.build())
        val cancelHandle = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { call.cancel() }
            }
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Server returned HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty download response.")

                val resolvedDisposition = response.header("Content-Disposition") ?: contentDisposition
                val resolvedMime = body.contentType()?.toString() ?: mimeType ?: "application/octet-stream"
                val finalUrl = response.request.url.toString()
                val rawFileName = extractBestFileName(finalUrl, resolvedDisposition, resolvedMime)

                if (isUnexpectedHtmlPage(rawFileName, resolvedMime, resolvedDisposition) ||
                    (isLikelyDownloadUrl(url) && isUnexpectedHtmlPage("pack.mcaddon", resolvedMime, resolvedDisposition))
                ) {
                    throw IOException("Website returned a web page instead of the file. Tap download again on the site.")
                }

                val initialSection = DownloadClassifier.classifyDownload(
                    fileName = rawFileName,
                    refererUrl = referer,
                    downloadUrl = finalUrl,
                )
                val createdDoc = safRepository.createUniqueDocument(
                    treeUriString = treeUriString,
                    desiredFileName = rawFileName,
                    mimeType = resolvedMime,
                    subfolderName = initialSection?.folderName,
                )
                val targetUri = createdDoc.uri
                val uniqueName = createdDoc.fileName
                createdUri = targetUri

                val totalBytes = body.contentLength()
                var bytesReadTotal = 0L
                var lastEmitTime = 0L

                onProgress(ProgressUpdate(uniqueName, 0L, totalBytes))

                val outputStream = openSafWriteStream(targetUri)

                outputStream.use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 2)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            bytesReadTotal += read
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmitTime >= 100L) {
                                lastEmitTime = now
                                onProgress(ProgressUpdate(uniqueName, bytesReadTotal, totalBytes))
                            }
                        }
                        out.flush()
                        syncToStorage(out)
                    }
                }

                if (bytesReadTotal == 0L) {
                    throw IOException("Downloaded file was empty.")
                }

                // Refine placement for ambiguous .mcpack/.zip files using manifest.json
                val (finalUri, finalName, finalSubfolder) = refineSubfolderFromManifest(
                    treeUriString = treeUriString,
                    created = createdDoc,
                    initialFolderName = createdDoc.subfolderName,
                )
                createdUri = finalUri

                onProgress(ProgressUpdate(finalName, bytesReadTotal, totalBytes.coerceAtLeast(bytesReadTotal)))
                DownloadOutcome(
                    savedUri = finalUri,
                    finalName = finalName,
                    bytesWritten = bytesReadTotal,
                    subfolderName = finalSubfolder,
                )
            }
        } catch (cancel: CancellationException) {
            createdUri?.let { safRepository.deleteDocument(it) }
            throw cancel
        } catch (ex: Exception) {
            createdUri?.let { safRepository.deleteDocument(it) }
            throw ex
        } finally {
            cancelHandle?.dispose()
        }
    }

    suspend fun saveBase64ToSaf(
        base64DataUrl: String,
        treeUriString: String,
        fileName: String,
        mimeType: String,
        refererUrl: String? = null,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val commaIndex = base64DataUrl.indexOf(',')
        val header = if (commaIndex >= 0) base64DataUrl.substring(0, commaIndex) else ""
        val payload = if (commaIndex >= 0) base64DataUrl.substring(commaIndex + 1) else base64DataUrl
        val bytes = if (header.isBlank() || header.contains(";base64", ignoreCase = true)) {
            Base64.decode(payload, Base64.DEFAULT)
        } else {
            URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
        }
        if (bytes.isEmpty()) {
            throw IOException("Downloaded file was empty.")
        }

        val initialSection = DownloadClassifier.classifyDownload(
            fileName = fileName,
            refererUrl = refererUrl,
            downloadUrl = null,
        )
        val createdDoc = safRepository.createUniqueDocument(
            treeUriString = treeUriString,
            desiredFileName = fileName,
            mimeType = mimeType,
            subfolderName = initialSection?.folderName,
        )
        val targetUri = createdDoc.uri
        try {
            val out = openSafWriteStream(targetUri)
            out.use {
                it.write(bytes)
                it.flush()
                syncToStorage(it)
            }
            val (finalUri, finalName, finalSubfolder) = refineSubfolderFromManifest(
                treeUriString = treeUriString,
                created = createdDoc,
                initialFolderName = createdDoc.subfolderName,
            )
            DownloadOutcome(finalUri, finalName, bytes.size.toLong(), finalSubfolder)
        } catch (ex: Exception) {
            safRepository.deleteDocument(targetUri)
            throw ex
        }
    }

    private fun refineSubfolderFromManifest(
        treeUriString: String,
        created: SafFolderRepository.CreatedDocument,
        initialFolderName: String?,
    ): Triple<Uri, String, String?> {
        if (!DownloadClassifier.shouldPeekManifest(created.fileName)) {
            return Triple(created.uri, created.fileName, initialFolderName)
        }
        val detectedFolder = runCatching {
            context.contentResolver.openInputStream(created.uri)?.use { stream ->
                DownloadClassifier.classifyFromZipManifest(stream)?.folderName
            }
        }.getOrNull() ?: return Triple(created.uri, created.fileName, initialFolderName)

        if (detectedFolder.equals(initialFolderName, ignoreCase = true)) {
            return Triple(created.uri, created.fileName, initialFolderName)
        }

        val moved = safRepository.moveDocumentToSubfolder(
            treeUriString = treeUriString,
            documentUri = created.uri,
            sourceParentDocId = created.parentDocId,
            targetSubfolderName = detectedFolder,
            fileName = created.fileName,
        ) ?: return Triple(created.uri, created.fileName, initialFolderName)

        return Triple(moved.first, moved.second, detectedFolder)
    }

    private fun openSafWriteStream(targetUri: Uri): OutputStream {
        return runCatching {
            context.contentResolver.openOutputStream(targetUri, "wt")
        }.getOrNull()
            ?: context.contentResolver.openOutputStream(targetUri, "w")
            ?: throw IOException("Could not open selected folder for writing.")
    }

    private fun syncToStorage(stream: OutputStream) {
        if (stream is FileOutputStream) {
            runCatching { stream.fd.sync() }
        }
    }

    private class WebViewCookieJar : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            runCatching {
                val cm = CookieManager.getInstance()
                val urlString = url.toString()
                cookies.forEach { cookie ->
                    cm.setCookie(urlString, cookie.toString())
                }
                cm.flush()
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val raw = runCatching {
                CookieManager.getInstance().getCookie(url.toString())
            }.getOrNull()
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(';')
                .mapNotNull { part ->
                    val trimmed = part.trim()
                    if (trimmed.isEmpty()) null else Cookie.parse(url, trimmed)
                }
        }
    }

    companion object {
        private val PACK_EXTENSIONS = setOf(
            "mcaddon",
            "mcpack",
            "mcworld",
            "mctemplate",
            "mcskin",
            "mcproject",
            "zip",
            "rar",
            "7z",
            "tar",
            "gz",
        )

        fun isLikelyDownloadUrl(url: String): Boolean {
            val path = Uri.parse(url).path?.lowercase() ?: return false
            return PACK_EXTENSIONS.any { path.endsWith(".$it") }
        }

        fun isUnexpectedHtmlPage(
            fileName: String,
            mimeType: String?,
            contentDisposition: String?,
        ): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext !in PACK_EXTENSIONS) return false
            val baseMime = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return false
            if (baseMime != "text/html" && baseMime != "application/xhtml+xml") return false
            val isAttachment = contentDisposition?.contains("attachment", ignoreCase = true) == true
            return !isAttachment
        }

        fun extractBestFileName(
            url: String,
            contentDisposition: String?,
            mimeType: String?,
        ): String {
            // 1. Prefer RFC 5987 UTF-8 filename* from Content-Disposition
            if (!contentDisposition.isNullOrBlank()) {
                val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)""")
                    .find(contentDisposition)
                if (utf8Match != null) {
                    val decoded = runCatching {
                        URLDecoder.decode(utf8Match.groupValues[1].trim().trim('"'), "UTF-8")
                    }.getOrNull()
                    if (!decoded.isNullOrBlank()) return SafFolderRepository.sanitizeFileName(decoded)
                }

                val plainMatch = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE)
                    .find(contentDisposition)
                if (plainMatch != null) {
                    val name = plainMatch.groupValues[1].trim()
                    if (name.isNotBlank()) return SafFolderRepository.sanitizeFileName(name)
                }
            }

            // 2. Check clean URL path segment if it already carries a known pack extension
            val segment = runCatching {
                Uri.parse(url).lastPathSegment?.let { URLDecoder.decode(it, "UTF-8") }
            }.getOrNull()
            if (!segment.isNullOrBlank()) {
                val ext = segment.substringAfterLast('.', "").lowercase()
                if (ext in PACK_EXTENSIONS) {
                    return SafFolderRepository.sanitizeFileName(segment)
                }
            }

            // 3. Fallback to Android's URLUtil guesser while avoiding crashes on malformed URLs
            val guessed = runCatching {
                URLUtil.guessFileName(url, contentDisposition, mimeType)
            }.getOrNull().orEmpty()
            return SafFolderRepository.sanitizeFileName(guessed)
        }
    }
}
