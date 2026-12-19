package dev.tablauncher

import android.text.Html
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Tech news from RSS / Atom feeds. fetchAll() blocks: call it on a background thread. */
object News {

    data class Source(val id: String, val name: String, val url: String, val color: String)

    val SOURCES = listOf(
        Source("verge", "The Verge", "https://www.theverge.com/rss/index.xml", "#B9A6FF"),
        Source("tc", "TechCrunch", "https://techcrunch.com/feed/", "#6EE7A8"),
        Source("wired", "WIRED", "https://www.wired.com/feed/rss", "#F2F3F5"),
        Source("mit", "MIT Tech Review", "https://www.technologyreview.com/feed/", "#FF8A8A"),
        Source("ars", "Ars Technica", "https://feeds.arstechnica.com/arstechnica/index", "#FFB86B"),
    )
    val byId = SOURCES.associateBy { it.id }

    data class Item(val source: String, val title: String, val link: String, val time: Long)

    /** Fetches every feed; a failing feed is skipped. Returns newest first. */
    fun fetchAll(perSource: Int = 12): Pair<List<Item>, Int> {
        val all = mutableListOf<Item>()
        var failed = 0
        for (s in SOURCES) {
            try {
                all += fetch(s).sortedByDescending { it.time }.take(perSource)
            } catch (e: Exception) {
                failed++
            }
        }
        return all.sortedByDescending { it.time } to failed
    }

    fun fetch(src: Source): List<Item> {
        val xml = Net.get(
            src.url,
            mapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 15) DevStudio/5.0",
                "Accept" to "application/rss+xml, application/atom+xml, application/xml;q=0.9, */*;q=0.8",
            ),
        )
        return parse(src.id, xml)
    }

    /** Handles both RSS (<item>) and Atom (<entry>). */
    fun parse(sourceId: String, xml: String): List<Item> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        try {
            p.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) // tolerate &nbsp; etc.
        } catch (e: Exception) {
            // not supported: fine
        }
        p.setInput(StringReader(xml.trimStart('﻿', ' ', '\n', '\r', '\t')))

        val out = mutableListOf<Item>()
        var inItem = false
        var title = ""
        var link = ""
        var date = ""
        try {
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val n = p.name.lowercase(Locale.ROOT)
                    if (n == "item" || n == "entry") {
                        inItem = true
                        title = ""
                        link = ""
                        date = ""
                    } else if (inItem) {
                        when (n) {
                            "title" -> if (title.isEmpty()) title = text(p)
                            "link" -> {
                                val href = p.getAttributeValue(null, "href")
                                val rel = p.getAttributeValue(null, "rel")
                                if (href != null) {
                                    if (link.isEmpty() && (rel == null || rel == "alternate")) link = href
                                } else if (link.isEmpty()) {
                                    link = text(p)
                                }
                            }
                            "pubdate", "published", "updated", "dc:date" -> if (date.isEmpty()) date = text(p)
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    val n = p.name.lowercase(Locale.ROOT)
                    if ((n == "item" || n == "entry") && inItem) {
                        inItem = false
                        if (title.isNotBlank() && link.startsWith("http")) {
                            out += Item(sourceId, clean(title), link.trim(), parseDate(date))
                        }
                    }
                }
                event = p.next()
            }
        } catch (e: Exception) {
            // keep what we parsed so far
        }
        return out
    }

    private fun text(p: XmlPullParser): String = try {
        p.nextText().trim()
    } catch (e: Exception) {
        ""
    }

    private fun clean(s: String): String =
        Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    private val patterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss zzz",
        "EEE, dd MMM yyyy HH:mm Z",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
    )

    fun parseDate(s: String): Long {
        if (s.isBlank()) return 0L
        for (pat in patterns) {
            try {
                val f = SimpleDateFormat(pat, Locale.US)
                if (pat.endsWith("'Z'")) f.timeZone = TimeZone.getTimeZone("UTC")
                f.isLenient = false
                return f.parse(s.trim())?.time ?: continue
            } catch (e: Exception) {
                // try next
            }
        }
        return 0L
    }

    // ---- cache (so the panel is filled instantly at start, even offline)

    fun toJson(items: List<Item>): String = JSONArray().apply {
        items.forEach {
            put(JSONObject().put("s", it.source).put("t", it.title).put("l", it.link).put("d", it.time))
        }
    }.toString()

    fun fromJson(s: String): List<Item> = try {
        val a = JSONArray(s)
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Item(o.getString("s"), o.getString("t"), o.getString("l"), o.optLong("d"))
        }
    } catch (e: Exception) {
        emptyList()
    }
}
