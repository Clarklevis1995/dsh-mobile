import XCTest

final class WorkspaceHTMLPreviewUITests: XCTestCase {
    func testPreviewsXmindInWorkspaceFileSheet() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_WORKSPACE_HTML_UI_TEST"] = "1"
        // A ZIP containing two sheets in content.json, including a Chinese topic title.
        app.launchEnvironment["DSH_WORKSPACE_XMIND_UI_TEST_DATA"] =
            "UEsDBBQAAAAIADOhhF1o3yx3nAAAAPYAAAAMAAAAY29udGVudC5qc29ui65WKsksyUlVslJQCshJzMvLzEtX0lFQKsrPLwnJL8hMBkogKQnPSMxJzUstLlYIKEoty0wtB6lNzsjMSSlKzQMrTSwpSUzOSE0BcqKRNPqXpRaB1dfqIJv3ZMfaZ9PaX3Q1PW/aiSZlU5xclFlQYlecmFuQk2qjD+Uq1cbW1qKqDE5Nzs9LUSjOSE0tweP2oPzElNzEAqXa2lgAUEsBAhQDFAAAAAgAM6GEXWjfLHecAAAA9gAAAAwAAAAAAAAAAAAAAIABAAAAAGNvbnRlbnQuanNvblBLBQYAAAAAAQABADoAAADGAAAAAAA="
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }

        let browser = app.webViews.firstMatch
        let sheet = browser.descendants(matching: .any).matching(NSPredicate(format: "value == %@", "Planning")).firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["workspace-preview-title"].label, "XMind.xmind")
        attachPreview("XMind 预览")
        browser.pinch(withScale: 1.55, velocity: 0.6)
        attachPreview("XMind 缩放后")
        sheet.tap()
        let second = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Second sheet")).firstMatch
        XCTAssertTrue(second.waitForExistence(timeout: 5))
        second.tap()
        let selected = browser.descendants(matching: .any).matching(NSPredicate(format: "value == %@", "Second sheet")).firstMatch
        XCTAssertTrue(selected.waitForExistence(timeout: 5))

        XCUIDevice.shared.orientation = .landscapeLeft
        if NSPredicate(block: { _, _ in app.frame.width > app.frame.height }).evaluateAfterWaiting(timeout: 5) {
            XCTAssertTrue(selected.exists)
            attachPreview("XMind 横屏预览")
        }
        app.buttons["workspace-preview-close"].tap()
        XCTAssertTrue(NSPredicate { _, _ in !browser.exists }.evaluateAfterWaiting(timeout: 5))
    }

    func testScrollingHTMLLeavesPreviewHeaderInPlace() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_WORKSPACE_HTML_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }

        let browser = app.webViews.firstMatch
        let title = app.staticTexts["workspace-preview-title"]
        XCTAssertTrue(browser.buttons["Run JavaScript"].waitForExistence(timeout: 10))
        XCTAssertTrue(title.exists)
        let top = title.frame.minY
        let section = browser.staticTexts["Section 1"]
        let firstPosition = section.frame.minY
        attachPreview("HTML 面板滚动前")
        let start = browser.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        let end = browser.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.28))
        start.press(forDuration: 0.06, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.3)
        XCTAssertEqual(title.frame.minY, top, accuracy: 1)
        XCTAssertLessThan(section.frame.minY, firstPosition)
        attachPreview("HTML 面板滚动后")
        if UIDevice.current.userInterfaceIdiom == .pad {
            XCUIDevice.shared.orientation = .landscapeLeft
            XCTAssertTrue(NSPredicate { _, _ in app.frame.width > app.frame.height }.evaluateAfterWaiting(timeout: 5))
            let landscapeTop = title.frame.minY
            browser.swipeUp()
            XCTAssertEqual(title.frame.minY, landscapeTop, accuracy: 1)
            attachPreview("HTML 面板横屏滚动后")
        }
    }

    func testRunsHTMLAndKeepsJavaScriptStateInFullScreen() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_WORKSPACE_HTML_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }

        let run = app.webViews.buttons["Run JavaScript"]
        XCTAssertTrue(run.waitForExistence(timeout: 15))
        run.tap()
        let first = app.webViews.buttons["Score 1"]
        XCTAssertTrue(first.waitForExistence(timeout: 5))
        let previewFrame = app.webViews.firstMatch.frame
        attachPreview("HTML 面板")

        let menu = app.buttons["workspace-preview-menu"]
        let fullScreen = app.buttons["workspace-html-fullscreen"]
        XCTAssertFalse(fullScreen.exists)
        menu.tap()
        XCTAssertTrue(fullScreen.waitForExistence(timeout: 5))
        attachPreview("HTML 文件菜单")
        fullScreen.tap()
        let exit = app.buttons["workspace-html-exit-fullscreen"]
        XCTAssertTrue(exit.waitForExistence(timeout: 5))
        XCTAssertTrue(first.waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["workspace-preview-title"].isHittable)
        let browserFrame = app.webViews.firstMatch.frame
        XCTAssertGreaterThan(browserFrame.height, previewFrame.height + 44)
        XCTAssertGreaterThan(exit.frame.midX, browserFrame.midX)
        XCTAssertGreaterThan(exit.frame.midY, browserFrame.midY)
        first.tap()
        let second = app.webViews.buttons["Score 2"]
        XCTAssertTrue(second.waitForExistence(timeout: 5))
        attachPreview("HTML 全屏")
        let browser = app.webViews.firstMatch
        let tag = app.descendants(matching: .any)["workspace-html-file-tag"].firstMatch
        XCTAssertEqual(exit.frame.height, 48, accuracy: 1)
        XCTAssertLessThan(tag.frame.height, 32)
        XCTAssertEqual(tag.frame.midY, exit.frame.midY, accuracy: 1)
        let expandedWidth = tag.frame.width
        tag.swipeLeft(velocity: .slow)
        attachPreview("HTML 文件名单行滑动")
        XCTAssertTrue(exit.isHittable)
        browser.swipeUp()
        XCTAssertTrue(NSPredicate { _, _ in tag.exists && tag.frame.width < expandedWidth * 0.75 && !exit.exists }
            .evaluateAfterWaiting(timeout: 5))
        attachPreview("HTML 向下滚动")
        browser.swipeDown(velocity: .slow)
        XCTAssertTrue(exit.waitForExistence(timeout: 5))
        XCTAssertTrue(NSPredicate { _, _ in abs(tag.frame.midY - exit.frame.midY) <= 1 }
            .evaluateAfterWaiting(timeout: 5))
        attachPreview("HTML 反向滚动")
        browser.swipeUp()
        XCTAssertTrue(NSPredicate { _, _ in tag.exists && !exit.exists }.evaluateAfterWaiting(timeout: 5))
        tag.tap()
        XCTAssertTrue(exit.waitForExistence(timeout: 5))
        browser.swipeDown()
        if UIDevice.current.userInterfaceIdiom == .pad {
            XCUIDevice.shared.orientation = .landscapeLeft
            XCTAssertTrue(NSPredicate { _, _ in app.frame.width > app.frame.height }.evaluateAfterWaiting(timeout: 5))
            XCTAssertTrue(second.waitForExistence(timeout: 5))
            XCTAssertTrue(exit.isHittable)
            XCTAssertEqual(tag.frame.midY, exit.frame.midY, accuracy: 1)
            attachPreview("HTML 横屏全屏")
            tag.swipeLeft(velocity: .slow)
            attachPreview("HTML 横屏文件名滑动")
        }
        exit.tap()
        XCTAssertTrue(second.waitForExistence(timeout: 5))

        menu.tap()
        app.buttons["workspace-html-toggle-source"].tap()
        XCTAssertTrue(app.textViews["workspace-code-text"].waitForExistence(timeout: 5))
        menu.tap()
        app.buttons["workspace-html-toggle-source"].tap()
        XCTAssertTrue(second.waitForExistence(timeout: 5))

        menu.tap()
        fullScreen.tap()
        swipeLeftFromEdge(of: app.webViews.firstMatch)
        let previewTitle = app.staticTexts["workspace-preview-title"]
        XCTAssertTrue(previewTitle.waitForExistence(timeout: 5))
        swipeLeftFromEdge(of: app.webViews.firstMatch)
        XCTAssertTrue(NSPredicate { _, _ in !previewTitle.exists }.evaluateAfterWaiting(timeout: 5))
    }

    private func swipeLeftFromEdge(of surface: XCUIElement) {
        let start = surface.coordinate(withNormalizedOffset: CGVector(dx: 0.994, dy: 0.46))
        let end = surface.coordinate(withNormalizedOffset: CGVector(dx: 0.64, dy: 0.46))
        start.press(forDuration: 0.05, thenDragTo: end)
    }

    private func attachPreview(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}

final class WorkspaceReviewUITests: XCTestCase {
    func testDropdownAndWrappedDiffKeepCurrentPage() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_WORKSPACE_REVIEW_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        XCTAssertFalse(app.staticTexts["合并视图"].exists)
        let selector = app.buttons["workspace-file-selector"]
        if selector.waitForExistence(timeout: 8) {
            let title = app.staticTexts["文件改动"].firstMatch
            let y = title.frame.minY
            let page = app.staticTexts["workspace-file-page"]
            XCTAssertEqual(page.frame.midX, app.windows.firstMatch.frame.midX, accuracy: 1, "页数必须相对面板居中")
            XCTAssertEqual(app.buttons["workspace-file-previous"].label, "上一个文件")
            XCTAssertEqual(app.buttons["workspace-file-next"].label, "下一个文件")
            selector.tap()
            let nativeAppFile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "app.js")).firstMatch
            XCTAssertTrue(nativeAppFile.waitForExistence(timeout: 3))
            XCTAssertEqual(title.frame.minY, y, accuracy: 1)
            let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "文件下拉菜单"; shot.lifetime = .keepAlways; add(shot)
            nativeAppFile.tap()
            XCTAssertTrue(selector.label.contains("app.js"))
            XCTAssertFalse(app.staticTexts["# 今日"].exists)
            XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "const remaining")).firstMatch.waitForExistence(timeout: 3))
            let firstCode = app.textViews.matching(NSPredicate(format: "label CONTAINS %@", "const remaining")).firstMatch
            XCTAssertGreaterThan(firstCode.frame.height, 20, "长代码应自然撑高")
            let secondCode = app.textViews.matching(NSPredicate(format: "label CONTAINS %@", "const line2 ")).firstMatch
            XCTAssertGreaterThanOrEqual(secondCode.frame.minY, firstCode.frame.maxY, "相邻逻辑行不能重叠")
            let long = XCTAttachment(screenshot: app.screenshot()); long.name = "长代码自然换行"; long.lifetime = .keepAlways; add(long)
            let wrap = app.buttons["workspace-wrap-lines"]
            let wrapFrame = wrap.frame
            wrap.tap()
            XCTAssertEqual(wrap.value as? String, "关闭")
            XCTAssertEqual(wrap.frame, wrapFrame, "点击切换图标，按钮和点击区域保持稳定")
            XCTAssertEqual(wrap.frame.width, 44, accuracy: 1)
            XCTAssertEqual(wrap.staticTexts.count, 0, "纯图标按钮不显示文字或对勾")
            let off = XCTAttachment(screenshot: app.screenshot()); off.name = "手机不换行图标"; off.lifetime = .keepAlways; add(off)
            XCTAssertEqual(firstCode.frame.height, 20, accuracy: 1, "关闭换行后代码仅占一个逻辑行")
            wrap.tap()
            XCTAssertEqual(wrap.value as? String, "开启")
            XCTAssertEqual(wrap.frame, wrapFrame)
            XCTAssertGreaterThan(firstCode.frame.height, 20)
            selector.tap()
            let nativeOtherFile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "index.html")).firstMatch
            XCTAssertTrue(nativeOtherFile.waitForExistence(timeout: 2))
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.94, dy: 0.75)).tap()
            XCTAssertFalse(nativeOtherFile.waitForExistence(timeout: 1))
            XCTAssertTrue(selector.label.contains("app.js"))
        } else {
            // 平板宽度由正式页面尺寸决定，目录直接常驻。
            XCTAssertTrue(app.buttons["workspace-file-1"].waitForExistence(timeout: 3))
            app.buttons["workspace-file-1"].tap()
            XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "const remaining")).firstMatch.waitForExistence(timeout: 3))
            let wrap = app.buttons["workspace-wrap-lines"]
            let frame = wrap.frame
            wrap.tap()
            XCTAssertEqual(wrap.value as? String, "关闭")
            XCTAssertEqual(wrap.frame, frame, "平板切换图标时点击区域保持稳定")
            XCTAssertEqual(wrap.staticTexts.count, 0)
            let off = XCTAttachment(screenshot: app.screenshot()); off.name = "平板关闭换行"; off.lifetime = .keepAlways; add(off)
            wrap.tap()
            XCTAssertEqual(wrap.value as? String, "开启")
            XCTAssertEqual(wrap.frame, frame)
            let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "大屏双栏审阅"; shot.lifetime = .keepAlways; add(shot)
        }
        let list = app.scrollViews["workspace-changes-list"]
        list.swipeUp()
        list.swipeUp()
        let firstLine = app.textViews.matching(NSPredicate(format: "label CONTAINS %@", "const remaining")).firstMatch
        XCTAssertFalse(firstLine.exists && firstLine.isHittable)
        let wrap = app.buttons["workspace-wrap-lines"]
        wrap.tap()
        XCTAssertFalse(firstLine.exists && firstLine.isHittable, "切换换行不能重建列表并跳回文件开头")
        wrap.tap()
        XCTAssertFalse(firstLine.exists && firstLine.isHittable, "恢复换行仍保留正文滚动位置")
    }
}
import UIKit

