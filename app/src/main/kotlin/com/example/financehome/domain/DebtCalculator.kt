/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the app's "Debt Payoff Simulator & Amortization Engine." It calculates how long
 * it takes to pay off loans/credit cards, how much interest you'll pay, how much faster a
 * one-time lump-sum payment gets you debt-free, and compares two classic payoff strategies:
 * - **AVALANCHE** (highest APR interest rate first): saves the most money mathematically.
 * - **SNOWBALL** (smallest balance first): knocks out small debts fastest for quick wins & momentum.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Simulating 600 months of compound interest and payment rollovers takes pure, careful math.
 * Keeping it in `domain` prevents UI freezes/clutter and lets automated tests verify every cent.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `ObligationInsightsCalculator` calls `DebtCalculator.prioritizeActiveDebts(debts, strategy)`
 *   to badge which debt is your #1 priority target.
 * - `BillsDebtsViewModel` / Debt Payoff screens call `compareMultiDebtPayoff`, `amortizationSchedule`,
 *   and `estimateLumpSumPaymentImpact`.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Nothing normally needs editing here.
 * - LEAVE ALONE: Logarithmic payoff formulas, `maxMonths = 600` (50-year infinite-loop safeguard),
 *   and rollover logic in `simulateStrategy`.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Debt
import java.util.Calendar
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * One monthly line in a loan/debt amortization table showing how a payment splits into
 * principal (balance reduction) vs. interest (bank fee).
 */
data class AmortizationRow(
    val month: Int,
    val payment: Double,
    val principal: Double,
    val interest: Double,
    val remainingBalance: Double
)

/**
 * Multi-debt payoff priority methods:
 * - `AVALANCHE`: Attack the highest interest rate (APR) first to minimize total interest paid.
 * - `SNOWBALL`: Attack the lowest dollar balance first to eliminate individual bills quickly.
 */
enum class PayoffStrategy {
    AVALANCHE, // Highest APR first - mathematically minimizes total interest paid
    SNOWBALL   // Lowest balance first - maximizes psychological momentum
}

/**
 * Records the exact month and date when one specific debt reaches $0 during a multi-debt simulation.
 */
data class DebtPayoffMilestone(
    val debtId: String,
    val debtName: String,
    val payoffMonth: Int,
    val payoffDateMillis: Long,
    val totalInterestPaid: Double
)

/**
 * Summary outcome of running a multi-debt payoff simulation for one [strategy].
 */
data class StrategyPayoffResult(
    val strategy: PayoffStrategy,
    val totalMonths: Int,
    val debtFreeDateMillis: Long,
    val totalInterestPaid: Double,
    val totalInterestSavedVsMinimum: Double,
    val milestones: List<DebtPayoffMilestone>
)

/**
 * Side-by-side comparison showing Minimums-Only vs. Avalanche vs. Snowball for the user's debts.
 */
data class MultiDebtComparison(
    val minimumOnlyTotalMonths: Int,
    val minimumOnlyDebtFreeDateMillis: Long,
    val minimumOnlyTotalInterest: Double,
    val avalancheResult: StrategyPayoffResult,
    val snowballResult: StrategyPayoffResult,
    val extraMonthlyPayment: Double
)

/**
 * Shows the "before vs. after" benefit of making a one-time [paymentAmount] toward a single debt.
 */
data class LumpSumPaymentImpact(
    val newBalance: Double,
    val extraOverMinimum: Double,
    val monthlyInterestReduction: Double,
    val monthsShavedVsMinimum: Int,
    val interestSavedVsMinimum: Double,
    val paysOffInFull: Boolean
)

/**
 * Pure financial math engine for single-loan payoff, amortization schedules, Snowball vs. Avalanche
 * simulations, and lump-sum payment estimators.
 */
object DebtCalculator {

    /**
     * Calculates the number of months required to pay off a debt with a fixed [monthlyPayment].
     *
     * Formula: `-ln(1 - (r * P) / A) / ln(1 + r)`
     * where `r = monthlyRate (annualApr / 12)`, `P = balance`, `A = monthlyPayment`.
     * Note: `annualApr` is expected as a decimal (e.g., `0.18` for 18% APR).
     */
    fun monthsToPayoff(balance: Double, annualApr: Double, monthlyPayment: Double): Double {
        if (balance <= 0.0) return 0.0
        if (monthlyPayment <= 0.0) return Double.MAX_VALUE

        val monthlyRate = annualApr / 12.0
        // At 0% APR, no interest accrues, so months = simple division.
        if (monthlyRate <= 0.0) {
            return balance / monthlyPayment
        }

        val monthlyInterest = balance * monthlyRate
        if (monthlyPayment <= monthlyInterest) {
            // Payment doesn't even cover monthly interest; balance will never be paid off
            return Double.MAX_VALUE
        }

        val numerator = -ln(1.0 - (monthlyRate * balance) / monthlyPayment)
        val denominator = ln(1.0 + monthlyRate)
        return numerator / denominator
    }

