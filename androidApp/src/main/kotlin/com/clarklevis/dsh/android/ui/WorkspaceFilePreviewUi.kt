package com.clarklevis.dsh.android.ui

import android.graphics.Bitmap
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import com.clarklevis.dsh.android.AndroidWorkspaceDownloadRegistry
import com.clarklevis.dsh.android.AndroidWorkspaceLocalFile
import com.clarklevis.dsh.android.R
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.facade.FileIconCatalog
import com.clarklevis.dsh.shared.facade.WorkspaceCodePreviewSupport
import com.clarklevis.dsh.shared.facade.WorkspaceHtmlPreviewSupport
import com.clarklevis.dsh.shared.facade.WorkspaceXmindPreviewSupport
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 聊天和目录共用唯一预览监听器，下载导出仍由目录处理。 */
@Composable
internal fun WorkspaceFilePreviewHost(
    stateHolder: AndroidSharedStateHolder, botChatId: String? = null,
    inlinePanel: Boolean = false, onPanelBack: (() -> Unit)? = null, onClose: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val sessionId = if (botChatId == null) stateHolder.snapshot.selectedSessionId else null
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<AndroidWorkspaceLocalFile?>(null) }
    var pendingExportLease by remember { mutableStateOf<java.io.Closeable?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val exported = pendingExport
        pendingExport = null
        val lease = pendingExportLease
        pendingExportLease = null
        if (uri != null && exported != null) {
            scope.launch {
                try {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            requireNotNull(context.contentResolver.openOutputStream(uri, "w")).use { output ->
                                exported.file.inputStream().use { it.copyTo(output) }
                            }
                            AndroidWorkspaceDownloadRegistry(context, stateHolder.gatewayLocalId)
                                .record(exported.sessionId, exported.remotePath, uri)
                        }
                    }.onFailure { stateHolder.showPlatformError(appText("保存文件失败：%1\$s", it.localizedMessage)) }
                } finally {
                    lease?.close()
                    stateHolder.releaseWorkspaceTemporaryFile(exported.file)
                }
            }
        } else {
            lease?.close()
            exported?.let { stateHolder.releaseWorkspaceTemporaryFile(it.file) }
        }
    }
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(stateHolder, sessionId, botChatId) {
        onDispose {
            val active = stateHolder.workspaceFilePreviewRequest
            if (activity?.isChangingConfigurations != true && active != null &&
                active.botChatId == botChatId && (botChatId != null || active.sessionId == sessionId)) {
                stateHolder.cancelWorkspaceFileDownload()
            }
        }
    }
    val requestApkInstall = rememberWorkspaceApkInstaller(stateHolder)
    val request = stateHolder.workspaceFilePreviewRequest ?: return
    if (request.botChatId != botChatId || (botChatId == null && request.sessionId != sessionId)) return
    val file = stateHolder.completedWorkspaceFile?.takeIf {
        it.purpose == "preview" && it.sessionId == request.sessionId
    }
    val rendersXmind = file?.let { WorkspaceXmindPreviewSupport.isSupported(it.name) } == true
    val rendersHtml = !rendersXmind && file?.let { WorkspaceHtmlPreviewSupport.isSupported(it.name, it.mediaType) } == true
    val html = file?.takeIf { rendersHtml || rendersXmind }?.let {
        rememberWorkspaceHtmlPreview(it.file, rendersXmind = rendersXmind)
    }
    var showsHtmlSource by remember(file?.file) { mutableStateOf(false) }
    var markdownSource by remember(file?.file) { mutableStateOf(false) }
    val panelSource = if (onPanelBack != null) markdownSource else null
    val panelMarkdown = panelSource != null && file != null &&
        WorkspaceCodePreviewSupport.languageFor(file.name, file.mediaType) == "markdown"
    var htmlFullScreen by remember(file?.file) { mutableStateOf(false) }
    WorkspaceFilePreviewSheet(
        file = file,
        fileName = file?.name ?: request.name,
        onDismiss = onClose ?: stateHolder::cancelWorkspaceFileDownload,
        inlinePanel = inlinePanel,
        onPanelBack = onPanelBack,
        panelPath = if (onPanelBack == null) null else stateHolder.panelBreadcrumb(request.sessionId, request.path),
        onToggleMarkdown = if (panelMarkdown) ({ markdownSource = !markdownSource }) else null,
        markdownSource = markdownSource,
        onExpandHtml = if (html != null && !showsHtmlSource) ({ htmlFullScreen = true }) else null,
        onToggleHtmlSource = if (rendersHtml) ({ showsHtmlSource = !showsHtmlSource }) else null,
        showsHtmlSource = showsHtmlSource,
        enableEdgeDismiss = html != null && !htmlFullScreen,
        onSave = file?.let { ready ->
            {
                pendingExport = ready
                pendingExportLease = stateHolder.leaseWorkspaceFile(ready.file)
                exporter.launch(ready.name)
            }
        }
    ) { contentPadding ->
        if (file == null) {
            WorkspaceFilePreviewLoadingContent(
                stateHolder.conversationFileIsOpening,
                stateHolder.workspaceFilePreviewError ?: stateHolder.platformError,
                contentPadding,
                stateHolder.workspaceFilePreviewProgress
            )
        } else if (html != null && !showsHtmlSource) {
            WorkspaceHtmlPreviewContent(html, isActive = !htmlFullScreen, modifier = Modifier.padding(contentPadding))
        } else {
            val external = { openWorkspaceFileExternally(context, stateHolder, file) }
            val images = rememberDshMarkdownImages(stateHolder, file.sessionId)
            androidx.compose.runtime.CompositionLocalProvider(LocalDshMarkdownImages provides images) {
                if (html != null) {
                    WorkspaceCodePreviewContent(file, external, contentPadding, panelSource)
                } else {
                    WorkspaceFilePreviewContent(file, external, contentPadding, onInstall = { requestApkInstall(file) }, panelSource = panelSource)
                }
            }
        }
    }
    if (file != null && html != null && htmlFullScreen) {
        WorkspaceHtmlFullscreen(file.name, html, onDismiss = { htmlFullScreen = false })
    }
}

