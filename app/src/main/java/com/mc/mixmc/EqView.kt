package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Grafica de EQ con el RTA encima. Los puntos de cada banda se pueden arrastrar. */
class EqView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density

    var bands: Array<Band>? = null
    var eqOn = true
    var rta: FloatArray? = null
    var peak: FloatArray? = null
    var markers: List<Float> = emptyList()
    var selected = 0
    var accent = Color.parseColor("#3DDC84")
    var onBandChanged: ((Int) -> Unit)? = null
    var onSelect: ((Int) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8A93A6"); textSize = 10f * resources.displayMetrics.density }
    private val path = Path()
    private val bandColors = intArrayOf(
        Color.parseColor("#FF5C5C"), Color.parseColor("#FFC940"),
        Color.parseColor("#3DDC84"), Color.parseColor("#4FA3FF"),
        Color.parseColor("#B07CFF"), Color.parseColor("#FF8C00")
    )

    private fun xOf(hz: Float) = width * (ln(hz / 20f) / ln(1000f))
    private fun hzOf(x: Float) = 20f * 1000f.pow((x / width).coerceIn(0f, 1f))
    private fun yOfGain(db: Float) = height / 2f - db * (height / 2f) / 18f
    private fun gainOfY(y: Float) = (height / 2f - y) * 18f / (height / 2f)
    private fun yOfLevel(db: Float) = height * (1f - ((db + 90f) / 90f).coerceIn(0f, 1f))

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
            0 -> 10f * log10(x2 * x2 / ((1 - x2) * (1 - x2) + (x / 0.707f) * (x / 0.707f)) + 1e-9f)
            5 -> 10f * log10(1f / ((1 - x2) * (1 - x2) + (x / 0.707f) * (x / 0.707f)) + 1e-9f)
            else -> 0f
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#0B0D11")
        c.drawRect(0f, 0f, w, h, paint)

        // Rejilla
        paint.color = Color.parseColor("#22262F"); paint.strokeWidth = 1f
        for (hz in floatArrayOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f)) {
            val x = xOf(hz); c.drawLine(x, 0f, x, h, paint)
            c.drawText(if (hz >= 1000) "${(hz / 1000).toInt()}k" else "${hz.toInt()}", x + 3 * d, h - 4 * d, text)
        }
        for (g in intArrayOf(-12, -6, 0, 6, 12)) {
            val y = yOfGain(g.toFloat()); c.drawLine(0f, y, w, y, paint)
        }

        // RTA
        val r = rta
        if (r != null && r.size > 2) {
            paint.color = Color.parseColor("#3355617A")
            val bw = w / r.size
            for (i in r.indices) {
                val x = xOf(Conv.binHz(i, r.size))
                c.drawRect(x - bw / 2, yOfLevel(r[i]), x + bw / 2, h, paint)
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

        // Marcadores (frecuencias problema)
        paint.style = Paint.Style.FILL
        for (m in markers) {
            paint.color = Color.parseColor("#CCFF8C00")
            val x = xOf(m)
            c.drawRect(x - 1.5f * d, 0f, x + 1.5f * d, h, paint)
        }

        // Curva de EQ
        val bs = bands ?: return
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * d
        paint.color = if (eqOn) accent else Color.parseColor("#555B66")
        path.reset()
        var first = true
        var x = 0f
        while (x <= w) {
            val hz = hzOf(x)
            var sum = 0f
            for (b in bs) sum += bandDb(b, hz)
            val y = yOfGain(sum.coerceIn(-24f, 24f))
            if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
            x += 3f
        }
        c.drawPath(path, paint)

        // Puntos de banda
        paint.style = Paint.Style.FILL
        for (i in bs.indices) {
            val b = bs[i]
            val bx = xOf(Conv.eqFreq(b.f))
            val by = if (b.type == 0 || b.type == 5) h / 2f else yOfGain(Conv.eqGain(b.g))
            paint.color = bandColors[i % bandColors.size]
            c.drawCircle(bx, by, (if (i == selected) 11f else 8f) * d, paint)
            paint.color = Color.BLACK
            text.color = Color.BLACK
            c.drawText("${i + 1}", bx - 3 * d, by + 4 * d, text)
            text.color = Color.parseColor("#8A93A6")
        }
    }

    private var dragging = -1

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val bs = bands
        if (bs == null) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN && onEmptyTap != null) { onEmptyTap?.invoke(); return true }
            return false
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                var best = -1; var bestD = 40 * d
                for (i in bs.indices) {
                    val b = bs[i]
                    val bx = xOf(Conv.eqFreq(b.f))
                    val by = if (b.type == 0 || b.type == 5) height / 2f else yOfGain(Conv.eqGain(b.g))
                    val dist = hypot(e.x - bx, e.y - by)
                    if (dist < bestD) { bestD = dist; best = i }
                }
                dragging = best
                if (best >= 0) {
                    selected = best
                    onSelect?.invoke(best)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
                if (onEmptyTap != null) { onEmptyTap?.invoke(); return true }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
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
