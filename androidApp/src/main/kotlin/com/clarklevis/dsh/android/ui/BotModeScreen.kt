package com.clarklevis.dsh.android.ui

import android.app.Activity
import android.net.Uri
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import com.clarklevis.dsh.android.AttachmentLoadState
import com.clarklevis.dsh.android.R
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.android.platform.AndroidImagePreprocessor
import com.clarklevis.dsh.android.platform.AndroidVoiceInputAdapter
import com.clarklevis.dsh.android.platform.AndroidPreparedImage
import com.clarklevis.dsh.android.platform.MarkdownImageAsset
import com.clarklevis.dsh.shared.facade.BotRoleOption
import com.clarklevis.dsh.shared.facade.BotMemory
import com.clarklevis.dsh.shared.facade.BotSchedule
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.clarklevis.dsh.shared.facade.BotAvatarLayout
import com.clarklevis.dsh.shared.facade.BotApprovalColors
import com.clarklevis.dsh.shared.facade.BotBubblePalette
import com.clarklevis.dsh.shared.facade.BotMentionCandidate
import com.clarklevis.dsh.shared.facade.BotMentionDraft
import com.clarklevis.dsh.shared.facade.BotMentionEdit
import com.clarklevis.dsh.shared.facade.BotMentions
import com.clarklevis.dsh.shared.facade.BotChat
import com.clarklevis.dsh.shared.facade.BotChatIndicator
import com.clarklevis.dsh.shared.facade.BotChatImage
import com.clarklevis.dsh.shared.facade.BotChatMessage
import com.clarklevis.dsh.shared.facade.VoiceSendTarget
import com.clarklevis.dsh.shared.facade.BotConfirmation
import com.clarklevis.dsh.shared.facade.BotReplyDecoration
import com.clarklevis.dsh.shared.facade.BotReplyFooter
import com.clarklevis.dsh.shared.facade.BotLiveWork
import com.clarklevis.dsh.shared.facade.BotInteraction
import com.clarklevis.dsh.shared.facade.SharedBotSnapshot
import com.clarklevis.dsh.shared.projection.GenuiSegment
import com.clarklevis.dsh.shared.projection.MarkdownSegment
import com.clarklevis.dsh.shared.protocol.PresentedFile
import com.clarklevis.dsh.shared.protocol.GatewayImageAttachment

internal data class BotColors(
    val background: Color = Color(0xFFF4F1FA),
    val panel: Color = Color(0xFFF2F2F7),
    val row: Color = Color.White,
    val text: Color = Color(0xFF252332),
    val secondary: Color = Color(0xFF8E8E93),
    val cardSecondary: Color = Color(0xFF5C536C),
    val cardAccent: Color = Color(0xFF584190),
    val purple: Color = Color(0xFF7760B4),
    val blue: Color = Color(0xFF2E6BE6),
    val soft: Color = Color(0xFFECE7F7),
    val line: Color = Color(0xFFDAD6E3),
    val glass: Color = Color(0xFF2D2A38),
    val rim: Color = Color(0xFF777184)
)

private val botLightColors = BotColors()
private val botNightColors = BotColors(
    background = Color(0xFF17161F), panel = Color(0xFF211F2A), row = Color(0xFF292733),
    text = Color(0xFFF2EEF6), secondary = Color(0xFFD8D2E1), cardSecondary = Color(0xFFD8D2E1),
    cardAccent = Color(0xFFC8B5E8), purple = Color(0xFFC8B5E8), blue = Color(0xFFA1BFF6),
    soft = Color(0xFF333044), line = Color(0xFF484354)
)
private val botNightUserBubble = Color(0xFF2A3D57)
private val botMessageAvatarSize = 28.dp
private val botMessageAvatarSpacing = 8.dp
@Composable internal fun botColors() = if (isSystemInDarkTheme()) botNightColors else botLightColors
internal val BotDesignColorScheme = lightColorScheme(primary = botLightColors.blue, background = botLightColors.background,
    surface = botLightColors.row, onBackground = botLightColors.text, onSurface = botLightColors.text)

@Composable
internal fun BotModeTheme(enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val night = botNightColors
    val scheme = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.copy(
        primary = night.blue, background = night.background, surface = night.row, onBackground = night.text,
        onSurface = night.text, onSurfaceVariant = night.secondary, surfaceVariant = night.panel,
        surfaceContainer = night.row, surfaceContainerHigh = night.row, outline = night.rim, outlineVariant = night.line
    ) else BotDesignColorScheme
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
internal fun BotDrawerMark(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_bot_drawer_mark),
        contentDescription = null,
        modifier = modifier,
        colorFilter = ColorFilter.tint(botColors().text),
    )
}

/** 首页外壳由 WorkspaceScreen 提供；卡片、菜单、玻璃和弹窗复用项目组件。 */
@Composable
internal fun BotModeScreen(holder: AndroidSharedStateHolder, onStandardMode: () -> Unit,
    openDrawer: () -> Unit = {}, scrollEnabled: Boolean = true,
    header: (@Composable () -> Unit)? = null,
    onChatOpened: (Boolean) -> Unit = {},
    modeWave: WorkspaceModeWave? = null) {
    val state = holder.botSnapshot
    val colors = botColors()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val view = LocalView.current
    val night = isSystemInDarkTheme()
    val chatSurface = if (night) colors.background else Color.White
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }
    LaunchedEffect(holder) { holder.activateBotMode() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(holder, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> holder.setBotForeground(true)
                Lifecycle.Event.ON_PAUSE -> holder.setBotForeground(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            holder.setBotForeground(false)
        }
    }
    val homeListState = rememberLazyListState()
    val navigation = rememberNavController()
    val entry by navigation.currentBackStackEntryAsState()
    val opened = entry?.arguments?.getString("chatId")
    val showingHome = entry == null || entry?.destination?.route == "home"
    var chatSearch by rememberSaveable { mutableStateOf("") }
    var schedules by rememberSaveable { mutableStateOf(false) }
    var roleId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var teamAction by rememberSaveable { mutableStateOf<TeamRequest?>(null) }
    var teamNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(teamNotice) {
        if (teamNotice != null) { kotlinx.coroutines.delay(3000); teamNotice = null }
    }
    var teamFilter by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.sections) {
        if (state.sections.none { it.id == teamFilter }) teamFilter = null
    }
    val editTeam: (TeamRequest) -> Unit = { teamAction = it }
    val roomContext = LocalContext.current
    var disbanding by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.sectionFailed, state.deletedSectionId) {
        if (state.sectionFailed) {
            val message = if (disbanding != null) appText("未能确认解散结果，请同步后核对") else appText("保存失败，请重试")
            android.widget.Toast.makeText(roomContext, message, android.widget.Toast.LENGTH_SHORT).show()
            disbanding = null
            holder.clearSectionError()
        } else if (disbanding != null && state.deletedSectionId == disbanding) {
            teamNotice = appText("团队已解散，成员已保留")
            disbanding = null
        }
    }
    LaunchedEffect(state.roomErrorId) {
        if (state.roomErrorId != null) {
            android.widget.Toast.makeText(roomContext, appText("保存失败，请重试"), android.widget.Toast.LENGTH_SHORT).show()
            holder.clearBotRoomError()
        }
    }
    var memberRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    val role = state.chats.firstOrNull { it.id == roleId && !it.room }
    LaunchedEffect(state.notificationChatId, state.conversation.openedId) {
        (state.notificationChatId ?: state.conversation.openedId)?.let { id ->
            if (state.notificationChatId != null) {
                schedules = false
                roleId = null
                renameRoomId = null
                teamAction = null
                memberRoomId = null
            }
            focus.clearFocus()
            holder.selectBotChat(id)
            navigation.navigate("chat/${Uri.encode(id)}") {
                popUpTo("home")
                launchSingleTop = true
            }
        }
    }
    LaunchedEffect(opened, state.chats, roleId, role?.id) {
        if (opened != null && state.chats.none { it.id == opened }) navigation.popBackStack("home", false)
        if (role == null) roleId = null
    }
    val showProfile: (String) -> Unit = { roleId = it }
    var imagePreview by remember { mutableStateOf<com.clarklevis.dsh.android.platform.MarkdownImageAsset?>(null) }
    BotModeTheme {
        DshMenuHost {
            BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
                val fullHeight = maxHeight + WindowInsets.ime.asPaddingValues().calculateBottomPadding()
                val wide = maxWidth >= 760.dp && fullHeight >= 500.dp && LocalDensity.current.fontScale < 1.5f
                val leftWidth = minOf(440.dp, maxWidth * .38f)
                SideEffect { onChatOpened(!showingHome) }
                val closeChat = { focus.clearFocus(); navigation.popBotPage() }
                val homeHeader: @Composable () -> Unit = header ?: {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WorkspaceHeader(holder.gatewayState, {}, {}, {}, openDrawer, onDarkBackground = false)
                        GatewaySwitcherBar(onDarkBackground = false)
                    }
                }
                val select: (String) -> Unit = { id ->
                    if (navigation.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
                        focus.clearFocus()
                        holder.selectBotChat(id)
                        navigation.pushBotPage("chat/${Uri.encode(id)}")
                    }
                }
                BotNavigationHost(navigation, "home", Modifier.fillMaxSize()) {
                    composable("teams") {
                        BotDestinationSurface(colors.background) {
                            TeamWallet(state, closeChat, { navigation.pushBotPage("roster") }, editTeam, disband = { id ->
                                disbanding = id
                                holder.deleteSection(id)
                            }) {
                                navigation.pushBotPage("team/" + Uri.encode(it))
                            }
                        }
                    }
                    composable("team-members/{teamId}") { page ->
                        val id = requireNotNull(page.arguments?.getString("teamId"))
                        BotDestinationSurface(colors.background) {
                            TeamMemberPicker(holder, id, closeChat)
                        }
                    }
                    composable("team/{teamId}") { page ->
                        val id = page.arguments?.getString("teamId")
                        val team = state.teams.firstOrNull { it.section.id == id }
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { holder.selectBotChat(null) }
                        if (team != null) BotDestinationSurface(colors.background) {
                            TeamDetail(team, state, closeChat, showProfile, select, editTeam, add = {
                                navigation.pushBotPage("team-members/" + Uri.encode(team.section.id))
                            }) {
                                holder.beginTeamConversation(team.section.id)
                                navigation.pushBotPage("group")
                            }
                        } else LaunchedEffect(id) { navigation.popBotPage() }
                    }
                    composable("group") {
                        BotDestinationSurface(chatSurface) { BotConversationPicker(holder, true) { navigation.popBotPage() } }
                    }
                    composable("find") {
                        BotDestinationSurface(chatSurface) { BotConversationPicker(holder, false) { navigation.popBotPage() } }
                    }
                    composable("create") {
                        BotDestinationSurface(chatSurface) {
                            BotManagementFlow(holder, onDismiss = { navigation.popBotPage() }, showRole = showProfile, startCreating = true)
                        }
                    }
                    composable("roster") {
                        BotDestinationSurface(chatSurface) {
                            BotManagementFlow(holder, onDismiss = { navigation.popBotPage() }, showRole = showProfile)
                        }
                    }
                    composable("chat/{chatId}", arguments = listOf(navArgument("chatId") { type = NavType.StringType })) { chatEntry ->
                        val chatId = requireNotNull(chatEntry.arguments?.getString("chatId"))
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                            if (holder.botSnapshot.selectedChatId != chatId) holder.selectBotChat(chatId)
                            holder.consumeBotConversationNavigation(chatId)
                        }
                        BotDestinationSurface(chatSurface) {
                            WorkspaceFilePreviewHost(holder, botChatId = chatId)
                            val backdrop = rememberLayerBackdrop()
                            val density = LocalDensity.current
                            val initialInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() } + 64.dp
                            var topInset by remember(density) { mutableStateOf(initialInset) }
                            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = chatSurface, surface = chatSurface)) {
                                KeyboardDismissHost(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                                    val chat = state.chats.firstOrNull { it.id == chatId }
                                    val personal = chat?.room == false
                                    val header: @Composable () -> Unit = {
                                        BotChatHeader(state, chatId, closeChat, { schedules = true }, holder::refreshBotMode,
                                            showMembers = { memberRoomId = chatId }, showProfile = showProfile) { teamId ->
                                            focus.clearFocus()
                                            if (navigation.previousBackStackEntry?.arguments?.getString("teamId") == teamId) {
                                                navigation.popBotPage()
                                            } else navigation.pushBotPage("team/" + Uri.encode(teamId))
                                        }
                                    }
                                    // 同时采样壁纸和气泡，顶栏只覆盖滚动内容，不挤占消息视口。
                                    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(chatSurface)) {
                                        if (personal && !night) {
                                            HarnessAnimatedBackground(Modifier.fillMaxSize(), animationEnabled = false, lavender = true)
                                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                                                Color(0x85F9F7FF), Color(0xEBFAF9FE), Color(0xDBF9F7FF)
                                            ))))
                                        }
                                        SpeechOutputHost(holder.voiceInput.output, chatId) {
                                            BotChatContent(holder, chatId, colors, Modifier.fillMaxSize(), topInset, showProfile) {
                                                imagePreview = it
                                            }
                                        }
                                    }
                                    val blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !LocalUiEffectsReduced.current
                                    ConversationTopGlass(backdrop, topInset, surfaceAlpha = if (personal && blur) .16f else .95f)
                                    Box(Modifier.onSizeChanged { topInset = with(density) { it.height.toDp() } }) { header() }
                                }
                            }
                        }
                    }
                    composable("home") {
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                            holder.selectBotChat(null)
                        }
                        DshLiquidGlassHost(modifier = Modifier.fillMaxSize(), frostOnOlderDevices = true,
                            workspaceScrollState = homeListState, background = { backdrop ->
                                HarnessAnimatedBackground(backdrop,
                                    animationEnabled = scrollEnabled && !holder.botDesignPreview,
                                    lavender = true, modeWave = modeWave)
                            }) {
                            val chats = state.teamChats(holder.searchBotChats(chatSearch), teamFilter)
                            val safePadding = WindowInsets.safeDrawing.asPaddingValues()
                            val direction = LocalLayoutDirection.current
                            val assistant: @Composable (Modifier) -> Unit = { modifier ->
                                BotAssistantContent(state, colors, modifier, wide, select, { schedules = true },
                                    { navigation.pushBotPage(if (state.hasSectionList) "teams" else "roster") }, holder::refreshBotMode, showProfile)
                            }
                            val chatHeader: @Composable () -> Unit = {
                                BotChatSectionHeader(colors, chats.size, chatSearch,
                                    error = state.conversation.error?.let { state.conversation.errorDetail ?: it }, actions = {
                                    if (state.sections.isNotEmpty()) TeamFilter(state, teamFilter) { teamFilter = it }
                                    BotNewConversationMenu(holder, colors, {
                                        holder.openBotCreation(); navigation.pushBotPage("create")
                                    }, {
                                        holder.beginBotConversation(); navigation.pushBotPage("group")
                                    }, {
                                        if (state.sectionUpdateRequired) teamNotice = appText("请更新并重启主机端网关，然后重新连接。")
                                        else editTeam(TeamRequest())
                                    }, { holder.beginBotConversation(); navigation.pushBotPage("find") })
                                }) { chatSearch = it }
                            }
                            val searching = chatSearch.isNotBlank()
                            if (wide) {
                                Column(
                                    Modifier.fillMaxSize().padding(safePadding).adaptiveContentWidth(AdaptiveLayout.WorkspaceWidth)
                                        .padding(start = 40.dp, top = 18.dp, end = 40.dp),
                                    verticalArrangement = Arrangement.spacedBy(40.dp),
                                ) {
                                    homeHeader()
                                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                                        Column(Modifier.width(leftWidth).verticalScroll(rememberScrollState(), enabled = scrollEnabled)
                                            .padding(bottom = 24.dp)) {
                                            assistant(Modifier.fillMaxWidth())
                                        }
                                        LazyColumn(
                                            Modifier.weight(1f).testTag("bot.wide-chats"),
                                            state = homeListState, userScrollEnabled = scrollEnabled,
                                            contentPadding = PaddingValues(bottom = 24.dp),
                                        ) {
                                            item(key = "bot-chat-heading", contentType = "heading") { chatHeader() }
                                            botChatItems(chats, state, searching, teamFilter != null, select, editTeam) { renameRoomId = it }
                                        }
                                    }
                                }
                            } else {
                                LazyColumn(
                                    Modifier.fillMaxSize().adaptiveContentWidth(AdaptiveLayout.WorkspaceWidth).testTag("bot.home"),
                                    state = homeListState, userScrollEnabled = scrollEnabled,
                                    // 安全区只影响内容初始位置，滚动视口覆盖状态栏和导航栏。
                                    contentPadding = PaddingValues(
                                        start = safePadding.calculateStartPadding(direction) + 22.dp,
                                        top = safePadding.calculateTopPadding() + 18.dp,
                                        end = safePadding.calculateEndPadding(direction) + 22.dp,
                                        bottom = safePadding.calculateBottomPadding() + 16.dp,
                                    ),
                                ) {
                                    item(key = "bot-home-header", contentType = "header") {
                                        Column {
                                            homeHeader()
                                            Spacer(Modifier.height(26.dp))
                                        }
                                    }
                                    item(key = "bot-home-assistant", contentType = "assistant") {
                                        assistant(Modifier.fillMaxWidth().padding(bottom = 16.dp))
                                    }
                                    item(key = "bot-chat-heading", contentType = "heading") { chatHeader() }
                                    botChatItems(chats, state, searching, teamFilter != null, select, editTeam) { renameRoomId = it }
                                }
                            }
                        }
                    }
                }
                imagePreview?.let { image ->
                    val attachment = com.clarklevis.dsh.shared.protocol.GatewayImageAttachment("bot-preview", image.mediaType, image.bytes.size, image.width, image.height, "image." + when (image.mediaType) { "image/jpeg" -> "jpg"; "image/webp" -> "webp"; "image/gif" -> "gif"; "image/bmp" -> "bmp"; else -> "png" })
                    ConversationImagePreviewDialog(ConversationImagePreviewRequest(listOf(attachment), 0),
                        mapOf(attachment.attachmentId to image.image), { imagePreview = null }, { image.bytes }, markdownStyle = true)
                }
                state.chats.firstOrNull { it.room && it.id == memberRoomId }?.let { room ->
                    BotGroupMembersPanel(holder, room, showProfile, { renameRoomId = room.id }) { memberRoomId = null }
                }
                if (showingHome || entry?.destination?.route == "teams") teamNotice?.let { message ->
                    Text(message, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(22.dp)
                        .background(Color.Black.copy(alpha = .78f), CircleShape).padding(horizontal = 24.dp, vertical = 14.dp),
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                teamAction?.let { request ->
                    TeamEditor(holder, request, { teamAction = null }) { saved, created ->
                        teamAction = null
                        if (created) {
                            if (entry?.destination?.route == "home") { teamFilter = null; navigation.navigate("teams") }
                            navigation.navigate("team/" + Uri.encode(saved)) { popUpTo("teams") }
                        } else if (request.move != null) {
                            val member = state.chats.firstOrNull { it.id == request.move }
                            val target = state.sections.firstOrNull { it.id == member?.sectionId }
                            if (member != null) teamNotice = if (target == null)
                                appText("%1\$s已移出团队，保留在全部 Bot", member.name)
                            else appText("%1\$s已加入%2\$s", member.name, target.name)
                            if (entry?.destination?.route == "team/{teamId}") navigation.popBotPage()
                        }
                    }
                }
                state.chats.firstOrNull { it.room && it.id == renameRoomId }?.let { room ->
                    var name by rememberSaveable(room.id) { mutableStateOf(room.name) }
                    RenameSessionDialog(name, { name = it }, { renameRoomId = null }, onSave = {
                        holder.renameBotRoom(room.id, name)
                        renameRoomId = null
                    }, heading = appText("修改群名称"), fieldLabel = appText("群名称"),
                        hint = appText("群名称最多 60 个字符"),
                        canSave = state.canRenameRoom && state.roomSavingId == null &&
                            state.validRoomName(name) && name.trim() != room.name)
                }
                role?.let { BotRolePanel(holder, it, colors) { roleId = null } }
                if (schedules) BotSchedulesPanel(state, holder::refreshBotMode) { schedules = false }

            }
        }
    }
}

