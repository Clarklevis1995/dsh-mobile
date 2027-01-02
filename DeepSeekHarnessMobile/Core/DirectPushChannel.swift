import CryptoKit
import DeviceCheck
import Foundation
import Security
import DeepSeekHarnessShared

// 仅保留本次控制连接的公钥和挑战值。Apple 平台负责原生加密，协议字段由 KMP 生成。
final class PushEnvelope {
    private let key: SecKey
    private let keyID: String
    private let challenge: String
    private var sequence: Int64 = 0

    init?(pin: String, device: String, capabilities: [String]) {
        func decode(_ text: String) -> Data? {
            let base64 = text.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
            return Data(base64Encoded: base64 + String(repeating: "=", count: (4 - base64.count % 4) % 4))
        }
        guard let offer = GatewayPush.shared.encryptionOffer(capabilities: capabilities, device: device),
              let raw = decode(offer.publicKey), PushPilot.hex(Data(SHA256.hash(data: raw))) == pin,
              let signer = try? Curve25519.Signing.PublicKey(rawRepresentation: raw),
              let signature = decode(offer.signature),
              signer.isValidSignature(signature, for: Data(offer.signedText.utf8)),
              let der = decode(offer.encryptionKey),
              let key = SecKeyCreateWithData(der as CFData, [
                kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPublic
              ] as CFDictionary, nil), SecKeyGetBlockSize(key) == 384,
              SecKeyIsAlgorithmSupported(key, .encrypt, .rsaEncryptionOAEPSHA256) else { return nil }
        self.key = key
        keyID = PushPilot.hex(Data(SHA256.hash(data: der)))
        challenge = offer.challenge
    }

    // RFC 7516 compact JWE. 加密失败时丢弃，禁止回退到明文。
    func seal(_ payload: String) -> String? {
        func encode(_ data: Data) -> String {
            data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
                .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        }
        sequence += 1
        let header = GatewayPush.shared.protectedHeader(keyId: keyID, challenge: challenge, sequence: sequence)
        let aad = encode(Data(header.utf8))
        let cek = SymmetricKey(size: .bits256)
        let raw = cek.withUnsafeBytes { Data($0) }
        guard let wrapped = SecKeyCreateEncryptedData(key, .rsaEncryptionOAEPSHA256, raw as CFData, nil),
              let box = try? AES.GCM.seal(Data(payload.utf8), using: cek, authenticating: Data(aad.utf8)) else { return nil }
        let compact = [aad, encode(wrapped as Data), encode(Data(box.nonce)), encode(box.ciphertext), encode(box.tag)]
            .joined(separator: ".")
        return GatewayPush.shared.encryptedRequest(jwe: compact)
    }
}

/// 每台配对设备独立登记。网关只能拿到绑定其公钥的订阅凭证。
@MainActor
final class DirectPushChannel {
    let environment: String
    private let envelope: PushEnvelope
    private var renewal: Task<Void, Never>?
    private let origin: String
    private let gateway: String
    private let device: String
    private let account: URL
    private var subscription: String?
    private(set) var ready = false
    private(set) var failure: String?
    private var pending: Task<Void, Never>?
    private static let session = URLSession(configuration: .ephemeral, delegate: GatewayRedirectBlocker(), delegateQueue: nil)

    #if DEBUG && targetEnvironment(simulator)
    static var testSigner: Curve25519.Signing.PrivateKey?
    #endif

    init?(gateway: String, device: String, environment: String, capabilities: [String]) {
        guard let origin = GatewayPush.shared.relayOrigin(environment: environment),
              let envelope = PushEnvelope(pin: gateway, device: device, capabilities: capabilities) else { return nil }
        self.envelope = envelope
        self.environment = environment
        self.origin = origin
        self.gateway = gateway
        self.device = device
        // 保留已登记的沙盒钥匙串条目。生产凭证使用独立命名空间。
        let namespace = environment == "sandbox" ? "whaleness" : "whaleness-production"
        account = URL(string: "push-attest://\(namespace)/\(gateway)/\(device)")!
    }

