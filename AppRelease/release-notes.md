## 功能更新

- iOS 和 Android 可直接运行工作区 HTML 文件，从文件菜单进入全屏或查看源码。全屏文件名随滚动收起和展开，动画中保持居中。展开后可横向滑动查看长文件名，也可通过边缘左滑退出。
- Android 修复文件预览时正文滚动带动面板抖动、HTML 全屏画面闪烁的问题。Markdown 默认打开渲染预览，最近会话列表的副标题仅显示会话 ID。
- 双端 Bot 对话新增可操作的审批卡片，以及审批结果和错误提示。优化回复气泡、时间和整轮回复的复制操作，并及时刷新列表中的消息摘要和时间。
- 双端优化 Bot 对话中的交互卡片与图片缓存，减少反复打开同一图片时的下载。iOS 修复操作 GenUI 滑块或图表时误切换会话页面的问题，并改进 iOS 26 以下系统的会话导航。
- Android 更新包支持后台下载、通知栏进度和暂停。继续下载时可复用已缓存的部分，也可将 APK 保存到文件。
- Android 调试版使用正式包名，并支持在本机配置测试版本号。更新了双端相关的回归测试和开发说明。

## 必需插件

- 必须安装 [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) `v0.12.5` 或更高版本。
- 安装或升级后，请完整退出并重新启动 `dsh web`。

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.12.5
```

---

## What's New

- Open and run HTML workspace files on iOS and Android. Use the file menu to enter full screen or view the source. The filename stays centered as its badge shrinks and expands while scrolling. Swipe across long names once expanded, or swipe left from the edge to exit.
- On Android, scrolling file contents keeps the preview sheet in place, and full-screen HTML no longer flickers. Markdown opens in rendered preview by default, and recent session subtitles show only the session ID.
- Bot conversations on both platforms have interactive approval cards, approval results, and error notices. Reply bubbles, timestamps, and copying whole replies have been improved. Recent Bot chats update their snippets and timestamps as messages arrive.
- Interactive cards and image caching in Bot chats have been improved on both platforms, reducing repeat downloads. On iOS, interacting with GenUI sliders or charts no longer switches conversation pages, and conversation navigation has been improved on versions earlier than iOS 26.
- Android app updates can download in the background, with progress and pause controls in notifications. Resuming can reuse partial downloads, and APKs can be saved to Files.
- Android debug builds use the release package name and support a locally configurable test version. Regression tests and developer documentation have also been updated.

## Required Plugin

- Install [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) `v0.12.5` or later.
- After installing or upgrading, fully quit and restart `dsh web`.

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.12.5
```
