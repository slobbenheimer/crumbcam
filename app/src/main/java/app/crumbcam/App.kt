// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.*

enum class Mode(val label: String) { PHOTO("Photo"), VIDEO("Video"), LOOP("Loop"), STRIP("Strip"), DOUBLE("Double") }
enum class Screen { SHOOT, GALLERY, VIEWER, EDIT, SETTINGS }

/** Something being developed after the fact: imported pictures, one video, or a kept negative. */
class Job(val uris: List<Uri>, val video: Boolean, val negative: File? = null, val taken: Long? = null)

class App(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("crumb", Context.MODE_PRIVATE)
    val store = Store(app)
    val live = Live()

    private inner class Pref<T>(val key: String, first: T, val put: (T) -> Unit = {}) : MutableState<T> {
        private val s = mutableStateOf(first)
        override var value: T
            get() = s.value
            set(v) { s.value = v; prefs.edit().apply { when (v) { is Boolean -> putBoolean(key, v); is Int -> putInt(key, v); is String -> putString(key, v) } }.apply(); put(v) }
        override fun component1() = value
        override fun component2(): (T) -> Unit = { value = it }
    }
    private fun flag(k: String, d: Boolean) = Pref(k, prefs.getBoolean(k, d))
    private fun num(k: String, d: Int) = Pref(k, prefs.getInt(k, d))

    var sound by flag("sound", true)
    var buzz by flag("buzz", true)
    var volumeKeys by flag("volumeKeys", true)
    var keepNegatives by flag("keepNegatives", true)
    var mirrorSelfies by flag("mirrorSelfies", false)
    var crunchyZoom by flag("crunchyZoom", true)
    var grid by flag("grid", false)
    var videoSound by flag("videoSound", true)
    var stampOn by flag("stampOn", false)
    var stampStyle by num("stampStyle", 0)
    var stampColor by num("stampColor", 0xFF9A3C)
    var scale by num("scale", 2)
    var flash by flag("flash", false)
    var timer by num("timer", 0)
    private var shapeAt by num("shape", 0)
    var shape: Shape
        get() = Shape.entries.getOrElse(shapeAt) { Shape.TALL }
        set(v) { shapeAt = v.ordinal; live.shape = v }

    private var mineText by Pref("mine", prefs.getString("mine", "")!!)
    val mine: List<Camera> get() = mineText.lines().mapNotNull { l -> l.split("\t").takeIf { it.size == 2 }?.let { Recipe.read(it[1], it[0]) } }
    val cameras get() = mine + Cameras.builtIn
    private var cameraId by Pref("camera", prefs.getString("camera", "pebble")!!)
    var camera by mutableStateOf(Cameras.find(cameraId, mine)); private set

    var screen by mutableStateOf(Screen.SHOOT)
    var mode by mutableStateOf(Mode.PHOTO)
    var front by mutableStateOf(false)
    var zoom by mutableFloatStateOf(1f)
    var tuning by mutableStateOf(false)
    var countdown by mutableIntStateOf(0); private set
    var busy by mutableStateOf(false); private set
    var recordingSince by mutableStateOf<Long?>(null); private set
    var screenFlash by mutableStateOf(false); private set
    var stripCount by mutableIntStateOf(0); private set
    var held by mutableStateOf<Bitmap?>(null)
    var blink by mutableIntStateOf(0); private set
    var message by mutableStateOf<String?>(null)
    var items by mutableStateOf<List<Item>>(emptyList()); private set
    var viewing by mutableIntStateOf(0)
    var job by mutableStateOf<Job?>(null)
    var progress by mutableStateOf<Float?>(null); private set
    /** Set when another app asked us for a photo. */
    var captureFor by mutableStateOf<((Bitmap) -> Unit)?>(null)
    var torch: (Boolean) -> Unit = {}
    private var open: Store.OpenVideo? = null
    private var transcoder: Transcoder? = null
    private var shooting: Job2? = null

    init {
        live.camera = camera; live.shape = shape
        live.onError = { e -> viewModelScope.launch { message = "The camera picture stopped: ${e.message}" } }
        reload(); refreshStamp()
    }

    fun pick(c: Camera) { camera = c; cameraId = c.id; live.camera = c }
    /** Live knob changes. They last until another camera is picked or the recipe is saved. */
    fun tweak(c: Camera) { camera = c; live.camera = c }
    val tweaked get() = camera != Cameras.find(camera.id, mine)
    fun reset() = pick(Cameras.find(camera.id, mine))

    private fun writeMine(l: List<Camera>) { mineText = l.joinToString("\n") { it.id + "\t" + Recipe.write(it) } }
    fun saveRecipe(name: String) {
        val c = camera.copy(id = "my-" + System.currentTimeMillis(), name = name.replace(Regex("[|\\t\\n]"), " ").trim().take(24).ifEmpty { "Mine" }, year = "Yours", blurb = "Your own recipe")
        writeMine(listOf(c) + mine); pick(Cameras.find(c.id, mine))
    }
    fun updateRecipe() { val c = camera; writeMine(mine.map { if (it.id == c.id) c else it }); pick(Cameras.find(c.id, mine)) }
    fun deleteRecipe() { val id = camera.id; writeMine(mine.filter { it.id != id }); pick(Cameras.builtIn[0]) }
    fun importRecipe(text: String): Boolean {
        val c = Recipe.read(text, "my-" + System.currentTimeMillis()) ?: return false
        writeMine(listOf(c) + mine); pick(c); return true
    }

    fun refreshStamp(at: Long = System.currentTimeMillis()): Bitmap? =
        (if (stampOn) Stamp.make(at, StampStyle.entries.getOrElse(stampStyle) { StampStyle.DAY }, stampColor) else null).also { live.stamp = it }

    fun changeZoom(z: Float) { zoom = z.coerceIn(1f, 8f) }

    fun reload() { viewModelScope.launch { items = withContext(Dispatchers.IO) { runCatching { store.items() }.getOrDefault(emptyList()) } } }

    private suspend fun shot(flash: Boolean, negative: Boolean): Shot = suspendCancellableCoroutine { k -> live.shoot(flash, negative) { if (k.isActive) k.resume(it) } }

    private suspend fun count(seconds: Int) {
        for (s in seconds downTo 1) { countdown = s; if (sound) Beeps.tick(); delay(1000) }
        countdown = 0
    }

    private fun click() {
        blink++
        if (sound) Beeps.shutter(camera.shell)
        if (buzz) getApplication<Application>().getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    /** Lights the LED, or the screen for selfies, then takes the shot while it is on. */
    private suspend fun lit(negative: Boolean): Shot {
        if (!flash) return shot(false, negative).also { click() }
        try {
            if (front) screenFlash = true else torch(true)
            delay(if (front) 550 else 420)
            return withTimeout(4000) { shot(true, negative) }.also { click() }
        } finally { screenFlash = false; torch(false) }
    }

    fun shutter() {
        if (recordingSince != null) return stopVideo()
        if (shooting?.isActive == true) { if (countdown > 0) { shooting?.cancel(); countdown = 0; stripCount = 0 }; return }
        if (screen != Screen.SHOOT) return
        shooting = viewModelScope.launch {
            try {
                refreshStamp()
                count(timer)
                when (if (captureFor != null) Mode.PHOTO else mode) {
                    Mode.PHOTO -> photo()
                    Mode.VIDEO -> startVideo()
                    Mode.LOOP -> loop()
                    Mode.STRIP -> strip()
                    Mode.DOUBLE -> double()
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { message = "That one did not save: ${e.message}" }
            finally { busy = false; stripCount = 0; countdown = 0 }
        }
    }

    private suspend fun photo() {
        val reply = captureFor
        val s = withTimeout(8000) { lit(keepNegatives && reply == null) }
        if (reply != null) { reply(Store.enlarge(s.picture, scale)); return }
        val c = camera; val k = scale
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { store.photo(s.picture, c, exportScale(s.picture, k), s.negative) }.onFailure { message = "That one did not save: ${it.message}" }
            withContext(Dispatchers.Main) { reload() }
        }
    }

    /** Big sensors do not need enlarging. */
    private fun exportScale(b: Bitmap, k: Int) = if (min(b.width, b.height) >= 900) 1 else k

    fun burst() {
        if (shooting?.isActive == true || mode != Mode.PHOTO || captureFor != null) return
        shooting = viewModelScope.launch {
            try { while (isActive) { photo(); delay(90) } } catch (e: TimeoutCancellationException) { message = "The camera is not ready yet" }
        }
    }
    fun endBurst() { shooting?.cancel() }

    private suspend fun loop() {
        val c = camera; val step = max(110L, 1000L / c.fps)
        busy = true; click()
        val frames = ArrayList<Bitmap>()
        repeat(14) {
            val b = withTimeout(8000) { shot(false, false) }.picture
            val k = 480f / min(b.width, b.height)
            frames += if (k < 1) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else Store.enlarge(b, max(1, k.toInt()))
            delay(max(0, step - 1000L / c.fps))
        }
        withContext(Dispatchers.IO) { store.gif(frames + frames.reversed().drop(1).dropLast(1), step.toInt()) }
        reload()
    }

    private suspend fun strip() {
        val shots = ArrayList<Bitmap>()
        for (i in 1..4) { stripCount = i; if (i > 1 || timer == 0) count(2); shots += withTimeout(8000) { lit(false) }.picture }
        busy = true
        val c = camera; val k = exportScale(shots[0], scale)
        withContext(Dispatchers.IO) { store.photo(Decor.strip(shots), c, k, null) }
        reload()
    }

    private suspend fun double() {
        val b = withTimeout(8000) { lit(false) }.picture
        val a = held
        if (a == null) { held = b; return }
        held = null
        val c = camera; val k = exportScale(b, scale)
        withContext(Dispatchers.IO) { store.photo(Decor.double(a, b), c, k, null) }
        reload()
    }

    var micAllowed = false
    private fun startVideo() {
        val o = store.OpenVideo(); open = o
        val withSound = videoSound && micAllowed
        if (sound) Beeps.tick()
        if (flash && !front) torch(true)
        live.record({ w, h, fps -> MovieWriter(o.fd, w, h, fps, if (withSound) Mic.RATE else null) }, withSound) {
            viewModelScope.launch { recordingSince = System.currentTimeMillis() }
        }
    }

    fun stopVideo() {
        if (recordingSince == null) return
        recordingSince = null; busy = true; torch(false)
        live.stopRecording { ok ->
            val u = open?.close(ok); open = null
            viewModelScope.launch { busy = false; if (u == null) message = "That clip was too short to save"; reload(); if (sound) Beeps.tick() }
        }
    }

    fun edit(j: Job) { job = j; screen = Screen.EDIT }
    fun develop(i: Item) = edit(Job(listOf(i.uri), i.isVideo, store.negative(i), i.taken))

    suspend fun source(j: Job, i: Int = 0): Bitmap = withContext(Dispatchers.IO) {
        when {
            j.negative != null -> BitmapFactory.decodeFile(j.negative.path)
            j.video -> MediaMetadataRetriever().use { r ->
                r.setDataSource(getApplication(), j.uris[0]); r.getFrameAtTime(0)?.copy(Bitmap.Config.ARGB_8888, false) ?: error("No picture in this video")
            }
            else -> store.load(j.uris[i])
        }
    }

    class Finish(val shape: Shape?, val turn: Int, val stamp: Boolean, val frame: Frame, val stickers: List<Placed>)

    private fun stampFor(on: Boolean, at: Long) = if (on) Stamp.make(at, StampStyle.entries.getOrElse(stampStyle) { StampStyle.DAY }, stampColor) else null
    fun taken(j: Job, i: Int = 0) = j.taken ?: store.takenAt(j.uris[i]) ?: System.currentTimeMillis()
    suspend fun preview(src: Bitmap, c: Camera, f: Finish, at: Long): Bitmap = withContext(Dispatchers.Default) { Darkroom.develop(src, c, f.shape, f.turn, stampFor(f.stamp, at)) }

    fun saveJob(j: Job, c: Camera, f: Finish) {
        viewModelScope.launch {
            progress = 0f
            var saved = 0
            withContext(Dispatchers.IO) {
                if (j.video) {
                    val t = Transcoder(getApplication()).also { transcoder = it }
                    val u = store.video { fd ->
                        runCatching { t.run(j.uris[0], c, f.shape, f.turn, fd) { progress = it } }.onFailure { android.util.Log.e("Crumbcam", "video", it) }.getOrDefault(false)
                    }
                    if (u != null) saved = 1
                } else j.uris.forEachIndexed { i, _ ->
                    if (progress != null) runCatching {
                        val src = source(j, i); val at = taken(j, i)
                        val b = Decor.apply(Darkroom.develop(src, c, f.shape, f.turn, stampFor(f.stamp, at), seed = i + 1), f.frame, f.stickers)
                        val neg = if (keepNegatives) src.let { s -> val k = 1600f / max(s.width, s.height); if (k < 1) Bitmap.createScaledBitmap(s, (s.width * k).toInt(), (s.height * k).toInt(), true) else s } else null
                        store.photo(b, c, exportScale(b, scale), neg, at); saved++
                    }.onFailure { android.util.Log.e("Crumbcam", "develop", it) }
                    if (progress != null) progress = (i + 1f) / j.uris.size
                }
            }
            val stopped = progress == null
            progress = null; transcoder = null
            message = when { stopped -> "Stopped"; saved == 0 -> "Could not convert that file"; saved == 1 -> "Saved to your gallery"; else -> "$saved photos saved to your gallery" }
            reload()
            if (saved > 0) { job = null; screen = Screen.GALLERY }
        }
    }
    fun cancelJob() { transcoder?.cancelled = true; progress = null }

    fun delete(i: Item) { viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { store.delete(i) } }; items = items - i; if (items.isEmpty()) screen = Screen.GALLERY } }

    override fun onCleared() { live.release() }
}

private typealias Job2 = kotlinx.coroutines.Job
