package com.raptor.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Visit(val url: String, val title: String, val t: Long)
data class Mark(val url: String, val title: String)

/** Browser history + bookmarks (kept on the phone). */
object History {
    private lateinit var app: Context
    private val visits = ArrayDeque<Visit>()
    private val marks = mutableListOf<Mark>()
    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        try { val a = JSONArray(File(app.filesDir, "history.json").readText()); for (i in 0 until a.length()) a.getJSONObject(i).let { visits.addLast(Visit(it.getString("u"), it.optString("t"), it.optLong("w"))) } } catch (_: Exception) { }
        try { val a = JSONArray(File(app.filesDir, "bookmarks.json").readText()); for (i in 0 until a.length()) a.getJSONObject(i).let { marks += Mark(it.getString("u"), it.optString("t")) } } catch (_: Exception) {
            marks += listOf(Mark("https://m.facebook.com", "Facebook"), Mark("https://www.instagram.com", "Instagram"), Mark("https://m.youtube.com", "YouTube"),
                Mark("https://web.whatsapp.com", "WhatsApp"), Mark("https://www.google.com", "Google"))
        }
    }

    @Synchronized fun add(url: String, title: String) {
        if (url.startsWith("about:") || url.startsWith("data:")) return
        val last = visits.firstOrNull()
        if (last != null && last.url == url) { visits.removeFirst() }
        visits.addFirst(Visit(url, title.ifBlank { url }, System.currentTimeMillis()))
        while (visits.size > 3000) visits.removeLast()
        saveV()
    }
    @Synchronized fun all(): List<Visit> = visits.toList()
    @Synchronized fun remove(v: Visit) { visits.remove(v); saveV() }
    @Synchronized fun clear() { visits.clear(); saveV() }

    @Synchronized fun bookmarks(): List<Mark> = marks.toList()
    @Synchronized fun isMarked(url: String) = marks.any { it.url == url }
    @Synchronized fun toggle(url: String, title: String) { if (!marks.removeAll { it.url == url }) marks += Mark(url, title.ifBlank { url }); saveM() }

    private fun saveV() = try { File(app.filesDir, "history.json").writeText(JSONArray().apply { visits.forEach { put(JSONObject().put("u", it.url).put("t", it.title).put("w", it.t)) } }.toString()) } catch (_: Exception) { }
    private fun saveM() = try { File(app.filesDir, "bookmarks.json").writeText(JSONArray().apply { marks.forEach { put(JSONObject().put("u", it.url).put("t", it.title)) } }.toString()) } catch (_: Exception) { }
}
