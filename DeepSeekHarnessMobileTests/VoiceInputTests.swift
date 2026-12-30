import XCTest
import SwiftUI
import Combine
import AVFoundation
import DeepSeekHarnessShared
@testable import DeepSeekHarnessMobile

final class VoiceInputTests: XCTestCase {
    func testAudioSystemExceptionBecomesRecoverableErrorAndNextOperationSucceeds() throws {
        XCTAssertThrowsError(try performVoiceAudioOperation {
            NSException(name: .internalInconsistencyException, reason: "模拟路由变化后的 installTap 断言").raise()
        }) { error in
            XCTAssertEqual((error as NSError).domain, "VoiceAudioEngine")
        }
        XCTAssertEqual(try performVoiceAudioOperation { 42 }, 42)
        let original = NSError(domain: "SwiftAudioFailure", code: 7)
        XCTAssertThrowsError(try performVoiceAudioOperation { throw original }) { error in
            XCTAssertEqual((error as NSError).domain, original.domain)
            XCTAssertEqual((error as NSError).code, original.code)
        }
    }

    func testNativeAudioSessionEnablesHapticsForColdCachedAndReopenedPreparation() throws {
        let session = AVAudioSession.sharedInstance()
        let originalPermission = session.allowHapticsAndSystemSoundsDuringRecording
        let recorder = IOSVoiceRecorder()
        defer {
            recorder.release()
            try? session.setAllowHapticsAndSystemSoundsDuringRecording(originalPermission)
        }
        for _ in 0..<2 {
            try session.setAllowHapticsAndSystemSoundsDuringRecording(false)
            try recorder.prepare()
            XCTAssertTrue(session.allowHapticsAndSystemSoundsDuringRecording, "录音会话必须允许三个节点的触感")
            // 其他音频配置改回 false 时，准备缓存也不能跳过系统设置。
            try session.setAllowHapticsAndSystemSoundsDuringRecording(false)
            try recorder.prepare()
            XCTAssertTrue(session.allowHapticsAndSystemSoundsDuringRecording, "复用会话仍需检查录音触感开关")
            recorder.release()
        }
    }

    func testNativeRecorderCanPrewarmColdEngineAndAfterReleaseWithoutRecording() throws {
        let engine = AVAudioEngine()
        let recorder = IOSVoiceRecorder(engine: engine)
        defer { recorder.release() }
        // 真实 AVAudioEngine：替身无法检测未建立 I/O 节点时 prepare 的 NSException。
        for _ in 0..<3 {
            try recorder.prepare()
            try recorder.prepare()
            XCTAssertFalse(engine.isRunning, "预热不得启动音频采集")
            XCTAssertTrue(engine.attachedNodes.contains(engine.inputNode), "必须先建立真实输入节点")
            try recorder.stop(id: "not-recording", discard: false) { _ in XCTFail("未录音时不能交付 PCM") }
            recorder.release()
            XCTAssertFalse(engine.isRunning)
        }
    }

    @MainActor
    func testTextInputNeverPrewarmsAndLeavingVoiceModeReleasesHardware() async throws {
        let (shared, _) = try recordingStore()
        _ = shared.cancel()
        _ = shared.setVoiceMode(enabled: false)
        let prepared = expectation(description: "仅进入语音输入时预热")
        let released = expectation(description: "切回文字时释放")
        let recorder = VoiceModeRecorderSpy(prepared: prepared, released: released)
        let voice = VoiceInputAdapter(shared: shared, recorder: recorder, permissionGranted: { true })
        voice.open(context: "swift-test", draft: "")
        voice.keyboardChanged(true)
        voice.keyboardChanged(false)
        voice.setVoiceMode(true)
        await fulfillment(of: [prepared], timeout: 1)
        voice.setVoiceMode(false)
        voice.keyboardChanged(true)
        await fulfillment(of: [released], timeout: 1)
        XCTAssertEqual(recorder.prepareCount, 1, "文字态进入页面、键盘变化不得激活预热")
        XCTAssertEqual(recorder.startCount, 0, "仅切换到语音输入不得采集音频")
    }

