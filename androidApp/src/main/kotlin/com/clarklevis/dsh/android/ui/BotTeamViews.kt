package com.clarklevis.dsh.android.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import com.clarklevis.dsh.android.R
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.facade.BotChat
import com.clarklevis.dsh.shared.facade.BotSection
import com.clarklevis.dsh.shared.facade.BotTeam
import com.clarklevis.dsh.shared.facade.BotTeamPalette
import com.clarklevis.dsh.shared.facade.SharedBotSnapshot

internal data class TeamRequest(val move: String? = null, val rename: String? = null) : java.io.Serializable

private val BotTeamPalette.light get() = botPaletteColor(lightRgb)
private val BotTeamPalette.base get() = botPaletteColor(baseRgb)
private val BotTeamPalette.deep get() = botPaletteColor(deepRgb)
private val BotTeamPalette.ink get() = botPaletteColor(inkRgb)
private val BotTeamPalette.card get() = botPaletteColor(cardRgb)
private val BotTeamPalette.accent get() = botPaletteColor(accentRgb)
private val BotTeamPalette.badgeAccent get() = botPaletteColor(badgeAccentRgb)
private val BotTeamPalette.strap get() = botPaletteColor(strapRgb)
private val BotTeamPalette.stitch get() = if (dark) accent else base

@Composable private fun teamPalette(index: Int): BotTeamPalette {
    val dark = isSystemInDarkTheme()
    return remember(index, dark) { BotTeamPalette(index, dark) }
}

@Composable private fun MetalRivet(compact: Boolean) {
    Box(Modifier.size(if (compact) 7.dp else 11.dp)
        .dropShadow(CircleShape, Shadow(2.dp, Color(0x5423194B), offset = DpOffset(0.dp, 1.dp)))
        .background(Brush.verticalGradient(listOf(Color(0xFFF8FCFF), Color(0xFF89859C),
            Color(0xFFD5D3E5), Color(0xFFFAFAFF))), CircleShape)
        .border(.6.dp, Color.White.copy(.55f), CircleShape), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.padding(top = 1.dp).size(if (compact) 3.dp else 7.dp, if (compact) 1.75.dp else 2.75.dp).background(Color.White.copy(.81f), CircleShape))
    }
}

@Composable private fun PocketFlap(leather: BotTeamPalette, mini: Boolean, modifier: Modifier) {
    val shape = if (mini) RoundedCornerShape(7.dp) else RoundedCornerShape(12.dp, 12.dp, 22.dp, 22.dp)
    val seam = if (mini) RoundedCornerShape(5.dp) else RoundedCornerShape(8.dp, 8.dp, 17.dp, 17.dp)
    val light = botPaletteColor(leather.faceTopRgb)
    val tint = botPaletteColor(leather.faceBottomRgb)
    val shade = if (leather.dark) leather.deep else leather.badgeAccent
    Box(modifier.dropShadow(shape, Shadow(8.dp, shade.copy(.2f), offset = DpOffset(0.dp, (-3).dp)))
        .background(Brush.verticalGradient(if (mini || leather.dark) listOf(light, tint) else listOf(light, tint, tint)), shape)
        .innerShadow(shape, Shadow(2.dp, Color.White.copy(if (leather.dark) .15f else .7f), offset = DpOffset(0.dp, 2.dp)))
        .innerShadow(shape, Shadow(4.dp, leather.strap.copy(.24f), offset = DpOffset(0.dp, (-3).dp)))
        .border(.9.dp, Color.White.copy(if (leather.dark) .15f else .55f), shape)) {
        Canvas(Modifier.matchParentSize().padding(if (mini) 3.dp else 6.dp)) {
            val outline = seam.createOutline(size, layoutDirection, this)
            val stitch = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            translate(top = 1.dp.toPx()) {
                drawOutline(outline, Color.White.copy(if (leather.dark) .03f else .15f), style = stitch)
            }
            drawOutline(outline, leather.badgeAccent.copy(.26f), style = stitch)
        }
        if (!mini) Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            repeat(2) { MetalRivet(compact = true) }
        }
    }
}

