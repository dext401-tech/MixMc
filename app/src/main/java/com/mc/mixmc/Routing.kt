package com.mc.mixmc

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import kotlin.math.max

/** Listas verificadas de la XR18 para el ruteo. */
object RouteLists {
    val SRC = arrayOf("CH 1", "CH 2", "CH 3", "CH 4", "CH 5", "CH 6", "CH 7", "CH 8", "CH 9", "CH 10", "CH 11", "CH 12",
        "CH 13", "CH 14", "CH 15", "CH 16", "AUX L", "AUX R", "FX1 L", "FX1 R", "FX2 L", "FX2 R", "FX3 L", "FX3 R", "FX4 L", "FX4 R",
        "MON 1", "MON 2", "MON 3", "MON 4", "MON 5", "MON 6", "FX 1", "FX 2", "FX 3", "FX 4", "LR L", "LR R")
    val TAP = arrayOf("IN analógica", "IN analógica+M", "IN", "IN+M", "PRE EQ", "PRE EQ+M", "POST EQ", "POST EQ+M", "PRE", "PRE+M", "POST")
    val TAP_SHORT = arrayOf("AIN", "AIN+M", "IN", "IN+M", "PRE EQ", "PREQ+M", "POST EQ", "PSEQ+M", "PRE", "PRE+M", "POST")
    val MAIN = arrayOf("LR", "MON", "USB 1-2", "USB 3-4", "USB 5-6", "USB 7-8", "USB 9-10", "USB 11-12", "USB 13-14", "USB 15-16", "USB 17-18")
    val INSRC = Array(19) { if (it < 16) "IN %02d".format(it + 1) else if (it == 16) "AUX L" else if (it == 17) "AUX R" else "OFF" }
    val USBM = Array(18) { "USB %02d".format(it + 1) }
    fun srcColor(i: Int): Int = when {
        i < 16 -> 0xFF78C8FF.toInt()
        i < 18 -> 0xFFC8C8D2.toInt()
        i < 26 -> 0xFFF07828.toInt()
        i < 32 -> 0xFFF5C828.toInt()
        i < 36 -> 0xFF8A7CFF.toInt()
        else -> 0xFF3DDC84.toInt()
    }
}

/** Matriz tipo patchbay: filas = salidas, columnas = fuentes. */
@SuppressLint("ViewConstructor")
class RouteMatrix(ctx: Context, private val rows: Int, private val getSrc: (Int) -> Int, private val onPick: (Int, Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    val cell get() = 50 * d
    val headH get() = 30 * d
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((RouteLists.SRC.size * cell + 8 * d).toInt(), (headH + rows * cell + 4 * d).toInt())
    override fun onDraw(c: Canvas) {
        tp.textSize = 10.5f * d
        for ((j, s) in RouteLists.SRC.withIndex()) { tp.color = RouteLists.srcColor(j); c.drawText(s, j * cell + cell / 2, headH - 10 * d, tp) }
        for (i in 0 until rows) {
            val sel = getSrc(i)
            for (j in RouteLists.SRC.indices) {
                val x = j * cell; val y = headH + i * cell
                p.color = 0xFF161A21.toInt(); c.drawRoundRect(x + 3 * d, y + 3 * d, x + cell - 3 * d, y + cell - 3 * d, 8 * d, 8 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1f * d; p.color = 0xFF2C3240.toInt()
                c.drawRoundRect(x + 3 * d, y + 3 * d, x + cell - 3 * d, y + cell - 3 * d, 8 * d, 8 * d, p); p.style = Paint.Style.FILL
                if (j == sel) {
                    p.color = RouteLists.srcColor(j); c.drawRoundRect(x + 7 * d, y + 7 * d, x + cell - 7 * d, y + cell - 7 * d, 8 * d, 8 * d, p)
                    p.color = 0xFF141414.toInt(); c.drawCircle(x + cell / 2, y + cell / 2, 6 * d, p)
                }
            }
        }
    }
    private var dx = 0f; private var dy = 0f
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dx = e.x; dy = e.y }
            MotionEvent.ACTION_UP -> if (kotlin.math.abs(e.x - dx) < 12 * d && kotlin.math.abs(e.y - dy) < 12 * d && e.y > headH) {
                val i = ((e.y - headH) / cell).toInt(); val j = (e.x / cell).toInt()
                if (i in 0 until rows && j in RouteLists.SRC.indices) { onPick(i, j); invalidate() }
            }
        }
        return true
    }
}

