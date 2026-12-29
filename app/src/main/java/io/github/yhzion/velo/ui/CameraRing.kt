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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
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
 * How the light that says a chat is syncing moves (Settings, Appearance, Syncing animation): the ring as a soft jelly
 * that drops well up out of, each on another side, or one light going round it in beats.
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
 * Round the camera, outside the hole's edge: how thick the light that goes round is, how thick the wave is where it
 * lies flat, and how high above that its tallest drop stands, where the screen's top leaves it the room.
 */
private val CameraLine = 1.5.dp
private val CameraLevel = 1.dp
private val CameraRise = 4.6.dp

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

/**
 * The wave ([SyncStyle.Wave]) is the ring as a soft jelly. A drop wells up out of the edge on one side; most are then
 * drawn out taller and let go, and as a drop sinks back the whole ring quivers. One comes about every 1.7 s, each on
 * another side and of its own size, and under them the ring wobbles slowly, so it is never quite at rest. After this
 * long, in ms, it is as it began.
 */
internal const val SyncWaveLoopMs = 10_200

/**
 * One drop of the loop: when it [begins], in ms; which way it leans ([toward], in degrees past twelve o'clock); how
 * high it wells up ([swell]) and how high it is then drawn out ([pull]; 0: it is not), both in dp round a camera
 * before [JellySize]; how quickly it does all that ([pace]; 1: in the times below); and how many degrees its top
 * leans over as it is drawn ([lean]).
 */
internal class SyncDrop(val begins: Float, val toward: Float, val swell: Float, val pull: Float, val pace: Float, val lean: Float)

/** The loop's drops: 1.6 to 1.8 s apart, each well away from the one before, four of the six drawn out. */
internal val SyncDrops = listOf(
    SyncDrop(0f, 20f, 2.6f, 3.75f, 0.9f, 1.5f),
    SyncDrop(1_700f, 175f, 1.9f, 0f, 0.95f, 0f),
    SyncDrop(3_300f, 255f, 2.35f, 3.5f, 0.9f, -1.5f),
    SyncDrop(5_100f, 100f, 2.85f, 0f, 0.85f, 0f),
    SyncDrop(6_750f, 320f, 2.2f, 3.85f, 0.9f, 1.5f),
    SyncDrop(8_500f, 205f, 2.45f, 3.6f, 0.9f, 1.5f),
)

/**
 * The size the jelly was chosen at, which the drops' heights are multiplied by, and how high its tallest drop then
 * stands, in dp round a camera: the outline is measured in parts of that ([SyncWave.heightAt]).
 */
private const val JellySize = 1.2f
private const val JellyFull = 4.6f

/** A drop is done this long after it began, in ms: what is left of it then is too little to see. */
private const val DropOverMs = 5_200f

/** A drop wells up as on a spring let go: quickly, a little past its height, and back to it. */
private const val WellPeriod = 800f
private const val WellDamping = 0.55f

/**
 * A drop is drawn out from this long after it began, for this long, in ms. It is slow to start, and what is drawn out
 * takes this share of the drop's height with it.
 */
private const val PullBegins = 420f
private const val PullLasts = 700f
private const val PullEnds = PullBegins + PullLasts
private const val PullEase = 1.6f
private const val PullTakes = 0.35f

/** Let go, what was drawn out springs back, softly, and the drop under it sinks away after a moment, over this long. */
private const val ReleasePeriod = 620f
private const val ReleaseDamping = 0.6f
private const val SinkWaits = 80f
private const val SinkLasts = 1_000f

/** A drop that is not drawn out stands this long and then sinks away over this long. */
private const val PlainHolds = 650f
private const val PlainSinks = 2_000f

/** While it is drawn, a drop's top wavers this many degrees to each side, once in this long, and eases in and out of that. */
private const val Waver = 1.5f
private const val WaverPeriod = 520f
private const val WaverEases = 200f

/**
 * How far to each side a drop reaches, in degrees, and how much further for each dp of its height: a taller drop is
 * wider. What is drawn out of it is narrow at its top and falls off over this many degrees, wide enough that the
 * outline has no corner.
 */
private const val DropWide = 42f
private const val DropWider = 8f
private const val PullWide = 28f

/**
 * A drop that lets go sets the ring quivering: two bulges a quarter turn from the drop, then two at the drop and
 * opposite it, and so on, one swing in this long, fading over this long, this many dp for each dp let go. A faster,
 * fainter quiver of three bulges goes with it. A drop that is not drawn out pushes less, as it reaches its height.
 */
private const val QuiverPeriod = 760f
private const val QuiverFades = 900f
private const val QuiverGain = 0.5f
private const val QuiverThree = 0.5f
private const val QuiverThreePeriod = 0.56f
private const val QuiverThreeFades = 0.62f
private const val QuiverWaits = 30f
private const val PlainPushAt = 480f
private const val PlainPush = 0.6f

