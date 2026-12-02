package com.example.financehome.ui.debts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.MultiDebtComparison
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.domain.StrategyPayoffResult
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat

/**
 * High-level Debt Payoff Optimizer summary card following Progressive Disclosure:
 * shows recommended Avalanche vs. Snowball outcome and extra budget quick-chips,
 * with a button to open the full Snowball vs. Avalanche Strategy Modal Sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtPayoffOptimizerCard(
    comparison: MultiDebtComparison,
    currentExtra: Double,
    currencyFormat: NumberFormat,
    onExtraChanged: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    var showComparisonSheet by remember { mutableStateOf(false) }

    val avalanche = comparison.avalancheResult
    val snowball = comparison.snowballResult
    val avalancheSavesMore = avalanche.totalInterestPaid <= snowball.totalInterestPaid
    val recommended = if (avalancheSavesMore) avalanche else snowball
    val recLabel = if (avalancheSavesMore) "Avalanche (Highest APR)" else "Snowball (Lowest Bal)"

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Column {
                        Text("Debt Payoff Optimizer", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Text(
                            text = "Best pace: $recLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Extra Monthly Budget: ${currencyFormat.format(currentExtra)}/mo",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.0, 50.0, 100.0, 250.0, 500.0).forEach { amount ->
                        FilterChip(
                            selected = currentExtra == amount,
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
                }
            }

            // Concise side-by-side KPI strip
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StrategyPreviewBox(
                    title = "Avalanche",
                    result = avalanche,
                    isBest = avalancheSavesMore,
                    currencyFormat = currencyFormat,
                    modifier = Modifier.weight(1f)
                )
                StrategyPreviewBox(
                    title = "Snowball",
                    result = snowball,
                    isBest = !avalancheSavesMore,
                    currencyFormat = currencyFormat,
                    modifier = Modifier.weight(1f)
                )
            }

            FilledTonalButton(
                onClick = { showComparisonSheet = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Compare Snowball vs. Avalanche (${recommended.milestones.size} debts)")
            }
        }
    }

    if (showComparisonSheet) {
        DebtStrategyComparisonSheet(
            comparison = comparison,
            currencyFormat = currencyFormat,
            onDismiss = { showComparisonSheet = false }
        )
    }
}

@Composable
private fun StrategyPreviewBox(
    title: String,
    result: StrategyPayoffResult,
    isBest: Boolean,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (isBest) BorderStroke(1.5.dp, ColorIncome) else null,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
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
                text = if (result.totalMonths > 0) formatPayoffDate(result.debtFreeDateMillis) else "N/A",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtStrategyComparisonSheet(
    comparison: MultiDebtComparison,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit
) {
    var selectedStrategy by remember { mutableStateOf(PayoffStrategy.AVALANCHE) }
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

            TabRow(
                selectedTabIndex = selectedStrategy.ordinal,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.clip(RoundedCornerShape(10.dp))
            ) {
                Tab(
                    selected = selectedStrategy == PayoffStrategy.AVALANCHE,
                    onClick = { selectedStrategy = PayoffStrategy.AVALANCHE },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                            Text("Debt Avalanche", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text("Highest APR First", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                )
                Tab(
                    selected = selectedStrategy == PayoffStrategy.SNOWBALL,
                    onClick = { selectedStrategy = PayoffStrategy.SNOWBALL },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                            Text("Debt Snowball", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text("Lowest Balance First", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                )
            }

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
                                text = if (activeResult.totalMonths > 0) formatPayoffDate(activeResult.debtFreeDateMillis) else "Never",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, color = ColorIncome)
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("TOTAL TIME", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.outline)
                            val yrs = activeResult.totalMonths / 12
                            val mos = activeResult.totalMonths % 12
                            Text(
                                text = if (activeResult.totalMonths > 0) (if (yrs > 0) "${yrs}y ${mos}m" else "${mos} months") else "N/A",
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
