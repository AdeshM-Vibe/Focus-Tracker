package com.trackmyfocus.tracking
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TrackingPolicyTest {
    @Test fun accumulatesByAppAndDate() {
        val b = CheckpointBuffer()
        b.add("2026-12-12" to "a", 5000)
        b.add("2026-12-12" to "a", 7000)
        b.add("2026-12-12" to "b", 3000)
        b.add("2026-12-13" to "a", 2000)
        assertEquals(mapOf(("2026-12-12" to "a") to 12000L, ("2026-12-12" to "b") to 3000L, ("2026-12-13" to "a") to 2000L), b.snapshot())
    }
    @Test fun failedWriteRetainsBatch() = runBlocking {
        val b = CheckpointBuffer()
        b.add("d" to "a", 5000)
        try { b.flush { error("write failed") }; fail("Expected failure") } catch (_: IllegalStateException) {}
        assertEquals(5000L, b.snapshot()["d" to "a"])
        var written = 0L
        b.flush { written += it.values.sum() }
        b.flush { fail("Empty batch must not write") }
        assertEquals(5000L,written)
        assertTrue(b.snapshot().isEmpty())
    }
    @Test fun checkpointBoundary() {
        assertFalse(checkpointDue(29999,0))
        assertTrue(checkpointDue(30000,0))
    }
    @Test fun independentLimits() {
        assertTrue(reminderDue(60000,1,true,null,0))
        assertFalse(reminderDue(60000,2,true,null,0))
        assertFalse(reminderDue(60000,1,false,null,0))
    }
    @Test fun independentCooldownAndChangedLimit() {
        assertFalse(reminderDue(120000,1,true,1 to 0L,299999))
        assertTrue(reminderDue(120000,1,true,1 to 0L,300000))
        assertTrue(reminderDue(120000,2,true,1 to 0L,1000))
        assertTrue(reminderDue(120000,1,true,null,1000))
    }
}
