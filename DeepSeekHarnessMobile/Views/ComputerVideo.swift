import AVKit
import SwiftUI
import DeepSeekHarnessShared

// The same display layer feeds both the native sheet and system PiP.
private final class ComputerVideoSurface: UIView {
    override class var layerClass: AnyClass { AVSampleBufferDisplayLayer.self }
    var display: AVSampleBufferDisplayLayer { layer as! AVSampleBufferDisplayLayer }
    private var format: CMVideoFormatDescription?

    func clear() {
        display.flushAndRemoveImage()
        format = nil
    }

    // FFmpeg sends Annex B access units. Core Media expects length-prefixed NALs.
    func render(_ data: Data) -> Bool {
        var sps: Data?, pps: Data?, payload = Data()
        let prefix = Data([0, 0, 1])
        var marker = data.range(of: prefix)
        while let current = marker {
            let start = current.upperBound
            marker = data.range(of: prefix, in: start..<data.endIndex)
            var end = marker?.lowerBound ?? data.endIndex
            if end > start && data[end - 1] == 0 { end -= 1 }
            guard start < end else { continue }
            let bytes = data[start..<end]
            switch data[start] & 31 {
            case 7: sps = Data(bytes)
            case 8: pps = Data(bytes)
            case 1, 5:
                var size = UInt32(bytes.count).bigEndian
                withUnsafeBytes(of: &size) { payload.append(contentsOf: $0) }
                payload.append(bytes)
            default: break
            }
        }
        if let sps, let pps {
            let result = sps.withUnsafeBytes { a in pps.withUnsafeBytes { b in
                CMVideoFormatDescriptionCreateFromH264ParameterSets(allocator: nil, parameterSetCount: 2,
                    parameterSetPointers: [a.bindMemory(to: UInt8.self).baseAddress!, b.bindMemory(to: UInt8.self).baseAddress!],
                    parameterSetSizes: [sps.count, pps.count], nalUnitHeaderLength: 4, formatDescriptionOut: &format)
            }}
            guard result == noErr else { return false }
        }
        if display.status == .failed { display.flush() }
        guard let format, !payload.isEmpty else { return false }
        var block: CMBlockBuffer?, sample: CMSampleBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: payload.count,
            blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: payload.count,
            flags: 0, blockBufferOut: &block) == noErr, let block,
            payload.withUnsafeBytes({ CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block,
                offsetIntoDestination: 0, dataLength: payload.count) }) == noErr else { return false }
        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 15),
            presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()), decodeTimeStamp: .invalid)
        guard CMSampleBufferCreateReady(allocator: nil, dataBuffer: block, formatDescription: format,
            sampleCount: 1, sampleTimingEntryCount: 1, sampleTimingArray: &timing,
            sampleSizeEntryCount: 1, sampleSizeArray: [payload.count], sampleBufferOut: &sample) == noErr,
            let sample else { return false }
        if let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true) as? [NSMutableDictionary] {
            attachments.first?[kCMSampleAttachmentKey_DisplayImmediately] = true
        }
        display.enqueue(sample)
        return true
    }
}

