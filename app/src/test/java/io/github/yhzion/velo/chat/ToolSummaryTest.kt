package io.github.yhzion.velo.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolSummaryTest {
    private fun line(name: String, vararg input: Pair<String, String>) = toolSummary(ToolCall("1", name, mapOf(*input))).let { "${it.verb} ${it.subject}".trim() }

    @Test fun theToolsOfTheThreeAgents() {
        assertEquals("List files", line("Bash", "command" to "ls", "description" to "List files"))
        assertEquals("Ran ls -l", line("exec_command", "cmd" to "ls -l"))
        assertEquals("Ran make", line("run_command", "CommandLine" to "make"))
        assertEquals("Read Core.zig", line("Read", "file_path" to "/a/b/Core.zig"))
        assertEquals("Read Core.zig", line("read_file", "Path" to "file:///a/b/Core.zig"))
        assertEquals("Edited x.kt", line("edit_file", "Path" to "/x.kt", "Target" to "a", "Replacement" to "b"))
        assertEquals("Edited a.txt", line("apply_patch", "input" to "*** Begin Patch\n*** Update File: d/a.txt\n@@\n"))
        assertEquals("Edited 2 files", line("apply_patch", "input" to "*** Update File: a\n*** Add File: b\n"))
        assertEquals("chrome devtools: take snapshot", line("mcp__chrome_devtools__take_snapshot"))
        assertEquals("Asked Which?", line("AskUserQuestion", "questions" to """[{"question":"Which?"}]"""))
        assertEquals("some_new_tool", line("some_new_tool"))
    }

    @Test fun severalInOneLine() {
        val calls = listOf("Bash", "Read", "Bash", "Read", "Edit").mapIndexed { i, n -> ToolCall("$i", n, emptyMap()) }
        assertEquals("Ran 2 commands, read 2 files, edited a file", runSummary(calls))
    }
}
