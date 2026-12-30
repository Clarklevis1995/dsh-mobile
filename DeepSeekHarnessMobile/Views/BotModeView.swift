import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import Combine
import CryptoKit
import DeepSeekHarnessShared

@MainActor
final class BotModeModel: ObservableObject {
    @Published var teamNotice: String?
    let uploads: FileUploadController
    @Published private(set) var attachmentError: String?
    private var submittedFileIDs: [String: [String]] = [:]
    private(set) var viewportRevision = 0
    @Published private(set) var snapshot: SharedBotSnapshot {
        willSet { viewportRevision &+= 1 }
    }
    #if DEBUG
    @Published private(set) var testConnectionState = ""
    func pairForUITest(_ raw: String) throws { gateway.connectForPairing(try PairingPayloadParser.parse(raw)) }
    #endif
    #if DEBUG
    private var designFixture = false
    func loadDesignFixture() {
        designFixture = true
        let scenario = ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] ?? "normal"
        let fixture = ["loading", "error"].contains(scenario) ? "empty" : scenario
        var json = Self.designFixtures[["sent-stack", "image-voice", "sent-caption"].contains(fixture) ? "images" : fixture] ?? Self.designFixtures["normal"]!
        if scenario == "unconfirmed",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any] {
            object["histories"] = ["chief": [["id": "later", "kind": "bot", "text": "后续回复仍然保留"]]] // i18n-ignore: 异常发送验收
            object["optimistic"] = ["chief": [["id": "bot-5", "kind": "user", "afterMessageId": "",
                "text": "请核对这条消息的发送状态，看看后面的对话能不能正常显示。"]]] // i18n-ignore: 异常发送验收
            if let data = try? JSONSerialization.data(withJSONObject: object) { json = String(decoding: data, as: UTF8.self) }
        }
        if scenario == "image-voice",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any] {
            let image = ["attachmentId": "single", "sessionId": "chief"]
            object["histories"] = ["chief": [["id": "single", "kind": "user", "text": "", "images": [image]]]]
            if let data = try? JSONSerialization.data(withJSONObject: object) { json = String(decoding: data, as: UTF8.self) }
        }
        if scenario == "sent-caption",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any] {
            let items: [[String: Any]] = [
                ["id": "quoted", "kind": "user", "text": "> 之前的回复\n\n请看这里", // i18n-ignore: 引用配图验收
                 "images": [["attachmentId": "quoted", "sessionId": "chief"]]],
                ["id": "caption", "kind": "user", "text": "请看看这张图片，按顺序列出图中值得注意的细节。", // i18n-ignore: 长说明配图验收
                 "images": [["attachmentId": "caption", "sessionId": "chief"]]]
            ]
            object["histories"] = ["chief": items]
            if let data = try? JSONSerialization.data(withJSONObject: object) { json = String(decoding: data, as: UTF8.self) }
        }
        if scenario == "sent-stack",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any] {
            let photos = (1...4).map { ["attachmentId": "stack-\($0)", "sessionId": "chief", "name": "\($0).png"] }
            let items: [[String: Any]] = [
                ["id": "pair", "kind": "user", "text": "", "images": Array(photos.prefix(2))],
                ["id": "many", "kind": "user", "text": "看看这组图片", "images": photos] // i18n-ignore: 多图验收样本
            ]
            object["histories"] = ["chief": items, "room": items]
            if let data = try? JSONSerialization.data(withJSONObject: object) { json = String(decoding: data, as: UTF8.self) }
        }
        if scenario == "hidden-member" || scenario == "camera" || scenario.hasPrefix("conversation"),
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any],
           var cached = object["snapshot"] as? [String: Any],
           let chats = cached["chats"] as? [[String: Any]] {
            cached["chats"] = chats.map { chat in
                var chat = chat
                if chat["id"] as? String == "researcher" { chat["hidden"] = true }
                if chat["id"] as? String == "room" { chat["memberIds"] = ["chief", "researcher"] }
                if scenario == "camera", let id = chat["id"] { chat["sessionId"] = id }
                return chat
            }
            if scenario == "conversation", let team = cached["chats"] as? [[String: Any]] {
                cached["chats"] = team + (1...24).map { ["id": "extra-\($0)", "name": "测试成员 \($0)", "role": "菜单滚动验证"] } // i18n-ignore: 隔离 UI 验收的主机样本
            }
            object["snapshot"] = cached
            if let data = try? JSONSerialization.data(withJSONObject: object) {
                json = String(decoding: data, as: UTF8.self)
            }
        }
        if scenario == "tables",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any] {
            let source = (1...6).map { index in
                let columns = (1...8).map { "第\(index)表第\($0)列" }.joined(separator: "|") // i18n-ignore: 固定中文长表格测试样本
                let rows = (1...(index == 6 ? 2 : 18)).map { row in
                    "|任务\(row)|长文本检查与验证，确认不同字号和宽度下都可横向浏览|进行中|待确认|准备中|已完成|等待|备注|" // i18n-ignore: 固定中文长表格测试样本
                }.joined(separator: "\n")
                return "## 第\(index)项\n\n|\(columns)|\n|---|---|---|---|---|---|---|---|\n\(rows)" // i18n-ignore: 固定中文长表格测试样本
            }.joined(separator: "\n\n")
            func reply(_ id: String, _ text: String) -> [String: Any] {
                ["id": id, "kind": "bot", "botId": "chief", "sessionId": "chief", "turn": 1, "text": text]
            }
            object["histories"] = ["chief": [reply("intro", "以下是各项进展"), reply("tables", source)]] // i18n-ignore: 固定中文长表格测试样本
            if let data = try? JSONSerialization.data(withJSONObject: object) {
                json = String(decoding: data, as: UTF8.self)
            }
        }
        if scenario == "scroll" || scenario == "scroll-profile",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any] {
            let profile = scenario == "scroll-profile"
            object["histories"] = ["chief": (1...(profile ? 96 : 24)).map { index in
                let text = profile
                    ? "历史消息 \(index)\n\n- **验证 Markdown 布局**，打开 `reports/report-\(index).md`。\n- [报告](https://example.com/report/\(index)) 包含两段正文。\n\n历史消息滚动时，标题、列表、链接和行内代码应保持同样的格式。" // i18n-ignore: 固定中文滚动测试样本
                    : "历史消息 \(index)\n\n用于验证离开会话底部后，可以一键回到最新消息。" // i18n-ignore: 固定中文滚动测试样本
                return ["id": "scroll-\(index)", "kind": "bot", "botId": "chief", "text": text]
            }]
            if let data = try? JSONSerialization.data(withJSONObject: object) {
                json = String(decoding: data, as: UTF8.self)
            }
        }
        if scenario == "role-keyboard",
           var object = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any],
           var cached = object["snapshot"] as? [String: Any] {
            cached["roleSettingsSupported"] = true
            object["snapshot"] = cached
            if let data = try? JSONSerialization.data(withJSONObject: object) {
                json = String(decoding: data, as: UTF8.self)
            }
        }
        let preview = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any]
        if let image = preview?["previewImageBase64"] as? String { designImageData = Data(base64Encoded: image) }
        _ = core.restoreCacheJson(json: json)
        let activation = core.activate(supported: true, connected: scenario != "empty")
        snapshot = activation.snapshot
        if scenario == "live-work", let work = preview?["previewWork"],
           let requestID = activation.requests.first(where: { $0.payload.contains("\"endpoint\":\"state\"") })?.correlationId,
           let data = try? JSONSerialization.data(withJSONObject: [
               "kind": "bot-result", "requestId": requestID, "endpoint": "state",
               "value": ["revision": 1, "unchanged": true, "work": work]
           ]) {
            snapshot = core.acceptJson(json: String(decoding: data, as: UTF8.self)).snapshot
        }
        if ["page-parity", "approval"].contains(scenario), let value = preview?["previewState"],
           let requestID = activation.requests.first(where: { $0.payload.contains("\"endpoint\":\"state\"") })?.correlationId,
           let data = try? JSONSerialization.data(withJSONObject: [
               "kind": "bot-result", "requestId": requestID, "endpoint": "state", "value": value
           ]) {
            snapshot = core.acceptJson(json: String(decoding: data, as: UTF8.self)).snapshot
        }
        if scenario == "teams" || scenario.hasPrefix("conversation") || scenario == "camera" || scenario == "hidden-member",
           let request = activation.requests.first(where: { $0.payload.contains("bot-subscribe") }),
           let id = request.correlationId {
            let capabilities = scenario == "hidden-member" ? #""write-state","bot-conversations","room-avatars""# :
                scenario == "teams" ? #""bot-conversations","bot-sections","bot-section-delete""# : scenario == "camera" ? #""bot-attachments""# : #""bot-conversations","bot-creation","bot-room-rename","bot-room-avatar""#
            snapshot = core.acceptJson(json: "{\"kind\":\"bot-subscribed\",\"requestId\":\"\(id)\",\"hello\":{\"capabilities\":[\(capabilities)]}}").snapshot
        }
        if scenario == "error" {
            for request in activation.requests {
                if let id = request.correlationId { snapshot = core.requestFailed(requestId: id, code: "bot-timeout").snapshot }
            }
        }
    }
    // 由 scripts/sync-bot-design-fixture.py 从可读 JSON 生成，仅用于 Debug 验收。
    private static let designFixtures: [String: String] = [
        "teams": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJoYXNTZWN0aW9uTGlzdCI6IHRydWUsCiAgICAic2VjdGlvbnMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiZGV2IiwKICAgICAgICAibmFtZSI6ICLkuqflk4HnoJTlj5EiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiYXJ0IiwKICAgICAgICAibmFtZSI6ICLop4bop4norr7orqEiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAib3BzIiwKICAgICAgICAibmFtZSI6ICLlhoXlrrnov5DokKXkuI7luILlnLrlk4HniYzlop7plb/lm6LpmJ/plb/lkI3np7DmtYvor5UiCiAgICAgIH0KICAgIF0sCiAgICAiY2hhdHMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJvb20iLAogICAgICAgICJuYW1lIjogIuaIkeeahOWGhemYgSIsCiAgICAgICAgInJvb20iOiB0cnVlLAogICAgICAgICJwcmV2aWV3IjogIuaUtuWIsOWVpu+8jOe7leWPo+S7pOivhuWIq+WujOaIkOOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJxYSIsCiAgICAgICAgIm5hbWUiOiAi5bCP5qmYIiwKICAgICAgICAicm9sZSI6ICLmtYvor5Xlt6XnqIvluIgiLAogICAgICAgICJzZWN0aW9uSWQiOiAiZGV2IiwKICAgICAgICAicHJldmlldyI6ICLmtYvor5Xlt6XnqIvluIgiLAogICAgICAgICJpbWFnZSI6ICJkYXRhOmltYWdlL3N2Zyt4bWw7YmFzZTY0LFBITjJaeUJ3Y21WelpYSjJaVUZ6Y0dWamRGSmhkR2x2UFNKdWIyNWxJaUJ2ZG1WeVpteHZkejBpZG1semFXSnNaU0lnYzNSNWJHVTlJbVJwYzNCc1lYazZJR0pzYjJOck95SWdkMmxrZEdnOUlqVTJJaUJvWldsbmFIUTlJalUySWlCMmFXVjNRbTk0UFNJd0lEQWdOVFlnTlRZaUlHWnBiR3c5SW01dmJtVWlJSGh0Ykc1elBTSm9kSFJ3T2k4dmQzZDNMbmN6TG05eVp5OHlNREF3TDNOMlp5SStDanhuSUdsa1BTSW1Jekl6TURzbUl6RXpOanNtSXpFME5Uc21Jekl6TVRzbUl6RTFORHNtSXpFek1qc2dRbTkwSUM4Z0ppTXlNams3SmlNeE9EazdKaU14TmpJN0ppTXlNekk3SmlNeE56YzdKaU14TmpFN0lDOGdjMkYxWTJWeUlqNEtQSEJoZEdnZ2FXUTlJbFpsWTNSdmNpSWdaRDBpVFRJMUxqSWdNVEl1TnpFeVRESTRMamsxTWlBeE1pNDNOamhNTXpJdU56QTBJREV6TGpnek1rd3pOUzR4TVRJZ01UVXVNak15VERNM0xqQTNNaUF4Tmk0NU5qaE1Nemd1TmpRZ01UZ3VPVEk0VERRd0xqQTBJREl4TGpRME9FdzBNeTQ0TkRnZ01qRXVPVFV5VERRMkxqazROQ0F5TWk0Mk1qUk1ORGt1TlRBMElESXpMalV5VERVeExqUTJOQ0F5TkM0Mk9UWk1OVE11TURNeUlESTJMakkyTkV3MU15NDNOaUF5T0M0eU1qUk1OVE11TkRnZ016QXVNVGcwVERVeUxqTTJJRE15TGpFME5FdzFNQzQ1TURRZ016TXVOekV5VERRNExqazBOQ0F6TlM0eU9FdzBOaTQwTWpRZ016WXVPRFE0VERRekxqVTJPQ0F6T0M0ek1EUk1Nell1T0RRNElEUXdMamMyT0V3eU9TNHlNeklnTkRJdU5UQTBUREl4TGpZeE5pQTBNeTR6TkRSTU1UUXVOVFlnTkRNdU1UYzJUREV4TGpRNElEUXlMamM0TkV3NExqWTRJRFF5TGpFeE1rdzJMak00TkNBME1TNHlNVFpNTkM0ME1qUWdOREF1TURrMlRESXVPRFUySURNNExqTTJUREl1TWpRZ016WXVOamhNTWk0MU1pQXpOQzQzTWt3ekxqWTBJRE15TGpjd05FdzFMakUxTWlBek1TNHdNalJNTnk0eU1qUWdNamt1TkV3eE1pNDVPVElnTWpZdU1qWTBUREV6TGpNNE5DQXlNeTQwTURoTU1UUXVNakkwSURJd0xqZzRPRXd4TlM0Mk9DQXhPQzR6TmpoTU1UY3VOREUySURFMkxqUXdPRXd4T1M0d09UWWdNVFV1TURZMFRESXhMakExTmlBeE15NDVORFJNTWpNdU1ERTJJREV6TGpFMlRESTFMaklnTVRJdU56RXlXaUlnWm1sc2JDMXlkV3hsUFNKbGRtVnViMlJrSWlCamJHbHdMWEoxYkdVOUltVjJaVzV2WkdRaUlHWnBiR3c5SWlOR1JrRXpNVVVpTHo0S1BIQmhkR2dnYVdROUlsWmxZM1J2Y2w4eUlpQmtQU0pOTXpjdU1qUWdNVGN1TlRJNFRETTNMalF3T0NBeE55NDBNVFpNTXpjdU56UTBJREUzTGpnd09Fd3pPQzQ0TURnZ01Ua3VNakE0VERNNUxqa3lPQ0F5TVM0M01qaE1OREF1T0RJMElESXlMalUyT0V3ME1DNDRPQ0F5TXk0ME1EaE1Nemt1T1RJNElESTBMak0yVERNNExqSTBPQ0F5TlM0d016Sk1Nell1TlRFeUlESTFMak14TWt3ek5DNDNOellnTWpVdU1UUTBURE0zTGpBeE5pQXlNQzQyTURoTU16Y3VOREE0SURFNExqWTBPRXd6Tnk0eU5DQXhOeTQxTWpoYVRUVXpMakUwTkNBeU5pNDFORFJNTlRNdU56WWdNamd1TWpJMFREVXpMalE0SURNd0xqRTRORXcxTWk0ek1EUWdNekl1TVRRMFREVXdMakEyTkNBek5DNDBORXcwTnk0eU5qUWdNell1TkV3ME15NDRORGdnTXpndU1UTTJURE01TGpreU9DQXpPUzQzTmt3ek5pNHlNeklnTkRBdU9UTTJURE14TGpjMU1pQTBNaTR3TlRaTU1qWXVOalUySURReUxqZzVOa3d5TXk0d01UWWdORE11TWpNeVNERTJMalV5VERFMElEUXpMakV5VERrdU5USWdOREl1TXpNMlREWXVPVFEwSURReExqUTVOa3cwTGpreU9DQTBNQzR6TWt3M0xqSXlOQ0EwTUM0NU9USk1NVEF1TURnZ05ERXVORFJNTVRRZ05ERXVOakE0VERFM0xqTTJJRFF4TGpRNU5rd3lOUzQ0TVRZZ05EQXVORE15VERNMExqVTFNaUF6T0M0ME1UWk1OREl1TmpjeUlETTFMalUyVERRMUxqWTVOaUF6TkM0eE5rdzBPQzQyTmpRZ016SXVOREkwVERVd0xqa3dOQ0F6TUM0M05EUk1OVEl1TVRreUlESTVMak0wTkV3MU1pNDROalFnTWpndU1UWTRURFV6TGpFME5DQXlOaTQxTkRSYUlpQm1hV3hzUFNKaWJHRmpheUlnWm1sc2JDMXZjR0ZqYVhSNVBTSXdMakV5SWk4K0NqeHdZWFJvSUdsa1BTSldaV04wYjNKZk15SWdaRDBpVFRNeExqTTROek1nTWpFdU56YzVOME16TVM0d09EVXpJREl3TGpZeE1Ua2dNamt1T0Rrek9DQXhPUzQ1TVRBeElESTRMamN5TmlBeU1DNHlNVEl4UXpJM0xqVTFPRE1nTWpBdU5URTBNU0F5Tmk0NE5UWTBJREl4TGpjd05UWWdNamN1TVRVNE5DQXlNaTQ0TnpNMFRESTRMalkwTkRjZ01qZ3VOakl3TTBNeU9DNDVORFkzSURJNUxqYzRPREVnTXpBdU1UTTRNaUF6TUM0ME9EazVJRE14TGpNd05pQXpNQzR4T0RjNVF6TXlMalEzTXpjZ01qa3VPRGcxT1NBek15NHhOelUySURJNExqWTVORFFnTXpJdU9EY3pOaUF5Tnk0MU1qWTJURE14TGpNNE56TWdNakV1TnpjNU4xb2lJR1pwYkd3OUluZG9hWFJsSWk4K0NqeHdZWFJvSUdsa1BTSldaV04wYjNKZk5DSWdaRDBpVFRNMkxqYzJNREVnTVRndU5qQXhPRU16Tmk0ME16SXhJREUzTGprd01UWWdNelV1TlRrNE5pQXhOeTQxT1RrNUlETTBMamc1T0RRZ01UY3VPVEkzT1VNek5DNHhPVGd5SURFNExqSTFOVGtnTXpNdU9EazJOU0F4T1M0d09EazBJRE0wTGpJeU5EVWdNVGt1TnpnNU5Vd3pOeTR6T0RNNUlESTJMalV6TkRKRE16Y3VOekV4T1NBeU55NHlNelEwSURNNExqVTBOVFFnTWpjdU5UTTJNU0F6T1M0eU5EVTJJREkzTGpJd09ERkRNemt1T1RRMU9DQXlOaTQ0T0RBeElEUXdMakkwTnpVZ01qWXVNRFEyTmlBek9TNDVNVGsxSURJMUxqTTBOalZNTXpZdU56WXdNU0F4T0M0Mk1ERTRXaUlnWm1sc2JEMGlkMmhwZEdVaUx6NEtQQzluUGdvOEwzTjJaejRLIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImNsaWVudCIsCiAgICAgICAgIm5hbWUiOiAi6Zi/5r6IIiwKICAgICAgICAic2VjdGlvbklkIjogImRldiIsCiAgICAgICAgInByZXZpZXciOiAi5a6i5oi356uv5byA5Y+RIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInBtIiwKICAgICAgICAibmFtZSI6ICLlsI/mu6EiLAogICAgICAgICJyb2xlIjogIuS6p+WTgee7j+eQhiIsCiAgICAgICAgInNlY3Rpb25JZCI6ICJkZXYiLAogICAgICAgICJwcmV2aWV3IjogIuS6p+WTgee7j+eQhiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJ1aSIsCiAgICAgICAgImltYWdlIjogImRhdGE6aW1hZ2Uvc3ZnK3htbDtiYXNlNjQsUEhOMlp5QjRiV3h1Y3owaWFIUjBjRG92TDNkM2R5NTNNeTV2Y21jdk1qQXdNQzl6ZG1jaUlIZHBaSFJvUFNJeE1EQWlJR2hsYVdkb2REMGlNVEF3SWlCMmFXVjNRbTk0UFNJd0lEQWdNVEF3SURFd01DSStQR2NnWm1sc2JDMXlkV3hsUFNKbGRtVnViMlJrSWo0OGNHRjBhQ0JrUFNKTk5EQXVNU0EwTGpSc01TNDFMUzQwSURFdU9TQXVNU0ExTGpJZ01TNHhJREV1T1NBdU9TQXhNeTR5SURFMExqa2dNVGN1TVMwdU9DQTFMaklnTVM0eElERXVPQ0F1T1NBeExqY2dNUzQySUM0M0lESXVOQzB1TkNBeExqa3RPUzQzSURJekxqWWdOUzQySURJekxqY2dMakVnTVM0NUxTNDJJREV1TkMweUxqRWdNUzQ0TFRJdU15QXVOUzB4T1M0NUxURXVPQzB4Tmk0MklERTFMalV0TVM0NUlERXRNUzQ1SUM0ekxUY3RNUzQxTFRJdU5pMHlMakV0TGprdE1pNDBMVEl1T0MweU5DNHhMVEUyTFRFekxqWXRNUzR4TFRFdU5TMHVOUzB4TGprZ0xqUXRNUzQ1SURFdU1pMHhMalVnTVRndU9TMHhNeTQySURjdU1TMHlOQzQySURFdE1TNDNlaUlnWm1sc2JEMGlJemhDTlVOR05pSXZQanh3WVhSb0lHUTlJazAxTWlBM0xqZHNNVFF1TXlBeE5pNHhJREVnTWk0NUlDNHpJRE11TVNBeE9TNDBMVEV1TXlBeUxURXVOQ0F1TnkweUxqTXRMalF0TVNBdU5TQXVOU0F1TlNBeExqa3RMalFnTVM0NUxUa3VPQ0F5TXk0eUlEVXVOU0F5TXk0eElDNHhJRE11TkMweUlESXVOQzB5TGpnZ0xqZ3RNVGt1TkMweUxqRXRNUzQ1SURFdU5DMHhOQzQzSURFMExUSXVOQ0F4TGpRdE15NHpJQzR4TFRRdU55MHhMVEl0TVNBdU5pMHVNaUF6TGpNZ0xqZ2dNaTQ0SUM0eElEVXVNUzB5TGpFZ0xqY3RMamtnTGpRdE1pNDBMVEl1TmkweU1pNDNMUzR6TFM0ekxURXVOQ0F1TWkweExqUWdMamN0TlM0M0lDNDNMVFV1TmkweExqSXRNVFl1TnkweE15NDRJREV0TGpFZ05TNHlJREVnTXk0NExURXVNU0F4TFM0M0lERXVPUzB1TkNBdU5DMHVOQ0F4TGpVZ0xqTWdMalF0TGpRZ01TQXVNaUF4T0MweE1pNDRJRFl1TnkweU15NDFJREF0TVM0NExTNDBMUzQxTFM0ekxURXVPU0F1TkMweUxqUjZJaUJtYVd4c1BTSWpNREF3SWlCbWFXeHNMVzl3WVdOcGRIazlJaTR3TnlJdlBqd3ZaejQ4Y21WamRDQjRQU0l0TXk0MklpQjVQU0l0T1M0MElpQjNhV1IwYUQwaU55NHlJaUJvWldsbmFIUTlJakU0TGpnaUlISjRQU0l6TGpZaUlIUnlZVzV6Wm05eWJUMGlkSEpoYm5Oc1lYUmxLRFV6TGprZ05UTXVOQ2tnY205MFlYUmxLQzB4TUNraUlHWnBiR3c5SWlObVptWWlMejQ4Y21WamRDQjRQU0l0TXk0MklpQjVQU0l0T1M0MElpQjNhV1IwYUQwaU55NHlJaUJvWldsbmFIUTlJakU0TGpnaUlISjRQU0l6TGpZaUlIUnlZVzV6Wm05eWJUMGlkSEpoYm5Oc1lYUmxLRFkxTGpFZ05Ea3VNaWtnY205MFlYUmxLQzB4TUNraUlHWnBiR3c5SWlObVptWWlMejQ4TDNOMlp6ND0iLAogICAgICAgICJuYW1lIjogIuexs+eykiIsCiAgICAgICAgInJvbGUiOiAi6KeG6KeJ6K6+6K6h5biIIiwKICAgICAgICAic2VjdGlvbklkIjogImFydCIsCiAgICAgICAgInByZXZpZXciOiAi6KeG6KeJ6K6+6K6h5biIIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInV4IiwKICAgICAgICAiaW1hZ2UiOiAiZGF0YTppbWFnZS9zdmcreG1sO2Jhc2U2NCxQSE4yWnlCNGJXeHVjejBpYUhSMGNEb3ZMM2QzZHk1M015NXZjbWN2TWpBd01DOXpkbWNpSUhkcFpIUm9QU0l4TURBaUlHaGxhV2RvZEQwaU1UQXdJaUIyYVdWM1FtOTRQU0l3SURBZ01UQXdJREV3TUNJK1BHY2dabWxzYkMxeWRXeGxQU0psZG1WdWIyUmtJajQ4Y0dGMGFDQmtQU0pOTkRBZ05DNHhiREl1TnlBd0lESXVOU0F1T1NBeUlERXVOeUF4TGpFZ01pNHhJQzQxSURJdExqSWdNaTR4TFRJdU1TQTBMakV0TGpRZ01TNDJJREV1TlNBM0xqY2dPUzB6TGpFZ05DNHhMUzR5SURFNExqVWdOQ0F6TGpFZ01TNDJJREl1TkNBeUxqTWdNUzR6SURJdU1TQXVPU0F5TGpZZ05TNDRJRE16TGpRdExqUWdNeTR4TFRFdU15QXpMakV0TWlBeUxqVXRNaTQySURFdU9TMDBNUzQzSURFMUxqY3ROQzR4SUM0M0xURTVMall0TkMwekxqVXRNUzQ1TFRJdU5TMHlMalV0TVM0eUxUSXVNUzB1T0MweUxqWXROUzQzTFRNeUxqa2dMalF0TXk0eElERXRNaTQzSURFdU55MHlMalVnTWk0MExURXVPU0F5T0M0MExURXdMamt0TVM0MUxUa3VNeTB1TnkweExUTXVOUzB6TGpNdExqa3RNUzQ1TFM0MExUSWdMalV0TWk0MklERXVNUzB5TGpFZ01TNDNMVEV1TlhvaUlHWnBiR3c5SWlOR1JqWkNNVUVpTHo0OGNHRjBhQ0JrUFNKTk5EY3VNU0EzTGpKc0xqUWdNQ0F1T0NBeExqWWdMak1nTWkwdU1pQXlMall0TWk0MUlEUXVOeUF4TGpVZ09DNHlJREFnTWlBdU5TQXVOaUF1TVNBeExqVWdMalVnTVMweExqSWdMalF0TVM0ekxTNDBMUzR6TFM0MUxURXVPUzB4TUM0ekxUUXVNUzB4TGpVdE15NHlMVEl1TmlBekxqRXRMamtnTXk0eUxUSXVNaUF5TGpVdE1pNDJlazA0TkM0eUlETXdMamxzTVM0eUlERXVNU0F4TGpVZ015NDJJRFV1TnlBek1pNDBJREFnTWk0MkxURWdNeTQyTFRFZ01TNDFMVE11TVNBekxqSXROQzR5SURFdU9TMDBNQzQySURFMUxUUXVNaUF3TFRFMkxqUXRNeTQyTFRNdU5pMHhMalF0TWk0MkxUSXVNaUF1TlNBdU5DQXhOeTQxSURNdU5DQXpMamd0TVM0eUlEVXRNeTQwSURFdE1TNHpMVFV1TkMwek1DNHpJQzR5TFM0MklETXVNUzB6TGpRZ05EQXVNaTB4TlM0eElESXRNeTQyZWlJZ1ptbHNiRDBpSXpBd01DSWdabWxzYkMxdmNHRmphWFI1UFNJdU1EY2lMejQ4TDJjK1BISmxZM1FnZUQwaUxUUXVNaUlnZVQwaUxURXhMakExSWlCM2FXUjBhRDBpT0M0MElpQm9aV2xuYUhROUlqSXlMakVpSUhKNFBTSTBMaklpSUhSeVlXNXpabTl5YlQwaWRISmhibk5zWVhSbEtEVTFMalVnTmpVdU15a2djbTkwWVhSbEtDMHhNQ2tpSUdacGJHdzlJaU5tWm1ZaUx6NDhjbVZqZENCNFBTSXROQzR5SWlCNVBTSXRNVEV1TURVaUlIZHBaSFJvUFNJNExqUWlJR2hsYVdkb2REMGlNakl1TVNJZ2NuZzlJalF1TWlJZ2RISmhibk5tYjNKdFBTSjBjbUZ1YzJ4aGRHVW9OelF1TWlBMU9DNHpLU0J5YjNSaGRHVW9MVEV3S1NJZ1ptbHNiRDBpSTJabVppSXZQand2YzNablBnPT0iLAogICAgICAgICJuYW1lIjogIuWbouWtkCIsCiAgICAgICAgInJvbGUiOiAi5Lqk5LqS6K6+6K6h5biIIiwKICAgICAgICAic2VjdGlvbklkIjogImFydCIsCiAgICAgICAgInByZXZpZXciOiAi5Lqk5LqS6K6+6K6h5biIIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIm9wczEiLAogICAgICAgICJpbWFnZSI6ICJkYXRhOmltYWdlL3N2Zyt4bWw7YmFzZTY0LFBITjJaeUI0Yld4dWN6MGlhSFIwY0RvdkwzZDNkeTUzTXk1dmNtY3ZNakF3TUM5emRtY2lJSGRwWkhSb1BTSXhNREFpSUdobGFXZG9kRDBpTVRBd0lpQjJhV1YzUW05NFBTSXdJREFnTVRBd0lERXdNQ0krUEdjZ1ptbHNiQzF5ZFd4bFBTSmxkbVZ1YjJSa0lqNDhjR0YwYUNCa1BTSk5ORFVnTWpJdU4ydzJMamNnTGpFZ05pNDNJREV1T1NBMExqTWdNaTQxSURNdU5TQXpMakVnTWk0NElETXVOU0F5TGpVZ05DNDFJRFl1T0NBdU9TQTFMallnTVM0eUlEUXVOU0F4TGpZZ015NDFJREl1TVNBeUxqZ2dNaTQ0SURFdU15QXpMalV0TGpVZ015NDFMVElnTXk0MUxUSXVOaUF5TGpndE15NDFJREl1T0MwMExqVWdNaTQ0TFRVdU1TQXlMall0TVRJZ05DNDBMVEV6TGpZZ015NHhMVEV6TGpZZ01TNDFMVEV5TGpZdExqTXROUzQxTFM0M0xUVXRNUzR5TFRRdU1TMHhMall0TXk0MUxUSXRNaTQ0TFRNdU1TMHhMakV0TXlBdU5TMHpMalVnTWkwekxqWWdNaTQzTFRNZ015NDNMVEl1T1NBeE1DNHpMVFV1TmlBdU55MDFMakVnTVM0MUxUUXVOU0F5TGpZdE5DNDFJRE11TVMwekxqVWdNeTB5TGpRZ015NDFMVElnTXk0MUxURXVOSG9pSUdacGJHdzlJaU5HUmtJd01qQWlMejQ4Y0dGMGFDQmtQU0pOTmpZdU5TQXpNUzR6YkM0ekxTNHlJQzQySUM0M0lERXVPU0F5TGpVZ01pQTBMalVnTVM0MklERXVOU0F1TVNBeExqVXRNUzQzSURFdU55MHpJREV1TWkwekxqRWdMalV0TXk0eExTNHpJRFF0T0M0eElDNDNMVE11TlhwTk9UUXVPU0EwTnk0MGJERXVNU0F6TFM0MUlETXVOUzB5TGpFZ015NDFMVFFnTkM0eExUVWdNeTQxTFRZdU1TQXpMakV0TnlBeUxqa3ROaTQySURJdU1TMDRJREl0T1M0eElERXVOUzAyTGpVZ0xqWXRNVEV1TmlBd0xUUXVOUzB1TWkwNExURXVOQzAwTGpZdE1TNDFMVE11TmkweUxqRWdOQzR4SURFdU1pQTFMakVnTGpnZ055QXVNeUEyTFM0eUlERTFMakV0TVM0NUlERTFMall0TXk0MklERTBMalV0TlM0eElEVXVOQzB5TGpVZ05TNHpMVE11TVNBMExUTWdNaTR6TFRJdU5TQXhMakl0TWk0eGVrMDNMak1nTnpGc0xqY2dMalY2SWlCbWFXeHNQU0lqTURBd0lpQm1hV3hzTFc5d1lXTnBkSGs5SWk0d055SXZQand2Wno0OGNtVmpkQ0I0UFNJdE15NDVJaUI1UFNJdE9TNHlJaUIzYVdSMGFEMGlOeTQ0SWlCb1pXbG5hSFE5SWpFNExqUWlJSEo0UFNJekxqa2lJSFJ5WVc1elptOXliVDBpZEhKaGJuTnNZWFJsS0RVekxqWWdORFVwSUhKdmRHRjBaU2d0TVRRdU5Ta2lJR1pwYkd3OUlpTm1abVlpTHo0OGNtVmpkQ0I0UFNJdE1pNDFJaUI1UFNJdE9TNHhOU0lnZDJsa2RHZzlJalVpSUdobGFXZG9kRDBpTVRndU15SWdjbmc5SWpJdU5TSWdkSEpoYm5ObWIzSnRQU0owY21GdWMyeGhkR1VvTmpZdU1pQTBNQzR6S1NCeWIzUmhkR1VvTFRJMUxqRXBJaUJtYVd4c1BTSWpabVptSWk4K1BDOXpkbWMrIiwKICAgICAgICAibmFtZSI6ICLpnZLmn6AiLAogICAgICAgICJyb2xlIjogIuWGheWuuee8lui+kSIsCiAgICAgICAgInNlY3Rpb25JZCI6ICJvcHMiLAogICAgICAgICJwcmV2aWV3IjogIuWGheWuuee8lui+kSIKICAgICAgfQogICAgXQogIH0sCiAgImhpc3RvcmllcyI6IHsKICAgICJxYSI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJjaGVjayIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5paw54mI5pys55qE5rWL6K+V57uT5p6c5oCO5LmI5qC377yfIiwKICAgICAgICAidGltZU1zIjogMTc5ODUzNjQ4MDAwMAogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJlcG9ydCIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAicWEiLAogICAgICAgICJ0ZXh0IjogIuWbnuW9kua1i+ivleW3sumAmui/h++8jOWPr+S7peWPkeeJiOS6huOAgiIsCiAgICAgICAgInRpbWVNcyI6IDE3OTg1MzY0OTAwMDAKICAgICAgfQogICAgXSwKICAgICJvcHMxIjogWwogICAgICB7CiAgICAgICAgImlkIjogImxvbmciLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogIm9wczEiLAogICAgICAgICJ0ZXh0IjogIui/meaYr+S4gOadoei3qOihjOaYvuekuueahOmVv+a2iOaBr++8jOeUqOS6juajgOafpeWcqOaoquWxj+OAgeeqhOeql+WPo+WSjOaUvuWkp+Wtl+WPt+aXtu+8jOiBiuWkqeWGheWuueOAgeWboumYn+WQjeensOS4juW3peeJjOaYr+WQpuS+neeEtua4heaZsOWPr+ivu+OAgiIsCiAgICAgICAgInRpbWVNcyI6IDE3OTg1MzY0ODAwMDAKICAgICAgfQogICAgXQogIH0sCiAgIm9wdGltaXN0aWMiOiB7fQp9")!, encoding: .utf8)!,
        "normal": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAicHJldmlld1dvcmsiOiB7CiAgICAiYm90cyI6IHsgImNoaWVmIjogeyAidG9vbCI6ICJ3ZWJfc2VhcmNoIiB9IH0sCiAgICAicm9vbXMiOiB7ICJyb29tIjogW3sgImJvdElkIjogInJlc2VhcmNoZXIiLCAidG9vbCI6ICJ3ZWJfZmV0Y2giIH1dIH0KICB9LAogICJzbmFwc2hvdCI6IHsKICAgICJtYWluQm90SWQiOiAiY2hpZWYiLAogICAgInVucmVhZENvdW50cyI6IHsgInJvb20iOiAyIH0sCiAgICAiY2hhdHMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIiwKICAgICAgICAicm9sZSI6ICJDaGllZiBvZiBTdGFmZiDCtyDkvaDnmoTkuKrkurrliqnnkIYiLAogICAgICAgICJwcm9maWxlIjogeyAibW9kZWwiOiAiRGVlcFNlZWstVjQuMS1GbGFzaCIsICJlZmZvcnQiOiAiTG93IiB9LAogICAgICAgICJydW5uaW5nIjogdHJ1ZSwKICAgICAgICAibGFzdEF0IjogMTc5NDgxMDcyMDAwMAogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJvb20iLAogICAgICAgICJuYW1lIjogIkJvdCDmjqXlhaXorqjorroiLAogICAgICAgICJyb29tIjogdHJ1ZSwKICAgICAgICAicHJldmlldyI6ICJDaGllZu+8muaIkeadpeaxh+aAu+acgOe7iOaWueahiOOAgiIsCiAgICAgICAgImxhc3RBdCI6IDE3OTQ4MTA3MjAwMDAKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJyb2xlIjogIueglOeptuWRmCIsCiAgICAgICAgInByZXZpZXciOiAi5oqKIEJvdCDmjqXlhaXmiJHku6znmoQgQVBQIiwKICAgICAgICAicnVubmluZyI6IHRydWUsCiAgICAgICAgImxhc3RBdCI6IDE3OTQ4MTA0ODAwMDAKICAgICAgfQogICAgXSwKICAgICJzY2hlZHVsZXMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiczEiLAogICAgICAgICJ0aXRsZSI6ICLmr4/ml6XnroDmiqUiLAogICAgICAgICJzdGF0dXMiOiAi5q+P5aSpIMK3IENoaWVmIiwKICAgICAgICAibmV4dCI6ICIwODozMCIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJzMiIsCiAgICAgICAgInRpdGxlIjogIumhueebrui/m+Wxleaxh+aAuyIsCiAgICAgICAgInN0YXR1cyI6ICLlt6XkvZzml6UgwrcgQ2hpZWYiLAogICAgICAgICJuZXh0IjogIjE4OjAwIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInMzIiwKICAgICAgICAidGl0bGUiOiAi6LWE5paZ5pW055CGIiwKICAgICAgICAic3RhdHVzIjogIuavj+WRqOS6lCDCtyDnoJTnqbblkZgiLAogICAgICAgICJuZXh0IjogIjE3OjAwIgogICAgICB9CiAgICBdLAogICAgInJlY2VudCI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJkMCIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMSIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMiIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMyIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkNCIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkNSIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkNiIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkNyIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkOCIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkOSIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMTAiLAogICAgICAgICJ0ZXh0IjogIuW3suaVtOeQhuaOpeWFpeaWueahiCIsCiAgICAgICAgImtpbmQiOiAiZG9uZSIsCiAgICAgICAgImNoYXRJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiZDExIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9CiAgICBdCiAgfSwKICAiaGlzdG9yaWVzIjogewogICAgImNoaWVmIjogWwogICAgICB7CiAgICAgICAgImlkIjogIjEiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuS4gOi1t+eci+eci++8jOaAjuS5iOaKiiBCb3Qg5o6l5YWl5oiR5Lus55qEIEFQUO+8nyIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICIyIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJ0ZXh0IjogIuWPr+S7peOAguaIkeaKiuaOpeWFpeW3peS9nOaLhuaIkOS4ieatpe+8mlxuXG4xLiDmjqXlhaXnvZHlhbPpgJrkv6FcbjIuIOWBmuWlveWKqeeQhuS4juiBiuWkqeeVjOmdolxuMy4g6aqM6K+B5raI5oGv5ZCM5q2l5ZKM5pys5Zyw6YCa55+lIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjMiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuWFiOS/neeVmeeOsOWcqOeahOacrOWcsOmAmuefpeWwseWlveOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyZXNlYXJjaC1jcmVhdGVkIiwKICAgICAgICAia2luZCI6ICJldmVudCIsCiAgICAgICAgInRleHQiOiAiIiwKICAgICAgICAiYWN0aXZpdHkiOiAiYm90LWNyZWF0ZWQiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicmVzZWFyY2gtcXVlc3Rpb24iLAogICAgICAgICJraW5kIjogImFuc3dlciIsCiAgICAgICAgInRleHQiOiAiIiwKICAgICAgICAicXVlc3Rpb25BbnN3ZXJzIjogWwogICAgICAgICAgewogICAgICAgICAgICAicXVlc3Rpb24iOiAi5L2g5pyA5YWz5b+D6L+Z5Liq6aG555uu55qE5ZOq5LiA6Z2i77yfIiwKICAgICAgICAgICAgImNob2ljZXMiOiBbCiAgICAgICAgICAgICAgeyAibGV0dGVyIjogIkIiLCAibGFiZWwiOiAi5p625p6E5ZKM5oqA5pyv5a6e546wIiB9LAogICAgICAgICAgICAgIHsgImxldHRlciI6ICJEIiwgImxhYmVsIjogIui3n+WIq+eahOaWueahiOavlCIgfQogICAgICAgICAgICBdCiAgICAgICAgICB9CiAgICAgICAgXQogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJlc2VhcmNoLW1lc3NhZ2VkIiwKICAgICAgICAia2luZCI6ICJldmVudCIsCiAgICAgICAgInRleHQiOiAiIiwKICAgICAgICAiYWN0aXZpdHkiOiAiYm90LW1lc3NhZ2VkIiwKICAgICAgICAiYm90SWQiOiAicmVzZWFyY2hlciIsCiAgICAgICAgIm5hbWUiOiAi56CU56m25ZGYIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjQiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5aW977yM5oiR5Lya5rK/55So546w5pyJ6YCa55+l5pa55byP44CC5a6M5oiQ5ZCO5Zyo6L+Z6YeM5ZGK6K+J5L2g44CCIiwKICAgICAgICAidGltZU1zIjogMTc5NDc5NDU4MDAwMAogICAgICB9CiAgICBdLAogICAgInJvb20iOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAicjEiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi6L+Z5Liq576k55So5p2l5o6o6L+bIEJvdCDmjqXlhaXjgILnoJTnqbblkZjotJ/otKPosIPnoJTvvIzmiJHmnaXmlbTnkIbmlrnmoYjjgIIiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicjIiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuWFiOmHjeeCueehruiupOa2iOaBr+WQjOatpeOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyMyIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAicmVzZWFyY2hlciIsCiAgICAgICAgIm5hbWUiOiAi56CU56m25ZGYIiwKICAgICAgICAidGV4dCI6ICLlt7Lnoa7orqTvvIznp4HogYrlkoznvqTogYrmtojmga/pg73lj6/ku6XpgJrov4fnjrDmnInnvZHlhbPlkIzmraXjgIJcblxu5oiR5q2j5Zyo6KGl5YWF5pat57q/6YeN6L+e55qE6aqM6K+B5pa55qGI44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInI0IiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJ0ZXh0IjogIuaUtuWIsO+8jOe7k+iuuuaIkeS8muaVtOeQhui/m+aOpeWFpeaWueahiOOAgiIKICAgICAgfQogICAgXSwKICAgICJyZXNlYXJjaGVyIjogWwogICAgICB7CiAgICAgICAgImlkIjogInIzIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJ0ZXh0IjogIuW3suehruiupO+8jOengeiBiuWSjOe+pOiBiua2iOaBr+mDveWPr+S7pemAmui/h+eOsOaciee9keWFs+WQjOatpeOAglxuXG7miJHmraPlnKjooaXlhYXmlq3nur/ph43ov57nmoTpqozor4HmlrnmoYjjgIIiCiAgICAgIH0KICAgIF0KICB9LAogICJvcHRpbWlzdGljIjoge30KfQ==")!, encoding: .utf8)!,
        "long": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJ1bnJlYWRDb3VudHMiOiB7ICJyb29tIjogMTAwIH0sCiAgICAiY2hhdHMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIiwKICAgICAgICAicm9sZSI6ICJDaGllZiBvZiBTdGFmZiDCtyDkvaDnmoTkuKrkurrliqnnkIYiLAogICAgICAgICJydW5uaW5nIjogdHJ1ZSwKICAgICAgICAibGFzdEF0IjogMTc5NDgxMDcyMDAwMAogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJvb20iLAogICAgICAgICJuYW1lIjogIkJvdCDmjqXlhaXorqjorroiLAogICAgICAgICJyb29tIjogdHJ1ZSwKICAgICAgICAicHJldmlldyI6ICJDaGllZu+8muaIkeadpeaxh+aAu+acgOe7iOaWueahiOOAgiIsCiAgICAgICAgImxhc3RBdCI6IDE3OTQ4MTA3MjAwMDAKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJyb2xlIjogIui0n+i0o+enu+WKqOerr+mAmuS/oeS4jueVjOmdouiuvuiuoeeahOeglOeptuWRmCIsCiAgICAgICAgInByZXZpZXciOiAi5oqKIEJvdCDmjqXlhaXmiJHku6znmoQgQVBQ77yM5bm25LiU5L+d5oyB5omL5py644CB5bmz5p2/5Lul5Y+K5qiq56uW5bGP55qE55WM6Z2i5ZKM5Lqk5LqS5LiA6Ie077yM5pW055CG5a6M5pW055qE56CU56m26LWE5paZ44CCIiwKICAgICAgICAicnVubmluZyI6IHRydWUsCiAgICAgICAgImxhc3RBdCI6IDE3OTQ4MTA0ODAwMDAKICAgICAgfQogICAgXSwKICAgICJzY2hlZHVsZXMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiczEiLAogICAgICAgICJ0aXRsZSI6ICLmr4/ml6XnroDmiqUiLAogICAgICAgICJzdGF0dXMiOiAi5q+P5aSpIMK3IENoaWVmIiwKICAgICAgICAibmV4dCI6ICIwODozMCIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJzMiIsCiAgICAgICAgInRpdGxlIjogIui3qOW5s+WPsOmhueebrui/m+Wxleaxh+aAu+S4juWujOaVtOi1hOaWmeW9kuahoyIsCiAgICAgICAgInN0YXR1cyI6ICLmr4/kuKrlt6XkvZzml6UgwrcgQ2hpZWYg5LiO56e75Yqo56uv6aG555uu56CU56m25ZGYIiwKICAgICAgICAibmV4dCI6ICIxODowMCIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJzMyIsCiAgICAgICAgInRpdGxlIjogIui1hOaWmeaVtOeQhiIsCiAgICAgICAgInN0YXR1cyI6ICLmr4/lkajkupQgwrcg56CU56m25ZGYIiwKICAgICAgICAibmV4dCI6ICLkuIvlkajkupQgMTc6MDDvvIjmnKzlnLDml7bpl7TvvIkiCiAgICAgIH0KICAgIF0sCiAgICAicmVjZW50IjogWwogICAgICB7CiAgICAgICAgImlkIjogImQwIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQxIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQyIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQzIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ0IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ1IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ2IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ3IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ4IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ5IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQxMCIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMTEiLAogICAgICAgICJ0ZXh0IjogIuW3suaVtOeQhuaOpeWFpeaWueahiCIsCiAgICAgICAgImtpbmQiOiAiZG9uZSIsCiAgICAgICAgImNoYXRJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiCiAgICAgIH0KICAgIF0KICB9LAogICJoaXN0b3JpZXMiOiB7CiAgICAiY2hpZWYiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiMSIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5LiA6LW355yL55yL77yM5oCO5LmI5oqKIEJvdCDmjqXlhaXmiJHku6znmoQgQVBQ77yfIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjIiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5Y+v5Lul44CC5oiR5oqK5o6l5YWl5bel5L2c5ouG5oiQ5LiJ5q2l77yaXG5cbjEuIOaOpeWFpee9keWFs+mAmuS/oVxuMi4g5YGa5aW95Yqp55CG5LiO6IGK5aSp55WM6Z2iXG4zLiDpqozor4Hmtojmga/lkIzmraXlkozmnKzlnLDpgJrnn6UiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiMyIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5YWI5L+d55WZ546w5Zyo55qE5pys5Zyw6YCa55+l5bCx5aW944CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjQiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5aW977yM5oiR5Lya5rK/55So546w5pyJ6YCa55+l5pa55byP44CC5a6M5oiQ5ZCO5Zyo6L+Z6YeM5ZGK6K+J5L2g44CCIgogICAgICB9CiAgICBdLAogICAgInJvb20iOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAicjEiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi6L+Z5Liq576k55So5p2l5o6o6L+bIEJvdCDmjqXlhaXjgILnoJTnqbblkZjotJ/otKPosIPnoJTvvIzmiJHmnaXmlbTnkIbmlrnmoYjjgIIiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicjIiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuWFiOmHjeeCueehruiupOa2iOaBr+WQjOatpeOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyMyIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAicmVzZWFyY2hlciIsCiAgICAgICAgIm5hbWUiOiAi56CU56m25ZGYIiwKICAgICAgICAidGV4dCI6ICLlt7Lnoa7orqTvvIznp4HogYrlkoznvqTogYrmtojmga/pg73lj6/ku6XpgJrov4fnjrDmnInnvZHlhbPlkIzmraXjgIJcblxu5oiR5q2j5Zyo6KGl5YWF5pat57q/6YeN6L+e55qE6aqM6K+B5pa55qGI44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInI0IiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJ0ZXh0IjogIuaUtuWIsO+8jOe7k+iuuuaIkeS8muaVtOeQhui/m+aOpeWFpeaWueahiOOAgiIKICAgICAgfQogICAgXSwKICAgICJyZXNlYXJjaGVyIjogWwogICAgICB7CiAgICAgICAgImlkIjogInIzIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJ0ZXh0IjogIuW3suehruiupO+8jOengeiBiuWSjOe+pOiBiua2iOaBr+mDveWPr+S7pemAmui/h+eOsOaciee9keWFs+WQjOatpeOAglxuXG7miJHmraPlnKjooaXlhYXmlq3nur/ph43ov57nmoTpqozor4HmlrnmoYjjgIIiCiAgICAgIH0KICAgIF0KICB9LAogICJvcHRpbWlzdGljIjoge30KfQ==")!, encoding: .utf8)!,
        "empty": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogbnVsbCwKICAgICJjaGF0cyI6IFtdLAogICAgInNjaGVkdWxlcyI6IFtdLAogICAgInJlY2VudCI6IFtdCiAgfSwKICAiaGlzdG9yaWVzIjoge30sCiAgIm9wdGltaXN0aWMiOiB7fQp9")!, encoding: .utf8)!,
        "images": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJjaGF0cyI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJyb2xlIjogIkNoaWVmIG9mIFN0YWZmIMK3IOS9oOeahOS4quS6uuWKqeeQhiIsCiAgICAgICAgInJ1bm5pbmciOiB0cnVlLAogICAgICAgICJsYXN0QXQiOiAxNzk0ODEwNzIwMDAwCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicm9vbSIsCiAgICAgICAgIm5hbWUiOiAiQm90IOaOpeWFpeiuqOiuuiIsCiAgICAgICAgInJvb20iOiB0cnVlLAogICAgICAgICJwcmV2aWV3IjogIkNoaWVm77ya5oiR5p2l5rGH5oC75pyA57uI5pa55qGI44CCIiwKICAgICAgICAibGFzdEF0IjogMTc5NDgxMDcyMDAwMAogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJlc2VhcmNoZXIiLAogICAgICAgICJuYW1lIjogIueglOeptuWRmCIsCiAgICAgICAgInJvbGUiOiAi56CU56m25ZGYIiwKICAgICAgICAicHJldmlldyI6ICLmioogQm90IOaOpeWFpeaIkeS7rOeahCBBUFAiLAogICAgICAgICJydW5uaW5nIjogdHJ1ZSwKICAgICAgICAibGFzdEF0IjogMTc5NDgxMDQ4MDAwMAogICAgICB9CiAgICBdLAogICAgInNjaGVkdWxlcyI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJzMSIsCiAgICAgICAgInRpdGxlIjogIuavj+aXpeeugOaKpSIsCiAgICAgICAgInN0YXR1cyI6ICLmr4/lpKkgwrcgQ2hpZWYiLAogICAgICAgICJuZXh0IjogIjA4OjMwIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInMyIiwKICAgICAgICAidGl0bGUiOiAi6aG555uu6L+b5bGV5rGH5oC7IiwKICAgICAgICAic3RhdHVzIjogIuW3peS9nOaXpSDCtyBDaGllZiIsCiAgICAgICAgIm5leHQiOiAiMTg6MDAiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiczMiLAogICAgICAgICJ0aXRsZSI6ICLotYTmlpnmlbTnkIYiLAogICAgICAgICJzdGF0dXMiOiAi5q+P5ZGo5LqUIMK3IOeglOeptuWRmCIsCiAgICAgICAgIm5leHQiOiAiMTc6MDAiCiAgICAgIH0KICAgIF0sCiAgICAicmVjZW50IjogWwogICAgICB7CiAgICAgICAgImlkIjogImQwIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQxIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQyIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQzIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ0IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ1IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ2IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ3IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ4IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ5IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQxMCIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMTEiLAogICAgICAgICJ0ZXh0IjogIuW3suaVtOeQhuaOpeWFpeaWueahiCIsCiAgICAgICAgImtpbmQiOiAiZG9uZSIsCiAgICAgICAgImNoYXRJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiCiAgICAgIH0KICAgIF0KICB9LAogICJoaXN0b3JpZXMiOiB7CiAgICAiY2hpZWYiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiMSIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5LiA6LW355yL55yL77yM5oCO5LmI5oqKIEJvdCDmjqXlhaXmiJHku6znmoQgQVBQ77yfIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjIiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5Y+v5Lul44CC5oiR5oqK5o6l5YWl5bel5L2c5ouG5oiQ5LiJ5q2l77yaXG5cbjEuIOaOpeWFpee9keWFs+mAmuS/oVxuMi4g5YGa5aW95Yqp55CG5LiO6IGK5aSp55WM6Z2iXG4zLiDpqozor4Hmtojmga/lkIzmraXlkozmnKzlnLDpgJrnn6UiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiMyIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5YWI5L+d55WZ546w5Zyo55qE5pys5Zyw6YCa55+l5bCx5aW944CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjQiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5aW977yM5oiR5Lya5rK/55So546w5pyJ6YCa55+l5pa55byP44CC5a6M5oiQ5ZCO5Zyo6L+Z6YeM5ZGK6K+J5L2g44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImltYWdlLXJlc3BvbnNlLWNoaWVmIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJzZXNzaW9uSWQiOiAiY2hpZWYiLAogICAgICAgICJ0ZXh0IjogIui/meaYryBBZ2VudCDov5Tlm57nmoTlm77niYfjgIIiLAogICAgICAgICJpbWFnZXMiOiBbCiAgICAgICAgICB7CiAgICAgICAgICAgICJhdHRhY2htZW50SWQiOiAiZml4dHVyZS1wbG90IiwKICAgICAgICAgICAgInNlc3Npb25JZCI6ICJjaGllZiIsCiAgICAgICAgICAgICJtZWRpYVR5cGUiOiAiaW1hZ2UvcG5nIiwKICAgICAgICAgICAgIm5hbWUiOiAiYWdlbnQtY2hhcnQucG5nIiwKICAgICAgICAgICAgIndpZHRoIjogNjQwLAogICAgICAgICAgICAiaGVpZ2h0IjogMzYwCiAgICAgICAgICB9CiAgICAgICAgXQogICAgICB9CiAgICBdLAogICAgInJvb20iOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAicjEiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi6L+Z5Liq576k55So5p2l5o6o6L+bIEJvdCDmjqXlhaXjgILnoJTnqbblkZjotJ/otKPosIPnoJTvvIzmiJHmnaXmlbTnkIbmlrnmoYjjgIIiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicjIiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuWFiOmHjeeCueehruiupOa2iOaBr+WQjOatpeOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyMyIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAicmVzZWFyY2hlciIsCiAgICAgICAgIm5hbWUiOiAi56CU56m25ZGYIiwKICAgICAgICAidGV4dCI6ICLlt7Lnoa7orqTvvIznp4HogYrlkoznvqTogYrmtojmga/pg73lj6/ku6XpgJrov4fnjrDmnInnvZHlhbPlkIzmraXjgIJcblxu5oiR5q2j5Zyo6KGl5YWF5pat57q/6YeN6L+e55qE6aqM6K+B5pa55qGI44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInI0IiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJ0ZXh0IjogIuaUtuWIsO+8jOe7k+iuuuaIkeS8muaVtOeQhui/m+aOpeWFpeaWueahiOOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJpbWFnZS1yZXNwb25zZS1yb29tIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJzZXNzaW9uSWQiOiAicm9vbSIsCiAgICAgICAgInRleHQiOiAi6L+Z5pivIEFnZW50IOi/lOWbnueahOWbvueJh+OAgiIsCiAgICAgICAgImltYWdlcyI6IFsKICAgICAgICAgIHsKICAgICAgICAgICAgImF0dGFjaG1lbnRJZCI6ICJmaXh0dXJlLXBsb3QiLAogICAgICAgICAgICAic2Vzc2lvbklkIjogInJvb20iLAogICAgICAgICAgICAibWVkaWFUeXBlIjogImltYWdlL3BuZyIsCiAgICAgICAgICAgICJuYW1lIjogImFnZW50LWNoYXJ0LnBuZyIsCiAgICAgICAgICAgICJ3aWR0aCI6IDY0MCwKICAgICAgICAgICAgImhlaWdodCI6IDM2MAogICAgICAgICAgfQogICAgICAgIF0KICAgICAgfQogICAgXSwKICAgICJyZXNlYXJjaGVyIjogWwogICAgICB7CiAgICAgICAgImlkIjogInIzIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJ0ZXh0IjogIuW3suehruiupO+8jOengeiBiuWSjOe+pOiBiua2iOaBr+mDveWPr+S7pemAmui/h+eOsOaciee9keWFs+WQjOatpeOAglxuXG7miJHmraPlnKjooaXlhYXmlq3nur/ph43ov57nmoTpqozor4HmlrnmoYjjgIIiCiAgICAgIH0KICAgIF0KICB9LAogICJvcHRpbWlzdGljIjoge30sCiAgInByZXZpZXdJbWFnZUJhc2U2NCI6ICJpVkJPUncwS0dnb0FBQUFOU1VoRVVnQUFBb0FBQUFGb0NBSUFBQUJJVU4wR0FBQUhERWxFUVZSNG5PM2NzVzBjU1JCQTBhWEF6R1F5Q2dZeEFCV0JDRXdRaklJbTQ2RkRuNjZNQTRUREdXZnVyNTUrTDRGdWxQTzdkaGY3OFBYNWZRTUE3dXZIbmM4REFBUVlBQm9DREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ0lBQUEwQkFnQUVnSU1BQUVCQmdBQWdJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFSGk4WGNYNTY2TytBZ0QzY1B6K2VWdmZ3OWZuOTIxWm9ndXd1V1BaR0M4WllOMEZZUFVTTHhaZzZRWGdHaGxlSnNEU0M4Q1ZNcnpHcjZEVkY0Q0xWV1A2QnJ6RUVBR1k2Umk4Q28vZWdOVVhnS3QyWkc2QUowOE5nRldjVTJzeU5NQmo1d1hBY3M2UlRaa1k0Sm1UQW1CZDU3eXlqQXZ3d0JrQmNBSG5zTDdNQ3ZDMDZRQndKZWVreWd3SzhLaTVBSEJKNTVqV0RBb3dBT3hqU29EblBFa0F1TFp6Um5GR0JIaklMQURZeERtZ095TUNEQUM3NlFNODRSa0N3RzdPdWo1OWdBRmdRejgyZjRBQXNLMHpiWkFOR0FBQ0Fnd0Ftd1hZNTg4QXRNSVMyWUFCSVBCWUhBcHdUYTl2VDdjdHZUeS8xMWRZancwWUFIWUtzQytBQVppZzZwRU5HQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJBUVlBQUlDREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ01CamNTaHdQNjl2VDdjdHZUeS8xMWVBLzJNREJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQURRRUNBQVNBZ3dBQVFFR0FBQ0Fnd0FBUUVHQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJCNkxROW5kNjl2VGJVc3Z6Ky8xRllBcGJNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQURRRUNBQVNBZ3dBQVFFR0FBQ0Fnd0FBUUVHQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJBUVlBQUlDREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ0lBQUEwQkFnQUVnSU1BQUVCQmdBQWdJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQjZMUXlkNmZYdTZiZW5sK2IyK0FzQ09iTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJBUVlBQUlDREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ0lBQUEwQkFnQUVnSU1BQUVCQmdBQWdJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQURRRUNBQVNBZ3dBQVFFR0FBQ0Fnd0FBUUVHQUFDQWd3QUFRRUdnTUREMStkM2NlN3QvUFdSbkFzQS8zSDgvbm03T3hzd0FBUUVHQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DZEFwejg4elVBRE9tUkRSZ0FBZ0lNQUFFQkJvRE5BdXhyWUFCYVlZbHN3QUFRRUdBQTJDL0FQb1VHWU04RzJZQUJZTXNBVzRJQjJMQStmWUFCWUVNakFwdy9Rd0RZeWpHZ095TUNQR1FXQU94Z1NIR21CQmdBdGpJb3dFT2VKQUJjMkRHbU5ZTUNQR291QUZ6UE1ha3lzd0k4YlRvQVhNWXhyQy9qQWp4d1JnQ3M3cGhYbG9rQm5qa3BBQloxakd6SzBBQ1BuUmNBYXptbTFtUnVnQ2RQRFlBbEhJTTc4dkQxK1gwYjcvejFVVjhCZ0pVY2c5Tzd3QWE4MEJ3Qm1PTllvUnByYk1CL1dZVUJXRDI5U3diNEh6SU13THJwWFRqQWZ5a3h3T2FPMWJwN2tRRC9teGdEYk9KWU5yclhEREFBTEdTTlgwRUR3TVVJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQUR3TzMrL2dERWVLc1EzeWpEL3dBQUFBQkpSVTVFcmtKZ2dnPT0iCn0=")!, encoding: .utf8)!,
        "markdown-images": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJjaGF0cyI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJyb2xlIjogIkNoaWVmIG9mIFN0YWZmIMK3IOS9oOeahOS4quS6uuWKqeeQhiIsCiAgICAgICAgInJ1bm5pbmciOiB0cnVlLAogICAgICAgICJsYXN0QXQiOiAxNzk0ODEwNzIwMDAwCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicm9vbSIsCiAgICAgICAgIm5hbWUiOiAiQm90IOaOpeWFpeiuqOiuuiIsCiAgICAgICAgInJvb20iOiB0cnVlLAogICAgICAgICJwcmV2aWV3IjogIkNoaWVm77ya5oiR5p2l5rGH5oC75pyA57uI5pa55qGI44CCIiwKICAgICAgICAibGFzdEF0IjogMTc5NDgxMDcyMDAwMAogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJlc2VhcmNoZXIiLAogICAgICAgICJuYW1lIjogIueglOeptuWRmCIsCiAgICAgICAgInJvbGUiOiAi56CU56m25ZGYIiwKICAgICAgICAicHJldmlldyI6ICLmioogQm90IOaOpeWFpeaIkeS7rOeahCBBUFAiLAogICAgICAgICJydW5uaW5nIjogdHJ1ZSwKICAgICAgICAibGFzdEF0IjogMTc5NDgxMDQ4MDAwMAogICAgICB9CiAgICBdLAogICAgInNjaGVkdWxlcyI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJzMSIsCiAgICAgICAgInRpdGxlIjogIuavj+aXpeeugOaKpSIsCiAgICAgICAgInN0YXR1cyI6ICLmr4/lpKkgwrcgQ2hpZWYiLAogICAgICAgICJuZXh0IjogIjA4OjMwIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInMyIiwKICAgICAgICAidGl0bGUiOiAi6aG555uu6L+b5bGV5rGH5oC7IiwKICAgICAgICAic3RhdHVzIjogIuW3peS9nOaXpSDCtyBDaGllZiIsCiAgICAgICAgIm5leHQiOiAiMTg6MDAiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiczMiLAogICAgICAgICJ0aXRsZSI6ICLotYTmlpnmlbTnkIYiLAogICAgICAgICJzdGF0dXMiOiAi5q+P5ZGo5LqUIMK3IOeglOeptuWRmCIsCiAgICAgICAgIm5leHQiOiAiMTc6MDAiCiAgICAgIH0KICAgIF0sCiAgICAicmVjZW50IjogWwogICAgICB7CiAgICAgICAgImlkIjogImQwIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQxIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQyIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQzIiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ0IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ1IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ2IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ3IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ4IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQ5IiwKICAgICAgICAidGV4dCI6ICLlt7LmlbTnkIbmjqXlhaXmlrnmoYgiLAogICAgICAgICJraW5kIjogImRvbmUiLAogICAgICAgICJjaGF0SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImQxMCIsCiAgICAgICAgInRleHQiOiAi5bey5pW055CG5o6l5YWl5pa55qGIIiwKICAgICAgICAia2luZCI6ICJkb25lIiwKICAgICAgICAiY2hhdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJkMTEiLAogICAgICAgICJ0ZXh0IjogIuW3suaVtOeQhuaOpeWFpeaWueahiCIsCiAgICAgICAgImtpbmQiOiAiZG9uZSIsCiAgICAgICAgImNoYXRJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiCiAgICAgIH0KICAgIF0KICB9LAogICJoaXN0b3JpZXMiOiB7CiAgICAiY2hpZWYiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiMSIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5LiA6LW355yL55yL77yM5oCO5LmI5oqKIEJvdCDmjqXlhaXmiJHku6znmoQgQVBQ77yfIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjIiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5Y+v5Lul44CC5oiR5oqK5o6l5YWl5bel5L2c5ouG5oiQ5LiJ5q2l77yaXG5cbjEuIOaOpeWFpee9keWFs+mAmuS/oVxuMi4g5YGa5aW95Yqp55CG5LiO6IGK5aSp55WM6Z2iXG4zLiDpqozor4Hmtojmga/lkIzmraXlkozmnKzlnLDpgJrnn6UiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiMyIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5YWI5L+d55WZ546w5Zyo55qE5pys5Zyw6YCa55+l5bCx5aW944CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjQiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5aW977yM5oiR5Lya5rK/55So546w5pyJ6YCa55+l5pa55byP44CC5a6M5oiQ5ZCO5Zyo6L+Z6YeM5ZGK6K+J5L2g44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogImltYWdlLXJlc3BvbnNlLWNoaWVmIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJzZXNzaW9uSWQiOiAiY2hpZWYiLAogICAgICAgICJ0ZXh0IjogIui/meaYryBBZ2VudCDov5Tlm57nmoTlt6XkvZznm67lvZXlm77niYfjgIJcblxuIVvlt6XkvZznm67lvZXlm77ooahdKC4vY2hhcnRzL3Bsb3QucG5nKSIKICAgICAgfQogICAgXSwKICAgICJyb29tIjogWwogICAgICB7CiAgICAgICAgImlkIjogInIxIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJ0ZXh0IjogIui/meS4que+pOeUqOadpeaOqOi/myBCb3Qg5o6l5YWl44CC56CU56m25ZGY6LSf6LSj6LCD56CU77yM5oiR5p2l5pW055CG5pa55qGI44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInIyIiwKICAgICAgICAia2luZCI6ICJ1c2VyIiwKICAgICAgICAidGV4dCI6ICLlhYjph43ngrnnoa7orqTmtojmga/lkIzmraXjgIIiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicjMiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogInJlc2VhcmNoZXIiLAogICAgICAgICJuYW1lIjogIueglOeptuWRmCIsCiAgICAgICAgInRleHQiOiAi5bey56Gu6K6k77yM56eB6IGK5ZKM576k6IGK5raI5oGv6YO95Y+v5Lul6YCa6L+H546w5pyJ572R5YWz5ZCM5q2l44CCXG5cbuaIkeato+WcqOihpeWFheaWree6v+mHjei/nueahOmqjOivgeaWueahiOOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyNCIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIiwKICAgICAgICAidGV4dCI6ICLmlLbliLDvvIznu5PorrrmiJHkvJrmlbTnkIbov5vmjqXlhaXmlrnmoYjjgIIiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiaW1hZ2UtcmVzcG9uc2Utcm9vbSIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAicmVzZWFyY2hlciIsCiAgICAgICAgIm5hbWUiOiAi56CU56m25ZGYIiwKICAgICAgICAic2Vzc2lvbklkIjogInJvb20iLAogICAgICAgICJ0ZXh0IjogIui/meaYryBBZ2VudCDov5Tlm57nmoTlt6XkvZznm67lvZXlm77niYfjgIJcblxuIVvlt6XkvZznm67lvZXlm77ooahdKC4vY2hhcnRzL3Bsb3QucG5nKSIKICAgICAgfQogICAgXSwKICAgICJyZXNlYXJjaGVyIjogWwogICAgICB7CiAgICAgICAgImlkIjogInIzIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJ0ZXh0IjogIuW3suehruiupO+8jOengeiBiuWSjOe+pOiBiua2iOaBr+mDveWPr+S7pemAmui/h+eOsOaciee9keWFs+WQjOatpeOAglxuXG7miJHmraPlnKjooaXlhYXmlq3nur/ph43ov57nmoTpqozor4HmlrnmoYjjgIIiCiAgICAgIH0KICAgIF0KICB9LAogICJvcHRpbWlzdGljIjoge30sCiAgInByZXZpZXdJbWFnZUJhc2U2NCI6ICJpVkJPUncwS0dnb0FBQUFOU1VoRVVnQUFBb0FBQUFGb0NBSUFBQUJJVU4wR0FBQUhERWxFUVZSNG5PM2NzVzBjU1JCQTBhWEF6R1F5Q2dZeEFCV0JDRXdRaklJbTQ2RkRuNjZNQTRUREdXZnVyNTUrTDRGdWxQTzdkaGY3OFBYNWZRTUE3dXZIbmM4REFBUVlBQm9DREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ0lBQUEwQkFnQUVnSU1BQUVCQmdBQWdJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFSGk4WGNYNTY2TytBZ0QzY1B6K2VWdmZ3OWZuOTIxWm9ndXd1V1BaR0M4WllOMEZZUFVTTHhaZzZRWGdHaGxlSnNEU0M4Q1ZNcnpHcjZEVkY0Q0xWV1A2QnJ6RUVBR1k2Umk4Q28vZWdOVVhnS3QyWkc2QUowOE5nRldjVTJzeU5NQmo1d1hBY3M2UlRaa1k0Sm1UQW1CZDU3eXlqQXZ3d0JrQmNBSG5zTDdNQ3ZDMDZRQndKZWVreWd3SzhLaTVBSEJKNTVqV0RBb3dBT3hqU29EblBFa0F1TFp6Um5GR0JIaklMQURZeERtZ095TUNEQUM3NlFNODRSa0N3RzdPdWo1OWdBRmdRejgyZjRBQXNLMHpiWkFOR0FBQ0Fnd0Ftd1hZNTg4QXRNSVMyWUFCSVBCWUhBcHdUYTl2VDdjdHZUeS8xMWRZancwWUFIWUtzQytBQVppZzZwRU5HQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJBUVlBQUlDREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ01CamNTaHdQNjl2VDdjdHZUeS8xMWVBLzJNREJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQURRRUNBQVNBZ3dBQVFFR0FBQ0Fnd0FBUUVHQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJCNkxROW5kNjl2VGJVc3Z6Ky8xRllBcGJNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQURRRUNBQVNBZ3dBQVFFR0FBQ0Fnd0FBUUVHQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJBUVlBQUlDREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ0lBQUEwQkFnQUVnSU1BQUVCQmdBQWdJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQjZMUXlkNmZYdTZiZW5sK2IyK0FzQ09iTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DQUFBTkFRSUFCSUNEQUFCQVFZQUFJQ0RBQUJBUVlBQUlDREFBQkFRYUFnQUFEUUVDQUFTQWd3QUFRRUdBQUNBZ3dBQVFFR0FBQ0Fnd0FBUUVHZ0lBQUEwQkFnQUVnSU1BQUVCQmdBQWdJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQURRRUNBQVNBZ3dBQVFFR0FBQ0Fnd0FBUUVHQUFDQWd3QUFRRUdnTUREMStkM2NlN3QvUFdSbkFzQS8zSDgvbm03T3hzd0FBUUVHQUFDQWd3QUFRRUdnSUFBQTBCQWdBRWdJTUFBRUJCZ0FBZ0lNQUFFQkJnQUFnSU1BQUVCQm9DZEFwejg4elVBRE9tUkRSZ0FBZ0lNQUFFQkJvRE5BdXhyWUFCYVlZbHN3QUFRRUdBQTJDL0FQb1VHWU04RzJZQUJZTXNBVzRJQjJMQStmWUFCWUVNakFwdy9Rd0RZeWpHZ095TUNQR1FXQU94Z1NIR21CQmdBdGpJb3dFT2VKQUJjMkRHbU5ZTUNQR291QUZ6UE1ha3lzd0k4YlRvQVhNWXhyQy9qQWp4d1JnQ3M3cGhYbG9rQm5qa3BBQloxakd6SzBBQ1BuUmNBYXptbTFtUnVnQ2RQRFlBbEhJTTc4dkQxK1gwYjcvejFVVjhCZ0pVY2c5Tzd3QWE4MEJ3Qm1PTllvUnByYk1CL1dZVUJXRDI5U3diNEh6SU13THJwWFRqQWZ5a3h3T2FPMWJwN2tRRC9teGdEYk9KWU5yclhEREFBTEdTTlgwRUR3TVVJTUFBRUJCZ0FBZ0lNQUFFQkJvQ0FBQU5BUUlBQklDREFBQkFRWUFBSUNEQUFCQVFZQUFJQ0RBQUJBUWFBZ0FBRFFFQ0FBU0Fnd0FBUUVHQUFDQWd3QUFRRUdBQUNBZ3dBQVFFR2dJQUFBMEJBZ0FFZ0lNQUFFQkJnQUFnSU1BQUVCQmdBQWdJTUFBRUJCb0NBQUFOQVFJQUJJQ0RBQUJBUVlBQUlDREFBQkFRWUFBSUNEQUFCQVFhQWdBQUR3TzMrL2dERWVLc1EzeWpEL3dBQUFBQkpSVTVFcmtKZ2dnPT0iCn0=")!, encoding: .utf8)!,
        "files": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJjaGF0cyI6IFt7ICJpZCI6ICJjaGllZiIsICJuYW1lIjogIkNoaWVmIiwgInNlc3Npb25JZCI6ICJjdXJyZW50LXBhcnQiIH1dCiAgfSwKICAiaGlzdG9yaWVzIjogewogICAgImNoaWVmIjogWwogICAgICB7CiAgICAgICAgImlkIjogInJlcGx5IiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJzZXNzaW9uSWQiOiAiYXJjaGl2ZWQtcGFydCIsCiAgICAgICAgInR1cm4iOiA0LAogICAgICAgICJ0ZXh0IjogIltyZXBvcnRzL2RzLWJvdC1yZXNlYXJjaC5tZF0ocmVwb3J0cy9kcy1ib3QtcmVzZWFyY2gubWQpIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJlcG9ydCIsCiAgICAgICAgImtpbmQiOiAiZmlsZSIsCiAgICAgICAgInRleHQiOiAiIiwKICAgICAgICAic2Vzc2lvbklkIjogImFyY2hpdmVkLXBhcnQiLAogICAgICAgICJ0dXJuIjogNCwKICAgICAgICAiZmlsZXMiOiBbewogICAgICAgICAgInBhdGgiOiAiL2ZpeHR1cmUvcmVwb3J0cy9kcy1ib3QtcmVzZWFyY2gubWQiLAogICAgICAgICAgImRlc2NyaXB0aW9uIjogIkRTIEJvdCDosIPnoJTmiqXlkYrvvIzljIXlkKvmnrbmnoTlrp7njrDjgIHmqKrlkJHlr7nmr5TjgIHmiJDnhp/luqblkozpo47pmanjgIIiCiAgICAgICAgfV0KICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJpbmxpbmUtZmlsZSIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAic2Vzc2lvbklkIjogImFyY2hpdmVkLXBhcnQiLAogICAgICAgICJ0dXJuIjogNCwKICAgICAgICAidGV4dCI6ICJgZHMtYm90LXJlc2VhcmNoLm1kYCIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJleHRlcm5hbC1maWxlIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJzZXNzaW9uSWQiOiAiYXJjaGl2ZWQtcGFydCIsCiAgICAgICAgInR1cm4iOiA1LAogICAgICAgICJ0ZXh0IjogIlvot6jlt6XkvZzljLrmiqXlkYpdKGZpbGU6Ly8vZml4dHVyZS9vdGhlciUyMHdvcmtzcGFjZS9jcm9zcy13b3Jrc3BhY2UubWQjTDEyKSIKICAgICAgfQogICAgXQogIH0sCiAgIm9wdGltaXN0aWMiOiB7fQp9")!, encoding: .utf8)!,
        "failure": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJjaGF0cyI6IFt7ImlkIjogImNoaWVmIiwgIm5hbWUiOiAiQ2hpZWYifV0KICB9LAogICJoaXN0b3JpZXMiOiB7CiAgICAiY2hpZWYiOiBbCiAgICAgIHsiaWQiOiAiZmFpbHVyZS1yZXF1ZXN0IiwgImtpbmQiOiAidXNlciIsICJ0ZXh0IjogIuW4ruaIkeajgOafpemhueebruaWh+S7tiJ9LAogICAgICB7ImlkIjogIm1vZGVsLWZhaWxlZCIsICJraW5kIjogImVycm9yIiwgInRleHQiOiAi5qih5Z6L5peg5rOV5a6M5oiQ5q2k6K+35rGC77yM6K+36LCD5pW06L6T5YWl5ZCO5YaN6K+V44CCIChJTlZBTElEX1JFUVVFU1QgwrcgSFRUUCA0MDApIn0sCiAgICAgIHsiaWQiOiAibmV4dC1yZXBseSIsICJraW5kIjogImJvdCIsICJ0ZXh0IjogIuaUtuWIsO+8jOaIkeWPr+S7pee7p+e7reW4ruS9oOajgOafpemhueebruOAgiJ9LAogICAgICB7CiAgICAgICAgImlkIjogImRlbW8tY2FsbG91dCIsICJraW5kIjogInZpZXciLCAidGV4dCI6ICLmiqXplJnnpLrkvosiLAogICAgICAgICJlcnJvckNhbGxvdXRzIjogW3sKICAgICAgICAgICJoZWFkaW5nIjogIuWuoeaJueaPkOS6pOWksei0pSIsCiAgICAgICAgICAidGV4dCI6ICLnvZHnu5zov57mjqXlvILluLjvvIzor7fmo4Dmn6XnvZHnu5zlkI7ph43or5XjgIJcblxu6ZSZ6K+v5Luj56CB77yaREVNT19ORVRXT1JLX0VSUk9S77yI5ryU56S677yJIgogICAgICAgIH1dCiAgICAgIH0KICAgIF0KICB9LAogICJvcHRpbWlzdGljIjoge30KfQ==")!, encoding: .utf8)!,
        "approval": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7fSwKICAicHJldmlld1N0YXRlIjogewogICAgInJldmlzaW9uIjogMSwKICAgICJtYWluQm90SWQiOiAiY2hpZWYiLAogICAgImJvdHMiOiBbCiAgICAgIHsgImlkIjogImNoaWVmIiwgInNlc3Npb25JZCI6ICJjaGllZi1zZXNzaW9uIiwgIm5hbWUiOiAiQ2hpZWYiLCAicm9sZSI6ICJDaGllZiBvZiBTdGFmZiIgfQogICAgXSwKICAgICJ2aWV3cyI6IHsKICAgICAgImNoaWVmLXNlc3Npb24iOiB7CiAgICAgICAgImlkIjogImRlbW8iLCAidGl0bGUiOiAi5a6h5om55ryU56S6IiwKICAgICAgICAidmlldyI6IHsKICAgICAgICAgICJ0eXBlIjogInN0YWNrIiwKICAgICAgICAgICJjaGlsZHJlbiI6IFsKICAgICAgICAgICAgeyAidHlwZSI6ICJ0ZXh0IiwgInRleHQiOiAi6K+35a6h5om56L+Z6aG55ryU56S655Sz6K+344CC5L2g5Lmf5Y+v5Lul5Zyo5YW25LuW6K6+5aSH5p+l55yL5a6h5qC46L+b5bqm77yM5aSE55CG57uT5p6c5Lya5L+d55WZ5Zyo6IGK5aSp6YeM44CCIiB9LAogICAgICAgICAgICB7ICJ0eXBlIjogImNvbmZpcm0iLCAiaWQiOiAiYWxsb3ctZGVtbyIsICJjb25maXJtTGFiZWwiOiAi5ZCM5oSPIiwgImNhbmNlbExhYmVsIjogIuaLkue7nSIgfQogICAgICAgICAgXQogICAgICAgIH0KICAgICAgfQogICAgfQogIH0sCiAgImhpc3RvcmllcyI6IHsKICAgICJjaGllZiI6IFsKICAgICAgeyAiaWQiOiAicmVxdWVzdCIsICJraW5kIjogInVzZXIiLCAidGV4dCI6ICLkvaDnu5nmiJHliJvlu7rkuIDkuKrlrqHmibnlvLnnqpciLCAidGltZU1zIjogMTc5NDc5NDU4MDAwMCB9LAogICAgICB7ICJpZCI6ICJpbnRyb2R1Y3Rpb24iLCAia2luZCI6ICJib3QiLCAidGV4dCI6ICLlj6/ku6XvvIzlhYjnu5nkvaDkuIDkuKrmvJTnpLrniYjlrqHmibnlvLnnqpfjgIIiLCAic2Vzc2lvbklkIjogImNoaWVmLXNlc3Npb24iLCAidHVybiI6IDQsICJ0aW1lTXMiOiAxNzk0Nzk0NTgxMDAwIH0sCiAgICAgIHsgImlkIjogImV4cGxhbmF0aW9uIiwgImtpbmQiOiAiYm90IiwgInRleHQiOiAi6L+Z5qyh5Y+q5ryU56S65rWB56iL44CCIiwgInNlc3Npb25JZCI6ICJjaGllZi1zZXNzaW9uIiwgInR1cm4iOiA0LCAidGltZU1zIjogMTc5NDc5NDU4MjAwMCB9LAogICAgICB7CiAgICAgICAgImlkIjogInZpZXc6MTM6Y2hpZWYtc2Vzc2lvbjpkZW1vIiwgImtpbmQiOiAidmlldyIsICJzZXNzaW9uSWQiOiAiY2hpZWYtc2Vzc2lvbiIsCiAgICAgICAgInRleHQiOiAiIiwgInR1cm4iOiA0LCAidGltZU1zIjogMTc5NDc5NDU4MzAwMCwKICAgICAgICAiY29uZmlybWF0aW9uIjogewogICAgICAgICAgImlkIjogImRlbW8iLCAiYWN0aW9uIjogImFsbG93LWRlbW8iLCAidGl0bGUiOiAi5a6h5om55ryU56S6IiwgImRldGFpbCI6ICIiCiAgICAgICAgfQogICAgICB9CiAgICBdCiAgfSwKICAib3B0aW1pc3RpYyI6IHt9Cn0=")!, encoding: .utf8)!,
        "genui": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJjaGF0cyI6IFt7ImlkIjogImNoaWVmIiwgIm5hbWUiOiAiQ2hpZWYiLCAic2Vzc2lvbklkIjogImNoaWVmLXNlc3Npb24ifV0KICB9LAogICJoaXN0b3JpZXMiOiB7CiAgICAiY2hpZWYiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAiZ2VudWktc2xpZGVyIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJzZXNzaW9uSWQiOiAiY2hpZWYtc2Vzc2lvbiIsCiAgICAgICAgInRleHQiOiAi5Y2h54mH5YmN55qE5raI5oGvXG5cbmBgYGRzaC11aVxue1widGl0bGVcIjpcIkdlblVJIOekuuS+i1wiLFwiaXRlbXNcIjpbe1widHlwZVwiOlwic2xpZGVyXCIsXCJpZFwiOlwic3RlcFwiLFwibGFiZWxcIjpcIua8lOekuuatpemqpFwiLFwibWluXCI6MCxcIm1heFwiOjEwMCxcInZhbHVlXCI6MH0se1widHlwZVwiOlwiYnV0dG9uXCIsXCJsYWJlbFwiOlwi5o+Q5Lqk5qC35L6LXCIsXCJhY3Rpb25cIjpcImdlbnVpLXRlc3RcIn1dfVxuYGBgIgogICAgICB9CiAgICBdCiAgfSwKICAib3B0aW1pc3RpYyI6IHt9Cn0=")!, encoding: .utf8)!,
        "bubble-widths": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJjaGF0cyI6IFt7ICJpZCI6ICJjaGllZiIsICJuYW1lIjogIkNoaWVmIiB9XQogIH0sCiAgImhpc3RvcmllcyI6IHsKICAgICJjaGllZiI6IFsKICAgICAgeyAiaWQiOiAic2hvcnQtdXNlciIsICJraW5kIjogInVzZXIiLCAidGV4dCI6ICLlpb0iLCAidGltZU1zIjogMTc5NDc5NDU4MDAwMCB9LAogICAgICB7ICJpZCI6ICJzaG9ydC1ib3QiLCAia2luZCI6ICJib3QiLCAidGV4dCI6ICIqKuaUtuWIsOOAgioqIiwgInRpbWVNcyI6IDE3OTQ3OTQ1ODAwMDAgfSwKICAgICAgeyAiaWQiOiAibWVudGlvbiIsICJraW5kIjogInVzZXIiLCAidGV4dCI6ICJA5YyX5Lqs6KW/56uZ5Yiw5Y2X56uZ5a+86IiqIGtrIiB9LAogICAgICB7ICJpZCI6ICJsb25nLXVzZXIiLCAia2luZCI6ICJ1c2VyIiwgInRleHQiOiAi6L+Z5p2h5raI5oGv55So5p2l5qOA5p+l6ZW/5paH5a2X6IO95ZCm5oyJ5bGP5bmV5Y+v55So5a695bqm6Ieq54S25o2i6KGM44CCIiB9LAogICAgICB7ICJpZCI6ICJsb25nLWJvdCIsICJraW5kIjogImJvdCIsICJ0ZXh0IjogIui/meadoeWbnuWkjeWMheWQqyoq5Yqg57KX5paH5a2XKirvvIznlKjkuo7mo4Dmn6XovoPplb/nmoQgTWFya2Rvd24g5Zue5aSN6IO95ZCm5oyJ5Y+v55So5a695bqm5o2i6KGM44CCIiB9CiAgICBdCiAgfSwKICAib3B0aW1pc3RpYyI6IHt9Cn0=")!, encoding: .utf8)!,
        "role-profile": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJyb2xlU2V0dGluZ3NTdXBwb3J0ZWQiOiB0cnVlLAogICAgInNjaGVkdWxlc0F2YWlsYWJsZSI6IHRydWUsCiAgICAibW9kZWxzIjogWwogICAgICB7ICJpZCI6ICJHUFQtNi4xIFRlcnJhIiwgInRpdGxlIjogIkdQVC02LjEgVGVycmEiIH0sCiAgICAgIHsgImlkIjogIkRlZXBTZWVrLVY0LjEtRmxhc2giLCAidGl0bGUiOiAiRGVlcFNlZWstVjQuMS1GbGFzaCIgfQogICAgXSwKICAgICJlZmZvcnRNb2RlbCI6ICJHUFQtNi4xIFRlcnJhIiwKICAgICJlZmZvcnRzIjogW3sgImlkIjogImxvdyIsICJ0aXRsZSI6ICJMb3ciIH1dLAogICAgImNoYXRzIjogWwogICAgICB7CiAgICAgICAgImlkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICLlpKfkuLvnrqEiLAogICAgICAgICJyb2xlIjogIkNoaWVmIG9mIFN0YWZmIiwKICAgICAgICAiaW1hZ2UiOiAiZGF0YTppbWFnZS9zdmcreG1sO2Jhc2U2NCxQSE4yWnlCNGJXeHVjejBpYUhSMGNEb3ZMM2QzZHk1M015NXZjbWN2TWpBd01DOXpkbWNpSUhkcFpIUm9QU0k0TUNJZ2FHVnBaMmgwUFNJNE1DSWdkbWxsZDBKdmVEMGlNQ0F3SURnd0lEZ3dJajQ4Y0dGMGFDQm1hV3hzUFNJak1EQmlPR05sSWlCa1BTSk5NelFnTjJFMUlEVWdNQ0F3SURFZ09TMHhiREV6SURFNUlESXlJREl0TVRJZ01Ua2dOU0F5TXkweU15MDFMVEU1SURFekxUUXRNak5NTlNBME1Hd3lNaTB4TUZvaUx6NDhjR0YwYUNCemRISnZhMlU5SWlObVptWWlJSE4wY205clpTMTNhV1IwYUQwaU5TSWdjM1J5YjJ0bExXeHBibVZqWVhBOUluSnZkVzVrSWlCa1BTSnRNemNnTXpVZ01pQXhNRzB4TUMweE15QXlJREV3SWk4K1BDOXpkbWMrIiwKICAgICAgICAicHJvZmlsZSI6IHsgIm1vZGVsIjogIkdQVC02LjEgVGVycmEiIH0KICAgICAgfQogICAgXSwKICAgICJzY2hlZHVsZXMiOiBbCiAgICAgIHsgImlkIjogIm1vcm5pbmciLCAidGl0bGUiOiAi5q+P5pel566A5oqlIiwgInN0YXR1cyI6ICLmr4/lpKkiLCAibmV4dCI6ICIyMDI2LTExLTIyVDAwOjAwOjAwLjAwMFoiLCAiYm90SWQiOiAiY2hpZWYiLCAic2Vzc2lvbklkIjogImNoaWVmLXNlc3Npb24iIH0KICAgIF0sCiAgICAicm9sZURldGFpbHMiOiB7CiAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICJtZW1vcmllcyI6IFsKICAgICAgICB7ICJpZCI6ICIxIiwgInNjb3BlIjogImJvdCIsICJ0ZXh0IjogIuiusOW/hua1i+ivleS4gCIgfSwKICAgICAgICB7ICJpZCI6ICIyIiwgInNjb3BlIjogImJvdCIsICJ0ZXh0IjogIuiusOW/hua1i+ivleS6jCIgfSwKICAgICAgICB7ICJpZCI6ICIzIiwgInNjb3BlIjogImJvdCIsICJ0ZXh0IjogIuiusOW/hua1i+ivleS4iSIgfQogICAgICBdLAogICAgICAiaW5wdXRUb2tlbnMiOiAxMDAwMDAsCiAgICAgICJvdXRwdXRUb2tlbnMiOiAxNjYwMgogICAgfQogIH0sCiAgImhpc3RvcmllcyI6IHt9LAogICJvcHRpbWlzdGljIjoge30KfQ==")!, encoding: .utf8)!,
        "page-parity": String(data: Data(base64Encoded: "ewogICJ2ZXJzaW9uIjogMSwKICAic25hcHNob3QiOiB7CiAgICAibWFpbkJvdElkIjogImNoaWVmIiwKICAgICJyb2xlU2V0dGluZ3NTdXBwb3J0ZWQiOiB0cnVlLAogICAgInNjaGVkdWxlc0F2YWlsYWJsZSI6IHRydWUsCiAgICAibW9kZWxzIjogWwogICAgICB7CiAgICAgICAgImlkIjogIkdQVC02LjEgVGVycmEiLAogICAgICAgICJ0aXRsZSI6ICJHUFQtNi4xIFRlcnJhIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIkRlZXBTZWVrLVY0LjEtRmxhc2giLAogICAgICAgICJ0aXRsZSI6ICJEZWVwU2Vlay1WNC4xLUZsYXNoIgogICAgICB9CiAgICBdLAogICAgImVmZm9ydE1vZGVsIjogIkdQVC02LjEgVGVycmEiLAogICAgImVmZm9ydHMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAibG93IiwKICAgICAgICAidGl0bGUiOiAiTG93IgogICAgICB9CiAgICBdLAogICAgImNoYXRzIjogWwogICAgICB7CiAgICAgICAgImlkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICLlpKfkuLvnrqEiLAogICAgICAgICJyb2xlIjogIkNoaWVmIG9mIFN0YWZmIiwKICAgICAgICAiaW1hZ2UiOiAiZGF0YTppbWFnZS9zdmcreG1sO2Jhc2U2NCxQSE4yWnlCNGJXeHVjejBpYUhSMGNEb3ZMM2QzZHk1M015NXZjbWN2TWpBd01DOXpkbWNpSUhkcFpIUm9QU0k0TUNJZ2FHVnBaMmgwUFNJNE1DSWdkbWxsZDBKdmVEMGlNQ0F3SURnd0lEZ3dJajQ4Y0dGMGFDQm1hV3hzUFNJak1EQmlPR05sSWlCa1BTSk5NelFnTjJFMUlEVWdNQ0F3SURFZ09TMHhiREV6SURFNUlESXlJREl0TVRJZ01Ua2dOU0F5TXkweU15MDFMVEU1SURFekxUUXRNak5NTlNBME1Hd3lNaTB4TUZvaUx6NDhjR0YwYUNCemRISnZhMlU5SWlObVptWWlJSE4wY205clpTMTNhV1IwYUQwaU5TSWdjM1J5YjJ0bExXeHBibVZqWVhBOUluSnZkVzVrSWlCa1BTSnRNemNnTXpVZ01pQXhNRzB4TUMweE15QXlJREV3SWk4K1BDOXpkbWMrIiwKICAgICAgICAicHJvZmlsZSI6IHsKICAgICAgICAgICJtb2RlbCI6ICJHUFQtNi4xIFRlcnJhIgogICAgICAgIH0sCiAgICAgICAgInNlc3Npb25JZCI6ICJjaGllZi1zZXNzaW9uIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJvb20iLAogICAgICAgICJuYW1lIjogIkJvdCDmjqXlhaXorqjorroiLAogICAgICAgICJyb29tIjogdHJ1ZSwKICAgICAgICAibWVtYmVySWRzIjogWwogICAgICAgICAgImNoaWVmIiwKICAgICAgICAgICJyZXNlYXJjaGVyIgogICAgICAgIF0KICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJyb2xlIjogIuiwg+eglCIKICAgICAgfQogICAgXSwKICAgICJzY2hlZHVsZXMiOiBbCiAgICAgIHsKICAgICAgICAiaWQiOiAibW9ybmluZyIsCiAgICAgICAgInRpdGxlIjogIuavj+aXpeeugOaKpSIsCiAgICAgICAgInN0YXR1cyI6ICLmr4/lpKkiLAogICAgICAgICJuZXh0IjogIjIwMjYtMTEtMjJUMDA6MDA6MDAuMDAwWiIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAic2Vzc2lvbklkIjogImNoaWVmLXNlc3Npb24iCiAgICAgIH0KICAgIF0sCiAgICAicm9sZURldGFpbHMiOiB7CiAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICJtZW1vcmllcyI6IFsKICAgICAgICB7CiAgICAgICAgICAiaWQiOiAiMSIsCiAgICAgICAgICAic2NvcGUiOiAiYm90IiwKICAgICAgICAgICJ0ZXh0IjogIueUqOaIt+ato+WcqOiwg+eglCBEUy1Cb3Qg5Zui6Zif5Y2P5L2c44CB5raI5oGv6Lev55Sx5ZKM5p2D6ZmQ6L6555WM44CC6L+Z5q616K6w5b+G55So5LqO5qC45a+56ZW/5paH5pys55qE5o2i6KGM44CB5YiX6KGo6auY5bqm5Lul5Y+K54us56uL57yW6L6R55WM6Z2i44CCIgogICAgICAgIH0sCiAgICAgICAgewogICAgICAgICAgImlkIjogIjIiLAogICAgICAgICAgInNjb3BlIjogImJvdCIsCiAgICAgICAgICAidGV4dCI6ICLorrDlv4bmtYvor5XkuowiCiAgICAgICAgfSwKICAgICAgICB7CiAgICAgICAgICAiaWQiOiAiMyIsCiAgICAgICAgICAic2NvcGUiOiAiYm90IiwKICAgICAgICAgICJ0ZXh0IjogIuiusOW/hua1i+ivleS4iSIKICAgICAgICB9CiAgICAgIF0sCiAgICAgICJpbnB1dFRva2VucyI6IDEwMDAwMCwKICAgICAgIm91dHB1dFRva2VucyI6IDE2NjAyCiAgICB9LAogICAgImNyZWF0aW9uTW9kZWxzIjogWwogICAgICB7CiAgICAgICAgImlkIjogIkdQVC02LjEgVGVycmEiLAogICAgICAgICJ0aXRsZSI6ICJHUFQtNi4xIFRlcnJhIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIkRlZXBTZWVrLVY0LjEtRmxhc2giLAogICAgICAgICJ0aXRsZSI6ICJEZWVwU2Vlay1WNC4xLUZsYXNoIgogICAgICB9CiAgICBdLAogICAgImRlZmF1bHRDcmVhdGlvbk1vZGVsIjogIkdQVC02LjEgVGVycmEiLAogICAgImNyZWF0aW9uIjogewogICAgICAic3VwcG9ydGVkIjogdHJ1ZSwKICAgICAgInJvbGVTdXBwb3J0ZWQiOiB0cnVlLAogICAgICAiYXBwZWFyYW5jZSI6IHsKICAgICAgICAic2hhcGVzIjogWwogICAgICAgICAgewogICAgICAgICAgICAiaWQiOiAic3RhciIsCiAgICAgICAgICAgICJpbWFnZXMiOiB7CiAgICAgICAgICAgICAgInRlYWwiOiAiZGF0YTppbWFnZS9zdmcreG1sO2Jhc2U2NCxQSE4yWnlCNGJXeHVjejBpYUhSMGNEb3ZMM2QzZHk1M015NXZjbWN2TWpBd01DOXpkbWNpSUhkcFpIUm9QU0k0TUNJZ2FHVnBaMmgwUFNJNE1DSWdkbWxsZDBKdmVEMGlNQ0F3SURnd0lEZ3dJajQ4Y0dGMGFDQm1hV3hzUFNJak1EQmlPR05sSWlCa1BTSk5NelFnTjJFMUlEVWdNQ0F3SURFZ09TMHhiREV6SURFNUlESXlJREl0TVRJZ01Ua2dOU0F5TXkweU15MDFMVEU1SURFekxUUXRNak5NTlNBME1Hd3lNaTB4TUZvaUx6NDhjR0YwYUNCemRISnZhMlU5SWlObVptWWlJSE4wY205clpTMTNhV1IwYUQwaU5TSWdjM1J5YjJ0bExXeHBibVZqWVhBOUluSnZkVzVrSWlCa1BTSnRNemNnTXpVZ01pQXhNRzB4TUMweE15QXlJREV3SWk4K1BDOXpkbWMrIiwKICAgICAgICAgICAgICAidmlvbGV0IjogImRhdGE6aW1hZ2Uvc3ZnK3htbDtiYXNlNjQsUEhOMlp5QjRiV3h1Y3owaWFIUjBjRG92TDNkM2R5NTNNeTV2Y21jdk1qQXdNQzl6ZG1jaUlIZHBaSFJvUFNJNE1DSWdhR1ZwWjJoMFBTSTRNQ0lnZG1sbGQwSnZlRDBpTUNBd0lEZ3dJRGd3SWo0OGNHRjBhQ0JtYVd4c1BTSWpNREJpT0dObElpQmtQU0pOTXpRZ04yRTFJRFVnTUNBd0lERWdPUzB4YkRFeklERTVJREl5SURJdE1USWdNVGtnTlNBeU15MHlNeTAxTFRFNUlERXpMVFF0TWpOTU5TQTBNR3d5TWkweE1Gb2lMejQ4Y0dGMGFDQnpkSEp2YTJVOUlpTm1abVlpSUhOMGNtOXJaUzEzYVdSMGFEMGlOU0lnYzNSeWIydGxMV3hwYm1WallYQTlJbkp2ZFc1a0lpQmtQU0p0TXpjZ016VWdNaUF4TUcweE1DMHhNeUF5SURFd0lpOCtQQzl6ZG1jKyIKICAgICAgICAgICAgfQogICAgICAgICAgfSwKICAgICAgICAgIHsKICAgICAgICAgICAgImlkIjogInJvdW5kIiwKICAgICAgICAgICAgImltYWdlcyI6IHsKICAgICAgICAgICAgICAidGVhbCI6ICJkYXRhOmltYWdlL3N2Zyt4bWw7YmFzZTY0LFBITjJaeUI0Yld4dWN6MGlhSFIwY0RvdkwzZDNkeTUzTXk1dmNtY3ZNakF3TUM5emRtY2lJSGRwWkhSb1BTSTRNQ0lnYUdWcFoyaDBQU0k0TUNJZ2RtbGxkMEp2ZUQwaU1DQXdJRGd3SURnd0lqNDhjR0YwYUNCbWFXeHNQU0lqTURCaU9HTmxJaUJrUFNKTk16UWdOMkUxSURVZ01DQXdJREVnT1MweGJERXpJREU1SURJeUlESXRNVElnTVRrZ05TQXlNeTB5TXkwMUxURTVJREV6TFRRdE1qTk1OU0EwTUd3eU1pMHhNRm9pTHo0OGNHRjBhQ0J6ZEhKdmEyVTlJaU5tWm1ZaUlITjBjbTlyWlMxM2FXUjBhRDBpTlNJZ2MzUnliMnRsTFd4cGJtVmpZWEE5SW5KdmRXNWtJaUJrUFNKdE16Y2dNelVnTWlBeE1HMHhNQzB4TXlBeUlERXdJaTgrUEM5emRtYysiLAogICAgICAgICAgICAgICJ2aW9sZXQiOiAiZGF0YTppbWFnZS9zdmcreG1sO2Jhc2U2NCxQSE4yWnlCNGJXeHVjejBpYUhSMGNEb3ZMM2QzZHk1M015NXZjbWN2TWpBd01DOXpkbWNpSUhkcFpIUm9QU0k0TUNJZ2FHVnBaMmgwUFNJNE1DSWdkbWxsZDBKdmVEMGlNQ0F3SURnd0lEZ3dJajQ4Y0dGMGFDQm1hV3hzUFNJak1EQmlPR05sSWlCa1BTSk5NelFnTjJFMUlEVWdNQ0F3SURFZ09TMHhiREV6SURFNUlESXlJREl0TVRJZ01Ua2dOU0F5TXkweU15MDFMVEU1SURFekxUUXRNak5NTlNBME1Hd3lNaTB4TUZvaUx6NDhjR0YwYUNCemRISnZhMlU5SWlObVptWWlJSE4wY205clpTMTNhV1IwYUQwaU5TSWdjM1J5YjJ0bExXeHBibVZqWVhBOUluSnZkVzVrSWlCa1BTSnRNemNnTXpVZ01pQXhNRzB4TUMweE15QXlJREV3SWk4K1BDOXpkbWMrIgogICAgICAgICAgICB9CiAgICAgICAgICB9CiAgICAgICAgXSwKICAgICAgICAiY29sb3JzIjogWwogICAgICAgICAgewogICAgICAgICAgICAiaWQiOiAidGVhbCIsCiAgICAgICAgICAgICJzdG9wcyI6IFsKICAgICAgICAgICAgICAiIzA1REJDNyIsCiAgICAgICAgICAgICAgIiMwMDdFQjQiCiAgICAgICAgICAgIF0KICAgICAgICAgIH0sCiAgICAgICAgICB7CiAgICAgICAgICAgICJpZCI6ICJ2aW9sZXQiLAogICAgICAgICAgICAic3RvcHMiOiBbCiAgICAgICAgICAgICAgIiNBQjg2RDYiLAogICAgICAgICAgICAgICIjNTk0NTg3IgogICAgICAgICAgICBdCiAgICAgICAgICB9CiAgICAgICAgXQogICAgICB9LAogICAgICAicGhvdG9zIjogWwogICAgICAgIHsKICAgICAgICAgICJpZCI6ICJwYXJpdHktcGhvdG8iLAogICAgICAgICAgIm5hbWUiOiAicGFyaXR5LWF2YXRhci5wbmciLAogICAgICAgICAgImltYWdlIjogImRhdGE6aW1hZ2UvcG5nO2Jhc2U2NCxpVkJPUncwS0dnb0FBQUFOU1VoRVVnQUFBREFBQUFBd0NBWUFBQUJYQXZtSEFBQUE2RWxFUVZSNG5PMlp5eEhESUF4RUpaV1dlcmFBbEpBQ3FNZXRKZGRNeHVaamcxa3A3Tm1EM21yRkFVdGthZW1TVkRvclBiZDM2UnU4SHQzcTZsM1FvOHpvTFBCZVJuUTIrRlVqSmtUd1o4NVhGdkN6YVJncmZHMWRZNFd2cmQ5OEI5aGt6TjJ2NFRCMitCSlB6QkZLWk4zUGNjVkxJSkYyLzRndlhnS3VEU1R5OGRuampKV0FSNWs0bDRsem1UaVhpWE9aT0pkSkpBUG8rTWRzcFBERkdTdUJFQVpBUGtiNDRZdVhBSE1LMk9HS21RQmpDampneVNiQVlnSVpqcmdqeEpJQ0N2V3JFcGhsQWhWMW04SHVlUGlqb1dITmQyQjBHbWc4L3orM2xHSDJ4QXliK2lXWnJBLzBQbVJPeTFJVXdnQUFBQUJKUlU1RXJrSmdnZz09IgogICAgICAgIH0KICAgICAgXSwKICAgICAgImFnZW50cyI6IFsKICAgICAgICB7CiAgICAgICAgICAiaWQiOiAibG9jYWwtcGFyaXR5IiwKICAgICAgICAgICJ0aXRsZSI6ICJMb2NhbCBGaXh0dXJlIiwKICAgICAgICAgICJhdmFpbGFibGUiOiB0cnVlLAogICAgICAgICAgInNpZ25lZEluIjogZmFsc2UKICAgICAgICB9LAogICAgICAgIHsKICAgICAgICAgICJpZCI6ICJsb2NhbC1vZmZsaW5lIiwKICAgICAgICAgICJ0aXRsZSI6ICJPZmZsaW5lIEZpeHR1cmUiLAogICAgICAgICAgImF2YWlsYWJsZSI6IGZhbHNlCiAgICAgICAgfQogICAgICBdCiAgICB9CiAgfSwKICAiaGlzdG9yaWVzIjogewogICAgImNoaWVmIjogWwogICAgICB7CiAgICAgICAgImlkIjogIjEiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuS4gOi1t+eci+eci++8jOaAjuS5iOaKiiBCb3Qg5o6l5YWl5oiR5Lus55qEIEFQUO+8nyIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICIyIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAiQ2hpZWYiLAogICAgICAgICJ0ZXh0IjogIuWPr+S7peOAguaIkeaKiuaOpeWFpeW3peS9nOaLhuaIkOS4ieatpe+8mlxuXG4xLiDmjqXlhaXnvZHlhbPpgJrkv6FcbjIuIOWBmuWlveWKqeeQhuS4juiBiuWkqeeVjOmdolxuMy4g6aqM6K+B5raI5oGv5ZCM5q2l5ZKM5pys5Zyw6YCa55+lIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogIjMiLAogICAgICAgICJraW5kIjogInVzZXIiLAogICAgICAgICJ0ZXh0IjogIuWFiOS/neeVmeeOsOWcqOeahOacrOWcsOmAmuefpeWwseWlveOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyZXNlYXJjaC1jcmVhdGVkIiwKICAgICAgICAia2luZCI6ICJldmVudCIsCiAgICAgICAgInRleHQiOiAiIiwKICAgICAgICAiYWN0aXZpdHkiOiAiYm90LWNyZWF0ZWQiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicmVzZWFyY2gtcXVlc3Rpb24iLAogICAgICAgICJraW5kIjogImFuc3dlciIsCiAgICAgICAgInRleHQiOiAiIiwKICAgICAgICAicXVlc3Rpb25BbnN3ZXJzIjogWwogICAgICAgICAgewogICAgICAgICAgICAicXVlc3Rpb24iOiAi5L2g5pyA5YWz5b+D6L+Z5Liq6aG555uu55qE5ZOq5LiA6Z2i77yfIiwKICAgICAgICAgICAgImNob2ljZXMiOiBbCiAgICAgICAgICAgICAgewogICAgICAgICAgICAgICAgImxldHRlciI6ICJCIiwKICAgICAgICAgICAgICAgICJsYWJlbCI6ICLmnrbmnoTlkozmioDmnK/lrp7njrAiCiAgICAgICAgICAgICAgfSwKICAgICAgICAgICAgICB7CiAgICAgICAgICAgICAgICAibGV0dGVyIjogIkQiLAogICAgICAgICAgICAgICAgImxhYmVsIjogIui3n+WIq+eahOaWueahiOavlCIKICAgICAgICAgICAgICB9CiAgICAgICAgICAgIF0KICAgICAgICAgIH0KICAgICAgICBdCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicmVzZWFyY2gtbWVzc2FnZWQiLAogICAgICAgICJraW5kIjogImV2ZW50IiwKICAgICAgICAidGV4dCI6ICIiLAogICAgICAgICJhY3Rpdml0eSI6ICJib3QtbWVzc2FnZWQiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAiNCIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIiwKICAgICAgICAidGV4dCI6ICLlpb3vvIzmiJHkvJrmsr/nlKjnjrDmnInpgJrnn6XmlrnlvI/jgILlrozmiJDlkI7lnKjov5nph4zlkYror4nkvaDjgIIiLAogICAgICAgICJ0aW1lTXMiOiAxNzk0Nzk0NTgwMDAwCiAgICAgIH0KICAgIF0sCiAgICAicm9vbSI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJyMSIsCiAgICAgICAgImtpbmQiOiAiYm90IiwKICAgICAgICAiYm90SWQiOiAiY2hpZWYiLAogICAgICAgICJuYW1lIjogIkNoaWVmIiwKICAgICAgICAidGV4dCI6ICLov5nkuKrnvqTnlKjmnaXmjqjov5sgQm90IOaOpeWFpeOAgueglOeptuWRmOi0n+i0o+iwg+eglO+8jOaIkeadpeaVtOeQhuaWueahiOOAgiIKICAgICAgfSwKICAgICAgewogICAgICAgICJpZCI6ICJyMiIsCiAgICAgICAgImtpbmQiOiAidXNlciIsCiAgICAgICAgInRleHQiOiAi5YWI6YeN54K556Gu6K6k5raI5oGv5ZCM5q2l44CCIgogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInIzIiwKICAgICAgICAia2luZCI6ICJib3QiLAogICAgICAgICJib3RJZCI6ICJyZXNlYXJjaGVyIiwKICAgICAgICAibmFtZSI6ICLnoJTnqbblkZgiLAogICAgICAgICJ0ZXh0IjogIuW3suehruiupO+8jOengeiBiuWSjOe+pOiBiua2iOaBr+mDveWPr+S7pemAmui/h+eOsOaciee9keWFs+WQjOatpeOAglxuXG7miJHmraPlnKjooaXlhYXmlq3nur/ph43ov57nmoTpqozor4HmlrnmoYjjgIIiCiAgICAgIH0sCiAgICAgIHsKICAgICAgICAiaWQiOiAicjQiLAogICAgICAgICJraW5kIjogImJvdCIsCiAgICAgICAgImJvdElkIjogImNoaWVmIiwKICAgICAgICAibmFtZSI6ICJDaGllZiIsCiAgICAgICAgInRleHQiOiAi5pS25Yiw77yM57uT6K665oiR5Lya5pW055CG6L+b5o6l5YWl5pa55qGI44CCIgogICAgICB9CiAgICBdCiAgfSwKICAib3B0aW1pc3RpYyI6IHt9LAogICJwcmV2aWV3U3RhdGUiOiB7CiAgICAicmV2aXNpb24iOiAxLAogICAgIm1haW5Cb3RJZCI6ICJjaGllZiIsCiAgICAiYm90cyI6IFsKICAgICAgewogICAgICAgICJpZCI6ICJjaGllZiIsCiAgICAgICAgIm5hbWUiOiAi5aSn5Li7566hIiwKICAgICAgICAicm9sZSI6ICJDaGllZiBvZiBTdGFmZiIsCiAgICAgICAgImltYWdlIjogImRhdGE6aW1hZ2Uvc3ZnK3htbDtiYXNlNjQsUEhOMlp5QjRiV3h1Y3owaWFIUjBjRG92TDNkM2R5NTNNeTV2Y21jdk1qQXdNQzl6ZG1jaUlIZHBaSFJvUFNJNE1DSWdhR1ZwWjJoMFBTSTRNQ0lnZG1sbGQwSnZlRDBpTUNBd0lEZ3dJRGd3SWo0OGNHRjBhQ0JtYVd4c1BTSWpNREJpT0dObElpQmtQU0pOTXpRZ04yRTFJRFVnTUNBd0lERWdPUzB4YkRFeklERTVJREl5SURJdE1USWdNVGtnTlNBeU15MHlNeTAxTFRFNUlERXpMVFF0TWpOTU5TQTBNR3d5TWkweE1Gb2lMejQ4Y0dGMGFDQnpkSEp2YTJVOUlpTm1abVlpSUhOMGNtOXJaUzEzYVdSMGFEMGlOU0lnYzNSeWIydGxMV3hwYm1WallYQTlJbkp2ZFc1a0lpQmtQU0p0TXpjZ016VWdNaUF4TUcweE1DMHhNeUF5SURFd0lpOCtQQzl6ZG1jKyIsCiAgICAgICAgInByb2ZpbGUiOiB7CiAgICAgICAgICAibW9kZWwiOiAiR1BULTYuMSBUZXJyYSIKICAgICAgICB9LAogICAgICAgICJzZXNzaW9uSWQiOiAiY2hpZWYtc2Vzc2lvbiIsCiAgICAgICAgImF2YXRhciI6IHsKICAgICAgICAgICJpbWFnZSI6ICJkYXRhOmltYWdlL3N2Zyt4bWw7YmFzZTY0LFBITjJaeUI0Yld4dWN6MGlhSFIwY0RvdkwzZDNkeTUzTXk1dmNtY3ZNakF3TUM5emRtY2lJSGRwWkhSb1BTSTRNQ0lnYUdWcFoyaDBQU0k0TUNJZ2RtbGxkMEp2ZUQwaU1DQXdJRGd3SURnd0lqNDhjR0YwYUNCbWFXeHNQU0lqTURCaU9HTmxJaUJrUFNKTk16UWdOMkUxSURVZ01DQXdJREVnT1MweGJERXpJREU1SURJeUlESXRNVElnTVRrZ05TQXlNeTB5TXkwMUxURTVJREV6TFRRdE1qTk1OU0EwTUd3eU1pMHhNRm9pTHo0OGNHRjBhQ0J6ZEhKdmEyVTlJaU5tWm1ZaUlITjBjbTlyWlMxM2FXUjBhRDBpTlNJZ2MzUnliMnRsTFd4cGJtVmpZWEE5SW5KdmRXNWtJaUJrUFNKdE16Y2dNelVnTWlBeE1HMHhNQzB4TXlBeUlERXdJaTgrUEM5emRtYysiCiAgICAgICAgfQogICAgICB9LAogICAgICB7CiAgICAgICAgImlkIjogInJlc2VhcmNoZXIiLAogICAgICAgICJuYW1lIjogIueglOeptuWRmCIsCiAgICAgICAgInJvbGUiOiAi6LCD56CUIgogICAgICB9CiAgICBdLAogICAgInJvb21zIjogWwogICAgICB7CiAgICAgICAgImlkIjogInJvb20iLAogICAgICAgICJuYW1lIjogIkJvdCDmjqXlhaXorqjorroiLAogICAgICAgICJyb29tIjogdHJ1ZSwKICAgICAgICAibWVtYmVySWRzIjogWwogICAgICAgICAgImNoaWVmIiwKICAgICAgICAgICJyZXNlYXJjaGVyIgogICAgICAgIF0sCiAgICAgICAgIm1lbWJlcnMiOiBbCiAgICAgICAgICAiY2hpZWYiLAogICAgICAgICAgInJlc2VhcmNoZXIiCiAgICAgICAgXQogICAgICB9CiAgICBdLAogICAgIm1vZGVscyI6IFsKICAgICAgewogICAgICAgICJyZWYiOiAiR1BULTYuMSBUZXJyYSIsCiAgICAgICAgIm5hbWUiOiAiR1BULTYuMSBUZXJyYSIKICAgICAgfSwKICAgICAgewogICAgICAgICJyZWYiOiAiRGVlcFNlZWstVjQuMS1GbGFzaCIsCiAgICAgICAgIm5hbWUiOiAiRGVlcFNlZWstVjQuMS1GbGFzaCIKICAgICAgfQogICAgXSwKICAgICJkZWZhdWx0TW9kZWwiOiAiR1BULTYuMSBUZXJyYSIsCiAgICAicXVlc3Rpb25zIjogewogICAgICAiY2hpZWYtc2Vzc2lvbiI6IHsKICAgICAgICAiaWQiOiAiZm9jdXMiLAogICAgICAgICJxdWVzdGlvbiI6ICLkvaDmnIDmg7PlhYjpqozor4Hku4DkuYjvvJ8iLAogICAgICAgICJkZXRhaWwiOiAi6YCJ5oup5LiA5Liq6YeN54K577yM5Lmf5Y+v5Lul6KGl5YWF5Zue562U44CCIiwKICAgICAgICAib3B0aW9ucyI6IFsKICAgICAgICAgIHsKICAgICAgICAgICAgImxhYmVsIjogIuW4g+WxgCIKICAgICAgICAgIH0sCiAgICAgICAgICB7CiAgICAgICAgICAgICJsYWJlbCI6ICLkuqTkupIiCiAgICAgICAgICB9CiAgICAgICAgXSwKICAgICAgICAibXVsdGlTZWxlY3QiOiBmYWxzZQogICAgICB9CiAgICB9CiAgfQp9")!, encoding: .utf8)!,
    ]
    #endif
    private let core = SharedBotStore()
    private let profileID: String
    private let notifications: AgentUserNotificationManager?
    private let background: AgentBackgroundExecutionController?
    private let gateway: GatewayClient
    private let images: MarkdownImageLoader
    private var observation: AnyCancellable?
    private var timeouts: [String: Task<Void, Never>] = [:]
    private var recovery: Task<Void, Never>?
    private var recoveryAttempts = 0
    private var saveTask: Task<Void, Never>?
    private let cacheQueue = DispatchQueue(label: "ai.dsh.bot-cache", qos: .utility)
    private let cacheURL: URL

    init(gateway: GatewayClient, profileID: String = "bot-ui-test", images: MarkdownImageLoader? = nil,
         notifications: AgentUserNotificationManager? = nil, background: AgentBackgroundExecutionController? = nil) {
        self.profileID = profileID
        self.notifications = notifications
        self.background = background
        uploads = FileUploadController(gatewayID: profileID)
        self.gateway = gateway
        self.images = images ?? MarkdownImageLoader()
        self.images.sendBot = { [weak gateway] in gateway?.sendBotRequest($0) ?? false }
        let key = SHA256.hash(data: Data(profileID.utf8)).map { String(format: "%02x", $0) }.joined()
        cacheURL = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("BotMode", isDirectory: true).appendingPathComponent(key + ".json")
        if let bytes = try? Data(contentsOf: cacheURL), bytes.count <= 8_000_000 {
            _ = core.restoreCacheJson(json: String(decoding: bytes, as: UTF8.self))
        }
        snapshot = core.snapshot()
        uploads.changed = { [weak self] in self?.objectWillChange.send() }
        uploads.send = { [weak gateway] payload in gateway?.sendRequestPayload(payload, decorate: false) }
        uploads.reportError = { [weak self] message in self?.attachmentError = message }
        gateway.onBotFrame = { [weak self] json in self?.receive(json) }
        observation = gateway.$state.receive(on: DispatchQueue.main).sink { [weak self] state in
            guard let self else { return }
            #if DEBUG
            if self.designFixture { return }
            if case .failed(let reason) = state { self.testConnectionState = reason }
            else { self.testConnectionState = state.label }
            #endif
            if !state.isConnected {
                self.images.cancelAll()
                self.uploads.disconnected()
                self.submittedFileIDs.removeAll()
            } else if !self.uploads.supported {
                self.uploads.connected(sessionID: self.selectedSessionID, supported: gateway.supportsFileUploads)
            }
            self.apply(self.core.connectionChanged(supported: gateway.supportsBots, connected: state.isConnected))
        }
    }

    func activate() {
        #if DEBUG
        if designFixture { return }
        #endif
        apply(core.activate(supported: gateway.supportsBots, connected: gateway.state.isConnected))
    }
    func select(_ id: String?) {
        #if DEBUG
        if designFixture { snapshot = core.selectChat(id: id).snapshot; return }
        #endif
        apply(core.selectChat(id: id))
    }
    func openNotification(_ id: String) { apply(core.openNotification(chatId: id)) }
    func notifyPendingRequests() {
        for event in core.pendingNotifications() { notifications?.notifyBot(gatewayID: profileID, event: event) }
    }
    func setForeground(_ active: Bool) { apply(core.setForeground(active: active)) }
    func loadEarlier() { apply(core.loadEarlier()) }
    func searchChats(_ query: String) -> [BotChat] { core.searchChats(query: query) }
    var selectedSessionID: String? {
        snapshot.chats.first { $0.id == snapshot.selectedChatId }?.sessionId
    }

    func acceptUpload(_ frame: GatewayFrame) { uploads.accept(frame) }
    func clearAttachmentError() { attachmentError = nil }

    func importFiles(_ result: Result<[URL], Error>, target: String?) {
        guard let target, target == selectedSessionID, snapshot.attachmentsSupported else { return }
        switch result {
        case .success(let urls):
            uploads.select(sessionID: target, allowed: true)
            Task { await uploads.importFiles(urls) }
        case .failure(let error):
            if (error as NSError).code != NSUserCancelledError { attachmentError = error.localizedDescription }
        }
    }

    @discardableResult
    func send(_ text: String, displayText: String? = nil, images: [GatewayOutgoingImage] = []) -> String? {
        guard !uploads.preparing, uploads.drafts.isEmpty || (uploads.sessionID == selectedSessionID && uploads.canSend) else { return nil }
        let values = images.map { image in
            var value = ["mediaType": image.mediaType, "data": image.data.base64EncodedString()]
            value["name"] = image.name
            return value
        }
        guard let imageData = try? JSONEncoder().encode(values),
              let receiptData = try? JSONEncoder().encode(uploads.receipts) else { return nil }
        let transition = core.sendMentionMessage(text: text, displayText: displayText ?? text,
            imagesJson: String(decoding: imageData, as: UTF8.self),
            receiptsJson: String(decoding: receiptData, as: UTF8.self))
        let requestID = transition.requests.first?.correlationId
        if let requestID, !uploads.drafts.isEmpty {
            submittedFileIDs[requestID] = uploads.drafts.map(\.id)
        }
        apply(transition)
        return requestID
    }

    func searchReferences(_ query: String, quoted: Bool) { apply(core.searchReferences(query: query, quoted: quoted)) }

    func handleGenuiAction(chatID: String, messageID: String, blockID: String,
                           contentVersion: String, actionJSON: String) -> GenuiDetail? {
        guard let result = core.dispatchGenuiAction(chatId: chatID, messageId: messageID, blockId: blockID,
            contentVersion: contentVersion, actionJson: actionJSON) else { return nil }
        switch result.action.type {
        case .sendMessage:
            if let transition = result.transition { apply(transition) }
        case .theCopyText:
            if let text = result.action.text { UIPasteboard.general.string = text }
        case .expandDetails:
            return result.action.details.map { GenuiDetail(text: $0) }
        default:
            break
        }
        return nil
    }
    func clearReferenceSearch() {
        if snapshot.referenceSearch != nil { apply(core.clearReferenceSearch()) }
    }

    func saveSection(_ name: String, id: String?, chatID: String?) {
        apply(core.saveSectionName(name: name, sectionId: id, chatId: chatID))
    }
    func moveChat(_ id: String, to sectionID: String?) { apply(core.moveToSection(chatId: id, sectionId: sectionID)) }
    func deleteSection(_ id: String) { apply(core.deleteSection(sectionId: id)) }
    func beginTeamConversation(_ id: String) { apply(core.beginTeamConversation(sectionId: id)) }
    func dismissUnconfirmedMessage(chatID: String, messageID: String) {
        apply(core.dismissUnconfirmedMessage(chatId: chatID, messageId: messageID))
    }
    func clearSectionError() { apply(core.clearSectionError()) }
    func renameRoom(_ id: String, name: String) { apply(core.renameRoom(id: id, name: name)) }
    func setRoomAvatar(_ id: String, image: String?) { apply(core.setRoomAvatar(id: id, image: image)) }
    func clearRoomError() { apply(core.clearRoomError()) }

    func beginConversation() { apply(core.beginConversation()) }
    func conversationBots(_ query: String) -> [BotChat] { core.searchConversationBots(query: query) }
    func openConversationBot(_ id: String) { apply(core.openConversationBot(id: id)) }
    func toggleConversationMember(_ id: String) { apply(core.toggleConversationMember(id: id)) }
    func updateConversationMessage(_ text: String) { apply(core.updateConversationMessage(text: text)) }
    func createConversationRoom() { apply(core.createConversationRoom()) }
    func retryConversationMessage() { apply(core.retryConversationMessage()) }
    func confirmConversationNotCreated() { apply(core.confirmConversationNotCreated()) }
    func enterCreatedConversation() { apply(core.enterCreatedConversation()) }
    func openCreation() { apply(core.openCreation()) }
    func loadCreationAgents() { apply(core.loadCreationAgents()) }
    func loadCreationAgentModels(_ route: String) { apply(core.loadCreationAgentModels(route: route)) }
    func loadCreationPhotos(reset: Bool) { apply(core.loadCreationPhotos(reset: reset)) }
    func importCreationPhoto(_ image: String, name: String) { apply(core.importCreationPhoto(image: image, name: name)) }
    func createBot(name: String, role: String, look: BotCreationLook, image: String?, model: String?, effort: String?, agentAppearance: Bool) {
        apply(core.createBot(name: name, shape: look.shape, color: look.color, image: image, model: model,
            effort: effort, agentAppearance: agentAppearance, role: role))
    }

    func loadRoleEfforts(_ ref: String) { apply(core.loadRoleEfforts(ref: ref)) }
    func saveRoleMemory(_ id: String, entryID: String?, text: String) {
        apply(core.saveRoleMemory(id: id, entryId: entryID, value: text))
    }
    func forgetRoleMemory(_ id: String, entryID: String) {
        apply(core.forgetRoleMemory(id: id, entryId: entryID))
    }
    func scheduleRoleDaily(_ id: String, title: String, prompt: String, at: Date) {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "HH:mm"
        apply(core.scheduleRoleDaily(id: id, title: title, prompt: prompt,
            time: formatter.string(from: at), zone: TimeZone.current.identifier))
    }
    func deleteRoleSchedule(_ id: String, taskID: String) {
        apply(core.deleteRoleSchedule(id: id, taskId: taskID))
    }
    func duplicateRole(_ id: String) { apply(core.duplicateRole(id: id)) }
    func deleteRole(_ id: String) { apply(core.deleteRole(id: id)) }
    func replacePrimaryRole(_ id: String, replacement: String) {
        apply(core.replacePrimaryRole(current: id, replacement: replacement))
    }
    func openRole(_ id: String) { apply(core.openRole(id: id)) }
    func updateRole(_ id: String, changes: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: changes) else { return }
        apply(core.updateRole(id: id, changesJson: String(decoding: data, as: UTF8.self)))
    }
    func refresh() { recoveryAttempts = 0; apply(core.refresh()) }
    func answer(_ question: BotInteraction, selected: [String], custom: String) {
        let json = (try? JSONEncoder().encode(selected)).map { String(decoding: $0, as: UTF8.self) } ?? "[]"
        apply(core.answerQuestion(id: question.id, selectedJson: json, custom: custom))
    }
    func approve(_ id: String, allow: Bool) { apply(core.answerApproval(id: id, allow: allow)) }
    func answerConfirmation(_ card: BotConfirmation, sessionID: String, confirmed: Bool) {
        apply(core.answerConfirmation(sessionId: sessionID, viewId: card.id, confirmed: confirmed))
    }

    #if DEBUG
    private var designOriginalFailure = ProcessInfo.processInfo.environment["DSH_BOT_IMAGE_FAIL_ONCE"] == "1"
    var designImageData: Data?
    #endif
    private let imageNamespace = UUID().uuidString
    var viewportCacheScope: String { "bot:" + imageNamespace }
    func imageContext(chatID: String, message: BotChatMessage) -> WorkspaceMarkdownImageContext {
        let refs = Dictionary(message.images.map {
            ("/__bot_image__/" + (message.stacksImages ? $0.galleryKey : $0.attachmentId), $0)
        }, uniquingKeysWith: { first, _ in first })
        let sessionID = message.sessionId.isEmpty ? chatID : message.sessionId
        let load: @MainActor @Sendable (String, Bool) async throws -> Data = { [weak self] path, preview in
            guard let self else { throw CancellationError() }
            #if DEBUG
            if self.designFixture, let fixture = self.designImageData {
                if !preview && self.designOriginalFailure { self.designOriginalFailure = false; throw URLError(.cannotLoadFromNetwork) }
                return fixture
            }
            #endif
            if let ref = refs[path] {
                return try await self.images.loadBot(sessionID: ref.sessionId, attachmentID: ref.attachmentId, path: nil, author: nil, preview: preview)
            }
            return try await self.images.loadBot(sessionID: sessionID, attachmentID: nil, path: path, author: message.botId, preview: preview)
        }
        return WorkspaceMarkdownImageContext(id: imageNamespace + ":" + sessionID + ":" + (message.botId ?? ""), dimensions: { path in
            guard let ref = refs[path], ref.width > 0, ref.height > 0 else { return nil }
            return GatewayImageDimensions(width: Int(ref.width), height: Int(ref.height))
        }, loadOriginal: { path in try await load(path, false) }) { path in try await load(path, true) }
    }

    private func receive(_ json: String) {
        let frame = (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any]
        if let id = frame?["requestId"] as? String {
            timeouts.removeValue(forKey: id)?.cancel()
            if let files = submittedFileIDs.removeValue(forKey: id) {
                if frame?["kind"] as? String == "bot-result" { uploads.accepted(files) }
                else if frame?["code"] as? String == "session/attachment-invalid" { uploads.invalidReceipts() }
            }
        }
        if images.acceptBot(json) { return }
        apply(core.acceptJson(json: json))
        if frame?["kind"] as? String == "bot-stream-reset", recoveryAttempts < 3 {
            recovery?.cancel()
            recoveryAttempts += 1
            let delay = recoveryAttempts * 2
            recovery = Task { [weak self] in
                do { try await Task.sleep(for: .seconds(delay)) } catch { return }
                guard let self, self.gateway.state.isConnected else { return }
                self.apply(self.core.refresh())
            }
        }
    }

    private func apply(_ transition: SharedBotTransition) {
        let target = selectedSessionID
        let wasAllowed = snapshot.attachmentsSupported && snapshot.writable
        snapshot = transition.snapshot
        let allowed = snapshot.attachmentsSupported && snapshot.writable
        if selectedSessionID != target || allowed != wasAllowed {
            uploads.select(sessionID: selectedSessionID, allowed: allowed)
        }
        #if DEBUG
        if designFixture {
            if ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] == "approval",
               let request = transition.requests.first(where: { $0.payload.contains("\"endpoint\":\"view-reply\"") }),
               let id = request.correlationId {
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(300))
                    self.apply(self.core.acceptJson(json: "{\"kind\":\"bot-result\",\"requestId\":\"\(id)\",\"endpoint\":\"view-reply\",\"value\":true}"))
                }
            }
            if ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"]?.hasPrefix("conversation") == true || ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] == "teams" {
                for request in transition.requests {
                    guard let id = request.correlationId,
                          let body = try? JSONSerialization.jsonObject(with: Data(request.payload.utf8)) as? [String: Any],
                          let endpoint = body["endpoint"] as? String else { continue }
                    if endpoint == "section-save" || endpoint == "section-delete" || endpoint == "update-room" || endpoint == "set-flags" || endpoint == "create-room" || endpoint == "send" {
                        let payload = body["payload"] as? [String: Any] ?? [:]
                        let value: [String: Any] = endpoint == "create-room" ?
                            ["id": "created-room", "name": "大主管、研究员", "members": payload["members"] ?? []] : // i18n-ignore: 隔离 UI 验收的主机样本
                            ["id": payload["id"] ?? id, "name": payload["name"] ?? snapshot.sections.first { $0.id == payload["id"] as? String }?.name ?? ""]
                        let failure = ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] == "conversation-error"
                        let reply: [String: Any] = failure ?
                            ["kind": "error", "requestId": id, "code": "bot/test-failure", "message": "主机暂时无法创建群聊"] : // i18n-ignore: 隔离 UI 验收的主机样本
                            ["kind": "bot-result", "requestId": id, "endpoint": endpoint, "value": value]
                        if let data = try? JSONSerialization.data(withJSONObject: reply) {
                            Task { @MainActor in
                                try? await Task.sleep(for: .milliseconds(300))
                                self.apply(self.core.acceptJson(json: String(decoding: data, as: UTF8.self)))
                            }
                        }
                    }
                }
            }
            return
        }
        #endif
        for event in transition.notifications { notifications?.notifyBot(gatewayID: profileID, event: event) }
        background?.updateBotWork(transition.hasActiveWork)
        saveTask?.cancel()
        saveTask = Task { [weak self] in
            do { try await Task.sleep(for: .milliseconds(600)) } catch { return }
            guard let self else { return }
            let data = Data(self.core.exportCacheJson().utf8)
            guard !data.isEmpty else { return }
            let url = self.cacheURL
            self.cacheQueue.async {
                do {
                    try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                    try data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
                } catch { }
            }
        }
        for request in transition.requests {
            guard let id = request.correlationId else { continue }
            guard gateway.sendBotRequest(request.payload) else {
                submittedFileIDs.removeValue(forKey: id)
                apply(core.requestFailed(requestId: id, code: "not-connected"))
                continue
            }
            timeouts[id]?.cancel()
            timeouts[id] = Task { [weak self] in
                do { try await Task.sleep(for: .seconds(32)) } catch { return }
                guard let self else { return }
                self.timeouts.removeValue(forKey: id)
                self.submittedFileIDs.removeValue(forKey: id)
                self.apply(self.core.requestFailed(requestId: id, code: "bot-timeout"))
            }
        }
    }
}

