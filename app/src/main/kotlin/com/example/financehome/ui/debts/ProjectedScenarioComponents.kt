/**
 * WHAT THIS FILE IS:
 * This file draws all the cards and popup dialogs for **"What-If Projections"** mode inside the
 * Bills & Debt screen (`DebtsScreen`). It is a safe "what-if" sandbox where you can test raising
 * or lowering bills, changing your paycheck amount or pay frequency, or adding hypothetical new
 * expenses without changing any real saved database data.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads `ProjectedSummary` and `ProjectedScenarioItem` computed in `DebtsViewModel` from its
 *   in-memory `customScenarioItems`, `customProjectedIncome`, and `customProjectedFrequency` flows.
 * - Sends every tweak (`UpdateProjectedIncome`, `UpdateProjectedFrequency`, `ToggleScenarioItemEnabled`,
 *   `UpdateScenarioItemAmount`, `AddHypotheticalItem`, `RemoveHypotheticalItem`, `ResetScenarioToActuals`)
 *   through `DebtsScreen` to `DebtsViewModel.onEvent(...)`.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Quick adjustment buttons (`-50.0, -20.0, 20.0, 50.0`), short frequency labels
 *   (`"Wkly"`, `"Bi-Wk"`), card colors/padding, and helper text.
 * - LEAVE ALONE: Callback parameters and `isSurplus` / `delta` display logic.
 */
package com.example.financehome.ui.debts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.financeColors
import java.text.NumberFormat
import java.util.Locale

/**
 * Top summary banner in What-If mode showing total simulated monthly need, difference vs. real
 * actuals, per-check need, savings/deficit per check, annual savings, and a "Reset to Actuals" pill.
 */
@Composable
fun ProjectedHeroCard(
    summary: ProjectedSummary,
    currencyFormat: NumberFormat,
    onResetToActuals: () -> Unit
) {
    // Switch the card background between calm primary (surplus) and red error tint (monthly deficit).
    val isSurplus = summary.isSurplus
    val cardBg = if (isSurplus) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
    val contentColor = if (isSurplus) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.TrendingUp, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
                    Text("PROJECTED MONTHLY NEED", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = contentColor)
                }
                if (summary.isCustomized) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = contentColor.copy(alpha = 0.15f),
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onResetToActuals() }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reset", tint = contentColor, modifier = Modifier.size(14.dp))
                            Text("Reset to Actuals", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = contentColor)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("${currencyFormat.format(summary.totalProjectedMonthlyNeed)} / mo", style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, color = contentColor))

            val deltaText = when {
                summary.monthlyNeedDelta > 0.01 -> "+${currencyFormat.format(summary.monthlyNeedDelta)} vs current actuals"
                summary.monthlyNeedDelta < -0.01 -> "-${currencyFormat.format(-summary.monthlyNeedDelta)} vs current actuals"
                else -> "Matches current actuals (${currencyFormat.format(summary.totalActualMonthlyNeed)}/mo)"
            }
            Text(deltaText, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = contentColor.copy(alpha = 0.85f))

            Spacer(modifier = Modifier.height(16.dp))

            // Three side-by-side KPI boxes: Needed/Check, Savings/Check, Monthly Saved
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(12.dp), color = contentColor.copy(alpha = 0.08f), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Needed / Check", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = contentColor.copy(alpha = 0.75f))
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(currencyFormat.format(summary.neededPerPaycheck), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = contentColor)
                    }
                }
                Surface(shape = RoundedCornerShape(12.dp), color = contentColor.copy(alpha = 0.08f), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Savings / Check", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = contentColor.copy(alpha = 0.75f))
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isSurplus) currencyFormat.format(summary.savingsPerPaycheck) else "-${currencyFormat.format(summary.deficitPerPaycheck)}",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (isSurplus) MaterialTheme.financeColors.income else contentColor
                            )
                        )
                    }
                }
                Surface(shape = RoundedCornerShape(12.dp), color = contentColor.copy(alpha = 0.08f), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Monthly Saved", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = contentColor.copy(alpha = 0.75f))
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(currencyFormat.format(summary.projectedMonthlySavings), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = contentColor)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Surface(shape = RoundedCornerShape(10.dp), color = contentColor.copy(alpha = 0.1f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSurplus) "Annual Savings: ${currencyFormat.format(summary.projectedAnnualSavings)}"
                        else "Deficit: -${currencyFormat.format(summary.deficitPerPaycheck)} / check",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = contentColor
                    )
                    Text("${String.format(Locale.US, "%.1f", summary.fixedNutPercentageOfIncome)}% of Income", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = contentColor.copy(alpha = 0.85f))
                }
            }
        }
    }
}

/**
 * Interactive card letting the user temporarily test a different paycheck take-home amount or
 * pay schedule (Weekly, Bi-Weekly, Semi-Monthly, Monthly) inside What-If mode.
 */
