// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.graphics.*
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

enum class StampStyle(val label: String, val pattern: String) {
    DAY("28 12 '04", "dd MM ''yy"), ISO("2004-12-28", "yyyy-MM-dd"), CLOCK("28 12 '04 21:07", "dd MM ''yy HH:mm")
}

/** Date stamp drawn from seven-segment strokes, so no font is needed. */
object Stamp {
    private val SEG = mapOf('0' to 0x3F, '1' to 0x06, '2' to 0x5B, '3' to 0x4F, '4' to 0x66, '5' to 0x6D, '6' to 0x7D, '7' to 0x07, '8' to 0x7F, '9' to 0x6F, '-' to 0x40)
    fun make(time: Long, style: StampStyle, color: Int): Bitmap {
        val text = SimpleDateFormat(style.pattern, Locale.US).format(Date(time))
        val widths = text.map { if (it in SEG) 7 else if (it == ' ') 4 else 3 }
        val b = Bitmap.createBitmap(widths.sum() + 2, 12, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val ink = Paint().apply { this.color = 0xFF000000.toInt() or color }
        val glow = Paint().apply { this.color = 0x50000000 or (color and 0xFFFFFF) }
        for ((p, grow) in listOf(glow to 1f, ink to 0f)) {
            var x = 1f
            text.forEachIndexed { i, ch ->
                fun r(l: Float, t: Float, w: Float, h: Float) = c.drawRect(x + l - grow, 1 + t - grow, x + l + w + grow, 1 + t + h + grow, p)
                val s = SEG[ch] ?: 0
                if (s and 1 != 0) r(1f, 0f, 3f, 1f); if (s and 2 != 0) r(4f, 1f, 1f, 4f); if (s and 4 != 0) r(4f, 5f, 1f, 4f)
                if (s and 8 != 0) r(1f, 9f, 3f, 1f); if (s and 16 != 0) r(0f, 5f, 1f, 4f); if (s and 32 != 0) r(0f, 1f, 1f, 4f); if (s and 64 != 0) r(1f, 4.5f, 3f, 1f)
                if (ch == ':') { r(0f, 3f, 1f, 1f); r(0f, 7f, 1f, 1f) }
                if (ch == '\'') r(0f, 0f, 1f, 2f)
                x += widths[i]
            }
        }
        return b
    }
}

/** Original pixel stickers. '.' is clear; digits pick from [Sticker.COLORS]. */
enum class Sticker(val label: String, private val art: String) {
    HEART("Heart", ".11...11./1221.1111/122111111/111111111/.1111111./..11111../...111.../....1...."),
    STAR("Star", "....3..../....3..../...333.../333333333/.3333333./..33333../..33.33../.33...33./.3.....3."),
    DAISY("Daisy", "...22..../..2222.../.22.22.2./222333222/222333222/.22333222/..22.222./.2222.22./..22......"),
    BOLT("Bolt", ".....333./....333../...333.../..333333./.333333../....333../...333.../..333..../..3......"),
    GRIN("Grin", "..33333../.3333333./334333433/334333433/333333333/343333343/334444433/.3333333./..33333.."),
    MOON("Moon", "...333.../..33...../.33....../.33....../.33....3./.333..33./..33333../...333..."),
    CLOUD("Cloud", "...222..../..22222.../.2222222../222222222./2222222222/.55555555."),
    CHERRY("Cherry", "....66.../...6.66../..6...6../.11...11./1211.1211/1111.1111/.11...11."),
    FISH("Fish", "..5555..5/.555555.55/554555555./555555555./.555555.55/..5555..5"),
    MUG("Mug", ".2..2..../..2..2.../1111111../111111111/1111111.1/111111111/1111111../.11111..."),
    SPARK("Sparkle", "....2..../....2..../...222.../..22222../222222222/..22222../...222.../....2..../....2...."),
    NOTE("Note", "...77777/...77777/...7...7/...7...7/...7...7/.777.777/77777777/.77..77.");

