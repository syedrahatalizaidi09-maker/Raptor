package com.raptor.app.browser

/** Finds video / audio links in what a page loads (normal sites, FB/Insta after login, HLS/DASH streams). */
object Sniffer {
    data class Media(val url: String, val kind: String, val label: String, val page: String, val referer: String)   // kind: video | audio | hls | dash

    private val videoExt = Regex("\\.(mp4|m4v|webm|mkv|mov|3gp|flv|avi|ts)(\\?|$|/)", RegexOption.IGNORE_CASE)
    private val audioExt = Regex("\\.(mp3|m4a|aac|ogg|opus|wav|flac)(\\?|$)", RegexOption.IGNORE_CASE)
    private val hls = Regex("\\.m3u8(\\?|$|/)", RegexOption.IGNORE_CASE)
    private val dash = Regex("\\.mpd(\\?|$)", RegexOption.IGNORE_CASE)
    // small files / ads / tracking / thumbnails we don't want to offer as "the video"
    private val ignore = Regex("(doubleclick|googlesyndication|/ads?[/_-]|adserver|adservice|/analytics|/beacon|/pixel|sprite|thumb|poster|\\.gif(\\?|$)|\\.jpg|\\.png|\\.webp|\\.svg|\\.ico|\\.css|\\.js(\\?|$)|init\\.mp4|/seg-|/chunk|\\.ts(\\?|$))", RegexOption.IGNORE_CASE)

    /** Instagram / Facebook CDN split videos with byte ranges — remove them to get the whole file. */
    fun clean(url: String): String {
        var u = url
        if (u.contains("fbcdn.net") || u.contains("cdninstagram.com")) u = u.replace(Regex("[&?]bytestart=\\d+"), "").replace(Regex("[&?]byteend=\\d+"), "").replace("?&", "?")
        return u
    }

    fun check(url: String, mime: String?, page: String): Media? {
        if (!url.startsWith("http")) return null
        val m = mime?.lowercase() ?: ""
        val c = clean(url)
        // ignore obvious junk UNLESS it is clearly a playlist/video by mime
        val looksPlaylist = hls.containsMatchIn(c) || dash.containsMatchIn(c) || m.contains("mpegurl") || m.contains("dash+xml")
        if (!looksPlaylist && ignore.containsMatchIn(c)) return null
        val label = java.net.URLDecoder.decode(c.substringBefore('?').substringAfterLast('/'), "UTF-8").take(60).ifBlank { "Video" }
        return when {
            hls.containsMatchIn(c) || m.contains("mpegurl") -> Media(c, "hls", "Stream · $label", page, page)
            dash.containsMatchIn(c) || m.contains("dash+xml") -> Media(c, "dash", "Stream (DASH) · $label", page, page)
            c.contains("googlevideo.com/videoplayback") -> null   // YouTube: handled with proper qualities
            (c.contains("fbcdn.net") || c.contains("cdninstagram.com")) && c.contains(".mp4") -> Media(c, "video", "FB/Insta video", page, page)
            videoExt.containsMatchIn(c) || m.startsWith("video/") -> Media(c, "video", label, page, page)
            audioExt.containsMatchIn(c) || m.startsWith("audio/") -> Media(c, "audio", label, page, page)
            else -> null
        }
    }

    /**
     * Injected into every page. Reports:
     *  - <video>/<audio>/<source> sources and og:video meta,
     *  - every URL the page fetches through fetch() or XMLHttpRequest (so we catch the real .m3u8 / .mp4
     *    that the player loads even when the <video> shows only a blob: URL).
     */
    const val JS = """(function(){
try{
 if(window.__raptorHook){}else{
  window.__raptorHook=1;
  var rx=/\.(m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(\?|${'$'}|\/)|googlevideo\.com\/videoplayback|cdninstagram\.com.*\.mp4|fbcdn\.net.*\.mp4/i;
  var rep=function(u){try{if(u&&typeof u==='string'&&u.indexOf('http')===0&&rx.test(u))RaptorJS.found(u);}catch(e){}};
  var of=window.fetch;
  if(of){window.fetch=function(){try{var a=arguments[0];rep(typeof a==='string'?a:(a&&a.url));}catch(e){}return of.apply(this,arguments);};}
  var xo=XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open=function(m,u){rep(u);return xo.apply(this,arguments);};
  if(window.MediaSource){var ab=URL.createObjectURL;}
 }
 var s=new Set();
 document.querySelectorAll('video,audio,source').forEach(function(e){var u=e.currentSrc||e.src;if(u&&u.indexOf('blob:')!==0)s.add(u);
   if(e.src&&e.src.indexOf('blob:')===0&&e.querySelector){e.querySelectorAll('source').forEach(function(x){if(x.src)s.add(x.src);});}});
 document.querySelectorAll('source').forEach(function(e){if(e.src)s.add(e.src);});
 var m=document.querySelector('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"]');if(m&&m.content)s.add(m.content);
 s.forEach(function(u){RaptorJS.found(u);});
}catch(e){}
})();"""
}
