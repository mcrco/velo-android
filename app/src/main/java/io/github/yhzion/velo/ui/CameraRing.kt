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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.ui.theme.VeloTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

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

/**
 * How the light that says a chat is syncing moves (Settings, Appearance, Syncing animation): a wave flowing along the
 * edge it goes round, or one light going round it.
 */
enum class SyncStyle(
    /** The value kept in the settings. */
    val saved: String,
) {
    Wave("wave"), Spin("spin");

    companion object {
        /** The style a saved value stands for; a missing or unknown one is [Wave]. */
        fun parse(saved: String?): SyncStyle = entries.firstOrNull { it.saved == saved } ?: Wave
    }
}

/** The style chosen in the settings, for the light wherever it is drawn. */
internal val LocalSyncStyle = compositionLocalOf { SyncStyle.Wave }

/**
 * Round the camera, outside the hole's edge: how thick the light that goes round is, how thick the wave is in a trough,
 * and how high above that its crests stand, where the screen's top leaves them the room.
 */
private val CameraLine = 1.5.dp
private val CameraLevel = 1.dp
private val CameraRise = 7.dp

/**
 * The light is drawn from this share of the hole's radius outwards, so under the hole too. The screen has nothing to
 * light there, and its real hole is often a little smaller than the one it reports: a light that started at the
 * reported edge stood off the camera by that much.
 */
private const val HoleUnder = 0.5f

/**
 * One beat of the light that goes round ([SyncStyle.Spin]), in ms. In each the light goes once round, fast in the
 * middle and slow at both ends, and ends a third of the way further on than it began: three beats bring it back.
 */
internal const val SyncBeatMs = 1_200
private const val BeatDrift = 120f

/** How the light gathers speed and loses it within a beat: a quick start, a long settling. */
private val Surge = CubicBezierEasing(0.55f, 0f, 0.2f, 1f)

/** The light's tail ends where its head was this long ago, so it is long while the light is fast and short while it rests. */
private const val TailMs = 260f
private const val TailLeast = 20f
private const val TailMost = 300f

/**
 * The light that goes round at one moment: its [head] in degrees past twelve o'clock, and how many degrees its [tail]
 * runs back from there.
 */
internal data class SyncLight(val head: Float, val tail: Float)

/** That light with animations off: its head at twelve and a long tail. */
internal val StillSyncLight = SyncLight(0f, 270f)

/** How far round the light's head has gone [ms] after it started, in degrees: it never turns back. */
internal fun syncHead(ms: Float): Float {
    val beats = ms / SyncBeatMs
    val whole = floor(beats)
    val part = beats - whole
    return whole * (360f + BeatDrift) + part * BeatDrift + 360f * Surge.transform(part)
}

/** The light that goes round, [ms] after it started ([SyncLight]). */
internal fun syncLight(ms: Float): SyncLight {
    val head = syncHead(ms)
    return SyncLight(head % 360f, (head - syncHead(ms - TailMs)).coerceIn(TailLeast, TailMost))
}

/** The time after which the wave ([SyncStyle.Wave]) is as it began, in ms. */
internal const val SyncWaveLoopMs = 6_000

/** One swell the wave is made of: how many crests it has round the ring, how often it goes round in a loop, and its share. */
private class Swell(val crests: Int, val rounds: Int, val share: Float, val shift: Float)

/**
 * The wave's swells, all going clockwise, which is the way the wave flows. As on open water the long ones go round
 * faster than the short ones, so crests overtake each other, and where two meet a higher one stands for a moment.
 */
private val Swells = listOf(Swell(5, 10, 0.42f, 0f), Swell(3, 8, 0.30f, 2.1f), Swell(8, 13, 0.16f, 1.3f), Swell(2, 6, 0.12f, 0.7f))

/** How far a swell leans the way it goes: its face ahead of a crest is steeper than its back, as a wave's that runs in is. */
private const val SwellLean = 0.15f

private const val SwellGain = 1.15f

/** The whole wave rises and sinks this many times in a loop, by this share of its height: its pulse. */
private const val WaveBreaths = 4
private const val WaveBreath = 0.2f

/**
 * How high the wave stands [angle] radians clockwise from twelve o'clock, [ms] after it started: 0 in its deepest
 * trough, 1 on its highest crest. Crests are narrower than troughs, as water's are.
 */
internal fun syncWave(angle: Float, ms: Float): Float {
    val turn = 2 * PI.toFloat() * ms / SyncWaveLoopMs
    var sum = 0f
    for (swell in Swells) {
        // Later in a swell is behind its crest: the sign is such that what rises slowly falls fast ahead of it.
        val at = swell.rounds * turn - swell.crests * angle + swell.shift
        sum += swell.share * (sin(at) - SwellLean * sin(2 * at)) / (1f + SwellLean)
    }
    // The swells are seldom all high in one place: with this much more, the highest crests reach the top.
    val high = (0.5f + 0.5f * SwellGain * sum).coerceIn(0f, 1f)
    return high * sqrt(high) * (1f - WaveBreath / 2 + WaveBreath / 2 * sin(WaveBreaths * turn))
}

/**
 * The wave is drawn three times over, each a little behind the one before it, lower and stronger: how much of the whole
 * height each has, how strong it is, and how long behind the first it is. The ones behind show past its crests as a
 * lighter water, so the edge is soft where it moves.
 */
private class Water(val height: Float, val alpha: Float, val behindMs: Float)

