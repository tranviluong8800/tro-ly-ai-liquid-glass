package com.viluong.trolyai

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ApiBubbleAlert(
    val id: Long,
    val title: String,
    val message: String,
    val isExpired: Boolean
)

class ApiKeyStatusManager(
    private val context: Context,
    private val store: AppPreferencesStore
) {
    companion object {
        private const val ALERT_CHANNEL_ID = "api_key_status_alerts"
        private const val ALERT_NOTIFICATION_ID = 9091
    }

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private val _bubbleAlert = MutableStateFlow<ApiBubbleAlert?>(null)
    val bubbleAlert: StateFlow<ApiBubbleAlert?> = _bubbleAlert.asStateFlow()

    init {
        ensureNotificationChannel()
    }

    fun dismissBubbleAlert() {
        _bubbleAlert.value = null
    }

    private fun triggerBubble(title: String, message: String, isExpired: Boolean) {
        _bubbleAlert.value = ApiBubbleAlert(
            id = System.currentTimeMillis(),
            title = title,
            message = message,
            isExpired = isExpired
        )
    }

    suspend fun verifyAndSaveApiKey(rawKey: String, isRuntimeCheck: Boolean = false): Boolean {
        val key = rawKey.trim()
        if (key.isEmpty()) {
            store.updateApiKeyState(
                key = "",
                active = false,
                error = true,
                statusMessage = "Ngưng / Lỗi: Chưa nhập mã API Key"
            )
            triggerBubble(
                title = "API Key không hợp lệ",
                message = "Ô mã Google API Key đang trống. Vui lòng dán mã hợp lệ để kích hoạt.",
                isExpired = false
            )
            return false
        }

        // Kiểm tra định dạng cơ bản của Google API Key (thường bắt đầu bằng AIza và đủ độ dài)
        if (!key.startsWith("AIza") || key.length < 30) {
            store.updateApiKeyState(
                key = key,
                active = false,
                error = true,
                statusMessage = "Ngưng / Lỗi: Sai định dạng mã"
            )
            triggerBubble(
                title = "API Key không hợp lệ",
                message = "Mã API Key sai định dạng hoặc thiếu ký tự (cần bắt đầu bằng AIza...).",
                isExpired = false
            )
            if (isRuntimeCheck) {
                pushExpiredStatusNotification("Google API Key không hợp lệ, vui lòng kiểm tra lại.")
            }
            return false
        }

        _isChecking.value = true
        return try {
            val result = withContext(Dispatchers.IO) {
                pingGeminiModelsEndpoint(key)
            }
            when (result.first) {
                200 -> {
                    store.updateApiKeyState(
                        key = key,
                        active = true,
                        error = false,
                        statusMessage = "Đang chạy • Kết nối API ổn định"
                    )
                    true
                }
                400, 401, 403 -> {
                    val lower = result.second.lowercase()
                    val expired = lower.contains("expired") || lower.contains("renew")
                    val statusText = if (expired) {
                        "Ngưng / Lỗi: API Key đã hết hạn"
                    } else {
                        "Ngưng / Lỗi: Mã không hợp lệ"
                    }
                    store.updateApiKeyState(
                        key = key,
                        active = false,
                        error = true,
                        statusMessage = statusText
                    )
                    if (expired) {
                        triggerBubble(
                            title = "API Key đã hết hạn",
                            message = "Mã Google API Key hiện tại đã hết hạn sử dụng. Hãy thay mã mới.",
                            isExpired = true
                        )
                        pushExpiredStatusNotification("Google API Key của bạn đã hết hạn. Chạm để thay mã mới.")
                    } else {
                        triggerBubble(
                            title = "API Key không hợp lệ",
                            message = "Google từ chối xác thực mã API Key này. Vui lòng kiểm tra hoặc đổi mã khác.",
                            isExpired = false
                        )
                        if (isRuntimeCheck) {
                            pushExpiredStatusNotification("Google API Key bị từ chối xác thực khi đang dùng.")
                        }
                    }
                    store.addHistory("ALERT", statusText, result.second.take(160))
                    false
                }
                429 -> {
                    store.updateApiKeyState(
                        key = key,
                        active = false,
                        error = true,
                        statusMessage = "Ngưng / Lỗi: Hết hạn mức (Quota)"
                    )
                    triggerBubble(
                        title = "API Key hết hạn mức",
                        message = "Mã API Key đã chạm giới hạn lượt dùng hoặc hết hạn mức miễn phí.",
                        isExpired = true
                    )
                    pushExpiredStatusNotification("Google API Key đã hết hạn mức sử dụng. Chạm để cập nhật.")
                    store.addHistory("ALERT", "API Key hết hạn mức", "HTTP 429 Quota Exceeded")
                    false
                }
                else -> {
                    store.updateApiKeyState(
                        key = key,
                        active = false,
                        error = true,
                        statusMessage = "Ngưng / Lỗi: Mất kết nối (${result.first})"
                    )
                    triggerBubble(
                        title = "Không kiểm tra được API Key",
                        message = "Lỗi kết nối máy chủ Google (mã ${result.first}). Kiểm tra mạng hoặc thử lại.",
                        isExpired = false
                    )
                    false
                }
            }
        } finally {
            _isChecking.value = false
        }
    }

    suspend fun generateReplyWithGemini(prompt: String): String? {
        val state = store.state.value
        val key = state.googleApiKey.trim()
        if (key.isEmpty() || !state.apiKeyActive) return null

        return withContext(Dispatchers.IO) {
            try {
                val endpoint =
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$key"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }

                val payload = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "Trả lời ngắn gọn, tự nhiên bằng tiếng Việt: $prompt"
                                    )
                                )
                            )
                        )
                    )
                }.toString()

                conn.outputStream.use { os ->
                    os.write(payload.toByteArray(Charsets.UTF_8))
                }

                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val candidates = json.optJSONArray("candidates")
                    val text = candidates?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                    text?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    val errBody = try {
                        conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    } catch (_: Exception) {
                        ""
                    }
                    handleRuntimeApiFailure(key, code, errBody)
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun handleRuntimeApiFailure(key: String, httpCode: Int, errorBody: String) {
        val isQuotaOrExpired = httpCode == 429 ||
            errorBody.contains("expired", ignoreCase = true) ||
            errorBody.contains("API_KEY_INVALID", ignoreCase = true)

        val statusMsg = if (httpCode == 429) {
            "Ngưng / Lỗi: Hết hạn mức khi đang dùng"
        } else {
            "Ngưng / Lỗi: API Key hết hạn hoặc không hợp lệ"
        }

        store.updateApiKeyState(
            key = key,
            active = false,
            error = true,
            statusMessage = statusMsg
        )
        triggerBubble(
            title = if (isQuotaOrExpired) "API Key tự hết hạn" else "Lỗi API Key",
            message = "API Key ngừng hoạt động trong lúc sử dụng (mã $httpCode). Vui lòng kiểm tra.",
            isExpired = isQuotaOrExpired
        )
        pushExpiredStatusNotification(
            "Google API Key đã tự hết hạn hoặc hết hạn mức trong lúc sử dụng. Bấm để thay mã."
        )
        store.addHistory("ALERT", statusMsg, errorBody.take(160))
    }

    private fun pingGeminiModelsEndpoint(apiKey: String): Pair<Int, String> {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            Pair(code, body)
        } catch (e: Exception) {
            Pair(-1, e.message ?: "Network error")
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Cảnh báo trạng thái Google API Key",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo ngay trên thanh trạng thái khi Google API Key hết hạn"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    fun pushExpiredStatusNotification(message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "SETTINGS")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Trợ Lý AI • Cảnh báo Google API Key")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(ALERT_NOTIFICATION_ID, notification)
    }
}
