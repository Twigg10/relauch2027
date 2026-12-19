package dev.tablauncher

import android.view.KeyEvent
import java.util.Locale

/**
 * Offline command parser for the assistant (English + some Georgian).
 * Turns a sentence into an Action; anything unknown becomes Ask (sent to Claude).
 */
sealed class Action {
    data class Open(val name: String) : Action()
    object Battery : Action()
    object Time : Action()
    object Date : Action()
    object Weather : Action()
    object Rate : Action()
    object Schedule : Action()
    object Help : Action()
    data class Alarm(val hour: Int, val minute: Int) : Action()
    data class Timer(val seconds: Int) : Action()
    data class Torch(val on: Boolean?) : Action()
    data class Volume(val dir: Int) : Action() // 1 up, -1 down, 0 mute
    data class Media(val key: Int) : Action()
    data class SettingsPage(val kind: String) : Action()
    data class Shell(val cmd: String) : Action()
    data class WebSearch(val query: String) : Action()
    data class Ask(val text: String) : Action()
}

object Commands {

    private val openVerbs = listOf(
        "please open ", "can you open ", "open up ", "open the ", "open ", "launch ", "start ", "show me ",
        "გამიხსენი ", "გახსენი ", "გაუშვი ", "ჩართე ",
    )

    fun parse(raw: String): Action {
        val t = raw.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?', ',').replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return Action.Help

        // terminal: "run git status", "terminal ls"
        for (p in listOf("run ", "terminal ", "execute ", "გაუშვი ბრძანება ")) {
            if (t.startsWith(p)) return Action.Shell(raw.trim().substring(p.length).trim())
        }

        // alarm / timer (check before "open")
        parseTimer(t)?.let { return it }
        parseAlarm(t)?.let { return it }

        // torch
        if (has(t, "flashlight", "torch", "ფანარი")) {
            return Action.Torch(
                when {
                    has(t, " off", "turn off", "გამორთე") -> false
                    has(t, " on", "turn on", "ჩართე") -> true
                    else -> null
                }
            )
        }

        // volume
        if (has(t, "volume", "ხმა ")) {
            return Action.Volume(
                when {
                    has(t, "up", "louder", "increase", "აუწიე") -> 1
                    has(t, "down", "lower", "decrease", "დაუწიე") -> -1
                    else -> 1
                }
            )
        }
        if (t == "mute" || t == "silence" || has(t, "mute the")) return Action.Volume(0)
        if (has(t, "louder")) return Action.Volume(1)
        if (has(t, "quieter")) return Action.Volume(-1)

        // media
        if (has(t, "next song", "next track", "skip song", "შემდეგი სიმღერა")) return Action.Media(KeyEvent.KEYCODE_MEDIA_NEXT)
        if (has(t, "previous song", "previous track", "წინა სიმღერა")) return Action.Media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        if (t == "pause" || t == "stop music" || has(t, "pause music", "pause the music")) return Action.Media(KeyEvent.KEYCODE_MEDIA_PAUSE)
        if (t == "play" || t == "resume" || has(t, "play music", "resume music")) return Action.Media(KeyEvent.KEYCODE_MEDIA_PLAY)

        // settings pages
        if (has(t, "wifi", "wi-fi", "wi fi", "ვაიფაი")) return Action.SettingsPage("wifi")
        if (has(t, "bluetooth", "ბლუთუზ")) return Action.SettingsPage("bluetooth")
        if (has(t, "display settings", "brightness")) return Action.SettingsPage("display")
        if (has(t, "sound settings")) return Action.SettingsPage("sound")
        if (has(t, "battery settings")) return Action.SettingsPage("battery")

        // open something
        for (v in openVerbs) {
            if (t.startsWith(v)) {
                val name = t.removePrefix(v).trim().removePrefix("the ").removeSuffix(" app").trim()
                if (name.isNotEmpty()) return Action.Open(name)
            }
        }

        // web search
        for (p in listOf("search for ", "search ", "google ", "look up ", "მოძებნე ")) {
            if (t.startsWith(p)) return Action.WebSearch(raw.trim().substring(p.length).trim())
        }

        // info
        if (has(t, "battery", "ბატარეა", "დატენვა")) return Action.Battery
        if (has(t, "what time", "the time", "time is it", "რომელი საათია", "საათი რამდენია")) return Action.Time
        if (has(t, "what day", "the date", "today's date", "what's today", "რა რიცხვია")) return Action.Date
        if (has(t, "weather", "temperature", "ამინდი")) return Action.Weather
        if (has(t, "dollar", "exchange rate", "usd", "lari", "კურსი", "დოლარი")) return Action.Rate
        if (has(t, "what's next", "whats next", "schedule", "agenda", "my day", "calendar today", "next meeting", "განრიგი")) {
            return Action.Schedule
        }
        if (t == "help" || has(t, "what can you do", "commands", "დახმარება")) return Action.Help

        return Action.Ask(raw.trim())
    }

