/**
 * ============================================================================
 * CashFlowDialogs.kt — Popup Editors for Pay Schedule, Wages, Shifts & Past Periods
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * This file holds the five popup dialogs opened from the Cash Flow tab:
 * 1. `CashFlowEditPaycheckDialog`: Configures how often you get paid (weekly,
 *    biweekly, etc.), your baseline take-home pay, an anchor payday date, and
 *    when your employer's workweek starts (e.g., Sun-Sat or Mon-Sun) if your
 *    paycheck arrives a few days after the work period closes.
 * 2. `CashFlowEditWageDialog`: Sets your hourly pay, overtime multiplier (like
 *    1.5x), holiday pay rate/multiplier, tax/deduction %, baseline weekly hours,
 *    and current-period hours.
 * 3. `CashFlowEditShiftDialog`: Lets you log a new Time Clock shift or fix a
 *    mistake on a recent shift (Clock In, Lunch Out, Lunch In, Clock Out,
 *    Holiday Hrs, Sick Hrs, or Quick Total Hrs), or delete a shift.
 * 4. `CashFlowVerifyPaydayDialog`: Confirms the exact dollar amount that landed
 *    in your bank account on payday and locks it into the planner.
 * 5. `CashFlowLogPastPeriodHoursDialog`: Lets you enter or update worked hours,
 *    holiday hours/pay, and sick hours/pay for any older ended pay period
 *    without disturbing your current active pay cycle.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator` to preview work-period date ranges and estimate
 *   weekly gross pay for past periods.
 * - Calls `WageCalculator.previousWorkPeriods(...)` to build the list of the
 *   last 24 ended pay periods.
 * - Calls `TravelCalculator.formatPeriodRangeLabel(...)` to format period date
 *   ranges consistently with the Travel tab.
 * - Sends `onSave` / `onConfirm` / `onDelete` results back to `CashFlowScreen`,
 *   which sends the matching event to `DebtsViewModel` to save to phone storage.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Dialog titles, helper explanations, field labels, placeholders (like
 *   "1800.00", "25.00", "40.0"), and padding/spacing.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - Timestamp millisecond math (including overnight wrap-around `.plusDays(1)`),
 *   validation checks (`isValid`, `canSave`, `allValid`), and `PaycheckCalculator`
 *   / `WageCalculator` calls.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WorkPayPeriod
import com.example.financehome.domain.WorkPeriodShiftHistoryGroup
import com.example.financehome.ui.onboarding.PaydayDatePickerDialog
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Popup dialog for configuring Pay Frequency, Baseline Take-Home Pay, Anchor Payday,
 * and Work Pay Period start alignment (Matches Payday, Sun-Sat, Mon-Sun, or Custom).
 *
 * Why it calls [PaycheckCalculator]:
 * - `suggestWorkPeriodStart(...)` finds the closest Saturday/Sunday-aligned work
 *   period start date just before your anchor payday so you can tap a 1-tap preset chip.
 * - `getActiveWorkPeriod(...)` builds a live preview ("Period: ... Week 1 ... Week 2 ...")
 *   right inside the dialog before you tap Save.
 */
