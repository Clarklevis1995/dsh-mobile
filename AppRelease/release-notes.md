## 功能更新

- **从回复创建分支**。在工作会话中，点按已完成回复下方的分支图标，即可在新会话中接着聊。新会话自动打开，继承到该条回复为止的历史，并标出分界线。原会话保持不变。
- **会话标题实时更新**。自动生成标题或在其他设备改名后，当前页面和会话列表会同步更新。回复仍在生成时也能看到新标题，较早的历史记录不会覆盖新名称。
- **管理 Bot 群聊**。长按首页群聊或打开群聊设置即可改名。还可以在群聊设置中上传新头像或恢复默认头像。一次发送的多张图片会像工作会话一样叠放，点开可按发送顺序浏览。
- **边说边看，左右滑动编辑**。在工作会话和 Bot 聊天中，按住说话可在半透明气泡里查看转写。松手发送，向上滑动取消，向左或向右滑动后松手可先编辑草稿。工作会话添加附件后仍能使用语音输入。
- **整段纠错**。识别结果可以修正前面说过的内容。预览按稳定节奏逐字显示，慢网络下会合并等待中的更新，松手后以完整录音的最终识别结果为准。修复 Android 在轻声续说时预览可能停在前几个字的问题。
- **连接与表格**。减少切换输入方式时重复订阅语音导致的忙碌提示，带请求标识的语音请求超时后可继续使用聊天连接。Android 优化了长回复中表格的复制、放大和横向滑动，平板上的表格能更充分地利用可用宽度。
- **跨端一致性与测试**。两端共用分支定位、标题同步、群资料更新和语音预览逻辑，补充了多语言提示，以及断线重连、迟到的语音结果、长回复和多图浏览等场景的测试。

## 必需插件

请安装或升级 [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) 至 **0.13.1 或更高版本**，然后完整退出并重新启动 `dsh web`。

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.1
```

---

## What's New

- **Branch from a reply.** In a work session, tap the branch icon below a completed reply to continue in a new session. It opens automatically and marks where the inherited history ends. The original conversation stays intact.
- **Live session titles.** Automatically generated titles and names changed on another device now appear in the open conversation and the session list, even while a reply is streaming. Older history no longer overwrites a newer title.
- **Manage Bot groups.** Long-press a group in the home list or open group settings to rename it. Upload a group photo or restore the default in settings. Photos sent together appear in a stack as they do in work sessions. Tap to browse them in order.
- **Preview speech and swipe to edit.** Hold to talk in a work session or Bot chat and follow the transcript in a translucent bubble. Release to send, swipe up to cancel, or swipe left or right and release to edit a draft. Voice input remains available after adding attachments in work sessions.
- **Full transcript corrections.** Recognition can revise earlier words. Text appears at a steady pace, and pending updates are combined on slow connections. The final transcript uses the full recording. Fixed an Android issue where the preview could stop after the first few words when speech became quieter.
- **Connections and tables.** Switching input modes is less likely to trigger a busy error from duplicate speech subscriptions. A timed-out speech request with a request ID can now leave the chat connected. On Android, copying, expanding and scrolling tables horizontally in long replies are more reliable, and tables use more of the available width on tablets.
- **Shared behavior and tests.** Both platforms share the logic for branch points, title updates, group profiles and speech previews. Added localized prompts and tests covering reconnection, late speech results, long replies and photo galleries.

## Required Plugin

Install or upgrade [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) to **0.13.1 or later**, then fully quit and restart `dsh web`.

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.1
```
