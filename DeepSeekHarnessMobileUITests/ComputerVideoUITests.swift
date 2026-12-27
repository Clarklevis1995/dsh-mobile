import XCTest

final class ComputerVideoUITests: XCTestCase {
    @MainActor
    func testWindowPreview() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["DSH_WINDOW_TEST"] == "1",
                          "需要启动独立的本地视频测试网关")
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["DSH_COMPUTER_VIDEO_UI_TEST"] = "1"
        app.launchArguments += ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        let native = ProcessInfo.processInfo.environment["DSH_WINDOW_NATIVE_TEST"] == "1"
        if native { app.launchEnvironment["DSH_WINDOW_NATIVE_TEST"] = "1" }
        let large = ProcessInfo.processInfo.environment["DSH_WINDOW_LARGE"] == "1"
        if large {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"]
        }
        app.launch()
        let device = XCUIDevice.shared
        let original = device.orientation
        defer { device.orientation = original }
        let landscape = ProcessInfo.processInfo.environment["DSH_WINDOW_LANDSCAPE"].map { $0 == "1" } ?? large
        device.orientation = landscape ? .landscapeLeft : .portrait
        func capture(_ name: String) {
            let remotePrompt = NSPredicate(format: "label CONTAINS 'UU' OR label CONTAINS '结束远控'")
            XCTAssertFalse(app.descendants(matching: .any).matching(remotePrompt).firstMatch.exists, name)
            let image = XCUIScreen.main.screenshot()
            let attachment = XCTAttachment(screenshot: image)
            attachment.lifetime = .keepAlways
            attachment.name = name
            add(attachment)
        }
        func button(_ name: String) -> XCUIElement {
            let target = app.buttons.containing(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
            XCTAssertTrue(target.waitForExistence(timeout: 6), name)
            if !target.isHittable { app.scrollViews.firstMatch.swipeUp() }
            return target
        }
        let card = app.buttons["computer.video.preview"]
        XCTAssertTrue(card.waitForExistence(timeout: 12))
        capture("card")
        card.tap()
        XCTAssertTrue(app.staticTexts["实时画面"].waitForExistence(timeout: 12))
        capture("preview")
        if native { button("关闭").tap(); return }
        button("接管电脑").tap()
        XCTAssertTrue(app.staticTexts["操作完成后，请回到这里交还控制权。"].waitForExistence(timeout: 5))
        capture("pause")
        button("继续观看").tap()
        button("接管电脑").tap()
        button("暂停 Agent 并接管").tap()
        XCTAssertTrue(app.staticTexts["Agent 已暂停"].waitForExistence(timeout: 8))
        capture("paused")
        button("交还给 Agent").tap()
        XCTAssertTrue(app.staticTexts["请先停止操作电脑。"].waitForExistence(timeout: 5))
        capture("resume")
        button("暂不交还").tap()
        button("交还给 Agent").tap()
        button("已停止操作，交还给 Agent").tap()
        XCTAssertTrue(card.waitForExistence(timeout: 12))
        card.tap()
        XCTAssertTrue(app.staticTexts["实时画面"].waitForExistence(timeout: 12))
        button("关闭").tap()
        XCTAssertTrue(card.waitForExistence(timeout: 5))
    }
}
