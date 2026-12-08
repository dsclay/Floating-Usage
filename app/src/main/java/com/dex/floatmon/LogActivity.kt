package com.dex.floatmon

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Shows past battery sessions: unplug → plug in, total time, screen-on time, battery drop. */
class LogActivity : Activity() {

    private lateinit var body: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        body = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextIsSelectable(true)
        }
        val clear = Button(this).apply {
            text = "Clear log"
            setOnClickListener {
                AlertDialog.Builder(this@LogActivity)
                    .setMessage("Delete all usage log entries?")
                    .setPositiveButton("Delete") { _, _ -> UsageTracker.clearLog(this@LogActivity); render() }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(this@LogActivity).apply { text = "Usage log"; textSize = 20f })
            addView(clear)
            addView(body)
        }
        setContentView(ScrollView(this).apply { addView(col) })
        render()
    }

    private fun render() {
        val entries = UsageTracker.readLog(this)
        if (entries.isEmpty()) {
            body.text = "\nNo sessions yet.\nA session is logged when you plug the charger back in."
            return
        }
        val df = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
        val avgSot = entries.map { it.sot }.average().toLong()
        val sb = StringBuilder()
        sb.append("\nSessions: ${entries.size}   Avg SOT: ${UsageTracker.fmt(avgSot)}\n\n")
        for (e in entries) {
            val drop = if (e.startPct >= 0) e.startPct - e.endPct else 0
            val perHour = if (e.sot > 60_000) drop * 3_600_000.0 / e.sot else 0.0
            sb.append("${df.format(Date(e.start))} → ${df.format(Date(e.end))}\n")
            sb.append("  Unplugged ${UsageTracker.fmt(e.total)}   SOT ${UsageTracker.fmt(e.sot)}\n")
            sb.append("  Battery ${e.startPct}% → ${e.endPct}%  (-$drop%")
            if (perHour > 0) sb.append(", %.1f%%/h SOT".format(perHour))
            sb.append(")\n\n")
        }
        body.text = sb
    }
}
