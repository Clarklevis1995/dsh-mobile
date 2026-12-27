package com.clarklevis.dsh.android.ui

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.clarklevis.dsh.android.R
import com.clarklevis.dsh.android.localization.appText
import java.lang.ref.WeakReference
import java.text.DateFormat
import java.util.Date

private val blue = Color(0xff266af5)
private val group = RoundedCornerShape(20.dp)
private val cardColor: Color @Composable get() =
    if (MaterialTheme.colorScheme.surface.luminance() > .5) Color.White else Color(0xff1c1c1e)
private val secondary: Color @Composable get() = LocalContentColor.current.copy(alpha = .55f)

@Composable
private fun Glyph(id: Int, size: Int = 21, color: Color = blue) {
    Icon(painterResource(id), null, Modifier.size(size.dp), tint = color)
}

@Composable
private fun Modifier.videoGlassPress(interactions: MutableInteractionSource, pressedScale: Float = 1.07f): Modifier {
    if (LocalUiEffectsReduced.current) return this
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f, label = "videoAction")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** 只折射按钮底色，玻璃层不采样视频，也不参与内容高度测量。 */
@Composable
private fun VideoGlassSurface(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    capsule: Boolean = false,
    prominent: Boolean = false,
    interactions: MutableInteractionSource = remember { MutableInteractionSource() },
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = if (capsule) CircleShape else group
    val dark = cardColor != Color.White
    val base = if (dark) Color(0xff1c1c1e) else Color(0xfff2f2f7)
    Box(modifier.videoGlassPress(interactions, 1.018f)
        .graphicsLayer { alpha = if (enabled) 1f else .48f }
        .then(if (onClick == null) Modifier else Modifier.clickable(
            interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick
        )), contentAlignment = Alignment.Center) {
        DshLiquidGlassHost(
            modifier = Modifier.matchParentSize(),
            background = { Box(it.fillMaxSize().background(base, shape)) }
        ) {
            val glass = Modifier.fillMaxSize().dshGlassControl(shape, dark, shadowStrength = .55f)
            Box(if (prominent) glass.background(Brush.verticalGradient(
                0f to Color(0xff4a89ff), .12f to blue.copy(alpha = .97f), 1f to blue
            )) else glass)
        }
        content()
    }
}

@Composable
private fun Caption(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, color = secondary, fontSize = 13.sp, lineHeight = 17.sp)
}

@Composable
private fun Title(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
}

@Composable
private fun VideoButton(
    label: String,
    prominent: Boolean = false,
    enabled: Boolean = true,
    fullWidth: Boolean = true,
    click: () -> Unit,
) {
    VideoGlassSurface(
        modifier = if (fullWidth) Modifier.fillMaxWidth() else Modifier,
        enabled = enabled, capsule = true, prominent = prominent, onClick = click
    ) {
        Text(label, Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            color = if (prominent) Color.White else LocalContentColor.current,
            fontSize = 17.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ComputerVideoCard(video: ComputerVideoController) {
    val s = video.status
    if (!s.visible) return
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(group).background(cardColor)
        .border(.7.dp, secondary.copy(alpha = .22f), group).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (s.phase) {
            "ended" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(R.drawable.cu_check, color = Color(0xff32bc59))
                Title(appText("电脑操作已结束"), Modifier.weight(1f))
                Caption(s.host, Modifier.widthIn(max = 132.dp))
            }
            "pausing", "resuming" -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = blue, strokeWidth = 2.dp)
                    Title(if (s.phase == "pausing") appText("正在暂停 Agent…") else appText("正在交还控制权…"))
                }
                Caption(appText("等待电脑确认，请暂时不要操作。"))
            }
            "paused" -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.background(Color(0x1aff9500), RoundedCornerShape(14.dp)).padding(9.dp)) {
                        Glyph(R.drawable.cu_hand, 25, Color(0xffff9500))
                    }
                    Column { Title(appText("Agent 已暂停")); Caption(s.host) }
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Glyph(R.drawable.cu_lockkeyhole, 16, secondary)
                    Caption(appText("接管期间不再更新窗口快照。"))
                }
                if (s.canResume) {
                    VideoButton(appText("交还给 Agent"), prominent = true) { video.page = "resume" }
                    val uu = remember(context) { context.packageManager.getLaunchIntentForPackage("com.netease.uuremote") }
                    if (uu != null) VideoButton(appText("打开 UU 远程")) { runCatching { context.startActivity(uu) } }
                }
            }
            "offline" -> {
                Title(appText("连接已断开，尚未确认电脑状态"))
                VideoButton(appText("重新连接并检查状态"), prominent = true) { video.retry++ }
            }
            else -> {
                val unavailable = s.phase == "unavailable"
                val interactions = remember { MutableInteractionSource() }
                Column(Modifier.fillMaxWidth().testTag("computer.video.preview")
                    .clickable(interactions, indication = null, role = Role.Button) { video.preview() },
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    VideoGlassSurface(interactions = interactions) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Glyph(if (unavailable) R.drawable.cu_lockkeyhole else R.drawable.cu_monitor)
                            Title(appText("Agent 正在操作电脑"), Modifier.weight(1f))
                            Glyph(R.drawable.cu_chevronright, 18, secondary)
                        }
                    }
                    if (unavailable) Caption(appText("当前窗口无法预览，已隐藏快照。"))
                    else if (!video.pip) FrameBox {
                        val bitmap = video.snapshot
                        if (bitmap == null) Spinner()
                        else Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Caption(s.host, Modifier.weight(1f))
                        Caption(if (video.snapshot == null) s.app else
                            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(video.timestamp)) + "  " + appText("快照"),
                            Modifier.widthIn(max = 155.dp))
                    }
                }
                if ((video.pip || unavailable) && s.canPause) {
                    VideoButton(appText("接管电脑")) { video.page = "pause" }
                }
            }
        }
    }
}

