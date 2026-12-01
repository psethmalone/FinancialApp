package com.example.financehome.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.example.financehome.MainActivity
import com.example.financehome.MainTab
import com.example.financehome.R
import com.example.financehome.domain.SafeToSpendAlertLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object WidgetUpdateHelper {

    const val ACTION_WIDGET_REFRESH = "com.example.financehome.ACTION_WIDGET_REFRESH"

    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshAllWidgets(context: Context, forceStockRefresh: Boolean = false) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return

        val overviewIds = manager.getAppWidgetIds(ComponentName(appContext, FinanceOverviewWidgetProvider::class.java))
        val bufferIds = manager.getAppWidgetIds(ComponentName(appContext, MoneyBufferWidgetProvider::class.java))
        val safeIds = manager.getAppWidgetIds(ComponentName(appContext, SafeToSpendWidgetProvider::class.java))
        val billsIds = manager.getAppWidgetIds(ComponentName(appContext, BillsThisCheckWidgetProvider::class.java))
        val stocksIds = manager.getAppWidgetIds(ComponentName(appContext, StocksProjectionsWidgetProvider::class.java))

        if (overviewIds.isEmpty() && bufferIds.isEmpty() && safeIds.isEmpty() && billsIds.isEmpty() && stocksIds.isEmpty()) {
            return
        }

        widgetScope.launch {
            try {
                val snapshot = WidgetDataLoader.loadSnapshot(appContext, forceStockRefresh)
                if (overviewIds.isNotEmpty()) {
                    WidgetRenderer.updateOverviewWidgets(appContext, manager, overviewIds, snapshot)
                }
                if (bufferIds.isNotEmpty()) {
                    WidgetRenderer.updateMoneyBufferWidgets(appContext, manager, bufferIds, snapshot)
                }
                if (safeIds.isNotEmpty()) {
                    WidgetRenderer.updateSafeToSpendWidgets(appContext, manager, safeIds, snapshot)
                }
                if (billsIds.isNotEmpty()) {
                    WidgetRenderer.updateBillsThisCheckWidgets(appContext, manager, billsIds, snapshot)
                }
                if (stocksIds.isNotEmpty()) {
                    WidgetRenderer.updateStocksProjectionsWidgets(appContext, manager, stocksIds, snapshot)
                }
            } catch (_: Exception) {
                // Keep widget updates resilient against transient DB/state errors
            }
        }
    }
}

object WidgetRenderer {

    private const val COLOR_GREEN = 0xFF34D399.toInt()
    private const val COLOR_AMBER = 0xFFFBBF24.toInt()
    private const val COLOR_RED = 0xFFF87171.toInt()
    private const val COLOR_LIGHT = 0xFFF8FAFC.toInt()
    private const val COLOR_MUTED = 0xFF94A3B8.toInt()

    private fun currencyFmt(): NumberFormat = NumberFormat.getCurrencyInstance(Locale.US)
    private fun wholeCurrencyFmt(): NumberFormat = NumberFormat.getCurrencyInstance(Locale.US).apply {
        maximumFractionDigits = 0
    }

    private fun openTabPendingIntent(context: Context, tab: MainTab, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_INITIAL_TAB, tab.name)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun refreshPendingIntent(
        context: Context,
        providerClass: Class<out AppWidgetProvider>,
        appWidgetIds: IntArray,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, providerClass).apply {
            action = WidgetUpdateHelper.ACTION_WIDGET_REFRESH
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun updateOverviewWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        val fmt = currencyFmt()
        val timeStr = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
        val safeColor = when (snapshot.safeToSpend.alertLevel) {
            SafeToSpendAlertLevel.HEALTHY -> COLOR_GREEN
            SafeToSpendAlertLevel.LOW_WARNING -> COLOR_AMBER
            SafeToSpendAlertLevel.DEFICIT_STOP -> COLOR_RED
        }
        val firstQuote = snapshot.stockQuotes.firstOrNull()
        val stockText = if (firstQuote != null) "${firstQuote.first} ${fmt.format(firstQuote.second)}" else "No tickers"

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_finance_overview)
            views.setTextViewText(R.id.widget_overview_updated, timeStr)
            views.setTextViewText(R.id.widget_overview_buffer, fmt.format(snapshot.cashBuffer.liveBalance))
            views.setTextColor(
                R.id.widget_overview_buffer,
                if (snapshot.cashBuffer.liveBalance >= 0.0) COLOR_LIGHT else COLOR_RED
            )
            views.setTextViewText(
                R.id.widget_overview_buffer_delta,
                "EOM: ${fmt.format(snapshot.projectedEndOfMonthBuffer)}"
            )
            views.setTextColor(
                R.id.widget_overview_buffer_delta,
                if (snapshot.projectedEndOfMonthBuffer >= 0.0) COLOR_GREEN else COLOR_RED
            )