final class WorkspaceReviewFilePreviewUITests: XCTestCase {
    func testChangedFilePathOpensCompletePreviewAndReturnsToDiff() throws {
        try checkCompleteFilePreview(fontScale: "1.0")
    }

    func testChangedFilePathAtLargeFontSize() throws {
        try checkCompleteFilePreview(fontScale: "1.5")
    }

    private func checkCompleteFilePreview(fontScale: String) throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", fontScale, "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        let session = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-")).firstMatch
        try XCTSkipUnless(session.waitForExistence(timeout: 10), "需要已有文件改动的已连接会话")
        session.tap()
        let capsule = app.buttons["查看本轮文件改动"]
        XCTAssertTrue(capsule.waitForExistence(timeout: 10))
        let dock = XCTAttachment(screenshot: app.screenshot()); dock.name = "输入框右侧文件改动胶囊"; dock.lifetime = .keepAlways; add(dock)
        capsule.tap()
        let path = app.buttons["workspace-open-file"]
        XCTAssertTrue(path.waitForExistence(timeout: 8))
        if app.buttons["workspace-file-1"].exists {
            app.buttons["workspace-file-1"].tap()
        } else {
            app.buttons["workspace-file-next"].tap()
        }
        let absolutePath = try XCTUnwrap(path.value as? String)
        XCTAssertTrue(absolutePath.hasPrefix("/"), "应显示 Host 文件绝对路径")
        XCTAssertTrue(absolutePath.hasSuffix("app.js"))
        let before = XCTAttachment(screenshot: app.screenshot()); before.name = "可点击的完整文件路径"; before.lifetime = .keepAlways; add(before)
        path.tap()
        let title = app.staticTexts["workspace-preview-title"]
        XCTAssertTrue(title.waitForExistence(timeout: 8))
        XCTAssertEqual(title.label, "app.js")
        let code = app.textViews["workspace-code-text"]
        XCTAssertTrue(code.waitForExistence(timeout: 12), "从 diff 打开现有完整文件预览")
        XCTAssertFalse((code.value as? String ?? "").isEmpty)
        let preview = XCTAttachment(screenshot: app.screenshot()); preview.name = "从改动查看完整文件"; preview.lifetime = .keepAlways; add(preview)
        app.buttons["workspace-preview-close"].tap()
        XCTAssertTrue(path.waitForExistence(timeout: 5))
        XCTAssertEqual(path.value as? String, absolutePath, "关闭预览返回原文件的 diff")
    }
}

final class ModelMenuLayoutUITests: XCTestCase {
    func testNativeModelSubmenusAtStandardAndMaximumFontSize() throws {
        continueAfterFailure = false
        for scale in ["1.0", "1.5"] {
            let app = XCUIApplication()
            app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                    "-appearance.fontScale", scale, "-appearance.fontFollowsSystem", "NO"]
            app.launch()
            defer { app.terminate() }
            let alert = app.alerts.firstMatch
            if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
            let sessions = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-"))
            let session = ProcessInfo.processInfo.environment["DSH_MODEL_MENU_SESSION_ID"].map {
                app.buttons["workspace-session-\($0)"]
            } ?? sessions.firstMatch
            try XCTSkipUnless(session.waitForExistence(timeout: 10), "需要一个已有普通会话")
            session.tap()
            let input = app.textViews["composer-input"]
            XCTAssertTrue(input.waitForExistence(timeout: 10))
            input.tap()
            let toggle = app.buttons["conversation-model-menu-toggle"]
            XCTAssertTrue(toggle.waitForExistence(timeout: 10))
            try XCTSkipUnless(NSPredicate { _, _ in toggle.isEnabled }.evaluateAfterWaiting(timeout: 10),
                              "需要可切换模型的会话目录")
            let currentModelTitle = try XCTUnwrap(toggle.staticTexts.allElementsBoundByIndex.first?.label)
            let labelFrame = toggle.staticTexts.allElementsBoundByIndex.reduce(CGRect.null) { $0.union($1.frame) }
            XCTAssertLessThanOrEqual(toggle.frame.width, labelFrame.width + 32,
                                     "原生菜单的锚点应紧贴模型标签，不能撑满输入栏")
            let hasSelectedEffort = toggle.staticTexts.count > 1
            let outside = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.4))
            let modelSubmenu = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "模型")).firstMatch
            let effortSubmenu = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "推理等级")).firstMatch

            toggle.tap()
            XCTAssertTrue(modelSubmenu.waitForExistence(timeout: 5))
            XCTAssertTrue(effortSubmenu.exists)
            let root = app.collectionViews.containing(.button, identifier: modelSubmenu.label).firstMatch
            XCTAssertGreaterThan(root.frame.maxX, labelFrame.minX, "菜单应出现在右侧模型按钮附近")
            XCTAssertEqual(root.buttons.count, 2, "一级菜单只包含模型和推理等级两个入口")
            XCTAssertLessThan(modelSubmenu.frame.midY, effortSubmenu.frame.midY)
            XCTAssertTrue(modelSubmenu.label.contains(currentModelTitle) || root.staticTexts[currentModelTitle].exists)
            XCTAssertEqual(app.sheets.count, 0, "模型选择继续使用原生菜单")
            attachScreenshot(app, name: "模型二级菜单-一级-字号\(scale)")

            modelSubmenu.tap()
            let models = app.collectionViews.containing(.button, identifier: currentModelTitle).firstMatch
            XCTAssertTrue(models.waitForExistence(timeout: 5))
            XCTAssertFalse(models.buttons.allElementsBoundByIndex.filter { $0.images["checkmark"].exists }.isEmpty)
            assertIndicators(in: models)
            attachScreenshot(app, name: "模型二级菜单-模型选择-字号\(scale)")
            outside.tap()
            XCTAssertFalse(models.exists)

            if !toggle.isHittable { input.tap() }
            toggle.tap()
            XCTAssertTrue(effortSubmenu.waitForExistence(timeout: 5))
            if effortSubmenu.isEnabled {
                effortSubmenu.tap()
                let efforts = app.collectionViews.containing(.image, identifier: "checkmark").firstMatch
                if hasSelectedEffort {
                    XCTAssertTrue(efforts.waitForExistence(timeout: 5))
                    assertIndicators(in: efforts)
                    XCTAssertFalse(efforts.buttons[currentModelTitle].exists, "等级子菜单不混入模型选项")
                    attachScreenshot(app, name: "模型二级菜单-推理等级-字号\(scale)")
                    // 重选当前等级，验证选择后关闭菜单，不改变会话配置。
                    let selected = try XCTUnwrap(efforts.buttons.allElementsBoundByIndex.first {
                        $0.images["checkmark"].exists && $0.isHittable
                    })
                    selected.tap()
                    XCTAssertFalse(efforts.exists)
                } else {
                    outside.tap()
                }
            } else {
                XCTAssertFalse(hasSelectedEffort, "不支持推理等级的模型不应显示旧模型的等级")
                outside.tap()
            }
        }
    }

    private func assertIndicators(in menu: XCUIElement) {
        for option in menu.buttons.allElementsBoundByIndex where option.isHittable {
            let indicator = option.images.matching(NSPredicate(
                format: "identifier IN %@", ["checkmark", "circle"]
            )).firstMatch
            XCTAssertTrue(indicator.exists)
            XCTAssertLessThan(indicator.frame.midX, option.frame.midX)
        }
    }

    private func attachScreenshot(_ app: XCUIApplication, name: String) {
        let screenshot = XCTAttachment(screenshot: app.screenshot())
        screenshot.name = name
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}

final class CompactComposerUITests: XCTestCase {
    func testAttachmentMenuDoesNotExpandCompactComposer() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_COMPOSER_CAMERA_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 2) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        let input = app.textViews["composer-input"]
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        let compact = input.frame
        app.buttons["添加附件"].tap()
        XCTAssertTrue(app.buttons["文件"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["图片"].exists)
        XCTAssertTrue(app.buttons["相机"].exists)
        attach(app, name: "会话附件菜单-相机")
        XCTAssertEqual(input.frame.width, compact.width, accuracy: 1, "仅打开菜单不能展开输入框")
        XCTAssertEqual(input.frame.height, compact.height, accuracy: 1)
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
        XCTAssertFalse(app.buttons["composer-action"].isHittable)
        XCTAssertEqual(input.frame.width, compact.width, accuracy: 1)
        #if targetEnvironment(simulator)
        let isTablet = app.windows.firstMatch.frame.width > 700
        defer { if isTablet { XCUIDevice.shared.orientation = .portrait } }
        if isTablet { XCUIDevice.shared.orientation = .landscapeLeft }
        let existingPhotos = app.buttons.matching(identifier: "移除图片").count
        app.buttons["添加附件"].tap()
        let camera = app.buttons["相机"]
        XCTAssertTrue(camera.isEnabled)
        if isTablet { attach(app, name: "会话附件菜单-平板横屏") }
        camera.tap()
        let unavailable = app.alerts.firstMatch
        XCTAssertTrue(unavailable.waitForExistence(timeout: 5))
        XCTAssertTrue(unavailable.staticTexts["此设备没有可用相机。"].exists)
        unavailable.buttons.firstMatch.tap()
        XCTAssertEqual(app.buttons.matching(identifier: "移除图片").count, existingPhotos)
        #endif
    }

    func testWorkspaceContextRing() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_COMPOSER_CAMERA_UI_TEST"] = "1"
        app.launchEnvironment["DSH_WORKSPACE_VOICE_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        let input = app.textViews["composer-input"]
        let action = app.buttons["composer-action"]
        let ring = app.buttons["context-usage-ring"]
        let usage = app.staticTexts["上下文已用"]
        func capture(_ name: String) {
            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            shot.name = name
            shot.lifetime = .keepAlways
            add(shot)
        }
        func checkRing(compact: Bool) {
            XCTAssertTrue(ring.waitForExistence(timeout: 5))
            XCTAssertTrue(ring.isHittable && ring.isEnabled)
            XCTAssertEqual(ring.frame.midY, action.frame.midY, accuracy: 1)
            XCTAssertLessThan(ring.frame.maxX, action.frame.minX)
            if compact { XCTAssertLessThan(input.frame.maxX, ring.frame.minX) }
        }
        func showDetails(_ name: String) {
            ring.tap()
            XCTAssertTrue(usage.waitForExistence(timeout: 4))
            XCTAssertTrue(app.staticTexts["25%"].exists)
            capture(name)
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.45, dy: 0.14)).tap()
            XCTAssertTrue(usage.waitForNonExistence(timeout: 3))
        }
        XCTAssertTrue(app.staticTexts["来体验一下更丝滑流畅的语音录入吧。"].waitForExistence(timeout: 10))
        checkRing(compact: true)
        let originalX = ring.frame.midX
        capture("圆环收起")
        showDetails("收起时查看用量")
        XCTAssertFalse(app.keyboards.firstMatch.exists)
        input.tap()
        checkRing(compact: false)
        XCTAssertEqual(originalX, ring.frame.midX, accuracy: 1)
        showDetails("展开时查看用量")
        let draft = String(repeating: "Long draft ", count: 6)
        input.tap()
        input.typeText(draft)
        app.collectionViews["conversation-history-viewport"].coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.3)).tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 5))
        checkRing(compact: true)
        XCTAssertEqual(input.value as? String, draft)
        capture("圆环长草稿")
        if UIDevice.current.userInterfaceIdiom == .pad {
            XCUIDevice.shared.orientation = .landscapeLeft
            defer { XCUIDevice.shared.orientation = .portrait }
            XCTAssertTrue(NSPredicate { _, _ in app.frame.width > app.frame.height }.evaluateAfterWaiting(timeout: 4))
            checkRing(compact: true)
            showDetails("横屏查看用量")
        }
    }

    func testWorkspaceVoiceHandoff() {
        verifyWorkspaceVoiceHandoff(landscape: false)
    }

    func testWorkspaceVoiceHandoffLongText() {
        verifyWorkspaceVoiceHandoff(landscape: UIDevice.current.userInterfaceIdiom == .pad, longText: true)
    }

    private func verifyWorkspaceVoiceHandoff(landscape: Bool, longText: Bool = false) {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_COMPOSER_CAMERA_UI_TEST"] = "1"
        app.launchEnvironment["DSH_WORKSPACE_VOICE_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        let sample = "来体验一下更丝滑流畅的语音录入吧。"
        let text = String(repeating: sample, count: longText ? 4 : 1)
        app.launchEnvironment["DSH_VOICE_TEST_TEXT"] = text
        app.launch()
        XCUIDevice.shared.orientation = landscape ? .landscapeLeft : .portrait
        defer { XCUIDevice.shared.orientation = .portrait }
        let messages = app.staticTexts.matching(identifier: text)
        XCTAssertTrue(app.staticTexts[sample].waitForExistence(timeout: 10))
        XCTAssertEqual(app.frame.width > app.frame.height, landscape)
        app.textViews["composer-input"].tap()
        app.buttons["composer-action"].tap()
        let hold = app.buttons["composer-voice-hold"]
        XCTAssertTrue(hold.waitForExistence(timeout: 5))
        hold.press(forDuration: longText ? 3.7 : 1.8)
        let preview = app.descendants(matching: .any)["voice-live-transcript"]
        XCTAssertTrue(preview.exists)
        // 终稿 480ms 后到达，发送回执再晚 100ms，消息行还要等 650ms。
        Thread.sleep(forTimeInterval: 0.7)
        XCTAssertTrue(preview.exists)
        attach(app, name: "工作区等待回显")
        XCTAssertTrue(preview.waitForNonExistence(timeout: 5))
        XCTAssertEqual(messages.count, longText ? 1 : 2)
        XCTAssertTrue(hold.isHittable)
        XCTAssertFalse(app.textViews["composer-input"].exists)
        attach(app, name: "工作区语音已发送")
        if !longText {
            hold.press(forDuration: 1.2)
            XCTAssertTrue(messages.element(boundBy: 2).waitForExistence(timeout: 8))
            XCTAssertTrue(preview.waitForNonExistence(timeout: 5))
            XCTAssertEqual(messages.count, 3)
            XCTAssertTrue(hold.isHittable)
            attach(app, name: "工作区连续语音发送")
        }
        XCTAssertFalse(app.alerts.firstMatch.exists, app.alerts.debugDescription)
    }

    func testCompactVoiceModeKeepsKeyboardButtonReachable() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_COMPOSER_CAMERA_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 2) { app.alerts.firstMatch.buttons.firstMatch.tap() }

        let input = app.textViews["composer-input"]
        let attachment = app.buttons["添加附件"]
        let action = app.buttons["composer-action"]
        let hold = app.buttons["composer-voice-hold"]
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        let compactAttachment = attachment.frame
        XCTAssertFalse(action.isHittable)
        input.tap()
        XCTAssertTrue(NSPredicate { _, _ in action.isHittable }.evaluateAfterWaiting(timeout: 5))
        action.tap()
        XCTAssertTrue(hold.waitForExistence(timeout: 5))
        XCTAssertTrue(NSPredicate { _, _ in !app.keyboards.firstMatch.exists }.evaluateAfterWaiting(timeout: 5))
        attach(app, name: "语音待机-紧凑输入区")
        XCTAssertEqual(hold.frame.midY, action.frame.midY, accuracy: 1)
        XCTAssertEqual(hold.frame.midY, attachment.frame.midY, accuracy: 1,
                       "语音待机时，按住说话与附件按钮应保持在同一行")
        XCTAssertEqual(attachment.frame.minY, compactAttachment.minY, accuracy: 2)
        XCTAssertTrue(hold.isHittable)
        XCTAssertTrue(action.isHittable, "语音待机时必须能切回文字输入")
        XCTAssertEqual(action.label, "切换到文字输入")
        XCTAssertLessThan(hold.frame.maxX, action.frame.minX)

        action.tap()
        XCTAssertTrue(input.waitForExistence(timeout: 5))
        XCTAssertFalse(hold.exists)
        input.typeText("Voice fallback")
        XCTAssertEqual(input.value as? String, "Voice fallback")
        attach(app, name: "语音切回文字-可输入")
    }

    func testFocusExpandsComposerAndTimelineTapRestoresCompactLayout() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        let sessions = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-"))
        try XCTSkipUnless(sessions.firstMatch.waitForExistence(timeout: 10), "需要一个已有会话验证真实输入框")
        sessions.firstMatch.tap()
        let input = app.textViews["composer-input"]
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        try XCTSkipUnless((input.value as? String ?? "").isEmpty, "保留已有草稿，仅在空草稿中验证输入")
        let action = app.buttons["composer-action"]
        XCTAssertFalse(action.isHittable)
        let compactFrame = input.frame
        attach(app, name: "会话输入框-收紧")
        input.tap()
        XCTAssertTrue(action.waitForExistence(timeout: 5))
        XCTAssertTrue(NSPredicate { _, _ in action.isHittable }.evaluateAfterWaiting(timeout: 5))
        XCTAssertGreaterThan(input.frame.width, compactFrame.width + 30)
        let draft = "Composer layout check"
        input.typeText(draft)
        defer {
            if input.exists {
                input.tap()
                input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: draft.count))
            }
        }
        attach(app, name: "会话输入框-展开")
        let viewport = app.collectionViews["conversation-history-viewport"]
        XCTAssertTrue(viewport.exists)
        viewport.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)).tap()
        XCTAssertTrue(NSPredicate { _, _ in action.isHittable && !app.keyboards.firstMatch.exists }.evaluateAfterWaiting(timeout: 5))
        XCTAssertEqual(input.value as? String, draft)
        XCTAssertEqual(input.frame.width, compactFrame.width - 48, accuracy: 1)
        XCTAssertLessThan(input.frame.maxX, action.frame.minX)
        attach(app, name: "会话输入框-收紧并保留草稿")
    }

    private func attach(_ app: XCUIApplication, name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name; attachment.lifetime = .keepAlways
        add(attachment)
    }
}

