package com.example.financehome.ui.cashflow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.WageConfig
import com.example.financehome.ui.onboarding.PaydayDatePickerDialog
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CashFlowEditPaycheckDialog(
    currentConfig: PaycheckConfig,
    onDismiss: () -> Unit,
    onSave: (PaycheckConfig) -> Unit
) {
    var selectedFrequency by remember { mutableStateOf(currentConfig.frequency) }
    var takeHomeText by remember { mutableStateOf(currentConfig.typicalTakeHomePay.toString()) }
    var anchorPayDate by remember { mutableStateOf(LocalDate.ofEpochDay(currentConfig.anchorPayDateEpochDay)) }
    var showPaydayPicker by remember { mutableStateOf(false) }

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
                            anchorPayDateEpochDay = anchorPayDate.toEpochDay()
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

@Composable
fun CashFlowEditWageDialog(
    currentConfig: WageConfig,
    frequency: PayFrequency,
    onDismiss: () -> Unit,
    onSave: (WageConfig) -> Unit
) {
    var hourlyWageText by remember { mutableStateOf(currentConfig.hourlyWage.toString()) }
    var otMultiplierText by remember { mutableStateOf(currentConfig.overtimeMultiplier.toString()) }
    var deductionsPercentText by remember {
        mutableStateOf(String.format(Locale.US, "%.1f", currentConfig.estimatedDeductionPercent))
    }
    var standardHoursText by remember { mutableStateOf(currentConfig.standardWeeklyHours.toString()) }
    var week1Text by remember { mutableStateOf(currentConfig.week1Hours.toString()) }
    var week2Text by remember { mutableStateOf(currentConfig.week2Hours.toString()) }
    var autoSync by remember { mutableStateOf(currentConfig.autoSyncPaycheckPlanner) }

    val isValid = (hourlyWageText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (otMultiplierText.toDoubleOrNull() ?: -1.0) >= 1.0 &&
        (deductionsPercentText.toDoubleOrNull() ?: -1.0) in 0.0..100.0 &&
        (standardHoursText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (week1Text.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (week2Text.toDoubleOrNull() ?: -1.0) >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wage & Hours Settings") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Configure your hourly pay and baseline hours to estimate current and future paychecks.",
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
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = otMultiplierText,
                        onValueChange = { otMultiplierText = it },
                        label = { Text("OT Multiplier") },
                        placeholder = { Text("1.5") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = deductionsPercentText,
                    onValueChange = { deductionsPercentText = it },
                    label = { Text("Est. Deductions & Taxes (%)") },
                    placeholder = { Text("18.0") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = standardHoursText,
                    onValueChange = { standardHoursText = it },
                    label = { Text("Standard Baseline Hours/Week") },
                    placeholder = { Text("40.0") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Baseline hours are used for all future pay periods so single-week overtime does not inflate future forecasts.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                Text(
                    text = "Logged Hours This Period:",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = week1Text,
                        onValueChange = { week1Text = it },
                        label = { Text("Week 1 Hours") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (frequency != PayFrequency.WEEKLY) {
                        OutlinedTextField(
                            value = week2Text,
                            onValueChange = { week2Text = it },
                            label = { Text("Week 2 Hours") },
                            singleLine = true,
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
                            week1Hours = week1Text.toDoubleOrNull() ?: currentConfig.week1Hours,
                            week2Hours = week2Text.toDoubleOrNull() ?: currentConfig.week2Hours,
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

private fun anchorDateDisplay(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US))