    /**
     * Calculates total interest paid over the life of a single debt.
     * Calls [monthsToPayoff] to find how many payments occur, then subtracts the original principal.
     */
    fun totalInterestPaid(balance: Double, annualApr: Double, monthlyPayment: Double): Double {
        val months = monthsToPayoff(balance, annualApr, monthlyPayment)
        if (months == Double.MAX_VALUE || months.isInfinite() || months.isNaN()) {
            return Double.MAX_VALUE
        }
        val totalPaid = months * monthlyPayment
        return (totalPaid - balance).coerceAtLeast(0.0)
    }

    /**
     * Calculates how many months earlier a single debt will be paid off when adding [extraPayment]
     * every month on top of [minPayment]. Calls [monthsToPayoff] twice and compares.
     */
    fun monthsSavedWithExtraPayment(
        balance: Double,
        annualApr: Double,
        minPayment: Double,
        extraPayment: Double
    ): Int {
        val baseMonths = monthsToPayoff(balance, annualApr, minPayment)
        if (baseMonths == Double.MAX_VALUE) return 0

        val acceleratedMonths = monthsToPayoff(balance, annualApr, minPayment + extraPayment)
        val saved = baseMonths.roundToInt() - acceleratedMonths.roundToInt()
        return saved.coerceAtLeast(0)
    }

    /**
     * Calculates total interest dollars saved by adding [extraPayment] monthly.
     * Calls [totalInterestPaid] for baseline vs. accelerated payments and subtracts.
     */
    fun interestSavedWithExtraPayment(
        balance: Double,
        annualApr: Double,
        minPayment: Double,
        extraPayment: Double
    ): Double {
        val baseInterest = totalInterestPaid(balance, annualApr, minPayment)
        if (baseInterest == Double.MAX_VALUE) return 0.0

        val acceleratedInterest = totalInterestPaid(balance, annualApr, minPayment + extraPayment)
        val saved = baseInterest - acceleratedInterest
        return saved.coerceAtLeast(0.0)
    }

    /**
     * Generates a month-by-month amortization schedule (up to `maxMonths = 600`, or 50 years)
     * showing each month's interest charge, principal reduction, and remaining balance.
     */
    fun amortizationSchedule(
        balance: Double,
        annualApr: Double,
        monthlyPayment: Double
    ): List<AmortizationRow> {
        val schedule = mutableListOf<AmortizationRow>()
        if (balance <= 0.0 || monthlyPayment <= 0.0) return schedule

        val monthlyRate = annualApr / 12.0
        var remaining = balance
        var month = 1
        val maxMonths = 600

        while (remaining > 0.001 && month <= maxMonths) {
            val interest = remaining * monthlyRate
            // On the final month, don't overpay past remaining balance + interest.
            val actualPayment = if (remaining + interest < monthlyPayment) remaining + interest else monthlyPayment
            val principal = (actualPayment - interest).coerceAtLeast(0.0)
            remaining = (remaining - principal).coerceAtLeast(0.0)

            schedule.add(
                AmortizationRow(
                    month = month,
                    payment = actualPayment,
                    principal = principal,
                    interest = interest,
                    remainingBalance = remaining
                )
            )

            if (principal <= 0.0) {
                // Payment doesn't cover interest, so stop to avoid an infinite loop
                break
            }
            month++
        }

        return schedule
    }

    /**
     * Estimates the calendar payoff timestamp in epoch milliseconds by adding [monthsToPayoff]
     * (and fractional days approximated at 30 days/month) to today's date.
     */
    fun payoffDateMillis(monthsToPayoff: Double): Long {
        if (monthsToPayoff == Double.MAX_VALUE || monthsToPayoff.isInfinite() || monthsToPayoff.isNaN()) {
            return Long.MAX_VALUE
        }
        val cal = Calendar.getInstance()
        val wholeMonths = monthsToPayoff.toInt()
        val remainingFraction = monthsToPayoff - wholeMonths
        val extraDays = (remainingFraction * 30.0).roundToInt()

        cal.add(Calendar.MONTH, wholeMonths)
        cal.add(Calendar.DAY_OF_MONTH, extraDays)
        return cal.timeInMillis
    }

