import ActivityKit
import DeepSeekHarnessShared
import Foundation
import UIKit

/// 将 Gateway 的会话事件串行投影为系统实时活动。
/// 调试网关可在本地执行挂起后接管已有活动。
@MainActor
final class AgentLiveActivityManager {
    static let shared = AgentLiveActivityManager()

    private let subscription = AgentActivitySubscription()

    // 仅由本机待发送消息对应的 sent 回执调用。turn/start 有可能早于回执。
    func messageAccepted(
        gatewayID: String, sessionID: String, pendingRequestID: String?, confirmedRequestID: String?,
        title: String, sourceLabel: String? = nil
    ) {
        let alreadyTracking = tracks(gatewayID, sessionID)
        guard subscription.accept(gatewayId: gatewayID, sessionId: sessionID,
                                  pendingRequestId: pendingRequestID, confirmedRequestId: confirmedRequestID),
              !alreadyTracking else { return }
        sessionStarted(gatewayID: gatewayID, sessionID: sessionID, title: title, turn: nil, sourceLabel: sourceLabel)
    }

    private func tracks(_ gatewayID: String, _ sessionID: String) -> Bool {
        subscription.includes(gatewayId: gatewayID, sessionId: sessionID)
    }

    private let applicationState: @MainActor () -> UIApplication.State
    private let requestActivity: @MainActor (AgentActivityAttributes, AgentActivityAttributes.ContentState, Date?) throws -> Activity<AgentActivityAttributes>
    private let staleInterval: TimeInterval = 90
    private let updateCoalescingDelay: Duration = .milliseconds(700)
    private var activities: [String: Activity<AgentActivityAttributes>] = [:] {
        didSet {
            guard PushPilot.available else { return }
            observePushToken(activities.values.max { $0.attributes.startedAt < $1.attributes.startedAt })
        }
    }
    private var observedActivityID: String?
    private var tokenTask: Task<Void, Never>?
    private var lifecycleTask: Task<Void, Never>?

    private func observePushToken(_ activity: Activity<AgentActivityAttributes>?) {
        guard activity?.id != observedActivityID else { return }
        observedActivityID = activity?.id
        tokenTask?.cancel()
        lifecycleTask?.cancel()
        let notifications = AgentUserNotificationManager.shared
        notifications.activityToken = nil
        guard let activity, tracks(activity.attributes.gatewayID, activity.attributes.sessionID) else { return }
        let attributes = activity.attributes
        func token(_ data: Data) -> PushActivityToken {
            PushActivityToken(profileID: attributes.gatewayID, sessionID: attributes.sessionID, token: PushPilot.hex(data))
        }
        notifications.activityToken = activity.pushToken.map(token)
        tokenTask = Task { [weak self] in
            for await data in activity.pushTokenUpdates {
                guard !Task.isCancelled, self?.observedActivityID == activity.id else { return }
                notifications.activityToken = token(data)
            }
        }
        lifecycleTask = Task { [weak self] in
            for await state in activity.activityStateUpdates {
                guard !Task.isCancelled, let self, observedActivityID == activity.id else { return }
                if state == .ended || state == .dismissed {
                    let sessionKey = self.key(gatewayID: attributes.gatewayID, sessionID: attributes.sessionID)
                    self.subscription.finish(gatewayId: attributes.gatewayID, sessionId: attributes.sessionID)
                    self.removeTracking(activityKey: sessionKey, activityID: activity.id)
                    return
                }
            }
        }
    }
    private var latestStates: [String: AgentActivityAttributes.ContentState] = [:]
    private var pendingRunningStates: [String: AgentActivityAttributes.ContentState] = [:]
    private var updateWorkers: [String: Task<Void, Never>] = [:]
    private var updateWorkerTokens: [String: UUID] = [:]
    private var operationTails: [String: Task<Void, Never>] = [:]
    private var endingSessionKeys: Set<String> = []
    private var deferredEndTasks: [String: Task<Void, Never>] = [:]
    private var deferredEndTokens: [String: UUID] = [:]
    private let turnEndGracePeriod: Duration = .seconds(30)
    private var recentlyEndedActivities: [String: Activity<AgentActivityAttributes>] = [:]
    private var recentlyEndedCleanupTasks: [String: Task<Void, Never>] = [:]
    private var dismissingActivityIDs: Set<String> = []
    private var rebuildingActivityKeys: Set<String> = []
    private var pendingCreations: [String: AgentActivityAttributes] = [:]
    private var failedCreationKeys: Set<String> = []

    init(
        applicationState: @escaping @MainActor () -> UIApplication.State = { UIApplication.shared.applicationState },
        requestActivity: @escaping @MainActor (AgentActivityAttributes, AgentActivityAttributes.ContentState, Date?) throws -> Activity<AgentActivityAttributes> = { attributes, state, staleDate in
            try Activity.requestCompat(attributes: attributes, state: state, staleDate: staleDate)
        },
        restoresSystemActivities: Bool = true
    ) {
        self.applicationState = applicationState
        self.requestActivity = requestActivity
        guard restoresSystemActivities else { return }
        // ActivityKit can restore more than one activity after an app/widget
        // rebuild. The system then puts the newest one in the small secondary
        // island while a stale activity occupies the main island, which looks
        // like an empty black pill. This product presents the current Agent
        // session, so retain only the newest restorable activity.
        let restored = Activity<AgentActivityAttributes>.activities
            .sorted { $0.stateCompat.updatedAt > $1.stateCompat.updatedAt }
        if let newest = restored.first(where: {
            $0.attributes.appInitiated == true && !$0.stateCompat.phase.isTerminal &&
                ($0.activityState == .active || $0.activityState == .stale)
        }) {
            subscription.restore(gatewayId: newest.attributes.gatewayID, sessionId: newest.attributes.sessionID,
                                 appInitiated: newest.attributes.appInitiated == true)
            let activityKey = key(
                gatewayID: newest.attributes.gatewayID,
                sessionID: newest.attributes.sessionID
            )
            activities[activityKey] = newest
            if PushPilot.available { observePushToken(newest) }
            latestStates[activityKey] = newest.stateCompat
            if rebuildSystemActivitiesIfNeeded(
                attributes: newest.attributes,
                activityKey: activityKey,
                state: newest.stateCompat,
                maximumAllowedCount: 1
            ) {
                return
            }
            relocalizeIfNeeded(activityKey: activityKey, activity: newest)
        }
        for activity in restored where activity.id != activities.values.first?.id {
            dismissImmediately(activity)
        }
    }

