package dev.tablauncher

import org.json.JSONArray
import org.json.JSONObject

/** Claude Messages API client. Call ask() on a background thread. */
object Claude {

    data class Msg(val role: String, val text: String)

    fun ask(apiKey: String, model: String, history: List<Msg>): String {
        val messages = JSONArray()
        history.forEach { m ->
            messages.put(JSONObject().put("role", m.role).put("content", m.text))
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", Config.CLAUDE_MAX_TOKENS)
            .put("system", Config.CLAUDE_SYSTEM)
            .put("messages", messages)
            .toString()

        val raw = try {
            Net.post(
                "https://api.anthropic.com/v1/messages",
                body,
                mapOf(
                    "x-api-key" to apiKey,
                    "anthropic-version" to "2023-06-01",
                    "content-type" to "application/json",
                ),
            )
        } catch (e: Net.HttpError) {
            val msg = try {
                JSONObject(e.body).getJSONObject("error").optString("message", e.body)
            } catch (x: Exception) {
                e.body.take(300)
            }
            throw IllegalStateException("API ${e.code}: $msg")
        }

        val content = JSONObject(raw).getJSONArray("content")
        val sb = StringBuilder()
        for (i in 0 until content.length()) {
            val block = content.getJSONObject(i)
            if (block.optString("type") == "text") sb.append(block.optString("text"))
        }
        return sb.toString().trim()
    }
}
