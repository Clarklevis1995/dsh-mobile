package com.clarklevis.dsh.android.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import com.clarklevis.dsh.shared.facade.SharedVoiceInputStore
import com.clarklevis.dsh.shared.facade.VoiceInputInteraction
import android.util.Base64
import org.junit.Rule
import org.junit.Test

class ConversationKeyboardDeviceTest {
    @get:Rule val locale = ChineseDeviceLocaleRule()
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun varyingImeInsetsKeepCompactDraftActionAboveKeyboard() {
        val fixture = showConversation()
        val root = fixture.view.rootView
        val original = requireNotNull(ViewCompat.getRootWindowInsets(root))
        try {
            compose.runOnIdle { fixture.holder.messageDraft = "九宫格、候选栏和表情面板切换后保留草稿" }
            compose.waitForIdle()
            val density = root.resources.displayMetrics.density
            for (heightDp in listOf(240, 420, 560, 84, 0)) {
                val height = (heightDp * density).toInt()
                compose.runOnIdle {
                    ViewCompat.dispatchApplyWindowInsets(root, WindowInsetsCompat.Builder(original)
                        .setInsets(WindowInsetsCompat.Type.ime(), androidx.core.graphics.Insets.of(0, 0, 0, height))
                        .setVisible(WindowInsetsCompat.Type.ime(), height > 0).build())
                }
                compose.waitForIdle()
                val send = compose.onNodeWithTag("composer-action")
                send.assertIsDisplayed().assertContentDescriptionEquals("发送")
                val location = IntArray(2)
                compose.runOnIdle { fixture.view.getLocationOnScreen(location) }
                assertTrue("发送按钮必须避让完整输入法高度 $heightDp", send.fetchSemanticsNode().boundsInRoot.bottom + location[1] <= root.height - height + 2)
                compose.onNodeWithTag("composer-input").assertIsNotFocused()
                    .assertTextContains("九宫格、候选栏和表情面板切换后保留草稿")
            }
        } finally {
            compose.runOnIdle { ViewCompat.dispatchApplyWindowInsets(root, original) }
            fixture.holder.close()
        }
    }