@Composable private fun TeamPocket(
    name: String, members: List<BotChat>, index: Int, mini: Boolean = false, modifier: Modifier = Modifier, firstBadge: Boolean = false,
) {
    val leather = teamPalette(index)
    val lining = if (leather.dark) leather.base else botPaletteColor(leather.strapHighlightRgb)
    val shade = if (leather.dark) leather.deep else leather.badgeAccent
    val back = RoundedCornerShape(if (mini) 10.dp else 24.dp)
    val top = if (mini) 7.dp else if (firstBadge) 132.dp else 22.dp
    val liningTop = top + 9.dp
    Box(modifier.then(if (mini) Modifier.width(60.dp) else Modifier.fillMaxWidth())) {
        Box(Modifier.matchParentSize().padding(top = top, bottom = if (mini) 6.dp else 1.dp)
            .dropShadow(back, Shadow(3.dp, shade.copy(.14f), offset = DpOffset(0.dp, 1.dp)))
            .dropShadow(back, Shadow(11.dp, shade.copy(.18f), offset = DpOffset(0.dp, 7.dp)))
            .background(Brush.verticalGradient(listOf(if (leather.dark) leather.light else botPaletteColor(leather.photoBottomRgb),
                lining, if (leather.dark) leather.deep else leather.strap)), back)
            .innerShadow(back, Shadow(2.dp, Color.White.copy(if (leather.dark) .2f else .74f), offset = DpOffset(0.dp, 2.dp))))
        if (!mini) Box(Modifier.matchParentSize().padding(horizontal = 7.dp)
            .padding(top = liningTop, bottom = 13.dp)
            .background(Brush.verticalGradient(listOf(lining, shade)), RoundedCornerShape(19.dp)))
        Column {
            Box(Modifier.fillMaxWidth().heightIn(min = if (mini) 30.dp else if (firstBadge) 213.dp else 103.dp), contentAlignment = Alignment.BottomCenter) {
                if (firstBadge) {
                    Column(Modifier.size(156.dp, 197.dp).background(leather.card.copy(if (leather.dark) .94f else .60f), RoundedCornerShape(19.dp))
                        .drawBehind { drawRoundRect(leather.stitch, cornerRadius = CornerRadius(19.dp.toPx()),
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))) }
                        .padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(42.dp)) {
                        Spacer(Modifier.size(48.dp, 9.dp).background(Color.Gray.copy(.42f), CircleShape))
                        Icon(painterResource(R.drawable.ic_add), null, Modifier.size(60.dp).shadow(5.dp, CircleShape)
                            .background(leather.card).padding(16.dp), tint = leather.ink)
                    }
                } else if (members.isEmpty()) {
                    if (mini) Icon(painterResource(R.drawable.ic_add), null, Modifier.size(17.dp), tint = leather.ink)
                    else Text(appText("还没有成员"), Modifier.align(Alignment.Center)
                        .padding(top = liningTop).padding(horizontal = 20.dp, vertical = 8.dp),
                        color = leather.ink, fontSize = 15.sp, textAlign = TextAlign.Center)
                } else {
                    Row(Modifier.padding(horizontal = if (mini) 3.dp else 16.dp).widthIn(max = if (mini) 48.dp else 293.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (mini) 2.dp else 10.dp, Alignment.CenterHorizontally)) {
                        members.take(if (mini) 2 else 3).forEachIndexed { i, member ->
                            // 下边缘藏在袋口内，露出的部分只有上方两个圆角。
                            val cardShape = if (mini) RoundedCornerShape(4.dp)
                                else RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                            Column(Modifier.weight(1f, fill = false).width(if (mini) 21.dp else 91.dp)
                                .offset(y = if (mini) 3.dp else 7.dp).rotate((i - 1) * 3f)
                                .dropShadow(cardShape, Shadow(10.dp, Color(0x2E211536), offset = DpOffset(0.dp, 5.dp)))
                                .dropShadow(cardShape, Shadow(2.dp, Color(0x1C2A224A), offset = DpOffset(0.dp, 1.dp)))
                                .clip(cardShape).background(Brush.verticalGradient(if (leather.dark) listOf(leather.card, leather.card)
                                    else listOf(Color.White, Color(0xFFFAF9FF), Color(0xFFE6E5F1))))
                                .border(.75.dp, Color.White.copy(if (leather.dark) .16f else .75f), cardShape)
                                .padding(top = if (mini) 2.dp else 9.dp, bottom = if (mini) 7.dp else 13.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(if (mini) 2.dp else 5.dp)) {
                                Box(Modifier.size(if (mini) 9.dp else 29.dp, if (mini) 2.dp else 6.dp)
                                    .dropShadow(CircleShape, Shadow(1.dp, Color.White.copy(if (leather.dark) .15f else 1f), offset = DpOffset(0.dp, 1.dp)))
                                    .background(if (leather.dark) leather.stitch else botPaletteColor(leather.photoBottomRgb), CircleShape)
                                    .innerShadow(CircleShape, Shadow(2.dp, Color(0x4F362F5C), offset = DpOffset(0.dp, 1.5.dp))))
                                BotAvatar(member, if (mini) 17.dp else 48.dp)
                                if (!mini) Text(member.name, Modifier.padding(horizontal = 4.dp), color = botPaletteColor(leather.cardInkRgb),
                                    fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = if (mini) 22.dp else 76.dp), contentAlignment = Alignment.Center) {
                PocketFlap(leather, mini, Modifier.matchParentSize())
                if (mini) Box(Modifier.size(19.dp, 4.dp).background(Color.White.copy(.9f), CircleShape))
                else {
                    val reliefOffset = with(LocalDensity.current) { 1.dp.toPx() }
                    Row(Modifier.padding(horizontal = 26.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(name, Modifier.weight(1f), fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                            color = leather.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(shadow = androidx.compose.ui.graphics.Shadow(
                                Color.White.copy(if (leather.dark) .16f else .44f), androidx.compose.ui.geometry.Offset(0f, reliefOffset), reliefOffset * .65f)))
                        Text(appText("%1\$s 位成员", members.size), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = leather.ink)
                        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp), tint = leather.badgeAccent)
                    }
                }
            }
        }
    }
}

@Composable internal fun TeamShortcut(state: SharedBotSnapshot, modifier: Modifier, open: () -> Unit) {
    val colors = botColors()
    Row(modifier.heightIn(min = 88.dp).botHomeGlass(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = open)
        .padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.hasSectionList) TeamPocket("", state.teamCover, 0, true)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (state.hasSectionList) appText("我的团队") else appText("我的 Bot"), fontSize = 16.sp, lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold, color = colors.text)
            Text(if (state.hasSectionList) appText("%1\$s 个团队 · %2\$s 位 Bot", state.teams.size, state.roster.size)
                else appText("%1\$s 个 Bot", state.roster.size), fontSize = 12.sp, lineHeight = 16.sp, color = colors.cardSecondary)
        }
    }
}

