package com.aisyria.app.ui

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.aisyria.app.util.GoogleTts
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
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
import kotlinx.coroutines.isActive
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
    val lastRecognized = MutableStateFlow("")

    data class VoiceMsg(val role: String, val text: String)

    private var recognizer: SpeechRecognizer? = null
    private var mediaPlayer: MediaPlayer? = null

    private var continuous = false
    private var busy = false
    private var lastHandled = ""
    private var lastPartial: String = ""
    private var partialTimer: Job? = null
    private var speakJob: Job? = null

    init {
        ttsAvailable.value = true
    }


    fun startContinuous() {
        continuous = true
        error.value = null
        startListeningNow()
    }

    fun testTts() {
        viewModelScope.launch {
            val cache = File(getApplication<Application>().cacheDir, "tts_test")
            val f = withContext(Dispatchers.IO) {
                GoogleTts.download("مرحبا، أنا AI Syria. الصوت شغال.", cache)
            }
            if (f == null) {
                error.value = "تعذّر تنزيل الصوت — تحقق من الاتصال."
            } else {
                error.value = null
                state.value = State.SPEAKING
                playFileAndWait(f)
                state.value = State.IDLE
            }
        }
    }

    fun stopAll() {
        continuous = false
        speakJob?.cancel()
        partialTimer?.cancel()
        partialTimer = null
        lastPartial = ""
        recognizer?.cancel()
        state.value = State.IDLE
        partial.value = ""
    }

    fun toggleMute() {
        muted.value = !muted.value
        if (muted.value) stopMedia()
    }

    private fun startListeningNow() {
        if (busy || !continuous) return
        error.value = null
        partial.value = ""
        lastPartial = ""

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
        }
        recognizer?.startListening(intent)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {
            // مقاطعة: بمجرد ما يبدأ المستخدم يحكي
            if (state.value == State.SPEAKING || speakJob?.isActive == true) {
                speakJob?.cancel()
                        state.value = State.LISTENING
            }
        }
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(errorCode: Int) {
            partialTimer?.cancel()
            val fallback = lastPartial.trim()
            partial.value = ""
            lastPartial = ""
            if (!continuous) return
            if ((errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                    errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                fallback.length >= 2) {
                lastRecognized.value = fallback
                lastHandled = fallback
                handleUtterance(fallback)
                return
            }
            val retryable = errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                errorCode == SpeechRecognizer.ERROR_NETWORK ||
                errorCode == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
            if (retryable) {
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
            if (text.isNotEmpty()) {
                partial.value = text
                lastPartial = text
                partialTimer?.cancel()
                partialTimer = viewModelScope.launch {
                    delay(1800)
                    if (state.value == State.LISTENING) {
                        recognizer?.stopListening()
                    }
                }
            }
        }

        override fun onResults(results: Bundle?) {
            partialTimer?.cancel()
            val fromResults = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            val text = fromResults.ifBlank { lastPartial }.trim()
            partial.value = ""
            lastPartial = ""
            if (text.isBlank() || text == lastHandled) {
                if (continuous) {
                    viewModelScope.launch {
                        delay(250)
                        startListeningNow()
                    }
                }
                return
            }
            lastRecognized.value = text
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

            var outcome = withContext(Dispatchers.IO) {
                ChatClient.chatOnce(payload, apiKey = "", maxTokens = 300)
            }

            if (outcome is ChatOutcome.Error && outcome.message.contains("لم يصل نص")) {
                delay(700)
                outcome = withContext(Dispatchers.IO) {
                    ChatClient.chatOnce(payload, apiKey = "", maxTokens = 300)
                }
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
        if (muted.value) {
            busy = false
            state.value = State.IDLE
            if (continuous) {
                viewModelScope.launch { delay(200); startListeningNow() }
            }
            return
        }

        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            val chunks = GoogleTts.splitText(text)
            val cacheDir = File(getApplication<Application>().cacheDir, "tts")
            if (chunks.isEmpty()) {
                busy = false
                state.value = State.IDLE
                if (continuous) { delay(200); startListeningNow() }
                return@launch
            }

            var allFailed = true
            for (chunk in chunks) {
                if (!isActive) return@launch
                val mp3 = withContext(Dispatchers.IO) { GoogleTts.download(chunk, cacheDir) }
                if (mp3 == null) continue
                allFailed = false
                state.value = State.SPEAKING
                playFileAndWait(mp3)
            }

            if (allFailed) error.value = "تعذّر تشغيل الصوت. تحقق من الاتصال."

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

    private suspend fun playFileAndWait(file: File) {
        suspendCoroutine<Unit> { cont ->
            try {
                stopMedia()
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnCompletionListener {
                        try { cont.resume(Unit) } catch (_: Throwable) {}
                    }
                    setOnErrorListener { _, _, _ ->
                        try { cont.resume(Unit) } catch (_: Throwable) {}
                        true
                    }
                    setOnPreparedListener { it.start() }
                    prepareAsync()
                }
                mediaPlayer = mp
            } catch (e: Exception) {
                try { cont.resume(Unit) } catch (_: Throwable) {}
            }
        }
    }

    private fun stopMedia() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Throwable) {}
        mediaPlayer = null
    }

    override fun onCleared() {
        continuous = false
        recognizer?.destroy()
        stopMedia()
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