    private fun has(t: String, vararg words: String) = words.any { t.contains(it) }

    private fun parseTimer(t: String): Action? {
        if (!has(t, "timer", "ტაიმერი", "remind me in", "countdown")) return null
        var total = 0
        val re = Regex("(\\d+)\\s*(hours?|hrs?|h\\b|minutes?|mins?|m\\b|seconds?|secs?|s\\b|საათ|წუთ|წამ)")
        re.findAll(t).forEach { m ->
            val n = m.groupValues[1].toInt()
            val u = m.groupValues[2]
            total += when {
                u.startsWith("h") || u.startsWith("საათ") -> n * 3600
                u.startsWith("s") || u.startsWith("წამ") -> n
                else -> n * 60
            }
        }
        if (total == 0) {
            Regex("(\\d+)").find(t)?.let { total = it.groupValues[1].toInt() * 60 }
        }
        return if (total > 0) Action.Timer(total) else null
    }

    private fun parseAlarm(t: String): Action? {
        if (!has(t, "alarm", "wake me", "მაღვიძარა", "გამაღვიძე")) return null
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?").find(t) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val ampm = m.groupValues[3].replace(".", "")
        if (ampm == "pm" && h < 12) h += 12
        if (ampm == "am" && h == 12) h = 0
        if (h !in 0..23 || min !in 0..59) return null
        return Action.Alarm(h, min)
    }

    /** Generic app words → kind (camera, gallery …). */
    val generic = mapOf(
        "camera" to "camera", "კამერა" to "camera",
        "gallery" to "gallery", "photos" to "gallery", "pictures" to "gallery", "გალერეა" to "gallery", "ფოტოები" to "gallery",
        "calculator" to "calculator", "კალკულატორი" to "calculator",
        "browser" to "browser", "internet" to "browser", "ბრაუზერი" to "browser", "ინტერნეტი" to "browser",
        "music" to "music", "მუსიკა" to "music",
        "calendar" to "calendar", "კალენდარი" to "calendar",
        "contacts" to "contacts", "კონტაქტები" to "contacts",
        "messages" to "messages", "sms" to "messages", "მესიჯები" to "messages", "შეტყობინებები" to "messages",
        "maps" to "maps", "map" to "maps", "რუკა" to "maps",
        "email" to "email", "mail" to "email", "ფოსტა" to "email",
        "files" to "files", "file manager" to "files", "my files" to "files", "ფაილები" to "files",
        "clock" to "clock", "alarms" to "clock", "საათი" to "clock",
        "settings" to "settings", "პარამეტრები" to "settings",
        "play store" to "store", "store" to "store", "მაღაზია" to "store",
    )

    fun helpText(): String =
        "You can say: open camera, open YouTube, battery, what time is it, weather, dollar rate, " +
            "what's next, set alarm 7 am, timer 10 minutes, flashlight on, volume up, next song, " +
            "wifi, run git status, search for something. Anything else goes to Claude."
}
