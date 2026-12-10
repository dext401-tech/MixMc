package com.mc.mixmc

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln
import kotlin.math.pow

class OscMessage(val address: String, val args: List<Any>)

object Osc {
    private fun pad4(n: Int) = (n + 3) and 3.inv()

    private fun writeString(out: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        out.write(b, 0, b.size)
        val total = pad4(b.size + 1)
        for (i in 0 until total - b.size) out.write(0)
    }

    fun encode(address: String, vararg args: Any): ByteArray {
        val out = ByteArrayOutputStream()
        writeString(out, address)
        val tags = StringBuilder(",")
        for (a in args) {
            tags.append(
                when (a) {
                    is Int -> 'i'
                    is Float -> 'f'
                    is String -> 's'
                    else -> 's'
                }
            )
        }
        writeString(out, tags.toString())
        for (a in args) {
            when (a) {
                is Int -> out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(a).array(), 0, 4)
                is Float -> out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putFloat(a).array(), 0, 4)
                else -> writeString(out, a.toString())
            }
        }
        return out.toByteArray()
    }

    fun decode(data: ByteArray, len: Int): OscMessage? {
        return try {
            var pos = 0
            fun readString(): String {
                var end = pos
                while (end < len && data[end] != 0.toByte()) end++
                val s = String(data, pos, end - pos, Charsets.UTF_8)
                pos = pad4(end + 1)
                return s
            }
            val addr = readString()
            if (!addr.startsWith("/")) return null
            if (pos >= len) return OscMessage(addr, emptyList())
            val tags = readString()
            val args = ArrayList<Any>()
            val bb = ByteBuffer.wrap(data, 0, len).order(ByteOrder.BIG_ENDIAN)
            for (t in tags.drop(1)) {
                when (t) {
                    'i' -> { args.add(bb.getInt(pos)); pos += 4 }
                    'f' -> { args.add(bb.getFloat(pos)); pos += 4 }
                    's' -> args.add(readString())
                    'b' -> {
                        val n = bb.getInt(pos); pos += 4
                        args.add(data.copyOfRange(pos, pos + n)); pos += pad4(n)
                    }
                    else -> return OscMessage(addr, args)
                }
            }
            OscMessage(addr, args)
        } catch (e: Exception) {
            null
        }
    }
}

fun Any.toF(): Float = when (this) {
    is Float -> this
    is Int -> this.toFloat()
    is String -> this.toFloatOrNull() ?: 0f
    else -> 0f
}

fun Any.toI(): Int = when (this) {
    is Int -> this
    is Float -> this.toInt()
    is String -> this.toIntOrNull() ?: 0
    else -> 0
}

/** Conversiones de los valores 0..1 de la X Air a unidades reales. */
object Conv {
    fun faderToDb(f: Float): Float = when {
        f >= 0.5f -> f * 40f - 30f
        f >= 0.25f -> f * 80f - 50f
        f >= 0.0625f -> f * 160f - 70f
        else -> f * 480f - 90f
    }

    fun dbToFader(db: Float): Float = when {
        db >= -10f -> (db + 30f) / 40f
        db >= -30f -> (db + 50f) / 80f
        db >= -60f -> (db + 70f) / 160f
        else -> (db + 90f) / 480f
    }.coerceIn(0f, 1f)

    fun faderText(f: Float): String {
        if (f <= 0.001f) return "-∞"
        val d = faderToDb(f)
        return (if (d > 0.05f) "+" else "") + String.format("%.1f", d)
    }

    fun gainDb(f: Float) = -12f + 72f * f
    fun gainF(db: Float) = ((db + 12f) / 72f).coerceIn(0f, 1f)

    fun eqFreq(f: Float) = 20f * 1000f.pow(f)
    fun eqFreqF(hz: Float) = (ln(hz / 20f) / ln(1000f)).coerceIn(0f, 1f)
    fun eqGain(f: Float) = -15f + 30f * f
    fun eqGainF(db: Float) = ((db + 15f) / 30f).coerceIn(0f, 1f)
    fun eqQ(f: Float) = 10f * 0.03f.pow(f)
    fun eqQF(q: Float) = (ln(q / 10f) / ln(0.03f)).coerceIn(0f, 1f)

    fun dynThr(f: Float) = -60f + 60f * f
    fun dynThrF(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f)
    fun gateThr(f: Float) = -80f + 80f * f
    fun gateThrF(db: Float) = ((db + 80f) / 80f).coerceIn(0f, 1f)

    fun gateRange(f: Float) = 3f + 57f * f
    fun gateRangeF(db: Float) = ((db - 3f) / 57f).coerceIn(0f, 1f)
    fun hpfHz(f: Float) = 20f * 20f.pow(f)
    fun hpfF(hz: Float) = (ln(hz / 20f) / ln(20f)).coerceIn(0f, 1f)
    val RATIO_VALUES = floatArrayOf(1.1f, 1.3f, 1.5f, 2f, 2.5f, 3f, 4f, 5f, 7f, 10f, 20f, 100f)

    val RATIOS = arrayOf("1.1", "1.3", "1.5", "2", "2.5", "3", "4", "5", "7", "10", "20", "100")
    val EQ_TYPES = arrayOf("LCut", "LShv", "PEQ", "VEQ", "HShv", "HCut")

    fun freqText(hz: Float): String =
        if (hz >= 1000f) String.format("%.2f kHz", hz / 1000f) else String.format("%.0f Hz", hz)

    fun binHz(i: Int, n: Int): Float = if (n <= 1) 1000f else 20f * 1000f.pow(i.toFloat() / (n - 1))
}
