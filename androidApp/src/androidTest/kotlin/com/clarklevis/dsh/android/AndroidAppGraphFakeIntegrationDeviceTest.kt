package com.clarklevis.dsh.android

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.clarklevis.dsh.android.ui.WorkspaceFilePreviewHost
import com.clarklevis.dsh.android.ui.ConversationScreen
import com.clarklevis.dsh.android.ui.BotModeScreen
import com.clarklevis.dsh.android.ui.DshTheme
import com.clarklevis.dsh.android.ui.AdaptiveWindowHost
import com.clarklevis.dsh.android.ui.WorkspaceScreen
import com.clarklevis.dsh.android.ui.decodeWorkspaceLoadingLogo
import com.clarklevis.dsh.android.ui.AppearanceSettings
import com.clarklevis.dsh.android.ui.rememberComposerCamera
import com.clarklevis.dsh.android.ui.rememberAppearanceSettings
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.clarklevis.dsh.shared.protocol.GatewayDirectoryItem
import java.util.UUID
import java.util.Locale
import org.junit.Rule
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.gateway.gatewayAttachmentCacheKey
import com.clarklevis.dsh.shared.protocol.GatewayWireDecoder
import com.clarklevis.dsh.shared.platform.GatewayAttachmentCache
import com.clarklevis.dsh.shared.platform.GatewayClock
import com.clarklevis.dsh.shared.platform.GatewayConnectionSpec
import com.clarklevis.dsh.shared.platform.GatewayCredentialStore
import com.clarklevis.dsh.shared.platform.GatewayNetworkMonitor
import com.clarklevis.dsh.shared.platform.GatewayNetworkState
import com.clarklevis.dsh.shared.platform.GatewayPreferences
import com.clarklevis.dsh.shared.platform.GatewayPreferencesSnapshot
import com.clarklevis.dsh.shared.platform.GatewayTransport
import com.clarklevis.dsh.shared.platform.GatewayTransportEvent
import com.clarklevis.dsh.shared.platform.GatewayTransportFrame
import com.clarklevis.dsh.shared.platform.GatewayTransportState
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidAppGraphFakeIntegrationDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun allSessionsCanSortAndArchiveAcrossWorkspaces() = runBlocking<Unit> {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val preferences = application.getSharedPreferences("workspace_view", android.content.Context.MODE_PRIVATE)
        val originalSort = preferences.getBoolean("sort_all_sessions_by_activity", false)
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        preferences.edit().putBoolean("sort_all_sessions_by_activity", false).apply()
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = application, transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "session-list-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3}""")
            waitUntil { holder.gatewayState.connection.name == "CONNECTED" }
            waitUntil { transport.sentTypes.containsAll(listOf("sessions", "workspaces")) }
            transport.receive("""{"kind":"sessions","items":[
                {"sessionId":"older","updatedAt":1800000000,"running":false,"blank":false},
                {"sessionId":"new","updatedAt":1800000002,"running":false,"blank":false},
                {"sessionId":"running","updatedAt":1800000001,"running":true,"blank":false,
                 "projections":{"values":{"title":"用于手机和平板大字号验收的超长会话标题，检查搜索和选择按钮边界"}}}
            ]}""")
            transport.receive("""{"kind":"workspaces","items":[
                {"workspaceId":"a","path":"/a","title":"Workspace A","sessionIds":["older","running"],"createdAt":"","updatedAt":""},
                {"workspaceId":"b","path":"/b","title":"Workspace B","sessionIds":["new"],"createdAt":"","updatedAt":""}
            ]}""")
            waitUntil { holder.snapshot.sessions.size == 3 && holder.availableWorkspaces.size == 2 }
            onMain { holder.selectWorkspace(AndroidSharedStateHolder.ALL_WORKSPACES_ID) }
            val appearance = AppearanceSettings(
                application.getSharedPreferences("session-list-test-appearance", android.content.Context.MODE_PRIVATE)
            ).apply { selectUiEffectsReduced(true) }
            compose.setContent {
                DshTheme(appearance = appearance) {
                    AdaptiveWindowHost { WorkspaceScreen(holder, { error("多选时不应打开会话") }, {}, {}, {}, {}, {}) }
                }
            }
            val list = compose.onNodeWithTag("workspace-session-list")
            fun reveal(tag: String) = compose.onNodeWithTag(tag).also {
                list.performScrollToNode(hasTestTag(tag))
                it.assertIsDisplayed()
            }
            reveal("workspace-section-b")
            val sortTag = "workspace-session-sort"
            reveal(sortTag).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("workspace-section-b").fetchSemanticsNodes().isEmpty()
            }
            reveal("workspace-session-running").performTouchInput { longClick() }
            compose.onNodeWithText("多选会话").performClick()
            reveal("workspace-session-running").assertIsOn()
            reveal("workspace-session-new").performClick().assertIsOn()
            reveal("workspace-session-running").performClick().assertIsOff()
            reveal("workspace-session-running").performClick().assertIsOn()
            val archiveTag = "workspace-archive-selection"
            val trash = reveal(archiveTag)
            val search = compose.onNodeWithTag("workspace-session-search")
            assertTrue(search.fetchSemanticsNode().boundsInRoot.right < trash.fetchSemanticsNode().boundsInRoot.left)
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            java.io.File(context.getExternalFilesDir(null), "workspace-session-selection.png").outputStream().use {
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            trash.performClick()
            compose.onNodeWithText("删除这 2 个会话？").assertIsDisplayed()
            compose.onNode(hasText("取消") and hasAnyAncestor(isDialog())).performClick()
            reveal("workspace-session-new").assertIsOn()
            reveal(archiveTag).performClick()
            compose.onNodeWithText("删除").performClick()

            fun archivedRequests() =
                transport.payloadsOfType("session-archive").map { it.getValue("sessionId").jsonPrimitive.content }
            waitUntil { archivedRequests() == listOf("new") }
            transport.receive("""{"kind":"session-archived","sessionId":"new","archivedSessionIds":["new"]}""")
            waitUntil { archivedRequests() == listOf("new", "running") }
            transport.receive("""{"kind":"session-archived","sessionId":"running","archivedSessionIds":["new","running"]}""")
            waitUntil { holder.snapshot.sessions.map { it.id } == listOf("older") }
            reveal("workspace-session-older")
            reveal(sortTag).assertContentDescriptionEquals("按工作区分组")
        } finally {
            onMain { holder.close() }
            preferences.edit().putBoolean("sort_all_sessions_by_activity", originalSort).apply()
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun connectorStatusTraversesRuntimeAndMissingRegistrationIsNotReportedAsOffline() = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "connectors-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["device-tools-v1"]}""")
            waitUntil { transport.payloadsOfType("device-tools-register").isNotEmpty() }
            val sent = org.json.JSONObject(transport.payloadsOfType("device-tools-register").last().toString())
            assertEquals("android", sent.getString("platform"))
            transport.receive(org.json.JSONObject().put("kind", "device-tools-registered").put("version", 1)
                .put("requestId", sent.getString("requestId")).put("capabilityRevision", sent.getInt("capabilityRevision"))
                .put("connectionLeaseId", "graph-lease").put("statusQuery", true).put("permissionSync", true)
                .put("permissions", org.json.JSONObject()).put("modules", sent.getJSONArray("modules")).toString())
            val connectors = requireNotNull(holder.deviceConnectors)
            waitUntil { connectors.registrationState == com.clarklevis.dsh.android.platform.devicetools.ConnectorRegistrationState.REGISTERED }
            onMain { connectors.visibility(true); connectors.refreshRegistrationStatus() }
            waitUntil { transport.payloadsOfType("device-tools-status").isNotEmpty() }
            val status = org.json.JSONObject(transport.payloadsOfType("device-tools-status").last().toString())
            transport.receive(org.json.JSONObject().put("kind", "device-tools-status").put("version", 1)
                .put("requestId", status.getString("requestId")).put("status", "not-registered").toString())
            waitUntil { connectors.registrationState == com.clarklevis.dsh.android.platform.devicetools.ConnectorRegistrationState.NOT_REGISTERED }
            assertTrue(connectors.connected)
            assertEquals("CONNECTED", holder.gatewayState.connection.name)
        } finally { onMain { holder.close() } }
    }

    @Test
    fun scheduleHistoryDistinguishesMissingFromOutOfScope() = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "schedule-history-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        val task = requireNotNull(MobileScheduledTask.from(GatewayWireDecoder.decode(
            """{"kind":"schedule-list","items":[{"id":"t1","title":"Daily report","prompt":"Summarize","status":"active"}]}"""
        ).items.orEmpty().single()))
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["schedule-management-v2"]}""")
            waitUntil { holder.gatewayState.connection.name == "CONNECTED" }

            for ((code, message) in listOf(
                "schedule_not_found" to "任务不存在，可能已被删除",
                "schedule_out_of_scope" to "该任务属于其他会话，请从对应会话进入"
            )) {
                val before = transport.payloadsOfType("schedule-history").size
                onMain { holder.loadScheduleHistory(task) }
                waitUntil { transport.payloadsOfType("schedule-history").size > before }
                val requestId = transport.payloadsOfType("schedule-history").last().getValue("requestId").jsonPrimitive.content
                transport.receive("""{"kind":"schedule-history","requestId":"$requestId","id":"t1","code":"$code"}""")
                waitUntil { holder.scheduleHistoryError != null }
                assertEquals(appText(message), holder.scheduleHistoryError)
            }
        } finally { onMain { holder.close() } }
    }

    @Test
    fun assistantMarkdownImageDownloadsThroughRuntimeWithoutDuplicatingToolImage() = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "markdown-image-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        val png = tinyPng()
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"historyFormatVersion":1,"capabilities":["file-downloads","file-references-v1"]}""")
            waitUntil { holder.gatewayState.connection.name == "CONNECTED" }
            transport.receive("""{"kind":"sessions","items":[{"sessionId":"markdown-body","title":"生成西湖风景图","updatedAt":1,"blank":false,"running":false}]}""")
            waitUntil { holder.snapshot.sessions.any { it.id == "markdown-body" } }
            onMain { holder.selectSession("markdown-body") }
            waitUntil { transport.payloadsOfType("history").isNotEmpty() }
            transport.receive("""{"kind":"history","sessionId":"markdown-body","historyFormatVersion":1,"events":[
                {"type":"user/message","seq":1,"time":1,"data":{"content":[{"type":"text","text":"生成西湖风景图"}],"source":{"kind":"user"}}},
                {"type":"tool/result","seq":2,"time":2,"data":{"turn":1,"step":1,"callId":"generate","meta":{"kind":"dsh-image-gen","savedTo":"images/lake.png","attachment":{"attachmentId":"generated-lake","mediaType":"image/png","bytes":${png.size},"width":2,"height":2}}}},
                {"type":"assistant/message","seq":3,"time":3,"data":{"turn":1,"step":1,"message":{"content":[{"type":"text","text":"已为你画好。\n\n![瘦西湖春景](images/lake.png)"}]}}}
            ],"hasMore":false,"bytes":1000}""")
            waitUntil { holder.snapshot.markdownImages["images/lake.png"]?.width == 2 }
            compose.setContent { DshTheme { ConversationScreen(holder, onPickImage = {}, onBack = {}) } }
            waitUntil { transport.payloadsOfType("file-resolve").isNotEmpty() }
            val imageNode = compose.onNodeWithTag("markdown-image:images/lake.png")
            imageNode.assertIsDisplayed()
            val bounds = imageNode.fetchSemanticsNode().boundsInRoot
            val request = transport.payloadsOfType("file-resolve").last().getValue("requestId").jsonPrimitive.content
            transport.receive("""{"kind":"file-resolved","requestId":"$request","sessionId":"markdown-body","path":"images/lake.png","name":"lake.png","mediaType":"image/png","size":${png.size},"modifiedAt":1}""")
            waitUntil { transport.payloadsOfType("file-download-open").isNotEmpty() }
            transport.receive("""{"kind":"file-download-opened","requestId":"$request-download","sessionId":"markdown-body","transferId":"markdown-transfer","path":"images/lake.png","name":"lake.png","mediaType":"image/png","size":${png.size},"chunkBytes":${png.size}}""")
            waitUntil { transport.payloadsOfType("file-download-read").isNotEmpty() }
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(png).joinToString("") { "%02x".format(it) }
            transport.receive("""{"kind":"file-download-chunk","transferId":"markdown-transfer","offset":0,"data":"${Base64.encodeToString(png, Base64.NO_WRAP)}","eof":true,"sha256":"$hash"}""")
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("瘦西湖春景").fetchSemanticsNodes().size == 1 }
            assertEquals(bounds, imageNode.fetchSemanticsNode().boundsInRoot)
            assertEquals(1, transport.payloadsOfType("file-download-open").size)
            assertTrue(holder.workspaceFilePreviewRequest == null && holder.completedWorkspaceFile == null)
            compose.onNodeWithTag("conversation-image:generated-lake").assertDoesNotExist()
            imageNode.performClick()
            compose.onNodeWithTag("conversation-image-preview").assertIsDisplayed()
        } finally { onMain { holder.close() } }
    }

    @Test
    fun systemCameraStagesConfirmedPhotoAndDiscardsCancelledPhoto() = runBlocking {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("systemCamera") == "true")
        withFilePreview(showConversation = true, systemCamera = true) { holder, transport ->
            verifyCameraDraft("system-camera-menu-test.png")
            assertTrue(holder.preparedImages.single().byteCount > 0)
            assertTrue(transport.payloadsOfType("message").isEmpty())
        }
    }

    @Test
    fun botCameraStagesConfirmedPhotoInBotDraftOnly() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("systemCamera") == "true")
        verifyBotSend(withVoice = false)
    }

    @Test
    fun botImageVoiceSendsTranscriptWithPhotoOnce() = verifyBotSend(withVoice = true)

    @Test
    fun botVoiceBubbleHandoff() = verifyBotSend(withVoice = true, voiceOnly = true)

    private fun verifyBotSend(withVoice: Boolean, voiceOnly: Boolean = false) = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "bot-camera-test-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        try {
            waitUntil("Bot 相机测试连接已创建") { transport.specs.isNotEmpty() }
            transport.open()
            val speech = if (withVoice) ",\"speech-input-v1\"" else ""
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["bot-v1","images"$speech]}""")
            waitUntil("Bot 相机测试网关已连接") { holder.gatewayState.connection.name == "CONNECTED" }
            onMain { holder.activateBotMode() }
            waitUntil("Bot 订阅请求") { transport.payloadsOfType("bot-subscribe").isNotEmpty() }
            val subscription = transport.payloadsOfType("bot-subscribe").last().getValue("requestId").jsonPrimitive.content
            transport.receive("""{"kind":"bot-subscribed","requestId":"$subscription","hello":{"capabilities":["bot-attachments"]}}""")
            fun botCall(endpoint: String) = transport.payloadsOfType("bot-call")
                .lastOrNull { it["endpoint"]?.jsonPrimitive?.content == endpoint }
            waitUntil("Bot 列表请求") { botCall("state") != null }
            val state = botCall("state")!!.getValue("requestId").jsonPrimitive.content
            transport.receive("""{"kind":"bot-result","endpoint":"state","requestId":"$state","value":{"revision":1,"mainBotId":"chief","bots":[{"id":"chief","name":"Chief","sessionId":"camera-chat"}]}}""")
            waitUntil("Bot 会话和附件能力已加载") { holder.botSnapshot.attachmentsSupported && holder.botSnapshot.chats.isNotEmpty() }
            val preferences = graph.application.getSharedPreferences("bot-camera-ui-test", android.content.Context.MODE_PRIVATE)
            val appearance = AppearanceSettings(preferences).apply {
                selectFontScale(1.5f)
                selectUiEffectsReduced(!voiceOnly)
            }
            compose.setContent {
                val view = androidx.compose.ui.platform.LocalView.current
                androidx.compose.runtime.SideEffect {
                    (view.context as? android.app.Activity)?.window?.let { window ->
                        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                    }
                }
                val picker = if (withVoice) androidx.compose.runtime.remember { groupPhotoPicker(graph.application) }
                    else requireNotNull(androidx.activity.compose.LocalActivityResultRegistryOwner.current)
                androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides picker) {
                    DshTheme(appearance = appearance) { BotModeScreen(holder, onStandardMode = {}, scrollEnabled = false) }
                }
            }
            compose.onNodeWithTag("bot.start-chat").performClick()
            waitUntil("Chief 会话已打开") { holder.botSnapshot.selectedChatId == "chief" }
            waitUntil("Bot 历史请求") { botCall("chat") != null }
            val chat = botCall("chat")!!.getValue("requestId").jsonPrimitive.content
            transport.receive("""{"kind":"bot-result","endpoint":"chat","requestId":"$chat","value":{"sessionId":"camera-chat","items":[{"kind":"bot","id":"welcome","text":"可以。我会先整理项目中已有的交互，再补充需要的截图和说明。你也可以在这条对话里添加照片，让我根据图片里的细节继续处理。"}]}}""")
            waitUntil("Bot 历史已显示") { holder.botSnapshot.messages.any { it.text.contains("添加照片") } }

            suspend fun capture(name: String) {
                compose.waitForIdle()
                delay(180) // 等待模拟器合成最新画面，移动阶段由测试时钟固定在中间帧。
                graph.application.cacheDir.resolve("$name.png").outputStream().use { stream ->
                    InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                        .compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
            }
            if (voiceOnly) {
                val voice = holder.voiceInput
                val shared = holder.voiceStore
                val catalog = transport.payloadsOfType("speech-catalog").single().getValue("requestId").jsonPrimitive.content
                transport.receive("""{"kind":"speech-catalog","requestId":"$catalog","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
                waitUntil { voice.state.ready }
                val action = compose.onNodeWithTag("bot.composer-action").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val add = compose.onNode(hasContentDescription("添加附件") or hasContentDescription("Add attachment"))
                    .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(kotlin.math.abs(add.center.y - action.center.y) <= compose.density.density)
                capture("bot-voice-composer")
                val pcm = Base64.encodeToString(ByteArray(48000) { 1 }, Base64.NO_WRAP)
                val text = "来体验一下更丝滑流畅的语音录入吧"
                val token = compose.runOnIdle {
                    shared.setVoiceMode(true)
                    val id = shared.press(1000).effects.first { it.action == "permission" }.recordingId
                    shared.permissionResult(id, true, 1001)
                    shared.captureStarted(id, 1002)
                    shared.level(id, 0.1f, 2400)
                    shared.tick(2400)
                    val preview = shared.previewCaptured(id, pcm).requests.single().correlationId
                    voice.accept("""{"kind":"speech-transcript","requestId":"$preview","text":"$text"}""")
                    id
                }
                val window = compose.onNodeWithTag("voice-live-window")
                compose.mainClock.advanceTimeBy(1600)
                window.assertIsDisplayed()
                capture("voice-send-preview")
                compose.runOnIdle {
                    shared.release(2600)
                    shared.captureFinished(token, pcm, 2800)
                    voice.draftChanged("")
                }
                compose.mainClock.advanceTimeBy(350)
                window.assertIsDisplayed()
                val source = window.fetchSemanticsNode().boundsInRoot.center
                assertTrue(botCall("send") == null)
                capture("voice-send-waiting")
                compose.mainClock.autoAdvance = false
                try {
                    compose.runOnIdle {
                        repeat(2) { voice.accept("""{"kind":"speech-transcript","requestId":"$token","text":"$text。"}""") }
                    }
                    repeat(8) {
                        compose.mainClock.advanceTimeByFrame()
                        compose.waitForIdle()
                    }
                    capture("voice-send-moving")
                    assertTrue((window.fetchSemanticsNode().boundsInRoot.center - source).getDistance() > 1f)
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                compose.mainClock.advanceTimeBy(600)
                window.assertDoesNotExist()
                compose.onNodeWithText("$text。").assertIsDisplayed()
                compose.onNodeWithTag("composer-voice-hold").assertIsDisplayed()
                capture("voice-send-sent")
                assertEquals(1, transport.payloadsOfType("bot-call").count { it["endpoint"]?.jsonPrimitive?.content == "send" })
                return@runBlocking
            }
            if (withVoice) {
                compose.onNode(hasContentDescription("添加附件") or hasContentDescription("Add attachment")).performClick()
                compose.onNode(hasText("图片") or hasText("Image")).performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("bot.image-voice").fetchSemanticsNodes().isNotEmpty() }
                val hold = compose.onNodeWithTag("bot.image-voice")
                val send = compose.onNodeWithTag("bot.composer-action")
                val editor = compose.onNodeWithTag("bot.composer")
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithContentDescription(appText("正在加载图片…")).fetchSemanticsNodes().isEmpty()
                }
                capture("image-voice-compact")
                editor.performClick()
                delay(750)
                assertTrue(hold.fetchSemanticsNode().boundsInRoot.right < send.fetchSemanticsNode().boundsInRoot.left)
                capture("image-voice-expanded")
                hold.performTouchInput { click() }
                editor.assertIsFocused()
                assertTrue(!holder.voiceInput.state.active && holder.voiceInput.state.alertMessage == null)
                assertTrue(botCall("send-attachments") == null)
                hold.performTouchInput { down(center) }
                compose.mainClock.advanceTimeBy(550)
                hold.performTouchInput { up() }
                compose.waitUntil(4_000) { holder.voiceInput.state.alertMessage != null }
                compose.runOnIdle { holder.voiceInput.dismissAlert() }
                editor.assertIsNotFocused()
                assertTrue(botCall("send-attachments") == null)

                // 注入权限、采集和转写结果，后续经真实输入栏和 Bot 请求链路提交。
                val id = transport.payloadsOfType("speech-catalog").single().getValue("requestId").jsonPrimitive.content
                transport.receive("""{"kind":"speech-catalog","requestId":"$id","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
                waitUntil { holder.voiceInput.state.ready }
                compose.runOnIdle {
                    val shared = holder.voiceStore
                    val token = shared.pressWithImages(1000).effects.first { it.action == "permission" }.recordingId
                    shared.permissionResult(token, true, 1001)
                    shared.captureStarted(token, 1002)
                    shared.release(1600)
                    shared.captureFinished(token, Base64.encodeToString(ByteArray(16000), Base64.NO_WRAP), 1700)
                    repeat(2) { holder.voiceInput.accept("""{"kind":"speech-transcript","requestId":"$token","text":"看看这张图"}""") }
                }
            } else {
                verifyCameraDraft("bot-camera-menu-test.png")
                assertTrue(holder.preparedImages.isEmpty())
                assertTrue(botCall("send-attachments") == null)
                compose.onNode(hasContentDescription("发送消息") or hasContentDescription("Send message")).performClick()
            }
            waitUntil("Bot 照片提交请求") { botCall("send-attachments") != null }
            val payload = botCall("send-attachments")!!.getValue("payload").jsonObject
            if (withVoice) {
                assertEquals("看看这张图", payload.getValue("text").jsonPrimitive.content)
                assertEquals(1, transport.payloadsOfType("bot-call").count { it["endpoint"]?.jsonPrimitive?.content == "send-attachments" })
                val requestId = botCall("send-attachments")!!.getValue("requestId").jsonPrimitive.content
                transport.receive("""{"kind":"bot-result","endpoint":"send-attachments","requestId":"$requestId","value":true}""")
                compose.waitUntil(5_000) { compose.onAllNodesWithTag("bot.image-voice").fetchSemanticsNodes().isEmpty() }
            }
            assertEquals("camera-chat", payload.getValue("sessionId").jsonPrimitive.content)
            assertTrue(payload.getValue("images").jsonArray.single().jsonObject.getValue("data").jsonPrimitive.content.isNotEmpty())
        } finally {
            onMain { holder.close() }
        }
    }

    private suspend fun verifyCameraDraft(screenshot: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        automation.grantRuntimePermission(context.packageName, android.Manifest.permission.CAMERA)
        val cameraDirectory = context.cacheDir.resolve("composer-camera")
        val initialFiles = cameraDirectory.list()?.toSet().orEmpty()

        suspend fun tapCameraControl(id: String) = withTimeout(15_000) {
            while (true) {
                val control = automation.rootInActiveWindow
                    ?.findAccessibilityNodeInfosByViewId("com.android.camera2:id/$id")?.firstOrNull()
                if (control?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true) break
                delay(120)
            }
        }

        fun openCamera() {
            compose.onNode(hasContentDescription("添加附件") or hasContentDescription("Add attachment")).performClick()
            val button = compose.onNode(hasText("相机") or hasText("Camera"))
            button.assertIsDisplayed().assertIsEnabled()
            val files = compose.onNode(hasText("文件") or hasText("File"))
            val photos = compose.onNode(hasText("图片") or hasText("Image"))
            val top = { node: SemanticsNodeInteraction -> node.fetchSemanticsNode().boundsInRoot.top }
            assertTrue(top(files) < top(photos) && top(photos) < top(button))
            context.cacheDir.resolve(screenshot).outputStream().use { stream ->
                automation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            button.performClick()
        }
        val remove = hasContentDescription("移除图片") or hasContentDescription("Remove image")
        openCamera()
        tapCameraControl("shutter_button")
        tapCameraControl("cancel_button")
        waitUntil { cameraDirectory.list()?.none { it !in initialFiles } == true }
        compose.onNode(remove).assertDoesNotExist()

        openCamera()
        tapCameraControl("shutter_button")
        tapCameraControl("done_button")
        waitUntil { cameraDirectory.list()?.none { it !in initialFiles } == true }
        compose.waitUntil(10_000) { compose.onAllNodes(remove).fetchSemanticsNodes().size == 1 }
        compose.onNode(remove).assertIsDisplayed()
    }

    @Test
    fun multiplePickedImagesPreserveOrderAndRejectOverflowOrWrongSession() = runBlocking {
        withFilePreview { holder, _ ->
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val folder = java.io.File(context.cacheDir, "workspace-files/multi-pick-${UUID.randomUUID()}")
            folder.mkdirs()
            try {
                val files = (1..3).map { index -> java.io.File(folder, "image-$index.png").apply { writeBytes(tinyPng()) } }
                val uris = files.map { androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.workspace-files", it) }
                onMain { holder.prepareImages(uris.take(2), "android-demo") }
                waitUntil { !holder.preparingImages && holder.preparedImages.size == 2 }
                assertEquals(listOf("image-1.png", "image-2.png"), holder.preparedImages.map { it.outgoing.name })
                onMain { holder.prepareImages(uris, "android-demo") }
                assertEquals("image-selection-limit-exceeded", holder.platformError)
                assertEquals(2, holder.preparedImages.size)
                onMain { holder.prepareImages(uris.takeLast(1), "other-session") }
                assertEquals(2, holder.preparedImages.size)
                // 某张图片读取失败，仍应继续处理同批其余有效图片。
                onMain { holder.prepareImages(listOf(android.net.Uri.parse("content://missing/images/1"), uris.last()), "android-demo") }
                waitUntil { !holder.preparingImages && holder.preparedImages.size == 3 }
                assertEquals("image-3.png", holder.preparedImages.last().outgoing.name)
            } finally { folder.deleteRecursively() }
        }
    }

    @Test
    fun tappingAnImageOpensImagesFromOtherMessagesInTheSameConversation() = runBlocking {
        withFilePreview(showConversation = true) { holder, transport ->
            val png = tinyPng(200)
            for ((index, role) in listOf("user", "assistant").withIndex()) {
                val id = "gallery-$role"
                transport.receive("""{"kind":"event","sessionId":"android-demo","seq":${1300 + index},"time":${1300 + index},"event":{"type":"$role/message","turn":2,"step":1,"text":"image $role","images":[{"attachmentId":"$id","name":"$id.png","mediaType":"image/png","bytes":${png.size},"width":200,"height":200}]}}""")
            }
            waitUntil { holder.snapshot.conversation.flatMap { it.images }.any { it.attachmentId == "gallery-assistant" } }
            onMain { holder.updateVisibleAttachments(setOf("gallery-user", "gallery-assistant")) }
            for (role in listOf("user", "assistant")) {
                waitUntil("图片请求 gallery-$role") {
                    transport.payloadsOfType("attachment").any { it["attachmentId"]?.jsonPrimitive?.content == "gallery-$role" }
                }
                transport.receive("""{"kind":"attachment","sessionId":"android-demo","attachment":{"attachmentId":"gallery-$role","mediaType":"image/png","bytes":${png.size},"width":200,"height":200},"data":"${Base64.encodeToString(png, Base64.NO_WRAP)}"}""")
            }
            waitUntil { "gallery-assistant" in holder.attachmentThumbnails }
            val all = com.clarklevis.dsh.android.ui.mergeConversationGallery(emptyList(), holder.snapshot.conversation)
                .map { it.attachment.attachmentId }
            val index = all.indexOf("gallery-assistant")
            compose.onNodeWithTag("conversation-message-list")
                .performScrollToNode(hasContentDescription("gallery-assistant.png"))
            compose.onNodeWithContentDescription("gallery-assistant.png").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("conversation-image-preview").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("conversation-image-preview").assertIsDisplayed()
            compose.onNodeWithText("${index + 1} / ${all.size}").assertIsDisplayed()
            compose.onNodeWithTag("conversation-image-preview").performTouchInput { swipeRight() }
            compose.onNodeWithText("$index / ${all.size}").assertIsDisplayed()
            waitUntil { "gallery-user" in holder.attachmentThumbnails }
            compose.onNodeWithTag("conversation-image-download").assertIsEnabled()
            compose.onNodeWithContentDescription("关闭图片预览").performClick()
            compose.onNodeWithTag("conversation-image-preview").assertDoesNotExist()
        }
    }

    @Test
    fun galleryLoadsOnlyVisibleNeighborsAndKeepsThemOutsideTimelineWindow() = runBlocking {
        withFilePreview { holder, transport ->
            val all = (1..50).mapTo(mutableSetOf()) { "gallery-$it" }
            val visible = setOf("gallery-20", "gallery-21", "gallery-22")
            onMain {
                holder.updateGalleryAttachments("android-demo", all, visible)
                holder.updateVisibleAttachments(emptySet())
            }
            val png = tinyPng()
            for (id in visible) {
                waitUntil("相册请求 $id") {
                    transport.payloadsOfType("attachment").any { it["attachmentId"]?.jsonPrimitive?.content == id }
                }
                transport.receive("""{"kind":"attachment","sessionId":"android-demo","attachment":{"attachmentId":"$id","mediaType":"image/png","bytes":${png.size},"width":2,"height":2},"data":"${Base64.encodeToString(png, Base64.NO_WRAP)}"}""")
            }
            waitUntil { holder.attachmentThumbnails.keys.containsAll(visible) }
            assertEquals(visible, transport.payloadsOfType("attachment").map { it.getValue("attachmentId").jsonPrimitive.content }.toSet())
            onMain { holder.updateGalleryAttachments("android-demo", emptySet(), emptySet()) }
            assertTrue(holder.attachmentThumbnails.keys.none { it in visible })
        }
    }

    @Test
    fun previewAppearsBeforeDownloadAndBecomesCodeWithoutReopeningSheet() = runBlocking {
        withFilePreview { holder, transport ->
            onMain { holder.openWorkspaceFile(fileEntry(), "preview") }
            val request = requireNotNull(holder.workspaceFilePreviewRequest)
            compose.onNodeWithText("正在加载中").assertIsDisplayed()
            compose.onNodeWithText("0%").assertIsDisplayed()
            compose.onNodeWithTag("workspace-loading-logo").assertIsDisplayed()
            compose.onNodeWithTag("workspace-code-document").assertDoesNotExist()
            val loadingBounds = compose.onNodeWithTag("workspace-file-preview-sheet").fetchSemanticsNode().boundsInRoot
            completePreviewDownload(transport)
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("workspace-code-document").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("hello").assertIsDisplayed()
            assertEquals(request.id, holder.workspaceFilePreviewRequest?.id)
            assertEquals(loadingBounds, compose.onNodeWithTag("workspace-file-preview-sheet").fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("workspace-preview-loading").assertDoesNotExist()
            compose.onNodeWithContentDescription("关闭文件预览").performClick()
            compose.onNodeWithTag("workspace-file-preview-sheet").assertDoesNotExist()
            assertTrue(holder.workspaceFilePreviewRequest == null && holder.completedWorkspaceFile == null)
            assertEquals(0f, holder.workspaceFilePreviewProgress)
        }
    }

    @Test
    fun closingDuringResolveIgnoresLateResponsesAndAllowsReopen() = runBlocking {
        withFilePreview { holder, transport ->
            onMain { holder.openConversationFile(holder.gatewayLocalId, "android-demo", "a.txt") }
            waitUntil("transport.payloadsOfType(\"file-resolve\").isNotEmpty()") { transport.payloadsOfType("file-resolve").isNotEmpty() }
            val firstId = transport.payloadsOfType("file-resolve").last().getValue("requestId").jsonPrimitive.content
            compose.onNodeWithText("正在加载中").assertIsDisplayed()
            compose.onNodeWithContentDescription("关闭文件预览").performClick()
            compose.onNodeWithTag("workspace-file-preview-sheet").assertDoesNotExist()
            assertTrue(transport.payloadsOfType("file-download-open").isEmpty())
            onMain { holder.openConversationFile(holder.gatewayLocalId, "android-demo", "a.txt") }
            compose.onNodeWithText("0%").assertIsDisplayed()
            transport.receive(resolvedFile(firstId))
            waitUntil("transport.payloadsOfType(\"file-resolve\").size == 2") { transport.payloadsOfType("file-resolve").size == 2 }
            assertTrue(firstId != transport.payloadsOfType("file-resolve").last().getValue("requestId").jsonPrimitive.content)
            completePreviewDownload(transport)
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("workspace-code-document").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("hello").assertIsDisplayed()
        }
    }

    @Test
    fun closingDuringTransferCancelsReadsAndCacheHitStillUsesSamePreviewRequest() = runBlocking {
        withFilePreview { holder, transport ->
            onMain { holder.openWorkspaceFile(fileEntry(), "preview") }
            waitUntil("transport.payloadsOfType(\"file-resolve\").isNotEmpty()") { transport.payloadsOfType("file-resolve").isNotEmpty() }
            val requestId = transport.payloadsOfType("file-resolve").last().getValue("requestId").jsonPrimitive.content
            transport.receive(resolvedFile(requestId))
            waitUntil("transport.payloadsOfType(\"file-download-open\").isNotEmpty()") { transport.payloadsOfType("file-download-open").isNotEmpty() }
            transport.receive(openedFile("$requestId-download", "cancel-transfer"))
            waitUntil("transport.payloadsOfType(\"file-download-read\").isNotEmpty()") { transport.payloadsOfType("file-download-read").isNotEmpty() }
            transport.receive("""{"kind":"file-download-chunk","transferId":"cancel-transfer","offset":0,"data":"aGVs","eof":false}""")
            waitUntil("holder.workspaceFileDownloadProgress == 0.6f") { holder.workspaceFileDownloadProgress == 0.6f }
            compose.onNodeWithText("60%").assertIsDisplayed()
            assertEquals(0.6f, holder.workspaceFilePreviewProgress)
            compose.onNodeWithContentDescription("关闭文件预览").performClick()
            compose.onNodeWithTag("workspace-file-preview-sheet").assertDoesNotExist()
            waitUntil("transport.payloadsOfType(\"file-download-cancel\").isNotEmpty()") { transport.payloadsOfType("file-download-cancel").isNotEmpty() }
            val reads = transport.payloadsOfType("file-download-read").size
            transport.receive("""{"kind":"file-download-chunk","transferId":"cancel-transfer","offset":3,"data":"bG8=","eof":true,"sha256":"$HELLO_DIGEST"}""")
            compose.waitForIdle()
            assertTrue(holder.completedWorkspaceFile == null)
            assertEquals(reads, transport.payloadsOfType("file-download-read").size)
            compose.onNodeWithTag("workspace-file-preview-sheet").assertDoesNotExist()
            onMain { holder.openWorkspaceFile(fileEntry(), "preview") }
            waitUntil("transport.payloadsOfType(\"file-resolve\").size == 2") { transport.payloadsOfType("file-resolve").size == 2 }
            completePreviewDownload(transport)
            waitUntil("holder.completedWorkspaceFile != null") { holder.completedWorkspaceFile != null }
            compose.onNodeWithContentDescription("关闭文件预览").performClick()
            compose.onNodeWithTag("workspace-file-preview-sheet").assertDoesNotExist()
            val opens = transport.payloadsOfType("file-download-open").size
            val resolves = transport.payloadsOfType("file-resolve").size
            onMain { holder.openWorkspaceFile(fileEntry(), "preview") }
            val cachedRequest = requireNotNull(holder.workspaceFilePreviewRequest)
            compose.onNodeWithText("正在加载中").assertIsDisplayed()
            waitUntil("transport.payloadsOfType(\"file-resolve\").size > resolves") { transport.payloadsOfType("file-resolve").size > resolves }
            transport.receive(resolvedFile(transport.payloadsOfType("file-resolve").last().getValue("requestId").jsonPrimitive.content))
            waitUntil("holder.completedWorkspaceFile != null") { holder.completedWorkspaceFile != null }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("workspace-code-document").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(opens, transport.payloadsOfType("file-download-open").size)
            assertEquals(cachedRequest.id, holder.workspaceFilePreviewRequest?.id)
            assertEquals(1f, holder.workspaceFilePreviewProgress)
        }
    }

    @Test
    fun logoApngPreservesFramesTransparencyAndLoopTiming() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val data = resources.openRawResource(R.raw.whaleness_loading).use { it.readBytes() }
        val animation = decodeWorkspaceLoadingLogo(data)
        assertEquals(48, animation.frames.size)
        assertEquals(50, animation.frameMilliseconds)
        assertTrue(animation.frames.all { it.width == 192 && it.height == 192 })
        assertTrue(animation.frames.all { it.toPixelMap()[0, 0].alpha == 0f })
        val first = IntArray(192 * 192).also { animation.frames[0].readPixels(it) }
        val later = IntArray(192 * 192).also { animation.frames[12].readPixels(it) }
        assertTrue(!first.contentEquals(later))
        val corrupted = data.copyOf().also { it[100] = (it[100].toInt() xor 1).toByte() }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { decodeWorkspaceLoadingLogo(corrupted) }
    }

    @Test
    fun conversationApkPreviewWaitsForInstallButtonBeforeHandoff() = runBlocking {
        checkApkPreviewHandoff(fromWorkspace = false)
    }

    @Test
    fun workspaceApkPreviewAlsoWaitsForInstallButtonBeforeHandoff() = runBlocking {
        checkApkPreviewHandoff(fromWorkspace = true)
    }

    private suspend fun checkApkPreviewHandoff(fromWorkspace: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var launched: android.content.Intent? = null
        val monitor = object : android.app.Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: android.content.Intent): android.app.Instrumentation.ActivityResult? {
                if (intent.action == android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES ||
                    intent.type == "application/vnd.android.package-archive") {
                    launched = intent
                    // 拦截系统交接，不安装测试文件，也不更改设备授权。
                    return android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null)
                }
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            withFilePreview { holder, transport ->
                onMain {
                    if (fromWorkspace) holder.openWorkspaceFile(GatewayDirectoryItem(
                        name = "app-debug.APK", path = "app-debug.APK", kind = "file", bytes = 5
                    ), "preview")
                    else holder.openConversationFile(holder.gatewayLocalId, "android-demo", "app-debug.APK")
                }
                completePreviewDownload(transport, "app-debug.APK", "application/octet-stream")
                compose.onNodeWithTag("workspace-apk-install").assertIsDisplayed()
                assertTrue("打开 APK 预览不能自动跳转", launched == null)
                compose.onNodeWithTag("workspace-file-preview-sheet").assertIsDisplayed()
                compose.onNodeWithTag("workspace-apk-install").performClick()
                compose.waitUntil(10_000) { launched != null }
                assertTrue(holder.completedWorkspaceFile != null)
                val intent = requireNotNull(launched)
                if (intent.action == android.content.Intent.ACTION_VIEW) {
                    assertEquals("application/vnd.android.package-archive", intent.type)
                    // 交给安装器的预览文件必须可读。
                    instrumentation.targetContext.contentResolver.openInputStream(intent.data!!)!!.use {
                        assertEquals("hello", it.bufferedReader().readText())
                    }
                } else {
                    assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
                    assertEquals("package:${instrumentation.targetContext.packageName}", intent.data.toString())
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun pluginToggleConfirmsAfterReconnectAndBlocksDisabledGateway() = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "plugin-test-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        suspend fun connect(attempt: Int) {
            waitUntil("第 $attempt 次连接") { transport.specs.size >= attempt }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["plugin-management-v1"]}""")
            waitUntil("网关握手") { holder.gatewayState.connection.name == "CONNECTED" }
        }
        suspend fun catalog(number: Int, enabled: Boolean, gatewayEnabled: Boolean) {
            waitUntil("刷新插件目录 $number") { transport.payloadsOfType("plugin-catalog").size >= number }
            val id = transport.payloadsOfType("plugin-catalog").last().getValue("requestId").jsonPrimitive.content
            transport.receive("""{"kind":"plugin-catalog","requestId":"$id","managementAvailable":true,"bundles":[
                {"name":"dsh-plugin-mobile-gateway","enabled":$gatewayEnabled},{"name":"review","enabled":$enabled}]}""")
            waitUntil("收到插件状态") { !holder.pluginsLoading && holder.pluginCatalog?.bundles?.lastOrNull()?.enabled == enabled }
        }
        try {
            connect(1)
            onMain { holder.refreshPlugins() }
            catalog(1, enabled = false, gatewayEnabled = true)
            onMain { holder.setPluginEnabled("review", true) }
            waitUntil("发送开关") { "plugin-bundle-set-enabled" in transport.sentTypes }
            transport.remoteClose()
            waitUntil("开关结果待确认") { holder.pluginNotice != null }
            connect(2)
            catalog(2, enabled = true, gatewayEnabled = false)
            waitUntil("核对目录后清除断线提示") { holder.pluginNotice == null }
            onMain { holder.setPluginEnabled("review", false) }
            waitUntil("未授权提示") { holder.pluginNotice?.contains("DS Bot") == true }
            assertEquals(1, transport.sentTypes.count { it == "plugin-bundle-set-enabled" })
            assertEquals(null, holder.pluginPendingName)
        } finally {
            onMain { holder.close() }
        }
    }

    @Test
    fun delayedSpeechSubscriptionSurvivesComposerReentryWithoutReconnectAlert() = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "speech-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        val voice = holder.voiceInput
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["speech-input-v1"]}""")
            waitUntil { transport.sentTypes.containsAll(listOf("speech-catalog", "speech-subscribe")) }
            val id = transport.payloadsOfType("speech-subscribe").single().getValue("requestId").jsonPrimitive.content
            onMain {
                repeat(8) {
                    voice.leave()
                    voice.open("conversation-$it", "")
                }
            }
            // 模拟旧版调用方重复请求，拒绝事件也只能交给语音模块。
            val duplicate = com.clarklevis.dsh.shared.facade.SharedVoiceInputStore()
                .connectionChanged(true, true).requests.single { it.requestType == "speech-subscribe" }
            assertTrue(!graph.gatewayRuntime.sendRequest(duplicate.copy(
                lanePolicy = com.clarklevis.dsh.shared.gateway.GatewayRequestLanePolicy.REJECT_IF_BUSY)))
            transport.receive("""{"kind":"speech-subscribed","requestId":"$id"}""")
            transport.receive("""{"kind":"speech-state","requestId":"$id","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
            waitUntil { voice.state.ready }
            assertEquals(1, transport.payloadsOfType("speech-subscribe").size)
            assertEquals(null, holder.platformError)
            assertEquals("CONNECTED", holder.gatewayState.connection.name)
        } finally { onMain { holder.close() } }
    }

    @Test
    fun voiceReleaseSendsOnce() = verifyVoiceRelease(edit = false)

    @Test
    fun voiceSideSwipeEditsDraft() = verifyVoiceRelease(edit = true)

    @Test
    fun workspaceLongVoiceHandoff() = verifyVoiceRelease(edit = false, longText = true)

    private fun verifyVoiceRelease(edit: Boolean, longText: Boolean = false) = runBlocking<Unit> {
        withFilePreview(showConversation = true, systemCamera = true, historyFormat = 3, speechInput = true) { holder, transport ->
            val sampleText = "来体验一下更丝滑流畅的语音录入吧。"
            val finalText = if (edit) "松手发送" else sampleText.repeat(if (longText) 4 else 1)
            if (!edit) {
                waitUntil { transport.payloadsOfType("history").isNotEmpty() }
                transport.receive("""{"kind":"history","sessionId":"android-demo","historyFormatVersion":3,"events":[{"type":"user/message","seq":1,"time":101,"data":{"content":[{"type":"text","text":"$sampleText"}]}}],"hasMore":false,"bytes":0}""")
                waitUntil { holder.snapshot.conversation.any { it.text == sampleText } }
            }
            suspend fun capture(name: String) {
                compose.waitForIdle()
                delay(180)
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                instrumentation.targetContext.cacheDir.resolve("$name.png").outputStream().use { stream ->
                    instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
            }
            compose.waitForIdle()
            val voice = holder.voiceInput
            val shared = holder.voiceStore
            waitUntil { transport.payloadsOfType("speech-catalog").isNotEmpty() }
            val catalog = transport.payloadsOfType("speech-catalog").single().getValue("requestId").jsonPrimitive.content
            transport.receive("""{"kind":"speech-catalog","requestId":"$catalog","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""")
            waitUntil { voice.state.ready }
            val token = compose.runOnIdle {
                shared.setVoiceMode(true)
                val id = shared.press(1000).effects.first { it.action == "permission" }.recordingId
                shared.permissionResult(id, true, 1001)
                shared.captureStarted(id, 1002)
                shared.level(id, 0.1f, 2400)
                shared.tick(2400)
                val pcm = Base64.encodeToString(ByteArray(48000), Base64.NO_WRAP)
                val preview = shared.previewCaptured(id, pcm).requests.single().correlationId
                val sample = if (!edit) finalText.dropLast(1) else "这里是录音过程中刚刚识别出来的文字。".repeat(5)
                voice.accept("""{"kind":"speech-transcript","requestId":"$preview","text":"$sample"}""")
                assertEquals(sample, voice.state.liveTranscript)
                id
            }
            compose.onNodeWithTag("voice-live-transcript").assertIsDisplayed()
            compose.onNodeWithText("2:00", substring = true, useUnmergedTree = true).assertDoesNotExist()
            compose.mainClock.advanceTimeBy(if (longText) 3800 else 1500)
            capture(if (edit) "voice-ui" else "voice-send-preview")
            assertTrue(transport.payloadsOfType("message").isEmpty())
            compose.runOnIdle {
                if (edit) voice.move(90f, 0f)
                shared.release(2500)
                shared.captureFinished(token, Base64.encodeToString(ByteArray(48000), Base64.NO_WRAP), 2501)
                voice.draftChanged("")
            }
            compose.runOnIdle {
                repeat(2) { voice.accept("""{"kind":"speech-transcript","requestId":"$token","text":"  $finalText  "}""") }
            }
            if (edit) {
                compose.onNodeWithTag("voice-live-transcript").assertDoesNotExist()
                compose.runOnIdle {
                    assertEquals("松手发送", holder.composerText)
                    assertTrue(transport.payloadsOfType("message").isEmpty())
                }
                compose.onNode(hasSetTextAction() and hasText("松手发送")).assertIsFocused()
                compose.onNodeWithTag("composer-action").performClick()
            }
            waitUntil("确认发送语音草稿") { transport.payloadsOfType("message").isNotEmpty() }
            val message = transport.payloadsOfType("message").single()
            assertEquals(finalText, message.getValue("text").jsonPrimitive.content)
            assertEquals("android-demo", message.getValue("sessionId").jsonPrimitive.content)
            if (!edit) {
                compose.onNodeWithTag("composer-voice-hold").assertIsDisplayed()
                val request = message.getValue("requestId").jsonPrimitive.content
                transport.receive("""{"kind":"sent","sessionId":"android-demo","requestId":"$request"}""")
                delay(650)
                val window = compose.onNodeWithTag("voice-live-window")
                window.assertIsDisplayed()
                val source = window.fetchSemanticsNode().boundsInRoot.center
                capture("voice-send-waiting")
                compose.mainClock.autoAdvance = false
                try {
                    transport.receive("""{"kind":"event","sessionId":"android-demo","seq":2,"time":102,"event":{"type":"user/message","text":"$finalText","source":"user"}}""")
                    waitUntil { holder.snapshot.conversation.count { it.text == finalText } == (if (longText) 1 else 2) }
                    compose.waitUntil(5000) {
                        compose.mainClock.advanceTimeByFrame()
                        compose.onAllNodesWithTag("user-text-bubble", useUnmergedTree = true).fetchSemanticsNodes().size == 2
                    }
                    repeat(7) {
                        compose.mainClock.advanceTimeByFrame()
                        compose.waitForIdle()
                    }
                    capture("voice-send-moving")
                    assertTrue((window.fetchSemanticsNode().boundsInRoot.center - source).getDistance() > 1f)
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                compose.mainClock.advanceTimeBy(600)
                window.assertDoesNotExist()
                compose.onNodeWithTag("composer-voice-hold").assertIsDisplayed()
                capture("voice-send-sent")
                // 不再切换输入模式，直接开始第二条。若被拒绝，应显示仍然可编辑的正文。
                compose.runOnIdle {
                    val next = shared.press(4000).effects.single { it.action == "permission" }.recordingId
                    shared.permissionResult(next, true, 4001)
                    shared.captureStarted(next, 4002)
                    shared.release(4900)
                    shared.captureFinished(next, Base64.encodeToString(ByteArray(16000), Base64.NO_WRAP), 5100)
                    voice.accept("""{"kind":"speech-transcript","requestId":"$next","text":"第二条语音"}""")
                }
                waitUntil { transport.payloadsOfType("message").size == 2 }
                val second = transport.payloadsOfType("message").last()
                assertEquals("第二条语音", second.getValue("text").jsonPrimitive.content)
                val id = second.getValue("requestId").jsonPrimitive.content
                transport.receive("""{"kind":"error","requestType":"message","requestId":"$id","sessionId":"android-demo","message":"发送失败"}""")
                waitUntil { !holder.messageSubmissionPending }
                compose.runOnIdle {
                    assertTrue(!voice.state.voiceMode)
                    assertEquals("第二条语音", holder.composerText)
                }
            }
        }
    }

    @Test
    fun openDraftTracksAutomaticTitleWithoutRefreshingSessionList() = runBlocking<Unit> {
        withFilePreview(showConversation = true, systemCamera = true, historyFormat = 4) { holder, transport ->
            waitUntil { transport.payloadsOfType("history").isNotEmpty() }
            transport.receive("""{"kind":"history","sessionId":"android-demo","historyFormatVersion":4,"events":[],"hasMore":false,"bytes":0}""")
            fun assertTitle(text: String) {
                compose.waitUntil(10_000) {
                    compose.onAllNodes(hasTestTag("conversation-title-text") and hasText(text),
                        useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
                assertEquals("android-demo", holder.snapshot.selectedSessionId)
            }
            transport.receive("""{"kind":"event","sessionId":"android-demo","seq":1,"time":1,"event":{"type":"user/message","text":"生成标题"}}""")
            transport.receive("""{"kind":"event","sessionId":"android-demo","seq":2,"time":2,"event":{"type":"session/title","title":"自动标题","source":{"kind":"fallback"}}}""")
            assertTitle("自动标题")
            transport.receive("""{"kind":"session-title-changed","sessionId":"android-demo","title":"新标题","seq":5}""")
            assertTitle("新标题")
            transport.receive("""{"kind":"session-renamed","sessionId":"android-demo","title":"旧回执","seq":4}""")
            transport.receive("""{"kind":"session-title-changed","sessionId":"other","title":"其他标题","seq":6}""")
            waitUntil { holder.snapshot.sessions.any { it.title == "其他标题" } }
            assertTitle("新标题")
        }
    }

    @Test
    fun forkFromReplyOpensOnlyReturnedSession() = runBlocking<Unit> {
        withFilePreview(showConversation = true, systemCamera = true, historyFormat = 4) { holder, transport ->
            waitUntil { transport.payloadsOfType("history").isNotEmpty() }
            transport.receive("""{"kind":"history","sessionId":"android-demo","historyFormatVersion":4,"events":[
                {"type":"user/message","seq":1,"time":1,"data":{"content":[{"type":"text","text":"测试分支"}],"source":{"kind":"user"}}},
                {"type":"assistant/message","seq":3,"time":3,"data":{"turn":1,"step":1,"message":{"content":[{"type":"text","text":"这是一段用于检查大字号和横竖屏下操作栏位置的长回复。测试从该回复创建分支，保留原始会话并自动切换到新会话。"}]}}},
                {"type":"session/end-seed","seq":4,"time":4,"data":{"inherited":true}}
            ],"hasMore":false,"bytes":512}""")
            val tag = "message-fork-android-demo-3"
            compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            val button = compose.onNodeWithTag(tag)
            compose.onNodeWithTag("inherited-history-boundary").assertIsDisplayed()
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.targetContext.cacheDir.resolve("fork-ui.png").outputStream().use { stream ->
                instrumentation.uiAutomation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            button.assertIsDisplayed().performClick()
            button.performClick()
            waitUntil { transport.payloadsOfType("fork").isNotEmpty() }
            val payload = transport.payloadsOfType("fork").single()
            assertEquals("3", payload.getValue("atSeq").jsonPrimitive.content)
            assertEquals("4", payload.getValue("historyFormatVersion").jsonPrimitive.content)
            transport.receive("""{"kind":"error","requestType":"fork","code":"session/fork-unavailable"}""")
            waitUntil { holder.platformError != null }
            assertEquals("android-demo", holder.snapshot.selectedSessionId)
            onMain { holder.clearPlatformError() }
            button.performClick()
            waitUntil { transport.payloadsOfType("fork").size == 2 }
            transport.receive("""{"kind":"fork","sessionId":"new-child"}""")
            waitUntil { holder.snapshot.selectedSessionId == "new-child" }
            waitUntil { transport.payloadsOfType("session-rename").isNotEmpty() }
            assertEquals("new-child", transport.payloadsOfType("session-rename").single().getValue("sessionId").jsonPrimitive.content)
        }
    }

    private suspend fun withFilePreview(
        showConversation: Boolean = false,
        systemCamera: Boolean = false,
        historyFormat: Int? = null,
        speechInput: Boolean = false,
        block: suspend (AndroidSharedStateHolder, FakeTransport) -> Unit
    ) {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock,
            gatewayLocalId = "preview-test-${UUID.randomUUID()}"
        )
        val holder = graph.stateHolder
        try {
            waitUntil("transport.specs.isNotEmpty()") { transport.specs.isNotEmpty() }
            transport.open()
            val imagesCapability = if (systemCamera) ",\"images\"" else ""
            val speech = if (speechInput) ",\"speech-input-v1\"" else ""
            val format = historyFormat?.let { ",\"historyFormatVersion\":$it" }.orEmpty()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3$format,"capabilities":["file-downloads","file-references-v1"$imagesCapability$speech]}""")
            waitUntil("holder.gatewayState.connection.name == \"CONNECTED\"") { holder.gatewayState.connection.name == "CONNECTED" }
            if (systemCamera) {
                // 普通会话用于拍照，默认预览样例里的待回答问题会替换输入框。
                transport.receive("""{"kind":"sessions","items":[{"sessionId":"android-demo","updatedAt":2,"running":false,"blank":false}]}""")
                waitUntil { holder.snapshot.sessions.any { it.id == "android-demo" } }
                onMain { holder.selectSession("android-demo") }
            } else {
                onMain { holder.loadFixture() }
            }
            waitUntil("holder.snapshot.selectedSessionId == \"android-demo\"") { holder.snapshot.selectedSessionId == "android-demo" }
            val cameraAppearance = if (systemCamera) {
                val preferences = graph.application.getSharedPreferences("composer-camera-ui-test", android.content.Context.MODE_PRIVATE)
                AppearanceSettings(preferences).apply { selectFontScale(1.5f) }
            } else null
            compose.setContent {
                if (showConversation) DshTheme(appearance = cameraAppearance ?: rememberAppearanceSettings()) {
                    val takePhoto = if (systemCamera) rememberComposerCamera(holder) else ({})
                    ConversationScreen(holder, onPickImage = {}, onBack = {}, onTakePhoto = takePhoto)
                }
                else MaterialTheme { WorkspaceFilePreviewHost(holder) }
            }
            try {
                block(holder, transport)
            } catch (failure: Throwable) {
                throw AssertionError("预览状态：${holder.workspaceFilePreviewRequest}, opening=${holder.conversationFileIsOpening}, progress=${holder.workspaceFileDownloadProgress}, error=${holder.platformError}; 请求：${transport.sentTypes}", failure)
            }
        } finally {
            onMain { holder.close() }
            Locale.setDefault(originalLocale)
        }
    }

    private fun fileEntry() = GatewayDirectoryItem(name = "a.txt", path = "a.txt", kind = "file", bytes = 5)
    private fun resolvedFile(requestId: String, path: String = "a.txt", mime: String = "text/plain") =
        """{"kind":"file-resolved","requestId":"$requestId","sessionId":"android-demo","path":"$path","name":"$path","mediaType":"$mime","size":5,"modifiedAt":10.5}"""
    private fun openedFile(requestId: String, transferId: String, path: String = "a.txt", mime: String = "text/plain") =
        """{"kind":"file-download-opened","requestId":"$requestId","transferId":"$transferId","sessionId":"android-demo","path":"$path","name":"$path","mediaType":"$mime","size":5,"chunkBytes":100}"""

    private suspend fun completePreviewDownload(transport: FakeTransport, path: String = "a.txt", mime: String = "text/plain") {
        waitUntil("transport.payloadsOfType(\"file-resolve\").isNotEmpty()") { transport.payloadsOfType("file-resolve").isNotEmpty() }
        val requestId = transport.payloadsOfType("file-resolve").last().getValue("requestId").jsonPrimitive.content
        transport.receive(resolvedFile(requestId, path, mime))
        waitUntil("transport.payloadsOfType(\"file-download-open\").any { it.getValue(\"requestId\").jsonPrimitive.content == \"$requestId-download\" }") { transport.payloadsOfType("file-download-open").any { it.getValue("requestId").jsonPrimitive.content == "$requestId-download" } }
        val transferId = UUID.randomUUID().toString()
        transport.receive(openedFile("$requestId-download", transferId, path, mime))
        waitUntil("transport.payloadsOfType(\"file-download-read\").any { it.getValue(\"transferId\").jsonPrimitive.content == transferId }") { transport.payloadsOfType("file-download-read").any { it.getValue("transferId").jsonPrimitive.content == transferId } }
        transport.receive("""{"kind":"file-download-chunk","transferId":"$transferId","offset":0,"data":"aGVsbG8=","eof":true,"sha256":"$HELLO_DIGEST"}""")
        waitUntil("transport.payloadsOfType(\"file-resolve\").any { it.getValue(\"requestId\").jsonPrimitive.content == \"$transferId-verify\" }") { transport.payloadsOfType("file-resolve").any { it.getValue("requestId").jsonPrimitive.content == "$transferId-verify" } }
        transport.receive(resolvedFile("$transferId-verify", path, mime))
    }

    private companion object {
        const val HELLO_DIGEST = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    }

    @Test
    fun runningComposerKeepsCircularBackgroundBeforeAndAfterStopRequest() = runBlocking<Unit> {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport,
            preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials,
            attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork,
            clockOverride = FakeClock
        )
        val holder = graph.stateHolder
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["session-cancel"]}""")
            waitUntil { holder.gatewayState.connection.name == "CONNECTED" }
            transport.receive(
                """{"kind":"sessions","items":[{
                    "sessionId":"stop-button","updatedAt":1,"running":true,"blank":false
                }]}"""
            )
            waitUntil("运行中的会话已载入") { holder.snapshot.sessions.any { it.id == "stop-button" } }
            onMain { holder.selectSession("stop-button") }
            waitUntil("运行中的会话显示停止按钮") { holder.showsSessionStopButton }
            compose.setContent {
                DshTheme { ConversationScreen(holder, onPickImage = {}, onBack = {}) }
            }
            val action = compose.onNodeWithTag("composer-action")
            val input = compose.onNodeWithTag("composer-input")
            input.assertIsNotFocused()
            action.assertIsDisplayed()
            assertTrue("收起时停止按钮不能覆盖文字输入区",
                input.fetchSemanticsNode().boundsInRoot.right < action.fetchSemanticsNode().boundsInRoot.left)
            val compactScreenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            graph.application.cacheDir.resolve("composer-compact-stop.png").outputStream().use {
                compactScreenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            compactScreenshot.recycle()
            for (pending in listOf(false, true)) {
                if (pending) {
                    action.performClick()
                    waitUntil { !holder.canCancelSelectedSession }
                    action.assertIsNotEnabled()
                } else {
                    action.assertIsEnabled()
                }
                val image = action.captureToImage()
                val pixels = image.toPixelMap()
                for (x in listOf(1, image.width - 2)) {
                    for (y in listOf(1, image.height - 2)) {
                        val corner = pixels[x, y]
                        assertTrue("停止按钮四角不能出现蓝色方形背景，pending=$pending", corner.blue - corner.red < 0.1f)
                    }
                }
                val edge = pixels[image.width / 2, image.height / 8]
                assertTrue("圆形内部应保留蓝色背景", edge.blue - edge.red > 0.2f)
                val output = graph.application.cacheDir.resolve("composer-stop-$pending.png")
                output.outputStream().use {
                    image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            assertEquals(1, transport.payloadsOfType("session-cancel").size)
            assertEquals("stop-button", transport.payloadsOfType("session-cancel").single().getValue("sessionId").jsonPrimitive.content)
            transport.receive("""{"kind":"sessions","items":[{"sessionId":"stop-button","updatedAt":2,"running":false,"blank":false}]}""")
            waitUntil { !holder.showsSessionStopButton }
            action.assertIsNotDisplayed()
            input.assertIsNotFocused()
        } finally {
            onMain { holder.close() }
        }
    }

    @Test
    fun queueRoundTripKeepsDraftUntilAckAndEditResubmitsThenSteers() = runBlocking {
        val transport = FakeTransport()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport, preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials, attachmentCacheOverride = FakeCache(),
            networkMonitorOverride = FakeNetwork, clockOverride = FakeClock
        )
        val holder = graph.stateHolder
        try {
            waitUntil { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"capabilities":["queue-control","session-cancel"]}""")
            waitUntil { holder.gatewayState.connection.name == "CONNECTED" }
            onMain { holder.loadFixture() }
            waitUntil { holder.snapshot.selectedSessionId == "android-demo" }
            onMain { holder.messageDraft = "queue-original"; holder.sendMessage() }
            waitUntil { transport.sentTypes.contains("message") }
            assertEquals("queue-original", holder.messageDraft)
            assertTrue(!holder.canSend)
            assertEquals("queue", transport.payloadsOfType("message").last().getValue("mode").jsonPrimitive.content)
            transport.receive("""{"kind":"sent","sessionId":"android-demo","mode":"queue"}""")
            transport.receive("""{"kind":"session-queue","sessionId":"android-demo","items":[{"id":"q1","placement":"queued","message":{"id":"m1","content":[{"type":"text","text":"queue-original"}]}}]}""")
            waitUntil { holder.messageDraft.isEmpty() && holder.selectedQueueItems.size == 1 }
            onMain { holder.updateQueuedMessage("q1", "edit") }
            waitUntil { transport.payloadsOfType("queue-update").isNotEmpty() }
            assertEquals("remove", transport.payloadsOfType("queue-update").last().getValue("action").jsonPrimitive.content)
            onMain { holder.messageDraft = "existing-draft" }
            transport.receive("""{"kind":"queue-item-updated","sessionId":"android-demo","itemId":"q1","action":"remove","accepted":true}""")
            waitUntil { holder.messageDraft == "existing-draft\n\nqueue-original" }
            assertTrue(holder.selectedQueueItems.isEmpty())
            onMain { holder.messageDraft = "queue-edited"; holder.sendMessage() }
            waitUntil { transport.payloadsOfType("message").size == 2 }
            assertEquals("queue-edited", transport.payloadsOfType("message").last().getValue("text").jsonPrimitive.content)
            transport.receive("""{"kind":"sent","sessionId":"android-demo","mode":"queue"}""")
            transport.receive("""{"kind":"session-queue","sessionId":"android-demo","items":[{"id":"q2","placement":"queued","message":{"id":"m2","content":[{"type":"text","text":"queue-edited"}]}}]}""")
            waitUntil { holder.messageDraft.isEmpty() && holder.selectedQueueItems.firstOrNull()?.id == "q2" }
            onMain { holder.updateQueuedMessage("q2", "steer") }
            waitUntil { transport.payloadsOfType("queue-update").size == 2 }
            assertEquals("steer", transport.payloadsOfType("queue-update").last().getValue("action").jsonPrimitive.content)
            transport.receive("""{"kind":"queue-item-updated","sessionId":"android-demo","itemId":"q2","action":"steer","accepted":true}""")
            waitUntil { holder.selectedQueueItems.isEmpty() }
        } finally { onMain { holder.close() } }
    }

    @Test
    fun injectedProductGraphRunsRuntimeHolderProjectionHistoryAndVisibleAttachment() = runBlocking {
        val transport = FakeTransport()
        val cache = FakeCache()
        val decoderThreads = mutableListOf<Thread>()
        val graph = AndroidAppGraph(
            application = ApplicationProvider.getApplicationContext<Application>(),
            transportOverride = transport,
            preferencesOverride = FakePreferences(),
            credentialStoreOverride = FakeCredentials,
            attachmentCacheOverride = cache,
            gatewayLocalId = "history-window-${UUID.randomUUID()}",
            networkMonitorOverride = FakeNetwork,
            clockOverride = FakeClock,
            frameDecoderOverride = { raw ->
                synchronized(decoderThreads) { decoderThreads += Thread.currentThread() }
                GatewayWireDecoder.decode(raw)
            }
        )
        val holder = graph.stateHolder
        try {
            waitUntil("传输初始化") { transport.specs.isNotEmpty() }
            transport.open()
            transport.receive("""{"kind":"hello","authenticated":true,"protocol":3,"historyFormatVersion":1}""")
            waitUntil("连接完成") { holder.gatewayState.connection.name == "CONNECTED" }
            transport.receive("""{"kind":"pong","message":"${"x".repeat(1_000_000)}"}""")
            waitUntil("大帧在后台解码") { synchronized(decoderThreads) { decoderThreads.size >= 2 } }
            assertTrue(synchronized(decoderThreads) { decoderThreads.all { it !== Looper.getMainLooper().thread } })

            onMain { holder.loadFixture() }
            val historyBefore = transport.sentTypes.count { it == "history" }
            onMain { holder.selectSession("android-demo") }
            waitUntil("首屏历史请求") { transport.sentTypes.count { it == "history" } > historyBefore }
            val initialHistoryRequest = transport.payloadsOfType("history").last()
            assertEquals(60, initialHistoryRequest.getValue("maxMessages").jsonPrimitive.int)
            assertEquals(4 * 1_024 * 1_024, initialHistoryRequest.getValue("maxBytes").jsonPrimitive.int)
            assertEquals("conversation", initialHistoryRequest.getValue("view").jsonPrimitive.content)
            transport.receive(
                """{"kind":"history","sessionId":"android-demo","historyFormatVersion":1,"events":[{"type":"user/message","seq":1,"time":1,"data":{"content":[{"type":"text","text":"product-history"}],"source":{"kind":"user"}}}],"hasMore":true,"nextBeforeSeq":0,"bytes":64}"""
            )
            waitUntil("首屏正文完成投影") { holder.snapshot.conversation.any { it.text == "product-history" } }
            delay(100)
            assertEquals(historyBefore + 1, transport.sentTypes.count { it == "history" })

            onMain { holder.loadOlderHistory() }
            waitUntil("较早历史请求") { transport.sentTypes.count { it == "history" } == historyBefore + 2 }
            val olderHistoryRequest = transport.payloadsOfType("history").last()
            assertEquals(1, olderHistoryRequest.getValue("beforeSeq").jsonPrimitive.int)
            assertEquals(120, olderHistoryRequest.getValue("maxMessages").jsonPrimitive.int)
            assertEquals("conversation", olderHistoryRequest.getValue("view").jsonPrimitive.content)
            transport.receive(
                """{"kind":"history","sessionId":"android-demo","historyFormatVersion":1,"events":[],"hasMore":false,"bytes":0}"""
            )
            waitUntil("较早历史请求结束") { !holder.snapshot.selectedHistoryIsLoading }

            assertTrue(graph.gatewayRuntime.requestHistory("android-demo"))
            waitUntil("主动历史刷新请求") { transport.sentTypes.count { it == "history" } >= historyBefore + 3 }
            transport.receive(
                """{"kind":"error","requestType":"history","sessionId":"android-demo","code":"synthetic"}"""
            )
            waitUntil("历史错误反馈") { holder.platformError?.startsWith("history:") == true }
            val beforeRetry = transport.sentTypes.count { it == "history" }
            assertTrue(graph.gatewayRuntime.requestHistory("android-demo"))
            waitUntil("历史错误后重试") { transport.sentTypes.count { it == "history" } > beforeRetry }

            val chunks = List(1_200) { "长" }
            chunks.forEachIndexed { index, text ->
                transport.receive(
                    """{"kind":"event","sessionId":"android-demo","seq":${index + 2},"time":${index + 2},"event":{"type":"assistant/chunk","turn":2,"step":1,"chunkType":"text-delta","text":"$text"}}"""
                )
            }
            val finalText = chunks.joinToString("")
            transport.receive(
                """{"kind":"event","sessionId":"android-demo","seq":1202,"time":1202,"event":{"type":"assistant/message","turn":2,"step":1,"text":"$finalText"}}"""
            )
            waitUntil("1200个增量归并为最终回复") {
                holder.snapshot.conversation.any { it.text == finalText && it.epochSeconds == 1202.0 }
            }
            // 最终回复沿用流式行ID以保持布局稳定，按最终事件水位及唯一正文验收。
            val finalReply = holder.snapshot.conversation.single { it.text == finalText }
            assertEquals(1202.0, finalReply.epochSeconds, 0.0)
            assertTrue(finalReply.id.startsWith("stream-"))

            val png = tinyPng()
            transport.receive(
                """{"kind":"event","sessionId":"android-demo","seq":1300,"time":1300,"event":{"type":"assistant/message","turn":2,"step":1,"text":"image","images":[{"attachmentId":"same-id","mediaType":"image/png","bytes":${png.size},"width":2,"height":2}]}}"""
            )
            waitUntil("带图片的消息投影") { holder.snapshot.conversation.any { item -> item.images.any { it.attachmentId == "same-id" } } }
            onMain { holder.updateVisibleAttachments(setOf("same-id")) }
            waitUntil("可见图片请求") { transport.sentTypes.lastOrNull() == "attachment" }
            transport.receive(
                """{"kind":"attachment","sessionId":"android-demo","attachment":{"attachmentId":"same-id","mediaType":"image/png","bytes":${png.size},"width":2,"height":2},"data":"${Base64.encodeToString(png, Base64.NO_WRAP)}"}"""
            )
            waitUntil("可见图片解码完成") { holder.attachmentStates["same-id"] == AttachmentLoadState.LOADED }
            assertTrue("same-id" in holder.attachmentThumbnails)
            assertTrue(gatewayAttachmentCacheKey("android-demo", "same-id") in cache.values)
        } finally {
            onMain { holder.close() }
        }
    }

    private suspend fun waitUntil(description: String = "状态更新", predicate: () -> Boolean) {
        try {
            withTimeout(5_000) {
                while (!predicate()) delay(20)
            }
        } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("等待超时：$description", failure)
        }
    }

    private fun onMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun tinyPng(size: Int = 2): ByteArray {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    private class FakeTransport : GatewayTransport {
        private val mutableState = MutableStateFlow<GatewayTransportState>(GatewayTransportState.Closed())
        private val mutableEvents = MutableSharedFlow<GatewayTransportEvent>(extraBufferCapacity = 2_048)
        val specs = mutableListOf<GatewayConnectionSpec>()
        private val payloads = mutableListOf<String>()
        val sentTypes: List<String>
            get() = synchronized(payloads) {
                payloads.map { Json.parseToJsonElement(it).jsonObject.getValue("type").jsonPrimitive.content }
            }
        fun payloadsOfType(type: String) = synchronized(payloads) {
            payloads.map { Json.parseToJsonElement(it).jsonObject }
                .filter { it.getValue("type").jsonPrimitive.content == type }
        }
        override val state: StateFlow<GatewayTransportState> = mutableState
        override val events: Flow<GatewayTransportEvent> = mutableEvents

        override suspend fun open(spec: GatewayConnectionSpec) {
            synchronized(specs) { specs += spec }
            emit(GatewayTransportState.Opening(spec.generation))
        }

        override suspend fun send(text: String) {
            synchronized(payloads) { payloads += text }
        }

        override suspend fun close() {
            emit(GatewayTransportState.Closed(specs.lastOrNull()?.generation ?: 0))
        }

        fun open() = emit(GatewayTransportState.Open(specs.last().generation))

        // 与 OkHttpGatewayTransport 收到远端 1001 时的事件一致。
        fun remoteClose() = emit(GatewayTransportState.Failed(
            generation = specs.last().generation, closeCode = 1001,
            reason = "websocket-failure", recoverable = true
        ))

        fun receive(json: String) {
            check(
                mutableEvents.tryEmit(
                    GatewayTransportEvent.Frame(
                        GatewayTransportFrame(specs.last().generation, json, json.toByteArray().size)
                    )
                )
            )
        }

        private fun emit(value: GatewayTransportState) {
            mutableState.value = value
            check(mutableEvents.tryEmit(GatewayTransportEvent.State(value)))
        }
    }

    private class FakePreferences : GatewayPreferences {
        private val value = MutableStateFlow(
            GatewayPreferencesSnapshot(endpoint = "wss://gateway.example/ws/mobile")
        )
        override val snapshots: Flow<GatewayPreferencesSnapshot> = value
        override suspend fun load(): GatewayPreferencesSnapshot = value.value
        override suspend fun update(snapshot: GatewayPreferencesSnapshot) {
            value.value = snapshot
        }
    }

    private object FakeCredentials : GatewayCredentialStore {
        override suspend fun loadOrCreateDeviceId(): String = "device"
        override suspend fun loadToken(endpoint: String): String = "token"
        override suspend fun saveToken(endpoint: String, token: String) = Unit
        override suspend fun deleteToken(endpoint: String) = Unit
    }

    private class FakeCache : GatewayAttachmentCache {
        val values = mutableMapOf<String, ByteArray>()
        override suspend fun read(attachmentId: String): ByteArray? = values[attachmentId]
        override suspend fun write(attachmentId: String, bytes: ByteArray): Boolean {
            values[attachmentId] = bytes
            return true
        }
        override suspend fun removeExpired() = Unit
    }

    private object FakeNetwork : GatewayNetworkMonitor {
        override val state: StateFlow<GatewayNetworkState> =
            MutableStateFlow(GatewayNetworkState.AVAILABLE)
    }

    private object FakeClock : GatewayClock {
        override fun nowEpochMilliseconds(): Long = 0
        override suspend fun delay(milliseconds: Long) = kotlinx.coroutines.delay(milliseconds)
    }
}
