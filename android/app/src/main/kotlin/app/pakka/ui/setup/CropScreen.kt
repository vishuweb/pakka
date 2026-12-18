package app.pakka.ui.setup

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pakka.camera.CropCalibration
import app.pakka.camera.CropSetup
import app.pakka.camera.DisplayCamera
import app.pakka.camera.Upright
import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.DigitGeometry
import app.pakka.core.vision.digits.GreyPlane
import app.pakka.core.vision.digits.Pt
import app.pakka.ui.theme.SetupColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/**
 * A11 Step 2 (UI-UX §4.3 step 7), from the debug overlay until the setup wizard (A16): the camera disclosure right
 * before the permission prompt; a picture of the AC; a box dragged by its corners (or Move, Bigger, Smaller) onto
 * the two digits; the value the AC shows; then the exact straightened crop and "Pakka reads 26. Does the AC show 26?".
 * "Forget" turns the camera off for the display.
 */
@Composable
fun CropScreen(
    hasPermission: Boolean,
    status: String,
    setUp: Boolean,
    onAskPermission: () -> Unit,
    picture: suspend (zoom: Float) -> DisplayCamera.Snapshot?,
    check: suspend (DisplayCamera.Snapshot, List<Pt>, Int) -> CropSetup.Check,
    onSave: (CropCalibration) -> Unit,
    onForget: () -> Unit,
    onClose: () -> Unit,
) {
    val c = SetupColors
    val scope = rememberCoroutineScope()
    var zoom by remember { mutableStateOf(2f) }
    var snap by remember { mutableStateOf<DisplayCamera.Snapshot?>(null) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var quad by remember { mutableStateOf<List<Pt>?>(null) }   // upright pixels: top left, top right, bottom right, bottom left
    var shown by remember { mutableIntStateOf(25) }
    var result by remember { mutableStateOf<CropSetup.Check?>(null) }
    var straight by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    fun take() {
        busy = true
        note = null
        result = null
        scope.launch {
            val s = picture(zoom)
            if (s == null) {
                note = "The camera gave no picture. Check the camera permission and try again."
            } else {
                val up = Upright(s.rotation, s.plane.w, s.plane.h)
                image = withContext(Dispatchers.Default) { uprightBitmap(s.plane, up, 960) }
                snap = s
                if (quad == null) {
                    val bw = up.w / 4f
                    val bh = bw * DigitGeometry.HEIGHT / DigitGeometry.width(2)
                    val x0 = (up.w - bw) / 2
                    val y0 = (up.h - bh) / 2
                    quad = listOf(Pt(x0, y0), Pt(x0 + bw, y0), Pt(x0 + bw, y0 + bh), Pt(x0, y0 + bh))
                }
            }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.surface).padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("AC display crop", 22, FontWeight.SemiBold)
            Box(Modifier.weight(1f))
            Button("Close", enabled = !busy, onClick = onClose)
        }
        Text("Now: $status", 13, color = c.inkSoft)
        Text(
            "Pakka can check the AC by reading its display with the back camera. After it sends a command it looks at " +
                "the two digits for about three seconds. Each picture is read on the phone and dropped at once; no picture " +
                "is saved or sent. Android shows the camera light while it is on.",
            15,
        )
        if (!hasPermission) {
            Button("Allow the camera", onClick = onAskPermission)
            return@Column
        }
        Text("1. Point the back of the phone at the AC (at most 1.5 m). Set the AC with its own remote so it shows a temperature.", 15)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(1f, 2f, 3f).forEach { z -> Chip("${z.toInt()}x", z == zoom) { zoom = z } }
            Button(if (busy) "Taking…" else if (snap == null) "Take a picture" else "Take it again", enabled = !busy) { take() }
        }
        val s = snap
        val img = image
        val q = quad
        if (s != null && img != null && q != null) {
            val up = Upright(s.rotation, s.plane.w, s.plane.h)
            Text("2. Drag the four corners onto the two digits, or use the buttons.", 15)
            var active by remember { mutableIntStateOf(-1) }
            Box(Modifier.width(640.dp).aspectRatio(up.w.toFloat() / up.h).border(1.dp, c.outline)) {
                Image(img, contentDescription = "picture of the AC", modifier = Modifier.fillMaxSize())
                Canvas(
                    Modifier.fillMaxSize().pointerInput(up) {
                        detectDragGestures(
                            onDragStart = { o ->
                                val k = size.width / up.w.toFloat()
                                val cur = quad ?: return@detectDragGestures
                                val d = cur.map { hypot(it.x * k - o.x, it.y * k - o.y) }
                                active = d.indices.minByOrNull { d[it] }?.takeIf { d[it] < 48.dp.toPx() } ?: -1
                            },
                            onDragEnd = { active = -1 },
                            onDrag = { change, amount ->
                                val cur = quad
                                if (active >= 0 && cur != null) {
                                    change.consume()
                                    val k = size.width / up.w.toFloat()
                                    quad = cur.mapIndexed { i, p -> if (i == active) Pt(p.x + amount.x / k, p.y + amount.y / k) else p }
                                    result = null
                                }
                            },
                        )
                    },
                ) {
                    val k = size.width / up.w
                    val path = Path().apply {
                        moveTo(q[0].x * k, q[0].y * k)
                        for (i in 1..3) lineTo(q[i].x * k, q[i].y * k)
                        close()
                    }
                    drawPath(path, Color(0xFFFFB300), style = Stroke(width = 2.dp.toPx()))
                    q.forEach { drawCircle(Color(0xFFFFB300), radius = 10.dp.toPx(), center = Offset(it.x * k, it.y * k), style = Stroke(3.dp.toPx())) }
                }
            }
            val stepPx = up.w * 0.01f
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Move", 14)
                Button("←") { quad = q.map { Pt(it.x - stepPx, it.y) }; result = null }
                Button("→") { quad = q.map { Pt(it.x + stepPx, it.y) }; result = null }
                Button("↑") { quad = q.map { Pt(it.x, it.y - stepPx) }; result = null }
                Button("↓") { quad = q.map { Pt(it.x, it.y + stepPx) }; result = null }
                Button("Bigger") { quad = scaled(q, 1.08f); result = null }
                Button("Smaller") { quad = scaled(q, 1 / 1.08f); result = null }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("3. The AC shows", 15)
                Button("−", enabled = shown > 16) { shown--; result = null }
                Text("$shown", 22, FontWeight.SemiBold)
                Button("+", enabled = shown < 32) { shown++; result = null }
                Button(if (busy) "Checking…" else "Check", enabled = !busy) {
                    busy = true
                    note = null
                    scope.launch {
                        val r = check(s, q.map(up::toRaw), shown)
                        straight = (r as? CropSetup.Check.Reads)?.let { withContext(Dispatchers.Default) { greyBitmap(it.straight) } }
                        result = r
                        busy = false
                    }
                }
            }
        }
        when (val r = result) {
            is CropSetup.Check.NoFit -> Text(r.why, 15, color = c.fault)
            is CropSetup.Check.Reads -> {
                straight?.let {
                    Image(it, contentDescription = "the part of the picture Pakka reads", modifier = Modifier.width(336.dp).border(1.dp, c.outline))
                }
                Text("This is all Pakka looks at: the digits and a little of the panel.", 13, color = c.inkSoft)
                val read = r.read
                if (read is DisplayRead.Value) {
                    Text("Pakka reads ${read.tempC}. Does the AC show ${read.tempC}?", 20, FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button("Yes, save") {
                            onSave(r.cal)
                            note = "Saved. After each AC command Pakka checks the display for about three seconds."
                            result = null
                        }
                        Button("No") {
                            note = "Then move the box or zoom in, and check again."
                            result = null
                        }
                    }
                } else {
                    val why = if (read == DisplayRead.Dark) "the display looks dark" else "the digits aren't clear"
                    Text("Pakka can't read it ($why). Zoom in, tighten the box, or wait until the display is lit, then check again.", 15, color = c.fault)
                }
            }
            null -> Unit
        }
        note?.let { Text(it, 15, color = if (it.startsWith("Saved")) c.pass else c.ink) }
        if (setUp) Button("Forget the crop (camera off for the display)", enabled = !busy, onClick = onForget)
    }
}

