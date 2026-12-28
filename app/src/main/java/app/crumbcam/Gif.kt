// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import java.io.OutputStream

/** Small animated GIF writer: fixed 6x7x6 palette with ordered dithering, which suits the subject. */
class Gif(private val out: OutputStream, private val w: Int, private val h: Int, private val delayMs: Int) {
    init {
        out.write("GIF89a".toByteArray())
        short(w); short(h)
        out.write(0xF7); out.write(0); out.write(0)
        for (i in 0 until 256) {
            if (i < 252) { out.write(i / 42 * 255 / 5); out.write(i / 6 % 7 * 255 / 6); out.write(i % 6 * 255 / 5) }
            else repeat(3) { out.write(0) }
        }
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11)); out.write("NETSCAPE2.0".toByteArray())
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    /** [argb] is row by row from the top. */
    fun frame(argb: IntArray) {
        require(argb.size == w * h)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 4)); short(delayMs / 10); out.write(0); out.write(0)
        out.write(0x2C); short(0); short(0); short(w); short(h); out.write(0)
        val idx = ByteArray(argb.size) { i ->
            val t = (BAYER[(i / w and 3) * 4 + (i % w and 3)] + .5f) / 16f
            fun q(c: Int, n: Int) = (c / 255f * (n - 1) + t).toInt().coerceAtMost(n - 1)
            val p = argb[i]
            (q(p shr 16 and 255, 6) * 42 + q(p shr 8 and 255, 7) * 6 + q(p and 255, 6)).toByte()
        }
        lzw(idx)
    }

    fun finish() { out.write(0x3B); out.flush() }

    private fun short(v: Int) { out.write(v and 255); out.write(v shr 8 and 255) }

    private fun lzw(px: ByteArray) {
        out.write(8)
        val block = ByteArray(255); var n = 0
        var acc = 0; var bits = 0
        fun byte(b: Int) { block[n++] = b.toByte(); if (n == 255) { out.write(255); out.write(block); n = 0 } }
        fun code(c: Int, size: Int) { acc = acc or (c shl bits); bits += size; while (bits >= 8) { byte(acc and 255); acc = acc ushr 8; bits -= 8 } }
        val table = HashMap<Int, Int>(8192)
        var size = 9; var next = 258
        code(256, size)
        var cur = px[0].toInt() and 255
        for (i in 1 until px.size) {
            val k = px[i].toInt() and 255
            val key = cur shl 8 or k
            val hit = table[key]
            if (hit != null) { cur = hit; continue }
            code(cur, size)
            if (next < 4096) {
                table[key] = next
                if (next == 1 shl size) size++
                next++
            } else { code(256, size); table.clear(); size = 9; next = 258 }
            cur = k
        }
        code(cur, size)
        if (next == 1 shl size && size < 12) size++
        code(257, size)
        if (bits > 0) byte(acc and 255)
        if (n > 0) { out.write(n); out.write(block, 0, n) }
        out.write(0)
    }

    private companion object { val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5) }
}
