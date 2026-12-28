// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import kotlin.math.*
import kotlin.random.Random

/** Makes a good microphone sound like a pinhole one: narrow band, low sample rate, 8-bit companding, hiss. */
class LoFi(private val rate: Int, private val amount: Float) {
    private var hp = 0f; private var last = 0f
    private val lp = FloatArray(4)
    private var held = 0f; private var phase = 0f; private var gain = 1f
    private val rnd = Random(7)

    fun process(s: ShortArray, n: Int = s.size) {
        if (amount <= .01f) return
        val a = amount
        val lowCut = 40f + 380f * a
        val highCut = 16000f * (3000f / 16000f).pow(a)
        val target = rate * (8000f / rate).coerceAtMost(1f).pow(a)
        val hpK = 1f / (1f + 2f * PI.toFloat() * lowCut / rate)
        val lpK = 1f - exp(-2f * PI.toFloat() * highCut / rate)
        val steps = 2f.pow(15f - 9f * a)
        for (i in 0 until n) {
            val x = s[i] / 32768f
            hp = hpK * (hp + x - last); last = x
            var y = hp
            for (j in lp.indices) { lp[j] += lpK * (y - lp[j]); y = lp[j] }
            // Cheap automatic gain: jumps down on loud sounds, creeps back up.
            val level = abs(y) * gain
            gain = if (level > .7f) gain * .995f else min(gain * 1.00002f, 1f + 3f * a)
            y *= gain
            phase += target / rate
            if (phase >= 1f) {
                phase -= 1f
                y += (rnd.nextFloat() - .5f) * .012f * a
                val mu = sign(y) * ln(1f + 255f * min(abs(y), 1f)) / ln(256f)
                val q = round(mu * steps) / steps
                held = sign(q) * (256f.pow(abs(q)) - 1f) / 255f
            }
            s[i] = (held.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
    }
}
