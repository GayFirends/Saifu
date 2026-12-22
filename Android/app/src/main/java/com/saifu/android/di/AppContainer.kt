package com.saifu.android.di

import android.content.Context
import com.saifu.android.data.local.SaifuDatabase
import com.saifu.android.data.preferences.ThemePreferences
import com.saifu.android.data.repository.RoomSaifuRepository
import com.saifu.android.system.AppLockController
import com.saifu.android.system.AttachmentStorage
import com.saifu.android.system.AutoBookkeepingStore
import com.saifu.android.system.CsvTemplateStore
import com.saifu.android.system.ReceiptOcrService
import com.saifu.domain.repository.SaifuRepository

class AppContainer(val appContext: Context) {
    private val database: SaifuDatabase = SaifuDatabase.create(appContext)
    val repository: SaifuRepository = RoomSaifuRepository(database)
    val themePreferences: ThemePreferences = ThemePreferences(appContext)
    val attachmentStorage: AttachmentStorage = AttachmentStorage(appContext)
    val appLockController: AppLockController = AppLockController()
    val autoBookkeepingStore: AutoBookkeepingStore = AutoBookkeepingStore(appContext)
    val receiptOcrService: ReceiptOcrService = ReceiptOcrService(appContext)
    val csvTemplateStore: CsvTemplateStore = CsvTemplateStore(appContext)
}