    /// 普通 ActivityKit 请求只能在前台发起；后台只保留最新业务状态。
    func applicationDidBecomeActive() {
        guard applicationState() == .active else { return }
        failedCreationKeys.removeAll()
        let pending = pendingCreations
        // 产品只显示一个 Agent 会话，优先恢复最新收到事件的会话。
        let candidates = pending.keys.sorted {
            (latestStates[$0]?.updatedAt ?? .distantPast) > (latestStates[$1]?.updatedAt ?? .distantPast)
        }
        for activityKey in candidates {
            guard let attributes = pending[activityKey], tracks(attributes.gatewayID, attributes.sessionID),
                  !rebuildingActivityKeys.contains(activityKey),
                  !endingSessionKeys.contains(activityKey),
                  let state = latestStates[activityKey], !state.phase.isTerminal else { continue }
            upsert(
                gatewayID: attributes.gatewayID,
                sessionID: attributes.sessionID,
                title: state.sessionTitle ?? attributes.sessionTitle,
                state: state
            )
            break
        }
    }

    func sessionStarted(
        gatewayID: String,
        sessionID: String,
        title: String,
        turn: Int?,
        sourceLabel: String? = nil
    ) {
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        guard tracks(gatewayID, sessionID) else { return }
        if endingSessionKeys.remove(activityKey) != nil {
            cancelRunningUpdate(activityKey: activityKey)
            deferredEndTasks.removeValue(forKey: activityKey)?.cancel()
            deferredEndTokens[activityKey] = nil
            // 本机再次发送时可复用 30 秒内尚未结束的系统活动，重新绑定活动令牌。
            if PushPilot.available, let activity = activities[activityKey] { observePushToken(activity) }
            latestStates[activityKey] = nil
        }
        pendingCreations[activityKey] = nil
        failedCreationKeys.remove(activityKey)
        dismissRecentlyEndedActivity(activityKey: activityKey)
        upsert(
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: title,
            state: state(
                phase: .running,
                status: String(localized: "正在执行"),
                detail: String(localized: "Agent 正在处理"),
                secondaryDetail: turn.map { String(localized: "activity.turn.waiting", defaultValue: "第 \($0) 轮 · 等待执行步骤") }
                    ?? String(localized: "正在等待执行步骤"),
                sourceLabel: sourceLabel,
                stepKind: .preparing
            )
        )
    }

    func stepStarted(
        gatewayID: String,
        sessionID: String,
        title: String,
        step: Int?,
        sourceLabel: String? = nil
    ) {
        upsert(
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: title,
            state: state(
                phase: .running,
                status: String(localized: "正在执行"),
                detail: String(localized: "正在分析执行步骤"),
                secondaryDetail: step.map { String(localized: "activity.step.processing", defaultValue: "第 \($0) 步 · Agent 正在处理") }
                    ?? String(localized: "Agent 正在处理"),
                sourceLabel: sourceLabel,
                stepKind: .reasoning
            )
        )
    }

    /// 用最新一条语义执行轨迹更新实时活动。实时活动只显示当前步骤，完整历史仍保留在会话中。
    func progressUpdated(
        gatewayID: String,
        sessionID: String,
        title: String,
        headline: String,
        detail: String?,
        kind: AgentActivityStepKind,
        toolName: String? = nil,
        sourceLabel: String? = nil
    ) {
        upsert(
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: title,
            state: state(
                phase: .running,
                status: String(localized: "正在执行"),
                detail: headline,
                secondaryDetail: detail,
                sourceLabel: sourceLabel,
                toolName: toolName,
                stepKind: kind
            )
        )
    }

    func toolStarted(
        gatewayID: String,
        sessionID: String,
        title: String,
        toolName: String?,
        sourceLabel: String? = nil
    ) {
        let displayName = toolName?.trimmingCharacters(in: .whitespacesAndNewlines)
        upsert(
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: title,
            state: state(
                phase: .running,
                status: String(localized: "正在执行"),
                detail: displayName?.isEmpty == false
                    ? String(localized: "activity.tool.running", defaultValue: "正在执行 \(displayName!)")
                    : String(localized: "正在调用工具"),
                secondaryDetail: String(localized: "Agent 正在处理当前步骤"),
                sourceLabel: sourceLabel,
                toolName: toolName,
                stepKind: .tool
            )
        )
    }

    func awaitingApproval(
        gatewayID: String,
        request: GatewayPendingApprovalRequest,
        title: String,
        command: String?,
        sourceLabel: String? = nil
    ) {
        upsert(
            gatewayID: gatewayID,
            sessionID: request.sessionId,
            title: title,
            state: state(
                phase: .awaitingApproval,
                status: String(localized: "需要批准 · 仅限本次"),
                detail: request.reason ?? request.toolName,
                secondaryDetail: String(localized: "仅授权本次操作"),
                sourceLabel: sourceLabel,
                command: command,
                rpcID: request.rpcId,
                approvalID: request.approvalId,
                toolName: request.toolName
            )
        )
    }

    func awaitingChoice(
        gatewayID: String,
        request: GatewayPendingQuestionRequest,
        title: String,
        prompt: String?,
        sourceLabel: String? = nil
    ) {
        let normalizedPrompt = prompt?.trimmingCharacters(in: .whitespacesAndNewlines)
        upsert(
            gatewayID: gatewayID,
            sessionID: request.sessionId,
            title: title,
            state: state(
                phase: .awaitingChoice,
                status: String(localized: "需要选择"),
                detail: String(localized: "请打开 App 完成选择"),
                secondaryDetail: normalizedPrompt?.isEmpty == false
                    ? normalizedPrompt
                    : String(localized: "Agent 正在等待你的回答"),
                sourceLabel: sourceLabel,
                rpcID: request.rpcId,
                stepKind: .message
            )
        )
    }

