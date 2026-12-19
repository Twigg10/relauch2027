package dev.tablauncher

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.SearchManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Dev Studio 6 — light "Developer Launcher" dashboard with a 3D assistant.
 * The whole screen is laid out in design pixels (1280×800) and scaled to the tablet.
 */
class MainActivity : Activity() {

    data class App(val label: String, val pkg: String, val cls: String)

    private val io = Executors.newFixedThreadPool(3)
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private lateinit var p: Palette

    // layout scale
    private var s = 1f
    private var ox = 0f
    private var oy = 0f
    private lateinit var root: FrameLayout
    private var builtW = 0
    private var builtH = 0

    // persistent views
    private var face: WebView? = null
    private var faceReady = false
    private lateinit var stage: FrameLayout
    private lateinit var dashboard: FrameLayout
    private lateinit var pageHost: FrameLayout
    private lateinit var search: EditText
    private lateinit var results: FrameLayout
    private lateinit var resultList: LinearLayout
    private lateinit var greetTitle: TextView
    private lateinit var greetSub: TextView
    private val rings = arrayOfNulls<RingView>(3)
    private val ringText = arrayOfNulls<TextView>(3)
    private val ringLabel = arrayOfNulls<TextView>(3)
    private lateinit var projectsBox: LinearLayout
    private val statNum = arrayOfNulls<TextView>(3)
    private lateinit var periodBtn: TextView
    private val navItems = ArrayList<Pair<String, LinearLayout>>()

    // state
    private var apps: List<App> = emptyList()
    private var page = "home"
    private var projects: List<Pair<String, Long>> = emptyList()
    private var cwd = Termux.HOME
    private var cmdId = 2000
    private val pending = HashMap<Int, String>() // id -> kind ("shell", "cd", "projects")
    private val termLog = StringBuilder()
    private var termText: TextView? = null
    private var termScroll: ScrollView? = null
    private var waitingCmd: String? = null
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var tts: TextToSpeech? = null
    private var torchOn = false
    private var lastStatsAt = 0L
    private var subReset: Runnable? = null
    private val anims = ArrayList<ValueAnimator>()

    private val ticker = object : Runnable {
        override fun run() {
            refreshSystem()
            updateGreeting()
            if (System.currentTimeMillis() - lastStatsAt > 30 * 60_000L) refreshStats()
            ui.postDelayed(this, 5_000L)
        }
    }

