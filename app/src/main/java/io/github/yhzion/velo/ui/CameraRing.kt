package io.github.yhzion.velo.ui

import android.graphics.RectF
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.runtime.State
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
import kotlin.math.floor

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

/** Who asks for the light round the camera now: each chat on screen that is syncing ([Syncing]). */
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

/** How far the wave that leaves the ring on each beat goes out from it, where the screen's top leaves it the room. */
private val RingWave = 7.dp

/**
 * One beat of the light that says a chat is syncing, in ms. In each the light goes once round, fast in the middle and
 * slow at both ends, and ends a third of the way further on than it began: three beats bring it back.
 */
internal const val SyncBeatMs = 1_200
private const val BeatDrift = 120f

/** How the light gathers speed and loses it within a beat: a quick start, a long settling. */
private val Surge = CubicBezierEasing(0.55f, 0f, 0.2f, 1f)

/** The light's tail ends where its head was this long ago, so it is long while the light is fast and short while it rests. */
private const val TailMs = 260f
private const val TailLeast = 20f
private const val TailMost = 300f

/** The wave leaves the ring this far into a beat, as the light slows, and is gone this much of a beat later. */
private const val WaveLeavesAt = 0.58f
private const val WaveLasts = 0.62f

/** The ring takes this much of the wave's time to light up as the wave leaves it, so it does not flash. */
private const val WaveRise = 0.12f

/**
 * The syncing light at one moment: its [head] in degrees past twelve o'clock, how many degrees its [tail] runs back
 * from there, and how far the beat's [wave] has gone, from 0 as it leaves the ring to 1, when there is none.
 */
internal data class SyncLight(val head: Float, val tail: Float, val wave: Float)

/** The light with animations off: its head at twelve and a long tail, as it stood before it had a beat. */
internal val StillSyncLight = SyncLight(0f, 270f, 1f)

/** How far round the light's head has gone [ms] after it started, in degrees: it never turns back. */
internal fun syncHead(ms: Float): Float {
    val beats = ms / SyncBeatMs
    val whole = floor(beats)
    val part = beats - whole
    return whole * (360f + BeatDrift) + part * BeatDrift + 360f * Surge.transform(part)
}

/** The light [ms] after it started ([SyncLight]). */
internal fun syncLight(ms: Float): SyncLight {
    val head = syncHead(ms)
    val tail = (head - syncHead(ms - TailMs)).coerceIn(TailLeast, TailMost)
    val since = ms / SyncBeatMs - WaveLeavesAt
    return SyncLight(head % 360f, tail, ((since - floor(since)) / WaveLasts).coerceAtMost(1f))
}

/** The time the syncing light is drawn from, in ms, going on while this is shown: read it where the light is drawn. */
@Composable
internal fun rememberSyncLightMs(): State<Float> = rememberInfiniteTransition(label = "sync light")
    .animateFloat(0f, 3f * SyncBeatMs, infiniteRepeatable(tween(3 * SyncBeatMs, easing = LinearEasing)), label = "ms")

/**
 * Over every screen: a light going round the camera's hole while a chat on screen is syncing ([CameraRingAsks]), on a
 * phone whose screen has such a hole ([hole]). The hole is the one thing at the top of the screen that is always there
 * and never drawn on, so a light round it is seen at once and covers nothing. With animations off it stands still. It
 * is drawn only: the chat says "Syncing" to a screen reader.
 */
@Composable
internal fun CameraRing(hole: CameraHole? = rememberCameraHole(), motion: Float = rememberAnimatorScale()) {
    val asked = CameraRingAsks.count > 0 && hole != null
    val moves = animates(motion)
    val there by animateFloatAsState(if (asked) 1f else 0f, if (moves) tween(if (asked) 300 else 400) else snap(), label = "camera ring")
    if (there == 0f || hole == null) return
    val ink = VeloTheme.colors.chrome.text
    val ms = if (moves) rememberSyncLightMs() else null
    Canvas(Modifier.fillMaxSize().testTag("camera-ring")) {
        val line = RingLine.toPx()
        val radius = hole.radius + RingGap.toPx() + line / 2
        // The wave stops short of the screen's top edge, which would cut it.
        val reach = minOf(RingWave.toPx(), hole.y - radius - line).coerceAtLeast(0f)
        drawSyncLight(Offset(hole.x, hole.y), radius, line, reach, ink, ms?.let { syncLight(it.value) } ?: StillSyncLight, there)
    }
}

/**
 * The syncing [light] on a ring of [radius] round [middle], drawn [line] wide: the whole ring faint, the light's head
 * with a tail that thins out behind it, and the beat's wave going [reach] out from the ring as it fades. The head is a
 * bead that swells as the light gathers at the end of a beat, and the ring brightens as the wave leaves it.
 */
internal fun DrawScope.drawSyncLight(middle: Offset, radius: Float, line: Float, reach: Float, ink: Color, light: SyncLight, strength: Float) {
    val fades = (1f - light.wave) * (1f - light.wave)
    val glow = fades * (light.wave / WaveRise).coerceAtMost(1f)
    drawCircle(ink.copy(alpha = (0.12f + 0.14f * glow) * strength), radius, middle, style = Stroke(line))
    if (glow > 0f && reach > 0f) {
        drawCircle(ink.copy(alpha = 0.36f * glow * strength), radius + reach * (1f - fades), middle, style = Stroke(line * (1f - 0.6f * light.wave)))
    }
    // A sweep starts at three o'clock: turned back a quarter, its end, the light's head, is at twelve.
    rotate(light.head - 90f, middle) {
        val tail = Brush.sweepGradient(0f to Color.Transparent, 1f - light.tail / 360f to Color.Transparent, 1f to ink, center = middle)
        drawCircle(tail, radius, middle, alpha = strength, style = Stroke(line))
        val gathered = 1f - ((light.tail - TailLeast) / (TailMost - TailLeast)).coerceIn(0f, 1f)
        drawCircle(ink, line / 2 * (1f + 0.5f * gathered * gathered), Offset(middle.x + radius, middle.y), alpha = strength)
    }
}
