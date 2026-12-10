/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the app's compound-interest and "what-if" investment calculator. It answers
 * questions like: "If I invest $500 a month at 7% annual return, how much will I have in 10 years?"
 * or "If I had bought SPY instead of spending $100, what would it be worth today?"
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Keeping compound-growth formulas in a standalone Kotlin file keeps financial math clean,
 * testable, and independent of Jetpack Compose screen code.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by the Wealth / Investments ViewModel and Home `PROJECTED_VALUES` Bento module to
 *   generate 5-year / 10-year projections, growth chart points, and phantom investment comparisons.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Nothing typically needs changing here unless you want to customize projection math.
 * - LEAVE ALONE: `package`, `object InvestmentProjector`, and function names/signatures.
 */
package com.example.financehome.domain

import kotlin.math.pow

/**
 * Pure math helper for compound investment growth, monthly Dollar-Cost Averaging (DCA),
 * and stock percentage-gain calculations.
 */
object InvestmentProjector {

    /**
     * Future value of a one-time lump sum ([principal]) invested today at [annualRate]
     * (expressed as a decimal, e.g. `0.07` for 7%) after [years].
     *
     * Formula: FV = P * (1 + r)^t
     */
    fun futureValue(principal: Double, annualRate: Double, years: Int): Double {
        // Guard against non-positive principal or 0 years so we just return the starting amount.
        if (principal <= 0.0 || years <= 0) return principal
        return principal * (1.0 + annualRate).pow(years.toDouble())
    }

    /**
     * Future value of regular monthly contributions ([monthlyContrib]), known as Dollar-Cost Averaging (DCA),
     * growing at [annualRate] compounded monthly over [years].
     *
     * Formula: FV = PMT * [((1 + r/12)^(12*t) - 1) / (r/12)]
     */
    fun dcaFutureValue(monthlyContrib: Double, annualRate: Double, years: Int): Double {
        if (monthlyContrib <= 0.0 || years <= 0) return 0.0
        // Convert annual rate (e.g., 0.07) to a monthly rate (0.07 / 12).
        val monthlyRate = annualRate / 12.0
        val totalMonths = years * 12
        // If return rate is 0% (or negative), avoid dividing by zero by simply multiplying contributions * months.
        if (monthlyRate <= 0.0) return monthlyContrib * totalMonths

        return monthlyContrib * (((1.0 + monthlyRate).pow(totalMonths.toDouble()) - 1.0) / monthlyRate)
    }

    /**
     * Returns a list of `(year, futureValue)` points from year 0 up to [maxYears]
     * for drawing compound growth line charts.
     *
     * Calls [futureValue] for each year so the chart points always match the lump-sum formula.
     */
    fun growthCurve(principal: Double, annualRate: Double, maxYears: Int): List<Pair<Int, Double>> {
        val points = mutableListOf<Pair<Int, Double>>()
        for (year in 0..maxYears) {
            points.add(year to futureValue(principal, annualRate, year))
        }
        return points
    }

    /**
     * Calculates percentage gain or loss between [buyPrice] and [currentPrice]
     * (for example, returns `25.0` for a +25% gain).
     */
    fun percentageGain(buyPrice: Double, currentPrice: Double): Double {
        // Avoid dividing by zero if buyPrice is missing or 0.
        if (buyPrice <= 0.0) return 0.0
        return ((currentPrice - buyPrice) / buyPrice) * 100.0
    }

    /**
     * "Phantom portfolio" helper: calculates what [amount] dollars invested at [buyPrice]
     * would be worth today at [currentPrice].
     *
     * Formula: (amount / buyPrice) * currentPrice
     */
    fun phantomPortfolioValue(amount: Double, buyPrice: Double, currentPrice: Double): Double {
        if (buyPrice <= 0.0) return amount
        val shares = amount / buyPrice
        return shares * currentPrice
    }
}
