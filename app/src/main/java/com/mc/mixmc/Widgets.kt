package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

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
        // Medidor
        p.color = C_TRACK
        c.drawRect(meterX, top, meterX + 7 * d, bottom, p)
        val frac = ((meterDb + 60f) / 60f).coerceIn(0f, 1f)
        if (frac > 0f) {
            p.color = when {
                meterDb >= -6f -> Color.parseColor("#FF3B3B")
                meterDb >= -18f -> Color.parseColor("#FFD23F")
                else -> Color.parseColor("#3DDC84")
            }
            c.drawRect(meterX, bottom - frac * (bottom - top), meterX + 7 * d, bottom, p)
        }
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
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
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