/// 首页复用 WorkspaceView 的品牌、连接、设置及抽屉；此处只负责助理内容。
struct BotModeView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase
    @ObservedObject var model: BotModeModel
    let onStandardMode: () -> Void
    var filePreviewStore: AppStore? = nil
    var header = AnyView(EmptyView())
    var safeArea = EdgeInsets()
    var drawerPan = AnyView(EmptyView())
    var scrollEnabled = true
    var onScrollActivityChanged: (Bool) -> Void = { _ in }
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var showsSchedules = false
    @State private var showsRoster = false
    @State private var newBot = false
    @State private var menuOpening = false
    @State private var menuImages: [String: UIImage] = [:]
    @State private var renamingRoom: BotChat?
    @State private var teamAction: TeamAction?
    @State private var teamFilter: String?
    @State private var teamDetail: String?
    @State private var conversationPicker: Bool?
    @State private var openedChat: String?
    @State private var selectedRole: BotRoleSelection?
    @State private var chatSearch = ""
    @State private var searchFocused = false
    @AppStorage(AppFontScale.key) private var fontScale = 1.0
    @AppStorage(AppFontScale.followsSystemKey) private var fontFollowsSystem = false
    private let cardSecondary = Color("BotSecondary")
    private var cardAccent: Color {
        colorScheme == .dark ? Color("BotPurple") : Color(red: 88.0 / 255, green: 65.0 / 255, blue: 144.0 / 255)
    }
    private var chief: BotChat? { model.snapshot.chats.first { $0.id == model.snapshot.mainBotId } }
    private var running: [BotChat] { model.snapshot.chats.filter(\.running) }
    private var openedChatExists: Bool { openedChat.map { id in model.snapshot.chats.contains { $0.id == id } } ?? true }

    var body: some View {
        GeometryReader { geometry in
            let wide = geometry.size.width >= 760 && !dynamicTypeSize.isAccessibilitySize
                && (geometry.size.height >= 500 || searchFocused)
                && AppFontScale.effective(fontScale, followsSystem: fontFollowsSystem) < 1.5
            if wide {
                ScrollView {
                    VStack(alignment: .leading, spacing: 40) {
                        header
                        HStack(alignment: .top, spacing: 48) {
                            assistantContent(wide: true).frame(width: min(440, geometry.size.width * 0.38))
                            chatSection(wide: true).frame(maxWidth: .infinity, alignment: .topLeading)
                        }
                    }
                    .padding(.horizontal, 40).padding(.top, safeArea.top + 18)
                    .padding(.bottom, safeArea.bottom + 24)
                    .readableContentWidth(AdaptiveLayout.workspaceWidth)
                    .background(drawerPan)
                }
                .scrollDisabled(!scrollEnabled).scrollIndicators(.hidden)
                .scrollDismissesKeyboard(.interactively)
                .modifier(WorkspaceScrollPhaseObserver(onChange: onScrollActivityChanged))
                .onDisappear { onScrollActivityChanged(false) }
                .accessibilityIdentifier("bot.wide-home")
            } else { compactHome }
        }
        .foregroundStyle(Color("BotInk"))
        .teamFeedback(model)
        .toolbar(.hidden, for: .navigationBar)
        .navigationDestination(isPresented: Binding(get: { openedChat != nil }, set: { shown in
            if !shown {
                openedChat = nil
                model.select(nil)
            }
        })) {
            if let id = openedChat { BotPrivateChatView(model: model, chatID: id, filePreviewStore: filePreviewStore).id(id) }
        }
        .onChangeCompat(of: model.snapshot.notificationChatId) { _, id in
            if let id { openNotification(id) }
        }
        .onChangeCompat(of: openedChatExists) { _, exists in
            if !exists { openedChat = nil; model.select(nil) }
        }
        .sheet(isPresented: $showsSchedules) { BotScheduleSheet(model: model) }
        .sheet(item: $selectedRole) { role in BotRoleSheet(model: model, id: role.id) }
        .navigationDestination(isPresented: $showsRoster) {
            if model.snapshot.hasSectionList {
                BotTeamHub(model: model, active: $teamDetail, filePreviewStore: filePreviewStore)
            } else { BotRosterView(model: model) }
        }
        .modifier(RoomNameEditor(model: model, target: $renamingRoom, active: openedChat == nil && !showsRoster))
        .sheet(item: $teamAction) { action in
            TeamEditor(model: model, action: action) { id, created in
                if created { teamFilter = nil; teamDetail = id; showsRoster = true }
            }
        }
        .onChangeCompat(of: model.snapshot.sections.map(\.id)) { _, ids in
            if let teamFilter, !ids.contains(teamFilter) { self.teamFilter = nil }
            if let teamDetail, !ids.contains(teamDetail) { self.teamDetail = nil }
        }
        .navigationDestination(isPresented: $newBot) { BotCreationView(model: model) }
        .navigationDestination(isPresented: Binding(get: { conversationPicker != nil }, set: { if !$0 { conversationPicker = nil } })) {
            if let group = conversationPicker {
                BotConversationPicker(model: model, group: group) { id in
                    conversationPicker = nil
                    // 先退出成员页，再由主页进入同一个聊天目的地。
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(350))
                        open(id)
                    }
                }
            }
        }
        .onChangeCompat(of: model.snapshot.conversation.openedId) { _, id in
            if menuOpening, let id { menuOpening = false; open(id) }
        }
        .task {
            model.setForeground(scenePhase == .active)
            model.activate()
            if let id = model.snapshot.notificationChatId { openNotification(id) }
        }
        .onChangeCompat(of: scenePhase) { _, phase in model.setForeground(phase == .active) }
    }

    private func openNotification(_ id: String) {
        showsSchedules = false
        selectedRole = nil
        teamAction = nil
        teamDetail = nil
        showsRoster = false
        newBot = false
        conversationPicker = nil
        open(id)
    }

    private func open(_ id: String) {
        searchFocused = false
        model.select(id)
        openedChat = id
    }

    private var compactHome: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                header
                assistantContent(wide: false).padding(.top, 10)
                chatSection(wide: false)
            }.padding(.horizontal, 22).padding(.top, safeArea.top + 18)
                .padding(.bottom, safeArea.bottom + 16)
                .background(drawerPan)
        }
        .scrollDisabled(!scrollEnabled).scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .modifier(WorkspaceScrollPhaseObserver(onChange: onScrollActivityChanged))
        .onDisappear { onScrollActivityChanged(false) }
    }

    private func assistantContent(wide: Bool) -> some View {
        VStack(alignment: .leading, spacing: wide ? 16 : 12) {
            VStack(alignment: .leading, spacing: wide ? 6 : 3) {
                Text("个人助理").appFont(.system(size: 32, weight: .bold))
                Text("今天也交给我吧。").appFont(.system(size: 15)).foregroundStyle(.secondary)
                    .frame(minHeight: wide ? 21 : 0, alignment: .leading)
            }
            ZStack(alignment: .leading) {
                Button { if let chief { open(chief.id) } } label: {
                    HStack(spacing: 8) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(chief?.name ?? String(localized: "个人助理")).appFont(.system(size: 17, weight: .semibold))
                            Text(chief?.running == true ? String(format: String(localized: "正在为你推进 %lld 件事"), running.count) : String(localized: "随时可以找我聊聊"))
                                .appFont(.system(size: 12)).foregroundStyle(cardAccent)
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 44 + 12)
                        Image("BotConversationMark").renderingMode(.template).resizable().frame(width: 22, height: 18)
                            .frame(width: 44, height: 44).background(.thinMaterial, in: Circle())
                            .overlay(alignment: .topTrailing) {
                                if let chief, let indicator = model.snapshot.chatIndicator(chatId: chief.id) {
                                    BotChatStatusMark(chatID: chief.id, indicator: indicator)
                                }
                            }
                    }.padding(18).contentShape(RoundedRectangle(cornerRadius: 22))
                }.accessibilityLabel(Text(chief.map { String(format: String(localized: "与 %@ 聊聊"), $0.name) } ?? String(localized: "与助理聊聊")))
                    .accessibilityIdentifier("bot.start-chat")

                Button { if let chief { selectedRole = BotRoleSelection(id: chief.id) } } label: {
                    BotAvatar(chat: chief, size: 44, main: true).contentShape(Rectangle())
                }.accessibilityLabel(Text(String(format: String(localized: "查看%@详情"), chief?.name ?? String(localized: "个人助理"))))
                    .accessibilityIdentifier("bot.chief").padding(.leading, 18)
            }.buttonStyle(.plain).disabled(chief == nil).botHomeGlass(radius: 22)
            if !model.snapshot.connected || !model.snapshot.supported || model.snapshot.error != nil {
                VStack(alignment: .leading, spacing: 8) {
                    Text(!model.snapshot.connected ? String(localized: "连接主机后查看个人助理") : !model.snapshot.supported ? String(localized: "请更新主机上的移动网关以使用 Bot 模式") : botErrorText(model.snapshot.error ?? ""))
                        .appFont(.system(size: 15)).foregroundStyle(cardSecondary)
                    if model.snapshot.connected && model.snapshot.supported { Button("重新同步") { model.refresh() }.tint(Color("BotPurple")) }
                }.padding(16).botHomeGlass()
            }
            if model.snapshot.loading && model.snapshot.chats.isEmpty { ProgressView("正在同步助理").frame(maxWidth: .infinity) }
            HStack(spacing: 12) {
                Button { teamDetail = nil; showsRoster = true } label: {
                    HStack(spacing: 8) {
                        if model.snapshot.hasSectionList {
                            TeamPocket(name: "", members: model.snapshot.teamCover, colorIndex: 0, mini: true)
                                .frame(width: 60)
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            Text(model.snapshot.hasSectionList ? LocalizedStringKey("我的团队") : LocalizedStringKey("我的 Bot"))
                                .appFont(.system(size: 16, weight: .semibold))
                            Text(model.snapshot.hasSectionList ? String(format: String(localized: "%lld 个团队 · %lld 位 Bot"), model.snapshot.sections.count, model.snapshot.roster.count) : String(format: String(localized: "%lld 个 Bot"), model.snapshot.roster.count))
                                .appFont(.system(size: 12)).foregroundStyle(cardSecondary)
                                .lineLimit(2).minimumScaleFactor(0.85)
                        }
                    }.padding(.horizontal, 14).padding(.vertical, 10).frame(maxWidth: .infinity, minHeight: 88, alignment: .leading).botHomeGlass(radius: 24)
                }.buttonStyle(.plain).accessibilityIdentifier("bot.roster")
                shortcut(LocalizedStringKey("定时任务"), count: model.snapshot.schedules.count,
                    subtitle: model.snapshot.schedules.first.map { String(format: String(localized: "下次 %@"), $0.next) } ?? String(localized: "查看安排")) { showsSchedules = true }
                    .frame(maxWidth: wide ? 178 : 142)
                    .accessibilityIdentifier("bot.schedules")
            }
        }
    }

    private func chatSection(wide: Bool) -> some View {
        let term = chatSearch.trimmingCharacters(in: .whitespacesAndNewlines)
        let chats = model.snapshot.teamChats(visible: model.searchChats(term), sectionId: teamFilter)
        return VStack(spacing: 0) {
            HStack(spacing: 12) {
                Text("聊天").appFont(.system(size: 20, weight: .semibold)).layoutPriority(1)
                Spacer()
                if !term.isEmpty {
                    Text(String(format: String(localized: "%lld 个结果"), chats.count))
                        .appFont(.system(size: 12)).foregroundStyle(.secondary)
                }
                if !model.snapshot.sections.isEmpty {
                    Menu {
                        Picker("全部团队", selection: $teamFilter) {
                            Text("全部团队").tag(String?.none)
                            ForEach(model.snapshot.sections, id: \.id) { Text($0.name).tag(Optional($0.id)) }
                        }
                    } label: {
                        HStack(spacing: 5) {
                            Text(model.snapshot.sections.first { $0.id == teamFilter }?.name ?? String(localized: "全部团队"))
                                .appFont(.system(size: 14, weight: .medium)).lineLimit(1)
                            Image(systemName: "chevron.down").font(.caption2)
                        }.frame(minWidth: 72, maxWidth: 120, minHeight: 30)
                            .fixedSize(horizontal: true, vertical: false)
                    }.teamMenuButton(circle: false, dark: colorScheme == .dark)
                        .accessibilityIdentifier("bot.team.filter")
                }
                conversationMenu
            }.frame(minHeight: 56)
            if conversationPicker == nil, let error = model.snapshot.conversation.error {
                Text(model.snapshot.conversation.errorDetail ?? error)
                    .appFont(.system(size: 13)).foregroundStyle(.red).frame(maxWidth: .infinity, alignment: .leading)
            }
            BotChatSearchField(text: $chatSearch, focused: $searchFocused)
                .frame(height: 44).padding(.bottom, 12)
            VStack(spacing: 0) {
                if chats.isEmpty {
                    if term.isEmpty && teamFilter != nil { Text("该团队暂无聊天").padding(24) }
                    else if !term.isEmpty {
                        VStack(spacing: 8) {
                            Text("没有找到相关聊天").appFont(.system(size: 17, weight: .semibold))
                            Text("换个关键词试试").appFont(.system(size: 15)).foregroundStyle(cardSecondary)
                        }.frame(maxWidth: .infinity, minHeight: 138).padding(16)
                            .accessibilityIdentifier("bot.search-empty")
                    } else {
                        Text("还没有可用的 Bot，请先在主机上配置助理").appFont(.system(size: 15)).foregroundStyle(cardSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading).padding(16)
                    }
                }
                chatRows(chats)
            }.botHomeGlass(radius: 24)
        }
    }

    @ViewBuilder
    private func chatRows(_ chats: [BotChat]) -> some View {
        ForEach(Array(chats.enumerated()), id: \.element.id) { index, chat in
            Button { open(chat.id) } label: {
                HStack(spacing: 12) {
                    BotAvatar(chat: chat, roster: model.snapshot.chats, size: 46,
                              main: chat.id == model.snapshot.mainBotId)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(chat.name).appFont(.system(size: 17, weight: .semibold)).lineLimit(1)
                        Text(chat.preview.isEmpty ? (chat.room ? String(localized: "群聊") : chat.role) : chat.preview)
                            .appFont(.system(size: 15)).foregroundStyle(cardSecondary).lineLimit(1)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    let indicator = model.snapshot.chatIndicator(chatId: chat.id)
                    if chat.lastAt > 0 || indicator != nil {
                        VStack(alignment: .leading, spacing: 6) {
                            if chat.lastAt > 0 {
                                Text(Date(timeIntervalSince1970: chat.lastAt / 1000), style: .time)
                                    .appFont(.system(size: 11)).foregroundStyle(cardSecondary)
                            }
                            if let indicator {
                                BotChatStatusMark(chatID: chat.id, indicator: indicator)
                            }
                        }
                    }
                }.padding(.leading, 14).padding(.trailing, 16).padding(.vertical, 12).frame(minHeight: 75)
                    .contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityIdentifier("bot.chat." + chat.id)
            .contextMenu {
                if model.snapshot.canMoveChat(id: chat.id) {
                    Button { teamAction = TeamAction(move: chat) } label: { Label("调动团队", systemImage: "person.text.rectangle") }
                        .disabled(model.snapshot.sectionSaving)
                }
                if chat.room && model.snapshot.canRenameRoom {
                    Button { renamingRoom = chat } label: { Label("重命名", systemImage: "pencil") }
                        .disabled(model.snapshot.roomSavingId != nil)
                }
            }
            if index < chats.count - 1 { Divider().padding(.leading, 72) }
        }
    }

    private var conversationMenu: some View {
        Menu {
            Section {
                Button("新建 Bot", systemImage: "plus") { newBot = true }
                    .disabled(!model.snapshot.canCreateBot)
                Button("新建群聊", systemImage: "person.2.fill") { model.beginConversation(); conversationPicker = true }
                    .disabled(!model.snapshot.connected || !model.snapshot.writable || !model.snapshot.conversation.supported)
                if model.snapshot.hasSectionList {
                    Button("新建团队", systemImage: "person.crop.rectangle.stack") {
                        if model.snapshot.sectionUpdateRequired {
                            model.teamNotice = String(localized: "请更新并重启主机端网关，然后重新连接。")
                        } else if model.snapshot.canEditSections {
                            teamAction = TeamAction()
                        }
                    }.disabled(model.snapshot.sectionSaving || (!model.snapshot.canEditSections && !model.snapshot.sectionUpdateRequired))
                }
                Button("查找 Bot…", systemImage: "magnifyingglass") { model.beginConversation(); conversationPicker = false }
            }
            if !model.snapshot.hasSectionList {
                Section {
                    ForEach(model.snapshot.roster, id: \.id) { bot in
                        Button { model.beginConversation(); menuOpening = true; model.openConversationBot(bot.id) } label: {
                            Text(bot.name)
                            if !bot.role.isEmpty { Text(bot.role) }
                            if let image = menuImages[bot.id] { Image(uiImage: image).renderingMode(.original) }
                        }
                        .disabled(model.snapshot.conversation.saving || (bot.hidden &&
                            (!model.snapshot.connected || !model.snapshot.writable || !model.snapshot.conversation.supported)))
                        .accessibilityIdentifier("bot.conversation.open." + bot.id)
                    }
                }
            }
        } label: {
            Image(systemName: "plus").font(.system(size: 17, weight: .regular))
                .frame(width: 30, height: 30)
        }
        .teamMenuButton(circle: true, dark: colorScheme == .dark)
        .accessibilityLabel("新建对话")
        .accessibilityIdentifier("bot.conversation.new")
        .disabled(model.snapshot.conversation.saving)
        .task(id: model.snapshot.hasSectionList ? nil : model.snapshot.roster.map { $0.id + $0.name + ($0.image ?? "") }.joined() + String(colorScheme == .dark)) {
            menuImages = [:]
            guard !model.snapshot.hasSectionList else { return }
            for bot in model.snapshot.roster {
                let request = bot.image.map { PluginIconImageCache.Request(dataURL: $0, isDark: colorScheme == .dark) }
                menuImages[bot.id] = request.flatMap { PluginIconImageCache.shared.cachedImage(for: $0) }
                    ?? BotAvatarPlaceholder.image(name: bot.name, size: 28, scheme: colorScheme)
            }
            for bot in model.snapshot.roster {
                guard !Task.isCancelled else { return }
                if let source = bot.image,
                   let image = await PluginIconImageCache.shared.image(for: .init(dataURL: source, isDark: colorScheme == .dark)),
                   !Task.isCancelled {
                    menuImages[bot.id] = image
                }
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if model.snapshot.conversation.saving { ProgressView().allowsHitTesting(false) }
        }
    }

    private func sectionTitle(_ title: LocalizedStringKey, trailing: String) -> some View {
        HStack { Text(title).appFont(.system(size: 17, weight: .semibold)); Spacer(); Text(trailing).appFont(.system(size: 12)).foregroundStyle(.secondary) }
    }
    private func shortcut(_ title: LocalizedStringKey, count: Int, subtitle: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .firstTextBaseline) {
                    Text(title).appFont(.system(size: 15)); Spacer(minLength: 4)
                    Text("\(count)").appFont(.system(size: 17, weight: .semibold))
                }
                Text(subtitle).appFont(.system(size: 12)).foregroundStyle(cardSecondary).lineLimit(1)
            }.padding(.horizontal, 16).padding(.vertical, 12).frame(maxWidth: .infinity, minHeight: 88, alignment: .leading)
                .botHomeGlass(radius: 24)
        }.buttonStyle(.plain)
    }
}

