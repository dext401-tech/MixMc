package com.mc.mixmc

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

class MainActivity : Activity() {

    lateinit var client: XAirClient
    lateinit var engine: FeedbackEngine
    lateinit var mixer: MixerView

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences

    val isTablet: Boolean get() = resources.configuration.smallestScreenWidthDp >= 600
    private val dp: Float get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    private val cBtn = Color.parseColor("#262B35")
    private val cSel = Color.parseColor("#3A4150")
    private val cMuted = Color.parseColor("#8A93A6")
    private val cOrange = Color.parseColor("#FF8C00")
    private val cRed = Color.parseColor("#FF3B3B")
    private val cGreen = Color.parseColor("#3DDC84")
    // Tema de la vista de canal: acento y tinte tenue con el color del canal
    private var ovAcc = cGreen
    private var ovMix = 0f
    private fun tint(base: Int, c: Int, a: Float): Int = Color.rgb(
        (Color.red(base) * (1 - a) + Color.red(c) * a).toInt(),
        (Color.green(base) * (1 - a) + Color.green(c) * a).toInt(),
        (Color.blue(base) * (1 - a) + Color.blue(c) * a).toInt())
    private fun onAcc(): Int {
        val l = 0.299 * Color.red(ovAcc) + 0.587 * Color.green(ovAcc) + 0.114 * Color.blue(ovAcc)
        return if (l > 140) Color.BLACK else Color.WHITE
    }

    private lateinit var statusView: TextView
    private lateinit var agChip: TextView

