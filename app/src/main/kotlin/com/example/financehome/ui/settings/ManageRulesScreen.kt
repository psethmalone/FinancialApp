/**
 * WHAT THIS FILE IS:
 * The "Auto-Categorize Rules" management screen where you can view, search, add, delete, or clean up
 * keyword rules that tell the app how to automatically categorize merchants (for example, always
 * tagging `"kroger"` as Groceries / Need).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads the live `rules` `StateFlow` from `ManageRulesViewModel` (which loads saved `CategoryRule`
 *   rows from Room via `TransactionRepository`).
 * - Those same rules are learned automatically when you swipe cards in `SwipeCategorizeScreen`, and
 *   are evaluated by `AutoCategorizer` whenever bank notifications or CSV imports arrive.
 * - Flags "malformed" rules (short `< 2` char words or generic words in `NotificationParser.DISALLOWED_MERCHANT_WORDS`
 *   like `"com"` or `"android"`) so you can purge them in one tap.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: instructional text, search placeholder, button labels, and spacing.
 * - Leave alone: the `DISALLOWED_MERCHANT_WORDS` validation checks and `viewModel` calls.
 */
package com.example.financehome.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.domain.CustomCategory
import com.example.financehome.ui.transactions.AddCustomCategoryDialog
import com.example.financehome.ui.transactions.PREDEFINED_CATEGORIES

/**
 * Scrollable screen listing every saved `CategoryRule`, with search, malformed-rule cleanup,
 * and a floating "+" button to create new rules manually.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageRulesScreen(
    viewModel: ManageRulesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rules by viewModel.rules.collectAsState()
    val customCategories by viewModel.customCategories.collectAsState()
    val availableCategories by viewModel.availableCategories.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<CategoryRule?>(null) }
    var pendingDeleteCategory by remember { mutableStateOf<CustomCategory?>(null) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    // Detect overly broad rules (e.g. 1-letter words or generic words like "com") that would mis-tag too many notifications.
    val malformedRules = remember(rules) {
        rules.filter {
            it.keyword.trim().length < 2 || com.example.financehome.service.NotificationParser.DISALLOWED_MERCHANT_WORDS.contains(it.keyword.trim().lowercase())
        }
    }

    // Narrow the list by keyword or category whenever the user types in the search box.
    val filteredRules = remember(rules, searchQuery) {
        if (searchQuery.isBlank()) rules
        else rules.filter {
            it.keyword.contains(searchQuery, ignoreCase = true) ||
            it.category.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Auto-Categorize Rules", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (malformedRules.isNotEmpty()) {
                        TextButton(onClick = { viewModel.purgeMalformedRules() }) {
                            Text("Purge (${malformedRules.size})", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    IconButton(onClick = {
                        editingRule = null
                        showAddDialog = true
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "Add Rule")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingRule = null
                    showAddDialog = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Rule")
            }
        },
        modifier = modifier
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (malformedRules.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "⚠️ ${malformedRules.size} Invalid Rule(s) Detected",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Found generic keyword rules (e.g. \"${malformedRules.first().keyword}\") that accidentally match common domains or notifications. Purge them to restore accurate categorization.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Button(
                                onClick = { viewModel.purgeMalformedRules() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Purge Malformed Rules")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "How Auto-Categorization Works",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "When incoming notifications or CSV transactions match a keyword below, they are automatically categorized with zero manual effort.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom Categories (${customCategories.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            TextButton(onClick = { showAddCategoryDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Category")
                            }
                        }
                        if (customCategories.isEmpty()) {
                            Text(
                                text = "No custom categories yet. Tap Add Category (or + Custom in any category picker) to create your own.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(customCategories, key = { it.name }) { custom ->
                                    InputChip(
                                        selected = false,
                                        onClick = {},
                                        label = { Text("${custom.icon} ${custom.name}") },
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { pendingDeleteCategory = custom },
                                                modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "Delete ${custom.name}",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (rules.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search rules by keyword or category...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (filteredRules.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (rules.isEmpty()) "No custom rules yet. Rules are learned automatically as you swipe transactions!" else "No rules match your search.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            } else {
                items(filteredRules, key = { it.id }) { rule ->
                    val isMalformed = malformedRules.contains(rule)
                    Card(
                        onClick = {
                            editingRule = rule
                            showAddDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isMalformed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                            else MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Merchant: \"${rule.keyword}\"",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = rule.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "• " + if (rule.isDiscretionary) "Want" else "Need",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (rule.isRecurringRent) {
                                        Text(
                                            text = "• Recurring Rent",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        editingRule = rule
                                        showAddDialog = true
                                    },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = "Edit Rule",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.deleteRule(rule) },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteCategory?.let { custom ->
        AlertDialog(
            onDismissRequest = { pendingDeleteCategory = null },
            title = { Text("Delete Custom Category?") },
            text = { Text("Remove \"${custom.name}\" from your custom category list?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteCustomCategory(custom.name)
                        pendingDeleteCategory = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCategory = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAddCategoryDialog) {
        AddCustomCategoryDialog(
            existingCategoryNames = availableCategories,
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { name, icon, defaultDisc ->
                viewModel.addCustomCategory(name, icon, defaultDisc)
                showAddCategoryDialog = false
            }
        )
    }

    if (showAddDialog) {
        AddRuleDialog(
            initialRule = editingRule,
            availableCategories = availableCategories,
            onAddCustomCategory = { name, icon, defaultDisc ->
                viewModel.addCustomCategory(name, icon, defaultDisc)
            },
            onDismiss = {
                showAddDialog = false
                editingRule = null
            },
            onAddRule = { keyword, category, isDiscretionary, isRent ->
                val target = editingRule
                if (target != null) {
                    viewModel.updateRule(target, keyword, category, isDiscretionary, isRent)
                } else {
                    viewModel.addRule(keyword, category, isDiscretionary, isRent)
                }
                showAddDialog = false
                editingRule = null
            }
        )
    }
}

/**
 * Pop-up dialog for creating or editing a `CategoryRule` (merchant keyword, category, Need/Want
 * switch, and optional "Monthly Rent" flag). Blocks generic/too-short keywords before allowing Save.
 */
