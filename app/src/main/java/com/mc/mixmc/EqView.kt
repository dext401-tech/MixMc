package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * EQ estilo FabFilter Pro-Q: espectro relleno, campana de color por banda, globo con datos,
 * pellizco para la Q, presion larga para el tipo, doble toque para mover la banda mas cercana
 * y "Spectrum Grab" (tocar un pico del espectro).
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
    var gainRange = 16f
    var lowCutOn = false
    var lowCutHz = -1f
    var onBandChanged: ((Int) -> Unit)? = null
    var onQChanged: ((Int) -> Unit)? = null
    var onSelect: ((Int) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null
    var onLowCut: ((Float) -> Unit)? = null
    var onLongPressBand: ((Int) -> Unit)? = null
    var onGrab: ((Float) -> Unit)? = null
    /** Version chica (Resumen): cualquier toque abre la pestaña. */
    var tapOnly = false

    private val plot = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8E96A8") }
    private val path = Path()
    private val rect = RectF()
    private var bgShader: LinearGradient? = null
    private var specShader: LinearGradient? = null
    private var shaderH = -1

    val bandColors = intArrayOf(
        Color.parseColor("#22C7C7"), Color.parseColor("#D84BD8"),
        Color.parseColor("#E3D23A"), Color.parseColor("#FF9A2E"),
        Color.parseColor("#5B9BFF"), Color.parseColor("#FF5C8A")
    )
    private val gridHz = floatArrayOf(
        30f, 40f, 50f, 60f, 70f, 80f, 90f, 100f, 200f, 300f, 400f, 500f, 600f, 700f, 800f, 900f,
        1000f, 2000f, 3000f, 4000f, 5000f, 6000f, 7000f, 8000f, 9000f, 10000f
    )
    private val labelsWide = floatArrayOf(20f, 40f, 60f, 100f, 200f, 400f, 600f, 1000f, 2000f, 3000f, 5000f, 10000f, 20000f)
    private val labelsNarrow = floatArrayOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f)
    private val notes = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val grabPeaks = ArrayList<Float>()
    private var bubbleUntil = 0L

    private fun layoutPlot() {
        if (showLabels) plot.set(30 * d, 8 * d, width - 8 * d, height - 20 * d)
        else plot.set(0f, 0f, width.toFloat(), height.toFloat())
    }

    private fun xOf(hz: Float) = plot.left + plot.width() * (ln(hz / 20f) / ln(1000f))
    private fun hzOf(x: Float) = 20f * 1000f.pow(((x - plot.left) / plot.width()).coerceIn(0f, 1f))
    private fun yOfGain(db: Float) = plot.centerY() - db * (plot.height() / 2f) / gainRange
    private fun gainOfY(y: Float) = (plot.centerY() - y) * gainRange / (plot.height() / 2f)
    private fun yOfLevel(db: Float) = plot.bottom - plot.height() * ((db + 80f) / 80f).coerceIn(0f, 1f)

    private fun hzLabel(hz: Float) = if (hz >= 1000f) "${(hz / 1000f).toInt()}k" else "${hz.toInt()}"

    fun noteName(hz: Float): String {
        val n = (12f * (ln(hz / 440f) / ln(2f)) + 69f).roundToInt()
        if (n < 0) return ""
        return notes[n % 12] + (n / 12 - 1)
    }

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

    private fun prominence(r: FloatArray, i: Int): Float {
        var s = 0f; var n = 0
        for (k in i - 8..i + 8) {
            if (k < 0 || k >= r.size || abs(k - i) <= 2) continue
            s += r[k]; n++
        }
        return if (n == 0) 0f else r[i] - s / n
    }

    override fun onDraw(c: Canvas) {
        layoutPlot()
        val w = width.toFloat(); val h = height.toFloat()
        if (shaderH != height) {
            shaderH = height
            bgShader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#1D222B"), Color.parseColor("#111317"), Shader.TileMode.CLAMP)
            specShader = LinearGradient(0f, plot.top, 0f, plot.bottom,
                Color.parseColor("#995B8DD6"), Color.parseColor("#105B8DD6"), Shader.TileMode.CLAMP)
        }
        paint.style = Paint.Style.FILL
        paint.shader = bgShader
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Rejilla
        paint.strokeWidth = 1f
        paint.color = Color.parseColor("#262B34")
        for (hz in gridHz) { val x = xOf(hz); c.drawLine(x, plot.top, x, plot.bottom, paint) }
        val step = if (gainRange <= 7f) 2 else if (gainRange <= 13f) 3 else 5
        val top = gainRange.toInt()
        var g = -top - (-top % step)
        while (g <= top) { val y = yOfGain(g.toFloat()); c.drawLine(plot.left, y, plot.right, y, paint); g += step }
        paint.color = Color.parseColor("#3A414D")
        c.drawLine(plot.left, plot.centerY(), plot.right, plot.centerY(), paint)

        if (showLabels) {
            text.textSize = 10.5f * d
            text.textAlign = Paint.Align.RIGHT
            g = -top - (-top % step)
            while (g <= top) {
                c.drawText(if (g > 0) "+$g" else "$g", plot.left - 4 * d, yOfGain(g.toFloat()) + 4 * d, text); g += step
            }
            text.textAlign = Paint.Align.CENTER
            val list = if (plot.width() > 480 * d) labelsWide else labelsNarrow
            var lastRight = -1000f
            for (hz in list) {
                val x = xOf(hz)
                val lbl = hzLabel(hz)
                val tw = text.measureText(lbl)
                if (x - tw / 2 < lastRight + 6 * d || x + tw / 2 > w) continue
                c.drawText(lbl, x, h - 5 * d, text)
                lastRight = x + tw / 2
            }
        }

        c.save()
        c.clipRect(plot)

        // Espectro (RTA) relleno y suavizado
        grabPeaks.clear()
        val r = rta
        if (r != null && r.size > 4) {
            path.reset()
            path.moveTo(plot.left, plot.bottom)
            var px = xOf(Conv.binHz(0, r.size)); var py = yOfLevel(r[0])
            path.lineTo(px, py)
            for (i in 1 until r.size) {
                val x = xOf(Conv.binHz(i, r.size)); val y = yOfLevel(r[i])
                path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
                px = x; py = y
            }
            path.lineTo(px, py)
            path.lineTo(plot.right, plot.bottom)
            path.close()
            paint.style = Paint.Style.FILL
            paint.shader = specShader
            c.drawPath(path, paint)
            paint.shader = null
            for (i in 2 until r.size - 2) {
                if (r[i] >= r[i - 1] && r[i] >= r[i + 1] && r[i] > -70f && prominence(r, i) > 10f) grabPeaks.add(Conv.binHz(i, r.size))
            }
        }
        val pk = peak
        if (pk != null && pk.size > 4) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.2f * d
            paint.color = Color.parseColor("#88FFD866")
            path.reset()
            for (i in pk.indices) {
                val x = xOf(Conv.binHz(i, pk.size)); val y = yOfLevel(pk[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            c.drawPath(path, paint)
        }
        // Picos que se pueden "agarrar"
        if (showLabels && onGrab != null) {
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#CCFFB347")
            for (hz in grabPeaks) {
                val x = xOf(hz)
                path.reset()
                path.moveTo(x - 5 * d, plot.top + 2 * d); path.lineTo(x + 5 * d, plot.top + 2 * d); path.lineTo(x, plot.top + 10 * d); path.close()
                c.drawPath(path, paint)
            }
        }

        // Frecuencias problema
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#CCFF8C00")
        for (m in markers) { val x = xOf(m); c.drawRect(x - 1.5f * d, plot.top, x + 1.5f * d, plot.bottom, paint) }

        val bs = bands
        if (bs != null && lowCutOn && lowCutHz > 0f) {
            // Zona cortada por el LowCut, en rojo
            val zero = plot.centerY()
            path.reset()
            path.moveTo(plot.left, zero)
            var x = plot.left
            while (x <= plot.right) {
                val db = hpDb(hzOf(x) / lowCutHz)
                if (db > -0.05f && x > xOf(lowCutHz)) break
                path.lineTo(x, yOfGain(db.coerceIn(-40f, 0f)))
                x += 2f
            }
            path.lineTo(x, zero)
            path.close()
            paint.style = Paint.Style.FILL
            paint.color = if (selected == -1) 0x88D01818.toInt() else 0x55D01818
            c.drawPath(path, paint)
        }
        if (bs != null) {
            // Campana de cada banda (gris fantasma si el EQ esta apagado)
            val zero = plot.centerY()
            for (i in bs.indices) {
                val b = bs[i]
                if ((b.type == 2 || b.type == 3 || b.type == 1 || b.type == 4) && abs(Conv.eqGain(b.g)) < 0.2f) continue
                path.reset()
                path.moveTo(plot.left, zero)
                var x = plot.left
                while (x <= plot.right) {
                    path.lineTo(x, yOfGain(bandDb(b, hzOf(x)).coerceIn(-40f, 40f)))
                    x += 3f
                }
                path.lineTo(plot.right, zero)
                path.close()
                paint.style = Paint.Style.FILL
                paint.color = if (!eqOn) 0x30B0B6C2
                else (bandColors[i % bandColors.size] and 0x00FFFFFF) or (if (i == selected) 0x55000000 else 0x30000000)
                c.drawPath(path, paint)
            }
            // Curva total con brillo
            path.reset()
            var first = true
            var x = plot.left
            while (x <= plot.right) {
                val hz = hzOf(x)
                var sum = 0f
                if (eqOn) for (b in bs) sum += bandDb(b, hz)
                if (lowCutOn && lowCutHz > 0f) sum += hpDb(hz / lowCutHz)
                val y = yOfGain(sum.coerceIn(-40f, 40f))
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                x += 2f
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 8f * d
            paint.color = (accent and 0x00FFFFFF) or 0x30000000
            c.drawPath(path, paint)
            paint.strokeWidth = 2.5f * d
            paint.color = Color.parseColor("#F2F6FA")
            c.drawPath(path, paint)
        }
        c.restore()

        // LowCut
        if (lowCutHz > 0f && bs != null) {
            paint.style = Paint.Style.FILL
            paint.color = if (lowCutOn) Color.parseColor("#E5383B") else Color.parseColor("#5A2427")
            val lx = xOf(lowCutHz); val ly = yOfGain(-gainRange * 0.8f)
            c.drawCircle(lx, ly, (if (showLabels) 10f else 5f) * d, paint)
            if (showLabels) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.color = Color.WHITE
                c.drawCircle(lx, ly, 10f * d, paint)
                if (selected == -1) { paint.strokeWidth = 3 * d; c.drawCircle(lx, ly, 16f * d, paint) }
            }
        }

        // Puntos
        if (bs != null) {
            val rad = if (showLabels) 10f * d else 5f * d
            for (i in bs.indices) {
                val b = bs[i]
                val bx = xOf(Conv.eqFreq(b.f)); val by = bandY(b)
                val col = bandColors[i % bandColors.size]
                if (i == selected && showLabels) {
                    paint.style = Paint.Style.FILL
                    paint.color = (col and 0x00FFFFFF) or 0x44000000
                    c.drawCircle(bx, by, rad + 9 * d, paint)
                }
                paint.style = Paint.Style.FILL
                paint.color = col
                if (!eqOn) paint.alpha = 110
                c.drawCircle(bx, by, if (i == selected && showLabels) rad + 3 * d else rad, paint)
                paint.alpha = 255
                if (showLabels) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.color = Color.WHITE
                    c.drawCircle(bx, by, if (i == selected) rad + 3 * d else rad, paint)
                    text.textAlign = Paint.Align.CENTER; text.textSize = 10 * d; text.color = Color.BLACK
                    c.drawText("${i + 1}", bx, by + 3.5f * d, text)
                    text.color = Color.parseColor("#8E96A8")
                }
            }
            // Globo con datos
            if (showLabels && (dragging >= 0 || SystemClock.uptimeMillis() < bubbleUntil) && selected in bs.indices) {
                val b = bs[selected]
                val hz = Conv.eqFreq(b.f)
                val l1 = "${Conv.freqText(hz)}  ${noteName(hz)}"
                val l2 = if (b.type == 0 || b.type == 5) Conv.EQ_TYPES[b.type]
                else String.format("%+.1f dB   Q %.1f", Conv.eqGain(b.g), Conv.eqQ(b.q))
                text.textSize = 12 * d; text.textAlign = Paint.Align.LEFT
                val tw = max(text.measureText(l1), text.measureText(l2)) + 16 * d
                val bx = xOf(hz); val by = bandY(b)
                var left = bx - tw / 2
                left = left.coerceIn(plot.left, plot.right - tw)
                var topY = by - 62 * d
                if (topY < plot.top) topY = by + 22 * d
                rect.set(left, topY, left + tw, topY + 40 * d)
                paint.style = Paint.Style.FILL; paint.color = Color.parseColor("#EE0D0F13")
                c.drawRoundRect(rect, 8 * d, 8 * d, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f * d; paint.color = bandColors[selected % bandColors.size]
                c.drawRoundRect(rect, 8 * d, 8 * d, paint)
                text.color = Color.WHITE
                c.drawText(l1, left + 8 * d, topY + 16 * d, text)
                text.color = Color.parseColor("#B8C0CE")
                c.drawText(l2, left + 8 * d, topY + 33 * d, text)
                text.color = Color.parseColor("#8E96A8")
                postInvalidateDelayed(200)
            }
        }
    }

    // ---------------- Toque ----------------

    private var dragging = -1 // -2 = LowCut
    private var pinching = false
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private var lastEmptyTap = 0L
    private val slop = 8f * resources.displayMetrics.density
    private val handlerUi = Handler(Looper.getMainLooper())
    private val longPress = Runnable {
        val i = dragging
        if (i >= 0 && !moved && !pinching) {
            dragging = -1
            onLongPressBand?.invoke(i)
        }
    }

    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(det: ScaleGestureDetector): Boolean {
            val bs = bands ?: return false
            if (selected !in bs.indices) return false
            val b = bs[selected]
            if (b.type == 0 || b.type == 5) return true
            val q = (Conv.eqQ(b.q) / det.scaleFactor).coerceIn(0.3f, 10f)
            b.q = Conv.eqQF(q)
            onQChanged?.invoke(selected)
            bubbleUntil = SystemClock.uptimeMillis() + 1500
            invalidate()
            return true
        }
    })

    private fun doubleTapAt(x: Float, y: Float) {
        val bs = bands ?: return
        val hz = hzOf(x)
        var best = 0
        var bestD = Float.MAX_VALUE
        for (i in bs.indices) {
            val dd = abs(ln(Conv.eqFreq(bs[i].f) / hz))
            if (dd < bestD) { bestD = dd; best = i }
        }
        val b = bs[best]
        b.f = Conv.eqFreqF(hz)
        if (b.type != 0 && b.type != 5) b.g = Conv.eqGainF(gainOfY(y).coerceIn(-15f, 15f))
        selected = best
        onSelect?.invoke(best)
        onBandChanged?.invoke(best)
        bubbleUntil = SystemClock.uptimeMillis() + 1500
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val bs = bands
        if (tapOnly) {
            if (e.actionMasked == MotionEvent.ACTION_UP) onEmptyTap?.invoke()
            return true
        }
        if (bs == null) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN && onEmptyTap != null) { onEmptyTap?.invoke(); return true }
            return false
        }
        layoutPlot()
        if (showLabels) scaleDet.onTouchEvent(e)
        if (e.pointerCount > 1) {
            pinching = true
            handlerUi.removeCallbacks(longPress)
            dragging = -1
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pinching = false; moved = false
                downX = e.x; downY = e.y
                var best = -1
                var bestD = 40 * d
                for (i in bs.indices) {
                    val dist = hypot(e.x - xOf(Conv.eqFreq(bs[i].f)), e.y - bandY(bs[i]))
                    if (dist < bestD) { bestD = dist; best = i }
                }
                if (lowCutHz > 0f && onLowCut != null) {
                    val dist = hypot(e.x - xOf(lowCutHz), e.y - yOfGain(-gainRange * 0.8f))
                    if (dist < bestD) { best = -2 }
                }
                dragging = best
                if (best == -2) { selected = -1; onSelect?.invoke(-1) }
                if (best >= 0) {
                    selected = best
                    onSelect?.invoke(best)
                    bubbleUntil = SystemClock.uptimeMillis() + 1500
                    if (onLongPressBand != null) handlerUi.postDelayed(longPress, 550)
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pinching) return true
                if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                    moved = true
                    handlerUi.removeCallbacks(longPress)
                }
                if (!moved) return true
                if (dragging == -2) {
                    val hz = hzOf(e.x).coerceIn(20f, 400f)
                    lowCutHz = hz
                    onLowCut?.invoke(hz)
                    invalidate()
                    return true
                }
                if (dragging < 0) return true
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
            MotionEvent.ACTION_UP -> {
                handlerUi.removeCallbacks(longPress)
                if (!pinching && !moved && dragging == -1) {
                    val now = SystemClock.uptimeMillis()
                    val grabHz = grabPeaks.minByOrNull { abs(xOf(it) - e.x) }
                    when {
                        onEmptyTap != null -> onEmptyTap?.invoke()
                        grabHz != null && onGrab != null && abs(xOf(grabHz) - e.x) < 22 * d && e.y < plot.top + 60 * d -> onGrab?.invoke(grabHz)
                        now - lastEmptyTap < 350 -> { lastEmptyTap = 0L; doubleTapAt(e.x, e.y) }
                        else -> lastEmptyTap = now
                    }
                }
                if (dragging >= 0) bubbleUntil = SystemClock.uptimeMillis() + 1200
                dragging = -1
                pinching = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                handlerUi.removeCallbacks(longPress)
                dragging = -1; pinching = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return false
    }
}
