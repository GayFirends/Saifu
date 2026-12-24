# Saifu（财簿）技术选型、目录规划与跨平台数据契约

## 一、仓库级多平台目录规划

遵循“按系统平台分目录管理、先实现 Android、预留 iOS 等平台扩展空间”的要求，仓库根目录结构设计如下：

```text
saifu/
├── README.md                           # 仓库总览、目录说明与各平台快速上手指南
├── docs/                               # 跨平台共享的产品、调研与架构文档
│   ├── 01-competitive-research.md      # 同类 App 互联网调研报告
│   ├── 02-product-and-dev-plan.md      # 产品设计、页面流程与分阶段开发计划
│   └── 03-architecture-and-schema.md   # 技术选型依据与跨平台数据契约（本文档）
├── Android/                            # ✅ Android 客户端（Kotlin + Jetpack Compose + Room v5，Phase 5 已完成）
├── iOS/                                # ✅ Apple 多端客户端（Swift + SwiftUI + Vision/Speech + CryptoKit + App Intents，iOS/iPadOS/macOS，Phase 5 已完成）
└── shared/                             # 🔜 可选预留：未来若升级 KMP 时从 core-domain 抽离的共享模块
```

> 注：Android `core-domain` 与 Apple `SaifuCore` 保持 1:1 领域模型、算法、Schema v5 JSON 及 E2EE 加密信封契约字节级对齐。

---

## 二、主要技术选型与依据

| 技术决策 | 选型方案 | 选型依据（兼顾当下 Android 与未来多平台） |
| --- | --- | --- |
| **Android 开发语言与 UI 框架** | **Kotlin 2.0 + Jetpack Compose + Material 3** | 官方现代首选方案；声明式 UI 与 iOS 的 **SwiftUI** 在状态驱动（UDF）、布局组合与组件心智模型高度一致，未来并行开发 `iOS/` 时可 1:1 映射页面结构与状态机，且无跨端桥接性能损耗，后续接入桌面小组件（Glance）、系统通知/无障碍自动记账最顺畅。 |
| **架构分层** | **Clean Architecture + UDF（纯 Kotlin `core-domain` + `data/` + `system/` + `ui/`）** | 强制规定 `core-domain` 模块**禁止引入任何 `android.*` 或 `androidx.*` 包**，仅使用标准 Kotlin 与纯函数算法（计算器、统计汇总、预算/周期/信用卡/分期算法、PIN 哈希、CSV/JSON 编解码）。未来引入 `iOS/` 时，既可将 `core-domain` 直接提升为 **Kotlin Multiplatform (`shared/`)**，也可作为精确规格 1:1 移植为 Swift。 |
| **为什么现阶段未采用 Flutter** | 原生分目录方案优先于单仓 Flutter | 1) 仓库要求按平台建立顶层 `Android/`、`iOS/` 独立目录，原生工程天然契合目录隔离；2) 记账 App 后续高价值功能（Android 自动记账/无障碍、桌面小组件、iOS 快捷指令/锁屏组件）高度依赖原生 OS 能力；3) 避免引入 Flutter 引擎体积与平台 Channel 维护成本。 |
| **本地持久化与演进** | **Room (SQLite v5 + 显式增量迁移 `MIGRATION_1_2`..`MIGRATION_4_5`)** + **DataStore Preferences** | SQLite 是 Android 与 iOS 共同的底层事实标准，且支持 ACID 事务（保证“写入账单/退款/报销/周期/分期 + 按跨币种汇率更新账户余额”原子成功）；通过显式 SQL 迁移平滑升级历史数据，零丢失。 |
| **后台任务与提醒** | **WorkManager** + **NotificationCompat** | 后台定时执行 `RecurringAndInstallmentWorker`（每 6 小时补记到期周期与自动分期）、`CreditCardReminderWorker`（每 12 小时检查还款窗口并按日去重提醒）、`DailyReminderWorker`（按设定时刻每日提醒，兼容 Android 13+ `POST_NOTIFICATIONS` 动态权限）。 |
| **隐私安全与媒体附件** | **PBKDF2-HMAC-SHA256 PIN (`PinSecurityHelper` v2) + `BiometricPrompt` + 加密凭据存储 + Photo Picker 本地存储** | PIN 采用随机 16 字节盐 + PBKDF2-HMAC-SHA256（120,000 次迭代，恒定时间比较，向下兼容旧版 v1 并在解锁成功时自动升级）；`AppLockController` 使用单调时钟控制后台超时锁定与连续输错退避冷却，锁定时主界面从视图树卸载；WebDAV 与 PIN 凭据分别持久化于 Android `EncryptedSharedPreferences` 与 Apple Keychain；票据图片经 `AttachmentStorage` 缩放压缩并按 SHA-256 寻址保存。 |
| **金额精度表示** | **整数最小货币单位 `amountCents: Long`（分）** | 严禁使用 `Float`/`Double` 存储金额，彻底规避二进制浮点误差（如 `0.1 + 0.2 != 0.3`），分期拆账余数采用确定性整数分摊（首期吸收余数分），确保各期本金之和严格等于总本金。 |
| **依赖注入与工程轻量化** | **手动构造函数注入（`AppContainer`）** | 避免引入 Hilt/Dagger 过多注解处理器与构建耗时，依赖图透明直观、单元测试无需特殊容器即可直接构造 Fake Repository。 |
| **跨平台数据交换格式** | **Versioned JSON (`schemaVersion = 2`，向下兼容 `v1`) + RFC 4180 CSV (UTF-8 BOM)** | 制定中立的 JSON 备份结构，`JsonBackupCodec` 支持无损读取历史 v1 备份（新增字段安全回退默认值）与完整导出/恢复 v2 全部实体，便于未来与 `iOS/` 端双向互通。 |

