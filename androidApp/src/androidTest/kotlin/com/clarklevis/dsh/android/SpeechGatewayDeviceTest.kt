package com.clarklevis.dsh.android

import android.media.AudioManager
import android.util.Base64
import androidx.compose.ui.test.*
import com.clarklevis.dsh.android.localization.appText
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** 仅在指定测试会话后运行。首次连接从应用私有缓存读取一次性配对码。 */
class SpeechGatewayDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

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
