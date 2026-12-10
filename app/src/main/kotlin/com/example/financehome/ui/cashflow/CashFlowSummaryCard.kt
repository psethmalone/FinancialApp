/**
 * ============================================================================
 * CashFlowSummaryCard.kt — Compact Paycheck & Safe-to-Spend Summary Card
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * A streamlined summary card that puts your next payday countdown, expected
 * paycheck deposit (including overtime or travel pay), Fixed Reserve for bills,
 * Initial Cushion, and live Safe-to-Spend progress gauge in one place. Tapping
 * the Safe-to-Spend section opens the step-by-step formula breakdown sheet.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Receives pre-computed data objects (`PaycheckBreakdown`, `WageEstimate`,
 *   `SafeToSpendStatus`) from `DebtsViewModel` via a parent screen.
 * - Forwards user taps (`onEditPaycheck`, `onConfigureThreshold`,
 *   `onSafeToSpendClick`) back to the parent screen so it can open dialogs or
 *   `SafeToSpendBreakdownSheet`.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Text labels ("Next Payday:", "Expected Deposit", "Fixed Reserve",
 *   "Initial Cushion", "Full Formula Breakdown ›"), badge labels ("HEALTHY",
 *   "LOW CUSHION", "DEFICIT STOP"), padding, and rounded corner sizes.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - The `cushionRemainingFraction` progress-bar division and `coerceIn(0f, 1f)`
 *   clamping (prevents invalid progress bar values).
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.WageEstimate
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Consolidated Cash Flow Summary Card combining Payday Countdown, Expected Deposit,
 * Fixed Reserve, Initial Cushion, and Safe-to-Spend Gauge with Progressive Disclosure
 * into the full formula breakdown modal bottom sheet.
 *
 * Inputs:
 * - [breakdown]: Current pay cycle totals (pay date, days left, per-paycheck reserve).
 * - [config]: Pay frequency and schedule configuration.
 * - [wageEstimate]: Current period's estimated pay (with overtime/holiday hours).
 * - [baselineEstimate]: Standard-hours pay estimate used as a "Base:" comparison.
 * - [safeToSpendStatus]: Remaining Safe-to-Spend, daily pace, and alert level.
 * - [travelExtraIncluded]: Extra travel/per-diem pay folded into this paycheck.
 * - [onEditPaycheck], [onConfigureThreshold], [onSafeToSpendClick]: Parent callbacks.
 */
@Composable
fun CashFlowSummaryCard(
    breakdown: PaycheckBreakdown,
    config: PaycheckConfig,
    wageEstimate: WageEstimate,
    baselineEstimate: WageEstimate,
    safeToSpendStatus: SafeToSpendStatus,
    travelExtraIncluded: Double = 0.0,
    currencyFormat: NumberFormat,
    onEditPaycheck: () -> Unit,
    onConfigureThreshold: () -> Unit,
    onSafeToSpendClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Format the next payday date once and reuse it unless `currentPayDate` changes.
    val dtf = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    val nextPayDateStr = remember(breakdown.currentPayDate, dtf) { breakdown.currentPayDate.format(dtf) }
    // Color-code the Safe-to-Spend number and progress bar by alert level.
    val safeColor = when (safeToSpendStatus.alertLevel) {
        SafeToSpendAlertLevel.DEFICIT_STOP -> MaterialTheme.colorScheme.error
        SafeToSpendAlertLevel.LOW_WARNING -> ColorWarning
        SafeToSpendAlertLevel.HEALTHY -> ColorIncome
    }
    val statusBadge = when (safeToSpendStatus.alertLevel) {
        SafeToSpendAlertLevel.DEFICIT_STOP -> "DEFICIT STOP"
        SafeToSpendAlertLevel.LOW_WARNING -> "LOW CUSHION"
        SafeToSpendAlertLevel.HEALTHY -> "HEALTHY"
    }
    // Calculate how much of the starting cushion is still unspent (from 0.0 to 1.0)
    // for the LinearProgressIndicator gauge below.
    val cushionRemainingFraction = if (safeToSpendStatus.initialSafeToSpend > 0.0) {
        (safeToSpendStatus.remainingSafeToSpend / safeToSpendStatus.initialSafeToSpend)
            .toFloat()
            .coerceIn(0f, 1f)
    } else if (safeToSpendStatus.remainingSafeToSpend >= 0.0) {
        1f
    } else {
        0f
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Next Payday Countdown + Paycheck Settings trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Event,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Next Payday: $nextPayDateStr",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "${config.frequency.displayName} cycle",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onEditPaycheck,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Pay Schedule",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = if (breakdown.daysUntilPay == 0L) "TODAY!" else "${breakdown.daysUntilPay}d left",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Key Pillars Strip: Expected Deposit | Fixed Reserve | Initial Cushion
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (wageEstimate.overtimeHours > 0.0) "Deposit (+OT)" else "Expected Deposit",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currencyFormat.format(breakdown.currentTakeHomePay),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (travelExtraIncluded > 0.0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FlightTakeoff,
                                    contentDescription = null,
                                    tint = ColorIncome,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "+${currencyFormat.format(travelExtraIncluded)} travel",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                    color = ColorIncome
                                )
                            }
                        } else {
                            Text(
                                text = "Base: ${currencyFormat.format(baselineEstimate.effectiveTakeHomePay)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Fixed Reserve",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currencyFormat.format(breakdown.perPaycheckReserve),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = ColorExpense
                        )
                        Text(
                            text = "Bills & Debt Min",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = MaterialTheme.colorScheme.outline
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "Initial Cushion",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currencyFormat.format(safeToSpendStatus.initialSafeToSpend),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Spent: ${currencyFormat.format(safeToSpendStatus.spentThisCycle)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            // Safe-to-Spend Live Burn Section (Tap to open Progressive Disclosure Breakdown Sheet)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onSafeToSpendClick)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Safe-to-Spend",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Safe-to-Spend formula breakdown",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        IconButton(
                            onClick = onConfigureThreshold,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Alert Thresholds",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    Surface(shape = RoundedCornerShape(8.dp), color = safeColor) {
                        Text(
                            text = statusBadge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = currencyFormat.format(safeToSpendStatus.remainingSafeToSpend),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = safeColor
                        )
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        if (safeToSpendStatus.daysRemainingInCycle > 0 && safeToSpendStatus.remainingSafeToSpend > 0) {
                            Text(
                                text = "${currencyFormat.format(safeToSpendStatus.dailyPace)}/day pace",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "Full Formula Breakdown ›",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { cushionRemainingFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = safeColor,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                )
            }
        }
    }
}
