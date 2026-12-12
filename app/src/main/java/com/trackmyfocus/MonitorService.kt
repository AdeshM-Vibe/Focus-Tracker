package com.trackmyfocus

import android.app.*
import android.app.usage.*
import android.content.*
import android.os.*
import android.provider.Settings
import android.graphics.PixelFormat
import android.view.*
import android.widget.*
import com.trackmyfocus.data.*
import com.trackmyfocus.tracking.splitByDay
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.time.*

class MonitorService : Service() {
    companion object {
        @Volatile var summary = "Monitoring stopped"
        @Volatile var running = false
        @Volatile var snapshot: Pair<String, Map<String,Long>>? = null
    }
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class Signal(val kind: String, val time: Long, val eligible: Boolean)
    private val signals = Channel<Signal>(Channel.UNLIMITED)
    private val repo by lazy { UsageRepository(this) }
    private val usage by lazy { getSystemService(UsageStatsManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private val names by lazy { AppNames(this) }
    private var overlay: View? = null
    private var active: String? = null
    private var cursor = 0L
    private var eligible = false
    private var zone = ZoneId.systemDefault()
    private var day = ""
    private val totals = mutableMapOf<String, Long>()
    private val pending = mutableMapOf<Pair<String,String>, Long>()
    private val cooldowns = mutableMapOf<String, Pair<Int,Long>>()
    private var lastFlush = 0L
    private var stopping = false
    private var destroyed = false
    private var worker: Job? = null
    private fun allowed() = getSystemService(AppOpsManager::class.java)
        .checkOpNoThrow("android:get_usage_stats",android.os.Process.myUid(),packageName) == AppOpsManager.MODE_ALLOWED
    private fun emit(kind: String) {
        signals.trySend(Signal(kind,System.currentTimeMillis(),power.isInteractive && !keyguard.isKeyguardLocked))
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!stopping) { emit("poll"); handler.postDelayed(this,5000) }
        }
    }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (stopping) return
            handler.removeCallbacks(tick)
            emit(if (i.action == Intent.ACTION_SCREEN_OFF) "off" else "resume")
            if (i.action != Intent.ACTION_SCREEN_OFF) handler.postDelayed(tick,5000)
            hide()
        }
    }
    override fun onBind(i: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        nm.createNotificationChannel(NotificationChannel("monitor","Usage monitoring",NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("limits","Usage reminders",NotificationManager.IMPORTANCE_HIGH))
        val stop = PendingIntent.getService(this,1,Intent(this,MonitorService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        startForeground(1,Notification.Builder(this,"monitor").setSmallIcon(android.R.drawable.ic_menu_recent_history).setContentTitle("Track My Focus is monitoring").setOngoing(true).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build())
        val filter = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED) else registerReceiver(screen,filter)
        running = true
        emit("resume")
        worker = scope.launch {
            try {
                repo.importLegacy()
                for (signal in signals) {
                    try {
                        process(signal)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        summary = "Monitoring error: " + e.javaClass.simpleName + "; pending usage retained"
                        withContext(Dispatchers.Main) { hide() }
                        if (signal.kind == "stop") {
                            withContext(Dispatchers.Main) {
                                stopping = false
                                if (power.isInteractive) handler.postDelayed(tick,5000)
                                Toast.makeText(this@MonitorService,"Save failed. Retry Stop monitoring.",Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                summary = "Monitoring initialization failed: " + e.javaClass.simpleName
                withContext(Dispatchers.Main) { stopSelf() }
            }
        }
        if (power.isInteractive) handler.postDelayed(tick,5000)
    }
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop" && !stopping) {
            stopping = true
            handler.removeCallbacks(tick)
            emit("stop")
        }
        return START_NOT_STICKY
    }
    private fun dateAt(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toString()
    private suspend fun loadDay(now: Long) {
        val next = dateAt(now)
        if (next == day) return
        val rows = repo.read(next)
        repo.prune(LocalDate.parse(next))
        day = next
        totals.clear()
        rows.forEach { totals[it.pkg] = it.duration }
        pending.filterKeys { it.first == day }.forEach { (k,v) -> totals[k.second] = (totals[k.second] ?: 0) + v }
        cooldowns.clear()

    }
    private fun add(from: Long, until: Long) {
        val pkg = active ?: return
        if (pkg == packageName) return
        for (slice in splitByDay(from,until,zone)) {
            val key = slice.date to pkg
            pending[key] = (pending[key] ?: 0) + slice.durationMs
            if (slice.date == day) totals[pkg] = (totals[pkg] ?: 0) + slice.durationMs
        }
    }
    private fun account(now: Long) {
        if (!eligible || now <= cursor || now-cursor > 30000) {
            active = null; cursor = now; return
        }
        val events = usage.queryEvents(cursor,now)
        val e = UsageEvents.Event()
        var t = cursor
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e)
            val at = e.timeStamp.coerceIn(t,now)
            add(t,at); t = at
            when(e.eventType) {
                1 -> active = e.packageName
                2 -> if (active == e.packageName) active = null
            }
        }
        add(t,now); cursor = now
    }
    // Seed only the foreground identity; never credit time before the monitoring boundary.
    private fun foregroundAt(now: Long): String? {
        val events = usage.queryEvents(now - 3600000L, now)
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                1 -> pkg = e.packageName
                2 -> if (pkg == e.packageName) pkg = null
            }
        }
        return pkg
    }
    private suspend fun flush() {
        if (pending.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val rows = pending.map { (key,delta) -> DailyUsage(key.first,key.second,names.label(key.second),delta,now) }
            repo.checkpoint(rows)
            pending.clear()
        }
        lastFlush = SystemClock.elapsedRealtime()
    }
    private suspend fun process(s: Signal) {
        val permitted = allowed()
        val previousDay = day
        val newZone = ZoneId.systemDefault()
        if (newZone != zone) { flush(); zone = newZone; day = ""; eligible = false; active = null; cursor = s.time }
        loadDay(s.time)
        if (permitted && eligible && (s.eligible || s.kind == "off")) account(s.time)
        else { active = null; cursor = s.time }
        if (s.kind == "resume" || !s.eligible || s.kind == "off") {
            active = null; cursor = s.time
        }
        val wasEligible = eligible
        eligible = permitted && s.eligible && s.kind != "off" && s.kind != "stop"
        if (eligible && (!wasEligible || s.kind == "resume")) active = foregroundAt(s.time)
        if (!permitted || s.kind == "stop" || s.kind == "off" || !eligible || previousDay != day || SystemClock.elapsedRealtime()-lastFlush >= 30000) flush()
        if (!permitted || s.kind == "stop") {
            withContext(Dispatchers.Main) { hide(); stopSelf() }
            return
        }
        snapshot = day to totals.toMap()
        val pkg = active
        val limits = repo.limits().filter { it.enabled }.associateBy { it.pkg }
        cooldowns.keys.retainAll(limits.keys)
        val limit = limits[pkg]
        val observed = totals[pkg] ?: 0L
        val nowElapsed = SystemClock.elapsedRealtime()
        val previous = cooldowns[pkg]
        val shouldRemind = eligible && pkg != null && limit != null && observed >= limit.minutes*60000L &&
            (previous == null || previous.first != limit.minutes || nowElapsed-previous.second >= 300000)
        summary = "Monitoring active\nCurrent: " + (pkg?.let { names.label(it) } ?: "Waiting for app switch") +
            "\nToday's observed usage\n" + totals.entries.sortedByDescending { it.value }.joinToString("\n") { names.label(it.key) + ": " + it.value/60000 + "m " + (it.value/1000)%60 + "s" }
        withContext(Dispatchers.Main) {
            if (destroyed || stopping || !power.isInteractive || keyguard.isKeyguardLocked) hide()
            else {
                if (overlayPkg != pkg || limit == null || overlayLimit != limit.minutes) hide()
                if (shouldRemind && pkg != null && limit != null) {
                    cooldowns[pkg] = limit.minutes to nowElapsed
                    remind(pkg,limit.minutes*60000L,observed)
                }
            }
        }
    }
    private var overlayPkg: String? = null
    private var overlayLimit = 0
    private fun remind(pkg: String, limit: Long, observed: Long) {
        val msg = names.label(pkg) + " has reached its " + limit/60000 + " minute limit. Observed today: " + observed/60000 + "m " + (observed/1000)%60 + "s. Consider taking a break."
        if (Settings.canDrawOverlays(this)) {
            hide()
            overlayPkg = pkg; overlayLimit = (limit/60000).toInt()
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,32,32,32); setBackgroundColor(0xffeeeeee.toInt()) }
            panel.addView(TextView(this).apply { text = "Time limit reached\n$msg"; textSize = 20f; setTextColor(0xff111111.toInt()) })
            panel.addView(Button(this).apply { text = "Dismiss"; setOnClickListener { hide() } })
            try { wm.addView(panel,WindowManager.LayoutParams(-1,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER }); overlay = panel; return } catch (_: Exception) {}
        }
        nm.notify(2,Notification.Builder(this,"limits").setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle("Time limit reached").setContentText(msg).setAutoCancel(true).build())
    }
    private fun hide() { overlay?.let { runCatching { wm.removeView(it) } }; overlay = null; overlayPkg = null }
    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacks(tick)
        unregisterReceiver(screen)
        hide()
        snapshot = null
        running = false
        summary = "Monitoring stopped"
        signals.close()
        scope.cancel()
        super.onDestroy()
    }
}
