# DeepSeek Harness 0.3.0-rc.1 移动端兼容性与语音验收

## 范围

对照 [0.2.2-rc.5 至 0.3.0-rc.1 的完整差异](https://github.com/deepseek-ai/deepseek-harness/compare/dsh-v0.2.2-rc.5...dsh-v0.3.0-rc.1) 和[官方升级指南](https://github.com/deepseek-ai/deepseek-harness/tree/dsh-v0.3.0-rc.1/docs/upgrade-guide)。范围包含 4,156 个提交、136 份新增或修改的中文升级说明，跨越 0.2.3-alpha.1 至 alpha.4 和 0.3.0-alpha.1。协议核查基于两端点版本 npm 发行包内的 `*/lib/typert.host.js`，对照网关实际调用的 Remote、参数、结果结构和移动端消费者。以下版本按首次包含改动的发布标签记载，升级指南路径沿用上游目录名。

## 破坏性变更

这两版安装包的 Host 描述符分别有 224、326 个不同的调用名。旧集合中有 6 个在新集合中消失，网关直接使用其中 2 个。移动端继续使用 `dsh-mobile-v1`、协议 3、Session format 4。

| 旧调用 | 新调用或影响 | 本地处理 |
| --- | --- | --- |
| `session/modelCatalog` | `models/catalog` | 主机信息、模型列表和切换前校验共用一个适配入口，修复 [网关 #50](https://github.com/Clarklevis1995/dsh-plugin-mobile-gateway/issues/50) |
| `session/canOpenWorkspacePath` | `desktopFiles/canOpen` | 恢复桌面打开能力检测，未提供此能力的主机返回 false |
| `session/initializeDefaultModel` | `models/initializeDefaultModel` | 网关通过宿主的 `agentDefaultModel` 服务读写默认值，没有调用这个 Remote |
| `session/openWorkspacePath` | `desktopFiles/open` | 手机走文件读取和预览，不调用宿主原生打开命令 |
| `session/workspacePathApplications` | `desktopFiles/applications` | 移动端未使用 |
| `forgePanel/branches` | 原调用移除 | 移动端未使用 Forge 面板接口 |

- 0.2.3-alpha.4 起[模型目录](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/docs/upgrade-guide/v0.2.3-alpha.3/models-remote/guide.zh.md)和[桌面文件](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/docs/upgrade-guide/v0.2.3-alpha.3/desktop-files-remote/guide.zh.md)分离。自定义授权需同步迁移操作名。模型凭据和目录错误码前缀改为 `models/`。两端没有依赖旧前缀的分支。自定义 `nativeOpen` 设置归属改为 `workspace-files`。
- 网关按实际宿主版本选择调用。只有只读调用返回 `gateway/invocation-unavailable` 时尝试另一接口，并缓存成功的选择。权限拒绝、业务错误、取消均不重试。控制流和工作区流启动前等待 `sessionController` 和 `workspaceController` 就绪。自定义 profile 需提供这两个控制器。
- 0.3.0-alpha.1 起[投影序号](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/docs/upgrade-guide/v0.2.3-alpha.4/session-projection-publication/guide.zh.md)代表整批已反映到的最后事件。一帧可以携带多个 `changes`，各项共用 `seq`。现有适配器逐项展开，按会话和投影键合并，不依赖每个事件都收到单独通知。实测同序号的 `turnOutline` 与 `subagentTiming` 均已分发。
- 会话历史和 follow 中的部分枚举顺序变化、插件检查的字段顺序变化无需改解码。fork 的可选来源 `side`、插件列表的 `options.names` 和插件更新的 `options.approvedBuilds` 未改变既有必填参数。宿主内部的会话数据、事件表、Agent 创建及桌面 UI 扩展调整未引入对应的移动存储迁移。
- 新版 DSH 的 Node.js 要求为 `^24.22.3 || >=26.13.1`。旧宿主仍可使用旧基线的 Node.js。升级 Windows Desktop 时也要核对内置运行时和加载的插件版本。

## 语音路径

1. 在主机上登录 DeepSeek 并启用官方语音输入和朗读 Bundle。手机和主机之间只使用已配对的控制通道。官方服务在主机上选择凭据并请求 DeepSeek，手机不保存主机的账号令牌或 API Key。使用云服务时，音频或待朗读文字会交给 DeepSeek，按主机选定的账号或 API Key 计费。
2. `@deepseek-ai/dsh-experimental-voice-input-bundle` 从 0.2.3-alpha.3 起[默认自动选择](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/docs/upgrade-guide/v0.2.3-alpha.2/voice-input-cloud-default/guide.zh.md)。有可用凭据时优先 `deepseek-asr`，否则可用本地 SenseVoice。明确指定的本地识别器保持原样。客户端在开始录音时锁定已解析的 provider 和语言，上传 16 kHz 单声道 PCM16 WAV。正常松手后自动发送最终识别文字。等待期间切回键盘则保留可编辑草稿。若用户在等待期间修改了草稿，由用户决定插入或丢弃。
3. `@deepseek-ai/dsh-read-aloud-bundle` 提供 `textToSpeech`。原生 `readAloud/plan` 依赖单条已保存的助手消息。为支持 Bot 和多段回答，网关通过同一官方服务调用 `deepseek-tts`。手机以 `speech-output-v1` 协商，分段请求 `speech-synthesize`，播放返回的 24 kHz 单声道 PCM16。每次最多预取下一段。
4. 仅 Agent 回复提供朗读按钮。工作会话以用户消息分轮，在最后一段回答下朗读该轮助手正文。Bot 复用回复分组。思考、工具过程及可解析的 GenUI 配置不进入回答朗读。点击喇叭切为暂停，再点恢复喇叭并保留进度。换消息、录音、断连、退到后台或离开会话会停止播放并丢弃旧响应。旧网关或缺少朗读服务时显示提示。

## 回归入口

- 共享层执行 `./gradlew :shared:iosSimulatorArm64Test`。覆盖分轮、分段预取、等待期间暂停、过期响应、断连、登录提示和草稿保护。
- 网关执行 `npm test`，另将 `DSH_INSTALL_ROOT` 指向官方安装目录，运行 `node test/host-official.test.mjs` 与 `node test/speech-official.test.mjs`。后一个契约测试使用替身识别器，真实云端测试单独进行。
- iOS 的 `SpeechGatewayTests` 仅在模拟器应用缓存中有 `speech-qa-pair` 与 `speech-qa.pcm` 时运行。Android 的 `SpeechGatewayDeviceTest` 通过 instrumentation 参数 `speechTestSession` 指定测试会话，可加 `speechBot=true` 测试 Chief。使用已配对的独立测试包，或放入单次配对码。固定录音为 16 kHz 单声道小端 PCM16 无文件头，测试语句为“你好，这是一段语音测试。”。测试不提交识别草稿，配对码和音频不进版本库。
- 本次实测环境为 macOS 上的隔离 DSH Web 主机，iPhone、iPad、Android 手机和平板模拟器。Windows Desktop NEXT、外部网络与真机采音需另验。两端手机遵循应用竖屏限制，平板覆盖横竖屏。

## 2026 年 12 月 13 日实测结果

| 测试对象 | 结果 |
| --- | --- |
| 0.2.2-rc.5 | 查询主机、工作区、模型、会话成功。未安装朗读插件时按预期返回 `speech/output-unavailable` |
| 0.2.3-alpha.4（#50 报告版本） | 两条流启动，收到会话队列基线。未登录的隔离配置返回空模型列表，创建会话成功，没有 `invocation-unavailable` |
| 0.3.0-rc.1 | 主机返回三个模型组，使用 `deepseek-account` 选模、发消息、接收两段正文成功。真实 `deepseek-asr` 识别出固定语句，`deepseek-tts` 生成可播放音频 |
| iOS | 语音测试 21 项通过，测试命令使用 `IPHONEOS_DEPLOYMENT_TARGET=17.0` 以编译已有测试引用的新版系统 API。交付模拟器使用项目原部署配置重新构建。Computer Use 检查了工作与 Bot 页、暂停、续播和系统音频 |
| Android | 签名独立测试包在手机与平板上通过工作和 Bot 设备测试，覆盖朗读、暂停、续播和真实云端转写回填。单元测试 330/331 通过。既有 `WorkspaceChangesUi.kt:279` 直接创建 `android.widget.PopupMenu` 触发 `MenuArchitectureTest`，本次未改此页面 |
| 共享层与网关 | KMP 772 项通过。本地化检查通过。网关全套测试通过，独立 libdatachannel 客户端互通用例跳过。官方 Host Peer 与语音契约测试通过 |

本次使用隔离 Web profile 加载本地网关 0.13.0、语音插件和 DS Bot 0.4.12。未向公开仓库发布。切回其他主机后，需具备相同的网关及语音能力才能使用朗读。
