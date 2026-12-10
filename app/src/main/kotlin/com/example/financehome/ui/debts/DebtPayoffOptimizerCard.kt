/**
 * WHAT THIS FILE IS:
 * This is the "Debt Payoff Optimizer" card shown on the Debts filter of the Bills & Debt screen.
 * It lets the user pick an extra monthly payoff budget (like +$50, +$100, or a custom amount) and
 * compare **Debt Avalanche** vs. **Debt Snowball** side-by-side to see which strategy gets them
 * debt-free sooner or saves more interest.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads `MultiDebtComparison` (computed in `DebtsViewModel` via `DebtCalculator.compareMultiDebtPayoff`)
 *   and the user's chosen `PayoffStrategy` and `extraMonthlyPayoffBudget` from `DebtsCashFlowUiState`.
 * - Sends `onExtraChanged` and `onStrategySelected` callbacks back to `DebtsScreen`, which fires
 *   `DebtsCashFlowUiEvent.SetExtraMonthlyPayoffBudget` and `SetPayoffStrategy` into `DebtsViewModel`
 *   so the user's choice is saved in `BillRepository` and immediately re-tags the "#1 Focus" debt card.
 *
 * HOW SNOWBALL vs. AVALANCHE WORK:
 * - Both strategies pay required minimums on every debt each month, then put your extra budget onto
 *   one "#1 Target" debt. Whenever a debt hits $0, its old minimum payment rolls over into next month's
 *   attack pool!
 * - **Avalanche (Highest APR First)**: Attacks the highest interest-rate debt first—mathematically
 *   saves the most interest dollars.
 * - **Snowball (Lowest Balance First)**: Attacks the smallest balance first—gives faster psychological
 *   "paid off!" wins.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: `presetExtraAmounts` chip values (`0.0, 50.0, 100.0, 250.0, 500.0`), button labels,
 *   corner radii, and card spacing.
 * - LEAVE ALONE: State flags (`showComparisonSheet`, `showCustomExtraDialog`) and callback wiring.
 */
package com.example.financehome.ui.debts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.DebtCycleStatus
import com.example.financehome.domain.MultiDebtComparison
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.domain.StrategyPayoffResult
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

// Quick-tap extra monthly dollar presets shown as horizontal chips on the optimizer card.
private val presetExtraAmounts = listOf(0.0, 50.0, 100.0, 250.0, 500.0)

