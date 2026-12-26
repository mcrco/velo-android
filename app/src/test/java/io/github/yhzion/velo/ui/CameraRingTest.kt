package io.github.yhzion.velo.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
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

/** The light round the camera's hole while a chat is syncing: which cutouts are a hole, how the light moves, and what is drawn. */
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

    @Test fun theRingIsDrawnRoundTheHoleOnlyWhileAChatAsksForIt() {
        val hole = CameraHole(100f, 60f, 30f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            VeloTheme {
                Box(Modifier.testTag("screen").size(200.dp, 120.dp).background(Color.Blue)) { CameraRing(hole, motion = 0f) }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("camera-ring").assertDoesNotExist()

        CameraRingAsks.count++
        settle()
        compose.onNodeWithTag("camera-ring").assertExists()
        val image = compose.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val blue = Color.Blue.toArgb()
        // The hole itself and the screen away from it are left as they are; the ring is just outside the hole.
        assertEquals(blue, image.getPixel(100, 60))
        assertEquals(blue, image.getPixel(100, 60 - 24))
        assertEquals(blue, image.getPixel(170, 60))
        assertEquals(blue, image.getPixel(10, 10))
        // Still, its light's head is at twelve o'clock and its tail runs back from there, anticlockwise.
        val line = image.density / 160f * 2
        val out = (30f + line + line / 2).toInt()
        assertNotEquals("the head", blue, image.getPixel(100, 60 - out))
        assertNotEquals("the tail, at nine", blue, image.getPixel(100 - out, 60))

        CameraRingAsks.count--
        settle()
        compose.onNodeWithTag("camera-ring").assertDoesNotExist()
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

    @Test fun theLightsTailIsLongWhileItIsQuickAndItsWaveLeavesOnceABeat() {
        val beat = (0 until SyncBeatMs step 10).map { syncLight(it.toFloat()) }
        // Gathered where the beat starts (about a tenth of the ring), drawn out to well over half of it where the
        // light is quickest, and never the whole ring.
        assertTrue("${beat.first().tail}", beat.first().tail < 45f)
        assertTrue("${beat.maxOf { it.tail }}", beat.maxOf { it.tail } in 180f..300f)
        // The wave is away from the ring for part of each beat only, and starts from the ring once.
        assertTrue(beat.any { it.wave == 1f })
        assertEquals(1, beat.zipWithNext().count { (was, now) -> now.wave < was.wave })
        assertTrue(beat.all { it.wave in 0f..1f })
        // The same from beat to beat.
        assertEquals(syncLight(250f).tail, syncLight(250f + SyncBeatMs).tail, 0.5f)
        assertEquals(syncLight(250f).wave, syncLight(250f + SyncBeatMs).wave, 0.001f)
        // With animations off: the head at twelve, a long tail, no wave.
        assertEquals(SyncLight(0f, 270f, 1f), StillSyncLight)
    }
}
