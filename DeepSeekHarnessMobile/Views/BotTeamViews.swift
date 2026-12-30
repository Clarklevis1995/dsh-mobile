import SwiftUI
import DeepSeekHarnessShared

private extension BotTeamPalette {
    var light: Color { botPaletteColor(lightRgb) }
    var base: Color { botPaletteColor(baseRgb) }
    var deep: Color { botPaletteColor(deepRgb) }
    var ink: Color { botPaletteColor(inkRgb) }
    var card: Color { botPaletteColor(cardRgb) }
    var accent: Color { botPaletteColor(accentRgb) }
    var stitch: Color { dark ? accent : base }
    var badgeAccent: Color { botPaletteColor(badgeAccentRgb) }
    var strap: Color { botPaletteColor(strapRgb) }
    var photo: LinearGradient {
        LinearGradient(colors: [botPaletteColor(photoTopRgb), botPaletteColor(photoBottomRgb)],
                       startPoint: .top, endPoint: .bottom)
    }
}

private struct MetalRivet: View {
    let compact: Bool

    var body: some View {
        let size: CGFloat = compact ? 7 : 11
        Circle().fill(LinearGradient(colors: [0xF8FCFF, 0x89859C, 0xD5D3E5, 0xFAFAFF].map(botPaletteColor),
                                     startPoint: .top, endPoint: .bottom))
            .frame(width: size, height: size)
            .overlay { Circle().strokeBorder(.white.opacity(0.55), lineWidth: 0.6) }
            .overlay(alignment: .top) { Capsule().fill(.white.opacity(0.81)).frame(width: compact ? 3 : 7, height: compact ? 1.75 : 2.75).padding(.top, 1) }
            .shadow(color: botPaletteColor(0x23194B).opacity(0.33), radius: 1, y: 1)
    }
}

private struct PocketFlap: View {
    let leather: BotTeamPalette
    let mini: Bool

    var body: some View {
        let top: CGFloat = mini ? 7 : 12
        let bottom: CGFloat = mini ? 7 : 22
        let shape = UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: bottom,
                                           bottomTrailingRadius: bottom, topTrailingRadius: top, style: .circular)
        let seam = UnevenRoundedRectangle(topLeadingRadius: mini ? 5 : 8, bottomLeadingRadius: mini ? 5 : 17,
                                          bottomTrailingRadius: mini ? 5 : 17, topTrailingRadius: mini ? 5 : 8, style: .circular)
        let light = botPaletteColor(leather.faceTopRgb)
        let tint = botPaletteColor(leather.faceBottomRgb)
        let shade = leather.dark ? leather.deep : leather.badgeAccent
        shape.fill(LinearGradient(colors: leather.dark || mini ? [light, tint] : [light, tint, tint],
                                  startPoint: .top, endPoint: .bottom)
            .shadow(.inner(color: .white.opacity(leather.dark ? 0.15 : 0.70), radius: 1, y: 2))
            .shadow(.inner(color: leather.strap.opacity(0.24), radius: 2, y: -3)))
            .overlay { shape.strokeBorder(.white.opacity(leather.dark ? 0.15 : 0.55), lineWidth: 0.9) }
            .shadow(color: shade.opacity(0.2), radius: 4, y: -3)
            .overlay {
                seam.stroke(leather.badgeAccent.opacity(0.26), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                    .shadow(color: .white.opacity(leather.dark ? 0.1 : 0.56), radius: 0.5, y: 1)
                    .padding(mini ? 3 : 6)
            }
            .overlay(alignment: .top) {
                if !mini {
                    HStack { MetalRivet(compact: true); Spacer(); MetalRivet(compact: true) }.padding(14)
                }
            }
            .accessibilityHidden(true)
    }
}

