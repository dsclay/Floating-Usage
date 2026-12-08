package com.dex.floatmon

import android.content.Context

object Prefs {
    const val FILE = "floatmon"
    const val BG_ALPHA = "bg_alpha"        // 0..100, background box opacity
    const val WIDGET_ALPHA = "widget_alpha" // 20..100, whole widget opacity (text + box)

    fun get(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun bgAlpha(ctx: Context) = get(ctx).getInt(BG_ALPHA, 65)
    fun widgetAlpha(ctx: Context) = get(ctx).getInt(WIDGET_ALPHA, 100)
}