private struct BotChatStatusMark: View {
    let chatID: String
    let indicator: BotChatIndicator

    var body: some View {
        if indicator.running {
            Circle()
                .fill(DSHColor.success)
                .frame(width: 8, height: 8)
                .frame(width: 20, height: 20)
                .accessibilityLabel(Text("运行中"))
                .accessibilityIdentifier("bot.running." + chatID)
        } else {
            Text(indicator.unreadText)
                .appFont(.system(size: 11, weight: .semibold))
                .foregroundStyle(.white)
                .padding(.horizontal, 5).padding(.vertical, 2)
                .frame(minWidth: 20, minHeight: 20)
                .background(Color(red: 214/255, green: 38/255, blue: 60/255), in: Capsule())
                .accessibilityLabel(Text("未读消息：\(indicator.unreadCount)"))
                .accessibilityIdentifier("bot.unread." + chatID)
        }
    }
}

/// 使用系统搜索控件，保留原生清除、选区、键盘与无障碍行为。
private struct BotChatSearchField: UIViewRepresentable {
    @Environment(\.colorScheme) private var colorScheme
    @Binding var text: String
    @Binding var focused: Bool

    func makeUIView(context: Context) -> UISearchTextField {
        let field = UISearchTextField()
        field.placeholder = String(localized: "搜索聊天名称或内容")
        field.accessibilityIdentifier = "bot.chat-search"
        field.autocapitalizationType = .none
        field.autocorrectionType = .no
        field.returnKeyType = .search
        field.delegate = context.coordinator
        field.setContentHuggingPriority(.defaultLow, for: .horizontal)
        field.addTarget(context.coordinator, action: #selector(Coordinator.changed(_:)), for: .editingChanged)
        return field
    }

    func updateUIView(_ field: UISearchTextField, context: Context) {
        context.coordinator.parent = self
        if field.text != text { field.text = text }
        field.font = .appPreferredFont(forTextStyle: .body)
        field.textColor = UIColor(named: "BotInk")
        field.tintColor = UIColor(named: "BotPurple")
        field.layer.cornerRadius = 13
        field.clipsToBounds = true
        if colorScheme == .dark {
            let tint = UIColor(named: "BotSecondary")
            field.backgroundColor = UIColor(named: "BotGlassTint")
            field.layer.borderWidth = 0.8
            field.layer.borderColor = UIColor(named: "BotGlassRim")?.resolvedColor(with: field.traitCollection).cgColor
            field.attributedPlaceholder = NSAttributedString(string: String(localized: "搜索聊天名称或内容"),
                attributes: [.foregroundColor: tint ?? UIColor.secondaryLabel])
            (field.leftView as? UIImageView)?.tintColor = tint
        } else {
            field.backgroundColor = UIColor(named: "BotPurple")?.withAlphaComponent(0.28)
            field.layer.borderWidth = 0
            let ink = UIColor(named: "BotInk")?.withAlphaComponent(0.8) ?? UIColor.secondaryLabel
            field.attributedPlaceholder = NSAttributedString(string: String(localized: "搜索聊天名称或内容"),
                attributes: [.foregroundColor: ink])
            (field.leftView as? UIImageView)?.tintColor = ink
        }
        if !focused && field.isFirstResponder { field.resignFirstResponder() }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UITextFieldDelegate {
        var parent: BotChatSearchField
        init(_ parent: BotChatSearchField) { self.parent = parent }
        @objc func changed(_ field: UITextField) { parent.text = field.text ?? "" }
        func textFieldDidBeginEditing(_ textField: UITextField) { parent.focused = true }
        func textFieldDidEndEditing(_ textField: UITextField) { parent.focused = false }
        func textFieldShouldReturn(_ textField: UITextField) -> Bool { textField.resignFirstResponder(); return true }
    }
}

private extension View {
    func botHomeGlass(radius: CGFloat = 20) -> some View {
        modifier(BotHomeGlass(radius: radius))
    }

    func botContentCard(vertical: CGFloat = 16) -> some View {
        padding(.horizontal, 16).padding(.vertical, vertical)
            .background(Color("BotCard"), in: RoundedRectangle(cornerRadius: 20))
    }
}

private struct BotHomeGlass: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    let radius: CGFloat

    func body(content: Content) -> some View {
        let dark = colorScheme == .dark
        return content.glassSurface(radius: radius, dark: dark,
            tint: dark ? Color("BotCard").opacity(0.86) : .white.opacity(0.12),
            clear: true, shadowOpacity: 0.06)
    }
}

private struct BotScheduleSheet: View {
    @ObservedObject var model: BotModeModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    private var footer: some View {
        Text(String(format: String(localized: "完成后，%@ 会在聊天里告诉你。"),
            model.snapshot.chats.first { $0.id == model.snapshot.mainBotId }?.name ?? String(localized: "助理")))
            .appFont(.system(size: 12)).foregroundStyle(.secondary)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            HStack {
                Text("定时任务").appFont(.system(size: 22, weight: .semibold))
                    .accessibilityIdentifier("bot.panel-title")
                Spacer()
                Button { dismiss() } label: {
                    Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).frame(width: 40, height: 40)
                }
                .glassCircleButton()
                .accessibilityLabel("关闭")
                .accessibilityIdentifier("bot.schedules-close")
            }
            Text("让助理按时替你做事。").appFont(.system(size: 15)).foregroundStyle(.secondary)
            ScrollView {
                LazyVStack(spacing: 12) {
                    if model.snapshot.schedules.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            if let error = model.snapshot.error {
                                Text(botErrorText(error))
                                Button("重新同步") { model.refresh() }.tint(Color("BotPurple")).foregroundStyle(Color("BotPurple"))
                            } else if model.snapshot.loading {
                                Text("正在同步助理")
                            } else { Text("还没有定时任务") }
                        }.foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading)
                            .botContentCard().accessibilityIdentifier("bot.panel-state")
                    }
                    ForEach(model.snapshot.schedules, id: \.id) { task in
                        HStack(spacing: 12) {
                            Image(systemName: "clock").font(.system(size: 20)).foregroundStyle(Color("BotPurple"))
                                .frame(width: 36, height: 36).background(Color("BotLavenderSoft"), in: RoundedRectangle(cornerRadius: 12))
                            VStack(alignment: .leading, spacing: 4) {
                                Text(task.title).appFont(.system(size: 17, weight: .semibold))
                                Text(task.status).appFont(.system(size: 12)).foregroundStyle(.secondary)
                            }.frame(maxWidth: .infinity, alignment: .leading)
                            Text(task.next).appFont(.system(size: 17, weight: .semibold)).foregroundStyle(Color("BotPurple"))
                                .multilineTextAlignment(.trailing)
                                .frame(maxWidth: 110, alignment: .trailing)
                        }.padding(16).frame(minHeight: 96).background(Color("BotCard"), in: RoundedRectangle(cornerRadius: 22))
                    }
                    if colorScheme == .dark { footer.padding(.top, 6) }
                }
            }
            if colorScheme != .dark { footer }
        }.padding(.horizontal, 20).padding(.top, 28).padding(.bottom, 20)
            .foregroundStyle(Color("BotInk"), Color("BotSecondary")).background(Color("BotGroupedSurface"))
            .presentationDetents([.height(660)]).presentationDragIndicator(.visible)
            .modifier(BotSheetPresentation())
    }
}

