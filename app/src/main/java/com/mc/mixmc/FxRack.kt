package com.mc.mixmc

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.*

/** Parametro de un efecto: kind 0 lineal, 1 logaritmico, 2 lista (labels). */
class FxP(val name: String, val kind: Int, val min: Float, val max: Float, val unit: String,
          val labels: Array<String>?, val isInt: Boolean) {
    val isToggle get() = kind == 2 && labels != null && labels.size == 2
    fun steps() = labels?.size ?: 0

    /** Valor real a partir del normalizado (o del indice si es lista). */
    fun real(v: Float): Float = when (kind) {
        0 -> min + (max - min) * v
        1 -> min * (max / min).pow(v)
        else -> v
    }

    fun text(v: Float): String {
        if (kind == 2) {
            val l = labels ?: return v.toInt().toString()
            return l[v.roundToInt().coerceIn(0, l.size - 1)] + (if (unit.isNotEmpty() && unit != "%") " $unit" else "")
        }
        val r = real(v)
        return when (unit) {
            "Hz" -> if (r >= 1000f) String.format("%.1fk", r / 1000f) else if (r < 10f) String.format("%.2f Hz", r) else String.format("%.0f Hz", r)
            "ms" -> if (r >= 1000f) String.format("%.2f s", r / 1000f) else if (r < 10f) String.format("%.1f ms", r) else String.format("%.0f ms", r)
            "s" -> String.format("%.2f s", r)
            "dB" -> String.format("%+.1f dB", r)
            "%" -> String.format("%.0f %%", r)
            "m" -> String.format("%.0f m", r)
            "deg" -> String.format("%.0f°", r)
            else -> if (max - min > 20f) String.format("%.0f", r) else String.format("%.2f", r)
        }
    }
}

class FxType(val id: Int, val code: String, val title: String, val cat: String,
             val params: Array<FxP>, val defaults: FloatArray)

/** Familias: nombre, color y estilo del panel. */
object FxFam {
    val order = listOf("rev", "revx", "dly", "mod", "cmb", "eq", "dyn", "pit", "dist", "amp", "spat")
    fun name(c: String) = when (c) {
        "rev" -> "Reverb"; "revx" -> "Reverb especial"; "dly" -> "Delay"; "mod" -> "Modulación"
        "cmb" -> "Combinados"; "eq" -> "EQ"; "dyn" -> "Dinámica"; "pit" -> "Pitch"
        "dist" -> "Distorsión"; "amp" -> "Guitarra"; else -> "Espacial"
    }
    fun color(c: String): Int = when (c) {
        "rev" -> 0xFF5AB4FF.toInt(); "revx" -> 0xFF9682FF.toInt(); "dly" -> 0xFF5AF0B4.toInt()
        "mod" -> 0xFFE182FF.toInt(); "cmb" -> 0xFFFFBE5A.toInt(); "eq" -> 0xFF78D25A.toInt()
        "dyn" -> 0xFFF06E50.toInt(); "pit" -> 0xFF5AF0F0.toInt(); "dist" -> 0xFFFF6A3C.toInt()
        "amp" -> 0xFFF0AA3C.toInt(); else -> 0xFFF0D278.toInt()
    }
    /** base, texto, acento, tapa de perilla */
    fun style(c: String): IntArray = when (c) {
        "rev" -> intArrayOf(0xFF1A284E.toInt(), 0xFFE1EBFF.toInt(), 0xFF5AB4FF.toInt(), 0xFF141822.toInt())
        "revx" -> intArrayOf(0xFF2C2260.toInt(), 0xFFE6E1FF.toInt(), 0xFF9682FF.toInt(), 0xFF181428.toInt())
        "dly" -> intArrayOf(0xFF1C5C4E.toInt(), 0xFFEBFFF8.toInt(), 0xFF5AF0B4.toInt(), 0xFF121E1A.toInt())
        "mod" -> intArrayOf(0xFF4E286E.toInt(), 0xFFF5E6FF.toInt(), 0xFFE182FF.toInt(), 0xFF1E1428.toInt())
        "cmb" -> intArrayOf(0xFF96521E.toInt(), 0xFFFFF0E1.toInt(), 0xFFFFBE5A.toInt(), 0xFF28180E.toInt())
        "eq" -> intArrayOf(0xFFCDCDC8.toInt(), 0xFF28282C.toInt(), 0xFF3CAA5A.toInt(), 0xFF28282C.toInt())
        "dyn" -> intArrayOf(0xFFA08A62.toInt(), 0xFF281E14.toInt(), 0xFFDC5A28.toInt(), 0xFF2D231C.toInt())
        "pit" -> intArrayOf(0xFF146E76.toInt(), 0xFFE1FFFF.toInt(), 0xFF5AF0F0.toInt(), 0xFF0E2224.toInt())
        "dist" -> intArrayOf(0xFF8C181C.toInt(), 0xFFFFE6DC.toInt(), 0xFFFF963C.toInt(), 0xFF191414.toInt())
        "amp" -> intArrayOf(0xFF1E1E20.toInt(), 0xFFF0C878.toInt(), 0xFFF0AA3C.toInt(), 0xFF0F0F10.toInt())
        else -> intArrayOf(0xFFC8AA50.toInt(), 0xFF32260A.toInt(), 0xFF7A5A10.toInt(), 0xFF28200E.toInt())
    }
    fun isLight(c: String) = c == "eq" || c == "dyn" || c == "spat"
}