            views.setTextViewText(R.id.widget_overview_safe, fmt.format(snapshot.safeToSpend.remainingSafeToSpend))
            views.setTextColor(R.id.widget_overview_safe, safeColor)
            views.setTextViewText(
                R.id.widget_overview_pace,
                "${fmt.format(snapshot.safeToSpend.dailyPaceRemaining)}/day • ${snapshot.safeToSpend.daysUntilPay}d"
            )

            val unpaidCount = snapshot.billsItems.count { !it.isPaid }
            views.setTextViewText(
                R.id.widget_overview_bills,
                if (snapshot.billsUnpaidTotal > 0.0) "${fmt.format(snapshot.billsUnpaidTotal)} ($unpaidCount due)" else "All paid!"
            )
            views.setTextColor(
                R.id.widget_overview_bills,
                if (snapshot.billsUnpaidTotal > 0.0) COLOR_RED else COLOR_GREEN
            )
            views.setTextViewText(R.id.widget_overview_stocks, stockText)

            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.DASHBOARD, 1001))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, FinanceOverviewWidgetProvider::class.java, intArrayOf(widgetId), 2001 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }

    fun updateMoneyBufferWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        val fmt = currencyFmt()
        val delta = snapshot.cashBuffer.netDeltaSinceAnchor
        val deltaText = when {
            delta > 0.0 -> "+${fmt.format(delta)} net activity"
            delta < 0.0 -> "${fmt.format(delta)} net activity"
            else -> "Synced to bank balance"
        }
        val deltaColor = when {
            delta > 0.0 -> COLOR_GREEN
            delta < 0.0 -> COLOR_RED
            else -> COLOR_MUTED
        }

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_money_buffer)
            views.setTextViewText(R.id.widget_buffer_amount, fmt.format(snapshot.cashBuffer.liveBalance))
            views.setTextColor(
                R.id.widget_buffer_amount,
                if (snapshot.cashBuffer.liveBalance >= 0.0) COLOR_LIGHT else COLOR_RED
            )
            views.setTextViewText(R.id.widget_buffer_delta, deltaText)
            views.setTextColor(R.id.widget_buffer_delta, deltaColor)
            views.setTextViewText(
                R.id.widget_buffer_eom,
                "Month-End Proj: ${fmt.format(snapshot.projectedEndOfMonthBuffer)}"
            )

            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.DASHBOARD, 1002))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, MoneyBufferWidgetProvider::class.java, intArrayOf(widgetId), 2100 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }

    fun updateSafeToSpendWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        val fmt = currencyFmt()
        val status = snapshot.safeToSpend
        val color: Int
        val badgeText: String
        val badgeBg: Int
        when (status.alertLevel) {
            SafeToSpendAlertLevel.HEALTHY -> {
                color = COLOR_GREEN
                badgeText = "HEALTHY"
                badgeBg = R.drawable.widget_bg_pill_green
            }
            SafeToSpendAlertLevel.LOW_WARNING -> {
                color = COLOR_AMBER
                badgeText = "LOW"
                badgeBg = R.drawable.widget_bg_pill_amber
            }
            SafeToSpendAlertLevel.DEFICIT_STOP -> {
                color = COLOR_RED
                badgeText = "DEFICIT"
                badgeBg = R.drawable.widget_bg_pill_red
            }
        }
        val progress = (status.spentPercentage * 100f).toInt().coerceIn(0, 100)

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_safe_to_spend)
            views.setTextViewText(R.id.widget_safe_badge, badgeText)
            views.setTextColor(R.id.widget_safe_badge, color)
            views.setInt(R.id.widget_safe_badge, "setBackgroundResource", badgeBg)

            views.setTextViewText(R.id.widget_safe_amount, fmt.format(status.remainingSafeToSpend))
            views.setTextColor(R.id.widget_safe_amount, color)
            views.setProgressBar(R.id.widget_safe_progress, 100, progress, false)
            views.setTextViewText(R.id.widget_safe_pace, "${fmt.format(status.dailyPaceRemaining)}/day")
            views.setTextViewText(R.id.widget_safe_days, "${status.daysUntilPay}d to payday")

            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.CASH_FLOW, 1003))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, SafeToSpendWidgetProvider::class.java, intArrayOf(widgetId), 2200 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }

    fun updateBillsThisCheckWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        val fmt = currencyFmt()
        val dtf = DateTimeFormatter.ofPattern("M/d", Locale.US)
        val rows = listOf(R.id.widget_bills_row1, R.id.widget_bills_row2, R.id.widget_bills_row3, R.id.widget_bills_row4)

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_bills_this_check)
            views.setTextViewText(R.id.widget_bills_window, snapshot.billsWindowLabel)
            views.setTextViewText(
                R.id.widget_bills_total_due,
                if (snapshot.billsUnpaidTotal > 0.0) "${fmt.format(snapshot.billsUnpaidTotal)} due" else "All Paid"
            )
            views.setTextColor(
                R.id.widget_bills_total_due,
                if (snapshot.billsUnpaidTotal > 0.0) COLOR_RED else COLOR_GREEN
            )

            val items = snapshot.billsItems
            if (items.isEmpty()) {
                views.setViewVisibility(R.id.widget_bills_row1, View.VISIBLE)
                views.setTextViewText(R.id.widget_bills_row1, "No bills scheduled this paycheck")
                views.setViewVisibility(R.id.widget_bills_row2, View.GONE)
                views.setViewVisibility(R.id.widget_bills_row3, View.GONE)
                views.setViewVisibility(R.id.widget_bills_row4, View.GONE)
            } else {
                rows.forEachIndexed { idx, viewId ->
                    if (idx < 3 && idx < items.size) {
                        val item = items[idx]
                        val statusTag = if (item.isPaid) "✓ PAID" else item.dueDate.format(dtf)
                        views.setViewVisibility(viewId, View.VISIBLE)
                        views.setTextViewText(viewId, "${item.name} • ${fmt.format(item.amount)} ($statusTag)")
                        views.setTextColor(viewId, if (item.isPaid) COLOR_GREEN else COLOR_LIGHT)
                    } else if (idx == 3 && items.size > 3) {
                        if (items.size == 4) {
                            val item = items[3]
                            val statusTag = if (item.isPaid) "✓ PAID" else item.dueDate.format(dtf)
                            views.setViewVisibility(viewId, View.VISIBLE)
                            views.setTextViewText(viewId, "${item.name} • ${fmt.format(item.amount)} ($statusTag)")
                            views.setTextColor(viewId, if (item.isPaid) COLOR_GREEN else COLOR_LIGHT)
                        } else {
                            views.setViewVisibility(viewId, View.VISIBLE)
                            views.setTextViewText(viewId, "+${items.size - 3} more obligations...")
                            views.setTextColor(viewId, COLOR_MUTED)
                        }
                    } else {
                        views.setViewVisibility(viewId, View.GONE)
                    }
                }
            }

            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.DEBTS, 1004))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, BillsThisCheckWidgetProvider::class.java, intArrayOf(widgetId), 2300 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }

    fun updateStocksProjectionsWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        val fmt = currencyFmt()
        val wholeFmt = wholeCurrencyFmt()
        val q1 = snapshot.stockQuotes.getOrNull(0)
        val q2 = snapshot.stockQuotes.getOrNull(1)
        val q3 = snapshot.stockQuotes.getOrNull(2)

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_stocks_projections)
            views.setTextViewText(R.id.widget_stock1_ticker, q1?.first ?: "SPY")
            views.setTextViewText(R.id.widget_stock1_price, q1?.let { fmt.format(it.second) } ?: "--")
            views.setTextViewText(R.id.widget_stock2_ticker, q2?.first ?: "VOO")
            views.setTextViewText(R.id.widget_stock2_price, q2?.let { fmt.format(it.second) } ?: "--")
            views.setTextViewText(R.id.widget_stock3_ticker, q3?.first ?: "QQQ")
            views.setTextViewText(R.id.widget_stock3_price, q3?.let { fmt.format(it.second) } ?: "--")

            val surplusSign = if (snapshot.monthlySurplus >= 0) "+" else ""
            views.setTextViewText(R.id.widget_proj_monthly, "$surplusSign${wholeFmt.format(snapshot.monthlySurplus)}")
            views.setTextColor(
                R.id.widget_proj_monthly,
                if (snapshot.monthlySurplus >= 0.0) COLOR_GREEN else COLOR_RED
            )
            views.setTextViewText(R.id.widget_proj_5yr, wholeFmt.format(snapshot.projected5Year))
            views.setTextViewText(R.id.widget_proj_10yr, wholeFmt.format(snapshot.projected10Year))

            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.OPPORTUNITY, 1005))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, StocksProjectionsWidgetProvider::class.java, intArrayOf(widgetId), 2400 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }
}
