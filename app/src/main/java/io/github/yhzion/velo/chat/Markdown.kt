package io.github.yhzion.velo.chat

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser

/** How a stretch of text is written. */
enum class MdStyle { Bold, Italic, Strike, Code, Link }

/** [style] from [start] to [end] of its text; [url] for a link. */
data class MdSpan(val start: Int, val end: Int, val style: MdStyle, val url: String = "")

data class MdText(val text: String, val spans: List<MdSpan> = emptyList())

enum class MdAlign { Start, Center, End }

/** A part of a Markdown text, with nothing of how it is drawn. */
sealed interface MdBlock {
    data class Paragraph(val text: MdText) : MdBlock
    data class Heading(val level: Int, val text: MdText) : MdBlock
    data class Code(val language: String, val text: String) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    /** [start]: the first number of a numbered list, null for a bulleted one. */
    data class Items(val start: Int?, val items: List<MdItem>) : MdBlock
    /** Every row has as many cells as [header]. */
    data class Table(val header: List<MdText>, val rows: List<List<MdText>>, val aligns: List<MdAlign>) : MdBlock
    data object Rule : MdBlock
}

/** [checked]: the box of a task list's item, null without one. */
data class MdItem(val blocks: List<MdBlock>, val checked: Boolean? = null)

private val parser: Parser = Parser.builder()
    .extensions(listOf(TablesExtension.create(), StrikethroughExtension.create(), AutolinkExtension.create())).build()

/** Reads [text]. Safe on any thread. HTML is not read: its tags stay as they were written. */
fun parseMarkdown(text: String): List<MdBlock> = blocks(parser.parse(text))

private fun children(node: Node): Sequence<Node> = generateSequence(node.firstChild) { it.next }

private fun blocks(node: Node): List<MdBlock> = children(node).mapNotNull(::block).toList()

private fun block(node: Node): MdBlock? = when (node) {
    is Paragraph -> MdBlock.Paragraph(inline(node))
    is Heading -> MdBlock.Heading(node.level, inline(node))
    is FencedCodeBlock -> MdBlock.Code(node.info.orEmpty().trim().substringBefore(' ').lowercase(), node.literal.orEmpty().trimEnd('\n'))
    is IndentedCodeBlock -> MdBlock.Code("", node.literal.orEmpty().trimEnd('\n'))
    is BlockQuote -> MdBlock.Quote(blocks(node))
    is BulletList -> MdBlock.Items(null, children(node).map(::item).toList())
    is OrderedList -> MdBlock.Items(node.markerStartNumber ?: 1, children(node).map(::item).toList())
    is TableBlock -> table(node)
    is ThematicBreak -> MdBlock.Rule
    is HtmlBlock -> MdBlock.Paragraph(MdText(node.literal.orEmpty().trim()))
    else -> null
}

private val TASK = Regex("""^\[([ xX])] """)

private fun item(node: Node): MdItem {
    val blocks = blocks(node)
    val first = blocks.firstOrNull() as? MdBlock.Paragraph ?: return MdItem(blocks)
    val box = TASK.find(first.text.text) ?: return MdItem(blocks)
    val n = box.value.length
    val rest = MdText(first.text.text.substring(n), first.text.spans.map { it.copy(start = maxOf(0, it.start - n), end = maxOf(0, it.end - n)) })
    return MdItem(listOf(MdBlock.Paragraph(rest)) + blocks.drop(1), checked = box.groupValues[1] != " ")
}

private fun table(node: TableBlock): MdBlock {
    fun rows(part: Node?) = part?.let { children(it).map { row -> children(row).filterIsInstance<TableCell>().toList() }.toList() }.orEmpty()
    val head = rows(children(node).firstOrNull { it is TableHead }).firstOrNull().orEmpty()
    val body = rows(children(node).firstOrNull { it is TableBody })
    return MdBlock.Table(
        header = head.map(::inline),
        rows = body.map { row -> List(head.size) { i -> row.getOrNull(i)?.let(::inline) ?: MdText("") } },
        aligns = head.map {
            when (it.alignment) {
                TableCell.Alignment.CENTER -> MdAlign.Center
                TableCell.Alignment.RIGHT -> MdAlign.End
                else -> MdAlign.Start
            }
        },
    )
}

private fun inline(node: Node): MdText {
    val text = StringBuilder()
    val spans = ArrayList<MdSpan>()
    fun walk(n: Node) {
        fun styled(style: MdStyle, url: String = "", body: () -> Unit) {
            val start = text.length
            body()
            if (text.length > start) spans += MdSpan(start, text.length, style, url)
        }
        fun inside() = children(n).forEach(::walk)
        when (n) {
            is Text -> text.append(n.literal)
            is Code -> styled(MdStyle.Code) { text.append(n.literal) }
            is StrongEmphasis -> styled(MdStyle.Bold, body = ::inside)
            is Emphasis -> styled(MdStyle.Italic, body = ::inside)
            is Strikethrough -> styled(MdStyle.Strike, body = ::inside)
            is Link -> styled(MdStyle.Link, n.destination.orEmpty(), ::inside)
            // Nothing is fetched for a picture: its words, as a link to it.
            is Image -> styled(MdStyle.Link, n.destination.orEmpty()) {
                inside()
                if (n.firstChild == null) text.append(n.destination.orEmpty())
            }
            // The agents break a line where they mean one, and their own screens keep it.
            is SoftLineBreak, is HardLineBreak -> text.append('\n')
            is HtmlInline -> text.append(n.literal)
            else -> inside()
        }
    }
    children(node).forEach(::walk)
    return MdText(text.toString(), spans)
}