@Composable internal fun TeamFilter(state: SharedBotSnapshot, filter: String?, select: (String?) -> Unit) {
    val colors = botColors()
    var show by remember { mutableStateOf(false) }
    Box(Modifier.padding(end = 12.dp)) {
        Row(Modifier.widthIn(min = 97.dp, max = 144.dp).heightIn(min = 44.dp)
            .dshWorkspaceGlass(CircleShape, DshGlassStyle.CONTROL)
            .testTag("bot.team.filter").clickable(role = Role.Button) { show = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
            Text(state.sections.find { it.id == filter }?.name ?: appText("全部团队"), Modifier.weight(1f, false),
                color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(12.dp), tint = colors.text)
        }
        DshMenu(show, { show = false }, Modifier.width(220.dp).heightIn(max = 520.dp),
            alignToEnd = true, expandFromAnchor = true) {
            (listOf(null) + state.sections).forEach { section ->
                val current = section?.id == filter
                DshMenuItem({ Text(section?.name ?: appText("全部团队"), fontSize = 17.sp) },
                    { show = false; select(section?.id) }, modifier = Modifier.semantics { selected = current }, minHeight = 44.dp,
                    leadingIcon = { if (current) Icon(painterResource(R.drawable.ic_menu_check), null, Modifier.size(17.dp)) })
            }
        }
    }
}

@Composable private fun TeamMemberBackdrop() {
    val dark = isSystemInDarkTheme()
    val size = LocalWindowInfo.current.containerSize
    if (size.width > size.height || with(LocalDensity.current) { size.width.toDp() > 600.dp }) {
        HarnessAnimatedBackground(Modifier.fillMaxSize(), animationEnabled = false, lavender = true)
    } else {
        Image(painterResource(R.drawable.bot_team_backdrop), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        if (dark) listOf(Color(0xD91E1830), Color(0xF5191721), Color(0xF21C1926))
        else listOf(Color(0x85F9F7FF), Color(0xEBFAF9FE), Color(0xDBF9F7FF)))))
}

private fun Modifier.teamControl(shape: Shape, dark: Boolean) =
    dropShadow(shape, Shadow(radius = 14.dp, color = Color(0x12593373), offset = DpOffset(0.dp, 4.dp)))
        .background(if (dark) Color(0xFF292733) else Color(0xC2FFFFFF), shape)
        .border(1.dp, Color.White.copy(if (dark) .13f else .85f), shape)

@Composable private fun TeamPage(title: String, back: () -> Unit, action: @Composable () -> Unit,
    footer: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier, memberPage: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    val colors = botColors()
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.soft, colors.background, colors.background)))) {
        if (memberPage) TeamMemberBackdrop()
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                Text(title, Modifier.padding(horizontal = 94.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TopBarCircleButton(R.drawable.ic_back_chevron, appText("返回"), back, Modifier.testTag("bot.team.back"))
                    Spacer(Modifier.weight(1f))
                    action()
                }
            }
            val compact = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() < 500.dp }
            Column(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                content()
                if (compact) footer?.invoke()
            }
            if (!compact && footer != null) Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = if (memberPage) 29.dp else 10.dp)) { footer() }
        }
    }
}