    /**
     * Simulates payoff month-by-month across multiple [debts] using either:
     * - [PayoffStrategy.AVALANCHE]: throws all extra money at the highest-APR debt first
     * - [PayoffStrategy.SNOWBALL]: throws all extra money at the lowest-balance debt first
     *
     * HOW ROLLOVER ("SNOWBALLING") WORKS IN BOTH STRATEGIES:
     * Each month, every active debt gets its required minimum payment. Once a debt hits $0,
     * its old minimum payment is freed up starting next month and added ("rolled over") into the
     * extra payment pool attacking the next target debt!
     * Calls [payoffDateMillis] to stamp each debt-free milestone date.
     */
    fun simulateStrategy(
        debts: List<Debt>,
        extraMonthlyPayment: Double,
        strategy: PayoffStrategy
    ): StrategyPayoffResult {
        val activeDebts = debts.filter { it.currentBalance > 0.01 }
        if (activeDebts.isEmpty()) {
            return StrategyPayoffResult(
                strategy = strategy,
                totalMonths = 0,
                debtFreeDateMillis = System.currentTimeMillis(),
                totalInterestPaid = 0.0,
                totalInterestSavedVsMinimum = 0.0,
                milestones = emptyList()
            )
        }

        // Local mutable tracker for each debt during the month-by-month simulation.
        class SimDebt(
            val debt: Debt,
            var balance: Double,
            var totalInterestPaid: Double = 0.0,
            var isPaid: Boolean = false,
            var wasPaidAtStartOfMonth: Boolean = false
        )

        val simDebts = activeDebts.map { SimDebt(it, it.currentBalance) }
        val milestones = mutableListOf<DebtPayoffMilestone>()
        var month = 0
        val maxMonths = 600

        while (simDebts.any { !it.isPaid } && month < maxMonths) {
            month++

            // 1. Accumulate monthly interest on active balances
            for (d in simDebts) {
                if (!d.isPaid) {
                    val monthlyInterest = d.balance * (d.debt.apr / 12.0)
                    d.balance += monthlyInterest
                    d.totalInterestPaid += monthlyInterest
                }
            }

            // 2. Pay required minimums on active debts
            for (d in simDebts) {
                if (!d.isPaid) {
                    val minDue = d.debt.minimumPayment
                    val payment = minOf(d.balance, minDue)
                    d.balance -= payment
                    if (d.balance <= 0.001) {
                        d.balance = 0.0
                        d.isPaid = true
                        milestones.add(
                            DebtPayoffMilestone(
                                debtId = d.debt.id,
                                debtName = d.debt.name,
                                payoffMonth = month,
                                payoffDateMillis = payoffDateMillis(month.toDouble()),
                                totalInterestPaid = d.totalInterestPaid
                            )
                        )
                    }
                }
            }

            // 3. Pool available rollover money (extra budget + minimum payments freed in prior months)
            val freedMinimums = simDebts.filter { it.wasPaidAtStartOfMonth }.sumOf { it.debt.minimumPayment }
            var availableExtra = extraMonthlyPayment + freedMinimums

            // 4. Allocate rollover money according to strategy (re-picking the next target if one gets paid off mid-month)
            while (availableExtra > 0.001 && simDebts.any { !it.isPaid }) {
                val unpaid = simDebts.filter { !it.isPaid }
                val target = when (strategy) {
                    PayoffStrategy.AVALANCHE -> unpaid.maxWithOrNull(
                        compareBy<SimDebt> { it.debt.apr }.thenByDescending { it.balance }
                    )
                    PayoffStrategy.SNOWBALL -> unpaid.minWithOrNull(
                        compareBy<SimDebt> { it.balance }.thenByDescending { it.debt.apr }
                    )
                } ?: break

                val payment = minOf(target.balance, availableExtra)
                target.balance -= payment
                availableExtra -= payment

                if (target.balance <= 0.001) {
                    target.balance = 0.0
                    target.isPaid = true
                    milestones.add(
                        DebtPayoffMilestone(
                            debtId = target.debt.id,
                            debtName = target.debt.name,
                            payoffMonth = month,
                            payoffDateMillis = payoffDateMillis(month.toDouble()),
                            totalInterestPaid = target.totalInterestPaid
                        )
                    )
                }
            }

            // Update start-of-month flag so any debt finished this month frees its minimum next month
            for (d in simDebts) {
                if (d.isPaid) {
                    d.wasPaidAtStartOfMonth = true
                }
            }
        }

        val totalInterest = simDebts.sumOf { it.totalInterestPaid }
        val allPaid = simDebts.all { it.isPaid }
        val finalMonths = if (allPaid) month else -1

        return StrategyPayoffResult(
            strategy = strategy,
            totalMonths = finalMonths,
            debtFreeDateMillis = if (finalMonths >= 0) payoffDateMillis(finalMonths.toDouble()) else Long.MAX_VALUE,
            totalInterestPaid = totalInterest,
            totalInterestSavedVsMinimum = 0.0,
            milestones = milestones
        )
    }

