package com.viluong.trolyai

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MainTab(val label: String) {
    ASSISTANT("Trợ lý"),
    NOTIFICATIONS("Thông báo"),
    HISTORY("Lịch sử"),
    SETTINGS("Cài đặt")
}

class MainActivity : ComponentActivity() {

    private lateinit var store: AppPreferencesStore
    private lateinit var ttsManager: TtsEngineManager
    private lateinit var apiKeyManager: ApiKeyStatusManager
    private lateinit var capsuleManager: CapsuleOverlayManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        store = AppPreferencesStore(applicationContext)
        ttsManager = TtsEngineManager(applicationContext, store)
        apiKeyManager = ApiKeyStatusManager(applicationContext, store)
        capsuleManager = CapsuleOverlayManager(applicationContext)

        startAssistantForegroundIfNeeded()

        val initialTab = if (intent?.getStringExtra("open_tab") == "SETTINGS") {
            MainTab.SETTINGS
        } else {
            MainTab.ASSISTANT
        }

        setContent {
            AssistantMainScreen(
                store = store,
                ttsManager = ttsManager,
                apiKeyManager = apiKeyManager,
                capsuleManager = capsuleManager,
                initialTab = initialTab,
                onEnsureServiceStarted = { startAssistantForegroundIfNeeded() }
            )
        }
    }

    private fun startAssistantForegroundIfNeeded() {
        val serviceIntent = Intent(applicationContext, VoiceAssistantService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                applicationContext.startForegroundService(serviceIntent)
            } else {
                applicationContext.startService(serviceIntent)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        capsuleManager.hideCapsuleAlert()
        ttsManager.shutdown()
        super.onDestroy()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantMainScreen(
    store: AppPreferencesStore,
    ttsManager: TtsEngineManager,
    apiKeyManager: ApiKeyStatusManager,
    capsuleManager: CapsuleOverlayManager,
    initialTab: MainTab,
    onEnsureServiceStarted: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val state by store.state.collectAsState()
    val bubbleAlert by apiKeyManager.bubbleAlert.collectAsState()
    val isCheckingApi by apiKeyManager.isChecking.collectAsState()

    var currentTab by remember { mutableStateOf(initialTab) }
    var promptInput by remember { mutableStateOf("") }
    var wakePhraseInput by remember { mutableStateOf(state.wakePhrase) }
    var apiKeyInput by remember { mutableStateOf(state.googleApiKey) }

    var hasPostNotif by remember { mutableStateOf(checkPostNotificationPermission(context)) }
    var hasMicPermission by remember { mutableStateOf(checkMicPermission(context)) }
    var hasNotifListener by remember { mutableStateOf(checkNotificationListenerEnabled(context)) }
    var hasOverlayPermission by remember { mutableStateOf(checkOverlayPermission(context)) }
    var hasBatteryIgnore by remember { mutableStateOf(checkIgnoringBatteryOptimizations(context)) }
    var hasDndAccess by remember { mutableStateOf(checkNotificationPolicyAccess(context)) }

    fun refreshPermissions() {
        hasPostNotif = checkPostNotificationPermission(context)
        hasMicPermission = checkMicPermission(context)
        hasNotifListener = checkNotificationListenerEnabled(context)
        hasOverlayPermission = checkOverlayPermission(context)
        hasBatteryIgnore = checkIgnoringBatteryOptimizations(context)
        hasDndAccess = checkNotificationPolicyAccess(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val multiRuntimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissions()
    }

    val theme = state.themeColor
    val bgBrush = Brush.verticalGradient(listOf(theme.bgTop, theme.bgBottom))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            // Tiêu đề + Công tắc chính đồng bộ với Quick Settings Tile
            LiquidGlassCard(
                theme = theme,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TRỢ LÝ AI • 3D LIQUID GLASS",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (state.assistantEnabled) {
                                "Đang bật • Lệnh: \"${state.wakePhrase}\""
                            } else {
                                "Đang tắt • Đồng bộ với phím thanh kéo xuống"
                            },
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 12.sp
                        )
                    }
                    Liquid3DCheckBox(
                        checked = state.assistantEnabled,
                        theme = theme,
                        onToggle = {
                            val next = !state.assistantEnabled
                            store.setAssistantEnabled(next)
                            onEnsureServiceStarted()
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bong bóng cảnh báo tức thì cho API Key (sai / hết hạn / hết hạn mức)
            AnimatedVisibility(visible = bubbleAlert != null) {
                val alert = bubbleAlert
                if (alert != null) {
                    LiquidGlassCard(
                        theme = theme,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(if (alert.isExpired) Color(0xFFEF4444) else Color(0xFFF59E0B))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = alert.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = alert.message,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 12.sp
                                )
                            }
                            Liquid3DButton(
                                text = "Đóng",
                                theme = theme,
                                onClick = { apiKeyManager.dismissBubbleAlert() }
                            )
                        }
                    }
                }
            }

            // Thanh 4 Tab phủ 3D kính lỏng
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = currentTab == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (selected) {
                                    Brush.horizontalGradient(
                                        listOf(theme.primary.copy(alpha = 0.85f), theme.secondary.copy(alpha = 0.85f))
                                    )
                                } else {
                                    Brush.horizontalGradient(
                                        listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.05f))
                                    )
                                }
                            )
                            .border(
                                1.dp,
                                if (selected) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.22f),
                                RoundedCornerShape(16.dp)
                            )
                            .clickable { currentTab = tab }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            color = Color.White,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Nội dung từng tab
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                when (currentTab) {
                    MainTab.ASSISTANT -> {
                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Trò chuyện & Ra lệnh trực tiếp",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    Text(
                                        text = "Gõ văn bản để trợ lý đọc phản hồi bằng giọng nói, gọi điện, nhắn tin, mở YouTube hoặc kiểm tra viên nang camera trước.",
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 12.sp
                                    )
                                    OutlinedTextField(
                                        value = promptInput,
                                        onValueChange = { promptInput = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        placeholder = {
                                            Text(
                                                "Nhập lệnh hoặc câu hỏi (VD: mở nhạc trên YouTube, mấy giờ rồi)...",
                                                color = Color.White.copy(alpha = 0.5f),
                                                fontSize = 12.sp
                                            )
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White,
                                            focusedBorderColor = theme.glow,
                                            unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                                        )
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Liquid3DButton(
                                            text = "Gửi & Đọc",
                                            theme = theme,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                val msg = promptInput.trim()
                                                if (msg.isNotEmpty()) {
                                                    promptInput = ""
                                                    store.addHistory("CHAT", "Bạn (Văn bản)", msg)
                                                    val intent = Intent(context, VoiceAssistantService::class.java).apply {
                                                        action = VoiceAssistantService.ACTION_SPEAK_TEXT
                                                        putExtra(VoiceAssistantService.EXTRA_TEXT_TO_SPEAK, msg)
                                                    }
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                        context.startForegroundService(intent)
                                                    } else {
                                                        context.startService(intent)
                                                    }
                                                    ttsManager.speak("Đã tiếp nhận: $msg")
                                                }
                                            }
                                        )
                                        Liquid3DButton(
                                            text = "Test Viên Nang",
                                            theme = theme,
                                            onClick = {
                                                capsuleManager.showCapsuleAlert(
                                                    title = "Thời tiết (trước 1h)",
                                                    message = "Trời mát mẻ, theo dõi khả năng mưa nhẹ.",
                                                    theme = theme
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Âm lượng riêng của Trợ lý (Lưu bền vững)",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    Text(
                                        text = "Mức hiện tại: ${(state.assistantVolume * 100).toInt()}% • Tách biệt âm lượng Media, không mất khi đóng hẳn app.",
                                        color = Color.White.copy(alpha = 0.8f),
                                        fontSize = 12.sp
                                    )
                                    LiquidVolumeBar(
                                        value = state.assistantVolume,
                                        theme = theme,
                                        onValueChange = { newVol ->
                                            store.setAssistantVolume(newVol)
                                            ttsManager.speak("Âm lượng trợ lý ${(newVol * 100).toInt()} phần trăm.")
                                        }
                                    )
                                }
                            }
                        }

                        item {
                            PermissionAndRomGuideCard(
                                theme = theme,
                                hasPostNotif = hasPostNotif,
                                hasMicPermission = hasMicPermission,
                                hasNotifListener = hasNotifListener,
                                hasOverlayPermission = hasOverlayPermission,
                                hasBatteryIgnore = hasBatteryIgnore,
                                hasDndAccess = hasDndAccess,
                                onRequestRuntimeBatch = {
                                    val needed = buildList {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostNotif) {
                                            add(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        if (!hasMicPermission) add(Manifest.permission.RECORD_AUDIO)
                                        add(Manifest.permission.CALL_PHONE)
                                    }
                                    if (needed.isNotEmpty()) {
                                        multiRuntimePermissionLauncher.launch(needed.toTypedArray())
                                    } else {
                                        refreshPermissions()
                                    }
                                },
                                onOpenNotifListener = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                },
                                onOpenOverlay = {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                },
                                onOpenBattery = {
                                    try {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                Uri.parse("package:${context.packageName}")
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (_: Exception) {
                                        context.startActivity(
                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                onOpenDndAccess = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                },
                                onOpenAppDetails = {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            )
                        }
                    }

                    MainTab.NOTIFICATIONS -> {
                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Bộ lọc chuẩn hóa đọc tiếng Việt",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    FilterToggleRow(
                                        title = "Đọc số điện thoại tách nhịp từng chữ số",
                                        subtitle = "Ví dụ: 0795678923 -> không, bảy, chín, năm...",
                                        checked = state.readPhoneNumbers,
                                        theme = theme,
                                        onToggle = { store.setReadPhoneNumbers(!state.readPhoneNumbers) }
                                    )
                                    FilterToggleRow(
                                        title = "Đọc số tiền chuẩn mệnh giá (bỏ dấu chấm)",
                                        subtitle = "Ví dụ: 5.000.000đ -> năm triệu đồng",
                                        checked = state.readMoneyAmounts,
                                        theme = theme,
                                        onToggle = { store.setReadMoneyAmounts(!state.readMoneyAmounts) }
                                    )
                                    FilterToggleRow(
                                        title = "Đọc tách số mã OTP",
                                        subtitle = "Đọc rõ từng chữ số mã xác thực",
                                        checked = state.readOtpDigits,
                                        theme = theme,
                                        onToggle = { store.setReadOtpDigits(!state.readOtpDigits) }
                                    )
                                    FilterToggleRow(
                                        title = "Tóm tắt tin nhắn dài trước khi đọc",
                                        subtitle = "Rút gọn nội dung dài để nghe nhanh gọn",
                                        checked = state.summarizeLongMessages,
                                        theme = theme,
                                        onToggle = { store.setSummarizeLongMessages(!state.summarizeLongMessages) }
                                    )
                                    FilterToggleRow(
                                        title = "Đọc trong khung giờ Không làm phiền (DND)",
                                        subtitle = "Tích chọn = vẫn đọc xuyên DND; bỏ tích = im lặng theo DND",
                                        checked = state.readInDndHours,
                                        theme = theme,
                                        onToggle = { store.setReadInDndHours(!state.readInDndHours) }
                                    )
                                }
                            }
                        }

                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Lịch đọc thông báo 24 giờ (00h – 23h)",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        (0..23).forEach { hour ->
                                            val active = state.allowedHours.contains(hour)
                                            val label = String.format(Locale.US, "%02dh", hour)
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (active) theme.primary.copy(alpha = 0.78f)
                                                        else Color.White.copy(alpha = 0.10f)
                                                    )
                                                    .border(
                                                        1.dp,
                                                        if (active) Color.White.copy(alpha = 0.75f)
                                                        else Color.White.copy(alpha = 0.25f),
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { store.toggleHour(hour) }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    MainTab.HISTORY -> {
                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Lịch sử trò chuyện, lệnh & thông báo (${state.history.size})",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Liquid3DButton(
                                        text = "Xóa lịch sử",
                                        theme = theme,
                                        onClick = { store.clearHistory() }
                                    )
                                }
                            }
                        }

                        if (state.history.isEmpty()) {
                            item {
                                LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Chưa có mục lịch sử nào. Mọi tin nhắn, lệnh giọng nói và thông báo đã đọc sẽ lưu tại đây.",
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        } else {
                            items(state.history, key = { it.id }) { item ->
                                val timeStr = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
                                    .format(Date(item.timestamp))
                                LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "[${item.type}] ${item.title}",
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = timeStr,
                                                color = Color.White.copy(alpha = 0.65f),
                                                fontSize = 11.sp
                                            )
                                        }
                                        Text(
                                            text = item.body,
                                            color = Color.White.copy(alpha = 0.86f),
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    MainTab.SETTINGS -> {
                        // 1. Bảng màu giao diện 3D kính lỏng
                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Màu giao diện 3D Liquid Glass",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LiquidThemeColor.entries.forEach { colorOption ->
                                            val isSelected = colorOption == state.themeColor
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(
                                                        if (isSelected) colorOption.primary.copy(alpha = 0.45f)
                                                        else Color.White.copy(alpha = 0.10f)
                                                    )
                                                    .border(
                                                        1.5.dp,
                                                        if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                                                        RoundedCornerShape(16.dp)
                                                    )
                                                    .clickable { store.setThemeColor(colorOption) }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(colorOption.primary)
                                                )
                                                Text(
                                                    text = colorOption.label,
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Tùy chỉnh câu lệnh đánh thức tự do
                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Lệnh đánh thức tùy chỉnh",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    OutlinedTextField(
                                        value = wakePhraseInput,
                                        onValueChange = { wakePhraseInput = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        placeholder = {
                                            Text("Mặc định: ok trợ lý", color = Color.White.copy(alpha = 0.5f))
                                        },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White,
                                            focusedBorderColor = theme.glow,
                                            unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                                        )
                                    )
                                    Liquid3DButton(
                                        text = "Lưu lệnh đánh thức",
                                        theme = theme,
                                        onClick = {
                                            store.setWakePhrase(wakePhraseInput)
                                            wakePhraseInput = store.state.value.wakePhrase
                                            onEnsureServiceStarted()
                                            ttsManager.speak("Đã lưu lệnh đánh thức ${store.state.value.wakePhrase}")
                                        }
                                    )
                                }
                            }
                        }

                        // 3. Gói giọng đọc TTS & Nghe thử
                        item {
                            LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Gói giọng đọc TTS (Offline & Online)",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    Text(
                                        text = "Chọn các giọng trong gói mặc định và bấm Nghe thử để kiểm tra.",
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 12.sp
                                    )
                                    ttsManager.voicePresets.forEach { preset ->
                                        val isIncluded = state.selectedVoiceIds.contains(preset.id)
                                        val isCurrent = state.activeVoiceId == preset.id
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    if (isCurrent) theme.primary.copy(alpha = 0.25f)
                                                    else Color.White.copy(alpha = 0.06f)
                                                )
                                                .padding(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Liquid3DCheckBox(
                                                checked = isIncluded,
                                                theme = theme,
                                                onToggle = { store.toggleVoiceInDefaultPackage(preset.id) }
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { store.setActiveVoiceId(preset.id) }
                                            ) {
                                                Text(
                                                    text = preset.label + if (isCurrent) " • Đang dùng" else "",
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                            Liquid3DButton(
                                                text = "Nghe thử",
                                                theme = theme,
                                                onClick = {
                                                    store.setActiveVoiceId(preset.id)
                                                    ttsManager.previewVoice(preset.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Quản lý Google API Key + Hạt sáng nhịp thở + Vệt quét kính lỏng + Kiểm tra nhanh
                        item {
                            ApiKeyManagementCard(
                                theme = theme,
                                apiKeyInput = apiKeyInput,
                                onApiKeyInputChange = { apiKeyInput = it },
                                isActive = state.apiKeyActive,
                                isError = state.apiKeyError,
                                isChecking = isCheckingApi,
                                statusMessage = state.apiKeyStatusMessage,
                                onTestAndSave = {
                                    coroutineScope.launch {
                                        apiKeyManager.verifyAndSaveApiKey(apiKeyInput, isRuntimeCheck = false)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiKeyManagementCard(
    theme: LiquidThemeColor,
    apiKeyInput: String,
    onApiKeyInputChange: (String) -> Unit,
    isActive: Boolean,
    isError: Boolean,
    isChecking: Boolean,
    statusMessage: String,
    onTestAndSave: () -> Unit
) {
    val shimmerTransition = rememberInfiniteTransition(label = "api_shimmer")
    val shimmerOffset by shimmerTransition.animateFloat(
        initialValue = 0.15f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_pos"
    )

    LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Hạt sáng nhịp thở
                LiquidPulseDot(
                    active = isActive,
                    isError = isError,
                    theme = theme
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Google API Key",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (isChecking) "Đang kiểm tra kết nối..." else statusMessage,
                        color = when {
                            isError -> Color(0xFFFCA5A5)
                            isActive -> Color(0xFF67E8F9)
                            else -> Color.White.copy(alpha = 0.75f)
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Vệt quét kính lỏng hiển thị trạng thái kết nối
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                if (isActive && !isError) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.38f)
                            .height(6.dp)
                            .padding(start = (shimmerOffset * 120f).dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.9f),
                                        theme.glow
                                    )
                                )
                            )
                    )
                } else if (isError) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(1f)
                            .height(6.dp)
                            .background(Color(0xFFEF4444).copy(alpha = 0.7f))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = onApiKeyInputChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = {
                        Text("Dán mã AIza...", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = theme.glow,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                    )
                )
                Liquid3DButton(
                    text = if (isChecking) "Đang test" else "Kiểm tra",
                    theme = theme,
                    onClick = onTestAndSave
                )
            }
        }
    }
}

@Composable
private fun FilterToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    theme: LiquidThemeColor,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 11.sp
            )
        }
        Liquid3DCheckBox(checked = checked, theme = theme, onToggle = onToggle)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermissionAndRomGuideCard(
    theme: LiquidThemeColor,
    hasPostNotif: Boolean,
    hasMicPermission: Boolean,
    hasNotifListener: Boolean,
    hasOverlayPermission: Boolean,
    hasBatteryIgnore: Boolean,
    hasDndAccess: Boolean,
    onRequestRuntimeBatch: () -> Unit,
    onOpenNotifListener: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenDndAccess: () -> Unit,
    onOpenAppDetails: () -> Unit
) {
    LiquidGlassCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Quyền hệ thống, Quyền đặc biệt & ROM nội địa",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Text(
                text = "• Thông báo: ${if (hasPostNotif) "Đã cấp" else "Chưa cấp"}  |  Micro: ${if (hasMicPermission) "Đã cấp" else "Chưa cấp"}\n" +
                    "• Đọc thông báo: ${if (hasNotifListener) "Đã bật" else "Chưa bật"}  |  Cửa sổ nổi: ${if (hasOverlayPermission) "Đã bật" else "Chưa bật"}\n" +
                    "• Tắt tối ưu pin: ${if (hasBatteryIgnore) "Đã bật" else "Chưa bật"}  |  Đọc DND: ${if (hasDndAccess) "Đã cấp" else "Chưa cấp"}",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp
            )
            Text(
                text = "Mẹo ROM nội địa (MagicOS, HyperOS, OriginOS, ColorOS): bật Tự khởi chạy, Chạy nền, khóa ổ khóa đa nhiệm và nếu Android báo Cài đặt bị hạn chế thì bấm dấu 3 chấm ở trang thông tin ứng dụng để Cho phép cài đặt hạn chế.",
                color = Color.White.copy(alpha = 0.74f),
                fontSize = 11.5.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Liquid3DButton(text = "Cấp quyền Thông báo & Micro", theme = theme, onClick = onRequestRuntimeBatch)
                Liquid3DButton(text = "Quyền Đọc thông báo", theme = theme, onClick = onOpenNotifListener)
                Liquid3DButton(text = "Cửa sổ nổi (Đặc biệt)", theme = theme, onClick = onOpenOverlay)
                Liquid3DButton(text = "Tắt tối ưu pin", theme = theme, onClick = onOpenBattery)
                Liquid3DButton(text = "Quyền DND", theme = theme, onClick = onOpenDndAccess)
                Liquid3DButton(text = "Chi tiết app / ROM", theme = theme, onClick = onOpenAppDetails)
            }
        }
    }
}

private fun checkPostNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun checkMicPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
}

private fun checkNotificationListenerEnabled(context: Context): Boolean {
    val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ).orEmpty()
    val component = ComponentName(context, NotificationReaderService::class.java).flattenToString()
    val flatShort = ComponentName(context, NotificationReaderService::class.java).flattenToShortString()
    return enabledListeners.contains(component) || enabledListeners.contains(flatShort)
}

private fun checkOverlayPermission(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
}

private fun checkIgnoringBatteryOptimizations(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun checkNotificationPolicyAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
    return nm.isNotificationPolicyAccessGranted
}