/** 每个目的地独立采样背景，转场时不改变仍在退出的上一页材质。 */
@Composable
private fun BotDestinationSurface(surface: Color, content: @Composable () -> Unit) {
    DshLiquidGlassHost(modifier = Modifier.fillMaxSize(), background = {
        Box(it.fillMaxSize().background(surface))
    }) { content() }
}

@Composable
private fun BotAssistantContent(
    state: SharedBotSnapshot, colors: BotColors, modifier: Modifier, wide: Boolean, select: (String) -> Unit,
    schedules: () -> Unit, roster: () -> Unit, refresh: () -> Unit, showProfile: (String) -> Unit,
) {
    val chief = state.chats.firstOrNull { it.id == state.mainBotId }
    val running = state.chats.count { it.running }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(if (wide) 6.dp else 3.dp)) {
            Text(appText("个人助理"), fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = colors.text)
            Text(appText("今天也交给我吧。"), fontSize = 15.sp, lineHeight = 21.sp, color = colors.cardSecondary)
        }
        val chiefName = chief?.name ?: appText("个人助理")
        val chatLabel = chief?.let { appText("与 %1\$s 聊聊", it.name) } ?: appText("与助理聊聊")
        val profileLabel = appText("查看%1\$s详情", chiefName)
        Box(Modifier.fillMaxWidth().botHomeGlass(RoundedCornerShape(22.dp)), contentAlignment = Alignment.CenterStart) {
            Row(Modifier.fillMaxWidth().testTag("bot.start-chat").semantics { contentDescription = chatLabel }
                .clickable(enabled = chief != null, role = Role.Button) { chief?.let { select(it.id) } }
                .padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).padding(start = 44.dp + 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(chiefName, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                    Text(if (chief?.running == true) appText("正在为你推进 %1\$s 件事", running) else appText("随时可以找我聊聊"),
                        fontSize = 12.sp, lineHeight = 17.sp, color = colors.cardAccent)
                }
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.size(44.dp).dshGlassControl(), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_bot_conversation), null, Modifier.size(22.dp, 18.dp), tint = colors.text)
                    }
                    if (chief != null) state.chatIndicator(chief.id)?.let {
                        BotChatStatusMark(chief.id, it, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
            Box(Modifier.padding(start = 18.dp).size(44.dp).testTag("bot.chief")
                .semantics { contentDescription = profileLabel }
                .clickable(enabled = chief != null, role = Role.Button) { chief?.let { showProfile(it.id) } }) {
                BotAvatar(chief, 44.dp, main = true)
            }
        }
        if (!state.connected || !state.supported || state.error != null) {
            BotCard(colors, homeGlass = true) {
                Text(if (!state.connected) appText("连接主机后查看个人助理") else if (!state.supported) appText("请更新主机上的移动网关以使用 Bot 模式") else botErrorText(state.error.orEmpty()), color = colors.cardSecondary, fontSize = 15.sp)
                if (state.connected && state.supported) Text(appText("重新同步"), Modifier.clickable(onClick = refresh).padding(vertical = 6.dp), color = colors.purple)
            }
        }
        if (state.loading && state.chats.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.secondary)
                Text(appText("正在同步助理"), color = colors.secondary, style = SettingsTypography.item)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TeamShortcut(state, Modifier.weight(1.437f).testTag("bot.roster"), roster)
            BotShortcut(appText("定时任务"), state.schedules.size, state.schedules.firstOrNull()?.next?.let { appText("下次 %1\$s", it) } ?: appText("查看安排"), Modifier.weight(1f).testTag("bot.schedules"), schedules)
        }
    }
}

@Composable
internal fun Modifier.botHomeGlass(shape: androidx.compose.ui.graphics.Shape, style: DshGlassStyle = DshGlassStyle.CARD): Modifier {
    val surface = dshWorkspaceGlass(shape, style)
    return if (isSystemInDarkTheme()) surface else surface.background(Color.White.copy(alpha = .62f), shape)
}

@Composable
private fun BotChatSectionHeader(colors: BotColors, resultCount: Int, query: String,
    error: String?, actions: @Composable () -> Unit, onQueryChange: (String) -> Unit) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(appText("聊天"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.text, modifier = Modifier.weight(1f))
            if (query.isNotBlank()) Text(appText("%1\$s 个结果", resultCount), fontSize = 12.sp, color = colors.secondary,
                modifier = Modifier.padding(end = 8.dp))
            actions()
        }
        if (error != null) Text(error, fontSize = 13.sp, color = Color.Red)
        SessionSearch(query, onQueryChange, placeholder = appText("搜索聊天名称或内容"), appearanceDark = false,
            modifier = Modifier.testTag("bot.chat-search"), foreground = colors.text, clearable = true,
            fieldTint = if (isSystemInDarkTheme()) colors.glass else colors.purple.copy(alpha = .20f))
    }
}

@Composable
private fun BotNewConversationMenu(holder: AndroidSharedStateHolder, colors: BotColors,
    createBot: () -> Unit, createGroup: () -> Unit, createSection: () -> Unit, searchBots: () -> Unit) {
    val state = holder.botSnapshot
    var expanded by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(44.dp).dshWorkspaceGlass(CircleShape, DshGlassStyle.CONTROL)
            .testTag("bot.conversation.new")
            .clickable(enabled = !state.conversation.saving, role = Role.Button) { expanded = !expanded },
            contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_add), appText("新建对话"), Modifier.size(24.dp), tint = colors.text)
        }
        if (state.conversation.saving) CircularProgressIndicator(Modifier.size(18.dp).align(Alignment.Center), color = colors.purple, strokeWidth = 2.dp)
        DshMenu(expanded, { expanded = false }, Modifier.width(if (state.hasSectionList) 220.dp else 250.dp).heightIn(max = 520.dp),
            alignToEnd = true, expandFromAnchor = true) {
            DshMenuItem({ Text(appText("新建 Bot"), fontSize = 17.sp) }, { expanded = false; createBot() },
                enabled = state.canCreateBot, minHeight = 44.dp,
                leadingIcon = { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(21.dp)) })
            DshMenuItem({ Text(appText("新建群聊"), fontSize = 17.sp) }, { expanded = false; createGroup() },
                enabled = state.connected && state.writable && state.conversation.supported, minHeight = 44.dp,
                modifier = Modifier.testTag("bot.conversation.group"),
                leadingIcon = { Icon(painterResource(R.drawable.bot_group_avatar), null, Modifier.size(21.dp)) })
            if (state.hasSectionList) DshMenuItem({ Text(appText("新建团队"), fontSize = 17.sp) },
                { expanded = false; createSection() },
                enabled = !state.sectionSaving && (state.canEditSections || state.sectionUpdateRequired), minHeight = 44.dp,
                modifier = Modifier.testTag("bot.conversation.team"),
                leadingIcon = { Icon(painterResource(R.drawable.ic_workspace_session_group), null, Modifier.size(21.dp)) })
            DshMenuItem({ Text(appText("查找 Bot…"), fontSize = 17.sp) }, { expanded = false; searchBots() }, minHeight = 44.dp,
                modifier = Modifier.testTag("bot.conversation.find"),
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp)) })
            if (!state.hasSectionList) {
                HorizontalDivider(color = colors.line.copy(alpha = .45f), thickness = .5.dp)
                state.roster.forEach { bot ->
                    DshMenuItem(text = {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(bot.name, fontSize = 17.sp)
                            if (bot.role.isNotBlank()) Text(bot.role, color = colors.secondary, fontSize = 13.sp)
                        }
                    }, onClick = { expanded = false; holder.beginBotConversation(); holder.openConversationBot(bot.id) },
                        leadingIcon = { BotAvatar(bot, 28.dp, state.isMainBot(bot.id)) }, minHeight = 56.dp,
                        enabled = !state.conversation.saving && (!bot.hidden || state.connected && state.writable && state.conversation.supported),
                        modifier = Modifier.testTag("bot.conversation.open.${bot.id}"))
                }
            }
        }
    }
}

private fun LazyListScope.botChatItems(
    chats: List<BotChat>, state: SharedBotSnapshot, searching: Boolean, filtered: Boolean, select: (String) -> Unit,
    editTeam: (TeamRequest) -> Unit, rename: (String) -> Unit,
) {
    if (chats.isEmpty()) {
        item(key = "bot-chat-empty", contentType = "empty") {
            val colors = botColors()
            Column(Modifier.fillMaxWidth().botHomeGlass(RoundedCornerShape(24.dp), DshGlassStyle.SUBTLE)
                .then(if (searching) Modifier.heightIn(min = 170.dp).testTag("bot.search-empty") else Modifier)
                .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = if (searching) Alignment.CenterHorizontally else Alignment.Start) {
                if (searching) {
                    Text(appText("没有找到相关聊天"), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                    Text(appText("换个关键词试试"), fontSize = 15.sp, lineHeight = 21.sp, color = colors.cardSecondary)
                } else {
                    Text(if (filtered) appText("该团队暂无聊天") else appText("还没有可用的 Bot，请先在主机上配置助理"), fontSize = 15.sp, color = colors.cardSecondary)
                }
            }
        }
        return
    }

    // 限制单个玻璃层的高度。相邻分段使用直边和同样的分割线，长列表仍保持一张卡片的轮廓。
    val sections = chats.chunked(4)
    itemsIndexed(sections, key = { _, section -> "bot-chats-" + section.first().id }, contentType = { _, _ -> "chats" }) { index, section ->
        val colors = botColors()
        val top = if (index == 0) 24.dp else 0.dp
        val bottom = if (index == sections.lastIndex) 24.dp else 0.dp
        val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
        val extraTop = if (index > 0) 12.dp else 0.dp
        val extraBottom = if (index < sections.lastIndex) 12.dp else 0.dp
        val segmentBounds = if (sections.size == 1) Modifier else Modifier.clipToBounds().layout { measurable, constraints ->
            // 把装饰面的内侧边缘移出裁切范围，避免每一段额外绘制一条横向高光。
            val placeable = measurable.measure(constraints)
            val topOffset = extraTop.roundToPx()
            layout(placeable.width, placeable.height - topOffset - extraBottom.roundToPx()) {
                placeable.place(0, -topOffset)
            }
        }
        Column(Modifier.fillMaxWidth().then(segmentBounds).botHomeGlass(shape, DshGlassStyle.SUBTLE)
            .padding(top = extraTop, bottom = extraBottom)) {
            section.forEach { chat ->
                key(chat.id) {
                    BotChatMenuRow(chat, state, colors, select, rename) { editTeam(TeamRequest(move = chat.id)) }
                    if (chat.id != chats.last().id) HorizontalDivider(Modifier.padding(start = 76.dp), thickness = .5.dp,
                        color = if (isSystemInDarkTheme()) colors.line else colors.text.copy(alpha = 0.13f))
                }
            }
        }
    }
}

@Composable
private fun BotChatMenuRow(chat: BotChat, state: SharedBotSnapshot, colors: BotColors,
    select: (String) -> Unit, rename: (String) -> Unit, move: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val canRename = chat.room && state.canRenameRoom
    val canMove = state.canMoveChat(chat.id)
    Box {
        BotChatRow(chat, state, colors, select, if (canRename || canMove) ({ menu = true }) else null)
        if (canRename || canMove) BotContextMenu(menu, { menu = false }) {
            if (canMove) DshMenuItem({ Text(appText("调动团队"), fontSize = 17.sp) }, { menu = false; move() },
                enabled = !state.sectionSaving, minHeight = 44.dp,
                leadingIcon = { Icon(painterResource(R.drawable.ic_folder_outline), null, Modifier.size(20.dp)) })
            if (canRename) DshMenuItem({ Text(appText("重命名"), fontSize = 17.sp) },
                { menu = false; rename(chat.id) }, enabled = state.roomSavingId == null,
                leadingIcon = { Icon(painterResource(R.drawable.ic_session_rename), null, Modifier.size(20.dp)) },
                modifier = Modifier.testTag("bot.room.rename"), minHeight = 44.dp)
        }
    }
}

@Composable
internal fun BoxScope.BotContextMenu(
    expanded: Boolean, dismiss: () -> Unit, overlayItems: Int = 0, content: @Composable ColumnScope.() -> Unit,
) {
    // 长按菜单紧邻群聊行，头像菜单以头像中心为锚点。每项最小高度 44dp，上下各留 8dp。
    val anchorHeight = if (overlayItems == 0) Modifier.fillMaxHeight() else Modifier
    val offsetY = if (overlayItems == 0) 8.dp else -(22.dp * overlayItems + 8.dp)
    Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.width(248.dp).then(anchorHeight)) {
            DshMenu(expanded, dismiss, Modifier.width(248.dp),
                offset = DpOffset(0.dp, offsetY), content = content)
        }
    }
}

@Composable
private fun BotChatRow(chat: BotChat, state: SharedBotSnapshot, colors: BotColors, select: (String) -> Unit,
    onMenu: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onLongClick = onMenu,
        onLongClickLabel = if (state.canMoveChat(chat.id)) appText("调动团队") else if (onMenu != null) appText("重命名") else null, onClick = { select(chat.id) }).testTag("bot.chat.${chat.id}")
        .heightIn(min = 75.dp).padding(start = 14.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BotAvatar(chat, 46.dp, main = chat.id == state.mainBotId, roster = state.chats)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(chat.name, style = TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(chat.preview.ifBlank { if (chat.room) appText("群聊") else chat.role }, style = TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)), fontSize = 15.sp, lineHeight = 21.sp, color = colors.cardSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val indicator = state.chatIndicator(chat.id)
        if (chat.lastAt > 0 || indicator != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (chat.lastAt > 0) {
                    val time = remember(chat.lastAt) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(chat.lastAt.toLong())) }
                    Text(time, style = SettingsTypography.item.copy(fontSize = 11.sp, lineHeight = 13.sp), color = colors.cardSecondary)
                }
                if (indicator != null) BotChatStatusMark(chat.id, indicator)
            }
        }
    }
}

@Composable
private fun BotChatStatusMark(chatId: String, indicator: BotChatIndicator, modifier: Modifier = Modifier) {
    if (indicator.running) {
        val label = appText("运行中")
        Box(modifier.size(20.dp).testTag("bot.running.$chatId").semantics { contentDescription = label },
            contentAlignment = Alignment.Center) {
            StatusIndicatorDot(DshColors.Success, Modifier.size(8.dp))
        }
    } else {
        val label = appText("未读消息：%1\$s", indicator.unreadCount)
        Box(modifier.testTag("bot.unread.$chatId").defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .background(Color(0xFFD6263C), CircleShape).semantics { contentDescription = label }
            .padding(horizontal = 5.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
            Text(indicator.unreadText,
                style = SettingsTypography.item.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold),
                color = Color.White, maxLines = 1, softWrap = false)
        }
    }
}

