package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Tira de canales: deslizable con el dedo, ancho ajustable con pellizco,
 * master fijo a la derecha y alertas de color en el borde de cada canal.
 */
class MixerView(ctx: Context, private val app: MainActivity) : View(ctx) {
    private val d = resources.displayMetrics.density

    var stripW = 0f
    var visible: List<Strip> = Mix.strips
        set(v) { field = v; clampScroll(); invalidate() }
    var scrollPx = 0f
    var locked = false
    var scrollLock = false
    /** Canal mostrado en la ventana de fader detallado (se resalta). */
    var selectedForWin: Strip? = null

    private val scroller = OverScroller(ctx)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rect = RectF()

    private val headerH get() = (50f + 30f * (Mix.iconScale - 1f)).coerceAtLeast(44f) * d
    private val muteH get() = 30 * d
    private val panH get() = 22 * d
    private val gainH get() = 18 * d
    private val gap get() = 4 * d
    private val valueH get() = 30 * d
    private val dynH get() = 16 * d
    private val faderTop get() = headerH + muteH + panH + gainH + dynH + gap * 5 + 24 * d
    private val faderBottom get() = height - valueH - 14 * d
    private val masterW get() = max(stripW * 1.3f, 92 * d)
    private val stripsAreaW get() = width - masterW

    private val palette = intArrayOf(
        Color.parseColor("#5A6070"), Color.parseColor("#FF4D4D"), Color.parseColor("#3DDC84"),
        Color.parseColor("#FFD23F"), Color.parseColor("#4F8BFF"), Color.parseColor("#E056FD"),
        Color.parseColor("#3FD6E0"), Color.parseColor("#F2F2F2")
    )

    fun accentFor(mode: Int) = when {
        mode == 0 -> Color.parseColor("#3DDC84")
        mode <= 6 -> Color.parseColor("#F5C828")
        else -> Color.parseColor("#8A7CFF")
    }

    private fun bgFor(mode: Int) = when {
        mode == 0 -> Color.parseColor("#101A15")
        mode <= 6 -> Color.parseColor("#0F1626")
        else -> Color.parseColor("#1A1226")
    }

    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(det: ScaleGestureDetector): Boolean {
            val oldW = stripW
            stripW = (stripW * det.scaleFactor).coerceIn(40 * d, 170 * d)
            val contentX = scrollPx + det.focusX
            scrollPx = contentX * (stripW / oldW) - det.focusX
            clampScroll()
            invalidate()
            return true
        }

