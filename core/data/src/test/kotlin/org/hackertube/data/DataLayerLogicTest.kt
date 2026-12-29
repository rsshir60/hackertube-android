package org.hackertube.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.hackertube.data.backup.BackupPlaylistDto
import org.hackertube.data.backup.HackerTubeBackupDto
import org.hackertube.data.model.VideoFilter
import org.hackertube.data.model.VideoSort
import org.hackertube.data.model.buildHackerTubeQuery
import org.hackertube.data.model.toFtsQuery
import org.hackertube.data.remote.ApiHnStatsDto
import org.hackertube.data.remote.ApiVideoDto
import org.hackertube.data.remote.ArchiveHnDto
import org.hackertube.data.remote.ArchiveVideoDto
import org.hackertube.data.remote.HackerTubeApiClient
import org.hackertube.data.remote.toEntity
import org.hackertube.data.sync.SeedImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DataLayerLogicTest {
    @Test
    fun mapsArchiveAndApiVideoDtosToConsistentEntityFields() {
        val archive = ArchiveVideoDto(
            vid = "fNk_zzaMoSs", title = "Vectors", channel = "3Blue1Brown",
            hn = ArchiveHnDto(mentions = 20, recommenders = 17, recMonths = 18, strongRecs = 14, firstYear = 2018, lastYear = 2026),
            score = 25.0
        ).toEntity(now = 1L)

        val api = ApiVideoDto(
            vid = "fNk_zzaMoSs", title = "Vectors", channel = "3Blue1Brown",
            durationS = 592, views = 12_988_516, likes = 241_663, published = "2016-08-06T00:05:49Z",
            hn = ApiHnStatsDto(mentions = 20, recommenders = 17, recMonths = 18, strong = 14, first = "2018", last = "2026", lastRec = "2026-09"),
            score = 25.0
        ).toEntity(detailFetched = true, now = 1L)

        assertEquals(archive.hnStrongRecs, api.hnStrongRecs)
        assertEquals(archive.hnFirstYear, api.hnFirstYear)
        assertEquals(archive.hnLastYear, api.hnLastYear)
        assertEquals(592L, api.durationS)
        assertEquals(2016, api.publishedYear)
        assertEquals("2026-09", api.hnLastRec)
    }

    @Test
    fun buildsFilterSqlAndFtsQuerySafely() {
        val (sql, args) = buildHackerTubeQuery(
            filter = VideoFilter(
                areaId = "software",
                categoryId = "compilers",
                duration = "xlong",
                gemsOnly = true,
                evergreenOnly = true,
                sort = VideoSort.HN
            ),
            hideNews = true,
            limit = 20,
            offset = 40
        )
        assertTrue(sql.contains("durationS > 3600"))
        assertTrue(sql.contains("shelfLife = 'evergreen'"))
        assertTrue(sql.contains("ORDER BY hnRecommenders DESC"))
        assertEquals(4, args.size)
        assertEquals("compiler* AND rust*", toFtsQuery("compiler! rust?"))
        assertEquals("not* AND near* AND or*", toFtsQuery("NOT NEAR OR"))
    }

    @Test
    fun escapesLikeWildcardsUsesCurrentYearAndOrdersUnknownDatesLast() {
        val (sql, args) = buildHackerTubeQuery(
            filter = VideoFilter(
                areaId = "a_b%c\\d",
                date = "year",
                sort = VideoSort.OLD
            ),
            hideNews = false,
            limit = -5,
            offset = -1,
            currentYear = 2027
        )
        assertTrue(sql.contains("ESCAPE '\\'"))
        assertTrue(args[0] == "%,a\\_b\\%c\\\\d,%")
        assertTrue(args[1] == 2027 && args[2] == 2027)
        assertTrue(sql.contains("ELSE 9999 END ASC"))
        assertEquals(1, args[3])
        assertEquals(0, args[4])
    }

    @Test
    fun encodesStancesSafelyAndRoundTripsBackupDto() {
        val entity = ArchiveVideoDto(
            vid = "jbkSRLYSojo",
            title = "Test",
            hn = ArchiveHnDto(stances = mapOf("strong\"rec" to 3))
        ).toEntity(now = 1L)
        assertEquals("https://i.ytimg.com/vi/jbkSRLYSojo/hq2.jpg", entity.thumbnailUrl)
        val decodedStances = Json.decodeFromString<Map<String, Int>>(entity.stancesJson)
        assertEquals(3, decodedStances["strong\"rec"])

        val codec = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val backup = HackerTubeBackupDto(
            likes = listOf("jbkSRLYSojo"),
            later = listOf("fNk_zzaMoSs"),
            resumeMs = mapOf("jbkSRLYSojo" to 12_500L),
            playlists = listOf(BackupPlaylistDto(name = "Math", vids = listOf("fNk_zzaMoSs")))
        )
        val raw = codec.encodeToString(backup)
        val restored = codec.decodeFromString<HackerTubeBackupDto>(raw)
        assertEquals(backup.likes, restored.likes)
        assertEquals(backup.resumeMs, restored.resumeMs)
        assertEquals(backup.playlists, restored.playlists)
    }

    @Test
    fun everySortIncludesVidTieBreakerAndSeenSubquery() {
        for (sort in VideoSort.entries) {
            val (sql, _) = buildHackerTubeQuery(
                filter = VideoFilter(sort = sort),
                hideNews = true,
                seed = if (sort == VideoSort.BEST) 42 else 0,
                excludeSeenFromDb = true
            )
            assertTrue("Missing vid tie-breaker for $sort: $sql", sql.contains(", vid ASC LIMIT ? OFFSET ?"))
            assertTrue("Missing seen subquery for $sort: $sql", sql.contains("vid NOT IN (SELECT vid FROM library_state WHERE seen = 1)"))
        }
        val (unseededSql, _) = buildHackerTubeQuery(filter = VideoFilter(sort = VideoSort.BEST), hideNews = false, seed = 0)
        assertTrue(unseededSql.contains(", vid ASC LIMIT ? OFFSET ?"))
    }

    @Test
    fun ftsQueryPreservesSingleCharTechTokens() {
        assertEquals("c AND compiler*", toFtsQuery("C++ compiler"))
        assertEquals("r AND stats*", toFtsQuery("R stats"))
        assertEquals("c", toFtsQuery("C"))
        assertEquals("", toFtsQuery("x"))
    }

    @Test
    fun backupDtoAcceptsV1PayloadAndRoundTripsV2Fields() {
        val codec = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val v1Raw = """{"version":1,"likes":["jbkSRLYSojo"],"dislikes":[],"later":["fNk_zzaMoSs"],"seen":["jbkSRLYSojo"]}"""
        val fromV1 = codec.decodeFromString<HackerTubeBackupDto>(v1Raw)
        assertEquals(listOf("jbkSRLYSojo"), fromV1.likes)
        assertTrue(fromV1.watchLaterAt.isEmpty())
        assertTrue(fromV1.recentSearches.isEmpty())

        val v2 = HackerTubeBackupDto(
            version = 2,
            likes = listOf("jbkSRLYSojo"),
            watchLaterAt = mapOf("fNk_zzaMoSs" to 1000L),
            lastWatchedAt = mapOf("jbkSRLYSojo" to 2000L),
            durationMs = mapOf("jbkSRLYSojo" to 600_000L),
            recentSearches = listOf("compilers", "linear algebra")
        )
        val restored = codec.decodeFromString<HackerTubeBackupDto>(codec.encodeToString(v2))
        assertEquals(v2.watchLaterAt, restored.watchLaterAt)
        assertEquals(v2.lastWatchedAt, restored.lastWatchedAt)
        assertEquals(v2.durationMs, restored.durationMs)
        assertEquals(v2.recentSearches, restored.recentSearches)
    }

    @Test
    fun seedImporterSkipsMalformedArchiveJsonlLine() {
        val codec = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        assertNull(SeedImporter.decodeArchiveVideo(codec, "{broken json"))
        val valid = SeedImporter.decodeArchiveVideo(codec, """{"vid":"jbkSRLYSojo","title":"Best stats"}""")
        assertEquals("jbkSRLYSojo", valid?.vid)
    }

    @Test
    fun apiClientSurfacesHttp500ErrorsAndDecodesStats() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"videos":6454,"comments":39834,"recommenders":17500,"first_year":"2007","last_year":"2026","areas":16,"categories":150}"""
                )
            )
            server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
            server.start()

            val api = HackerTubeApiClient(OkHttpClient(), baseUrlProvider = { server.url("/").toString() })
            val stats = api.getStats()
            assertEquals(6454, stats.videos)
            assertEquals(150, stats.categories)

            var threw = false
            try {
                api.getStats()
            } catch (e: IOException) {
                threw = e.message?.contains("HTTP 500") == true
            }
            assertTrue(threw)
        }
    }
}