    func choiceResolved(
        gatewayID: String,
        sessionID: String,
        rpcID: String,
        cancelled: Bool,
        title: String,
        sourceLabel: String? = nil
    ) {
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        guard let current = latestStates[activityKey] ?? activities[activityKey]?.stateCompat else { return }
        guard current.phase == .awaitingChoice, current.rpcID == rpcID else { return }

        updateExisting(
            gatewayID: gatewayID,
            sessionID: sessionID,
            fallbackTitle: title,
            state: state(
                phase: .running,
                status: String(localized: "正在执行"),
                detail: cancelled ? String(localized: "已跳过选择") : String(localized: "选择已提交"),
                secondaryDetail: String(localized: "等待 Agent 继续执行"),
                sourceLabel: sourceLabel,
                rpcID: rpcID,
                stepKind: .message
            )
        )
    }

    /// 审批请求有时先于对应的工具参数到达。工具事件补齐命令后，只更新审批卡片内容，
    /// 保持当前审批阶段，避免尾随的普通进度把“等待审批”覆盖成“正在执行”。
    func enrichApprovalCommand(
        gatewayID: String,
        sessionID: String,
        rpcID: String,
        command: String?
    ) {
        guard let command = command?.trimmingCharacters(in: .whitespacesAndNewlines),
              !command.isEmpty else { return }
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        guard !endingSessionKeys.contains(activityKey),
              var current = latestStates[activityKey] ?? activities[activityKey]?.stateCompat else { return }

        guard current.rpcID == rpcID,
              current.command?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty != false else {
            return
        }
        switch current.phase {
        case .awaitingApproval, .submittingApproval, .failed:
            current.command = command
            current.updatedAt = .now
            if let activity = activities[activityKey] {
                enqueueUpdate(activityKey: activityKey, activity: activity, state: current)
            } else if rebuildingActivityKeys.contains(activityKey) || pendingCreations[activityKey] != nil {
                latestStates[activityKey] = current
            }
        case .running, .awaitingChoice, .approved, .rejected, .completed:
            return
        }
    }

    /// 主机会在会话创建后异步生成标题。直接更新现有 Activity，避免必须等到
    /// 下一条执行进度到达后，灵动岛才显示最新标题。
    func sessionTitleUpdated(gatewayID: String, sessionID: String, title: String) {
        guard let title = normalizedTitle(title) else { return }
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        guard !endingSessionKeys.contains(activityKey),
              var current = latestStates[activityKey] ?? activities[activityKey]?.stateCompat else { return }

        guard current.sessionTitle != title else { return }
        current.sessionTitle = title
        current.updatedAt = .now
        if let activity = activities[activityKey] {
            enqueueUpdate(activityKey: activityKey, activity: activity, state: current)
        } else if rebuildingActivityKeys.contains(activityKey) || pendingCreations[activityKey] != nil {
            latestStates[activityKey] = current
        }
    }

    func approvalSubmitting(
        gatewayID: String,
        request: GatewayPendingApprovalRequest,
        outcome: GatewayApprovalOutcome,
        title: String,
        command: String?,
        sourceLabel: String? = nil
    ) {
        let detail = outcome == .allowedOnce ? String(localized: "正在提交「允许一次」") : String(localized: "正在提交「拒绝」")
        upsert(
            gatewayID: gatewayID,
            sessionID: request.sessionId,
            title: title,
            state: state(
                phase: .submittingApproval,
                status: String(localized: "正在提交决定"),
                detail: detail,
                secondaryDetail: String(localized: "正在等待主机确认"),
                sourceLabel: sourceLabel,
                command: command,
                rpcID: request.rpcId,
                approvalID: request.approvalId,
                toolName: request.toolName
            )
        )
    }

    func approvalResolved(
        gatewayID: String,
        sessionID: String,
        rpcID: String,
        outcome: GatewayApprovalOutcome,
        title: String,
        sourceLabel: String? = nil
    ) {
        let approved = outcome == .allowedOnce
        updateExisting(
            gatewayID: gatewayID,
            sessionID: sessionID,
            fallbackTitle: title,
            state: state(
                phase: approved ? .approved : .rejected,
                status: approved ? String(localized: "已允许本次操作") : String(localized: "已拒绝本次操作"),
                detail: approved ? String(localized: "批准已送达") : String(localized: "本次命令未执行"),
                secondaryDetail: approved ? String(localized: "等待 Agent 更新下一步") : String(localized: "决定已送达，等待 Agent 后续状态"),
                sourceLabel: sourceLabel,
                rpcID: rpcID
            )
        )
    }

    func approvalFailed(
        gatewayID: String,
        sessionID: String,
        rpcID: String,
        title: String,
        reason: String?,
        sourceLabel: String? = nil
    ) {
        updateExisting(
            gatewayID: gatewayID,
            sessionID: sessionID,
            fallbackTitle: title,
            state: state(
                phase: .failed,
                status: String(localized: "未能确认审批结果"),
                detail: reason?.isEmpty == false ? reason : String(localized: "确认结果后才能继续操作"),
                secondaryDetail: String(localized: "确认结果后才能继续操作"),
                sourceLabel: sourceLabel,
                rpcID: rpcID
            ),
            preservesCommand: true
        )
    }