class RoutingUi(
    private val ctx: Context,
    private val layer: FrameLayout,
    private val send: (String, Any) -> Unit,
    private val query: (List<String>) -> Unit,
    private val post: (Long, () -> Unit) -> Unit
) {
    private val d = ctx.resources.displayMetrics.density
    private fun px(v: Int) = (v * d).toInt()
    private val green = 0xFF3DDC84.toInt()
    var isOpen = false; private set
    private var tab = 1
    private val refreshers = ArrayList<() -> Unit>()

    private fun ci(a: String, def: Int = 0): Int = Mix.cache[a]?.toI() ?: def

    private fun chip(text: String, bg: Int = 0xFF262B35.toInt(), fg: Int = Color.WHITE, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            this.text = text; textSize = 14f; setTextColor(fg); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            setPadding(px(12), px(8), px(12), px(8))
            background = GradientDrawable().apply { cornerRadius = 10 * d; setColor(bg) }
            setOnClickListener { onClick() }
        }

    private fun pickList(title: String, items: Array<String>, cur: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(ctx, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
            .setSingleChoiceItems(items, cur) { dlg, w -> onPick(w); dlg.dismiss() }
            .setNegativeButton("Cancelar", null).show()
    }

    fun open() {
        isOpen = true; layer.visibility = View.VISIBLE
        val q = ArrayList<String>()
        for (n in 1..6) { q.add("/routing/aux/%02d/src".format(n)); q.add("/routing/aux/%02d/pos".format(n)) }
        for (n in 1..16) { q.add("/routing/p16/%02d/src".format(n)); q.add("/routing/p16/%02d/pos".format(n)) }
        for (n in 1..18) { q.add("/routing/usb/%02d/src".format(n)); q.add("/routing/usb/%02d/pos".format(n)) }
        for (n in 1..2) q.add("/routing/main/%02d/src".format(n))
        for (n in 1..16) { q.add("/ch/%02d/config/insrc".format(n)); q.add("/ch/%02d/config/rtnsrc".format(n)); q.add("/ch/%02d/preamp/rtnsw".format(n)) }
        query(q)
        build()
        post(700L) { if (isOpen) refresh() }
    }

    fun close() { isOpen = false; layer.visibility = View.GONE; layer.removeAllViews(); refreshers.clear() }
    fun back(): Boolean { if (!isOpen) return false; close(); return true }
    fun refresh() { if (isOpen) for (f in refreshers) f() }

    private fun build() {
        layer.removeAllViews(); refreshers.clear()
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(px(8), px(6), px(8), px(6)) }
        layer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(chip("✕") { close() })
        bar.addView(TextView(ctx).apply { text = "RUTEO"; textSize = 21f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); setPadding(px(12), 0, px(12), 0) })
        val tabs = listOf("Entradas", "Salidas Aux", "Ultranet P16", "USB (grabar)", "Main / Audífonos")
        val ts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, n) in tabs.withIndex()) ts.addView(chip(n, if (i == tab) green else 0xFF262B35.toInt(), if (i == tab) Color.BLACK else Color.WHITE) { tab = i; build() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(5) })
        bar.addView(HorizontalScrollView(ctx).apply { addView(ts); isHorizontalScrollBarEnabled = false }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(8), 0, px(30)) }
        root.addView(ScrollView(ctx).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        when (tab) {
            0 -> buildInputs(content)
            1 -> buildMatrix(content, "aux", 6, "AUX OUT")
            2 -> buildMatrix(content, "p16", 16, "ULTRANET")
            3 -> buildMatrix(content, "usb", 18, "USB")
            else -> buildMain(content)
        }
    }

    private fun hint(parent: LinearLayout, s: String) = parent.addView(TextView(ctx).apply { text = s; textSize = 13f; setTextColor(0xFF969EB0.toInt()); setPadding(px(4), px(2), px(4), px(8)) })

    private fun buildMatrix(content: LinearLayout, kind: String, n: Int, name: String) {
        hint(content, "Toca un cuadrito para mandar esa fuente a la salida. A la derecha eliges de qué punto sale la señal.")
        val rowLine = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val m = RouteMatrix(ctx, n, { i -> ci("/routing/$kind/%02d/src".format(i + 1), -1) }) { i, j ->
            val a = "/routing/$kind/%02d/src".format(i + 1); Mix.cache[a] = j; send(a, j)
        }
        labels.addView(View(ctx), LinearLayout.LayoutParams(px(120), m.headH.toInt()))
        for (i in 0 until n) {
            labels.addView(TextView(ctx).apply {
                text = "$name ${i + 1}"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
                setPadding(px(12), 0, px(6), 0)
                background = GradientDrawable().apply { cornerRadius = 10 * d; setColor(0xFF1A1E26.toInt()) }
            }, LinearLayout.LayoutParams(px(120), m.cell.toInt() - px(6)).apply { setMargins(0, px(3), 0, px(3)) })
        }
        rowLine.addView(labels)
        rowLine.addView(HorizontalScrollView(ctx).apply { addView(m) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val taps = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(px(6), 0, 0, 0) }
        taps.addView(TextView(ctx).apply { text = "PUNTO"; textSize = 11f; setTextColor(0xFF969EB0.toInt()); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(px(96), m.headH.toInt()))
        for (i in 0 until n) {
            val a = "/routing/$kind/%02d/pos".format(i + 1)
            lateinit var tv: TextView
            tv = chip(RouteLists.TAP_SHORT.getOrElse(ci(a, 10)) { "?" }) {
                pickList("Punto de $name ${i + 1}", RouteLists.TAP, ci(a, 10)) { w -> Mix.cache[a] = w; send(a, w); tv.text = RouteLists.TAP_SHORT[w] }
            }
            refreshers.add { tv.text = RouteLists.TAP_SHORT.getOrElse(ci(a, 10)) { "?" } }
            taps.addView(tv, LinearLayout.LayoutParams(px(96), m.cell.toInt() - px(6)).apply { setMargins(0, px(3), 0, px(3)) })
        }
        rowLine.addView(taps)
        refreshers.add { m.invalidate() }
        content.addView(rowLine)
    }

    private fun buildMain(content: LinearLayout) {
        hint(content, "Qué sale por las salidas principales y por los audífonos.")
        for ((i, n) in listOf("SALIDA PRINCIPAL (Main)", "AUDÍFONOS (Phones)").withIndex()) {
            val a = "/routing/main/%02d/src".format(i + 1)
            content.addView(TextView(ctx).apply { text = n; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); setPadding(px(4), px(10), 0, px(4)) })
            val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            val chips = ArrayList<TextView>()
            var r: LinearLayout? = null
            for ((k, s) in RouteLists.MAIN.withIndex()) {
                if (k % 6 == 0) { r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }; grid.addView(r) }
                val c = chip(s) { Mix.cache[a] = k; send(a, k); refresh() }
                chips.add(c)
                r?.addView(c, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
            val left = 6 - RouteLists.MAIN.size % 6
            if (left in 1..5) for (k in 0 until left) r?.addView(View(ctx), LinearLayout.LayoutParams(0, px(48), 1f))
            val paint = {
                val cur = ci(a, 0)
                for ((k, c) in chips.withIndex()) {
                    (c.background as GradientDrawable).setColor(if (k == cur) green else 0xFF262B35.toInt())
                    c.setTextColor(if (k == cur) Color.BLACK else Color.WHITE)
                }
            }
            paint(); refreshers.add(paint)
            content.addView(grid)
        }
    }

    private fun buildInputs(content: LinearLayout) {
        hint(content, "De dónde viene cada canal: la entrada física de la consola o una pista del USB (para soundcheck virtual).")
        val cols = if (ctx.resources.configuration.smallestScreenWidthDp >= 600) 4 else 3
        var r: LinearLayout? = null
        for (ch in 1..16) {
            if ((ch - 1) % cols == 0) { r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }; content.addView(r) }
            val inA = "/ch/%02d/config/insrc".format(ch); val usbA = "/ch/%02d/config/rtnsrc".format(ch); val swA = "/ch/%02d/preamp/rtnsw".format(ch)
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; setPadding(px(10), px(8), px(10), px(10))
                background = GradientDrawable().apply { cornerRadius = 14 * d; setColor(0xFF1A1E26.toInt()); setStroke(px(1), 0xFF2C3240.toInt()) }
            }
            val st = Mix.strips.getOrNull(ch - 1)
            card.addView(TextView(ctx).apply { text = "CH $ch  ${st?.name ?: ""}"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(0xFF78C8FF.toInt()) })
            val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            lateinit var inC: TextView; lateinit var usbC: TextView
            fun paint() {
                val usb = ci(swA, 0) == 1
                inC.text = RouteLists.INSRC.getOrElse(ci(inA, ch - 1)) { "?" }
                usbC.text = RouteLists.USBM.getOrElse(ci(usbA, ch - 1)) { "?" }
                (inC.background as GradientDrawable).setColor(if (!usb) green else 0xFF262B35.toInt()); inC.setTextColor(if (!usb) Color.BLACK else Color.WHITE)
                (usbC.background as GradientDrawable).setColor(if (usb) 0xFF5AB4FF.toInt() else 0xFF262B35.toInt()); usbC.setTextColor(if (usb) Color.BLACK else Color.WHITE)
            }
            inC = chip("IN") {
                if (ci(swA, 0) == 1) { Mix.cache[swA] = 0; send(swA, 0); paint() }
                else pickList("Entrada de CH $ch", RouteLists.INSRC, ci(inA, ch - 1)) { w -> Mix.cache[inA] = w; send(inA, w); paint() }
            }
            usbC = chip("USB") {
                if (ci(swA, 0) == 0) { Mix.cache[swA] = 1; send(swA, 1); paint() }
                else pickList("Pista USB de CH $ch", RouteLists.USBM, ci(usbA, ch - 1)) { w -> Mix.cache[usbA] = w; send(usbA, w); paint() }
            }
            line.addView(inC, LinearLayout.LayoutParams(0, px(44), 1f).apply { setMargins(0, px(6), px(4), 0) })
            line.addView(usbC, LinearLayout.LayoutParams(0, px(44), 1f).apply { setMargins(px(4), px(6), 0, 0) })
            card.addView(line)
            card.addView(TextView(ctx).apply { text = "toca el activo para cambiar la entrada o la pista"; textSize = 10.5f; setTextColor(0xFF6E7586.toInt()); setPadding(0, px(4), 0, 0) })
            paint(); refreshers.add { paint() }
            r?.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
        }
        val left = cols - 16 % cols
        if (left in 1 until cols) for (k in 0 until left) r?.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
    }
}
