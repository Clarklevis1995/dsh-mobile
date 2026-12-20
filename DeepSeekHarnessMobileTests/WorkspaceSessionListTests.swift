import XCTest
import SwiftUI
import Combine
import Darwin
@testable import DeepSeekHarnessMobile

final class WorkspaceSessionListTests: XCTestCase {
    func testAllSessionsActivityOrderIgnoresWorkspaceAndPinRanks() {
        var running = session("running", time: 1)
        running.isRunning = true
        let rows = [session("pinned", time: 3), running, session("new", time: 10)]
            + (0..<15).map { session("older-\($0)", time: 2) }
        var input = WorkspaceSessionListInput(sessions: rows,
            workspaces: [workspace("w1", ["pinned", "new"]), workspace("w2", ["running"])],
            selection: WorkspaceSessionScope.all, pins: ["pinned"], sortsAllByActivity: true)
        let flat = input.project()
        XCTAssertEqual(flat.entries.count, rows.count)
        XCTAssertEqual(Array(sessionIDs(flat).prefix(4)), ["running", "new", "pinned", "older-0"])
        XCTAssertTrue(flat.entries.contains(.session(rows[0], snippet: nil, isPinned: true)))
        input.query = "older"
        XCTAssertEqual(sessionIDs(input.project()).count, 15)
        input.query = ""
        input.sortsAllByActivity = false
        XCTAssertEqual(Array(sessionIDs(input.project()).prefix(3)), ["pinned", "new", "older-0"])
    }

    func testHostPinOrderAppliesWithinEachWorkspace() {
        let rows = (0..<13).map { session("s\($0)", time: Double(13 - $0)) } + [session("other", time: 20)]
        var input = WorkspaceSessionListInput(sessions: rows,
            workspaces: [workspace("w1", rows.dropLast().map(\.id)), workspace("w2", ["s12", "other"])],
            selection: "w1", pins: ["s12", "s11"])
        XCTAssertEqual(Array(sessionIDs(input.project()).prefix(2)), ["s12", "s11"])
        input.selection = "w2"
        XCTAssertEqual(sessionIDs(input.project()), ["s12", "other"])
        input.selection = WorkspaceSessionScope.all
        XCTAssertEqual(Array(sessionIDs(input.project()).prefix(3)), ["other", "s12", "s11"])
        input.archivedIDs = ["s12"]
        XCTAssertFalse(sessionIDs(input.project()).contains("s12"))
        input.query = "s11"
        XCTAssertEqual(sessionIDs(input.project()), ["s11"])
    }

    func testRecentSessionsExpandPastTwelveAndCollapseWithoutTruncatingSearchOrUngrouped() {
        let rows = (0..<113).map { session("recent-\($0)", time: Double(113 - $0)) }
        var input = WorkspaceSessionListInput(sessions: rows,
            workspaces: [workspace("w1", rows.map(\.id))], selection: "w1")
        let collapsed = input.project()
        XCTAssertEqual(collapsed.matchingCount, 113)
        XCTAssertEqual(sessionIDs(collapsed), Array(rows.prefix(12)).map(\.id))
        XCTAssertEqual(collapsed.entries.last, .sectionToggle(id: "recent-w1", remainingCount: 101, isExpanded: false))
        input.expandedSectionIDs = ["recent-w1"]
        let expanded = input.project()
        XCTAssertEqual(sessionIDs(expanded), rows.map(\.id))
        XCTAssertEqual(expanded.entries.last, .sectionToggle(id: "recent-w1", remainingCount: 101, isExpanded: true))
        XCTAssertEqual(Set(expanded.entries.map(\.id)).count, expanded.entries.count)
        input.query = "recent"
        XCTAssertEqual(sessionIDs(input.project()).count, 113, "搜索结果展开后也不应在一百条截断")
        input.expandedSectionIDs = []
        input.query = ""
        XCTAssertEqual(input.project(), collapsed)
        input.sessions = Array(rows.prefix(12))
        XCTAssertEqual(input.project().entries.count, 12, "正好十二条不显示展开按钮")
        input.sessions = []
        XCTAssertTrue(input.project().entries.isEmpty)
        input.sessions = rows
        input.workspaces = []
        input.selection = WorkspaceSessionScope.ungrouped
        input.expandedSectionIDs = ["recent-w1"]
        XCTAssertEqual(sessionIDs(input.project()).count, 12, "切换工作区不应串用展开状态")
        input.expandedSectionIDs = ["recent-\(WorkspaceSessionScope.ungrouped)"]
        XCTAssertEqual(sessionIDs(input.project()).count, 113)
    }

