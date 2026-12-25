package io.github.yhzion.velo.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The screens are those of Claude Code 2.1.346, agy 1.5.22 and Codex, as their terminals showed them. */
class ScreenPromptTest {
    private val rule = "─".repeat(80)
    private val dashes = "╌".repeat(80)

    private val claudeCommand = """
⏺ Creating empty file made-by-claude.txt in working directory
  ⎿  $ touch made-by-claude.txt

$rule
 Bash command
 Create empty file made-by-claude.txt in working directory
$dashes
 touch made-by-claude.txt
$dashes
 Do you want to proceed?
 ❯ 1. Yes
   2. Yes, and always allow access to
      /private/tmp/trial from this project
   3. Yes, and switch to auto mode · auto mode handles these prompts for you
   4. No

 tab to amend · ctrl+x r to report unwanted prompt · esc to cancel
"""

    @Test fun aPermissionOfClaudeCode() {
        val p = screenPrompt(claudeCommand)!!
        assertEquals("Do you want to proceed?", p.question)
        assertEquals("Bash command\nCreate empty file made-by-claude.txt in working directory\ntouch made-by-claude.txt", p.context)
        assertEquals(listOf("Yes", "Yes, and always allow access to", "Yes, and switch to auto mode · auto mode handles these prompts for you", "No"), p.options.map { it.label })
        assertEquals("/private/tmp/trial from this project", p.options[1].detail)
        assertEquals(0, p.selected)
        assertFalse(p.multiple)
    }

    private val agy = """
● Ran (touch made-by-agy.txt) (ctrl+o to expand)

Command
$rule

Requesting permission for:
   touch made-by-agy.txt

Run this command?
  1. Yes, run command
  2. Yes, and always allow in this conversation for commands that start with
'touch'
  3. Yes, and always allow for commands that start with 'touch' (Persist to
settings.json)
> 4. No, cancel

  ↑/↓ Navigate · tab Amend · ctrl+g edit/expand command
esc to cancel                                               Gemini 4 Neon · high
"""

    @Test fun aPermissionOfAgy() {
        val p = screenPrompt(agy)!!
        assertEquals("Run this command?", p.question)
        assertEquals("Requesting permission for:\n   touch made-by-agy.txt", p.context)
        assertEquals(4, p.options.size)
        assertEquals("'touch'", p.options[1].detail)
        assertEquals("settings.json)", p.options[2].detail)
        assertEquals("No, cancel", p.options[3].label)
        assertEquals("", p.options[3].detail)
        assertEquals(3, p.selected)
    }

    @Test fun aMenuWithoutNumbers() {
        val p = screenPrompt("""
Accessing workspace:

/private/tmp/trial

Do you trust the contents of this project?

Antigravity CLI requires permission to read, edit, and execute files here.

> Yes, I trust this folder
  No, exit

  ↑/↓ Navigate · enter Confirm
                                                     auto · Gemini 4 Neon · high
""")!!
        assertEquals(listOf("Yes, I trust this folder", "No, exit"), p.options.map { it.label })
        assertEquals(0, p.selected)
        assertEquals("Do you trust the contents of this project?", p.question)
    }

    @Test fun aMenuOfCodex() {
        val p = screenPrompt("""
  Hooks need review
  1 hook is new or changed.
  Hooks can run outside the sandbox after you trust them.

  1. Review hooks
  2. Trust all and continue
› 3. Continue without trusting (hooks won't run)

  Press enter to confirm or esc to go back
""")!!
        assertEquals(3, p.options.size)
        assertEquals(2, p.selected)
        assertTrue("Hooks can run outside the sandbox after you trust them." in p.question)
    }

    private val colour = """
$rule
  Ask · Colour

  Which colour do you prefer?
  ❯ 1. Red
       Choose red as your preferred colour.
    2. Blue
       Choose blue as your preferred colour.
    3. Type something else

  ↑/↓ to navigate · enter to select · esc to cancel
"""

