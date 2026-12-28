// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import kotlin.math.*

class Shot(val picture: Bitmap, val negative: Bitmap?)

/** Owns the GL thread that sits between the phone's camera and the screen. Public calls are safe from any thread. */
class Live {
    private val thread = HandlerThread("live").apply { start() }
    private val gl = Handler(thread.looper)
    private var egl: Egl? = null; private var pipe: Pipeline? = null
    private var tex = IntArray(1); private var input: SurfaceTexture? = null
    private var screen: EGLSurface? = null; private var sw = 0; private var sh = 0
    private var cw = 0; private var ch = 0
    private var due = 0L; private val matrix = FloatArray(16)

    @Volatile var camera: Camera = Cameras.builtIn[0]
        set(v) { val new = v.id != field.id; field = v; if (new) gl.post { pipe?.forget() } }
    @Volatile var shape = Shape.TALL
    /** Device rotation in quarter turns clockwise. */
    @Volatile var turn = 0
    @Volatile var zoom = 1f
    @Volatile var unmirror = false
    @Volatile var stamp: Bitmap? = null
    @Volatile var onError: (Throwable) -> Unit = {}

    private class Ask(val flash: Boolean, val negative: Boolean, val done: (Shot) -> Unit)
    private val asks = ArrayDeque<Ask>()

    private var movie: MovieWriter? = null; private var movieWin: EGLSurface? = null; private var mic: Mic? = null
    private var movieStart = 0L; private var heldTurn = 0; private var heldShape = Shape.TALL; private var heldCam: Camera? = null

    init { post { egl = Egl(); pipe = Pipeline(); GLES30.glGenTextures(1, tex, 0) } }

    private fun post(f: () -> Unit) { gl.post { try { f() } catch (e: Throwable) { Log.e("Crumbcam", "live", e); onError(e) } } }

    /** Gives the camera a place to draw. [rotation] is what CameraX says is needed to stand the buffer upright. */
    fun source(w: Int, h: Int, rotation: Int, ready: (Surface) -> Unit) = post {
        input?.release()
        val st = SurfaceTexture(tex[0]).also { input = it }
        st.setDefaultBufferSize(w, h)
        if (rotation % 180 == 0) { cw = w; ch = h } else { cw = h; ch = w }
        pipe?.forget()
        st.setOnFrameAvailableListener({ if (it === input) try { frame(it) } catch (e: Throwable) { Log.e("Crumbcam", "frame", e); onError(e) } }, gl)
        ready(Surface(st))
    }

    fun screen(s: Surface?, w: Int, h: Int) = post {
        screen?.let { egl!!.drop(it) }
        screen = s?.let { egl!!.window(it) }; sw = w; sh = h
    }

    /** Blocks until the GL thread has let go of the preview surface. */
    fun dropScreen() {
        val l = java.util.concurrent.CountDownLatch(1)
        gl.post { screen?.let { egl!!.drop(it) }; screen = null; l.countDown() }
        l.await(1, java.util.concurrent.TimeUnit.SECONDS)
    }

    fun shoot(flash: Boolean, negative: Boolean, done: (Shot) -> Unit) = post { asks += Ask(flash, negative, done) }

    fun record(make: (w: Int, h: Int, fps: Int) -> MovieWriter, sound: Boolean, started: () -> Unit) = post {
        heldTurn = turn; heldShape = shape; heldCam = camera
        val (w, h) = frameSize(); val k = MovieWriter.scaleFor(w, h)
        val m = make(w * k, h * k, camera.fps)
        movieWin = egl!!.window(m.surface) ?: error("The video encoder gave no surface")
        movieStart = System.nanoTime(); movie = m
        if (sound) mic = Mic(m, camera[Knob.MIC], movieStart)
        started()
    }

    fun stopRecording(done: (Boolean) -> Unit) = post {
        val m = movie ?: return@post done(false)
        movie = null; heldCam = null
        movieWin?.let { egl!!.drop(it) }; movieWin = null
        val sound = mic; mic = null
        Thread { sound?.stop(); done(m.finish()) }.start()
    }

    private fun frameSize(): Pair<Int, Int> {
        val rec = heldCam != null
        val (w, h) = (if (rec) heldShape else shape).size((heldCam ?: camera).lines)
        return if ((if (rec) heldTurn else turn) % 2 == 0) w to h else h to w
    }

    private fun frame(st: SurfaceTexture) {
        egl!!.rest(); st.updateTexImage(); st.getTransformMatrix(matrix)
        val c = heldCam ?: camera; val p = pipe!!
        val t = if (heldCam != null) heldTurn else turn
        val (w, h) = frameSize(); p.size(w, h)
        val src = Source(tex[0], true, matrix, cw, ch, t, unmirror)
        p.expose(src, c)
        val now = System.nanoTime(); val gap = 1_000_000_000L / c.fps
        val ask = asks.removeFirstOrNull()
        if (ask == null && now < due - gap / 8) return
        due = max(due + gap, now - gap / 2)
        p.develop(c, (now / 1_000_000 % 1_000_000) / 1000f, flash = ask?.flash == true, zoom = zoom, stamp = stamp)
        screen?.let { s -> egl!!.use(s); p.show(sw, sh, t, unmirror); egl!!.swap(s) }
        val m = movie; val mw = movieWin
        if (m != null && mw != null) { egl!!.use(mw); p.show(m.w, m.h); egl!!.stampTime(mw, now - movieStart); egl!!.swap(mw) }
        egl!!.rest()
        if (ask != null) {
            val (nw, nh) = shape.size(1200).let { if (t % 2 == 0) it else it.second to it.first }
            ask.done(Shot(p.picture(), if (ask.negative) p.negative(src, nw, nh) else null))
        }
    }

    fun release() { gl.post { input?.release(); screen?.let { egl?.drop(it) }; egl?.release(); thread.quitSafely() } }
}
