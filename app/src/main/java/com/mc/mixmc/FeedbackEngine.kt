package com.mc.mixmc

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

class FbEvent(val time: Long, val mix: Int, val strip: Strip?, val hz: Float, val score: Float, val note: String)

/**
 * Caza-feedback por WiFi.
 * 1) Vigila el RTA del LR o de un monitor.
 * 2) Si una frecuencia sobresale y se sostiene, cambia la fuente del RTA canal por canal
 *    (solo los que tienen senal y mandan a esa mezcla) y mide cual tiene mas esa frecuencia.
 * Todo corre en el hilo principal.
 */
class FeedbackEngine(private val client: XAirClient, private val listener: (FbEvent) -> Unit) {
    enum class St { OFF, WATCH, SCAN, MANUAL }

    var enabled = true
        private set
    var state = St.WATCH
        private set
    var watchMix = 0
        private set
    var thresholdDb = 15f
    var holdMs = 1000f
    var rtaOffset = 0
    var rtaAddr = "/-stat/rtasource"
    var status = "Vigilando LR"
        private set

    val events = ArrayList<FbEvent>()

    private var persist = FloatArray(0)
    private var lastFrame = 0L
    private val cooldown = HashMap<Int, Long>()

    // Escaneo
    private var scanBin = -1
    private var scanHz = 0f
    private var candidates: List<Strip> = emptyList()
    private var scanIdx = 0
    private var scanStart = 0L
    private val scanScore = HashMap<Int, Float>()

    // Manual (RTA por canal / ring-out)
    var manualStrip: Strip? = null
        private set
    var peakHold = FloatArray(0)
        private set
    val manualRings = ArrayList<Float>()

    fun mixSource(m: Int): Int = if (m == 0) rtaOffset + 36 else rtaOffset + 25 + m
    fun stripSource(s: Strip): Int = rtaOffset + s.rtaIdx

    private fun setSource(v: Int) {
        client.send(rtaAddr, v)
    }

    fun applyConfig() {
        client.wantRta = enabled || state == St.MANUAL
        if (state == St.WATCH) setSource(mixSource(watchMix))
        if (client.wantRta) client.requestRtaNow()
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        if (state != St.MANUAL) {
            state = if (on) St.WATCH else St.OFF
            status = if (on) "Vigilando ${Mix.mixShort(watchMix)}" else "Caza-feedback apagado"
        }
        persist = FloatArray(0)
        applyConfig()
    }

    fun setWatch(m: Int) {
        watchMix = m
        if (state == St.WATCH) {
            status = "Vigilando ${Mix.mixShort(m)}"
            setSource(mixSource(m))
        }
        persist = FloatArray(0)
    }

    fun startManual(s: Strip) {
        state = St.MANUAL
        manualStrip = s
        manualRings.clear()
        peakHold = FloatArray(0)
        persist = FloatArray(0)
        status = "RTA en ${s.display}"
        client.wantRta = true
        setSource(stripSource(s))
        client.requestRtaNow()
    }

    fun stopManual() {
        if (state != St.MANUAL) return
        manualStrip = null
        state = if (enabled) St.WATCH else St.OFF
        status = if (enabled) "Vigilando ${Mix.mixShort(watchMix)}" else "Caza-feedback apagado"
        persist = FloatArray(0)
        applyConfig()
    }

    /** Para probar desde Ajustes que la fuente del RTA corresponde. */
    fun testSource(v: Int) = setSource(v)

    private fun prominence(r: FloatArray, i: Int): Float {
        val lo = max(0, i - 8)
        val hi = min(r.size - 1, i + 8)
        val tmp = ArrayList<Float>()
        for (k in lo..hi) if (abs(k - i) > 2) tmp.add(r[k])
        if (tmp.isEmpty()) return 0f
        tmp.sort()
        return r[i] - tmp[tmp.size / 2]
    }

    private fun peakScore(r: FloatArray, bin: Int): Float {
        var best = -99f
        for (k in bin - 1..bin + 1) {
            if (k <= 0 || k >= r.size - 1) continue
            if (r[k] < -85f) continue
            best = max(best, prominence(r, k))
        }
        return best
    }

