package com.clarklevis.dsh.android

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.ui.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File

/** Opt-in loopback test, using adb reverse and an isolated local gateway fixture. */
class ComputerVideoDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<BotDesignTestActivity>()

    private val args get() = InstrumentationRegistry.getArguments()

    private fun shot(name: String) {
        val target = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        // SurfaceFlinger 可能还在显示上一帧，等窗口和面板动画稳定后再截图。
        if (name != "drag") target.uiAutomation.waitForIdle(if (name == "card") 1200 else 300, 5000)
        val path = File(target.targetContext.cacheDir, "cast-" + name + ".png")
        target.uiAutomation.takeScreenshot().let { image ->
            path.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }

    private var forcedRotation = false

    @After fun restoreRotation() {
        if (forcedRotation) InstrumentationRegistry.getInstrumentation().uiAutomation
            .setRotation(android.app.UiAutomation.ROTATION_UNFREEZE)
    }

    @Test fun previewAndHandoff() {
        assumeTrue(args.getString("computerVideo") == "1")
        val landscape = args.getString("landscape") == "1"
        val large = args.getString("large") == "1"
        val video = ComputerVideoController("test-window")
        compose.runOnUiThread {
            compose.activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (compose.activity.resources.configuration.smallestScreenWidthDp >= 600) {
            val orientation = compose.activity.resources.configuration.orientation
            val horizontal = orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            if (landscape != horizontal) {
                val current = compose.activity.windowManager.defaultDisplay.rotation
                forcedRotation = InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation((current + 1) % 4)
            }
        }
        compose.setContent {
            DshTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, if (large) 1.7f else 1f)) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
                        // 与会话列表一致，横屏下卡片可以高于可视区域。
                        Column(Modifier.verticalScroll(rememberScrollState())) { ComputerVideoCard(video) }
                        ComputerVideoSheet(video)
                    }
                }
                LaunchedEffect(video) {
                    video.observe {
                        OkHttpClient() to Request.Builder().url("ws://127.0.0.1:3199/ws/mobile")
                            .header("X-DSH-Channel", "video").build()
                    }
                }
            }
        }
        compose.waitUntil(12000) { video.snapshot != null }
        compose.onNodeWithText("Agent 正在操作电脑").assertIsDisplayed()
        shot("card")
        compose.onNodeWithTag("computer.video.preview").performClick()
        compose.waitUntil(15000) { video.playing }
        compose.onNodeWithText("实时画面").assertExists()
        if (landscape && args.getString("pip") != "1" && args.getString("native") != "1") {
            compose.onNodeWithText("接管电脑").performScrollTo()
        }
        shot("preview")
        if (args.getString("pip") == "1") {
            compose.onNodeWithText("小窗观看").performScrollTo().performClick()
            compose.waitUntil(10000) { video.pip && video.playing }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            var active = false
            compose.waitUntil(8000) {
                instrumentation.runOnMainSync {
                    val monitor = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    val current = androidx.test.runner.lifecycle.Stage.values()
                        .flatMap { monitor.getActivitiesInStage(it) }.filterIsInstance<ComputerVideoPipActivity>()
                    active = current.any { it.isInPictureInPictureMode }
                }
                active
            }
            instrumentation.uiAutomation.waitForIdle(1200, 5000)
            compose.waitUntil(6000) { video.pip && video.playing }
            shot("pip")
            compose.runOnUiThread { video.pip = false }
            return
        }
        if (args.getString("native") == "1") {
            compose.onNodeWithContentDescription("关闭").performClick()
            compose.waitUntil(12000) { video.page.isEmpty() && !video.status.live && video.snapshot != null }
            return
        }
        compose.onNodeWithText("接管电脑").performScrollTo().performClick()
        compose.onNodeWithText("操作完成后，请回到这里交还控制权。").assertExists()
        compose.onNodeWithText("UU", substring = true).assertDoesNotExist()
        compose.onNodeWithText("继续观看").performScrollTo()
        shot("pause")
        compose.onNodeWithText("继续观看").performScrollTo().performClick()
        compose.waitUntil(10000) { video.playing }
        compose.onNodeWithText("接管电脑").performScrollTo().performClick()
        compose.onNodeWithText("暂停 Agent 并接管").performScrollTo().performClick()
        compose.waitUntil(7000) { video.status.canResume && video.snapshot == null }
        compose.onNodeWithText("交还给 Agent").assertIsDisplayed()
        if (compose.activity.packageManager.getLaunchIntentForPackage("com.netease.uuremote") == null) {
            compose.onNodeWithText("UU", substring = true).assertDoesNotExist()
        }
        shot("paused")
        compose.onNodeWithText("交还给 Agent").performClick()
        compose.onNodeWithText("请先停止操作电脑。").assertExists()
        compose.onNodeWithText("远控", substring = true).assertDoesNotExist()
        compose.onNodeWithText("暂不交还").performScrollTo()
        shot("resume")
        compose.onNodeWithText("暂不交还").performScrollTo().performClick()
        compose.onNodeWithText("交还给 Agent").performClick()
        compose.onNodeWithText("已停止操作，交还给 Agent").performScrollTo().performClick()
        compose.waitUntil(12000) { video.snapshot != null }
        compose.onNodeWithTag("computer.video.preview").performClick()
        compose.waitUntil(12000) { video.playing }
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.waitUntil(8000) { video.page.isEmpty() && !video.status.live && video.snapshot != null }
        compose.onNodeWithTag("computer.video.preview").performClick()
        compose.waitUntil(12000) { video.playing }
        compose.onNodeWithText("查看电脑操作").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(0f, 130f), 120)
        }
        shot("drag")
        compose.onNodeWithText("查看电脑操作").performTouchInput {
            moveBy(androidx.compose.ui.geometry.Offset(0f, 900f), 80)
            up()
        }
        compose.waitUntil(6000) { video.page.isEmpty() && !video.status.live }
    }
}
