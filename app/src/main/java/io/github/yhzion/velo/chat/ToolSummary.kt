package io.github.yhzion.velo.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a tool does, for its icon and for the line that sums several up. */
enum class ToolKind { Run, Read, Edit, Search, Web, Agent, Plan, Ask, Other }

/** A call in one line: [verb], then [subject], which is [code] when it is a command, a path or a pattern. */
data class ToolSummary(val kind: ToolKind, val verb: String, val subject: String, val code: Boolean)

/** One part of a call's opened details. */
sealed interface ToolDetail {
    /** Text as a program wrote or reads it, in [language] when that is known. */
    data class Code(val text: String, val language: String = "") : ToolDetail
    /** What an edit took out and put in. */
    data class Change(val old: String, val new: String) : ToolDetail
    data class Markdown(val blocks: List<MdBlock>) : ToolDetail
}

private fun ToolCall.first(vararg keys: String): String = keys.firstNotNullOfOrNull { k -> input[k]?.takeIf { it.isNotBlank() } }.orEmpty()

/** The last element of a path; agy writes some as `file://` links. */
internal fun fileName(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }

private fun oneLine(text: String): String = text.trim().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").take(240)

/** The files a patch of Codex names. */
private fun patchedFiles(patch: String): List<String> =
    Regex("""^\*\*\* (?:Add|Update|Delete) File: (.+)$""", RegexOption.MULTILINE).findAll(patch).map { it.groupValues[1].trim() }.toList()

/** [call] in one line, for the tools of the three agents; any other tool by its own name. */
fun toolSummary(call: ToolCall): ToolSummary {
    fun of(kind: ToolKind, verb: String, subject: String, code: Boolean = true) = ToolSummary(kind, verb, oneLine(subject), code)
    return when (val name = call.name) {
        "Bash", "exec_command", "shell", "shell_command", "local_shell_call", "run_command", "exec" -> {
            val said = call.first("description", "toolSummary")
            if (said.isNotEmpty()) of(ToolKind.Run, "", said, code = false)
            else of(ToolKind.Run, "Ran", call.first("command", "cmd", "CommandLine", "input"))
        }
        "Read", "read_file", "view_file", "view_image", "NotebookRead" -> of(ToolKind.Read, "Read", fileName(call.first("file_path", "Path", "AbsolutePath", "path", "notebook_path")))
        "Edit", "MultiEdit", "edit_file", "NotebookEdit", "replace_file_content", "multi_replace_file_content" ->
            of(ToolKind.Edit, "Edited", fileName(call.first("file_path", "Path", "TargetFile", "notebook_path", "path")))
        "Write", "write_file", "write_to_file" -> of(ToolKind.Edit, "Wrote", fileName(call.first("file_path", "Path", "TargetFile", "path")))
        "apply_patch" -> {
            val files = patchedFiles(call.first("input", "patch"))
            if (files.size == 1) of(ToolKind.Edit, "Edited", fileName(files[0])) else of(ToolKind.Edit, "Edited", if (files.isEmpty()) "files" else "${files.size} files", code = false)
        }
        "Grep", "Glob", "grep_search", "find_by_name", "codebase_search" -> of(ToolKind.Search, "Searched for", call.first("pattern", "Query", "Pattern", "query"))
        "LS", "list_dir", "list_directory" -> of(ToolKind.Search, "Listed", fileName(call.first("path", "DirectoryPath", "Path")))
        "WebSearch", "web_search", "search_web", "web_search_call" -> of(ToolKind.Web, "Searched the web for", call.first("query"), code = false)
        "WebFetch", "read_url_content" -> of(ToolKind.Web, "Opened", call.first("url", "Url").removePrefix("https://").removePrefix("http://"), code = false)
        "Agent", "Task", "invoke_subagent" -> of(ToolKind.Agent, "Agent:", call.first("description", "Role", "Prompt"), code = false)
        "TodoWrite", "update_plan", "update_steps", "TaskCreate", "TaskUpdate" -> of(ToolKind.Plan, "Updated the plan", "", code = false)
        "ExitPlanMode" -> of(ToolKind.Plan, "Proposed a plan", "", code = false)
        "AskUserQuestion", "ask_question", "request_user_input" -> of(ToolKind.Ask, "Asked", questions(call.first("questions")).firstOrNull().orEmpty(), code = false)
        "Skill" -> of(ToolKind.Other, "Used skill", call.first("skill"), code = false)
        "ToolSearch" -> of(ToolKind.Other, "Looked up tools", "", code = false)
        "write_stdin" -> of(ToolKind.Run, "Typed into", "a running command", code = false)
        else -> {
            // mcp__server__tool, and mcp__server.tool of some versions.
            val parts = name.removePrefix("mcp__").split("__").filter { it.isNotEmpty() }
            if (name.startsWith("mcp__") && parts.size >= 2) of(ToolKind.Other, parts[0].replace('_', ' ') + ":", parts.drop(1).joinToString(" ").replace('_', ' '), code = false)
            else of(ToolKind.Other, name.ifEmpty { "Tool" }, "", code = false)
        }
    }
}