@Composable
fun ProjectedIncomeFrequencyCard(
    summary: ProjectedSummary,
    currencyFormat: NumberFormat,
    onEditIncome: () -> Unit,
    onFrequencySelected: (PayFrequency) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Paycheck Take-Home Pay", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${currencyFormat.format(summary.projectedIncomePerPaycheck)} / check", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
                OutlinedButton(onClick = onEditIncome, shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Change")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Pay Frequency (${summary.payFrequency.displayName})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PayFrequency.entries.forEach { freq ->
                        val isSelected = summary.payFrequency == freq
                        FilterChip(
                            selected = isSelected,
                            onClick = { onFrequencySelected(freq) },
                            label = {
                                Text(
                                    text = when (freq) {
                                        PayFrequency.WEEKLY -> "Wkly"
                                        PayFrequency.BI_WEEKLY -> "Bi-Wk"
                                        PayFrequency.SEMI_MONTHLY -> "Semi-Mo"
                                        PayFrequency.MONTHLY -> "Mthly"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * One toggleable row in the What-If scenario list (`ProjectedScenarioItem`).
 *
 * Unchecking the box excludes the expense from the simulated total (crossing it out visually);
 * tapping the dollar pill opens `EditScenarioAmountDialog`; hypothetical items also show a trash icon.
 */
@Composable
fun ProjectedScenarioItemCard(
    item: ProjectedScenarioItem,
    currencyFormat: NumberFormat,
    onToggleEnabled: () -> Unit,
    onEditAmount: () -> Unit,
    onRemove: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isEnabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (item.isEnabled) 1.dp else 0.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Checkbox(checked = item.isEnabled, onCheckedChange = { onToggleEnabled() })
            Column(modifier = Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (!item.isEnabled) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (item.isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isHypothetical) {
                        Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)) {
                            Text("Hypothetical", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val badgeText = when {
                        item.isHypothetical -> if (item.type == ObligationType.BILL) {
                            "What-If Bill • Day ${item.dueDayOfMonth}"
                        } else {
                            "What-If Debt • Day ${item.dueDayOfMonth}"
                        }
                        item.type == ObligationType.BILL -> "Bill • Day ${item.dueDayOfMonth}"
                        else -> "Debt Min • Day ${item.dueDayOfMonth}"
                    }
                    Text(badgeText, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Show a +$ / -$ badge whenever the user has tweaked this item away from its real amount.
                    if (!item.isHypothetical && item.delta != 0.0) {
                        val isIncrease = item.delta > 0
                        Surface(shape = RoundedCornerShape(4.dp), color = if (isIncrease) ColorExpense.copy(alpha = 0.15f) else ColorIncome.copy(alpha = 0.15f)) {
                            Text(
                                text = (if (isIncrease) "+" else "") + currencyFormat.format(item.delta),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                                color = if (isIncrease) ColorExpense else ColorIncome,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onEditAmount() }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = currencyFormat.format(item.simulatedAmount),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, textDecoration = if (!item.isEnabled) TextDecoration.LineThrough else TextDecoration.None),
                            color = if (item.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                        Icon(Icons.Default.Edit, contentDescription = "Edit Amount", tint = if (item.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.size(12.dp))
                    }
                }
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** Popup dialog for temporarily changing the simulated paycheck take-home amount. */
@Composable
fun EditProjectedIncomeDialog(
    currentIncome: Double,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    var incomeText by remember { mutableStateOf(if (currentIncome > 0) String.format(Locale.US, "%.2f", currentIncome) else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Simulate Paycheck Take-Home") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Enter your expected take-home pay per paycheck to see how much you need and how much you can save.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = incomeText,
                    onValueChange = { incomeText = it },
                    label = { Text("Take-Home Pay ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(incomeText.toDoubleOrNull() ?: 0.0); onDismiss() }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Popup dialog for temporarily changing the monthly cost of one [item] in the What-If sandbox,
 * complete with +/-$20 and +/-$50 quick-nudge buttons and a "Reset to Original" link.
 */
@Composable
fun EditScenarioAmountDialog(
    item: ProjectedScenarioItem,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    var amountText by remember { mutableStateOf(String.format(Locale.US, "%.2f", item.simulatedAmount)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Simulate ${item.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!item.isHypothetical) {
                    Text("Original amount: ${currencyFormat.format(item.originalAmount)}/mo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Simulated Monthly Amount ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Quick Adjustments:", style = MaterialTheme.typography.labelSmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(-50.0, -20.0, 20.0, 50.0).forEach { delta ->
                        OutlinedButton(
                            onClick = {
                                val cur = amountText.toDoubleOrNull() ?: item.simulatedAmount
                                // Prevent simulated costs from going below $0.
                                amountText = String.format(Locale.US, "%.2f", maxOf(0.0, cur + delta))
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text((if (delta > 0) "+" else "") + delta.toInt().toString(), fontSize = 11.sp) }
                    }
                }
                if (!item.isHypothetical) {
                    TextButton(
                        onClick = { amountText = String.format(Locale.US, "%.2f", item.originalAmount) },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Reset to Original") }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(amountText.toDoubleOrNull() ?: item.simulatedAmount); onDismiss() }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Popup dialog for adding a temporary hypothetical bill or debt to the What-If scenario. */
@Composable
fun AddHypotheticalExpenseDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, amount: Double, type: ObligationType, dueDay: Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ObligationType.BILL) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Hypothetical Expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Add a simulated bill or debt to see how it affects your monthly need, savings, and paycheck reserve.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Expense Name (e.g. New Rent, Gym)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = amountText, onValueChange = { amountText = it }, label = { Text("Monthly Amount ($)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == ObligationType.BILL, onClick = { type = ObligationType.BILL }, label = { Text("Recurring Bill") }, modifier = Modifier.weight(1f))
                    FilterChip(selected = type == ObligationType.DEBT, onClick = { type = ObligationType.DEBT }, label = { Text("Debt / Loan") }, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (name.isNotBlank() && amt > 0.0) {
                        onAdd(name.trim(), amt, type, 1)
                        onDismiss()
                    }
                },
                enabled = name.isNotBlank() && (amountText.toDoubleOrNull() ?: 0.0) > 0.0
            ) { Text("Add to Scenario") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
