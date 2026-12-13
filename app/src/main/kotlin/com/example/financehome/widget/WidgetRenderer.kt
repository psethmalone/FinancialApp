/**
 * ============================================================================
 * FILE: WidgetRenderer.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Home-screen widgets run outside our main app — they are displayed by your
 * phone's home-screen Launcher app. Because of that, widgets cannot draw using
 * normal Jetpack Compose screens. Instead, Android uses a system called
 * `RemoteViews`: think of `RemoteViews` as a shipping crate of instructions
 * ("set this label to $42.50", "color this text green", "open Cash Flow if
 * tapped") that we mail to Android's `AppWidgetManager`, which then paints the
 * widget onto your home screen safely across app boundaries.
 *
 * This file has two parts:
 *   1. `WidgetUpdateHelper`: Finds every FinanceHome widget currently placed
 *      on your home screen, asks `WidgetDataLoader` for fresh data, and tells
 *      `WidgetRenderer` to redraw them all.
 *   2. `WidgetRenderer`: Builds the `RemoteViews` instructions for all 6 widget
 *      types and attaches tap actions (`PendingIntent`s) for opening app tabs,
 *      refreshing data, or punching the Time Clock.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by `FinanceWidgets.kt` when Android updates a widget or you tap Refresh/Punch.
 * - Called by `FinanceNotificationListenerService`, `DailySyncWorker`, and
 *   repositories whenever a transaction, bill, or shift punch changes your numbers.
 * - Uses XML layout files (`R.layout.widget_*`), view IDs (`R.id.*`), and pill
 *   backgrounds (`R.drawable.widget_bg_*`) from `app/src/main/res/`.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: The color hex codes (`COLOR_GREEN`, `COLOR_AMBER`, `COLOR_RED`,
 *   etc.), text labels (`"HEALTHY"`, `"All paid!"`, `"Punch In"`, etc.), and
 *   time/date formats (`"h:mm a"`, `"M/d"`).
 * - LEAVE ALONE: `R.layout.*` / `R.id.*` / `R.drawable.*` resource names
 *   (unless edited in XML too), `"setBackgroundResource"` (exact Android method
 *   name), `PendingIntent` flags, and unique `requestCode` offsets (`1001`, `2100`,
 *   `3000`, etc.) that keep widget buttons from colliding with each other.
 * ============================================================================
 */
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
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.domain.SafeToSpendAlertLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Central coordinator that finds all placed FinanceHome widgets on the home
 * screen and triggers background reloads + redraws whenever app data changes.
 */
object WidgetUpdateHelper {

    // Broadcast action names shared with FinanceWidgets.kt
    const val ACTION_WIDGET_REFRESH = "com.example.financehome.ACTION_WIDGET_REFRESH"
    const val ACTION_PUNCH_ACTION = "com.example.financehome.ACTION_PUNCH_ACTION"

    // Background I/O scope for fire-and-forget widget updates
    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Quick non-blocking trigger called by services, ViewModels, or repositories
     * after saving a change. Checks if the user actually has any widgets pinned
     * before starting background work, then launches `refreshAllWidgetsNow`.
     */
    fun refreshAllWidgets(context: Context, forceStockRefresh: Boolean = false) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return

        // Ask Android for the IDs of every placed widget of each type
        val overviewIds = manager.getAppWidgetIds(ComponentName(appContext, FinanceOverviewWidgetProvider::class.java))
        val bufferIds = manager.getAppWidgetIds(ComponentName(appContext, MoneyBufferWidgetProvider::class.java))
        val safeIds = manager.getAppWidgetIds(ComponentName(appContext, SafeToSpendWidgetProvider::class.java))
        val billsIds = manager.getAppWidgetIds(ComponentName(appContext, BillsThisCheckWidgetProvider::class.java))
        val stocksIds = manager.getAppWidgetIds(ComponentName(appContext, StocksProjectionsWidgetProvider::class.java))
        val timeClockIds = manager.getAppWidgetIds(ComponentName(appContext, TimeClockWidgetProvider::class.java))

        // Do nothing if the user hasn't placed any FinanceHome widgets on their home screen
        if (
            overviewIds.isEmpty() &&
            bufferIds.isEmpty() &&
            safeIds.isEmpty() &&
            billsIds.isEmpty() &&
            stocksIds.isEmpty() &&
            timeClockIds.isEmpty()
        ) {
            return
        }

