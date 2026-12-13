/**
 * WHAT THIS FILE IS:
 * The "Monitored Apps & SMS" pop-up dialog opened from Settings. It has two tabs:
 * 1. **Apps**: Check/uncheck popular bank & payment apps (or add a custom Android package name like
 *    `com.mybank.app`) whose notifications FinanceHome is allowed to read.
 * 2. **SMS Rules**: Enable/disable text-message bank alerts, require a `$` sign, and manage the
 *    whitelist of bank sender names/keywords so personal texts from friends are never logged.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Opened by `SettingsScreen.kt`, which passes the current `NotificationFilterConfig` from
 *   `SettingsViewModel` (`NotificationFilterRepository`) and forwards every toggle/chip change
 *   as a `SettingsUiEvent`.
 * - Reads `NotificationFilterRepository.POPULAR_APPS` to show built-in bank/SMS app rows.
 * - `FinanceNotificationListenerService` checks this saved config before parsing any notification.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: dialog titles, helper copy, placeholder hints, and tab names.
 * - Leave alone: the callback parameters (`onTogglePackage`, `onToggleSmsEnabled`, etc.) and
 *   `NotificationFilterRepository.POPULAR_APPS` filtering logic.
 */
package com.example.financehome.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.financehome.data.repository.InstalledAppOption
import com.example.financehome.data.repository.NotificationFilterConfig
import com.example.financehome.data.repository.NotificationFilterRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-height custom dialog for choosing which bank apps and SMS keywords FinanceHome monitors.
 *
 * @param config Current saved notification filter settings from `NotificationFilterRepository`.
 * @param onTogglePackage Turns monitoring on/off for a given Android package ID.
 * @param onToggleSmsEnabled Turns SMS/text-message bank alert parsing on or off.
 * @param onToggleRequireDollar Requires a `$` character before treating an SMS as a transaction.
 * @param onAddKeyword Adds a bank sender/keyword to the SMS allow-list.
 * @param onRemoveKeyword Removes an SMS keyword chip.
 * @param onResetKeywords Restores the default list of bank SMS keywords.
 * @param onAddCustomPackage Adds a user-typed Android package ID to the monitored set.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MonitoredAppsDialog(
    config: NotificationFilterConfig,
    onDismiss: () -> Unit,
    onTogglePackage: (String) -> Unit,
    onToggleSmsEnabled: (Boolean) -> Unit,
    onToggleRequireDollar: (Boolean) -> Unit,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onResetKeywords: () -> Unit,
    onAddCustomPackage: (String) -> Unit
) {
    // Temporary text-box values and active tab (0 = Apps, 1 = SMS Rules) kept while dialog is open.
    val context = LocalContext.current
    var newKeywordText by remember { mutableStateOf("") }
    var newPackageText by remember { mutableStateOf("") }
    var appSearchQuery by remember { mutableStateOf("") }
    var selectedSection by remember { mutableStateOf(0) } // 0 = Apps, 1 = SMS Rules
    var installedApps by remember { mutableStateOf<List<InstalledAppOption>>(emptyList()) }
    var isLoadingInstalledApps by remember { mutableStateOf(true) }
    var showInstalledAppsExpanded by remember { mutableStateOf(false) }

    // Query launchable apps on the device off the main thread so the dialog opens smoothly.
    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolveInfos = pm.queryIntentActivities(launcherIntent, 0)
                val popularPkgs = NotificationFilterRepository.POPULAR_APPS.map { it.packageName }.toSet()
                resolveInfos
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == context.packageName || popularPkgs.contains(pkg)) return@mapNotNull null
                        val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                        InstalledAppOption(
                            packageName = pkg,
                            appName = label,
                            isSmsApp = false,
                            isPredefined = false
                        )
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.appName.lowercase() }
            }.getOrDefault(emptyList())
        }
        isLoadingInstalledApps = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Monitored Apps & SMS",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Control which notifications create transactions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Section Tabs
                TabRow(
                    selectedTabIndex = selectedSection,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                ) {
                    Tab(
                        selected = selectedSection == 0,
                        onClick = { selectedSection = 0 },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("Apps (${config.monitoredPackages.size})")
                            }
                        }
                    )
                    Tab(
                        selected = selectedSection == 1,
                        onClick = { selectedSection = 1 },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("SMS Rules")
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Content
                if (selectedSection == 0) {
                    val trimmedSearch = appSearchQuery.trim()
                    val filteredPopularApps = remember(trimmedSearch) {
                        if (trimmedSearch.isBlank()) NotificationFilterRepository.POPULAR_APPS
                        else NotificationFilterRepository.POPULAR_APPS.filter {
                            it.appName.contains(trimmedSearch, ignoreCase = true) ||
                                it.packageName.contains(trimmedSearch, ignoreCase = true)
                        }
                    }
                    val customPackages = remember(config.monitoredPackages, installedApps, trimmedSearch) {
                        val installedPkgs = installedApps.map { it.packageName }.toSet()
                        config.monitoredPackages.filter { pkg ->
                            NotificationFilterRepository.POPULAR_APPS.none { it.packageName == pkg } &&
                                !installedPkgs.contains(pkg) &&
                                (trimmedSearch.isBlank() || pkg.contains(trimmedSearch, ignoreCase = true))
                        }
                    }
                    val filteredInstalledApps = remember(installedApps, trimmedSearch) {
                        if (trimmedSearch.isBlank()) installedApps
                        else installedApps.filter {
                            it.appName.contains(trimmedSearch, ignoreCase = true) ||
                                it.packageName.contains(trimmedSearch, ignoreCase = true)
                        }
                    }
                    val isInstalledExpanded = showInstalledAppsExpanded || trimmedSearch.isNotBlank()

                    // Apps List
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Only notifications from checked apps will be captured. SMS apps are filtered so personal texts are ignored.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        // Search box for filtering supported bank apps and installed device apps.
                        item {
                            OutlinedTextField(
                                value = appSearchQuery,
                                onValueChange = { appSearchQuery = it },
                                placeholder = { Text("Search apps or package names...") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (appSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { appSearchQuery = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (filteredPopularApps.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Supported Apps & Messengers",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            items(filteredPopularApps, key = { "pop_${it.packageName}" }) { app ->
                                val isMonitored = config.monitoredPackages.contains(app.packageName)
                                MonitoredAppCard(
                                    app = app,
                                    isMonitored = isMonitored,
                                    onToggle = { onTogglePackage(app.packageName) }
                                )
                            }
                        }

                        // Collapsible section of launchable apps installed on the device (auto-expanded while searching).
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                onClick = { showInstalledAppsExpanded = !showInstalledAppsExpanded },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Default.PhoneAndroid,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (isLoadingInstalledApps) {
                                                "Installed Apps on Device (Loading...)"
                                            } else {
                                                "Installed Apps on Device (${filteredInstalledApps.size})"
                                            },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isInstalledExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (isInstalledExpanded) "Collapse installed apps" else "Expand installed apps",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (isInstalledExpanded) {
                            if (isLoadingInstalledApps) {
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    }
                                }
                            } else if (filteredInstalledApps.isEmpty()) {
                                item {
                                    Text(
                                        text = if (trimmedSearch.isNotBlank()) "No installed apps match \"$trimmedSearch\"." else "No additional launchable apps found.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            } else {
                                items(filteredInstalledApps, key = { "inst_${it.packageName}" }) { app ->
                                    val isMonitored = config.monitoredPackages.contains(app.packageName)
                                    MonitoredAppCard(
                                        app = app,
                                        isMonitored = isMonitored,
                                        onToggle = { onTogglePackage(app.packageName) }
                                    )
                                }
                            }
                        }

                        // Custom Packages not in popular or installed launchable lists
                        if (customPackages.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Custom Added Packages",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(customPackages, key = { "cust_$it" }) { pkg ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Extension, contentDescription = null)
                                            Text(pkg, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        IconButton(onClick = { onTogglePackage(pkg) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }

                        // Add Custom Package Row
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newPackageText,
                                    onValueChange = { newPackageText = it },
                                    placeholder = { Text("e.g. com.mybank.app", fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                Button(
                                    onClick = {
                                        if (newPackageText.isNotBlank()) {
                                            onAddCustomPackage(newPackageText.trim())
                                            newPackageText = ""
                                        }
                                    },
                                    enabled = newPackageText.isNotBlank()
                                ) {
                                    Text("+ Add")
                                }
                            }
                        }
                    }
                } else {
                    // SMS Rules & Keywords
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Enable Text/SMS Monitoring",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                            )
                                            Text(
                                                text = "Parse bank notifications sent via SMS",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = config.isSmsEnabled,
                                            onCheckedChange = onToggleSmsEnabled
                                        )
                                    }

                                    HorizontalDivider()

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Require Dollar Sign ($)",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                            Text(
                                                text = "Only parse texts containing a '$' amount",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = config.requireDollarSignForSms,
                                            onCheckedChange = onToggleRequireDollar,
                                            enabled = config.isSmsEnabled
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Allowed Bank Senders & Keywords",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    TextButton(onClick = onResetKeywords) {
                                        Text("Reset Defaults", fontSize = 12.sp)
                                    }
                                }
                                Text(
                                    text = "SMS notifications must match at least one of these keywords (e.g. your bank's name or shortcode) to count as a transaction. This ensures personal texts are never logged.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Add keyword input
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newKeywordText,
                                    onValueChange = { newKeywordText = it },
                                    placeholder = { Text("Add bank name, e.g. Navy Federal", fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                Button(
                                    onClick = {
                                        if (newKeywordText.isNotBlank()) {
                                            onAddKeyword(newKeywordText.trim())
                                            newKeywordText = ""
                                        }
                                    },
                                    enabled = newKeywordText.isNotBlank()
                                ) {
                                    Text("+ Add")
                                }
                            }
                        }

                        // Keyword chips
                        item {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                config.smsKeywords.forEach { keyword ->
                                    InputChip(
                                        selected = true,
                                        onClick = { onRemoveKeyword(keyword) },
                                        label = { Text(keyword, fontSize = 12.sp) },
                                        trailingIcon = {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Remove $keyword",
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Done")
                }
            }
        }
    }
}

/**
 * Reusable row card for toggling notification monitoring on a single Android app.
 */
@Composable
private fun MonitoredAppCard(
    app: InstalledAppOption,
    isMonitored: Boolean,
    onToggle: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isMonitored) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (app.isSmsApp) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            app.isSmsApp -> Icons.Default.Sms
                            app.isPredefined -> Icons.Default.AccountBalance
                            else -> Icons.Default.Apps
                        },
                        contentDescription = null,
                        tint = if (app.isSmsApp) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Switch(
                checked = isMonitored,
                onCheckedChange = { onToggle() }
            )
        }
    }
}
