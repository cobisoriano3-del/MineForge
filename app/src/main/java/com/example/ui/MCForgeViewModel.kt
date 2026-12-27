package com.example.ui

import android.app.Application
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.PreferencesRepository
import com.example.data.SafFolderRepository
import com.example.merger.MergeReportUi
import com.example.merger.MergerCoordinator
import com.example.model.ActiveDownloadTask
import com.example.model.AppScreen
import com.example.model.DownloadSection
import com.example.model.DownloadStatus
import com.example.model.DownloadedFile
import com.example.model.MCForgeUiState
import com.example.model.PackType
import com.example.model.SiteSource
import com.example.model.TabWebState
import com.example.network.DownloadEngine
import com.example.network.PrivateDnsHelper
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class MCForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferencesRepository = PreferencesRepository(appContext)
    private val safRepository = SafFolderRepository(appContext)
    private val downloadEngine = DownloadEngine(appContext, safRepository)
    val mergerCoordinator = MergerCoordinator(appContext, safRepository, viewModelScope)

    private val _uiState = MutableStateFlow(MCForgeUiState())
    val uiState: StateFlow<MCForgeUiState> = _uiState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _clearWebViewSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val clearWebViewSignal: SharedFlow<Unit> = _clearWebViewSignal.asSharedFlow()

    private val _navigationRequests = MutableSharedFlow<Pair<SiteSource, String>>(extraBufferCapacity = 4)
    val navigationRequests: SharedFlow<Pair<SiteSource, String>> = _navigationRequests.asSharedFlow()

    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val blockedCounter = AtomicInteger(0)
    private val lastSavedUrls = ConcurrentHashMap<SiteSource, String>()
    @Volatile
    private var lastPersistedBlockedCount: Int = 0

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            val restoredSite = SiteSource.entries.firstOrNull { it.name == prefs.activeSiteName }
                ?: SiteSource.MCPEDL
            val mcpedlUrl = sanitizeRestoredUrl(prefs.mcpedlLastUrl, SiteSource.MCPEDL.homeUrl)
            val curseForgeUrl = sanitizeRestoredUrl(prefs.curseForgeLastUrl, SiteSource.CURSEFORGE.homeUrl)
            lastSavedUrls[SiteSource.MCPEDL] = mcpedlUrl
            lastSavedUrls[SiteSource.CURSEFORGE] = curseForgeUrl

            blockedCounter.set(prefs.blockedRequestsCount)
            lastPersistedBlockedCount = prefs.blockedRequestsCount

            val folderInfo = withContext(Dispatchers.IO) {
                safRepository.inspectFolder(prefs.folderUri, prefs.folderName)
            }
            val dnsInfo = PrivateDnsHelper.inspectPrivateDns(appContext)
            val cacheBytes = withContext(Dispatchers.IO) { computeCacheSizeBytes() }

            _uiState.update { state ->
                state.copy(
                    isInitialized = true,
                    activeSite = restoredSite,
                    folderInfo = folderInfo,
                    mcpedlState = state.mcpedlState.copy(currentUrl = mcpedlUrl),
                    curseForgeState = state.curseForgeState.copy(currentUrl = curseForgeUrl),
                    adBlockerEnabled = prefs.adBlockerEnabled,
                    blockedRequestsCount = prefs.blockedRequestsCount,
                    privateDnsInfo = dnsInfo,
                    cacheSizeLabel = FormatUtils.formatBytes(cacheBytes),
                    totalDownloadsSaved = prefs.totalDownloadsSaved,
                    lastSavedFileName = prefs.lastSavedFileName,
                )
            }
            if (folderInfo?.isAccessible == true) {
                safRepository.ensureCategoryFolders(folderInfo.uriString)
                refreshDownloadedFiles()
            }
        }
    }

    fun getInitialUrl(site: SiteSource): String {
        return lastSavedUrls[site]?.takeIf { it.isNotBlank() } ?: site.homeUrl
    }

    fun onPageUrlChanged(site: SiteSource, url: String) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        val previous = lastSavedUrls.put(site, url)
        if (previous != url) {
            viewModelScope.launch {
                preferencesRepository.saveLastUrl(site == SiteSource.MCPEDL, url)
            }
        }
    }

    fun onAppPaused() {
        persistBlockedCountIfChanged()
    }

    fun onAppResumed() {
        viewModelScope.launch {
            persistBlockedCountIfChanged()
            val dnsInfo = PrivateDnsHelper.inspectPrivateDns(appContext)
            val currentFolder = _uiState.value.folderInfo
            val refreshedFolder = withContext(Dispatchers.IO) {
                safRepository.inspectFolder(currentFolder?.uriString, currentFolder?.displayName)
            }
            val cacheBytes = withContext(Dispatchers.IO) { computeCacheSizeBytes() }
            _uiState.update { state ->
                val safeFolder = if (refreshedFolder != null &&
                    state.folderInfo?.uriString == refreshedFolder.uriString
                ) {
                    refreshedFolder
                } else {
                    state.folderInfo
                }
                state.copy(
                    privateDnsInfo = dnsInfo,
                    folderInfo = safeFolder,
                    blockedRequestsCount = blockedCounter.get(),
                    cacheSizeLabel = FormatUtils.formatBytes(cacheBytes),
                )
            }
            if (refreshedFolder?.isAccessible == true &&
                _uiState.value.folderInfo?.uriString == refreshedFolder.uriString &&
                _uiState.value.currentScreen == AppScreen.DOWNLOADS
            ) {
                refreshDownloadedFiles()
            }
        }
    }

    fun onFolderSelected(treeUri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                safRepository.persistTreePermission(treeUri)
            }
            result.onSuccess { info ->
                preferencesRepository.saveDownloadFolder(info.uriString, info.displayName)
                safRepository.ensureCategoryFolders(info.uriString)
                _uiState.update { it.copy(folderInfo = info, filesError = null) }
                emitSnackbar("Download folder set to ${info.displayName}")
                refreshDownloadedFiles()
            }.onFailure { err ->
                emitSnackbar("Could not access folder: ${err.localizedMessage ?: "Permission denied"}")
            }
        }
    }

    fun selectDownloadSection(section: DownloadSection) {
        _uiState.update { it.copy(selectedDownloadSection = section) }
    }

    fun selectSite(site: SiteSource) {
        val changed = _uiState.value.activeSite != site
        _uiState.update { it.copy(activeSite = site, currentScreen = AppScreen.BROWSER) }
        if (changed) {
            viewModelScope.launch {
                preferencesRepository.saveActiveSite(site.name)
            }
        }
    }

    fun openScreen(screen: AppScreen) {
        _uiState.update {
            it.copy(
                currentScreen = screen,
                blockedRequestsCount = blockedCounter.get(),
            )
        }
        if (screen == AppScreen.DOWNLOADS || screen == AppScreen.MERGER) {
            refreshDownloadedFiles()
        } else if (screen == AppScreen.SETTINGS) {
            onAppResumed()
        }
    }

    fun openMerger() {
        openScreen(AppScreen.MERGER)
    }

    fun exitMergerToHome() {
        mergerCoordinator.cancelAndReset()
        openScreen(AppScreen.BROWSER)
    }

    fun executeMerge() {
        val folder = _uiState.value.folderInfo
        if (folder == null || !folder.isAccessible) {
            emitSnackbar("Choose a valid download folder first.")
            return
        }
        mergerCoordinator.executeMerge(
            treeUriString = folder.uriString,
            folderDisplayName = folder.displayName,
            onSavedSuccess = { savedName ->
                viewModelScope.launch {
                    val newTotal = preferencesRepository.recordDownloadSaved(savedName, System.currentTimeMillis())
                    _uiState.update {
                        it.copy(
                            totalDownloadsSaved = newTotal,
                            lastSavedFileName = savedName,
                        )
                    }
                    refreshDownloadedFiles()
                    emitSnackbar("Saved $savedName to ${folder.displayName} / Addons")
                }
            },
        )
    }

    fun openMergedWithMinecraft(report: MergeReportUi) {
        val file = DownloadedFile(
            uri = report.savedUri,
            name = report.savedFileName,
            extension = "mcaddon",
            packType = PackType.MCADDON,
            mimeType = "application/octet-stream",
            sizeBytes = report.outputSizeBytes,
            lastModifiedMs = System.currentTimeMillis(),
            section = DownloadSection.ADDONS,
            subfolderName = "Addons",
        )
        openWithMinecraft(file)
    }

    override fun onCleared() {
        mergerCoordinator.destroy()
        super.onCleared()
    }

    fun updateTabState(site: SiteSource, transform: (TabWebState) -> TabWebState) {
        _uiState.update { state ->
            when (site) {
                SiteSource.MCPEDL -> state.copy(mcpedlState = transform(state.mcpedlState))
                SiteSource.CURSEFORGE -> state.copy(curseForgeState = transform(state.curseForgeState))
            }
        }
    }

    fun onAdBlocked() {
        val count = blockedCounter.incrementAndGet()
        // Only push to UI state when Settings is visible to avoid recomposition churn during browsing
        if (_uiState.value.currentScreen == AppScreen.SETTINGS) {
            _uiState.update { it.copy(blockedRequestsCount = count) }
        }
    }

    fun setAdBlockerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAdBlockerEnabled(enabled)
            persistBlockedCountIfChanged()
            _uiState.update { it.copy(adBlockerEnabled = enabled) }
            emitSnackbar(if (enabled) "Built-in ad blocker enabled" else "Built-in ad blocker paused")
        }
    }

    fun refreshDownloadedFiles() {
        val folder = _uiState.value.folderInfo
        if (folder == null || !folder.isAccessible) {
            _uiState.update {
                it.copy(
                    isLoadingFiles = false,
                    downloadedFiles = emptyList(),
                    filesError = if (folder == null) "No download folder selected." else "Folder permission expired. Re-select your folder.",
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFiles = true, filesError = null) }
            val result = safRepository.listFiles(folder.uriString)
            result.onSuccess { files ->
                _uiState.update {
                    it.copy(
                        isLoadingFiles = false,
                        downloadedFiles = files,
                        filesError = null,
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingFiles = false,
                        filesError = err.localizedMessage ?: "Failed to read download folder.",
                    )
                }
            }
        }
    }

    fun enqueueHttpDownload(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        userAgent: String?,
        referer: String?,
    ) {
        val folder = _uiState.value.folderInfo
        if (folder == null || !folder.isAccessible) {
            emitSnackbar("Choose a valid download folder first.")
            return
        }

        val initialName = DownloadEngine.extractBestFileName(url, contentDisposition, mimeType)
        val taskId = UUID.randomUUID().toString()
        val task = ActiveDownloadTask(
            id = taskId,
            fileName = initialName,
            url = url,
            mimeType = mimeType ?: "application/octet-stream",
            referer = referer,
            userAgent = userAgent,
            status = DownloadStatus.CONNECTING,
        )
        _uiState.update { it.copy(activeDownloads = listOf(task) + it.activeDownloads) }
        emitSnackbar("Downloading $initialName")

        val job = viewModelScope.launch {
            try {
                val outcome = downloadEngine.downloadHttpToSaf(
                    url = url,
                    treeUriString = folder.uriString,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    userAgent = userAgent,
                    referer = referer,
                    onProgress = { progress ->
                        updateDownloadTask(taskId) { current ->
                            current.copy(
                                fileName = progress.fileName,
                                bytesRead = progress.bytesRead,
                                totalBytes = progress.totalBytes,
                                status = DownloadStatus.DOWNLOADING,
                            )
                        }
                    },
                )
                updateDownloadTask(taskId) { current ->
                    current.copy(
                        fileName = outcome.finalName,
                        bytesRead = outcome.bytesWritten,
                        totalBytes = outcome.bytesWritten,
                        status = DownloadStatus.COMPLETED,
                        savedUri = outcome.savedUri,
                        errorMessage = null,
                    )
                }
                val newTotal = preferencesRepository.recordDownloadSaved(outcome.finalName, System.currentTimeMillis())
                _uiState.update {
                    it.copy(
                        totalDownloadsSaved = newTotal,
                        lastSavedFileName = outcome.finalName,
                    )
                }
                val locationLabel = outcome.subfolderName?.let { "${folder.displayName} / $it" }
                    ?: folder.displayName
                emitSnackbar("Saved ${outcome.finalName} to $locationLabel")
                refreshDownloadedFiles()
            } catch (_: CancellationException) {
                updateDownloadTask(taskId) { it.copy(status = DownloadStatus.CANCELLED) }
            } catch (ex: Exception) {
                val msg = ex.localizedMessage?.take(120) ?: "Download failed"
                updateDownloadTask(taskId) { it.copy(status = DownloadStatus.FAILED, errorMessage = msg) }
                emitSnackbar("Download failed: $msg")
            } finally {
                downloadJobs.remove(taskId)
            }
        }
        downloadJobs[taskId] = job
    }

    fun saveBlobDownload(dataUrl: String, fileName: String, mimeType: String) {
        val folder = _uiState.value.folderInfo
        if (folder == null || !folder.isAccessible) {
            emitSnackbar("Choose a valid download folder first.")
            return
        }
        val taskId = UUID.randomUUID().toString()
        val cleanName = SafFolderRepository.sanitizeFileName(fileName)
        val task = ActiveDownloadTask(
            id = taskId,
            fileName = cleanName,
            url = "blob://inline",
            mimeType = mimeType,
            referer = null,
            userAgent = null,
            status = DownloadStatus.SAVING,
        )
        _uiState.update { it.copy(activeDownloads = listOf(task) + it.activeDownloads) }
        viewModelScope.launch {
            try {
                val activeReferer = _uiState.value.activeTabState.currentUrl.takeIf { it.isNotBlank() }
                val outcome = downloadEngine.saveBase64ToSaf(
                    base64DataUrl = dataUrl,
                    treeUriString = folder.uriString,
                    fileName = cleanName,
                    mimeType = mimeType,
                    refererUrl = activeReferer,
                )
                updateDownloadTask(taskId) {
                    it.copy(
                        fileName = outcome.finalName,
                        bytesRead = outcome.bytesWritten,
                        totalBytes = outcome.bytesWritten,
                        status = DownloadStatus.COMPLETED,
                        savedUri = outcome.savedUri,
                    )
                }
                val newTotal = preferencesRepository.recordDownloadSaved(outcome.finalName, System.currentTimeMillis())
                _uiState.update {
                    it.copy(
                        totalDownloadsSaved = newTotal,
                        lastSavedFileName = outcome.finalName,
                    )
                }
                val locationLabel = outcome.subfolderName?.let { "${folder.displayName} / $it" }
                    ?: folder.displayName
                emitSnackbar("Saved ${outcome.finalName} to $locationLabel")
                refreshDownloadedFiles()
            } catch (_: OutOfMemoryError) {
                updateDownloadTask(taskId) {
                    it.copy(status = DownloadStatus.FAILED, errorMessage = "File too large for in-memory blob save")
                }
                emitSnackbar("File is too large for inline save.")
            } catch (ex: Exception) {
                val msg = ex.localizedMessage?.take(120) ?: "Could not save file"
                updateDownloadTask(taskId) { it.copy(status = DownloadStatus.FAILED, errorMessage = msg) }
                emitSnackbar("Save failed: $msg")
            }
        }
    }

    fun requestDeleteFile(file: DownloadedFile?) {
        _uiState.update { it.copy(pendingDeleteFile = file) }
    }

    fun confirmDeleteFile() {
        val file = _uiState.value.pendingDeleteFile ?: return
        _uiState.update { it.copy(pendingDeleteFile = null) }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { safRepository.deleteDocument(file.uri) }
            if (deleted) {
                emitSnackbar("Deleted ${file.name}")
                refreshDownloadedFiles()
            } else {
                emitSnackbar("Could not delete ${file.name}")
            }
        }
    }

    fun openWithMinecraft(file: DownloadedFile) {
        when (val result = safRepository.openWithMinecraft(file)) {
            is SafFolderRepository.OpenResult.Opened -> Unit
            is SafFolderRepository.OpenResult.FallbackUsed -> emitSnackbar(result.message)
            is SafFolderRepository.OpenResult.Failed -> emitSnackbar(result.message)
        }
    }

    fun openWithFileManager(file: DownloadedFile) {
        when (val result = safRepository.openWithFileManager(file)) {
            is SafFolderRepository.OpenResult.Opened -> Unit
            is SafFolderRepository.OpenResult.FallbackUsed -> emitSnackbar(result.message)
            is SafFolderRepository.OpenResult.Failed -> emitSnackbar(result.message)
        }
    }

    fun setClearCacheDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showClearCacheDialog = visible) }
    }

    fun confirmClearCache() {
        _uiState.update { it.copy(showClearCacheDialog = false) }
        viewModelScope.launch {
            // Clear WebStorage & cookies on Main BEFORE reloading WebViews so session data isn't reused
            runCatching { WebStorage.getInstance().deleteAllData() }
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies {
                    runCatching { cm.flush() }
                    _clearWebViewSignal.tryEmit(Unit)
                }
            }.onFailure {
                _clearWebViewSignal.tryEmit(Unit)
            }
            preferencesRepository.resetLastUrls()
            lastSavedUrls[SiteSource.MCPEDL] = SiteSource.MCPEDL.homeUrl
            lastSavedUrls[SiteSource.CURSEFORGE] = SiteSource.CURSEFORGE.homeUrl
            withContext(Dispatchers.IO) {
                runCatching {
                    appContext.cacheDir.deleteRecursively()
                    appContext.cacheDir.mkdirs()
                }
            }
            val newSize = withContext(Dispatchers.IO) { computeCacheSizeBytes() }
            _uiState.update { it.copy(cacheSizeLabel = FormatUtils.formatBytes(newSize)) }
            emitSnackbar("WebView cache and browsing data cleared")
        }
    }

    fun notifyDnsCopied() {
        emitSnackbar("Copied ${PrivateDnsHelper.ADGUARD_DNS_HOST}")
    }

    fun openPrivateDnsSettings() {
        PrivateDnsHelper.openPrivateDnsSettings(appContext)
    }

    fun emitSnackbar(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    private fun updateDownloadTask(
        taskId: String,
        transform: (ActiveDownloadTask) -> ActiveDownloadTask,
    ) {
        _uiState.update { state ->
            state.copy(
                activeDownloads = state.activeDownloads.map { item ->
                    if (item.id == taskId) transform(item) else item
                },
            )
        }
    }

    private fun computeCacheSizeBytes(): Long {
        val visited = HashSet<String>()
        fun dirSize(dir: File?, depth: Int): Long {
            if (dir == null || depth > 8) return 0L
            return try {
                if (!dir.exists()) return 0L
                val canonical = dir.canonicalPath
                if (!visited.add(canonical)) return 0L
                var total = 0L
                dir.listFiles()?.forEach { child ->
                    total += if (child.isDirectory) dirSize(child, depth + 1) else child.length()
                }
                total
            } catch (_: Exception) {
                0L
            }
        }
        val webViewDir = runCatching { File(appContext.dataDir, "app_webview") }.getOrNull()
        return dirSize(appContext.cacheDir, 0) + dirSize(webViewDir, 0)
    }

    private fun persistBlockedCountIfChanged() {
        val current = blockedCounter.get()
        if (current != lastPersistedBlockedCount) {
            lastPersistedBlockedCount = current
            viewModelScope.launch {
                preferencesRepository.saveBlockedRequestsCount(current)
            }
        }
    }

    private fun sanitizeRestoredUrl(savedUrl: String?, fallback: String): String {
        val candidate = savedUrl?.trim().orEmpty()
        return if (candidate.startsWith("https://") || candidate.startsWith("http://")) {
            candidate
        } else {
            fallback
        }
    }
}