---

## 三、跨平台统一数据契约（Schema v2，向下兼容 v1）

所有平台遵循统一的实体模型与字段语义，并在 Room 数据库 `version = 2` 中通过显式 SQL `MIGRATION_1_2` 与 JSON Schema v2 保持严格一致：

### 1. `Account`（账户）
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `name` | `String` | 账户名称（如“微信”“招行储蓄卡”“信用卡”） |
| `type` | `Enum` | `CASH` / `DEBIT_CARD` / `DIGITAL_WALLET` / `CREDIT_CARD` / `INVESTMENT` / `OTHER` |
| `balanceCents` | `Int64` | 当前实时余额（单位：分；信用账户可为负值代表欠款） |
| `initialBalanceCents` | `Int64` | 期初余额（分） |
| `currencyCode` | `String` | ISO 4217 货币代码，默认 `"CNY"`（为多币种预留） |
| `iconKey` | `String` | 平台无关的语义图标键（如 `"wallet"`, `"wechat"`, `"credit_card"`） |
| `colorHex` | `String` | `#RRGGBB` 主题色 |
| `includeInNetWorth` | `Boolean` | 是否计入净资产 |
| `creditLimitCents` | `Int64?` | *(v2)* 信用卡授信额度（分），非信用账户为 `null` |
| `billingDay` | `Int?` | *(v2)* 信用卡账单日（`1..31`） |
| `repaymentDay` | `Int?` | *(v2)* 信用卡还款日（`1..31`） |
| `reminderEnabled` | `Boolean` | *(v2)* 是否开启信用卡还款提醒（默认 `false`） |
| `reminderDaysBefore` | `Int` | *(v2)* 提前几天提醒还款（默认 `3`，范围 `0..15`） |
| `isArchived` | `Boolean` | 是否已归档（软删除，保护历史流水完整性） |
| `sortOrder` | `Int` | 显示排序 |
| `createdAtEpochMs` / `updatedAtEpochMs` | `Int64` | UTC 毫秒时间戳 |

### 2. `Category`（二级分类）
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `name` | `String` | 分类名称（如“餐饮”、“外卖”、“工资”） |
| `type` | `Enum` | `EXPENSE` / `INCOME` |
| `iconKey` | `String` | 平台无关语义图标键 |
| `colorHex` | `String` | `#RRGGBB` 颜色 |
| `parentId` | `Int64?` | 父分类 ID（一级分类为 `null`，二级子分类指向其一级分类 ID；统计支持一级汇总/二级明细切换，父分类预算自动归集子分类净支出） |
| `isSystem` | `Boolean` | 是否为内置分类 |
| `isArchived` | `Boolean` | 是否已停用 |
| `sortOrder` | `Int` | 显示排序 |

