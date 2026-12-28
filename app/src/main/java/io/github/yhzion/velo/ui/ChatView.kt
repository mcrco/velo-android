package io.github.yhzion.velo.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.yhzion.velo.chat.AgentReply
import io.github.yhzion.velo.chat.ChatItem
import io.github.yhzion.velo.chat.ChatMissing
import io.github.yhzion.velo.chat.ChatNote
import io.github.yhzion.velo.chat.ScreenPrompt
import io.github.yhzion.velo.chat.ToolCall
import io.github.yhzion.velo.chat.ToolDetail
import io.github.yhzion.velo.chat.ToolKind
import io.github.yhzion.velo.chat.ToolRun
import io.github.yhzion.velo.chat.UserMessage
import io.github.yhzion.velo.chat.runSummary
import io.github.yhzion.velo.chat.toolDetails
import io.github.yhzion.velo.chat.toolSummary
import io.github.yhzion.velo.ui.theme.ButtonKind
import io.github.yhzion.velo.ui.theme.Feel
import io.github.yhzion.velo.ui.theme.rememberFeel
import io.github.yhzion.velo.ui.theme.Capsule
import io.github.yhzion.velo.ui.theme.GlassIconButton
import io.github.yhzion.velo.ui.theme.MenuItem
import io.github.yhzion.velo.ui.theme.RowIconButton
import io.github.yhzion.velo.ui.theme.TabTile
import io.github.yhzion.velo.ui.theme.TileBrand
import io.github.yhzion.velo.ui.theme.VeloButton
import io.github.yhzion.velo.ui.theme.VeloMenu
import io.github.yhzion.velo.ui.theme.VeloSurface
import io.github.yhzion.velo.ui.theme.VeloTheme
import io.github.yhzion.velo.ui.theme.glass
import io.github.yhzion.velo.ui.theme.glassControl
import io.github.yhzion.velo.ui.theme.rounded
import io.github.yhzion.velo.chat.ChatAgent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** What the chat's header says of the pane: its [title], the [host] it is on, and its program's [activity]. */
internal data class ChatHeading(val title: String, val host: String, val activity: String, val summary: String = "")

/** Another pane of the tab, for the header's menu. */
internal data class ChatSibling(val block: String, val label: String)

/** The reader that runs beside the agent (assets/chat/reader.pl). */
@Composable
internal fun rememberChatScript(): String {
    val assets = LocalContext.current.applicationContext.assets
    return remember(assets) { assets.open("chat/reader.pl").bufferedReader().use { it.readText() } }
}

/**
 * The chat of the agent in a pane, in the place of its terminal: what was said, as text to read, the question the
 * program waits at, and a box to write in. The terminal stays one tap away ([onTerminal]). While this is on screen
 * and [connected], it follows the conversation ([ChatPane.follow]) and the program's screen ([ChatPane.watch]).
 */
@Composable
internal fun ChatView(
    chat: ChatPane, heading: ChatHeading, connected: Boolean, siblings: List<ChatSibling>, field: FocusRequester, isCurrent: () -> Boolean,
    onTerminal: () -> Unit, onPane: (String) -> Unit, onReconnect: () -> Unit, onLink: (String, Boolean) -> Unit, modifier: Modifier = Modifier,
    /** False where the [WorkspaceBar] over it says what the header would. */
    header: Boolean = true,
) {
    val script = rememberChatScript()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(chat, connected, owner) {
        if (connected) owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { chat.follow(script) }
            chat.watch()
        }
    }
    ChatScreen(chat, heading, connected, siblings, field, isCurrent, onTerminal, onPane, onReconnect, onLink, modifier, header)
}

/** [ChatView] without what feeds it. */
@Composable
internal fun ChatScreen(
    chat: ChatPane, heading: ChatHeading, connected: Boolean, siblings: List<ChatSibling>, field: FocusRequester, isCurrent: () -> Boolean,
    onTerminal: () -> Unit, onPane: (String) -> Unit, onReconnect: () -> Unit, onLink: (String, Boolean) -> Unit, modifier: Modifier = Modifier,
    /** False where the [WorkspaceBar] over it says what the header would. */
    header: Boolean = true,
) {
    val link by rememberUpdatedState(onLink)
    // One object, so that no reply is drawn again for a new one.
    val onLinkOnce = remember { { target: String, shown: Boolean -> link(target, shown) } }
    val attach = rememberAttach(chat)
    val working = connected && chat.prompt == null && (chat.working || heading.activity == "working")
    FeelsTheTurn(working, chat.prompt)
    VeloSurface(VeloTheme.colors.chrome) {
        val c = VeloTheme.surface
        // The fill stays where it is, over the terminal behind the chat; what is on it comes in as the next screen does.
        Box(modifier.background(c.surface).testTag("chat")) { Column(Modifier.fillMaxSize().screenIn(ScreenInFrom)) {
            if (header) {
                Header(chat.agent, heading, connected, working, waiting = chat.prompt != null, siblings, onTerminal, onPane)
                Box(Modifier.fillMaxWidth().height(VeloTheme.sizes.edge).background(c.divider))
            }
            // Under the bar there is no line, nor over the message box: what is scrolled there goes out.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Messages(chat, heading, working, onTerminal, onReconnect, onLinkOnce, Modifier.fillMaxSize().fadesOut(c.surface, VeloTheme.space.s16, top = !header))
                // Over the fade of the top edge, which would put out the word.
                Syncing(connected && !chat.unreachable && !chat.current && chat.log != null, rememberAnimatorScale(), Modifier.align(Alignment.TopCenter))
            }
            // What is on screen is old, and nothing else says so; with nothing on screen, the empty chat does.
            if (connected && chat.unreachable && chat.log != null) Row(Modifier.fillMaxWidth().padding(start = VeloTheme.space.s20, end = VeloTheme.space.s12, top = VeloTheme.space.s8), verticalAlignment = Alignment.CenterVertically) {
                Text("New messages are not coming in.", Modifier.weight(1f), color = c.warning, style = VeloTheme.type.caption)
                VeloButton("Reconnect", onReconnect, small = true)
            }
            if (!connected) Row(Modifier.fillMaxWidth().padding(VeloTheme.space.s12), verticalAlignment = Alignment.CenterVertically) {
                Text("Not connected", Modifier.weight(1f), color = c.secondary, style = VeloTheme.type.body)
                VeloButton("Reconnect", onReconnect)
            } else {
                val scope = rememberCoroutineScope()
                val feel = rememberFeel()
                // The question grows in over the message box, and shrinks away once it is answered.
                val prompt = chat.prompt
                val asked = remember { arrayOfNulls<ScreenPrompt>(1) }
                if (prompt != null) asked[0] = prompt
                val moves = animates(rememberAnimatorScale())
                AnimatedVisibility(prompt != null,
                    enter = if (moves) fadeIn(tween(200)) + expandVertically(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Bottom) else EnterTransition.None,
                    exit = if (moves) fadeOut(tween(150)) + shrinkVertically(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Bottom) else ExitTransition.None) {
                    asked[0]?.let { shown ->
                        PromptCard(shown, chat.answering, onTerminal) { target -> feel(Feel.Confirm); scope.launch { chat.answer(shown, target) } }
                    }
                }
                MessageBox(chat, working, field, attach, isCurrent, sendAnswer = { prompt, target, text -> scope.launch { chat.answer(prompt, target, text) } })
            }
        } }
    }
}

