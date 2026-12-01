package com.viluong.trolyai

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Calendar

class NotificationReaderService : NotificationListenerService() {

    private lateinit var store: AppPreferencesStore
    private lateinit var ttsManager: TtsEngineManager
    private var lastSpokenKey: String = ""
    private var lastSpokenAt: Long = 0L

    override fun onCreate() {
        super.onCreate()
        store = AppPreferencesStore(applicationContext)
        ttsManager = TtsEngineManager(applicationContext, store)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val notificationItem = sbn ?: return

        // Bỏ qua thông báo chính của app để tránh lặp vô hạn
        if (notificationItem.packageName == packageName) return

        val state = store.state.value
        if (!state.assistantEnabled) return

        // Kiểm tra khung giờ 00h - 23h
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (!state.allowedHours.contains(currentHour)) return

        // Kiểm tra chế độ Không làm phiền (DND) của điện thoại
        if (isDeviceInDndMode() && !state.readInDndHours) return

        // Nếu người dùng đã chọn danh sách app cụ thể thì chỉ đọc các app đó
        if (state.selectedAppPackages.isNotEmpty() &&
            !state.selectedAppPackages.contains(notificationItem.packageName)
        ) {
            return
        }

        val extras = notificationItem.notification?.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val rawBody = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
            )?.toString()?.trim().orEmpty()

        if (rawBody.isBlank()) return

        // Chống đọc trùng lặp trong 4 giây
        val dedupKey = "${notificationItem.packageName}|${sender.orEmpty()}|$rawBody"
        val now = System.currentTimeMillis()
        if (dedupKey == lastSpokenKey && (now - lastSpokenAt) < 4_000L) return
        lastSpokenKey = dedupKey
        lastSpokenAt = now

        val appName = resolveAppName(notificationItem.packageName)
        val spokenText = VietnameseTextNormalizer.formatNotificationAnnouncement(
            appName = appName,
            sender = sender,
            content = rawBody,
            readPhoneNumbers = state.readPhoneNumbers,
            readMoneyAmounts = state.readMoneyAmounts,
            readOtpDigits = state.readOtpDigits,
            summarizeLongMessages = state.summarizeLongMessages
        )

        store.addHistory(
            type = "NOTIFICATION",
            title = "$appName${sender?.let { " • $it" }.orEmpty()}",
            body = rawBody
        )

        ttsManager.speak(
            text = spokenText,
            flush = false
        )
    }

    private fun isDeviceInDndMode(): Boolean {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            false
        }
    }

    private fun resolveAppName(pkgName: String): String {
        return try {
            val pm = packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkgName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkgName, 0)
            }
            pm.getApplicationLabel(appInfo)?.toString()?.takeIf { it.isNotBlank() } ?: pkgName
        } catch (_: Exception) {
            pkgName
        }
    }

    override fun onDestroy() {
        ttsManager.shutdown()
        super.onDestroy()
    }
}
