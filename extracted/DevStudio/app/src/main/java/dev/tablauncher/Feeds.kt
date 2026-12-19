package dev.tablauncher

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** Network data for the cards. All functions block: call them on a background thread. */
object Feeds {

    data class Weather(val temp: Int, val sky: String, val code: Int)

    fun weather(lat: Double, lon: Double): Weather {
        val j = JSONObject(
            Net.get(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code&timezone=auto"
            )
        )
        val cur = j.getJSONObject("current")
        val code = cur.getInt("weather_code")
        return Weather(cur.getDouble("temperature_2m").roundToInt(), sky(code), code)
    }

    /** Official National Bank of Georgia rate: GEL for 1 USD. */
    fun usdGel(): Double {
        val raw = Net.get("https://nbg.gov.ge/gw/api/ct/monetarypolicy/currencies/ka/json/?currencies=USD")
        val root = JSONArray(raw).getJSONObject(0)
        val list = root.getJSONArray("currencies")
        for (i in 0 until list.length()) {
            val c = list.getJSONObject(i)
            if (c.optString("code") == "USD") {
                val qty = c.optDouble("quantity", 1.0).takeIf { it > 0 } ?: 1.0
                return c.getDouble("rate") / qty
            }
        }
        throw IllegalStateException("USD not found")
    }

    data class GitHub(val openPrs: Int, val commitsToday: Int, val lastRepo: String?)

    fun github(user: String, token: String?): GitHub {
        val h = mutableMapOf(
            "Accept" to "application/vnd.github+json",
            "User-Agent" to "DevLauncher",
        )
        if (!token.isNullOrBlank()) h["Authorization"] = "Bearer $token"

        val prs = JSONObject(
            Net.get("https://api.github.com/search/issues?q=author:$user+type:pr+state:open", h)
        ).optInt("total_count", 0)

        val events = JSONArray(Net.get("https://api.github.com/users/$user/events?per_page=50", h))
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        var commits = 0
        var lastRepo: String? = null
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            if (lastRepo == null) lastRepo = e.optJSONObject("repo")?.optString("name")
            if (e.optString("type") == "PushEvent" && e.optString("created_at").startsWith(today)) {
                val p = e.optJSONObject("payload")
                if (p != null) commits += p.optInt("size", p.optJSONArray("commits")?.length() ?: 0)
            }
        }
        return GitHub(prs, commits, lastRepo)
    }

    fun skyEn(code: Int): String = when (code) {
        0 -> "clear"
        1, 2 -> "partly cloudy"
        3 -> "cloudy"
        45, 48 -> "foggy"
        in 51..57 -> "drizzling"
        in 61..67, in 80..82 -> "raining"
        in 71..77, 85, 86 -> "snowing"
        in 95..99 -> "stormy"
        else -> "unknown"
    }

    fun sky(code: Int): String = when (code) {
        0 -> "მოწმენდილი"
        1, 2 -> "ნაწ. ღრუბლიანი"
        3 -> "ღრუბლიანი"
        45, 48 -> "ნისლი"
        in 51..57 -> "ჟინჟღილი"
        in 61..67, in 80..82 -> "წვიმა"
        in 71..77, 85, 86 -> "თოვლი"
        in 95..99 -> "ჭექა-ქუხილი"
        else -> "—"
    }
}