@Composable
private fun Spinner() {
    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = blue)
}

@Composable
private fun FrameBox(maxWidth: Dp = Dp.Infinity, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.widthIn(max = maxWidth).fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp))
        .background(secondary.copy(alpha = .06f)), contentAlignment = Alignment.Center, content = content)
}

@Composable
private fun VideoSurface(video: ComputerVideoController) {
    val s = video.status
    val ratio = if (s.width > 0 && s.height > 0) s.width.toFloat() / s.height else 16f / 9
    AndroidView(modifier = Modifier.aspectRatio(ratio), factory = { context ->
        TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                var output: Surface? = null
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
                    output = Surface(texture)
                    video.output(output)
                }
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    video.detach(output)
                    output?.release()
                    output = null
                    return true
                }
                override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = Unit
                override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
            }
        }
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComputerVideoSheet(video: ComputerVideoController) {
    val page = video.page
    if (page.isEmpty()) return
    val preview = page == "preview"
    val returning = page == "resume"
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val size = adaptiveWindowSize()
    val budget = (size.height - safe.calculateTopPadding() - 12.dp).coerceAtLeast(1.dp)
    val density = LocalDensity.current
    val desired = if (density.fontScale > 1.3f) budget
        else (if (preview && size.width >= 600.dp) 710.dp else if (preview) 564.dp
            else if (returning) 342.dp else 394.dp) + safe.calculateBottomPadding()
    val height = minOf(budget, desired, if (size.width >= 600.dp) 740.dp else budget)
    val background = if (cardColor == Color.White) Color(0xfff2f2f7) else Color.Black
    ModalBottomSheet(
        onDismissRequest = video::dismiss, sheetMaxWidth = adaptiveSheetWidth(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null, shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = background, contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        CompositionLocalProvider(LocalDensity provides density) {
            DshMenuHost {
                Column(Modifier.fillMaxWidth().height(height)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)
                        .size(36.dp, 5.dp).background(secondary.copy(alpha = .24f), CircleShape))
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Title(when (page) {
                            "preview" -> appText("查看电脑操作")
                            "resume" -> appText("交还给 Agent？")
                            else -> appText("接管电脑")
                        }, Modifier.padding(horizontal = 54.dp))
                        DshLiquidGlassHost(
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(48.dp),
                            background = { Box(it.fillMaxSize().background(background)) }
                        ) {
                            val press = remember { MutableInteractionSource() }
                            DshGlassButton(appText("关闭"), video::dismiss,
                                Modifier.align(Alignment.Center).size(38.dp).videoGlassPress(press),
                                appearanceDark = cardColor != Color.White, interactionSource = press, shadowStrength = .35f) {
                                Icon(painterResource(R.drawable.ic_close), null, Modifier.size(24.dp))
                            }
                        }
                    }
                    key(page) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(15.dp)) {
                            if (preview) Preview(video) else Confirm(video, returning)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(icon: Int, title: String, detail: String, enabled: Boolean = true, action: (() -> Unit)? = null) {
    val row = @Composable {
        Row(Modifier.fillMaxWidth().heightIn(min = 74.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Glyph(icon, 25)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Title(title)
                Caption(detail)
            }
            if (action != null) Glyph(R.drawable.cu_chevronright, 18, secondary)
        }
    }
    if (action == null) row()
    else VideoGlassSurface(enabled = enabled, onClick = action, content = row)
}

@Composable
private fun Preview(video: ComputerVideoController) {
    val s = video.status
    val activity = LocalActivity.current
    val supportsPip = Build.VERSION.SDK_INT >= 26 &&
        activity?.packageManager?.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) == true
    Column(Modifier.fillMaxWidth().background(cardColor, group).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Title(s.host, Modifier.weight(1f))
            Box(Modifier.size(7.dp).background(if (video.playing) Color(0xff32bc59) else secondary, CircleShape))
            Caption(s.app, Modifier.padding(start = 6.dp).widthIn(max = 140.dp))
        }
        val size = adaptiveWindowSize()
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val available = size.height - safe.calculateTopPadding() - safe.calculateBottomPadding()
        val frameWidth = ((available - 167.dp).coerceAtLeast(112.dp) * (16f / 9))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FrameBox(frameWidth) {
                if (s.phase == "unavailable") VideoButton(appText("预览不可用，点按重试"), fullWidth = false) {
                    video.command("live")
                } else {
                    if (!video.pip) VideoSurface(video)
                    if (!video.playing) Spinner()
                }
            }
        }
        Row {
            Caption(if (video.playing) appText("实时画面") else appText("等待窗口画面"), Modifier.weight(1f))
            Caption(appText("仅共享当前窗口"))
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ActionRow(R.drawable.cu_pictureinpicture2, appText("小窗观看"),
            if (supportsPip) appText("在系统画中画中查看操作") else appText("当前设备不支持画中画"),
            supportsPip && video.playing && !video.pip) {
            if (activity != null) ComputerVideoPipActivity.launch(activity, video)
        }
        ActionRow(R.drawable.cu_hand, appText("接管电脑"),
            if (s.canPause) appText("暂停 Agent，由你操作电脑") else appText("需在网关的设备权限中允许接管"),
            s.canPause) { video.page = "pause" }
    }
    Caption(if (video.pipError) appText("无法开启画中画，请继续在此观看。") else appText("关闭预览后，Agent 会继续操作。"))
}

@Composable
private fun Confirm(video: ComputerVideoController, returning: Boolean) {
    Column(Modifier.fillMaxWidth().background(cardColor, group)) {
        if (returning) ActionRow(R.drawable.cu_monitor, appText("请先停止操作电脑。"),
            appText("交还后，Agent 会重新查看当前窗口，保留你的修改并继续任务。"))
        else {
            ActionRow(R.drawable.cu_pause, appText("先暂停 Agent"), appText("停止当前轮次，等待电脑确认输入已结束。"))
            HorizontalDivider(Modifier.padding(start = 55.dp), thickness = .5.dp)
            ActionRow(R.drawable.cu_hand, appText("由你操作电脑"), appText("操作完成后，请回到这里交还控制权。"))
        }
    }
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VideoButton(if (returning) appText("已停止操作，交还给 Agent") else appText("暂停 Agent 并接管"),
            prominent = true, enabled = if (returning) video.status.canResume else video.status.canPause) {
            video.command(if (returning) "resume" else "pause")
            video.dismiss()
        }
        VideoButton(if (returning) appText("暂不交还") else appText("继续观看")) {
            if (returning) video.dismiss() else video.preview()
        }
    }
}

