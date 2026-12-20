package com.clarklevis.dsh.android

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.ui.ConversationScreen
import com.clarklevis.dsh.android.ui.DshTheme
import com.clarklevis.dsh.shared.gateway.GatewayConnectionState
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SessionTitleDeviceTest {
    @get:Rule val compose = createComposeRule()

    /** 仅在明确指定已配对的测试会话和临时标题时执行。供另一台设备同时观察推送。 */
    @Test
    fun renameWhileConversationRemainsOpen() {
        val args = InstrumentationRegistry.getArguments()
        val id = args.getString("titleSession").orEmpty()
        val expected = args.getString("temporaryTitle").orEmpty()
        assumeTrue(id.isNotBlank() && expected.isNotBlank())
        val hosts = ApplicationProvider.getApplicationContext<DshAndroidApplication>().hosts
        compose.waitUntil(30_000) { hosts.ready }
        val holder = hosts.activeGraph.stateHolder
        compose.waitUntil(60_000) {
            holder.gatewayState.connection == GatewayConnectionState.CONNECTED &&
                holder.snapshot.sessions.any { it.id == id }
        }
        val original = holder.snapshot.sessions.single { it.id == id }.title
        check(original.isNotBlank() && expected != original)
        compose.runOnUiThread { holder.selectSession(id) }
        compose.setContent {
            DshTheme { ConversationScreen(holder, onPickImage = {}, onBack = {}) }
        }
        fun verify(value: String) {
            compose.waitUntil(25_000) {
                holder.snapshot.selectedSessionId == id &&
                    compose.onAllNodes(hasTestTag("conversation-title-text") and hasText(value),
                        useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("conversation-title-text", useUnmergedTree = true).assertTextEquals(value)
        }
        verify(original)
        compose.waitUntil(25_000) { holder.snapshot.conversation.isNotEmpty() }
        try {
            compose.runOnUiThread { holder.renameSession(id, expected) }
            verify(expected)
            // 留出另一端断言标题变化、截图的时间。
            Thread.sleep(6_000)
        } finally {
            compose.runOnUiThread { holder.renameSession(id, original) }
            verify(original)
        }
    }
}
