package io.github.yhzion.velo.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.tan

// The app's mark: a terminal's block cursor leaning forward, lit, and its shade leaning back from the same foot, so that
// the two make the V of Velo. It is the picture of the launcher icon (res/drawable/ic_launcher_foreground.xml, drawn
// from the same numbers), the splash opens into it (ui/Splash.kt), and the start screen shows it beside the wordmark.

/** The mark's measures, in the units of the launcher icon's 108 × 108 canvas, where the icon draws it at this size. */
object MarkShape {
    /** How wide an arm is. */
    const val Arm = 14.5f

    /** How tall the mark is. */
    const val Height = 40f

    /** How far an arm's top stands to the side of its foot when the mark is open, as a share of the height: 19.5°. */
    const val Lean = 0.354119f

    /** The radius of an arm's corners. */
    const val Corner = 2.7f

    /** How wide the open mark is: both arms' lean and one arm's width, since they stand on one foot. */
    const val Width = 2 * Height * Lean + Arm
}

/** The mark's colours on one ground. Each arm is filled from its top's colour down to its foot's. */
@Immutable
data class MarkColors(val cursorTop: Color, val cursorFoot: Color, val shadeTop: Color, val shadeFoot: Color)

/** On a dark ground, the icon's: the cursor is light itself, white cooling to blue, and its shade a faint grey-blue. */
val MarkOnDark = MarkColors(
    cursorTop = Color(0xFFFFFFFF), cursorFoot = Color(0xFF86A9FF),
    shadeTop = Color(0x6BA3AED0), shadeFoot = Color(0x29A3AED0),
)

/** On a light ground the cursor is the blue, deepening to its foot, and its shade the icon's ink, as faint. */
val MarkOnLight = MarkColors(
    cursorTop = Color(0xFF6E9BFF), cursorFoot = Color(0xFF2F5FE0),
    shadeTop = Color(0x381D2236), shadeFoot = Color(0x121D2236),
)

/** The mark's colours on the ground of the appearance shown ([VeloTheme.colors]). */
val VeloTheme.markColors: MarkColors get() = if (colors.dark) MarkOnDark else MarkOnLight

/** One rounded corner of an arm: a curve from [start] to [end] with the control points [c1] and [c2]. */
@Immutable
data class MarkCorner(val start: Offset, val c1: Offset, val c2: Offset, val end: Offset)

/**
 * One arm of the mark as its four corners, clockwise from the top left: a block standing with the middle of its foot at
 * [foot], [unit] px to a unit of [MarkShape], its top [lean] of the full lean to the right (to the left when negative;
 * 0 stands upright). Each corner is rounded by a circle of the same radius, whatever its angle, so the block keeps its
 * corners as it leans. Straight lines join one corner's end to the next one's start.
 */
fun markArm(foot: Offset, unit: Float, lean: Float): List<MarkCorner> {
    val w = MarkShape.Arm * unit
    val h = MarkShape.Height * unit
    val r = MarkShape.Corner * unit
    val dx = h * MarkShape.Lean * lean
    val points = listOf(
        Offset(foot.x - w / 2 + dx, foot.y - h), Offset(foot.x + w / 2 + dx, foot.y - h),
        Offset(foot.x + w / 2, foot.y), Offset(foot.x - w / 2, foot.y),
    )
    return points.indices.map { i ->
        val p = points[i]
        val before = (points[(i + points.size - 1) % points.size] - p).let { it / hypot(it.x, it.y) }
        val after = (points[(i + 1) % points.size] - p).let { it / hypot(it.x, it.y) }
        // The arc turns by what the corner lacks of a straight line; its ends are where the circle touches the sides.
        val turn = Math.PI.toFloat() - acos((before.x * after.x + before.y * after.y).coerceIn(-1f, 1f))
        val start = p + before * (r * tan(turn / 2))
        val end = p + after * (r * tan(turn / 2))
        // A cubic's handles for a circular arc, as a share of the way from each end to the corner's point.
        val handle = 4f / 3f * tan(turn / 4) / tan(turn / 2)
        MarkCorner(start, start + (p - start) * handle, end + (p - end) * handle, end)
    }
}

private fun List<MarkCorner>.toPath(): Path = Path().also { path ->
    forEachIndexed { i, c ->
        if (i == 0) path.moveTo(c.start.x, c.start.y) else path.lineTo(c.start.x, c.start.y)
        path.cubicTo(c.c1.x, c.c1.y, c.c2.x, c.c2.y, c.end.x, c.end.y)
    }
    path.close()
}

/**
 * Draws the mark [height] px tall, standing with the middle of its foot at [foot]. [open] is how far its arms lean
 * apart: 0 is the cursor alone, upright, its shade hidden behind it, and 1 is the V. [cursor] and [shade] are the two
 * arms' opacities, over their colours' own.
 */
fun DrawScope.drawMark(colors: MarkColors, foot: Offset, height: Float, open: Float = 1f, cursor: Float = 1f, shade: Float = 1f) {
    val unit = height / MarkShape.Height
    val top = foot.y - height
    if (shade > 0f && open > 0f) {
        drawPath(markArm(foot, unit, -open).toPath(), Brush.verticalGradient(listOf(colors.shadeTop, colors.shadeFoot), top, foot.y), alpha = shade)
    }
    if (cursor > 0f) {
        drawPath(markArm(foot, unit, open).toPath(), Brush.verticalGradient(listOf(colors.cursorTop, colors.cursorFoot), top, foot.y), alpha = cursor)
    }
}

/**
 * The app's mark, scaled to fit [modifier]'s size and centred, as SVG's "meet" does. Decorative: the wordmark beside it
 * names the app.
 */
@Composable
fun AppMark(modifier: Modifier = Modifier) {
    val colors = VeloTheme.markColors
    Canvas(modifier) {
        val height = minOf(size.height, size.width * MarkShape.Height / MarkShape.Width)
        drawMark(colors, Offset(size.width / 2, (size.height + height) / 2), height)
    }
}