private struct BotSheetPresentation: ViewModifier {
    @ViewBuilder func body(content: Content) -> some View {
        if #available(iOS 16.4, *) { content.presentationCornerRadius(32).presentationBackground(Color("BotGroupedSurface")) }
        else { content.background(Color("BotGroupedSurface")) }
    }
}

struct BotRoleSelection: Identifiable {
    let id: String
}

struct BotAvatar: View {
    @Environment(\.colorScheme) private var colorScheme
    let chat: BotChat?
    var roster: [BotChat] = []
    var size: CGFloat = 28
    var main = false

    var body: some View {
        let members = chat?.room == true && chat?.image == nil
            ? chat?.memberIds.compactMap { id in roster.first { $0.id == id } } ?? [] : []
        let seats = BotAvatarLayout.shared.seats(memberCount: Int32(members.count))
        Group {
            if !seats.isEmpty {
                ZStack(alignment: .topLeading) {
                    ForEach(seats.indices, id: \.self) { index in
                        let seat = seats[index]
                        let side = size * seat.side
                        Group {
                            if index == 3 && members.count > 4 {
                                Text("+\(members.count - 3)").appFont(.system(size: side * 0.36, weight: .semibold))
                            } else {
                                BotFace(image: members[index].image, size: side, name: members[index].name)
                            }
                        }
                        .frame(width: side, height: side)
                        .background(Color("BotLavenderSoft"))
                        .clipShape(Circle())
                        .overlay { Circle().strokeBorder(colorScheme == .dark ? Color("BotLine") : .white, lineWidth: 1) }
                        .offset(x: size * seat.x, y: size * seat.y)
                    }
                }.frame(width: size, height: size, alignment: .topLeading)
            } else {
                let face = members.first ?? chat
                BotFace(image: face?.image, size: size,
                        name: face?.name ?? (main ? String(localized: "个人助理") : "?"), room: face?.room == true)
            }
        }.accessibilityHidden(true)
    }
}

