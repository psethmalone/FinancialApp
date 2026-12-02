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

abstract class BaseFinanceWidgetProvider(
    private val forceNetworkStockRefreshOnAction: Boolean = false
) : AppWidgetProvider() {

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        scope.launch {
            try {
                val snapshot = WidgetDataLoader.loadSnapshot(context, forceNetworkStockRefresh = false)
                renderWidgets(context, appWidgetManager, appWidgetIds, snapshot)
            } catch (_: Exception) {
                renderFallbackWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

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
                WidgetUpdateHelper.refreshAllWidgets(context, forceNetworkStockRefreshOnAction)
            }
        }
    }

    protected abstract fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snapshot: WidgetSnapshot
    )

    protected open fun renderFallbackWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {}
}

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

class TimeClockWidgetProvider : BaseFinanceWidgetProvider() {

    companion object {
        const val ACTION_PUNCH_ACTION = WidgetUpdateHelper.ACTION_PUNCH_ACTION
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PUNCH_ACTION) {
            val pendingResult = goAsync()
            scope.launch {
                try {
                    val appContext = context.applicationContext
                    val entry = EntryPointAccessors.fromApplication(
                        appContext,
                        WidgetEntryPoint::class.java
                    )
                    val wageRepo = entry.wageRepository()
                    val billRepo = entry.billRepository()
                    wageRepo.advanceShiftPunch(
                        paycheckConfig = billRepo.paycheckConfig.value,
                        refreshWidgets = false
                    )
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

    override fun renderFallbackWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetRenderer.updateTimeClockState(context, manager, appWidgetIds, TimeClockWidgetState())
    }
}
