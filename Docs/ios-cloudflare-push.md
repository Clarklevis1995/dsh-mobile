# iOS APNs 与 Cloudflare Workers 部署及联调

同一台受信任的 Gateway 可同时向多台已配对设备发送沙盒推送。Debug 在允许通知并连接支持推送的网关后自动登记，Release 默认不注册远程推送。在「设置 → 通知」管理授权、本地提醒和推送测试，沿用已有通知点击路由。旧网关需更新后才能使用远程推送。Android 的本地提醒保持不变。此前的 [FC 和 EMAS 设计](ios-stateless-push-plan.md) 保留作备选。

## V2 双环境与 TestFlight 发布

| 项目 | 日常开发 | TestFlight 和 App Store |
| --- | --- | --- |
| aps-environment | development | production |
| 主应用 Bundle ID | 目前为 com.example.dshmobile | com.lichaofan.dshmobile |
| Worker | whaleness-push-dev | whaleness-push-production |
| HTTPS 域名 | push-dev.whaleness.cc | push.whaleness.cc |
| APNs | api.sandbox.push.apple.com | api.push.apple.com |
| App Attest | development | production |
| 边缘限流命名空间 | 2103、2104 | 2203、2204 |

正式和沙盒 Worker 均已部署。默认 deploy 和开发版继续使用 Sandbox。即使 Vite 传入普通的 production 模式也只生成 Sandbox 配置。仅 `--mode apns-production` 选择正式 Worker。两个 Worker 各自导出 SQLite Durable Object，数据库、挑战、授权凭证、令牌密文、nonce、去重记录和应用内配额分开。生产环境不接受模拟器凭证。Apple 说明见 [aps-environment](https://developer.apple.com/documentation/bundleresources/entitlements/aps-environment) 和 [基于令牌的 APNs 连接](https://developer.apple.com/documentation/usernotifications/establishing-a-token-based-connection-to-apns)。

iOS 真机从主程序的代码签名读取权限。当前解析器支持薄 64 位 Mach-O 的 XML entitlement 槽位，未识别格式或环境不匹配时关闭远程推送。Debug 模拟器限定为 Sandbox。两套环境使用不同的 Keychain 账户，沙盒保留旧账户。首次换环境必须重新获取设备和实时活动令牌并登记，禁止复制旧订阅。正式包只允许已固定网关指纹、支持 `apns-environments-v2` 的 V2 连接。

### 正式环境运维

两个域名共用一条 WAF 规则，按边缘节点与 IP 合并计数，每 10 秒 60 次，超限阻断 10 秒。仅匹配上表中的两个完整域名。各 Worker 单独限制每 IP 每分钟 120 次请求，其中挑战和登记合计每分钟 20 次。两个服务均关闭 workers.dev 和预览入口。

在 `push-worker` 运行 `npm run check`、`npm test` 和 `npm run preview:production`。确认预演为 production 且 SIMULATOR 为 disabled 后，用 `npx cf deploy --mode apns-production` 更新正式 Worker，保留现有密钥。仅首次部署或有计划地轮换时才提供 `--secrets-file`，临时文件必须位于仓库外，权限为 0600，用后删除。生产环境有独立的 APNS_TEAM_ID、APNS_BUNDLE_ID、APNS_KEY_ID、APNS_PRIVATE_KEY、MAC_KEY 和 VAULT_KEY。直接替换后两项会影响已有设备与密文。

部署后检查每个域名的 `POST /v2/challenge` 对本环境返回 200，对另一环境返回 400。未签名的 `POST /v2/push` 应返回 401。入口检查不能证明 Apple 已接受正式密钥或真机已收件。

### 首次 TestFlight 前的操作

1. 在 Apple 开发者后台确认正式 App ID 已启用 Push Notifications 和 App Attest，并核对正式密钥的授权范围。
2. 发布支持双环境的同一版 V2 网关。主应用 Release 归档时指定 `DSH_RELEASE_ENTITLEMENTS=PushProduction`，完成签名并导出。用 `python3 scripts/verify-push-signing.py production /path/to/Payload/DshMobile.app` 检查最终签名。调试包使用参数 `sandbox`。不要根据 Debug/Release 名称或商店收据选择推送环境。
3. TestFlight 内测真机确认能读到正式权限，校验 App Attest、重新登记、测试提醒、断线全会话与实时活动。与 Sandbox 并行验证一边注销、ACK 和限流不会影响另一边，然后再开放外部测试。禁止用换域重试的方法处理无效令牌。

## 配对和推送

1. 在 DSH 加载更新后的 Mobile Gateway 插件。无需配置中转 URL 或共享密钥。首次启用或更换网关签名密钥后，在可信环境重新扫码，二维码携带网关公钥指纹。缺少指纹时不发送推送凭证。
2. KMP 检查控制连接的认证结果和设备摘要，iOS 验证 Ed25519 签名与指纹。登记、测试、ACK 和退订使用带连接随机数和递增序号的 JWE。局域网 WS 的聊天内容和配对凭据仍需可信网络保护。
3. App 直接通过 HTTPS 向对应 Worker 申请 120 秒挑战并登记 Apple 令牌。首次使用 App Attest，续期校验断言和计数器。原始令牌仅在 App、Worker 和 Apple 间传递。网关只收到受设备、环境与网关签名约束的订阅凭证。每次成功登记换发凭证，旧凭证立即失效，去重和配额不重置。
4. 普通订阅有效 30 天。App 重连时重新登记，持续在线时每 7 天续期。实时活动令牌最多使用 8 小时。断开连接或退出 App 后，仍可由在线网关发送提醒。全会话包括 Web 新建会话。关停期间网关未收到的事件不补发。
5. 网关重启时从设备注册表旁的 `.push-v2.enc` 恢复授权设备和原到期时间。AES-GCM 密钥保存在 `.push-v2.enc.key`，签名私钥保存在 `.push-v2.pem`。三者权限均为 0600。备份时妥善保护密钥，拥有同一系统账号读权限的程序仍能读取。关闭通知、移除设备或关闭网关会触发撤销。离线撤销保留待办并重试，已交给 Apple 的提醒无法撤回。

## 实时活动的范围

普通提醒可以订阅全会话。灵动岛和锁屏实时活动只跟踪本机发送并收到匹配 `requestId` 回执的会话，同时只显示一个。单纯查看会话、收到 Web 端的提问、审批或执行进度，都不会创建或切换实时活动。任务结束后停止跟踪，新的本机发送可重新开启。进程重建时只恢复有本机发起标记的有效活动。Worker 按会话匹配现有活动令牌，仅发送 update 和 end。

## 沙盒运维

[Worker](../push-worker) 只通过自定义域名提供服务。关闭 workers.dev、预览 URL、自动请求日志和追踪，避免 APNs URL 中的令牌进入日志。在 `push-worker` 执行 `npm ci`、`npm run check`、`npm test` 和 `npm run smoke`，最后一项需要相邻的网关仓库。用 `npm run deploy -- --dry-run` 预演，`npm run deploy` 只部署沙盒。保留现有 MAC_KEY 和 VAULT_KEY，直接更换会影响已有订阅。模拟器仅允许预先指定的短期公钥与网关，完成后立即将 SIMULATOR 设回 disabled。

Worker 在进入数据库前校验网关签名和凭证。每个网关使用独立 SQLite Durable Object，最多 64 个设备身份。Apple 令牌以 AES-256-GCM 加密，撤销、过期或 APNs 返回 410 后清除令牌密文。nonce 保留 5 分钟，按设备身份、会话和事件去重 24 小时。每设备每分钟最多 10 条、每 10 秒最多一次测试，每网关滚动 24 小时最多 300 条。测试提醒不重试，普通提醒临时失败最多重试两次。边缘限流无法保证分布式流量不会耗尽免费额度。

### V2 真机投递回归

使用已信任并解锁的 iPhone，允许本地网络、通知和实时活动。Mac 与手机应在同一可信局域网。App ID 和开发描述文件需包含 APNs 和 App Attest。测试时手机使用 Apple 开发环境，测试插件生成临时配对及签名密钥，无需启用模拟器签名。

```sh
UDID="已连接 iPhone 的 UDID"
xcodebuild -project DeepSeekHarnessMobile.xcodeproj -scheme DeepSeekHarnessMobile \
  -configuration Debug -destination "platform=iOS,id=$UDID" \
  IPHONEOS_DEPLOYMENT_TARGET=17.0 -disableAutomaticPackageResolution \
  -only-testing:DeepSeekHarnessMobileTests/GatewayProtocolTests/testLiveAPNsSandbox build-for-testing
cd push-worker
DSH_TEST_PHYSICAL=1 DSH_TEST_LAN_INTERFACE=en0 npm run live -- "$UDID"
```

真机测试会安装 Debug 包并检查首次登记、活动令牌更新、远程测试提醒以及断开控制通道后的三条提醒。脚本直接传入临时配对凭据和独立的网关指纹，不覆盖扫码 UI。真机用前台回调判断送达。后台通知中心验证使用单独授权的模拟器。单会话模式下先选择有效会话再测试。测试结束后撤销临时订阅。