    private fun updateAutoGateChip() {
        val any = AutoGate.anyAuto()
        agChip.visibility = if (any) View.VISIBLE else View.GONE
        if (any) {
            agChip.text = if (AutoGate.playing) "♪ TOCANDO" else "🎤 HABLANDO"
            setChip(agChip, if (AutoGate.playing) 0xFF214A34.toInt() else 0xFF4A3E14.toInt(), Color.WHITE)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Ajustes del detector del gate automatico, con niveles en vivo. */
    private fun showAutoGateDetector() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(8)) }
        box.addView(label("La banda está tocando cuando al menos estos canales pegan en la zona:", 14f, Color.WHITE))
        segRow(box, listOf("2", "3", "4", "5", "6").map { "$it canales" }, { AutoGate.minCount == it + 2 }) { AutoGate.minCount = it + 2; AutoGate.save() }
        box.addView(label("Nivel a partir del cual cuenta como tocando:", 13f, cMuted))
        val lows = floatArrayOf(-24f, -21f, -18f, -15f, -12f)
        segRow(box, lows.map { "${it.toInt()} dB" }, { AutoGate.lowDb == lows[it] }) { AutoGate.lowDb = lows[it]; AutoGate.save() }
        box.addView(label("Regresa a HABLANDO después de:", 13f, cMuted))
        val holds = floatArrayOf(2f, 4f, 6f, 8f, 12f)
        segRow(box, holds.map { "${it.toInt()} s" }, { AutoGate.holdSec == holds[it] }) { AutoGate.holdSec = holds[it]; AutoGate.save() }
        box.addView(label("CANALES QUE CUENTAN COMO INSTRUMENTO (toca para quitar o poner):", 12f, cMuted))
        val ticks = ArrayList<() -> Unit>()
        for (s in Mix.strips.filter { it.kind == Kind.CH }) {
            val r = row().apply { setPadding(px(6), px(4), px(6), px(4)) }
            val name = label("", 15f, Color.WHITE)
            r.addView(name, LinearLayout.LayoutParams(px(200), ViewGroup.LayoutParams.WRAP_CONTENT))
            val bar = object : View(this) {
                val pp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                val sm = MeterSmoother()
                override fun onDraw(c: android.graphics.Canvas) {
                    MeterStyle.drawHorizontal(c, pp, 0f, height * 0.2f, width.toFloat(), height * 0.8f, sm.step(s.meter), s.peakHold, dp)
                    val x = width * ((AutoGate.lowDb + 60f) / 60f)
                    pp.color = cGreen; pp.strokeWidth = 2 * dp; c.drawLine(x, 0f, x, height.toFloat(), pp)
                    if (sm.animating) postInvalidateOnAnimation()
                }
            }
            r.addView(bar, LinearLayout.LayoutParams(0, px(26), 1f))
            fun paint() {
                val auto = AutoGate.isAuto(s); val inst = AutoGate.isInstrument(s)
                name.text = (if (auto) "AUTO  " else if (inst) "☑  " else "☐  ") + s.display
                name.setTextColor(if (auto) Color.parseColor("#F5C828") else if (inst) Color.WHITE else cMuted)
            }
            r.setOnClickListener { if (!AutoGate.isAuto(s)) { AutoGate.setInstrument(s, !AutoGate.isInstrument(s)); paint() } }
            paint(); ticks.add { bar.invalidate() }
            box.addView(r)
        }
        val sv = ScrollView(this).apply { addView(box) }
        val d = dlg().setTitle("Gate automático · detector").setView(sv).setPositiveButton("Listo", null).show()
        val tk = object : Runnable { override fun run() { if (d.isShowing) { for (t in ticks) t(); ui.postDelayed(this, 100) } } }
        ui.post(tk)
    }
    private lateinit var rackUi: FxRackUi
    private lateinit var settingsLayer: FrameLayout
    private lateinit var editLayer: FrameLayout
    private lateinit var routingUi: RoutingUi
    private val editSel = LinkedHashSet<Int>()
    private var editMulti = false
    private var faderWin: View? = null
    private var faderWinRefresh: (() -> Unit)? = null
    private var settingsTab = 0
    private val mixButtons = ArrayList<TextView>()
    private lateinit var tabBar: LinearLayout
    private lateinit var lockBtn: TextView
    private lateinit var panel: FrameLayout
    private lateinit var panelContent: LinearLayout
    private lateinit var banner: TextView

    private var panelKind = 0 // 0 nada, 1 canal, 2 diagnostico
    private var panelStrip: Strip? = null
    private var panelEq: EqView? = null
    private val fast = ArrayList<() -> Unit>()
    private val slow = ArrayList<() -> Unit>()

    private var wasConnected = false
    private var consoleName = ""
    private var lastMeterTime = 0L
    private var refreshPending = false
    private var tickCount = 0
    private val found = LinkedHashMap<String, String>()
    private var onFoundChanged: (() -> Unit)? = null

    data class Tab(val name: String, val ids: List<Int>?, val scrollTo: Int, val custom: Boolean,
                   val from: Int = -1, val to: Int = -1, val key: String? = null)

    private val tabs = ArrayList<Tab>()
    private var currentTab = 0
    private val tabViews = ArrayList<TextView>()

    // ---------------------------------------------------------------- Ciclo de vida

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("mixmc", MODE_PRIVATE)

        client = XAirClient { m, addr -> ui.post { onOsc(m, addr) } }
        engine = FeedbackEngine(client) { e -> onFeedback(e) }
        engine.rtaOffset = prefs.getInt("rtaOffset", 0)
        engine.rtaAddr = prefs.getString("rtaAddr", "/-stat/rtasource") ?: "/-stat/rtasource"
        engine.thresholdDb = prefs.getFloat("thr", 15f)
        engine.holdMs = prefs.getFloat("hold", 1000f)
        Mix.zoneLo = prefs.getFloat("zoneLo", -18f)
        Mix.zoneHi = prefs.getFloat("zoneHi", -12f)
        Mix.peakHoldMs = prefs.getInt("peakHoldS", 7) * 1000L
        AutoGate.load(prefs)
        AutoGate.send = { a, v -> client.send(a, v) }
        Mix.fineFactor = prefs.getFloat("fineFactor", 4f)
        Mix.ovTint = prefs.getFloat("ovTint", 0.11f)
        Mix.iconScale = prefs.getFloat(if (isTablet) "iconScale_t" else "iconScale_p", if (isTablet) 1.5f else 1f)
        Mix.muteLock = prefs.getBoolean("muteLock", false)
        Mix.fineMode = prefs.getBoolean("fineMode", false)
        for (st in Mix.strips) {
            st.icon = prefs.getString("icon_${st.id}", null) ?: Mix.defaultIcon(st)
            st.appColor = prefs.getInt("col_${st.id}", -1)
        }
        engine.overDb = prefs.getFloat("overDb", 6f)
        (prefs.getString("fbExclude", "") ?: "").split(",").mapNotNull { it.toIntOrNull() }.forEach { engine.excluded.add(it) }

        Icons.init(this)
        buildUi()
        client.start()
        engine.applyConfig()

        val ip = prefs.getString("ip", null)
        if (ip != null) {
            connect(ip)
        } else {
            discover()
            ui.postDelayed({
                if (client.host == null) {
                    if (found.size == 1) connect(found.keys.first()) else showConnectDialog()
                }
            }, 1500)
        }
        ui.post(ticker)
        ui.postDelayed({ checkUpdate(true) }, 4000)
    }

    override fun onResume() {
        super.onResume()
        val f = pendingInstall
        if (f != null && f.exists() && canInstall()) { pendingInstall = null; askInstall(f, pendingBuild) }
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        client.stop()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (settingsLayer.visibility == View.VISIBLE) { closeSettings(); return }
        if (editLayer.visibility == View.VISIBLE) { closeEditor(); return }
        if (routingUi.isOpen) { routingUi.close(); return }
        if (faderWin != null) { closeFaderWin(); return }
        if (rackUi.isOpen) { rackUi.back(); return }
        if (panelKind != 0) closePanel()
        else if (valueBar != null) closeValueBar()
        else if (ovStrip != null && ovTab == 4 && prefs.getBoolean("eqFull", false)) {
            prefs.edit().putBoolean("eqFull", false).apply(); ovStrip?.let { buildOverview(it) }
        }
        else if (ovStrip != null) closeOverview()
        else super.onBackPressed()
    }

    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            engine.tick(now)
            if (client.connected && AutoGate.tick(now)) {
                refreshOverview()
                toast(if (AutoGate.playing) "♪ Banda tocando: gate de voces arriba" else "🎤 Hablando: gate de voces abajo")
            }
            tickCount++
            if (tickCount % 5 == 0) updateAutoGateChip()
            // Sin conexion: busca la consola cada 3 s por si cambio de IP o de red
            if (tickCount % 30 == 0 && !client.connected) {
                client.discover(subnetBroadcast())
                client.host?.let { client.send("/xinfo") }
            }
            if (tickCount % 5 == 0) {
                updateStatus()
                updateTabAlerts()
                if (panelKind != 0) refreshPanel(tickCount % 10 == 0)
                refreshOverview()
            }
            ui.postDelayed(this, 100)
        }
    }

    // ---------------------------------------------------------------- Helpers de UI

    private fun roundBg(color: Int, radiusDp: Int = 10): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radiusDp * dp }

    private fun boxBg(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
            tint(0xFF1C2029.toInt(), ovAcc, ovMix), tint(0xFF13161C.toInt(), ovAcc, ovMix * 0.8f))).apply {
            cornerRadius = 12 * dp
            setStroke(px(1), tint(0xFF272C36.toInt(), ovAcc, ovMix * 1.6f))
        }

    fun chip(text: String, bg: Int = cBtn, fg: Int = Color.WHITE, onClick: (() -> Unit)? = null): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(fg)
        tv.textSize = 14f
        tv.gravity = Gravity.CENTER
        tv.setPadding(px(12), px(8), px(12), px(8))
        tv.background = roundBg(bg)
        tv.setSingleLine(true)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(px(3), px(3), px(3), px(3))
        tv.layoutParams = lp
        if (onClick != null) tv.setOnClickListener { onClick() }
        return tv
    }

    private fun setChip(tv: TextView, bg: Int, fg: Int) {
        tv.background = roundBg(bg)
        tv.setTextColor(fg)
    }

    private fun label(text: String, size: Float = 13f, color: Int = cMuted): TextView =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            setPadding(px(4), px(4), px(4), px(4))
        }

    private fun section(title: String): TextView {
        val t = TextView(this)
        t.text = title
        t.textSize = 15f
        t.setTypeface(null, Typeface.BOLD)
        t.setTextColor(mixer.accentFor(Mix.mode))
        t.setPadding(px(4), px(16), px(4), px(4))
        panelContent.addView(t)
        return t
    }

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun valueBox(): TextView = TextView(this).apply {
        textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        minWidth = px(96)
        setPadding(px(6), px(4), px(6), px(4))
    }

    private fun dlg() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /** Fila: etiqueta, botones de paso y valor. */
    private fun stepper(title: String, value: () -> String, steps: List<Pair<String, () -> Unit>>, parent: LinearLayout = panelContent) {
        val r = row()
        r.addView(label(title, 14f, Color.WHITE), LinearLayout.LayoutParams(px(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        val half = steps.size / 2
        val v = valueBox()
        for ((i, s) in steps.withIndex()) {
            if (i == half) r.addView(v)
            r.addView(chip(s.first) { s.second(); refreshPanel(false) })
        }
        if (steps.size == half) r.addView(v)
        v.text = value()
        fast.add { v.text = value() }
        parent.addView(r)
    }

    // ---------------------------------------------------------------- Construccion de la pantalla

    private fun buildUi() {
        val root = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Barra de arriba: conexion, capas (pestañas) y utilidades
        val top = row().apply { setPadding(px(4), px(2), px(4), 0) }
        statusView = chip("● Conectar") { showConnectDialog() }
        top.addView(statusView)
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tabBar = row().apply { setPadding(px(2), 0, px(2), 0) }
        tabScroll.addView(tabBar)
        top.addView(tabScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val lbl = isTablet
        fun tb(kind: String, name: String, f: () -> Unit) = TopBtn(this, kind, name, lbl).apply { setOnClickListener { f() } }
        val tlp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(3) } }
        top.addView(tb("picos", "Picos") { for (st in Mix.strips) st.resetPeak(); mixer.invalidate(); refreshOverview() }, tlp())
        agChip = chip("♪") { toast("Gate automático: ${AutoGate.hotCount} canales tocando (se necesitan ${AutoGate.minCount})") }
        agChip.visibility = View.GONE
        top.addView(agChip, tlp())
        lockBtn = chip("🔓") { toggleLock() }
        top.addView(lockBtn, tlp())
        top.addView(tb("fx", "FX") { rackUi.open() }, tlp())
        top.addView(tb("escenas", "Escenas") { showScenes() }, tlp())
        top.addView(tb("ruteo", "Ruteo") { routingUi.open() }, tlp())
        top.addView(tb("feedback", "Feedback") { openDiag() }, tlp())
        top.addView(tb("ajustes", if (lbl) "Ajustes" else "") { showSettings() }, tlp())
        col.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Canales + panel derecho de botones
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        mixer = MixerView(this, this)
        mixer.scrollLock = prefs.getBoolean("scrollLock", false)
        body.addView(mixer, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        body.addView(buildSidePanel(), LinearLayout.LayoutParams(px(if (isTablet) 210 else 156), ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        panel = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#F5101318"))
            elevation = 12 * dp
            isClickable = true
        }
        val sv = ScrollView(this)
        panelContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(10), px(14), px(30))
        }
        sv.addView(panelContent)
        panel.addView(sv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val pw = if (isTablet) (resources.displayMetrics.widthPixels * 0.5f).toInt() else ViewGroup.LayoutParams.MATCH_PARENT
        overview = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0F1115"))
            elevation = 10 * dp
            isClickable = true
        }
        root.addView(overview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val rackLayer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0D0F13"))
            elevation = 12 * dp
            isClickable = true
        }
        root.addView(rackLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        settingsLayer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0D0F13"))
            elevation = 14 * dp
            isClickable = true
        }
        root.addView(settingsLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        editLayer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0D0F13"))
            elevation = 14 * dp
            isClickable = true
        }
        root.addView(editLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val routeLayer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0D0F13"))
            elevation = 14 * dp
            isClickable = true
        }
        root.addView(routeLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        routingUi = RoutingUi(this, routeLayer, { a, v -> Mix.cache[a] = v; client.send(a, v) },
            { l -> client.queryBatch(l) }, { ms, f -> ui.postDelayed({ f() }, ms) })
        rackUi = FxRackUi(this, rackLayer, { a, v -> Mix.cache[a] = v; client.send(a, v) },
            { l -> client.queryBatch(l) }, { ms, f -> ui.postDelayed({ f() }, ms) })
        root.addView(panel, FrameLayout.LayoutParams(pw, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

        banner = TextView(this).apply {
            visibility = View.GONE
            setTextColor(Color.BLACK)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            background = roundBg(cOrange, 10)
            setPadding(px(16), px(10), px(16), px(10))
            elevation = 16 * dp
            setOnClickListener {
                val s = tag as? Strip
                visibility = View.GONE
                if (s != null) { revealStrip(s); openStrip(s) }
            }
            setOnLongClickListener {
                engine.events.firstOrNull()?.let { engine.dismiss(it) }
                visibility = View.GONE
                toast("Marcado como \"No es feedback\"")
                mixer.invalidate()
                true
            }
        }
        root.addView(banner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = px(56) })

        setContentView(root)
        loadTabs()
        rebuildTabs()
        refreshMixButtons()
    }

    private val muteGrpChips = ArrayList<TextView>()
    private lateinit var fbBtn: TextView
    private lateinit var muteLockBtn: TextView
    private lateinit var fineBtn: TextView

    private fun panelBtn(text: String, onClick: () -> Unit): TextView {
        val tv = chip(text, onClick = onClick)
        tv.setSingleLine(false)
        tv.maxLines = 2
        tv.textSize = 13f
        tv.setPadding(px(2), px(2), px(2), px(2))
        tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
        return tv
    }

    /** Panel derecho estilo Mixing Station: mute groups, utilidades, LR, monitores, FX y GAIN. */
    private fun buildSidePanel(): View {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(3), px(3), px(4), px(3))
        }
        fun prow(weight: Float = 1f): LinearLayout {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            p.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight))
            return r
        }
        // Mute groups
        val mg = prow(0.85f)
        for (n in 1..4) {
            val b = panelBtn("$n") {
                if (mixer.locked) return@panelBtn
                val nv = !Mix.muteGrp[n - 1]
                Mix.muteGrp[n - 1] = nv
                sendI("/config/mute/$n", if (nv) 1 else 0)
                refreshMuteGroups()
            }
            b.textSize = 16f
            muteGrpChips.add(b); mg.addView(b)
        }
        // Utilidades
        val ut = prow(0.85f)
        fbBtn = panelBtn("fb") { engine.setEnabled(!engine.enabled); refreshMixButtons() }
        muteLockBtn = panelBtn("mute\nlock") {
            Mix.muteLock = !Mix.muteLock
            prefs.edit().putBoolean("muteLock", Mix.muteLock).apply()
            refreshMixButtons()
        }
        fineBtn = panelBtn("Fino") {
            Mix.fineMode = !Mix.fineMode
            prefs.edit().putBoolean("fineMode", Mix.fineMode).apply()
            refreshMixButtons()
        }
        ut.addView(fbBtn); ut.addView(muteLockBtn); ut.addView(fineBtn)
        // Mezclas: LR, MON 1-6, FX 1-4 y GAIN (mismo orden de indices que setMode)
        val btns: List<TextView> = (0..11).map { m ->
            val b = panelBtn(if (m == 11) "GAIN" else Mix.mixShort(m)) { if (!mixer.locked) setMode(m) }
            if (m in 1..10) b.setOnLongClickListener { if (!mixer.locked) renameMix(m); true }
            b
        }
        mixButtons.addAll(btns)
        prow().addView(btns[0])
        for (k in 0..2) { val r = prow(); r.addView(btns[1 + k * 2]); r.addView(btns[2 + k * 2]) }
        for (k in 0..1) { val r = prow(); r.addView(btns[7 + k * 2]); r.addView(btns[8 + k * 2]) }
        prow().addView(btns[11])
        return p
    }

    private fun refreshMuteGroups() {
        for ((i, c) in muteGrpChips.withIndex()) {
            if (Mix.muteGrp[i]) setChip(c, Color.parseColor("#E53935"), Color.WHITE) else setChip(c, cBtn, cMuted)
        }
    }

    private fun refreshMixButtons() {
        refreshMuteGroups()
        if (this::fbBtn.isInitialized) {
            setChip(fbBtn, if (engine.enabled) Color.parseColor("#1F3A8A") else cBtn, if (engine.enabled) Color.WHITE else cMuted)
            fbBtn.text = if (engine.enabled) "fb\nON" else "fb\nOFF"
            setChip(muteLockBtn, if (Mix.muteLock) Color.parseColor("#3F7BFF") else cBtn, if (Mix.muteLock) Color.WHITE else cMuted)
            setChip(fineBtn, if (Mix.fineMode) Color.parseColor("#2E5C3C") else cBtn, if (Mix.fineMode) Color.WHITE else cMuted)
            fineBtn.text = if (Mix.fineMode) "Fino\nON" else "Fino\nOFF"
        }
        for ((m, b) in mixButtons.withIndex()) {
            if (m == 11) {
                b.text = "GAIN"
                if (Mix.gainMode) setChip(b, Color.parseColor("#FF9A2E"), Color.BLACK) else setChip(b, Color.parseColor("#3A2A18"), Color.parseColor("#FFB766"))
                continue
            }
            val name = when {
                m == 0 -> ""
                m <= 6 -> Mix.busName[m - 1]
                else -> Mix.fxName[m - 7]
            }
            b.text = if (name.isNotBlank()) "${Mix.mixShort(m)}\n$name" else Mix.mixShort(m)
            if (!Mix.gainMode && m == Mix.mode) setChip(b, mixer.accentFor(m), Color.BLACK) else setChip(b, cBtn, Color.WHITE)
        }
    }

    private fun setMode(m: Int) {
        if (m == 11) {
            Mix.gainMode = true
            Mix.mode = 0
            toast("Modo GAIN: los faders controlan la ganancia de entrada")
        } else {
            Mix.gainMode = false
            Mix.mode = m
        }
        applyVisible()
        refreshMixButtons()
        mixer.invalidate()
        if (panelKind == 1) panelStrip?.let { buildStripPanel(it) }
    }

    private fun toggleLock() {
        mixer.locked = !mixer.locked
        lockBtn.text = if (mixer.locked) "🔒" else "🔓"
        setChip(lockBtn, if (mixer.locked) cRed else cBtn, Color.WHITE)
        mixer.invalidate()
    }

    private fun renameMix(m: Int) {
        val cur = if (m <= 6) Mix.busName[m - 1] else Mix.fxName[m - 7]
        val et = EditText(this).apply { setText(cur); setSingleLine(); hint = "Ej. Voz, Acordeón, Bata" }
        dlg().setTitle("Nombre de ${Mix.mixShort(m)}")
            .setView(et)
            .setPositiveButton("Guardar") { _, _ ->
                val n = et.text.toString().trim().take(12)
                if (m <= 6) { Mix.busName[m - 1] = n; sendS("/bus/$m/config/name", n) }
                else { Mix.fxName[m - 7] = n; sendS("/fxsend/${m - 6}/config/name", n) }
                refreshMixButtons(); mixer.invalidate()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------------------------------------------------------- Pestañas

    private fun tabStripIds(t: Tab): List<Int> = when {
        t.ids != null -> t.ids
        t.from >= 0 -> (t.from..t.to).toList()
        else -> (0..20).toList()
    }

    private fun rangeName(f: Int, t: Int) = if (f == 16 && t == 20) "Aux/FX" else "${f + 1}-${t + 1}"

    private fun loadTabs() {
        tabs.clear()
        tabs.add(Tab("Todos", null, -1, false))
        for ((key, def) in listOf("rangoA" to "0-7", "rangoB" to "8-15", "rangoC" to "16-20")) {
            val v = (prefs.getString(key, def) ?: def).split("-")
            val f = (v.getOrNull(0)?.toIntOrNull() ?: 0).coerceIn(0, 20)
            val t = (v.getOrNull(1)?.toIntOrNull() ?: f).coerceIn(f, 20)
            tabs.add(Tab(rangeName(f, t), null, f, false, f, t, key))
        }
        val raw = prefs.getString("tabs", "") ?: ""
        for (line in raw.split("\n")) {
            val parts = line.split("|")
            if (parts.size != 2 || parts[0].isBlank()) continue
            val ids = parts[1].split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..20 }
            if (ids.isNotEmpty()) tabs.add(Tab(parts[0], ids, -1, true))
        }
    }

    private fun saveTabs() {
        val raw = tabs.filter { it.custom }.joinToString("\n") { t -> t.name + "|" + (t.ids ?: emptyList()).joinToString(",") }
        prefs.edit().putString("tabs", raw).apply()
    }

    private fun rebuildTabs() {
        tabBar.removeAllViews()
        tabViews.clear()
        for ((i, t) in tabs.withIndex()) {
            val v = chip(t.name) { selectTab(i) }
            if (t.custom) v.setOnLongClickListener { editTabMenu(i); true }
            else if (t.key != null) v.setOnLongClickListener { editRange(i); true }
            tabBar.addView(v)
            tabViews.add(v)
        }
        tabBar.addView(chip("+ Pestaña", Color.parseColor("#1C2029"), cMuted) { newTab() })
        if (currentTab >= tabs.size) currentTab = 0
        styleTabs()
        applyVisible()
    }

    private fun styleTabs() {
        for ((i, v) in tabViews.withIndex()) {
            v.background = roundBg(if (i == currentTab) cSel else Color.parseColor("#1C2029"))
        }
        updateTabAlerts()
    }

    private fun updateTabAlerts() {
        val now = System.currentTimeMillis()
        for ((i, t) in tabs.withIndex()) {
            val v = tabViews.getOrNull(i) ?: continue
            var rank = 0
            for (id in tabStripIds(t)) {
                val s = Mix.strips.getOrNull(id) ?: continue
                if (s.fbUntil > now) rank = max(rank, 3)
                else if (s.clipUntil > now) rank = max(rank, 2)
            }
            v.setTextColor(when (rank) { 3 -> cOrange; 2 -> cRed; else -> if (i == currentTab) Color.WHITE else cMuted })
        }
    }

    private fun applyVisible() {
        val ids = tabs.getOrNull(currentTab)?.ids
        var list: List<Strip> = if (ids != null) ids.mapNotNull { Mix.strips.getOrNull(it) } else Mix.strips
        if (Mix.mode >= 7) list = list.filter { it.kind != Kind.FXR }
        mixer.visible = list
    }

    private fun selectTab(i: Int) {
        currentTab = i
        applyVisible()
        val t = tabs[i]
        if (t.custom) {
            mixer.fitTo(mixer.visible.size, 0)
        } else if (t.from >= 0) {
            val ids = (t.from..t.to).map { Mix.strips[it] }.filter { mixer.visible.contains(it) }
            val start = if (ids.isEmpty()) 0 else mixer.visible.indexOf(ids.first())
            mixer.fitTo(ids.size, start)
        }
        styleTabs()
        mixer.invalidate()
    }

    /** Muestra un canal aunque este fuera de la pestaña actual. */
    private fun revealStrip(s: Strip) {
        if (!mixer.visible.contains(s)) { currentTab = 0; applyVisible(); styleTabs() }
        mixer.scrollToStrip(s)
    }

    private fun stripNames(): Array<String> =
        Mix.strips.map { "${it.shortLabel}  ·  ${it.display}" }.toTypedArray()

    private fun pickStrips(title: String, initial: List<Int>, done: (List<Int>) -> Unit) {
        val checked = BooleanArray(Mix.strips.size) { initial.contains(it) }
        dlg().setTitle(title)
            .setMultiChoiceItems(stripNames(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Listo") { _, _ ->
                val ids = checked.indices.filter { checked[it] }
                if (ids.isEmpty()) toast("Escoge al menos un canal") else done(ids)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askName(title: String, cur: String, done: (String) -> Unit) {
        val et = EditText(this).apply { setText(cur); setSingleLine(); hint = "Ej. Voces, Norteño" }
        dlg().setTitle(title).setView(et)
            .setPositiveButton("Siguiente") { _, _ ->
                val n = et.text.toString().replace("|", " ").replace("\n", " ").trim().take(16)
                if (n.isBlank()) toast("Ponle nombre") else done(n)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun newTab() {
        askName("Nueva pestaña", "") { name ->
            pickStrips("Canales de \"$name\"", emptyList()) { ids ->
                tabs.add(Tab(name, ids, -1, true))
                saveTabs(); rebuildTabs(); selectTab(tabs.size - 1)
            }
        }
    }

    private fun editRange(i: Int) {
        val t = tabs[i]
        val key = t.key ?: return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18), px(8), px(18), px(8)) }
        box.addView(label("Canales 1-16, 17 = Aux, 18-21 = retornos FX 1-4", 13f))
        box.addView(label("Del canal:", 14f, Color.WHITE))
        val e1 = EditText(this).apply { setText("${t.from + 1}"); inputType = InputType.TYPE_CLASS_NUMBER }
        box.addView(e1)
        box.addView(label("Al canal:", 14f, Color.WHITE))
        val e2 = EditText(this).apply { setText("${t.to + 1}"); inputType = InputType.TYPE_CLASS_NUMBER }
        box.addView(e2)
        box.addView(label("Los canales se hacen más angostos para que quepan todos en la pantalla."))
        dlg().setTitle("Rango de la pestaña").setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val f = (e1.text.toString().toIntOrNull() ?: 1) - 1
                val to = (e2.text.toString().toIntOrNull() ?: 1) - 1
                if (f !in 0..20 || to !in 0..20 || f > to) { toast("Rango no válido (1 a 21)"); return@setPositiveButton }
                prefs.edit().putString(key, "$f-$to").apply()
                loadTabs(); rebuildTabs(); selectTab(i)
            }
            .setNeutralButton("Restablecer") { _, _ ->
                prefs.edit().remove(key).apply()
                loadTabs(); rebuildTabs(); selectTab(i)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun editTabMenu(i: Int) {
        val t = tabs[i]
        dlg().setTitle(t.name)
            .setItems(arrayOf("Editar canales", "Renombrar", "Borrar pestaña")) { _, which ->
                when (which) {
                    0 -> pickStrips("Canales de \"${t.name}\"", t.ids ?: emptyList()) { ids ->
                        tabs[i] = t.copy(ids = ids); saveTabs(); rebuildTabs(); selectTab(i)
                    }
                    1 -> askName("Renombrar", t.name) { n -> tabs[i] = t.copy(name = n); saveTabs(); rebuildTabs() }
                    2 -> { tabs.removeAt(i); currentTab = 0; saveTabs(); rebuildTabs(); selectTab(0) }
                }
            }
            .show()
    }

    // ---------------------------------------------------------------- Envio de valores

    private fun sendF(addr: String, v: Float) { Mix.cache[addr] = v; client.send(addr, v) }
    private fun sendI(addr: String, v: Int) { Mix.cache[addr] = v; client.send(addr, v) }
    private fun sendS(addr: String, v: String) { Mix.cache[addr] = v; client.send(addr, v) }

    fun setStripLevel(s: Strip, v: Float) {
        val a = Mix.stripAddr(s) ?: return
        Mix.setStripValue(s, v)
        sendF(a, v)
    }

    fun setMaster(v: Float) {
        Mix.setMasterValue(v)
        sendF(Mix.masterAddr(), v)
    }

    fun toggleMute(s: Strip) {
        if (Mix.muteLock) { toast("Mutes bloqueados (mute lock)"); return }
        s.on = !s.on
        sendI("${s.base}/mix/on", if (s.on) 1 else 0)
        mixer.invalidate()
    }

    fun toggleSolo(s: Strip) {
        s.solo = !s.solo
        client.send(String.format("/-stat/solosw/%02d", s.soloIdx), if (s.solo) 1 else 0)
        mixer.invalidate()
    }

    fun toggleMasterMute() {
        if (Mix.muteLock) { toast("Mutes bloqueados (mute lock)"); return }
        val n = !Mix.masterOn()
        Mix.setMasterOn(n)
        sendI(Mix.masterOnAddr(), if (n) 1 else 0)
        mixer.invalidate()
    }

    fun togglePrePost() {
        val m = Mix.mode
        if (m !in 1..6) return
        val nv = if (Mix.busTap[m - 1] == 3) 4 else 3
        dlg().setTitle("${Mix.mixShort(m)}: cambiar a ${if (nv == 3) "PRE" else "POST"} fader")
            .setMessage("Se cambia el punto de envío de todos los canales a este monitor.")
            .setPositiveButton("Cambiar") { _, _ ->
                Mix.busTap[m - 1] = nv
                for (s in Mix.strips) if (s.kind != Kind.FXR) sendI(String.format("%s/mix/%02d/tap", s.base, m), nv)
                mixer.invalidate()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    fun setPan(s: Strip, v: Float) {
        sendF("${s.base}/mix/pan", v)
    }

    fun openStripTab(s: Strip, tab: Int) = openOverview(s, tab)

    /** Presion larga en el nombre del canal: color, dibujo y nombre. */
    // ---------------------------------------------------------------- Fader detallado
    private var faderWinStrip: Strip? = null
    private var faderWinTick: (() -> Unit)? = null
    private var faderFine = false

    fun faderWinOpen() = faderWin != null

    fun closeFaderWin() {
        faderWin?.let { (it.parent as? ViewGroup)?.removeView(it) }
        faderWin = null; faderWinStrip = null; faderWinTick = null; faderWinRefresh = null
        mixer.selectedForWin = null
        mixer.invalidate()
    }

    fun openFaderWin(s: Strip) {
        if (Mix.stripAddr(s) == null) { toast("Este canal no tiene fader en esta mezcla"); return }
        val host = editLayer.parent as? FrameLayout ?: return
        faderWin?.let { host.removeView(it) }
        faderWinStrip = s
        val col = Mix.stripColor(s)
        val acc = mixer.accentFor(Mix.mode)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(0xF2181C24.toInt()); setStroke(px(2), 0xFF384050.toInt()) }
            setPadding(px(16), px(12), px(16), px(12))
            elevation = 30 * dp
            isClickable = true
        }
        val head = row()
        val icon = IconCell(this, s.icon, "").apply { bgColor = col }
        head.addView(icon, LinearLayout.LayoutParams(px(58), px(58)))
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, 0, 0) }
        tcol.addView(label("${s.shortLabel} · ${s.display}", 20f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
        val mixName = when { Mix.mode == 0 -> "fader principal (LR)"; Mix.mode <= 6 -> "fader de MON ${Mix.mode} (envío al monitor ${Mix.mode})"; else -> "envío a FX ${Mix.mode - 6}" }
        tcol.addView(label(mixName, 13f, acc))
        head.addView(tcol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val idx = Mix.strips.indexOf(s)
        head.addView(chip("◀") { Mix.strips.getOrNull(idx - 1)?.let { openFaderWin(it) } })
        head.addView(chip("▶") { Mix.strips.getOrNull(idx + 1)?.let { openFaderWin(it) } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6) })
        val mute = chip("MUTE") { toggleMute(s); faderWinRefresh?.invoke() }
        head.addView(mute, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(10) })
        head.addView(chip("✕") { closeFaderWin() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6) })
        card.addView(head)
        val mrow = row()
        val meter = BigMeterH(this)
        mrow.addView(meter, LinearLayout.LayoutParams(0, px(50), 1f))
        val peakBox = TextView(this).apply {
            textSize = 17f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = 10 * dp; setColor(0xFF0E1116.toInt()) }
        }
        mrow.addView(peakBox, LinearLayout.LayoutParams(px(110), px(50)).apply { leftMargin = px(10) })
        card.addView(mrow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })
        val hist = HistoryView(this).apply { accent = acc; thrDb = Mix.zoneHi }
        card.addView(hist, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (isTablet) 90 else 64)).apply { topMargin = px(6) })
        val valTxt = label("", 18f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER }
        card.addView(valTxt, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val fader = BigFaderH(this).apply { accent = acc; fine = faderFine; value = Mix.stripValue(s) }
        fader.onChange = { v -> setStripLevel(s, v); valTxt.text = Conv.faderText(v) + " dB"; mixer.invalidate() }
        card.addView(fader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(110)))
        val br = row()
        fun stepDb(dd: Float) {
            val cur = Conv.faderToDb(Mix.stripValue(s)).coerceAtLeast(-90f)
            val nv = Conv.dbToFader((cur + dd).coerceIn(-90f, 10f))
            setStripLevel(s, nv); fader.value = nv; fader.invalidate(); valTxt.text = Conv.faderText(nv) + " dB"; mixer.invalidate()
        }
        for (dd in floatArrayOf(-3f, -1f, -0.5f, 0.5f, 1f, 3f)) br.addView(chip(if (dd > 0) "+${if (dd % 1f == 0f) dd.toInt() else dd}" else "${if (dd % 1f == 0f) dd.toInt() else dd}") { stepDb(dd) },
            LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(4), px(3), px(4)) })
        br.addView(chip("0 dB") { val nv = Conv.dbToFader(0f); setStripLevel(s, nv); fader.value = nv; fader.invalidate(); valTxt.text = "0.0 dB"; mixer.invalidate() },
            LinearLayout.LayoutParams(0, px(48), 1.1f).apply { setMargins(px(3), px(4), px(3), px(4)) })
        lateinit var fineBtn: TextView
        fineBtn = chip(if (faderFine) "Fino ON" else "Fino OFF", if (faderFine) 0xFF2E5C3C.toInt() else cBtn) {
            faderFine = !faderFine; fader.fine = faderFine
            fineBtn.text = if (faderFine) "Fino ON" else "Fino OFF"; setChip(fineBtn, if (faderFine) 0xFF2E5C3C.toInt() else cBtn, Color.WHITE)
        }
        br.addView(fineBtn, LinearLayout.LayoutParams(0, px(48), 1.3f).apply { setMargins(px(3), px(4), px(3), px(4)) })
        card.addView(br)
        val margin = label("", 14f, cGreen).apply { setTypeface(null, Typeface.BOLD) }
        val foot = row()
        foot.addView(margin, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        foot.addView(label("toca otro canal y la ventana cambia a ese canal", 12f, cMuted))
        card.addView(foot)
        faderWinRefresh = {
            setChip(mute, if (!s.on) Color.parseColor("#E53935") else cBtn, Color.WHITE)
            if (!fader.isDragging) { fader.value = Mix.stripValue(s); fader.invalidate() }
            valTxt.text = Conv.faderText(Mix.stripValue(s)) + " dB"
        }
        faderWinTick = {
            meter.db = s.meter; meter.peak = s.peakHold; meter.invalidate()
            hist.push(s.meter, 0f)
            val pk = s.peakHold
            peakBox.text = if (pk <= -89f) "PICO\n—" else String.format("PICO\n%.1f", pk)
            peakBox.setTextColor(if (pk <= -89f) cMuted else MeterStyle.color(pk))
            val left = -0.2f - pk
            margin.text = if (pk <= -89f) "" else if (left <= 0f) "¡Está saturando!" else String.format("Le faltan %.1f dB para saturar", left)
            margin.setTextColor(if (left <= 3f) Color.parseColor("#FF6A3C") else cGreen)
        }
        faderWinRefresh?.invoke()
        val w = (host.width * (if (isTablet) 0.66f else 0.86f)).toInt().coerceAtLeast(px(320))
        host.addView(card, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        faderWin = card
        mixer.selectedForWin = s
        mixer.invalidate()
    }

    // ---------------------------------------------------------------- Editar canales
    fun openChannelEditor(s: Strip? = null) {
        editSel.clear(); s?.let { editSel.add(it.id) }
        editMulti = false
        editLayer.visibility = View.VISIBLE
        buildEditor()
    }

    private fun closeEditor() {
        currentFocus?.clearFocus()
        editLayer.visibility = View.GONE; editLayer.removeAllViews(); mixer.invalidate()
    }

    private fun selStrips(): List<Strip> = Mix.strips.filter { it.id in editSel }

    private fun applyConsoleColor(list: List<Strip>, idx: Int) {
        for (s in list) {
            s.appColor = -1; s.color = idx
            prefs.edit().remove("col_${s.id}").apply()
            sendI("${s.base}/config/color", idx)
        }
        mixer.invalidate(); buildEditor()
    }

    private fun applyAppColor(list: List<Strip>, idx: Int) {
        for (s in list) { s.appColor = idx; prefs.edit().putInt("col_${s.id}", idx).apply() }
        mixer.invalidate(); buildEditor()
    }

    private fun applyIcon(list: List<Strip>, key: String) {
        for (s in list) { s.icon = key; prefs.edit().putString("icon_${s.id}", key).apply() }
        mixer.invalidate(); buildEditor()
    }

    private fun colorSwatch(col: Int, inverted: Boolean, selected: Boolean, onClick: () -> Unit): View = View(this).apply {
        background = GradientDrawable().apply {
            cornerRadius = 10 * dp
            if (inverted) { setColor(0xFF15181E.toInt()); setStroke(px(4), col) } else setColor(col)
            if (selected) setStroke(px(3), Color.WHITE)
        }
        setOnClickListener { onClick() }
    }

    private fun buildEditor() {
        editLayer.removeAllViews()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(8), px(6), px(8), px(6)) }
        editLayer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bar = row()
        bar.addView(chip("✕") { closeEditor() })
        bar.addView(label("EDITAR CANALES", 21f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD); setPadding(px(12), 0, px(10), 0) })
        bar.addView(label(if (editMulti) "toca los canales que quieras cambiar juntos" else "toca un canal para elegirlo", 13f, 0xFF8C94A6.toInt()),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(chip(if (editMulti) "☑ Seleccionando" else "☐ Seleccionar", if (editMulti) 0xFF214A34.toInt() else cBtn) {
            editMulti = !editMulti
            if (!editMulti && editSel.size > 1) { val f = editSel.first(); editSel.clear(); editSel.add(f) }
            buildEditor()
        })
        bar.addView(chip("✓ Listo", cGreen, Color.BLACK) { closeEditor() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6) })
        root.addView(bar)
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(4), px(8), px(30)) }
        val lsv = ScrollView(this).apply { addView(list) }
        body.addView(lsv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.55f))
        for (s in Mix.strips) {
            val sel = s.id in editSel
            val r = row().apply {
                setPadding(px(10), px(6), px(10), px(6))
                background = GradientDrawable().apply {
                    cornerRadius = 12 * dp; setColor(if (sel) 0xFF1C2B26.toInt() else 0xFF1A1E26.toInt())
                    setStroke(px(if (sel) 2 else 1), if (sel) cGreen else 0xFF2C3240.toInt())
                }
                setOnClickListener {
                    if (editMulti) { if (!editSel.remove(s.id)) editSel.add(s.id) } else { editSel.clear(); editSel.add(s.id) }
                    buildEditor()
                }
            }
            if (editMulti) r.addView(label(if (sel) "☑" else "☐", 20f, if (sel) cGreen else cMuted))
            r.addView(label(s.shortLabel, 15f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) }, LinearLayout.LayoutParams(px(88), ViewGroup.LayoutParams.WRAP_CONTENT))
            val col = Mix.stripColor(s)
            val hasCol = s.appColor >= 0 || s.color % 8 != 0 || s.kind == Kind.FXR
            val csq = TextView(this).apply {
                text = if (hasCol) "" else "+"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(cMuted)
                background = GradientDrawable().apply { cornerRadius = 10 * dp; setColor(if (hasCol) col else 0xFF2A303C.toInt()); setStroke(px(1), 0x50FFFFFF) }
                setOnClickListener { editSel.clear(); editSel.add(s.id); editMulti = false; buildEditor() }
            }
            r.addView(csq, LinearLayout.LayoutParams(px(64), px(46)).apply { setMargins(px(4), 0, px(8), 0) })
            val isq = IconCell(this, s.icon, "").apply {
                bgColor = if (hasCol) col else 0xFF2A303C.toInt()
                setOnClickListener { editSel.clear(); editSel.add(s.id); editMulti = false; pickIcon(s) }
            }
            r.addView(isq, LinearLayout.LayoutParams(px(64), px(46)).apply { setMargins(0, 0, px(10), 0) })
            val et = EditText(this).apply {
                setText(s.name); hint = "${s.shortLabel} (sin nombre)"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(0xFF6E7586.toInt())
                textSize = 16f
                background = GradientDrawable().apply { cornerRadius = 8 * dp; setColor(0xFF10131A.toInt()); setStroke(px(1), 0xFF343A48.toInt()) }
                setPadding(px(12), px(8), px(12), px(8))
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                fun commit() {
                    val n = text.toString().trim().take(12)
                    if (n != s.name) { s.name = n; sendS("${s.base}/config/name", n); mixer.invalidate() }
                }
                setOnFocusChangeListener { _, has -> if (!has) commit() }
                setOnEditorActionListener { v, _, _ -> commit(); v.clearFocus(); true }
            }
            r.addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, px(3), 0, px(3)) })
        }
        // Panel derecho
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(14), px(10), px(14), px(20))
            background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(0xFF161A21.toInt()); setStroke(px(1), 0xFF2C3240.toInt()) }
        }
        body.addView(ScrollView(this).apply { addView(side) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { topMargin = px(4) })
        val sl = selStrips()
        side.addView(label(when (sl.size) { 0 -> "Elige un canal"; 1 -> sl[0].display; else -> "${sl.size} canales seleccionados" }, 18f, cGreen).apply { setTypeface(null, Typeface.BOLD) })
        if (sl.isEmpty()) return
        side.addView(label("COLORES DE LA CONSOLA  (se ven igual en Mixing Station)", 11f, cMuted))
        for (inv in listOf(false, true)) {
            val rr = row()
            for (i in 0..7) {
                val idx = i + if (inv) 8 else 0
                val selc = sl.size == 1 && sl[0].appColor < 0 && sl[0].color == idx
                rr.addView(colorSwatch(if (i == 0) 0xFF5A6070.toInt() else Mix.xrColor(i), inv, selc) { applyConsoleColor(sl, idx) },
                    LinearLayout.LayoutParams(0, px(40), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
            side.addView(rr)
        }
        side.addView(label("normal arriba · invertido abajo", 11f, 0xFF6E7586.toInt()))
        side.addView(label("COLORES DE LA APP  (solo aquí; la consola se queda con el suyo)", 11f, cMuted))
        for (r0 in 0..1) {
            val rr = row()
            for (i in 0..7) {
                val idx = r0 * 8 + i
                val selc = sl.size == 1 && sl[0].appColor == idx
                rr.addView(colorSwatch(Mix.PALETTE[idx], false, selc) { applyAppColor(sl, idx) },
                    LinearLayout.LayoutParams(0, px(40), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
            side.addView(rr)
        }
        side.addView(label("DIBUJO  (solo en la app, nunca se manda a la consola)", 11f, cMuted))
        val quick = listOf("mic", "acordeon", "bajosexto", "tuba", "bombo", "tarola", "guitarra", "teclado")
        for (r0 in 0..1) {
            val rr = row()
            for (i in 0..3) {
                val k = quick[r0 * 4 + i]
                val cell = IconCell(this, k, "")
                cell.selectedCell = sl.size == 1 && sl[0].icon == k
                cell.setOnClickListener { applyIcon(sl, k) }
                rr.addView(cell, LinearLayout.LayoutParams(0, px(64), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
            side.addView(rr)
        }
        side.addView(chip("Ver todos los dibujos…") { if (sl.size == 1) pickIcon(sl[0]) else pickIconMulti(sl) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46)).apply { topMargin = px(6) })
        side.addView(chip("Quitar color y dibujo de la app", 0xFF3C1E22.toInt(), 0xFFFFB0B0.toInt()) {
            for (s in sl) { s.icon = Mix.defaultIcon(s); s.appColor = -1; prefs.edit().remove("icon_${s.id}").remove("col_${s.id}").apply() }
            mixer.invalidate(); buildEditor()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46)).apply { topMargin = px(6) })
    }

    private fun pickIconMulti(list: List<Strip>) {
        val sv = ScrollView(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), px(6), px(10), px(6)) }
        sv.addView(box)
        var dialog: AlertDialog? = null
        for ((title, items) in Icons.groups) {
            box.addView(label(title, 13f, cGreen))
            var rr: LinearLayout? = null
            for ((k, item) in items.withIndex()) {
                if (k % 4 == 0) { rr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }; box.addView(rr) }
                val cell = IconCell(this, item.key, item.name)
                cell.setOnClickListener { applyIcon(list, item.key); dialog?.dismiss() }
                rr?.addView(cell, LinearLayout.LayoutParams(0, px(84), 1f).apply { setMargins(px(2), px(2), px(2), px(2)) })
            }
            val left = 4 - items.size % 4
            if (left in 1..3) for (k in 0 until left) rr?.addView(View(this), LinearLayout.LayoutParams(0, px(84), 1f))
        }
        dialog = dlg().setTitle("Dibujo para ${list.size} canales").setView(sv).setNegativeButton("Cancelar", null).show()
    }

    fun stripStyleMenu(s: Strip) {
        dlg().setTitle(s.display)
            .setItems(arrayOf("🎨 Color del canal", "🎸 Instrumento (dibujo)", "✏️ Nombre", "↺ Quitar color y dibujo")) { _, which ->
                when (which) {
                    0 -> pickColor(s)
                    1 -> pickIcon(s)
                    2 -> renameStrip(s)
                    3 -> {
                        s.icon = Mix.defaultIcon(s); s.appColor = -1
                        prefs.edit().remove("icon_${s.id}").remove("col_${s.id}").apply()
                        mixer.invalidate()
                    }
                }
            }
            .show()
    }

    private fun pickColor(s: Strip) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), px(10), px(14), px(4)) }
        val send = CheckBox(this).apply {
            text = "Mandar también a la consola (la XR18 solo tiene 8 colores)"
            setTextColor(Color.WHITE); isChecked = prefs.getBoolean("sendColor", false)
        }
        var dialog: AlertDialog? = null
        for (r in 0..3) {
            val rr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (cI in 0..3) {
                val idx = r * 4 + cI
                val sw = View(this).apply {
                    background = roundBg(Mix.PALETTE[idx], 10)
                    setOnClickListener {
                        s.appColor = idx
                        prefs.edit().putInt("col_${s.id}", idx).putBoolean("sendColor", send.isChecked).apply()
                        if (send.isChecked) sendI("${s.base}/config/color", Mix.PALETTE_XR[idx])
                        mixer.invalidate()
                        dialog?.dismiss()
                    }
                }
                rr.addView(sw, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
            }
            box.addView(rr)
        }
        box.addView(send)
        dialog = dlg().setTitle("Color de ${s.display}").setView(box)
            .setNeutralButton("Color de la consola") { _, _ ->
                s.appColor = -1; prefs.edit().remove("col_${s.id}").apply(); mixer.invalidate()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pickIcon(s: Strip) {
        val sv = ScrollView(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), px(6), px(10), px(6)) }
        sv.addView(box)
        var dialog: AlertDialog? = null
        for ((title, items) in Icons.groups) {
            box.addView(label(title, 13f, cGreen))
            var rr: LinearLayout? = null
            for ((k, item) in items.withIndex()) {
                if (k % 4 == 0) {
                    rr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    box.addView(rr)
                }
                val cell = IconCell(this, item.key, item.name)
                cell.selectedCell = s.icon == item.key
                cell.setOnClickListener {
                    s.icon = item.key
                    prefs.edit().putString("icon_${s.id}", item.key).apply()
                    mixer.invalidate()
                    if (editLayer.visibility == View.VISIBLE) buildEditor()
                    dialog?.dismiss()
                }
                rr?.addView(cell, LinearLayout.LayoutParams(0, px(84), 1f).apply { setMargins(px(2), px(2), px(2), px(2)) })
            }
            val left = 4 - items.size % 4
            if (left in 1..3) for (k in 0 until left) rr?.addView(View(this), LinearLayout.LayoutParams(0, px(84), 1f))
        }
        dialog = dlg().setTitle("Instrumento de ${s.display}").setView(sv)
            .setNeutralButton("Sin dibujo") { _, _ ->
                s.icon = Mix.defaultIcon(s); prefs.edit().remove("icon_${s.id}").apply(); mixer.invalidate()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun renameStrip(s: Strip) {
        val et = EditText(this).apply { setText(s.name); setSingleLine(); hint = "Ej. Voz 1, Acordeón" }
        dlg().setTitle("Nombre de ${s.shortLabel}").setView(et)
            .setPositiveButton("Guardar") { _, _ ->
                val n = et.text.toString().trim().take(12)
                s.name = n
                sendS("${s.base}/config/name", n)
                mixer.invalidate()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    fun onMasterHeaderTap() {
        val ms = Mix.masterStrip(Mix.mode)
        queryMaster(ms)
        openOverview(ms, 0)
    }

    /** Pide a la consola todo lo de un master (EQ, compresor, insert, nombre...). */
    private fun queryMaster(s: Strip) {
        val b = s.base
        val l = arrayListOf("$b/config/name", "$b/config/color", "$b/mix/fader", "$b/mix/on")
        if (s.kind != Kind.FXS) {
            l.add("$b/eq/on")
            for (i in 1..6) for (k in listOf("type", "f", "g", "q")) l.add("$b/eq/$i/$k")
            for (k in listOf("on", "thr", "ratio", "knee", "mgain", "attack", "hold", "release", "mix", "auto", "mode", "det", "env", "filter/on", "filter/f", "filter/type"))
                l.add("$b/dyn/$k")
            l.add("$b/insert/on"); l.add("$b/insert/fxslot")
        }
        client.queryBatch(l)
    }

    fun saveStripW(v: Float) = prefs.edit().putFloat(if (isTablet) "stripW_t" else "stripW_p", v).apply()
    fun loadStripW(): Float = prefs.getFloat(if (isTablet) "stripW_t" else "stripW_p", 0f)

    /** Corte angosto sugerido. Usa una banda libre (sin tocar LCut/HCut) o hace mas profundo un corte que ya este ahi. */
    private fun applyCut(base: String, bands: Array<Band>, hz: Float, label: String): String? {
        var target = -1
        var deepen = false
        for (i in bands.indices) {
            val b = bands[i]
            if ((b.type == 2 || b.type == 3) && abs(ln(Conv.eqFreq(b.f) / hz)) < 0.12f && Conv.eqGain(b.g) < -0.5f) {
                target = i; deepen = true; break
            }
        }
        if (target < 0) {
            val order = if (bands.size == 4) intArrayOf(1, 2, 0, 3) else intArrayOf(1, 2, 3, 4, 0, 5)
            for (i in order) {
                val b = bands[i]
                if (b.type in 1..4 && abs(Conv.eqGain(b.g)) < 0.6f) { target = i; break }
            }
        }
        if (target < 0) return null
        val b = bands[target]
        val newDb = if (deepen) max(-15f, Conv.eqGain(b.g) - 3f) else -4f
        b.type = 2
        if (!deepen) { b.f = Conv.eqFreqF(hz); b.q = Conv.eqQF(8f) }
        b.g = Conv.eqGainF(newDb)
        val n = target + 1
        sendI("$base/eq/$n/type", 2)
        sendF("$base/eq/$n/f", b.f)
        sendF("$base/eq/$n/q", b.q)
        sendF("$base/eq/$n/g", b.g)
        sendI("$base/eq/on", 1)
        return "$label: banda $n en ${Conv.freqText(Conv.eqFreq(b.f))}, ${String.format("%.1f", newDb)} dB"
    }

    private fun cutStrip(s: Strip, hz: Float) {
        val msg = applyCut(s.base, s.bands, hz, s.display)
        if (msg == null) toast("${s.display}: no hay banda libre de EQ, ajústalo a mano")
        else { s.eqOn = true; toast(msg) }
        refreshPanel(true)
    }

    private fun cutBus(m: Int, hz: Float) {
        val msg = applyCut("/bus/$m", Mix.busBands[m - 1], hz, Mix.mixShort(m))
        toast(msg ?: "${Mix.mixShort(m)}: no hay banda libre de EQ, ajústalo a mano")
        refreshPanel(true)
    }

    // ---------------------------------------------------------------- OSC entrante

    private fun onOsc(m: OscMessage, addr: InetAddress) {
        if (m.address == "/xinfo") {
            val ip = addr.hostAddress ?: return
            val name = (m.args.getOrNull(1) as? String) ?: "XR"
            val model = (m.args.getOrNull(2) as? String) ?: ""
            found[ip] = "$name $model".trim()
            if (ip == client.host?.hostAddress) consoleName = name
            // Si estamos sin conexion y aparece una consola en otra IP, cambiarse solo a esa
            else if (!client.connected && onFoundChanged == null) {
                ui.post {
                    if (!client.connected && found.size == 1) { connect(ip); toast("Consola encontrada en $ip") }
                }
            }
            onFoundChanged?.invoke()
            return
        }
        val changed = Mix.handle(m)
        when (m.address) {
            "/meters/1" -> {
                val now = System.currentTimeMillis()
                val dt = if (lastMeterTime == 0L) 50L else (now - lastMeterTime).coerceIn(10L, 500L)
                lastMeterTime = now
                Mix.updateAlerts(now, dt)
                mixer.invalidate()
                for (f in ovMeters) f()
                rackUi.tick()
                faderWinTick?.invoke()
            }
            "/meters/4" -> {
                engine.onRta(Mix.rta, System.currentTimeMillis())
                updatePanelRta()
            }
            "/meters/5" -> {}
            else -> {
                val a = m.address
                if (a.startsWith("/fx/") && a.endsWith("/type")) {
                    val n = a.split("/").getOrNull(2)?.toIntOrNull()
                    if (n != null && n in 1..4) rackUi.requestParams(n - 1)
                }
                if (changed) scheduleRefresh()
            }
        }
    }

    private fun scheduleRefresh() {
        if (refreshPending) return
        refreshPending = true
        ui.postDelayed({
            refreshPending = false
            refreshMixButtons()
            mixer.invalidate()
            if (panelKind != 0) refreshPanel(false)
            refreshOverview()
            rackUi.onChanged()
            routingUi.refresh()
            if (Mix.colorCleared.isNotEmpty()) {
                val e = prefs.edit(); for (id in Mix.colorCleared) e.remove("col_$id"); e.apply()
                Mix.colorCleared.clear()
                if (editLayer.visibility == View.VISIBLE) buildEditor()
            }
            faderWin?.let { if (it.isAttachedToWindow) faderWinRefresh?.invoke() }
        }, 120)
    }

    private fun updateStatus() {
        val c = client.connected
        if (c && !wasConnected) onConnected()
        wasConnected = c
        when {
            c -> { statusView.text = "● ${consoleName.ifBlank { "XR18" }}"; statusView.setTextColor(cGreen) }
            client.host != null -> { statusView.text = "● Sin conexión"; statusView.setTextColor(cRed) }
            else -> { statusView.text = "● Conectar"; statusView.setTextColor(cMuted) }
        }
    }

    private fun onConnected() {
        client.queryBatch(Mix.syncList())
        engine.applyConfig()
        toast("Conectado a la consola")
        // Respaldo automatico al conectar (para regresar si algo sale mal)
        ui.postDelayed({ saveBackup("respaldo_conexion.txt", silent = true) }, 8000)
    }

    // ---------------------------------------------------------------- Conexion

    private fun subnetBroadcast(): InetAddress? = try {
        @Suppress("DEPRECATION")
        val dh = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager).dhcpInfo
        if (dh == null || dh.ipAddress == 0) null else {
            val bc = (dh.ipAddress and dh.netmask) or dh.netmask.inv()
            InetAddress.getByAddress(ByteArray(4) { ((bc shr (it * 8)) and 0xFF).toByte() })
        }
    } catch (e: Exception) { null }

    private fun discover() {
        found.clear()
        client.discover(subnetBroadcast())
    }

    private fun connect(ip: String) {
        try {
            client.host = InetAddress.getByName(ip)
        } catch (e: Exception) {
            toast("IP no válida"); return
        }
        prefs.edit().putString("ip", ip).apply()
        consoleName = found[ip]?.substringBefore(" ") ?: ""
        wasConnected = false
        client.refreshNow()
        client.send("/xinfo")
    }

    private fun showConnectDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18), px(8), px(18), px(4)) }
        val info = label("Buscando consolas…", 14f, Color.WHITE)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val ipEdit = EditText(this).apply {
            setText(prefs.getString("ip", "192.168.1.1"))
            inputType = InputType.TYPE_CLASS_PHONE
            hint = "IP de la consola"
        }
        box.addView(info); box.addView(list)
        box.addView(label("O escribe la IP a mano (por WiFi propio de la XR18 suele ser 192.168.1.1):"))
        box.addView(ipEdit)
        val d = dlg().setTitle("Conectar a la XR18").setView(box)
            .setPositiveButton("Conectar") { _, _ -> connect(ipEdit.text.toString().trim()) }
            .setNeutralButton("Buscar otra vez", null)
            .setNegativeButton("Cerrar", null)
            .create()
        val fill = {
            list.removeAllViews()
            if (found.isEmpty()) {
                info.text = "Buscando… conéctate al WiFi de la consola o al mismo router."
            } else {
                info.text = "Consolas encontradas (toca para conectar):"
                for ((ip, name) in found) list.addView(chip("$name   ·   $ip", cSel) { connect(ip); d.dismiss() })
            }
        }
        onFoundChanged = { fill() }
        d.setOnDismissListener { onFoundChanged = null }
        d.show()
        d.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { discover(); fill() }
        discover(); fill()
    }

    // ---------------------------------------------------------------- Actualizaciones

    private var pendingInstall: File? = null
    private var pendingBuild = 0
    private var updating = false

    private fun canInstall(): Boolean = packageManager.canRequestPackageInstalls()

    private fun checkUpdate(auto: Boolean) {
        if (updating) return
        updating = true
        if (!auto) toast("Buscando actualización…")
        Thread {
            val info = try { Updater.fetchLatest() } catch (e: Exception) { null }
            ui.post {
                val cur = Updater.currentBuild(this)
                if (info == null) {
                    updating = false
                    if (!auto) toast("No se pudo revisar (¿hay internet?)")
                } else if (info.build <= cur) {
                    updating = false
                    if (!auto) toast("Ya tienes la última versión (build $cur)")
                } else {
                    toast("Descargando Mix MC build ${info.build}…")
                    Thread {
                        val file = try { Updater.download(this, info.url) } catch (e: Exception) { null }
                        ui.post {
                            updating = false
                            if (file == null) toast("Falló la descarga de la actualización")
                            else askInstall(file, info.build)
                        }
                    }.start()
                }
            }
        }.start()
    }

    private fun askInstall(file: File, build: Int) {
        dlg().setTitle("Actualización lista")
            .setMessage("Mix MC build $build ya se descargó. ¿Instalar ahora?\n\nTip: no lo hagas a media función.")
            .setPositiveButton("Actualizar") { _, _ ->
                if (!canInstall()) {
                    pendingInstall = file; pendingBuild = build
                    toast("Activa \"Permitir de esta fuente\" y regresa a la app")
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                } else {
                    try { Updater.install(this, file) } catch (e: Exception) { toast("No se pudo instalar: ${e.message}") }
                }
            }
            .setNegativeButton("Después", null)
            .show()
    }

    // ---------------------------------------------------------------- Ajustes y respaldo

    private fun closeSettings() {
        settingsLayer.visibility = View.GONE
        settingsLayer.removeAllViews()
        mixer.invalidate()
    }

    private fun showSettings() {
        settingsLayer.visibility = View.VISIBLE
        buildSettings()
    }

    private fun setCard(parent: LinearLayout, title: String, sub: String): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(12), px(16), px(14))
            background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(0xFF1E222C.toInt()); setStroke(px(1), 0xFF303644.toInt()) }
        }
        c.addView(label(title, 18f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
        if (sub.isNotEmpty()) c.addView(label(sub, 13f, 0xFF969EB0.toInt()))
        parent.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, px(6), 0, px(8)) })
        return c
    }

    private fun segRow(parent: LinearLayout, names: List<String>, isSel: (Int) -> Boolean, onPick: (Int) -> Unit): List<TextView> {
        val r = row()
        val chips = ArrayList<TextView>()
        fun paint() { for ((i, c) in chips.withIndex()) setChip(c, if (isSel(i)) cGreen else cBtn, if (isSel(i)) Color.BLACK else Color.WHITE) }
        for ((i, n) in names.withIndex()) {
            val c = chip(n) { onPick(i); paint() }
            chips.add(c)
            r.addView(c, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(6), px(3), px(4)) })
        }
        paint(); parent.addView(r)
        return chips
    }

    private fun switchRow(parent: LinearLayout, text: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val r = row()
        val lbl = label(text, 16f, Color.WHITE)
        r.addView(lbl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = TextView(this).apply { textSize = 15f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER }
        fun paint() {
            val on = get()
            sw.text = if (on) "ACTIVADO   ●" else "●   APAGADO"
            sw.setTextColor(if (on) Color.BLACK else Color.WHITE)
            sw.background = GradientDrawable().apply { cornerRadius = 24 * dp; setColor(if (on) cGreen else 0xFF3A4150.toInt()) }
        }
        sw.setOnClickListener { set(!get()); paint() }
        paint()
        r.addView(sw, LinearLayout.LayoutParams(px(150), px(46)))
        parent.addView(r)
    }

    private fun buildSettings() {
        settingsLayer.removeAllViews()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(8), px(6), px(8), px(6)) }
        settingsLayer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bar = row()
        bar.addView(chip("✕") { closeSettings() })
        bar.addView(label("AJUSTES", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD); setPadding(px(12), 0, 0, 0) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(label("los cambios se guardan solos", 13f, 0xFF8C94A6.toInt()))
        root.addView(bar)
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val nav = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(ScrollView(this).apply { addView(nav) }, LinearLayout.LayoutParams(px(if (isTablet) 250 else 190), ViewGroup.LayoutParams.MATCH_PARENT))
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, px(6), px(30)) }
        val csv = ScrollView(this).apply { addView(content) }
        body.addView(csv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val tabs = listOf("📱  Pantalla", "📊  Medidores", "🎚  Ganancia", "🎯  Caza-feedback", "💾  Respaldo", "⬆  Actualización")
        for ((i, n) in tabs.withIndex()) {
            val sel = i == settingsTab
            nav.addView(TextView(this).apply {
                text = n; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
                setPadding(px(14), px(16), px(10), px(16))
                background = GradientDrawable().apply {
                    cornerRadius = 14 * dp; setColor(if (sel) 0xFF214A34.toInt() else 0xFF1A1E26.toInt())
                    setStroke(px(if (sel) 3 else 1), if (sel) cGreen else 0xFF2C3240.toInt())
                }
                setOnClickListener { settingsTab = i; buildSettings() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(px(2), px(4), px(4), px(4)) })
        }
        when (settingsTab) {
            0 -> {
                content.addView(label("Pantalla", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
                val c1 = setCard(content, "Tamaño de íconos", "Dibujo y nombre en la cabecera de cada canal. Se guarda aparte en celular y tablet.")
                val prev = StripPreview(this)
                val opts = floatArrayOf(0.8f, 1f, 1.5f, 2f)
                segRow(c1, listOf("Chico", "Normal", "Grande", "Extra grande"), { abs(opts[it] - Mix.iconScale) < 0.01f }) {
                    Mix.iconScale = opts[it]
                    prefs.edit().putFloat(if (isTablet) "iconScale_t" else "iconScale_p", opts[it]).apply()
                    prev.requestLayout(); prev.invalidate(); mixer.invalidate()
                }
                c1.addView(label("Vista previa en vivo:", 12f, 0xFF969EB0.toInt()))
                c1.addView(prev)
                val c2 = setCard(content, "Color al abrir un canal", "Tiñe el fondo y los acentos con el color del canal.")
                val tints = floatArrayOf(0.11f, 0.2f, 0f)
                segRow(c2, listOf("Tenue", "Medio", "Apagado"), { abs(tints[it] - Mix.ovTint) < 0.01f }) {
                    Mix.ovTint = tints[it]; prefs.edit().putFloat("ovTint", tints[it]).apply()
                }
                val c3 = setCard(content, "Bloquear deslizar canales", "Evita mover la vista por accidente durante el evento (cambias con las pestañas).")
                switchRow(c3, "Bloqueo", { mixer.scrollLock }) { mixer.scrollLock = it; prefs.edit().putBoolean("scrollLock", it).apply() }
                val c4 = setCard(content, "Fader fino", "Qué tan lento se mueven los faders con el botón Fino. Prueba el fader de muestra.")
                val ff = floatArrayOf(2f, 4f, 8f)
                segRow(c4, listOf("2×", "4×", "8×"), { abs(ff[it] - Mix.fineFactor) < 0.01f }) {
                    Mix.fineFactor = ff[it]; prefs.edit().putFloat("fineFactor", ff[it]).apply()
                }
                c4.addView(FineTestFader(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
                val c5 = setCard(content, "Ancho de canales", "Regresa el ancho de los canales al de fábrica.")
                c5.addView(chip("Reiniciar ancho de canales") {
                    prefs.edit().remove(if (isTablet) "stripW_t" else "stripW_p").apply()
                    val count = if (isTablet) 17f else 8.5f
                    mixer.stripW = ((mixer.width - 92 * dp) / count).coerceIn(40 * dp, 170 * dp)
                    mixer.clampScroll(); mixer.invalidate(); toast("Listo")
                })
            }
            1 -> {
                content.addView(label("Medidores", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
                val c1 = setCard(content, "Peak hold", "Cuánto tiempo se queda marcado el pico de cada medidor. Mira el medidor de muestra.")
                val ph = intArrayOf(2, 4, 7, 10, 0)
                segRow(c1, ph.map { if (it == 0) "∞" else "$it s" }, { (Mix.peakHoldMs / 1000).toInt() == ph[it] }) {
                    Mix.peakHoldMs = ph[it] * 1000L; prefs.edit().putInt("peakHoldS", ph[it]).apply()
                }
                c1.addView(PeakPreview(this))
                val c2 = setCard(content, "Colores de los medidores", "")
                c2.addView(label("Azul  bajo -40 dB\nVerde  -40 a -18\nVerde brillante  -18 a -12 (ideal)\nAmarillo  -12 a -3\nNaranja  -3 a 0\nRojo fosforescente  saturación", 14f, Color.WHITE))
            }
            2 -> {
                content.addView(label("Ganancia", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
                val c1 = setCard(content, "Zona ideal en modo GAIN", "Arrastra las manijas: ahí quieres los picos de entrada al ajustar la ganancia.")
                c1.addView(ZoneBar(this) { lo, hi -> prefs.edit().putFloat("zoneLo", lo).putFloat("zoneHi", hi).apply(); mixer.invalidate() })
            }
            3 -> {
                content.addView(label("Caza-feedback", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
                val c1 = setCard(content, "Fuente del RTA", "Número que usa la consola para CH 1. Después: CH 2 = +1 … MON 1 = +26, LR = +36.")
                val offEdit = EditText(this).apply {
                    setText(engine.rtaOffset.toString()); setTextColor(Color.WHITE)
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                }
                c1.addView(offEdit)
                c1.addView(label("Dirección OSC de la fuente del RTA:", 13f, 0xFF969EB0.toInt()))
                val addrEdit = EditText(this).apply { setText(engine.rtaAddr); setSingleLine(); setTextColor(Color.WHITE) }
                c1.addView(addrEdit)
                fun saveRta() {
                    engine.rtaOffset = offEdit.text.toString().toIntOrNull() ?: 0
                    engine.rtaAddr = addrEdit.text.toString().trim().ifBlank { "/-stat/rtasource" }
                    prefs.edit().putInt("rtaOffset", engine.rtaOffset).putString("rtaAddr", engine.rtaAddr).apply()
                    engine.applyConfig()
                }
                val tr = row()
                tr.addView(chip("Guardar") { saveRta(); toast("Guardado") })
                tr.addView(chip("Probar → CH 1") { saveRta(); engine.testSource(engine.rtaOffset); toast("Revisa en X AIR que el RTA muestre el CH 1") })
                tr.addView(chip("Probar → LR") { saveRta(); engine.testSource(engine.rtaOffset + 36); toast("Revisa en X AIR que el RTA muestre el LR") })
                c1.addView(tr)
            }
            4 -> {
                content.addView(label("Respaldo", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
                val c1 = setCard(content, "Respaldo de la consola", "Guarda todos los parámetros que la app leyó de la consola (no incluye phantom). Al conectar se guarda uno automático.")
                val br = row()
                br.addView(chip("💾  Guardar respaldo") { saveBackup("respaldo.txt", false) })
                br.addView(chip("↺  Restaurar…") { restoreMenu() })
                c1.addView(br)
            }
            else -> {
                content.addView(label("Actualización", 22f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
                val c1 = setCard(content, "Mix MC build ${Updater.currentBuild(this)}", "La app busca versiones nuevas sola al abrir. También puedes buscar ahora.")
                c1.addView(chip("⬆  Buscar actualización", cGreen, Color.BLACK) { checkUpdate(false) })
            }
        }
    }

    // ---- Escenas (guardadas en la app)

    private fun scenesDir(): File = File(filesDir, "escenas").apply { mkdirs() }

    private fun sceneFiles(): List<File> =
        (scenesDir().listFiles()?.filter { it.name.endsWith(".txt") } ?: emptyList()).sortedByDescending { it.lastModified() }

    private fun writeParams(f: File): Int {
        val sb = StringBuilder()
        var n = 0
        for ((a, v) in Mix.cache) {
            if (a.contains("/phantom")) continue
            val t = when (v) { is Int -> "i"; is Float -> "f"; else -> "s" }
            sb.append(a).append('\t').append(t).append('\t')
                .append(v.toString().replace("\t", " ").replace("\n", " ")).append('\n')
            n++
        }
        f.writeText(sb.toString())
        return n
    }

    private fun loadParams(f: File, withGain: Boolean) {
        val items = ArrayList<Pair<String, Any>>()
        for (line in f.readLines()) {
            val p = line.split("\t")
            if (p.size < 3 || !p[0].startsWith("/") || p[0].contains("/phantom")) continue
            if (!withGain && p[0].startsWith("/headamp/")) continue
            val v: Any = when (p[1]) {
                "i" -> p[2].toIntOrNull() ?: continue
                "f" -> p[2].toFloatOrNull() ?: continue
                else -> p[2]
            }
            items.add(p[0] to v)
        }
        client.sendBatch(items)
        ui.postDelayed({ client.queryBatch(Mix.syncList()) }, items.size * 5L + 500L)
        toast("Cargando ${items.size} parámetros…")
    }

    private fun showScenes() {
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        val files = sceneFiles()
        val names = (listOf("➕ Guardar la mezcla actual…") + files.map { "${it.name.removeSuffix(".txt")}   ·   ${fmt.format(Date(it.lastModified()))}" }).toTypedArray()
        dlg().setTitle("Escenas")
            .setItems(names) { _, which ->
                if (which == 0) saveSceneDialog() else sceneMenu(files[which - 1])
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun saveSceneDialog() {
        if (Mix.cache.isEmpty() || !client.connected) { toast("Conéctate a la consola para guardar la escena"); return }
        val et = EditText(this).apply { setSingleLine(); hint = "Ej. Boda Salón Jardín" }
        dlg().setTitle("Guardar escena").setView(et)
            .setPositiveButton("Guardar") { _, _ ->
                val name = et.text.toString().trim().replace(Regex("[^\\p{L}\\p{N} ._-]"), "").take(40)
                if (name.isBlank()) { toast("Ponle nombre"); return@setPositiveButton }
                val f = File(scenesDir(), "$name.txt")
                val save = {
                    try { val n = writeParams(f); toast("Escena \"$name\" guardada ($n parámetros)") }
                    catch (e: Exception) { toast("No se pudo guardar") }
                }
                if (f.exists()) dlg().setTitle("Ya existe \"$name\"").setMessage("¿Reemplazarla con la mezcla actual?")
                    .setPositiveButton("Reemplazar") { _, _ -> save() }.setNegativeButton("Cancelar", null).show()
                else save()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun sceneMenu(f: File) {
        val name = f.name.removeSuffix(".txt")
        dlg().setTitle(name)
            .setItems(arrayOf("Cargar todo", "Cargar sin ganancias", "Borrar escena")) { _, which ->
                when (which) {
                    0, 1 -> {
                        if (!client.connected) { toast("No hay conexión con la consola"); return@setItems }
                        val withGain = which == 0
                        dlg().setTitle("¿Cargar \"$name\"?")
                            .setMessage((if (withGain) "Se cargan faders, envíos, EQ, dinámica y ganancias." else "Se cargan faders, envíos, EQ y dinámica. Las ganancias se quedan como están.") +
                                " El phantom nunca se toca. Hazlo con el sistema bajo.")
                            .setPositiveButton("Cargar") { _, _ -> loadParams(f, withGain) }
                            .setNegativeButton("Cancelar", null).show()
                    }
                    2 -> dlg().setTitle("¿Borrar \"$name\"?")
                        .setPositiveButton("Borrar") { _, _ -> f.delete(); toast("Escena borrada") }
                        .setNegativeButton("Cancelar", null).show()
                }
            }
            .show()
    }

    private fun saveBackup(file: String, silent: Boolean) {
        if (Mix.cache.isEmpty()) { if (!silent) toast("Aún no hay datos de la consola"); return }
        val sb = StringBuilder()
        for ((a, v) in Mix.cache) {
            if (a.contains("/phantom")) continue
            val t = when (v) { is Int -> "i"; is Float -> "f"; else -> "s" }
            sb.append(a).append('\t').append(t).append('\t')
                .append(v.toString().replace("\t", " ").replace("\n", " ")).append('\n')
        }
        try {
            File(filesDir, file).writeText(sb.toString())
            if (!silent) toast("Respaldo guardado (${Mix.cache.size} parámetros)")
        } catch (e: Exception) {
            if (!silent) toast("No se pudo guardar el respaldo")
        }
    }

    private fun restoreMenu() {
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        val files = listOf("respaldo.txt" to "Respaldo manual", "respaldo_conexion.txt" to "Al conectar")
            .filter { File(filesDir, it.first).exists() }
        if (files.isEmpty()) { toast("No hay respaldos todavía"); return }
        val names = files.map { "${it.second} (${fmt.format(Date(File(filesDir, it.first).lastModified()))})" }.toTypedArray()
        dlg().setTitle("Restaurar respaldo")
            .setItems(names) { _, which ->
                dlg().setTitle("¿Restaurar ${files[which].second}?")
                    .setMessage("Se mandan a la consola todos los valores guardados (faders, envíos, EQ, dinámica, ganancias). Hazlo con el sistema bajo.")
                    .setPositiveButton("Restaurar") { _, _ -> restore(files[which].first) }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .show()
    }

    private fun restore(file: String) {
        try {
            val items = ArrayList<Pair<String, Any>>()
            for (line in File(filesDir, file).readLines()) {
                val p = line.split("\t")
                if (p.size < 3 || !p[0].startsWith("/") || p[0].contains("/phantom")) continue
                val v: Any = when (p[1]) {
                    "i" -> p[2].toIntOrNull() ?: continue
                    "f" -> p[2].toFloatOrNull() ?: continue
                    else -> p[2]
                }
                items.add(p[0] to v)
            }
            client.sendBatch(items)
            ui.postDelayed({ client.queryBatch(Mix.syncList()) }, items.size * 5L + 500L)
            toast("Restaurando ${items.size} parámetros…")
        } catch (e: Exception) {
            toast("No se pudo leer el respaldo")
        }
    }

    // ---------------------------------------------------------------- Feedback

    private val hideBanner = Runnable { banner.visibility = View.GONE }

    private fun onFeedback(e: FbEvent) {
        val mix = Mix.mixShort(e.mix)
        banner.text = if (e.strip != null)
            "⚠ Feedback ${Conv.freqText(e.hz)} en $mix  →  ${e.strip.display}"
        else
            "⚠ Posible feedback ${Conv.freqText(e.hz)} en $mix · ${e.note}"
        banner.tag = e.strip
        banner.visibility = View.VISIBLE
        ui.removeCallbacks(hideBanner)
        ui.postDelayed(hideBanner, 6000)
        mixer.invalidate()
        updateTabAlerts()
        if (panelKind != 0) refreshPanel(true)
    }

    // ---------------------------------------------------------------- Panel lateral

    private fun closePanel() {
        panel.visibility = View.GONE
        panelKind = 0
        panelStrip = null
        panelEq = null
        fast.clear(); slow.clear()
        if (engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip !== ovStrip) engine.stopManual()
        refreshOverview()
    }

    private fun refreshPanel(full: Boolean) {
        for (f in fast) f()
        if (full) for (f in slow) f()
        updatePanelRta()
    }

    private fun updatePanelRta() {
        val oe = ovEq
        val os = ovStrip
        if (oe != null && os != null) {
            val here = engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip === os
            oe.eqOn = os.eqOn
            oe.rta = if (here) Mix.rta else null
            oe.peak = if (here) engine.peakHold else null
            val marks = ArrayList<Float>()
            if (here) marks.addAll(engine.manualRings)
            if (os.fbUntil > System.currentTimeMillis() && os.fbHz > 0f) marks.add(os.fbHz)
            oe.markers = marks
            oe.invalidate()
        }
        val eq = panelEq ?: return
        val now = System.currentTimeMillis()
        if (panelKind == 1) {
            val s = panelStrip ?: return
            eq.eqOn = s.eqOn
            val manualHere = engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip === s
            eq.rta = if (manualHere) Mix.rta else null
            eq.peak = if (manualHere) engine.peakHold else null
            val marks = ArrayList<Float>()
            if (manualHere) marks.addAll(engine.manualRings)
            if (s.fbUntil > now && s.fbHz > 0f) marks.add(s.fbHz)
            eq.markers = marks
        } else if (panelKind == 2) {
            eq.rta = if (engine.state == FeedbackEngine.St.WATCH) Mix.rta else null
        }
        eq.invalidate()
    }

    private fun headerRow(title: String): TextView {
        val hdr = row()
        val t = TextView(this).apply {
            text = title; textSize = 20f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
        }
        hdr.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hdr.addView(chip("✕ Cerrar") { closePanel() })
        panelContent.addView(hdr)
        return t
    }

    fun openStrip(s: Strip) = openOverview(s)

    fun openStripPanel(s: Strip) {
        if (engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip !== s) engine.stopManual()
        panelKind = 1
        panelStrip = s
        buildStripPanel(s)
        panel.visibility = View.VISIBLE
    }

    private fun toggleChip(tv: TextView, on: Boolean, onText: String, offText: String) {
        tv.text = if (on) onText else offText
        setChip(tv, if (on) cGreen else cBtn, if (on) Color.BLACK else Color.WHITE)
    }

    private fun buildStripPanel(s: Strip) {
        panelContent.removeAllViews(); fast.clear(); slow.clear()
        val accent = mixer.accentFor(Mix.mode)

        val title = headerRow("")
        fast.add { title.text = "${s.display}   ·   ${s.shortLabel}" }

        // Aviso de feedback
        val fbBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelContent.addView(fbBox)
        var lastEv: FbEvent? = null
        var lastShown = false
        slow.add {
            val ev = engine.events.firstOrNull { it.strip === s }
            val show = ev != null && System.currentTimeMillis() - ev.time < 180_000
            if (ev === lastEv && show == lastShown) return@add
            lastEv = ev; lastShown = show
            fbBox.removeAllViews()
            if (ev != null && show) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundBg(Color.parseColor("#3A2400"))
                    setPadding(px(10), px(8), px(10), px(8))
                }
                card.addView(label("⚠ Feedback en ${Conv.freqText(ev.hz)} (${Mix.mixShort(ev.mix)}) · fuerza ${ev.score.toInt()} dB", 15f, cOrange))
                val r = row()
                r.addView(chip("Cortar en el canal", cOrange, Color.BLACK) { cutStrip(s, ev.hz) })
                if (ev.mix in 1..6) r.addView(chip("Cortar en ${Mix.mixShort(ev.mix)}", cOrange, Color.BLACK) { cutBus(ev.mix, ev.hz) })
                card.addView(r)
                fbBox.addView(card)
            }
        }

        // Ganancia y phantom
        if (s.kind == Kind.CH) {
            section("Ganancia")
            fun gainStep(step: Float) {
                val nv = (Conv.gainDb(s.gain) + step).coerceIn(-12f, 60f)
                s.gain = Conv.gainF(nv)
                sendF(String.format("/headamp/%02d/gain", s.num), s.gain)
            }
            stepper("Previo", { String.format("%+.1f dB", Conv.gainDb(s.gain)) },
                listOf("−3" to { gainStep(-3f) }, "−1" to { gainStep(-1f) }, "+1" to { gainStep(1f) }, "+3" to { gainStep(3f) }))
            val ph = chip("48V")
            ph.setOnClickListener { toast("Mantén presionado para cambiar el phantom") }
            ph.setOnLongClickListener {
                val nv = !s.phantom
                dlg().setTitle(if (nv) "¿Prender phantom +48V?" else "¿Apagar phantom +48V?")
                    .setMessage("${s.display}. Baja el canal antes para evitar el golpe en el sistema.")
                    .setPositiveButton(if (nv) "Prender" else "Apagar") { _, _ ->
                        s.phantom = nv
                        client.send(String.format("/headamp/%02d/phantom", s.num), if (nv) 1 else 0)
                        refreshPanel(false)
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
                true
            }
            fast.add {
                ph.text = if (s.phantom) "+48V ENCENDIDO (mantén para cambiar)" else "+48V apagado (mantén para cambiar)"
                setChip(ph, if (s.phantom) cRed else cBtn, Color.WHITE)
            }
            panelContent.addView(ph)
        }

        // EQ
        section("Ecualizador")
        val eqOnChip = chip("EQ") {
            s.eqOn = !s.eqOn
            sendI("${s.base}/eq/on", if (s.eqOn) 1 else 0)
            refreshPanel(false)
        }
        fast.add { toggleChip(eqOnChip, s.eqOn, "EQ ACTIVO", "EQ APAGADO") }
        panelContent.addView(eqOnChip)

        val eq = EqView(this)
        eq.bands = s.bands
        eq.accent = accent
        panelContent.addView(eq, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (isTablet) 230 else 190)))
        panelEq = eq

        var sel = 0
        val bandRow = row()
        val bandChips = ArrayList<TextView>()
        for (i in 0..3) {
            val c = chip("Banda ${i + 1}") { sel = i; eq.selected = i; eq.invalidate(); refreshPanel(false) }
            bandChips.add(c); bandRow.addView(c)
        }
        panelContent.addView(bandRow)
        eq.onSelect = { i -> sel = i; refreshPanel(false) }
        eq.onBandChanged = { i ->
            val b = s.bands[i]
            sendF("${s.base}/eq/${i + 1}/f", b.f)
            sendF("${s.base}/eq/${i + 1}/g", b.g)
            refreshPanel(false)
        }
        fast.add { for ((i, c) in bandChips.withIndex()) setChip(c, if (i == sel) cSel else cBtn, Color.WHITE) }

        fun band() = s.bands[sel]
        val typeChip = chip("Tipo") {
            val b = band()
            b.type = (b.type + 1) % 6
            sendI("${s.base}/eq/${sel + 1}/type", b.type)
            refreshPanel(false)
        }
        val tr = row()
        tr.addView(label("Tipo", 14f, Color.WHITE), LinearLayout.LayoutParams(px(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        tr.addView(typeChip)
        panelContent.addView(tr)
        fast.add { typeChip.text = Conv.EQ_TYPES.getOrElse(band().type) { "?" } }

        val sixth = 2f.pow(1f / 6f)
        fun setFreq(mult: Float) {
            val b = band()
            b.f = Conv.eqFreqF((Conv.eqFreq(b.f) * mult).coerceIn(20f, 20000f))
            sendF("${s.base}/eq/${sel + 1}/f", b.f)
        }
        fun setGain(step: Float) {
            val b = band()
            b.g = Conv.eqGainF((Conv.eqGain(b.g) + step).coerceIn(-15f, 15f))
            sendF("${s.base}/eq/${sel + 1}/g", b.g)
        }
        fun setQ(mult: Float) {
            val b = band()
            b.q = Conv.eqQF((Conv.eqQ(b.q) * mult).coerceIn(0.3f, 10f))
            sendF("${s.base}/eq/${sel + 1}/q", b.q)
        }
        stepper("Frecuencia", { Conv.freqText(Conv.eqFreq(band().f)) },
            listOf("◀◀" to { setFreq(1f / (sixth * sixth)) }, "◀" to { setFreq(1f / sixth) }, "▶" to { setFreq(sixth) }, "▶▶" to { setFreq(sixth * sixth) }))
        stepper("Ganancia", { val b = band(); if (b.type == 0 || b.type == 5) "—" else String.format("%+.1f dB", Conv.eqGain(b.g)) },
            listOf("−1" to { setGain(-1f) }, "−0.5" to { setGain(-0.5f) }, "+0.5" to { setGain(0.5f) }, "+1" to { setGain(1f) }))
        stepper("Q", { String.format("%.1f", Conv.eqQ(band().q)) },
            listOf("Ancho" to { setQ(1f / 1.25f) }, "Angosto" to { setQ(1.25f) }))
        fast.add { eq.selected = sel; eq.invalidate() }

        // RTA del canal / ring-out
        section("RTA de este canal · Ring-out")
        panelContent.addView(label("En la prueba de sonido: activa el análisis y sube el fader poco a poco, a mano. Las frecuencias que empiecen a anillar aparecen aquí y en la gráfica (línea naranja)."))
        val rtaBtn = chip("▶ Analizar este canal") {
            if (engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip === s) engine.stopManual() else engine.startManual(s)
            refreshPanel(true)
        }
        panelContent.addView(rtaBtn)
        val rings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelContent.addView(rings)
        var ringsKey = ""
        slow.add {
            val on = engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip === s
            toggleChip(rtaBtn, on, "■ Detener análisis", "▶ Analizar este canal")
            val key = "$on:${engine.manualRings.size}:${engine.manualRings.lastOrNull()}"
            if (key == ringsKey) return@add
            ringsKey = key
            rings.removeAllViews()
            if (on) {
                if (engine.manualRings.isEmpty()) rings.addView(label("Sin frecuencias problema todavía…"))
                for (hz in engine.manualRings.toList()) {
                    val r = row()
                    r.addView(label("● ${Conv.freqText(hz)}", 15f, cOrange), LinearLayout.LayoutParams(px(130), ViewGroup.LayoutParams.WRAP_CONTENT))
                    r.addView(chip("Cortar −4 dB") { cutStrip(s, hz) })
                    rings.addView(r)
                }
            }
        }

        // Dinamica (solo canales)
        if (s.kind == Kind.CH) {
            section("Compresor")
            val dynChip = chip("COMP") {
                s.dynOn = !s.dynOn; sendI("${s.base}/dyn/on", if (s.dynOn) 1 else 0); refreshPanel(false)
            }
            fast.add { toggleChip(dynChip, s.dynOn, "COMP ACTIVO", "COMP APAGADO") }
            panelContent.addView(dynChip)
            fun dynThr(step: Float) {
                s.dynThr = Conv.dynThrF((Conv.dynThr(s.dynThr) + step).coerceIn(-60f, 0f))
                sendF("${s.base}/dyn/thr", s.dynThr)
            }
            stepper("Threshold", { String.format("%.1f dB", Conv.dynThr(s.dynThr)) },
                listOf("−3" to { dynThr(-3f) }, "−1" to { dynThr(-1f) }, "+1" to { dynThr(1f) }, "+3" to { dynThr(3f) }))
            stepper("Ratio", { Conv.RATIOS.getOrElse(s.dynRatio) { "?" } + ":1" },
                listOf("−" to {
                    s.dynRatio = (s.dynRatio - 1).coerceIn(0, 11); sendI("${s.base}/dyn/ratio", s.dynRatio)
                }, "+" to {
                    s.dynRatio = (s.dynRatio + 1).coerceIn(0, 11); sendI("${s.base}/dyn/ratio", s.dynRatio)
                }))

            section("Gate")
            val gateChip = chip("GATE") {
                s.gateOn = !s.gateOn; sendI("${s.base}/gate/on", if (s.gateOn) 1 else 0); refreshPanel(false)
            }
            fast.add { toggleChip(gateChip, s.gateOn, "GATE ACTIVO", "GATE APAGADO") }
            panelContent.addView(gateChip)
            fun gateThr(step: Float) {
                s.gateThr = Conv.gateThrF((Conv.gateThr(s.gateThr) + step).coerceIn(-80f, 0f))
                sendF("${s.base}/gate/thr", s.gateThr)
            }
            stepper("Threshold", { String.format("%.1f dB", Conv.gateThr(s.gateThr)) },
                listOf("−3" to { gateThr(-3f) }, "−1" to { gateThr(-1f) }, "+1" to { gateThr(1f) }, "+3" to { gateThr(3f) }))
        }

        // Salud
        section("Salud del canal")
        val health = label("", 14f, Color.WHITE)
        panelContent.addView(health)
        fast.add {
            val notes = s.healthNotes()
            health.text = "Pico máximo: ${if (s.maxPeak <= -89f) "—" else String.format("%.1f dB", s.maxPeak)}   ·   Saturaciones: ${s.clips}" +
                (if (notes.isEmpty()) "\nSin problemas detectados" else "\n" + notes.joinToString("\n") { "• $it" })
            health.setTextColor(if (notes.isEmpty()) Color.WHITE else cOrange)
        }

        refreshPanel(true)
    }

    private fun openDiag() {
        if (engine.state == FeedbackEngine.St.MANUAL) engine.stopManual()
        panelKind = 2
        panelStrip = null
        buildDiagPanel()
        panel.visibility = View.VISIBLE
    }

    private fun buildDiagPanel() {
        panelContent.removeAllViews(); fast.clear(); slow.clear()
        headerRow("🩺 Diagnóstico")

        val onChip = chip("Caza-feedback") { engine.setEnabled(!engine.enabled); refreshPanel(true) }
        fast.add { toggleChip(onChip, engine.enabled, "Caza-feedback ACTIVO", "Caza-feedback APAGADO") }
        panelContent.addView(onChip)

        panelContent.addView(label("Vigilar la mezcla:", 14f, Color.WHITE))
        val wScroll = HorizontalScrollView(this)
        val wRow = row()
        val wChips = ArrayList<TextView>()
        for (m in 0..6) {
            val c = chip(Mix.mixShort(m)) { engine.setWatch(m); refreshPanel(true) }
            wChips.add(c); wRow.addView(c)
        }
        wScroll.addView(wRow)
        panelContent.addView(wScroll)
        fast.add { for ((m, c) in wChips.withIndex()) setChip(c, if (m == engine.watchMix) mixer.accentFor(m) else cBtn, if (m == engine.watchMix) Color.BLACK else Color.WHITE) }

        stepper("Sensibilidad", { "${engine.thresholdDb.toInt()} dB" },
            listOf("Más" to {
                engine.thresholdDb = (engine.thresholdDb - 1f).coerceIn(6f, 30f)
                prefs.edit().putFloat("thr", engine.thresholdDb).apply()
            }, "Menos" to {
                engine.thresholdDb = (engine.thresholdDb + 1f).coerceIn(6f, 30f)
                prefs.edit().putFloat("thr", engine.thresholdDb).apply()
            }))
        stepper("Sostenido", { "${engine.holdMs.toInt()} ms" },
            listOf("−" to {
                engine.holdMs = (engine.holdMs - 200f).coerceIn(400f, 3000f)
                prefs.edit().putFloat("hold", engine.holdMs).apply()
            }, "+" to {
                engine.holdMs = (engine.holdMs + 200f).coerceIn(400f, 3000f)
                prefs.edit().putFloat("hold", engine.holdMs).apply()
            }))
        panelContent.addView(label("Sensibilidad = cuánto tiene que sobresalir una frecuencia. Sostenido = cuánto tiempo antes de avisar. Si te marca falsas alarmas con la música, baja la sensibilidad o sube el tiempo."))

        val status = label("", 14f, cGreen)
        panelContent.addView(status)
        fast.add {
            val learning = engine.state == FeedbackEngine.St.LEARN || engine.state == FeedbackEngine.St.LEARNCH
            status.text = "Estado: ${engine.status}" + if (learning) "  (${(engine.learnProgress * 100).toInt()}%)" else ""
        }

        // Aprender la mezcla
        section("Aprender la mezcla")
        panelContent.addView(label("Con el grupo tocando normal y la mezcla sonando bien, toca Aprender. Después solo avisa si una frecuencia sube de lo aprendido o se queda pegada."))
        val lr = row()
        lr.addView(chip("🎧 Aprender mezcla (30 s)") { engine.startLearn(System.currentTimeMillis()); refreshPanel(true) })
        lr.addView(chip("🎙 Aprender por canal") { engine.startLearnChannels(System.currentTimeMillis()); refreshPanel(true) })
        panelContent.addView(lr)
        val lr2 = row()
        lr2.addView(chip("Cancelar") { engine.cancelLearn(); refreshPanel(true) })
        lr2.addView(chip("Olvidar lo aprendido") { engine.clearLearned(); refreshPanel(true) })
        panelContent.addView(lr2)
        val learnedInfo = label("", 13f, Color.WHITE)
        panelContent.addView(learnedInfo)
        fast.add {
            val now = System.currentTimeMillis()
            val parts = (0..6).mapNotNull { m -> engine.baseTime(m)?.let { "${Mix.mixShort(m)} hace ${(now - it) / 60000} min" } }
            learnedInfo.text = (if (parts.isEmpty()) "Sin aprender todavía" else "Aprendido: " + parts.joinToString(", ")) +
                (if (engine.hasChannelBase()) " · canales hace ${(now - engine.chBaseTime) / 60000} min" else "")
        }
        stepper("Sobre lo aprendido", { "${engine.overDb.toInt()} dB" },
            listOf("−" to {
                engine.overDb = (engine.overDb - 1f).coerceIn(3f, 20f); prefs.edit().putFloat("overDb", engine.overDb).apply()
            }, "+" to {
                engine.overDb = (engine.overDb + 1f).coerceIn(3f, 20f); prefs.edit().putFloat("overDb", engine.overDb).apply()
            }))

        // Canales a vigilar
        section("Canales a vigilar")
        panelContent.addView(label("Quita los instrumentos que dan falsas alarmas (bajo quinto, tuba, acordeón…). Normalmente basta con vigilar las voces."))
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelContent.addView(grid)
        val watchStrips = Mix.strips.filter { it.kind != Kind.FXR }
        var rowL: LinearLayout? = null
        for ((k, st) in watchStrips.withIndex()) {
            if (k % 4 == 0) { rowL = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }; grid.addView(rowL) }
            val c = chip(st.display) {
                if (engine.excluded.contains(st.id)) engine.excluded.remove(st.id) else engine.excluded.add(st.id)
                prefs.edit().putString("fbExclude", engine.excluded.joinToString(",")).apply()
                refreshPanel(false)
            }
            c.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
            c.textSize = 12f
            rowL?.addView(c)
            fast.add {
                val on = !engine.excluded.contains(st.id)
                c.text = (if (on) "✓ " else "✕ ") + st.display
                setChip(c, if (on) Color.parseColor("#1F4D2E") else cBtn, if (on) Color.WHITE else cMuted)
            }
        }
        val ign = row()
        val ignInfo = label("", 13f)
        ign.addView(ignInfo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ign.addView(chip("Limpiar ignoradas") { engine.ignoredHz.clear(); refreshPanel(true) })
        panelContent.addView(ign)
        fast.add {
            ignInfo.text = if (engine.ignoredHz.isEmpty()) "Sin frecuencias ignoradas"
            else "Ignoradas: " + engine.ignoredHz.joinToString(", ") { Conv.freqText(it) }
        }

        val eq = EqView(this)
        panelContent.addView(eq, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(140)))
        panelEq = eq

        val hTitle = row()
        hTitle.addView(TextView(this).apply {
            text = "Historial de feedback"; textSize = 15f; setTypeface(null, Typeface.BOLD)
            setTextColor(cOrange); setPadding(px(4), px(16), px(4), px(4))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hTitle.addView(chip("Borrar") { engine.clearHistory(); refreshPanel(true) })
        panelContent.addView(hTitle)
        val hist = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelContent.addView(hist)
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        var histKey = "-"
        slow.add {
            val key = "${engine.events.size}:${engine.events.firstOrNull()?.time}:${engine.events.count { it.dismissed }}"
            if (key == histKey) return@add
            histKey = key
            hist.removeAllViews()
            if (engine.events.isEmpty()) hist.addView(label("Sin eventos todavía."))
            // Resumen por canal
            val counts = engine.events.filter { it.strip != null }.groupBy { it.strip!!.id }
            if (counts.isNotEmpty()) {
                val summary = counts.entries.sortedByDescending { it.value.size }.joinToString("\n") { (id, evs) ->
                    val st = Mix.strips[id]
                    val freqs = evs.map { Conv.freqText(it.hz) }.distinct().take(3).joinToString(", ")
                    "• ${st.display}: ${evs.size} ${if (evs.size == 1) "vez" else "veces"} ($freqs)"
                }
                hist.addView(label(summary, 14f, Color.WHITE))
            }
            for (ev in engine.events.take(25)) {
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundBg(Color.parseColor("#1C2029"))
                    setPadding(px(8), px(6), px(8), px(6))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4) }
                }
                val who = ev.strip?.display ?: "?"
                box.addView(label("${fmt.format(Date(ev.time))} · ${Mix.mixShort(ev.mix)} · $who · ${Conv.freqText(ev.hz)}", 14f, if (ev.strip != null) cOrange else Color.WHITE))
                box.addView(label(ev.note + if (ev.strip != null) " · fuerza ${ev.score.toInt()} dB" else ""))
                val r = row()
                val st = ev.strip
                if (st != null) {
                    r.addView(chip("Ver canal") { revealStrip(st); openStrip(st) })
                    r.addView(chip("Cortar en canal") { cutStrip(st, ev.hz) })
                }
                if (ev.mix in 1..6) r.addView(chip("Cortar en ${Mix.mixShort(ev.mix)}") { cutBus(ev.mix, ev.hz) })
                if (!ev.dismissed) r.addView(chip("No es feedback") { engine.dismiss(ev); mixer.invalidate(); refreshPanel(true) })
                else r.addView(label("Ignorada", 12f))
                box.addView(r)
                hist.addView(box)
            }
        }

        val sTitle = row()
        sTitle.addView(TextView(this).apply {
            text = "Salud de canales"; textSize = 15f; setTypeface(null, Typeface.BOLD)
            setTextColor(cGreen); setPadding(px(4), px(16), px(4), px(4))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sTitle.addView(chip("Reiniciar") { for (s in Mix.strips) s.resetHealth(); refreshPanel(true) })
        panelContent.addView(sTitle)
        val healthBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelContent.addView(healthBox)
        slow.add {
            healthBox.removeAllViews()
            var any = false
            for (s in Mix.strips) {
                if (s.kind == Kind.FXR) continue
                val notes = s.healthNotes()
                if (s.activeMs == 0L && notes.isEmpty()) continue
                any = true
                val txt = "${s.shortLabel} · ${s.display}: pico ${String.format("%.0f", s.maxPeak)} dB" +
                    (if (notes.isEmpty()) " · OK" else "\n   " + notes.joinToString("\n   "))
                val l = label(txt, 14f, if (notes.isEmpty()) Color.WHITE else cOrange)
                l.setOnClickListener { revealStrip(s); openStrip(s) }
                healthBox.addView(l)
            }
            if (!any) healthBox.addView(label("Sin datos todavía (aparecen los canales con señal)."))
        }

        section("Respaldo")
        panelContent.addView(label("Antes de hacer pruebas guarda un respaldo para regresar todo como estaba."))
        val br = row()
        br.addView(chip("Guardar respaldo") { saveBackup("respaldo.txt", false) })
        br.addView(chip("Restaurar…") { restoreMenu() })
        panelContent.addView(br)

        refreshPanel(true)
    }

    // ---------------------------------------------------------------- Vista de canal con pestañas (estilo Mixing Station)

    private lateinit var overview: FrameLayout
    private var ovStrip: Strip? = null
    private var ovTab = 0
    private var ovBand = 1
    private val ovFast = ArrayList<() -> Unit>()
    private val ovMeters = ArrayList<() -> Unit>()
    private var ovEq: EqView? = null

    private val tabNames = arrayOf("Resumen", "Config", "Ins", "Gate", "EQ", "Comp", "Envíos", "LR")
    private val tapNames = listOf("IN", "Pre EQ", "Post EQ", "Pre", "Post", "Grp")

    private fun tabsFor(s: Strip): List<Int> = when (s.kind) {
        Kind.CH -> (0..7).toList()
        Kind.BUS, Kind.MAIN -> listOf(0, 2, 4, 5)
        Kind.FXS -> listOf(0)
        else -> listOf(0, 4, 6, 7)
    }

    private fun cf(a: String, def: Float = 0f): Float = Mix.cache[a]?.toF() ?: def
    private fun ci(a: String, def: Int = 0): Int = Mix.cache[a]?.toI() ?: def

    private var rtaFollow: Boolean
        get() = prefs.getBoolean("rtaFollow", true)
        set(v) = prefs.edit().putBoolean("rtaFollow", v).apply()

    private fun manualOn(s: Strip) = engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip === s

    private fun refreshOverview() {
        if (ovStrip == null) return
        for (f in ovFast) f()
        updatePanelRta()
    }

    fun openOverview(s: Strip, tab: Int = -1) {
        if (panelKind != 0) closePanel()
        val first = ovStrip == null
        if (engine.state == FeedbackEngine.St.MANUAL && engine.manualStrip !== s) engine.stopManual()
        ovStrip = s
        var t = if (tab >= 0) tab else if (first) 0 else ovTab
        if (t !in tabsFor(s)) t = 0
        setOvTab(t)
        overview.visibility = View.VISIBLE
    }

    private fun setOvTab(t: Int) {
        val s = ovStrip ?: return
        ovTab = t
        client.wantGr = t == 0 || t == 3 || t == 5
        if (client.wantGr) client.refreshNow()
        if (t == 4 && rtaFollow) { if (!manualOn(s)) engine.startManual(s) }
        else if (t != 4 && manualOn(s)) engine.stopManual()
        buildOverview(s)
    }

    private fun closeOverview() {
        overview.visibility = View.GONE
        ovMix = 0f; ovAcc = cGreen
        client.wantGr = false
        val s = ovStrip
        if (s != null && manualOn(s)) engine.stopManual()
        ovStrip = null
        ovEq = null
        ovFast.clear(); ovMeters.clear()
        overview.removeAllViews()
    }

    private fun stepStrip(s: Strip, dir: Int) {
        if (s.isMaster) {
            val i = Mix.masters.indexOf(s)
            val nx = Mix.masters[(i + dir + Mix.masters.size) % Mix.masters.size]
            queryMaster(nx); openOverview(nx); return
        }
        val n = Mix.strips.size
        val next = Mix.strips[(Mix.strips.indexOf(s) + dir + n) % n]
        openOverview(next)
        if (mixer.visible.contains(next)) mixer.scrollToStrip(next)
    }

    private fun fullW(v: View): View {
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, px(3), 0, px(3)) }
        return v
    }

    private fun sliderLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46))

    private fun confirmPhantom(s: Strip) {
        val nv = !s.phantom
        dlg().setTitle(if (nv) "¿Prender phantom +48V?" else "¿Apagar phantom +48V?")
            .setMessage("${s.display}. Baja el canal antes para evitar el golpe en el sistema.")
            .setPositiveButton(if (nv) "Prender" else "Apagar") { _, _ ->
                s.phantom = nv
                client.send(String.format("/headamp/%02d/phantom", s.num), if (nv) 1 else 0)
                refreshOverview(); refreshPanel(false)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showHealth(s: Strip) {
        val notes = s.healthNotes()
        val msg = "Pico máximo: ${if (s.maxPeak <= -89f) "—" else String.format("%.1f dB", s.maxPeak)}\n" +
            "Saturaciones: ${s.clips}\n" +
            "Tiempo con señal: ${s.activeMs / 1000} s\n\n" +
            (if (notes.isEmpty()) "Sin problemas detectados." else notes.joinToString("\n") { "• $it" })
        dlg().setTitle("Salud · ${s.display}").setMessage(msg)
            .setPositiveButton("OK", null)
            .setNeutralButton("Reiniciar") { _, _ -> s.resetHealth(); refreshOverview() }
            .show()
    }

    // ---- Piezas reutilizables

    private fun box(parent: LinearLayout, title: String?, weight: Float, onTitle: (() -> Unit)? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = boxBg()
            setPadding(px(6), px(4), px(6), px(6))
        }
        val lp = if (parent.orientation == LinearLayout.HORIZONTAL)
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight)
        else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight)
        lp.setMargins(px(3), px(4), px(3), 0)
        parent.addView(c, lp)
        if (title != null) {
            val t = TextView(this).apply {
                text = if (onTitle != null) "$title  ›" else title
                textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(ovAcc)
                gravity = Gravity.CENTER
                setPadding(0, px(2), 0, px(2))
            }
            if (onTitle != null) t.setOnClickListener { onTitle() }
            c.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return c
    }

    private fun krow(parent: LinearLayout, weight: Float = 1f): LinearLayout {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        parent.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight))
        return r
    }

    private fun addKnob(
        row: LinearLayout, name: String, get: () -> Float, set: (Float) -> Unit, fmt: (Float) -> String,
        steps: Int = 0, maxStep: Float = 0.03f, def: Float? = null
    ): KnobView {
        val k = KnobView(this)
        k.label = name; k.format = fmt; k.steps = steps; k.maxStep = maxStep
        k.accent = ovAcc
        if (!isTablet && (ovTab == 3 || ovTab == 5)) k.maxRadiusDp = 19f
        k.onChange = { v -> set(v) }
        k.onDoubleTap = { showValueBar(name, get, set, fmt, steps, maxStep, def ?: knobDefault(name)) }
        row.addView(k, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        ovFast.add { if (!k.dragging) { k.value = get(); k.invalidate() } }
        return k
    }

    private var valueBar: View? = null

    private var valueBarTick: (() -> Unit)? = null

    private fun closeValueBar() {
        valueBar?.let { overview.removeView(it) }
        valueBar = null
        valueBarTick?.let { ovMeters.remove(it) }
        valueBarTick = null
    }

    /** Valores de fabrica conocidos por nombre de perilla (normalizados). */
    private fun knobDefault(name: String): Float? = when (name) {
        "Gain" -> if (ovTab == 4) 0.5f else Conv.gainF(0f)
        "Trim (USB)" -> 0.5f
        "Pan" -> 0.5f
        "Mix" -> 1f
        "Range" -> 1f
        "Knee" -> 0.2f
        else -> null
    }

    /** Primer numero de un texto (para calcular cuanto mueve cada paso). */
    private fun firstNum(sv: String): Float? {
        val m = Regex("-?\\d+(\\.\\d+)?").find(sv.replace(",", ".")) ?: return null
        var v = m.value.toFloatOrNull() ?: return null
        if (sv.contains("k") && !sv.contains("dB")) v *= 1000f
        return v
    }

    /** Ventana flotante para ajustar un valor con precision (doble toque en una perilla). */
    private fun showValueBar(name: String, get: () -> Float, set: (Float) -> Unit, fmt: (Float) -> String, steps: Int, maxStep: Float, def: Float? = null) {
        closeValueBar()
        val s0 = ovStrip
        val openVal = get()
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
            setOnClickListener { closeValueBar() }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(tint(0xFF181C24.toInt(), ovAcc, ovMix)); setStroke(px(2), 0xFF384050.toInt()) }
            setPadding(px(18), px(12), px(18), px(14))
            elevation = 24 * dp
            isClickable = true
        }
        val head = row()
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tcol.addView(label("${s0?.display ?: ""} · $name", 19f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) })
        head.addView(tcol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val big = TextView(this).apply { textSize = 30f; setTypeface(null, Typeface.BOLD); setTextColor(ovAcc); gravity = Gravity.CENTER }
        head.addView(big, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f))
        head.addView(chip("✕") { closeValueBar() })
        card.addView(head)
        // Medidor horizontal del canal
        val isGain = name == "Gain" && ovTab != 4
        val meter = object : View(this) {
            val mp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val sm = MeterSmoother()
            override fun onDraw(c: android.graphics.Canvas) {
                val st = s0 ?: return
                val top = 16 * dp; val bot = height - 4 * dp
                MeterStyle.drawHorizontal(c, mp, 0f, top, width.toFloat(), bot, sm.step(st.meter), st.peakHold, dp)
                if (sm.animating) postInvalidateOnAnimation()
                mp.color = 0xFF969EB0.toInt(); mp.textSize = 11 * dp
                c.drawText(if (isGain) "ENTRADA · zona ideal ${Mix.zoneLo.toInt()} a ${Mix.zoneHi.toInt()} dB" else "NIVEL DEL CANAL", 0f, 11 * dp, mp)
                if (isGain) {
                    val x0 = width * ((Mix.zoneLo + 60f) / 60f); val x1 = width * ((Mix.zoneHi + 60f) / 60f)
                    mp.style = android.graphics.Paint.Style.STROKE; mp.strokeWidth = 2 * dp; mp.color = 0xFF3DDC84.toInt()
                    c.drawRect(x0, top - 3 * dp, x1, bot + 2 * dp, mp); mp.style = android.graphics.Paint.Style.FILL
                }
            }
        }
        card.addView(meter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46)).apply { topMargin = px(6) })
        val meterTick: () -> Unit = { meter.invalidate() }
        ovMeters.add(meterTick)
        valueBarTick = meterTick
        // Barra grande
        val sl = HSlider(this)
        sl.accent = ovAcc; sl.steps = steps; sl.value = get()
        fun applyV(v: Float) { set(v); big.text = fmt(v); refreshOverview() }
        sl.onChange = { v -> applyV(v) }
        big.text = fmt(get())
        card.addView(sl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(64)).apply { topMargin = px(4) })
        // Pasos finos con lo que mueve cada uno
        val st = if (steps > 0) 1f / steps else if (maxStep <= 0.02f) maxStep else 0.005f
        val mults = if (steps in 1..12) intArrayOf(-1, 1) else intArrayOf(-10, -3, -1, 1, 3, 10)
        val sr = row()
        for (m in mults) {
            val cur = get(); val nv = (cur + m * st).coerceIn(0f, 1f)
            val a = firstNum(fmt(cur)); val bb = firstNum(fmt(nv))
            val lab = if (a != null && bb != null && abs(bb - a) > 0.0001f) {
                val dlt = bb - a
                if (abs(dlt) >= 10f) String.format("%+.0f", dlt) else String.format("%+.1f", dlt)
            } else if (m < 0) "−" else "+"
            val c = chip(lab) { sl.value = (sl.value + m * st).coerceIn(0f, 1f); sl.invalidate(); applyV(sl.value) }
            sr.addView(c, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(6), px(3), px(4)) })
        }
        card.addView(sr)
        // Presets por tipo de perilla
        val key = "vpreset_" + name.replace(" ", "_")
        val pr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val prs = HorizontalScrollView(this).apply { addView(pr) }
        fun loadPresets(): MutableList<Pair<String, Float>> =
            (prefs.getString(key, "") ?: "").split("|").filter { it.contains("=") }
                .mapNotNull { e -> val i = e.lastIndexOf("="); e.substring(i + 1).toFloatOrNull()?.let { e.substring(0, i) to it } }.toMutableList()
        fun savePresets(l: List<Pair<String, Float>>) = prefs.edit().putString(key, l.joinToString("|") { "${it.first.replace("|", "/").replace("=", "-")}=${it.second}" }).apply()
        fun fillPresets() {
            pr.removeAllViews()
            for ((n, v) in loadPresets()) {
                val c = chip("$n  ${fmt(v)}") { sl.value = v; sl.invalidate(); applyV(v) }
                c.setOnLongClickListener {
                    dlg().setTitle("¿Borrar el preset \"$n\"?").setPositiveButton("Borrar") { _, _ ->
                        savePresets(loadPresets().filter { it.first != n }); fillPresets()
                    }.setNegativeButton("Cancelar", null).show(); true
                }
                pr.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(44)).apply { setMargins(px(3), px(4), px(3), px(4)) })
            }
            pr.addView(chip("+ Guardar actual", 0xFF1E3C6E.toInt()) {
                val et = EditText(this).apply { setText(s0?.display ?: ""); setSingleLine(); hint = "Ej. Acordeón" }
                dlg().setTitle("Nombre del preset (${fmt(get())})").setView(et).setPositiveButton("Guardar") { _, _ ->
                    val n = et.text.toString().trim().ifBlank { fmt(get()) }
                    val l = loadPresets().filter { it.first != n }.toMutableList(); l.add(n to get())
                    savePresets(l); fillPresets()
                }.setNegativeButton("Cancelar", null).show()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(44)).apply { setMargins(px(3), px(4), px(3), px(4)) })
        }
        card.addView(label("PRESETS  (mantén presionado para borrar)", 11f, 0xFF969EB0.toInt()))
        card.addView(prs)
        fillPresets()
        // Abajo: restablecer, deshacer, listo
        val br = row()
        if (def != null) br.addView(chip("↺ Restablecer") { sl.value = def; sl.invalidate(); applyV(def) }, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(8), px(3), 0) })
        br.addView(chip("↶ Deshacer") { sl.value = openVal; sl.invalidate(); applyV(openVal) }, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(8), px(3), 0) })
        br.addView(chip("✓ Listo", ovAcc, onAcc()) { closeValueBar() }, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(8), px(3), 0) })
        card.addView(br)
        val sw = if (overview.width > 0) overview.width else resources.displayMetrics.widthPixels
        val w = (sw * (if (isTablet) 0.62f else 0.8f)).toInt()
        val sv = ScrollView(this).apply { addView(card); isFillViewport = false }
        scrim.addView(sv, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        overview.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        valueBar = scrim
    }

    private fun addToggle(parent: LinearLayout, text: String, get: () -> Boolean, set: (Boolean) -> Unit, full: Boolean = true): TextView {
        val c = chip(text) { set(!get()); refreshOverview() }
        if (full) fullW(c)
        parent.addView(c)
        ovFast.add { toggleChip(c, get(), text, text) }
        return c
    }

    private fun addSeg(parent: LinearLayout, options: List<String>, get: () -> Int, set: (Int) -> Unit) {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = ArrayList<TextView>()
        for ((i, o) in options.withIndex()) {
            val c = chip(o) { set(i); refreshOverview() }
            c.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
            chips.add(c); r.addView(c)
        }
        parent.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ovFast.add {
            val sel = get()
            for ((i, c) in chips.withIndex()) setChip(c, if (i == sel) ovAcc else cBtn, if (i == sel) Color.BLACK else Color.WHITE)
        }
    }

    /** Boton que alterna entre dos textos (ej. COMP / EXP). */
    /** Fila a la derecha de las pestanas para botones de la pagina (GATE ON, KEY, etc.). */
    private var ovExtra: LinearLayout? = null

    private fun addCycleTop(a: String, b: String, get: () -> Int, set: (Int) -> Unit) {
        val ex = ovExtra ?: return
        val c = chip(a) { set(if (get() == 0) 1 else 0); refreshOverview() }
        ex.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6) })
        ovFast.add {
            val on = get() != 0
            c.text = if (on) b else a
            setChip(c, if (on) ovAcc else cBtn, if (on) onAcc() else Color.WHITE)
        }
    }

    private fun addCycle(parent: LinearLayout, a: String, b: String, get: () -> Int, set: (Int) -> Unit) {
        val c = chip(a) { set(if (get() == 0) 1 else 0); refreshOverview() }
        c.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
        parent.addView(c)
        ovFast.add { c.text = if (get() == 0) a else b }
    }

    private fun grReal(s: Strip) = System.currentTimeMillis() - s.grTime < 1500

    private fun bindDyn(s: Strip, dv: DynView, hist: HistoryView?, gate: Boolean) {
        val b = s.base
        ovFast.add {
            if (gate) {
                dv.on = s.gateOn; dv.thrDb = Conv.gateThr(s.gateThr); dv.rangeDb = Conv.gateRange(s.gateRange)
                dv.gateMode = ci("$b/gate/mode", 3)
            } else {
                dv.on = s.dynOn; dv.thrDb = Conv.dynThr(s.dynThr)
                dv.ratio = Conv.RATIO_VALUES[s.dynRatio.coerceIn(0, 11)]
                dv.kneeDb = 4f * 5f * cf("$b/dyn/knee")
                dv.makeupDb = 24f * cf("$b/dyn/mgain")
            }
            hist?.thrDb = dv.thrDb
            dv.invalidate()
        }
        ovMeters.add {
            dv.pushLevel(s.meter)
            val real = grReal(s)
            dv.grReal = real
            dv.grDb = if (gate) s.gateGr else s.dynGr
            if (hist != null) {
                val active = if (gate) s.gateOn else s.dynOn
                val gr = if (!active) 0f else if (real) dv.grDb else dv.estimatedGr()
                hist.push(s.meter, gr)
            }
        }
    }

    /** Envolvente arrastrable de attack/hold/release para gate ("gate") o compresor ("dyn"). */
    private fun envFor(s: Strip, sec: String): EnvView {
        val b = s.base
        val ev = EnvView(this).apply {
            accent = ovAcc
            labels = { k, v -> when (k) { 0 -> msText(120f * v); 1 -> msText(holdMs(v)); else -> msText(relMs(v)) } }
            onChange = { k, v ->
                val key = when (k) { 0 -> "attack"; 1 -> "hold"; else -> "release" }
                sendF("$b/$sec/$key", v)
            }
        }
        ovFast.add {
            if (!ev.isDragging) {
                ev.attack = cf("$b/$sec/attack"); ev.hold = cf("$b/$sec/hold"); ev.release = cf("$b/$sec/release")
                ev.invalidate()
            }
        }
        return ev
    }

    private fun showTypeMenu(s: Strip, i: Int) {
        if (i !in 0..3) return
        val typeNames = arrayOf("Low Cut", "Low Shelf", "PEQ (campana)", "VEQ (vintage)", "High Shelf", "High Cut")
        dlg().setTitle("Tipo de la banda ${i + 1}")
            .setItems(typeNames) { _, which ->
                s.bands[i].type = which
                sendI("${s.base}/eq/${i + 1}/type", which)
                refreshOverview()
            }
            .show()
    }

    private fun msText(ms: Float): String = when {
        ms < 10f -> String.format("%.2f ms", ms)
        ms < 100f -> String.format("%.1f ms", ms)
        else -> String.format("%.0f ms", ms)
    }

    private fun holdMs(f: Float) = 0.02f * 100000f.pow(f)
    private fun relMs(f: Float) = 5f * 800f.pow(f)

    // ---- Construccion

    private fun buildOverview(s: Strip) {
        overview.removeAllViews(); ovFast.clear(); ovMeters.clear(); ovEq = null; valueBar = null
        ovAcc = Mix.stripColor(s); ovMix = Mix.ovTint
        overview.setBackgroundColor(tint(0xFF0F1115.toInt(), ovAcc, Mix.ovTint * 0.8f))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(4), px(6), px(6))
        }
        overview.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Barra superior
        val bar = row()
        bar.addView(chip("✕") { closeOverview() })
        bar.addView(chip("◀") { stepStrip(s, -1) })
        val name = TextView(this).apply {
            textSize = 19f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(px(8), 0, px(8), 0); setSingleLine(true)
        }
        bar.addView(name)
        bar.addView(chip("▶") { stepStrip(s, 1) })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val fbChip = chip("", cOrange, Color.BLACK) { if (s.fbHz > 0f) cutStrip(s, s.fbHz) }
        bar.addView(fbChip)
        val healthChip = chip("Salud") { showHealth(s) }
        bar.addView(healthChip)
        val eqFull = ovTab == 4 && prefs.getBoolean("eqFull", false)
        if (!eqFull) root.addView(bar)
        ovFast.add {
            name.text = "${s.display}  ·  ${s.shortLabel}"
            val fb = s.fbUntil > System.currentTimeMillis() && s.fbHz > 0f
            fbChip.visibility = if (fb) View.VISIBLE else View.GONE
            if (fb) fbChip.text = "⚠ ${Conv.freqText(s.fbHz)} · Cortar"
            val n = s.healthNotes()
            healthChip.text = if (n.isEmpty()) "Salud ✓" else "Salud ⚠ ${n.size}"
            setChip(healthChip, if (n.isEmpty()) cBtn else cOrange, if (n.isEmpty()) Color.WHITE else Color.BLACK)
        }

        // Pestañas
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tabRow = row()
        tabScroll.addView(tabRow)
        val tabLine = row()
        tabLine.addView(tabScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val extra = row()
        tabLine.addView(extra)
        ovExtra = extra
        if (!eqFull) root.addView(tabLine)
        for (t in tabsFor(s)) {
            val c = chip(tabNames[t]) { setOvTab(t) }
            tabRow.addView(c)
            ovFast.add {
                val on = when (t) {
                    1 -> s.hpOn || s.phantom
                    2 -> ci("${s.base}/insert/on") == 1
                    3 -> s.gateOn
                    4 -> s.eqOn
                    5 -> s.dynOn
                    else -> false
                }
                when {
                    t == ovTab -> setChip(c, ovAcc, onAcc())
                    on -> setChip(c, tint(0xFF101216.toInt(), ovAcc, 0.38f), Color.WHITE)
                    else -> setChip(c, cBtn, Color.WHITE)
                }
            }
        }

        // Cuerpo: contenido + fader fijo
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        when (ovTab) {
            1 -> pageConfig(s, content)
            2 -> pageIns(s, content)
            3 -> pageGate(s, content)
            4 -> pageEq(s, content)
            5 -> pageComp(s, content)
            6 -> pageSends(s, content)
            7 -> pageLr(s, content)
            else -> pageSummary(s, content)
        }

        // Fader fijo del canal (en EQ se oculta para dar espacio a la grafica)
        if (ovTab != 4) buildFaderColumn(s, body)
        refreshOverview()
    }

    private fun buildFaderColumn(s: Strip, body: LinearLayout) {
        val fc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = boxBg()
            setPadding(px(4), px(4), px(4), px(6))
        }
        body.addView(fc, LinearLayout.LayoutParams(px(if (isTablet) 130 else 108), ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(px(3), px(4), 0, 0) })
        fc.addView(TextView(this).apply {
            text = if (s.isMaster) s.shortLabel else "LR"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(ovAcc); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val mute = chip("MUTE") { toggleMute(s); refreshOverview() }
        val solo = chip("SOLO") { toggleSolo(s); refreshOverview() }
        fc.addView(fullW(mute)); fc.addView(fullW(solo))
        val fader = VFader(this)
        fader.accent = ovAcc
        fader.onChange = { v -> s.fader = v; sendF("${s.base}/mix/fader", v); mixer.invalidate() }
        fc.addView(fader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val fv = label("", 13f, Color.WHITE).apply { gravity = Gravity.CENTER }
        fc.addView(fv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ovFast.add {
            if (!fader.dragging) { fader.value = s.fader; fader.invalidate() }
            fv.text = Conv.faderText(s.fader)
            setChip(mute, if (!s.on) Color.parseColor("#E53935") else cBtn, Color.WHITE)
            setChip(solo, if (s.solo) Color.parseColor("#FFD23F") else cBtn, if (s.solo) Color.BLACK else Color.WHITE)
        }
        ovMeters.add { fader.meterDb = s.meter; fader.peakDb = s.peakHold; fader.invalidate() }
    }

    // ---- Resumen

    private fun pageSummary(s: Strip, content: LinearLayout) {
        val isCh = s.kind == Kind.CH
        if (isCh) {
            val cfg = box(content, "CONFIG", 1f) { setOvTab(1) }
            val r = krow(cfg)
            addKnob(r, "Gain", { s.gain }, { v -> s.gain = v; sendF(String.format("/headamp/%02d/gain", s.num), v) },
                { String.format("%+.1f dB", Conv.gainDb(it)) }, maxStep = 1f / 72f)
            val ph = chip("+48V")
            ph.setOnClickListener { toast("Mantén presionado para cambiar el phantom") }
            ph.setOnLongClickListener { confirmPhantom(s); true }
            cfg.addView(fullW(ph))
            ovFast.add { setChip(ph, if (s.phantom) cRed else cBtn, Color.WHITE) }
            addToggle(cfg, "LowCut", { s.hpOn }, { v -> s.hpOn = v; sendI("${s.base}/preamp/hpon", if (v) 1 else 0) })

            val gc = box(content, "GATE", 1.1f) { setOvTab(3) }
            addToggle(gc, "Gate", { s.gateOn }, { v -> s.gateOn = v; sendI("${s.base}/gate/on", if (v) 1 else 0) })
            val gg = DynView(this).apply { isGate = true; compact = true; accent = ovAcc }
            gg.setOnClickListener { setOvTab(3) }
            gc.addView(gg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            bindDyn(s, gg, null, true)
        }

        if (s.kind == Kind.FXS) {
            val fx = box(content, "EFECTO ${s.num}", 1f)
            fx.addView(label("Este es el envío al efecto ${s.num}. El fader de la derecha controla cuánto mandas en total al rack.", 14f, Color.WHITE))
            fx.addView(fullW(chip("🎛  Abrir Rack FX ${s.num}", ovAcc, onAcc()) { closeOverview(); rackUi.open(s.num - 1) }))
            fx.addView(fullW(chip("✎  Cambiar nombre") { renameMix(6 + s.num) }))
            return
        }
        if (s.kind == Kind.BUS || s.kind == Kind.MAIN) {
            val nm = box(content, s.shortLabel, 0.7f)
            nm.addView(label(if (s.kind == Kind.MAIN) "Salida principal" else "Mezcla de monitor ${s.num}", 13f, cMuted))
            if (s.kind == Kind.BUS) nm.addView(fullW(chip("✎  Nombre") { renameMix(s.num) }))
            addToggle(nm, "Comp", { s.dynOn }, { v -> s.dynOn = v; sendI("${s.base}/dyn/on", if (v) 1 else 0) })
            addToggle(nm, "Insert", { ci("${s.base}/insert/on") == 1 }, { v -> sendI("${s.base}/insert/on", if (v) 1 else 0) })
        }
        val ec = box(content, "EQ", 1.1f) { setOvTab(4) }
        addToggle(ec, "EQ", { s.eqOn }, { v -> s.eqOn = v; sendI("${s.base}/eq/on", if (v) 1 else 0) })
        val eq = EqView(this)
        eq.bands = s.bands
        eq.showLabels = false
        eq.tapOnly = true
        if (isCh) ovFast.add { eq.lowCutHz = Conv.hpfHz(s.hpf); eq.lowCutOn = s.hpOn }
        eq.onBandChanged = { i ->
            val b = s.bands[i]
            sendF("${s.base}/eq/${i + 1}/f", b.f)
            sendF("${s.base}/eq/${i + 1}/g", b.g)
        }
        eq.onEmptyTap = { setOvTab(4) }
        ec.addView(eq, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ovEq = eq

        if (isCh || s.kind == Kind.BUS || s.kind == Kind.MAIN) {
            val cc = box(content, "COMP", 1.1f) { setOvTab(5) }
            addToggle(cc, "Comp", { s.dynOn }, { v -> s.dynOn = v; sendI("${s.base}/dyn/on", if (v) 1 else 0) })
            val cg = DynView(this).apply { isGate = false; compact = true; accent = ovAcc }
            cg.setOnClickListener { setOvTab(5) }
            cc.addView(cg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            bindDyn(s, cg, null, false)
        }

        if (s.isMaster) return
        val sc = box(content, "ENVÍOS", 1.5f) { setOvTab(6) }
        for (k in 0 until s.sendCount()) {
            val sl = HSlider(this)
            sl.accent = if (k < 6) Color.parseColor("#4FA3FF") else Color.parseColor("#B07CFF")
            sl.format = { Conv.faderText(it) }
            sl.resetValue = Conv.dbToFader(0f)
            sl.onChange = { v -> s.sends[k] = v; sendF(String.format("%s/mix/%02d/level", s.base, k + 1), v) }
            sc.addView(sl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            ovFast.add {
                sl.label = if (k < 6) Mix.busName[k].ifBlank { "MON ${k + 1}" } else Mix.fxName[k - 6].ifBlank { "FX ${k - 5}" }
                if (!sl.dragging) sl.value = s.sends[k]
                sl.invalidate()
            }
        }
    }

    // ---- Config

    private fun pageConfig(s: Strip, content: LinearLayout) {
        val b = s.base
        val src = box(content, "Fuente", 1.2f)
        val r = krow(src)
        addKnob(r, "Gain", { s.gain }, { v -> s.gain = v; sendF(String.format("/headamp/%02d/gain", s.num), v) },
            { String.format("%+.1f dB", Conv.gainDb(it)) }, maxStep = 1f / 72f)
        addKnob(r, "Trim (USB)", { cf("$b/preamp/rtntrim", 0.5f) }, { v -> sendF("$b/preamp/rtntrim", v) },
            { String.format("%+.1f dB", -18f + 36f * it) }, maxStep = 1f / 36f)
        addSeg(src, listOf("A/D", "USB"), { ci("$b/preamp/rtnsw") }, { i -> sendI("$b/preamp/rtnsw", i) })
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        src.addView(r2)
        val ph = chip("+48V")
        ph.setOnClickListener { toast("Mantén presionado para cambiar el phantom") }
        ph.setOnLongClickListener { confirmPhantom(s); true }
        ph.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
        r2.addView(ph)
        ovFast.add { setChip(ph, if (s.phantom) cRed else cBtn, Color.WHITE) }
        val inv = chip("Ø") { s.invert = !s.invert; sendI("$b/preamp/invert", if (s.invert) 1 else 0); refreshOverview() }
        inv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
        r2.addView(inv)
        ovFast.add { toggleChip(inv, s.invert, "Ø", "Ø") }

        val flt = box(content, "Filtro", 0.8f)
        addToggle(flt, "LowCut", { s.hpOn }, { v -> s.hpOn = v; sendI("$b/preamp/hpon", if (v) 1 else 0) })
        val r3 = krow(flt)
        addKnob(r3, "Frecuencia", { s.hpf }, { v -> s.hpf = v; sendF("$b/preamp/hpf", v) },
            { Conv.freqText(Conv.hpfHz(it)) }, maxStep = 0.015f)

        val grp = box(content, "Grupos", 1f)
        for ((title, addr) in listOf("Mute Group" to "$b/grp/mute", "DCA" to "$b/grp/dca")) {
            grp.addView(label(title, 14f, Color.WHITE))
            val rr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0..3) {
                val c = chip("${i + 1}") { sendI(addr, ci(addr) xor (1 shl i)); refreshOverview() }
                c.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), px(2), px(2), px(2)) }
                rr.addView(c)
                ovFast.add {
                    val on = (ci(addr) shr i) and 1 == 1
                    setChip(c, if (on) ovAcc else cBtn, if (on) Color.BLACK else Color.WHITE)
                }
            }
            grp.addView(rr)
        }
    }

    // ---- Insert

    private fun pageIns(s: Strip, content: LinearLayout) {
        val b = s.base
        val bx = box(content, "Insert", 1f)
        addToggle(bx, "Insert", { ci("$b/insert/on") == 1 }, { v -> sendI("$b/insert/on", if (v) 1 else 0) })
        bx.addView(label("Efecto insertado:", 14f, Color.WHITE))
        addSeg(bx, listOf("Ninguno", "FX1", "FX2", "FX3", "FX4"), { ci("$b/insert/fxslot") }, { i -> sendI("$b/insert/fxslot", i) })
        bx.addView(label("El efecto tiene que estar como insert en la consola (en X AIR, sección FX)."))
    }

    // ---- Gate

    private fun pageGate(s: Strip, content: LinearLayout) {
        val b = s.base
        val g = box(content, null, if (isTablet) 1.3f else 2.1f)
        addCycleTop("GATE OFF", "GATE ON", { if (s.gateOn) 1 else 0 }, { i -> s.gateOn = i == 1; sendI("$b/gate/on", i) })
        addCycleTop("KEY OFF", "KEY ON", { ci("$b/gate/filter/on") }, { i -> sendI("$b/gate/filter/on", i) })
        addCycleTop("AUTO OFF", "AUTO ON", { if (AutoGate.isAuto(s)) 1 else 0 }, { i -> AutoGate.setAuto(s, i == 1); updateAutoGateChip() })
        ovExtra?.addView(chip("Detector…") { showAutoGateDetector() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6) })
        val gg = DynView(this).apply {
            isGate = true; accent = ovAcc
            onThreshold = { db -> s.gateThr = Conv.gateThrF(db); sendF("$b/gate/thr", s.gateThr) }
            onRange = { db -> s.gateRange = Conv.gateRangeF(db); sendF("$b/gate/range", s.gateRange) }
            onAutoPlay = { v -> AutoGate.setPlayDb(s, v) }
            onAutoTalk = { v -> AutoGate.setTalkDb(s, v) }
            onReset = { k ->
                if (k == 0) { s.gateThr = 0f; sendF("$b/gate/thr", 0f) }
                if (k == 4) { s.gateRange = 1f; sendF("$b/gate/range", 1f) }
                refreshOverview()
            }
        }
        g.addView(gg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ovFast.add {
            val on = AutoGate.isAuto(s)
            gg.autoPlay = if (on) AutoGate.playDb(s) else null
            gg.autoTalk = if (on) AutoGate.talkDb(s) else null
            gg.autoPlaying = AutoGate.playing
        }
        val gh = HistoryView(this).apply { accent = ovAcc }
        g.addView(gh, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (isTablet) 90 else 40)).apply { topMargin = px(4) })
        bindDyn(s, gg, gh, true)
        if (isTablet) g.addView(envFor(s, "gate"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(78)).apply { topMargin = px(4) })

        val k = box(content, null, if (isTablet) 1.3f else 1f)
        val r1 = krow(k)
        addKnob(r1, "Attack", { cf("$b/gate/attack") }, { v -> sendF("$b/gate/attack", v) }, { msText(120f * it) })
        addKnob(r1, "Hold", { cf("$b/gate/hold") }, { v -> sendF("$b/gate/hold", v) }, { msText(holdMs(it)) })
        addKnob(r1, "Release", { cf("$b/gate/release") }, { v -> sendF("$b/gate/release", v) }, { msText(relMs(it)) })
        val r2 = krow(k)
        addKnob(r2, "Range", { s.gateRange }, { v -> s.gateRange = v; sendF("$b/gate/range", v); refreshOverview() },
            { String.format("%.0f dB", Conv.gateRange(it)) })
        val modes = arrayOf("Exp 2", "Exp 3", "Exp 4", "Gate", "Duck")
        addKnob(r2, "Modo", { ci("$b/gate/mode") / 4f }, { v -> sendI("$b/gate/mode", Math.round(v * 4)) },
            { modes[Math.round(it * 4).coerceIn(0, 4)] }, steps = 4, maxStep = 0.05f)
        addKnob(r2, "Thr", { s.gateThr }, { v -> s.gateThr = v; sendF("$b/gate/thr", v); refreshOverview() },
            { String.format("%.1f dB", Conv.gateThr(it)) }, maxStep = 0.0125f)
        val r3 = krow(k, 0.9f)
        addKnob(r3, "Key Freq", { cf("$b/gate/filter/f", 0.5f) }, { v -> sendF("$b/gate/filter/f", v) },
            { Conv.freqText(Conv.eqFreq(it)) }, maxStep = 0.01f)
    }

    // ---- EQ

    private fun pageEq(s: Strip, content: LinearLayout) {
        val b = s.base
        val isCh = s.kind == Kind.CH
        val full = prefs.getBoolean("eqFull", false)

        // Columna izquierda delgada
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = boxBg()
            setPadding(px(4), px(6), px(4), px(6))
        }
        content.addView(left, LinearLayout.LayoutParams(px(if (isTablet) 104 else 88), ViewGroup.LayoutParams.MATCH_PARENT)
            .apply { setMargins(px(3), px(4), px(3), 0) })
        fun small(c: TextView): View { c.textSize = 13f; c.setPadding(px(4), px(9), px(4), px(9)); return fullW(c) }
        val eqChip = chip("EQ") { s.eqOn = !s.eqOn; sendI("$b/eq/on", if (s.eqOn) 1 else 0); refreshOverview() }
        left.addView(small(eqChip))
        ovFast.add { toggleChip(eqChip, s.eqOn, "EQ ON", "EQ OFF") }
        if (isCh) {
            val lcChip = chip("LC") { ovBand = -1; refreshOverview() }
            left.addView(small(lcChip))
            ovFast.add {
                lcChip.text = if (s.hpOn) "LC ON" else "LC OFF"
                setChip(lcChip, if (s.hpOn) Color.parseColor("#B3262B") else cBtn, Color.WHITE)
            }
        }
        val follow = chip("RTA") {
            rtaFollow = !rtaFollow
            if (rtaFollow) { if (!manualOn(s)) engine.startManual(s) } else if (manualOn(s)) engine.stopManual()
            refreshOverview()
        }
        left.addView(small(follow))
        ovFast.add { toggleChip(follow, manualOn(s), "RTA ✓", "RTA") }
        val ranges = floatArrayOf(16f, 12.5f, 6.5f)
        val rangeNames = arrayOf("±15", "±12", "±6")
        val rangeChip = chip("±15") {
            prefs.edit().putInt("eqRange", (prefs.getInt("eqRange", 0) + 1) % 3).apply()
            refreshOverview()
        }
        left.addView(small(rangeChip))
        ovFast.add { rangeChip.text = rangeNames[prefs.getInt("eqRange", 0).coerceIn(0, 2)] + " dB" }
        val fullChip = chip(if (full) "⤡ Salir" else "⤢ Grande") {
            prefs.edit().putBoolean("eqFull", !full).apply()
            buildOverview(s)
        }
        left.addView(small(fullChip))
        left.addView(small(chip("?") {
            dlg().setTitle("Gestos del EQ").setMessage(
                "• Arrastra un punto: frecuencia y ganancia\n" +
                    "• Pellizca con dos dedos: Q de la banda\n" +
                    "• Mantén presionado un punto: tipo de banda\n" +
                    "• Doble toque en un espacio: mueve ahí la banda más cercana\n" +
                    "• Toca un ▼ arriba: la banda va a ese pico con −4 dB\n" +
                    "• Punto rojo: LowCut (On/Off y frecuencia abajo)\n" +
                    "• Doble toque en una perilla: barra grande para ajuste fino"
            ).setPositiveButton("OK", null).show()
        }))
        val ringScroll = ScrollView(this)
        val rings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ringScroll.addView(rings)
        left.addView(ringScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        var ringsKey = "-"
        ovFast.add {
            val on = manualOn(s)
            val key = "$on:${engine.manualRings.size}:${engine.manualRings.lastOrNull()}"
            if (key != ringsKey) {
                ringsKey = key
                rings.removeAllViews()
                if (on) for (hz in engine.manualRings.toList()) rings.addView(small(chip("✂ ${Conv.freqText(hz)}", cOrange, Color.BLACK) { cutStrip(s, hz) }))
            }
        }

        // Grafica + barra inferior
        val center = box(content, null, 1f)
        val eq = EqView(this)
        eq.bands = s.bands
        eq.selected = ovBand
        eq.onSelect = { i -> ovBand = i; refreshOverview() }
        eq.onBandChanged = { i ->
            val bd = s.bands[i]
            sendF("$b/eq/${i + 1}/f", bd.f)
            sendF("$b/eq/${i + 1}/g", bd.g)
            refreshOverview()
        }
        eq.onQChanged = { i -> sendF("$b/eq/${i + 1}/q", s.bands[i].q); refreshOverview() }
        eq.onLongPressBand = { i -> ovBand = i; showTypeMenu(s, i) }
        eq.onGrab = { hz ->
            val n = if (ovBand < 0) 1 else ovBand
            ovBand = n
            val bd = s.bands[n]
            if (bd.type == 0 || bd.type == 5) bd.type = 2
            bd.f = Conv.eqFreqF(hz); bd.g = Conv.eqGainF(-4f); bd.q = Conv.eqQF(4f)
            sendI("$b/eq/${n + 1}/type", bd.type); sendF("$b/eq/${n + 1}/f", bd.f)
            sendF("$b/eq/${n + 1}/q", bd.q); sendF("$b/eq/${n + 1}/g", bd.g)
            toast("Banda ${n + 1} → ${Conv.freqText(hz)} (−4 dB)")
            refreshOverview()
        }
        ovFast.add { eq.gainRange = ranges[prefs.getInt("eqRange", 0).coerceIn(0, 2)] }
        if (isCh) {
            eq.onLowCut = { hz -> s.hpf = Conv.hpfF(hz); sendF("$b/preamp/hpf", s.hpf); refreshOverview() }
            ovFast.add { eq.lowCutHz = Conv.hpfHz(s.hpf); eq.lowCutOn = s.hpOn }
        }
        center.addView(eq, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ovEq = eq
        ovFast.add { eq.selected = ovBand; eq.invalidate() }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        center.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (isTablet) 108 else 88)))
        val order = if (isCh) listOf(-1, 0, 1, 2, 3) else s.bands.indices.toList()
        fun stepBand(dir: Int) {
            val i = order.indexOf(ovBand).coerceAtLeast(0)
            ovBand = order[(i + dir + order.size) % order.size]
            refreshOverview()
        }
        bar.addView(chip("◀") { stepBand(-1) })

        fun band() = s.bands[ovBand.coerceIn(0, s.bands.size - 1)]
        // Controles de banda
        val bandCtl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(bandCtl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val typeNames = arrayOf("Low Cut", "Low Shelf", "PEQ", "VEQ", "High Shelf", "High Cut")
        val typeChip = chip("PEQ") { if (ovBand >= 0) showTypeMenu(s, ovBand) }
        bandCtl.addView(typeChip)
        ovFast.add {
            typeChip.text = "B${ovBand.coerceAtLeast(0) + 1} · ${typeNames.getOrElse(band().type) { "?" }} ▾"
            setChip(typeChip, eqBandColor(ovBand.coerceAtLeast(0)), Color.BLACK)
        }
        val knobs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bandCtl.addView(knobs, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addKnob(knobs, "Freq", { band().f }, { v -> band().f = v; sendF("$b/eq/${ovBand.coerceIn(0, s.bands.size - 1) + 1}/f", v); eq.invalidate() },
            { Conv.freqText(Conv.eqFreq(it)) }, maxStep = 0.008f)
        addKnob(knobs, "Q", { band().q }, { v -> band().q = v; sendF("$b/eq/${ovBand.coerceIn(0, s.bands.size - 1) + 1}/q", v); eq.invalidate() },
            { String.format("%.1f", Conv.eqQ(it)) }, maxStep = 0.015f)
        addKnob(knobs, "Gain", { band().g }, { v -> band().g = v; sendF("$b/eq/${ovBand.coerceIn(0, s.bands.size - 1) + 1}/g", v); eq.invalidate() },
            { val t = band().type; if (t == 0 || t == 5) "—" else String.format("%+.1f dB", Conv.eqGain(it)) }, maxStep = 1f / 60f)
        bandCtl.addView(chip("0 dB") {
            band().g = Conv.eqGainF(0f)
            sendF("$b/eq/${ovBand.coerceIn(0, s.bands.size - 1) + 1}/g", band().g)
            refreshOverview()
        })

        // Controles de LowCut
        val lcCtl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(lcCtl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        if (isCh) {
            val lcOn = chip("Off") { s.hpOn = !s.hpOn; sendI("$b/preamp/hpon", if (s.hpOn) 1 else 0); refreshOverview() }
            lcCtl.addView(lcOn)
            ovFast.add {
                lcOn.text = if (s.hpOn) "LowCut ON" else "LowCut OFF"
                setChip(lcOn, if (s.hpOn) Color.parseColor("#B3262B") else cBtn, Color.WHITE)
            }
            val lk = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            lcCtl.addView(lk, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            addKnob(lk, "Lowcut", { s.hpf }, { v -> s.hpf = v; sendF("$b/preamp/hpf", v); eq.lowCutHz = Conv.hpfHz(v); eq.invalidate() },
                { Conv.freqText(Conv.hpfHz(it)) }, maxStep = 0.015f)
            lk.addView(View(this), LinearLayout.LayoutParams(0, 1, 1.5f))
        }
        ovFast.add {
            bandCtl.visibility = if (ovBand >= 0) View.VISIBLE else View.GONE
            lcCtl.visibility = if (ovBand < 0) View.VISIBLE else View.GONE
        }
        bar.addView(chip("▶") { stepBand(1) })
    }

    private fun eqBandColor(i: Int) = intArrayOf(
        Color.parseColor("#22C7C7"), Color.parseColor("#D84BD8"),
        Color.parseColor("#E3D23A"), Color.parseColor("#FF9A2E"),
        Color.parseColor("#4FA3FF"), Color.parseColor("#7BE36A")
    )[i.coerceIn(0, 5)]

    // ---- Compresor

    private fun pageComp(s: Strip, content: LinearLayout) {
        val b = s.base
        val c = box(content, null, if (isTablet) 1.3f else 2.1f)
        addCycleTop("COMP OFF", "COMP ON", { if (s.dynOn) 1 else 0 }, { i -> s.dynOn = i == 1; sendI("$b/dyn/on", i) })
        addCycleTop("KEY OFF", "KEY ON", { ci("$b/dyn/filter/on") }, { i -> sendI("$b/dyn/filter/on", i) })
        val cg = DynView(this).apply {
            isGate = false; accent = ovAcc
            onThreshold = { db -> s.dynThr = Conv.dynThrF(db); sendF("$b/dyn/thr", s.dynThr) }
            onRatio = { i -> s.dynRatio = i; sendI("$b/dyn/ratio", i) }
            onKnee = { k -> sendF("$b/dyn/knee", (k / 20f).coerceIn(0f, 1f)) }
            onMakeup = { g -> sendF("$b/dyn/mgain", (g / 24f).coerceIn(0f, 1f)) }
            onReset = { k ->
                when (k) {
                    0 -> { s.dynThr = 1f; sendF("$b/dyn/thr", 1f) }
                    1 -> { s.dynRatio = 3; sendI("$b/dyn/ratio", 3) }
                    2 -> sendF("$b/dyn/knee", 0.2f)
                    3 -> sendF("$b/dyn/mgain", 0f)
                }
                refreshOverview()
            }
        }
        c.addView(cg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val ch = HistoryView(this).apply { accent = ovAcc }
        c.addView(ch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (isTablet) 90 else 40)).apply { topMargin = px(4) })
        bindDyn(s, cg, ch, false)
        if (isTablet) c.addView(envFor(s, "dyn"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(78)).apply { topMargin = px(4) })

        val k = box(content, null, if (isTablet) 1.35f else 1f)
        val r1 = krow(k)
        addKnob(r1, "Attack", { cf("$b/dyn/attack") }, { v -> sendF("$b/dyn/attack", v) }, { msText(120f * it) })
        addKnob(r1, "Hold", { cf("$b/dyn/hold") }, { v -> sendF("$b/dyn/hold", v) }, { msText(holdMs(it)) })
        addKnob(r1, "Release", { cf("$b/dyn/release") }, { v -> sendF("$b/dyn/release", v) }, { msText(relMs(it)) })
        val r2 = krow(k)
        addKnob(r2, "Ratio", { s.dynRatio / 11f }, { v ->
            s.dynRatio = Math.round(v * 11).coerceIn(0, 11); sendI("$b/dyn/ratio", s.dynRatio); refreshOverview()
        }, { Conv.RATIOS[Math.round(it * 11).coerceIn(0, 11)] + ":1" }, steps = 11, maxStep = 0.04f)
        addKnob(r2, "Thr", { s.dynThr }, { v -> s.dynThr = v; sendF("$b/dyn/thr", v); refreshOverview() },
            { String.format("%.1f dB", Conv.dynThr(it)) }, maxStep = 1f / 60f)
        addKnob(r2, "Knee", { cf("$b/dyn/knee") }, { v -> sendF("$b/dyn/knee", v) }, { String.format("%.0f", 5f * it) }, steps = 5, maxStep = 0.05f)
        val r3 = krow(k)
        addKnob(r3, "Gain", { cf("$b/dyn/mgain") }, { v -> sendF("$b/dyn/mgain", v) }, { String.format("%.1f dB", 24f * it) }, maxStep = 1f / 48f)
        addKnob(r3, "Mix", { cf("$b/dyn/mix", 1f) }, { v -> sendF("$b/dyn/mix", v) }, { String.format("%.0f %%", 100f * it) })
        addKnob(r3, "Key Freq", { cf("$b/dyn/filter/f", 0.5f) }, { v -> sendF("$b/dyn/filter/f", v) },
            { Conv.freqText(Conv.eqFreq(it)) }, maxStep = 0.01f)
        val r4 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        k.addView(r4)
        addCycle(r4, "COMP", "EXP", { ci("$b/dyn/mode") }, { i -> sendI("$b/dyn/mode", i) })
        addCycle(r4, "PEAK", "RMS", { ci("$b/dyn/det") }, { i -> sendI("$b/dyn/det", i) })
        addCycle(r4, "LIN", "LOG", { ci("$b/dyn/env") }, { i -> sendI("$b/dyn/env", i) })
        addCycle(r4, "AUTO OFF", "AUTO ON", { ci("$b/dyn/auto") }, { i -> sendI("$b/dyn/auto", i) })
    }

    // ---- Envios

    private fun pageSends(s: Strip, content: LinearLayout) {
        for (k in 0 until s.sendCount()) {
            val col = box(content, null, 1f)
            val title = TextView(this).apply {
                textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setSingleLine(true)
                background = roundBg(Color.parseColor(if (k < 6) "#1E3550" else "#35204F"), 6)
                setPadding(px(2), px(3), px(2), px(3))
            }
            col.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val value = TextView(this).apply { textSize = 11f; setTextColor(cMuted); gravity = Gravity.CENTER }
            col.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val f = VFader(this)
            f.accent = if (k < 6) Color.parseColor("#4FA3FF") else Color.parseColor("#B07CFF")
            f.onChange = { v -> s.sends[k] = v; sendF(String.format("%s/mix/%02d/level", s.base, k + 1), v); value.text = Conv.faderText(v) }
            col.addView(f, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            ovFast.add {
                title.text = if (k < 6) Mix.busName[k].ifBlank { "MON ${k + 1}" } else Mix.fxName[k - 6].ifBlank { "FX ${k - 5}" }
                if (!f.dragging) { f.value = s.sends[k]; f.invalidate() }
                value.text = Conv.faderText(s.sends[k])
            }
            ovMeters.add { f.meterDb = s.meter; f.peakDb = s.peakHold; f.invalidate() }
            if (s.kind != Kind.FXR) {
                val addr = String.format("%s/mix/%02d/tap", s.base, k + 1)
                val tap = chip("Post") {
                    val opts = tapNames.toTypedArray()
                    dlg().setTitle("Punto de envío · ${title.text}")
                        .setItems(opts) { _, which -> sendI(addr, which); if (s.kind == Kind.CH && s.num == 1 && k < 6) Mix.busTap[k] = which; refreshOverview() }
                        .show()
                }
                tap.textSize = 11f
                tap.setPadding(px(2), px(6), px(2), px(6))
                col.addView(fullW(tap))
                ovFast.add { tap.text = tapNames.getOrElse(ci(addr, 4)) { "?" } }
            }
        }
    }

    // ---- LR

    private fun pageLr(s: Strip, content: LinearLayout) {
        val b = s.base
        val bx = box(content, "Salida LR", 1f)
        addToggle(bx, "Asignado a LR", { ci("$b/mix/lr", 1) == 1 }, { v -> sendI("$b/mix/lr", if (v) 1 else 0) })
        val r = krow(bx)
        addKnob(r, "Pan", { cf("$b/mix/pan", 0.5f) }, { v -> sendF("$b/mix/pan", v) }, {
            val p = Math.round(-100f + 200f * it)
            when { p == 0 -> "C"; p < 0 -> "L${-p}"; else -> "R$p" }
        }, maxStep = 0.01f)
        bx.addView(label("Doble toque en el fader de la derecha = 0 dB."))
        box(content, null, 1f).addView(label("Nivel de entrada (pre fader) en el medidor del fader.", 13f))
    }
}
