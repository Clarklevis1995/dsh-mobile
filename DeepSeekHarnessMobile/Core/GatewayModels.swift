import Foundation
import ImageIO
import DeepSeekHarnessShared

@inline(__always)
func gatewayApprovalTrace(_ message: @autoclosure () -> String) {
#if DEBUG
    appPrint("[DshApproval] \(message())")
#endif
}

enum JSONValue: Codable, Hashable, Sendable {
    case string(String), number(Double), bool(Bool), object([String: JSONValue]), array([JSONValue]), null

    init(from decoder: Decoder) throws {
        // 先确定容器形状，避免 try? 吞掉对象内部的真实解码错误。
        if let object = try? decoder.container(keyedBy: JSONCodingKey.self) {
            var result: [String: JSONValue] = [:]
            for key in object.allKeys { result[key.stringValue] = try object.decode(JSONValue.self, forKey: key) }
            self = .object(result)
            return
        }
        if var array = try? decoder.unkeyedContainer() {
            var result: [JSONValue] = []
            while !array.isAtEnd { result.append(try array.decode(JSONValue.self)) }
            self = .array(result)
            return
        }
        let value = try decoder.singleValueContainer()
        if value.decodeNil() { self = .null }
        else if let decoded = try? value.decode(Bool.self) { self = .bool(decoded) }
        else if let decoded = try? value.decode(Double.self) { self = .number(decoded) }
        else { self = .string(try value.decode(String.self)) }
    }

    private struct JSONCodingKey: CodingKey {
        let stringValue: String
        var intValue: Int? { nil }
        init?(stringValue: String) { self.stringValue = stringValue }
        init?(intValue: Int) { return nil }
    }

    func encode(to encoder: Encoder) throws {
        var value = encoder.singleValueContainer()
        switch self {
        case .string(let item): try value.encode(item)
        case .number(let item): try value.encode(item)
        case .bool(let item): try value.encode(item)
        case .object(let item): try value.encode(item)
        case .array(let item): try value.encode(item)
        case .null: try value.encodeNil()
        }
    }

    var foundationValue: Any {
        switch self {
        case .string(let v): return v
        case .number(let v): return v
        case .bool(let v): return v
        case .object(let v): return v.mapValues { $0.foundationValue }
        case .array(let v): return v.map { $0.foundationValue }
        case .null: return NSNull()
        }
    }

    var displayText: String {
        guard let data = try? JSONEncoder.pretty.encode(self) else { return "" }
        return String(decoding: data, as: UTF8.self)
    }

    /// Pretty JSON for tool payloads. Some providers deliver tool arguments as
    /// a JSON string instead of an object, so unwrap and format that shape too.
    var jsonDisplayText: String {
        if case .string(let value) = self,
           let data = value.data(using: .utf8),
           let object = try? JSONSerialization.jsonObject(with: data),
           JSONSerialization.isValidJSONObject(object),
           let formatted = try? JSONSerialization.data(withJSONObject: object, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]) {
            return String(decoding: formatted, as: UTF8.self)
        }
        return displayText
    }

    /// 将供应商以 JSON 字符串承载的 tool arguments 规范化为真正的 JSON 值。
    var normalizedValue: JSONValue {
        guard case .string(let value) = self,
              let data = value.data(using: .utf8),
              let decoded = try? JSONDecoder().decode(JSONValue.self, from: data) else {
            return self
        }
        return decoded
    }

    var objectValue: [String: JSONValue]? { if case .object(let value) = self { value } else { nil } }
    var arrayValue: [JSONValue]? { if case .array(let value) = self { value } else { nil } }
    var stringValue: String? { if case .string(let value) = self { value } else { nil } }
    var doubleValue: Double? { if case .number(let value) = self { value } else { nil } }
    var boolValue: Bool? { if case .bool(let value) = self { value } else { nil } }

    subscript(key: String) -> JSONValue? { objectValue?[key] }

    func decode<T: Decodable>(_ type: T.Type) -> T? {
        guard let data = try? JSONEncoder().encode(self) else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }
}

@propertyWrapper
struct GatewayEventSource: Codable, Hashable, Sendable {
    var wrappedValue: String?

    init(wrappedValue: String? = nil) {
        self.wrappedValue = wrappedValue
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            wrappedValue = nil
        } else if let string = try? container.decode(String.self) {
            wrappedValue = string
        } else if let value = try? container.decode(JSONValue.self) {
            wrappedValue = value["kind"]?.stringValue
        } else {
            wrappedValue = nil
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        if let wrappedValue {
            try container.encode(wrappedValue)
        } else {
            try container.encodeNil()
        }
    }
}

extension KeyedDecodingContainer {
    func decode(_ type: GatewayEventSource.Type, forKey key: Key) throws -> GatewayEventSource {
        try decodeIfPresent(type, forKey: key) ?? GatewayEventSource()
    }
}

@propertyWrapper
struct GatewayEventError: Codable, Hashable, Sendable {
    var wrappedValue: String?

    init(wrappedValue: String? = nil) {
        self.wrappedValue = wrappedValue
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            wrappedValue = nil
        } else if let string = try? container.decode(String.self) {
            wrappedValue = string
        } else if let value = try? container.decode(JSONValue.self) {
            wrappedValue = ["reason", "message", "code", "name"]
                .compactMap { value[$0]?.stringValue }.first
        } else {
            wrappedValue = nil
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        if let wrappedValue {
            try container.encode(wrappedValue)
        } else {
            try container.encodeNil()
        }
    }
}

extension KeyedDecodingContainer {
    func decode(_ type: GatewayEventError.Type, forKey key: Key) throws -> GatewayEventError {
        try decodeIfPresent(type, forKey: key) ?? GatewayEventError()
    }
}

struct GatewayTextPart: Codable, Hashable, Sendable {
    var type: String
    var text: String
}

