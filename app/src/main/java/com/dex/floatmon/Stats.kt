package com.dex.floatmon

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File

/** Reads CPU, temperature and RAM. Works without root, with fallbacks. */
class Stats(private val ctx: Context) {

    private var prevIdle = 0L
    private var prevTotal = 0L
    private val cpuCount = Runtime.getRuntime().availableProcessors()

    /** CPU usage %. /proc/stat is blocked for apps on Android 8+, so fall back to frequency load. */
    fun cpuPercent(): Int = procStatUsage() ?: freqUsage()

    private fun procStatUsage(): Int? = try {
        val p = File("/proc/stat").bufferedReader().use { it.readLine() }
            .trim().split(Regex("\\s+")).drop(1).map { it.toLong() }
        val idle = p[3] + p.getOrElse(4) { 0 }
        val total = p.sum()
        val dIdle = idle - prevIdle
        val dTotal = total - prevTotal
        prevIdle = idle; prevTotal = total
        if (dTotal <= 0) null else (100 * (dTotal - dIdle) / dTotal).toInt()
    } catch (_: Exception) { null }

    /** Average of (current freq / max freq) across all cores. */
    private fun freqUsage(): Int {
        var sum = 0.0
        var n = 0
        for (i in 0 until cpuCount) {
            val base = "/sys/devices/system/cpu/cpu$i/cpufreq"
            val cur = readLong("$base/scaling_cur_freq") ?: continue
            val max = readLong("$base/cpuinfo_max_freq") ?: readLong("$base/scaling_max_freq") ?: continue
            val min = readLong("$base/cpuinfo_min_freq") ?: 0
            if (max > min) { sum += (cur - min).toDouble() / (max - min); n++ }
        }
        return if (n == 0) 0 else (sum / n * 100).toInt().coerceIn(0, 100)
    }

    /** CPU temp in °C from thermal zones; falls back to battery temp. Returns value + label. */
    fun temperature(): Pair<Float, String> {
        cpuThermal()?.let { return it to "CPU" }
        return batteryTemp() to "BAT"
    }

    private fun cpuThermal(): Float? {
        val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }
            ?: return null
        var best: Float? = null
        for (z in zones) {
            val type = readText("${z.path}/type")?.lowercase() ?: continue
            if (!(type.contains("cpu") || type.contains("tsens") || type.contains("soc") ||
                        type.contains("big") || type.contains("little") || type.contains("mtktscpu"))) continue
            val raw = readLong("${z.path}/temp") ?: continue
            val c = if (raw > 1000) raw / 1000f else raw.toFloat()
            if (c in 1f..130f && (best == null || c > best)) best = c
        }
        return best
    }

    private fun batteryTemp(): Float {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    }

    /** Returns used %, used MB, total MB. */
    fun ram(): Triple<Int, Long, Long> {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val usedMb = (mi.totalMem - mi.availMem) / 1_048_576
        val totalMb = mi.totalMem / 1_048_576
        return Triple((usedMb * 100 / totalMb).toInt(), usedMb, totalMb)
    }

    private fun readText(path: String): String? =
        try { File(path).readText().trim() } catch (_: Exception) { null }

    private fun readLong(path: String): Long? = readText(path)?.toLongOrNull()
}
