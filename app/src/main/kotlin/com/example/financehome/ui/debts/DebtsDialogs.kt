/**
 * WHAT THIS FILE IS:
 * This file holds every popup dialog (`AlertDialog` / `DatePickerDialog`) used to create, edit,
 * pay, or delete recurring bills and debt accounts on the Bills & Debt and Debt Detail screens.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by `DebtsScreen` and `DebtDetailScreen` when the user taps `+`, `Edit`, `Pay Bill`,
 *   `Pay Debt`, or `Delete`.
 * - Each dialog keeps temporary form typing inside `remember { mutableStateOf(...) }` until the
 *   user taps Save/Confirm, then hands the clean values back via a callback (`onSave`, `onConfirm`)
 *   so `DebtsViewModel` can persist them.
 * - `PayDebtDialog` calls `DebtCalculator.estimateLumpSumPaymentImpact(...)` live as you type so
 *   you can immediately preview how much interest or time a lump-sum payment saves!
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: `billCategories` list, placeholder examples (`"e.g. Rent, Electric, Geico"`), quick
 *   debt extra amounts (`+25.0`, `+50.0`, `+100.0`), and button text labels.
 * - LEAVE ALONE: Validation rules (`1..31`, `> 0.0`), UTC epoch-day date conversion in
 *   `BillEditorDialog` (Material's `DatePicker` works in UTC midnight), and callback signatures.
 */
package com.example.financehome.ui.debts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Payment
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.domain.DebtCalculator
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.transactions.AddCustomCategoryDialog
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// Preset category chips shown inside AddBillDialog and EditBillDialog.
private val billCategories = listOf(
    "Housing",
    "Utilities",
    "Insurance",
    "Phone/Internet",
    "Subscriptions",
    "Other"
)

/**
 * Popup form for creating a brand-new recurring bill (delegates to shared [BillEditorDialog]).
 */
@Composable
fun AddBillDialog(
    onDismiss: () -> Unit,
    onAddBill: (
        name: String,
        amount: Double,
        dueDay: Int,
        category: String,
        isAutoPay: Boolean,
        notes: String?,
        recurrence: BillRecurrence,
        nextDueDateEpochDay: Long
    ) -> Unit
) {
    BillEditorDialog(
        title = "Add Recurring Bill",
        confirmLabel = "Add Bill",
        initialName = "",
        initialAmount = null,
        initialDueDay = null,
        initialCategory = "Housing",
        initialAutoPay = false,
        initialNotes = "",
        initialRecurrence = BillRecurrence.MONTHLY,
        initialNextDueDate = LocalDate.now(),
        onDismiss = onDismiss,
        onSave = onAddBill
    )
}

/**
 * Popup form for editing an existing [bill] (pre-fills all fields and optionally shows Delete).
 */
@Composable
fun EditBillDialog(
    bill: Bill,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        amount: Double,
        dueDay: Int,
        category: String,
        isAutoPay: Boolean,
        notes: String?,
        recurrence: BillRecurrence,
        nextDueDateEpochDay: Long
    ) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    BillEditorDialog(
        title = "Edit Recurring Bill",
        confirmLabel = "Save Changes",
        initialName = bill.name,
        initialAmount = bill.amount,
        initialDueDay = bill.dueDayOfMonth,
        initialCategory = bill.category.ifBlank { "Other" },
        initialAutoPay = bill.isAutoPay,
        initialNotes = bill.notes.orEmpty(),
        initialRecurrence = bill.recurrence,
        initialNextDueDate = bill.getEffectiveNextDueDate(),
        onDismiss = onDismiss,
        onSave = onSave,
        onDelete = onDelete
    )
}

