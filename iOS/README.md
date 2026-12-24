# Saifu（财簿）Apple 多端客户端（iOS / iPadOS / macOS）

基于 Android 版本跨平台数据契约（Schema v1–v5）构建的纯原生 Swift + SwiftUI 客户端，遵循 Apple Human Interface Guidelines，单工程原生支持 **iOS 17+**、**iPadOS 17+** 与 **macOS 14+**。当前已完成 **Phase 1 MVP**、**Phase 2（F10–F14）**、**Phase 3（F15–F19）**、**Phase 4.1（同步增强与自动化记账）**、**Phase 4.2（智能解析与交互升级）** 与 **Phase 5（财务规划、共享协作、在线汇率、E2EE 与国际化）** 全量功能。

## 已完成功能（v5.0.0 · Phase 1 ~ Phase 5）

- **Phase 1 核心记账**：原子余额仓储、计算器四则运算键盘、日历/多维度搜索、Swift Charts 统计图表、自定义发薪日预算周期与跨期顺延、多账户净资产、UTF-8 BOM CSV 导出与 Schema v1–v5 JSON 备份互通。
- **F10 周期记账**：支持按天 / 工作日 / 按周 / 按月 / 按年重复规则、起止日期、启动自动补记、立即入账与启停切换。
- **F11 二级分类、多标签与票据附件**：树形分类管理、记账页二级分类子条、统计页「一级汇总 / 二级明细」切换、父分类预算自动归集、多标签管理与筛选、`PhotosPicker` 本地 JPEG 压缩票据图片预览。
- **F12 退款与报销管理**：支出支持单笔/多笔部分退款（校验累计退款 ≤ 原支出，冲减原支出统计/预算不虚增收入）；支持标记「待报销」并在独立报销管理页进行单笔/批量报销入账。
- **F13 信用卡进阶管理与分期**：信用卡额度利用率进度条、可用额度、还款倒计时、当日刷卡免息期测算；分期计划 CRUD、首期吸收余数分分摊、自动/手动入账下一期、按剩余本金提前结清。
- **F14 每日提醒与应用锁**：`UserNotifications` 每日定时记账提醒与信用卡还款提醒；4–6 位 PBKDF2-HMAC-SHA256（120,000 次迭代，向下兼容旧版 v1 哈希并自动无感升级）PIN 应用锁 + Keychain 原子凭据持久化 + 单调时钟失败冷却 + Face ID / Touch ID（`LocalAuthentication`）生物识别解锁，支持冷启动与切入后台超时自动锁定并在锁定态卸载主界面。
- **F15 多账本隔离**：支持自定义名称、图标、配色与本位币的多账本 CRUD、归档/恢复、设为默认账本；流水、预算、周期规则与分期计划按账本严格隔离，账户资产全局共享；支持在 iPhone 顶部栏与 iPad/macOS 侧边栏一键切换账本。
- **F16 多币种与汇率管理**：内置 11 种常用货币（锚定 CNY）及自定义币种 CRUD、快捷汇率换算器与恢复默认汇率；账户与交易均支持独立币种，外币流水/资产自动显示本位币折算预览，统计/预算/净资产/日历/报销全链路多币种聚合。
- **F17 微信/支付宝账单导入**：支持 UTF-8 / UTF-8 BOM / UTF-16 / GB18030 (GBK) 智能编码解码，自动识别微信支付与支付宝 CSV 表头、过滤关闭/退款/不计收支行、关键词自动归类、交易单号与指纹双重去重、逐条分类微调及原子批量导入。
- **F18 WebDAV 双向增量同步、E2EE 加密与票据附件同步**：原生 `URLSession` WebDAV 客户端（Basic Auth，密码优先 Keychain 持久化），内置坚果云 / Nextcloud 快捷预设，支持连接测试（`OPTIONS`/`PROPFIND`）、Schema v5 双向增量合并（LWW + Tombstone + 离线 ID 冲突重分配）、可选 **端到端加密（E2EE · `SAIFU_E2EE_V1`）**、CryptoKit SHA-256 票据图片按需上传下载（`attachments/<sha256>.jpg`）、隔离共享账本房间同步（`shared/<roomCode>/saifu-shared-v5.json`）、全量 Push/Pull 及后台静默自动同步，与 Android 端 `<remoteFolder>/saifu-backup-v5.json`（兼容读取 `v4`/`v3`）字节级互通。
- **F19 WidgetKit 桌面与锁屏小组件**：内嵌 `SaifuWidget.appex` 扩展，支持小/中号桌面小组件及 iOS 锁屏矩形/圆形小组件，展示当前账本本月收支与预算进度，并通过 `saifu://quick-add?type=expense|income|transfer` 深链一键拉起记一笔弹窗（兼容应用锁解锁后自动续跳）。
- **F20 App Intents / Siri / 快捷指令快记**：注册 `一句话记账`、`快速记一笔`、`查询本月收支` 三个系统级 App Intents 与 `SaifuShortcutsProvider` 快捷短语，配合内置「快捷指令与 Siri」引导与本地一句话解析体验页，支持 Siri 语音记账、iPhone 轻点背面/操作按钮、Apple Pay 钱包交易自动化与 macOS Spotlight 快记。
- **F21 端侧智能采集（Apple Vision OCR & Speech 语音/NLP 快记）**：基于 `VNRecognizeTextRequest`（中英离线识别）与 `SFSpeechRecognizer` / `AVAudioEngine` 实现 100% 本地小票/截图 OCR 与语音实时转写快记；支持候选金额快捷点选、商品明细展示、可选自动附带票据凭证，以及多币种、相对日期、转账（`从A转到B`）、`#标签` 与分期语义（`分12期 每期手续费15`）自动提取入账。
- **F22 高级报表周期与可视化图表**：统计页支持 **按月 / 按季 / 按年 / 自定义起止日期**（含快捷日期区间），新增 **52 周×7 天年度收支热力图**（分位数着色、支出/收入切换、点按单日明细）、**6/12 个月资产净值/总资产/总负债历史回溯折线曲线** 与 **3 列贝塞尔现金流桑基图**。
- **F23 多源账单导入（CSV / PDF / 自定义映射模板）**：在微信支付与支付宝 CSV 基础上扩展支持 **Apple Card CSV**、**主流/通用银行 CSV** 与 **银行对账单 PDF**（`PDFKit` 原生文本提取 + 扫描页 `Vision` OCR 离线兜底），并提供持久化 **自定义 CSV 列映射模板编辑器**（实时表预览与试解析）。
- **F24 存钱目标与心愿单（Savings Goals）**：独立存钱目标管理页及资产页摘要卡片，支持多币种目标、截止日期与月定投计划、绑定账户自动同步余额或手动存取记录、达成日期（ETA）预测与本位币汇总进度。
- **F25 家庭 / 伴侣共享账本与 AA 分摊**：支持开启账本共享与设置房间码、管理成员（含归档）、在记一笔支出页选择代付人与 **均分 / 按比例 / 按精确金额** AA 分摊，自动计算成员净余额、最少转账笔数结算方案并支持一键记账结清及 WebDAV 隔离房间同步。
- **F26 在线实时汇率自动刷新**：基于 `ExchangeRateSyncClient`（ExchangeRate-API 主源 + Frankfurter/ECB 自动回退）在币种汇率页一键刷新或按日自动静默刷新，保留自定义汇率不丢失与完全离线兜底。
- **F27 全链路端到端加密（E2EE）**：基于 CommonCrypto PBKDF2-HMAC-SHA256（120,000 次迭代）+ CryptoKit `AES-256-GCM` 实现 `SAIFU_E2EE_V1` 加密信封，与 Android JVM 字节级互通，覆盖 WebDAV 主库同步、共享账本房间及本地加密 JSON 备份导出/自动检测解密恢复。
- **F28 多语言国际化（i18n）**：支持 **跟随系统 / 简体中文 / English / 日本語** 实时切换，结合 `SaifuStrings`（覆盖主导航、明细、统计、资产、记一笔、设置、应用锁与 Phase 5 专项页）与 SwiftUI `.environment(\.locale, ...)` 无缝联动日期、数字与界面文案。

