package com.clarklevis.dsh.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.clarklevis.dsh.android.R
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.facade.WorkspaceHtmlPreviewSupport
import com.clarklevis.dsh.shared.facade.WorkspaceHtmlScrollChrome
import com.clarklevis.dsh.shared.facade.WorkspaceXmindPreviewSupport
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlin.math.abs

@Composable
internal fun rememberWorkspaceHtmlPreview(file: File, rendersXmind: Boolean = false): WorkspaceHtmlPreviewSession {
    val xmindDark = rendersXmind && MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val session = remember(file, rendersXmind, xmindDark) { WorkspaceHtmlPreviewSession(file, rendersXmind, xmindDark) }
    DisposableEffect(session) { onDispose { session.close() } }
    return session
}

@Composable
internal fun WorkspaceHtmlFullscreen(fileName: String, session: WorkspaceHtmlPreviewSession, onDismiss: () -> Unit) {
    val chrome = remember(session) { WorkspaceHtmlScrollChrome() }
    val compact = remember(session) { mutableStateOf(false) }
    DshDocumentDialog(onDismiss) {
        DshLiquidGlassHost(
            modifier = Modifier.fillMaxSize().workspaceHtmlEdgeDismiss(onDismiss = onDismiss)
                .testTag("workspace-html-fullscreen-page"),
            background = { backdrop ->
                WorkspaceHtmlPreviewContent(
                    session, isActive = true,
                    modifier = backdrop.background(MaterialTheme.colorScheme.surface)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                    onVerticalScroll = { compact.value = chrome.update(it) }
                )
            }
        ) {
            val topInset = WindowInsets.statusBars.union(WindowInsets.displayCutout)
                .asPaddingValues().calculateTopPadding()
            val backdrop = LocalDshBackdrop.current ?: rememberLayerBackdrop()
            ConversationTopGlass(backdrop, topInset, surfaceAlpha = 0f)
            WorkspaceHtmlFilenameBar(
                fileName, compact,
                onExpand = {
                    chrome.expand()
                    compact.value = false
                },
                onDismiss = onDismiss,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
internal fun WorkspaceHtmlFilenameBar(
    fileName: String,
    compactState: State<Boolean>,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier
) {
    val compact by compactState
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val expandedWidth = minOf(maxWidth, 480.dp)
        val compactWidth = minOf(maxWidth, 168.dp)
        val textStyle = LocalTextStyle.current.copy(
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
        )
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val textHeight = remember(fileName, textStyle, textMeasurer, density) {
            with(density) {
                textMeasurer.measure(fileName, style = textStyle, maxLines = 1, softWrap = false).size.height.toDp()
            }
        }
        val expandedHeight = maxOf(48.dp, textHeight + 16.dp)
        val compactHeight = maxOf(32.dp, textHeight + 8.dp)
        val animation by animateFloatAsState(
            targetValue = if (compact) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
        )
        val progress = animation.coerceIn(0f, 1f)
        val width = lerp(expandedWidth, compactWidth, progress)
        val height = lerp(expandedHeight, compactHeight, progress)
        val expandedFraction = 1f - progress
        val canScrollFilename = !compact && progress == 0f
        Row(
            Modifier.width(width).padding(bottom = 8.dp * expandedFraction),
            horizontalArrangement = Arrangement.spacedBy(8.dp * expandedFraction),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.weight(1f).height(height)
                    .dshGlassControl(CircleShape)
                    .then(if (compact) Modifier.clickable(role = Role.Button, onClick = onExpand) else Modifier)
                    .testTag("workspace-html-file-tag")
                    .padding(horizontal = 14.dp, vertical = lerp(8.dp, 4.dp, progress)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    fileName, color = dshGlassForeground(), style = textStyle,
                    fontWeight = if (compact) FontWeight.Medium else textStyle.fontWeight,
                    modifier = if (canScrollFilename) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                    maxLines = 1, softWrap = false,
                    overflow = if (canScrollFilename) TextOverflow.Clip else TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier.width(expandedHeight * expandedFraction).height(height),
                contentAlignment = Alignment.CenterEnd
            ) {
                if (!compact && expandedFraction > 0.8f) {
                    DshGlassButton(
                        description = appText("退出全屏"),
                        onClick = onDismiss,
                        modifier = Modifier.requiredSize(expandedHeight)
                            .graphicsLayer { alpha = ((expandedFraction - 0.8f) / 0.2f).coerceIn(0f, 1f) }
                            .testTag("workspace-html-exit-fullscreen")
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_html_exit_fullscreen), null, Modifier.size(18.dp),
                            tint = dshGlassForeground()
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun Modifier.workspaceHtmlEdgeDismiss(enabled: Boolean = true, onDismiss: () -> Unit): Modifier {
    if (!enabled) return this
    val dismiss by rememberUpdatedState(onDismiss)
    return pointerInput(Unit) {
        awaitEachGesture {
            // 在初始分发阶段观察边缘起手，垂直滚动和页面内横滑仍交给 WebView。
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x < size.width - 32.dp.toPx()) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val dismissDistance = minOf(72.dp.toPx(), size.width * 0.2f)
            var accepted = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val inward = down.position.x - change.position.x
                val vertical = abs(down.position.y - change.position.y)
                if (!accepted && (vertical > slop && vertical >= inward || inward < -slop)) break
                accepted = accepted || inward > slop && inward > vertical
                if (accepted) change.consume()
                if (!change.pressed && accepted && inward >= dismissDistance) dismiss()
            } while (change.pressed)
        }
    }
}

@Composable
internal fun WorkspaceHtmlPreviewContent(
    session: WorkspaceHtmlPreviewSession,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    onVerticalScroll: ((Double) -> Unit)? = null
) {
    var menu by remember { mutableStateOf<DshNativeTextMenu?>(null) }
    Box(modifier.fillMaxSize().testTag("workspace-html-preview")) {
        if (session.failed) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(appText("无法在应用内预览"), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = session::retry) { Text(appText("重试")) }
            }
        } else {
            AndroidView(
                factory = ::WorkspaceHtmlWebContainer,
                // 网页和玻璃采样复用同一层，避免 WebView 在一帧内被绘制两次。
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                },
                update = { container -> if (isActive) session.attach(container, { menu = it }, onVerticalScroll) },
                onRelease = session::detach
            )
        }
        if (isActive) {
            menu?.let { native ->
                DshTextActions(
                    Rect(native.bounds.left.toFloat(), native.bounds.top.toFloat(),
                        native.bounds.right.toFloat(), native.bounds.bottom.toFloat()),
                    native.dismiss, native.actions
                )
            }
        }
    }
}

private class WorkspaceHtmlWebContainer(context: Context) : FrameLayout(context) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        if (handled && event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return handled
    }
}

internal class WorkspaceHtmlPreviewSession(
    private val file: File,
    private val rendersXmind: Boolean = false,
    private val xmindDark: Boolean = false
) {
    // 每次预览使用独立站点，页面的 DOM 存储不会被其他附件读取。
    private val origin = "https://${UUID.randomUUID()}.workspace-preview.invalid"
    private val document = Uri.parse("$origin/document")
    private var browser: DshMenuWebView? = null

    var failed by mutableStateOf(false)
        private set

    fun attach(
        container: FrameLayout,
        onMenuChanged: (DshNativeTextMenu?) -> Unit,
        onVerticalScroll: ((Double) -> Unit)?
    ) {
        val view = browser ?: createBrowser(container).also { browser = it }
        val density = view.resources.displayMetrics.density.toDouble()
        if (view.parent !== container) {
            // 窗口变化时移动同一个 WebView，页面无需重新加载。
            view.dismissTextMenu()
            (view.parent as? ViewGroup)?.removeView(view)
            container.addView(view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            view.onMenuChanged = onMenuChanged
            onVerticalScroll?.invoke(view.scrollY / density)
        }
        view.setOnScrollChangeListener(onVerticalScroll?.let { update ->
            View.OnScrollChangeListener { _, _, scrollY, _, _ -> update(scrollY / density) }
        })
    }

    fun detach(container: FrameLayout) {
        val view = browser ?: return
        if (view.parent === container) {
            view.dismissTextMenu()
            view.onMenuChanged = null
            view.setOnScrollChangeListener(null)
            container.removeView(view)
        }
    }

    fun retry() {
        destroyBrowser()
        failed = false
    }

    fun close() {
        destroyBrowser()
        WebStorage.getInstance().deleteOrigin(origin)
    }

    private fun destroyBrowser() {
        val view = browser ?: return
        browser = null
        view.dismissTextMenu()
        view.onMenuChanged = null
        view.setOnScrollChangeListener(null)
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createBrowser(container: FrameLayout): DshMenuWebView =
        DshMenuWebView(container.context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.setSupportMultipleWindows(true)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(!rendersXmind)
            settings.builtInZoomControls = !rendersXmind
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !request.isForMainFrame || !isDocument(request)

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    if (request.isForMainFrame && isDocument(request)) {
                        try {
                            return WebResourceResponse("text/html", null, 200, "OK", mapOf(
                                "Content-Security-Policy" to WorkspaceHtmlPreviewSupport.contentSecurityPolicy,
                                "Cache-Control" to "no-store"
                            ), if (rendersXmind) xmindDocument(view.context) else file.inputStream())
                        } catch (_: IOException) {
                            return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), null)
                        }
                    }
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), null)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (view === browser && request.isForMainFrame && isDocument(request)) failed = true
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (view === browser && request.isForMainFrame && isDocument(request)) failed = true
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (view === browser) {
                        destroyBrowser()
                        failed = true
                    }
                    return true
                }
            }
            loadUrl(document.toString())
        }

    private fun xmindDocument(context: Context): InputStream {
        val size = file.length()
        if (size !in 1..WorkspaceXmindPreviewSupport.maximumArchiveBytes.toLong()) {
            throw IOException("Invalid XMind archive size")
        }
        val archive = ByteArray(size.toInt())
        DataInputStream(file.inputStream()).use { it.readFully(archive) }
        fun resource(name: String): String = context.assets
            .open("${WorkspaceXmindPreviewSupport.resourceDirectory}/$name")
            .bufferedReader().use { it.readText() }
        return WorkspaceXmindPreviewSupport.document(
            template = resource("viewer.html"),
            runtime = resource("runtime.js"),
            viewer = resource("viewer.js"),
            archiveBase64 = android.util.Base64.encodeToString(archive, android.util.Base64.NO_WRAP),
            errorMessage = appText("无法在应用内预览"),
            sheetLabel = appText("画布"),
            isDark = xmindDark
        ).byteInputStream()
    }

    private fun isDocument(request: WebResourceRequest): Boolean =
        request.method == "GET" && request.url.buildUpon().fragment(null).build() == document
}
