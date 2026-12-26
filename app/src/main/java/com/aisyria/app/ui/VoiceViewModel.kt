package com.aisyria.app.ui

import android.app.Application
import android.content.Intent
import android.media.AudioAttributes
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class VoiceViewModel(application: Application) : AndroidViewModel(application) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    val state = MutableStateFlow(State.IDLE)
    val partial = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)
    val muted = MutableStateFlow(false)
    val ttsAvailable = MutableStateFlow(true)
    val messages = MutableStateFlow<List<VoiceMsg>>(emptyList())

    data class VoiceMsg(val role: String, val text: String)

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var continuous = false
    private var busy = false
    private var lastHandled = ""
    private var speakJob: Job? = null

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
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            } else {
                ttsAvailable.value = false
            }
        }
    }

    fun startContinuous() {
        continuous = true
        error.value = null
        startListeningNow()
    }

    fun stopAll() {
        continuous = false
        speakJob?.cancel()
        recognizer?.cancel()
        tts?.stop()
        state.value = State.IDLE
        partial.value = ""
    }

    fun toggleMute() {
        muted.value = !muted.value
        if (muted.value) tts?.stop()
    }

    private fun startListeningNow() {
        if (busy || !continuous) return
        error.value = null
        partial.value = ""

        if (!SpeechRecognizer.isRecognitionAvailable(getApplication<Application>())) {
            error.value = "التعرف على الكلام غير متوفر على هذا الجهاز."
            continuous = false
            return
        }

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(getApplication<Application>())
                .apply { setRecognitionListener(listener) }
        }

        state.value = State.LISTENING
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SY")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SY")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200)
        }
        recognizer?.startListening(intent)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {
            // مقاطعة: بمجرد ما يبدأ المستخدم يحكي
            if (state.value == State.SPEAKING || speakJob?.isActive == true) {
                speakJob?.cancel()
                tts?.stop()
                state.value = State.LISTENING
            }
        }
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(errorCode: Int) {
            partial.value = ""
            if (!continuous) return
            val retryable = errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                errorCode == SpeechRecognizer.ERROR_NETWORK ||
                errorCode == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
            if (retryable) {
                // إعادة تشغيل تلقائي — استمع من جديد
                viewModelScope.launch {
                    delay(300)
                    startListeningNow()
                }
            } else {
                error.value = recognitionError(errorCode)
                state.value = State.IDLE
                continuous = false
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            if (text.isNotEmpty()) partial.value = text
        }

        override fun onResults(results: Bundle?) {
            partial.value = ""
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isBlank() || text == lastHandled) {
                if (continuous) {
                    viewModelScope.launch {
                        delay(250)
                        startListeningNow()
                    }
                }
                return
            }
            lastHandled = text
            handleUtterance(text)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleUtterance(text: String) {
        if (busy) return
        busy = true
        state.value = State.THINKING

        messages.value = messages.value + VoiceMsg("user", text)

        viewModelScope.launch {
            val history = messages.value
                .takeLast(8)
                .map { ChatMsg(it.role, it.text) }

            val payload = listOf(ChatMsg("system", SYSTEM_PROMPT)) + history

            val outcome = withContext(Dispatchers.IO) {
                ChatClient.chatOnce(payload, apiKey = "", maxTokens = 300)
            }

            when (outcome) {
                is ChatOutcome.Success -> {
                    val reply = outcome.text.trim()
                    messages.value = messages.value + VoiceMsg("assistant", reply)
                    speak(reply)
                }
                is ChatOutcome.Error -> {
                    error.value = outcome.message
                    state.value = State.IDLE
                    busy = false
                    if (continuous) {
                        delay(500)
                        startListeningNow()
                    }
                }
            }
        }
    }

    private fun speak(text: String) {
        if (muted.value || !ttsReady) {
            busy = false
            state.value = State.IDLE
            if (continuous) {
                viewModelScope.launch { delay(200); startListeningNow() }
            }
            return
        }

        state.value = State.SPEAKING
        val clean = text.replace(Regex("[\\*#_`>\\-]{1,}"), "").trim()

        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            val done = CompletableDeferred<Boolean>()
            val listenerTts = TextToSpeech.OnUtteranceCompletedListener { done.complete(true) }
            try {
                tts?.setOnUtteranceCompletedListener(listenerTts)
            } catch (_: Throwable) {}
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "ai_syria_live")

            // انتظر انتهاء الكلام (حد أقصى حسب طول النص)
            val maxWait = (clean.length * 80L).coerceIn(3000L, 30000L)
            val finished = withTimeoutOrNull(maxWait) { done.await() } ?: false
            if (!finished) {
                // احتياط: انتظر كامل المدة
                delay(800)
            }

            if (state.value == State.SPEAKING) {
                busy = false
                state.value = State.IDLE
                if (continuous) {
                    delay(200)
                    lastHandled = ""
                    startListeningNow()
                }
            }
        }
    }

    override fun onCleared() {
        continuous = false
        recognizer?.destroy()
        tts?.shutdown()
        super.onCleared()
    }

    private fun recognitionError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "خطأ في الميكروفون"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "لم يُمنح إذن الميكروفون"
        SpeechRecognizer.ERROR_NETWORK -> "التعرف يحتاج اتصالاً بالإنترنت"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "انتهت مهلة الشبكة"
        SpeechRecognizer.ERROR_NO_MATCH -> "لم أفهم الكلام"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "خدمة التعرف مشغولة"
        SpeechRecognizer.ERROR_SERVER -> "خطأ من خدمة التعرف"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم أسمع صوتاً"
        else -> "تعذّر التعرف (رمز $code)"
    }

    companion object {
        const val SYSTEM_PROMPT =
            "اسمك AI Syria. أنت مساعد صوتي. أجب باللهجة السورية العامية، باختصار شديد وجمل قصيرة " +
            "(جملة أو جملتين). لأن الرد سيُقرأ صوتياً، لا تستعمل رموزاً ولا عناوين ولا ماركداون ولا قوائم. " +
            "استعمل كلمات سورية طبيعية: شو، كيفك، هلأ، منيح، كتير، ليش، وين، بدي، هيك. " +
            "إذا سأل المستخدم عن شي، جاوب مباشرة بلا مقدمات."
    }
}
