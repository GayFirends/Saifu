# Saifu（财簿）多平台个人记账 App

一款 **无广告、无开屏、离线优先、3秒快记、多平台可扩展** 的个人记账应用。当前已完成 **Android v2.0（Phase 1 MVP + Phase 2 财务深化 + Phase 3 多账本/多币种/账单导入/云同步/小组件）**，并按照系统平台分目录组织，预留 `iOS/` 等后续平台扩展空间。

## 已实现功能概览

### Phase 1（v1.0 MVP）
- **极速记账与流水明细**：支出 / 收入 / 转账三类账单、内置加减法计算器键盘、“再记一笔”、按月汇总与按日倒序分组。
- **收支日历与多维搜索**：月历每日收支透视与按日补记；关键词 + 类型 / 分类 / 账户组合筛选。
- **多账户资产与多维统计**：资金账户与信用负债账户实时原子余额联动；月/年视图环形图、趋势柱状图与分类下钻。
- **预算与自定义发薪日**：月度总预算 + 分类预算、自定义预算起始日（`1..31`）、新周期自动沿用/单期覆盖/清除与 80%/100% 预警。
- **数据备份与外观**：UTF-8 BOM CSV 账单导出、版本化 JSON 全量备份恢复（SAF）、浅色/深色/跟随系统主题。

### Phase 2（v1.1 进阶财务与习惯养成）
- **周期记账（F10）**：支持每天、工作日、每周、每月、每年定时规则与起止日期；启动补记 + WorkManager 后台自动入账，支持立即入账与启停编辑。
- **二级分类、多标签与票据附件（F11）**：树形两级分类体系（统计与预算支持「一级汇总 / 二级明细」切换与子分类归集）；多标签管理、记账页快速新建与按标签筛选；Photo Picker 本地压缩保存票据图片并支持全屏预览。
- **退款与报销管理（F12）**：支持对任意支出发起单笔/多笔部分退款及待报销/已报销流转；退款与报销入账自动冲减原支出分类统计与预算（绝不虚增收入）并回增收款账户余额；独立报销管理页支持单笔与批量报销入账。
- **信用卡进阶管理与分期（F13）**：信用卡额度、账单日、还款日、已用/可用额度进度条、还款倒计时、当日刷卡免息期测算及到期前本地通知提醒；完整分期计划管理（自动入账、手动入账下一期、按剩余本金提前结清、取消/删除）。
- **每日记账提醒与应用锁（F14）**：可自定义时间的每日记账本地通知提醒（兼容 Android 13+ `POST_NOTIFICATIONS` 动态权限）；4–6 位加盐 SHA-256 PIN 应用锁 + 系统指纹/面容生物识别解锁，支持冷启动与切入后台超时自动锁定。

### Phase 3（v2.0 多账本、多币种、账单导入与云同步）
- **多账本隔离**：支持创建/编辑/归档家庭、旅行、项目等独立账本，明细、统计与搜索均按当前激活账本实时隔离，明细页顶部一键切换。
- **多币种与汇率换算**：内置 11 种常用货币（以 CNY 为基准），支持自定义汇率与新增 ISO 币种；记一笔页面支持实时选择币种，资产净值按汇率自动折算。
- **微信 / 支付宝 CSV 账单导入**：SAF 文件选择 + UTF-8 / GB18030-GBK 自动编码识别、关键词自动分类、导入前逐条修改分类、按交易单号 (`externalId`) 与指纹自动去重并批量原子入账。
- **WebDAV 云同步与自动备份**：支持坚果云、Nextcloud、NAS 等标准 WebDAV 服务，提供连接测试、手动 Push/Pull 全量 JSON 快照（Schema v3，向下兼容 v1/v2）及 WorkManager 每日联网自动云备份。
- **桌面小组件与快捷方式**：提供桌面一键记账 Widget（记支出 / 记收入 / 记转账）与长按应用图标 App Shortcuts，直达记账页。

## 目录结构

```text
saifu/
├── README.md                              # 仓库说明与构建运行指南
├── docs/                                  # 跨平台共享文档
│   ├── 01-competitive-research.md         # 同类记账 App 互联网调研报告
│   ├── 02-product-and-dev-plan.md         # 产品设计、页面跳转与分阶段开发计划
│   └── 03-architecture-and-schema.md      # 技术选型依据与跨平台数据契约（Schema v1/v2/v3）
└── Android/                               # Android 客户端（Kotlin + Jetpack Compose + Room）
    ├── gradlew / settings.gradle.kts / build.gradle.kts
    ├── core-domain/                       # 纯 Kotlin JVM 领域层（零 Android 依赖，便于未来抽离 KMP）
    │   └── src/main/kotlin/com/saifu/domain/
    │       ├── model/                     # Account, Category, Tag, Transaction, Budget, Ledger, CurrencyRate, WebDavConfig 等
    │       ├── repository/                # SaifuRepository & SaifuPreferences 接口
    │       ├── usecase/                   # BalanceDeltaCalculator, LedgerAnalytics, BudgetCycle/Recurring/CreditCard/Installment Calculators
    │       ├── util/                      # MoneyFormatter, ExpressionEvaluator, PinSecurityHelper, CurrencyConverter
    │       ├── codec/                     # CsvBackupCodec, JsonBackupCodec (Schema v1/v2/v3), BillImportParser
    │       └── seed/                      # 默认账本/账户/二级分类/标签与演示数据
    └── app/                               # Android 应用模块
        └── src/main/java/com/saifu/android/
            ├── data/                      # Room SQLite (v3 + MIGRATION_1_2/2_3)、DAO、事务仓储、DataStore 设置
            ├── system/                    # WorkManager 后台任务与自动云备份、WebDAV 客户端、CSV 编码读取、桌面小组件、应用锁
            ├── di/                        # AppContainer 依赖注入
            └── ui/                        # Material 3 主题、自定义图表与计算器键盘、ViewModels、19 个页面与导航
```

> 后续扩展 iOS 版本时，在仓库根目录新建 `iOS/` 目录，按 `docs/03-architecture-and-schema.md` 的跨平台数据契约实现，或将 `Android/core-domain` 提升为顶层 `shared/` Kotlin Multiplatform 模块供 `Android/` 与 `iOS/` 共同复用。

## Android 版本构建、运行与测试

### 环境要求
- **JDK**: 17+
- **Android SDK**: `compileSdk = 35`（`minSdk = 26`，`targetSdk = 35`）
- 配置环境变量 `ANDROID_HOME`（或在 `Android/local.properties` 中设置 `sdk.dir`）

### 常用命令（在 `Android/` 目录下执行）

```bash
cd Android

# 1. 运行纯 Kotlin 领域层 + Android ViewModel 全部单元测试
./gradlew :core-domain:test :app:testDebugUnitTest

# 2. 构建 Debug APK
./gradlew :app:assembleDebug
# 产物路径：Android/app/build/outputs/apk/debug/app-debug.apk

# 3. 安装并启动到已连接的 Android 真机或模拟器
./gradlew :app:installDebug
adb shell am start -n com.saifu.android/.MainActivity
```

### Android Studio 打开方式
直接在 Android Studio 中打开 `Android/` 目录即可同步 Gradle、预览 Compose 页面并运行到模拟器或真机。
