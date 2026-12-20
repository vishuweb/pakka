package app.pakka.ui.setup

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.pakka.setup.DrillSteps
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaIcons

/** What TalkBack reads for [SwitchboardPicture]. */
internal fun switchboardLabel(on: Boolean, hint: DrillSteps.Hint?): String =
    "Picture: the AC and the phone's charger plugged into one switchboard, power " + (if (on) "on." else "off.") +
        when (hint) {
            DrillSteps.Hint.TURN_OFF -> " Switch it off now."
            DrillSteps.Hint.TURN_ON -> " Switch it back on now."
            null -> ""
        }

/**
 * W1: one switch feeding both the AC and the phone's charger, which is the point of the power-cut check. A plate with
 * one rocker switch and two sockets; one plug's cable goes to the AC's indoor unit, the other's to the phone. With the
 * power off the AC and the phone turn grey. A chevron beside the switch shows which way to flip it. Colours come from
 * the theme; the rocker moves over 200 ms when the drill sees the change, and nothing loops.
 */
@Composable
fun SwitchboardPicture(on: Boolean, hint: DrillSteps.Hint?, modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    val plate = s.surfaceContainerHighest
    val ink = s.onSurface
    val dead = s.outlineVariant
    val accent = s.primary
    val up by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "rocker")
    val label = switchboardLabel(on, hint)
    Canvas(modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(16f / 9f).semantics { contentDescription = label }) {
        val w = size.width
        val h = size.height
        val thin = Stroke(width = 2.dp.toPx())
        val cable = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        val device = if (on) ink else dead

        // The plate.
        val plateAt = Offset(w * 0.30f, h * 0.08f)
        val plateSize = Size(w * 0.40f, h * 0.54f)
        drawRoundRect(plate, plateAt, plateSize, CornerRadius(w * 0.03f))
        drawRoundRect(ink, plateAt, plateSize, CornerRadius(w * 0.03f), style = thin)

        // The rocker: its pressed half (top when on, bottom when off) lit in the accent while on.
        val swAt = Offset(w * 0.44f, h * 0.14f)
        val swSize = Size(w * 0.12f, h * 0.18f)
        drawRoundRect(dead, swAt, swSize, CornerRadius(w * 0.015f))
        drawRoundRect(
            lerp(dead, accent, up).copy(alpha = 1f),
            Offset(swAt.x, swAt.y + (1f - up) * swSize.height / 2), Size(swSize.width, swSize.height / 2), CornerRadius(w * 0.015f),
        )
        drawRoundRect(ink, swAt, swSize, CornerRadius(w * 0.015f), style = thin)

        // Two sockets, each with a plug in it.
        val r = w * 0.05f
        val sockets = listOf(Offset(w * 0.40f, h * 0.48f), Offset(w * 0.60f, h * 0.48f))
        for (c in sockets) {
            drawCircle(ink, r, c, style = thin)
            for (pin in listOf(Offset(c.x - r * 0.4f, c.y + r * 0.35f), Offset(c.x + r * 0.4f, c.y + r * 0.35f), Offset(c.x, c.y - r * 0.45f))) {
                drawCircle(ink, r * 0.12f, pin)
            }
            drawRoundRect(ink, Offset(c.x - r * 0.45f, c.y - r * 0.2f), Size(r * 0.9f, r * 0.75f), CornerRadius(r * 0.2f))
        }

        // Cables: the left plug to the AC, the right plug to the phone.
        val toAc = Path().apply {
            moveTo(sockets[0].x, sockets[0].y + r * 0.55f)
            cubicTo(sockets[0].x, h * 0.78f, w * 0.33f, h * 0.78f, w * 0.26f, h * 0.78f)
        }
        drawPath(toAc, ink, style = cable)
        val toPhone = Path().apply {
            moveTo(sockets[1].x, sockets[1].y + r * 0.55f)
            cubicTo(sockets[1].x, h * 0.62f, w * 0.86f, h * 0.56f, w * 0.86f, h * 0.66f)
        }
        drawPath(toPhone, ink, style = cable)

        // The AC's indoor unit with a vent line, and the phone.
        drawRoundRect(device, Offset(w * 0.02f, h * 0.70f), Size(w * 0.24f, h * 0.16f), CornerRadius(w * 0.02f), style = thin)
        drawLine(device, Offset(w * 0.05f, h * 0.82f), Offset(w * 0.23f, h * 0.82f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawRoundRect(device, Offset(w * 0.80f, h * 0.66f), Size(w * 0.12f, h * 0.30f), CornerRadius(w * 0.02f), style = thin)

        // Which way to flip the switch.
        if (hint != null) {
            val down = hint == DrillSteps.Hint.TURN_OFF
            val (yA, yB) = if (down) h * 0.18f to h * 0.28f else h * 0.28f to h * 0.18f
            val chevron = Path().apply {
                moveTo(w * 0.62f, yA)
                lineTo(w * 0.64f, yB)
                lineTo(w * 0.66f, yA)
            }
            drawPath(chevron, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/**
 * S1: the picture beside each welcome card, from the theme's colours. Decorative: the card's own words say it.
 * PRESS: a finger on a button; DEVICES: the AC, TV and fan in one pill; PHONE: the phone itself.
 */
@Composable
fun WelcomePictureIcon(p: SetupCopy.WelcomePicture) {
    val c = MaterialTheme.colorScheme
    when (p) {
        SetupCopy.WelcomePicture.DEVICES -> Row(
            Modifier.clip(CircleShape).background(c.secondaryContainer).padding(horizontal = 12.dp).size(width = 96.dp, height = 64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in listOf(PakkaIcons.AcUnit, PakkaIcons.Tv, PakkaIcons.Air)) Icon(i, null, Modifier.size(24.dp), tint = c.onSecondaryContainer)
        }
        else -> Box(Modifier.size(64.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(
                if (p == SetupCopy.WelcomePicture.PRESS) PakkaIcons.TouchApp else PakkaIcons.Smartphone,
                null, Modifier.size(32.dp), tint = c.onSecondaryContainer,
            )
        }
    }
}

/**
 * S9: where the phone stands. The bed and pillow on the left, the phone in its stand with its screen (primary) to the
 * pillow, the AC high on the right wall, a dashed line from the phone's back to the AC, and '1.5 m tak' between the
 * pillow and the phone. Theme colours only; nothing moves.
 */
@Composable
fun PlacementPicture(modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    val ink = s.onSurfaceVariant
    val fill = s.surfaceContainerHighest
    val screen = s.primary
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelLarge.copy(color = s.onSurface)
    Canvas(modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(16f / 10f).semantics { contentDescription = SetupCopy.PLACEMENT_PICTURE }) {
        val w = size.width
        val h = size.height
        val thin = Stroke(width = 2.dp.toPx())
        // The bed and its pillow.
        drawRoundRect(fill, Offset(w * 0.02f, h * 0.62f), Size(w * 0.34f, h * 0.20f), CornerRadius(w * 0.02f))
        drawRoundRect(ink, Offset(w * 0.02f, h * 0.62f), Size(w * 0.34f, h * 0.20f), CornerRadius(w * 0.02f), style = thin)
        drawRoundRect(fill, Offset(w * 0.04f, h * 0.54f), Size(w * 0.12f, h * 0.09f), CornerRadius(w * 0.03f))
        drawRoundRect(ink, Offset(w * 0.04f, h * 0.54f), Size(w * 0.12f, h * 0.09f), CornerRadius(w * 0.03f), style = thin)
        drawLine(ink, Offset(w * 0.02f, h * 0.82f), Offset(w * 0.02f, h * 0.92f), strokeWidth = 2.dp.toPx())
        drawLine(ink, Offset(w * 0.36f, h * 0.82f), Offset(w * 0.36f, h * 0.92f), strokeWidth = 2.dp.toPx())
        // The phone in its stand: the screen side (primary) faces the pillow, the back faces the AC.
        val phoneAt = Offset(w * 0.50f, h * 0.46f)
        val phone = Size(w * 0.05f, h * 0.20f)
        drawRoundRect(ink, phoneAt, phone, CornerRadius(w * 0.01f), style = thin)
        drawLine(screen, Offset(phoneAt.x, phoneAt.y + h * 0.02f), Offset(phoneAt.x, phoneAt.y + phone.height - h * 0.02f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(ink, Offset(phoneAt.x - w * 0.02f, h * 0.68f), Offset(phoneAt.x + phone.width + w * 0.02f, h * 0.68f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        // The AC, high on the right wall, with three louvres.
        val acAt = Offset(w * 0.70f, h * 0.10f)
        val ac = Size(w * 0.26f, h * 0.16f)
        drawRoundRect(fill, acAt, ac, CornerRadius(w * 0.02f))
        drawRoundRect(ink, acAt, ac, CornerRadius(w * 0.02f), style = thin)
        for (i in 1..3) drawLine(ink, Offset(acAt.x + w * 0.02f, acAt.y + ac.height * i / 4.5f + h * 0.03f), Offset(acAt.x + ac.width - w * 0.02f, acAt.y + ac.height * i / 4.5f + h * 0.03f), strokeWidth = 1.5.dp.toPx())
        val acText = measurer.measure("AC", label)
        drawText(acText, topLeft = Offset(acAt.x + (ac.width - acText.size.width) / 2, acAt.y + ac.height + h * 0.02f))
        // The phone's back to the AC: dashed.
        drawLine(
            screen, Offset(phoneAt.x + phone.width, phoneAt.y + h * 0.04f), Offset(acAt.x, acAt.y + ac.height * 0.8f),
            strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())), cap = StrokeCap.Round,
        )
        // Pillow to phone: at most 1.5 m.
        val y = h * 0.42f
        val from = w * 0.10f
        val to = phoneAt.x - w * 0.01f
        drawLine(ink, Offset(from, y), Offset(to, y), strokeWidth = 2.dp.toPx())
        val a = w * 0.015f
        drawPath(Path().apply { moveTo(from + a, y - a); lineTo(from, y); lineTo(from + a, y + a) }, ink, style = thin)
        drawPath(Path().apply { moveTo(to - a, y - a); lineTo(to, y); lineTo(to - a, y + a) }, ink, style = thin)
        val dist = measurer.measure(SetupCopy.PLACEMENT_LABEL, label)
        drawText(dist, topLeft = Offset((from + to - dist.size.width) / 2, y - dist.size.height - h * 0.02f))
    }
}