### 3. `Tag`（多标签）*(v2)*
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `name` | `String` | 标签名称（如“公司报销”“出差”“聚餐”） |
| `colorHex` | `String` | `#RRGGBB` 标签色 |
| `isArchived` | `Boolean` | 是否已归档 |
| `sortOrder` | `Int` | 显示排序 |

> Room 中通过 `transaction_tags(transactionId, tagId)` 关联表存储多对多关系；JSON 备份中通过 `Transaction.tagIds: List<Int64>` 表达。

### 4. `Transaction`（账单流水）
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `ledgerId` | `Int64` | 所属账本 ID（默认 `1`，为 Phase 3 多账本预留） |
| `type` | `Enum` | `EXPENSE` / `INCOME` / `TRANSFER` / `REFUND` *(v2)* |
| `amountCents` | `Int64` | 交易金额，严格 `> 0`（单位：分） |
| `currencyCode` | `String` | 币种代码，默认 `"CNY"` |
| `categoryId` | `Int64?` | 分类 ID（`EXPENSE`/`INCOME` 必填；`REFUND` 继承原支出分类以便冲减统计与预算；`TRANSFER` 为 `null`） |
| `accountId` | `Int64` | 支出/收入/退款收款账户 ID，或转账时的**转出账户 ID** |
| `toAccountId` | `Int64?` | 仅 `TRANSFER` 必填，**转入账户 ID**（且 `toAccountId != accountId`） |
| `occurredAtEpochMs` | `Int64` | 账单发生时间（UTC 毫秒时间戳） |
| `note` | `String` | 备注 |
| `tagIds` | `List<Int64>` | *(v2)* 关联的标签 ID 列表 |
| `attachmentPaths` | `List<String>` | *(v2)* 本地票据图片路径列表（JSON 字符串落库） |
| `relatedTransactionId` | `Int64?` | *(v2)* `REFUND`（退款或报销入账）指向的原 `EXPENSE` 交易 ID |
| `reimbursementStatus` | `Enum` | *(v2)* `NONE` / `PENDING` / `REIMBURSED`（支出标记待报销/已报销；`REFUND` 若为 `REIMBURSED` 表示报销入账，否则为普通退款） |
| `recurringRuleId` | `Int64?` | *(v2)* 由周期规则自动生成时记录来源规则 ID |
| `installmentPlanId` | `Int64?` | *(v2)* 由分期计划入账时记录来源分期 ID |
| `createdAtEpochMs` / `updatedAtEpochMs` | `Int64` | 创建与修改时间戳 |

### 5. `Budget`（月度/发薪日周期预算）
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `ledgerId` | `Int64` | 账本 ID，默认 `1` |
| `yearMonth` | `String` | 预算周期锚点月份，格式 `"YYYY-MM"`（配合 `budgetStartDay` 界定起止日） |
| `categoryId` | `Int64?` | `null` 表示周期**总预算**；非空表示对应支出分类预算（父分类预算自动汇总子分类并扣除关联退款/报销） |
| `limitCents` | `Int64` | 预算上限（分，`> 0` 为有效限额；`0` 用作“自该周期起停用/清除”标记） |
| `updatedAtEpochMs` | `Int64` | 更新时间戳 |

