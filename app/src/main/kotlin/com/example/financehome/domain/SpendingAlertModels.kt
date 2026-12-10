/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines the data models for your "Safe-to-Spend" cushion and spending alert levels—
 * telling you at a glance whether your paycheck spending cushion is Healthy (green), Low Warning
 * (amber), or in Deficit Stop (red).
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Pure data classes live in `domain` so `PaycheckCalculator` can compute the numbers,
 * `SpendingAlertNotifier` can fire Android notifications, and the Dashboard UI can display
 * the exact same status object.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `PaycheckCalculator.calculateSafeToSpendStatus` produces a [SafeToSpendStatus].
 * - `UserPreferencesRepository` persists [SpendingAlertConfig] settings edited in Settings.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing default values in [SpendingAlertConfig] (like `lowCushionThreshold = 100.0`).
 * - LEAVE ALONE: Class names, enum names (`HEALTHY`, `LOW_WARNING`, `DEFICIT_STOP`), and property names.
 */
package com.example.financehome.domain

import java.time.LocalDate

/**
 * User preferences controlling when Safe-to-Spend notifications and warnings trigger.
 *
 * @property isAlertsEnabled Master on/off switch for spending alerts.
 * @property notifyOnEveryPurchase If `true`, shows an updated remaining cushion after each new purchase.
 * @property lowCushionThreshold Dollar level (e.g. $100) below which the status turns `LOW_WARNING`.
 * @property alertOnDeficit If `true`, alerts when remaining Safe-to-Spend drops below $0.
 * @property dailyPaceWarningEnabled If `true`, warns when spending outpaces the remaining daily allowance.
 */
data class SpendingAlertConfig(
    val isAlertsEnabled: Boolean = true,
    val notifyOnEveryPurchase: Boolean = true,
    val lowCushionThreshold: Double = 100.0,
    val alertOnDeficit: Boolean = true,
    val dailyPaceWarningEnabled: Boolean = true
)

/**
 * Traffic-light status of the user's Safe-to-Spend cushion.
 */
enum class SafeToSpendAlertLevel {
    HEALTHY,
    LOW_WARNING,
    DEFICIT_STOP
}

/**
 * Complete snapshot of how much discretionary ("Safe-to-Spend") money remains in the active pay cycle.
 *
 * @property initialCushion Starting spending allowance after setting aside bill/debt reserves (plus any safe buffer lift).
 * @property spentThisCycle Qualified discretionary spending recorded so far since [cycleStartDate].
 * @property remainingSafeToSpend Dollars left to spend freely (`initialCushion - spentThisCycle`).
 * @property spentPercentage Ratio of `spentThisCycle / initialCushion` (for progress bars; capped at `2f`).
 * @property daysUntilPay Number of calendar days until [nextPayDate].
 * @property dailyPaceRemaining Safe daily budget (`remainingSafeToSpend / daysUntilPay`).
 * @property cycleStartDate First day of the current pay cycle.
 * @property nextPayDate Next upcoming payday ending this cycle.
 * @property isDeficit `true` if `remainingSafeToSpend < 0`.
 * @property isLowWarning `true` if not in deficit, but at or below [warningThreshold].
 * @property warningThreshold Threshold copied from [SpendingAlertConfig.lowCushionThreshold].
 * @property alertLevel Traffic-light state (`HEALTHY`, `LOW_WARNING`, or `DEFICIT_STOP`).
 */
data class SafeToSpendStatus(
    val initialCushion: Double,
    val spentThisCycle: Double,
    val remainingSafeToSpend: Double,
    val spentPercentage: Float,
    val daysUntilPay: Long,
    val dailyPaceRemaining: Double,
    val cycleStartDate: LocalDate,
    val nextPayDate: LocalDate,
    val isDeficit: Boolean,
    val isLowWarning: Boolean,
    val warningThreshold: Double,
    val alertLevel: SafeToSpendAlertLevel
) {
    // Convenience aliases kept for readability across older and newer UI callers.
    val initialSafeToSpend: Double get() = initialCushion
    val daysRemainingInCycle: Int get() = daysUntilPay.toInt()
    val dailyPace: Double get() = dailyPaceRemaining
    val lowThreshold: Double get() = warningThreshold

    companion object {
        /** Returns a safe all-zero placeholder before real database values finish loading. */
        fun empty(): SafeToSpendStatus = SafeToSpendStatus(
            initialCushion = 0.0,
            spentThisCycle = 0.0,
            remainingSafeToSpend = 0.0,
            spentPercentage = 0f,
            daysUntilPay = 0,
            dailyPaceRemaining = 0.0,
            cycleStartDate = LocalDate.now(),
            nextPayDate = LocalDate.now(),
            isDeficit = false,
            isLowWarning = false,
            warningThreshold = 100.0,
            alertLevel = SafeToSpendAlertLevel.HEALTHY
        )
    }
}