/** How long a turn works before its end is felt: a short one is the person's own doing, and is seen. */
private const val FeltTurnMs = 3_000L

/** How long the turn has to stay over before its end is felt: the program can stop and go on at once. */
private const val TurnOverMs = 700L

/**
 * What is felt of the agent while its chat is on screen: a tap when it ends a turn that took a while, and a stronger
 * one when it stops at a question. Nothing for what was already so when the chat opened.
 */
@Composable
private fun FeelsTheTurn(working: Boolean, prompt: ScreenPrompt?) {
    val feel = rememberFeel()
    val since = remember { longArrayOf(0L) }
    LaunchedEffect(working) {
        if (working) since[0] = System.currentTimeMillis()
        else if (since[0] > 0L) {
            val took = System.currentTimeMillis() - since[0]
            delay(TurnOverMs)
            since[0] = 0L
            if (took >= FeltTurnMs) feel(Feel.Confirm)
        }
    }
    val asking = prompt != null
    val wasAsking = remember { booleanArrayOf(asking) }
    LaunchedEffect(asking) {
        if (asking && !wasAsking[0]) feel(Feel.ThresholdOn)
        wasAsking[0] = asking
    }
}

/** Draws [color] over the last [height] of what it holds, and over the first too with [top], less and less of it inwards: no line of text is cut. */
private fun Modifier.fadesOut(color: Color, height: Dp, top: Boolean): Modifier = drawWithCache {
    val h = height.toPx()
    val none = color.copy(alpha = 0f)
    val down = Brush.verticalGradient(listOf(color, none), 0f, h)
    val up = Brush.verticalGradient(listOf(none, color), size.height - h, size.height)
    onDrawWithContent {
        drawContent()
        if (top) drawRect(down, size = Size(size.width, h))
        drawRect(up, Offset(0f, size.height - h), Size(size.width, h))
    }
}

/** The tile of an agent's program, as the sidebar has it. */
internal val ChatAgent.brand: TileBrand get() = when (this) {
    ChatAgent.Claude -> TileBrand.Claude
    ChatAgent.Codex -> TileBrand.Codex
    ChatAgent.Agy -> TileBrand.Antigravity
}

