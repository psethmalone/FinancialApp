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
 *    holiday hours, and flat holiday bonuses—or tap -1h / +1h / +5h buttons.
 * 5. Travel & Anticipated Payout (`PayPeriodTravelAndCombinedPayoutPanel`):
 *    Combines wages, holiday pay, travel per diem, and travel bonuses.
 * 6. Hours & Clock History (`PayPeriodHoursHistorySection`): Expandable list
 *    of past ended pay periods (showing individual shifts, holiday/sick PTO)
 *    with "Log Past" and "Edit Period Hours" buttons.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator.getActiveWorkPeriod(...)` to determine workweek
 *   boundaries and whether today is Week 1 or Week 2.
 * - Sends every button tap and typed hour edit up to `CashFlowScreen`, which
 *   forwards events (`AdvanceShiftPunch`, `AdjustWeek1Hours`,
 *   `SetWeekHoursDirect`, `SetWeekHolidayInputs`, `SavePreviousPayPeriodHours`)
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
    onPunchShift: () -> Unit = {},
    onResetActiveShift: () -> Unit = {},
    onEditShiftPunch: (TimePunchEntity?) -> Unit = {},
    onEditPaySchedule: (() -> Unit)? = null,
    shiftHistoryGroups: List<WorkPeriodShiftHistoryGroup> = emptyList(),
    onLogPastPeriodHours: (WorkPayPeriod?) -> Unit = {}
) {
    // Combine wage pay with travel per-diem/bonuses for gross and take-home totals.
    val combinedGrossPayout = wageEstimate.grossPay + travelCompensation.totalExtraIncome
    val combinedNetPayout = wageEstimate.effectiveTakeHomePay + travelCompensation.totalExtraIncome
    val today = LocalDate.now()
    // Ask `PaycheckCalculator` for the active work period dates so Week 1 / Week 2 labels match your employer's workweek.
    val workPeriod = remember(paycheckConfig, today) {
        PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, today)
    }
    val todayWeekNumber = remember(workPeriod, today) {
        workPeriod.weekNumberFor(today)
    }
    val periodFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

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
                                    if (wageEstimate.overtimeHours > 0.0 || wageEstimate.holidayHours > 0.0) {
                                        append(" (")
                                        val tags = mutableListOf<String>()
                                        if (wageEstimate.overtimeHours > 0.0) {
                                            tags.add("${String.format(Locale.US, "%.1f", wageEstimate.overtimeHours)}h OT")
                                        }
                                        if (wageEstimate.holidayHours > 0.0) {
                                            tags.add("${String.format(Locale.US, "%.1f", wageEstimate.holidayHours)}h Hol")
                                        }
                                        append(tags.joinToString(" + "))
                                        append(")")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currencyFormat.format(wageEstimate.estimatedNetPay),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Wages Gross: ${currencyFormat.format(wageEstimate.grossPay)} • Baseline: ${currencyFormat.format(baselineEstimate.estimatedNetPay)}",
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
                text = "Hours & Holiday Pay This Cycle (${String.format(Locale.US, "%.1f", wageEstimate.totalHours)}h total):",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            )

            val w1RangeLabel = "${workPeriod.week1Start.format(periodFmt)}–${workPeriod.week1InclusiveEnd.format(periodFmt)}"
            CashFlowHoursRow(
                label = "Week 1 ($w1RangeLabel)",
                hours = wageConfig.week1Hours,
                onDelta = onAdjustW1,
                standardThreshold = wageConfig.standardWeeklyHours,
                holidayHours = wageConfig.week1HolidayHours,
                holidayBonusAmount = wageConfig.week1HolidayBonusAmount,
                weeklyBreakdown = wageEstimate.week1Breakdown,
                currencyFormat = currencyFormat,
                isActiveWeek = todayWeekNumber == 1,
                onDirectWorkedHoursChange = { onSetWeekWorkedHours(1, it) },
                onHolidayInputsChange = { holHours, holBonus -> onSetWeekHolidayInputs(1, holHours, holBonus) }
            )

            if (paycheckConfig.frequency != PayFrequency.WEEKLY) {
                val w2RangeLabel = if (workPeriod.week2Start != null && workPeriod.week2InclusiveEnd != null) {
                    " (${workPeriod.week2Start.format(periodFmt)}–${workPeriod.week2InclusiveEnd!!.format(periodFmt)})"
                } else {
                    ""
                }
                CashFlowHoursRow(
                    label = "Week 2$w2RangeLabel",
                    hours = wageConfig.week2Hours,
                    onDelta = onAdjustW2,
                    standardThreshold = wageConfig.standardWeeklyHours,
                    holidayHours = wageConfig.week2HolidayHours,
                    holidayBonusAmount = wageConfig.week2HolidayBonusAmount,
                    weeklyBreakdown = wageEstimate.week2Breakdown,
                    currencyFormat = currencyFormat,
                    isActiveWeek = todayWeekNumber == 2,
                    onDirectWorkedHoursChange = { onSetWeekWorkedHours(2, it) },
                    onHolidayInputsChange = { holHours, holBonus -> onSetWeekHolidayInputs(2, holHours, holBonus) }
                )
            }

            // Active Pay Period Travel Compensation + Combined Anticipated Payout Subtotal
            PayPeriodTravelAndCombinedPayoutPanel(
                wageEstimate = wageEstimate,
                travelCompensation = travelCompensation,
                combinedGrossPayout = combinedGrossPayout,
                combinedNetPayout = combinedNetPayout,
                currencyFormat = currencyFormat
            )

            // Collapsible Time Clock & Past Pay Period Hours History
            PayPeriodHoursHistorySection(
                historyGroups = shiftHistoryGroups,
                paycheckConfig = paycheckConfig,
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
                        text = "Holiday hours add paid holiday earnings at ${currencyFormat.format(wageConfig.effectiveHolidayRate)}/hr without inflating your ${String.format(Locale.US, "%.0f", wageConfig.standardWeeklyHours)}h OT threshold.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

/**
 * Draws the 4-state Time Clock panel inside [CashFlowWageHoursCard].
 * Clicking the primary button steps through:
 *   CLOCKED_OUT ("Punch In") -> WORKING ("Start Lunch") -> ON_LUNCH ("End Lunch") -> POST_LUNCH ("Clock Out").
 * Also provides "Edit / Fix" to adjust timestamps/PTO and a trash/reset icon to clear an active shift.
 */
@Composable
private fun WorkShiftClockPanel(
    activeShift: TimePunchEntity?,
    latestShift: TimePunchEntity?,
    todayWorkedHours: Double,
    cycleWorkedHours: Double,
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
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = activePunchSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
 * Displays the itemized Anticipated Payout panel combining Regular + Overtime wages,
 * Holiday Pay, Travel Per Diem, and Travel Bonuses into Gross and Est. Take-Home totals.
 */
@Composable
private fun PayPeriodTravelAndCombinedPayoutPanel(
    wageEstimate: WageEstimate,
    travelCompensation: PayPeriodTravelCompensation,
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

            PayoutBreakdownLine("Regular + Overtime Wages", currencyFormat.format(wageEstimate.regularPay + wageEstimate.overtimePay))
            if (wageEstimate.holidayPay > 0.0 || wageEstimate.holidayHours > 0.0) {
                PayoutBreakdownLine(
                    "Holiday Pay (${String.format(Locale.US, "%.1f", wageEstimate.holidayHours)}h)",
                    currencyFormat.format(wageEstimate.holidayPay)
                )
            }
            PayoutBreakdownLine("Travel Per Diem", currencyFormat.format(travelCompensation.perDiemTotal))
            PayoutBreakdownLine("Travel Bonuses", currencyFormat.format(travelCompensation.bonusTotal))

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Combined Anticipated Payout",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = currencyFormat.format(combinedGrossPayout),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = ColorIncome
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Est. Take-Home + Travel Deposit",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = currencyFormat.format(combinedNetPayout),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Single label-and-amount line inside [PayPeriodTravelAndCombinedPayoutPanel].
 */
@Composable
private fun PayoutBreakdownLine(label: String, value: String) {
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
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Interactive editor row for one workweek (Week 1 or Week 2).
 * Supports quick -1h / +1h / +5h tap buttons as well as direct typing for
 * Worked Hours, Holiday Hours, and Flat Holiday Bonus ($), plus a live gross
 * pay summary at the bottom.
 */
@Composable
fun CashFlowHoursRow(
    label: String,
    hours: Double,
    onDelta: (Double) -> Unit,
    standardThreshold: Double = 40.0,
    holidayHours: Double = 0.0,
    holidayBonusAmount: Double = 0.0,
    weeklyBreakdown: WeeklyGrossBreakdown? = null,
    currencyFormat: NumberFormat = NumberFormat.getCurrencyInstance(Locale.US),
    isActiveWeek: Boolean = false,
    onDirectWorkedHoursChange: (Double) -> Unit = { onDelta(it - hours) },
    onHolidayInputsChange: (Double, Double) -> Unit = { _, _ -> }
) {
    // Keep a local text copy of worked hours so typing decimals like "42." feels smooth.
    var workedText by remember { mutableStateOf(formatHoursField(hours)) }
    // If hours change externally (e.g., from a Time Clock punch or +1h button), update the text box.
    LaunchedEffect(hours) {
        if (!workedText.endsWith(".") && workedText.toDoubleOrNull() != hours) {
            workedText = formatHoursField(hours)
        }
    }
    // Debounce: wait 350ms after the user stops typing before saving to `DebtsViewModel`.
    LaunchedEffect(workedText) {
        val parsed = workedText.toDoubleOrNull()?.takeIf { it >= 0.0 } ?: return@LaunchedEffect
        if (kotlin.math.abs(parsed - hours) > 0.0001) {
            delay(350L)
            onDirectWorkedHoursChange(parsed)
        }
    }

    var holidayHoursText by remember { mutableStateOf(formatHoursField(holidayHours)) }
    LaunchedEffect(holidayHours) {
        if (!holidayHoursText.endsWith(".") && holidayHoursText.toDoubleOrNull() != holidayHours) {
            holidayHoursText = formatHoursField(holidayHours)
        }
    }

    var holidayBonusText by remember { mutableStateOf(formatHoursField(holidayBonusAmount)) }
    LaunchedEffect(holidayBonusAmount) {
        if (!holidayBonusText.endsWith(".") && holidayBonusText.toDoubleOrNull() != holidayBonusAmount) {
            holidayBonusText = formatHoursField(holidayBonusAmount)
        }
    }

    // Debounce holiday hours & bonus text edits by 350ms before pushing to `DebtsViewModel`.
    LaunchedEffect(holidayHoursText, holidayBonusText) {
        val holH = if (holidayHoursText.isBlank()) 0.0 else holidayHoursText.toDoubleOrNull()
        val holB = if (holidayBonusText.isBlank()) 0.0 else holidayBonusText.toDoubleOrNull()
        if (holH != null && holH >= 0.0 && holB != null && holB >= 0.0) {
            if (kotlin.math.abs(holH - holidayHours) > 0.0001 || kotlin.math.abs(holB - holidayBonusAmount) > 0.0001) {
                delay(350L)
                onHolidayInputsChange(holH, holB)
            }
        }
    }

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
                            text = "$label: ${String.format(Locale.US, "%.1f", hours)} hrs",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f, fill = false)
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
                        if (overtimeHours > 0.0) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = ColorIncome.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "+${String.format(Locale.US, "%.1f", overtimeHours)}h OT",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = ColorIncome,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (holidayHours > 0.0) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "+${String.format(Locale.US, "%.1f", holidayHours)}h Hol",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = if (overtimeHours > 0.0) {
                            "${String.format(Locale.US, "%.0f", standardThreshold)}.0 regular + ${String.format(Locale.US, "%.1f", overtimeHours)} overtime"
                        } else {
                            "${String.format(Locale.US, "%.1f", hours)} regular"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { onDelta(-1.0) },
                        enabled = hours >= 1.0,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Decrease 1 hour", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = { onDelta(1.0) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.AddCircleOutline, contentDescription = "Increase 1 hour", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = { onDelta(5.0) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(2.dp)
                        ) {
                            Text(
                                text = "+5h",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = workedText,
                    onValueChange = { workedText = it },
                    label = { Text("Worked Hrs") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = holidayHoursText,
                    onValueChange = { holidayHoursText = it },
                    label = { Text("Holiday Hrs") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = holidayBonusText,
                    onValueChange = { holidayBonusText = it },
                    label = { Text("Hol Bonus ($)") },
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
                            if (weeklyBreakdown.totalHolidayPay > 0.0) {
                                append(" • Hol ${currencyFormat.format(weeklyBreakdown.totalHolidayPay)}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                            String.format(Locale.US, "%.2fh worked • %d entries", group.totalHours, group.shifts.size)
                                        } else {
                                            String.format(
                                                Locale.US,
                                                "W1 %.1fh • W2 %.1fh • Total %.2fh",
                                                group.week1Hours,
                                                group.week2Hours,
                                                group.totalHours
                                            )
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (group.totalHolidayHours > 0.0 || group.totalHolidayPay > 0.0 || group.totalSickHours > 0.0 || group.totalSickPay > 0.0) {
                                        val ptoParts = buildList {
                                            if (group.totalHolidayHours > 0.0 || group.totalHolidayPay > 0.0) {
                                                val hStr = if (group.totalHolidayHours > 0.0) String.format(Locale.US, "%.1fh ", group.totalHolidayHours) else ""
                                                add("Holiday $hStr(${currencyFormat.format(group.totalHolidayPay)})")
                                            }
                                            if (group.totalSickHours > 0.0 || group.totalSickPay > 0.0) {
                                                val sStr = if (group.totalSickHours > 0.0) String.format(Locale.US, "%.1fh ", group.totalSickHours) else ""
                                                add("Sick $sStr(${currencyFormat.format(group.totalSickPay)})")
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
                                        if (shift.sickHours > 0.0) add(String.format(Locale.US, "Sick %.1fh", shift.sickHours))
                                        if (shift.sickPayAmount > 0.0) add("Sick +${currencyFormat.format(shift.sickPayAmount)}")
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
