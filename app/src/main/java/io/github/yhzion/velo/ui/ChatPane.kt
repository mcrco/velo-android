package io.github.yhzion.velo.ui

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yhzion.velo.HostConnection
import io.github.yhzion.velo.chat.ChatAgent
import io.github.yhzion.velo.chat.ChatItem
import io.github.yhzion.velo.chat.ChatLog
import io.github.yhzion.velo.chat.PromptKey
import io.github.yhzion.velo.chat.PromptResult
import io.github.yhzion.velo.chat.PromptTerminal
import io.github.yhzion.velo.chat.ScreenPrompt
import io.github.yhzion.velo.chat.UserMessage
import io.github.yhzion.velo.chat.answerPrompt
import io.github.yhzion.velo.chat.inputBox
import io.github.yhzion.velo.chat.insertMode
import io.github.yhzion.velo.chat.leaveInsertMode
import io.github.yhzion.velo.chat.screenPrompt
import io.github.yhzion.velo.chat.screenWorking
import io.github.yhzion.velo.chat.sendBox
import io.github.yhzion.velo.core.PaneJump
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/** A message sent from here that the conversation does not show yet. [at]: when, on the clock of the phone's uptime. */
internal class SentMessage(val text: String, val files: List<String>, val session: String, val at: Long)

/** What the chat view has of a pane's conversation. */
internal enum class ChatPhase { Opening, Live, Failed }

/** The ends of a conversation (`VeloCore.chatFollow`) that say something of the agent or its machine; any other is of the way there. */
private val ReaderEnds = setOf("OK", "Canceled", "AgentGone", "UnknownAgent", "ServerRefused", "BadAnswer")

/** The pane [block] of [conn] as the terminal of the program in it: its screen, and the keys pressed for the person. */
internal class PaneTerminal(private val conn: HostConnection, private val block: String) : PromptTerminal {
    override fun screen(): String = conn.screenText(block)
    override fun paste(text: String) { conn.paste(block, text, confirmed = true) }
    override fun press(key: PromptKey) {
        val code = when (key) {
            PromptKey.Up -> KeyEvent.KEYCODE_DPAD_UP
            PromptKey.Down -> KeyEvent.KEYCODE_DPAD_DOWN
            PromptKey.Enter -> KeyEvent.KEYCODE_ENTER
            PromptKey.Escape -> KeyEvent.KEYCODE_ESCAPE
            PromptKey.Clear -> KeyEvent.KEYCODE_C
            PromptKey.ClearLine -> KeyEvent.KEYCODE_U
            PromptKey.Backspace -> KeyEvent.KEYCODE_DEL
        }
        val meta = if (key == PromptKey.Clear || key == PromptKey.ClearLine) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0
        conn.key(block, code, meta, 0, KeyEvent.ACTION_DOWN)
        conn.key(block, code, meta, 0, KeyEvent.ACTION_UP)
    }
}

/** The chats of one connection, kept while other panes are shown: coming back to one shows it at once. Main thread. */
internal class ChatPanes {
    private val panes = object : LinkedHashMap<String, ChatPane>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatPane>): Boolean = size > KEPT
    }
    /** The panes the person switched, to the chat (true) or to the terminal: each keeps its choice while the app runs. */
    private val chosen = mutableStateMapOf<String, Boolean>()

    fun of(conn: HostConnection, session: String, block: String, agent: ChatAgent): ChatPane =
        panes[block]?.takeIf { it.session == session && it.agent == agent } ?: ChatPane(conn, session, block, agent).also { panes[block] = it }

    /** Whether [block], which runs an agent, shows its chat; [byDefault] until the person switched it. */
    fun shows(block: String, byDefault: Boolean): Boolean = chosen[block] ?: byDefault
    fun choose(block: String, chat: Boolean) { chosen[block] = chat }

    private companion object { const val KEPT = 12 }
}

/**
 * The chat of the agent in one pane: its conversation, the menu its program waits at, the message being written and the
 * ones on their way. Main thread.
 */
