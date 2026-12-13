package com.trackmyfocus.data

import android.content.Context
import androidx.room.withTransaction
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class UsageRepository(context: Context, private val db: FocusDatabase = FocusDatabase.get(context)) {
    private val app = context.applicationContext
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
    companion object { private val migrationLock = Mutex() }
    suspend fun importLegacy() = migrationLock.withLock { withContext(Dispatchers.IO) {
        val prefs = app.getSharedPreferences("focus", Context.MODE_PRIVATE)
        val pkg = prefs.getString("limited", null) ?: return@withContext
        val minutes = prefs.getInt("minutes", 1).coerceIn(1,1440)
        db.limits().importLegacy(AppLimit(pkg, minutes))
        check(prefs.edit().remove("limited").remove("minutes").commit())
    } }
}