/** The questions a question tool asked, from its field. Its answer is the call's result. */
internal fun questions(field: String): List<String> {
    val root = try { Json.parseToJsonElement(field) } catch (_: IllegalArgumentException) { return emptyList() }
    return (root as? JsonArray).orEmpty().mapNotNull { q ->
        ((q as? JsonObject)?.let { it["question"] ?: it["Question"] } as? JsonPrimitive)?.contentOrNull
    }
}

/** Several calls in one line, such as "Ran 3 commands, read 2 files". */
fun runSummary(calls: List<ToolCall>): String {
    val counts = LinkedHashMap<ToolKind, Int>()
    for (c in calls) counts.merge(toolSummary(c).kind, 1, Int::plus)
    fun n(count: Int, one: String, many: String) = if (count == 1) one else many.replace("#", count.toString())
    return counts.entries.joinToString(", ") { (kind, count) ->
        when (kind) {
            ToolKind.Run -> n(count, "ran a command", "ran # commands")
            ToolKind.Read -> n(count, "read a file", "read # files")
            ToolKind.Edit -> n(count, "edited a file", "made # edits")
            ToolKind.Search -> n(count, "searched the code", "searched the code # times")
            ToolKind.Web -> n(count, "looked on the web", "looked on the web # times")
            ToolKind.Agent -> n(count, "started an agent", "started # agents")
            ToolKind.Plan -> "updated the plan"
            ToolKind.Ask -> n(count, "asked a question", "asked # questions")
            ToolKind.Other -> n(count, "used a tool", "used # tools")
        }
    }.replaceFirstChar { it.uppercase() }
}

private val LANGUAGES = mapOf(
    "kt" to "kotlin", "kts" to "kotlin", "java" to "java", "js" to "js", "jsx" to "js", "mjs" to "js", "ts" to "ts", "tsx" to "ts", "py" to "python",
    "rb" to "ruby", "go" to "go", "rs" to "rust", "c" to "c", "h" to "c", "cc" to "cpp", "cpp" to "cpp", "hpp" to "cpp", "cs" to "csharp", "swift" to "swift",
    "zig" to "zig", "sh" to "sh", "bash" to "sh", "zsh" to "sh", "json" to "json", "yml" to "yaml", "yaml" to "yaml", "toml" to "toml", "sql" to "sql",
    "pl" to "perl", "lua" to "lua", "php" to "php", "css" to "css", "html" to "html", "xml" to "html",
)

/** What opening [call] shows of what was asked for. Its result comes after it. */
fun toolDetails(call: ToolCall): List<ToolDetail> {
    val path = call.first("file_path", "Path", "TargetFile", "notebook_path", "path")
    val language = LANGUAGES[path.substringAfterLast('.', "").lowercase()].orEmpty()
    return when (call.name) {
        "Edit", "edit_file" -> listOf(ToolDetail.Code(path),
            ToolDetail.Change(call.first("old_string", "old_str", "Target"), call.first("new_string", "new_str", "Replacement")))
        "Write", "write_file", "write_to_file" -> listOf(ToolDetail.Code(path), ToolDetail.Code(call.first("content", "Content", "CodeContent"), language))
        "apply_patch" -> listOf(ToolDetail.Code(call.first("input", "patch"), "diff"))
        "ExitPlanMode" -> listOf(ToolDetail.Markdown(parseMarkdown(call.first("plan"))))
        "AskUserQuestion", "ask_question", "request_user_input" -> listOf(ToolDetail.Markdown(parseMarkdown(questions(call.first("questions")).joinToString("\n\n"))))
        "Bash", "exec_command", "shell", "shell_command", "run_command", "exec" -> listOf(ToolDetail.Code(call.first("command", "cmd", "CommandLine", "input"), "sh"))
        else -> call.input.entries.filter { it.value.isNotBlank() }.sortedBy { it.value.length }
            .joinToString("\n") { (k, v) -> "$k: $v" }.takeIf { it.isNotEmpty() }?.let { listOf(ToolDetail.Code(it)) }.orEmpty()
    }
}
