/**
 * WHAT THIS FILE IS:
 * A collection of reusable helper UI components for the Home Dashboard:
 *   - `DashboardCompactAlertStrip` & `DashboardStatusBanners` (app update, notification access,
 *     uncategorized transaction count, and missing-receipt alerts).
 *   - `ActionAlertsModuleCard`, `QuickStatsSpendDebtModule`, `TopCategoriesModule`, and
 *     `RecentActivityModuleCard` (standalone alert, category filter, and activity cards).
 *   - `CategoryChip`, `TransactionItemRow`, and `formatTimestamp` (shared row & chip building blocks).
 *   - `ReconcileCashBalanceDialog` (the popup where you enter your real checking balance).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `DashboardScreen.kt` displays `DashboardCompactAlertStrip` at the top of Home, opens
 *   `ReconcileCashBalanceDialog` when you tap your checking balance, and renders
 *   `ActionAlertsModuleCard` / `TopCategoriesModule` via `DashboardModuleCardContent`.
 * - `BentoDashboardTiles.kt` reuses `TransactionItemRow` inside `RecentActivityBentoSection`.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Alert text, dialog instructions, `"h:mm a"` / `"MMM d"` date formats, and
 *   corner radii (`12.dp`, `16.dp`).
 * - Leave alone: Android `Intent(Settings.ACTION_...)` system-settings jumps and number parsing
 *   (`balanceText.toDoubleOrNull()`) in `ReconcileCashBalanceDialog`.
 */
package com.example.financehome.ui.dashboard

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.local.CategoryTotal
import com.example.financehome.data.model.AppUpdateInfo
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Single-row horizontal strip (`LazyRow`) of compact, dismissible status chips shown at the very
 * top of Home whenever something needs attention: an app update, missing notification/bank-sync
 * permission, uncategorized transactions, or purchases missing receipts. If nothing needs
 * attention, returns immediately and takes up zero space.
 */
@Composable
fun DashboardCompactAlertStrip(
    availableUpdate: AppUpdateInfo?,
    hasNotificationAccess: Boolean,
    hasPostNotifications: Boolean,
    dismissedNotificationWarning: Boolean,
    uncategorizedCount: Int,
    showMissingReceiptsBanner: Boolean,
    missingReceipts: List<Transaction>,
    context: Context,
    onOpenUpdateDialog: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    onDismissNotificationWarning: () -> Unit,
    onNavigateToSwipeCategorize: () -> Unit,
    onInspectMissingReceipt: (Transaction) -> Unit,
    onDismissAllMissingReceipts: () -> Unit
) {
    val hasPermAlert = (!hasNotificationAccess || !hasPostNotifications) && !dismissedNotificationWarning
    val hasUpdate = availableUpdate != null
    val hasUncat = uncategorizedCount > 0
    val hasReceipts = showMissingReceiptsBanner && missingReceipts.isNotEmpty()
    if (!hasPermAlert && !hasUpdate && !hasUncat && !hasReceipts) return

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasUpdate && availableUpdate != null) {
            item(key = "alert_update") {
                InputChip(
                    selected = true,
                    onClick = onOpenUpdateDialog,
                    leadingIcon = {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Update v${availableUpdate.versionName}",
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    trailingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Dismiss update alert",
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onDismissUpdateBanner() }
                        )
                    }
                )
            }
        }
        if (hasPermAlert) {
            item(key = "alert_perm") {
                InputChip(
                    selected = false,
                    onClick = {
                        val intent = if (!hasNotificationAccess) {
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        } else {
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                        }
                        context.startActivity(intent)
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.NotificationsOff,
                            contentDescription = null,
                            tint = ColorExpense,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (!hasNotificationAccess) "Enable Bank Sync" else "Allow Alerts",
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    trailingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Dismiss notification warning",
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onDismissNotificationWarning() }
                        )
                    }
                )
            }
        }
        if (hasUncat) {
            item(key = "alert_uncategorized") {
                AssistChip(
                    onClick = onNavigateToSwipeCategorize,
                    leadingIcon = {
                        Icon(
                            Icons.Default.Rule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "$uncategorizedCount to categorize",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }
        }
        if (hasReceipts) {
            item(key = "alert_receipts") {
                InputChip(
                    selected = false,
                    onClick = { onInspectMissingReceipt(missingReceipts.first()) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = ColorWarning,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "${missingReceipts.size} missing receipt${if (missingReceipts.size == 1) "" else "s"}",
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    trailingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Dismiss missing receipts",
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onDismissAllMissingReceipts() }
                        )
                    }
                )
            }
        }
    }
}

