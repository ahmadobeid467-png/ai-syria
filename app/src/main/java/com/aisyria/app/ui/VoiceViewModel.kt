package com.aisyria.app.ui

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aisyria.app.network.ChatClient
import com.aisyria.app.network.ChatMsg
import com.aisyria.app.network.ChatOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class VoiceViewModel(application: Application) : AndroidViewModel(application) {
    val listening = MutableStateFlow(false)
    val partial = MutableStateFlow("")
    val recognized = MutableStateFlow("")
    val answer = MutableStateFlow("")
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val ttsAvailable = MutableStateFlow(true)

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        tts = TextToSpeech(application) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val locales = listOf("ar-SY", "ar-SA", "ar-EG", "ar")
                var found = false
                for (tag in locales) {
                    val r = tts?.setLanguage(Locale.forLanguageTag(tag)) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    if (r >= TextToSpeech.LANG_AVAILABLE) { found = true; break }
                }
                ttsReady = found
                if (!found) ttsAvailable.value = false
                tts?.setSpeechRate(0.95f)
            } else {
                ttsAvailable.value = false
            }
        }
    }

    fun startListening() {
        error.value = null
        partial.value = ""
        recognized.value = ""

        if (!SpeechRecognizer.isRecognitionAvailable(getApplication<Application>())) {
            error.value = "التعرف على الكلام غير متوفر على هذا الجهاز. استخدم الكتابة."
            return
        }

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(getApplication<Application>())
                .apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) { listening.value = true }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() { listening.value = false }
                        override fun onError(errorCode: Int) {
                            listening.value = false
                            error.value = recognitionError(errorCode)
                        }
                        override fun onResults(results: Bundle?) {
                            listening.value = false
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            recognized.value = text
                            if (text.isNotBlank()) sendText(text)
                        }
                        override fun onPartialResults(partialResults: Bundle?) {
                            val text = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (text.isNotEmpty()) partial.value = text
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SY")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SY")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer?.startListening(intent)
    }

    fun stopListening() {
        recognizer?.stopListening()
        listening.value = false
    }

    fun sendText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || busy.value) return

        busy.value = true
        error.value = null
        answer.value = ""

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                ChatClient.chatOnce(
                    listOf(
                        ChatMsg("system", SYRIAN_PROMPT),
                        ChatMsg("user", clean)
                    ),
                    apiKey = "",
                    maxTokens = 512
                )
            }

            when (outcome) {
                is ChatOutcome.Success -> {
                    answer.value = outcome.text
                    speak(outcome.text)
                }
                is ChatOutcome.Error -> error.value = outcome.message
            }

            busy.value = false
        }
    }

    fun speak(text: String) {
        if (!ttsReady) return
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ai_syria_tts")
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    override fun onCleared() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onCleared()
    }

    private fun recognitionError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "خطأ في الميكروفون"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "لم يُمنح إذن الميكروفون"
        SpeechRecognizer.ERROR_NETWORK -> "التعرف يحتاج اتصالاً بالإنترنت"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "انتهت مهلة الشبكة"
        SpeechRecognizer.ERROR_NO_MATCH -> "لم أفهم الكلام، جرّب مرة أخرى"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "خدمة التعرف مشغولة"
        SpeechRecognizer.ERROR_SERVER -> "خطأ من خدمة التعرف"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم أسمع صوتاً"
        else -> "تعذّر التعرف على الكلام (رمز $code)"
    }

    companion object {
        const val SYRIAN_PROMPT =
            "اسمك AI Syria. أجب باللهجة السورية العامية، باختصار وود. " +
            "استعمل كلمات سورية طبيعية (شو، كيفك، هلأ، منيح، كتير، ليش، وين، بدي). " +
            "أجب بجمل قصيرة لأن الرد سيُقرأ صوتياً. " +
            "لا تستعمل رموزاً ولا عناوين ولا تنسيقات ماركداون."
    }
}
