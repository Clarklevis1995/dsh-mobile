import Combine
import DeepSeekHarnessShared
import Foundation
import UIKit
import UserNotifications

struct AgentNotificationSessionRoute: Equatable {
    let gatewayID: String
    let sessionID: String
    var isBot = false

    static func fromNotification(_ info: [AnyHashable: Any]) -> Self? {
        guard let gatewayID = info["gatewayID"] as? String, !gatewayID.isEmpty,
              let sessionID = info["sessionID"] as? String, !sessionID.isEmpty else { return nil }
        return Self(gatewayID: gatewayID, sessionID: sessionID, isBot: info["isBot"] as? Bool == true)
    }

    static func parseDeepLink(_ url: URL, profiles: [GatewayProfile], activeGatewayID: String) -> Self? {
        guard url.scheme == "dshmobile", url.host == "session",
              let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let sessionID = components.queryItems?.first(where: { $0.name == "id" })?.value else { return nil }
        let gatewayID: String
        if let localGateway = components.queryItems?.first(where: { $0.name == "gateway" }) {
            // 旧参数优先，仍只允许打开当前主机；无效时不回退到网关身份。
            guard localGateway.value == activeGatewayID else { return nil }
            gatewayID = activeGatewayID
        } else {
            guard let identity = components.queryItems?.first(where: { $0.name == "gatewayId" })?.value,
                  let profile = profiles.first(where: { $0.gatewayId?.lowercased() == identity.lowercased() }) else { return nil }
            gatewayID = profile.id
        }
        return Self(gatewayID: gatewayID, sessionID: sessionID)
    }
}

/// 已配对网关自动协商沙盒推送。令牌不写入日志、偏好设置或聊天缓存。
enum PushPilot {
    static var available: Bool { SignedPushEnvironment.current != nil }
    #if DEBUG
    // 可选的开发联调限制。日常使用无需选择主机或手工配置设备 ID。
    static let restrictedHost = ProcessInfo.processInfo.environment["DSH_APNS_GATEWAY_ID"]?.lowercased()
    #else
    static let restrictedHost: String? = nil
    #endif

    static func permits(_ gatewayID: String?) -> Bool {
        guard available, let gatewayID, UUID(uuidString: gatewayID) != nil else { return false }
        return restrictedHost == nil || restrictedHost == gatewayID.lowercased()
    }

    static func hex(_ token: Data) -> String {
        token.map { String(format: "%02x", $0) }.joined()
    }
}

struct PushActivityToken: Equatable {
    let profileID: String
    let sessionID: String
    let token: String
}

/// 将需要用户关注的 Agent 状态转换为系统本地通知。
/// 事件标识会持久化并限制数量，避免网关重连或事件重放时重复提醒。
@MainActor
final class AgentUserNotificationManager: NSObject, ObservableObject, @preconcurrency UNUserNotificationCenterDelegate {
    static let shared = AgentUserNotificationManager()

    private let center = UNUserNotificationCenter.current()
    private let defaultsKey = "agentUserNotification.recentIdentifiers"
    private let maximumRememberedIdentifierCount = 256
    private let defaults: UserDefaults
    private let isInBackground: () -> Bool
    private let scheduleNotification: (UNNotificationRequest) -> Void
    private var recentIdentifiers: [String]
    private var recentIdentifierSet: Set<String>
    @Published private(set) var pendingSessionRoute: AgentNotificationSessionRoute?

    init(
        defaults: UserDefaults = .standard,
        isInBackground: @escaping () -> Bool = { UIApplication.shared.applicationState == .background },
        scheduleNotification: ((UNNotificationRequest) -> Void)? = nil
    ) {
        self.defaults = defaults
        let policy = AgentNotificationPolicy.shared
        self.allSessions = defaults.object(forKey: policy.allSessionsKey) as? Bool ?? policy.defaultAllSessions
        self.isInBackground = isInBackground
        self.scheduleNotification = scheduleNotification ?? { UNUserNotificationCenter.current().add($0) }
        let identifiers = defaults.stringArray(forKey: defaultsKey) ?? []
        recentIdentifiers = identifiers
        recentIdentifierSet = Set(identifiers)
        super.init()
        if scheduleNotification == nil { center.delegate = self }
    }

    var notificationsEnabled: Bool {
        defaults.object(forKey: AgentNotificationPolicy.shared.masterKey) as? Bool ?? true
    }

    var localNotificationsEnabled: Bool {
        let policy = AgentNotificationPolicy.shared
        return notificationsEnabled && (defaults.object(forKey: policy.preferenceKey) as? Bool ?? policy.defaultEnabled)
    }

    @Published var allSessions: Bool {
        didSet { defaults.set(allSessions, forKey: AgentNotificationPolicy.shared.allSessionsKey) }
    }

    private(set) var authorizationDenied = false
    @Published private(set) var deviceToken: String?
    @Published var activityToken: PushActivityToken?

    @Published private(set) var receivedTestID: String?

    func registered(_ token: Data?) {
        guard notificationsEnabled else { deviceToken = nil; return }
        guard PushPilot.available else { return }
        deviceToken = token.map(PushPilot.hex)
        if token != nil { LocalAppLog.shared.write("INFO APNs registration succeeded") }
    }

