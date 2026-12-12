package com.mc.mixmc

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

enum class Kind { CH, AUX, FXR, BUS, MAIN, FXS }

class Band(var type: Int = 2, var f: Float = 0.5f, var g: Float = 0.5f, var q: Float = 0.5f)

/** Valores de inicio repartidos (graves, medios, agudos) mientras no se lee la consola. */
private val DEF4 = floatArrayOf(125f, 500f, 2000f, 8000f)
private val DEF6 = floatArrayOf(80f, 250f, 630f, 1600f, 4000f, 10000f)

class Strip(val kind: Kind, val num: Int, val id: Int) {
    var name = ""
    var color = 0
    var fader = 0f
    var on = true
    var solo = false
    val sends = FloatArray(10)

    var gain = 0f
    var phantom = false
    var eqOn = true
    val bands = if (kind == Kind.BUS || kind == Kind.MAIN) Array(6) { Band(f = Conv.eqFreqF(DEF6[it]), q = Conv.eqQF(2f)) }
                else Array(4) { Band(f = Conv.eqFreqF(DEF4[it]), q = Conv.eqQF(2f)) }
    val isMaster get() = kind == Kind.BUS || kind == Kind.MAIN || kind == Kind.FXS
    var dynOn = false
    var dynThr = 1f
    var dynRatio = 3
    var gateOn = false
    var gateThr = 0f
    var gateRange = 1f
    var invert = false
    var hpOn = false
    var hpf = 0f

    // En vivo
    var meter = -90f
    var peakHold = -90f
    var peakTime = 0L
    var gateGr = 0f
    var dynGr = 0f
    var grTime = 0L
    var clipUntil = 0L
    var warnUntil = 0L
    var icon = ""
    var appColor = -1
    var fbHz = 0f
    var fbUntil = 0L
    var fbMix = 0

    // Salud
    var clips = 0
    var wasClip = false
    var maxPeak = -90f
    var activeMs = 0L
    var hotMs = 0L
    var gateObsMs = 0L
    var gateClosedMs = 0L

    val base: String
        get() = when (kind) {
            Kind.CH -> String.format("/ch/%02d", num)
            Kind.AUX -> "/rtn/aux"
            Kind.FXR -> "/rtn/$num"
            Kind.BUS -> "/bus/$num"
            Kind.MAIN -> "/lr"
            Kind.FXS -> "/fxsend/$num"
        }

    val shortLabel: String
        get() = when (kind) {
            Kind.CH -> "CH $num"
            Kind.AUX -> "AUX"
            Kind.FXR -> "FX RET $num"
            Kind.BUS -> "MON $num"
            Kind.MAIN -> "LR"
            Kind.FXS -> "FX $num"
        }

    val display: String
        get() = if (name.isNotBlank()) name else when (kind) {
            Kind.CH -> "CH $num"
            Kind.AUX -> "Aux"
            Kind.FXR -> "FX RET $num"
            Kind.BUS -> "MON $num"
            Kind.MAIN -> "LR"
            Kind.FXS -> "FX $num"
        }

    val soloIdx: Int
        get() = when (kind) {
            Kind.CH -> num
            Kind.AUX -> 17
            Kind.FXR -> 17 + num
            Kind.FXS -> 21 + num
            Kind.BUS -> 25 + num
            Kind.MAIN -> 32
        }

    /** Posicion de la fuente en la lista del RTA / medidores (CH1 = 0). */
    val rtaIdx: Int
        get() = when (kind) {
            Kind.CH -> num - 1
            Kind.AUX -> 16
            Kind.FXR -> 18 + (num - 1) * 2
            Kind.FXS -> 32 + (num - 1)
            Kind.BUS -> 26 + (num - 1)
            Kind.MAIN -> 36
        }

    fun sendCount() = if (kind == Kind.FXR) 6 else 10

    fun resetPeak() { peakHold = -90f; peakTime = System.currentTimeMillis() }

    fun resetHealth() {
        clips = 0; maxPeak = -90f; activeMs = 0; hotMs = 0; gateObsMs = 0; gateClosedMs = 0
    }