private fun scaled(q: List<Pt>, f: Float): List<Pt> {
    val cx = q.map { it.x }.average().toFloat()
    val cy = q.map { it.y }.average().toFloat()
    return q.map { Pt(cx + (it.x - cx) * f, cy + (it.y - cy) * f) }
}

/** The sensor frame turned upright and shrunk to at most [maxW] wide, for the screen only. */
private fun uprightBitmap(p: GreyPlane, up: Upright, maxW: Int): ImageBitmap {
    val k = minOf(1f, maxW / up.w.toFloat())
    val w = (up.w * k).toInt().coerceAtLeast(1)
    val h = (up.h * k).toInt().coerceAtLeast(1)
    val px = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        val raw = up.toRaw(Pt(x / k, y / k))
        val rx = raw.x.toInt().coerceIn(0, p.w - 1)
        val ry = raw.y.toInt().coerceIn(0, p.h - 1)
        val g = p.data[ry * p.rowStride + rx].toInt() and 0xFF
        px[y * w + x] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun greyBitmap(p: GreyPlane): ImageBitmap {
    val px = IntArray(p.w * p.h) { i ->
        val g = p.data[i].toInt() and 0xFF
        (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }
    return Bitmap.createBitmap(px, p.w, p.h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.border(if (on) 2.dp else 1.dp, if (on) SetupColors.ink else SetupColors.outline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
    )

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight))

@Composable
private fun Button(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (enabled) SetupColors.ink else SetupColors.outline
    BasicText(
        label,
        Modifier.border(1.dp, ink, RoundedCornerShape(6.dp)).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        style = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium),
    )
}
