package org.hackertube.android.util

import java.util.Locale

fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}

fun formatDurationMs(ms: Long): String = formatDuration((ms / 1000L).coerceAtLeast(0L)).ifEmpty { "0:00" }

fun formatCount(n: Long): String = when {
    n >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", n / 1_000_000_000.0)
    n >= 1_000_000L -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 1_000L -> String.format(Locale.US, "%.1fK", n / 1_000.0)
    n > 0L -> n.toString()
    else -> "0"
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1_024L -> String.format(Locale.US, "%.0f KB", bytes / 1_024.0)
    else -> "$bytes B"
}

fun sanitizeFileName(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim('.', ' ')
        .take(90)
        .trimEnd('.', ' ')
        .ifBlank { "hackertube_video" }

internal fun isYouTubeHost(host: String): Boolean {
    val h = host.lowercase(Locale.ROOT)
    return h == "youtube.com" || h.endsWith(".youtube.com") ||
        h == "youtu.be" || h.endsWith(".youtu.be") ||
        h == "googlevideo.com" || h.endsWith(".googlevideo.com")
}
