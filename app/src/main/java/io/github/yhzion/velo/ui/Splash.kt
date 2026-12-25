package io.github.yhzion.velo.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.ui.theme.MarkShape
import io.github.yhzion.velo.ui.theme.VeloTheme
import io.github.yhzion.velo.ui.theme.drawMark
import io.github.yhzion.velo.ui.theme.markColors

// The splash of a cold start: one motion. On the empty screen Android's own splash leaves, a terminal's cursor comes
// up in the middle, stands a moment, and leans forward as its shade leans back from under it: the two open into the
// app's mark, the V of the launcher icon (ui/theme/Mark.kt). Nothing loops, glows or bounces, and there is no
// wordmark: it is seen on every start and it keeps the first screen waiting, so it is short and says one thing.
// The timeline is [splashFrame], a pure function of the time since the app opened; [SplashScreen] draws a frame and
// [Splash] plays it.

/** The timeline's length: the mark has opened and stood a moment. */
const val SplashDurationMs = 900L

/** The fade to the screen under the splash once the timeline ends: a short hand-off, no motion of its own. */
const val SplashFadeMs = 180L

/** How long the last frame stays when animations are off: long enough to be seen, with no motion. */
const val SplashReducedHoldMs = 600L

/** When the cursor has come up. */
private const val CursorUpMs = 120L

/** When the cursor starts to lean: it has stood long enough to be seen as a cursor. */
private const val OpenFromMs = 220L

/** How long the mark takes to open. */
private const val OpenMs = 500L

/** How long the shade takes to show: the first half of the opening, as it comes out from behind the cursor. */
private const val ShadeMs = 250L

/** The lean: away from rest gently, then a long settle, with no overshoot. */
private val Lean: Easing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

/** The share of a step that starts at [start] ms and lasts [length] ms reached at [t], through [easing]. */
private fun phase(t: Long, start: Long, length: Long, easing: Easing = LinearEasing): Float =
    easing.transform(((t - start).toFloat() / length).coerceIn(0f, 1f))

/** One frame of the splash. Every part runs from 0 to 1 once. */
@Immutable
data class SplashFrame(
    /** The cursor's opacity: it comes up upright in the middle of the screen (0–120 ms). */
    val cursor: Float,
    /** How far the cursor has leaned forward and its shade back, into the mark (220–720 ms). */
    val open: Float,
    /** The shade's opacity: it shows as it comes out from behind the cursor (220–470 ms). */
    val shade: Float,
) {
    companion object {
        /** The last frame: the app's mark. Animations off show it alone. */
        val End = SplashFrame(cursor = 1f, open = 1f, shade = 1f)
    }
}

/** The frame [t] ms after the app opened. From [SplashDurationMs] on it is [SplashFrame.End]. */
fun splashFrame(t: Long): SplashFrame = SplashFrame(
    cursor = phase(t, 0, CursorUpMs),
    open = phase(t, OpenFromMs, OpenMs, Lean),
    shade = phase(t, OpenFromMs, ShadeMs),
)

/** The width from which a window is a tablet's or an unfolded phone's: half way from a folded Fold8 (475) to an open one (821). */
private const val SplashWideFromDp = 648f

/** How tall the mark stands in a window [widthDp] wide, in dp: the same on every phone, a step larger where there is room. */
fun splashMarkDp(widthDp: Float): Float = if (widthDp >= SplashWideFromDp) 96f else 80f

/** Whether the splash shows its last frame alone: animations are off (developer options, or Remove animations in Accessibility). */
fun splashReduced(animatorScale: Float): Boolean = animatorScale == 0f

/** The timeline's time after [elapsedMs] of real time at Android's animator duration scale. */
fun splashTime(elapsedMs: Long, animatorScale: Float): Long =
    if (animatorScale > 0f) (elapsedMs / animatorScale).toLong() else SplashDurationMs

/**
 * Whether an activity shows the splash: only on a cold start. Not when the process showed it already (the activity made
 * again, the task brought back), not when the activity is restored, which brings back a screen the user had, and not
 * for a [deepLink]: a notification tapped for a pane or an SSH question goes straight to it.
 */
fun showSplash(shownInProcess: Boolean, restored: Boolean, deepLink: Boolean): Boolean = !shownInProcess && !restored && !deepLink

/** Whether the splash is over at [elapsedMs] on its timeline (real time when [reduced]). */
fun splashDone(elapsedMs: Long, reduced: Boolean): Boolean =
    if (reduced) elapsedMs >= SplashReducedHoldMs else elapsedMs >= SplashDurationMs + SplashFadeMs

/** The splash's opacity at [elapsedMs]: whole through the timeline, then a fade; whole until it goes when [reduced]. */
fun splashAlpha(elapsedMs: Long, reduced: Boolean): Float =
    if (reduced) 1f else 1f - phase(elapsedMs, SplashDurationMs, SplashFadeMs)

/**
 * The splash at [frame], filling the window on the sidebar's colour, which Android's own splash shows before it
 * (res/values/themes.xml): its first frame is that empty screen. The mark stands in the middle; TalkBack reads "Velo".
 */
@Composable
fun SplashScreen(frame: SplashFrame, modifier: Modifier = Modifier) {
    val colors = VeloTheme.markColors
    BoxWithConstraints(modifier.fillMaxSize().background(VeloTheme.colors.sidebar.surface).testTag("screen-splash"),
        contentAlignment = Alignment.Center) {
        val height = splashMarkDp(maxWidth.value)
        // The box is the open mark's: the cursor comes up in the middle of it and the arms open to its sides.
        Canvas(Modifier.size((height * MarkShape.Width / MarkShape.Height).dp, height.dp).testTag("splash-mark").semantics {
            contentDescription = "Velo"
            role = Role.Image
        }) {
            drawMark(colors, Offset(size.width / 2, size.height), size.height, open = frame.open, cursor = frame.cursor, shade = frame.shade)
        }
    }
}

/**
 * Plays the splash over the screens of a cold start and calls [onDone] when it is over. Time runs from the first frame,
 * stretched by Android's [animatorScale]; with animations off ([splashReduced]) the last frame shows for
 * [SplashReducedHoldMs] and goes, with no motion. It takes every touch while it shows.
 */
@Composable
fun Splash(animatorScale: Float, onDone: () -> Unit) {
    val reduced = splashReduced(animatorScale)
    var time by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (!splashDone(time, reduced)) {
            val elapsed = withFrameMillis { it } - start
            time = if (reduced) elapsed else splashTime(elapsed, animatorScale)
        }
        onDone()
    }
    SplashScreen(if (reduced) SplashFrame.End else splashFrame(time), Modifier
        .graphicsLayer { alpha = splashAlpha(time, reduced) }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
}

/** Whether this process showed the splash already: an activity made again later does not show it ([showSplash]). */
internal object SplashSeen {
    var inProcess = false
}
