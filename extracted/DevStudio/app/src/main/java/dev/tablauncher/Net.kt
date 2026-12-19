package dev.tablauncher

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Minimal HTTP helpers (run them on a background thread). */
object Net {

    fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        request("GET", url, null, headers)

    fun post(url: String, body: String, headers: Map<String, String> = emptyMap()): String =
        request("POST", url, body.toByteArray(Charsets.UTF_8), headers)

    fun postBytes(url: String, body: ByteArray, headers: Map<String, String> = emptyMap()): String =
        request("POST", url, body, headers)

    private fun request(method: String, url: String, body: ByteArray?, headers: Map<String, String>): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 60_000
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw HttpError(code, text)
            return text
        } finally {
            conn.disconnect()
        }
    }

    class HttpError(val code: Int, val body: String) : IOException("HTTP $code")
}