    private val termuxReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onTermuxResult(intent)
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("launcher", Context.MODE_PRIVATE)
        p = Palette(prefs.getBoolean("dark", false))
        cwd = prefs.getString("cwd", Termux.HOME) ?: Termux.HOME
        projects = loadProjectsCache()
        window.statusBarColor = Color.TRANSPARENT
        root = object : FrameLayout(this) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                if (w > 0 && h > 0 && (w != builtW || h != builtH)) post { build(w, h) }
            }
        }
        setContentView(root)

        val filter = IntentFilter(Termux.ACTION_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(termuxReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(termuxReceiver, filter)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) ui.post {
                applyVoice()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { ui.post { faceState("talk") } }
                    override fun onDone(id: String?) { ui.post { faceState("idle") } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { ui.post { faceState("idle") } }
                })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        face?.onResume()
        face?.evaluateJavascript("pause(false)", null)
        loadApps()
        ui.removeCallbacks(ticker)
        ui.post(ticker)
        refreshProjects()
    }

    override fun onPause() {
        super.onPause()
        if (listening) { recognizer?.cancel(); listening = false; faceState("idle") }
        face?.evaluateJavascript("pause(true)", null)
        face?.onPause()
        ui.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(termuxReceiver) } catch (e: Exception) { }
        tts?.shutdown()
        recognizer?.destroy()
        face?.destroy()
        io.shutdownNow()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!::results.isInitialized) return
        when {
            results.visibility == View.VISIBLE -> { search.setText(""); hideKeyboard() }
            page != "home" -> showPage("home")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_MIC -> if (ok) startVoice() else toast("მიკროფონის ნებართვა საჭიროა")
            REQ_TERMUX -> {
                val cmd = waitingCmd; waitingCmd = null
                if (ok) { if (cmd != null) runShell(cmd) else refreshProjects() }
                else log("Termux-ის ნებართვა არ არის: Settings → Apps → Dev Launcher → Permissions → „Run commands in Termux environment“\n")
            }
        }
    }

    // ------------------------------------------------------------------ units & helpers

    private fun u(v: Float): Int = (v * s).roundToInt()
    private fun u(v: Int): Int = (v * s).roundToInt()

    /** Puts [v] at design coordinates inside [parent] (a FrameLayout). */
    private fun place(parent: FrameLayout, v: View, x: Float, y: Float, w: Float, h: Float, origin: Boolean = false): View {
        val lp = FrameLayout.LayoutParams(if (w < 0) ViewGroup.LayoutParams.WRAP_CONTENT else u(w), if (h < 0) ViewGroup.LayoutParams.WRAP_CONTENT else u(h))
        lp.leftMargin = (if (origin) ox else 0f).roundToInt() + u(x)
        lp.topMargin = (if (origin) oy else 0f).roundToInt() + u(y)
        parent.addView(v, lp)
        return v
    }

    private fun text(str: String, size: Float, color: Int, weight: Int = 400): TextView = TextView(this).apply {
        text = str
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s)
        setTextColor(color)
        typeface = when {
            weight >= 650 -> Typeface.create("sans-serif", Typeface.BOLD)
            weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        includeFontPadding = false
    }

    private fun rounded(fill: Int, radius: Float, stroke: Int = 0, strokeW: Float = 1f) = GradientDrawable().apply {
        setColor(fill); cornerRadius = radius * s
        if (stroke != 0) setStroke(max(1, u(strokeW)), stroke)
    }

    private fun ripple(radius: Float) = RippleDrawable(ColorStateList.valueOf(if (p.dark) 0x33FFFFFF else 0x1F1677F9), null,
        GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius * s })

    private fun icon(res: Int, sizeW: Float, sizeH: Float = sizeW, tint: Int? = null): ImageView = ImageView(this).apply {
        setImageResource(res)
        scaleType = ImageView.ScaleType.FIT_CENTER
        if (tint != null) imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(u(sizeW), u(sizeH))
    }

    private fun card(): FrameLayout = FrameLayout(this).apply {
        background = rounded(p.card, 24f, p.cardStroke)
        elevation = u(8f).toFloat()
        if (Build.VERSION.SDK_INT >= 28) { outlineSpotShadowColor = 0x402A4378; outlineAmbientShadowColor = 0x182A4378 }
    }

    private fun row(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun col(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    private fun header(parent: FrameLayout, iconRes: Int, iconTint: Int?, title: String, iconSize: Float, padX: Float, padY: Float, width: Float, right: View? = null) {
        val r = row()
        r.addView(icon(iconRes, iconSize, iconSize, iconTint))
        r.addView(text(title, 17f, p.ink, 650), lp(0, WRAP, 1f).apply { leftMargin = u(12) })
        if (right != null) r.addView(right)
        place(parent, r, padX, padY, width - padX * 2, 26f)
    }

    private fun seeAll(click: () -> Unit): View = row().apply {
        addView(text("See all", 14f, p.link, 500))
        addView(icon(R.drawable.dh_arrow, 16f, 16f, p.link), lp(u(16), u(16)).apply { leftMargin = u(6) })
        setPadding(u(6), u(4), 0, u(4))
        background = ripple(8f)
        setOnClickListener { click() }
    }

    // ------------------------------------------------------------------ build

    private fun build(w: Int, h: Int) {
        builtW = w; builtH = h
        s = minOf(w / 1280f, h / 800f)
        ox = (w - 1280 * s) / 2f
        oy = (h - 800 * s) / 2f
        anims.forEach { it.cancel() }; anims.clear()
        (face?.parent as? ViewGroup)?.removeView(face)
        root.removeAllViews(); navItems.clear()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (p.dark) 0 else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        window.navigationBarColor = p.bgEnd

        root.addView(BackgroundView(this, p, s, ox, oy), FrameLayout.LayoutParams(MATCH, MATCH))
        buildSidebar()
        dashboard = FrameLayout(this)
        root.addView(dashboard, FrameLayout.LayoutParams(MATCH, MATCH))
        buildDashboard()
        buildStage()
        pageHost = FrameLayout(this).apply { visibility = View.GONE }
        root.addView(pageHost, FrameLayout.LayoutParams(MATCH, MATCH))
        buildDock()
        buildSearch()
        refreshSystem(); updateGreeting(); renderProjects(); renderStats()
        if (page != "home") showPage(page) else selectNav("home")
    }

    private fun buildSidebar() {
        val side = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(p.side); setStroke(1, p.sideStroke)
                cornerRadii = floatArrayOf(0f, 0f, 38 * s, 38 * s, 38 * s, 38 * s, 0f, 0f)
            }
        }
        val lpSide = FrameLayout.LayoutParams(u(140f) + ox.roundToInt(), MATCH)
        root.addView(side, lpSide)
        val logo = ImageView(this).apply { setImageResource(R.drawable.dh_logo); imageTintList = ColorStateList.valueOf(p.blue); contentDescription = "Dev Studio" }
        place(root, logo, 41f, 38f, 58f, 44f, origin = true)
        val items = listOf(
            Triple("home", "Home", R.drawable.dh_home), Triple("apps", "Apps", R.drawable.dh_apps),
            Triple("projects", "Projects", R.drawable.dh_projects), Triple("terminal", "Terminal", R.drawable.dh_terminal),
            Triple("settings", "Settings", R.drawable.dh_settings),
        )
        items.forEachIndexed { i, (key, label, res) ->
            val r = row().apply {
                setPadding(u(12), 0, u(8), 0)
                addView(icon(res, 22f, 22f, p.ink).apply { tag = "icon" })
                addView(text(label, 15f, p.ink, 500).apply { tag = "label"; maxLines = 1 }, lp(WRAP, WRAP).apply { leftMargin = u(10) })
                isClickable = true
                setOnClickListener { if (key == "settings") openSettings() else showPage(key) }
                contentDescription = label
            }
            navItems += key to r
            place(root, r, 10f, 112f + i * 58f, 120f, 50f, origin = true)
        }
        val moon = ImageView(this).apply {
            setImageResource(R.drawable.dh_moon); imageTintList = ColorStateList.valueOf(p.icon)
            setPadding(u(9), u(9), u(9), u(9)); background = ripple(14f)
            contentDescription = if (p.dark) "Light mode" else "Dark mode"
            setOnClickListener {
                prefs.edit().putBoolean("dark", !p.dark).apply()
                p = Palette(!p.dark); builtW = 0; build(root.width, root.height)
            }
        }
        place(root, moon, 24f, 730f, 44f, 44f, origin = true)
    }

    private fun selectNav(key: String) {
        for ((k, v) in navItems) {
            val active = k == key
            v.background = if (active) rounded(p.navActive, 16f) else ripple(16f)
            (v.findViewWithTag<ImageView>("icon"))?.imageTintList = ColorStateList.valueOf(if (active) p.navActiveText else p.ink)
            (v.findViewWithTag<TextView>("label"))?.apply {
                setTextColor(if (active) p.navActiveText else p.ink)
                typeface = Typeface.create(if (active) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            }
        }
    }

    private fun buildSearch() {
        val box = row().apply {
            background = rounded(if (p.dark) 0x1FFFFFFF else 0xE0FFFFFF.toInt(), 26f, if (p.dark) 0x26FFFFFF else 0xFFE9EEF8.toInt())
            elevation = u(6f).toFloat()
            setPadding(u(20), 0, u(10), 0)
        }
        box.addView(icon(R.drawable.dh_search, 21f, 21f, p.icon))
        search = EditText(this).apply {
            hint = "Search apps, files, projects, or commands…"
            setHintTextColor(p.faint); setTextColor(p.ink)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 15 * s)
            background = null; isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(u(14), 0, u(8), 0)
            contentDescription = "Search"
        }
        box.addView(search, lp(0, MATCH, 1f))
        box.addView(text("Ctrl + K", 13f, p.muted).apply {
            background = rounded(p.pill, 16f); setPadding(u(13), u(7), u(13), u(7))
        })
        place(root, box, 160f, 24f, 680f, 52f, origin = true)

        results = FrameLayout(this).apply { visibility = View.GONE; background = rounded(if (p.dark) 0xF2141B2E.toInt() else 0xF7FFFFFF.toInt(), 20f, p.cardStroke); elevation = u(14f).toFloat() }
        resultList = col().apply { setPadding(u(10), u(8), u(10), u(8)) }
        results.addView(ScrollView(this).apply { addView(resultList) }, FrameLayout.LayoutParams(MATCH, MATCH))
        place(root, results, 160f, 84f, 680f, 300f, origin = true)

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: Editable?) = renderResults(e?.toString().orEmpty())
        })
        search.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || enter) { submit(search.text.toString()); true } else false
        }
    }

    private fun buildDashboard() {
        val d = dashboard
        // welcome
        val welcome = card()
        welcome.addView(SwooshView(this, p.dark), FrameLayout.LayoutParams(u(330), MATCH, Gravity.END))
        val logoTile = FrameLayout(this).apply { background = rounded(if (p.dark) 0x1AFFFFFF else 0xFFF1F5FF.toInt(), 22f, if (p.dark) 0x26FFFFFF else 0xFFE6EDFB.toInt()) }
        logoTile.addView(ImageView(this).apply { setImageResource(R.drawable.dh_logo); imageTintList = ColorStateList.valueOf(p.blue) },
            FrameLayout.LayoutParams(u(58), u(44), Gravity.CENTER))
        place(welcome, logoTile, 30f, 27f, 92f, 82f)
        val texts = col()
        greetTitle = text("Good Evening, Developer!", 26f, p.ink, 650).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        greetSub = text("Build. Code. Create.", 17f, p.muted).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        texts.addView(greetTitle); texts.addView(greetSub, lp(WRAP, WRAP).apply { topMargin = u(8) })
        place(welcome, texts, 148f, 40f, 500f, 70f)
        place(d, welcome, 160f, 94f, 680f, 136f, origin = true)

        // system overview
        val sys = card()
        header(sys, R.drawable.dh_pulse, p.icon, "System Overview", 22f, 22f, 18f, 400f,
            icon(R.drawable.dh_chevron, 18f, 18f, p.icon).apply { setOnClickListener { safeStart(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) } })
        place(sys, View(this).apply { setBackgroundColor(p.divider) }, 22f, 58f, 356f, 1f)
        val ringColors = listOf(
            intArrayOf(0xFF1D86FF.toInt(), 0xFF7BC3FF.toInt()),
            intArrayOf(0xFF9AD0FF.toInt(), 0xFF4AA6FF.toInt()),
            intArrayOf(0xFF2FCF8C.toInt(), 0xFF7AA8FF.toInt(), 0xFFA77BFF.toInt()),
        )
        val ringIcons = listOf(R.drawable.dh_cpu, R.drawable.dh_ram, R.drawable.dh_db)
        val labels = listOf("CPU", "RAM", "Storage")
        for (i in 0..2) {
            val cx = 22f + 356f * (2 * i + 1) / 6f
            val ring = RingView(this, p, ringColors[i]); rings[i] = ring
            place(sys, ring, cx - 46f, 70f, 92f, 92f)
            val inner = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
            inner.addView(icon(ringIcons[i], 18f, 18f, if (p.dark) p.ink else null))
            val pct = text("–", 18f, p.ink, 700).apply { gravity = Gravity.CENTER }; ringText[i] = pct
            inner.addView(pct, lp(WRAP, WRAP).apply { topMargin = u(3) })
            place(sys, inner, cx - 40f, 95f, 80f, 44f)
            val l = text(labels[i], 14f, p.ink).apply { gravity = Gravity.CENTER }; ringLabel[i] = l
            place(sys, l, cx - 46f, 170f, 92f, 18f)
        }
        sys.setOnClickListener { safeStart(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
        place(d, sys, 860f, 24f, 400f, 206f, origin = true)

        // quick launch
        val quick = card()
        header(quick, R.drawable.dh_bolt, p.icon, "Quick Launch", 20f, 22f, 16f, 680f, seeAll { showPage("apps") })
        for (i in 0 until 7) {
            val cw = (636f - 60f) / 7f
            val x = 22f + i * (cw + 10f)
            place(quick, appTile(QUICK_ROLES[i], "quick$i", 76f, 74f, 13f), x, 52f, cw, 128f)
        }
        place(d, quick, 160f, 248f, 680f, 196f, origin = true)

        // recent projects
        val rec = card()
        header(rec, R.drawable.dh_folder_fill, p.icon, "Recent Projects", 21f, 22f, 16f, 400f, seeAll { showPage("projects") })
        projectsBox = col()
        place(rec, projectsBox, 22f, 50f, 356f, 140f)
        place(d, rec, 860f, 248f, 400f, 196f, origin = true)

        // tools
        val tools = card()
        header(tools, R.drawable.dh_bars, p.icon, "Tools & Utilities", 20f, 18f, 14f, 372f)
        val toolDefs = listOf(
            Triple("Task Manager", R.drawable.dh_task, { openTaskManager() }),
            Triple("Screenshot", R.drawable.dh_crop, { openScreenshots() }),
            Triple("File Manager", R.drawable.dh_folder_blue, { openByName("files") }),
            Triple("Downloads", R.drawable.dh_download, { safeStart(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); Unit }),
        )
        toolDefs.forEachIndexed { i, (label, res, act) ->
            val cw = (336f - 18f) / 4f
            val c = col().apply {
                gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; background = ripple(14f)
                setOnClickListener { act() }; contentDescription = label
            }
            val t = FrameLayout(this).apply { background = rounded(p.tile, 17f, p.tileStroke); elevation = u(2f).toFloat() }
            t.addView(ImageView(this).apply { setImageResource(res); if (p.dark && res == R.drawable.dh_crop) imageTintList = ColorStateList.valueOf(p.ink) },
                FrameLayout.LayoutParams(u(30), u(30), Gravity.CENTER))
            c.addView(t, lp(u(60), u(56)))
            c.addView(text(label, 12f, p.ink).apply { maxLines = 1; gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = u(7) })
            place(tools, c, 18f + i * (cw + 6f), 44f, cw, 96f)
        }
        place(d, tools, 160f, 462f, 372f, 152f, origin = true)

        // development stats
        val st = card()
        periodBtn = text(periodLabel(), 12f, if (p.dark) p.ink else 0xFF2B3550.toInt()).apply {
            background = rounded(p.pill, 16f); setPadding(u(12), u(6), u(26), u(6))
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
            setOnClickListener {
                val next = when (prefs.getString("period", "week")) { "week" -> "month"; "month" -> "today"; else -> "week" }
                prefs.edit().putString("period", next).apply()
                text = periodLabel(); refreshStats()
            }
        }
        val pillWrap = FrameLayout(this).apply {
            addView(periodBtn)
            addView(icon(R.drawable.dh_down, 12f, 12f, p.ink), FrameLayout.LayoutParams(u(12), u(12), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = u(10) })
        }
        header(st, R.drawable.dh_star, null, "Development Stats", 20f, 22f, 14f, 400f, pillWrap)
        val defs = listOf(R.drawable.dh_code to "Commits", R.drawable.dh_branch to "Branches", R.drawable.dh_rocket to "Deployments")
        defs.forEachIndexed { i, (res, label) ->
            val c = col().apply { gravity = Gravity.CENTER }
            c.addView(icon(res, 28f, 28f))
            val n = text("–", 20f, p.ink, 700); statNum[i] = n
            c.addView(n, lp(WRAP, WRAP).apply { topMargin = u(2) })
            c.addView(text(label, 13f, p.ink), lp(WRAP, WRAP).apply { topMargin = u(2) })
            place(st, c, 22f + i * 118.7f, 54f, 118.7f, 84f)
            if (i < 2) place(st, View(this).apply { setBackgroundColor(p.divider) }, 22f + (i + 1) * 118.7f, 58f, 1f, 76f)
        }
        st.setOnClickListener {
            if (prefs.getString("ghUser", "").isNullOrBlank()) openSettings() else { lastStatsAt = 0; refreshStats() }
        }
        place(d, st, 860f, 462f, 400f, 152f, origin = true)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildStage() {
        stage = FrameLayout(this)
        place(root, stage, 536f, 450f, 320f, 262f, origin = true)
        val pad = GlowView(this, p.dark); place(stage, pad, 20f, 192f, 280f, 70f)
        anims += ValueAnimator.ofFloat(.55f, 1f).apply {
            duration = 2000; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { pad.alpha = it.animatedValue as Float }; start()
        }
        place(stage, OrbitView(this, false, p.dark), 2f, 146f, 316f, 108f)

        val wv = face ?: createFace().also { face = it }
        stage.addView(wv, FrameLayout.LayoutParams(u(256), u(256)).apply { leftMargin = u(32) })
        place(stage, OrbitView(this, true, p.dark), 2f, 146f, 316f, 108f)
        val o1 = OrbView(this, Color.WHITE, 0xFF86C5FF.toInt()); place(stage, o1, 22f, 212f, 14f, 14f)
        val o2 = OrbView(this, 0xFFE6F2FF.toInt(), 0xFF6D8FFF.toInt()); place(stage, o2, 286f, 160f, 16f, 16f)
        for ((i, o) in listOf(o1, o2).withIndex()) anims += ValueAnimator.ofFloat(0f, -u(6f).toFloat()).apply {
            duration = 2250; startDelay = i * 900L; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { o.translationY = it.animatedValue as Float }; start()
        }
        // tap = talk, long press = next model, drag sideways = spin 360° (laughs 5 s later, then turns back)
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        val touch = View(this).apply {
            isClickable = true; contentDescription = "Assistant: tap to talk, drag to spin, long-press for the next model"
            var downX = 0f; var lastX = 0f; var dragging = false; var longDone = false
            val longPress = Runnable {
                longDone = true
                val cur = MODELS.indexOfFirst { it.first == prefs.getString("model", "girl") }.coerceAtLeast(0)
                val next = MODELS[(cur + 1) % MODELS.size]
                prefs.edit().putString("model", next.first).apply()
                face?.evaluateJavascript("setModel('${next.first}')", null)
                toast("ასისტენტი: ${next.second}")
            }
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX; lastX = e.rawX; dragging = false; longDone = false
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        ui.postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (!dragging && !longDone && kotlin.math.abs(e.rawX - downX) > slop) {
                            dragging = true; ui.removeCallbacks(longPress)
                            face?.evaluateJavascript("spinStart()", null)
                        }
                        if (dragging) {
                            val frac = (e.rawX - lastX) / v.width.coerceAtLeast(1)
                            lastX = e.rawX
                            face?.evaluateJavascript("spinBy($frac)", null)
                        }
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        ui.removeCallbacks(longPress)
                        if (dragging) face?.evaluateJavascript("spinEnd()", null)
                        else if (!longDone) { v.performClick(); onAssistantTap() }
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        ui.removeCallbacks(longPress)
                        if (dragging) face?.evaluateJavascript("spinEnd()", null)
                    }
                }
                true
            }
        }
        place(stage, touch, 32f, 0f, 256f, 256f)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createFace(): WebView {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        return WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
            }
            addJavascriptInterface(object {
                @JavascriptInterface fun ready(m: String) { ui.post { faceReady = true; if (prefs.getBoolean("lowPower", false)) faceLow(true) } }
                @JavascriptInterface fun error(msg: String) { ui.post { toast("ასისტენტი: $msg") } }
            }, "Android")
            val m = prefs.getString("model", "girl") ?: "girl"
            loadUrl("https://appassets.androidplatform.net/assets/assistant/assistant.html?m=$m")
        }
    }

    private fun faceState(st: String) { face?.evaluateJavascript("setState('$st')", null) }
    private fun faceLow(on: Boolean) { face?.evaluateJavascript("setLow($on)", null) }

    private fun buildDock() {
        val dock = row().apply {
            background = rounded(p.dock, 34f, if (p.dark) 0x26FFFFFF else 0xF2E5EBF8.toInt())
            elevation = u(12f).toFloat()
            setPadding(u(22), 0, u(22), 0)
        }
        fun btn(v: View, w: Float, desc: String, click: () -> Unit, long: (() -> Unit)? = null, active: Boolean = false): View {
            val f = FrameLayout(this).apply {
                background = if (active) rounded(p.dockActive, 14f) else ripple(14f)
                isClickable = true; contentDescription = desc
                setOnClickListener { click() }
                if (long != null) setOnLongClickListener { long(); true }
                addView(v, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            }
            dock.addView(f, lp(u(w), u(48f)).apply { if (dock.childCount > 0) leftMargin = u(18) })
            return f
        }
        btn(icon(R.drawable.dh_apps, 28f, 28f, p.icon), 48f, "All apps", { showPage("apps") })
        for (i in 0 until 5) {
            val slot = "dock$i"
            val app = slotApp(slot, DOCK_ROLES[i])
            val iv = ImageView(this).apply { layoutParams = FrameLayout.LayoutParams(u(34), u(34)) }
            setSlotIcon(iv, app, DOCK_ROLES[i])
            btn(iv, if (i == 3) 56f else 48f, app?.label ?: DOCK_ROLES[i].label,
                { val a = slotApp(slot, DOCK_ROLES[i]); if (a != null) launch(a) else pickApp(slot) },
                { pickApp(slot) }, active = i == 3)
        }
        btn(icon(R.drawable.dh_settings, 30f, 30f, p.icon), 48f, "Settings", { openSettings() })
        // centre horizontally: width = paddings + buttons + gaps
        val width = 44f + 48f * 6 + 56f + 18f * 6
        place(root, dock, 640f - width / 2f, 716f, width, 66f, origin = true)
    }

    // ------------------------------------------------------------------ app slots (quick launch & dock)

    data class Role(val label: String, val pkgs: List<String>, val glyph: Int, val generic: String? = null)

    private fun slotApp(slot: String, role: Role): App? {
        val saved = prefs.getString(slot, null)
        if (saved != null) apps.firstOrNull { it.pkg == saved }?.let { return it }
        for (pkg in role.pkgs) apps.firstOrNull { it.pkg == pkg }?.let { return it }
        return null
    }

    private fun setSlotIcon(iv: ImageView, app: App?, role: Role) {
        if (app != null) {
            try { iv.setImageDrawable(packageManager.getActivityIcon(android.content.ComponentName(app.pkg, app.cls))); return } catch (e: Exception) { }
        }
        iv.setImageResource(role.glyph)
    }

    private fun appTile(role: Role, slot: String, tw: Float, th: Float, labelSize: Float): View {
        val app = slotApp(slot, role)
        val c = col().apply {
            gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; background = ripple(18f)
            contentDescription = app?.label ?: role.label
            setOnClickListener { val a = slotApp(slot, role); if (a != null) launch(a) else pickApp(slot) }
            setOnLongClickListener { pickApp(slot); true }
        }
        val tile = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(p.tile, p.tile2)).apply {
                cornerRadius = 20 * s; setStroke(1, p.tileStroke)
            }
            elevation = u(3f).toFloat()
        }
        val iv = ImageView(this); setSlotIcon(iv, app, role)
        tile.addView(iv, FrameLayout.LayoutParams(u(if (app != null) 48f else 40f), u(if (app != null) 48f else 40f), Gravity.CENTER))
        c.addView(tile, lp(u(tw), u(th)))
        val name = role.label
        c.addView(text(name, labelSize, p.ink).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 0.95f) },
            lp(MATCH, WRAP).apply { topMargin = u(8) })
        return c
    }

    private fun pickApp(slot: String) {
        if (apps.isEmpty()) return
        val labels = (listOf("— ნაგულისხმევი —") + apps.map { it.label }).toTypedArray()
        AlertDialog.Builder(this, R.style.Theme_DevLauncher_Dialog)
            .setTitle("აირჩიე აპი")
            .setItems(labels) { _, which ->
                if (which == 0) prefs.edit().remove(slot).apply() else prefs.edit().putString(slot, apps[which - 1].pkg).apply()
                builtW = 0; build(root.width, root.height)
            }.show()
    }

    // ------------------------------------------------------------------ pages (Apps / Projects / Terminal)

    private fun showPage(key: String) {
        page = key
        selectNav(key)
        results.visibility = View.GONE
        if (key == "home") {
            pageHost.visibility = View.GONE; pageHost.removeAllViews()
            dashboard.visibility = View.VISIBLE; stage.visibility = View.VISIBLE
            face?.evaluateJavascript("pause(false)", null)
            termText = null; termScroll = null
            return
        }
        dashboard.visibility = View.GONE; stage.visibility = View.GONE
        face?.evaluateJavascript("pause(true)", null)
        pageHost.removeAllViews(); pageHost.visibility = View.VISIBLE
        val c = card()
        place(pageHost, c, 160f, 94f, 1100f, 600f, origin = true)
        when (key) {
            "apps" -> buildAppsPage(c)
            "projects" -> buildProjectsPage(c)
            "terminal" -> buildTerminalPage(c)
        }
    }

    private fun buildAppsPage(c: FrameLayout) {
        header(c, R.drawable.dh_apps, p.icon, "Apps  ·  ${apps.size}", 20f, 24f, 20f, 1100f,
            text("დიდხანს დააჭირე → Quick Launch / Dock", 12f, p.faint))
        val grid = GridView(this).apply {
            numColumns = 9; verticalSpacing = u(14); horizontalSpacing = u(8)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH; selector = ripple(16f)
            adapter = object : BaseAdapter() {
                override fun getCount() = apps.size
                override fun getItem(i: Int) = apps[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
                    val a = apps[i]
                    val v = (convert as? LinearLayout) ?: col().apply {
                        gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, u(4), 0, u(4))
                        addView(ImageView(this@MainActivity).apply { tag = "i" }, lp(u(52), u(52)))
                        addView(text("", 12f, p.ink).apply { tag = "t"; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER },
                            lp(MATCH, WRAP).apply { topMargin = u(6) })
                    }
                    val iv = v.findViewWithTag<ImageView>("i")
                    try { iv.setImageDrawable(packageManager.getActivityIcon(android.content.ComponentName(a.pkg, a.cls))) } catch (e: Exception) { iv.setImageResource(R.drawable.dh_g_code) }
                    v.findViewWithTag<TextView>("t").text = a.label
                    return v
                }
            }
            setOnItemClickListener { _, _, i, _ -> launch(apps[i]) }
            setOnItemLongClickListener { _, _, i, _ -> appMenu(apps[i]); true }
        }
        place(c, grid, 20f, 64f, 1060f, 520f)
    }

    private fun appMenu(a: App) {
        val slots = (0 until 7).map { "Quick Launch ${it + 1}" } + (0 until 5).map { "Dock ${it + 1}" } + listOf("აპის ინფორმაცია")
        AlertDialog.Builder(this, R.style.Theme_DevLauncher_Dialog)
            .setTitle(a.label)
            .setItems(slots.toTypedArray()) { _, w ->
                when {
                    w < 7 -> prefs.edit().putString("quick$w", a.pkg).apply()
                    w < 12 -> prefs.edit().putString("dock${w - 7}", a.pkg).apply()
                    else -> safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}")))
                }
                if (w < 12) { toast("დამაგრდა"); val keep = page; builtW = 0; build(root.width, root.height); showPage(keep) }
            }.show()
    }

    private fun buildProjectsPage(c: FrameLayout) {
        val refresh = text("განახლება", 14f, p.link, 500).apply { setPadding(u(8), u(4), u(8), u(4)); background = ripple(8f); setOnClickListener { refreshProjects() } }
        header(c, R.drawable.dh_folder_fill, p.icon, "Projects  ·  ~/projects", 21f, 24f, 20f, 1100f, refresh)
        val list = col()
        val box = ScrollView(this).apply { addView(list) }
        place(c, box, 24f, 64f, 1052f, 520f)
        if (projects.isEmpty()) {
            list.addView(text("პროექტები ვერ ვიპოვე. Termux-ში შექმენი საქაღალდე: mkdir -p ~/projects\n" +
                "(Termux-ში ასევე: echo \"allow-external-apps=true\" >> ~/.termux/termux.properties)", 14f, p.muted).apply { setLineSpacing(0f, 1.3f) })
        }
        for ((name, t) in projects) list.addView(projectRow(name, t, 44f, 16f) { openProject(name) })
    }

    private fun openProject(name: String) {
        showPage("terminal")
        runShell("cd ~/projects/$name")
        ui.postDelayed({ runShell("ls") }, 400)
    }

    private fun buildTerminalPage(c: FrameLayout) {
        header(c, R.drawable.dh_terminal, p.icon, "Terminal  ·  Termux", 20f, 24f, 20f, 1100f,
            text("Termux-ის სრულად გახსნა", 14f, p.link, 500).apply { setPadding(u(8), u(4), u(8), u(4)); background = ripple(8f); setOnClickListener { openByName("termux") } })
        val panel = FrameLayout(this).apply { background = rounded(p.terminalBg, 16f) }
        val tv = TextView(this).apply {
            typeface = Typeface.MONOSPACE; setTextSize(TypedValue.COMPLEX_UNIT_PX, 13.5f * s)
            setTextColor(0xFFD7DAE0.toInt()); setTextIsSelectable(true); setLineSpacing(0f, 1.25f)
            setPadding(u(18), u(14), u(18), u(14))
            text = if (termLog.isEmpty()) "Dev Studio terminal — ბრძანებები სრულდება Termux-ში.\n" else termLog
        }
        val sc = ScrollView(this).apply { addView(tv) }
        panel.addView(sc, FrameLayout.LayoutParams(MATCH, MATCH))
        place(c, panel, 24f, 64f, 1052f, 448f)
        termText = tv; termScroll = sc
        sc.post { sc.fullScroll(View.FOCUS_DOWN) }
        val inputRow = row().apply { background = rounded(p.pill, 14f); setPadding(u(16), 0, u(10), 0) }
        inputRow.addView(text(Termux.prettyPath(cwd) + " $", 14f, p.blue, 500).apply { typeface = Typeface.MONOSPACE; tag = "cwd" })
        val input = EditText(this).apply {
            background = null; isSingleLine = true; typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 14 * s); setTextColor(p.ink); setHintTextColor(p.faint)
            hint = "git status"; imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(u(10), 0, 0, 0)
            setOnEditorActionListener { v, _, _ -> val cmd = v.text.toString().trim(); v.text = ""; if (cmd.isNotEmpty()) runShell(cmd); true }
        }
        inputRow.addView(input, lp(0, MATCH, 1f))
        place(c, inputRow, 24f, 524f, 1052f, 52f)
        input.requestFocus()
    }

    private fun log(sx: String) {
        termLog.append(sx)
        if (termLog.length > 60_000) termLog.delete(0, termLog.length - 50_000)
        termText?.text = termLog
        termScroll?.post { termScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    // ------------------------------------------------------------------ search

    private fun renderResults(q: String) {
        resultList.removeAllViews()
        val t = q.trim()
        if (t.isEmpty()) { results.visibility = View.GONE; return }
        results.visibility = View.VISIBLE
        if (t.startsWith("$")) {
            resultList.addView(resultRow(null, "Termux-ში გაშვება:  ${t.removePrefix("$").trim()}", "Enter") { submit(t) }); return
        }
        if (t.startsWith("?")) {
            resultList.addView(resultRow(null, "ასისტენტს ჰკითხე:  ${t.removePrefix("?").trim()}", "Enter") { submit(t) }); return
        }
        val nq = t.lowercase(Locale.ROOT)
        val hits = apps.filter { it.label.lowercase(Locale.ROOT).contains(nq) || it.pkg.contains(nq) }
            .sortedBy { if (it.label.lowercase(Locale.ROOT).startsWith(nq)) 0 else 1 }.take(6)
        hits.forEach { a -> resultList.addView(resultRow(a, a.label, a.pkg) { launch(a); search.setText("") }) }
        projects.filter { it.first.lowercase(Locale.ROOT).contains(nq) }.take(3).forEach { (n, _) ->
            resultList.addView(resultRow(null, "📁  $n", "project") { search.setText(""); openProject(n) })
        }
        if (hits.isEmpty()) resultList.addView(resultRow(null, "ბრძანება ასისტენტისთვის:  $t", "Enter") { submit(t) })
    }

    private fun resultRow(a: App?, title: String, sub: String, click: () -> Unit): View = row().apply {
        setPadding(u(12), u(8), u(12), u(8)); background = ripple(12f); isClickable = true
        setOnClickListener { click() }
        if (a != null) {
            val iv = ImageView(this@MainActivity)
            try { iv.setImageDrawable(packageManager.getActivityIcon(android.content.ComponentName(a.pkg, a.cls))) } catch (e: Exception) { }
            addView(iv, lp(u(34), u(34)))
        }
        addView(text(title, 15f, p.ink, 500).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP, 1f).apply { leftMargin = u(14) })
        addView(text(sub, 12f, p.faint).apply { maxLines = 1 })
    }

    private fun submit(raw: String) {
        val t = raw.trim()
        if (t.isEmpty()) return
        search.setText(""); hideKeyboard()
        when {
            t.startsWith("$") -> { showPage("terminal"); runShell(t.removePrefix("$").trim()) }
            t.startsWith("?") -> assistant(t.removePrefix("?").trim())
            else -> {
                val nq = t.lowercase(Locale.ROOT)
                val hit = apps.firstOrNull { it.label.lowercase(Locale.ROOT).startsWith(nq) }
                    ?: apps.firstOrNull { it.label.lowercase(Locale.ROOT).contains(nq) }
                if (hit != null) launch(hit) else assistant(t)
            }
        }
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)
        search.clearFocus()
    }

    // ------------------------------------------------------------------ live data

    private fun updateGreeting() {
        if (!::greetTitle.isInitialized) return
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (h) { in 5..11 -> "Good Morning"; in 12..17 -> "Good Afternoon"; else -> "Good Evening" }
        val name = prefs.getString("name", "Developer").orEmpty().ifBlank { "Developer" }
        greetTitle.text = "$part, $name!"
    }

    /** Shows the assistant's words under the greeting for a few seconds. */
    private fun say(line: String, holdMs: Long = 7000) {
        if (!::greetSub.isInitialized) return
        greetSub.text = line
        greetSub.setTextColor(p.blue)
        subReset?.let { ui.removeCallbacks(it) }
        val r = Runnable { greetSub.text = "Build. Code. Create."; greetSub.setTextColor(p.muted) }
        subReset = r
        if (holdMs > 0) ui.postDelayed(r, holdMs)
    }

    private fun refreshSystem() {
        if (rings[0] == null) return
        io.execute {
            val cpu = cpuLoad()
            val mi = ActivityManager.MemoryInfo()
            (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            val ram = if (mi.totalMem > 0) ((mi.totalMem - mi.availMem) * 100 / mi.totalMem).toInt() else 0
            val stf = StatFs(Environment.getDataDirectory().path)
            val disk = if (stf.totalBytes > 0) ((stf.totalBytes - stf.availableBytes) * 100 / stf.totalBytes).toInt() else 0
            val bat = batteryPct()
            ui.post {
                val first = cpu ?: bat
                ringLabel[0]?.text = if (cpu != null) "CPU" else "Battery"
                val vals = intArrayOf(first, ram, disk)
                for (i in 0..2) { rings[i]?.pct = vals[i].toFloat(); ringText[i]?.text = "${vals[i]}%" }
            }
        }
    }

    /** Average current/max frequency over all cores (Android hides /proc/stat from apps). */
    private fun cpuLoad(): Int? {
        var sum = 0.0; var n = 0
        for (i in 0 until 16) {
            val dir = File("/sys/devices/system/cpu/cpu$i/cpufreq")
            if (!dir.exists()) continue
            try {
                val cur = File(dir, "scaling_cur_freq").readText().trim().toDouble()
                val mx = File(dir, "cpuinfo_max_freq").readText().trim().toDouble()
                if (mx > 0) { sum += cur / mx; n++ }
            } catch (e: Exception) { }
        }
        return if (n == 0) null else (sum / n * 100).roundToInt().coerceIn(1, 100)
    }

    private fun batteryPct(): Int {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (level >= 0 && scale > 0) level * 100 / scale else 0
    }

    private fun periodLabel() = when (prefs.getString("period", "week")) { "month" -> "This Month"; "today" -> "Today"; else -> "This Week" }

    private fun periodStart(): Long {
        val c = Calendar.getInstance()
        when (prefs.getString("period", "week")) {
            "today" -> { c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0) }
            "month" -> c.add(Calendar.DAY_OF_YEAR, -30)
            else -> c.add(Calendar.DAY_OF_YEAR, -7)
        }
        return c.timeInMillis
    }

    private fun renderStats() {
        val cached = prefs.getString("stats_" + prefs.getString("period", "week"), null)
        val parts = cached?.split(",")?.mapNotNull { it.toIntOrNull() }
        for (i in 0..2) statNum[i]?.text = parts?.getOrNull(i)?.toString() ?: "–"
    }

    private fun refreshStats() {
        val user = prefs.getString("ghUser", "").orEmpty()
        renderStats()
        if (user.isBlank() || !isOnline()) return
        lastStatsAt = System.currentTimeMillis()
        val token = prefs.getString("ghToken", "").orEmpty()
        val period = prefs.getString("period", "week") ?: "week"
        val since = periodStart()
        io.execute {
            val r = try { GitHub.stats(user, token, since) } catch (e: Exception) { null }
            ui.post {
                if (r != null) prefs.edit().putString("stats_$period", "${r.commits},${r.branches},${r.deployments}").apply()
                renderStats()
            }
        }
    }

    // projects come from Termux: ~/projects/<name>, newest first
    private fun refreshProjects() {
        if (!Termux.isInstalled(this)) return
        if (checkSelfPermission(Termux.PERMISSION) != PackageManager.PERMISSION_GRANTED) return
        val id = cmdId++
        pending[id] = "projects"
        try {
            Termux.run(this, "mkdir -p ~/projects; cd ~/projects && for d in */; do [ -d \"\$d\" ] && echo \"\$(stat -c %Y \"\$d\") \${d%/}\"; done | sort -rn | head -50", id)
        } catch (e: Exception) { pending.remove(id) }
    }

    private fun loadProjectsCache(): List<Pair<String, Long>> = try {
        val a = JSONArray(prefs.getString("projects", "[]"))
        (0 until a.length()).map { a.getJSONArray(it).let { x -> x.getString(0) to x.getLong(1) } }
    } catch (e: Exception) { emptyList() }

    private fun renderProjects() {
        if (!::projectsBox.isInitialized) return
        projectsBox.removeAllViews()
        if (projects.isEmpty()) {
            projectsBox.addView(text(if (Termux.isInstalled(this)) "შეეხე, რომ Termux-ს ნებართვა მისცე და ~/projects წაიკითხოს" else "Termux არ არის დაყენებული", 13f, p.muted).apply {
                setLineSpacing(0f, 1.3f); setPadding(0, u(10), 0, 0)
                setOnClickListener {
                    if (checkSelfPermission(Termux.PERMISSION) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Termux.PERMISSION), REQ_TERMUX)
                    else refreshProjects()
                }
            })
            return
        }
        projects.take(4).forEach { (n, t) -> projectsBox.addView(projectRow(n, t, 34f, 15f) { openProject(n) }) }
    }

    private fun projectRow(name: String, t: Long, h: Float, size: Float, click: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(View(this@MainActivity).apply { setBackgroundColor(p.divider) }, lp(MATCH, 1))
        val r = row().apply { background = ripple(8f); isClickable = true; setOnClickListener { click() } }
        r.addView(icon(R.drawable.dh_g_files, 22f, 18f))
        r.addView(text(name, size, p.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP, 1f).apply { leftMargin = u(16) })
        r.addView(text(ago(t * 1000), 13f, p.faint))
        addView(r, lp(MATCH, u(h) - 1))
    }

    private fun ago(ms: Long): String {
        val m = (System.currentTimeMillis() - ms) / 60_000
        return when {
            m < 1 -> "now"; m < 60 -> "${m}m ago"; m < 60 * 24 -> "${m / 60}h ago"
            m < 60 * 24 * 30 -> "${m / 1440}d ago"; else -> "${m / 43200}mo ago"
        }
    }

    // ------------------------------------------------------------------ termux

    private fun runShell(cmd: String) {
        if (cmd.isEmpty()) return
        if (!Termux.isInstalled(this)) { log("$ $cmd\nTermux დაყენებული არ არის (F-Droid ან GitHub).\n"); return }
        if (checkSelfPermission(Termux.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            waitingCmd = cmd; requestPermissions(arrayOf(Termux.PERMISSION), REQ_TERMUX); return
        }
        log("${Termux.prettyPath(cwd)} $ $cmd\n")
        val isCd = cmd == "cd" || cmd.startsWith("cd ")
        val script = if (isCd) "cd ${Termux.quote(cwd)} && cd ${cmd.removePrefix("cd").trim().ifEmpty { "~" }} && pwd"
        else "cd ${Termux.quote(cwd)} 2>/dev/null || cd ~; $cmd"
        val id = cmdId++
        pending[id] = if (isCd) "cd" else "shell"
        try { Termux.run(this, script, id) } catch (e: Exception) { pending.remove(id); log("ვერ გაეშვა: ${e.message}\n") }
    }

    private fun onTermuxResult(intent: Intent) {
        val id = intent.getIntExtra("id", -1)
        val kind = pending.remove(id) ?: "shell"
        val b = intent.getBundleExtra(Termux.RESULT_BUNDLE) ?: run { if (kind != "projects") log("Termux-მა პასუხი არ დააბრუნა\n"); return }
        val out = b.getString(Termux.STDOUT).orEmpty()
        val err = b.getString(Termux.STDERR).orEmpty()
        val code = b.getInt(Termux.EXIT_CODE, 0)
        val errMsg = b.getString(Termux.ERRMSG)
        if (kind == "projects") {
            if (code == 0) {
                projects = out.lines().mapNotNull { l -> val sp = l.trim().indexOf(' '); if (sp <= 0) null else l.substring(sp + 1).trim() to (l.substring(0, sp).toLongOrNull() ?: 0L) }
                prefs.edit().putString("projects", JSONArray(projects.map { JSONArray().put(it.first).put(it.second) }).toString()).apply()
                renderProjects()
                if (page == "projects") showPage("projects")
            }
            return
        }
        val sb = StringBuilder()
        if (!errMsg.isNullOrBlank()) {
            sb.append(errMsg.trim()).append('\n')
            if (errMsg.contains("allow-external-apps")) sb.append("Termux-ში გაუშვით:\necho \"allow-external-apps=true\" >> ~/.termux/termux.properties\n")
        }
        if (kind == "cd" && code == 0 && out.isNotBlank()) {
            cwd = out.trim().lines().last(); prefs.edit().putString("cwd", cwd).apply()
            (pageHost.findViewWithTag<TextView>("cwd"))?.text = Termux.prettyPath(cwd) + " $"
        } else if (out.isNotEmpty()) sb.append(out.take(8000).trimEnd()).append('\n')
        if (err.isNotEmpty()) sb.append(err.take(4000).trimEnd()).append('\n')
        if (code != 0) sb.append("[exit $code]\n")
        log(sb.toString())
    }

    // ------------------------------------------------------------------ assistant

    private fun onAssistantTap() {
        if (listening) { recognizer?.stopListening(); return }
        tts?.stop()
        startVoice()
    }

    private fun startVoice(preferOffline: Boolean = true) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { sayHello(); return }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { faceState("listen"); say("Listening…", 0) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { faceState("think") }
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) say("„$it“", 0) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onResults(b: Bundle?) {
                listening = false
                val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) { faceState("idle"); say("I didn't catch that.") } else assistant(text)
            }
            override fun onError(error: Int) {
                listening = false
                val offlineProblem = error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_SERVER || error == 12 || error == 13
                if (preferOffline && offlineProblem && isOnline()) { ui.post { startVoice(false) }; return }
                faceState("idle")
                say(when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that — tap me and try again."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice needs internet (or an offline English pack)."
                    else -> "Voice error ($error)."
                })
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Config.SPEECH_LANG)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        recognizer = r; listening = true
        faceState("listen")
        r.startListening(i)
    }

    private fun assistant(text: String) {
        if (text.isBlank()) return
        val a = Commands.parse(text)
        if (a is Action.Ask || a is Action.Help) {
            val low = text.lowercase(Locale.ROOT)
            if (listOf("hello", "hi", "hey", "გამარჯობა", "სალამი").any { low.startsWith(it) } || a is Action.Help) { sayHello(); return }
            val key = prefs.getString("apiKey", "").orEmpty()
            if (key.isBlank() || !isOnline()) { reply("I can open apps, tell the time, set alarms and more. For questions, add a Claude key in Settings."); return }
            faceState("think"); say("Thinking…", 0)
            io.execute {
                val ans = try { Claude.ask(key, prefs.getString("claudeModel", Config.CLAUDE_MODEL).orEmpty().ifBlank { Config.CLAUDE_MODEL }, listOf(Claude.Msg("user", text))) } catch (e: Exception) { "Sorry, that didn't work: ${e.message}" }
                ui.post { reply(ans) }
            }
            return
        }
        perform(a)
    }

    private fun perform(a: Action) {
        when (a) {
            is Action.Open -> openByName(a.name)
            Action.Battery -> reply("Battery is at ${batteryPct()} percent.")
            Action.Time -> reply("It's " + SimpleDateFormat("h:mm a", Locale.US).format(Date()) + ".")
            Action.Date -> reply("Today is " + SimpleDateFormat("EEEE, MMMM d", Locale.US).format(Date()) + ".")
            is Action.Alarm -> {
                val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.hour).putExtra(AlarmClock.EXTRA_MINUTES, a.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, a.hour); set(Calendar.MINUTE, a.minute) }
                reply(if (safeStart(i)) "Alarm set for ${SimpleDateFormat("h:mm a", Locale.US).format(cal.time)}." else "I couldn't set the alarm.")
            }
            is Action.Timer -> {
                val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, a.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                reply(if (safeStart(i)) "Timer started." else "I couldn't start the timer.")
            }
            is Action.Torch -> setTorch(a.on ?: !torchOn)
            is Action.Volume -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, when (a.dir) { 1 -> AudioManager.ADJUST_RAISE; -1 -> AudioManager.ADJUST_LOWER; else -> AudioManager.ADJUST_TOGGLE_MUTE }, AudioManager.FLAG_SHOW_UI)
                reply(when (a.dir) { 1 -> "Volume up."; -1 -> "Volume down."; else -> "Muted." }, speakIt = a.dir != 0)
            }
            is Action.Media -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, a.key)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, a.key))
                reply("Done.", speakIt = false)
            }
            is Action.SettingsPage -> {
                val i = when (a.kind) {
                    "wifi" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
                    "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
                    "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
                    else -> Intent(Settings.ACTION_SETTINGS)
                }
                reply(if (safeStart(i)) "Opening ${a.kind} settings." else "I couldn't open that.", speakIt = false)
            }
            is Action.Shell -> { showPage("terminal"); runShell(a.cmd); reply("Running it in Termux.", speakIt = false) }
            is Action.WebSearch -> reply(if (safeStart(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, a.query))) "Searching for ${a.query}." else "I couldn't open a browser.")
            else -> sayHello()
        }
    }

    private fun sayHello() {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (h) { in 5..11 -> "Good morning."; in 12..17 -> "Good afternoon."; in 18..22 -> "Good evening."; else -> "It's late." }
        reply("Hello! $part It's ${SimpleDateFormat("h:mm a", Locale.US).format(Date())}.")
    }

    private fun reply(text: String, speakIt: Boolean = true) {
        say(text)
        val t = tts
        if (speakIt && t != null && prefs.getBoolean("speak", true) && text.none { it in '\u10A0'..'\u10FF' }) {
            t.speak(text.take(400), TextToSpeech.QUEUE_FLUSH, null, "ans")
        } else {
            faceState("talk"); ui.postDelayed({ faceState("idle") }, 1800)
        }
    }

    private fun englishVoices(): List<Voice> = (tts?.voices ?: emptySet())
        .filter { it.locale.language == "en" && !it.isNetworkConnectionRequired }
        .sortedWith(compareBy<Voice>({ !isFemaleGuess(it.name) }, { it.locale.country != "US" }, { it.name }))

    private fun isFemaleGuess(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return listOf("smtf", "female", "-sfg", "-tpf", "-iob", "-tpc", "-cxx").any { n.contains(it) }
    }

    private fun applyVoice() {
        val t = tts ?: return
        t.setLanguage(Locale.US)
        val v = englishVoices().let { vs -> vs.firstOrNull { it.name == prefs.getString("voice", null) } ?: vs.firstOrNull() }
        if (v != null) t.setVoice(v)
        t.setPitch(1.05f)
    }

    private fun openVoicePicker() {
        val t = tts; val voices = englishVoices()
        if (t == null || voices.isEmpty()) { toast("ინგლისური ხმა ვერ ვიპოვე (Settings → Text-to-speech)"); return }
        var chosen = voices.indexOfFirst { it.name == prefs.getString("voice", null) }
        AlertDialog.Builder(this, R.style.Theme_DevLauncher_Dialog)
            .setTitle("ხმის არჩევა")
            .setSingleChoiceItems(voices.map { (if (isFemaleGuess(it.name)) "♀  " else "     ") + it.name }.toTypedArray(), chosen) { _, w ->
                chosen = w; t.setVoice(voices[w]); t.speak("Hi, I'm your assistant.", TextToSpeech.QUEUE_FLUSH, null, "test")
            }
            .setPositiveButton("შენახვა") { _, _ -> if (chosen >= 0) prefs.edit().putString("voice", voices[chosen].name).apply(); applyVoice() }
            .setNegativeButton("გაუქმება") { _, _ -> applyVoice() }
            .show()
    }

    // ------------------------------------------------------------------ settings

    private fun openSettings() {
        val box = col().apply { setPadding(dp(24), dp(8), dp(24), 0) }
        fun field(label: String, key: String, def: String, secret: Boolean = false): EditText {
            box.addView(TextView(this).apply { text = label; textSize = 12f; setTextColor(0xFF8B929C.toInt()); setPadding(0, dp(12), 0, 0) })
            val e = EditText(this).apply {
                setText(prefs.getString(key, def)); isSingleLine = true; textSize = 14f
                inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            box.addView(e); return e
        }
        val name = field("სახელი მისალმებისთვის", "name", "Developer")
        val gh = field("GitHub მომხმარებელი (Development Stats)", "ghUser", "")
        val ghToken = field("GitHub token (არასავალდებულო)", "ghToken", "", secret = true)
        val apiKey = field("Claude API გასაღები (არასავალდებულო, კითხვებისთვის)", "apiKey", "", secret = true)
        box.addView(TextView(this).apply { text = "ასისტენტი"; textSize = 12f; setTextColor(0xFF8B929C.toInt()); setPadding(0, dp(14), 0, dp(4)) })
        val group = android.widget.RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        val radios = MODELS.map { (key, label) -> android.widget.RadioButton(this).apply { text = label; id = View.generateViewId(); tag = key } }
        radios.forEach { group.addView(it) }
        group.check((radios.firstOrNull { it.tag == prefs.getString("model", "girl") } ?: radios[0]).id)
        box.addView(group)
        val speak = CheckBox(this).apply { text = "პასუხების ხმამაღლა წაკითხვა"; isChecked = prefs.getBoolean("speak", true) }
        val low = CheckBox(this).apply { text = "ენერგიის დაზოგვა (3D ასისტენტი 12 fps)"; isChecked = prefs.getBoolean("lowPower", false) }
        val dark = CheckBox(this).apply { text = "მუქი თემა"; isChecked = p.dark }
        box.addView(TextView(this).apply {
            text = "♀  ხმის არჩევა…"; textSize = 15f; setTextColor(0xFF1677F9.toInt()); setPadding(0, dp(14), 0, dp(6))
            setOnClickListener { openVoicePicker() }
        })
        box.addView(speak); box.addView(low); box.addView(dark)
        AlertDialog.Builder(this, R.style.Theme_DevLauncher_Dialog)
            .setTitle("Dev Studio ${Config.VERSION} · პარამეტრები")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("შენახვა") { _, _ ->
                val model = (radios.firstOrNull { it.id == group.checkedRadioButtonId }?.tag as? String) ?: "girl"
                prefs.edit()
                    .putString("name", name.text.toString().trim())
                    .putString("ghUser", gh.text.toString().trim())
                    .putString("ghToken", ghToken.text.toString().trim())
                    .putString("apiKey", apiKey.text.toString().trim())
                    .putString("model", model)
                    .putBoolean("speak", speak.isChecked)
                    .putBoolean("lowPower", low.isChecked)
                    .putBoolean("dark", dark.isChecked)
                    .apply()
                face?.evaluateJavascript("setModel('$model')", null)
                faceLow(low.isChecked)
                lastStatsAt = 0
                if (dark.isChecked != p.dark) { p = Palette(dark.isChecked); builtW = 0; build(root.width, root.height) }
                else { updateGreeting(); refreshStats() }
                toast("შენახულია")
            }
            .setNegativeButton("გაუქმება", null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    // ------------------------------------------------------------------ apps & intents

    private fun loadApps() {
        io.execute {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            val list = pm.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
                .sortedBy { it.label.lowercase(Locale.ROOT) }
            ui.post {
                val changed = list.map { it.pkg } != apps.map { it.pkg }
                apps = list
                if (changed && builtW > 0) { val keep = page; builtW = 0; build(root.width, root.height); if (keep != "home") showPage(keep) }
            }
        }
    }

    private fun launch(app: App) {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(app.pkg, app.cls)
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (safeStart(i)) return
        val f = packageManager.getLaunchIntentForPackage(app.pkg)
        if (f != null && safeStart(f)) return
        toast("ვერ გაიხსნა: ${app.label}")
    }

    private fun safeStart(intent: Intent): Boolean = try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }

    private fun findApp(query: String): App? {
        val q = query.lowercase(Locale.ROOT).trim()
        if (q.isEmpty()) return null
        return apps.firstOrNull { it.label.lowercase(Locale.ROOT) == q }
            ?: apps.firstOrNull { it.label.lowercase(Locale.ROOT).startsWith(q) }
            ?: apps.firstOrNull { it.label.lowercase(Locale.ROOT).contains(q) }
            ?: apps.firstOrNull { (Config.SHORT_NAMES[it.pkg] ?: "") == q }
    }

    private fun openByName(name: String) {
        val ok = when (Commands.generic[name] ?: name) {
            "camera" -> safeStart(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "browser" -> safeStart(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))
            "files" -> (Build.VERSION.SDK_INT >= 29 && safeStart(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_FILES))) ||
                findApp("my files")?.let { launch(it); true } == true || findApp("files")?.let { launch(it); true } == true
            "settings" -> safeStart(Intent(Settings.ACTION_SETTINGS))
            "clock" -> safeStart(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            else -> false
        }
        if (ok) return
        val app = findApp(name)
        if (app != null) { launch(app); reply("Opening ${app.label}.", speakIt = false) } else reply("I couldn't find an app called $name.")
    }

    private fun openTaskManager() {
        val dc = apps.firstOrNull { it.pkg == "com.samsung.android.lool" }
        if (dc != null) launch(dc) else safeStart(Intent(Settings.ACTION_APPLICATION_SETTINGS))
    }

    private fun openScreenshots() {
        val gallery = apps.firstOrNull { it.pkg == "com.sec.android.gallery3d" }
        if (gallery != null) { launch(gallery); return }
        if (!safeStart(Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI))) toast("გალერეა ვერ ვიპოვე")
    }

    private fun setTorch(on: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (id == null) { reply("This tablet has no flashlight."); return }
            cm.setTorchMode(id, on); torchOn = on
            reply(if (on) "Flashlight on." else "Flashlight off.", speakIt = false)
        } catch (e: Exception) { reply("I couldn't switch the flashlight.") }
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        /** 3D assistants in assets/assistant/<key>/ — long-press the assistant to cycle. */
        private val MODELS = listOf("girl" to "Casual girl", "char" to "Character", "gang" to "Gangsta girl", "skel" to "Skeleton")
        private const val REQ_TERMUX = 2
        private const val REQ_MIC = 4

        // default app for each Quick Launch tile (first installed package wins; long-press to change)
        private val QUICK_ROLES = listOf(
            Role("VS Code", listOf("com.foxdebug.acode", "com.foxdebug.acodefree", "io.spck", "com.aide.ui", "com.rhmsoft.code"), R.drawable.dh_g_code),
            Role("GitHub", listOf("com.github.android"), R.drawable.dh_g_git),
            Role("Terminal", listOf("com.termux"), R.drawable.dh_g_term),
            Role("Android Studio", listOf("com.itsaky.androidide", "com.aide.ui"), R.drawable.dh_g_ide),
            Role("Chrome", listOf("com.android.chrome", "com.sec.android.app.sbrowser"), R.drawable.dh_g_web),
            Role("Files", listOf("com.sec.android.app.myfiles", "com.google.android.documentsui", "com.android.documentsui"), R.drawable.dh_g_files),
            Role("Settings", listOf("com.android.settings"), R.drawable.dh_g_settings),
        )
        private val DOCK_ROLES = listOf(QUICK_ROLES[0], QUICK_ROLES[1], QUICK_ROLES[4], QUICK_ROLES[5], QUICK_ROLES[2])
    }
}