struct TeamPocket: View {
    let name: String
    let members: [BotChat]
    let colorIndex: Int32
    var mini = false
    var firstBadge = false
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let leather = BotTeamPalette(index: colorIndex, dark: scheme == .dark)
        let liningTop: CGFloat = firstBadge ? 141 : 31
        VStack(spacing: 0) {
            ZStack(alignment: .bottom) {
                if firstBadge {
                    VStack(spacing: 42) {
                        Capsule().fill(Color.gray.opacity(0.42)).frame(width: 48, height: 9)
                        Image(systemName: "plus").font(.system(size: 22))
                            .frame(width: 60, height: 60).background(leather.card, in: Circle()).foregroundStyle(leather.ink)
                            .shadow(color: .black.opacity(0.08), radius: 6, y: 3)
                    }.padding(.top, 14).frame(width: 156, height: 226, alignment: .top)
                        .background(leather.card.opacity(leather.dark ? 0.94 : 0.60), in: RoundedRectangle(cornerRadius: 19))
                        .overlay(RoundedRectangle(cornerRadius: 19).strokeBorder(leather.stitch, style: StrokeStyle(lineWidth: 1.5, dash: [6,5])))
                        .padding(.bottom, -29)
                } else if members.isEmpty {
                    if mini {
                        Image(systemName: "person.crop.rectangle.badge.plus").font(.system(size: 17)).foregroundStyle(leather.ink)
                    } else {
                        Text("还没有成员").appFont(.system(size: 15)).foregroundStyle(leather.ink)
                            .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                            .padding(.horizontal, 20).padding(.vertical, 8)
                            .padding(.top, liningTop)
                    }
                } else {
                    HStack(spacing: mini ? 2 : 10) {
                        ForEach(Array(members.prefix(mini ? 2 : 3).enumerated()), id: \.element.id) { i, member in
                            VStack(spacing: mini ? 2 : 5) {
                                Capsule().fill((leather.dark ? leather.stitch : botPaletteColor(leather.photoBottomRgb))
                                    .shadow(.inner(color: botPaletteColor(0x362F5C).opacity(0.31), radius: 1, y: 1.5)))
                                    .frame(width: mini ? 9 : 29, height: mini ? 2 : 6)
                                    .shadow(color: .white.opacity(leather.dark ? 0.15 : 1), radius: 0.5, y: 1)
                                BotAvatar(chat: member, size: mini ? 19 : 48)
                                if !mini {
                                    Text(member.name).appFont(.system(size: 13, weight: .semibold)).lineLimit(1)
                                        .foregroundStyle(botPaletteColor(leather.cardInkRgb))
                                }
                            }.padding(.top, mini ? 3 : 9).padding(.bottom, mini ? 10 : 35)
                                .frame(maxWidth: mini ? 22 : 91)
                                .background {
                                    let shape = RoundedRectangle(cornerRadius: mini ? 4 : 14, style: .circular)
                                    let colors = leather.dark ? [leather.card, leather.card] :
                                        [0xFFFFFF, 0xFAF9FF, 0xE6E5F1].map(botPaletteColor)
                                    shape.fill(LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom))
                                        .overlay { shape.strokeBorder(.white.opacity(leather.dark ? 0.16 : 0.75), lineWidth: 0.75) }
                                        .shadow(color: botPaletteColor(0x2A224A).opacity(0.11), radius: 1, y: 1)
                                        .shadow(color: botPaletteColor(0x211536).opacity(0.18), radius: 5, y: 5)
                                }
                                .rotationEffect(.degrees(i == 0 ? -3 : i == 1 ? 0 : 3))
                        }
                    }.padding(.horizontal, mini ? 4 : 16).padding(.bottom, mini ? -8 : -30)
                }
            }.frame(minHeight: mini ? 29 : firstBadge ? 213 : 103)
            HStack {
                if mini { Capsule().fill(.white.opacity(0.9)).frame(width: 19, height: 4) }
                else {
                    Text(name).appFont(.system(size: 21, weight: .bold)).lineLimit(2).layoutPriority(1)
                        .shadow(color: .white.opacity(leather.dark ? 0.16 : 0.44), radius: 0.5, y: 1)
                    Spacer(minLength: 2)
                    Text(String(format: String(localized: "%lld 位成员"), members.count))
                        .appFont(.system(size: 14, weight: .medium)).fixedSize(horizontal: true, vertical: false)
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(leather.badgeAccent).frame(width: 16)
                }
            }.foregroundStyle(leather.ink)
                .padding(.horizontal, mini ? 0 : 26).padding(.vertical, mini ? 0 : 20)
                .frame(maxWidth: .infinity, minHeight: mini ? 22 : 76)
                .background { PocketFlap(leather: leather, mini: mini) }
        }.frame(width: mini ? 60 : nil, height: mini ? 52 : nil)
            .background {
                let lining = leather.dark ? leather.base : botPaletteColor(leather.strapHighlightRgb)
                let shade = leather.dark ? leather.deep : leather.badgeAccent
                RoundedRectangle(cornerRadius: mini ? 10 : 24, style: .circular)
                    .fill(LinearGradient(colors: [leather.dark ? leather.light : botPaletteColor(leather.photoBottomRgb),
                                                  lining, leather.dark ? leather.deep : leather.strap],
                                         startPoint: .top, endPoint: .bottom)
                        .shadow(.inner(color: .white.opacity(leather.dark ? 0.2 : 0.74), radius: 1, y: 2)))
                    .shadow(color: shade.opacity(0.14), radius: 1.5, y: 1)
                    .shadow(color: shade.opacity(0.18), radius: 5.5, y: 7)
                    .padding(.top, mini ? 7 : firstBadge ? 132 : 22)
                    .padding(.bottom, mini ? 6 : 1)
                if !mini {
                    RoundedRectangle(cornerRadius: 19, style: .circular)
                        .fill(LinearGradient(colors: [lining, shade], startPoint: .top, endPoint: .bottom))
                        .padding(.horizontal, 7).padding(.top, liningTop).padding(.bottom, 13)
                }
            }
            .contentShape(Rectangle())
    }
}

struct TeamAction: Identifiable {
    let id = UUID()
    var rename: BotSection?
    var move: BotChat?
}

