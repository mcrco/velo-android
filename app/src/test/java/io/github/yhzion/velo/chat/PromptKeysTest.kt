package io.github.yhzion.velo.chat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptKeysTest {
    /** A program with one menu, which shows what a key did only some reads of its screen later. */
    private class Program(val options: MutableList<String>, val lag: Int = 3) : PromptTerminal {
        var mark = 0
        var title = "Which one?"
        var open = true
        var chosen: String? = null
        val keys = ArrayList<PromptKey>()
        var deaf = false
        /** Runs as a key comes in. */
        var onKey: () -> Unit = {}
        private val due = ArrayDeque<() -> Unit>()
        private var wait = 0

        private fun later(change: () -> Unit) { due += change; wait = lag }
        override fun press(key: PromptKey) {
            keys += key
            onKey()
            if (deaf) return
            later {
                when (key) {
                    PromptKey.Up -> mark = (mark - 1).coerceAtLeast(0)
                    PromptKey.Down -> mark = (mark + 1).coerceAtMost(options.lastIndex)
                    PromptKey.Enter -> { chosen = options[mark]; open = false }
                    PromptKey.Escape, PromptKey.Clear -> open = false
                    PromptKey.ClearLine, PromptKey.Backspace -> Unit
                }
            }
        }
        override fun paste(text: String) = later { options[mark] = text }
        override fun screen(): String {
            if (due.isNotEmpty() && wait-- <= 0) due.removeFirst()()
            if (!open) return "done"
            return "$title\n" + options.withIndex().joinToString("\n") { (i, o) -> "${if (i == mark) "❯" else " "} ${i + 1}. $o" } + "\n\nenter to select · esc to cancel"
        }
    }

    private fun answer(p: Program, target: Int, typed: String? = null, seen: ScreenPrompt = screenPrompt(p.screen())!!) =
        runBlocking { answerPrompt(p, seen, target, typed) }

    @Test fun theMarkGoesToTheChoiceAndEnterFollows() {
        val p = Program(mutableListOf("Yes", "Always", "No"))
        assertEquals(PromptResult.Taken, answer(p, 2))
        assertEquals("No", p.chosen)
        assertEquals(listOf(PromptKey.Down, PromptKey.Down, PromptKey.Enter), p.keys)
    }

    @Test fun theMarkGoesUpToo() {
        val p = Program(mutableListOf("Yes", "Always", "No")).apply { mark = 2 }
        assertEquals(PromptResult.Taken, answer(p, 0))
        assertEquals("Yes", p.chosen)
    }

    @Test fun wordsGoIntoTheRowThatTakesThem() {
        val p = Program(mutableListOf("Red", "Type something else"))
        assertEquals(PromptResult.Taken, answer(p, 1, "green"))
        assertEquals("green", p.chosen)
    }

    @Test fun anotherMenuIsNotAnswered() {
        val p = Program(mutableListOf("Yes", "No"))
        val seen = screenPrompt(p.screen())!!
        p.title = "Delete everything?"
        assertEquals(PromptResult.Changed, answer(p, 0, seen = seen))
        assertEquals(emptyList<PromptKey>(), p.keys)
        p.open = false
        assertEquals(PromptResult.Changed, answer(p, 0, seen = seen))
    }

    @Test fun aMenuThatChangesOnTheWayGetsNoEnter() {
        val p = Program(mutableListOf("Yes", "Always", "No"))
        p.onKey = { if (p.keys.size == 1) p.title = "Delete everything?" }
        assertEquals(PromptResult.Changed, answer(p, 2))
        assertEquals(listOf(PromptKey.Down), p.keys)
    }

    @Test fun aProgramThatDoesNotListenGetsNoEnter() {
        val p = Program(mutableListOf("Yes", "No")).apply { deaf = true }
        assertEquals(PromptResult.Stuck, answer(p, 1))
        assertEquals(listOf(PromptKey.Down), p.keys)
    }
}
