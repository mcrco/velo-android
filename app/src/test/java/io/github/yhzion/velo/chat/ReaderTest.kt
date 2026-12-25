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
