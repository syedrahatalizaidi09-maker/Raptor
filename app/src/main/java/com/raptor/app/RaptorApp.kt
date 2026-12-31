package com.raptor.app

import android.app.Application
import com.raptor.app.data.History
import com.raptor.app.dl.Downloads
import com.raptor.app.torrent.Torrents

class RaptorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.raptor.app.Crash.install(this)
        try { com.raptor.app.browser.BrowserPrefs.init(this) } catch (_: Throwable) { }
        try { History.init(this) } catch (_: Throwable) { }
        try { Downloads.init(this) } catch (_: Throwable) { }
        try { Torrents.init(this) } catch (_: Throwable) { }
    }
}
