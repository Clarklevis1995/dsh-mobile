package com.clarklevis.dsh.android.ui

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click as touchClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.GeneralLocation
import androidx.test.espresso.action.GeneralSwipeAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Swipe
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.AndroidWorkspaceLocalFile
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.facade.WorkspaceXmindPreviewSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class WorkspaceHtmlPreviewDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun rendersLocalXmindAndSwitchesSheetsInWorkspacePreview() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val local = File.createTempFile("workspace-", ".xmind", context.cacheDir)
        try {
            ZipOutputStream(local.outputStream()).use { archive ->
                archive.putNextEntry(ZipEntry("content.json"))
                archive.write("""
                    [{"title":"Planning","rootTopic":{"title":"Project","children":{"attached":[{"title":"Overview"},{"title":"中文节点"}]}}},
                     {"title":"Roadmap","rootTopic":{"title":"Milestones"}}]
                """.trimIndent().encodeToByteArray())
                archive.closeEntry()
            }
            val name = "项目计划与多画布思维导图验证样例.XMIND"
            val file = AndroidWorkspaceLocalFile(local, "test", name, name, "application/octet-stream", "preview")
            compose.setContent {
                MaterialTheme {
                    val session = rememberWorkspaceHtmlPreview(local, rendersXmind = WorkspaceXmindPreviewSupport.isSupported(file.name))
                    WorkspaceFilePreviewSheet(file, onDismiss = {}, onSave = {}) { padding ->
                        WorkspaceHtmlPreviewContent(session, isActive = true, modifier = Modifier.padding(padding))
                    }
                }
            }
            compose.onNodeWithTag("workspace-html-preview").assertIsDisplayed()
            compose.waitUntil(10_000) { evaluate("document.querySelector('svg')?.textContent.includes('中文节点')") == "true" }
            waitForMapPaint()
            screenshot("workspace-xmind-first-sheet.png")
            val transform = "document.querySelector('.smm-container').getAttribute('transform')"
            val original = evaluate(transform)
            browser().perform(GeneralSwipeAction(Swipe.SLOW, GeneralLocation.translate(GeneralLocation.CENTER, 0f, 0.18f),
                GeneralLocation.translate(GeneralLocation.CENTER, 0.2f, 0.18f), Press.FINGER))
            compose.waitUntil(5_000) { evaluate(transform) != original }
            evaluate("sheet.value = '1'; sheet.dispatchEvent(new Event('change'))")
            compose.waitUntil(10_000) { evaluate("document.querySelector('svg')?.textContent.includes('Milestones')") == "true" }
            waitForMapPaint()
            screenshot("workspace-xmind-second-sheet.png")
        } finally {
            local.delete()
        }
    }

    private fun waitForMapPaint() {
        val painted = CountDownLatch(1)
        browser().check { view, error ->
            error?.let { throw it }
            val browser = view as WebView
            browser.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    browser.postOnAnimation { browser.postOnAnimation { painted.countDown() } }
                }
            })
        }
        assertTrue(painted.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun keepsFilenameCenteredOnEveryAnimationFrame() {
        val name = "很长的 HTML 网页预览文件名，用于验证浮动文件名胶囊的逐帧对齐.html"
        val compact = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                WorkspaceHtmlFilenameBar(name, compact, onExpand = {}, onDismiss = {}, modifier = Modifier)
            }
        }
        val tag = compose.onNodeWithTag("workspace-html-file-tag")
        val filename = compose.onNode(
            hasText(name) and hasAnyAncestor(hasTestTag("workspace-html-file-tag")),
            useUnmergedTree = true
        )
        val expandedWidth = tag.fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.autoAdvance = false
        var previousWidth = expandedWidth
        var transitionFrames = 0

        fun checkFrame() {
            compose.mainClock.advanceTimeByFrame()
            val bounds = tag.fetchSemanticsNode().boundsInRoot
            val title = filename.fetchSemanticsNode()
            if (bounds.width < expandedWidth - 1f) {
                assertTrue(SemanticsProperties.HorizontalScrollAxisRange !in title.config)
                assertEquals(bounds.center.x, title.boundsInRoot.center.x, 1f)
                assertEquals(bounds.center.y, title.boundsInRoot.center.y, 1f)
                if (abs(previousWidth - bounds.width) > 1f) transitionFrames++
            }
            previousWidth = bounds.width
        }

        for ((target, frames) in listOf(true to 7, false to 6, true to 40, false to 40)) {
            compose.runOnIdle { compact.value = target }
            repeat(frames) { checkFrame() }
        }
        assertTrue("应验证多个实际改变宽度的过渡帧", transitionFrames >= 12)
        assertTrue(filename.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].maxValue() > 0f)
    }

    @Test
    fun keepsJavaScriptStateAcrossFullScreenAndSystemBack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val local = File.createTempFile("workspace-html-", ".html", instrumentation.targetContext.cacheDir)
        try {
            local.writeText("""
                <!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                body{background:#e9f2ea;color:#192d20;font:24px system-ui;padding:24px}
                button{position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);font:inherit;padding:12px}
                #sections{border-left:14px solid #13785c}
                </style>
                <h1>HTML preview</h1><button onclick="this.textContent='Score '+(++window.score)">Run JavaScript</button>
                <main id="sections"></main>
                <script>
                window.score = 0;
                for (let i = 1; i <= 12; i++) sections.innerHTML += '<section style="height:220px;margin:18px 0;padding:20px;background:#d7e8de;border-radius:16px">Section ' + i + '</section>';
                </script>
            """.trimIndent())
            val name = "HTML 网页预览与全屏交互验证示例文件.html"
            val file = AndroidWorkspaceLocalFile(local, "test", name, name, "text/html", "preview")
            var fullScreen by mutableStateOf(false)
            var previewVisible by mutableStateOf(true)
            compose.setContent {
                MaterialTheme {
                    val session = rememberWorkspaceHtmlPreview(local)
                    if (previewVisible) {
                        WorkspaceFilePreviewSheet(file, onDismiss = { previewVisible = false }, onSave = {},
                            onExpandHtml = { fullScreen = true }, onToggleHtmlSource = {},
                            enableEdgeDismiss = !fullScreen) { padding ->
                            WorkspaceHtmlPreviewContent(session, !fullScreen, Modifier.padding(padding))
                        }
                    }
                    if (fullScreen) WorkspaceHtmlFullscreen(name, session) { fullScreen = false }
                }
            }
            compose.onNodeWithTag("workspace-html-preview").assertIsDisplayed()
            compose.waitUntil(10_000) { score() == "0" }
            browser().perform(click())
            compose.waitUntil(5_000) { score() == "1" }
            val header = compose.onNodeWithTag("workspace-preview-header")
            val sheet = compose.onNodeWithTag("workspace-file-preview-sheet")
            val headerTop = header.fetchSemanticsNode().boundsInWindow.top
            val sheetBounds = sheet.fetchSemanticsNode().boundsInWindow
            val assertSheetPosition = {
                assertEquals("正文滑动时标题位置应固定", headerTop, header.fetchSemanticsNode().boundsInWindow.top, 1f)
                val position = sheet.fetchSemanticsNode().boundsInWindow
                assertEquals("正文滑动时面板顶部应固定", sheetBounds.top, position.top, 1f)
                assertEquals("正文滑动时面板高度应固定", sheetBounds.height, position.height, 1f)
            }
            dragAndSample(forward = true, assertSheetPosition)
            assertTrue("正文仍能向上滑动", evaluate("window.scrollY")!!.toDouble() > 0)
            screenshot("workspace-html-sheet-scrolled.png")
            evaluate("window.scrollTo(0, document.documentElement.scrollHeight)")
            repeat(2) { dragAndSample(forward = true, assertSheetPosition) }
            evaluate("window.scrollTo(0, 0)")
            repeat(2) { dragAndSample(forward = false, assertSheetPosition) }

            val previewHeight = compose.onNodeWithTag("workspace-html-preview").fetchSemanticsNode().boundsInRoot.height
            val previewStatusBarVisible = statusBarVisible()

            val fullScreenItem = compose.onNodeWithTag("workspace-html-fullscreen")
            val menu = compose.onNodeWithContentDescription(appText("文件菜单"))
            fullScreenItem.assertDoesNotExist()
            menu.performClick()
            fullScreenItem.assertIsDisplayed()
            screenshot("workspace-html-menu.png")
            fullScreenItem.performClick()
            val exit = compose.onNodeWithTag("workspace-html-exit-fullscreen").assertIsDisplayed()
            val page = compose.onNodeWithTag("workspace-html-fullscreen-page")
            val tag = compose.onNodeWithTag("workspace-html-file-tag")
            val pageBounds = page.fetchSemanticsNode().boundsInRoot
            val exitBounds = exit.fetchSemanticsNode().boundsInRoot
            val tagBounds = tag.fetchSemanticsNode().boundsInRoot
            val expandedWidth = tagBounds.width
            assertTrue(abs(tagBounds.height - exitBounds.height) <= 1f)
            assertTrue(abs(tagBounds.center.y - exitBounds.center.y) <= 1f)
            assertTrue(pageBounds.height > previewHeight)
            assertTrue(exitBounds.center.x > pageBounds.center.x && exitBounds.center.y > pageBounds.center.y)
            compose.waitUntil(5_000) { statusBarVisible() == previewStatusBarVisible }
            assertEquals("1", score())
            browser().perform(click())
            compose.waitUntil(5_000) { score() == "2" }
            val paintPosition = evaluate("(sections.getBoundingClientRect().left + 7) / innerWidth")!!.toFloat()
            compose.waitUntil(5_000) { webViewPaintIsVisible(paintPosition) }
            screenshot("workspace-html-fullscreen.png")

            val filename = compose.onNode(
                hasText(name) and hasAnyAncestor(hasTestTag("workspace-html-file-tag")),
                useUnmergedTree = true
            )
            val textLayouts = mutableListOf<TextLayoutResult>()
            filename.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(textLayouts) }
            assertEquals(1, textLayouts.single().lineCount)
            val scroll = filename.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
            assertTrue(scroll.maxValue() > 0)
            tag.performTouchInput {
                swipe(Offset(width * 0.85f, height / 2f), Offset(width * 0.15f, height / 2f))
            }
            compose.waitUntil(5_000) { scroll.value() > 0 }
            exit.assertIsDisplayed()
            screenshot("workspace-html-filename-scrolled.png")

            dragAndSample(forward = true) {
                assertTrue("全屏滚动时网页内容必须持续可见", webViewPaintIsVisible(paintPosition))
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("workspace-html-exit-fullscreen").fetchSemanticsNodes().isEmpty()
            }
            assertTrue(tag.fetchSemanticsNode().boundsInRoot.width < expandedWidth)
            waitForBrowserToSettle()
            assertTrue(webViewPaintIsVisible(paintPosition))
            screenshot("workspace-html-compact.png")
            dragPage(forward = false)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("workspace-html-exit-fullscreen").fetchSemanticsNodes().isNotEmpty()
            }
            exit.assertIsDisplayed()
            waitForBrowserToSettle()
            assertTrue(webViewPaintIsVisible(paintPosition))
            assertTrue(abs(tag.fetchSemanticsNode().boundsInRoot.height - exit.fetchSemanticsNode().boundsInRoot.height) <= 1f)
            screenshot("workspace-html-expanded.png")
            dragPage(forward = true)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("workspace-html-exit-fullscreen").fetchSemanticsNodes().isEmpty()
            }
            waitForBrowserToSettle()
            tag.performTouchInput { touchClick() }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("workspace-html-exit-fullscreen").fetchSemanticsNodes().isNotEmpty()
            }
            exit.assertIsDisplayed()
            exit.performTouchInput { touchClick() }
            menu.assertIsDisplayed()
            fullScreenItem.assertDoesNotExist()
            assertEquals("2", score())
            compose.waitUntil(5_000) { statusBarVisible() == previewStatusBarVisible }

            menu.performClick()
            fullScreenItem.performClick()
            page.assertIsDisplayed()
            pressBack()
            menu.assertIsDisplayed()
            assertEquals("2", score())

            menu.performClick()
            fullScreenItem.performClick()
            page.performTouchInput {
                swipe(Offset(width - 25.dp.toPx(), height * 0.45f), Offset(width * 0.60f, height * 0.45f))
            }
            menu.assertIsDisplayed()
            assertEquals("2", score())
            compose.onNodeWithTag("workspace-file-preview-sheet").performTouchInput {
                swipe(Offset(width - 25.dp.toPx(), height * 0.45f), Offset(width * 0.60f, height * 0.45f))
            }
            menu.assertDoesNotExist()
        } finally {
            local.delete()
        }
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot = File(instrumentation.targetContext.cacheDir, name)
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            screenshot.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    private fun score(): String? = evaluate("window.score")

    private fun dragAndSample(forward: Boolean, sample: () -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bounds = browserBounds()
        val x = bounds.exactCenterX()
        val from = if (forward) 0.72f else 0.28f
        val to = 1f - from
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, fraction: Float) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, bounds.top + bounds.height() * fraction, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                instrumentation.sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN, from)
        try {
            for (step in 1..5) {
                send(MotionEvent.ACTION_MOVE, from + (to - from) * step / 5f)
                SystemClock.sleep(34)
                sample()
            }
        } finally {
            send(MotionEvent.ACTION_UP, to)
        }
    }

    private fun webViewPaintIsVisible(horizontalFraction: Float): Boolean {
        val bounds = browserBounds()
        val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return false
        return try {
            screenshot.getPixel(bounds.left + (bounds.width() * horizontalFraction).toInt(), bounds.top + (bounds.height() * 0.65f).toInt()) ==
                android.graphics.Color.rgb(19, 120, 92)
        } finally {
            screenshot.recycle()
        }
    }

    private fun browserBounds(): android.graphics.Rect {
        val location = IntArray(2)
        lateinit var bounds: android.graphics.Rect
        browser().check { view, error ->
            error?.let { throw it }
            view.getLocationOnScreen(location)
            bounds = android.graphics.Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
        }
        return bounds
    }

    private fun dragPage(forward: Boolean) {
        val start = if (forward) 0.22f else -0.22f
        browser().perform(GeneralSwipeAction(
            Swipe.SLOW,
            GeneralLocation.translate(GeneralLocation.CENTER, 0f, start),
            GeneralLocation.translate(GeneralLocation.CENTER, 0f, -start),
            Press.FINGER
        ))
    }

    private fun waitForBrowserToSettle() {
        var previousPosition = evaluate("window.scrollY")
        var lastMovement = SystemClock.uptimeMillis()
        compose.waitUntil(5_000) {
            val position = evaluate("window.scrollY")
            val now = SystemClock.uptimeMillis()
            if (position != previousPosition) {
                previousPosition = position
                lastMovement = now
            }
            now - lastMovement >= 150
        }
    }

    private fun evaluate(script: String): String? {
        val finished = CountDownLatch(1)
        var result: String? = null
        browser().check { view, error ->
            error?.let { throw it }
            (view as DshMenuWebView).evaluateJavascript(script) {
                result = it
                finished.countDown()
            }
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        return result
    }

    private fun statusBarVisible(): Boolean {
        var visible = true
        browser().check { view, error ->
            error?.let { throw it }
            visible = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.statusBars()) != false
        }
        return visible
    }

    private fun browser() = onView(isAssignableFrom(DshMenuWebView::class.java)).inRoot(isDialog())
}
