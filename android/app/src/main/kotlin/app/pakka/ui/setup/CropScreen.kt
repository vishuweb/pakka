package app.pakka.ui.setup

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.pakka.camera.CropCalibration
import app.pakka.camera.CropSetup
import app.pakka.camera.DisplayCamera
import app.pakka.camera.DisplayCheck
import app.pakka.camera.Upright
import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.DigitGeometry
import app.pakka.core.vision.digits.GreyPlane
import app.pakka.core.vision.digits.Pt
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaAmber
import app.pakka.ui.theme.PakkaBusy
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaChipRow
import app.pakka.ui.theme.PakkaConfirmDialog
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.SetupColors
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The display check's main button, one step at a time. */
internal enum class CropMain { ALLOW_CAMERA, TAKE_PICTURE, CHECK, SAVE, DONE }

/**
 * G2: the camera before anything else; "Done" only once a box was saved (and nothing changed since); then a picture; "Yes, save" when
 * the check read a value; otherwise "Check".
 */
internal fun cropMain(hasPermission: Boolean, hasPicture: Boolean, readsValue: Boolean, saved: Boolean): CropMain = when {
    !hasPermission -> CropMain.ALLOW_CAMERA
    saved -> CropMain.DONE
    !hasPicture -> CropMain.TAKE_PICTURE
    readsValue -> CropMain.SAVE
    else -> CropMain.CHECK
}

/** What the display check is waiting for, so each button names only what is really happening. */
internal enum class CropBusy { TAKING, CHECKING }

/** The bar's main button for [step] while [busy] (null when nothing runs). */
internal fun cropLabel(step: CropMain, busy: CropBusy?): String = when (step) {
    CropMain.ALLOW_CAMERA -> "Allow the camera"
    CropMain.TAKE_PICTURE -> if (busy == CropBusy.TAKING) "Taking…" else "Take a picture"
    CropMain.CHECK -> if (busy == CropBusy.CHECKING) "Checking…" else "Check"
    CropMain.SAVE -> "Yes, save"
    CropMain.DONE -> "Done"
}

/** The in-page "Take it again" button while [busy]. */
internal fun retakeLabel(busy: CropBusy?): String = if (busy == CropBusy.TAKING) "Taking…" else "Take it again"

/** P1-14: the line under the busy bar, saying what the screen is waiting for. */
internal fun busyLabel(busy: CropBusy): String = when (busy) {
    CropBusy.TAKING -> "Taking a picture of the AC"
    CropBusy.CHECKING -> "Reading the two digits in the box"
}

private const val MAX_PICTURE_DP = 640f

/**
 * C1: the picture as large as fits: the column's width (at most 640 dp) and 70% of the window's height, in the frame's
 * shape. The height cap leaves part of the page outside the picture, so the page can still be scrolled (a drag that
 * starts inside the picture may be taken by a corner).
 */
internal fun cropPictureDp(availableW: Float, windowH: Float, aspect: Float): Pair<Float, Float> {
    val w = minOf(availableW, MAX_PICTURE_DP, windowH * 0.7f * aspect)
    return w to w / aspect
}

/**
 * A11 Step 2 (UI-UX §4.3 step 7), the display check, from the setup wizard and Settings: the camera disclosure right
 * before the permission prompt; a picture of the AC; a box dragged by its corners (or Move, Bigger, Smaller) onto
 * the two digits; the value the AC shows; then the exact straightened crop and "Pakka reads 26. Does the AC show 26?".
 * "Turn off display check" asks first (C5), then forgets the box and turns the camera off for the display. The steps'
 * main button is in the bottom bar ([cropMain]). [status] is what is in use now (C2).
 */
