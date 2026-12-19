package dev.tablauncher

/**
 * Default values. Most of these can also be changed on the tablet itself
 * by typing  :config  in the input field (no rebuild needed).
 */
object Config {
    const val VERSION = "6.1"

    // true = the assistant only greets and tells the time (no Claude, no server, no voice commands)
    const val SIMPLE_ASSISTANT = true

    // Weather (Open-Meteo, no key needed)
    const val CITY = "თბილისი"
    const val LAT = 41.6938
    const val LON = 44.8015

    // Claude
    const val CLAUDE_MODEL = "claude-haiku-5-5"
    const val CLAUDE_MAX_TOKENS = 700
    const val CLAUDE_SYSTEM =
        "You are a concise assistant built into a developer's Android tablet launcher. " +
            "Reply in the same language the user writes in. " +
            "Answers are usually read aloud, so keep them to 1-3 short sentences unless the user asks for code or detail. " +
            "Use plain text; short code snippets are fine, no markdown headers."

    // Voice input language (English works offline)
    const val SPEECH_LANG = "en-US"

    // Light-blue accent (matches the face)
    const val ACCENT = "#7CD4FF"

    // Bottom row on first launch (first 5 that are installed)
    val DEFAULT_FAVORITES = listOf(
        "com.termux",
        "com.github.android",
        "com.sec.android.app.sbrowser",
        "com.android.chrome",
        "com.sec.android.app.myfiles",
        "com.android.settings",
        "com.spotify.music",
        "com.google.android.youtube",
    )

    val SHORT_NAMES = mapOf(
        "com.termux" to "term",
        "com.github.android" to "git",
        "com.sec.android.app.sbrowser" to "web",
        "com.android.chrome" to "web",
        "com.sec.android.app.myfiles" to "files",
        "com.android.settings" to "config",
        "com.spotify.music" to "music",
        "com.google.android.youtube" to "video",
        "com.sec.android.app.camera" to "cam",
        "com.sec.android.gallery3d" to "photos",
        "com.samsung.android.messaging" to "msg",
        "com.android.vending" to "store",
        "org.telegram.messenger" to "tg",
        "com.whatsapp" to "chat",
    )
}