@Composable private fun BotShortcut(title: String, count: Int, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = botColors()
    Column(modifier.heightIn(min = 88.dp).botHomeGlass(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp, color = colors.text)
            Text(count.toString(), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
        }
        Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = colors.cardSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable private fun BotSectionTitle(title: String, trailing: String, colors: BotColors) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
        Text(trailing, fontSize = 12.sp, lineHeight = 17.sp, color = colors.secondary)
    }
}
@Composable private fun BotCard(
    colors: BotColors,
    onClick: (() -> Unit)? = null,
    vertical: Dp = 16.dp,
    homeGlass: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val surface = if (homeGlass) Modifier.botHomeGlass(shape) else Modifier.clip(shape).background(colors.row)
    Column(modifier.fillMaxWidth().then(surface)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(horizontal = 16.dp, vertical = vertical), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}
@Composable
internal fun BotAvatar(
    chat: BotChat?,
    size: Dp = 28.dp,
    main: Boolean = false,
    roster: List<BotChat> = emptyList(),
) {
    val colors = botColors()
    val members = if (chat?.room == true && chat.image == null) chat.memberIds.mapNotNull { id -> roster.firstOrNull { it.id == id } } else emptyList()
    val seats = BotAvatarLayout.seats(members.size)
    if (seats.isNotEmpty()) {
        val outline = if (isSystemInDarkTheme()) colors.line else Color.White
        Box(Modifier.size(size)) {
            seats.forEachIndexed { index, seat ->
                val part = size * seat.side.toFloat()
                Box(Modifier.offset(size * seat.x.toFloat(), size * seat.y.toFloat()).size(part)
                    .clip(CircleShape).background(colors.soft).border(1.dp, outline, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (index == 3 && members.size > 4) {
                        Text("+${members.size - 3}", fontSize = (part.value * .36f).sp)
                    } else {
                        BotFace(members[index].image, part, members[index].name)
                    }
                }
            }
        }
    } else {
        val face = members.firstOrNull() ?: chat
        BotFace(face?.image, size, face?.name ?: if (main) appText("个人助理") else "?", room = face?.room == true)
    }
}

@Composable
internal fun BotFace(image: String?, size: Dp, name: String? = null, room: Boolean = false, tile: Color? = null) {
    val cache = PluginIconImageCache.shared(LocalContext.current)
    val bitmap by key(image) {
        produceState(cache.peekDataUrl(image), image) { value = cache.loadDataUrl(image) }
    }
    val rendered = bitmap
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (tile != null && (rendered != null || name == null)) {
            Spacer(Modifier.fillMaxSize().background(tile, RoundedCornerShape(size * .28f)))
        }
        if (rendered != null) {
            Image(rendered.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(size / 3)),
                contentScale = if (room) ContentScale.Crop else ContentScale.Fit)
        } else if (name != null) {
            BotAvatarPlaceholder(name, size)
        }
    }
}

@Composable
private fun BotAvatarPlaceholder(name: String, size: Dp) {
    val initial = remember(name) {
        val text = name.trim()
        if (text.isEmpty()) "?" else {
            // 与 Swift Character 一样按完整字素截取，保留组合字符和表情。
            val iterator = android.icu.text.BreakIterator.getCharacterInstance()
            iterator.setText(text)
            text.substring(0, iterator.next())
        }
    }
    val dark = isSystemInDarkTheme()
    val colors = botColors()
    val tint = Brush.linearGradient(listOf(
        Color.White.copy(alpha = if (dark) .12f else .55f),
        colors.purple.copy(alpha = if (dark) .23f else .16f),
        colors.blue.copy(alpha = if (dark) .22f else .18f)
    ))
    val scale = LocalDensity.current.fontScale
    Box(Modifier.size(size).clearAndSetSemantics { }
        .dshAppCardGlass(CircleShape, dark, shadowStrength = 0f)
        .background(tint, CircleShape)
        .border(minOf(1.dp, size * .025f), Color.White.copy(alpha = if (dark) .24f else .75f), CircleShape),
        contentAlignment = Alignment.Center) {
        Text(initial, fontSize = (size.value * .44f / scale).sp, lineHeight = (size.value * .62f / scale).sp,
            maxLines = 1, fontWeight = FontWeight.SemiBold, color = if (dark) colors.text else colors.cardAccent)
    }
}

