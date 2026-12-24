package io.github.yhzion.velo.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.chat.ChatItem
import io.github.yhzion.velo.ui.theme.Feel
import io.github.yhzion.velo.ui.theme.VeloTheme
import io.github.yhzion.velo.ui.theme.rememberFeel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// When things were said, as a messaging app has it: a line with the time over a message that comes after a pause or on
// another day, and every message's own time at its end while the conversation is pulled to the left.

/** How long a pause is before what comes after it is dated over it. */
internal const val ChatPauseMs = 30 * 60 * 1000L

/**
 * The entries of [items] (oldest first) that a time line goes over: the first one with a date, and each one that comes
 * [pauseMs] or more after the one with a date before it, or on another day in [zone].
 */
internal fun chatTimeHeads(items: List<ChatItem>, zone: ZoneId, pauseMs: Long = ChatPauseMs): Set<String> {
    val heads = HashSet<String>()
    var last: Long? = null
    for (item in items) {
        val at = item.at ?: continue
        val before = last
        if (before == null || at - before >= pauseMs || day(before, zone) != day(at, zone)) heads += item.id
        last = at
    }
    return heads
}

private fun day(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

/** The hour of [at], in the 24-hour clock with [h24]. */
internal fun chatClock(at: Long, zone: ZoneId, locale: Locale, h24: Boolean): String =
    DateTimeFormatter.ofPattern(if (h24) "H:mm" else "h:mm a", locale).format(Instant.ofEpochMilli(at).atZone(zone)).replace(' ', ' ')

/** What the time line says of [at], [now] being now: the hour today, and the day before it on other days. */
internal fun chatTimeHead(at: Long, now: Long, zone: ZoneId, locale: Locale, h24: Boolean): String {
    val then = Instant.ofEpochMilli(at).atZone(zone)
    val days = ChronoUnit.DAYS.between(then.toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
    val clock = chatClock(at, zone, locale, h24)
    val date = when {
        days == 0L -> return clock
        days == 1L -> "Yesterday"
        days in 2..6 -> DateTimeFormatter.ofPattern("EEEE", locale).format(then)
        then.year == Instant.ofEpochMilli(now).atZone(zone).year -> DateTimeFormatter.ofPattern("EEE, MMM d", locale).format(then)
        else -> DateTimeFormatter.ofPattern("MMM d, yyyy", locale).format(then)
    }
    return "$date $clock"
}

/** How the times are written on this phone: its zone, its language and its clock. Read once per screen. */
internal class ChatClock(val zone: ZoneId, val locale: Locale, val h24: Boolean) {
    fun clock(at: Long) = chatClock(at, zone, locale, h24)
    fun head(at: Long) = chatTimeHead(at, System.currentTimeMillis(), zone, locale, h24)
}

@Composable
internal fun rememberChatClock(): ChatClock {
    val context = LocalContext.current
    val h24 = android.text.format.DateFormat.is24HourFormat(context)
    val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
    return remember(h24, locale) { ChatClock(ZoneId.systemDefault(), locale, h24) }
}

/** How far the conversation is pulled to the left at most: as wide as an hour is written small. */
internal val ChatTimesWidth = 64.dp

/** How far the conversation is pulled to the left, for the times at its end. Only drawing reads it. */
@Stable
internal class ChatPull(private val scope: CoroutineScope, private val most: Float) {
    var px by mutableFloatStateOf(0f)
        private set
    private var back: Job? = null
    /** How much of the times shows, from 0 to 1. */
    val part: Float get() = if (most <= 0f) 0f else px / most
    val widest: Float get() = most

    /** Pulled [by] more to the right (negative: to the left); true when that pulls it all the way. */
    fun drag(by: Float): Boolean {
        back?.cancel()
        val before = px
        px = (before - by).coerceIn(0f, most)
        return px >= most && before < most
    }

    fun letGo(moves: Boolean) {
        back?.cancel()
        if (!moves) { px = 0f; return }
        back = scope.launch { animate(px, 0f, animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { v, _ -> px = v } }
    }
}

@Composable
internal fun rememberChatPull(): ChatPull {
    val scope = rememberCoroutineScope()
    val most = with(LocalDensity.current) { ChatTimesWidth.toPx() }
    return remember(scope, most) { ChatPull(scope, most) }
}

/**
 * The conversation follows a finger that moves to the left, and goes back when it lifts. What a child takes first stays
 * its own: the list's scrolling up and down, a wide code block's scrolling sideways, a selection. A finger that moves to
 * the right is left to whatever else wants it.
 */
@Composable
internal fun Modifier.pullsForTimes(pull: ChatPull, moves: Boolean): Modifier {
    val feel = rememberFeel()
    return pointerInput(pull, moves) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                if (over < 0f) {
                    change.consume()
                    if (pull.drag(over)) feel(Feel.Step)
                }
            } ?: return@awaitEachGesture
            horizontalDrag(start.id) { change ->
                val dx = change.position.x - change.previousPosition.x
                if (pull.drag(dx)) feel(Feel.Step)
                change.consume()
            }
            pull.letGo(moves)
        }
    }
}

/** An entry of the conversation, moved left with [pull], and its time [at] coming in from the right as it does. */
@Composable
internal fun Pulled(pull: ChatPull, at: String?, top: Dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.graphicsLayer { translationX = -pull.px }) { content() }
        if (at != null) Text(at, Modifier.align(Alignment.TopEnd).padding(top = top).clearAndSetSemantics { }.graphicsLayer {
            translationX = pull.widest - pull.px
            alpha = pull.part
        }, color = VeloTheme.surface.secondary, style = VeloTheme.type.caption, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    }
}

/** The time line over an entry that comes after a pause. */
@Composable
internal fun TimeHead(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(bottom = VeloTheme.space.s8), color = VeloTheme.surface.secondary, style = VeloTheme.type.caption,
        textAlign = TextAlign.Center, maxLines = 1)
}
