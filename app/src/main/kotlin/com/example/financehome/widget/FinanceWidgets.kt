/**
 * ============================================================================
 * FILE: FinanceWidgets.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Home-screen widgets do NOT run inside our main app window — they live on your
 * phone's Android home screen (the Launcher). Because of that, Android talks to
 * them using special "doorbell" classes called `AppWidgetProvider`s.
 *
 * This file contains the 6 widget doorbells:
 *   1. `FinanceOverviewWidgetProvider`    (all-in-one summary card)
 *   2. `MoneyBufferWidgetProvider`        (live bank balance & month-end outlook)
 *   3. `SafeToSpendWidgetProvider`        (paycheck cushion meter & daily pace)
 *   4. `BillsThisCheckWidgetProvider`     (bills due in this paycheck window)
 *   5. `StocksProjectionsWidgetProvider`  (live quotes & 5yr/10yr projections)
 *   6. `TimeClockWidgetProvider`          (tap to Punch In / Lunch / Clock Out)
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Registered in `AndroidManifest.xml` so Android knows which class handles
 *   each widget type on your home screen.
 * - Calls `WidgetDataLoader.loadSnapshot(...)` to gather fresh numbers from
 *   Room and repositories on a background thread.
 * - Calls `WidgetRenderer` to pack those numbers into `RemoteViews` and hand
 *   them to Android's `AppWidgetManager` for drawing.
 * - `TimeClockWidgetProvider` uses Hilt's `WidgetEntryPoint` to advance your
 *   work shift in `WageRepository` when you tap the Punch button directly on
 *   your home screen, then triggers `WidgetUpdateHelper.refreshAllWidgetsNow`.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: Changing `forceNetworkStockRefreshOnAction` (`true` or `false`)
 *   on a provider if you want its Refresh button to hit the stock API vs. cache.
 * - LEAVE ALONE: The class names (AndroidManifest.xml points to them by exact
 *   name), `goAsync()` / `pendingResult.finish()` (required so Android doesn't
 *   cut off database reads prematurely), and `super.onReceive(...)`.
 * ============================================================================
 */
package com.example.financehome.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Shared parent class for all 6 home-screen widgets so we don't repeat the same
 * background-loading boilerplate 6 times.
 *
 * @param forceNetworkStockRefreshOnAction If true, tapping this widget's Refresh
 *        button fetches fresh live stock quotes over the network instead of cache.
 */
abstract class BaseFinanceWidgetProvider(
    private val forceNetworkStockRefreshOnAction: Boolean = false
) : AppWidgetProvider() {

    // Background I/O coroutine scope so database reads never stall the home screen
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Called automatically by Android when a widget is first added to the home
     * screen or when its periodic OS refresh timer fires.
     *
     * Uses `goAsync()` to tell Android: "Keep this receiver alive for a moment
     * while I load data in the background, then I'll call `pendingResult.finish()`."
     */
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        scope.launch {
            try {
                // Load all financial metrics using cached stock prices for fast startup
                val snapshot = WidgetDataLoader.loadSnapshot(context, forceNetworkStockRefresh = false)
                renderWidgets(context, appWidgetManager, appWidgetIds, snapshot)
            } catch (_: Exception) {
                // If loading fails (e.g., transient DB state), draw a safe fallback layout
                renderFallbackWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                // Always tell Android we are done so the OS can release background power
                pendingResult.finish()
            }
        }
    }

    /**
     * Called by Android when a broadcast Intent targets this widget — specifically
     * when the user taps the widget's Refresh button (`ACTION_WIDGET_REFRESH`).
     */
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetUpdateHelper.ACTION_WIDGET_REFRESH) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS)
            if (ids != null && ids.isNotEmpty()) {
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        val snapshot = WidgetDataLoader.loadSnapshot(
                            context,
                            forceNetworkStockRefresh = forceNetworkStockRefreshOnAction
                        )
                        renderWidgets(context, manager, ids, snapshot)
                    } catch (_: Exception) {
                        renderFallbackWidgets(context, manager, ids)
                    } finally {
                        pendingResult.finish()
                    }
                }
            } else {
                // No specific widget IDs passed -> refresh every active widget across all types
                WidgetUpdateHelper.refreshAllWidgets(context, forceNetworkStockRefreshOnAction)
            }
        }
    }

    /**
     * Subclasses implement this to hand the `snapshot` to the matching `WidgetRenderer` method.
     */
    protected abstract fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    )

    /**
     * Optional fallback layout drawn if loading `WidgetSnapshot` throws an error.
     */
    protected open fun renderFallbackWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {}
}