@Composable
private fun BotChatProfile(state: SharedBotSnapshot, chat: BotChat, showProfile: (String) -> Unit, openTeam: (String) -> Unit) {
    val colors = botColors()
    val team = state.teamForChat(chat.id)
    BoxWithConstraints(Modifier.padding(start = 4.dp, end = 12.dp).widthIn(max = if (team == null) 220.dp else 340.dp).fillMaxWidth()) {
        val teamMaxWidth = minOf(148.dp, maxWidth * .46f)
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).fillMaxHeight().testTag("bot.chat-identity")
                .clickable(role = Role.Button) { showProfile(chat.id) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotAvatar(chat, 36.dp, chat.id == state.mainBotId, state.chats)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(chat.name, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                        color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (with(LocalDensity.current) { 36.sp.toDp() + 2.dp <= 44.dp }) {
                        Text(chat.role.ifEmpty { appText("随时为你效劳") }, fontSize = 12.sp, lineHeight = 15.sp,
                            color = colors.text.copy(alpha = .60f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (team != null) {
                DshGlassButton(team.name, { openTeam(team.id) },
                    Modifier.widthIn(min = 44.dp, max = teamMaxWidth).heightIn(min = 30.dp).testTag("bot.chat-team")) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(team.name, Modifier.weight(1f, fill = false), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            color = colors.purple, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(12.dp), tint = colors.purple)
                    }
                }
            }
        }
    }
}

@Composable
private fun BotChatHeader(
    state: SharedBotSnapshot,
    chatId: String,
    back: () -> Unit,
    schedules: () -> Unit,
    refresh: () -> Unit,
    showMembers: () -> Unit,
    showProfile: (String) -> Unit,
    openTeam: (String) -> Unit,
) {
    val chat = state.chats.firstOrNull { it.id == chatId }
    val colors = botColors()
    var menu by remember { mutableStateOf(false) }
    ConversationTopBar(
        navigationIcon = {
            TopBarCircleButton(R.drawable.ic_back_chevron, appText("返回"), back,
                Modifier.padding(horizontal = 8.dp).testTag("bot.chat-back"))
        },
        title = {
            if (chat != null && !chat.room) BotChatProfile(state, chat, showProfile, openTeam)
            else if (chat?.room == true) Row(Modifier.testTag("bot.chat-identity").clickable(role = Role.Button, onClick = showMembers), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BotAvatar(chat, 36.dp, chatId == state.mainBotId, roster = state.chats)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(chat.name, fontSize = 17.sp, lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(appText("群聊"),
                        fontSize = 12.sp, lineHeight = 17.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        actions = {
            if (chat?.room == true) Box(Modifier.padding(horizontal = 8.dp)) {
                TopBarCircleButton(R.drawable.ic_more_horizontal, appText("更多操作"), { menu = true }, Modifier.testTag("bot.chat-more"))
                DshMenu(menu, { menu = false }, Modifier.width(248.dp), offset = DpOffset(0.dp, (-52).dp), alignToEnd = true) {
                    DshMenuItem(
                        text = { Text(appText("重新同步"), style = SettingsTypography.item) },
                        onClick = { menu = false; refresh() },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_refresh), null, Modifier.size(18.dp)) },
                        contentPadding = PaddingValues(horizontal = 30.dp, vertical = 8.dp),
                        minHeight = 44.dp,
                    )
                    DshMenuItem(
                        text = { Text(appText("定时任务"), style = SettingsTypography.item) },
                        onClick = { menu = false; schedules() },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_drawer_schedule), null, Modifier.size(18.dp)) },
                        contentPadding = PaddingValues(horizontal = 30.dp, vertical = 8.dp),
                        minHeight = 44.dp,
                    )
                }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun BotChatContent(holder: AndroidSharedStateHolder, chatId: String, colors: BotColors,
    modifier: Modifier, topInset: Dp, showProfile: (String) -> Unit,
    onPreviewImage: (com.clarklevis.dsh.android.platform.MarkdownImageAsset) -> Unit) {
    val state = holder.botSnapshot
    val chat = state.chats.firstOrNull { it.id == chatId }
    val roster = remember(state.chats) { state.chats.associateBy { it.id } }
    val palette = remember(state.chats, state.mainBotId) { BotBubblePalette(state.chats, state.mainBotId) }
    val night = isSystemInDarkTheme()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var voiceFlight by remember(chatId) { mutableStateOf<VoiceBubbleFlight?>(null) }
    val destination = voiceFlight?.target?.messageId(state)
    val quoteRequest = remember(chatId) { mutableStateOf<String?>(null) }
    val onReply: (String) -> Unit = remember(quoteRequest) { { quoteRequest.value = it } }
    var question by remember { mutableStateOf<BotInteraction?>(null) }
    var genuiDetails by remember(chatId) { mutableStateOf<String?>(null) }
    val scroll = key(chatId) { rememberLazyListState() }
    var openedToBottom by remember(chatId) { mutableStateOf(false) }
    var pinnedToBottom by remember(chatId) { mutableStateOf(true) }
    var scrollToBottomRequest by remember(chatId) { mutableIntStateOf(0) }
    var programmaticScrolls by remember(chatId) { mutableIntStateOf(0) }
    val latest = state.messages.lastOrNull()
    val showsHistoryLoading = state.historyLoading && state.messages.isEmpty()
    val earlierItemCount = if (state.hasEarlier) 1 else 0
    val firstMessageIndex = earlierItemCount + if (showsHistoryLoading) 1 else 0
    val interactions = state.interactions.filter { it.chatId == chatId }
    val liveWork = state.visibleLiveWork(chatId)
    val hasTimelineContent = latest != null || interactions.isNotEmpty() || liveWork != null
    val lastItemIndex = state.messages.lastIndex + interactions.size + firstMessageIndex + if (liveWork != null) 1 else 0
    val markdownPreloader = rememberDshMarkdownPreloader()
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(chatId) { if (state.selectedChatId != chatId) holder.selectBotChat(chatId) }
    LaunchedEffect(chatId, lastItemIndex, latest?.text) {
        if (!hasTimelineContent || (openedToBottom && !pinnedToBottom && latest?.delivery != "sending")) {
            return@LaunchedEffect
        }
        programmaticScrolls += 1
        try {
            scroll.scrollToTimelineBottom(lastItemIndex, animated = false)
            openedToBottom = true
            pinnedToBottom = true
        } finally {
            programmaticScrolls -= 1
        }
    }
    LaunchedEffect(imeVisible) {
        if (imeVisible) scrollToBottomRequest += 1
    }
    LaunchedEffect(scrollToBottomRequest) {
        if (scrollToBottomRequest == 0 || !hasTimelineContent) return@LaunchedEffect
        programmaticScrolls += 1
        try {
            scroll.scrollToTimelineBottom(lastItemIndex, animated = true)
            pinnedToBottom = true
        } finally {
            programmaticScrolls -= 1
        }
    }
    LaunchedEffect(scroll, openedToBottom) {
        if (!openedToBottom) return@LaunchedEffect
        snapshotFlow {
            Triple(
                scroll.isScrollInProgress,
                isTimelinePinnedToBottom(scroll.layoutInfo.totalItemsCount, scroll.canScrollForward),
                programmaticScrolls > 0
            )
        }.distinctUntilChanged().collect { (isScrolling, pinned, isProgrammatic) ->
            if (shouldPublishPinnedState(isScrolling, pinned, isProgrammatic)) pinnedToBottom = pinned
        }
    }
    val messages by rememberUpdatedState(state.messages)
    LaunchedEffect(scroll, markdownPreloader, firstMessageIndex) {
        snapshotFlow {
            val visible = scroll.layoutInfo.visibleItemsInfo
            val lastIndex = messages.lastIndex
            val first = visible.firstOrNull()?.index?.minus(firstMessageIndex) ?: lastIndex
            val last = visible.lastOrNull()?.index?.minus(firstMessageIndex) ?: lastIndex
            // 按阅读窗口分批预热，避免滚动每经过一行就撤销并重开一轮解析。
            val batchSize = 8
            val start = (first.coerceAtLeast(0) / batchSize * batchSize - batchSize).coerceAtLeast(0)
            val end = ((last.coerceAtLeast(0) / batchSize + 2) * batchSize - 1).coerceAtMost(lastIndex)
            start..end
        }.distinctUntilChanged().collectLatest { range ->
            val current = messages
            if (!range.isEmpty() && range.last < current.size) {
                markdownPreloader.preload(current.subList(range.first, range.last + 1)
                    .filter { !it.streaming && it.text.isNotEmpty() && it.kind != "user" && it.kind != "event" && it.kind != "divider" }
                    .map { it.text })
            }
        }
    }
    val bottomHeight = remember { mutableStateOf(72.dp) }
    val density = LocalDensity.current
    val deliveredBySession = remember(state.messages) {
        state.messages.filter { it.sessionId.isNotEmpty() && it.files.isNotEmpty() }
            .groupBy { it.sessionId }
            .mapValues { (_, messages) -> messages.flatMap { it.files }.distinctBy { it.path }.sortedBy { it.path } }
    }
    ComposerGlassBackdropHost { contentBackdrop ->
        Box(modifier) {
            val personal = chat?.room == false
            BoxWithConstraints(Modifier.fillMaxSize().then(contentBackdrop)
                .then(if (personal) Modifier else Modifier.background(MaterialTheme.colorScheme.surface))
                .imePadding().padding(horizontal = if (personal) 20.dp else 16.dp)) {
                val bubbleAreaWidth = maxWidth.coerceAtMost(if (personal) 748.dp else 780.dp)
                LazyColumn(Modifier.fillMaxSize().testTag("bot.timeline"), state = scroll,
                    contentPadding = ComposerViewportPadding(bottomHeight, topInset + 18.dp, 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state.hasEarlier) item {
                        Text(appText("加载更早消息"), Modifier.clickable(enabled = !state.historyLoading && state.connected && state.supported) { holder.loadEarlierBotMessages() }, color = colors.purple)
                        if (showsHistoryLoading || hasTimelineContent) Spacer(Modifier.height(18.dp))
                    }
                    if (showsHistoryLoading) item {
                        Text(appText("正在读取聊天"), color = colors.secondary)
                        if (hasTimelineContent) Spacer(Modifier.height(18.dp))
                    }
                    items(state.messages, key = { it.id }, contentType = { it.kind }) { message ->
                        if (personal && state.showsPrivateTime(message.id)) {
                            message.timeMs?.let { time ->
                                val label = conversationTimeLabel(time / 1_000.0, includesWeekday = true)
                                Text(if (android.text.format.DateUtils.isToday(time)) appText("今天") + " " + label else label,
                                    Modifier.padding(vertical = 20.dp).testTag("bot.message-time.${message.id}"),
                                    color = colors.text.copy(alpha = .55f), fontSize = 12.sp, lineHeight = 15.sp)
                            }
                        }
                        val decoration = state.replyDecorations[message.id]
                        val footer = decoration?.footer
                        val openFile: (String) -> Unit = { path ->
                            focus.clearFocus()
                            holder.openBotFile(chatId, message.id, path)
                        }
                        val showsBody = message.kind != "file" &&
                            (message.files.isEmpty() || message.text.isNotEmpty() || message.images.isNotEmpty())
                        if (showsBody) {
                            val author = message.botId?.let(roster::get) ?: chat?.takeUnless { it.room || message.activity != null }
                            val containsInlineCode = '`' in message.text ||
                                message.quoteParts.any { it.type == "text" && '`' in it.text }
                            val knownFiles = if (containsInlineCode) deliveredBySession[message.sessionId].orEmpty() else emptyList()
                            BotBubble(holder, message, chat, author, author?.id == state.mainBotId, bubbleAreaWidth,
                                palette.rgb(message.botId ?: author?.id, dark = night), colors, showProfile,
                                onPreviewImage, decoration, onReply, knownFiles, openFile,
                                flight = voiceFlight.takeIf { message.id == destination }, onGenuiDetails = { details ->
                                    focus.clearFocus()
                                    genuiDetails = details
                                })
                        }
                        if (message.files.isNotEmpty()) {
                            Column(
                                Modifier.width(bubbleAreaWidth).padding(
                                    start = (if (personal) 34.dp else botMessageAvatarSize) + botMessageAvatarSpacing,
                                    top = if (showsBody) 8.dp else 0.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                message.files.forEach { file ->
                                    FileReferenceCard(path = file.path, description = file.description, onClick = { openFile(file.path) })
                                }
                                if (footer != null && footer.bubbleSegmentIndex == null) {
                                    BotReplyFooterContent(footer, message.id, colors, onReply, showTime = !personal)
                                }
                            }
                        }
                        if (message.id != latest?.id || interactions.isNotEmpty() || liveWork != null) {
                            Spacer(Modifier.height(if (decoration?.joinsNext == true) 4.dp else 18.dp))
                        }
                    }
                    items(interactions, key = { "interaction-${it.id}" }) { interaction ->
                        BotCard(colors) {
                            Text(appText(if (interaction.kind == "approval") "需要你批准" else "助理在等你回答"), fontSize = 12.sp, color = colors.secondary)
                            Text(interaction.title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            if (interaction.detail.isNotEmpty()) Text(interaction.detail, color = colors.secondary, fontSize = 15.sp)
                            if (interaction.kind == "approval") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(appText("拒绝"), Modifier.clickable { holder.answerBotApproval(interaction.id, false) }, color = Color.Red)
                                Text(appText("仅允许这一次"), Modifier.clickable { holder.answerBotApproval(interaction.id, true) }, color = colors.blue)
                            } else Text(appText("回答"), Modifier.clickable { question = interaction }, color = colors.blue)
                        }
                        if (interaction.id != interactions.lastOrNull()?.id || liveWork != null) Spacer(Modifier.height(18.dp))
                    }
                    if (liveWork != null) {
                        item(key = "bot-live-work", contentType = "live-work") {
                            val author = liveWork.botId?.let(roster::get) ?: chat
                            BotLiveWorkRow(liveWork, author, state.chats, author?.id == state.mainBotId,
                                colors.cardSecondary, Modifier.width(bubbleAreaWidth))
                        }
                    }
                }
            }
            ConversationBottomFade(bottomHeight, Modifier.align(Alignment.BottomCenter))
            ConversationComposerChrome(
                modifier = Modifier.align(Alignment.BottomCenter).adaptiveContentWidth().imePadding(),
                composerModifier = Modifier
                    .onSizeChanged { bottomHeight.value = with(density) { it.height.toDp() } }
                    .navigationBarsPadding(),
                jumpVisible = openedToBottom && hasTimelineContent && !pinnedToBottom,
                jumpButton = {
                    ScrollToBottomButton(isGenerating = chat?.running == true, onClick = { scrollToBottomRequest += 1 })
                }
            ) {
                BotComposer(holder, chatId, quoteRequest) { voiceFlight = it }
            }
            VoiceOverlay(holder.voiceInput, topInset, voiceFlight) { finished ->
                if (voiceFlight === finished) voiceFlight = null
            }
        }
    }
    question?.let { value -> BotQuestionPanel(value, { question = null }) { selected, custom -> holder.answerBotQuestion(value.id, selected, custom); question = null } }
    genuiDetails?.let { GenuiDetailsSheet(it) { genuiDetails = null } }
}

@Composable
private fun BotLiveWorkRow(
    work: BotLiveWork,
    author: BotChat?,
    roster: List<BotChat>,
    main: Boolean,
    color: Color,
    modifier: Modifier,
) {
    val title = appText(when (work.kind) {
        "web-search" -> "上网搜索…"
        "web-read" -> "正在浏览网页…"
        "image" -> "正在生成图片…"
        "switching-folder" -> "正在切换工作文件夹…"
        "thinking" -> "正在思考…"
        else -> "正在处理…"
    })
    val startedAt = remember(work.startedAtMs) {
        val age = work.startedAtMs?.let { (System.currentTimeMillis() - it).coerceAtLeast(0) } ?: 0
        SystemClock.elapsedRealtime() - age
    }
    Row(modifier.testTag("bot.live-work"), horizontalArrangement = Arrangement.spacedBy(botMessageAvatarSpacing),
        verticalAlignment = Alignment.CenterVertically) {
        BotAvatar(author, botMessageAvatarSize, main, roster)
        Text(title, Modifier.weight(1f, fill = false), color = color, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        BotLiveWorkElapsed(startedAt, color)
    }
}

@Composable
private fun BotLiveWorkElapsed(startedAt: Long, color: Color) {
    val seconds by produceState((SystemClock.elapsedRealtime() - startedAt) / 1_000, startedAt) {
        while (true) {
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            value = elapsed / 1_000
            delay(1_000 - elapsed % 1_000)
        }
    }
    Text(appText("· %1\$s 秒", seconds), Modifier.testTag("bot.live-work-elapsed"),
        color = color, fontSize = 14.sp, maxLines = 1, style = TextStyle(fontFeatureSettings = "tnum"))
}

@Composable private fun BotBubble(holder: AndroidSharedStateHolder, message: BotChatMessage, chat: BotChat?, author: BotChat?,
    mainAuthor: Boolean, bubbleAreaWidth: Dp, bubbleRGB: Int, colors: BotColors, showProfile: (String) -> Unit,
    onPreviewImage: (com.clarklevis.dsh.android.platform.MarkdownImageAsset) -> Unit,
    decoration: BotReplyDecoration?, onReply: (String) -> Unit,
    knownFiles: List<PresentedFile>, onOpenFile: (String) -> Unit, flight: VoiceBubbleFlight?, onGenuiDetails: (String) -> Unit) {
    val time = remember(message.timeMs, LocalConfiguration.current) {
        message.timeMs?.let { conversationTimeLabel(it / 1_000.0, includesWeekday = true) }
    }
    if (message.activity != null) {
        Row(Modifier.width(bubbleAreaWidth), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            Text(appText(if (message.activity == "bot-created") "已创建" else "已发消息给"),
                color = colors.secondary, fontSize = 13.sp, lineHeight = 17.sp)
            if (author != null) BotAvatar(author, 18.dp)
            Text(author?.name ?: message.name, Modifier.weight(1f, fill = false),
                color = colors.secondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
        return
    }
    if (message.questionAnswers.isNotEmpty()) {
        BotAnsweredQuestions(message, bubbleAreaWidth, colors)
        return
    }
    if (message.kind == "error") {
        ConversationSystemNotice(appText("生成失败"), message.text, isError = true, modifier = Modifier.width(bubbleAreaWidth))
        return
    }
    if (message.confirmation == null && message.errorCallouts.isNotEmpty()) {
        SelectionContainer {
            ConversationSystemNotice(
                title = message.text,
                text = "",
                isError = true,
                modifier = Modifier.width(bubbleAreaWidth).testTag("bot.error-callouts"),
                errorCallouts = message.errorCallouts,
            )
        }
        return
    }
    val body = message.text.ifEmpty {
        if (message.kind == "divider" && time != null) time
        else appText(when (message.kind) { "view" -> "交互卡片"; "answer" -> "已回答"; "closed" -> "已处理"; else -> "协作动态" })
    }
    if (message.kind in listOf("event", "divider")) { Text(body, color = colors.secondary, fontSize = 12.sp); return }
    val user = message.kind == "user"
    val replyAction = onReply.takeIf { (message.kind == "bot" || message.kind == "post") &&
        !message.streaming && message.text.isNotBlank() }
    val night = isSystemInDarkTheme()
    val footer = decoration?.footer
    val personal = chat?.room == false
    val avatarSize = if (personal) 34.dp else botMessageAvatarSize
    val radius = if (personal) 21.dp else 20.dp
    val shape = RoundedCornerShape(
        topStart = if (decoration?.joinsPrevious == true) 6.dp else radius,
        topEnd = radius,
        bottomStart = if (decoration?.joinsNext == true) 6.dp else radius,
        bottomEnd = radius,
    )
    val parts = message.quoteParts
    val wide = bubbleAreaWidth >= 560.dp
    val maximumBubbleWidth = if (wide) 720.dp else if (user) 292.dp else 352.dp
    // 紧凑窗口和 iOS 一样，为头像与两处间距留出空间，再保留 4 dp 的尾部留白。
    val reservedWidth = if (user) 40.dp else avatarSize + botMessageAvatarSpacing * 2 + (if (wide) 40.dp else 4.dp)
    val width = minOf(maximumBubbleWidth, (bubbleAreaWidth - reservedWidth).coerceAtLeast(0.dp))
    Row(Modifier.width(bubbleAreaWidth).testTag("bot.message.${message.id}"),
        horizontalArrangement = if (user) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Top) {
        if (!user) {
            Box(Modifier.clickable(enabled = author != null, role = Role.Button) { author?.let { showProfile(it.id) } }) {
                BotAvatar(author, avatarSize, mainAuthor)
            }
            Spacer(Modifier.width(botMessageAvatarSpacing))
        }
        Column(Modifier.widthIn(max = width).voiceReveal(flight), horizontalAlignment = if (user) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!user && chat?.room == true && message.name.isNotEmpty()) Text(message.name, color = colors.secondary, fontSize = 12.sp)
            val imageContext = remember(holder, chat?.id, message.sessionId, message.botId, message.images) {
                val refs = message.images.associateBy { "/__bot_image__/" + it.attachmentId }
                val session = message.sessionId.ifEmpty { chat?.id.orEmpty() }
                val load: suspend (String, Boolean) -> com.clarklevis.dsh.android.platform.MarkdownImageAsset = { path, preview ->
                    val ref = refs[path]
                    holder.loadBotImage(ref?.sessionId ?: session, ref?.attachmentId, if (ref == null) path else null, message.botId, preview)
                }
                DshMarkdownImageContext(holder.botImageNamespace + ":" + session + ":" + message.botId,
                    references = refs.mapValues { (_, ref) -> com.clarklevis.dsh.shared.protocol.GatewayImageAttachment(ref.attachmentId, ref.mediaType, 0, ref.width, ref.height, ref.name) },
                    cached = { null }, load = { load(it, true) }, loadOriginal = { load(it, false) }, onPreview = onPreviewImage)
            }
            CompositionLocalProvider(LocalDshMarkdownImages provides imageContext, LocalMessageQuote provides replyAction) {
                val combined = message.hasSentImageCaption
                if (parts.isNotEmpty() && !combined) SentReplyBubble(parts, bubbleTint = botNightUserBubble.takeIf { night },
                    borderTint = Color.Transparent.takeIf { night }, quoteTint = colors.glass.takeIf { night },
                    knownFiles = knownFiles, onOpenFile = onOpenFile)
                val confirmation = message.confirmation
                if (confirmation != null) {
                    BotConfirmationBubble(confirmation, minOf(width, 310.dp), bubbleRGB, colors, shape) {
                        holder.answerBotConfirmation(message.sessionId, confirmation.id, it)
                    }
                } else if (chat != null && message.genuiSegments.isNotEmpty()) {
                    val prose: @Composable (String) -> Unit = { text ->
                        BotBubbleSurface(Modifier.testTag("bot.genui.prose"), user = false, night, bubbleRGB, shape, personal) {
                            DshLazyMarkdownText(text, knownFiles = knownFiles, onOpenFile = onOpenFile,
                                textSizeSp = 17f, wrapContent = true)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        message.genuiSegments.forEachIndexed { index, part ->
                            when (part) {
                                is MarkdownSegment -> if (part.text.isNotBlank()) prose(part.text)
                                is GenuiSegment -> key(part.id) {
                                    GenuiSegmentView(
                                        segment = part,
                                        source = message.text,
                                        markdown = prose,
                                        onAction = { action, version ->
                                            holder.handleBotGenuiAction(chat.id, message.id, part.id, version, action)
                                                ?.let(onGenuiDetails)
                                        },
                                        modifier = Modifier.testTag("bot.genui"),
                                    )
                                }
                            }
                            if (footer != null && footer.bubbleSegmentIndex == index) {
                                BotReplyFooterContent(footer, message.id, colors, onReply, showTime = !personal)
                            }
                        }
                    }
                } else if (combined) {
                    BotBubbleSurface(Modifier.testTag("bot.bubble.${message.id}").voiceDestination(flight), user, night, bubbleRGB, shape, personal) {
                        BotCaptionedPhotos(
                            caption = {
                                if (parts.isNotEmpty()) SentReplyContent(parts, colors.glass.takeIf { night }, knownFiles, onOpenFile)
                                else Text(body, color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp, lineHeight = 24.sp)
                            },
                            photos = { BotAttachmentImages(holder, message, (width - botBubblePadding(personal) * 2).coerceAtLeast(0.dp)) }
                        )
                    }
                } else if (parts.isEmpty() && (message.text.isNotBlank() || message.images.isEmpty())) {
                    BotBubbleSurface(Modifier.testTag("bot.bubble.${message.id}").voiceDestination(flight), user, night, bubbleRGB, shape, personal) {
                        if (user) Text(body, color = if (personal) colors.text else MaterialTheme.colorScheme.onSurface,
                            fontSize = if (personal) 16.sp else 17.sp, lineHeight = if (personal) 20.sp else 24.sp)
                        else DshLazyMarkdownText(body, knownFiles = knownFiles, onOpenFile = onOpenFile,
                            textSizeSp = 17f, wrapContent = true)
                    }
                }
                if (confirmation == null && !combined) BotAttachmentImages(holder, message, width)
                if (!personal && user && time != null) BotMessageTime(time, message.id, colors)
                when (message.delivery) {
                    "unknown" -> UnconfirmedBotMessage(message.id, colors) {
                        chat?.let { holder.dismissUnconfirmedBotMessage(it.id, message.id) }
                    }
                    "sending" -> Text(appText("发送中"), color = colors.secondary, fontSize = 11.sp)
                    "sent" -> Text(appText("已发送"), color = colors.secondary, fontSize = 11.sp)
                }
                if (footer != null && footer.bubbleSegmentIndex == null && message.files.isEmpty()) {
                    BotReplyFooterContent(footer, message.id, colors, onReply, showTime = !personal)
                }
            }
        }
    }
}

@Composable
private fun UnconfirmedBotMessage(messageId: String, colors: BotColors, remove: () -> Unit) {
    var confirming by remember(messageId) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(appText("发送状态待确认"), Modifier.weight(1f, fill = false), color = colors.secondary, fontSize = 12.sp)
        Box(Modifier.testTag("bot.dismiss-unconfirmed.$messageId")
            .clickable(role = Role.Button) { confirming = true }
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp), contentAlignment = Alignment.Center) {
            Text(appText("移除"), color = colors.text, fontSize = 13.sp)
        }
    }
    if (confirming) DshAlertDialog(
        title = appText("移除本地记录？"),
        dimAmount = 0.2f,
        message = appText("只移除本机上的待确认记录，不会撤回消息或删除主机上的聊天记录。"),
        dismissLabel = appText("取消"),
        onDismissRequest = { confirming = false },
        confirmLabel = appText("移除"),
        confirmDestructive = true,
        onConfirm = { confirming = false; remove() },
    )
}

private fun botBubblePadding(personal: Boolean) = if (personal) 18.dp else 14.dp

@Composable
private fun BotAttachmentImages(holder: AndroidSharedStateHolder, message: BotChatMessage, width: Dp) {
    if (message.stacksImages) {
        key(holder, message.images) { BotSentImageStack(holder, message.images) }
    } else message.images.forEach { ref ->
        DshMarkdownImage(DshMarkdownImageMarker("/__bot_image__/" + ref.attachmentId, ref.name),
            sentPhotoMaxWidth = width)
    }
}

@Composable
private fun BotCaptionedPhotos(caption: @Composable () -> Unit, photos: @Composable () -> Unit) {
    Layout(content = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { caption() }
        Box { photos() }
    }) { items, constraints ->
        // 与 iOS 一致，先测缩略图，窄图允许文字稍宽，以免大字号下频繁断行。
        val image = items[1].measure(constraints)
        val width = maxOf(image.width, 160.dp.roundToPx()).coerceAtMost(constraints.maxWidth)
        val text = items[0].measure(constraints.copy(maxWidth = width, minWidth = 0))
        val imageTop = text.height + 8.dp.roundToPx()
        layout(maxOf(image.width, text.width), constraints.constrainHeight(imageTop + image.height)) {
            text.placeRelative(0, 0)
            image.placeRelative(0, imageTop)
        }
    }
}

@Composable
private fun LoadBotStackImages(
    holder: AndroidSharedStateHolder,
    images: List<BotChatImage>,
    preview: Boolean,
    states: MutableMap<String, AttachmentLoadState>,
    onLoaded: (String, MarkdownImageAsset) -> Unit
) {
    for (image in images) key(image.galleryKey) {
        val id = image.galleryKey
        if (states[id] == null) LaunchedEffect(id) {
            try {
                val asset = holder.loadBotImage(image.sessionId, image.attachmentId, null, null, preview)
                onLoaded(id, asset)
                states[id] = AttachmentLoadState.LOADED
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { states[id] = AttachmentLoadState.FAILED }
        }
    }
}

@Composable
private fun BotSentImageStack(holder: AndroidSharedStateHolder, images: List<BotChatImage>) {
    val attachments = remember(images) { images.map {
        GatewayImageAttachment(it.galleryKey, it.mediaType, 0, it.width, it.height, it.name)
    } }
    val thumbnails = remember { mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>() }
    val states = remember { mutableStateMapOf<String, AttachmentLoadState>() }
    var page by rememberSaveable { mutableStateOf<Int?>(null) }
    LoadBotStackImages(holder, images.take(3), true, states) { id, asset -> thumbnails[id] = asset.image }
    UserAttachmentPreview(attachments, thumbnails, states, { states.remove(it) },
        { _, index -> page = index })

    val start = page ?: return
    val originals = remember { mutableStateMapOf<String, MarkdownImageAsset>() }
    val originalStates = remember { mutableStateMapOf<String, AttachmentLoadState>() }
    var visible by remember { mutableStateOf(setOf(attachments[start].attachmentId)) }
    // 跟随工作模式相册的可见范围，只为当前页和相邻页持有原图。
    LoadBotStackImages(holder, images.filter { it.galleryKey in visible }, false, originalStates) { id, asset ->
        originals[id] = asset
    }
    ConversationImagePreviewDialog(ConversationImagePreviewRequest(attachments, start),
        thumbnails = originals.mapValues { it.value.image }, onDismiss = { page = null },
        loadOriginal = { originals[it.attachmentId]?.bytes },
        onVisibleImagesChanged = { ids ->
            visible = ids
            originals.keys.retainAll(ids)
            originalStates.keys.retainAll(ids)
        },
        onRetryImage = { originalStates.remove(it.attachmentId) },
        imageStates = originalStates)
}

@Composable
private fun BotBubbleSurface(
    modifier: Modifier, user: Boolean, night: Boolean, bubbleRGB: Int, shape: RoundedCornerShape, personal: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val surface = when {
        personal && !night -> Modifier.background(if (user) Color(0xFFE4EAFE) else Color.White.copy(alpha = .91f), shape)
            .border(1.dp, Color.White.copy(alpha = .85f), shape)
        !user -> Modifier.background(botPaletteColor(bubbleRGB), shape)
        night -> Modifier.background(botNightUserBubble, shape)
        else -> Modifier.userMessageBubbleBackground(shape, isDark = false)
    }
    // 连续回复的非对称圆角会让 Compose 用路径求交判断触摸，长气泡尾部可能误判为区域外。
    // 助手气泡的圆角由背景绘制，正文已有内边距，避免再用整条消息的圆角路径裁剪交互区域。
    val base = if (personal && !night) modifier.dropShadow(shape, Shadow(radius = 7.dp,
        color = botLightColors.purple.copy(alpha = .07f), offset = DpOffset(0.dp, 4.dp))) else modifier
    val bounds = if (user) base.clip(shape) else base.clipToBounds()
    Column(bounds.then(surface).padding(horizontal = botBubblePadding(personal), vertical = if (personal) 16.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun BotMessageTime(time: String, messageId: String, colors: BotColors) {
    Text(time, Modifier.testTag("bot.message-time.$messageId"), color = colors.secondary, fontSize = 11.sp, lineHeight = 14.sp)
}

@Composable
private fun BotReplyFooterContent(footer: BotReplyFooter, messageId: String, colors: BotColors, onReply: (String) -> Unit, showTime: Boolean) {
    val time = remember(footer.timeMs, LocalConfiguration.current) {
        footer.timeMs?.let { conversationTimeLabel(it / 1_000.0, includesWeekday = true) }
    }
    Column(Modifier.testTag("bot.reply-footer.$messageId"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showTime && time != null) BotMessageTime(time, messageId, colors)
        CompositionLocalProvider(LocalMessageQuote provides onReply) {
            AssistantMessageActions(footer.actionText, messageId, listOf(footer.actionText))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BotConfirmationBubble(
    card: BotConfirmation,
    width: Dp,
    bubbleRGB: Int,
    colors: BotColors,
    shape: RoundedCornerShape,
    answer: (Boolean) -> Unit,
) {
    val confirm = card.confirmLabel ?: appText("同意")
    val reject = card.cancelLabel ?: appText("拒绝")
    val status = appText(when (card.status) {
        "accepted" -> "已同意"
        "rejected" -> "已拒绝"
        "closed" -> "审批已关闭"
        "unavailable" -> "审批状态待同步"
        "sending" -> "提交中…"
        else -> "待审批"
    })
    val statusColor = if (card.status == "accepted") Color(0xFF2AA66B) else colors.cardSecondary
    val night = isSystemInDarkTheme()
    val approvalColors = remember(bubbleRGB, night) { BotApprovalColors(bubbleRGB, night) }
    Column(Modifier.width(width).testTag("bot.approval-card").background(botPaletteColor(bubbleRGB), shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(card.title.ifEmpty { appText("审批请求") }, Modifier.weight(1f).semantics { heading() },
                color = colors.text, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(status, Modifier.testTag("bot.approval-status").widthIn(max = width / 2),
                color = statusColor, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.End)
        }
        if (card.detail.isNotEmpty()) {
            SelectionContainer {
                Text(card.detail, color = colors.cardSecondary, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
        when (card.status) {
            "closed", "unavailable" -> Unit
            "accepted", "rejected" -> {
                HorizontalDivider(color = colors.line)
                Text(if (card.status == "accepted") confirm else reject, Modifier.fillMaxWidth(),
                    color = colors.cardSecondary, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.End)
            }
            else -> {
                HorizontalDivider(color = colors.line)
                if (card.status == "failed") {
                    Text(appText("未能确认审批结果，请重试。"), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotConfirmationButton(reject, false, card.status != "sending", approvalColors) { answer(false) }
                    BotConfirmationButton(confirm, true, card.status != "sending", approvalColors) { answer(true) }
                }
            }
        }
    }
}

internal fun botPaletteColor(rgb: Int) = Color(rgb or 0xFF000000.toInt())

@Composable
private fun BotConfirmationButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    palette: BotApprovalColors,
    click: () -> Unit,
) {
    val fill = botPaletteColor(if (primary) palette.confirmFillRgb else palette.rejectFillRgb)
    val text = botPaletteColor(if (primary) palette.confirmTextRgb else palette.rejectTextRgb)
    val outline = palette.confirmOutlineRgb?.takeIf { enabled && primary }?.let { BorderStroke(1.dp, botPaletteColor(it)) }
    Button(onClick = click, enabled = enabled, shape = CircleShape,
        modifier = Modifier.widthIn(min = 72.dp).heightIn(min = 44.dp)
            .testTag(if (primary) "bot.approval-confirm" else "bot.approval-reject"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        border = outline,
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = text)) {
        Text(label, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BotAnsweredQuestions(message: BotChatMessage, areaWidth: Dp, colors: BotColors) {
    Column(Modifier.width(areaWidth), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        message.questionAnswers.forEach { answer ->
            BotCard(colors, vertical = 12.dp, modifier = Modifier.width(minOf(areaWidth, 360.dp))
                .border(1.dp, colors.soft, RoundedCornerShape(20.dp))) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(answer.question, color = colors.secondary, fontSize = 15.sp, lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold)
                    answer.choices.forEach { choice ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            choice.letter?.let { letter ->
                                Text(letter, Modifier.background(colors.blue.copy(alpha = .12f), RoundedCornerShape(7.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                    color = colors.blue, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(choice.label, color = colors.text, fontSize = 16.sp, lineHeight = 21.sp)
                        }
                    }
                }
            }
        }
    }
}

/** 首页和聊天菜单共用同一个定时任务面板。 */
@Composable
private fun BotSchedulesPanel(state: SharedBotSnapshot, onRefresh: () -> Unit, onDismiss: () -> Unit) {
    val colors = botColors()
    val night = isSystemInDarkTheme()
    val taskLabelStyle = SettingsTypography.title.copy(fontSize = 16.sp, lineHeight = 21.sp)
    val configuration = LocalConfiguration.current
    val footer: @Composable () -> Unit = {
        Text(appText("完成后，%1\$s 会在聊天里告诉你。",
            state.chats.firstOrNull { it.id == state.mainBotId }?.name ?: appText("助理")),
            color = colors.secondary, style = SettingsTypography.description)
    }
    BotPanel(
        appText("定时任务"), onDismiss, subtitle = appText("让助理按时替你做事。"),
        action = {
            DshGlassButton(appText("关闭"), onDismiss, Modifier.size(if (night) 44.dp else 54.dp)
                .testTag("bot.schedules-close")) {
                Icon(painterResource(R.drawable.ic_close), null, Modifier.size(22.dp))
            }
        },
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.schedules.isEmpty()) item {
                BotCard(colors) {
                    Column(Modifier.testTag("bot.panel-state"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(when {
                            state.error != null -> botErrorText(state.error!!)
                            state.loading -> appText("正在同步助理")
                            else -> appText("还没有定时任务")
                        }, color = colors.secondary, fontSize = 17.sp)
                        if (state.error != null) Text(appText("重新同步"), Modifier.clickable(onClick = onRefresh), color = colors.purple, fontSize = 17.sp)
                    }
                }
            }
            items(state.schedules, key = { it.id }) { task ->
                Row(Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(22.dp)).background(colors.row).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(colors.soft), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_drawer_schedule), null, Modifier.size(20.dp), tint = colors.purple)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(task.title, style = taskLabelStyle, color = colors.text)
                        Text(task.status, style = SettingsTypography.description, color = colors.secondary)
                    }
                    val clock = remember(task.next, configuration) { formatScheduleClock(task.next) }
                    Text(clock, Modifier.widthIn(max = 110.dp).testTag("bot.schedule-clock.${task.id}"),
                        style = taskLabelStyle, color = colors.purple, textAlign = TextAlign.End,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
            if (night) item { footer() }
        }
        if (!night) footer()
    }
}

/** 固定区域和安全区均计入总预算；列表只使用剩余高度。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BotPanel(title: String, onDismiss: () -> Unit, action: (@Composable () -> Unit)? = null,
    subtitle: String? = null, roleStyle: Boolean = false, navigation: (@Composable () -> Unit)? = null,
    compactRole: Boolean = false, centerTitle: Boolean = false, systemGroupedColors: Boolean = false,
    onNavigateBack: (() -> Unit)? = null,
    headerField: (@Composable () -> Unit)? = null,
    preferredHeightFraction: Float? = null,
    content: @Composable ColumnScope.() -> Unit) {
    val colors = botColors()
    val night = isSystemInDarkTheme()
    val density = LocalDensity.current
    val appearance = LocalConfiguration.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val safeTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val safeBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val tablet = minOf(windowWidth, windowHeight) >= 600.dp
    val compactLandscape = !tablet && windowWidth > windowHeight
    val roleTopGap = maxOf(62.dp, safeTop + 12.dp)
    val scrimOpacity = if (night) .45f else .20f
    val surface = if (systemGroupedColors && night) Color(0xFF1C1C1E) else colors.panel
    val foreground = if (!systemGroupedColors) colors.text else if (night) Color.White else Color.Black
    val panelScheme = MaterialTheme.colorScheme.let { scheme ->
        if (!systemGroupedColors) scheme else scheme.copy(surface = if (night) Color(0xFF2C2C2E) else Color.White,
            onSurface = foreground, onBackground = foreground)
    }
    val fullHeight = (windowHeight - roleTopGap).coerceAtLeast(100.dp)
    val compactHeight = minOf(preferredHeightFraction?.let { windowHeight * it } ?: 650.dp, fullHeight)
    val canExpand = compactRole && !tablet && !compactLandscape && compactHeight < fullHeight
    var expanded by rememberSaveable { mutableStateOf(false) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(canExpand) {
        if (!canExpand) expanded = false
    }
    val restingHeight = if (expanded) fullHeight else compactHeight
    val roleHeight by animateDpAsState(
        targetValue = if (dragging) {
            (restingHeight - with(density) { dragDistance.toDp() }).coerceIn(compactHeight, fullHeight)
        } else restingHeight,
        animationSpec = if (!canExpand || dragging) snap() else tween(240),
        label = "bot-role-sheet-height",
    )
    val handleDrag = if (canExpand) {
        Modifier.draggable(
            state = rememberDraggableState { delta -> dragDistance += delta },
            orientation = Orientation.Vertical,
            onDragStarted = {
                dragDistance = 0f
                dragging = true
            },
            onDragStopped = { velocity ->
                val threshold = with(density) { minOf(44.dp, (fullHeight - compactHeight) * .35f).toPx() }
                val down = dragDistance > threshold || velocity > 700f
                val up = dragDistance < -threshold || velocity < -700f
                dragging = false
                when {
                    up -> expanded = true
                    down && expanded -> expanded = false
                    down -> onDismiss()
                }
            },
        )
    } else Modifier
    val targetHeight = when {
        compactLandscape -> windowHeight
        tablet -> minOf(660.dp, windowHeight - safeTop - maxOf(20.dp, safeBottom) - 20.dp)
        canExpand -> roleHeight
        roleStyle -> fullHeight
        else -> minOf(674.dp, windowHeight - safeTop - 20.dp)
    }.coerceAtLeast(100.dp)
    val panel: @Composable (Dp) -> Unit = { height ->
        if (onNavigateBack != null) BackHandler(onBack = onNavigateBack)
        CompositionLocalProvider(LocalDensity provides density, LocalContentColor provides foreground,
            LocalConfiguration provides appearance) {
            MaterialTheme(colorScheme = panelScheme) {
                DshMenuHost {
                    Column(Modifier.fillMaxWidth().height(height).background(surface)
                        .then(if (compactLandscape) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)) else Modifier)) {
                        if (!compactLandscape) {
                            Box(Modifier.fillMaxWidth().height(16.dp).testTag("bot.panel-handle").then(handleDrag),
                                contentAlignment = Alignment.TopCenter) {
                                Box(Modifier.padding(top = 6.dp).size(60.dp, 4.dp)
                                    .background(if (night) colors.rim else Color(0xFFB8B8BD), CircleShape))
                            }
                        }
                        val contentInset = if (roleStyle) 16.dp else 20.dp
                        // 横屏表单正文的 imePadding 已包含导航区，避免二次扣减可见高度。
                        val keyboardInBody = compactLandscape && headerField != null && WindowInsets.ime.getBottom(density) > 0
                        Column(Modifier.weight(1f).padding(start = contentInset, end = contentInset,
                            top = if (headerField != null) 8.dp else if (compactLandscape) 28.dp else if (roleStyle) 0.dp else 10.dp,
                            bottom = if (keyboardInBody) 0.dp else if (tablet) 20.dp else maxOf(20.dp, safeBottom)),
                            verticalArrangement = Arrangement.spacedBy(if (roleStyle) 14.dp else 18.dp)) {
                            if (headerField != null) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("bot.panel-title"),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    navigation?.invoke()
                                    Box(Modifier.weight(1f)) { headerField() }
                                    action?.invoke()
                                }
                            } else if (centerTitle) {
                                BotPanelCenteredHeader(title, foreground, navigation, action, handleDrag)
                            } else Row(Modifier.fillMaxWidth().heightIn(min = if (roleStyle) 44.dp else 54.dp).testTag("bot.panel-title").then(handleDrag),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                navigation?.invoke()
                                if (title.isEmpty()) Spacer(Modifier.weight(1f))
                                else Text(title, Modifier.weight(1f).testTag("bot.panel-heading"),
                                    style = if (roleStyle) SettingsTypography.title
                                        else SettingsTypography.title.copy(fontSize = 20.sp, lineHeight = 25.sp),
                                    color = colors.text)
                                action?.invoke()
                            }
                            subtitle?.let {
                                Text(it, style = SettingsTypography.item.copy(fontSize = 14.sp, lineHeight = 19.sp),
                                    color = colors.secondary)
                            }
                            content()
                        }
                    }
                }
            }
        }
    }
    if (compactLandscape) androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = onNavigateBack == null,
        )) {
        Box(Modifier.fillMaxSize().background(surface)) { panel(targetHeight) }
    } else if (roleStyle && tablet) {
        androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = onNavigateBack == null,
            )) {
            val dialogView = LocalView.current
            SideEffect {
                (dialogView.parent as? DialogWindowProvider)?.window?.let { window ->
                    window.setDimAmount(scrimOpacity)
                    WindowCompat.getInsetsController(window, dialogView).apply {
                        isAppearanceLightStatusBars = !night
                        isAppearanceLightNavigationBars = !night
                    }
                }
            }
            Box(Modifier.widthIn(max = 580.dp).fillMaxWidth().padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(32.dp))) { panel(targetHeight) }
        }
    } else {
        var keyboardDocked by remember { mutableStateOf(false) }
        val compactInset = if (canExpand) {
            8.dp * (1f - ((roleHeight - compactHeight) / (fullHeight - compactHeight)).coerceIn(0f, 1f))
        } else 8.dp
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            modifier = when {
                compactRole && !keyboardDocked -> Modifier.padding(start = compactInset, end = compactInset, bottom = compactInset)
                roleStyle || (night && !tablet) -> Modifier
                else -> Modifier.padding(
                    start = if (tablet) 0.dp else 8.dp,
                    end = if (tablet) 0.dp else 8.dp,
                    bottom = if (tablet) maxOf(20.dp, safeBottom) else 8.dp,
                )
            },
            sheetMaxWidth = 580.dp,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = if (keyboardDocked) RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp) else RoundedCornerShape(32.dp),
            containerColor = surface,
            scrimColor = Color.Black.copy(alpha = scrimOpacity),
            properties = ModalBottomSheetProperties(
                isAppearanceLightStatusBars = !night,
                isAppearanceLightNavigationBars = !night,
                shouldDismissOnBackPress = onNavigateBack == null,
            ),
            dragHandle = null,
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal) },
        ) {
            if (roleStyle) {
                val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                SideEffect { keyboardDocked = imeVisible }
                // Material 已在弹窗外层扣除键盘，按窗口剩余高度给面板顶部留出安全区。
                BoxWithConstraints {
                    // 键盘停靠时弹窗可用边界会上移，顶部仍需为状态栏和面板间距留出空间。
                    val topClearance = if (imeVisible) roleTopGap + safeTop else (roleTopGap - safeTop).coerceAtLeast(0.dp)
                    panel(minOf(targetHeight, (maxHeight - topClearance).coerceAtLeast(1.dp)))
                }
            } else {
                panel(targetHeight)
            }
        }
    }
}

/** 居中标题为两侧预留对称空间，玻璃按钮的阴影可以绘制到栏外。 */
@Composable
private fun BotPanelCenteredHeader(
    title: String,
    foreground: Color,
    navigation: (@Composable () -> Unit)?,
    action: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    Layout(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .testTag("bot.panel-title").then(modifier).padding(horizontal = 4.dp),
        content = {
            Box { navigation?.invoke() }
            Box { action?.invoke() }
            Text(
                title, Modifier.testTag("bot.panel-heading"), style = SettingsTypography.title,
                color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
    ) { (navigationSlot, actionSlot, titleSlot), constraints ->
        val slotConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val leading = navigationSlot.measure(slotConstraints)
        val trailing = actionSlot.measure(slotConstraints)
        val width = constraints.maxWidth
        val sideWidth = maxOf(leading.width, trailing.width)
        val heading = titleSlot.measure(slotConstraints.copy(maxWidth = (width - 2 * sideWidth).coerceAtLeast(0)))
        val height = constraints.constrainHeight(maxOf(leading.height, trailing.height, heading.height))
        layout(width, height) {
            leading.placeRelative(0, (height - leading.height) / 2)
            trailing.placeRelative(width - trailing.width, (height - trailing.height) / 2)
            heading.placeRelative((width - heading.width) / 2, (height - heading.height) / 2)
        }
    }
}

@Composable
private fun BotPanelTextButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    DshGlassButton(label, onClick, modifier.widthIn(min = 68.dp).height(44.dp), enabled = enabled) {
        Text(label, Modifier.padding(horizontal = 14.dp), style = SettingsTypography.item, maxLines = 1)
    }
}

@Composable
private fun BotGroupMembersPanel(holder: AndroidSharedStateHolder, room: BotChat, showProfile: (String) -> Unit,
    rename: () -> Unit, dismiss: () -> Unit) {
    val state = holder.botSnapshot
    val members = room.memberIds.mapNotNull { id -> state.chats.firstOrNull { it.id == id } }
    val context = LocalContext.current
    var processing by remember { mutableStateOf(false) }
    val pick = rememberManagementPhotoPicker({ processing = it }, {
        android.widget.Toast.makeText(context, appText("无法处理图片"), android.widget.Toast.LENGTH_SHORT).show()
    }) { image, _ -> holder.setBotRoomAvatar(room.id, image) }
    val enabled = state.roomSavingId == null && !processing
    val night = isSystemInDarkTheme()
    val link = if (night) Color(0xFF0A84FF) else Color(0xFF007AFF)
    BotPanel(
        appText("群聊设置"), dismiss, roleStyle = true, centerTitle = true, systemGroupedColors = true,
        navigation = { BotPanelTextButton(appText("关闭"), dismiss, Modifier.testTag("bot.members-close")) },
        action = {},
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 28.dp, bottom = 12.dp)) {
            item {
                val secondary = MaterialTheme.colorScheme.onSurface.copy(alpha = .52f)
                Box(Modifier.fillMaxWidth().padding(bottom = 22.dp), contentAlignment = Alignment.Center) {
                    var menu by remember(room.id, state.canChangeRoomAvatar) { mutableStateOf(false) }
                    val saving = processing || (state.roomAvatarSaving && state.roomSavingId == room.id)
                    val label = appText("群头像")
                    val action = if (state.canChangeRoomAvatar) {
                        Modifier.testTag("bot.room.avatar").clickable(enabled, role = Role.Button) { menu = true }
                    } else Modifier.testTag("bot.room.avatar.static")
                    Box(Modifier.size(80.dp).then(action).semantics { contentDescription = label }) {
                        BotAvatar(room, 80.dp, roster = state.chats)
                        if (state.canChangeRoomAvatar) {
                            Box(Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(26.dp)
                                .background(Color(0xFF2E6BE6), CircleShape)
                                .border(2.dp, if (night) Color.Black else Color(0xFFF2F2F7), CircleShape),
                                contentAlignment = Alignment.Center) {
                                if (saving) CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                                else Icon(painterResource(R.drawable.ic_composer_camera), null, Modifier.size(16.dp), tint = Color.White)
                            }
                        }
                    }
                    val customPhoto = room.image != null || room.imageRef != null
                    BotContextMenu(menu, { menu = false }, overlayItems = if (customPhoto) 2 else 1) {
                        DshMenuItem({ Text(appText("从相册选择"), fontSize = 17.sp) }, { menu = false; pick() },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_photo_outline), null, Modifier.size(20.dp)) },
                            modifier = Modifier.testTag("bot.room.pick"), minHeight = 44.dp)
                        if (customPhoto) {
                            DshMenuItem({ Text(appText("恢复默认头像"), fontSize = 17.sp) },
                                { menu = false; holder.setBotRoomAvatar(room.id, null) },
                                modifier = Modifier.testTag("bot.room.reset"), minHeight = 44.dp)
                        }
                    }
                }
                BotRoleSettingsSection(footer = if (state.roomRenameNeedsUpdate)
                    appText("请更新并重启主机端网关，然后重新连接。") else null) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("bot.room.name")
                        .clickable(enabled && state.canRenameRoom, role = Role.Button, onClick = rename).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(appText("群名称"), style = SettingsTypography.item, color = if (state.canRenameRoom) link else secondary)
                        Text(room.name, Modifier.weight(1f), style = SettingsTypography.item, textAlign = TextAlign.End,
                            color = if (state.canRenameRoom) link.copy(alpha = .52f) else secondary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (state.canRenameRoom) Icon(painterResource(R.drawable.ic_chevron_right), null,
                            Modifier.size(15.dp), tint = link.copy(alpha = .28f))
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            if (members.isNotEmpty()) item {
                BotRoleSettingsSection(appText("群成员")) {
                    members.forEachIndexed { index, member ->
                        if (index != 0) Box(Modifier.padding(start = 52.dp)) { SettingsDivider() }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 69.dp).testTag("bot.member.${member.id}")
                                .clickable(role = Role.Button) { showProfile(member.id) }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BotAvatar(member, 40.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(member.name, style = SettingsTypography.item, color = link)
                                if (member.role.isNotEmpty()) {
                                    Text(member.role, style = SettingsTypography.description, color = link.copy(alpha = .52f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BotQuestionPanel(question: BotInteraction, dismiss: () -> Unit, submit: (List<String>, String) -> Unit) {
    val night = isSystemInDarkTheme()
    val primary = if (night) Color.White else Color.Black
    val link = if (night) Color(0xFF0A84FF) else Color(0xFF007AFF)
    var selected by remember(question.id) { mutableStateOf(emptySet<String>()) }
    var custom by rememberSaveable(question.id) { mutableStateOf("") }
    BotPanel(
        appText("回答助理"), dismiss, roleStyle = true, centerTitle = true, systemGroupedColors = true,
        navigation = { BotPanelTextButton(appText("取消"), dismiss) },
        action = {
            BotPanelTextButton(appText("提交"), { submit(selected.toList(), custom) },
                Modifier.testTag("bot.question.submit"), enabled = selected.isNotEmpty() || custom.isNotBlank())
        },
    ) {
        KeyboardDismissHost(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("bot.question.form"),
                contentPadding = PaddingValues(top = 28.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(35.dp),
            ) {
                item {
                    BotRoleSettingsSection {
                        Box(Modifier.heightIn(min = 51.dp).padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                            Text(question.title, style = SettingsTypography.item, color = primary)
                        }
                        if (question.detail.isNotEmpty()) {
                            SettingsDivider()
                            Box(Modifier.heightIn(min = 51.dp).padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                                Text(question.detail, style = SettingsTypography.item, color = primary.copy(alpha = .52f))
                            }
                        }
                    }
                }
                item {
                    BotRoleSettingsSection {
                        question.options.forEachIndexed { index, option ->
                            if (index > 0) SettingsDivider()
                            val checked = option in selected
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 51.dp)
                                    .selectable(checked, role = Role.Button) {
                                        selected = when {
                                            checked -> selected - option
                                            question.multiSelect -> selected + option
                                            else -> {
                                                custom = ""
                                                setOf(option)
                                            }
                                        }
                                    }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(option, Modifier.weight(1f), style = SettingsTypography.item, color = link)
                                if (checked) Icon(painterResource(R.drawable.ic_menu_check), null, Modifier.size(18.dp), tint = link)
                            }
                        }
                        if (question.options.isNotEmpty()) SettingsDivider()
                        BotRoleField(
                            appText("补充回答"), custom, enabled = true, multiline = true, showsLabel = false,
                            modifier = Modifier.testTag("bot.question.custom"), minHeight = 68.dp, minLines = 2, maxLines = 6,
                        ) { custom = it }
                    }
                }
            }
        }
    }
}

private fun botErrorText(code: String): String = appText(when (code) {
    "bot-unavailable", "bot/not-found" -> "主机上的 DS-Bot 尚未启用，或版本暂不支持"
    "bot-version-unsupported" -> "请更新主机上的 DS-Bot"
    "not-connected" -> "主机连接已断开，重连后将同步聊天"
    "bot/main-protected" -> "主 Bot 不能删除。"
    "bot-delete-failed" -> "暂时无法删除此 Bot，请稍后重试。"
    "bot-delete-unconfirmed" -> "尚未确认删除结果，请重新同步后核对。"
    "bot-timeout" -> "同步超时，请稍后重试；发送中的消息请先核对"
    else -> "聊天同步暂时中断，可以重新同步"
})

@Composable
private fun BotImageVoiceButton(
    voice: AndroidVoiceInputAdapter,
    canSubmit: Boolean,
    onHold: () -> Unit
) {
    val enabled = canSubmit && (!voice.state.active || voice.state.inputBlocked)
    val ink = if (isSystemInDarkTheme()) Color.White else Color.Black
    val density = LocalDensity.current
    val iconSize = with(density) { 18.5.sp.toDp().coerceAtMost(30.dp) }
    Box(
        Modifier.size(42.dp).background(ink.copy(alpha = .07f), CircleShape)
            .testTag("bot.image-voice").semantics {
                role = Role.Button
                contentDescription = appText("按住说话")
                if (!enabled) disabled()
            }
            .voiceHoldGesture(voice, enabled, density.density, onHold),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(R.drawable.ic_bot_image_voice), null, Modifier.size(iconSize),
            tint = ink.copy(alpha = if (enabled) 1f else .45f))
    }
}

@Composable
private fun BotComposer(holder: AndroidSharedStateHolder, chatId: String, quoteRequest: MutableState<String?>,
                        onVoiceSend: (VoiceBubbleFlight) -> Unit) {
    val state = holder.botSnapshot
    val colors = botColors()
    val night = isSystemInDarkTheme()
    val uploads = holder.botFileUploads
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val editorFocus = remember(chatId) { FocusRequester() }
    val scope = rememberCoroutineScope()
    var mentionDraft by rememberSaveable(chatId, stateSaver = Saver(
        save = { it.encoded() }, restore = BotMentions::decodeDraft
    )) { mutableStateOf(BotMentionDraft()) }
    var editValue by remember(chatId) { mutableStateOf(TextFieldValue(mentionDraft.text, TextRange(mentionDraft.text.length))) }
    val draft = mentionDraft.text
    val voice = holder.voiceInput
    fun updateTranscript(text: String) {
        mentionDraft = mentionDraft.replacingText(text)
        editValue = TextFieldValue(text, TextRange(text.length))
    }
    LaunchedEffect(voice, chatId) { voice.open("bot-$chatId", draft) }
    LaunchedEffect(voice, draft) { voice.draftChanged(draft) }
    val applyMention: (BotMentionEdit) -> Unit = { edit ->
        mentionDraft = edit.draft
        editValue = TextFieldValue(edit.draft.text, TextRange(edit.cursor))
    }
    val quote = quoteRequest.value
    LaunchedEffect(quote) {
        if (quote.isNullOrBlank()) return@LaunchedEffect
        quoteRequest.value = null
        if (state.attachmentSending) return@LaunchedEffect
        voice.setVoiceMode(false)
        androidx.compose.runtime.withFrameNanos { }
        applyMention(mentionDraft.insertQuote(quote, editValue.selection.start, editValue.selection.end))
        editorFocus.requestFocus()
        keyboard?.show()
    }
    val clearDraft = {
        mentionDraft = BotMentionDraft()
        editValue = TextFieldValue()
    }
    var focused by remember(chatId) { mutableStateOf(false) }
    var images by remember(chatId) { mutableStateOf<List<AndroidPreparedImage>>(emptyList()) }
    var preparingImages by remember(chatId) { mutableStateOf(false) }
    var submittedAttachment by remember(chatId) { mutableStateOf<String?>(null) }
    var editAfterVoice by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(editAfterVoice, voice.state.voiceMode) {
        if (editAfterVoice && !voice.state.voiceMode) {
            editorFocus.requestFocus()
            keyboard?.show()
            editAfterVoice = false
        }
    }
    val hasContent = mentionDraft.hasQuotes() || draft.isNotBlank() || images.isNotEmpty() || uploads.drafts.isNotEmpty()
    val imageVoice = voice.state.supported && images.isNotEmpty()
    val canSubmit = state.connected && state.supported && state.writable && !preparingImages &&
        !uploads.preparing && !state.attachmentSending && (uploads.drafts.isEmpty() || uploads.canSend)
    val canSend = hasContent && canSubmit && !voice.state.active
    LaunchedEffect(images, uploads.drafts.map { it.id }) { voice.attachmentsChanged() }

    val reduced = LocalUiEffectsReduced.current
    fun sendDraft(preview: String) {
        if (!canSubmit) return
        val display = mentionDraft.displayText()
        val requestId = holder.sendBotMessage(mentionDraft.wireText(), images, displayText = display) ?: return
        if (preview.isNotEmpty() && !reduced) {
            onVoiceSend(VoiceBubbleFlight(VoiceSendTarget(requestId, state, display), preview))
        }
        if (images.isNotEmpty() || uploads.drafts.isNotEmpty()) submittedAttachment = requestId
        else clearDraft()
        focus.clearFocus()
    }

    fun submitDraft() = sendDraft("")
    VoiceInputBinding(voice, onSubmitTranscript = { contextId, text, releasePreview ->
        if (contextId == "bot-$chatId" && holder.botSnapshot.selectedChatId == chatId) {
            updateTranscript(text)
            if (!hasContent || images.isNotEmpty()) sendDraft(releasePreview)
        }
    }, onFocusEditor = { editAfterVoice = true }, onDraftUpdate = ::updateTranscript)
    LaunchedEffect(state.lastAttachmentAck) {
        if (submittedAttachment != null && state.lastAttachmentAck == submittedAttachment) {
            clearDraft()
            images = emptyList()
            submittedAttachment = null
            focus.clearFocus()
        }
    }
    val chat = state.chats.firstOrNull { it.id == chatId }
    val session = chat?.sessionId
    val placeholder = when {
        !night || chat == null -> appText("描述你想要构建的内容")
        chat.room -> appText("发消息到群聊…")
        else -> appText("发消息给 %1\$s…", chat.name)
    }
    val canAttach = state.attachmentsSupported && state.connected && state.writable && session != null && !state.attachmentSending
    val imagesEnabled = canAttach && "images" in holder.gatewayState.capabilities && !preparingImages &&
        images.size < AndroidImagePreprocessor.MAXIMUM_IMAGE_COUNT && images.size + uploads.drafts.size < 20
    val filesEnabled = canAttach && uploads.supported && uploads.sessionId == session && !uploads.preparing &&
        !preparingImages && uploads.drafts.size + images.size < 20
    fun imageTarget(): ComposerCameraTarget? {
        val latest = holder.botSnapshot
        if (latest.selectedChatId != chatId || !latest.connected || !latest.writable ||
            !latest.attachmentsSupported || latest.attachmentSending || "images" !in holder.gatewayState.capabilities) return null
        val sessionId = latest.chats.firstOrNull { it.id == chatId }?.sessionId ?: return null
        return ComposerCameraTarget(holder.gatewayLocalId, sessionId, chatId)
    }
    fun importImages(uris: List<Uri>, target: ComposerCameraTarget?) = when {
        uris.isEmpty() || target == null || target != imageTarget() || !imagesEnabled || preparingImages -> null
        uris.size > minOf(AndroidImagePreprocessor.MAXIMUM_IMAGE_COUNT - images.size, 20 - images.size - uploads.drafts.size) -> {
            holder.botAttachmentError = appText("一次最多添加 20 个附件，请等待已有附件准备完成")
            null
        }
        else -> {
            preparingImages = true
            scope.launch {
                try {
                    val processor = AndroidImagePreprocessor(context.contentResolver)
                    val imported = uris.map { processor.prepare(it) }
                    if (target != imageTarget()) return@launch
                    val prepared = images + imported
                    when {
                        prepared.size + uploads.drafts.size > 20 ->
                            holder.botAttachmentError = appText("一次最多添加 20 个附件，请等待已有附件准备完成")
                        prepared.sumOf { it.byteCount } > AndroidImagePreprocessor.MAXIMUM_TOTAL_BYTES ->
                            holder.botAttachmentError = appText("图片总大小超出限制")
                        else -> {
                            images = prepared
                            holder.botAttachmentError = null
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    if (target == imageTarget()) holder.botAttachmentError = appText("无法处理图片")
                } finally {
                    preparingImages = false
                }
            }
        }
    }
    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(AndroidImagePreprocessor.MAXIMUM_IMAGE_COUNT)
    ) { uris -> importImages(uris, imageTarget()) }
    val takePhoto = rememberComposerCamera(currentTarget = { imageTarget() },
        onPhoto = { uri, target -> importImages(listOf(uri), target) })
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (filesEnabled && uris.isNotEmpty()) {
            if (uris.size + uploads.drafts.size + images.size > 20) {
                holder.botAttachmentError = appText("一次最多添加 20 个附件，请等待已有附件准备完成")
            } else scope.launch {
                holder.botAttachmentError = null
                uploads.importFiles(uris)
            }
        }
    }
    val trigger = if (focused && editValue.selection.collapsed && !state.attachmentSending) {
        mentionDraft.trigger(editValue.selection.end)
    } else null
    LaunchedEffect(holder, chatId, state.referencesSupported, trigger?.query, trigger?.quoted) {
        if (trigger != null && state.referencesSupported) {
            delay(180)
            holder.searchBotReferences(trigger.query, trigger.quoted)
        } else holder.clearBotReferenceSearch()
    }
    val voiceButton = voice.state.supported && !hasContent
    var focusAfterVoice by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(voice, focused) { voice.keyboardChanged(focused) }
    LaunchedEffect(hasContent) { if (hasContent) voice.setVoiceMode(false) }
    LaunchedEffect(focusAfterVoice, voice.state.voiceMode) {
        if (focusAfterVoice && !voice.state.voiceMode) {
            focusAfterVoice = false
            editorFocus.requestFocus()
            keyboard?.show()
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp)
        .keyboardDismissExclusion(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (trigger != null) {
            val matching = state.referenceSearch?.takeIf { it.chatId == chatId && it.query == trigger.query && it.quoted == trigger.quoted }
            val members = if (trigger.quoted || '/' in trigger.query) emptyList() else BotMentions.members(chatId, state.chats, trigger.query)
            BotMentionMenu(
                state = state,
                candidates = members + matching?.items.orEmpty(),
                loading = state.referencesSupported && state.connected && (matching?.loading ?: true),
                unavailable = matching?.unavailable == true,
                pick = { candidate, label -> applyMention(mentionDraft.insert(trigger, candidate, label)) },
                drill = { path -> applyMention(mentionDraft.drill(trigger, path)) }
            )
        }
        val error = holder.botAttachmentError ?: state.error?.let { botErrorText(it) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
        voice.state.pendingTranscript?.let { pending ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pending, Modifier.weight(1f), maxLines = 2)
                androidx.compose.material3.TextButton(onClick = voice::insertPending) { Text(appText("插入")) }
                androidx.compose.material3.TextButton(onClick = voice::dismissFeedback) { Text(appText("丢弃")) }
            }
        }
        ComposerGlassSurface(Modifier.fillMaxWidth().testTag("bot.composer-card"), RoundedCornerShape(24.dp),
            surfaceTint = if (night) colors.glass else null,
            edgeTint = if (night) colors.rim.copy(alpha = 0.7f) else null) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                val parts = remember(mentionDraft) { mentionDraft.quoteParts() }
                ComposerQuoteStack(parts = parts, visible = focused || hasContent, onRemove = { index ->
                    if (!state.attachmentSending) mentionDraft = mentionDraft.removeQuote(index)
                }) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (preparingImages || uploads.preparing) {
                            Text(appText(if (preparingImages) "正在处理图片…" else "正在准备文件…"),
                                style = MaterialTheme.typography.labelSmall)
                        }
                        if (images.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(images.size) { index -> PreparedImagePreview(images[index], squareSide = 48.dp) {
                                if (!state.attachmentSending) images = images.filterIndexed { position, _ -> position != index }
                            } }
                        }
                        if (uploads.drafts.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(uploads.drafts, key = { it.id }) { file ->
                                PendingFileCard(file, enabled = state.writable && !state.attachmentSending,
                                    onRetry = { uploads.retry(file.id) }, onRemove = { uploads.remove(file.id) })
                            }
                        }
                        ComposerMorphLayout(
                            expanded = focused,
                            keepActionWhenCollapsed = hasContent || voiceButton || night,
                            centerEditor = voice.state.voiceMode,
                            actionWidth = if (imageVoice) 92.dp else 42.dp,
                            leading = {
                                ConversationAttachmentMenu(imagesEnabled, filesEnabled,
                                    { pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    { pickFiles.launch(arrayOf("*/*")) },
                                    onTakePhoto = {
                                        focus.clearFocus()
                                        keyboard?.hide()
                                        takePhoto()
                                    })
                            },
                            editor = {
                                if (voice.state.voiceMode) VoiceHoldInput(voice)
                                else BasicTextField(
                                    editValue, {
                                        mentionDraft = mentionDraft.replacingText(it.text)
                                        editValue = it
                                    },
                                    Modifier.fillMaxWidth().padding(horizontal = 3.dp).heightIn(min = 38.dp, max = 120.dp)
                                        .focusRequester(editorFocus).onFocusChanged { focused = it.isFocused }.testTag("bot.composer"),
                                    enabled = !state.attachmentSending,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(DshColors.Ocean),
                                    visualTransformation = VisualTransformation { text ->
                                        val styled = buildAnnotatedString {
                                            append(text)
                                            mentionDraft.spans.forEach { span ->
                                                if (span.start >= 0 && span.end <= text.length) {
                                                    addStyle(SpanStyle(color = Color(0xFF007AFF), background = Color(0x1A007AFF)), span.start, span.end)
                                                }
                                            }
                                        }
                                        TransformedText(styled, OffsetMapping.Identity)
                                    },
                                    maxLines = if (focused) Int.MAX_VALUE else 1,
                                    decorationBox = { content ->
                                        Box {
                                            if (draft.isEmpty()) Text(placeholder,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .45f),
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            content()
                                        }
                                    }
                                )
                            },
                            tools = {},
                            action = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (imageVoice) {
                                        BotImageVoiceButton(voice, canSubmit) {
                                            focus.clearFocus()
                                            keyboard?.hide()
                                        }
                                    }
                                    Box(Modifier.size(42.dp).background(botLightColors.purple, CircleShape).clip(CircleShape)
                                        .clickable(enabled = canSend || (voiceButton && state.connected && state.writable &&
                                            !state.attachmentSending), role = Role.Button) {
                                            if (voiceButton) {
                                                val enter = !voice.state.voiceMode
                                                if (enter) { focus.clearFocus(); keyboard?.hide() }
                                                voice.setVoiceMode(enter)
                                                focusAfterVoice = !enter
                                                return@clickable
                                            }
                                            submitDraft()
                                        }.testTag("bot.composer-action").semantics {
                                            contentDescription = appText(when {
                                                !voiceButton -> "发送消息"
                                                voice.state.voiceMode -> "切换到文字输入"
                                                else -> "切换到语音输入"
                                            })
                                        }, contentAlignment = Alignment.Center) {
                                        Icon(painterResource(when {
                                            !voiceButton -> R.drawable.ic_arrow_up
                                            voice.state.voiceMode -> R.drawable.ic_composer_keyboard
                                            else -> R.drawable.ic_voice_waveform
                                        }), null, Modifier.size(24.dp), tint = Color.White.copy(alpha = if (canSend || voiceButton) 1f else .45f))
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BotMentionMenu(
    state: SharedBotSnapshot,
    candidates: List<BotMentionCandidate>,
    loading: Boolean,
    unavailable: Boolean,
    pick: (BotMentionCandidate, String) -> Unit,
    drill: (String) -> Unit
) {
    val sections = listOf(
        appText("成员") to candidates.filter { it.kind == "member" || it.kind == "everyone" },
        appText("文件与文件夹") to candidates.filter { it.kind == "file" || it.kind == "directory" },
        appText("对话") to candidates.filter { it.kind == "session" }
    ).filter { it.second.isNotEmpty() }
    ComposerGlassSurface(Modifier.fillMaxWidth().testTag("bot.mentions"), RoundedCornerShape(20.dp)) {
        LazyColumn(Modifier.heightIn(max = 220.dp).fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            sections.forEach { (heading, rows) ->
                item { Text(heading, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(rows, key = { it.kind + "." + it.id }) { candidate ->
                    val label = if (candidate.kind == "everyone") appText("所有人") else candidate.label
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DshMenuItem(
                            modifier = Modifier.weight(1f).testTag("bot.mention." + candidate.kind + "." + candidate.id),
                            minHeight = 42.dp, horizontalSpacing = 10.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = { pick(candidate, label) },
                            leadingIcon = {
                                if (candidate.kind == "member") BotAvatar(state.chats.firstOrNull { it.id == candidate.id }, 22.dp, candidate.id == state.mainBotId)
                                else {
                                    val icon = when (candidate.kind) {
                                        "everyone" -> R.drawable.bot_group_avatar
                                        "directory" -> R.drawable.ic_folder_outline
                                        "session" -> R.drawable.ic_storage_chat
                                        else -> R.drawable.ic_pending_file
                                    }
                                    Icon(painterResource(icon), null, Modifier.size(22.dp))
                                }
                            }, text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium)
                                    if (candidate.detail.isNotEmpty()) Text(candidate.detail, Modifier.weight(.6f), maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            })
                        val path = candidate.path
                        if (path != null && candidate.kind == "directory") {
                            val description = appText("展开文件夹")
                            Box(Modifier.size(44.dp, 42.dp).clickable(role = Role.Button) { drill(path) }
                                .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            if (loading) item {
                Box(Modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            } else if (candidates.isEmpty()) item {
                Text(appText(if (unavailable) "暂时无法读取引用" else "没有匹配的引用"), Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private enum class BotRolePage { Profile, Settings, Memory, MemoryEditor, Schedule, NewSchedule }

private val botRoleSettingsRowHeight = 52.dp

@Composable
private fun BotRolePanel(holder: AndroidSharedStateHolder, chat: BotChat, colors: BotColors, dismiss: () -> Unit) {
    val night = isSystemInDarkTheme()
    val state = holder.botSnapshot
    val profile = chat.profile
    val navigation = rememberNavController()
    val entry by navigation.currentBackStackEntryAsState()
    val page = entry?.destination?.route?.let(BotRolePage::valueOf) ?: BotRolePage.Profile
    var name by rememberSaveable(chat.id) { mutableStateOf(chat.name) }
    var tag by rememberSaveable(chat.id) { mutableStateOf(chat.role) }
    var instructions by rememberSaveable(chat.id) { mutableStateOf(profile?.instructions.orEmpty()) }
    var model by rememberSaveable(chat.id) { mutableStateOf(profile?.model.orEmpty()) }
    var effort by rememberSaveable(chat.id) { mutableStateOf(profile?.effort.orEmpty()) }
    var workDir by rememberSaveable(chat.id) { mutableStateOf(profile?.workDir.orEmpty()) }
    var permission by rememberSaveable(chat.id) { mutableStateOf(profile?.permission.orEmpty()) }
    var privateRole by rememberSaveable(chat.id) { mutableStateOf(profile?.privateRole ?: false) }
    var confirm by remember { mutableStateOf(false) }
    var confirmCopy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var replacement by remember { mutableStateOf<BotChat?>(null) }
    var returnTo by rememberSaveable(chat.id) { mutableStateOf(BotRolePage.Profile) }
    val pageScroll = BotRolePage.entries.map { rememberLazyListState() }
    val pageScope = rememberCoroutineScope()
    var memoryEntryId by rememberSaveable(chat.id) { mutableStateOf<String?>(null) }
    var memoryText by rememberSaveable(chat.id) { mutableStateOf("") }
    var deleteMemory by remember { mutableStateOf<BotMemory?>(null) }
    var deleteSchedule by remember { mutableStateOf<BotSchedule?>(null) }
    var taskName by rememberSaveable { mutableStateOf("") }
    var taskPrompt by rememberSaveable { mutableStateOf("") }
    var taskTime by rememberSaveable { mutableStateOf("") }
    var revealedRowId by remember { mutableStateOf<String?>(null) }
    val editable = state.connected && state.roleSettingsSupported && state.writable && !state.roleSaving
    val canEditSchedule = editable && state.schedulesAvailable
    val main = chat.id == state.mainBotId
    val showsDelete = state.botDeletionSupported && !state.isMainBot(chat.id)
    val inGroup = state.chats.any { it.room && chat.id in it.memberIds }
    val privacyHelp = when {
        !privateRole && main -> appText("主 Bot 不能开启隐私。")
        !privateRole && inGroup -> appText("将此 Bot 移出所有群聊后，才能开启隐私。")
        !privateRole && workDir.isBlank() -> appText("开启隐私前，请为此 Bot 设置独立的工作文件夹。")
        else -> appText("开启后，其他 Bot 无法读取它的工作文件夹、记忆和对话。向其他 Bot 分享内容需你批准。")
    }
    val permissionFooter = if (permission == "danger-full-access") {
        appText("允许修改工作区以外的文件，范围仍受主机系统权限限制。") + "\n" + privacyHelp
    } else privacyHelp
    val effectiveModel = profile?.model ?: profile?.appliedModel ?: state.defaultModel
    val effortRef = model.ifEmpty { profile?.appliedModel ?: state.defaultModel.orEmpty() }
    val openPage: (BotRolePage) -> Unit = { target ->
        if (page == BotRolePage.Profile || page == BotRolePage.Settings) returnTo = page
        revealedRowId = null
        if (navigation.previousBackStackEntry?.destination?.route == target.name) navigation.popBotPage()
        else {
            navigation.pushBotPage(target.name)
            pageScope.launch { pageScroll[target.ordinal].scrollToItem(0) }
        }
    }
    val details = state.roleDetails?.takeIf { it.botId == chat.id }
    val schedules = state.schedules.filter { it.botId == chat.id }
    val changes = buildMap<String, Any?> {
        if (name != chat.name) put("name", name)
        if (tag != chat.role) put("role", tag)
        if (instructions != profile?.instructions.orEmpty()) put("instructions", instructions)
        if (model != profile?.model.orEmpty()) put("model", model.ifEmpty { null })
        if (effort != profile?.effort.orEmpty()) put("effort", effort.ifEmpty { null })
        if (workDir != profile?.workDir.orEmpty()) put("workDir", workDir.ifEmpty { null })
        if (permission != profile?.permission.orEmpty()) put("permission", permission.ifEmpty { null })
        if (privateRole != (profile?.privateRole ?: false)) put("private", privateRole)
    }
    val save = { holder.updateBotRole(chat.id, changes) }
    LaunchedEffect(chat.id) { holder.openBotRole(chat.id) }
    LaunchedEffect(page, effortRef) { if (page == BotRolePage.Settings && effortRef.isNotBlank()) holder.loadBotRoleEfforts(effortRef) }
    val title = when (page) {
        BotRolePage.Profile -> ""
        BotRolePage.Settings -> appText("角色设置")
        BotRolePage.Memory -> appText("记忆")
        BotRolePage.MemoryEditor -> appText(if (memoryEntryId == null) "添加记忆" else "编辑记忆")
        BotRolePage.Schedule -> appText("定时任务")
        BotRolePage.NewSchedule -> appText("新建定时任务")
    }
    val goBack = {
        revealedRowId = null
        navigation.popBotPage()
    }
    val showsMemory = page == BotRolePage.Memory
    val showsSchedule = page == BotRolePage.Schedule
    val showsScheduleForm = page == BotRolePage.NewSchedule
    val compactRole = night && (page == BotRolePage.Profile ||
        (page != BotRolePage.Settings && returnTo == BotRolePage.Profile))
    BotPanel(title, dismiss, roleStyle = true, compactRole = compactRole,
        centerTitle = page != BotRolePage.Profile, systemGroupedColors = showsMemory || showsSchedule || showsScheduleForm,
        onNavigateBack = goBack.takeIf { page != BotRolePage.Profile },
        navigation = {
        if (page == BotRolePage.Profile) {
            if (!night) {
                BotPanelTextButton(appText("关闭"), dismiss, Modifier.testTag("bot.role-close"))
            }
        } else TopBarCircleButton(R.drawable.ic_back_chevron, appText("返回"), goBack, Modifier.testTag("bot.role-back"))
    }, action = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (page == BotRolePage.Profile) {
                TopBarCircleButton(R.drawable.ic_settings_outline, appText("角色设置"), { openPage(BotRolePage.Settings) },
                    Modifier.testTag("bot.role-settings"))
                if (night) TopBarCircleButton(R.drawable.ic_close, appText("关闭"), dismiss, Modifier.testTag("bot.role-close"))
            } else {
                if (page == BotRolePage.Settings) {
                    if (state.roleSaving) {
                        Box(Modifier.width(68.dp).height(44.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    } else if (night && changes.isEmpty()) TopBarCircleButton(R.drawable.ic_close, appText("关闭"), dismiss)
                    else DshGlassButton(appText("保存"),
                        { if (changes["permission"] == "danger-full-access") confirm = true else save() },
                        Modifier.widthIn(min = 68.dp).height(44.dp).testTag("bot.role-save"),
                        enabled = editable && changes.isNotEmpty() && name.isNotBlank()) {
                        Text(appText("保存"), Modifier.padding(horizontal = 14.dp), style = SettingsTypography.item, maxLines = 1)
                    }
                }
                if (showsMemory) {
                    DshGlassButton(appText("添加记忆"), {
                        memoryEntryId = null
                        memoryText = ""
                        revealedRowId = null
                        openPage(BotRolePage.MemoryEditor)
                    }, Modifier.size(44.dp).testTag("bot.role-memory-add"), enabled = editable) {
                        Icon(painterResource(R.drawable.ic_add), null, Modifier.size(22.dp))
                    }
                }
                if (page == BotRolePage.MemoryEditor) {
                    DshGlassButton(appText("保存"), {
                        holder.saveBotMemory(chat.id, memoryEntryId, memoryText)
                        openPage(BotRolePage.Memory)
                    }, Modifier.widthIn(min = 68.dp).height(44.dp).testTag("bot.memory-save"),
                        enabled = editable && memoryText.isNotBlank()) {
                        Text(appText("保存"), Modifier.padding(horizontal = 14.dp), style = SettingsTypography.item, maxLines = 1)
                    }
                }
                if (showsSchedule) {
                    DshGlassButton(appText("新建定时任务"), {
                        taskName = ""
                        taskPrompt = ""
                        taskTime = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                        revealedRowId = null
                        openPage(BotRolePage.NewSchedule)
                        pageScope.launch { pageScroll[BotRolePage.NewSchedule.ordinal].scrollToItem(0) }
                    }, Modifier.size(44.dp).testTag("bot.role-schedule-add"), enabled = canEditSchedule) {
                        Icon(painterResource(R.drawable.ic_add), null, Modifier.size(22.dp))
                    }
                }
                if (showsScheduleForm) {
                    DshGlassButton(appText("保存"), {
                        holder.scheduleBotDaily(chat.id, taskName, taskPrompt, taskTime)
                        openPage(BotRolePage.Schedule)
                    }, Modifier.widthIn(min = 68.dp).height(44.dp).testTag("bot.role-schedule-save"),
                        enabled = canEditSchedule && taskName.isNotBlank() && taskPrompt.isNotBlank()) {
                        Text(appText("保存"), Modifier.padding(horizontal = 14.dp), style = SettingsTypography.item, maxLines = 1)
                    }
                }
            }
        }
    }) {
        BotNavigationHost(navigation, BotRolePage.Profile.name, Modifier.weight(1f).fillMaxWidth()) {
            BotRolePage.entries.forEach { destination ->
                composable(destination.name) {
                    // 每个 entry 保留自己的正文、滚动位置和转场中的旧画面。
                    val page = destination
                    val showsMemory = page == BotRolePage.Memory
                    val showsSchedule = page == BotRolePage.Schedule
                    val showsScheduleForm = page == BotRolePage.NewSchedule
                    val surface = if (night && (showsMemory || showsSchedule || showsScheduleForm)) Color(0xFF1C1C1E) else colors.panel
                    Column(Modifier.fillMaxSize().background(surface)) rolePage@ {
                        if (page == BotRolePage.MemoryEditor) {
                            KeyboardDismissHost(Modifier.weight(1f).fillMaxWidth().imePadding().padding(top = 8.dp, bottom = 16.dp)) {
                                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(colors.row).padding(12.dp)) {
                                    BotRoleField(
                                        appText("记忆"), memoryText, enabled = true, multiline = true,
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 5.dp).testTag("bot.memory-editor")
                                    ) { memoryText = it }
                                }
                            }
                            return@rolePage
                        }
                        KeyboardDismissHost(Modifier.weight(1f).fillMaxWidth()) {
                            val showsProfile = page == BotRolePage.Profile
                            val showsSettings = page == BotRolePage.Settings
                            LazyColumn(Modifier.fillMaxSize().testTag("bot.role-panel"), state = pageScroll[page.ordinal],
                                verticalArrangement = Arrangement.spacedBy(when {
                                    showsProfile -> 35.dp
                                    showsSettings -> 15.dp
                                    showsMemory || showsSchedule -> 0.dp
                                    else -> 12.dp
                                }),
                                contentPadding = PaddingValues(top = if (showsMemory || showsSchedule || showsScheduleForm) 28.dp else 0.dp,
                                    bottom = 12.dp)) {
                                if (showsProfile) item {
                                    Column(Modifier.fillMaxWidth().padding(top = 52.dp, bottom = 18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        BotAvatar(chat, 80.dp, main)
                                        Text(chat.name, style = SettingsTypography.item.copy(fontSize = 32.sp, lineHeight = 40.sp,
                                            fontWeight = FontWeight.Bold), color = colors.text, textAlign = TextAlign.Center)
                                        if (chat.role.isNotEmpty()) {
                                            Text(chat.role, style = SettingsTypography.item.copy(fontSize = 15.sp, lineHeight = 18.sp),
                                                color = colors.secondary, textAlign = TextAlign.Center)
                                        }
                                        if (!profile?.instructions.isNullOrBlank()) {
                                            Text(profile.instructions, style = SettingsTypography.description.copy(fontSize = 13.sp),
                                                color = colors.secondary, textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                                when (page) {
                                    BotRolePage.Profile -> {
                                        val rowHeight = 52.dp
                                        item { SettingsSection(horizontalPadding = 20.dp, cornerRadius = 26.dp) {
                                            SettingsValueRow(
                                                appText("模型"),
                                                state.models.firstOrNull { it.id == effectiveModel }?.title ?: effectiveModel ?: "—",
                                                minHeight = rowHeight,
                                            )
                                            SettingsDivider()
                                            SettingsValueRow(
                                                appText("权限"),
                                                state.permissions.firstOrNull { it.id == profile?.permission }?.title ?: profile?.permission ?: "—",
                                                minHeight = rowHeight,
                                            )
                                            SettingsDivider()
                                            SettingsValueRow(
                                                appText("工作文件夹"), profile?.workDir ?: appText("总工作区"),
                                                minHeight = rowHeight, valueMaxLines = Int.MAX_VALUE,
                                            )
                                        } }
                                        item { SettingsSection(horizontalPadding = 20.dp, cornerRadius = 26.dp) {
                                            if (state.memoryAvailable) {
                                                SettingsValueRow(appText("记忆"), details?.memories?.size?.toString() ?: "—", minHeight = rowHeight) {
                                                    openPage(BotRolePage.Memory)
                                                }
                                                SettingsDivider()
                                            }
                                            SettingsValueRow(appText("定时任务"), schedules.size.toString(), minHeight = rowHeight) {
                                                openPage(BotRolePage.Schedule)
                                            }
                                            details?.let { value ->
                                                val input = value.inputTokens
                                                val output = value.outputTokens
                                                if (input != null && output != null) {
                                                    SettingsDivider()
                                                    SettingsValueRow(appText("近 30 天用量"),
                                                        java.text.NumberFormat.getInstance().format(input + output), minHeight = rowHeight)
                                                }
                                            }
                                        } }
                                    }
                                    BotRolePage.Settings -> {
                                        item {
                                            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 44.dp, bottom = 27.dp)
                                                .testTag("bot.role-settings-identity"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                BotAvatar(chat, 56.dp, main)
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(chat.name, style = SettingsTypography.title.copy(fontSize = 22.sp, lineHeight = 28.sp,
                                                        fontWeight = FontWeight.Bold), color = colors.text)
                                                    if (chat.role.isNotEmpty()) {
                                                        Text(chat.role, style = SettingsTypography.description, color = colors.secondary)
                                                    }
                                                }
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection(appText("资料"), footer = appText("标签为选填，会显示在 Bot 名字下方。")) {
                                                BotRoleField(appText("名字"), name, editable, minHeight = botRoleSettingsRowHeight) { name = it }
                                                SettingsDivider()
                                                BotRoleField(appText("标签"), tag, editable, minHeight = botRoleSettingsRowHeight) { tag = it }
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection(appText("模型"), footer = appText("模型更改从下一条消息开始生效。")) {
                                                BotRoleSelector(appText("模型"), model, appText("默认模型"), state.models, editable,
                                                    minHeight = botRoleSettingsRowHeight, modifier = Modifier.testTag("bot.role-model-picker")) {
                                                    if (model != it) { model = it; effort = "" }
                                                }
                                                val efforts = state.efforts.takeIf { state.effortModel == effortRef }.orEmpty()
                                                if (efforts.isNotEmpty() || effort.isNotEmpty()) {
                                                    SettingsDivider()
                                                    BotRoleSelector(appText("推理强度"), effort, appText("默认"), efforts, editable,
                                                        minHeight = botRoleSettingsRowHeight) { effort = it }
                                                }
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection(appText("工作区与权限"), footer = permissionFooter) {
                                                BotRoleField(appText("工作文件夹"), workDir, editable, appText("总工作区"),
                                                    minHeight = botRoleSettingsRowHeight) { workDir = it }
                                                SettingsDivider()
                                                BotRoleSelector(appText("权限"), permission, appText("默认权限"), state.permissions, editable,
                                                    minHeight = botRoleSettingsRowHeight) {
                                                    permission = it
                                                }
                                                SettingsDivider()
                                                val canTogglePrivacy = editable && !main
                                                Row(Modifier.fillMaxWidth().heightIn(min = botRoleSettingsRowHeight)
                                                    .toggleable(privateRole, enabled = canTogglePrivacy, role = Role.Switch, onValueChange = { privateRole = it }),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text(appText("隐私"), Modifier.weight(1f), style = SettingsTypography.item)
                                                    DshSwitch(privateRole, onCheckedChange = null, enabled = canTogglePrivacy, wideTrack = true)
                                                }
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection(appText("说明"), footer = appText("这段说明会写入 Bot 的系统提示词。")) {
                                                BotRoleField(appText("说明"), instructions, editable, appText("这个 Bot 负责什么…"),
                                                    multiline = true) { instructions = it }
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection(appText("操控"), footer = appText("各 Bot 的电脑操控授权可在 DS Bot 网页端管理。")) {
                                                SettingsValueRow(appText("电脑操控"), appText(if (state.computerEnabled) "已开启" else "已关闭"),
                                                    minHeight = botRoleSettingsRowHeight)
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection {
                                                if (state.memoryAvailable) {
                                                    SettingsValueRow(appText("记忆"), "", enabled = editable, minHeight = botRoleSettingsRowHeight) { openPage(BotRolePage.Memory) }
                                                    SettingsDivider()
                                                }
                                                SettingsValueRow(appText("定时任务"), "", enabled = editable, minHeight = botRoleSettingsRowHeight) { openPage(BotRolePage.Schedule) }
                                            }
                                        }
                                        if (main) item {
                                            BotRoleSettingsSection(appText("主 Bot"), footer = appText("主 Bot 可以创建和修改团队 Bot，并管理群聊。")) {
                                                val candidates = state.chats.filter { !it.room && it.id != chat.id && it.profile?.privateRole != true }
                                                var menu by remember { mutableStateOf(false) }
                                                Box {
                                                    SettingsValueRow(appText("更换主 Bot"), "", enabled = editable && candidates.isNotEmpty(),
                                                        minHeight = botRoleSettingsRowHeight, showIndicator = false) { menu = true }
                                                    DshMenu(menu, { menu = false }) {
                                                        candidates.forEach { candidate ->
                                                            DshMenuItem({ Text(candidate.name) }, { menu = false; replacement = candidate })
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        item {
                                            BotRoleSettingsSection(appText("管理"), footer = appText("复制分工和模型，新 Bot 从空白记忆开始。")) {
                                                SettingsValueRow(appText("复制一份"), "", enabled = editable,
                                                    minHeight = botRoleSettingsRowHeight, showIndicator = false) { confirmCopy = true }
                                                if (showsDelete) {
                                                    SettingsDivider()
                                                    SettingsValueRow(
                                                        appText("删除 Bot"), "", enabled = editable,
                                                        modifier = Modifier.testTag("bot.role-delete"), destructive = true, minHeight = botRoleSettingsRowHeight,
                                                        onClick = { confirmDelete = true }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    BotRolePage.Memory -> {
                                        val memories = details?.memories.orEmpty()
                                        if (memories.isEmpty()) item {
                                            BotRoleSettingsSection {
                                                Text(appText("还没有记忆"), Modifier.padding(vertical = 16.dp),
                                                    style = SettingsTypography.item, color = colors.secondary)
                                            }
                                        }
                                        itemsIndexed(memories, key = { _, memory -> memory.id }) { index, memory ->
                                            BotRoleListRow(
                                                modifier = Modifier.testTag("bot.role-memory.${memory.id}"),
                                                first = index == 0,
                                                last = index == memories.lastIndex,
                                                canDelete = editable,
                                                revealed = revealedRowId == memory.id,
                                                onReveal = { revealedRowId = memory.id },
                                                onClose = { revealedRowId = null },
                                                onDelete = { deleteMemory = memory },
                                                onClick = if (editable) ({
                                                    memoryEntryId = memory.id
                                                    memoryText = memory.text
                                                    revealedRowId = null
                                                    openPage(BotRolePage.MemoryEditor)
                                                }) else null,
                                            ) {
                                                Box(Modifier.heightIn(min = 52.dp).padding(vertical = 12.dp),
                                                    contentAlignment = Alignment.CenterStart) {
                                                    Text(memory.text, style = SettingsTypography.item, color = MaterialTheme.colorScheme.onSurface)
                                                }
                                            }
                                        }
                                    }
                                    BotRolePage.MemoryEditor -> Unit
                                    BotRolePage.Schedule -> {
                                        if (schedules.isEmpty()) item {
                                            BotRoleSettingsSection {
                                                Text(appText("还没有定时任务"), Modifier.padding(vertical = 16.dp),
                                                    style = SettingsTypography.item, color = colors.secondary)
                                            }
                                        }
                                        itemsIndexed(schedules, key = { _, schedule -> schedule.id }) { index, schedule ->
                                            BotRoleListRow(
                                                modifier = Modifier.testTag("bot.role-schedule.${schedule.id}"),
                                                first = index == 0,
                                                last = index == schedules.lastIndex,
                                                canDelete = canEditSchedule && !schedule.sessionId.isNullOrBlank(),
                                                revealed = revealedRowId == schedule.id,
                                                onReveal = { revealedRowId = schedule.id },
                                                onClose = { revealedRowId = null },
                                                onDelete = { deleteSchedule = schedule },
                                            ) {
                                                BotRoleScheduleText(schedule.title, schedule.next)
                                            }
                                        }
                                    }
                                    BotRolePage.NewSchedule -> item {
                                        BotRoleSettingsSection {
                                            BotRoleField(appText("任务名称"), taskName, canEditSchedule, showsLabel = false,
                                                modifier = Modifier.testTag("bot.role-schedule-name"), minHeight = 52.dp) { taskName = it }
                                            SettingsDivider()
                                            BotRoleField(appText("任务内容"), taskPrompt, canEditSchedule, multiline = true, showsLabel = false,
                                                modifier = Modifier.testTag("bot.role-schedule-prompt"), minHeight = 52.dp) { taskPrompt = it }
                                            SettingsDivider()
                                            Row(
                                                Modifier.fillMaxWidth().heightIn(min = 64.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(appText("每天运行时间"), Modifier.weight(1f), style = SettingsTypography.item)
                                                DshCompactTimePicker(taskTime, canEditSchedule, Modifier.testTag("bot.role-schedule-time")) {
                                                    taskTime = it
                                                }
                                            }
                                        }
                                    }
                                }
                                state.roleError?.let { error -> item { Text(botErrorText(error), color = MaterialTheme.colorScheme.error) } }
                            }
                        }
                    }
                }
            }
        }
    }
    deleteMemory?.let { entry ->
        BotRoleConfirmation(appText("删除这条记忆？"), appText("删除"), { deleteMemory = null }, destructive = true) {
            holder.forgetBotMemory(chat.id, entry.id)
        }
    }
    deleteSchedule?.let { task ->
        DshAlertDialog(
            title = appText("删除这个定时任务？"),
            onDismissRequest = { deleteSchedule = null },
            dismissLabel = appText("取消"),
            confirmLabel = appText("删除"),
            confirmDestructive = true,
            confirmEnabled = canEditSchedule,
            onConfirm = {
                deleteSchedule = null
                holder.deleteBotSchedule(chat.id, task.id)
            },
        )
    }
    replacement?.let { candidate ->
        BotRoleConfirmation(appText("更换主 Bot？"), appText("确认"), { replacement = null }) {
            holder.replacePrimaryBotRole(chat.id, candidate.id)
        }
    }
    if (confirmCopy) BotRoleConfirmation(appText("复制这个角色？"), appText("复制一份"), { confirmCopy = false }) {
        holder.duplicateBotRole(chat.id)
    }
    if (confirmDelete) DshAlertDialog(
        title = appText("删除 Bot？"),
        message = String.format(appText("将“%s”移出团队和所在群聊。"), chat.name),
        onDismissRequest = { confirmDelete = false },
        dismissLabel = appText("取消"),
        confirmLabel = appText("删除"),
        confirmDestructive = true,
        confirmEnabled = editable && showsDelete,
        onConfirm = {
            confirmDelete = false
            holder.deleteBotRole(chat.id)
        }
    )
    if (confirm) DshAlertDialog(
        title = appText("确认授予完全权限？"),
        onDismissRequest = { confirm = false },
        dismissLabel = appText("取消"),
        confirmLabel = appText("确认"),
        confirmDestructive = true,
        onConfirm = { confirm = false; save() }
    )
}

@Composable
private fun BotRoleSettingsSection(
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsSection(title, footer, horizontalPadding = 20.dp, cornerRadius = 26.dp,
        headingStyle = SettingsTypography.item, content = content)
}

@Composable
private fun BotRoleField(title: String, value: String, enabled: Boolean, placeholder: String = title,
    multiline: Boolean = false, modifier: Modifier = Modifier, minHeight: Dp = 44.dp,
    showsLabel: Boolean = true, minLines: Int = 1, maxLines: Int = Int.MAX_VALUE, change: (String) -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface
    val style = SettingsTypography.item.copy(color = color.copy(alpha = if (enabled) 1f else 0.40f))
    val leading = multiline || !showsLabel
    val editor: @Composable (Modifier) -> Unit = { fieldModifier ->
        BasicTextField(value, change, fieldModifier.keyboardDismissExclusion().semantics { contentDescription = title }, enabled = enabled,
            singleLine = !multiline, minLines = minLines, maxLines = maxLines, textStyle = style.copy(
                textAlign = if (leading) TextAlign.Start else TextAlign.End
            ), decorationBox = { inner ->
                Box(contentAlignment = when {
                    multiline -> Alignment.TopStart
                    leading -> Alignment.CenterStart
                    else -> Alignment.CenterEnd
                }) {
                    if (value.isEmpty()) Text(placeholder, style = style, color = color.copy(alpha = 0.30f))
                    inner()
                }
            })
    }
    if (!showsLabel) {
        editor(modifier.fillMaxWidth().heightIn(min = minHeight).wrapContentHeight().padding(vertical = 10.dp))
    } else if (multiline) {
        editor(modifier.fillMaxWidth().heightIn(min = 88.dp).padding(vertical = 8.dp))
    } else {
        Row(modifier.fillMaxWidth().heightIn(min = minHeight), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = SettingsTypography.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
            editor(Modifier.weight(1f))
        }
    }
}

@Composable
private fun BotRoleSelector(title: String, selected: String, fallback: String, options: List<BotRoleOption>,
    enabled: Boolean, minHeight: Dp = 44.dp, modifier: Modifier = Modifier, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val choices = remember(options, selected, fallback) {
        buildList {
            add(DshSelectionOption("", fallback))
            if (selected.isNotEmpty() && options.none { it.id == selected }) add(DshSelectionOption(selected, selected))
            addAll(options.map { DshSelectionOption(it.id, it.title) })
        }
    }
    Box {
        SettingsValueRow(
            title = title,
            value = options.firstOrNull { it.id == selected }?.title ?: selected.ifEmpty { fallback },
            modifier = modifier,
            enabled = enabled,
            isMenu = true,
            minHeight = minHeight,
            emphasizeSelection = true,
        ) { expanded = true }
        DshSelectionPopup(
            expanded = expanded && enabled,
            options = choices,
            selectedKey = selected,
            onDismissRequest = { expanded = false },
            onSelect = { key -> expanded = false; select(key) },
            alignToEnd = true,
            menuWidth = 240.dp,
            labelMaxLines = 2,
        )
    }
}


@Composable
private fun BotRoleConfirmation(title: String, confirmLabel: String, dismiss: () -> Unit,
    destructive: Boolean = false, confirm: () -> Unit) {
    DshAlertDialog(title, dismiss, dismissLabel = appText("取消"), confirmLabel = confirmLabel,
        confirmDestructive = destructive, onConfirm = { dismiss(); confirm() })
}
