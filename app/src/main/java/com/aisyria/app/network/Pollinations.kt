package com.aisyria.app.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ChatMsg(val role: String, val content: String)

sealed class ChatOutcome {
    data class Success(val text: String) : ChatOutcome()
    data class Error(val message: String, val retryAfterSeconds: Long = 0) : ChatOutcome()
}

object PollinationsClient {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val chatClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val quickClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    const val TEXT_BASE = "https://text.pollinations.ai"

    fun streamChat(messages: List<ChatMsg>, onDelta: (String) -> Unit): ChatOutcome {
        val body = JSONObject().apply {
            put("model", "openai")
            put("stream", true)
            put("private", true)
            put("messages", messages.toJson())
        }.toString()

        val request = Request.Builder()
            .url("$TEXT_BASE/openai")
            .header("Accept", "text/event-stream")
            .header("Referer", "https://aisyria.app")
            .post(body.toRequestBody(jsonType))
            .build()

        return try {
            chatClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val text = response.body?.string().orEmpty()
                    val retry = response.header("Retry-After")?.toLongOrNull() ?: 0L
                    return ChatOutcome.Error(friendlyHttpError(response.code, text), retry)
                }

                val source = response.body?.source()
                    ?: return ChatOutcome.Error("استجابة فارغة من الخادم")

                val full = StringBuilder()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isEmpty()) continue

                    val delta = JSONObject(data)
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("delta")
                        ?.optString("content")
                        .orEmpty()

                    if (delta.isNotEmpty()) {
                        full.append(delta)
                        onDelta(delta)
                    }
                }

                if (full.isEmpty()) ChatOutcome.Error("لم يصل نص من الخدمة. أعد المحاولة.")
                else ChatOutcome.Success(full.toString())
            }
        } catch (e: IOException) {
            ChatOutcome.Error("تعذّر الاتصال بخدمة المحادثة. تحقق من الإنترنت.")
        } catch (e: Exception) {
            ChatOutcome.Error("خطأ غير متوقع: ${e.message ?: "غير معروف"}")
        }
    }

    fun chatOnce(messages: List<ChatMsg>, maxTokens: Int = 400): ChatOutcome {
        val body = JSONObject().apply {
            put("model", "openai")
            put("stream", false)
            put("private", true)
            put("max_tokens", maxTokens)
            put("messages", messages.toJson())
        }.toString()

        val request = Request.Builder()
            .url("$TEXT_BASE/openai")
            .header("Referer", "https://aisyria.app")
            .post(body.toRequestBody(jsonType))
            .build()

        return try {
            quickClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val retry = response.header("Retry-After")?.toLongOrNull() ?: 0L
                    return ChatOutcome.Error(friendlyHttpError(response.code, text), retry)
                }

                val content = JSONObject(text)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()

                if (content.isBlank()) ChatOutcome.Error("لم يصل نص من الخدمة. أعد المحاولة.")
                else ChatOutcome.Success(content)
            }
        } catch (e: IOException) {
            ChatOutcome.Error("تعذّر الاتصال بخدمة المحادثة. تحقق من الإنترنت.")
        } catch (e: Exception) {
            ChatOutcome.Error("خطأ غير متوقع: ${e.message ?: "غير معروف"}")
        }
    }

    fun friendlyHttpError(code: Int, body: String): String = when (code) {
        429 -> {
            val wait = Regex("\"retry_after\"\\s*:\\s*(\\d+)").find(body)?.groupValues?.get(1)
            if (wait != null) "انتهت الحصة المجانية مؤقتاً. أعد المحاولة بعد $wait ثانية."
            else "انتهت الحصة المجانية مؤقتاً. انتظر قليلاً ثم أعد المحاولة."
        }
        401, 403 -> "الخدمة رفضت الطلب. لا توجد مفاتيح مدفوعة داخل التطبيق."
        500, 502, 503 -> "الخدمة المجانية مشغولة حالياً. أعد المحاولة بعد قليل."
        else -> "خطأ HTTP $code: ${body.take(160)}"
    }

    private fun List<ChatMsg>.toJson(): JSONArray = JSONArray().apply {
        forEach { m ->
            put(JSONObject().apply {
                put("role", m.role)
                put("content", m.content)
            })
        }
    }
}
