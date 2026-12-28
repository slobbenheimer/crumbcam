// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.provider.Settings
import android.util.Size as PxSize
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max

@Composable fun CrumbApp(a: MainActivity) {
    val vm = a.vm; val plastic = remember(vm.camera.shell) { Plastic(vm.camera.shell) }
    LaunchedEffect(plastic, vm.screen) {
        val dark = plastic.ink.luminance() < .4f && vm.screen != Screen.VIEWER
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply { isAppearanceLightStatusBars = dark; isAppearanceLightNavigationBars = dark }
    }
    LaunchedEffect(vm.screenFlash) { a.window.attributes = a.window.attributes.apply { screenBrightness = if (vm.screenFlash) 1f else -1f } }
    CompositionLocalProvider(LocalPlastic provides plastic) {
        Box(Modifier.fillMaxSize().background(plastic.body)) {
            when (vm.screen) {
                Screen.SHOOT -> Shoot(a)
                Screen.GALLERY -> Gallery(a)
                Screen.VIEWER -> Viewer(a)
                Screen.EDIT -> vm.job?.let { key(it) { Editor(vm, it) } }
                Screen.SETTINGS -> SettingsScreen(a)
            }
            vm.message?.let { t ->
                LaunchedEffect(t) { delay(3500); if (vm.message == t) vm.message = null }
                Box(Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(16.dp, 64.dp).clip(RoundedCornerShape(10.dp)).background(plastic.ink).clickable { vm.message = null }.padding(16.dp, 12.dp)) { Label(t, color = plastic.body, lines = 3) }
            }
            if (vm.screenFlash) Box(Modifier.fillMaxSize().background(Color.White))
        }
    }
}

@Composable private fun Shoot(a: MainActivity) {
    val vm = a.vm; val p = LocalPlastic.current
    BackHandler(vm.tuning) { vm.tuning = false }
    LaunchedEffect(a.cameraAllowed) { if (!a.cameraAllowed) a.requestCamera() }
    if (a.cameraAllowed) {
        LaunchedEffect(vm.front) { a.startCamera(vm.front) }
        DisposableEffect(Unit) { onDispose { a.stopCamera() } }
        LaunchedEffect(vm.zoom, vm.crunchyZoom) { a.zoom(vm.zoom) }
    }
    val rec = vm.recordingSince != null
    Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), Arrangement.spacedBy(6.dp)) {
            Key(if (vm.flash) "Flash on" else "Flash off", Modifier.weight(1f), vm.flash) { vm.flash = !vm.flash }
            Key(if (vm.timer == 0) "No timer" else "${vm.timer} sec", Modifier.weight(1f), vm.timer > 0) { vm.timer = when (vm.timer) { 0 -> 3; 3 -> 10; else -> 0 } }
            Key(vm.shape.label, Modifier.weight(1f), enabled = !rec) { vm.shape = Shape.entries[(vm.shape.ordinal + 1) % Shape.entries.size] }
            Key("Settings", Modifier.weight(1f), enabled = !rec) { vm.screen = Screen.SETTINGS }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
            if (a.cameraAllowed) Finder(a, Modifier.aspectRatio(vm.shape.w.toFloat() / vm.shape.h, matchHeightConstraintsFirst = vm.shape.h > vm.shape.w))
            else Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Label("Crumbcam needs the camera to take pictures.", size = 20, align = TextAlign.Center, lines = 3)
                Label("Nothing leaves your phone. The app has no internet access at all.", color = p.quiet, align = TextAlign.Center, lines = 3)
                Key("Allow camera", on = true) { a.requestCamera() }
                Key("Open phone settings") { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 6.dp, 12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Label(vm.camera.name, size = 21, bold = true); Label("  ${vm.camera.year}", size = 16, color = p.quiet) }
                Label(if (vm.tweaked) "Changed from the original" else vm.camera.blurb, size = 14, color = p.quiet)
            }
            Key(if (vm.tuning) "Done" else "Tune", on = vm.tuning, enabled = !rec) { vm.tuning = !vm.tuning }
        }
        if (vm.tuning) Knobs(vm.camera, Modifier.height(232.dp), { RecipeKeys(a) }, vm::tweak)
        else {
            CameraPicker(vm.cameras, vm.camera) { if (!rec) vm.pick(it) }
            Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
                if (vm.captureFor == null) Mode.entries.forEach { m -> Key(m.label, on = m == vm.mode, enabled = !rec && !vm.busy) { vm.mode = m; vm.held = null; if (m == Mode.VIDEO && vm.videoSound) a.wantMic() } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(24.dp, 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)).background(p.soft).clickable(enabled = !rec) { vm.reload(); vm.screen = Screen.GALLERY }.semantics { contentDescription = "Open gallery" }, Alignment.Center) {
                vm.items.firstOrNull()?.let { Thumb(it, Modifier.fillMaxSize()) } ?: Label("Gallery", size = 13)
            }
            Shutter(rec, vm.mode == Mode.VIDEO, 78.dp, vm::shutter, vm::burst, vm::endBurst)
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)).background(p.soft).clickable(enabled = !rec) { vm.front = !vm.front; vm.zoom = 1f }.semantics { contentDescription = "Switch between front and back camera" }, Alignment.Center) { Label(if (vm.front) "Back" else "Selfie", size = 15) }
        }
    }
}

