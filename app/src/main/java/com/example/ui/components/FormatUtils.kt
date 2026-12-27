package com.example.ui.components

import android.net.Uri
import android.util.Patterns
import com.example.model.SiteSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown size"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatTimestamp(timeMs: Long): String {
        if (timeMs <= 0L) return "Recently"
        val now = System.currentTimeMillis()
        val diff = now - timeMs
        return when {
            diff < 60_000L -> "Just now"
            diff < 3_600_000L -> "${diff / 60_000L}m ago"
            diff < 86_400_000L -> SimpleDateFormat("h:mm a", Locale.US).format(Date(timeMs))
            else -> SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(timeMs))
        }
    }

    fun extractDisplayHost(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            val host = Uri.parse(url).host.orEmpty()
            host.removePrefix("www.")
        }.getOrDefault(url)
    }

    fun resolveSearchOrUrl(rawInput: String, activeSite: SiteSource): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val hasScheme = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        if (hasScheme) {
            return if (trimmed.startsWith("http://", ignoreCase = true)) {
                "https://" + trimmed.substring(7)
            } else {
                trimmed
            }
        }

        val looksLikeDomain = !trimmed.contains(' ') &&
            Patterns.WEB_URL.matcher(trimmed).matches() &&
            trimmed.contains('.')
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            activeSite.buildSearchUrl(trimmed)
        }
    }
}
