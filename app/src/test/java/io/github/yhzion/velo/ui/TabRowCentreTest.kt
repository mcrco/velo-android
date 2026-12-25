package io.github.yhzion.velo.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.fidelity.HostActivityRule
import io.github.yhzion.velo.ui.theme.TabListRow
import io.github.yhzion.velo.ui.theme.TabTile
import io.github.yhzion.velo.ui.theme.TileBrand
import io.github.yhzion.velo.ui.theme.VeloTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A tab's tile in its row: what it draws stands in the middle of the row's height, beside the two lines of text. Its box
 * keeps room for three layers above the face, so a tile of one pane stood low in the shown tab's pill.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h894dp-420dpi")
class TabRowCentreTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)

    private fun bounds(tag: String): DpRect = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()
    private fun middle(top: DpRect, bottom: DpRect = top) = (top.top.value + bottom.bottom.value) / 2

    @Test fun theFaceOfAOnePaneTileAndAStackOfSeveralStandInTheMiddleOfTheirRows() {
        compose.setContent {
            VeloTheme {
                Column(Modifier.width(360.dp)) {
                    TabListRow("one", {}, subtitle = "Idle · ~/src", selected = true, id = "one",
                        tile = { TabTile(TileBrand.Claude, tag = "tab-tile-one", contentDescription = null, centred = true) })
                    TabListRow("two", {}, subtitle = "Idle · ~/src", id = "two",
                        tile = { TabTile(TileBrand.Claude, panes = 2, tag = "tab-tile-two", contentDescription = null, centred = true) })
                    TabListRow("four", {}, subtitle = "Idle · ~/src", id = "four",
                        tile = { TabTile(TileBrand.Claude, panes = 4, tag = "tab-tile-four", contentDescription = null, centred = true) })
                }
            }
        }
        compose.waitForIdle()
        assertEquals(middle(bounds("tab-row-one")), middle(bounds("tab-tile-one-face")), 0.5f)
        assertEquals(middle(bounds("tab-row-two")), middle(bounds("tab-tile-two-layer-2"), bounds("tab-tile-two-face")), 0.5f)
        assertEquals(middle(bounds("tab-row-four")), middle(bounds("tab-tile-four-layer-4"), bounds("tab-tile-four-face")), 0.5f)
        // The lift moves the tile only: the title starts where it did, after the tile's whole box.
        assertEquals(bounds("tab-title-one").left, bounds("tab-title-four").left)
        // And nothing is drawn outside the row.
        for (id in listOf("one", "two", "four")) assert(bounds("tab-tile-$id-face").bottom <= bounds("tab-row-$id").bottom)
        assert(bounds("tab-tile-four-layer-4").top >= bounds("tab-row-four").top)
    }
}
