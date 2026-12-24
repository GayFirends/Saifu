package com.saifu.android.system

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.saifu.android.SaifuApplication
import com.saifu.domain.model.PendingAutoCapture
import com.saifu.domain.usecase.QuickBookkeepingParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Privacy-first local NotificationListenerService.
 * Only inspects WeChat Pay & Alipay notifications when the user explicitly opts in,
 * parses payment candidates locally, and places them into the confirmation queue.
 */
class SaifuPaymentNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val packageName = statusBarNotification.packageName ?: return
        if (packageName != QuickBookkeepingParser.WECHAT_PACKAGE &&
            packageName != QuickBookkeepingParser.ALIPAY_PACKAGE
        ) {
            return
        }

        val app = application as? SaifuApplication ?: return
        val container = app.container
        if (!container.autoBookkeepingStore.enabled.value) return

        val extras = statusBarNotification.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().trim()
        val body = if (bigText.length >= shortText.length && bigText.isNotBlank()) bigText else shortText
        if (title.isBlank() && body.isBlank()) return

        val nowMs = statusBarNotification.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        serviceScope.launch {
            runCatching {
                val categories = container.repository.observeCategories().first()
                val accounts = container.repository.observeAccounts().first()
                val parsed = QuickBookkeepingParser.parsePaymentNotification(
                    packageName = packageName,
                    title = title,
                    text = body,
                    categories = categories,
                    accounts = accounts,
                    nowEpochMs = nowMs
                ) ?: return@launch

                val capture = PendingAutoCapture(
                    id = UUID.randomUUID().toString(),
                    source = parsed.source,
                    sourceLabel = parsed.sourceLabel,
                    rawTitle = title,
                    rawText = body,
                    type = parsed.type,
                    amountCents = parsed.amountCents,
                    suggestedCategoryId = parsed.suggestedCategoryId,
                    suggestedCategoryName = parsed.suggestedCategoryName,
                    suggestedAccountId = parsed.suggestedAccountId,
                    suggestedAccountName = parsed.suggestedAccountName,
                    note = parsed.note,
                    capturedAtEpochMs = nowMs,
                    dedupKey = parsed.dedupKey,
                    currencyCode = parsed.currencyCode
                )

                val enqueued = container.autoBookkeepingStore.enqueue(capture)
                if (enqueued) {
                    SaifuNotificationHelper.showAutoCaptureReady(applicationContext, capture)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
