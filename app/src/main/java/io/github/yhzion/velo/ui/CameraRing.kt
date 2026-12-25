package io.github.yhzion.velo.ui

import android.graphics.RectF
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.ui.theme.VeloTheme

/** The camera's hole in the screen, in the window's px: its middle, and how far it reaches from there. */
internal data class CameraHole(val x: Float, val y: Float, val radius: Float)

/**
 * The hole of a camera that stands alone in the screen (a punch hole), from the bounds of the screen's cutout
 * ([left] to [bottom]) in a window [width] wide, all in px. It is about as wide as it is high, small, and clear of the
 * screen's edges. A notch hangs from the edge, two cameras make a pill, and a phone with neither has no bounds: those
 * give null, and nothing is drawn round them.
 */
internal fun cameraHole(left: Float, top: Float, right: Float, bottom: Float, width: Int): CameraHole? {
    val wide = right - left
    val high = bottom - top
    if (wide <= 0f || high <= 0f || width <= 0) return null
    if (top <= 0f || left <= 0f || right >= width) return null
    if (wide / high !in 0.9f..1.1f || wide > width * HoleMostOfWidth) return null
    return CameraHole((left + right) / 2, (top + bottom) / 2, (wide + high) / 4)
}

/** The widest one camera's hole is, as a share of the window's width: Pixels' are about a sixteenth of it. */
private const val HoleMostOfWidth = 0.15f

/** Who asks for the ring round the camera now: each chat on screen that says it is syncing ([Syncing]). */
internal object CameraRingAsks {
    var count by mutableIntStateOf(0)
}

/** Asks for the ring round the camera while this is in the composition. */
@Composable
internal fun AsksForCameraRing() {
    DisposableEffect(Unit) {
        CameraRingAsks.count++
        onDispose { CameraRingAsks.count-- }
    }
}

/**
 * The camera's hole in this window when the screen has one at its top ([cameraHole]), read again when the cutout moves.
 * Null before Android 12, which does not say what shape the cutout has, and in a window the hole is not in.
 */
@Composable
internal fun rememberCameraHole(): CameraHole? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val view = LocalView.current
    // The cutout's insets are state: this reads the window again once it has them, and when the screen turns or splits.
    val density = LocalDensity.current
    val cutout = WindowInsets.displayCutout
    val sides = listOf(cutout.getLeft(density, LayoutDirection.Ltr), cutout.getTop(density), cutout.getRight(density, LayoutDirection.Ltr), cutout.getBottom(density))
    return remember(view, sides) { windowCameraHole(view) }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun windowCameraHole(view: View): CameraHole? {
    val cutout = view.rootWindowInsets?.displayCutout ?: return null
    // One cutout, at the top: on its side in a turned screen the status bar is not there to hold the ring.
    val top = cutout.boundingRectTop
    if (top.isEmpty || cutout.boundingRects.size != 1) return null
    val bounds = RectF().also { (cutout.cutoutPath ?: return null).computeBounds(it, true) }
    val hole = cameraHole(bounds.left, bounds.top, bounds.right, bounds.bottom, view.rootView.width) ?: return null
    // The path is the screen's, the rectangle the window's: they agree where the window starts at the screen's corner.
    return hole.takeIf { top.contains(it.x.toInt(), it.y.toInt()) }
}

/** The ring's line and how far it stands off the hole. */
private val RingLine = 2.dp
private val RingGap = 2.dp

/** A turn of the ring round the camera, in ms: slower than the small ring's, as it has further to go. */
private const val CameraRingTurnMs = 1_100

/**
 * Over every screen: a ring of light going round the camera's hole while a chat on screen is syncing
 * ([CameraRingAsks]), on a phone whose screen has such a hole ([hole]). The hole is the one thing at the top of the
 * screen that is always there and never drawn on, so a ring round it is seen at once and covers nothing. With
 * animations off it stands still. It is drawn only: the chat says "Syncing" to a screen reader.
 */
@Composable
internal fun CameraRing(hole: CameraHole? = rememberCameraHole(), motion: Float = rememberAnimatorScale()) {
    val asked = CameraRingAsks.count > 0 && hole != null
    val moves = animates(motion)
    val there by animateFloatAsState(if (asked) 1f else 0f, if (moves) tween(if (asked) 300 else 400) else snap(), label = "camera ring")
    if (there == 0f || hole == null) return
    val ink = VeloTheme.colors.chrome.text
    val turn = if (moves) rememberInfiniteTransition(label = "camera ring")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(CameraRingTurnMs, easing = LinearEasing)), label = "turn") else null
    Canvas(Modifier.fillMaxSize().testTag("camera-ring")) { drawCameraRing(hole, ink, turn?.value ?: 0f, there) }
}

/**
 * The ring round [hole]: all of it faint, and a light whose head is [turn] degrees past twelve o'clock, with a tail
 * that thins out behind it over three quarters of the way round.
 */
internal fun DrawScope.drawCameraRing(hole: CameraHole, ink: Color, turn: Float, strength: Float) {
    val line = RingLine.toPx()
    val middle = Offset(hole.x, hole.y)
    val radius = hole.radius + RingGap.toPx() + line / 2
    drawCircle(ink.copy(alpha = 0.14f * strength), radius, middle, style = Stroke(line))
    // A sweep starts at three o'clock: turned back a quarter, its end, the light's head, is at twelve.
    rotate(turn - 90f, middle) {
        val tail = Brush.sweepGradient(0f to Color.Transparent, 0.25f to Color.Transparent, 1f to ink, center = middle)
        drawCircle(tail, radius, middle, alpha = strength, style = Stroke(line))
        drawCircle(ink, line / 2, Offset(hole.x + radius, hole.y), alpha = strength)
    }
}
