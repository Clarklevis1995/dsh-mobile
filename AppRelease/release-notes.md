## 功能更新

- **按住说话，松手发送**。在工作会话和 Bot 聊天中，松手后自动发送最终识别文字，上滑可取消。等待识别时切回键盘可先编辑文字，已有草稿不会被覆盖。识别沿用主机上的语音设置，支持 DeepSeek 云端识别和已配置的本地 SenseVoice。
- **朗读 Agent 回复**。点击回复下方的喇叭即可朗读本轮回答，再点可暂停或继续。朗读会跳过思考过程、工具记录和界面配置。自己发送的消息只保留复制按钮。云端识别和朗读使用主机上的 DeepSeek 登录账号或 API Key，无需在手机上重复登录。录音或朗读文字会提交给 DeepSeek，费用按主机账号或 API Key 结算。
- **宽屏文件分栏**。iPad、Android 平板及展开的折叠屏在窗口足够宽时，可从会话右上角打开工作区。点击会话中的工作区文件也会自动打开右栏。拖动分隔线可调整两栏宽度，窄窗口继续使用单栏预览。精简了文件列表和预览工具栏，为代码、Markdown 和其他文件腾出更多空间。
- **会话排版**。修复了 iOS 调整栏宽时长文本和操作图标被截断的问题。统一了两端回复按钮的大小、间距和对齐方式，让上下文标题与正文左侧对齐，并调整了语音输入文字的垂直位置。
- **插件与网关**。配合 Mobile Gateway 0.13.0 适配 DeepSeek Harness 0.3.0-rc.1 的模型目录和桌面文件接口。插件开关操作遇到短暂断连或超时时，重连后根据最新插件列表确认结果，避免重复提交。网关被禁用时会提示如何处理。
- **跨端一致性与测试**。iOS 和 Android 共用语音收发、分栏尺寸、目录定位和插件状态核对逻辑。补充了多语言提示、协议兼容说明以及语音、分栏布局和重连测试。

## 必需插件

请安装或升级 [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) 至 **0.13.0 或更高版本**，然后完整退出并重新启动 `dsh web`。使用语音功能前，请在主机上启用相应的语音输入和朗读插件。

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.0
```

---

## What's New

- **Hold to talk, release to send.** In work sessions and Bot chats, release to send the final transcript or swipe up to cancel. Switch back to the keyboard while waiting to edit the text first. Existing drafts are preserved. Voice input follows the host settings and supports DeepSeek cloud recognition and locally configured SenseVoice.
- **Listen to Agent replies.** Tap the speaker below a reply to hear the answer for that turn. Tap again to pause or resume. Playback skips reasoning, tool logs and UI configuration. Your own messages keep only the copy action. Cloud transcription and read-aloud use the DeepSeek account or API key on your host without a second sign-in on your phone. Audio or text is sent to DeepSeek and billed to the host account or API key.
- **Side-by-side workspace files.** On iPads, Android tablets and unfolded foldables with enough window space, open the workspace from the top right or tap a workspace file in the conversation. Drag the divider to resize the panes. Narrow windows keep the single-pane preview. A simpler file list and compact toolbar leave more room for code, Markdown and other files.
- **Conversation layout.** Fixed clipped text and action icons when resizing panes on iOS. Both platforms now use consistent reply action sizes, spacing and alignment. Context headings align with the reply text, and the hold-to-talk label is vertically centered.
- **Plugins and gateway.** Mobile Gateway 0.13.0 supports the model catalog and desktop file API changes in DeepSeek Harness 0.3.0-rc.1. After a disconnect or timeout during a plugin toggle, the app checks the latest plugin list on reconnection to confirm the result without repeating the request. The app also explains how to recover when the gateway is disabled.
- **Cross-platform behavior and tests.** iOS and Android share voice handling, pane sizing, folder navigation and plugin state checks. Added localized prompts, protocol compatibility notes and tests for voice, split layouts and reconnection.

## Required Plugin

Install or update [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) to **0.13.0 or later**, then fully quit and restart `dsh web`. Enable the corresponding voice input and read-aloud plugins on the host before using voice features.

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.0
```