### 6. `RecurringRule`（周期记账规则）*(v2)*
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `name` | `String` | 规则名称（如“每月房租”“订阅会员”） |
| `type` | `Enum` | `EXPENSE` / `INCOME` / `TRANSFER` |
| `amountCents` | `Int64` | 金额（分，`> 0`） |
| `categoryId` / `accountId` / `toAccountId` | `Int64?` / `Int64` | 对应入账分类与账户 |
| `note` / `tagIds` | `String` / `List<Int64>` | 自动入账携带的备注与标签 |
| `frequency` | `Enum` | `DAILY` / `WEEKLY` / `MONTHLY` / `YEARLY` / `WORKDAYS` |
| `interval` | `Int` | 重复间隔（`>= 1`） |
| `dayOfMonth` / `dayOfWeek` | `Int?` | 月/年锚定日期（`1..31`，小月自动夹逼）或周几（`1..7`） |
| `startDateIso` / `endDateIso` | `String` / `String?` | `YYYY-MM-DD` 起止日期 |
| `nextRunDateIso` / `lastRunDateIso` | `String` / `String?` | 下次计划入账日与上次执行日 |
| `isEnabled` | `Boolean` | 是否启用（超过 `endDateIso` 自动停用） |

### 7. `InstallmentPlan`（信用卡分期计划）*(v2)*
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `Int64` | 主键 |
| `name` | `String` | 分期名称（如“笔记本 12 期分期”） |
| `accountId` / `categoryId` | `Int64` | 关联账户与支出分类 |
| `totalPrincipalCents` | `Int64` | 分期总本金（分，首期吸收整除余数分） |
| `totalPeriods` / `completedPeriods` | `Int` | 总期数（`2..120`）与已入账期数 |
| `feePerPeriodCents` | `Int64` | 每期手续费（分，`>= 0`；提前结清仅记剩余本金） |
| `startDateIso` / `nextDueDateIso` | `String` | 首期日期与下期到期日（`YYYY-MM-DD`） |
| `autoPost` | `Boolean` | 到期是否自动入账 |
| `status` | `Enum` | `ACTIVE` / `COMPLETED` / `CANCELLED` |
| `note` | `String` | 备注 |

### 8. 版本化 JSON 备份格式演进（`schemaVersion = 5`，向下兼容 `v1 / v2 / v3 / v4`）

```json
{
  "schemaVersion": 5,
  "appName": "Saifu",
  "exportedAtEpochMs": 1797686400000,
  "budgetStartDay": 1,
  "ledgers": [ ... ],
  "currencyRates": [ ... ],
  "accounts": [ ... ],
  "categories": [ ... ],
  "budgets": [ ... ],
  "tags": [ ... ],
  "recurringRules": [ ... ],
  "installmentPlans": [ ... ],
  "transactions": [ ... ],
  "tombstones": [
    { "entityType": "TRANSACTION", "entityKey": "42", "deletedAtEpochMs": 1797686401234 }
  ],
  "attachments": [
    { "sha256": "<64-hex>", "fileName": "<64-hex>.jpg", "sizeBytes": 128430, "updatedAtEpochMs": 1797686401234 }
  ],
  "savingsGoals": [ ... ],
  "savingsContributions": [ ... ],
  "ledgerMembers": [ ... ]
}
```

#### Schema v3 & v4 增量同步契约说明
1. **v3 多账本与多币种扩展**：新增 `ledgers`（`Ledger`）、`currencyRates`（`CurrencyRate`），以及 `Transaction.externalId`（用于微信/支付宝账单导入去重）、`RecurringRule.ledgerId`、`InstallmentPlan.ledgerId`。
2. **v4 双向增量合并（LWW + Tombstone）**：
   - `Category`、`Tag`、`Ledger`、`CurrencyRate`、`Account`、`Transaction`、`Budget`、`RecurringRule`、`InstallmentPlan` 均具备 `updatedAtEpochMs`；
   - 物理删除实体（如 `Transaction`、`RecurringRule`、`InstallmentPlan`、`CurrencyRate`）时在本地持久化 `SyncTombstone(entityType, entityKey, deletedAtEpochMs)`；
   - 双端合并引擎 `SnapshotMerger`（Kotlin `core-domain` 与 Swift `SaifuCore` 1:1 镜像）先处理 Tombstone 覆盖，再按 `updatedAtEpochMs` 执行 Last-Write-Wins；对于双端离线新建导致的同 ID 不同实体（`createdAtEpochMs` 或核心指纹不一致），自动将远端实体重分配新 ID 并级联更新 `relatedTransactionId`、`parentId`、`accountId` 等引用；合并完成后基于账户期初余额与全量有效流水重算所有账户实时余额，确保绝对账实一致。
