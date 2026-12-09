import Combine
import SwiftUI
import WebKit
import DeepSeekHarnessShared

@MainActor
final class WorkspaceHTMLPreviewSession: NSObject, ObservableObject, WKNavigationDelegate {
    @Published private(set) var webView: WKWebView?
    @Published private(set) var failed = false

    func load(_ url: URL, rendersXmind: Bool = false, isDark: Bool = false) async {
        failed = false
        webView = nil
        do {
            let errorMessage = String(localized: "无法在应用内预览")
            let sheetLabel = String(localized: "画布")
            let data = try await Task.detached(priority: .userInitiated) {
                WorkspaceFileLifetime.shared.retain(url)
                defer {
                    WorkspaceFileLifetime.shared.release(
                        url, deleteTemporary: url.path.hasPrefix(WorkspacePreviewCache.temporaryRoot.path + "/")
                    )
                }
                if rendersXmind {
                    return try Self.xmindDocument(url, errorMessage: errorMessage, sheetLabel: sheetLabel, isDark: isDark)
                }
                return try Data(contentsOf: url, options: .mappedIfSafe)
            }.value
            guard !Task.isCancelled else { return }

            let resource = WorkspaceHTMLResource(data: data)
            let configuration = WKWebViewConfiguration()
            configuration.websiteDataStore = .nonPersistent()
            configuration.preferences.javaScriptCanOpenWindowsAutomatically = false
            configuration.setURLSchemeHandler(resource, forURLScheme: WorkspaceHTMLResource.scheme)
            let browser = WKWebView(frame: .zero, configuration: configuration)
            browser.navigationDelegate = self
            browser.scrollView.contentInsetAdjustmentBehavior = .never
            if rendersXmind {
                browser.scrollView.pinchGestureRecognizer?.isEnabled = false
            }
            webView = browser
            browser.load(URLRequest(url: resource.url))
        } catch {
            if !Task.isCancelled { failed = true }
        }
    }

    nonisolated private static func xmindDocument(_ url: URL, errorMessage: String, sheetLabel: String, isDark: Bool) throws -> Data {
        let support = WorkspaceXmindPreviewSupport.shared
        let limit = Int(support.maximumArchiveBytes)
        let file = try FileHandle(forReadingFrom: url)
        defer { try? file.close() }
        guard let archive = try file.read(upToCount: limit + 1), archive.count <= limit else {
            throw CocoaError(.fileReadTooLarge)
        }
        func resource(_ name: String, _ ext: String) throws -> String {
            guard let url = Bundle.main.url(forResource: name, withExtension: ext, subdirectory: support.resourceDirectory) else {
                throw CocoaError(.fileReadNoSuchFile)
            }
            return try String(contentsOf: url, encoding: .utf8)
        }
        return Data(try support.document(
            template: resource("viewer", "html"), runtime: resource("runtime", "js"), viewer: resource("viewer", "js"),
            archiveBase64: archive.base64EncodedString(), errorMessage: errorMessage, sheetLabel: sheetLabel, isDark: isDark
        ).utf8)
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction) async -> WKNavigationActionPolicy {
        guard webView === self.webView,
              navigationAction.targetFrame?.isMainFrame == true,
              navigationAction.request.httpMethod == "GET",
              let url = navigationAction.request.url,
              url.scheme == WorkspaceHTMLResource.scheme,
              url.host == "preview",
              url.path == "/document",
              url.query == nil else { return .cancel }
        return .allow
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        if webView === self.webView, (error as? URLError)?.code != .cancelled { failed = true }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        if webView === self.webView { failed = true }
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        if webView === self.webView { failed = true }
    }
}

private final class WorkspaceHTMLResource: NSObject, WKURLSchemeHandler {
    static let scheme = "dsh-workspace-html"
    let url = URL(string: "\(WorkspaceHTMLResource.scheme)://preview/document")!
    private let data: Data

    init(data: Data) {
        self.data = data
    }

    func webView(_ webView: WKWebView, start task: any WKURLSchemeTask) {
        guard task.request.url == url, task.request.httpMethod == "GET",
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: [
                "Content-Type": "text/html",
                "Content-Length": "\(data.count)",
                "Content-Security-Policy": WorkspaceHtmlPreviewSupport.shared.contentSecurityPolicy,
                "Cache-Control": "no-store"
              ]) else {
            task.didFailWithError(URLError(.unsupportedURL))
            return
        }
        task.didReceive(response)
        task.didReceive(data)
        task.didFinish()
    }

    func webView(_ webView: WKWebView, stop task: any WKURLSchemeTask) {}
}

struct WorkspaceHTMLPreviewContent: View {
    @ObservedObject var session: WorkspaceHTMLPreviewSession
    let isActive: Bool
    let onRetry: () -> Void
    var usesSoftTopEdge = false

