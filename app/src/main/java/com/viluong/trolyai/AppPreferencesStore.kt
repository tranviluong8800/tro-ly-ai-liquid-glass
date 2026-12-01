package com.viluong.trolyai

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val id: Long,
    val type: String, // "CHAT", "COMMAND", "NOTIFICATION", "ALERT"
    val title: String,
    val body: String,
    val timestamp: Long
)

data class AppState(
    val assistantEnabled: Boolean = true,
    val themeColor: LiquidThemeColor = LiquidThemeColor.LIQUID_PURPLE,
    val wakePhrase: String = "ok trợ lý",
    val assistantVolume: Float = 0.85f,
    val ttsEnginePackage: String = "",
    val selectedVoiceIds: Set<String> = setOf("default_vi", "serious_vi", "humorous_vi"),
    val activeVoiceId: String = "default_vi",
    val googleApiKey: String = "",
    val apiKeyActive: Boolean = false,
    val apiKeyError: Boolean = false,
    val apiKeyStatusMessage: String = "Chưa gắn API Key",
    val readPhoneNumbers: Boolean = true,
    val readMoneyAmounts: Boolean = true,
    val readOtpDigits: Boolean = true,
    val summarizeLongMessages: Boolean = true,
    val readInDndHours: Boolean = false,
    val allowedHours: Set<Int> = (0..23).toSet(),
    val selectedAppPackages: Set<String> = emptySet(),
    val weatherAlertEnabled: Boolean = true,
    val history: List<HistoryEntry> = emptyList()
)

class AppPreferencesStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("viluong_trolyai_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private fun loadState(): AppState {
        val enabled = prefs.getBoolean("assistant_enabled", true)
        val theme = LiquidThemeColor.fromId(prefs.getString("theme_color", LiquidThemeColor.LIQUID_PURPLE.id))
        val wake = prefs.getString("wake_phrase", "ok trợ lý") ?: "ok trợ lý"
        val volume = prefs.getFloat("assistant_volume_persisted", 0.85f).coerceIn(0f, 1f)
        val ttsPkg = prefs.getString("tts_engine_pkg", "") ?: ""
        val voices = prefs.getStringSet(
            "selected_voice_ids",
            setOf("default_vi", "serious_vi", "humorous_vi")
        )?.toSet() ?: setOf("default_vi")
        val activeVoice = prefs.getString("active_voice_id", "default_vi") ?: "default_vi"
        val apiKey = prefs.getString("google_api_key", "") ?: ""
        val apiActive = prefs.getBoolean("api_key_active", false)
        val apiError = prefs.getBoolean("api_key_error", false)
        val apiMsg = prefs.getString("api_key_status_msg", "Chưa gắn API Key") ?: "Chưa gắn API Key"

        val readPhone = prefs.getBoolean("read_phone_numbers", true)
        val readMoney = prefs.getBoolean("read_money_amounts", true)
        val readOtp = prefs.getBoolean("read_otp_digits", true)
        val summarizeLong = prefs.getBoolean("summarize_long_messages", true)
        val readInDnd = prefs.getBoolean("read_in_dnd_hours", false)

        val hoursStr = prefs.getStringSet("allowed_hours", null)
        val hours = if (hoursStr == null) {
            (0..23).toSet()
        } else {
            hoursStr.mapNotNull { it.toIntOrNull() }.filter { it in 0..23 }.toSet()
        }

        val apps = prefs.getStringSet("selected_app_packages", emptySet())?.toSet() ?: emptySet()
        val weatherAlert = prefs.getBoolean("weather_alert_enabled", true)
        val historyList = parseHistory(prefs.getString("history_json", "[]") ?: "[]")

        return AppState(
            assistantEnabled = enabled,
            themeColor = theme,
            wakePhrase = wake,
            assistantVolume = volume,
            ttsEnginePackage = ttsPkg,
            selectedVoiceIds = voices,
            activeVoiceId = activeVoice,
            googleApiKey = apiKey,
            apiKeyActive = apiActive,
            apiKeyError = apiError,
            apiKeyStatusMessage = apiMsg,
            readPhoneNumbers = readPhone,
            readMoneyAmounts = readMoney,
            readOtpDigits = readOtp,
            summarizeLongMessages = summarizeLong,
            readInDndHours = readInDnd,
            allowedHours = hours,
            selectedAppPackages = apps,
            weatherAlertEnabled = weatherAlert,
            history = historyList
        )
    }

    private fun updateAndPersist(block: (AppState) -> AppState) {
        val next = block(_state.value)
        _state.value = next
        prefs.edit().apply {
            putBoolean("assistant_enabled", next.assistantEnabled)
            putString("theme_color", next.themeColor.id)
            putString("wake_phrase", next.wakePhrase)
            putFloat("assistant_volume_persisted", next.assistantVolume.coerceIn(0f, 1f))
            putString("tts_engine_pkg", next.ttsEnginePackage)
            putStringSet("selected_voice_ids", next.selectedVoiceIds)
            putString("active_voice_id", next.activeVoiceId)
            putString("google_api_key", next.googleApiKey)
            putBoolean("api_key_active", next.apiKeyActive)
            putBoolean("api_key_error", next.apiKeyError)
            putString("api_key_status_msg", next.apiKeyStatusMessage)
            putBoolean("read_phone_numbers", next.readPhoneNumbers)
            putBoolean("read_money_amounts", next.readMoneyAmounts)
            putBoolean("read_otp_digits", next.readOtpDigits)
            putBoolean("summarize_long_messages", next.summarizeLongMessages)
            putBoolean("read_in_dnd_hours", next.readInDndHours)
            putStringSet("allowed_hours", next.allowedHours.map { it.toString() }.toSet())
            putStringSet("selected_app_packages", next.selectedAppPackages)
            putBoolean("weather_alert_enabled", next.weatherAlertEnabled)
            putString("history_json", serializeHistory(next.history))
            commit()
        }
    }

    fun setAssistantEnabled(enabled: Boolean) = updateAndPersist { it.copy(assistantEnabled = enabled) }

    fun setThemeColor(color: LiquidThemeColor) = updateAndPersist { it.copy(themeColor = color) }

    fun setWakePhrase(phrase: String) {
        val clean = phrase.trim().ifEmpty { "ok trợ lý" }
        updateAndPersist { it.copy(wakePhrase = clean) }
    }

    fun setAssistantVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        updateAndPersist { it.copy(assistantVolume = clamped) }
    }

    fun setTtsEnginePackage(pkg: String) = updateAndPersist { it.copy(ttsEnginePackage = pkg) }

    fun toggleVoiceInDefaultPackage(voiceId: String) = updateAndPersist { current ->
        val updated = current.selectedVoiceIds.toMutableSet()
        if (updated.contains(voiceId)) {
            if (updated.size > 1) updated.remove(voiceId)
        } else {
            updated.add(voiceId)
        }
        val nextActive = if (updated.contains(current.activeVoiceId)) {
            current.activeVoiceId
        } else {
            updated.first()
        }
        current.copy(selectedVoiceIds = updated, activeVoiceId = nextActive)
    }

    fun setActiveVoiceId(voiceId: String) = updateAndPersist { current ->
        val voices = current.selectedVoiceIds + voiceId
        current.copy(selectedVoiceIds = voices, activeVoiceId = voiceId)
    }

    fun updateApiKeyState(
        key: String,
        active: Boolean,
        error: Boolean,
        statusMessage: String
    ) = updateAndPersist {
        it.copy(
            googleApiKey = key.trim(),
            apiKeyActive = active,
            apiKeyError = error,
            apiKeyStatusMessage = statusMessage
        )
    }

    fun setReadPhoneNumbers(enabled: Boolean) = updateAndPersist { it.copy(readPhoneNumbers = enabled) }
    fun setReadMoneyAmounts(enabled: Boolean) = updateAndPersist { it.copy(readMoneyAmounts = enabled) }
    fun setReadOtpDigits(enabled: Boolean) = updateAndPersist { it.copy(readOtpDigits = enabled) }
    fun setSummarizeLongMessages(enabled: Boolean) = updateAndPersist { it.copy(summarizeLongMessages = enabled) }
    fun setReadInDndHours(enabled: Boolean) = updateAndPersist { it.copy(readInDndHours = enabled) }
    fun setWeatherAlertEnabled(enabled: Boolean) = updateAndPersist { it.copy(weatherAlertEnabled = enabled) }

    fun toggleHour(hour: Int) {
        if (hour !in 0..23) return
        updateAndPersist { current ->
            val set = current.allowedHours.toMutableSet()
            if (!set.add(hour)) set.remove(hour)
            current.copy(allowedHours = set)
        }
    }

    fun toggleAppPackage(pkgName: String) = updateAndPersist { current ->
        val set = current.selectedAppPackages.toMutableSet()
        if (!set.add(pkgName)) set.remove(pkgName)
        current.copy(selectedAppPackages = set)
    }

    fun addHistory(type: String, title: String, body: String) {
        val entry = HistoryEntry(
            id = System.currentTimeMillis(),
            type = type,
            title = title,
            body = body,
            timestamp = System.currentTimeMillis()
        )
        updateAndPersist { current ->
            val nextList = (listOf(entry) + current.history).take(200)
            current.copy(history = nextList)
        }
    }

    fun clearHistory() = updateAndPersist { it.copy(history = emptyList()) }

    private fun serializeHistory(list: List<HistoryEntry>): String {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("type", item.type)
                    put("title", item.title)
                    put("body", item.body)
                    put("timestamp", item.timestamp)
                }
            )
        }
        return arr.toString()
    }

    private fun parseHistory(raw: String): List<HistoryEntry> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        HistoryEntry(
                            id = obj.optLong("id", 0L),
                            type = obj.optString("type", "CHAT"),
                            title = obj.optString("title", ""),
                            body = obj.optString("body", ""),
                            timestamp = obj.optLong("timestamp", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
