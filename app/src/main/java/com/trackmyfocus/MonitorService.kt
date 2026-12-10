package com.trackmyfocus

import android.app.*
import android.app.usage.*
import android.content.*
import android.os.*
import android.provider.Settings
import android.graphics.PixelFormat
import android.view.*
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

class MonitorService : Service() {
    companion object { @Volatile var summary = "Monitoring stopped" }
    private val handler = Handler(Looper.getMainLooper())
    private val totals = mutableMapOf<String,Long>()
    private val prefs by lazy { getSharedPreferences("focus", MODE_PRIVATE) }
    private val usage by lazy { getSystemService(UsageStatsManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private val names by lazy { AppNames(this) }
    private var overlay: View? = null
    private var active: String? = null
    private var cursor = 0L
    private var day = ""
    private var lastReminder = 0L
    private var reminderKey = ""
    private var awake = false
    private val tick = object : Runnable {
        override fun run() {
            try { poll() } catch (e: Exception) { summary = "Monitoring error: " + e.javaClass.simpleName }
            if (awake) handler.postDelayed(this, 5000)
        }
    }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            handler.removeCallbacks(tick)
            if (i.action == Intent.ACTION_SCREEN_OFF) { awake = false; active = null; cursor = System.currentTimeMillis(); hide() }
            else { awake = true; cursor = System.currentTimeMillis(); active = null; handler.post(tick) }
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
        cursor = System.currentTimeMillis()
        awake = power.isInteractive
        if (awake) handler.post(tick)
    }
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop") stopSelf()
        return START_NOT_STICKY
    }
    private fun poll() {
        val ops = getSystemService(AppOpsManager::class.java)
        if (ops.checkOpNoThrow("android:get_usage_stats",android.os.Process.myUid(),packageName) != AppOpsManager.MODE_ALLOWED) { stopSelf(); return }
        val now = System.currentTimeMillis()
        val today = SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date(now))
        if (day != today) { totals.clear(); day = today; lastReminder = 0; active = null; cursor = now }
        if (!power.isInteractive || keyguard.isKeyguardLocked) { active = null; cursor = now; hide(); return }
        if (now < cursor || now-cursor > 30000) { active = null; cursor = now }
        val events = usage.queryEvents(cursor,now)
        val e = UsageEvents.Event()
        var t = cursor
        fun add(until: Long) { active?.takeIf { it != packageName }?.let { totals[it] = (totals[it] ?: 0) + (until-t).coerceAtLeast(0) }; t = until }
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            add(e.timeStamp.coerceIn(t,now))
            when(e.eventType) {
                1 -> active = e.packageName
                2 -> if (active == e.packageName) active = null
            }
        }
        add(now); cursor = now
        summary = "Monitoring active\nCurrent: " + (active?.let { names.label(it) } ?: "Waiting for app switch") + "\nToday's observed usage\n" + totals.entries.sortedByDescending { it.value }.joinToString("\n") { names.label(it.key) + ": " + it.value/60000 + "m " + (it.value/1000)%60 + "s" }
        val target = prefs.getString("limited",null)
        val limit = prefs.getInt("minutes",1)*60000L
        val key = "$target:$limit:$day"
        if (key != reminderKey) { reminderKey = key; lastReminder = 0; hide() }
        if (active != target) hide()
        if (target != null && active == target && (totals[target] ?: 0) >= limit && (lastReminder == 0L || SystemClock.elapsedRealtime()-lastReminder >= 300000L)) {
            lastReminder = SystemClock.elapsedRealtime()
            remind(target, limit)
        }
    }
    private fun remind(pkg: String, limit: Long) {
        val msg = names.label(pkg) + " has reached its " + limit/60000 + " minute limit. Observed today: " + (totals[pkg] ?: 0)/60000 + "m " + ((totals[pkg] ?: 0)/1000)%60 + "s. Consider taking a break."
        if (Settings.canDrawOverlays(this)) {
            hide()
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,32,32,32); setBackgroundColor(0xffeeeeee.toInt()) }
            panel.addView(TextView(this).apply { text = "Time limit reached\n$msg"; textSize = 20f; setTextColor(0xff111111.toInt()) })
            panel.addView(Button(this).apply { text = "Dismiss"; setOnClickListener { hide() } })
            try { wm.addView(panel,WindowManager.LayoutParams(-1,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER }); overlay = panel; return } catch (_: Exception) {}
        }
        nm.notify(2,Notification.Builder(this,"limits").setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle("Time limit reached").setContentText(msg).setAutoCancel(true).build())
    }
    private fun hide() { overlay?.let { runCatching { wm.removeView(it) } }; overlay = null }
    override fun onDestroy() { handler.removeCallbacks(tick); unregisterReceiver(screen); hide(); summary = "Monitoring stopped"; super.onDestroy() }
}