final class TrajectoryGestureUITests: XCTestCase {
    func testComposerSelectionDragDoesNotSwipePage() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        let sessions = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-"))
        try XCTSkipUnless(sessions.firstMatch.waitForExistence(timeout: 10), "需要一个已有会话检查输入框手势")
        sessions.firstMatch.tap()
        let input = app.textViews["composer-input"]
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        let previousDraft = input.value as? String ?? ""
        try XCTSkipUnless(previousDraft.isEmpty, "保留已有草稿，仅在空输入框中检查拖选")
        input.tap()
        input.typeText("你好哈哈哈 selection gesture")
        let draft = input.value as? String
        defer {
            if input.exists, input.isHittable {
                // 点击末行右侧空白，将光标移到末尾后清理测试草稿。
                input.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.9)).tap()
                input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: (draft ?? "").count))
            }
        }
        let title = app.staticTexts["conversation-page-title"]
        let originalX = input.frame.minX
        let left = input.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.5))
        let right = input.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5))
        // 长按拖选、快速移动光标，以及选择手柄伸出输入卡片的触摸范围。
        for duration in [1.0, 0.05] {
            right.press(forDuration: duration, thenDragTo: left)
            XCTAssertEqual(title.value as? String, "对话")
            XCTAssertEqual(input.frame.minX, originalX, accuracy: 1)
            left.press(forDuration: duration, thenDragTo: right)
            XCTAssertEqual(title.value as? String, "对话")
            XCTAssertEqual(input.frame.minX, originalX, accuracy: 1)
            XCTAssertEqual(input.value as? String, draft)
        }
        let above = input.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0))
            .withOffset(CGVector(dx: 0, dy: -20))
        above.press(forDuration: 0.05, thenDragTo: left)
        XCTAssertEqual(title.value as? String, "对话")
        XCTAssertEqual(input.frame.minX, originalX, accuracy: 1)
    }

    func testOverviewDragDoesNotSwipePageAndBodyStillCanSwipe() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))
        let sessions = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-"))
        try XCTSkipUnless(sessions.firstMatch.waitForExistence(timeout: 10), "需要一个已有会话，只读检查手势")
        let referenceSession = sessions.matching(NSPredicate(format: "label CONTAINS %@", "国内手机")).firstMatch
        (referenceSession.exists ? referenceSession : sessions.firstMatch).tap()
        let viewport = app.collectionViews["conversation-history-viewport"]
        XCTAssertTrue(viewport.waitForExistence(timeout: 10))
        XCTAssertEqual(app.segmentedControls.count, 0)
        let title = app.staticTexts["conversation-page-title"]
        XCTAssertTrue(title.exists)
        XCTAssertLessThan(viewport.frame.minY, title.frame.minY, "消息视口应延伸到顶部毛玻璃后方")
        let glassPreview = XCTAttachment(screenshot: app.screenshot())
        glassPreview.name = "会话顶部毛玻璃"
        glassPreview.lifetime = .keepAlways
        add(glassPreview)
        XCTAssertEqual(title.value as? String, "对话")
        XCTAssertFalse(app.buttons["conversation-page-title"].exists)
        title.tap()
        title.press(forDuration: 1)
        XCTAssertFalse(app.otherElements["conversation-sidebar"].exists)
        XCTAssertEqual(title.value as? String, "对话", "标题不应触发侧栏或切页")
        let firstLeft = app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.55))
        let firstRight = app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.55))
        firstRight.press(forDuration: 0.05, thenDragTo: firstLeft)
        XCTAssertTrue(NSPredicate { _, _ in title.value as? String == "轨迹" }.evaluateAfterWaiting(timeout: 3))
        let duration = app.buttons["trajectory-duration-toggle"]
        XCTAssertTrue(duration.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(duration.frame.minY, title.frame.maxY, "轨迹操作区不能被导航栏遮挡")
        let original = duration.frame
        let frame = app.frame
        // 从摘要和图表两处向右拖，足以触发外层返回“对话”的翻页阈值。
        for y in [original.midY, original.maxY + 30] {
            let start = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.width * 0.35, dy: y))
            let end = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.width * 0.85, dy: y))
            for _ in 0..<2 {
                start.press(forDuration: 0.05, thenDragTo: end)
                XCTAssertEqual(title.value as? String, "轨迹")
                XCTAssertEqual(duration.frame.minX, original.minX, accuracy: 1)
            }
            end.press(forDuration: 0.05, thenDragTo: start)
            XCTAssertEqual(duration.frame.minX, original.minX, accuracy: 1)
        }
        let bodyY = max(original.maxY + 150, frame.height * 0.55)
        let bodyLeft = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.width * 0.25, dy: bodyY))
        let bodyRight = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.width * 0.85, dy: bodyY))
        bodyLeft.press(forDuration: 0.05, thenDragTo: bodyRight)
        XCTAssertEqual(title.value as? String, "对话")
        bodyRight.press(forDuration: 0.05, thenDragTo: bodyLeft)
        XCTAssertEqual(title.value as? String, "轨迹")
        XCTAssertTrue(NSPredicate { _, _ in abs(duration.frame.minX - original.minX) <= 1 }.evaluateAfterWaiting(timeout: 3), "等待分页动画结束后检查位置")

        // 两页仍然常驻，滑动往返后保留轨迹本地状态。
        let wasSelected = duration.isSelected
        duration.tap()
        XCTAssertNotEqual(duration.isSelected, wasSelected)
        bodyLeft.press(forDuration: 0.05, thenDragTo: bodyRight)
        XCTAssertEqual(title.value as? String, "对话")
        bodyRight.press(forDuration: 0.05, thenDragTo: bodyLeft)
        XCTAssertEqual(title.value as? String, "轨迹")
        XCTAssertEqual(duration.isSelected, !wasSelected)
    }
}

