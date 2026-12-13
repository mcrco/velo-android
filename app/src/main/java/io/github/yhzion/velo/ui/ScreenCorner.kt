package io.github.yhzion.velo.ui

import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

/**
 * The margin at the sides of and under a box whose corners are [box] round, at the foot of a screen whose own are
 * [screen] round. Both curves turn about one point then, so the gap between them is as wide in the corner as along the
 * edges. [least] where that would be less, or the screen's corners are not known. All in px.
 */
internal fun cornerMargin(screen: Float, box: Float, least: Float): Float = maxOf(screen - box, least)

/**
 * The margin a box has [away] px off the screen's foot (over the keyboard, beside the rail): from [corner] in the
 * corners to [normal] once it is as far off as the [screen]'s corners are round, so that it follows a keyboard up.
 */
internal fun marginAway(corner: Float, normal: Float, screen: Float, away: Float): Float =
    if (screen <= 0f) (if (away < 1f) corner else normal) else corner + (normal - corner) * (away / screen).coerceIn(0f, 1f)

/** How far in from both edges a round corner reaches at its middle, as a share of its radius: 1 - 1/√2. */
internal const val CornerCut = 0.293f

/** How round the lower corners of the screen are under this window, in px; 0 where the phone does not say, or the window has no corner there. */
@Composable
internal fun screenCorner(): Float {
    val view = LocalView.current
    // The insets that bear the corners come anew with these.
    val config = LocalConfiguration.current
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    return remember(view, config, keyboard) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@remember 0f
        val insets = view.rootWindowInsets ?: return@remember 0f
        maxOf(insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0, insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0).toFloat()
    }
}

/**
 * Keeps what it holds [side] from the sides and [foot] from the bottom; where it lies in the screen's round lower
 * corners, as far from both as makes a box with corners of [box] follow them ([cornerMargin]).
 */
@Composable
internal fun Modifier.followsScreenCorners(box: Dp, side: Dp, foot: Dp, screen: Float = screenCorner()): Modifier {
    val view = LocalView.current
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // How far the place this fills is from the window's edges. The margins are inside it and do not move it.
    var away by remember { mutableStateOf(if (keyboard) Float.MAX_VALUE else 0f) }
    return onGloballyPositioned {
        val at = it.positionInWindow()
        val root = view.rootView
        away = maxOf(at.x, root.width - at.x - it.size.width, root.height - at.y - it.size.height).coerceAtLeast(0f)
    }.layout { measurable, constraints ->
        val corner = cornerMargin(screen, box.toPx(), side.toPx())
        val x = marginAway(corner, side.toPx(), screen, away).roundToInt()
        val y = marginAway(corner, foot.toPx(), screen, away).roundToInt()
        val placed = measurable.measure(constraints.offset(-2 * x, -y))
        layout(placed.width + 2 * x, constraints.constrainHeight(placed.height + y)) { placed.place(x, 0) }
    }
}
