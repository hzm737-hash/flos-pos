package cz.flos.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * A soft two-note "ding-ding" (like a shop bell) played when a bank payment arrives. Made here as
 * 16-bit mono PCM, so Android and Windows play the same sound without a sound file.
 */
object Chime {
    const val SAMPLE_RATE = 22_050

    /** The sound at [volume] 0–100 %. */
    fun pcm(volume: Int = 80): ShortArray {
        val notes = listOf(0.0 to 1318.5, 0.18 to 1760.0) // E6, then A6
        val length = 1.3
        val n = (SAMPLE_RATE * length).toInt()
        val out = DoubleArray(n)
        for ((start, f) in notes) {
            val s0 = (start * SAMPLE_RATE).toInt()
            for (i in s0 until n) {
                val t = (i - s0).toDouble() / SAMPLE_RATE
                // A bell: the note with a quiet octave above it, a 5 ms soft start and a gentle fade.
                val env = minOf(1.0, t / 0.005) * exp(-t * 4.0)
                out[i] += env * (0.75 * sin(2 * PI * f * t) + 0.2 * sin(2 * PI * 2 * f * t) + 0.05 * sin(2 * PI * 3 * f * t))
            }
        }
        val gain = volume.coerceIn(0, 100) / 100.0 * 0.45 * Short.MAX_VALUE
        return ShortArray(n) { i -> (out[i] * gain).coerceIn(Short.MIN_VALUE.toDouble(), Short.MAX_VALUE.toDouble()).toInt().toShort() }
    }

    /** The same sound as little-endian bytes (for javax.sound). */
    fun bytes(volume: Int = 80): ByteArray {
        val s = pcm(volume)
        val b = ByteArray(s.size * 2)
        s.forEachIndexed { i, v -> b[2 * i] = (v.toInt() and 0xff).toByte(); b[2 * i + 1] = (v.toInt() shr 8).toByte() }
        return b
    }
}