/**
 * Interactive card comparing Avalanche vs. Snowball payoff timelines for [comparison] using
 * [currentExtra] extra dollars per month.
 *
 * - [priorityDebtStatus]: The #1 debt currently targeted by [selectedStrategy].
 * - [availableFreeCashHint]: Optional free Safe-to-Spend cash suggested inside the Custom dialog.
 * - [onExtraChanged] / [onStrategySelected]: Callbacks wired to `DebtsViewModel.onEvent(...)`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtPayoffOptimizerCard(
    comparison: MultiDebtComparison,
    selectedStrategy: PayoffStrategy,
    priorityDebtStatus: DebtCycleStatus?,
    currentExtra: Double,
    availableFreeCashHint: Double = 0.0,
    currencyFormat: NumberFormat,
    onExtraChanged: (Double) -> Unit,
    onStrategySelected: (PayoffStrategy) -> Unit,
    modifier: Modifier = Modifier
) {
    // remember { mutableStateOf(...) } keeps popup open/closed state alive across screen redraws.
    var showComparisonSheet by remember { mutableStateOf(false) }
    var showCustomExtraDialog by remember { mutableStateOf(false) }

    val avalanche = comparison.avalancheResult
    val snowball = comparison.snowballResult
    // Whichever strategy charges fewer total interest dollars gets the green "SAVES" badge.
    val avalancheSavesMore = avalanche.totalInterestPaid <= snowball.totalInterestPaid
    val activeResult = if (selectedStrategy == PayoffStrategy.AVALANCHE) avalanche else snowball
    val activeLabel = if (selectedStrategy == PayoffStrategy.AVALANCHE) "Avalanche (Highest APR)" else "Snowball (Lowest Bal)"
    // Check if the user's current extra budget matches a preset chip or is a custom number.
    val isCustomAmount = presetExtraAmounts.none { abs(it - currentExtra) < 0.01 }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
    ) {
        // Column stacks the header, budget chips, side-by-side strategy cards, #1 target, and compare button vertically.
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Column {
                        Text("Debt Payoff Optimizer", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Text(
                            text = "Active plan: $activeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Extra monthly payment selector row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Extra Monthly Budget: ${currencyFormat.format(currentExtra)}/mo",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Tap Custom for any amount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // LazyRow creates a horizontally scrollable row of extra-budget FilterChips.
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(presetExtraAmounts) { amount ->
                        val selected = abs(currentExtra - amount) < 0.01
                        FilterChip(
                            selected = selected,
                            onClick = { onExtraChanged(amount) },
                            label = {
                                Text(
                                    if (amount == 0.0) "$0" else "+$${amount.toInt()}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = isCustomAmount,
                            onClick = { showCustomExtraDialog = true },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = {
                                Text(
                                    text = if (isCustomAmount) "+${currencyFormat.format(currentExtra)}" else "Custom",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }

            // Interactive strategy cards — Row places Avalanche and Snowball side-by-side (`weight(1f)` splits width 50/50).
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StrategyPreviewBox(
                    title = "Avalanche",
                    result = avalanche,
                    isBest = avalancheSavesMore,
                    isSelected = selectedStrategy == PayoffStrategy.AVALANCHE,
                    currencyFormat = currencyFormat,
                    onClick = { onStrategySelected(PayoffStrategy.AVALANCHE) },
                    modifier = Modifier.weight(1f)
                )
                StrategyPreviewBox(
                    title = "Snowball",
                    result = snowball,
                    isBest = !avalancheSavesMore,
                    isSelected = selectedStrategy == PayoffStrategy.SNOWBALL,
                    currencyFormat = currencyFormat,
                    onClick = { onStrategySelected(PayoffStrategy.SNOWBALL) },
                    modifier = Modifier.weight(1f)
                )
            }

            // #1 Target Callout: finds the matching milestone in the active plan to show when the #1 debt clears.
            if (priorityDebtStatus != null) {
                val targetMilestone = activeResult.milestones.firstOrNull { it.debtId == priorityDebtStatus.debt.id }
                val targetDateStr = targetMilestone?.let { " • Target payoff ${formatPayoffDate(it.payoffDateMillis)}" }.orEmpty()
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.TrackChanges, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Text(
                            text = "#1 Focus: ${priorityDebtStatus.debt.name}$targetDateStr",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            FilledTonalButton(
                onClick = { showComparisonSheet = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Compare Snowball vs. Avalanche (${activeResult.milestones.size} debts)")
            }
        }
    }

    if (showComparisonSheet) {
        DebtStrategyComparisonSheet(
            comparison = comparison,
            initialStrategy = selectedStrategy,
            currencyFormat = currencyFormat,
            onStrategySelected = onStrategySelected,
            onDismiss = { showComparisonSheet = false }
        )
    }

    if (showCustomExtraDialog) {
        CustomExtraPaymentDialog(
            title = "Custom Extra Monthly Budget",
            subtitle = "Enter the total extra monthly amount to roll into your ${selectedStrategy.name.lowercase().replaceFirstChar { it.uppercase() }} plan.",
            initialAmount = currentExtra,
            freeCashHint = availableFreeCashHint,
            currencyFormat = currencyFormat,
            onApply = { amount ->
                onExtraChanged(amount)
                showCustomExtraDialog = false
            },
            onDismiss = { showCustomExtraDialog = false }
        )
    }
}

/**
 * Reusable popup dialog for typing any custom extra monthly debt payment amount.
 * Shared by both `DebtPayoffOptimizerCard` (multi-debt plan) and `DebtDetailScreen` (single debt).
 */
