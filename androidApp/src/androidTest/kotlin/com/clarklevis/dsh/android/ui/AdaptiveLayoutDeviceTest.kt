package com.clarklevis.dsh.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class AdaptiveLayoutDeviceTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var previousLocale: Locale

    @Before fun useChineseLabels() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    }

    @After fun restoreLocale() { Locale.setDefault(previousLocale) }

    @Test
    fun contentIsCenteredAndCappedWhileBackgroundRemainsFullWidth() {
        var narrow by mutableStateOf(false)
        compose.setContent {
            DshTheme {
                Box(Modifier.fillMaxSize().testTag("full-window")) {
                    Box(
                        Modifier.then(if (narrow) Modifier.width(360.dp) else Modifier.fillMaxWidth())
                            .height(400.dp).testTag("viewport")
                    ) {
                        Box(Modifier.adaptiveContentWidth().height(100.dp).testTag("reading-column"))
                    }
                }
            }
        }
        fun check() {
            val viewport = bounds("viewport")
            val content = bounds("reading-column")
            assertEquals(minOf(viewport.width, px(1040f)), content.width, 2f)
            assertEquals(viewport.center.x, content.center.x, 2f)
        }
        check()
        compose.runOnIdle { narrow = true }
        check()
        assertEquals(px(360f).coerceAtMost(bounds("full-window").width), bounds("reading-column").width, 2f)
    }

    @Test
    fun workspaceReflowsWithoutLosingItsContentAsWindowShrinksAndExpands() {
        var narrow by mutableStateOf(false)
        var short by mutableStateOf(false)
        var initialUsesColumns = false
        compose.setContent {
            DshTheme {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val width = if (narrow) minOf(maxWidth, 360.dp) else maxWidth
                    val height = if (short) 400.dp else maxHeight
                    initialUsesColumns = AdaptiveLayout.workspaceUsesColumns(maxWidth.value, maxHeight.value)
                    Box(Modifier.size(width, height)) {
                        AdaptiveWorkspaceContent(
                            window = DpSize(width, height),
                            header = { Text("Header") },
                            actions = { Text("工作区与新建会话") },
                            recentSessions = { Text("最近会话与搜索") }
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        if (initialUsesColumns) {
            assertTrue(bounds("workspace-actions").right < bounds("workspace-recents").left)
        }
        compose.runOnIdle { narrow = true }
        compose.onNodeWithTag("workspace-single-column").assertIsDisplayed()
        assertTrue(bounds("workspace-actions").bottom < bounds("workspace-recents").top)
        compose.runOnIdle { narrow = false; short = true }
        compose.onNodeWithTag("workspace-single-column").assertIsDisplayed()
        compose.runOnIdle { short = false }
        compose.onNodeWithTag(if (initialUsesColumns) "workspace-columns" else "workspace-single-column")
            .assertIsDisplayed()
    }

    @Test
    fun splitAndMoreKeepTheirSizeWhenWorkspaceOpens() {
        val holder = AndroidSharedStateHolder().apply { selectSession("split") }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val toggle = "workspace-split-toggle"
        val more = "conversation-more-menu-toggle"
        compose.setContent { DshTheme { ConversationScreen(holder, onPickImage = {}, onBack = {}) } }
        try {
            compose.onNodeWithTag(more).assertIsDisplayed()
            fun capture(state: String) {
                val image = compose.onRoot().captureToImage().asAndroidBitmap()
                context.getExternalFilesDir(null)?.resolve("split-$state.png")?.outputStream()?.use {
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            capture("closed")
            val config = context.resources.configuration
            if (config.smallestScreenWidthDp < 600 || config.screenWidthDp < 768) {
                compose.onNodeWithTag(toggle).assertDoesNotExist()
                return
            }
            fun checkControls() {
                for (tag in listOf(toggle, more)) {
                    compose.onNodeWithTag(tag).assertIsDisplayed()
                    assertEquals(px(44f), bounds(tag).width, 1f)
                    assertEquals(px(44f), bounds(tag).height, 1f)
                }
                assertEquals(px(8f), bounds(more).left - bounds(toggle).right, 1f)
                assertEquals(bounds(more).center.y, bounds(toggle).center.y, 1f)
            }
            checkControls()
            compose.onNodeWithTag(toggle).performClick().assertIsSelected()
            compose.onNodeWithTag("workspace-split-divider").assertIsDisplayed()
            checkControls()
            capture("open")
            compose.onNodeWithTag(toggle).performClick()
            compose.onNodeWithTag("workspace-split-divider").assertDoesNotExist()
            checkControls()
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun conversationKeepsMatchingReadingAndComposerWidthsAcrossWindowChanges() {
        val holder = AndroidSharedStateHolder().apply {
            loadFixture()
            wirePayload = """{"kind":"question-resolved","rpcId":"android-question"}"""
            submitWirePayload()
        }
        var narrow by mutableStateOf(false)
        compose.setContent {
            DshTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.then(if (narrow) Modifier.width(360.dp) else Modifier.fillMaxWidth()).fillMaxSize()) {
                        ConversationScreen(holder, onPickImage = {}, onBack = {})
                    }
                }
            }
        }
        try {
            fun check() {
                val list = bounds("conversation-message-list")
                val composer = bounds("conversation-composer-column")
                assertEquals(list.center.x, composer.center.x, 2f)
                assertEquals(list.width, composer.width, 2f)
                assertTrue(list.width <= px(1040f) + 2f)
                compose.onNodeWithTag("conversation-tabs").assertDoesNotExist()
                compose.onNodeWithTag("conversation-page-title").assertIsDisplayed()
                compose.onNodeWithTag("composer-input").assertIsDisplayed()
            }
            check()
            compose.runOnIdle { narrow = true }
            check()
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun contextTitleStartsAtReplyEdgeBeforeAndAfterExpansion() {
        val holder = AndroidSharedStateHolder().apply {
            selectSession("context")
            wirePayload = """{"kind":"history","sessionId":"context","historyFormatVersion":3,"events":[
                {"type":"user/message","seq":1,"time":1,"data":{"source":{"kind":"tool"},"content":[{"type":"text","text":"工作区文件"}]}},
                {"type":"assistant/message","seq":2,"time":2,"data":{"turn":1,"step":1,"message":{"content":[
                    {"type":"text","text":"程序员去相亲。这段回复包含较长的文字，用来核对换行后正文与标题、分隔线是否对齐。"}
                ]}}}
            ],"hasMore":false}"""
            submitWirePayload()
        }
        try {
            val reply = holder.snapshot.conversation.last()
            compose.setContent { DshTheme { ConversationScreen(holder, onPickImage = {}, onBack = {}) } }
            val title = compose.onNodeWithText("上下文", useUnmergedTree = true)
            val detail = compose.onNodeWithText("工作区文件", substring = true)
            fun checkAlignment(expanded: Boolean) {
                compose.onNodeWithTag("conversation-message-list").performScrollToIndex(0)
                if (expanded) detail.assertIsDisplayed() else detail.assertDoesNotExist()
                val edge = bounds("conversation-entry:assistant:${reply.id}:markdown:0").left
                assertEquals(edge, title.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left, 1f)
            }
            checkAlignment(expanded = false)
            compose.onNodeWithText("上下文").performClick()
            checkAlignment(expanded = true)
            compose.onNodeWithText("上下文").performClick()
            checkAlignment(expanded = false)
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun assistantFileCardsShareTheBodyLeadingEdgeAcrossWindowChanges() {
        val holder = AndroidSharedStateHolder().apply {
            selectSession("files")
            wirePayload = """{"kind":"history","sessionId":"files","historyFormatVersion":3,"events":[
                {"type":"assistant/message","seq":1,"time":1,"data":{"turn":1,"step":1,"message":{"content":[{"type":"text","text":"Your daily brief is ready."}]}}},
                {"type":"deliverables/presented","seq":2,"time":2,"data":{"turn":1,"callId":"files","files":[
                    {"path":"brief.pdf"},
                    {"path":"daily-notes-with-a-long-filename.docx","description":"A longer description that can wrap on a narrow display."}
                ]}}
            ],"hasMore":false}"""
            submitWirePayload()
        }
        val reply = holder.snapshot.conversation.single { it.text == "Your daily brief is ready." }
        var narrow by mutableStateOf(false)
        compose.setContent {
            DshTheme {
                Box(Modifier.then(if (narrow) Modifier.width(300.dp) else Modifier.fillMaxWidth()).fillMaxSize()) {
                    ConversationScreen(holder, onPickImage = {}, onBack = {})
                }
            }
        }
        try {
            for (isNarrow in listOf(false, true)) {
                compose.runOnIdle { narrow = isNarrow }
                val body = bounds("conversation-entry:assistant:${reply.id}:markdown:0")
                val short = compose.onNodeWithText("brief.pdf").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val long = compose.onNodeWithText("daily-notes-with-a-long-filename.docx").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertEquals(body.left, short.left, 1f)
                assertEquals(body.left, long.left, 1f)
                assertTrue(short.width < long.width)
                val image = compose.onNodeWithTag("conversation-message-list").captureToImage().asAndroidBitmap()
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                context.getExternalFilesDir(null)?.resolve("assistant-file-alignment-$isNarrow.png")?.outputStream()?.use {
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun settingsPluginDetailsAndTrajectoryRespectSharedReadingWidth() {
        val holder = AndroidSharedStateHolder().apply { loadFixture() }
        var page by mutableStateOf(0)
        compose.setContent {
            DshTheme {
                when (page) {
                    0 -> SettingsScreen(holder, {}, {}, {}, {})
                    1 -> AgentPresetSelectionScreen(holder, {})
                    2 -> DefaultModelSelectionScreen(holder, {})
                    3 -> PluginsScreen(holder, {}, {}, {})
                    4 -> PluginBundleDetailScreen(holder, "missing", {})
                    5 -> OfficialPluginDetailScreen(holder, "missing", {})
                    6 -> TrajectoryPage(nodes = holder.trajectoryNodes, isActive = true)
                    else -> FontSizeSettingsScreen {}
                }
            }
        }
        try {
            val tags = listOf("settings-content", "settings-selection-content", "settings-selection-content",
                "plugin-content", "plugin-content", "plugin-content", "trajectory-page", "font-size-content")
            for ((index, tag) in tags.withIndex()) {
                compose.runOnIdle { page = index }
                compose.onNodeWithTag(tag).assertIsDisplayed()
                assertTrue("第 $index 页未限宽", bounds(tag).width <= px(1040f) + 2f)
            }
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun fontControlsRemainReachableInLowHeightSplitScreen() {
        compose.setContent {
            DshTheme {
                Box(Modifier.fillMaxWidth().height(360.dp)) { FontSizeSettingsScreen {} }
            }
        }
        compose.onNodeWithTag("font-size-value").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("font-size-reset").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun scheduledTaskSearchLeavesBackButtonUsableInNarrowFoldedWindow() {
        val holder = AndroidSharedStateHolder()
        var createClicks = 0
        compose.setContent {
            DshTheme {
                Box(Modifier.width(280.dp).fillMaxSize()) {
                    ScheduledTasksScreen(holder, {}, {}, onCreateTask = { createClicks++ })
                }
            }
        }
        try {
            val buttons = listOf("scheduled-tasks-search", "scheduled-tasks-more")
            for (id in buttons) compose.onNodeWithTag(id).assertIsDisplayed()
            assertTrue(bounds(buttons[0]).right < bounds(buttons[1]).left)
            compose.onNodeWithTag("scheduled-tasks-create").assertDoesNotExist()
            compose.onNodeWithTag("scheduled-tasks-more").performClick()
            compose.onNodeWithText("删除已结束的定时任务").assertExists()
            compose.onNodeWithText("添加定时任务").assertExists()
            assertTrue(compose.onNodeWithText("添加定时任务").fetchSemanticsNode().boundsInRoot.top <
                compose.onNodeWithText("删除已结束的定时任务").fetchSemanticsNode().boundsInRoot.top)
            compose.onNodeWithTag("scheduled-tasks-create").performClick()
            compose.runOnIdle { assertEquals(1, createClicks) }
            compose.onNodeWithTag("scheduled-tasks-filter").assertDoesNotExist()
            compose.onNodeWithTag("scheduled-tasks-status-tabs").assertIsDisplayed()
            for (title in listOf("已开启", "已暂停", "已结束", "全部")) {
                compose.onNodeWithText(title).assertIsDisplayed()
            }
            for (status in listOf("active", "paused", "ended", "all")) {
                compose.onNodeWithTag("scheduled-status-$status").performClick().assertIsSelected()
            }
            compose.onNodeWithContentDescription("搜索定时任务").performClick()
            compose.onNodeWithContentDescription("关闭搜索").assertIsDisplayed()
            assertTrue(bounds("scheduled-search-controls").top >= bounds("scheduled-back").bottom)
            compose.onNodeWithTag("scheduled-back").assertIsDisplayed()
            compose.onNodeWithTag("scheduled-tasks-status-tabs").assertIsDisplayed()
        } finally { compose.runOnIdle { holder.close() } }
    }

    @Test
    fun directorySheetFitsTabletAndPhoneWithoutStretchingAcrossWindow() {
        val holder = AndroidSharedStateHolder()
        compose.setContent {
            DshTheme { AdaptiveWindowHost { WorkspaceDirectoryBrowserSheet(holder, {}) } }
        }
        try {
            compose.onNodeWithTag("directory-browser-sheet").assertIsDisplayed()
            assertTrue(bounds("directory-browser-sheet").width <= px(720f) + 2f)
        } finally { compose.runOnIdle { holder.close() } }
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
    private fun px(dp: Float): Float = dp * compose.density.density
}
