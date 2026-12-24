import Foundation
import SaifuCore

/// Cross-platform in-app localization strings mirroring Android `SaifuStrings.kt`.
struct SaifuStrings: Sendable {
    // App & Navigation
    let appName: String
    let tabLedger: String
    let tabStats: String
    let tabAssets: String
    let tabSettings: String
    let tabCalendar: String
    let tabBudget: String
    let tabSavings: String
    let tabRecurring: String
    let tabReimbursement: String
    let sidebarCurrentLedger: String
    let sidebarBookkeeping: String
    let sidebarTools: String
    let sharedBadge: String
    let quickAdd: String

    // Transaction Types & Common Actions
    let expense: String
    let income: String
    let transfer: String
    let refund: String
    let save: String
    let cancel: String
    let delete: String
    let confirm: String
    let add: String
    let edit: String
    let done: String
    let restore: String
    let search: String
    let calendar: String
    let clear: String
    let deposit: String
    let withdraw: String
    let settleNow: String
    let syncRoomNow: String

    // Appearance & Language
    let settingsTitle: String
    let appearanceSection: String
    let themeModeTitle: String
    let themeSystem: String
    let themeLight: String
    let themeDark: String
    let languageTitle: String
    let languageSystem: String
    let languageZhCn: String
    let languageEn: String
    let languageJa: String

    // Ledger Screen
    let monthlyExpense: String
    let netExpense: String
    let monthlyIncome: String
    let monthlyBalance: String
    let monthlyBudget: String
    let emptyLedgerTitle: String
    let emptyLedgerSubtitle: String
    let addNow: String
    let voiceQuickAdd: String
    let ocrQuickAdd: String

    // Accounts / Assets Screen
    let netWorth: String
    let totalAssets: String
    let totalLiabilities: String
    let addAccount: String
    let cashAccountsSection: String
    let creditCardsSection: String
    let installmentsSection: String
    let installmentsSubtitle: String

    // Statistics Screen
    let statsTitle: String
    let periodMonthly: String
    let periodQuarterly: String
    let periodYearly: String
    let periodCustom: String
    let parentCategoryLevel: String
    let subCategoryLevel: String
    let totalExpense: String
    let totalIncome: String
    let categoryRanking: String
    let emptyStatsTitle: String
    let emptyStatsSubtitle: String
    let cashFlowSankeyTitle: String
    let netWorthTrendTitle: String
    let annualHeatmapTitle: String

    // Settings Sections & Rows
    let sectionLedgersAndCurrencies: String
    let sectionImportAndSync: String
    let sectionFinancialTools: String
    let sectionSecurityAndReminders: String
    let sectionBackupAndExport: String
    let sectionDemoAndReset: String
    let sectionAbout: String
    let ledgersManagementTitle: String
    let savingsGoalsTitle: String
    let savingsGoalsSubtitle: String
    let sharedLedgerTitle: String
    let sharedLedgerSubtitle: String
    let webDavTitle: String
    let e2eeTitle: String
    let e2eeSubtitle: String
    let onlineFxTitle: String
    let currenciesTitle: String
    let refreshFxNow: String
    let autoRefreshFxTitle: String
    let billImportTitle: String
    let shortcutsTitle: String
    let budgetTitle: String
    let recurringTitle: String
    let categoriesAndTagsTitle: String
    let reimbursementsTitle: String
    let installmentsTitle: String
    let dailyReminderTitle: String
    let reminderTimeTitle: String
    let appLockTitle: String
    let exportJsonTitle: String
    let exportEncryptedJsonTitle: String
    let restoreJsonTitle: String
    let exportCsvTitle: String
    let loadDemoDataTitle: String
    let statusEnabled: String
    let statusDisabled: String
    let statusConfigured: String
    let statusNotConfigured: String
    let versionLabel: String
    let schemaLabel: String

    // App Lock Screen
    let appLockedTitle: String
    let appLockedPromptFormat: String
    let unlockConfirm: String
    let verifyingPin: String
    let pinLockoutFormat: String

    func themeModeLabel(_ mode: ThemeMode) -> String {
        switch mode {
        case .system: return themeSystem
        case .light: return themeLight
        case .dark: return themeDark
        }
    }

    func periodModeLabel(_ mode: ReportPeriodMode) -> String {
        switch mode {
        case .monthly: return periodMonthly
        case .quarterly: return periodQuarterly
        case .yearly: return periodYearly
        case .custom: return periodCustom
        }
    }

