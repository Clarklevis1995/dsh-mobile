## 功能更新

- **在手机上查看电脑操作**。当 Agent 操作电脑时，可以在工作会话中查看当前窗口快照，点开观看实时画面。支持的设备还可使用系统画中画。网关授予接管权限后，你可以暂停 Agent，在电脑上完成操作后再交还控制权。关闭预览不会暂停任务。
- **Bot 也有消息提醒了**。订阅当前主机后，应用在后台会提醒你查看私聊、群聊和任务完成消息。切到后台时，只补发仍待处理的提问、审批和确认卡片。点按通知可直接打开对应主机和聊天。
- **图片和说明一起发**。工作会话和 Bot 聊天把已发送的图片和文字放在同一条气泡中。单图按实际比例显示，多图叠放，点开即可按顺序浏览。修复了群聊中不同会话的图片可能混淆的问题，并改进了群头像保存和旧版网关的改名提示。
- **带图也能按住说话**。选图后可在发送按钮旁录音，松手将转写与图片一起发送，左右滑动可先编辑，上滑可取消。识别期间增删附件时，需要手动插入转写，避免误发。语音预览会过渡到对应的消息气泡，长段转写和弱网下的更新更平稳。
- **输入框更贴近键盘**。缩小聊天输入框与软键盘之间的空隙。工作会话的上下文用量圆环靠近操作按钮，点开查看用量不会唤起键盘。
- **适配 DeepSeek Harness 0.4.0-rc.1**。搭配新版网关，继续支持会话搜索和文件读取。创建定时任务时能区分共用同一目录的工作区，修改执行频率时保留原目标。修复每日任务时间解析错误和保存成功后仍提示超时的问题。
- **跨端一致性**。iOS 和 Android 共用电脑预览状态、Bot 通知、语音交互和定时任务目标逻辑。更新了多语言提示、连接器权限说明和兼容性文档，补充了重连、通知跳转、长文本、大字号和共享目录等场景的测试。

## 必需插件

请安装或升级 [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) 至 **0.13.3 或更高版本**，然后完整退出并重新启动 `dsh web`。

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.3
```

---

## What's New

- **Watch computer activity from your phone.** When the agent uses your computer, open the current window snapshot in the work chat to watch live, including in Picture in Picture on supported devices. With takeover permission from the gateway, you can pause the agent, make changes on your computer and hand control back. Closing the preview leaves the task running.
- **Get Bot notifications.** Once subscribed to a host, receive background alerts for direct messages, group chats and completed tasks. When the app moves to the background, it only repeats questions, approvals and confirmations that still need your attention. Tap an alert to open the right host and chat.
- **Keep photos with their captions.** Work and Bot chats now show sent photos and text in one bubble. Single images keep their aspect ratio. Tap a stack to browse photos in order. Fixed a mix-up between images from different sessions in group chats and improved group avatar saves and rename guidance for older gateways.
- **Dictate a caption.** With photos attached, hold the microphone next to Send, then release to send the transcript and photos together. Swipe sideways to edit or up to cancel. If attachments change during transcription, insert the text manually to avoid sending it by mistake. Voice previews now transition into the corresponding message bubble, with smoother updates for long recordings and slower connections.
- **Less space above the keyboard.** The composer sits closer to the keyboard. In work chats, tap the context usage ring beside the action button to check usage without opening the keyboard.
- **DeepSeek Harness 0.4.0-rc.1 compatibility.** The updated gateway keeps session search and file access working. Scheduled tasks distinguish workspaces that share a directory and retain their target when you change the frequency. Fixed daily time parsing and false timeout messages after a successful save.
- **Consistency across platforms.** iOS and Android now share logic for computer previews, Bot alerts, voice interactions and scheduled task targets. Updated translations, connector permission guidance and compatibility documentation. Added tests for reconnects, notification routing, long text, larger fonts and shared directories.

## Required Plugin

Install or upgrade [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) to **0.13.3 or later**, then fully quit and restart `dsh web`.

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.3
```