    func testEndOfStreamPreservesBufferedTailSamples() throws {
        let source = try XCTUnwrap(AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 48000, channels: 1, interleaved: false))
        let target = try XCTUnwrap(AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true))
        let converter = try XCTUnwrap(AVAudioConverter(from: source, to: target))
        let input = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: source, frameCapacity: 1024))
        input.frameLength = 1024
        let samples = try XCTUnwrap(input.floatChannelData?[0])
        for index in 0..<1024 { samples[index] = index >= 1000 ? 0.7 : 0 }
        let output = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: target, frameCapacity: 406))
        var supplied = false
        var error: NSError?
        let status = converter.convert(to: output, error: &error) { _, inputStatus in
            if supplied { inputStatus.pointee = .noDataNow; return nil }
            supplied = true
            inputStatus.pointee = .haveData
            return input
        }
        XCTAssertNil(error)
        XCTAssertNotEqual(status, .error)
        let tail = try finishVoicePCMConversion(converter, format: target)
        XCTAssertGreaterThan(tail.count, 0, "仅使用 noDataNow 时末尾仍有未输出的采样")
        XCTAssertTrue(tail.contains { $0 != 0 }, "最后的有声样本必须被排空到提交的 PCM 中")
        let frames = Double(output.frameLength) + Double(tail.count / 2)
        XCTAssertEqual(frames, 1024.0 / 3, accuracy: 1)
        XCTAssertTrue(try finishVoicePCMConversion(converter, format: target).isEmpty)
    }

    func testSpeechSelectionIsDeliveredRawWithoutChatModelDecoding() throws {
        let json = #"{"kind":"speech-state","requestId":"watch","selection":{"providerId":"sensevoice-local","language":"zh"}}"#
        let decoded = try GatewayClient.decodeIncomingFrame(Data(json.utf8))
        XCTAssertNil(decoded.0)
        XCTAssertEqual(decoded.1, json)
        let error = #"{"kind":"error","requestType":"speech-transcribe","requestId":"record","message":"model unavailable"}"#
        XCTAssertEqual(try GatewayClient.decodeIncomingFrame(Data(error.utf8)).1, error)
        let ordinary = try GatewayClient.decodeIncomingFrame(Data(#"{"kind":"pong"}"#.utf8))
        XCTAssertEqual(ordinary.0?.kind, "pong")
        XCTAssertNil(ordinary.1)
    }

    @MainActor
    func testAdapterDoesNotPublishUnchangedSharedSnapshots() {
        let adapter = VoiceInputAdapter()
        var updates = 0
        let observation = adapter.$state.dropFirst().sink { _ in updates += 1 }
        adapter.keyboardChanged(false)
        adapter.keyboardChanged(true)
        adapter.keyboardChanged(true)
        adapter.keyboardChanged(false)
        XCTAssertEqual(updates, 2)
        XCTAssertEqual(adapter.state.hint.key, "voice.hint")
        withExtendedLifetime(observation) {}
    }

    @MainActor
    func testEmptySpeechUsesToastAndAutomaticallyDismissesWithoutEditingDraft() async throws {
        let (shared, token) = try recordingStore()
        _ = shared.release(nowMilliseconds: 1500)
        _ = shared.captureFinished(id: token, pcmBase64: Data(repeating: 0, count: 16000).base64EncodedString(), nowMilliseconds: 1501)
        let adapter = VoiceInputAdapter(shared: shared)
        var draftUpdates = 0
        adapter.onDraftUpdate = { _ in draftUpdates += 1 }
        adapter.accept("""
        {"kind":"speech-transcript","requestId":"\(token)","text":""}
        """)
        XCTAssertEqual(adapter.toastMessage, UiMessage(key: "voice.noSpeech", args: []).localized)
        XCTAssertNil(adapter.state.alertMessage)
        XCTAssertNil(adapter.state.error)
        XCTAssertEqual(draftUpdates, 0)
        XCTAssertFalse(adapter.state.keyboardVisible)
        try await Task.sleep(for: .milliseconds(2150))
        XCTAssertNil(adapter.toastMessage)
    }

    @MainActor
    func testSlowMicrophoneShowsOverlayImmediatelyAndCancellationRemainsResponsive() async throws {
        let shared = SharedVoiceInputStore()
        _ = shared.open(context: "latency", currentDraft: "")
        let opening = shared.connectionChanged(connected: true, supported: true)
        let catalog = try XCTUnwrap(opening.requests.first { $0.requestType == "speech-catalog" }?.correlationId)
        _ = shared.acceptJson(json: """
        {"kind":"speech-catalog","requestId":"\(catalog)","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}
        """)
        let startupFinished = expectation(description: "slow hardware completed")
        let hardwareStopped = expectation(description: "cancelled hardware cleaned up")
        let overlayAppeared = expectation(description: "蒙层不等待麦克风启动即可显示")
        let recorder = SlowVoiceRecorder(startupFinished: startupFinished, stopped: hardwareStopped)
        let voice = VoiceInputAdapter(shared: shared, recorder: recorder, requestPermission: { $0(true) })
        let controller = UIHostingController(rootView: VoiceLatencyHarness(voice: voice, appeared: { overlayAppeared.fulfill() }))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true; voice.leave() }
        controller.view.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(100))
        let began = ProcessInfo.processInfo.systemUptime
        voice.setVoiceMode(true)
        voice.press()
        XCTAssertTrue(voice.state.overlayVisible)
        await fulfillment(of: [overlayAppeared], timeout: 0.15)
        try await Task.sleep(for: .milliseconds(60))
        let elapsed = ProcessInfo.processInfo.systemUptime - began
        XCTAssertLessThan(elapsed, 0.35, "蒙层与主线程不能等待耗时一秒的麦克风启动")
        XCTAssertEqual(voice.state.phase, "starting")
        XCTAssertTrue(voice.state.overlayVisible)
        XCTAssertEqual(voice.state.status?.key, "voice.status.starting")
        XCTAssertFalse(recorder.startedOnMain)
        let image = UIGraphicsImageRenderer(size: window.bounds.size).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
        let attachment = XCTAttachment(image: image)
        attachment.name = "等待硬件启动时立即显示语音蒙层"
        attachment.lifetime = .keepAlways
        add(attachment)
        voice.cancel()
        XCTAssertEqual(voice.state.phase, "idle")
        XCTAssertFalse(voice.state.overlayVisible)
        await fulfillment(of: [startupFinished, hardwareStopped], timeout: 2)
        try await Task.sleep(for: .milliseconds(50))
        XCTAssertEqual(voice.state.phase, "idle", "迟到的启动结果不能恢复已取消的录音")
        XCTAssertTrue(recorder.discarded)
        print("VoiceInputLatency iOS recognizedToResponsiveMain=\(Int(elapsed * 1000))ms simulatedHardwareStartup=1000ms")
    }

    @MainActor
    func testAuthorizedTouchPreCapturesAndShortTapDiscardsAudio() async throws {
        let (shared, _) = try recordingStore()
        _ = shared.cancel()
        let began = expectation(description: "down 已启动硬件，无需等 longpress")
        let stopped = expectation(description: "短按丢弃预采集")
        let recorder = ControlledVoiceRecorder(began: began, stopped: stopped)
        let voice = VoiceInputAdapter(shared: shared, recorder: recorder, permissionGranted: { true }, requestPermission: { _ in XCTFail("已授权不应重复请求权限") })
        voice.touchDown()
        await fulfillment(of: [began], timeout: 0.5)
        XCTAssertEqual(voice.state.phase, "priming")
        XCTAssertFalse(voice.state.overlayVisible)
        recorder.hardwareStarted()
        try await Task.sleep(for: .milliseconds(40))
        XCTAssertFalse(voice.state.overlayVisible)
        voice.touchFinished()
        await fulfillment(of: [stopped], timeout: 0.5)
        XCTAssertTrue(recorder.discarded)
        XCTAssertFalse(voice.state.active)
        recorder.hardwareStarted()
        try await Task.sleep(for: .milliseconds(40))
        XCTAssertFalse(voice.state.overlayVisible)
        voice.leave()
    }

    @MainActor
    func testShortTapCancelsQueuedStartupBeforeWarmupFinishes() async throws {
        let (shared, _) = try recordingStore()
        _ = shared.cancel()
        let preparing = expectation(description: "预热占用硬件串行队列")
        let released = expectation(description: "退出会话已清理预热")
        let recorder = DelayedPreparationVoiceRecorder(preparing: preparing, released: released)
        let voice = VoiceInputAdapter(shared: shared, recorder: recorder, permissionGranted: { true })
        defer { recorder.finishPreparation() }
        voice.open(context: "swift-test", draft: "")
        voice.setVoiceMode(true)
        await fulfillment(of: [preparing], timeout: 0.5)
        voice.touchDown()
        voice.touchFinished()
        recorder.finishPreparation()
        voice.leave()
        await fulfillment(of: [released], timeout: 1)
        XCTAssertEqual(recorder.startCount, 0, "短按已撤销，排队的硬件启动不得在预热结束后执行")
        XCTAssertFalse(voice.state.active)
    }

    @MainActor
    func testRunningCaptureShowsOverlayBeforeFirstConvertedSamplesWithoutSecondStartup() async throws {
        let (shared, _) = try recordingStore()
        _ = shared.cancel()
        let began = expectation(description: "硬件预采集启动")
        let stopped = expectation(description: "测试结束清理采集")
        let recorder = ControlledVoiceRecorder(began: began, stopped: stopped)
        let voice = VoiceInputAdapter(shared: shared, recorder: recorder, permissionGranted: { true })
        voice.touchDown()
        await fulfillment(of: [began], timeout: 0.5)
        recorder.hardwareStarted()
        try await Task.sleep(for: .milliseconds(40))
        voice.setVoiceMode(true)
        voice.press()
        XCTAssertEqual(voice.state.phase, "recording")
        XCTAssertTrue(voice.state.overlayVisible)
        XCTAssertFalse(voice.state.waveformActive, "没有音量回调也能显示正在运行的录音蒙层")
        XCTAssertEqual(recorder.startCount, 1)
        voice.cancel()
        await fulfillment(of: [stopped], timeout: 0.5)
        voice.leave()
    }

    @MainActor
    func testReleaseRemovesOverlayBeforeTranscriptArrives() async throws {
        let (shared, token) = try recordingStore()
        let voice = VoiceInputAdapter(shared: shared)
        var draft = "原草稿"
        voice.onDraftUpdate = { draft = $0 }
        let appeared = expectation(description: "录音蒙层显示")
        let disappeared = expectation(description: "抬手后蒙层退出，转写仍在后台")
        let controller = UIHostingController(rootView: VoiceLatencyHarness(voice: voice,
            appeared: { appeared.fulfill() }, disappeared: { disappeared.fulfill() }))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true; voice.leave() }
        await fulfillment(of: [appeared], timeout: 0.5)
        voice.release()
        XCTAssertTrue(voice.state.active)
        XCTAssertFalse(voice.state.overlayVisible)
        XCTAssertNil(voice.state.status)
        await fulfillment(of: [disappeared], timeout: 0.7)
        _ = shared.captureFinished(id: token, pcmBase64: Data(repeating: 0, count: 16000).base64EncodedString(), nowMilliseconds: 1700)
        voice.draftChanged("原草稿")
        XCTAssertEqual(voice.state.phase, "transcribing")
        XCTAssertFalse(voice.state.overlayVisible)
        XCTAssertNil(voice.state.status)
        voice.accept("""
        {"kind":"speech-transcript","requestId":"\(token)","text":"后台回填文字"}
        """)
        XCTAssertEqual(draft, "原草稿\n后台回填文字")
        XCTAssertFalse(voice.state.active)
        XCTAssertFalse(voice.state.keyboardVisible)
    }

    @MainActor
    func testReleaseDeliversCompleteAudioOnControlChannel() async throws {
        let (shared, token) = try recordingStore()
        let pcm = Data(repeating: 0x42, count: 32000) + Data(count: 9600)
        let voice = VoiceInputAdapter(shared: shared, recorder: SpeechSampleRecorder(data: pcm))
        let gateway = GatewayClient()
        let sent = expectation(description: "整段录音只发送一次")
        sent.assertForOverFulfill = true
        var payload = ""
        gateway.installConnectedTransportForTesting { payload = $0; sent.fulfill() }
        gateway.requestDecorator = { _ in XCTFail("语音无需工作区修饰"); return nil }
        voice.bind(gateway)
        let now = Int64(ProcessInfo.processInfo.systemUptime * 1000)
        for offset in [250, 200, 150, 100, 50, 0] {
            _ = shared.level(id: token, rms: 0, nowMilliseconds: now - Int64(offset))
        }
        voice.release()
        await fulfillment(of: [sent], timeout: 3)
        let request = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(payload.utf8)) as? [String: String])
        XCTAssertEqual(request["requestId"], token)
        XCTAssertEqual(request["type"], "speech-transcribe")
        let wav = try XCTUnwrap(Data(base64Encoded: request["audioBase64"] ?? ""))
        XCTAssertEqual(Data(wav.dropFirst(6444).dropLast(16000)), pcm)
        voice.accept(#"{"kind":"speech-transcript","requestId":"\#(token)","text":"测试"}"#)
        XCTAssertFalse(voice.state.active)
        voice.leave()
    }

    @MainActor
    func testVoiceReleaseBenchmark() async throws {
        for seconds in [1, 10, 60, 119] {
            let pcm = Data(repeating: 0x42, count: seconds * 32000) + Data(count: 9600)
            for _ in 0..<5 {
                let (shared, token) = try recordingStore()
                let now = Int64(1302 + seconds * 1000)
                _ = shared.level(id: token, rms: 0.5, nowMilliseconds: now - 300)
                for offset in [250, 200, 150, 100, 50, 0] {
                    _ = shared.level(id: token, rms: 0, nowMilliseconds: now - Int64(offset))
                }
                let release = shared.release(nowMilliseconds: now)
                let stop = try XCTUnwrap(release.effects.first { $0.action == "stop" })
                XCTAssertEqual(stop.delayMilliseconds, 0)
                let plan = try XCTUnwrap(shared.transcriptionPlan(id: token, preview: false))
                let begin = ProcessInfo.processInfo.systemUptime
                let (prepared, payload) = await Task.detached(priority: .userInitiated) {
                    let prepared = IosVoiceAudio.shared.prepare(plan: plan, pcm: pcm)
                    return (prepared, prepared.request?.payload ?? "")
                }.value
                let commit = ProcessInfo.processInfo.systemUptime
                let result = shared.transcriptionReady(prepared: prepared, nowMilliseconds: now)
                XCTAssertEqual(result.requests.first?.correlationId, token)
                let end = ProcessInfo.processInfo.systemUptime
                print("BENCH seconds=\(seconds) tail=\(stop.delayMilliseconds) total=\((end-begin)*1000) main=\((end-commit)*1000) bytes=\(payload.utf8.count)")
                XCTAssertGreaterThan(payload.utf8.count, pcm.count)
            }
        }
    }

    private func recordingStore() throws -> (SharedVoiceInputStore, String) {
        let shared = SharedVoiceInputStore()
        _ = shared.open(context: "swift-test", currentDraft: "原草稿")
        let opening = shared.connectionChanged(connected: true, supported: true)
        let catalog = try XCTUnwrap(opening.requests.first { $0.requestType == "speech-catalog" }?.correlationId)
        _ = shared.acceptJson(json: """
        {"kind":"speech-catalog","requestId":"\(catalog)","available":true,"selection":{"providerId":"p","language":"zh"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}
        """)
        _ = shared.setVoiceMode(enabled: true)
        let token = try XCTUnwrap(shared.press(nowMilliseconds: 1000).effects.first { $0.action == "permission" }?.recordingId)
        _ = shared.permissionResult(id: token, granted: true, nowMilliseconds: 1001)
        _ = shared.captureStarted(id: token, nowMilliseconds: 1002)
        return (shared, token)
    }

    func testOnlyLimitToastDisplaysRecordingDuration() throws {
        let (shared, _) = try recordingStore()
        let recording = shared.tick(nowMilliseconds: 121001)
        XCTAssertEqual(recording.snapshot.status?.key, "voice.status.recording")
        XCTAssertFalse(recording.effects.contains { $0.action == "showToast" })
        let stopped = shared.tick(nowMilliseconds: 121002)
        let toast = try XCTUnwrap(stopped.effects.first { $0.action == "showToast" }?.message)
        XCTAssertTrue(toast.localized.contains("2:00"))
        XCTAssertFalse(stopped.snapshot.overlayVisible)
    }

    func testKotlinNativeTransitionFillsDraftWithoutAgentRequest() throws {
        let (shared, token) = try recordingStore()
        _ = shared.release(nowMilliseconds: 1500)
        let audio = Data(repeating: 0, count: 16000).base64EncodedString()
        let transition = shared.captureFinished(id: token, pcmBase64: audio, nowMilliseconds: 1501)
        XCTAssertEqual(transition.requests.first?.requestType, "speech-transcribe")
        let result = shared.acceptJson(json: """
        {"kind":"speech-transcript","requestId":"\(token)","text":"构建一个应用"}
        """)
        XCTAssertEqual(result.draftUpdate, "原草稿\n构建一个应用")
        XCTAssertEqual(result.snapshot.phase, "idle")
        XCTAssertTrue(result.requests.isEmpty)
    }

    @MainActor
    func testParticleOverlayRendersSpeechSilenceAndCancellation() throws {
        let (shared, token) = try recordingStore()
        let silent = shared.snapshot()
        for index in 0..<50 { _ = shared.level(id: token, rms: Float(0.01 + Double(index % 9) * 0.006), nowMilliseconds: Int64(2640 + index * 40)) }
        _ = shared.tick(nowMilliseconds: 4600)
        let speaking = shared.snapshot()
        _ = shared.pointerMoved(verticalDistance: -100)
        let cancellation = shared.snapshot()
        _ = shared.pointerMoved(verticalDistance: 0)
        for index in 0..<60 { _ = shared.level(id: token, rms: 0, nowMilliseconds: Int64(4640 + index * 40)) }
        let paused = shared.snapshot()
        XCTAssertTrue(paused.waveformActive)
        for scheme in [ColorScheme.light, .dark] {
            let theme = scheme == .dark ? "dark" : "light"
            for (name, snapshot) in [("speaking", speaking), ("cancel", cancellation), ("silent", silent), ("paused", paused)] {
                let renderer = ImageRenderer(content: VoiceRipplePanel(state: snapshot)
                    .frame(width: 390, height: 844 * VoiceInputInteraction.shared.OVERLAY_HEIGHT_FRACTION)
                    .background(scheme == .dark ? Color.black : Color.white)
                    .environment(\.colorScheme, scheme))
                renderer.scale = 3
                let image = try XCTUnwrap(renderer.uiImage)
                XCTAssertEqual(image.size.height, 844 * VoiceInputInteraction.shared.OVERLAY_HEIGHT_FRACTION, accuracy: 1 / renderer.scale)
                let attachment = XCTAttachment(image: image)
                attachment.name = "voice-theme-\(theme)-\(name)"
                attachment.lifetime = .keepAlways
                add(attachment)
            }
            // 用实际文字背景展示白色外晕如何淡化重叠内容；单色背景无法体现这层效果。
            let underlayRenderer = ImageRenderer(content: ZStack {
                (scheme == .dark ? Color.black : Color.white)
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(0..<11, id: \.self) { _ in
                        Text("会话内容与柔和的椭圆外晕自然衔接")
                            .font(.system(size: 16))
                    }
                }
                .foregroundStyle(scheme == .dark ? Color.white : Color.black)
                VoiceRipplePanel(state: silent)
            }
            .frame(width: 390, height: 844 * VoiceInputInteraction.shared.OVERLAY_HEIGHT_FRACTION)
            .environment(\.colorScheme, scheme))
            underlayRenderer.scale = 3
            let underlayImage = try XCTUnwrap(underlayRenderer.uiImage)
            let underlayAttachment = XCTAttachment(image: underlayImage)
            underlayAttachment.name = "voice-halo-\(theme)-underlay"
            underlayAttachment.lifetime = .keepAlways
            add(underlayAttachment)
        }
    }

    @MainActor
    func testVoiceGlassGrowsAndKeepsTranscriptWhileHolding() async throws {
        let (shared, token) = try recordingStore()
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let controller = UIHostingController(rootView: AnyView(EmptyView()))
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        func capture(_ name: String) {
            let image = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
                window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
            }
            let attachment = XCTAttachment(image: image)
            attachment.name = "voice-glass-\(name)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        let portrait = scene.traitCollection.userInterfaceIdiom == .pad
            ? CGSize(width: 834, height: 1194) : CGSize(width: 390, height: 844)
        for (index, sample) in ["你可以听到。", "你可以听到我说话吗？我想说。",
            "你能听见我说话吗？" + String(repeating: "开会时请带上之前讨论过的资料。", count: 12) + "最后一行",
            "你能听见我说话吗？我想说，我真的很喜欢你。"].enumerated() {
            let now = Int64([2500, 7100, 13100, 14600][index])
            _ = shared.level(id: token, rms: 0.1, nowMilliseconds: now)
            let read = try XCTUnwrap(shared.tick(nowMilliseconds: now).effects.first)
            let bytes = [48000, 192000, 384000, 432000][index]
            XCTAssertGreaterThanOrEqual(Int(read.previewBytes), bytes)
            let pcm = Data(repeating: 1, count: bytes).base64EncodedString()
            let request = try XCTUnwrap(shared.previewCaptured(id: token, pcmBase64: pcm).requests.first?.correlationId)
            _ = shared.acceptJson(json: """
            {"kind":"speech-transcript","requestId":"\(request)","text":"\(sample)"}
            """)
            if index == 3 { _ = shared.drag(horizontal: 0, vertical: -90) }
            let state = shared.snapshot()
            XCTAssertEqual(state.liveTranscript, sample)
            let size = index == 3 ? CGSize(width: portrait.height, height: portrait.width) : portrait
            window.frame = CGRect(origin: .zero, size: size)
            controller.view.frame = window.bounds
            controller.rootView = AnyView(ZStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 16) {
                    ForEach(0..<16, id: \.self) { i in
                        Text(verbatim: "第 \(i + 1) 条消息，会议时间已经确认。")
                            .padding(9).background(Color.blue.opacity(0.12), in: Capsule())
                    }
                }.frame(width: size.width, height: size.height).clipped()
                VoiceTranscriptBackdrop(state: state)
                VoiceRipplePanel(state: state).frame(height: size.height * 0.4)
            }.frame(width: size.width, height: size.height).ignoresSafeArea().dynamicTypeSize(.accessibility3))
            controller.view.layoutIfNeeded()
            if index < 3 {
                try await Task.sleep(for: .milliseconds(index == 0 ? 220 : 110))
                capture("during-\(index)")
            }
            try await Task.sleep(for: .milliseconds(index == 2 ? 9800 : 900))
            capture("\(index)")
        }
        XCTAssertTrue(shared.release(nowMilliseconds: 14700).snapshot.liveTranscript.isEmpty)
    }

    @MainActor
    func testUnchangedFocusMirrorCannotDismissNativeEditingBeforeSwiftUICommits() async throws {
        var committedFocus = false
        var pendingFocus: Bool?
        let representation = SlashCommandTextView(text: .constant("转写内容"), presentation: nil,
            placeholder: "", isFocused: Binding(get: { committedFocus }, set: { pendingFocus = $0 }))
        let coordinator = representation.makeCoordinator()
        let controller = UIViewController()
        let editor = CommandTextView(frame: CGRect(x: 20, y: 80, width: 330, height: 100))
        editor.delegate = coordinator
        controller.view.addSubview(editor)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        coordinator.synchronizeFocus(editor)
        XCTAssertTrue(editor.becomeFirstResponder())
        XCTAssertEqual(pendingFocus, true)
        // 原生短按已聚焦，Binding 的新值尚未进入 SwiftUI 下一帧。
        coordinator.synchronizeFocus(editor)
        try await Task.sleep(for: .milliseconds(40))
        XCTAssertTrue(editor.isFirstResponder, "普通刷新不能把上一帧的 false 当作主动失焦")
        committedFocus = true
        coordinator.synchronizeFocus(editor)
        try await Task.sleep(for: .milliseconds(40))
        XCTAssertTrue(editor.isFirstResponder)
        committedFocus = false
        coordinator.synchronizeFocus(editor)
        try await Task.sleep(for: .milliseconds(40))
        XCTAssertFalse(editor.isFirstResponder, "明确的收起输入操作仍须生效")
    }

    @MainActor
    func testComposerSeparatesNativeTextEditingFromHoldToSpeak() async throws {
        let voice = VoiceInputAdapter()
        let fixture = VoiceEditorFixture(voice: voice)
        fixture.draft = ""
        let controller = UIHostingController(rootView: VoiceEditorHarness(fixture: fixture))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 180)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true; voice.leave() }
        controller.view.frame = window.bounds
        controller.view.layoutIfNeeded()
        let editor = try XCTUnwrap(voiceTextView(in: controller.view))
        XCTAssertFalse((editor.gestureRecognizers ?? []).contains { $0 is VoiceHoldGestureRecognizer })
        voice.touchDown()
        voice.press()
        XCTAssertFalse(voice.state.active, "文字态不能启动录音")
        voice.setVoiceMode(true)
        try await Task.sleep(for: .milliseconds(100))
        controller.view.layoutIfNeeded()
        XCTAssertNil(voiceTextView(in: controller.view))
        func holdLabel(in view: UIView) -> UILabel? {
            if let label = view as? UILabel, label.accessibilityIdentifier == "composer-voice-hold" { return label }
            return view.subviews.lazy.compactMap { holdLabel(in: $0) }.first
        }
        let label = try XCTUnwrap(holdLabel(in: controller.view))
        XCTAssertEqual(label.text, String(localized: "按住说话"))
        let gesture = try XCTUnwrap(label.gestureRecognizers?.compactMap { $0 as? VoiceHoldGestureRecognizer }.first)
        XCTAssertEqual(gesture.minimumPressDuration, Double(VoiceInputInteraction.shared.LONG_PRESS_MILLISECONDS) / 1000)
        XCTAssertFalse(voice.state.active, "切换输入方式不能直接录音")
        let image = UIGraphicsImageRenderer(size: window.bounds.size).image { context in
            controller.view.layer.render(in: context.cgContext)
        }
        let attachment = XCTAttachment(image: image)
        attachment.name = "voice-mode-input"
        attachment.lifetime = .keepAlways
        add(attachment)
        voice.setVoiceMode(false)
        try await Task.sleep(for: .milliseconds(100))
        controller.view.layoutIfNeeded()
        XCTAssertNotNil(voiceTextView(in: controller.view))
    }

    @MainActor
    func testConversationVoiceModeKeepsComposerCompactAcrossWindowSizes() async throws {
        // 也需在 iPhone 真机执行：此用例可复现输入卡片泛型过深造成的主线程栈溢出，
        // 只跑模拟器可能漏掉首次进入会话时的崩溃。
        let suiteName = "VoiceComposerLayout.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }
        let preferences = UserDefaultsAppPreferences(userDefaults: defaults)
        preferences.automaticallyConnect = false
        let session = SessionSummary(id: "voice-layout-session", title: "语音输入布局回归",
            lastActivity: Date(timeIntervalSince1970: 1), isRunning: false, hasUnread: false)
        preferences.saveSessions([session])
        let voice = VoiceInputAdapter()
        let appStore = AppStore(preferences: preferences, gatewayLocalID: suiteName, voiceInput: voice)
        defer { appStore.deactivateGateway() }
        let prepared = await appStore.prepareConversation(for: session)
        XCTAssertTrue(prepared)
        let controller = UIHostingController(rootView: ConversationView(activeView: .constant(0)).environmentObject(appStore))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        for size in [CGSize(width: 390, height: 844), CGSize(width: 844, height: 390), CGSize(width: 834, height: 1210), CGSize(width: 1210, height: 834)] {
            voice.setVoiceMode(false)
            window.frame = CGRect(origin: .zero, size: size)
            controller.view.frame = window.bounds
            controller.view.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(180))
            let editor = try XCTUnwrap(voiceTextView(in: controller.view))
            let textRect = editor.convert(editor.bounds, to: window)
            voice.setVoiceMode(true)
            try await Task.sleep(for: .milliseconds(180))
            controller.view.layoutIfNeeded()
            let hold = try XCTUnwrap(voiceHoldLabel(in: controller.view))
            let voiceRect = hold.convert(hold.bounds, to: window)
            let expectedHeight = max(38, ceil(hold.font.lineHeight))
            // 文本框按首行顶部定位；语音标签按整行中心定位。
            let lineHeight = ceil(UIFont.appPreferredFont(forTextStyle: .body).lineHeight)
            XCTAssertEqual(voiceRect.midY, textRect.minY + lineHeight / 2, accuracy: 1,
                "按住说话应对齐两侧按钮中心：\(size)")
            XCTAssertEqual(voiceRect.height, expectedHeight, accuracy: 1,
                "语音区必须按内容测量高度，不能占满会话页面：\(size)")
            XCTAssertGreaterThan(voiceRect.width, size.width * 0.5, "整行应可按住说话")
            XCTAssertEqual(voiceRect.midY, textRect.midY, accuracy: 12,
                "切换后输入区应保持在底部，不能推高输入卡片：\(size)")
            if size.width == 390 {
                let image = UIGraphicsImageRenderer(size: window.bounds.size).image { _ in
                    window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
                }
                let attachment = XCTAttachment(image: image)
                attachment.name = "voice-mode-full-conversation-compact"
                attachment.lifetime = .keepAlways
                add(attachment)
            }
            voice.setVoiceMode(false)
            try await Task.sleep(for: .milliseconds(100))
            XCTAssertNotNil(voiceTextView(in: controller.view))
        }
    }

    @MainActor
    func testConversationPageKeepsTranscriptEditableAfterLateKeyboardHide() async throws {
        let suiteName = "VoiceConversationFocus.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }
        let preferences = UserDefaultsAppPreferences(userDefaults: defaults)
        preferences.automaticallyConnect = false
        let session = SessionSummary(id: "voice-focus-session", title: "语音焦点回归",
            lastActivity: Date(timeIntervalSince1970: 1), isRunning: false, hasUnread: false)
        preferences.saveSessions([session])
        let shared = SharedVoiceInputStore()
        let voice = VoiceInputAdapter(shared: shared)
        let appStore = AppStore(preferences: preferences, gatewayLocalID: suiteName, voiceInput: voice)
        defer { appStore.deactivateGateway() }
        let prepared = await appStore.prepareConversation(for: session)
        XCTAssertTrue(prepared)
        let controller = UIHostingController(rootView: ConversationView(activeView: .constant(0)).environmentObject(appStore))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        controller.view.frame = window.bounds
        controller.view.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(150))
        // 真实页面和回调，不开启硬件、不连接远端；共享状态机产生合法的转写请求 ID。
        _ = shared.open(context: session.id, currentDraft: "")
        let opening = shared.connectionChanged(connected: true, supported: true)
        let catalogID = try XCTUnwrap(opening.requests.first { $0.requestType == "speech-catalog" }?.correlationId)
        _ = shared.acceptJson(json: """
        {"kind":"speech-catalog","requestId":"\(catalogID)","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}
        """)
        _ = shared.setVoiceMode(enabled: true)
        let token = try XCTUnwrap(shared.press(nowMilliseconds: 1000).effects.first { $0.action == "permission" }?.recordingId)
        _ = shared.permissionResult(id: token, granted: true, nowMilliseconds: 1001)
        _ = shared.captureStarted(id: token, nowMilliseconds: 1002)
        _ = shared.level(id: token, rms: 0.1, nowMilliseconds: 2400)
        _ = shared.tick(nowMilliseconds: 2400)
        let preview = shared.previewCaptured(id: token, pcmBase64: Data(repeating: 1, count: 48000).base64EncodedString())
        let request = try XCTUnwrap(preview.requests.first?.correlationId)
        let sample = String(repeating: "这里是录音过程中刚刚识别出来的文字。", count: 5)
        voice.accept("""
        {"kind":"speech-transcript","requestId":"\(request)","text":"\(sample)"}
        """)
        XCTAssertEqual(voice.state.liveTranscript, sample)
        for (width, height) in [(390, 844), (844, 390), (834, 1194), (1194, 834)] {
            window.frame = CGRect(x: 0, y: 0, width: width, height: height)
            controller.view.frame = window.bounds
            controller.view.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(width == 390 ? 600 : 200))
            let image = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
                window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
            }
            let attachment = XCTAttachment(image: image)
            attachment.name = "voice-live-\(width)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        controller.view.frame = window.bounds
        controller.view.layoutIfNeeded()
        voice.move(horizontal: -90, vertical: 0)
        XCTAssertTrue(voice.state.editArmed)
        _ = shared.release(nowMilliseconds: 2500)
        _ = shared.captureFinished(id: token, pcmBase64: Data(repeating: 0, count: 48000).base64EncodedString(), nowMilliseconds: 2501)
        voice.draftChanged("")
        try await Task.sleep(for: .milliseconds(30))
        voice.accept("""
        {"kind":"speech-transcript","requestId":"\(token)","text":"语音转写内容"}
        """)
        for _ in 0..<40 {
            if voiceTextView(in: controller.view)?.isFirstResponder == true && voice.state.keyboardVisible { break }
            try await Task.sleep(for: .milliseconds(25))
        }
        let editor = try XCTUnwrap(voiceTextView(in: controller.view))
        XCTAssertEqual(editor.text, "语音转写内容")
        XCTAssertTrue(editor.isFirstResponder, "侧滑松手后应直接编辑转写草稿")
        XCTAssertTrue(voice.state.keyboardVisible)
        try await Task.sleep(for: .milliseconds(80))
        XCTAssertTrue(editor.isFirstResponder)
        // 前一轮键盘收起回调晚于新编辑会话；它不能成为新的失焦请求。
        NotificationCenter.default.post(name: UIResponder.keyboardDidHideNotification, object: nil,
            userInfo: [UIResponder.keyboardFrameEndUserInfoKey: NSValue(cgRect: CGRect(x: 0, y: 844, width: 390, height: 0))])
        try await Task.sleep(for: .milliseconds(80))
        XCTAssertTrue(editor.isFirstResponder, "迟到的隐藏通知不能夺走转写编辑焦点")
        editor.selectedRange = NSRange(location: (editor.text as NSString).length, length: 0)
        editor.insertText("修改")
        try await Task.sleep(for: .milliseconds(80))
        XCTAssertEqual(editor.text, "语音转写内容修改")
        XCTAssertTrue(editor.isFirstResponder)
        // 正常结束编辑仍应生效，重新短按聚焦后继续修改。
        window.endEditing(true)
        try await Task.sleep(for: .milliseconds(40))
        XCTAssertFalse(editor.isFirstResponder)
        XCTAssertTrue(editor.becomeFirstResponder())
        try await Task.sleep(for: .milliseconds(80))
        editor.insertText("继续")
        XCTAssertTrue(editor.isFirstResponder)
        XCTAssertTrue(editor.text.hasSuffix("继续"))
    }

    @MainActor
    func testTranscriptReturnsToNativeEditorAndAllowsMarkedTextEditing() async throws {
        let (shared, token) = try recordingStore()
        _ = shared.release(nowMilliseconds: 1500)
        _ = shared.captureFinished(id: token, pcmBase64: Data(repeating: 0, count: 16000).base64EncodedString(), nowMilliseconds: 1501)
        let voice = VoiceInputAdapter(shared: shared)
        let fixture = VoiceEditorFixture(voice: voice)
        let controller = UIHostingController(rootView: VoiceEditorHarness(fixture: fixture))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        controller.view.frame = window.bounds
        controller.view.layoutIfNeeded()
        XCTAssertNil(voiceTextView(in: controller.view))
        voice.accept("""
        {"kind":"speech-transcript","requestId":"\(token)","text":"语音文字"}
        """)
        try await Task.sleep(for: .milliseconds(100))
        controller.view.layoutIfNeeded()
        let editor = try XCTUnwrap(voiceTextView(in: controller.view))
        XCTAssertFalse(voice.state.voiceMode)
        XCTAssertFalse(editor.isFirstResponder, "回填后等待用户点选，不请求焦点")
        XCTAssertFalse(fixture.focused)
        XCTAssertEqual(editor.text, "原草稿\n语音文字")
        XCTAssertTrue(editor.becomeFirstResponder())
        try await Task.sleep(for: .milliseconds(80))
        XCTAssertTrue(editor.isFirstResponder)
        editor.selectedRange = NSRange(location: (editor.text as NSString).length, length: 0)
        editor.setMarkedText("xiugai", selectedRange: NSRange(location: 6, length: 0))
        XCTAssertNotNil(editor.markedTextRange)
        editor.unmarkText()
        editor.insertText("修改")
        XCTAssertTrue(editor.text.hasSuffix("xiugai修改"))
        XCTAssertTrue(editor.isFirstResponder)
    }
}