final class WorkspaceDrawerUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.exists { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))
    }

    func testRightSwipeFromSettingsOpensDrawerWithoutOpeningSettings() {
        dragRight(from: app.buttons["设置"])
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width, "主界面未右移：\(homeSettings.frame)")
        XCTAssertFalse(app.navigationBars["设置"].exists)
    }

    func testRightSwipeFromWorkspaceMenuOpensDrawerWithoutOpeningMenu() {
        let workspace = app.buttons["选择工作区"]
        XCTAssertTrue(workspace.waitForExistence(timeout: 5))
        let originalY = workspace.frame.midY
        dragRight(from: workspace)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width, "主界面未右移：\(homeSettings.frame)")
        XCTAssertEqual(workspace.frame.midY, originalY, accuracy: 2, "右滑同时触发了纵向滚动")
        XCTAssertFalse(app.buttons["添加工作区"].exists)
    }

    func testRightSwipeFromHostSwitcherOpensDrawerWithoutOpeningHostList() {
        let host = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "当前主机：")).firstMatch
        XCTAssertTrue(host.waitForExistence(timeout: 5))
        dragRight(from: host)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width, "主界面未右移：\(homeSettings.frame)")
        XCTAssertFalse(app.navigationBars["主机"].exists)
    }

    func testRightSwipeFromNewSessionOpensDrawerWithoutCreatingSession() {
        let newSession = app.buttons["新建会话"]
        XCTAssertTrue(newSession.waitForExistence(timeout: 5))
        dragRight(from: newSession)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width, "主界面未右移：\(homeSettings.frame)")
        XCTAssertFalse(app.navigationBars["新建会话"].exists)
    }

    func testRightSwipeFromSearchOpensDrawerWithoutKeyboard() {
        let search = app.textFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        dragRight(from: search)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width, "主界面未右移：\(homeSettings.frame)")
        XCTAssertFalse(app.keyboards.firstMatch.exists)
    }

    func testRightSwipeFromAuthenticationButtonOpensDrawerWithoutMenu() {
        let authentication = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "设备认证")).firstMatch
        XCTAssertTrue(authentication.waitForExistence(timeout: 5))
        dragRight(from: authentication)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width, "主界面未右移：\(homeSettings.frame)")
    }

    func testVerticalSwipeDoesNotOpenDrawer() {
        let start = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.45, dy: 0.68))
        let end = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.45, dy: 0.35))
        start.press(forDuration: 0.05, thenDragTo: end)
        XCTAssertTrue(homeSettings.frame.minX < app.windows.firstMatch.frame.width, "纵向滑动误开侧栏：\(homeSettings.frame)")
        XCTAssertTrue(app.buttons["设置"].exists)
    }

    func testSettingsTapStillOpensSettings() {
        homeSettings.tap()
        XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 3))
    }

    func testTailscaleSettingsCanBeOpenedAndReturnedToRepeatedly() {
        homeSettings.tap()
        XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 5))
        var initialEnabledValue: String?

        for attempt in 0..<3 {
            let entry = app.buttons["tailscale-tunnel-settings-row"]
            for _ in 0..<6 {
                if entry.exists && entry.isHittable { break }
                app.swipeUp()
            }
            XCTAssertTrue(entry.waitForExistence(timeout: 3))
            XCTAssertTrue(entry.isHittable)
            entry.tap()

            let bar = app.navigationBars["Tailscale 内嵌隧道"]
            XCTAssertTrue(bar.waitForExistence(timeout: 5))
            let enabled = app.switches["tunnel-enabled-switch"]
            XCTAssertTrue(enabled.waitForExistence(timeout: 5), "必须呈现完整页面，不能只检查导航标题")
            XCTAssertTrue(app.buttons["tunnel-add-account"].exists)
            if attempt == 0 { initialEnabledValue = enabled.value as? String }
            XCTAssertEqual(enabled.value as? String, initialEnabledValue, "页面往返不得修改隧道开关")

            // 不启用隧道、不新增账号；验证返回与再次进入都能完成。
            bar.buttons.firstMatch.tap()
            XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 5))
            XCTAssertFalse(enabled.exists)
            XCTAssertEqual(app.state, .runningForeground)
        }

        app.navigationBars["设置"].buttons.firstMatch.tap()
        XCTAssertTrue(homeSettings.waitForExistence(timeout: 5))
        XCTAssertTrue(homeSettings.isHittable)
    }

    func testSettingsSecondaryPagesAndStorageDetailsCanReturn() {
        homeSettings.tap()
        let pages = [
            ("network-diagnostics-entry", "网络检测"),
            ("font-size-settings-row", "字体大小"),
            ("storage-space-settings-row", "存储空间"),
            ("log-export-entry", "日志导出与分享")
        ]

        for (identifier, title) in pages {
            settingsEntry(identifier).tap()
            let bar = app.navigationBars[title]
            XCTAssertTrue(bar.waitForExistence(timeout: 5), "无法进入\(title)")
            if identifier == "storage-space-settings-row" {
                for (category, categoryTitle) in [("chats", "聊天记录"), ("images", "图片"),
                                                   ("previews", "文件预览"), ("temporary", "临时文件")] {
                    settingsEntry("storage-category-\(category)").tap()
                    let detailBar = app.navigationBars[categoryTitle]
                    XCTAssertTrue(detailBar.waitForExistence(timeout: 5))
                    XCTAssertTrue(app.buttons["storage-clear-\(category)"].waitForExistence(timeout: 5))
                    // 只验证导航，不清理缓存。
                    detailBar.buttons.firstMatch.tap()
                    XCTAssertTrue(bar.waitForExistence(timeout: 5))
                }
            } else if identifier == "font-size-settings-row" {
                XCTAssertTrue(app.switches["font-size-follow-system"].exists)
            } else if identifier == "log-export-entry" {
                XCTAssertTrue(app.segmentedControls["log-range-picker"].exists)
            }
            bar.buttons.firstMatch.tap()
            XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 5))
            XCTAssertEqual(app.state, .runningForeground)
        }
    }

    func testAppearanceChoiceSurvivesProcessRelaunch() {
        app.terminate()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        defer { XCUIDevice.shared.orientation = .portrait }
        for (index, title) in ["深色", "浅色", "跟随系统"].enumerated() {
            if index == 1 && app.windows.firstMatch.frame.width > 700 {
                XCUIDevice.shared.orientation = .landscapeLeft
            }
            let alert = app.alerts.firstMatch
            if alert.exists { alert.buttons.firstMatch.tap() }
            XCTAssertTrue(homeSettings.waitForExistence(timeout: 10))
            homeSettings.tap()
            settingsEntry("interface-style-settings-row").tap()
            let choice = app.buttons[title].firstMatch
            XCTAssertTrue(choice.waitForExistence(timeout: 5))
            choice.tap()
            XCTAssertTrue(settingsEntry("interface-style-settings-row").label.contains(title))
            app.terminate()
            app.launch()
            if app.alerts.firstMatch.exists { app.alerts.firstMatch.buttons.firstMatch.tap() }
            XCTAssertTrue(homeSettings.waitForExistence(timeout: 10))
            homeSettings.tap()
            let restored = settingsEntry("interface-style-settings-row")
            XCTAssertTrue(restored.label.contains(title), "重启后必须恢复选择：\(title)，实际：\(restored.label)")
            let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            screenshot.name = "重启后界面-\(title)"; screenshot.lifetime = .keepAlways; add(screenshot)
            app.navigationBars["设置"].buttons.firstMatch.tap()
        }
    }

    func testSettingsChoiceMenusReselectWithoutLeavingSettings() {
        homeSettings.tap()
        for (identifier, title, labels) in [("interface-style-settings-row", "界面", ["跟随系统", "浅色", "深色"]),
                                            ("language-settings-row", "语言", ["跟随系统", "简体中文", "English"])] {
            let entry = settingsEntry(identifier)
            let previousLabel = entry.label
            entry.tap()
            let choices = app.buttons.matching(NSPredicate(format: "label IN %@", labels))
            XCTAssertTrue(choices.firstMatch.waitForExistence(timeout: 5))
            XCTAssertTrue(app.navigationBars["设置"].exists, "选择菜单应留在设置页")
            XCTAssertFalse(app.navigationBars[title].exists, "界面和语言不再打开子页面")
            XCTAssertEqual(choices.count, 3)
            if app.frame.width > 700 {
                XCTAssertGreaterThan(choices.firstMatch.frame.midX, app.frame.midX, "iPad 菜单应锚定右侧当前值")
            }
            let screenshotURL = FileManager.default.temporaryDirectory.appendingPathComponent("settings-menu-\(identifier).png")
            try? app.screenshot().pngRepresentation.write(to: screenshotURL)
            print("SETTINGS_MENU_SCREENSHOT: \(screenshotURL.path)")
            let attachment = XCTAttachment(screenshot: app.screenshot())
            attachment.name = "设置-\(title)-菜单"
            attachment.lifetime = .keepAlways
            add(attachment)
            guard let selected = choices.allElementsBoundByIndex.first(where: \.isSelected)
                ?? choices.allElementsBoundByIndex.first(where: { previousLabel.contains($0.label) }) else {
                XCTFail("缺少已选择项")
                return
            }
            selected.tap()
            XCTAssertFalse(choices.firstMatch.waitForExistence(timeout: 1), "选择后菜单应关闭")
            XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 5))
            XCTAssertEqual(settingsEntry(identifier).label, previousLabel)
        }
    }

    func testConnectedDefaultSettingsPagesCanReturn() throws {
        homeSettings.tap()
        let preset = settingsEntry("agent-preset-settings-row")
        try XCTSkipUnless(preset.isEnabled, "需要已连接网关；不为导航测试修改连接或配对")
        for (identifier, title) in [("agent-preset-settings-row", "Agent 预设"), ("default-model-settings-row", "默认模型")] {
            settingsEntry(identifier).tap()
            let bar = app.navigationBars[title]
            XCTAssertTrue(bar.waitForExistence(timeout: 5))
            bar.buttons.firstMatch.tap()
            XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 5))
        }
    }

    private func settingsEntry(_ identifier: String) -> XCUIElement {
        let entry = app.buttons[identifier]
        for _ in 0..<12 {
            let top = app.navigationBars.firstMatch.frame.maxY
            let bottom = app.frame.maxY - 40
            if entry.exists && entry.isHittable && entry.frame.minY >= top && entry.frame.maxY <= bottom {
                return entry
            }
            // Menu 不会像导航按钮那样自动滚入视口；先让整行可见再点击。
            if entry.exists && entry.frame.midY < top {
                app.swipeDown()
            } else {
                app.swipeUp()
            }
        }
        XCTAssertTrue(entry.exists, "缺少入口：\(identifier)")
        XCTAssertTrue(entry.isHittable, "入口不可点击：\(identifier)")
        return entry
    }

    func testMarkdownLongPressOpensFullScreenSelectionAndRestoresReadingPosition() {
        openFontSizePage()
        let preview = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "调整后的字体大小")).firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: 3))
        let frame = preview.frame
        preview.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.3)).press(forDuration: 0.8)
        let selectText = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "选择文字")).firstMatch
        XCTAssertTrue(selectText.waitForExistence(timeout: 3), "实际长按必须弹出菜单")
        XCTAssertEqual(preview.frame.minX, frame.minX, accuracy: 1)
        XCTAssertEqual(preview.frame.minY, frame.minY, accuracy: 1)
        XCTAssertEqual(preview.frame.width, frame.width, accuracy: 1)
        XCTAssertEqual(preview.frame.height, frame.height, accuracy: 1)
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "实际长按 Markdown 弹出菜单且正文不缩放"
        attachment.lifetime = .keepAlways
        add(attachment)
        selectText.tap()
        let selection = app.textViews["markdown-text-selection"]
        XCTAssertTrue(selection.waitForExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["选择文字"].exists)
        XCTAssertGreaterThan(selection.frame.height, app.windows.firstMatch.frame.height * 0.5, "选择页应使用独立的全屏滚动区域")
        XCTAssertFalse(app.keyboards.firstMatch.exists, "只读选择页不能弹出键盘")
        let pageAttachment = XCTAttachment(screenshot: app.screenshot())
        pageAttachment.name = "独立全屏文字选择页"
        pageAttachment.lifetime = .keepAlways
        add(pageAttachment)
        let selectAll = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "全选")).firstMatch
        XCTAssertTrue(selectAll.waitForExistence(timeout: 3))
        selectAll.tap()
        app.buttons["markdown-selection-close"].tap()
        XCTAssertTrue(preview.waitForExistence(timeout: 3))
        XCTAssertEqual(preview.frame.minX, frame.minX, accuracy: 1)
        XCTAssertEqual(preview.frame.minY, frame.minY, accuracy: 1, "关闭后应恢复原来的阅读位置")
        XCTAssertEqual(preview.frame.width, frame.width, accuracy: 1)
        XCTAssertEqual(preview.frame.height, frame.height, accuracy: 1)
    }

    func testFontSizePreviewUpdatesAndPersistsAfterRelaunch() {
        openFontSizePage()
        let slider = app.sliders["font-size-slider"]
        let followsSystem = app.switches["font-size-follow-system"]
        if followsSystem.value as? String == "1" { tapFontSystemSwitch(followsSystem) }
        let reset = app.buttons["font-size-reset"]
        reset.tap()
        let title = app.staticTexts["font-size-preview-title"]
        XCTAssertTrue(title.exists)
        let initialHeight = title.frame.height
        slider.adjust(toNormalizedSliderPosition: 1)
        XCTAssertTrue(title.frame.height > initialHeight * 1.2)
        XCTAssertEqual(slider.value as? String, "150%")

        tapFontSystemSwitch(followsSystem)
        XCTAssertEqual(followsSystem.value as? String, "1")
        let preview = XCTAttachment(screenshot: app.screenshot())
        preview.lifetime = .keepAlways
        add(preview)
        XCTAssertFalse(slider.isEnabled)
        XCTAssertEqual(title.frame.height, initialHeight, accuracy: 1)
        tapFontSystemSwitch(followsSystem)
        XCTAssertEqual(slider.value as? String, "150%")

        app.navigationBars["字体大小"].buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.navigationBars["设置"].exists)
        XCTAssertFalse(slider.exists)
        app.terminate()
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.exists { alert.buttons.firstMatch.tap() }
        openFontSizePage()
        XCTAssertEqual(slider.value as? String, "150%")
        reset.tap()
        XCTAssertEqual(slider.value as? String, "100%")
        let finalPreview = XCTAttachment(screenshot: app.screenshot())
        finalPreview.name = "字体大小预览页"
        finalPreview.lifetime = .keepAlways
        add(finalPreview)
    }

    private func tapFontSystemSwitch(_ element: XCUIElement) {
        element.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap()
    }

    private func openFontSizePage() {
        homeSettings.tap()
        let entry = app.buttons["font-size-settings-row"]
        for _ in 0..<6 {
            if entry.exists && entry.isHittable { break }
            app.swipeUp()
        }
        XCTAssertTrue(entry.waitForExistence(timeout: 3))
        XCTAssertFalse(app.sliders["font-size-slider"].exists, "设置页只应显示入口")
        entry.tap()
        XCTAssertTrue(app.navigationBars["字体大小"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.sliders["font-size-slider"].exists)
    }

    func testLeftSwipeClosesOpenDrawer() {
        let workspace = app.buttons["选择工作区"]
        XCTAssertTrue(workspace.waitForExistence(timeout: 5))
        dragRight(from: workspace)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width)

        let start = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5))
        let end = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: end)
        XCTAssertTrue(homeSettings.frame.minX < app.windows.firstMatch.frame.width, "侧栏未关闭：\(homeSettings.frame)")
    }

    func testDrawerItemRemainsTappableAfterSwipe() {
        let workspace = app.buttons["选择工作区"]
        XCTAssertTrue(workspace.waitForExistence(timeout: 5))
        dragRight(from: workspace)
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width)
        app.buttons["插件"].tap()
        XCTAssertTrue(app.navigationBars["插件"].waitForExistence(timeout: 3))
    }

    func testLeftSwipeOnDrawerSurfaceClosesWithoutOpeningPlugin() {
        app.buttons["打开侧边栏"].tap()
        XCTAssertTrue(homeSettings.frame.minX > app.windows.firstMatch.frame.width)

        let plugin = app.buttons["插件"]
        XCTAssertTrue(plugin.exists)
        let start = plugin.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5))
        let end = plugin.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: end)

        XCTAssertTrue(homeSettings.frame.minX < app.windows.firstMatch.frame.width, "在侧栏上左滑未关闭")
        XCTAssertFalse(app.navigationBars["插件"].exists, "左滑误触发插件入口")
    }

    func testSmallSlowLeftDragKeepsDrawerOpenAndAllowsNextClose() {
        app.buttons["打开侧边栏"].tap()
        let closeControl = app.buttons["关闭侧边栏"]
        XCTAssertTrue(closeControl.exists)
        let openX = closeControl.frame.minX
        XCTAssertTrue(openX > app.windows.firstMatch.frame.width * 0.7)

        let start = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.6))
        let end = start.withOffset(CGVector(dx: -16, dy: 0))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.5)
        let returnedToOpen = XCTNSPredicateExpectation(
            predicate: NSPredicate { _, _ in abs(closeControl.frame.minX - openX) <= 2 },
            object: nil
        )
        let result = XCTWaiter.wait(for: [returnedToOpen], timeout: 3)
        if result != .completed {
            let screenshot = XCTAttachment(screenshot: app.screenshot())
            screenshot.lifetime = .keepAlways
            add(screenshot)
        }
        XCTAssertEqual(result, .completed, "短距离左滑应回到打开位置")

        app.buttons["关闭侧边栏"].tap()
        XCTAssertTrue(homeSettings.frame.minX < app.windows.firstMatch.frame.width, "拖动后关闭层丢失")
        homeSettings.tap()
        XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 3))
    }

    // 拖到实际窗口边缘，避免平板右上角按钮只移动十余点而未达到开栏阈值。
    private func dragRight(from element: XCUIElement) {
        let start = element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let end = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.995, dy: start.screenPoint.y / app.windows.firstMatch.frame.height))
        start.press(forDuration: 0.05, thenDragTo: end)
    }

    private var homeSettings: XCUIElement { app.buttons["设置"] }
}

