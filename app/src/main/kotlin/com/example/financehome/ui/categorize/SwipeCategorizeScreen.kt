/**
 * WHAT THIS FILE IS:
 * The Tinder-style "Swipe Categorize" screen where you quickly sort uncategorized transactions.
 * For each card, you pick a category tile (e.g. Groceries, Gas & Fuel) and either swipe right
 * for NEED (essential), swipe left for WANT (discretionary / "What if I invested"), or tap
 * the buttons at the bottom.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads the live queue of uncategorized transactions (`uncategorizedTransactions`) and batch
 *   status toast (`batchMessage`) from `SwipeCategorizeViewModel`.
 * - When you swipe or tap Need/Want, it calls `viewModel.categorizeTransaction(...)`, which both
 *   updates all matching transactions from that merchant and teaches `AutoCategorizer` a new
 *   saved `CategoryRule` so future purchases from that store are categorized automatically.
 * - Tapping "Attach / Scan Receipt" opens `TransactionDetailSheetHost` (powered by `TransactionsViewModel`)
 *   without leaving the swipe queue.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: category names/emojis/defaults in `CATEGORY_OPTIONS`, swipe instructions, and
 *   button labels/colors.
 * - Leave alone: the swipe threshold (`180f`), `Animatable` drag gesture math, and the call to
 *   `viewModel.categorizeTransaction(...)`.
 */
package com.example.financehome.ui.categorize

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.AutoCategorizer
import com.example.financehome.ui.dashboard.formatTimestamp
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.transactions.AddCustomCategoryDialog
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.tabularFigures
import com.example.financehome.ui.transactions.TransactionDetailSheetHost
import com.example.financehome.ui.transactions.TransactionsViewModel
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Describes one selectable category tile inside the swipe card grid.
 * `isRent` flags Rent/Mortgage so the rule can also tag the transaction as a recurring rent obligation.
 */
data class CategoryOption(
    val name: String,
    val icon: String,
    val defaultIsDiscretionary: Boolean,
    val isRent: Boolean = false
)

/** Preset 2-column grid of categories shown on every swipe card. */
val CATEGORY_OPTIONS = listOf(
    CategoryOption("Groceries", "🛒", defaultIsDiscretionary = false),
    CategoryOption("Food & Dining", "🍔", defaultIsDiscretionary = true),
    CategoryOption("Bills & Utilities", "💡", defaultIsDiscretionary = false),
    CategoryOption("Rent/Mortgage", "🏠", defaultIsDiscretionary = false, isRent = true),
    CategoryOption("Gas & Fuel", "⛽", defaultIsDiscretionary = false),
    CategoryOption("Entertainment", "🎬", defaultIsDiscretionary = true),
    CategoryOption("Shopping", "🛍️", defaultIsDiscretionary = true),
    CategoryOption("Health & Care", "💊", defaultIsDiscretionary = false),
    CategoryOption("Transfers", "🔁", defaultIsDiscretionary = false),
    CategoryOption("Income", "💵", defaultIsDiscretionary = false),
    CategoryOption("Personal & Other", "📦", defaultIsDiscretionary = true)
)

// Multi-purpose stores/peer-pay apps default "Save rule" OFF so one purchase doesn't lock all future ones.
private val MULTI_PURPOSE_MERCHANTS = listOf(
    "amazon", "walmart", "target", "costco", "venmo",
    "cash app", "zelle", "paypal", "apple", "uber"
)