@MainActor
private final class VoiceEditorFixture: ObservableObject {
    let voice: VoiceInputAdapter
    @Published var draft = "原草稿"
    @Published var focused = false
    init(voice: VoiceInputAdapter) {
        self.voice = voice
        voice.onDraftUpdate = { [weak self] in self?.draft = $0 }
    }
}

private struct VoiceEditorHarness: View {
    @ObservedObject var fixture: VoiceEditorFixture
    @ObservedObject var voice: VoiceInputAdapter
    init(fixture: VoiceEditorFixture) {
        self.fixture = fixture
        self.voice = fixture.voice
    }
    var body: some View {
        VoiceComposerTextInput(text: $fixture.draft, isFocused: $fixture.focused, presentation: nil,
            state: voice.state, voice: voice)
            .frame(width: 350, height: 120)
    }
}

@MainActor
private func voiceHoldLabel(in view: UIView) -> UILabel? {
    if let label = view as? UILabel, label.accessibilityIdentifier == "composer-voice-hold" { return label }
    return view.subviews.lazy.compactMap { voiceHoldLabel(in: $0) }.first
}

@MainActor
private func voiceTextView(in view: UIView) -> UITextView? {
    if let editor = view as? UITextView { return editor }
    return view.subviews.lazy.compactMap { voiceTextView(in: $0) }.first
}