    var body: some View {
        Group {
            if session.failed {
                DshEmptyState {
                    Label("无法在应用内预览", systemImage: "globe")
                } description: {
                    EmptyView()
                } actions: {
                    Button("重试", action: onRetry)
                }
            } else if let webView = session.webView {
                WorkspaceHTMLBrowser(webView: webView, isActive: isActive, usesSoftTopEdge: usesSoftTopEdge)
            } else {
                ProgressView("正在加载中")
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

struct WorkspaceHTMLFullscreen: View {
    let fileName: String
    @ObservedObject var session: WorkspaceHTMLPreviewSession
    let onRetry: () -> Void
    let onExit: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var chrome = WorkspaceHtmlScrollChrome()
    @State private var compact = false
    @State private var filenameLineHeight: CGFloat = 0

    var body: some View {
        GeometryReader { geometry in
            WorkspaceHTMLPreviewContent(session: session, isActive: true, onRetry: onRetry, usesSoftTopEdge: true)
                .ignoresSafeArea(.container, edges: [.top, .bottom])
                .background(Color(uiColor: .systemBackground))
                .overlay(alignment: .bottom) {
                    WorkspaceHTMLFullscreenControls(
                        width: max(0, min(480, geometry.size.width - 32)),
                        progress: compact ? 1 : 0,
                        filenameLineHeight: filenameLineHeight,
                        fileName: fileName,
                        compact: compact,
                        onMeasure: { filenameLineHeight = $0 },
                        onExpand: {
                            chrome.expand()
                            compact = false
                        },
                        onExit: onExit
                    )
                    .animation(reduceMotion ? nil : .spring(response: 0.34, dampingFraction: 0.9), value: compact)
                }
        }
        .background { WorkspaceHTMLEdgeDismiss(onDismiss: onExit) }
        .onReceive(scrollOffsets) { offset in
            let updated = chrome.update(offset: offset)
            if updated != compact { compact = updated }
        }
        .accessibilityAction(.escape, onExit)
    }

    private var scrollOffsets: AnyPublisher<Double, Never> {
        guard let scroll = session.webView?.scrollView else { return Empty().eraseToAnyPublisher() }
        return scroll.publisher(for: \.contentOffset, options: [.initial, .new])
            .map { [weak scroll] point in
                guard let scroll else { return 0 }
                let insets = scroll.adjustedContentInset
                let maximum = max(0, scroll.contentSize.height - scroll.bounds.height + insets.top + insets.bottom)
                return Double(min(maximum, max(0, point.y + insets.top)))
            }
            // 默认 RunLoop 模式会等拖动结束，主队列在手指仍按住时也能更新浮动栏。
            .receive(on: DispatchQueue.main)
            .eraseToAnyPublisher()
    }
}

private struct WorkspaceHTMLFullscreenControls: View, Animatable {
    let width: CGFloat
    var progress: CGFloat
    let filenameLineHeight: CGFloat
    let fileName: String
    let compact: Bool
    let onMeasure: (CGFloat) -> Void
    let onExpand: () -> Void
    let onExit: () -> Void

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    var body: some View {
        let fraction = min(1, max(0, progress))
        let expandedFraction = 1 - fraction
        let expandedHeight = max(48, filenameLineHeight + 16)
        let compactHeight = max(32, filenameLineHeight + 8)
        let height = expandedHeight * expandedFraction + compactHeight * fraction
        let exitSpace = min(width, expandedHeight + 8) * expandedFraction
        let rowWidth = width * expandedFraction + min(width, 168) * fraction
        let exitOpacity = max(0, 1 - fraction / 0.2)

        filenameCapsule(width: rowWidth - exitSpace, height: height, canScroll: !compact && fraction == 0)
            // 文件名和玻璃共用一个中心，整组控件由同一个进度定位。
            .offset(x: -exitSpace / 2)
            .frame(width: width)
            .overlay(alignment: .trailing) {
                if !compact && exitOpacity > 0 {
                    Button(action: onExit) {
                        Image(systemName: "arrow.down.right.and.arrow.up.left")
                            .font(.system(size: 16, weight: .semibold))
                            .frame(width: expandedHeight, height: expandedHeight)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .modifier(WorkspaceHTMLControlGlass(shape: Circle(), interactive: true))
                    .accessibilityLabel("退出全屏")
                    .accessibilityIdentifier("workspace-html-exit-fullscreen")
                    .opacity(exitOpacity)
                }
            }
            .padding(.bottom, 8 * expandedFraction)
            .foregroundStyle(.primary)
            .transaction { $0.animation = nil }
    }

    private func filenameCapsule(width: CGFloat, height: CGFloat, canScroll: Bool) -> some View {
        ViewThatFits(in: .horizontal) {
            filenameText.fixedSize(horizontal: true, vertical: true)
            if canScroll {
                filenameText
                    .hidden()
                    .frame(maxWidth: .infinity)
                    .overlay {
                        ScrollView(.horizontal) {
                            filenameText.fixedSize(horizontal: true, vertical: true)
                        }
                        .scrollIndicators(.hidden)
                    }
            } else {
                filenameText.truncationMode(.tail)
            }
        }
        .frame(width: max(0, width - 28))
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { onMeasure($0) }
        .frame(width: max(0, width), height: height)
        .clipped()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("workspace-html-file-tag")
        .accessibilityHidden(compact)
        .modifier(WorkspaceHTMLControlGlass(shape: Capsule(), interactive: compact))
        .overlay {
            if compact {
                Button(action: onExpand) {
                    Color.clear.contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text(verbatim: fileName))
                .accessibilityIdentifier("workspace-html-file-tag")
            }
        }
    }

    private var filenameText: some View {
        Text(verbatim: fileName)
            .appFont(.subheadline.weight(.semibold))
            .lineLimit(1)
            .fixedSize(horizontal: false, vertical: true)
    }
}

private struct WorkspaceHTMLControlGlass<ControlShape: Shape>: ViewModifier {
    let shape: ControlShape
    let interactive: Bool

    func body(content: Content) -> some View {
        if #available(iOS 26.0, *) {
            content.glassEffect(.regular.interactive(interactive), in: shape)
        } else {
            content.background(.thinMaterial, in: shape)
        }
    }
}

struct WorkspaceHTMLEdgeDismiss: UIViewControllerRepresentable {
    let onDismiss: () -> Void

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.onDismiss = onDismiss
    }

    final class Controller: UIViewController, UIGestureRecognizerDelegate {
        var onDismiss: (() -> Void)?
        private lazy var edge = UIPanGestureRecognizer(target: self, action: #selector(handleSwipe))

        override func viewDidLoad() {
            super.viewDidLoad()
            view.isUserInteractionEnabled = false
            edge.maximumNumberOfTouches = 1
            edge.delegate = self
        }

        override func didMove(toParent parent: UIViewController?) {
            super.didMove(toParent: parent)
            edge.view?.removeGestureRecognizer(edge)
            parent?.view.addGestureRecognizer(edge)
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            let velocity = edge.velocity(in: edge.view)
            return -velocity.x > abs(velocity.y)
        }

        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            guard let host = edge.view, view.window != nil else { return false }
            let frame = view.convert(view.bounds, to: host)
            let start = touch.location(in: host)
            return frame.contains(start) && start.x >= frame.maxX - 28
        }

        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                               shouldBeRequiredToFailBy otherGestureRecognizer: UIGestureRecognizer) -> Bool {
            otherGestureRecognizer is UIPanGestureRecognizer
        }

        @objc private func handleSwipe() {
            guard edge.state == .ended, let host = edge.view,
                  -edge.translation(in: host).x >= min(72, view.bounds.width * 0.2) else { return }
            onDismiss?()
        }
    }
}

private struct WorkspaceHTMLBrowser: UIViewRepresentable {
    let webView: WKWebView
    let isActive: Bool
    let usesSoftTopEdge: Bool

    func makeUIView(context: Context) -> UIView { UIView() }

    func updateUIView(_ container: UIView, context: Context) {
        // 展开和收起时移动同一个 WebView，保留页面的脚本与滚动状态。
        guard isActive, webView.superview !== container else { return }
        if #available(iOS 26.0, *) {
            // WKWebView 与会话的 SwiftUI 滚动视口共用系统软边效果。
            webView.scrollView.topEdgeEffect.style = usesSoftTopEdge ? .soft : .automatic
        }
        container.subviews.forEach { $0.removeFromSuperview() }
        container.addSubview(webView)
        webView.frame = container.bounds
        webView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    }
}

#if DEBUG
struct WorkspaceHTMLPreviewUITestHarness: View {
    @State private var file: WorkspaceLocalFile?

