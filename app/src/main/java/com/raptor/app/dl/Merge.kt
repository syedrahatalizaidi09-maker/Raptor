package com.raptor.app.dl

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/** Joins a video-only MP4 and an audio-only M4A into one MP4 (no re-encoding). */
object Merge {
    fun mux(video: File, audio: File, out: File) {
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val ex = listOf(MediaExtractor().apply { setDataSource(video.path) }, MediaExtractor().apply { setDataSource(audio.path) })
        val tracks = ex.mapIndexed { i, e ->
            val want = if (i == 0) "video/" else "audio/"
            val t = (0 until e.trackCount).firstOrNull { e.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith(want) == true } ?: throw Exception("Track nahi mila")
            e.selectTrack(t); mux.addTrack(e.getTrackFormat(t))
        }
        mux.start()
        val buf = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        ex.forEachIndexed { i, e ->
            while (true) {
                info.offset = 0; info.size = e.readSampleData(buf, 0)
                if (info.size < 0) break
                info.presentationTimeUs = e.sampleTime
                info.flags = if (e.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                mux.writeSampleData(tracks[i], buf, info)
                e.advance()
            }
            e.release()
        }
        mux.stop(); mux.release()
    }
}