## 目录结构

```text
iOS/
├── Package.swift                 # SaifuCore Swift Package（支持命令行 swift test）
├── Saifu.xcodeproj/              # 原生多端 Xcode 工程（Saifu + SaifuWidget）
├── Sources/SaifuCore/            # 纯 Swift 领域层（与 Android core-domain 1:1 对齐）
│   ├── Models/                   # 跨平台数据模型、CalendarDate 与 BackupSnapshot (Schema v1–v5 + Tombstones + E2EE Envelope)
│   ├── Utils/                    # MoneyFormatter, ExpressionEvaluator, CurrencyConverter, PinSecurityHelper
│   ├── UseCases/                 # BalanceDelta, BudgetCycle, LedgerAnalytics, RecurringSchedule, CreditCard, Installment, SavingsGoal, SharedLedger
│   ├── Codec/                    # CsvBackupCodec, JsonBackupCodec (v1–v5), SnapshotCryptoCodec, ExchangeRateParser, BillImportParser, SnapshotMerger, QuickBookkeepingParser, ReceiptOcrParser
│   ├── Seed/                     # 默认一/二级分类、账户、多账本与 11 币种汇率
│   └── Store/                    # SaifuDataStore 离线原子持久化仓储（含 Tombstone、存钱目标、共享成员、E2EE 导出恢复与双向合并）
├── Tests/SaifuCoreTests/         # Swift Testing 领域层单元测试（34 项全通过，含 Android JVM E2EE 字节级向量校验与跨币种/安全回归测试）
├── SaifuWidget/                  # WidgetKit 桌面与锁屏小组件扩展（iOS / iPadOS / macOS）
└── SaifuApp/                     # iOS / iPadOS / macOS 自适应 SwiftUI 界面
    ├── SaifuApp.swift            # 入口、多语言 Locale、⌘N 快捷键、saifu:// 深链路由、应用锁、前台在线汇率刷新与后台 WebDAV 自动同步
    ├── Intents/                  # SaifuAppIntents.swift（App Intents / Siri / 快捷指令动作与短语）
    ├── ViewModel/SaifuAppState.swift
    ├── Services/                 # AttachmentStorage (SHA-256), VisionReceiptOcrService, SpeechRecognitionService, CsvTemplateStore, ExchangeRateSyncClient, NotificationManager, AppLockController, BillFileDecoder, WebDavSyncClient, WidgetSnapshotBridge
    ├── Components/               # 语义自适应主题、SaifuStrings (zh/en/ja)、SF Symbols 映射、计算器键盘、SmartCaptureSheets、Swift Charts 与 Canvas 高级图表
    └── Views/                    # 明细、记一笔（含 AA 分摊）、日历、搜索、统计、资产、存钱目标、共享账本、预算、周期、分类与标签、报销、分期、多账本、币种汇率、账单导入、WebDAV、快捷指令引导、应用锁、设置
```

## 运行测试与构建

1. 运行纯 Swift 领域层单元测试：

```bash
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
cd iOS && swift test
```

2. 命令行无签名构建验证（macOS & iOS Simulator）：

```bash
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
cd iOS
xcodebuild -project Saifu.xcodeproj -scheme Saifu -destination 'generic/platform=macOS' CODE_SIGNING_ALLOWED=NO build
xcodebuild -project Saifu.xcodeproj -scheme Saifu -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

3. 直接在 Xcode 中打开并选择 iPhone / iPad 模拟器或 My Mac 运行：

```bash
open iOS/Saifu.xcodeproj
```