private struct VoiceLatencyHarness: View {
    @ObservedObject var voice: VoiceInputAdapter
    let appeared: () -> Void
    var disappeared: () -> Void = {}
    var body: some View {
        ZStack(alignment: .bottom) {
            Color.white
            if voice.state.overlayVisible {
                VoiceRipplePanel(state: voice.state)
                    .frame(height: 844 * VoiceInputInteraction.shared.OVERLAY_HEIGHT_FRACTION)
                    .transition(voiceOverlayTransition())
                    .onAppear(perform: appeared)
                    .onDisappear(perform: disappeared)
            }
        }
        .animation(voiceOverlayAnimation(active: voice.state.overlayVisible), value: voice.state.overlayVisible)
    }
}

/// 故意模拟一秒的同步硬件调用，用于发现主线程阻塞和启动期间取消的竞态。
private final class SlowVoiceRecorder: VoiceAudioCapturing, @unchecked Sendable {
    private let lock = NSLock()
    private var token: String?
    private var mainThread = false
    private var didDiscard = false
    private let startupFinished: XCTestExpectation
    private let stopped: XCTestExpectation
    init(startupFinished: XCTestExpectation, stopped: XCTestExpectation) {
        self.startupFinished = startupFinished
        self.stopped = stopped
    }
    var startedOnMain: Bool { lock.lock(); defer { lock.unlock() }; return mainThread }
    var discarded: Bool { lock.lock(); defer { lock.unlock() }; return didDiscard }
    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws {
        lock.lock(); token = id; mainThread = Thread.isMainThread; lock.unlock()
        Thread.sleep(forTimeInterval: 1)
        startupFinished.fulfill()
        ready()
    }
    func stop(id: String, discard: Bool, deliver: (Data) -> Void) {
        lock.lock()
        guard token == id else { lock.unlock(); return }
        token = nil; didDiscard = discard
        lock.unlock()
        stopped.fulfill()
        if !discard { deliver(Data(repeating: 0, count: 16000)) }
    }
}