    /** Busca picos sostenidos. Devuelve el bin mas fuerte que ya cumplio el tiempo, o -1. */
    private fun detect(r: FloatArray, dt: Long, now: Long): Int {
        if (persist.size != r.size) persist = FloatArray(r.size)
        var bestBin = -1
        var bestP = 0f
        for (i in 1 until r.size - 1) {
            val hz = Conv.binHz(i, r.size)
            if (hz < 80f || hz > 12000f) { persist[i] = 0f; continue }
            val isPeak = r[i] >= r[i - 1] && r[i] >= r[i + 1] && r[i] > -70f
            val p = if (isPeak) prominence(r, i) else 0f
            if (p >= thresholdDb) persist[i] += dt.toFloat()
            else persist[i] = max(0f, persist[i] - dt * 2f)
            if (persist[i] >= holdMs && p > bestP && (cooldown[i] ?: 0L) < now) {
                bestP = p; bestBin = i
            }
        }
        return bestBin
    }

    fun onRta(r: FloatArray, now: Long) {
        if (r.size < 8) return
        val dt = if (lastFrame == 0L) 50L else (now - lastFrame).coerceIn(10L, 300L)
        lastFrame = now
        when (state) {
            St.WATCH -> if (enabled) {
                val b = detect(r, dt, now)
                if (b >= 0) startScan(b, Conv.binHz(b, r.size), now)
            }
            St.SCAN -> scanFrame(r, now)
            St.MANUAL -> manualFrame(r, dt, now)
            St.OFF -> {}
        }
    }

    /** Se llama cada ~100 ms por si dejan de llegar cuadros del RTA. */
    fun tick(now: Long) {
        if (state == St.SCAN && now - scanStart > 1000) nextCandidate(now)
    }

    private fun startScan(bin: Int, hz: Float, now: Long) {
        scanBin = bin
        scanHz = hz
        persist = FloatArray(0)
        cooldown[bin] = now + 6000
        cooldown[bin - 1] = now + 6000
        cooldown[bin + 1] = now + 6000
        val wm = watchMix
        candidates = Mix.strips.filter { s ->
            s.kind != Kind.FXR && s.on && s.meter > -45f &&
                (if (wm == 0) s.fader > 0.05f else s.sends[wm - 1] > 0.05f)
        }.sortedByDescending { it.meter }.take(8)
        if (candidates.isEmpty()) {
            report(FbEvent(now, wm, null, hz, 0f, "Sin canales con señal para revisar"))
            return
        }
        state = St.SCAN
        scanIdx = 0
        scanScore.clear()
        beginCandidate(now)
    }

    private fun beginCandidate(now: Long) {
        val s = candidates[scanIdx]
        status = "Revisando ${s.display} (${Conv.freqText(scanHz)})…"
        scanStart = now
        setSource(stripSource(s))
        client.requestRtaNow()
    }

    private fun scanFrame(r: FloatArray, now: Long) {
        val el = now - scanStart
        if (el < 180) return
        val s = candidates.getOrNull(scanIdx)
        if (s == null) { finishScan(now); return }
        val bin = scanBin.coerceIn(1, r.size - 2)
        val sc = peakScore(r, bin)
        scanScore[s.id] = max(scanScore[s.id] ?: -99f, sc)
        if (el >= 480) nextCandidate(now)
    }

    private fun nextCandidate(now: Long) {
        scanIdx++
        if (scanIdx >= candidates.size) finishScan(now) else beginCandidate(now)
    }

    private fun finishScan(now: Long) {
        state = St.WATCH
        status = "Vigilando ${Mix.mixShort(watchMix)}"
        setSource(mixSource(watchMix))
        val best = candidates.maxByOrNull { scanScore[it.id] ?: -99f }
        val score = best?.let { scanScore[it.id] } ?: -99f
        if (best != null && score >= 6f) {
            best.fbHz = scanHz
            best.fbUntil = now + 12_000
            best.fbMix = watchMix
            report(FbEvent(now, watchMix, best, scanHz, score, "Culpable probable"))
        } else {
            report(FbEvent(now, watchMix, null, scanHz, score,
                if (best != null) "Sin culpable claro (más probable: ${best.display})" else "Sin culpable claro"))
        }
    }

    private fun manualFrame(r: FloatArray, dt: Long, now: Long) {
        if (peakHold.size != r.size) peakHold = r.copyOf()
        for (i in r.indices) peakHold[i] = max(r[i], peakHold[i] - dt * 0.012f)
        val b = detect(r, dt, now)
        if (b >= 0) {
            val hz = Conv.binHz(b, r.size)
            cooldown[b] = now + 4000
            val dup = manualRings.any { abs(ln(it / hz)) < 0.12f }
            if (!dup) {
                manualRings.add(hz)
                if (manualRings.size > 8) manualRings.removeAt(0)
            }
        }
    }

    private fun report(e: FbEvent) {
        events.add(0, e)
        if (events.size > 100) events.removeAt(events.size - 1)
        listener(e)
    }

    fun clearHistory() {
        events.clear()
    }
}
