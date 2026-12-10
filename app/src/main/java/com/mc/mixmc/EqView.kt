package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Grafica de EQ estilo Mixing Station: escala en dB y Hz, puntos de color por banda,
 * LowCut como punto rojo arrastrable y RTA encima.
 */
class EqView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density

    var bands: Array<Band>? = null
    var eqOn = true
    var rta: FloatArray? = null
    var peak: FloatArray? = null
    var markers: List<Float> = emptyList()
    var selected = 0
    var accent = Color.parseColor("#1FB58F")
    var showLabels = true
    var lowCutOn = false
    var lowCutHz = -1f // < 0 = no se muestra
    var onBandChanged: ((Int) -> Unit)? = null
    var onSelect: ((Int) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null
    var onLowCut: ((Float) -> Unit)? = null

    private val gainRange = 16f
    private val plot = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9AA3B5") }
    private val path = Path()
    private val bandColors = intArrayOf(
        Color.parseColor("#17B3B3"), Color.parseColor("#C026C0"),
        Color.parseColor("#C9C21E"), Color.parseColor("#E0890F"),
        Color.parseColor("#4F8BFF"), Color.parseColor("#FF5C8A")
    )
    private val gridHz = floatArrayOf(
        30f, 40f, 50f, 60f, 70f, 80f, 90f, 100f, 200f, 300f, 400f, 500f, 600f, 700f, 800f, 900f,
        1000f, 2000f, 3000f, 4000f, 5000f, 6000f, 7000f, 8000f, 9000f, 10000f
    )
    private val labelsWide = floatArrayOf(20f, 40f, 60f, 100f, 200f, 400f, 600f, 1000f, 2000f, 3000f, 4000f, 5000f, 6000f, 10000f, 20000f)
    private val labelsNarrow = floatArrayOf(20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f)

    private fun layoutPlot() {
        if (showLabels) plot.set(30 * d, 8 * d, width - 8 * d, height - 20 * d)
        else plot.set(0f, 0f, width.toFloat(), height.toFloat())
    }

    private fun xOf(hz: Float) = plot.left + plot.width() * (ln(hz / 20f) / ln(1000f))
    private fun hzOf(x: Float) = 20f * 1000f.pow(((x - plot.left) / plot.width()).coerceIn(0f, 1f))
    private fun yOfGain(db: Float) = plot.centerY() - db * (plot.height() / 2f) / gainRange
    private fun gainOfY(y: Float) = (plot.centerY() - y) * gainRange / (plot.height() / 2f)
    private fun yOfLevel(db: Float) = plot.bottom - plot.height() * ((db + 90f) / 90f).coerceIn(0f, 1f)

    private fun hzLabel(hz: Float) = if (hz >= 1000f) "${(hz / 1000f).toInt()}k" else "${hz.toInt()}"

    private fun bandDb(b: Band, hz: Float): Float {
        val f0 = Conv.eqFreq(b.f)
        val g = Conv.eqGain(b.g)
        val q = Conv.eqQ(b.q)
        val x = hz / f0
        val x2 = x * x
        return when (b.type) {
            2, 3 -> {
                val a = 10f.pow(g / 40f)
                val num = (1 - x2) * (1 - x2) + (x * a / q) * (x * a / q)
                val den = (1 - x2) * (1 - x2) + (x / (a * q)) * (x / (a * q))
                10f * log10(num / den)
            }
            1 -> {
                val a = 10f.pow(g / 40f); val k = sqrt(a) / 0.707f * x
                val num = (a - x2) * (a - x2) + k * k
                val den = (1 - a * x2) * (1 - a * x2) + k * k
                20f * log10(a) + 10f * log10(num / den)
            }
            4 -> {
                val a = 10f.pow(g / 40f); val k = sqrt(a) / 0.707f * x
                val num = (1 - a * x2) * (1 - a * x2) + k * k
                val den = (a - x2) * (a - x2) + k * k
                20f * log10(a) + 10f * log10(num / den)
            }
            0 -> hpDb(x)
            5 -> 10f * log10(1f / ((1 - x2) * (1 - x2) + (x / 0.707f) * (x / 0.707f)) + 1e-9f)
            else -> 0f
        }
    }

    private fun hpDb(x: Float): Float {
        val x2 = x * x
        return 10f * log10(x2 * x2 / ((1 - x2) * (1 - x2) + (x / 0.707f) * (x / 0.707f)) + 1e-9f)
    }

    private fun bandY(b: Band): Float =
        if (b.type == 0 || b.type == 5) plot.centerY() else yOfGain(Conv.eqGain(b.g))

    override fun onDraw(c: Canvas) {
        layoutPlot()
        val w = width.toFloat(); val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#1A1C20")
        c.drawRect(0f, 0f, w, h, paint)
        paint.color = Color.parseColor("#202328")
        c.drawRect(plot, paint)

        // Rejilla
        paint.strokeWidth = 1f
        paint.color = Color.parseColor("#3A3E46")
        for (hz in gridHz) { val x = xOf(hz); c.drawLine(x, plot.top, x, plot.bottom, paint) }
        for (g in -15..15 step 5) { val y = yOfGain(g.toFloat()); c.drawLine(plot.left, y, plot.right, y, paint) }
        paint.color = Color.parseColor("#5A606B")
        c.drawLine(plot.left, plot.top, plot.left, plot.bottom, paint)
        c.drawLine(plot.left, plot.bottom, plot.right, plot.bottom, paint)

        if (showLabels) {
            text.textSize = 11 * d
            text.textAlign = Paint.Align.RIGHT
            for (g in -15..15 step 5) c.drawText("$g", plot.left - 4 * d, yOfGain(g.toFloat()) + 4 * d, text)
            text.textAlign = Paint.Align.CENTER
            val list = if (plot.width() > 480 * d) labelsWide else labelsNarrow
            var lastRight = -1000f
            for (hz in list) {
                val x = xOf(hz)
                val lbl = hzLabel(hz)
                val tw = text.measureText(lbl)
                val left = (x - tw / 2).coerceAtLeast(plot.left - 6 * d)
                if (left < lastRight + 6 * d) continue
                val cx = left + tw / 2
                if (cx + tw / 2 > w) continue
                c.drawText(lbl, cx, h - 5 * d, text)
                lastRight = left + tw
            }
        }

        c.save()
        c.clipRect(plot)

        // RTA
        val r = rta
        if (r != null && r.size > 2) {
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#4455617A")
            val bw = plot.width() / r.size
            for (i in r.indices) {
                val x = xOf(Conv.binHz(i, r.size))
                c.drawRect(x - bw / 2, yOfLevel(r[i]), x + bw / 2, plot.bottom, paint)
            }
        }
        val pk = peak
        if (pk != null && pk.size > 2) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f * d
            paint.color = Color.parseColor("#AAFFC940")
            path.reset()
            for (i in pk.indices) {
                val x = xOf(Conv.binHz(i, pk.size)); val y = yOfLevel(pk[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            c.drawPath(path, paint)
        }

        // Frecuencias problema
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#CCFF8C00")
        for (m in markers) { val x = xOf(m); c.drawRect(x - 1.5f * d, plot.top, x + 1.5f * d, plot.bottom, paint) }

        // Curva
        val bs = bands
        if (bs != null) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f * d
            paint.color = if (eqOn) accent else Color.parseColor("#555B66")
            path.reset()
            var first = true
            var x = plot.left
            while (x <= plot.right) {
                val hz = hzOf(x)
                var sum = 0f
                for (b in bs) sum += bandDb(b, hz)
                if (lowCutOn && lowCutHz > 0f) sum += hpDb(hz / lowCutHz)
                val y = yOfGain(sum.coerceIn(-30f, 30f))
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                x += 2f
            }
            c.drawPath(path, paint)
        }
        c.restore()

        // LowCut
        if (lowCutHz > 0f && bs != null) {
            paint.style = Paint.Style.FILL
            paint.color = if (lowCutOn) Color.parseColor("#D01818") else Color.parseColor("#5A2020")
            c.drawCircle(xOf(lowCutHz), yOfGain(-13f), (if (showLabels) 11f else 6f) * d, paint)
        }

        // Puntos de banda
        if (bs != null) {
            val rad = if (showLabels) 12f * d else 6f * d
            for (i in bs.indices) {
                val b = bs[i]
                val bx = xOf(Conv.eqFreq(b.f))
                val by = bandY(b)
                paint.style = Paint.Style.FILL
                paint.color = bandColors[i % bandColors.size]
                if (!eqOn) paint.alpha = 110
                c.drawCircle(bx, by, rad, paint)
                paint.alpha = 255
                if (i == selected && showLabels) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 3 * d; paint.color = Color.WHITE
                    c.drawCircle(bx, by, rad + 5 * d, paint)
                }
            }
        }
    }

    private var dragging = -1 // -2 = LowCut

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val bs = bands
        if (bs == null) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN && onEmptyTap != null) { onEmptyTap?.invoke(); return true }
            return false
        }
        layoutPlot()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                var best = -1
                var bestD = 40 * d
                for (i in bs.indices) {
                    val b = bs[i]
                    val dist = hypot(e.x - xOf(Conv.eqFreq(b.f)), e.y - bandY(b))
                    if (dist < bestD) { bestD = dist; best = i }
                }
                if (lowCutHz > 0f && onLowCut != null) {
                    val dist = hypot(e.x - xOf(lowCutHz), e.y - yOfGain(-13f))
                    if (dist < bestD) { bestD = dist; best = -2 }
                }
                dragging = best
                if (best == -2 || best >= 0) {
                    if (best >= 0) { selected = best; onSelect?.invoke(best) }
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
                if (onEmptyTap != null) { onEmptyTap?.invoke(); return true }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging == -2) {
                    val hz = hzOf(e.x).coerceIn(20f, 400f)
                    lowCutHz = hz
                    onLowCut?.invoke(hz)
                    invalidate()
                    return true
                }
                if (dragging < 0) return false
                val b = bs[dragging]
                b.f = Conv.eqFreqF(hzOf(e.x))
                if (b.type != 0 && b.type != 5) {
                    val g = gainOfY(e.y).coerceIn(-15f, 15f)
                    b.g = Conv.eqGainF(if (abs(g) < 0.4f) 0f else g)
                }
                onBandChanged?.invoke(dragging)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return false
    }
}
