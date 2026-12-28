package com.example.merger

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.SafFolderRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class OfflineMergerBridge(
    private val context: Context,
    private val safRepository: SafFolderRepository,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolver = context.contentResolver

    @Volatile
    private var webView: WebView? = null
    @Volatile
    private var pageLoadedDeferred: CompletableDeferred<Unit>? = null
    @Volatile
    private var isDestroyed: Boolean = false

    private val activeSessions = ConcurrentHashMap<String, List<SelectedPackItem>>()

    private data class PreflightJob(
        val deferred: CompletableDeferred<String>,
        val onProgress: (Int, String) -> Unit,
    )

    private class MergeOutputJob(
        val targetDoc: SafFolderRepository.CreatedDocument,
        val rawOutputStream: OutputStream,
        val bufferedOutput: BufferedOutputStream,
        val deferred: CompletableDeferred<Pair<String, SafFolderRepository.CreatedDocument>>,
        val onProgress: (Int, String) -> Unit,
    ) {
        @Volatile
        var closed: Boolean = false
    }

    private val preflightJobs = ConcurrentHashMap<String, PreflightJob>()
    private val mergeJobs = ConcurrentHashMap<String, MergeOutputJob>()
    private val writeLock = Any()

    suspend fun runPreflightScan(
        packs: List<SelectedPackItem>,
        onProgress: (Int, String) -> Unit,
    ): String {
        ensureEngineLoaded()
        val sessionId = UUID.randomUUID().toString()
        val jobId = UUID.randomUUID().toString()
        activeSessions[sessionId] = packs
        val deferred = CompletableDeferred<String>()
        preflightJobs[jobId] = PreflightJob(deferred, onProgress)

        val payload = JSONObject().apply {
            put("jobId", jobId)
            put("sessionId", sessionId)
            put("packs", packsToJsonArray(packs))
        }.toString()

        withContext(Dispatchers.Main) {
            val wv = webView ?: throw IllegalStateException("Merger engine WebView unavailable.")
            wv.evaluateJavascript("window.mcforgeStartPreflight(${JSONObject.quote(payload)});", null)
        }

        return try {
            deferred.await()
        } finally {
            preflightJobs.remove(jobId)
            activeSessions.remove(sessionId)
        }
    }

    suspend fun executeMergeToSaf(
        packs: List<SelectedPackItem>,
        treeUriString: String,
        desiredOutputFileName: String,
        configJson: JSONObject,
        onProgress: (Int, String) -> Unit,
    ): Pair<String, SafFolderRepository.CreatedDocument> {
        ensureEngineLoaded()
        val sessionId = UUID.randomUUID().toString()
        val jobId = UUID.randomUUID().toString()
        activeSessions[sessionId] = packs

        val createdDoc = withContext(Dispatchers.IO) {
            val normalizedName = if (desiredOutputFileName.lowercase().endsWith(".mcaddon")) {
                desiredOutputFileName
            } else {
                "$desiredOutputFileName.mcaddon"
            }
            safRepository.createUniqueDocument(
                treeUriString = treeUriString,
                desiredFileName = normalizedName,
                mimeType = "application/octet-stream",
                subfolderName = "Addons",
            )
        }

        val rawStream = withContext(Dispatchers.IO) {
            resolver.openOutputStream(createdDoc.uri, "wt")
                ?: resolver.openOutputStream(createdDoc.uri, "w")
                ?: run {
                    safRepository.deleteDocument(createdDoc.uri)
                    throw IllegalStateException("Could not open output stream for merged addon.")
                }
        }
        val buffered = BufferedOutputStream(rawStream, 64 * 1024)
        val deferred = CompletableDeferred<Pair<String, SafFolderRepository.CreatedDocument>>()
        val job = MergeOutputJob(
            targetDoc = createdDoc,
            rawOutputStream = rawStream,
            bufferedOutput = buffered,
            deferred = deferred,
            onProgress = onProgress,
        )
        mergeJobs[jobId] = job

        val payload = JSONObject().apply {
            put("jobId", jobId)
            put("sessionId", sessionId)
            put("packs", packsToJsonArray(packs))
            put("config", configJson)
        }.toString()

        withContext(Dispatchers.Main) {
            val wv = webView ?: run {
                abortMergeJob(jobId, "Merger engine WebView unavailable.")
                throw IllegalStateException("Merger engine WebView unavailable.")
            }
            wv.evaluateJavascript("window.mcforgeStartMerge(${JSONObject.quote(payload)});", null)
        }

        return try {
            deferred.await()
        } catch (t: Throwable) {
            abortMergeJob(jobId, t.message ?: "Merge interrupted")
            throw t
        } finally {
            mergeJobs.remove(jobId)
            activeSessions.remove(sessionId)
        }
    }

    fun cancelActiveJobs() {
        mainHandler.post {
            runCatching {
                webView?.evaluateJavascript("if (window.mcforgeCancelJob) window.mcforgeCancelJob();", null)
            }
        }
        preflightJobs.keys.toList().forEach { id ->
            preflightJobs.remove(id)?.deferred?.cancel()
        }
        mergeJobs.keys.toList().forEach { id ->
            abortMergeJob(id, "Cancelled")
        }
        activeSessions.clear()
    }

    fun destroy() {
        isDestroyed = true
        cancelActiveJobs()
        mainHandler.post {
            val wv = webView
            webView = null
            pageLoadedDeferred?.cancel()
            pageLoadedDeferred = null
            if (wv != null) {
                runCatching {
                    wv.stopLoading()
                    wv.removeJavascriptInterface("MCForgeMergerBridge")
                    wv.destroy()
                }
            }
        }
        ioScope.cancel()
    }

    private fun packsToJsonArray(packs: List<SelectedPackItem>): JSONArray {
        val arr = JSONArray()
        packs.forEachIndexed { idx, p ->
            arr.put(
                JSONObject().apply {
                    put("index", idx)
                    put("name", p.name)
                    put("sizeBytes", p.sizeBytes)
                },
            )
        }
        return arr
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureEngineLoaded() {
        if (isDestroyed) throw IllegalStateException("Merger engine is closed.")
        val currentDeferred = pageLoadedDeferred
        if (webView != null && currentDeferred != null && currentDeferred.isCompleted && !currentDeferred.isCancelled) {
            return
        }
        val loadSignal = withContext(Dispatchers.Main) {
            if (isDestroyed) throw IllegalStateException("Merger engine is closed.")
            val existing = pageLoadedDeferred
            if (webView != null && existing != null && !existing.isCancelled) {
                return@withContext existing
            }
            val signal = CompletableDeferred<Unit>()
            pageLoadedDeferred = signal

            val wv = WebView(context.applicationContext).apply {
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    databaseEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                addJavascriptInterface(JsBridge(), "MCForgeMergerBridge")
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val reqUrl = request?.url ?: return super.shouldInterceptRequest(view, request)
                        if (reqUrl.host == LOCAL_PACK_HOST) {
                            return handleLocalPackRequest(reqUrl, request.method)
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (url?.startsWith(MERGER_ASSET_URL) == true && !signal.isCompleted) {
                            signal.complete(Unit)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true && !signal.isCompleted) {
                            val msg = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                ?: "Failed to load offline merger engine."
                            pageLoadedDeferred = null
                            signal.completeExceptionally(IllegalStateException(msg))
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        webView = null
                        pageLoadedDeferred = null
                        if (!signal.isCompleted) {
                            signal.completeExceptionally(IllegalStateException("Merger WebView renderer stopped."))
                        }
                        preflightJobs.keys.toList().forEach { id ->
                            preflightJobs.remove(id)?.deferred?.completeExceptionally(
                                IllegalStateException("Merger WebView ran out of memory while scanning."),
                            )
                        }
                        mergeJobs.keys.toList().forEach { id ->
                            abortMergeJob(id, "Merger WebView ran out of memory while merging.")
                        }
                        mainHandler.post {
                            if (view != null) {
                                runCatching {
                                    view.removeJavascriptInterface("MCForgeMergerBridge")
                                    view.destroy()
                                }
                            }
                        }
                        return true
                    }
                }
            }
            webView = wv
            wv.loadUrl(MERGER_ASSET_URL)
            signal
        }
        loadSignal.await()
    }

    private fun handleLocalPackRequest(reqUrl: Uri, method: String?): WebResourceResponse {
        val headers = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET, OPTIONS",
            "Access-Control-Allow-Headers" to "*",
            "Cache-Control" to "no-store",
        )
        if (method.equals("OPTIONS", ignoreCase = true)) {
            return WebResourceResponse("text/plain", "utf-8", 204, "No Content", headers, null)
        }
        val segments = reqUrl.pathSegments
        if (segments.size < 3 || segments[0] != "pack") {
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, null)
        }
        val sessionId = segments[1]
        val index = segments[2].toIntOrNull()
        val pack = activeSessions[sessionId]?.getOrNull(index ?: -1)
            ?: return WebResourceResponse("text/plain", "utf-8", 404, "Pack Not Found", headers, null)

        val stream: InputStream = runCatching {
            resolver.openInputStream(pack.uri)
        }.getOrNull() ?: return WebResourceResponse("text/plain", "utf-8", 500, "Unreadable URI", headers, null)

        return WebResourceResponse(
            "application/octet-stream",
            null,
            200,
            "OK",
            headers,
            stream,
        )
    }

    private fun abortMergeJob(jobId: String, reason: String) {
        val job = mergeJobs.remove(jobId) ?: return
        var uriToDelete: Uri? = null
        synchronized(writeLock) {
            if (!job.closed) {
                job.closed = true
                runCatching { job.bufferedOutput.close() }
                runCatching { job.rawOutputStream.close() }
                uriToDelete = job.targetDoc.uri
            }
        }
        uriToDelete?.let { docUri ->
            ioScope.launch {
                runCatching { safRepository.deleteDocument(docUri) }
            }
        }
        if (!job.deferred.isCompleted) {
            job.deferred.completeExceptionally(IllegalStateException(reason))
        }
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onProgress(jobId: String, percent: Int, message: String) {
            preflightJobs[jobId]?.onProgress?.invoke(percent.coerceIn(0, 100), message)
            mergeJobs[jobId]?.onProgress?.invoke(percent.coerceIn(0, 100), message)
        }

        @JavascriptInterface
        fun onPreflightComplete(jobId: String, reportJson: String) {
            preflightJobs.remove(jobId)?.deferred?.complete(reportJson)
        }

        @JavascriptInterface
        fun onPreflightError(jobId: String, errorMessage: String) {
            preflightJobs.remove(jobId)?.deferred?.completeExceptionally(
                IllegalStateException(errorMessage.ifBlank { "Pre-flight scan failed." }),
            )
        }

        @JavascriptInterface
        fun readPackSliceBase64(sessionId: String, index: Int, offset: Long, length: Int): String {
            val pack = activeSessions[sessionId]?.getOrNull(index) ?: return ""
            val safeLen = length.coerceIn(1, 1024 * 1024)
            return runCatching {
                resolver.openInputStream(pack.uri)?.use { stream ->
                    var toSkip = offset.coerceAtLeast(0L)
                    while (toSkip > 0L) {
                        val skipped = stream.skip(toSkip)
                        if (skipped > 0L) {
                            toSkip -= skipped
                        } else {
                            if (stream.read() == -1) return ""
                            toSkip--
                        }
                    }
                    val buf = ByteArray(safeLen)
                    var totalRead = 0
                    while (totalRead < safeLen) {
                        val n = stream.read(buf, totalRead, safeLen - totalRead)
                        if (n <= 0) break
                        totalRead += n
                    }
                    if (totalRead <= 0) "" else Base64.encodeToString(buf, 0, totalRead, Base64.NO_WRAP)
                } ?: ""
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun writeOutputChunkBase64(jobId: String, base64Chunk: String): Boolean {
            val job = mergeJobs[jobId] ?: return false
            if (job.closed) return false
            return runCatching {
                val decoded = Base64.decode(base64Chunk, Base64.DEFAULT)
                synchronized(writeLock) {
                    if (job.closed) return false
                    job.bufferedOutput.write(decoded)
                }
                true
            }.getOrDefault(false)
        }

        @JavascriptInterface
        fun onMergeComplete(jobId: String, reportJson: String) {
            val job = mergeJobs.remove(jobId) ?: return
            var ioFailure: Throwable? = null
            synchronized(writeLock) {
                if (job.closed) return
                job.closed = true
                try {
                    job.bufferedOutput.flush()
                    try {
                        (job.rawOutputStream as? FileOutputStream)?.fd?.sync()
                    } catch (_: java.io.SyncFailedException) {
                        // Some virtual SAF providers do not support fsync; flush/close still validate writes.
                    }
                } catch (t: Throwable) {
                    ioFailure = t
                }
                try {
                    job.bufferedOutput.close()
                } catch (t: Throwable) {
                    if (ioFailure == null) ioFailure = t
                }
                try {
                    job.rawOutputStream.close()
                } catch (t: Throwable) {
                    if (ioFailure == null) ioFailure = t
                }
            }
            val failure = ioFailure
            if (failure != null) {
                ioScope.launch {
                    runCatching { safRepository.deleteDocument(job.targetDoc.uri) }
                }
                if (!job.deferred.isCompleted) {
                    job.deferred.completeExceptionally(
                        IllegalStateException(
                            "Failed to finish writing merged archive: ${failure.message ?: failure.javaClass.simpleName}",
                            failure,
                        ),
                    )
                }
                return
            }
            if (!job.deferred.isCompleted) {
                job.deferred.complete(reportJson to job.targetDoc)
            }
        }

        @JavascriptInterface
        fun onMergeError(jobId: String, errorMessage: String) {
            abortMergeJob(jobId, errorMessage.ifBlank { "Merge failed." })
        }
    }

    companion object {
        private const val MERGER_ASSET_URL = "file:///android_asset/merger.html"
        private const val LOCAL_PACK_HOST = "mcforge-local.invalid"
    }
}
