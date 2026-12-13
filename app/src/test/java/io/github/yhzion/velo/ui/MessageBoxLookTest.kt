package io.github.yhzion.velo.ui

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.yhzion.velo.CoreEnv
import io.github.yhzion.velo.GlyphRasterizer
import io.github.yhzion.velo.HostConnection
import io.github.yhzion.velo.HostStore
import io.github.yhzion.velo.Settings
import io.github.yhzion.velo.chat.ChatAgent
import io.github.yhzion.velo.fidelity.CorePackage
import io.github.yhzion.velo.fidelity.HostActivityRule
import io.github.yhzion.velo.fidelity.ShadowVeloCore
import io.github.yhzion.velo.ui.theme.UiSize
import io.github.yhzion.velo.ui.theme.VeloTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.sqrt

/** The chat's message box as it is drawn: its two ends round and alike, with one even rim. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, shadows = [ShadowVeloCore::class], instrumentedPackages = [CorePackage], qualifiers = "w411dp-h914dp-420dpi")
class MessageBoxLookTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val conn = run {
        val prefs = context.getSharedPreferences("message-box", Context.MODE_PRIVATE)
        val env = CoreEnv(emptyArray(), 1f, context.resources.displayMetrics.density, GlyphRasterizer(context.assets), Settings(prefs), HostStore(prefs))
        HostConnection("https://velo.example.ts.net", env, initiallyParked = true, onConnectivityChanged = {})
    }
    private val chat = ChatPane(conn, "session", "block", ChatAgent.Claude)
    private var size by mutableStateOf(UiSize.Medium)

    @After fun close() = conn.destroy()

    private fun show() = compose.setContent {
        key(size) {
            VeloTheme(size) {
                Box(Modifier.width(411.dp).background(VeloTheme.surface.surface)) {
                    MessageBox(chat, working = false, focus = remember { FocusRequester() }, attach = {}, isCurrent = { true }, sendAnswer = { _, _, _ -> })
                }
            }
        }
    }

    private fun drawn(): PixelMap {
        compose.waitForIdle()
        return compose.onNodeWithTag("chat-box").captureToImage().toPixelMap()
    }

    private fun assertNear(what: String, a: Color, b: Color) {
        val apart = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue)) * 255
        assertTrue("$what: $a and $b", apart <= 3)
    }

    @Test fun theRimIsAsStrongRoundTheEndsAsAlongTheTop() {
        show()
        for (now in UiSize.entries) {
            size = now
            val box = drawn()
            val top = box[box.width / 2, 1]
            assertNear("$now left", top, box[1, box.height / 2])
            assertNear("$now right", top, box[box.width - 2, box.height / 2])
        }
    }

    @Test fun oneLineIsACapsuleAtEachSize() {
        show()
        for (now in UiSize.entries) {
            size = now
            val box = drawn()
            val outside = box[0, 0]
            // A half circle's edge at a height: r - sqrt(r² - (r - y)²) from the side.
            val r = box.height / 2f
            for (y in listOf(box.height / 8, box.height / 4, box.height / 2)) {
                val expected = r - sqrt(r * r - (r - y - 0.5f) * (r - y - 0.5f))
                val left = (0 until box.width).first { box[it, y] != outside }
                val right = (0 until box.width).first { box[box.width - 1 - it, y] != outside }
                assertTrue("$now at $y: $left for $expected", abs(left - expected) <= 1.5f)
                assertEquals("$now at $y", left, right)
            }
        }
    }

    @Test fun theSendDiscTakesTheAccentOnlyWithSomethingToSend() {
        show()
        val empty = drawn()
        val y = empty.height / 2
        // Beside the arrow, in the disc; and in the disc across from it, which opens the attachments.
        val inDisc = empty.width - (14 * compose.density.density).toInt()
        assertNear("the two discs", empty[empty.width - 1 - inDisc, y], empty[inDisc, y])
        chat.draft.text = "Hello"
        val ready = drawn()
        assertTrue("the disc shows", ready[inDisc, y] != empty[inDisc, y])
        chat.draft.text = "A longer message, which goes over a few lines of the box, as one written on a phone does when there is much to say."
        assertTrue(drawn().height > ready.height)
    }

    @Test fun theBoxFollowsTheScreensCorners() {
        // Round about one point: the gap is the difference of the two radii.
        assertEquals(84f, cornerMargin(screen = 157f, box = 73f, least = 32f))
        assertEquals(32f, cornerMargin(screen = 60f, box = 73f, least = 32f))
        assertEquals(32f, cornerMargin(screen = 0f, box = 73f, least = 32f))
        // Up with the keyboard it takes the width again.
        assertEquals(84f, marginAway(corner = 84f, normal = 32f, screen = 157f, away = 0f))
        assertEquals(32f, marginAway(corner = 84f, normal = 32f, screen = 157f, away = 800f))
        assertEquals(58f, marginAway(corner = 84f, normal = 32f, screen = 157f, away = 78.5f), 0.01f)
        assertEquals(21f, marginAway(corner = 32f, normal = 21f, screen = 0f, away = 800f))
    }
}