    /**
     * Simulates payoff paying ONLY the minimum payment independently on each debt (no rollover, no extra).
     * Calls [monthsToPayoff], [totalInterestPaid], and [payoffDateMillis] for each active debt so we
     * have a baseline to measure how much interest Avalanche and Snowball save.
     */
    fun simulateMinimumsOnly(debts: List<Debt>): StrategyPayoffResult {
        val activeDebts = debts.filter { it.currentBalance > 0.01 }
        if (activeDebts.isEmpty()) {
            return StrategyPayoffResult(
                strategy = PayoffStrategy.AVALANCHE,
                totalMonths = 0,
                debtFreeDateMillis = System.currentTimeMillis(),
                totalInterestPaid = 0.0,
                totalInterestSavedVsMinimum = 0.0,
                milestones = emptyList()
            )
        }

        var maxMonths = 0
        var totalInterest = 0.0
        val milestones = mutableListOf<DebtPayoffMilestone>()

        for (d in activeDebts) {
            val months = monthsToPayoff(d.currentBalance, d.apr, d.minimumPayment)
            val interest = totalInterestPaid(d.currentBalance, d.apr, d.minimumPayment)
            if (months == Double.MAX_VALUE || months.isInfinite() || months.isNaN() || months > 600.0) {
                maxMonths = -1
                totalInterest += if (interest != Double.MAX_VALUE && !interest.isInfinite() && !interest.isNaN()) interest else d.currentBalance * 2.0
            } else {
                val mInt = months.roundToInt()
                if (maxMonths != -1 && mInt > maxMonths) {
                    maxMonths = mInt
                }
                totalInterest += interest
                milestones.add(
                    DebtPayoffMilestone(
                        debtId = d.id,
                        debtName = d.name,
                        payoffMonth = mInt,
                        payoffDateMillis = payoffDateMillis(months),
                        totalInterestPaid = interest
                    )
                )
            }
        }

        return StrategyPayoffResult(
            strategy = PayoffStrategy.AVALANCHE,
            totalMonths = maxMonths,
            debtFreeDateMillis = if (maxMonths >= 0) payoffDateMillis(maxMonths.toDouble()) else Long.MAX_VALUE,
            totalInterestPaid = totalInterest,
            totalInterestSavedVsMinimum = 0.0,
            milestones = milestones.sortedBy { it.payoffMonth }
        )
    }

    /**
     * Generates a side-by-side comparison of Minimums Only vs. Avalanche vs. Snowball.
     * Calls [simulateMinimumsOnly] and [simulateStrategy] for both strategies, then populates
     * `totalInterestSavedVsMinimum` on each result.
     */
    fun compareMultiDebtPayoff(debts: List<Debt>, extraMonthlyPayment: Double): MultiDebtComparison {
        val minResult = simulateMinimumsOnly(debts)
        val avalancheRaw = simulateStrategy(debts, extraMonthlyPayment, PayoffStrategy.AVALANCHE)
        val snowballRaw = simulateStrategy(debts, extraMonthlyPayment, PayoffStrategy.SNOWBALL)

        val avalancheSaved = (minResult.totalInterestPaid - avalancheRaw.totalInterestPaid).coerceAtLeast(0.0)
        val snowballSaved = (minResult.totalInterestPaid - snowballRaw.totalInterestPaid).coerceAtLeast(0.0)

        val avalancheResult = avalancheRaw.copy(totalInterestSavedVsMinimum = avalancheSaved)
        val snowballResult = snowballRaw.copy(totalInterestSavedVsMinimum = snowballSaved)

        return MultiDebtComparison(
            minimumOnlyTotalMonths = minResult.totalMonths,
            minimumOnlyDebtFreeDateMillis = minResult.debtFreeDateMillis,
            minimumOnlyTotalInterest = minResult.totalInterestPaid,
            avalancheResult = avalancheResult,
            snowballResult = snowballResult,
            extraMonthlyPayment = extraMonthlyPayment
        )
    }

