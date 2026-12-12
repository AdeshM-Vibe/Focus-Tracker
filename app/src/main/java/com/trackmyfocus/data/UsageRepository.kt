package com.trackmyfocus.data

import android.content.Context
import androidx.room.withTransaction
import java.time.LocalDate

class UsageRepository(context: Context) {
    private val app = context.applicationContext
    private val db = FocusDatabase.get(app)
    fun observe(date: String) = db.usage().observe(date)
    suspend fun read(date: String) = db.usage().read(date)
    fun observeLimits() = db.limits().observe()
    suspend fun limits() = db.limits().read()
    suspend fun saveLimit(limit: AppLimit) {
        require(limit.minutes in 1..1440)
        db.limits().save(limit)
    }
    suspend fun removeLimit(pkg: String) = db.limits().remove(pkg)
    suspend fun checkpoint(rows: List<DailyUsage>) = db.withTransaction {
        for (row in rows) {
            require(row.duration >= 0)
            if (row.duration > 0 && db.usage().insert(row) == -1L)
                db.usage().increment(row.date, row.pkg, row.duration, row.label, row.updated)
        }
    }
    suspend fun prune(today: LocalDate = LocalDate.now()) = db.usage().prune(today.minusDays(89).toString())
    suspend fun importLegacy() {
        val prefs = app.getSharedPreferences("focus", Context.MODE_PRIVATE)
        val pkg = prefs.getString("limited", null) ?: return
        val minutes = prefs.getInt("minutes", 1).coerceIn(1,1440)
        db.limits().importLegacy(AppLimit(pkg, minutes))
        prefs.edit().remove("limited").remove("minutes").commit()
    }
}