3. **WebDAV 路径与 SHA-256 票据附件同步**：
   - 远端主快照文件位于 `<remoteFolder>/saifu-backup-v5.json`（首次升级时兼容回退读取 `saifu-backup-v4.json` / `saifu-backup-v3.json`）；
   - 票据图片按内容 SHA-256 命名存储为 `<sha256>.jpg`，同步时通过 `HEAD` 探测远端是否已存在，仅 `PUT` 上传缺失文件并 `GET` 拉取远端清单中本地缺失的票据图片至 `<remoteFolder>/attachments/<sha256>.jpg`。
4. **向后兼容**：读取历史 `schemaVersion = 1 / 2 / 3 / 4` 快照时，缺失字段（`ledgers`、`currencyRates`、`tombstones`、`attachments`、`savingsGoals`、`savingsContributions`、`ledgerMembers`、`updatedAtEpochMs` 等）均安全回退至确定性默认值，保证历史备份 100% 可恢复。

### 9. Phase 4.2 端侧智能解析、高级统计与多源账单导入（零云端依赖）
1. **端侧离线 OCR 与语音/NLP 解析**：
   - **图像/PDF 文本提取**：Android 采用 Google ML Kit 中文/拉丁离线包（`text-recognition-chinese`）+ `PdfRenderer` 兜底，Apple 采用 `Vision` (`VNRecognizeTextRequest`) + `PDFKit`（原生文本提取，扫描页自动回退 Vision OCR），全程离线运行、零图片上传。
   - **纯领域解析器（双端 1:1 镜像）**：`ReceiptOcrParser` 负责从无序 OCR 文本行中加权提取合计金额、候选金额列表、商户名、日期、币种、退款语义与商品行；`QuickBookkeepingParser` 扩展支持多币种（`$`/`USD`/`JPY`/`EUR`/`GBP`/`HKD` 等）、相对日期、账户间转账（`从A转到B`）、`#多标签` 与分期计划短语（`分N期 每期手续费X`）。
2. **高级分析引擎（`LedgerAnalytics` 扩展）**：
   - 新增 `ReportPeriodMode`（`MONTHLY` / `QUARTERLY` / `YEARLY` / `CUSTOM`）与任意日期区间汇总；
   - 新增 **年度收支热力图**（52 周×7 天网格 + 分位数强度 0–4）、**多月资产净值历史回溯趋势**（基于当前余额与 `BalanceDeltaCalculator` 按月逆向回滚计算各月末总资产/总负债/净资产）及 **3 列现金流桑基图**（按收入分类/期初调剂 → 资金池 → 支出分类/结余构建有向流量边）。
3. **多源账单导入与自定义 CSV 映射模板**：
   - `BillImportParser` 统一支持微信支付 CSV、支付宝 CSV、Apple Card CSV、主流中文/通用银行 CSV、银行对账单 PDF 文本及用户自定义 `CustomCsvTemplate`（表头行号、分隔符、日期/金额/方向/商户/备注/分类/单号/币种列索引，本地分别持久化于 Android DataStore 与 Apple UserDefaults）。

### 10. Phase 5 财务规划、共享账本、在线汇率、E2EE 与国际化（Schema v5）

Android Room 升级至 `version = 5`（显式 `MIGRATION_4_5`），与 Apple `SaifuCore` 保持 Schema v5 1:1 同步契约：

1. **存钱目标与心愿单（`SavingsGoal` & `SavingsContribution`）**：
   - `SavingsGoal`：`id`, `ledgerId`, `name`, `iconKey`, `colorHex`, `targetAmountCents`, `savedAmountCents`, `currencyCode`, `linkedAccountId`, `targetDateIso`, `monthlyPlanCents`, `status` (`ACTIVE` / `COMPLETED` / `ARCHIVED`), `note`, `createdAtEpochMs`, `updatedAtEpochMs`。
   - `SavingsContribution`：`id`, `goalId`, `amountCents`（正数为存入、负数为取出）, `occurredAtEpochMs`, `note`, `createdAtEpochMs`, `updatedAtEpochMs`。
   - 领域计算器 `SavingsGoalCalculator` 自动判断绑定账户余额实时映射或手动存取累计，推算达成日期（ETA）、截止日所需月定投额、进度健康度及多币种折算汇总；同步 Tombstone 扩展支持 `SAVINGS_GOAL` 与 `SAVINGS_CONTRIBUTION`。