        override fun onScaleEnd(det: ScaleGestureDetector) {
            app.saveStripW(stripW / d)
        }
    })

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (stripW <= 0f) {
            val saved = app.loadStripW()
            stripW = if (saved > 0f) saved * d else {
                val count = if (app.isTablet) 17f else 8.5f
                ((w - 92 * d) / count).coerceIn(40 * d, 170 * d)
            }
        }
        clampScroll()
    }

    private fun maxScroll() = max(0f, visible.size * stripW - stripsAreaW)

    fun clampScroll() {
        scrollPx = scrollPx.coerceIn(0f, maxScroll())
    }

    /** Ajusta el ancho para que quepan exactos [count] canales, empezando en [startIdx]. */
    fun fitTo(count: Int, startIdx: Int) {
        if (width == 0) { post { fitTo(count, startIdx) }; return }
        val n = count.coerceAtLeast(1)
        var sw = (width - 92 * d) / n
        if (sw * 1.3f > 92 * d) sw = width / (n + 1.3f)
        val newW = sw.coerceIn(26 * d, 170 * d)
        scroller.forceFinished(true)
        val fromW = stripW; val fromS = scrollPx
        stripW = newW
        val toS = (startIdx * newW).coerceIn(0f, maxScroll())
        tabAnim?.cancel()
        if (abs(fromW - newW) < 0.5f && abs(fromS - toS) < 0.5f) { scrollPx = toS; invalidate(); return }
        tabAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                stripW = fromW + (newW - fromW) * t
                scrollPx = (fromS + (toS - fromS) * t).coerceIn(0f, maxScroll())
                invalidate()
            }
            start()
        }
    }

    private var tabAnim: android.animation.ValueAnimator? = null

    fun scrollToStrip(s: Strip) {
        val idx = visible.indexOf(s)
        if (idx < 0) return
        val target = (idx * stripW).coerceIn(0f, maxScroll())
        scroller.forceFinished(true)
        scroller.startScroll(scrollPx.toInt(), 0, (target - scrollPx).toInt(), 0, 300)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollPx = scroller.currX.toFloat()
            clampScroll()
            postInvalidateOnAnimation()
        }
    }

    private fun alertColor(s: Strip, now: Long): Int = when {
        s.fbUntil > now -> Color.parseColor("#FF8C00")
        s.clipUntil > now -> Color.parseColor("#FF2D2D")
        s.warnUntil > now -> Color.parseColor("#FFD23F")
        else -> 0
    }

    private fun alertRank(c: Int): Int = when (c) {
        Color.parseColor("#FF8C00") -> 3
        Color.parseColor("#FF2D2D") -> 2
        Color.parseColor("#FFD23F") -> 1
        else -> 0
    }

    private fun meterColor(db: Float) = when {
        db >= -6f -> Color.parseColor("#FF3B3B")
        db >= -18f -> Color.parseColor("#FFD23F")
        else -> Color.parseColor("#3DDC84")
    }

    // ---- Animacion suave: medidores con balistica y faders que se deslizan ----
    private val dispM = HashMap<String, Float>()
    private val dispF = HashMap<String, Float>()
    private var lastFrameNs = 0L
    private var frameDt = 0.016f
    private var animating = false

    /** Medidor: sube rapido, baja suave (unos 24 dB por segundo), como un medidor de verdad. */
    private fun smM(key: String, target: Float): Float {
        val cur = dispM[key] ?: target
        val n = if (target >= cur) cur + (target - cur) * min(1f, frameDt * 40f)
        else max(target, cur - 24f * frameDt)
        dispM[key] = n
        if (abs(n - target) > 0.2f && n > -80f) animating = true
        return n
    }

    /** Fader: si lo mueve otra persona (consola u otra app) se desliza en vez de brincar. */
    private fun smF(key: String, target: Float, direct: Boolean): Float {
        if (direct) { dispF[key] = target; return target }
        val cur = dispF[key] ?: target
        val n = if (abs(target - cur) < 0.002f) target else cur + (target - cur) * min(1f, frameDt * 14f)
        dispF[key] = n
        if (n != target) animating = true
        return n
    }

    override fun onDraw(c: Canvas) {
        val ns = System.nanoTime()
        frameDt = if (lastFrameNs == 0L) 0.016f else ((ns - lastFrameNs) / 1e9f).coerceIn(0.001f, 0.1f)
        lastFrameNs = ns
        animating = false
        drawAll(c)
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawAll(c: Canvas) {
        val now = System.currentTimeMillis()
        val mode = Mix.mode
        c.drawColor(if (Mix.gainMode) Color.parseColor("#1F150B") else bgFor(mode))
        val area = stripsAreaW
        val accent = accentFor(mode)
        val chAccent = if (Mix.gainMode) Color.parseColor("#FF9A2E") else accent

        c.save()
        c.clipRect(0f, 0f, area, height.toFloat())
        val first = max(0, (scrollPx / stripW).toInt())
        val last = min(visible.size - 1, ((scrollPx + area) / stripW).toInt())
        for (i in first..last) {
            val s = visible[i]
            val x0 = i * stripW - scrollPx
            drawChannel(c, s, x0, stripW, now)
        }
        c.restore()

        // Avisos de canales fuera de la vista
        var leftC = 0; var rightC = 0
        for (i in visible.indices) {
            val s = visible[i]
            val ac = alertColor(s, now)
            if (ac == 0) continue
            val x0 = i * stripW - scrollPx
            if (x0 + stripW * 0.5f < 0f && alertRank(ac) > alertRank(leftC)) leftC = ac
            if (x0 + stripW * 0.5f > area && alertRank(ac) > alertRank(rightC)) rightC = ac
        }
        if (leftC != 0) drawEdge(c, 0f, leftC, "◀")
        if (rightC != 0) drawEdge(c, area - 10 * d, rightC, "▶")

        drawMaster(c, area, masterW, accent)

        // Medidor grande de entrada mientras se ajusta la ganancia
        if (!Mix.gainMode) gainPin = null
        val tg = target
        val showStrip: Strip? = when {
            Mix.gainMode && tMode == FADER && !onMaster && tg != null && tg.kind == Kind.CH -> tg
            Mix.gainMode -> gainPin
            else -> null
        }
        overlayRect.setEmpty()
        if (showStrip != null) {
            val idx = visible.indexOf(showStrip)
            val cx = idx * stripW - scrollPx + stripW / 2
            drawGainMeter(c, showStrip, cx > width / 2f, showStrip === gainPin)
        }

        if (locked) {
            fill.color = Color.parseColor("#55000000")
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            text.textSize = 22 * d; text.color = Color.WHITE; text.textAlign = Paint.Align.CENTER
            c.drawText("🔒 BLOQUEADO", width / 2f, height / 2f, text)
            text.textAlign = Paint.Align.LEFT
        }
    }

    private var gainPin: Strip? = null
    private val overlayRect = RectF()
    private val closeRect = RectF()

    private fun drawGainMeter(c: Canvas, s: Strip, leftSide: Boolean, pinned: Boolean) {
        val half = width / 2f
        val x0 = if (leftSide) 12 * d else half + 12 * d
        val x1 = if (leftSide) half - 12 * d else width - 12 * d
        val y0 = height * 0.18f
        val y1 = y0 + 190 * d
        rect.set(x0, y0, x1, y1)
        overlayRect.set(rect)
        fill.color = Color.parseColor("#F0101318")
        c.drawRoundRect(rect, 16 * d, 16 * d, fill)
        stroke.color = Color.parseColor("#FF9A2E"); stroke.strokeWidth = 2 * d
        c.drawRoundRect(rect, 16 * d, 16 * d, stroke)
        val pad = 18 * d
        text.textAlign = Paint.Align.LEFT; text.color = Color.WHITE; text.textSize = 17 * d
        c.drawText("${s.shortLabel} · ${s.display}", x0 + pad, y0 + 30 * d, text)
        text.textAlign = Paint.Align.RIGHT; text.color = Color.parseColor("#FF9A2E")
        val gx = if (pinned) x1 - pad - 40 * d else x1 - pad
        c.drawText(String.format("Gain %+.1f dB", Conv.gainDb(s.gain)), gx, y0 + 30 * d, text)
        if (pinned) {
            closeRect.set(x1 - 44 * d, y0 + 4 * d, x1 - 4 * d, y0 + 44 * d)
            fill.color = Color.parseColor("#2A2F3A")
            c.drawRoundRect(closeRect, 10 * d, 10 * d, fill)
            text.textAlign = Paint.Align.CENTER; text.color = Color.WHITE; text.textSize = 18 * d
            c.drawText("✕", closeRect.centerX(), closeRect.centerY() + 6 * d, text)
            text.textSize = 17 * d
        } else closeRect.setEmpty()
        // Barra
        val bx0 = x0 + pad; val bx1 = x1 - pad
        val by0 = y0 + 62 * d; val by1 = by0 + 42 * d
        fun xOf(db: Float) = bx0 + (bx1 - bx0) * ((db + 60f) / 60f).coerceIn(0f, 1f)
        fill.color = Color.parseColor("#06080B")
        rect.set(bx0 - 4 * d, by0 - 4 * d, bx1 + 4 * d, by1 + 4 * d); c.drawRoundRect(rect, 8 * d, 8 * d, fill)
        // Zona ideal marcada arriba y abajo de la barra
        fill.color = 0xCC4CF58A.toInt()
        c.drawRect(xOf(Mix.zoneLo), by0 - 4 * d, xOf(Mix.zoneHi), by0 - 1 * d, fill)
        c.drawRect(xOf(Mix.zoneLo), by1 + 1 * d, xOf(Mix.zoneHi), by1 + 4 * d, fill)
        MeterStyle.drawHorizontal(c, fill, bx0, by0, bx1, by1, smM("g${s.id}", s.meter), s.peakHold, d)
        text.textAlign = Paint.Align.CENTER; text.textSize = 11 * d; text.color = Color.parseColor("#9AA3B5")
        for (m in intArrayOf(-60, -48, -36, -24, -18, -12, -6, 0)) {
            val x = xOf(m.toFloat())
            fill.color = Color.parseColor("#4A505C")
            c.drawRect(x - 0.5f * d, by1, x + 0.5f * d, by1 + 5 * d, fill)
            c.drawText("$m", x, by1 + 18 * d, text)
        }
        // Pico digital grande
        val pk = s.peakHold
        text.textSize = 34 * d; text.textAlign = Paint.Align.LEFT
        text.color = if (pk <= -89f) Color.parseColor("#5A6070") else MeterStyle.color(pk)
        c.drawText(if (pk <= -89f) "—" else String.format("%.1f dB", pk), bx0, y1 - 18 * d, text)
        text.textSize = 13 * d; text.textAlign = Paint.Align.RIGHT; text.color = Color.parseColor("#9AA3B5")
        val hint = when {
            pk <= -89f -> "Sin señal"
            pk >= -0.2f -> "¡SATURANDO! Baja la ganancia"
            pk >= -3f -> "¡Muy alto! Baja la ganancia"
            pk > Mix.zoneHi -> "Un poco alto"
            pk >= Mix.zoneLo -> "En la zona ideal ✓"
            else -> "Bajo: sube la ganancia"
        }
        c.drawText(hint, bx1, y1 - 22 * d, text)
        text.textAlign = Paint.Align.LEFT
    }

    private fun drawEdge(c: Canvas, x: Float, color: Int, arrow: String) {
        fill.color = color
        c.drawRect(x, 0f, x + 10 * d, height.toFloat(), fill)
        text.color = Color.BLACK; text.textSize = 12 * d; text.textAlign = Paint.Align.CENTER
        c.drawText(arrow, x + 5 * d, height / 2f, text)
        text.textAlign = Paint.Align.LEFT
    }

    private fun fit(s: String, maxW: Float): String {
        if (text.measureText(s) <= maxW) return s
        var t = s
        while (t.length > 1 && text.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    private fun drawButton(c: Canvas, x0: Float, y: Float, w: Float, h: Float, label: String, bg: Int, fg: Int) {
        rect.set(x0 + 4 * d, y, x0 + w - 4 * d, y + h)
        fill.color = bg
        c.drawRoundRect(rect, 6 * d, 6 * d, fill)
        text.color = fg; text.textSize = min(12 * d, w / 5f); text.textAlign = Paint.Align.CENTER
        c.drawText(fit(label, w - 10 * d), x0 + w / 2, y + h / 2 + text.textSize / 3, text)
        text.textAlign = Paint.Align.LEFT
    }

    private fun grReal(s: Strip) = System.currentTimeMillis() - s.grTime < 1500
    private fun gateClosed(s: Strip): Boolean =
        if (!s.gateOn) false else if (grReal(s)) s.gateGr > 1f else s.meter < Conv.gateThr(s.gateThr)
    private fun compGr(s: Strip): Float {
        if (!s.dynOn) return 0f
        if (grReal(s)) return s.dynGr
        val thr = Conv.dynThr(s.dynThr); val r = Conv.RATIO_VALUES[s.dynRatio.coerceIn(0, 11)]
        return if (s.meter > thr) (s.meter - thr) * (1f - 1f / r) else 0f
    }

    private fun drawFader(c: Canvas, x0: Float, w: Float, value: Float, meterDb: Float, accent: Int, showScale: Boolean, peakDb: Float = -999f, gainScale: Boolean = false, dynS: Strip? = null) {
        val top = faderTop; val bottom = faderBottom
        val trackX = x0 + w * 0.42f
        val meterX = x0 + w * 0.74f

        // Escala
        if (showScale) {
            text.textSize = 9 * d; text.color = Color.parseColor("#6B7385"); text.textAlign = Paint.Align.RIGHT
            fill.color = Color.parseColor("#2A2F3A")
            for (db in if (gainScale) intArrayOf(60, 48, 36, 24, 12, 0, -12) else intArrayOf(10, 5, 0, -10, -20, -30, -50)) {
                val y = bottom - (if (gainScale) Conv.gainF(db.toFloat()) else Conv.dbToFader(db.toFloat())) * (bottom - top)
                c.drawRect(trackX - 9 * d, y - 0.5f * d, trackX + 9 * d, y + 0.5f * d, fill)
                if (w > 70 * d) c.drawText(if (db > 0) "+$db" else "$db", trackX - 11 * d, y + 3 * d, text)
            }
            text.textAlign = Paint.Align.LEFT
        }
        // Riel
        fill.color = Color.parseColor("#05070A")
        rect.set(trackX - 2.5f * d, top, trackX + 2.5f * d, bottom)
        c.drawRoundRect(rect, 2 * d, 2 * d, fill)
        // Relleno hasta el valor
        val vy = bottom - value * (bottom - top)
        fill.color = (accent and 0x00FFFFFF) or 0x66000000
        c.drawRect(trackX - 2.5f * d, vy, trackX + 2.5f * d, bottom, fill)

        // Medidor
        val mw = if (w >= 70 * d) 7 * d else 5 * d
        MeterStyle.drawVertical(c, fill, meterX, top, meterX + mw, bottom, meterDb, if (peakDb > -998f) peakDb else -120f, d)
        // Barritas compactas G (gate) y C (compresor) junto al medidor
        var scaleX = meterX + mw
        if (dynS != null) {
            val bw = 3 * d; val bh = (bottom - top) * 0.28f
            val gx = meterX + mw + 2 * d
            for ((k, on) in listOf(dynS.gateOn, dynS.dynOn).withIndex()) {
                val bx = gx + k * (bw + 1.5f * d)
                fill.color = Color.parseColor("#1E1810"); c.drawRect(bx, top, bx + bw, top + bh, fill)
                val amt = if (!on) 0f else if (k == 0) (if (gateClosed(dynS)) 1f else 0f) else (compGr(dynS) / 20f).coerceIn(0f, 1f)
                if (amt > 0f) {
                    fill.color = if (k == 0) Color.parseColor("#E6463C") else Color.parseColor("#FF9628")
                    c.drawRect(bx, top, bx + bw, top + bh * amt, fill)
                }
            }
            scaleX = gx + 2 * bw + 2 * d
        }
        // Escala del medidor (dB de entrada)
        if (w >= 96 * d) {
            text.textSize = 8.5f * d; text.color = Color.parseColor("#7C8598"); text.textAlign = Paint.Align.LEFT
            for (m in intArrayOf(0, -6, -12, -18, -30, -40)) {
                val y = bottom - ((m + 60f) / 60f) * (bottom - top)
                fill.color = Color.parseColor("#3A404C")
                c.drawRect(scaleX, y - 0.5f * d, scaleX + 3 * d, y + 0.5f * d, fill)
                c.drawText("$m", scaleX + 4 * d, y + 3 * d, text)
            }
        }
        // Lectura digital del pico (ultimos 2 s)
        if (peakDb > -998f) {
            val txt = if (peakDb <= -89f) "—" else String.format("%.1f", peakDb)
            text.textSize = min(11 * d, w / 4.2f); text.textAlign = Paint.Align.CENTER
            val bw = min(w - 8 * d, text.measureText("-00.0") + 8 * d)
            val cy = top - 13 * d
            rect.set(x0 + w / 2 - bw / 2, cy - 9 * d, x0 + w / 2 + bw / 2, cy + 7 * d)
            fill.color = Color.parseColor("#05070A")
            c.drawRoundRect(rect, 3 * d, 3 * d, fill)
            text.color = if (peakDb <= -89f) Color.parseColor("#5A6070") else MeterStyle.color(peakDb)
            c.drawText(txt, x0 + w / 2, cy + 3 * d, text)
            text.textAlign = Paint.Align.LEFT
        }

        // Perilla del fader
        val capW = min(w * 0.5f, 46 * d); val capH = 24 * d
        rect.set(trackX - capW / 2, vy - capH / 2, trackX + capW / 2, vy + capH / 2)
        fill.color = Color.parseColor("#D8DCE4")
        c.drawRoundRect(rect, 4 * d, 4 * d, fill)
        fill.color = accent
        c.drawRect(rect.left + 3 * d, vy - 1.5f * d, rect.right - 3 * d, vy + 1.5f * d, fill)
    }

    private fun lum(c: Int): Float =
        (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f

    private fun drawChannel(c: Canvas, s: Strip, x0: Float, w: Float, now: Long) {
        val mode = Mix.mode
        val accent = if (Mix.gainMode) Color.parseColor("#FF9A2E") else accentFor(mode)
        val col = Mix.stripColor(s)
        val custom = s.appColor >= 0
        // Fondo (teñido con el color del canal, estilo Pro Tools)
        fill.color = Color.parseColor("#171A21")
        rect.set(x0 + 1.5f * d, 0f, x0 + w - 1.5f * d, height.toFloat())
        c.drawRoundRect(rect, 6 * d, 6 * d, fill)
        if (custom) {
            fill.color = (col and 0x00FFFFFF) or 0x2A000000
            c.drawRoundRect(rect, 6 * d, 6 * d, fill)
        }

        // Encabezado de color con dibujo y nombre
        rect.set(x0 + 2.5f * d, 1.5f * d, x0 + w - 2.5f * d, headerH - 1 * d)
        fill.color = if (custom || s.color % 8 != 0 || s.kind == Kind.FXR) col else Color.parseColor("#2A2F3A")
        c.drawRoundRect(rect, 7 * d, 7 * d, fill)
        val fg = if (lum(fill.color) > 0.6f) Color.parseColor("#14161B") else Color.WHITE
        val hasIcon = s.icon.isNotEmpty()
        if (hasIcon) {
            val area = headerH - 20 * d
            val isz = min(min(30 * d * Mix.iconScale, w * 0.85f), area)
            Icons.draw(c, s.icon, x0 + w / 2, 2 * d + area / 2, isz, fg, fill)
        }
        text.color = fg; text.textAlign = Paint.Align.CENTER
        text.textSize = min(if (hasIcon) 12.5f * d else 15 * d, w / 4.2f)
        val nameY = if (hasIcon) headerH - 6 * d else headerH / 2 + 6 * d
        c.drawText(fit(s.display, w - 8 * d), x0 + w / 2, nameY, text)
        text.textAlign = Paint.Align.LEFT

        // Mute
        val my = headerH + gap
        drawButton(c, x0, my, w, muteH, "MUTE",
            if (!s.on) Color.parseColor("#E53935") else Color.parseColor("#262B35"),
            if (!s.on) Color.WHITE else Color.parseColor("#8A93A6"))

        // Pan
        val py0 = my + muteH + gap
        val pan = Mix.cache["${s.base}/mix/pan"]?.toF() ?: 0.5f
        rect.set(x0 + 6 * d, py0 + 4 * d, x0 + w - 6 * d, py0 + panH - 4 * d)
        fill.color = Color.parseColor("#262B35")
        c.drawRoundRect(rect, 4 * d, 4 * d, fill)
        val pcx = x0 + w / 2
        val pxv = rect.left + rect.width() * pan
        fill.color = (if (custom) col else accent and 0x00FFFFFF or 0xFF000000.toInt())
        fill.alpha = 150
        c.drawRect(minOf(pcx, pxv), rect.top + 3 * d, maxOf(pcx, pxv), rect.bottom - 3 * d, fill)
        fill.alpha = 255
        fill.color = Color.WHITE
        c.drawRoundRect(pxv - 3 * d, py0 + 2 * d, pxv + 3 * d, py0 + panH - 2 * d, 2 * d, 2 * d, fill)
        fill.color = Color.parseColor("#5A606B")
        c.drawRect(pcx - 0.5f * d, rect.top, pcx + 0.5f * d, rect.bottom, fill)

        // Ganancia de entrada
        val gy = py0 + panH + gap
        text.textAlign = Paint.Align.CENTER; text.textSize = min(11.5f * d, w / 4.6f)
        if (s.kind == Kind.CH) {
            text.color = Color.parseColor("#FFB766")
            c.drawText(String.format("%+.1f dB", Conv.gainDb(s.gain)), x0 + w / 2, gy + gainH - 4 * d, text)
        } else {
            text.color = Color.parseColor("#555B66")
            c.drawText("—", x0 + w / 2, gy + gainH - 4 * d, text)
        }
        text.textAlign = Paint.Align.LEFT
        // Fila de dinamica: foquito del gate y reduccion del compresor
        if (s.kind == Kind.CH) {
            val dy = gy + gainH + gap
            val half = w / 2
            rect.set(x0 + 4 * d, dy, x0 + half - 1.5f * d, dy + dynH)
            fill.color = Color.parseColor("#10131A"); c.drawRoundRect(rect, 4 * d, 4 * d, fill)
            rect.set(x0 + half + 1.5f * d, dy, x0 + w - 4 * d, dy + dynH)
            c.drawRoundRect(rect, 4 * d, 4 * d, fill)
            val gClosed = gateClosed(s)
            fill.color = if (!s.gateOn) Color.parseColor("#3A3F4B") else if (gClosed) Color.parseColor("#F0463C") else Color.parseColor("#3CDC6E")
            c.drawCircle(x0 + 10 * d, dy + dynH / 2, 3.5f * d, fill)
            text.textSize = min(9.5f * d, w / 7.5f); text.textAlign = Paint.Align.LEFT
            text.color = if (s.gateOn) Color.parseColor("#DCE0E8") else Color.parseColor("#50565F")
            c.drawText("G", x0 + 16 * d, dy + dynH - 4.5f * d, text)
            val gr = compGr(s)
            text.color = if (s.dynOn) Color.parseColor("#DCE0E8") else Color.parseColor("#50565F")
            c.drawText("C", x0 + half + 5 * d, dy + dynH - 4.5f * d, text)
            if (s.dynOn) {
                text.color = Color.parseColor("#FF9628"); text.textAlign = Paint.Align.RIGHT
                c.drawText(if (gr < 0.5f) "0" else String.format("-%.0f", gr), x0 + w - 7 * d, dy + dynH - 4.5f * d, text)
                text.textAlign = Paint.Align.LEFT
            }
        }

        val value = Mix.stripValue(s)
        val canSend = Mix.stripAddr(s) != null
        val capCol = if (!s.on) Color.parseColor("#777777") else if (custom && !Mix.gainMode) col else accent
        val dv = smF("s${s.id}_${Mix.mode}", if (canSend) value else 0f, tMode == FADER && target === s && !onMaster)
        drawFader(c, x0, w, dv, smM("s${s.id}", s.meter), capCol, true, s.peakHold, Mix.gainMode, if (s.kind == Kind.CH) s else null)

        // Valor y etiqueta del canal
        text.color = if (canSend) Color.WHITE else Color.parseColor("#555B66")
        text.textSize = 11 * d; text.textAlign = Paint.Align.CENTER
        c.drawText(if (!canSend) "—" else if (Mix.gainMode) String.format("%+.1f", Conv.gainDb(value)) else Conv.faderText(value), x0 + w / 2, height - 17 * d, text)
        text.color = Color.parseColor("#7C8598"); text.textSize = 9.5f * d
        c.drawText(fit(s.shortLabel, w - 6 * d), x0 + w / 2, height - 5 * d, text)
        text.textAlign = Paint.Align.LEFT

        if (s === selectedForWin) {
            stroke.color = accent; stroke.strokeWidth = 3.5f * d
            rect.set(x0 + 3 * d, 2 * d, x0 + w - 3 * d, height - 2 * d)
            c.drawRoundRect(rect, 6 * d, 6 * d, stroke)
        }
        if (Mix.gainMode && s === gainPin) {
            stroke.color = Color.parseColor("#FF9A2E"); stroke.strokeWidth = 4 * d
            rect.set(x0 + 3 * d, 2 * d, x0 + w - 3 * d, height - 2 * d)
            c.drawRoundRect(rect, 6 * d, 6 * d, stroke)
        }
        // Alerta en el borde
        val ac = alertColor(s, now)
        if (ac != 0) {
            stroke.color = ac
            stroke.strokeWidth = if (alertRank(ac) >= 2) 4 * d else 2.5f * d
            rect.set(x0 + 3 * d, 2 * d, x0 + w - 3 * d, height - 2 * d)
            c.drawRoundRect(rect, 6 * d, 6 * d, stroke)
        }
        if (s.fbUntil > now && s.fbHz > 0f) {
            val label = Conv.freqText(s.fbHz)
            text.textSize = min(11 * d, w / 5f)
            val tw = text.measureText(label) + 8 * d
            val y = faderTop - 8 * d
            rect.set(x0 + w / 2 - tw / 2, y - 14 * d, x0 + w / 2 + tw / 2, y + 2 * d)
            fill.color = Color.parseColor("#FF8C00")
            c.drawRoundRect(rect, 4 * d, 4 * d, fill)
            text.color = Color.BLACK; text.textAlign = Paint.Align.CENTER
            c.drawText(label, x0 + w / 2, y - 2 * d, text)
            text.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawMaster(c: Canvas, x0: Float, w: Float, accent: Int) {
        val mode = Mix.mode
        fill.color = Color.parseColor("#0A0C10")
        c.drawRect(x0, 0f, x0 + w, height.toFloat(), fill)
        fill.color = (accent and 0x00FFFFFF) or 0x33000000
        rect.set(x0 + 3 * d, 0f, x0 + w - 3 * d, height.toFloat())
        c.drawRoundRect(rect, 6 * d, 6 * d, fill)
        fill.color = accent
        c.drawRect(x0 + 3 * d, 0f, x0 + w - 3 * d, 5 * d, fill)

        val label = when {
            mode == 0 -> "LR"
            mode <= 6 -> Mix.busName[mode - 1].ifBlank { "MON $mode" }
            else -> Mix.fxName[mode - 7].ifBlank { "FX ${mode - 6}" }
        }
        val key = when { mode == 0 -> "m_lr"; mode <= 6 -> "m_mon$mode"; else -> "m_fx${mode - 6}" }
        if (Icons.has(key)) {
            val area = headerH - 16 * d
            val isz = min(min(32 * d * Mix.iconScale, w * 0.75f), area)
            Icons.draw(c, key, x0 + w / 2, 4 * d + area / 2, isz, accent, fill)
            text.color = Color.WHITE; text.textSize = 10 * d; text.textAlign = Paint.Align.CENTER
            c.drawText(fit(label, w - 12 * d), x0 + w / 2, headerH - 4 * d, text)
            text.textAlign = Paint.Align.LEFT
        } else {
            text.color = accent; text.textSize = 10 * d
            c.drawText("MASTER", x0 + 8 * d, 18 * d, text)
            text.color = Color.WHITE; text.textSize = 13 * d
            c.drawText(fit(label, w - 12 * d), x0 + 8 * d, 38 * d, text)
        }

        val on = Mix.masterOn()
        drawButton(c, x0, headerH + gap, w, muteH, "MUTE",
            if (!on) Color.parseColor("#E53935") else Color.parseColor("#262B35"),
            if (!on) Color.WHITE else Color.parseColor("#8A93A6"))
        if (mode in 1..6) {
            val tap = Mix.busTap[mode - 1]
            val lbl = when (tap) { 3 -> "PRE"; 4 -> "POST"; else -> "TAP $tap" }
            drawButton(c, x0, headerH + gap * 2 + muteH, w, panH, lbl, Color.parseColor("#2E3A55"), Color.WHITE)
        }
        val v = Mix.masterValue()
        drawFader(c, x0, w, smF("m_${mode}", v, tMode == FADER && onMaster), smM("m_$mode", Mix.masterMeter()), accent, true)
        text.color = Color.WHITE; text.textSize = 12 * d; text.textAlign = Paint.Align.CENTER
        c.drawText(Conv.faderText(v), x0 + w / 2, height - 10 * d, text)
        text.textAlign = Paint.Align.LEFT
    }

    // ---------------- Toque ----------------

    private val NONE = 0; private val PENDING = 1; private val SCROLL = 2; private val FADER = 3; private val PAN = 4
    private var startPan = 0.5f
    private val handlerUi = android.os.Handler(android.os.Looper.getMainLooper())
    private var longFired = false
    private val longPress = Runnable {
        val t = target
        if (tMode == PENDING && region == 0 && t != null && !onMaster) {
            longFired = true
            tMode = NONE
            app.openChannelEditor(t)
        } else if (tMode == PENDING && region == 3 && t != null && !onMaster && !Mix.gainMode) {
            longFired = true
            tMode = NONE
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            app.openFaderWin(t)
        }
    }
    private val panTap = DoubleTapper()

    private class DoubleTapper {
        private var last = 0L
        private var key = -1
        fun tap(k: Int): Boolean {
            val now = android.os.SystemClock.uptimeMillis()
            val dbl = k == key && now - last < 350
            last = if (dbl) 0L else now; key = k
            return dbl
        }
    }
    private var tMode = NONE
    private var grab = false
    private var overlayTouch = false
    private var tapY = 0f
    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var anchorY = 0f
    private var target: Strip? = null
    private var onMaster = false
    private var region = 0
    private var startVal = 0f
    private var multi = false
    private var velocity: VelocityTracker? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    private fun regionAt(y: Float): Int = when {
        y < headerH -> 0
        y < headerH + gap + muteH -> 1
        y < headerH + gap * 2 + muteH + panH -> 2
        y < headerH + gap * 3 + muteH + panH + gainH -> 4
        else -> 3
    }

    private fun stripAt(x: Float): Strip? {
        if (stripW <= 0f) return null
        val idx = ((x + scrollPx) / stripW).toInt()
        return visible.getOrNull(idx)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (locked) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) app.toast("Pantalla bloqueada 🔒")
            return true
        }
        scaleDet.onTouchEvent(e)
        if (e.pointerCount > 1) {
            multi = true; handlerUi.removeCallbacks(longPress)
            tMode = NONE
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                multi = false
                overlayTouch = false
                if (Mix.gainMode && gainPin != null && overlayRect.contains(e.x, e.y)) {
                    overlayTouch = true
                    if (closeRect.contains(e.x, e.y)) { gainPin = null; invalidate() }
                    tMode = NONE
                    return true
                }
                downX = e.x; downY = e.y; lastX = e.x
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(e) }
                onMaster = e.x >= stripsAreaW
                target = if (onMaster) null else stripAt(e.x)
                region = regionAt(e.y)
                tMode = PENDING
                if (Mix.gainMode) invalidate()
                startVal = if (onMaster) Mix.masterValue() else target?.let { Mix.stripValue(it) } ?: 0f
                val capY = faderBottom - startVal * (faderBottom - faderTop)
                grab = region == 3 && abs(e.y - capY) <= 26 * d
                startPan = target?.let { Mix.cache["${it.base}/mix/pan"]?.toF() } ?: 0.5f
                longFired = false
                handlerUi.removeCallbacks(longPress)
                if ((region == 0 || region == 3) && target != null && !onMaster) handlerUi.postDelayed(longPress, 550)
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                if (multi || overlayTouch) return true
                val dx = e.x - downX; val dy = e.y - downY
                if (tMode == PENDING && (abs(dx) > slop || abs(dy) > slop)) handlerUi.removeCallbacks(longPress)
                if (tMode == PENDING && region == 2 && !onMaster && target != null && abs(dx) > slop && abs(dx) > abs(dy)) {
                    tMode = PAN
                } else if (tMode == PENDING) {
                    if (region == 3 && grab && abs(dy) > slop && abs(dy) > abs(dx) && (onMaster || target != null)) {
                        tMode = FADER; anchorY = e.y
                    } else if (!onMaster && !scrollLock && abs(dx) > slop && abs(dx) > abs(dy)) {
                        tMode = SCROLL
                    }
                }
                when (tMode) {
                    PAN -> {
                        val t = target
                        if (t != null) {
                            val nv = (startPan + (e.x - downX) / max(1f, stripW * 0.9f)).coerceIn(0f, 1f)
                            app.setPan(t, if (abs(nv - 0.5f) < 0.02f) 0.5f else nv)
                            invalidate()
                        }
                    }
                    SCROLL -> {
                        scrollPx -= (e.x - lastX)
                        clampScroll()
                        invalidate()
                    }
                    FADER -> {
                        val range = max(1f, faderBottom - faderTop) * (if (Mix.gainMode && !onMaster) 2f else 1f) * (if (Mix.fineMode) Mix.fineFactor else 1f)
                        val v = (startVal + (anchorY - e.y) / range).coerceIn(0f, 1f)
                        if (onMaster) app.setMaster(v) else target?.let { app.setStripLevel(it, v) }
                        invalidate()
                    }
                }
                lastX = e.x
            }
            MotionEvent.ACTION_UP -> {
                handlerUi.removeCallbacks(longPress)
                if (overlayTouch) { overlayTouch = false; tMode = NONE; return true }
                if (longFired) { longFired = false; tMode = NONE; return true }
                tapY = e.y
                if (tMode == PENDING && !multi) handleTap()
                if (tMode == SCROLL) {
                    velocity?.let {
                        it.computeCurrentVelocity(1000)
                        scroller.fling(scrollPx.toInt(), 0, (-it.xVelocity).toInt(), 0, 0, maxScroll().toInt(), 0, 0)
                        postInvalidateOnAnimation()
                    }
                }
                velocity?.recycle(); velocity = null
                tMode = NONE
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                handlerUi.removeCallbacks(longPress)
                velocity?.recycle(); velocity = null
                tMode = NONE
            }
        }
        return true
    }

    private var lastTapKey = -99
    private var lastTapTime = 0L

    /** Doble toque en la zona del fader = 0 dB. Un toque sencillo no lo mueve. */
    private fun faderTap(key: Int): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val dbl = key == lastTapKey && now - lastTapTime < 350
        if (dbl) { lastTapKey = -99 } else { lastTapKey = key; lastTapTime = now }
        return dbl
    }

    private fun handleTap() {
        if (onMaster) {
            when (region) {
                0 -> app.onMasterHeaderTap()
                1 -> app.toggleMasterMute()
                2 -> if (Mix.mode in 1..6) app.togglePrePost()
                3 -> if (faderTap(-1)) { app.setMaster(Conv.dbToFader(0f)); invalidate() }
            }
            return
        }
        val s = target ?: return
        if (app.faderWinOpen() && (region == 0 || region == 3)) { app.openFaderWin(s); return }
        when (region) {
            0 -> app.openStrip(s)
            1 -> app.toggleMute(s)
            2 -> if (panTap.tap(s.id)) { app.setPan(s, 0.5f); invalidate() }
            4 -> if (s.kind == Kind.CH) app.openStripTab(s, 1)
            3 -> when {
                tapY < faderTop -> { s.peakHold = -90f; s.peakTime = System.currentTimeMillis(); invalidate() }
                Mix.gainMode -> {
                    if (s.kind == Kind.CH) { gainPin = if (gainPin === s) null else s; invalidate() }
                }
                faderTap(s.id * 100 + Mix.mode) -> { app.setStripLevel(s, Conv.dbToFader(0f)); invalidate() }
            }
        }
    }
}