@Composable
fun AddRuleDialog(
    initialRule: CategoryRule? = null,
    availableCategories: List<String> = PREDEFINED_CATEGORIES,
    onAddCustomCategory: ((name: String, icon: String, defaultIsDiscretionary: Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
    onAddRule: (keyword: String, category: String, isDiscretionary: Boolean, isRent: Boolean) -> Unit
) {
    var keyword by remember(initialRule) { mutableStateOf(initialRule?.keyword.orEmpty()) }
    var selectedCategory by remember(initialRule) {
        mutableStateOf(
            initialRule?.category
                ?: availableCategories.firstOrNull()
                ?: PREDEFINED_CATEGORIES.first()
        )
    }
    var isDiscretionary by remember(initialRule) { mutableStateOf(initialRule?.isDiscretionary ?: false) }
    var isRent by remember(initialRule) { mutableStateOf(initialRule?.isRecurringRent ?: false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }

    if (showAddCategoryDialog && onAddCustomCategory != null) {
        AddCustomCategoryDialog(
            existingCategoryNames = availableCategories,
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { name, icon, defaultDisc ->
                onAddCustomCategory(name, icon, defaultDisc)
                selectedCategory = name
                isDiscretionary = defaultDisc
                showAddCategoryDialog = false
            }
        )
    }

    val cleanKeyword = keyword.trim().lowercase()
    val isDisallowed = com.example.financehome.service.NotificationParser.DISALLOWED_MERCHANT_WORDS.contains(cleanKeyword)
    val isTooShort = cleanKeyword.isNotEmpty() && cleanKeyword.length < 2
    val isValid = cleanKeyword.length >= 2 && !isDisallowed

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialRule == null) "Add Categorization Rule" else "Edit Categorization Rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text("Merchant Keyword") },
                    placeholder = { Text("e.g. kroger, landlord, shell") },
                    singleLine = true,
                    isError = isDisallowed || isTooShort,
                    supportingText = {
                        if (isDisallowed) {
                            Text("Generic domains/app words (e.g. 'com', 'android') cannot be rules.", color = MaterialTheme.colorScheme.error)
                        } else if (isTooShort) {
                            Text("Keyword must be at least 2 characters.", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Category:", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availableCategories) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = cat
                                if (cat == "Rent/Mortgage") {
                                    isRent = true
                                    isDiscretionary = false
                                }
                            },
                            label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    if (onAddCustomCategory != null) {
                        item {
                            AssistChip(
                                onClick = { showAddCategoryDialog = true },
                                label = { Text("+ Custom", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Want (Discretionary)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = isDiscretionary,
                        onCheckedChange = { isDiscretionary = it }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tag as Monthly Rent", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = isRent,
                        onCheckedChange = {
                            isRent = it
                            if (it) isDiscretionary = false
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAddRule(keyword, selectedCategory, isDiscretionary, isRent) },
                enabled = isValid
            ) {
                Text(if (initialRule == null) "Save Rule" else "Update Rule")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
