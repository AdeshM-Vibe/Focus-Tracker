package com.trackmyfocus

import android.os.Build
import android.graphics.Color
import android.view.View
import android.view.Window
import android.view.WindowInsetsController

@Suppress("DEPRECATION")
fun configureSystemBars(window: Window, view: View) {
    view.setBackgroundColor(Color.WHITE)
    window.statusBarColor = Color.WHITE
    window.navigationBarColor = Color.WHITE
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = true
    if (Build.VERSION.SDK_INT >= 30) {
        val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(flags, flags)
    } else {
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }
}

fun usageText(rows: List<Pair<String,Long>>): String {
    fun duration(ms: Long): String = "${ms/3600000}h ${ms/60000%60}m ${ms/1000%60}s"
    return "Total observed usage: " + duration(rows.sumOf { it.second }) + "\n" +
        if (rows.isEmpty()) "No recorded usage" else rows.sortedByDescending { it.second }.joinToString("\n") { it.first + ": " + duration(it.second) }
}
