package com.clarklevis.dsh.android

import android.media.AudioManager
import android.util.Base64
import androidx.compose.ui.test.*
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.android.platform.VoicePcmBuffer
import com.clarklevis.dsh.shared.gateway.GatewayConnectionState
import com.clarklevis.dsh.shared.gateway.GatewayIdentity
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** 真实网关联调按参数显式启用。仅转写测试支持从应用私有缓存读取一次性配对码。 */
class SpeechGatewayDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    /** 使用固定 PCM 验证预览、取消在途请求以及最终整段转写，不触发消息发送或硬件录音。 */
    @Test
    fun pairedGatewayPreviewsThenEditsTranscript() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSpeechPreview") == "true")
        val hosts = (compose.activity.application as DshAndroidApplication).hosts
        compose.waitUntil(20_000) { hosts.ready }
        check(hosts.activeProfile != null)
        val graph = hosts.activeGraph
        val holder = graph.stateHolder
        val voice = holder.voiceInput
        val shared = holder.voiceStore
        val sample = File(compose.activity.cacheDir, "speech-qa.pcm")
        val audio = sample.readBytes()
        sample.delete()
        compose.waitUntil(60_000) { voice.state.connected }
        compose.runOnUiThread { voice.open("speech-preview-qa", "") }
        try {
            compose.waitUntil(30_000) { voice.state.ready }
            var draft = ""
            val token = compose.runOnUiThread {
                voice.onDraftUpdate = { draft = it }
                voice.onSubmitTranscript = { _, _, _ -> error("不能发送联调消息") }
                shared.setVoiceMode(true)
                val token = shared.press(1000).effects.first { it.action == "permission" }.recordingId
                shared.permissionResult(token, true, 1001)
                shared.captureStarted(token, 1002)
                token
            }
            val recording = VoicePcmBuffer()
            fun preview(now: Long, end: Int, rms: Float) {
                while (recording.size() < end) {
                    val offset = recording.size()
                    val window = audio.copyOfRange(offset, minOf(offset + 640, end))
                    recording.appendWindow(window, window.size)
                }
                val read = compose.runOnUiThread {
                    shared.level(token, rms, now)
                    shared.tick(now).effects.single()
                }
                val bytes = recording.snapshot(read.previewBytes)
                check(bytes.contentEquals(audio.copyOf(end)))
                val plan = compose.runOnUiThread { checkNotNull(shared.transcriptionPlan(token, true)) }
                val prepared = plan.prepare(bytes)
                val request = compose.runOnUiThread { shared.transcriptionReady(prepared, now).requests.single() }
                check(runBlocking { graph.gatewayRuntime.sendRequest(request) })
            }
            preview(7100, minOf(192000, audio.size), 0.1f)
            compose.waitUntil(30_000) { voice.state.liveTranscript.isNotBlank() }
            check(draft.isEmpty() && voice.state.liveTranscript.contains("语音测试"))
            val second = audio.size > 192000
            if (second) {
                preview(9900, audio.size, 0.0007f)
                compose.waitUntil(30_000) { voice.state.liveTranscript.contains("喜欢") }
                for (phrase in listOf("语音测试", "我想说", "喜欢")) {
                    check(voice.state.liveTranscript.split(phrase).size == 2) { "预览缺字或重复：$phrase" }
                }
            }
            preview(11500, audio.size, 0.1f)
            val cancelled = compose.runOnUiThread {
                shared.drag(-90f, 0f)
                shared.release(11600).requests
            }
            val plan = compose.runOnUiThread { checkNotNull(shared.transcriptionPlan(token, false)) }
            val prepared = plan.prepare(recording.toByteArray())
            val requests = cancelled + compose.runOnUiThread { shared.transcriptionReady(prepared, 11800).requests }
            requests.forEach { check(runBlocking { graph.gatewayRuntime.sendRequest(it) }) }
            compose.waitUntil(35_000) { !voice.state.active }
            compose.runOnUiThread {
                check(draft.contains("语音测试") && (!second || draft.contains("喜欢")))
                check(voice.state.liveTranscript.isEmpty() && voice.state.error == null)
            }
        } finally {
            compose.runOnUiThread {
                voice.leave()
                voice.onDraftUpdate = null
                voice.onSubmitTranscript = null
            }
        }
    }

    /** 复用已有配对，只切换输入栏上下文和重建连接，不请求麦克风、不发送消息。 */
    @Test
    fun pairedGatewayKeepsSpeechSubscriptionAcrossComposerChanges() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSpeechReconnect") == "true")
        val hosts = (compose.activity.application as DshAndroidApplication).hosts
        compose.waitUntil(20_000) { hosts.ready }
        check(hosts.activeProfile != null) { "请使用已经配对的测试设备" }
        val graph = hosts.activeGraph
        val runtime = graph.gatewayRuntime
        val holder = graph.stateHolder
        val voice = holder.voiceInput
        fun verifyConnected(round: Int) {
            compose.waitUntil(60_000) {
                holder.gatewayState.connection == GatewayConnectionState.CONNECTED && voice.state.connected
            }
            val state = holder.gatewayState
            android.util.Log.i("DshLiveSpeech", "round=$round protocol=${state.protocolVersion} " +
                "route=${state.endpoint?.let(GatewayIdentity::connectionMethod)} speech=${voice.state.supported}")
            check("speech-input-v1" in state.capabilities)
            compose.runOnUiThread {
                repeat(20) {
                    voice.leave()
                    voice.open("speech-qa-$it", "")
                }
            }
            compose.waitUntil(30_000) {
                check(runtime.state.value.connection == GatewayConnectionState.CONNECTED) { "等待语音回执时发生意外断连" }
                check(holder.platformError == null && voice.state.alertMessage == null)
                voice.state.ready || voice.state.error != null
            }
            android.util.Log.i("DshLiveSpeech", "round=$round ready=${voice.state.ready} error=${voice.state.error?.key}")
            check(voice.state.ready)
            check(voice.state.alertMessage == null && holder.platformError == null)
            check(runtime.state.value.connection == GatewayConnectionState.CONNECTED)
        }
        try {
            verifyConnected(1)
            check(!runtime.state.value.shouldKeepAliveInBackground) { "测试期间请勿运行其他任务" }
            runBlocking { runtime.retireConnection() }
            compose.waitUntil(10_000) { !voice.state.connected && !voice.state.ready }
            check(runBlocking { runtime.connectStoredIfPaired() })
            verifyConnected(2)
        } finally {
            compose.runOnUiThread { voice.leave() }
        }
    }

    @Test
    fun readPauseResumeAndTranscribe() {
        val args = InstrumentationRegistry.getArguments()
        val session = args.getString("speechTestSession")
        val bot = args.getString("speechBot") == "true"
        assumeTrue(!session.isNullOrBlank())
        val context = compose.activity.applicationContext
        val hosts = (context as DshAndroidApplication).hosts
        val audio = context.getSystemService(AudioManager::class.java)
        compose.waitUntil(20_000) { hosts.ready }
        val code = File(context.cacheDir, "speech-qa-pair")
        if (code.exists()) {
            val encoded = code.readText().trim()
            code.delete()
            compose.runOnIdle { hosts.pair(encoded) }
        }
        compose.waitUntil(30_000) { hosts.activeGraph.stateHolder.snapshot.sessions.any { it.id == session } }
        val holder = hosts.activeGraph.stateHolder
        val voice = holder.voiceInput
        val audioButton = SemanticsMatcher("朗读按钮") {
            it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { "" }
                .startsWith("message-speech-")
        }
        val buttons = compose.onAllNodes(audioButton)
        fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun tap(tag: String) {
            compose.waitUntil(20_000) { exists(tag) }
            compose.onAllNodesWithTag(tag).onFirst().performClick()
        }
        val row = "workspace-session-$session"
        compose.waitUntil(20_000) { exists(row) || exists("bot.start-chat") || buttons.fetchSemanticsNodes().isNotEmpty() }
        if (buttons.fetchSemanticsNodes().isEmpty()) {
            if (bot != exists("bot.start-chat")) {
                compose.onNodeWithContentDescription(appText("打开侧边栏")).performClick()
                tap("drawer-bot")
            }
            tap(if (bot) "bot.start-chat" else row)
        }
        compose.waitUntil(25_000) { buttons.fetchSemanticsNodes().isNotEmpty() && voice.state.ready }
        buttons.onLast().performClick()
        compose.waitUntil(25_000) { voice.output.activeId != null && audio.isMusicActive }
        buttons.onLast().assertContentDescriptionEquals(appText("暂停朗读")).performClick()
        compose.waitUntil(5_000) { voice.output.activeId == null && !audio.isMusicActive }
        buttons.onLast().assertContentDescriptionEquals(appText("朗读")).performClick()
        compose.waitUntil(5_000) { voice.output.activeId != null && audio.isMusicActive }
        compose.waitUntil(90_000) { voice.output.activeId == null }
        check(voice.output.error == null)
        buttons.onFirst().performClick()
        compose.waitUntil(25_000) { voice.output.activeId != null && audio.isMusicActive }
        buttons.onFirst().performClick()
        compose.waitUntil(5_000) { voice.output.activeId == null && !audio.isMusicActive }
        check(voice.output.error == null)
        tap(if (bot) "bot.composer-action" else "composer-action")
        compose.waitUntil(5_000) { exists("composer-voice-hold") }
        // 可选固定音频替代麦克风，覆盖真实 KMP 封装、WebSocket 请求和回填，不提交消息。
        val sample = File(context.cacheDir, "speech-qa.pcm")
        if (sample.exists()) {
            val pcm = Base64.encodeToString(sample.readBytes(), Base64.NO_WRAP)
            sample.delete()
            val request = compose.runOnIdle {
                with(holder.voiceStore) {
                    val token = press(1000).effects.first { it.action == "permission" }.recordingId
                    permissionResult(token, true, 1001)
                    captureStarted(token, 1002)
                    release(3400)
                    setVoiceMode(false) // 联调仅验证转写，主动切回键盘，不向真实会话发送测试文本。
                    captureFinished(token, pcm, 3401).requests.single()
                }
            }
            check(request.payload.contains("deepseek-asr"))
            check(runBlocking { hosts.activeGraph.gatewayRuntime.sendRequest(request) })
            compose.waitUntil(30_000) {
                compose.onAllNodes(hasText("这是一段语音测试", substring = true) and hasSetTextAction())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasText("这是一段语音测试", substring = true) and hasSetTextAction()).performTextClearance()
        }
    }
}