/**
 * Full-width status banners for available app updates and disabled Android notification access.
 * (Kept as a full-banner alternative to `DashboardCompactAlertStrip`.)
 */
@Composable
fun DashboardStatusBanners(
    availableUpdate: AppUpdateInfo?,
    hasNotificationAccess: Boolean,
    hasPostNotifications: Boolean,
    dismissedNotificationWarning: Boolean,
    context: Context,
    onOpenUpdateDialog: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    onDismissNotificationWarning: () -> Unit
) {
    if (availableUpdate != null) {
        Spacer(modifier = Modifier.height(10.dp))
        Card(
            onClick = onOpenUpdateDialog,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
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
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Update Available (v${availableUpdate.versionName})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Tap to view changelog and install →",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
                IconButton(onClick = onDismissUpdateBanner) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    if ((!hasNotificationAccess || !hasPostNotifications) && !dismissedNotificationWarning) {
        Spacer(modifier = Modifier.height(10.dp))
        Card(
            onClick = {
                val intent = if (!hasNotificationAccess) {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                } else {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                }
                context.startActivity(intent)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Default.NotificationsOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = if (!hasNotificationAccess) "Bank Notification Access Disabled" else "App Push Alerts Blocked",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = if (!hasNotificationAccess) {
                                "Tap to enable in Settings to auto-track bank transactions"
                            } else {
                                "Tap to enable in Settings to receive spending alerts"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                        )
                    }
                }
                IconButton(onClick = onDismissNotificationWarning) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full-width Action Alerts module card showing two call-to-action cards when applicable:
 * 1. Uncategorized purchases waiting to be swiped into Needs vs. Wants.
 * 2. A horizontal `LazyRow` of recent purchases missing receipts with Scan / No Receipt buttons.
 */
@Composable
fun ActionAlertsModuleCard(
    uncategorizedCount: Int,
    showMissingReceiptsBanner: Boolean,
    missingReceipts: List<Transaction>,
    currencyFormat: NumberFormat,
    onNavigateToSwipeCategorize: () -> Unit,
    onDismissAllReceipts: () -> Unit,
    onSelectTransaction: (Transaction) -> Unit,
    onScanTransactionReceipt: (Transaction) -> Unit = onSelectTransaction,
    onMarkNoReceiptNeeded: (String) -> Unit
) {
    if (uncategorizedCount <= 0 && (!showMissingReceiptsBanner || missingReceipts.isEmpty())) return

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (uncategorizedCount > 0) {
            Card(
                onClick = onNavigateToSwipeCategorize,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.tertiary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "$uncategorizedCount to categorize",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Swipe into Needs vs. Wants in seconds →",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        if (showMissingReceiptsBanner && missingReceipts.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                            Text("🧾", fontSize = 20.sp)
                            Column {
                                Text(
                                    text = "Attach Receipts (${missingReceipts.size} recent)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "Auto-track grocery & fuel costs for recent card spends",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = onDismissAllReceipts,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Dismiss All", style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(
                                onClick = onDismissAllReceipts,
                                modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(missingReceipts, key = { it.id }) { tx ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.clickable { onSelectTransaction(tx) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.widthIn(max = 140.dp)) {
                                        Text(
                                            text = tx.merchant,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${currencyFormat.format(tx.amount)} • ${formatTimestamp(tx.timestampMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FilledTonalButton(
                                            onClick = { onScanTransactionReceipt(tx) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Scan", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = { onMarkNoReceiptNeeded(tx.id) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Text("No Receipt", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Side-by-side 2-card module showing This Month's spending (taps open Charts) and Total Debt
 * (taps open Debts).
 */
@Composable
fun QuickStatsSpendDebtModule(
    monthlySpend: Double,
    totalDebt: Double,
    currencyFormat: NumberFormat,
    onOpenAnalytics: () -> Unit,
    onOpenDebts: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            onClick = onOpenAnalytics
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "This Month",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        Icons.Default.PieChart,
                        contentDescription = "View charts",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = currencyFormat.format(monthlySpend),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                )
                Text(
                    text = "Tap for charts →",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Card(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            onClick = onOpenDebts
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Total Debt",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        Icons.Default.CreditCard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = currencyFormat.format(totalDebt),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (totalDebt > 0) ColorExpense else ColorIncome
                    )
                )
                Text(
                    text = "Active balances",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Horizontally scrolling `LazyRow` of your top 5 spending categories this month. Tapping a
 * category chip filters `RecentActivityBentoSection` by that category; tapping again clears it.
 */
@Composable
fun TopCategoriesModule(
    categoryTotals: List<CategoryTotal>,
    selectedCategory: String?,
    currencyFormat: NumberFormat,
    onSelectCategory: (String) -> Unit,
    onOpenAnalytics: () -> Unit
) {
    if (categoryTotals.isEmpty()) return

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Top Spending Categories",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            TextButton(onClick = onOpenAnalytics) {
                Text("See Charts")
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categoryTotals.take(5)) { cat ->
                CategoryChip(
                    categoryTotal = cat,
                    currencyFormat = currencyFormat,
                    isSelected = selectedCategory == cat.category,
                    onClick = { onSelectCategory(cat.category) }
                )
            }
        }
    }
}

/**
 * Card-wrapped Recent Activity list showing up to 3 transactions, an optional active category
 * filter chip, and a "View All in Cash Flow" button.
 */
@Composable
fun RecentActivityModuleCard(
    recentTransactions: List<Transaction>,
    currencyFormat: NumberFormat,
    onViewAll: () -> Unit,
    onSelectTransaction: (Transaction) -> Unit,
    selectedCategory: String? = null,
    onClearCategoryFilter: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                    Text(
                        text = if (selectedCategory != null) "Recent: $selectedCategory" else "Recent Activity",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedCategory != null && onClearCategoryFilter != null) {
                        AssistChip(
                            onClick = onClearCategoryFilter,
                            label = { Text("Clear", style = MaterialTheme.typography.labelSmall) },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "Clear filter", modifier = Modifier.size(14.dp))
                            }
                        )
                    }
                }
                TextButton(onClick = onViewAll) {
                    Text("View All in Cash Flow →")
                }
            }

            if (recentTransactions.isEmpty()) {
                Text(
                    text = if (selectedCategory != null) "No transactions in $selectedCategory." else "No recent transactions yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            } else {
                recentTransactions.take(3).forEach { transaction ->
                    TransactionItemRow(
                        transaction = transaction,
                        currencyFormat = currencyFormat,
                        modifier = Modifier.clickable { onSelectTransaction(transaction) }
                    )
                }
            }
        }
    }
}

/** Rounded pill showing a category name and dollar total; highlights when `isSelected` is true. */
@Composable
fun CategoryChip(
    categoryTotal: CategoryTotal,
    currencyFormat: NumberFormat,
    isSelected: Boolean = false,
    onClick: () -> Unit = {}
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = categoryTotal.category,
                style = MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current
            )
            Text(
                text = currencyFormat.format(categoryTotal.total),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LocalContentColor.current
            )
        }
    }
}

/**
 * Single transaction row card used in `RecentActivityBentoSection` and `RecentActivityModuleCard`.
 * Shows a red down-arrow (money spent) or green up-arrow (money received), merchant name,
 * category, receipt status tag, formatted amount (`-$12.34` / `+$50.00`), and time/date.
 */
@Composable
fun TransactionItemRow(
    transaction: Transaction,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier
) {
    val isDebit = transaction.type == TransactionType.DEBIT
    val amountFormatted = (if (isDebit) "-" else "+") + currencyFormat.format(transaction.amount)
    val dateFormatted = formatTimestamp(transaction.timestampMillis)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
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
                        text = transaction.merchant,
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
                            text = transaction.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (transaction.receiptImageUri != null || transaction.hasItemizedReceipt) {
                            Text(
                                text = "• 🧾 Receipt",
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
                    ),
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
 * Converts a millisecond timestamp into a friendly label: time of day (e.g. "2:15 PM") if the
 * transaction happened today, or short date (e.g. "Dec 8") if it happened on an earlier day.
 */
fun formatTimestamp(millis: Long): String {
    val instant = Instant.ofEpochMilli(millis)
    val dateTime = instant.atZone(ZoneId.systemDefault()).toLocalDateTime()
    val today = LocalDate.now()

    return if (dateTime.toLocalDate() == today) {
        dateTime.format(DateTimeFormatter.ofPattern("h:mm a"))
    } else {
        dateTime.format(DateTimeFormatter.ofPattern("MMM d"))
    }
}

/**
 * Popup `AlertDialog` where the user enters their real checking account balance to set a fresh
 * anchor for the Live Cash Buffer. Shows the last reconciled amount and post-anchor income/spending
 * so you can verify why the live buffer differs before saving.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconcileCashBalanceDialog(
    currentBalance: Double,
    bufferState: LiveCashBufferState? = null,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    // Keeps whatever digits the user types in the text field while the sheet is open.
    var balanceText by remember { mutableStateOf(if (currentBalance == 0.0) "" else "%.2f".format(Locale.US, currentBalance)) }
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val timestampFmt = remember { java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US) }
    val shortDateFmt = remember { java.time.format.DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val zoneId = remember { ZoneId.systemDefault() }
    val recentChanges = remember(bufferState?.postAnchorTransactions) {
        bufferState?.postAnchorTransactions?.take(25).orEmpty()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Live Bank Balance + last reconcile timestamp
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Bank Balance & Ledger",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = currencyFormat.format(currentBalance),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (currentBalance >= 0.0) MaterialTheme.colorScheme.onSurface else ColorExpense
                )
                Text(
                    text = if (bufferState != null && bufferState.anchorTimestampMillis > 0L) {
                        val whenStr = Instant.ofEpochMilli(bufferState.anchorTimestampMillis)
                            .atZone(zoneId)
                            .format(timestampFmt)
                        "Last reconciled ${currencyFormat.format(bufferState.anchorBalance)} on $whenStr"
                    } else {
                        "Not reconciled yet — enter your current checking balance below."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 3-line summary card since last reconcile
            if (bufferState != null && bufferState.anchorTimestampMillis > 0L) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Deposits & Credits", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "+${currencyFormat.format(bufferState.postAnchorIncome)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = ColorIncome
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Bills & Debts Paid", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "-${currencyFormat.format(bufferState.postAnchorObligations)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Everyday Spending", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "-${currencyFormat.format(bufferState.postAnchorDiscretionarySpending)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Itemized ledger of transactions affecting Live Balance since anchor
                Text(
                    text = "Changes Since Reconcile (${bufferState.postAnchorTransactions.size})",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                if (recentChanges.isEmpty()) {
                    Text(
                        text = "No balance changes since last reconcile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(recentChanges, key = { it.id }) { tx ->
                            val isCredit = tx.type == TransactionType.CREDIT
                            val dateStr = Instant.ofEpochMilli(tx.timestampMillis)
                                .atZone(zoneId)
                                .format(shortDateFmt)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = tx.merchant,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$dateStr • ${tx.category}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (isCredit) "+${currencyFormat.format(tx.amount)}" else "-${currencyFormat.format(tx.amount)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                    color = if (isCredit) ColorIncome else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Bottom reconcile input + 1-tap save button
            OutlinedTextField(
                value = balanceText,
                onValueChange = { balanceText = it },
                label = { Text("Actual Checking Balance") },
                placeholder = { Text("0.00") },
                prefix = { Text("$") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Close")
                }
                Button(
                    onClick = {
                        val parsed = balanceText.toDoubleOrNull() ?: 0.0
                        onSave(parsed)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.6f)
                ) {
                    Text("Reconcile Balance")
                }
            }
        }
    }
}