@Composable internal fun TeamWallet(
    state: SharedBotSnapshot, back: () -> Unit, roster: () -> Unit, edit: (TeamRequest) -> Unit,
    disband: (String) -> Unit, select: (String) -> Unit,
) {
    val colors = botColors()
    val destructive = if (isSystemInDarkTheme()) Color(0xFFFF8078) else Color(0xFFFF3B30)
    var confirming by remember { mutableStateOf<BotSection?>(null) }
    var menuId by remember(state.canEditSections) { mutableStateOf<String?>(null) }
    val selected = state.teams.firstOrNull { it.section.id == menuId }
    // 只在长按期间重绘被选中的卡袋，避免复制工牌的交互和无障碍节点。
    val preview = if (selected != null) rememberGraphicsLayer() else null
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var pocket by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val backdrop = if (preview == null) Modifier else Modifier.onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithContent {
            drawContent()
            drawRect(Color.Black.copy(alpha = .2f))
            translate(pocket.x - origin.x, pocket.y - origin.y) { drawLayer(preview) }
        }
    TeamPage(appText("我的团队"), back, {
        if (state.canEditSections) DshGlassButton(appText("新建团队"), { edit(TeamRequest()) }, Modifier.size(44.dp).testTag("bot.team.new"), enabled = !state.sectionSaving) {
            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp))
        }
    }, modifier = backdrop) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("bot.teams.all").clickable(role = Role.Button, onClick = roster),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            state.roster.firstOrNull { it.id == state.mainBotId }?.let {
                BotAvatar(it, 40.dp, main = true)
                Column(Modifier.weight(1f)) {
                    Text(it.name, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Text(appText("个人助理"), color = colors.secondary, fontSize = 13.sp)
                }
            }
            Text(appText("全部 %1\$s 位 Bot", state.roster.size), color = colors.purple, fontSize = 15.sp)
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(15.dp), tint = colors.purple)
        }
        if (state.sectionUpdateRequired) Text(appText("请更新并重启主机端网关，然后重新连接。"), color = colors.secondary)
        if (state.teams.isEmpty()) {
            if (state.canEditSections) TeamPocket(appText("新建团队"), emptyList(), 0,
                modifier = Modifier.clickable(role = Role.Button) { edit(TeamRequest()) })
            else Text(appText("暂无团队"), color = colors.secondary)
        }
        state.teams.forEach { team ->
            val section = team.section
            key(section.id) {
                val active = section.id == menuId
                val highlight = if (!active || preview == null) Modifier else Modifier
                    .onGloballyPositioned { pocket = it.positionInRoot() }
                    .drawWithContent {
                        preview.record { this@drawWithContent.drawContent() }
                        drawLayer(preview)
                    }
                Box(highlight) {
                    TeamPocket(section.name, team.members, team.colorIndex, modifier = Modifier.testTag("bot.section." + section.id)
                        .combinedClickable(role = Role.Button, onClick = { select(section.id) },
                            onLongClick = if (state.canEditSections && !state.sectionSaving) ({ menuId = section.id }) else null))
                    if (state.canEditSections) BotContextMenu(active, { menuId = null }) {
                        DshMenuItem({ Text(appText("重命名团队"), fontSize = 17.sp) },
                            { menuId = null; edit(TeamRequest(rename = section.id)) },
                            enabled = !state.sectionSaving, minHeight = 44.dp,
                            leadingIcon = { Icon(painterResource(R.drawable.ic_session_rename), null, Modifier.size(20.dp)) })
                        if (state.canDeleteSections) {
                            DshMenuItem({ Text(appText("解散团队"), color = destructive, fontSize = 17.sp) },
                                { menuId = null; confirming = section },
                                enabled = !state.sectionSaving, minHeight = 44.dp,
                                leadingIcon = { Icon(painterResource(R.drawable.ic_disband_team), null, Modifier.size(22.dp), tint = destructive) })
                        }
                    }
                }
            }
        }
    }
    confirming?.let { section ->
        DshAlertDialog(
            title = String.format(appText("解散“%s”？"), section.name),
            message = appText("成员会保留在「全部 Bot」中，群聊和聊天记录不会删除。"),
            onDismissRequest = { confirming = null },
            dismissLabel = appText("取消"),
            confirmLabel = appText("解散"),
            confirmDestructive = true,
            confirmEnabled = state.canDeleteSections && !state.sectionSaving &&
                state.sections.any { it.id == section.id && it.name == section.name },
            onConfirm = { confirming = null; disband(section.id) },
            dimAmount = 0.2f,
        )
    }
}