        widgetScope.launch {
            refreshAllWidgetsNow(appContext, forceStockRefresh)
        }
    }

    /**
     * `suspend` version called when the caller is ALREADY in a background coroutine
     * (such as `DailySyncWorker` or `TimeClockWidgetProvider`) and wants to wait
     * until every active widget has finished redrawing.
     */
    suspend fun refreshAllWidgetsNow(context: Context, forceStockRefresh: Boolean = false) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return

        val overviewIds = manager.getAppWidgetIds(ComponentName(appContext, FinanceOverviewWidgetProvider::class.java))
        val bufferIds = manager.getAppWidgetIds(ComponentName(appContext, MoneyBufferWidgetProvider::class.java))
        val safeIds = manager.getAppWidgetIds(ComponentName(appContext, SafeToSpendWidgetProvider::class.java))
        val billsIds = manager.getAppWidgetIds(ComponentName(appContext, BillsThisCheckWidgetProvider::class.java))
        val stocksIds = manager.getAppWidgetIds(ComponentName(appContext, StocksProjectionsWidgetProvider::class.java))
        val timeClockIds = manager.getAppWidgetIds(ComponentName(appContext, TimeClockWidgetProvider::class.java))

        if (
            overviewIds.isEmpty() &&
            bufferIds.isEmpty() &&
            safeIds.isEmpty() &&
            billsIds.isEmpty() &&
            stocksIds.isEmpty() &&
            timeClockIds.isEmpty()
        ) {
            return
        }

        try {
            // Load one shared WidgetSnapshot and pass it to every non-empty widget group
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
            if (timeClockIds.isNotEmpty()) {
                WidgetRenderer.updateTimeClockWidgets(appContext, manager, timeClockIds, snapshot)
            }
        } catch (_: Exception) {
            // Keep widget updates resilient against transient DB/state errors
        }
    }
}

/**
 * Translates a `WidgetSnapshot` into Android `RemoteViews` updates for each of the
 * 6 home-screen widget layouts.
 */
object WidgetRenderer {

    // Hex ARGB colors (0xFF + Red + Green + Blue) used for widget text and status badges
    private const val COLOR_GREEN = 0xFF34D399.toInt()
    private const val COLOR_AMBER = 0xFFFBBF24.toInt()
    private const val COLOR_RED = 0xFFF87171.toInt()
    private const val COLOR_LIGHT = 0xFFF8FAFC.toInt()
    private const val COLOR_MUTED = 0xFF94A3B8.toInt()

    // Formats numbers like "$1,234.56"
    private fun currencyFmt(): NumberFormat = NumberFormat.getCurrencyInstance(Locale.US)
    // Formats large projection numbers as whole dollars like "$125,400" (no cents)
    private fun wholeCurrencyFmt(): NumberFormat = NumberFormat.getCurrencyInstance(Locale.US).apply {
        maximumFractionDigits = 0
    }

    /**
     * Creates a `PendingIntent` (delayed launch ticket) that opens `MainActivity`
     * straight to a specific tab (`DASHBOARD`, `CASH_FLOW`, `DEBTS`, or `OPPORTUNITY`)
     * when the user taps anywhere on a widget card.
     */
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

    /**
     * Creates a broadcast `PendingIntent` wired to a widget's Refresh button, sending
     * `ACTION_WIDGET_REFRESH` back to the specific widget provider class.
     */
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

