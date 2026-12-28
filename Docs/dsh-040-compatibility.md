# DeepSeek Harness 0.4.0-rc.1 移动端兼容性

对比升级前的 0.3.0-rc.5 和 [0.4.0-rc.1 官方发布](https://github.com/deepseek-ai/deepseek-harness/releases/tag/dsh-v0.4.0-rc.1)（`a27af8b`）。按两个 npm 发行包中 `lib/typert.host.js` 的命名空间与方法名去重，核对调用方式、参数、返回结构和实际网关调用。两个版本分别有 328 和 335 个调用名，移除 11 个，新增 18 个。另有 23 个同名调用的参数或结果结构变化，其中包括可选字段和枚举调整。

**宿主接口存在破坏性变更。** 手机与网关之间仍使用 `dsh-mobile-v1`、协议 3 和 Session 格式 4。本次修复对应 Mobile Gateway **0.13.3**。使用 DSH 0.4.0-rc.1 时，建议同时更新网关和移动端以覆盖全部修复。App 1.9.2 要求网关版本至少为 0.13.3。

## 影响与处理

| 范围 | 变更与兼容策略 |
| --- | --- |
| [会话搜索](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.4.0-alpha.2/session-search-remote-stream/guide.zh.md) | 一次性 `session/search` 被 `session/searchStream` 替换。网关按顺序合并各批 `matches`，收到 `done` 后回一条 `search`，保留归档命中、片段及 `hasMore`，附加 `available`、`complete`。不把中断的流当作完整结果。旧版继续走原调用。自定义授权角色需同步更新全局和会话权限。 |
| [历史翻页](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.3.0-rc.3/session-history-events/guide.zh.md) | 已删除 `session/page`。网关原有的 `session/events` 调用适用，翻页仍须携带首次历史快照的格式版本。 |
| [工作区文件](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.4.0-alpha.2/explicit-hostid-workspace-files/guide.zh.md) | 六个方法从路径参数转为 `location`。网关直接使用 `stat`、`readBytes`，保留会话作用域、分块和版本检查。相对图片路径依据宿主确认的根目录解析，执行主机 ID 由宿主提供。只对参数签名不匹配尝试旧签名，授权失败不重试。 |
| [工作区与定时任务](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.4.0-alpha.1/workspace-identity-by-id/guide.zh.md) | 多个工作区可同名或共用主目录。新工作区带 `defaultEnvironmentId`，选择后提交 `target.create.workspaceId`。独立目录仍保留 `cwd`，旧工作区仍按路径选择。KMP 负责选择键、变更检测和目标编码。只改执行频率时不重发目标，避免重分配预留会话。 |
| 定时任务回执 | 联调发现已有网关把规则的 `kind` 覆盖到响应类型上，可能导致保存成功却等待超时。网关保留顶层请求类型与 `requestId`，在 `scheduleKind` 中传递原规则类型。KMP 和 iOS 现有解码入口恢复任务记录，同时兼容未提供该字段的管理响应。每日任务的 `time`（实测为 `08:30:00.000`）保留在任务记录内，避免按消息时间戳解码。 |
| 手机工具 | 新版工具服务不再按 `register` 的第二参数筛选工具。使用动态注册表按 Agent 来源及连接器开关提供定义，保留旧注册方式和执行前授权检查。 |
| [会话分支](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.3.0-rc.2/session-fork-stored-cut/guide.zh.md) | 已移除可选 `origin`，网关只提交 `sessionId` 和可选 `atSeq`。崩溃后临时补出的轮次结束事件不能用作分支点，不应自动改为其他分支点。 |

其余 9 个被移除的调用属于 `execHostOption` 和 `forgePanel`，移动网关没有直接调用。另需关注 [停止事件改用 sessionIds](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.4.0-alpha.2/workspace-session-stop-session-ids/guide.zh.md) 和 [模型请求结束事件更名](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.3.0-rc.4/agent-request-finish-event/guide.zh.md)。网关未订阅这两个旧事件。附件增加可选坐标信息，现有图片读取不要求该字段。

## 发布与回退

先更新网关，再更新客户端。旧客户端在新宿主上按路径设置定时任务可能创建不属于工作区的会话。不要在网关里根据路径猜测工作区 ID。当前宿主以本地链接加载插件，已运行进程需在合适的维护窗口重载后才能使用改动。

首次用 RC 启动正式数据前，停止宿主并备份工作区、定时任务和会话数据。默认 JSON 后端包括 `$DSH_HOME/storages/workspace.json`、`schedule.json` 及会话日志。SQLite 部署也需备份对应数据库。两个存储域升级为 v3，旧版可能拒绝读取新存储及含 `environment/change` 的会话日志。回退时使用一致的升级前备份，注意另行保存升级后的新数据。详见[工作区迁移指南](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.4.0-rc.1/docs/upgrade-guide/v0.4.0-alpha.1/workspace-environment/guide.zh.md)。

## 手机端后续功能建议

1. **恢复已停止的队列**。在有待发送消息且会话空闲时提供继续操作，通过新能力协商调用 `session/resumeQueue`。以服务端队列为准，防止手机重新发送造成重复消息。
2. **全文搜索结果增强**。现有入口已经可以命中宿主索引。后续显示命中来源、高亮、索引构建状态和更多结果。使用 `field`、`highlights` 和 `seen`，不能将片段偏移当作消息序号。
3. **多目录浏览**。先展示默认环境中已有目录，文件读取继续由宿主授权。切换根目录和远程主机时更新缓存键。暂不提供对整份目录列表的覆盖式编辑。
4. **审批等待与后台任务**。手机通知区优先呈现需要人处理的审批、提问和评审，后台任务仅列真正已转入后台的命令。辅助模型配置和桌面插件管理布局调整可后置。

## 实测范围

- 独立的 0.3.0-rc.5 和 0.4.0-rc.1 测试主目录，使用同一套网关源码和本机回环移动监听端口。通过协议客户端完成配对、长期凭据重连、创建工作区与会话、改标题、历史与翻页、搜索、跨目录文件字节校验和间隔任务、每日任务的创建、修改、删除。新 RC 搜索实际命中新标题，旧版仅验证响应正常。未调用付费模型。
- 网关现有测试套件通过。未配置 `MGW_NATIVE_RTC_ROOT`，独立 libdatachannel 互操作用例跳过。另有 10 个使用官方 RC 包的契约测试脚本通过。
- KMP 两组 19 个用例通过。iPhone、iPad 各通过 12 个定时任务与协议用例，Android 手机和平板各通过 2 个工作区选择及明暗主题用例。iOS 仅在本次测试命令中指定部署目标 17.0。
- 正式主机升级至 0.4.0-rc.1 后，已用 iPhone 和 Android 手机模拟器的原配对验证连接和自动重连。此时网关源码包含本次兼容修复，版本号仍为 0.13.2。
- 另将 0.13.3 本地安装包解压到隔离环境，在 0.4.0-rc.1 上确认 `/mgw/status` 返回 0.13.3，并验证配对、重连、历史翻页、搜索、文件读取及每日任务增删改。未覆盖真实远程执行主机、第三方 DS Bot 插件和全部分屏、横竖屏、大字号交互。
