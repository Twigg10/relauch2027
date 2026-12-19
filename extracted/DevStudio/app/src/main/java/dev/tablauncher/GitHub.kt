package dev.tablauncher

import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Development stats from the public GitHub API (no token needed; a token raises the rate limit). */
object GitHub {
    data class Stats(val commits: Int, val branches: Int, val deployments: Int)

    private fun headers(token: String) = buildMap {
        put("Accept", "application/vnd.github+json")
        put("User-Agent", "DevStudio-Launcher")
        if (token.isNotBlank()) put("Authorization", "Bearer $token")
    }

    private fun parseTime(s: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time ?: 0L
    } catch (e: Exception) { 0L }

    /** Counts activity since [since] (epoch ms). Run on a background thread. */
    fun stats(user: String, token: String, since: Long): Stats {
        val h = headers(token)
        var commits = 0
        val branches = HashSet<String>()
        val repos = LinkedHashSet<String>()
        for (page in 1..3) {
            val arr = JSONArray(Net.get("https://api.github.com/users/$user/events?per_page=100&page=$page", h))
            if (arr.length() == 0) break
            var older = false
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val t = parseTime(e.optString("created_at"))
                if (t < since) { older = true; continue }
                val repo = e.optJSONObject("repo")?.optString("name").orEmpty()
                val payload = e.optJSONObject("payload")
                when (e.optString("type")) {
                    "PushEvent" -> {
                        val n = payload?.optInt("distinct_size", -1)?.takeIf { it >= 0 }
                            ?: payload?.optInt("size", -1)?.takeIf { it >= 0 }
                            ?: payload?.optJSONArray("commits")?.length() ?: 1
                        commits += n
                        val ref = payload?.optString("ref").orEmpty().removePrefix("refs/heads/")
                        if (ref.isNotBlank()) branches += "$repo:$ref"
                        if (repo.isNotBlank()) repos += repo
                    }
                    "CreateEvent" -> if (payload?.optString("ref_type") == "branch") {
                        branches += "$repo:" + payload.optString("ref")
                    }
                }
            }
            if (older) break
        }
        var deployments = 0
        for (repo in repos.take(6)) {
            try {
                val arr = JSONArray(Net.get("https://api.github.com/repos/$repo/deployments?per_page=100", h))
                for (i in 0 until arr.length()) if (parseTime(arr.getJSONObject(i).optString("created_at")) >= since) deployments++
            } catch (e: Exception) {
                // private repo without token, or no deployments
            }
        }
        return Stats(commits, branches.size, deployments)
    }
}
