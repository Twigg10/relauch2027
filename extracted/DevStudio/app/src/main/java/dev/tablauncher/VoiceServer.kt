package dev.tablauncher

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Client for the self-hosted Node.js voice server. Call on a background thread. */
object VoiceServer {

    data class Reply(
        val transcript: String,
        val reply: String,
        val actions: JSONArray,
        val audio: ByteArray?,
    )

    private fun headers(token: String, deviceId: String, context: JSONObject): Map<String, String> = mapOf(
        "Authorization" to "Bearer $token",
        "X-Device-Id" to deviceId,
        "X-Context" to Base64.encodeToString(context.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
    )

    fun assistAudio(baseUrl: String, token: String, deviceId: String, audio: ByteArray, context: JSONObject): Reply {
        val raw = Net.postBytes(
            baseUrl.trimEnd('/') + "/v1/assist",
            audio,
            headers(token, deviceId, context) + ("Content-Type" to "audio/mp4"),
        )
        return parse(raw)
    }

    fun assistText(baseUrl: String, token: String, deviceId: String, text: String, context: JSONObject): Reply {
        val raw = Net.post(
            baseUrl.trimEnd('/') + "/v1/assist/text",
            JSONObject().put("text", text).toString(),
            headers(token, deviceId, context) + ("Content-Type" to "application/json"),
        )
        return parse(raw)
    }

    private fun parse(raw: String): Reply {
        val j = JSONObject(raw)
        val audio = j.optJSONObject("audio")?.optString("base64")?.takeIf { it.isNotEmpty() }
            ?.let { Base64.decode(it, Base64.DEFAULT) }
        return Reply(
            transcript = j.optString("transcript"),
            reply = j.optString("reply"),
            actions = j.optJSONArray("actions") ?: JSONArray(),
            audio = audio,
        )
    }

    /** Turns a server action into a local Action. */
    fun toAction(a: JSONObject): Action? = when (a.optString("type")) {
        "open_app" -> Action.Open(a.optString("name").lowercase())
        "set_alarm" -> Action.Alarm(a.optInt("hour"), a.optInt("minute"))
        "set_timer" -> Action.Timer(a.optInt("seconds"))
        "flashlight" -> Action.Torch(a.optBoolean("on", true))
        "volume" -> Action.Volume(
            when (a.optString("direction")) {
                "up" -> 1
                "down" -> -1
                else -> 0
            }
        )
        "media" -> Action.Media(
            when (a.optString("command")) {
                "pause" -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
                "next" -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT
                "previous" -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
                else -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY
            }
        )
        "open_settings" -> Action.SettingsPage(a.optString("page", "main"))
        "web_search" -> Action.WebSearch(a.optString("query"))
        "run_shell" -> Action.Shell(a.optString("command"))
        else -> null
    }
}
