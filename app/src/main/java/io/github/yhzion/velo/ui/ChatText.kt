package io.github.yhzion.velo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.yhzion.velo.chat.CodeInk
import io.github.yhzion.velo.chat.MdAlign
import io.github.yhzion.velo.chat.MdBlock
import io.github.yhzion.velo.chat.MdStyle
import io.github.yhzion.velo.chat.MdText
import io.github.yhzion.velo.chat.codeSpans
import io.github.yhzion.velo.ui.theme.RowIconButton
import io.github.yhzion.velo.ui.theme.VeloTheme
import io.github.yhzion.velo.ui.theme.rounded

/** The inks of code, on the ground every code block has: the raised card of the [dark] appearance or of the light one. */
@Immutable
private class CodeColors(
    val keyword: Color, val string: Color, val number: Color, val comment: Color, val added: Color, val removed: Color,
) {
    fun of(ink: CodeInk): Color = when (ink) {
        CodeInk.Keyword -> keyword
        CodeInk.String -> string
        CodeInk.Number -> number
        CodeInk.Comment -> comment
        CodeInk.Added -> added
        CodeInk.Removed -> removed
    }

    companion object {
        val dark = CodeColors(Color(0xFFC49CF5), Color(0xFF9CD39B), Color(0xFFF0B27A), Color(0xFF7D828C), Color(0xFF8FD694), Color(0xFFF59A94))
        // On white: each 4.5 or more, as the dark inks are on their card.
        val light = CodeColors(Color(0xFF8250DF), Color(0xFF116329), Color(0xFF953800), Color(0xFF6E7781), Color(0xFF116329), Color(0xFFA40E26))
    }
}

/** The style of a reply's running text: the app's body with the line height of text that is read, not of a control's label. */
@Composable
internal fun chatBody(): TextStyle = VeloTheme.type.body.let { it.copy(lineHeight = it.fontSize * 1.5f, lineHeightStyle = EvenLines) }

/** Each line's room half above and half under its letters, the first and the last line's too: one line then stands in the middle of its box. */
private val EvenLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

@Composable
internal fun chatMono(): TextStyle = VeloTheme.type.caption.let { it.copy(fontFamily = FontFamily.Monospace, lineHeight = it.fontSize * 1.4f, lineHeightStyle = null) }

/** The blocks of a Markdown text, one under the other. [onLink] gets a link's target and whether its text shows it. */
@Composable
internal fun MarkdownText(blocks: List<MdBlock>, onLink: (String, Boolean) -> Unit, modifier: Modifier = Modifier, style: TextStyle = chatBody()) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(VeloTheme.space.s12)) {
        for (b in blocks) Block(b, onLink, style)
    }
}

@Composable
private fun Block(b: MdBlock, onLink: (String, Boolean) -> Unit, style: TextStyle) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    when (b) {
        is MdBlock.Paragraph -> Inline(b.text, style, onLink)
        is MdBlock.Heading -> {
            val heading = when (b.level) {
                1 -> VeloTheme.type.overlayTitle
                2 -> VeloTheme.type.title
                else -> VeloTheme.type.bodyStrong
            }
            Inline(b.text, style.copy(fontSize = heading.fontSize, fontWeight = FontWeight.SemiBold, lineHeight = heading.fontSize * 1.35f), onLink,
                Modifier.padding(top = if (b.level <= 2) space.s8 else space.s4).semantics { heading() })
        }
        is MdBlock.Code -> CodeBlock(b.text, b.language)
        is MdBlock.Quote -> {
            val bar = c.divider
            MarkdownText(b.blocks, onLink, Modifier.drawBehind {
                drawRoundRect(bar, size = Size(3.dp.toPx(), size.height), cornerRadius = CornerRadius(2.dp.toPx()))
            }.padding(start = space.s16), style.copy(color = c.secondary))
        }
        is MdBlock.Items -> Column(verticalArrangement = Arrangement.spacedBy(space.s8)) {
            for ((i, item) in b.items.withIndex()) Row {
                val mark = Modifier.widthIn(min = VeloTheme.medium(22.dp))
                when (item.checked) {
                    null -> Text(b.start?.let { "${it + i}." } ?: "•", mark, color = c.secondary, style = style)
                    else -> Icon(if (item.checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, if (item.checked) "Done" else "Not done",
                        Modifier.padding(top = 3.dp, end = space.s8).size(VeloTheme.medium(18.dp)), tint = if (item.checked) c.accent else c.secondary)
                }
                MarkdownText(item.blocks, onLink, Modifier.weight(1f), style)
            }
        }
        is MdBlock.Table -> Table(b, onLink, style)
        MdBlock.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = space.s4).height(VeloTheme.sizes.edge).background(c.divider))
    }
}

@Composable
private fun Inline(text: MdText, style: TextStyle, onLink: (String, Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = VeloTheme.surface
    val drawn = remember(text, c, onLink) { annotated(text, code = c.glass, link = c.accent, onLink) }
    Text(drawn, modifier, color = if (style.color == Color.Unspecified) c.text else style.color, style = style)
}

private fun annotated(text: MdText, code: Color, link: Color, onLink: (String, Boolean) -> Unit): AnnotatedString = buildAnnotatedString {
    append(text.text)
    for (s in text.spans) when (s.style) {
        MdStyle.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), s.start, s.end)
        MdStyle.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
        MdStyle.Strike -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s.start, s.end)
        MdStyle.Code -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em, background = code), s.start, s.end)
        MdStyle.Link -> {
            val shown = text.text.substring(s.start, s.end).let { it == s.url || "https://$it" == s.url || "http://$it" == s.url || "mailto:$it" == s.url }
            addLink(LinkAnnotation.Clickable(s.url, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline))) { onLink(s.url, shown) }, s.start, s.end)
        }
    }
}