    func testHeadersUseWorkspaceNamesAndStableIDsIncludingRenameAndUngroupedFallback() {
        var input = WorkspaceSessionListInput(sessions: [session("a"), session("free")],
            workspaces: [workspace("w1", ["a"])], selection: "__all_sessions__")
        input.workspaces[0].title = "移动端工程"
        let original = input.project()
        XCTAssertTrue(original.entries.contains(.section(id: "w1", title: "移动端工程", number: 2, count: 1)))
        input.workspaces[0].title = "网关服务"
        let renamed = input.project()
        XCTAssertTrue(renamed.entries.contains(.section(id: "w1", title: "网关服务", number: 2, count: 1)))
        XCTAssertEqual(original.entries.map(\.id), renamed.entries.map(\.id))
        input.workspaces[0].title = " "
        input.workspaces[0].path = "/repo/mobile-client"
        XCTAssertTrue(input.project().entries.contains(.section(id: "w1", title: "mobile-client", number: 2, count: 1)))
    }

    func testBackgroundAnimationClockPausesAndResumesWithoutJumping() {
        var clock = HarnessBackgroundAnimationClock()
        func date(_ seconds: Double) -> Date { Date(timeIntervalSinceReferenceDate: seconds) }
        clock.setPaused(true, at: date(102))
        clock.setPaused(true, at: date(105))
        XCTAssertEqual(clock.elapsed(at: date(110)), 102)
        clock.setPaused(false, at: date(110))
        XCTAssertEqual(clock.elapsed(at: date(110)), 102)
        XCTAssertEqual(clock.elapsed(at: date(111)), 103)
    }