@Composable
private fun Header(
    agent: ChatAgent, heading: ChatHeading, connected: Boolean, working: Boolean, waiting: Boolean, siblings: List<ChatSibling>,
    onTerminal: () -> Unit, onPane: (String) -> Unit,
) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    Row(Modifier.fillMaxWidth().heightIn(min = VeloTheme.sizes.row).padding(start = space.s16, end = space.s4), verticalAlignment = Alignment.CenterVertically) {
        TabTile(agent.brand, contentDescription = agent.label, centred = true)
        Spacer(Modifier.width(space.s12))
        Column(Modifier.weight(1f)) {
            Text(heading.title.ifEmpty { agent.label }, Modifier.semantics { heading() }, color = c.text, style = VeloTheme.type.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val state = chatStateWord(connected, waiting, working, heading.activity)
            Text(listOfNotNull(state, heading.host.ifEmpty { null }).joinToString(" · "), color = if (waiting && connected) c.warning else c.secondary,
                style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (siblings.isNotEmpty()) Box {
            var menu by remember { mutableStateOf(false) }
            RowIconButton(Icons.Default.GridView, "Other panes of this tab", { menu = true })
            VeloMenu(menu, { menu = false }) {
                for (s in siblings) MenuItem(s.label, { menu = false; onPane(s.block) })
            }
        }
        RowIconButton(Icons.Default.Terminal, "Show the terminal", onTerminal, Modifier.testTag("chat-terminal"))
    }
}

@Composable
private fun Messages(chat: ChatPane, heading: ChatHeading, working: Boolean, onTerminal: () -> Unit, onReconnect: () -> Unit, onLink: (String, Boolean) -> Unit, modifier: Modifier) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val log = chat.log
    val sent = chat.sent
    val entries = chat.entries
    if (log == null || entries.isEmpty() && sent.isEmpty()) {
        Column(modifier.padding(space.s24), Arrangement.Center, Alignment.CenterHorizontally) {
            val (title, text) = when {
                log == null && chat.unreachable -> "Cannot reach ${heading.host.ifEmpty { "the computer" }}" to
                    "The connection that was open still works, but no new one can be made. If the computer has a new name or address, remove it from Velo and add it again."
                log == null && chat.phase == ChatPhase.Failed -> "No conversation to show" to "Velo could not read ${chat.agent.label}'s conversation on this machine. It will keep trying."
                log == null -> "Opening the conversation…" to null
                log.missing == ChatMissing.Unknown -> "No conversation to show" to "Velo cannot tell which conversation ${chat.agent.label} has open here."
                else -> "Nothing said yet" to "Write the first message to ${chat.agent.label}."
            }
            Text(title, color = c.text, style = VeloTheme.type.bodyStrong, textAlign = TextAlign.Center)
            if (text != null) Text(text, Modifier.padding(top = space.s4), color = c.secondary, style = VeloTheme.type.caption, textAlign = TextAlign.Center)
            if (log == null && chat.unreachable) VeloButton("Reconnect", onReconnect, Modifier.padding(top = space.s16), ButtonKind.Primary)
            else if (log == null && chat.phase == ChatPhase.Failed || log?.missing == ChatMissing.Unknown) VeloButton("Show the terminal", onTerminal, Modifier.padding(top = space.s16))
        }
        return
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val motion = rememberAnimatorScale()
    val away by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 1 } }
    // A message from here goes to the end, wherever the person was reading.
    val mine = sent.size
    LaunchedEffect(mine) { if (mine > 0) list.scrollToItem(0) }
    val clock = rememberChatClock()
    val heads = remember(entries, clock) { chatTimeHeads(entries, clock.zone) }
    val pull = rememberChatPull()
    // The conversation fades in where "Opening the conversation…" was, and not again as it grows.
    BoxWithConstraints(modifier.screenIn(0.dp).pullsForTimes(pull, animates(motion))) {
        // A line of text is read well up to some 70 letters: on a wide screen the conversation stays in the middle.
        val side = maxOf(space.s20, (maxWidth - ReadingMost) / 2)
        val newest = entries.lastOrNull()?.id
        LazyColumn(Modifier.fillMaxSize().testTag("chat-messages"), list, reverseLayout = true,
            contentPadding = PaddingValues(horizontal = side, vertical = space.s16), verticalArrangement = Arrangement.spacedBy(space.s20)) {
            // Always there and always first, so that the list stays at its end as entries come in after it.
            item("end", "end") {
                Box(Modifier.fillMaxWidth().heightIn(min = 1.dp)) {
                    // A tool at work is named by its own line, just above.
                    val moves = animates(motion)
                    AnimatedVisibility(working, enter = if (moves) fadeIn(tween(200)) + expandVertically(tween(200)) else EnterTransition.None,
                        exit = if (moves) fadeOut(tween(150)) + shrinkVertically(tween(200)) else ExitTransition.None) {
                        val last = entries.lastOrNull() as? ToolRun
                        Working(heading.summary.takeIf { last == null }.orEmpty(), toolAtWork(last), moves)
                    }
                }
            }
            items(sent.asReversed(), { "sent-${it.at}" }, { "sent" }) {
                Box(Modifier.chatItem(this, motion)) { Bubble(it.text, pictures = 0, files = it.files, id = "sent-${it.at}", chat = chat, faint = true,
                    onEdit = if (chat.queued && it.text.isNotBlank()) ({ text -> scope.launch { chat.editQueued(text) } }) else null) }
            }
            items(entries.asReversed(), ChatItem::id, { it::class }) { item ->
                Column(Modifier.chatItem(this, motion)) {
                    val at = item.at
                    if (at != null && item.id in heads) TimeHead(clock.head(at))
                    // The hour stands by a message's first line, inside its bubble's padding for the person's.
                    Pulled(pull, at?.let(clock::clock), if (item is UserMessage) space.s12 else 0.dp) { Entry(item, chat, live = working && item.id == newest, onLink) }
                }
            }
            if (log.cut) item("cut", "note") { Note("Earlier messages are not shown") }
        }
        if (away) GlassIconButton(Icons.Default.KeyboardArrowDown, "Go to the newest message", { scope.launch { list.scrollToItem(0) } },
            Modifier.align(Alignment.BottomEnd).padding(space.s12))
    }
}

@Composable
private fun Entry(item: ChatItem, chat: ChatPane, live: Boolean, onLink: (String, Boolean) -> Unit) {
    when (item) {
        is UserMessage -> Bubble(item.text, pictures = item.images, files = emptyList(), id = item.id, chat = chat)
        is AgentReply -> SelectionContainer { MarkdownText(item.blocks, onLink, Modifier.fillMaxWidth()) }
        is ToolRun -> Tools(item, chat, live, onLink)
        is ChatNote -> Note(item.text)
    }
}

/** How long the conversation is read before that is shown: a quick one passes unseen, and nothing flickers. */
internal const val SyncingShownAfterMs = 400L

/** How deep the veil under the chat's own syncing light reaches down, and how much of that it covers whole: the light's place. */
private val SyncingVeilDepth = 88.dp
private const val SyncingVeilWhole = 0.45f

/** The chat's own syncing light: the box it is drawn in, the ring it goes round, its line, and how high its wave stands. */
private val SyncingLightBox = 30.dp
private val SyncingLightRing = 8.dp
private val SyncingLightLine = 1.5.dp
private val SyncingLightRise = 2.5.dp

/**
 * While the conversation is read anew ([ChatPane.current]): what is shown may not be the end of it yet. A light says so
 * without a word ([drawSync]), as a wave or as one light going round, whichever is chosen ([LocalSyncStyle]). On a
 * screen with a camera's [hole] at its top the light is on the hole's edge, over every screen ([CameraRing]), and
 * nothing is drawn in the chat. On any other the top of the chat clears into its own ground colour and the light is there. It
 * comes after [SyncingShownAfterMs], so a quick read passes unseen, and goes as soon as the whole conversation is in.
 * With animations off it holds still. A screen reader is told in words either way.
 */