/**
 * Provider for the all-in-one Finance Overview home-screen widget.
 * Refreshes live stock prices when the user taps its Refresh button.
 */
class FinanceOverviewWidgetProvider : BaseFinanceWidgetProvider(forceNetworkStockRefreshOnAction = true) {
    override fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        WidgetRenderer.updateOverviewWidgets(context, manager, appWidgetIds, snapshot)
    }
}

/**
 * Provider for the Money Buffer home-screen widget (shows live bank balance & month-end projection).
 */
class MoneyBufferWidgetProvider : BaseFinanceWidgetProvider() {
    override fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        WidgetRenderer.updateMoneyBufferWidgets(context, manager, appWidgetIds, snapshot)
    }
}

/**
 * Provider for the Safe-to-Spend home-screen widget (shows remaining cushion, progress bar, daily pace).
 */
class SafeToSpendWidgetProvider : BaseFinanceWidgetProvider() {
    override fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        WidgetRenderer.updateSafeToSpendWidgets(context, manager, appWidgetIds, snapshot)
    }
}

/**
 * Provider for the Bills This Check home-screen widget (shows up to 4 bills due this pay period).
 */
class BillsThisCheckWidgetProvider : BaseFinanceWidgetProvider() {
    override fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        WidgetRenderer.updateBillsThisCheckWidgets(context, manager, appWidgetIds, snapshot)
    }
}

/**
 * Provider for the Stocks & Projections home-screen widget (shows 3 tickers + 5yr/10yr wealth forecast).
 * Refreshes live stock prices when the user taps its Refresh button.
 */
class StocksProjectionsWidgetProvider : BaseFinanceWidgetProvider(forceNetworkStockRefreshOnAction = true) {
    override fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        WidgetRenderer.updateStocksProjectionsWidgets(context, manager, appWidgetIds, snapshot)
    }
}

/**
 * Provider for the interactive Time Clock home-screen widget.
 * In addition to standard refresh updates, it handles `ACTION_PUNCH_ACTION` when
 * you tap Punch In / Start Lunch / End Lunch / Clock Out right from the home screen.
 */
class TimeClockWidgetProvider : BaseFinanceWidgetProvider() {

    companion object {
        const val ACTION_PUNCH_ACTION = WidgetUpdateHelper.ACTION_PUNCH_ACTION
    }

    /**
     * Intercepts the Punch button tap before delegating refresh/system actions to `super.onReceive`.
     */
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PUNCH_ACTION) {
            val pendingResult = goAsync()
            scope.launch {
                try {
                    val appContext = context.applicationContext
                    // Borrow WageRepository & BillRepository via Hilt EntryPoint since widgets live outside the UI
                    val entry = EntryPointAccessors.fromApplication(
                        appContext,
                        WidgetEntryPoint::class.java
                    )
                    val wageRepo = entry.wageRepository()
                    val billRepo = entry.billRepository()
                    // Advance shift state (Clocked Out -> Working -> Lunch -> Post-Lunch -> Clocked Out)
                    wageRepo.advanceShiftPunch(
                        paycheckConfig = billRepo.paycheckConfig.value,
                        refreshWidgets = false
                    )
                    // Immediately redraw all widgets so Safe-to-Spend & Time Clock reflect the new hours
                    WidgetUpdateHelper.refreshAllWidgetsNow(appContext, forceStockRefresh = false)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    ) {
        WidgetRenderer.updateTimeClockWidgets(context, manager, appWidgetIds, snapshot)
    }

    /**
     * Fallback called if loading fails: draws a default CLOCKED OUT state instead of a blank card.
     */
    override fun renderFallbackWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetRenderer.updateTimeClockState(context, manager, appWidgetIds, TimeClockWidgetState())
    }
}
