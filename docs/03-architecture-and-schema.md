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
├── Android/                            # ✅ 当前阶段实现：Android 客户端（Kotlin + Jetpack Compose，v1.1 Phase 2 已完成）
├── iOS/                                # 🔜 未来规划：iOS 客户端（Swift + SwiftUI，当前阶段不创建代码）
└── shared/                             # 🔜 未来规划（可选）：升级 KMP 时从 Android/core-domain 抽离的跨平台核心模块
```

> 注：按要求当前阶段无需创建 `iOS/` 或其他平台的实现代码，仅落地 `Android/` 工程与跨平台设计文档。

---

## 二、主要技术选型与依据

| 技术决策 | 选型方案 | 选型依据（兼顾当下 Android 与未来多平台） |
| --- | --- | --- |
| **Android 开发语言与 UI 框架** | **Kotlin 2.0 + Jetpack Compose + Material 3** | 官方现代首选方案；声明式 UI 与 iOS 的 **SwiftUI** 在状态驱动（UDF）、布局组合与组件心智模型高度一致，未来并行开发 `iOS/` 时可 1:1 映射页面结构与状态机，且无跨端桥接性能损耗，后续接入桌面小组件（Glance）、系统通知/无障碍自动记账最顺畅。 |
| **架构分层** | **Clean Architecture + UDF（纯 Kotlin `core-domain` + `data/` + `system/` + `ui/`）** | 强制规定 `core-domain` 模块**禁止引入任何 `android.*` 或 `androidx.*` 包**，仅使用标准 Kotlin 与纯函数算法（计算器、统计汇总、预算/周期/信用卡/分期算法、PIN 哈希、CSV/JSON 编解码）。未来引入 `iOS/` 时，既可将 `core-domain` 直接提升为 **Kotlin Multiplatform (`shared/`)**，也可作为精确规格 1:1 移植为 Swift。 |
| **为什么现阶段未采用 Flutter** | 原生分目录方案优先于单仓 Flutter | 1) 仓库要求按平台建立顶层 `Android/`、`iOS/` 独立目录，原生工程天然契合目录隔离；2) 记账 App 后续高价值功能（Android 自动记账/无障碍、桌面小组件、iOS 快捷指令/锁屏组件）高度依赖原生 OS 能力；3) 避免引入 Flutter 引擎体积与平台 Channel 维护成本。 |
| **本地持久化与演进** | **Room (SQLite v2 + `MIGRATION_1_2`)** + **DataStore Preferences** | SQLite 是 Android 与 iOS（CoreData / GRDB / SQLite.swift）共同的底层事实标准，且支持 ACID 事务（保证“写入账单/退款/报销/周期/分期 + 更新账户余额”原子成功）；通过显式 `MIGRATION_1_2` 平滑升级 Phase 1 数据，零丢失。 |
| **后台任务与提醒** | **WorkManager** + **NotificationCompat** | 后台定时执行 `RecurringAndInstallmentWorker`（每 6 小时补记到期周期与自动分期）、`CreditCardReminderWorker`（每 12 小时检查还款窗口并按日去重提醒）、`DailyReminderWorker`（按设定时刻每日提醒，兼容 Android 13+ `POST_NOTIFICATIONS` 动态权限）。 |
| **隐私安全与媒体附件** | **加盐 SHA-256 PIN (`PinSecurityHelper`) + `BiometricPrompt` + Photo Picker 本地存储** | PIN 仅以随机 16 字节盐 + SHA-256 哈希和恒定时间比较存储；`MainActivity` 继承 `FragmentActivity` 支持系统生物识别；`AppLockController` 控制冷启动与后台超 10 秒锁定，并在启动系统选择器前短暂豁免；票据图片经 `AttachmentStorage` 缩放压缩保存至应用私有目录 `filesDir/attachments`。 |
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

### 8. 版本化 JSON 备份格式（`schemaVersion = 2`，向下兼容 `v1`）
```json
{
  "schemaVersion": 2,
  "appName": "Saifu",
  "exportedAtEpochMs": 1797686400000,
  "budgetStartDay": 1,
  "accounts": [ ... ],
  "categories": [ ... ],
  "budgets": [ ... ],
  "tags": [ ... ],
  "recurringRules": [ ... ],
  "installmentPlans": [ ... ],
  "transactions": [ ... ]
}
```
> 历史 `schemaVersion = 1` 备份不含 `tags`、`recurringRules`、`installmentPlans` 及 v2 扩展字段，导入时全部安全回退默认值，实现 100% 向下兼容。`iOS/` 端后续只需实现同一套 Schema v2 JSON Codec 与领域算法，即可与 `Android/` 端无缝双向互导数据。