/** Code in a box of its own: it scrolls sideways and is never wrapped, as its line breaks mean something. */
@Composable
internal fun CodeBlock(text: String, language: String, modifier: Modifier = Modifier, label: String = language) {
    val c = VeloTheme.surface
    val sizes = VeloTheme.sizes
    val space = VeloTheme.space
    val context = LocalContext.current
    val inks = if (VeloTheme.colors.dark) CodeColors.dark else CodeColors.light
    val drawn = remember(text, language, inks) {
        buildAnnotatedString {
            append(text)
            for (s in codeSpans(text, language)) addStyle(SpanStyle(color = inks.of(s.ink)), s.start, s.end)
        }
    }
    val shape = rounded(VeloTheme.radii.group)
    Column(modifier.fillMaxWidth().clip(shape).background(VeloTheme.colors.raised).border(sizes.edge, c.divider, shape)) {
        DisableSelection {
            Row(Modifier.fillMaxWidth().padding(start = space.s12), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = c.secondary, style = VeloTheme.type.caption, maxLines = 1)
                RowIconButton(Icons.Default.ContentCopy, "Copy code", { copyToClipboard(context, text) })
            }
        }
        Text(drawn, Modifier.horizontalScroll(rememberScrollState()).padding(start = space.s12, end = space.s12, bottom = space.s12),
            color = c.text, style = chatMono(), softWrap = false)
    }
}

/** The widest a table's column is: longer text goes on under it. */
private val ColumnMost = 260.dp

/** The narrowest a column gets so that its table needs no scrolling; a table of more columns than fit so keeps its widths and scrolls. */
private val ColumnLeast = 88.dp

/**
 * The widths of a table's columns that wish for [wanted] in [room]: as wished where they fit. Else the widest give way
 * down to one common width, so that the narrow ones keep their words whole; null when that would be less than [least].
 */
internal fun fittedColumns(wanted: List<Int>, room: Int, least: Int): List<Int>? {
    if (wanted.sum() <= room) return wanted
    var left = room
    var wide = wanted.size
    // From the narrowest up: each takes its wish while that is no more than an equal part of what is left.
    for (w in wanted.sorted()) {
        if (w > left / wide) break
        left -= w
        wide--
    }
    val most = left / wide
    if (most < least) return null
    return wanted.map { minOf(it, most) }
}

@Composable
private fun Table(t: MdBlock.Table, onLink: (String, Boolean) -> Unit, style: TextStyle) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    val edge = VeloTheme.sizes.edge
    val shape = rounded(VeloTheme.radii.group)
    val columns = t.header.size
    if (columns == 0) return
    val cell = style.copy(fontSize = VeloTheme.type.value.fontSize, lineHeight = VeloTheme.type.value.fontSize * 1.4f)
    BoxWithConstraints {
        val room = constraints.maxWidth
        Box(Modifier.clip(shape).border(edge, c.divider, shape).horizontalScroll(rememberScrollState())) { Layout(content = {
            for ((r, row) in (listOf(t.header) + t.rows).withIndex()) for ((i, text) in row.withIndex()) {
                val align = when (t.aligns.getOrElse(i) { MdAlign.Start }) {
                    MdAlign.Start -> TextAlign.Start
                    MdAlign.Center -> TextAlign.Center
                    MdAlign.End -> TextAlign.End
                }
                Box(Modifier.then(if (r == 0) Modifier.background(c.selected) else Modifier.topLine(c.divider, edge)).padding(horizontal = space.s12, vertical = space.s8)) {
                    Inline(text, cell.copy(textAlign = align, fontWeight = if (r == 0) FontWeight.SemiBold else null), onLink, Modifier.fillMaxWidth())
                }
            }
        }) { cells, _ ->
            val rows = cells.chunked(columns)
            val whole = List(columns) { i -> rows.maxOf { it[i].maxIntrinsicWidth(Constraints.Infinity) } }
            val widths = fittedColumns(whole, room, ColumnLeast.roundToPx()) ?: whole.map { it.coerceAtMost(ColumnMost.roundToPx()) }
            val heights = rows.map { row -> row.withIndex().maxOf { (i, m) -> m.minIntrinsicHeight(widths[i]) } }
            val placed = rows.mapIndexed { r, row -> row.mapIndexed { i, m -> m.measure(Constraints.fixed(widths[i], heights[r])) } }
            layout(widths.sum(), heights.sum()) {
                var y = 0
                for ((r, row) in placed.withIndex()) {
                    var x = 0
                    for ((i, p) in row.withIndex()) {
                        p.placeRelative(x, y)
                        x += widths[i]
                    }
                    y += heights[r]
                }
            }
        } }
    }
}

private fun Modifier.topLine(color: Color, width: Dp): Modifier = drawBehind { drawLine(color, Offset(0f, 0f), Offset(size.width, 0f), width.toPx()) }
