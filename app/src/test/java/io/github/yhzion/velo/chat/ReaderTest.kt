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
}
