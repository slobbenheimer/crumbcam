// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Barlow = FontFamily(Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold))

/** The colors of the camera body in use. The whole interface is made of its plastic. */
class Plastic(val shell: Shell) {
    val body = Color(0xFF000000 or shell.body.toLong()); val ink = Color(0xFF000000 or shell.ink.toLong()); val accent = Color(0xFF000000 or shell.accent.toLong())
    val soft = ink.copy(alpha = .12f); val quiet = ink.copy(alpha = .78f)
    val onAccent = if (accent.luminance() > .4f) Color(0xFF14181C) else Color.White
}
val LocalPlastic = staticCompositionLocalOf { Plastic(Shell.PEBBLE) }

@Composable fun Label(t: String, m: Modifier = Modifier, size: Int = 16, bold: Boolean = false, color: Color = LocalPlastic.current.ink, align: TextAlign? = null, lines: Int = 1) =
    Text(t, m, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align,
        style = TextStyle(fontFamily = Barlow, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium, fontSize = size.sp, lineHeight = (size * 1.25f).sp))

/** A key molded into the body. Filled when it is on. */
@Composable fun Key(t: String, m: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
    val p = LocalPlastic.current
    Box(m.heightIn(min = 44.dp).clip(RoundedCornerShape(9.dp)).background(if (on) p.ink else p.soft)
        .clickable(enabled, role = Role.Button, onClick = click).semantics { selected = on }.padding(horizontal = 12.dp), Alignment.Center) {
        Label(t, color = (if (on) p.body else p.ink).copy(alpha = if (enabled) 1f else .45f), size = 15, bold = on)
    }
}

/** Little drawings of each fictional camera. */
@Composable fun Gadget(shell: Shell, m: Modifier = Modifier) {
    val p = remember(shell) { Plastic(shell) }
    Canvas(m) {
        val u = size.minDimension / 24f
        translateTo((size.width - 24 * u) / 2, (size.height - 24 * u) / 2) {
            fun r(x: Float, y: Float, w: Float, h: Float, c: Color, k: Float = 1f) = drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(k * u))
            fun o(x: Float, y: Float, k: Float, c: Color) = drawCircle(c, k * u, Offset(x * u, y * u))
            fun lens(x: Float, y: Float, k: Float) { o(x, y, k, Color(0xFF14181C)); o(x, y, k * .62f, Color(0xFF35506B)); o(x - k * .25f, y - k * .25f, k * .2f, Color.White) }
            val edge = p.ink.copy(alpha = .28f)
            when (shell) {
                Shell.BRICK -> { r(7f, 1f, 2f, 5f, p.ink); r(6f, 4f, 12f, 19f, p.body, 2.5f); r(8f, 6.5f, 8f, 6f, p.accent); lens(12f, 17f, 2.6f) }
                Shell.PEBBLE -> { r(6f, 1.5f, 12f, 10f, p.body, 4f); r(6f, 12.5f, 12f, 10f, p.body, 4f); r(7f, 11f, 10f, 2f, p.accent); lens(12f, 6.5f, 2.4f); for (i in 0..2) for (j in 0..1) r(8.4f + i * 2.8f, 15.5f + j * 2.6f, 1.7f, 1.5f, p.ink, .5f) }
                Shell.SLAB -> { r(6.5f, 1.5f, 11f, 21f, p.body, 1.6f); r(8f, 3f, 8f, 4.5f, Color(0xFF3A3F47)); lens(11f, 5.2f, 1.8f); o(14.6f, 5.2f, .7f, Color(0xFFFFF1B8)); r(8f, 18f, 8f, 1.6f, p.accent, .4f) }
                Shell.KEYFOB -> { drawCircle(p.ink, 2.4f * u, Offset(12f * u, 3.4f * u), style = Stroke(1.1f * u)); r(6f, 6f, 12f, 16f, p.body, 4f); lens(12f, 12f, 3.2f); o(12f, 18.6f, 1.3f, p.accent) }
                Shell.WEBBIE -> { o(12f, 10f, 8f, p.body); lens(12f, 10f, 4f); r(11f, 17f, 2f, 3f, edge); r(6f, 19.5f, 12f, 3f, p.accent, 1.4f) }
                Shell.SILVER -> { r(1.5f, 6f, 21f, 13f, p.body, 1.8f); r(4f, 4.4f, 4f, 1.8f, p.accent, .5f); lens(14.5f, 12.8f, 4.6f); r(3.4f, 8f, 4.4f, 2.4f, Color(0xFFFDF7DC), .4f) }
                Shell.NOVA -> { r(1.5f, 6f, 21f, 12.5f, p.body, 4f); lens(9f, 12.3f, 4f); r(15f, 8.2f, 5f, 3f, Color(0xFFFDF7DC), 1f); o(17.5f, 14.6f, 1.2f, p.accent) }
                Shell.TAPE -> { r(1.5f, 7f, 15f, 11f, p.body, 1.4f); r(16f, 9f, 6f, 6f, p.ink, .6f); lens(20.8f, 12f, 1.8f); o(5.6f, 12.5f, 2.2f, p.accent); o(11.6f, 12.5f, 2.2f, p.accent); r(3f, 4f, 9f, 2f, p.ink.copy(alpha = .7f)) }
                Shell.OWL -> { r(3f, 4f, 18f, 16f, p.body, 5f); lens(8.4f, 11f, 3.4f); lens(15.6f, 11f, 3.4f); r(9.5f, 16.4f, 5f, 1.6f, p.accent, .8f) }
                Shell.LOBBY -> { r(2f, 7f, 16f, 7f, p.body, 1.2f); r(1f, 5.6f, 18.5f, 2f, p.accent, .6f); lens(18f, 10.6f, 2.8f); r(7f, 14f, 2.4f, 5f, edge); r(4f, 18.4f, 8.4f, 2f, p.body) }
                Shell.TOYBIT -> { r(20f, 10.5f, 3f, 3f, p.accent, .6f); r(2f, 5f, 18.5f, 14f, p.body, 5f); lens(8.5f, 12f, 4f); o(15.6f, 9.4f, 1.4f, p.accent); o(15.6f, 14.4f, 1.4f, p.ink); r(5f, 19f, 4f, 2.4f, p.ink, 1f); r(13.5f, 19f, 4f, 2.4f, p.ink, 1f) }
            }
        }
    }
}
private inline fun DrawScope.translateTo(x: Float, y: Float, f: DrawScope.() -> Unit) { drawContext.transform.translate(x, y); f(); drawContext.transform.translate(-x, -y) }

