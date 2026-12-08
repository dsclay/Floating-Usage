package com.dex.floatmon

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.widget.Toast
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var root: LinearLayout
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var cpuTv: TextView
    private lateinit var tempTv: TextView
    private lateinit var ramTv: TextView
    private lateinit var useTv: TextView
    private lateinit var stats: Stats
    private lateinit var usage: UsageTracker
    private val handler = Handler(Looper.getMainLooper())
    private var compact = false
    private lateinit var bg: GradientDrawable

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> applyAlpha() }

    private fun applyAlpha() {
        bg.setColor(Color.argb(Prefs.bgAlpha(this) * 255 / 100, 0, 0, 0))
        root.alpha = Prefs.widgetAlpha(this) / 100f
    }

    private fun cleanRam() {
        Toast.makeText(this, "Cleaning RAM…", Toast.LENGTH_SHORT).show()
        Thread {
            val freed = RamCleaner.clean(this)
            handler.post {
                Toast.makeText(this, "Freed ~$freed MB", Toast.LENGTH_SHORT).show()
                update()
            }
        }.start()
    }

    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        stats = Stats(this)
        usage = UsageTracker(this).also { it.start() }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        buildView()
        applyAlpha()
        Prefs.get(this).registerOnSharedPreferenceChangeListener(prefListener)
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        usage.stop()
        Prefs.get(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        if (::root.isInitialized) wm.removeView(root)
        super.onDestroy()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun label(): TextView = TextView(this).apply {
        setTextColor(Color.WHITE)
        textSize = 12f
        typeface = android.graphics.Typeface.MONOSPACE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildView() {
        cpuTv = label(); tempTv = label(); ramTv = label(); useTv = label()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            bg = GradientDrawable().apply { cornerRadius = dp(10).toFloat() }
            background = bg
            addView(cpuTv); addView(tempTv); addView(ramTv); addView(useTv)
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12); y = dp(120)
        }

        // Drag to move, tap to toggle compact/full view, long-press to clean RAM
        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f
        var moved = false; var longPressed = false
        val longPress = Runnable {
            longPressed = true
            root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            cleanRam()
        }
        root.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchX = e.rawX; touchY = e.rawY
                    moved = false; longPressed = false
                    handler.postDelayed(longPress, 600)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - touchX) > 10 || abs(e.rawY - touchY) > 10) {
                        moved = true
                        handler.removeCallbacks(longPress)
                    }
                    params.x = startX + (e.rawX - touchX).toInt()
                    params.y = startY + (e.rawY - touchY).toInt()
                    wm.updateViewLayout(root, params)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (!moved && !longPressed && e.action == MotionEvent.ACTION_UP) {
                        compact = !compact
                        update()
                    }
                }
            }
            true
        }
        wm.addView(root, params)
    }

    private fun color(pct: Int) = when {
        pct >= 85 -> Color.rgb(255, 90, 90)
        pct >= 60 -> Color.rgb(255, 200, 80)
        else -> Color.rgb(120, 230, 140)
    }

    private fun update() {
        val cpu = stats.cpuPercent()
        val (temp, src) = stats.temperature()
        val (ramPct, used, total) = stats.ram()

        cpuTv.text = "CPU  %3d%%".format(cpu)
        cpuTv.setTextColor(color(cpu))

        tempTv.text = if (compact) "%.0f°C".format(temp) else "%s  %.1f°C".format(src, temp)
        tempTv.setTextColor(color(((temp - 25) * 2).toInt().coerceIn(0, 100)))

        ramTv.text = if (compact) "RAM  %3d%%".format(ramPct)
        else "RAM  %3d%%  %.1f/%.1fG".format(ramPct, used / 1024f, total / 1024f)
        ramTv.setTextColor(color(ramPct))

        val u = usage.current()
        if (u == null) {
            useTv.text = "CHARGING"
            useTv.setTextColor(Color.rgb(120, 200, 255))
        } else {
            val (total, sot) = u
            useTv.text = if (compact) "SOT  ${UsageTracker.fmt(sot)}"
            else "SOT  ${UsageTracker.fmt(sot)} / ${UsageTracker.fmt(total)}"
            useTv.setTextColor(Color.rgb(200, 200, 255))
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Overlay", NotificationManager.IMPORTANCE_MIN)
        )
        val stopPi = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("FloatMon running")
            .setContentText("Tap to stop")
            .setContentIntent(stopPi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    companion object {
        private const val CHANNEL = "floatmon"
        const val ACTION_STOP = "com.dex.floatmon.STOP"
    }
}