    func formatAppLockedPrompt(biometricLabel: String) -> String {
        appLockedPromptFormat.replacingOccurrences(of: "{biometric}", with: biometricLabel)
    }

    func formatPinLockout(seconds: Int) -> String {
        pinLockoutFormat.replacingOccurrences(of: "{seconds}", with: "\(seconds)")
    }

    static let zhCN = SaifuStrings(
        appName: "财簿",
        tabLedger: "明细",
        tabStats: "统计",
        tabAssets: "资产",
        tabSettings: "设置",
        tabCalendar: "日历",
        tabBudget: "预算",
        tabSavings: "存钱目标",
        tabRecurring: "周期",
        tabReimbursement: "报销",
        sidebarCurrentLedger: "当前账本",
        sidebarBookkeeping: "记账",
        sidebarTools: "工具与管理",
        sharedBadge: "共享",
        quickAdd: "记一笔",

        expense: "支出",
        income: "收入",
        transfer: "转账",
        refund: "退款",
        save: "保存",
        cancel: "取消",
        delete: "删除",
        confirm: "确认",
        add: "新增",
        edit: "编辑",
        done: "完成",
        restore: "恢复",
        search: "搜索",
        calendar: "日历",
        clear: "清空",
        deposit: "存入",
        withdraw: "取出",
        settleNow: "记一笔结算",
        syncRoomNow: "同步共享房间",

        settingsTitle: "设置",
        appearanceSection: "外观与语言",
        themeModeTitle: "主题模式",
        themeSystem: "跟随系统",
        themeLight: "浅色",
        themeDark: "深色",
        languageTitle: "界面语言",
        languageSystem: "跟随系统",
        languageZhCn: "简体中文",
        languageEn: "English",
        languageJa: "日本語",

        monthlyExpense: "本月支出",
        netExpense: "净支出",
        monthlyIncome: "收入",
        monthlyBalance: "结余",
        monthlyBudget: "本月预算",
        emptyLedgerTitle: "本月暂无账单",
        emptyLedgerSubtitle: "点击右上角「+」开始记录，或加载演示数据快速预览。",
        addNow: "记一笔",
        voiceQuickAdd: "语音 / 一句话快记",
        ocrQuickAdd: "扫小票 OCR",

        netWorth: "净资产",
        totalAssets: "总资产",
        totalLiabilities: "总负债",
        addAccount: "新增账户",
        cashAccountsSection: "资金账户",
        creditCardsSection: "信用卡与额度",
        installmentsSection: "分期与信用计划",
        installmentsSubtitle: "管理信用卡账单分期与免息分期",

        statsTitle: "统计",
        periodMonthly: "按月",
        periodQuarterly: "按季",
        periodYearly: "按年",
        periodCustom: "自定义",
        parentCategoryLevel: "一级汇总",
        subCategoryLevel: "二级明细",
        totalExpense: "总支出",
        totalIncome: "总收入",
        categoryRanking: "分类排行",
        emptyStatsTitle: "暂无统计数据",
        emptyStatsSubtitle: "该周期暂无可分析的账单记录。",
        cashFlowSankeyTitle: "现金流桑基图",
        netWorthTrendTitle: "净资产走势（跨账本账户汇总）",
        annualHeatmapTitle: "年度收支日历热力图",

        sectionLedgersAndCurrencies: "多账本与多币种",
        sectionImportAndSync: "账单导入与云同步",
        sectionFinancialTools: "记账工具与管理",
        sectionSecurityAndReminders: "提醒与安全",
        sectionBackupAndExport: "数据备份与导出",
        sectionDemoAndReset: "体验数据",
        sectionAbout: "关于财簿",
        ledgersManagementTitle: "多账本管理",
        savingsGoalsTitle: "存钱目标与心愿单",
        savingsGoalsSubtitle: "定投进度、绑定账户与达成日期预测",
        sharedLedgerTitle: "家庭 / 伴侣共享账本",
        sharedLedgerSubtitle: "成员 AA 分摊、极简结算方案与房间加密同步",
        webDavTitle: "WebDAV 云同步",
        e2eeTitle: "端到端加密（E2EE）",
        e2eeSubtitle: "使用用户口令本地加密快照后再上传",
        onlineFxTitle: "在线实时汇率",
        currenciesTitle: "多币种与汇率",
        refreshFxNow: "立即在线刷新",
        autoRefreshFxTitle: "每日自动刷新汇率",
        billImportTitle: "多源账单导入（CSV / PDF）",
        shortcutsTitle: "快捷指令与 Siri 快记",
        budgetTitle: "预算与发薪日",
        recurringTitle: "周期记账",
        categoriesAndTagsTitle: "分类与标签管理",
        reimbursementsTitle: "报销管理",
        installmentsTitle: "信用卡分期管理",
        dailyReminderTitle: "每日记账提醒",
        reminderTimeTitle: "提醒时间",
        appLockTitle: "应用锁与生物识别",
        exportJsonTitle: "导出 JSON 全量备份",
        exportEncryptedJsonTitle: "导出加密 JSON 备份（E2EE）",
        restoreJsonTitle: "从 JSON 文件恢复备份（支持明文 / E2EE）",
        exportCsvTitle: "导出 CSV 账单（UTF-8 BOM）",
        loadDemoDataTitle: "加载演示账单数据",
        statusEnabled: "已开启",
        statusDisabled: "未开启",
        statusConfigured: "已配置",
        statusNotConfigured: "未配置",
        versionLabel: "版本",
        schemaLabel: "数据契约",

        appLockedTitle: "财簿已锁定",
        appLockedPromptFormat: "请输入 4–6 位 PIN 码或使用{biometric}解锁",
        unlockConfirm: "确认解锁",
        verifyingPin: "正在验证 PIN 码…",
        pinLockoutFormat: "尝试次数过多，请 {seconds} 秒后再试"
    )

