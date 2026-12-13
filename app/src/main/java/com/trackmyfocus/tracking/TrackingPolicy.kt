package com.trackmyfocus.tracking

// Owned by the serialized monitoring worker; no concurrent mutation during flush.
class CheckpointBuffer {
    private val pending = mutableMapOf<Pair<String,String>,Long>()
    fun add(key: Pair<String,String>, duration: Long) {
        require(duration >= 0)
        if (duration > 0) pending[key] = (pending[key] ?: 0L) + duration
    }
    fun snapshot(): Map<Pair<String,String>,Long> = pending.toMap()
    suspend fun flush(write: suspend (Map<Pair<String,String>,Long>) -> Unit) {
        if (pending.isEmpty()) return
        write(snapshot())
        pending.clear()
    }
}
fun checkpointDue(now: Long, last: Long) = now - last >= 30000L
fun reminderDue(observed: Long, minutes: Int, enabled: Boolean, previous: Pair<Int,Long>?, now: Long): Boolean =
    enabled && minutes in 1..1440 && observed >= minutes * 60000L &&
        (previous == null || previous.first != minutes || now - previous.second >= 300000L)
