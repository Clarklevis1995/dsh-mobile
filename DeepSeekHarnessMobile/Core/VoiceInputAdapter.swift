import AVFoundation
import Combine
import DeepSeekHarnessShared
import Foundation
import UIKit
import OSLog

/// 平台层只执行共享 Store 的 effect；不自行判定 ASR 状态或拼接草稿。
@MainActor
final class VoiceInputAdapter: ObservableObject {
    let output = SpeechOutputAdapter()
    private let shared: SharedVoiceInputStore
    @Published private(set) var toastMessage: String?
    private var toastDismissal: Task<Void, Never>?
    @Published private(set) var state: SharedVoiceInputSnapshot
    var onDraftUpdate: ((String) -> Void)?
    var onFocusEditor: (() -> Void)?
    var onSubmitTranscript: ((_ context: String, _ text: String, _ preview: String) -> Void)?
    private weak var gateway: GatewayClient?
    private var connectionObservation: AnyCancellable?
    private var ticker: Task<Void, Never>?
    private var activityObservations = Set<AnyCancellable>()
    private let recorder: any VoiceAudioCapturing
    // AVAudioSession 激活和 AVAudioEngine 启停会阻塞；硬件操作串行执行，不能占用 UI 线程。
    private let recorderQueue = DispatchQueue(label: "ai.dsh.mobile.voice-capture", qos: .userInitiated)
    // 转写请求可能需要等旧预览退出。缓存后台已桥接的 Swift 字符串，避免发送时在主线程复制整段音频。
    private var pendingAudio: (id: String, payload: String)?
    private let permissionGranted: () -> Bool
    private let captureRequests = VoiceCaptureRequestGate()
    private let requestPermission: (@escaping @Sendable (Bool) -> Void) -> Void
    private let startFeedback = UIImpactFeedbackGenerator(style: .soft)
    private let cancelFeedback = UISelectionFeedbackGenerator()
    private let releaseFeedback = UIImpactFeedbackGenerator(style: .light)

