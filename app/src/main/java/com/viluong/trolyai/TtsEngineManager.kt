package com.viluong.trolyai

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class VoicePresetOption(
    val id: String,
    val label: String,
    val pitch: Float,
    val speechRate: Float,
    val sampleText: String
)

class TtsEngineManager(
    private val context: Context,
    private val store: AppPreferencesStore
) {

    val voicePresets: List<VoicePresetOption> = listOf(
        VoicePresetOption(
            id = "default_vi",
            label = "Giọng chuẩn tiếng Việt",
            pitch = 1.0f,
            speechRate = 1.0f,
            sampleText = "Xin chào, đây là giọng đọc chuẩn của Trợ Lý AI Vĩ Lương."
        ),
        VoicePresetOption(
            id = "serious_vi",
            label = "Giọng điềm đạm, nghiêm túc",
            pitch = 0.88f,
            speechRate = 0.94f,
            sampleText = "Cảnh báo quan trọng: vui lòng kiểm tra thông báo hệ thống và trạng thái kết nối."
        ),
        VoicePresetOption(
            id = "humorous_vi",
            label = "Giọng vui tươi, linh hoạt",
            pitch = 1.14f,
            speechRate = 1.08f,
            sampleText = "Haha, nghe thử giọng này xem có thấy tỉnh táo và vui vẻ hơn chưa nào!"
        )
    )

    private var tts: TextToSpeech? = null
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _speakingId = MutableStateFlow<String?>(null)
    val speakingId: StateFlow<String?> = _speakingId.asStateFlow()

    private val pendingQueue = mutableListOf<Triple<String, String?, String>>()

    init {
        initEngine(store.state.value.ttsEnginePackage.takeIf { it.isNotBlank() })
    }

    fun initEngine(preferredPackage: String? = null) {
        _isReady.value = false
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }

        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS && tts != null) {
                configureDefaultVietnamese()
                _isReady.value = true
                flushQueue()
            } else if (preferredPackage != null) {
                // Nếu engine chỉ định lỗi (ví dụ thiếu mạng/offline), rơi về engine mặc định của máy
                initEngine(null)
            } else {
                _isReady.value = false
            }
        }

        tts = if (!preferredPackage.isNullOrBlank()) {
            TextToSpeech(context.applicationContext, listener, preferredPackage)
        } else {
            TextToSpeech(context.applicationContext, listener)
        }

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _speakingId.value = utteranceId
            }

            override fun onDone(utteranceId: String?) {
                if (_speakingId.value == utteranceId) {
                    _speakingId.value = null
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (_speakingId.value == utteranceId) {
                    _speakingId.value = null
                }
            }
        })
    }

    private fun configureDefaultVietnamese() {
        val engine = tts ?: return
        val viLocale = Locale("vi", "VN")
        val langResult = engine.isLanguageAvailable(viLocale)
        if (langResult >= TextToSpeech.LANG_AVAILABLE) {
            engine.language = viLocale
        } else {
            engine.language = Locale.getDefault()
        }

        // Kênh âm lượng độc lập cho trợ lý (USAGE_ASSISTANCE_SONIFICATION / ALARM), tách riêng khỏi MEDIA
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        engine.setAudioAttributes(attrs)
    }

    fun getAvailableEngines(): List<TextToSpeech.EngineInfo> {
        return try {
            tts?.engines ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getAvailableVoices(): List<Voice> {
        return try {
            tts?.voices?.filter { it.locale.language.equals("vi", ignoreCase = true) }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun previewVoice(voiceId: String) {
        val preset = voicePresets.firstOrNull { it.id == voiceId } ?: voicePresets.first()
        speak(
            text = preset.sampleText,
            overrideVoiceId = preset.id,
            utteranceKey = "preview_${preset.id}"
        )
    }

    fun speak(
        text: String,
        overrideVoiceId: String? = null,
        utteranceKey: String? = null,
        flush: Boolean = true
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        val id = utteranceKey ?: "utt_${UUID.randomUUID()}"
        if (!_isReady.value || tts == null) {
            pendingQueue.add(Triple(clean, overrideVoiceId, id))
            return
        }

        val state = store.state.value
        val targetVoiceId = overrideVoiceId ?: state.activeVoiceId
        val preset = voicePresets.firstOrNull { it.id == targetVoiceId } ?: voicePresets.first()

        val engine = tts ?: return
        engine.setPitch(preset.pitch)
        engine.setSpeechRate(preset.speechRate)

        // Áp dụng mức âm lượng riêng đã lưu bền vững (0.0f .. 1.0f) qua key volume của TTS
        val params = Bundle().apply {
            putFloat(
                TextToSpeech.Engine.KEY_PARAM_VOLUME,
                state.assistantVolume.coerceIn(0.05f, 1.0f)
            )
            putInt(
                TextToSpeech.Engine.KEY_PARAM_STREAM,
                android.media.AudioManager.STREAM_NOTIFICATION
            )
        }

        val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        engine.speak(clean, queueMode, params, id)
    }

    private fun flushQueue() {
        val items = pendingQueue.toList()
        pendingQueue.clear()
        items.forEachIndexed { idx, (text, voiceId, id) ->
            speak(text = text, overrideVoiceId = voiceId, utteranceKey = id, flush = idx == 0)
        }
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        _speakingId.value = null
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        _isReady.value = false
    }
}
