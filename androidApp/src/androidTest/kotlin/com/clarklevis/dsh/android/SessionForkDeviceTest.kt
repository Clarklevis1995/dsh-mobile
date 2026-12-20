package com.clarklevis.dsh.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.clarklevis.dsh.android.ui.ConversationScreen
import com.clarklevis.dsh.android.ui.DshTheme
import com.clarklevis.dsh.shared.projection.ConversationItemKind
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.gateway.GatewayConnectionState
import com.clarklevis.dsh.shared.gateway.SessionFork
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SessionForkDeviceTest {
    @get:Rule val compose = createComposeRule()

    /** 仅显式指定测试源和创建开关时，才在配对的网关上创建一条真实分支。 */
    @Test
    fun branchFromPairedSession() {
        val args = InstrumentationRegistry.getArguments()
        val source = args.getString("forkSource").orEmpty()
        assumeTrue(source.isNotBlank())
        val hosts = ApplicationProvider.getApplicationContext<DshAndroidApplication>().hosts
        compose.waitUntil(30_000) { hosts.ready }
        check(hosts.activeProfile != null)
        val holder = hosts.activeGraph.stateHolder
        compose.waitUntil(60_000) {
            holder.gatewayState.connection == GatewayConnectionState.CONNECTED &&
                holder.snapshot.sessions.any { it.id == source }
        }
        compose.runOnUiThread { holder.selectSession(source) }
        compose.setContent {
            DshTheme { ConversationScreen(holder, onPickImage = {}, onBack = {}) }
        }
        val buttons = compose.onAllNodesWithContentDescription(appText("在新对话中分支"))
        compose.waitUntil(45_000) {
            holder.snapshot.selectedSessionId == source && buttons.fetchSemanticsNodes().isNotEmpty()
        }
        val button = buttons.onLast()
        button.assertIsDisplayed()
        if (args.getString("inherited") == "true") {
            compose.onNodeWithTag("inherited-history-boundary").assertIsDisplayed()
        }
        if (args.getString("createFork") != "true") return
        val before = holder.snapshot.sessions
        val title = SessionFork.nextTitle(before.first { it.id == source }.title, before.map { it.title })
        val reply = holder.snapshot.conversation.last { it.kind == ConversationItemKind.ASSISTANT }.text
        button.performClick()
        compose.waitUntil(45_000) {
            check(holder.platformError == null) { "分支失败：${holder.platformError}" }
            val id = holder.snapshot.selectedSessionId
            id != null && before.none { it.id == id } &&
                holder.snapshot.sessions.any { it.id == id && it.title == title } &&
                holder.snapshot.conversation.any { it.text == reply } && buttons.fetchSemanticsNodes().isNotEmpty()
        }
        check(holder.snapshot.sessions.any { it.id == source })
        compose.onNodeWithTag("inherited-history-boundary").assertIsDisplayed()
        buttons.onLast().assertIsDisplayed()
    }
}
