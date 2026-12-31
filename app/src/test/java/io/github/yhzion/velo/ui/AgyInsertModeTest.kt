package io.github.yhzion.velo.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import io.github.yhzion.velo.HostConnection
import io.github.yhzion.velo.chat.ChatAgent
import io.github.yhzion.velo.core.BlockInfo
import io.github.yhzion.velo.core.LayoutNode
import io.github.yhzion.velo.core.UiState
import io.github.yhzion.velo.core.WindowInfo
import io.github.yhzion.velo.fidelity.CorePackage
import io.github.yhzion.velo.fidelity.ShadowVeloCore
import io.github.yhzion.velo.fidelity.fakeConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The chat of agy with vim keys (`"editorMode": "vim"`, agy 1.5.22). In insert mode Return begins a new line in agy's
 * box and Escape only leaves the mode, so a message sent from the chat stayed in the box and Stop stopped nothing. The
 * chat leaves the mode first, and presses the next key once agy's screen names the mode no more.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [ShadowVeloCore::class], instrumentedPackages = [CorePackage])
class AgyInsertModeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var conn: HostConnection

    /** agy's screen in the fake core, changed by its keys as agy changes it. */
    private class Agy(var insert: Boolean, var working: Boolean = false) {
        var box = ""
        val sent = ArrayList<String>()
        var interrupted = false
        /** Deaf to Escape: the mode stays. */
        var stuck = false

        fun draw() {
            val rule = "─".repeat(44)
            val under = listOfNotNull("-- INSERT --".takeIf { insert }, if (working) "esc to cancel" else "? for shortcuts".takeIf { box.isEmpty() }).joinToString(" ")
            ShadowVeloCore.paneText[BLOCK] = (listOf("  an earlier reply", "", rule) + "> $box".lines().mapIndexed { i, l -> if (i == 0) l else "  $l" } + rule + under).joinToString("\n")
        }

        fun key(code: Int) {
            // What the core was last handed for the box is in it by the time a key follows.
            ShadowVeloCore.composerSends.lastOrNull()?.let { if (box.isEmpty() && sent.isEmpty()) box = it.text }
            when (code) {
                KeyEvent.KEYCODE_ESCAPE -> if (stuck) Unit else if (insert) insert = false else if (working) { working = false; interrupted = true }
                KeyEvent.KEYCODE_ENTER -> if (insert) box += "\n" else { sent += box; box = "" }
            }
            draw()
        }
    }

    private fun agy(insert: Boolean, working: Boolean = false) = Agy(insert, working).also { a ->
        a.draw()
        ShadowVeloCore.onKey = { block, code, action -> if (block == BLOCK && action == KeyEvent.ACTION_DOWN) a.key(code) }
    }

    @Before fun connect() {
        ShadowVeloCore.composerSends.clear()
        ShadowVeloCore.keys.clear()
        ShadowVeloCore.composerEpoch = 1L
        val state = UiState(status = "connected", server = "studio-mac", session = SESSION, window = "agents", focused = BLOCK,
            windows = listOf(WindowInfo("agents", layout = LayoutNode(block = BLOCK))), blocks = mapOf(BLOCK to BlockInfo(icon = "antigravity")))
        conn = fakeConnection(context, state)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After fun close() {
        conn.destroy()
        ShadowVeloCore.onKey = { _, _, _ -> }
        ShadowVeloCore.composerEpoch = 0L
        ShadowVeloCore.paneText.clear()
        ShadowVeloCore.keys.clear()
        ShadowVeloCore.composerSends.clear()
    }

    /** Runs [work] on the main thread to its end, through its waits and the send's own thread. */
    private fun run(work: suspend () -> Unit) {
        val job = CoroutineScope(Dispatchers.Main.immediate).launch { work() }
        val looper = shadowOf(Looper.getMainLooper())
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!job.isCompleted && System.nanoTime() < end) {
            looper.idleFor(Duration.ofMillis(20))
            Thread.sleep(1)
        }
        assertTrue("the work came to its end", job.isCompleted)
    }

    private fun pressed() = ShadowVeloCore.keys.filter { it.third == KeyEvent.ACTION_DOWN }.map { it.second }

    @Test fun aMessageSentFromTheChatLeavesInsertModeBeforeReturn() {
        val agy = agy(insert = true)
        val chat = ChatPane(conn, SESSION, BLOCK, ChatAgent.Agy)
        chat.draft.text = "say hi"
        run { chat.send(true) }
        // The words go without Return after them: in insert mode that would be a new line in the box.
        val send = ShadowVeloCore.composerSends.single()
        assertEquals("say hi", send.text)
        assertFalse(send.submit)
        assertEquals(listOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_ENTER), pressed())
        assertEquals(listOf("say hi"), agy.sent)
        assertEquals("", agy.box)
        assertNull(chat.problem)
        assertEquals(listOf("say hi"), chat.sent.map { it.text })
        assertEquals("", chat.draft.text)
    }

    @Test fun inNormalModeTheMessageGoesWithReturnInOneRequestAsBefore() {
        agy(insert = false)
        val chat = ChatPane(conn, SESSION, BLOCK, ChatAgent.Agy)
        chat.draft.text = "say hi"
        run { chat.send(true) }
        assertTrue(ShadowVeloCore.composerSends.single().submit)
        assertEquals(emptyList<Int>(), pressed())
        assertNull(chat.problem)
    }

    /** Claude Code names its vim modes in the same words, and its Return sends in each: nothing changes for it. */
    @Test fun anotherAgentsInsertModeChangesNothing() {
        agy(insert = true)
        val chat = ChatPane(conn, SESSION, BLOCK, ChatAgent.Claude)
        chat.draft.text = "say hi"
        run { chat.send(true) }
        assertTrue(ShadowVeloCore.composerSends.single().submit)
        assertEquals(emptyList<Int>(), pressed())
    }

    @Test fun agyThatStaysInInsertModeGetsNoReturnAndTheChatSaysSo() {
        val agy = agy(insert = true).apply { stuck = true }
        val chat = ChatPane(conn, SESSION, BLOCK, ChatAgent.Agy)
        chat.draft.text = "say hi"
        run { chat.send(true) }
        assertEquals(listOf(KeyEvent.KEYCODE_ESCAPE), pressed())
        assertEquals(emptyList<String>(), agy.sent)
        assertEquals("Antigravity did not leave insert mode. The message waits in the terminal.", chat.problem)
        assertEquals(emptyList<String>(), chat.sent.map { it.text })
    }

    @Test fun stopInInsertModeLeavesTheModeAndThenInterrupts() {
        val agy = agy(insert = true, working = true)
        val chat = ChatPane(conn, SESSION, BLOCK, ChatAgent.Agy)
        run { chat.interrupt() }
        assertEquals(listOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_ESCAPE), pressed())
        assertTrue(agy.interrupted)
    }

    @Test fun stopInNormalModeIsOneEscapeAsBefore() {
        val agy = agy(insert = false, working = true)
        val chat = ChatPane(conn, SESSION, BLOCK, ChatAgent.Agy)
        run { chat.interrupt() }
        assertEquals(listOf(KeyEvent.KEYCODE_ESCAPE), pressed())
        assertTrue(agy.interrupted)
    }

    private companion object {
        const val SESSION = "session:dev"
        const val BLOCK = "block:agy"
    }
}