struct GatewayFrame: Codable, Sendable {
    var kind: String
    var gatewayId: String?
    var gatewayName: String?
    var `protocol`: Int?
    var capabilities: [String]?
    var dshVersion: String?
    var historyFormatVersion: Int?
    var subscriptionId: String?
    var streamId: String?
    var cursor: Int?
    var replace: Bool?
    var assistantStream: JSONValue?
    var frame: JSONValue?
    var retrying: Bool?
    var resetRequired: Bool?
    var surfaceOp: JSONValue?
    var sourceEventSeqs: [Int]?
    var authenticated: Bool?
    var token: String?
    var device: GatewayDevice?
    var port: Int?
    var clients: Int?
    var at: Double?
    var sessionId: String?
    var parentSessionId: String?
    var subagentMode: String?
    var agentTeam: JSONValue?
    var subagentCatalog: JSONValue?
    var subagent: JSONValue?
    var subagentTiming: JSONValue?
    var projectionState: String?
    var running: Bool?
    var title: String?
    var summary: JSONValue?
    var diff: JSONValue?
    var index: Int?
    var seq: Int?
    var time: Double?
    var event: GatewayEvent?
    var code: String?
    var message: String?
    var text: String?
    var mode: String?
    var command: JSONValue?
    var line: String?
    var commandId: String?
    var result: JSONValue?
    var requestType: String?
    var items: [JSONValue]?
    var id: String?
    var record: JSONValue?
    var records: [JSONValue]?
    var shown: Int?
    var total: Int?
    var limit: Int?
    var deletedCount: Int?
    var step: String?
    var schedule: JSONValue?
    var updated: Bool?
    var deleted: Bool?
    var earlierRecordsUnavailable: Bool?
    var earlierRecordsPruned: Bool?
    var retention: JSONValue?
    var nextBefore: String?
    var events: [RawSessionEvent]?
    var hasMore: Bool?
    var nextBeforeSeq: Int?
    var bytes: Int?
    var view: String?
    var query: String?
    var archivedSessionIds: [String]?
    var pinnedSessionIds: [String]?
    var workspace: GatewayWorkspace?
    var created: Bool?
    var version: String?
    var cwd: String?
    var provider: String?
    var model: String?
    var attachedSessions: Int?
    var canOpenPath: Bool?
    var path: String?
    var requestId: String?
    var managementAvailable: Bool?
    var settingsWritable: Bool?
    var bundles: [JSONValue]?
    var plugins: [JSONValue]?
    var officialItems: [JSONValue]?
    var uploadId: String?
    var nextOffset: Int64?
    var maxBytes: Int64?
    var receiptId: String?
    var file: PresentedFile?
    var transferId: String?
    var name: String?
    var mediaType: String?
    var size: Int64?
    var modifiedAt: Double?
    var chunkBytes: Int?
    var offset: Int64?
    var eof: Bool?
    var sha256: String?
    var home: String?
    var crumbs: [GatewayDirectoryItem]?
    var entries: [GatewayDirectoryItem]?
    var truncated: Bool?
    var current: GatewayModelSelection?
    var routable: Bool?
    // Model catalogs and slash catalogs both use `groups`, but with different
    // item schemas. Route the raw values after inspecting `kind`.
    var groups: [JSONValue]?
    var failures: [JSONValue]?
    var selected: JSONValue?
    var selection: GatewayModelSelection?
    var saved: GatewayModelSelection?
    var namespace: JSONValue?
    var sessionPermissions: GatewaySessionPermissions?
    var set: String?
    var asOfSeq: Int?
    var todos: [GatewayTodoItem]?
    var goal: GatewayGoalPayload?
    var ref: GatewayGoalReference?
    var cleared: Bool?
    var sessionStats: GatewaySessionStats?
    var tokenUsage: GatewayTokenUsage?
    var contextPressure: GatewayContextPressure?
    var projections: JSONValue?
    var agentPreset: String?
    var locked: Bool?
    var modeSelectionEnabled: Bool?
    var presets: [GatewayAgentPreset]?
    var authorable: Bool?
    var hasDocument: Bool?
    var agentPresetDefault: String?
    var permissionDefault: String?
    var permissionDefaultOptions: [GatewayPermissionOption]?
    var target: String?
    var value: JSONValue?
    var applied: Bool?
    // Human-in-the-loop question protocol (Mobile Gateway v0.5.0).
    var rpcId: String?
    var questions: [GatewayQuestion]?
    var replay: Bool?
    var queues: [String: [JSONValue]]?
    var itemId: String?
    var action: String?
    var accepted: Bool?
    var reason: String?
    var displayReason: [String: String]?
    var outcome: String?
    // Human-in-the-loop approval protocol (Mobile Gateway v0.6.6).
    var approvalId: String?
    var toolName: String?
    var callId: String?
    // Image attachment protocol (Mobile Gateway v0.6.0 / protocol 3).
    var attachment: GatewayImageAttachment?
    var data: String?
}

private let hiddenPluginProfileBundles: Set<String> = [
    "@deepseek-ai/dsh-base", "@deepseek-ai/dsh-web-app", "@deepseek-ai/dsh-headless",
    "@deepseek-ai/dsh-sdk-app", "@deepseek-ai/dsh-acp-app", "@deepseek-ai/dsh-sdk-minimal"
]

private func localizedPluginText(_ value: JSONValue?) -> String? {
    if let text = value?.stringValue, !text.isEmpty { return text }
    guard let translations = value?.objectValue else { return nil }
    let language = Locale.current.language.languageCode?.identifier ?? "en"
    return (translations[language] ?? translations["en"] ?? translations.values.first)?.stringValue
}

struct MobilePluginBundle: Identifiable {
    let raw: JSONValue
    var id: String { name }
    var name: String { raw["name"]?.stringValue ?? "" }
    var version: String? { raw["version"]?.stringValue }
    var enabled: Bool { raw["enabled"]?.boolValue == true }
    var installed: Bool { raw["installed"]?.boolValue == true }
    var optional: Bool { raw["optional"]?.boolValue == true }
    var experimental: Bool { raw["experimental"]?.boolValue == true }
    var removable: Bool { raw["removable"]?.boolValue == true }
    var readOnlyReason: String? { raw["readOnlyReason"]?.stringValue }
    var error: String? { raw["error"]?["diagnostic"]?.stringValue ?? raw["error"]?["code"]?.stringValue }
    var title: String { localizedPluginText(raw["meta"]?["title"]) ?? name }
    var description: String {
        localizedPluginText(raw["meta"]?["description"]) ?? raw["description"]?.stringValue ?? ""
    }
    var icon: String? { raw["meta"]?["icon"]?.stringValue }
    var rows: [JSONValue] { raw["rows"]?.arrayValue ?? [] }
    var visible: Bool { !hiddenPluginProfileBundles.contains(name) && (installed || optional || error != nil) }
    var isOfficial: Bool { optional && !installed }
}

struct MobilePluginEntry: Identifiable {
    let raw: JSONValue
    var id: String { raw["entryId"]?.stringValue ?? raw["id"]?.stringValue ?? "" }
    var name: String { localizedPluginText(raw["meta"]?["title"]) ?? raw["name"]?.stringValue ?? id }
    var description: String {
        localizedPluginText(raw["meta"]?["description"]) ?? raw["description"]?.stringValue ?? ""
    }
    var enabled: Bool { raw["enabled"]?.boolValue == true }
    var readOnlyReason: String? { raw["readOnlyReason"]?.stringValue }
    var icon: String? { raw["meta"]?["icon"]?.stringValue }
    var fiberPhase: String? { raw["fiberPhase"]?.stringValue }
}

struct MobilePluginRow: Identifiable {
    let raw: JSONValue
    let live: MobilePluginEntry?
    var id: String { raw["rowId"]?.stringValue ?? "" }
    var entryID: String? { raw["entryId"]?.stringValue }
    var moduleName: String { raw["moduleName"]?.stringValue ?? "" }
    var name: String { localizedPluginText(raw["meta"]?["title"]) ?? live?.name ?? id }
    var description: String {
        localizedPluginText(raw["meta"]?["description"]) ?? live?.description ?? ""
    }
    var icon: String? { raw["meta"]?["icon"]?.stringValue ?? live?.icon }
    var enabled: Bool { live?.enabled == true }
    var phase: String? { live?.fiberPhase }
    var readOnlyReason: String? { live?.readOnlyReason }
    var rowIdAndModule: String { moduleName.isEmpty ? id : "\(id) · \(moduleName)" }
    var statusText: String {
        guard enabled else { return String(localized: "已停用") }
        switch phase {
        case "active": return String(localized: "运行中")
        case "failed": return String(localized: "运行失败")
        case "loading": return String(localized: "加载中")
        case "unloading": return String(localized: "卸载中")
        case "pending": return String(localized: "待启动")
        default: return String(localized: "空闲")
        }
    }
}

