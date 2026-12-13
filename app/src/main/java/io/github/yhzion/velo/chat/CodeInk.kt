package io.github.yhzion.velo.chat

/** What a stretch of code is, as far as its colour goes. */
enum class CodeInk { Keyword, String, Number, Comment, Added, Removed }

data class CodeSpan(val start: Int, val end: Int, val ink: CodeInk)

private val WORDS: Map<String, Set<String>> = run {
    fun w(s: String) = s.split(' ').toSet()
    val c = "if else for while do switch case break continue return struct enum const static void int char float double long short unsigned signed bool true false sizeof typedef extern goto default"
    mapOf(
        "c" to w(c), "cpp" to w("$c class public private protected virtual override namespace template typename using new delete this nullptr auto constexpr try catch throw operator"),
        "csharp" to w("$c class public private protected internal namespace using new this null var string async await foreach in try catch throw interface override readonly get set"),
        "java" to w("$c class public private protected package import new this null final abstract interface extends implements try catch finally throw throws boolean byte super instanceof record var"),
        "kotlin" to w("if else for while do when break continue return fun val var class object interface data sealed enum private internal public protected override open abstract suspend import package is in as by null true false this super try catch finally throw companion inline const lateinit out typealias it"),
        "swift" to w("if else for while switch case break continue return func let var class struct enum protocol extension private public internal override import in as is nil true false self super try catch throw throws guard defer async await static init where"),
        "js" to w("if else for while do switch case break continue return function const let var class extends new this null undefined true false import export from default async await try catch finally throw typeof instanceof in of yield static"),
        "python" to w("if elif else for while break continue return def class import from as in is not and or None True False try except finally raise with lambda yield async await pass global nonlocal self assert del match case"),
        "go" to w("if else for range switch case break continue return func var const type struct interface map chan go defer select package import nil true false string int bool error byte default fallthrough make new"),
        "rust" to w("if else for while loop match break continue return fn let mut const static struct enum impl trait pub use mod crate self Self super as in ref move async await dyn where unsafe true false type"),
        "zig" to w("if else for while switch break continue return fn const var pub struct enum union error try catch defer errdefer comptime inline extern export null undefined true false and or orelse test usingnamespace unreachable"),
        "ruby" to w("if elsif else unless for while until case when break next return def class module end do begin rescue ensure raise yield self nil true false and or not require attr_accessor"),
        "sh" to w("if then else elif fi for while until do done case esac in function return exit export local set unset echo cd sudo source"),
        "sql" to w("select from where and or not insert into values update set delete create table index drop alter join left right inner outer on as group by order limit having distinct null primary key SELECT FROM WHERE AND OR NOT INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE INDEX DROP ALTER JOIN LEFT RIGHT INNER OUTER ON AS GROUP BY ORDER LIMIT HAVING DISTINCT NULL PRIMARY KEY"),
        "json" to w("true false null"), "yaml" to w("true false null"), "toml" to w("true false"),
        "lua" to w("if then else elseif end for while do repeat until function local return break nil true false and or not in"),
        "perl" to w("if elsif else unless for foreach while until last next return sub my our local use package undef and or not"),
        "php" to w("$c class public private protected function new this null echo foreach as use namespace try catch throw array"),
    )
}

private val ALIASES = mapOf("kt" to "kotlin", "javascript" to "js", "typescript" to "js", "ts" to "js", "jsx" to "js", "tsx" to "js", "py" to "python", "rs" to "rust",
    "golang" to "go", "bash" to "sh", "shell" to "sh", "zsh" to "sh", "console" to "sh", "rb" to "ruby", "yml" to "yaml", "jsonc" to "json", "c++" to "cpp", "h" to "c", "cs" to "csharp", "patch" to "diff")

/** Longer code is drawn in one ink: colour is no help in that much, and costs the more. */
private const val LONGEST = 60_000

/**
 * The coloured stretches of [text] in [language], in order and none over another. Read word by word, not parsed: wrong
 * ink now and then, on code no tool of the phone knows in full. Empty for a language it has no words of.
 */
fun codeSpans(text: String, language: String): List<CodeSpan> {
    val name = language.lowercase().let { ALIASES[it] ?: it }
    if (text.length > LONGEST) return emptyList()
    if (name == "diff") return diffSpans(text)
    val words = WORDS[name] ?: return emptyList()
    val hash = name in setOf("python", "ruby", "sh", "yaml", "toml", "perl")
    val dashes = name == "sql" || name == "lua"
    val slashes = !hash && !dashes && name != "json"
    val out = ArrayList<CodeSpan>()
    var i = 0
    fun lineEnd(from: Int) = text.indexOf('\n', from).let { if (it < 0) text.length else it }
    while (i < text.length) {
        val ch = text[i]
        val end: Int
        when {
            slashes && text.startsWith("/*", i) -> {
                end = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
                out += CodeSpan(i, end, CodeInk.Comment)
            }
            slashes && text.startsWith("//", i) || dashes && text.startsWith("--", i) || hash && ch == '#' && (i == 0 || text[i - 1].isWhitespace()) -> {
                end = lineEnd(i)
                out += CodeSpan(i, end, CodeInk.Comment)
            }
            ch == '"' || ch == '\'' && name != "rust" || ch == '`' && (name == "js" || name == "go") -> {
                var j = i + 1
                // A quote that is never closed ends with its line: an apostrophe in a comment must not colour the rest.
                while (j < text.length && text[j] != ch && (ch == '`' || text[j] != '\n')) j += if (text[j] == '\\') 2 else 1
                end = minOf(text.length, if (j < text.length && text[j] == ch) j + 1 else j)
                out += CodeSpan(i, end, CodeInk.String)
            }
            ch.isDigit() -> {
                var j = i + 1
                while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '.' && j + 1 < text.length && text[j + 1].isDigit() || text[j] == '_')) j++
                end = j
                out += CodeSpan(i, end, CodeInk.Number)
            }
            ch.isLetter() || ch == '_' || ch == '$' -> {
                var j = i + 1
                while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                end = j
                if (text.substring(i, end) in words) out += CodeSpan(i, end, CodeInk.Keyword)
            }
            else -> end = i + 1
        }
        i = end
    }
    return out
}

private fun diffSpans(text: String): List<CodeSpan> {
    val out = ArrayList<CodeSpan>()
    var at = 0
    for (line in text.split('\n')) {
        val ink = when {
            line.startsWith("+++") || line.startsWith("---") || line.startsWith("***") || line.startsWith("@@") || line.startsWith("diff ") -> CodeInk.Comment
            line.startsWith("+") -> CodeInk.Added
            line.startsWith("-") -> CodeInk.Removed
            else -> null
        }
        if (ink != null && line.isNotEmpty()) out += CodeSpan(at, at + line.length, ink)
        at += line.length + 1
    }
    return out
}
