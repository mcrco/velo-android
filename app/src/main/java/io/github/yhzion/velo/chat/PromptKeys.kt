package io.github.yhzion.velo.chat

import kotlinx.coroutines.delay

/** A key the chat presses for the person. */
enum class PromptKey {
    Up, Down, Enter, Escape,
    /** Ctrl+C: empties the box of a program at rest; it interrupts one at work. */
    Clear,
    /** Ctrl+U: removes the box's line up to the cursor, and interrupts nothing. */
    ClearLine,
    Backspace,
}

/** The terminal a menu is in: its text now, and the ways to type into it. */
interface PromptTerminal {
    fun screen(): String
    fun press(key: PromptKey)
    /** [text] as a paste: no character of it is a command of the program. */
    fun paste(text: String)
}

enum class PromptResult {
    /** The program took the answer. */
    Taken,
    /** The menu was gone or had become another one: nothing was chosen. */
    Changed,
    /** The program did not follow the keys; nothing more was pressed. */
    Stuck,
}

/** How long a program may take to draw what a key did. Over a slow link the key and the screen each cross it. */
private const val KEY_WAIT_MS = 4000L
private const val POLL_MS = 40L

/** agy names the mode of its vim keys at the start of its last line, under its box or menu, and names none for normal mode. */
private val INSERT = Regex("""^\s*-- INSERT --(?:\s|$)""")

/**
 * Whether [screen] is of agy in the insert mode of its vim keys (its setting `editorMode`). There Return begins a new
 * line in the box where it sends the box in normal mode, and Escape only leaves the mode: the next one interrupts. A
 * menu takes its keys as ever in either mode.
 */
fun insertMode(screen: String): Boolean = screen.lines().lastOrNull { it.isNotBlank() }?.let(INSERT::containsMatchIn) == true

/**
 * Leaves agy's insert mode in [terminal] with Escape, and waits until its screen names the mode no more. True when the
 * mode is left or was not on: Return then sends the box and Escape interrupts, as without vim keys. False when the
 * program did not follow; nothing more was pressed. The key that follows must wait for this: Return right after Escape
 * is Alt+Return to a program, a new line again, and a second Escape right after the first empties the box.
 */
suspend fun leaveInsertMode(terminal: PromptTerminal): Boolean {
    if (!insertMode(terminal.screen())) return true
    terminal.press(PromptKey.Escape)
    var waited = 0L
    var left = 0
    while (waited < KEY_WAIT_MS) {
        delay(POLL_MS)
        waited += POLL_MS
        // Twice in a row: a screen read halfway through being drawn names nothing for a moment.
        left = if (insertMode(terminal.screen())) 0 else left + 1
        if (left == 2) return true
    }
    return false
}

/**
 * Return for the words in the box of [terminal]'s program, in agy's insert mode too ([leaveInsertMode]). False when
 * agy did not leave the mode: Return was not pressed, and the words wait in the box.
 */
suspend fun sendBox(terminal: PromptTerminal): Boolean {
    if (!leaveInsertMode(terminal)) return false
    terminal.press(PromptKey.Enter)
    return true
}

/**
 * Chooses the option at [target] of the menu [seen] in [terminal]; its size stands for the Submit row. The program's
 * mark is moved there key by key and Enter is pressed only once the screen shows the mark on that row of that menu:
 * the agents number and bind their menus differently, and one that changed meanwhile is never answered. With [typed],
 * the words go into the row first, which is one that takes them ([PromptOption.typed]).
 */
suspend fun answerPrompt(terminal: PromptTerminal, seen: ScreenPrompt, target: Int, typed: String? = null): PromptResult {
    suspend fun wait(until: (ScreenPrompt?) -> Boolean): Boolean {
        var waited = 0L
        while (!until(screenPrompt(terminal.screen()))) {
            if (waited >= KEY_WAIT_MS) return false
            delay(POLL_MS)
            waited += POLL_MS
        }
        return true
    }
    /** The menu now. A screen read halfway through being drawn has none for a moment. */
    suspend fun menu(): ScreenPrompt? {
        repeat(8) { screenPrompt(terminal.screen())?.let { return it }; delay(POLL_MS) }
        return null
    }
    var now = menu()
    var steps = 0
    while (true) {
        val menu = now
        if (menu == null || !menu.same(seen)) return PromptResult.Changed
        if (menu.selected == target) break
        if (steps++ > seen.options.size * 2) return PromptResult.Stuck
        terminal.press(if (target > menu.selected) PromptKey.Down else PromptKey.Up)
        if (!wait { it?.selected != menu.selected || !it.same(seen) }) return PromptResult.Stuck
        now = menu()
    }
    if (typed != null) {
        terminal.paste(typed)
        // The row shows the words in its label's place.
        if (!wait { it == null || it.options.getOrNull(target)?.typed != true }) return PromptResult.Stuck
            }
    val before = menu()
    if (before == null || !before.same(seen) || before.selected != target) return PromptResult.Changed
    terminal.press(PromptKey.Enter)
    // A box ticks and the menu stays; any other choice takes the menu away or brings the next one.
    return if (wait { it == null || !it.same(seen) || it.options.map(PromptOption::checked) != before.options.map(PromptOption::checked) }) PromptResult.Taken
        else PromptResult.Stuck
}
