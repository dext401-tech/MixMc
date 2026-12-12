package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.ln
import kotlin.math.roundToInt

private val C_TRACK = 0xFF05070A.toInt()
private val C_DIM = 0xFF8A93A6.toInt()

/** Detecta doble toque sin movimiento. */
private class DoubleTap {
    private var last = 0L
    fun tap(): Boolean {
        val now = SystemClock.uptimeMillis()
        val d = now - last < 350
        last = if (d) 0L else now
        return d
    }
}

/** Perilla: se gira arrastrando hacia arriba/abajo (movimiento relativo y con limite de velocidad). */
class KnobView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var value = 0f
    var label = ""
    var format: (Float) -> String = { "" }
    var accent = Color.parseColor("#3DDC84")
    var maxStep = 0.02f
    var steps = 0 // >0 = valores discretos
    var maxRadiusDp = 30f
    var onChange: ((Float) -> Unit)? = null
    var onDoubleTap: (() -> Unit)? = null
    var dragging = false
        private set
    private val dbl = DoubleTap()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private var lastY = 0f
    private var downY = 0f
    private var raw = 0f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val ts = min(12 * d, w / 6f)
        val rad = min(min(w / 2 - 6 * d, (h - ts * 2 - 14 * d) / 2), maxRadiusDp * d)
        if (rad < 6 * d) return
        val total = ts + 6 * d + rad * 2 + 6 * d + ts
        val top = (h - total) / 2
        t.color = Color.parseColor("#C8CED8"); t.textSize = ts
        c.drawText(label, w / 2, top + ts, t)
        val cx = w / 2; val cy = top + ts + 6 * d + rad
        r.set(cx - rad, cy - rad, cx + rad, cy + rad)
        p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.strokeCap = Paint.Cap.ROUND
        p.color = 0xFF2E333D.toInt()
        c.drawArc(r, 135f, 270f, false, p)
        p.color = accent
        c.drawArc(r, 135f, 270f * value.coerceIn(0f, 1f), false, p)
        p.style = Paint.Style.FILL; p.color = 0xFF14171C.toInt()
        c.drawCircle(cx, cy, rad - 6 * d, p)
        val ang = Math.toRadians((135f + 270f * value).toDouble())
        p.style = Paint.Style.STROKE; p.color = Color.WHITE; p.strokeWidth = 2.5f * d
        c.drawLine(cx + (rad * 0.2f * cos(ang)).toFloat(), cy + (rad * 0.2f * sin(ang)).toFloat(),
            cx + ((rad - 8 * d) * cos(ang)).toFloat(), cy + ((rad - 8 * d) * sin(ang)).toFloat(), p)
        t.color = Color.WHITE; t.textSize = ts
        c.drawText(format(value), cx, cy + rad + 6 * d + ts, t)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastY = e.y; downY = e.y; dragging = false; raw = value
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.y - downY) > 6 * d) dragging = true
                if (dragging) {
                    val dv = ((lastY - e.y) / (220 * d)).coerceIn(-maxStep, maxStep)
                    raw = (raw + dv).coerceIn(0f, 1f)
                    val nv = if (steps > 0) Math.round(raw * steps).toFloat() / steps else raw
                    if (nv != value) { value = nv; onChange?.invoke(nv); invalidate() }
                }
                lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging && onDoubleTap != null && dbl.tap()) onDoubleTap?.invoke()
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}

/** Slider horizontal: solo se mueve arrastrando (no brinca a donde tocas). */
class HSlider(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var value = 0f
    var label = ""
    var format: (Float) -> String = { "" }
    var accent = Color.parseColor("#3DDC84")
    var steps = 0 // >0 = valores discretos
    var resetValue: Float? = null
    var onChange: ((Float) -> Unit)? = null
    var dragging = false
        private set

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var downX = 0f
    private var startVal = 0f
    private val dbl = DoubleTap()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val ts = min(13 * d, h * 0.38f)
        t.textSize = ts; t.color = Color.WHITE; t.textAlign = Paint.Align.LEFT
        c.drawText(label, 4 * d, ts + 1 * d, t)
        t.textAlign = Paint.Align.RIGHT
        c.drawText(format(value), w - 4 * d, ts + 1 * d, t)
        val ty = ts + (h - ts) / 2 + 1 * d
        val th = min(8 * d, (h - ts) * 0.4f)
        r.set(6 * d, ty - th / 2, w - 6 * d, ty + th / 2)
        p.color = 0xFF262B35.toInt()
        c.drawRoundRect(r, th / 2, th / 2, p)
        val x = 6 * d + (w - 12 * d) * value.coerceIn(0f, 1f)
        p.color = (accent and 0x00FFFFFF) or 0x99000000.toInt()
        r.set(6 * d, ty - th / 2, x, ty + th / 2)
        c.drawRoundRect(r, th / 2, th / 2, p)
        p.color = Color.WHITE
        c.drawCircle(x, ty, min(9 * d, (h - ts) * 0.45f), p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; startVal = value; dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > 6 * d) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    var nv = (startVal + (e.x - downX) / (width - 12 * d)).coerceIn(0f, 1f)
                    if (steps > 0) nv = Math.round(nv * steps).toFloat() / steps
                    if (nv != value) { value = nv; onChange?.invoke(nv); invalidate() }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    val rv = resetValue
                    if (rv != null && dbl.tap() && rv != value) { value = rv; onChange?.invoke(rv); invalidate() }
                }
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}