@Composable
fun CashFlowEditPaycheckDialog(
    currentConfig: PaycheckConfig,
    onDismiss: () -> Unit,
    onSave: (PaycheckConfig) -> Unit
) {
    // Temporary form state copied from `currentConfig` so Cancel discards unsaved edits.
    var selectedFrequency by remember { mutableStateOf(currentConfig.frequency) }
    var takeHomeText by remember { mutableStateOf(currentConfig.typicalTakeHomePay.toString()) }
    var anchorPayDate by remember { mutableStateOf(LocalDate.ofEpochDay(currentConfig.anchorPayDateEpochDay)) }
    var anchorWorkPeriodStartEpochDay by remember { mutableStateOf(currentConfig.anchorWorkPeriodStartEpochDay) }
    var showPaydayPicker by remember { mutableStateOf(false) }
    var showWorkPeriodPicker by remember { mutableStateOf(false) }
    val shortFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    // Ask `PaycheckCalculator` for Sun-Sat and Mon-Sun work period start presets near the anchor payday.
    val sunSatStart = remember(anchorPayDate, selectedFrequency) {
        PaycheckCalculator.suggestWorkPeriodStart(anchorPayDate, selectedFrequency, DayOfWeek.SATURDAY)
    }
    val monSunStart = remember(anchorPayDate, selectedFrequency) {
        PaycheckCalculator.suggestWorkPeriodStart(anchorPayDate, selectedFrequency, DayOfWeek.SUNDAY)
    }
    // Build a temporary PaycheckConfig from the unsaved form fields to preview the active work period.
    val previewConfig = PaycheckConfig(
        frequency = selectedFrequency,
        typicalTakeHomePay = currentConfig.typicalTakeHomePay,
        anchorPayDateEpochDay = anchorPayDate.toEpochDay(),
        anchorWorkPeriodStartEpochDay = anchorWorkPeriodStartEpochDay
    )
    val previewPeriod = remember(previewConfig) {
        PaycheckCalculator.getActiveWorkPeriod(previewConfig)
    }
    val todayWeekNum = remember(previewPeriod) {
        previewPeriod.weekNumberFor(LocalDate.now())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pay Schedule Settings") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Configure how often you get paid and an anchor pay date to calculate upcoming paydays and bill cycles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Pay Frequency:", style = MaterialTheme.typography.labelMedium)
                PayFrequency.values().forEach { freq ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedFrequency = freq }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selectedFrequency == freq, onClick = { selectedFrequency = freq })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(freq.displayName, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                OutlinedTextField(
                    value = takeHomeText,
                    onValueChange = { takeHomeText = it },
                    label = { Text("Baseline Take-Home Pay ($)") },
                    placeholder = { Text("1800.00") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Anchor Payday: ${anchorDateDisplay(anchorPayDate)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { showPaydayPicker = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pick Date", style = MaterialTheme.typography.labelSmall)
                    }
                }

                if (showPaydayPicker) {
                    PaydayDatePickerDialog(
                        initialDate = anchorPayDate,
                        onDateSelected = { picked ->
                            anchorPayDate = picked
                            showPaydayPicker = false
                        },
                        onDismiss = { showPaydayPicker = false }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { anchorPayDate = anchorPayDate.minusDays(if (selectedFrequency == PayFrequency.WEEKLY) 7 else 14) },
                        modifier = Modifier.weight(1f)
                    ) { Text("-1 Cycle") }
                    OutlinedButton(
                        onClick = { anchorPayDate = anchorPayDate.plusDays(if (selectedFrequency == PayFrequency.WEEKLY) 7 else 14) },
                        modifier = Modifier.weight(1f)
                    ) { Text("+1 Cycle") }
                }

                HorizontalDivider()

                Text(
                    text = "Work Pay Period (Time Clock & Hours):",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Choose when your workweek starts if your paycheck arrives a few days after the pay period closes.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = anchorWorkPeriodStartEpochDay == null,
                        onClick = { anchorWorkPeriodStartEpochDay = null },
                        label = { Text("Matches Payday") }
                    )
                    FilterChip(
                        selected = anchorWorkPeriodStartEpochDay == sunSatStart.toEpochDay(),
                        onClick = { anchorWorkPeriodStartEpochDay = sunSatStart.toEpochDay() },
                        label = { Text("Sun–Sat") }
                    )
                    FilterChip(
                        selected = anchorWorkPeriodStartEpochDay == monSunStart.toEpochDay(),
                        onClick = { anchorWorkPeriodStartEpochDay = monSunStart.toEpochDay() },
                        label = { Text("Mon–Sun") }
                    )
                    FilterChip(
                        selected = anchorWorkPeriodStartEpochDay != null &&
                            anchorWorkPeriodStartEpochDay != sunSatStart.toEpochDay() &&
                            anchorWorkPeriodStartEpochDay != monSunStart.toEpochDay(),
                        onClick = { showWorkPeriodPicker = true },
                        label = { Text("Custom Start...") }
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Period: ${previewPeriod.startDate.format(shortFmt)} – ${previewPeriod.inclusiveEndDate.format(shortFmt)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                onClick = { showWorkPeriodPicker = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(24.dp)
                            ) {
                                Text("Pick Start", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(
                            text = buildString {
                                append("Week 1: ${previewPeriod.week1Start.format(shortFmt)}–${previewPeriod.week1InclusiveEnd.format(shortFmt)}")
                                if (todayWeekNum == 1) append(" (Now)")
                                if (previewPeriod.week2Start != null && previewPeriod.week2InclusiveEnd != null) {
                                    append(" • Week 2: ${previewPeriod.week2Start.format(shortFmt)}–${previewPeriod.week2InclusiveEnd!!.format(shortFmt)}")
                                    if (todayWeekNum == 2) append(" (Now)")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (showWorkPeriodPicker) {
                    PaydayDatePickerDialog(
                        initialDate = anchorWorkPeriodStartEpochDay?.let { LocalDate.ofEpochDay(it) } ?: previewPeriod.startDate,
                        onDateSelected = { picked ->
                            anchorWorkPeriodStartEpochDay = picked.toEpochDay()
                            showWorkPeriodPicker = false
                        },
                        onDismiss = { showWorkPeriodPicker = false }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pay = takeHomeText.toDoubleOrNull() ?: currentConfig.typicalTakeHomePay
                    onSave(
                        currentConfig.copy(
                            frequency = selectedFrequency,
                            typicalTakeHomePay = pay,
                            anchorPayDateEpochDay = anchorPayDate.toEpochDay(),
                            anchorWorkPeriodStartEpochDay = anchorWorkPeriodStartEpochDay
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Popup dialog for configuring Hourly Wage, Overtime Multiplier, Holiday Pay
 * Multiplier / Custom Rate, Estimated Tax & Deductions %, Standard Weekly Hours,
 * current-period Week 1/Week 2 hours, and Paycheck Planner auto-sync.
 */
@Composable
fun CashFlowEditWageDialog(
    currentConfig: WageConfig,
    frequency: PayFrequency,
    onDismiss: () -> Unit,
    onSave: (WageConfig) -> Unit
) {
    // Temporary text state for each numeric input field in the form.
    var hourlyWageText by remember { mutableStateOf(currentConfig.hourlyWage.toString()) }
    var otMultiplierText by remember { mutableStateOf(currentConfig.overtimeMultiplier.toString()) }
    var deductionsPercentText by remember {
        mutableStateOf(String.format(Locale.US, "%.1f", currentConfig.estimatedDeductionPercent))
    }
    var standardHoursText by remember { mutableStateOf(currentConfig.standardWeeklyHours.toString()) }
    var holidayMultiplierText by remember { mutableStateOf(currentConfig.holidayPayMultiplier.toString()) }
    var customHolidayRateText by remember { mutableStateOf(currentConfig.holidayPayRate?.toString() ?: "") }
    var week1Text by remember { mutableStateOf(currentConfig.week1Hours.toString()) }
    var week2Text by remember { mutableStateOf(currentConfig.week2Hours.toString()) }
    var w1HolidayHoursText by remember { mutableStateOf(currentConfig.week1HolidayHours.toString()) }
    var w2HolidayHoursText by remember { mutableStateOf(currentConfig.week2HolidayHours.toString()) }
    var w1HolidayBonusText by remember { mutableStateOf(currentConfig.week1HolidayBonusAmount.toString()) }
    var w2HolidayBonusText by remember { mutableStateOf(currentConfig.week2HolidayBonusAmount.toString()) }
    var autoSync by remember { mutableStateOf(currentConfig.autoSyncPaycheckPlanner) }

    // Custom holiday rate is optional (blank = "Auto", computed as hourlyWage * holidayMultiplier).
    val customHolidayRateParsed = customHolidayRateText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    val isCustomHolidayValid = customHolidayRateText.trim().isEmpty() || (customHolidayRateParsed != null && customHolidayRateParsed > 0.0)

    // Save button stays disabled until all numbers are valid and non-negative (OT >= 1.0, deductions 0..100%).
    val isValid = (hourlyWageText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (otMultiplierText.toDoubleOrNull() ?: -1.0) >= 1.0 &&
        (deductionsPercentText.toDoubleOrNull() ?: -1.0) in 0.0..100.0 &&
        (standardHoursText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (holidayMultiplierText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        isCustomHolidayValid &&
        (week1Text.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (week2Text.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (w1HolidayHoursText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (w2HolidayHoursText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (w1HolidayBonusText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (w2HolidayBonusText.toDoubleOrNull() ?: -1.0) >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wage, Holiday & Hours Settings") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Configure your hourly pay, overtime, holiday pay rates, and weekly hours.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hourlyWageText,
                        onValueChange = { hourlyWageText = it },
                        label = { Text("Hourly Wage ($)") },
                        placeholder = { Text("25.00") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = otMultiplierText,
                        onValueChange = { otMultiplierText = it },
                        label = { Text("OT Multiplier") },
                        placeholder = { Text("1.5") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = holidayMultiplierText,
                        onValueChange = { holidayMultiplierText = it },
                        label = { Text("Holiday Mult.") },
                        placeholder = { Text("1.5") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customHolidayRateText,
                        onValueChange = { customHolidayRateText = it },
                        label = { Text("Custom Hol. $/hr") },
                        placeholder = { Text("Auto") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = deductionsPercentText,
                    onValueChange = { deductionsPercentText = it },
                    label = { Text("Est. Deductions & Taxes (%)") },
                    placeholder = { Text("18.0") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = standardHoursText,
                    onValueChange = { standardHoursText = it },
                    label = { Text("Standard Baseline Hours/Week") },
                    placeholder = { Text("40.0") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Baseline hours apply to future pay periods so overtime and holiday weeks don't skew forecasts.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                Text(
                    text = "Logged Worked Hours This Period:",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = week1Text,
                        onValueChange = { week1Text = it },
                        label = { Text("Week 1 Hours") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    if (frequency != PayFrequency.WEEKLY) {
                        OutlinedTextField(
                            value = week2Text,
                            onValueChange = { week2Text = it },
                            label = { Text("Week 2 Hours") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = "Holiday Pay Hours & Flat Holiday Bonus:",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = w1HolidayHoursText,
                        onValueChange = { w1HolidayHoursText = it },
                        label = { Text("W1 Hol. Hrs") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = w1HolidayBonusText,
                        onValueChange = { w1HolidayBonusText = it },
                        label = { Text("W1 Hol. ($)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                if (frequency != PayFrequency.WEEKLY) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = w2HolidayHoursText,
                            onValueChange = { w2HolidayHoursText = it },
                            label = { Text("W2 Hol. Hrs") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = w2HolidayBonusText,
                            onValueChange = { w2HolidayBonusText = it },
                            label = { Text("W2 Hol. ($)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoSync, onCheckedChange = { autoSync = it })
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sync hours estimate with Paycheck Planner", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        currentConfig.copy(
                            hourlyWage = hourlyWageText.toDoubleOrNull() ?: currentConfig.hourlyWage,
                            overtimeMultiplier = otMultiplierText.toDoubleOrNull() ?: currentConfig.overtimeMultiplier,
                            estimatedDeductionPercent = deductionsPercentText.toDoubleOrNull() ?: currentConfig.estimatedDeductionPercent,
                            standardWeeklyHours = standardHoursText.toDoubleOrNull() ?: currentConfig.standardWeeklyHours,
                            holidayPayMultiplier = holidayMultiplierText.toDoubleOrNull() ?: currentConfig.holidayPayMultiplier,
                            holidayPayRate = customHolidayRateParsed,
                            week1Hours = week1Text.toDoubleOrNull() ?: currentConfig.week1Hours,
                            week2Hours = week2Text.toDoubleOrNull() ?: currentConfig.week2Hours,
                            week1HolidayHours = w1HolidayHoursText.toDoubleOrNull() ?: currentConfig.week1HolidayHours,
                            week2HolidayHours = w2HolidayHoursText.toDoubleOrNull() ?: currentConfig.week2HolidayHours,
                            week1HolidayBonusAmount = w1HolidayBonusText.toDoubleOrNull() ?: currentConfig.week1HolidayBonusAmount,
                            week2HolidayBonusAmount = w2HolidayBonusText.toDoubleOrNull() ?: currentConfig.week2HolidayBonusAmount,
                            autoSyncPaycheckPlanner = autoSync
                        )
                    )
                },
                enabled = isValid
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Identifies which punch timestamp field is currently open in the Material 3 TimePicker dialog. */
private enum class ShiftTimeField(val label: String) {
    CLOCK_IN("Clock In"),
    CLOCK_OUT("Clock Out"),
    LUNCH_OUT("Lunch Out"),
    LUNCH_IN("Lunch In")
}

/**
 * Popup dialog to create a new manual Time Clock shift or edit/delete an existing
 * [TimePunchEntity]. Supports Quick Total Hrs auto-fill, individual Clock In / Lunch /
 * Clock Out timestamps (including overnight shifts) with 1-tap Material 3 TimePickers,
 * plus Holiday and Sick hours.
 *
 * Inputs:
 * - [initialPunch]: Shift to pre-load for editing, or null to start a blank shift.
 * - [recentPunches]: Up to 12 recent shifts shown as quick-pick chips at the top.
 * - [onSave], [onDelete]: Forwarded to `DebtsViewModel` via `CashFlowScreen`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashFlowEditShiftDialog(
    initialPunch: TimePunchEntity?,
    recentPunches: List<TimePunchEntity>,
    onDismiss: () -> Unit,
    onSave: (TimePunchEntity) -> Unit,
    onDelete: (TimePunchEntity) -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.US) }
    val chipDateFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    var selectedPunch by remember { mutableStateOf(initialPunch) }
    var shiftDate by remember {
        mutableStateOf(
            initialPunch?.let { LocalDate.ofEpochDay(it.shiftDateEpochDay) } ?: LocalDate.now()
        )
    }

    fun formatMillis(millis: Long?): String = millis?.let {
        Instant.ofEpochMilli(it).atZone(zone).toLocalTime().format(timeFmt)
    } ?: ""

    var clockInText by remember { mutableStateOf(formatMillis(initialPunch?.clockInTime)) }
    var lunchOutText by remember { mutableStateOf(formatMillis(initialPunch?.lunchOutTime)) }
    var lunchInText by remember { mutableStateOf(formatMillis(initialPunch?.lunchInTime)) }
    var clockOutText by remember { mutableStateOf(formatMillis(initialPunch?.clockOutTime)) }
    var quickHoursText by remember { mutableStateOf("") }
    var holidayHoursText by remember { mutableStateOf(formatPositiveDecimal(initialPunch?.holidayHours)) }
    var sickHoursText by remember { mutableStateOf(formatPositiveDecimal(initialPunch?.sickHours)) }
    var notesText by remember { mutableStateOf(initialPunch?.notes.orEmpty()) }
    var activeTimePickerField by remember { mutableStateOf<ShiftTimeField?>(null) }

    // Helper called when tapping "+ New Shift" or any recent shift chip to populate all fields.
    fun loadPunchIntoFields(punch: TimePunchEntity?) {
        selectedPunch = punch
        shiftDate = punch?.let { LocalDate.ofEpochDay(it.shiftDateEpochDay) } ?: LocalDate.now()
        clockInText = formatMillis(punch?.clockInTime)
        lunchOutText = formatMillis(punch?.lunchOutTime)
        lunchInText = formatMillis(punch?.lunchInTime)
        clockOutText = formatMillis(punch?.clockOutTime)
        quickHoursText = ""
        holidayHoursText = formatPositiveDecimal(punch?.holidayHours)
        sickHoursText = formatPositiveDecimal(punch?.sickHours)
        notesText = punch?.notes.orEmpty()
    }

    // Convert each typed time string into epoch milliseconds; if a later punch is earlier
    // on the clock than the previous punch (e.g., 10 PM -> 6 AM overnight shift), roll to next day.
    val clockInMillis = parseShiftTime(clockInText)?.let { shiftDate.atTime(it).atZone(zone).toInstant().toEpochMilli() }
    val lunchOutMillis = parseShiftTime(lunchOutText)?.let {
        var dt = shiftDate.atTime(it)
        if (clockInMillis != null && dt.atZone(zone).toInstant().toEpochMilli() < clockInMillis) {
            dt = dt.plusDays(1)
        }
        dt.atZone(zone).toInstant().toEpochMilli()
    }
    val lunchInMillis = parseShiftTime(lunchInText)?.let {
        var dt = shiftDate.atTime(it)
        val ref = lunchOutMillis ?: clockInMillis
        if (ref != null && dt.atZone(zone).toInstant().toEpochMilli() < ref) {
            dt = dt.plusDays(1)
        }
        dt.atZone(zone).toInstant().toEpochMilli()
    }
    val clockOutMillis = parseShiftTime(clockOutText)?.let {
        var dt = shiftDate.atTime(it)
        val ref = lunchInMillis ?: lunchOutMillis ?: clockInMillis
        if (ref != null && dt.atZone(zone).toInstant().toEpochMilli() < ref) {
            dt = dt.plusDays(1)
        }
        dt.atZone(zone).toInstant().toEpochMilli()
    }

    // Calculate net worked milliseconds: (Clock Out - Clock In) minus unpaid (Lunch In - Lunch Out).
    val previewNetMillis = if (clockInMillis != null && clockOutMillis != null) {
        val gross = (clockOutMillis - clockInMillis).coerceAtLeast(0L)
        val lunch = if (lunchOutMillis != null && lunchInMillis != null) {
            (lunchInMillis - lunchOutMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        (gross - lunch).coerceAtLeast(0L)
    } else {
        0L
    }
    // 3,600,000 milliseconds = 1 hour.
    val previewHours = previewNetMillis / 3_600_000.0

    val clockInValid = clockInText.isBlank() || parseShiftTime(clockInText) != null
    val lunchOutValid = lunchOutText.isBlank() || parseShiftTime(lunchOutText) != null
    val lunchInValid = lunchInText.isBlank() || parseShiftTime(lunchInText) != null
    val clockOutValid = clockOutText.isBlank() || parseShiftTime(clockOutText) != null
    val canSave = clockInMillis != null && clockInValid && lunchOutValid && lunchInValid && clockOutValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit or Fix Work Shift") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedPunch == null,
                        onClick = { loadPunchIntoFields(null) },
                        label = { Text("+ New Shift") }
                    )
                    recentPunches.take(12).forEach { punch ->
                        val dateLabel = LocalDate.ofEpochDay(punch.shiftDateEpochDay).format(chipDateFmt)
                        val hrsLabel = String.format(Locale.US, "%.2fh", punch.netWorkedMillis / 3_600_000.0)
                        FilterChip(
                            selected = selectedPunch?.id == punch.id,
                            onClick = { loadPunchIntoFields(punch) },
                            label = { Text("$dateLabel ($hrsLabel)") }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { shiftDate = shiftDate.minusDays(1) }) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous day")
                        }
                        Text(
                            text = anchorDateDisplay(shiftDate),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        IconButton(onClick = { shiftDate = shiftDate.plusDays(1) }) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next day")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = quickHoursText,
                        onValueChange = { quickHoursText = it },
                        label = { Text("Quick Total Hrs") },
                        placeholder = { Text("8.0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val hrs = quickHoursText.toDoubleOrNull()?.coerceIn(0.25, 24.0) ?: 8.0
                            val start = LocalTime.of(8, 0)
                            val includeLunch = hrs >= 6.0
                            val lunchMins = if (includeLunch) 30L else 0L
                            val end = start.plusMinutes((hrs * 60.0).toLong() + lunchMins)
                            clockInText = start.format(timeFmt)
                            lunchOutText = if (includeLunch) LocalTime.of(12, 0).format(timeFmt) else ""
                            lunchInText = if (includeLunch) LocalTime.of(12, 30).format(timeFmt) else ""
                            clockOutText = end.format(timeFmt)
                        }
                    ) {
                        Text("Apply")
                    }
                }

                Text(
                    text = "Punch timestamps (HH:mm or 8:00 AM):",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = clockInText,
                        onValueChange = { clockInText = it },
                        label = { Text("Clock In *") },
                        placeholder = { Text("08:00") },
                        trailingIcon = {
                            IconButton(onClick = { activeTimePickerField = ShiftTimeField.CLOCK_IN }) {
                                Icon(Icons.Default.AccessTime, contentDescription = "Pick Clock In time")
                            }
                        },
                        isError = !clockInValid,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = clockOutText,
                        onValueChange = { clockOutText = it },
                        label = { Text("Clock Out") },
                        placeholder = { Text("17:00") },
                        trailingIcon = {
                            IconButton(onClick = { activeTimePickerField = ShiftTimeField.CLOCK_OUT }) {
                                Icon(Icons.Default.AccessTime, contentDescription = "Pick Clock Out time")
                            }
                        },
                        isError = !clockOutValid,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lunchOutText,
                        onValueChange = { lunchOutText = it },
                        label = { Text("Lunch Out") },
                        placeholder = { Text("12:00") },
                        trailingIcon = {
                            IconButton(onClick = { activeTimePickerField = ShiftTimeField.LUNCH_OUT }) {
                                Icon(Icons.Default.AccessTime, contentDescription = "Pick Lunch Out time")
                            }
                        },
                        isError = !lunchOutValid,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lunchInText,
                        onValueChange = { lunchInText = it },
                        label = { Text("Lunch In") },
                        placeholder = { Text("12:30") },
                        trailingIcon = {
                            IconButton(onClick = { activeTimePickerField = ShiftTimeField.LUNCH_IN }) {
                                Icon(Icons.Default.AccessTime, contentDescription = "Pick Lunch In time")
                            }
                        },
                        isError = !lunchInValid,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = holidayHoursText,
                        onValueChange = { holidayHoursText = it },
                        label = { Text("Holiday Hrs") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sickHoursText,
                        onValueChange = { sickHoursText = it },
                        label = { Text("Sick Hrs") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Shift Note (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = if (clockInMillis != null && clockOutMillis != null) {
                        String.format(Locale.US, "Calculated net hours: %.2fh (unpaid lunch subtracted)", previewHours)
                    } else if (clockInMillis != null) {
                        "Shift in progress (set Clock Out to complete & sync to paycheck)."
                    } else {
                        "Enter at least Clock In time."
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary
                )

                if (selectedPunch != null) {
                    TextButton(
                        onClick = { onDelete(selectedPunch!!) },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Delete This Shift Entry")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val base = selectedPunch ?: TimePunchEntity(
                        id = UUID.randomUUID().toString(),
                        shiftDate = shiftDate.toString(),
                        shiftDateEpochDay = shiftDate.toEpochDay()
                    )
                    val status = when {
                        clockOutMillis != null -> ShiftStatus.CLOCKED_OUT.name
                        lunchInMillis != null -> ShiftStatus.POST_LUNCH.name
                        lunchOutMillis != null -> ShiftStatus.ON_LUNCH.name
                        clockInMillis != null -> ShiftStatus.WORKING.name
                        else -> ShiftStatus.CLOCKED_OUT.name
                    }
                    onSave(
                        base.copy(
                            shiftDate = shiftDate.toString(),
                            shiftDateEpochDay = shiftDate.toEpochDay(),
                            clockInTime = clockInMillis,
                            lunchOutTime = lunchOutMillis,
                            lunchInTime = lunchInMillis,
                            clockOutTime = clockOutMillis,
                            status = status,
                            netWorkedMillis = previewNetMillis,
                            holidayHours = holidayHoursText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                            sickHours = sickHoursText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                            notes = notesText.trim().ifBlank { null },
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                },
                enabled = canSave
            ) {
                Text("Save Shift")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    // Material 3 TimePicker popup opened when tapping the clock icon inside any shift time box.
    activeTimePickerField?.let { field ->
        val currentText = when (field) {
            ShiftTimeField.CLOCK_IN -> clockInText
            ShiftTimeField.CLOCK_OUT -> clockOutText
            ShiftTimeField.LUNCH_OUT -> lunchOutText
            ShiftTimeField.LUNCH_IN -> lunchInText
        }
        val initialTime = parseShiftTime(currentText) ?: when (field) {
            ShiftTimeField.CLOCK_IN -> LocalTime.of(8, 0)
            ShiftTimeField.LUNCH_OUT -> LocalTime.of(12, 0)
            ShiftTimeField.LUNCH_IN -> LocalTime.of(12, 30)
            ShiftTimeField.CLOCK_OUT -> LocalTime.of(17, 0)
        }
        val pickerState = rememberTimePickerState(
            initialHour = initialTime.hour,
            initialMinute = initialTime.minute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { activeTimePickerField = null },
            title = { Text("Select ${field.label} Time") },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(state = pickerState)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val formatted = LocalTime.of(pickerState.hour, pickerState.minute).format(timeFmt)
                        when (field) {
                            ShiftTimeField.CLOCK_IN -> clockInText = formatted
                            ShiftTimeField.CLOCK_OUT -> clockOutText = formatted
                            ShiftTimeField.LUNCH_OUT -> lunchOutText = formatted
                            ShiftTimeField.LUNCH_IN -> lunchInText = formatted
                        }
                        activeTimePickerField = null
                    }
                ) {
                    Text("Set Time")
                }
            },
            dismissButton = {
                TextButton(onClick = { activeTimePickerField = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Parses a typed time like "08:00", "8:00 AM", or "5:30PM" into a [LocalTime],
 * or returns null if the text isn't a recognized time format.
 */
private fun parseShiftTime(raw: String): LocalTime? {
    val trimmed = raw.trim().uppercase(Locale.US)
    if (trimmed.isEmpty()) return null
    val patterns = listOf("H:mm", "HH:mm", "h:mm a", "hh:mm a", "h:mma", "hh:mma", "H:mm:ss")
    for (p in patterns) {
        try {
            return LocalTime.parse(trimmed, DateTimeFormatter.ofPattern(p, Locale.US))
        } catch (_: Exception) {
        }
    }
    return null
}

/**
 * Popup dialog to confirm and lock in the actual net paycheck deposited into your bank.
 */
@Composable
fun CashFlowVerifyPaydayDialog(
    estimatedNet: Double,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var actualPayText by remember { mutableStateOf(String.format(Locale.US, "%.2f", estimatedNet)) }
    val isValid = (actualPayText.toDoubleOrNull() ?: -1.0) > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verify Actual Payday Deposit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Did your paycheck post to your bank? Confirm the exact net take-home deposit to lock it into your cash flow planner.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Estimated Net: ${currencyFormat.format(estimatedNet)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                OutlinedTextField(
                    value = actualPayText,
                    onValueChange = { actualPayText = it },
                    label = { Text("Actual Net Deposit ($)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(actualPayText.toDoubleOrNull() ?: estimatedNet) },
                enabled = isValid
            ) { Text("Verify & Lock") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Formats a date as e.g. "Fri, May 15, 2026" for display in dialogs. */
private fun anchorDateDisplay(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US))

/**
 * Bundles all Week 1 & Week 2 worked, holiday, and sick hours/pay values submitted
 * from [CashFlowLogPastPeriodHoursDialog] back to `CashFlowScreen` -> `DebtsViewModel`.
 */
data class PastPeriodHoursSubmission(
    val period: WorkPayPeriod,
    val week1Hours: Double,
    val week2Hours: Double?,
    val notes: String? = null,
    val week1HolidayHours: Double = 0.0,
    val week1HolidayPayAmount: Double = 0.0,
    val week1SickHours: Double = 0.0,
    val week1SickPayAmount: Double = 0.0,
    val week2HolidayHours: Double = 0.0,
    val week2HolidayPayAmount: Double = 0.0,
    val week2SickHours: Double = 0.0,
    val week2SickPayAmount: Double = 0.0
)

/** Returns a 2-decimal string if [value] is greater than 0, or "" so empty inputs stay clean. */
private fun formatPositiveDecimal(value: Double?): String =
    if (value != null && value > 0.0) String.format(Locale.US, "%.2f", value) else ""

/**
 * Dialog allowing users to backfill or update Week 1 / Week 2 worked hours, holiday hours/pay,
 * and sick hours/pay for any ended previous pay period without modifying the active cycle.
 *
 * Why it calls domain calculators:
 * - [WageCalculator.previousWorkPeriods] generates the last 24 ended work periods to browse.
 * - [PaycheckCalculator.calculateWeeklyGrossPay] computes a live gross pay preview (including
 *   overtime, holiday, and sick pay) as you type.
 * - [TravelCalculator.formatPeriodRangeLabel] formats the selected date range consistently.
 */
@Composable
fun CashFlowLogPastPeriodHoursDialog(
    paycheckConfig: PaycheckConfig,
    existingHistoryGroups: List<WorkPeriodShiftHistoryGroup>,
    wageConfig: WageConfig = WageConfig(),
    currencyFormat: NumberFormat = NumberFormat.getCurrencyInstance(Locale.US),
    initialPeriod: WorkPayPeriod? = null,
    onDismiss: () -> Unit,
    onSave: (PastPeriodHoursSubmission) -> Unit
) {
    // Build the list of the 24 most recent ended periods (plus `initialPeriod` if older).
    val pastPeriods = remember(paycheckConfig, initialPeriod) {
        val base = WageCalculator.previousWorkPeriods(paycheckConfig, count = 24).toMutableList()
        if (initialPeriod != null && base.none { it.startDate == initialPeriod.startDate && it.endDate == initialPeriod.endDate }) {
            base.add(initialPeriod)
            base.sortByDescending { it.startDate.toEpochDay() }
        }
        base
    }
    var selectedIndex by remember(pastPeriods, initialPeriod) {
        val idx = initialPeriod?.let { target ->
            pastPeriods.indexOfFirst { it.startDate == target.startDate && it.endDate == target.endDate }
        } ?: -1
        mutableStateOf(if (idx >= 0) idx else 0)
    }
    val selectedPeriod = pastPeriods.getOrNull(selectedIndex)
    // Look up any previously saved hours/PTO for the selected period so the fields pre-fill.
    val historyMatch = remember(selectedPeriod, existingHistoryGroups) {
        selectedPeriod?.let { p ->
            existingHistoryGroups.firstOrNull { it.periodStartEpochDay == p.startDate.toEpochDay() }
        }
    }
    var week1Text by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week1Hours))
    }
    var week1HolHoursText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week1HolidayHours))
    }
    var week1HolPayText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week1HolidayBonusAmount))
    }
    var week1SickHoursText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week1SickHours))
    }
    var week1SickPayText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week1SickPayAmount))
    }
    var week2Text by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week2Hours))
    }
    var week2HolHoursText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week2HolidayHours))
    }
    var week2HolPayText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week2HolidayBonusAmount))
    }
    var week2SickHoursText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week2SickHours))
    }
    var week2SickPayText by remember(selectedPeriod, historyMatch) {
        mutableStateOf(formatPositiveDecimal(historyMatch?.week2SickPayAmount))
    }
    var notesText by remember(selectedPeriod, historyMatch) {
        val existingNote = historyMatch?.shifts
            ?.firstOrNull { !it.notes.isNullOrBlank() && !it.notes.startsWith("Logged Past Period") }
            ?.notes
            .orEmpty()
        mutableStateOf(existingNote)
    }

    val shortFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val isWeekly = paycheckConfig.frequency == PayFrequency.WEEKLY
    fun parseOptionalNonNegative(raw: String): Double? =
        if (raw.isBlank()) 0.0 else raw.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }

    val w1Parsed = parseOptionalNonNegative(week1Text)
    val w1HolH = parseOptionalNonNegative(week1HolHoursText)
    val w1HolPay = parseOptionalNonNegative(week1HolPayText)
    val w1SickH = parseOptionalNonNegative(week1SickHoursText)
    val w1SickPay = parseOptionalNonNegative(week1SickPayText)

    val w2Parsed = if (isWeekly) 0.0 else parseOptionalNonNegative(week2Text)
    val w2HolH = if (isWeekly) 0.0 else parseOptionalNonNegative(week2HolHoursText)
    val w2HolPay = if (isWeekly) 0.0 else parseOptionalNonNegative(week2HolPayText)
    val w2SickH = if (isWeekly) 0.0 else parseOptionalNonNegative(week2SickHoursText)
    val w2SickPay = if (isWeekly) 0.0 else parseOptionalNonNegative(week2SickPayText)

    val allValid = selectedPeriod != null &&
        w1Parsed != null && w1HolH != null && w1HolPay != null && w1SickH != null && w1SickPay != null &&
        w2Parsed != null && w2HolH != null && w2HolPay != null && w2SickH != null && w2SickPay != null

    // Live gross-pay preview for Week 1 & Week 2 using `PaycheckCalculator` so you can verify totals before saving.
    val w1Breakdown = remember(w1Parsed, w1HolH, w1HolPay, w1SickH, w1SickPay, wageConfig) {
        PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = w1Parsed ?: 0.0,
            hourlyRate = wageConfig.hourlyWage,
            overtimeMultiplier = wageConfig.overtimeMultiplier,
            holidayHours = w1HolH ?: 0.0,
            holidayPayRate = wageConfig.effectiveHolidayRate,
            holidayBonusAmount = w1HolPay ?: 0.0,
            overtimeThresholdHours = wageConfig.standardWeeklyHours,
            sickHours = w1SickH ?: 0.0,
            sickPayRate = wageConfig.hourlyWage,
            sickBonusAmount = w1SickPay ?: 0.0
        )
    }
    val w2Breakdown = remember(isWeekly, w2Parsed, w2HolH, w2HolPay, w2SickH, w2SickPay, wageConfig) {
        if (isWeekly) null
        else PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = w2Parsed ?: 0.0,
            hourlyRate = wageConfig.hourlyWage,
            overtimeMultiplier = wageConfig.overtimeMultiplier,
            holidayHours = w2HolH ?: 0.0,
            holidayPayRate = wageConfig.effectiveHolidayRate,
            holidayBonusAmount = w2HolPay ?: 0.0,
            overtimeThresholdHours = wageConfig.standardWeeklyHours,
            sickHours = w2SickH ?: 0.0,
            sickPayRate = wageConfig.hourlyWage,
            sickBonusAmount = w2SickPay ?: 0.0
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Previous Pay Period") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Enter worked, holiday, and sick hours or flat pay for an ended period without changing your current active cycle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (selectedPeriod != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { if (selectedIndex + 1 < pastPeriods.size) selectedIndex++ },
                                enabled = selectedIndex + 1 < pastPeriods.size
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Older period")
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = TravelCalculator.formatPeriodRangeLabel(selectedPeriod.startDate, selectedPeriod.inclusiveEndDate),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = if (selectedIndex == 0) "Most Recent Ended Period" else "${selectedIndex + 1} periods ago",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { if (selectedIndex > 0) selectedIndex-- },
                                enabled = selectedIndex > 0
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Newer period")
                            }
                        }
                    }

                    val w1Label = "${selectedPeriod.week1Start.format(shortFmt)}–${selectedPeriod.week1InclusiveEnd.format(shortFmt)}"
                    PastWeekPayInputs(
                        weekTitle = "Week 1 ($w1Label)",
                        workedHoursText = week1Text,
                        onWorkedHoursChange = { week1Text = it },
                        holidayHoursText = week1HolHoursText,
                        onHolidayHoursChange = { week1HolHoursText = it },
                        holidayPayText = week1HolPayText,
                        onHolidayPayChange = { week1HolPayText = it },
                        sickHoursText = week1SickHoursText,
                        onSickHoursChange = { week1SickHoursText = it },
                        sickPayText = week1SickPayText,
                        onSickPayChange = { week1SickPayText = it },
                        wageConfig = wageConfig,
                        currencyFormat = currencyFormat
                    )

                    if (!isWeekly && selectedPeriod.week2Start != null && selectedPeriod.week2InclusiveEnd != null) {
                        val w2Label = "${selectedPeriod.week2Start.format(shortFmt)}–${selectedPeriod.week2InclusiveEnd!!.format(shortFmt)}"
                        PastWeekPayInputs(
                            weekTitle = "Week 2 ($w2Label)",
                            workedHoursText = week2Text,
                            onWorkedHoursChange = { week2Text = it },
                            holidayHoursText = week2HolHoursText,
                            onHolidayHoursChange = { week2HolHoursText = it },
                            holidayPayText = week2HolPayText,
                            onHolidayPayChange = { week2HolPayText = it },
                            sickHoursText = week2SickHoursText,
                            onSickHoursChange = { week2SickHoursText = it },
                            sickPayText = week2SickPayText,
                            onSickPayChange = { week2SickPayText = it },
                            wageConfig = wageConfig,
                            currencyFormat = currencyFormat
                        )
                    }

                    val totalHolPay = w1Breakdown.totalHolidayPay + (w2Breakdown?.totalHolidayPay ?: 0.0)
                    val totalSickPay = w1Breakdown.totalSickPay + (w2Breakdown?.totalSickPay ?: 0.0)
                    val estGross = w1Breakdown.totalGrossPay + (w2Breakdown?.totalGrossPay ?: 0.0)
                    if (estGross > 0.0 || totalHolPay > 0.0 || totalSickPay > 0.0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Estimated Period Gross: ${currencyFormat.format(estGross)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (totalHolPay > 0.0 || totalSickPay > 0.0) {
                                    val parts = buildList {
                                        if (totalHolPay > 0.0) add("Holiday: ${currencyFormat.format(totalHolPay)}")
                                        if (totalSickPay > 0.0) add("Sick: ${currencyFormat.format(totalSickPay)}")
                                    }
                                    Text(
                                        text = parts.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = notesText,
                        onValueChange = { notesText = it },
                        label = { Text("Note (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = selectedPeriod ?: return@Button
                    onSave(
                        PastPeriodHoursSubmission(
                            period = p,
                            week1Hours = w1Parsed ?: 0.0,
                            week2Hours = if (isWeekly) null else (w2Parsed ?: 0.0),
                            notes = notesText.trim().ifBlank { null },
                            week1HolidayHours = w1HolH ?: 0.0,
                            week1HolidayPayAmount = w1HolPay ?: 0.0,
                            week1SickHours = w1SickH ?: 0.0,
                            week1SickPayAmount = w1SickPay ?: 0.0,
                            week2HolidayHours = if (isWeekly) 0.0 else (w2HolH ?: 0.0),
                            week2HolidayPayAmount = if (isWeekly) 0.0 else (w2HolPay ?: 0.0),
                            week2SickHours = if (isWeekly) 0.0 else (w2SickH ?: 0.0),
                            week2SickPayAmount = if (isWeekly) 0.0 else (w2SickPay ?: 0.0)
                        )
                    )
                },
                enabled = allValid
            ) {
                Text("Save History")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Sub-panel inside [CashFlowLogPastPeriodHoursDialog] for entering one week's worked
 * hours plus an expandable section for Holiday/Sick hours and flat dollar bonuses.
 */
@Composable
private fun PastWeekPayInputs(
    weekTitle: String,
    workedHoursText: String,
    onWorkedHoursChange: (String) -> Unit,
    holidayHoursText: String,
    onHolidayHoursChange: (String) -> Unit,
    holidayPayText: String,
    onHolidayPayChange: (String) -> Unit,
    sickHoursText: String,
    onSickHoursChange: (String) -> Unit,
    sickPayText: String,
    onSickPayChange: (String) -> Unit,
    wageConfig: WageConfig,
    currencyFormat: NumberFormat
) {
    val hasHolidayOrSick = holidayHoursText.isNotBlank() ||
        holidayPayText.isNotBlank() ||
        sickHoursText.isNotBlank() ||
        sickPayText.isNotBlank()
    var showExtraPay by remember(weekTitle, hasHolidayOrSick) { mutableStateOf(hasHolidayOrSick) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = workedHoursText,
                onValueChange = onWorkedHoursChange,
                label = { Text("$weekTitle Worked Hrs") },
                placeholder = { Text("e.g. 40.0") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showExtraPay = !showExtraPay }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showExtraPay) "Holiday & Sick Pay" else "+ Add Holiday or Sick Pay",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (showExtraPay) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (showExtraPay) "Hide holiday and sick pay" else "Show holiday and sick pay",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (showExtraPay) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = holidayHoursText,
                        onValueChange = onHolidayHoursChange,
                        label = { Text("Holiday Hrs") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = holidayPayText,
                        onValueChange = onHolidayPayChange,
                        label = { Text("Hol Flat ($)") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = sickHoursText,
                        onValueChange = onSickHoursChange,
                        label = { Text("Sick Hrs") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sickPayText,
                        onValueChange = onSickPayChange,
                        label = { Text("Sick Flat ($)") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (wageConfig.hourlyWage > 0.0) {
                    Text(
                        text = "Holiday hrs @ ${currencyFormat.format(wageConfig.effectiveHolidayRate)}/hr • Sick hrs @ ${currencyFormat.format(wageConfig.hourlyWage)}/hr",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
