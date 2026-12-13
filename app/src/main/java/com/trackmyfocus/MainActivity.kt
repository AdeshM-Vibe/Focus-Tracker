package com.trackmyfocus

import android.app.*
import android.os.*
import android.content.*
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.*
import com.trackmyfocus.data.*
import kotlinx.coroutines.*
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var daily: TextView
    private var dailyJob: Job? = null
    private var observedDate: String? = null
    private var committedRows = emptyList<DailyUsage>()
    private lateinit var saved: TextView
    private lateinit var permissions: TextView
    private val repo by lazy { UsageRepository(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val edits = Mutex()
    private lateinit var limitRows: LinearLayout
    private fun edit(action: suspend () -> Unit) { scope.launch { try { edits.withLock { repo.importLegacy(); action(); renderLimits() } } catch (e: CancellationException) { throw e } catch (e: Exception) { Toast.makeText(this@MainActivity,"Limit operation failed",Toast.LENGTH_LONG).show() } } }
    private val names by lazy { AppNames(this) }
    private fun usageGranted() = getSystemService(AppOpsManager::class.java)
        .checkOpNoThrow("android:get_usage_stats", android.os.Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
    private fun refreshPermissions() {
        fun state(ok: Boolean) = if (ok) "Granted" else "Action required"
        permissions.text = "Usage access: " + state(usageGranted()) +
            "\nOverlay: " + state(Settings.canDrawOverlays(this)) +
            "\nNotifications: " + state(getSystemService(NotificationManager::class.java).areNotificationsEnabled()) +
            "\nAndroid battery exemption: " + state(getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) +
            "\nXiaomi No restrictions / Autostart: verify manually"
    }
    private fun refreshSaved() = edit {}
    private suspend fun renderLimits() {
        val limits = repo.limits()
        saved.text = "Saved limits: " + limits.size
        limitRows.removeAllViews()
        for (limit in limits) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(TextView(this).apply { text = names.label(limit.pkg) + " — " + limit.minutes + " min/day" })
            row.addView(CheckBox(this).apply {
                text = "Enabled"; isChecked = limit.enabled
                setOnCheckedChangeListener { _, checked -> edit { repo.saveLimit(limit.copy(enabled = checked)) } }
            })
            row.addView(Button(this).apply { text = "Remove limit"; setOnClickListener { edit { repo.removeLimit(limit.pkg) } } })
            limitRows.addView(row)
        }
    }
    private fun openSettings(intent: Intent) {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) {
            Toast.makeText(this,"Open this option manually in Android Settings",Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this,"Open this option manually in Android Settings",Toast.LENGTH_LONG).show()
        }
    }
    private val refresh = object : Runnable {
        override fun run() {
            status.text = MonitorService.summary.substringBefore("\nToday\u0027s observed usage")
            val date = LocalDate.now().toString()
            if (observedDate != date) {
                dailyJob?.cancel()
                observedDate = date
                committedRows = emptyList()
                dailyJob = scope.launch {
                    try {
                        repo.observe(date).collect { rows -> committedRows = rows; renderDaily() }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { observedDate = null; daily.text = "Usage unavailable; retrying" }
                }
            }
            renderDaily()
            handler.postDelayed(this, 2000)
        }
    }
    private fun renderDaily() {
        val snapshot = MonitorService.snapshot?.takeIf { it.first == observedDate }?.second
        val rows = snapshot?.map { (pkg,ms) -> names.label(pkg) to ms } ?: committedRows.map { it.label to it.duration }
        daily.text = usageText(rows)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12),dp(12),dp(12),dp(12)) }
        val scroll = ScrollView(this).apply { addView(root); clipToPadding = true }
        setContentView(scroll)
        configureSystemBars(window, scroll)
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            } else {
                v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            }
            insets
        }
        scroll.requestApplyInsets()
        fun label(s: String) = TextView(this).apply { text = s; textSize = 18f; root.addView(this) }
        fun button(s: String, action: () -> Unit) { root.addView(Button(this).apply { text = s; setOnClickListener { action() } }) }
        label("Track My Focus 0.2.0")
        label("Visible, local monitoring for your own device. Foreground time is an estimate. You can stop at any time.")
        permissions = label("")
        button("Grant Usage Access") { openSettings(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        button("Allow reminder overlay") { openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        button("Allow notifications") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
            else openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
        }
        button("Open battery optimization settings") { openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        button("Open app settings (No restrictions)") { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        label("For Xiaomi / POCO: in app settings, open Battery saver and select No restrictions if available. Enable background autostart if needed. Menu names vary.")
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }.distinctBy { it.activityInfo.packageName }.sortedBy { it.loadLabel(packageManager).toString() }
        label("Select application")
        val picker = Spinner(this)
        picker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, apps.map { it.loadLabel(packageManager).toString() })
        root.addView(picker)
        label("Daily usage limit (minutes)")
        val minutes = EditText(this).apply { inputType = 2; setText("1"); hint = "1–1440" }
        root.addView(minutes)
        saved = label("")
        limitRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; root.addView(this) }
        refreshSaved()
        button("Save selected app limit") {
            val app = apps.getOrNull(picker.selectedItemPosition)
            val limit = minutes.text.toString().toIntOrNull()
            if (app != null && limit != null && limit in 1..1440) {
                edit { repo.saveLimit(AppLimit(app.activityInfo.packageName,limit)); Toast.makeText(this@MainActivity,"Limit saved",Toast.LENGTH_SHORT).show() }
            } else minutes.error = "Select an app and enter 1–1440 minutes"
        }
        button("Start monitoring") {
            if (!usageGranted()) Toast.makeText(this,"Grant Usage Access first",Toast.LENGTH_LONG).show()
            else startForegroundService(Intent(this, MonitorService::class.java))
        }
        button("Stop monitoring") { if (MonitorService.running) startService(Intent(this, MonitorService::class.java).setAction("stop")) }
        status = label(MonitorService.summary)
        daily = label("Loading today\u0027s usage…")
        button("View usage history") { startActivity(Intent(this, UsageHistoryActivity::class.java)) }
    }
    override fun onResume() { super.onResume(); refreshPermissions(); refreshSaved() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissions()
    }
    override fun onStart() { super.onStart(); handler.post(refresh) }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onStop() { handler.removeCallbacks(refresh); dailyJob?.cancel(); observedDate = null; super.onStop() }
}
