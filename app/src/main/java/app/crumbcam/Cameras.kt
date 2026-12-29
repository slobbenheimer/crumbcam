// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

/** Every knob of the sensor simulation. Values run 0..1 unless [lo]/[hi] say otherwise. */
enum class Knob(val label: String, val group: String, val lo: Float = 0f, val hi: Float = 1f) {
    EXPOSURE("Exposure", "Light", -1f, 1f),
    CONTRAST("Contrast", "Light"),
    CLIP("Blown highlights", "Light"),
    BLOOM("Bloom", "Light"),
    SMEAR("Lamp streaks", "Light"),
    FLASH_FALLOFF("Flash falloff", "Light"),
    WARMTH("Warmth", "Color", -1f, 1f),
    TINT("Green or magenta", "Color", -1f, 1f),
    SATURATION("Saturation", "Color", 0f, 2f),
    WB_DRIFT("Color drift", "Color"),
    BLUR("Soft lens", "Lens"),
    DISTORT("Barrel bend", "Lens"),
    FRINGE("Color fringe", "Lens"),
    VIGNETTE("Dark corners", "Lens"),
    SMUDGE("Smudged lens", "Lens"),
    NOISE("Noise", "Sensor"),
    BLOTCH("Color blotches", "Sensor"),
    BANDING("Banding", "Sensor"),
    HOT_PIXELS("Hot pixels", "Sensor"),
    MOSAIC("Mosaic errors", "Sensor"),
    JELLO("Rolling shutter", "Sensor"),
    GHOST("Motion trails", "Sensor"),
    SHARPEN("Over-sharpening", "File"),
    CHROMA("Color bleed", "File"),
    JPEG("JPEG blocks", "File"),
    LEVELS("Fewer shades", "File"),
    INTERLACE("Interlacing", "Tape"),
    TAPE("Tape damage", "Tape"),
    MIC("Bad microphone", "Sound"),
    PITCH("Voice pitch", "Sound", -1f, 1f),
    WOBBLE("Tape wobble", "Sound"),
    CRUNCH("Crunch", "Sound"),
    HISS("Hiss", "Sound"),
    HUM("Mains hum", "Sound"),
    DROPOUT("Dropouts", "Sound"),
}

/** How the finished signal is turned into color. The order is shared with the shader. */
enum class Tone(val label: String) { COLOR("Color"), MONO("Black and white"), NIGHT("Night green"), FOUR("Four shades") }

/** A camera: sensor size, speed, tone and a full set of knob positions. */
data class Camera(
    val id: String,
    val name: String,
    val year: String,
    val blurb: String,
    /** Short side of the sensor in pixels. */
    val lines: Int,
    val fps: Int,
    val tone: Tone,
    val shell: Shell,
    val knobs: List<Float>,
) {
    operator fun get(k: Knob) = knobs[k.ordinal]
    fun with(k: Knob, v: Float) = copy(knobs = knobs.toMutableList().also { it[k.ordinal] = v.coerceIn(k.lo, k.hi) })
    val isCustom get() = id.startsWith("my-")
}

/** Body shape and plastic colors, as 0xRRGGBB. */
enum class Shell(val body: Int, val ink: Int, val accent: Int) {
    BRICK(0xE3B12F, 0x231B05, 0x1D3C63),
    PEBBLE(0x2F6185, 0xFFFFFF, 0xFFD54F),
    SLAB(0x24272C, 0xEEF1F4, 0xE5484D),
    KEYFOB(0x8ACB3C, 0x13210A, 0x5B2A86),
    WEBBIE(0xC6D2DD, 0x17242F, 0x1F5FD0),
    SILVER(0xAEB5BC, 0x15191D, 0xC4281F),
    NOVA(0xEA6FA0, 0x2C0918, 0xFFFFFF),
    TAPE(0x473F58, 0xF3F0FA, 0xFF7F41),
    OWL(0x1C3A2A, 0xD9F7E2, 0x86F29A),
    LOBBY(0xDCD8CE, 0x24231F, 0x2D6A4F),
    TOYBIT(0x6F4FBF, 0xFFFFFF, 0xF6E14B),
}