struct MobileOfficialPlugin: Identifiable {
    let raw: JSONValue
    var id: String { raw["id"]?.stringValue ?? "" }
    var namespaces: [String] { raw["namespaces"]?.arrayValue?.compactMap(\.stringValue) ?? [] }
    var title: String {
        switch id {
        case "shell": String(localized: "终端")
        case "agent-loop": String(localized: "Agent 循环")
        case "subagent": String(localized: "子智能体")
        case "web-search": String(localized: "网页搜索")
        default: id
        }
    }
    var description: String {
        switch id {
        case "shell": String(localized: "限制每条命令最多能跑多久、最多输出多少内容。")
        case "agent-loop": String(localized: "控制 Agent 派发工具调用的方式。")
        case "subagent": String(localized: "设置子智能体的递归层级、数量和模型。")
        case "web-search": String(localized: "设置 DeepSeek 的搜索提供方。")
        default: ""
        }
    }
}

struct MobilePluginCatalog {
    let managementAvailable: Bool
    let settingsWritable: Bool
    let bundles: [MobilePluginBundle]
    let plugins: [MobilePluginEntry]
    let officialItems: [MobileOfficialPlugin]
    var officialBundles: [MobilePluginBundle] {
        sortBundles(bundles.filter { $0.visible && $0.isOfficial })
    }
    var installedBundles: [MobilePluginBundle] {
        sortBundles(bundles.filter { $0.visible && !$0.isOfficial })
    }

    private func sortBundles(_ bundles: [MobilePluginBundle]) -> [MobilePluginBundle] {
        bundles.sorted { lhs, rhs in
            let order = shortName(lhs.name).localizedCompare(shortName(rhs.name))
            return order == .orderedSame ? lhs.name < rhs.name : order == .orderedAscending
        }
    }

    private func shortName(_ name: String) -> String {
        let unscoped = name.hasPrefix("@") ? String(name.dropFirst().split(separator: "/", maxSplits: 1).last ?? "") : name
        for prefix in ["dsh-host-", "dsh-client-", "dsh-"] where unscoped.hasPrefix(prefix) {
            return String(unscoped.dropFirst(prefix.count))
        }
        return unscoped
    }
}

/// WebUI 的 todo_write 投影；移动端只读展示。
struct GatewayTodoItem: Codable, Hashable, Sendable, Identifiable {
    var content: String
    var status: String

    var id: String { "\(status):\(content)" }
}

/// Goal 写操作的 compare-and-set 引用，避免多端以旧 revision 覆盖新状态。
struct GatewayGoalReference: Codable, Hashable, Sendable {
    var id: String
    var revision: Int
}

struct GatewayGoalDefinition: Codable, Hashable, Sendable {
    var id: String
    var revision: Int
    var objective: String
    var phase: String
    var maxGoalRounds: Int?

    var ref: GatewayGoalReference { GatewayGoalReference(id: id, revision: revision) }
}

struct GatewayGoalPayload: Codable, Hashable, Sendable {
    var goal: GatewayGoalDefinition
    var roundsStarted: Int
    var createdAt: Double?
    var updatedAt: Double?
}

struct GatewayTasksProjection: Hashable, Sendable {
    var asOfSequence: Int?
    var todos: [GatewayTodoItem]?
}

struct GatewayGoalProjection: Hashable, Sendable {
    var asOfSequence: Int?
    var goal: GatewayGoalPayload?
}

struct GatewayImageAttachment: Codable, Hashable, Sendable, Identifiable {
    var attachmentId: String
    var mediaType: String
    var bytes: Int
    var width: Int
    var height: Int
    var name: String?

    var id: String { attachmentId }
}

struct GatewayOutgoingImage: Hashable, Sendable, Identifiable {
    var id = UUID()
    var mediaType: String
    var data: Data
    var name: String? = nil
}

struct GatewayImageDimensions: Equatable, Sendable {
    var width: Int
    var height: Int

    var longestSide: Int { max(width, height) }
}

enum GatewayImageInspector {
    /// DSH 0.1.1's default attachment-store per-side limit.
    static let maximumPixelSide = 2_000

    static func dimensions(of data: Data) -> GatewayImageDimensions? {
        let options = [kCGImageSourceShouldCache: false] as CFDictionary
        guard let source = CGImageSourceCreateWithData(data as CFData, options),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, options) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? NSNumber,
              let height = properties[kCGImagePropertyPixelHeight] as? NSNumber,
              width.intValue > 0,
              height.intValue > 0 else { return nil }
        let orientation = (properties[kCGImagePropertyOrientation] as? NSNumber)?.intValue ?? 1
        if [5, 6, 7, 8].contains(orientation) {
            return GatewayImageDimensions(width: height.intValue, height: width.intValue)
        }
        return GatewayImageDimensions(width: width.intValue, height: height.intValue)
    }

    /// Returns the EXIF/CGImage orientation stored in the first frame. A
    /// missing orientation is equivalent to `.up` (1).
    static func orientation(of data: Data) -> Int {
        let options = [kCGImageSourceShouldCache: false] as CFDictionary
        guard let source = CGImageSourceCreateWithData(data as CFData, options),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, options) as? [CFString: Any] else {
            return 1
        }
        return (properties[kCGImagePropertyOrientation] as? NSNumber)?.intValue ?? 1
    }

    static func isWithinPixelLimits(_ dimensions: GatewayImageDimensions) -> Bool {
        dimensions.longestSide <= maximumPixelSide
    }
}

struct GatewayQuestionOption: Codable, Hashable, Sendable, Identifiable {
    var label: String
    var description: String?
    var id: String { label }
}

struct GatewayQuestionIntent: Codable, Hashable, Sendable {
    var kind: String
    var approve: String?
}

struct GatewayQuestion: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var header: String?
    var question: String
    var detail: String?
    var options: [GatewayQuestionOption]?
    var multiSelect: Bool?
    var intent: GatewayQuestionIntent?

    var allowsMultipleSelections: Bool { multiSelect == true }
}

struct GatewayPendingQuestionRequest: Codable, Hashable, Sendable, Identifiable {
    var rpcId: String
    var sessionId: String
    var questions: [GatewayQuestion]
    var replay: Bool
    var id: String { rpcId }
}

struct GatewayQuestionAnswer: Codable, Hashable, Sendable {
    var id: String
    var selected: [String]
    var custom: String?

    init(id: String, selected: [String], custom: String? = nil) {
        self.id = id
        self.selected = selected
        let normalized = custom?.trimmingCharacters(in: .whitespacesAndNewlines)
        self.custom = normalized?.isEmpty == false ? normalized : nil
    }
}