    func sessionEnded(
        gatewayID: String,
        sessionID: String,
        title: String,
        failed: Bool,
        sourceLabel: String? = nil
    ) {
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        subscription.finish(gatewayId: gatewayID, sessionId: sessionID)
        guard !endingSessionKeys.contains(activityKey),
              let current = latestStates[activityKey] ?? activities[activityKey]?.stateCompat else { return }
        if let activity = activities[activityKey], observedActivityID == activity.id { observePushToken(nil) }
        var finalState: AgentActivityAttributes.ContentState
        if current.phase == .rejected {
            finalState = state(
                phase: .rejected,
                status: String(localized: "已拒绝本次操作"),
                detail: String(localized: "本次命令未执行"),
                secondaryDetail: String(localized: "决定已送达，Agent 已停止当前操作"),
                sourceLabel: sourceLabel ?? current.sourceLabel,
                rpcID: current.rpcID
            )
        } else {
            finalState = state(
                phase: failed ? .failed : .completed,
                status: failed ? String(localized: "执行失败") : String(localized: "执行完成"),
                detail: failed ? String(localized: "执行未完成") : String(localized: "任务已完成"),
                secondaryDetail: failed ? String(localized: "打开 App 查看详情") : String(localized: "Agent 已完成本次任务"),
                sourceLabel: sourceLabel ?? current.sourceLabel,
                executionFailed: failed
            )
        }
        finalState.sessionTitle = normalizedTitle(title) ?? current.sessionTitle

        // 一旦收到 turn/end，就从可更新集合移除并封住后续脉冲，避免较早的 running 更新反写。
        endingSessionKeys.insert(activityKey)
        pendingCreations[activityKey] = nil
        failedCreationKeys.remove(activityKey)
        latestStates[activityKey] = finalState
        let runningWorker = cancelRunningUpdate(activityKey: activityKey)
        recentlyEndedActivities[activityKey] = nil
        recentlyEndedCleanupTasks.removeValue(forKey: activityKey)?.cancel()
        guard let activity = activities[activityKey] else { return }
        let endToken = UUID()
        deferredEndTokens[activityKey] = endToken
        enqueue(activityKey: activityKey) {
            if let runningWorker { await runningWorker.value }
            guard self.deferredEndTokens[activityKey] == endToken else { return }
            await activity.updateCompat(state: finalState)
        }
        deferredEndTasks[activityKey] = Task { @MainActor [weak self] in
            guard let self else { return }
            do { try await Task.sleep(for: self.turnEndGracePeriod) } catch { return }
            guard self.deferredEndTokens[activityKey] == endToken else { return }
            // 排在本轮最后一次更新之后；下一轮若先到达，token 校验会取消结束。
            self.enqueue(activityKey: activityKey) {
                guard self.deferredEndTokens[activityKey] == endToken else { return }
                self.activities[activityKey] = nil
                self.deferredEndTokens[activityKey] = nil
                self.deferredEndTasks[activityKey] = nil
                await activity.endCompat(state: finalState, dismissalPolicy: .immediate)
            }
        }
    }

    /// sessions 快照用于补偿后台重连期间可能漏掉的 turn/end。
    func reconcileSessions(gatewayID: String, runningBySessionID: [String: Bool]) {
        for (id, running) in runningBySessionID where !running && tracks(gatewayID, id) {
            subscription.finish(gatewayId: gatewayID, sessionId: id)
            break
        }
        for (activityKey, attributes) in pendingCreations
            where attributes.gatewayID == gatewayID && runningBySessionID[attributes.sessionID] == false {
            pendingCreations[activityKey] = nil
            latestStates[activityKey] = nil
            failedCreationKeys.remove(activityKey)
        }
        let systemActivities = Activity<AgentActivityAttributes>.activities.filter {
            // 覆盖安装、KeyStore 恢复或网关配置迁移后，本地 gatewayID 可能
            // 与旧 Activity 属性不同。Session ID 由主机生成且唯一，只要当前
            // 快照认识该 Session，也必须参与结束态与重复实例清理。
            $0.attributes.gatewayID == gatewayID
                || runningBySessionID[$0.attributes.sessionID] != nil
        }
        let newestRunningActivity = systemActivities
            .filter {
                $0.attributes.gatewayID == gatewayID
                    && $0.attributes.appInitiated == true && tracks(gatewayID, $0.attributes.sessionID)
                    && runningBySessionID[$0.attributes.sessionID] == true
                    && !$0.stateCompat.phase.isTerminal
            }
            .max { $0.stateCompat.updatedAt < $1.stateCompat.updatedAt }

        for activity in systemActivities {
            let activityKey = key(
                gatewayID: activity.attributes.gatewayID,
                sessionID: activity.attributes.sessionID
            )
            let sessionEnded = runningBySessionID[activity.attributes.sessionID] == false
            let duplicate = runningBySessionID[activity.attributes.sessionID] == true
                && activity.id != newestRunningActivity?.id
            let terminal = activity.stateCompat.phase.isTerminal

            // turn/end 的保留窗口内，不让会话快照提前结束系统实例。
            if deferredEndTokens[activityKey] != nil,
               activities[activityKey]?.id == activity.id { continue }
            if sessionEnded || duplicate || terminal {
                removeTracking(activityKey: activityKey, activityID: activity.id)
                dismissImmediately(activity)
            } else if activity.id == newestRunningActivity?.id {
                // ActivityKit 可能在 App 被系统终止后恢复 Activity。重新登记系统中
                // 的唯一有效实例，让后续进度和 turn/end 能继续更新同一张卡片。
                activities[activityKey] = activity
                latestStates[activityKey] = activity.stateCompat
                relocalizeIfNeeded(activityKey: activityKey, activity: activity)
            }
        }
    }

    /// 后台保活脉冲不改变业务状态，只延长当前实时活动的有效期。
    func refreshActiveActivities() {
        for (activityKey, activity) in activities where !endingSessionKeys.contains(activityKey) {
            var currentState = relocalized(latestStates[activityKey] ?? activity.stateCompat)
            guard !currentState.phase.isTerminal else { continue }
            currentState.updatedAt = .now
            enqueueUpdate(activityKey: activityKey, activity: activity, state: currentState)
        }
    }

    /// An activity restored after the app language changed still carries text resolved in the
    /// old language. Rebuild the phase-derived text and push it only when something changed.
    private func relocalizeIfNeeded(activityKey: String, activity: Activity<AgentActivityAttributes>) {
        guard !endingSessionKeys.contains(activityKey) else { return }
        let current = latestStates[activityKey] ?? activity.stateCompat
        guard !current.phase.isTerminal else { return }
        var next = relocalized(current)
        guard next != current else { return }
        next.updatedAt = .now
        enqueueUpdate(activityKey: activityKey, activity: activity, state: next)
    }