struct BotAvatarPlaceholder: View {
    let name: String
    let size: CGFloat
    var snapshot = false
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let dark = colorScheme == .dark
        let initial = name.trimmingCharacters(in: .whitespacesAndNewlines).first.map(String.init) ?? "?"
        ZStack {
            if snapshot {
                Circle().fill(Color("BotLavenderSoft"))
            } else {
                Circle().fill(.ultraThinMaterial)
            }
            Circle().fill(LinearGradient(colors: [
                Color.white.opacity(dark ? 0.12 : 0.55),
                Color("BotPurple").opacity(dark ? 0.23 : 0.16),
                Color("BotBlue").opacity(dark ? 0.22 : 0.18)
            ], startPoint: .topLeading, endPoint: .bottomTrailing))
            Circle().strokeBorder(.white.opacity(dark ? 0.24 : 0.75), lineWidth: min(1, size * 0.025))
            Text(initial)
                .font(.system(size: size * 0.44, weight: .semibold, design: .rounded))
                .foregroundStyle(dark ? Color("BotInk") : Color(red: 0.32, green: 0.25, blue: 0.57))
                .lineLimit(1).minimumScaleFactor(0.6)
        }.frame(width: size, height: size).accessibilityHidden(true)
    }

    // 原生菜单和系统分享建议只接收位图，导出时用同色的静态底层替代实时模糊。
    @MainActor static func image(name: String, size: CGFloat, scheme: ColorScheme) -> UIImage? {
        let renderer = ImageRenderer(content: BotAvatarPlaceholder(name: name, size: size, snapshot: true)
            .environment(\.colorScheme, scheme))
        renderer.scale = 3
        return renderer.uiImage
    }
}