enum GatewayQuestionAction: String, Hashable, Sendable {
    case answer
    case cancel
}

enum GatewayQuestionRequestStatus: Equatable, Sendable {
    case idle
    case submitting(GatewayQuestionAction)
    case accepted(GatewayQuestionAction)
    case rejected(String)

    var isBusy: Bool {
        switch self {
        case .submitting, .accepted: true
        case .idle, .rejected: false
        }
    }
}

struct GatewayPendingApprovalRequest: Codable, Hashable, Sendable, Identifiable {
    var rpcId: String
    var sessionId: String
    var approvalId: String
    var toolName: String
    var callId: String?
    var reason: String?
    var displayReason: [String: String]?
    var replay: Bool
    var id: String { rpcId }

    var localizedReason: String? {
        let locale = Locale.current.identifier.replacingOccurrences(of: "_", with: "-")
        let language = locale.split(separator: "-").first.map(String.init)
        return [locale, language, "en"].compactMap { $0 }
            .compactMap { displayReason?[$0] }
            .first(where: { !$0.isEmpty }) ?? reason.flatMap { $0.isEmpty ? nil : $0 }
    }
}

enum GatewayApprovalOutcome: String, Codable, Hashable, Sendable {
    case allowedOnce = "allowed-once"
    case rejected
}

enum GatewayApprovalRequestStatus: Equatable, Sendable {
    case idle
    case submitting(GatewayApprovalOutcome)
    case accepted(GatewayApprovalOutcome)
    case failed(String)

    var isBusy: Bool {
        switch self {
        case .submitting, .accepted: true
        case .idle, .failed: false
        }
    }
}

struct GatewayDevice: Codable, Hashable, Sendable {
    var id: String
    var name: String?
    var createdAt: Double?
}

struct GatewayPairingPayload: Codable, Hashable, Sendable {
    var version: Int
    var publicUrl: String
    var pairingCode: String
    var expiresAt: Double
    var pushKeyId: String?
    var gatewayId: String?
    var gatewayName: String?
    var endpoints: [String]?

    var endpoint: URL? { URL(string: publicUrl) }
    var expirationDate: Date { Date(timeIntervalSince1970: expiresAt / 1_000) }
}

/// The gateway's v0.1.6 live-event broadcaster currently omits `kind: "event"`
/// even though query/control responses include `kind`. Normalize that wire quirk
/// here so one malformed discriminator cannot discard an otherwise valid event.
enum GatewayWireDecoder {
    static func failureDescription(_ error: Error) -> String {
        let context: DecodingError.Context
        switch error {
        case DecodingError.dataCorrupted(let value): context = value
        case DecodingError.typeMismatch(_, let value): context = value
        case DecodingError.valueNotFound(_, let value): context = value
        case DecodingError.keyNotFound(_, let value): context = value
        default: return error.localizedDescription
        }
        let path = context.codingPath.map { $0.stringValue }.joined(separator: ".")
        return "\(path.isEmpty ? "$" : path): \(context.debugDescription)"
    }

    private struct ManagementHeader: Decodable { let kind: String }

    static func decode(_ data: Data) throws -> GatewayFrame {
        // 带 kind 的控制响应和大 history 页直接解码，避免先完整解析、
        // 再序列化整个 JSON。只为旧版无 kind 的实时事件走兼容路径。
        if let header = try? JSONDecoder().decode(ManagementHeader.self, from: data),
           ["schedule-view", "schedule-create", "schedule-edit", "schedule-run", "schedule-delete-inactive"].contains(header.kind),
           var object = try JSONSerialization.jsonObject(with: data) as? [String: Any] {
            if header.kind == "schedule-delete-inactive" {
                object["deletedCount"] = object.removeValue(forKey: "deleted")
            } else {
                var schedule = object
                if let rule = schedule.removeValue(forKey: "scheduleKind") as? String { schedule["kind"] = rule }
                object["schedule"] = schedule
                object.removeValue(forKey: "target")
                object.removeValue(forKey: "time")
            }
            return try JSONDecoder().decode(GatewayFrame.self, from: JSONSerialization.data(withJSONObject: object))
        }
        do {
            return try JSONDecoder().decode(GatewayFrame.self, from: data)
        } catch DecodingError.keyNotFound(let key, let context)
            where key.stringValue == "kind" && context.codingPath.isEmpty {
            // 下方仅在满足完整事件信封条件时补齐 kind。
        }
        guard var object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return try JSONDecoder().decode(GatewayFrame.self, from: data)
        }
        if object["kind"] == nil,
           object["sessionId"] is String,
           object["seq"] is NSNumber,
           object["event"] is [String: Any] {
            object["kind"] = "event"
        }
        let normalized = try JSONSerialization.data(withJSONObject: object)
        return try JSONDecoder().decode(GatewayFrame.self, from: normalized)
    }
}

struct GatewayWorkspace: Codable, Hashable, Sendable, Identifiable {
    var workspaceId: String
    var path: String
    var title: String
    var sessionIds: [String]
    var createdAt: String
    var updatedAt: String
    var defaultEnvironmentId: String?
    var id: String { workspaceId }
}

struct GatewaySessionSummary: Codable, Hashable, Sendable {
    var sessionId: String
    var updatedAt: Double
    var running: Bool
    var blank: Bool
    var parentSessionId: String?
    var origin: String?
    var cwd: String?
    var agentPreset: String?
    var projections: JSONValue?

    var projectedTitle: String? {
        projections?["values"]?["title"]?.stringValue
    }
}

struct GatewaySearchItem: Codable, Hashable, Sendable, Identifiable {
    var sessionId: String
    var snippet: String
    var id: String { sessionId }
}

struct GatewayDirectoryItem: Codable, Hashable, Sendable, Identifiable {
    var name: String
    var path: String
    var hidden: Bool = false
    var kind: String?
    var bytes: Int64?
    var modifiedAt: Double?
    var mediaType: String?
    var id: String { path }

    init(
        name: String,
        path: String,
        hidden: Bool = false,
        kind: String? = nil,
        bytes: Int64? = nil,
        modifiedAt: Double? = nil,
        mediaType: String? = nil
    ) {
        self.name = name
        self.path = path
        self.hidden = hidden
        self.kind = kind
        self.bytes = bytes
        self.modifiedAt = modifiedAt
        self.mediaType = mediaType
    }

    private enum CodingKeys: String, CodingKey {
        case name, path, hidden, kind, bytes, modifiedAt, mediaType
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        name = try container.decode(String.self, forKey: .name)
        path = try container.decode(String.self, forKey: .path)
        hidden = try container.decodeIfPresent(Bool.self, forKey: .hidden) ?? false
        kind = try container.decodeIfPresent(String.self, forKey: .kind)
        bytes = try container.decodeIfPresent(Int64.self, forKey: .bytes)
        modifiedAt = try container.decodeIfPresent(Double.self, forKey: .modifiedAt)
        mediaType = try container.decodeIfPresent(String.self, forKey: .mediaType)
    }
}

