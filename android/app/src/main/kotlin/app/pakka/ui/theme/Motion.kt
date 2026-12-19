package app.pakka.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalInspectionMode

/**
 * Motion tokens (design/MOTION-PLAN.md, D-33), so every animation in the app uses the same numbers. They carry no
 * meaning by themselves: what an animation says comes from the state that starts it.
 */
object PakkaMotion {
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Decel = CubicBezierEasing(0f, 0f, 0f, 1f)
    val Accel = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    val EmphDecel = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphAccel = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Anything that appears. */
    const val REVEAL_MS = 180

    /** Anything that leaves: exits are shorter than entrances. */
    const val CONCEAL_MS = 120

    /** The fade-out half of [through], before the new centre fades in. */
    const val GAP_MS = 90

    /** The value's colour changing at a result. */
    const val TINT_MS = 300
    const val STAGGER_MS = 120

    /** The burn-in glide of the idle clock, once a minute. */
    const val SHIFT_MS = 1000

    /** A result glyph's stroke, by day and at night. */
    const val DRAW_MS = 400
    const val DRAW_NIGHT_MS = 500

    /** About how long [settle] takes to come to rest; for the one place a settle has to start late (a spring can't). */
    const val SETTLE_MS = 235

    fun drawMs(night: Boolean) = if (night) DRAW_NIGHT_MS else DRAW_MS

    /** Feedback under the finger: about 110 ms, no overshoot. The only spatial motion allowed at night. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 3800f)

    /** Small spatial moves, by day only: about 235 ms, critically damped. */
    fun <T> settle(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 800f)

    fun reveal(delay: Int = 0): EnterTransition = fadeIn(tween(REVEAL_MS, delay, Decel))

    fun conceal(): ExitTransition = fadeOut(tween(CONCEAL_MS, easing = Accel))

    /** One centre for another: out in 90 ms, then in over 180 ms. Opacity only, so the same at night. */
    fun through(): ContentTransform =
        ContentTransform(fadeIn(tween(REVEAL_MS, GAP_MS, Decel)), fadeOut(tween(GAP_MS)), sizeTransform = SizeTransform(clip = false) { _, _ -> snap() })
}

/**
 * False when the phone's animations are off (Remove animations, or an animator duration scale of 0), and in previews.
 * Loops then show their designed still forms and draw-ins start finished. Provided once by [PakkaTheme] and once by
 * the dock.
 */
val LocalAnimationsOn = compositionLocalOf { true }

/**
 * Whether animations are on, from the same duration scale that makes Compose's own animations finish at once, so a
 * still form and a finished tween always agree. The scale is read only inside the effect, never while composing.
 */
@Composable
fun rememberAnimationsOn(): Boolean {
    val inspection = LocalInspectionMode.current
    val on by produceState(!inspection, inspection) {
        val scale = coroutineContext[MotionDurationScale] ?: return@produceState
        snapshotFlow { scale.scaleFactor > 0f }.collect { value = it && !inspection }
    }
    return on
}
