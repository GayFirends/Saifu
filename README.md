<div align="center">

# 💰 Saifu（财簿）

### 纯净 · 离线优先 · 3 秒快记 · 多平台原生个人财务记账应用

<p>
  <img alt="Android" src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" />
  <img alt="iOS / iPadOS" src="https://img.shields.io/badge/iOS%20%2F%20iPadOS-17.0%2B-000000?style=flat-square&logo=apple&logoColor=white" />
  <img alt="macOS" src="https://img.shields.io/badge/macOS-14.0%2B-0071E3?style=flat-square&logo=macos&logoColor=white" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" />
  <img alt="Swift" src="https://img.shields.io/badge/Swift-5.9%2B-F05138?style=flat-square&logo=swift&logoColor=white" />
  <img alt="Schema" src="https://img.shields.io/badge/Backup%20Schema-v4%20(v1%E2%80%93v3%20兼容)-0F766E?style=flat-square" />
</p>

**无开屏广告 · 无理财推销 · 无需强制登录 · Android 与 Apple 全家桶双端原生体验 · Schema v4 双向增量互通**

[核心特性](#-核心特性) · [应用截图](#-应用截图) · [快速上手](#-快速上手与构建运行) · [多端同步与数据互通](#-多端同步与数据互通) · [架构与目录](#-项目架构与目录结构) · [未来计划表](#-未来计划表roadmap) · [文档与贡献](#-相关文档与参与贡献)

</div>

---

## 📖 项目简介

**Saifu（财簿）** 是一款遵循**纯净、离线优先、账实一致**理念打造的多平台个人记账与资产管理应用。项目采用**按平台独立原生实现 + 跨平台统一数据契约（Schema v4）**的架构策略：

- **Android 端 (`v4.2.0`)**：基于 **Kotlin 2.0 + Jetpack Compose + Material 3 + Room SQLite** 构建，核心领域层 `core-domain` 零 Android 依赖；支持微信/支付宝支付通知本地监听、端侧 ML Kit 小票/截图与 PDF 离线 OCR、系统语音与增强自然语言快记。
- **Apple 多端 (`v4.2.0`)**：基于 **Swift 5.9 + SwiftUI + Swift Charts + Vision + Speech + PDFKit + WidgetKit + App Intents** 单工程原生支持 **iOS 17+、iPadOS 17+ 与 macOS 14+**，iPhone 采用底部 4-Tab 导航，iPad 与 Mac 自动适配 `NavigationSplitView` 侧边栏与 `⌘N` 快捷键，支持端侧 Vision 小票/PDF OCR、语音快记、Siri 与快捷指令一句话快记及 Apple Pay 自动化入账。
- **双端无缝互通**：两端的金额均以整数最小货币单位（**分 / `Int64`**）存储以彻底避免浮点误差，并共享同一套版本化 JSON 快照（`saifu-backup-v4.json`，向下兼容 v1/v2/v3），可通过 **WebDAV 双向增量合并与 SHA-256 票据图片同步**或**本地 JSON 备份**在 Android、iPhone、iPad、Mac 之间无损流转。

---

## ✨ 核心特性

### 1. 极速记账、端侧智能采集与账单管理
- **3 步极速录入**：支持 **支出 / 收入 / 转账 / 退款**，内置支持 `+`/`-` 实时求值的定制计算器键盘与「再记一笔」连续录入。
- **端侧小票 OCR 与语音/NLP 快记（100% 离线隐私）**：Android 集成 **ML Kit 中英文离线 OCR**，Apple 集成 **Vision (`VNRecognizeTextRequest`) + Speech**，拍小票或选支付截图即可本地提取商户、时间与候选金额并支持一键附带凭证存档；语音或一句话录入支持多币种（`$`/`USD`/`JPY` 等）、相对日期（`昨天`/`上周五`）、账户转账（`从招行转到微信 500`）、`#多标签` 及分期语义（`分12期 每期手续费15`）。
- **二级分类与多标签**：树形两级分类体系（统计支持「一级汇总 / 二级明细」切换，父分类预算自动归集子分类支出）+ 多标签自由组合 + 本地压缩票据图片附件与全屏预览。
- **收支日历与多维搜索**：7 列月历透视每日收支并支持指定日期补记；支持按关键词、收支类型、分类、账户、标签组合检索。

### 2. 资产负债、高级图表与进阶财务
- **实时原子余额联动**：所有账单增、删、改均以事务原子方式更新对应账户余额，实时呈现 **总资产 / 总负债 / 净资产**。
- **自定义报表周期与高级可视化图表**：支持 **按月 / 按季 / 按年 / 自定义起止日期**（含近 7 天、近 30 天、本季度等快捷区间）灵活出表；新增 **52 周×7 天年度收支热力图**（分位数着色、支出/收入切换、点按单日明细）、**多月资产净值/总资产/总负债历史回溯折线曲线**（6/12 个月）及 **3 列贝塞尔现金流桑基图**（资金流入 → 资金池 → 分类流出与结余，支持交互高亮）。
- **退款与报销闭环**：支持单笔/多笔部分退款（校验累计退款 ≤ 原支出）及「待报销 → 已报销」单笔/批量核销；退款与报销入账自动冲减原分类净支出与预算，绝不虚增收入。
- **信用卡与分期计划**：管理授信额度、账单日、还款日、额度利用率进度条、还款倒计时、当日刷卡免息期测算及到期前提醒；完整支持分期拆账（首期吸收余数分）、自动/手动入账及按剩余本金提前结清。
- **周期记账与发薪日预算**：支持每天、工作日、每周、每月、每年自动入账（后台定时 + 启动补记）；支持按发薪日（`1..31` 日）自定义预算周期、新周期自动沿用/单期覆盖与 80%/100% 预警。

### 3. 多场景扩展、导入与隐私安全
- **多账本与多币种**：独立隔离家庭、旅行、项目等账本；内置 **11 种常用货币**（锚定 CNY）及自定义 ISO 币种汇率，外币消费与资产按汇率自动折算汇总。
- **多平台 CSV / PDF 账单导入与自定义模板**：自动识别 UTF-8 / UTF-8 BOM / GB18030 (GBK) 编码，原生支持 **微信支付、支付宝、Apple Card、主流银行 CSV 与银行对账单 PDF**（原生文本提取 + 扫描件端侧 OCR 兜底）；内置可视化 **自定义 CSV 列映射模板编辑器**（实时表头预览、字段映射、实时试解析与本地持久化复用），配合关键词智能分类、按交易单号 (`externalId`) 与指纹双重去重后原子入账。
- **WebDAV 双向增量同步与图片附件同步**：原生支持坚果云、Nextcloud、群晖/飞牛 NAS 等标准 WebDAV 服务，基于 `updatedAtEpochMs`（LWW）+ Tombstone 逻辑删除 + 离线 ID 冲突自动重分配实现双向增量合并，并按 SHA-256 内容寻址增量同步票据图片（`attachments/<sha256>.jpg`）；同时保留全量 Push/Pull、UTF-8 BOM CSV 导出与 Schema v4 JSON 全量备份恢复。
- **自动化记账、小组件与隐私保护**：Android 端支持本地监听微信支付/支付宝付款与收款通知进入待确认队列一键入账；Apple 端提供 **App Intents / Siri / 快捷指令**（一句话记账、快速记一笔、查询本月收支，适配轻点背面、操作按钮与 Apple Pay 自动化）；双端均配备桌面/锁屏小组件、每日记账提醒、4–6 位随机盐值 SHA-256 PIN 应用锁及生物识别解锁。

---

## 📱 应用截图

> 以下均为使用内置演示数据在 Android 模拟器（1080×2400）与 iOS 模拟器（iPhone）上实机截取的界面。

### Android 端（Material 3 · Jetpack Compose）

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-ledger.png" alt="Android 账单明细" width="220" /><br />
      <b>账单明细 &amp; 预算进度</b>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-quick-add.png" alt="Android 极速记一笔" width="220" /><br />
      <b>3 秒快记 &amp; 计算器键盘</b>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-statistics.png" alt="Android 统计报表" width="220" /><br />
      <b>多维统计 &amp; 分类环形图</b>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-assets.png" alt="Android 资产账户" width="220" /><br />
      <b>多账户净资产 &amp; 信用卡</b>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-budget.png" alt="Android 发薪日预算" width="220" /><br />
      <b>自定义发薪日周期预算</b>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-calendar.png" alt="Android 收支日历" width="220" /><br />
      <b>收支日历 &amp; 按日补记</b>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-dark-ledger.png" alt="Android 深色模式" width="220" /><br />
      <b>原生深色模式</b>
    </td>
    <td align="center" width="25%">
      <sub>更多页面内置于 App：周期记账、报销核销、分期管理、多账本、多币种汇率、微信/支付宝 CSV 导入与 WebDAV 云同步。</sub>
    </td>
  </tr>
</table>

### Apple 端（SwiftUI · iOS / iPadOS / macOS）

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/ios-ledger.png" alt="iOS 账单明细" width="230" /><br />
      <b>账单明细（浅色模式）</b>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/ios-quick-add.png" alt="iOS 极速记一笔" width="230" /><br />
      <b>记一笔 &amp; 二级分类键盘</b>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/ios-dark-ledger.png" alt="iOS 深色模式" width="230" /><br />
      <b>原生深色模式</b>
    </td>
  </tr>
</table>

---

## 📊 各平台能力矩阵

| 功能模块 | Android (`v4.2.0`) | iOS / iPadOS (`v4.2.0`) | macOS (`v4.2.0`) |
| :--- | :---: | :---: | :---: |
| 极速记账 / 计算器键盘 / 再记一笔 | ✅ | ✅ | ✅（含 `⌘N` 快捷键） |
| 端侧智能采集（小票/截图 OCR &amp; 语音/NLP 快记） | ✅（ML Kit + 系统语音） | ✅（Vision + Speech） | ✅（Vision + Speech） |
| 流水明细 / 收支日历 / 多维搜索 | ✅ | ✅ | ✅（侧边栏视图） |
| 多维统计与高级图表（季/自定义周期、热力图、净值曲线、桑基图） | ✅ | ✅ | ✅ |
| 自定义发薪日预算周期 / 分类预算 / 自动沿用 | ✅ | ✅ | ✅ |
| 二级分类 / 多标签 / 票据图片附件 | ✅ | ✅ | ✅ |
| 周期记账 / 退款与批量报销 / 信用卡与分期 | ✅ | ✅ | ✅ |
| PIN 应用锁 / 生物识别 / 本地定时提醒 | ✅ | ✅ | ✅ |
| 多账本隔离 / 11+ 多币种汇率换算 | ✅ | ✅ | ✅ |
| 多平台账单导入（微信 / 支付宝 / Apple Card / 银行 CSV &amp; PDF / 自定义模板） | ✅ | ✅ | ✅ |
| WebDAV 双向增量合并 &amp; SHA-256 票据同步（Schema v4） | ✅ | ✅ | ✅ |
| 自动化快记（通知监听 / Siri &amp; 快捷指令） | ✅（微信/支付宝通知监听） | ✅（App Intents / Siri / 快捷指令） | ✅（App Intents / Spotlight） |
| 桌面 / 锁屏小组件与深链快捷记账 | ✅（AppWidget + Shortcuts） | ✅（WidgetKit 桌面 + 锁屏） | ✅（WidgetKit 桌面） |

---

## 🚀 快速上手与构建运行

### 1. 克隆仓库

```bash
git clone <your-repo-url> saifu
cd saifu
```

### 2. Android 端构建与测试

#### 环境要求
- **JDK**：17+
- **Android Studio**：Ladybug (2024.2) 或更高版本
- **Android SDK**：`compileSdk = 35`、`minSdk = 26`（Android 8.0+）、`targetSdk = 35`
- 配置环境变量 `ANDROID_HOME`，或在 `Android/local.properties` 中写入 `sdk.dir=/path/to/Android/sdk`

#### 命令行运行

```bash
cd Android

# 1. 运行纯 Kotlin 领域层 + Android ViewModel 单元测试
./gradlew :core-domain:test :app:testDebugUnitTest

# 2. 构建 Debug APK（产物：Android/app/build/outputs/apk/debug/app-debug.apk）
./gradlew :app:assembleDebug

# 3. 安装并启动到已连接的 Android 真机或模拟器
./gradlew :app:installDebug
adb shell am start -n com.saifu.android/.MainActivity
```

> 💡 **Android Studio 方式**：直接打开 `Android/` 目录即可自动同步 Gradle、预览 Jetpack Compose 页面并一键运行。首次体验可在 **设置 → 体验与重置 → 载入示例数据** 中一键生成演示账单。

#### Release 签名构建（可选）
在 `Android/` 目录创建 `keystore.properties`（已被 `.gitignore` 忽略，切勿提交到仓库）：

```properties
storeFile=your-release.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

然后执行 `./gradlew :app:assembleRelease`。

---

### 3. Apple 多端构建与测试（iOS / iPadOS / macOS）

#### 环境要求
- **macOS**：14.0 (Sonoma) 或更高版本
- **Xcode**：16.0+（Swift 5.9+）
- **目标系统**：iOS 17.0+ / iPadOS 17.0+ / macOS 14.0+

#### 命令行运行领域层单元测试

```bash
# 如命令行默认指向 CommandLineTools，先指定完整 Xcode 路径
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer

cd iOS
swift test
```

#### 在 Xcode 中运行 App 与小组件

```bash
open iOS/Saifu.xcodeproj
```

在 Xcode 顶部 Scheme 选择 `Saifu`，目标设备可选择 **iPhone 模拟器 / 真机**、**iPad 模拟器 / 真机** 或 **My Mac**，按 `⌘R` 编译运行。若修改了 `iOS/project.yml`，可使用 [XcodeGen](https://github.com/yonaskolb/XcodeGen) 重新生成工程：`cd iOS && xcodegen generate`。

---

## ☁️ 多端同步与数据互通

Saifu 坚持 **数据归用户所有（Local-First & User-Owned）**，不依赖私有中心化云账号，提供三种自由的数据流转方式：

1. **WebDAV 双向增量合并与附件同步（推荐多端协同）**
   - 在 **设置 → WebDAV 云同步** 中填入服务器地址（如坚果云 `https://dav.jianguoyun.com/dav`、Nextcloud 或自建 NAS）、用户名与应用密码。
   - 双端默认读写 `<remoteFolder>/saifu-backup-v4.json`（自动兼容读取历史 `saifu-backup-v3.json`），采用 `updatedAtEpochMs`（LWW）+ Tombstone 逻辑删除 + 离线 ID 冲突自动重分配算法合并本地与远端变更，并按 SHA-256 增量同步 `<remoteFolder>/attachments/<sha256>.jpg` 票据图片，支持手动增量合并、全量 Push/Pull 及后台静默自动同步。
2. **本地 JSON 全量备份与恢复**
   - 支持导出 `schemaVersion = 4` 的完整 JSON 快照（含账本、账户、一二级分类、标签、预算、周期规则、分期计划、汇率、流水、逻辑删除 Tombstones 与附件清单），并 **100% 向下兼容历史 v1 / v2 / v3 备份**。
3. **多平台账单导入（CSV / PDF / 自定义模板）与 CSV 导出**
   - 支持直接导入微信支付、支付宝、Apple Card、主流银行 CSV 及银行对账单 PDF（扫描件自动走端侧离线 OCR 兜底），或通过内置自定义 CSV 映射模板适配任意第三方导出的账单文件，自动处理 GBK / UTF-8 编码并基于交易单号与内容指纹去重；亦可随时导出标准 UTF-8 BOM CSV 用 Excel / Numbers 进行二次分析。

---

## 🏗 项目架构与目录结构

```text
saifu/
├── README.md                                 # 仓库总览、截图、上手指南与路线图
├── docs/                                     # 跨平台共享文档与截图资源
│   ├── 01-competitive-research.md            # 同类记账 App 调研报告
│   ├── 02-product-and-dev-plan.md            # 产品设计、页面流程与验收标准
│   ├── 03-architecture-and-schema.md         # 技术选型与跨平台数据契约
│   └── screenshots/                          # Android / iOS 实机演示截图
├── Android/                                  # Android 客户端（Kotlin 2.0 + Compose + Room）
│   ├── core-domain/                          # 纯 Kotlin JVM 领域层（零 Android 依赖）
│   │   └── src/main/kotlin/com/saifu/domain/
│   │       ├── model/                        # Account, Category, Tag, Transaction, Budget, Ledger 等
│   │       ├── repository/                   # SaifuRepository & SaifuPreferences 抽象接口
│   │       ├── usecase/                      # 余额联动、统计分析、预算/周期/信用卡/分期核心算法
│   │       ├── util/                         # MoneyFormatter, ExpressionEvaluator, CurrencyConverter, PIN
│   │       ├── codec/                        # CsvBackupCodec, JsonBackupCodec (v1–v4), BillImportParser, SnapshotMerger, QuickBookkeepingParser, ReceiptOcrParser
│   │       └── seed/                         # 默认分类/账户/币种与演示数据生成器
│   └── app/                                  # Android 应用层（20+ 页面 + WorkManager + 通知监听 + 端侧 OCR + 小组件）
│       └── src/main/java/com/saifu/android/
│           ├── data/                         # Room SQLite (v4 + 显式迁移 + Tombstones)、DAO、DataStore（含自定义 CSV 模板）
│           ├── system/                       # WorkManager、WebDAV 增量同步、支付通知监听、ML Kit 小票/PDF OCR、应用锁、桌面小组件
│           ├── di/                           # AppContainer 手动依赖注入
│           └── ui/                           # Material 3 主题、自定义图表/计算器键盘、ViewModels、页面
└── iOS/                                      # Apple 全家桶原生工程（iOS / iPadOS / macOS）
    ├── Package.swift / project.yml           # SwiftPM 配置与 XcodeGen 工程描述
    ├── Saifu.xcodeproj/                      # Xcode 多端工程（Saifu + SaifuWidget）
    ├── Sources/SaifuCore/                    # 纯 Swift 领域层（与 Android core-domain 1:1 对齐）
    ├── Tests/SaifuCoreTests/                 # Swift Testing 领域层单元测试
    ├── SaifuWidget/                          # WidgetKit 桌面与锁屏小组件扩展
    └── SaifuApp/                             # 自适应 SwiftUI 视图、Services 与 ViewModel
```

### 核心设计约定
- **架构分层**：Clean Architecture + 单向数据流（UDF），Android 端 `core-domain` 与 Apple 端 `SaifuCore` 严格保持无 UI/平台耦合，全部核心算法拥有独立单元测试覆盖。
- **金额精度**：全链路使用整数分（`amountCents: Long / Int64`），分期拆账余数确定性由首期吸收，杜绝浮点数精度丢失。
- **软删除与完整性**：账户、分类、账本与标签均采用归档机制，保障历史流水统计永不失真。

---

## 🗺 未来计划表（Roadmap）

### 已完成里程碑

| 阶段 | 版本 | 核心交付内容 | 状态 |
| :--- | :---: | :--- | :---: |
| **Phase 1 · 核心闭环** | `v1.0` | 3 秒快记与计算器键盘、流水明细、收支日历、多维搜索、多账户原子余额、多维统计报表、自定义发薪日预算、CSV/JSON 备份、深色模式 | ✅ 已完成（Android &amp; Apple） |
| **Phase 2 · 财务深化** | `v1.1` | 周期记账、二级分类 / 多标签 / 票据图片附件、退款与报销关联核销、信用卡额度 / 免息期提醒与分期计划、每日提醒与 PIN / 生物识别应用锁 | ✅ 已完成（Android &amp; Apple） |
| **Phase 3 · 多端与协同** | `v2.0` / `v3.0` | iOS / iPadOS / macOS 原生多端客户端、多账本隔离、11+ 多币种汇率换算、微信/支付宝 CSV 导入去重、WebDAV 云同步、桌面与锁屏小组件 | ✅ 已完成（Android &amp; Apple） |
| **Phase 4.1 · 同步增强与自动化记账** | `v4.1` | Schema v4 双向增量合并（LWW + Tombstone + 离线 ID 冲突重分配）、WebDAV SHA-256 票据图片增量同步、Android 微信/支付宝支付通知监听半自动记账、Apple App Intents / Siri / 快捷指令一句话快记 | ✅ 已完成（Android &amp; Apple） |
| **Phase 4.2 · 智能解析与交互升级** | `v4.2` | 端侧离线小票/截图 OCR（ML Kit / Apple Vision）、语音与增强 NLP（多币种/相对日期/转账/`#标签`/分期）、季度与自定义报表周期、年度收支热力图 / 资产净值回溯折线 / 现金流桑基图、Apple Card / 银行 CSV &amp; PDF（含 OCR 兜底）与自定义 CSV 映射模板导入 | ✅ 已完成（Android &amp; Apple） |

### 后续规划（Phase 5）

| 阶段 | 目标时间窗 | 规划方向 | 具体功能项 | 优先级 |
| :--- | :---: | :--- | :--- | :---: |
| **Phase 5 · 财务规划与生态拓展** | `2027 H2` | 长期财务健康与共享协作 | - **存钱目标与心愿单（Savings Goals）**（绑定账户/定投进度、达成日期预测）<br>- **实时在线汇率自动刷新**（可选接入公开汇率 API，仍保持离线兜底）<br>- **家庭 / 伴侣共享账本**（基于自托管后端或端到端加密共享同步方案，支持成员分摊）<br>- **数据端到端加密（E2EE）**（WebDAV 快照支持用户口令加密）<br>- **跨端生态与体验打磨**：watchOS / Wear OS 抬腕语音快记、iCloud CloudKit 可选同步、多语言国际化（English / 日本語） | 🟢 探索中 |

> 💬 如果你有希望优先实现的功能或发现 Bug，欢迎通过 Issue 或 Pull Request 参与讨论与共建！

---

## 📚 相关文档与参与贡献

### 延伸文档
- [同类记账 App 互联网调研报告](docs/01-competitive-research.md)
- [产品设计、页面跳转与分阶段开发计划](docs/02-product-and-dev-plan.md)
- [技术选型依据与跨平台数据契约](docs/03-architecture-and-schema.md)
- [Apple 多端（iOS / iPadOS / macOS）专项说明](iOS/README.md)

### 参与贡献
1. Fork 本仓库并从 `main` 创建特性分支（如 `feat/webdav-e2ee` 或 `fix/budget-cycle`）。
2. 若改动涉及跨平台数据字段或领域规则，请确保同步更新 Android `core-domain` 与 Apple `SaifuCore` 及对应单元测试，并保证 Schema 向下兼容。
3. 提交前请确保两端单元测试全部通过：
   - Android：`cd Android && ./gradlew :core-domain:test :app:testDebugUnitTest`
   - Apple：`cd iOS && swift test`
4. 提交清晰的 Pull Request 描述改动动机、效果截图与验证方式。
