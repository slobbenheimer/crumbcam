// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import kotlin.math.*
import kotlin.random.Random

/**
 * The sound half of a camera. In order: tape wobble and pitch, a pinhole microphone (narrow band, low sample
 * rate, 8-bit companding), crunch, hum, hiss and dropouts. web/public/lofi.js is the same thing for browsers.
 */
class LoFi(private val rate: Int, c: Camera) {
    private val mic = c[Knob.MIC]; private val pitch = c[Knob.PITCH]; private val wobble = c[Knob.WOBBLE]; private val crunch = c[Knob.CRUNCH]
    private val hiss = c[Knob.HISS]; private val hum = c[Knob.HUM]; private val dropout = c[Knob.DROPOUT]
    private val idle = listOf(mic, abs(pitch), wobble, crunch, hiss, hum, dropout).all { it <= .01f }

    private var hp = 0f; private var last = 0f
    private val lp = FloatArray(4)
    private var held = 0f; private var phase = 0f; private var gain = 1f
    private val tape = FloatArray(1 shl 14); private var head = 0; private var grain = 0f
    private var clock = 0L; private var drop = 0; private var level = 1f
    private val rnd = Random(7)

    /** Reads the sound from [d] samples ago, between samples. */
    private fun tap(d: Float): Float {
        val whole = d.toInt(); val f = d - whole; val m = tape.size - 1
        return tape[(head - whole) and m] * (1 - f) + tape[(head - whole - 1) and m] * f
    }

    fun process(s: ShortArray, n: Int = s.size) {
        if (idle) return
        val a = mic; val tau = 2 * PI
        val hpK = 1f / (1f + 2f * PI.toFloat() * (40f + 380f * a) / rate)
        val lpK = 1f - exp(-2f * PI.toFloat() * 16000f * (3000f / 16000f).pow(a) / rate)
        val step = (8000f / rate).coerceAtMost(1f).pow(a)
        val steps = 2f.pow(15f - 9f * a)
        val window = rate * .05f; val glide = (1f - 2f.pow(pitch * 8f / 12f)) / window
        val drive = 1f + 11f * crunch
        for (i in 0 until n) {
            val t = clock++ / rate.toDouble()
            head = (head + 1) and (tape.size - 1); tape[head] = s[i] / 32768f
            // A slow drift and a fast flutter, like a tired motor.
            val lag = if (wobble > .01f) rate * wobble * (.0078f + .007f * sin(tau * .9 * t).toFloat() + .00025f * sin(tau * 7.3 * t).toFloat()) else 0f
            var y = if (abs(pitch) > .01f) {
                // Two reading heads slide along the tape and fade into each other.
                grain += glide; grain -= floor(grain)
                val other = (grain + .5f) % 1f; val w = 1f - abs(2f * grain - 1f)
                tap(lag + grain * window) * w + tap(lag + other * window) * (1f - w)
            } else tap(lag)
            if (a > .01f) {
                hp = hpK * (hp + y - last); last = y; y = hp
                for (j in lp.indices) { lp[j] += lpK * (y - lp[j]); y = lp[j] }
                // Cheap automatic gain: jumps down on loud sounds, creeps back up.
                gain = if (abs(y) * gain > .7f) gain * .995f else min(gain * 1.00002f, 1f + 3f * a)
                y *= gain
            }
            if (crunch > .01f) y = tanh(y * drive) * (1f - .5f * crunch)
            if (a > .01f) {
                phase += step
                if (phase >= 1f) {
                    phase -= 1f
                    y += (rnd.nextFloat() - .5f) * .012f * a
                    val mu = sign(y) * ln(1f + 255f * min(abs(y), 1f)) / ln(256f)
                    val q = round(mu * steps) / steps
                    held = sign(q) * (256f.pow(abs(q)) - 1f) / 255f
                }
                y = held
            }
            if (hum > .01f) y += .09f * hum * (.4 * sin(tau * 50 * t) + .35 * sin(tau * 150 * t) + .25 * sin(tau * 250 * t)).toFloat()
            if (hiss > .01f) y += (rnd.nextFloat() - .5f) * .16f * hiss
            if (dropout > .01f) {
                if (drop > 0) drop-- else if (rnd.nextFloat() < 1.5f * dropout / rate) drop = (rate * (.03f + .14f * rnd.nextFloat())).toInt()
                level += ((if (drop > 0) .04f else 1f) - level) * 150f / rate
                y *= level
            }
            s[i] = (y.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
    }
}