@Composable fun CameraPicker(all: List<Camera>, now: Camera, m: Modifier = Modifier, pick: (Camera) -> Unit) {
    val p = LocalPlastic.current; val state = rememberLazyListState()
    LaunchedEffect(now.id) { all.indexOfFirst { it.id == now.id }.takeIf { it >= 0 }?.let { state.animateScrollToItem(maxOf(0, it - 1)) } }
    LazyRow(m, state, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(all, key = { it.id }) { c ->
            val on = c.id == now.id
            // Each gadget sits on its own pale tray, because its plastic may match the body around it.
            Column(Modifier.width(66.dp).clip(RoundedCornerShape(10.dp)).background(if (on) p.ink else Color.Transparent)
                .clickable { pick(c) }.semantics { selected = on; contentDescription = "${c.name}, ${c.blurb}" }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFFEDF1F4)), Alignment.Center) { Gadget(c.shell, Modifier.size(36.dp)) }
                Label(c.name, Modifier.padding(top = 2.dp), 13, on, if (on) p.body else p.ink)
            }
        }
    }
}

@Composable fun Knobs(c: Camera, m: Modifier = Modifier, actions: @Composable RowScope.() -> Unit, change: (Camera) -> Unit) {
    val groups = remember { Knob.entries.map { it.group }.distinct() + "Body" }
    var g by remember { mutableStateOf(groups[0]) }
    Column(m) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            groups.forEach { Key(it, on = it == g) { g = it } }; actions()
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            if (g == "Body") {
                item { Dial("Sensor lines", c.lines.toFloat(), 96f, 1200f, "${Shape.TALL.size(c.lines).let { "${it.first}×${it.second}" }}") { change(c.copy(lines = (it / 16).toInt() * 16)) } }
                item { Dial("Frames a second", c.fps.toFloat(), 2f, 30f, "${c.fps}") { change(c.copy(fps = it.toInt())) } }
                item { Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), Arrangement.spacedBy(6.dp)) { Tone.entries.forEach { t -> Key(t.label, on = c.tone == t) { change(c.copy(tone = t)) } } } }
            } else items(Knob.entries.filter { it.group == g }, key = { it.name }) { k ->
                Dial(k.label, c[k], k.lo, k.hi, "${Math.round(c[k] * 100)}") { change(c.with(k, it)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Dial(name: String, v: Float, lo: Float, hi: Float, shown: String, change: (Float) -> Unit) {
    val p = LocalPlastic.current
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(name, Modifier.width(126.dp), 15)
        Slider(v, change, Modifier.weight(1f).semantics { contentDescription = name }, valueRange = lo..hi,
            thumb = { Box(Modifier.size(14.dp, 28.dp).clip(RoundedCornerShape(4.dp)).background(p.accent).border(1.5.dp, p.ink, RoundedCornerShape(4.dp))) },
            track = { Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.ink.copy(alpha = .3f))) })
        Label(shown, Modifier.width(66.dp), 14, color = p.quiet, align = TextAlign.End)
    }
}