/**
 * Under the drops the ring wobbles all the time: two bulges swinging out and in this many times a loop while they go
 * half round, and three, fainter, this many times while they go a third of the way back.
 */
private const val Idle = 0.38f
private const val IdleTwo = 1.05f
private const val IdleThree = 0.5f
private const val IdleTwoSwings = 6
private const val IdleThreeSwings = 8

/** A wobble is lifted by about as much as it dips, short of this many dp, so the ring bulges out and is not cut into. */
private const val LiftShort = 0.15f

private const val Degree = 0.017453292f
private const val Turn = 6.2831855f

/** Where a thing let go towards 1 from rest is after [ms], on a spring that swings once in [period] ms. */
private fun sprung(ms: Float, period: Float, damping: Float): Float {
    if (ms <= 0f) return 0f
    val pull = Turn / period
    val swing = pull * sqrt(1f - damping * damping)
    return 1f - exp(-damping * pull * ms) * (cos(swing * ms) + damping / sqrt(1f - damping * damping) * sin(swing * ms))
}

/** From 0 to 1 as [part] goes from 0 to 1, level at both ends. */
private fun smooth(part: Float): Float = part.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** The same, slower to leave and to arrive. */
private fun smoother(part: Float): Float = part.coerceIn(0f, 1f).let { it * it * it * (it * (6f * it - 15f) + 10f) }

/** How much the whole ring is lifted for a wobble of [high] dp. */
private fun lifted(high: Float): Float = sqrt(high * high + LiftShort * LiftShort) - LiftShort

/**
 * One rise of the outline at a moment: [high] dp where it is highest, [toward] that way in degrees past twelve
 * o'clock, falling off over [wide] degrees to each side. A drop is level at its top and at its foot; what is [pulled]
 * out of one is narrower at its top and has a long foot.
 */
internal class SyncLobe(val toward: Float, val high: Float, val wide: Float, val pulled: Boolean)

/**
 * The wave at a moment: the [lobes] that stand, and the wobble of the whole ring, which is [even] all round and has
 * two bulges ([cos2], [sin2]) and three ([cos3], [sin3]), all in dp round a camera.
 */
internal class SyncWave(val lobes: List<SyncLobe>, private val even: Float, private val cos2: Float, private val sin2: Float, private val cos3: Float, private val sin3: Float) {
    /**
     * How high the outline stands [angle] degrees clockwise from twelve o'clock, in parts of the tallest drop's
     * height: 0 where it lies flat, and a little under that where a wobble dips.
     */
    fun heightAt(angle: Float): Float {
        val turn = angle * Degree
        var high = even + cos2 * cos(2f * turn) + sin2 * sin(2f * turn) + cos3 * cos(3f * turn) + sin3 * sin(3f * turn)
        for (lobe in lobes) {
            val away = abs(((angle - lobe.toward) % 360f + 540f) % 360f - 180f)
            val part = away / lobe.wide
            if (lobe.pulled) {
                // Gone a quarter turn away, whatever its width.
                if (away >= 90f) continue
                val fade = cos(away * Degree)
                high += lobe.high / (1f + part * part) * fade * fade
            } else {
                if (part >= 1f) continue
                // Level at its top and where it meets the ring: a rise without an edge.
                val slope = cos(PI.toFloat() / 2 * part)
                high += lobe.high * slope * slope
            }
        }
        return high / JellyFull
    }
}

/** The wave with animations off: one drop standing towards twelve o'clock. */
internal val StillSyncWave = SyncWave(listOf(SyncLobe(0f, 3.1f, DropWide + DropWider * 3.1f, pulled = false)), 0f, 0f, 0f, 0f, 0f)