    private func post(_ path: String, _ fields: [String: String], result: String) async throws -> String {
        var request = URLRequest(url: URL(string: origin + "/v2/" + path)!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.timeoutInterval = 10
        request.httpBody = try JSONEncoder().encode(fields)
        let (data, response) = try await Self.session.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let value = try JSONDecoder().decode([String: String].self, from: data)[result] else {
            throw NSError(domain: "push." + path, code: (response as? HTTPURLResponse)?.statusCode ?? 0)
        }
        return value
    }

    private struct Identity: Codable {
        let key: String
        let grant: String
    }

    private func register(_ snapshot: String) async throws -> String {
        let store = SystemGatewayCredentialStore.shared
        var identity: Identity?
        let key: String
        #if DEBUG && targetEnvironment(simulator)
        guard let signer = Self.testSigner else { throw URLError(.userAuthenticationRequired) }
        key = "simulator"
        #else
        let service = DCAppAttestService.shared
        guard service.isSupported else { throw URLError(.userAuthenticationRequired) }
        if let stored = try await store.loadToken(for: account) {
            identity = try JSONDecoder().decode(Identity.self, from: Data(stored.utf8))
        }
        if let identity { key = identity.key }
        else { key = try await service.generateKey() }
        #endif
        let challenge = try await post("challenge", ["gateway": gateway, "device": device, "apnsEnvironment": environment], result: "challenge")
        guard let payload = GatewayPush.shared.enrollmentPayload(environment: environment, gateway: gateway, device: device,
                keyId: key, challenge: challenge, snapshot: snapshot, subscription: identity?.grant) else {
            throw URLError(.badURL)
        }
        let data = Data(payload.utf8)
        let proof: String
        #if DEBUG && targetEnvironment(simulator)
        proof = try PushPilot.hex(signer.signature(for: data))
        #else
        let digest = Data(SHA256.hash(data: data))
        if identity != nil {
            proof = try await service.generateAssertion(key, clientDataHash: digest).base64EncodedString()
        } else {
            proof = try await service.attestKey(key, clientDataHash: digest).base64EncodedString()
        }
        #endif
        let grant = try await post("register", ["payload": payload, "proof": proof], result: "subscription")
        #if !targetEnvironment(simulator)
        if identity?.grant != grant {
            let saved = try JSONEncoder().encode(Identity(key: key, grant: grant))
            try await store.saveToken(String(decoding: saved, as: UTF8.self), for: account)
        }
        #endif
        return grant
    }

    deinit { renewal?.cancel() }

    private func seal(_ snapshot: String) -> String? {
        guard let frame = GatewayPush.shared.directFrame(snapshot: snapshot, subscription: subscription, environment: environment) else { return nil }
        return envelope.seal(frame)
    }

    // 用户主动停用才撤销；系统断线和后台挂起保留订阅。
    func endRegistration() -> String? {
        renewal?.cancel()
        let snapshot = GatewayPush.shared.unregister()
        let previous = pending
        Task {
            await previous?.value
            if subscription != nil { _ = try? await register(snapshot) }
        }
        return seal(snapshot)
    }

    // 按顺序更新设备、活动与范围。测试、ACK 和注销也必须加密。
    func enqueue(_ snapshot: String, write: @escaping (String) -> Void, failed: @escaping (String) -> Void) {
        guard let fields = try? JSONSerialization.jsonObject(with: Data(snapshot.utf8)) as? [String: String],
              let type = fields["type"] else { return }
        if type == "push-register" || type == "push-unregister" {
            renewal?.cancel()
            ready = false
            failure = nil
        }
        let previous = pending
        pending = Task { [weak self] in
            await previous?.value
            guard let self, !Task.isCancelled else { return }
            switch type {
            case "push-register":
                do {
                    subscription = try await register(snapshot)
                    ready = true
                    failure = nil
                } catch {
                    let cause = error as NSError
                    failure = "\(cause.domain) \(cause.code)"
                    ready = false
                }
                renewal?.cancel()
                let seconds = ready ? Int(GatewayPush.shared.renewalIntervalSeconds) : 300
                renewal = Task { [weak self] in
                    do { try await Task.sleep(for: .seconds(seconds)) } catch { return }
                    self?.enqueue(snapshot, write: write, failed: failed)
                }
                guard ready else { return }
            case "push-unregister":
                renewal?.cancel()
                ready = false
                if let frame = seal(snapshot) { write(frame) }
                if subscription != nil { _ = try? await register(snapshot) }
                subscription = nil
                return
            default: break
            }
            guard let frame = seal(snapshot) else {
                if let id = fields["requestId"] { failed(id) }
                return
            }
            write(frame)
        }
    }
}