    fun healthNotes(): List<String> {
        val out = ArrayList<String>()
        if (clips > 0) out.add("Saturó $clips ${if (clips == 1) "vez" else "veces"}")
        if (activeMs > 30_000 && maxPeak < -30f) out.add("Ganancia baja (pico ${maxPeak.toInt()} dB)")
        if (activeMs > 15_000 && hotMs > activeMs / 5) out.add("Ganancia alta: ${hotMs * 100 / activeMs}% del tiempo arriba de -6 dB")
        if (gateOn && gateObsMs > 60_000 && gateClosedMs == 0L) out.add("Gate siempre abierto (threshold muy bajo)")
        return out
    }
}

object Mix {
    const val CLIP_DB = -0.2f
    const val WARN_DB = -6f

    val strips: List<Strip> = ArrayList<Strip>().also { l ->
        for (i in 1..16) l.add(Strip(Kind.CH, i, l.size))
        l.add(Strip(Kind.AUX, 0, l.size))
        for (i in 1..4) l.add(Strip(Kind.FXR, i, l.size))
    }

    /** 0 = LR, 1..6 = MON 1..6, 7..10 = FX 1..4 */
    var mode = 0
    /** Modo GAIN: los faders de canal controlan la ganancia del previo. */
    var gainMode = false
    var zoneLo = -18f
    var zoneHi = -12f
    /** Peak hold: milisegundos antes de resetear (0 = infinito). */
    var peakHoldMs = 7000L
    val muteGrp = BooleanArray(4)
    var muteLock = false
    var fineMode = false

    /** Paleta de colores para pintar canales completos (estilo Pro Tools). */
    val PALETTE = intArrayOf(
        0xFFE53935.toInt(), 0xFFFF7A1A.toInt(), 0xFFFFC928.toInt(), 0xFFB5E61D.toInt(),
        0xFF33C25A.toInt(), 0xFF19B5A5.toInt(), 0xFF27C6E8.toInt(), 0xFF3F7BFF.toInt(),
        0xFF6A4CFF.toInt(), 0xFFA64DFF.toInt(), 0xFFE83FD8.toInt(), 0xFFFF6FA5.toInt(),
        0xFF9C6B3F.toInt(), 0xFF8C94A3.toInt(), 0xFFEDEFF2.toInt(), 0xFF3A3F4B.toInt()
    )
    /** Color mas parecido de la XR18 (0-15) para cada color de la paleta. */
    val PALETTE_XR = intArrayOf(1, 3, 3, 2, 2, 6, 6, 4, 4, 5, 5, 5, 3, 7, 7, 0)
    private val XR_COLORS = intArrayOf(
        0xFF5A6070.toInt(), 0xFFFF4D4D.toInt(), 0xFF3DDC84.toInt(), 0xFFFFD23F.toInt(),
        0xFF4F8BFF.toInt(), 0xFFE056FD.toInt(), 0xFF3FD6E0.toInt(), 0xFFF2F2F2.toInt()
    )

    fun stripColor(s: Strip): Int =
        if (s.appColor in PALETTE.indices) PALETTE[s.appColor]
        else if (s.kind == Kind.FXR && s.color % 8 == 0) 0xFFF07828.toInt()
        else XR_COLORS[(s.color % 16) % 8]

    /** Color (para pantalla) de cada uno de los 16 colores de la XR18; 8-15 son los invertidos. */
    fun xrColor(i: Int): Int = XR_COLORS[(i % 16) % 8]
    val XR_NAMES = arrayOf("Sin color", "Rojo", "Verde", "Amarillo", "Azul", "Magenta", "Cian", "Blanco")
    /** Canales cuyo color de la app se quito porque alguien cambio el color en la consola. */
    val colorCleared = ArrayList<Int>()
    private var prevVal: Any? = null

    /** Icono por defecto: los retornos de efecto traen su FX RET. */
    fun defaultIcon(s: Strip) = if (s.kind == Kind.FXR) "fxret${s.num}" else ""

