package com.aisyria.app.util

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object GoogleTts {
    private const val MAX_CHARS = 180
    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun splitText(text: String): List<String> {
        val clean = text
            .replace(Regex("[\\*#_`>]{1,}"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= MAX_CHARS) return listOf(clean)

        val sentences = clean
            .split(Regex("(?<=[.!?،؟؛:])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val cur = StringBuilder()
        for (s in sentences) {
            when {
                s.length > MAX_CHARS -> {
                    if (cur.isNotEmpty()) { chunks.add(cur.toString()); cur.clear() }
                    var i = 0
                    while (i < s.length) {
                        val end = minOf(i + MAX_CHARS, s.length)
                        chunks.add(s.substring(i, end))
                        i = end
                    }
                }
                cur.isEmpty() -> cur.append(s)
                cur.length + 1 + s.length > MAX_CHARS -> {
                    chunks.add(cur.toString())
                    cur.clear()
                    cur.append(s)
                }
                else -> {
                    cur.append(' ').append(s)
                }
            }
        }
        if (cur.isNotEmpty()) chunks.add(cur.toString())
        return chunks
    }

    fun download(text: String, cacheDir: File): File? {
        return try {
            val url = "https://translate.google.com/translate_tts?ie=UTF-8" +
                "&q=${URLEncoder.encode(text, "UTF-8")}" +
                "&tl=ar&client=gtx"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val bytes = r.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null
                if (!cacheDir.exists()) cacheDir.mkdirs()
                val f = File(cacheDir, "tts_${System.currentTimeMillis()}_${text.hashCode()}.mp3")
                f.writeBytes(bytes)
                f
            }
        } catch (e: Exception) {
            null
        }
    }
}
