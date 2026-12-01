package com.viluong.trolyai

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
class AssistantQuickTileService : TileService() {

    private lateinit var store: AppPreferencesStore

    override fun onCreate() {
        super.onCreate()
        store = AppPreferencesStore(applicationContext)
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val nextEnabled = !store.state.value.assistantEnabled
        store.setAssistantEnabled(nextEnabled)

        val serviceIntent = Intent(applicationContext, VoiceAssistantService::class.java).apply {
            action = if (nextEnabled) {
                VoiceAssistantService.ACTION_START_LISTENING
            } else {
                VoiceAssistantService.ACTION_STOP_ASSISTANT
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                applicationContext.startForegroundService(serviceIntent)
            } else {
                applicationContext.startService(serviceIntent)
            }
        } catch (_: Exception) {
        }

        syncTileVisual()
    }

    private fun syncTileVisual() {
        val tile = qsTile ?: return
        val enabled = store.state.value.assistantEnabled
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Trợ Lý AI"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) "Đang bật" else "Đã tắt"
        }
        tile.updateTile()
    }
}
