package io.github.yhzion.velo.ui.theme

import androidx.compose.ui.geometry.Offset
import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app's mark is one picture wherever it shows: the launcher icon and the tile in About are drawings in XML, and
 * the splash and the start screen draw [markArm]. These hold the drawings to the code, and the mark to its measures.
 */
class MarkTest {
    private val eps = 0.002f

    /** Where the icon's canvas stands the mark: the middle of its foot. */
    private val iconFoot = Offset(54f, 54f + MarkShape.Height / 2)

    /** The numbers of each path of a drawable, in the order they are written. */
    private fun paths(name: String): List<List<Float>> =
        Regex("""android:pathData="([^"]+)"""").findAll(File("src/main/res/drawable/$name.xml").readText())
            .map { path -> Regex("""-?\d+(\.\d+)?""").findAll(path.groupValues[1]).map { it.value.toFloat() }.toList() }
            .toList()

    /** An arm as a path writes it: each corner's start, its two control points and its end. */
    private fun List<MarkCorner>.numbers(): List<Float> = flatMap { c -> listOf(c.start, c.c1, c.c2, c.end).flatMap { listOf(it.x, it.y) } }

    private fun assertSame(expected: List<Float>, drawn: List<Float>) {
        assertEquals(expected.size, drawn.size)
        for ((want, got) in expected.zip(drawn)) assertEquals(want, got, eps)
    }

    @Test fun theLauncherIconDrawsTheMark() {
        val (shade, cursor) = paths("ic_launcher_foreground")
        assertSame(markArm(iconFoot, 1f, -1f).numbers(), shade)
        assertSame(markArm(iconFoot, 1f, 1f).numbers(), cursor)
    }

    @Test fun theTileInAboutDrawsTheMark() {
        // After its two paths of ground; the arms are in the icon's own units, moved as a group.
        val (shade, cursor) = paths("ic_about_mark").drop(2)
        assertSame(markArm(iconFoot, 1f, -1f).numbers(), shade)
        assertSame(markArm(iconFoot, 1f, 1f).numbers(), cursor)
    }

    @Test fun themedIconsTakeTheSameDrawing() {
        // Android tints the foreground's alpha: the cursor whole, the shade faint. No second drawing to keep in step.
        for (name in listOf("ic_launcher", "ic_launcher_round")) {
            val icon = File("src/main/res/mipmap-anydpi-v26/$name.xml").readText()
            assertTrue(icon.contains("""<monochrome android:drawable="@drawable/ic_launcher_foreground" />"""))
        }
        assertEquals(1f, MarkOnDark.cursorTop.alpha, 0f)
        assertEquals(1f, MarkOnDark.cursorFoot.alpha, 0f)
        assertTrue(MarkOnDark.shadeTop.alpha < 0.5f && MarkOnDark.shadeFoot.alpha < MarkOnDark.shadeTop.alpha)
    }

    @Test fun theIconKeepsTheMarkWellInsideWhatEveryMaskKeeps() {
        // An adaptive icon's masks keep a circle of 66 about the middle of the 108 canvas.
        val farthest = listOf(-1f, 1f).flatMap { markArm(iconFoot, 1f, it) }.flatMap { listOf(it.start, it.end) }
            .maxOf { hypot(it.x - 54f, it.y - 54f) }
        assertTrue("$farthest", farthest < 33f - 3f)
    }

    @Test fun uprightTheCursorIsABlockOnItsFoot() {
        val points = markArm(Offset(100f, 200f), 2f, 0f).flatMap { listOf(it.start, it.end) }
        assertEquals(100f - MarkShape.Arm, points.minOf { it.x }, eps)
        assertEquals(100f + MarkShape.Arm, points.maxOf { it.x }, eps)
        assertEquals(200f - 2 * MarkShape.Height, points.minOf { it.y }, eps)
        assertEquals(200f, points.maxOf { it.y }, eps)
    }

    @Test fun anArmKeepsItsHeightAndItsFootAsItLeans() {
        for (lean in listOf(-1f, -0.5f, 0f, 0.25f, 1f)) {
            val arm = markArm(Offset(0f, 0f), 1f, lean)
            val points = arm.flatMap { listOf(it.start, it.end) }
            assertEquals(-MarkShape.Height, points.minOf { it.y }, eps)
            assertEquals(0f, points.maxOf { it.y }, eps)
            // The foot is the side from the third corner to the fourth: on the ground, within the arm's width about the middle.
            for (end in listOf(arm[2].end, arm[3].start)) {
                assertEquals(0f, end.y, eps)
                assertTrue(end.x in -MarkShape.Arm / 2..MarkShape.Arm / 2)
            }
        }
    }

    @Test fun theShadeIsTheCursorMirroredAboutTheFoot() {
        val cursor = markArm(Offset(0f, 0f), 1f, 1f).flatMap { listOf(it.start, it.c1, it.c2, it.end) }
        val shade = markArm(Offset(0f, 0f), 1f, -1f).flatMap { listOf(it.start, it.c1, it.c2, it.end) }
        for (point in cursor) assertTrue("$point", shade.any { hypot(it.x + point.x, it.y - point.y) < eps })
    }

    @Test fun theOpenMarkIsAsWideAsItsMeasuresSay() {
        val points = listOf(-1f, 1f).flatMap { markArm(Offset(0f, 0f), 1f, it) }.flatMap { listOf(it.start, it.end) }
        // The rounded corners stop a little short of the box's own.
        assertTrue(points.maxOf { it.x } - points.minOf { it.x } <= MarkShape.Width)
        assertTrue(points.maxOf { it.x } - points.minOf { it.x } > MarkShape.Width - 2 * MarkShape.Corner)
        assertEquals(42.83f, MarkShape.Width, 0.01f)
    }

    @Test fun eachGroundHasItsColours() {
        // On a dark ground the cursor is the light; on a light one it is the colour, and nothing in it is near white.
        assertTrue(MarkOnDark.cursorTop.red > 0.95f && MarkOnDark.cursorTop.blue > 0.95f)
        assertTrue(MarkOnLight.cursorTop.red < 0.6f && MarkOnLight.cursorFoot.red < 0.6f)
        assertTrue(MarkOnLight.shadeTop.alpha < 0.5f && MarkOnLight.shadeFoot.alpha < MarkOnLight.shadeTop.alpha)
    }
}
