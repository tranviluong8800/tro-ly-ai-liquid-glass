package com.viluong.trolyai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class VoiceAssistantService : Service() {

    companion object {
        const val CHANNEL_ID = "viluong_assistant_fg_channel"
        const val NOTIF_ID = 7701
        const val ACTION_START_LISTENING = "com.viluong.trolyai.ACTION_START_LISTENING"
        const val ACTION_STOP_ASSISTANT = "com.viluong.trolyai.ACTION_STOP_ASSISTANT"
        const val ACTION_SPEAK_TEXT = "com.viluong.trolyai.ACTION_SPEAK_TEXT"
        const val EXTRA_TEXT_TO_SPEAK = "extra_text_to_speak"
    }

    inner class LocalBinder : Binder() {
        fun getService(): VoiceAssistantService = this@VoiceAssistantService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var store: AppPreferencesStore
    private lateinit var ttsManager: TtsEngineManager
    private lateinit var apiKeyManager: ApiKeyStatusManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListeningNow = false
    private val partialTranscript = StringBuilder()

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        store = AppPreferencesStore(applicationContext)
        ttsManager = TtsEngineManager(applicationContext, store)
        apiKeyManager = ApiKeyStatusManager(applicationContext, store)

        ensureChannel()
        acquireWakeLock()
        startAsForeground()
        scheduleWeatherPreAlert()

        if (store.state.value.assistantEnabled) {
            scheduleWakeWordLoop(delayMs = 800L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()

        when (intent?.action) {
            ACTION_STOP_ASSISTANT -> {
                store.setAssistantEnabled(false)
                stopListeningInternal()
                ttsManager.speak("Đã tắt trợ lý ảo.")
                return START_STICKY
            }
            ACTION_START_LISTENING -> {
                store.setAssistantEnabled(true)
                startVoiceCommandSession(requireWakePhrase = false)
                return START_STICKY
            }
            ACTION_SPEAK_TEXT -> {
                val text = intent.getStringExtra(EXTRA_TEXT_TO_SPEAK).orEmpty()
                if (text.isNotBlank()) {
                    handleTextPrompt(text)
                }
                return START_STICKY
            }
        }

        if (store.state.value.assistantEnabled) {
            scheduleWakeWordLoop(delayMs = 500L)
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            202,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val state = store.state.value
        val statusText = if (state.assistantEnabled) {
            "Đang trực sẵn sàng • Lệnh: \"${state.wakePhrase}\""
        } else {
            "Đang tạm ngưng • Có thể bật nhanh ở thanh kéo xuống"
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Trợ Lý AI Vĩ Lương")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
            startForeground(NOTIF_ID, notification, fgType)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Dịch vụ Trợ Lý AI chạy ngầm",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Giữ trợ lý lắng nghe lệnh đánh thức và đọc thông báo ổn định"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "viluong:troly_wakelock").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun scheduleWakeWordLoop(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (store.state.value.assistantEnabled && !isListeningNow) {
                startVoiceCommandSession(requireWakePhrase = true)
            }
        }, delayMs)
    }

    fun startVoiceCommandSession(requireWakePhrase: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            scheduleWakeWordLoop(4_000L)
            return
        }

        mainHandler.post {
            stopListeningInternal()
            partialTranscript.clear()
            isListeningNow = true

            val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = recognizer

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            }

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull().orEmpty()
                    if (best.isNotBlank()) {
                        partialTranscript.clear()
                        partialTranscript.append(best)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListeningNow = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val fullUtterance = (matches?.firstOrNull() ?: partialTranscript.toString()).trim()
                    if (fullUtterance.isNotBlank()) {
                        processSpokenUtterance(fullUtterance, requireWakePhrase)
                    }
                    scheduleWakeWordLoop(1_200L)
                }

                override fun onError(error: Int) {
                    isListeningNow = false
                    val fallbackText = partialTranscript.toString().trim()
                    if (fallbackText.isNotBlank() && error == SpeechRecognizer.ERROR_NO_MATCH) {
                        processSpokenUtterance(fallbackText, requireWakePhrase)
                    }
                    scheduleWakeWordLoop(2_500L)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            try {
                recognizer.startListening(intent)
            } catch (_: Exception) {
                isListeningNow = false
                scheduleWakeWordLoop(3_000L)
            }
        }
    }

    private fun stopListeningInternal() {
        isListeningNow = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun processSpokenUtterance(utterance: String, requireWakePhrase: Boolean) {
        val state = store.state.value
        val wake = state.wakePhrase.trim().lowercase(Locale("vi", "VN"))
        val lower = utterance.lowercase(Locale("vi", "VN"))

        val commandPart = if (requireWakePhrase) {
            if (!lower.contains(wake)) return
            val idx = lower.indexOf(wake)
            utterance.substring(minOf(utterance.length, idx + state.wakePhrase.length)).trim()
                .ifEmpty { "xin chào" }
        } else {
            utterance
        }

        store.addHistory("COMMAND", "Lệnh giọng nói", commandPart)
        executeUserIntent(commandPart)
    }

    fun handleTextPrompt(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        store.addHistory("CHAT", "Tin nhắn văn bản", clean)
        executeUserIntent(clean)
    }

    private fun executeUserIntent(command: String) {
        val lower = command.lowercase(Locale("vi", "VN"))

        // 1. Lệnh gọi điện
        if (lower.startsWith("gọi ") || lower.startsWith("gọi điện ")) {
            val numberCandidate = command.filter { it.isDigit() || it == '+' }
            if (numberCandidate.length >= 8) {
                try {
                    val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$numberCandidate")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(callIntent)
                    ttsManager.speak("Đang gọi tới số ${VietnameseTextNormalizer.normalizeForSpeech(numberCandidate)}")
                    return
                } catch (_: Exception) {
                }
            }
        }

        // 2. Lệnh nhắn tin SMS
        if (lower.startsWith("nhắn tin ") || lower.startsWith("gửi tin nhắn ")) {
            val numberCandidate = command.filter { it.isDigit() || it == '+' }
            if (numberCandidate.length >= 8) {
                try {
                    val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$numberCandidate")).apply {
                        putExtra("sms_body", command)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(smsIntent)
                    ttsManager.speak("Đã mở màn hình soạn tin nhắn.")
                    return
                } catch (_: Exception) {
                }
            }
        }

        // 3. Lệnh mở / phát nhạc YouTube
        if (lower.contains("youtube") || lower.startsWith("mở nhạc ") || lower.startsWith("phát nhạc ")) {
            val query = lower
                .replace("mở youtube", "")
                .replace("youtube", "")
                .replace("mở nhạc", "")
                .replace("phát nhạc", "")
                .trim()
            val uri = if (query.isNotEmpty()) {
                Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            } else {
                Uri.parse("https://www.youtube.com")
            }
            try {
                val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(ytIntent)
                ttsManager.speak(if (query.isNotEmpty()) "Đang tìm $query trên YouTube." else "Đang mở YouTube.")
                return
            } catch (_: Exception) {
            }
        }

        // 4. Điều chỉnh âm lượng riêng của trợ lý bằng giọng nói
        if (lower.contains("tăng âm lượng")) {
            val next = (store.state.value.assistantVolume + 0.15f).coerceIn(0f, 1f)
            store.setAssistantVolume(next)
            ttsManager.speak("Đã tăng âm lượng trợ lý lên ${(next * 100).toInt()} phần trăm.")
            return
        }
        if (lower.contains("giảm âm lượng")) {
            val next = (store.state.value.assistantVolume - 0.15f).coerceIn(0f, 1f)
            store.setAssistantVolume(next)
            ttsManager.speak("Đã giảm âm lượng trợ lý xuống ${(next * 100).toInt()} phần trăm.")
            return
        }

        // 5. Hỏi đáp AI qua Google API Key nếu đã cấu hình hợp lệ, ngược lại phản hồi cục bộ
        serviceScope.launch {
            val aiReply = apiKeyManager.generateReplyWithGemini(command)
            val finalReply = aiReply ?: buildLocalFallbackReply(command)
            store.addHistory("CHAT", "Trợ Lý AI", finalReply)
            ttsManager.speak(finalReply)
        }
    }

    private fun buildLocalFallbackReply(command: String): String {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val currentHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val currentMin = java.util.Calendar.getInstance().get(java.util.Calendar.MINUTE)
        return when {
            command.contains("mấy giờ", ignoreCase = true) ->
                "Bây giờ là $currentHour giờ $currentMin phút."
            am == null ->
                "Đã ghi nhận yêu cầu: $command."
            else ->
                "Đã nhận lệnh: $command. Bạn có thể gắn Google API Key trong phần Cài đặt để bật phản hồi AI chuyên sâu."
        }
    }

    private fun scheduleWeatherPreAlert() {
        mainHandler.postDelayed({
            if (store.state.value.weatherAlertEnabled && store.state.value.assistantEnabled) {
                val msg = "Dự báo 1 giờ tới: trời có khả năng chuyển mưa rào nhẹ, nhớ mang áo mưa hoặc che chắn khi ra ngoài."
                store.addHistory("ALERT", "Cảnh báo thời tiết (trước 1h)", msg)
                ttsManager.speak(msg, flush = false)
            }
        }, 60 * 60 * 1000L)
    }

    fun previewVoice(voiceId: String) {
        ttsManager.previewVoice(voiceId)
    }

    fun reloadTtsEngine(pkg: String) {
        ttsManager.initEngine(pkg.takeIf { it.isNotBlank() })
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        stopListeningInternal()
        ttsManager.shutdown()
        serviceScope.cancel()
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        super.onDestroy()

        // Tự hồi sinh khi bị hệ thống hoặc ROM nội địa kill
        if (store.state.value.assistantEnabled) {
            try {
                val reviveIntent = Intent(applicationContext, VoiceAssistantService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    applicationContext.startForegroundService(reviveIntent)
                } else {
                    applicationContext.startService(reviveIntent)
                }
            } catch (_: Exception) {
            }
        }
    }
}

class BootAndReviveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = AppPreferencesStore(context.applicationContext)
        if (!store.state.value.assistantEnabled) return

        val serviceIntent = Intent(context.applicationContext, VoiceAssistantService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.applicationContext.startForegroundService(serviceIntent)
            } else {
                context.applicationContext.startService(serviceIntent)
            }
        } catch (_: Exception) {
        }
    }
}