@Composable
internal fun Syncing(syncing: Boolean, motion: Float, modifier: Modifier, hole: CameraHole? = rememberCameraHole()) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(syncing) {
        if (syncing) delay(SyncingShownAfterMs)
        shown = syncing
    }
    val moves = animates(motion)
    val c = VeloTheme.surface
    val tint = c.surface
    val there by animateFloatAsState(if (shown) 1f else 0f, if (moves) tween(if (shown) 450 else 350, easing = FastOutSlowInEasing) else snap(), label = "sync")
    if (shown && hole != null) AsksForCameraRing()
    if (there == 0f) return
    val drop = VeloTheme.space.s8
    Box(modifier.fillMaxWidth().height(SyncingVeilDepth).testTag("chat-syncing")
        .clearAndSetSemantics { contentDescription = "Syncing newer messages"; liveRegion = LiveRegionMode.Polite }
        .drawWithCache {
            // Whole behind the light, so nothing shows through it, then less and less: no line of the conversation is cut.
            val down = Brush.verticalGradient(0f to tint, SyncingVeilWhole to tint, 0.7f to tint.copy(alpha = 0.5f), 1f to tint.copy(alpha = 0f))
            onDrawBehind { if (hole == null) drawRect(down, alpha = there) }
        }, contentAlignment = Alignment.TopCenter) {
        if (hole != null) return@Box
        val ms = if (moves) rememberSyncMs() else null
        val style = LocalSyncStyle.current
        // It comes down into its place as the veil comes.
        Canvas(Modifier.padding(top = VeloTheme.space.s8).size(VeloTheme.medium(SyncingLightBox)).testTag("chat-syncing-light")
            .graphicsLayer { alpha = there; translationY = -(1f - there) * drop.toPx() }) {
            val scale = size.minDimension / SyncingLightBox.toPx()
            drawSync(style, center, SyncingLightRing.toPx() * scale, 0f, SyncingLightLine.toPx() * scale, SyncingLightRise.toPx() * scale, c.text, ms?.value, 1f)
        }
    }
}

/** The widest the conversation is. */
private val ReadingMost = 680.dp

/** How many lines of a message of the person are shown until it is opened: a pasted log is not what one looks for. */
private const val BubbleLines = 12

@Composable
private fun Bubble(text: String, pictures: Int, files: List<String>, id: String, chat: ChatPane, faint: Boolean = false, onEdit: ((String) -> Unit)? = null) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val open = chat.opened[id] == true
    var longer by remember(id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        // Light glass is all but the surface's colour: there the bubble is the selected fill, a grey that stands off it.
        Column(Modifier.fillMaxWidth(0.88f).wrapContentWidth(Alignment.End).alpha(if (faint) 0.6f else 1f).clip(rounded(VeloTheme.radii.card))
            .then(if (onEdit != null) Modifier.clickable(onClickLabel = "Edit", role = Role.Button) { onEdit(text) } else Modifier)
            .background(if (VeloTheme.colors.dark) c.glass else c.selected)
            .padding(horizontal = space.s16, vertical = space.s12).semantics { if (faint) stateDescription = if (onEdit != null) "Queued" else "Sending" }) {
            if (pictures > 0 || files.isNotEmpty()) Attached(pictures, files, Modifier.padding(bottom = if (text.isNotEmpty()) space.s8 else 0.dp))
            @Composable fun Words() = Text(text, color = c.onGlass, style = chatBody(), maxLines = if (open) Int.MAX_VALUE else BubbleLines,
                overflow = TextOverflow.Ellipsis, onTextLayout = { if (!open) longer = it.hasVisualOverflow })
            // A message that a tap takes back is not one to select words of.
            if (text.isNotEmpty()) { if (onEdit != null) Words() else SelectionContainer { Words() } }
            if (longer || open) Text(if (open) "Show less" else "Show all", Modifier.clickable(role = Role.Button) { chat.opened[id] = !open }.padding(top = space.s8),
                color = c.accent, style = VeloTheme.type.caption)
        }
        // Claude Code holds it until its turn ends: a tap brings it back to the box.
        if (onEdit != null) Text("Queued · tap to edit", Modifier.padding(top = space.s4, end = space.s4).clearAndSetSemantics { },
            color = c.secondary, style = VeloTheme.type.caption)
    }
}

/** The most pictures drawn as tiles; the last says how many more there are. */
private const val PictureTiles = 4

/** A picture's file, by its name. */
private val PictureFile = Regex("""(?i)\.(png|jpe?g|gif|webp|heic|heif|bmp)$""")

/**
 * What went with a message of the person: a tile for each picture, and a chip with the name of each other file. The
 * picture itself is not sent to the phone, so its tile only says that it is one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Attached(pictures: Int, files: List<String>, modifier: Modifier) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val tile = rounded(VeloTheme.radii.group)
    // A shade off the bubble, whichever the theme.
    val fill = c.text.copy(alpha = if (VeloTheme.colors.dark) 0.08f else 0.06f)
    val named = files.filterNot { PictureFile.containsMatchIn(it) }
    val tiles = pictures + files.count { PictureFile.containsMatchIn(it) }
    val said = listOfNotNull(
        when (tiles) { 0 -> null; 1 -> "1 picture"; else -> "$tiles pictures" },
        named.joinToString(", ").ifEmpty { null },
    ).joinToString(", ")
    FlowRow(modifier.clearAndSetSemantics { contentDescription = "Attached: $said" }, Arrangement.spacedBy(space.s8, Alignment.End), Arrangement.spacedBy(space.s8)) {
        val shown = minOf(tiles, PictureTiles)
        for (n in 0 until shown) {
            val more = tiles - shown
            Box(Modifier.size(PictureTile).clip(tile).background(fill), Alignment.Center) {
                if (n == shown - 1 && more > 0) Text("+${more + 1}", color = c.secondary, style = VeloTheme.type.bodyStrong)
                else Icon(Icons.Outlined.Image, null, Modifier.size(22.dp), tint = c.secondary)
            }
        }
        for (name in named) Row(Modifier.heightIn(min = 36.dp).clip(tile).background(fill).padding(horizontal = space.s12), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, null, Modifier.size(VeloTheme.sizes.statusIcon), tint = c.secondary)
            Text(name, Modifier.padding(start = space.s8).widthIn(max = 180.dp), color = c.onGlass, style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The side of a picture's tile. */
