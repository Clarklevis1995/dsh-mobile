import Foundation
import DeepSeekHarnessShared

enum GatewayAddressMethod: String, CaseIterable, Codable {
    case lan = "LAN"
    case publicNetwork = "PUBLIC"
    case tailscale = "TAILSCALE"

    init(endpoint: String) {
        self = Self(rawValue: DeepSeekHarnessShared.GatewayIdentity.shared.connectionMethodKey(endpoint: endpoint))
            ?? .publicNetwork
    }

    var title: String {
        switch self {
        case .lan: String(localized: "局域网")
        case .publicNetwork: String(localized: "公网")
        case .tailscale: "Tailscale"
        }
    }
}

struct GatewayProfile: Codable, Identifiable, Equatable {
    var id: String = UUID().uuidString
    var pushKeyId: String?
    var gatewayId: String?
    var gatewayName: String
    var alias: String?
    var endpoints: [String]
    var preferredEndpoint: String?
    var remoteDeviceId: String?
    var lastConnectedAt: Date?
    var deviceKind: String = "desktopcomputer"
    var recentSuccessfulEndpoints: [String]?
    var selectedConnectionMethod: GatewayAddressMethod?

    var displayName: String { alias?.isEmpty == false ? alias! : gatewayName }
    var connectionEndpoints: [String] {
        var result: [String] = []
        for value in [preferredEndpoint].compactMap({ $0 }) + (recentSuccessfulEndpoints ?? []) + endpoints where endpoints.contains(value) {
            if !result.contains(value) { result.append(value) }
        }
        return result
    }

    func endpoints(for method: GatewayAddressMethod) -> [String] {
        connectionEndpoints.filter { GatewayAddressMethod(endpoint: $0) == method }
    }

    var startupEndpoint: String {
        selectedConnectionMethod.flatMap { endpoints(for: $0).first } ?? connectionEndpoints[0]
    }

    mutating func applyPairingEndpoints(_ addresses: [String]) {
        endpoints = DeepSeekHarnessShared.GatewayIdentity.shared.mergePairingEndpoints(
            scanned: addresses, saved: gatewayId == nil ? [] : connectionEndpoints
        )
        preferredEndpoint = addresses.first
        selectedConnectionMethod = nil
        recentSuccessfulEndpoints = nil
        lastConnectedAt = nil
    }

    mutating func recordConnection(to endpoint: String, at time: Date = .now) {
        guard endpoints.contains(endpoint) else { return }
        let previous = recentSuccessfulEndpoints ?? (lastConnectedAt == nil ? [] : [preferredEndpoint].compactMap { $0 })
        preferredEndpoint = endpoint
        lastConnectedAt = time
        recentSuccessfulEndpoints = [endpoint] + previous.filter {
            $0 != endpoint && endpoints.contains($0)
        }
    }
}

enum GatewayIdentity {
    static func isValid(_ value: String) -> Bool {
        value.range(of: "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$", options: .regularExpression) != nil
    }

    static func validate(expected: String?, received: String?) throws {
        if let received, !isValid(received) { throw GatewayProfileError.identity }
        if let expected, expected.lowercased() != received?.lowercased() {
            throw GatewayProfileError.identity
        }
    }

    static func endpoint(_ value: String) throws -> String {
        guard value.count <= 2048, var parts = URLComponents(string: value),
              let host = parts.host?.lowercased(), !host.isEmpty,
              parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil,
              !["0.0.0.0", "::", "[::]"].contains(host) else { throw GatewayProfileError.address }
        let scheme = parts.scheme?.lowercased()
        guard scheme == "ws" || scheme == "wss" else { throw GatewayProfileError.address }
        if scheme == "ws", !isLocal(host) { throw GatewayProfileError.address }
        parts.scheme = scheme
        parts.host = host
        if parts.path.isEmpty { parts.path = "/ws/mobile" }
        guard let url = parts.url else { throw GatewayProfileError.address }
        return url.absoluteString
    }

    static func isLocal(_ host: String) -> Bool {
        let host = host.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "[]"))
        if host == "localhost" || host == "::1" || host.hasSuffix(".local") { return true }
        if host.contains(":"), host.hasPrefix("fc") || host.hasPrefix("fd") || host.hasPrefix("fe80:") { return true }
        let parts = host.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4 else { return false }
        let octets = parts.compactMap { Int($0) }
        guard octets.count == 4, octets.allSatisfy({ (0...255).contains($0) }) else { return false }
        return octets[0] == 10 || octets[0] == 127 ||
            // Tailscale 使用的共享地址段 100.64.0.0/10，不属于公网地址。
            (octets[0] == 100 && (64...127).contains(octets[1])) ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 172 && (16...31).contains(octets[1])) ||
            (octets[0] == 169 && octets[1] == 254)
    }

    static func endpoints(_ payload: GatewayPairingPayload) throws -> [String] {
        guard (payload.endpoints?.count ?? 0) <= 16 else { throw GatewayProfileError.address }
        var values: [String] = []
        for raw in [payload.publicUrl] + (payload.endpoints ?? []) {
            let value = try endpoint(raw)
            if !values.contains(value) { values.append(value) }
        }
        guard values.count <= 16 else { throw GatewayProfileError.address }
        return values
    }
}

enum GatewayProfileError: LocalizedError {
    case identity, address, conflict
    var errorDescription: String? {
        switch self {
        case .identity: String(localized: "网关身份缺失、无效或与已保存的主机不一致。连接已停止，请确认主机后重新配对。")
        case .address: String(localized: "网关地址无效或候选地址超过 16 个。公网连接必须使用 WSS，地址不能包含账号、查询参数或片段。")
        case .conflict: String(localized: "此网关身份已属于另一条主机记录，请从主机列表选择原记录后重新配对。")
        }
    }
}