    var lrFader = 0f
    var lrOn = true
    var lrMeter = -90f
    val busFader = FloatArray(6)
    val busOn = BooleanArray(6) { true }
    val busName = Array(6) { "" }
    val busMeter = FloatArray(6) { -90f }
    val busTap = IntArray(6) { 3 }
    val busBands = Array(6) { Array(6) { Band(f = Conv.eqFreqF(DEF6[it]), q = Conv.eqQF(2f)) } }
    val fxFader = FloatArray(4)
    val fxOn = BooleanArray(4) { true }
    val fxName = Array(4) { "" }
    val fxMeter = FloatArray(4) { -90f }

    var rta = FloatArray(0)

    /** Todos los parametros recibidos (para respaldo). */
    val cache = LinkedHashMap<String, Any>()
    // Rack de efectos: tipo cargado en cada FX 1-4 y sus parametros (normalizado, o indice si es lista)
    /** Canales master con vista propia: LR (0), MON 1-6 (1-6), FX 1-4 (7-10). Mismo indice que Mix.mode. */
    val masters: List<Strip> = listOf(Strip(Kind.MAIN, 0, 200)) + (1..6).map { Strip(Kind.BUS, it, 200 + it) } + (1..4).map { Strip(Kind.FXS, it, 206 + it) }
    fun masterStrip(mode: Int): Strip = masters[mode.coerceIn(0, 10)]
    val fxType = IntArray(4) { -1 }
    /** Tamano de los iconos de canal: 0.8 chico, 1 normal, 1.5 grande, 2 extra grande. */
    var iconScale = 1f
    /** Que tan lento va el fader en modo Fino (2, 4 u 8 veces). */
    var fineFactor = 4f
    /** Tinte del color del canal al abrirlo: 0.11 tenue, 0.2 medio, 0 apagado. */
    var ovTint = 0.11f
    val fxPar = Array(4) { FloatArray(64) }
    val fxL = FloatArray(4) { -90f }
    val fxR = FloatArray(4) { -90f }

    fun mixShort(m: Int): String = when {
        m == 0 -> "LR"
        m <= 6 -> "MON $m"
        else -> "FX ${m - 6}"
    }

    fun mixLabel(m: Int = mode): String = when {
        m == 0 -> "LR"
        m <= 6 -> if (busName[m - 1].isNotBlank()) "MON $m · ${busName[m - 1]}" else "MON $m"
        else -> if (fxName[m - 7].isNotBlank()) "FX ${m - 6} · ${fxName[m - 7]}" else "FX ${m - 6}"
    }

    fun stripValue(s: Strip): Float =
        if (s.isMaster) s.fader
        else if (gainMode) (if (s.kind == Kind.CH) s.gain else 0f)
        else if (mode == 0) s.fader else if (mode - 1 < s.sendCount()) s.sends[mode - 1] else 0f

    fun stripAddr(s: Strip): String? =
        if (s.isMaster) "${s.base}/mix/fader"
        else if (gainMode) (if (s.kind == Kind.CH) String.format("/headamp/%02d/gain", s.num) else null)
        else if (mode == 0) "${s.base}/mix/fader"
        else if (mode - 1 < s.sendCount()) String.format("%s/mix/%02d/level", s.base, mode)
        else null

    fun setStripValue(s: Strip, v: Float) {
        if (s.isMaster) { s.fader = v; return }
        if (gainMode) { if (s.kind == Kind.CH) s.gain = v; return }
        if (mode == 0) s.fader = v else if (mode - 1 < s.sendCount()) s.sends[mode - 1] = v
    }

    fun masterValue(): Float = when {
        mode == 0 -> lrFader
        mode <= 6 -> busFader[mode - 1]
        else -> fxFader[mode - 7]
    }

    fun setMasterValue(v: Float) {
        when {
            mode == 0 -> lrFader = v
            mode <= 6 -> busFader[mode - 1] = v
            else -> fxFader[mode - 7] = v
        }
    }

    fun masterAddr(): String = when {
        mode == 0 -> "/lr/mix/fader"
        mode <= 6 -> "/bus/$mode/mix/fader"
        else -> "/fxsend/${mode - 6}/mix/fader"
    }

    fun masterOn(): Boolean = when {
        mode == 0 -> lrOn
        mode <= 6 -> busOn[mode - 1]
        else -> fxOn[mode - 7]
    }

