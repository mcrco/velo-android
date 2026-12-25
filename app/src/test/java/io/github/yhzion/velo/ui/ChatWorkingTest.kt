package io.github.yhzion.velo.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import io.github.yhzion.velo.chat.ToolCall
import io.github.yhzion.velo.chat.ToolKind
import io.github.yhzion.velo.chat.ToolRun
import io.github.yhzion.velo.fidelity.HostActivityRule
import io.github.yhzion.velo.ui.theme.VeloTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The chat's working line: what it says the agent is at, and which of its two marks that takes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ChatWorkingTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)

    private fun call(name: String, input: Map<String, String>, result: String? = null) = ToolCall("c", name, input, result)

    @Test fun aToolIsAtWorkOnlyUntilItsResultIsThere() {
        assertNull(toolAtWork(null))
        assertEquals(ToolKind.Run, toolAtWork(ToolRun("r", listOf(call("Bash", mapOf("command" to "sleep 30"))))))
        assertNull(toolAtWork(ToolRun("r", listOf(call("Bash", mapOf("command" to "sleep 30"), result = "")))))
        // The last one counts: what came before it is done, whatever the reader has of it.
        assertEquals(ToolKind.Read, toolAtWork(ToolRun("r", listOf(call("Bash", mapOf("command" to "ls"), "a"), call("Read", mapOf("file_path" to "/a"))))))
    }

    @Test fun theProgramsOwnWordsComeFirst() {
        assertEquals("Planning next moves", workingWords("Planning next moves", ToolKind.Run))
        assertEquals("Thinking", workingWords("", null))
        assertEquals("Running", workingWords("", ToolKind.Run))
        assertEquals("Working", workingWords("", ToolKind.Edit))
    }

    @Test fun saysWhatItIsAtWithAndWithoutMotion() {
        var tool by mutableStateOf<ToolKind?>(null)
        compose.mainClock.autoAdvance = false
        compose.setContent { VeloTheme { Column { Working("", tool); Working("", tool, moves = false) } } }
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithTag("chat-working").assertCountEquals(2).assertAll(hasContentDescription("Thinking"))
        // The mark changes, and the line stays.
        tool = ToolKind.Run
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithTag("chat-working").assertCountEquals(2).assertAll(hasContentDescription("Running"))
    }
}