@Composable internal fun TeamDetail(
    team: BotTeam, state: SharedBotSnapshot, back: () -> Unit, profile: (String) -> Unit, chat: (String) -> Unit,
    edit: (TeamRequest) -> Unit, add: () -> Unit, group: () -> Unit,
) {
    val colors = botColors()
    val section = team.section
    val leather = teamPalette(team.colorIndex)
    val accent = leather.badgeAccent
    TeamPage(appText("团队成员"), back, {
        if (state.canEditSections) Box(Modifier.sizeIn(minWidth = 88.dp, minHeight = 44.dp)
            .clip(CircleShape).background(colors.row.copy(if (leather.dark) 1f else .72f))
            .testTag("bot.team.rename").clickable(role = Role.Button) { edit(TeamRequest(rename = section.id)) }
            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(appText("重命名"), color = colors.purple, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }, memberPage = true, footer = if (team.members.isEmpty()) null else {
        @Composable {
            val enabled = state.connected && state.writable && state.conversation.supported
            Row(Modifier.fillMaxWidth().heightIn(min = 78.dp).alpha(if (enabled) 1f else .5f)
                .teamControl(RoundedCornerShape(23.dp), leather.dark).clip(RoundedCornerShape(23.dp))
                .testTag("bot.team.room").clickable(enabled, role = Role.Button, onClick = group).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(R.drawable.bot_group_avatar), null, Modifier.size(42.dp), tint = colors.purple)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(appText("发起群聊"), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                    Text(appText("选择要一起讨论的成员"), fontSize = 13.sp, lineHeight = 18.sp, color = colors.text.copy(.6f))
                }
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(17.dp), tint = colors.text)
            }
        }
    }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(section.name, Modifier.weight(1f), color = colors.text, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 40.sp)
            Text(appText("%1\$s 位成员", team.members.size), color = colors.text.copy(.63f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        if (team.members.isEmpty()) {
            TeamPocket(section.name, emptyList(), team.colorIndex, firstBadge = state.canEditSections,
                modifier = Modifier.testTag("bot.team.first").clickable(enabled = state.canEditSections, role = Role.Button, onClick = add))
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(appText("还没有成员"), color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(appText("从已有 Bot 中选一位，放入第一张工牌。"), color = colors.secondary, fontSize = 14.sp)
            }
            if (state.canEditSections) TeamButton(appText("调入成员"), "bot.team.add", true, add)
        } else {
            BoxWithConstraints {
                val min = if (LocalDensity.current.fontScale >= 1.4f) 246.dp else 145.dp
                val count = ((maxWidth + 16.dp) / (min + 16.dp)).toInt().coerceIn(1, 3)
                val width = (maxWidth - 16.dp * (count - 1)) / count
                val members = team.members + if (state.canEditSections) listOf(null) else emptyList()
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    members.chunked(count).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { member ->
                                if (member != null) TeamBadge(member, team.colorIndex, state.canEditSections,
                                    Modifier.width(width), profile, chat, edit)
                                else Column(Modifier.width(width).padding(top = 14.dp).heightIn(min = badgeHeight())
                                    .background(Color.White.copy(if (leather.dark) .035f else .27f), RoundedCornerShape(22.dp))
                                    .drawBehind { drawRoundRect(leather.strap.copy(if (leather.dark) .75f else .4f), cornerRadius = CornerRadius(22.dp.toPx()),
                                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),5.dp.toPx())))) }
                                    .testTag("bot.team.add").clickable(role = Role.Button, onClick = add),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(46.dp).teamControl(CircleShape, leather.dark)
                                        .padding(13.dp), tint = accent)
                                    Text(appText("调入成员"), fontSize = 15.sp, color = accent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
        team.rooms.forEach { room ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { chat(room.id) }, verticalAlignment = Alignment.CenterVertically) {
                BotAvatar(room, 42.dp, roster = state.chats)
                Text(room.name, Modifier.padding(start = 12.dp), color = colors.text)
            }
        }

    }
}

@Composable private fun badgeHeight() = 230.dp + 50.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)

@Composable private fun BadgeClip(leather: BotTeamPalette) {
    val band = RoundedCornerShape(6.dp)
    val accent = leather.badgeAccent
    Box(Modifier.padding(top = 26.dp).size(45.dp, 8.dp)
        .dropShadow(CircleShape, Shadow(1.dp, Color.White.copy(.8f), offset = DpOffset(0.dp, 1.dp)))
        .background(accent.copy(.45f), CircleShape)
        .innerShadow(CircleShape, Shadow(2.dp, Color(0x5C14032B), offset = DpOffset(0.dp, 2.dp))))
    Box(Modifier.size(31.dp)
        .dropShadow(band, Shadow(3.dp, accent.copy(.27f), offset = DpOffset(0.dp, 1.dp)))
        .background(Brush.verticalGradient(listOf(leather.strap, botPaletteColor(leather.strapHighlightRgb), leather.strap)), band)
        .innerShadow(band, Shadow(1.dp, Color.White.copy(.35f), offset = DpOffset(0.dp, 1.dp)))
        .drawBehind {
            repeat(10) {
                val x = (2.5f + 2.9f * it).dp.toPx()
                drawLine(accent.copy(.12f), androidx.compose.ui.geometry.Offset(x, 2.dp.toPx()),
                    androidx.compose.ui.geometry.Offset(x, 28.dp.toPx()), 1.dp.toPx(), StrokeCap.Round)
            }
        }.padding(top = 9.dp), contentAlignment = Alignment.TopCenter) {
        MetalRivet(compact = false)
    }
}

