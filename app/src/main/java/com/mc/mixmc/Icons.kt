package com.mc.mixmc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** Dibujos de instrumentos hechos con lineas (estilo limpio y uniforme). */
object Icons {
    class Item(val key: String, val name: String)

    val groups: List<Pair<String, List<Item>>> = listOf(
        "Norteño" to listOf(Item("acordeon", "Acordeón"), Item("bajoquinto", "Bajo quinto"), Item("bajosexto", "Bajo sexto"),
            Item("tuba", "Tuba"), Item("requinto", "Requinto"), Item("contrabajo", "Tololoche")),
        "Voces y música" to listOf(Item("voz", "Voz"), Item("mic", "Micrófono"), Item("coro", "Coro"), Item("diadema", "Diadema"),
            Item("bluetooth", "Bluetooth"), Item("usb", "USB / pistas"), Item("laptop", "Computadora")),
        "Batería" to listOf(Item("bombo", "Bombo"), Item("tarola", "Tarola"), Item("tom1", "Tom 1"), Item("tom2", "Tom 2"),
            Item("tom3", "Tom 3 (piso)"), Item("hihat", "Hi-hat"), Item("overhead", "Platillos"), Item("bateria", "Batería"),
            Item("octapad", "Octapad")),
        "Banda" to listOf(Item("tambora", "Tambora"), Item("trompeta", "Trompeta"), Item("trombon", "Trombón"),
            Item("clarinete", "Clarinete"), Item("sax", "Saxofón"), Item("charcheta", "Charcheta")),
        "Mariachi" to listOf(Item("violin", "Violín"), Item("guitarron", "Guitarrón"), Item("vihuela", "Vihuela"), Item("guitarra", "Guitarra")),
        "Percusión" to listOf(Item("congas", "Congas"), Item("timbales", "Timbales"), Item("guiro", "Güiro"), Item("percusion", "Maracas")),
        "Cuerdas y teclados" to listOf(Item("electrica", "Guitarra eléctrica"), Item("bajo", "Bajo eléctrico"), Item("flauta", "Flauta"),
            Item("piano", "Piano"), Item("teclado", "Teclado")),
        "Retornos FX" to listOf(Item("fxret1", "FX RET 1"), Item("fxret2", "FX RET 2"), Item("fxret3", "FX RET 3"), Item("fxret4", "FX RET 4")),
        "Otros" to listOf(Item("fx", "Efectos"), Item("ambiente", "Ambiente"))
    )

    private val bitmaps = HashMap<String, android.graphics.Bitmap>()
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    /** Carga los dibujos a color (res/drawable-nodpi/inst_*.png). */
    fun init(ctx: Context) {
        if (bitmaps.isNotEmpty()) return
        for ((_, items) in groups + listOf("" to (listOf("tom", "m_lr") + (1..6).map { "m_mon$it" } + (1..4).map { "m_fx$it" }).map { Item(it, "") })) for (it in items) {
            val id = ctx.resources.getIdentifier("inst_${it.key}", "drawable", ctx.packageName)
            if (id != 0) {
                try {
                    val o = android.graphics.BitmapFactory.Options().apply { inScaled = false }
                    android.graphics.BitmapFactory.decodeResource(ctx.resources, id, o)?.let { b -> bitmaps[it.key] = b }
                } catch (_: Exception) { }
            }
        }
    }

    fun has(key: String) = bitmaps.containsKey(key)

    fun nameOf(key: String) = groups.flatMap { it.second }.firstOrNull { it.key == key }?.name ?: ""

    private val path = Path()
    private val r = RectF()