    fun bitmap(): Bitmap {
        val rows = art.split("/"); val w = rows.maxOf { it.length }
        val b = Bitmap.createBitmap(w + 2, rows.size + 2, Bitmap.Config.ARGB_8888)
        fun ink(x: Int, y: Int) = rows.getOrNull(y)?.getOrNull(x)?.takeIf { it != '.' }
        // One dark pixel all round keeps them readable on any photo.
        for (y in -1..rows.size) for (x in -1..w) {
            val c = ink(x, y)
            if (c != null) b.setPixel(x + 1, y + 1, COLORS[c - '1'])
            else if (ink(x - 1, y) != null || ink(x + 1, y) != null || ink(x, y - 1) != null || ink(x, y + 1) != null) b.setPixel(x + 1, y + 1, 0xFF1B1630.toInt())
        }
        return b
    }
    companion object { val COLORS = longArrayOf(0xFFE8345E, 0xFFFFFFFF, 0xFFFFD23F, 0xFF2A2140, 0xFF5CB8F2, 0xFF3FA34D, 0xFF8A5CF0).map { it.toInt() } }
}

enum class Frame(val label: String) { NONE("No frame"), CHECKER("Checker"), CONFETTI("Confetti"), WAVES("Waves"), PRINT("Print"), HEARTS("Hearts"), WINDOW("Window") }

/** [x] and [y] are the center as a fraction of the picture, [size] the sticker's width as a fraction of the short side. */
data class Placed(val sticker: Sticker, val x: Float, val y: Float, val size: Float = .2f)

object Decor {
    fun apply(src: Bitmap, frame: Frame, stickers: List<Placed>): Bitmap {
        if (frame == Frame.NONE && stickers.isEmpty()) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true); val c = Canvas(out)
        val w = out.width; val h = out.height; val s = min(w, h)
        val u = max(1, s / 80).toFloat(); val band = u * 6; val p = Paint()
        fun box(l: Float, t: Float, r: Float, b: Float, color: Long) { p.color = color.toInt(); c.drawRect(l, t, r, b, p) }
        fun edge(color: Long, t: Float) { box(0f, 0f, w.toFloat(), t, color); box(0f, h - t, w.toFloat(), h.toFloat(), color); box(0f, 0f, t, h.toFloat(), color); box(w - t, 0f, w.toFloat(), h.toFloat(), color) }
        /** Walks square cells of the border. */
        fun cells(size: Float, f: (x: Float, y: Float, i: Int, j: Int) -> Unit) {
            val nx = ceil(w / size).toInt(); val ny = ceil(h / size).toInt(); val deep = ceil(band / size).toInt()
            for (j in 0 until ny) for (i in 0 until nx) if (i < deep || j < deep || i >= nx - deep || j >= ny - deep) f(i * size, j * size, i, j)
        }
        when (frame) {
            Frame.NONE -> {}
            Frame.CHECKER -> cells(u * 3) { x, y, i, j -> box(x, y, x + u * 3, y + u * 3, if ((i + j) % 2 == 0) 0xFF1B1630 else 0xFFF7F4FF) }
            Frame.CONFETTI -> { edge(0xFFFFFFFF, band); val r = Random(4); cells(u * 2) { x, y, _, _ -> if (r.nextInt(3) == 0) box(x, y, x + u, y + u, listOf(0xFFE8345E, 0xFF5CB8F2, 0xFFFFD23F, 0xFF3FA34D)[r.nextInt(4)]) } }
            Frame.WAVES -> {
                for (y in 0 until (h / u).toInt() + 1) for (x in 0 until (w / u).toInt() + 1) {
                    val d = min(min(x, y), min((w / u).toInt() - x, (h / u).toInt() - y)); val e = 5 + 2 * sin((x + y) * .45f)
                    if (d < e) box(x * u, y * u, (x + 1) * u, (y + 1) * u, if (d < e - 3) 0xFF2F6FDE else 0xFFBFE3FF)
                }
            }
            Frame.PRINT -> { edge(0xFFF8F8F6, band * .8f); box(0f, h - band * 2.6f, w.toFloat(), h.toFloat(), 0xFFF8F8F6) }
            Frame.HEARTS -> { edge(0xFFFFC2D6, band); val b = Sticker.HEART.bitmap(); val k = band / 11f
                val n = (w / (band * 1.5f)).toInt(); for (i in 0..n) for (y in listOf(0f, h - band)) c.drawBitmap(b, null, RectF(i * band * 1.5f, y, i * band * 1.5f + b.width * k, y + b.height * k), p) }
            Frame.WINDOW -> { edge(0xFFCBD0DA, u * 2); box(0f, 0f, w.toFloat(), u * 9, 0xFFCBD0DA); box(u * 2, u * 2, w - u * 2, u * 8, 0xFF5B3FA8)
                for (i in 0..2) box(w - u * (8 + i * 6), u * 3, w - u * (4 + i * 6), u * 7, listOf(0xFFE8345E, 0xFFFFD23F, 0xFF5CB8F2)[i]) }
        }
        stickers.forEach {
            val b = it.sticker.bitmap(); val sw = it.size * s; val sh = sw * b.height / b.width
            c.drawBitmap(b, null, RectF(it.x * w - sw / 2, it.y * h - sh / 2, it.x * w + sw / 2, it.y * h + sh / 2), p)
        }
        return out
    }