/** The wave [ms] after it started ([SyncWave]). */
internal fun syncWave(ms: Float): SyncWave {
    val lobes = ArrayList<SyncLobe>(4)
    var even = 0f
    var cos2 = 0f
    var sin2 = 0f
    var cos3 = 0f
    var sin3 = 0f

    /** A wobble of the whole ring: [two] dp of two bulges, one of them [twoAt] degrees round, and [three] of three, one at [threeAt]. */
    fun wobble(two: Float, twoAt: Float, three: Float, threeAt: Float) {
        even += lifted(two) + lifted(three)
        cos2 += two * cos(2f * twoAt * Degree)
        sin2 += two * sin(2f * twoAt * Degree)
        cos3 += three * cos(3f * threeAt * Degree)
        sin3 += three * sin(3f * threeAt * Degree)
    }

    for (drop in SyncDrops) {
        val since = ((ms - drop.begins) % SyncWaveLoopMs + SyncWaveLoopMs) % SyncWaveLoopMs
        if (since > DropOverMs) continue
        val t = since * drop.pace
        val swell = drop.swell * JellySize
        val welled = swell * sprung(t, WellPeriod, WellDamping)
        val dome: Float
        var pull = 0f
        var turn = 0f
        // What sets the ring quivering: how many dp, and how long ago in ms (not yet, while that is under 0).
        val push: Float
        val pushed: Float
        if (drop.pull > 0f) {
            val top = drop.pull * JellySize
            if (t < PullEnds) {
                val drawn = if (t < PullBegins) 0f else 1f - (1f - smooth((t - PullBegins) / PullLasts)).pow(PullEase)
                dome = welled * (1f - PullTakes * drawn)
                pull = (top - dome) * drawn
                push = 0f
                pushed = -1f
            } else {
                val held = swell * sprung(PullEnds, WellPeriod, WellDamping) * (1f - PullTakes)
                push = top - held
                pull = push * (1f - sprung(t - PullEnds, ReleasePeriod, ReleaseDamping))
                dome = held * (1f - smoother((t - PullEnds - SinkWaits) / SinkLasts))
                pushed = (t - PullEnds - QuiverWaits) / drop.pace
            }
            turn = drop.lean * smooth((t - PullBegins) / PullLasts)
            if (t > PullBegins && t < PullEnds + WaverEases) {
                turn += Waver * sin(Turn * (t - PullBegins) / WaverPeriod) * smooth((t - PullBegins) / WaverEases) * (1f - smooth((t - PullEnds) / WaverEases))
            }
        } else {
            dome = welled * (1f - smoother((t - PlainHolds) / PlainSinks))
            push = PlainPush * swell
            pushed = (t - PlainPushAt) / drop.pace
        }
        if (dome > 0.005f) lobes += SyncLobe(drop.toward, dome, DropWide + DropWider * dome, pulled = false)
        if (abs(pull) > 0.005f) lobes += SyncLobe(drop.toward + turn, pull, PullWide, pulled = true)
        if (pushed > 0f) {
            // It starts by dipping where the drop was: what the drop let go of goes to its sides.
            val two = -QuiverGain * push * exp(-pushed / QuiverFades) * sin(Turn * pushed / QuiverPeriod)
            val three = -QuiverThree * QuiverGain * push * exp(-pushed / (QuiverThreeFades * QuiverFades)) * sin(Turn * pushed / (QuiverThreePeriod * QuiverPeriod))
            wobble(two, drop.toward, three, drop.toward)
        }
    }
    val loops = ms / SyncWaveLoopMs
    wobble(
        Idle * JellySize * IdleTwo * cos(Turn * IdleTwoSwings * loops), 180f * loops,
        Idle * JellySize * IdleThree * cos(Turn * IdleThreeSwings * loops + 1f), -(120f * loops + 40f),
    )
    return SyncWave(lobes, even, cos2, sin2, cos3, sin3)
}

/** How many straight pieces the wave's outline is drawn in: at a camera's size none is longer than a few px. */
private const val WavePieces = 180

/**
 * The time both lights are drawn from: whole loops of the wave (six) and whole returns of the light that goes round
 * (seventeen, of three beats each), so neither jumps where it starts again.
 */
internal const val SyncLoopMs = 61_200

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
        // A drop stops short of the screen's top edge, which would cut it.
        val rise = minOf(CameraRise.toPx(), hole.y - hole.radius - 2 * line).coerceAtLeast(0f)
        drawSync(style, Offset(hole.x, hole.y), hole.radius, hole.radius * HoleUnder, line, rise, ink, ms?.value, there)
    }
}

/**
 * The syncing light in [style] round [middle], on the outside of an [edge] that far from it, [ms] after it started
 * (null: still). It is [line] thick outside the edge, and the wave's tallest drop stands [rise] above that. It is drawn
 * [under] the edge too, that far inwards: nothing where the edge is a hole in the screen, and no gap where the hole is
 * smaller than it says.
 */
internal fun DrawScope.drawSync(style: SyncStyle, middle: Offset, edge: Float, under: Float, line: Float, rise: Float, ink: Color, ms: Float?, strength: Float) {
    when (style) {
        SyncStyle.Wave -> drawWave(middle, edge - under, edge + line, rise, ink.copy(alpha = ink.alpha * strength), ms?.let(::syncWave) ?: StillSyncWave)
        SyncStyle.Spin -> drawSpin(middle, edge, under, line, ink, ms?.let(::syncLight) ?: StillSyncLight, strength)
    }
}

/**
 * What lies between a ring [inner] from [middle] and the outline of the [wave], which is [level] from it where it lies
 * flat and [rise] more at the top of its tallest drop.
 */
private fun DrawScope.drawWave(middle: Offset, inner: Float, level: Float, rise: Float, ink: Color, wave: SyncWave) {
    val water = Path().apply { fillType = PathFillType.EvenOdd }
    for (piece in 0 until WavePieces) {
        val degrees = 360f * piece / WavePieces
        val angle = degrees * PI.toFloat() / 180f
        val out = level + rise * wave.heightAt(degrees)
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
