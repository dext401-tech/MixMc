package com.mc.mixmc

import android.content.SharedPreferences

/**
 * Gate semiautomatico: si al menos [minCount] canales "instrumento" pegan a [lowDb] o mas,
 * la banda esta TOCANDO y los canales en AUTO usan su threshold de "tocando".
 * Cuando dejan de tocar por [holdSec] segundos, pasan a su threshold de "hablando".
 */
object AutoGate {
    lateinit var prefs: SharedPreferences
    var send: (String, Any) -> Unit = { _, _ -> }

    var minCount = 3
    var lowDb = -18f
    var holdSec = 4f
    var playing = false; private set
    var hotCount = 0; private set

    private val lastHot = HashMap<Int, Long>()
    private var candSince = 0L
    private var lastPlay = 0L
    private val ramps = HashMap<Int, Ramp>()

    private class Ramp(val from: Float, val to: Float, val start: Long)

    fun load(p: SharedPreferences) {
        prefs = p
        minCount = p.getInt("ag_min", 3)
        lowDb = p.getFloat("ag_low", -18f)
        holdSec = p.getFloat("ag_hold", 4f)
    }

    fun save() = prefs.edit().putInt("ag_min", minCount).putFloat("ag_low", lowDb).putFloat("ag_hold", holdSec).apply()

    fun isAuto(s: Strip) = prefs.getBoolean("ag_on_${s.id}", false)
    fun anyAuto() = Mix.strips.any { it.kind == Kind.CH && isAuto(it) }
    fun playDb(s: Strip) = prefs.getFloat("ag_play_${s.id}", -40f)
    fun talkDb(s: Strip) = prefs.getFloat("ag_talk_${s.id}", -80f)
    fun setPlayDb(s: Strip, v: Float) { prefs.edit().putFloat("ag_play_${s.id}", v).apply(); if (isAuto(s) && playing) apply(s, true) }
    fun setTalkDb(s: Strip, v: Float) { prefs.edit().putFloat("ag_talk_${s.id}", v).apply(); if (isAuto(s) && !playing) apply(s, true) }

    /** Canales que cuentan como instrumento (por defecto todos los que no estan en AUTO). */
    fun isInstrument(s: Strip) = s.kind == Kind.CH && !isAuto(s) && prefs.getBoolean("ag_inst_${s.id}", true)
    fun setInstrument(s: Strip, v: Boolean) = prefs.edit().putBoolean("ag_inst_${s.id}", v).apply()

    fun setAuto(s: Strip, on: Boolean) {
        prefs.edit().putBoolean("ag_on_${s.id}", on).apply()
        if (on) apply(s, false)
    }

    /** Lleva el threshold del canal al valor del estado actual, con una rampa suave. */
    private fun apply(s: Strip, instant: Boolean) {
        val target = if (playing) playDb(s) else talkDb(s)
        val cur = Conv.gateThr(s.gateThr)
        if (instant) { ramps.remove(s.id); setThr(s, target) }
        else ramps[s.id] = Ramp(cur, target, System.currentTimeMillis())
    }

    private fun setThr(s: Strip, db: Float) {
        val f = Conv.gateThrF(db)
        s.gateThr = f
        Mix.cache["${s.base}/gate/thr"] = f
        send("${s.base}/gate/thr", f)
    }

    /** Se llama cada 100 ms. Devuelve true si cambio el estado (tocando/hablando). */
    fun tick(now: Long): Boolean {
        var changed = false
        val autos = Mix.strips.filter { it.kind == Kind.CH && isAuto(it) }
        if (autos.isEmpty()) { hotCount = 0; return false }
        var n = 0
        for (s in Mix.strips) {
            if (!isInstrument(s)) continue
            if (s.meter >= lowDb) lastHot[s.id] = now
            if (now - (lastHot[s.id] ?: 0L) < 600) n++
        }
        hotCount = n
        val cand = n >= minCount
        if (cand) {
            if (candSince == 0L) candSince = now
            if (!playing && now - candSince > 700) { playing = true; changed = true }
            if (playing) lastPlay = now
        } else {
            candSince = 0L
            if (playing && now - lastPlay > (holdSec * 1000).toLong()) { playing = false; changed = true }
        }
        if (changed) for (s in autos) apply(s, false)
        // Rampas de 400 ms para que el gate no brinque
        val it = ramps.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val s = Mix.strips.firstOrNull { st -> st.id == e.key } ?: run { it.remove(); null } ?: continue
            val t = ((now - e.value.start) / 400f).coerceIn(0f, 1f)
            setThr(s, e.value.from + (e.value.to - e.value.from) * t)
            if (t >= 1f) it.remove()
        }
        return changed
    }
}
