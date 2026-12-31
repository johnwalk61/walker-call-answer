package com.walker.callanswer.capture

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.walker.callanswer.R

/**
 * The floating REC button shown during a call that passed Call Valet's
 * screening and is being talked on normally. Tapping it asks the monitor
 * service to start recording the live call (the same on-demand start the
 * ask-first prompt uses, minus the prompt). The monitor starts/stops this
 * service as call state changes; it never stays up between calls.
 */
class FloatRecordService : Service() {

    private var windowManager: WindowManager? = null
    private var button: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (button == null) {
            val wm = getSystemService(WindowManager::class.java)
            windowManager = wm
            val view = TextView(this).apply {
                text = "● REC"
                setTextColor(Color.WHITE)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(50).toFloat()
                    setColor(0xCCB3261E.toInt())
                }
                setOnClickListener {
                    // Hand over to the monitor (which owns call state), then get out of the way.
                    runCatching {
                        startService(
                            Intent(this@FloatRecordService, CallMonitorService::class.java)
                                .setAction(CallMonitorService.ACTION_FLOAT_RECORD),
                        )
                    }
                    stopSelf()
                }
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(140)
            }
            runCatching { wm?.addView(view, params) }
                .onSuccess { button = view }
                .onFailure { stopSelf() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        button?.let { view -> runCatching { windowManager?.removeView(view) } }
        button = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
