package com.example.financehome.ui.debts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Payment
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddBillDialog(
    onDismiss: () -> Unit,
    onAddBill: (name: String, amount: Double, dueDay: Int, category: String, isAutoPay: Boolean, notes: String?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var dueDayText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Housing") }
    var isAutoPay by remember { mutableStateOf(false) }

    val categories = listOf("Housing", "Utilities", "Insurance", "Phone/Internet", "Subscriptions", "Other")
    val dueDayInt = dueDayText.toIntOrNull() ?: 1
    val isValid = name.isNotBlank() && (amountText.toDoubleOrNull() ?: 0.0) > 0.0 && dueDayInt in 1..31

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Recurring Bill") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Bill Name") }, placeholder = { Text("e.g. Rent, Duke Energy, Geico") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = amountText, onValueChange = { amountText = it }, label = { Text("Amount ($)") }, placeholder = { Text("1200.00") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dueDayText, onValueChange = { dueDayText = it }, label = { Text("Due Day (1-31)") }, placeholder = { Text("1") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Text("Category", style = MaterialTheme.typography.labelMedium)
                categories.chunked(2).forEach { rowCats ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowCats.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-Pay Enabled", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isAutoPay, onCheckedChange = { isAutoPay = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = amountText.toDoubleOrNull() ?: return@Button
                    onAddBill(name, amount, dueDayInt, selectedCategory, isAutoPay, null)
                },
                enabled = isValid
            ) { Text("Add Bill") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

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
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Debt Name") }, placeholder = { Text("e.g. Chase Freedom, Auto Loan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = balanceText, onValueChange = { balanceText = it }, label = { Text("Current Balance ($)") }, placeholder = { Text("5000.00") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = aprText, onValueChange = { aprText = it }, label = { Text("APR %") }, placeholder = { Text("21.99") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minPaymentText, onValueChange = { minPaymentText = it }, label = { Text("Min Pay ($)") }, placeholder = { Text("150.00") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = dueDayText, onValueChange = { dueDayText = it }, label = { Text("Payment Due Day of Month (1-31)") }, placeholder = { Text("15") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    onAddDebt(name, balance, apr, minPayment, selectedType, dueDayInt)
                },
                enabled = isValid
            ) { Text("Add Debt") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmPayBillDialog(
    bill: Bill,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pay ${bill.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Marking this bill as paid will record a ${currencyFormat.format(bill.amount)} expense transaction and deduct it from your current cycle's available funds.")
                Text("Category: ${bill.category} • Due Day ${bill.dueDayOfMonth}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text("Pay ${currencyFormat.format(bill.amount)}") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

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
                    OutlinedTextField(value = currentBalanceText, onValueChange = { currentBalanceText = it }, label = { Text("Current Bal ($)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = originalBalanceText, onValueChange = { originalBalanceText = it }, label = { Text("Orig Bal ($)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = aprText, onValueChange = { aprText = it }, label = { Text("APR %") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minPaymentText, onValueChange = { minPaymentText = it }, label = { Text("Min Pay ($)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = dueDayText, onValueChange = { dueDayText = it }, label = { Text("Due Day of Month (1-31)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    onSave(name, curBal, origBal, apr, minPayment, dueDayInt, selectedType)
                },
                enabled = isValid
            ) { Text("Save Changes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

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

@Composable
fun PayDebtDialog(
    debt: Debt,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirmPayment: (paymentAmount: Double) -> Unit
) {
    var paymentAmountText by remember { mutableStateOf(String.format(Locale.US, "%.2f", debt.minimumPayment)) }
    val paymentAmount = paymentAmountText.toDoubleOrNull() ?: 0.0
    val newBalance = maxOf(0.0, debt.currentBalance - paymentAmount)
    val isValid = paymentAmount > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Payment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Pay ${debt.name}")
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = paymentAmount == debt.minimumPayment,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment) },
                            label = { Text("Minimum (${currencyFormat.format(debt.minimumPayment)})", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = paymentAmount == debt.minimumPayment + 25.0,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment + 25.0) },
                            label = { Text("+$25 Extra", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = paymentAmount == debt.minimumPayment + 50.0,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment + 50.0) },
                            label = { Text("+$50 Extra", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = paymentAmount == debt.minimumPayment + 100.0,
                            onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.minimumPayment + 100.0) },
                            label = { Text("+$100 Extra", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FilterChip(
                        selected = paymentAmount == debt.currentBalance,
                        onClick = { paymentAmountText = String.format(Locale.US, "%.2f", debt.currentBalance) },
                        label = { Text("Full Balance (${currencyFormat.format(debt.currentBalance)})", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(value = paymentAmountText, onValueChange = { paymentAmountText = it }, label = { Text("Payment Amount ($)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("New Remaining Balance:", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium))
                        Text(currencyFormat.format(newBalance), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = if (newBalance == 0.0) ColorIncome else MaterialTheme.colorScheme.primary))
                    }
                }
                Text("Deducts this payment from your cash flow & records a transaction.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { if (isValid) onConfirmPayment(paymentAmount) }, enabled = isValid) { Text("Confirm & Pay") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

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