private fun Modifier.badgeSleeve(dark: Boolean): Modifier {
    val sleeve = RoundedCornerShape(21.dp)
    val stops = if (dark) listOf(Color(0xFF373441), Color(0xFF292733), Color(0xFF302D3C))
        else listOf(Color.White, Color(0xFFF4F3FB), Color(0xFFFAF9FF))
    return dropShadow(sleeve, Shadow(12.dp, if (dark) Color.Black.copy(.3f) else Color(0x1F392351), offset = DpOffset(0.dp, 5.dp)))
        .dropShadow(sleeve, Shadow(2.dp, Color(0x1225193B), offset = DpOffset(0.dp, 1.dp)))
        .background(Brush.verticalGradient(stops), sleeve)
        .innerShadow(sleeve, Shadow(3.dp, if (dark) Color.Black.copy(.27f) else Color(0x45B8B1CC), offset = DpOffset(0.dp, (-2).dp)))
        .border(1.dp, Color.White.copy(if (dark) .13f else .75f), sleeve)
}

@Composable private fun TeamBadge(bot: BotChat, index: Int, canMove: Boolean, modifier: Modifier, profile: (String) -> Unit,
    chat: (String) -> Unit, edit: (TeamRequest) -> Unit) {
    val colors = botColors()
    val leather = teamPalette(index)
    val photo = RoundedCornerShape(16.dp, 16.dp, 6.dp, 6.dp)
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = badgeHeight()).badgeSleeve(leather.dark),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Column(Modifier.fillMaxWidth().testTag("bot.team.badge." + bot.id)
                .combinedClickable(role = Role.Button, onClick = { profile(bot.id) },
                    onLongClick = if (canMove) ({ edit(TeamRequest(move = bot.id)) }) else null,
                    onLongClickLabel = if (canMove) appText("调动成员") else null).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(107.dp)
                    .background(Brush.verticalGradient(listOf(botPaletteColor(leather.photoTopRgb), botPaletteColor(leather.photoBottomRgb))), photo)
                    .border(1.dp, Color.White.copy(if (leather.dark) .14f else .6f), photo).padding(top = 12.dp),
                    contentAlignment = Alignment.Center) { BotAvatar(bot, 69.dp) }
                Column(Modifier.heightIn(min = 50.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Text(bot.name, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = colors.text,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (bot.role.isNotBlank()) {
                        Text(bot.role, fontSize = 13.sp, lineHeight = 18.sp, color = colors.text.copy(.64f),
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Canvas(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp)) {
                drawLine(leather.badgeAccent.copy(.25f), center.copy(x = 0f), center.copy(x = size.width), .75.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            }
            Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, top = 4.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (canMove) {
                    Box(Modifier.weight(1f).heightIn(min = 44.dp).testTag("bot.team.move." + bot.id)
                        .clickable(role = Role.Button) { edit(TeamRequest(move = bot.id)) }, contentAlignment = Alignment.Center) {
                        Text(appText("调动"), fontSize = 14.sp, color = colors.text.copy(.74f), fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.size(1.dp, 17.dp).background(colors.line))
                }
                Row(Modifier.weight(1f).heightIn(min = 44.dp).testTag("bot.team.chat." + bot.id)
                    .clickable(role = Role.Button) { chat(bot.id) }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                    Icon(painterResource(R.drawable.ic_bot_conversation), null, Modifier.size(16.dp, 12.75.dp), tint = leather.badgeAccent)
                    Text(appText("聊天"), fontSize = 14.sp, color = botPaletteColor(leather.badgeChatRgb), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        BadgeClip(leather)
    }
}

@Composable private fun TeamButton(text: String, tag: String, enabled: Boolean, action: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape).background(botColors().purple.copy(if (enabled) 1f else .4f))
        .testTag(tag).clickable(enabled, role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        Text(text, Modifier.padding(10.dp), fontSize = 17.sp, color = if (isSystemInDarkTheme()) botColors().background else Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable internal fun TeamEditor(holder: AndroidSharedStateHolder, request: TeamRequest, close: () -> Unit, complete: (String, Boolean) -> Unit) {
    val state = holder.botSnapshot
    val colors = botColors()
    val old = state.teams.find { it.section.id == request.rename }
    val moving = state.chats.find { it.id == request.move }
    var name by rememberSaveable { mutableStateOf(old?.section?.name.orEmpty()) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val editing = creating || request.move == null
    val enabled = state.canEditSections && !state.sectionSaving
    val title = when {
        !editing -> appText("调动成员")
        old != null -> appText("重命名团队")
        else -> appText("新建团队")
    }
    LaunchedEffect(state.sectionSaving, state.savedSectionId) {
        if (submitted && !state.sectionSaving) {
            submitted = false
            state.savedSectionId?.let { complete(it, editing && request.rename == null) }
        }
    }
    val cancel: () -> Unit = { if (!state.sectionSaving) { if (creating) creating = false else close() } }
    fun transfer(chat: BotChat, target: String?) {
        submitted = true
        holder.moveToSection(chat.id, target)
    }
    val window = LocalWindowInfo.current.containerSize
    val compact = with(LocalDensity.current) { window.height.toDp() < 500.dp }
    val canSave = enabled && state.validSectionName(name, request.rename)
    val save = {
        if (canSave) {
            submitted = true
            holder.saveSectionName(name, request.rename, request.move)
        }
    }
    val field: @Composable () -> Unit = {
        BasicTextField(name, { name = it }, Modifier.fillMaxWidth().background(colors.row, RoundedCornerShape(17.dp))
            .padding(horizontal = 16.dp, vertical = if (compact) 10.dp else 16.dp).testTag("bot.team.name"),
            textStyle = TextStyle(fontSize = 18.sp, color = colors.text), enabled = enabled, singleLine = true,
            decorationBox = { inner ->
                Box {
                    if (name.isEmpty()) Text(appText("团队名称"), color = colors.secondary, fontSize = 17.sp)
                    inner()
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
    }
    val cancelButton: @Composable () -> Unit = {
        DshGlassButton(appText(if (creating) "返回" else "关闭"), cancel,
            Modifier.size(44.dp).testTag("bot.team.cancel"), enabled = !state.sectionSaving) {
            Icon(painterResource(if (creating) R.drawable.ic_back_chevron else R.drawable.ic_close), null, Modifier.size(19.dp))
        }
    }
    val cancelOnLeft = creating || (editing && compact)
    BotPanel(title, cancel, roleStyle = true, centerTitle = true, compactRole = true,
        preferredHeightFraction = .70f, headerField = if (compact && editing) field else null,
        navigation = if (cancelOnLeft) cancelButton else null, action = {
            if (!cancelOnLeft) cancelButton()
            else if (editing && compact) {
                Text(appText("保存"), Modifier.testTag("bot.team.save").clickable(canSave, role = Role.Button, onClick = save)
                    .padding(10.dp), fontSize = 16.sp, color = colors.purple.copy(if (canSave) 1f else .4f))
            }
        }) {
        // 手机竖屏的 ModalBottomSheet 已扣除键盘，独立 Dialog 才需要自行避让。
        val dialog = with(LocalDensity.current) { compact || minOf(window.height, window.width).toDp() >= 600.dp }
        val body = Modifier.weight(1f).fillMaxWidth().then(if (dialog) Modifier.imePadding() else Modifier)
        if (editing) {
            val formScroll = rememberScrollState()
            val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            LaunchedEffect(keyboardVisible, formScroll.maxValue) {
                if (keyboardVisible) formScroll.scrollTo(formScroll.maxValue)
            }
            Column(body.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(formScroll).padding(vertical = 4.dp)) {
                    TeamPocket(name.ifEmpty { appText("新建团队") }, old?.members ?: listOfNotNull(moving?.takeUnless { it.room }),
                        old?.colorIndex ?: (state.teams.size % 3))
                    if (!compact) {
                        Text(appText("团队名称"), Modifier.padding(top = 32.dp, bottom = 12.dp), fontSize = 14.sp, color = colors.secondary)
                        field()
                    }
                    val invalid = enabled && name.isNotEmpty() && name != old?.section?.name && !canSave
                    val hint = when {
                        invalid -> appText("团队名最多 32 个字符，不能与已有团队重名。")
                        moving != null -> appText("创建后，%1\$s 将调入这个团队。", moving.name)
                        old != null -> appText("成员和聊天记录会保留。")
                        else -> appText("建好后就可以调入成员。")
                    }
                    Text(hint, Modifier.padding(top = 14.dp).testTag("bot.team.hint"), fontSize = 14.sp, color = if (invalid) Color.Red else colors.secondary)
                }
                if (!compact) TeamButton(if (old != null) appText("保存") else if (moving != null) appText("创建并调入") else appText("创建团队"),
                    "bot.team.save", canSave, save)
            }
        } else LazyColumn(body.testTag("bot.team.destinations"), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.sectionSaving) item { CircularProgressIndicator(Modifier.size(20.dp), color = colors.purple) }
            if (moving != null) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BotAvatar(moving, 56.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(moving.name, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                            Text(listOfNotNull(moving.role.takeIf(String::isNotBlank),
                                state.sections.firstOrNull { it.id == moving.sectionId }?.name).joinToString(" · "),
                                color = colors.secondary, fontSize = 14.sp)
                        }
                    }
                }
                if (state.teams.isNotEmpty()) item {
                    Text(appText("选择要加入的团队"), color = colors.secondary, fontSize = 14.sp)
                    Column(Modifier.fillMaxWidth().padding(top = 10.dp).background(colors.row, RoundedCornerShape(22.dp))) {
                        state.teams.forEachIndexed { index, team ->
                            val current = moving.sectionId == team.section.id
                            if (index != 0) HorizontalDivider(Modifier.padding(start = 74.dp), thickness = .5.dp, color = colors.line)
                            Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).testTag("bot.team.to." + team.section.id)
                                .clickable(enabled, role = Role.Button) { if (current) close() else transfer(moving, team.section.id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(46.dp, 40.dp), contentAlignment = Alignment.Center) {
                                    TeamPocket("", team.members, team.colorIndex, true, Modifier.requiredSize(60.dp, 52.dp).scale(.76f))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(team.section.name, fontSize = 16.sp, color = colors.text, fontWeight = FontWeight.SemiBold)
                                    Text(if (current) appText("当前团队") else appText("%1\$s 位成员", team.members.size),
                                        fontSize = 13.sp, color = colors.secondary)
                                }
                                Icon(painterResource(if (current) R.drawable.ic_menu_check else R.drawable.ic_chevron_right),
                                    null, Modifier.size(17.dp), tint = if (current) colors.purple else colors.secondary)
                            }
                        }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().background(colors.row, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 55.dp).testTag("bot.team.create-move")
                            .clickable(enabled, role = Role.Button) { creating = true }, verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp), tint = colors.purple)
                            Text(appText("新建团队并调入"), fontSize = 17.sp, color = colors.purple)
                        }
                        if (state.sections.any { it.id == moving.sectionId }) {
                            HorizontalDivider(thickness = .5.dp, color = colors.line)
                            Box(Modifier.fillMaxWidth().heightIn(min = 55.dp).clickable(enabled, role = Role.Button) {
                                transfer(moving, null)
                            }, contentAlignment = Alignment.CenterStart) {
                                Text(appText("移出当前团队"), fontSize = 17.sp, color = colors.text)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TeamMemberPicker(holder: AndroidSharedStateHolder, id: String, back: () -> Unit) {
    val state = holder.botSnapshot
    val colors = botColors()
    val target = state.sections.firstOrNull { it.id == id }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.sectionSaving, state.savedSectionId, target) {
        if (target == null || (submitted && !state.sectionSaving && state.savedSectionId == id)) back()
    }
    if (target == null) return
    TeamPage(appText("调入成员"), back, {}) {
        SessionSearch(query, { query = it }, placeholder = appText("搜索姓名或职责"), appearanceDark = false, foreground = colors.text,
            clearable = true, modifier = Modifier.testTag("bot.team.search"), fieldTint = colors.purple.copy(alpha = .12f))
        val candidates = state.teamCandidates(id, query)
        if (candidates.isEmpty()) Text(appText("没有可调入的成员"), color = colors.secondary)
        Column(Modifier.fillMaxWidth().background(colors.row.copy(.86f), RoundedCornerShape(24.dp))) {
            candidates.forEachIndexed { index, bot ->
                if (index != 0) HorizontalDivider(Modifier.padding(start = 76.dp), thickness = .5.dp, color = colors.line)
                Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).testTag("bot.team.add." + bot.id)
                    .clickable(enabled = state.canEditSections && !state.sectionSaving, role = Role.Button) {
                        submitted = true
                        holder.moveToSection(bot.id, id)
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotAvatar(bot, 47.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(bot.name, fontSize = 17.sp, color = colors.text, fontWeight = FontWeight.SemiBold)
                        if (bot.role.isNotEmpty()) Text(bot.role, color = colors.secondary, fontSize = 13.sp)
                    }
                    state.teamForChat(bot.id)?.let {
                        Text(it.name, Modifier.widthIn(max = 115.dp), color = colors.secondary, fontSize = 14.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp), tint = colors.secondary)
                }
            }
        }
        if (state.sectionSaving) CircularProgressIndicator(Modifier.size(20.dp), color = colors.purple)
        Text(appText("选择一位成员加入%1\$s", target.name), color = colors.secondary, fontSize = 14.sp)
    }
}