/** Ayudas cortas en espanol para cada perilla. */
object FxHelp {
    private val map = listOf(
        "pre delay" to "espera antes de sonar", "decay" to "largo de la cola", "size" to "tamaño del lugar",
        "damping" to "apaga agudos de la cola", "diffus" to "densidad", "tail gain" to "volumen de la cola",
        "bass mult" to "cola en graves", "spread" to "apertura estéreo", "shape" to "forma", "mod speed" to "movimiento",
        "modulation" to "movimiento", "spin" to "giro", "echo" to "eco", "attack" to "rapidez", "hold" to "mantiene",
        "release" to "suelta", "time" to "separación del eco", "feed" to "repeticiones", "factor" to "subdivisión",
        "offset" to "desfase L/R", "lo cut" to "quita graves", "low cut" to "quita graves", "hi cut" to "quita agudos",
        "high cut" to "quita agudos", "mix" to "cantidad de efecto", "speed" to "velocidad", "width" to "profundidad",
        "depth" to "profundidad", "resonance" to "resonancia", "stages" to "etapas", "wave" to "forma de onda",
        "phase" to "fase L/R", "semitone" to "semitonos", "cent" to "afinación fina", "input" to "cuánto entra",
        "threshold" to "umbral", "peak reduction" to "cuánto comprime", "squeeze" to "aprieta", "knee" to "suavidad",
        "output" to "volumen de salida", "out gain" to "volumen de salida", "drive" to "saturación", "even" to "armónicos pares",
        "odd" to "armónicos impares", "bass" to "graves", "treble" to "agudos", "mid" to "medios", "hi " to "agudos",
        "lo " to "graves", "level" to "volumen", "gain" to "ganancia", "pan" to "paneo", "balance" to "balance",
        "bias" to "carácter", "ratio" to "proporción", "voice" to "tipo de voz", "mode" to "modo", "active" to "encendido",
        "transformer" to "color de transformador", "solo" to "escuchar solo", "tone" to "tono", "dry" to "señal limpia",
        "mono" to "mono", "x-feed" to "cruce L/R", "stereo" to "estéreo", "punch" to "golpe", "crunch" to "crujido",
        "buzz" to "zumbido", "preamp" to "preamp", "harmon" to "armónicos", "density" to "densidad", "freq" to "frecuencia"
    )
    fun hint(n: String): String {
        val s = n.lowercase() + " "
        for ((k, v) in map) if (s.startsWith(k) || s.contains(" $k") || s.contains(k)) return v
        return ""
    }
    fun label(n: String): String {
        val u = n.uppercase()
        return if (u.length > 13) u.replace("FREQUENCY", "FREQ").replace("FEEDBACK", "FEED").replace("RESONANCE", "RESO")
            .replace("MODULATION", "MOD").replace("ENVELOPE", "ENV").take(14) else u
    }
}

/** Dibujo (frente) de cada efecto: res/drawable-nodpi/fxp_<id>.png */
object FxArt {
    private val cache = HashMap<Int, Bitmap?>()
    fun get(ctx: Context, id: Int): Bitmap? = cache.getOrPut(id) {
        val r = ctx.resources.getIdentifier("fxp_$id", "drawable", ctx.packageName)
        if (r == 0) null else try {
            BitmapFactory.decodeResource(ctx.resources, r, BitmapFactory.Options().apply { inScaled = false })
        } catch (_: Exception) { null }
    }
}

/** Interfaz del rack: resumen de 4 racks, selector por grupos y panel interactivo. */
class FxRackUi(
    private val ctx: Context,
    private val layer: FrameLayout,
    private val send: (String, Any) -> Unit,
    private val query: (List<String>) -> Unit,
    private val post: (Long, () -> Unit) -> Unit
) {
    private val d = ctx.resources.displayMetrics.density
    private fun px(v: Int) = (v * d).toInt()
    var isOpen = false; private set
    private var screen = 0 // 0 resumen, 1 selector, 2 panel
    private var slot = 0
    private var cat = "rev"
    private val live = ArrayList<View>()
    private var shownType = IntArray(4) { -2 }

    fun open(s: Int = -1) {
        isOpen = true; layer.visibility = View.VISIBLE
        if (s in 0..3) {
            slot = s; screen = if (Mix.fxType[s] >= 0) 2 else 1
            FxCatalog.types.getOrNull(Mix.fxType[s])?.let { cat = it.cat }
        } else screen = 0
        build()
    }

    fun close() { isOpen = false; layer.visibility = View.GONE; layer.removeAllViews(); live.clear() }

    /** Atras: regresa un nivel. Devuelve true si lo manejo. */
    fun back(): Boolean {
        if (!isOpen) return false
        if (screen == 0) close() else { screen = 0; build() }
        return true
    }

    fun tick() { if (isOpen) for (v in live) v.invalidate() }

    /** Llamado cuando llegan datos de la consola. */
    fun onChanged() {
        if (!isOpen) return
        val changedType = (0..3).any { shownType[it] != Mix.fxType[it] }
        if (changedType && screen != 1) build() else tick()
    }

    fun requestParams(n: Int) {
        val t = Mix.fxType.getOrNull(n) ?: return
        val type = FxCatalog.types.getOrNull(t) ?: return
        query((1..type.params.size).map { String.format("/fx/%d/par/%02d", n + 1, it) })
    }

    private fun chip(text: String, bg: Int = 0xFF262B35.toInt(), fg: Int = Color.WHITE, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            this.text = text; textSize = 15f; setTextColor(fg); gravity = Gravity.CENTER
            setPadding(px(14), px(8), px(14), px(8)); setTypeface(null, Typeface.BOLD)
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 10 * d; setColor(bg) }
            setOnClickListener { onClick() }
        }

    private fun topBar(title: String, extra: List<View> = emptyList()): LinearLayout {
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(6), px(4), px(6), px(4)) }
        bar.addView(chip(if (screen == 0) "✕" else "◀") { back() })
        bar.addView(TextView(ctx).apply {
            text = title; textSize = 19f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); setPadding(px(12), 0, px(8), 0); setSingleLine(true)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for (v in extra) bar.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6) })
        return bar
    }

    private fun build() {
        layer.removeAllViews(); live.clear()
        for (i in 0..3) shownType[i] = Mix.fxType[i]
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(px(6), px(4), px(6), px(6)) }
        layer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        when (screen) {
            0 -> buildOverview(root)
            1 -> buildPicker(root)
            else -> buildPanel(root)
        }
    }

    // ---------- Resumen ----------
    private fun buildOverview(root: LinearLayout) {
        root.addView(topBar("RACK DE EFECTOS"))
        for (r in 0..1) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            for (c in 0..1) {
                val n = r * 2 + c
                val card = RackCard(ctx, n) { tapDown ->
                    slot = n
                    FxCatalog.types.getOrNull(Mix.fxType[n])?.let { cat = it.cat }
                    screen = if (tapDown || Mix.fxType[n] < 0) 1 else 2
                    build()
                }
                live.add(card)
                row.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
        }
    }

    // ---------- Selector ----------
    private fun buildPicker(root: LinearLayout) {
        root.addView(topBar("FX ${slot + 1} · Elige un efecto"))
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val lsv = ScrollView(ctx).apply { addView(left) }
        body.addView(lsv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.3f))
        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(px(6), 0, px(6), px(20)) }
        val rsv = ScrollView(ctx).apply { addView(grid) }
        body.addView(rsv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.7f))

        fun fillGrid() {
            grid.removeAllViews()
            val list = FxCatalog.types.filter { it.cat == cat }
            val cols = if (ctx.resources.displayMetrics.widthPixels / d > 900) 2 else 1
            var row: LinearLayout? = null
            for ((i, t) in list.withIndex()) {
                if (i % cols == 0) {
                    row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    grid.addView(row)
                }
                val sel = t.id == Mix.fxType[slot]
                val col = FxFam.color(t.cat)
                val cell = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(px(8), px(8), px(8), px(6))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 14 * d
                        setColor(if (sel) (col and 0x00FFFFFF) or 0x55000000 else 0xFF1E222B.toInt())
                        setStroke(px(if (sel) 3 else 1), if (sel) col else 0xFF303644.toInt())
                    }
                    setOnClickListener { pick(t) }
                }
                cell.addView(ImageView(ctx).apply {
                    adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
                    FxArt.get(ctx, t.id)?.let { setImageBitmap(it) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                cell.addView(TextView(ctx).apply {
                    text = t.title; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER
                    setPadding(0, px(6), 0, 0)
                })
                row?.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(5), px(5), px(5), px(5)) })
            }
            if (list.size % cols != 0) row?.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            rsv.scrollTo(0, 0)
        }

        val catChips = ArrayList<Pair<String, TextView>>()
        fun paintCats() {
            for ((c, tv) in catChips) {
                val col = FxFam.color(c); val sel = c == cat
                tv.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 12 * d
                    setColor(if (sel) (col and 0x00FFFFFF) or 0x66000000 else 0xFF22262F.toInt())
                    setStroke(px(if (sel) 3 else 1), if (sel) col else 0xFF323846.toInt())
                }
            }
        }
        for (c in FxFam.order) {
            val count = FxCatalog.types.count { it.cat == c }
            val tv = TextView(ctx).apply {
                text = "●  ${FxFam.name(c)}   ($count)"; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
                setPadding(px(14), px(14), px(10), px(14))
                setOnClickListener { cat = c; paintCats(); fillGrid() }
            }
            val sp = android.text.SpannableString(tv.text)
            sp.setSpan(android.text.style.ForegroundColorSpan(FxFam.color(c)), 0, 1, 0)
            tv.text = sp
            catChips.add(c to tv)
            left.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(px(4), px(4), px(4), px(4)) })
        }
        paintCats(); fillGrid()
    }

    private fun pick(t: FxType) {
        val n = slot
        send("/fx/${n + 1}/type", t.id)
        Mix.fxType[n] = t.id
        for (i in t.defaults.indices) Mix.fxPar[n][i] = t.defaults[i]
        screen = 2; build()
        post(450L) { requestParams(n) }
    }

    // ---------- Panel interactivo ----------
    private fun buildPanel(root: LinearLayout) {
        val t = FxCatalog.types.getOrNull(Mix.fxType[slot])
        if (t == null) { screen = 1; build(); return }
        val extra = ArrayList<View>()
        for (i in 0..3) extra.add(chip("FX ${i + 1}", if (i == slot) FxFam.color(t.cat) else 0xFF262B35.toInt(),
            if (i == slot) Color.BLACK else Color.WHITE) { slot = i; screen = if (Mix.fxType[i] >= 0) 2 else 1; build() })
        extra.add(chip("▼ Cambiar") { cat = t.cat; screen = 1; build() })
        extra.add(chip("Fábrica") {
            val items = ArrayList<Pair<String, Any>>()
            for (i in t.params.indices) {
                val v = t.defaults.getOrElse(i) { 0f }
                Mix.fxPar[slot][i] = v
                items.add(String.format("/fx/%d/par/%02d", slot + 1, i + 1) to (if (t.params[i].isInt) v.roundToInt() else v))
            }
            for ((a, v) in items) send(a, v)
            tick()
        })
        root.addView(topBar("FX ${slot + 1} · ${t.title}", extra))
        val panel = FxPanelView(ctx, slot) { idx, v ->
            val p = t.params[idx]
            send(String.format("/fx/%d/par/%02d", slot + 1, idx + 1), if (p.isInt) v.roundToInt() else v)
        }
        live.add(panel)
        val sv = ScrollView(ctx).apply { addView(panel) }
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }
}