    @Test fun aQuestionOfClaudeCode() {
        val p = screenPrompt(colour)!!
        assertEquals("Which colour do you prefer?", p.question)
        assertEquals("Ask · Colour", p.context)
        assertEquals(PromptOption("Red", "Choose red as your preferred colour."), p.options[0])
        assertTrue(p.options[2].typed)
        assertEquals(1, p.options.count { it.typed })
    }

    @Test fun wordsTypedInAMenuLeaveItTheSame() {
        val before = screenPrompt(colour)!!
        val after = screenPrompt(colour.replace("❯ 1.", "  1.").replace("    3. Type something else", "  ❯ 3. green please")
            .replace("↑/↓ to navigate · enter to select · esc to cancel", "-- INSERT -- · ↑/↓ to navigate · enter to submit · ctrl+g to edit in VS Code"))!!
        assertEquals(2, after.selected)
        assertTrue(before.same(after))
        assertFalse(before.same(screenPrompt(claudeCommand)!!))
        assertFalse(before.same(screenPrompt(colour.replace("Blue", "Green"))!!))
    }

    private fun fruit(mark: Int, apple: String = " ") = """
$rule
  Ask · Fruit

  Which fruits do you like? Select all that apply.
  ${if (mark == 0) "❯" else " "} 1. [$apple] Apple
           Apple
  ${if (mark == 1) "❯" else " "} 2. [ ] Pear
           Pear
  ${if (mark == 2) "❯" else " "} 3. [ ] Fig
           Fig
    4. [ ] Type something else
  ${if (mark == 4) "❯" else " "}    Submit

  ↑/↓ to navigate · space to toggle · esc to cancel
"""

    @Test fun aMenuThatTakesSeveral() {
        val p = screenPrompt(fruit(0, "✔"))!!
        assertTrue(p.multiple)
        assertTrue(p.submit)
        assertEquals(listOf(true, false, false, false), p.options.map { it.checked })
        assertEquals("Apple", p.options[0].label)
        assertEquals(0, p.selected)
        assertEquals("Which fruits do you like? Select all that apply.", p.question)
        val done = screenPrompt(fruit(4))!!
        assertEquals("the mark is on Submit", 4, done.selected)
        assertTrue(done.same(p))
    }

    @Test fun noMenuIsReadFromAnInputBoxOrAReply() {
        for (screen in listOf(
            "",
            "$rule\n❯ Try \"how does <filepath> work?\"\n$rule\n  -- INSERT -- ⏵⏵ auto mode on (shift+tab to cycle) · ← for agents",
            "$rule\n> \n$rule\n? for shortcuts                                             Gemini 4 Neon · high",
            "$rule\n❯ 1. do this\n  2. do that\n$rule\n  ⏸ manual mode on · esc to interrupt",
            "$rule\n❯ first line\n  second line\n$rule\n  ⏸ manual mode on · esc to interrupt",
            "⏺ Two ways:\n  1. One\n  2. Two\n\n$rule\n❯ \n$rule\n  ? for shortcuts",
            // A menu answered a while ago, with more under it.
            claudeCommand + "\n⏺ done\n\n⏺ more\n\n⏺ and more\n$rule\n❯ \n$rule\n  ? for shortcuts",
        )) assertNull(screen, screenPrompt(screen))
    }

    @Test fun anEditShowsItsChange() {
        val p = screenPrompt("$rule\n Edit file\n note.txt\n$dashes\n 1 -hello\n 1 +goodbye\n$dashes\n Do you want to make this edit to note.txt?\n ❯ 1. Yes\n   2. No\n\n esc to cancel")!!
        assertEquals("Edit file\nnote.txt\n1 -hello\n1 +goodbye", p.context)
        assertEquals("Do you want to make this edit to note.txt?", p.question)
    }

    @Test fun theWordsLeftInTheInputBox() {
        assertEquals("", inputBox("$rule\n❯\u00a0\n$rule\n  ? for shortcuts"))
        assertEquals("one\ntwo", inputBox("text\n$rule\n❯ one\n  two\n$rule\n  ⏸ manual mode on"))
        assertEquals("one", inputBox("$rule\n> one\n$rule\n"))
        assertEquals("only a hint", "", inputBox("$rule\n❯ Try this\n$rule", "$rule\n❯\n$rule"))
        assertEquals("rules drawn as faint as a hint", "one", inputBox("$rule\n> one\n$rule\n? for shortcuts", "\n> one"))
        assertEquals("no box", "", inputBox("> a quote\nmore"))
        assertEquals("a menu", "", inputBox(claudeCommand))
    }