    init(
        shared: SharedVoiceInputStore = SharedVoiceInputStore(),
        recorder: any VoiceAudioCapturing = IOSVoiceRecorder(),
        permissionGranted: @escaping () -> Bool = {
            if #available(iOS 17.0, *) {
                return AVAudioApplication.shared.recordPermission == .granted
            }
            return AVAudioSession.sharedInstance().recordPermission == .granted
        },
        requestPermission: @escaping (@escaping @Sendable (Bool) -> Void) -> Void = { completion in
            if #available(iOS 17.0, *) {
                AVAudioApplication.requestRecordPermission { completion($0) }
            } else {
                AVAudioSession.sharedInstance().requestRecordPermission { granted in
                    completion(granted)
                }
            }
        }
    ) {
        self.permissionGranted = permissionGranted
        self.recorder = recorder
        self.requestPermission = requestPermission
        self.shared = shared
        state = shared.snapshot()
        NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in
            Task { @MainActor in guard let self else { return }; self.output.stop(); self.apply(self.shared.suspendCapture()) }
        }.store(in: &activityObservations)
        NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification).sink { [weak self] _ in
            Task { @MainActor in guard let self else { return }; self.apply(self.shared.resumeCapture()) }
        }.store(in: &activityObservations)
    }
    private var now: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }
    func bind(_ gateway: GatewayClient) {
        self.gateway = gateway
        output.bind(gateway)
        output.beforePlayback = { [weak self] in
            guard let self, !self.state.active else { return false }
            self.setVoiceMode(false)
            return true
        }
        gateway.onSpeechOutputFrame = { [weak self] json in self?.output.accept(json) }
        gateway.onSpeechFrame = { [weak self] json in self?.accept(json) }
        connectionObservation = gateway.$state.sink { [weak self] connection in
            guard let self, !connection.isConnected else { return }
            self.output.connection(false)
            self.apply(self.shared.connectionChanged(connected: false, supported: false))
        }
    }
    func hello(_ capabilities: [String]) {
        output.connection(capabilities.contains("speech-output-v1"))
        let connection = shared.connectionChanged(connected: true, supported: capabilities.contains("speech-input-v1"))
        apply(connection)
        #if DEBUG
        if simulatesSpeech, let id = connection.requests.first(where: { $0.requestType == "speech-catalog" })?.correlationId {
            accept(#"{"kind":"speech-catalog","requestId":"\#(id)","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}"#)
        }
        #endif
    }
    func open(context: String, draft: String) {
        apply(shared.open(context: context, currentDraft: draft))
        apply(shared.connectionChanged(connected: state.connected, supported: state.supported))
    }
    func draftChanged(_ text: String) { apply(shared.draftChanged(value: text)) }
    func keyboardChanged(_ visible: Bool) { apply(shared.keyboardChanged(visible: visible)) }
    func setVoiceMode(_ enabled: Bool) {
        if enabled { output.stop() }
        apply(shared.setVoiceMode(enabled: enabled))
    }
    func attachmentsChanged() { apply(shared.attachmentsChanged()) }
    func shortImagePress() { apply(shared.shortImagePress()) }
    func pressWithImages() {
        output.stop()
        apply(shared.pressWithImages(nowMilliseconds: now))
    }
    #if DEBUG
    // 隔离 UI 用例只注入录音和识别帧，松手、提交及聊天列表仍走共享状态机。
    private var simulatedRecording: String?
    private var simulatesSpeech: Bool {
        let env = ProcessInfo.processInfo.environment
        return (env["DSH_BOT_DESIGN_UI_TEST"] == "1" && env["DSH_BOT_DESIGN_STATE"] == "voice-send") ||
            (env["DSH_COMPOSER_CAMERA_UI_TEST"] == "1" && env["DSH_WORKSPACE_VOICE_TEST"] == "1")
    }

    private var simulatedText: String {
        ProcessInfo.processInfo.environment["DSH_VOICE_TEST_TEXT"] ?? "来体验一下更丝滑流畅的语音录入吧。" // i18n-ignore: 录音终稿样本
    }

    private func simulatePreview() {
        guard let id = shared.press(nowMilliseconds: 1000).effects.first(where: { $0.action == "permission" })?.recordingId else { return }
        simulatedRecording = id
        _ = shared.permissionResult(id: id, granted: true, nowMilliseconds: 1001)
        _ = shared.captureStarted(id: id, nowMilliseconds: 1002)
        _ = shared.level(id: id, rms: 0.1, nowMilliseconds: 2400)
        _ = shared.tick(nowMilliseconds: 2400)
        let pcm = Data(repeating: 1, count: 48000).base64EncodedString()
        if let request = shared.previewCaptured(id: id, pcmBase64: pcm).requests.first?.correlationId {
            accept(#"{"kind":"speech-transcript","requestId":"\#(request)","text":"\#(simulatedText.dropLast())"}"#)
        }
    }

    private func simulateFinal(_ id: String) {
        simulatedRecording = nil
        state = shared.release(nowMilliseconds: 2600).snapshot
        let pcm = Data(repeating: 1, count: 48000).base64EncodedString()
        state = shared.captureFinished(id: id, pcmBase64: pcm, nowMilliseconds: 2800).snapshot
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(480))
            accept(#"{"kind":"speech-transcript","requestId":"\#(id)","text":"\#(simulatedText)"}"#)
        }
    }
    #endif

    func touchDown() {
        #if DEBUG
        if simulatesSpeech { return }
        #endif
        startFeedback.prepare()
        apply(shared.touchDown(nowMilliseconds: now, microphoneGranted: permissionGranted()))
    }
    func touchFinished() { apply(shared.touchFinished()) }
    func press() {
        #if DEBUG
        if simulatesSpeech { simulatePreview(); return }
        #endif
        traceVoiceInputLatency("gesture-dispatched")
        apply(shared.press(nowMilliseconds: now))
    }
    func move(_ distance: CGFloat) { apply(shared.pointerMoved(verticalDistance: Float(distance))) }
    func move(horizontal: CGFloat, vertical: CGFloat) {
        apply(shared.drag(horizontal: Float(horizontal), vertical: Float(vertical)))
    }
    func release() {
        #if DEBUG
        if let simulatedRecording { simulateFinal(simulatedRecording); return }
        #endif
        apply(shared.release(nowMilliseconds: now))
    }
    func cancel() { apply(shared.cancel()) }
    func leave() { apply(shared.leave()); toastDismissal?.cancel(); toastMessage = nil; onDraftUpdate = nil; onSubmitTranscript = nil; onFocusEditor = nil }
    func prepare() { apply(shared.prepare()) }
    func insertPending() { apply(shared.insertPending()) }
    func dismissAlert() { apply(shared.dismissAlert()) }
    func dismissFeedback() { apply(shared.dismissFeedback()) }
    func accept(_ json: String) {
        apply(shared.acceptJson(json: json))
    }

    nonisolated private func prepareAudio(_ pcm: Data, plan: VoiceTranscriptionPlan, preview: Bool) {
        DispatchQueue.global(qos: preview ? .utility : .userInitiated).async { [weak self] in
            let prepared = IosVoiceAudio.shared.prepare(plan: plan, pcm: pcm)
            let payload = prepared.request?.payload
            Task { @MainActor in
                guard let self else { return }
                let result = self.shared.transcriptionReady(prepared: prepared, nowMilliseconds: self.now)
                if let id = prepared.request?.correlationId, let payload,
                   result.requests.contains(where: { $0.correlationId == id }) ||
                    (!preview && self.state.phase == "stopping" && result.snapshot.phase == "transcribing") {
                    self.pendingAudio = (id, payload)
                }
                self.apply(result)
            }
        }
    }

    private func apply(_ transition: SharedVoiceInputTransition) {
        // 等值 snapshot 不重新发布，避免转写等待期的时钟重绘整个对话页面。
        let previousPhase = state.phase
        captureRequests.setVoiceMode(transition.snapshot.voiceMode && !transition.snapshot.keyboardVisible)
        if state != transition.snapshot { state = transition.snapshot }
        if previousPhase != state.phase { traceVoiceInputLatency("state-\(state.phase)") }
        if let text = transition.draftUpdate {
            if let context = transition.submitContext, let onSubmitTranscript {
                onSubmitTranscript(context, text, transition.submitPreview)
            } else {
                onDraftUpdate?(text)
            }
        }
        if !state.active { pendingAudio = nil }
        for request in transition.requests {
            if request.requestType == "speech-transcribe" {
                let payload = pendingAudio.flatMap { $0.id == request.correlationId ? $0.payload : nil } ?? request.payload
                pendingAudio = nil
                gateway?.sendTranscriptionPayload(payload)
            } else {
                gateway?.sendRequestPayload(request.payload)
            }
        }
        for effect in transition.effects {
            switch effect.action {
            case "focusEditor": onFocusEditor?()
            case "preview":
                let recorder = self.recorder
                let token = effect.recordingId
                let limit = Int(effect.previewBytes)
                guard let plan = shared.transcriptionPlan(id: token, preview: true) else { continue }
                recorderQueue.async { [weak self] in
                    let pcm = recorder.preview(id: token, limit: limit)
                    self?.prepareAudio(pcm, plan: plan, preview: true)
                }
            case "hapticStart":
                traceVoiceHaptic("hapticStart")
                startFeedback.impactOccurred(intensity: 0.8)
                cancelFeedback.prepare()
                releaseFeedback.prepare()
            case "hapticCancel":
                traceVoiceHaptic("hapticCancel")
                cancelFeedback.selectionChanged()
                cancelFeedback.prepare()
            case "hapticRelease":
                traceVoiceHaptic("hapticRelease")
                releaseFeedback.impactOccurred(intensity: 0.6)
            case "showToast":
                toastDismissal?.cancel()
                toastMessage = effect.message?.localized
                toastDismissal = Task { [weak self] in
                    do { try await Task.sleep(for: .seconds(2)) } catch { return }
                    self?.toastMessage = nil
                }
            case "warmCapture":
                if state.voiceMode && !state.keyboardVisible && permissionGranted() {
                    let recorder = self.recorder
                    let captureRequests = self.captureRequests
                    recorderQueue.async {
                        guard captureRequests.allowsWarmup else { return }
                        try? recorder.prepare()
                    }
                }
            case "releaseCapture":
                captureRequests.invalidate()
                let recorder = self.recorder
                recorderQueue.async { recorder.release() }
            case "permission":
                let token = effect.recordingId
                traceVoiceInputLatency("permission-request")
                if permissionGranted() {
                    apply(shared.permissionResult(id: token, granted: true, nowMilliseconds: now))
                    continue
                }
                requestPermission { [weak self] granted in
                    traceVoiceInputLatency("permission-result")
                    Task { @MainActor in
                        guard let self else { return }
                        self.apply(self.shared.permissionResult(id: token, granted: granted, nowMilliseconds: self.now))
                    }
                }
            case "start":
                let token = effect.recordingId
                let recorder = self.recorder
                let captureRequests = self.captureRequests
                captureRequests.schedule(token)
                recorderQueue.async { [weak self] in
                    guard captureRequests.contains(token) else { return }
                    let startedAt = ProcessInfo.processInfo.systemUptime
                    traceVoiceInputLatency("capture-start-begin")
                    do {
                        try recorder.start(id: token, ready: { [weak self] in
                            Task { @MainActor in
                                guard let self else { return }
                                self.apply(self.shared.captureStarted(id: token, nowMilliseconds: self.now))
                            }
                        }, level: { [weak self] rms in
                            Task { @MainActor in
                                guard let self else { return }
                                self.apply(self.shared.level(id: token, rms: rms, nowMilliseconds: self.now))
                            }
                        }, failure: { [weak self] in
                            Task { @MainActor in
                                guard let self else { return }
                                self.apply(self.shared.captureFailed(id: token, message: UiMessage(key: "voice.capture.recordFailed", args: [])))
                            }
                        })
                        traceVoiceInputLatency("capture-start-end", since: startedAt)
                    } catch {
                        Task { @MainActor in
                            guard let self else { return }
                            self.apply(self.shared.captureFailed(id: token, message: UiMessage(key: "voice.capture.startFailed", args: [])))
                        }
                    }
                }
            case "stop":
                let token = effect.recordingId
                let discard = effect.discard
                if discard { captureRequests.cancel(token) }
                let recorder = self.recorder
                let plan = discard ? nil : shared.transcriptionPlan(id: token, preview: false)
                let delay = discard ? 0 : Int(effect.delayMilliseconds)
                recorderQueue.asyncAfter(deadline: .now() + .milliseconds(delay)) { [weak self] in
                    do {
                        try recorder.stop(id: token, discard: discard) { pcm in
                            if let plan { self?.prepareAudio(pcm, plan: plan, preview: false) }
                        }
                    } catch {
                        guard !discard else { return }
                        Task { @MainActor in
                            guard let self else { return }
                            self.apply(self.shared.captureFailed(id: token, message: UiMessage(key: "voice.capture.convertFailed", args: [])))
                        }
                    }
                }
            case "startTicker":
                ticker?.cancel()
                ticker = Task { [weak self] in
                    while !Task.isCancelled {
                        do { try await Task.sleep(for: .milliseconds(100)) } catch { return }
                        guard let self else { return }
                        self.apply(self.shared.tick(nowMilliseconds: self.now))
                    }
                }
            case "stopTicker": ticker?.cancel(); ticker = nil
            default: break
            }
        }
    }
}

