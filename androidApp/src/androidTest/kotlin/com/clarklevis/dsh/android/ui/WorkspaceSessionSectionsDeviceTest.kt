package com.clarklevis.dsh.android.ui

import android.graphics.Bitmap
import android.content.ClipboardManager
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import java.util.Locale

class WorkspaceSessionSectionsDeviceTest {
    @get:Rule val locale = ChineseDeviceLocaleRule()
    @get:Rule val compose = createComposeRule()
    private var animatorScale: String? = null

    @Test
    fun sessionMenuCopiesFullIdAndShowsHostPins() {
        val holder = AndroidSharedStateHolder()
        val id = "session-menu-regression-full-identifier-1"
        try {
            holder.wirePayload = """{"kind":"sessions","items":[
                {"sessionId":"newer","updatedAt":1800000090,"running":false,"blank":false},
                {"sessionId":"$id","updatedAt":1800000000,"running":false,"blank":false}
            ]}"""
            holder.submitWirePayload()
            holder.wirePayload = """{"kind":"workspaces","items":[{"workspaceId":"w","path":"/repo",
                "title":"Workspace","sessionIds":["newer","$id"],"createdAt":"","updatedAt":""}]}"""
            holder.submitWirePayload()
            holder.selectWorkspace("w")
            compose.setContent {
                DshTheme { AdaptiveWindowHost { WorkspaceScreen(holder, {}, {}, {}, {}, {}, onConnectors = {}) } }
            }
            val row = compose.onNodeWithTag("workspace-session-$id")
            val newer = compose.onNodeWithTag("workspace-session-newer")
            compose.onNodeWithTag("workspace-session-list").performScrollToNode(hasTestTag("workspace-session-$id"))
            row.assertTextContains(id.take(16))
            row.performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width * 0.12f, center.y)) }
            compose.onNodeWithText("复制对话 ID").assertIsDisplayed()
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            File(context.getExternalFilesDir(null), "workspace-session-pin-menu.png").outputStream().use {
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            compose.onNodeWithText("复制对话 ID").performClick()
            compose.runOnIdle {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                assertEquals(id, clipboard?.primaryClip?.getItemAt(0)?.text?.toString())
            }
            row.performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width * 0.8f, center.y)) }
            compose.onNodeWithText("置顶").assertIsNotEnabled()
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.runOnIdle {
                holder.wirePayload = """{"kind":"session-pins","pinnedSessionIds":["$id"]}"""
                holder.submitWirePayload()
            }
            compose.waitUntil(5_000) {
                row.fetchSemanticsNode().boundsInRoot.top < newer.fetchSemanticsNode().boundsInRoot.top
            }
            row.performTouchInput { longClick(center) }
            compose.onNodeWithText("取消置顶").assertIsNotEnabled()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.runOnIdle {
                holder.wirePayload = """{"kind":"session-pins","pinnedSessionIds":[]}"""
                holder.submitWirePayload()
            }
            compose.waitUntil(5_000) {
                newer.fetchSemanticsNode().boundsInRoot.top < row.fetchSemanticsNode().boundsInRoot.top
            }
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun tabletFirstSessionStartsDirectlyBelowSearch() {
        val holder = AndroidSharedStateHolder()
        var opened: String? = null
        try {
            holder.wirePayload = """{"kind":"sessions","items":[{"sessionId":"gap","updatedAt":1800000000,
                "running":false,"blank":false,"projections":{"values":{"title":"创建中文待办事项应用"}}}]}"""
            holder.submitWirePayload()
            holder.wirePayload = """{"kind":"workspaces","items":[{"workspaceId":"w1","path":"/repo",
                "title":"file-changes-demo","sessionIds":["gap"],"createdAt":"","updatedAt":""}]}"""
            holder.submitWirePayload()
            holder.selectWorkspace("w1")
            compose.setContent { DshTheme {
                AdaptiveWindowHost { WorkspaceScreen(holder, { opened = it }, {}, {}, {}, {}, onConnectors = {}) }
            } }
            compose.waitForIdle()
            val viewport = compose.onNodeWithTag("workspace-screen").fetchSemanticsNode().boundsInRoot
            org.junit.Assume.assumeTrue(AdaptiveLayout.workspaceUsesColumns(
                viewport.width / compose.density.density, viewport.height / compose.density.density, compose.density.fontScale))
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("workspace-session-gap").fetchSemanticsNodes().isNotEmpty() }
            val search = compose.onNodeWithTag("workspace-session-search").fetchSemanticsNode().boundsInRoot
            val session = compose.onNodeWithTag("workspace-session-gap").fetchSemanticsNode().boundsInRoot
            val left = compose.onNodeWithTag("workspace-actions").fetchSemanticsNode().boundsInRoot
            org.junit.Assert.assertTrue("首条会话应紧跟搜索框", session.top - search.bottom in 0f..(24 * compose.density.density))
            org.junit.Assert.assertTrue("首条会话不能被左栏高度推后", session.top < left.bottom)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            File(instrumentation.targetContext.getExternalFilesDir(null), "workspace-tablet-no-gap.png").outputStream().use {
                instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            compose.onNodeWithTag("workspace-session-gap").performClick()
            compose.runOnIdle { assertEquals("gap", opened) }
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun allWorkspacesCanCreateWithoutWorkspaceReminderInChinese() {
        verifyAllWorkspaceCreation(Locale.SIMPLIFIED_CHINESE)
    }

    @Test
    fun allWorkspacesCanCreateWithoutWorkspaceReminderInEnglish() {
        verifyAllWorkspaceCreation(Locale.ENGLISH)
    }

    private fun verifyAllWorkspaceCreation(locale: Locale) {
        Locale.setDefault(locale)
        val holder = AndroidSharedStateHolder()
        var creations = 0
        try {
            holder.wirePayload = """{"kind":"workspaces","items":[
                {"workspaceId":"w1","path":"/repo","title":"Project","sessionIds":[],"createdAt":"","updatedAt":""}
            ]}"""
            holder.submitWirePayload()
            holder.selectWorkspace(AndroidSharedStateHolder.ALL_WORKSPACES_ID)
            compose.setContent {
                DshTheme {
                    AdaptiveWindowHost { WorkspaceScreen(holder, {}, { creations++ }, {}, {}, {}, onConnectors = {}) }
                }
            }
            compose.onNodeWithTag("workspace-new-session").performScrollTo().performClick()
            compose.onNodeWithTag("workspace-required-alert").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(1, creations)
                holder.selectWorkspace("w1")
            }
            compose.onNodeWithTag("workspace-new-session").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(2, creations) }
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Before
    fun pauseBackgroundAnimation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        animatorScale = Settings.Global.getString(context.contentResolver, "animator_duration_scale")
        shell("settings put global animator_duration_scale 0")
    }

    @After
    fun restoreBackgroundAnimation() {
        shell(animatorScale?.let { "settings put global animator_duration_scale $it" }
            ?: "settings delete global animator_duration_scale")
    }

    @Test
    fun recentSessionsCanExpandOpenTheFourteenthSessionAndCollapse() {
        val holder = AndroidSharedStateHolder()
        var opened: String? = null
        try {
            val rows = (0..<14).joinToString(",") { id ->
                """{"sessionId":"s$id","updatedAt":${1_800_000_000 - id},"running":false,"blank":false,
                    "projections":{"values":{"title":"任务 $id"}}}"""
            }
            holder.wirePayload = """{"kind":"sessions","items":[$rows]}"""
            holder.submitWirePayload()
            val ids = (0..<14).joinToString(",") { "\"s$it\"" }
            holder.wirePayload = """{"kind":"workspaces","items":[
                {"workspaceId":"w1","path":"/repo","title":"移动端工程","sessionIds":[$ids],"createdAt":"","updatedAt":""}
            ]}"""
            holder.submitWirePayload()
            holder.selectWorkspace("w1")
            compose.setContent {
                DshTheme {
                    AdaptiveWindowHost { WorkspaceScreen(holder, { opened = it }, {}, {}, {}, {}, onConnectors = {}) }
                }
            }
            val list = compose.onNodeWithTag("workspace-session-list")
            val toggle = compose.onNodeWithTag("workspace-section-toggle-recent-w1")
            list.performScrollToNode(hasTestTag("workspace-section-toggle-recent-w1"))
            toggle.assertTextContains("展开其余 2 个会话")
            compose.onNodeWithTag("workspace-session-s12").assertDoesNotExist()
            toggle.performClick()
            list.performScrollToNode(hasTestTag("workspace-session-s13"))
            compose.onNodeWithTag("workspace-session-s13").assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals("s13", opened) }
            list.performScrollToNode(hasTestTag("workspace-section-toggle-recent-w1"))
            toggle.assertTextContains("收起").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("workspace-section-toggle-recent-w1") and hasText("展开其余 2 个会话"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("workspace-session-s13").assertDoesNotExist()
        } finally {
            compose.runOnIdle { holder.close() }
        }
    }

    @Test
    fun sectionsExpandIndependentlyAndSingleWorkspaceStillShowsMoreThanFiveRows() {
        val holder = AndroidSharedStateHolder()
        try {
            val rows = (0..<13).joinToString(",") { id ->
                """{"sessionId":"s$id","updatedAt":${1_800_000_000 - id},"running":false,"blank":false,
                    "projections":{"values":{"title":"任务 $id"}}}"""
            }
            holder.wirePayload = """{"kind":"sessions","items":[$rows]}"""
            holder.submitWirePayload()
            holder.wirePayload = """{"kind":"workspaces","items":[
                {"workspaceId":"w1","path":"/secret-one","title":"移动端工程","sessionIds":["s0","s1","s2","s3","s4","s5"],"createdAt":"","updatedAt":""},
                {"workspaceId":"w2","path":"/secret-two","title":"网关服务","sessionIds":["s6","s7","s8","s9","s10","s11","s12"],"createdAt":"","updatedAt":""}
            ]}"""
            holder.submitWirePayload()
            holder.selectWorkspace(AndroidSharedStateHolder.ALL_WORKSPACES_ID)
            compose.setContent {
                DshTheme {
                    AdaptiveWindowHost {
                        WorkspaceScreen(holder, {}, {}, {}, {}, {}, onConnectors = {})
                    }
                }
            }
            val list = compose.onNodeWithTag("workspace-session-list")
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("workspace-section-w1").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("workspace-section-w1").assertTextContains("移动端工程")
            list.performScrollToNode(hasTestTag("workspace-section-toggle-w1"))
            compose.onNodeWithTag("workspace-session-s5").assertDoesNotExist()
            compose.onNodeWithTag("workspace-section-toggle-w1").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("workspace-section-toggle-w1") and hasText("收起")).fetchSemanticsNodes().isNotEmpty()
            }
            list.performScrollToNode(hasTestTag("workspace-session-s5"))
            compose.onNodeWithTag("workspace-session-s5").assertIsDisplayed()
            assertFalse(compose.onNodeWithTag("workspace-session-s5").fetchSemanticsNode()
                .config[SemanticsProperties.Text].any { it.text.contains("移动端工程") })
            list.performScrollToNode(hasTestTag("workspace-section-toggle-w2"))
            compose.onNodeWithTag("workspace-section-toggle-w2").assertTextContains("展开其余 2 个会话")

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            File(instrumentation.targetContext.getExternalFilesDir(null), "workspace-sessions-collapsed.png").outputStream().use {
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            screenshot.recycle()

            list.performScrollToNode(hasTestTag("workspace-section-toggle-w1"))
            compose.onNodeWithTag("workspace-section-toggle-w1").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("workspace-section-toggle-w1") and hasText("展开其余 1 个会话"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("workspace-session-s5").assertDoesNotExist()
            compose.runOnIdle { holder.selectWorkspace("w1") }
            list.performScrollToIndex(0)
            list.performScrollToNode(hasTestTag("workspace-session-s5"))
            compose.onNodeWithTag("workspace-session-s5").assertIsDisplayed().assertTextContains("s5")
            compose.onNodeWithTag("workspace-section-toggle-w1").assertDoesNotExist()
        } finally {
            compose.runOnIdle { holder.close() }
        }
    }

    private fun shell(command: String) {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
    }
}