struct BotFace: View {
    let image: String?
    let size: CGFloat
    var tile = false
    var name: String?
    var room = false
    @State private var loaded: (request: PluginIconImageCache.Request, image: UIImage)?
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let request = image.map { PluginIconImageCache.Request(dataURL: $0, isDark: colorScheme == .dark) }
        let cached = request.flatMap { PluginIconImageCache.shared.cachedImage(for: $0) }
        let rendered = cached ?? (loaded?.request == request ? loaded?.image : nil)
        ZStack {
            if tile && (rendered != nil || name == nil) {
                RoundedRectangle(cornerRadius: size * 0.28).fill(Color("BotLavenderSoft"))
            }
            if let rendered {
                Image(uiImage: rendered).resizable().aspectRatio(contentMode: room ? .fill : .fit)
                    .frame(width: size, height: size).clipShape(RoundedRectangle(cornerRadius: size / 3))
            } else if let name {
                BotAvatarPlaceholder(name: name, size: size)
            }
        }.frame(width: size, height: size).accessibilityHidden(true)
            .task(id: rendered == nil ? request : nil) {
                guard let request, rendered == nil,
                      let image = await PluginIconImageCache.shared.image(for: request),
                      !Task.isCancelled else { return }
                loaded = (request, image)
            }
    }
}

struct BotPrivateChatView: View {
    @Environment(\.colorScheme) private var colorScheme
    @ObservedObject var model: BotModeModel
    let chatID: String
    var filePreviewStore: AppStore? = nil
    var embedded = false
    var originTeamID: String? = nil
    @State private var detailTeamID: String?
    @State private var chatTitleWidth: CGFloat?
    @Environment(\.dismiss) private var dismiss
    @State private var mentionDraft = BotMentions.shared.emptyDraft()
    @State private var selection = NSRange(location: 0, length: 0)
    @State private var selectionRequest: ComposerSelectionRequest?
    @State private var question: BotQuestionSelection?
    @State private var genuiDetail: GenuiDetail?
    @State private var showsSchedules = false
    @State private var viewportProxy = ConversationViewportProxy()
    @State private var viewportTimeline = ConversationTimeline()
    @State private var hasPresentedHistory = false
    @State private var scrollToBottomRequest = 0
    @State private var isPinnedToBottom = true
    @State private var bottomSafeAreaInset: CGFloat = 0
    @State private var additionalKeyboardInset: CGFloat = 0
    @State private var role: BotRoleSelection?
    @State private var showsMembers = false
    @State private var focused = false
    @State private var photos: [PhotosPickerItem] = []
    @State private var importingPhotos = false
    @State private var pickedImages: [GatewayOutgoingImage] = []
    @State private var showPhotos = false
    @State private var cameraCapture: ComposerCameraCapture?
    @State private var requestingCamera = false
    @State private var showFiles = false
    @State private var fileTarget: String?
    @State private var inputError: String?
    @State private var inputHeight: CGFloat = 74
    @State private var submittedAttachment: String?
    private var conversationSurface: Color { colorScheme == .dark ? Color("BotLavender") : Color(uiColor: .systemBackground) }
    private let maxImages = 4
    private let maxImageBytes = 12 * 1024 * 1024
    private var imageRoom: Int { min(maxImages - pickedImages.count, 20 - pickedImages.count - model.uploads.drafts.count) }
    private var cameraSessionID: String? {
        let state = model.snapshot
        guard state.selectedChatId == chatID, state.connected, state.writable,
              state.attachmentsSupported, !state.attachmentSending else { return nil }
        return model.selectedSessionID
    }
    @Environment(\.accessibilityReduceMotion) private var reduceVoiceMotion
    @State private var voiceFlight: VoiceBubbleFlight?
    @State private var voiceState: SharedVoiceInputSnapshot?
    @State private var voiceToast: String?
    private var voice: VoiceInputAdapter? { filePreviewStore?.voiceInput }
    private var draft: String { mentionDraft.text }

    private var showsImageVoice: Bool { !pickedImages.isEmpty && voiceState?.supported == true }
    private var canSubmit: Bool {
        model.snapshot.connected && model.snapshot.writable && !model.snapshot.attachmentSending &&
            !importingPhotos && !model.uploads.preparing && (model.uploads.drafts.isEmpty || model.uploads.canSend)
    }

    private func submitDraft() { sendDraft(voicePreview: "") }

    private func sendDraft(voicePreview: String) {
        let previous = model.snapshot
        let display = mentionDraft.displayText()
        guard canSubmit, let requestID = model.send(mentionDraft.wireText(), displayText: display,
                                                   images: pickedImages) else { return }
        if !voicePreview.isEmpty && !reduceVoiceMotion {
            let target = VoiceSendTarget(requestId: requestID, previous: previous, text: display)
            voiceFlight = VoiceBubbleFlight(target: target, preview: voicePreview)
        }
        if !pickedImages.isEmpty || !model.uploads.drafts.isEmpty { submittedAttachment = requestID }
        else { mentionDraft = BotMentions.shared.emptyDraft() }
        focused = false
    }

    private func submitVoiceTranscript(context: String, text: String, preview: String) {
        guard context == "bot-" + chatID, model.snapshot.selectedChatId == chatID else { return }
        let shouldSubmit = !hasDraft || !pickedImages.isEmpty
        mentionDraft = mentionDraft.replacingText(value: text)
        if shouldSubmit { sendDraft(voicePreview: preview) }
    }

    private var mentionTrigger: BotMentionTrigger? {
        guard focused, selection.length == 0, let cursor = Int32(exactly: selection.location), !model.snapshot.attachmentSending else { return nil }
        return mentionDraft.trigger(cursor: cursor)
    }
    private var referenceSearchKey: String? {
        guard model.snapshot.referencesSupported, let trigger = mentionTrigger else { return nil }
        return chatID + (trigger.quoted ? ":quoted:" : ":") + trigger.query
    }
    private var hasDraft: Bool {
        mentionDraft.hasQuotes() || !draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
            !pickedImages.isEmpty || !model.uploads.drafts.isEmpty
    }
    private var chat: BotChat? { model.snapshot.chats.first { $0.id == chatID } }
    private var personal: Bool { chat?.room == false && !embedded }
    private var isChief: Bool { chatID == model.snapshot.mainBotId }
    private var composerPlaceholder: String {
        guard colorScheme == .dark, let chat else { return String(localized: "描述你想要构建的内容") }
        return chat.room ? String(localized: "发消息到群聊…")
            : String(format: String(localized: "发消息给 %@…"), chat.name)
    }

    var body: some View {
        conversationNavigation
            .navigationDestination(isPresented: Binding(get: { detailTeamID != nil }, set: { if !$0 { detailTeamID = nil } })) {
                if let id = detailTeamID {
                    TeamDetail(model: model, id: id, filePreviewStore: filePreviewStore) { detailTeamID = $0 }
                        .id(id)
                }
            }
            .onAppear {
                if model.snapshot.selectedChatId != chatID { model.select(chatID) }
                #if DEBUG
                if ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] == "image-voice",
                   let data = model.designImageData, pickedImages.isEmpty {
                    appendPreparedImages([GatewayOutgoingImage(mediaType: "image/png", data: data)])
                }
                #endif
            }
            .background {
                if let voice {
                    BotVoiceBinding(voice: voice, chatID: chatID, focused: focused, draft: draft,
                        snapshot: $voiceState, toast: $voiceToast, submit: submitVoiceTranscript,
                        focusEditor: { focused = true }) { mentionDraft = mentionDraft.replacingText(value: $0) }
                }
            }
            .onChangeCompat(of: chatID) { _, id in
                voiceFlight = nil
                hasPresentedHistory = false
                isPinnedToBottom = true
                genuiDetail = nil
                model.select(id)
            }
            .onChangeCompat(of: pickedImages.map(\.id)) { _, _ in voice?.attachmentsChanged() }
            .onChangeCompat(of: model.uploads.drafts.map(\.id)) { _, _ in voice?.attachmentsChanged() }
            .onChangeCompat(of: hasDraft) { _, filled in if filled { voice?.setVoiceMode(false) } }
            .onChangeCompat(of: model.snapshot.lastAttachmentAck) { _, ack in
                if let ack, ack == submittedAttachment {
                    mentionDraft = BotMentions.shared.emptyDraft()
                    pickedImages = []
                    focused = false
                    submittedAttachment = nil
                }
            }
            .task(id: referenceSearchKey) {
                guard referenceSearchKey != nil, let trigger = mentionTrigger else { model.clearReferenceSearch(); return }
                do { try await Task.sleep(for: .milliseconds(180)) } catch { return }
                model.searchReferences(trigger.query, quoted: trigger.quoted)
            }
            .sheet(item: $question) { selection in
                BotQuestionSheet(question: selection.value) { selected, custom in
                    model.answer(selection.value, selected: selected, custom: custom)
                    question = nil
                }
            }
            .sheet(isPresented: $showsSchedules) { BotScheduleSheet(model: model) }
            .sheet(item: $genuiDetail) { GenuiDetailSheet(detail: $0) }
            .sheet(item: $role) { selected in BotRoleSheet(model: model, id: selected.id) }
            .sheet(isPresented: $showsMembers) {
                BotMemberSheet(model: model, roomID: chatID)
            }
            .modifier(BotFilePreviewPresentation(store: filePreviewStore, chatID: chatID))
            .fullScreenCover(item: $cameraCapture) { capture in
                ComposerCameraPicker { result in
                    cameraCapture = nil
                    finishCameraCapture(result, target: capture.sessionID)
                }
                .ignoresSafeArea()
            }
            .alert("添加附件", isPresented: attachmentErrorPresented) {
                Button("好", role: .cancel) {}
            } message: {
                Text(inputError ?? model.attachmentError ?? "")
            }
    }

    private var attachmentErrorPresented: Binding<Bool> {
        Binding(
            get: { inputError != nil || model.attachmentError != nil },
            set: { presented in
                if !presented {
                    inputError = nil
                    if model.attachmentError != nil { model.clearAttachmentError() }
                }
            }
        )
    }

    private func conversationLayout(topInset: CGFloat) -> some View {
        GeometryReader { geometry in
            let extraInset = min(additionalKeyboardInset, max(0, geometry.size.height - 1))
            ZStack(alignment: .bottom) {
                VStack(spacing: 0) {
                    if embedded {
                        HStack {
                            identity
                            Spacer()
                            if chat?.room == true { moreButton }
                        }.padding(.horizontal, 16).frame(minHeight: 66)
                    }
                    // 顶部留白随消息滚动，让导航栏的柔和边缘能采样下方内容。
                    timeline(topInset: topInset)
                }
                ConversationComposerChrome(background: personal && colorScheme == .light ? Color("BotLavenderSoft") : conversationSurface, contentHeight: $inputHeight,
                    showsJump: hasPresentedHistory && !model.snapshot.messages.isEmpty && !isPinnedToBottom,
                    isGenerating: chat?.running == true, onJump: { scrollToBottomRequest &+= 1 }) {
                        EmptyView()
                    } content: {
                        composer
                    }.zIndex(2)
                if let voiceToast {
                    Text(voiceToast)
                        .appFont(.system(size: 14, weight: .medium)).foregroundStyle(.white)
                        .padding(.horizontal, 18).padding(.vertical, 11)
                        .background(Color.black.opacity(0.78), in: Capsule())
                        .padding(.bottom, inputHeight + 16)
                        .allowsHitTesting(false).zIndex(3)
                }
                if let voiceState, voiceState.overlayVisible || !voiceState.releasePreview.isEmpty || voiceFlight != nil {
                    let current = voiceFlight
                    VoiceTranscriptBackdrop(state: voiceState, flight: current) {
                        if voiceFlight === current { voiceFlight = nil }
                    }.allowsHitTesting(false).zIndex(2.5)
                }
                if let voiceState, voiceState.overlayVisible {
                    VoiceRipplePanel(state: voiceState)
                        .frame(height: geometry.size.height * VoiceInputInteraction.shared.OVERLAY_HEIGHT_FRACTION)
                        .allowsHitTesting(false).zIndex(3)
                }
            }
            .padding(.bottom, extraInset)
        }
        .background {
            if personal && colorScheme == .light {
                DeepOceanBackground(lavender: true, animationPaused: true)
                    .overlay(LinearGradient(colors: [
                        Color(red: 0.977, green: 0.969, blue: 1).opacity(0.52),
                        Color(red: 0.98, green: 0.976, blue: 0.996).opacity(0.92),
                        Color(red: 0.977, green: 0.969, blue: 1).opacity(0.86)
                    ], startPoint: .top, endPoint: .bottom))
                    .ignoresSafeArea()
            } else {
                conversationSurface.ignoresSafeArea()
            }
        }
        .ignoresSafeArea(.container, edges: .bottom)
        .background {
            WindowBottomSafeAreaReader(bottomInset: $bottomSafeAreaInset, keyboardInset: $additionalKeyboardInset)
                .ignoresSafeArea(.container, edges: .bottom)
        }
        .overlay(alignment: .top) {
            if #available(iOS 26.0, *) {
                if personal && topInset > 0 {
                    // 保留系统软边缘，给两行标题补一层渐隐材质，避免大字消息与副标题重叠。
                    Rectangle().fill(.ultraThinMaterial)
                        .frame(height: topInset + 16)
                        .mask(LinearGradient(stops: [
                            .init(color: .black.opacity(0.55), location: 0),
                            .init(color: .black.opacity(0.72), location: max(0, 1 - 32 / (topInset + 16))),
                            .init(color: .clear, location: 1)
                        ], startPoint: .top, endPoint: .bottom))
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
            } else if embedded || topInset > 0 {
                ConversationTopGlass()
                    .frame(height: embedded ? 12 : topInset + 32)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
        }
        .foregroundStyle(.primary)
    }

    private var conversationNavigation: some View {
        Group {
            if embedded {
                conversationLayout(topInset: 0)
            } else {
                ConversationTopSafeArea { topInset in
                    conversationLayout(topInset: topInset)
                        .onGeometryChange(for: CGFloat.self) { proxy in
                            // 返回键占 44 点，两侧各留 16 点，头像与返回键间隔 12 点。
                            min(340, max(0, proxy.size.width - 88))
                        } action: { chatTitleWidth = $0 }
                }
            }
        }
            .toolbar(embedded ? .hidden : .visible, for: .navigationBar)
            .navigationBarTitleDisplayMode(.inline)
            .toolbarRole(.editor)
            .toolbarBackground(.hidden, for: .navigationBar)
            .modifier(ConversationScrollEdgeStyle())
            .toolbar {
                if #available(iOS 26.0, *), !embedded {
                    ToolbarItem(placement: .principal) { navigationTitleContent }
                    if chat?.room == true {
                        ToolbarItem(placement: .topBarTrailing) { moreButton }.sharedBackgroundVisibility(.hidden)
                    }
                }
            }
            .legacyConversationNavigation(enabled: !embedded) {
                navigationTitleContent
            } actions: {
                if chat?.room == true { moreButton }
            }
            .tint(.primary)
    }

    private func timeline(topInset: CGFloat) -> some View {
        let snapshot = model.snapshot
        let messages = snapshot.selectedChatId == chatID ? snapshot.messages : []
        let interactions = snapshot.interactions.filter { $0.chatId == chatID }
        let liveWork = snapshot.visibleLiveWork(chatId: chatID)
        let canLoadEarlier = !snapshot.historyLoading && snapshot.connected && snapshot.supported
        let historyControls: [ConversationViewportEntry]
        if snapshot.selectedChatId == chatID && snapshot.hasEarlier {
            historyControls = [ConversationViewportEntry(id: "bot-load-earlier", revision: canLoadEarlier ? 1 : 0,
                content: AnyView(Button("加载更早消息") { model.loadEarlier() }
                    .disabled(!canLoadEarlier).frame(maxWidth: .infinity).padding(.bottom, 18)))]
        } else {
            historyControls = []
        }

        return ConversationViewport(
            proxy: viewportProxy,
            sessionID: chatID,
            cacheScope: model.viewportCacheScope,
            timeline: viewportTimeline,
            supplementalEntries: historyControls,
            makeEntries: { _ in historyEntries(snapshot: snapshot, messages: messages, interactions: interactions, liveWork: liveWork) },
            projectedRevision: model.viewportRevision,
            hasProjectedConversationContent: !messages.isEmpty || !interactions.isEmpty || !historyControls.isEmpty || liveWork != nil,
            topInset: topInset + 18,
            bottomInset: inputHeight + ConversationComposerChromeMetrics.bottomClearance,
            scrollToBottomToken: scrollToBottomRequest,
            onContentAvailabilityChanged: { id, available in
                Task { @MainActor in
                    if id == chatID { hasPresentedHistory = available }
                }
            },
            onPinnedToBottomChanged: { pinned in
                Task { @MainActor in isPinnedToBottom = pinned }
            },
            onScrolledFromTopChanged: { _ in },
            onBottomAlignmentCompleted: {},
            onApproachingTop: {}
        )
        .id(chatID)
        .overlay(alignment: .top) {
            if snapshot.historyLoading && messages.isEmpty && interactions.isEmpty {
                ProgressView("正在读取聊天").padding(.top, topInset + 18)
            }
        }
        .onChangeCompat(of: focused) { _, isFocused in
            if isFocused { scrollToBottomRequest &+= 1 }
        }
        .onChangeCompat(of: messages.last?.id) { _, _ in
            if messages.last?.delivery == "sending" { scrollToBottomRequest &+= 1 }
        }
        .task(id: messages.first?.id) {
            let candidates = messages.suffix(24) + messages.dropLast(24).prefix(12)
            let sources = candidates.compactMap { message -> String? in
                if message.streaming || message.text.isEmpty ||
                    message.kind == "user" || message.kind == "event" || message.kind == "divider" { return nil }
                return message.text
            }
            await withTaskGroup(of: Void.self) { group in
                group.addTask(priority: .utility) {
                    for source in sources {
                        guard !Task.isCancelled else { return }
                        _ = PreparedMarkdownCache.document(for: source, filePaths: [])
                    }
                }
            }
        }
    }

    private func historyEntries(snapshot: SharedBotSnapshot, messages: [BotChatMessage],
                                interactions: [BotInteraction], liveWork: BotLiveWork?) -> [ConversationViewportEntry] {
        let roster = Dictionary(snapshot.chats.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let palette = BotBubblePalette(chats: snapshot.chats, mainBotId: snapshot.mainBotId)
        let conversation = roster[chatID]
        let room = conversation?.room == true
        let fallback = room ? nil : conversation
        let replyDecorations = snapshot.replyDecorations
        let deliveredBySession = Dictionary(grouping: messages.filter { !$0.sessionId.isEmpty && !$0.files.isEmpty },
                                            by: \.sessionId).mapValues { messages in
            let paths = Set(messages.flatMap { $0.files.map(\.path) })
            return paths.sorted().map { PresentedFile(path: $0) }
        }
        let destination = voiceFlight?.target.messageId(snapshot: snapshot)
        let rows = messages.map { message in
            let decoration = replyDecorations[message.id]
            let author = message.botId.flatMap { roster[$0] } ?? (message.activity == nil ? fallback : nil)
            let main = author?.id == snapshot.mainBotId
            let bubbleRGB = palette.rgb(botId: message.botId ?? author?.id, dark: colorScheme == .dark)
            let containsInlineCode = message.text.contains("`") || message.quoteParts.contains { $0.type == "text" && $0.text.contains("`") }
            let knownFiles = containsInlineCode ? deliveredBySession[message.sessionId, default: []] : []
            var revision = Hasher()
            revision.combine(message.hash)
            revision.combine(author?.id)
            revision.combine(author?.name)
            revision.combine(author?.image)
            revision.combine(author?.room)
            let showTime = !room && snapshot.showsPrivateTime(messageId: message.id)
            revision.combine(showTime)
            revision.combine(room)
            revision.combine(main)
            revision.combine(bubbleRGB)
            revision.combine(knownFiles)
            revision.combine(decoration?.hash)
            return ConversationViewportEntry(id: "bot-message-" + message.id, revision: revision.finalize(),
                content: AnyView(BotMessageRow(message: message, flight: message.id == destination ? voiceFlight : nil, author: author, room: room, showTime: showTime, main: main, bubbleRGB: bubbleRGB,
                    chatID: chatID, model: model, output: filePreviewStore?.voiceInput.output, knownFiles: knownFiles, decoration: decoration, onReply: quoteMessage, onShowProfile: { id in
                        viewportProxy.prepareForOverlayPresentation()
                        role = BotRoleSelection(id: id)
                    }, onOpenFile: { path in
                        // SwiftUI 的链接回调可能在视图更新期间触发。
                        Task { @MainActor in
                            focused = false
                            viewportProxy.prepareForOverlayPresentation()
                            filePreviewStore?.openBotFile(chatID: chatID, messageID: message.id, path: path)
                        }
                    }, onGenuiDetails: { detail in
                        focused = false
                        viewportProxy.prepareForOverlayPresentation()
                        genuiDetail = detail
                    }).frame(maxWidth: 748).frame(maxWidth: .infinity).padding(.bottom, decoration?.joinsNext == true ? 4 : 18)),
                allowsHeightCaching: !message.streaming,
                layoutRevision: message.hash ^ showTime.hashValue ^ room.hashValue ^ (knownFiles.isEmpty ? 0 : knownFiles.hashValue) ^ (decoration?.hash ?? 0),
                preservesContentIdentity: true)
        }
        let interactionRows = interactions.map { interaction in
            ConversationViewportEntry(id: "bot-interaction-" + interaction.id, revision: interaction.hash,
                content: AnyView(interactionRow(interaction)))
        }
        guard let liveWork else { return rows + interactionRows }
        let author = liveWork.botId.flatMap { roster[$0] } ?? conversation
        var revision = Hasher()
        revision.combine(liveWork.hash)
        revision.combine(author?.hash)
        revision.combine(author?.memberIds.compactMap { roster[$0]?.image })
        let status = BotLiveWorkRow(work: liveWork, author: author, roster: snapshot.chats,
                                    main: author?.id == snapshot.mainBotId)
        return rows + interactionRows + [
            ConversationViewportEntry(id: "bot-live-work", revision: revision.finalize(),
                content: AnyView(status.frame(maxWidth: 748).frame(maxWidth: .infinity).padding(.bottom, 18)),
                preservesContentIdentity: true)
        ]
    }

    private func interactionRow(_ interaction: BotInteraction) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(interaction.kind == "approval" ? String(localized: "需要你批准") : String(localized: "助理在等你回答"))
                .appFont(.system(size: 12)).foregroundStyle(.secondary)
            Text(interaction.title).appFont(.system(size: 17, weight: .semibold))
            if !interaction.detail.isEmpty {
                Text(interaction.detail).appFont(.system(size: 15)).foregroundStyle(.secondary)
            }
            if interaction.kind == "approval" {
                HStack {
                    Button("拒绝", role: .destructive) { model.approve(interaction.id, allow: false) }
                    Spacer()
                    Button("仅允许这一次") { model.approve(interaction.id, allow: true) }
                }
            } else {
                Button("回答") { question = BotQuestionSelection(value: interaction) }
            }
        }
        .botContentCard().frame(maxWidth: 748, alignment: .leading).frame(maxWidth: .infinity).padding(.bottom, 18)
    }

    @ViewBuilder private var navigationTitleContent: some View {
        if personal, let team = model.snapshot.teamForChat(chatId: chatID) {
            HStack(spacing: 8) {
                identity.frame(maxWidth: .infinity, alignment: .leading)
                Button {
                    focused = false
                    if originTeamID == team.id { dismiss() }
                    else { detailTeamID = team.id }
                } label: {
                    HStack(spacing: 4) {
                        Text(team.name).appFont(.system(size: 13, weight: .medium)).lineLimit(1)
                        Image(systemName: "chevron.forward").font(.system(size: 10, weight: .medium))
                    }
                    .foregroundStyle(Color("BotPurple"))
                }
                .teamMenuButton(circle: false, dark: colorScheme == .dark)
                .controlSize(.regular)
                .accessibilityIdentifier("bot.chat-team")
                .frame(maxWidth: min(148, (chatTitleWidth ?? 240) * 0.46), alignment: .trailing)
            }.frame(width: chatTitleWidth, height: 44).foregroundStyle(Color("BotInk"))
        } else {
            identity.frame(maxWidth: 220).fixedSize(horizontal: false, vertical: true)
        }
    }

    private var identity: some View {
        Button {
            guard let chat else { return }
            focused = false
            if chat.room { showsMembers = true }
            else { role = BotRoleSelection(id: chat.id) }
        } label: {
            HStack(spacing: personal ? 8 : 10) {
                BotAvatar(chat: chat, roster: model.snapshot.chats, size: 36, main: isChief)
                let name = Text(chat?.name ?? String(localized: "个人助理"))
                    .appFont(.system(size: 17, weight: .semibold)).lineLimit(1)
                ViewThatFits(in: .vertical) {
                    VStack(alignment: .leading, spacing: 2) {
                        name
                        Text(chat?.room == true ? String(localized: "群聊") : (chat?.role.isEmpty == false ? chat!.role : String(localized: "随时为你效劳")))
                            .appFont(.system(size: 12)).foregroundStyle(.secondary).lineLimit(1)
                    }.fixedSize(horizontal: false, vertical: true)
                    name
                }.frame(maxHeight: personal ? 44 : nil)
            }.accessibilityElement(children: .combine)
        }.buttonStyle(.plain).disabled(chat == nil).accessibilityIdentifier("bot.chat-identity")
    }
    @ViewBuilder private var moreButton: some View {
        if #available(iOS 26.0, *) {
            BotChatMoreButton(refresh: model.refresh, schedules: { showsSchedules = true })
                .frame(width: 44, height: 44)
        } else {
            Menu {
                Button("重新同步", systemImage: "arrow.clockwise", action: model.refresh)
                Button("定时任务", systemImage: "clock") { showsSchedules = true }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 19, weight: .semibold))
                    .legacyConversationControl()
            }
            .menuOrder(.fixed)
            .accessibilityLabel("更多操作")
            .accessibilityIdentifier("bot.chat-more")
        }
    }
    private var composer: some View {
        VStack(spacing: 6) {
            if let trigger = mentionTrigger {
                let matching = model.snapshot.referenceSearch.flatMap { search in
                    search.chatId == chatID && search.query == trigger.query && search.quoted == trigger.quoted ? search : nil
                }
                let members = trigger.quoted || trigger.query.contains("/") ? [] :
                    BotMentions.shared.members(chatId: chatID, chats: model.snapshot.chats, query: trigger.query)
                BotMentionMenu(model: model, candidates: members + (matching?.items ?? []),
                    loading: model.snapshot.referencesSupported && model.snapshot.connected && (matching?.loading ?? true),
                    unavailable: matching?.unavailable == true,
                    pick: { candidate, label in updateMention(mentionDraft.insert(trigger: trigger, candidate: candidate, label: label)) },
                    drill: { path in updateMention(mentionDraft.drill(trigger: trigger, path: path)) })
            }
            if let error = model.snapshot.error { Text(botErrorText(error)).appFont(.caption).foregroundStyle(.secondary) }
            if let voice, let pending = voiceState?.pendingTranscript {
                HStack {
                    Text(pending).lineLimit(2)
                    Button("插入") { voice.insertPending() }
                    Button("丢弃") { voice.dismissFeedback() }
                }.appFont(.caption)
            }
            ComposerQuoteStack(parts: mentionDraft.quoteParts().map { GatewayTextPart(type: $0.type, text: $0.text) },
                visible: focused || hasDraft, onRemove: { index in
                    guard !model.snapshot.attachmentSending else { return }
                    mentionDraft = mentionDraft.removeQuote(partIndex: Int32(index))
                }) {
                composerInput
            }.padding(.horizontal, 14).padding(.vertical, 8)
                .composerGlassSurface(radius: 24,
                    tint: colorScheme == .dark ? Color("BotGlassTint").opacity(0.84) : nil,
                    edge: colorScheme == .dark ? Color("BotGlassRim").opacity(0.7) : nil)
        }.padding(.horizontal, 14)
            .padding(.bottom, ConversationComposerChromeMetrics.bottomPadding(safeAreaInset: bottomSafeAreaInset))
    }

    // 深浅模式都使用深紫底，保证白色操作图标的对比度。
    private let composerActionColor = Color(red: 119 / 255, green: 96 / 255, blue: 180 / 255)

    private var composerActions: some View {
        HStack(spacing: 8) {
            if showsImageVoice, let voice, let voiceState {
                VoiceHoldInput(state: voiceState, voice: voice, onImageHold: { focused = false })
                    .frame(width: 42, height: 42)
                    .background {
                        Image(systemName: "waveform").appFont(.system(size: 17, weight: .bold))
                            .foregroundStyle(Color.primary).accessibilityHidden(true)
                    }
                    .background(Color.primary.opacity(0.07), in: Circle())
                    .allowsHitTesting(canSubmit && (!voiceState.active || voiceState.inputBlocked))
                    .opacity(canSubmit ? 1 : 0.45)
            }
            if let voice, let voiceState, voiceState.supported, !hasDraft {
                Button {
                    focused = voiceState.voiceMode
                    voice.setVoiceMode(!voiceState.voiceMode)
                } label: {
                    Image(systemName: voiceState.voiceMode ? "keyboard" : "waveform")
                        .appFont(.system(size: 17, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 42, height: 42)
                        .background(composerActionColor, in: Circle())
                }
                .buttonStyle(.plain)
                .disabled(!model.snapshot.connected || !model.snapshot.writable || model.snapshot.attachmentSending)
                .accessibilityLabel(voiceState.voiceMode ? String(localized: "切换到文字输入") : String(localized: "切换到语音输入"))
            } else if hasDraft || colorScheme == .dark {
                Button(action: submitDraft) {
                    ConversationComposerSendIcon(fill: composerActionColor)
                }
                .buttonStyle(.plain)
                .disabled(!hasDraft || !canSubmit || voiceState?.active == true)
                .accessibilityLabel("发送消息")
            }
        }.frame(height: 42)
    }

    private var composerInput: some View {
        ComposerAttachmentStack(shown: focused || hasDraft,
            hasContent: !pickedImages.isEmpty || !model.uploads.drafts.isEmpty || model.uploads.preparing || importingPhotos) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(pickedImages) { source in
                        if let image = UIImage(data: source.data) {
                            Image(uiImage: image).resizable().scaledToFill().frame(width: 48, height: 48)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                                .overlay(alignment: .topTrailing) {
                                    Button { pickedImages.removeAll { $0.id == source.id } } label: {
                                        Image(systemName: "xmark.circle.fill").symbolRenderingMode(.palette)
                                            .foregroundStyle(.white, .black.opacity(0.75))
                                    }.buttonStyle(.plain).disabled(model.snapshot.attachmentSending).accessibilityLabel("移除")
                                }
                        }
                    }
                    ForEach(model.uploads.drafts, id: \.id) { file in
                        PendingFileCard(file: file, status: conversationUploadStatus(file),
                            enabled: !model.snapshot.attachmentSending, onRetry: { model.uploads.retry(file.id) },
                            onRemove: { model.uploads.remove(file.id) })
                    }
                    if model.uploads.preparing || importingPhotos { ProgressView() }
                }
            }
        } content: {
            ComposerMorphLayout(expansion: focused ? 1 : 0, keepActionWhenCollapsed: hasDraft || voiceState?.supported == true || colorScheme == .dark,
                                centerEditor: voiceState?.voiceMode == true, actionWidth: showsImageVoice ? 92 : 42) {
                Menu {
                    Button { requestCameraCapture() } label: {
                        Label { Text("相机") } icon: { Image("ComposerCamera") }
                    }
                    .disabled(cameraSessionID == nil || requestingCamera || importingPhotos || imageRoom <= 0)
                    Button { showPhotos = true } label: { Label("图片", systemImage: "photo") }
                        .disabled(importingPhotos || imageRoom <= 0)
                    Button {
                        fileTarget = model.selectedSessionID
                        showFiles = true
                    } label: { Label("文件", systemImage: "doc") }
                        .disabled(!model.uploads.supported || model.uploads.preparing || pickedImages.count + model.uploads.drafts.count >= 20)
                } label: {
                    ConversationAttachmentButtonLabel()
                }
                    .buttonStyle(.plain)
                    .disabled(!model.snapshot.connected || !model.snapshot.attachmentsSupported ||
                        !model.snapshot.writable || model.snapshot.attachmentSending)
                    .accessibilityLabel("添加附件")
                    .photosPicker(isPresented: $showPhotos, selection: $photos,
                        maxSelectionCount: max(1, imageRoom), matching: .images)
                    .fileImporter(isPresented: $showFiles, allowedContentTypes: [.item], allowsMultipleSelection: true) {
                        if case .success(let urls) = $0, urls.count + pickedImages.count + model.uploads.drafts.count > 20 {
                            inputError = String(localized: "一次最多添加 20 个附件，请等待已有附件准备完成")
                        } else { model.importFiles($0, target: fileTarget) }
                    }
                Group {
                    if let voice, let voiceState, voiceState.voiceMode {
                        VoiceHoldInput(state: voiceState, voice: voice).frame(maxWidth: .infinity, minHeight: 38)
                    } else {
                        SlashCommandTextView(text: Binding(get: { mentionDraft.text }, set: { mentionDraft = mentionDraft.replacingText(value: $0) }),
                            presentation: nil, placeholder: composerPlaceholder, isFocused: $focused,
                            isCompact: !focused, onSelectionChange: { selection = $0 },
                            referenceRanges: mentionDraft.spans.map { NSRange(location: Int($0.start), length: Int($0.end - $0.start)) },
                            selectionRequest: selectionRequest)
                            .padding(.horizontal, 3).frame(minHeight: 38, alignment: .top)
                            .disabled(model.snapshot.attachmentSending).accessibilityIdentifier("bot.composer")
                    }
                }
                Spacer(minLength: 0)
                composerActions
            }.animation(.easeOut(duration: 0.22), value: focused)
        }
        .onChange(of: photos) { items in
            guard !items.isEmpty else { return }
            let target = model.selectedSessionID
            Task {
                importingPhotos = true
                defer { importingPhotos = false; photos = [] }
                do {
                    var preparedImages: [GatewayOutgoingImage] = []
                    for item in items {
                        guard let data = try await item.loadTransferable(type: Data.self) else { continue }
                        let prepared = try await Task.detached { try GatewayImagePreprocessor.prepare(data: data) }.value
                        preparedImages.append(GatewayOutgoingImage(mediaType: prepared.mediaType, data: prepared.data))
                    }
                    guard target == model.selectedSessionID, !Task.isCancelled else { return }
                    appendPreparedImages(preparedImages)
                } catch { inputError = error.localizedDescription }
            }
        }
    }

    private func requestCameraCapture() {
        guard let target = cameraSessionID, !requestingCamera, !importingPhotos, imageRoom > 0 else { return }
        requestingCamera = true
        Task { @MainActor in
            defer { requestingCamera = false }
            do {
                try await ComposerCameraPicker.authorize()
                guard cameraSessionID == target, !importingPhotos, imageRoom > 0 else { return }
                focused = false
                cameraCapture = ComposerCameraCapture(sessionID: target)
            } catch {
                if cameraSessionID == target { inputError = error.localizedDescription }
            }
        }
    }

    private func finishCameraCapture(_ result: Result<UIImage?, Error>, target: String?) {
        guard let target, cameraSessionID == target else { return }
        switch result {
        case .success(nil):
            break
        case .success(let image?):
            guard !importingPhotos, imageRoom > 0 else { return }
            importingPhotos = true
            Task { @MainActor in
                defer { importingPhotos = false }
                do {
                    let prepared = try await ComposerCameraPicker.prepare(image)
                    guard cameraSessionID == target, !Task.isCancelled else { return }
                    appendPreparedImages([prepared])
                } catch {
                    if cameraSessionID == target { inputError = error.localizedDescription }
                }
            }
        case .failure(let error):
            inputError = error.localizedDescription
        }
    }

    private func appendPreparedImages(_ images: [GatewayOutgoingImage]) {
        guard !images.isEmpty, images.count <= imageRoom else { return }
        let combined = pickedImages + images
        guard combined.reduce(0, { $0 + $1.data.count }) <= maxImageBytes else {
            inputError = String(localized: "图片总大小超出限制")
            return
        }
        pickedImages = combined
        focused = true
    }

    private func quoteMessage(_ text: String) {
        guard !model.snapshot.attachmentSending,
              !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        voice?.setVoiceMode(false)
        let count = (draft as NSString).length
        let start = min(selection.location, count)
        let end = start + min(selection.length, count - start)
        updateMention(mentionDraft.insertQuote(quote: text, selectionStart: Int32(start), selectionEnd: Int32(end)))
        focused = true
    }
    private func updateMention(_ edit: BotMentionEdit) {
        mentionDraft = edit.draft
        selection = NSRange(location: Int(edit.cursor), length: 0)
        selectionRequest = ComposerSelectionRequest(range: selection)
    }
}