/// 弹窗生命周期独立于下载结果，加载完成不会重新呈现 Sheet。
struct WorkspaceFilePreviewRequest: Identifiable, Equatable {
    let id = UUID()
    let sessionID: String
    let path: String
    var botChatID: String? = nil
    var name: String { (path.replacingOccurrences(of: "\\", with: "/") as NSString).lastPathComponent }
}

struct WorkspaceLocalFile: Identifiable, Equatable {
    var url: URL
    var sessionID: String
    var remotePath: String
    var name: String
    var mediaType: String
    var purpose: String
    var id: String { url.path }
}

struct GatewayHostSnapshot: Codable, Hashable, Sendable {
    var dshVersion: String?
    var version: String?
    var cwd: String?
    var provider: String?
    var model: String?
    var attachedSessions: Int?
    var canOpenPath: Bool?
}

struct GatewayModelSelection: Codable, Hashable, Sendable {
    var provider: String
    var model: String
    var reasoningEffort: String?
}

struct GatewayReasoningEffort: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var name: String
}

struct GatewayModelReasoning: Codable, Hashable, Sendable {
    var efforts: [GatewayReasoningEffort]
    var defaultEffort: String?
}

struct GatewayModelItem: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var reasoning: GatewayModelReasoning?
}

struct GatewayModelGroup: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var models: [GatewayModelItem]
}

struct GatewayModelCatalog: Codable, Hashable, Sendable {
    var current: GatewayModelSelection?
    var routable: Bool
    var groups: [GatewayModelGroup]
}

struct GatewayPermissionOption: Codable, Hashable, Sendable, Identifiable {
    var value: String
    var name: String
    var description: String?
    var id: String { value }
}

struct GatewayAgentPreset: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var trust: JSONValue?
    var isDefault: Bool
    var name: String?
    var description: String?
    var broken: Bool?
    var brokenReason: String? = nil

    var displayName: String {
        if let name, !name.isEmpty { return name }
        return L10n.presetModeName(for: id)
    }

    var displayDescription: String {
        if let description, !description.isEmpty { return description }
        return L10n.presetModeBlurb(for: id)
    }
}

extension GatewayAgentPreset {
    init(from decoder: Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        id = try values.decode(String.self, forKey: .id)
        trust = try values.decodeIfPresent(JSONValue.self, forKey: .trust)
        isDefault = try values.decodeIfPresent(Bool.self, forKey: .isDefault) ?? false
        name = try values.decodeIfPresent(String.self, forKey: .name)
        description = try values.decodeIfPresent(String.self, forKey: .description)
        brokenReason = try values.decodeIfPresent(String.self, forKey: .brokenReason)
        if let reason = try? values.decode(String.self, forKey: .broken) {
            broken = !reason.isEmpty
            brokenReason = reason
        } else {
            broken = try values.decodeIfPresent(Bool.self, forKey: .broken)
        }
    }
}

struct GatewaySessionPermissions: Codable, Hashable, Sendable {
    var options: [GatewayPermissionOption]? = nil
    var currentValue: String? = nil
    var preset: String? = nil
    var sandbox: String? = nil
    var approval: String? = nil
}

struct GatewayTokenUsage: Codable, Hashable, Sendable {
    var uncachedInputTokens: Int?
    var outputTokens: Int?
    var cacheReadTokens: Int?
    var cacheWriteTokens: Int?
    var totals: GatewaySessionTokenUsageTotals?
}

struct GatewayContextPressure: Codable, Hashable, Sendable {
    var pressureTokens: Int?
    var projectedTokens: Int?
    var contextWindow: Int?
}

struct GatewayContextBreakdown: Codable, Hashable, Sendable {
    var systemTokens: Int?
    var toolsTokens: Int?
    var messageTokens: Int?
}

struct GatewayContextSnapshot: Codable, Hashable, Sendable {
    var asOfSeq: Int? = nil
    var tokenUsage: GatewayTokenUsage? = nil
    var pressure: GatewayContextPressure? = nil
    var breakdown: GatewayContextBreakdown? = nil
}

/// Lightweight session projection returned by `session-stats`.  It is kept
/// separate from context-usage because the gateway exposes a nested token
/// totals object for this endpoint.
struct GatewaySessionStats: Codable, Hashable, Sendable {
    var turns: Int?
    var steps: Int?
    var llmMs: Double?
    var toolMs: Double?
    var ttftMs: Double?
    var ttftSteps: Int?
    var decodeMs: Double?
    var decodeTokens: Int?
    var lastTurn: Int?
    var openStep: Int?
    var pendingCalls: JSONValue?
}

struct GatewaySessionTokenUsage: Codable, Hashable, Sendable {
    var totals: GatewaySessionTokenUsageTotals?
}

struct GatewaySessionTokenUsageTotals: Codable, Hashable, Sendable {
    var inputTokens: Int?
    var outputTokens: Int?
    var cacheReadTokens: Int?
    var cacheWriteTokens: Int?
    var reasoningTokens: Int?
}

struct GatewaySessionStatsSnapshot: Codable, Hashable, Sendable {
    var asOfSeq: Int? = nil
    var stats: GatewaySessionStats? = nil
    var tokenUsage: GatewaySessionTokenUsage? = nil
    var contextPressure: GatewayContextPressure? = nil
}

struct RawSessionEvent: Codable, Hashable, Sendable {
    var type: String
    var seq: Int
    var time: Double
    var data: JSONValue

    func normalized(sessionId: String) -> SessionEvent {
        SessionEvent(sessionId: sessionId, seq: seq, time: time, event: normalizedEvent)
    }