@Composable fun Toggle(name: String, note: String?, on: Boolean, change: (Boolean) -> Unit) {
    val p = LocalPlastic.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { change(!on) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) { Label(name, size = 17); if (note != null) Label(note, size = 14, color = p.quiet, lines = 3) }
        Box(Modifier.size(52.dp, 28.dp).clip(RoundedCornerShape(7.dp)).background(if (on) p.ink else p.ink.copy(alpha = .22f)).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).background(if (on) p.accent else p.body))
        }
    }
}

@Composable fun Ask(title: String, yes: String, no: () -> Unit, enabled: Boolean = true, body: @Composable () -> Unit = {}, act: () -> Unit) {
    val p = LocalPlastic.current
    androidx.compose.ui.window.Dialog(no) {
        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(p.body).border(1.dp, p.ink.copy(alpha = .35f), RoundedCornerShape(14.dp)).padding(20.dp), Arrangement.spacedBy(14.dp)) {
            Label(title, size = 20, bold = true, lines = 4); body()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) { Key("Cancel", click = no); Key(yes, on = true, enabled = enabled, click = act) }
        }
    }
}

@Composable fun Entry(v: String, hint: String, lines: Int = 1, change: (String) -> Unit) {
    val p = LocalPlastic.current
    androidx.compose.foundation.text.BasicTextField(v, change, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(p.soft).padding(12.dp),
        singleLine = lines == 1, minLines = lines, maxLines = 5, cursorBrush = SolidColor(p.ink),
        textStyle = TextStyle(color = p.ink, fontFamily = Barlow, fontSize = 17.sp),
        decorationBox = { f -> Box { if (v.isEmpty()) Label(hint, size = 17, color = p.quiet); f() } })
}

@Composable fun Shutter(recording: Boolean, video: Boolean, size: Dp, tap: () -> Unit, hold: () -> Unit, release: () -> Unit) {
    val p = LocalPlastic.current; var down by remember { mutableStateOf(false) }
    val doTap by rememberUpdatedState(tap); val doHold by rememberUpdatedState(hold); val doRelease by rememberUpdatedState(release)
    Canvas(Modifier.size(size).semantics { role = Role.Button; contentDescription = if (recording) "Stop recording" else if (video) "Start recording" else "Take photo"; onClick { doTap(); true } }
        .pointerInput(Unit) {
            var held = false
            detectTapGestures(onPress = { down = true; held = false; tryAwaitRelease(); down = false; if (held) doRelease() }, onLongPress = { held = true; doHold() }, onTap = { doTap() })
        }) {
        val r = this.size.minDimension / 2
        drawCircle(p.ink, r); drawCircle(p.body, r * .9f); drawCircle(p.accent, r * if (down) .74f else .8f)
        if (recording) drawRoundRect(p.onAccent, center - Offset(r * .28f, r * .28f), Size(r * .56f, r * .56f), CornerRadius(r * .08f))
        else if (video) drawCircle(p.onAccent, r * .2f)
    }
}
