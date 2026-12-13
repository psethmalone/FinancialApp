/**
 * WHAT THIS FILE IS:
 * The Transactions tab UI—the searchable, filterable list of all your income and spending entries,
 * along with the shared `PREDEFINED_CATEGORIES` list used across the app.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads live `TransactionsUiState` from `TransactionsViewModel` and sends filter/search clicks back
 *   as `TransactionsUiEvent`s.
 * - Uses domain helper checks (`isInternalTransfer()`, `isCreditCardOrDebtPayment()`, `isRefundOrCredit()`)
 *   to show helpful colored status badges on each row.
 * - When you tap a row, `onTransactionClick` tells the parent screen to open `TransactionDetailSheetHost`.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: category names in `PREDEFINED_CATEGORIES` (though existing transactions keep their
 *   old text), placeholder text, badge emojis/labels, and spacing (`16.dp`, `10.dp`).
 * - Leave alone: `key = { it.id }` inside `LazyColumn` (helps Compose animate/scroll smoothly) and
 *   the `viewModel.onEvent(...)` calls.
 */
package com.example.financehome.ui.transactions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.isCreditCardOrDebtPayment
import com.example.financehome.domain.isInternalTransfer
import com.example.financehome.domain.isRefundOrCredit
import com.example.financehome.ui.dashboard.formatTimestamp
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.financeColors
import com.example.financehome.ui.theme.tabularFigures
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Standard spending/income category list shared across Add Transaction, Transaction Details,
 * Transactions filter chips, and Auto-Categorize Rules.
 */
val PREDEFINED_CATEGORIES = listOf(
    "Food & Dining",
    "Groceries",
    "Entertainment",
    "Shopping",
    "Gas & Fuel",
    "Bills & Utilities",
    "Rent/Mortgage",
    "Health & Care",
    "Transfers",
    "Income",
    "Personal & Other",
    "Uncategorized"
)