final class ScheduledTasksToolbarUITests: XCTestCase {
    func testSearchAndFilterUseSeparateToolbarItems() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["打开侧边栏"].waitForExistence(timeout: 10))
        app.buttons["打开侧边栏"].tap()
        app.buttons["定时任务"].tap()
        XCTAssertTrue(app.navigationBars["定时任务"].waitForExistence(timeout: 5))

        let search = app.buttons["scheduled-tasks-search"]
        let filter = app.segmentedControls["scheduled-tasks-status-tabs"]
        let more = app.buttons["scheduled-tasks-more"]
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        XCTAssertTrue(search.isHittable)
        XCTAssertTrue(filter.isHittable)
        XCTAssertFalse(app.buttons["scheduled-tasks-filter"].exists)
        XCTAssertTrue(more.isHittable)
        XCTAssertFalse(app.buttons["scheduled-tasks-create"].exists)
        XCTAssertFalse(search.frame.intersects(more.frame))
        XCTAssertGreaterThanOrEqual(filter.frame.minY, search.frame.maxY, "筛选入口必须位于导航栏下方")
        XCTAssertFalse(search.frame.intersects(filter.frame), "搜索和筛选不能互相重叠")
        let window = app.windows.firstMatch.frame
        for button in [search, filter, more] {
            XCTAssertGreaterThanOrEqual(button.frame.minX, window.minX)
            XCTAssertLessThanOrEqual(button.frame.maxX, window.maxX)
        }
        if #available(iOS 27.1, *), UIDevice.current.name.contains("Duo"), window.width > window.height {
            XCTAssertEqual(search.frame.midX, more.frame.midX, accuracy: 3)
            XCTAssertGreaterThan(abs(search.frame.midY - more.frame.midY), 35)
        }

        more.tap()
        XCTAssertTrue(app.buttons["添加定时任务"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["删除已结束的定时任务"].exists)
        XCTAssertLessThan(app.buttons["添加定时任务"].frame.minY,
                          app.buttons["删除已结束的定时任务"].frame.minY)
        let menuScreenshot = XCTAttachment(screenshot: app.screenshot())
        menuScreenshot.name = "定时任务更多菜单"
        menuScreenshot.lifetime = .keepAlways
        add(menuScreenshot)
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75)).tap()

        for title in ["已开启", "已暂停", "已结束", "全部"] {
            let tab = filter.buttons[title]
            XCTAssertTrue(tab.exists)
            tab.tap()
            XCTAssertTrue(tab.isSelected)
        }
        search.tap()
        let field = app.textFields["搜索定时任务"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertGreaterThan(field.frame.width, 80, "输入框需要保留横向输入空间")
        XCTAssertGreaterThanOrEqual(field.frame.minX, window.minX)
        XCTAssertLessThanOrEqual(field.frame.maxX, window.maxX)
        app.buttons["关闭搜索"].tap()
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        XCTAssertTrue(filter.isHittable)
        XCTAssertTrue(more.isHittable)
        let toolbarScreenshot = XCTAttachment(screenshot: app.screenshot())
        toolbarScreenshot.name = "定时任务四项状态切换栏"
        toolbarScreenshot.lifetime = .keepAlways
        add(toolbarScreenshot)
    }
}

final class WorkspaceSafeAreaUITests: XCTestCase {
    func testHomeControlsAdaptToAvailableWindowAndRemainUsable() throws {
        continueAfterFailure = false
        // 姿态由 Device Hub 驱动，本用例检查当前真实窗口。
        let isDuo = UIDevice.current.name.contains("Duo")
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))

        // Duo 的根应用范围与实际窗口坐标不同，控件边界以窗口为准。
        let window = app.windows.firstMatch.frame
        let settings = app.buttons["设置"]
        let authentication = app.buttons.matching(
            NSPredicate(format: "label BEGINSWITH %@", "设备认证")
        ).firstMatch
        let workspace = app.buttons["选择工作区"]
        let search = app.textFields.firstMatch
        XCTAssertTrue(settings.waitForExistence(timeout: 5))
        XCTAssertTrue(authentication.isHittable)
        XCTAssertTrue(workspace.isHittable)
        XCTAssertTrue(search.exists)
        XCTAssertEqual(
            app.buttons.matching(NSPredicate(format: "label == %@", "设置")).count,
            1, "入口不能同时出现在页头和系统栏"
        )
        for element in [settings, authentication, workspace, search] {
            XCTAssertGreaterThanOrEqual(element.frame.minX, window.minX)
            XCTAssertLessThanOrEqual(element.frame.maxX, window.maxX)
        }
        if #available(iOS 27.1, *), isDuo, window.width > window.height {
            XCTAssertEqual(settings.frame.midX, authentication.frame.midX, accuracy: 3)
            XCTAssertGreaterThan(abs(settings.frame.midY - authentication.frame.midY), 35)
            XCTAssertTrue(
                settings.frame.minX >= max(workspace.frame.maxX, search.frame.maxX) ||
                settings.frame.maxX <= min(workspace.frame.minX, search.frame.minX),
                "竖向系统栏必须与正文分开，左右侧分别适配"
            )
        }
        if !isDuo {
            let image = XCTAttachment(screenshot: app.screenshot())
            image.name = "首页安全区 \(UIDevice.current.name) \(window.size)"
            image.lifetime = .keepAlways
            add(image)
        }

        let settingsX = settings.frame.minX
        app.buttons["打开侧边栏"].tap()
        let close = app.buttons["关闭侧边栏"]
        XCTAssertTrue(close.waitForExistence(timeout: 5))
        close.tap()
        XCTAssertTrue(NSPredicate { _, _ in
            abs(settings.frame.minX - settingsX) <= 1
        }.evaluateAfterWaiting(timeout: 5), "等待抽屉回位后再点击认证入口")
        authentication.tap()
        XCTAssertTrue(app.buttons["手动输入配对信息"].waitForExistence(timeout: 5))
        app.buttons["手动输入配对信息"].tap()
        XCTAssertTrue(app.navigationBars["设备认证"].waitForExistence(timeout: 5))
        app.buttons["完成"].tap()
        settings.tap()
        let settingsBar = app.navigationBars["设置"]
        XCTAssertTrue(settingsBar.waitForExistence(timeout: 5))
        // Duo 的返回按钮位于竖向系统栏，不一定是 NavigationBar 的子元素。
        let back = settingsBar.buttons.firstMatch.exists
            ? settingsBar.buttons.firstMatch
            : app.buttons.matching(NSPredicate(
                format: "identifier == %@ OR identifier == %@ OR label == %@ OR label == %@",
                "BackButton", "Back", "返回", "Back"
            )).firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 5), app.debugDescription)
        back.tap()
        XCTAssertTrue(app.buttons["选择工作区"].waitForExistence(timeout: 5))
    }
}

/// 在 iPad 上检查实际控件边界和旋转后的重排，避免退回手机兼容窗口。
final class TabletAdaptiveLayoutUITests: XCTestCase {
    func testLargeScreenSidebarButtonWorksAcrossRotation() throws {
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))
        try XCTSkipIf(app.frame.width < 600, "需要大屏窗口")
        let sessions = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-"))
        try XCTSkipUnless(sessions.firstMatch.waitForExistence(timeout: 10), "需要已有会话")
        let currentID = String(sessions.firstMatch.identifier.dropFirst("workspace-session-".count))
        sessions.firstMatch.tap()
        let viewport = app.collectionViews["conversation-history-viewport"]
        XCTAssertTrue(viewport.waitForExistence(timeout: 10))
        for orientation in [UIDeviceOrientation.portrait, .landscapeLeft] {
            XCUIDevice.shared.orientation = orientation
            let landscape = orientation != .portrait
            XCTAssertTrue(NSPredicate { _, _ in (app.frame.width > app.frame.height) == landscape }.evaluateAfterWaiting(timeout: 5))
            let title = app.staticTexts["conversation-page-title"]
            XCTAssertTrue(title.waitForExistence(timeout: 5))
            XCTAssertFalse(app.buttons["conversation-page-title"].exists)
            XCTAssertFalse(app.images["conversation-title-chevron"].exists)
            let original = viewport.frame
            title.tap()
            XCTAssertFalse(app.otherElements["conversation-sidebar"].exists)
            XCTAssertEqual(viewport.frame, original)
            app.buttons["conversation-sidebar-toggle"].tap()
            XCTAssertTrue(app.otherElements["conversation-sidebar"].waitForExistence(timeout: 5))
            app.buttons["conversation-sidebar-session-\(currentID)"].firstMatch.tap()
            XCTAssertTrue(NSPredicate { _, _ in !app.otherElements["conversation-sidebar"].exists }.evaluateAfterWaiting(timeout: 5))
        }
    }

    func testTabletWorkspaceRotationAndSecondaryPages() throws {
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        defer { XCUIDevice.shared.orientation = .portrait }
        let systemAlert = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch
        if systemAlert.waitForExistence(timeout: 5) { systemAlert.buttons.firstMatch.tap() }
        let alert = app.alerts.firstMatch
        if alert.exists { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))
        try XCTSkipIf(app.frame.width < 700, "此用例需要 iPad 原生窗口")

        for orientation in [UIDeviceOrientation.portrait, .landscapeLeft, .landscapeRight] {
            XCUIDevice.shared.orientation = orientation
            let landscape = orientation != .portrait
            XCTAssertTrue(NSPredicate { _, _ in
                (app.frame.width > app.frame.height) == landscape
            }.evaluateAfterWaiting(timeout: 5))
            let workspace = app.buttons["选择工作区"]
            let search = app.textFields.firstMatch
            XCTAssertTrue(workspace.waitForExistence(timeout: 3))
            XCTAssertTrue(search.exists)
            for element in [workspace, search, app.buttons["新建会话"], app.buttons["设置"]] {
                XCTAssertTrue(element.isHittable, "旋转后控件不可用：\(element)")
                XCTAssertGreaterThanOrEqual(element.frame.minX, app.frame.minX)
                XCTAssertLessThanOrEqual(element.frame.maxX, app.frame.maxX)
            }
            // 13 英寸横竖屏都应利用原生宽度；横屏两栏的搜索框位于工作区右侧。
            if landscape {
                XCTAssertGreaterThan(search.frame.minX, workspace.frame.maxX)
            }
            let image = XCTAttachment(screenshot: app.screenshot())
            image.name = "iPad 首页 \(orientation.rawValue)"
            image.lifetime = .keepAlways
            add(image)
        }

        app.buttons["设置"].tap()
        let settingsBar = app.navigationBars["设置"]
        XCTAssertTrue(settingsBar.waitForExistence(timeout: 5))
        XCTAssertEqual(settingsBar.frame.width, app.frame.width, accuracy: 2)
        settingsBar.buttons.element(boundBy: 0).tap()
        app.buttons["打开侧边栏"].tap()
        app.buttons["插件"].tap()
        XCTAssertTrue(app.navigationBars["插件"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.navigationBars["插件"].frame.width, app.frame.width, accuracy: 2)
        app.navigationBars["插件"].buttons.element(boundBy: 0).tap()
        app.buttons["打开侧边栏"].tap()
        app.buttons["定时任务"].tap()
        XCTAssertTrue(app.navigationBars["定时任务"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.navigationBars["定时任务"].frame.width, app.frame.width, accuracy: 2)
    }
}