/// 平台硬件命令令牌：短按撤销无需等待串行队列中的预热或旧启动完成。
private final class VoiceCaptureRequestGate: @unchecked Sendable {
    private let lock = NSLock()
    private var token: String?
    private var voiceModeEnabled = false
    var allowsWarmup: Bool { lock.lock(); defer { lock.unlock() }; return voiceModeEnabled }
    func setVoiceMode(_ enabled: Bool) { lock.lock(); voiceModeEnabled = enabled; lock.unlock() }
    func schedule(_ token: String) { lock.lock(); self.token = token; lock.unlock() }
    func contains(_ token: String) -> Bool { lock.lock(); defer { lock.unlock() }; return self.token == token }
    func cancel(_ token: String) { lock.lock(); if self.token == token { self.token = nil }; lock.unlock() }
    func invalidate() { lock.lock(); token = nil; lock.unlock() }
}

/// 可替换的硬件边界；ready 表示引擎已启动音频流，不等待 PCM 批次交付或格式转换。
/// 调用方保证 start/stop 只在同一串行队列执行。
protocol VoiceAudioCapturing: AnyObject, Sendable {
    func preview(id: String, limit: Int) -> Data
    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws
    /// 同步交付完整 PCM，编码与音频会话释放可以并行。
    func stop(id: String, discard: Bool, deliver: (Data) -> Void) throws
    func prepare() throws
    func release()
}

