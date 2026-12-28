// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.SensorManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    val vm by viewModels<App>()
    private var provider: ProcessCameraProvider? = null
    private var bound: androidx.camera.core.Camera? = null
    var cameraAllowed by mutableStateOf(false); private set
    private lateinit var tilt: OrientationEventListener

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { cameraAllowed = it }
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.micAllowed = it }
    val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) take(it) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        cameraAllowed = granted(Manifest.permission.CAMERA); vm.micAllowed = granted(Manifest.permission.RECORD_AUDIO)
        tilt = object : OrientationEventListener(this, SensorManager.SENSOR_DELAY_NORMAL) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                // A little stickiness, so it does not flicker between two directions at 45 degrees.
                val now = vm.live.turn * 90; val away = minOf(Math.floorMod(o - now, 360), Math.floorMod(now - o, 360))
                if (away > 55) vm.live.turn = (o + 45) / 90 % 4
            }
        }
        vm.torch = { on -> runCatching { bound?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(on) } }
        if (state == null) handle(intent)
        setContent { CrumbApp(this) }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    override fun onStart() { super.onStart(); tilt.enable(); vm.reload() }
    override fun onStop() { super.onStop(); tilt.disable(); vm.stopVideo() }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun requestCamera() = askCamera.launch(Manifest.permission.CAMERA)
    fun wantMic() { if (!vm.micAllowed) askMic.launch(Manifest.permission.RECORD_AUDIO) }

    /** Photos and videos can be picked together; videos are converted one at a time. */
    private fun take(all: List<Uri>) {
        val (videos, photos) = all.partition { contentResolver.getType(it)?.startsWith("video/") == true }
        if (photos.isNotEmpty()) {
            if (videos.isNotEmpty()) vm.message = "Photos first. Pick videos one at a time."
            vm.edit(Job(photos, false))
        } else {
            if (videos.size > 1) vm.message = "Videos convert one at a time, starting with the first."
            vm.edit(Job(videos.take(1), true))
        }
    }

    @Suppress("DEPRECATION")
    private fun handle(i: Intent) {
        when (i.action) {
            Intent.ACTION_SEND -> i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { take(listOf(it)) }
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.takeIf { it.isNotEmpty() }?.let { take(it) }
            MediaStore.ACTION_IMAGE_CAPTURE -> {
                val out = i.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)
                vm.captureFor = { b ->
                    val back = Intent()
                    if (out != null) contentResolver.openOutputStream(out)?.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    else { val k = 320f / maxOf(b.width, b.height); back.putExtra("data", Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)) }
                    vm.captureFor = null; setResult(RESULT_OK, back); finish()
                }
            }
        }
    }

    fun startCamera(front: Boolean) {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val p = runCatching { f.get() }.getOrElse { vm.message = "No camera is available"; return@addListener }
            provider = p
            val size = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
            val preview = Preview.Builder().setResolutionSelector(size).setTargetRotation(Surface.ROTATION_0).build()
            preview.setSurfaceProvider(ContextCompat.getMainExecutor(this)) { req ->
                val turn = req.camera.cameraInfo.getSensorRotationDegrees(Surface.ROTATION_0)
                vm.live.source(req.resolution.width, req.resolution.height, turn) { s ->
                    req.provideSurface(s, ContextCompat.getMainExecutor(this)) { s.release() }
                }
            }
            val want = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val pick = if (p.hasCamera(want)) want else CameraSelector.Builder().build()
            p.unbindAll()
            bound = runCatching { p.bindToLifecycle(this, pick, preview) }.getOrElse { vm.message = "The camera would not open: ${it.message}"; null }
            vm.live.unmirror = front && !vm.mirrorSelfies
            zoom(vm.zoom)
        }, ContextCompat.getMainExecutor(this))
    }
    fun stopCamera() { provider?.unbindAll(); bound = null }

    /** Crunchy zoom enlarges the tiny sensor's pixels. Clean zoom uses the phone's real lenses first. */
    fun zoom(z: Float) {
        val top = bound?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1f
        val real = if (vm.crunchyZoom) 1f else z.coerceAtMost(top)
        runCatching { bound?.cameraControl?.setZoomRatio(real) }
        vm.live.zoom = z / real
    }

    @Suppress("DEPRECATION")
    fun focus(x: Float, y: Float, w: Float, h: Float) {
        val c = bound ?: return
        val pt = DisplayOrientedMeteringPointFactory(windowManager.defaultDisplay, c.cameraInfo, w, h).createPoint(x, y)
        runCatching { c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(pt).setAutoCancelDuration(4, TimeUnit.SECONDS).build()) }
        if (vm.sound) Beeps.focus()
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val key = code == KeyEvent.KEYCODE_CAMERA || (vm.volumeKeys && (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP))
        if (key && vm.screen == Screen.SHOOT) { if (e.repeatCount == 0) vm.shutter(); return true }
        return super.onKeyDown(code, e)
    }
}
