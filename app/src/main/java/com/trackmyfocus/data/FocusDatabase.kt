package com.trackmyfocus.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "daily_app_usage", primaryKeys = ["usage_date", "package_name"])
data class DailyUsage(
    @ColumnInfo(name = "usage_date") val date: String,
    @ColumnInfo(name = "package_name") val pkg: String,
    @ColumnInfo(name = "app_label") val label: String,
    @ColumnInfo(name = "duration_ms") val duration: Long,
    @ColumnInfo(name = "updated_at_ms") val updated: Long
)

@Entity(tableName = "app_limits")
data class AppLimit(
    @PrimaryKey @ColumnInfo(name = "package_name") val pkg: String,
    val minutes: Int,
    val enabled: Boolean = true
)

@Dao
interface UsageDao {
    @Query("SELECT * FROM daily_app_usage WHERE usage_date = :date ORDER BY duration_ms DESC")
    fun observe(date: String): Flow<List<DailyUsage>>
    @Query("SELECT * FROM daily_app_usage WHERE usage_date = :date")
    suspend fun read(date: String): List<DailyUsage>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: DailyUsage): Long
    @Query("UPDATE daily_app_usage SET duration_ms = duration_ms + :delta, app_label = :label, updated_at_ms = :updated WHERE usage_date = :date AND package_name = :pkg")
    suspend fun increment(date: String, pkg: String, delta: Long, label: String, updated: Long)
    @Query("DELETE FROM daily_app_usage WHERE usage_date < :cutoff")
    suspend fun prune(cutoff: String)
}

@Dao
interface LimitDao {
    @Query("SELECT * FROM app_limits ORDER BY package_name")
    fun observe(): Flow<List<AppLimit>>
    @Query("SELECT * FROM app_limits")
    suspend fun read(): List<AppLimit>
    @Upsert suspend fun save(limit: AppLimit)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun importLegacy(limit: AppLimit)
    @Query("DELETE FROM app_limits WHERE package_name = :pkg")
    suspend fun remove(pkg: String)
}

@Database(entities = [DailyUsage::class, AppLimit::class], version = 1, exportSchema = true)
abstract class FocusDatabase : RoomDatabase() {
    abstract fun usage(): UsageDao
    abstract fun limits(): LimitDao
    companion object {
        @Volatile private var instance: FocusDatabase? = null
        fun get(context: Context): FocusDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, FocusDatabase::class.java, "focus.db").build().also { instance = it }
        }
    }
}
