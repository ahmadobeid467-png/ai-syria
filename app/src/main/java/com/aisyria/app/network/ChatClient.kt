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

object ChatClient {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val GH_MODELS_URL = "https://models.github.ai/inference/chat/completions"
    private const val GH_MODEL = "gpt-4o-mini"
    private const val POLL_BASE = "https://text.pollinations.ai"

    fun streamChat(messages: List<ChatMsg>, apiKey: String, onDelta: (String) -> Unit): ChatOutcome {
        return if (apiKey.isNotBlank()) githubModelsStream(messages, apiKey, onDelta)
        else pollinationsStream(messages, onDelta)
    }

    fun chatOnce(messages: List<ChatMsg>, apiKey: String, maxTokens: Int = 16): ChatOutcome {
        return if (apiKey.isNotBlank()) githubModelsOnce(messages, apiKey, maxTokens)
        else pollinationsOnce(messages, maxTokens)
    }

    private fun githubModelsStream(
        messages: List<ChatMsg>,
        apiKey: String,
        onDelta: (String) -> Unit
    ): ChatOutcome {
        val body = JSONObject().apply {
            put("model", GH_MODEL)
            put("stream", true)
            put("messages", messages.toJson())
        }.toString()

        val request = Request.Builder()
            .url(GH_MODELS_URL)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "text/event-stream")
            .post(body.toRequestBody(jsonType))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val text = response.body?.string().orEmpty()
                    return ChatOutcome.Error(githubError(response.code, text))
                }

                val source = response.body?.source()
                    ?: return ChatOutcome.Error("استجابة فارغة من الخادم")

                val full = StringBuilder()
                val raw = StringBuilder()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    raw.append(line).append('\n')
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

                if (full.isEmpty()) {
                    val plain = try {
                        JSONObject(raw.toString())
                            .optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content")
                            .orEmpty()
                    } catch (e: Exception) { "" }

                    if (plain.isNotBlank()) {
                        onDelta(plain)
                        ChatOutcome.Success(plain)
                    } else {
                        val fallback = githubModelsOnce(messages, apiKey, 1024)
                        if (fallback is ChatOutcome.Success) fallback
                        else ChatOutcome.Error("لم يصل نص من الخدمة. أعد المحاولة.")
                    }
                } else ChatOutcome.Success(full.toString())
            }
        } catch (e: IOException) {
            ChatOutcome.Error("تعذّر الاتصال بخدمة المحادثة. تحقق من الإنترنت.")
        } catch (e: Exception) {
            ChatOutcome.Error("خطأ غير متوقع: ${e.message ?: "غير معروف"}")
        }
    }

    private fun githubModelsOnce(messages: List<ChatMsg>, apiKey: String, maxTokens: Int): ChatOutcome {
        val body = JSONObject().apply {
            put("model", GH_MODEL)
            put("stream", false)
            put("max_tokens", maxTokens)
            put("messages", messages.toJson())
        }.toString()

        val request = Request.Builder()
            .url(GH_MODELS_URL)
            .header("Authorization", "Bearer $apiKey")
            .post(body.toRequestBody(jsonType))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) return ChatOutcome.Error(githubError(response.code, text))

                val content = try {
                    JSONObject(text)
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                } catch (e: Exception) {
                    text.trim()
                }

                if (content.isBlank()) ChatOutcome.Error("لم يصل نص من الخدمة. أعد المحاولة.")
                else ChatOutcome.Success(content)
            }
        } catch (e: IOException) {
            ChatOutcome.Error("تعذّر الاتصال بخدمة المحادثة. تحقق من الإنترنت.")
        } catch (e: Exception) {
            ChatOutcome.Error("خطأ غير متوقع: ${e.message ?: "غير معروف"}")
        }
    }

    private fun githubError(code: Int, body: String): String = when (code) {
        401 -> "المفتاح غير صالح. افتح الإعدادات وأدخل مفتاحاً جديداً."
        403 -> "الخدمة محجوبة من شبكتك أو الحساب غير مفعّل."
        429 -> "انتهت الحصة المجانية لهذه الدقيقة. أعد المحاولة بعد قليل."
        500, 502, 503 -> "الخدمة مشغولة حالياً. أعد المحاولة."
        else -> "خطأ HTTP $code: ${body.take(160)}"
    }

    private fun pollinationsStream(messages: List<ChatMsg>, onDelta: (String) -> Unit): ChatOutcome {
        val body = JSONObject().apply {
            put("model", "openai")
            put("stream", true)
            put("private", true)
            put("messages", messages.toJson())
        }.toString()

        val request = Request.Builder()
            .url("$POLL_BASE/openai")
            .header("Accept", "text/event-stream")
            .header("Referer", "https://aisyria.app")
            .post(body.toRequestBody(jsonType))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val text = response.body?.string().orEmpty()
                    val retry = response.header("Retry-After")?.toLongOrNull() ?: 0L
                    return ChatOutcome.Error(pollError(response.code, text), retry)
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

    private fun pollinationsOnce(messages: List<ChatMsg>, maxTokens: Int): ChatOutcome {
        val body = JSONObject().apply {
            put("model", "openai")
            put("stream", false)
            put("private", true)
            put("max_tokens", maxTokens)
            put("messages", messages.toJson())
        }.toString()

        val request = Request.Builder()
            .url("$POLL_BASE/openai")
            .header("Referer", "https://aisyria.app")
            .post(body.toRequestBody(jsonType))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val retry = response.header("Retry-After")?.toLongOrNull() ?: 0L
                    return ChatOutcome.Error(pollError(response.code, text), retry)
                }

                val content = try {
                    JSONObject(text)
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                } catch (e: Exception) {
                    text.trim()
                }

                if (content.isBlank()) ChatOutcome.Error("لم يصل نص من الخدمة. أعد المحاولة.")
                else ChatOutcome.Success(content)
            }
        } catch (e: IOException) {
            ChatOutcome.Error("تعذّر الاتصال بخدمة المحادثة. تحقق من الإنترنت.")
        } catch (e: Exception) {
            ChatOutcome.Error("خطأ غير متوقع: ${e.message ?: "غير معروف"}")
        }
    }

    private fun pollError(code: Int, body: String): String = when (code) {
        429 -> "انتهت الحصة المجانية مؤقتاً. أعد المحاولة بعد قليل."
        401, 403 -> "الخدمة رفضت الطلب. أضف مفتاحاً من الإعدادات للحصول على سرعة أعلى."
        500, 502, 503 -> "الخدمة المجانية مشغولة حالياً. أعد المحاولة."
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
