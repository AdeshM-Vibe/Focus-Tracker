package com.trackmyfocus.data

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class UsageRepositoryTest {
    private lateinit var context: Context
    private lateinit var db: FocusDatabase
    private lateinit var repo: UsageRepository
    private val day = "2026-12-13"
    private fun row(pkg: String, ms: Long, date: String = day) = DailyUsage(date,pkg,pkg,ms,1L)
    @Before fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context,FocusDatabase::class.java).build()
        repo = UsageRepository(context,db)
    }
    @After fun close() { db.close() }
    @Test fun cumulativeAndIndependentDates() = runBlocking {
        repo.checkpoint(listOf(row("a",5000),row("b",2000)))
        repo.checkpoint(listOf(row("a",7000),row("a",3000,"2026-12-12")))
        assertEquals(mapOf("a" to 12000L,"b" to 2000L),repo.read(day).associate { it.pkg to it.duration })
        assertEquals(3000L,repo.read("2026-12-12").single().duration)
    }
    @Test fun rollbackAndRetry() = runBlocking {
        repo.checkpoint(listOf(row("a",1000)))
        try { repo.checkpoint(listOf(row("a",5000),row("b",-1))); fail("Expected rollback") } catch (_: IllegalArgumentException) {}
        assertEquals(1000L,repo.read(day).single().duration)
        repo.checkpoint(listOf(row("a",5000),row("b",2000)))
        assertEquals(8000L,repo.read(day).sumOf { it.duration })
    }
    @Test fun independentLimitsAndUsageRetention() = runBlocking {
        repo.checkpoint(listOf(row("a",5000)))
        repo.saveLimit(AppLimit("a",1))
        repo.saveLimit(AppLimit("b",2))
        repo.saveLimit(AppLimit("a",3,false))
        assertEquals(mapOf("a" to AppLimit("a",3,false),"b" to AppLimit("b",2)),repo.limits().associateBy { it.pkg })
        repo.removeLimit("a")
        assertEquals(listOf(AppLimit("b",2)),repo.limits())
        assertEquals(5000L,repo.read(day).single().duration)
    }
    @Test fun retentionBoundary() = runBlocking {
        val today = LocalDate.parse(day)
        repo.checkpoint(listOf(row("a",1,today.minusDays(90).toString()),row("a",2,today.minusDays(89).toString()),row("a",3)))
        repo.prune(today)
        assertTrue(repo.read(today.minusDays(90).toString()).isEmpty())
        assertEquals(2L,repo.read(today.minusDays(89).toString()).single().duration)
        assertEquals(3L,repo.read(day).single().duration)
    }
    @Test fun observationUpdates() = runBlocking {
        val result = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10000) { repo.observe(day).first { it.isNotEmpty() } } }
        repo.checkpoint(listOf(row("a",4000)))
        assertEquals(4000L,result.await().single().duration)
    }
    @Test fun survivesDatabaseReopen() = runBlocking {
        val name = "integration-" + UUID.randomUUID() + ".db"
        try {
            val first = Room.databaseBuilder(context,FocusDatabase::class.java,name).build()
            try {
                val store = UsageRepository(context,first)
                store.checkpoint(listOf(row("a",6000)))
                store.saveLimit(AppLimit("a",2))
            } finally { first.close() }
            val second = Room.databaseBuilder(context,FocusDatabase::class.java,name).build()
            try {
                val store = UsageRepository(context,second)
                assertEquals(6000L,store.read(day).single().duration)
                assertEquals(AppLimit("a",2),store.limits().single())
            } finally { second.close() }
        } finally { context.deleteDatabase(name) }
        Unit
    }
}
