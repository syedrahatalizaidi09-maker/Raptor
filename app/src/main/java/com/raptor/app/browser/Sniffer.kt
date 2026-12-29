package com.raptor.app.browser

/** Finds video / audio links in what a page loads (works for normal sites, FB/Insta after login, HLS streams). */
object Sniffer {
    data class Media(val url: String, val kind: String, val label: String, val page: String, val referer: String)   // kind: video | audio | hls

    private val videoExt = Regex("\\.(mp4|m4v|webm|mkv|mov|3gp|flv|avi|ts)(\\?|$)", RegexOption.IGNORE_CASE)
    private val audioExt = Regex("\\.(mp3|m4a|aac|ogg|opus|wav|flac)(\\?|$)", RegexOption.IGNORE_CASE)
    private val hls = Regex("\\.m3u8(\\?|$)", RegexOption.IGNORE_CASE)
    private val ignore = Regex("(doubleclick|googlesyndication|/ads?/|adservice|analytics|\\.gif|preview\\.mp4\\?.*thumb)", RegexOption.IGNORE_CASE)

    /** Instagram / Facebook CDN split videos with byte ranges — remove them to get the whole file. */
    fun clean(url: String): String {
        var u = url
        if (u.contains("fbcdn.net") || u.contains("cdninstagram.com")) u = u.replace(Regex("[&?]bytestart=\\d+"), "").replace(Regex("[&?]byteend=\\d+"), "").replace("?&", "?")
        return u
    }

    fun check(url: String, mime: String?, page: String): Media? {
        if (!url.startsWith("http") || ignore.containsMatchIn(url)) return null
        val m = mime?.lowercase() ?: ""
        val c = clean(url)
        val label = c.substringBefore('?').substringAfterLast('/').take(60)
        return when {
            hls.containsMatchIn(c) || m.contains("mpegurl") -> Media(c, "hls", "Stream (HLS) · $label", page, page)
            videoExt.containsMatchIn(c) || m.startsWith("video/") -> Media(c, "video", label, page, page)
            (c.contains("fbcdn.net") || c.contains("cdninstagram.com")) && c.contains(".mp4") -> Media(c, "video", "FB/Insta video", page, page)
            c.contains("googlevideo.com/videoplayback") -> null   // YouTube: handled with the YouTube option (proper qualities)
            audioExt.containsMatchIn(c) || m.startsWith("audio/") -> Media(c, "audio", label, page, page)
            else -> null
        }
    }

    /** JS that reports <video>/<audio>/og:video sources on the page. */
    const val JS = """(function(){try{var s=new Set();document.querySelectorAll('video,audio,source').forEach(function(e){var u=e.currentSrc||e.src;if(u&&u.indexOf('blob:')!==0)s.add(u);});
var m=document.querySelector('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"]');if(m&&m.content)s.add(m.content);
s.forEach(function(u){RaptorJS.found(u);});}catch(e){}})();"""
}
