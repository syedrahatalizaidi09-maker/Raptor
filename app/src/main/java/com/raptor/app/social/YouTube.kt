package com.raptor.app.social

import com.raptor.app.data.Net
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo

/** YouTube links → list of downloadable qualities (via the open-source NewPipe extractor). */
object YouTube {
    data class Option(val label: String, val size: Long, val url: String, val audioUrl: String = "", val ext: String, val note: String = "")
    data class Info(val title: String, val thumb: String, val options: List<Option>)

    private object Dl : Downloader() {
        override fun execute(request: Request): Response {
            val b = okhttp3.Request.Builder().url(request.url())
            request.headers().forEach { (k, vs) -> vs.forEach { v -> b.addHeader(k, v) } }
            if (request.headers().keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", Net.UA)
            val data = request.dataToSend()
            b.method(request.httpMethod(), if (data != null) data.toRequestBody(null) else if (request.httpMethod() == "POST") ByteArray(0).toRequestBody("application/json".toMediaTypeOrNull()) else null)
            Net.http.newCall(b.build()).execute().use { r ->
                return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
            }
        }
    }

    @Volatile private var ready = false
    private fun init() { if (!ready) { NewPipe.init(Dl); ready = true } }

    fun isYouTube(url: String) = Regex("(youtube\\.com|youtu\\.be|youtube-nocookie\\.com)", RegexOption.IGNORE_CASE).containsMatchIn(url)

    fun info(url: String): Info {
        init()
        val i = StreamInfo.getInfo(ServiceList.YouTube, url)
        val out = mutableListOf<Option>()
        val bestAudio = i.audioStreams.filter { it.format?.suffix == "m4a" }.maxByOrNull { it.averageBitrate }
        // full HD and above come as video-only + audio → Raptor joins them
        if (bestAudio != null) i.videoOnlyStreams.filter { it.format?.suffix == "mp4" }.groupBy { it.resolution }.forEach { (res, l) ->
            val v = l.maxByOrNull { it.bitrate } ?: return@forEach
            val h = res.filter { it.isDigit() }.take(4).toIntOrNull() ?: 0
            if (h >= 1080) out += Option("$res HD (video+audio jor kar)", -1, v.content, bestAudio.content, "mp4", "HD")
        }
        i.videoStreams.forEach { v -> out += Option("${v.resolution} ${v.format?.name ?: ""}", -1, v.content, "", v.format?.suffix ?: "mp4") }
        i.audioStreams.sortedByDescending { it.averageBitrate }.take(3).forEach { a -> out += Option("Sirf audio ${a.averageBitrate} kbps (${a.format?.suffix})", -1, a.content, "", a.format?.suffix ?: "m4a", "MP3/Audio") }
        val sorted = out.distinctBy { it.label }.sortedByDescending { o -> o.label.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        return Info(i.name, i.thumbnails.maxByOrNull { it.height }?.url ?: "", sorted)
    }
}
