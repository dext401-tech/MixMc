package com.mc.mixmc

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class FbEvent(val time: Long, val mix: Int, val strip: Strip?, val hz: Float, val score: Float, val note: String) {
    var dismissed = false
}

/**
 * Caza-feedback por WiFi.
 * - Vigila el RTA del LR o de un monitor.
 * - "Aprender": guarda como suena la mezcla normal (por mezcla y por canal).
 * - Marca feedback si una frecuencia sube sobre lo aprendido o se queda pegada,
 *   descartando notas musicales (armonicos) y notas que se apagan solas.
 * - Luego cambia la fuente del RTA canal por canal para encontrar al culpable.
 * Todo corre en el hilo principal.
 */
class FeedbackEngine(private val client: XAirClient, private val listener: (FbEvent) -> Unit) {
    enum class St { OFF, WATCH, SCAN, MANUAL, LEARN, LEARNCH }

    var enabled = true
        private set
    var state = St.WATCH
        private set
    var watchMix = 0
        private set
    var thresholdDb = 15f
    var holdMs = 1000f
    var overDb = 6f
    var learnMs = 30_000L
    var rtaOffset = 0
    var rtaAddr = "/-stat/rtasource"
    var status = "Vigilando LR"
        private set
    var learnProgress = 0f
        private set

    val events = ArrayList<FbEvent>()
    val excluded = HashSet<Int>()
    val ignoredHz = ArrayList<Float>()

    private var persist = FloatArray(0)
    private var lastFrame = 0L
    private val cooldown = HashMap<Int, Long>()
    private val hist = ArrayDeque<Pair<Long, FloatArray>>()

    // Lo aprendido
    private val baseMax = HashMap<Int, FloatArray>()
    private val baseMean = HashMap<Int, FloatArray>()
    private val baseTime = HashMap<Int, Long>()
    private val chBase = HashMap<Int, FloatArray>()
    var chBaseTime = 0L
        private set

    // Aprendizaje
    private val learnFrames = ArrayList<FloatArray>()
    private var learnStart = 0L
    private var learnList: List<Strip> = emptyList()
    private var learnIdx = 0
    private var learnChStart = 0L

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

    private fun watchStatus() = if (enabled) "Vigilando ${Mix.mixShort(watchMix)}" else "Caza-feedback apagado"

    fun hasBase(m: Int) = baseMax.containsKey(m)
    fun baseTime(m: Int): Long? = baseTime[m]
    fun hasChannelBase() = chBase.isNotEmpty()

    fun applyConfig() {
        client.wantRta = enabled || state == St.MANUAL || state == St.LEARN || state == St.LEARNCH
        if (state == St.WATCH) setSource(mixSource(watchMix))
        if (client.wantRta) client.requestRtaNow()
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        if (state == St.WATCH || state == St.OFF || state == St.SCAN) {
            state = if (on) St.WATCH else St.OFF
            status = watchStatus()
        }
        persist = FloatArray(0)
        applyConfig()
    }