/**
 * Shared bill form dialog used by both [AddBillDialog] and [EditBillDialog].
 *
 * Supports Monthly bills (day 1-31) as well as Weekly, Bi-Weekly, and Yearly bills (which use
 * an exact Next Due Date calendar picker and display a monthly reserve average preview).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BillEditorDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialAmount: Double?,
    initialDueDay: Int?,
    initialCategory: String,
    initialAutoPay: Boolean,
    initialNotes: String,
    initialRecurrence: BillRecurrence,
    initialNextDueDate: LocalDate,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        amount: Double,
        dueDay: Int,
        category: String,
        isAutoPay: Boolean,
        notes: String?,
        recurrence: BillRecurrence,
        nextDueDateEpochDay: Long
    ) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    // Temporary text/toggle state kept while the user fills out the popup form.
    var name by remember { mutableStateOf(initialName) }
    var amountText by remember {
        mutableStateOf(initialAmount?.let { String.format(Locale.US, "%.2f", it) }.orEmpty())
    }
    var dueDayText by remember { mutableStateOf(initialDueDay?.toString().orEmpty()) }
    var customBillCategories by remember {
        mutableStateOf(
            if (initialCategory.isNotBlank() && billCategories.none { it.equals(initialCategory, ignoreCase = true) }) {
                listOf(initialCategory)
            } else emptyList()
        )
    }
    var selectedCategory by remember {
        mutableStateOf(initialCategory.ifBlank { "Other" })
    }
    var showAddBillCategoryDialog by remember { mutableStateOf(false) }
    var isAutoPay by remember { mutableStateOf(initialAutoPay) }
    var notes by remember { mutableStateOf(initialNotes) }
    var selectedRecurrence by remember { mutableStateOf(initialRecurrence) }
    var selectedNextDueDate by remember { mutableStateOf(initialNextDueDate) }
    var showDueDatePicker by remember { mutableStateOf(false) }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US) }

    val amountVal = amountText.toDoubleOrNull()
    val dueDayInt = if (selectedRecurrence == BillRecurrence.MONTHLY) {
        dueDayText.toIntOrNull() ?: 1
    } else {
        selectedNextDueDate.dayOfMonth
    }
    val isDueDayValid = selectedRecurrence != BillRecurrence.MONTHLY || (dueDayText.toIntOrNull() ?: 1) in 1..31
    // Only enable the Save/Add button once name, positive amount, and valid due day are entered.
    val isValid = name.isNotBlank() && (amountVal ?: 0.0) > 0.0 && isDueDayValid

    // Preview how much this bill costs per month on average (e.g., bi-weekly = 26 checks / 12 months).
    val monthlyNormalizedPreview = remember(amountVal, selectedRecurrence) {
        val raw = amountVal ?: 0.0
        when (selectedRecurrence) {
            BillRecurrence.MONTHLY -> raw
            BillRecurrence.BI_WEEKLY -> raw * 26.0 / 12.0
            BillRecurrence.WEEKLY -> raw * 52.0 / 12.0
            BillRecurrence.YEARLY -> raw / 12.0
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Bill Name") },
                    placeholder = { Text("e.g. Rent, Electric, Geico") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("Amount ($)") },
                        placeholder = { Text("120.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedRecurrence == BillRecurrence.MONTHLY) {
                        OutlinedTextField(
                            value = dueDayText,
                            onValueChange = { dueDayText = it.filter { ch -> ch.isDigit() }.take(2) },
                            label = { Text("Due Day (1-31)") },
                            placeholder = { Text("1") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Frequency chips (Monthly, Bi-Weekly, Weekly, Yearly) laid out 2 per row
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Frequency", style = MaterialTheme.typography.labelMedium)
                    BillRecurrence.entries.chunked(2).forEach { rowRecs ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowRecs.forEach { rec ->
                                FilterChip(
                                    selected = selectedRecurrence == rec,
                                    onClick = { selectedRecurrence = rec },
                                    label = {
                                        Text(
                                            text = rec.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    if (selectedRecurrence != BillRecurrence.MONTHLY && (amountVal ?: 0.0) > 0.0) {
                        Text(
                            text = "Monthly reserve average: ~${currencyFormat.format(monthlyNormalizedPreview)}/mo",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Non-monthly bills need an exact Next Due Date anchor so the app knows which week/year to count.
                if (selectedRecurrence != BillRecurrence.MONTHLY) {
                    OutlinedCard(
                        onClick = { showDueDatePicker = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Next Due Date", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = selectedNextDueDate.format(dateFormatter),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                            Icon(Icons.Default.CalendarToday, contentDescription = "Pick Date", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Category", style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { showAddBillCategoryDialog = true }) {
                            Text("+ Custom", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    (billCategories + customBillCategories).chunked(2).forEach { rowCats ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowCats.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = cat },
                                    label = {
                                        Text(
                                            text = cat,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowCats.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (showAddBillCategoryDialog) {
                    AddCustomCategoryDialog(
                        existingCategoryNames = billCategories + customBillCategories,
                        showDiscretionarySwitch = false,
                        onDismiss = { showAddBillCategoryDialog = false },
                        onConfirm = { newName, _, _ ->
                            if ((billCategories + customBillCategories).none { it.equals(newName, ignoreCase = true) }) {
                                customBillCategories = customBillCategories + newName
                            }
                            selectedCategory = newName
                            showAddBillCategoryDialog = false
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Pay Enabled", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Drafts automatically on due date",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = isAutoPay, onCheckedChange = { isAutoPay = it })
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    placeholder = { Text("Account info, login hint, or budget note") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                if (onDelete != null) {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete Bill")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = amountText.toDoubleOrNull() ?: return@Button
                    val nextEpoch = if (selectedRecurrence != BillRecurrence.MONTHLY) {
                        selectedNextDueDate.toEpochDay()
                    } else {
                        0L
                    }
                    onSave(
                        name.trim(),
                        amount,
                        dueDayInt.coerceIn(1, 31),
                        selectedCategory,
                        isAutoPay,
                        notes.trim().takeIf { it.isNotEmpty() },
                        selectedRecurrence,
                        nextEpoch
                    )
                },
                enabled = isValid
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    // Material's DatePicker stores dates at UTC midnight, so we convert to/from ZoneOffset.UTC
    // to prevent off-by-one-day timezone shifts.
    if (showDueDatePicker) {
        val initialUtcMillis = remember(selectedNextDueDate) {
            selectedNextDueDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showDueDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            selectedNextDueDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        showDueDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDueDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

/** Confirmation popup before permanently removing [billName] from recurring bills. */
@Composable
fun DeleteBillConfirmDialog(
    billName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Bill?") },
        text = { Text("Remove \"$billName\" from your recurring bills? Past payment transactions will remain in Cash Flow.") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Popup form for adding a new debt account (name, balance, APR %, minimum payment, due day, type).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDebtDialog(
    onDismiss: () -> Unit,
    onAddDebt: (name: String, balance: Double, apr: Double, minPayment: Double, type: DebtType, dueDay: Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var balanceText by remember { mutableStateOf("") }
    var aprText by remember { mutableStateOf("") }
    var minPaymentText by remember { mutableStateOf("") }
    var dueDayText by remember { mutableStateOf("15") }
    var selectedType by remember { mutableStateOf(DebtType.CREDIT_CARD) }

    val dueDayInt = dueDayText.toIntOrNull() ?: 15
    val isValid = name.isNotBlank() &&
        (balanceText.toDoubleOrNull() ?: 0.0) > 0.0 &&
        (aprText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (minPaymentText.toDoubleOrNull() ?: 0.0) > 0.0 &&
        dueDayInt in 1..31

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Debt Account") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Debt Name") }, placeholder = { Text("e.g. Chase Freedom, Auto Loan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = balanceText, onValueChange = { balanceText = it }, label = { Text("Current Balance ($)") }, placeholder = { Text("5000.00") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = aprText, onValueChange = { aprText = it }, label = { Text("APR %") }, placeholder = { Text("21.99") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minPaymentText, onValueChange = { minPaymentText = it }, label = { Text("Min Pay ($)") }, placeholder = { Text("150.00") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = dueDayText, onValueChange = { dueDayText = it.filter { ch -> ch.isDigit() }.take(2) }, label = { Text("Payment Due Day of Month (1-31)") }, placeholder = { Text("15") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Debt Type", style = MaterialTheme.typography.labelMedium)
                listOf(
                    listOf(DebtType.CREDIT_CARD to "Credit Card", DebtType.LOAN to "Loan"),
                    listOf(DebtType.MORTGAGE to "Mortgage", DebtType.OTHER to "Other")
                ).forEach { rowTypes ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowTypes.forEach { (type, label) ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val balance = balanceText.toDoubleOrNull() ?: return@Button
                    val apr = aprText.toDoubleOrNull() ?: return@Button
                    val minPayment = minPaymentText.toDoubleOrNull() ?: return@Button
                    onAddDebt(name.trim(), balance, apr, minPayment, selectedType, dueDayInt)
                },
                enabled = isValid
            ) { Text("Add Debt") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Confirmation popup for paying a recurring [bill] for [dueDate].
 *
 * Lets the user type the actual amount paid (helpful for fluctuating electric/water bills), shows
 * the variance against the budgeted amount, and optionally updates the saved recurring default.
 */
@Composable
fun ConfirmPayBillDialog(
    bill: Bill,
    dueDate: LocalDate = bill.getEffectiveNextDueDate(),
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (paymentAmount: Double, feeAmount: Double, updateRecurringDefault: Boolean) -> Unit
) {
    var amountText by remember { mutableStateOf(String.format(Locale.US, "%.2f", bill.amount)) }
    var feeText by remember { mutableStateOf("") }
    var updateRecurringDefault by remember { mutableStateOf(false) }
    val parsedAmount = amountText.toDoubleOrNull() ?: 0.0
    val parsedFee = maxOf(0.0, feeText.toDoubleOrNull() ?: 0.0)
    val totalLeavingBank = parsedAmount + parsedFee
    val isValid = parsedAmount > 0.0 && parsedFee >= 0.0
    val delta = parsedAmount - bill.amount
    val hasDiff = isValid && abs(delta) > 0.005
    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Receipt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Pay ${bill.name}")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${bill.category} • Due ${dueDate.format(dateFormatter)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Budgeted ${bill.recurrence.displayName.lowercase()} amount: ${currencyFormat.format(bill.amount)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Actual Payment Amount ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = feeText,
                    onValueChange = { feeText = it },
                    label = { Text("Processing / Service Fee $ (Optional)") },
                    placeholder = { Text("e.g. 3.50 (tracked separately under Fees)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // If the user typed a different amount, show a variance banner + option to update default.
                if (hasDiff) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = (if (delta > 0) ColorExpense else ColorIncome).copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = (if (delta > 0) "+" else "-") + currencyFormat.format(abs(delta)) + " vs budgeted",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (delta > 0) ColorExpense else ColorIncome
                            )
                            TextButton(
                                onClick = { amountText = String.format(Locale.US, "%.2f", bill.amount) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(26.dp)
                            ) {
                                Text("Reset", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { updateRecurringDefault = !updateRecurringDefault },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = updateRecurringDefault,
                            onCheckedChange = { updateRecurringDefault = it }
                        )
                        Text(
                            text = "Update default amount to ${currencyFormat.format(parsedAmount)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Text(
                    text = if (parsedFee > 0.005) {
                        "Total leaving bank: ${currencyFormat.format(totalLeavingBank)} (${currencyFormat.format(parsedAmount)} to bill + ${currencyFormat.format(parsedFee)} fee)."
                    } else {
                        "Records an expense transaction in Cash Flow and settles this cycle."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (isValid) onConfirm(parsedAmount, parsedFee, updateRecurringDefault && hasDiff) },
                enabled = isValid
            ) {
                Text(if (isValid) "Pay ${currencyFormat.format(totalLeavingBank)}" else "Pay Bill")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Popup form for editing an existing [debt] (balance, original balance, APR %, minimum, due day, type).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditDebtDialog(
    debt: Debt,
    onDismiss: () -> Unit,
    onSave: (name: String, currentBalance: Double, originalBalance: Double, aprPercent: Double, minPayment: Double, dueDay: Int, type: DebtType) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(debt.name) }
    var currentBalanceText by remember { mutableStateOf(String.format(Locale.US, "%.2f", debt.currentBalance)) }
    var originalBalanceText by remember { mutableStateOf(String.format(Locale.US, "%.2f", debt.originalBalance)) }
    var aprText by remember { mutableStateOf(String.format(Locale.US, "%.2f", debt.apr * 100.0)) }
    var minPaymentText by remember { mutableStateOf(String.format(Locale.US, "%.2f", debt.minimumPayment)) }
    var dueDayText by remember { mutableStateOf(debt.dueDayOfMonth.toString()) }
    var selectedType by remember { mutableStateOf(debt.type) }

    val dueDayInt = dueDayText.toIntOrNull() ?: debt.dueDayOfMonth
    val isValid = name.isNotBlank() &&
        (currentBalanceText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (originalBalanceText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (aprText.toDoubleOrNull() ?: -1.0) >= 0.0 &&
        (minPaymentText.toDoubleOrNull() ?: 0.0) > 0.0 &&
        dueDayInt in 1..31

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Debt Account") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Debt Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = currentBalanceText, onValueChange = { currentBalanceText = it }, label = { Text("Current Bal ($)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = originalBalanceText, onValueChange = { originalBalanceText = it }, label = { Text("Orig Bal ($)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = aprText, onValueChange = { aprText = it }, label = { Text("APR %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minPaymentText, onValueChange = { minPaymentText = it }, label = { Text("Min Pay ($)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = dueDayText, onValueChange = { dueDayText = it.filter { ch -> ch.isDigit() }.take(2) }, label = { Text("Due Day of Month (1-31)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Debt Type", style = MaterialTheme.typography.labelMedium)
                listOf(
                    listOf(DebtType.CREDIT_CARD to "Credit Card", DebtType.LOAN to "Loan"),
                    listOf(DebtType.MORTGAGE to "Mortgage", DebtType.OTHER to "Other")
                ).forEach { rowTypes ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowTypes.forEach { (type, label) ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (onDelete != null) {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete Debt Account")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val curBal = currentBalanceText.toDoubleOrNull() ?: return@Button
                    val origBal = originalBalanceText.toDoubleOrNull() ?: curBal
                    val apr = aprText.toDoubleOrNull() ?: return@Button
                    val minPayment = minPaymentText.toDoubleOrNull() ?: return@Button
                    onSave(name.trim(), curBal, origBal, apr, minPayment, dueDayInt, selectedType)
                },
                enabled = isValid
            ) { Text("Save Changes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Confirmation popup before permanently removing [debtName] from tracked debts. */
@Composable
fun DeleteDebtConfirmDialog(
    debtName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Debt?") },
        text = { Text("Remove \"$debtName\" from your tracked debts? Past payment transactions will remain in Cash Flow.") },
        confirmButton = {
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text("Delete")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Payment popup for making a minimum, extra, or full-balance payment toward [debt].
 *
 * Calls `DebtCalculator.estimateLumpSumPaymentImpact` whenever the user changes the payment
 * amount so they can immediately see their new remaining balance and estimated interest savings.
 */
@Composable
fun PayDebtDialog(
    debt: Debt,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirmPayment: (paymentAmount: Double, feeAmount: Double) -> Unit
) {
    var paymentAmountText by remember { mutableStateOf(String.format(Locale.US, "%.2f", debt.minimumPayment)) }
    var feeAmountText by remember { mutableStateOf("") }
    val paymentAmount = paymentAmountText.toDoubleOrNull() ?: 0.0
    val feeAmount = maxOf(0.0, feeAmountText.toDoubleOrNull() ?: 0.0)
    val totalLeavingBank = paymentAmount + feeAmount
    // Live-calculates the new balance, months shaved, and interest saved for the typed principal payment.
    val impact = remember(debt, paymentAmount) {
        DebtCalculator.estimateLumpSumPaymentImpact(
            balance = debt.currentBalance,
            annualApr = debt.apr,
            minimumPayment = debt.minimumPayment,
            paymentAmount = paymentAmount
        )
    }
    val newBalance = impact.newBalance
    val isValid = paymentAmount > 0.0 && feeAmount >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Payment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Pay ${debt.name}")
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Current Balance:", style = MaterialTheme.typography.bodySmall)
                            Text(currencyFormat.format(debt.currentBalance), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Monthly Minimum:", style = MaterialTheme.typography.bodySmall)
                            Text(currencyFormat.format(debt.minimumPayment), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
                Text("Quick Payment Options", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                // Preset FilterChips to quickly populate Min, +$25, +$50, +$100, or Full Balance.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = abs(paymentAmount - debt.minimumPayment) < 0.01,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment) },
                            label = { Text("Min (${currencyFormat.format(debt.minimumPayment)})", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = abs(paymentAmount - (debt.minimumPayment + 25.0)) < 0.01,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment + 25.0) },
                            label = { Text("+$25 Extra", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = abs(paymentAmount - (debt.minimumPayment + 50.0)) < 0.01,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment + 50.0) },
                            label = { Text("+$50 Extra", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = abs(paymentAmount - (debt.minimumPayment + 100.0)) < 0.01,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment + 100.0) },
                            label = { Text("+$100 Extra", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FilterChip(
                        selected = abs(paymentAmount - debt.currentBalance) < 0.01,
                        onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.currentBalance) },
                        label = { Text("Full Balance (${currencyFormat.format(debt.currentBalance)})", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = paymentAmountText,
                    onValueChange = { paymentAmountText = it },
                    label = { Text("Payment Toward Debt ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = feeAmountText,
                    onValueChange = { feeAmountText = it },
                    label = { Text("Processing / Convenience Fee $ (Optional)") },
                    placeholder = { Text("e.g. 17.50 (does NOT reduce debt balance)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("New Remaining Balance:", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium))
                            Text(currencyFormat.format(newBalance), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = if (newBalance == 0.0) ColorIncome else MaterialTheme.colorScheme.primary))
                        }
                        if (isValid && (impact.paysOffInFull || impact.extraOverMinimum > 0.01 || impact.monthlyInterestReduction > 0.05)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Savings, contentDescription = null, tint = ColorIncome, modifier = Modifier.size(14.dp))
                                val impactText = when {
                                    impact.paysOffInFull && impact.interestSavedVsMinimum > 0.5 ->
                                        "Paid off! Saves ~${currencyFormat.format(impact.interestSavedVsMinimum)} in future interest"
                                    impact.paysOffInFull ->
                                        "Pays off this account in full!"
                                    impact.extraOverMinimum > 0.01 && impact.interestSavedVsMinimum > 0.5 -> {
                                        val moPart = if (impact.monthsShavedVsMinimum > 0) " • ~${impact.monthsShavedVsMinimum} mo sooner" else ""
                                        "Extra saves ~${currencyFormat.format(impact.interestSavedVsMinimum)} interest$moPart"
                                    }
                                    else ->
                                        "Cuts monthly interest by ~${currencyFormat.format(impact.monthlyInterestReduction)}/mo"
                                }
                                Text(
                                    text = impactText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ColorIncome
                                )
                            }
                        }
                    }
                }
                Text(
                    text = if (feeAmount > 0.005) {
                        "Total leaving bank: ${currencyFormat.format(totalLeavingBank)} (${currencyFormat.format(paymentAmount)} to debt + ${currencyFormat.format(feeAmount)} fee tracked separately)."
                    } else {
                        "Deducts this payment from your cash flow & records a transaction."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { Button(onClick = { if (isValid) onConfirmPayment(paymentAmount, feeAmount) }, enabled = isValid) { Text("Confirm & Pay") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Chooser popup shown when tapping `+` on the "All" or "Before Payday" filter tabs, letting the
 * user pick whether they want to add a Recurring Bill or a Debt / Loan.
 */
@Composable
fun AddObligationChoiceDialog(
    onDismiss: () -> Unit,
    onChooseAddBill: () -> Unit,
    onChooseAddDebt: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Obligation") },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Select what type of obligation you want to create:", style = MaterialTheme.typography.bodyMedium)
                OutlinedCard(modifier = Modifier.fillMaxWidth().clickable { onDismiss(); onChooseAddBill() }, shape = RoundedCornerShape(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Receipt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Recurring Bill", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Text("Rent, utilities, subscriptions, insurance", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedCard(modifier = Modifier.fillMaxWidth().clickable { onDismiss(); onChooseAddDebt() }, shape = RoundedCornerShape(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.CreditCard, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Column {
                            Text("Debt or Loan", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Text("Credit card, auto loan, mortgage, personal loan", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