@MainActor
final class ComputerVideoModel: NSObject, ObservableObject, @preconcurrency AVPictureInPictureControllerDelegate,
        AVPictureInPictureSampleBufferPlaybackDelegate {
    @Published private(set) var status: ComputerVideoState?
    @Published private(set) var snapshot: UIImage?
    @Published private(set) var time = Date()
    @Published private(set) var playing = false
    @Published private(set) var inPip = false
    @Published var sheet = false
    @Published var page = "preview"
    @Published var reconnect = 0
    @Published var pipError = false
    private(set) var sessionID: String?
    fileprivate let surface = ComputerVideoSurface()
    private var pip: AVPictureInPictureController?
    private var channel: ComputerVideoSession?
    private var socket: URLSessionWebSocketTask?
    private var generation = UUID()
    private var heartbeat: Task<Void, Never>?

    func stop(reset: Bool) {
        generation = UUID()
        heartbeat?.cancel()
        socket?.cancel(with: .goingAway, reason: nil)
        socket = nil
        clear()
        sheet = false
        if reset { status = nil; sessionID = nil; channel = nil }
        else { status = channel?.disconnected() }
    }

    private func clear() {
        snapshot = nil
        playing = false
        surface.clear()
        if inPip { pip?.stopPictureInPicture() }
    }

    func observe(_ session: String, open: () async throws -> URLSessionWebSocketTask) async {
        stop(reset: sessionID != session)
        sessionID = session
        let token = generation
        let wire = ComputerVideoSession(sessionId: session)
        channel = wire
        do {
            let task = try await open()
            guard token == generation, !Task.isCancelled else { task.cancel(); return }
            socket = task
            task.resume()
            try await task.send(.string(wire.subscribe()))
            heartbeat = Task {
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(10))
                    guard !Task.isCancelled else { break }
                    task.sendPing { error in if error != nil { task.cancel() } }
                }
            }
            try await withTaskCancellationHandler(operation: {
                while !Task.isCancelled {
                    let message = try await task.receive()
                    guard token == generation, !Task.isCancelled else { break }
                    switch message {
                    case .string(let text):
                        let next = wire.accept(text: text)
                        if next.revision != status?.revision { clear() }
                        if next.phase == "offline" || next.phase == "paused" || next.phase == "pausing" { sheet = false }
                        if !next.live && playing { playing = false; surface.clear() }
                        status = next
                        if !next.visible || next.phase == "ended" { sheet = false }
                    case .data(let data):
                        if wire.state.acceptsImage, let image = UIImage(data: data) {
                            snapshot = image
                            time = Date()
                        } else if wire.state.acceptsVideo, surface.render(data), !playing {
                            playing = true
                        }
                    @unknown default: break
                    }
                }
            }, onCancel: { task.cancel() })
        } catch { /* Never reuse a frame across connections. */ }
        guard generation == token else { return }
        stop(reset: false)
        if !Task.isCancelled {
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled { reconnect += 1 }
        }
    }

    func command(_ name: String) {
        guard let socket, let channel, let text = channel.command(action: name) else { return }
        if name == "pause" || name == "resume" { clear(); status = channel.state }
        socket.send(.string(text)) { error in if error != nil { socket.cancel() } }
    }

    func present(_ destination: String) {
        page = destination
        sheet = true
        pipError = false
        if destination == "preview" && !inPip { command("live") }
    }

    var pipSupported: Bool { AVPictureInPictureController.isPictureInPictureSupported() }

    func startPip() {
        if pip == nil {
            let source = AVPictureInPictureController.ContentSource(sampleBufferDisplayLayer: surface.display, playbackDelegate: self)
            pip = AVPictureInPictureController(contentSource: source)
            pip?.delegate = self
            pip?.requiresLinearPlayback = true
        }
        guard let pip else { pipError = true; return }
        let audio = AVAudioSession.sharedInstance()
        if audio.category == .ambient || audio.category == .soloAmbient {
            try? audio.setCategory(.playback, mode: .moviePlayback, options: [.mixWithOthers])
            try? audio.setActive(true)
        }
        Task {
            for _ in 0..<15 {
                guard playing, sheet else { return }
                if pip.isPictureInPicturePossible { pip.startPictureInPicture(); return }
                try? await Task.sleep(for: .milliseconds(100))
            }
            pipError = true
        }
    }
    func pictureInPictureControllerDidStartPictureInPicture(_ controller: AVPictureInPictureController) {
        inPip = true
        sheet = false
    }
    func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) {
        inPip = false
        if !sheet { command("snapshot") }
    }
    func pictureInPictureController(_ controller: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        pipError = true
    }
    func pictureInPictureController(_ controller: AVPictureInPictureController, restoreUserInterfaceForPictureInPictureStopWithCompletionHandler completion: @escaping (Bool) -> Void) {
        present("preview")
        completion(true)
    }
    nonisolated func pictureInPictureControllerTimeRangeForPlayback(_ controller: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .zero, duration: .positiveInfinity)
    }
    nonisolated func pictureInPictureControllerIsPlaybackPaused(_ controller: AVPictureInPictureController) -> Bool { false }
    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, setPlaying playing: Bool) {}
    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}
    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, skipByInterval interval: CMTime, completion: @escaping () -> Void) { completion() }
}

