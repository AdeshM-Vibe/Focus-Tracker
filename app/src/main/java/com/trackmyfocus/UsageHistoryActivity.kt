package com.trackmyfocus

import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.view.WindowInsets
import android.widget.*
import com.trackmyfocus.data.UsageRepository
import kotlinx.coroutines.*
import java.time.LocalDate

class UsageHistoryActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val repo by lazy { UsageRepository(this) }
    private var date = LocalDate.now()
    private var query: Job? = null
    private lateinit var heading: TextView
    private lateinit var content: TextView
    private lateinit var previous: Button
    private lateinit var next: Button
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        date = savedInstanceState?.getString("date")?.let { LocalDate.parse(it) } ?: LocalDate.now()
        val pad = (12 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad,pad,pad,pad) }
        val scroll = ScrollView(this).apply { clipToPadding = true; addView(root) }
        setContentView(scroll)
        configureSystemBars(window,scroll)
        scroll.setOnApplyWindowInsetsListener { v,i ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left,b.top,b.right,b.bottom)
            } else v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom)
            i
        }
        scroll.requestApplyInsets()
        fun button(label: String, action: () -> Unit) = Button(this).apply { text = label; setOnClickListener { action() }; root.addView(this) }
        button("Back") { finish() }
        heading = TextView(this).apply { textSize = 22f; root.addView(this) }
        previous = button("Previous day") { date = date.minusDays(1); load() }
        next = button("Next day") { date = date.plusDays(1); load() }
        button("Today") { date = LocalDate.now(); load() }
        content = TextView(this).apply { textSize = 18f; root.addView(this) }
        root.addView(TextView(this).apply { text = "Only observed monitoring time is recorded. History shows committed usage; recent activity may take up to a checkpoint to appear." })
    }
    private fun load() {
        val today = LocalDate.now()
        date = date.coerceIn(today.minusDays(89),today)
        heading.text = "Usage history — " + date
        previous.isEnabled = date > today.minusDays(89)
        next.isEnabled = date < today
        query?.cancel()
        content.text = "Loading…"
        val selected = date.toString()
        query = scope.launch {
            try {
                repo.prune(today)
                repo.observe(selected).collect { rows -> content.text = usageText(rows.map { it.label to it.duration }) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { content.text = "Unable to load usage. Reopen history to retry." }
        }
    }
    override fun onStart() { super.onStart(); load() }
    override fun onStop() { query?.cancel(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("date",date.toString()); super.onSaveInstanceState(outState) }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
