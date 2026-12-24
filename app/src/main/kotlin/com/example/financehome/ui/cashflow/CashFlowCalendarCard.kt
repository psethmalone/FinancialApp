/**
 * ============================================================================
 * CashFlowCalendarCard.kt — Interactive Payday, Bills & Debts Calendar
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * This file draws the monthly calendar card on the Cash Flow tab. On each
 * day square you can see colored dots for Paydays (green), Bills (amber), and
 * Debt due dates (red), plus a green ring when a bank notification or
 * transaction automatically matched and paid a bill ("Auto-Paid").
 * - Next to the month title ("May 2026") sits a clickable number pill showing
 *   how many months are left until your next "bonus" month (a 3-Paycheck month
 *   for biweekly schedules, or a 5-Paycheck month for weekly schedules). Tapping
 *   that pill opens an info popup explaining the countdown and letting you jump
 *   straight to that bonus month.
 * - Tapping any day highlights it and shows the bills, debts, and expected
 *   payday deposit for that date underneath, where you can tap a row to mark
 *   it paid/unpaid.
 * - At the bottom is an "Upcoming Paychecks" strip; tapping any paycheck opens
 *   `ForwardPaycheckScheduleSheet` listing the bills assigned to that check.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator.getPayDatesForMonth(...)` to highlight paydays on
 *   the calendar grid, and `PaycheckCalculator.calculateThreePaycheckCountdown(...)`
 *   to compute the clickable months-left countdown pill.
 * - Sends taps on bills, debts, and upcoming obligations (`onToggleBillPaid`,
 *   `onToggleDebtPaid`, `onToggleObligationPaid`) up to `CashFlowScreen` ->
 *   `DebtsViewModel` so payment status is saved to phone storage.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Legend labels ("Payday", "Bills", "Debts", "Auto-Paid"), popup copy,
 *   day-circle sizes (`36.dp`), dot sizes (`4.dp`), and card corner shapes.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - Grid offset math (`firstDayOfWeek`, `totalCells`) that aligns days of the
 *   month under S M T W T F S.
 * - `occurrenceMap` lookup keys (`bill.id to dayEpoch`) and `PaycheckCalculator`
 *   method calls.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.data.model.isBillPaidForDate
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PayPeriodSchedule
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WageEstimate
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import com.example.financehome.ui.theme.financeColors
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Interactive monthly Cash Flow calendar card with:
 * 1. Month `<` / `>` switcher and a clickable months-left bonus paycheck countdown pill.
 * 2. 7-column calendar grid showing Payday, Bill, Debt, and Auto-Paid indicators.
 * 3. Selected-day agenda listing bills, debts, and estimated payday deposit.
 * 4. Upcoming paychecks strip that opens [ForwardPaycheckScheduleSheet].
 *
 * Inputs:
 * - [bills], [debts], [occurrences]: Saved bills, debts, and individual bill-date
 *   occurrence records (used to check manual paid toggles and auto-matched bank payments).
 * - [paycheckConfig]: Supplies the anchor payday and pay frequency.
 * - [breakdown], [safeToSpendStatus], [wageEstimate]: Pre-computed paycheck figures.
 * - [onToggleBillPaid], [onToggleDebtPaid], [onToggleObligationPaid]: Callbacks
 *   forwarded to `DebtsViewModel` when you tap an obligation to mark it paid.
 */