    /// Re-resolves labels and the status/detail text that depends only on the phase in the current
    /// language. Event-provided content (session title, command, step/tool details, host reason,
    /// question prompt) is preserved. The submitting phase's detail names the chosen outcome,
    /// which the state does not record, so it keeps its text until the next event.
    private func relocalized(_ state: AgentActivityAttributes.ContentState) -> AgentActivityAttributes.ContentState {
        var next = state
        next.labels = AgentActivityLabels.localized(phase: state.phase, executionFailed: false)
        switch state.phase {
        case .running:
            next.status = String(localized: "正在执行")
        case .awaitingChoice:
            next.status = String(localized: "需要选择")
            next.detail = String(localized: "请打开 App 完成选择")
        case .awaitingApproval:
            next.status = String(localized: "需要批准 · 仅限本次")
            next.secondaryDetail = String(localized: "仅授权本次操作")
        case .submittingApproval:
            next.status = String(localized: "正在提交决定")
            next.secondaryDetail = String(localized: "正在等待主机确认")
        case .approved:
            next.status = String(localized: "已允许本次操作")
            next.detail = String(localized: "批准已送达")
            next.secondaryDetail = String(localized: "等待 Agent 更新下一步")
        case .rejected:
            next.status = String(localized: "已拒绝本次操作")
            next.detail = String(localized: "本次命令未执行")
            next.secondaryDetail = String(localized: "决定已送达，等待 Agent 后续状态")
        case .failed, .completed:
            break
        }
        return next
    }

    private func upsert(
        gatewayID: String,
        sessionID: String,
        title: String,
        state: AgentActivityAttributes.ContentState
    ) {
        guard tracks(gatewayID, sessionID) else { return }
        var state = state
        state.sessionTitle = normalizedTitle(title) ?? state.sessionTitle
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        guard !endingSessionKeys.contains(activityKey) else { return }
        let currentState = latestStates[activityKey] ?? activities[activityKey]?.stateCompat
        guard AgentLiveActivityUpdatePolicy.allows(current: currentState, incoming: state) else { return }
        if rebuildingActivityKeys.contains(activityKey) {
            latestStates[activityKey] = state
            return
        }
        if let activity = activities[activityKey] {
            enqueueUpdate(activityKey: activityKey, activity: activity, state: state)
            return
        }

        // 进程被系统重建时，本地字典可能尚未登记 ActivityKit 已恢复的实例。
        // 复用系统中的同一活动，避免为同一 Session 再创建一张卡片，造成主岛
        // 空白、当前卡片被挤到副岛。
        let restoredMatches = Activity<AgentActivityAttributes>.activities
            .filter {
                key(
                    gatewayID: $0.attributes.gatewayID,
                    sessionID: $0.attributes.sessionID
                ) == activityKey && $0.attributes.appInitiated == true && !$0.stateCompat.phase.isTerminal
            }
            .sorted { $0.stateCompat.updatedAt > $1.stateCompat.updatedAt }
        if let restored = restoredMatches.first {
            activities[activityKey] = restored
            latestStates[activityKey] = restored.stateCompat
            for duplicate in restoredMatches.dropFirst() {
                dismissImmediately(duplicate)
            }
            enqueueUpdate(activityKey: activityKey, activity: restored, state: state)
            return
        }

        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        let attributes = AgentActivityAttributes(
            gatewayID: gatewayID,
            sessionID: sessionID,
            sessionTitle: title,
            startedAt: .now,
            appInitiated: true
        )
        // 先保存状态，避免每个后台 token 事件都重复调用 Activity.request。
        latestStates[activityKey] = state
        guard !state.phase.isTerminal else {
            pendingCreations[activityKey] = nil
            return
        }
        pendingCreations[activityKey] = attributes
        guard applicationState() == .active,
              !failedCreationKeys.contains(activityKey) else { return }
        if rebuildSystemActivitiesIfNeeded(
            attributes: attributes,
            activityKey: activityKey,
            state: state,
            maximumAllowedCount: 0
        ) {
            return
        }
        dismissOtherActivities(except: activityKey)
        do {
            let activity = try requestActivity(
                attributes,
                state,
                Date().addingTimeInterval(staleInterval)
            )
            activities[activityKey] = activity
            latestStates[activityKey] = state
            pendingCreations[activityKey] = nil
            failedCreationKeys.remove(activityKey)
        } catch {
            failedCreationKeys.insert(activityKey)
#if DEBUG
            appPrint("[AgentLiveActivity] Failed to create the Live Activity: \(error.localizedDescription)")
#endif
        }
    }

    private func updateExisting(
        gatewayID: String,
        sessionID: String,
        fallbackTitle: String,
        state: AgentActivityAttributes.ContentState,
        preservesCommand: Bool = false
    ) {
        let activityKey = key(gatewayID: gatewayID, sessionID: sessionID)
        if let activity = activities[activityKey] {
            var merged = state
            let current = latestStates[activityKey] ?? activity.stateCompat
            merged.sessionTitle = normalizedTitle(fallbackTitle) ?? current.sessionTitle
            merged.sourceLabel = merged.sourceLabel ?? current.sourceLabel
            if preservesCommand { merged.command = merged.command ?? current.command }
            enqueueUpdate(activityKey: activityKey, activity: activity, state: merged)
        } else {
            upsert(gatewayID: gatewayID, sessionID: sessionID, title: fallbackTitle, state: state)
        }
    }

