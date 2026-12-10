/**
 * What this file is:
 * This file draws the pop-up bottom sheet (`TravelVaultRecordDetailSheet`) that opens when you tap
 * any booking/ID card in the `Travel Vault` tab (Flight, Hotel, Car Rental, Loyalty ID, or Other).
 * It shows copyable Yard #, Confirmation/PNR, and Ticket/KTN codes, plus the matching receipt-backed
 * expenses tied to that deployment.
 *
 * How it connects to the rest of the app:
 * - Called directly from `TravelScreen.kt` when `inspectingVaultRecord` is selected.
 * - Receives `receiptedDeploymentExpenses`, which `TravelViewModel` pre-filtered using
 *   `TravelCalculator.filterReceiptedVaultExpenses(...)` (matching Deployment/Trip Name or Yard #,
 *   with an attached receipt photo, in qualifying categories like Gas, Airfare, Laundry, plus Hotel
 *   on hotel cards or Rental Car on car-rental cards).
 * - Tapping an expense card calls `onInspectExpense`, opening `TravelExpenseDetailSheet` in `TravelScreen.kt`.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to edit: helper tip text, badge colors, date format (`"MMM d, yyyy"`), and padding (`dp`).
 * - Leave alone: callback parameters (`onCopy`, `onEditRecord`, `onInspectExpense`) and `rememberModalBottomSheetState`.
 */
package com.example.financehome.ui.travel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Detail bottom sheet shown when tapping a Travel Vault record. Displays copyable booking
 * identifiers, deployment/yard metadata, and strictly the receipt-backed Gas, Airfare, and
 * Laundry expenses tied to that deployment.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TravelVaultRecordDetailSheet(
    record: TravelInfoRecordEntity,
    receiptedDeploymentExpenses: List<RefundableExpenseEntity>,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onCopy: (String, String) -> Unit,
    onEditRecord: () -> Unit,
    onInspectExpense: (RefundableExpenseEntity) -> Unit
) {
    // Sheet controller (`skipPartiallyExpanded = true` opens the bottom sheet all the way up immediately).
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // `remember` caches the date formatter and total so they aren't rebuilt on every frame.
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    val type = remember(record.recordType) { TravelInfoType.fromString(record.recordType) }
    val totalQualifying = remember(receiptedDeploymentExpenses) {
        receiptedDeploymentExpenses.sumOf { it.amount }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        // `Column` stacks the header, deployment chips, copyable codes, and linked receipts vertically.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = record.title.ifBlank { type.label },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    val subtitle = listOfNotNull(
                        type.label,
                        record.providerName.takeIf { it.isNotBlank() },
                        record.travelDateText.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onEditRecord,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit")
                }
            }

            // `FlowRow` places the Deployment and Yard # pills side-by-side and wraps neatly if narrow.
            if (!record.tripName.isNullOrBlank() || !record.yardNumber.isNullOrBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    record.tripName?.takeIf { it.isNotBlank() }?.let { trip ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "Deployment: $trip",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    record.yardNumber?.takeIf { it.isNotBlank() }?.let { yard ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Yard #$yard",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // One-tap copyable fields using the shared `CopyableFieldRow` helper from TravelScreen.kt.
            if (record.yardNumber?.isNotBlank() == true) {
                CopyableFieldRow(
                    label = "Yard Number",
                    value = record.yardNumber,
                    onCopy = { onCopy("Yard #", record.yardNumber) }
                )
            }
            if (record.confirmationCode.isNotBlank()) {
                CopyableFieldRow(
                    label = "Confirmation / PNR",
                    value = record.confirmationCode,
                    onCopy = { onCopy("Confirmation", record.confirmationCode) }
                )
            }
            if (record.ticketNumber.isNotBlank()) {
                CopyableFieldRow(
                    label = if (type == TravelInfoType.LOYALTY_ID) "ID / KTN / Member #" else "Ticket Number",
                    value = record.ticketNumber,
                    onCopy = { onCopy("Ticket / ID", record.ticketNumber) }
                )
            }
            if (record.secondaryDetails.isNotBlank()) {
                Text(
                    text = record.secondaryDetails,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!record.notes.isNullOrBlank()) {
                Text(
                    text = record.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Deployment Receipted Expenses",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = when (type) {
                            TravelInfoType.HOTEL -> "Gas, Airfare, Laundry & Hotel with attached receipts"
                            TravelInfoType.CAR_RENTAL -> "Gas, Airfare, Laundry & Rental Car with attached receipts"
                            else -> "Gas, Airfare & Laundry with attached receipts"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (receiptedDeploymentExpenses.isNotEmpty()) {
                    Text(
                        text = currencyFormat.format(totalQualifying),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // If neither Deployment Name nor Yard # is set, show a helpful tip explaining how auto-linking works.
            if (record.tripName.isNullOrBlank() && record.yardNumber.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tip: Tap Edit to assign a Deployment / Trip Name and Yard # so matching receipted expenses appear automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // List each qualifying receipt-backed expense; tapping opens full receipt/edit view (`TravelExpenseDetailSheet`).
            if (receiptedDeploymentExpenses.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "No qualifying receipted expenses",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Only Gas, Airfare, and Laundry expenses linked via Deployment Name or Yard # with an attached receipt appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                receiptedDeploymentExpenses.forEach { expense ->
                    val statusColor = when (expense.status) {
                        RefundableStatus.REIMBURSED -> ColorIncome
                        RefundableStatus.SUBMITTED -> MaterialTheme.colorScheme.primary
                        else -> ColorWarning
                    }
                    Card(
                        onClick = { onInspectExpense(expense) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = expense.merchant,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                val meta = listOfNotNull(
                                    expense.category,
                                    dateFormat.format(Date(expense.expenseDateMillis)),
                                    expense.yardNumber?.let { "Yard #$it" },
                                    expense.confirmationCode?.let { "Conf $it" },
                                    expense.ticketNumber?.let { "Tkt $it" }
                                ).joinToString(" • ")
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = ColorIncome.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = "Receipt",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                            color = ColorIncome,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = statusColor.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = expense.status,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = statusColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = currencyFormat.format(expense.amount),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = "Inspect expense",
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
