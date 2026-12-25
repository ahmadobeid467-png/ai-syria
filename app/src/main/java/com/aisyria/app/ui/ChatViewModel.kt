package com.aisyria.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aisyria.app.data.AppDatabase
import com.aisyria.app.data.Conversation
import com.aisyria.app.data.Message
import com.aisyria.app.network.ChatMsg
import com.aisyria.app.network.ChatOutcome
import com.aisyria.app.network.ChatClient
import com.aisyria.app.util.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.get(application).chatDao()

    val conversations: StateFlow<List<Conversation>> =
        dao.observeConversations().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
        )

    private val _currentId = MutableStateFlow<Long?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<Message>> = _currentId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else dao.observeMessages(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sending = MutableStateFlow(false)
    val streamingText = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)

    val testing = MutableStateFlow(false)
    val testResult = MutableStateFlow<String?>(null)

    fun select(id: Long) {
        _currentId.value = id
        error.value = null
        streamingText.value = ""
    }

    fun newChat() {
        _currentId.value = null
        error.value = null
        streamingText.value = ""
    }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || sending.value) return

        viewModelScope.launch {
            sending.value = true
            error.value = null
            streamingText.value = ""

            try {
                val convId = _currentId.value ?: run {
                    val id = dao.insertConversation(Conversation(title = clean.take(48)))
                    _currentId.value = id
                    id
                }

                dao.insertMessage(Message(conversationId = convId, role = "user", content = clean))

                val history = dao.getMessages(convId).map { ChatMsg(it.role, it.content) }
                val payload = listOf(ChatMsg("system", SYSTEM_PROMPT)) + history

                val outcome = withContext(Dispatchers.IO) {
                    ChatClient.streamChat(payload, SettingsStore.apiKey(getApplication<Application>())) { delta ->
                        streamingText.value = streamingText.value + delta
                    }
                }

                when (outcome) {
                    is ChatOutcome.Success -> {
                        if (outcome.text.isNotBlank()) {
                            dao.insertMessage(Message(conversationId = convId, role = "assistant", content = outcome.text))
                        }
                    }
                    is ChatOutcome.Error -> {
                        val partial = streamingText.value
                        if (partial.isNotBlank()) {
                            dao.insertMessage(Message(conversationId = convId, role = "assistant", content = partial))
                        }
                        error.value = if (outcome.retryAfterSeconds > 0)
                            "${outcome.message} (بعد ${outcome.retryAfterSeconds} ثانية)"
                        else outcome.message
                    }
                }
                streamingText.value = ""
            } catch (e: Exception) {
                error.value = "تعذّر إرسال الرسالة: ${e.message ?: "خطأ غير معروف"}"
                streamingText.value = ""
            } finally {
                sending.value = false
            }
        }
    }

    fun delete(conversation: Conversation) {
        viewModelScope.launch {
            dao.deleteMessagesByConversation(conversation.id)
            dao.deleteConversationById(conversation.id)
            if (_currentId.value == conversation.id) _currentId.value = null
        }
    }

    fun testConnection() {
        if (testing.value) return
        testing.value = true
        testResult.value = null

        viewModelScope.launch {
            val start = System.currentTimeMillis()
            val outcome = withContext(Dispatchers.IO) {
                ChatClient.chatOnce(listOf(ChatMsg("user", "قل: تم")), SettingsStore.apiKey(getApplication<Application>()), maxTokens = 8)
            }
            val ms = System.currentTimeMillis() - start
            testResult.value = when (outcome) {
                is ChatOutcome.Success -> "✅ المحادثة تعمل · ${ms}ms · ${outcome.text.take(30)}"
                is ChatOutcome.Error -> "❌ ${outcome.message} · ${ms}ms"
            }
            testing.value = false
        }
    }

    fun clearTestResult() { testResult.value = null }

    companion object {
        const val SYSTEM_PROMPT =
            "تعليمات ثابتة لا تُخالَف: " +
            "(1) اسمك \"AI Syria\". لا تقل إن اسمك \"سوريا\" ولا \"نموذج لغوي\" ولا أي اسم آخر. " +
            "إذا سُئلت عن اسمك فقل \"أنا AI Syria\". " +
            "(2) أجب دائماً بالعربية الفصحى فقط. لا تستخدم أي كلمة إنجليزية أو صينية أو حروفاً من لغات أخرى إلا إذا طلب المستخدم ذلك صراحةً. " +
            "(3) أجب باختصار ووضوح. لا تكرر السؤال ولا تبدأ بمقدمات طويلة. " +
            "(4) إن لم تعرف الإجابة فقل \"لا أعرف\" مباشرة."
    }
}
