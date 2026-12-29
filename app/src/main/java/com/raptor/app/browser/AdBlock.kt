package com.raptor.app.browser

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/** Small built-in ad / tracker / popup-network blocker (host suffix match). */
object AdBlock {
    private val HOSTS = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "pagead2.googlesyndication.com",
        "google-analytics.com", "googletagservices.com", "adnxs.com", "taboola.com", "outbrain.com", "criteo.com", "criteo.net",
        "amazon-adsystem.com", "pubmatic.com", "rubiconproject.com", "openx.net", "moatads.com", "scorecardresearch.com",
        "zedo.com", "mgid.com", "revcontent.com", "popads.net", "popcash.net", "propellerads.com", "propellerclick.com",
        "adsterra.com", "adsterratech.com", "exoclick.com", "exosrv.com", "juicyads.com", "trafficjunky.net", "onclickads.net",
        "onclkds.com", "adcash.com", "hilltopads.net", "clickadu.com", "ad-maven.com", "admaven.com", "a-ads.com", "bidvertiser.com",
        "yllix.com", "adf.ly", "shorte.st", "ouo.io", "smartadserver.com", "adform.net", "casalemedia.com", "lijit.com",
        "sharethrough.com", "teads.tv", "yieldmo.com", "media.net", "adroll.com", "quantserve.com", "imasdk.googleapis.com",
        "2mdn.net", "serving-sys.com", "spotxchange.com", "springserve.com", "adskeeper.com", "realsrv.com", "tsyndicate.com",
        "highperformanceformat.com", "profitabledisplaynetwork.com", "displayvertising.com", "pushame.com", "notix.io",
    )
    @Volatile var blocked = 0
    fun isAd(host: String?): Boolean {
        var h = host?.lowercase() ?: return false
        while (true) {
            if (h in HOSTS) return true
            val i = h.indexOf('.'); if (i < 0 || h.indexOf('.', i + 1) < 0) return false
            h = h.substring(i + 1)
        }
    }
    fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}
