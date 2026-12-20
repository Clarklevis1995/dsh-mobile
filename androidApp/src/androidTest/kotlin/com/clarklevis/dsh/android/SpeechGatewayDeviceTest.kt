package com.clarklevis.dsh.android

import android.media.AudioManager
import android.util.Base64
import androidx.compose.ui.test.*
import com.clarklevis.dsh.android.localization.appText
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
