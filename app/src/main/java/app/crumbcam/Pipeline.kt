// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.*
import android.opengl.GLES30.*
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

/** One EGL context. All calls must stay on the thread that created it. */
class Egl {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val idle: EGLSurface

    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "No EGL display" }
        val out = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE), 0, out, 0, 1, n, 0)
        config = checkNotNull(out[0]) { "No OpenGL ES 3 config" }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "No OpenGL ES 3 context" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        rest()
    }

    fun window(s: Surface): EGLSurface? =
        EGL14.eglCreateWindowSurface(display, config, s, intArrayOf(EGL14.EGL_NONE), 0).takeIf { it != EGL14.EGL_NO_SURFACE }
    fun use(s: EGLSurface) = EGL14.eglMakeCurrent(display, s, s, context)
    fun rest() { EGL14.eglMakeCurrent(display, idle, idle, context) }
    fun swap(s: EGLSurface) = EGL14.eglSwapBuffers(display, s)
    fun stampTime(s: EGLSurface, ns: Long) { EGLExt.eglPresentationTimeANDROID(display, s, ns) }
    fun drop(s: EGLSurface) { rest(); EGL14.eglDestroySurface(display, s) }
    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
    }
}

private class Program(fragment: String) {
    val id = glCreateProgram()
    private val at = HashMap<String, Int>()
    init {
        for ((type, src) in listOf(GL_VERTEX_SHADER to Shaders.VERTEX, GL_FRAGMENT_SHADER to fragment)) {
            val s = glCreateShader(type); glShaderSource(s, src); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Shader: " + glGetShaderInfoLog(s) }
            glAttachShader(id, s); glDeleteShader(s)
        }
        glLinkProgram(id)
        val ok = IntArray(1); glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Link: " + glGetProgramInfoLog(id) }
    }
    fun loc(n: String) = at.getOrPut(n) { glGetUniformLocation(id, n) }
    fun f(n: String, v: Float) = glUniform1f(loc(n), v)
    fun i(n: String, v: Int) = glUniform1i(loc(n), v)
    fun u(n: String, v: Int) = glUniform1ui(loc(n), v)
    fun b(n: String, v: Boolean) = i(n, if (v) 1 else 0)
    fun tex(n: String, unit: Int, id: Int, target: Int = GL_TEXTURE_2D) { glActiveTexture(GL_TEXTURE0 + unit); glBindTexture(target, id); i(n, unit) }
}

private class Target(val w: Int, val h: Int, half: Boolean, linear: Boolean = true) {
    val tex = IntArray(1); val fbo = IntArray(1)
    init {
        glGenTextures(1, tex, 0); glBindTexture(GL_TEXTURE_2D, tex[0])
        if (half) glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_HALF_FLOAT, null)
        else glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        clampTex(GL_TEXTURE_2D, linear)
        glGenFramebuffers(1, fbo, 0); glBindFramebuffer(GL_FRAMEBUFFER, fbo[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex[0], 0)
    }
    fun bind() { glBindFramebuffer(GL_FRAMEBUFFER, fbo[0]); glViewport(0, 0, w, h) }
    fun free() { glDeleteTextures(1, tex, 0); glDeleteFramebuffers(1, fbo, 0) }
}