    fun setMasterOn(v: Boolean) {
        when {
            mode == 0 -> lrOn = v
            mode <= 6 -> busOn[mode - 1] = v
            else -> fxOn[mode - 7] = v
        }
    }

    fun masterOnAddr(): String = when {
        mode == 0 -> "/lr/mix/on"
        mode <= 6 -> "/bus/$mode/mix/on"
        else -> "/fxsend/${mode - 6}/mix/on"
    }

    fun masterMeter(): Float = when {
        mode == 0 -> lrMeter
        mode <= 6 -> busMeter[mode - 1]
        else -> fxMeter[mode - 7]
    }

    private fun shorts(blob: ByteArray): ShortArray {
        if (blob.size < 6) return ShortArray(0)
        val n = (blob.size - 4) / 2
        val bb = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray(n) { bb.getShort(4 + it * 2) }
    }

    private fun db(v: Short) = v.toInt() / 256f
    private fun db2(a: Short, b: Short) = max(a.toInt(), b.toInt()) / 256f

    /** Devuelve true si el mensaje cambio algo. */
    fun handle(m: OscMessage): Boolean {
        val a = m.address
        if (a == "/meters/1") {
            val blob = m.args.firstOrNull() as? ByteArray ?: return false
            val v = shorts(blob)
            if (v.size < 38) return false
            for (i in 0..15) strips[i].meter = db(v[i])
            strips[16].meter = db2(v[16], v[17])
            for (k in 0..3) {
                strips[17 + k].meter = db2(v[18 + 2 * k], v[19 + 2 * k])
                fxL[k] = db(v[18 + 2 * k]); fxR[k] = db(v[19 + 2 * k])
            }
            for (k in 0..5) busMeter[k] = db(v[26 + k])
            for (k in 0..3) fxMeter[k] = db(v[32 + k])
            lrMeter = db2(v[36], v[37])
            val nowM = System.currentTimeMillis()
            masters[0].meter = lrMeter
            for (k in 0..5) masters[1 + k].meter = busMeter[k]
            for (k in 0..3) masters[7 + k].meter = fxMeter[k]
            for (ms in masters) if (ms.meter >= ms.peakHold || (peakHoldMs > 0 && nowM - ms.peakTime > peakHoldMs)) { ms.peakHold = ms.meter; ms.peakTime = nowM }
            return true
        }
        if (a == "/meters/5") {
            // Reduccion de ganancia por canal (gate y compresor). Se usa solo si los valores son razonables.
            val blob = m.args.firstOrNull() as? ByteArray ?: return false
            val v = shorts(blob)
            if (v.size < 32) return false
            val now = System.currentTimeMillis()
            for (i in 0..15) {
                val gg = kotlin.math.abs(v[i].toInt() / 256f)
                val dg = kotlin.math.abs(v[16 + i].toInt() / 256f)
                if (gg <= 80f && dg <= 60f) {
                    strips[i].gateGr = gg; strips[i].dynGr = dg; strips[i].grTime = now
                }
            }
            return true
        }
        if (a == "/meters/4") {
            val blob = m.args.firstOrNull() as? ByteArray ?: return false
            val v = shorts(blob)
            if (v.isEmpty()) return false
            rta = FloatArray(v.size) { db(v[it]) }
            return true
        }
        if (m.args.isEmpty()) return false
        val v = m.args[0]
        if (v is ByteArray) return false
        prevVal = cache[a]
        if (!a.startsWith("/-") && !a.startsWith("/meters") && a != "/xinfo" && a != "/status") cache[a] = v
        val p = a.split("/")
        if (p.size < 3) return false
        try {
            when (p[1]) {
                "ch", "rtn" -> {
                    val s = when {
                        p[1] == "ch" -> strips[p[2].toInt() - 1]
                        p[2] == "aux" -> strips[16]
                        else -> strips[16 + p[2].toInt()]
                    }
                    if (s.kind == Kind.FXR && s.num !in 1..4) return false
                    applyStrip(s, p.subList(3, p.size), v)
                }
                "headamp" -> {
                    val n = p[2].toInt()
                    if (n in 1..16 && p.size > 3) {
                        if (p[3] == "gain") strips[n - 1].gain = v.toF()
                        if (p[3] == "phantom") strips[n - 1].phantom = v.toI() != 0
                    }
                }
                "lr" -> if (p.size > 3) {
                    applyStrip(masters[0], p.drop(2), v)
                    if (p[2] == "mix") {
                        if (p[3] == "fader") lrFader = v.toF()
                        if (p[3] == "on") lrOn = v.toI() != 0
                    }
                }
                "bus" -> {
                    val n = p[2].toInt()
                    if (n !in 1..6 || p.size < 5) return false
                    applyStrip(masters[n], p.drop(3), v)
                    when (p[3]) {
                        "mix" -> {
                            if (p[4] == "fader") busFader[n - 1] = v.toF()
                            if (p[4] == "on") busOn[n - 1] = v.toI() != 0
                        }
                        "config" -> if (p[4] == "name") busName[n - 1] = v.toString()
                        "eq" -> if (p.size > 5) {
                            val b = p[4].toInt()
                            if (b in 1..6) setBand(busBands[n - 1][b - 1], p[5], v)
                        }
                    }
                }
                "fx" -> {
                    val n = p[2].toInt()
                    if (n !in 1..4 || p.size < 4) return false
                    if (p[3] == "type") fxType[n - 1] = v.toI()
                    if (p[3] == "par" && p.size > 4) {
                        val k = p[4].toInt() - 1
                        if (k in 0..63) fxPar[n - 1][k] = if (v is Int) v.toFloat() else v.toF()
                    }
                }
                "fxsend" -> {
                    val n = p[2].toInt()
                    if (n !in 1..4 || p.size < 5) return false
                    applyStrip(masters[6 + n], p.drop(3), v)
                    if (p[3] == "mix" && p[4] == "fader") fxFader[n - 1] = v.toF()
                    if (p[3] == "mix" && p[4] == "on") fxOn[n - 1] = v.toI() != 0
                    if (p[3] == "config" && p[4] == "name") fxName[n - 1] = v.toString()
                }
                "config" -> if (p[2] == "mute" && p.size > 3) {
                    val n = p[3].toInt()
                    if (n in 1..4) muteGrp[n - 1] = v.toI() != 0
                }
                "-stat" -> if (p[2] == "solosw" && p.size > 3) {
                    val idx = p[3].toInt()
                    strips.firstOrNull { it.soloIdx == idx }?.solo = v.toI() != 0
                }
            }
        } catch (e: Exception) {
            return false
        }
        return true
    }

