package com.raptor.app.social

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.raptor.app.data.Storage

/** WhatsApp / WhatsApp Business statuses the user has already seen (the app keeps them in a hidden folder). */
object WhatsApp {
    data class Status(val uri: Uri, val name: String, val video: Boolean, val time: Long)

    val FOLDERS = listOf(
        "Android/media/com.whatsapp/WhatsApp/Media/.Statuses" to "WhatsApp",
        "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses" to "WA Business",
    )

    fun initialUri(path: String): Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")

    fun sp(ctx: Context) = ctx.getSharedPreferences("raptor_wa", Context.MODE_PRIVATE)
    fun granted(ctx: Context): List<Uri> = (sp(ctx).getStringSet("trees", emptySet()) ?: emptySet()).map { Uri.parse(it) }
        .filter { u -> ctx.contentResolver.persistedUriPermissions.any { it.uri == u && it.isReadPermission } }

    fun keep(ctx: Context, tree: Uri) {
        ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        sp(ctx).edit().putStringSet("trees", (sp(ctx).getStringSet("trees", emptySet()) ?: emptySet()) + tree.toString()).apply()
    }

    fun list(ctx: Context): List<Status> = granted(ctx).flatMap { t ->
        (DocumentFile.fromTreeUri(ctx, t)?.listFiles() ?: emptyArray()).filter { it.isFile && it.name?.startsWith(".") == false }.mapNotNull { f ->
            val n = f.name ?: return@mapNotNull null
            val v = n.endsWith(".mp4", true)
            if (!v && !n.endsWith(".jpg", true) && !n.endsWith(".jpeg", true) && !n.endsWith(".png", true)) null else Status(f.uri, n, v, f.lastModified())
        }
    }.sortedByDescending { it.time }

    fun save(ctx: Context, s: Status): String {
        val uri = Storage.create(ctx, "Status_" + s.name, "Status")
        Storage.channel(ctx, uri).use { out -> ctx.contentResolver.openInputStream(s.uri)!!.use { inp -> var pos = 0L; val buf = ByteArray(256 * 1024); while (true) { val n = inp.read(buf); if (n < 0) break; out.ch.write(java.nio.ByteBuffer.wrap(buf, 0, n), pos); pos += n } } }
        Storage.finish(ctx, uri)
        return uri
    }
}