private val PictureTile = 52.dp

@Composable
private fun Note(text: String) {
    Text(text, Modifier.fillMaxWidth(), color = VeloTheme.surface.secondary, style = VeloTheme.type.caption, textAlign = TextAlign.Center)
}

/** The kind of the tool the agent waits for: the last one it started, when that has no result yet. */
internal fun toolAtWork(last: ToolRun?): ToolKind? = last?.calls?.lastOrNull()?.takeIf { it.result == null }?.let { toolSummary(it).kind }

/** What the working line says when the program says nothing itself: a command runs, another tool works, else it thinks. */
internal fun workingWords(summary: String, tool: ToolKind?): String = summary.ifEmpty {
    when (tool) {
        ToolKind.Run -> "Running"
        null -> "Thinking"
        else -> "Working"
    }
}

/**
 * That the agent is at work, and at what: a dot that breathes while it thinks or writes, a thin ring going round while
 * a [tool] it started runs, and what the program says it is doing ([workingWords]). Both marks are in the words' own
 * grey: they say that something goes on, and leave the eye on what is said.
 */
@Composable
internal fun Working(summary: String, tool: ToolKind? = null, moves: Boolean = true) {
    val said = workingWords(summary, tool)
    val c = VeloTheme.surface
    Row(Modifier.testTag("chat-working").clearAndSetSemantics { contentDescription = said }, verticalAlignment = Alignment.CenterVertically) {
        // As wide as a tool line's icon, so the words stand under the tool's.
        val side = VeloTheme.medium(16.dp)
        if (moves) Crossfade(tool != null, Modifier.size(side), tween(200), label = "working mark") { running ->
            if (running) RunningRing(c.secondary, true) else ThinkingDot(c.secondary, true)
        } else Box(Modifier.size(side)) {
            if (tool != null) RunningRing(c.secondary, false) else ThinkingDot(c.secondary, false)
        }
        Text(said, Modifier.padding(start = VeloTheme.space.s8).then(if (moves) Modifier.shimmers(c.text) else Modifier), color = c.secondary,
            style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Thinking: one dot that breathes, with a faint ring of itself that opens as it breathes out. Still when nothing [moves]. */
@Composable
private fun ThinkingDot(color: Color, moves: Boolean) {
    val breath = if (moves) rememberInfiniteTransition(label = "thinking").animateFloat(0f, 1f,
        infiniteRepeatable(tween(BreathMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath") else null
    Canvas(Modifier.fillMaxSize()) {
        val out = breath?.value ?: 0.5f
        val half = size.minDimension / 2
        drawCircle(color.copy(alpha = 0.16f * (1f - out) + 0.04f), half * (0.5f + 0.5f * out))
        drawCircle(color.copy(alpha = 0.95f - 0.4f * out), half * (0.44f - 0.1f * out))
    }
}

/** A tool at work: the working ring of a tab's row ([drawWorkingRing]), a little inside the mark's box. Still when nothing [moves]. */
@Composable
private fun RunningRing(color: Color, moves: Boolean) {
    val turn = if (moves) rememberInfiniteTransition(label = "running").animateFloat(0f, 360f,
        infiniteRepeatable(tween(RingTurnMs, easing = LinearEasing)), label = "turn") else null
    Canvas(Modifier.fillMaxSize().padding(VeloTheme.medium(1.dp))) { drawWorkingRing(color, turn?.value ?: 0f) }
}

/** A breath in or out. */
private const val BreathMs = 1100

/** A band of [light] goes over the words from their start to their end, again and again. Only the drawing changes with it. */
@Composable
private fun Modifier.shimmers(light: Color): Modifier {
    val at = rememberInfiniteTransition(label = "shimmer").animateFloat(-0.5f, 1.5f, infiniteRepeatable(tween(ShimmerMs, easing = LinearEasing)), label = "band")
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val band = 0.5f * size.width
        val middle = at.value * size.width
        drawRect(Brush.horizontalGradient(listOf(light.copy(alpha = 0f), light, light.copy(alpha = 0f)), middle - band, middle + band), blendMode = BlendMode.SrcAtop)
    }
}

private const val ShimmerMs = 1800

private fun ToolKind.icon(): ImageVector = when (this) {
    ToolKind.Run -> Icons.Default.Terminal
    ToolKind.Read -> Icons.AutoMirrored.Filled.InsertDriveFile
    ToolKind.Edit -> Icons.Default.Edit
    ToolKind.Search -> Icons.Default.Search
    ToolKind.Web -> Icons.Default.Language
    ToolKind.Agent -> Icons.Default.Groups
    ToolKind.Plan -> Icons.Default.Checklist
    ToolKind.Ask -> Icons.Default.QuestionAnswer
    ToolKind.Other -> Icons.Default.Build
}

/** What the agent did between two messages: one line, which opens to a line for each use and then to all it said. */
@Composable
private fun Tools(run: ToolRun, chat: ChatPane, live: Boolean, onLink: (String, Boolean) -> Unit) {
    val c = VeloTheme.surface
    val one = run.calls.singleOrNull()
    val shown = chat.opened[if (one != null) "call-${one.id}" else run.id] == true
    // What was done stands back behind what was said: a line of small print, which becomes a card once it is opened.
    val grows = if (animates(rememberAnimatorScale())) Modifier.animateContentSize(tween(220, easing = FastOutSlowInEasing)) else Modifier
    Column(Modifier.fillMaxWidth().then(grows).then(if (shown) Modifier.clip(rounded(VeloTheme.radii.group)).background(VeloTheme.colors.raised) else Modifier)) {
        if (one != null) return@Column Call(one, chat, live, onLink, inset = shown)
        val open = chat.opened[run.id] == true
        val failed = run.calls.count { it.failed }
        // While it works, the line says what it does now and not how much it has done.
        val now = run.calls.last().takeIf { live && it.result == null }
        ToolLine(now?.let { toolSummary(it).kind.icon() }, open, inset = open, failed = failed > 0, onClick = { chat.opened[run.id] = !open }) {
            if (now != null) CallText(now, Modifier.weight(1f))
            else Text(runSummary(run.calls) + if (failed > 0) " · $failed failed" else "", Modifier.weight(1f), color = c.secondary, style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (open) for (call in run.calls) {
            Box(Modifier.fillMaxWidth().height(VeloTheme.sizes.edge).background(c.divider))
            Call(call, chat, live, onLink)
        }
    }
}

@Composable
private fun ToolLine(icon: ImageVector?, open: Boolean, inset: Boolean, failed: Boolean = false, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val c = VeloTheme.surface
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Open", role = Role.Button, onClick = onClick).heightIn(min = if (inset) 44.dp else 32.dp)
        .padding(horizontal = if (inset) VeloTheme.space.s12 else 0.dp, vertical = if (inset) VeloTheme.space.s8 else VeloTheme.space.s4), verticalAlignment = Alignment.CenterVertically) {
        // Several uses that are done have the dot the program puts before one in the terminal.
        if (icon != null) Icon(icon, null, Modifier.size(VeloTheme.medium(16.dp)), tint = c.secondary)
        else Box(Modifier.size(VeloTheme.medium(16.dp)), Alignment.Center) { Box(Modifier.size(VeloTheme.sizes.mark).clip(Capsule).background(if (failed) c.warning else c.ok)) }
        Spacer(Modifier.width(VeloTheme.space.s8))
        content()
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.padding(start = VeloTheme.space.s8).size(VeloTheme.sizes.iconSmall), tint = c.disabled)
    }
}

@Composable
private fun CallText(call: ToolCall, modifier: Modifier) {
    val c = VeloTheme.surface
    val s = toolSummary(call)
    Text(buildAnnotatedString {
        if (s.verb.isNotEmpty()) append("${s.verb} ")
        if (s.code) withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.92.em, color = c.text)) { append(s.subject) } else append(s.subject)
    }, modifier, color = c.secondary, style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Call(call: ToolCall, chat: ChatPane, live: Boolean, onLink: (String, Boolean) -> Unit, inset: Boolean = true) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val key = "call-${call.id}"
    val open = chat.opened[key] == true
    ToolLine(toolSummary(call).kind.icon(), open, inset, onClick = { chat.opened[key] = !open }) {
        CallText(call, Modifier.weight(1f))
        // One at work has no mark of its own: the working line under it turns.
        if (call.failed) Icon(Icons.Default.ErrorOutline, "Failed", Modifier.padding(start = space.s8).size(VeloTheme.sizes.statusIcon), tint = c.danger)
    }
    if (open) SelectionContainer {
        Column(Modifier.fillMaxWidth().padding(start = space.s12, end = space.s12, bottom = space.s12), verticalArrangement = Arrangement.spacedBy(space.s8)) {
            for (d in remember(call.id, call.input) { toolDetails(call) }) when (d) {
                is ToolDetail.Code -> CodeBlock(d.text, d.language, Modifier.heightIn(max = DetailMost), label = "")
                is ToolDetail.Change -> CodeBlock(remember(d) { changeText(d) }, "diff", Modifier.heightIn(max = DetailMost), label = "Change")
                is ToolDetail.Markdown -> MarkdownText(d.blocks, onLink)
            }
            val result = call.result
            if (result == null) Text(if (live) "Running…" else "No result", color = c.secondary, style = VeloTheme.type.caption)
            else if (result.isNotBlank()) CodeBlock(result, "", Modifier.heightIn(max = DetailMost), label = if (call.failed) "Failed" else "Result")
        }
    }
}

/** The tallest one part of a call's details is; it scrolls inside. */
private val DetailMost = 320.dp

/** The lines an edit took out, then the ones it put in. */
internal fun changeText(d: ToolDetail.Change): String =
    (if (d.old.isEmpty()) emptyList() else d.old.lines().map { "-$it" }).plus(if (d.new.isEmpty()) emptyList() else d.new.lines().map { "+$it" }).joinToString("\n")

/** The question the agent's program waits at, with what it is about, and a button for each answer it offers. */
@Composable
private fun PromptCard(prompt: ScreenPrompt, answering: Boolean, onTerminal: () -> Unit, onChoose: (Int) -> Unit) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val shape = rounded(VeloTheme.radii.card)
    Column(Modifier.fillMaxWidth().padding(horizontal = space.s12).padding(top = space.s8).clip(shape).background(VeloTheme.colors.raised)
        .semantics { liveRegion = LiveRegionMode.Polite }.testTag("chat-prompt")) {
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(space.s12), verticalArrangement = Arrangement.spacedBy(space.s8)) {
            if (prompt.steps.isNotEmpty()) Steps(prompt)
            if (prompt.context.isNotEmpty()) Box(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                Text(prompt.context, color = c.secondary, style = chatMono())
            }
            if (prompt.question.isNotEmpty()) Text(prompt.question, color = c.text, style = VeloTheme.type.bodyStrong)
            if (prompt.answers.isNotEmpty()) {
                Answers(prompt.answers)
                // The page that sends a set: its first choice sends, the others are plain.
                for ((i, option) in prompt.options.withIndex()) VeloButton(option.label, { onChoose(i) }, Modifier.fillMaxWidth(),
                    if (i == 0) ButtonKind.Primary else ButtonKind.Secondary, enabled = !answering)
            } else for ((i, option) in prompt.options.withIndex()) {
                // One that takes words is answered from the message box.
                if (option.typed) continue
                Row(Modifier.fillMaxWidth().glass(rounded(VeloTheme.radii.group)).clickable(enabled = !answering, role = if (option.checked != null) Role.Checkbox else Role.Button) { onChoose(i) }
                    .heightIn(min = VeloTheme.sizes.control).padding(horizontal = space.s12, vertical = space.s8).alpha(if (answering) 0.5f else 1f), verticalAlignment = Alignment.CenterVertically) {
                    if (option.checked != null) Icon(if (option.checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, if (option.checked) "Chosen" else "Not chosen",
                        Modifier.padding(end = space.s12).size(VeloTheme.sizes.iconSmall), tint = if (option.checked) c.accent else c.secondary)
                    Column(Modifier.weight(1f)) {
                        Text(option.label, color = c.onGlass, style = VeloTheme.type.control)
                        if (option.detail.isNotEmpty() && option.detail != option.label) Text(option.detail, Modifier.padding(top = 2.dp), color = c.secondary, style = VeloTheme.type.caption)
                    }
                }
            }
            if (prompt.submit) VeloButton("Submit", { onChoose(prompt.options.size) }, Modifier.fillMaxWidth(), ButtonKind.Primary, enabled = !answering && prompt.options.any { it.checked == true })
            Text("Answer in the terminal", Modifier.clickable(role = Role.Button, onClick = onTerminal).padding(vertical = space.s8), color = c.accent, style = VeloTheme.type.caption)
        }
    }
}

/**
 * Where a set of questions asked together stands: a segment for each, filled once answered, and the name of the one
 * asked now with its place among them.
 */
@Composable
private fun Steps(prompt: ScreenPrompt) {
    val c = VeloTheme.surface
    val steps = prompt.steps
    val now = prompt.step
    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(VeloTheme.space.s8)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((i, step) in steps.withIndex()) Box(Modifier.weight(1f).height(3.dp).clip(Capsule).background(when {
                step.done -> c.accent
                i == now -> c.text.copy(alpha = 0.45f)
                else -> c.text.copy(alpha = 0.12f)
            }))
        }
        Text(buildAnnotatedString {
            val name = steps.getOrNull(now)?.name
            withStyle(SpanStyle(color = c.text)) { append(name ?: "Review your answers") }
            withStyle(SpanStyle(color = c.secondary)) { append(if (name != null) "  ·  ${now + 1} of ${steps.size}" else "  ·  ${steps.count { it.done }} of ${steps.size} answered") }
        }, style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What was chosen for each question of a set, before it is sent. */
@Composable
private fun Answers(answers: List<Pair<String, String>>) {
    val c = VeloTheme.surface
    Column(Modifier.fillMaxWidth().clip(rounded(VeloTheme.radii.group)).background(c.text.copy(alpha = 0.05f)).padding(VeloTheme.space.s12),
        verticalArrangement = Arrangement.spacedBy(VeloTheme.space.s8)) {
        for ((name, value) in answers) Row(Modifier.semantics(mergeDescendants = true) {}) {
            Text(name, Modifier.fillMaxWidth(0.38f).padding(end = VeloTheme.space.s8), color = c.secondary, style = VeloTheme.type.caption)
            Text(value, Modifier.weight(1f), color = c.text, style = VeloTheme.type.body)
        }
    }
}

/**
 * Opens the system's picker for a file of the message. It belongs to the whole chat, not to the message box: the picker
 * covers Velo, the connection can rest meanwhile, and the box is then not there to take what was picked.
 */
@Composable
private fun rememberAttach(chat: ChatPane): (AttachAction) -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val draft = chat.draft
        if (uri == null || !draft.editable) draft.loading = false
        else {
            scope.launch {
                try {
                    draft.attach(runInterruptible(Dispatchers.IO) { context.contentResolver.loadDocument(uri) })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    draft.loadError = e.localizedMessage ?: "Could not read the file."
                } finally {
                    draft.loading = false
                }
            }
        }
    }
    return attach@{ action ->
        val draft = chat.draft
        val mime = action.mime ?: return@attach draft.removeLoadError()
        if (!draft.editable || draft.loading) return@attach
        draft.removeLoadError()
        draft.loading = true
        try { picker.launch(arrayOf(mime)) } catch (_: ActivityNotFoundException) {
            draft.loading = false
            draft.loadError = "No document picker is available."
        }
    }
}

@Composable
internal fun MessageBox(chat: ChatPane, working: Boolean, focus: FocusRequester, attach: (AttachAction) -> Unit, isCurrent: () -> Boolean, sendAnswer: (ScreenPrompt, Int, String) -> Unit) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val draft = chat.draft
    val prompt = chat.prompt
    // The row of the question that takes words, when it has one and takes one answer.
    val typed = prompt?.takeIf { !it.multiple }?.options?.indexOfFirst { it.typed }?.takeIf { it >= 0 }
    val blocked = prompt != null && typed == null
    val scope = rememberCoroutineScope()
    val ready = draft.ready && !blocked && !chat.answering && (typed == null || draft.text.isNotBlank() && draft.attachments.isEmpty())
    val feel = rememberFeel()
    fun send() {
        if (!ready) return
        feel(Feel.Confirm)
        if (prompt != null && typed != null) {
            // One row of a menu takes one line.
            sendAnswer(prompt, typed, draft.text.trim().replace(Regex("\\s*\\n\\s*"), " "))
            draft.text = ""
        } else scope.launch { chat.send(isCurrent()) }
    }
    val round = boxHeight / 2
    Column(Modifier.fillMaxWidth().followsScreenCorners(round, side = space.s12, foot = space.s8).padding(top = space.s8), verticalArrangement = Arrangement.spacedBy(space.s8)) {
        (chat.problem ?: draft.problem(true))?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.dangerText, style = VeloTheme.type.caption)
        }
        if (chat.leftover.isNotEmpty() && !working && !draft.sending) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Unsent in the terminal, and sent first: ${chat.leftover}", Modifier.weight(1f), color = c.warning, style = VeloTheme.type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (chat.takesLeftover) VeloButton("Edit here", { scope.launch { chat.takeLeftover() } }, Modifier.padding(start = space.s8), small = true)
        }
        for (file in draft.attachments) Row(Modifier.glass().heightIn(min = 36.dp).padding(start = space.s12), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AttachFile, null, Modifier.size(VeloTheme.sizes.statusIcon), tint = c.secondary)
            Text(file.name, Modifier.padding(start = space.s8).weight(1f, fill = false), color = c.onGlass, style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            RowIconButton(Icons.Default.Close, "Remove ${file.name}", { draft.removeAttachment(file) })
        }
        // One line is a capsule with the buttons beside it: its corners are half of one line's height at every size, so the
        // disc in it keeps an even margin, and the box keeps the same one to the screen's corners. Words that need more than
        // that line take the box's whole width, with the buttons in a row of their own under them, as other chats do. The
        // field is one and the same in both, so the keyboard stays.
        val style = chatBody()
        val measurer = rememberTextMeasurer()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val narrow = with(density) { (maxWidth - boxHeight * 2 - space.s8 * 2).roundToPx().coerceAtLeast(1) }
            val text = draft.text
            val multi = remember(text, narrow, style) {
                text.isNotEmpty() && ('\n' in text || measurer.measure(text, style, constraints = Constraints(maxWidth = narrow)).lineCount > 1)
            }
            val moves = animates(rememberAnimatorScale())
            Layout(content = {
                Box {
                    var menu by remember { mutableStateOf(false) }
                    RoundAction(Icons.Default.Add, if (draft.loading) "Loading a file" else "Attach", draft.editable && !draft.loading && prompt == null, "chat-attach", strong = false) { menu = true }
                    VeloMenu(menu, { menu = false }) {
                        for (item in attachMenu(draft.removable)) MenuItem(item.label, { menu = false; attach(item.action) })
                    }
                }
                BasicTextField(text, { if (draft.editable) { draft.text = it; chat.problem = null } },
                    Modifier.testTag("chat-field").focusRequester(focus).onPreviewKeyEvent {
                        // A hardware keyboard's Enter sends, as in other chats; Shift+Enter breaks the line.
                        if (it.key != Key.Enter || it.isShiftPressed || it.nativeKeyEvent.flags and android.view.KeyEvent.FLAG_SOFT_KEYBOARD != 0) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyDown) send()
                        true
                    },
                    enabled = !blocked, textStyle = style.copy(color = c.text), maxLines = 8, cursorBrush = SolidColor(c.accent)) { field ->
                    // One line stands in the middle of the buttons beside it; on its own the text has the box's margin.
                    Box(Modifier.heightIn(min = if (multi) 0.dp else boxHeight)
                        .padding(start = if (multi) space.s16 else space.s8, end = if (multi) space.s16 else space.s8, top = if (multi) space.s12 else space.s8, bottom = if (multi) 0.dp else space.s8),
                        Alignment.CenterStart) {
                        if (text.isEmpty()) Text(when {
                            blocked -> "Choose an answer first"
                            typed != null -> "Or write your own answer"
                            else -> "Message ${chat.agent.label}"
                        }, color = c.secondary, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                }
                if (working && text.isEmpty() && draft.attachments.isEmpty()) RoundAction(Icons.Default.Stop, "Interrupt", true) { feel(Feel.ThresholdOff); scope.launch { chat.interrupt() } }
                else RoundAction(Icons.Default.ArrowUpward, if (draft.sending) "Sending" else "Send", ready, onClick = ::send)
            }, modifier = Modifier.fillMaxWidth().glassControl(rounded(if (multi) VeloTheme.radii.card + space.s8 else round))
                .then(if (moves) Modifier.animateContentSize(tween(180, easing = FastOutSlowInEasing)) else Modifier).testTag("chat-box")) { (add, field, go), constraints ->
                val width = constraints.maxWidth
                val a = add.measure(Constraints())
                val g = go.measure(Constraints())
                if (!multi) {
                    val f = field.measure(Constraints(minWidth = 0, maxWidth = (width - a.width - g.width).coerceAtLeast(0)))
                    val height = maxOf(a.height, f.height, g.height)
                    layout(width, height) {
                        a.place(0, height - a.height)
                        f.place(a.width, height - f.height)
                        g.place(width - g.width, height - g.height)
                    }
                } else {
                    val f = field.measure(Constraints(minWidth = width, maxWidth = width))
                    val row = maxOf(a.height, g.height)
                    layout(width, f.height + row) {
                        f.place(0, 0)
                        a.place(0, f.height)
                        g.place(width - g.width, f.height)
                    }
                }
            }
        }
    }
}

