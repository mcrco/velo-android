package io.github.yhzion.velo.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test fun textAndItsStyles() {
        val p = parseMarkdown("Use **bold `code`** and [a link](https://x.y) or https://z.w now").single() as MdBlock.Paragraph
        assertEquals("Use bold code and a link or https://z.w now", p.text.text)
        fun of(style: MdStyle) = p.text.spans.filter { it.style == style }.map { p.text.text.substring(it.start, it.end) to it.url }
        assertEquals(listOf("bold code" to ""), of(MdStyle.Bold))
        assertEquals(listOf("code" to ""), of(MdStyle.Code))
        assertEquals(listOf("a link" to "https://x.y", "https://z.w" to "https://z.w"), of(MdStyle.Link))
    }

    @Test fun aLineBreakStays() = assertEquals("one\ntwo", (parseMarkdown("one\ntwo").single() as MdBlock.Paragraph).text.text)

    @Test fun aTable() {
        val t = parseMarkdown("| A | B |\n|---|--:|\n| 1 | 2 |\n| 3 |").single() as MdBlock.Table
        assertEquals(listOf("A", "B"), t.header.map { it.text })
        assertEquals(listOf(listOf("1", "2"), listOf("3", "")), t.rows.map { r -> r.map { it.text } })
        assertEquals(listOf(MdAlign.Start, MdAlign.End), t.aligns)
    }

    @Test fun listsCodeAndTasks() {
        val b = parseMarkdown("3. one\n   ```Kotlin x\n   val a = 1\n   ```\n4. two\n\n- [x] done\n- [ ] open\n\n---")
        val n = b[0] as MdBlock.Items
        assertEquals(3, n.start)
        assertEquals(MdBlock.Code("kotlin", "val a = 1"), n.items[0].blocks[1])
        val tasks = b[1] as MdBlock.Items
        assertEquals(listOf(true, false), tasks.items.map { it.checked })
        assertEquals("done", (tasks.items[0].blocks.single() as MdBlock.Paragraph).text.text)
        assertEquals(MdBlock.Rule, b[2])
    }

    @Test fun htmlIsTextAndNoPictureIsFetched() {
        assertEquals("<b>x</b>", (parseMarkdown("a <b>x</b>").single() as MdBlock.Paragraph).text.text.substring(2))
        val picture = (parseMarkdown("![alt](http://a/b.png)").single() as MdBlock.Paragraph).text
        assertEquals("alt", picture.text)
        assertTrue(picture.spans.single().style == MdStyle.Link)
    }
}