/**
 * Top-level screen that hosts the swipe queue (respecting skipped cards), undo/skip controls,
 * the animated batch-rule toast banner, the empty "All Caught Up!" state, and the receipt sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeCategorizeScreen(
    viewModel: SwipeCategorizeViewModel,
    transactionsViewModel: TransactionsViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uncategorized by viewModel.uncategorizedTransactions.collectAsState()
    val customCategories by viewModel.customCategories.collectAsState()
    val batchMessage by viewModel.batchMessage.collectAsState()
    val skippedIds by viewModel.skippedIds.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val displayQueue = remember(uncategorized, skippedIds) {
        uncategorized.filterNot { it.id in skippedIds }.ifEmpty { uncategorized }
    }
    val categoryOptions = remember(customCategories) {
        val seen = CATEGORY_OPTIONS.map { it.name.lowercase() }.toMutableSet()
        val extra = customCategories.mapNotNull { custom ->
            if (seen.add(custom.name.lowercase())) {
                CategoryOption(
                    name = custom.name,
                    icon = custom.icon,
                    defaultIsDiscretionary = custom.defaultIsDiscretionary
                )
            } else null
        }
        CATEGORY_OPTIONS + extra
    }
    val currencyFormat = NumberFormat.getCurrencyInstance(Locale.US)
    var selectedTransactionForReceipt by remember { mutableStateOf<Transaction?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Categorize Spending", fontWeight = FontWeight.Bold)
                        if (displayQueue.isNotEmpty()) {
                            Text(
                                text = if (skippedIds.isNotEmpty()) {
                                    "${displayQueue.size} remaining (${uncategorized.size} total)"
                                } else {
                                    "${displayQueue.size} transactions to classify"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (canUndo) {
                        TextButton(onClick = { viewModel.undoLastCategorization() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = "Undo",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Undo")
                        }
                    }
                }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            // Batch notification toast: slides down briefly after each swipe to confirm how many transactions & rules updated.
            AnimatedVisibility(
                visible = batchMessage != null,
                enter = slideInVertically() + fadeIn(),
                exit = slideOutVertically() + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = batchMessage ?: "",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            if (displayQueue.isEmpty()) {
                AllCaughtUpView(onDone = onDone)
            } else {
                // Display the next unskipped transaction; count how many others share its merchant name.
                val currentTransaction = displayQueue.first()
                val sameMerchantCount = uncategorized.count {
                    it.merchant.equals(currentTransaction.merchant, ignoreCase = true)
                }

                CategoryFirstSwipeCard(
                    transaction = currentTransaction,
                    sameMerchantCount = sameMerchantCount,
                    currencyFormat = currencyFormat,
                    categoryOptions = categoryOptions,
                    onAddCustomCategory = { name, icon, defaultDisc ->
                        viewModel.addCustomCategory(name, icon, defaultDisc)
                    },
                    onClassified = { category, isDiscretionary, isRent, rememberRule ->
                        viewModel.categorizeTransaction(
                            transaction = currentTransaction,
                            category = category,
                            isDiscretionary = isDiscretionary,
                            isRecurringRent = isRent,
                            rememberRule = rememberRule
                        )
                    },
                    onSkip = { viewModel.skipTransaction(currentTransaction.id) },
                    onOpenReceipt = { tx -> selectedTransactionForReceipt = tx }
                )
            }
        }
    }

    TransactionDetailSheetHost(
        transaction = selectedTransactionForReceipt,
        viewModel = transactionsViewModel,
        onDismiss = { selectedTransactionForReceipt = null },
        onTransactionUpdated = { selectedTransactionForReceipt = it }
    )
}

/**
 * Interactive draggable card for a single transaction.
 * Suggests a category from `AutoCategorizer` (or `"Income"` for credits) instead of blindly
 * defaulting to Food & Dining, and requires picking a category tile before committing Need/Want.
 * Dragging right (> 180px) marks it NEED (essential); dragging left (< -180px) marks it WANT (discretionary).
 */
