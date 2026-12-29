package com.anyshot.app.ui.screens

import android.content.Context
import java.util.concurrent.TimeUnit

internal class SupportPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("project_support", Context.MODE_PRIVATE)

    fun recordLaunch(now: Long = System.currentTimeMillis()): Boolean {
        if (prefs.getBoolean("disabled", false)) return false
        val launches = prefs.getInt("launches", 0) + 1
        val lastShown = prefs.getLong("last_shown", 0L)
        val due = launches >= 5 && (lastShown == 0L || now - lastShown >= TimeUnit.DAYS.toMillis(30))
        prefs.edit().apply {
            putInt("launches", launches.coerceAtMost(5))
            if (due) putLong("last_shown", now)
        }.apply()
        return due
    }

    fun disable() {
        prefs.edit().putBoolean("disabled", true).apply()
    }
}