/// 已授权的可控采集器：首批 PCM 就绪由测试单独触发。
private final class ControlledVoiceRecorder: VoiceAudioCapturing, @unchecked Sendable {
    private let lock = NSLock()
    private var ready: (@Sendable () -> Void)?
    private var level: (@Sendable (Float) -> Void)?
    private var token: String?
    private var starts = 0
    private var didDiscard = false
    let began: XCTestExpectation
    let stopped: XCTestExpectation
    init(began: XCTestExpectation, stopped: XCTestExpectation) { self.began = began; self.stopped = stopped }
    var startCount: Int { lock.lock(); defer { lock.unlock() }; return starts }
    var discarded: Bool { lock.lock(); defer { lock.unlock() }; return didDiscard }
    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws {
        lock.lock(); self.ready = ready; self.level = level; token = id; starts += 1; lock.unlock()
        began.fulfill()
    }
    func hardwareStarted() {
        lock.lock(); let ready = ready; lock.unlock()
        ready?()
    }
    func stop(id: String, discard: Bool, deliver: (Data) -> Void) {
        lock.lock()
        guard token == id else { lock.unlock(); return }
        token = nil; didDiscard = discard; lock.unlock()
        stopped.fulfill()
    }
}


private final class DelayedPreparationVoiceRecorder: VoiceAudioCapturing, @unchecked Sendable {
    private let gate = DispatchSemaphore(value: 0)
    private let lock = NSLock()
    private var starts = 0
    private let preparing: XCTestExpectation
    private let released: XCTestExpectation
    init(preparing: XCTestExpectation, released: XCTestExpectation) {
        self.preparing = preparing; self.released = released
    }
    var startCount: Int { lock.lock(); defer { lock.unlock() }; return starts }
    func finishPreparation() { gate.signal() }
    func prepare() throws { preparing.fulfill(); _ = gate.wait(timeout: .now() + 2) }
    func release() { released.fulfill() }
    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws {
        lock.lock(); starts += 1; lock.unlock(); ready()
    }
    func stop(id: String, discard: Bool, deliver: (Data) -> Void) {}
}