@Composable private fun RecipeKeys(a: MainActivity) {
    val vm = a.vm; var naming by remember { mutableStateOf(false) }; var removing by remember { mutableStateOf(false) }
    if (vm.tweaked) Key("Reset") { vm.reset() }
    if (vm.tweaked && vm.camera.isCustom) Key("Save changes") { vm.updateRecipe() }
    Key("Save as new") { naming = true }
    Key("Share recipe") { a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Recipe.write(vm.camera)), "Share recipe")) }
    if (vm.camera.isCustom) Key("Delete") { removing = true }
    if (naming) { var n by remember { mutableStateOf("") }; Ask("Name this camera", "Save", { naming = false }, n.isNotBlank(), { Entry(n, "For example: Beach 2003") { n = it } }) { naming = false; vm.saveRecipe(n) } }
    if (removing) Ask("Delete ${vm.camera.name}? Photos taken with it stay.", "Delete", { removing = false }) { removing = false; vm.deleteRecipe() }
}

@Composable private fun Finder(a: MainActivity, m: Modifier) {
    val vm = a.vm; val p = LocalPlastic.current
    var box by remember { mutableStateOf(IntSize.Zero) }; var spot by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(spot) { if (spot != null) { delay(900); spot = null } }
    Box(m.clip(RoundedCornerShape(10.dp)).background(Color.Black).onSizeChanged { box = it }
        .pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> if (z != 1f) vm.changeZoom(vm.zoom * z) } }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { vm.flash = !vm.flash }) { spot = it; a.focus(it.x, it.y, box.width.toFloat(), box.height.toFloat()) } }) {
        AndroidView({ c -> TextureView(c).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = vm.live.screen(Surface(s), w, h)
                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = vm.live.screen(Surface(s), w, h)
                override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { vm.live.dropScreen(); return true }
                override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
            }
        } }, Modifier.fillMaxSize())
        vm.held?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = .4f) }
        Canvas(Modifier.fillMaxSize()) {
            if (vm.grid) for (i in 1..2) { val c = Color.White.copy(alpha = .5f); drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height)); drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3)) }
            spot?.let { drawRect(Color.White, it - Offset(28.dp.toPx(), 28.dp.toPx()), Size(56.dp.toPx(), 56.dp.toPx()), style = Stroke(2.dp.toPx())) }
        }
        var dark by remember { mutableStateOf(false) }
        LaunchedEffect(vm.blink) { if (vm.blink > 0) { dark = true; delay(90); dark = false } }
        if (dark) Box(Modifier.fillMaxSize().background(Color.Black))
        @Composable fun tag(t: String, at: Alignment, bg: Color = Color(0xB3000000), fg: Color = Color.White) =
            Box(Modifier.align(at).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(bg).padding(9.dp, 4.dp)) { Label(t, color = fg, size = 15) }
        if (vm.zoom > 1.02f) tag("%.1f×".format(vm.zoom), Alignment.BottomCenter)
        vm.recordingSince?.let { t0 ->
            var now by remember { mutableLongStateOf(t0) }
            LaunchedEffect(t0) { while (true) { now = System.currentTimeMillis(); delay(250) } }
            val s = max(0, (now - t0) / 1000); tag("Recording %d:%02d".format(s / 60, s % 60), Alignment.TopStart, p.accent, p.onAccent)
        }
        if (vm.stripCount > 0) tag("Photo ${vm.stripCount} of 4", Alignment.TopStart)
        if (vm.mode == Mode.DOUBLE) tag(if (vm.held == null) "Take the first exposure" else "Now the second, on top", Alignment.TopStart)
        if (vm.busy) tag("Saving", Alignment.TopEnd)
        if (vm.countdown > 0) Label("${vm.countdown}", Modifier.align(Alignment.Center), 120, true, Color.White)
    }
}