    var body: some View {
        Color.clear
            .task {
                if let encoded = ProcessInfo.processInfo.environment["DSH_WORKSPACE_XMIND_UI_TEST_DATA"],
                   let data = Data(base64Encoded: encoded) {
                    let name = "XMind.xmind"
                    let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".xmind")
                    do {
                        try data.write(to: url, options: .atomic)
                        file = WorkspaceLocalFile(url: url, sessionID: "test", remotePath: name, name: name,
                                                  mediaType: "application/octet-stream", purpose: "preview")
                    } catch { return }
                    return
                }
                let name = "HTML 网页预览与全屏交互验证示例文件.html" // i18n-ignore: 固定文件名样例，用于验证中文长标题。
                let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".html")
                let source = """
                <!doctype html>
                <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <style>body{background:#e9f2ea;color:#192d20;font:24px system-ui;padding:24px}button{font:inherit;padding:12px}</style>
                <h1>HTML preview</h1><button onclick="this.textContent='Score '+(++window.score)">Run JavaScript</button>
                <main id="sections"></main>
                <script>
                window.score = 0;
                for (let i = 1; i <= 12; i++) sections.innerHTML += '<section style="height:220px;margin:18px 0;padding:20px;background:#d7e8de;border-radius:16px">Section ' + i + '</section>';
                </script>
                """
                try? source.write(to: url, atomically: true, encoding: .utf8)
                file = WorkspaceLocalFile(url: url, sessionID: "test", remotePath: name, name: name, mediaType: "text/html", purpose: "preview")
            }
            .sheet(item: $file) { file in
                WorkspaceFilePreview(file: file, gatewayID: "test")
                    .onDisappear { if self.file == nil { try? FileManager.default.removeItem(at: file.url) } }
            }
    }
}
#endif