struct ComputerVideoConnection: View {
    @ObservedObject var model: ComputerVideoModel
    @ObservedObject var gateway: GatewayClient
    @ObservedObject var connectors: IOSDeviceConnectors
    let session: String?
    @Environment(\.scenePhase) private var phase
    var body: some View {
        let session = connectors.allowsComputerPreview ? self.session : nil
        let enabled = gateway.state.isConnected && (phase != .background || model.inPip)
        Color.clear.task(id: [session ?? "", String(enabled), String(model.reconnect)]) {
            guard enabled, let session else { model.stop(reset: session != model.sessionID); return }
            await model.observe(session) { try await gateway.computerVideoSocket() }
        }
        .onDisappear { model.stop(reset: true) }
        .sheet(isPresented: $model.sheet, onDismiss: {
            if !model.inPip { model.command("snapshot") }
        }) { ComputerVideoSheet(model: model) }
    }
}

private struct VideoSurfaceView: UIViewRepresentable {
    let view: ComputerVideoSurface
    func makeUIView(context: Context) -> ComputerVideoSurface { view }
    func updateUIView(_ uiView: ComputerVideoSurface, context: Context) {}
}

private let videoBlue = Color(red: 38/255, green: 106/255, blue: 245/255)
private func videoIcon(_ name: String, _ color: Color = videoBlue) -> some View {
    Image("cu_" + name).renderingMode(.template).foregroundStyle(color).accessibilityHidden(true)
}

private struct VideoButton: View {
    let title: LocalizedStringKey
    var prominent = false
    var fullWidth = true
    let action: () -> Void

    var body: some View {
        let button = Button(action: action) {
            Text(title).multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: fullWidth ? .infinity : nil)
        }
        .controlSize(.large)
        .buttonBorderShape(.capsule)
        if #available(iOS 26.0, *) {
            if prominent {
                button.buttonStyle(.glassProminent).tint(videoBlue)
            } else {
                button.buttonStyle(.glass).tint(.primary)
            }
        } else if prominent {
            button.buttonStyle(.borderedProminent).tint(videoBlue)
        } else {
            button.buttonStyle(.bordered).tint(.primary)
        }
    }
}

// Keep each row a single accessibility target and leave video pixels outside the glass.
private struct VideoActionSurface: ViewModifier {
    @Environment(\.isEnabled) private var enabled

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)
        if #available(iOS 26.0, *) {
            content.glassEffect(.regular.interactive(enabled), in: shape)
        } else {
            content.background(.thinMaterial, in: shape)
        }
    }
}

struct ComputerVideoCard: View {
    @ObservedObject var model: ComputerVideoModel
    var body: some View {
        if let s = model.status, s.visible {
            VStack(alignment: .leading, spacing: 12) {
                switch s.phase {
                case "ended":
                    HStack { videoIcon("check", .green); Text("电脑操作已结束"); Spacer(); Text(verbatim: s.host).font(.caption).foregroundStyle(.secondary) }
                case "pausing", "resuming":
                    HStack { ProgressView(); Text(s.phase == "pausing" ? "正在暂停 Agent…" : "正在交还控制权…") }
                    Text("等待电脑确认，请暂时不要操作。").font(.caption).foregroundStyle(.secondary)
                case "paused":
                    HStack {
                        videoIcon("hand", .orange).padding(9).background(.orange.opacity(0.1), in: RoundedRectangle(cornerRadius: 14))
                        VStack(alignment: .leading) { Text("Agent 已暂停").bold(); Text(verbatim: s.host).font(.caption) }
                    }
                    Divider()
                    Label("接管期间不再更新窗口快照。", systemImage: "lock").foregroundStyle(.secondary).font(.footnote)
                    if s.canResume {
                        VideoButton(title: LocalizedStringKey("交还给 Agent"), prominent: true) { model.present("resume") }
                    }
                case "offline":
                    Label("连接已断开，尚未确认电脑状态", systemImage: "wifi.slash")
                    VideoButton(title: LocalizedStringKey("重新连接并检查状态"), prominent: true) { model.reconnect += 1 }
                default:
                    Button { model.present("preview") } label: {
                        VStack(alignment: .leading, spacing: 12) {
                            HStack {
                                videoIcon(s.phase == "unavailable" ? "lockkeyhole" : "monitor")
                                Text("Agent 正在操作电脑").font(.headline).foregroundStyle(.primary)
                                Spacer()
                                videoIcon("chevronright", .secondary)
                            }
                            .padding(.horizontal, 14).frame(minHeight: 48)
                            .modifier(VideoActionSurface())
                            if s.phase == "unavailable" {
                                Text("当前窗口无法预览，已隐藏快照。").font(.footnote).foregroundStyle(.secondary)
                            } else if !model.inPip {
                                ZStack {
                                    Color(uiColor: .secondarySystemBackground)
                                    if let image = model.snapshot { Image(uiImage: image).resizable().scaledToFit() }
                                    else { ProgressView() }
                                }.aspectRatio(16/9, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 12))
                            }
                            HStack {
                                Text(verbatim: s.host).lineLimit(2)
                                Spacer()
                                if model.snapshot != nil { Text(model.time, style: .time); Text("快照") }
                                else { Text(verbatim: s.app).lineLimit(1) }
                            }.font(.caption).foregroundStyle(.secondary)
                        }.contentShape(Rectangle())
                    }.buttonStyle(.plain).accessibilityIdentifier("computer.video.preview")
                    if (model.inPip || s.phase == "unavailable") && s.canPause {
                        VideoButton(title: LocalizedStringKey("接管电脑")) { model.present("pause") }
                    }
                }
            }
            .tint(videoBlue).padding(14)
            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(.secondary.opacity(0.22), lineWidth: 0.7))
            .padding(.vertical, 6)
        }
    }
}