    private fun setBand(b: Band, field: String, v: Any) {
        when (field) {
            "type" -> b.type = v.toI()
            "f" -> b.f = v.toF()
            "g" -> b.g = v.toF()
            "q" -> b.q = v.toF()
        }
    }

    private fun applyStrip(s: Strip, rest: List<String>, v: Any) {
        if (rest.size < 2) return
        when (rest[0]) {
            "mix" -> when {
                rest[1] == "fader" -> s.fader = v.toF()
                rest[1] == "on" -> s.on = v.toI() != 0
                rest.size >= 3 && rest[2] == "level" -> {
                    val k = rest[1].toInt() - 1
                    if (k in 0..9) s.sends[k] = v.toF()
                }
                rest.size >= 3 && rest[2] == "tap" && s.kind == Kind.CH && s.num == 1 -> {
                    val k = rest[1].toInt() - 1
                    if (k in 0..5) busTap[k] = v.toI()
                }
            }
            "config" -> {
                if (rest[1] == "name") s.name = v.toString()
                if (rest[1] == "color") {
                    val nv = v.toI()
                    val pv = prevVal
                    if (pv != null && pv.toI() != nv && s.appColor >= 0) { s.appColor = -1; colorCleared.add(s.id) }
                    s.color = nv
                }
            }
            "eq" -> {
                if (rest[1] == "on") s.eqOn = v.toI() != 0
                else if (rest.size >= 3) {
                    val b = rest[1].toInt()
                    if (b in 1..s.bands.size) setBand(s.bands[b - 1], rest[2], v)
                }
            }
            "dyn" -> when (rest[1]) {
                "on" -> s.dynOn = v.toI() != 0
                "thr" -> s.dynThr = v.toF()
                "ratio" -> s.dynRatio = v.toI()
            }
            "gate" -> when (rest[1]) {
                "on" -> s.gateOn = v.toI() != 0
                "thr" -> s.gateThr = v.toF()
                "range" -> s.gateRange = v.toF()
            }
            "preamp" -> when (rest[1]) {
                "invert" -> s.invert = v.toI() != 0
                "hpon" -> s.hpOn = v.toI() != 0
                "hpf" -> s.hpf = v.toF()
            }
        }
    }