/**
 * Main scrollable content of the Transactions tab.
 *
 * @param viewModel Supplies the live filtered transactions list and handles search/filter taps.
 * @param onTransactionClick Called when the user taps a transaction card so the detail sheet can open.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TransactionsContent(
    viewModel: TransactionsViewModel,
    onTransactionClick: (Transaction) -> Unit,
    modifier: Modifier = Modifier
) {
    // Collect live state from the ViewModel; whenever the database or filters change, this screen redraws.
    val uiState by viewModel.uiState.collectAsState()
    val searchQuery = uiState.searchQuery
    val selectedCategory = uiState.selectedCategory
    val selectedDateFilter = uiState.selectedDateFilter
    val selectedTypeFilter = uiState.selectedTypeFilter
    val transactions = uiState.filteredTransactions
    val qualifiedTotal = uiState.qualifiedSpendingTotal
    // `remember` keeps the US dollar formatter and date formatters from being recreated on every redraw.
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val zone = remember { ZoneId.systemDefault() }
    val sameYearDateFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    val otherYearDateFmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }

    val hasActiveFilters = searchQuery.isNotEmpty() ||
        selectedCategory != null ||
        selectedDateFilter != TransactionDateFilter.ALL ||
        selectedTypeFilter != TransactionTypeFilter.ALL

    val creditTotal = remember(transactions) {
        transactions.filter { it.type == TransactionType.CREDIT }.sumOf { it.amount }
    }
    val onlyCredits = transactions.isNotEmpty() && transactions.all { it.type == TransactionType.CREDIT }
    val hasMixedInflows = creditTotal > 0.0 && !onlyCredits

    val groupedTransactions = remember(transactions, zone) {
        transactions
            .groupBy { Instant.ofEpochMilli(it.timestampMillis).atZone(zone).toLocalDate() }
            .entries
            .sortedByDescending { it.key }
    }
    val today = remember(transactions, zone) { LocalDate.now(zone) }

    if (showAddCategoryDialog) {
        AddCustomCategoryDialog(
            existingCategoryNames = uiState.availableCategories,
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { name, icon, defaultIsDiscretionary ->
                viewModel.onEvent(
                    TransactionsUiEvent.AddCustomCategory(
                        name = name,
                        icon = icon,
                        defaultIsDiscretionary = defaultIsDiscretionary
                    )
                )
                viewModel.onEvent(TransactionsUiEvent.SelectCategory(name))
                showAddCategoryDialog = false
            }
        )
    }

    // `Column` stacks the search bar, filter chip rows, summary bar, and list vertically top-to-bottom.
    Column(
        modifier = modifier.fillMaxSize()
    ) {
        // Search box: matches merchant, category, notes, or work yard number.
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { viewModel.onEvent(TransactionsUiEvent.UpdateSearchQuery(it)) },
            placeholder = { Text("Search merchant, category, notes, yard...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.onEvent(TransactionsUiEvent.UpdateSearchQuery("")) }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        // `LazyRow` creates a horizontally scrollable strip of Category filter chips.
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { viewModel.onEvent(TransactionsUiEvent.SelectCategory(null)) },
                    label = { Text("All") }
                )
            }
            items(uiState.availableCategories) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { viewModel.onEvent(TransactionsUiEvent.SelectCategory(cat)) },
                    label = { Text(cat) }
                )
            }
            item {
                AssistChip(
                    onClick = { showAddCategoryDialog = true },
                    label = { Text("+ New") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Custom Category",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }

        // Second `LazyRow` for Date Range chips ("All Dates", "This Cycle", "This Month")
        // plus Type chips ("Debits", "Credits", "Work/Reimbursable").
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(TransactionDateFilter.entries) { df ->
                FilterChip(
                    selected = selectedDateFilter == df,
                    onClick = { viewModel.onEvent(TransactionsUiEvent.SelectDateFilter(df)) },
                    label = { Text(df.label) }
                )
            }
            items(TransactionTypeFilter.entries.filter { it != TransactionTypeFilter.ALL }) { tf ->
                FilterChip(
                    selected = selectedTypeFilter == tf,
                    onClick = {
                        // Tapping an already-active type chip toggles it back to ALL.
                        viewModel.onEvent(
                            TransactionsUiEvent.SelectTypeFilter(
                                if (selectedTypeFilter == tf) TransactionTypeFilter.ALL else tf
                            )
                        )
                    },
                    label = { Text(tf.label) }
                )
            }
        }

        // Compact inflow-aware summary strip showing item count, totals, and a quick Clear Filters action.
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (onlyCredits) "Total Inflows" else "Qualified Spending",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (onlyCredits) MaterialTheme.financeColors.income else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "• ${transactions.size} items",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (hasActiveFilters) {
                        TextButton(
                            onClick = { viewModel.onEvent(TransactionsUiEvent.ClearAllFilters) },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 24.dp)
                        ) {
                            Text(
                                text = "Clear Filters",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (onlyCredits) {
                            "+${currencyFormat.format(creditTotal)}"
                        } else {
                            currencyFormat.format(qualifiedTotal)
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                        color = if (onlyCredits) MaterialTheme.financeColors.income else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (hasMixedInflows) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.financeColors.incomeContainer
                        ) {
                            Text(
                                text = "+${currencyFormat.format(creditTotal)} in",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold).tabularFigures(),
                                color = MaterialTheme.financeColors.onIncomeContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // Show an empty-state message if no transactions match, otherwise render the date-grouped scrolling list.
        if (transactions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (hasActiveFilters) {
                            "No transactions match your filter"
                        } else {
                            "No transactions recorded yet"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasActiveFilters) {
                        Spacer(modifier = Modifier.height(16.dp))
                        FilledTonalButton(
                            onClick = { viewModel.onEvent(TransactionsUiEvent.ClearAllFilters) }
                        ) {
                            Text("Clear All Filters")
                        }
                    }
                }
            }
        } else {
            val incomeSubtotalColor = MaterialTheme.financeColors.income
            val neutralSubtotalColor = MaterialTheme.colorScheme.onSurfaceVariant
            // `LazyColumn` only builds the rows currently visible on screen, grouped by day with sticky headers.
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                groupedTransactions.forEach { (date, dayTransactions) ->
                    val headerLabel = when (date) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else -> if (date.year == today.year) {
                            date.format(sameYearDateFmt)
                        } else {
                            date.format(otherYearDateFmt)
                        }
                    }
                    val dayNet = dayTransactions.sumOf {
                        if (it.type == TransactionType.CREDIT) it.amount else -it.amount
                    }
                    val daySubtotalText = when {
                        dayNet > 0.0 -> "+${currencyFormat.format(dayNet)}"
                        dayNet < 0.0 -> "-${currencyFormat.format(abs(dayNet))}"
                        else -> currencyFormat.format(0.0)
                    }
                    val daySubtotalColor = if (dayNet > 0.0) incomeSubtotalColor else neutralSubtotalColor

                    stickyHeader(key = "header_${date.toEpochDay()}") {
                        TransactionDateSectionHeader(
                            dateLabel = headerLabel,
                            subtotalText = daySubtotalText,
                            subtotalColor = daySubtotalColor
                        )
                    }

                    items(dayTransactions, key = { it.id }) { transaction ->
                        TransactionRowItem(
                            transaction = transaction,
                            currencyFormat = currencyFormat,
                            onClick = { onTransactionClick(transaction) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sticky date section header showing the calendar day on the left and the day's net/outflow subtotal on the right.
 */