/** One line of the message box: a control and as much round it as keeps the discs in it clear of its edge. */
private val boxHeight: Dp @Composable get() = VeloTheme.sizes.control + 8.dp

/** A disc in the message box; its whole square takes the touch. A [strong] one takes the accent while it can be used. */
@Composable
private fun RoundAction(icon: ImageVector, label: String, enabled: Boolean, tag: String = "chat-send", strong: Boolean = true, onClick: () -> Unit) {
    val c = VeloTheme.surface
    val accent = strong && enabled
    // The disc takes the accent and gives it back gradually, and gives way under the finger.
    val moves = animates(rememberAnimatorScale())
    val fill by animateColorAsState(if (accent) c.accent else c.glassSelected, if (moves) tween(180) else tween(0), label = "disc")
    val ink by animateColorAsState(if (accent) c.onAccent else if (enabled) c.onGlass else c.secondary, if (moves) tween(180) else tween(0), label = "glyph")
    val touch = remember { MutableInteractionSource() }
    Box(Modifier.size(boxHeight).clip(Capsule).clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag), Alignment.Center) {
        Box(Modifier.size(boxHeight - 16.dp).givesWay(touch).clip(Capsule).background(fill), Alignment.Center) {
            Icon(icon, label, Modifier.size(VeloTheme.sizes.icon), tint = ink)
        }
    }
}