    /** Alertas de saturacion y estadisticas de salud con cada lectura de medidores. */
    fun updateAlerts(now: Long, dtMs: Long) {
        for (s in strips) {
            val d = s.meter
            if (d >= s.peakHold || (peakHoldMs > 0 && now - s.peakTime > peakHoldMs)) { s.peakHold = d; s.peakTime = now }
            if (d >= CLIP_DB) {
                s.clipUntil = now + 2000
                if (!s.wasClip) { s.clips++; s.wasClip = true }
            } else if (d < CLIP_DB - 3f) {
                s.wasClip = false
            }
            if (d >= WARN_DB) s.warnUntil = now + 1500
            if (d > s.maxPeak) s.maxPeak = d
            if (d > -50f) {
                s.activeMs += dtMs
                if (d > WARN_DB) s.hotMs += dtMs
            }
            if (s.gateOn) {
                s.gateObsMs += dtMs
                if (d < Conv.gateThr(s.gateThr)) s.gateClosedMs += dtMs
            }
        }
    }

    /** Lista de direcciones para pedir todo el estado de la consola. */
    fun syncList(): List<String> {
        val l = ArrayList<String>()
        for (s in strips) {
            val b = s.base
            l.add("$b/mix/fader"); l.add("$b/mix/on"); l.add("$b/config/name"); l.add("$b/config/color")
            for (k in 1..s.sendCount()) l.add(String.format("%s/mix/%02d/level", b, k))
            l.add("$b/eq/on")
            for (band in 1..4) for (f in listOf("type", "f", "g", "q")) l.add("$b/eq/$band/$f")
            if (s.kind == Kind.CH) {
                l.add("$b/dyn/on"); l.add("$b/dyn/thr"); l.add("$b/dyn/ratio")
                l.add("$b/gate/on"); l.add("$b/gate/thr"); l.add("$b/gate/range")
                l.add("$b/preamp/invert"); l.add("$b/preamp/hpon"); l.add("$b/preamp/hpf")
                for (x in listOf("preamp/rtntrim", "preamp/rtnsw", "grp/mute", "grp/dca", "insert/on", "insert/fxslot",
                    "gate/mode", "gate/attack", "gate/hold", "gate/release", "gate/filter/on", "gate/filter/f",
                    "dyn/mode", "dyn/det", "dyn/env", "dyn/knee", "dyn/mgain", "dyn/attack", "dyn/hold", "dyn/release",
                    "dyn/mix", "dyn/auto", "dyn/filter/on", "dyn/filter/f")) l.add("$b/$x")
                l.add(String.format("/headamp/%02d/gain", s.num))
                l.add(String.format("/headamp/%02d/phantom", s.num))
            }
            if (s.kind != Kind.FXR) for (k in 1..10) l.add(String.format("%s/mix/%02d/tap", b, k))
            l.add("$b/mix/pan"); l.add("$b/mix/lr")
            l.add(String.format("/-stat/solosw/%02d", s.soloIdx))
        }
        l.add("/lr/mix/fader"); l.add("/lr/mix/on")
        for (n in 1..4) l.add("/config/mute/$n")
        for (n in 1..6) {
            l.add("/bus/$n/mix/fader"); l.add("/bus/$n/mix/on"); l.add("/bus/$n/config/name")
            for (band in 1..6) for (f in listOf("type", "f", "g", "q")) l.add("/bus/$n/eq/$band/$f")
        }
        for (n in 1..4) l.add("/fx/$n/type")
        for (n in 1..4) {
            l.add("/fxsend/$n/mix/fader"); l.add("/fxsend/$n/mix/on"); l.add("/fxsend/$n/config/name")
        }
        return l
    }
}