@Composable
internal fun WorkspaceFilePreviewContent(
    file: AndroidWorkspaceLocalFile,
    onOpenExternal: () -> Unit,
    contentPadding: PaddingValues,
    onInstall: (() -> Unit)? = null,
    panelSource: Boolean? = null
) {
    androidx.compose.runtime.key(file.file) {
        if (file.isApk()) {
            // BottomSheet 自有窗口可能保留系统主题；玻璃控件须跟随预览的实际主题。
            val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            val configuration = Configuration(LocalConfiguration.current).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                DshLiquidGlassHost(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    background = { backdrop ->
                        Box(backdrop.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                    }
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val compact = maxHeight < 300.dp
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (compact) 16.dp else 24.dp),
                            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            FileTypeIcon(FileIconCatalog.resolve(file.name, file.mediaType), Modifier.size(if (compact) 48.dp else 64.dp))
                            Text(
                                file.name,
                                modifier = Modifier.widthIn(max = 320.dp).testTag("workspace-apk-name"),
                                textAlign = TextAlign.Center,
                                fontSize = 15.sp,
                                lineHeight = 20.sp
                            )
                            DshGlassButton(
                                description = appText("安装"),
                                onClick = { onInstall?.invoke() },
                                enabled = onInstall != null,
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.widthIn(min = 96.dp).heightIn(min = 44.dp)
                                    .testTag("workspace-apk-install")
                            ) {
                                Text(
                                    appText("安装"),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (onInstall != null) 1f else 0.3f),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        } else when (workspacePreviewKind(file.name, file.mediaType)) {
            WorkspacePreviewKind.IMAGE -> WorkspaceImagePreviewContent(file, onOpenExternal, contentPadding)
            WorkspacePreviewKind.VIDEO -> WorkspaceVideoPreviewContent(file, onOpenExternal, contentPadding)
            WorkspacePreviewKind.CODE -> WorkspaceCodePreviewContent(file, onOpenExternal, contentPadding, panelSource)
            WorkspacePreviewKind.PDF -> WorkspacePdfPreviewContent(file, onOpenExternal, contentPadding)
            WorkspacePreviewKind.EXTERNAL -> Column(
                Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FileTypeIcon(FileIconCatalog.resolve(file.name, file.mediaType), Modifier.size(64.dp))
                Text(appText("此文件可使用其他应用打开或保存。"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onOpenExternal) { Text(appText("使用其他应用打开")) }
            }
        }
    }
}

@Composable
internal fun WorkspaceFilePreviewLoadingContent(isLoading: Boolean, error: String?, contentPadding: PaddingValues, progress: Float) {
    Column(
        Modifier.fillMaxSize().padding(contentPadding).padding(24.dp).testTag("workspace-preview-loading"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        Text(
            if (isLoading) appText("正在加载中") else error ?: appText("文件加载失败"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (isLoading) {
            WorkspaceLoadingLogo()
            Text(
                "${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                modifier = Modifier.testTag("workspace-preview-progress"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
            )
        }
    }
}

/** 与 iOS 一致的预览栏：关闭、居中可换行文件名，以及保存菜单。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceFilePreviewSheet(
    file: AndroidWorkspaceLocalFile?,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)? = null,
    fileName: String = file?.name.orEmpty(),
    onExpandHtml: (() -> Unit)? = null,
    onToggleHtmlSource: (() -> Unit)? = null,
    showsHtmlSource: Boolean = false,
    enableEdgeDismiss: Boolean = false,
    inlinePanel: Boolean = false,
    onPanelBack: (() -> Unit)? = null,
    panelPath: String? = null,
    onToggleMarkdown: (() -> Unit)? = null,
    markdownSource: Boolean = false,
    overlay: @Composable BoxScope.(PaddingValues) -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    if (inlinePanel && onPanelBack != null) {
        DshMenuColumnHost {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                WorkspacePanelBar(onPanelBack, onDismiss, preview = true) {
                    WorkspacePreviewMenu(
                        fileName, onSave, onExpandHtml, onToggleHtmlSource, showsHtmlSource,
                        panelPath = panelPath, onToggleMarkdown = onToggleMarkdown, markdownSource = markdownSource
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    content(PaddingValues(0.dp))
                    overlay(PaddingValues(0.dp))
                }
            }
        }
        return
    }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val closeWithAnimation = rememberWorkspaceSheetDismiss(sheetState, onDismiss)
    val density = LocalDensity.current
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    var headerHeight by remember { mutableStateOf(76.dp) }
    if (inlinePanel) {
        DshMenuColumnHost {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                content(PaddingValues(top = headerHeight))
                overlay(PaddingValues(top = headerHeight))
                WorkspaceFilePreviewHeader(
                    fileName, onDismiss,
                    Modifier.onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                    onSave, onExpandHtml, onToggleHtmlSource, showsHtmlSource
                )
            }
        }
        return
    }
    ModalBottomSheet(
        modifier = Modifier.adaptiveSheetBounds(),
        sheetMaxWidth = adaptiveSheetWidth(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = true,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        // 顶部留白由固定的高度预算处理，避免 Material 随拖动位置重新消费顶部边距。
        contentWindowInsets = { safeInsets.only(WindowInsetsSides.Horizontal) },
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = !dark,
            isAppearanceLightNavigationBars = !dark
        )
    ) {
        DshMenuColumnHost {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val topGap = maxOf(maxHeight * 0.06f, with(density) { safeInsets.getTop(this).toDp() } + 8.dp)
                Box(
                    Modifier.fillMaxWidth().height((maxHeight - topGap).coerceAtLeast(0.dp))
                        .workspaceHtmlEdgeDismiss(enableEdgeDismiss, closeWithAnimation)
                        .testTag("workspace-file-preview-sheet")
                        .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Bottom))
                ) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                            .nestedScroll(WorkspacePreviewScrollBoundary)
                            .pointerInput(headerHeight) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (down.position.y < headerHeight.toPx()) return@awaitEachGesture
                                    // 正文未处理的竖向拖动在此结束，标题区域仍可拖动面板。
                                    val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                                        change.consume()
                                    }
                                    if (drag != null) verticalDrag(drag.id) { it.consume() }
                                }
                            }
                    ) {
                        content(PaddingValues(top = headerHeight))
                    }
                    overlay(PaddingValues(top = headerHeight))
                    WorkspaceFilePreviewHeader(
                        fileName, closeWithAnimation,
                        Modifier.onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                        onSave, onExpandHtml, onToggleHtmlSource, showsHtmlSource
                    )
                }
            }
        }
    }
}

private object WorkspacePreviewScrollBoundary : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        Offset(0f, available.y)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
        Velocity(0f, available.y)
}

@Composable
private fun WorkspaceFilePreviewHeader(
    fileName: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSave: (() -> Unit)? = null,
    onExpandHtml: (() -> Unit)? = null,
    onToggleHtmlSource: (() -> Unit)? = null,
    showsHtmlSource: Boolean = false
) {
    Row(
        modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .testTag("workspace-preview-header").padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WorkspaceSheetIconButton(R.drawable.ic_close, appText("关闭文件预览"), onDismiss)
        Text(
            fileName,
            modifier = Modifier.weight(1f).testTag("workspace-preview-title"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        WorkspacePreviewMenu(fileName, onSave, onExpandHtml, onToggleHtmlSource, showsHtmlSource)
    }
}

@Composable
private fun WorkspacePreviewMenu(
    fileName: String,
    onSave: (() -> Unit)?,
    onExpandHtml: (() -> Unit)?,
    onToggleHtmlSource: (() -> Unit)?,
    showsHtmlSource: Boolean,
    panelPath: String? = null,
    onToggleMarkdown: (() -> Unit)? = null,
    markdownSource: Boolean = false
) {
    var showsMenu by remember(fileName) { mutableStateOf(false) }
    Box {
        if (panelPath != null) {
            WorkspacePanelTitle(fileName, panelPath, Modifier.testTag("workspace-preview-title")
                .clickable(enabled = onSave != null, onClickLabel = appText("文件菜单")) { showsMenu = true })
        } else {
            WorkspaceSheetIconButton(R.drawable.ic_more_horizontal, appText("文件菜单"), { showsMenu = true })
        }
        DshMenu(
            expanded = showsMenu,
            onDismissRequest = { showsMenu = false },
            modifier = Modifier.width(232.dp).testTag("workspace-preview-menu"),
            offset = DpOffset(0.dp, 8.dp)
        ) {
            if (onToggleMarkdown != null) {
                DshMenuItem(
                    text = { Text(if (markdownSource) appText("预览") else appText("查看源码"), fontSize = 17.sp) },
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    onClick = {
                        showsMenu = false
                        onToggleMarkdown()
                    }
                )
            }
            if (onExpandHtml != null) {
                DshMenuItem(
                    text = { Text(appText("全屏查看"), fontSize = 17.sp) },
                    modifier = Modifier.testTag("workspace-html-fullscreen"),
                    leadingIcon = { HtmlPreviewMenuIcon(R.drawable.ic_html_enter_fullscreen, 19.dp) },
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    onClick = {
                        showsMenu = false
                        onExpandHtml()
                    }
                )
            }
            if (onToggleHtmlSource != null) {
                DshMenuItem(
                    text = { Text(if (showsHtmlSource) appText("预览网页") else appText("查看源码"), fontSize = 17.sp) },
                    leadingIcon = {
                        if (showsHtmlSource) {
                            HtmlPreviewMenuIcon(R.drawable.ic_map_globe, 20.dp)
                        } else {
                            HtmlPreviewMenuIcon(R.drawable.ic_html_source, 26.dp)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    onClick = {
                        showsMenu = false
                        onToggleHtmlSource()
                    }
                )
            }
            val saveIcon: @Composable () -> Unit = {
                Icon(
                    painterResource(R.drawable.ic_save_to_files), appText("保存到文件"),
                    Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface
                )
            }
            DshMenuItem(
                text = { Text(appText("保存"), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface) },
                leadingIcon = if (onToggleHtmlSource != null) {
                    { HtmlPreviewMenuIcon(R.drawable.ic_log_download, 18.dp, appText("保存到文件")) }
                } else null,
                trailingIcon = if (onToggleHtmlSource == null) saveIcon else null,
                contentPadding = PaddingValues(horizontal = 20.dp),
                enabled = onSave != null,
                onClick = {
                    showsMenu = false
                    onSave?.invoke()
                }
            )
        }
    }
}

@Composable
private fun HtmlPreviewMenuIcon(icon: Int, size: Dp, description: String? = null) {
    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), description, Modifier.size(size), tint = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun WorkspacePdfPreviewSheet(
    file: AndroidWorkspaceLocalFile,
    onDismiss: () -> Unit,
    onOpenExternal: () -> Unit,
    onSave: (() -> Unit)? = null
) {
    WorkspaceFilePreviewSheet(file, onDismiss, onSave) { contentPadding ->
        WorkspacePdfPreviewContent(file, onOpenExternal, contentPadding)
    }
}

@Composable
internal fun WorkspacePdfPreviewContent(file: AndroidWorkspaceLocalFile, onOpenExternal: () -> Unit, contentPadding: PaddingValues) {
    var pageCount by remember(file.file) { mutableIntStateOf(0) }
    var error by remember(file.file) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val currentPage by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val page = layout.visibleItemsInfo.maxByOrNull { item ->
                (min(item.offset + item.size, layout.viewportEndOffset) - maxOf(item.offset, 0)).coerceAtLeast(0)
            }
            (page?.index ?: 0) + 1
        }
    }
    LaunchedEffect(file.file) {
        try {
            pageCount = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file.file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { it.pageCount }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = appText("无法预览 PDF：%1\$s", failure.localizedMessage)
        }
    }
    Box(Modifier.fillMaxSize()) {
        when {
            error != null -> Column(
                Modifier.fillMaxSize().padding(contentPadding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(error.orEmpty())
                TextButton(onClick = onOpenExternal) { Text(appText("使用系统应用打开")) }
            }
            pageCount == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("workspace-pdf-pages"),
                    contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(pageCount, key = { it }) { page -> WorkspacePdfPage(file, page) }
                }
            }
        }
        if (pageCount > 0 && error == null) {
            Row(
                modifier = Modifier.align(Alignment.TopStart)
                    .padding(start = 16.dp, top = contentPadding.calculateTopPadding() + 12.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("workspace-pdf-page-indicator"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(painterResource(R.drawable.ic_pdf_pages), null, Modifier.size(18.dp))
                Text("$currentPage/$pageCount", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun WorkspacePdfPage(file: AndroidWorkspaceLocalFile, page: Int) {
    var image by remember(file.file, page) { mutableStateOf<Bitmap?>(null) }
    var error by remember(file.file, page) { mutableStateOf<String?>(null) }
    LaunchedEffect(file.file, page) {
        try {
            image = withContext(Dispatchers.IO) {
                // LazyColumn 仅为可见及预取页生成位图，离屏页随组合回收；避免整份 PDF 常驻内存。
                ParcelFileDescriptor.open(file.file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        renderer.openPage(page).use { pdfPage ->
                            val scale = min(1600f / pdfPage.width, 2200f / pdfPage.height).coerceAtMost(2f)
                            val bitmap = Bitmap.createBitmap(
                                (pdfPage.width * scale).toInt().coerceAtLeast(1),
                                (pdfPage.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            bitmap.eraseColor(AndroidColor.WHITE)
                            pdfPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        }
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = appText("第 %1\$s 页无法预览：%2\$s", page + 1, failure.localizedMessage)
        }
    }
    val bitmap = image
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp)
            .aspectRatio(bitmap?.let { it.width.toFloat() / it.height } ?: (1f / 1.414f))
            .background(androidx.compose.ui.graphics.Color.White),
        contentAlignment = Alignment.Center
    ) {
        when {
            bitmap != null -> Image(bitmap.asImageBitmap(), appText("第 %1\$s 页", page + 1), Modifier.fillMaxSize())
            error != null -> Text(error.orEmpty(), Modifier.padding(16.dp), color = androidx.compose.ui.graphics.Color.DarkGray)
            else -> CircularProgressIndicator()
        }
    }
}
