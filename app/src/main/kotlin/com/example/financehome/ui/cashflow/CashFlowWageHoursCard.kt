/**
 * ============================================================================
 * CashFlowWageHoursCard.kt — Time Clock, Wage Hours Editor & Shift History
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * This is the full control panel inside the "Paycheck, Hours & Time Clock"
 * bottom sheet. It brings together:
 * 1. Paycheck Summary: Shows either your verified actual bank deposit or your
 *    live estimated take-home pay (with overtime and holiday hours), plus a
 *    "Verify Payday" button to lock in what actually landed in your bank.
 * 2. 4-State Time Clock (`WorkShiftClockPanel`): Tracks your live shift
 *    step-by-step (Punch In -> Start Lunch -> End Lunch -> Clock Out), shows
 *    today's and the cycle's worked hours, and lets you fix or reset a shift.
 * 3. Work Period Alignment Banner: Shows the exact start/end dates of your
 *    work period and which week (Week 1 or Week 2) today's punches go into.
 * 4. Week 1 & Week 2 Hours Editors (`CashFlowHoursRow`): Type worked hours,
 *    sick/vacation hours, and holiday hours—or tap -1h / +1h / +5h buttons.
 *    Also shows live Hours, Overtime, Sick/Vac, and Holiday totals per week.
 * 5. Travel & Anticipated Payout (`PayPeriodTravelAndCombinedPayoutPanel`):
 *    Combines regular/overtime wages, sick/vacation pay, holiday pay, travel
 *    per diem, and travel bonuses.
 * 6. Hours & Clock History (`PayPeriodHoursHistorySection`): Expandable list
 *    of past ended pay periods (showing individual shifts, overtime, holiday,
 *    and sick/vacation PTO) with "Log Past" and "Edit Period Hours" buttons.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator.getActiveWorkPeriod(...)` to determine workweek
 *   boundaries and whether today is Week 1 or Week 2.
 * - Sends every button tap and typed hour edit up to `CashFlowScreen`, which
 *   forwards events (`AdvanceShiftPunch`, `AdjustWeek1Hours`,
 *   `SetWeekHoursDirect`, `SetWeekPtoInputs`, `SavePreviousPayPeriodHours`)
 *   to `DebtsViewModel` for saving and recalculation.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Card labels, button text ("Punch In", "Start Lunch", "End Lunch",
 *   "Clock Out", "Log Past"), colors (like `ShiftAmber`), and padding/spacing.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - The 350ms `LaunchedEffect` + `delay(350L)` debounce logic in
 *   `CashFlowHoursRow` (prevents jittery saves while you are still typing).
 * - `ShiftStatus` transitions and `PaycheckCalculator.getActiveWorkPeriod` calls.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import kotlinx.coroutines.delay
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PayPeriodTravelCompensation
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WageEstimate
import com.example.financehome.domain.WeeklyGrossBreakdown
import com.example.financehome.domain.WorkPayPeriod
import com.example.financehome.domain.WorkPeriodShiftHistoryGroup
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Warm amber highlight color used for the "Start Lunch" / "ON LUNCH" Time Clock state.
private val ShiftAmber = Color(0xFFF59E0B)

/**
 * Full Paycheck, Hours, 4-State Time Clock, Travel Payout, and Past-Period History card.
 *
 * Inputs:
 * - [wageConfig]: Saved hourly wage, multipliers, holiday rates, and Week 1/Week 2 hours.
 * - [wageEstimate], [baselineEstimate]: Live vs. baseline paycheck calculations from `DebtsViewModel`.
 * - [paycheckConfig]: Pay frequency and work period start anchor.
 * - [travelCompensation]: Travel per-diem and bonus earnings matching this pay period.
 * - [activeShift], [recentPunches]: Current open shift (if any) and recent clock entries.
 * - [shiftHistoryGroups]: Past ended pay periods grouped with their shifts and PTO.
 * - Callback parameters (`onEditWage`, `onAdjustW1`, `onPunchShift`, `onLogPastPeriodHours`, etc.)
 *   forward user actions to `DebtsViewModel` via `CashFlowScreen`.
 */