    /** Four shots stacked with a white border. */
    fun strip(shots: List<Bitmap>): Bitmap {
        val w = shots[0].width; val h = shots[0].height; val gap = max(4, min(w, h) / 24)
        val out = Bitmap.createBitmap(w + gap * 2, (h + gap) * shots.size + gap * 3, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(Color.WHITE)
        shots.forEachIndexed { i, b -> c.drawBitmap(b, gap.toFloat(), (gap + i * (h + gap)).toFloat(), null) }
        return out
    }

    /** Two exposures on one frame. Each is held back a little so the sum does not wash out. */
    fun double(a: Bitmap, b: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawColor(Color.BLACK)
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(.8f, .8f, .8f, 1f) }); blendMode = BlendMode.SCREEN }
        val full = Rect(0, 0, b.width, b.height)
        c.drawBitmap(a, null, full, p); c.drawBitmap(b, null, full, p)
        return out
    }
}

/** Every sound is synthesized. Each camera shell gets its own little voice. */
object Beeps {
    private const val RATE = 22050
    fun shutter(shell: Shell) = play(when (shell) {
        Shell.SILVER, Shell.NOVA, Shell.SLAB -> clack(.09f, 2600f) + rest(.05f) + clack(.07f, 1800f)
        Shell.TAPE, Shell.LOBBY -> clack(.05f, 700f)
        Shell.TOYBIT -> tone(880f, .05f, true) + tone(1320f, .08f, true)
        else -> tone(1560f + shell.ordinal * 60f, .05f, true) + rest(.03f) + clack(.1f, 2100f)
    })
    fun tick() = play(tone(1240f, .035f, true))
    fun focus() = play(tone(2100f, .04f, false) + rest(.04f) + tone(2100f, .04f, false))

    private fun rest(s: Float) = FloatArray((s * RATE).toInt())
    private fun tone(hz: Float, s: Float, square: Boolean) = FloatArray((s * RATE).toInt()) { i ->
        val x = sin(2 * PI.toFloat() * hz * i / RATE); val fade = min(1f, ((s * RATE) - i) / (RATE * .008f)) * min(1f, i / (RATE * .002f))
        (if (square) sign(x) * .16f else x * .3f) * fade
    }
    private fun clack(s: Float, hz: Float): FloatArray {
        val r = kotlin.random.Random(3); var y = 0f; val k = 1 - exp(-2 * PI.toFloat() * hz / RATE)
        return FloatArray((s * RATE).toInt()) { i -> y += k * (r.nextFloat() * 2 - 1 - y); y * exp(-i / (RATE * s * .22f)) * .9f }
    }

    private fun play(f: FloatArray) {
        val s = ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 26000).toInt().toShort() }
        runCatching {
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.size * 2).build()
            t.write(s, 0, s.size); t.notificationMarkerPosition = s.size
            t.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(x: AudioTrack) = x.release()
                override fun onPeriodicNotification(x: AudioTrack) {}
            }, android.os.Handler(android.os.Looper.getMainLooper()))
            t.play()
        }
    }
}
