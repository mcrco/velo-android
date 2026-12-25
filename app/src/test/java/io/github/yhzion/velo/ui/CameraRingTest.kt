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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The ring round the camera's hole while a chat is syncing: which cutouts are a hole, and what is drawn round one. */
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
    }
}