@Stable
internal class ChatPane(private val conn: HostConnection, val session: String, val block: String, val agent: ChatAgent) : PromptTerminal by PaneTerminal(conn, block) {
    /** The last conversation read; kept while it is read anew. */
    var log by mutableStateOf<ChatLog?>(null)
        private set
    var phase by mutableStateOf(ChatPhase.Opening)
        private set
    /**
     * What is shown is all there is: the reader that runs now has sent the whole conversation. False from the moment a
     * reader starts (the chat opened again, the link came back, the app came back) until it has, and while none runs.
     */
    var current by mutableStateOf(false)
        private set
    /**
     * The machine answers, but no new connection to it can be made for the conversation: it does not change any more. So
     * it goes when the machine has got another name on the tailnet, while the connection made to the old one lives on.
     */
    var unreachable by mutableStateOf(false)
        private set
    /** The menu the program shows, and what went wrong with the last answer to it. */
    var prompt by mutableStateOf<ScreenPrompt?>(null)
        private set
    private var promptSince = 0L
    var answering by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
    /** The program's own screen says it works. */
    var working by mutableStateOf(false)
        private set
    /**
     * Claude Code holds a message sent while it writes until its turn ends ("Queued"), and gives the ones it holds back
     * to its box with Up ([editQueued]). False for the other agents.
     */
    var queued by mutableStateOf(false)
        private set
    /** What stands unsent in the box of the program itself: a message sent from here would go on after it. */
    var leftover by mutableStateOf("")
        private set
    /**
     * Whether [takeLeftover] can empty that box: Claude Code's Ctrl+C does, agy's begins to quit. What stands for a
     * picture or a long paste would lose it here.
     */
    val takesLeftover: Boolean get() = agent == ChatAgent.Claude && !HELD.containsMatchIn(leftover)
    var draft by mutableStateOf(ComposerDraft())
        private set
    val sent = mutableStateListOf<SentMessage>()
    /** The message that came back to [draft] before it had a reply: it is not shown, until something follows it. */
    private var withdrawn by mutableStateOf<String?>(null)
    /** What the conversation shows. */
    val entries: List<ChatItem> get() = log?.items.orEmpty().let { if (it.isNotEmpty() && it.last().id == withdrawn) it.dropLast(1) else it }
    /** The entries the person opened, by their id. */
    val opened = mutableStateMapOf<String, Boolean>()

    private fun take(next: ChatLog) {
        val before = log
        log = next
        phase = ChatPhase.Live
        current = true
        unreachable = false
        // Each new message of the person takes the place of the oldest one that was sent from here.
        sent.removeAll { it.session != next.session && it.session.isNotEmpty() }
        if (sent.isEmpty()) return
        val known = before?.takeIf { it.session == next.session }?.items.orEmpty().mapNotNullTo(HashSet()) { (it as? UserMessage)?.id }
        repeat(minOf(sent.size, next.items.count { it is UserMessage && it.id !in known })) { sent.removeAt(0) }
    }

    /**
     * Follows the conversation until cancelled, through ends that pass: the agent was started again, the link went.
     * The caller runs this while the connection is up and the chat is on screen.
     */
    suspend fun follow(script: String): Nothing = try { following(script) } finally { current = false }

    private suspend fun following(script: String): Nothing = coroutineScope {
        var pause = FIRST_PAUSE_MS
        var failures = 0
        while (true) {
            current = false
            val begun = SystemClock.uptimeMillis()
            var chat = 0L
            val beat = launch {
                while (true) {
                    delay(KEEP_MS)
                    conn.keepChat(chat)
                }
            }
            val end = suspendCancellableCoroutine { done ->
                chat = conn.followChat(session, block, agent, script, onLog = ::take) { end -> if (done.isActive) done.resume(end) }
                done.invokeOnCancellation { conn.stopChat(chat) }
            }
            beat.cancel()
            current = false
            // A reader that ran for a while was well: what ended it is news. One that ends at once would only end again.
            pause = if (SystemClock.uptimeMillis() - begun > LONGEST_PAUSE_MS) FIRST_PAUSE_MS else (pause * 2).coerceAtMost(LONGEST_PAUSE_MS)
            if (end != "OK" && end != "Canceled" && log == null) phase = ChatPhase.Failed
            // One that fails is a link that went and comes back; the second in a row at once is worth a word.
            failures = if (end in ReaderEnds || pause == FIRST_PAUSE_MS) 0 else failures + 1
            unreachable = failures >= 2
            delay(pause)
        }
        @Suppress("UNREACHABLE_CODE") error("follows until cancelled")
    }