extension VoiceAudioCapturing {
    func preview(id: String, limit: Int) -> Data { Data() }
    func prepare() throws {}
    func release() {}
}

/// 唯一音频采集器：把设备格式转换为 16 kHz 单声道 PCM16；WAV 封装在 KMM。
/// 引擎和 capture 由 adapter 的串行队列隔离；音频 tap 的 bytes 由 Capture.lock 保护。
final class IOSVoiceRecorder: VoiceAudioCapturing, @unchecked Sendable {
    private final class Capture: @unchecked Sendable {
        let id: String
        let lock = NSLock()
        var bytes = Data()
        var stopped = false
        var reportedReady = false
        let requestedAt: TimeInterval
        let converter: AVAudioConverter
        let format: AVAudioFormat
        init(id: String, converter: AVAudioConverter, format: AVAudioFormat, requestedAt: TimeInterval) {
            self.id = id
            self.converter = converter
            self.format = format
            self.requestedAt = requestedAt
        }
    }
    private var engine: AVAudioEngine
    private var tapInstalled = false
    private var capture: Capture?
    private var captureObservers: [NSObjectProtocol] = []
    private let sessionStateLock = NSLock()
    private var sessionPrepared = false
    private var sessionObservers: [NSObjectProtocol] = []

    init(engine: AVAudioEngine = AVAudioEngine()) {
        self.engine = engine
        for name in [AVAudioSession.interruptionNotification, AVAudioSession.routeChangeNotification, AVAudioSession.mediaServicesWereResetNotification] {
            sessionObservers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: nil) { [weak self] _ in
                self?.invalidateSessionPreparation()
            })
        }
    }

    deinit {
        for observer in sessionObservers + captureObservers { NotificationCenter.default.removeObserver(observer) }
    }

    private func invalidateSessionPreparation() {
        sessionStateLock.lock(); sessionPrepared = false; sessionStateLock.unlock()
    }

    private func prepareSession() throws {
        let session = AVAudioSession.sharedInstance()
        sessionStateLock.lock(); let prepared = sessionPrepared; sessionStateLock.unlock()
        guard !prepared || session.category != .record || session.mode != .measurement ||
              !session.allowHapticsAndSystemSoundsDuringRecording else { return }
        let began = ProcessInfo.processInfo.systemUptime
        try session.setCategory(.record, mode: .measurement, options: [])
        // 默认 false 会在音频输入期间抑制 UIKit 触感；必须在预采集/录音启动前启用。
        try session.setAllowHapticsAndSystemSoundsDuringRecording(true)
        try? session.setPreferredIOBufferDuration(0.01)
        try session.setActive(true)
        sessionStateLock.lock(); sessionPrepared = true; sessionStateLock.unlock()
        traceVoiceInputLatency("session-prepared", since: began)
    }

    func prepare() throws {
        guard capture == nil else { return }
        do {
            try prepareSession()
            try performVoiceAudioOperation {
                let input = engine.inputNode
                let hardwareFormat = input.inputFormat(forBus: 0)
                guard hardwareFormat.sampleRate > 0, hardwareFormat.channelCount > 0 else {
                    throw NSError(domain: "VoiceRecorder", code: 1)
                }
                engine.prepare()
            }
        } catch { release(); engine = AVAudioEngine(); throw error }
    }

    func release() {
        if let old = capture { try? stop(id: old.id, discard: true) }
        try? performVoiceAudioOperation { engine.stop(); engine.reset() }
        // 切回文字输入或离开页面后，让系统听写和其他音频会话恢复。
        invalidateSessionPreparation()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws {
        do {
            try startCapture(id: id, ready: ready, level: level, failure: failure)
        } catch {
            release()
            // 安装失败后系统音频图可能只配置了一半，不能继续复用。
            engine = AVAudioEngine()
            throw error
        }
    }

    private func startCapture(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws {
        let requestedAt = ProcessInfo.processInfo.systemUptime
        if let old = capture { try? stop(id: old.id, discard: true) }
        let session = AVAudioSession.sharedInstance()
        do { try prepareSession() }
        catch { release(); throw error }
        let input = try performVoiceAudioOperation { engine.inputNode }
        let source = try performVoiceAudioOperation { input.outputFormat(forBus: 0) }
        let hardware = try performVoiceAudioOperation { input.inputFormat(forBus: 0) }
        guard source.sampleRate > 0, source.channelCount > 0,
              source.sampleRate == hardware.sampleRate, source.channelCount == hardware.channelCount,
              let target = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true),
              let converter = AVAudioConverter(from: source, to: target) else {
            invalidateSessionPreparation()
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
            throw NSError(domain: "VoiceRecorder", code: 1)
        }
        let current = Capture(id: id, converter: converter, format: target, requestedAt: requestedAt)
        capture = current
        try performVoiceAudioOperation {
            input.installTap(onBus: 0, bufferSize: AVAudioFrameCount(max(128, source.sampleRate * Double(VoiceInputInteraction.shared.CAPTURE_WINDOW_MILLISECONDS) / 1000)), format: source) { buffer, _ in
                current.lock.lock()
                defer { current.lock.unlock() }
                guard !current.stopped else { return }
                let capacity = AVAudioFrameCount(ceil(Double(buffer.frameLength) * 16000 / source.sampleRate) + 64)
                guard let output = AVAudioPCMBuffer(pcmFormat: target, frameCapacity: capacity) else { failure(); return }
                var supplied = false
                var error: NSError?
                let status = converter.convert(to: output, error: &error) { _, inputStatus in
                    if supplied { inputStatus.pointee = .noDataNow; return nil }
                    supplied = true; inputStatus.pointee = .haveData; return buffer
                }
                guard status != .error, error == nil, let samples = output.int16ChannelData?[0] else { failure(); return }
                let count = Int(output.frameLength)
                guard count > 0 else { return }
                // 定时停止与末尾采样可能交错；保留上限内的音频，不丢弃整段录音。
                let retainedBytes = min(count * 2, Int(VoiceAudioFormat.shared.MAX_CAPTURE_BYTES) - current.bytes.count)
                current.bytes.append(UnsafeRawPointer(samples).assumingMemoryBound(to: UInt8.self), count: retainedBytes)
                if !current.reportedReady {
                    current.reportedReady = true
                    traceVoiceInputLatency("first-pcm", since: current.requestedAt)
                }
                var energy: Double = 0
                for index in 0..<count { let value = Double(samples[index]) / 32768; energy += value * value }
                level(Float(sqrt(energy / Double(count))))
            }
        }
        tapInstalled = true
        for name in [AVAudioSession.interruptionNotification, AVAudioSession.routeChangeNotification,
                     AVAudioSession.mediaServicesWereResetNotification] {
            captureObservers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: nil) { _ in
                current.lock.lock()
                let active = !current.stopped
                current.lock.unlock()
                if active { failure() }
            })
        }
        do {
            let prepareStartedAt = ProcessInfo.processInfo.systemUptime
            try performVoiceAudioOperation { engine.prepare() }
            traceVoiceInputLatency("engine-prepare", since: prepareStartedAt)
            let engineStartedAt = ProcessInfo.processInfo.systemUptime
            try performVoiceAudioOperation { try engine.start() }
            guard engine.isRunning else { throw NSError(domain: "VoiceRecorder", code: 6) }
            traceVoiceInputLatency("engine-start", since: engineStartedAt)
            // start 成功后音频已流入 tap 的系统缓冲；不用等第一批 PCM 或转换器输出才反馈。
            ready()
        }
        catch { try? stop(id: id, discard: true); invalidateSessionPreparation(); throw error }
    }
    func preview(id: String, limit: Int) -> Data {
        guard let current = capture, current.id == id else { return Data() }
        current.lock.lock()
        defer { current.lock.unlock() }
        guard !current.stopped else { return Data() }
        return current.bytes.prefix(limit)
    }

    func stop(id: String, discard: Bool, deliver: (Data) -> Void = { _ in }) throws {
        guard let current = capture, current.id == id else { return }
        capture = nil
        current.lock.lock(); current.stopped = true; current.lock.unlock()
        // 清理不能依赖安装是否成功；失败也必须移除 observer 并释放 session。
        var cleanupError: Error?
        if tapInstalled {
            do { try performVoiceAudioOperation { engine.inputNode.removeTap(onBus: 0) } }
            catch { cleanupError = error }
        }
        tapInstalled = false
        do { try performVoiceAudioOperation { engine.stop() } }
        catch { cleanupError = cleanupError ?? error }
        if cleanupError != nil { engine = AVAudioEngine() }
        captureObservers.forEach { NotificationCenter.default.removeObserver($0) }
        captureObservers.removeAll()
        // 停止后即释放音频会话；转换失败、取消也必须执行。
        defer {
            invalidateSessionPreparation()
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
        current.lock.lock(); defer { current.lock.unlock() }
        guard !discard else { return }
        if let cleanupError { throw cleanupError }
        let tail = try finishVoicePCMConversion(current.converter, format: current.format)
        let remainingBytes = Int(VoiceAudioFormat.shared.MAX_CAPTURE_BYTES) - current.bytes.count
        current.bytes.append(tail.prefix(remainingBytes))
        deliver(current.bytes)
    }
}

