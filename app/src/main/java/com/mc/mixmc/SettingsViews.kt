package com.mc.mixmc

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Vista previa en vivo de cabeceras de canal con el tamano de icono elegido. */
class StripPreview(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private val items = listOf(Triple("mic", "Voz 1", 0xFFC83C46.toInt()), Triple("acordeon", "Acordeón", 0xFF3C78DC.toInt()),
        Triple("bajosexto", "Bajo 6", 0xFFDCB428.toInt()), Triple("tarola", "Tarola", 0xFF965AE6.toInt()), Triple("fxret1", "FX RET 1", 0xFFF07828.toInt()))

    override fun onMeasure(w: Int, h: Int) {
        val hh = ((50f + 30f * (Mix.iconScale - 1f)) + 50f) * d
        setMeasuredDimension(MeasureSpec.getSize(w), hh.toInt())
    }

    override fun onDraw(c: Canvas) {
        val n = items.size
        val w = min(width / n.toFloat(), 140 * d)
        val headerH = (50f + 30f * (Mix.iconScale - 1f)).coerceAtLeast(44f) * d
        for ((i, it) in items.withIndex()) {
            val x0 = i * w
            p.color = 0xFF1A1E26.toInt(); r.set(x0 + 3 * d, 0f, x0 + w - 3 * d, height.toFloat()); c.drawRoundRect(r, 10 * d, 10 * d, p)
            p.color = it.third; r.set(x0 + 6 * d, 3 * d, x0 + w - 6 * d, headerH); c.drawRoundRect(r, 8 * d, 8 * d, p)
            val area = headerH - 20 * d
            val isz = min(min(30 * d * Mix.iconScale, (w - 12 * d) * 0.85f), area)
            Icons.draw(c, it.first, x0 + w / 2, 4 * d + area / 2, isz, Color.WHITE, p)
            tp.color = Color.WHITE; tp.textSize = 12 * d
            c.drawText(it.second, x0 + w / 2, headerH - 6 * d, tp)
            p.color = 0xFF262B35.toInt(); r.set(x0 + 12 * d, headerH + 10 * d, x0 + w - 12 * d, headerH + 38 * d); c.drawRoundRect(r, 6 * d, 6 * d, p)
            tp.color = 0xFF8A93A6.toInt(); tp.textSize = 11 * d; c.drawText("MUTE", x0 + w / 2, headerH + 28 * d, tp)
        }
    }
}

/** Medidor de muestra que se mueve solo para ver el peak hold elegido. */
class PeakPreview(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private var peak = -60f; private var peakT = 0L
    private val mp = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (46 * d).toInt())
    override fun onDraw(c: Canvas) {
        val now = System.currentTimeMillis()
        val t = now / 1000.0
        val lv = (-30 + 14 * sin(t * 2.1) + 8 * sin(t * 5.3) + (if ((now / 2600) % 3 == 0L) 22 * exp(-((now % 2600) / 300.0)) else 0.0)).toFloat().coerceIn(-60f, 0f)
        if (lv >= peak) { peak = lv; peakT = now }
        else if (Mix.peakHoldMs > 0 && now - peakT > Mix.peakHoldMs) { peak = lv; peakT = now }
        MeterStyle.drawHorizontal(c, mp, 8 * d, 10 * d, width - 8 * d, 36 * d, lv, peak, d)
        postInvalidateDelayed(40)
    }
}