private fun cam(
    id: String, name: String, year: String, blurb: String, lines: Int, fps: Int, shell: Shell,
    tone: Tone = Tone.COLOR, vararg k: Pair<Knob, Float>,
): Camera {
    val v = MutableList(Knob.entries.size) { 0f }
    v[Knob.SATURATION.ordinal] = 1f
    k.forEach { (knob, x) -> v[knob.ordinal] = x }
    return Camera(id, name, year, blurb, lines, fps, tone, shell, v)
}

object Cameras {
    val builtIn: List<Camera> =
        listOf(
            cam("pebble", "Pebble", "2004", "VGA phone, the one everybody had", 480, 15, Shell.PEBBLE, Tone.COLOR,
                Knob.CONTRAST to .42f, Knob.CLIP to .5f, Knob.BLOOM to .35f, Knob.FLASH_FALLOFF to .5f,
                Knob.WARMTH to -.12f, Knob.TINT to .08f, Knob.SATURATION to .86f, Knob.WB_DRIFT to .25f,
                Knob.BLUR to .3f, Knob.DISTORT to .15f, Knob.FRINGE to .2f, Knob.VIGNETTE to .35f, Knob.SMUDGE to .2f,
                Knob.NOISE to .36f, Knob.BLOTCH to .35f, Knob.BANDING to .25f, Knob.HOT_PIXELS to .1f, Knob.MOSAIC to .8f,
                Knob.JELLO to .5f, Knob.SHARPEN to .5f, Knob.CHROMA to .35f, Knob.JPEG to .42f, Knob.MIC to .7f,
                Knob.CRUNCH to .15f),
            cam("brick", "Brick", "2002", "First camera phone, postage stamp photos", 144, 10, Shell.BRICK, Tone.COLOR,
                Knob.EXPOSURE to .05f, Knob.CONTRAST to .55f, Knob.CLIP to .7f, Knob.BLOOM to .3f, Knob.FLASH_FALLOFF to .6f,
                Knob.WARMTH to .12f, Knob.TINT to .12f, Knob.SATURATION to .72f, Knob.WB_DRIFT to .4f,
                Knob.BLUR to .25f, Knob.DISTORT to .2f, Knob.VIGNETTE to .4f, Knob.SMUDGE to .25f,
                Knob.NOISE to .42f, Knob.BLOTCH to .3f, Knob.BANDING to .35f, Knob.HOT_PIXELS to .15f, Knob.MOSAIC to .9f,
                Knob.JELLO to .7f, Knob.GHOST to .25f, Knob.SHARPEN to .6f, Knob.CHROMA to .4f, Knob.JPEG to .5f,
                Knob.LEVELS to .45f, Knob.MIC to .95f,
                Knob.CRUNCH to .45f, Knob.HISS to .2f),
            cam("slab", "Slab", "2007", "2 megapixels and a tiny LED", 1200, 24, Shell.SLAB, Tone.COLOR,
                Knob.CONTRAST to .38f, Knob.CLIP to .32f, Knob.BLOOM to .2f, Knob.FLASH_FALLOFF to .55f,
                Knob.WARMTH to -.06f, Knob.SATURATION to 1.12f, Knob.WB_DRIFT to .1f,
                Knob.BLUR to .5f, Knob.FRINGE to .25f, Knob.VIGNETTE to .3f, Knob.SMUDGE to .15f,
                Knob.NOISE to .3f, Knob.BLOTCH to .5f, Knob.BANDING to .1f, Knob.MOSAIC to .5f,
                Knob.JELLO to .35f, Knob.SHARPEN to .6f, Knob.CHROMA to .5f, Knob.JPEG to .35f, Knob.MIC to .5f),
            cam("silver", "Silver", "2003", "Pocket CCD digicam, crisp and cool", 1024, 30, Shell.SILVER, Tone.COLOR,
                Knob.EXPOSURE to .06f, Knob.CONTRAST to .5f, Knob.CLIP to .45f, Knob.BLOOM to .3f, 
                Knob.FLASH_FALLOFF to .7f, Knob.WARMTH to -.16f, Knob.TINT to -.03f, Knob.SATURATION to 1.18f,
                Knob.BLUR to .22f, Knob.DISTORT to .12f, Knob.FRINGE to .35f, Knob.VIGNETTE to .25f,
                Knob.NOISE to .2f, Knob.BLOTCH to .2f, Knob.MOSAIC to .3f, Knob.SHARPEN to .45f,
                Knob.CHROMA to .2f, Knob.JPEG to .15f, Knob.MIC to .4f),
            cam("nova", "Nova", "2006", "Party compact, flash in the face", 960, 30, Shell.NOVA, Tone.COLOR,
                Knob.EXPOSURE to .16f, Knob.CONTRAST to .6f, Knob.CLIP to .62f, Knob.BLOOM to .5f, 
                Knob.FLASH_FALLOFF to .9f, Knob.WARMTH to .14f, Knob.TINT to -.12f, Knob.SATURATION to 1.26f,
                Knob.BLUR to .3f, Knob.FRINGE to .25f, Knob.VIGNETTE to .5f, Knob.SMUDGE to .3f,
                Knob.NOISE to .24f, Knob.BLOTCH to .3f, Knob.MOSAIC to .25f, Knob.SHARPEN to .3f,
                Knob.CHROMA to .3f, Knob.JPEG to .2f, Knob.MIC to .45f),
            cam("keyfob", "Keyfob", "2005", "Keychain camera from a cereal box", 288, 12, Shell.KEYFOB, Tone.COLOR,
                Knob.EXPOSURE to .08f, Knob.CONTRAST to .7f, Knob.CLIP to .9f, Knob.BLOOM to .4f,
                Knob.WARMTH to -.3f, Knob.TINT to .3f, Knob.SATURATION to .7f, Knob.WB_DRIFT to .9f,
                Knob.BLUR to .35f, Knob.DISTORT to .5f, Knob.FRINGE to .6f, Knob.VIGNETTE to .75f, Knob.SMUDGE to .2f,
                Knob.NOISE to .6f, Knob.BLOTCH to .4f, Knob.BANDING to .7f, Knob.HOT_PIXELS to .5f, Knob.MOSAIC to 1f,
                Knob.JELLO to 1f, Knob.SHARPEN to .3f, Knob.CHROMA to .5f, Knob.JPEG to .6f, Knob.LEVELS to .2f, Knob.MIC to .9f,
                Knob.CRUNCH to .5f, Knob.HISS to .4f),
            cam("webbie", "Webbie", "1999", "Beige-desk webcam, one frame at a time", 240, 12, Shell.WEBBIE, Tone.COLOR,
                Knob.CONTRAST to .3f, Knob.CLIP to .4f, Knob.BLOOM to .2f, Knob.WARMTH to .28f, Knob.TINT to .1f,
                Knob.SATURATION to .75f, Knob.WB_DRIFT to .5f, Knob.BLUR to .6f, Knob.VIGNETTE to .2f, Knob.SMUDGE to .2f,
                Knob.NOISE to .4f, Knob.BLOTCH to .5f, Knob.BANDING to .4f, Knob.MOSAIC to .6f, Knob.GHOST to .65f,
                Knob.SHARPEN to .35f, Knob.CHROMA to .7f, Knob.JPEG to .75f, Knob.MIC to .85f,
                Knob.HUM to .3f, Knob.HISS to .25f),
            cam("tape", "Tapedeck", "1996", "Shoulder camcorder, third copy of the tape", 480, 30, Shell.TAPE, Tone.COLOR,
                Knob.CONTRAST to .35f, Knob.CLIP to .4f, Knob.BLOOM to .45f, Knob.SMEAR to .45f, Knob.WARMTH to .08f,
                Knob.TINT to -.1f, Knob.SATURATION to 1.2f, Knob.BLUR to .7f, Knob.VIGNETTE to .15f,
                Knob.NOISE to .3f, Knob.BLOTCH to .2f, Knob.GHOST to .2f, Knob.SHARPEN to .75f, Knob.CHROMA to .95f,
                Knob.INTERLACE to .8f, Knob.TAPE to .55f, Knob.MIC to .55f,
                Knob.WOBBLE to .4f, Knob.HISS to .45f, Knob.DROPOUT to .25f),
            cam("owl", "Owl", "2001", "Infrared night mode, eyes that glow", 480, 15, Shell.OWL, Tone.NIGHT,
                Knob.EXPOSURE to .38f, Knob.CONTRAST to .5f, Knob.CLIP to .7f, Knob.BLOOM to .8f, Knob.SMEAR to .2f,
                Knob.FLASH_FALLOFF to .8f, Knob.BLUR to .45f, Knob.VIGNETTE to .85f, Knob.NOISE to .7f, Knob.BANDING to .25f,
                Knob.HOT_PIXELS to .4f, Knob.GHOST to .5f, Knob.SHARPEN to .4f, Knob.INTERLACE to .5f, Knob.TAPE to .15f,
                Knob.JPEG to .15f, Knob.MIC to .7f,
                Knob.HISS to .4f, Knob.WOBBLE to .15f),
            cam("lobby", "Lobby", "1998", "Security camera above the door", 240, 6, Shell.LOBBY, Tone.MONO,
                Knob.CONTRAST to .5f, Knob.CLIP to .6f, Knob.BLOOM to .35f, Knob.SMEAR to .3f, Knob.BLUR to .4f,
                Knob.DISTORT to .9f, Knob.VIGNETTE to .5f, Knob.SMUDGE to .3f, Knob.NOISE to .4f, Knob.BANDING to .3f,
                Knob.GHOST to .4f, Knob.SHARPEN to .6f, Knob.JPEG to .45f, Knob.INTERLACE to .4f, Knob.TAPE to .25f, Knob.MIC to 1f,
                Knob.HUM to .55f, Knob.HISS to .3f, Knob.DROPOUT to .2f),
            cam("toybit", "Toybit", "1998", "Wind-up toy camera with exactly four shades", 112, 10, Shell.TOYBIT, Tone.FOUR,
                Knob.EXPOSURE to .05f, Knob.CONTRAST to .65f, Knob.CLIP to .3f, Knob.BLUR to .15f, Knob.VIGNETTE to .15f,
                Knob.NOISE to .15f, Knob.SHARPEN to .8f, Knob.GHOST to .3f, Knob.MIC to 1f,
                Knob.CRUNCH to .7f),
        )
    fun find(id: String, extra: List<Camera> = emptyList()) = (extra + builtIn).firstOrNull { it.id == id } ?: builtIn[0]
}

