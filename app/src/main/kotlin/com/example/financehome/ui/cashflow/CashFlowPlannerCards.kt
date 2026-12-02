package com.example.financehome.ui.cashflow

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.domain.WageEstimate
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CashFlowMonthlyOutlookCard(
    bills: List<Bill>,
    debts: List<Debt>,
    paycheckConfig: PaycheckConfig,
    wageEstimate: WageEstimate?,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier
) {
    var displayedMonth by remember { mutableStateOf(YearMonth.now()) }
    val anchorDate = remember(paycheckConfig.anchorPayDateEpochDay) {
        LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
    }

    val monthlyGlimpse = remember(displayedMonth, bills, debts, paycheckConfig, anchorDate, wageEstimate) {
        PaycheckCalculator.calculateMonthlyGlimpse(
            year = displayedMonth.year,
            month = displayedMonth.monthValue,
            bills = bills,
            debts = debts,
            config = paycheckConfig,
            anchorPayDate = anchorDate,
            currentTakeHomePay = wageEstimate?.effectiveTakeHomePay ?: paycheckConfig.typicalTakeHomePay
        )
    }

    val isCurrentMonth = displayedMonth == YearMonth.now()
    val isNetPositive = monthlyGlimpse.netSurplus >= 0
    val totalObligations = monthlyGlimpse.totalObligations
    val settledObligations = (totalObligations - monthlyGlimpse.unpaidObligations).coerceAtLeast(0.0)
    val settlementProgress = if (totalObligations > 0.0) {
        (settledObligations / totalObligations).toFloat().coerceIn(0f, 1f)
    } else 1f

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Text("Monthly Financial Outlook", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { displayedMonth = displayedMonth.minusMonths(1) }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                            Text(displayedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(onClick = { displayedMonth = displayedMonth.plusMonths(1) }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Next Month", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                            if (!isCurrentMonth) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { displayedMonth = YearMonth.now() }
                                ) {
                                    Text(
                                        text = "Today",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isNetPositive) ColorIncome.copy(alpha = 0.15f) else ColorExpense.copy(alpha = 0.15f)
                ) {
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(
                            text = if (isNetPositive) "NET SURPLUS" else "NET DEFICIT",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = if (isNetPositive) ColorIncome else ColorExpense
                        )
                        Text(
                            text = "${if (isNetPositive) "+" else ""}${currencyFormat.format(monthlyGlimpse.netSurplus)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isNetPositive) ColorIncome else ColorExpense
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlookMetricTile(
                    title = "Est. Income",
                    value = currencyFormat.format(monthlyGlimpse.estimatedIncome),
                    valueColor = ColorIncome,
                    dotColor = ColorIncome,
                    sub = "${monthlyGlimpse.payDaysCount} check${if (monthlyGlimpse.payDaysCount == 1) "" else "s"}",
                    modifier = Modifier.weight(1f)
                )
                OutlookMetricTile(
                    title = "Total Bills",
                    value = currencyFormat.format(monthlyGlimpse.totalBills),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    dotColor = ColorWarning,
                    sub = if (monthlyGlimpse.unpaidBills <= 0.001) "All settled" else "${currencyFormat.format(monthlyGlimpse.unpaidBills)} unpaid",
                    modifier = Modifier.weight(1f)
                )
                OutlookMetricTile(
                    title = "Total Debts",
                    value = currencyFormat.format(monthlyGlimpse.totalDebts),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    dotColor = ColorExpense,
                    sub = if (monthlyGlimpse.unpaidDebts <= 0.001) "All settled" else "${currencyFormat.format(monthlyGlimpse.unpaidDebts)} unpaid",
                    modifier = Modifier.weight(1f)
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Obligations Settlement", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
                        Text("${(settlementProgress * 100).toInt()}% settled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(
                        progress = { settlementProgress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (settlementProgress >= 1f) ColorIncome else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (monthlyGlimpse.unpaidObligations > 0.001) "Unpaid remaining: ${currencyFormat.format(monthlyGlimpse.unpaidObligations)}"
                            else "🎉 All monthly obligations paid!",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = if (monthlyGlimpse.unpaidObligations > 0.001) MaterialTheme.colorScheme.onSurfaceVariant else ColorIncome
                        )
                        Text(
                            text = if (isNetPositive) "Cash-flow positive" else "Deficit risk",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = if (isNetPositive) ColorIncome else ColorExpense
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OutlookMetricTile(
    title: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    dotColor: androidx.compose.ui.graphics.Color,
    sub: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = valueColor, maxLines = 1, softWrap = false)
        Spacer(modifier = Modifier.height(2.dp))
        Text(sub, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun CashFlowPaycheckPlannerCard(
    breakdown: PaycheckBreakdown,
    config: PaycheckConfig,
    safeToSpendStatus: SafeToSpendStatus,
    currencyFormat: NumberFormat,
    onEditPaycheck: () -> Unit,
    onToggleObligationPaid: (UpcomingObligationItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val dtf = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Paycheck Allocation", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
                IconButton(onClick = onEditPaycheck) {
                    Icon(Icons.Default.Settings, contentDescription = "Edit Schedule", tint = MaterialTheme.colorScheme.primary)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Cash Needed This Check", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(currencyFormat.format(breakdown.unpaidWindowObligationsTotal), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
                        Text(
                            "Unpaid Bills: ${currencyFormat.format(breakdown.unpaidWindowBillsTotal)} • Debts: ${currencyFormat.format(breakdown.unpaidWindowDebtsTotal)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Steady Fixed Reserve", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(currencyFormat.format(breakdown.perPaycheckReserve), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text("Equalized savings per check", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
                    }
                }
            }

            if (breakdown.obligationsDueInPeriod.isNotEmpty()) {
                Text("Due This Pay Cycle (${breakdown.obligationsDueInPeriod.size}):", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    breakdown.obligationsDueInPeriod.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f, fill = false)
                                ) {
                                    Checkbox(
                                        checked = item.isPaid,
                                        onCheckedChange = { onToggleObligationPaid(item) },
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = FontWeight.Medium,
                                                    textDecoration = if (item.isPaid) TextDecoration.LineThrough else null
                                                )
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = if (item.type == ObligationType.BILL) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                                else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                            ) {
                                                Text(
                                                    text = if (item.type == ObligationType.BILL) "BILL" else "DEBT",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp),
                                                    color = if (item.type == ObligationType.BILL) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Due ${item.dueDate.format(dtf)} • ${item.subtitle}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(currencyFormat.format(item.amount), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }

            if (breakdown.threePaycheckMonths.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                text = "3-Paycheck Bonus Months: ${breakdown.threePaycheckMonths.joinToString(", ")}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Pure surplus check with zero assigned fixed obligations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }
    }
}