/// 仅包围音频系统调用；同时保留 Swift Error 和 Objective-C NSException 的失败语义。
func performVoiceAudioOperation<T>(_ operation: () throws -> T) throws -> T {
    var result: Result<T, Error>?
    if let exception = DSHCatchVoiceAudioException({ result = Result { try operation() } }) {
        throw exception
    }
    return try result!.get()
}


/// noDataNow 只表示暂时没有输入；结束录音后必须送 endOfStream，取出转换器缓存的末尾样本。
/// 调用方在音频 tap 停止后持有 Capture.lock，避免与实时转换并发。
func finishVoicePCMConversion(_ converter: AVAudioConverter, format: AVAudioFormat) throws -> Data {
    var tail = Data()
    for _ in 0..<8 {
        guard let output = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 2048) else {
            throw NSError(domain: "VoiceRecorder", code: 3)
        }
        var error: NSError?
        let status = converter.convert(to: output, error: &error) { _, inputStatus in
            inputStatus.pointee = .endOfStream
            return nil
        }
        if let error { throw error }
        guard status != .error else { throw NSError(domain: "VoiceRecorder", code: 4) }
        if output.frameLength > 0, let samples = output.int16ChannelData?[0] {
            tail.append(UnsafeRawPointer(samples).assumingMemoryBound(to: UInt8.self), count: Int(output.frameLength) * 2)
        }
        if status == .endOfStream { return tail }
    }
    throw NSError(domain: "VoiceRecorder", code: 5)
}

