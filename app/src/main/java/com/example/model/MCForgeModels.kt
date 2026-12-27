package com.example.model

import android.net.Uri
import androidx.compose.runtime.Immutable

enum class SiteSource(
    val label: String,
    val homeUrl: String,
    val hostHint: String,
) {
    MCPEDL(
        label = "MCPEDL",
        homeUrl = "https://mcpedl.com/",
        hostHint = "mcpedl.com",
    ),
    CURSEFORGE(
        label = "CurseForge",
        homeUrl = "https://www.curseforge.com/minecraft-bedrock",
        hostHint = "curseforge.com",
    );

    fun buildSearchUrl(rawQuery: String): String {
        val encoded = Uri.encode(rawQuery.trim())
        return when (this) {
            MCPEDL -> "https://mcpedl.com/?s=$encoded"
            CURSEFORGE -> "https://www.curseforge.com/minecraft-bedrock/search?page=1&pageSize=20&sortBy=relevancy&search=$encoded"
        }
    }
}

enum class AppScreen {
    BROWSER,
    DOWNLOADS,
    SETTINGS,
    MERGER,
}

@Immutable
data class FolderInfo(
    val uriString: String,
    val displayName: String,
    val displayPath: String,
    val isAccessible: Boolean,
)

enum class PackType(val label: String) {
    MCADDON("ADDON"),
    MCPACK("PACK"),
    MCWORLD("WORLD"),
    MCTEMPLATE("TMPL"),
    ZIP("ZIP"),
    ARCHIVE("ARCH"),
    FILE("FILE");

    companion object {
        fun fromExtension(ext: String): PackType = when (ext.lowercase()) {
            "mcaddon" -> MCADDON
            "mcpack", "mcskin" -> MCPACK
            "mcworld", "mcproject" -> MCWORLD
            "mctemplate" -> MCTEMPLATE
            "zip" -> ZIP
            "rar", "7z", "tar", "gz" -> ARCHIVE
            else -> FILE
        }
    }
}

enum class DownloadSection(
    val label: String,
    val folderName: String?,
) {
    ALL(label = "All", folderName = null),
    ADDONS(label = "Addons", folderName = "Addons"),
    TEXTURE_PACKS(label = "Texture Packs", folderName = "Texture Packs"),
    SKINS(label = "Skins", folderName = "Skins"),
    MAPS_WORLDS(label = "Maps/Worlds", folderName = "Maps");

    companion object {
        val folderSections: List<DownloadSection> = entries.filter { it.folderName != null }

        fun fromFolderName(name: String): DownloadSection? =
            folderSections.firstOrNull { it.folderName.equals(name, ignoreCase = true) }
    }
}

@Immutable
data class DownloadedFile(
    val uri: Uri,
    val name: String,
    val extension: String,
    val packType: PackType,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val section: DownloadSection? = null,
    val subfolderName: String? = null,
)

enum class DownloadStatus {
    CONNECTING,
    DOWNLOADING,
    SAVING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Immutable
data class ActiveDownloadTask(
    val id: String,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val referer: String?,
    val userAgent: String?,
    val bytesRead: Long = 0L,
    val totalBytes: Long = -1L,
    val status: DownloadStatus = DownloadStatus.CONNECTING,
    val errorMessage: String? = null,
    val savedUri: Uri? = null,
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null

    val isRunning: Boolean
        get() = status == DownloadStatus.CONNECTING ||
            status == DownloadStatus.DOWNLOADING ||
            status == DownloadStatus.SAVING
}

enum class PrivateDnsState {
    ACTIVE_ADGUARD,
    ACTIVE_OTHER,
    INACTIVE,
    UNKNOWN,
}

@Immutable
data class PrivateDnsInfo(
    val state: PrivateDnsState = PrivateDnsState.UNKNOWN,
    val hostname: String? = null,
)

@Immutable
data class TabWebState(
    val currentUrl: String = "",
    val title: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class MCForgeUiState(
    val isInitialized: Boolean = false,
    val currentScreen: AppScreen = AppScreen.BROWSER,
    val activeSite: SiteSource = SiteSource.MCPEDL,
    val folderInfo: FolderInfo? = null,
    val mcpedlState: TabWebState = TabWebState(currentUrl = SiteSource.MCPEDL.homeUrl),
    val curseForgeState: TabWebState = TabWebState(currentUrl = SiteSource.CURSEFORGE.homeUrl),
    val downloadedFiles: List<DownloadedFile> = emptyList(),
    val isLoadingFiles: Boolean = false,
    val filesError: String? = null,
    val activeDownloads: List<ActiveDownloadTask> = emptyList(),
    val adBlockerEnabled: Boolean = true,
    val blockedRequestsCount: Int = 0,
    val privateDnsInfo: PrivateDnsInfo = PrivateDnsInfo(),
    val showClearCacheDialog: Boolean = false,
    val pendingDeleteFile: DownloadedFile? = null,
    val cacheSizeLabel: String = "",
    val totalDownloadsSaved: Int = 0,
    val lastSavedFileName: String? = null,
    val selectedDownloadSection: DownloadSection = DownloadSection.ALL,
) {
    val activeTabState: TabWebState
        get() = if (activeSite == SiteSource.MCPEDL) mcpedlState else curseForgeState

    val runningDownloadsCount: Int
        get() = activeDownloads.count { it.isRunning }

    val needsFolderSetup: Boolean
        get() = isInitialized && folderInfo == null

    val filteredDownloadedFiles: List<DownloadedFile>
        get() = if (selectedDownloadSection == DownloadSection.ALL) {
            downloadedFiles
        } else {
            downloadedFiles.filter { it.section == selectedDownloadSection }
        }

    fun countForSection(section: DownloadSection): Int = if (section == DownloadSection.ALL) {
        downloadedFiles.size
    } else {
        downloadedFiles.count { it.section == section }
    }
}