    /** Dibuja el icono centrado en (cx, cy) dentro de un cuadro de lado [s]. */
    fun draw(c: Canvas, key: String, cx: Float, cy: Float, s: Float, color: Int, p: Paint) {
        val bmp = bitmaps[key]
        if (bmp != null) {
            val k = minOf(s / bmp.width, s / bmp.height)
            val w = bmp.width * k; val h = bmp.height * k
            dst.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            c.drawBitmap(bmp, null, dst, bmpPaint)
            return
        }
        val u = s / 24f // unidad: el icono se disena en una cuadricula de 24x24
        fun x(v: Float) = cx + (v - 12f) * u
        fun y(v: Float) = cy + (v - 12f) * u
        p.color = color
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.7f * u
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        fun line(a: Float, b: Float, cc: Float, dd: Float) = c.drawLine(x(a), y(b), x(cc), y(dd), p)
        fun circle(a: Float, b: Float, rad: Float, fill: Boolean = false) {
            p.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
            c.drawCircle(x(a), y(b), rad * u, p)
            p.style = Paint.Style.STROKE
        }
        fun oval(l: Float, t: Float, rr: Float, b: Float, fill: Boolean = false) {
            p.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
            r.set(x(l), y(t), x(rr), y(b)); c.drawOval(r, p)
            p.style = Paint.Style.STROKE
        }
        fun rect(l: Float, t: Float, rr: Float, b: Float, rad: Float = 1f, fill: Boolean = false) {
            p.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
            r.set(x(l), y(t), x(rr), y(b)); c.drawRoundRect(r, rad * u, rad * u, p)
            p.style = Paint.Style.STROKE
        }
        fun guitar(bodyY: Float, big: Float, small: Float, neckTop: Float, label: String?) {
            circle(12f, bodyY, big)
            circle(12f, bodyY - big - small + 1.5f, small)
            circle(12f, bodyY, big * 0.32f, true)
            line(12f, bodyY - big - small * 2 + 1.5f, 12f, neckTop)
            rect(10.5f, neckTop - 2.5f, 13.5f, neckTop, 0.6f, true)
            if (label != null) {
                p.style = Paint.Style.FILL; p.textSize = 7f * u; p.textAlign = Paint.Align.CENTER
                c.drawText(label, x(19.5f), y(20.5f), p)
                p.style = Paint.Style.STROKE
            }
        }
        when (key) {
            "voz", "mic" -> {
                rect(9f, 2.5f, 15f, 12.5f, 3f)
                line(9.5f, 6f, 14.5f, 6f); line(9.5f, 9f, 14.5f, 9f)
                path.reset(); path.moveTo(x(6.5f), y(10f)); path.quadTo(x(6.5f), y(17f), x(12f), y(17f)); path.quadTo(x(17.5f), y(17f), x(17.5f), y(10f))
                c.drawPath(path, p)
                line(12f, 17f, 12f, 21.5f); line(8.5f, 21.5f, 15.5f, 21.5f)
                if (key == "voz") { line(19.5f, 4f, 21f, 2.8f); line(20f, 7f, 22f, 7f) }
            }
            "coro" -> {
                rect(4f, 4f, 9f, 12f, 2.5f); line(6.5f, 12f, 6.5f, 20f)
                rect(15f, 4f, 20f, 12f, 2.5f); line(17.5f, 12f, 17.5f, 20f)
                rect(9.5f, 7f, 14.5f, 15f, 2.5f); line(12f, 15f, 12f, 21f)
            }
            "diadema" -> {
                path.reset(); path.moveTo(x(5f), y(13f)); path.cubicTo(x(5f), y(2f), x(19f), y(2f), x(19f), y(13f)); c.drawPath(path, p)
                rect(3.5f, 11f, 6.5f, 16f, 1.2f, true); rect(17.5f, 11f, 20.5f, 16f, 1.2f, true)
                path.reset(); path.moveTo(x(5f), y(16f)); path.quadTo(x(6f), y(21f), x(12f), y(20.5f)); c.drawPath(path, p)
                circle(13f, 20.5f, 1.4f, true)
            }
            "bombo" -> {
                circle(12f, 12f, 8.5f); circle(12f, 12f, 4.5f)
                line(6f, 19f, 4f, 22f); line(18f, 19f, 20f, 22f)
                circle(12f, 12f, 1.2f, true)
            }
            "tarola" -> {
                oval(4f, 7f, 20f, 11f); line(4f, 9f, 4f, 16f); line(20f, 9f, 20f, 16f)
                path.reset(); path.moveTo(x(4f), y(16f)); path.quadTo(x(12f), y(20f), x(20f), y(16f)); c.drawPath(path, p)
                line(8f, 10.6f, 8f, 17.6f); line(16f, 10.6f, 16f, 17.6f)
                line(15f, 2.5f, 19f, 6.5f); line(9f, 2.5f, 5f, 6.5f)
            }
            "tom" -> {
                oval(5f, 5f, 19f, 9.5f); line(5f, 7.2f, 5f, 17f); line(19f, 7.2f, 19f, 17f)
                path.reset(); path.moveTo(x(5f), y(17f)); path.quadTo(x(12f), y(21f), x(19f), y(17f)); c.drawPath(path, p)
                line(12f, 9.4f, 12f, 19f)
            }
            "hihat" -> {
                oval(3f, 6f, 21f, 9f); oval(3f, 9.5f, 21f, 12.5f)
                line(12f, 3f, 12f, 21.5f); line(8f, 21.5f, 16f, 21.5f)
            }
            "overhead" -> {
                path.reset(); path.moveTo(x(2.5f), y(10f)); path.quadTo(x(12f), y(4f), x(21.5f), y(10f)); path.quadTo(x(12f), y(12f), x(2.5f), y(10f)); c.drawPath(path, p)
                line(12f, 9f, 12f, 21.5f); line(8f, 21.5f, 16f, 21.5f)
                circle(12f, 7.6f, 1f, true)
            }
            "bateria" -> {
                circle(12f, 15f, 6f); circle(12f, 15f, 2.5f)
                oval(2f, 9f, 8f, 11f); line(2f, 10f, 2f, 13f); line(8f, 10f, 8f, 13f)
                oval(16f, 9f, 22f, 11f); line(16f, 10f, 16f, 13f); line(22f, 10f, 22f, 13f)
                oval(1f, 3f, 9f, 5f); oval(15f, 3f, 23f, 5f)
            }
            "acordeon" -> {
                // Acordeon de botones (diatonico): agudos con 3 filas, rejilla, fuelle y bajos con 2 filas
                p.strokeWidth = 1.3f * u
                rect(1f, 5.2f, 7.4f, 18.8f, 1.4f)
                for (bx in floatArrayOf(2.85f, 4.2f, 5.55f)) for (k in 0..4) circle(bx, 7.4f + k * 2.3f, 0.55f, true)
                rect(7.4f, 5.8f, 8.8f, 18.2f, 0.4f, true)
                val n = 5; val lft = 8.8f; val rgt = 16.8f; val tp = 4.4f; val bt = 19.6f; val st = (rgt - lft) / n
                p.strokeWidth = 1.1f * u
                path.reset(); path.moveTo(x(lft), y(tp + 0.9f))
                for (k in 0 until n) { path.lineTo(x(lft + k * st + st / 2), y(tp)); path.lineTo(x(lft + (k + 1) * st), y(tp + 0.9f)) }
                c.drawPath(path, p)
                path.reset(); path.moveTo(x(lft), y(bt - 0.9f))
                for (k in 0 until n) { path.lineTo(x(lft + k * st + st / 2), y(bt)); path.lineTo(x(lft + (k + 1) * st), y(bt - 0.9f)) }
                c.drawPath(path, p)
                p.strokeWidth = 0.7f * u
                for (k in 0..n) { val xx = lft + k * st; line(xx, tp + 0.9f, xx, bt - 0.9f) }
                p.strokeWidth = 1.3f * u
                rect(16.8f, 6.2f, 23f, 17.8f, 1.4f)
                for (bx in floatArrayOf(19.1f, 20.7f)) for (k in 0..3) circle(bx, 8.4f + k * 2.3f, 0.55f, true)
                rect(3f, 3.6f, 5.4f, 5.2f, 0.4f, true)
            }
            "bajosexto" -> guitar(16f, 6.2f, 4.2f, 1.8f, "6")
            "bajoquinto" -> guitar(16f, 6.2f, 4.2f, 1.8f, "5")
            "requinto" -> guitar(16.5f, 4.5f, 3.2f, 4.5f, null)
            "guitarra" -> guitar(16f, 5.5f, 3.8f, 2f, null)
            "electrica" -> {
                path.reset()
                path.moveTo(x(7f), y(13f)); path.cubicTo(x(3f), y(16f), x(5f), y(22f), x(11f), y(21.5f))
                path.cubicTo(x(18f), y(22f), x(19f), y(16f), x(15f), y(14f)); path.lineTo(x(16f), y(11f)); path.lineTo(x(13f), y(12.5f)); path.close()
                c.drawPath(path, p)
                line(13f, 13f, 18f, 2.5f); rect(16.8f, 1.5f, 20f, 3.5f, 0.6f, true)
                line(8f, 17f, 13f, 17f)
            }
            "bajo" -> {
                path.reset()
                path.moveTo(x(6f), y(14f)); path.cubicTo(x(2f), y(18f), x(5f), y(23f), x(10.5f), y(22f))
                path.cubicTo(x(16f), y(21.5f), x(17f), y(16.5f), x(13.5f), y(14.5f)); path.close()
                c.drawPath(path, p)
                line(11f, 15f, 19f, 1.5f); rect(17.5f, 0.8f, 21f, 2.6f, 0.6f, true)
                line(7f, 18f, 12f, 18f); line(7.5f, 19.8f, 11.5f, 19.8f)
            }
            "violin", "contrabajo" -> {
                val big = key == "contrabajo"
                val top = if (big) 5f else 7f
                circle(12f, 17f, if (big) 5f else 4f); circle(12f, top + 3f, if (big) 3.8f else 3f)
                line(12f, top, 12f, 1.5f); circle(12f, 1.8f, 1f, true)
                line(10.8f, 13.5f, 13.2f, 13.5f)
                if (!big) line(4f, 22f, 21f, 6f)
            }
            "tuba" -> {
                circle(9f, 13f, 6.5f)
                path.reset(); path.moveTo(x(13f), y(8f)); path.lineTo(x(15f), y(3f)); path.lineTo(x(21.5f), y(3f)); path.lineTo(x(19f), y(9f))
                c.drawPath(path, p)
                line(9f, 19.5f, 9f, 22f); rect(6.5f, 10f, 11.5f, 12f, 0.5f, true)
                line(7f, 8f, 7f, 10f); line(9f, 8f, 9f, 10f); line(11f, 8f, 11f, 10f)
            }
            "trompeta" -> {
                line(2f, 11f, 15f, 11f); line(2f, 14f, 15f, 14f)
                path.reset(); path.moveTo(x(15f), y(11f)); path.lineTo(x(21.5f), y(7.5f)); path.lineTo(x(21.5f), y(17.5f)); path.lineTo(x(15f), y(14f)); c.drawPath(path, p)
                for (k in 0..2) { val xk = 7f + k * 2.5f; line(xk, 7f, xk, 11f); circle(xk, 6.3f, 0.9f, true) }
                circle(2f, 12.5f, 1.2f, true)
            }
            "trombon" -> {
                rect(2f, 9f, 15f, 15f, 3f)
                line(15f, 10.5f, 18f, 10.5f)
                path.reset(); path.moveTo(x(18f), y(10.5f)); path.lineTo(x(22f), y(7f)); path.lineTo(x(22f), y(14f)); path.close(); c.drawPath(path, p)
                line(6f, 15f, 6f, 20f)
            }
            "clarinete" -> {
                line(12f, 2f, 12f, 17f); line(13.6f, 2f, 13.6f, 17f)
                path.reset(); path.moveTo(x(12f), y(17f)); path.lineTo(x(9.5f), y(22f)); path.lineTo(x(16f), y(22f)); path.lineTo(x(13.6f), y(17f)); c.drawPath(path, p)
                for (k in 0..4) circle(10.6f, 5f + k * 2.4f, 0.7f, true)
            }
            "sax" -> {
                path.reset(); path.moveTo(x(10f), y(2f)); path.lineTo(x(11f), y(5f)); path.lineTo(x(11f), y(16f))
                path.quadTo(x(11f), y(21.5f), x(15f), y(21.5f)); path.quadTo(x(19f), y(21.5f), x(19f), y(16f)); path.lineTo(x(21f), y(12.5f))
                c.drawPath(path, p)
                line(17f, 15f, 21f, 12f)
                for (k in 0..3) circle(9f, 7.5f + k * 2.3f, 0.8f, true)
            }
            "flauta" -> {
                rect(1.5f, 10.5f, 22.5f, 13.5f, 1.5f)
                for (k in 0..5) circle(8f + k * 2.3f, 12f, 0.6f, true)
                rect(3.5f, 9.5f, 5.5f, 10.5f, 0.3f, true)
            }
            "piano", "teclado" -> {
                val t = if (key == "piano") 5f else 8f
                rect(2f, t, 22f, 19f, 1.2f)
                for (k in 1..6) { val xk = 2f + k * 20f / 7f; line(xk, t, xk, 19f) }
                for (k in listOf(1, 2, 4, 5, 6)) { val xk = 2f + k * 20f / 7f; rect(xk - 0.9f, t, xk + 0.9f, t + (19f - t) * 0.58f, 0.2f, true) }
                if (key == "piano") line(2f, 5f, 22f, 5f)
            }
            "congas" -> {
                path.reset(); path.moveTo(x(3.5f), y(4f)); path.quadTo(x(2f), y(13f), x(4.5f), y(21f)); path.lineTo(x(9.5f), y(21f)); path.quadTo(x(12f), y(13f), x(10.5f), y(4f)); path.close(); c.drawPath(path, p)
                path.reset(); path.moveTo(x(13.5f), y(6f)); path.quadTo(x(12f), y(14f), x(14.5f), y(21f)); path.lineTo(x(19.5f), y(21f)); path.quadTo(x(22f), y(14f), x(20.5f), y(6f)); path.close(); c.drawPath(path, p)
                oval(3.5f, 3f, 10.5f, 5f); oval(13.5f, 5f, 20.5f, 7f)
            }
            "timbales" -> {
                oval(2f, 7f, 11f, 9.5f); line(2f, 8.2f, 2f, 13f); line(11f, 8.2f, 11f, 13f); oval(2f, 11.7f, 11f, 14.2f)
                oval(13f, 8.5f, 22f, 11f); line(13f, 9.7f, 13f, 14.5f); line(22f, 9.7f, 22f, 14.5f); oval(13f, 13.2f, 22f, 15.7f)
                line(12f, 14f, 12f, 21.5f); line(8.5f, 21.5f, 15.5f, 21.5f); line(16f, 3f, 20f, 7f)
            }
            "guiro" -> {
                oval(2.5f, 7f, 21.5f, 17f)
                for (k in 0..6) { val xk = 6f + k * 2f; line(xk, 8.5f, xk, 15.5f) }
                line(15f, 3f, 21f, 9f)
            }
            "percusion" -> {
                circle(8f, 8f, 4.5f); line(10.5f, 11.5f, 15f, 21f)
                circle(16f, 8f, 4.5f); line(13.5f, 11.5f, 9f, 21f)
                circle(7f, 7f, 0.8f, true); circle(17f, 7f, 0.8f, true)
            }
            "usb" -> {
                line(12f, 3f, 12f, 21f); circle(12f, 19.5f, 2f, true)
                path.reset(); path.moveTo(x(10f), y(5.5f)); path.lineTo(x(12f), y(2.5f)); path.lineTo(x(14f), y(5.5f)); path.close()
                p.style = Paint.Style.FILL; c.drawPath(path, p); p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(x(12f), y(15f)); path.lineTo(x(6.5f), y(11f)); path.lineTo(x(6.5f), y(8f)); c.drawPath(path, p)
                circle(6.5f, 7f, 1.3f, true)
                path.reset(); path.moveTo(x(12f), y(13f)); path.lineTo(x(17.5f), y(10f)); path.lineTo(x(17.5f), y(7f)); c.drawPath(path, p)
                rect(16.3f, 5f, 18.7f, 7.2f, 0.3f, true)
            }
            "laptop" -> {
                rect(4.5f, 5f, 19.5f, 15f, 1f)
                path.reset(); path.moveTo(x(2f), y(18.5f)); path.lineTo(x(4.5f), y(15f)); path.lineTo(x(19.5f), y(15f)); path.lineTo(x(22f), y(18.5f)); path.close(); c.drawPath(path, p)
            }
            "fx" -> {
                path.reset(); path.moveTo(x(12f), y(2f)); path.lineTo(x(14f), y(10f)); path.lineTo(x(22f), y(12f)); path.lineTo(x(14f), y(14f))
                path.lineTo(x(12f), y(22f)); path.lineTo(x(10f), y(14f)); path.lineTo(x(2f), y(12f)); path.lineTo(x(10f), y(10f)); path.close()
                c.drawPath(path, p)
                circle(19f, 4.5f, 1.2f, true); circle(5f, 19.5f, 0.9f, true)
            }
            "ambiente" -> {
                for (k in 0..2) {
                    val yy = 7f + k * 5f
                    path.reset(); path.moveTo(x(2f), y(yy))
                    path.cubicTo(x(6f), y(yy - 3f), x(9f), y(yy + 3f), x(12f), y(yy))
                    path.cubicTo(x(15f), y(yy - 3f), x(18f), y(yy + 3f), x(22f), y(yy))
                    c.drawPath(path, p)
                }
            }
        }
    }
}

