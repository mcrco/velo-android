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
import androidx.compose.ui.graphics.Color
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
 * leaves it silent for a container that says the status itself. [dotsBackdrop], when set, draws the spinner on
 * their own opaque surface.
 */
@Composable
internal fun CaptionActivityMark(
    mark: RowMark?,
    indicator: TabIndicator?,
    unit: Dp,
    tag: String,
    scale: Float = 1f,
    spoken: Boolean = true,
    dotsBackdrop: Color? = null,
) {
    when (mark) {
        RowMark.Working -> WorkingSpinner(
            unit * 11,
            Modifier.testTag("$tag-working"),
            description = if (spoken) indicator?.description ?: TabIndicator.Working.description else null,
            surfaceBackdrop = dotsBackdrop,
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

/** How often the spinner's phase is read, in ms: about fifteen times a second. */
internal const val DotStepMs = 66

/** The spinner's phase at [uptimeMs] of the clock: the dot of its edge the light is on, 0 to [SpinnerSteps]. */
internal fun spinnerPhase(uptimeMs: Long): Float = (uptimeMs % (SpinnerSteps.toLong() * SpinnerStepMs)).toFloat() / SpinnerStepMs

/**
 * The working mark: three rows of three small dots in the accent, [side] across, a light going round their edge with a
 * tail. A screen reader hears [description] once for all of them; null is for a row whose second line says it.
 *
 * In the live caption [surfaceBackdrop] is the solid colour behind the mark. Only the dots' surface
 * needs a new buffer there; scrolling rows and overview cards keep drawing into their own canvas.
 */
@Composable
internal fun WorkingSpinner(
    side: Dp, modifier: Modifier = Modifier, description: String? = TabIndicator.Working.description,
    surfaceBackdrop: Color? = null,
) {
    val accent = VeloTheme.surface.accent
    val mark = modifier.size(side).clearAndSetSemantics { if (description != null) contentDescription = description }
    if (surfaceBackdrop != null) {
        // Keep the accessible mark on the row, not on the native view inside it.
        Box(mark) { CaptionSpinnerSurface(Modifier.matchParentSize(), accent, surfaceBackdrop) }
        return
    }
    val phase = produceState(0f) {
        while (true) {
            value = spinnerPhase(SystemClock.uptimeMillis())
            delay(DotStepMs.toLong())
        }
    }
    Canvas(mark) {
        forEachSpinnerDot(size.minDimension, phase.value) { x, y, radius, alpha -> drawCircle(accent.copy(alpha = alpha), radius, Offset(x, y)) }
    }
}

/** A small opaque SurfaceView behind the window: menus and notices still draw over it. The
 * onSurface coroutine is cancelled when the surface is destroyed, including on backgrounding. */
@Composable
private fun CaptionSpinnerSurface(modifier: Modifier, accent: Color, backdrop: Color) {
    val ink by rememberUpdatedState(accent.toArgb())
    val background by rememberUpdatedState(backdrop.toArgb())
    AndroidExternalSurface(modifier) {
        onSurface { surface, _, _ ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            while (isActive) {
                // A software canvas made SurfaceFlinger GPU-compose this layer on the Velvet.
                val canvas = surface.lockHardwareCanvas()
                try {
                    drawCaptionSpinner(canvas, paint, ink, background, spinnerPhase(SystemClock.uptimeMillis()))
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                delay(DotStepMs.toLong())
            }
        }
    }
}

/** Paint the whole buffer, including the gaps: the window leaves a hole the size of the mark. */
internal fun drawCaptionSpinner(canvas: android.graphics.Canvas, paint: Paint, accent: Int, backdrop: Int, phase: Float) {
    canvas.drawColor(backdrop)
    paint.color = accent
    forEachSpinnerDot(minOf(canvas.width, canvas.height).toFloat(), phase) { x, y, radius, alpha ->
        paint.alpha = (255 * alpha).roundToInt()
        canvas.drawCircle(x, y, radius, paint)
    }
}

/** The dots of a spinner [side] px across: the outer ones touch its sides, and the gaps are half a dot. */
private inline fun forEachSpinnerDot(side: Float, phase: Float, draw: (Float, Float, Float, Float) -> Unit) {
    val radius = side / 8
    repeat(9) { index -> draw(radius + index % 3 * 3 * radius, radius + index / 3 * 3 * radius, radius, spinnerDotAlpha(phase, index)) }
}