/** Plain-text camera recipes, so people can paste them to each other. */
object Recipe {
    private const val HEAD = "crumb1"
    fun write(c: Camera): String = buildList {
        add(HEAD); add(c.name.replace(Regex("[|\\n]"), " ")); add(c.lines.toString()); add(c.fps.toString())
        add(c.tone.name.lowercase()); add(c.shell.name.lowercase())
        add(Knob.entries.filter { c[it] != 0f }.joinToString(",") { "${it.name.lowercase()}=${Math.round(c[it] * 100)}" })
    }.joinToString("|")

    /** Returns null when the text is not a recipe. Unknown knobs are skipped so newer recipes still load. */
    fun read(text: String, id: String): Camera? {
        val p = text.trim().split("|")
        if (p.size != 7 || p[0] != HEAD || p[1].isBlank()) return null
        val lines = p[2].toIntOrNull()?.coerceIn(96, 1200) ?: return null
        val fps = p[3].toIntOrNull()?.coerceIn(2, 30) ?: return null
        val tone = Tone.entries.find { it.name.equals(p[4], true) } ?: return null
        val shell = Shell.entries.find { it.name.equals(p[5], true) } ?: Shell.PEBBLE
        val v = MutableList(Knob.entries.size) { 0f }
        p[6].split(",").forEach { s ->
            val (k, n) = s.split("=").takeIf { it.size == 2 } ?: return@forEach
            val knob = Knob.entries.find { it.name.equals(k, true) } ?: return@forEach
            v[knob.ordinal] = ((n.toIntOrNull() ?: return@forEach) / 100f).coerceIn(knob.lo, knob.hi)
        }
        return Camera(id, p[1].take(24), "Yours", "Your own recipe", lines, fps, tone, shell, v)
    }
}

enum class Shape(val label: String, val w: Int, val h: Int) {
    TALL("Tall 3:4", 3, 4), WIDE("Wide 4:3", 4, 3), SQUARE("Square", 1, 1), CINEMA("Wide 16:9", 16, 9), PHONE("Tall 9:16", 9, 16);
    /** Sensor size for a given short side. Both sides are multiples of 16 so JPEG blocks and encoders line up. */
    fun size(lines: Int): Pair<Int, Int> {
        fun r(x: Float) = (Math.round(x / 16f) * 16).coerceAtLeast(16)
        val s = r(lines.toFloat())
        return if (w <= h) s to r(s.toFloat() * h / w) else r(s.toFloat() * w / h) to s
    }
}