struct TeamEditor: View {
    @ObservedObject var model: BotModeModel
    let action: TeamAction
    var completed: (String, Bool) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @State private var creating = false
    @State private var name = ""
    @FocusState private var nameFocused: Bool
    @State private var removing = false
    @State private var submitted = false
    private var state: SharedBotSnapshot { model.snapshot }
    private var editing: Bool { creating || action.move == nil }
    private var title: LocalizedStringKey {
        if !editing { return LocalizedStringKey("调动成员") }
        return action.rename == nil ? LocalizedStringKey("新建团队") : LocalizedStringKey("重命名团队")
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollViewReader { scroll in
                    ScrollView {
                        VStack(alignment: .leading, spacing: 18) {
                            if !editing, let chat = action.move { destinations(chat) }
                            else { editor }
                            if state.sectionFailed { Text("保存失败").foregroundStyle(.red) }
                            if state.sectionSaving { ProgressView().frame(maxWidth: .infinity) }
                        }.padding(22).frame(maxWidth: 560)
                            .disabled(!state.canEditSections || state.sectionSaving)
                            .id("teamForm")
                            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { _ in
                                if nameFocused { scroll.scrollTo("teamForm", anchor: .bottom) }
                            }
                    }
                    .scrollDismissesKeyboard(.interactively)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { _ in
                        if nameFocused { scroll.scrollTo("teamForm", anchor: .bottom) }
                    }
                }
                // 按钮独占键盘上方的空间，滚动内容不会穿过半透明的禁用按钮。
                if editing {
                    saveButton.disabled(!state.canEditSections || state.sectionSaving)
                        .padding(.horizontal, 22).padding(.top, 8).padding(.bottom, 14).frame(maxWidth: 560)
                }
            }
                .background(Color("BotLavenderSoft").opacity(0.5).ignoresSafeArea())
                .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: creating ? .cancellationAction : .confirmationAction) {
                        Button { if creating { creating = false } else { dismiss() } } label: {
                            Image(systemName: creating ? "chevron.left" : "xmark")
                        }.disabled(state.sectionSaving).accessibilityIdentifier("bot.team.cancel")
                    }
                }
        }
        .interactiveDismissDisabled(state.sectionSaving)
        .presentationDragIndicator(.visible)
        .presentationDetents([.fraction(0.70), .large])
        .onAppear { name = action.rename?.name ?? "" }
        .onDisappear { if state.sectionFailed { model.clearSectionError() } }
        .onChangeCompat(of: state.sectionSaving) { _, saving in
            guard submitted, !saving, let id = state.savedSectionId else { return }
            submitted = false
            if let bot = action.move, !creating, let team = state.sections.first(where: { $0.id == id }) {
                model.teamNotice = removing
                    ? String(format: String(localized: "%@已移出团队，保留在全部 Bot"), bot.name)
                    : String(format: String(localized: "%@已加入%@"), bot.name, team.name)
            }
            dismiss()
            completed(id, editing && action.rename == nil)
        }
    }

    @ViewBuilder private var editor: some View {
        let old = state.teams.first { $0.section.id == action.rename?.id }
        TeamPocket(name: name.isEmpty ? String(localized: "新建团队") : name,
                   members: old?.members ?? action.move.map { $0.room ? [] : [$0] } ?? [],
                   colorIndex: old?.colorIndex ?? Int32(state.teams.count % 3))
        VStack(alignment: .leading, spacing: 12) {
            Text("团队名称").appFont(.system(size: 14)).foregroundStyle(.secondary)
            TextField("团队名称", text: $name).appFont(.system(size: 17))
                .focused($nameFocused).submitLabel(.done).onSubmit { nameFocused = false }
                .padding(.horizontal, 18).frame(minHeight: 58).background(.background, in: RoundedRectangle(cornerRadius: 17))
                .accessibilityIdentifier("bot.team.name")
            Group {
                if !name.isEmpty && name != action.rename?.name && !state.validSectionName(value: name, sectionId: action.rename?.id) {
                    Text("团队名最多 32 个字符，不能与已有团队重名。").foregroundStyle(.red)
                } else if let bot = action.move {
                    Text(String(format: String(localized: "创建后，%@ 将调入这个团队。"), bot.name))
                } else if action.rename != nil {
                    Text("成员和聊天记录会保留。")
                } else { Text("建好后就可以调入成员。") }
            }.appFont(.system(size: 14)).foregroundStyle(.secondary)
                .accessibilityIdentifier("bot.team.hint")
        }.padding(.top, 14)
    }

    private var saveButton: some View {
        Button {
            submitted = true
            model.saveSection(name, id: action.rename?.id, chatID: action.move?.id)
        } label: {
            Text(action.rename != nil ? LocalizedStringKey("保存") : action.move == nil ? LocalizedStringKey("创建团队") : LocalizedStringKey("创建并调入"))
                .appFont(.system(size: 17, weight: .semibold))
                .frame(maxWidth: .infinity, minHeight: 52).foregroundStyle(scheme == .dark ? Color("BotLavender") : .white).background(Color("BotPurple"), in: Capsule())
        }.buttonStyle(.plain)
            .opacity(state.validSectionName(value: name, sectionId: action.rename?.id) ? 1 : 0.4)
            .disabled(!state.validSectionName(value: name, sectionId: action.rename?.id))
            .accessibilityIdentifier("bot.team.save")
    }

    private func transfer(_ chat: BotChat, _ target: String?) {
        submitted = true
        removing = target == nil
        model.moveChat(chat.id, to: target)
    }

    @ViewBuilder private func destinations(_ chat: BotChat) -> some View {
        let current = state.chats.first { $0.id == chat.id }?.sectionId
        HStack(spacing: 12) {
            BotAvatar(chat: chat, size: 56)
            VStack(alignment: .leading, spacing: 4) {
                Text(chat.name).appFont(.system(size: 19, weight: .semibold))
                Text([chat.role, state.sections.first { $0.id == current }?.name ?? ""].filter { !$0.isEmpty }.joined(separator: " · "))
                    .appFont(.system(size: 14)).foregroundStyle(.secondary)
            }
        }
        if !state.teams.isEmpty {
            Text("选择要加入的团队").appFont(.system(size: 14)).foregroundStyle(.secondary).padding(.bottom, -8)
            VStack(spacing: 0) {
                ForEach(state.teams, id: \.section.id) { team in
                    let selected = current == team.section.id
                    if team.section.id != state.sections.first?.id { Divider().padding(.leading, 74) }
                    Button { if selected { dismiss() } else { transfer(chat, team.section.id) } } label: {
                        HStack(spacing: 12) {
                            TeamPocket(name: "", members: team.members, colorIndex: team.colorIndex, mini: true)
                                .scaleEffect(0.76).frame(width: 46, height: 40)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(team.section.name).appFont(.system(size: 16, weight: .semibold)).multilineTextAlignment(.leading)
                                Text(selected ? String(localized: "当前团队") : String(format: String(localized: "%lld 位成员"), team.members.count))
                                    .appFont(.system(size: 13)).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: selected ? "checkmark" : "chevron.right")
                                .foregroundStyle(selected ? Color("BotPurple") : .secondary)
                        }.padding(.horizontal, 16).padding(.vertical, 8).frame(minHeight: 66).contentShape(Rectangle())
                    }.buttonStyle(.plain).accessibilityIdentifier("bot.team.to." + team.section.id)
                }
            }.background(.background, in: RoundedRectangle(cornerRadius: 22))
        }
        VStack(spacing: 0) {
            Button { creating = true } label: {
                Label("新建团队并调入", systemImage: "plus")
                    .frame(maxWidth: .infinity, minHeight: 55, alignment: .leading).contentShape(Rectangle())
            }.foregroundStyle(Color("BotPurple")).accessibilityIdentifier("bot.team.create-move")
            if state.sections.contains(where: { $0.id == current }) {
                Divider()
                Button { transfer(chat, nil) } label: {
                    Text("移出当前团队").frame(maxWidth: .infinity, minHeight: 55, alignment: .leading).contentShape(Rectangle())
                }
            }
        }.buttonStyle(.plain).padding(.horizontal, 18).background(.background, in: RoundedRectangle(cornerRadius: 22))
    }
}