    func testAllSessionsGroupsOnceAndHidesDraftsArchivedAndBothKindsOfChildren() {
        let sessions = [session("a", time: 10), session("b", time: 30), session("free", time: 20),
            session("blank", hasConversation: false), session("archived"),
            session("child", origin: "subagent"), session("routed-child"),
            session("fork", time: 9, parent: "a")]
        let input = WorkspaceSessionListInput(sessions: sessions,
            workspaces: [workspace("w1", ["a", "fork"]), workspace("w2", ["b", "a"])],
            archivedIDs: ["archived"], selection: "__all_sessions__",
            routingJSON: #"[{"sessionId":"routed-child","parentSessionId":"a"}]"#)
        let result = input.project()
        XCTAssertEqual(result.matchingCount, 4)
        XCTAssertEqual(result.visibleCount, 4)
        XCTAssertEqual(sessionIDs(result), ["b", "free", "a", "fork"])
        XCTAssertEqual(result.entries.filter { if case .section = $0 { return true }; return false }, [
            .section(id: "w2", title: "w2", number: 1, count: 1),
            .section(id: "__ungrouped__", title: String(localized: "未分组"), number: 2, count: 1),
            .section(id: "w1", title: "w1", number: 3, count: 2)
        ])
        XCTAssertEqual(Set(result.entries.map(\.id)).count, result.entries.count)
    }

    func testSingleWorkspaceAndUngroupedScopesStaySeparateIncludingSearchHits() {
        var input = WorkspaceSessionListInput(sessions: [session("a"), session("b"), session("free")],
            workspaces: [workspace("w1", ["a", "cache-only"]), workspace("w2", ["b"])],
            selection: "w1")
        XCTAssertEqual(sessionIDs(input.project()), ["a"])
        input.selection = "__ungrouped__"
        XCTAssertEqual(sessionIDs(input.project()), ["free"])
        input.selection = "w1"
        input.query = "needle"
        input.searchResults = [.init(sessionId: "b", snippet: "other workspace"),
            .init(sessionId: "cache-only", snippet: "needle"),
            .init(sessionId: "cache-only", snippet: "duplicate")]
        let result = input.project()
        XCTAssertEqual(sessionIDs(result), ["cache-only"])
        XCTAssertEqual(result.entries, [.session(SessionSummary(id: "cache-only", title: String(localized: "已缓存聊天"),
            lastActivity: .distantPast, isRunning: false, hasUnread: false), snippet: "needle", isPinned: false)])
    }

    func testAllSearchMatchesTitlesIDsAndCachedContentWithoutLosingGroupOrAddingHiddenSessions() {
        var input = WorkspaceSessionListInput(sessions: [session("a", title: "Needle title"),
            session("needle-id"), session("content"), session("blank", hasConversation: false)],
            workspaces: [workspace("w1", ["a", "needle-id"]), workspace("w2", ["content"])],
            archivedIDs: ["archived"], selection: "__all_sessions__", query: "needle")
        input.searchResults = [.init(sessionId: "content", snippet: "needle content"),
            .init(sessionId: "blank", snippet: "needle"), .init(sessionId: "archived", snippet: "needle"),
            .init(sessionId: "cached", snippet: "needle"), .init(sessionId: "cached", snippet: "duplicate")]
        let result = input.project()
        XCTAssertEqual(Set(sessionIDs(result)), ["a", "needle-id", "content", "cached"])
        XCTAssertEqual(result.matchingCount, 4)
        XCTAssertEqual(result.entries.count, 7)
    }

    func testTenThousandSessionsAreNotTruncatedAndOrderIsDeterministic() {
        var input = largeInput()
        input.expandedSectionIDs = Set(input.workspaces.map(\.id))
        let result = input.project()
        XCTAssertEqual(result.matchingCount, 10_000)
        XCTAssertEqual(sessionIDs(result).count, 10_000)
        XCTAssertEqual(result.entries.count, 10_200)
        XCTAssertEqual(result, input.project())
        XCTAssertEqual(Set(result.entries.map(\.id)).count, 10_200)
    }

    func testOnlyGroupsLargerThanFiveCollapseAndExpansionIsIndependent() {
        let small = (0..<5).map { session("small-\($0)") }
        let large = (0..<6).map { session("large-\($0)") }
        let ungrouped = (0..<7).map { session("free-\($0)") }
        var input = WorkspaceSessionListInput(sessions: small + large + ungrouped,
            workspaces: [workspace("small", small.map(\.id)), workspace("large", large.map(\.id))],
            selection: "__all_sessions__")
        let collapsed = input.project()
        XCTAssertEqual(collapsed.matchingCount, 18, "总数不应因折叠而减少")
        XCTAssertEqual(sessionIDs(collapsed).count, 15)
        XCTAssertTrue(collapsed.entries.contains(.sectionToggle(id: "large", remainingCount: 1, isExpanded: false)))
        XCTAssertTrue(collapsed.entries.contains(.sectionToggle(id: "__ungrouped__", remainingCount: 2, isExpanded: false)))
        XCTAssertFalse(collapsed.entries.contains { if case .sectionToggle(id: "small", _, _) = $0 { return true }; return false })
        input.expandedSectionIDs = ["large"]
        let expanded = input.project()
        XCTAssertEqual(sessionIDs(expanded).count, 16, "只展开指定分区")
        XCTAssertTrue(expanded.entries.contains(.sectionToggle(id: "large", remainingCount: 1, isExpanded: true)))
        XCTAssertTrue(expanded.entries.contains(.sectionToggle(id: "__ungrouped__", remainingCount: 2, isExpanded: false)))
        input.selection = "large"
        input.expandedSectionIDs = []
        XCTAssertEqual(sessionIDs(input.project()).count, 6, "单个工作区不应用五条折叠限制")
        input.selection = "__ungrouped__"
        XCTAssertEqual(sessionIDs(input.project()).count, 7, "未分组视图不应用五条折叠限制")
    }

    func testTenThousandSessionsDefaultToFiveRowsPerGroupWhileKeepingFullCounts() {
        let input = largeInput()
        let result = input.project()
        XCTAssertEqual(result.matchingCount, 10_000)
        XCTAssertEqual(result.visibleCount, 10_000)
        XCTAssertEqual(sessionIDs(result).count, 500)
        XCTAssertEqual(result.entries.count, 700)
        XCTAssertEqual(Set(result.entries.map(\.id)).count, result.entries.count)
    }

    func testTenThousandSessionProjectionPerformance() {
        let input = largeInput()
        measure {
            XCTAssertEqual(input.project().matchingCount, 10_000)
        }
    }

    private func largeInput() -> WorkspaceSessionListInput {
        let sessions = (0..<10_000).map { session("s\($0)", time: Double($0 % 500)) }
        let workspaces = (0..<100).map { group in
            workspace("w\(group)", (0..<100).map { "s\(group * 100 + $0)" })
        }
        return WorkspaceSessionListInput(sessions: sessions, workspaces: workspaces, selection: "__all_sessions__")
    }

    private func sessionIDs(_ snapshot: WorkspaceSessionListSnapshot) -> [String] {
        snapshot.entries.compactMap { if case .session(let session, _, _) = $0 { return session.id }; return nil }
    }

    private func session(_ id: String, title: String? = nil, time: Double = 0,
                         hasConversation: Bool = true, parent: String? = nil, origin: String? = nil) -> SessionSummary {
        SessionSummary(id: id, title: title ?? id, lastActivity: Date(timeIntervalSince1970: time),
            isRunning: false, hasUnread: false, hasConversation: hasConversation, parentSessionId: parent, origin: origin)
    }

    private func workspace(_ id: String, _ sessions: [String]) -> GatewayWorkspace {
        GatewayWorkspace(workspaceId: id, path: "/\(id)", title: id, sessionIds: sessions, createdAt: "", updatedAt: "")
    }
}

@MainActor
final class WorkspaceSessionListIntegrationTests: XCTestCase {
    func testOpenSessionFollowsWireTitleAndIgnoresStaleList() async throws {
        let fixture = Fixture(count: 2)
        defer { fixture.cleanUp() }
        let store = fixture.store
        store.gateway.installConnectedTransportForTesting()
        let source = try XCTUnwrap(store.sessions.first { $0.id == "s0" })
        let ready = await store.prepareConversation(for: source)
        XCTAssertTrue(ready)
        func receive(_ json: String) throws {
            store.gateway.onFrame?(try GatewayWireDecoder.decode(Data(json.utf8)))
        }
        try receive(#"{"kind":"event","sessionId":"s0","seq":7,"time":100,"event":{"type":"session/title","title":"自动标题","source":{"kind":"provider"}}}"#)
        try await waitFor { store.selectedSession?.title == "自动标题" }
        try receive(#"{"kind":"sessions","items":[{"sessionId":"s0","updatedAt":101,"blank":false,"running":false,"projections":{"asOfSeq":6,"values":{"title":"旧名称"}}}]}"#)
        try receive(#"{"kind":"session-title-changed","sessionId":"s1","seq":8,"title":"其他会话"}"#)
        try await waitFor { store.sessions.contains { $0.id == "s1" && $0.title == "其他会话" } }
        XCTAssertEqual(store.selectedSession?.title, "自动标题")
        try receive(#"{"kind":"session-title-changed","sessionId":"s0","seq":9,"title":"最新标题"}"#)
        try await waitFor { store.selectedSession?.title == "最新标题" }
        XCTAssertEqual(store.selectedSessionId, "s0")
    }

    func testLargeScrollSettlingKeepsOffsetInRecentAndAllSessions() async throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("需要原生滚动阶段通知") }
        let fixture = Fixture(count: 3_000)
        defer { fixture.cleanUp() }
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let oldKey = scene.windows.first { $0.isKeyWindow }
        let window = UIWindow(windowScene: scene)
        let destination = PassthroughSubject<String, Never>()
        WorkspaceSessionFrameProbe.isEnabled = true
        var rowFrames: [String: CGRect] = [:]
        defer { WorkspaceSessionFrameProbe.isEnabled = false }
        let view = ScrollViewReader { proxy in
            WorkspaceView(onOpenSession: { _ in }, onNewSession: {}, onSettings: {},
                onPlugins: {}, onScheduledTasks: {})
                .environmentObject(fixture.store)
                .environmentObject(fixture.hosts)
                .modifier(AppFontScope())
                .environment(\.locale, Locale(identifier: "zh_CN"))
                .onPreferenceChange(WorkspaceSessionFrameProbe.self) { rowFrames = $0 }
                .onReceive(destination) { id in
                    withAnimation(.linear(duration: 0.35)) { proxy.scrollTo(id, anchor: .top) }
                }
        }
        let host = UIHostingController(rootView: view)
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            WorkspaceScrollPhaseObserver.didChangeForTesting = nil
            window.isHidden = true
            window.rootViewController = nil
            oldKey?.makeKey()
        }
        func findScroll(_ view: UIView) -> UIScrollView? {
            if let scroll = view as? UIScrollView { return scroll }
            return view.subviews.lazy.compactMap { findScroll($0) }.first
        }
        func visibleRowFrames() -> [String: CGFloat] {
            rowFrames.filter { $0.value.intersects(window.bounds) }.mapValues(\.minY)
        }
        for all in [true, false] {
            if all { fixture.store.selectAllWorkspaces() }
            else { fixture.store.selectWorkspace(fixture.store.workspaces[0]) }
            try await Task.sleep(for: .milliseconds(500))
            host.view.layoutIfNeeded()
            let scroll = try XCTUnwrap(findScroll(host.view))
            var wasActive = false
            var idleOffset: CGFloat?
            var idleHeight: CGFloat?
            var idleFrames: [String: CGFloat] = [:]
            WorkspaceScrollPhaseObserver.didChangeForTesting = { active in
                if active { wasActive = true }
                else if wasActive {
                    idleOffset = scroll.contentOffset.y
                    idleHeight = scroll.contentSize.height
                    idleFrames = visibleRowFrames()
                }
            }
            let targets = all ? ["toggle-w29", "session-s1500", "session-s2300", "session-s500", "workspace-header"]
                : ["toggle-recent-w0", "workspace-header", "session-s10", "workspace-header"]
            for id in targets {
                wasActive = false
                idleOffset = nil
                destination.send(id)
                try await waitFor { idleOffset != nil }
                let stopped = try XCTUnwrap(idleOffset)
                var maximumDrift: CGFloat = 0
                for _ in 0..<18 {
                    try await Task.sleep(for: .milliseconds(16))
                    maximumDrift = max(maximumDrift, abs(scroll.contentOffset.y - stopped))
                }
                print("WORKSPACE_IDLE all=\(all) target=\(id) drift=\(maximumDrift) stopped=\(stopped) final=\(scroll.contentOffset.y) idleHeight=\(idleHeight ?? 0) finalHeight=\(scroll.contentSize.height)")
                let finalFrames = visibleRowFrames()
                let visibleDrift = idleFrames.compactMap { id, y in finalFrames[id].map { abs($0 - y) } }.max() ?? 0
                print("WORKSPACE_ANCHORS count=\(idleFrames.count) common=\(Set(idleFrames.keys).intersection(finalFrames.keys).count) drift=\(visibleDrift)")
                XCTAssertFalse(idleFrames.isEmpty, "必须采集到真实可见行，避免只比较不精确的内容偏移量")
                XCTAssertFalse(Set(idleFrames.keys).intersection(finalFrames.keys).isEmpty,
                    "停止后至少保留一个相同的可见会话，不能整页换位")
                XCTAssertLessThanOrEqual(visibleDrift, 1,
                    "没有数据变化时，滚动停止后的背景恢复不能让可见会话二次移动")
            }
        }
    }

    func testAllScopeRejectsCreationBeforeChangingSelectionOrStartingNetworkWork() async throws {
        let fixture = Fixture(count: 30)
        defer { fixture.cleanUp() }
        let selection = fixture.store.selectedSessionId
        let sessions = fixture.store.sessions
        let created = await fixture.store.prepareNewConversation()
        XCTAssertFalse(created)
        XCTAssertEqual(fixture.store.lastError, WorkspaceSessionCopy.creationPrompt)
        XCTAssertEqual(fixture.store.selectedSessionId, selection)
        XCTAssertEqual(fixture.store.sessions, sessions)
    }

    func testNativeScrollPhaseReportsActivityAndIdleWithoutPerFrameUpdates() async throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("原生滚动阶段通知需要 iOS 18") }
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let oldKey = scene.windows.first { $0.isKeyWindow }
        let window = UIWindow(windowScene: scene)
        let target = PassthroughSubject<Int, Never>()
        var activity: [Bool] = []
        let view = ScrollViewReader { proxy in
            ScrollView {
                LazyVStack {
                    ForEach(0..<100) { value in Text("Row \(value)").frame(height: 50).id(value) }
                }
            }
            .modifier(WorkspaceScrollPhaseObserver { active in
                if activity.last != active { activity.append(active) }
            })
            .onReceive(target) { value in
                withAnimation(.linear(duration: 0.6)) { proxy.scrollTo(value, anchor: .top) }
            }
        }
        window.rootViewController = UIHostingController(rootView: view)
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil; oldKey?.makeKey() }
        try await Task.sleep(for: .milliseconds(300))
        target.send(80)
        try await waitFor { activity.contains(true) }
        try await waitFor { activity.last == false }
        XCTAssertLessThanOrEqual(activity.count, 3, "只需要活动和空闲边界，不应逐帧发布")
    }

    func testBotHomeReportsScrollActivityInCompactAndWideLayouts() async throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("原生滚动阶段通知需要 iOS 18") }
        let fixture = Fixture(count: 0)
        defer { fixture.cleanUp() }
        fixture.store.botMode.loadDesignFixture()
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let oldKey = scene.windows.first { $0.isKeyWindow }
        let window = UIWindow(windowScene: scene)
        defer { window.isHidden = true; window.rootViewController = nil; oldKey?.makeKey() }

        func findScroll(_ view: UIView) -> UIScrollView? {
            if let scroll = view as? UIScrollView { return scroll }
            return view.subviews.lazy.compactMap { findScroll($0) }.first
        }

        for size in [CGSize(width: 390, height: 620), CGSize(width: 1024, height: 600)] {
            var activity: [Bool] = []
            let view = BotModeView(model: fixture.store.botMode, onStandardMode: {},
                header: AnyView(Color.clear.frame(height: 500)),
                onScrollActivityChanged: { active in
                    if activity.last != active { activity.append(active) }
                })
                .frame(width: size.width, height: size.height)
            let host = UIHostingController(rootView: view)
            window.rootViewController = host
            window.makeKeyAndVisible()
            try await Task.sleep(for: .milliseconds(300))
            let scroll = try XCTUnwrap(findScroll(host.view))
            XCTAssertGreaterThan(scroll.contentSize.height, scroll.bounds.height)
            activity.removeAll()
            scroll.setContentOffset(CGPoint(x: 0, y: 250), animated: true)
            try await waitFor { activity.contains(true) }
            try await waitFor { activity.last == false }
            XCTAssertEqual(activity, [true, false], "Bot 首页应在滚动时暂停背景，惯性结束后恢复：\(size)")
            window.rootViewController = nil
        }
    }

    func testScrollingDefersListPublicationsAndAppliesOnlyTheLatestSearchWhenIdle() async throws {
        let fixture = Fixture(count: 3_000)
        defer { fixture.cleanUp() }
        let model = WorkspaceSessionListModel()
        model.bind(to: fixture.store)
        try await waitFor { model.snapshot.matchingCount == 3_000 }
        var publications = 0
        let token = model.$snapshot.dropFirst().sink { _ in publications += 1 }
        model.setScrolling(true)
        model.search("任务 1")
        try await Task.sleep(for: .milliseconds(150))
        model.search("任务 2999")
        try await Task.sleep(for: .milliseconds(150))
        XCTAssertEqual(model.snapshot.matchingCount, 3_000)
        XCTAssertEqual(publications, 0)
        model.setScrolling(false)
        try await waitFor { model.snapshot.matchingCount == 1 }
        XCTAssertEqual(publications, 1)
        withExtendedLifetime(token) {}
    }

    func testHostPinAndWorkspaceSwitchPublishWhileScrollIdleHasNotArrived() async throws {
        let fixture = Fixture(count: 200)
        defer { fixture.cleanUp() }
        let store = fixture.store
        var pinRequests: [[String: Any]] = []
        store.gateway.installConnectedTransportForTesting { text in
            guard let request = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any],
                  request["type"] as? String == "session-pin" else { return }
            pinRequests.append(request)
        }
        func receivePins(_ ids: [String]) throws {
            let data = try JSONSerialization.data(withJSONObject: ["kind": "session-pins", "pinnedSessionIds": ids])
            store.gateway.onFrame?(try GatewayWireDecoder.decode(data))
        }
        try receivePins([])
        store.selectWorkspace(store.workspaces[0])
        let model = WorkspaceSessionListModel()
        model.bind(to: store)
        try await waitFor { model.snapshot.entries.first?.id == "session-s0" }

        model.setScrolling(true)
        store.workspaces[0].title = "等待中的目录更新"
        try await Task.sleep(for: .milliseconds(150))
        store.setWorkspaceSessionPinned("s2", pinned: true)
        XCTAssertEqual(pinRequests.count, 1)
        XCTAssertEqual(pinRequests.first?["sessionId"] as? String, "s2")
        XCTAssertEqual(pinRequests.first?["pinned"] as? Bool, true)
        XCTAssertEqual(model.snapshot.entries.first?.id, "session-s0")
        try receivePins(["s2"])
        try await waitFor { model.snapshot.entries.first?.id == "session-s2" }
        store.selectWorkspace(store.workspaces[1])
        try await waitFor { model.snapshot.entries.first?.id == "session-s100" }
        model.setScrolling(false)
        try await Task.sleep(for: .milliseconds(150))
        XCTAssertEqual(model.snapshot.entries.first?.id, "session-s100")
        store.selectWorkspace(store.workspaces[0])
        try await waitFor { model.snapshot.entries.first?.id == "session-s2" }
        try receivePins([])
        try await waitFor { model.snapshot.entries.first?.id == "session-s0" }
    }

    func testToggleExpandsAndCollapsesOnlyItsOwnGroupAndSurvivesSearch() async throws {
        let fixture = Fixture(count: 300)
        defer { fixture.cleanUp() }
        let model = WorkspaceSessionListModel()
        model.bind(to: fixture.store)
        func rowCount() -> Int {
            model.snapshot.entries.filter { if case .session = $0 { return true }; return false }.count
        }
        try await waitFor { rowCount() == 15 }
        model.toggleSection("w0")
        try await waitFor { rowCount() == 110 }
        XCTAssertTrue(model.snapshot.entries.contains(.sectionToggle(id: "w1", remainingCount: 95, isExpanded: false)))
        model.search("任务 299")
        try await waitFor { model.snapshot.matchingCount == 1 }
        model.search("")
        try await waitFor { rowCount() == 110 }
        model.toggleSection("w0")
        try await waitFor { rowCount() == 15 }
        XCTAssertEqual(model.snapshot.matchingCount, 300)
    }

    func testAllScopeSurvivesWorkspaceRefreshAndPersistsSelection() async throws {
        let fixture = Fixture(count: 30)
        defer { fixture.cleanUp() }
        let store = fixture.store
        store.selectAllWorkspaces()
        let frame = try GatewayWireDecoder.decode(JSONSerialization.data(withJSONObject: [
            "kind": "workspaces", "items": [["workspaceId": "new", "path": "/new", "title": "new",
                "sessionIds": ["s0"], "createdAt": "", "updatedAt": ""]]
        ]))
        store.gateway.onFrame?(frame)
        try await waitFor { store.workspaces.first?.id == "new" }
        XCTAssertEqual(store.selectedWorkspaceId, AppStore.allWorkspacesID)
        XCTAssertEqual(fixture.preferences.selectedWorkspaceID, AppStore.allWorkspacesID)
        XCTAssertNil(store.activeWorkspace)
        store.selectWorkspace(store.workspaces[0])
        XCTAssertEqual(store.activeWorkspace?.id, "new")
        store.selectUngroupedWorkspace()
        XCTAssertTrue(store.isUngroupedWorkspaceSelected)
    }

    func testProjectionTracksLatestScopeAndQueryWithoutUnrelatedStoreRefreshes() async throws {
        let fixture = Fixture(count: 3_000)
        defer { fixture.cleanUp() }
        let model = WorkspaceSessionListModel()
        model.bind(to: fixture.store)
        try await waitFor { model.snapshot.matchingCount == 3_000 }
        model.search("任务 2999")
        try await waitFor { model.snapshot.matchingCount == 1 }
        fixture.store.selectWorkspace(fixture.store.workspaces[0])
        model.search("")
        try await waitFor { model.snapshot.matchingCount == 100 }
        XCTAssertEqual(model.snapshot.entries.filter { if case .session = $0 { return true }; return false }.count, 12)
        fixture.store.selectAllWorkspaces()
        try await waitFor { model.snapshot.matchingCount == 3_000 }
        var publications = 0
        let token = model.$snapshot.dropFirst().sink { _ in publications += 1 }
        fixture.store.lastError = "无关错误状态"
        try await Task.sleep(for: .milliseconds(200))
        XCTAssertEqual(publications, 0)
        withExtendedLifetime(token) {}
    }

    /// 挂载真实首页并驱动长列表；模拟器回调间隔仅用于诊断，不冒充真机绘制帧率。
    func testThreeThousandSessionLayoutAndScroll() async throws {
        let fixture = Fixture(count: 3_000)
        defer { fixture.cleanUp() }
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let oldKey = scene.windows.first { $0.isKeyWindow }
        let window = UIWindow(windowScene: scene)
        let view = WorkspaceView(onOpenSession: { _ in }, onNewSession: {}, onSettings: {},
            onPlugins: {}, onScheduledTasks: {})
            .environmentObject(fixture.store)
            .environmentObject(fixture.hosts)
            .modifier(AppFontScope())
            .environment(\.locale, Locale(identifier: "zh_CN"))
        let host = UIHostingController(rootView: view)
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            window.isHidden = true
            window.rootViewController = nil
            oldKey?.makeKey()
        }
        try await Task.sleep(for: .milliseconds(600))
        host.view.layoutIfNeeded()
        func findScroll(_ view: UIView) -> UIScrollView? {
            if let scroll = view as? UIScrollView { return scroll }
            return view.subviews.lazy.compactMap { findScroll($0) }.first
        }
        let scroll = try XCTUnwrap(findScroll(host.view))
        XCTAssertGreaterThan(scroll.contentSize.height, window.bounds.height * 10)
        let first = XCTAttachment(image: UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        })
        first.name = "全部会话-3000条-首屏"
        first.lifetime = .keepAlways
        add(first)
        let sampler = WorkspaceScrollSampler(scroll: scroll)
        let cpuStart = processCPUSeconds()
        sampler.start()
        defer { sampler.stop() }
        try await Task.sleep(for: .seconds(3))
        sampler.stop()
        let scrollCPU = processCPUSeconds() - cpuStart
        XCTAssertGreaterThan(scroll.contentOffset.y, 1_000)
        let image = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
        let scrolled = XCTAttachment(image: image)
        scrolled.name = "全部会话-3000条-滚动后"
        scrolled.lifetime = .keepAlways
        add(scrolled)
        let gaps = sampler.gaps.sorted()
        let p95 = gaps.isEmpty ? 0 : gaps[min(gaps.count - 1, Int(Double(gaps.count) * 0.95))]
        let report = "3000 sessions, 30 workspaces; scroll CPU=\(scrollCPU) s; display callbacks=\(gaps.count); p95 callback gap=\(p95 * 1000) ms; scroll offset=\(scroll.contentOffset.y). Simulator diagnostics only; not rendered FPS."
        print(report)
        let metrics = XCTAttachment(string: report)
        metrics.name = "全部会话-模拟器滚动诊断"
        metrics.lifetime = .keepAlways
        add(metrics)
    }

    private func waitFor(_ condition: () -> Bool) async throws {
        for _ in 0..<200 {
            if condition() { return }
            try await Task.sleep(for: .milliseconds(10))
        }
        XCTFail("会话列表未在两秒内更新")
    }

    private func processCPUSeconds() -> Double {
        var usage = rusage()
        getrusage(RUSAGE_SELF, &usage)
        return Double(usage.ru_utime.tv_sec + usage.ru_stime.tv_sec)
            + Double(usage.ru_utime.tv_usec + usage.ru_stime.tv_usec) / 1_000_000
    }

    @MainActor
    private final class Fixture {
        let suite = "workspace-list-test-\(UUID())"
        let defaults: UserDefaults
        let preferences: UserDefaultsAppPreferences
        let store: AppStore
        let hosts: MultiGatewayStore

        init(count: Int) {
            defaults = UserDefaults(suiteName: suite)!
            preferences = UserDefaultsAppPreferences(userDefaults: defaults)
            preferences.automaticallyConnect = false
            preferences.selectedWorkspaceID = AppStore.allWorkspacesID
            preferences.saveSessions((0..<count).map {
                SessionSummary(id: "s\($0)", title: "任务 \($0)", lastActivity: Date().addingTimeInterval(Double(-$0) * 60),
                    isRunning: false, hasUnread: false, hasConversation: true)
            })
            store = AppStore(preferences: preferences, gatewayLocalID: suite, chatHistoryCache: nil)
            store.workspaces = (0..<((count + 99) / 100)).map { group in
                GatewayWorkspace(workspaceId: "w\(group)", path: "/private/workspace-\(group)",
                    title: ["dsh-mobile", "mobile-gateway", "swift-markdown-ui", "agent-runtime", "design-system"][group % 5]
                        + (group < 5 ? "" : "-\(group)"),
                    sessionIds: (group * 100..<min(count, (group + 1) * 100)).map { "s\($0)" }, createdAt: "", updatedAt: "")
            }
            hosts = MultiGatewayStore(defaults: defaults)
        }

        func cleanUp() {
            store.deactivateGateway()
            hosts.activeStore.deactivateGateway()
            defaults.removePersistentDomain(forName: suite)
        }
    }
}

@MainActor
private final class WorkspaceScrollSampler: NSObject {
    private let scroll: UIScrollView
    private var link: CADisplayLink?
    private var previous: CFTimeInterval?
    private(set) var gaps: [CFTimeInterval] = []

    init(scroll: UIScrollView) { self.scroll = scroll }

    func start() {
        let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 60, preferred: 60)
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    func stop() { link?.invalidate(); link = nil }

    @objc private func tick(_ link: CADisplayLink) {
        if let previous { gaps.append(link.timestamp - previous) }
        previous = link.timestamp
        let y = min(scroll.contentOffset.y + 31, max(0, scroll.contentSize.height - scroll.bounds.height))
        scroll.setContentOffset(CGPoint(x: 0, y: y), animated: false)
    }
}