#if DEBUG
private let voiceInputLatencyLogger = LocalLogger(subsystem: "ai.dsh.mobile.ios", category: "voice-input-latency")
#endif

/// 系统单调时钟便于对齐 UI 与硬件线程日志；不输出用户音频或文字。
func traceVoiceInputLatency(_ stage: String, since: TimeInterval? = nil) {
#if DEBUG
    let uptime = ProcessInfo.processInfo.systemUptime
    let elapsed = since.map { (uptime - $0) * 1000 } ?? 0
    voiceInputLatencyLogger.notice("VoiceInputLatency stage=\(stage) uptime=\(uptime) durationMs=\(elapsed)")
#endif
}


/// 记录已请求的触感及系统录音开关，不将请求日志视为实体马达已执行的证明。
private func traceVoiceHaptic(_ cue: String) {
#if DEBUG
    let allowed = AVAudioSession.sharedInstance().allowHapticsAndSystemSoundsDuringRecording
    voiceInputLatencyLogger.notice("VoiceInputHaptic cue=\(cue) recordingAllowed=\(allowed)")
#endif
}

/// 仅处理原生音频会话和播放。分段、预取、取消和请求关联由共享层维护。
@MainActor
final class SpeechOutputAdapter: ObservableObject {
    private let shared = SharedSpeechOutputStore()
    private weak var gateway: GatewayClient?
    private var engine: AVAudioEngine?
    private var player: AVAudioPlayerNode?
    private var timeout: Task<Void, Never>?
    private var interruptions: AnyCancellable?
    @Published private(set) var activeID: String?
    @Published var error: String?
    var beforePlayback: (() -> Bool)?