    /** Reads the program's screen until cancelled, for the menu it waits at and whether it works. */
    suspend fun watch(): Nothing {
        // A terminal scrolled back shows its past, not the menu it waits at.
        conn.jump(block, PaneJump.Bottom)
        var last: String? = null
        while (true) {
            val now = screen()
            if (now != last) {
                last = now
                look(now)
            }
            // A message the agent took without writing it down, as the answer to something it asked.
            if (!working) sent.removeAll { SystemClock.uptimeMillis() - it.at > SENT_SHOWN_FOR_MS }
            delay(WATCH_MS)
        }
    }

    private fun look(screen: String) {
        // What a program draws is anyone's: a screen the reader cannot follow shows no menu, and the terminal keeps it.
        val next = runCatching { screenPrompt(screen) }.onFailure { Log.w("velo.chat", "screen not read as a menu", it) }.getOrNull()
        val before = prompt
        if (next == null || before == null || !next.same(before)) {
            promptSince = SystemClock.uptimeMillis()
            if (!answering) problem = null
        }
        prompt = next
        working = next == null && screenWorking(screen)
        queued = agent == ChatAgent.Claude && QUEUED.containsMatchIn(screen)
        leftover = if (next != null || agent == ChatAgent.Codex) "" else box()
    }

    /** The words in the program's own box now. */
    private fun box(): String = inputBox(conn.screenText(block), conn.screenText(block, typed = true))

    /** Chooses [target] of [seen] ([answerPrompt]), with [typed] in a row that takes words. */
    suspend fun answer(seen: ScreenPrompt, target: Int, typed: String? = null) {
        if (answering) return
        answering = true
        problem = null
        try {
            // Claude Code lets keys go by for a moment after it has drawn a menu.
            delay((promptSince + PROMPT_READY_MS - SystemClock.uptimeMillis()).coerceAtLeast(0))
            problem = when (answerPrompt(this, seen, target, typed)) {
                PromptResult.Taken -> null
                PromptResult.Changed -> "The question changed before it was answered."
                PromptResult.Stuck -> "${agent.label} did not respond. Answer in the terminal."
            }
        } finally {
            answering = false
            look(screen())
        }
    }

    /**
     * Interrupts the agent, as Esc does in its terminal. Before its first word Claude Code puts the message back into
     * its own box: it comes back here then, to be changed and sent again.
     */
    suspend fun interrupt() {
        // In the insert mode of agy's vim keys the first Escape only leaves the mode. A menu takes its keys in any mode.
        if (agent == ChatAgent.Agy && prompt == null && !leaveInsertMode(this)) return
        press(PromptKey.Escape)
        repeat(10) {
            delay(WATCH_MS)
            if (leftover.isNotEmpty() && !working) return takeLeftover()
        }
    }

    /** Moves the words in the program's box to the one here, before what is written there. */
    suspend fun takeLeftover() {
        val words = leftover
        if (!takesLeftover || words.isEmpty() || !draft.editable || box() != words) return
        press(PromptKey.Clear)
        var left = 20
        while (box().isNotEmpty()) {
            if (left-- == 0) return
            delay(100)
        }
        leftover = ""
        // Claude Code files a message it gives back as any other, and says only with the next one that it was taken back.
        val last = log?.items?.lastOrNull()
        if (last is UserMessage && last.text.trim() == words.trim()) withdrawn = last.id
        sent.removeAll { it.text.trim() == words.trim() }
        draft.text = if (draft.text.isEmpty()) words else "$words\n${draft.text}"
    }

    /**
     * Brings the messages Claude Code holds ([queued]) back here, to be changed and sent again: Up in its empty box puts
     * them there, and they move to the draft as [takeLeftover] moves words. [text] is the one tapped: when Up brings
     * anything else, Claude Code had taken it meanwhile and the box only shows an earlier message, which is cleared.
     */
    suspend fun editQueued(text: String) {
        if (!queued || !draft.editable) { problem = "${agent.label} already took that message."; return }
        if (box().isNotEmpty()) { problem = "Empty the box in the terminal first."; return }
        press(PromptKey.Up)
        var words = ""
        for (i in 0 until 25) {
            delay(80)
            words = box()
            if (words.isNotEmpty()) break
        }
        if (words.isEmpty()) { problem = "${agent.label} already took that message."; return }
        // Ctrl+C would interrupt the turn: Ctrl+U takes a line at a time, and Backspace joins it to the one before.
        var left = 40
        while (box().isNotEmpty()) {
            if (left-- == 0) { problem = "The message is back in the terminal's box."; return }
            press(PromptKey.ClearLine)
            delay(60)
            if (box().isNotEmpty()) press(PromptKey.Backspace)
            delay(60)
        }
        if (text.trim() !in words) { problem = "${agent.label} already took that message."; return }
        queued = false
        sent.removeAll { it.text.isNotBlank() && it.text.trim() in words }
        draft.text = if (draft.text.isEmpty()) words else "$words\n${draft.text}"
    }

