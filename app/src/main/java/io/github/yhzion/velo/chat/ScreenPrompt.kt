package io.github.yhzion.velo.chat

/**
 * One choice of a menu. [label] is its first line and [detail] the lines under it: a description, or the rest of a
 * label the program broke. [checked]: its box, in a menu that takes several choices; null in one that takes one.
 */
data class PromptOption(val label: String, val detail: String = "", val checked: Boolean? = null) {
    /** A choice that takes typed words in its own row. */
    val typed: Boolean get() = label.startsWith("Type something", ignoreCase = true)
}

/**
 * A menu an agent's program shows and waits at: [question], what it is about ([context]), and the [options].
 * [selected] is the row the program's mark stands on; [submit] says there is a row after the options that sends the
 * boxes ticked ([selected] is then `options.size` on it).
 */
data class ScreenPrompt(
    val question: String, val context: String, val options: List<PromptOption>, val selected: Int, val submit: Boolean = false,
    /** The questions of a set asked together (Claude Code's tabs), in order; empty for a lone menu. */
    val steps: List<PromptStep> = emptyList(),
    /** On the last page of such a set, what was chosen for each question, by its name; else empty. */
    val answers: List<Pair<String, String>> = emptyList(),
) {
    val multiple: Boolean get() = options.any { it.checked != null }

    /** Which of [steps] is asked now: the first not answered yet, or `steps.size` on the page that sends them all. */
    val step: Int get() = if (answers.isNotEmpty()) steps.size else steps.indexOfFirst { !it.done }.let { if (it < 0) steps.size else it }

    /** The same menu, wherever its mark stands and whatever is ticked or typed in it. */
    fun same(other: ScreenPrompt): Boolean = question == other.question && context == other.context && submit == other.submit &&
        steps == other.steps && answers == other.answers &&
        options.size == other.options.size && options.indices.all { options[it].label == other.options[it].label || options[it].typed || other.options[it].typed }
}

/** One question of a set asked together: its short [name], and whether it has an answer. */
data class PromptStep(val name: String, val done: Boolean)

/** The first line of the tabs of a set of questions: "Ask", then each question's name, then "Submit". */
private val TABS = Regex("""^\s*(?:←\s+)?Ask\s{2,}\S.*$""")
/** A row of the page that sends a set's answers: a question's name and what was chosen. */
private val ANSWER = Regex("""^\s*([^:]{1,60}):\s+(\S.*)$""")
/** The bar Claude Code draws beside a long question. */
private val QUOTE = Regex("""^(\s*)│ ?""")

private val NUMBERED = Regex("""^\s*(?:([❯›>])\s*)?(\d{1,2})\.\s+(\S.*)$""")
private val MARKED = Regex("""^(\s*[❯›>]\s+)(\S.*)$""")
private val BOX = Regex("""^\[([ xX✔✓])]\s+(.*)$""")
private val SUBMIT = Regex("""^\s*([❯›>])?\s*(Submit|Next)\s*$""")
private val RULE = Regex("""^\s*[─━═]{8,}\s*$""")
private val DASHES = Regex("""^\s*[╌┄┈┅╍]{4,}\s*$""")
/** The line of keys under a menu. Every menu of the three programs has one, and an input box's line says none of these. */
private val KEYS = Regex("""(?i)\b(?:esc to cancel|esc to go back|enter to (?:select|submit|confirm|continue)|enter confirm|press enter to)\b|↑/↓""")

/** How far from the bottom of the screen a menu's last row may be. */
private const val KEY_LINES = 4
private const val CONTEXT_LINES = 24

/**
 * The menu at the bottom of [screen], the text of an agent's terminal, or null when the program is not waiting at one:
 * a permission request, a question, or a question of its start. The programs draw them alike: a mark (`❯`, `›`, `>`)
 * on one of some rows, numbered or not, and a line that names the keys. Text that only looks so, in a reply or in the
 * input box, has no such line under it.
 */
fun screenPrompt(screen: String): ScreenPrompt? {
    val lines = screen.lines().map(::unboxed).dropLastWhile { it.isBlank() }
    return numbered(lines) ?: plain(lines)
}

/** Without the sides of a box drawn around it. */
private fun unboxed(line: String): String {
    val t = line.trimEnd()
    val s = t.trimStart()
    return if (t.length > 1 && s.startsWith("│") && t.endsWith("│")) s.drop(1).dropLast(1).trimEnd() else t
}

