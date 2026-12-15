package io.github.yhzion.velo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

// The motion of the chat screens on a phone: the chat list and a chat take turns as a pushed screen and the one under
// it do, what is said comes in and moves up, and a disc gives way under the finger. All of it is still while Android's
// animations are off (Developer options, or Remove animations in Accessibility: [rememberAnimatorScale]).

/** How long a screen takes to come in. */
internal const val ScreenInMs = 260

/** How far a screen comes from: a short way, so that it reads as the next screen and not as a sheet. */
internal val ScreenInFrom = 28.dp

/**
 * The content comes in from [from] (negative: from the start, as the screen under a pushed one comes back) and out of
 * nothing, once, as it is first composed. Only the drawing moves: nothing is laid out again on its frames.
 */
@Composable
internal fun Modifier.screenIn(from: Dp): Modifier {
    val moves = animates(rememberAnimatorScale())
    val shown = remember { Animatable(if (moves) 0f else 1f) }
    LaunchedEffect(Unit) { if (shown.value < 1f) shown.animateTo(1f, tween(ScreenInMs, easing = LinearOutSlowInEasing)) }
    val px = with(LocalDensity.current) { from.toPx() }
    return graphicsLayer {
        val p = shown.value
        translationX = px * (1f - p)
        alpha = p
    }
}

/** How long a new message takes to fade in, and one that goes to fade out. */
private const val ItemInMs = 220
private const val ItemOutMs = 150

/**
 * An item of the conversation: a message that comes fades in, the ones before it move up on a spring, and one that goes
 * (a message sent, once the conversation has it) fades out. Still while animations are off ([motion]).
 */
internal fun Modifier.chatItem(scope: LazyItemScope, motion: Float): Modifier = with(scope) {
    if (!animates(motion)) animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    else animateItem(fadeInSpec = tween(ItemInMs, easing = FastOutSlowInEasing), fadeOutSpec = tween(ItemOutMs),
        placementSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, IntOffset.VisibilityThreshold))
}

/** How small a disc gets under the finger. */
private const val PressedScale = 0.88f

/** Draws what it holds a little smaller while [interaction] is pressed, and lets it spring back. */
@Composable
internal fun Modifier.givesWay(interaction: InteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val moves = animates(rememberAnimatorScale())
    val scale by animateFloatAsState(if (pressed && moves) PressedScale else 1f,
        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