    fun setWatch(m: Int) {
        watchMix = m
        if (state == St.WATCH) {
            status = watchStatus()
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
        backToWatch()
    }

    private fun backToWatch() {
        state = if (enabled) St.WATCH else St.OFF
        status = watchStatus()
        persist = FloatArray(0)
        applyConfig()
    }

    // ---------------- Aprender ----------------

    fun startLearn(now: Long) {
        if (state == St.MANUAL) manualStrip = null
        state = St.LEARN
        learnFrames.clear()
        learnStart = now
        learnProgress = 0f
        status = "Aprendiendo ${Mix.mixShort(watchMix)}… deja que toquen normal"
        client.wantRta = true
        setSource(mixSource(watchMix))
        client.requestRtaNow()
    }

    fun startLearnChannels(now: Long) {
        if (state == St.MANUAL) manualStrip = null
        learnList = Mix.strips.filter { it.kind != Kind.FXR && it.id !in excluded && it.on }
        if (learnList.isEmpty()) { status = "No hay canales para aprender"; return }
        state = St.LEARNCH
        learnIdx = 0
        client.wantRta = true
        beginLearnCh(now)
    }

    fun cancelLearn() {
        if (state == St.LEARN || state == St.LEARNCH) backToWatch()
    }

    private fun beginLearnCh(now: Long) {
        val s = learnList[learnIdx]
        learnFrames.clear()
        learnChStart = now
        learnProgress = learnIdx.toFloat() / learnList.size
        status = "Aprendiendo ${s.display} (${learnIdx + 1}/${learnList.size})…"
        setSource(stripSource(s))
        client.requestRtaNow()
    }

    private fun percentile(frames: List<FloatArray>, pct: Float): FloatArray {
        val n = frames.first().size
        val out = FloatArray(n)
        val tmp = FloatArray(frames.size)
        for (i in 0 until n) {
            for (k in frames.indices) tmp[k] = frames[k].getOrElse(i) { -90f }
            tmp.sort()
            out[i] = tmp[((tmp.size - 1) * pct).roundToInt()]
        }
        return out
    }

    private fun mean(frames: List<FloatArray>): FloatArray {
        val n = frames.first().size
        val out = FloatArray(n)
        for (f in frames) for (i in 0 until n) out[i] += f.getOrElse(i) { -90f }
        val cnt = frames.size.toFloat()
        for (i in 0 until n) out[i] = out[i] / cnt
        return out
    }

    private fun finishLearn(now: Long) {
        if (learnFrames.size >= 10) {
            baseMax[watchMix] = percentile(learnFrames, 0.95f)
            baseMean[watchMix] = mean(learnFrames)
            baseTime[watchMix] = now
            backToWatch()
            status = "Listo: ${Mix.mixShort(watchMix)} aprendido. ${watchStatus()}"
        } else {
            backToWatch()
            status = "No llegaron datos del RTA para aprender"
        }
    }

    private fun nextLearnCh(now: Long) {
        if (learnFrames.size >= 5) chBase[learnList[learnIdx].id] = percentile(learnFrames, 0.95f)
        learnIdx++
        if (learnIdx >= learnList.size) {
            chBaseTime = now
            backToWatch()
            status = "Listo: ${chBase.size} canales aprendidos. ${watchStatus()}"
        } else beginLearnCh(now)
    }

    fun clearLearned() {
        baseMax.clear(); baseMean.clear(); baseTime.clear(); chBase.clear(); chBaseTime = 0L
    }

    // ---------------- Analisis ----------------

    /** Para probar desde Ajustes que la fuente del RTA corresponde. */
    fun testSource(v: Int) = setSource(v)

    private fun binOf(hz: Float, n: Int): Int = ((n - 1) * (ln(hz / 20f) / ln(1000f))).roundToInt()

    private fun prominence(r: FloatArray, i: Int): Float {
        val lo = max(0, i - 8)
        val hi = min(r.size - 1, i + 8)
        val tmp = ArrayList<Float>()
        for (k in lo..hi) if (abs(k - i) > 2) tmp.add(r[k])
        if (tmp.isEmpty()) return 0f
        tmp.sort()
        return r[i] - tmp[tmp.size / 2]
    }

    private fun peakNear(r: FloatArray, j: Int): Boolean {
        for (k in j - 1..j + 1) {
            if (k <= 0 || k >= r.size - 1) continue
            if (r[k] >= r[k - 1] && r[k] >= r[k + 1] && r[k] > -75f && prominence(r, k) > 6f) return true
        }
        return false
    }

    /** Una nota musical trae armonicos; el feedback casi siempre es una frecuencia pura. */
    private fun looksMusical(r: FloatArray, i: Int): Boolean {
        val hz = Conv.binHz(i, r.size)
        for (m in floatArrayOf(2f, 3f, 0.5f, 1f / 3f)) {
            val f = hz * m
            if (f < 40f || f > 16000f) continue
            if (peakNear(r, binOf(f, r.size))) return true
        }
        return false
    }

    private fun frameAgo(ms: Float, now: Long): FloatArray? {
        var best: FloatArray? = null
        for ((t, f) in hist) { if (now - t >= ms) best = f else break }
        return best
    }

    /** Las notas se apagan solas; el feedback crece o se mantiene. */
    private fun decaying(r: FloatArray, i: Int, now: Long): Boolean {
        val old = frameAgo(holdMs * 0.8f, now) ?: return false
        if (old.size != r.size) return false
        return r[i] < old[i] - 3f
    }

    /** Frecuencia pegada: casi no se mueve durante ~3 s (la musica siempre varia). */
    private fun stuck(i: Int, now: Long): Boolean {
        var n = 0; var s = 0f; var s2 = 0f; var first = 0L
        for ((t, f) in hist) {
            if (now - t > 3000) continue
            if (first == 0L) first = t
            if (i >= f.size) return false
            n++; s += f[i]; s2 += f[i] * f[i]
        }
        if (n < 12 || now - first < 2500) return false
        val m = s / n
        val sd = sqrt(max(0f, s2 / n - m * m))
        return sd < 1.2f
    }

    private fun ignored(hz: Float) = ignoredHz.any { abs(ln(it / hz)) < 0.1f }

    private fun detect(r: FloatArray, dt: Long, now: Long): Int {
        if (persist.size != r.size) persist = FloatArray(r.size)
        val base = baseMax[watchMix]?.takeIf { it.size == r.size }
        val avg = baseMean[watchMix]?.takeIf { it.size == r.size }
        var bestBin = -1
        var bestScore = 0f
        for (i in 1 until r.size - 1) {
            val hz = Conv.binHz(i, r.size)
            if (hz < 80f || hz > 12000f || ignored(hz)) { persist[i] = 0f; continue }
            val isPeak = r[i] >= r[i - 1] && r[i] >= r[i + 1] && r[i] > -70f
            val prom = if (isPeak) prominence(r, i) else 0f
            val hit = if (base != null) isPeak && r[i] > base[i] + overDb && prom >= thresholdDb * 0.5f
            else prom >= thresholdDb
            if (hit) persist[i] += dt.toFloat() else persist[i] = max(0f, persist[i] - dt * 2f)
            val cool = (cooldown[i] ?: 0L) < now
            if (!cool) continue
            if (persist[i] >= holdMs && !looksMusical(r, i) && !decaying(r, i, now)) {
                val sc = if (base != null) r[i] - base[i] else prom
                if (sc > bestScore) { bestScore = sc; bestBin = i }
            } else if (avg != null && isPeak && prom >= thresholdDb * 0.4f && r[i] > avg[i] + 3f &&
                !looksMusical(r, i) && stuck(i, now)) {
                val sc = r[i] - avg[i]
                if (sc > bestScore) { bestScore = sc; bestBin = i }
            }
        }
        return bestBin
    }

    fun onRta(r: FloatArray, now: Long) {
        if (r.size < 8) return
        val dt = if (lastFrame == 0L) 50L else (now - lastFrame).coerceIn(10L, 300L)
        lastFrame = now
        hist.addLast(now to r.copyOf())
        while (hist.isNotEmpty() && now - hist.first().first > 4000) hist.removeFirst()
        when (state) {
            St.WATCH -> if (enabled) {
                val b = detect(r, dt, now)
                if (b >= 0) startScan(b, Conv.binHz(b, r.size), now)
            }
            St.SCAN -> scanFrame(r, now)
            St.MANUAL -> manualFrame(r, dt, now)
            St.LEARN -> {
                learnFrames.add(r.copyOf())
                learnProgress = ((now - learnStart).toFloat() / learnMs).coerceIn(0f, 1f)
                if (now - learnStart >= learnMs) finishLearn(now)
            }
            St.LEARNCH -> {
                val el = now - learnChStart
                if (el >= 350) learnFrames.add(r.copyOf())
                if (el >= 3000) nextLearnCh(now)
            }
            St.OFF -> {}
        }
    }

    /** Se llama cada ~100 ms por si dejan de llegar cuadros del RTA. */
    fun tick(now: Long) {
        when (state) {
            St.SCAN -> if (now - scanStart > 1000) nextCandidate(now)
            St.LEARN -> if (now - learnStart > learnMs + 3000) finishLearn(now)
            St.LEARNCH -> if (now - learnChStart > 4500) nextLearnCh(now)
            else -> {}
        }
    }

    private fun startScan(bin: Int, hz: Float, now: Long) {
        scanBin = bin
        scanHz = hz
        persist = FloatArray(0)
        for (k in bin - 1..bin + 1) cooldown[k] = now + 6000
        val wm = watchMix
        candidates = Mix.strips.filter { s ->
            s.kind != Kind.FXR && s.id !in excluded && s.on && s.meter > -45f &&
                (if (wm == 0) s.fader > 0.05f else s.sends[wm - 1] > 0.05f)
        }.sortedByDescending { it.meter }.take(8)
        if (candidates.isEmpty()) {
            report(FbEvent(now, wm, null, hz, 0f, "Sin canales vigilados con señal"))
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
        val cb = chBase[s.id]?.takeIf { it.size == r.size }
        var sc = -99f
        for (k in bin - 1..bin + 1) {
            if (k <= 0 || k >= r.size - 1 || r[k] < -85f) continue
            sc = max(sc, if (cb != null) r[k] - cb[k] else prominence(r, k))
        }
        scanScore[s.id] = max(scanScore[s.id] ?: -99f, sc)
        if (el >= 480) nextCandidate(now)
    }

    private fun nextCandidate(now: Long) {
        scanIdx++
        if (scanIdx >= candidates.size) finishScan(now) else beginCandidate(now)
    }

    private fun finishScan(now: Long) {
        state = St.WATCH
        status = watchStatus()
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

    /** "No es feedback": ignora esa frecuencia el resto del evento. */
    fun dismiss(e: FbEvent) {
        e.dismissed = true
        if (!ignored(e.hz)) ignoredHz.add(e.hz)
        e.strip?.let { if (abs(ln(it.fbHz.coerceAtLeast(1f) / e.hz)) < 0.1f) it.fbUntil = 0L }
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