extension View {
    @ViewBuilder
    func teamMenuButton(circle: Bool, dark: Bool) -> some View {
        if #available(iOS 26.0, *) {
            liquidGlassButton(circle ? .circle : .capsule, onDarkBackground: dark)
        } else {
            padding(.horizontal, circle ? 7 : 12).frame(minHeight: 44)
                .background(.ultraThinMaterial, in: Capsule())
                .overlay(Capsule().stroke(.white.opacity(0.25), lineWidth: 0.8))
                .contentShape(Capsule())
                .buttonStyle(.plain)
        }
    }

    func teamFeedback(_ model: BotModeModel) -> some View {
        overlay(alignment: .bottom) {
            if let notice = model.teamNotice {
                Text(notice).appFont(.system(size: 15, weight: .medium)).foregroundStyle(.white)
                    .padding(.horizontal, 24).padding(.vertical, 14)
                    .background(Color.black.opacity(0.78), in: Capsule())
                    .padding(22).allowsHitTesting(false)
                    .task(id: notice) {
                        try? await Task.sleep(for: .seconds(3))
                        if !Task.isCancelled && model.teamNotice == notice { model.teamNotice = nil }
                    }
            }
        }
    }
}

private struct TeamMemberPicker: View {
    @ObservedObject var model: BotModeModel
    let id: String
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var submitted = false
    private var state: SharedBotSnapshot { model.snapshot }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 7) {
                    Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                    TextField("搜索姓名或职责", text: $query).appFont(.system(size: 15))
                        .accessibilityIdentifier("bot.team.search")
                }.padding(.horizontal, 16).frame(minHeight: 44).background(Color("BotPurple").opacity(0.12), in: Capsule())
                let list = state.teamCandidates(sectionId: id, query: query)
                if list.isEmpty { Text("没有可调入的成员").foregroundStyle(.secondary) }
                LazyVStack(spacing: 0) {
                    ForEach(list, id: \.id) { chat in
                        if chat.id != list.first?.id { Divider().padding(.leading, 76) }
                        Button {
                            submitted = true
                            model.moveChat(chat.id, to: id)
                        } label: {
                            HStack(spacing: 13) {
                                BotAvatar(chat: chat, size: 47)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(chat.name).appFont(.system(size: 17, weight: .semibold))
                                    if !chat.role.isEmpty { Text(chat.role).appFont(.system(size: 13)).foregroundStyle(.secondary) }
                                }.multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                                if let team = state.teamForChat(chatId: chat.id) {
                                    Text(team.name).appFont(.system(size: 14)).foregroundStyle(.secondary).lineLimit(2)
                                }
                                Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
                            }.padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 80).contentShape(Rectangle())
                        }.buttonStyle(.plain).accessibilityIdentifier("bot.team.add." + chat.id)
                    }
                }.disabled(!state.canEditSections || state.sectionSaving)
                    .background(Color("BotCard").opacity(0.86), in: RoundedRectangle(cornerRadius: 24))
                if state.sectionSaving { ProgressView().frame(maxWidth: .infinity) }
                if state.sectionFailed { Text("保存失败").foregroundStyle(.red) }
                if let team = state.sections.first(where: { $0.id == id }) {
                    Text(String(format: String(localized: "选择一位成员加入%@"), team.name))
                        .appFont(.system(size: 14)).foregroundStyle(.secondary).padding(.top, 14)
                }
            }.padding(.horizontal, 22).padding(.vertical, 12).frame(maxWidth: 560)
        }.frame(maxWidth: .infinity).scrollDismissesKeyboard(.interactively).teamPage(LocalizedStringKey("调入成员"))
            .onChangeCompat(of: state.sectionSaving) { _, saving in
                if submitted && !saving && state.savedSectionId == id { dismiss() }
            }
            .onDisappear { if state.sectionFailed { model.clearSectionError() } }
    }
}

