package com.raptor.app

import android.app.Application
import com.raptor.app.data.History
import com.raptor.app.dl.Downloads
import com.raptor.app.torrent.Torrents

class RaptorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        History.init(this)
        Downloads.init(this)
        Torrents.init(this)
    }
}
