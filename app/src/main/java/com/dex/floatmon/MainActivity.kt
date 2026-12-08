package com.dex.floatmon

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "FloatMon\nCPU • Temp • RAM overlay"
            textSize = 20f
            gravity = Gravity.CENTER
        })
        root.addView(Button(this).apply {
            text = "Start overlay"
            setOnClickListener { start() }
        })
        root.addView(Button(this).apply {
            text = "Stop overlay"
            setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)) }
        })

        addSlider(root, "Background opacity", Prefs.BG_ALPHA, 0, Prefs.bgAlpha(this))
        addSlider(root, "Widget opacity", Prefs.WIDGET_ALPHA, 20, Prefs.widgetAlpha(this))

        root.addView(Button(this).apply {
            text = "Clean RAM"
            setOnClickListener { cleanRam() }
        })
        root.addView(Button(this).apply {
            text = "Usage log"
            setOnClickListener { startActivity(Intent(this@MainActivity, LogActivity::class.java)) }
        })
        root.addView(TextView(this).apply {
            text = "Tip: long-press the floating widget to clean RAM.\nUsage is tracked while the overlay is running."
            gravity = Gravity.CENTER
        })
        setContentView(root)
    }

    private fun addSlider(root: LinearLayout, title: String, key: String, min: Int, value: Int) {
        val label = TextView(this).apply { text = "$title: $value%"; setPadding(0, 32, 0, 0) }
        root.addView(label)
        root.addView(SeekBar(this).apply {
            max = 100 - min
            progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    val v = p + min
                    label.text = "$title: $v%"
                    Prefs.get(this@MainActivity).edit().putInt(key, v).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        })
    }

    private fun cleanRam() {
        Toast.makeText(this, "Cleaning…", Toast.LENGTH_SHORT).show()
        Thread {
            val freed = RamCleaner.clean(this)
            runOnUiThread { Toast.makeText(this, "Freed ~$freed MB", Toast.LENGTH_SHORT).show() }
        }.start()
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        startForegroundService(Intent(this, OverlayService::class.java))
    }
}