    @Test
    fun contextRingStaysBesideTheActionAndOpensWithoutFocusing() {
        val voice = SharedVoiceInputStore().apply { connectionChanged(true, true) }
        val fixture = showConversation(voice, largeFont = true)
        try {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            fun capture(name: String) {
                compose.waitForIdle()
                Thread.sleep(200)
                instrumentation.targetContext.cacheDir.resolve("ring-$name.png").outputStream().use { stream ->
                    instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
            }
            compose.runOnIdle {
                fixture.holder.wirePayload = """{"kind":"context-usage","sessionId":"keyboard-session","asOfSeq":14,"contextPressure":{"pressureTokens":250000,"contextWindow":1000000},"tokenUsage":{"uncachedInputTokens":5900,"cacheReadTokens":26900,"outputTokens":217200}}"""
                fixture.holder.submitWirePayload()
            }
            val editor = compose.onNodeWithTag("composer-input")
            val ring = compose.onNodeWithTag("context-usage-ring")
            val action = compose.onNodeWithTag("composer-action")
            val popup = compose.onNodeWithTag("context-usage-popover")
            val originalId = ring.fetchSemanticsNode().id
            fun checkRing(compact: Boolean) {
                val bounds = ring.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val button = action.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                org.junit.Assert.assertEquals(originalId, ring.fetchSemanticsNode().id)
                org.junit.Assert.assertEquals(button.center.y, bounds.center.y, 1f)
                assertTrue(bounds.right < button.left)
                if (compact) assertTrue(editor.fetchSemanticsNode().boundsInRoot.right < bounds.left)
            }
            checkRing(true)
            capture("compact")
            ring.performTouchInput { click() }
            popup.assertIsDisplayed()
            compose.onNodeWithText("25%").assertIsDisplayed()
            capture("popup")
            androidx.test.espresso.Espresso.pressBack()
            popup.assertDoesNotExist()
            editor.assertIsNotFocused().performTouchInput { click() }
            waitForIme(fixture.view, true)
            checkRing(false)
            capture("expanded")
            val draft = "Long draft ".repeat(6)
            editor.performTextInput(draft)
            compose.onNodeWithTag("conversation-timeline").performTouchInput { click(Offset(center.x, 40f)) }
            waitForIme(fixture.view, false)
            editor.assertIsNotFocused().assertTextContains(draft)
            checkRing(true)
            capture("draft")
        } finally { fixture.holder.close() }
    }

    @Test
    fun compactComposerExpandsAndCollapsesWithoutReplacingEditorOrLosingDraft() {
        val fixture = showConversation()
        try {
            val editor = compose.onNodeWithTag("composer-input")
            val composer = compose.onNodeWithTag("composer-morph-layout")
            val originalEditorID = editor.fetchSemanticsNode().id
            val compactHeight = composer.fetchSemanticsNode().boundsInRoot.height
            compose.onNodeWithTag("composer-action").assertIsNotDisplayed()
            captureComposer("composer-compact.png")
            editor.performTouchInput { click() }
            editor.assertIsFocused()
            captureComposer("composer-focused-before-ime.png")
            waitForIme(fixture.view, true)
            compose.onNodeWithTag("composer-action").assertIsDisplayed()
            val toolbarCenter = compose.onNodeWithContentDescription("添加附件").fetchSemanticsNode().boundsInRoot.center.y
            org.junit.Assert.assertEquals(toolbarCenter,
                compose.onNodeWithTag("context-usage-ring").fetchSemanticsNode().boundsInRoot.center.y, 1f)
            org.junit.Assert.assertEquals(toolbarCenter,
                compose.onNodeWithTag("composer-action").fetchSemanticsNode().boundsInRoot.center.y, 1f)
            assertTrue(composer.fetchSemanticsNode().boundsInRoot.height > compactHeight + 60f)
            assertTrue(editor.fetchSemanticsNode().id == originalEditorID)
            val draft = "第一行草稿".repeat(40) + "\n第二行草稿"
            editor.performTextInput(draft)
            captureComposer("composer-expanded.png")
            compose.onNodeWithTag("conversation-timeline").performTouchInput { click(Offset(center.x, 40f)) }
            waitForIme(fixture.view, false)
            editor.assertIsNotFocused().assertTextContains(draft)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("composer-compact-preview", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue(layouts.single().lineCount == 1 && layouts.single().isLineEllipsized(0))
            val compactSend = compose.onNodeWithTag("composer-action")
            compactSend.assertIsDisplayed().assertContentDescriptionEquals("发送")
            assertTrue(editor.fetchSemanticsNode().boundsInRoot.right < compactSend.fetchSemanticsNode().boundsInRoot.left)
            assertTrue(kotlin.math.abs(composer.fetchSemanticsNode().boundsInRoot.height - compactHeight) < 2f)
            assertTrue(editor.fetchSemanticsNode().id == originalEditorID)
            editor.performTouchInput { click() }
            editor.assertIsFocused().assertTextContains("第二行草稿", substring = true)
            compose.onNodeWithTag("composer-compact-preview").assertDoesNotExist()
        } finally { fixture.holder.close() }
    }

    @Test
    fun hintDoesNotJumpWhenFocusChangesBeforeTheAnimationStarts() {
        val fixture = showConversation()
        try {
            val editor = compose.onNodeWithTag("composer-input")
            val hint = compose.onNodeWithTag("composer-placeholder", useUnmergedTree = true)
            val card = compose.onNodeWithTag("composer-card")
            fun hintPosition(): Offset {
                val bounds = hint.fetchSemanticsNode().boundsInRoot
                val container = card.fetchSemanticsNode().boundsInRoot
                return Offset(bounds.left - container.left, bounds.top - container.top)
            }
            val compact = hintPosition()
            compose.mainClock.autoAdvance = false
            editor.performTouchInput { click() }
            editor.assertIsFocused()
            compose.mainClock.advanceTimeByFrame()
            org.junit.Assert.assertEquals("聚焦不能先把 hint 跳到顶部", compact.y, hintPosition().y, 2f)
            var previous = hintPosition()
            repeat(16) {
                compose.mainClock.advanceTimeByFrame()
                val current = hintPosition()
                assertTrue("展开过程 hint 不能反向跳动", current.y <= previous.y + 1f)
                assertTrue(current.x <= previous.x + 1f)
                previous = current
            }
            val expanded = hintPosition()
            assertTrue(expanded.x < compact.x - 30f)
            compose.mainClock.autoAdvance = true
            waitForIme(fixture.view, true)
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithTag("conversation-timeline").performTouchInput { click(Offset(center.x, 40f)) }
            editor.assertIsNotFocused()
            compose.mainClock.advanceTimeByFrame()
            org.junit.Assert.assertEquals("失焦不能先把 hint 跳回居中", expanded.y, hintPosition().y, 2f)
            previous = hintPosition()
            repeat(16) {
                compose.mainClock.advanceTimeByFrame()
                val current = hintPosition()
                assertTrue("收起过程 hint 不能反向跳动", current.y >= previous.y - 1f)
                assertTrue(current.x >= previous.x - 1f)
                previous = current
            }
            org.junit.Assert.assertEquals(compact.y, hintPosition().y, 1f)
            org.junit.Assert.assertEquals(compact.x, hintPosition().x, 1f)
        } finally {
            compose.mainClock.autoAdvance = true
            fixture.holder.close()
        }
    }

    @Test
    fun attachmentMenuStaysCompactUntilAnImageIsActuallyAdded() {
        val fixture = showConversation()
        try {
            val editor = compose.onNodeWithTag("composer-input")
            val card = compose.onNodeWithTag("conversation-composer-column")
            val compactHeight = card.fetchSemanticsNode().boundsInRoot.height
            val editorID = editor.fetchSemanticsNode().id
            compose.onNodeWithContentDescription("添加附件").performTouchInput { click() }
            compose.onNodeWithText("图片").assertIsDisplayed()
            compose.onNodeWithText("文件").assertIsDisplayed()
            compose.onNodeWithText("相机").assertIsDisplayed()
            editor.assertIsNotFocused()
            org.junit.Assert.assertEquals(compactHeight, card.fetchSemanticsNode().boundsInRoot.height, 1f)
            androidx.test.espresso.Espresso.pressBack()
            editor.assertIsNotFocused()
            org.junit.Assert.assertEquals(compactHeight, card.fetchSemanticsNode().boundsInRoot.height, 1f)
            val image = com.clarklevis.dsh.android.platform.AndroidPreparedImage(
                com.clarklevis.dsh.shared.gateway.GatewayOutgoingImage("image/png",
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+iD1cAAAAASUVORK5CYII="),
                width = 1, height = 1, byteCount = 68)
            compose.mainClock.autoAdvance = false
            compose.runOnIdle { fixture.holder.setPreparedImagesForTest(listOf(image)) }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val navigationBefore = ViewCompat.getRootWindowInsets(fixture.view)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            var intermediate = false
            repeat(18) {
                val morphHeight = compose.onNodeWithTag("composer-morph-layout").fetchSemanticsNode().boundsInRoot.height
                val progress = ((morphHeight / density - 42f) / 60f).coerceIn(0f, 1f)
                val imeUp = ViewCompat.getRootWindowInsets(fixture.view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                val growth = card.fetchSemanticsNode().boundsInRoot.height - compactHeight + if (imeUp) navigationBefore else 0
                org.junit.Assert.assertEquals("图片占位与输入框展开必须同一进度", 143f * density * progress, growth, 3f)
                if (progress > 0.05f && progress < 0.95f) intermediate = true
                compose.mainClock.advanceTimeByFrame()
            }
            assertTrue(intermediate)
            compose.mainClock.autoAdvance = true
            editor.assertIsFocused()
            compose.onNodeWithTag("composer-action").assertIsDisplayed()
            assertTrue(card.fetchSemanticsNode().boundsInRoot.height > compactHeight + 80f)
            org.junit.Assert.assertEquals(editorID, editor.fetchSemanticsNode().id)
        } finally { fixture.holder.close() }
    }

    private fun captureComposer(name: String) {
        val image = compose.onNodeWithTag("conversation-composer-column").captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getExternalFilesDir(null)!!.resolve(name).outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun emptyComposerSwitchesBetweenWaveformAndKeyboardAndDraftUsesSend() {
        val fixture = showConversation()
        try {
            compose.onNodeWithTag("composer-input").performClick().assertIsFocused()
            val composer = compose.onNodeWithTag("conversation-composer-column")
            val action = compose.onNodeWithTag("composer-action")
            action.assertIsEnabled().assertContentDescriptionEquals("切换到语音输入")
            val editor = compose.onNodeWithTag("composer-input")
            editor.performTouchInput { longClick() }
            compose.runOnIdle {
                assertTrue("文字态长按不能录音", !fixture.holder.voiceInput.state.active)
            }
            action.performClick()
            compose.onNodeWithTag("composer-input").assertDoesNotExist()
            compose.onNodeWithTag("composer-voice-hold").assertIsDisplayed()
            compose.onNodeWithText("按住说话").assertIsDisplayed()
            action.assertContentDescriptionEquals("切换到文字输入")
            waitForIme(fixture.view, false)
            val label = compose.onNodeWithText("按住说话").fetchSemanticsNode().boundsInRoot
            val button = action.fetchSemanticsNode().boundsInRoot
            assertTrue("语音文字与按钮中心应对齐", kotlin.math.abs(label.center.y - button.center.y) <= 1f)
            compose.runOnIdle { assertTrue(!fixture.holder.voiceInput.state.active) }
            val image = compose.onNodeWithTag("conversation-composer-column").captureToImage()
            val output = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("voice-mode-composer.png")
            output.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            action.performClick()
            compose.onNodeWithTag("composer-voice-hold").assertDoesNotExist()
            editor.assertIsFocused()
            waitForIme(fixture.view, true)
            editor.performTextInput("先编辑再发送")
            action.assertContentDescriptionEquals("发送")
            editor.performTextClearance()
            action.assertContentDescriptionEquals("切换到语音输入")
        } finally {
            fixture.holder.close()
        }
    }

    @Test
    fun inputFocusMovesLatestMessageAboveImeAndTimelineTapHidesIme() {
        val fixture = showConversation()
        val latestMessage = compose.onNode(
            hasTestTag("user-text-bubble") and hasText("末尾标记", substring = true)
        )
        latestMessage.assertIsDisplayed()
        val messageTopBeforeIme = latestMessage.fetchSemanticsNode().boundsInRoot.top

        compose.onNodeWithTag("composer-input").performClick().assertIsFocused()
        waitForIme(fixture.view, visible = true)
        compose.waitUntil(timeoutMillis = 5_000) {
            runCatching { latestMessage.fetchSemanticsNode().boundsInRoot.top < messageTopBeforeIme - 100f }.getOrDefault(false)
        }

        compose.onNodeWithTag("conversation-timeline").performTouchInput {
            click(Offset(center.x, 40f))
        }

        compose.onNodeWithTag("composer-input").assertIsNotFocused()
        waitForIme(fixture.view, visible = false)
        fixture.holder.close()
    }

    @Test
    fun successfulSendClearsFocusAndHidesIme() {
        val fixture = showConversation()
        compose.runOnIdle { fixture.holder.messageDraft = "你好" }
        compose.onNodeWithTag("composer-input").performClick().assertIsFocused()
        waitForIme(fixture.view, visible = true)
        val submission = compose.runOnIdle {
            fixture.holder.captureMessageSubmissionForTest()
        }

        compose.runOnIdle {
            fixture.holder.applyMessageSendResultForTest(submission, sent = true)
        }

        compose.onNodeWithTag("composer-input").assertIsNotFocused()
        waitForIme(fixture.view, visible = false)
        fixture.holder.close()
    }

    @Test
    fun transcribedDraftKeepsNativeTapEditingAndImeInput() {
        val shared = SharedVoiceInputStore()
        shared.open("keyboard-session", "")
        shared.setVoiceMode(true)
        val request = shared.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        shared.acceptJson("""{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
        val token = shared.press(1000).effects.first { it.action == "permission" }.recordingId
        shared.permissionResult(token, true, 1001)
        shared.captureStarted(token, 1002)
        shared.release(1500)
        shared.captureFinished(token, Base64.encodeToString(ByteArray(16000), Base64.NO_WRAP), 1501)
        val fixture = showConversation(shared)
        compose.onNodeWithTag("voice-recording-overlay").assertDoesNotExist()
        compose.onNodeWithText("正在整理录音").assertDoesNotExist()
        compose.onNodeWithText("正在转成文字").assertDoesNotExist()
        compose.onNodeWithTag("composer-voice-hold").assertExists()
        compose.onNodeWithTag("composer-input").assertDoesNotExist()
        compose.runOnIdle {
            fixture.holder.voiceInput.accept("""{"kind":"speech-transcript","requestId":"$token","text":"语音草稿"}""")
        }
        val editor = compose.onNodeWithTag("composer-input")
        editor.assertIsNotFocused().assertTextContains("语音草稿")
        waitForIme(fixture.view, false)
        editor.performTouchInput { click() }
        editor.assertIsFocused()
        waitForIme(fixture.view, true)
        editor.performTextInput("修改")
        editor.assertTextContains("语音草稿修改")
        compose.onNodeWithTag("conversation-timeline").performTouchInput { click(Offset(center.x, 40f)) }
        waitForIme(fixture.view, false)
        // 实际触摸短按，不通过语义 performClick 绕过手势拦截。
        editor.performTouchInput { click() }
        editor.assertIsFocused()
        waitForIme(fixture.view, true)
        editor.performTextInput("再编辑")
        editor.assertTextContains("再编辑", substring = true)
        fixture.holder.close()
    }

    @Test
    fun continuedVoiceHoldCannotStartTextSelectionOrShowIme() {
        val shared = SharedVoiceInputStore()
        shared.open("keyboard-session", "")
        shared.setVoiceMode(true)
        val request = shared.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        shared.acceptJson("""{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
        val fixture = showConversation(shared)
        var editor = compose.onNodeWithTag("composer-voice-hold")
        var token = ""
        try {
            // Down 先交给专用语音区，随后注入已启动的录音，模拟硬件结果，不启用麦克风。
            compose.mainClock.autoAdvance = false
            editor.performTouchInput { down(center) }
            compose.runOnIdle {
                token = shared.press(1000).effects.first { it.action == "permission" }.recordingId
                shared.permissionResult(token, true, 1001)
                shared.captureStarted(token, 1002)
                fixture.holder.voiceInput.draftChanged("")
            }
            compose.mainClock.advanceTimeByFrame()
            editor.performTouchInput {
                advanceEventTime(1200)
                moveTo(center + Offset(1f, 0f))
            }
            compose.mainClock.advanceTimeBy(1200)
            assertTrue("录音时文本框不得获得焦点", !editor.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false })
            assertTrue("继续长按不得打断录音", fixture.holder.voiceInput.state.phase == "recording")
            assertTrue("录音时键盘不得显示", ViewCompat.getRootWindowInsets(fixture.view)?.isVisible(WindowInsetsCompat.Type.ime()) != true)
            compose.onNodeWithTag("voice-recording-overlay").assertExists()
            editor.performTouchInput { up() }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertTrue("松手应完成录音而非被原生手势取消", fixture.holder.voiceInput.state.phase == "stopping")
            compose.onNodeWithTag("voice-recording-overlay").assertDoesNotExist()
            compose.onNodeWithText("正在整理录音").assertDoesNotExist()
            assertTrue(!editor.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false })
            compose.runOnIdle {
                shared.captureFinished(token, Base64.encodeToString(ByteArray(16000), Base64.NO_WRAP), 1501)
                fixture.holder.voiceInput.draftChanged("")
                fixture.holder.voiceInput.accept("""{"kind":"speech-transcript","requestId":"$token","text":"继续长按回归"}""")
            }
            editor = compose.onNodeWithTag("composer-input")
            editor.assertIsNotFocused().assertTextContains("继续长按回归")
            waitForIme(fixture.view, false)
            editor.performTouchInput { click() }
            editor.assertIsFocused()
            waitForIme(fixture.view, true)
            editor.performTextInput("修改")
            editor.assertTextContains("修改", substring = true)
        } finally {
            compose.mainClock.autoAdvance = true
            fixture.holder.close()
        }
    }

    @Test
    fun briefTapStillOpensEditorWithoutTriggeringVoice() {
        val fixture = showConversation()
        try {
            compose.runOnIdle { fixture.holder.voiceInput.connectionChanged(true, false) }
            val editor = compose.onNodeWithTag("composer-input")
            editor.performTouchInput {
                down(center)
                advanceEventTime(180)
                up()
            }
            editor.assertIsFocused().performTextInput("短按编辑")
            editor.assertTextContains("短按编辑")
            compose.onNodeWithText("语音输入暂不可用").assertDoesNotExist()
            compose.onNodeWithTag("voice-recording-overlay").assertDoesNotExist()
        } finally {
            fixture.holder.close()
        }
    }

    @Test
    fun unsupportedVoiceShowsStandardAlertWithoutLosingDraft() {
        val fixture = showConversation()
        try {
            // 现行入口为独立语音模式；文字输入框长按保持系统选择行为。
            compose.onNodeWithTag("composer-input").performClick().assertIsFocused()
            compose.onNodeWithTag("composer-action").performClick()
            compose.runOnIdle {
                fixture.holder.messageDraft = "保留草稿"
                fixture.holder.voiceInput.connectionChanged(true, false)
                fixture.holder.voiceInput.setVoiceMode(true)
                fixture.holder.voiceInput.press()
            }
            compose.onNodeWithText("语音输入暂不可用").assertIsDisplayed()
            compose.runOnIdle { org.junit.Assert.assertEquals("保留草稿", fixture.holder.messageDraft) }
            compose.onNodeWithText("知道了").performClick()
            compose.runOnIdle { fixture.holder.voiceInput.setVoiceMode(false) }
            val editor = compose.onNodeWithTag("composer-input")
            editor.assertTextContains("保留草稿")
            editor.performTouchInput { click() }
            editor.assertIsFocused().performTextInput("继续编辑")
            editor.assertTextContains("继续编辑", substring = true)
        } finally { fixture.holder.close() }
    }

    @Test
    fun approvalArrivalWhileViewingTrajectoryReturnsToVisibleActions() {
        val fixture = showConversation()
        try {
            val switchPage = compose.onNodeWithTag("conversation-pager").fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
            compose.runOnIdle { assertTrue(switchPage.action()) }
            compose.waitForIdle()
            compose.onNodeWithTag("composer-input").assertIsNotDisplayed()
            compose.runOnIdle {
                fixture.holder.wirePayload =
                    """{"kind":"approval-requested","rpcId":"approval-rpc","sessionId":"keyboard-session","approvalId":"approval-id","toolName":"Bash","reason":"需要确认命令"}"""
                fixture.holder.submitWirePayload()
            }
            compose.onNodeWithText("允许一次").assertIsDisplayed()
            compose.onNodeWithText("拒绝").assertIsDisplayed()
        } finally {
            fixture.holder.close()
        }
    }

    @Test
    fun approvalArrivalWhileEditingHidesKeyboardAndShowsActions() {
        val fixture = showConversation()
        try {
            compose.onNodeWithTag("composer-input").performClick().assertIsFocused()
            waitForIme(fixture.view, visible = true)
            compose.runOnIdle {
                fixture.holder.wirePayload =
                    """{"kind":"approval-requested","rpcId":"approval-rpc","sessionId":"keyboard-session","approvalId":"approval-id","toolName":"Bash","reason":"需要确认命令"}"""
                fixture.holder.submitWirePayload()
            }
            waitForIme(fixture.view, visible = false)
            compose.onNodeWithText("允许一次").assertIsDisplayed()
            compose.onNodeWithText("拒绝").assertIsDisplayed()
        } finally {
            fixture.holder.close()
        }
    }

    @Test
    fun anotherSessionsApprovalDoesNotInterruptTrajectoryAndAppearsOnSelection() {
        val fixture = showConversation()
        try {
            val switchPage = compose.onNodeWithTag("conversation-pager").fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
            compose.runOnIdle { assertTrue(switchPage.action()) }
            compose.waitForIdle()
            compose.runOnIdle {
                fixture.holder.wirePayload =
                    """{"kind":"approval-requested","rpcId":"other-rpc","sessionId":"other-session","approvalId":"other-id","toolName":"Bash","reason":"另一个会话的审批","replay":true}"""
                fixture.holder.submitWirePayload()
            }
            compose.onNodeWithTag("composer-input").assertIsNotDisplayed()
            compose.onNodeWithText("允许一次").assertDoesNotExist()
            compose.runOnIdle { fixture.holder.selectSession("other-session") }
            compose.onNodeWithText("另一个会话的审批").assertIsDisplayed()
            compose.onNodeWithText("允许一次").assertIsDisplayed()
        } finally {
            fixture.holder.close()
        }
    }

    @Test
    fun previewGlassGrowsWithoutHidingConversationOrLosingWords() {
        val shared = SharedVoiceInputStore()
        shared.open("keyboard-session", "")
        shared.setVoiceMode(true)
        val catalog = shared.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }.correlationId
        shared.acceptJson("""{"kind":"speech-catalog","requestId":"$catalog","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
        val id = shared.press(1000).effects.first { it.action == "permission" }.recordingId
        shared.permissionResult(id, true, 1001)
        shared.captureStarted(id, 1002)
        val fixture = showConversation(shared)
        val voice = fixture.holder.voiceInput
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val window = compose.onNodeWithTag("voice-live-window")
        fun capture(label: String) {
            compose.waitForIdle()
            // 等待系统合成器提交这一帧，避免截到上一次转写结果。
            android.os.SystemClock.sleep(300)
            val screen = instrumentation.uiAutomation.takeScreenshot()
            instrumentation.targetContext.cacheDir.resolve("glass-$label.png").outputStream().use {
                screen.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            screen.recycle()
        }
        fun preview(now: Long, bytes: Int, text: String) {
            compose.runOnIdle {
                shared.level(id, 0.1f, now)
                val read = shared.tick(now).effects.single()
                assertTrue(read.previewBytes >= bytes)
                val pcm = Base64.encodeToString(ByteArray(bytes) { 1 }, Base64.NO_WRAP)
                val request = shared.previewCaptured(id, pcm).requests.single().correlationId
                voice.accept("""{"kind":"speech-transcript","requestId":"$request","text":"$text"}""")
            }
            if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(220)
            window.assertIsDisplayed()
        }
        try {
            compose.mainClock.autoAdvance = false
            val first = "你可以听到。"
            preview(2500, 48000, first)
            val partial = compose.onNodeWithTag("voice-live-transcript").fetchSemanticsNode()
                .config[SemanticsProperties.Text].single().text
            assertTrue(partial.isNotEmpty() && first.startsWith(partial) && partial != first)
            val opening = window.fetchSemanticsNode().boundsInRoot
            capture("typing")
            compose.mainClock.advanceTimeBy(900)
            compose.onNodeWithTag("voice-live-transcript").assertTextContains(first)
            val short = window.fetchSemanticsNode().boundsInRoot
            assertTrue(short.width > opening.width)
            capture("short")
            val revised = "你可以听到我说话吗？我想说。"
            preview(7100, 192000, revised)
            compose.onNodeWithTag("voice-live-transcript").assertTextContains("你可以听到我", substring = true)
            compose.mainClock.advanceTimeBy(1200)
            compose.onNodeWithTag("voice-live-transcript").assertTextContains(revised)
            capture("corrected")
            val medium = window.fetchSemanticsNode().boundsInRoot
            assertTrue(medium.width > short.width)
            preview(13100, 384000, "你能听见我说话吗？" + "开会时请带上之前讨论过的资料。".repeat(12) + "最后一行")
            capture("growing")
            compose.mainClock.advanceTimeBy(9800)
            compose.mainClock.autoAdvance = true
            val long = window.fetchSemanticsNode().boundsInRoot
            assertTrue(long.height > short.height && long.height <= fixture.view.height * 0.42f + 2f)
            assertTrue(long.bottom < compose.onNodeWithTag("voice-recording-overlay").fetchSemanticsNode().boundsInRoot.top + 2f)
            capture("long")
            compose.onNodeWithTag("voice-live-transcript").assertTextContains("你能听见", substring = true)
                .assertTextContains("最后一行", substring = true)
            preview(14600, 432000, "能听到吗？")
            compose.runOnIdle { voice.move(0f, -90f) }
            window.assertIsDisplayed()
            compose.onNodeWithTag("voice-live-transcript").assertTextContains("能听到吗？")
            capture("cancel")
            compose.runOnIdle { voice.release() }
            window.assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
            fixture.holder.close()
        }
    }

    @Test
    fun particleMaskCoversComposerAndSwitchesToLightRedForCancellation() {
        val shared = SharedVoiceInputStore()
        shared.open("keyboard-session", "")
        shared.setVoiceMode(true)
        val request = shared.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        shared.acceptJson("""{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
        val token = shared.press(1000).effects.first { it.action == "permission" }.recordingId
        shared.permissionResult(token, true, 1001)
        shared.captureStarted(token, 1002)
        repeat(50) { shared.level(token, 0.01f + (it % 9) * 0.006f, 2640L + it * 40) }
        val fixture = showConversation(shared)
        compose.runOnIdle {
            (fixture.view.context as ComponentActivity).enableEdgeToEdge()
            (fixture.view.context as ComponentActivity).window.isNavigationBarContrastEnforced = false
        }
        compose.waitForIdle()
        val mask = compose.onNodeWithTag("voice-recording-overlay")
        val maskBounds = mask.fetchSemanticsNode().boundsInRoot
        val editorBounds = compose.onNodeWithTag("composer-voice-hold").fetchSemanticsNode().boundsInRoot
        assertTrue(maskBounds.top <= editorBounds.top && maskBounds.bottom >= editorBounds.bottom)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun assertCoversSystemNavigation(name: String, red: Boolean) {
            val screen = instrumentation.uiAutomation.takeScreenshot()
            val location = IntArray(2)
            compose.runOnIdle { fixture.view.getLocationOnScreen(location) }
            val bounds = mask.fetchSemanticsNode().boundsInRoot
            assertTrue("蒙层高度应达到屏幕的五分之二", bounds.height >= screen.height * 0.37f)
            assertTrue("蒙层高度不得超过屏幕五分之二", bounds.height <= screen.height * VoiceInputInteraction.OVERLAY_HEIGHT_FRACTION + 2f)
            val bottom = bounds.bottom + location[1]
            assertTrue("蒙层必须延伸到真实屏幕底边，不能止于导航栏之上", bottom >= screen.height - 1f)
            for (fraction in listOf(0.1f, 0.9f)) {
                val pixel = screen.getPixel((screen.width * fraction).toInt(), screen.height - 2)
                if (red) assertTrue("取消色应覆盖系统导航区域", android.graphics.Color.red(pixel) > android.graphics.Color.blue(pixel))
                else assertTrue("录音色应覆盖系统导航区域", android.graphics.Color.blue(pixel) > android.graphics.Color.red(pixel))
            }
            val output = instrumentation.targetContext.cacheDir.resolve(name)
            output.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
            screen.recycle()
        }
        fun capture(name: String) = mask.captureToImage().also { image ->
            val file = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve(name)
            file.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val blue = capture("voice-recording-blue.png").toPixelMap()[20, mask.captureToImage().height - 20]
        assertTrue(blue.blue > blue.red)
        assertCoversSystemNavigation("voice-navbar-recording.png", red = false)
        compose.runOnIdle { fixture.holder.voiceInput.move(-100f) }
        val redImage = capture("voice-cancellation-red.png")
        val red = redImage.toPixelMap()[20, redImage.height - 20]
        assertTrue(red.red > red.blue && red.red > 0.8f)
        assertCoversSystemNavigation("voice-navbar-cancel.png", red = true)
        fixture.holder.close()
    }

    @Test
    fun recordingOverlayFadesBothWaysAndHasCurvedTopEdge() {
        val shared = SharedVoiceInputStore()
        shared.open("keyboard-session", "")
        shared.setVoiceMode(true)
        val request = shared.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        shared.acceptJson("""{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
        fun startCapture() {
            val token = shared.press(1000).effects.first { it.action == "permission" }.recordingId
            shared.permissionResult(token, true, 1001)
            shared.captureStarted(token, 1002)
        }
        startCapture()
        val fixture = showConversation(shared)
        try {
            val mask = compose.onNodeWithTag("voice-recording-overlay")
            fun bottomRed(): Float {
                val image = mask.captureToImage()
                return image.toPixelMap()[20, image.height - 20].red
            }
            val image = mask.captureToImage()
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
                .resolve("voice-curved-edge.png").outputStream().use {
                    image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            val pixels = image.toPixelMap()
            // 正文现在会从顶部玻璃后方穿过；在上部渐变的稳定区域检查曲边，
            // 避免极浅的边缘颜色被背后的消息位置和像素取整主导。
            val topY = (image.height * 0.20f).toInt()
            val middle = pixels[image.width / 2, topY]
            val side = pixels[(image.width * 0.04f).toInt(), topY]
            assertTrue("椭圆渐变顶部两侧应比中间更透明：side=$side, middle=$middle", side.red > middle.red + 0.10f)
            val opaqueRed = bottomRed()
            compose.mainClock.autoAdvance = false
            compose.runOnIdle { fixture.holder.voiceInput.cancel() }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(96)
            mask.assertExists()
            assertTrue("淡出中间帧应已变淡但尚未移除", bottomRed() > opaqueRed + 0.08f)
            compose.mainClock.advanceTimeBy(320)
            mask.assertDoesNotExist()
            compose.runOnIdle {
                startCapture()
                fixture.holder.voiceInput.draftChanged("")
            }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(32)
            val enteringRed = bottomRed()
            val enteringTop = mask.fetchSemanticsNode().boundsInRoot.top
            compose.mainClock.advanceTimeBy(360)
            val settledRed = bottomRed()
            val settledTop = mask.fetchSemanticsNode().boundsInRoot.top
            assertTrue("蒙层入场应轻微上移", enteringTop > settledTop + 0.5f)
            val earlyOpacity = (1 - enteringRed) / (1 - settledRed)
            assertTrue("淡入开始 32ms 应已清晰可见，不能慢起步", earlyOpacity > 0.25f)
            assertTrue("淡入仍应保留平滑过渡", earlyOpacity < 0.90f)
        } finally {
            compose.mainClock.autoAdvance = true
            fixture.holder.close()
        }
    }

    private fun showConversation(voiceStore: SharedVoiceInputStore = SharedVoiceInputStore(), largeFont: Boolean = false): Fixture {
        val holder = AndroidSharedStateHolder(voiceStore = voiceStore).apply {
            wirePayload =
                """{"kind":"sessions","items":[{"sessionId":"keyboard-session","updatedAt":1786937352000,"running":false,"blank":false,"cwd":"/tmp/keyboard","agentPreset":"standard"}]}"""
            submitWirePayload()
            selectSession("keyboard-session")
            repeat(14) { index ->
                val text = if (index == 13) {
                    "末尾标记 ${"最后一条内容".repeat(8)}"
                } else {
                    "第${index + 1}条消息 ${"用于填充会话列表".repeat(8)}"
                }
                wirePayload =
                    """{"kind":"event","sessionId":"keyboard-session","seq":${index + 1},"time":${1786937353 + index},"event":{"type":"user/message","source":"user","text":"$text"}}"""
                submitWirePayload()
            }
        }
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            val appearance = if (largeFont) androidx.compose.runtime.remember {
                AppearanceSettings(view.context.getSharedPreferences("ring-test", android.content.Context.MODE_PRIVATE))
                    .apply { selectFontScale(1.5f) }
            } else rememberAppearanceSettings()
            DshTheme(appearance = appearance) {
                ConversationScreen(
                    stateHolder = holder,
                    onPickImage = {},
                    onBack = {}
                )
            }
        }
        return Fixture(holder, view)
    }

    private fun waitForIme(view: View, visible: Boolean) {
        compose.waitUntil(timeoutMillis = 5_000) {
            ViewCompat.getRootWindowInsets(view)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == visible
        }
    }

    private data class Fixture(
        val holder: AndroidSharedStateHolder,
        val view: View
    )
}
