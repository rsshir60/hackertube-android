package org.hackertube.extractor

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request

class ExtractorLogicTest {
    private val extractor = NewPipeVideoExtractor(
        OkHttpDownloader(OkHttpClient(), YouTubeCookieJar())
    )

    @Test
    fun extractsVideoIdsFromAllSupportedUrls() {
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("jbkSRLYSojo"))
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("https://www.youtube.com/watch?v=jbkSRLYSojo&t=30"))
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("https://youtu.be/jbkSRLYSojo"))
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("https://hackertube.org/watch/jbkSRLYSojo"))
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("https://youtube.com/shorts/jbkSRLYSojo"))
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("https://www.youtube-nocookie.com/embed/jbkSRLYSojo?rel=0"))
        assertEquals("jbkSRLYSojo", extractor.extractVideoId("https://m.youtube.com/v/jbkSRLYSojo"))
        assertNull(extractor.extractVideoId("https://www.youtube.com/watch?v=jbkSRLYSojo1234"))
        assertNull(extractor.extractVideoId("https://example.com/not-a-video"))
    }

    @Test
    fun buildsDownloadOptionsWithMp4MuxingAndAudioOnly() {
        val m4a = StreamTrack(
            url = "https://example/a.m4a", formatName = "M4A", mimeType = "audio/mp4",
            resolution = "", height = 0, fps = 0, bitrate = 128_000, codec = "mp4a.40.2",
            isVideoOnly = false, isAudioOnly = true, contentLength = 1_000_000, itag = 140,
            delivery = StreamDelivery.PROGRESSIVE
        )
        val v1080 = StreamTrack(
            url = "https://example/v1080.mp4", formatName = "MPEG_4", mimeType = "video/mp4",
            resolution = "1080p", height = 1080, fps = 30, bitrate = 2_000_000, codec = "avc1.640028",
            isVideoOnly = true, isAudioOnly = false, contentLength = 10_000_000, itag = 137,
            delivery = StreamDelivery.PROGRESSIVE
        )
        val muxed720 = StreamTrack(
            url = "https://example/m720.mp4", formatName = "MPEG_4", mimeType = "video/mp4",
            resolution = "720p", height = 720, fps = 30, bitrate = 1_000_000, codec = "avc1.4d401f",
            isVideoOnly = false, isAudioOnly = false, contentLength = 8_000_000, itag = 22,
            delivery = StreamDelivery.PROGRESSIVE
        )
        val info = ExtractedStreamInfo(
            videoId = "jbkSRLYSojo", title = "Test", uploader = "BBC", uploaderUrl = "", uploaderAvatarUrl = null,
            viewCount = 100, likeCount = 10, durationSeconds = 100, uploadDate = "2020-01-01",
            description = "", thumbnailUrl = "", muxedVideoStreams = listOf(muxed720),
            videoOnlyStreams = listOf(v1080), audioStreams = listOf(m4a),
            dashMpdUrl = null, hlsUrl = null, subtitles = emptyList(), chapters = emptyList(),
            relatedItems = emptyList(), isLive = false, ageLimit = 0, category = "", extractedAtMs = System.currentTimeMillis()
        )

        val options = extractor.listDownloadOptions(info)
        assertTrue(options.any { it.requiresMux && it.videoTrack?.height == 1080 && it.estimatedBytes == 11_000_000L })
        assertTrue(options.any { !it.requiresMux && !it.isAudioOnly && it.videoTrack?.height == 720 })
        assertNotNull(options.firstOrNull { it.isAudioOnly && it.container == "m4a" })
    }

    @Test
    fun cookieJarSanitizesControlCharsAndHandlesDeletion() {
        val jar = YouTubeCookieJar()
        jar.customCookieHeader = "SID=abc\r\n; BAD\nKEY=val\r"
        jar.applySetCookie("PREF=f1=50000000; Path=/")
        val header = jar.buildHeader()
        assertFalse('\r' in header || '\n' in header)
        assertTrue("PREF=f1=50000000" in header)

        jar.applySetCookie("PREF=gone; Max-Age=0; Path=/")
        assertFalse("PREF=" in jar.buildHeader())
    }

    @Test
    fun downloadOptionsSkipDashAndAvoidAutoDubbedAudio() {
        val origAudio = StreamTrack(
            url = "https://example/orig.m4a", formatName = "M4A", mimeType = "audio/mp4",
            resolution = "", height = 0, fps = 0, bitrate = 128_000, codec = "mp4a.40.2",
            isVideoOnly = false, isAudioOnly = true, contentLength = 1_000_000, itag = 140,
            delivery = StreamDelivery.PROGRESSIVE, isAutoDubbed = false
        )
        val dubbedAudio = origAudio.copy(url = "https://example/dub.m4a", bitrate = 256_000, itag = 141, isAutoDubbed = true)
        val dashVideo = StreamTrack(
            url = "https://example/manifest.mpd", formatName = "MPEG_4", mimeType = "video/mp4",
            resolution = "1080p", height = 1080, fps = 30, bitrate = 2_000_000, codec = "avc1.640028",
            isVideoOnly = true, isAudioOnly = false, contentLength = 10_000_000, itag = 137,
            delivery = StreamDelivery.DASH
        )
        val webmMuxed = StreamTrack(
            url = "https://example/m360.webm", formatName = "WEBM", mimeType = "video/webm",
            resolution = "360p", height = 360, fps = 30, bitrate = 500_000, codec = "vp9",
            isVideoOnly = false, isAudioOnly = false, contentLength = 3_000_000, itag = 43,
            delivery = StreamDelivery.PROGRESSIVE
        )
        val info = ExtractedStreamInfo(
            videoId = "jbkSRLYSojo", title = "Test", uploader = "BBC", uploaderUrl = "", uploaderAvatarUrl = null,
            viewCount = 100, likeCount = 10, durationSeconds = 100, uploadDate = "2020-01-01",
            description = "", thumbnailUrl = "", muxedVideoStreams = listOf(webmMuxed),
            videoOnlyStreams = listOf(dashVideo), audioStreams = listOf(dubbedAudio, origAudio),
            dashMpdUrl = null, hlsUrl = null, subtitles = emptyList(), chapters = emptyList(),
            relatedItems = emptyList(), isLive = false, ageLimit = 0, category = "", extractedAtMs = System.currentTimeMillis()
        )

        assertEquals(140, extractor.selectBestAudio(info, preferM4a = true)?.itag)
        val opts = extractor.listDownloadOptions(info)
        assertFalse(opts.any { it.videoTrack?.delivery == StreamDelivery.DASH })
        assertTrue(opts.any { it.videoTrack?.itag == 43 && it.container == "webm" })
    }

    @Test
    fun downloaderDoesNotLeakCookiesToNonYouTubeHosts() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            server.start()
            val jar = YouTubeCookieJar()
            jar.mergeFromHeader("SAPISID=secret123")
            val downloader = OkHttpDownloader(OkHttpClient(), jar)
            downloader.execute(
                Request.Builder()
                    .httpMethod("GET")
                    .url(server.url("/test").toString())
                    .build()
            )
            val req = server.takeRequest()
            assertNull(req.getHeader("Cookie"))
        }
    }

    @Test
    fun listAudioLanguageOptionsDeduplicatesAndOrdersOriginalFirst() {
        val enM4aLow = StreamTrack(
            url = "https://example/en-48.m4a", formatName = "M4A", mimeType = "audio/mp4",
            resolution = "", height = 0, fps = 0, bitrate = 48_000, codec = "mp4a.40.5",
            isVideoOnly = false, isAudioOnly = true, contentLength = 500_000, itag = 139,
            delivery = StreamDelivery.PROGRESSIVE, audioTrackName = "English", isAutoDubbed = false,
            audioTrackId = "en.4", audioLanguageTag = "en"
        )
        val enM4aHigh = enM4aLow.copy(url = "https://example/en-128.m4a", bitrate = 128_000, codec = "mp4a.40.2", itag = 140)
        val enOpusHigh = enM4aLow.copy(
            url = "https://example/en-160.webm", formatName = "WEBMA_OPUS", mimeType = "audio/webm",
            bitrate = 160_000, codec = "opus", itag = 251
        )
        val esDub = StreamTrack(
            url = "https://example/es-128.m4a", formatName = "M4A", mimeType = "audio/mp4",
            resolution = "", height = 0, fps = 0, bitrate = 128_000, codec = "mp4a.40.2",
            isVideoOnly = false, isAudioOnly = true, contentLength = 1_000_000, itag = 140,
            delivery = StreamDelivery.PROGRESSIVE, audioTrackName = "Spanish", isAutoDubbed = true,
            audioTrackId = "es.10", audioLanguageTag = "es"
        )
        val deDub = esDub.copy(
            url = "https://example/de-128.m4a", audioTrackName = "German",
            audioTrackId = "de.10", audioLanguageTag = "de"
        )
        val enDub = esDub.copy(
            url = "https://example/en-desc.m4a", audioTrackName = "English descriptive",
            audioTrackId = "en.10", audioLanguageTag = "en"
        )
        val blankUrl = deDub.copy(url = "", audioTrackName = "French", audioLanguageTag = "fr")
        val info = ExtractedStreamInfo(
            videoId = "jbkSRLYSojo", title = "Test", uploader = "BBC", uploaderUrl = "", uploaderAvatarUrl = null,
            viewCount = 100, likeCount = 10, durationSeconds = 100, uploadDate = "2020-01-01",
            description = "", thumbnailUrl = "", muxedVideoStreams = emptyList(),
            videoOnlyStreams = emptyList(),
            audioStreams = listOf(esDub, enOpusHigh, enM4aLow, deDub, enM4aHigh, enDub, blankUrl),
            dashMpdUrl = null, hlsUrl = null, subtitles = emptyList(), chapters = emptyList(),
            relatedItems = emptyList(), isLive = false, ageLimit = 0, category = "", extractedAtMs = System.currentTimeMillis()
        )

        val options = extractor.listAudioLanguageOptions(info)
        assertEquals(4, options.size)
        // Original first (progressive MP4/AAC preferred over Opus at deduplication), then dubbed sorted alphabetically.
        assertEquals("en.4", options[0].audioTrackId)
        assertEquals(140, options[0].itag)
        assertEquals(128_000, options[0].bitrate)
        assertFalse(options[0].isAutoDubbed)
        assertEquals("en.10", options[1].audioTrackId)
        assertEquals("de.10", options[2].audioTrackId)
        assertEquals("es.10", options[3].audioTrackId)
    }

    @Test
    fun poTokenProviderCachesInvalidatesAndAppliesNegativeBackoff() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"visitorData":"vis1","playerRequestPoToken":"pot1","streamingDataPoToken":"spot1"}"""
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"visitorData":"vis2","playerRequestPoToken":"pot2","streamingDataPoToken":"spot2"}"""
                )
            )
            server.enqueue(MockResponse().setResponseCode(500))
            server.start()

            val provider = HttpPoTokenProvider(OkHttpClient(), endpointProvider = { server.url("/").toString() })
            val first = provider.getWebClientPoToken("jbkSRLYSojo")
            assertEquals("pot1", first?.playerRequestPoToken)
            assertEquals("spot1", provider.getCachedPoToken("jbkSRLYSojo")?.streamingDataPoToken)
            assertEquals(1, server.requestCount)

            // Cache hit does not refetch.
            assertEquals("vis1", provider.getWebClientPoToken("jbkSRLYSojo")?.visitorData)
            assertEquals(1, server.requestCount)

            // Invalidate clears only that video's cached token.
            provider.invalidate("jbkSRLYSojo")
            assertNull(provider.getCachedPoToken("jbkSRLYSojo"))
            assertEquals("pot2", provider.getWebClientPoToken("jbkSRLYSojo")?.playerRequestPoToken)
            assertEquals(2, server.requestCount)

            // 500 activates negative backoff so immediate retry does not hammer helper.
            provider.invalidate("jbkSRLYSojo")
            assertNull(provider.getWebClientPoToken("jbkSRLYSojo"))
            assertEquals(3, server.requestCount)
            assertNull(provider.getWebClientPoToken("otherVideo1"))
            assertEquals(3, server.requestCount)

            // clear() resets cooldown and cache.
            provider.clear()
        }
    }

    @Test
    fun xtagsProtobufIsInitializedAndCodecPrefersH264ThenVp9ThenAv1() {
        val xtagsClass = Class.forName("org.schabi.newpipe.extractor.services.youtube.protos.video.Xtags\$XTags")
        val defaultInstance = xtagsClass.getMethod("getDefaultInstance").invoke(null)
        val initialized = xtagsClass.getMethod("isInitialized").invoke(defaultInstance) as Boolean
        assertTrue(initialized)

        val audio = StreamTrack(
            url = "https://example/a.m4a", formatName = "M4A", mimeType = "audio/mp4",
            resolution = "", height = 0, fps = 0, bitrate = 128_000, codec = "mp4a.40.2",
            isVideoOnly = false, isAudioOnly = true, contentLength = 1_000_000, itag = 140,
            delivery = StreamDelivery.PROGRESSIVE
        )
        val av1 = audio.copy(
            url = "https://example/v-av1.mp4", formatName = "MPEG_4", mimeType = "video/mp4",
            resolution = "1080p", height = 1080, fps = 30, bitrate = 1_800_000, codec = "av01.0.08M.08",
            isVideoOnly = true, isAudioOnly = false, itag = 399
        )
        val vp9 = av1.copy(url = "https://example/v-vp9.webm", formatName = "WEBM", mimeType = "video/webm", codec = "vp9", itag = 248)
        val h264 = av1.copy(url = "https://example/v-h264.mp4", codec = "avc1.640028", itag = 137)

        val base = ExtractedStreamInfo(
            videoId = "jbkSRLYSojo", title = "Test", uploader = "BBC", uploaderUrl = "", uploaderAvatarUrl = null,
            viewCount = 100, likeCount = 10, durationSeconds = 100, uploadDate = "2020-01-01",
            description = "", thumbnailUrl = "", muxedVideoStreams = emptyList(),
            videoOnlyStreams = listOf(av1, vp9, h264), audioStreams = listOf(audio),
            dashMpdUrl = null, hlsUrl = null, subtitles = emptyList(), chapters = emptyList(),
            relatedItems = emptyList(), isLive = false, ageLimit = 0, category = "", extractedAtMs = System.currentTimeMillis()
        )
        assertEquals(137, extractor.selectBestMuxedOrAdaptiveVideo(base, 1080, "AUTO").first?.itag)
        val noH264 = base.copy(videoOnlyStreams = listOf(av1, vp9))
        assertEquals(248, extractor.selectBestMuxedOrAdaptiveVideo(noH264, 1080, "AUTO").first?.itag)
        assertEquals(399, extractor.selectBestMuxedOrAdaptiveVideo(base, 1080, "AV1").first?.itag)
    }
}
