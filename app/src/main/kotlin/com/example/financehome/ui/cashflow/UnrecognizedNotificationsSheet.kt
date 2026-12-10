/**
 * ============================================================================
 * UnrecognizedNotificationsSheet.kt — Review Unrecognized Bank Alerts Sheet
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * When the app's background notification listener catches an alert from one of
 * your banking/card apps that it can't automatically parse into a dollar
 * amount and merchant, it saves the alert for you to review here. Tapping the
 * bell icon at the top of the Cash Flow tab opens this bottom sheet, where
 * each card lets you:
 * - "Log": Pre-fills a transaction popup with our best guess at the dollar
 *   amount and merchant so you can save it into your budget.
 * - "Rule": Creates an automatic categorization rule for that merchant keyword
 *   so future alerts from that store are logged automatically.
 * - Dismiss (trash icon): Marks the alert as handled/ignored (for example,
 *   a security code or promo message that isn't a real purchase).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Uses `NotificationParser` to guess the probable amount and merchant name
 *   from the raw notification text, and checks `DISALLOWED_MERCHANT_WORDS` so
 *   generic words aren't saved as auto-rules.
 * - Uses Android's `PackageManager` and `NotificationFilterRepository.POPULAR_APPS`
 *   to turn an internal package ID (like "com.chase.sig.android") into a
 *   friendly app name (like "Chase").
 * - Sends `onLogTransaction`, `onCreateRule`, and `onDismissNotification` back
 *   to `CashFlowScreen` -> `DebtsViewModel` to save to phone storage.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Default category string ("Food & Dining"), button labels ("Log", "Rule"),
 *   header description text, padding, and card corner shapes.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - `NotificationParser` extraction calls and `DISALLOWED_MERCHANT_WORDS` check.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.UnrecognizedNotification
import com.example.financehome.service.NotificationParser
import com.example.financehome.data.repository.NotificationFilterRepository
import com.example.financehome.ui.dashboard.formatTimestamp
import com.example.financehome.ui.theme.ColorWarning
import androidx.compose.ui.platform.LocalContext
import java.text.NumberFormat

/**
 * Modal bottom sheet listing all unresolved banking notifications captured by the
 * notification listener, plus two popup dialogs for logging a transaction or
 * saving a permanent merchant categorization rule.
 *
 * Inputs:
 * - [notifications]: Unresolved alerts from `DebtsViewModel`.
 * - [onLogTransaction], [onCreateRule], [onDismissNotification]: Callbacks routed
 *   through `CashFlowScreen` to `DebtsViewModel`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnrecognizedNotificationsSheet(
    notifications: List<UnrecognizedNotification>,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onLogTransaction: (notificationId: String, amount: Double, merchant: String, category: String, isDiscretionary: Boolean) -> Unit,
    onCreateRule: (merchantKeyword: String, category: String, isDiscretionary: Boolean, notificationId: String?) -> Unit,
    onDismissNotification: (notificationId: String) -> Unit
) {
    // Holds whichever notification card the user tapped "Log" or "Rule" on (null = dialog closed).
    var notificationToLog by remember { mutableStateOf<UnrecognizedNotification?>(null) }
    var notificationToCreateRule by remember { mutableStateOf<UnrecognizedNotification?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = ColorWarning
                    )
                    Text(
                        text = "Unrecognized Notifications",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Text(
                text = "These alerts were captured from your monitored banking apps but couldn't be automatically parsed. Review and log them into your budget below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            if (notifications.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "All notifications reviewed!",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(notifications, key = { it.id }) { item ->
                        UnrecognizedNotificationCard(
                            notification = item,
                            currencyFormat = currencyFormat,
                            onLogClick = { notificationToLog = item },
                            onCreateRuleClick = { notificationToCreateRule = item },
                            onDismissClick = { onDismissNotification(item.id) }
                        )
                    }
                }
            }
        }
    }

    // Quick Log Transaction Dialog: asks `NotificationParser` for a best-guess amount & merchant.
    if (notificationToLog != null) {
        val target = notificationToLog!!
        val parser = remember { NotificationParser() }
        val probableAmount = remember(target) { parser.extractProbableAmount(target.rawText) ?: 0.0 }
        val probableMerchant = remember(target) { parser.extractProbableMerchant(target.rawText, target.title, target.packageName) }

        var amountInput by remember(target) { mutableStateOf(if (probableAmount > 0) String.format("%.2f", probableAmount) else "") }
        var merchantInput by remember(target) { mutableStateOf(probableMerchant) }
        var categoryInput by remember(target) { mutableStateOf("Food & Dining") }
        var isDiscretionary by remember(target) { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { notificationToLog = null },
            title = { Text("Log Transaction from Alert", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Raw: \"${target.rawText}\"",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.outline
                    )

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Amount ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = merchantInput,
                        onValueChange = { merchantInput = it },
                        label = { Text("Merchant") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Discretionary Expense", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = isDiscretionary, onCheckedChange = { isDiscretionary = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedAmt = amountInput.toDoubleOrNull() ?: 0.0
                        if (parsedAmt > 0 && merchantInput.isNotBlank()) {
                            onLogTransaction(
                                target.id,
                                parsedAmt,
                                merchantInput.trim(),
                                categoryInput.trim(),
                                isDiscretionary
                            )
                            notificationToLog = null
                        }
                    }
                ) {
                    Text("Save & Resolve")
                }
            },
            dismissButton = {
                TextButton(onClick = { notificationToLog = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Quick Create Rule Dialog: creates a reusable merchant-keyword rule in `DebtsViewModel`.
    if (notificationToCreateRule != null) {
        val target = notificationToCreateRule!!
        val parser = remember { NotificationParser() }
        val candidateMerchant = remember(target) { parser.extractProbableMerchant(target.rawText, target.title, target.packageName) }

        var keywordInput by remember(target) { mutableStateOf(candidateMerchant) }
        var categoryInput by remember(target) { mutableStateOf("Food & Dining") }
        var isDiscretionary by remember(target) { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { notificationToCreateRule = null },
            title = { Text("Create Categorization Rule", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Whenever future notifications contain this merchant keyword, auto-assign this category and classification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = keywordInput,
                        onValueChange = { keywordInput = it },
                        label = { Text("Merchant Keyword") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Classify as Discretionary", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = isDiscretionary, onCheckedChange = { isDiscretionary = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = keywordInput.trim()
                        if (trimmed.isNotBlank() && !NotificationParser.DISALLOWED_MERCHANT_WORDS.contains(trimmed.lowercase())) {
                            onCreateRule(
                                trimmed,
                                categoryInput.trim(),
                                isDiscretionary,
                                target.id
                            )
                            notificationToCreateRule = null
                        }
                    }
                ) {
                    Text("Save Rule")
                }
            },
            dismissButton = {
                TextButton(onClick = { notificationToCreateRule = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Converts an Android package ID (e.g., "com.chase.sig.android") into a friendly
 * app name by checking the phone's installed apps first, then falling back to
 * [NotificationFilterRepository.POPULAR_APPS] or the last segment of the package name.
 */
fun getAppDisplayName(context: android.content.Context, packageName: String): String {
    return try {
        val pm = context.packageManager
        val appInfo = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(appInfo).toString()
    } catch (_: Exception) {
        NotificationFilterRepository.POPULAR_APPS.firstOrNull { it.packageName == packageName }?.appName
            ?: packageName.substringAfterLast(".").replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}

/**
 * Displays a single unrecognized bank alert card with app name badge, timestamp,
 * notification text, and Log / Rule / Dismiss action buttons.
 */
@Composable
private fun UnrecognizedNotificationCard(
    notification: UnrecognizedNotification,
    currencyFormat: NumberFormat,
    onLogClick: () -> Unit,
    onCreateRuleClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    val context = LocalContext.current
    val appDisplayName = remember(notification.packageName) { getAppDisplayName(context, notification.packageName) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = appDisplayName,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Text(
                    text = formatTimestamp(notification.timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            if (!notification.title.isNullOrBlank()) {
                Text(
                    text = notification.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = notification.text ?: notification.rawText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onLogClick,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Log", fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = onCreateRuleClick,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Rule, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Rule", fontSize = 12.sp)
                }

                IconButton(
                    onClick = onDismissClick,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}