    static let en = SaifuStrings(
        appName: "Saifu",
        tabLedger: "Ledger",
        tabStats: "Stats",
        tabAssets: "Assets",
        tabSettings: "Settings",
        tabCalendar: "Calendar",
        tabBudget: "Budget",
        tabSavings: "Goals",
        tabRecurring: "Recurring",
        tabReimbursement: "Reimburse",
        sidebarCurrentLedger: "Current Ledger",
        sidebarBookkeeping: "Bookkeeping",
        sidebarTools: "Tools & Management",
        sharedBadge: "Shared",
        quickAdd: "Add",

        expense: "Expense",
        income: "Income",
        transfer: "Transfer",
        refund: "Refund",
        save: "Save",
        cancel: "Cancel",
        delete: "Delete",
        confirm: "Confirm",
        add: "Add",
        edit: "Edit",
        done: "Done",
        restore: "Restore",
        search: "Search",
        calendar: "Calendar",
        clear: "Clear",
        deposit: "Deposit",
        withdraw: "Withdraw",
        settleNow: "Record Settlement",
        syncRoomNow: "Sync Shared Room",

        settingsTitle: "Settings",
        appearanceSection: "Appearance & Language",
        themeModeTitle: "Theme",
        themeSystem: "System",
        themeLight: "Light",
        themeDark: "Dark",
        languageTitle: "Language",
        languageSystem: "System",
        languageZhCn: "简体中文",
        languageEn: "English",
        languageJa: "日本語",

        monthlyExpense: "Monthly Expense",
        netExpense: "Net Expense",
        monthlyIncome: "Income",
        monthlyBalance: "Balance",
        monthlyBudget: "Monthly Budget",
        emptyLedgerTitle: "No transactions this month",
        emptyLedgerSubtitle: "Tap + to record an entry, or load demo data to explore.",
        addNow: "Add",
        voiceQuickAdd: "Voice / NLP Entry",
        ocrQuickAdd: "Scan Receipt OCR",

        netWorth: "Net Worth",
        totalAssets: "Total Assets",
        totalLiabilities: "Total Liabilities",
        addAccount: "Add Account",
        cashAccountsSection: "Cash & Accounts",
        creditCardsSection: "Credit Cards",
        installmentsSection: "Installments & Credit",
        installmentsSubtitle: "Manage credit card installment plans",

        statsTitle: "Statistics",
        periodMonthly: "Monthly",
        periodQuarterly: "Quarterly",
        periodYearly: "Yearly",
        periodCustom: "Custom",
        parentCategoryLevel: "Top Level",
        subCategoryLevel: "Subcategories",
        totalExpense: "Total Expense",
        totalIncome: "Total Income",
        categoryRanking: "Category Ranking",
        emptyStatsTitle: "No data yet",
        emptyStatsSubtitle: "No transactions found in this period.",
        cashFlowSankeyTitle: "Cash Flow Sankey",
        netWorthTrendTitle: "Net Worth Trend",
        annualHeatmapTitle: "Annual Cashflow Heatmap",

        sectionLedgersAndCurrencies: "Ledgers & Currencies",
        sectionImportAndSync: "Import & Cloud Sync",
        sectionFinancialTools: "Tools & Management",
        sectionSecurityAndReminders: "Reminders & Security",
        sectionBackupAndExport: "Backup & Export",
        sectionDemoAndReset: "Demo Data",
        sectionAbout: "About Saifu",
        ledgersManagementTitle: "Ledgers",
        savingsGoalsTitle: "Savings Goals",
        savingsGoalsSubtitle: "Goal progress, linked accounts & completion forecast",
        sharedLedgerTitle: "Shared Ledger & Split",
        sharedLedgerSubtitle: "Member AA splits, minimal settlement & room sync",
        webDavTitle: "WebDAV Cloud Sync",
        e2eeTitle: "End-to-End Encryption (E2EE)",
        e2eeSubtitle: "Encrypt snapshots locally with your passphrase",
        onlineFxTitle: "Live Exchange Rates",
        currenciesTitle: "Currencies & Rates",
        refreshFxNow: "Refresh Rates Now",
        autoRefreshFxTitle: "Auto-Refresh Daily",
        billImportTitle: "Bill Import (CSV / PDF)",
        shortcutsTitle: "Shortcuts & Siri",
        budgetTitle: "Budget & Payday",
        recurringTitle: "Recurring Rules",
        categoriesAndTagsTitle: "Categories & Tags",
        reimbursementsTitle: "Reimbursements",
        installmentsTitle: "Installments",
        dailyReminderTitle: "Daily Reminder",
        reminderTimeTitle: "Reminder Time",
        appLockTitle: "App Lock & Biometrics",
        exportJsonTitle: "Export JSON Backup",
        exportEncryptedJsonTitle: "Export Encrypted JSON (E2EE)",
        restoreJsonTitle: "Restore from JSON (Plain / E2EE)",
        exportCsvTitle: "Export CSV (UTF-8 BOM)",
        loadDemoDataTitle: "Load Demo Data",
        statusEnabled: "Enabled",
        statusDisabled: "Off",
        statusConfigured: "Configured",
        statusNotConfigured: "Not Set",
        versionLabel: "Version",
        schemaLabel: "Data Schema",

        appLockedTitle: "Saifu is Locked",
        appLockedPromptFormat: "Enter 4–6 digit PIN or use {biometric}",
        unlockConfirm: "Unlock",
        verifyingPin: "Verifying PIN…",
        pinLockoutFormat: "Too many attempts. Try again in {seconds}s"
    )

