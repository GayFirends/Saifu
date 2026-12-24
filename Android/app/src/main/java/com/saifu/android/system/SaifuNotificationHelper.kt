package com.saifu.android.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.saifu.android.MainActivity
import com.saifu.android.R
import com.saifu.domain.model.PendingAutoCapture
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter

object SaifuNotificationHelper {

    const val CHANNEL_DAILY_REMINDER = "saifu_daily_reminder"
    const val CHANNEL_CREDIT_CARD = "saifu_credit_card"
    const val CHANNEL_AUTO_POST = "saifu_auto_post"
    const val CHANNEL_AUTO_CAPTURE = "saifu_auto_capture"

    private const val NOTIF_ID_DAILY = 2001
    private const val NOTIF_ID_CREDIT_CARD = 2002
    private const val NOTIF_ID_AUTO_POST = 2003
    private const val NOTIF_ID_AUTO_CAPTURE = 2004

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(
                CHANNEL_DAILY_REMINDER,
                "每日记账提醒",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "每天定时提醒记录当日收支" },
            NotificationChannel(
                CHANNEL_CREDIT_CARD,
                "信用卡还款提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "信用卡临近还款日时提醒按时还款" },
            NotificationChannel(
                CHANNEL_AUTO_POST,
                "周期与分期自动入账",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "周期记账与消费分期到期自动入账通知" },
            NotificationChannel(
                CHANNEL_AUTO_CAPTURE,
                "支付通知半自动记账",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "本地识别微信/支付宝支付通知后提醒一键确认入账" }
        )
        channels.forEach { manager.createNotificationChannel(it) }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showDailyReminder(context: Context) {
        postNotification(
            context = context,
            channelId = CHANNEL_DAILY_REMINDER,
            notificationId = NOTIF_ID_DAILY,
            title = "Saifu 每日记账提醒",
            body = "花 3 秒记录今天的收支，让每一笔开销都清晰可控。"
        )
    }

    fun showCreditCardReminder(context: Context, title: String, body: String) {
        postNotification(
            context = context,
            channelId = CHANNEL_CREDIT_CARD,
            notificationId = NOTIF_ID_CREDIT_CARD,
            title = title,
            body = body
        )
    }

    fun showAutoPostSummary(context: Context, recurringCount: Int, installmentCount: Int) {
        val parts = buildList {
            if (recurringCount > 0) add("周期账单 $recurringCount 笔")
            if (installmentCount > 0) add("分期账单 $installmentCount 笔")
        }
        if (parts.isEmpty()) return
        postNotification(
            context = context,
            channelId = CHANNEL_AUTO_POST,
            notificationId = NOTIF_ID_AUTO_POST,
            title = "Saifu 自动入账完成",
            body = "已自动记录：${parts.joinToString("，")}，账户余额已同步更新。"
        )
    }

    fun showAutoCaptureReady(context: Context, capture: PendingAutoCapture) {
        val typeLabel = if (capture.type == TransactionType.INCOME) "收入" else "支出"
        val amountText = CurrencyConverter.formatCents(capture.amountCents, capture.currencyCode)
        val detail = buildString {
            append("${capture.sourceLabel} · $typeLabel $amountText")
            if (capture.note.isNotBlank()) append("（${capture.note}）")
            append("，点击前往确认入账。")
        }
        postNotification(
            context = context,
            channelId = CHANNEL_AUTO_CAPTURE,
            notificationId = NOTIF_ID_AUTO_CAPTURE + (capture.id.hashCode() and 0xFF),
            title = "检测到新账单，点击一键确认",
            body = detail,
            targetRoute = MainActivity.ROUTE_AUTO_BOOKKEEPING
        )
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        targetRoute: String? = null
    ) {
        if (!hasNotificationPermission(context)) return
        createChannels(context)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!targetRoute.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_OPEN_ROUTE, targetRoute)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}