private final class VoiceModeRecorderSpy: VoiceAudioCapturing, @unchecked Sendable {
    private let lock = NSLock()
    private var preparations = 0
    private var starts = 0
    private let prepared: XCTestExpectation
    private let released: XCTestExpectation
    init(prepared: XCTestExpectation, released: XCTestExpectation) {
        self.prepared = prepared
        self.released = released
    }
    var prepareCount: Int { lock.lock(); defer { lock.unlock() }; return preparations }
    var startCount: Int { lock.lock(); defer { lock.unlock() }; return starts }
    func prepare() throws {
        lock.lock(); preparations += 1; lock.unlock()
        prepared.fulfill()
    }
    func release() { released.fulfill() }
    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void, failure: @escaping @Sendable () -> Void) throws {
        lock.lock(); starts += 1; lock.unlock()
    }
    func stop(id: String, discard: Bool, deliver: (Data) -> Void) {}
}

/// 仅使用模拟器私有缓存中的一次性配对码和固定语音样本。凭据保存在测试内存中。
final class SpeechGatewayTests: XCTestCase {
    /// 仅在明确放入语音样本时连接已有测试主机。使用真实计时器和协议，不打开麦克风。
    @MainActor
    func testStoredGatewayLivePreviewAndSideSwipe() async throws {
        let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        let sample = cache.appendingPathComponent("speech-preview-qa.pcm")
        try XCTSkipUnless(FileManager.default.fileExists(atPath: sample.path))
        let recorder = SpeechSampleRecorder(data: try Data(contentsOf: sample))
        try FileManager.default.removeItem(at: sample)
        let data = try XCTUnwrap(UserDefaults.standard.data(forKey: "gateway.profiles.v1"))
        let profiles = try JSONDecoder().decode([DeepSeekHarnessMobile.GatewayProfile].self, from: data)
        let active = UserDefaults.standard.string(forKey: "gateway.activeID")
        let profile = try XCTUnwrap(profiles.first { $0.id == active })
        let gateway = GatewayClient()
        gateway.credentialID = profile.id
        gateway.expectedGatewayID = profile.gatewayId
        gateway.trustedEndpoints = profile.endpoints
        gateway.selectedConnectionMethod = profile.selectedConnectionMethod
        let voice = VoiceInputAdapter(recorder: recorder, permissionGranted: { true }, requestPermission: { $0(true) })
        voice.bind(gateway)
        var draft = ""
        var focused = false
        voice.onDraftUpdate = { draft = $0 }
        voice.onFocusEditor = { focused = true }
        voice.onSubmitTranscript = { _, _, _ in XCTFail("侧滑不得发送") }
        gateway.onFrame = { frame in
            if frame.kind == "hello" { voice.hello(frame.capabilities ?? []) }
        }
        defer { voice.leave(); gateway.disconnect() }
        voice.open(context: "speech-preview-qa", draft: "")
        gateway.connect(to: profile.startupEndpoint)
        try await waitFor { voice.state.ready }
        voice.setVoiceMode(true)
        voice.press()
        try await waitFor { voice.state.liveTranscript.contains("语音测试") }
        if recorder.data.count > 192000 {
            try await waitFor { voice.state.liveTranscript.contains("喜欢") }
            for phrase in ["语音测试", "我想说", "喜欢"] {
                XCTAssertEqual(voice.state.liveTranscript.components(separatedBy: phrase).count, 2)
            }
        }
        XCTAssertTrue(draft.isEmpty)
        voice.move(horizontal: 90, vertical: 0)
        voice.release()
        try await waitFor { !voice.state.active }
        XCTAssertTrue(focused)
        XCTAssertTrue(draft.contains("语音测试"))
        if recorder.data.count > 192000 { XCTAssertTrue(draft.contains("喜欢")) }
        XCTAssertTrue(voice.state.liveTranscript.isEmpty)
    }

