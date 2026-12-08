package com.dex.floatmon

import android.app.ActivityManager
import android.content.Context
import android.content.Intent

/** Kills background (cached) processes of launchable apps. Foreground/visible apps are not touched. */
object RamCleaner {

    /** Returns MB freed (approx). */
    fun clean(ctx: Context): Long {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val before = availMb(am)

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pkgs = ctx.packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }
            .toSet() - ctx.packageName

        for (p in pkgs) {
            try { am.killBackgroundProcesses(p) } catch (_: Exception) {}
        }
        System.gc()

        Thread.sleep(800) // let the system reclaim memory
        return (availMb(am) - before).coerceAtLeast(0)
    }

    private fun availMb(am: ActivityManager): Long =
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem / 1_048_576
}