    static let ja = SaifuStrings(
        appName: "Saifu",
        tabLedger: "明細",
        tabStats: "統計",
        tabAssets: "資産",
        tabSettings: "設定",
        tabCalendar: "カレンダー",
        tabBudget: "予算",
        tabSavings: "貯金目標",
        tabRecurring: "定期",
        tabReimbursement: "立替精算",
        sidebarCurrentLedger: "現在の家計簿",
        sidebarBookkeeping: "記帳",
        sidebarTools: "ツールと管理",
        sharedBadge: "共有",
        quickAdd: "記録",

        expense: "支出",
        income: "収入",
        transfer: "振替",
        refund: "返金",
        save: "保存",
        cancel: "キャンセル",
        delete: "削除",
        confirm: "確認",
        add: "追加",
        edit: "編集",
        done: "完了",
        restore: "復元",
        search: "検索",
        calendar: "カレンダー",
        clear: "クリア",
        deposit: "入金",
        withdraw: "出金",
        settleNow: "精算を記録",
        syncRoomNow: "共有ルーム同期",

        settingsTitle: "設定",
        appearanceSection: "外観と言語",
        themeModeTitle: "テーマ",
        themeSystem: "システム",
        themeLight: "ライト",
        themeDark: "ダーク",
        languageTitle: "表示言語",
        languageSystem: "システム準拠",
        languageZhCn: "简体中文",
        languageEn: "English",
        languageJa: "日本語",

        monthlyExpense: "今月の支出",
        netExpense: "純支出",
        monthlyIncome: "収入",
        monthlyBalance: "収支差額",
        monthlyBudget: "今月の予算",
        emptyLedgerTitle: "今月の明細はありません",
        emptyLedgerSubtitle: "右上の「+」から記録を始めるか、デモデータを読み込めます。",
        addNow: "記録",
        voiceQuickAdd: "音声・テキスト入力",
        ocrQuickAdd: "レシート OCR",

        netWorth: "純資産",
        totalAssets: "総資産",
        totalLiabilities: "総負債",
        addAccount: "口座を追加",
        cashAccountsSection: "現金・口座",
        creditCardsSection: "クレジットカード",
        installmentsSection: "分割払いプラン",
        installmentsSubtitle: "クレジットカードの分割払いを管理",

        statsTitle: "統計",
        periodMonthly: "月次",
        periodQuarterly: "四半期",
        periodYearly: "年次",
        periodCustom: "カスタム",
        parentCategoryLevel: "大カテゴリ",
        subCategoryLevel: "サブカテゴリ",
        totalExpense: "総支出",
        totalIncome: "総収入",
        categoryRanking: "カテゴリランキング",
        emptyStatsTitle: "データがありません",
        emptyStatsSubtitle: "この期間に分析できる明細がありません。",
        cashFlowSankeyTitle: "キャッシュフロー図",
        netWorthTrendTitle: "純資産推移（全口座合計）",
        annualHeatmapTitle: "年間収支ヒートマップ",

        sectionLedgersAndCurrencies: "家計簿と通貨",
        sectionImportAndSync: "明細取込・クラウド同期",
        sectionFinancialTools: "家計管理ツール",
        sectionSecurityAndReminders: "リマインダーとセキュリティ",
        sectionBackupAndExport: "バックアップと書き出し",
        sectionDemoAndReset: "デモデータ",
        sectionAbout: "Saifu について",
        ledgersManagementTitle: "家計簿管理",
        savingsGoalsTitle: "貯金目標・ウィッシュリスト",
        savingsGoalsSubtitle: "積立進捗・口座連携・達成日予測",
        sharedLedgerTitle: "共有家計簿・割り勘",
        sharedLedgerSubtitle: "メンバー割り勘・最小精算・暗号化同期",
        webDavTitle: "WebDAV クラウド同期",
        e2eeTitle: "エンドツーエンド暗号化 (E2EE)",
        e2eeSubtitle: "パスフレーズで端末内暗号化してから同期",
        onlineFxTitle: "オンライン為替レート",
        currenciesTitle: "通貨・為替レート",
        refreshFxNow: "今すぐ為替更新",
        autoRefreshFxTitle: "毎日自動更新",
        billImportTitle: "明細インポート (CSV / PDF)",
        shortcutsTitle: "ショートカットと Siri",
        budgetTitle: "予算と給料日",
        recurringTitle: "定期記録",
        categoriesAndTagsTitle: "カテゴリとタグ",
        reimbursementsTitle: "立替精算",
        installmentsTitle: "分割払い管理",
        dailyReminderTitle: "毎日のリマインダー",
        reminderTimeTitle: "通知時刻",
        appLockTitle: "アプリロックと生体認証",
        exportJsonTitle: "JSON バックアップを書き出す",
        exportEncryptedJsonTitle: "暗号化 JSON を書き出す (E2EE)",
        restoreJsonTitle: "JSON から復元（平文 / E2EE）",
        exportCsvTitle: "CSV を書き出す (UTF-8 BOM)",
        loadDemoDataTitle: "デモデータを読み込む",
        statusEnabled: "オン",
        statusDisabled: "オフ",
        statusConfigured: "設定済み",
        statusNotConfigured: "未設定",
        versionLabel: "バージョン",
        schemaLabel: "データ形式",

        appLockedTitle: "Saifu はロックされています",
        appLockedPromptFormat: "4〜6 桁の PIN または{biometric}で解除",
        unlockConfirm: "ロック解除",
        verifyingPin: "PIN を確認中…",
        pinLockoutFormat: "試行回数が多すぎます。{seconds} 秒後に再試行してください"
    )

    static func resolveEffectiveLanguage(_ language: AppLanguage) -> AppLanguage {
        guard language == .system else { return language }
        let preferred = Locale.preferredLanguages.first?.lowercased() ?? "zh"
        if preferred.hasPrefix("en") { return .en }
        if preferred.hasPrefix("ja") { return .ja }
        return .zhCN
    }

    static func strings(for language: AppLanguage) -> SaifuStrings {
        switch resolveEffectiveLanguage(language) {
        case .en: return .en
        case .ja: return .ja
        case .zhCN, .system: return .zhCN
        }
    }

    static func locale(for language: AppLanguage) -> Locale {
        switch language {
        case .system: return .autoupdatingCurrent
        case .zhCN: return Locale(identifier: "zh-Hans")
        case .en: return Locale(identifier: "en")
        case .ja: return Locale(identifier: "ja")
        }
    }
}