/** Barra de -60 a 0 dB con dos manijas para la zona ideal de ganancia. */
class ZoneBar(ctx: Context, private val onChange: (Float, Float) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private var drag = -1
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (90 * d).toInt())
    private fun x(db: Float) = 20 * d + (width - 40 * d) * ((db + 60f) / 60f)
    private fun db(x: Float) = ((x - 20 * d) / (width - 40 * d) * 60f - 60f).coerceIn(-60f, 0f)
    override fun onDraw(c: Canvas) {
        val y = 44 * d
        var k = -60f
        while (k < 0f) {
            val col = when { k < -40f -> 0xFF2E6BD6.toInt(); k < -18f -> 0xFF2FB34A.toInt(); k < -12f -> 0xFF4BE36A.toInt(); k < -3f -> 0xFFF2D33B.toInt(); else -> 0xFFFF8A1F.toInt() }
            p.color = (col and 0x00FFFFFF) or 0x66000000
            c.drawRect(x(k) + 1, y - 10 * d, x(k + 2f) - 1, y + 10 * d, p); k += 2f
        }
        p.color = 0x553DDC84; r.set(x(Mix.zoneLo), y - 16 * d, x(Mix.zoneHi), y + 16 * d); c.drawRoundRect(r, 6 * d, 6 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF3DDC84.toInt(); c.drawRoundRect(r, 6 * d, 6 * d, p); p.style = Paint.Style.FILL
        for (v in floatArrayOf(Mix.zoneLo, Mix.zoneHi)) {
            p.color = Color.WHITE; c.drawCircle(x(v), y, 11 * d, p)
            p.color = 0xFF3DDC84.toInt(); c.drawCircle(x(v), y, 5 * d, p)
            tp.color = Color.WHITE; tp.textSize = 13 * d; c.drawText(String.format("%.0f dB", v), x(v), y - 22 * d, tp)
        }
        tp.color = 0xFF8A93A6.toInt(); tp.textSize = 10 * d
        for (m in intArrayOf(-60, -40, -30, -20, -10, 0)) c.drawText("$m", x(m.toFloat()), y + 34 * d, tp)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                drag = if (abs(e.x - x(Mix.zoneLo)) < abs(e.x - x(Mix.zoneHi))) 0 else 1
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val v = db(e.x).roundToInt().toFloat()
                if (drag == 0) Mix.zoneLo = min(v, Mix.zoneHi - 1f) else if (drag == 1) Mix.zoneHi = max(v, Mix.zoneLo + 1f)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { drag = -1; onChange(Mix.zoneLo, Mix.zoneHi) }
        }
        return true
    }
}

/** Fader de prueba para sentir el modo fino. */
class FineTestFader(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; color = Color.WHITE }
    private var v = 0.75f; private var sy = 0f; private var sv = 0f
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((120 * d).toInt(), (170 * d).toInt())
    override fun onDraw(c: Canvas) {
        val top = 14 * d; val bot = height - 30 * d; val cx = width / 2f
        p.color = 0xFF0F1116.toInt(); p.strokeWidth = 8 * d; p.strokeCap = Paint.Cap.ROUND; c.drawLine(cx, top, cx, bot, p)
        val y = bot - (bot - top) * v
        p.color = 0xFFE6EAF2.toInt(); c.drawRoundRect(cx - 22 * d, y - 9 * d, cx + 22 * d, y + 9 * d, 4 * d, 4 * d, p)
        p.color = 0xFF3DDC84.toInt(); p.strokeWidth = 2 * d; c.drawLine(cx - 18 * d, y, cx + 18 * d, y, p)
        tp.textSize = 13 * d; c.drawText(Conv.faderText(v), cx, height - 8 * d, tp)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sy = e.y; sv = v; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                val range = (height - 44 * d) * Mix.fineFactor
                v = (sv + (sy - e.y) / range).coerceIn(0f, 1f); invalidate()
            }
        }
        return true
    }
}

