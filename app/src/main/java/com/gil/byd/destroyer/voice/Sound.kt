package com.gil.byd.destroyer.voice

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Simple changes to finished sound, all in place of or on plain samples (-1..1). */
object Sound {
    /** How loud speech should be. Between Google's voices (about 0.11) and the loudest GLaDOS one (0.3). */
    const val LOUD = 0.18f
    private const val CEILING = 0.96f

    /** The loudness of the speech itself: silence between words doesn't count. */
    fun loudness(x: FloatArray, rate: Int): Float {
        val n = rate / 50
        if (x.size < n) return rms(x, 0, x.size)
        val parts = FloatArray(x.size / n) { rms(x, it * n, n) }
        val floor = parts.max() * 0.15f
        val said = parts.filter { it > floor }
        return if (said.isEmpty()) 0f else sqrt(said.sumOf { (it * it).toDouble() } / said.size).toFloat()
    }

    private fun rms(x: FloatArray, from: Int, n: Int): Float {
        var e = 0.0
        for (i in from until from + n) e += x[i] * x[i]
        return if (n == 0) 0f else sqrt(e / n).toFloat()
    }

    /** Brings every sentence to the same loudness; peaks that would be too loud are rounded off, never cut. */
    fun even(x: FloatArray, rate: Int): FloatArray {
        val now = loudness(x, rate)
        if (now < 0.003f) return x
        val gain = (LOUD / now).coerceIn(0.3f, 4f)
        return FloatArray(x.size) { soft(x[it] * gain) }
    }

    fun soft(v: Float): Float {
        val a = abs(v)
        if (a <= 0.75f) return v
        val r = 0.75f + (CEILING - 0.75f) * (1f - exp(-(a - 0.75f) / (CEILING - 0.75f)))
        return if (v < 0) -r else r
    }

    /** Leaves [keep] seconds of quiet at each end, with a short fade, so sentences follow each other evenly and nothing clicks. */
    fun trim(x: FloatArray, rate: Int, keep: Float = 0.05f): FloatArray {
        val peak = x.maxOfOrNull { abs(it) } ?: return x
        val quiet = max(0.004f, peak * 0.02f)
        val first = x.indexOfFirst { abs(it) > quiet }
        if (first < 0) return FloatArray(0)
        val pad = (keep * rate).toInt()
        val out = x.copyOfRange(max(0, first - pad), min(x.size, x.indexOfLast { abs(it) > quiet } + 1 + pad))
        val fade = min(rate / 200, out.size / 2)
        for (i in 0 until fade) { val g = i / fade.toFloat(); out[i] *= g; out[out.size - 1 - i] *= g }
        return out
    }

    /** Played [factor] times faster (higher and shorter): with the voice made that much slower first, only the pitch changes. */
    fun faster(x: FloatArray, factor: Float): FloatArray {
        if (abs(factor - 1f) < 0.005f || x.size < 4) return x
        return FloatArray((x.size / factor).toInt()) { k ->
            val p = k * factor
            val i = p.toInt()
            val f = p - i
            val a = x[max(0, i - 1)]; val b = x[min(i, x.size - 1)]; val c = x[min(i + 1, x.size - 1)]; val d = x[min(i + 2, x.size - 1)]
            b + 0.5f * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a)))
        }
    }

    fun pcm(x: FloatArray): ByteArray {
        val out = ByteArray(x.size * 2)
        for (i in x.indices) {
            val s = (x[i].coerceIn(-1f, 1f) * 32767).toInt()
            out[2 * i] = s.toByte(); out[2 * i + 1] = (s shr 8).toByte()
        }
        return out
    }
}