@Composable
private fun TransactionDateSectionHeader(
    dateLabel: String,
    subtotalText: String,
    subtotalColor: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtotalText,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold).tabularFigures(),
                color = subtotalColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Draws a single clickable transaction card showing an income/expense arrow, merchant name,
 * category, smart status badge, receipt indicator, formatted dollar amount, and date.
 */
@Composable
fun TransactionRowItem(
    transaction: Transaction,
    currencyFormat: NumberFormat,
    onClick: () -> Unit
) {
    val isDebit = transaction.type == TransactionType.DEBIT
    val amountFormatted = (if (isDebit) "-" else "+") + currencyFormat.format(transaction.amount)
    val dateFormatted = formatTimestamp(transaction.timestampMillis)
    val hasReceipt = transaction.receiptImageUri != null || transaction.hasItemizedReceipt

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        // `Row` puts the icon + merchant info on the left, and the amount + date on the right.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                // Circular icon badge: red down-arrow for money out, green up-arrow for money in.
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDebit) ColorExpense.copy(alpha = 0.12f)
                            else ColorIncome.copy(alpha = 0.12f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDebit) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                        contentDescription = null,
                        tint = if (isDebit) ColorExpense else ColorIncome,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (transaction.merchant as String?).orEmpty().ifEmpty { "Unknown Merchant" },
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = (transaction.category as String?).orEmpty().ifEmpty { "Uncategorized" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Displays whether this transaction is a transfer, linked bill/debt, travel reimbursement, etc.
                        TransactionTypeBadge(transaction = transaction, isDebit = isDebit)

                        if (hasReceipt) {
                            Text(
                                text = "• 🧾",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else if (transaction.noReceiptNeeded) {
                            Text(
                                text = "• No Receipt",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Text(
                    text = amountFormatted,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (isDebit) ColorExpense else ColorIncome
                    ).tabularFigures(),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End
                )
                Text(
                    text = dateFormatted,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/**
 * Picks and renders a small colored pill badge describing the role of a transaction:
 * Transfer, Card Payment, Fixed Bill, Fixed Debt, Work Reimbursement status, Refund, Discretionary, or Essential.
 */
@Composable
private fun TransactionTypeBadge(
    transaction: Transaction,
    isDebit: Boolean
) {
    // Priority order matters: for example, linked bills/debts and work reimbursements take precedence over generic Essential/Discretionary.
    val badge: Triple<String, Color, Color>? = when {
        transaction.isInternalTransfer() -> Triple(
            "🔄 Transfer",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        transaction.isCreditCardOrDebtPayment() && transaction.linkedDebtId == null -> Triple(
            "💳 Card Payment",
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.secondary
        )
        transaction.linkedBillId != null -> Triple(
            "📄 Fixed Bill",
            MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.primary
        )
        transaction.linkedDebtId != null -> Triple(
            "💳 Fixed Debt",
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.secondary
        )
        isDebit && (transaction.isReimbursable || transaction.reimbursementStatus != "NONE") -> {
            when (transaction.reimbursementStatus) {
                "REIMBURSED" -> Triple(
                    "✅ Reimbursed",
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    MaterialTheme.colorScheme.primary
                )
                "SUBMITTED" -> Triple(
                    "📤 Reimb. Submitted",
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    MaterialTheme.colorScheme.primary
                )
                else -> Triple(
                    "⏳ Pending Reimb.",
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
                    MaterialTheme.colorScheme.tertiary
                )
            }
        }
        isDebit && transaction.isRefundOrCredit() -> Triple(
            "↩️ Refund",
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.tertiary
        )
        isDebit && transaction.isDiscretionary -> Triple(
            "🛍️ Discretionary",
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
            MaterialTheme.colorScheme.tertiary
        )
        isDebit -> Triple(
            "Essential",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        else -> null
    }

    if (badge != null) {
        val (label, containerColor, textColor) = badge
        Surface(shape = RoundedCornerShape(4.dp), color = containerColor) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = if (label == "Essential") FontWeight.Medium else FontWeight.Bold
                ),
                color = textColor,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}