/** Fader horizontal grande con escala en dB (ventana de fader detallado). */
class BigFaderH(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    var value = 0f
    var accent = 0xFF3DDC84.toInt()
    var fine = false
    var onChange: ((Float) -> Unit)? = null
    private var sx = 0f; private var sv = 0f; private var drag = false
    val isDragging get() = drag
    private fun L() = 26 * d
    private fun R() = width - 26 * d
    private fun xOf(v: Float) = L() + (R() - L()) * v
    override fun onDraw(c: Canvas) {
        val cy = height * 0.42f
        p.color = 0xFF0A0C10.toInt(); c.drawRoundRect(L(), cy - 7 * d, R(), cy + 7 * d, 7 * d, 7 * d, p)
        p.color = (accent and 0x00FFFFFF) or 0x66000000; c.drawRect(L(), cy - 4 * d, xOf(value), cy + 4 * d, p)
        tp.textSize = 12 * d
        for (db in intArrayOf(-50, -30, -20, -10, -5, 0, 5, 10)) {
            val x = xOf(Conv.dbToFader(db.toFloat()))
            p.color = if (db == 0) accent else 0xFF8A93A6.toInt()
            c.drawRect(x - 1 * d, cy + 14 * d, x + 1 * d, cy + (if (db == 0) 26 else 22) * d, p)
            tp.color = p.color; c.drawText(if (db > 0) "+$db" else "$db", x, cy + 40 * d, tp)
        }
        tp.color = 0xFF8A93A6.toInt(); c.drawText("-∞", L(), cy + 40 * d, tp)
        val x = xOf(value)
        p.color = 0x66000000; c.drawRoundRect(x - 24 * d, cy - 30 * d + 4 * d, x + 28 * d, cy + 30 * d + 4 * d, 6 * d, 6 * d, p)
        p.color = 0xFFE6EAF2.toInt(); c.drawRoundRect(x - 26 * d, cy - 30 * d, x + 26 * d, cy + 30 * d, 6 * d, 6 * d, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawRect(x - 26 * d, cy - 30 * d, x + 26 * d, cy - 18 * d, p)
        p.color = accent; c.drawRect(x - 2 * d, cy - 26 * d, x + 2 * d, cy + 26 * d, p)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.x; sv = value; drag = abs(e.x - xOf(value)) < 60 * d; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> if (drag) {
                val range = (R() - L()) * (if (fine) Mix.fineFactor else 1.6f)
                value = (sv + (e.x - sx) / range).coerceIn(0f, 1f)
                onChange?.invoke(value); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { drag = false; parent?.requestDisallowInterceptTouchEvent(false) }
        }
        return true
    }
}

/** Medidor grande horizontal con historial de picos para la ventana de fader. */
class BigMeterH(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val mp = Paint(Paint.ANTI_ALIAS_FLAG)
    var db = -90f; var peak = -90f
    private val sm = MeterSmoother()
    override fun onDraw(c: Canvas) {
        MeterStyle.drawHorizontal(c, mp, 0f, 16 * d, width.toFloat(), height - 4 * d, sm.step(db), peak, d)
        if (sm.animating) postInvalidateOnAnimation()
        mp.color = 0xFF969EB0.toInt(); mp.textSize = 11 * d; mp.textAlign = Paint.Align.LEFT
        c.drawText("NIVEL", 0f, 11 * d, mp)
        mp.textAlign = Paint.Align.CENTER
        for (m in intArrayOf(-40, -30, -18, -12, -6, -3, 0)) {
            val x = width * ((m + 60f) / 60f)
            c.drawText("$m", x.coerceIn(10 * d, width - 10 * d), 11 * d, mp)
        }
    }
}

/** Boton de la barra de arriba con dibujito propio y nombre. */
class TopBtn(ctx: Context, private val kind: String, var label: String, private val showLabel: Boolean) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 14 * ctx.resources.displayMetrics.density; color = Color.WHITE }
    var active = false
    override fun onMeasure(w: Int, h: Int) {
        val lw = if (showLabel && label.isNotEmpty()) tp.measureText(label) + 10 * d else 0f
        setMeasuredDimension((44 * d + lw).toInt(), (44 * d).toInt())
    }
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL
        p.color = if (active) 0xFF214A34.toInt() else 0xFF262B35.toInt()
        c.drawRoundRect(2 * d, 3 * d, width - 2 * d, height - 3 * d, 10 * d, 10 * d, p)
        val cx = 22 * d; val cy = height / 2f; val u = d
        p.strokeCap = Paint.Cap.ROUND
        when (kind) {
            "picos" -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * u; p.color = 0xFFDCE0E8.toInt()
                c.drawArc(cx - 9 * u, cy - 9 * u, cx + 9 * u, cy + 9 * u, 40f, 290f, false, p)
                p.style = Paint.Style.FILL
                val path = Path(); path.moveTo(cx + 9 * u, cy - 1 * u); path.lineTo(cx + 13 * u, cy - 9 * u); path.lineTo(cx + 4 * u, cy - 7 * u); path.close(); c.drawPath(path, p)
            }
            "fx" -> {
                p.color = 0xFFC8C8CE.toInt(); c.drawRoundRect(cx - 12 * u, cy - 8 * u, cx + 12 * u, cy + 8 * u, 2 * u, 2 * u, p)
                p.color = 0xFF8A7CFF.toInt(); c.drawRect(cx - 9 * u, cy - 5 * u, cx + 2 * u, cy - 1 * u, p)
                p.color = 0xFF1E1E22.toInt(); for (i in 0..2) c.drawCircle(cx - 7 * u + i * 7 * u, cy + 3.5f * u, 2.3f * u, p)
            }
            "escenas" -> {
                p.color = 0xFF2A2A2E.toInt(); c.drawRoundRect(cx - 12 * u, cy - 5 * u, cx + 12 * u, cy + 10 * u, 2 * u, 2 * u, p)
                p.color = 0xFFF0F0F0.toInt(); c.drawRect(cx - 12 * u, cy - 11 * u, cx + 12 * u, cy - 6 * u, p)
                p.color = 0xFF1E1E1E.toInt(); p.strokeWidth = 2 * u
                for (i in 0..3) c.drawLine(cx - 10 * u + i * 6 * u, cy - 11 * u, cx - 7 * u + i * 6 * u, cy - 6 * u, p)
                p.color = 0xFFF5C828.toInt(); c.drawCircle(cx, cy + 3 * u, 2.5f * u, p)
            }
            "ruteo" -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * u
                val cols = intArrayOf(0xFFF0504A.toInt(), 0xFF3DDC84.toInt(), 0xFF5AB4FF.toInt())
                for (i in 0..2) { p.color = cols[i]; val y0 = cy - 8 * u + i * 8 * u; val y1 = cy + 8 * u - i * 8 * u
                    val path = Path(); path.moveTo(cx - 12 * u, y0); path.cubicTo(cx, y0, cx, y1, cx + 12 * u, y1); c.drawPath(path, p) }
            }
            "feedback" -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * u; p.color = 0xFFFF9628.toInt()
                c.drawArc(cx - 12 * u, cy - 9 * u, cx + 12 * u, cy + 15 * u, 215f, 110f, false, p)
                c.drawArc(cx - 7 * u, cy - 4 * u, cx + 7 * u, cy + 10 * u, 215f, 110f, false, p)
                p.style = Paint.Style.FILL; c.drawCircle(cx, cy + 4 * u, 2.6f * u, p)
            }
            "ajustes" -> {
                p.color = 0xFFDCE0E8.toInt()
                for (i in 0 until 8) { val a = Math.toRadians(i * 45.0); c.drawCircle(cx + kotlin.math.cos(a).toFloat() * 9 * u, cy + kotlin.math.sin(a).toFloat() * 9 * u, 2.6f * u, p) }
                c.drawCircle(cx, cy, 8 * u, p); p.color = 0xFF262B35.toInt(); c.drawCircle(cx, cy, 3.5f * u, p)
            }
            "lock", "unlock" -> {
                p.color = if (kind == "lock") 0xFFFF9628.toInt() else 0xFFDCE0E8.toInt()
                c.drawRoundRect(cx - 8 * u, cy - 2 * u, cx + 8 * u, cy + 10 * u, 2 * u, 2 * u, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * u
                if (kind == "lock") c.drawArc(cx - 5.5f * u, cy - 11 * u, cx + 5.5f * u, cy + 1 * u, 180f, 180f, false, p)
                else c.drawArc(cx - 5.5f * u, cy - 13 * u, cx + 5.5f * u, cy - 1 * u, 180f, 160f, false, p)
            }
        }
        p.style = Paint.Style.FILL
        if (showLabel && label.isNotEmpty()) c.drawText(label, 40 * d, cy + 5 * d, tp)
    }
}