    @MainActor
    func testPairedCloudTranscriptionAndPlayback() async throws {
        let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        let code = cache.appendingPathComponent("speech-qa-pair")
        let pcm = cache.appendingPathComponent("speech-qa.pcm")
        try XCTSkipUnless(FileManager.default.fileExists(atPath: code.path) && FileManager.default.fileExists(atPath: pcm.path))
        let payload = try PairingPayloadParser.parse(String(contentsOf: code, encoding: .utf8))
        let recorder = SpeechSampleRecorder(data: try Data(contentsOf: pcm))
        try FileManager.default.removeItem(at: code)
        try FileManager.default.removeItem(at: pcm)
        let gateway = GatewayClient(credentials: SpeechTestCredentials(), prepareTunnel: { _ in true }, tunnelForwarder: { _ in nil })
        let voice = VoiceInputAdapter(recorder: recorder, permissionGranted: { true }, requestPermission: { $0(true) })
        voice.bind(gateway)
        var draft = ""
        voice.onDraftUpdate = { draft = $0 }
        gateway.onFrame = { frame in
            if frame.kind == "hello" { voice.hello(frame.capabilities ?? []) }
        }
        defer {
            voice.output.stop()
            voice.leave()
            gateway.disconnect()
        }
        voice.open(context: "speech-test", draft: draft)
        gateway.connectForPairing(payload)
        try await waitFor { voice.state.ready }
        voice.setVoiceMode(true)
        voice.press()
        try await waitFor { voice.state.phase == "recording" }
        voice.release()
        try await waitFor { !draft.isEmpty || voice.state.alertMessage != nil }
        XCTAssertTrue(draft.contains("这是一段语音测试"))
        guard !draft.isEmpty else { return }
        voice.output.toggle("qa", [draft])
        XCTAssertEqual(voice.output.activeID, "qa")
        try await waitFor { voice.output.activeID == nil }
        XCTAssertNil(voice.output.error)
    }

