package com.outtaspace.stage

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*

data class App(val label: String, val pkg: String, val cls: String, val icon: Drawable)

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var root: FrameLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var dock: LinearLayout
    private lateinit var strip: LinearLayout
    private lateinit var chips: LinearLayout
    private lateinit var winChip: TextView
    private lateinit var boostChip: TextView
    private lateinit var detector: GestureDetector
    private var apps: List<App> = emptyList()
    private var loadedAt = 0L
    private val appAdapter = AppAdapter()

    inner class AppAdapter : BaseAdapter() {
        var items: List<App> = emptyList()
        override fun getCount() = items.size
        override fun getItem(p: Int): Any = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
            val a = items[p]
            if (v is LinearLayout) {
                (v.getChildAt(0) as ImageView).setImageDrawable(a.icon)
                (v.getChildAt(1) as TextView).text = a.label
                return v
            }
            val col = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            col.addView(ImageView(this@MainActivity).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(60), dp(60)))
            col.addView(TextView(this@MainActivity).apply {
                text = a.label; setTextColor(Color.WHITE); textSize = 12f
                maxLines = 1; gravity = Gravity.CENTER; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            return col
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("stage", MODE_PRIVATE)
        root = FrameLayout(this)
        setContentView(root)
        buildHome()
        buildDrawer()
        detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                if (Math.abs(dy) > dp(90) && Math.abs(vy) > 800 && Math.abs(dy) > Math.abs(dx)) {
                    openDrawer(dy > 0)
                    return true
                }
                return false
            }
        })
        reload()
    }

    override fun onResume() {
        super.onResume()
        if (System.currentTimeMillis() - loadedAt > 60000) reload() else refreshAll()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (drawer.visibility == View.VISIBLE) closeDrawer()
    }

    override fun onBackPressed() {
        if (drawer.visibility == View.VISIBLE) closeDrawer()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (drawer.visibility != View.VISIBLE) detector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun glass(r: Int) = GradientDrawable().apply {
        setColor(Color.parseColor("#40FFFFFF"))
        cornerRadius = r.toFloat()
        setStroke(dp(1), Color.parseColor("#66FFFFFF"))
    }

    private fun chip(t: String): TextView = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 13f
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = glass(dp(18))
        layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(4), 0, dp(4), 0) }
    }

    private fun iconView(a: App, size: Int): ImageView = ImageView(this).apply {
        setImageDrawable(a.icon)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }
    }

    private fun popup(anchor: View, vararg items: Pair<String, () -> Unit>) {
        val m = PopupMenu(this, anchor)
        items.forEachIndexed { i, item -> m.menu.add(0, i, i, item.first) }
        m.setOnMenuItemClickListener { item -> items[item.itemId].second(); true }
        m.show()
    }

    private fun readList(key: String): MutableList<String> =
        (prefs.getString(key, "") ?: "").split(",").filter { it.isNotEmpty() }.toMutableList()

    private fun writeList(key: String, l: List<String>) {
        prefs.edit().putString(key, l.joinToString(",")).apply()
    }

    private fun workspaces(): MutableList<Pair<String, List<String>>> =
        (prefs.getString("ws", "") ?: "").split("\n").filter { it.contains("\t") }
            .map { line -> val x = line.split("\t"); x[0] to x[1].split(",").filter { s -> s.isNotEmpty() } }
            .toMutableList()

    private fun saveWs(l: List<Pair<String, List<String>>>) {
        prefs.edit().putString("ws", l.joinToString("\n") { it.first + "\t" + it.second.joinToString(",") }).apply()
    }

    // ---------- data ----------
    private fun reload() {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = packageManager.queryIntentActivities(i, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { App(it.loadLabel(packageManager).toString(), it.activityInfo.packageName, it.activityInfo.name, it.loadIcon(packageManager)) }
            .sortedBy { it.label.lowercase() }
        loadedAt = System.currentTimeMillis()
        appAdapter.items = apps
        appAdapter.notifyDataSetChanged()
        refreshAll()
    }

    private fun refreshAll() { refreshDock(); refreshStrip(); refreshChips(); updateToggles() }

    private fun refreshDock() {
        dock.removeAllViews()
        val pinned = readList("dock").mapNotNull { p -> apps.firstOrNull { it.pkg == p } }
        if (pinned.isEmpty()) {
            dock.addView(TextView(this).apply {
                text = "Swipe up, hold an app, tap Pin to dock"
                setTextColor(Color.WHITE); setPadding(dp(16), dp(14), dp(16), dp(14))
            })
        }
        pinned.forEach { a ->
            dock.addView(iconView(a, 58).apply {
                setOnClickListener { launch(a) }
                setOnLongClickListener { popup(this, "Unpin" to { togglePin(a.pkg) }); true }
            })
        }
    }

    private fun refreshStrip() {
        strip.removeAllViews()
        readList("recent").mapNotNull { p -> apps.firstOrNull { it.pkg == p } }.forEach { a ->
            strip.addView(iconView(a, 50).apply { setOnClickListener { launch(a) } })
        }
        strip.visibility = if (strip.childCount == 0) View.GONE else View.VISIBLE
    }

    private fun refreshChips() {
        chips.removeAllViews()
        workspaces().forEachIndexed { idx, w ->
            chips.addView(chip(w.first).apply {
                setOnClickListener { runWorkspace(w.second) }
                setOnLongClickListener {
                    popup(this, "Delete workspace" to {
                        val l = workspaces(); l.removeAt(idx); saveWs(l); refreshChips()
                    })
                    true
                }
            })
        }
        chips.addView(chip("+ Workspace").apply { setOnClickListener { newWorkspace() } })
        chips.addView(winChip)
        chips.addView(boostChip)
    }

    private fun updateToggles() {
        winChip.text = if (prefs.getBoolean("windows", true)) "Windows: On" else "Windows: Off"
        boostChip.text = if (isBoost()) "Boost: On" else "Boost: Off"
    }

    private fun togglePin(p: String) {
        val l = readList("dock")
        if (!l.remove(p)) { if (l.size >= 6) l.removeAt(0); l.add(p) }
        writeList("dock", l)
        refreshDock()
    }

    private fun addRecent(p: String) {
        val l = readList("recent")
        l.remove(p); l.add(0, p)
        writeList("recent", l.take(5))
        refreshStrip()
    }

    // ---------- launching ----------
    private fun defaultBounds(): Rect {
        val dm = resources.displayMetrics
        return Rect((dm.widthPixels * 0.12).toInt(), (dm.heightPixels * 0.08).toInt(),
            (dm.widthPixels * 0.88).toInt(), (dm.heightPixels * 0.86).toInt())
    }

    private fun launch(a: App, bounds: Rect? = null) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(a.pkg, a.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opts = ActivityOptions.makeBasic()
        val b = bounds ?: if (prefs.getBoolean("windows", true)) defaultBounds() else null
        if (b != null) opts.setLaunchBounds(b)
        try { startActivity(intent, opts.toBundle()) } catch (e: Exception) { toast("Cannot open " + a.label) }
        addRecent(a.pkg)
    }

    private fun runWorkspace(pkgs: List<String>) {
        val targets = pkgs.mapNotNull { p -> apps.firstOrNull { it.pkg == p } }
        if (targets.isEmpty()) return
        val dm = resources.displayMetrics
        val top = dp(40)
        val bottom = dm.heightPixels - dp(100)
        val n = targets.size
        val cols = if (n <= 3) n else 2
        val rows = (n + cols - 1) / cols
        val cw = dm.widthPixels / cols
        val ch = (bottom - top) / rows
        targets.forEachIndexed { i, a ->
            val c = i % cols
            val r = i / cols
            val rect = Rect(c * cw + dp(6), top + r * ch + dp(6), (c + 1) * cw - dp(6), top + (r + 1) * ch - dp(6))
            Handler(Looper.getMainLooper()).postDelayed({ launch(a, rect) }, i * 500L)
        }
    }

    private fun newWorkspace() {
        val checked = BooleanArray(apps.size)
        AlertDialog.Builder(this).setTitle("Pick 2 to 4 apps")
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Save") { _, _ ->
                val sel = apps.filterIndexed { i, _ -> checked[i] }.take(4)
                if (sel.size < 2) {
                    toast("Pick at least 2 apps")
                } else {
                    val l = workspaces()
                    l.add(sel.joinToString(" + ") { it.label }.take(24) to sel.map { it.pkg })
                    saveWs(l)
                    refreshChips()
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------- speed boost ----------
    private fun isBoost() =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) < 1f

    private fun setBoost(on: Boolean) {
        val v = if (on) 0.5f else 1f
        try {
            listOf(Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE,
                Settings.Global.ANIMATOR_DURATION_SCALE).forEach { Settings.Global.putFloat(contentResolver, it, v) }
        } catch (e: SecurityException) {
            toast("One time setup needed. On your laptop run: adb shell pm grant com.outtaspace.stage android.permission.WRITE_SECURE_SETTINGS")
        }
    }

    // ---------- UI ----------
    private fun buildHome() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"; textSize = 84f
            setTextColor(Color.WHITE); setShadowLayer(8f, 0f, 3f, Color.BLACK)
        })
        col.addView(TextClock(this).apply {
            format12Hour = "EEEE, d MMMM"; format24Hour = "EEEE, d MMMM"; textSize = 18f
            setTextColor(Color.WHITE); setShadowLayer(6f, 0f, 2f, Color.BLACK)
        })
        chips = LinearLayout(this)
        winChip = chip("Windows")
        boostChip = chip("Boost")
        winChip.setOnClickListener {
            prefs.edit().putBoolean("windows", !prefs.getBoolean("windows", true)).apply()
            updateToggles()
        }
        boostChip.setOnClickListener { setBoost(!isBoost()); updateToggles() }
        col.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(28) })
        root.addView(col, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(50) })

        strip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(dp(26)); setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        root.addView(strip, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(16) })

        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = glass(dp(32)); setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        root.addView(dock, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(16) })
    }

    private fun buildDrawer() {
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EE0E0F18"))
            visibility = View.GONE
            isClickable = true
            setPadding(dp(24), 0, dp(24), 0)
        }
        val handle = FrameLayout(this)
        handle.addView(View(this).apply { background = glass(dp(3)) }, FrameLayout.LayoutParams(dp(56), dp(6), Gravity.CENTER))
        val hd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { closeDrawer(); return true }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (vy > 500) { closeDrawer(); return true }
                return false
            }
        })
        handle.setOnTouchListener { _, ev -> hd.onTouchEvent(ev) }
        drawer.addView(handle, LinearLayout.LayoutParams(MATCH, dp(44)))

        search = EditText(this).apply {
            hint = "Search apps"
            setHintTextColor(Color.parseColor("#99FFFFFF")); setTextColor(Color.WHITE)
            background = glass(dp(22)); setPadding(dp(20), dp(12), dp(20), dp(12))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filter(s.toString()) }
            })
            setOnEditorActionListener { _, _, _ ->
                appAdapter.items.firstOrNull()?.let { launch(it); closeDrawer() }
                true
            }
        }
        drawer.addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) })

        val grid = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(104)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dp(8)
            selector = ColorDrawable(Color.TRANSPARENT)
            adapter = appAdapter
            setOnItemClickListener { _, _, p, _ -> launch(appAdapter.items[p]); closeDrawer() }
            setOnItemLongClickListener { _, v, p, _ ->
                val a = appAdapter.items[p]
                popup(v,
                    (if (readList("dock").contains(a.pkg)) "Unpin from dock" else "Pin to dock") to { togglePin(a.pkg) },
                    "App info" to { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))) },
                    "Uninstall" to { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))) })
                true
            }
        }
        drawer.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(drawer, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun filter(q: String) {
        appAdapter.items = if (q.isBlank()) apps else apps.filter { it.label.contains(q, true) }
        appAdapter.notifyDataSetChanged()
    }

    private fun openDrawer(focusSearch: Boolean) {
        if (drawer.visibility == View.VISIBLE) return
        appAdapter.items = apps
        appAdapter.notifyDataSetChanged()
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = root.height * 0.3f
        drawer.animate().alpha(1f).translationY(0f).setDuration(180).start()
        if (focusSearch) {
            search.requestFocus()
            search.post {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun closeDrawer() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(search.windowToken, 0)
        search.setText("")
        search.clearFocus()
        drawer.animate().alpha(0f).translationY(root.height * 0.3f).setDuration(150)
            .withEndAction { drawer.visibility = View.GONE }.start()
    }
}
