package org.hackertube.android.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Zero-bloat stream-copy remuxer combining downloaded MP4 video-only (H.264/AV1)
 * and M4A audio-only (AAC) tracks into a single playable MP4 without re-encoding or FFmpeg.
 */
object Media3StreamMuxer {
    fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var succeeded = false

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val vTrackIndex = findTrack(videoExtractor, "video/")
                ?: error("No video track found in ${videoFile.name}")
            val aTrackIndex = findTrack(audioExtractor, "audio/")
                ?: error("No audio track found in ${audioFile.name}")

            videoExtractor.selectTrack(vTrackIndex)
            audioExtractor.selectTrack(aTrackIndex)

            val vFormat = videoExtractor.getTrackFormat(vTrackIndex)
            val aFormat = audioExtractor.getTrackFormat(aTrackIndex)

            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideo = muxer.addTrack(vFormat)
            val outAudio = muxer.addTrack(aFormat)
            muxer.start()

            val videoSamples = copySamples(videoExtractor, muxer, outVideo, vFormat)
            val audioSamples = copySamples(audioExtractor, muxer, outAudio, aFormat)
            if (videoSamples <= 0 || audioSamples <= 0) {
                error("Missing media samples (video=$videoSamples, audio=$audioSamples)")
            }
            muxer.stop()
            succeeded = true
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor.release() } catch (_: Exception) {}
            if (!succeeded && outputFile.exists()) {
                outputFile.delete()
            }
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return null
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outputTrack: Int,
        format: MediaFormat
    ): Int {
        val maxSize = try {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
        } catch (_: Exception) {
            1 * 1024 * 1024
        }.coerceIn(256 * 1024, 16 * 1024 * 1024)
        var buffer = ByteBuffer.allocateDirect(maxSize)
        val info = MediaCodec.BufferInfo()
        var lastPtsUs = -1L
        var written = 0

        while (true) {
            val expectedSize = extractor.sampleSize
            if (expectedSize > buffer.capacity() && expectedSize <= 64L * 1024L * 1024L) {
                val nextCap = (expectedSize + expectedSize / 4).toInt()
                buffer = ByteBuffer.allocateDirect(nextCap)
            }
            val size = try {
                extractor.readSampleData(buffer, 0)
            } catch (_: IllegalArgumentException) {
                val nextCap = (buffer.capacity() * 2).coerceAtMost(64 * 1024 * 1024)
                if (nextCap <= buffer.capacity()) throw IllegalStateException("Media sample exceeds buffer limit")
                buffer = ByteBuffer.allocateDirect(nextCap)
                extractor.readSampleData(buffer, 0)
            }
            if (size < 0) break
            var pts = extractor.sampleTime
            if (pts < 0L) break
            // Enforce monotonic timestamps for strict Android MediaMuxer compliance.
            if (pts <= lastPtsUs) pts = lastPtsUs + 1L
            lastPtsUs = pts

            info.offset = 0
            info.size = size
            info.presentationTimeUs = pts
            info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(outputTrack, buffer, info)
            written++
            extractor.advance()
        }
        return written
    }
}