@Composable
fun CategoryFirstSwipeCard(
    transaction: Transaction,
    sameMerchantCount: Int,
    currencyFormat: NumberFormat,
    categoryOptions: List<CategoryOption> = CATEGORY_OPTIONS,
    onAddCustomCategory: ((name: String, icon: String, defaultIsDiscretionary: Boolean) -> Unit)? = null,
    onClassified: (category: String, isDiscretionary: Boolean, isRent: Boolean, rememberRule: Boolean) -> Unit,
    onSkip: (() -> Unit)? = null,
    onOpenReceipt: (Transaction) -> Unit = {}
) {
    // Smart category suggestion: Income for credits, AutoCategorizer match when known, otherwise null.
    val suggestedCategoryName = remember(transaction.id, transaction.type, transaction.merchant) {
        if (transaction.type == TransactionType.CREDIT) {
            "Income"
        } else {
            val result = AutoCategorizer.categorize(transaction.merchant, emptyList())
            result.category.takeIf { !it.equals("Uncategorized", ignoreCase = true) }
        }
    }
    var selectedCategory by remember(transaction.id) {
        mutableStateOf(
            suggestedCategoryName?.let { suggested ->
                categoryOptions.firstOrNull { it.name.equals(suggested, ignoreCase = true) }
            }
        )
    }
    var showPickCategoryPrompt by remember(transaction.id) { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }

    val isMultiPurposeMerchant = remember(transaction.id, transaction.merchant) {
        val lower = transaction.merchant.lowercase(Locale.US)
        MULTI_PURPOSE_MERCHANTS.any { lower.contains(it) }
    }
    var rememberRule by remember(transaction.id) {
        mutableStateOf(transaction.merchant.isNotBlank() && !isMultiPurposeMerchant)
    }

    val coroutineScope = rememberCoroutineScope()
    // `Animatable` tracks the card's horizontal pixel offset during finger drags and fling animations.
    val offsetX = remember(transaction.id) { Animatable(0f) }
    val dragLimit = 400f

    // Tint the card green while dragging right (Need) or red while dragging left (Want).
    val dragProgress = (offsetX.value / dragLimit).coerceIn(-1f, 1f)
    val cardColor = when {
        dragProgress > 0.15f -> ColorIncome.copy(alpha = 0.12f * (dragProgress / 1f))
        dragProgress < -0.15f -> ColorExpense.copy(alpha = 0.12f * (-dragProgress / 1f))
        else -> MaterialTheme.colorScheme.surface
    }

    // Commits Need/Want once a category tile is chosen, or prompts the user inline if none is selected yet.
    fun triggerCommit(isNeed: Boolean) {
        val picked = selectedCategory
        if (picked == null) {
            showPickCategoryPrompt = true
            coroutineScope.launch {
                offsetX.animateTo(0f, animationSpec = tween(200))
            }
            return
        }
        coroutineScope.launch {
            val targetX = if (isNeed) 1200f else -1200f
            offsetX.animateTo(targetX, animationSpec = tween(250))
            onClassified(
                picked.name,
                !isNeed, // if Need -> isDiscretionary = false; if Want -> isDiscretionary = true
                picked.isRent,
                rememberRule && transaction.merchant.isNotBlank()
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top instruction
        Text(
            text = "1. Click a category  →  2. Swipe or tap Need / Want",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp)
        )

        // The interactive card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .graphicsLayer {
                    rotationZ = (offsetX.value / dragLimit) * 10f
                }
                .pointerInput(transaction.id) {
                    detectDragGestures(
                        onDragEnd = {
                            if (offsetX.value > 180f) {
                                triggerCommit(isNeed = true)
                            } else if (offsetX.value < -180f) {
                                triggerCommit(isNeed = false)
                            } else {
                                coroutineScope.launch {
                                    offsetX.animateTo(0f, animationSpec = tween(200))
                                }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            coroutineScope.launch {
                                offsetX.snapTo(offsetX.value + dragAmount.x)
                            }
                        }
                    )
                },
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Header with drag badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (dragProgress < -0.1f) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ColorExpense,
                            modifier = Modifier.padding(4.dp)
                        ) {
                            Text(
                                "← WANT (INVEST IT)",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    if (dragProgress > 0.1f) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ColorIncome,
                            modifier = Modifier.padding(4.dp)
                        ) {
                            Text(
                                "NEED (ESSENTIAL) →",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Transaction summary
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = currencyFormat.format(transaction.amount),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        ).tabularFigures()
                    )
                    Text(
                        text = transaction.merchant,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatTimestamp(transaction.timestampMillis),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    val hasReceipt = transaction.receiptImageUri != null || transaction.hasItemizedReceipt
                    if (hasReceipt) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.clickable { onOpenReceipt(transaction) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("🧾", fontSize = 13.sp)
                                Text(
                                    text = "Receipt Attached",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onOpenReceipt(transaction) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Attach / Scan Receipt", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (sameMerchantCount > 1) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = "⚡ $sameMerchantCount ${transaction.merchant} transactions will be auto-tagged",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Category selector grid
                Column(modifier = Modifier.fillMaxWidth()) {
                    val activeCategory = selectedCategory
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (activeCategory != null) {
                                "Category: ${activeCategory.icon} ${activeCategory.name}"
                            } else {
                                "Pick a category:"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (activeCategory != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (showPickCategoryPrompt && activeCategory == null) {
                            Text(
                                text = "Tap a category tile above first",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                    ) {
                        items(categoryOptions) { cat ->
                            val isSelected = cat.name == selectedCategory?.name
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedCategory = cat
                                        showPickCategoryPrompt = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(cat.icon, fontSize = 16.sp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = cat.name,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (onAddCustomCategory != null) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showAddCategoryDialog = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "Add Category",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Add Category",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showAddCategoryDialog && onAddCustomCategory != null) {
                        AddCustomCategoryDialog(
                            existingCategoryNames = categoryOptions.map { it.name },
                            onDismiss = { showAddCategoryDialog = false },
                            onConfirm = { name, icon, defaultDisc ->
                                onAddCustomCategory(name, icon, defaultDisc)
                                selectedCategory = CategoryOption(
                                    name = name,
                                    icon = icon,
                                    defaultIsDiscretionary = defaultDisc
                                )
                                showPickCategoryPrompt = false
                                showAddCategoryDialog = false
                            }
                        )
                    }
                }

                // Hint
                Text(
                    text = "Swipe Right for Need • Swipe Left for Want",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Save-rule toggle and Skip action row right above Need / Want buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (transaction.merchant.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Switch(
                        checked = rememberRule,
                        onCheckedChange = { rememberRule = it }
                    )
                    Text(
                        text = "Save rule for ${transaction.merchant}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            if (onSkip != null) {
                TextButton(onClick = onSkip) {
                    Text("Skip")
                }
            }
        }

        // Two prominent action buttons below the card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(
                onClick = { triggerCommit(isNeed = false) },
                colors = ButtonDefaults.buttonColors(containerColor = ColorExpense),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
            ) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("WANT (Discretionary)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }

            Button(
                onClick = { triggerCommit(isNeed = true) },
                colors = ButtonDefaults.buttonColors(containerColor = ColorIncome),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("NEED (Essential)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

/**
 * Shown when every transaction in the queue has been categorized.
 */
@Composable
fun AllCaughtUpView(onDone: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(32.dp)
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(ColorIncome.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = ColorIncome,
                modifier = Modifier.size(44.dp)
            )
        }

        Text(
            text = "All Caught Up!",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center
        )

        Text(
            text = "Every transaction has been categorized into Needs and Wants. Your financial tracking and fake portfolio calculations are up to date.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = onDone,
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Back to Dashboard")
        }
    }
}
