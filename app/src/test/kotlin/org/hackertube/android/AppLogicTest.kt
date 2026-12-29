package org.hackertube.android

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.hackertube.android.player.PlayerController
import org.hackertube.android.player.VideoScaleMode
import org.hackertube.android.util.MAX_PIP_ASPECT_RATIO
import org.hackertube.android.util.MIN_PIP_ASPECT_RATIO
import org.hackertube.android.util.clampPipAspectRatio
import org.hackertube.android.util.formatBytes
import org.hackertube.android.util.formatCount
import org.hackertube.android.util.formatDuration
import org.hackertube.android.util.formatDurationMs
import org.hackertube.android.util.formatEta
import org.hackertube.android.util.isYouTubeHost
import org.hackertube.android.util.isYouTubeWebHost
import org.hackertube.android.util.sanitizeFileName
import org.hackertube.extractor.ExtractedStreamInfo
import org.hackertube.extractor.StreamDelivery
import org.hackertube.extractor.StreamTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class AppLogicTest {

    @Test
    fun formatDurationHandlesZeroMinutesAndHours() {
        assertEquals("", formatDuration(0L))
        assertEquals("", formatDuration(-5L))
        assertEquals("0:42", formatDuration(42L))
        assertEquals("5:07", formatDuration(307L))
        assertEquals("1:02:03", formatDuration(3723L))
        assertEquals("0:00", formatDurationMs(0L))
        assertEquals("0:00", formatDurationMs(-1000L))
        assertEquals("1:05", formatDurationMs(65_900L))
    }

    @Test
    fun formatCountAndBytesFormatHumanUnits() {
        assertEquals("0", formatCount(0L))
        assertEquals("999", formatCount(999L))
        assertEquals("1.5K", formatCount(1_500L))
        assertEquals("2.3M", formatCount(2_340_000L))
        assertEquals("1.2B", formatCount(1_200_000_000L))

        assertEquals("0 B", formatBytes(0L))
        assertEquals("512 B", formatBytes(512L))
        assertEquals("2 KB", formatBytes(2_048L))
        assertEquals("1.5 MB", formatBytes(1_572_864L))
        assertEquals("1.00 GB", formatBytes(1_073_741_824L))
    }

    @Test
    fun formatEtaFormatsSecondsMinutesHoursAndGuardsZero() {
        assertEquals("", formatEta(0L, 1_000L))
        assertEquals("", formatEta(1_000L, 0L))
        assertEquals("1s left", formatEta(100L, 1_000L))
        assertEquals("15s left", formatEta(15_000L, 1_000L))
        assertEquals("2m 05s left", formatEta(125_000L, 1_000L))
        assertEquals("1h 10m left", formatEta(4_200_000L, 1_000L))
    }

    @Test
    fun clampPipAspectRatioRespectsAndroidBounds() {
        assertEquals(16f / 9f, clampPipAspectRatio(0, 1080), 0.001f)
        assertEquals(16f / 9f, clampPipAspectRatio(1920, 0), 0.001f)
        assertEquals(16f / 9f, clampPipAspectRatio(1920, 1080), 0.001f)
        assertEquals(4f / 3f, clampPipAspectRatio(1440, 1080), 0.001f)
        assertEquals(MAX_PIP_ASPECT_RATIO, clampPipAspectRatio(4000, 500), 0.001f)
        assertEquals(MIN_PIP_ASPECT_RATIO, clampPipAspectRatio(200, 2000), 0.001f)
    }

    @Test
    fun sanitizeFileNameStripsIllegalCharsDotsAndBlanks() {
        assertEquals("hackertube_video", sanitizeFileName("   ...  "))
        assertEquals("talk_about_C__1_2", sanitizeFileName(".talk:about?C<>1/2."))
        assertTrue(sanitizeFileName("a".repeat(150)).length <= 90)
        assertFalse(sanitizeFileName(".hidden.").startsWith("."))
        assertFalse(sanitizeFileName(".hidden.").endsWith("."))
    }

    @Test
    fun isYouTubeHostEnforcesStrictDomainBoundaries() {
        assertTrue(isYouTubeHost("youtube.com"))
        assertTrue(isYouTubeHost("www.youtube.com"))
        assertTrue(isYouTubeHost("M.YOUTUBE.COM"))
        assertTrue(isYouTubeHost("youtu.be"))
        assertTrue(isYouTubeHost("rr3---sn-abc.googlevideo.com"))

        assertFalse(isYouTubeHost("evil-youtube.com"))
        assertFalse(isYouTubeHost("notgooglevideo.com"))
        assertFalse(isYouTubeHost("fake-youtu.be"))
        assertFalse(isYouTubeHost("youtube.com.evil.org"))
        assertFalse(isYouTubeHost("hackertube.org"))
        assertFalse(isYouTubeHost(""))
    }

    @Test
    fun audioTrackKeyAndLabelDistinguishOriginalAndDubbed() {
        val original = StreamTrack(
            url = "https://rr1.googlevideo.com/a1",
            formatName = "M4A",
            mimeType = "audio/mp4",
            resolution = "",
            height = 0,
            fps = 0,
            bitrate = 128_000,
            codec = "mp4a.40.2",
            isVideoOnly = false,
            isAudioOnly = true,
            contentLength = 1_000L,
            itag = 140,
            delivery = StreamDelivery.PROGRESSIVE,
            audioTrackName = "English",
            isAutoDubbed = false,
            audioLanguageTag = "en"
        )
        val dubbed = original.copy(itag = 141, isAutoDubbed = true)
        val minimal = original.copy(audioTrackName = null, audioLanguageTag = null, audioTrackId = null, itag = 251)

        assertEquals("en:orig", PlayerController.audioTrackKey(original))
        assertEquals("en:dub", PlayerController.audioTrackKey(dubbed))
        assertEquals("251:orig", PlayerController.audioTrackKey(minimal))
        assertEquals("English", PlayerController.audioTrackLabel(original))
        assertEquals("Track 251", PlayerController.audioTrackLabel(minimal))
    }

    @Test
    fun isYouTubeWebHostExcludesGoogleVideoCdn() {
        assertTrue(isYouTubeWebHost("youtube.com"))
        assertTrue(isYouTubeWebHost("www.youtube.com"))
        assertTrue(isYouTubeWebHost("youtu.be"))
        assertFalse(isYouTubeWebHost("rr1.googlevideo.com"))
        assertFalse(isYouTubeWebHost("evil-youtube.com"))
    }

    @Test
    fun buildPlaybackCandidatesBuildsSafeFallbackChain() {
        val vo1080 = StreamTrack(
            url = "https://rr1.googlevideo.com/v1080", formatName = "MPEG_4", mimeType = "video/mp4",
            resolution = "1080p", height = 1080, fps = 30, bitrate = 2_000_000, codec = "avc1.640028",
            isVideoOnly = true, isAudioOnly = false, contentLength = 100L, itag = 137, delivery = StreamDelivery.PROGRESSIVE
        )
        val vo720 = vo1080.copy(url = "https://rr1.googlevideo.com/v720", resolution = "720p", height = 720, itag = 136)
        val mux360 = vo1080.copy(url = "https://rr1.googlevideo.com/m360", resolution = "360p", height = 360, isVideoOnly = false, itag = 18)
        val auEn = StreamTrack(
            url = "https://rr1.googlevideo.com/a_en", formatName = "M4A", mimeType = "audio/mp4",
            resolution = "", height = 0, fps = 0, bitrate = 128_000, codec = "mp4a.40.2",
            isVideoOnly = false, isAudioOnly = true, contentLength = 50L, itag = 140, delivery = StreamDelivery.PROGRESSIVE,
            audioTrackName = "English", audioLanguageTag = "en"
        )
        val auFr = auEn.copy(url = "https://rr1.googlevideo.com/a_fr", itag = 141, audioTrackName = "French", audioLanguageTag = "fr", isAutoDubbed = true)
        val info = ExtractedStreamInfo(
            videoId = "jbkSRLYSojo", title = "Test", uploader = "Chan", uploaderUrl = "", uploaderAvatarUrl = null,
            viewCount = 10, likeCount = 1, durationSeconds = 120, uploadDate = null, description = "", thumbnailUrl = "",
            muxedVideoStreams = listOf(mux360), videoOnlyStreams = listOf(vo1080, vo720), audioStreams = listOf(auEn, auFr),
            dashMpdUrl = "https://rr1.googlevideo.com/dash.mpd", hlsUrl = "https://rr1.googlevideo.com/master.m3u8",
            subtitles = emptyList(), chapters = emptyList(), relatedItems = emptyList(),
            isLive = false, ageLimit = 0, category = "Science", extractedAtMs = 1_000L
        )

        // Default mode: HLS first -> MergingMediaSource -> muxed -> DASH -> safe 720p H.264 -> deduped.
        val normal = PlayerController.buildPlaybackCandidates(info, false, 1080, "AUTO", null, auEn)
        assertEquals(MimeTypes.APPLICATION_M3U8, normal[0].mimeType)
        assertEquals("https://rr1.googlevideo.com/v1080", normal[1].uri)
        assertEquals("https://rr1.googlevideo.com/a_en", normal[1].audioOverlayUrl)
        assertEquals("https://rr1.googlevideo.com/m360", normal[2].uri)
        assertEquals(MimeTypes.APPLICATION_MPD, normal[3].mimeType)
        assertEquals("https://rr1.googlevideo.com/v720", normal[4].uri)
        assertEquals(normal.size, normal.map { Triple(it.uri, it.audioOverlayUrl, it.mimeType) }.toSet().size)

        // Broken audio extraction (audioStreams empty, fNk_zzaMoSs style): still plays HLS!
        val noAudio = info.copy(audioStreams = emptyList(), muxedVideoStreams = emptyList(), dashMpdUrl = null)
        val noAudioCands = PlayerController.buildPlaybackCandidates(noAudio, false, 1080, "AUTO", null, null)
        assertEquals(1, noAudioCands.size)
        assertEquals(MimeTypes.APPLICATION_M3U8, noAudioCands[0].mimeType)

        // Explicit audio language track: MergingMediaSource first -> HLS with preferredAudioLanguage.
        val explicit = PlayerController.buildPlaybackCandidates(info, false, 1080, "AUTO", auFr, auEn)
        assertEquals("https://rr1.googlevideo.com/v1080", explicit[0].uri)
        assertEquals("https://rr1.googlevideo.com/a_fr", explicit[0].audioOverlayUrl)
        assertEquals("fr", explicit[0].preferredAudioLanguage)
        assertEquals(MimeTypes.APPLICATION_M3U8, explicit[1].mimeType)
        assertEquals("fr", explicit[1].preferredAudioLanguage)

        // Audio-only: direct audio -> HLS fallback.
        val audioOnly = PlayerController.buildPlaybackCandidates(info, true, 1080, "AUTO", null, auEn)
        assertEquals("https://rr1.googlevideo.com/a_en", audioOnly[0].uri)
        assertEquals(MimeTypes.APPLICATION_M3U8, audioOnly[1].mimeType)
    }

    @Test
    fun videoScaleModeCyclesPersistsAndFallsBackToFit() {
        val modes = VideoScaleMode.entries
        assertEquals(8, modes.size)
        var cur = VideoScaleMode.FIT
        val visited = mutableListOf<VideoScaleMode>()
        repeat(modes.size) {
            visited += cur
            cur = cur.next()
        }
        assertEquals(modes, visited)
        assertEquals(VideoScaleMode.FIT, cur)

        assertEquals(VideoScaleMode.CROP, VideoScaleMode.fromName("CROP"))
        assertEquals(VideoScaleMode.RATIO_16_9, VideoScaleMode.fromName("RATIO_16_9"))
        assertEquals(VideoScaleMode.FIT, VideoScaleMode.fromName("UNKNOWN_MODE"))
        assertEquals(VideoScaleMode.FIT, VideoScaleMode.fromName(null))
        assertEquals(16f / 9f, VideoScaleMode.RATIO_16_9.forcedAspectRatio ?: 0f, 0.001f)
        assertEquals(4f / 3f, VideoScaleMode.RATIO_4_3.forcedAspectRatio ?: 0f, 0.001f)
    }
}