private struct ComputerVideoSheet: View {
    @ObservedObject var model: ComputerVideoModel
    @Environment(\.dynamicTypeSize) private var typeSize
    private var preview: Bool { model.page == "preview" }
    private var returning: Bool { model.page == "resume" }
    @Environment(\.horizontalSizeClass) private var widthClass
    private var height: CGFloat {
        if preview { return UIDevice.current.userInterfaceIdiom == .pad || widthClass == .regular ? 710 : 564 }
        return returning ? 342 : 394
    }
    private var title: LocalizedStringKey { preview ? LocalizedStringKey("查看电脑操作") : returning ? LocalizedStringKey("交还给 Agent？") : LocalizedStringKey("接管电脑") }

    var body: some View {
        NavigationStack {
            ScrollView {
                if let state = model.status {
                    VStack(spacing: 15) {
                        if preview { previewPanel(state) }
                        else { confirm(state) }
                    }.padding(.horizontal, 18).padding(.vertical, 10)
                }
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if #available(iOS 26.0, *) {
                    ToolbarItem(placement: .topBarTrailing) { closeButton }
                        .sharedBackgroundVisibility(.hidden)
                } else {
                    ToolbarItem(placement: .navigationBarTrailing) { closeButton }
                }
            }
        }
        .tint(videoBlue)
        .presentationDragIndicator(.visible)
        .presentationDetents(typeSize.isAccessibilitySize ? [.large] : [.height(height), .large])
    }

    private var closeLabelSize: CGFloat {
        if #available(iOS 26.0, *) { return 24 }
        return 44
    }

    private var closeButton: some View {
        Button { model.sheet = false } label: {
            Image(systemName: "xmark")
                .font(.system(size: 17, weight: .medium))
                .foregroundStyle(.primary)
                .frame(width: closeLabelSize, height: closeLabelSize)
        }
        .glassCircleButton()
        .tint(.primary)
        .frame(minWidth: 44, minHeight: 44)
        .accessibilityLabel("关闭")
    }

    private func item(_ icon: String, _ title: LocalizedStringKey, _ detail: LocalizedStringKey, action: (() -> Void)? = nil) -> some View {
        let row = HStack(spacing: 13) {
            videoIcon(icon).frame(width: 26)
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.headline)
                Text(detail).font(.footnote).foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            if action != nil { videoIcon("chevronright", .secondary) }
        }.padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 74).contentShape(Rectangle())
        return Group {
            if let action { Button(action: action) { row.modifier(VideoActionSurface()) }.buttonStyle(.plain) }
            else { row }
        }
    }

    @ViewBuilder private func previewPanel(_ s: ComputerVideoState) -> some View {
        VStack(spacing: 11) {
            HStack {
                Text(verbatim: s.host).font(.headline).minimumScaleFactor(0.85)
                Spacer(minLength: 2)
                Circle().fill(model.playing ? Color.green : Color.secondary).frame(width: 7, height: 7)
                Text(verbatim: s.app).font(.footnote).foregroundStyle(.secondary)
            }.lineLimit(2).padding(.horizontal, 6)
            ZStack {
                RoundedRectangle(cornerRadius: 12).fill(Color(uiColor: .secondarySystemBackground))
                if s.phase == "unavailable" {
                    VideoButton(title: LocalizedStringKey("预览不可用，点按重试"), fullWidth: false) { model.command("live") }
                } else {
                    VideoSurfaceView(view: model.surface)
                    if !model.playing { ProgressView() }
                }
            }.aspectRatio(16/9, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 12))
            HStack {
                Text(model.playing ? "实时画面" : "等待窗口画面")
                Spacer(); Text("仅共享当前窗口")
            }.font(.caption).foregroundStyle(.secondary)
        }.padding(10).background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20))
        VStack(spacing: 10) {
            item("pictureinpicture2", LocalizedStringKey("小窗观看"), model.pipSupported ? LocalizedStringKey("在系统画中画中查看操作") : LocalizedStringKey("当前设备不支持画中画")) {
                model.startPip()
            }.disabled(!model.playing || !model.pipSupported)
            item("hand", LocalizedStringKey("接管电脑"), s.canPause ? LocalizedStringKey("暂停 Agent，由你操作电脑") : LocalizedStringKey("需在网关的设备权限中允许接管")) {
                model.page = "pause"
            }.disabled(!s.canPause)
        }
        Text(model.pipError ? "无法开启画中画，请继续在此观看。" : "关闭预览后，Agent 会继续操作。")
            .font(.footnote).foregroundStyle(.secondary)
    }

    @ViewBuilder private func confirm(_ s: ComputerVideoState) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if returning {
                item("monitor", LocalizedStringKey("请先停止操作电脑。"), LocalizedStringKey("交还后，Agent 会重新查看当前窗口，保留你的修改并继续任务。"))
            } else {
                item("pause", LocalizedStringKey("先暂停 Agent"), LocalizedStringKey("停止当前轮次，等待电脑确认输入已结束。"))
                Divider().padding(.leading, 55)
                item("hand", LocalizedStringKey("由你操作电脑"), LocalizedStringKey("操作完成后，请回到这里交还控制权。"))
            }
        }.background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20))
        VStack(spacing: 12) {
            VideoButton(title: returning ? LocalizedStringKey("已停止操作，交还给 Agent") : LocalizedStringKey("暂停 Agent 并接管"), prominent: true) {
                model.command(returning ? "resume" : "pause")
                model.sheet = false
            }.disabled(returning ? !s.canResume : !s.canPause)
            VideoButton(title: returning ? LocalizedStringKey("暂不交还") : LocalizedStringKey("继续观看")) {
                if returning { model.sheet = false } else { model.present("preview") }
            }
        }.padding(.horizontal, 18)
    }
}

#if DEBUG
struct ComputerVideoTestHarness: View {
    @StateObject private var video = ComputerVideoModel()
    var body: some View {
        ScrollView {
            ComputerVideoCard(model: video).padding(.horizontal, 20)
            if video.status == nil { ProgressView() }
        }.task(id: video.reconnect) {
            await video.observe("test-window") {
                let port = ProcessInfo.processInfo.environment["DSH_WINDOW_NATIVE_TEST"] == "1" ? 3229 : 3199
                var request = URLRequest(url: URL(string: "ws://127.0.0.1:\(port)/ws/mobile")!)
                request.setValue("video", forHTTPHeaderField: "X-DSH-Channel")
                return URLSession.shared.webSocketTask(with: request)
            }
        }
        .sheet(isPresented: $video.sheet, onDismiss: { if !video.inPip { video.command("snapshot") } }) {
            ComputerVideoSheet(model: video)
        }
    }
}
#endif