    func bind(_ gateway: GatewayClient) {
        self.gateway = gateway
        interruptions = NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)
            .sink { [weak self] _ in Task { @MainActor in self?.stop() } }
    }

    func connection(_ available: Bool) { apply(shared.connectionChanged(available: available)) }
    func stop() { apply(shared.stop()) }
    func toggle(_ id: String, _ texts: [String]) {
        guard activeID == id || beforePlayback?() != false else { return }
        apply(shared.toggle(id: id, texts: texts))
    }

    func accept(_ json: String) {
        apply(shared.acceptJson(json: json))
    }

    private func apply(_ change: SpeechOutputTransition) {
        if change.stopPlayer {
            timeout?.cancel()
            player?.stop()
            engine?.stop()
            if engine != nil { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
            player = nil
            engine = nil
        }
        if change.pausePlayer { player?.pause() }
        if change.resumePlayer { player?.play() }
        let playingID = change.paused ? nil : change.activeId
        if activeID != playingID { activeID = playingID }
        if let message = change.error { error = message.localized }
        for request in change.requests {
            gateway?.sendRequestPayload(request.payload)
            if request.requestType == "speech-synthesize" {
                timeout?.cancel()
                let id = request.correlationId
                timeout = Task { [weak self] in
                    do { try await Task.sleep(for: .seconds(65)) } catch { return }
                    guard let self else { return }
                    self.apply(self.shared.failed(requestId: id, code: nil))
                }
            }
        }
        if let pcm = change.pcmBase64 {
            do { try play(pcm) } catch { apply(shared.finished(success: false)) }
        }
    }

    private func play(_ pcm: String) throws {
        guard let data = Data(base64Encoded: pcm), !data.isEmpty, data.count.isMultiple(of: 2),
              let format = AVAudioFormat(standardFormatWithSampleRate: 24_000, channels: 1),
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(data.count / 2)),
              let samples = buffer.floatChannelData?[0] else { throw CocoaError(.fileReadCorruptFile) }
        buffer.frameLength = buffer.frameCapacity
        data.withUnsafeBytes { bytes in
            for (i, sample) in bytes.bindMemory(to: Int16.self).enumerated() {
                samples[i] = Float(Int16(littleEndian: sample)) / 32768
            }
        }
        if engine == nil {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .spokenAudio)
            try session.setActive(true)
            let engine = AVAudioEngine()
            let node = AVAudioPlayerNode()
            self.engine = engine
            self.player = node
            engine.attach(node)
            engine.connect(node, to: engine.mainMixerNode, format: format)
            try engine.start()
        }
        guard let player else { throw CocoaError(.fileReadUnknown) }
        player.scheduleBuffer(buffer, completionCallbackType: .dataPlayedBack) { [weak self, weak player] _ in
            Task { @MainActor in
                guard let self, let player, self.player === player else { return }
                self.apply(self.shared.finished(success: true))
            }
        }
        player.play()
    }
}
