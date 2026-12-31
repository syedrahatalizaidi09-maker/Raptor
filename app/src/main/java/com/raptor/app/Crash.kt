package com.raptor.app

import android.content.Context
import java.io.File

/** Saves the stack trace of any crash so the user can send it to us (we can't see their logcat). */
object Crash {
    private lateinit var file: File
    fun install(ctx: Context) {
        file = File(ctx.filesDir, "last_crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                file.writeText("Raptor crash\n${java.util.Date()}\nThread: ${t.name}\n\n$sw")
            } catch (_: Throwable) { }
            prev?.uncaughtException(t, e)
        }
    }
    fun last(ctx: Context): String? = try { File(ctx.filesDir, "last_crash.txt").let { if (it.exists()) it.readText() else null } } catch (_: Throwable) { null }
    fun clear(ctx: Context) { try { File(ctx.filesDir, "last_crash.txt").delete() } catch (_: Throwable) { } }
}
