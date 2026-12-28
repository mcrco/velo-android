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
import kotlin.math.floor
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

    @Test fun theWaveIsWaterAllRoundTheHolesEdgeWithOneLowCrest() {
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
        // Water at the edge and under it the whole way round, so the wave is on the camera with no gap.
        assertTrue(round.all { drawn(31f, it) })
        assertTrue(round.all { drawn(24f, it) })
        // Above its level, 1 dp outside the edge, it has one crest: still, that stands at twelve, and the rest is flat.
        val dp = image.density / 160f
        val level = 30f + dp
        assertTrue("the crest's top", drawn(level + 2.5f * dp, 0))
        val high = round.filter { drawn(level + 1.5f * dp, it) }
        assertTrue("$high", high.isNotEmpty() && high.all { it <= 40 || it >= 320 })
        // It is no higher than 3.5 dp, a quarter of such a hole's radius: it hugs the hole and does not stick out of it.
        assertTrue(round.none { drawn(level + 3.5f * dp + 2f, it) })
    }

    @Test fun theWavesCrestIsDrawnWhereItIsClockwiseFromTwelve() {
        // A moment at which the crest's top is at three o'clock.
        val ms = (0 until SyncWaveLoopMs).first { abs(syncCrestAt(it.toFloat()) % 360f - 90f) < 1f }.toFloat()
        compose.setContent {
            Canvas(Modifier.testTag("screen").size(200.dp, 120.dp).background(Color.Blue)) {
                drawSync(SyncStyle.Wave, Offset(100f, 60f), 30f, 15f, 1f, 7f, Color.White, ms, 1f)
            }
        }
        val image = compose.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val blue = Color.Blue.toArgb()
        // Three o'clock is to the right of the middle: the crest is there, and the water opposite lies flat.
        assertNotEquals("the crest", blue, image.getPixel(100 + 34, 60))
        assertEquals("opposite it", blue, image.getPixel(100 - 34, 60))
        assertEquals("at twelve", blue, image.getPixel(100, 60 - 34))
        assertEquals("at six", blue, image.getPixel(100, 60 + 34))
        assertNotEquals("the flat water", blue, image.getPixel(100 - 30, 60))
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

    @Test fun theWaveIsOneCrestAndTheRestOfTheRingLiesFlat() {
        for (ms in 0 until SyncWaveLoopMs step 37) {
            val crest = syncCrest(ms.toFloat())
            val heights = (0 until 360).map { crest.heightAt(it.toFloat()) }
            assertTrue(heights.all { it in 0f..1f })
            // One hill: the water starts to rise in one place only, and at least a third of the ring is flat.
            val rises = (0 until 360).count { heights[it] == 0f && heights[(it + 1) % 360] > 0f }
            assertEquals("at $ms ms", 1, rises)
            assertTrue("flat at $ms ms: ${heights.count { it == 0f }}", heights.count { it == 0f } >= 180)
            // It always stands well above the flat water.
            assertTrue("height at $ms ms: ${heights.max()}", heights.max() in 0.7f..1f)
            // It closes round the ring, and after a loop it is as it was.
            assertEquals(crest.heightAt(25f), crest.heightAt(385f), 0.001f)
            assertEquals(crest.heightAt(25f), syncCrest(ms.toFloat() + SyncWaveLoopMs).heightAt(25f), 0.01f)
        }
    }

    @Test fun theCrestSwingsRoundLingeringAtTheTopQuickAtTheBottomAndNoTwoLapsAlike() {
        fun at(ms: Int) = syncCrestAt(ms.toFloat())
        /** How many degrees a place is from one that is [of] degrees past twelve. */
        fun Float.away(of: Float) = abs(((this - of) % 360f + 540f) % 360f - 180f)
        // In a loop it goes round a whole number of times, clockwise.
        assertEquals(360f * SyncWaveLaps, at(SyncWaveLoopMs) - at(0), 0.01f)
        // Not at one speed: in degrees a second, over each twentieth of a second.
        val speeds = (0 until SyncWaveLoopMs step 50).associateWith { (at(it + 50) - at(it)) * 20f }
        val even = 360f * SyncWaveLaps / (SyncWaveLoopMs / 1000f)
        assertTrue("quickest ${speeds.values.max()}", speeds.values.max() > 1.8f * even)
        assertTrue("slowest ${speeds.values.min()}", speeds.values.min() < 0.1f * even)
        // Like a swing that goes over the top: wherever it is slow it is near twelve, and it is quickest near six.
        val slow = speeds.filterValues { it < 60f }.keys
        assertTrue(slow.isNotEmpty() && slow.all { at(it + 25).away(0f) < 45f })
        assertTrue(at(speeds.maxBy { it.value }.key + 25).away(180f) < 45f)
        // Where it lingers it may rock back, a little: it never comes back by more than a few degrees.
        var furthest = at(0)
        for (ms in 1..2 * SyncWaveLoopMs) {
            assertTrue("at $ms ms", at(ms) > furthest - 5f)
            furthest = maxOf(furthest, at(ms))
        }
        // No two laps alike: the longest takes twice as long as the shortest.
        val passes = (1..2 * SyncWaveLoopMs).filter { floor(at(it - 1) / 360f) < floor(at(it) / 360f) }
        val laps = passes.zipWithNext { a, b -> b - a }.take(SyncWaveLaps)
        assertEquals(SyncWaveLaps, laps.size)
        assertTrue("$laps", laps.max() > 2 * laps.min())
        assertTrue("$laps", laps.toSet().size == SyncWaveLaps)
    }

    @Test fun theCrestIsLowAndDrawnOutWhileItIsQuickAndAHillWhereItLingers() {
        fun speed(ms: Int) = syncCrestAt(ms + 5f) - syncCrestAt(ms - 5f)
        val moments = 0 until SyncWaveLoopMs step 10
        val quick = syncCrest(moments.maxBy(::speed).toFloat())
        val slow = syncCrest(moments.minBy(::speed).toFloat())
        // Quick: its back trails far behind its top, its face keeps its width, and it is lower.
        assertTrue("$quick", quick.behind > 2.5f * quick.ahead && quick.height in 0.7f..0.8f)
        // Lingering: as wide behind as ahead, and as high as it gets.
        assertEquals(slow.ahead, slow.behind, 2f)
        assertTrue("$slow", slow.height > 0.97f)
        // It never reaches half round the ring.
        assertTrue(moments.all { syncCrest(it.toFloat()).run { ahead + behind } < 180f })
        // With animations off: gathered at twelve.
        assertEquals(0f, StillSyncCrest.at, 0f)
        assertEquals(StillSyncCrest.ahead, StillSyncCrest.behind, 0f)
        assertEquals(1f, StillSyncCrest.height, 0f)
    }

    @Test fun aSavedStyleIsReadBackAndAMissingOrUnknownOneIsTheWave() {
        for (style in SyncStyle.entries) assertEquals(style, SyncStyle.parse(style.saved))
        assertEquals(SyncStyle.Wave, SyncStyle.parse(null))
        assertEquals(SyncStyle.Wave, SyncStyle.parse("ripple"))
    }
}