private struct BotVoiceBinding: View {
    @ObservedObject var voice: VoiceInputAdapter
    let chatID: String
    let focused: Bool
    let draft: String
    @Binding var snapshot: SharedVoiceInputSnapshot?
    @Binding var toast: String?
    let submit: (String, String, String) -> Void
    let focusEditor: () -> Void
    let update: (String) -> Void

    var body: some View {
        Color.clear
            .onAppear { open() }
            .onChangeCompat(of: chatID) { _, _ in open() }
            .onChangeCompat(of: draft) { _, value in
                voice.draftChanged(value)
            }
            .onChangeCompat(of: focused) { _, value in voice.keyboardChanged(value) }
            .onReceive(voice.$state) { snapshot = $0 }
            .onReceive(voice.$toastMessage) { toast = $0 }
            .onDisappear { voice.output.stop(); voice.leave() }
            .alert("语音输入暂不可用", isPresented: Binding(
                get: { voice.state.alertMessage != nil },
                set: { if !$0 { voice.dismissAlert() } }
            )) {
                Button("知道了", role: .cancel) { voice.dismissAlert() }
            } message: { Text(voice.state.alertMessage?.localized ?? "") }
    }

    private func open() {
        voice.output.stop()
        voice.onDraftUpdate = update
        voice.onFocusEditor = focusEditor
        voice.onSubmitTranscript = submit
        voice.open(context: "bot-" + chatID, draft: draft)
        voice.keyboardChanged(focused)
    }
}

private struct BotFilePreviewPresentation: ViewModifier {
    let store: AppStore?
    let chatID: String

    func body(content: Content) -> some View {
        if let store { content.modifier(BotFilePreviewSheetHost(store: store, chatID: chatID)).modifier(SpeechOutputFeedback(output: store.voiceInput.output)) }
        else { content }
    }
}

private struct BotFilePreviewSheetHost: ViewModifier {
    @ObservedObject var store: AppStore
    let chatID: String

    func body(content: Content) -> some View {
        content.sheet(item: Binding<WorkspaceFilePreviewRequest?>(
            get: {
                guard let request = store.workspaceFilePreviewRequest, request.botChatID == chatID else { return nil }
                return request
            },
            set: { if $0 == nil { cancel() } }
        )) { request in
            WorkspaceFilePreviewLoadingSheet(store: store, request: request)
        }
        .onDisappear(perform: cancel)
    }

    private func cancel() {
        if store.workspaceFilePreviewRequest?.botChatID == chatID { store.cancelWorkspaceFileDownload() }
    }
}

private struct BotMessageRow: View {
    @Environment(\.locale) private var locale
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @AppStorage(AppFontScale.key) private var fontScale = 1.0
    @AppStorage(AppFontScale.followsSystemKey) private var fontFollowsSystem = false
    let message: BotChatMessage
    let flight: VoiceBubbleFlight?
    let author: BotChat?
    let room: Bool
    let showTime: Bool
    let main: Bool
    let bubbleRGB: Int32
    let chatID: String
    let model: BotModeModel
    let output: SpeechOutputAdapter?
    let knownFiles: [PresentedFile]
    let decoration: BotReplyDecoration?
    let onReply: (String) -> Void
    let onShowProfile: (String) -> Void
    let onOpenFile: (String) -> Void
    let onGenuiDetails: (GenuiDetail) -> Void

    @State private var confirmingRemoval = false
    private var avatarSize: CGFloat { room ? 28 : 34 }
    private let avatarSpacing: CGFloat = 8
    private var agentContentInset: CGFloat { avatarSize + avatarSpacing }
    private var footer: BotReplyFooter? { decoration?.footer }
    private var bubbleShape: UnevenRoundedRectangle {
        let radius: CGFloat = room ? 20 : 21
        return UnevenRoundedRectangle(
            topLeadingRadius: decoration?.joinsPrevious == true ? 6 : radius,
            bottomLeadingRadius: decoration?.joinsNext == true ? 6 : radius,
            bottomTrailingRadius: radius,
            topTrailingRadius: radius
        )
    }

    private var canQuoteText: Bool {
        (message.kind == "bot" || message.kind == "post") && !message.streaming &&
            !message.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var time: String? {
        message.timeMs.map { milliseconds in
            let label = formattedTime(milliseconds.int64Value)
            if showTime && Calendar.current.isDateInToday(Date(timeIntervalSince1970: Double(milliseconds.int64Value) / 1_000)) {
                return String(localized: "今天", locale: locale) + " " + label
            }
            return label
        }
    }

    private func formattedTime(_ milliseconds: Int64) -> String {
        ConversationTimeLabel.text(for: Date(timeIntervalSince1970: Double(milliseconds) / 1_000),
            locale: locale, includesWeekday: true)
    }

    private func timeLabel(_ time: String) -> some View {
        Text(time).appFont(.system(size: 11)).foregroundStyle(.secondary)
            .accessibilityIdentifier("bot.message-time." + message.id)
    }

    @ViewBuilder private func replyFooter(_ footer: BotReplyFooter) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            if room, let time = footer.timeMs { timeLabel(formattedTime(time.int64Value)) }
            if !footer.actionText.isEmpty {
                AssistantMessageActions(text: footer.actionText, onReply: onReply, output: output, speechID: message.id, speech: [footer.actionText])
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("bot.reply-footer." + message.id)
    }

    var body: some View {
        VStack(spacing: 0) {
            if showTime, let time {
                Text(time).appFont(.system(size: 12)).foregroundStyle(Color("BotInk").opacity(0.55))
                    .frame(maxWidth: .infinity).padding(.vertical, 20)
                    .accessibilityIdentifier("bot.message-time." + message.id)
            }
            content
        }
    }

    @ViewBuilder private var content: some View {
        if message.files.isEmpty {
            messageBody
        } else {
            VStack(alignment: .leading, spacing: 8) {
                if message.kind != "file", !message.text.isEmpty || !message.images.isEmpty { messageBody }
                ForEach(message.files, id: \.path) { file in
                    FileReferenceCard(path: file.path, description: file.description_) { onOpenFile(file.path) }
                        .padding(.leading, agentContentInset)
                }
                if let footer, footer.bubbleSegmentIndex == nil {
                    replyFooter(footer).padding(.leading, agentContentInset)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    @ViewBuilder private var messageBody: some View {
        let user = message.kind == "user"
        if let activity = message.activity {
            HStack(spacing: 6) {
                Text(activity == "bot-created" ? String(localized: "已创建") : String(localized: "已发消息给"))
                if let author { BotAvatar(chat: author, size: 18) }
                Text(author?.name ?? message.name)
            }
            .appFont(.footnote).foregroundStyle(.secondary)
            .frame(maxWidth: .infinity).accessibilityElement(children: .combine)
        } else if !message.questionAnswers.isEmpty {
            BotAnsweredQuestions(answers: message.questionAnswers)
        } else if message.kind == "error" {
            ConversationSystemNotice(title: String(localized: "assistant.generationFailed", defaultValue: "生成失败"),
                text: message.text, isError: true)
        } else if message.confirmation == nil, !message.errorCallouts.isEmpty {
            ConversationSystemNotice(title: message.text, text: "", isError: true, errorCallouts: message.errorCallouts)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("bot.error-callouts")
        } else if message.kind == "event" || message.kind == "divider" {
            Text(message.text.isEmpty ? (message.kind == "divider" ? time : nil) ?? String(localized: "协作动态") : message.text)
                .appFont(.system(size: 12)).foregroundStyle(.secondary).frame(maxWidth: .infinity)
        } else {
            let wide = horizontalSizeClass == .regular
            HStack(alignment: .top, spacing: avatarSpacing) {
                if user { Spacer(minLength: 40) }
                else {
                    Button {
                        if let author { onShowProfile(author.id) }
                    } label: {
                        BotAvatar(chat: author, size: avatarSize, main: main)
                            .accessibilityHidden(false)
                    }.buttonStyle(.plain).disabled(author == nil)
                        .accessibilityLabel(author?.name ?? String(localized: "个人助理"))
                }
                let images = message.images
                let imageContext = (!user || !images.isEmpty) ? model.imageContext(chatID: chatID, message: message) : nil
                VStack(alignment: user ? .trailing : .leading, spacing: 4) {
                    if room && !user && !message.name.isEmpty { Text(message.name).appFont(.system(size: 12)).foregroundStyle(.secondary) }
                    let parts = message.quoteParts
                    if !parts.isEmpty && !message.hasSentImageCaption {
                        SentReplyBubble(textParts: parts.map { GatewayTextPart(type: $0.type, text: $0.text) },
                            knownFiles: knownFiles, onOpenFile: onOpenFile,
                            fill: colorScheme == .dark ? Color("BotUserBubble") : nil,
                            edge: colorScheme == .dark ? .clear : nil,
                            quoteFill: colorScheme == .dark ? Color("BotGlassTint") : nil)
                    }
                    if let confirmation = message.confirmation {
                        BotConfirmationBubble(card: confirmation, bubbleRGB: bubbleRGB, shape: bubbleShape) { confirmed in
                            model.answerConfirmation(confirmation, sessionID: message.sessionId, confirmed: confirmed)
                        }
                    } else if !message.genuiSegments.isEmpty {
                        genuiContent(imageContext: imageContext)
                    } else if parts.isEmpty || !images.isEmpty {
                        chatBubble(user: user, text: message.text, images: images, imageContext: imageContext)
                    }
                    if room, user, let time { timeLabel(time) }
                    if message.delivery == "unknown" {
                        HStack(spacing: 8) {
                            Text("发送状态待确认").appFont(.system(size: 12)).foregroundStyle(.secondary)
                            Button("移除") { confirmingRemoval = true }
                                .appFont(.system(size: 13)).buttonStyle(.borderless)
                                .frame(minWidth: 44, minHeight: 44)
                                .accessibilityIdentifier("bot.dismiss-unconfirmed." + message.id)
                        }
                        .alert("移除本地记录？", isPresented: $confirmingRemoval) {
                            Button("取消", role: .cancel) {}
                            Button("移除", role: .destructive) {
                                model.dismissUnconfirmedMessage(chatID: chatID, messageID: message.id)
                            }
                        } message: {
                            Text("只移除本机上的待确认记录，不会撤回消息或删除主机上的聊天记录。")
                        }
                    } else if let delivery = message.delivery {
                        Text(delivery == "sending" ? String(localized: "发送中") : String(localized: "已发送"))
                            .appFont(.system(size: 11)).foregroundStyle(.secondary)
                    }
                    if let footer, footer.bubbleSegmentIndex == nil, message.files.isEmpty { replyFooter(footer) }
                }
                .modifier(VoiceBubbleDestination(flight: flight))
                .frame(maxWidth: wide ? 720 : (user ? 292 : 352), alignment: user ? .trailing : .leading)
                if !user { Spacer(minLength: wide ? 40 : 4) }
            }.frame(maxWidth: .infinity, alignment: user ? .trailing : .leading)
        }
    }

    private func genuiContent(imageContext: WorkspaceMarkdownImageContext?) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(message.genuiSegments.enumerated()), id: \.offset) { index, part in
                if let prose = part as? MarkdownSegment, !prose.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    chatBubble(user: false, text: prose.text, images: [], imageContext: imageContext)
                } else if let segment = part as? DeepSeekHarnessShared.GenuiSegment {
                    GenuiSegmentView(segment: GenuiSegment(shared: segment), sourceText: message.text,
                        markdown: { text in AnyView(chatBubble(user: false, text: text, images: [], imageContext: imageContext)) },
                        isDark: colorScheme == .dark,
                        fontScale: GenuiFontScale.effective(appScale: fontScale, followsSystem: fontFollowsSystem,
                            dynamicTypeSize: dynamicTypeSize)
                    ) { blockID, version, action in
                        if let detail = model.handleGenuiAction(chatID: chatID, messageID: message.id, blockID: blockID,
                            contentVersion: version, actionJSON: action) {
                            onGenuiDetails(detail)
                        }
                    }
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("bot.genui")
                }
                if let footer, footer.bubbleSegmentIndex?.intValue == index {
                    replyFooter(footer)
                }
            }
            if !message.images.isEmpty {
                chatBubble(user: false, text: nil, images: message.images, imageContext: imageContext)
            }
        }
    }

    @ViewBuilder private func chatBubble(user: Bool, text: String?, images: [BotChatImage],
                                         imageContext: WorkspaceMarkdownImageContext?) -> some View {
        let isDark = colorScheme == .dark
        let bubble = bubbleShape
        let combined = message.hasSentImageCaption
        if let text, images.isEmpty || !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            let layout = combined ? AnyLayout(SentMessageContentLayout(fitCaptionToImage: true))
                                  : AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            layout {
                if combined && !message.quoteParts.isEmpty {
                    SentReplyContent(textParts: message.quoteParts.map { GatewayTextPart(type: $0.type, text: $0.text) },
                        knownFiles: knownFiles, onOpenFile: onOpenFile,
                        quoteFill: isDark ? Color("BotGlassTint") : nil)
                } else if user {
                    Text(text).appFont(.system(size: room ? 17 : 16)).lineSpacing(4).textSelection(.enabled)
                } else {
                    MarkdownContent(text.isEmpty ? String(localized: "交互卡片") : text,
                        knownFiles: knownFiles, onOpenFile: onOpenFile, textColor: Color("BotInk"))
                        .environment(\.workspaceMarkdownImageContext, imageContext)
                        .environment(\.messageQuoteAction, canQuoteText ? onReply : nil)
                }
                if combined { attachmentImages(images, context: imageContext) }
            }
            .padding(.horizontal, room ? 14 : 18).padding(.vertical, room ? 12 : 16)
            .background {
                if !room && !isDark {
                    bubble.fill(user ? Color(red: 0.894, green: 0.918, blue: 0.996) : .white.opacity(0.91))
                        .overlay(bubble.strokeBorder(.white.opacity(0.85), lineWidth: 1))
                        .shadow(color: Color("BotPurple").opacity(0.07), radius: 7, y: 4)
                } else {
                    bubble.fill(user ? (isDark ? Color("BotUserBubble") : DSHColor.userBubbleFill(isDark: false)) : agentFill)
                    if user && !isDark { bubble.strokeBorder(DSHColor.userBubbleEdge(isDark: false), lineWidth: 0.7) }
                }
            }
            .foregroundStyle(user && room ? Color.primary : Color("BotInk"))
            .background { if let flight { VoiceBubbleAnchor(flight: flight, destination: true) } }
        }
        if !combined { attachmentImages(images, context: imageContext) }
    }

    @ViewBuilder private func attachmentImages(_ images: [BotChatImage], context imageContext: WorkspaceMarkdownImageContext?) -> some View {
        if let imageContext, message.stacksImages {
            BotSentImageStack(attachments: images.map {
                GatewayImageAttachment(attachmentId: $0.galleryKey, mediaType: $0.mediaType, bytes: 0,
                    width: Int($0.width), height: Int($0.height), name: $0.name)
            }, context: imageContext)
            .id(images.map(\.galleryKey))
        } else if let imageContext {
            ForEach(images, id: \.attachmentId) { ref in
                MarkdownAttachmentImage(url: URL(fileURLWithPath: "/__bot_image__/" + ref.attachmentId), context: imageContext, previewLimit: 240)
                    .accessibilityIdentifier("bot.image." + ref.attachmentId)
            }
        }
    }

    private var agentFill: Color {
        botPaletteColor(bubbleRGB)
    }
}

private struct BotSentImageStack: View {
    let attachments: [GatewayImageAttachment]
    let context: WorkspaceMarkdownImageContext
    @State private var thumbnails: [String: UIImage] = [:]
    @State private var showingGallery = false

    var body: some View {
        SentImageStack(attachments: attachments, thumbnails: thumbnails) { showingGallery = true }
            .background {
                ForEach(attachments.prefix(3)) { image in
                    Color.clear.task(id: image.id) {
                        let url = URL(fileURLWithPath: "/__bot_image__/" + image.id)
                        if let entry = try? await MarkdownImageRenderCache.shared.load(url: url, context: context),
                           !Task.isCancelled { thumbnails[image.id] = entry.image }
                    }
                }
            }
            .fullScreenCover(isPresented: $showingGallery) {
                BotSentImageGallery(attachments: attachments, context: context)
            }
    }
}

private struct BotSentImageGallery: View {
    let attachments: [GatewayImageAttachment]
    let context: WorkspaceMarkdownImageContext
    @State private var selected = ""
    @State private var originals: [String: MarkdownImageAsset] = [:]
    @State private var failed: Set<String> = []
    @State private var retry = 0

    var body: some View {
        AttachmentGallery(attachments: attachments, initialID: attachments[0].id,
            imageData: { originals[$0]?.data },
            imageError: { failed.contains($0) ? String(localized: "图片加载失败") : nil },
            onRetry: { failed.remove($0.id); retry += 1 },
            exportDocument: originals[selected], onVisibleImageChanged: { selected = $0 }, showsImageCount: true)
            .task(id: "\(retry):\(selected)") {
                guard let index = attachments.firstIndex(where: { $0.id == selected }) else { return }
                // 优先取当前原图，只保留相邻页，避免一次下载整组大图。
                let ids = [index, index + 1, index - 1].filter { attachments.indices.contains($0) }.map { attachments[$0].id }
                originals = originals.filter { ids.contains($0.key) }
                for id in ids where originals[id] == nil && !failed.contains(id) {
                    guard !Task.isCancelled else { return }
                    let path = "/__bot_image__/" + id
                    do {
                        let data = try await (context.loadOriginal ?? context.load)(path)
                        try Task.checkCancellation()
                        originals[id] = try MarkdownImageAsset(data: data, url: URL(fileURLWithPath: path))
                    } catch { if !Task.isCancelled { failed.insert(id) } }
                }
            }
    }
}

func botPaletteColor(_ rgb: Int32) -> Color {
    Color(.sRGB, red: Double((rgb >> 16) & 255) / 255,
          green: Double((rgb >> 8) & 255) / 255, blue: Double(rgb & 255) / 255)
}

private struct BotConfirmationBubble: View {
    @Environment(\.colorScheme) private var colorScheme
    let card: BotConfirmation
    let bubbleRGB: Int32
    let shape: UnevenRoundedRectangle
    let onAnswer: (Bool) -> Void

    private var confirm: String { card.confirmLabel ?? String(localized: "同意") }
    private var reject: String { card.cancelLabel ?? String(localized: "拒绝") }

    var body: some View {
        let colors = BotApprovalColors(bubbleRgb: bubbleRGB, dark: colorScheme == .dark)
        VStack(alignment: .leading, spacing: 8) {
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    title.fixedSize(horizontal: true, vertical: false)
                    Spacer(minLength: 0)
                    status.fixedSize()
                }
                VStack(alignment: .leading, spacing: 4) { title; status }
            }
            if !card.detail.isEmpty {
                Text(card.detail).appFont(.callout).foregroundStyle(Color("BotSecondary"))
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)
            }
            if card.status != "closed" && card.status != "unavailable" {
                Rectangle().fill(Color("BotLine")).frame(height: 1).accessibilityHidden(true)
                if card.status == "accepted" || card.status == "rejected" {
                    Text(card.status == "accepted" ? confirm : reject)
                        .appFont(.caption).foregroundStyle(Color("BotSecondary"))
                        .frame(maxWidth: .infinity, alignment: .trailing)
                } else {
                    if card.status == "failed" {
                        Text(String(localized: "未能确认审批结果，请重试。"))
                            .appFont(.caption).foregroundStyle(.red)
                    }
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 8) {
                            approvalButton(confirmed: false, fixed: true, colors: colors)
                            approvalButton(confirmed: true, fixed: true, colors: colors)
                        }
                        VStack(alignment: .trailing, spacing: 8) {
                            approvalButton(confirmed: false, fixed: false, colors: colors)
                            approvalButton(confirmed: true, fixed: false, colors: colors)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
                    .disabled(card.status == "sending")
                }
            }
        }
        .padding(16)
        .frame(maxWidth: 310, alignment: .leading)
        .background(botPaletteColor(bubbleRGB), in: shape)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("bot.approval-card")
    }

    private var title: some View {
        Text(card.title.isEmpty ? String(localized: "审批请求") : card.title)
            .appFont(.headline)
            .foregroundStyle(Color("BotInk"))
            .accessibilityAddTraits(.isHeader)
    }

    private var status: some View {
        let label = switch card.status {
        case "accepted": String(localized: "已同意")
        case "rejected": String(localized: "已拒绝")
        case "closed": String(localized: "审批已关闭")
        case "unavailable": String(localized: "审批状态待同步")
        case "sending": String(localized: "提交中…")
        default: String(localized: "待审批")
        }
        return Text(label).appFont(.caption)
            .foregroundStyle(card.status == "accepted" ? Color.green : Color("BotSecondary"))
            .accessibilityIdentifier("bot.approval-status")
    }

    private func approvalButton(confirmed: Bool, fixed: Bool, colors: BotApprovalColors) -> some View {
        Button { onAnswer(confirmed) } label: {
            actionLabel(confirmed ? confirm : reject, fixed: fixed)
                .foregroundStyle(botPaletteColor(confirmed ? colors.confirmTextRgb : colors.rejectTextRgb))
        }
        .buttonStyle(.borderedProminent)
        .buttonBorderShape(.capsule)
        .tint(botPaletteColor(confirmed ? colors.confirmFillRgb : colors.rejectFillRgb))
        .overlay {
            if confirmed, card.status != "sending", let outline = colors.confirmOutlineRgb {
                Capsule().strokeBorder(botPaletteColor(outline.int32Value), lineWidth: 1)
                    .allowsHitTesting(false)
            }
        }
        .accessibilityIdentifier(confirmed ? "bot.approval-confirm" : "bot.approval-reject")
    }

    private func actionLabel(_ title: String, fixed: Bool) -> some View {
        Text(title).appFont(.callout)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: fixed, vertical: true)
            .frame(minWidth: 48, minHeight: 36)
    }
}