    /**
     * Creates a broadcast `PendingIntent` for the Time Clock widget's Punch button,
     * notifying `TimeClockWidgetProvider` to advance your shift when tapped.
     */
    private fun punchActionPendingIntent(
        context: Context,
        appWidgetIds: IntArray,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, TimeClockWidgetProvider::class.java).apply {
            action = WidgetUpdateHelper.ACTION_PUNCH_ACTION
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Draws all instances of the Finance Overview widget (`widget_finance_overview.xml`).
     * Loops over every `widgetId` (in case the user pinned 2+ copies) and mails each
     * `RemoteViews` bundle to `AppWidgetManager.updateAppWidget`.
     */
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

            // Tapping the card opens Dashboard; tapping Refresh reloads this widget
            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.DASHBOARD, 1001))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, FinanceOverviewWidgetProvider::class.java, intArrayOf(widgetId), 2001 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }

    /**
     * Draws all instances of the Money Buffer widget (`widget_money_buffer.xml`),
     * showing live bank balance, net activity since bank anchor, and end-of-month projection.
     */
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

    /**
     * Draws all instances of the Safe-to-Spend widget (`widget_safe_to_spend.xml`),
     * updating the HEALTHY/LOW/DEFICIT pill badge, remaining balance, spent % progress bar,
     * and daily spending pace until payday.
     */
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
        // Clamp progress bar percentage cleanly between 0 and 100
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

    /**
     * Draws all instances of the Bills This Check widget (`widget_bills_this_check.xml`).
     * RemoteViews doesn't allow dynamic Compose lists, so the XML has 4 fixed row slots
     * (`row1..row4`): we show up to 4 bills, or show 3 bills + `"+N more obligations..."`
     * on row 4 if there are 5 or more, and hide unused rows with `View.GONE`.
     */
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
                // Fill rows 0..2 normally; use row 3 for the 4th bill or an overflow count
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

    /**
     * Draws all instances of the Stocks & Projections widget (`widget_stocks_projections.xml`),
     * displaying up to 3 stock/ETF quotes, monthly investable surplus, and 5yr/10yr forecasts.
     */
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

    /**
     * Convenience wrapper that draws the Time Clock widget from a full `WidgetSnapshot`.
     */
    fun updateTimeClockWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        updateTimeClockState(context, manager, appWidgetIds, snapshot.timeClock)
    }

    /**
     * Draws all instances of the interactive Time Clock widget (`widget_time_clock.xml`),
     * updating the status badge, last punch time, today/cycle hours, synced week hours,
     * and the next action label on the Punch button ("Punch In" / "Start Lunch" /
     * "End Lunch" / "Clock Out").
     */
    fun updateTimeClockState(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        tc: TimeClockWidgetState
    ) {
        val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
        fun formatPunchTime(millis: Long): String =
            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFormatter)

        // Choose status badge text, background pill drawable, and text color
        val (badgeText, badgeBg, badgeColor) = when (tc.status) {
            ShiftStatus.CLOCKED_OUT -> Triple("CLOCKED OUT", R.drawable.widget_bg_tile, COLOR_MUTED)
            ShiftStatus.WORKING -> Triple("WORKING", R.drawable.widget_bg_pill_green, COLOR_GREEN)
            ShiftStatus.ON_LUNCH -> Triple("ON LUNCH", R.drawable.widget_bg_pill_amber, COLOR_AMBER)
            ShiftStatus.POST_LUNCH -> Triple("POST LUNCH", R.drawable.widget_bg_pill_green, COLOR_GREEN)
        }

        // Choose the Punch button's next-step label and color based on current shift state
        val (punchLabel, pillBg, pillTextColor) = when (tc.status) {
            ShiftStatus.CLOCKED_OUT -> Triple("Punch In", R.drawable.widget_bg_pill_green, COLOR_GREEN)
            ShiftStatus.WORKING -> Triple("Start Lunch", R.drawable.widget_bg_pill_amber, COLOR_AMBER)
            ShiftStatus.ON_LUNCH -> Triple("End Lunch", R.drawable.widget_bg_pill_green, COLOR_GREEN)
            ShiftStatus.POST_LUNCH -> Triple("Clock Out", R.drawable.widget_bg_pill_red, COLOR_RED)
        }

        val punchTimeLabel = when (tc.status) {
            ShiftStatus.CLOCKED_OUT -> tc.activeTimestampMillis?.let { "Last out: ${formatPunchTime(it)}" } ?: "Ready to clock in"
            ShiftStatus.WORKING -> tc.activeTimestampMillis?.let { "In: ${formatPunchTime(it)}" } ?: "Clocked in"
            ShiftStatus.ON_LUNCH -> tc.activeTimestampMillis?.let { "Lunch: ${formatPunchTime(it)}" } ?: "On lunch break"
            ShiftStatus.POST_LUNCH -> tc.activeTimestampMillis?.let { "Back: ${formatPunchTime(it)}" } ?: "Back from lunch"
        }

        val hoursSummary = String.format(
            Locale.US,
            "Today: %.2fh • Cycle: %.2fh",
            tc.todayWorkedHours,
            tc.cycleWorkedHours
        )
        val weekSyncSummary = buildString {
            if (tc.isWeeklyFrequency || tc.payFrequencyLabel.startsWith("Weekly", ignoreCase = true)) {
                append(String.format(Locale.US, "W1: %.1fh • OT: %.1fh", tc.week1Hours, tc.overtimeHours))
            } else {
                append(String.format(Locale.US, "W1: %.1fh • W2: %.1fh • OT: %.1fh", tc.week1Hours, tc.week2Hours, tc.overtimeHours))
            }
            if (tc.sickHours > 0.0) {
                append(String.format(Locale.US, " • S/V %.1fh", tc.sickHours))
            }
            if (tc.holidayHours > 0.0) {
                append(String.format(Locale.US, " • Hol %.1fh", tc.holidayHours))
            }
        }

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_time_clock)
            views.setTextViewText(R.id.widget_timeclock_status_badge, badgeText)
            views.setInt(R.id.widget_timeclock_status_badge, "setBackgroundResource", badgeBg)
            views.setTextColor(R.id.widget_timeclock_status_badge, badgeColor)

            views.setTextViewText(R.id.widget_timeclock_punch_time, punchTimeLabel)
            views.setTextViewText(R.id.widget_timeclock_hours_summary, hoursSummary)
            views.setTextViewText(R.id.widget_timeclock_week_sync, weekSyncSummary)

            views.setTextViewText(R.id.widget_btn_punch, punchLabel)
            views.setInt(R.id.widget_btn_punch, "setBackgroundResource", pillBg)
            views.setTextColor(R.id.widget_btn_punch, pillTextColor)

            // Wire Punch button, root tap (opens Cash Flow), and Refresh button
            views.setOnClickPendingIntent(
                R.id.widget_btn_punch,
                punchActionPendingIntent(context, intArrayOf(widgetId), 3000 + widgetId)
            )
            views.setOnClickPendingIntent(R.id.widget_root, openTabPendingIntent(context, MainTab.CASH_FLOW, 1006))
            views.setOnClickPendingIntent(
                R.id.widget_btn_refresh,
                refreshPendingIntent(context, TimeClockWidgetProvider::class.java, intArrayOf(widgetId), 2500 + widgetId)
            )
            manager.updateAppWidget(widgetId, views)
        }
    }
}