    private var normalizedEvent: GatewayEvent {
        let turn = data["turn"]?.doubleValue.map(Int.init)
        let step = data["step"]?.doubleValue.map(Int.init)
        switch type {
        case "user/message":
            return GatewayEvent(
                type: type,
                text: textBlocks(data["content"]),
                source: data["source"]?["kind"]?.stringValue,
                images: imageBlocks(data["content"]),
                raw: data,
                files: (data["content"]?.arrayValue ?? []).compactMap { block in
                    guard block["type"]?.stringValue == "file", let file = block["attachment"],
                          let id = file["attachmentId"]?.stringValue else { return nil }
                    return PresentedFile(attachmentId: id, name: file["name"]?.stringValue, bytes: file["bytes"]?.doubleValue.map(Int64.init))
                },
                textParts: data["textParts"]?.decode([GatewayTextPart].self),
                requestId: data["source"]?["rpcId"]?.stringValue
            )
        case "assistant/chunk":
            let chunk = data["chunk"]
            let chunkType = chunk?["type"]?.stringValue
            var tool: ToolDelta?
            if chunkType == "tool-call-delta" {
                tool = ToolDelta(id: chunk?["id"]?.stringValue, name: chunk?["name"]?.stringValue, argumentsDelta: chunk?["argumentsDelta"]?.stringValue)
            }
            return GatewayEvent(type: type, turn: turn, step: step, text: chunk?["text"]?.stringValue, chunkType: chunkType, tool: tool, usage: chunk?["usage"], finish: FinishInfo(kind: chunk?["reason"]?["kind"]?.stringValue), raw: data)
        case "assistant/message":
            let blocks = data["message"]?["content"]?.arrayValue ?? []
            let text = blocks.filter { $0["type"]?.stringValue == "text" }.compactMap { $0["text"]?.stringValue }.joined()
            let reasoning = blocks.filter { $0["type"]?.stringValue == "reasoning" }.compactMap { $0["text"]?.stringValue }.joined()
            let calls = blocks.compactMap { block -> ToolCall? in
                guard block["type"]?.stringValue == "tool-call", let id = block["id"]?.stringValue, let name = block["name"]?.stringValue else { return nil }
                return ToolCall(id: id, name: name, arguments: block["arguments"])
            }
            return GatewayEvent(
                type: type,
                turn: turn,
                step: step,
                text: text,
                usage: data["usage"],
                finish: data["finish"]?.decode(FinishInfo.self),
                reasoning: reasoning,
                toolCalls: calls,
                images: imageBlocks(data["message"]?["content"]),
                raw: data,
                interrupted: data["interrupted"]?.boolValue,
                stream: data["stream"]
            )
        case "assistant/attempt":
            return GatewayEvent(type: type, turn: turn, step: step, finish: data["finish"]?.decode(FinishInfo.self), raw: data, stream: data["stream"])
        case "deliverables/presented":
            return GatewayEvent(
                type: type, turn: turn, callId: data["callId"]?.stringValue, raw: data,
                files: data["files"]?.arrayValue?.compactMap { file in
                    guard let path = file["path"]?.stringValue, !path.isEmpty else { return nil }
                    return PresentedFile(path: path, description: file["description"]?.stringValue)
                }
            )
        case "tool/call":
            return GatewayEvent(type: type, turn: turn, step: step, callId: data["callId"]?.stringValue, name: data["name"]?.stringValue, arguments: data["arguments"], raw: data)
        case "tool/result":
            let content = data["message"]?["content"]?.arrayValue ?? []
            return GatewayEvent(type: type, turn: turn, step: step,
                images: toolImageReferences(data),
                callId: data["callId"]?.stringValue ?? data["message"]?["toolCallId"]?.stringValue ?? data["message"]?["source"]?["callId"]?.stringValue,
                isError: (data["error"] != nil && data["error"] != .null && data["error"] != .bool(false)) ||
                    data["message"]?["isError"]?.boolValue == true ||
                    content.contains { $0["type"]?.stringValue == "tool-result" && $0["isError"]?.boolValue == true },
                preview: toolResultText(data["message"]),
                error: data["error"]?["message"]?.stringValue ?? data["error"]?["reason"]?.stringValue ?? data["error"]?.stringValue,
                raw: data, output: data["output"]?.stringValue, outputTruncated: data["outputTruncated"]?.boolValue)
        case "llm/retry", "llm/retry-started":
            return GatewayEvent(type: type, turn: turn, step: step, raw: data,
                retryId: data["retryId"]?.stringValue, retry: data["retry"]?.doubleValue.map(Int.init),
                maxRetries: data["maxRetries"]?.doubleValue.map(Int.init), delayMs: data["delayMs"]?.doubleValue,
                failure: data["failure"])
        case "tool/code-dispatch-start":
            return GatewayEvent(
                type: type,
                name: data["name"]?.stringValue,
                arguments: data["arguments"],
                rootCallId: data["rootCallId"]?.stringValue,
                parentCallId: data["parentCallId"]?.stringValue,
                subCallId: data["subCallId"]?.stringValue,
                raw: data
            )
        case "tool/code-dispatch", "tool/ptc-dispatch":
            return GatewayEvent(
                type: type,
                images: toolImageReferences(data),
                name: data["name"]?.stringValue,
                arguments: data["arguments"],
                isError: data["isError"]?.boolValue,
                preview: textBlocks(data["content"]),
                rootCallId: data["rootCallId"]?.stringValue,
                parentCallId: data["parentCallId"]?.stringValue,
                subCallId: data["subCallId"]?.stringValue,
                raw: data
            )
        case "turn/start", "turn/end", "step/start", "step/end":
            return GatewayEvent(
                type: type,
                turn: turn,
                step: step,
                reason: data["reason"]?.stringValue ?? data["reason"]?["kind"]?.stringValue,
                raw: data, reasonDetails: data["reasonDetails"] ?? data["reason"]
            )
        case "session/title":
            return GatewayEvent(type: type, text: data["title"]?.stringValue, raw: data)
        default:
            return GatewayEvent(
                type: type,
                turn: turn,
                step: step,
                text: data["text"]?.stringValue,
                name: data["name"]?.stringValue,
                isError: data["error"] != nil && data["error"] != .null,
                commandId: data["commandId"]?.stringValue,
                args: data["args"]?.stringValue,
                outcome: data["outcome"]?.stringValue,
                sourceEventSeq: data["sourceEventSeq"]?.doubleValue.map(Int.init),
                compactionId: data["compactionId"]?.stringValue,
                sourceCommandId: data["sourceCommandId"]?.stringValue,
                shadowedItemCount: data["shadowedItemCount"]?.doubleValue.map(Int.init),
                shadowedTokenCount: data["shadowedTokenCount"]?.doubleValue.map(Int.init),
                error: data["error"]?.stringValue,
                raw: data
            )
        }
    }

    private func textBlocks(_ value: JSONValue?) -> String {
        (value?.arrayValue ?? []).filter { $0["type"]?.stringValue == "text" }.compactMap { $0["text"]?.stringValue }.joined()
    }

    private func imageBlocks(_ value: JSONValue?) -> [GatewayImageAttachment] {
        (value?.arrayValue ?? []).compactMap { block in
            guard block["type"]?.stringValue == "image" else { return nil }
            return block["attachment"]?.decode(GatewayImageAttachment.self)
        }
    }

    private func toolResultText(_ message: JSONValue?) -> String {
        let outer = message?["content"]?.arrayValue ?? []
        return outer.flatMap { $0["type"]?.stringValue == "tool-result" ? ($0["content"]?.arrayValue ?? []) : [$0] }.filter { $0["type"]?.stringValue == "text" }.compactMap { $0["text"]?.stringValue }.joined()
    }
}

struct PresentedFile: Codable, Hashable, Sendable {
    var path: String = ""
    var description: String? = nil
    var attachmentId: String? = nil
    var name: String? = nil
    var bytes: Int64? = nil

    private enum CodingKeys: String, CodingKey { case path, description, attachmentId, name, bytes }
    init(path: String = "", description: String? = nil, attachmentId: String? = nil, name: String? = nil, bytes: Int64? = nil) {
        self.path = path; self.description = description; self.attachmentId = attachmentId; self.name = name; self.bytes = bytes
    }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        attachmentId = try c.decodeIfPresent(String.self, forKey: .attachmentId)
        name = try c.decodeIfPresent(String.self, forKey: .name)
        bytes = try c.decodeIfPresent(Int64.self, forKey: .bytes)
    }
}