struct BotTeamHub: View {
    @ObservedObject var model: BotModeModel
    @Binding var active: String?
    let filePreviewStore: AppStore?
    @State private var editor: TeamAction?
    @State private var confirming: BotSection?
    @State private var roster = false
    private var state: SharedBotSnapshot { model.snapshot }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 22) {
                Button { roster = true } label: {
                    HStack(spacing: 10) {
                        if let chief = state.roster.first(where: { $0.id == state.mainBotId }) {
                            BotAvatar(chat: chief, size: 40, main: true)
                            VStack(alignment: .leading) {
                                Text(chief.name).font(.headline).lineLimit(2)
                                Text("个人助理").font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        Spacer()
                        Text(String(format: String(localized: "全部 %lld 位 Bot"), state.roster.count))
                            .appFont(.system(size: 15, weight: .medium)).foregroundStyle(Color("BotPurple"))
                        Image(systemName: "chevron.right").font(.caption)
                    }.frame(minHeight: 56).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityIdentifier("bot.teams.all")
                if state.sectionUpdateRequired {
                    Text("请更新并重启主机端网关，然后重新连接。").foregroundStyle(.secondary)
                }
                if state.teams.isEmpty {
                    if state.canEditSections {
                        Button { editor = TeamAction() } label: {
                            TeamPocket(name: String(localized: "新建团队"), members: [], colorIndex: 0)
                        }.buttonStyle(.plain)
                    } else { Text("暂无团队").foregroundStyle(.secondary) }
                }
                ForEach(state.teams, id: \.section.id) { team in
                    Button { active = team.section.id } label: {
                        TeamPocket(name: team.section.name, members: team.members, colorIndex: team.colorIndex)
                    }.buttonStyle(.plain).accessibilityIdentifier("bot.section." + team.section.id)
                        .contextMenu {
                            if state.canEditSections {
                                Button { editor = TeamAction(rename: team.section) } label: {
                                    Label("重命名团队", systemImage: "pencil")
                                }.disabled(state.sectionSaving)
                            }
                            if state.canDeleteSections {
                                Button(role: .destructive) { confirming = team.section } label: {
                                    Label("解散团队", systemImage: "person.2.slash")
                                }.disabled(state.sectionSaving)
                            }
                        }
                }
            }.padding(.horizontal, 22).padding(.top, 4).padding(.bottom, 28).frame(maxWidth: 560)
        }.frame(maxWidth: .infinity).teamPage(LocalizedStringKey("我的团队"))
        .teamFeedback(model)
        .alert(String(format: String(localized: "解散“%@”？"), confirming?.name ?? ""),
               isPresented: Binding(get: { confirming != nil }, set: { if !$0 { confirming = nil } }),
               presenting: confirming) { section in
            Button("取消", role: .cancel) {}
            Button("解散", role: .destructive) { model.deleteSection(section.id) }
                .disabled(!state.canDeleteSections || state.sectionSaving ||
                          !state.sections.contains { $0.id == section.id && $0.name == section.name })
        } message: { _ in
            Text("成员会保留在「全部 Bot」中，群聊和聊天记录不会删除。")
        }
        .onChangeCompat(of: state.deletedSectionId) { _, id in
            if id != nil { model.teamNotice = String(localized: "团队已解散，成员已保留") }
        }
        .onChangeCompat(of: state.sectionFailed) { _, failed in
            if failed && editor == nil && active == nil {
                model.teamNotice = String(localized: "未能确认解散结果，请同步后核对")
                model.clearSectionError()
            }
        }
        .toolbar {
            if state.canEditSections {
                ToolbarItem(placement: .primaryAction) {
                    Button { editor = TeamAction() } label: { Label("新建团队", systemImage: "plus") }
                        .disabled(state.sectionSaving).accessibilityIdentifier("bot.team.new")
                }
            }
        }
        .sheet(item: $editor) { action in
            TeamEditor(model: model, action: action) { id, created in if created { active = id } }
        }
        .navigationDestination(isPresented: $roster) { BotRosterView(model: model) }
        .navigationDestination(isPresented: Binding(get: { active != nil }, set: { if !$0 { active = nil } })) {
            if let id = active {
                TeamDetail(model: model, id: id, filePreviewStore: filePreviewStore) { active = $0 }
            }
        }
    }
}