/** Tarjeta de un rack en el resumen. */
@SuppressLint("ViewConstructor")
class RackCard(ctx: Context, private val n: Int, private val onTap: (Boolean) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()

    private fun meter(c: Canvas, x: Float, top: Float, bot: Float, db: Float) {
        val segs = 20; val h = (bot - top) / segs
        val lit = ((db + 60f) / 60f * segs).roundToInt().coerceIn(0, segs)
        for (i in 0 until segs) {
            val col = if (i < 13) 0xFF3CC85A.toInt() else if (i < 17) 0xFFF0C828.toInt() else 0xFFF03C32.toInt()
            p.color = if (i < lit) col else (col and 0x00FFFFFF) or 0x30000000
            c.drawRect(x, bot - (i + 1) * h + 1, x + 6 * d, bot - i * h - 1, p)
        }
    }

    private fun insertText(): String {
        val a = 2 * n + 1; val b = 2 * n + 2
        var l = ""; var rr = ""
        for (s in Mix.strips) if (s.kind == Kind.CH) {
            val on = Mix.cache["${s.base}/insert/on"]?.toI() ?: 0
            val sl = Mix.cache["${s.base}/insert/fxslot"]?.toI() ?: 0
            if (on != 0 && sl == a) l = s.display
            if (on != 0 && sl == b) rr = s.display
        }
        return if (l.isEmpty() && rr.isEmpty()) "envío por FX ${n + 1}  →  retorno FX RET ${n + 1}"
        else "insertado en:  L ${l.ifEmpty { "—" }}  ·  R ${rr.ifEmpty { "—" }}"
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = FxCatalog.types.getOrNull(Mix.fxType[n])
        val col = t?.let { FxFam.color(it.cat) } ?: 0xFF8A93A6.toInt()
        p.color = 0xFF1A1E26.toInt(); r.set(0f, 0f, w, h); c.drawRoundRect(r, 16 * d, 16 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF30364A.toInt(); c.drawRoundRect(r, 16 * d, 16 * d, p); p.style = Paint.Style.FILL
        val lv = Mix.fxL.getOrElse(n) { -90f }; val rv = Mix.fxR.getOrElse(n) { -90f }
        meter(c, 8 * d, 12 * d, h - 12 * d, lv); meter(c, 16 * d, 12 * d, h - 12 * d, lv)
        meter(c, w - 24 * d, 12 * d, h - 12 * d, rv); meter(c, w - 16 * d, 12 * d, h - 12 * d, rv)
        tp.color = Color.WHITE; tp.textSize = 30 * d; tp.textAlign = Paint.Align.LEFT
        c.drawText("${n + 1}", 34 * d, 40 * d, tp)
        if (t != null) {
            tp.textSize = 12 * d; val cn = FxFam.name(t.cat); val tw = tp.measureText(cn)
            p.color = (col and 0x00FFFFFF) or 0x44000000.toInt(); r.set(64 * d, 18 * d, 64 * d + tw + 16 * d, 40 * d); c.drawRoundRect(r, 8 * d, 8 * d, p)
            tp.color = col; c.drawText(cn, 72 * d, 34 * d, tp)
        }
        tp.color = 0xFFC8CEDC.toInt(); tp.textSize = 24 * d; tp.textAlign = Paint.Align.CENTER
        c.drawText("▼", w - 50 * d, 40 * d, tp)
        val nameY = h - 34 * d
        val bmp = t?.let { FxArt.get(context, it.id) }
        val areaT = 52 * d; val areaB = nameY - 24 * d; val areaL = 34 * d; val areaR = w - 34 * d
        if (bmp != null && areaB > areaT) {
            val k = min((areaR - areaL) / bmp.width, (areaB - areaT) / bmp.height)
            val bw = bmp.width * k; val bh = bmp.height * k
            r.set((w - bw) / 2, areaT + (areaB - areaT - bh) / 2, (w + bw) / 2, areaT + (areaB - areaT + bh) / 2)
            c.drawBitmap(bmp, null, r, bp)
        } else {
            tp.color = 0xFF5A6070.toInt(); tp.textSize = 18 * d; c.drawText(if (t == null) "toca para elegir un efecto" else "", w / 2, (areaT + areaB) / 2, tp)
        }
        tp.color = Color.WHITE; tp.textSize = 19 * d
        c.drawText(t?.title ?: "Vacío", w / 2, nameY, tp)
        tp.color = 0xFF969EB0.toInt(); tp.textSize = 12 * d; tp.typeface = Typeface.DEFAULT
        c.drawText(insertText(), w / 2, nameY + 20 * d, tp)
        tp.typeface = Typeface.DEFAULT_BOLD
    }

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onTap(e.x > width - 90 * d && e.y < 60 * d); return true
        }
        override fun onLongPress(e: MotionEvent) {
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onTap(true)
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean = gd.onTouchEvent(e)
}

/** Panel tipo equipo fisico con perillas grandes, chicas, interruptores y pantalla. */
@SuppressLint("ViewConstructor")
class FxPanelView(ctx: Context, private val slot: Int, private val onSet: (Int, Float) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private val path = Path()

    private class Ctl(val idx: Int, val kind: Int, val cx: Float, val cy: Float, val size: Float) // kind 0 grande,1 chica,2 interruptor,3 fader
    private val ctls = ArrayList<Ctl>()
    private class Sec(val name: String, val r: RectF)
    private val sections = ArrayList<Sec>()
    private var layoutW = -1
    private var knobKind = 0
    private var side = 0 // para EQ dual: 0 = A, 1 = B
    private var sideRect = RectF()

    private val type: FxType? get() = FxCatalog.types.getOrNull(Mix.fxType[slot])
    private fun value(i: Int) = Mix.fxPar[slot][i]
    private fun isGeq(t: FxType) = t.id in 27..30

    private fun bigPicks(t: FxType): List<Int> {
        val want = when (t.cat) {
            "rev", "revx" -> listOf("decay", "size", "pre delay")
            "cmb" -> listOf("time", "decay", "mix")
            "dly" -> listOf("time", "feed")
            "mod" -> listOf("speed", "depth", "width", "mix")
            "pit" -> listOf("semitone", "mix")
            "dyn" -> listOf("input", "peak reduction", "threshold", "squeeze", "gain", "output", "out gain")
            "dist" -> listOf("drive", "gain")
            "amp" -> listOf("preamp", "drive")
            else -> listOf("spread", "out gain", "drive")
        }
        val res = ArrayList<Int>()
        for (k in want) {
            if (res.size >= 2) break
            val i = t.params.indices.firstOrNull { j -> t.params[j].kind != 2 && t.params[j].name.startsWith(k) && j !in res }
            if (i != null) res.add(i)
        }
        for (j in t.params.indices) { if (res.size >= 2) break; if (t.params[j].kind != 2 && j !in res) res.add(j) }
        return res
    }

    private fun doLayout(w: Int): Int {
        ctls.clear()
        val t = type ?: return px(200)
        val W = w.toFloat()
        var y = 150 * d // debajo del titulo y la pantalla
        if (isGeq(t)) {
            val dual = t.params.size > 32
            val per = if (dual) t.params.size / 2 else t.params.size
            val start = if (dual && side == 1) per else 0
            val fw = (W - 60 * d) / per
            val top = y + 30 * d; val h = 240 * d
            for (k in 0 until per) ctls.add(Ctl(start + k, 3, 30 * d + fw * (k + 0.5f), top, h))
            return (top + h + 60 * d).toInt()
        }
        val dualA = t.params.indices.filter { t.params[it].name.endsWith(" a") }
        val dualB = t.params.indices.filter { t.params[it].name.endsWith(" b") }
        sections.clear()
        if (dualA.size >= 2 && dualB.size >= 2) {
            val colW = (W - 60 * d) / 2
            var maxY = y
            for ((si, list) in listOf(dualA, dualB).withIndex()) {
                val x0 = 20 * d + si * (colW + 20 * d)
                val tg = list.filter { t.params[it].isToggle }
                val kn = list.filter { !t.params[it].isToggle }
                val cols = max(1, (colW / (118 * d)).toInt())
                val rad = if (kn.size <= cols) 32 * d else 24 * d
                val rowH = rad * 2 + 100 * d
                var yy = y + 20 * d
                // encabezado del lado con su interruptor
                if (tg.isNotEmpty()) ctls.add(Ctl(tg[0], 2, x0 + colW - 90 * d, yy + 22 * d, 150 * d))
                yy += 64 * d
                val cw = colW / cols
                for ((k, i) in kn.withIndex()) ctls.add(Ctl(i, if (rad > 28 * d) 0 else 1, x0 + cw * (k % cols + 0.5f), yy + 50 * d + (k / cols) * rowH + rad, rad))
                yy += ((kn.size + cols - 1) / cols) * rowH
                for ((k, i) in tg.drop(1).withIndex()) ctls.add(Ctl(i, 2, x0 + 75 * d + (k % 2) * 160 * d, yy + 24 * d + (k / 2) * 60 * d, 150 * d))
                yy += ((tg.size - 1 + 1) / 2) * 60 * d
                sections.add(Sec(if (si == 0) "LADO A" else "LADO B", RectF(x0, y + 10 * d, x0 + colW, yy + 10 * d)))
                maxY = max(maxY, yy + 20 * d)
            }
            y = maxY
            val common = t.params.indices.filter { it !in dualA && it !in dualB }
            val ck = common.filter { !t.params[it].isToggle }; val ct = common.filter { t.params[it].isToggle }
            val sr = 24 * d; val cell = 118 * d
            val cols = max(1, ((W - 40 * d) / cell).toInt()); val cw = (W - 40 * d) / cols
            for ((k, i) in ck.withIndex()) ctls.add(Ctl(i, 1, 20 * d + cw * (k % cols + 0.5f), y + 52 * d + (k / cols) * (sr * 2 + 100 * d) + sr, sr))
            if (ck.isNotEmpty()) y += ((ck.size + cols - 1) / cols) * (sr * 2 + 100 * d)
            for ((k, i) in ct.withIndex()) ctls.add(Ctl(i, 2, 95 * d + (k % 4) * 170 * d, y + 30 * d + (k / 4) * 60 * d, 150 * d))
            if (ct.isNotEmpty()) y += ((ct.size + 3) / 4) * 60 * d
            return (y + 40 * d).toInt()
        }
        val big = bigPicks(t)
        val bigR = 44 * d
        if (big.isNotEmpty()) {
            y += 64 * d
            val gap = min(W / (big.size + 1), 260 * d)
            val x0 = W / 2 - gap * (big.size - 1) / 2
            for ((k, i) in big.withIndex()) ctls.add(Ctl(i, 0, x0 + gap * k, y + bigR, bigR))
            y += bigR * 2 + 60 * d
        }
        val toggles = t.params.indices.filter { t.params[it].isToggle }
        val small = t.params.indices.filter { it !in big && it !in toggles }
        val sr = 22 * d
        val cell = 112 * d
        val cols = max(1, ((W - 40 * d) / cell).toInt())
        val cw = (W - 40 * d) / cols
        for ((k, i) in small.withIndex()) {
            val cx = 20 * d + cw * (k % cols + 0.5f)
            val cy = y + 52 * d + (k / cols) * (sr * 2 + 92 * d) + sr
            ctls.add(Ctl(i, 1, cx, cy, sr))
        }
        if (small.isNotEmpty()) y += ((small.size + cols - 1) / cols) * (sr * 2 + 92 * d) + 10 * d
        if (toggles.isNotEmpty()) {
            val tw = 130 * d
            val tc = max(1, ((W - 40 * d) / (tw + 12 * d)).toInt())
            for ((k, i) in toggles.withIndex()) {
                val cx = 20 * d + (tw + 12 * d) * (k % tc) + tw / 2
                val cy = y + 30 * d + (k / tc) * 64 * d
                ctls.add(Ctl(i, 2, cx, cy, tw))
            }
            y += ((toggles.size + tc - 1) / tc) * 64 * d + 20 * d
        }
        return (y + 30 * d).toInt()
    }

    private fun px(v: Int) = (v * d).toInt()

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val h = doLayout(w); layoutW = w
        setMeasuredDimension(w, max(h, px(300)))
    }

    private var lastType = -2
    override fun invalidate() {
        if (Mix.fxType[slot] != lastType) { lastType = Mix.fxType[slot]; requestLayout() }
        super.invalidate()
    }

    private fun lighten(c: Int, a: Float): Int = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * a).toInt(), (Color.green(c) + (255 - Color.green(c)) * a).toInt(), (Color.blue(c) + (255 - Color.blue(c)) * a).toInt())
    private fun darken(c: Int, a: Float): Int = Color.rgb((Color.red(c) * (1 - a)).toInt(), (Color.green(c) * (1 - a)).toInt(), (Color.blue(c) * (1 - a)).toInt())

    override fun onDraw(c: Canvas) {
        val t = type ?: return
        if (layoutW != width) { doLayout(width); layoutW = width }
        val st = FxFam.style(t.cat)
        val sk = FxSkins.get(t.id)
        val base = sk?.base ?: st[0]; val txt0 = sk?.txt ?: st[1]; val acc = sk?.scr ?: st[2]; val cap = sk?.cap ?: st[3]
        knobKind = sk?.knob ?: 0
        val inner = sk?.inner ?: 0
        val txt = if (inner != 0) 0xFFFFE6E6.toInt() else txt0
        val W = width.toFloat(); val H = height.toFloat()
        // cuerpo metalico
        r.set(4 * d, 4 * d, W - 4 * d, H - 4 * d)
        p.shader = LinearGradient(0f, 0f, 0f, H, lighten(base, 0.10f), darken(base, 0.18f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, 18 * d, 18 * d, p); p.shader = null
        p.strokeWidth = 1f
        var yy = 6 * d; var k = 0
        while (yy < H - 6 * d) {
            p.color = if (k % 3 == 0) 0x12FFFFFF else 0x0C000000
            c.drawLine(10 * d, yy, W - 10 * d, yy, p); yy += 2.2f * d; k++
        }
        for ((sx, sy) in listOf(22 * d to 22 * d, W - 22 * d to 22 * d, 22 * d to H - 22 * d, W - 22 * d to H - 22 * d)) {
            p.color = 0xFF96989E.toInt(); c.drawCircle(sx, sy, 8 * d, p)
            p.color = 0xFF46464C.toInt(); p.strokeWidth = 2.5f * d; c.drawLine(sx - 5 * d, sy - 5 * d, sx + 5 * d, sy + 5 * d, p)
        }
        // panel interior de color (como el Sound Maxer)
        if (inner != 0) {
            r.set(16 * d, 140 * d, W - 16 * d, H - 16 * d)
            p.shader = LinearGradient(0f, r.top, 0f, r.bottom, lighten(inner, 0.12f), darken(inner, 0.25f), Shader.TileMode.CLAMP)
            c.drawRoundRect(r, 16 * d, 16 * d, p); p.shader = null
            p.color = 0x40FFFFFF; c.drawRect(r.left + 12 * d, r.top, r.right - 12 * d, r.top + 3 * d, p)
        }
        // secciones Lado A / Lado B
        for (sc in sections) {
            p.color = if (inner != 0) 0x22000000 else (if (FxFam.isLight(t.cat) || Color.red(base) + Color.green(base) > 300) 0x18000000 else 0x22FFFFFF)
            c.drawRoundRect(sc.r, 14 * d, 14 * d, p)
            tp.textAlign = Paint.Align.LEFT; tp.textSize = 20 * d; tp.color = if (inner != 0) 0xFFFFE882.toInt() else acc
            c.drawText(sc.name, sc.r.left + 18 * d, sc.r.top + 38 * d, tp)
        }
        // titulo
        tp.textAlign = Paint.Align.LEFT; tp.color = txt0; tp.textSize = 26 * d
        c.drawText(t.title.uppercase(), 44 * d, 52 * d, tp)
        tp.textSize = 13 * d; tp.typeface = Typeface.DEFAULT; tp.color = (txt0 and 0x00FFFFFF) or 0xAA000000.toInt()
        c.drawText("FX ${slot + 1}  ·  ${FxFam.name(t.cat)}", 46 * d, 74 * d, tp); tp.typeface = Typeface.DEFAULT_BOLD
        // led
        p.color = acc; c.drawCircle(W - 48 * d, 44 * d, 7 * d, p)
        drawScreen(c, t, acc, W)
        if (isGeq(t) && t.params.size > 32) {
            sideRect.set(W - 200 * d, 96 * d, W - 40 * d, 132 * d)
            for (s in 0..1) {
                r.set(sideRect.left + s * 80 * d, sideRect.top, sideRect.left + (s + 1) * 80 * d - 6 * d, sideRect.bottom)
                p.color = if (side == s) acc else 0x40000000; c.drawRoundRect(r, 8 * d, 8 * d, p)
                tp.textAlign = Paint.Align.CENTER; tp.textSize = 15 * d; tp.color = if (side == s) Color.BLACK else txt
                c.drawText(if (s == 0) "LADO A" else "LADO B", r.centerX(), r.centerY() + 5 * d, tp)
            }
        }
        for (ct in ctls) when (ct.kind) {
            0, 1 -> drawKnob(c, t, ct, cap, acc, txt)
            2 -> drawToggle(c, t, ct, acc, txt)
            else -> drawFader(c, t, ct, acc, txt)
        }
    }

    private fun findParam(t: FxType, vararg names: String): Int =
        t.params.indices.firstOrNull { i -> names.any { t.params[i].name.startsWith(it) } } ?: -1

    private fun drawScreen(c: Canvas, t: FxType, acc: Int, W: Float) {
        if (isGeq(t)) return
        val sw = min(380 * d, W * 0.42f)
        r.set(W - sw - 80 * d, 24 * d, W - 80 * d, 130 * d)
        val vu = t.cat == "dyn"
        p.color = if (vu) 0xFFFAE196.toInt() else 0xFF080C12.toInt()
        c.drawRoundRect(r, 10 * d, 10 * d, p)
        val L = r.left + 12 * d; val R = r.right - 12 * d; val T = r.top + 12 * d; val B = r.bottom - 12 * d
        p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = acc
        tp.textSize = 11 * d; tp.typeface = Typeface.DEFAULT; tp.color = (acc and 0x00FFFFFF) or 0xCC000000.toInt()
        when (t.cat) {
            "rev", "revx", "cmb" -> {
                val di = findParam(t, "decay"); val pi = findParam(t, "pre delay")
                val decay = if (di >= 0) t.params[di].real(value(di)) else 1.5f
                val pre = if (pi >= 0) t.params[pi].real(value(pi)) else 20f
                val total = max(decay * 1.6f + pre / 1000f, 0.5f)
                val x0 = L + (R - L) * ((pre / 1000f) / total).coerceIn(0f, 0.5f)
                path.reset(); path.moveTo(L, B); path.lineTo(x0, B)
                var i = 0
                while (i <= 60) {
                    val tt = i / 60f; val x = x0 + (R - x0) * tt
                    val y = B - (B - T) * exp(-tt * total / max(decay, 0.05f) * 2.2f)
                    path.lineTo(x, y); i++
                }
                p.style = Paint.Style.FILL; p.color = (acc and 0x00FFFFFF) or 0x55000000
                val fill = Path(path); fill.lineTo(R, B); fill.close(); c.drawPath(fill, p)
                p.style = Paint.Style.STROKE; p.color = acc; c.drawPath(path, p)
                p.style = Paint.Style.FILL
                tp.textAlign = Paint.Align.LEFT; c.drawText(String.format("pre-delay %.0f ms", pre), L + 4 * d, T + 8 * d, tp)
                tp.textAlign = Paint.Align.RIGHT; c.drawText(String.format("cola %.1f s", decay), R - 4 * d, T + 8 * d, tp)
            }
            "dly" -> {
                val ti = findParam(t, "time"); val fi = findParam(t, "feed")
                val ms = if (ti >= 0) t.params[ti].real(value(ti)) else 300f
                val fb = if (fi >= 0) (t.params[fi].real(value(fi)) / 100f).coerceIn(0f, 0.95f) else 0.4f
                p.style = Paint.Style.FILL
                val step = ((R - L) / 8f) * (ms / 600f).coerceIn(0.25f, 1.6f)
                var x = L + 6 * d; var a = 1f; var n = 0
                while (x < R - 10 * d && n < 16) {
                    val h = (B - T - 14 * d) * a
                    r.set(x, B - h, x + 10 * d, B); c.drawRoundRect(r, 3 * d, 3 * d, p.apply { color = acc })
                    x += step; a *= max(fb, 0.15f); n++
                    if (a < 0.03f) break
                }
                tp.textAlign = Paint.Align.RIGHT; c.drawText(String.format("%.0f ms", ms), R - 4 * d, T + 8 * d, tp)
            }
            "dyn" -> {
                p.style = Paint.Style.FILL
                val cx = (L + R) / 2; val cy = B + 30 * d; val rad = min((R - L) / 2, (B - T) + 20 * d)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF3C3022.toInt()
                r.set(cx - rad, cy - rad, cx + rad, cy + rad); c.drawArc(r, 220f, 100f, false, p)
                for (i in 0..10) {
                    val an = Math.toRadians(220.0 + i * 10.0)
                    p.color = if (i > 7) 0xFFC8281E.toInt() else 0xFF3C3022.toInt()
                    c.drawLine(cx + cos(an).toFloat() * rad * 0.86f, cy + sin(an).toFloat() * rad * 0.86f, cx + cos(an).toFloat() * rad, cy + sin(an).toFloat() * rad, p)
                }
                val lv = Mix.fxL.getOrElse(slot) { -90f }
                val k = ((lv + 40f) / 40f).coerceIn(0f, 1f)
                val an = Math.toRadians(220.0 + 100.0 * k)
                p.color = 0xFF141414.toInt(); p.strokeWidth = 2.5f * d
                c.drawLine(cx + cos(an).toFloat() * rad * 0.2f, cy + sin(an).toFloat() * rad * 0.2f, cx + cos(an).toFloat() * rad * 0.95f, cy + sin(an).toFloat() * rad * 0.95f, p)
                p.style = Paint.Style.FILL
                tp.color = 0xFF3C3022.toInt(); tp.textAlign = Paint.Align.CENTER; c.drawText("nivel", cx, T + 8 * d, tp)
            }
            "amp", "dist" -> {
                p.style = Paint.Style.FILL; p.color = 0xFF191817.toInt(); c.drawRect(L, T, R, B, p)
                p.color = 0xFF3C3A34.toInt(); var y = T + 4 * d
                while (y < B) { c.drawRect(L + 4 * d, y, R - 4 * d, y + 2 * d, p); y += 6 * d }
                tp.color = acc; tp.textSize = 22 * d; tp.typeface = Typeface.DEFAULT_BOLD; tp.textAlign = Paint.Align.CENTER
                c.drawText(if (t.cat == "amp") "AMP" else "DRIVE", (L + R) / 2, (T + B) / 2 + 8 * d, tp)
            }
            else -> {
                val si = findParam(t, "speed", "semitone")
                val sp = if (si >= 0) value(si) else 0.4f
                val ph = (System.currentTimeMillis() % 100000L) / 1000f
                path.reset()
                var i = 0
                while (i <= 80) {
                    val tt = i / 80f; val x = L + (R - L) * tt
                    val y = (T + B) / 2 + sin(tt * (6f + sp * 18f) + ph * (1f + sp * 4f)) * (B - T) * 0.36f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y); i++
                }
                p.color = acc; c.drawPath(path, p); p.style = Paint.Style.FILL
                postInvalidateDelayed(60)
            }
        }
        p.style = Paint.Style.FILL; tp.typeface = Typeface.DEFAULT_BOLD
    }

    private fun drawKnob(c: Canvas, t: FxType, ct: Ctl, cap: Int, acc: Int, txt: Int) {
        val prm = t.params[ct.idx]; val v = value(ct.idx)
        val norm = if (prm.kind == 2) (if (prm.steps() > 1) v / (prm.steps() - 1) else 0f) else v
        val rad = ct.size
        // puntos de escala
        p.color = (txt and 0x00FFFFFF) or 0x99000000.toInt()
        for (i in 0..10) {
            val an = Math.toRadians(135.0 + 27.0 * i)
            c.drawCircle(ct.cx + cos(an).toFloat() * (rad + 14 * d), ct.cy + sin(an).toFloat() * (rad + 14 * d), (if (ct.kind == 0) 2.5f else 1.8f) * d, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (ct.kind == 0) 5f else 3.5f) * d; p.strokeCap = Paint.Cap.ROUND
        p.color = acc; r.set(ct.cx - rad - 7 * d, ct.cy - rad - 7 * d, ct.cx + rad + 7 * d, ct.cy + rad + 7 * d)
        c.drawArc(r, 135f, 270f * norm.coerceIn(0f, 1f), false, p)
        p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT
        p.color = 0x55000000; c.drawCircle(ct.cx + 4 * d, ct.cy + 7 * d, rad * 1.04f, p)
        p.color = 0x88000000.toInt(); c.drawCircle(ct.cx + 2 * d, ct.cy + 4 * d, rad, p)
        val ptrCol: Int
        when (knobKind) {
            1 -> { // cromada
                p.shader = RadialGradient(ct.cx - rad * 0.35f, ct.cy - rad * 0.45f, rad * 1.5f, 0xFFF4F4F8.toInt(), 0xFF6A6A72.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(ct.cx, ct.cy, rad, p); p.shader = null
                p.color = 0xFF55555C.toInt(); p.strokeWidth = 1.2f * d
                for (i in 0 until 40) { val a = i * PI / 20; c.drawLine(ct.cx + cos(a).toFloat() * rad * 0.84f, ct.cy + sin(a).toFloat() * rad * 0.84f, ct.cx + cos(a).toFloat() * rad, ct.cy + sin(a).toFloat() * rad, p) }
                p.shader = LinearGradient(0f, ct.cy - rad, 0f, ct.cy + rad, 0xFFE8E9EE.toInt(), 0xFFA9AAB2.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(ct.cx, ct.cy, rad * 0.64f, p); p.shader = null
                p.color = 0x88FFFFFF.toInt(); c.drawOval(ct.cx - rad * 0.5f, ct.cy - rad * 0.58f, ct.cx + rad * 0.2f, ct.cy - rad * 0.1f, p)
                ptrCol = 0xFF1E1E1E.toInt()
            }
            2 -> { // crema
                p.shader = RadialGradient(ct.cx - rad * 0.3f, ct.cy - rad * 0.4f, rad * 1.5f, 0xFFFFF8E6.toInt(), 0xFFB8AA8A.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(ct.cx, ct.cy, rad, p); p.shader = null
                p.color = 0xFF8C806A.toInt(); p.strokeWidth = 1.2f * d
                for (i in 0 until 28) { val a = i * PI / 14; c.drawLine(ct.cx + cos(a).toFloat() * rad * 0.86f, ct.cy + sin(a).toFloat() * rad * 0.86f, ct.cx + cos(a).toFloat() * rad, ct.cy + sin(a).toFloat() * rad, p) }
                p.color = 0xFFF2E8D2.toInt(); c.drawCircle(ct.cx, ct.cy, rad * 0.7f, p)
                ptrCol = 0xFF222222.toInt()
            }
            else -> { // negra
                p.shader = RadialGradient(ct.cx - rad * 0.3f, ct.cy - rad * 0.4f, rad * 1.4f, lighten(cap, 0.28f), darken(cap, 0.3f), Shader.TileMode.CLAMP)
                c.drawCircle(ct.cx, ct.cy, rad, p); p.shader = null
                p.color = darken(cap, 0.45f); p.strokeWidth = 1.2f * d
                for (i in 0 until 28) { val a = i * PI / 14; c.drawLine(ct.cx + cos(a).toFloat() * rad * 0.86f, ct.cy + sin(a).toFloat() * rad * 0.86f, ct.cx + cos(a).toFloat() * rad, ct.cy + sin(a).toFloat() * rad, p) }
                p.color = lighten(cap, 0.14f); c.drawCircle(ct.cx, ct.cy, rad * 0.72f, p)
                p.color = 0x30FFFFFF; c.drawOval(ct.cx - rad * 0.52f, ct.cy - rad * 0.6f, ct.cx + rad * 0.2f, ct.cy - rad * 0.12f, p)
                ptrCol = Color.WHITE
            }
        }
        val an = Math.toRadians(135.0 + 270.0 * norm.coerceIn(0f, 1f))
        p.color = ptrCol; p.strokeWidth = (if (ct.kind == 0) 4.5f else 3f) * d; p.strokeCap = Paint.Cap.ROUND
        c.drawLine(ct.cx + cos(an).toFloat() * rad * 0.18f, ct.cy + sin(an).toFloat() * rad * 0.18f, ct.cx + cos(an).toFloat() * rad * 0.72f, ct.cy + sin(an).toFloat() * rad * 0.72f, p)
        p.strokeCap = Paint.Cap.BUTT
        // nombre y ayuda
        tp.textAlign = Paint.Align.CENTER; tp.color = txt; tp.textSize = (if (ct.kind == 0) 17f else 12.5f) * d
        val nm = if (sections.isNotEmpty() && (prm.name.endsWith(" a") || prm.name.endsWith(" b"))) prm.name.dropLast(2) else prm.name
        c.drawText(FxHelp.label(nm), ct.cx, ct.cy - rad - (if (ct.kind == 0) 36f else 30f) * d, tp)
        val hint = FxHelp.hint(prm.name)
        if (hint.isNotEmpty()) {
            tp.typeface = Typeface.DEFAULT; tp.textSize = (if (ct.kind == 0) 12f else 10f) * d; tp.color = (txt and 0x00FFFFFF) or 0xAA000000.toInt()
            c.drawText(hint, ct.cx, ct.cy - rad - (if (ct.kind == 0) 20f else 18f) * d, tp); tp.typeface = Typeface.DEFAULT_BOLD
        }
        // LCD
        val s = prm.text(v)
        tp.textSize = (if (ct.kind == 0) 17f else 13f) * d
        val tw = max(tp.measureText(s) + 16 * d, (if (ct.kind == 0) 80f else 60f) * d)
        val top = ct.cy + rad + 16 * d; val hh = (if (ct.kind == 0) 30f else 24f) * d
        r.set(ct.cx - tw / 2, top, ct.cx + tw / 2, top + hh)
        p.color = 0xFF0A0E0C.toInt(); c.drawRoundRect(r, 6 * d, 6 * d, p)
        tp.color = 0xFF78FFAA.toInt(); c.drawText(s, ct.cx, top + hh / 2 + tp.textSize * 0.36f, tp)
    }

    private fun drawToggle(c: Canvas, t: FxType, ct: Ctl, acc: Int, txt: Int) {
        val prm = t.params[ct.idx]; val on = value(ct.idx).roundToInt() == 1
        r.set(ct.cx - ct.size / 2, ct.cy - 22 * d, ct.cx + ct.size / 2, ct.cy + 22 * d)
        p.color = if (on) acc else 0x55000000; c.drawRoundRect(r, 12 * d, 12 * d, p)
        p.color = if (on) 0xFFFFFFFF.toInt() else 0xFF505560.toInt(); c.drawCircle(r.left + 18 * d, r.centerY(), 6 * d, p)
        tp.textAlign = Paint.Align.CENTER; tp.textSize = 13 * d
        tp.color = if (on) Color.BLACK else txt
        val lab = prm.labels?.getOrNull(if (on) 1 else 0) ?: ""
        val s = if (prm.name.startsWith("active")) (if (on) "ENCENDIDO" else "APAGADO") else "${FxHelp.label(prm.name)}: $lab"
        c.drawText(s, r.centerX() + 8 * d, r.centerY() + 5 * d, tp)
    }

    private fun drawFader(c: Canvas, t: FxType, ct: Ctl, acc: Int, txt: Int) {
        val prm = t.params[ct.idx]; val v = value(ct.idx)
        val top = ct.cy; val bot = ct.cy + ct.size
        p.color = 0xFF1E1E22.toInt(); p.strokeWidth = 3 * d; c.drawLine(ct.cx, top, ct.cx, bot, p)
        p.color = (txt and 0x00FFFFFF) or 0x55000000; p.strokeWidth = 1f
        c.drawLine(ct.cx - 6 * d, (top + bot) / 2, ct.cx + 6 * d, (top + bot) / 2, p)
        val y = bot - (bot - top) * v
        r.set(ct.cx - 8 * d, y - 6 * d, ct.cx + 8 * d, y + 6 * d)
        p.color = if (abs(v - 0.5f) > 0.01f) acc else 0xFFE6E6EA.toInt(); c.drawRoundRect(r, 3 * d, 3 * d, p)
        tp.textAlign = Paint.Align.CENTER; tp.textSize = 9 * d; tp.color = txt
        val name = prm.name.substringBefore(" ")
        c.drawText(name.replace("000", "k").replace("500", "k5").let { if (it.length > 4) it.take(4) else it }, ct.cx, bot + 16 * d, tp)
        if (dragIdx == ct.idx) {
            tp.textSize = 14 * d; tp.color = Color.BLACK
            val s = prm.text(v); val tw = tp.measureText(s) + 14 * d
            r.set(ct.cx - tw / 2, top - 30 * d, ct.cx + tw / 2, top - 6 * d); p.color = 0xFF78FFAA.toInt(); c.drawRoundRect(r, 6 * d, 6 * d, p)
            c.drawText(s, ct.cx, top - 13 * d, tp)
        }
    }

    // ---------- toque ----------
    private var dragIdx = -1
    private var dragCtl: Ctl? = null
    private var startY = 0f
    private var startV = 0f
    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val t = type ?: return false
            val ct = hit(e.x, e.y) ?: return false
            if (ct.kind == 2) return false
            val v = t.defaults.getOrElse(ct.idx) { 0.5f }
            set(ct.idx, v); return true
        }
    })

    private fun hit(x: Float, y: Float): Ctl? {
        var best: Ctl? = null; var bd = Float.MAX_VALUE
        for (ct in ctls) {
            val dd = when (ct.kind) {
                2 -> if (abs(x - ct.cx) < ct.size / 2 && abs(y - ct.cy) < 26 * d) 0f else Float.MAX_VALUE
                3 -> if (abs(x - ct.cx) < 14 * d && y > ct.cy - 20 * d && y < ct.cy + ct.size + 20 * d) abs(x - ct.cx) else Float.MAX_VALUE
                else -> { val dist = hypot(x - ct.cx, y - ct.cy); if (dist < ct.size + 26 * d) dist else Float.MAX_VALUE }
            }
            if (dd < bd) { bd = dd; best = ct }
        }
        return best
    }

    private fun set(idx: Int, v: Float) {
        Mix.fxPar[slot][idx] = v
        onSet(idx, v)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = type ?: return false
        gd.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (isGeq(t) && t.params.size > 32 && sideRect.contains(e.x, e.y)) {
                    side = if (e.x < sideRect.centerX()) 0 else 1; requestLayout(); invalidate(); return true
                }
                val ct = hit(e.x, e.y) ?: return false
                if (ct.kind == 2) {
                    val cur = value(ct.idx).roundToInt()
                    set(ct.idx, if (cur == 1) 0f else 1f)
                    return true
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                dragCtl = ct; dragIdx = ct.idx; startY = e.y; startV = value(ct.idx)
                if (ct.kind == 3) { setFader(ct, e.y) }
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                val ct = dragCtl ?: return true
                val prm = t.params[ct.idx]
                if (ct.kind == 3) { setFader(ct, e.y); return true }
                val range = (if (ct.kind == 0) 260f else 200f) * d
                val dv = (startY - e.y) / range
                if (prm.kind == 2) {
                    val n = prm.steps()
                    val nv = (startV + dv * (n - 1) * 1.6f).roundToInt().coerceIn(0, max(0, n - 1)).toFloat()
                    if (nv != value(ct.idx)) set(ct.idx, nv)
                } else {
                    val nv = (startV + dv).coerceIn(0f, 1f)
                    if (abs(nv - value(ct.idx)) > 0.002f) set(ct.idx, nv)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragCtl = null; dragIdx = -1; parent?.requestDisallowInterceptTouchEvent(false); invalidate()
            }
        }
        return true
    }

    private fun setFader(ct: Ctl, y: Float) {
        var v = ((ct.cy + ct.size - y) / ct.size).coerceIn(0f, 1f)
        if (abs(v - 0.5f) < 0.025f) v = 0.5f
        set(ct.idx, v)
    }
}