private extension NSPredicate {
    func evaluateAfterWaiting(timeout: TimeInterval) -> Bool {
        XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: self, object: nil)], timeout: timeout) == .completed
    }
}

/// 手机和平板共用返回按钮旁的侧边栏入口，保留原会话视口和菜单操作。
final class ConversationSidebarToolbarUITests: XCTestCase {
    @MainActor
    func testLiveTitleChangesWithoutLeavingConversation() throws {
        let env = ProcessInfo.processInfo.environment
        guard let id = env["DSH_TITLE_SESSION"], let expected = env["DSH_EXPECT_TITLE"] else {
            throw XCTSkip("需指定已配对会话及另一端将设置的标题")
        }
        continueAfterFailure = false
        let app = XCUIApplication()
        let tablet = UIDevice.current.userInterfaceIdiom == .pad
        if tablet { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryXXXL"] }
        defer { if tablet { XCUIDevice.shared.orientation = .portrait } }
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let row = app.buttons["workspace-session-" + id]
        XCTAssertTrue(row.waitForExistence(timeout: 25))
        row.tap()
        let title = app.staticTexts["conversation-page-title"].firstMatch
        let viewport = app.collectionViews["conversation-history-viewport"]
        XCTAssertTrue(viewport.waitForExistence(timeout: 15))
        let original = title.label
        XCTAssertNotEqual(original, expected)
        for value in [expected, original] {
            XCTAssertTrue(NSPredicate { _, _ in
                viewport.exists && title.exists && title.label == value
            }.evaluateAfterWaiting(timeout: 75))
            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            shot.name = value == expected ? "收到改名" : "恢复原标题"
            shot.lifetime = .keepAlways
            add(shot)
            if tablet && value == expected {
                XCUIDevice.shared.orientation = .landscapeLeft
                XCTAssertTrue(NSPredicate { _, _ in app.frame.width > app.frame.height }.evaluateAfterWaiting(timeout: 8))
            }
        }
    }

    @MainActor
    func testLiveSessionFork() throws {
        let env = ProcessInfo.processInfo.environment
        guard let sourceID = env["DSH_FORK_SESSION"], !sourceID.isEmpty else { throw XCTSkip("需指定已配对的分支测试会话") }
        continueAfterFailure = false
        let app = XCUIApplication()
        if env["DSH_FORK_LARGE"] == "1" {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryXXXL"]
        }
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let row = app.buttons["workspace-session-" + sourceID]
        if app.buttons["bot.start-chat"].waitForExistence(timeout: 3) {
            app.buttons["打开侧边栏"].firstMatch.tap()
            app.buttons["切换到工作模式"].tap()
        }
        XCTAssertTrue(row.waitForExistence(timeout: 20))
        row.tap()
        XCTAssertTrue(app.collectionViews["conversation-history-viewport"].waitForExistence(timeout: 10))
        func capture(_ name: String) {
            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            shot.name = name
            shot.lifetime = .keepAlways
            add(shot)
        }
        let button = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'message-fork-'")).firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 20))
        let boundary = app.descendants(matching: .any)["inherited-history-boundary"].firstMatch
        if env["DSH_FORK_INHERITED"] == "1" { XCTAssertTrue(boundary.waitForExistence(timeout: 8)) }
        capture("操作栏")
        if env["DSH_FORK_ROTATE"] == "1", UIDevice.current.userInterfaceIdiom == .pad {
            defer { XCUIDevice.shared.orientation = .portrait }
            XCUIDevice.shared.orientation = .landscapeLeft
            XCTAssertTrue(NSPredicate { _, _ in app.frame.width > app.frame.height }.evaluateAfterWaiting(timeout: 8))
            XCTAssertTrue(button.waitForExistence(timeout: 8))
            capture("横屏操作栏")
        }
        guard env["DSH_CREATE_FORK"] == "1" else { return }
        let title = app.staticTexts["conversation-page-title"].firstMatch
        let original = title.label
        let anchor = button.identifier
        button.tap()
        XCTAssertTrue(NSPredicate { _, _ in
            title.exists && title.label != original && button.exists && button.identifier != anchor
        }.evaluateAfterWaiting(timeout: 30))
        XCTAssertTrue(boundary.waitForExistence(timeout: 8))
        capture("新分支")
    }

    func testAdaptiveToolbarEntryPreservesConversation() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))
        let sessions = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "workspace-session-"))
        try XCTSkipUnless(sessions.firstMatch.waitForExistence(timeout: 10), "需要已有会话")
        let currentID = String(sessions.firstMatch.identifier.dropFirst("workspace-session-".count))
        sessions.firstMatch.tap()
        let viewport = app.collectionViews["conversation-history-viewport"]
        XCTAssertTrue(viewport.waitForExistence(timeout: 10))
        let title = app.staticTexts["conversation-page-title"]
        let mode = app.staticTexts["conversation-mode-label"]
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        XCTAssertTrue(mode.waitForExistence(timeout: 5))
        if app.frame.width < 600 {
            XCTAssertGreaterThanOrEqual(mode.frame.minY, title.frame.maxY, "窄屏模式应在标题下方")
        } else {
            XCTAssertGreaterThanOrEqual(mode.frame.minX, title.frame.maxX, "大屏模式应保留在标题右侧")
            XCTAssertEqual(mode.frame.midY, title.frame.midY, accuracy: 3, "大屏应保留单行导航布局")
        }
        XCTAssertFalse(app.buttons["conversation-page-title"].exists)
        XCTAssertFalse(app.images["conversation-title-chevron"].exists)
        title.tap()
        XCTAssertFalse(app.otherElements["conversation-sidebar"].exists)
        let toggle = app.buttons["conversation-sidebar-toggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["conversation-sidebar-floating"].exists)
        // Duo 的返回按钮位于独立系统栏，导航栏里的第一个按钮可能是会话标题。
        let legacyBack = app.buttons["legacy-conversation-back"]
        let nativeBack = app.buttons["BackButton"]
        let back = legacyBack.exists ? legacyBack : (nativeBack.exists ? nativeBack : app.navigationBars.buttons.element(boundBy: 0))
        if legacyBack.exists {
            XCTAssertGreaterThanOrEqual(back.frame.minX, app.frame.minX + 11)
            XCTAssertEqual(title.frame.minX - back.frame.maxX, 12, accuracy: 3)
        }
        if app.frame.width < 600 {
            let more = app.buttons["更多"]
            XCTAssertGreaterThanOrEqual(toggle.frame.minX, title.frame.maxX)
            XCTAssertLessThanOrEqual(toggle.frame.maxX, more.frame.minX)
            XCTAssertEqual(more.frame.midY, toggle.frame.midY, accuracy: 2)
        }
        XCTAssertTrue(toggle.isHittable)
        let original = viewport.frame
        let sidebar = app.otherElements["conversation-sidebar"].firstMatch
        func capture(_ name: String) {
            let attachment = XCTAttachment(screenshot: app.screenshot())
            attachment.name = name
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        capture("独立侧栏按钮与两行标题模式")
        toggle.tap()
        XCTAssertTrue(sidebar.waitForExistence(timeout: 5))
        capture("导航栏入口展开侧边栏")
        XCTAssertEqual(viewport.frame.width, original.width, accuracy: 1)
        sidebar.buttons["连接器"].tap()
        XCTAssertTrue(app.navigationBars["连接器"].waitForExistence(timeout: 5), "会话侧栏的连接器必须进入设置页")
        XCTAssertTrue(app.buttons["connector-registration-link"].exists)
        XCTAssertFalse(sidebar.exists, "导航前应关闭侧栏")
        capture("会话侧栏进入连接器设置")
        app.navigationBars["连接器"].buttons.firstMatch.tap()
        XCTAssertTrue(viewport.waitForExistence(timeout: 5), "返回后应回到原会话")
        XCTAssertEqual(viewport.frame, original)
        toggle.tap()
        XCTAssertTrue(sidebar.waitForExistence(timeout: 5))
        let current = app.buttons["conversation-sidebar-session-\(currentID)"].firstMatch
        XCTAssertTrue(current.waitForExistence(timeout: 5))
        current.tap()
        XCTAssertTrue(NSPredicate { _, _ in !sidebar.exists }.evaluateAfterWaiting(timeout: 5))
        XCTAssertEqual(viewport.frame, original)
        toggle.tap()
        XCTAssertTrue(sidebar.waitForExistence(timeout: 5))
        let leftSpace = max(0, sidebar.frame.minX - viewport.frame.minX)
        let rightSpace = max(0, viewport.frame.maxX - sidebar.frame.maxX)
        let outsideX = leftSpace > rightSpace ? leftSpace / 2 : viewport.frame.width - rightSpace / 2
        viewport.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: outsideX, dy: viewport.frame.height / 2)).tap()
        XCTAssertTrue(NSPredicate { _, _ in !sidebar.exists }.evaluateAfterWaiting(timeout: 5))
        app.buttons["更多"].tap()
        XCTAssertTrue(app.buttons["工作区文件"].waitForExistence(timeout: 3))
        viewport.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)).tap()
        back.tap()
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 5))
    }
}

final class LogExportUITests: XCTestCase {
    func testSingleSettingsEntryAndIndependentDateAndTimeSelection() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) { alert.buttons.firstMatch.tap() }
        let settings = app.buttons["设置"]
        XCTAssertTrue(settings.waitForExistence(timeout: 10))
        settings.tap()
        let entry = app.buttons["log-export-entry"]
        for _ in 0..<6 {
            if entry.exists && entry.isHittable { break }
            app.swipeUp()
        }
        XCTAssertTrue(entry.waitForExistence(timeout: 3))
        XCTAssertFalse(app.buttons["export-logs"].exists)
        XCTAssertFalse(app.buttons["share-logs"].exists)
        entry.tap()
        XCTAssertTrue(app.navigationBars["日志导出与分享"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.buttons["log-save"].exists)
        XCTAssertTrue(app.buttons["log-share"].exists)
        let toolbar = app.navigationBars["日志导出与分享"]
        let save = toolbar.buttons["log-save"]
        let share = toolbar.buttons["log-share"]
        XCTAssertTrue(save.exists)
        XCTAssertTrue(share.exists)
        XCTAssertGreaterThan(save.frame.midX, toolbar.frame.midX)
        XCTAssertGreaterThan(share.frame.midX, save.frame.midX)
        let back = toolbar.buttons.element(boundBy: 0)
        for button in [save, share] {
            XCTAssertEqual(button.frame.width, button.frame.height, accuracy: 1, "工具栏按钮应为圆形")
            XCTAssertEqual(button.frame.width, back.frame.width, accuracy: 1, "工具栏按钮宽度应与返回按钮一致")
            XCTAssertEqual(button.frame.height, back.frame.height, accuracy: 1, "工具栏按钮高度应与返回按钮一致")
        }
        XCTAssertEqual(save.staticTexts.count, 0, "导出按钮只显示图标")
        XCTAssertEqual(share.staticTexts.count, 0, "分享按钮只显示图标")
        XCTAssertEqual(app.buttons.matching(identifier: "log-save").count, 1)
        XCTAssertEqual(app.buttons.matching(identifier: "log-share").count, 1)
        let ranges = app.segmentedControls["log-range-picker"]
        XCTAssertTrue(ranges.exists, "时间范围必须使用系统分段控件")
        XCTAssertEqual(ranges.buttons.count, 4)
        ranges.buttons["今天"].tap()
        XCTAssertTrue(ranges.buttons["今天"].isSelected)
        ranges.buttons["1小时"].tap()
        XCTAssertTrue(ranges.buttons["1小时"].isSelected)
        let originalTime = app.buttons["log-start-time"].value as? String
        XCTAssertNotNil(originalTime?.range(of: #"^\d{2}:00$"#, options: .regularExpression), "时间必须为整点")
        attach(app, "日志导出主页面")
        save.tap()
        let cancelExport = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label IN %@", ["取消", "Cancel"])).firstMatch
        XCTAssertTrue(cancelExport.waitForExistence(timeout: 10), "导出应打开系统文件面板")
        attach(app, "日志保存面板")
        if cancelExport.isHittable {
            cancelExport.tap()
        } else {
            // 新系统文件面板可能仅暴露不可点击的取消占位节点，使用系统下拉关闭手势。
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.08))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9)))
        }
        let returned = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: save)
        XCTAssertEqual(XCTWaiter.wait(for: [returned], timeout: 5), .completed)
        XCTAssertTrue(ranges.isEnabled)
        XCTAssertEqual(app.buttons["log-start-time"].value as? String, originalTime)
        share.tap()
        let closeShare = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label IN %@", ["关闭", "Close"])).firstMatch
        if closeShare.waitForExistence(timeout: 5) && closeShare.isHittable {
            attach(app, "日志分享面板")
            closeShare.tap()
        } else {
            app.swipeDown()
        }
        let returnedFromShare = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: save)
        XCTAssertEqual(XCTWaiter.wait(for: [returnedFromShare], timeout: 5), .completed)
        XCTAssertTrue(ranges.isEnabled)
        XCTAssertEqual(app.buttons["log-start-time"].value as? String, originalTime)
        app.buttons["log-start-date"].tap()
        XCTAssertTrue(app.staticTexts["开始日期"].waitForExistence(timeout: 3))
        attach(app, "日志日期选择")
        app.buttons["取消"].tap()
        app.buttons["log-start-time"].tap()
        XCTAssertTrue(app.staticTexts["开始时间"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.pickers["log-native-hour-picker"].exists)
        XCTAssertEqual(app.pickerWheels.count, 1, "时间选择器只保留小时一列")
        XCTAssertFalse(app.datePickers.firstMatch.exists, "不应出现分钟选择器")
        attach(app, "日志时间选择")
        app.buttons["取消"].tap()
        XCTAssertTrue(app.buttons["log-share"].exists)
        XCTAssertEqual(app.buttons["log-start-time"].value as? String, originalTime)
        XCTAssertTrue(ranges.buttons["1小时"].isSelected, "取消选择不应改变快捷范围")
        app.buttons["log-end-time"].tap()
        XCTAssertTrue(app.navigationBars["结束时间"].waitForExistence(timeout: 3))
        XCTAssertEqual(app.pickerWheels.count, 1)
        app.pickerWheels.firstMatch.adjust(toPickerWheelValue: "01:00")
        app.buttons["完成"].tap()
        XCTAssertEqual(app.buttons["log-end-time"].value as? String, "01:00")
        XCTAssertTrue(ranges.buttons["自定义"].isSelected, "手动确认时间后切换到自定义范围")
    }
    private func attach(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}