    @MainActor
    private func waitFor(_ predicate: () -> Bool) async throws {
        for _ in 0..<300 {
            if predicate() { return }
            try await Task.sleep(for: .milliseconds(100))
        }
        throw XCTWaiterError.timeout
    }
    private enum XCTWaiterError: Error { case timeout }
}

private final class SpeechSampleRecorder: VoiceAudioCapturing {
    init(data: Data) { self.data = data }
    let data: Data
    func start(id: String, ready: @escaping @Sendable () -> Void, level: @escaping @Sendable (Float) -> Void,
               failure: @escaping @Sendable () -> Void) throws {
        ready()
        DispatchQueue.global().asyncAfter(deadline: .now() + 0.6) { level(0.1) }
        if data.count > 192000 {
            DispatchQueue.global().asyncAfter(deadline: .now() + 2.2) { level(0.1) }
        }
    }
    private var previewCount = 0
    func preview(id: String, limit: Int) -> Data {
        previewCount += 1
        return data.prefix(previewCount == 1 ? min(limit, 192000) : limit)
    }
    func stop(id: String, discard: Bool, deliver: (Data) -> Void) { if !discard { deliver(data) } }
}

private actor SpeechTestCredentials: GatewayCredentialStoring {
    private var tokens: [URL: String] = [:]
    private let deviceID = UUID().uuidString
    func loadToken(for endpoint: URL) -> String? { tokens[endpoint] }
    func saveToken(_ token: String, for endpoint: URL) { tokens[endpoint] = token }
    func deleteToken(for endpoint: URL) { tokens.removeValue(forKey: endpoint) }
    func loadOrCreateDeviceID() -> String { deviceID }
}