private struct BotAnsweredQuestions: View {
    let answers: [BotQuestionAnswer]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(answers.indices, id: \.self) { index in
                let answer = answers[index]
                VStack(alignment: .leading, spacing: 10) {
                    Text(answer.question).appFont(.system(size: 15, weight: .semibold)).foregroundStyle(.secondary)
                    ForEach(answer.choices.indices, id: \.self) { choiceIndex in
                        let choice = answer.choices[choiceIndex]
                        HStack(spacing: 10) {
                            if let letter = choice.letter {
                                Text(letter).appFont(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(Color("BotBlue"))
                                    .padding(.horizontal, 8).padding(.vertical, 5)
                                    .background(Color("BotBlue").opacity(0.12), in: RoundedRectangle(cornerRadius: 7))
                            }
                            Text(choice.label).appFont(.system(size: 16)).foregroundStyle(Color("BotInk"))
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .botContentCard(vertical: 12)
                .overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(Color("BotLavenderSoft")) }
            }
        }
        .frame(maxWidth: 360, alignment: .leading)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct BotMentionMenu: View {
    @ObservedObject var model: BotModeModel
    let candidates: [BotMentionCandidate]
    let loading: Bool
    let unavailable: Bool
    let pick: (BotMentionCandidate, String) -> Void
    let drill: (String) -> Void

    private var groups: [(String, [BotMentionCandidate])] {
        [
            (String(localized: "成员"), candidates.filter { $0.kind == "member" || $0.kind == "everyone" }),
            (String(localized: "文件与文件夹"), candidates.filter { $0.kind == "file" || $0.kind == "directory" }),
            (String(localized: "对话"), candidates.filter { $0.kind == "session" })
        ].filter { !$0.1.isEmpty }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 4) {
                ForEach(Array(groups.enumerated()), id: \.offset) { _, group in
                    Text(group.0).appFont(.caption).foregroundStyle(.secondary).padding(.horizontal, 12)
                    ForEach(group.1, id: \.self) { candidate in
                        let label = candidate.kind == "everyone" ? String(localized: "所有人") : candidate.label
                        HStack(spacing: 0) {
                            Button { pick(candidate, label) } label: {
                                HStack(spacing: 10) {
                                    candidateIcon(candidate)
                                    Text(label).appFont(.subheadline).lineLimit(1)
                                    Spacer(minLength: 4)
                                    if !candidate.detail.isEmpty {
                                        Text(candidate.detail).appFont(.caption).foregroundStyle(.secondary).lineLimit(1)
                                    }
                                }
                                .padding(.horizontal, 12).frame(minHeight: 42)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("bot.mention." + candidate.kind + "." + candidate.id)
                            if let path = candidate.path, candidate.kind == "directory" {
                                Button { drill(path) } label: {
                                    Image(systemName: "chevron.right").frame(width: 44, height: 42)
                                }.buttonStyle(.plain).accessibilityLabel("展开文件夹")
                            }
                        }
                    }
                }
                if loading { ProgressView().frame(maxWidth: .infinity).padding(8) }
                else if candidates.isEmpty {
                    Text(unavailable ? String(localized: "暂时无法读取引用") : String(localized: "没有匹配的引用"))
                        .appFont(.subheadline).foregroundStyle(.secondary).padding(12)
                }
            }
            .padding(.vertical, 8)
        }
        .frame(height: min(220, CGFloat(16 + groups.count * 23 + candidates.count * 46 + (loading || candidates.isEmpty ? 48 : 0))))
        .composerGlassSurface(radius: 20)
        .accessibilityIdentifier("bot.mentions")
    }

    @ViewBuilder private func candidateIcon(_ candidate: BotMentionCandidate) -> some View {
        if candidate.kind == "member" {
            let chat = model.snapshot.chats.first { $0.id == candidate.id }
            BotAvatar(chat: chat, size: 22, main: candidate.id == model.snapshot.mainBotId)
        } else {
            let symbol = switch candidate.kind {
            case "everyone": "person.2"
            case "directory": "folder"
            case "session": "bubble.left"
            default: "doc"
            }
            Image(systemName: symbol).frame(width: 22)
        }
    }
}

// 使用 UIKit 的原生菜单，并固定按钮本身的测量尺寸。
@available(iOS 26.0, *)
private struct BotChatMoreButton: UIViewRepresentable {
    let refresh: () -> Void
    let schedules: () -> Void

    func makeUIView(context: Context) -> UIButton {
        let button = UIButton(type: .system)
        var configuration = UIButton.Configuration.glass()
        configuration.image = UIImage(systemName: "ellipsis", withConfiguration: UIImage.SymbolConfiguration(pointSize: 19, weight: .semibold))
        configuration.cornerStyle = .capsule
        configuration.contentInsets = .zero
        configuration.baseForegroundColor = .label
        button.configuration = configuration
        button.showsMenuAsPrimaryAction = true
        button.accessibilityLabel = String(localized: "更多操作")
        button.accessibilityIdentifier = "bot.chat-more"
        return button
    }

    func updateUIView(_ button: UIButton, context: Context) {
        button.menu = UIMenu(children: [
            UIAction(title: String(localized: "重新同步"), image: UIImage(systemName: "arrow.clockwise")) { _ in refresh() },
            UIAction(title: String(localized: "定时任务"), image: UIImage(systemName: "clock")) { _ in schedules() }
        ])
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UIButton, context: Context) -> CGSize? {
        CGSize(width: 44, height: 44)
    }
}

private struct BotQuestionSelection: Identifiable {
    let value: BotInteraction
    var id: String { value.id }
}

private struct BotQuestionSheet: View {
    let question: BotInteraction
    let submit: ([String], String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var selected = Set<String>()
    @State private var custom = ""
    var body: some View {
        NavigationStack {
            Form {
                Section { Text(question.title); if !question.detail.isEmpty { Text(question.detail).foregroundStyle(.secondary) } }
                Section {
                    ForEach(question.options, id: \.self) { option in
                        Button {
                            if selected.contains(option) { selected.remove(option) }
                            else if question.multiSelect { selected.insert(option) }
                            else { selected = [option]; custom = "" }
                        } label: {
                            HStack { Text(option).foregroundStyle(.primary); Spacer(); if selected.contains(option) { Image(systemName: "checkmark") } }
                        }
                    }
                    TextField("补充回答", text: $custom, axis: .vertical).lineLimit(2...6)
                }
            }
            .navigationTitle("回答助理").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("提交") { submit(Array(selected), custom) }.disabled(selected.isEmpty && custom.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
}

#if DEBUG
/// 设计验收使用独立偏好、独立凭据和内存快照，不连接或写入用户主机。
struct BotDesignPreviewHarness: View {
    @StateObject private var hosts: MultiGatewayStore
    private let defaults: UserDefaults
    @State private var ready = false
    init() {
        let domain = "bot-design-preview-\(UUID().uuidString)"
        let isolated = UserDefaults(suiteName: domain)!
        isolated.set(ProcessInfo.processInfo.environment["DSH_BOT_NOTIFICATION_TEST"] != "1", forKey: "app.bot-mode")
        defaults = isolated
        _hosts = StateObject(wrappedValue: MultiGatewayStore(defaults: isolated, credentials: BotTestCredentials()))
    }
    var body: some View {
        Group {
            if ready { RootNavigationHost(store: hosts.activeStore, hosts: hosts) }
            else { ProgressView() }
        }.environmentObject(hosts).environmentObject(hosts.activeStore).defaultAppStorage(defaults)
            .preferredColorScheme(ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_APPEARANCE"] == "dark" ? .dark : .light)
            .task {
                await hosts.waitUntilReady()
                hosts.activeStore.botMode.loadDesignFixture()
                if ["image-voice", "voice-send"].contains(ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] ?? "") {
                    hosts.activeStore.gateway.installConnectedTransportForTesting()
                    hosts.activeStore.voiceInput.hello(["speech-input-v1"])
                }
                if ProcessInfo.processInfo.environment["DSH_BOT_DESIGN_STATE"] == "bubble-widths" {
                    // 在无网络的气泡样例中验证朗读和暂停状态，不发送真实语音请求。
                    hosts.activeStore.gateway.installConnectedTransportForTesting()
                    hosts.activeStore.voiceInput.output.connection(true)
                }
                if ProcessInfo.processInfo.environment["DSH_BOT_NOTIFICATION_TEST"] == "1" {
                    simulateNotification("chief")
                }
                ready = true
            }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in
            if ProcessInfo.processInfo.environment["DSH_BOT_NOTIFICATION_TEST"] == "1" {
                simulateNotification("room")
            }
        }
    }

    private func simulateNotification(_ chat: String) {
        AgentUserNotificationManager.shared.requestSessionRoute(
            AgentNotificationSessionRoute(gatewayID: hosts.activeStore.gatewayLocalID, sessionID: chat, isBot: true))
    }
}

/// 仅连接隔离验证主机；不读取或替换用户已有主机配置。
struct BotModeUITestHarness: View {
    @StateObject private var model: BotModeModel
    @State private var failure: String?
    init() {
        let client = GatewayClient(credentials: BotTestCredentials(), prepareTunnel: { _ in true }, tunnelForwarder: { _ in nil })
        client.credentialID = "bot-ui-test-\(UUID().uuidString)"
        _model = StateObject(wrappedValue: BotModeModel(gateway: client))
    }
    var body: some View {
        NavigationStack { BotModeView(model: model, onStandardMode: {}) }
            .overlay(alignment: .bottom) {
                if let status = failure ?? (model.snapshot.connected ? nil : model.testConnectionState) {
                    Text(status).font(.caption).accessibilityIdentifier("bot.test-connection").allowsHitTesting(false)
                }
            }
            .preferredColorScheme(ProcessInfo.processInfo.environment["DSH_BOT_UI_APPEARANCE"] == "dark" ? .dark : nil)
            .task {
                guard ProcessInfo.processInfo.environment["DSH_BOT_UI_TEST_URL"] == "http://127.0.0.1:3098",
                      let url = URL(string: "http://127.0.0.1:3098/mgw/pair") else { return }
                do {
                    // 需要网页登录的隔离主机由测试端预先生成一次性配对响应，不把网页登录凭据交给应用。
                    let cached = URL.cachesDirectory.appendingPathComponent("bot-qa-pair.json")
                    if let data = try? Data(contentsOf: cached) {
                        try FileManager.default.removeItem(at: cached)
                        let response = try JSONDecoder().decode(BotTestPairing.self, from: data)
                        try model.pairForUITest(response.qrPayload)
                        return
                    }
                    var request = URLRequest(url: url)
                    request.httpMethod = "POST"
                    request.setValue("application/json", forHTTPHeaderField: "Content-Type")
                    request.httpBody = Data("{}".utf8)
                    let (data, _) = try await URLSession.shared.data(for: request)
                    let response = try JSONDecoder().decode(BotTestPairing.self, from: data)
                    try model.pairForUITest(response.qrPayload)
                } catch { failure = error.localizedDescription }
            }
    }
    private struct BotTestPairing: Decodable { let qrPayload: String }
}

private actor BotTestCredentials: GatewayCredentialStoring {
    private var tokens: [URL: String] = [:]
    private let deviceID = UUID().uuidString
    func loadToken(for endpoint: URL) -> String? { tokens[endpoint] }
    func saveToken(_ token: String, for endpoint: URL) { tokens[endpoint] = token }
    func deleteToken(for endpoint: URL) { tokens.removeValue(forKey: endpoint) }
    func loadOrCreateDeviceID() -> String { deviceID }
}
#endif

private struct BotLiveWorkRow: View {
    let work: BotLiveWork
    let author: BotChat?
    let roster: [BotChat]
    let main: Bool
    @State private var observedAt = Date()

    private var title: String {
        switch work.kind {
        case "web-search": return String(localized: "上网搜索…")
        case "web-read": return String(localized: "正在浏览网页…")
        case "image": return String(localized: "正在生成图片…")
        case "switching-folder": return String(localized: "正在切换工作文件夹…")
        case "thinking": return String(localized: "正在思考…")
        default: return String(localized: "正在处理…")
        }
    }

    var body: some View {
        HStack(spacing: 8) {
            BotAvatar(chat: author, roster: roster, size: 28, main: main)
                .accessibilityHidden(true)
            Text(title).lineLimit(1)
            TimelineView(.periodic(from: .now, by: 1)) { tick in
                let hostStart = work.startedAtMs.map { Date(timeIntervalSince1970: Double($0.int64Value) / 1_000) }
                let startedAt = min(hostStart ?? observedAt, observedAt)
                let elapsed = Int64(max(0, tick.date.timeIntervalSince(startedAt)))
                Text(String(format: String(localized: "· %lld 秒"), elapsed))
                    .monospacedDigit().lineLimit(1)
                    .layoutPriority(1)
                    .accessibilityIdentifier("bot.live-work-elapsed")
            }
        }
        .appFont(.system(size: 14))
        .foregroundStyle(Color("BotSecondary"))
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private func botErrorText(_ code: String) -> String {
    switch code {
    case "bot-unavailable", "bot/not-found": return String(localized: "主机上的 DS-Bot 尚未启用，或版本暂不支持")
    case "bot-version-unsupported": return String(localized: "请更新主机上的 DS-Bot")
    case "not-connected": return String(localized: "主机连接已断开，重连后将同步聊天")
    case "bot/main-protected": return String(localized: "主 Bot 不能删除。")
    case "bot-delete-failed": return String(localized: "暂时无法删除此 Bot，请稍后重试。")
    case "bot-delete-unconfirmed": return String(localized: "尚未确认删除结果，请重新同步后核对。")
    case "bot-timeout": return String(localized: "同步超时，请稍后重试；发送中的消息请先核对")
    default: return String(localized: "聊天同步暂时中断，可以重新同步")
    }
}

struct BotRoleSheet: View {
    @ObservedObject var model: BotModeModel
    let id: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var settings = false
    @State private var detent = PresentationDetent.large
    private var compactNight: Bool { colorScheme == .dark && horizontalSizeClass == .compact }
    private var cardDetent: PresentationDetent { .height(650) }
    private var chat: BotChat? { model.snapshot.chats.first { $0.id == id } }

    var body: some View {
        NavigationStack {
            if let chat {
                List {
                    Section {
                        VStack(spacing: 6) {
                            BotAvatar(chat: chat, size: 80, main: id == model.snapshot.mainBotId)
                            Text(chat.name).appFont(.largeTitle.bold())
                            if !chat.role.isEmpty { Text(chat.role).appFont(.subheadline).foregroundStyle(.secondary) }
                            if let description = chat.profile?.instructions, !description.isEmpty {
                                Text(description).appFont(.footnote).foregroundStyle(.secondary)
                                    .multilineTextAlignment(.center)
                            }
                        }
                        .frame(maxWidth: .infinity).padding(.vertical, 8)
                        .listRowBackground(Color.clear)
                    }
                    Section {
                        Group {
                            LabeledContent(String(localized: "模型"), value: modelName(chat.profile?.model ?? chat.profile?.appliedModel ?? model.snapshot.defaultModel))
                            LabeledContent(String(localized: "权限"), value: permissionName(chat.profile?.permission))
                            LabeledContent(String(localized: "工作文件夹"), value: chat.profile?.workDir ?? String(localized: "总工作区"))
                        }.listRowBackground(Color("BotCard"))
                    }
                    Section {
                        if model.snapshot.memoryAvailable {
                            NavigationLink {
                                BotRoleMemoryView(model: model, id: id)
                            } label: {
                                LabeledContent(String(localized: "记忆"), value: model.snapshot.roleDetails.map { String($0.memories.count) } ?? "—")
                            }.listRowBackground(Color("BotCard"))
                        }
                        NavigationLink {
                            BotRoleScheduleView(model: model, id: id)
                        } label: {
                            LabeledContent(String(localized: "定时任务"), value: String(model.snapshot.schedules.filter { $0.botId == id }.count))
                        }.accessibilityIdentifier("bot.role-schedules").listRowBackground(Color("BotCard"))
                        if let details = model.snapshot.roleDetails,
                           let input = details.inputTokens?.int64Value, let output = details.outputTokens?.int64Value {
                            LabeledContent(String(localized: "近 30 天用量"), value: (input + output).formatted())
                                .listRowBackground(Color("BotCard"))
                        }
                    }
                }.listStyle(.insetGrouped).scrollContentBackground(.hidden).background(Color("BotGroupedSurface"))
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        if colorScheme == .dark {
                            if #available(iOS 26.0, *) {
                                ToolbarItem(placement: .topBarTrailing) { nightRoleActions }.sharedBackgroundVisibility(.hidden)
                            } else {
                                ToolbarItem(placement: .topBarTrailing) { nightRoleActions }
                            }
                        } else {
                            ToolbarItem(placement: .topBarTrailing) { roleSettingsButton }
                            ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } }
                        }
                    }
                    .navigationDestination(isPresented: $settings) {
                        BotRoleSettings(model: model, chat: chat, onClose: { dismiss() })
                    }

            }
        }
        .task(id: id) { model.openRole(id) }
        .onChangeCompat(of: chat != nil) { _, exists in if !exists { dismiss() } }
        .onChangeCompat(of: compactNight) { _, compact in detent = compact && !settings ? cardDetent : .large }
        .onChangeCompat(of: settings) { _, showingSettings in if !showingSettings && compactNight { detent = cardDetent } }
        .onAppear { if compactNight { detent = cardDetent } }
        .presentationDetents(compactNight ? [cardDetent, .large] : [.large], selection: $detent)
        .presentationDragIndicator(.visible)
        .modifier(BotSheetPresentation())
        .tint(Color("BotInk"))
    }

    private var roleSettingsButton: some View {
        Button { detent = .large; settings = true } label: { Image(systemName: "gearshape") }
            .accessibilityLabel("角色设置")
    }

    private var nightRoleActions: some View {
        HStack(spacing: 8) {
            Button { detent = .large; settings = true } label: {
                Image(systemName: "gearshape").frame(width: 38, height: 38)
            }.glassCircleButton().accessibilityLabel("角色设置")
            Button { dismiss() } label: {
                Image(systemName: "xmark").frame(width: 38, height: 38)
            }.glassCircleButton().accessibilityLabel("关闭")
        }
    }

    private func modelName(_ id: String?) -> String {
        model.snapshot.models.first { $0.id == id }?.title ?? id ?? "—"
    }

    private func permissionName(_ id: String?) -> String {
        model.snapshot.permissions.first { $0.id == id }?.title ?? id ?? "—"
    }
}

private struct BotRoleSettings: View {
    @ObservedObject var model: BotModeModel
    let chat: BotChat
    let onClose: () -> Void
    @Environment(\.colorScheme) private var colorScheme
    @State private var name: String
    @State private var tag: String
    @State private var instructions: String
    @State private var modelID: String
    @State private var effort: String
    @State private var workDir: String
    @State private var permission: String
    @State private var privateRole: Bool
    @State private var confirmFullAccess = false
    @State private var confirmCopy = false
    @State private var confirmDelete = false
    @State private var replacement: BotRoleSelection?

    init(model: BotModeModel, chat: BotChat, onClose: @escaping () -> Void) {
        self.model = model
        self.chat = chat
        self.onClose = onClose
        _name = State(initialValue: chat.name)
        _tag = State(initialValue: chat.role)
        _instructions = State(initialValue: chat.profile?.instructions ?? "")
        _modelID = State(initialValue: chat.profile?.model ?? "")
        _effort = State(initialValue: chat.profile?.effort ?? "")
        _workDir = State(initialValue: chat.profile?.workDir ?? "")
        _permission = State(initialValue: chat.profile?.permission ?? "")
        _privateRole = State(initialValue: chat.profile?.privateRole ?? false)
    }

    private var live: BotChat { model.snapshot.chats.first { $0.id == chat.id } ?? chat }
    private var canEdit: Bool { model.snapshot.connected && model.snapshot.roleSettingsSupported && model.snapshot.writable }
    private var editingDisabled: Bool { !canEdit || model.snapshot.roleSaving }
    private var effortRef: String { modelID.isEmpty ? (live.profile?.appliedModel ?? model.snapshot.defaultModel ?? "") : modelID }
    private var isMain: Bool { chat.id == model.snapshot.mainBotId }
    private var privacyHelp: String {
        if !privateRole {
            if isMain { return String(localized: "主 Bot 不能开启隐私。") }
            if model.snapshot.chats.contains(where: { $0.room && $0.memberIds.contains(chat.id) }) {
                return String(localized: "将此 Bot 移出所有群聊后，才能开启隐私。")
            }
            if workDir.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return String(localized: "开启隐私前，请为此 Bot 设置独立的工作文件夹。")
            }
        }
        return String(localized: "开启后，其他 Bot 无法读取它的工作文件夹、记忆和对话。向其他 Bot 分享内容需你批准。")
    }
    private var changes: [String: Any] {
        var result: [String: Any] = [:]
        if name != live.name { result["name"] = name }
        if tag != live.role { result["role"] = tag }
        if instructions != (live.profile?.instructions ?? "") { result["instructions"] = instructions }
        if modelID != (live.profile?.model ?? "") { result["model"] = modelID.isEmpty ? NSNull() as Any : modelID }
        if effort != (live.profile?.effort ?? "") { result["effort"] = effort.isEmpty ? NSNull() as Any : effort }
        if workDir != (live.profile?.workDir ?? "") { result["workDir"] = workDir.isEmpty ? NSNull() as Any : workDir }
        if permission != (live.profile?.permission ?? "") { result["permission"] = permission.isEmpty ? NSNull() as Any : permission }
        if privateRole != (live.profile?.privateRole ?? false) { result["private"] = privateRole }
        return result
    }

    var body: some View {
        Form {
            Section {
                HStack(spacing: 12) {
                    BotAvatar(chat: live, size: 56, main: live.id == model.snapshot.mainBotId)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(live.name).appFont(.title2.bold())
                        Text(live.role).appFont(.caption).foregroundStyle(.secondary)
                    }
                }.listRowBackground(Color.clear)
            }
            Section {
                LabeledContent(String(localized: "名字")) {
                    TextField("名字", text: $name).multilineTextAlignment(.trailing)
                }
                LabeledContent(String(localized: "标签")) {
                    TextField("标签", text: $tag).multilineTextAlignment(.trailing)
                }
            } header: {
                Text("资料")
            } footer: {
                Text("标签为选填，会显示在 Bot 名字下方。").appFont(SettingsTypography.description).foregroundStyle(.secondary)
            }
            .listRowBackground(Color("BotCard")).disabled(editingDisabled)
            Section {
                Picker("模型", selection: $modelID) {
                    Text("默认模型").tag("")
                    if !modelID.isEmpty && !model.snapshot.models.contains(where: { $0.id == modelID }) {
                        Text(modelID).tag(modelID)
                    }
                    ForEach(model.snapshot.models, id: \.id) { option in Text(option.title).tag(option.id) }
                }
                if !model.snapshot.efforts.isEmpty || !effort.isEmpty {
                    Picker("推理强度", selection: $effort) {
                        Text("默认").tag("")
                        if !effort.isEmpty && !model.snapshot.efforts.contains(where: { $0.id == effort }) { Text(effort).tag(effort) }
                        ForEach(model.snapshot.efforts, id: \.id) { value in Text(value.title).tag(value.id) }
                    }
                }
            } header: {
                Text("模型")
            } footer: {
                Text("模型更改从下一条消息开始生效。").appFont(SettingsTypography.description).foregroundStyle(.secondary)
            }
            .listRowBackground(Color("BotCard")).disabled(editingDisabled)
            Section {
                LabeledContent(String(localized: "工作文件夹")) {
                    TextField("总工作区", text: $workDir)
                        .multilineTextAlignment(.trailing).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                Picker("权限", selection: $permission) {
                    Text("默认权限").tag("")
                    if !permission.isEmpty && !model.snapshot.permissions.contains(where: { $0.id == permission }) {
                        Text(permission).tag(permission)
                    }
                    ForEach(model.snapshot.permissions, id: \.id) { option in Text(option.title).tag(option.id) }
                }
                Toggle("隐私", isOn: $privateRole).disabled(isMain)
            } header: {
                Text("工作区与权限")
            } footer: {
                VStack(alignment: .leading, spacing: 4) {
                    if permission == "danger-full-access" {
                        Text("允许修改工作区以外的文件，范围仍受主机系统权限限制。")
                    }
                    Text(privacyHelp)
                }.appFont(SettingsTypography.description).foregroundStyle(.secondary)
            }
            .listRowBackground(Color("BotCard")).disabled(editingDisabled)
            Section {
                TextEditor(text: $instructions).frame(minHeight: 88).accessibilityLabel("说明")
                    .overlay(alignment: .topLeading) {
                        if instructions.isEmpty {
                            Text("这个 Bot 负责什么…")
                                .appFont(.body)
                                .foregroundStyle(.tertiary)
                                .padding(.leading, 5).padding(.top, 8)
                                .allowsHitTesting(false).accessibilityHidden(true)
                        }
                    }
            } header: {
                Text("说明")
            } footer: {
                Text("这段说明会写入 Bot 的系统提示词。").appFont(SettingsTypography.description).foregroundStyle(.secondary)
            }
            .listRowBackground(Color("BotCard")).disabled(editingDisabled)
            Section {
                LabeledContent(String(localized: "电脑操控"), value: model.snapshot.computerEnabled
                    ? String(localized: "已开启") : String(localized: "已关闭"))
            } header: {
                Text("操控")
            } footer: {
                Text("各 Bot 的电脑操控授权可在 DS Bot 网页端管理。").appFont(SettingsTypography.description).foregroundStyle(.secondary)
            }
            .listRowBackground(Color("BotCard"))
            Section {
                if model.snapshot.memoryAvailable {
                    NavigationLink(String(localized: "记忆")) { BotRoleMemoryView(model: model, id: chat.id) }
                }
                NavigationLink(String(localized: "定时任务")) { BotRoleScheduleView(model: model, id: chat.id) }
            }.listRowBackground(Color("BotCard")).disabled(editingDisabled)
            if isMain {
                Section {
                    Menu("更换主 Bot") {
                        ForEach(model.snapshot.chats.filter { !$0.room && $0.id != chat.id && $0.profile?.privateRole != true }, id: \.id) { candidate in
                            Button(candidate.name) { replacement = BotRoleSelection(id: candidate.id) }
                        }
                    }
                } header: {
                    Text("主 Bot")
                } footer: {
                    Text("主 Bot 可以创建和修改团队 Bot，并管理群聊。").appFont(SettingsTypography.description).foregroundStyle(.secondary)
                }
                .listRowBackground(Color("BotCard")).disabled(editingDisabled)
            }
            Section {
                Button("复制一份") { confirmCopy = true }
                if model.snapshot.botDeletionSupported && !model.snapshot.isMainBot(id: chat.id) {
                    Button(role: .destructive) { confirmDelete = true } label: {
                        HStack {
                            Text("删除 Bot").foregroundStyle(.red)
                            Spacer()
                            Image(systemName: "chevron.right").font(.caption.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                    }.accessibilityIdentifier("bot.role-delete")
                }
            } header: {
                Text("管理")
            } footer: {
                Text("复制分工和模型，新 Bot 从空白记忆开始。").appFont(SettingsTypography.description).foregroundStyle(.secondary)
            }
            .listRowBackground(Color("BotCard")).disabled(editingDisabled)
            if let error = model.snapshot.roleError {
                Section { Text(botErrorText(error)).foregroundStyle(.red) }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .scrollContentBackground(.hidden)
        .background(Color("BotGroupedSurface"))
        .accessibilityIdentifier("bot.role-settings-form")
        .background(KeyboardDismissProbe())
        .task(id: effortRef) { if !effortRef.isEmpty { model.loadRoleEfforts(effortRef) } }
        .onChange(of: modelID) { _ in effort = "" }
        .navigationTitle("角色设置")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if model.snapshot.roleSaving { ProgressView() }
                else if colorScheme == .dark && changes.isEmpty {
                    Button(action: onClose) { Image(systemName: "xmark") }.accessibilityLabel("关闭")
                }
                else {
                    Button("保存") {
                        if changes["permission"] as? String == "danger-full-access" { confirmFullAccess = true }
                        else { model.updateRole(chat.id, changes: changes) }
                    }.disabled(!canEdit || changes.isEmpty || name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .alert("确认授予完全权限？", isPresented: $confirmFullAccess) {
            Button("取消", role: .cancel) {}
            Button("确认", role: .destructive) { model.updateRole(chat.id, changes: changes) }
        }
        .alert("复制这个角色？", isPresented: $confirmCopy) {
            Button("取消", role: .cancel) {}
            Button("复制一份") { model.duplicateRole(chat.id) }
        }
        .alert("删除 Bot？", isPresented: $confirmDelete) {
            Button("取消", role: .cancel) {}
            Button("删除", role: .destructive) { model.deleteRole(chat.id) }
        } message: {
            Text(String(format: String(localized: "将“%@”移出团队和所在群聊。"), live.name))
        }
        .alert("更换主 Bot？", isPresented: Binding(get: { replacement != nil }, set: { if !$0 { replacement = nil } })) {
            Button("取消", role: .cancel) { replacement = nil }
            Button("确认") {
                if let replacement { model.replacePrimaryRole(chat.id, replacement: replacement.id) }
                replacement = nil
            }
        }
    }
}

private struct RoomNameEditor: ViewModifier {
    @ObservedObject var model: BotModeModel
    @Binding var target: BotChat?
    let active: Bool
    @State private var name = ""

    func body(content: Content) -> some View {
        content
            .onChangeCompat(of: target?.id) { _, _ in name = target?.name ?? "" }
            .alert("修改群名称", isPresented: Binding(get: { target != nil }, set: { if !$0 { target = nil } }),
                   presenting: target) { room in
                TextField("群名称", text: $name)
                Button("取消", role: .cancel) {}
                Button("保存") { model.renameRoom(room.id, name: name) }
                    .disabled(!model.snapshot.canRenameRoom || model.snapshot.roomSavingId != nil ||
                              !model.snapshot.validRoomName(value: name) ||
                              name.trimmingCharacters(in: .whitespacesAndNewlines) == room.name)
            } message: { _ in Text("群名称最多 60 个字符") }
            .alert("保存失败", isPresented: Binding(get: { active && model.snapshot.roomErrorId != nil },
                set: { if !$0 { model.clearRoomError() } })) { Button("好") {} }
    }
}

private struct BotMemberSheet: View {
    @ObservedObject var model: BotModeModel
    let roomID: String
    private var room: BotChat? { model.snapshot.chats.first { $0.room && $0.id == roomID } }
    @State private var renamingRoom: BotChat?
    @State private var picking = false
    @State private var photo: PhotosPickerItem?
    @State private var photoError = false
    @Environment(\.dismiss) private var dismiss
    @State private var role: BotRoleSelection?

    @ViewBuilder
    private func groupAvatar(_ room: BotChat) -> some View {
        let avatar = BotAvatar(chat: room, roster: model.snapshot.chats, size: 80)
        if model.snapshot.canChangeRoomAvatar {
            let saving = photo != nil || (model.snapshot.roomAvatarSaving && model.snapshot.roomSavingId == roomID)
            Menu {
                Button { picking = true } label: { Label("从相册选择", systemImage: "photo") }
                if room.image != nil || room.imageRef != nil {
                    Button("恢复默认头像") { model.setRoomAvatar(roomID, image: nil) }
                }
            } label: {
                avatar.overlay(alignment: .bottomTrailing) {
                    ZStack {
                        Circle().fill(Color.accentColor)
                        if saving {
                            ProgressView().controlSize(.small).tint(.white)
                        } else {
                            Image(systemName: "camera.fill").font(.system(size: 13)).foregroundStyle(.white)
                        }
                    }
                    .frame(width: 26, height: 26)
                    .overlay(Circle().stroke(Color(uiColor: .systemGroupedBackground), lineWidth: 2))
                    .offset(x: 3, y: 3)
                }
                .contentShape(Rectangle())
            }
            .menuStyle(.button).buttonStyle(.plain)
            .disabled(saving || model.snapshot.roomSavingId != nil)
            .accessibilityLabel("群头像")
            .accessibilityIdentifier("bot.room.avatar")
        } else {
            avatar.accessibilityHidden(false).accessibilityElement(children: .ignore)
                .accessibilityLabel("群头像")
                .accessibilityIdentifier("bot.room.avatar.static")
        }
    }

    var body: some View {
        NavigationStack {
            List {
                if let room {
                    Section {
                        Button { renamingRoom = room } label: {
                            HStack {
                                Text("群名称").fixedSize(horizontal: true, vertical: false)
                                Spacer()
                                Text(room.name).foregroundStyle(.secondary).lineLimit(2).multilineTextAlignment(.trailing)
                                if model.snapshot.canRenameRoom {
                                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                                }
                            }.foregroundStyle(.primary).contentShape(Rectangle())
                        }.disabled(!model.snapshot.canRenameRoom).accessibilityIdentifier("bot.room.name")
                    } header: {
                        groupAvatar(room).frame(maxWidth: .infinity).padding(.bottom, 12)
                    } footer: {
                        if model.snapshot.roomRenameNeedsUpdate {
                            Text("请更新并重启主机端网关，然后重新连接。")
                                .accessibilityIdentifier("bot.room.gateway-update")
                        }
                    }
                    .disabled(model.snapshot.roomSavingId != nil || photo != nil)
                }
                Section("群成员") {
                    ForEach((room?.memberIds ?? []).compactMap { id in model.snapshot.chats.first { $0.id == id } }, id: \.id) { member in
                        memberRow(member)
                    }
                }
            }
            .navigationTitle("群聊设置").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } } }
            .modifier(RoomNameEditor(model: model, target: $renamingRoom, active: model.snapshot.roomErrorId == roomID))
            .photosPicker(isPresented: $picking, selection: $photo, matching: .images)
            .task(id: photo) {
                guard let photo else { return }
                defer { if self.photo == photo { self.photo = nil } }
                do {
                    if let image = try await botPhotoData(photo), !Task.isCancelled {
                        model.setRoomAvatar(roomID, image: image)
                    }
                } catch { if !Task.isCancelled { photoError = true } }
            }
            .alert("无法处理图片", isPresented: $photoError) { Button("好") {} }
        }.presentationDragIndicator(.visible)
            .sheet(item: $role) { BotRoleSheet(model: model, id: $0.id) }
    }

    private func memberRow(_ member: BotChat) -> some View {
        Button { role = BotRoleSelection(id: member.id) } label: {
            HStack(spacing: 12) {
                BotAvatar(chat: member, size: 40)
                VStack(alignment: .leading, spacing: 3) {
                    Text(member.name).foregroundStyle(.primary)
                    if !member.role.isEmpty { Text(member.role).foregroundStyle(.secondary).appFont(.caption) }
                }
            }
        }.accessibilityIdentifier("bot.member." + member.id)
    }
}

private struct BotRoleMemoryView: View {
    @ObservedObject var model: BotModeModel
    let id: String
    @State private var editing: BotMemory?
    @State private var deleting: BotMemory?
    @State private var text = ""
    @State private var showsEditor = false

    var body: some View {
        List {
            let memories = model.snapshot.roleDetails?.memories ?? []
            if memories.isEmpty { Text("还没有记忆").foregroundStyle(.secondary) }
            ForEach(memories, id: \.id) { entry in
                Button {
                    editing = entry
                    text = entry.text
                    showsEditor = true
                } label: { Text(entry.text).foregroundStyle(.primary) }
                    .disabled(!canEdit)
                    .accessibilityIdentifier("bot.role-memory." + entry.id)
                    .swipeActions {
                        if canEdit { Button("删除", role: .destructive) { deleting = entry } }
                    }
            }
            if let error = model.snapshot.roleError { Text(botErrorText(error)).foregroundStyle(.red) }
        }
        .navigationTitle("记忆").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { editing = nil; text = ""; showsEditor = true } label: { Image(systemName: "plus") }
                    .accessibilityLabel("添加记忆").disabled(!canEdit)
            }
        }
        .navigationDestination(isPresented: $showsEditor) {
            TextEditor(text: $text)
                .appFont(.body)
                .scrollContentBackground(.hidden)
                .overlay(alignment: .topLeading) {
                    if text.isEmpty {
                        Text("记忆")
                            .appFont(.body)
                            .foregroundStyle(.tertiary)
                            .padding(.leading, 5)
                            .padding(.top, 8)
                            .allowsHitTesting(false)
                            .accessibilityHidden(true)
                    }
                }
                .accessibilityLabel("记忆")
                .accessibilityIdentifier("bot.memory-editor")
                .padding(12)
                .background(Color("BotCard"), in: RoundedRectangle(cornerRadius: 20))
                .padding(16)
                .background(Color("BotGroupedSurface"))
                .background(KeyboardDismissProbe())
                .navigationTitle(editing == nil ? Text("添加记忆") : Text("编辑记忆"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("保存") {
                            model.saveRoleMemory(id, entryID: editing?.id, text: text)
                            showsEditor = false
                        }
                        .disabled(!canEdit || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
        }
        .alert("删除这条记忆？", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
            Button("取消", role: .cancel) { deleting = nil }
            Button("删除", role: .destructive) {
                if let deleting { model.forgetRoleMemory(id, entryID: deleting.id) }
                deleting = nil
            }
        }
    }

    private var canEdit: Bool {
        model.snapshot.connected && model.snapshot.writable && model.snapshot.roleSettingsSupported && !model.snapshot.roleSaving
    }
}

private struct BotRoleScheduleView: View {
    @ObservedObject var model: BotModeModel
    let id: String
    @State private var creating = false
    @State private var deleting: BotSchedule?
    @State private var title = ""
    @State private var prompt = ""
    @State private var time = Date()

    var body: some View {
        List {
            let schedules = model.snapshot.schedules.filter { $0.botId == id }
            if schedules.isEmpty { Text("还没有定时任务").foregroundStyle(.secondary) }
            ForEach(schedules, id: \.id) { task in
                LabeledContent(task.title, value: task.next)
                    .accessibilityIdentifier("bot.role-schedule." + task.id)
                    .swipeActions {
                        if canEdit, let sessionID = task.sessionId,
                           !sessionID.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Button("删除", role: .destructive) { deleting = task }
                        }
                    }
            }
            if let error = model.snapshot.roleError { Text(botErrorText(error)).foregroundStyle(.red) }
        }.navigationTitle("定时任务").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { title = ""; prompt = ""; time = Date(); creating = true } label: { Image(systemName: "plus") }
                        .accessibilityLabel("新建定时任务").disabled(!canEdit)
                }
            }
            .navigationDestination(isPresented: $creating) {
                Form {
                    TextField("任务名称", text: $title)
                    TextField("任务内容", text: $prompt, axis: .vertical)
                    DatePicker("每天运行时间", selection: $time, displayedComponents: .hourAndMinute)
                        .accessibilityIdentifier("bot.role-schedule-time")
                }.navigationTitle("新建定时任务").navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("保存") {
                                model.scheduleRoleDaily(id, title: title, prompt: prompt, at: time)
                                creating = false
                            }.disabled(!canEdit || title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                || prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
            }
            .alert("删除这个定时任务？", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
                Button("取消", role: .cancel) { deleting = nil }
                Button("删除", role: .destructive) {
                    if let deleting { model.deleteRoleSchedule(id, taskID: deleting.id) }
                    deleting = nil
                }
            }
    }

    private var canEdit: Bool {
        model.snapshot.connected && model.snapshot.writable && model.snapshot.roleSettingsSupported
            && model.snapshot.schedulesAvailable && !model.snapshot.roleSaving
    }
}