@Composable
fun CashFlowCalendarCard(
    bills: List<Bill>,
    debts: List<Debt>,
    occurrences: List<BillOccurrenceEntity> = emptyList(),
    paycheckConfig: PaycheckConfig,
    breakdown: PaycheckBreakdown,
    safeToSpendStatus: SafeToSpendStatus,
    wageEstimate: WageEstimate?,
    currencyFormat: NumberFormat,
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit,
    onToggleObligationPaid: (UpcomingObligationItem) -> Unit,
    modifier: Modifier = Modifier,
    wageConfig: WageConfig = WageConfig(),
    timePunches: List<TimePunchEntity> = emptyList(),
    travelWeeks: List<TravelWeekEntity> = emptyList(),
    travelPayConfig: TravelPayConfig = TravelPayConfig()
) {
    // Tracks which month is currently visible, which day number is tapped (saved across rotations),
    // and which upcoming paycheck sheet (if any) is open.
    var displayedMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDay by rememberSaveable { mutableStateOf<Int?>(LocalDate.now().dayOfMonth) }
    var selectedSchedulePeriodIdx by remember { mutableStateOf<Int?>(null) }

    // Index occurrences by (billId, dueDateEpochDay) for fast lookup while drawing each day cell.
    val occurrenceMap = remember(occurrences) {
        occurrences.associateBy { it.billId to it.dueDateEpochDay }
    }
    val anchorDate = remember(paycheckConfig.anchorPayDateEpochDay) {
        LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
    }
    val today = LocalDate.now()
    val monthHeaderFormatter = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US) }
    val dayDetailFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    // Ask `PaycheckCalculator` which day numbers in `displayedMonth` are paydays (keeping nominal dates
    // so tapping any payday computes that exact paycheck using the unified calculator).
    val payDateEntries = remember(displayedMonth, anchorDate, paycheckConfig.frequency) {
        PaycheckCalculator.getPayDateEntriesForMonth(
            year = displayedMonth.year,
            month = displayedMonth.monthValue,
            anchorPayDate = anchorDate,
            frequency = paycheckConfig.frequency
        )
    }
    val payDays = remember(payDateEntries) {
        payDateEntries.map { it.second.dayOfMonth }
    }
    val effectivePayDayToNominal = remember(payDateEntries) {
        payDateEntries.associate { (nominal, effective) -> effective.dayOfMonth to nominal }
    }
    // Group all recurring bills by the day-of-month they fall on in `displayedMonth`.
    val billDays = remember(bills, displayedMonth) {
        val map = mutableMapOf<Int, MutableList<Bill>>()
        for (bill in bills) {
            val dueDates = bill.getDueDatesInMonth(displayedMonth.year, displayedMonth.monthValue)
            for (d in dueDates) {
                map.getOrPut(d.dayOfMonth) { mutableListOf() }.add(bill)
            }
        }
        map
    }
    // Group active debts (with positive balance and minimum payment) by their due day.
    val debtDays = remember(debts, displayedMonth) {
        val daysInMonth = displayedMonth.lengthOfMonth()
        debts.filter { it.currentBalance > 0.0 && it.minimumPayment > 0.0 }
            .groupBy { minOf(it.dueDayOfMonth.coerceIn(1, 31), daysInMonth) }
    }
    // Ask `PaycheckCalculator` how many months remain until the next 3-paycheck (or 5-paycheck) month.
    val threeCheckCountdown = remember(anchorDate, paycheckConfig.frequency) {
        PaycheckCalculator.calculateThreePaycheckCountdown(anchorDate, paycheckConfig.frequency)
    }
    // Controls whether the countdown explanation popup is open.
    var showThreeCheckInfoDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Previous month button (40dp min touch target) resets day selection cleanly.
                IconButton(
                    onClick = {
                        val prev = displayedMonth.minusMonths(1)
                        displayedMonth = prev
                        selectedDay = if (prev == YearMonth.now()) LocalDate.now().dayOfMonth else null
                    },
                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Text(
                        text = displayedMonth.format(monthHeaderFormatter),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Clickable countdown pill showing months remaining until the next 3-paycheck (or 5-paycheck) month.
                    if (threeCheckCountdown != null) {
                        val isActiveOrTarget = threeCheckCountdown.isCurrentMonth || displayedMonth == threeCheckCountdown.targetYearMonth
                        val pillBg = if (isActiveOrTarget) ColorIncome.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer
                        val pillFg = if (isActiveOrTarget) ColorIncome else MaterialTheme.colorScheme.onPrimaryContainer
                        val checkTypeLabel = if (paycheckConfig.frequency == PayFrequency.WEEKLY) "5-Paycheck" else "3-Paycheck"
                        Surface(
                            onClick = { showThreeCheckInfoDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            color = pillBg,
                            border = BorderStroke(1.dp, pillFg.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .sizeIn(minWidth = 36.dp, minHeight = 28.dp)
                                .semantics {
                                    contentDescription = "${threeCheckCountdown.monthsRemaining} months until $checkTypeLabel month"
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${threeCheckCountdown.monthsRemaining}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = pillFg
                                )
                            }
                        }
                    }
                    // Compact "Today" pill shown whenever browsing a past or future month.
                    if (displayedMonth != YearMonth.now()) {
                        Surface(
                            onClick = {
                                displayedMonth = YearMonth.now()
                                selectedDay = LocalDate.now().dayOfMonth
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Today",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                // Next month button (40dp min touch target) resets day selection cleanly.
                IconButton(
                    onClick = {
                        val next = displayedMonth.plusMonths(1)
                        displayedMonth = next
                        selectedDay = if (next == YearMonth.now()) LocalDate.now().dayOfMonth else null
                    },
                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Next Month")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CalendarLegendDot("Payday", ColorIncome)
                CalendarLegendDot("Bills", ColorWarning)
                CalendarLegendDot("Debts", ColorExpense)
                CalendarLegendDot("Auto-Paid", ColorIncome.copy(alpha = 0.7f), isRing = true)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                listOf("S", "M", "T", "W", "T", "F", "S").forEach { dayLabel ->
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.width(36.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Calculate which weekday column (0=Sunday .. 6=Saturday) the 1st of the month lands on,
            // and how many total grid cells (full weeks x 7 days) we need to draw.
            val firstDayOfWeek = displayedMonth.atDay(1).dayOfWeek.value % 7
            val daysInMonth = displayedMonth.lengthOfMonth()
            val totalCells = ((firstDayOfWeek + daysInMonth + 6) / 7) * 7

            // Draw each calendar week as a `Row` of 7 day cells.
            for (week in 0 until (totalCells / 7)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    for (dayOfWeek in 0..6) {
                        val dayNumber = (week * 7 + dayOfWeek) - firstDayOfWeek + 1
                        if (dayNumber in 1..daysInMonth) {
                            val dayDate = displayedMonth.atDay(dayNumber)
                            val dayEpoch = dayDate.toEpochDay()
                            val isPayday = payDays.contains(dayNumber)
                            val thisDayBills = billDays[dayNumber] ?: emptyList()
                            val thisDayDebts = debtDays[dayNumber] ?: emptyList()
                            val hasBills = thisDayBills.isNotEmpty()
                            val hasDebts = thisDayDebts.isNotEmpty()
                            val isAllBillsPaid = hasBills && thisDayBills.all { bill ->
                                occurrenceMap[bill.id to dayEpoch]?.isPaid ?: bill.isPaidForDate(dayDate, today)
                            }
                            val hasAutoMatchedPaid = thisDayBills.any { bill ->
                                val occ = occurrenceMap[bill.id to dayEpoch]
                                occ?.isPaid == true && occ.matchedTransactionId != null
                            }
                            val isAllDebtsPaid = hasDebts && thisDayDebts.all { it.isPaidForDate(dayDate, today) }
                            val isAllObligationsPaid = (hasBills || hasDebts) && (!hasBills || isAllBillsPaid) && (!hasDebts || isAllDebtsPaid)
                            val isSelected = selectedDay == dayNumber
                            val isToday = displayedMonth == YearMonth.now() && dayNumber == today.dayOfMonth

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            isToday -> MaterialTheme.colorScheme.primaryContainer
                                            isAllObligationsPaid -> ColorIncome.copy(alpha = 0.20f)
                                            hasAutoMatchedPaid -> ColorIncome.copy(alpha = 0.10f)
                                            else -> androidx.compose.ui.graphics.Color.Transparent
                                        }
                                    )
                                    .then(
                                        if (hasAutoMatchedPaid && !isSelected) {
                                            Modifier.border(1.5.dp, ColorIncome, CircleShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { selectedDay = dayNumber },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "$dayNumber",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (isSelected || isToday || isPayday || isAllObligationsPaid) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                                isToday -> MaterialTheme.colorScheme.primary
                                                isAllObligationsPaid -> ColorIncome
                                                else -> MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (isPayday) {
                                            Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(if (isSelected) MaterialTheme.colorScheme.onPrimary else ColorIncome))
                                        }
                                        if (hasBills) {
                                            Box(
                                                modifier = Modifier.size(4.dp).clip(CircleShape).background(
                                                    if (isSelected) MaterialTheme.colorScheme.onPrimary else if (isAllBillsPaid) ColorIncome else ColorWarning
                                                )
                                            )
                                        }
                                        if (hasDebts) {
                                            Box(
                                                modifier = Modifier.size(4.dp).clip(CircleShape).background(
                                                    if (isSelected) MaterialTheme.colorScheme.onPrimary else if (isAllDebtsPaid) ColorIncome else ColorExpense
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.size(36.dp))
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Selected-day agenda section below the divider: shows payday deposit + all bills/debts due that day.
            selectedDay?.let { day ->
                val clampedDay = day.coerceIn(1, displayedMonth.lengthOfMonth())
                val isPayday = payDays.contains(clampedDay)
                val dayDate = displayedMonth.atDay(clampedDay)
                val dayBills = billDays[clampedDay] ?: emptyList()
                val dayDebts = debtDays[clampedDay] ?: emptyList()
                val totalDue = dayBills.sumOf { it.amount } + dayDebts.sumOf { it.minimumPayment }

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = dayDate.format(dayDetailFormatter),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        if (totalDue > 0.0) {
                            Text(
                                text = "Total Due: ${currencyFormat.format(totalDue)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = ColorExpense
                            )
                        }
                    }

                    if (isPayday) {
                        val nominalForDay = effectivePayDayToNominal[clampedDay] ?: dayDate
                        val dayPayEstimate = remember(
                            nominalForDay,
                            dayDate,
                            paycheckConfig,
                            wageConfig,
                            timePunches,
                            travelWeeks,
                            travelPayConfig,
                            today
                        ) {
                            PaycheckCalculator.estimatePaycheckForPayDate(
                                nominalPayDate = nominalForDay,
                                effectivePayDate = dayDate,
                                paycheckConfig = paycheckConfig,
                                wageConfig = wageConfig,
                                timePunches = timePunches,
                                travelWeeks = travelWeeks,
                                travelPayConfig = travelPayConfig,
                                currentDate = today
                            )
                        }
                        val depositAmountText = currencyFormat.format(dayPayEstimate.totalExpectedDeposit)
                        val travelSuffix = if (dayPayEstimate.netTravelExtra > 0.01) {
                            " (incl. ${currencyFormat.format(dayPayEstimate.netTravelExtra)} travel)"
                        } else ""
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ColorIncome.copy(alpha = 0.15f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.MonetizationOn, contentDescription = null, tint = ColorIncome, modifier = Modifier.size(20.dp))
                                Column {
                                    Text(
                                        if (dayPayEstimate.isVerified) "Verified Paycheck Deposit" else "Payday Estimated Deposit",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = ColorIncome
                                    )
                                    Text(
                                        "$depositAmountText$travelSuffix (${paycheckConfig.frequency.displayName})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (dayBills.isEmpty() && dayDebts.isEmpty() && !isPayday) {
                        Text(
                            text = "No bills or debt payments scheduled for this date.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }

                    dayBills.forEach { bill ->
                        val occ = occurrenceMap[bill.id to dayDate.toEpochDay()]
                        val isPaid = occ?.isPaid ?: bill.isPaidForDate(dayDate, LocalDate.now())
                        val isAutoMatched = isPaid && occ?.matchedTransactionId != null
                        CalendarDayObligationRow(
                            title = bill.name,
                            subtitle = "Bill • ${bill.category}",
                            amount = bill.amount,
                            isPaid = isPaid,
                            isAutoMatched = isAutoMatched,
                            currencyFormat = currencyFormat,
                            onClick = { onToggleBillPaid(bill, dayDate) }
                        )
                    }

                    dayDebts.forEach { debt ->
                        val isPaid = debt.isPaidForDate(dayDate, LocalDate.now())
                        CalendarDayObligationRow(
                            title = debt.name,
                            subtitle = "Debt Min • ${debt.type.name.replace('_', ' ').lowercase()}",
                            amount = debt.minimumPayment,
                            isPaid = isPaid,
                            currencyFormat = currencyFormat,
                            onClick = { onToggleDebtPaid(debt, dayDate) }
                        )
                    }
                }
            }

            // Collapsible Upcoming Paychecks strip -> Keeps Calendar calm, expands on tap
            if (breakdown.upcomingPayPeriods.size > 1) {
                var showUpcomingStrip by rememberSaveable { mutableStateOf(false) }
                val nextDateFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showUpcomingStrip = !showUpcomingStrip }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Upcoming ${breakdown.upcomingPayPeriods.size} Paychecks",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Next ${breakdown.currentPayDate.format(nextDateFmt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (showUpcomingStrip) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (showUpcomingStrip) "Collapse upcoming paychecks" else "Expand upcoming paychecks",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (showUpcomingStrip) {
                    ForwardPaycheckStrip(
                        breakdown = breakdown,
                        safeToSpendStatus = safeToSpendStatus,
                        currencyFormat = currencyFormat,
                        onSelectPeriod = { selectedSchedulePeriodIdx = it }
                    )
                }
            }
        }
    }

    // Bottom sheet showing the full list of bills/debts for whichever upcoming paycheck was tapped.
    val activePeriod = breakdown.upcomingPayPeriods.find { it.periodIndex == selectedSchedulePeriodIdx }
    if (activePeriod != null) {
        ForwardPaycheckScheduleSheet(
            period = activePeriod,
            occurrences = occurrences,
            currencyFormat = currencyFormat,
            onToggleObligationPaid = onToggleObligationPaid,
            onDismiss = { selectedSchedulePeriodIdx = null }
        )
    }

    // Info popup opened by tapping the months-left countdown pill next to the month title.
    if (showThreeCheckInfoDialog && threeCheckCountdown != null) {
        val checkTypeLabel = if (paycheckConfig.frequency == PayFrequency.WEEKLY) "5-Paycheck" else "3-Paycheck"
        val monthsLeft = threeCheckCountdown.monthsRemaining
        val titleText = when {
            threeCheckCountdown.isCurrentMonth -> "$checkTypeLabel Month Active!"
            monthsLeft == 1L -> "1 Month Left"
            else -> "$monthsLeft Months Left"
        }
        AlertDialog(
            onDismissRequest = { showThreeCheckInfoDialog = false },
            icon = {
                Icon(
                    imageVector = if (threeCheckCountdown.isCurrentMonth) Icons.Default.Celebration else Icons.Default.Event,
                    contentDescription = null,
                    tint = if (threeCheckCountdown.isCurrentMonth) ColorIncome else MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(titleText, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = buildString {
                        if (threeCheckCountdown.isCurrentMonth) {
                            append("This month (${threeCheckCountdown.formattedMonth}) is a $checkTypeLabel bonus month!")
                        } else {
                            append(
                                "This number shows how many months are left until your next ${checkTypeLabel.lowercase()} month " +
                                    "(${threeCheckCountdown.formattedMonth}, in ${threeCheckCountdown.daysRemaining} days)."
                            )
                        }
                        append("\n\nScheduled paydays: ${threeCheckCountdown.payDates.joinToString(", ")}")
                        append("\n\nYour extra paycheck that month has no regular monthly bills assigned.")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                if (displayedMonth != threeCheckCountdown.targetYearMonth) {
                    TextButton(onClick = {
                        displayedMonth = threeCheckCountdown.targetYearMonth
                        selectedDay = threeCheckCountdown.payDates.firstOrNull()
                        showThreeCheckInfoDialog = false
                    }) {
                        Text("Jump to ${threeCheckCountdown.formattedMonth}")
                    }
                }
            },
            dismissButton = {
                Button(onClick = { showThreeCheckInfoDialog = false }) {
                    Text("Got it")
                }
            }
        )
    }
}

/**
 * Draws one legend item (colored circle or outline ring + short text) above the calendar grid.
 */
@Composable
private fun CalendarLegendDot(
    label: String,
    color: androidx.compose.ui.graphics.Color,
    isRing: Boolean = false
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .then(
                    if (isRing) {
                        Modifier.border(1.5.dp, ColorIncome, CircleShape)
                    } else {
                        Modifier.background(color)
                    }
                )
        )
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * Draws one tappable bill or debt row inside the selected-day detail section.
 * Shows a check circle, optional PAID / AUTO-MATCHED badges, and strikes through when paid.
 */
@Composable
private fun CalendarDayObligationRow(
    title: String,
    subtitle: String,
    amount: Double,
    isPaid: Boolean,
    isAutoMatched: Boolean = false,
    currencyFormat: NumberFormat,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (isPaid) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isPaid) ColorIncome else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (isPaid) TextDecoration.LineThrough else TextDecoration.None
                        )
                    )
                    if (isPaid) {
                        Surface(color = ColorIncome.copy(alpha = 0.15f), shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = "PAID",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = ColorIncome,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (isAutoMatched) {
                        Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = "AUTO-MATCHED",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
        Text(
            text = currencyFormat.format(amount),
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Bold,
                textDecoration = if (isPaid) TextDecoration.LineThrough else TextDecoration.None
            ),
            color = if (isPaid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Horizontal row of upcoming paycheck tiles ("Next", "Pay #2", "Pay #3") at the bottom
 * of [CashFlowCalendarCard]. Tapping any tile opens [ForwardPaycheckScheduleSheet].
 */
@Composable
private fun ForwardPaycheckStrip(
    breakdown: PaycheckBreakdown,
    safeToSpendStatus: SafeToSpendStatus,
    currencyFormat: NumberFormat,
    onSelectPeriod: (Int) -> Unit
) {
    val dtf = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val semColors = MaterialTheme.financeColors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Upcoming Paychecks (Tap for Bills Sheet)",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
        )
        // Horizontally scrollable strip so 3+ upcoming paycheck tiles never squish text on narrow screens.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            breakdown.upcomingPayPeriods.forEach { period ->
                val hasDeficit = period.unfundedDeficit < -0.001 || period.safeToSpend <= 0.001
                val displaySafe = if (hasDeficit) 0.0 else {
                    if (period.isCurrentPeriod) {
                        minOf(safeToSpendStatus.remainingSafeToSpend, period.safeToSpend).coerceAtLeast(0.0)
                    } else period.safeToSpend.coerceAtLeast(0.0)
                }
                val safeColor = when {
                    period.unfundedDeficit < -0.001 -> semColors.expense
                    displaySafe > 0.001 -> semColors.income
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (period.isCurrentPeriod) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .widthIn(min = 114.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectPeriod(period.periodIndex) }
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (period.isCurrentPeriod) "Next" else "Pay #${period.periodIndex}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (period.isCurrentPeriod) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = period.payDate.format(dtf),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${currencyFormat.format(period.totalObligations)} due",
                            style = MaterialTheme.typography.labelSmall,
                            color = semColors.expense,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${currencyFormat.format(displaySafe)} safe",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = safeColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${period.obligations.size} bills ›",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Modal bottom sheet listing every bill and debt scheduled within a single upcoming
 * pay period. Only the current/next period allows toggling items paid directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardPaycheckScheduleSheet(
    period: PayPeriodSchedule,
    occurrences: List<BillOccurrenceEntity>,
    currencyFormat: NumberFormat,
    onToggleObligationPaid: (UpcomingObligationItem) -> Unit,
    onDismiss: () -> Unit
) {
    val dtf = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (period.isCurrentPeriod) "Pay #1 (Upcoming) Obligations" else "Pay #${period.periodIndex} Obligations",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${period.payDate.format(dtf)} – ${period.nextPayDate.format(dtf)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = currencyFormat.format(period.totalObligations),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = ColorExpense
                )
            }

            if (!period.deficitNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = period.deficitNote,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            HorizontalDivider()

            if (period.obligations.isEmpty()) {
                Text(
                    text = "No bills or debts due in this pay window! All take-home pay goes straight to your cushion.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                period.obligations.forEach { item ->
                    val isItemPaid = item.isPaid ||
                        (item.type == ObligationType.BILL && occurrences.any {
                            it.billId == item.id && it.dueDateEpochDay == item.dueDate.toEpochDay() && it.isPaid
                        }) ||
                        (item.type == ObligationType.DEBT && item.originalDebt?.isPaidForDate(item.dueDate, LocalDate.now()) == true)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = period.isCurrentPeriod) { onToggleObligationPaid(item) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (item.type == ObligationType.BILL) "📄" else "💳", fontSize = 16.sp)
                                Column {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            textDecoration = if (isItemPaid) TextDecoration.LineThrough else null
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Due ${item.dueDate.format(dtf)}" + if (item.subtitle.isNotBlank()) " • ${item.subtitle}" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isItemPaid) {
                                    Surface(shape = RoundedCornerShape(4.dp), color = ColorIncome.copy(alpha = 0.15f)) {
                                        Text(
                                            text = "PAID",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = ColorIncome,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = currencyFormat.format(item.amount),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    textAlign = TextAlign.End
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