    func setEnabled(_ enabled: Bool) {
        defaults.set(enabled, forKey: AgentNotificationPolicy.shared.masterKey)
        if !enabled {
            deviceToken = nil
            if PushPilot.available { UIApplication.shared.unregisterForRemoteNotifications() }
        }
    }

    func refreshRegistration() async {
        guard notificationsEnabled else { deviceToken = nil; return }
        guard PushPilot.available else { return }
        switch await center.notificationSettings().authorizationStatus {
        case .authorized, .provisional, .ephemeral:
            authorizationDenied = false
            guard notificationsEnabled, deviceToken == nil else { return }
            UIApplication.shared.registerForRemoteNotifications()
        case .denied:
            authorizationDenied = true
            registered(nil)
        default: break
        }
    }

    func requestAuthorizationIfNeeded() async {
        guard notificationsEnabled else { return }
        let settings = await center.notificationSettings()
        if settings.authorizationStatus == .notDetermined {
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
        }
        await refreshRegistration()
    }

    /// 只有系统回调中匹配本次请求的远程通知才能标为送达。
    func sendTest(via gateway: GatewayClient) async -> String {
        guard PushPilot.available else { return String(localized: "此版本暂未接入 APNs，请使用沙盒调试版。") }
        guard notificationsEnabled else { return String(localized: "请先启用通知。") }
        guard gateway.state.isConnected else { return String(localized: "请先连接已配对的网关。") }
        guard gateway.supportsPushTest else { return String(localized: "当前连接不支持测试推送。请检查网关版本和推送服务配置，然后重新连接。") }
        guard gateway.securePushTransport else { return String(localized: "无法安全发送推送令牌。请检查局域网推送密钥和网关版本，或改用 WSS。") }
        guard gateway.permitsPushRegistration else { return String(localized: "当前主机与配置的推送网关不匹配。") }
        await requestAuthorizationIfNeeded()
        let status = await center.notificationSettings().authorizationStatus
        guard [.authorized, .provisional, .ephemeral].contains(status) else {
            return String(localized: "请在系统设置中允许通知。")
        }
        for _ in 0..<60 where deviceToken == nil && notificationsEnabled && !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(100))
        }
        let id = UUID().uuidString.lowercased()
        guard !Task.isCancelled, notificationsEnabled, gateway.permitsPushRegistration, gateway.supportsPushTest,
              deviceToken != nil, let payload = GatewayPush.shared.testRequest(requestId: id),
              gateway.sendPush(payload) else {
            return String(localized: "未能登记推送令牌，请检查连接后重试。")
        }
        var accepted = false
        for _ in 0..<130 {
            if receivedTestID == id { return String(localized: "已收到 APNs 测试通知。") }
            if Task.isCancelled || !notificationsEnabled { return "" }
            if let result = gateway.pushTestResult, result.id == id {
                switch result.code {
                case "accepted": accepted = true
                case "rate-limited": return String(localized: "发送过于频繁，请在 10 秒后重试。")
                case "expired":
                    registered(nil)
                    return String(localized: "推送令牌已过期，请重试。")
                default: return String(localized: "推送服务未能发送通知，请检查网关配置。")
                }
            }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return accepted ? String(localized: "Apple 已受理，请查看通知中心。") : String(localized: "未收到网关确认，请检查连接后重试。")
    }

    func notifyApprovalRequired(
        gatewayID: String,
        requestID: String,
        sessionID: String,
        selectedSessionID: String? = nil,
        sessionTitle: String,
        detail: String?
    ) {
        guard AgentNotificationPolicy.shared.includesSession(
            allSessions: allSessions, selected: selectedSessionID, eventSession: sessionID
        ) else { return }
        let normalizedDetail = detail?.trimmingCharacters(in: .whitespacesAndNewlines)
        scheduleOnce(
            identifier: "agent.approval.\(gatewayID).\(requestID)",
            threadIdentifier: "agent.session.\(gatewayID).\(sessionID)",
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: String(localized: "agent.notification.approval.title", defaultValue: "需要审批"),
            body: normalizedDetail?.isEmpty == false
                ? String(
                    localized: "agent.notification.approval.body",
                    defaultValue: "\(sessionTitle)：\(normalizedDetail!)"
                )
                : String(
                    localized: "agent.notification.approval.body.generic",
                    defaultValue: "\(sessionTitle)：Agent 请求批准本次操作"
                ),
            requiresResponse: true
        )
    }

    func notifyExecutionEnded(
        gatewayID: String,
        eventID: String,
        sessionID: String,
        selectedSessionID: String? = nil,
        sessionTitle: String,
        failed: Bool
    ) {
        guard AgentNotificationPolicy.shared.includesSession(
            allSessions: allSessions, selected: selectedSessionID, eventSession: sessionID
        ) else { return }
        scheduleOnce(
            identifier: "agent.execution-ended.\(gatewayID).\(eventID)",
            threadIdentifier: "agent.session.\(gatewayID).\(sessionID)",
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: failed
                ? String(localized: "agent.notification.execution.failed.title", defaultValue: "执行失败")
                : String(localized: "agent.notification.execution.completed.title", defaultValue: "执行完成"),
            body: failed
                ? String(
                    localized: "agent.notification.execution.failed.body",
                    defaultValue: "\(sessionTitle)：打开 App 查看执行结果"
                )
                : String(
                    localized: "agent.notification.execution.completed.body",
                    defaultValue: "\(sessionTitle)：Agent 已完成本次任务"
                )
        )
    }

    func notifyQuestionRequired(
        gatewayID: String,
        requestID: String,
        sessionID: String,
        selectedSessionID: String? = nil,
        sessionTitle: String,
        prompt: String?
    ) {
        guard AgentNotificationPolicy.shared.includesSession(
            allSessions: allSessions, selected: selectedSessionID, eventSession: sessionID
        ) else { return }
        let normalizedPrompt = prompt?.trimmingCharacters(in: .whitespacesAndNewlines)
        scheduleOnce(
            identifier: "agent.question.\(gatewayID).\(requestID)",
            threadIdentifier: "agent.session.\(gatewayID).\(sessionID)",
            gatewayID: gatewayID,
            sessionID: sessionID,
            title: String(localized: "agent.notification.question.title", defaultValue: "需要回答"),
            body: normalizedPrompt?.isEmpty == false
                ? String(
                    localized: "agent.notification.question.body",
                    defaultValue: "\(sessionTitle)：\(normalizedPrompt!)"
                )
                : String(
                    localized: "agent.notification.question.body.generic",
                    defaultValue: "\(sessionTitle)：Agent 正在等待你的回答或选择"
                ),
            requiresResponse: true
        )
    }

    func notifyBot(gatewayID: String, event: BotNotification) {
        let name = event.chatName.isEmpty ? "DS Bot" : event.chatName
        let title: String
        switch event.kind {
        case "approval": title = String(localized: "agent.notification.approval.title", defaultValue: "需要审批")
        case "question", "view": title = String(localized: "agent.notification.question.title", defaultValue: "需要回答")
        case "done": title = String(localized: "agent.notification.execution.completed.title", defaultValue: "执行完成")
        default: title = String(localized: "bot.notification.message.title", defaultValue: "新消息")
        }
        scheduleOnce(
            identifier: "bot.\(gatewayID).\(event.id)",
            threadIdentifier: "bot.chat.\(gatewayID).\(event.chatId)",
            gatewayID: gatewayID, sessionID: event.chatId, title: title,
            body: event.text.isEmpty ? name : String(localized: "agent.notification.question.body", defaultValue: "\(name)：\(event.text)"),
            requiresResponse: event.requiresResponse, isBot: true
        )
    }

    private func scheduleOnce(
        identifier: String,
        threadIdentifier: String,
        gatewayID: String,
        sessionID: String,
        title: String,
        body: String,
        requiresResponse: Bool = false,
        isBot: Bool = false
    ) {
        let action = AgentNotificationPolicy.shared.localAction(
            enabled: localNotificationsEnabled, inBackground: isInBackground(), requiresResponse: requiresResponse
        )
        guard action != .skip else { return }
        guard recentIdentifierSet.insert(identifier).inserted else { return }
        recentIdentifiers.append(identifier)
        if recentIdentifiers.count > maximumRememberedIdentifierCount {
            let overflow = recentIdentifiers.count - maximumRememberedIdentifierCount
            let removed = recentIdentifiers.prefix(overflow)
            recentIdentifiers.removeFirst(overflow)
            recentIdentifierSet.subtract(removed)
        }
        defaults.set(recentIdentifiers, forKey: defaultsKey)

        // 前台执行结果已在会话界面展示，记录标识以免重连后补弹旧结果。
        guard action == .notify else { return }

        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.threadIdentifier = threadIdentifier
        content.userInfo = ["gatewayID": gatewayID, "sessionID": sessionID]
        if isBot { content.userInfo["isBot"] = true }
        scheduleNotification(UNNotificationRequest(identifier: identifier, content: content, trigger: nil))
    }

    func requestSessionRoute(_ route: AgentNotificationSessionRoute) {
        pendingSessionRoute = route
    }

    func clearPendingSessionRoute(_ route: AgentNotificationSessionRoute) {
        if pendingSessionRoute == route { pendingSessionRoute = nil }
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        if receiveTest(response.notification) { return }
        guard response.actionIdentifier == UNNotificationDefaultActionIdentifier,
              let route = AgentNotificationSessionRoute.fromNotification(response.notification.request.content.userInfo) else { return }
        requestSessionRoute(route)
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        guard notificationsEnabled, receiveTest(notification) else { return [] }
        return [.banner, .list, .sound]
    }

    private func receiveTest(_ notification: UNNotification) -> Bool {
        guard notification.request.trigger is UNPushNotificationTrigger,
              let id = notification.request.content.userInfo["pushTestID"] as? String,
              UUID(uuidString: id) != nil else { return false }
        receivedTestID = id
        return true
    }
}