@Composable
fun CustomExtraPaymentDialog(
    title: String,
    subtitle: String,
    initialAmount: Double,
    freeCashHint: Double = 0.0,
    currencyFormat: NumberFormat,
    onApply: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    // Keeps the text the user is currently typing inside the input box.
    var text by remember { mutableStateOf(String.format(Locale.US, "%.2f", initialAmount)) }
    val parsed = text.toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Extra Monthly Payment ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // If the user has >= $10 of free Safe-to-Spend cash this cycle, offer a 1-tap fill button.
                if (freeCashHint >= 10.0) {
                    OutlinedButton(
                        onClick = { text = String.format(Locale.US, "%.2f", freeCashHint) },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Use Available Cycle Cash (${currencyFormat.format(freeCashHint)})", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (parsed != null && parsed >= 0.0) onApply(parsed) },
                enabled = parsed != null && parsed >= 0.0
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Compact clickable tile inside `DebtPayoffOptimizerCard` summarizing one strategy's debt-free
 * date, total interest paid, and interest saved compared to paying minimums only.
 */
@Composable
private fun StrategyPreviewBox(
    title: String,
    result: StrategyPayoffResult,
    isBest: Boolean,
    isSelected: Boolean,
    currencyFormat: NumberFormat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val border = when {
        isSelected -> BorderStroke(1.8.dp, MaterialTheme.colorScheme.primary)
        isBest -> BorderStroke(1.2.dp, ColorIncome.copy(alpha = 0.7f))
        else -> null
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
        border = border,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                    }
                    Text(title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
                if (isBest) {
                    Surface(shape = RoundedCornerShape(4.dp), color = ColorIncome.copy(alpha = 0.16f)) {
                        Text(
                            "SAVES",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                            color = ColorIncome,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Text(
                text = if (result.totalMonths > 0) formatPayoffDate(result.debtFreeDateMillis) else if (result.totalMonths == 0 && result.milestones.isEmpty()) "No active debt" else "N/A",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold),
                color = ColorIncome
            )
            Text(
                text = "Int: ${currencyFormat.format(result.totalInterestPaid)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Saved: +${currencyFormat.format(result.totalInterestSavedVsMinimum)}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = ColorIncome
            )
        }
    }
}

/**
 * Full-height modal bottom sheet showing a detailed Snowball vs. Avalanche breakdown:
 * debt-free date, years/months total, total interest vs. minimums-only baseline, and the ordered
 * payoff milestone sequence (`1`, `2`, `3`...) showing when each account gets wiped out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtStrategyComparisonSheet(
    comparison: MultiDebtComparison,
    initialStrategy: PayoffStrategy = PayoffStrategy.AVALANCHE,
    currencyFormat: NumberFormat,
    onStrategySelected: (PayoffStrategy) -> Unit = {},
    onDismiss: () -> Unit
) {
    // Remember which tab is currently open in the sheet; tapping a tab also updates the saved strategy.
    var selectedStrategy by remember(initialStrategy) { mutableStateOf(initialStrategy) }
    val activeResult = if (selectedStrategy == PayoffStrategy.AVALANCHE) comparison.avalancheResult else comparison.snowballResult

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Snowball vs. Avalanche Comparison",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )

            // Switcher tabs between Debt Avalanche and Debt Snowball
            PrimaryTabRow(
                selectedTabIndex = selectedStrategy.ordinal,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.clip(RoundedCornerShape(10.dp))
            ) {
                Tab(
                    selected = selectedStrategy == PayoffStrategy.AVALANCHE,
                    onClick = {
                        selectedStrategy = PayoffStrategy.AVALANCHE
                        onStrategySelected(PayoffStrategy.AVALANCHE)
                    },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                            Text("Debt Avalanche", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text("Highest APR First", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                )
                Tab(
                    selected = selectedStrategy == PayoffStrategy.SNOWBALL,
                    onClick = {
                        selectedStrategy = PayoffStrategy.SNOWBALL
                        onStrategySelected(PayoffStrategy.SNOWBALL)
                    },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                            Text("Debt Snowball", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text("Lowest Balance First", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                )
            }

            // Summary card for the currently selected tab
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("DEBT-FREE DATE", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.outline)
                            Text(
                                text = if (activeResult.totalMonths > 0) formatPayoffDate(activeResult.debtFreeDateMillis) else if (activeResult.totalMonths == 0) "Debt-Free!" else "Never",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, color = ColorIncome)
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("TOTAL TIME", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.outline)
                            // Convert total months into years + leftover months (e.g. 26 mo -> 2y 2m).
                            val yrs = activeResult.totalMonths / 12
                            val mos = activeResult.totalMonths % 12
                            Text(
                                text = if (activeResult.totalMonths > 0) (if (yrs > 0) "${yrs}y ${mos}m" else "${mos} months") else if (activeResult.totalMonths == 0) "0 mo" else "N/A",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Total Interest Paid", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(currencyFormat.format(activeResult.totalInterestPaid), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Interest Saved vs Minimums", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "+${currencyFormat.format(activeResult.totalInterestSavedVsMinimum)}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, color = ColorIncome)
                            )
                        }
                    }
                }
            }

            // Step-by-step payoff order list showing which debt finishes in which month
            if (activeResult.milestones.isNotEmpty()) {
                Text("Payoff Sequence & Milestones", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                activeResult.milestones.forEachIndexed { idx, milestone ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${idx + 1}", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Column {
                                Text(milestone.debtName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                Text("Month ${milestone.payoffMonth} (${formatPayoffDate(milestone.payoffDateMillis)})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                        }
                        Text("Int: ${currencyFormat.format(milestone.totalInterestPaid)}", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }

            // Baseline footer comparing against paying only minimum payments with $0 extra
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
                Text(
                    text = if (comparison.minimumOnlyTotalMonths > 0) {
                        "Minimums only: ${comparison.minimumOnlyTotalMonths} months (${currencyFormat.format(comparison.minimumOnlyTotalInterest)} interest)."
                    } else {
                        "Minimums only: Payments don't cover interest on some debts."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}