    private func enqueueUpdate(
        activityKey: String,
        activity: Activity<AgentActivityAttributes>,
        state: AgentActivityAttributes.ContentState
    ) {
        guard tracks(activity.attributes.gatewayID, activity.attributes.sessionID),
              !endingSessionKeys.contains(activityKey) else { return }
        if rebuildSystemActivitiesIfNeeded(
            attributes: activity.attributes,
            activityKey: activityKey,
            state: state,
            maximumAllowedCount: 1
        ) {
            return
        }
        let previousState = latestStates[activityKey] ?? activity.stateCompat
        let shouldAlert = AgentLiveActivityAlertPolicy.shouldAlert(
            current: previousState,
            incoming: state
        )
        latestStates[activityKey] = state

        if state.phase == .running {
            pendingRunningStates[activityKey] = state
            startRunningUpdateWorkerIfNeeded(activityKey: activityKey, activity: activity)
            return
        }

        let runningWorker = cancelRunningUpdate(activityKey: activityKey)
        enqueue(activityKey: activityKey) {
            if let runningWorker { await runningWorker.value }
            await activity.updateCompat(
                state: state,
                staleDate: state.phase.isTerminal ? nil : Date().addingTimeInterval(self.staleInterval),
                alertConfiguration: self.alertConfiguration(for: state, shouldAlert: shouldAlert)
            )
        }
    }

    private func alertConfiguration(
        for state: AgentActivityAttributes.ContentState,
        shouldAlert: Bool
    ) -> AlertConfiguration? {
        guard shouldAlert else { return nil }
        switch state.phase {
        case .awaitingApproval:
            return AlertConfiguration(
                title: Self.resolvedAlertText(String(localized: "需要审批")),
                body: Self.resolvedAlertText(String(localized: "Agent 请求批准本次操作")),
                sound: .default
            )
        case .awaitingChoice:
            return AlertConfiguration(
                title: Self.resolvedAlertText(String(localized: "需要选择")),
                body: Self.resolvedAlertText(String(localized: "Agent 正在等待你的回答")),
                sound: .default
            )
        case .running, .submittingApproval, .approved, .rejected, .failed, .completed:
            return nil
        }
    }

    /// The system presents the alert, so hand it text already resolved in the app language
    /// rather than a key it would re-localize with the device language.
    private static func resolvedAlertText(_ text: String) -> LocalizedStringResource {
        LocalizedStringResource(String.LocalizationValue(text))
    }

    private func normalizedTitle(_ title: String?) -> String? {
        guard let normalized = title?.trimmingCharacters(in: .whitespacesAndNewlines),
              !normalized.isEmpty else { return nil }
        return normalized
    }

    /// 高频执行轨迹采用 latest-wins：每个窗口只向 ActivityKit 提交最新状态，
    /// 防止几十个工具事件形成长队列后，灵动岛一直显示数分钟前的步骤。
    private func startRunningUpdateWorkerIfNeeded(
        activityKey: String,
        activity: Activity<AgentActivityAttributes>
    ) {
        guard updateWorkers[activityKey] == nil else { return }
        let token = UUID()
        updateWorkerTokens[activityKey] = token
        updateWorkers[activityKey] = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                if self.updateWorkerTokens[activityKey] == token {
                    self.updateWorkers[activityKey] = nil
                    self.updateWorkerTokens[activityKey] = nil
                }
            }

