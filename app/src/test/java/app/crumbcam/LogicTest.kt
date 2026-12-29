// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.*

class LogicTest {
    @Test fun recipesSurviveARoundTrip() = Cameras.builtIn.forEach { c ->
        val back = Recipe.read(Recipe.write(c), "my-1")!!
        assertEquals(c.lines, back.lines); assertEquals(c.tone, back.tone); assertEquals(c.shell, back.shell)
        Knob.entries.forEach { assertEquals(it.name, c[it], back[it], .006f) }
    }

    @Test fun badRecipesAreRefusedAndWildValuesTamed() {
        assertNull(Recipe.read("hello", "x")); assertNull(Recipe.read("crumb1|a|b|c|d|e|f", "x"))
        val c = Recipe.read("crumb1|Wild|99999|900|color|nope|noise=5000,future=3,jpeg", "x")!!
        assertEquals(1200, c.lines); assertEquals(30, c.fps); assertEquals(1f, c[Knob.NOISE])
    }

    @Test fun sensorSizesAreMultiplesOf16() = Shape.entries.forEach { s ->
        Cameras.builtIn.forEach { val (w, h) = s.size(it.lines); assertEquals(0, w % 16); assertEquals(0, h % 16) }
    }

    @Test fun gifDecodesWithEveryFrameIntact() {
        val w = 160; val h = 112
        // Noise fills the LZW table several times over, which is where writers usually break.
        val rnd = java.util.Random(1)
        val frames = List(3) { f -> IntArray(w * h) { if (f == 1) rnd.nextInt() else (0xFF shl 24) or (it % w * 255 / w shl 16) or (it / w * 255 / h shl 8) } }
        val o = ByteArrayOutputStream()
        Gif(o, w, h, 100).apply { frames.forEach(::frame); finish() }
        val r = ImageIO.getImageReadersByFormatName("gif").next()
        r.input = ImageIO.createImageInputStream(ByteArrayInputStream(o.toByteArray()))
        assertEquals(3, r.getNumImages(true))
        for (f in 0 until 3) {
            val im = r.read(f)
            for (y in 0 until h) for (x in 0 until w) for (sh in listOf(0, 8, 16)) {
                val d = abs((im.getRGB(x, y) shr sh and 255) - (frames[f][y * w + x] shr sh and 255))
                assertTrue("frame $f at $x,$y off by $d", d <= 52)
            }
        }
    }

    @Test fun badMicKillsHighsAndKeepsSpeechBand() {
        fun rms(hz: Int): Double {
            val s = ShortArray(44100) { (sin(2 * PI * hz * it / 44100) * 8000).toInt().toShort() }
            LoFi(44100, sound(Knob.MIC to 1f)).process(s)
            return sqrt(s.drop(4000).sumOf { it.toDouble() * it } / 40100)
        }
        assertTrue(rms(1000) > rms(12000) * 8)
        assertTrue(rms(1000) > rms(40) * 4)
    }

    private fun sound(vararg k: Pair<Knob, Float>) = Camera("t", "T", "", "", 480, 30, Tone.COLOR, Shell.TAPE, Knob.entries.map { e -> k.toMap()[e] ?: 0f })
    private fun play(c: Camera, hz: Int = 440, loud: Int = 8000) = ShortArray(88200) { (sin(2 * PI * hz * it / 44100) * loud).toInt().toShort() }.also { LoFi(44100, c).process(it) }
    private fun rms(s: List<Short>) = sqrt(s.sumOf { it.toDouble() * it } / s.size)
    /** How much of [hz] is in the sound. */
    private fun tone(s: ShortArray, hz: Double): Double {
        var x = 0.0; var y = 0.0
        for (i in 8000 until s.size) { x += s[i] * cos(2 * PI * hz * i / 44100); y += s[i] * sin(2 * PI * hz * i / 44100) }
        return hypot(x, y) * 2 / (s.size - 8000)
    }

    @Test fun soundKnobsDoWhatTheySay() {
        val plain = play(sound())
        assertArrayEquals(ShortArray(88200) { (sin(2 * PI * 440 * it / 44100) * 8000).toInt().toShort() }, plain)
        // Fading between two reading heads smears a steady tone, so look at the strongest pitch near the target.
        fun peak(s: ShortArray) = (200..900).maxBy { tone(s, it.toDouble()) }
        assertEquals(440 * 2.0.pow(8 / 12.0), peak(play(sound(Knob.PITCH to 1f))).toDouble(), 25.0)
        assertEquals(440 / 2.0.pow(8 / 12.0), peak(play(sound(Knob.PITCH to -1f))).toDouble(), 25.0)
        assertTrue(tone(play(sound(Knob.WOBBLE to 1f)), 440.0) < tone(plain, 440.0) * .5)
        assertTrue(tone(play(sound(Knob.CRUNCH to 1f)), 1320.0) > 20 * (tone(plain, 1320.0) + 1))
        assertTrue(tone(play(sound(Knob.HUM to 1f), loud = 0), 150.0) > 500)
        assertTrue(rms(play(sound(Knob.HISS to 1f), loud = 0).toList()) in 500.0..3000.0)
        val holes = play(sound(Knob.DROPOUT to 1f)).toList().chunked(441).map(::rms)
        assertTrue(holes.min() < rms(plain.toList()) * .2 && holes.max() > rms(plain.toList()) * .9)
    }
}
