package io.github.yhzion.velo.chat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** `reader.pl` itself, over a conversation in a home folder of its own. */
class ReaderTest {
    @get:Rule val home = TemporaryFolder()

    private fun read(agent: String, session: String): ChatLog {
        val reader = File("src/main/assets/chat/reader.pl").readText()
        val builder = ProcessBuilder("perl", "-e", reader, "--", agent, ProcessHandle.current().pid().toString(), session)
        builder.environment().putAll(mapOf("HOME" to home.root.path, "VELO_CHAT_ONCE" to "1"))
        val run = builder.redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val log = ChatLogBuilder()
        run.inputStream.bufferedReader().forEachLine(log::accept)
        assertEquals(0, run.waitFor())
        return log.take()!!
    }

    @Test fun aClaudeConversation() {
        val session = "11111111-2222-3333-4444-555555555555"
        File(home.newFolder(".claude", "projects", "-work"), "$session.jsonl").writeText("""
            {"type":"user","uuid":"u1","parentUuid":null,"message":{"role":"user","content":"Hello \u00e9"}}
            {"type":"assistant","uuid":"u2","parentUuid":"u1","message":{"role":"assistant","content":[{"type":"text","text":"Hi"},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"ls"}}]}}
            {"type":"user","uuid":"u3","parentUuid":"u2","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":"a.txt"}]}}
            {"type":"user","uuid":"u4","parentUuid":"u3","message":{"role":"user","content":"Taken back"}}
            {"type":"user","uuid":"u5","parentUuid":"u3","message":{"role":"user","content":[{"type":"text","text":"[Image #1] Sent instead"},{"type":"image","source":{"data":""}}]}}
            {"type":"user","uuid":"u6","parentUuid":"u5","isMeta":true,"message":{"role":"user","content":"not the person's"}}
        """.trimIndent() + "\n")
        val log = read("claude", session)
        assertEquals(session, log.session)
        assertEquals(listOf("Hello é", "Sent instead"), log.items.filterIsInstance<UserMessage>().map { it.text })
        assertEquals(1, log.items.filterIsInstance<UserMessage>().last().images)
        assertEquals("a.txt", log.items.filterIsInstance<ToolRun>().single().calls.single().result)
    }

    /** A line of Claude Code's transcript in which the person says [text]. */
    private fun said(n: Int, text: String) = """{"type":"user","uuid":"u$n","parentUuid":${if (n == 0) "null" else "\"u${n - 1}\""},"message":{"role":"user","content":"$text"}}"""

    @Test fun whatIsNeverShownDoesNotCountTowardsHowFarBackAConversationIsRead() {
        // Twelve megabytes on disk, far past what is decoded of a conversation at first, and nearly all of it is what
        // the chat never shows: pictures, a thought's signature, a tool's own copy of its result, notes to the agent.
        val session = "11111111-2222-3333-4444-555555555555"
        val bytes = "QUJD".repeat(250_000)
        val lines = buildList {
            add(said(0, "The first thing said"))
            repeat(3) { add("""{"type":"user","uuid":"p$it","isMeta":true,"message":{"role":"user","content":[{"type":"image","source":{"type":"base64","data":"$bytes"}}]}}""") }
            add("""{"type":"assistant","uuid":"a1","message":{"role":"assistant","content":[{"type":"thinking","thinking":"${"hm ".repeat(300_000)}","signature":"$bytes"},{"type":"text","text":"A reply"},{"type":"tool_use","id":"t1","name":"Read","input":{"file_path":"shot.png"}}]}}""")
            add("""{"type":"user","uuid":"r1","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":"a picture"}]},"toolUseResult":{"type":"image","file":{"base64":"$bytes","note":"a } brace and a \" quote in a string","sizes":[1,[2,{"deep":true}]]}},"sourceToolAssistantUUID":"a1"}""")
            repeat(6) { add("""{"parentUuid":"x","isSidechain":false,"type":"attachment","uuid":"n$it","attachment":{"type":"prompt_snapshot","text":"${"note ".repeat(200_000)}"}}""") }
            add("""{"parentUuid":"x","type":"system","uuid":"s1","subtype":"turn_duration","text":"${"tick ".repeat(200_000)}"}""")
            add("""{"parentUuid":"x","type":"attachment","uuid":"q1","attachment":{"type":"queued_command","commandMode":"prompt","prompt":"Typed while it worked"}}""")
            add("""{"parentUuid":"x","type":"system","uuid":"s2","subtype":"compact_boundary"}""")
            add(said(1, "The last thing said"))
        }
        val file = File(home.newFolder(".claude", "projects", "-work"), "$session.jsonl").apply { writeText(lines.joinToString("\n", postfix = "\n")) }
        assert(file.length() > 12_000_000) { "only ${file.length()} bytes" }
        val log = read("claude", session)
        assertEquals("all of it is read", false, log.cut)
        assertEquals(listOf("The first thing said", "Typed while it worked", "The last thing said"), log.items.filterIsInstance<UserMessage>().map { it.text })
        assertEquals(listOf("A reply"), log.items.filterIsInstance<AgentReply>().map { it.text })
        // The result itself stays; what the tool kept beside it went, braces and quotes in its strings and all.
        assertEquals("a picture", log.items.filterIsInstance<ToolRun>().single().calls.single().result)
        assertEquals(listOf("Conversation compacted"), log.items.filterIsInstance<ChatNote>().map { it.text })
    }