@Composable fun Thumb(i: Item, m: Modifier) {
    val c = LocalContext.current
    val b by produceState<ImageBitmap?>(null, i.uri) { value = withContext(Dispatchers.IO) { runCatching { c.contentResolver.loadThumbnail(i.uri, PxSize(360, 360), null).asImageBitmap() }.getOrNull() } }
    b?.let { Image(it, i.name, m, contentScale = ContentScale.Crop) } ?: Box(m)
}

@Composable private fun Header(title: String, back: () -> Unit, extra: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Key("Back", click = back); Label(title, Modifier.weight(1f).padding(start = 4.dp), 21, true); extra()
    }

@Composable private fun Gallery(a: MainActivity) {
    val vm = a.vm; val p = LocalPlastic.current
    BackHandler { vm.screen = Screen.SHOOT }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Header("Gallery", { vm.screen = Screen.SHOOT }) { Key("Import", on = true) { a.pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } }
        if (vm.items.isEmpty()) Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Label("No pictures yet", size = 22, bold = true)
            Label("Take one, or import photos and videos you already have and run them through any camera.", color = p.quiet, align = TextAlign.Center, lines = 4)
        } else LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(vm.items, key = { _, i -> i.uri.toString() }) { n, i ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(4.dp)).background(p.soft).clickable { vm.viewing = n; vm.screen = Screen.VIEWER }) {
                    Thumb(i, Modifier.fillMaxSize())
                    if (i.isVideo || i.isGif) Box(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xB3000000)).padding(6.dp, 1.dp)) { Label(if (i.isVideo) "Video" else "Loop", size = 12, color = Color.White) }
                }
            }
        }
    }
}

@Composable private fun Viewer(a: MainActivity) {
    val vm = a.vm; BackHandler { vm.screen = Screen.GALLERY }
    val pager = rememberPagerState(vm.viewing.coerceIn(0, max(0, vm.items.size - 1))) { vm.items.size }
    var removing by remember { mutableStateOf(false) }
    val i = vm.items.getOrNull(pager.currentPage)
    Column(Modifier.fillMaxSize().background(Color(0xFF101214)).systemBarsPadding()) {
        HorizontalPager(pager, Modifier.weight(1f), key = { vm.items.getOrNull(it)?.uri?.toString() ?: it }) { n ->
            val it = vm.items.getOrNull(n) ?: return@HorizontalPager
            if (it.isVideo) AndroidView({ c -> VideoView(c).apply { setVideoURI(it.uri); setMediaController(MediaController(c).also { m -> m.setAnchorView(this) }); setOnPreparedListener { seekTo(1) } } },
                Modifier.fillMaxSize().wrapContentSize(), update = { v -> if (pager.settledPage == n) v.start() else v.pause() })
            else {
                val d by produceState<android.graphics.drawable.Drawable?>(null, it.uri) { value = withContext(Dispatchers.IO) { runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(a.contentResolver, it.uri)) }.getOrNull() } }
                AndroidView({ c -> ImageView(c).apply { contentDescription = it.name } }, Modifier.fillMaxSize(), update = { v -> v.setImageDrawable(d); (d as? AnimatedImageDrawable)?.start() })
            }
        }
        if (i != null) CompositionLocalProvider(LocalPlastic provides remember { Plastic(Shell.SLAB) }) {
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(6.dp)) {
                Key("Back", Modifier.weight(1f)) { vm.screen = Screen.GALLERY }
                Key("Share", Modifier.weight(1f)) { a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(i.type).putExtra(Intent.EXTRA_STREAM, i.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }
                if (!i.isGif) Key("Redevelop", Modifier.weight(1.2f)) { vm.develop(i) }
                Key("Delete", Modifier.weight(1f)) { removing = true }
            }
            if (removing) Ask("Delete this from your phone?", "Delete", { removing = false }) { removing = false; vm.delete(i) }
        }
    }
}