/** Celda con icono y nombre para el selector. */
class IconCell(ctx: Context, val key: String, private val label: String) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.parseColor("#C8CED8") }
    var selectedCell = false
    var bgColor: Int? = null

    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL
        p.color = bgColor ?: if (selectedCell) Color.parseColor("#2E5C3C") else Color.parseColor("#1C2029")
        c.drawRoundRect(2 * d, 2 * d, width - 2 * d, height - 2 * d, 10 * d, 10 * d, p)
        if (label.isEmpty()) {
            if (key.isEmpty()) { t.textSize = 20 * d; c.drawText("+", width / 2f, height / 2f + 7 * d, t); return }
            Icons.draw(c, key, width / 2f, height / 2f, minOf(width.toFloat(), height.toFloat()) * 0.82f, Color.WHITE, p)
            if (selectedCell) { p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = Color.WHITE; c.drawRoundRect(2 * d, 2 * d, width - 2 * d, height - 2 * d, 10 * d, 10 * d, p); p.style = Paint.Style.FILL }
            return
        }
        val s = minOf(width.toFloat(), height - 20 * d) * 0.62f
        Icons.draw(c, key, width / 2f, (height - 16 * d) / 2f + 2 * d, s, Color.WHITE, p)
        t.textSize = 10.5f * d
        c.drawText(label, width / 2f, height - 7 * d, t)
    }
}