private fun clampTex(t: Int, linear: Boolean) {
    val f = if (linear) GL_LINEAR else GL_NEAREST
    glTexParameteri(t, GL_TEXTURE_MIN_FILTER, f); glTexParameteri(t, GL_TEXTURE_MAG_FILTER, f)
    glTexParameteri(t, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(t, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
}

/** Where the scene comes from and how to stand it upright. */
class Source(val tex: Int, val external: Boolean, val matrix: FloatArray, val w: Int, val h: Int, val turn: Int = 0, val unmirror: Boolean = false)

class Pipeline {
    private val half: Boolean
    private val lensOes = Program(Shaders.lens(true)); private val lens2d = Program(Shaders.lens(false))
    private val readout = Program(Shaders.READOUT); private val glow = Program(Shaders.GLOW); private val lights = Program(Shaders.LIGHTS); private val streak = Program(Shaders.STREAK)
    private val sensor = Program(Shaders.SENSOR); private val develop = Program(Shaders.DEVELOP); private val finish = Program(Shaders.FINISH)
    private val dct = Program(Shaders.DCT); private val show = Program(Shaders.SHOW)
    private val ring = IntArray(1); private val ringFbo = IntArray(1)
    private var head = 0; private var have = 0
    var w = 0; private set
    var h = 0; private set
    private var a: Target? = null; private var b: Target? = null; private var out: Target? = null; private var spare: Target? = null
    private var g1: Target? = null; private var g2: Target? = null; private var spots: Target? = null; private var col: Target? = null
    private val stampTex = IntArray(1); private var stamp: Bitmap? = null
    private val vao = IntArray(1)

    init {
        val ext = glGetString(GL_EXTENSIONS) ?: ""
        half = "GL_EXT_color_buffer_half_float" in ext || "GL_EXT_color_buffer_float" in ext
        glGenVertexArrays(1, vao, 0); glBindVertexArray(vao[0])
        glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glPixelStorei(GL_PACK_ALIGNMENT, 4)
    }

    fun size(w: Int, h: Int) {
        if (w == this.w && h == this.h) return
        free(); this.w = w; this.h = h
        glGenTextures(1, ring, 0); glBindTexture(GL_TEXTURE_2D_ARRAY, ring[0])
        glTexStorage3D(GL_TEXTURE_2D_ARRAY, 1, GL_RGBA8, w, h, LAYERS); clampTex(GL_TEXTURE_2D_ARRAY, false)
        glGenFramebuffers(1, ringFbo, 0)
        a = Target(w, h, half); b = Target(w, h, half); out = Target(w, h, false); spare = Target(w, h, half)
        g1 = Target(max(w / 6, 16), max(h / 6, 16), half); g2 = Target(g1!!.w, g1!!.h, half); spots = Target(max(w / 4, 16), 160, half); col = Target(max(w / 4, 16), 160, half)
        forget()
    }

    /** Drops earlier frames, for example after switching cameras. */
    fun forget() { have = 0; head = 0 }

    private fun matrix(s: Source, w: Int, h: Int): FloatArray {
        val odd = s.turn % 2 != 0
        val fw = if (odd) h else w; val fh = if (odd) w else h
        val k = min(s.w.toFloat() / fw, s.h.toFloat() / fh)
        val m = s.matrix.clone()
        android.opengl.Matrix.translateM(m, 0, .5f, .5f, 0f)
        android.opengl.Matrix.scaleM(m, 0, (if (s.unmirror) -1f else 1f) / s.w, 1f / s.h, 1f)
        android.opengl.Matrix.rotateM(m, 0, s.turn * 90f, 0f, 0f, 1f)
        android.opengl.Matrix.scaleM(m, 0, w * k, h * k, 1f)
        android.opengl.Matrix.translateM(m, 0, -.5f, -.5f, 0f)
        return m
    }

    private fun lensPass(s: Source, w: Int, h: Int, c: Camera?) {
        val p = if (s.external) lensOes else lens2d
        glUseProgram(p.id)
        p.tex("uTex", 0, s.tex, if (s.external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D)
        glUniform2f(p.loc("uSize"), w.toFloat(), h.toFloat())
        glUniformMatrix4fv(p.loc("uM"), 1, false, matrix(s, w, h), 0)
        p.b("uClean", c == null)
        p.f("uBlur", c?.get(Knob.BLUR) ?: 0f); p.f("uDistort", c?.get(Knob.DISTORT) ?: 0f); p.f("uFringe", c?.get(Knob.FRINGE) ?: 0f)
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    /** Exposes one frame onto the sensor. Call this for every source frame, even ones that are not developed. */
    fun expose(s: Source, c: Camera) {
        head = (head + 1) % LAYERS; have = min(have + 1, LAYERS)
        glBindFramebuffer(GL_FRAMEBUFFER, ringFbo[0])
        glFramebufferTextureLayer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, ring[0], 0, head)
        glViewport(0, 0, w, h)
        lensPass(s, w, h, c)
    }

    private fun run(p: Program, t: Target, src: Target?, setup: Program.() -> Unit = {}) {
        glUseProgram(p.id)
        if (src != null) p.tex("uTex", 0, src.tex[0])
        glUniform2f(p.loc("uSize"), t.w.toFloat(), t.h.toFloat())
        p.setup(); t.bind(); glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    /** Runs the exposed frames through the rest of the camera. The picture ends up in the output texture. */
    fun develop(c: Camera, time: Float, seed: Int = Random.nextInt(), flash: Boolean = false, zoom: Float = 1f, stamp: Bitmap? = null) {
        val a = a!!; val b = b!!; val g1 = g1!!; val g2 = g2!!; val spare = spare!!; val out = out!!
        run(readout, a, null) {
            tex("uRing", 0, ring[0], GL_TEXTURE_2D_ARRAY); i("uHead", head); i("uHave", have); i("uLayers", LAYERS)
            f("uJello", c[Knob.JELLO]); f("uGhost", c[Knob.GHOST]); f("uInterlace", c[Knob.INTERLACE])
        }
        run(glow, g2, a) { b("uFirst", true); glUniform2f(loc("uDir"), 1f / g2.w, 0f) }
        run(glow, g1, g2) { b("uFirst", false); glUniform2f(loc("uDir"), 0f, 1f / g1.h) }
        if (c[Knob.SMEAR] > 0f) {
            run(lights, spots!!, a) { f("uAspect", h.toFloat() / w) }
            run(streak, col!!, spots)
        }
        // Slow, wandering auto white balance.
        val d = c[Knob.WB_DRIFT] * .16f
        val wander = sin(time * .7f) * .6f + sin(time * 1.9f + 1f) * .4f
        run(sensor, b, a) {
            tex("uGlow", 1, g1.tex[0]); tex("uStreak", 2, col!!.tex[0]); u("uSeed", seed); f("uTime", time)
            glUniform3f(loc("uWb"), 1f + d * wander, 1f + d * .4f * sin(time * 1.1f + 2f), 1f - d * wander)
            f("uExposure", c[Knob.EXPOSURE]); f("uClip", c[Knob.CLIP]); f("uBloom", c[Knob.BLOOM]); f("uSmear", c[Knob.SMEAR])
            f("uSmudge", c[Knob.SMUDGE]); f("uVignette", c[Knob.VIGNETTE]); f("uFlash", if (flash) max(c[Knob.FLASH_FALLOFF], .01f) else 0f)
            f("uNoise", c[Knob.NOISE] * if (flash) .6f else 1f); f("uBanding", c[Knob.BANDING]); f("uHot", c[Knob.HOT_PIXELS])
        }
        run(develop, a, b) {
            u("uSeed", seed); i("uTone", c.tone.ordinal); f("uMosaic", c[Knob.MOSAIC]); f("uBlotch", c[Knob.BLOTCH])
            f("uSaturation", c[Knob.SATURATION]); f("uWarmth", c[Knob.WARMTH]); f("uTint", c[Knob.TINT]); f("uContrast", c[Knob.CONTRAST])
        }
        // Without half-float targets there is nowhere to keep signed coefficients, so very old GPUs skip the blocks.
        val jpeg = c[Knob.JPEG] > .01f && half
        run(finish, if (jpeg) b else out, a) {
            u("uSeed", seed); i("uTone", c.tone.ordinal); f("uZoom", zoom); f("uTime", time)
            f("uSharpen", c[Knob.SHARPEN]); f("uChroma", c[Knob.CHROMA]); f("uLevels", c[Knob.LEVELS])
            f("uInterlace", c[Knob.INTERLACE]); f("uTape", c[Knob.TAPE])
            placeStamp(this, stamp)
        }
        if (jpeg) {
            val chain = listOf(b, a, spare, a, out)
            for (step in 0..3) run(dct, chain[step + 1], chain[step]) { i("uStep", step); f("uJpeg", c[Knob.JPEG]) }
        }
    }

    private fun placeStamp(p: Program, s: Bitmap?) {
        if (stampTex[0] == 0) { glGenTextures(1, stampTex, 0) }
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, stampTex[0]); p.i("uStamp", 3)
        if (s == null) { glUniform4f(p.loc("uStampRect"), 0f, 0f, 0f, 0f); return }
        if (s !== stamp) { GLUtils.texImage2D(GL_TEXTURE_2D, 0, s, 0); clampTex(GL_TEXTURE_2D, false); stamp = s }
        // Whole-pixel scale so the segments stay crisp.
        val k = max(1, min(w, h) / 220).toFloat()
        val sw = s.width * k; val sh = s.height * k; val gap = 6f * k
        glUniform4f(p.loc("uStampRect"), (w - sw - gap) / w, gap / h, sw / w, sh / h)
    }

    /** Draws the developed picture to whatever surface is current. */
    fun show(vw: Int, vh: Int, turn: Int = 0, flip: Boolean = false) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, vw, vh)
        glUseProgram(show.id); show.tex("uTex", 0, out!!.tex[0])
        // Enlarged small pictures keep hard pixels, shrunk ones are smoothed.
        val f = if (min(vw, vh) >= min(w, h) * 1.8f) GL_NEAREST else GL_LINEAR
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, f); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, f)
        show.i("uTurn", turn); show.b("uFlip", flip)
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    fun picture(): Bitmap = read(out!!)

    /** The same framing with no simulation, kept so a photo can be developed again later. */
    fun negative(s: Source, w: Int, h: Int): Bitmap {
        val t = Target(w, h, false); t.bind(); lensPass(s, w, h, null)
        return read(t).also { t.free() }
    }

    private fun read(t: Target): Bitmap {
        t.bind()
        val buf = ByteBuffer.allocateDirect(t.w * t.h * 4).order(ByteOrder.nativeOrder())
        glReadPixels(0, 0, t.w, t.h, GL_RGBA, GL_UNSIGNED_BYTE, buf); buf.rewind()
        val up = Bitmap.createBitmap(t.w, t.h, Bitmap.Config.ARGB_8888); up.copyPixelsFromBuffer(buf)
        return Bitmap.createBitmap(up, 0, 0, t.w, t.h, Matrix().apply { setScale(1f, -1f) }, false)
    }

    private fun free() {
        if (w == 0) return
        listOf(a, b, out, spare, g1, g2, spots, col).forEach { it?.free() }
        glDeleteTextures(1, ring, 0); glDeleteFramebuffers(1, ringFbo, 0)
    }

    companion object {
        private const val LAYERS = 5
        /** Bitmaps are uploaded top row first, so their matrix flips vertically. */
        val BITMAP_MATRIX = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)

        fun upload(b: Bitmap): Int {
            val t = IntArray(1); glGenTextures(1, t, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t[0])
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0); clampTex(GL_TEXTURE_2D, true)
            glGenerateMipmap(GL_TEXTURE_2D); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
            return t[0]
        }
    }
}