private enum class Tab(val label: String) { CAMERA("Camera"), TUNE("Tune"), SHAPE("Shape and date"), FRAME("Frame"), STICKER("Stickers") }

@Composable private fun Editor(vm: App, job: Job) {
    val p = LocalPlastic.current
    fun leave() { vm.job = null; vm.screen = if (vm.items.isEmpty()) Screen.SHOOT else Screen.GALLERY }
    var tab by remember { mutableStateOf(Tab.CAMERA) }
    var shape by remember { mutableStateOf<Shape?>(null) }; var turn by remember { mutableIntStateOf(0) }; var stamp by remember { mutableStateOf(vm.stampOn && !job.video) }
    var frame by remember { mutableStateOf(Frame.NONE) }; var stickers by remember { mutableStateOf(listOf<Placed>()) }
    var src by remember { mutableStateOf<Bitmap?>(null) }; var base by remember { mutableStateOf<Bitmap?>(null) }; var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    var raw by remember { mutableStateOf(false) }; var at by remember { mutableLongStateOf(0L) }
    val saving = vm.progress != null
    BackHandler { if (saving) vm.cancelJob() else leave() }
    LaunchedEffect(job) {
        runCatching { at = withContext(Dispatchers.IO) { vm.taken(job) }; src = vm.source(job) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; android.util.Log.e("Crumbcam", "open", it); vm.message = "Could not open that file"; leave() }
    }
    LaunchedEffect(src, vm.camera, shape, turn, stamp) {
        val s = src ?: return@LaunchedEffect; delay(30)
        runCatching { base = vm.preview(s, vm.camera, App.Finish(shape, turn, stamp, frame, stickers), at) }.onFailure { if (it !is kotlinx.coroutines.CancellationException) vm.message = "Could not develop this: ${it.message}" }
    }
    LaunchedEffect(base, frame, stickers) { base?.let { b -> shown = withContext(Dispatchers.Default) { Decor.apply(b, frame, stickers) }.asImageBitmap() } }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Header(if (job.uris.size > 1) "${job.uris.size} photos" else if (job.video) "Video" else "Photo", { if (saving) vm.cancelJob() else leave() }) {
            Key(if (saving) "Stop" else "Save", on = true, enabled = base != null) {
                if (saving) vm.cancelJob() else vm.saveJob(job, vm.camera, App.Finish(shape, turn, stamp, frame, stickers))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
            val pic = if (raw) src?.asImageBitmap() else shown
            if (pic == null) Label("Opening", color = p.quiet)
            else {
                var box by remember { mutableStateOf(IntSize.Zero) }; var drag by remember { mutableIntStateOf(-1) }
                Image(pic, "Preview", Modifier.aspectRatio(pic.width.toFloat() / pic.height, pic.height > pic.width).clip(RoundedCornerShape(6.dp)).onSizeChanged { box = it }
                    .pointerInput(tab) {
                        if (tab != Tab.STICKER) detectTapGestures(onPress = { raw = true; tryAwaitRelease(); raw = false })
                        else detectTapGestures { o -> hit(stickers, o, box).let { n -> if (n >= 0) stickers = stickers.filterIndexed { i, _ -> i != n } } }
                    }
                    .pointerInput(tab) {
                        if (tab == Tab.STICKER) detectDragGestures({ drag = hit(stickers, it, box) }) { ch, d ->
                            ch.consume(); val n = drag
                            if (n in stickers.indices) stickers = stickers.mapIndexed { i, s -> if (i == n) s.copy(x = (s.x + d.x / box.width).coerceIn(0f, 1f), y = (s.y + d.y / box.height).coerceIn(0f, 1f)) else s }
                        }
                    }, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
            }
            vm.progress?.let { Box(Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(8.dp)).background(p.ink).padding(14.dp, 8.dp)) { Label("Developing, ${(it * 100).toInt()}%", color = p.body) } }
        }
        Label(when { tab == Tab.STICKER -> "Tap one to add it. Drag to move, tap it on the photo to remove."; job.uris.size > 1 -> "Showing the first photo. Save applies this to all ${job.uris.size}."
            job.video -> "Showing the first frame. Hold it to see the original."; else -> "Hold the photo to see the original." }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), 14, color = p.quiet, align = TextAlign.Center, lines = 2)
        Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            Tab.entries.filter { !job.video || it.ordinal <= 2 }.forEach { t -> Key(t.label, on = t == tab) { tab = t } }
        }
        Box(Modifier.fillMaxWidth().height(if (tab == Tab.TUNE) 232.dp else 116.dp)) {
            when (tab) {
                Tab.CAMERA -> Column { CameraPicker(vm.cameras, vm.camera, pick = vm::pick); Label("${vm.camera.name}. ${vm.camera.blurb}", Modifier.padding(16.dp, 8.dp), 14, color = p.quiet) }
                Tab.TUNE -> Knobs(vm.camera, Modifier.fillMaxSize(), { if (vm.tweaked) Key("Reset") { vm.reset() } }, vm::tweak)
                Tab.SHAPE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) { Key("Original", on = shape == null) { shape = null }; Shape.entries.forEach { s -> Key(s.label, on = shape == s) { shape = s } } }
                    Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) { Key("Rotate") { turn = (turn + 1) % 4 }; if (!job.video) Key("Date stamp", on = stamp) { stamp = !stamp } }
                }
                Tab.FRAME -> Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) { Frame.entries.forEach { f -> Key(f.label, on = f == frame) { frame = f } } }
                Tab.STICKER -> LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems(Sticker.entries) { s -> val b = remember { s.bitmap().asImageBitmap() }
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)).background(p.soft).clickable { stickers = stickers + Placed(s, .5f + (stickers.size % 5 - 2) * .1f, .5f) }, Alignment.Center) { Image(b, s.label, Modifier.size(42.dp), filterQuality = FilterQuality.None) } }
                }
            }
        }
    }
}