    /** Sends the draft and Return. [current]: the pane is still the one the chat is for. */
    suspend fun send(current: Boolean) {
        val going = draft
        if (!going.beginSend(current)) return
        // Taken now, not when the draft was begun: it outlives a reconnect, and the pane is the same block.
        val epoch = conn.composerTarget(session, block, requirePaste = true)
        val text = going.text
        val files = going.attachments.map { it.name }
        val pictures = IMAGE.findAll(box()).count()
        // What is in the program's box must be sent with Return, also when the chat leaves the screen meanwhile.
        withContext(NonCancellable) {
            // In the insert mode of agy's vim keys Return begins a new line: it is pressed from here, once the mode is left.
            val insert = agent == ChatAgent.Agy && insertMode(screen())
            val failure = suspendCoroutine { done ->
                conn.sendComposer(session, block, text, going.attachments, epoch, submit = files.isEmpty() && !insert) { done.resume(it) }
            }
            if (failure == null) {
                if (files.isNotEmpty() && !taken(files, pictures)) {
                    problem = "${agent.label} did not take the file. The message waits in the terminal."
                    draft = ComposerDraft()
                    return@withContext
                }
                if (insert && !sendBox(this@ChatPane)) {
                    problem = "${agent.label} did not leave insert mode. The message waits in the terminal."
                    draft = ComposerDraft()
                    return@withContext
                }
                if (files.isNotEmpty() && !insert) press(PromptKey.Enter)
                // A command of the program is no message: the conversation may never show it.
                if (!text.startsWith("/")) sent += SentMessage(text, files, log?.session.orEmpty(), SystemClock.uptimeMillis())
                draft = ComposerDraft()
            } else if (failure.targetGone || !failure.wroteNothing) {
                // The draft takes no more changes; its words go on in a new one.
                problem = if (failure.wroteNothing) failure.message else "${failure.message} Check the terminal before you send it again."
                draft = ComposerDraft().also { it.text = text }
            } else going.finish(failure)
        }
    }

    /**
     * Waits until the program has taken [files] into its box. Their paths are pasted; Claude Code then reads a picture
     * and puts `[Image #1]` there, and a Return before that sends the message without it. [held]: the pictures it had.
     * False also when it asks something meanwhile: a Return would answer that.
     */
    private suspend fun taken(files: List<String>, held: Int): Boolean {
        val pictures = held + if (agent == ChatAgent.Claude) files.count { PICTURE.containsMatchIn(it) } else 0
        var before = ""
        var still = 0L
        repeat((FILES_MS / FILE_STEP_MS).toInt()) {
            delay(FILE_STEP_MS)
            // Only the box: above it an agent at work never stands still. Codex has none to read.
            val now = if (agent == ChatAgent.Codex) conn.screenText(block) else box()
            still = if (now == before && now.isNotEmpty()) still + FILE_STEP_MS else 0
            before = now
            if (still >= FILE_STILL_MS && (agent != ChatAgent.Claude || IMAGE.findAll(now).count() >= pictures)) return screenPrompt(screen()) == null
        }
        return false
    }

    private companion object {
        const val FIRST_PAUSE_MS = 500L
        const val LONGEST_PAUSE_MS = 15_000L
        /** The reader ends after 150 s without a word. */
        const val KEEP_MS = 45_000L
        const val WATCH_MS = 350L
        const val PROMPT_READY_MS = 700L
        const val FILES_MS = 12_000L
        const val FILE_STEP_MS = 100L
        const val FILE_STILL_MS = 600L
        val PICTURE = Regex("""\.(png|jpe?g|gif|webp)$""", RegexOption.IGNORE_CASE)
        val IMAGE = Regex("""\[Image\s*#\d+]""")
        val HELD = Regex("""\[(Image|Pasted text) #\d+""")
        /** Claude Code's word under a message it holds, and the hint in its box while it holds one. */
        val QUEUED = Regex("""Press up to edit queued messages|⎿\s+Queued\b""")
        const val SENT_SHOWN_FOR_MS = 20_000L
    }
}
