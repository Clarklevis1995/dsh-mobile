import Foundation
import MachO
import DeepSeekHarnessShared

/// 只读本进程已签名主程序的 entitlement。iOS 没有公开的 SecTask 接口。
/// 只接受当前 iPhone 使用的薄 64 位 Mach-O 和明确的签名值，任何未知格式均停用远程推送。
enum SignedPushEnvironment {
    static let current: String? = {
        #if targetEnvironment(simulator)
        #if DEBUG
        return "sandbox"
        #else
        return nil
        #endif
        #else
        guard let url = Bundle.main.executableURL,
              let image = try? Data(contentsOf: url, options: .alwaysMapped),
              let values = entitlements(in: image) else { return nil }
        return environment(in: values, bundle: Bundle.main.bundleIdentifier)
        #endif
    }()

    static func environment(in values: [String: Any], bundle: String?) -> String? {
        guard let aps = values["aps-environment"] as? String,
              let environment = GatewayPush.shared.apnsEnvironment(entitlement: aps),
              let bundle, !bundle.isEmpty else { return nil }
        if environment == "production" {
            guard bundle == "com.lichaofan.dshmobile",
                  values["com.apple.developer.devicecheck.appattest-environment"] as? String == "production" else { return nil }
        } else if bundle == "com.lichaofan.dshmobile" { return nil }
        return environment
    }

    static func entitlements(in image: Data) -> [String: Any]? {
        // Load commands use native byte order. Code signature blobs use network byte order.
        image.withUnsafeBytes { bytes -> [String: Any]? in
            func word(_ offset: Int) -> UInt32 {
                bytes.loadUnaligned(fromByteOffset: offset, as: UInt32.self)
            }
            let header = MemoryLayout<mach_header_64>.size
            guard bytes.count >= header, word(0) == MH_MAGIC_64 else { return nil }
            var offset = header
            let end = header + Int(word(20))
            guard end <= bytes.count else { return nil }
            for _ in 0..<Int(word(16)) {
                guard offset + 8 <= end else { return nil }
                let length = Int(word(offset + 4))
                guard length >= 8, offset + length <= end else { return nil }
                defer { offset += length }
                guard word(offset) == LC_CODE_SIGNATURE else { continue }
                guard length >= 16 else { return nil }
                let start = Int(word(offset + 8)), size = Int(word(offset + 12))
                guard start >= end, size >= 12, start + size <= bytes.count,
                      word(start).bigEndian == 0xfade0cc0 else { return nil }
                let total = Int(word(start + 4).bigEndian)
                let count = Int(word(start + 8).bigEndian)
                guard total <= size, 12 + count * 8 <= total else { return nil }
                for i in 0..<count {
                    let index = start + 12 + i * 8
                    guard word(index).bigEndian == 5 else { continue } // CSSLOT_ENTITLEMENTS
                    let slot = start + Int(word(index + 4).bigEndian)
                    guard slot >= start + 12 + count * 8, slot + 8 <= start + total,
                          word(slot).bigEndian == 0xfade7171 else { return nil }
                    let span = Int(word(slot + 4).bigEndian)
                    guard span > 8, span <= 65_536, slot + span <= start + total else { return nil }
                    let plist = image.subdata(in: (slot + 8)..<(slot + span))
                    return try? PropertyListSerialization.propertyList(from: plist, format: nil) as? [String: Any]
                }
            }
            return nil
        }
    }
}