            while !Task.isCancelled {
                do {
                    try await Task.sleep(for: self.updateCoalescingDelay)
                } catch {
                    return
                }
                guard !Task.isCancelled,
                      !self.endingSessionKeys.contains(activityKey),
                      let state = self.pendingRunningStates.removeValue(forKey: activityKey) else {
                    return
                }

                // 审批等关键状态必须先完成，之后才允许新的运行状态覆盖它。
                if let criticalOperation = self.operationTails[activityKey] {
                    await criticalOperation.value
                }
                guard !Task.isCancelled, !self.endingSessionKeys.contains(activityKey) else { return }
                await activity.updateCompat(
                    state: state,
                    staleDate: Date().addingTimeInterval(self.staleInterval)
                )

                if self.pendingRunningStates[activityKey] == nil { return }
            }
        }
    }

    @discardableResult
    private func cancelRunningUpdate(activityKey: String) -> Task<Void, Never>? {
        pendingRunningStates[activityKey] = nil
        updateWorkerTokens[activityKey] = nil
        let worker = updateWorkers.removeValue(forKey: activityKey)
        worker?.cancel()
        return worker
    }

    private func enqueue(
        activityKey: String,
        operation: @escaping @MainActor () async -> Void
    ) {
        let previous = operationTails[activityKey]
        operationTails[activityKey] = Task { @MainActor in
            if let previous { await previous.value }
            await operation()
        }
    }

    /// Only one Agent session owns the Dynamic Island at a time. Dismissing
    /// superseded activities also prevents iOS from switching the current one
    /// to the small secondary island and leaving an obsolete main island blank.
    private func dismissOtherActivities(except activityKey: String) {
        for key in Array(pendingCreations.keys) where key != activityKey {
            pendingCreations[key] = nil
            latestStates[key] = nil
            failedCreationKeys.remove(key)
        }
        let activeKeys = activities.keys.filter { $0 != activityKey }
        for key in activeKeys {
            guard let activity = activities.removeValue(forKey: key) else { continue }
            cancelRunningUpdate(activityKey: key)
            deferredEndTasks.removeValue(forKey: key)?.cancel()
            deferredEndTokens[key] = nil
            latestStates[key] = nil
            operationTails[key] = nil
            endingSessionKeys.remove(key)
            dismissImmediately(activity)
        }

        let endedKeys = recentlyEndedActivities.keys.filter { $0 != activityKey }
        for key in endedKeys {
            dismissRecentlyEndedActivity(activityKey: key)
        }

        // 进程恢复时，ActivityKit 可能还持有未进入本地字典的旧实例。
        // 创建新活动前一并清理，避免旧实例占据主岛而新实例被挤到副岛。
        for activity in Activity<AgentActivityAttributes>.activities {
            let systemKey = key(
                gatewayID: activity.attributes.gatewayID,
                sessionID: activity.attributes.sessionID
            )
            guard systemKey != activityKey else { continue }
            removeTracking(activityKey: systemKey, activityID: activity.id)
            dismissImmediately(activity)
        }
    }

    /// 同时存在多个 DshMobile Activity 时，仅结束竞争实例仍可能让系统保留一个
    /// 无法渲染的黑色主岛。这里先结束全部旧实例，等待 ActivityKit 确认结束，
    /// 再用最新状态创建唯一的新实例，让系统重新计算主岛归属。
    @discardableResult
    private func rebuildSystemActivitiesIfNeeded(
        attributes: AgentActivityAttributes,
        activityKey: String,
        state: AgentActivityAttributes.ContentState,
        maximumAllowedCount: Int
    ) -> Bool {
        let systemActivities = Activity<AgentActivityAttributes>.activities
        guard systemActivities.count > maximumAllowedCount,
              applicationState() == .active else { return false }

#if DEBUG
        appPrint("[AgentLiveActivity] Found \(systemActivities.count) Live Activities; rebuilding a single instance")
#endif
        latestStates[activityKey] = state
        pendingCreations[activityKey] = attributes
        guard rebuildingActivityKeys.insert(activityKey).inserted else { return true }

        for key in Array(activities.keys) {
            deferredEndTasks.removeValue(forKey: key)?.cancel()
            deferredEndTokens[key] = nil
            cancelRunningUpdate(activityKey: key)
            operationTails[key] = nil
        }
        activities.removeAll()
        for key in Array(latestStates.keys) where key != activityKey {
            latestStates[key] = nil
        }

        Task { @MainActor [weak self] in
            guard let self else { return }
            for activity in systemActivities {
                self.dismissingActivityIDs.insert(activity.id)
                await activity.endCompat(state: nil, dismissalPolicy: .immediate)
                self.dismissingActivityIDs.remove(activity.id)
            }

            guard self.tracks(attributes.gatewayID, attributes.sessionID),
                  !self.endingSessionKeys.contains(activityKey),
                  let latestState = self.latestStates[activityKey],
                  !latestState.phase.isTerminal,
                  ActivityAuthorizationInfo().areActivitiesEnabled else {
                self.rebuildingActivityKeys.remove(activityKey)
                return
            }

            // end 是异步操作，等待期间 App 可能已经进入后台。
            guard self.applicationState() == .active else {
                self.rebuildingActivityKeys.remove(activityKey)
                return
            }
            do {
                let replacement = try self.requestActivity(
                    attributes,
                    latestState,
                    Date().addingTimeInterval(self.staleInterval)
                )
                self.activities[activityKey] = replacement
                self.pendingCreations[activityKey] = nil
                self.failedCreationKeys.remove(activityKey)
#if DEBUG
                appPrint("[AgentLiveActivity] Live Activity rebuilt id=\(replacement.id)")
#endif
            } catch {
                self.failedCreationKeys.insert(activityKey)
#if DEBUG
                appPrint("[AgentLiveActivity] Failed to rebuild the duplicate Live Activity: \(error.localizedDescription)")
#endif
            }
            self.rebuildingActivityKeys.remove(activityKey)
        }
        return true
    }

    private func dismissImmediately(_ activity: Activity<AgentActivityAttributes>) {
        guard dismissingActivityIDs.insert(activity.id).inserted else { return }
        Task { @MainActor [weak self] in
            await activity.endCompat(state: nil, dismissalPolicy: .immediate)
            self?.dismissingActivityIDs.remove(activity.id)
        }
    }

    private func removeTracking(activityKey: String, activityID: String) {
        if activities[activityKey]?.id == activityID {
            deferredEndTasks.removeValue(forKey: activityKey)?.cancel()
            deferredEndTokens[activityKey] = nil
            activities[activityKey] = nil
            latestStates[activityKey] = nil
            cancelRunningUpdate(activityKey: activityKey)
            operationTails[activityKey] = nil
            endingSessionKeys.remove(activityKey)
        }
        if recentlyEndedActivities[activityKey]?.id == activityID {
            recentlyEndedActivities[activityKey] = nil
            recentlyEndedCleanupTasks.removeValue(forKey: activityKey)?.cancel()
        }
    }

    private func dismissRecentlyEndedActivity(activityKey: String) {
        recentlyEndedCleanupTasks.removeValue(forKey: activityKey)?.cancel()
        guard let activity = recentlyEndedActivities.removeValue(forKey: activityKey) else { return }
        dismissImmediately(activity)
    }

    private func state(
        phase: AgentActivityPhase,
        status: String,
        detail: String? = nil,
        secondaryDetail: String? = nil,
        sourceLabel: String? = nil,
        command: String? = nil,
        rpcID: String? = nil,
        approvalID: String? = nil,
        toolName: String? = nil,
        stepKind: AgentActivityStepKind? = nil,
        executionFailed: Bool = false
    ) -> AgentActivityAttributes.ContentState {
        AgentActivityAttributes.ContentState(
            phase: phase,
            status: status,
            detail: detail,
            secondaryDetail: secondaryDetail,
            sourceLabel: sourceLabel,
            command: command,
            rpcID: rpcID,
            approvalID: approvalID,
            toolName: toolName,
            stepKind: stepKind,
            updatedAt: .now,
            labels: AgentActivityLabels.localized(phase: phase, executionFailed: executionFailed)
        )
    }

    private func key(gatewayID: String, sessionID: String) -> String {
        "\(gatewayID)::\(sessionID)"
    }
}

/// 审批状态优先于同一工具调用随后到达的普通执行轨迹。
/// Gateway 会先发送 approval/requested，随后仍可能补发一次 tool/command 进度；
/// 后者不能把灵动岛从“等待审批”改回“正在执行”。
enum AgentLiveActivityUpdatePolicy {
    static func allows(
        current: AgentActivityAttributes.ContentState?,
        incoming: AgentActivityAttributes.ContentState
    ) -> Bool {
        guard incoming.phase == .running, let current else { return true }
        switch current.phase {
        case .awaitingChoice, .awaitingApproval, .submittingApproval:
            return false
        case .failed:
            // 带 rpcID 的失败是“审批结果未确认”，必须保留检查入口。
            return current.rpcID == nil
        case .running, .approved, .rejected, .completed:
            return true
        }
    }
}

