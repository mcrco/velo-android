package io.github.yhzion.velo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yhzion.velo.ui.theme.MenuDivider
import io.github.yhzion.velo.ui.theme.MenuItem
import io.github.yhzion.velo.ui.theme.RowIconButton
import io.github.yhzion.velo.ui.theme.VeloMenu
import io.github.yhzion.velo.ui.theme.VeloSurface
import io.github.yhzion.velo.ui.theme.VeloTheme
import io.github.yhzion.velo.ui.theme.rounded

/**
 * Whether a narrow window has the [WorkspaceBar] over the panes in place of the rail beside them. The app turns it on
 * (`MainActivity`); without it, as on the boards the tests draw, every window has the rail.
 */
internal val LocalPhoneBar = staticCompositionLocalOf { false }

/** A window less wide than this has no width to give away to a rail: an upright phone, a folded one, half a screen. */
internal const val PhoneBarBelowDp = 600

/** Whether a window [widthDp] wide has the bar, where bars are [offered]. A [tabletop] one is laid out around its hinge. */
internal fun hasPhoneBar(offered: Boolean, widthDp: Int, tabletop: Boolean): Boolean = offered && widthDp < PhoneBarBelowDp && !tabletop

private val BarHeight: Dp = 56.dp

/** What a chat's program is doing, in the words of the chat's header; null when there is nothing to say. */
internal fun chatStateWord(connected: Boolean, waiting: Boolean, working: Boolean, activity: String): String? = when {
    !connected -> "Not connected"
    waiting || activity == "blocked" -> "Waiting for you"
    working -> "Working"
    activity == "error" -> "Stopped with an error"
    else -> null
}

/**
 * What an upright phone has in place of the rail: one line over the panes, so that a conversation and a terminal have
 * the window's whole width. The sidebar's button; what is shown ([title], and [status] under it, in the warning colour
 * while it [waits] for the person), which a tap opens the connection of; the keyboard, for a terminal; the way between
 * an agent's chat and its terminal ([chat]: the chat is shown; null: no agent); and a menu with the rest of the rail.
 * While the overview is out the way back from it is the only button.
 */
@Composable
internal fun WorkspaceBar(
    title: String, status: String, waits: Boolean, mark: ConnectionMark, remote: String, failure: String?, onReconnect: () -> Unit,
    fix: String?, onCopyCommand: () -> Unit,
    overviewOpen: Boolean, keepScreenOn: Boolean, keyboard: Boolean, keyboardAvailable: Boolean, chat: Boolean?, siblings: List<ChatSibling>, menuEnabled: Boolean,
    onSidebar: () -> Unit, onOverview: () -> Unit, onKeepScreenOn: () -> Unit, onKeyboard: () -> Unit, onChat: (Boolean) -> Unit, onPane: (String) -> Unit, onMenu: () -> Unit,
    menu: @Composable () -> Unit,
) = VeloSurface(VeloTheme.colors.chrome) {
    val c = VeloTheme.surface
    val space = VeloTheme.space
    Column(Modifier.fillMaxWidth().background(c.surface).testTag("workspace-bar").semantics { isTraversalGroup = true }) {
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(horizontal = space.s4), verticalAlignment = Alignment.CenterVertically) {
            RowIconButton(Icons.Default.Menu, "Sidebar", onSidebar, Modifier.testTag("bar-sidebar"))
            var connection by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().clip(rounded(VeloTheme.radii.group)).clickable(onClickLabel = "Connection", role = Role.Button) { connection = true }
                    .heightIn(min = VeloTheme.sizes.control).padding(horizontal = space.s8), Arrangement.Center) {
                    Text(title, Modifier.semantics { heading() }, color = c.text, style = VeloTheme.type.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (status.isNotEmpty()) Text(status, color = if (waits) c.warning else c.secondary, style = VeloTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ConnectionPopover(connection, { connection = false }, mark, remote, failure, onReconnect, fix, onCopyCommand)
            }
            if (overviewOpen) return@Row RowIconButton(Icons.Default.Close, "Close the overview", onOverview, Modifier.testTag("bar-overview"))
            if (chat != true && keyboardAvailable) RowIconButton(if (keyboard) Icons.Default.KeyboardHide else Icons.Default.Keyboard, "Keyboard", onKeyboard, Modifier.testTag("bar-keyboard"))
            if (chat == true) RowIconButton(Icons.Default.Terminal, "Show the terminal", { onChat(false) }, Modifier.testTag("chat-terminal"))
            else if (chat == false) RowIconButton(Icons.Outlined.ChatBubbleOutline, "Show the chat", { onChat(true) }, Modifier.testTag("show-chat"))
            Box {
                var more by remember { mutableStateOf(false) }
                RowIconButton(Icons.Default.MoreVert, "More", { more = true }, Modifier.testTag("bar-more"))
                VeloMenu(more, { more = false }) {
                    for (s in siblings) MenuItem(s.label, { more = false; onPane(s.block) }, icon = Icons.Default.Terminal)
                    if (siblings.isNotEmpty()) MenuDivider()
                    MenuItem("All tabs", { more = false; onOverview() }, icon = Icons.Default.GridView)
                    if (menuEnabled) MenuItem("Pane options", { more = false; onMenu() }, icon = Icons.Default.Tune)
                    MenuItem(if (keepScreenOn) "Let the screen turn off" else "Keep the screen on", { more = false; onKeepScreenOn() },
                        icon = if (keepScreenOn) CupFull else CupEmpty)
                }
                menu()
            }
        }
        Box(Modifier.fillMaxWidth().height(VeloTheme.sizes.edge).background(c.divider))
    }
}