    @Test fun aConversationLongerThanIsReadAtFirstIsCutAtAWholeLineAndSaysSo() {
        // Six megabytes of what is said, each message a line of ten thousand letters: the last three megabytes' worth are read.
        val session = "11111111-2222-3333-4444-555555555555"
        val long = "word ".repeat(2_000)
        val file = File(home.newFolder(".claude", "projects", "-work"), "$session.jsonl")
        file.bufferedWriter().use { out -> repeat(600) { out.write(said(it, "$it $long")); out.write("\n") } }
        val log = read("claude", session)
        assertEquals(true, log.cut)
        val read = log.items.filterIsInstance<UserMessage>().map { it.text.substringBefore(' ').toInt() }
        // The newest are all there, in order and whole; the oldest are not; about half of them fit.
        assertEquals(599, read.last())
        assertEquals((read.first()..599).toList(), read)
        assert(read.size in 280..320) { "${read.size} messages read" }
        assert(log.items.filterIsInstance<UserMessage>().all { it.text.endsWith("word") })
    }

    @Test fun eachAgentsDatesComeWithWhatItSaid() {
        val session = "11111111-2222-3333-4444-555555555555"
        File(home.newFolder(".claude", "projects", "-work"), "$session.jsonl").writeText("""
            {"type":"user","uuid":"u1","parentUuid":null,"timestamp":"2026-12-23T14:00:00.250Z","message":{"role":"user","content":"Hello"}}
            {"type":"assistant","uuid":"u2","parentUuid":"u1","timestamp":"2026-12-23T14:00:05Z","message":{"role":"assistant","content":[{"type":"text","text":"Hi"},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"ls"}}]}}
            {"type":"user","uuid":"u3","parentUuid":"u2","timestamp":"not a date","message":{"role":"user","content":"Undated"}}
        """.trimIndent() + "\n")
        val log = read("claude", session)
        assertEquals(listOf(chatTime("2026-12-23T14:00:00.250Z"), chatTime("2026-12-23T14:00:05Z"), chatTime("2026-12-23T14:00:05Z"), null), log.items.map { it.at })
    }

    @Test fun aPictureSentWhileTheAgentWorkedIsCountedNotWritten() {
        val session = "11111111-2222-3333-4444-555555555555"
        File(home.newFolder(".claude", "projects", "-work"), "$session.jsonl").writeText("""
            {"type":"attachment","uuid":"a1","attachment":{"type":"queued_command","commandMode":"prompt","prompt":[{"type":"text","text":"[Image #6] look at this"},{"type":"image","source":{"type":"base64","data":""}}]}}
        """.trimIndent() + "\n")
        val said = read("claude", session).items.single() as UserMessage
        assertEquals("look at this", said.text)
        assertEquals(1, said.images)
    }

    @Test fun agysDateIsItsCreatedAt() {
        agy("I1 1 server.go:1451] Starting conversation update stream for $agySession", dated = true) {
            assertEquals(chatTime("2026-12-20T03:52:32Z"), read("agy", "").items.single().at)
        }
    }

    private val agySession = "66666666-7777-8888-9999-000000000000"

    /** agy's folder with one conversation, whose log, which this process holds open as agy does, has [lines]. */
    private fun agy(vararg lines: String, dated: Boolean = false, held: () -> Unit) {
        val root = home.newFolder(".gemini", "antigravity-cli")
        val logs = File(root, "brain/$agySession/.system_generated/logs").apply { mkdirs() }
        val date = if (dated) ""","created_at":"2026-12-20T03:52:32Z"""" else ""
        File(logs, "transcript_full.jsonl").writeText("""{"type":"USER_INPUT","step_index":0$date,"content":"<USER_REQUEST>Hello</USER_REQUEST>"}""" + "\n")
        val log = File(root, "log/cli-20261212_165718.log").apply { parentFile!!.mkdirs() }
        log.writeText(lines.joinToString("") { "$it\n" })
        log.inputStream().use { held() }
    }

    @Test fun anAgyThatHoldsNoLockIsFoundByItsLog() {
        val other = "11111111-2222-3333-4444-555555555555"
        agy("I1212 16:57:25.765947     796 server.go:1451] Starting conversation update stream for $other",
            "I1212 16:57:44.678304     804 server.go:1518] Stream goroutine exited for $other, sending completion signal",
            "I1212 16:57:44.679409     832 server.go:1451] Starting conversation update stream for $agySession") {
            val log = read("agy", "")
            assertEquals(agySession, log.session)
            assertEquals("Hello", (log.items.single() as UserMessage).text)
        }
    }

    @Test fun anAgyThatLeftItsConversationHasNothingSaidYet() =
        agy("I1 1 server.go:1451] Starting conversation update stream for $agySession", "I1 1 server.go:1518] Stream goroutine exited for $agySession, sending completion signal") {
            assertEquals(ChatMissing.NotStarted, read("agy", "").missing)
        }
}
