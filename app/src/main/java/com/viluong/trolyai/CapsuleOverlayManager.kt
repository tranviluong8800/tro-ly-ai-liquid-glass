package com.viluong.trolyai

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class CapsuleOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentView: TextView? = null
    private var dismissRunnable: Runnable? = null

    fun canDrawCapsule(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }

    fun showCapsuleAlert(
        title: String,
        message: String,
        theme: LiquidThemeColor,
        durationMs: Long = 5_500L
    ) {
        if (!canDrawCapsule()) return

        mainHandler.post {
            hideCapsuleAlert()

            val capsuleView = TextView(context).apply {
                text = "$title • $message"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                maxLines = 2
                setPadding(36, 16, 36, 16)
                gravity = Gravity.CENTER

                val shape = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    colors = intArrayOf(
                        Color.argb(215, 20, 24, 38),
                        Color.argb(195, theme.primary.red.times(255).toInt(), theme.primary.green.times(255).toInt(), theme.primary.blue.times(255).toInt())
                    )
                    setStroke(3, Color.argb(175, 255, 255, 255))
                }
                background = shape
                elevation = 14f
            }

            val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            var extraFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                extraFlags = extraFlags or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                extraFlags,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 26
            }

            try {
                windowManager.addView(capsuleView, params)
                currentView = capsuleView

                val runnable = Runnable { hideCapsuleAlert() }
                dismissRunnable = runnable
                mainHandler.postDelayed(runnable, durationMs)
            } catch (_: Exception) {
                currentView = null
            }
        }
    }

    fun hideCapsuleAlert() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        currentView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        currentView = null
    }
}
