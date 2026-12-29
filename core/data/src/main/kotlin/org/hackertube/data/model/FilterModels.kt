package org.hackertube.data.model

import java.time.Year
import java.util.Locale

enum class ThemeMode(val label: String) {
    SYSTEM("System default"),
    LIGHT("Light"),
    DARK("Dark (HackerTube)"),
    OLED("OLED True Black")
}

enum class ThumbnailSource(val label: String) {
    MIDPOINT_FRAME("Midpoint frame (anti-clickbait)"),
    UPLOADER("Uploader thumbnail")
}

enum class BackgroundPlayPolicy(val label: String) {
    ALWAYS("Always"),
    HEADPHONES_ONLY("Headphones only"),
    OFF("Off")
}

enum class VideoSort(val wireKey: String, val label: String) {
    BEST("", "Best first"),
    RECENT("recent", "Recently recommended"),
    DATE("date", "Upload date"),
    OLD("old", "Oldest first"),
    VIEWS("views", "View count"),
    LIKED("liked", "Like ratio"),
    HN("hn", "Most recommended")
}

data class VideoFilter(
    val areaId: String = "",
    val categoryId: String = "",
    val date: String = "",       // year | 2020s | 2010s | 2000s
    val contentType: String = "",// talk | lecture | explainer | tutorial | documentary | interview | demo | commentary | comedy | music | course
    val duration: String = "",   // short | medium | long | xlong
    val gemsOnly: Boolean = false,
    val evergreenOnly: Boolean = false,
    val sort: VideoSort = VideoSort.BEST
) {
    val activeCount: Int
        get() = listOf(
            date.isNotBlank(),
            contentType.isNotBlank(),
            duration.isNotBlank(),
            gemsOnly,
            evergreenOnly,
            sort != VideoSort.BEST
        ).count { it }
}

fun thumbnailUrlFor(vid: String, source: ThumbnailSource, fallbackUploader: String = ""): String {
    if (vid.isBlank()) return fallbackUploader
    return when (source) {
        ThumbnailSource.MIDPOINT_FRAME -> "https://i.ytimg.com/vi/$vid/hq2.jpg"
        ThumbnailSource.UPLOADER -> "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
    }
}

private fun escapeLike(value: String): String =
    value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

fun buildHackerTubeQuery(
    filter: VideoFilter,
    hideNews: Boolean,
    excludeSeen: List<String> = emptyList(),
    seed: Int = 0,
    limit: Int = 36,
    offset: Int = 0,
    currentYear: Int = Year.now().value,
    excludeSeenFromDb: Boolean = false
): Pair<String, Array<Any>> {
    val where = mutableListOf<String>()
    val args = mutableListOf<Any>()

    if (hideNews && !filter.evergreenOnly) {
        where += "shelfLife != 'news'"
    }
    if (filter.areaId.isNotBlank()) {
        where += "(',' || areaIdsCsv || ',') LIKE ? ESCAPE '\\'"
        args += "%,${escapeLike(filter.areaId.trim())},%"
    }
    if (filter.categoryId.isNotBlank()) {
        where += "(',' || categoryIdsCsv || ',') LIKE ? ESCAPE '\\'"
        args += "%,${escapeLike(filter.categoryId.trim())},%"
    }
    when (filter.date) {
        "year" -> {
            where += "(publishedYear >= ? OR hnLastYear >= ?)"
            args += currentYear
            args += currentYear
        }
        "2020s" -> where += "(publishedYear BETWEEN 2020 AND 2029 OR (publishedYear = 0 AND hnFirstYear >= 2020))"
        "2010s" -> where += "(publishedYear BETWEEN 2010 AND 2019 OR (publishedYear = 0 AND hnFirstYear BETWEEN 2010 AND 2019))"
        "2000s" -> where += "(publishedYear BETWEEN 2000 AND 2009 OR (publishedYear = 0 AND hnFirstYear BETWEEN 2000 AND 2009))"
    }
    if (filter.contentType.isNotBlank()) {
        where += "contentType = ?"
        args += filter.contentType
    }
    when (filter.duration) {
        "short" -> where += "durationS > 0 AND durationS < 240"
        "medium" -> where += "durationS BETWEEN 240 AND 1200"
        "long" -> where += "durationS BETWEEN 1201 AND 3600"
        "xlong" -> where += "durationS > 3600"
    }
    if (filter.gemsOnly) {
        where += "hnRecommenders >= 3 AND views > 0 AND views < 250000"
    }
    if (filter.evergreenOnly) {
        where += "shelfLife = 'evergreen'"
    }
    if (excludeSeenFromDb) {
        where += "vid NOT IN (SELECT vid FROM library_state WHERE seen = 1)"
    } else if (excludeSeen.isNotEmpty()) {
        val capped = excludeSeen.take(150)
        where += "vid NOT IN (${capped.joinToString(",") { "?" }})"
        args.addAll(capped)
    }

    val whereSql = if (where.isEmpty()) "" else "WHERE ${where.joinToString(" AND ")}"
    val orderSql = when (filter.sort) {
        VideoSort.BEST -> if (seed != 0) {
            // Deterministic seeded home shuffle weighted toward high-HN-score videos.
            "ORDER BY ((rowid * 2654435761 + ?) & 65535) / 65536.0 * (hnScore + 1.0) DESC, vid ASC"
        } else {
            "ORDER BY hnScore DESC, hnRecommenders DESC, vid ASC"
        }
        VideoSort.RECENT -> "ORDER BY hnLastRec DESC, hnScore DESC, vid ASC"
        VideoSort.DATE -> "ORDER BY published DESC, hnFirstYear DESC, vid ASC"
        VideoSort.OLD -> "ORDER BY CASE WHEN publishedYear > 0 THEN publishedYear WHEN hnFirstYear > 0 THEN hnFirstYear ELSE 9999 END ASC, hnScore DESC, vid ASC"
        VideoSort.VIEWS -> "ORDER BY views DESC, hnScore DESC, vid ASC"
        VideoSort.LIKED -> "ORDER BY CASE WHEN views > 0 THEN CAST(likes AS REAL) / views ELSE 0.0 END DESC, hnScore DESC, vid ASC"
        VideoSort.HN -> "ORDER BY hnRecommenders DESC, hnStrongRecs DESC, hnScore DESC, vid ASC"
    }
    if (filter.sort == VideoSort.BEST && seed != 0) {
        args += seed.toLong()
    }
    args += limit.coerceAtLeast(1)
    args += offset.coerceAtLeast(0)
    return "SELECT * FROM videos $whereSql $orderSql LIMIT ? OFFSET ?" to args.toTypedArray()
}

fun toFtsQuery(raw: String): String {
    val tokens = raw.trim()
        .replace(Regex("[^A-Za-z0-9_ ]"), " ")
        .split(Regex("\\s+"))
        .map { it.lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return ""
    val hasMultiChar = tokens.any { it.length >= 2 }
    return if (hasMultiChar) {
        tokens.joinToString(" AND ") { if (it.length >= 2) "$it*" else it }
    } else {
        tokens.filter { it == "c" || it == "r" || it == "d" || it == "j" }.joinToString(" AND ")
    }
}