struct GatewayEvent: Codable, Hashable, Sendable, Identifiable {
    var type: String
    // 保留订阅帧的原始标题字段，交由共享层和历史事件一起按序合并。
    var title: String?
    var turn: Int?
    var step: Int?
    var text: String?
    @GatewayEventSource var source: String?
    var chunkType: String?
    var tool: ToolDelta?
    var usage: JSONValue?
    var finish: FinishInfo?
    var reasoning: String?
    var toolCalls: [ToolCall]?
    var images: [GatewayImageAttachment]?
    var callId: String?
    var name: String?
    var arguments: JSONValue?
    var isError: Bool?
    var preview: String?
    var reason: String?
    var rootCallId: String?
    var parentCallId: String?
    var subCallId: String?
    var commandId: String?
    var args: String?
    var outcome: String?
    var sourceEventSeq: Int?
    var compactionId: String?
    var sourceCommandId: String?
    var shadowedItemCount: Int?
    var shadowedTokenCount: Int?
    @GatewayEventError var error: String?
    var raw: JSONValue?
    var interrupted: Bool?
    var stream: JSONValue?
    var output: String?
    var outputTruncated: Bool?
    var reasonDetails: JSONValue?
    var retryId: String?
    var retry: Int?
    var maxRetries: Int?
    var delayMs: Double?
    var failure: JSONValue?
    var files: [PresentedFile]?
    var textParts: [GatewayTextPart]?
    var requestId: String?

    init(
        type: String,
        turn: Int? = nil,
        step: Int? = nil,
        text: String? = nil,
        source: String? = nil,
        chunkType: String? = nil,
        tool: ToolDelta? = nil,
        usage: JSONValue? = nil,
        finish: FinishInfo? = nil,
        reasoning: String? = nil,
        toolCalls: [ToolCall]? = nil,
        images: [GatewayImageAttachment]? = nil,
        callId: String? = nil,
        name: String? = nil,
        arguments: JSONValue? = nil,
        isError: Bool? = nil,
        preview: String? = nil,
        reason: String? = nil,
        rootCallId: String? = nil,
        parentCallId: String? = nil,
        subCallId: String? = nil,
        commandId: String? = nil,
        args: String? = nil,
        outcome: String? = nil,
        sourceEventSeq: Int? = nil,
        compactionId: String? = nil,
        sourceCommandId: String? = nil,
        shadowedItemCount: Int? = nil,
        shadowedTokenCount: Int? = nil,
        error: String? = nil,
        raw: JSONValue? = nil,
        interrupted: Bool? = nil,
        stream: JSONValue? = nil,
        output: String? = nil,
        outputTruncated: Bool? = nil,
        reasonDetails: JSONValue? = nil,
        retryId: String? = nil,
        retry: Int? = nil,
        maxRetries: Int? = nil,
        delayMs: Double? = nil,
        failure: JSONValue? = nil,
        files: [PresentedFile]? = nil,
        textParts: [GatewayTextPart]? = nil,
        requestId: String? = nil
    ) {
        self.type = type
        self.turn = turn
        self.step = step
        self.text = text
        self.textParts = textParts
        self.requestId = requestId
        self._source = GatewayEventSource(wrappedValue: source)
        self.chunkType = chunkType
        self.tool = tool
        self.usage = usage
        self.finish = finish
        self.reasoning = reasoning
        self.toolCalls = toolCalls
        self.images = images
        self.callId = callId
        self.name = name
        self.arguments = arguments
        self.isError = isError
        self.preview = preview
        self.reason = reason
        self.rootCallId = rootCallId
        self.parentCallId = parentCallId
        self.subCallId = subCallId
        self.commandId = commandId
        self.args = args
        self.outcome = outcome
        self.sourceEventSeq = sourceEventSeq
        self.compactionId = compactionId
        self.sourceCommandId = sourceCommandId
        self.shadowedItemCount = shadowedItemCount
        self.shadowedTokenCount = shadowedTokenCount
        self._error = GatewayEventError(wrappedValue: error)
        self.raw = raw
        self.interrupted = interrupted
        self.stream = stream
        self.output = output
        self.outputTruncated = outputTruncated
        self.reasonDetails = reasonDetails
        self.retryId = retryId
        self.retry = retry
        self.maxRetries = maxRetries
        self.delayMs = delayMs
        self.failure = failure
        self.files = files
    }

    var id: String {
        "\(type)-\(turn ?? -1)-\(step ?? -1)-\(callId ?? "")-\(text?.hashValue ?? 0)"
    }
}

struct ToolDelta: Codable, Hashable, Sendable {
    var id: String?
    var name: String?
    var argumentsDelta: String?
}

struct ToolCall: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var arguments: JSONValue?
}

struct FinishInfo: Codable, Hashable, Sendable {
    var kind: String?
    var failure: JSONValue? = nil
}

struct SessionEvent: Codable, Hashable, Sendable, Identifiable {
    var sessionId: String
    var seq: Int
    var time: Double
    var event: GatewayEvent
    var surfaceOp: JSONValue? = nil
    var sourceEventSeqs: [Int]? = nil

    var id: String { "\(sessionId)-\(seq)" }
    var date: Date { Date(timeIntervalSince1970: time > 10_000_000_000 ? time / 1000 : time) }
}

struct SessionSummary: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var title: String
    var lastActivity: Date
    var isRunning: Bool
    var hasUnread: Bool
    var agentPreset: String? = nil
    var hasConversation: Bool? = nil
    var parentSessionId: String? = nil
    var origin: String? = nil
    var cwd: String? = nil
    var isSubagent: Bool { origin == "subagent" }
    var isVisibleInHistory: Bool { hasConversation != false && !isSubagent }
}

struct ScheduledTask: Identifiable, Hashable {
    var targetKind: String? { raw["target"]?["kind"]?.stringValue }
    var linkedSessionID: String? {
        ScheduleTaskPresentation.shared.linkedSessionId(
            targetKind: targetKind,
            targetSessionId: raw["target"]?["sessionId"]?.stringValue,
            legacySessionId: sessionID
        )
    }
    var hasDelivery: Bool {
        lastDelivery?.objectValue != nil
            || raw["deliveryHistory"]?["records"]?.arrayValue?.isEmpty == false
    }
    var everySeconds: Double? { (raw["timing"] ?? raw)["every_seconds"]?.doubleValue ?? raw["everySeconds"]?.doubleValue }
    var expression: String? { (raw["timing"] ?? raw)["cron"]?["expression"]?.stringValue ?? raw["expression"]?.stringValue }
    var clock: String? { (raw["timing"] ?? raw)[kind]?["time"]?.stringValue ?? raw["time"]?.stringValue }
    var timeZone: String? { (raw["timing"] ?? raw)[kind]?["time_zone"]?.stringValue ?? raw["timeZone"]?.stringValue }
    var weekdays: JSONValue? { (raw["timing"] ?? raw)["weekly"]?["weekdays"] ?? raw["weekdays"] }
    let id: String
    let sessionID: String
    let title: String
    let prompt: String
    let kind: String
    let status: String
    let scheduledAt: String
    let raw: JSONValue
    let lastDelivery: JSONValue?