@Composable
fun CashFlowWageHoursCard(
    wageConfig: WageConfig,
    wageEstimate: WageEstimate,
    baselineEstimate: WageEstimate,
    paycheckConfig: PaycheckConfig,
    currencyFormat: NumberFormat,
    onEditWage: () -> Unit,
    onAdjustW1: (Double) -> Unit,
    onAdjustW2: (Double) -> Unit,
    onVerifyPayday: () -> Unit,
    onResetPeriod: () -> Unit,
    modifier: Modifier = Modifier,
    travelCompensation: PayPeriodTravelCompensation = PayPeriodTravelCompensation(),
    activeShift: TimePunchEntity? = null,
    recentPunches: List<TimePunchEntity> = emptyList(),
    todayWorkedHours: Double = 0.0,
    cycleWorkedHours: Double = 0.0,
    onSetWeekWorkedHours: (Int, Double) -> Unit = { week, hrs ->
        if (week == 1) onAdjustW1(hrs - wageConfig.week1Hours) else onAdjustW2(hrs - wageConfig.week2Hours)
    },
    onSetWeekHolidayInputs: (Int, Double, Double) -> Unit = { _, _, _ -> },
    onSetWeekPtoInputs: (Int, Double, Double) -> Unit = { week, holHrs, _ ->
        onSetWeekHolidayInputs(week, holHrs, 0.0)
    },
    onPunchShift: () -> Unit = {},
    onResetActiveShift: () -> Unit = {},
    onEditShiftPunch: (TimePunchEntity?) -> Unit = {},
    onEditPaySchedule: (() -> Unit)? = null,
    shiftHistoryGroups: List<WorkPeriodShiftHistoryGroup> = emptyList(),
    onLogPastPeriodHours: (WorkPayPeriod?) -> Unit = {},
    week1ClockedHours: Double = 0.0,
    week2ClockedHours: Double = 0.0,
    onFixWeekPunch: (Int, LocalDate) -> Unit = { _, _ -> onEditShiftPunch(activeShift ?: recentPunches.firstOrNull()) }
) {
    // Combine wage pay with travel pay: Per Diem is 100% tax-free, while Weekly Travel Bonuses are taxed at estimatedDeductionPercent.
    // When a verified bank deposit is locked in, travel is already inside verifiedNetPay and must not be added twice.
    val isVerifiedCheck = wageConfig.isPaycheckVerified &&
        wageConfig.verifiedNetPay != null &&
        wageConfig.verifiedNetPay > 0.0
    val combinedGrossPayout = wageEstimate.grossPay + travelCompensation.totalExtraIncome
    val bonusDeductions = travelCompensation.estimatedBonusDeductions(wageConfig.estimatedDeductionPercent)
    val totalTaxDeductions = wageEstimate.estimatedDeductions + bonusDeductions
    val netTravelExtra = travelCompensation.netTakeHomeExtra(wageConfig.estimatedDeductionPercent)
    val effectiveNetTravel = if (isVerifiedCheck) 0.0 else netTravelExtra
    val combinedNetPayout = wageEstimate.effectiveTakeHomePay + effectiveNetTravel
    val today = LocalDate.now()
    // Ask `PaycheckCalculator` for the active work period dates so Week 1 / Week 2 labels match your employer's workweek.
    val workPeriod = remember(paycheckConfig, today) {
        PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, today)
    }
    val todayWeekNumber = remember(workPeriod, today) {
        workPeriod.weekNumberFor(today)
    }
    val periodFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    // Regular & Overtime hours are driven strictly by actual clock stamps (`time_punches`),
    // while Sick/Vac and Holiday hours can be typed directly on each week card.
    val isWeeklySchedule = paycheckConfig.frequency == PayFrequency.WEEKLY
    val stdWeekly = maxOf(0.0, wageConfig.standardWeeklyHours)
    val week1OvertimeClocked = maxOf(0.0, week1ClockedHours - stdWeekly)
    val week2OvertimeClocked = if (isWeeklySchedule) 0.0 else maxOf(0.0, week2ClockedHours - stdWeekly)
    val displayCycleRegular = minOf(week1ClockedHours, stdWeekly) +
        if (isWeeklySchedule) 0.0 else minOf(week2ClockedHours, stdWeekly)
    val displayCycleOvertime = week1OvertimeClocked + week2OvertimeClocked
    val displayCycleSick = maxOf(
        wageEstimate.sickHours,
        wageConfig.week1SickHours + if (isWeeklySchedule) 0.0 else wageConfig.week2SickHours
    )
    val displayCycleHoliday = maxOf(
        wageEstimate.holidayHours,
        wageConfig.week1HolidayHours + if (isWeeklySchedule) 0.0 else wageConfig.week2HolidayHours
    )
    val week1RowBreakdown = remember(wageConfig, week1ClockedHours, paycheckConfig.frequency) {
        PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = week1ClockedHours,
            hourlyRate = wageConfig.hourlyWage,
            overtimeMultiplier = wageConfig.overtimeMultiplier,
            holidayHours = wageConfig.week1HolidayHours,
            holidayPayRate = wageConfig.effectiveHolidayRate,
            holidayBonusAmount = wageConfig.week1HolidayBonusAmount,
            overtimeThresholdHours = stdWeekly,
            sickHours = wageConfig.week1SickHours,
            sickPayRate = wageConfig.hourlyWage
        )
    }
    val week2RowBreakdown = remember(wageConfig, week2ClockedHours, paycheckConfig.frequency) {
        if (isWeeklySchedule) null
        else PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = week2ClockedHours,
            hourlyRate = wageConfig.hourlyWage,
            overtimeMultiplier = wageConfig.overtimeMultiplier,
            holidayHours = wageConfig.week2HolidayHours,
            holidayPayRate = wageConfig.effectiveHolidayRate,
            holidayBonusAmount = wageConfig.week2HolidayBonusAmount,
            overtimeThresholdHours = stdWeekly,
            sickHours = wageConfig.week2SickHours,
            sickPayRate = wageConfig.hourlyWage
        )
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Work,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Hours & Paycheck Estimator",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${currencyFormat.format(wageConfig.hourlyWage)}/hr • ${String.format(Locale.US, "%.1f", wageConfig.overtimeMultiplier)}x OT • Holiday ${currencyFormat.format(wageConfig.effectiveHolidayRate)}/hr",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onEditWage) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit Wage Settings",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Toggle between the green "Payday Verified" locked banner and the live "Estimated Take-Home Pay" banner.
            if (wageConfig.isPaycheckVerified) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ColorIncome.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = ColorIncome,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Payday Verified",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = ColorIncome
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Actual Deposit: ${currencyFormat.format(wageConfig.verifiedNetPay ?: wageEstimate.estimatedNetPay)}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Current pay cycle verified.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onResetPeriod,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Next Cycle", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = buildString {
                                    append("Estimated Take-Home Pay")
                                    val tags = buildList {
                                        if (wageEstimate.overtimeHours > 0.0) {
                                            add("${String.format(Locale.US, "%.1f", wageEstimate.overtimeHours)}h OT")
                                        }
                                        if (wageEstimate.sickHours > 0.0) {
                                            add("${String.format(Locale.US, "%.1f", wageEstimate.sickHours)}h Sick/Vac")
                                        }
                                        if (wageEstimate.holidayHours > 0.0) {
                                            add("${String.format(Locale.US, "%.1f", wageEstimate.holidayHours)}h Hol")
                                        }
                                    }
                                    if (tags.isNotEmpty()) {
                                        append(" (${tags.joinToString(" + ")})")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (netTravelExtra > 0.01) {
                                    currencyFormat.format(combinedNetPayout)
                                } else {
                                    currencyFormat.format(wageEstimate.estimatedNetPay)
                                },
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (netTravelExtra > 0.01) {
                                    "Wages: ${currencyFormat.format(wageEstimate.estimatedNetPay)} • Travel: +${currencyFormat.format(netTravelExtra)} (Per Diem tax-free)"
                                } else {
                                    "Wages Gross: ${currencyFormat.format(wageEstimate.grossPay)} • Baseline: ${currencyFormat.format(baselineEstimate.estimatedNetPay)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Button(
                            onClick = onVerifyPayday,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Verify Payday", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Work Time Clock & Shift Controls
            WorkShiftClockPanel(
                activeShift = activeShift,
                latestShift = recentPunches.firstOrNull(),
                todayWorkedHours = todayWorkedHours,
                cycleWorkedHours = cycleWorkedHours,
                regularHours = displayCycleRegular,
                overtimeHours = displayCycleOvertime,
                sickHours = displayCycleSick,
                holidayHours = displayCycleHoliday,
                onPunchShift = onPunchShift,
                onResetActiveShift = onResetActiveShift,
                onEditShift = { onEditShiftPunch(activeShift ?: recentPunches.firstOrNull()) }
            )

            Surface(
                onClick = { onEditPaySchedule?.invoke() },
                enabled = onEditPaySchedule != null,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Work Period: ${workPeriod.startDate.format(periodFmt)} – ${workPeriod.inclusiveEndDate.format(periodFmt)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when (todayWeekNumber) {
                                1 -> "Clock punches today apply to Week 1"
                                2 -> "Clock punches today apply to Week 2"
                                else -> "Outside current work period"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (onEditPaySchedule != null) {
                        Text(
                            text = "Align Dates →",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Text(
                text = "Weekly Time Tracker (${String.format(Locale.US, "%.2f", cycleWorkedHours)}h clocked):",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            )

            val w1RangeLabel = "${workPeriod.week1Start.format(periodFmt)}–${workPeriod.week1InclusiveEnd.format(periodFmt)}"
            CashFlowHoursRow(
                label = "Week 1 ($w1RangeLabel)",
                hours = week1ClockedHours,
                onDelta = onAdjustW1,
                standardThreshold = wageConfig.standardWeeklyHours,
                holidayHours = wageConfig.week1HolidayHours,
                sickHours = wageConfig.week1SickHours,
                weeklyBreakdown = week1RowBreakdown,
                currencyFormat = currencyFormat,
                isActiveWeek = todayWeekNumber == 1,
                onFixPunch = { onFixWeekPunch(1, minOf(today, workPeriod.week1InclusiveEnd)) },
                onPtoInputsChange = { holHours, sickHrs -> onSetWeekPtoInputs(1, holHours, sickHrs) }
            )

            if (paycheckConfig.frequency != PayFrequency.WEEKLY) {
                val w2RangeLabel = if (workPeriod.week2Start != null && workPeriod.week2InclusiveEnd != null) {
                    " (${workPeriod.week2Start.format(periodFmt)}–${workPeriod.week2InclusiveEnd!!.format(periodFmt)})"
                } else {
                    ""
                }
                val w2DefaultDate = workPeriod.week2Start?.let { w2Start ->
                    val w2End = workPeriod.week2InclusiveEnd ?: w2Start
                    if (today.isBefore(w2Start)) w2Start else minOf(today, w2End)
                } ?: today
                CashFlowHoursRow(
                    label = "Week 2$w2RangeLabel",
                    hours = week2ClockedHours,
                    onDelta = onAdjustW2,
                    standardThreshold = wageConfig.standardWeeklyHours,
                    holidayHours = wageConfig.week2HolidayHours,
                    sickHours = wageConfig.week2SickHours,
                    weeklyBreakdown = week2RowBreakdown ?: wageEstimate.week2Breakdown,
                    currencyFormat = currencyFormat,
                    isActiveWeek = todayWeekNumber == 2,
                    onFixPunch = { onFixWeekPunch(2, w2DefaultDate) },
                    onPtoInputsChange = { holHours, sickHrs -> onSetWeekPtoInputs(2, holHours, sickHrs) }
                )
            }

            // Active Pay Period Travel Compensation + Combined Anticipated Payout Subtotal
            PayPeriodTravelAndCombinedPayoutPanel(
                wageConfig = wageConfig,
                wageEstimate = wageEstimate,
                travelCompensation = travelCompensation,
                totalTaxDeductions = totalTaxDeductions,
                combinedGrossPayout = combinedGrossPayout,
                combinedNetPayout = combinedNetPayout,
                currencyFormat = currencyFormat
            )

            // Collapsible Time Clock & Past Pay Period Hours History
            PayPeriodHoursHistorySection(
                historyGroups = shiftHistoryGroups,
                paycheckConfig = paycheckConfig,
                standardWeeklyHours = wageConfig.standardWeeklyHours,
                currencyFormat = currencyFormat,
                onLogPastPeriodHours = onLogPastPeriodHours,
                onEditShiftPunch = onEditShiftPunch
            )

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Regular & Overtime hours (${String.format(Locale.US, "%.0f", wageConfig.standardWeeklyHours)}h/wk threshold) track automatically from your Time Clock punches. Use Fix Punch to add a missed shift or correct an error, and enter Sick/Vacation (${currencyFormat.format(wageConfig.hourlyWage)}/hr) or Holiday (${currencyFormat.format(wageConfig.effectiveHolidayRate)}/hr) hours below.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

/**
 * Shared 4-column tabular breakdown strip displaying Regular, Overtime, Sick/Vac, and Holiday hours
 * cleanly on both the Clock Punch panel and each Weekly Time Tracker row.
 */
@Composable
private fun HoursBreakdownMetricsStrip(
    hoursText: String,
    overtimeHours: Double,
    sickHours: Double,
    holidayHours: Double,
    overtimeText: String = String.format(Locale.US, "%.2fh", overtimeHours),
    sickText: String = String.format(Locale.US, "%.1fh", sickHours),
    holidayText: String = String.format(Locale.US, "%.1fh", holidayHours),
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                Triple("Regular", hoursText, MaterialTheme.colorScheme.onSurface),
                Triple("Overtime", overtimeText, if (overtimeHours > 0.0) ColorIncome else MaterialTheme.colorScheme.onSurface),
                Triple("Sick/Vac", sickText, if (sickHours > 0.0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface),
                Triple("Holiday", holidayText, if (holidayHours > 0.0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            ).forEachIndexed { index, (metricLabel, metricValue, metricColor) ->
                val isOvertimeHighlight = index == 1 && overtimeHours > 0.0
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(6.dp),
                    color = if (isOvertimeHighlight) ColorIncome.copy(alpha = 0.14f) else Color.Transparent
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = metricLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (isOvertimeHighlight) ColorIncome else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = metricValue,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = metricColor,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

/**
 * Draws the 4-state Time Clock panel inside [CashFlowWageHoursCard].
 * Clicking the primary button steps through:
 *   CLOCKED_OUT ("Punch In") -> WORKING ("Start Lunch") -> ON_LUNCH ("End Lunch") -> POST_LUNCH ("Clock Out").
 * Displays a 4-column Regular / Overtime / Sick/Vac / Holiday readout plus "Edit / Fix" and Reset Shift.
 */
@Composable
private fun WorkShiftClockPanel(
    activeShift: TimePunchEntity?,
    latestShift: TimePunchEntity?,
    todayWorkedHours: Double,
    cycleWorkedHours: Double,
    regularHours: Double = cycleWorkedHours,
    overtimeHours: Double = 0.0,
    sickHours: Double = 0.0,
    holidayHours: Double = 0.0,
    onPunchShift: () -> Unit,
    onResetActiveShift: () -> Unit,
    onEditShift: () -> Unit
) {
    val status = ShiftStatus.fromString(activeShift?.status)
    var showResetShiftConfirm by remember { mutableStateOf(false) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.US) }
    fun fmtTs(millis: Long?): String = millis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt)
    } ?: "--"

    val (buttonLabel, buttonColor, badgeColor) = when (status) {
        ShiftStatus.CLOCKED_OUT -> Triple("Punch In", ColorIncome, MaterialTheme.colorScheme.outline)
        ShiftStatus.WORKING -> Triple("Start Lunch", ShiftAmber, ColorIncome)
        ShiftStatus.ON_LUNCH -> Triple("End Lunch", ColorIncome, ShiftAmber)
        ShiftStatus.POST_LUNCH -> Triple("Clock Out", MaterialTheme.colorScheme.error, ColorIncome)
    }

    val activePunchSummary = when (status) {
        ShiftStatus.CLOCKED_OUT ->
            latestShift?.clockOutTime?.let { "Last out: ${fmtTs(it)}" } ?: "Not clocked in"
        ShiftStatus.WORKING -> "In: ${fmtTs(activeShift?.clockInTime)}"
        ShiftStatus.ON_LUNCH -> "In: ${fmtTs(activeShift?.clockInTime)} • Lunch: ${fmtTs(activeShift?.lunchOutTime)}"
        ShiftStatus.POST_LUNCH -> "In: ${fmtTs(activeShift?.clockInTime)} • Back: ${fmtTs(activeShift?.lunchInTime)}"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = buttonColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Time Clock",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = status.displayLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = String.format(Locale.US, "Today %.2fh • Cycle %.2fh", todayWorkedHours, cycleWorkedHours),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = activePunchSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HoursBreakdownMetricsStrip(
                hoursText = String.format(Locale.US, "%.2fh", regularHours),
                overtimeHours = overtimeHours,
                sickHours = sickHours,
                holidayHours = holidayHours,
                overtimeText = String.format(Locale.US, "%.2fh", overtimeHours)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPunchShift,
                    colors = ButtonDefaults.buttonColors(containerColor = buttonColor),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(buttonLabel, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
                OutlinedButton(
                    onClick = onEditShift,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit / Fix", style = MaterialTheme.typography.labelSmall)
                }
                if (activeShift != null) {
                    IconButton(
                        onClick = { showResetShiftConfirm = true },
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Reset active shift",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }

    // Confirmation dialog before discarding an active, in-progress time-clock shift.
    if (showResetShiftConfirm) {
        AlertDialog(
            onDismissRequest = { showResetShiftConfirm = false },
            title = { Text("Reset Active Shift?") },
            text = {
                Text("Discard your current in-progress time clock shift? This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetShiftConfirm = false
                        onResetActiveShift()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Reset Shift")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetShiftConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Displays the itemized Anticipated Payout panel combining Regular Wages, Overtime Wages,
 * Sick/Vacation Pay, Holiday Pay, Travel Per Diem, and Travel Bonuses into Gross and
 * Est. Take-Home totals.
 */
@Composable
private fun PayPeriodTravelAndCombinedPayoutPanel(
    wageConfig: WageConfig,
    wageEstimate: WageEstimate,
    travelCompensation: PayPeriodTravelCompensation,
    totalTaxDeductions: Double,
    combinedGrossPayout: Double,
    combinedNetPayout: Double,
    currencyFormat: NumberFormat
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.FlightTakeoff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Travel & Anticipated Payout",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                if (travelCompensation.matchedWeeksCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ColorIncome.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "${travelCompensation.activeDaysOut}d out • ${travelCompensation.matchedWeeksCount} wk",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ColorIncome,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            PayoutBreakdownLine(
                "Regular Wages (${String.format(Locale.US, "%.1f", wageEstimate.regularHours)}h)",
                currencyFormat.format(wageEstimate.regularPay)
            )
            if (wageEstimate.overtimePay > 0.0 || wageEstimate.overtimeHours > 0.0) {
                PayoutBreakdownLine(
                    "Overtime Wages (${String.format(Locale.US, "%.1f", wageEstimate.overtimeHours)}h)",
                    currencyFormat.format(wageEstimate.overtimePay)
                )
            }
            if (wageEstimate.sickPay > 0.0 || wageEstimate.sickHours > 0.0) {
                PayoutBreakdownLine(
                    "Sick / Vacation Pay (${String.format(Locale.US, "%.1f", wageEstimate.sickHours)}h)",
                    currencyFormat.format(wageEstimate.sickPay)
                )
            }
            if (wageEstimate.holidayPay > 0.0 || wageEstimate.holidayHours > 0.0) {
                PayoutBreakdownLine(
                    "Holiday Pay (${String.format(Locale.US, "%.1f", wageEstimate.holidayHours)}h)",
                    currencyFormat.format(wageEstimate.holidayPay)
                )
            }
            PayoutBreakdownLine(
                label = "Travel Bonuses (Taxable)",
                value = currencyFormat.format(travelCompensation.bonusTotal)
            )
            if (wageConfig.estimatedDeductionPercent > 0.0 && !wageEstimate.isVerified) {
                val pctLabel = String.format(Locale.US, "%.1f", wageConfig.estimatedDeductionPercent)
                    .removeSuffix(".0")
                PayoutBreakdownLine(
                    label = "Est. Taxes & Deductions ($pctLabel%)",
                    value = "-${currencyFormat.format(totalTaxDeductions)}",
                    valueColor = ColorExpense
                )
            }
            PayoutBreakdownLine(
                label = "Travel Per Diem (Tax-Free)",
                value = currencyFormat.format(travelCompensation.perDiemTotal),
                valueColor = if (travelCompensation.perDiemTotal > 0.0) ColorIncome else MaterialTheme.colorScheme.onSurface
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Combined Gross Payout",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = currencyFormat.format(combinedGrossPayout),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (wageEstimate.isVerified) {
                        "Verified Bank Deposit"
                    } else {
                        "Est. Take-Home + Travel Deposit"
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = currencyFormat.format(combinedNetPayout),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = ColorIncome
                )
            }
        }
    }
}

/**
 * Single label-and-amount line inside [PayPeriodTravelAndCombinedPayoutPanel].
 */
@Composable
private fun PayoutBreakdownLine(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor
        )
    }
}

/**
 * Read-only weekly worked/overtime tracker + editable Sick/Vacation & Holiday PTO row
 * for one workweek (Week 1 or Week 2).
 *
 * Worked Regular & Overtime hours come automatically from your clock stamps (`time_punches`);
 * tapping "Fix Punch" lets you add a missed punch or fix an error in [CashFlowEditShiftDialog].
 * Sick/Vacation Hours and Holiday Hours can be typed directly for either week.
 */
@Composable
fun CashFlowHoursRow(
    label: String,
    hours: Double,
    onDelta: (Double) -> Unit,
    standardThreshold: Double = 40.0,
    holidayHours: Double = 0.0,
    sickHours: Double = 0.0,
    weeklyBreakdown: WeeklyGrossBreakdown? = null,
    currencyFormat: NumberFormat = NumberFormat.getCurrencyInstance(Locale.US),
    isActiveWeek: Boolean = false,
    onFixPunch: () -> Unit = {},
    onDirectWorkedHoursChange: (Double) -> Unit = { onDelta(it - hours) },
    onPtoInputsChange: (Double, Double) -> Unit = { _, _ -> }
) {
    var holidayHoursText by remember { mutableStateOf(formatHoursField(holidayHours)) }
    LaunchedEffect(holidayHours) {
        if (!holidayHoursText.endsWith(".") && holidayHoursText.toDoubleOrNull() != holidayHours) {
            holidayHoursText = formatHoursField(holidayHours)
        }
    }

    var sickHoursText by remember { mutableStateOf(formatHoursField(sickHours)) }
    LaunchedEffect(sickHours) {
        if (!sickHoursText.endsWith(".") && sickHoursText.toDoubleOrNull() != sickHours) {
            sickHoursText = formatHoursField(sickHours)
        }
    }

    // Debounce holiday and sick/vacation hours text edits by 350ms before pushing to `DebtsViewModel`.
    LaunchedEffect(holidayHoursText, sickHoursText) {
        val holH = if (holidayHoursText.isBlank()) 0.0 else holidayHoursText.toDoubleOrNull()
        val sickH = if (sickHoursText.isBlank()) 0.0 else sickHoursText.toDoubleOrNull()
        if (holH != null && holH >= 0.0 && sickH != null && sickH >= 0.0) {
            if (kotlin.math.abs(holH - holidayHours) > 0.0001 || kotlin.math.abs(sickH - sickHours) > 0.0001) {
                delay(350L)
                onPtoInputsChange(holH, sickH)
            }
        }
    }

    val regularHours = minOf(hours, standardThreshold)
    val overtimeHours = maxOf(0.0, hours - standardThreshold)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isActiveWeek) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "Now",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = when {
                            overtimeHours > 0.0 -> String.format(
                                Locale.US,
                                "%.2fh clocked (%.2fh reg + %.2fh OT)",
                                hours,
                                regularHours,
                                overtimeHours
                            )
                            hours > 0.0 -> String.format(Locale.US, "%.2fh clocked from punches", hours)
                            else -> "No clock punches logged yet"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (overtimeHours > 0.0) ColorIncome else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TextButton(
                    onClick = onFixPunch,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Fix Punch", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
                }
            }

            HoursBreakdownMetricsStrip(
                hoursText = String.format(Locale.US, "%.2fh", regularHours),
                overtimeHours = overtimeHours,
                sickHours = sickHours,
                holidayHours = holidayHours,
                overtimeText = String.format(Locale.US, "%.2fh", overtimeHours)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = sickHoursText,
                    onValueChange = { sickHoursText = it },
                    label = { Text("Sick/Vac Hrs", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = holidayHoursText,
                    onValueChange = { holidayHoursText = it },
                    label = { Text("Holiday Hrs", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            if (weeklyBreakdown != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            append("Reg ${currencyFormat.format(weeklyBreakdown.regularPay)}")
                            if (weeklyBreakdown.overtimePay > 0.0) {
                                append(" • OT ${currencyFormat.format(weeklyBreakdown.overtimePay)}")
                            }
                            if (weeklyBreakdown.totalSickPay > 0.0) {
                                append(" • Sick/Vac ${currencyFormat.format(weeklyBreakdown.totalSickPay)}")
                            }
                            if (weeklyBreakdown.totalHolidayPay > 0.0) {
                                append(" • Hol ${currencyFormat.format(weeklyBreakdown.totalHolidayPay)}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Gross ${currencyFormat.format(weeklyBreakdown.totalGrossPay)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ColorIncome
                    )
                }
            }
        }
    }
}

/**
 * Formats an hours/dollar number cleanly: shows 1 decimal place for whole numbers (e.g. "40.0")
 * or 2 decimal places when fractional (e.g. "38.75").
 */
private fun formatHoursField(value: Double): String =
    if (value == value.toLong().toDouble()) {
        String.format(Locale.US, "%.1f", value)
    } else {
        String.format(Locale.US, "%.2f", value)
    }

/**
 * Collapsible list of past ended pay periods showing total worked hours, holiday/sick PTO,
 * estimated gross pay, and individual shifts. Includes "Log Past" to backfill an older period
 * and "Edit Period Hours" inside each expanded period.
 *
 * Why it calls [PaycheckCalculator.getActiveWorkPeriod]:
 * When the user taps "Edit Period Hours" on an expanded history group, this reconstructs the
 * exact [WorkPayPeriod] date boundaries for that historical start date so the edit dialog
 * opens pre-selected on that exact period.
 */
@Composable
private fun PayPeriodHoursHistorySection(
    historyGroups: List<WorkPeriodShiftHistoryGroup>,
    paycheckConfig: PaycheckConfig,
    standardWeeklyHours: Double = 40.0,
    currencyFormat: NumberFormat,
    onLogPastPeriodHours: (WorkPayPeriod?) -> Unit,
    onEditShiftPunch: (TimePunchEntity?) -> Unit
) {
    val expandedPeriods = remember { mutableStateMapOf<Long, Boolean>() }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.US) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Hours & Clock History (${historyGroups.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                FilledTonalButton(
                    onClick = { onLogPastPeriodHours(null) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Log Past", style = MaterialTheme.typography.labelSmall)
                }
            }

            if (historyGroups.isEmpty()) {
                Text(
                    text = "Completed pay periods move here automatically when a new pay period begins. Use \"Log Past\" to enter hours for an earlier pay period.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                historyGroups.forEach { group ->
                    val isExpanded = expandedPeriods[group.periodStartEpochDay] ?: false
                    val periodOvertime = maxOf(0.0, group.week1Hours - standardWeeklyHours) +
                        if (group.isWeeklySchedule) 0.0 else maxOf(0.0, group.week2Hours - standardWeeklyHours)
                    Card(
                        onClick = { expandedPeriods[group.periodStartEpochDay] = !isExpanded },
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = group.periodLabel,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = if (group.isWeeklySchedule) {
                                            buildString {
                                                append(String.format(Locale.US, "%.2fh worked", group.totalHours))
                                                if (periodOvertime > 0.0) {
                                                    append(String.format(Locale.US, " (%.1fh OT)", periodOvertime))
                                                }
                                                append(" • ${group.shifts.size} entries")
                                            }
                                        } else {
                                            buildString {
                                                append(
                                                    String.format(
                                                        Locale.US,
                                                        "W1 %.1fh • W2 %.1fh • Total %.2fh",
                                                        group.week1Hours,
                                                        group.week2Hours,
                                                        group.totalHours
                                                    )
                                                )
                                                if (periodOvertime > 0.0) {
                                                    append(String.format(Locale.US, " (%.1fh OT)", periodOvertime))
                                                }
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (periodOvertime > 0.0 || group.totalHolidayHours > 0.0 || group.totalHolidayPay > 0.0 || group.totalSickHours > 0.0 || group.totalSickPay > 0.0) {
                                        val ptoParts = buildList {
                                            if (periodOvertime > 0.0) {
                                                add(String.format(Locale.US, "OT %.1fh", periodOvertime))
                                            }
                                            if (group.totalSickHours > 0.0 || group.totalSickPay > 0.0) {
                                                val sStr = if (group.totalSickHours > 0.0) String.format(Locale.US, "%.1fh ", group.totalSickHours) else ""
                                                add("Sick/Vac $sStr(${currencyFormat.format(group.totalSickPay)})")
                                            }
                                            if (group.totalHolidayHours > 0.0 || group.totalHolidayPay > 0.0) {
                                                val hStr = if (group.totalHolidayHours > 0.0) String.format(Locale.US, "%.1fh ", group.totalHolidayHours) else ""
                                                add("Holiday $hStr(${currencyFormat.format(group.totalHolidayPay)})")
                                            }
                                        }
                                        Text(
                                            text = ptoParts.joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = currencyFormat.format(group.estimatedGrossPay),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = ColorIncome
                                    )
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (isExpanded) "Collapse period" else "Expand period",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (isExpanded) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                group.shifts.forEach { shift ->
                                    val shiftDate = LocalDate.ofEpochDay(shift.shiftDateEpochDay)
                                    val hrs = shift.netWorkedMillis / 3_600_000.0
                                    val extraPayTags = buildList {
                                        if (shift.holidayHours > 0.0) add(String.format(Locale.US, "Hol %.1fh", shift.holidayHours))
                                        if (shift.holidayPayAmount > 0.0) add("Hol +${currencyFormat.format(shift.holidayPayAmount)}")
                                        if (shift.sickHours > 0.0) add(String.format(Locale.US, "Sick/Vac %.1fh", shift.sickHours))
                                        if (shift.sickPayAmount > 0.0) add("Sick/Vac +${currencyFormat.format(shift.sickPayAmount)}")
                                    }
                                    val baseSpan = if (shift.clockInTime != null && shift.clockOutTime != null) {
                                        val inStr = Instant.ofEpochMilli(shift.clockInTime).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt)
                                        val outStr = Instant.ofEpochMilli(shift.clockOutTime).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt)
                                        "$inStr – $outStr"
                                    } else {
                                        shift.notes ?: "Manual / PTO Entry"
                                    }
                                    val spanText = if (extraPayTags.isNotEmpty()) {
                                        "$baseSpan • ${extraPayTags.joinToString(" • ")}"
                                    } else {
                                        baseSpan
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                            Text(
                                                text = shiftDate.format(dateFmt),
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                            Text(
                                                text = shift.notes?.takeIf { it.isNotBlank() && it != baseSpan }?.let { "$spanText • $it" } ?: spanText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            val rightSummary = when {
                                                hrs > 0.0 -> String.format(Locale.US, "%.2fh", hrs)
                                                shift.holidayHours + shift.sickHours > 0.0 -> String.format(Locale.US, "%.2fh PTO", shift.holidayHours + shift.sickHours)
                                                else -> currencyFormat.format(shift.holidayPayAmount + shift.sickPayAmount)
                                            }
                                            Text(
                                                text = rightSummary,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                            )
                                            IconButton(
                                                onClick = { onEditShiftPunch(shift) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Default.Edit, contentDescription = "Edit shift", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    val periodForGroup = remember(group.periodStartEpochDay, paycheckConfig) {
                                        PaycheckCalculator.getActiveWorkPeriod(
                                            paycheckConfig,
                                            LocalDate.ofEpochDay(group.periodStartEpochDay)
                                        )
                                    }
                                    TextButton(
                                        onClick = { onLogPastPeriodHours(periodForGroup) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Edit Period Hours", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
