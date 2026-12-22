package com.saifu.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import com.saifu.android.system.AppLocaleHelper
import com.saifu.domain.model.AppLanguage

data class SaifuStrings(
    val tabLedger: String,
    val tabStats: String,
    val tabAssets: String,
    val tabSettings: String,
    val quickAdd: String,
    val settingsTitle: String,
    val appearanceSection: String,
    val themeModeTitle: String,
    val languageTitle: String,
    val languageSystem: String,
    val languageZhCn: String,
    val languageEn: String,
    val languageJa: String,
    val savingsGoalsTitle: String,
    val savingsGoalsSubtitle: String,
    val sharedLedgerTitle: String,
    val sharedLedgerSubtitle: String,
    val webDavTitle: String,
    val e2eeTitle: String,
    val e2eeSubtitle: String,
    val onlineFxTitle: String,
    val refreshFxNow: String,
    val autoRefreshFxTitle: String,
    val save: String,
    val cancel: String,
    val delete: String,
    val confirm: String,
    val add: String,
    val deposit: String,
    val withdraw: String,
    val settleNow: String,
    val syncRoomNow: String
)

private val ZhCnStrings = SaifuStrings(
    tabLedger = "明细",
    tabStats = "统计",
    tabAssets = "资产",
    tabSettings = "设置",
    quickAdd = "记一笔",
    settingsTitle = "设置",
    appearanceSection = "外观与语言",
    themeModeTitle = "外观主题",
    languageTitle = "界面语言",
    languageSystem = "跟随系统",
    languageZhCn = "简体中文",
    languageEn = "English",
    languageJa = "日本語",
    savingsGoalsTitle = "存钱目标与心愿单",
    savingsGoalsSubtitle = "定投进度、绑定账户与达成日期预测",
    sharedLedgerTitle = "家庭 / 伴侣共享账本",
    sharedLedgerSubtitle = "成员 AA 分摊、极简结算方案与房间加密同步",
    webDavTitle = "WebDAV 云同步",
    e2eeTitle = "端到端加密（E2EE）",
    e2eeSubtitle = "使用用户口令本地加密快照后再上传",
    onlineFxTitle = "在线实时汇率",
    refreshFxNow = "立即在线刷新",
    autoRefreshFxTitle = "每日自动刷新汇率",
    save = "保存",
    cancel = "取消",
    delete = "删除",
    confirm = "确认",
    add = "新增",
    deposit = "存入",
    withdraw = "取出",
    settleNow = "记一笔结算",
    syncRoomNow = "同步共享房间"
)

private val EnStrings = SaifuStrings(
    tabLedger = "Ledger",
    tabStats = "Stats",
    tabAssets = "Assets",
    tabSettings = "Settings",
    quickAdd = "Add",
    settingsTitle = "Settings",
    appearanceSection = "Appearance & Language",
    themeModeTitle = "Theme",
    languageTitle = "Language",
    languageSystem = "System",
    languageZhCn = "简体中文",
    languageEn = "English",
    languageJa = "日本語",
    savingsGoalsTitle = "Savings Goals",
    savingsGoalsSubtitle = "Goal progress, linked accounts & completion forecast",
    sharedLedgerTitle = "Shared Ledger & Split",
    sharedLedgerSubtitle = "Member AA splits, minimal settlement & room sync",
    webDavTitle = "WebDAV Cloud Sync",
    e2eeTitle = "End-to-End Encryption (E2EE)",
    e2eeSubtitle = "Encrypt snapshots locally with your passphrase",
    onlineFxTitle = "Live Exchange Rates",
    refreshFxNow = "Refresh Rates Now",
    autoRefreshFxTitle = "Auto-Refresh Daily",
    save = "Save",
    cancel = "Cancel",
    delete = "Delete",
    confirm = "Confirm",
    add = "Add",
    deposit = "Deposit",
    withdraw = "Withdraw",
    settleNow = "Record Settlement",
    syncRoomNow = "Sync Shared Room"
)

private val JaStrings = SaifuStrings(
    tabLedger = "明細",
    tabStats = "統計",
    tabAssets = "資産",
    tabSettings = "設定",
    quickAdd = "記録",
    settingsTitle = "設定",
    appearanceSection = "外観と言語",
    themeModeTitle = "テーマ",
    languageTitle = "表示言語",
    languageSystem = "システム準拠",
    languageZhCn = "简体中文",
    languageEn = "English",
    languageJa = "日本語",
    savingsGoalsTitle = "貯金目標・ウィッシュリスト",
    savingsGoalsSubtitle = "積立進捗・口座連携・達成日予測",
    sharedLedgerTitle = "共有家計簿・割り勘",
    sharedLedgerSubtitle = "メンバー割り勘・最小精算・暗号化同期",
    webDavTitle = "WebDAV クラウド同期",
    e2eeTitle = "エンドツーエンド暗号化 (E2EE)",
    e2eeSubtitle = "パスフレーズで端末内暗号化してから同期",
    onlineFxTitle = "オンライン為替レート",
    refreshFxNow = "今すぐ為替更新",
    autoRefreshFxTitle = "毎日自動更新",
    save = "保存",
    cancel = "キャンセル",
    delete = "削除",
    confirm = "確認",
    add = "追加",
    deposit = "入金",
    withdraw = "出金",
    settleNow = "精算を記録",
    syncRoomNow = "共有ルーム同期"
)

fun stringsForLanguage(language: AppLanguage): SaifuStrings {
    return when (AppLocaleHelper.resolveEffectiveLanguage(language)) {
        AppLanguage.EN -> EnStrings
        AppLanguage.JA -> JaStrings
        AppLanguage.ZH_CN, AppLanguage.SYSTEM -> ZhCnStrings
    }
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.SYSTEM }
val LocalSaifuStrings = compositionLocalOf { ZhCnStrings }

object SaifuI18n {
    val strings: SaifuStrings
        @Composable
        @ReadOnlyComposable
        get() = LocalSaifuStrings.current

    val language: AppLanguage
        @Composable
        @ReadOnlyComposable
        get() = LocalAppLanguage.current
}