private fun hit(all: List<Placed>, o: Offset, box: IntSize): Int = all.indexOfLast { s ->
    val r = s.size * minOf(box.width, box.height) * .6f
    kotlin.math.abs(o.x - s.x * box.width) < r && kotlin.math.abs(o.y - s.y * box.height) < r
}

@Composable private fun SettingsScreen(a: MainActivity) {
    val vm = a.vm; val p = LocalPlastic.current; val clip = LocalClipboardManager.current
    BackHandler { vm.screen = Screen.SHOOT }
    var pasting by remember { mutableStateOf(false) }; var clearing by remember { mutableStateOf(false) }
    var size by remember { mutableLongStateOf(0L) }; LaunchedEffect(Unit) { size = withContext(Dispatchers.IO) { vm.store.negativeBytes() } }
    @Composable fun head(t: String) = Label(t, Modifier.padding(20.dp, 22.dp, 20.dp, 4.dp), 21, true)
    @Composable fun <T> choice(name: String, all: List<Pair<T, String>>, now: T, set: (T) -> Unit) = Column(Modifier.padding(vertical = 8.dp)) {
        Label(name, Modifier.padding(horizontal = 20.dp), 17)
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(6.dp)) { all.forEach { (v, t) -> Key(t, on = v == now) { set(v) } } }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Header("Settings", { vm.screen = Screen.SHOOT })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            head("Taking pictures")
            Toggle("Shutter sound", null, vm.sound) { vm.sound = it }
            Toggle("Vibrate on each photo", null, vm.buzz) { vm.buzz = it }
            Toggle("Volume buttons take photos", null, vm.volumeKeys) { vm.volumeKeys = it }
            Toggle("Grid lines", null, vm.grid) { vm.grid = it }
            Toggle("Crunchy zoom", "Zooms into the tiny sensor, like old phones did. Turn off to use your phone's real zoom.", vm.crunchyZoom) { vm.crunchyZoom = it }
            Toggle("Mirror selfies", "Save them the way you see them on screen.", vm.mirrorSelfies) { vm.mirrorSelfies = it }
            Toggle("Record sound with video", null, vm.videoSound) { vm.videoSound = it }
            head("Date stamp")
            Toggle("Print the date on photos", null, vm.stampOn) { vm.stampOn = it; vm.refreshStamp() }
            choice("Style", StampStyle.entries.map { it.ordinal to it.label }, vm.stampStyle) { vm.stampStyle = it; vm.refreshStamp() }
            choice("Color", listOf(0xFF9A3C to "Orange", 0xFFE95A to "Yellow", 0xFF4A3D to "Red", 0x8CF29B to "Green", 0xFFFFFF to "White"), vm.stampColor) { vm.stampColor = it; vm.refreshStamp() }
            head("Saving")
            choice("Enlarge small photos", listOf(1 to "Real size", 2 to "2×", 3 to "3×", 4 to "4×"), vm.scale) { vm.scale = it }
            Label("Pixels stay sharp. Larger files survive being re-compressed by social apps.", Modifier.padding(horizontal = 20.dp), 14, color = p.quiet, lines = 3)
            Toggle("Keep a clean copy", "Lets you redevelop a photo with another camera later. Copies stay inside the app.", vm.keepNegatives) { vm.keepNegatives = it }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { Key("Delete clean copies (${size / 1_000_000} MB)", enabled = size > 0) { clearing = true } }
            head("Camera recipes")
            Label("Friends can send you a camera as a line of text.", Modifier.padding(horizontal = 20.dp), 15, color = p.quiet, lines = 2)
            Row(Modifier.padding(20.dp, 8.dp)) { Key("Paste a recipe") { pasting = true } }
            head("About")
            Label("Crumbcam is free and its source code is public, under the MIT + NO CLAUDE license (MITNC-1.0). No ads, no accounts, no shot limit, and no internet access. The cameras are made up; the flaws are modeled on real hardware.", Modifier.padding(horizontal = 20.dp), 15, color = p.quiet, lines = 8)
        }
    }
    if (clearing) Ask("Delete all clean copies? Your photos stay, but older ones can no longer be redeveloped from scratch.", "Delete", { clearing = false }) { clearing = false; vm.store.clearNegatives(); size = 0 }
    if (pasting) { var t by remember { mutableStateOf(clip.getText()?.text?.takeIf { it.trim().startsWith("crumb1|") } ?: "") }; var bad by remember { mutableStateOf(false) }
        Ask("Paste a recipe", "Add camera", { pasting = false }, t.isNotBlank(), { Column { Entry(t, "crumb1|…", 3) { t = it; bad = false }; if (bad) Label("That is not a Crumbcam recipe. It should start with crumb1.", Modifier.padding(top = 8.dp), 14, lines = 3) } }) {
            if (vm.importRecipe(t)) { pasting = false; vm.screen = Screen.SHOOT } else bad = true
        } }
}
