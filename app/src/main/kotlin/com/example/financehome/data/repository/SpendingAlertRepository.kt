/**
 * WHAT THIS FILE IS:
 * This is the "Spending Alert Settings Manager" (a Repository). It loads and saves your
 * preferences for spending warnings—such as whether alerts are enabled, the low-cushion dollar
 * threshold (`DEFAULT_LOW_THRESHOLD = 100.0`), and daily spending-pace warnings.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Exposes `config` as a `StateFlow<SpendingAlertConfig>` so Settings screens and background
 *   notification evaluators always see the latest rules immediately.
 * - Saves all settings to `SharedPreferences` (`"finance_spending_alert_prefs"`).
 * - Read and restored by `DataBackupManager` during backup export/import/reset.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: `DEFAULT_LOW_THRESHOLD` (currently `100.0`, i.e., $100) and default `true`/`false`
 *   values in `loadConfig()`.
 * - LEAVE ALONE: Preference key strings (`KEY_*`) so existing users keep their saved choices.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.domain.SpendingAlertConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton Repository that reads and updates spending-alert rules (`SpendingAlertConfig`)
 * stored in phone `SharedPreferences` and broadcasts changes live via [config].
 */
@Singleton
class SpendingAlertRepository @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    // Key-value preferences file on the phone holding alert toggles and thresholds.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_spending_alert_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ALERTS_ENABLED = "alerts_enabled"
        private const val KEY_NOTIFY_EVERY_PURCHASE = "notify_every_purchase"
        private const val KEY_LOW_CUSHION_THRESHOLD = "low_cushion_threshold"
        private const val KEY_ALERT_ON_DEFICIT = "alert_on_deficit"
        private const val KEY_DAILY_PACE_WARNING = "daily_pace_warning"

        // Default low-cushion warning threshold ($100) when the user hasn't customized one yet.
        const val DEFAULT_LOW_THRESHOLD = 100.0
    }

    // Live broadcast holder initialized immediately with whatever was saved on disk.
    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SpendingAlertConfig> = _config.asStateFlow()

    /**
     * Loads saved alert settings from `SharedPreferences`, using safe defaults (alerts on,
     * $100 low-cushion threshold) for any option the user hasn't set yet.
     */
    fun loadConfig(): SpendingAlertConfig {
        val enabled = prefs.getBoolean(KEY_ALERTS_ENABLED, true)
        val notifyEvery = prefs.getBoolean(KEY_NOTIFY_EVERY_PURCHASE, true)
        val lowThreshold = prefs.getFloat(KEY_LOW_CUSHION_THRESHOLD, DEFAULT_LOW_THRESHOLD.toFloat()).toDouble()
        val alertDeficit = prefs.getBoolean(KEY_ALERT_ON_DEFICIT, true)
        val dailyPace = prefs.getBoolean(KEY_DAILY_PACE_WARNING, true)

        return SpendingAlertConfig(
            isAlertsEnabled = enabled,
            notifyOnEveryPurchase = notifyEvery,
            lowCushionThreshold = lowThreshold,
            alertOnDeficit = alertDeficit,
            dailyPaceWarningEnabled = dailyPace
        )
    }

    /** Writes [newConfig] to phone storage and updates `_config` so listeners refresh right away. */
    fun updateConfig(newConfig: SpendingAlertConfig) {
        prefs.edit()
            .putBoolean(KEY_ALERTS_ENABLED, newConfig.isAlertsEnabled)
            .putBoolean(KEY_NOTIFY_EVERY_PURCHASE, newConfig.notifyOnEveryPurchase)
            .putFloat(KEY_LOW_CUSHION_THRESHOLD, newConfig.lowCushionThreshold.toFloat())
            .putBoolean(KEY_ALERT_ON_DEFICIT, newConfig.alertOnDeficit)
            .putBoolean(KEY_DAILY_PACE_WARNING, newConfig.dailyPaceWarningEnabled)
            .apply()
        _config.value = newConfig
    }

    /** Turns all spending alert notifications on or off. */
    fun setAlertsEnabled(enabled: Boolean) {
        updateConfig(_config.value.copy(isAlertsEnabled = enabled))
    }

    /** Toggles whether a helpful summary alert fires after every detected purchase. */
    fun setNotifyOnEveryPurchase(enabled: Boolean) {
        updateConfig(_config.value.copy(notifyOnEveryPurchase = enabled))
    }

    /** Updates the dollar cushion threshold (clamped to `>= 0.0`) below which low-cushion alerts trigger. */
    fun setLowCushionThreshold(threshold: Double) {
        updateConfig(_config.value.copy(lowCushionThreshold = threshold.coerceAtLeast(0.0)))
    }

    /** Toggles alerts when projected spending exceeds remaining paycheck cash (deficit). */
    fun setAlertOnDeficit(enabled: Boolean) {
        updateConfig(_config.value.copy(alertOnDeficit = enabled))
    }

    /** Toggles warnings when today's spending pace is higher than the daily safe budget. */
    fun setDailyPaceWarningEnabled(enabled: Boolean) {
        updateConfig(_config.value.copy(dailyPaceWarningEnabled = enabled))
    }
}
