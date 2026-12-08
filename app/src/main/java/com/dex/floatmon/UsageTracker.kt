package com.dex.floatmon

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Tracks one "battery session": from unplugging the charger until plugging it back in.
 * Records total time and screen-on time (SOT), then appends the session to a log file.
 */
class UsageTracker(private val ctx: Context) {

    private val prefs = ctx.getSharedPreferences("usage", Context.MODE_PRIVATE)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_DISCONNECTED -> startSession()
                Intent.ACTION_POWER_CONNECTED -> endSession()
                Intent.ACTION_SCREEN_ON -> screenOn()
                Intent.ACTION_SCREEN_OFF -> screenOff()
            }
        }
    }

    fun start() {
        // Recover state in case events were missed while the service was not running
        val unplugAt = prefs.getLong(K_UNPLUG, 0)
        if (isCharging()) {
            if (unplugAt > 0) endSession()
        } else if (unplugAt == 0L) {
            startSession()
        } else if (isInteractive() && prefs.getLong(K_SCREEN_SINCE, 0) == 0L) {
            screenOn()
        }

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(ctx, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {}
    }

    /** Null while charging. Otherwise (time since unplug, screen-on time) in ms. */
    fun current(): Pair<Long, Long>? {
        val unplugAt = prefs.getLong(K_UNPLUG, 0)
        if (unplugAt == 0L) return null
        val now = System.currentTimeMillis()
        val since = prefs.getLong(K_SCREEN_SINCE, 0)
        val sot = prefs.getLong(K_SOT, 0) + if (since > 0) now - since else 0
        return (now - unplugAt) to sot
    }

    private fun startSession() {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putLong(K_UNPLUG, now)
            .putLong(K_SOT, 0)
            .putLong(K_SCREEN_SINCE, if (isInteractive()) now else 0)
            .putInt(K_START_PCT, batteryPct())
            .apply()
    }

    private fun endSession() {
        val unplugAt = prefs.getLong(K_UNPLUG, 0)
        if (unplugAt == 0L) return
        val (total, sot) = current() ?: return
        val line = listOf(
            unplugAt, unplugAt + total, total, sot,
            prefs.getInt(K_START_PCT, -1), batteryPct()
        ).joinToString(",")
        appendLog(ctx, line)
        prefs.edit().putLong(K_UNPLUG, 0).putLong(K_SOT, 0).putLong(K_SCREEN_SINCE, 0).apply()
    }

    private fun screenOn() {
        if (prefs.getLong(K_UNPLUG, 0) == 0L) return
        if (prefs.getLong(K_SCREEN_SINCE, 0) == 0L)
            prefs.edit().putLong(K_SCREEN_SINCE, System.currentTimeMillis()).apply()
    }

    private fun screenOff() {
        val since = prefs.getLong(K_SCREEN_SINCE, 0)
        if (since == 0L) return
        val sot = prefs.getLong(K_SOT, 0) + (System.currentTimeMillis() - since)
        prefs.edit().putLong(K_SOT, sot).putLong(K_SCREEN_SINCE, 0).apply()
    }

    private fun isCharging(): Boolean {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    private fun isInteractive() =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    private fun batteryPct() =
        (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    companion object {
        private const val K_UNPLUG = "unplug_at"
        private const val K_SOT = "sot_ms"
        private const val K_SCREEN_SINCE = "screen_on_since"
        private const val K_START_PCT = "start_pct"
        private const val LOG_FILE = "usage_log.csv"
        private const val MAX_ENTRIES = 300

        data class Entry(
            val start: Long, val end: Long, val total: Long,
            val sot: Long, val startPct: Int, val endPct: Int
        )

        @Synchronized
        fun appendLog(ctx: Context, line: String) {
            val f = File(ctx.filesDir, LOG_FILE)
            val lines = (if (f.exists()) f.readLines() else emptyList()) + line
            f.writeText(lines.takeLast(MAX_ENTRIES).joinToString("\n") + "\n")
        }

        fun readLog(ctx: Context): List<Entry> {
            val f = File(ctx.filesDir, LOG_FILE)
            if (!f.exists()) return emptyList()
            return f.readLines().mapNotNull { l ->
                val p = l.split(",")
                if (p.size < 6) null else try {
                    Entry(p[0].toLong(), p[1].toLong(), p[2].toLong(), p[3].toLong(), p[4].toInt(), p[5].toInt())
                } catch (_: Exception) { null }
            }.reversed()
        }

        fun clearLog(ctx: Context) { File(ctx.filesDir, LOG_FILE).delete() }

        fun fmt(ms: Long): String {
            val m = ms / 60_000
            return if (m >= 60) "%dh%02dm".format(m / 60, m % 60) else "${m}m"
        }
    }
}