final class PhoneConnectorsUITests: XCTestCase {
    func testCapabilityDetailsOpenFromRealRowTapsAndReopenAfterDismissal() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_CONNECTOR_SHEET_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 2) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        let entry = app.buttons["connector-registered-capabilities"]
        XCTAssertTrue(entry.waitForExistence(timeout: 8))
        entry.tap()
        let listHeader = app.buttons["connector-capabilities-close"]
        let calendar = app.buttons["connector-registered-module-calendar"]
        XCTAssertTrue(calendar.waitForExistence(timeout: 5))
        for module in ["calendar", "photos", "music", "health", "location", "calendar"] {
            let row = app.buttons["connector-registered-module-\(module)"]
            for _ in 0..<3 where !row.isHittable { app.swipeUp() }
            let listTop = listHeader.frame.minY
            row.tap()
            let close = app.buttons["connector-capabilities-detail-close"]
            XCTAssertTrue(close.waitForExistence(timeout: 5), "实际点击 \(module) 必须弹出详情")
            if module == "health" {
                XCTAssertTrue(app.staticTexts["读取健康与活动摘要"].exists)
            }
            let screenshot = XCTAttachment(screenshot: app.screenshot())
            screenshot.name = "native-glass-detail-\(module)"; screenshot.lifetime = .keepAlways; add(screenshot)
            if module == "location" {
                let mediumTop = close.frame.minY
                let handle = try XCTUnwrap(app.buttons.matching(NSPredicate(format: "label == %@", "表单控制柄")).allElementsBoundByIndex.last)
                XCTAssertTrue(handle.exists)
                handle.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.2, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)))
                XCTAssertLessThan(close.frame.minY, mediumTop - 100, "位置详情支持原生手势上拉展开")
                let expanded = XCTAttachment(screenshot: app.screenshot())
                expanded.name = "native-glass-location-expanded"; expanded.lifetime = .keepAlways; add(expanded)
                // 在长列表中滚动到末项，不要求默认高度容纳全部工具。
                for _ in 0..<3 where !app.staticTexts["删除应用内地点"].isHittable { app.swipeUp() }
                XCTAssertTrue(app.staticTexts["删除应用内地点"].isHittable)
                close.tap()
            } else if module == "photos" {
                close.swipeDown()
            } else { close.tap() }
            XCTAssertTrue(row.waitForExistence(timeout: 5))
            XCTAssertTrue(row.isHittable, "详情关闭后能力列表应可交互")
            XCTAssertEqual(listHeader.frame.minY, listTop, accuracy: 2)
        }
        app.buttons["connector-capabilities-close"].tap()
        XCTAssertTrue(entry.waitForExistence(timeout: 5))
        entry.tap()
        app.buttons["connector-registered-module-calendar"].tap()
        XCTAssertTrue(app.buttons["connector-capabilities-detail-close"].waitForExistence(timeout: 5))
    }

    func testComputerUseDoesNotRequireConnectorSwitches() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_CONNECTOR_SHEET_UI_TEST"] = "1"
        app.launchEnvironment["DSH_COMPUTER_CONNECTORS_TEST"] = "1"
        let device = XCUIDevice.shared
        defer { device.orientation = .portrait }
        for large in [false, true] {
            device.orientation = .portrait
            app.launchArguments = large
                ? ["-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"]
                : ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
            app.launch()
            let entry = app.buttons["connector-registration-link"]
            XCTAssertTrue(entry.waitForExistence(timeout: 8))
            XCTAssertTrue(app.switches["connector-toggle-calendar"].firstMatch.exists)
            XCTAssertFalse(app.switches["connector-toggle-computerPreview"].firstMatch.exists)
            XCTAssertFalse(app.switches["connector-toggle-computerHandoff"].firstMatch.exists)
            XCTAssertFalse(app.staticTexts[large ? "Computer use" : "电脑操作"].exists)
            for orientation in [UIDeviceOrientation.portrait, .landscapeLeft] {
                device.orientation = orientation
                let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
                shot.name = (large ? "large" : "normal") + (orientation == .portrait ? "Portrait" : "Landscape")
                shot.lifetime = .keepAlways
                add(shot)
            }
            entry.tap()
            XCTAssertTrue(app.buttons["connector-registered-capabilities"].waitForExistence(timeout: 5))
            app.terminate()
        }
    }

    func testDrawerOpensLocalConnectors() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let alert = app.alerts.firstMatch
        if alert.exists { alert.buttons.firstMatch.tap() }
        let settings = app.buttons["设置"]
        XCTAssertTrue(settings.waitForExistence(timeout: 10))
        let drawer = app.buttons["打开侧边栏"]
        XCTAssertTrue(drawer.waitForExistence(timeout: 5))
        drawer.tap()
        let connectors = app.buttons["连接器"]
        XCTAssertTrue(connectors.waitForExistence(timeout: 5))
        let iconScreenshot = XCTAttachment(screenshot: app.screenshot())
        iconScreenshot.name = "连接器应用互联图标"; iconScreenshot.lifetime = .keepAlways; add(iconScreenshot)
        connectors.tap()
        XCTAssertTrue(app.navigationBars["连接器"].waitForExistence(timeout: 5))
        let status = app.buttons["connector-registration-link"]
        XCTAssertTrue(status.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["connector-refresh-registration"].exists)
        status.tap()
        XCTAssertTrue(app.navigationBars["连接器状态"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["connector-refresh-registration"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["connector-retry-registration"].exists)
        let statusScreenshot = XCTAttachment(screenshot: app.screenshot())
        statusScreenshot.name = "连接器独立状态页"; statusScreenshot.lifetime = .keepAlways; add(statusScreenshot)
        app.navigationBars["连接器状态"].buttons.firstMatch.tap()
        XCTAssertTrue(app.navigationBars["连接器"].waitForExistence(timeout: 5))
        XCTAssertTrue(status.exists)
        let expected = Set(["calendar", "reminders", "location", "photos", "music", "health", "alarms"].map { "connector-toggle-\($0)" })
        var actual = Set(app.switches.allElementsBoundByIndex.map(\.identifier).filter { $0.hasPrefix("connector-toggle-") })
        for _ in 0..<3 where actual != expected {
            app.swipeUp()
            actual.formUnion(app.switches.allElementsBoundByIndex.map(\.identifier).filter { $0.hasPrefix("connector-toggle-") })
        }
        XCTAssertEqual(actual, expected)
        XCTAssertEqual(app.switches.matching(NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "联系人", "通讯录")).count, 0)
        let screenshot = XCTAttachment(screenshot: app.screenshot())
        screenshot.name = "连接器本机能力"; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}

final class TabletWindowControlsUITests: XCTestCase {
    func testWindowControlsStayAboveNavigationWhenResizedAndTiled() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "需要 iPad 模拟器")
        guard #available(iOS 26.0, *) else { throw XCTSkip("需要 iPadOS 26 窗口模式") }
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .landscapeLeft
        defer { XCUIDevice.shared.orientation = .portrait }
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let alert = system.alerts.firstMatch
        if alert.waitForExistence(timeout: 2) {
            let deny = alert.buttons.matching(NSPredicate(format: "label CONTAINS '不允许' OR label BEGINSWITH 'Don'")).firstMatch
            if deny.exists { deny.tap() }
        }
        XCTAssertTrue(app.buttons["设置"].waitForExistence(timeout: 10))
        app.buttons["设置"].tap()
        let bar = app.navigationBars["设置"]
        XCTAssertTrue(bar.waitForExistence(timeout: 5))
        let screenWidth = system.windows.firstMatch.frame.width
        if app.windows.firstMatch.frame.width > screenWidth * 0.9 {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.995, dy: 0.995)).press(forDuration: 0.3,
                thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.65, dy: 0.8)))
        }
        let controls = system.buttons.matching(NSPredicate(
            format: "identifier BEGINSWITH 'window-controls:' AND label CONTAINS 'Whaleness'"
        )).firstMatch
        XCTAssertTrue(controls.waitForExistence(timeout: 5), "需要启用 iPad 窗口模式")
        func assertTopPlacement() {
            let window = app.windows.firstMatch.frame
            XCTAssertGreaterThanOrEqual(controls.frame.minY, window.minY)
            XCTAssertLessThan(controls.frame.minY - window.minY, 12)
            XCTAssertLessThanOrEqual(controls.frame.maxY, bar.frame.minY)
            XCTAssertTrue(bar.buttons["返回"].isHittable)
            print("iPad 窗口 \(window)，窗口控件 \(controls.frame)，导航栏 \(bar.frame)")
        }
        assertTopPlacement()
        controls.tap()
        system.buttons["Zoom-button"].press(forDuration: 1)
        let tileRight = system.buttons["右"]
        XCTAssertTrue(tileRight.waitForExistence(timeout: 3))
        tileRight.tap()
        app.activate()
        XCTAssertTrue(NSPredicate { _, _ in
            let frame = app.windows.firstMatch.frame
            return frame.width > screenWidth * 0.45 && frame.width < screenWidth * 0.55
                && frame.minX > screenWidth * 0.4
        }.evaluateAfterWaiting(timeout: 15), "应平铺到屏幕右半边；实际窗口 \(app.windows.firstMatch.frame)，屏幕宽度 \(screenWidth)")
        bar.staticTexts["设置"].tap()
        XCTAssertTrue(controls.waitForExistence(timeout: 3))
        assertTopPlacement()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "iPad-window-controls-tiled-right"
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}

final class GatewayHostRowHitTargetUITests: XCTestCase {
    func testHostRowIncludesIconStatusAndBlankPadding() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 2) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        let switcher = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "，切换主机")).firstMatch
        try XCTSkipUnless(switcher.waitForExistence(timeout: 10), "需要已保存的主机验证切换列表")
        let positions: [CGVector] = [.init(dx: 0.02, dy: 0.5), .init(dx: 0.98, dy: 0.5),
                                     .init(dx: 0.5, dy: 0.02), .init(dx: 0.5, dy: 0.98), .init(dx: 0.75, dy: 0.5)]
        for position in positions {
            switcher.tap()
            let current = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "gateway-host-row-")).firstMatch
            XCTAssertTrue(current.waitForExistence(timeout: 5))
            current.coordinate(withNormalizedOffset: position).tap()
            XCTAssertTrue(NSPredicate { _, _ in !current.exists }.evaluateAfterWaiting(timeout: 5), "点击主机 Item 的图标、状态点和留白都应选中并关闭列表")
        }
    }
}

final class GenuiGestureUITests: XCTestCase {
    func testSliderDragStaysOnConversationAndOutsideSwipeStillChangesPage() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_GENUI_GESTURE_UI_TEST"] = "1"
        app.launchArguments += ["-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }
        app.launch()

        assertSliderDrag(in: app)
        if UIDevice.current.userInterfaceIdiom == .pad {
            XCUIDevice.shared.orientation = .landscapeLeft
            let window = app.windows.firstMatch
            XCTAssertTrue(NSPredicate { _, _ in window.frame.width > window.frame.height }.evaluateAfterWaiting(timeout: 5))
            assertSliderDrag(in: app)
        }

        let area = app.descendants(matching: .any)["genui-test-swipe-area"].firstMatch
        XCTAssertTrue(area.exists)
        drag(area, from: 0.85, to: 0.15)
        XCTAssertTrue(app.staticTexts["genui-test-trajectory"].waitForExistence(timeout: 5))
    }

