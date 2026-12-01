## 功能更新

- iOS 和 Android 支持在会话中离线渲染 dsh-genui 交互内容，包括图表、表单和操作按钮。
- Android 支持打开 `dshmobile://` 链接，并根据网关 ID 打开对应主机的会话。
- 修复双端创建 Bot 对话后，页面重建时可能重复打开已创建对话的问题。

## 必需插件

- 必须安装 [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) `v0.12.5` 或更高版本。
- 安装或升级后，请完整退出并重新启动 `dsh web`。

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.12.5
```

---

## What's New

- iOS and Android can render interactive dsh-genui content in conversations offline, including charts, forms, and action buttons.
- Android supports `dshmobile://` links and uses the gateway ID to open the session on the matching host.
- Fixed an issue on both platforms where recreating a screen could reopen a newly created Bot conversation.

## Required Plugin

- Install [dsh-plugin-mobile-gateway](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway) `v0.12.5` or later.
- After installing or upgrading, fully quit and restart `dsh web`.

```bash
dsh plugin --profile web add dsh-plugin-mobile-gateway@0.12.5
```