/** Grafica de transferencia de gate o compresor, con punto de nivel en vivo. */
class DynGraph(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var isGate = false
    var on = false
    var thrDb = 0f
    var ratio = 1f
    var rangeDb = 60f
    var levelDb = -90f
    var accent = Color.parseColor("#3DDC84")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun out(i: Float): Float = if (isGate) {
        if (i >= thrDb) i else (i - rangeDb).coerceAtLeast(-60f)
    } else {
        if (i <= thrDb) i else thrDb + (i - thrDb) / ratio
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        val x0 = (width - s) / 2; val y0 = (height - s) / 2
        p.style = Paint.Style.FILL; p.color = 0xFF0B0D11.toInt()
        c.drawRect(x0, y0, x0 + s, y0 + s, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = 0xFF22262F.toInt()
        for (k in 1..5) {
            val v = s * k / 6f
            c.drawLine(x0 + v, y0, x0 + v, y0 + s, p)
            c.drawLine(x0, y0 + v, x0 + s, y0 + v, p)
        }
        fun px(db: Float) = x0 + s * ((db + 60f) / 60f)
        fun py(db: Float) = y0 + s * (1f - (db + 60f) / 60f)
        path.reset()
        var i = -60f
        var first = true
        while (i <= 0f) {
            val o = out(i)
            if (first) { path.moveTo(px(i), py(o)); first = false } else path.lineTo(px(i), py(o))
            i += 0.5f
        }
        p.strokeWidth = 2.5f * d
        p.color = if (on) accent else 0xFF555B66.toInt()
        c.drawPath(path, p)
        // Threshold
        p.strokeWidth = 1f * d; p.color = 0x66FFFFFF
        c.drawLine(px(thrDb), y0, px(thrDb), y0 + s, p)
        // Nivel en vivo
        if (levelDb > -60f) {
            p.style = Paint.Style.FILL
            p.color = if (levelDb >= -6f) Color.parseColor("#FF3B3B") else Color.parseColor("#FFD23F")
            c.drawCircle(px(levelDb), py(out(levelDb)), 5 * d, p)
        }
    }
}

/** Fader vertical del canal con medidor y doble toque a 0 dB. */
class VFader(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var value = 0f
    var meterDb = -90f
    var peakDb = -120f
    private val sm = MeterSmoother()
    var accent = Color.parseColor("#3DDC84")
    var onChange: ((Float) -> Unit)? = null
    var dragging = false
        private set

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var downY = 0f
    private var anchorY = 0f
    private var startVal = 0f
    private var grabbed = false
    private val dbl = DoubleTap()

    private val top get() = 12 * d
    private val bottom get() = height - 12 * d

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val trackX = w * 0.45f
        val meterX = w * 0.78f
        t.textSize = 10 * d; t.color = C_DIM; t.textAlign = Paint.Align.RIGHT
        p.color = 0xFF2A2F3A.toInt()
        for (db in intArrayOf(10, 5, 0, -10, -20, -30, -50)) {
            val y = bottom - Conv.dbToFader(db.toFloat()) * (bottom - top)
            c.drawRect(trackX - 10 * d, y - 0.5f * d, trackX + 10 * d, y + 0.5f * d, p)
            c.drawText(if (db > 0) "+$db" else "$db", trackX - 13 * d, y + 3 * d, t)
        }
        p.color = C_TRACK
        r.set(trackX - 3 * d, top, trackX + 3 * d, bottom)
        c.drawRoundRect(r, 3 * d, 3 * d, p)
        val vy = bottom - value * (bottom - top)
        p.color = (accent and 0x00FFFFFF) or 0x66000000
        c.drawRect(trackX - 3 * d, vy, trackX + 3 * d, bottom, p)
        // Medidor en segmentos
        MeterStyle.drawVertical(c, p, meterX, top, meterX + 7 * d, bottom, sm.step(meterDb), peakDb, d)
        if (sm.animating) postInvalidateOnAnimation()
        // Perilla
        val capW = min(w * 0.5f, 54 * d); val capH = 28 * d
        r.set(trackX - capW / 2, vy - capH / 2, trackX + capW / 2, vy + capH / 2)
        p.color = 0xFFD8DCE4.toInt()
        c.drawRoundRect(r, 4 * d, 4 * d, p)
        p.color = accent
        c.drawRect(r.left + 3 * d, vy - 1.5f * d, r.right - 3 * d, vy + 1.5f * d, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.y; startVal = value; dragging = false
                // Solo se mueve si agarras la perilla (con un margen)
                val vy = bottom - value * (bottom - top)
                grabbed = abs(e.y - vy) <= 26 * d
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!grabbed) return true
                if (!dragging && abs(e.y - downY) > 6 * d) { dragging = true; anchorY = e.y }
                if (dragging) {
                    val nv = (startVal + (anchorY - e.y) / (bottom - top)).coerceIn(0f, 1f)
                    if (nv != value) { value = nv; onChange?.invoke(nv); invalidate() }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging && dbl.tap()) {
                    val z = Conv.dbToFader(0f)
                    if (z != value) { value = z; onChange?.invoke(z); invalidate() }
                }
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}

/**
 * Grafica interactiva de compresor / gate: curva con knee, zona de accion sombreada,
 * punto en vivo con estela, threshold arrastrable y medidor de reduccion (GR).
 */
class DynView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var isGate = false
    var on = false
    var thrDb = -20f
    var ratio = 4f
    var kneeDb = 0f
    var rangeDb = 60f
    var gateMode = 3 // 0 Exp2, 1 Exp3, 2 Exp4, 3 Gate, 4 Duck
    var grDb = 0f
    var grReal = false
    var compact = false
    var accent = Color.parseColor("#3DDC84")
    var onThreshold: ((Float) -> Unit)? = null
    /** Compresor: makeup en dB y callbacks de los puntos que se arrastran en el dibujo. */
    var makeupDb = 0f
    var onRatio: ((Int) -> Unit)? = null
    var onKnee: ((Float) -> Unit)? = null      // rodilla en dB (0-20)
    var onMakeup: ((Float) -> Unit)? = null    // makeup en dB (0-24)
    var onRange: ((Float) -> Unit)? = null     // gate: rango en dB (3-60)
    var onReset: ((Int) -> Unit)? = null       // doble toque en un punto: 0 thr, 1 ratio, 2 knee, 3 makeup, 4 range
    /** Gate automatico: threshold cuando la banda toca (verde) y cuando hablas (amarillo). */
    var autoPlay: Float? = null
    var autoTalk: Float? = null
    var autoPlaying = false
    var onAutoPlay: ((Float) -> Unit)? = null
    var onAutoTalk: ((Float) -> Unit)? = null

    private val minDb get() = if (isGate) -80f else -60f
    private val trail = FloatArray(28) { -120f }
    private var ti = 0
    var levelDb = -120f
        private set

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()
    private val g = RectF()

    fun pushLevel(db: Float) {
        levelDb = db
        trail[ti] = db
        ti = (ti + 1) % trail.size
        invalidate()
    }

    fun out(i: Float): Float {
        if (isGate) {
            if (gateMode == 4) return if (i >= thrDb) i - rangeDb else i
            if (i >= thrDb) return i
            val floor = i - rangeDb
            return if (gateMode >= 3) floor else max(floor, thrDb + (i - thrDb) * (gateMode + 2))
        }
        val k = kneeDb
        if (k <= 0.01f) return if (i <= thrDb) i else thrDb + (i - thrDb) / ratio
        val lo = thrDb - k / 2; val hi = thrDb + k / 2
        return when {
            i < lo -> i
            i > hi -> thrDb + (i - thrDb) / ratio
            else -> i + (1f / ratio - 1f) * (i - lo) * (i - lo) / (2f * k)
        }
    }

    fun estimatedGr(): Float = max(0f, levelDb - out(levelDb)).coerceAtMost(60f)

    private fun layoutG() {
        val meterW = if (compact) 0f else 22 * d
        val avW = width - meterW - 6 * d; val avH = height.toFloat() - 4 * d
        if (compact) {
            val s = min(avW, avH); val x0 = (width - meterW - s) / 2
            g.set(x0, (height - s) / 2, x0 + s, (height + s) / 2)
        } else {
            // rectangular: aprovecha todo el espacio (max 2:1)
            val gw = min(avW, avH * 2f); val gh = min(avH, gw * 1.2f)
            val x0 = (width - meterW - gw) / 2
            g.set(x0, (height - gh) / 2, x0 + gw, (height + gh) / 2)
        }
    }

    private fun px(db: Float) = g.left + g.width() * ((db - minDb) / -minDb)
    private fun py(db: Float) = g.bottom - g.height() * ((db - minDb) / -minDb)
    private fun dbOfX(x: Float) = minDb + (-minDb) * ((x - g.left) / g.width())

    override fun onDraw(c: Canvas) {
        layoutG()
        p.style = Paint.Style.FILL
        p.color = 0xFF111418.toInt()
        c.drawRoundRect(g, 8 * d, 8 * d, p)
        // Zona de accion
        val tx = px(thrDb)
        p.color = if (isGate) 0x26FF4D4D else ((accent and 0x00FFFFFF) or 0x22000000)
        if (isGate && gateMode != 4) c.drawRect(g.left, g.top, tx, g.bottom, p) else c.drawRect(tx, g.top, g.right, g.bottom, p)
        if (!isGate && kneeDb > 0.01f) {
            p.color = (accent and 0x00FFFFFF) or 0x18000000
            c.drawRect(px(thrDb - kneeDb / 2), g.top, px(thrDb + kneeDb / 2), g.bottom, p)
        }
        // Rejilla
        p.strokeWidth = 1f; p.color = 0xFF232830.toInt()
        val step = 10f
        var v = minDb + step
        while (v < 0f) { c.drawLine(px(v), g.top, px(v), g.bottom, p); c.drawLine(g.left, py(v), g.right, py(v), p); v += step }
        // Linea unitaria
        p.color = 0xFF3A404B.toInt()
        c.drawLine(g.left, g.bottom, g.right, g.top, p)
        // Curva
        path.reset()
        var i = minDb
        var first = true
        while (i <= 0f) {
            val o = (out(i) + (if (isGate) 0f else makeupDb)).coerceIn(minDb, 0f)
            if (first) { path.moveTo(px(i), py(o)); first = false } else path.lineTo(px(i), py(o))
            i += 0.5f
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 7 * d
        p.color = ((if (on) accent else Color.GRAY) and 0x00FFFFFF) or 0x30000000
        c.drawPath(path, p)
        p.strokeWidth = 2.5f * d
        p.color = if (on) Color.parseColor("#F2F6FA") else Color.parseColor("#6A707C")
        c.drawPath(path, p)
        // Threshold
        p.strokeWidth = 1.5f * d; p.color = 0xCCFFFFFF.toInt()
        c.drawLine(tx, g.top, tx, g.bottom, p)
        if (!compact) {
            p.style = Paint.Style.FILL; p.color = Color.WHITE
            c.drawCircle(tx, g.top + 9 * d, 7 * d, p)
            t.textSize = 11 * d; t.color = Color.WHITE; t.textAlign = if (tx > g.centerX()) Paint.Align.RIGHT else Paint.Align.LEFT
            val lbl = String.format("Thr %.1f", thrDb)
            c.drawText(lbl, if (tx > g.centerX()) tx - 12 * d else tx + 12 * d, g.top + 13 * d, t)
        }
        // Estela y punto en vivo
        p.style = Paint.Style.FILL
        for (k in trail.indices) {
            val lv = trail[(ti + k) % trail.size]
            if (lv <= minDb) continue
            p.color = Color.WHITE
            p.alpha = (k * 140 / trail.size)
            c.drawCircle(px(lv), py(out(lv).coerceAtLeast(minDb)), 3 * d, p)
        }
        p.alpha = 255
        if (levelDb > minDb) {
            val acting = if (isGate) (if (gateMode == 4) levelDb >= thrDb else levelDb < thrDb) else levelDb > thrDb - kneeDb / 2
            val col = if (!on) Color.GRAY else if (acting) (if (isGate) Color.parseColor("#FF4D4D") else Color.parseColor("#FF9A2E")) else Color.parseColor("#3DDC84")
            val cx = px(levelDb); val cy = py(out(levelDb).coerceAtLeast(minDb))
            p.color = (col and 0x00FFFFFF) or 0x55000000
            c.drawCircle(cx, cy, 11 * d, p)
            p.color = col
            c.drawCircle(cx, cy, 6 * d, p)
        }
        // Lineas del gate automatico
        if (!compact) for ((k, v) in listOf(5 to autoPlay, 6 to autoTalk)) {
            if (v == null) continue
            val col = if (k == 5) 0xFF3DDC84.toInt() else 0xFFF5C828.toInt()
            val activeNow = (k == 5) == autoPlaying
            p.style = Paint.Style.STROKE; p.strokeWidth = (if (activeNow) 3f else 1.6f) * d
            p.color = (col and 0x00FFFFFF) or (if (activeNow) 0xDD000000.toInt() else 0x77000000)
            c.drawLine(px(v), g.top + 4 * d, px(v), g.bottom - 4 * d, p)
            p.style = Paint.Style.FILL
        }
        // Puntos para arrastrar (estilo plugin)
        if (!compact && onThreshold != null) {
            for ((k, hp) in handles().withIndex()) {
                if (hp == null) continue
                val act = dragH == k
                val accent = when (k) { 5 -> 0xFF3DDC84.toInt(); 6 -> 0xFFF5C828.toInt(); else -> this.accent }
                p.style = Paint.Style.FILL
                p.color = (accent and 0x00FFFFFF) or (if (act) 0x88000000.toInt() else 0x44000000)
                c.drawCircle(hp.x, hp.y, (if (act) 17f else 13f) * d, p)
                p.color = Color.WHITE; c.drawCircle(hp.x, hp.y, 7 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = accent; c.drawCircle(hp.x, hp.y, 7 * d, p)
                p.style = Paint.Style.FILL
                if (act || k != 0) {
                    val lbl = handleLabel(k)
                    t.textSize = 11 * d; t.textAlign = Paint.Align.CENTER
                    val tw = t.measureText(lbl) + 14 * d
                    var bx = hp.x; bx = bx.coerceIn(g.left + tw / 2, g.right - tw / 2)
                    val by = if (hp.y - 34 * d < g.top) hp.y + 22 * d else hp.y - 34 * d
                    r.set(bx - tw / 2, by, bx + tw / 2, by + 20 * d)
                    p.color = 0xE60A0C10.toInt(); c.drawRoundRect(r, 7 * d, 7 * d, p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = accent; c.drawRoundRect(r, 7 * d, 7 * d, p); p.style = Paint.Style.FILL
                    t.color = Color.WHITE; c.drawText(lbl, bx, by + 14 * d, t)
                }
            }
        }
        // Medidor de reduccion
        if (!compact) {
            val mx = g.right + 8 * d
            r.set(mx, g.top, mx + 14 * d, g.bottom)
            p.color = 0xFF0B0D10.toInt()
            c.drawRoundRect(r, 4 * d, 4 * d, p)
            val gr = (if (grReal) grDb else estimatedGr()).coerceIn(0f, 30f)
            if (gr > 0.05f) {
                p.color = Color.parseColor("#FF9A2E")
                c.drawRect(mx, g.top, mx + 14 * d, g.top + g.height() * (gr / 30f), p)
            }
            t.textAlign = Paint.Align.CENTER; t.textSize = 9 * d; t.color = Color.parseColor("#B8C0CE")
            c.drawText("GR", mx + 7 * d, g.bottom - 14 * d, t)
            c.drawText(if (gr < 0.05f) "0" else String.format("-%.0f", gr), mx + 7 * d, g.bottom - 3 * d, t)
            if (!grReal) c.drawText("est", mx + 7 * d, g.bottom - 25 * d, t)
        }
    }

    private var dragH = -1
    private var lastTapT = 0L; private var lastTapH = -1

    /** Posiciones de los puntos: 0 thr, 1 ratio, 2 knee, 3 makeup, 4 range. */
    private fun handles(): Array<PointF?> {
        val arr = arrayOfNulls<PointF>(7)
        autoPlay?.let { arr[5] = PointF(px(it), g.top + 16 * d) }
        autoTalk?.let { arr[6] = PointF(px(it), g.top + 16 * d) }
        if (isGate) {
            arr[0] = PointF(px(thrDb), py(thrDb))
            val xi = (minDb + thrDb) / 2f
            arr[4] = PointF(px(xi), py(out(xi).coerceAtLeast(minDb)))
        } else {
            arr[0] = PointF(px(thrDb), py((out(thrDb) + makeupDb).coerceIn(minDb, 0f)))
            val xr = thrDb + (0f - thrDb) * 0.7f
            arr[1] = PointF(px(xr), py((out(xr) + makeupDb).coerceIn(minDb, 0f)))
            arr[2] = PointF(px(thrDb + kneeDb / 2f), g.bottom - 16 * d)
            arr[3] = PointF(g.right - 18 * d, py((minDb * 0.55f + makeupDb).coerceIn(minDb, 0f)))
        }
        return arr
    }

    private fun handleLabel(k: Int): String = when (k) {
        0 -> String.format("THR %.1f dB", thrDb)
        1 -> if (ratio >= 99f) "RATIO ∞" else String.format("RATIO %.1f:1", ratio)
        2 -> String.format("KNEE %.0f", kneeDb / 4f)
        3 -> String.format("GAIN +%.1f", makeupDb)
        5 -> String.format("TOCANDO %.0f dB", autoPlay ?: 0f)
        6 -> String.format("HABLANDO %.0f dB", autoTalk ?: 0f)
        else -> String.format("RANGE %.0f dB", rangeDb)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (compact || onThreshold == null) return super.onTouchEvent(e)
        layoutG()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                var best = -1; var bd = 40 * d
                for ((k, hp) in handles().withIndex()) {
                    if (hp == null) continue
                    val dd = kotlin.math.hypot(e.x - hp.x, e.y - hp.y)
                    if (dd < bd) { bd = dd; best = k }
                }
                if (best < 0 && abs(e.x - px(thrDb)) < 28 * d && e.y in g.top..g.bottom) best = 0
                dragH = best
                if (best >= 0) {
                    val now = System.currentTimeMillis()
                    if (best == lastTapH && now - lastTapT < 320) { onReset?.invoke(best); lastTapH = -1 } else { lastTapH = best; lastTapT = now }
                    parent?.requestDisallowInterceptTouchEvent(true); invalidate()
                }
                return best >= 0
            }
            MotionEvent.ACTION_MOVE -> if (dragH >= 0) {
                when (dragH) {
                    0 -> { thrDb = dbOfX(e.x).coerceIn(minDb, 0f); onThreshold?.invoke(thrDb) }
                    1 -> {
                        val xr = thrDb + (0f - thrDb) * 0.7f
                        val outDb = dbOfY(e.y) - makeupDb
                        val num = xr - thrDb
                        val den = (outDb - thrDb).coerceAtLeast(0.01f)
                        val want = (num / den).coerceIn(1.1f, 100f)
                        var bi = 0; var bdist = Float.MAX_VALUE
                        for ((k, rv) in Conv.RATIO_VALUES.withIndex()) { val dd = abs(ln(rv) - ln(want)); if (dd < bdist) { bdist = dd; bi = k } }
                        ratio = Conv.RATIO_VALUES[bi]; onRatio?.invoke(bi)
                    }
                    2 -> { kneeDb = (2f * (dbOfX(e.x) - thrDb)).coerceIn(0f, 20f); kneeDb = (kneeDb / 4f).roundToInt() * 4f; onKnee?.invoke(kneeDb) }
                    3 -> { makeupDb = (dbOfY(e.y) - minDb * 0.55f).coerceIn(0f, 24f); makeupDb = (makeupDb * 2f).roundToInt() / 2f; onMakeup?.invoke(makeupDb) }
                    4 -> {
                        val xi = (minDb + thrDb) / 2f
                        rangeDb = (xi - dbOfY(e.y)).coerceIn(3f, 60f); onRange?.invoke(rangeDb)
                    }
                    5 -> { val v = dbOfX(e.x).coerceIn(minDb, 0f).let { kotlin.math.round(it) }; autoPlay = v; onAutoPlay?.invoke(v) }
                    6 -> { val v = dbOfX(e.x).coerceIn(minDb, 0f).let { kotlin.math.round(it) }; autoTalk = v; onAutoTalk?.invoke(v) }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragH = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return true
    }

    private fun dbOfY(y: Float) = minDb + (-minDb) * ((g.bottom - y) / g.height())
}

/** Envolvente de tiempos (attack / hold / release) que se arrastra con el dedo. */
class EnvView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var accent = Color.parseColor("#3DDC84")
    var attack = 0.1f; var hold = 0.2f; var release = 0.4f
    var showHold = true
    var labels: (Int, Float) -> String = { _, v -> String.format("%.2f", v) }
    var onChange: ((Int, Float) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private var drag = -1
    val isDragging get() = drag >= 0
    private fun seg() = width - 40 * d
    private fun xA() = 20 * d + seg() * 0.26f * (0.12f + 0.88f * attack.coerceIn(0f, 1f))
    private fun xH() = xA() + (if (showHold) seg() * 0.26f * (0.12f + 0.88f * hold.coerceIn(0f, 1f)) else seg() * 0.06f)
    private fun xR() = xH() + seg() * 0.42f * (0.12f + 0.88f * release.coerceIn(0f, 1f))
    override fun onDraw(c: Canvas) {
        val top = 22 * d; val bot = height - 8 * d
        p.color = 0xFF0E1116.toInt(); r.set(0f, 0f, width.toFloat(), height.toFloat()); c.drawRoundRect(r, 10 * d, 10 * d, p)
        val path = Path()
        path.moveTo(10 * d, bot); path.lineTo(20 * d, bot); path.lineTo(xA(), top); path.lineTo(xH(), top); path.lineTo(xR(), bot); path.lineTo(width - 10 * d, bot)
        val fill = Path(path); fill.close()
        p.color = (accent and 0x00FFFFFF) or 0x22000000; c.drawPath(fill, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = accent; c.drawPath(path, p); p.style = Paint.Style.FILL
        val pts = if (showHold) listOf(0 to PointF(xA(), top), 1 to PointF(xH(), top), 2 to PointF(xR(), bot)) else listOf(0 to PointF(xA(), top), 2 to PointF(xR(), bot))
        for ((k, pt) in pts) {
            p.color = (accent and 0x00FFFFFF) or (if (drag == k) 0x88000000.toInt() else 0x44000000); c.drawCircle(pt.x, pt.y, 11 * d, p)
            p.color = Color.WHITE; c.drawCircle(pt.x, pt.y, 5.5f * d, p)
        }
        // leyenda arriba: A · H · R con su valor (el que arrastras se resalta)
        t.textSize = 11 * d; t.textAlign = Paint.Align.LEFT
        var x = 10 * d
        for (k in listOf(0, 1, 2)) {
            if (k == 1 && !showHold) continue
            val name = when (k) { 0 -> "ATTACK"; 1 -> "HOLD"; else -> "RELEASE" }
            val v = when (k) { 0 -> attack; 1 -> hold; else -> release }
            val s = "$name ${labels(k, v)}"
            t.color = if (drag == k) accent else 0xFFC8CED8.toInt()
            c.drawText(s, x, 14 * d, t)
            x += t.measureText(s) + 16 * d
        }
        t.textAlign = Paint.Align.CENTER
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val c = listOf(0 to xA(), 1 to xH(), 2 to xR()).filter { showHold || it.first != 1 }
                drag = c.minByOrNull { abs(it.second - e.x) }?.takeIf { abs(it.second - e.x) < 44 * d }?.first ?: -1
                if (drag >= 0) parent?.requestDisallowInterceptTouchEvent(true)
                invalidate(); return drag >= 0
            }
            MotionEvent.ACTION_MOVE -> if (drag >= 0) {
                val s = seg()
                when (drag) {
                    0 -> attack = (((e.x - 20 * d) / (s * 0.26f) - 0.12f) / 0.88f).coerceIn(0f, 1f)
                    1 -> hold = (((e.x - xA()) / (s * 0.26f) - 0.12f) / 0.88f).coerceIn(0f, 1f)
                    2 -> release = (((e.x - xH()) / (s * 0.42f) - 0.12f) / 0.88f).coerceIn(0f, 1f)
                }
                onChange?.invoke(drag, when (drag) { 0 -> attack; 1 -> hold; else -> release })
                invalidate(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { drag = -1; parent?.requestDisallowInterceptTouchEvent(false); invalidate() }
        }
        return true
    }
}

/** Historial en movimiento (estilo FabFilter): entrada, salida y reduccion. */
class HistoryView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val n = 220
    private val inp = FloatArray(n) { -90f }
    private val gr = FloatArray(n)
    private var idx = 0
    var thrDb = -20f
    var accent = Color.parseColor("#3DDC84")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun push(inDb: Float, grDb: Float) {
        inp[idx] = inDb; gr[idx] = grDb.coerceIn(0f, 40f)
        idx = (idx + 1) % n
        invalidate()
    }

    private fun y(db: Float) = height * (1f - ((db + 60f) / 60f).coerceIn(0f, 1f))

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL; p.color = 0xFF0F1216.toInt()
        c.drawRoundRect(0f, 0f, w, h, 8 * d, 8 * d, p)
        val dx = w / (n - 1)
        // Entrada
        path.reset(); path.moveTo(0f, h)
        for (k in 0 until n) path.lineTo(k * dx, y(inp[(idx + k) % n]))
        path.lineTo(w, h); path.close()
        p.color = 0x553A6EA5
        c.drawPath(path, p)
        // Salida
        path.reset()
        for (k in 0 until n) {
            val j = (idx + k) % n
            val yy = y(inp[j] - gr[j])
            if (k == 0) path.moveTo(0f, yy) else path.lineTo(k * dx, yy)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d; p.color = accent
        c.drawPath(path, p)
        // Reduccion (desde arriba)
        p.style = Paint.Style.FILL; p.color = 0xCCFF9A2E.toInt()
        for (k in 0 until n) {
            val v = gr[(idx + k) % n]
            if (v > 0.1f) c.drawRect(k * dx, 0f, k * dx + dx + 0.5f, h * 0.45f * (v / 24f).coerceAtMost(1f), p)
        }
        // Threshold
        p.color = 0x88FFFFFF.toInt()
        val ty = y(thrDb)
        var x = 0f
        while (x < w) { c.drawRect(x, ty - 0.5f * d, x + 6 * d, ty + 0.5f * d, p); x += 12 * d }
        t.textSize = 9 * d; t.color = 0xFF8E96A8.toInt()
        c.drawText("entrada · salida · reducción (10 s)", 6 * d, h - 5 * d, t)
    }
}

/** Colores y dibujo de medidores en segmentos (estilo LED). */
object MeterStyle {
    val LOW = Color.parseColor("#3C6FA8")      // < -40: casi sin señal
    val GREEN = Color.parseColor("#27A85A")    // -40 .. -18: limpia
    val BGREEN = Color.parseColor("#4CF58A")   // -18 .. -12: zona ideal
    val YELLOW = Color.parseColor("#FFD23F")   // -12 .. -3: cerca del limite
    val ORANGE = Color.parseColor("#FF7A1A")   // -3 .. casi 0: muy cerca, sin distorsion
    val CLIP = Color.parseColor("#FF1744")     // 0: saturando (rojo fosforescente)

    fun color(db: Float): Int = when {
        db >= -0.2f -> CLIP
        db >= -3f -> ORANGE
        db >= -12f -> YELLOW
        db >= -18f -> BGREEN
        db >= -40f -> GREEN
        else -> LOW
    }

    private fun dim(c: Int) = (c and 0x00FFFFFF) or 0x26000000

    private fun blinkOn() = (SystemClock.uptimeMillis() / 180) % 2 == 0L

    /** Segmentos de 2 dB de -60 a 0. */
    fun drawVertical(c: Canvas, p: Paint, left: Float, top: Float, right: Float, bottom: Float, db: Float, peakDb: Float, density: Float) {
        val n = 30
        val gap = if ((bottom - top) / n > 4 * density) 1.2f * density else 0.6f * density
        val segH = (bottom - top) / n
        p.style = Paint.Style.FILL
        p.color = 0xFF05070A.toInt()
        c.drawRect(left, top, right, bottom, p)
        val clip = db >= -0.2f || peakDb >= -0.2f
        for (k in 0 until n) {
            val lo = -60f + k * 2f
            val y1 = bottom - k * segH
            val y0 = y1 - segH + gap
            val col = color(lo + 1f)
            val lit = db >= lo
            val isPeak = peakDb >= lo && peakDb < lo + 2f
            p.color = when {
                k == n - 1 && clip -> if (blinkOn()) CLIP else dim(CLIP)
                lit || isPeak -> col
                else -> dim(col)
            }
            c.drawRect(left, y0, right, y1, p)
        }
    }

    fun drawHorizontal(c: Canvas, p: Paint, left: Float, top: Float, right: Float, bottom: Float, db: Float, peakDb: Float, density: Float) {
        val n = 30
        val gap = 2f * density
        val segW = (right - left) / n
        p.style = Paint.Style.FILL
        val clip = db >= -0.2f || peakDb >= -0.2f
        for (k in 0 until n) {
            val lo = -60f + k * 2f
            val x0 = left + k * segW
            val col = color(lo + 1f)
            val lit = db >= lo
            val isPeak = peakDb >= lo && peakDb < lo + 2f
            p.color = when {
                k == n - 1 && clip -> if (blinkOn()) CLIP else dim(CLIP)
                lit || isPeak -> col
                else -> dim(col)
            }
            c.drawRoundRect(x0 + gap / 2, top, x0 + segW - gap / 2, bottom, 2 * density, 2 * density, p)
        }
    }
}


/** Suaviza un medidor: sube rapido y baja suave (unos 24 dB/s), calculado por tiempo real. */
class MeterSmoother {
    private var v = -90f
    private var lastNs = 0L
    var animating = false; private set
    fun step(target: Float): Float {
        val ns = System.nanoTime()
        val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1e9f).coerceIn(0.001f, 0.1f)
        lastNs = ns
        v = if (target >= v) v + (target - v) * kotlin.math.min(1f, dt * 40f) else kotlin.math.max(target, v - 24f * dt)
        animating = kotlin.math.abs(v - target) > 0.2f && v > -80f
        return v
    }
}
