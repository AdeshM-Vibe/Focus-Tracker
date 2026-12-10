package com.trackmyfocus

import android.content.Context

internal class AppNames(private val context: Context) {
    private val cache = mutableMapOf<String, String>()
    fun label(pkg: String): String = cache.getOrPut(pkg) {
        if (pkg == context.packageName) "Track My Focus"
        else if (pkg == "com.mi.android.globallauncher") "System Launcher"
        else runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }
}