/** Only the decoder surface enters PiP. Conversation and credentials stay in the parent activity. */
class ComputerVideoPipActivity : ComponentActivity() {
    private var model: ComputerVideoController? = null
    private var entered = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val video = pending?.get()
        pending = null
        if (video == null || !video.pip || Build.VERSION.SDK_INT < 26) { finish(); return }
        model = video
        setContent {
            DshMenuHost {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    VideoSurface(video)
                }
            }
            LaunchedEffect(video.pip) { if (!video.pip) finish() }
        }
        window.decorView.post {
            if (isFinishing) return@post
            val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            entered = runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
            if (!entered) { video.pipError = true; finish() }
        }
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (entered && !isInPictureInPictureMode) finish()
    }
    override fun onStop() {
        super.onStop()
        if (entered) finish()
    }
    override fun onDestroy() {
        model?.let {
            if (it.pip) {
                it.pip = false
                if (!entered) it.page = "preview" else if (it.page.isEmpty()) it.command("snapshot")
            }
        }
        super.onDestroy()
    }
    companion object {
        private var pending: WeakReference<ComputerVideoController>? = null
        internal fun launch(activity: android.app.Activity, video: ComputerVideoController) {
            pending = WeakReference(video)
            video.pip = true
            video.page = ""
            runCatching { activity.startActivity(Intent(activity, ComputerVideoPipActivity::class.java)) }
                .onFailure { video.pip = false; video.page = "preview"; video.pipError = true }
        }
    }
}