@Composable
fun CropScreen(
    hasPermission: Boolean,
    status: DisplayCheck,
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
    var busyWith by remember { mutableStateOf<CropBusy?>(null) }
    val busy = busyWith != null
    var note by remember { mutableStateOf<String?>(null) }
    // Set by "Yes, save"; any change to the picture, the box or the value clears it, so "Done" never shows for a box
    // that wasn't saved.
    var saved by remember { mutableStateOf(false) }
    var askOff by remember { mutableStateOf(false) }
    // P1-15: a corner taken and let go, a box that can't be read, and a saved box.
    val feel = rememberSetupHaptics()

    /** The box or the value changed: the last check no longer applies. */
    fun edited() {
        result = null
        saved = false
    }

    fun take() {
        busyWith = CropBusy.TAKING
        note = null
        edited()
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
            busyWith = null
        }
    }

    fun runCheck() {
        val s = snap ?: return
        val q = quad ?: return
        val up = Upright(s.rotation, s.plane.w, s.plane.h)
        busyWith = CropBusy.CHECKING
        note = null
        saved = false
        scope.launch {
            val r = check(s, q.map(up::toRaw), shown)
            straight = (r as? CropSetup.Check.Reads)?.let { withContext(Dispatchers.Default) { greyBitmap(it.straight) } }
            result = r
            busyWith = null
            if ((r as? CropSetup.Check.Reads)?.read !is DisplayRead.Value) feel(Feel.FAIL)
        }
    }

    val reads = result as? CropSetup.Check.Reads
    val step = cropMain(hasPermission, hasPicture = snap != null, readsValue = reads?.read is DisplayRead.Value, saved = saved)
    val label = cropLabel(step, busyWith)
    val main = when (step) {
        CropMain.ALLOW_CAMERA -> PakkaAction(label, onClick = onAskPermission)
        CropMain.TAKE_PICTURE -> PakkaAction(label, enabled = !busy) { take() }
        CropMain.CHECK -> PakkaAction(label, enabled = !busy) { runCheck() }
        CropMain.SAVE -> PakkaAction(label) {
            reads?.let { onSave(it.cal) }
            note = "Saved. After each AC command Pakka checks the display for about three seconds."
            result = null
            saved = true
            feel(Feel.PASS)
        }
        CropMain.DONE -> PakkaAction(label, onClick = onClose)
    }
    val others = listOfNotNull(
        PakkaAction("No") {
            note = "Then move the box or zoom in, and check again."
            result = null
        }.takeIf { step == CropMain.SAVE },
        // C5: it deletes the box, so it asks first (the dialog below).
        PakkaAction(SetupCopy.TURN_OFF_DISPLAY, enabled = !busy) { askOff = true }.takeIf { setUp && step != CropMain.SAVE },
    )

    PakkaScreen("Display check", onBack = onClose, backEnabled = !busy, spacing = 10.dp, main = main, others = others) {
        val t = MaterialTheme.typography
        // C2: what is in use now, in plain words; never green.
        Text("Now: " + SetupCopy.displayCheck(status), t.titleSmall, if (status == DisplayCheck.NeedsSetting) c.fault else c.ink)
        if (status == DisplayCheck.NeedsSetting) Text(SetupCopy.DISPLAY_CHECK_AGAIN, t.bodyMedium, c.inkSoft)
        Text(
            "Pakka can check the AC by reading its display with the back camera. After it sends a command it looks at " +
                "the two digits for about three seconds. Each picture is read on the phone and dropped at once; no picture " +
                "is saved or sent. Android shows the camera light while it is on.",
            t.bodyMedium,
        )
        if (!hasPermission) return@PakkaScreen
        Text("1. Point the back of the phone at the AC (at most 1.5 m). Set the AC with its own remote so it shows a temperature.", t.bodyMedium)
        val zooms = listOf(1f, 2f, 3f)
        PakkaChipRow(zooms.map { "${it.toInt()}x" }, zooms.indexOf(zoom)) { zoom = zooms[it] }
        if (snap != null) PakkaButton(retakeLabel(busyWith), enabled = !busy) { take() }
        val s = snap
        val img = image
        val q = quad
        if (s != null && img != null && q != null) {
            val up = Upright(s.rotation, s.plane.w, s.plane.h)
            Text("2. Drag the four corners onto the two digits, or use the buttons.", t.bodyMedium)
            var active by remember { mutableIntStateOf(-1) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val windowH = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp().value }
                val (pw, ph) = cropPictureDp(maxWidth.value, windowH, up.w.toFloat() / up.h)
                Box(Modifier.align(Alignment.Center).size(pw.dp, ph.dp).border(1.dp, c.outline)) {
                    Image(img, contentDescription = "picture of the AC", modifier = Modifier.fillMaxSize())
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(up) {
                            detectDragGestures(
                                onDragStart = { o ->
                                    val k = size.width / up.w.toFloat()
                                    val cur = quad ?: return@detectDragGestures
                                    val d = cur.map { hypot(it.x * k - o.x, it.y * k - o.y) }
                                    active = d.indices.minByOrNull { d[it] }?.takeIf { d[it] < 48.dp.toPx() } ?: -1
                                    if (active >= 0) feel(Feel.GRAB)
                                },
                                onDragEnd = {
                                    if (active >= 0) feel(Feel.RELEASE)
                                    active = -1
                                },
                                onDragCancel = {
                                    if (active >= 0) feel(Feel.RELEASE)
                                    active = -1
                                },
                                onDrag = { change, amount ->
                                    val cur = quad
                                    if (active >= 0 && cur != null) {
                                        change.consume()
                                        val k = size.width / up.w.toFloat()
                                        quad = cur.mapIndexed { i, p -> if (i == active) Pt(p.x + amount.x / k, p.y + amount.y / k) else p }
                                        edited()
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
                        drawPath(path, PakkaAmber, style = Stroke(width = 2.dp.toPx()))
                        q.forEach { drawCircle(PakkaAmber, radius = 10.dp.toPx(), center = Offset(it.x * k, it.y * k), style = Stroke(3.dp.toPx())) }
                    }
                }
            }
            val stepPx = up.w * 0.01f
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text("Move", t.bodyMedium)
                PakkaButton("←") { quad = q.map { Pt(it.x - stepPx, it.y) }; edited() }
                PakkaButton("→") { quad = q.map { Pt(it.x + stepPx, it.y) }; edited() }
                PakkaButton("↑") { quad = q.map { Pt(it.x, it.y - stepPx) }; edited() }
                PakkaButton("↓") { quad = q.map { Pt(it.x, it.y + stepPx) }; edited() }
                PakkaButton("Bigger") { quad = scaled(q, 1.08f); edited() }
                PakkaButton("Smaller") { quad = scaled(q, 1 / 1.08f); edited() }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text("3. The AC shows", t.bodyMedium)
                PakkaButton("−", enabled = shown > 16) { shown--; edited() }
                Text("$shown", t.headlineSmall)
                PakkaButton("+", enabled = shown < 32) { shown++; edited() }
            }
        }
        // P1-14: only while a picture is being taken or the box read, with what is being waited for.
        busyWith?.let { PakkaBusy(busyLabel(it)) }
        when (val r = result) {
            is CropSetup.Check.NoFit -> Text(r.why, t.bodyMedium, c.fault)
            is CropSetup.Check.Reads -> {
                straight?.let {
                    Image(
                        it, contentDescription = "the part of the picture Pakka reads",
                        modifier = Modifier.widthIn(max = 336.dp).fillMaxWidth().border(1.dp, c.outline),
                    )
                }
                Text("This is all Pakka looks at: the digits and a little of the panel.", t.bodySmall, c.inkSoft)
                val read = r.read
                if (read is DisplayRead.Value) {
                    Text("Pakka reads ${read.tempC}. Does the AC show ${read.tempC}?", t.titleLarge)
                } else {
                    val why = if (read == DisplayRead.Dark) "the display looks dark" else "the digits aren't clear"
                    Text("Pakka can't read it ($why). Zoom in, tighten the box, or wait until the display is lit, then check again.", t.bodyMedium, c.fault)
                }
            }
            null -> Unit
        }
        // "Saved" follows the child confirming what the camera read on the display; every other note is plain ink.
        note?.let { Text(it, t.bodyMedium, if (it.startsWith("Saved")) c.pass else c.ink) }
    }
    // C5: nothing is deleted until "Turn off"; "Cancel" or a tap outside keeps the box.
    if (askOff) {
        PakkaConfirmDialog(
            SetupCopy.TURN_OFF_DISPLAY_TITLE, SetupCopy.TURN_OFF_DISPLAY_TEXT, "Turn off",
            onConfirm = {
                askOff = false
                onForget()
                // The box is gone, so nothing on the page may still say it was saved.
                result = null
                saved = false
                note = SetupCopy.DISPLAY_OFF_NOTE
            },
            onDismiss = { askOff = false },
        )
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
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)