private extension View {
    func teamPage(_ title: LocalizedStringKey) -> some View {
        background(LinearGradient(colors: [Color("BotPurple").opacity(0.14), .clear],
                                  startPoint: .top, endPoint: .center)
            .background(Color("BotLavender")).ignoresSafeArea())
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar(.visible, for: .navigationBar)
    }
}

private struct TeamMemberBackdrop: View {
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let dark = scheme == .dark
        GeometryReader { geometry in
            ZStack {
                if geometry.size.width > 600 || geometry.size.width > geometry.size.height {
                    DeepOceanBackground(lavender: true, animationPaused: true)
                } else {
                    Image("BotTeamBackdrop").resizable()
                }
                LinearGradient(colors: dark
                    ? [botPaletteColor(0x1E1830).opacity(0.85), botPaletteColor(0x191721).opacity(0.96), botPaletteColor(0x1C1926).opacity(0.95)]
                    : [botPaletteColor(0xF9F7FF).opacity(0.52), botPaletteColor(0xFAF9FE).opacity(0.92), botPaletteColor(0xF9F7FF).opacity(0.86)],
                    startPoint: .top, endPoint: .bottom)
            }
        }.ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true)
    }
}

private struct BadgeClip: View {
    let palette: BotTeamPalette

    var body: some View {
        let accent = palette.badgeAccent
        let band = RoundedRectangle(cornerRadius: 6, style: .circular)
        ZStack(alignment: .top) {
            Capsule().fill(accent.opacity(0.45).shadow(.inner(color: botPaletteColor(0x14032B).opacity(0.36), radius: 1, y: 2)))
                .frame(width: 45, height: 8).shadow(color: .white.opacity(0.8), radius: 0.5, y: 1).offset(y: 26)
            band.fill(LinearGradient(colors: [palette.strap, botPaletteColor(palette.strapHighlightRgb), palette.strap],
                                     startPoint: .top, endPoint: .bottom)
                .shadow(.inner(color: .white.opacity(0.35), radius: 0.5, y: 1)))
                .frame(width: 31, height: 31)
                .overlay {
                    HStack(spacing: 1.9) {
                        ForEach(0..<10, id: \.self) { _ in Capsule().fill(accent.opacity(0.12)).frame(width: 1, height: 26) }
                    }
                }.shadow(color: accent.opacity(0.27), radius: 1.5, y: 1)
            MetalRivet(compact: false).padding(.top, 9)
        }.allowsHitTesting(false).accessibilityHidden(true)
    }
}

private struct BadgeSleeve: View {
    let dark: Bool

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 21, style: .circular)
        let stops: [Int32] = dark ? [0x373441, 0x292733, 0x302D3C] : [0xFFFFFF, 0xF4F3FB, 0xFAF9FF]
        shape.fill(LinearGradient(colors: stops.map(botPaletteColor), startPoint: .top, endPoint: .bottom)
            .shadow(.inner(color: (dark ? Color.black : botPaletteColor(0xB8B1CC)).opacity(0.27), radius: 1.5, y: -2)))
            .overlay { shape.strokeBorder(.white.opacity(dark ? 0.13 : 0.75), lineWidth: 1) }
            .shadow(color: botPaletteColor(0x25193B).opacity(0.07), radius: 1, y: 1)
            .shadow(color: (dark ? Color.black : botPaletteColor(0x392351)).opacity(dark ? 0.3 : 0.12), radius: 6, y: 5)
    }
}

private extension View {
    func teamControl(dark: Bool, radius: CGFloat) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .circular)
        return background {
            shape.fill(dark ? Color("BotCard") : .white.opacity(0.76))
                .overlay { shape.strokeBorder(.white.opacity(dark ? 0.13 : 0.85), lineWidth: 1) }
                .shadow(color: botPaletteColor(0x593373).opacity(0.07), radius: 7, y: 4)
        }
    }
}

struct TeamDetail: View {
    @ObservedObject var model: BotModeModel
    let id: String
    let filePreviewStore: AppStore?
    let select: (String?) -> Void
    @State private var chatID: String?
    @Environment(\.colorScheme) private var scheme
    @State private var choosingGroup = false
    @State private var adding = false

    private func open(_ chat: String) {
        model.select(chat)
        chatID = chat
    }

    @State private var editor: TeamAction?
    @State private var role: BotRoleSelection?
    @AppStorage(AppFontScale.key) private var scale = 1.0
    @AppStorage(AppFontScale.followsSystemKey) private var followsSystem = false
    @Environment(\.dynamicTypeSize) private var typeSize
    private var state: SharedBotSnapshot { model.snapshot }
    private var team: BotTeam? { state.teams.first { $0.section.id == id } }
    private var large: Bool { typeSize.isAccessibilitySize || scale >= 1.4 }
    private var ink: Color { Color("BotInk") }
    private var dark: Bool { scheme == .dark }
    private var textScale: CGFloat { max(1, AppFontScale.effective(scale, followsSystem: followsSystem)) }
    private var badgeHeight: CGFloat { 230 + 50 * (textScale - 1) }