/** Whether [lines] from [from] on are the end of a menu: few, with the line of keys among them. */
private fun keysFollow(lines: List<String>, from: Int): Boolean {
    val rest = lines.drop(from).filter { it.isNotBlank() }
    return rest.size in 1..KEY_LINES && rest.any(KEYS::containsMatchIn)
}

private fun numbered(lines: List<String>): ScreenPrompt? {
    val mark = lines.indexOfLast { l -> NUMBERED.matchEntire(l)?.groupValues?.get(1)?.isNotEmpty() == true }
    // A menu whose mark stands on its Submit row marks no numbered one.
    val submitAt = lines.indexOfLast { SUBMIT.matchEntire(it) != null }
    // Without a mark, a menu whose mark is on its Submit row starts at its last numbered row; with neither there is none.
    val from = if (mark >= 0 && mark > submitAt - 60) mark
        else lines.indexOfLast { NUMBERED.matchEntire(it) != null && it.trimStart().first().isDigit() }.takeIf { it >= 0 && submitAt >= 0 } ?: return null
    fun number(i: Int) = NUMBERED.matchEntire(lines[i])!!.groupValues[2].toInt()
    // Up to the first option: each one above has the next lower number.
    val rows = sortedMapOf(number(from) to from)
    var i = from - 1
    while (i >= 0 && rows.firstKey() > 1 && from - i < 60) {
        if (NUMBERED.matchEntire(lines[i]) != null && number(i) == rows.firstKey() - 1) rows[number(i)] = i
        else if (RULE.matches(lines[i])) break
        i--
    }
    if (rows.firstKey() != 1) return null
    i = from + 1
    while (i < lines.size) {
        if (NUMBERED.matchEntire(lines[i]) != null && number(i) == rows.lastKey() + 1) rows[number(i)] = i
        else if (KEYS.containsMatchIn(lines[i]) || RULE.matches(lines[i]) && !optionAfter(lines, i, rows.lastKey() + 1)) break
        i++
    }
    if (rows.size < 2 || !keysFollow(lines, i)) return null
    val submit = submitAt > rows.getValue(rows.lastKey()) && submitAt < i
    val places = rows.values.toList()
    val options = places.map { at -> option(NUMBERED.matchEntire(lines[at])!!.groupValues[3].trim()) }
        .mapIndexed { n, o -> o.copy(detail = under(lines, places[n], places.getOrNull(n + 1) ?: if (submit) submitAt else i)) }
    val selected = places.indexOfFirst { NUMBERED.matchEntire(lines[it])!!.groupValues[1].isNotEmpty() }
        .let { if (it < 0 && submit && SUBMIT.matchEntire(lines[submitAt])!!.groupValues[1].isNotEmpty()) options.size else it }
    if (selected < 0) return null
    return above(lines, places.first(), options, selected, submit)
}

/** A rule inside a menu, before its last rows: the option [number] comes soon after. */
private fun optionAfter(lines: List<String>, at: Int, number: Int): Boolean =
    (at + 1..minOf(at + 2, lines.lastIndex)).any { NUMBERED.matchEntire(lines[it])?.groupValues?.get(2)?.toInt() == number }

private fun option(text: String): PromptOption = BOX.matchEntire(text)?.let { PromptOption(it.groupValues[2].trim(), checked = it.groupValues[1] != " ") } ?: PromptOption(text)

/** The lines under an option, up to the next one. */
private fun under(lines: List<String>, at: Int, end: Int): String =
    lines.subList(at + 1, end).filter { it.isNotBlank() && !RULE.matches(it) }.joinToString(" ") { it.trim() }

/** A menu without numbers: rows in one column, of which one has the mark, between blank lines. */
private fun plain(lines: List<String>): ScreenPrompt? {
    val at = lines.indexOfLast { MARKED.matchEntire(it) != null }
    if (at < 0) return null
    val column = MARKED.matchEntire(lines[at])!!.groupValues[1].length
    fun row(i: Int): Boolean = i in lines.indices && lines[i].length > column && lines[i].take(column).isBlank() && !lines[i][column].isWhitespace()
    var first = at
    while (row(first - 1)) first--
    var last = at
    while (row(last + 1) && !KEYS.containsMatchIn(lines[last + 1])) last++
    if (last == first || !keysFollow(lines, last + 1)) return null
    // An input box with several lines in it looks the same but for its rules.
    if (RULE.matches(lines.getOrElse(first - 1) { "" }) || RULE.matches(lines.getOrElse(last + 1) { "" })) return null
    val options = (first..last).map { PromptOption(lines[it].drop(column).trim()) }
    return above(lines, first, options, at - first, submit = false)
}