    /**
     * Returns active debts sorted by target priority for the chosen [strategy]
     * (used by `ObligationInsightsCalculator` to rank debts 1, 2, 3...).
     */
    fun prioritizeActiveDebts(debts: List<Debt>, strategy: PayoffStrategy): List<Debt> {
        val active = debts.filter { it.currentBalance > 0.01 }
        return when (strategy) {
            PayoffStrategy.AVALANCHE -> active.sortedWith(
                compareByDescending<Debt> { it.apr }.thenByDescending { it.currentBalance }
            )
            PayoffStrategy.SNOWBALL -> active.sortedWith(
                compareBy<Debt> { it.currentBalance }.thenByDescending { it.apr }
            )
        }
    }

    /**
     * Estimates future interest and timeline savings when making a one-time [paymentAmount]
     * toward [balance], compared against paying only [minimumPayment].
     *
     * Calls [totalInterestPaid] and [monthsToPayoff] on the post-minimum balance vs. the
     * post-lump-sum balance to show exact months shaved and interest saved.
     */
    fun estimateLumpSumPaymentImpact(
        balance: Double,
        annualApr: Double,
        minimumPayment: Double,
        paymentAmount: Double
    ): LumpSumPaymentImpact {
        if (balance <= 0.0 || paymentAmount <= 0.0) {
            return LumpSumPaymentImpact(
                newBalance = balance.coerceAtLeast(0.0),
                extraOverMinimum = 0.0,
                monthlyInterestReduction = 0.0,
                monthsShavedVsMinimum = 0,
                interestSavedVsMinimum = 0.0,
                paysOffInFull = balance <= 0.0
            )
        }

        val clampedPayment = paymentAmount.coerceAtLeast(0.0)
        val newBalance = maxOf(0.0, balance - clampedPayment)
        val paysOffInFull = newBalance <= 0.01
        val balAfterMin = maxOf(0.0, balance - minimumPayment)
        val extraOverMin = maxOf(0.0, clampedPayment - minimumPayment)
        val monthlyRate = annualApr / 12.0
        val monthlyInterestReduction = minOf(balance, clampedPayment) * monthlyRate

        if (paysOffInFull) {
            val interestAtMin = if (balAfterMin <= 0.01) 0.0 else totalInterestPaid(balAfterMin, annualApr, minimumPayment)
            val monthsAtMin = if (balAfterMin <= 0.01) 0 else monthsToPayoff(balAfterMin, annualApr, minimumPayment).let {
                if (it == Double.MAX_VALUE) 0 else it.roundToInt()
            }
            val safeInterest = if (interestAtMin == Double.MAX_VALUE || interestAtMin.isInfinite() || interestAtMin.isNaN()) {
                0.0
            } else {
                interestAtMin
            }
            return LumpSumPaymentImpact(
                newBalance = 0.0,
                extraOverMinimum = extraOverMin,
                monthlyInterestReduction = monthlyInterestReduction,
                monthsShavedVsMinimum = monthsAtMin,
                interestSavedVsMinimum = safeInterest,
                paysOffInFull = true
            )
        }

        val minInterestRemaining = totalInterestPaid(balAfterMin, annualApr, minimumPayment)
        val postInterestRemaining = totalInterestPaid(newBalance, annualApr, minimumPayment)
        val interestSaved = if (
            minInterestRemaining != Double.MAX_VALUE &&
            postInterestRemaining != Double.MAX_VALUE &&
            !minInterestRemaining.isInfinite() &&
            !postInterestRemaining.isInfinite()
        ) {
            (minInterestRemaining - postInterestRemaining).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val minMonths = monthsToPayoff(balAfterMin, annualApr, minimumPayment)
        val postMonths = monthsToPayoff(newBalance, annualApr, minimumPayment)
        val monthsShaved = if (minMonths != Double.MAX_VALUE && postMonths != Double.MAX_VALUE) {
            (minMonths.roundToInt() - postMonths.roundToInt()).coerceAtLeast(0)
        } else {
            0
        }

        return LumpSumPaymentImpact(
            newBalance = newBalance,
            extraOverMinimum = extraOverMin,
            monthlyInterestReduction = monthlyInterestReduction,
            monthsShavedVsMinimum = monthsShaved,
            interestSavedVsMinimum = interestSaved,
            paysOffInFull = false
        )
    }
}
