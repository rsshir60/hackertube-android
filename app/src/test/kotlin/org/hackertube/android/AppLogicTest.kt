package org.hackertube.android

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import org.hackertube.android.player.PlayerController
import org.hackertube.android.util.MAX_PIP_ASPECT_RATIO
import org.hackertube.android.util.MIN_PIP_ASPECT_RATIO
import org.hackertube.android.util.clampPipAspectRatio
import org.hackertube.android.util.formatBytes
import org.hackertube.android.util.formatCount
import org.hackertube.android.util.formatDuration
import org.hackertube.android.util.formatDurationMs
import org.hackertube.android.util.formatEta
import org.hackertube.android.util.isYouTubeHost
import org.hackertube.android.util.sanitizeFileName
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
}