    var body: some View {
        ScrollView {
            if let team {
                let leather = BotTeamPalette(index: team.colorIndex, dark: scheme == .dark)
                VStack(alignment: .leading, spacing: 20) {
                    HStack {
                        Text(team.section.name).appFont(.system(size: 30, weight: .bold))
                        Spacer()
                        Text(String(format: String(localized: "%lld 位成员"), team.members.count))
                            .appFont(.system(size: 15, weight: .medium)).foregroundStyle(ink.opacity(0.63)).fixedSize()
                    }.frame(minHeight: 44)
                    if team.members.isEmpty {
                        Button { adding = true } label: {
                            TeamPocket(name: team.section.name, members: [], colorIndex: team.colorIndex, firstBadge: state.canEditSections)
                        }.buttonStyle(.plain).disabled(!state.canEditSections).accessibilityIdentifier("bot.team.first")
                        VStack(spacing: 6) {
                            Text("还没有成员").appFont(.system(size: 20, weight: .semibold))
                            Text("从已有 Bot 中选一位，放入第一张工牌。").appFont(.system(size: 14)).foregroundStyle(.secondary)
                        }.frame(maxWidth: .infinity).padding(.vertical, 24)
                        if state.canEditSections {
                            Button { adding = true } label: {
                                Text("调入成员").appFont(.system(size: 17, weight: .semibold))
                                    .frame(maxWidth: .infinity, minHeight: 52).foregroundStyle(scheme == .dark ? Color("BotLavender") : .white)
                                    .background(Color("BotPurple"), in: Capsule())
                            }.buttonStyle(.plain).accessibilityIdentifier("bot.team.add")
                        }
                    } else {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: large ? 246 : 145), spacing: 16)], spacing: 16) {
                            ForEach(team.members, id: \.id) { bot in
                                badge(bot, leather: leather)
                            }
                            if state.canEditSections {
                                Button { adding = true } label: {
                                    VStack(spacing: 12) {
                                        Image(systemName: "plus").font(.system(size: 17, weight: .regular))
                                            .frame(width: 46, height: 46).teamControl(dark: dark, radius: 23)
                                        Text("调入成员").appFont(.system(size: 15, weight: .semibold))
                                    }.frame(maxWidth: .infinity, minHeight: badgeHeight).foregroundStyle(leather.badgeAccent)
                                        .background(Color.white.opacity(dark ? 0.035 : 0.27), in: RoundedRectangle(cornerRadius: 22))
                                        .overlay { RoundedRectangle(cornerRadius: 22, style: .circular).strokeBorder(leather.strap.opacity(dark ? 0.75 : 0.4),
                                            style: StrokeStyle(lineWidth: 1.5, dash: [6,5])) }
                                        .padding(.top, 14).contentShape(Rectangle())
                                }.buttonStyle(.plain).accessibilityIdentifier("bot.team.add")
                            }
                        }
                    }
                    ForEach(team.rooms, id: \.id) { room in
                        Button { open(room.id) } label: {
                            HStack { BotAvatar(chat: room, roster: state.chats, size: 42); Text(room.name); Spacer(); Image(systemName: "chevron.right") }
                        }.buttonStyle(.plain)
                    }
                }.padding(.horizontal, 22).padding(.top, 12).padding(.bottom, 20).frame(maxWidth: 560)
            }
        }.frame(maxWidth: .infinity)
        .safeAreaInset(edge: .bottom) {
            if let team, !team.members.isEmpty {
                Button {
                        model.beginTeamConversation(id)
                        choosingGroup = true
                    } label: {
                        HStack(spacing: 12) {
                            Image("BotGroupAvatar").resizable().scaledToFit().frame(width: 42, height: 42)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("发起群聊").appFont(.system(size: 16, weight: .semibold))
                                Text("选择要一起讨论的成员").appFont(.system(size: 13)).foregroundStyle(ink.opacity(0.6))
                            }.frame(maxWidth: .infinity, alignment: .leading)
                            Image(systemName: "chevron.right").font(.system(size: 12, weight: .medium)).frame(width: 17)
                        }.padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 78)
                            .teamControl(dark: dark, radius: 23).contentShape(Rectangle())
                    }.buttonStyle(.plain).disabled(!state.connected || !state.writable || !state.conversation.supported)
                        .accessibilityIdentifier("bot.team.room")
                        .padding(.horizontal, 22).padding(.top, 10).padding(.bottom, 29).frame(maxWidth: 560)
            }
        }
        .foregroundStyle(ink)
        .background { TeamMemberBackdrop() }
        .navigationTitle("团队成员").navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .navigationDestination(isPresented: $adding) { TeamMemberPicker(model: model, id: id) }
        .toolbar {
            ToolbarItem(placement: .principal) {
                Text("团队成员").appFont(.system(size: 18, weight: .semibold)).foregroundStyle(ink)
            }
            if state.canEditSections, let team {
                if #available(iOS 26.0, *) {
                    ToolbarItem(placement: .primaryAction) { renameAction(team) }.sharedBackgroundVisibility(.hidden)
                } else {
                    ToolbarItem(placement: .primaryAction) { renameAction(team) }
                }
            }
        }
        .navigationDestination(isPresented: Binding(get: { chatID != nil }, set: { shown in
            if !shown {
                if model.snapshot.selectedChatId == chatID { model.select(nil) }
                chatID = nil
            }
        })) {
            if let chatID { BotPrivateChatView(model: model, chatID: chatID, filePreviewStore: filePreviewStore, originTeamID: id).id(chatID) }
        }
        .navigationDestination(isPresented: $choosingGroup) {
            BotConversationPicker(model: model, group: true) { chat in
                choosingGroup = false
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(350))
                    open(chat)
                }
            }
        }
        .onChangeCompat(of: state.chats.map(\.id)) { _, ids in
            if let chatID, !ids.contains(chatID) { self.chatID = nil; model.select(nil) }
        }
        .onChangeCompat(of: team == nil) { _, gone in if gone { select(nil) } }
        .sheet(item: $role) { BotRoleSheet(model: model, id: $0.id) }
        .sheet(item: $editor) { action in
            TeamEditor(model: model, action: action) { saved, created in
                if created { select(saved) } else if action.move != nil { select(nil) }
            }
        }
    }

    private func renameAction(_ team: BotTeam) -> some View {
        Button { editor = TeamAction(rename: team.section) } label: {
            Text("重命名").appFont(.system(size: 15, weight: .semibold))
                .foregroundStyle(Color("BotPurple")).lineLimit(1).minimumScaleFactor(0.7)
                .padding(.horizontal, 9).frame(minWidth: 88, minHeight: 44).fixedSize(horizontal: true, vertical: false)
                .background(dark ? Color("BotCard") : .white.opacity(0.72), in: Capsule())
        }.buttonStyle(.plain).accessibilityIdentifier("bot.team.rename")
    }

    private func badge(_ bot: BotChat, leather: BotTeamPalette) -> some View {
        VStack(spacing: 0) {
            Button { if editor == nil { role = BotRoleSelection(id: bot.id) } } label: {
                VStack(spacing: 5) {
                    let photo = UnevenRoundedRectangle(topLeadingRadius: 16, bottomLeadingRadius: 6,
                                                       bottomTrailingRadius: 6, topTrailingRadius: 16, style: .circular)
                    BotAvatar(chat: bot, size: 69).offset(y: 6)
                        .frame(maxWidth: .infinity, minHeight: 107)
                        .background(photo.fill(leather.photo))
                        .overlay { photo.strokeBorder(.white.opacity(dark ? 0.14 : 0.6), lineWidth: 1) }
                    VStack(spacing: 2) {
                        Text(bot.name).appFont(.system(size: 19, weight: .bold)).lineLimit(2)
                        if !bot.role.isEmpty {
                            Text(bot.role).appFont(.system(size: 13)).foregroundStyle(ink.opacity(0.64)).lineLimit(2)
                        }
                    }.multilineTextAlignment(.center).frame(minHeight: 50 * textScale)
                }.padding(.horizontal, 6).padding(.top, 6).padding(.bottom, 6).contentShape(Rectangle())
            }.buttonStyle(.plain)
                .accessibilityIdentifier("bot.team.badge." + bot.id)
                .simultaneousGesture(LongPressGesture().onEnded { _ in
                    if state.canEditSections { editor = TeamAction(move: bot) }
                })
            Canvas { context, size in
                var line = Path()
                line.move(to: CGPoint(x: 0, y: 0.5))
                line.addLine(to: CGPoint(x: size.width, y: 0.5))
                context.stroke(line, with: .color(leather.badgeAccent.opacity(0.25)),
                               style: StrokeStyle(lineWidth: 0.75, dash: [3, 3]))
            }.frame(height: 1).padding(.horizontal, 14)
            HStack(spacing: 4) {
                if state.canEditSections {
                    Button { editor = TeamAction(move: bot) } label: {
                        Text("调动").foregroundStyle(ink.opacity(0.74)).frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
                    }.accessibilityIdentifier("bot.team.move." + bot.id)
                    Rectangle().fill(Color("BotLine")).frame(width: 1, height: 17)
                }
                Button { open(bot.id) } label: {
                    HStack(spacing: 4) {
                        Image("BotConversationMark").renderingMode(.template).resizable().frame(width: 16, height: 12.75)
                            .foregroundStyle(leather.badgeAccent)
                        Text("聊天").foregroundStyle(botPaletteColor(leather.badgeChatRgb))
                    }.frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
                }.accessibilityIdentifier("bot.team.chat." + bot.id)
            }.buttonStyle(.plain).appFont(.system(size: 14, weight: .semibold))
                .padding(.horizontal, 9).padding(.top, 4).padding(.bottom, 7)
        }.frame(minHeight: badgeHeight)
            .background { BadgeSleeve(dark: dark) }
            .overlay(alignment: .top) { BadgeClip(palette: leather).offset(y: -14) }
            .padding(.top, 14)
    }
}
