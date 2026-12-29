package io.github.yhzion.velo.ui

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.fidelity.HostActivityRule
import io.github.yhzion.velo.ui.theme.VeloTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The light on the edge of the camera's hole while a chat is syncing: which cutouts are a hole, how each style moves, and what is drawn. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h894dp-420dpi")
class CameraRingTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)

    @After fun noOneAsks() { CameraRingAsks.count = 0 }

    /** What was asked from outside the composition is taken in, and the ring comes or goes. */
    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    @Test fun aPunchHoleIsAHoleAndANotchAPillOrNoCutoutIsNot() {
        // A Pixel's: a circle 66 px across in the middle of the status bar of a screen 1080 wide.
        assertEquals(CameraHole(540f, 66f, 33f), cameraHole(507f, 33f, 573f, 99f, 1080))
        // One in the corner, as the Pixel 5 has it, clear of both edges.
        assertEquals(CameraHole(84f, 83f, 44f), cameraHole(40f, 39f, 128f, 127f, 1080))
        // A path a pixel off round is still one hole.
        assertEquals(33.25f, cameraHole(507f, 33f, 574f, 99f, 1080)!!.radius, 0f)
        // A notch hangs from the top edge; a cutout in the corner's edge does too.
        assertNull(cameraHole(420f, 0f, 660f, 90f, 1080))
        assertNull(cameraHole(0f, 30f, 90f, 120f, 1080))
        assertNull(cameraHole(990f, 30f, 1080f, 120f, 1080))
        // Two cameras side by side, a wide island, and a phone with no cutout at all.
        assertNull(cameraHole(440f, 30f, 640f, 100f, 1080))
        assertNull(cameraHole(400f, 30f, 680f, 310f, 1080))
        assertNull(cameraHole(0f, 0f, 0f, 0f, 1080))
        assertNull(cameraHole(507f, 33f, 573f, 99f, 0))
    }

    @Test fun theLightThatGoesRoundIsDrawnOnTheHolesEdgeOnlyWhileAChatAsksForIt() {
        val hole = CameraHole(100f, 60f, 30f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            VeloTheme {
                Box(Modifier.testTag("screen").size(200.dp, 120.dp).background(Color.Blue)) { CameraRing(hole, motion = 0f, style = SyncStyle.Spin) }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("camera-ring").assertDoesNotExist()

        CameraRingAsks.count++
        settle()
        compose.onNodeWithTag("camera-ring").assertExists()
        val image = compose.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val blue = Color.Blue.toArgb()
        // The middle of the hole and the screen away from it are left as they are.
        assertEquals(blue, image.getPixel(100, 60))
        assertEquals(blue, image.getPixel(170, 60))
        assertEquals(blue, image.getPixel(10, 10))
        // Still, its head is at twelve o'clock, just outside the edge, and its tail runs back from there, anticlockwise.
        val line = image.density / 160f * 1.5f
        val out = (30f + line / 2).toInt()
        assertNotEquals("the head", blue, image.getPixel(100, 60 - out))
        assertNotEquals("the tail, at nine", blue, image.getPixel(100 - out, 60))
        // It starts under the edge: no gap shows where the screen's real hole is smaller than the one it reports.
        assertNotEquals("at the edge", blue, image.getPixel(100 - 30, 60))
        assertNotEquals("under the edge", blue, image.getPixel(100 - 24, 60))

        CameraRingAsks.count--
        settle()
        compose.onNodeWithTag("camera-ring").assertDoesNotExist()
    }

    @Test fun theWaveIsJellyAllRoundTheHolesEdgeWithADropOnOneSide() {
        val hole = CameraHole(100f, 60f, 30f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            VeloTheme {
                Box(Modifier.testTag("screen").size(200.dp, 120.dp).background(Color.Blue)) { CameraRing(hole, motion = 0f, style = SyncStyle.Wave) }
            }
        }
        CameraRingAsks.count++
        settle()
        val image = compose.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val blue = Color.Blue.toArgb()
        /** Whether anything is drawn [far] px from the hole's middle, [degrees] clockwise from twelve. */
        fun drawn(far: Float, degrees: Int): Boolean {
            val angle = degrees * PI / 180
            return image.getPixel((100 + far * sin(angle)).roundToInt(), (60 - far * cos(angle)).roundToInt()) != blue
        }
        val round = 0 until 360 step 5
        assertEquals(blue, image.getPixel(100, 60))
        // Drawn at the edge and under it the whole way round, so the wave is on the camera with no gap.
        assertTrue(round.all { drawn(31f, it) })
        assertTrue(round.all { drawn(24f, it) })
        // Above its level, 1 dp outside the edge, a drop stands on one side: still, towards twelve, and the rest is flat.
        val dp = image.density / 160f
        val level = 30f + dp
        assertTrue("the drop's top", drawn(level + 2.5f * dp, 0))
        val high = round.filter { drawn(level + 1.5f * dp, it) }
        assertTrue("$high", high.isNotEmpty() && high.all { it <= 50 || it >= 310 })
        assertTrue(round.filter { it in 95..265 }.none { drawn(level + 3f, it) })
        // Nothing is higher than 4.6 dp, about a third of such a hole's radius.
        assertTrue(round.none { drawn(level + 4.6f * dp + 2f, it) })
    }

    @Test fun aDropIsDrawnOnTheSideItLeansToClockwiseFromTwelve() {
        // The moment the outline is highest at three o'clock.
        val ms = (0 until SyncWaveLoopMs step 5).maxBy { syncWave(it.toFloat()).heightAt(90f) }.toFloat()
        compose.setContent {
            Canvas(Modifier.testTag("screen").size(200.dp, 120.dp).background(Color.Blue)) {
                drawSync(SyncStyle.Wave, Offset(100f, 60f), 30f, 15f, 1f, 7f, Color.White, ms, 1f)
            }
        }
        val image = compose.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val blue = Color.Blue.toArgb()
        // Three o'clock is to the right of the middle: the drop is there, and the ring opposite lies flat.
        assertNotEquals("the drop", blue, image.getPixel(100 + 34, 60))
        assertEquals("opposite it", blue, image.getPixel(100 - 34, 60))
        assertNotEquals("the flat ring", blue, image.getPixel(100 - 30, 60))
    }

    @Test fun aScreenWithNoHoleGetsNoRingAndTheChatKeepsItsOwn() {
        compose.mainClock.autoAdvance = false
        compose.setContent { VeloTheme { Box { Syncing(true, motion = 0f, Modifier); CameraRing() } } }
        compose.mainClock.advanceTimeBy(SyncingShownAfterMs + 500)
        compose.onNodeWithTag("chat-syncing").assertExists()
        // The test's screen has no cutout: the chat does not ask, and nothing is drawn over the screens.
        assertEquals(0, CameraRingAsks.count)
        compose.onNodeWithTag("camera-ring").assertDoesNotExist()
        compose.onNodeWithTag("chat-syncing-light", useUnmergedTree = true).assertExists()
    }

    @Test fun onAScreenWithAHoleTheChatDrawsNoLightOfItsOwnAndAsksForTheOneRoundTheCamera() {
        val hole = CameraHole(100f, 60f, 30f)
        compose.mainClock.autoAdvance = false
        compose.setContent { VeloTheme { Box { Syncing(true, motion = 0f, Modifier, hole); CameraRing(hole, motion = 0f) } } }
        compose.mainClock.advanceTimeBy(SyncingShownAfterMs + 500)
        settle()
        assertEquals(1, CameraRingAsks.count)
        compose.onNodeWithTag("camera-ring").assertExists()
        // A screen reader is still told, in the chat.
        compose.onNodeWithTag("chat-syncing").assertContentDescriptionEquals("Syncing newer messages")
        compose.onNodeWithTag("chat-syncing-light", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun theLightGoesRoundInBeatsQuickInTheMiddleOfEachAndNeverBack() {
        var last = syncHead(0f)
        for (ms in 1..3 * SyncBeatMs) {
            val at = syncHead(ms.toFloat())
            assertTrue("at $ms ms", at >= last)
            last = at
        }
        // A beat takes it once round and a third of the way further, so three bring it back to where it began.
        assertEquals(480f, syncHead(SyncBeatMs.toFloat()), 0.01f)
        assertEquals(0f, syncLight(3f * SyncBeatMs).head, 0.01f)
        // It is not at one speed: its quickest tenth of a beat takes it several times as far as its first.
        val tenth = SyncBeatMs / 10f
        val went = (0 until 10).map { syncHead((it + 1) * tenth) - syncHead(it * tenth) }
        assertTrue("$went", went.max() > 3 * went.first() && went.max() > 3 * went.last())
        assertTrue("quickest before the middle, a long settling after", went.indexOf(went.max()) in 2..4)
    }

    @Test fun theLightsTailIsLongWhileItIsQuickAndShortWhereItRests() {
        val beat = (0 until SyncBeatMs step 10).map { syncLight(it.toFloat()) }
        // Gathered where the beat starts (about a tenth of the ring), drawn out to well over half of it where the
        // light is quickest, and never the whole ring.
        assertTrue("${beat.first().tail}", beat.first().tail < 45f)
        assertTrue("${beat.maxOf { it.tail }}", beat.maxOf { it.tail } in 180f..300f)
        // The same from beat to beat.
        assertEquals(syncLight(250f).tail, syncLight(250f + SyncBeatMs).tail, 0.5f)
        // With animations off: the head at twelve and a long tail.
        assertEquals(SyncLight(0f, 270f), StillSyncLight)
    }

    /** How far apart two directions are, in degrees: 180 at most. */
    private fun apart(a: Float, b: Float) = abs(((b - a) % 360f + 540f) % 360f - 180f)

    @Test fun theWaveIsTheJellyThatWasChosen() {
        // Heights of the trial it was picked from ("Steady Jelly, larger"), at six places round the ring and eleven
        // moments of its loop, in parts of its tallest drop's height.
        val places = listOf(0f, 20f, 95f, 175f, 255f, 320f)
        val chosen = listOf(
            0f to listOf(0.2563f, 0.2217f, 0.0004f, 0.3899f, -0.0159f, 0.1573f),
            300f to listOf(0.6124f, 0.753f, 0.0136f, 0.1552f, 0.0584f, 0.0356f),
            529f to listOf(0.6754f, 0.8129f, 0.1813f, 0.0159f, 0.218f, 0.1541f),
            1_244f to listOf(0.5667f, 0.9291f, 0.0835f, 0.0356f, 0.0125f, 0.1109f),
            1_400f to listOf(0.5551f, 0.6924f, 0.5057f, 0.1911f, 0.2433f, 0.4784f),
            2_300f to listOf(0.0776f, 0.0499f, 0.3947f, 0.617f, 0.3069f, 0.2799f),
            4_000f to listOf(0.0886f, 0.043f, 0.029f, 0.1233f, 0.6776f, 0.0981f),
            5_665f to listOf(0.1134f, 0.0909f, 0.825f, 0.158f, -0.0377f, 0.1047f),
            7_994f to listOf(0.2146f, 0.1015f, -0.0025f, 0.0699f, 0.0628f, 0.9913f),
            9_000f to listOf(0.0808f, 0.1727f, 0.1052f, 0.4579f, 0.3347f, -0.0305f),
            10_100f to listOf(0.2172f, 0.063f, 0.2809f, 0.4367f, 0.0171f, 0.4368f),
        )
        for ((ms, heights) in chosen) {
            val wave = syncWave(ms)
            for ((at, place) in places.withIndex()) assertEquals("at $ms ms, $place degrees round", heights[at], wave.heightAt(place), 0.004f)
        }
    }

    @Test fun aDropComesAtASteadyPaceEachOnAnotherSideAndTheRingIsNeverStill() {
        // From one drop's beginning to the next one's, the loop's last to its first again: 1.6 to 1.8 s.
        val begins = SyncDrops.map { it.begins } + SyncWaveLoopMs.toFloat()
        for ((a, b) in begins.zipWithNext()) assertTrue("$a then $b", b - a in 1_600f..1_800f)
        // Each leans well away from the one before it, and no two are of a size.
        val ways = SyncDrops.map { it.toward }
        for ((a, b) in (ways + ways.first()).zipWithNext()) assertTrue("$a then $b", apart(a, b) >= 75f)
        assertEquals(SyncDrops.size, SyncDrops.map { it.swell }.toSet().size)
        assertEquals(4, SyncDrops.count { it.pull > it.swell })
        // Something always stands out of the ring, nothing stands higher than the tallest drop, and where the ring
        // dips it dips by a hair.
        for (ms in 0 until SyncWaveLoopMs step 20) {
            val wave = syncWave(ms.toFloat())
            val heights = (0 until 360 step 2).map { wave.heightAt(it.toFloat()) }
            assertTrue("at $ms ms: ${heights.max()}", heights.max() in 0.3f..1.03f)
            assertTrue("at $ms ms: ${heights.min()}", heights.min() >= -0.11f)
        }
        // After its loop the wave is as it began, and the time it is drawn from holds whole loops of it and whole
        // returns of the light that goes round, three beats each.
        for (ms in listOf(0f, 444f, 7_001f, 10_190f)) {
            for (angle in 0 until 360 step 15) assertEquals(syncWave(ms).heightAt(angle.toFloat()), syncWave(ms + SyncWaveLoopMs).heightAt(angle.toFloat()), 0.01f)
        }
        assertEquals(0, SyncLoopMs % SyncWaveLoopMs)
        assertEquals(0, SyncLoopMs % (3 * SyncBeatMs))
    }

    @Test fun aDropWellsUpIsDrawnOutTallerAndTheRingBulgesAtItsSidesWhenItLetsGo() {
        // The loop's first drop, towards 20 degrees.
        fun high(ms: Float, angle: Float) = syncWave(ms).heightAt(angle)
        // It wells up quickly, to most of the tallest drop's height.
        assertTrue(high(400f, 20f) > 0.7f)
        val welled = high(533f, 20f)
        assertTrue("$welled", welled in 0.7f..0.88f)
        // Then it is drawn out taller, more slowly.
        val drawn = high(1_244f, 20f)
        assertTrue("$drawn after $welled", drawn > welled + 0.08f)
        // Let go, its top falls, and the ring stands out a quarter turn to each side of it, where it lay flat.
        assertTrue(high(1_400f, 20f) < drawn - 0.15f)
        for (side in listOf(110f, 290f)) {
            assertTrue("at $side", high(1_244f, side) < 0.15f)
            assertTrue("at $side", high(1_400f, side) > high(1_244f, side) + 0.25f)
            // The quiver swings back within a third of a second.
            assertTrue("at $side", high(1_700f, side) < 0.1f)
        }
    }

    @Test fun theWavesOutlineHasNoSharpCorner() {
        // Round a camera's hole 13 dp in radius: the outline lies 14 dp out where it is flat and 4.6 dp more at the
        // top of the tallest drop. Its tightest bend, at any moment, is no tighter than a circle 5.5 dp in radius.
        val step = PI / 180
        var tightest = Double.MAX_VALUE
        for (ms in 0 until SyncWaveLoopMs step 20) {
            val wave = syncWave(ms.toFloat())
            val out = DoubleArray(360) { 14.0 + 4.6 * wave.heightAt(it.toFloat()) }
            for (at in 0 until 360) {
                val here = out[at]
                val before = out[(at + 359) % 360]
                val after = out[(at + 1) % 360]
                val slope = (after - before) / (2 * step)
                val curve = (after - 2 * here + before) / (step * step)
                val bend = (here * here + 2 * slope * slope - here * curve) / Math.pow(here * here + slope * slope, 1.5)
                if (bend > 0) tightest = minOf(tightest, 1 / bend)
            }
        }
        assertTrue("$tightest dp", tightest >= 5.5)
    }

    @Test fun withAnimationsOffTheWaveIsOneDropTowardsTwelve() {
        val still = StillSyncWave
        assertTrue("${still.heightAt(0f)}", still.heightAt(0f) in 0.6f..0.75f)
        assertEquals(still.heightAt(30f), still.heightAt(330f), 0.001f)
        assertTrue(still.heightAt(30f) < still.heightAt(0f))
        assertTrue((70..290).all { still.heightAt(it.toFloat()) == 0f })
        assertEquals(still.heightAt(25f), still.heightAt(385f), 0.001f)
    }

    @Test fun aSavedStyleIsReadBackAndAMissingOrUnknownOneIsTheWave() {
        for (style in SyncStyle.entries) assertEquals(style, SyncStyle.parse(style.saved))
        assertEquals(SyncStyle.Wave, SyncStyle.parse(null))
        assertEquals(SyncStyle.Wave, SyncStyle.parse("ripple"))
    }
}
