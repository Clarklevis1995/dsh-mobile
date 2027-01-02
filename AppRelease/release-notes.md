## 功能更新

- **用工牌管理 Bot 团队**。在「我的团队」创建、重命名或解散团队，按姓名或职责搜索成员，查看工牌、直接聊天或调动成员。首页可以同时按团队和关键词筛选聊天。从团队发起群聊时，空白草稿会预选成员，核对管理员和成员后再创建。解散团队会保留 Bot、群聊和历史记录。
- **更快找到要聊的人**。点主助理头像查看名片，点姓名或卡片其他位置直接聊天。支持的主机可在创建 Bot 时填写职责标签。私聊把姓名和职责放在头像旁，首条消息和间隔至少五分钟的消息显示时间。调整了浅色与深色气泡、默认头像和聊天菜单，iOS 分享建议也使用新头像。
- **断线后更容易核对消息**。Bot 聊天按消息编号与历史记录核对，减少回执丢失或晚到造成的重复气泡。尚未确认的消息保留在原来的位置，不自动重发。确认后可单独移除本机待确认记录，主机上的消息和历史仍会保留。
- **松手后接着说**。工作会话和 Bot 聊天在语音发送后保留「按住说话」。侧滑仍可先编辑，发送失败时可修改保留的草稿。两端在后台处理录音，减少音频复制和重复编码。末尾已有连续静音时提前结束收尾，仍有声音时保留尾音。
- **两端适配与兼容性**。团队编辑、解散和职责标签按主机支持情况开放。Android 改进了弹出菜单定位和横屏键盘下的重命名窗口。更新双语提示、网关安装说明和 DS Bot 兼容性文档，补充了团队管理、消息核对、语音处理和连续发送的跨端测试。

## 必需插件

请安装或升级 [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) 至 **0.13.4 或更高版本**，然后完整退出并重新启动 `dsh web`。

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.4
```

---

## What's New

- **Manage Bot teams with profile cards.** Create, rename or disband teams in My Teams. Find members by name or role, view their cards, start a chat or move them between teams. Filter chats by team and keyword together. Starting a group chat from a team preselects members in an empty draft. Review the admin and members before creating the group. Disbanding a team keeps its Bots, group chats and history.
- **Get to the right chat faster.** Tap the lead assistant’s avatar for a profile or the rest of the card to chat. Supported hosts let you add a role label when creating a Bot. Direct chats show names and roles beside avatars, with timestamps on the first message and after gaps of at least five minutes. Light and dark chat bubbles, default avatars and menus have been refined. iOS share suggestions use the new avatars too.
- **Check messages after reconnecting.** Bot chats match outgoing messages to history by ID to reduce duplicates when acknowledgments arrive late or go missing. Unconfirmed messages stay in place without automatic retries. After checking, you can remove a single local entry without deleting the message or history on the host.
- **Release to send and keep talking.** Work and Bot chats stay in voice mode after sending. Swipe sideways to edit before sending, or edit the saved draft if sending fails. Both platforms now process recordings in the background with fewer copies and encoding steps. A quiet ending shortens the wait after release while speech at the end still gets extra recording time.
- **Compatibility and layout.** Team editing, disbanding and role labels follow host capabilities. Android menus open closer to their controls, and the rename dialog fits above the keyboard in landscape. Updated bilingual prompts, gateway setup instructions and DS Bot compatibility notes accompany new cross-platform tests for teams, message matching, audio processing and consecutive voice messages.

## Required Plugin

Install or upgrade [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) to **0.13.4 or later**, then fully quit and restart `dsh web`.

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.13.4
```