/** The prompt with what stands over its options, up to the rule the program drew over it. */
private fun above(lines: List<String>, first: Int, options: List<PromptOption>, selected: Int, submit: Boolean): ScreenPrompt {
    val over = ArrayList<String>()
    var i = first - 1
    while (i >= 0 && over.size < CONTEXT_LINES && !RULE.matches(lines[i])) {
        if (!DASHES.matches(lines[i])) over.add(0, QUOTE.replace(lines[i], "$1"))
        i--
    }
    val steps = tabs(over)
    if (steps.isNotEmpty()) {
        // The page that sends them: a row for each question, and no question of its own.
        val rows = over.filter { it.isNotBlank() }
        val answers = rows.mapNotNull { r -> ANSWER.matchEntire(r)?.let { it.groupValues[1].trim() to it.groupValues[2].trim() } }
        if (rows.isNotEmpty() && answers.size == rows.size && answers.all { (name, _) -> steps.any { it.name == name } })
            return ScreenPrompt("", "", options, selected, submit, steps, answers)
    }
    val asked = over.indexOfLast { it.trimEnd().endsWith("?") || it.contains("? ") }.takeIf { it >= 0 } ?: over.indexOfLast { it.isNotBlank() }
    if (asked < 0) return ScreenPrompt("", "", options, selected, submit)
    // A question over several lines: up to the blank line before it.
    var from = asked
    while (from > 0 && over[from - 1].isNotBlank() && over[from - 1].length > 60 && !over[from - 1].trimEnd().endsWith(".")) from--
    var to = asked
    while (to + 1 < over.size && over[to + 1].isNotBlank()) to++
    val question = over.subList(from, to + 1).joinToString(" ") { it.trim() }
    val context = over.subList(0, from).joinToString("\n").trimIndent().trim('\n').replace(Regex("\n{3,}"), "\n\n")
    return ScreenPrompt(question, context, options, selected, submit, steps)
}

/**
 * The questions named in the tabs at the top of [over], which are taken out of it; none where it has no tabs. A narrow
 * terminal breaks the tabs over two lines or three: they end at "Submit". Names are apart by two spaces or more.
 */
private fun tabs(over: MutableList<String>): List<PromptStep> {
    val start = over.indexOfFirst { it.isNotBlank() }
    if (start < 0 || !TABS.matches(over[start])) return emptyList()
    var end = start
    var words = over[start].trim()
    while (!words.endsWith("Submit") && end + 1 < over.size && end - start < 3 && over[end + 1].isNotBlank()) words += "  " + over[++end].trim()
    if (!words.endsWith("Submit")) return emptyList()
    repeat(end - start + 1) { over.removeAt(start) }
    return words.split(Regex("""\s{2,}""")).map(String::trim).filter { it.isNotEmpty() && it != "←" && it != "→" }
        .drop(1).dropLast(1).map { t ->
            val done = t.endsWith("✔") || t.endsWith("✓")
            PromptStep(t.trimEnd('✔', '✓', ' '), done)
        }
}

/** Whether an agent's program says at the bottom of [screen] that it works and can be interrupted. */
fun screenWorking(screen: String): Boolean =
    screen.lines().filter { it.isNotBlank() }.takeLast(8).any { "esc to interrupt" in it.lowercase() || "esc to cancel" in it.lowercase() } && screenPrompt(screen) == null

/**
 * The words in the input box at the bottom of [screen], or "" for none: the box is between two rules and begins with
 * the program's mark. [typed] is the same screen, row for row, with the hints a program draws faint left blank; agy
 * draws the rules so too. Codex draws no such box, and nothing is said of it.
 */
fun inputBox(screen: String, typed: String = screen): String {
    val lines = screen.lines()
    val end = lines.indexOfLast(RULE::matches)
    val start = if (end > 0) lines.subList(0, end).indexOfLast(RULE::matches) else -1
    if (start < 0 || end - start !in 2..40 || lines.size - end > 12) return ""
    val mark = Regex("""^\s*[❯>]\s?""").find(lines[start + 1].replace('\u00a0', ' ')) ?: return ""
    val words = typed.lines()
    return (start + 1 until end).joinToString("\n") { row ->
        val line = words.getOrElse(row) { "" }
        (if (row == start + 1) line.drop(mark.value.length) else line.removePrefix("  ")).trimEnd()
    }.trim()
}