private val Waters = listOf(Water(1f, 0.16f, 300f), Water(0.8f, 0.34f, 150f), Water(0.6f, 1f, 0f))

/** How many straight pieces the wave's outline is drawn in: at a camera's size none is longer than a few px. */
private const val WavePieces = 120

/** The time both lights are drawn from: the least that is whole loops of the wave and whole returns of the light that goes round. */
private const val SyncLoopMs = 18_000

/** The time the syncing light is drawn from, in ms, going on while this is shown: read it where the light is drawn. */
@Composable
internal fun rememberSyncMs(): State<Float> = rememberInfiniteTransition(label = "sync light")
    .animateFloat(0f, SyncLoopMs.toFloat(), infiniteRepeatable(tween(SyncLoopMs, easing = LinearEasing)), label = "ms")

/**
 * Over every screen: a light along the edge of the camera's hole while a chat on screen is syncing ([CameraRingAsks]),
 * on a phone whose screen has such a hole ([hole]), moving in the chosen [style]. The hole is the one thing at the top
 * of the screen that is always there and never drawn on, so a light on its edge is seen at once and covers nothing.
 * With animations off it stands still. It is drawn only: the chat says "Syncing" to a screen reader.
 */
@Composable
internal fun CameraRing(hole: CameraHole? = rememberCameraHole(), motion: Float = rememberAnimatorScale(), style: SyncStyle = LocalSyncStyle.current) {
    val asked = CameraRingAsks.count > 0 && hole != null
    val moves = animates(motion)
    val there by animateFloatAsState(if (asked) 1f else 0f, if (moves) tween(if (asked) 300 else 400) else snap(), label = "camera ring")
    if (there == 0f || hole == null) return
    val ink = VeloTheme.colors.chrome.text
    val ms = if (moves) rememberSyncMs() else null
    Canvas(Modifier.fillMaxSize().testTag("camera-ring")) {
        val line = (if (style == SyncStyle.Wave) CameraLevel else CameraLine).toPx()
        // A crest stops short of the screen's top edge, which would cut it.
        val rise = minOf(CameraRise.toPx(), hole.y - hole.radius - 2 * line).coerceAtLeast(0f)
        drawSync(style, Offset(hole.x, hole.y), hole.radius, hole.radius * HoleUnder, line, rise, ink, ms?.value, there)
    }
}

/**
 * The syncing light in [style] round [middle], on the outside of an [edge] that far from it, [ms] after it started
 * (null: still). It is [line] thick outside the edge, and the wave's crests stand up to [rise] above that. It is drawn
 * [under] the edge too, that far inwards: nothing where the edge is a hole in the screen, and no gap where the hole is
 * smaller than it says.
 */
internal fun DrawScope.drawSync(style: SyncStyle, middle: Offset, edge: Float, under: Float, line: Float, rise: Float, ink: Color, ms: Float?, strength: Float) {
    when (style) {
        SyncStyle.Wave -> {
            val at = ms ?: 0f
            for (water in Waters) drawWave(middle, edge - under, edge + line, rise * water.height, ink.copy(alpha = water.alpha * strength), at - water.behindMs)
        }
        SyncStyle.Spin -> drawSpin(middle, edge, under, line, ink, ms?.let(::syncLight) ?: StillSyncLight, strength)
    }
}

/** Water between a ring [inner] from [middle] and the wave's outline, which is [level] from it in a trough and [rise] more on a crest. */
private fun DrawScope.drawWave(middle: Offset, inner: Float, level: Float, rise: Float, ink: Color, ms: Float) {
    val water = Path().apply { fillType = PathFillType.EvenOdd }
    for (piece in 0 until WavePieces) {
        val angle = 2 * PI.toFloat() * piece / WavePieces
        val out = level + rise * syncWave(angle, ms)
        // Twelve o'clock is straight up, and the angle goes clockwise from it.
        val x = middle.x + out * sin(angle)
        val y = middle.y - out * cos(angle)
        if (piece == 0) water.moveTo(x, y) else water.lineTo(x, y)
    }
    water.close()
    if (inner > 0f) water.addOval(Rect(middle, inner))
    drawPath(water, ink)
}

/**
 * One [light] going round: the whole ring faint, and the light's head with a tail that thins out behind it. The head
 * is a bead that swells as the light gathers at the end of a beat.
 */
private fun DrawScope.drawSpin(middle: Offset, edge: Float, under: Float, line: Float, ink: Color, light: SyncLight, strength: Float) {
    // One stroke from under the edge to the line's outside.
    val wide = Stroke(under + line)
    val radius = edge + (line - under) / 2
    drawCircle(ink.copy(alpha = 0.12f * strength), radius, middle, style = wide)
    // A sweep starts at three o'clock: turned back a quarter, its end, the light's head, is at twelve.
    rotate(light.head - 90f, middle) {
        val tail = Brush.sweepGradient(0f to Color.Transparent, 1f - light.tail / 360f to Color.Transparent, 1f to ink, center = middle)
        drawCircle(tail, radius, middle, alpha = strength, style = wide)
        val gathered = 1f - ((light.tail - TailLeast) / (TailMost - TailLeast)).coerceIn(0f, 1f)
        // Drawn under the edge too, the head is a bead on the edge itself, round whatever of it shows; else on the line.
        val bead = if (under > 0f) line else line / 2
        drawCircle(ink, bead * (1f + 0.5f * gathered * gathered), Offset(middle.x + edge + line / 2 - (bead - line / 2), middle.y), alpha = strength)
    }
}
