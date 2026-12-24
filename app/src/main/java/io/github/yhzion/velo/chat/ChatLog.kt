package io.github.yhzion.velo.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** An agent the chat view can read. [wire]: the core's name for it, which is also that of its icon (`TabMetadata.agent`). */
enum class ChatAgent(val wire: String, val label: String) {
    Claude("claude", "Claude Code"), Codex("codex", "Codex"), Agy("antigravity", "Antigravity");

    companion object {
        /** The agent in a pane, from the icon the core gives its program; null for a pane the chat view cannot read. */
        fun of(icon: String?): ChatAgent? = entries.find { it.wire == icon }
    }
}

/**
 * One entry of a conversation, as the chat draws it. [id] is its own in it, the same each time the conversation is read.
 * [at]: when the agent filed it, in milliseconds since 1970; null where it files no date.
 */
sealed interface ChatItem { val id: String; val at: Long? }

/** What the person said. [images]: how many pictures went with it. */
data class UserMessage(override val id: String, val text: String, val images: Int, override val at: Long? = null) : ChatItem

/** A reply of the agent: [text] as it wrote it, in Markdown, and [blocks] read from it. */
data class AgentReply(override val id: String, val text: String, val blocks: List<MdBlock>, override val at: Long? = null) : ChatItem

/** The tools the agent used between two messages; [at] is when the first was called. */
data class ToolRun(override val id: String, val calls: List<ToolCall>, override val at: Long? = null) : ChatItem

/** A line about the conversation itself, such as "Interrupted". */
data class ChatNote(override val id: String, val text: String, override val at: Long? = null) : ChatItem

/** One use of a tool. [result] is null until it has come. */
data class ToolCall(val id: String, val name: String, val input: Map<String, String>, val result: String? = null, val failed: Boolean = false)

/** Why there is nothing to show. */
enum class ChatMissing {
    /** The agent has a conversation that nothing has been said in. */
    NotStarted,
    /** The reader cannot tell which conversation the agent shows. */
    Unknown,
}

/** A conversation as it is now. [cut]: earlier messages were left out. */
data class ChatLog(
    val session: String = "", val items: List<ChatItem> = emptyList(), val cut: Boolean = false, val missing: ChatMissing? = null,
)

@Serializable
private data class ChatLine(
    val t: String = "", val u: String = "", val x: String = "", val session: String = "", val n: String = "",
    val i: Map<String, String> = emptyMap(), val img: Int = 0, val e: Int = 0, @SerialName("why") val why: String = "", val at: String = "",
)

/** An ISO 8601 date with its offset, in milliseconds since 1970; null for none or one that cannot be read. */
internal fun chatTime(iso: String): Long? =
    if (iso.isEmpty()) null else try { OffsetDateTime.parse(iso).toInstant().toEpochMilli() } catch (_: DateTimeParseException) { null }

/**
 * Builds the [ChatLog] from the reader's lines. Used by one thread. A conversation that starts is kept back until all
 * that was said in it so far has come, so that the screen changes once and not line by line.
 */
class ChatLogBuilder {
    private var session = ""
    private val items = ArrayList<ChatItem>()
    /** Where each call that has no result stands: its item, and its place in that item. */
    private val open = HashMap<String, Pair<Int, Int>>()
    private var cut = false
    private var missing: ChatMissing? = null
    private var ready = false
    private var changed = false
    private val ids = HashSet<String>()

    /** Reads one line. What is not a line of the reader is left out. */
    fun accept(line: String) {
        val l = try { json.decodeFromString(ChatLine.serializer(), line) } catch (_: IllegalArgumentException) { return }
        when (l.t) {
            "open" -> {
                clear()
                session = l.session
            }
            "cut" -> cut = true
            "user" -> add(UserMessage(id(l.u), l.x, l.img, chatTime(l.at)))
            "text" -> add(AgentReply(id(l.u), l.x, parseMarkdown(l.x), chatTime(l.at)))
            "note" -> add(ChatNote(id(l.u), l.x, chatTime(l.at)))
            "back" -> back(l.u)
            "tool" -> call(ToolCall(l.u, l.n, l.i), chatTime(l.at))
            "result" -> result(l)
            "ready" -> {
                ready = true
                changed = true
            }
            "none" -> {
                clear()
                missing = if (l.why == "wait") ChatMissing.NotStarted else ChatMissing.Unknown
                ready = true
                changed = true
            }
        }
    }

    /** The conversation, when it has changed since the last call and is whole; else null. */
    fun take(): ChatLog? {
        if (!ready || !changed) return null
        changed = false
        return ChatLog(session, items.toList(), cut, missing)
    }

    private fun clear() {
        session = ""
        items.clear()
        ids.clear()
        open.clear()
        cut = false
        missing = null
        ready = false
        changed = false
    }

    private fun id(given: String): String {
        var id = given
        var n = 1
        while (!ids.add(id)) id = "$given#${++n}"
        return id
    }

    private fun add(item: ChatItem) {
        items += item
        changed = true
    }

    /** The message [from] was taken back, with all that came after it. */
    private fun back(from: String) {
        val at = items.indexOfLast { it is UserMessage && it.id == from }
        if (at < 0) return
        items.subList(at, items.size).clear()
        open.values.removeAll { it.first >= at }
        changed = true
    }

    private fun call(c: ToolCall, at: Long?) {
        val last = items.lastOrNull()
        if (last is ToolRun) items[items.lastIndex] = last.copy(calls = last.calls + c, at = last.at ?: at) else items += ToolRun(id(c.id), listOf(c), at)
        open[c.id] = items.lastIndex to (items.last() as ToolRun).calls.lastIndex
        changed = true
    }

    private fun result(l: ChatLine) {
        // The result of a call that was cut off with the earlier messages says nothing by itself.
        val (at, n) = open.remove(l.u) ?: return
        val run = items[at] as ToolRun
        items[at] = run.copy(calls = run.calls.toMutableList().also { it[n] = it[n].copy(result = l.x, failed = l.e != 0) })
        changed = true
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}
