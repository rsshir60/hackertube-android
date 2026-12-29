package org.hackertube.sponsorblock

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SponsorBlockClientTest {
    @Test
    fun sha256PrefixUsesLowercaseHexPrefix() {
        val prefix = SponsorBlockClient.sha256Prefix("dQw4w9WgXcQ", 4)
        assertEquals(4, prefix.length)
        assertTrue(prefix.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun filtersCollidingBucketsAndSortsByStart() = runTest {
        MockWebServer().use { server ->
            val videoId = "jbkSRLYSojo"
            val expectedPrefix = SponsorBlockClient.sha256Prefix(videoId, 4)
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    [
                      {
                        "videoID": "otherVideoId",
                        "segments": [{"segment": [10.0, 20.0], "UUID": "wrong", "category": "sponsor", "actionType": "skip"}]
                      },
                      {
                        "videoID": "$videoId",
                        "segments": [
                          {"segment": [60.5, 90.0], "UUID": "seg2", "category": "outro", "actionType": "skip", "videoDuration": 120.0, "votes": 5},
                          {"segment": [5.0, 18.2], "UUID": "seg1", "category": "sponsor", "actionType": "skip", "videoDuration": 120.0, "locked": 1, "votes": 12}
                        ]
                      }
                    ]
                    """.trimIndent()
                )
            )
            server.start()
            val client = SponsorBlockClient(OkHttpClient(), defaultBaseUrl = server.url("/").toString())
            val segments = client.fetchSegments(videoId)

            val request = server.takeRequest()
            assertTrue(request.path!!.startsWith("/api/skipSegments/$expectedPrefix?"))
            assertEquals(2, segments.size)
            assertEquals("seg1", segments[0].uuid)
            assertEquals(5000L, segments[0].startMs)
            assertEquals(18200L, segments[0].endMs)
            assertTrue(segments[0].locked)
            assertEquals("seg2", segments[1].uuid)
        }
    }

    @Test
    fun returnsEmptyOn404() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            server.start()
            val client = SponsorBlockClient(OkHttpClient(), defaultBaseUrl = server.url("/").toString())
            assertTrue(client.fetchSegments("noSegments1").isEmpty())
        }
    }

    @Test
    fun controllerAutoSkipsThenRespectsUndoSuppressionAndMutes() {
        val controller = SponsorBlockPlaybackController()
        val segs = listOf(
            SponsorSegment("s1", 10_000, 20_000, SponsorCategory.SPONSOR, "skip"),
            SponsorSegment("m1", 30_000, 40_000, SponsorCategory.FILLER, "mute")
        )
        val actions = mapOf(
            SponsorCategory.SPONSOR to SegmentAction.AUTO_SKIP,
            SponsorCategory.FILLER to SegmentAction.MUTE
        )

        val first = controller.evaluate(12_000, segs, actions, enabled = true)
        assertEquals(PlaybackSkipCommand.SKIP_TO_END, first.command)
        assertEquals("s1", first.segment?.uuid)

        val undo = controller.consumeLastAutoSkip()
        assertNotNull(undo)
        assertEquals("s1" to 12_000L, undo)
        assertNull(controller.consumeLastAutoSkip())

        val afterSkip = controller.evaluate(15_000, segs, actions, enabled = true)
        assertEquals(PlaybackSkipCommand.NONE, afterSkip.command)

        val mute = controller.evaluate(32_000, segs, actions, enabled = true)
        assertEquals(PlaybackSkipCommand.MUTE_ACTIVE, mute.command)
        assertFalse(mute.unmuteRequired)

        val unmute = controller.evaluate(45_000, segs, actions, enabled = true)
        assertEquals(PlaybackSkipCommand.NONE, unmute.command)
        assertTrue(unmute.unmuteRequired)
    }

    @Test
    fun overlappingDisabledOrSeekbarSegmentDoesNotMaskAutoSkip() {
        val controller = SponsorBlockPlaybackController()
        val segs = listOf(
            SponsorSegment("f1", 5_000, 30_000, SponsorCategory.FILLER, "skip"),
            SponsorSegment("s1", 10_000, 20_000, SponsorCategory.SPONSOR, "skip"),
            SponsorSegment("p1", 35_000, 45_000, SponsorCategory.SPONSOR, "poi")
        )
        val actions = mapOf(
            SponsorCategory.FILLER to SegmentAction.SEEKBAR_ONLY,
            SponsorCategory.SPONSOR to SegmentAction.AUTO_SKIP
        )
        val eval = controller.evaluate(12_000, segs, actions, enabled = true)
        assertEquals(PlaybackSkipCommand.SKIP_TO_END, eval.command)
        assertEquals("s1", eval.segment?.uuid)

        val poiEval = controller.evaluate(38_000, segs, actions, enabled = true)
        assertEquals(PlaybackSkipCommand.NONE, poiEval.command)
    }

    @Test
    fun trimsBaseUrlCanonicalizesCacheKeyAndDropsInvalidSegments() = runTest {
        MockWebServer().use { server ->
            val videoId = "jbkSRLYSojo"
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    [
                      {
                        "videoID": "$videoId",
                        "segments": [
                          {"segment": [20.0, 10.0], "UUID": "inverted", "category": "sponsor", "actionType": "skip"},
                          {"segment": [5.0, 5.0], "UUID": "zero", "category": "sponsor", "actionType": "skip"},
                          {"segment": [5.0, 12.0], "UUID": "ok", "category": "sponsor", "actionType": "skip"}
                        ]
                      }
                    ]
                    """.trimIndent()
                )
            )
            server.start()
            val baseWithSpaces = "  ${server.url("/")}  "
            val client = SponsorBlockClient(OkHttpClient(), defaultBaseUrl = baseWithSpaces)
            val first = client.fetchSegments(videoId, linkedSetOf(SponsorCategory.SPONSOR, SponsorCategory.INTRO))
            val second = client.fetchSegments(videoId, linkedSetOf(SponsorCategory.INTRO, SponsorCategory.SPONSOR))
            assertEquals(1, server.requestCount)
            assertEquals(listOf("ok"), first.map { it.uuid })
            assertEquals(first, second)
        }
    }

    @Test
    fun deArrowKeysCacheByBaseUrlAndRydClampsRating() = runTest {
        MockWebServer().use { serverA ->
            MockWebServer().use { serverB ->
                val vid = "jbkSRLYSojo"
                serverA.enqueue(
                    MockResponse().setResponseCode(200).setBody(
                        """{"$vid":{"titles":[{"title":">Clean title","original":false,"votes":2}],"thumbnails":[{"timestamp":-1.0,"original":false,"votes":5}]}}"""
                    )
                )
                serverB.enqueue(
                    MockResponse().setResponseCode(200).setBody(
                        """{"$vid":{"titles":[{"title":"Alt mirror title","original":false,"votes":2}],"thumbnails":[{"timestamp":42.5,"original":false,"votes":5}]}}"""
                    )
                )
                serverA.enqueue(
                    MockResponse().setResponseCode(200).setBody(
                        """{"id":"$vid","likes":10,"dislikes":2,"rating":9.5,"viewCount":100}"""
                    )
                )
                serverA.start()
                serverB.start()

                val deArrow = DeArrowClient(OkHttpClient())
                val a = deArrow.fetchBranding(vid, " ${serverA.url("/")} ")
                val b = deArrow.fetchBranding(vid, serverB.url("/").toString())
                assertEquals("Clean title", a?.title)
                assertNull(a?.thumbnailTimeSeconds)
                assertEquals("Alt mirror title", b?.title)
                assertEquals(42.5, b?.thumbnailTimeSeconds)

                val ryd = ReturnYouTubeDislikeClient(OkHttpClient(), baseUrl = " ${serverA.url("/")} ")
                val votes = ryd.fetchVotes(vid)
                assertEquals(5.0, votes?.rating)
            }
        }
    }
}