    private func assertSliderDrag(in app: XCUIApplication) {
        let slider = app.sliders["Step"]
        XCTAssertTrue(slider.waitForExistence(timeout: 10))
        slider.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)).tap()
        let beforeValue = slider.value as? String
        let beforeFrame = slider.frame
        drag(slider, from: 0.8, to: 0.15)

        XCTAssertTrue(slider.exists && slider.isHittable, "滑块横拖不能切换到轨迹")
        XCTAssertEqual(slider.frame.minX, beforeFrame.minX, accuracy: 3)
        XCTAssertEqual(slider.frame.minY, beforeFrame.minY, accuracy: 3)
        XCTAssertNotEqual(slider.value as? String, beforeValue, "横拖应改变滑块的值")
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = "GenUI slider gesture fixture"
        shot.lifetime = .keepAlways
        add(shot)
    }

    private func drag(_ element: XCUIElement, from: CGFloat, to: CGFloat) {
        element.coordinate(withNormalizedOffset: CGVector(dx: from, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: element.coordinate(withNormalizedOffset: CGVector(dx: to, dy: 0.5)),
                withVelocity: .slow, thenHoldForDuration: 0.15)
    }
}

final class ConversationGalleryUITests: XCTestCase {
    private func launch(prepend: Bool = false, largeFont: Bool = false) -> XCUIApplication {
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
        let app = XCUIApplication()
        app.launchEnvironment["DSH_CONVERSATION_GALLERY_UI_TEST"] = "1"
        if prepend { app.launchEnvironment["DSH_GALLERY_PREPEND"] = "1" }
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", largeFont ? "1.5" : "1.0", "-appearance.fontFollowsSystem", "NO"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        return app
    }

    private func count(_ text: String, in app: XCUIApplication) {
        let count = app.staticTexts["conversation-gallery-count"]
        XCTAssertTrue(count.waitForExistence(timeout: 5))
        let matches = NSPredicate(format: "label == %@", text)
        expectation(for: matches, evaluatedWith: count)
        waitForExpectations(timeout: 5)
    }

    func testEdgeToEdgePreviewGlassButtonsTapExitAndLongPressSave() {
        let app = launch()
        let open = app.buttons["查看图片"]
        XCTAssertTrue(open.waitForExistence(timeout: 8)); open.tap()
        count("1 / 3", in: app)
        let image = app.images["attachment-preview-image"].firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 5))
        let window = app.windows.firstMatch.frame
        XCTAssertEqual(image.frame.minX, window.minX, accuracy: 1, "预览图片不得添加左右 padding")
        XCTAssertEqual(image.frame.maxX, window.maxX, accuracy: 1)
        let close = app.buttons["image-gallery-close"]
        let download = app.buttons["markdown-image-download"]
        XCTAssertLessThan(close.frame.midX, window.midX)
        XCTAssertGreaterThan(download.frame.midX, window.midX)
        XCTAssertEqual(close.frame.midY, download.frame.midY, accuracy: 1)
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = "无边距直角预览与原生玻璃按钮"; shot.lifetime = .keepAlways; add(shot)
        image.doubleTap()
        XCTAssertTrue(close.exists, "双击缩放不能触发短按退出")
        image.tap()
        XCTAssertTrue(open.waitForExistence(timeout: 5))
        XCTAssertFalse(close.exists)
        open.tap(); count("1 / 3", in: app)
        app.swipeLeft(); count("2 / 3", in: app)
        app.images["attachment-preview-image"].firstMatch.press(forDuration: 0.8)
        let save = app.buttons["保存到相册"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 5), "长按应先弹出保存菜单")
        XCTAssertFalse(app.alerts["保存图片"].exists, "尚未点击菜单时不能保存")
        let menuShot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        menuShot.name = "长按图片的保存菜单"; menuShot.lifetime = .keepAlways; add(menuShot)
        save.tap()
        let permission = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch
        if permission.waitForExistence(timeout: 2) { permission.buttons.allElementsBoundByIndex.last?.tap() }
        let result = app.alerts["保存图片"]
        XCTAssertTrue(result.waitForExistence(timeout: 8), "点击保存菜单后应触发保存")
        XCTAssertTrue(result.staticTexts["已保存到相册"].exists, "点击菜单后应实际保存成功")
        XCTAssertTrue(close.exists, "长按保存不能触发短按退出")
        result.buttons.firstMatch.tap()
        close.tap()
    }

    func testMarkdownBodyImageOpensTheWholeConversationGallery() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_CONVERSATION_GALLERY_UI_TEST"] = "1"
        app.launchEnvironment["DSH_GALLERY_MARKDOWN"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        if app.alerts.firstMatch.waitForExistence(timeout: 1) { app.alerts.firstMatch.buttons.firstMatch.tap() }
        let image = app.buttons["markdown-image-preview-button"].firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 10))
        image.tap()
        count("2 / 3", in: app)
        app.swipeRight(); count("1 / 3", in: app)
        app.swipeLeft(); count("2 / 3", in: app)
        app.swipeLeft(); count("3 / 3", in: app)
        app.buttons["image-gallery-close"].tap()
        XCTAssertTrue(image.waitForExistence(timeout: 5))
    }

    func testSentImageStack() {
        let app = XCUIApplication()
        app.launchEnvironment["DSH_CONVERSATION_GALLERY_UI_TEST"] = "1"
        app.launchEnvironment["DSH_GALLERY_STACK"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        let stack = app.buttons["查看4张图片"]
        XCTAssertTrue(stack.waitForExistence(timeout: 8))
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = "工作模式多图"; shot.lifetime = .keepAlways; add(shot)
        stack.tap()
        count("1 / 4", in: app)
        app.swipeLeft()
        count("2 / 4", in: app)
        app.buttons["image-gallery-close"].tap()
    }

    func testNativeUserImageOpensOtherMessagesAndSurvivesRotation() {
        let app = launch()
        defer { XCUIDevice.shared.orientation = .portrait }
        XCTAssertTrue(app.buttons["查看图片"].waitForExistence(timeout: 8))
        app.buttons["查看图片"].tap()
        count("1 / 3", in: app)
        app.swipeLeft(); count("2 / 3", in: app)
        app.swipeLeft(); count("3 / 3", in: app)
        for orientation in [UIDeviceOrientation.portrait, .landscapeLeft] {
            XCUIDevice.shared.orientation = orientation
            // iPhone 按项目策略固定竖屏；iPad 窗口方向独立于物理屏幕，不以设备方向推断窗口尺寸。
            count("3 / 3", in: app)
            let close = app.buttons["image-gallery-close"]
            XCTAssertTrue(close.isHittable)
            XCTAssertTrue(app.windows.firstMatch.frame.contains(close.frame), "关闭按钮必须位于旋转后的窗口边界内")
            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            shot.name = "会话图片相册 \(orientation.rawValue)"; shot.lifetime = .keepAlways; add(shot)
        }
        app.buttons["image-gallery-close"].tap()
        XCTAssertTrue(app.buttons["查看图片"].waitForExistence(timeout: 5))
    }

    func testAssistantImageOpensUserImageAtLargeFontSize() {
        let app = launch(largeFont: true)
        let image = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "image-3.png")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 8)); image.tap()
        count("2 / 3", in: app)
        app.swipeRight(); count("1 / 3", in: app)
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = "会话相册大字号"; shot.lifetime = .keepAlways; add(shot)
        app.buttons["image-gallery-close"].tap()
        XCTAssertTrue(image.waitForExistence(timeout: 5))
    }

    func testOlderImagesAreInsertedWithoutChangingSelectedImage() {
        let app = launch(prepend: true)
        let image = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "image-3.png")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 8)); image.tap()
        count("2 / 3", in: app)
        count("3 / 4", in: app)
        let current = app.images.matching(NSPredicate(format: "identifier == %@ AND label == %@", "attachment-preview-image", "image-3.png")).firstMatch
        XCTAssertTrue(current.isHittable, "较早图片前插后仍显示原来点击的图片")
        app.swipeRight(); count("2 / 4", in: app)
        app.swipeRight(); count("1 / 4", in: app)
        app.swipeLeft(); count("2 / 4", in: app)
    }
}

final class NotificationSwitchUITests: XCTestCase {
    func testNotificationHelp() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN",
                                "-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }
        app.launch()
        let settings = app.buttons["设置"].firstMatch
        XCTAssertTrue(settings.waitForExistence(timeout: 10))
        settings.tap()
        app.buttons["notification-settings-row"].firstMatch.tap()
        for orientation in [UIDeviceOrientation.portrait, .landscapeLeft] {
            XCUIDevice.shared.orientation = orientation
            let help = app.buttons["故障排查"].firstMatch
            XCTAssertTrue(help.waitForExistence(timeout: 5))
            if !help.isHittable { app.swipeUp() }
            help.tap()
            let alert = app.alerts.firstMatch
            XCTAssertTrue(alert.waitForExistence(timeout: 4))
            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            shot.name = orientation == .portrait ? "HelpPortrait" : "HelpLandscape"
            shot.lifetime = .keepAlways
            add(shot)
            alert.buttons["好"].tap()
            XCTAssertTrue(alert.waitForNonExistence(timeout: 3))
        }
    }

    func testToggleAndRelaunch() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }
        let toggle = app.switches["local-notifications-switch"].firstMatch
        func reveal() {
            for _ in 0..<8 {
                if toggle.exists {
                    let top = app.navigationBars.firstMatch.frame.maxY
                    if toggle.isHittable && toggle.frame.minY >= top && toggle.frame.maxY < app.frame.maxY - 35 { break }
                    if toggle.frame.minY < top { app.swipeDown(); continue }
                }
                app.swipeUp()
            }
            XCTAssertTrue(toggle.isHittable)
        }
        func launchSettings() {
            app.launch()
            let settings = app.buttons["设置"].firstMatch
            XCTAssertTrue(settings.waitForExistence(timeout: 10))
            settings.tap()
            let row = app.buttons["notification-settings-row"].firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 4))
            XCTAssertTrue(row.isHittable)
            XCTAssertLessThan(row.frame.maxY, app.buttons["agent-preset-settings-row"].firstMatch.frame.minY)
            capture("Notifications first")
            row.tap()
            XCTAssertTrue(app.navigationBars["通知"].waitForExistence(timeout: 4))
            XCTAssertTrue(app.switches["notifications-enabled"].firstMatch.exists)
            XCTAssertTrue(app.buttons["send-test-notification"].exists)
            reveal()
        }
        func capture(_ name: String) {
            let screen = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            screen.name = name
            screen.lifetime = .keepAlways
            add(screen)
        }
        func flip(_ toggle: XCUIElement, to expected: String) {
            let track = toggle.switches.firstMatch
            if track.exists { track.tap() }
            else { toggle.coordinate(withNormalizedOffset: CGVector(dx: 1 - 32 / toggle.frame.width, dy: 0.5)).tap() }
            XCTAssertTrue(NSPredicate { _, _ in toggle.value as? String == expected }.evaluateAfterWaiting(timeout: 2))
        }
        let scope = app.buttons["notification-scope"].firstMatch
        func choose(_ label: String) {
            scope.tap()
            let option = app.buttons[label].firstMatch
            XCTAssertTrue(option.waitForExistence(timeout: 3))
            capture("Scope menu")
            option.tap()
            XCTAssertTrue(scope.label.contains(label))
        }
        launchSettings()
        let originalScope = scope.label.contains("全会话订阅") ? "全会话订阅" : "单会话订阅"
        let otherScope = originalScope == "全会话订阅" ? "单会话订阅" : "全会话订阅"
        choose(otherScope)
        let initial = try XCTUnwrap(toggle.value as? String)
        let other = initial == "1" ? "0" : "1"
        capture("Local alert - original")
        flip(toggle, to: other)
        capture("Local alert - toggled")
        let master = app.switches["notifications-enabled"].firstMatch
        let send = app.buttons["send-test-notification"]
        flip(master, to: "0")
        XCTAssertFalse(scope.isEnabled)
        XCTAssertFalse(send.isEnabled)
        XCTAssertFalse(toggle.isEnabled)
        capture("Notifications disabled")
        flip(master, to: "1")
        XCTAssertTrue(send.isEnabled)
        XCTAssertEqual(toggle.value as? String, other)
        if ProcessInfo.processInfo.environment["DSH_TAP_TEST_NOTIFICATION"] == "1" {
            send.tap()
            XCTAssertTrue(app.staticTexts["push-test-result"].waitForExistence(timeout: 24))
            capture("Push test result")
        }
        app.terminate()
        app.launchArguments += ["-appearance.fontScale", "1.5", "-appearance.fontFollowsSystem", "NO"]
        launchSettings()
        XCTAssertEqual(toggle.value as? String, other)
        XCTAssertTrue(scope.label.contains(otherScope))
        capture("Local alert - large")
        XCUIDevice.shared.orientation = .landscapeLeft
        reveal()
        capture("Local alert - landscape before tap")
        choose(originalScope)
        flip(toggle, to: initial)
        capture("Local alert - rotated")
    }
}