2. **家庭 / 伴侣共享账本与 AA 分摊（`LedgerMember` & `TransactionSplit`）**：
   - `Ledger` 新增 `isShared: Boolean` 与 `sharedRoomCode: String`；`LedgerMember` 包含 `id`, `ledgerId`, `name`, `avatarColorHex`, `isOwner`, `isArchived`, `createdAtEpochMs`, `updatedAtEpochMs`（Tombstone 类型 `LEDGER_MEMBER`）。
   - `Transaction` 新增 `paidByMemberId: Int64?`、`splitMethod: SplitMethod`（`NONE` / `EQUAL` / `PERCENTAGE` / `EXACT`）及 `splits: List<TransactionSplit>`（`memberId`, `amountCents`, `shareRatio?`）。
   - 领域计算器 `SharedLedgerCalculator` 提供均分（首项吸收余数分）、按比例、按精确金额分摊校验、各成员垫付/应付/净余额汇总、贪心匹配**最少转账笔数结算方案**，以及共享房间快照抽取与合并（`extractSharedLedgerSnapshot` / `mergeSharedLedgerSnapshot`）。
   - WebDAV 共享房间采用独立隔离路径 `<remoteFolder>/shared/<roomCode>/saifu-shared-v5.json`，仅传输该共享账本元数据、成员与账单，严格隔离成员各自的其他私有账本。
3. **在线实时汇率自动刷新（`ExchangeRateParser`）**：
   - 主数据源 `https://open.er-api.com/v6/latest/CNY`（免 Key），自动回退 `https://api.frankfurter.app/latest?from=CNY`（ECB 欧洲央行）；双端通过 `ExchangeRateParser.parseAndMerge` 统一归一化为锚定 `CNY` 的 `rateToCny`，仅更新已存在币种并保留用户自定义小众币种汇率；支持手动刷新与每日自动静默刷新开关，无网时完全离线兜底。
4. **全链路端到端加密 E2EE（`SAIFU_E2EE_V1` · `SnapshotCryptoCodec`）**：
   - 覆盖 WebDAV 主库同步、WebDAV 共享账本房间与本地 JSON 加密导出/自动识别解密恢复，口令最低 6 位。
   - 跨平台字节级互通规范：
     - **KDF**：`PBKDF2-HMAC-SHA256`，随机 16 字节 `salt`，默认 `120,000` 次迭代（校验安全范围 `10,000..2,000,000`），派生 256-bit 对称密钥；
     - **AEAD 加密**：`AES-256-GCM`，随机 12 字节 `nonce`，16 字节认证 `tag`（Android 使用 `javax.crypto` `AES/GCM/NoPadding` 拆离尾部 16B tag，Apple 使用 `CommonCrypto` + `CryptoKit.AES.GCM`）；
     - **信封格式（`EncryptedBackupEnvelope`）**：

```json
{
  "format": "SAIFU_E2EE_V1",
  "kdf": "PBKDF2-HMAC-SHA256",
  "iterations": 120000,
  "cipher": "AES-256-GCM",
  "saltBase64": "<16-byte-base64>",
  "nonceBase64": "<12-byte-base64>",
  "ciphertextBase64": "<ciphertext-base64>",
  "tagBase64": "<16-byte-gcm-tag-base64>",
  "schemaVersion": 5,
  "encryptedAtEpochMs": 1797686400000
}
```

5. **多语言国际化（i18n）**：
   - 统一支持 `AppLanguage`：`SYSTEM`（跟随系统）/ `ZH_CN`（简体中文）/ `EN`（English）/ `JA`（日本語）；Android 基于 `AppCompatDelegate.setApplicationLocales` + `values` / `values-en` / `values-ja` 资源，Apple 基于 `SaifuStrings` + SwiftUI `.environment(\.locale, ...)` 实时响应切换。
