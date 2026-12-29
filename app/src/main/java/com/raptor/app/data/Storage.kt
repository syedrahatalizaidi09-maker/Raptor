package com.raptor.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel

/** Where finished files go: Download/Raptor (visible in Files/Gallery). Partial data is written in place. */
object Storage {
    fun mimeOf(name: String): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    fun safeName(n: String): String = n.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().take(150).ifBlank { "file" }

    /** Creates the target and returns its uri string (content:// on Android 10+, file:// below). */
    fun create(ctx: Context, name: String, sub: String = ""): String {
        val n = safeName(name)
        val dir = "Raptor" + if (sub.isNotBlank()) "/$sub" else ""
        return if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, n)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(n))
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + dir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)?.toString() ?: throw Exception("Storage par file nahi ban saki")
        } else {
            @Suppress("DEPRECATION")
            val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), dir).apply { mkdirs() }
            var f = File(d, n); var i = 1
            while (f.exists()) { f = File(d, n.substringBeforeLast('.') + " ($i)." + n.substringAfterLast('.', "bin")); i++ }
            f.createNewFile(); Uri.fromFile(f).toString()
        }
    }

    /** Random-access write channel (many parts write at once). Keep it open until done, then close(). */
    class Out(val ch: FileChannel, private val pfd: android.os.ParcelFileDescriptor?, private val raf: java.io.RandomAccessFile?) : java.io.Closeable {
        override fun close() { try { ch.force(false) } catch (_: Exception) { }; try { ch.close() } catch (_: Exception) { }; try { raf?.close() } catch (_: Exception) { }; try { pfd?.close() } catch (_: Exception) { } }
    }

    fun channel(ctx: Context, uri: String): Out {
        val u = Uri.parse(uri)
        return if (u.scheme == "file") { val raf = java.io.RandomAccessFile(File(u.path!!), "rw"); Out(raf.channel, null, raf) }
        else { val pfd = ctx.contentResolver.openFileDescriptor(u, "rw") ?: throw Exception("File nahi khuli"); Out(FileOutputStream(pfd.fileDescriptor).channel, pfd, null) }
    }

    fun finish(ctx: Context, uri: String) {
        val u = Uri.parse(uri)
        if (u.scheme != "file" && Build.VERSION.SDK_INT >= 29) {
            ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } else if (u.scheme == "file") {
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(u.path), null, null)
        }
    }

    fun delete(ctx: Context, uri: String) {
        try { val u = Uri.parse(uri); if (u.scheme == "file") File(u.path!!).delete() else ctx.contentResolver.delete(u, null, null) } catch (_: Exception) { }
    }

    /** Copies a local file into Download/Raptor (used for torrents / merged videos). */
    fun importFile(ctx: Context, f: File, sub: String = ""): String {
        val uri = create(ctx, f.name, sub)
        channel(ctx, uri).use { out -> f.inputStream().channel.use { inp -> var pos = 0L; val size = inp.size(); while (pos < size) pos += inp.transferTo(pos, size - pos, out.ch) } }
        finish(ctx, uri)
        return uri
    }
}
