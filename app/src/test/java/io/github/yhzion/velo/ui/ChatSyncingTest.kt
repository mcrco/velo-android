package io.github.yhzion.velo.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import io.github.yhzion.velo.ui.theme.VeloTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import io.github.yhzion.velo.fidelity.HostActivityRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The chat's word that what it shows may not be the end of the conversation yet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ChatSyncingTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)
    private var syncing by mutableStateOf(false)

    @Test fun showsOnlyWhileAReadTakesAWhile() {
        compose.mainClock.autoAdvance = false
        compose.setContent { VeloTheme { Box { Syncing(syncing, motion = 1f, Modifier) } } }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("chat-syncing").assertDoesNotExist()

        // A quick read passes unseen.
        syncing = true
        compose.mainClock.advanceTimeBy(SyncingShownAfterMs / 2)
        syncing = false
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("chat-syncing").assertDoesNotExist()

        syncing = true
        compose.mainClock.advanceTimeBy(SyncingShownAfterMs + 500)
        // It says so in a word, which is drawn; a screen reader gets the one thing the cue says, not the word again.
        compose.onNodeWithTag("chat-syncing").assertIsDisplayed().assertContentDescriptionEquals("Syncing newer messages")
        compose.onNodeWithText("Syncing", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Syncing").assertDoesNotExist()

        syncing = false
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("chat-syncing").assertDoesNotExist()
    }
}