/** Develops still pictures off screen, one at a time. */
object Darkroom {
    private val thread = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "darkroom") }
    private var egl: Egl? = null; private var pipe: Pipeline? = null

    /** Blocking. [turn] is in quarter turns, [shape] null keeps the picture's own proportions. */
    fun develop(src: Bitmap, c: Camera, shape: Shape?, turn: Int = 0, stamp: Bitmap? = null, seed: Int = 1): Bitmap = thread.submit<Bitmap> {
        if (egl == null) egl = Egl()
        val p = pipe ?: Pipeline().also { pipe = it }
        val soft = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        val tex = Pipeline.upload(soft)
        try {
            val (w, h) = shape?.size(c.lines) ?: natural(src.width, src.height, c.lines, turn)
            p.size(w, h); p.forget()
            p.expose(Source(tex, false, Pipeline.BITMAP_MATRIX, src.width, src.height, turn), c)
            p.develop(c, time = (seed and 1023) * .37f, seed = seed, stamp = stamp)
            p.picture()
        } finally { glDeleteTextures(1, intArrayOf(tex), 0) }
    }.get()

    fun natural(sw: Int, sh: Int, lines: Int, turn: Int): Pair<Int, Int> {
        val w = if (turn % 2 == 0) sw else sh; val h = if (turn % 2 == 0) sh else sw
        fun r(x: Float) = (round(x / 16f).toInt() * 16).coerceIn(16, 2400)
        val s = r(lines.toFloat())
        return if (w <= h) s to r(s.toFloat() * h / w) else r(s.toFloat() * w / h) to s
    }
}
