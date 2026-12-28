// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.*
import android.net.Uri
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.*

/** H.264 + AAC into an MP4. Video arrives through [surface], audio through [pcm]. */
class MovieWriter(fd: FileDescriptor, val w: Int, val h: Int, fps: Int, private val rate: Int?) {
    private class Chunk(val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val video: MediaCodec = MediaCodec.createEncoderByType("video/avc")
    private val audio: MediaCodec? = rate?.let { MediaCodec.createEncoderByType("audio/mp4a-latm") }
    val surface: Surface
    private val lock = Any()
    private var vTrack = -1; private var aTrack = -1; private var started = false
    private val waitingV = ArrayDeque<Chunk>(); private val waitingA = ArrayDeque<Chunk>()
    private var frames = 0
    private val drainer: Thread
    @Volatile private var failure: Throwable? = null

    init {
        val f = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            // Noise is expensive to encode; skimping here would smear the very thing we are drawing.
            setInteger(MediaFormat.KEY_BIT_RATE, (w * h * max(fps, 12) * .28f).toInt().coerceIn(2_500_000, 20_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        video.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = video.createInputSurface(); video.start()
        audio?.apply {
            configure(MediaFormat.createAudioFormat("audio/mp4a-latm", rate!!, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 96_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start()
        }
        drainer = Thread({ runCatching { drain(video, true) }.onFailure { failure = it } }, "movie").apply { start() }
    }

    /** Pulls encoded data out of [c] until it ends, or until it has nothing more right now when [wait] is off. */
    private fun drain(c: MediaCodec, wait: Boolean) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val i = c.dequeueOutputBuffer(info, if (wait) 20_000 else 0)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (wait) continue else return }
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) synchronized(lock) {
                val t = muxer.addTrack(c.outputFormat)
                if (c === video) vTrack = t else aTrack = t
                if (vTrack >= 0 && (audio == null || aTrack >= 0)) { muxer.start(); started = true }
            }
            if (i < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val src = c.getOutputBuffer(i)!!
                src.position(info.offset); src.limit(info.offset + info.size)
                val copy = ByteBuffer.allocate(info.size).apply { put(src); flip() }
                val meta = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                synchronized(lock) { (if (c === video) waitingV else waitingA) += Chunk(copy, meta); flush() }
            }
            c.releaseOutputBuffer(i, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    /** Writes both tracks in time order so players do not have to seek around. */
    private fun flush() {
        if (!started) return
        while (waitingV.isNotEmpty()) {
            val v = waitingV.removeFirst()
            while (waitingA.isNotEmpty() && waitingA.first().info.presentationTimeUs <= v.info.presentationTimeUs)
                waitingA.removeFirst().let { muxer.writeSampleData(aTrack, it.data, it.info) }
            muxer.writeSampleData(vTrack, v.data, v.info); frames++
        }
    }

    fun pcm(s: ShortArray, n: Int, ptsUs: Long) {
        val a = audio ?: return
        var at = 0
        while (at < n) {
            val i = a.dequeueInputBuffer(20_000)
            if (i >= 0) {
                val b = a.getInputBuffer(i)!!; b.clear()
                val k = min(n - at, b.remaining() / 2)
                b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(s, at, k)
                a.queueInputBuffer(i, 0, k * 2, ptsUs + at * 1_000_000L / rate!!, 0); at += k
            }
            drain(a, false)
        }
    }

    fun endAudio() {
        val a = audio ?: return
        while (true) {
            val i = a.dequeueInputBuffer(20_000)
            if (i >= 0) { a.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }
            drain(a, false)
        }
        drain(a, true)
    }

    /** Returns true when a playable file was written. Call [endAudio] first when there is audio. */
    fun finish(): Boolean {
        runCatching { video.signalEndOfInputStream(); drainer.join(8000) }
        val ok = synchronized(lock) {
            runCatching {
                flush()
                while (started && waitingA.isNotEmpty()) waitingA.removeFirst().let { muxer.writeSampleData(aTrack, it.data, it.info) }
                if (started) muxer.stop()
            }.isSuccess && started && frames > 0 && failure == null
        }
        runCatching { muxer.release() }
        for (c in listOfNotNull(video, audio)) { runCatching { c.stop() }; c.release() }
        surface.release()
        return ok
    }

    companion object {
        /** Tiny pictures are enlarged by whole steps: many encoders refuse them and many apps blur them. */
        fun scaleFor(w: Int, h: Int) = max(1, ceil(480f / min(w, h)).toInt())
    }
}

/** Records the microphone through the bad-microphone filter. */
class Mic(private val out: MovieWriter, amount: Float, private val startNs: Long) {
    @Volatile private var on = true
    private val fx = LoFi(RATE, amount)

    @SuppressLint("MissingPermission")
    private val thread = Thread({
        val size = max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }
            .getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        runCatching { rec?.startRecording() }
        val buf = ShortArray(1024); val base = (System.nanoTime() - startNs) / 1000; var total = 0L
        while (on) {
            var n = rec?.read(buf, 0, buf.size) ?: 0
            // If another app holds the microphone, keep the track alive with silence.
            if (n <= 0) { buf.fill(0); n = buf.size; Thread.sleep(n * 1000L / RATE) }
            fx.process(buf, n); out.pcm(buf, n, base + total * 1_000_000 / RATE); total += n
        }
        runCatching { rec?.stop() }; rec?.release(); out.endAudio()
    }, "mic").apply { start() }

    fun stop() { on = false; thread.join(3000) }
    companion object { const val RATE = 44100 }
}

/** Runs an existing video through a camera. */
class Transcoder(private val ctx: Context) {
    @Volatile var cancelled = false

    fun run(input: Uri, c: Camera, shape: Shape?, turn: Int, fd: FileDescriptor, onProgress: (Float) -> Unit): Boolean {
        val ex = MediaExtractor().apply { setDataSource(ctx, input, null) }
        fun track(kind: String) = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith(kind) }
        val vt = track("video/") ?: error("No video in this file")
        val fmt = ex.getTrackFormat(vt)
        fun num(k: String, d: Int) = if (fmt.containsKey(k)) fmt.getInteger(k) else d
        val vw = if (fmt.containsKey("crop-right")) num("crop-right", 0) - num("crop-left", 0) + 1 else num(MediaFormat.KEY_WIDTH, 0)
        val vh = if (fmt.containsKey("crop-bottom")) num("crop-bottom", 0) - num("crop-top", 0) + 1 else num(MediaFormat.KEY_HEIGHT, 0)
        val turns = (num(MediaFormat.KEY_ROTATION, 0) / 90 + turn) % 4
        val length = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 1L
        val (w, h) = shape?.size(c.lines) ?: Darkroom.natural(vw, vh, c.lines, turns)
        val k = MovieWriter.scaleFor(w, h)

        val at = track("audio/")
        val rate = at?.let { ex.getTrackFormat(it).getInteger(MediaFormat.KEY_SAMPLE_RATE) }?.takeIf { it in 8000..48000 }
        val out = MovieWriter(fd, w * k, h * k, c.fps, rate)
        val frameThread = HandlerThread("frames").apply { start() }
        val egl = Egl(); val win = egl.window(out.surface)!!
        val tex = IntArray(1); GLES30.glGenTextures(1, tex, 0)
        val st = SurfaceTexture(tex[0]); val ready = Semaphore(0)
        st.setOnFrameAvailableListener({ ready.release() }, Handler(frameThread.looper))
        val sink = Surface(st)
        var dec: MediaCodec? = null
        var fine = false
        try {
            if (rate != null) sound(ex, at!!, rate, c, out)
            ex.selectTrack(vt); ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            fmt.setInteger(MediaFormat.KEY_ROTATION, 0)
            val d = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!).also { dec = it }
            d.configure(fmt, sink, null, 0); d.start()
            val pipe = Pipeline().apply { size(w, h) }
            val info = MediaCodec.BufferInfo(); val m = FloatArray(16)
            var fed = false; var due = 0L; var first = -1L
            while (!cancelled) {
                if (!fed) d.dequeueInputBuffer(5000).let { i ->
                    if (i >= 0) {
                        val n = ex.readSampleData(d.getInputBuffer(i)!!, 0)
                        if (n < 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                        else { d.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val i = d.dequeueOutputBuffer(info, 5000)
                if (i < 0) continue
                val draw = info.size > 0
                d.releaseOutputBuffer(i, draw)
                if (draw && ready.tryAcquire(2, TimeUnit.SECONDS)) {
                    st.updateTexImage(); st.getTransformMatrix(m)
                    if (first < 0) { first = info.presentationTimeUs; due = first }
                    pipe.expose(Source(tex[0], true, m, vw, vh, turns), c)
                    if (info.presentationTimeUs >= due) {
                        due = max(due + 1_000_000L / c.fps, info.presentationTimeUs - 1_000_000L / c.fps)
                        pipe.develop(c, info.presentationTimeUs / 1e6f)
                        egl.use(win); pipe.show(w * k, h * k); egl.stampTime(win, info.presentationTimeUs * 1000); egl.swap(win); egl.rest()
                        onProgress((info.presentationTimeUs.toFloat() / length).coerceIn(0f, 1f))
                    }
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { fine = true; break }
            }
        } finally {
            runCatching { dec?.stop() }; dec?.release(); ex.release()
            fine = out.finish() && fine
            sink.release(); st.release(); egl.drop(win); egl.release(); frameThread.quitSafely()
        }
        return fine && !cancelled
    }

    private fun sound(ex: MediaExtractor, track: Int, rate: Int, c: Camera, out: MovieWriter) {
        ex.selectTrack(track)
        val f = ex.getTrackFormat(track)
        val d = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
        try {
            d.configure(f, null, null, 0); d.start()
            val info = MediaCodec.BufferInfo(); val fx = LoFi(rate, c[Knob.MIC]); var fed = false
            var channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
            while (!cancelled) {
                if (!fed) d.dequeueInputBuffer(2000).let { i ->
                    if (i >= 0) {
                        val n = ex.readSampleData(d.getInputBuffer(i)!!, 0)
                        if (n < 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                        else { d.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val i = d.dequeueOutputBuffer(info, 2000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) d.outputFormat.let {
                    channels = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = it.containsKey(MediaFormat.KEY_PCM_ENCODING) && it.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (i < 0) continue
                if (info.size > 0) {
                    val b = d.getOutputBuffer(i)!!.apply { position(info.offset); limit(info.offset + info.size) }.slice().order(java.nio.ByteOrder.nativeOrder())
                    val n = info.size / (if (float) 4 else 2) / channels
                    val mono = ShortArray(n) { s ->
                        var x = 0f
                        for (ch in 0 until channels) x += if (float) b.getFloat((s * channels + ch) * 4) * 32767f else b.getShort((s * channels + ch) * 2).toFloat()
                        (x / channels).coerceIn(-32768f, 32767f).toInt().toShort()
                    }
                    fx.process(mono); out.pcm(mono, n, max(0, info.presentationTimeUs))
                }
                d.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally { runCatching { d.stop() }; d.release(); ex.unselectTrack(track); out.endAudio() }
    }
}
