import Foundation
import SaifuCore

/// Cross-platform in-app localization strings mirroring Android `SaifuStrings.kt`.
struct SaifuStrings: Sendable {
    let tabLedger: String
    let tabStats: String
    let tabAssets: String
    let tabSettings: String
    let tabCalendar: String
    let tabBudget: String
    let tabSavings: String
    let tabRecurring: String
    let tabReimbursement: String
    let quickAdd: String
    let settingsTitle: String
    let appearanceSection: String
    let themeModeTitle: String
    let languageTitle: String
    let languageSystem: String
    let languageZhCn: String
    let languageEn: String
    let languageJa: String
    let savingsGoalsTitle: String
    let savingsGoalsSubtitle: String
    let sharedLedgerTitle: String
    let sharedLedgerSubtitle: String
    let webDavTitle: String
    let e2eeTitle: String
    let e2eeSubtitle: String
    let onlineFxTitle: String
    let refreshFxNow: String
    let autoRefreshFxTitle: String
    let save: String
    let cancel: String
    let delete: String
    let confirm: String
    let add: String
    let deposit: String
    let withdraw: String
    let settleNow: String
    let syncRoomNow: String

    static let zhCN = SaifuStrings(
        tabLedger: "明细",
        tabStats: "统计",
        tabAssets: "资产",
        tabSettings: "设置",
        tabCalendar: "日历",
        tabBudget: "预算",
        tabSavings: "存钱目标",
        tabRecurring: "周期",
        tabReimbursement: "报销",
        quickAdd: "记一笔",
        settingsTitle: "设置",
        appearanceSection: "外观与语言",
        themeModeTitle: "主题模式",
        languageTitle: "界面语言",
        languageSystem: "跟随系统",
        languageZhCn: "简体中文",
        languageEn: "English",
        languageJa: "日本語",
        savingsGoalsTitle: "存钱目标与心愿单",
        savingsGoalsSubtitle: "定投进度、绑定账户与达成日期预测",
        sharedLedgerTitle: "家庭 / 伴侣共享账本",
        sharedLedgerSubtitle: "成员 AA 分摊、极简结算方案与房间加密同步",
        webDavTitle: "WebDAV 云同步",
        e2eeTitle: "端到端加密（E2EE）",
        e2eeSubtitle: "使用用户口令本地加密快照后再上传",
        onlineFxTitle: "在线实时汇率",
        refreshFxNow: "立即在线刷新",
        autoRefreshFxTitle: "每日自动刷新汇率",
        save: "保存",
        cancel: "取消",
        delete: "删除",
        confirm: "确认",
        add: "新增",
        deposit: "存入",
        withdraw: "取出",
        settleNow: "记一笔结算",
        syncRoomNow: "同步共享房间"
    )

    static let en = SaifuStrings(
        tabLedger: "Ledger",
        tabStats: "Stats",
        tabAssets: "Assets",
        tabSettings: "Settings",
        tabCalendar: "Calendar",
        tabBudget: "Budget",
        tabSavings: "Goals",
        tabRecurring: "Recurring",
        tabReimbursement: "Reimburse",
        quickAdd: "Add",
        settingsTitle: "Settings",
        appearanceSection: "Appearance & Language",
        themeModeTitle: "Theme",
        languageTitle: "Language",
        languageSystem: "System",
        languageZhCn: "简体中文",
        languageEn: "English",
        languageJa: "日本語",
        savingsGoalsTitle: "Savings Goals",
        savingsGoalsSubtitle: "Goal progress, linked accounts & completion forecast",
        sharedLedgerTitle: "Shared Ledger & Split",
        sharedLedgerSubtitle: "Member AA splits, minimal settlement & room sync",
        webDavTitle: "WebDAV Cloud Sync",
        e2eeTitle: "End-to-End Encryption (E2EE)",
        e2eeSubtitle: "Encrypt snapshots locally with your passphrase",
        onlineFxTitle: "Live Exchange Rates",
        refreshFxNow: "Refresh Rates Now",
        autoRefreshFxTitle: "Auto-Refresh Daily",
        save: "Save",
        cancel: "Cancel",
        delete: "Delete",
        confirm: "Confirm",
        add: "Add",
        deposit: "Deposit",
        withdraw: "Withdraw",
        settleNow: "Record Settlement",
        syncRoomNow: "Sync Shared Room"
    )

    static let ja = SaifuStrings(
        tabLedger: "明細",
        tabStats: "統計",
        tabAssets: "資産",
        tabSettings: "設定",
        tabCalendar: "カレンダー",
        tabBudget: "予算",
        tabSavings: "貯金目標",
        tabRecurring: "定期",
        tabReimbursement: "立替精算",
        quickAdd: "記録",
        settingsTitle: "設定",
        appearanceSection: "外観と言語",
        themeModeTitle: "テーマ",
        languageTitle: "表示言語",
        languageSystem: "システム準拠",
        languageZhCn: "简体中文",
        languageEn: "English",
        languageJa: "日本語",
        savingsGoalsTitle: "貯金目標・ウィッシュリスト",
        savingsGoalsSubtitle: "積立進捗・口座連携・達成日予測",
        sharedLedgerTitle: "共有家計簿・割り勘",
        sharedLedgerSubtitle: "メンバー割り勘・最小精算・暗号化同期",
        webDavTitle: "WebDAV クラウド同期",
        e2eeTitle: "エンドツーエンド暗号化 (E2EE)",
        e2eeSubtitle: "パスフレーズで端末内暗号化してから同期",
        onlineFxTitle: "オンライン為替レート",
        refreshFxNow: "今すぐ為替更新",
        autoRefreshFxTitle: "毎日自動更新",
        save: "保存",
        cancel: "キャンセル",
        delete: "削除",
        confirm: "確認",
        add: "追加",
        deposit: "入金",
        withdraw: "出金",
        settleNow: "精算を記録",
        syncRoomNow: "共有ルーム同期"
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
