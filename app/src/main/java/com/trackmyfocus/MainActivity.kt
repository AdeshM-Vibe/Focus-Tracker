package com.trackmyfocus

import android.app.*
import android.os.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private val prefs by lazy { getSharedPreferences("focus", MODE_PRIVATE) }
    private val refresh = object : Runnable {
        override fun run() {
            status.text = MonitorService.summary
            handler.postDelayed(this, 2000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,48,32,32) }
        setContentView(ScrollView(this).apply { addView(root) })
        fun label(s: String) = TextView(this).apply { text = s; textSize = 18f; root.addView(this) }
        fun button(s: String, action: () -> Unit) { root.addView(Button(this).apply { text = s; setOnClickListener { action() } }) }
        label("Track My Focus 0.1.0")
        label("Visible, local monitoring for your own device. Foreground time is an estimate. You can stop at any time.")
        button("Grant Usage Access") { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        button("Allow reminder overlay") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        button("Allow notifications") { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1) }
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }.distinctBy { it.activityInfo.packageName }.sortedBy { it.loadLabel(packageManager).toString() }
        val picker = Spinner(this)
        picker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, apps.map { it.loadLabel(packageManager).toString() })
        root.addView(picker)
        val minutes = EditText(this).apply { inputType = 2; setText("1"); hint = "Daily limit in minutes" }
        root.addView(minutes)
        button("Save selected app limit") {
            val app = apps.getOrNull(picker.selectedItemPosition)
            val limit = minutes.text.toString().toIntOrNull()
            if (app != null && limit != null && limit in 1..1440) {
                prefs.edit().putString("limited", app.activityInfo.packageName).putInt("minutes",limit).apply()
                Toast.makeText(this,"Limit saved",Toast.LENGTH_SHORT).show()
            }
        }
        button("Start monitoring") {
            val ops = getSystemService(AppOpsManager::class.java)
            if (ops.checkOpNoThrow("android:get_usage_stats", android.os.Process.myUid(), packageName) != AppOpsManager.MODE_ALLOWED) {
                Toast.makeText(this,"Grant Usage Access first",Toast.LENGTH_LONG).show()
            } else startForegroundService(Intent(this, MonitorService::class.java))
        }
        button("Stop monitoring") { stopService(Intent(this, MonitorService::class.java)) }
        status = label(MonitorService.summary)
    }
    override fun onStart() { super.onStart(); handler.post(refresh) }
    override fun onStop() { handler.removeCallbacks(refresh); super.onStop() }
}
