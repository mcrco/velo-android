package io.github.yhzion.velo.ui

import android.app.Application
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.yhzion.velo.AppController
import io.github.yhzion.velo.FakeKeySoundCore
import io.github.yhzion.velo.PaneNotificationLaunches
import io.github.yhzion.velo.core.LayoutNode
import io.github.yhzion.velo.core.SessionInfo
import io.github.yhzion.velo.core.TabInfo
import io.github.yhzion.velo.core.UiState
import io.github.yhzion.velo.core.WindowInfo
import io.github.yhzion.velo.fidelity.CorePackage
import io.github.yhzion.velo.fidelity.HostActivityRule
import io.github.yhzion.velo.fidelity.ShadowVeloCore
import io.github.yhzion.velo.fidelity.publish
import io.github.yhzion.velo.ui.theme.UiSize
import io.github.yhzion.velo.ui.theme.VeloTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Back on a phone goes from the panes, or a chat in them, to the list they are opened from, and only from there out of Velo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h894dp-420dpi",
    shadows = [ShadowVeloCore::class], instrumentedPackages = [CorePackage])
class PhoneBackTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)
    private var app: AppController? = null
    private var back: OnBackPressedDispatcher? = null

    @After fun destroy() { app?.destroy() }

    private fun workspace() {
        val app = AppController(ApplicationProvider.getApplicationContext(), FakeRailRules(), FakeRailTapJudges()::make, FakeRailShake(),
            FakeKeySoundCore(), FakeGlobalTabRules()).also { this.app = it }
        app.addRemote("velo", "https://velo.example.ts.net")
        val c = checkNotNull(app.active)
        c.publish(UiState(status = "connected", server = "velo",
            sessions = listOf(SessionInfo("session:one", "one", listOf(TabInfo("window:one", label = "one tab", program = "zsh")))),
            session = "session:one", windows = listOf(WindowInfo("window:one", layout = LayoutNode(block = "a"))), window = "window:one", focused = "a"))
        compose.setContent {
            val view: View = LocalView.current
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            CompositionLocalProvider(
                LocalKeyLayoutRules provides BoardKeyRules, LocalRemoteIconRules provides FakeRemoteIconRules.Plain,
                LocalReorderRules provides FakeReorderRules(), LocalRemoteTapRules provides FakeRemoteTapRules(tap = RemoteTap.Collapse),
                LocalSidebarFoldRules provides FakeSidebarFoldRules(),
            ) { VeloTheme(UiSize.Medium) {
                Workspace(app, c, remember { TerminalInputView(view.context) }, FoldInfo(), null, remember { PaneNotificationLaunches() },
                    settingsOpen = false, onSettings = {}, onTailscale = {})
            } }
        }
        settle()
    }

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun goBack() {
        compose.runOnIdle { back!!.onBackPressed() }
        settle()
    }

    @Test fun backGoesFromThePanesToTheListAndNotToAndFro() {
        workspace()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        goBack()
        compose.onNodeWithTag("sidebar").assertExists()
        // Back from the list leaves Velo: the list is what it opens at again.
        goBack()
        compose.onNodeWithTag("sidebar").assertExists()
        compose.onNodeWithTag("sidebar-toggle").performClick()
        settle()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w1088dp-h821dp-420dpi") fun backOpensNoListWhereItGoesBesideThePanes() {
        workspace()
        goBack()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        compose.onNodeWithTag("rail-sidebar").performClick()
        settle()
        goBack()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
    }
}