    init?(_ raw: JSONValue) {
        guard let id = raw["id"]?.stringValue,
              let title = raw["title"]?.stringValue,
              let prompt = raw["prompt"]?.stringValue,
              let status = raw["status"]?.stringValue else { return nil }
        self.id = id
        self.sessionID = raw["target"]?["sessionId"]?.stringValue ?? raw["sessionId"]?.stringValue
            ?? raw["involvedSessionIds"]?.arrayValue?.first?.stringValue ?? ""
        self.title = title
        self.prompt = prompt
        self.kind = raw["kind"]?.stringValue ?? raw["timing"]?["kind"]?.stringValue ?? "unknown"
        self.status = status
        self.scheduledAt = raw["scheduledAt"]?.stringValue ?? ""
        self.raw = raw
        self.lastDelivery = raw["lastDelivery"]
    }
}

struct GatewayNotice: Identifiable, Hashable {
    let id = UUID()
    var sessionId: String?
    var title: String
    var text: String
    var isError: Bool = false
    var date: Date = .now
}

enum ConnectionState: Equatable {
    case disconnected, connecting, connected, failed(String)

    var label: String {
        switch self {
        case .disconnected: String(localized: "未连接")
        case .connecting: String(localized: "连接中")
        case .connected: String(localized: "已连接")
        case .failed: String(localized: "连接失败")
        }
    }

    var isConnected: Bool { self == .connected }
}

extension JSONEncoder {
    static let pretty: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return encoder
    }()
}

// 独立流校验只读取快照/历史的身份、版本、水位和活动 attempt。
// 正文与控制投影由各自 Store 处理，避免把整页历史再次送入 Kotlin JSON 解码器。
extension GatewayFrame {
    var assistantStreamValidationFrame: GatewayFrame {
        guard kind == "session-snapshot" || kind == "history" else { return self }
        var envelope = self
        envelope.events = nil
        envelope.projections = nil
        return envelope
    }
}

// KMP 团队投影的只读展示镜像；任务状态与地址规则由 SharedTeamStore 持有。
struct MobileTeamModeSnapshot: Codable, Equatable {
    var sessionId = ""
    var supported = false
    var enabled: Bool?
    var canChange = false
    var pending = false
    var requiresDisableConfirmation = false
    var error: MobileUiMessage?
}

struct MobileTeamSnapshot: Codable, Equatable {
    var leadSessionId = ""
    var members: [MobileTeamMember] = []
    var tasks: [MobileTeamTask] = []
    var state = "loading"
    var error: MobileUiMessage?
    var visible = false
    var isTeam = false
}

/// JSON mirror of the shared `UiMessage`; `args` is omitted when Kotlin encodes it as a default.
struct MobileUiMessage: Codable, Equatable {
    var key: String
    var args: [String]?

    var localized: String { L10n.message(key: key, args: args ?? []) }
}

struct MobileTeamMember: Codable, Equatable, Identifiable {
    var id: String
    var name: String
    var role: String
    var phase: String
    var mode: String
    var parentSessionId: String?
    var model: String?
    var detail: String?
    var running: Bool?
    var error: String?
    var canOpen: Bool
    var avatarIndex: Int?
    var identityName: String? = nil

    var statusLabel: String {
        if phase == "provisioning" { return String(localized: "正在创建") }
        if phase == "failed" { return String(localized: "创建失败") }
        if phase != "active" { return phase }
        if mode == "external" { return String(localized: "外部智能体") }
        if mode == "one-shot" { return String(localized: "只读 · 单次执行") }
        if mode == "unknown" { return String(localized: "只读 · 身份待确认") }
        return running.map { $0 ? String(localized: "运行中") : String(localized: "未运行") } ?? String(localized: "状态同步中")
    }
}

struct MobileTeamTask: Codable, Equatable, Identifiable {
    var id: String
    var revision: Int
    var subject: String
    var description: String
    var status: String
    var ownerName: String?
    var ownerId: String? = nil
    var blockedBy: [String]
    var writeScopes: [String]
    var ready: Bool
    var writeScopeWarnings: [String]

    var isUnassigned: Bool { ownerId == nil && ownerName == nil }

    func owner(in members: [MobileTeamMember]) -> MobileTeamMember? {
        if let ownerId { return members.first { $0.id == ownerId } }
        guard let ownerName else { return nil }
        let matches = members.filter { ($0.identityName ?? $0.name) == ownerName }
        return matches.count == 1 ? matches.first : nil
    }

    func isOwned(by sessionID: String?, in members: [MobileTeamMember]) -> Bool {
        guard let sessionID else { return false }
        if let ownerId { return ownerId == sessionID }
        return owner(in: members)?.id == sessionID
    }

    func ownerDisplayName(in members: [MobileTeamMember]) -> String? {
        owner(in: members)?.name ?? ownerName ?? ownerId
    }

    var statusLabel: String {
        switch status {
        case "completed": return String(localized: "已完成")
        case "in_progress": return String(localized: "进行中")
        case "pending": return ready ? String(localized: "待处理") : String(localized: "受阻")
        default: return status
        }
    }
}

struct MobileConversationTarget: Codable {
    var sessionId: String
    var parentSessionId: String?
    var subagentMode: String?
}

// 可选图片字段逐项容错，不能让插件元数据损坏中断 Agent 正文解码。
extension KeyedDecodingContainer {
    func decodeIfPresent(_ type: [GatewayImageAttachment].Type, forKey key: Key) throws -> [GatewayImageAttachment]? {
        guard let value = try? decodeIfPresent(JSONValue.self, forKey: key) else { return nil }
        return value.arrayValue?.compactMap { $0.decode(GatewayImageAttachment.self) }.filter { $0.isValidToolImage }
    }
}

extension GatewayImageAttachment {
    var isValidToolImage: Bool {
        !attachmentId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            ["image/png", "image/jpeg", "image/webp", "image/gif"].contains(mediaType) &&
            bytes > 0 && width > 0 && height > 0
    }
}

func toolImageReferences(_ data: JSONValue) -> [GatewayImageAttachment] {
    guard data["isError"]?.boolValue != true, data["message"]?["isError"]?.boolValue != true,
          data["error"] == nil || data["error"] == .null || data["error"] == .bool(false) else { return [] }
    var images: [GatewayImageAttachment] = []
    var seen: Set<String> = []
    func add(_ value: JSONValue?) {
        guard let image = value?.decode(GatewayImageAttachment.self), image.isValidToolImage,
              seen.insert(image.id).inserted else { return }
        images.append(image)
    }
    func visit(_ value: JSONValue?, depth: Int = 0) {
        guard depth < 16 else { return }
        for block in value?.arrayValue ?? [] {
            if block["type"]?.stringValue == "image" { add(block["attachment"]) }
            else if block["type"]?.stringValue == "tool-result", block["isError"]?.boolValue != true {
                visit(block["content"], depth: depth + 1)
            }
        }
    }
    for value in data["images"]?.arrayValue ?? [] { add(value) }
    visit(data["message"]?["content"] ?? data["content"])
    let meta = data["meta"]
    let candidates = meta?["kind"]?.stringValue == "dsh-image-gen-batch" ? meta?["images"]?.arrayValue ?? [] : [meta].compactMap { $0 }
    for value in candidates where value["kind"]?.stringValue == "dsh-image-gen" { add(value["attachment"]) }
    return images
}