    @Test fun whetherAProgramWorks() {
        assertTrue(screenWorking("$rule\n❯ \n$rule\n  ⏸ manual mode on · esc to interrupt"))
        assertFalse(screenWorking("$rule\n❯ \n$rule\n  ⏸ manual mode on · ? for shortcuts"))
        assertFalse("a menu waits; nothing works", screenWorking(agy))
        assertNotNull(screenPrompt(agy))
    }

    @Test fun aSubmitOrNextLineWithNoNumberedRowIsNoMenu() {
        // A pane at a "Next" line, with no numbered row under a digit: there is no row to start from (a crash in 2.42.0).
        assertNull(screenPrompt("Some reply\n\n  Next\n\n  enter to continue"))
        assertNull(screenPrompt("  > 1. a quoted step\n" + "\n".repeat(70) + "Submit\n  esc to cancel"))
        assertNull(screenPrompt("Submit"))
    }

    @Test fun aSetOfQuestionsHasItsTabsAsSteps() {
        val p = screenPrompt("""
            |Some reply
            |$rule
            |  Ask  Colour ✔   Wild cards   Pet   Submit
            |  What is your favourite colour?
            |  ❯ 1. Red
            |       Red is your favourite colour.
            |    2. Green
            |    3. Type something else
            |  ↑/↓ to navigate · ←/→ to switch · enter to select · esc to cancel
        """.trimMargin())!!
        assertEquals("What is your favourite colour?", p.question)
        assertEquals("", p.context)
        assertEquals(listOf(PromptStep("Colour", true), PromptStep("Wild cards", false), PromptStep("Pet", false)), p.steps)
        assertEquals(1, p.step)
        assertEquals(listOf("Red", "Green", "Type something else"), p.options.map { it.label })
    }

    @Test fun tabsBrokenOverTwoLinesAndALongQuestionsBar() {
        val p = screenPrompt("""
            |$rule
            |  Ask  Wild cards ✔   Bombs ✔   Combinations
            |  Suits   Submit
            |  │ When you have a completely free weekend ahead of you with no obligations,
            |  │ no errands to run, and nobody expecting anything from you at all, which of
            |  │ these two ways of spending that time sounds more appealing to you?
            |  ❯ 1. Stay home
            |       A quiet weekend indoors.
            |    2. Go out
            |  ↑/↓ to navigate · ←/→ to switch · enter to select · esc to cancel
        """.trimMargin())!!
        assertEquals(listOf("Wild cards", "Bombs", "Combinations", "Suits"), p.steps.map { it.name })
        assertEquals(2, p.step)
        assertTrue(p.question, p.question.startsWith("When you have a completely free weekend") && p.question.endsWith("appealing to you?") && "│" !in p.question)
    }

    @Test fun theLastPageOfASetListsItsAnswers() {
        val p = screenPrompt("""
            |$rule
            |  Ask  Colour ✔   Season ✔   Pet ✔   Submit
            |  Colour:  Red
            |  Season:  Summer
            |  Pet:     Cat
            |  ❯ 1. Submit answers
            |    2. Cancel
            |  ↑/↓ to navigate · ←/→ to switch · enter to select · esc to cancel
        """.trimMargin())!!
        assertEquals(listOf("Colour" to "Red", "Season" to "Summer", "Pet" to "Cat"), p.answers)
        assertEquals("", p.question)
        assertEquals(3, p.step)
        assertEquals(listOf("Submit answers", "Cancel"), p.options.map { it.label })
    }

    @Test fun aLoneMenuHasNoSteps() {
        val p = screenPrompt("""
            |$rule
            |  Do you want to run this?
            |  ❯ 1. Yes
            |    2. No
            |  esc to cancel
        """.trimMargin())!!
        assertEquals(emptyList<PromptStep>(), p.steps)
    }
}