/// 只有首次进入某个需要用户处理的请求时才触发系统提醒。
/// 同一 RPC 的重放、命令补全、标题刷新和保活更新只刷新卡片内容，
/// 避免 ActivityKit 将每次内容更新都显示成一条新的灵动岛通知。
enum AgentLiveActivityAlertPolicy {
    static func shouldAlert(
        current: AgentActivityAttributes.ContentState?,
        incoming: AgentActivityAttributes.ContentState
    ) -> Bool {
        switch incoming.phase {
        case .awaitingApproval, .awaitingChoice:
            return current?.phase != incoming.phase || current?.rpcID != incoming.rpcID
        case .running, .submittingApproval, .approved, .rejected, .failed, .completed:
            return false
        }
    }
}

// MARK: - ActivityKit iOS 16.1 兼容层
//
// `ActivityContent` / `activity.content` / `update(_:alertConfiguration:)` /
// `end(_:dismissalPolicy:)` 均为 iOS 16.2 起可用；iOS 16.1 走 contentState 版 API。

private extension Activity where Attributes == AgentActivityAttributes {
    static func requestCompat(
        attributes: AgentActivityAttributes,
        state: AgentActivityAttributes.ContentState,
        staleDate: Date?
    ) throws -> Activity<AgentActivityAttributes> {
        let pushType: PushType? = PushPilot.available ? .token : nil
        if #available(iOS 16.2, *) {
            return try request(
                attributes: attributes,
                content: ActivityContent(state: state, staleDate: staleDate),
                pushType: pushType
            )
        }
        return try request(attributes: attributes, contentState: state, pushType: pushType)
    }

    var stateCompat: AgentActivityAttributes.ContentState {
        if #available(iOS 16.2, *) {
            return content.state
        }
        return contentState
    }

    func updateCompat(
        state: AgentActivityAttributes.ContentState,
        staleDate: Date? = nil,
        alertConfiguration: AlertConfiguration? = nil
    ) async {
        if #available(iOS 16.2, *) {
            await update(
                ActivityContent(state: state, staleDate: staleDate),
                alertConfiguration: alertConfiguration
            )
        } else {
            await update(using: state)
        }
    }

    func endCompat(
        state: AgentActivityAttributes.ContentState?,
        dismissalPolicy: ActivityUIDismissalPolicy = .default
    ) async {
        if #available(iOS 16.2, *) {
            let content = state.map { ActivityContent(state: $0, staleDate: nil) }
            await end(content, dismissalPolicy: dismissalPolicy)
        } else {
            await end(using: state ?? contentState, dismissalPolicy: dismissalPolicy)
        }
    }
}

extension AgentActivityLabels {
    /// Builds every widget chrome string for `phase` in the app language.
    /// `executionFailed` separates a failed run from a failed approval submission in the compact badge.
    static func localized(phase: AgentActivityPhase, executionFailed: Bool) -> AgentActivityLabels {
        let badge: String
        let compactBadge: String
        let defaultTitle: String
        let defaultDetail: String
        switch phase {
        case .running:
            badge = String(localized: "activity.badge.running", defaultValue: "执行中")
            compactBadge = ""
            defaultTitle = String(localized: "Agent 正在处理")
            defaultDetail = String(localized: "正在等待下一步")
        case .awaitingChoice:
            badge = String(localized: "activity.badge.choice", defaultValue: "待选择")
            compactBadge = badge
            defaultTitle = String(localized: "请打开 App 完成选择")
            defaultDetail = String(localized: "Agent 正在等待你的回答")
        case .awaitingApproval:
            badge = String(localized: "activity.badge.approval", defaultValue: "待审批")
            compactBadge = badge
            defaultTitle = String(localized: "等待操作")
            defaultDetail = String(localized: "仅授权本次操作")
        case .submittingApproval:
            badge = String(localized: "activity.badge.submitting", defaultValue: "提交中")
            compactBadge = badge
            defaultTitle = String(localized: "等待操作")
            defaultDetail = String(localized: "仅授权本次操作")
        case .approved:
            badge = String(localized: "activity.badge.allowed", defaultValue: "已允许")
            compactBadge = badge
            defaultTitle = String(localized: "批准已送达")
            defaultDetail = String(localized: "等待 Agent 更新下一步")
        case .rejected:
            badge = String(localized: "activity.badge.denied", defaultValue: "已拒绝")
            compactBadge = badge
            defaultTitle = String(localized: "本次命令未执行")
            defaultDetail = String(localized: "决定已送达，等待 Agent 后续状态")
        case .failed:
            badge = String(localized: "activity.badge.failed", defaultValue: "失败")
            compactBadge = executionFailed ? badge : String(localized: "activity.badge.unconfirmed", defaultValue: "待确认")
            defaultTitle = String(localized: "执行未完成")
            defaultDetail = String(localized: "打开 App 查看详情")
        case .completed:
            badge = String(localized: "activity.badge.done", defaultValue: "已完成")
            compactBadge = badge
            defaultTitle = String(localized: "任务已完成")
            defaultDetail = String(localized: "Agent 已完成本次任务")
        }
        return AgentActivityLabels(
            details: String(localized: "详情"),
            viewDetails: String(localized: "查看详情"),
            viewSession: String(localized: "查看会话"),
            checkResult: String(localized: "检查结果"),
            handleInApp: String(localized: "在 App 内处理审批"),
            reject: String(localized: "拒绝"),
            allowOnce: String(localized: "允许一次"),
            awaitingOperationDetail: String(localized: "等待操作详情"),
            awaitingHostConfirmation: String(localized: "正在等待主机确认"),
            staleBadge: String(localized: "activity.badge.stale", defaultValue: "待同步"),
            staleTitle: String(localized: "打开 App 获取最新进度"),
            badge: badge,
            compactBadge: compactBadge,
            defaultTitle: defaultTitle,
            defaultDetail: defaultDetail
        )
    }
}
