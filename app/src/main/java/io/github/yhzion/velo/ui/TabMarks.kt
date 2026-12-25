package io.github.yhzion.velo.ui

import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import io.github.yhzion.velo.ui.theme.VeloTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/**
 * The offline mark drawn at the end of a disconnected tab's row or caption. A screen reader hears
 * [description]; null is for a row whose second line says it.
 */
@Composable
internal fun OfflineMark(
    markHeight: Dp = VeloTheme.sizes.statusIcon,
    description: String? = TabIndicator.Offline.description,
    modifier: Modifier = Modifier,
) {
    Icon(Icons.Default.CloudOff, description, modifier.size(markHeight), tint = VeloTheme.surface.secondary)
}

/**
 * The activity mark at the end of a caption ([TabCaption]) or a minimized pane's capsule ([MinimizedPanes]): the
 * working spinner, a waiting dot, or the offline mark ([RowMark]). [unit] is one board unit beside the text (scaled by
 * [scale] for larger captions). When [spoken] is true, each mark carries its own screen-reader description; false
 * leaves it silent for a container that says the status itself. [spinnerBackdrop], when set, draws the spinner on
 * its own opaque surface.
 */
@Composable
internal fun CaptionActivityMark(
    mark: RowMark?,
    indicator: TabIndicator?,
    unit: Dp,
    tag: String,
    scale: Float = 1f,
    spoken: Boolean = true,
    spinnerBackdrop: Color? = null,
) {
    when (mark) {
        RowMark.Working -> WorkingSpinner(
            unit * 11,
            Modifier.testTag("$tag-working"),
            description = if (spoken) indicator?.description ?: TabIndicator.Working.description else null,
            surfaceBackdrop = spinnerBackdrop,
        )
        RowMark.Waiting -> Box(
            Modifier.testTag("$tag-attention").size(unit * 8).background(VeloTheme.surface.warning, CircleShape)
                .then(if (spoken) Modifier.semantics { contentDescription = indicator?.description.orEmpty() } else Modifier),
        )
        RowMark.Offline -> OfflineMark(
            VeloTheme.sizes.statusIcon * scale,
            description = if (spoken) TabIndicator.Offline.description else null,
            modifier = Modifier.testTag("$tag-offline"),
        )
        null -> Unit
    }
}

/** How often the ring's turn is read, in ms: about thirty times a second. */
internal const val RingStepMs = 33

/** A turn of the working ring, in ms. */
internal const val RingTurnMs = 850

/** The ring's line as a share of its side, the part of a turn that is lit, in degrees, and the strength of the rest. */
private const val RingLine = 0.12f
private const val RingArc = 96f
private const val RingRest = 0.2f

/** How far round the ring's lit part is at [uptimeMs] of the clock, in degrees from twelve o'clock. */
internal fun ringTurn(uptimeMs: Long): Float = (uptimeMs % RingTurnMs) * 360f / RingTurnMs

/**
 * The working mark: a thin ring [side] across in the row's grey, a quarter of it lit and going round. The chat draws
 * the same ring while a tool runs ([Working]). A screen reader hears [description] once; null is for a row whose second
 * line says it.
 *
 * In the live caption [surfaceBackdrop] is the solid colour behind the mark. Only the ring's surface
 * needs a new buffer there; scrolling rows and overview cards keep drawing into their own canvas.
 */
@Composable
internal fun WorkingSpinner(
    side: Dp, modifier: Modifier = Modifier, description: String? = TabIndicator.Working.description,
    surfaceBackdrop: Color? = null,
) {
    val ink = VeloTheme.surface.secondary
    val mark = modifier.size(side).clearAndSetSemantics { if (description != null) contentDescription = description }
    if (surfaceBackdrop != null) {
        // Keep the accessible mark on the row, not on the native view inside it.
        Box(mark) { CaptionSpinnerSurface(Modifier.matchParentSize(), ink, surfaceBackdrop) }
        return
    }
    val turn = produceState(ringTurn(SystemClock.uptimeMillis())) {
        while (true) {
            value = ringTurn(SystemClock.uptimeMillis())
            delay(RingStepMs.toLong())
        }
    }
    Canvas(mark) { drawWorkingRing(ink, turn.value) }
}

/** The ring, as wide as the canvas: all of it faint, and [RingArc] of it in [ink] from [turn] degrees past twelve o'clock. */
internal fun DrawScope.drawWorkingRing(ink: Color, turn: Float) {
    val line = size.minDimension * RingLine
    val across = size.minDimension - line
    val corner = Offset((size.width - across) / 2, (size.height - across) / 2)
    drawArc(ink.copy(alpha = ink.alpha * RingRest), 0f, 360f, false, corner, Size(across, across), style = Stroke(line))
    drawArc(ink, turn - 90f, RingArc, false, corner, Size(across, across), style = Stroke(line, cap = StrokeCap.Round))
}

/** A small opaque SurfaceView behind the window: menus and notices still draw over it. The
 * onSurface coroutine is cancelled when the surface is destroyed, including on backgrounding. */
@Composable
private fun CaptionSpinnerSurface(modifier: Modifier, ink: Color, backdrop: Color) {
    val line by rememberUpdatedState(ink.toArgb())
    val background by rememberUpdatedState(backdrop.toArgb())
    AndroidExternalSurface(modifier) {
        onSurface { surface, _, _ ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            while (isActive) {
                // A software canvas made SurfaceFlinger GPU-compose this layer on the Velvet.
                val canvas = surface.lockHardwareCanvas()
                try {
                    drawCaptionSpinner(canvas, paint, line, background, ringTurn(SystemClock.uptimeMillis()))
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                delay(RingStepMs.toLong())
            }
        }
    }
}

/** Paint the whole buffer, the ring's middle too: the window leaves a hole the size of the mark. */
internal fun drawCaptionSpinner(canvas: android.graphics.Canvas, paint: Paint, ink: Int, backdrop: Int, turn: Float) {
    canvas.drawColor(backdrop)
    val side = minOf(canvas.width, canvas.height).toFloat()
    val line = side * RingLine
    val half = (side - line) / 2
    val x = canvas.width / 2f
    val y = canvas.height / 2f
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = line
    paint.color = ink
    val whole = paint.alpha
    paint.strokeCap = Paint.Cap.BUTT
    paint.alpha = (whole * RingRest).roundToInt()
    canvas.drawCircle(x, y, half, paint)
    paint.alpha = whole
    paint.strokeCap = Paint.Cap.ROUND
    canvas.drawArc(x - half, y - half, x + half, y + half, turn - 90f, RingArc, false, paint)
}
