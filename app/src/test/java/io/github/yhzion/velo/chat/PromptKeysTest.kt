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

    /**
     * agy 1.5.22 with vim keys (`"editorMode": "vim"`), as its terminal behaved: the box, the mode it names under it,
     * and what Return and Escape do in each mode. It shows what a key did only some reads of its screen later.
     */
    private class Agy(var insert: Boolean, var working: Boolean = false, val lag: Int = 3) : PromptTerminal {
        var box = ""
        val sent = ArrayList<String>()
        var interrupted = false
        val keys = ArrayList<PromptKey>()
        var deaf = false
        /** Reads of the screen that come without the line under the box: a screen caught halfway through being drawn. */
        var torn = 0
        /** An Escape the program has not acted on yet: a key right after it makes one chord of the two. */
        private var escape = false
        private val due = ArrayDeque<() -> Unit>()
        private var wait = 0

        private fun later(change: () -> Unit) { due += change; wait = lag }
        override fun press(key: PromptKey) {
            keys += key
            if (deaf) return
            when (key) {
                // A second Escape right after the first empties the box.
                PromptKey.Escape -> if (escape) { due.clear(); escape = false; insert = false; box = "" } else {
                    escape = true
                    later { escape = false; if (insert) insert = false else if (working) { working = false; interrupted = true } }
                }
                // Return right after Escape is Alt+Return: a new line, and the mode stays.
                PromptKey.Enter -> if (escape) { due.clear(); escape = false; box += "\n" } else later {
                    if (insert) box += "\n" else { sent += box; box = "" }
                }
                else -> Unit
            }
        }
        override fun paste(text: String) = later { box += text }
        override fun screen(): String {
            if (due.isNotEmpty() && wait-- <= 0) due.removeFirst()()
            val rule = "─".repeat(44)
            val under = listOfNotNull("-- INSERT --".takeIf { insert }, if (working) "esc to cancel" else "? for shortcuts".takeIf { box.isEmpty() }).joinToString(" ")
            val lines = listOf("  an earlier reply", "", rule) + "> $box".lines().mapIndexed { i, l -> if (i == 0) l else "  $l" } + rule
            return (if (torn-- > 0) lines else lines + under).joinToString("\n")
        }
    }

    @Test fun inAgysInsertModeTheModeIsLeftBeforeReturnSendsTheBox() {
        val agy = Agy(insert = true).apply { box = "hello" }
        assertEquals(true, runBlocking { sendBox(agy) })
        repeat(5) { agy.screen() }
        assertEquals(listOf(PromptKey.Escape, PromptKey.Enter), agy.keys)
        assertEquals(listOf("hello"), agy.sent)
        assertEquals("", agy.box)
    }

    /** What the chat did before: the words stayed in the box with a new line after them. */
    @Test fun returnAloneInAgysInsertModeSendsNothing() {
        val agy = Agy(insert = true).apply { box = "hello" }
        agy.press(PromptKey.Enter)
        repeat(5) { agy.screen() }
        assertEquals(emptyList<String>(), agy.sent)
        assertEquals("hello\n", agy.box)
    }

    @Test fun inNormalModeAndWithoutVimKeysReturnIsTheOnlyKey() {
        val agy = Agy(insert = false).apply { box = "hello" }
        assertEquals(true, runBlocking { sendBox(agy) })
        repeat(5) { agy.screen() }
        assertEquals(listOf(PromptKey.Enter), agy.keys)
        assertEquals(listOf("hello"), agy.sent)
    }

    /** Return while Escape is still on its way would be Alt+Return: the wait is for a whole screen, read twice. */
    @Test fun aScreenCaughtHalfwayDrawnIsNotTakenForTheModeLeft() {
        val agy = Agy(insert = true, lag = 6).apply { box = "hello"; torn = 0 }
        runBlocking {
            // The first read after Escape comes without the line that names the mode.
            val reads = object : PromptTerminal by agy {
                var n = 0
                override fun screen(): String { if (n++ == 1) agy.torn = 1; return agy.screen() }
            }
            assertEquals(true, sendBox(reads))
        }
        repeat(8) { agy.screen() }
        assertEquals(listOf("hello"), agy.sent)
    }

    @Test fun agyThatDoesNotLeaveInsertModeGetsNoReturnAndNoSecondEscape() {
        val agy = Agy(insert = true).apply { box = "hello"; deaf = true }
        assertEquals(false, runBlocking { sendBox(agy) })
        assertEquals(listOf(PromptKey.Escape), agy.keys)
        assertEquals("hello", agy.box)
    }

    /** As the chat's Stop does it: the first Escape leaves the mode, the next interrupts, and the box keeps its words. */
    @Test fun inAgysInsertModeTheSecondEscapeInterruptsAndTheBoxKeepsItsWords() {
        val agy = Agy(insert = true, working = true).apply { box = "not sent yet" }
        runBlocking {
            assertEquals(true, leaveInsertMode(agy))
            agy.press(PromptKey.Escape)
        }
        repeat(5) { agy.screen() }
        assertEquals(true, agy.interrupted)
        assertEquals("not sent yet", agy.box)
        assertEquals(listOf(PromptKey.Escape, PromptKey.Escape), agy.keys)
    }

    /** The lines under agy's box and under its menus, as its terminal drew them 90, 44 and 36 columns wide. */
    @Test fun insertModeIsReadFromTheLineUnderAgysBox() {
        val rule = "─".repeat(44)
        fun box(under: String, words: String = "") = "  ok\n\n$rule\n> $words\n$rule\n$under\n\n\n"
        assertEquals(true, insertMode(box("-- INSERT -- ? for shortcuts                                     auto · Gemini Neon · high")))
        assertEquals(true, insertMode(box("-- INSERT -- ? for shortcuts")))
        assertEquals(true, insertMode(box("-- INSERT --                                                     auto · Gemini Neon · high", "say hi")))
        assertEquals(true, insertMode(box("-- INSERT -- esc to cancel                                       auto · Gemini Neon · high")))
        assertEquals(true, insertMode("Run this command?\n> 1. Yes, run command\n  2. No, cancel\n\n  ↑/↓ Navigate · tab Amend · ctrl+g edit/expand command\n-- INSERT -- esc to cancel                               accept-edits · Gemini Neon · high"))
        // Normal mode names nothing, and neither does agy without vim keys.
        assertEquals(false, insertMode(box("? for shortcuts                                                  auto · Gemini Neon · high")))
        assertEquals(false, insertMode(box("                                                                 auto · Gemini Neon · high", "say hi")))
        assertEquals(false, insertMode(box("esc to cancel                                                    auto · Gemini Neon · high")))
        assertEquals(false, insertMode(box("", "say hi")))
        assertEquals(false, insertMode(box("-- VISUAL --                                             accept-edits · Gemini Neon · high", "abc def")))
        assertEquals(false, insertMode(box("-- V-LINE --                                             accept-edits · Gemini Neon · high", "abc def")))
        // The words in a reply or in the box are not the line under it.
        assertEquals(false, insertMode("  vim says\n-- INSERT --\n  at the bottom\n\n$rule\n> \n$rule\n? for shortcuts"))
        assertEquals(false, insertMode(box("? for shortcuts", "a\n  -- INSERT --\n  b")))
        assertEquals(false, insertMode(box("", "a\n  -- INSERT --")))
        assertEquals(false, insertMode(""))
    }
}
