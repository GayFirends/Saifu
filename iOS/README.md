# Saifu（财簿）iOS 客户端（Swift + SwiftUI）

基于 Android 版本跨平台数据契约（Schema v1/v2/v3）构建的纯原生 iOS 客户端，当前已完成 **Phase 1 MVP** 及 **纯 Swift 领域层 `SaifuCore`**。

## 目录结构

```text
iOS/
├── Package.swift                 # SaifuCore Swift Package（支持命令行 swift test）
├── project.yml                   # XcodeGen 工程配置（用于生成 Saifu.xcodeproj）
├── Sources/SaifuCore/            # 纯 Swift 领域层（与 Android core-domain 1:1 对齐）
│   ├── Models/                   # 跨平台数据模型与 BackupSnapshot (Schema v1-v3)
│   ├── Utils/                    # MoneyFormatter, ExpressionEvaluator, CurrencyConverter
│   ├── UseCases/                 # BalanceDeltaCalculator, BudgetCycleCalculator, LedgerAnalytics
│   ├── Codec/                    # CsvBackupCodec (UTF-8 BOM) & JsonBackupCodec (v1/v2/v3)
│   ├── Seed/                     # 默认账户/分类与演示数据
│   └── Store/                    # SaifuDataStore 离线原子持久化仓储
├── Tests/SaifuCoreTests/         # Swift Testing 单元测试
└── SaifuApp/                     # iOS 17+ SwiftUI 界面（Phase 1 MVP）
    ├── SaifuApp.swift
    ├── ViewModel/SaifuAppState.swift
    ├── Components/               # 主题、SF Symbols 图标映射、计算器键盘、环形图/柱状图
    └── Views/                    # 明细、记一笔、日历、搜索、统计、资产、预算、我的
```

## 运行领域层单元测试（无需 Xcode）

在 `iOS/` 目录下执行：

```bash
cd iOS
swift test
```

## 在 Xcode 中构建并运行 iOS App

1. 安装 **Xcode 16+**（确保 `xcode-select` 指向 `/Applications/Xcode.app/Contents/Developer`）。
2. 使用 [XcodeGen](https://github.com/yonaskolb/XcodeGen) 生成 `.xcodeproj` 并打开：

```bash
cd iOS
brew install xcodegen   # 如尚未安装
xcodegen generate
open Saifu.xcodeproj
```

3. 选择任意 iPhone 模拟器（iOS 17+），按 `Cmd + R` 即可运行。

## 后续演进路线
- **Phase 2**：周期记账、二级分类/多标签/票据图片、退款与报销管理、信用卡分期与本地通知、Face ID / PIN 应用锁。
- **Phase 3**：多账本隔离、多币种实时切换、微信/支付宝 CSV 账单导入、WebDAV 云同步、WidgetKit 桌面与锁屏小组件。
