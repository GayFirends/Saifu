package com.saifu.android.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.saifu.android.MainActivity
import com.saifu.android.R

class SaifuQuickAddWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_saifu_quick_add)
            views.setOnClickPendingIntent(
                R.id.btn_quick_expense,
                createQuickAddIntent(context, "EXPENSE", 101)
            )
            views.setOnClickPendingIntent(
                R.id.btn_quick_income,
                createQuickAddIntent(context, "INCOME", 102)
            )
            views.setOnClickPendingIntent(
                R.id.btn_quick_transfer,
                createQuickAddIntent(context, "TRANSFER", 103)
            )
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    private fun createQuickAddIntent(context: Context, type: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(MainActivity.EXTRA_QUICK_TYPE, type)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
