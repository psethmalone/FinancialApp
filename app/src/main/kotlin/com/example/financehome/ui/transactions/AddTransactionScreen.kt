/**
 * WHAT THIS FILE IS:
 * The full-screen "Add Transaction" (or "Snap Travel Receipt") form where you manually log an expense
 * or deposit, optionally snap/upload a receipt photo for automatic OCR scanning, link the payment to
 * a Bill or Debt, or tag it as a Refundable Work Expense.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `onScanReceipt`, `onCreateCaptureUri`, and `onSavePickedUri` (supplied by `TransactionsViewModel`
 *   / `ReceiptRepository`) so ML Kit can read the merchant, total, and grocery/fuel line items off a photo.
 * - Calls `onSaveTransaction(...)` when you press Save, which dispatches
 *   `TransactionsUiEvent.AddTransactionWithReceipt` to `TransactionsViewModel`—automatically syncing
 *   Bills (`BillRepository`), Debts (`DebtRepository`), and Travel Reimbursements (`TravelRepository`).
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: screen titles (`"Add Transaction"`, `"Snap Travel Receipt"`), placeholder hints,
 *   travel expense chip labels (`"Gas"`, `"Airfare"`, etc.), and spacing (`18.dp`, `14.dp`).
 * - Leave alone: the `rememberLauncherForActivityResult` camera/gallery contracts, the regex on the
 *   amount field (`^\\d*\\.?\\d{0,2}$`), and the parameter order passed to `onSaveTransaction(...)`.
 */
package com.example.financehome.ui.transactions

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.ReceiptItemCategory
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.ObligationType
import com.example.financehome.service.ParsedReceipt
import com.example.financehome.util.DateTimeUtils
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Full-screen form for adding a new transaction with optional receipt OCR, Bill/Debt linking,
 * and Work Travel tagging.
 *
 * @param onDismiss Closes this screen without saving.
 * @param onSaveTransaction Callback invoked with all form fields when the user taps Save.
 * @param bills Registered Bills the user can tag this transaction to.
 * @param debts Registered Debts the user can tag this transaction to.
 * @param initialIsReimbursable When `true`, pre-opens the form in "Snap Travel Receipt" mode.
 * @param onCreateCaptureUri Creates a temporary file + URI so the Android camera can save a photo.
 * @param onSavePickedUri Copies a gallery photo into private app storage.
 * @param onScanReceipt Runs ML Kit OCR on a saved photo URI and returns parsed merchant/total/items.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionScreen(
    onDismiss: () -> Unit,
    onSaveTransaction: (
        amount: Double,
        merchant: String,
        category: String,
        type: TransactionType,
        notes: String?,
        isDiscretionary: Boolean,
        receiptImageUri: String?,
        receiptItems: List<ReceiptItem>,
        noReceiptNeeded: Boolean,
        linkedBillId: String?,
        linkedDebtId: String?,
        isReimbursable: Boolean,
        tripName: String,
        yardNumber: String?,
        feeAmount: Double,
        timestampMillis: Long?,
        includeInBalance: Boolean
    ) -> Unit,
    bills: List<Bill> = emptyList(),
    debts: List<Debt> = emptyList(),
    availableCategories: List<String> = PREDEFINED_CATEGORIES,
    onAddCustomCategory: ((name: String, icon: String, defaultIsDiscretionary: Boolean) -> Unit)? = null,
    initialIsReimbursable: Boolean = false,
    initialTripName: String = "",
    availableTripNames: List<String> = emptyList(),
    initialYardNumber: String = "",
    availableYardNumbers: List<String> = emptyList(),
    onCreateCaptureUri: (() -> Pair<File, Uri>)? = null,
    onSavePickedUri: (suspend (Uri) -> String)? = null,
    onScanReceipt: (suspend (String) -> ParsedReceipt)? = null,
    modifier: Modifier = Modifier
) {
    // `rememberSaveable` keeps user inputs alive across screen rotations and camera activity switches.
    var amountText by rememberSaveable { mutableStateOf("") }
    var merchantText by rememberSaveable { mutableStateOf("") }
    var selectedType by rememberSaveable { mutableStateOf(TransactionType.DEBIT) }
    var selectedCategory by rememberSaveable(initialIsReimbursable) {
        mutableStateOf(
            if (initialIsReimbursable) {
                PREDEFINED_CATEGORIES.firstOrNull { it.contains("Travel", ignoreCase = true) }
                    ?: PREDEFINED_CATEGORIES.first()
            } else {
                PREDEFINED_CATEGORIES.first()
            }
        )
    }
    var notesText by rememberSaveable { mutableStateOf("") }
    var isDiscretionary by rememberSaveable(initialIsReimbursable) { mutableStateOf(!initialIsReimbursable) }
    var isReimbursable by rememberSaveable(initialIsReimbursable) { mutableStateOf(initialIsReimbursable) }
    var tripNameText by rememberSaveable(initialTripName) { mutableStateOf(initialTripName) }
    var yardNumberText by rememberSaveable(initialYardNumber) { mutableStateOf(initialYardNumber) }
    var noReceiptNeeded by rememberSaveable { mutableStateOf(false) }

    // Transaction date stored as epoch days so users can log backdated expenses or income.
    val todayEpochDay = remember { LocalDate.now().toEpochDay() }
    val yesterdayEpochDay = todayEpochDay - 1
    var selectedEpochDay by rememberSaveable { mutableStateOf(todayEpochDay) }
    var showDatePicker by remember { mutableStateOf(false) }
    var includeBackdatedInBalance by rememberSaveable { mutableStateOf(false) }

    // Linked Obligation State
    var selectedLinkedType by remember { mutableStateOf<ObligationType?>(null) }
    var selectedLinkedBill by remember { mutableStateOf<Bill?>(null) }
    var selectedLinkedDebt by remember { mutableStateOf<Debt?>(null) }
    var obligationFeeText by rememberSaveable { mutableStateOf("") }

    // Receipt capture states
    var pendingReceiptUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingReceiptItems by remember { mutableStateOf<List<ReceiptItem>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var showZoomImage by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var tempCameraFileUri by rememberSaveable { mutableStateOf<String?>(null) }

    // Collapsible secondary sections so primary entry fields stay clearly visible above the fold.
    var showObligationSection by rememberSaveable { mutableStateOf(false) }
    var showTravelSection by rememberSaveable(initialIsReimbursable) { mutableStateOf(initialIsReimbursable) }
    var showNotesSection by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val customDateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }

    // Sends the captured/picked photo to ML Kit OCR in the background and pre-fills merchant, total, category, and line items.
    fun processReceipt(uriStr: String) {
        if (onScanReceipt == null) return
        coroutineScope.launch {
            isScanning = true
            try {
                val parsed = onScanReceipt(uriStr)
                pendingReceiptUri = uriStr

                // Auto-fill merchant if recognized and field was empty or unedited
                if (!parsed.merchant.isNullOrBlank()) {
                    merchantText = parsed.merchant
                }

                // Auto-fill amount if detected
                if (parsed.totalAmount != null && parsed.totalAmount > 0.0) {
                    amountText = String.format(Locale.US, "%.2f", parsed.totalAmount)
                }

                // Auto-categorize
                if (parsed.fuelInfo != null) {
                    selectedCategory = "Gas & Fuel"
                    isDiscretionary = false
                } else if (parsed.items.any { it.category == ReceiptItemCategory.GROCERY }) {
                    selectedCategory = "Groceries"
                    isDiscretionary = false
                }

                // Map items
                pendingReceiptItems = parsed.items.map { item ->
                    ReceiptItem(
                        id = UUID.randomUUID().toString(),
                        transactionId = "",
                        name = item.name,
                        price = item.price,
                        quantity = item.quantity,
                        unitPrice = item.unitPrice,
                        category = item.category,
                        notes = item.rawLine
                    )
                }
            } catch (_: Exception) {
            } finally {
                isScanning = false
            }
        }
    }

    // Android system launcher for taking a photo with the phone camera.
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && tempCameraFileUri != null) {
            processReceipt(tempCameraFileUri!!)
        }
    }

    // Android system launcher for picking an existing image from the photo gallery.
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && onSavePickedUri != null) {
            coroutineScope.launch {
                val localUri = onSavePickedUri(uri)
                processReceipt(localUri)
            }
        }
    }

    // Creates a temp file URI and opens the camera app, showing a helpful toast if no camera app exists.
    fun launchCamera() {
        if (onCreateCaptureUri != null) {
            val (file, contentUri) = onCreateCaptureUri()
            tempCameraFileUri = Uri.fromFile(file).toString()
            try {
                cameraLauncher.launch(contentUri)
            } catch (_: Exception) {
                Toast.makeText(context, "No camera app available on this device", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Opens the Android photo picker filtered to images only.
    fun launchGallery() {
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    // Save button stays disabled until a positive number and a non-blank merchant are entered.
    val isValid = amountText.toDoubleOrNull() != null &&
            (amountText.toDoubleOrNull() ?: 0.0) > 0.0 &&
            merchantText.isNotBlank()

    // Packages all form fields (including the chosen transaction date), sends them to `TransactionsViewModel`, and closes.
    fun submitTransaction() {
        val amount = amountText.toDoubleOrNull() ?: return
        val transactionTimestampMillis = if (selectedEpochDay == todayEpochDay) {
            System.currentTimeMillis()
        } else {
            LocalDate.ofEpochDay(selectedEpochDay)
                .atTime(12, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }
        onSaveTransaction(
            amount,
            merchantText,
            selectedCategory,
            selectedType,
            notesText,
            isDiscretionary && !isReimbursable && selectedType == TransactionType.DEBIT,
            pendingReceiptUri,
            pendingReceiptItems,
            noReceiptNeeded,
            selectedLinkedBill?.id,
            selectedLinkedDebt?.id,
            isReimbursable && selectedType == TransactionType.DEBIT,
            tripNameText.trim().ifBlank { "Work Trip" },
            yardNumberText.trim().ifBlank { null },
            if (selectedLinkedBill != null || selectedLinkedDebt != null) {
                maxOf(0.0, obligationFeeText.toDoubleOrNull() ?: 0.0)
            } else {
                0.0
            },
            transactionTimestampMillis,
            if (selectedEpochDay < todayEpochDay) includeBackdatedInBalance else true
        )
        onDismiss()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (initialIsReimbursable) "Snap Travel Receipt" else "Add Transaction",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { submitTransaction() },
                        enabled = isValid && !isScanning
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Save")
                    }
                }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Transaction Type Toggle (Expense vs Income)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedType == TransactionType.DEBIT,
                    onClick = {
                        selectedType = TransactionType.DEBIT
                        if (selectedCategory.equals("Income", ignoreCase = true)) {
                            selectedCategory = PREDEFINED_CATEGORIES.first()
                        }
                        if (!isReimbursable) {
                            isDiscretionary = true
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("Expense (Debit)")
                }
                SegmentedButton(
                    selected = selectedType == TransactionType.CREDIT,
                    onClick = {
                        selectedType = TransactionType.CREDIT
                        isDiscretionary = false
                        isReimbursable = false
                        if (selectedCategory.equals("Food & Dining", ignoreCase = true) ||
                            selectedCategory.equals("Uncategorized", ignoreCase = true)
                        ) {
                            selectedCategory = "Income"
                        }
                        pendingReceiptUri = null
                        pendingReceiptItems = emptyList()
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("Deposit (Income)")
                }
            }

            // 2. Amount & Merchant Inputs (primary fields above the fold)
            OutlinedTextField(
                value = amountText,
                onValueChange = { input ->
                    if (input.isEmpty() || input.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                        amountText = input
                    }
                },
                label = { Text("Amount") },
                prefix = { Text("$") },
                placeholder = { Text("0.00") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next
                ),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = merchantText,
                onValueChange = { merchantText = it },
                label = { Text(if (selectedType == TransactionType.CREDIT) "Source / Payor" else "Merchant / Payee") },
                placeholder = {
                    Text(
                        if (selectedType == TransactionType.CREDIT) "e.g. Payroll, Direct Deposit, Refund"
                        else "e.g. McDonald's, Starbucks, Kroger, Shell"
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // 3. Transaction Date (Today, Yesterday, or Pick Date...)
            val isCustomDate = selectedEpochDay != todayEpochDay && selectedEpochDay != yesterdayEpochDay
            val customDateLabel = if (isCustomDate) {
                LocalDate.ofEpochDay(selectedEpochDay).format(customDateFormatter)
            } else {
                "Pick Date..."
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Transaction Date",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedEpochDay == todayEpochDay,
                        onClick = { selectedEpochDay = todayEpochDay },
                        label = { Text("Today", maxLines = 1, softWrap = false) }
                    )
                    FilterChip(
                        selected = selectedEpochDay == yesterdayEpochDay,
                        onClick = { selectedEpochDay = yesterdayEpochDay },
                        label = { Text("Yesterday", maxLines = 1, softWrap = false) }
                    )
                    FilterChip(
                        selected = isCustomDate,
                        onClick = { showDatePicker = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.CalendarToday,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = customDateLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            // Backdated entries default OFF for Bank Balance so past charges don't double-deduct.
            AnimatedVisibility(visible = selectedEpochDay < todayEpochDay) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Update Bank Balance",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Off by default since past charges are usually already reflected in your bank balance",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = includeBackdatedInBalance,
                            onCheckedChange = { includeBackdatedInBalance = it }
                        )
                    }
                }
            }

            // 4. Category Chips & Need (Essential) / Want (Discretionary) Toggle
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(availableCategories) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat) }
                        )
                    }
                    if (onAddCustomCategory != null) {
                        item {
                            AssistChip(
                                onClick = { showAddCategoryDialog = true },
                                label = { Text("+ Custom") },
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
                }
            }

            if (showAddCategoryDialog && onAddCustomCategory != null) {
                AddCustomCategoryDialog(
                    existingCategoryNames = availableCategories,
                    onDismiss = { showAddCategoryDialog = false },
                    onConfirm = { name, icon, defaultDisc ->
                        onAddCustomCategory(name, icon, defaultDisc)
                        selectedCategory = name
                        if (!isReimbursable && selectedType == TransactionType.DEBIT) {
                            isDiscretionary = defaultDisc
                        }
                        showAddCategoryDialog = false
                    }
                )
            }

            if (selectedType == TransactionType.DEBIT) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Spending Type",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !isDiscretionary || isReimbursable,
                                onClick = { isDiscretionary = false },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Verified,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text("Need (Essential)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = isDiscretionary && !isReimbursable,
                                onClick = {
                                    isDiscretionary = true
                                    isReimbursable = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.ShoppingBag,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text("Want (Discretionary)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            text = if (isReimbursable) {
                                "Work-reimbursable expenses are excluded from personal discretionary spending."
                            } else if (isDiscretionary) {
                                "Optional spending tracked in 'What if I invested'."
                            } else {
                                "Essential living cost, bill, or obligation."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 5. Receipt Photo & OCR Card (for Expenses)
            if (selectedType == TransactionType.DEBIT && onScanReceipt != null) {
                if (isScanning) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "Scanning receipt with ML Kit...",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                            Text(
                                text = "Extracting merchant, total, and itemizing groceries/fuel...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                } else if (pendingReceiptUri != null) {
                    // Receipt attached preview
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable { showZoomImage = true }
                            ) {
                                AsyncImage(
                                    model = pendingReceiptUri,
                                    contentDescription = "Receipt photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.BottomEnd
                                ) {
                                    Icon(
                                        Icons.Default.ZoomIn,
                                        contentDescription = "Zoom",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp).padding(2.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Receipt Attached",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    if (pendingReceiptItems.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "${pendingReceiptItems.size} items",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "Amounts & merchant pre-filled above",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = { launchCamera() },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) {
                                        Text("Retake", style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(
                                        onClick = {
                                            pendingReceiptUri = null
                                            pendingReceiptItems = emptyList()
                                        },
                                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) {
                                        Text("Remove", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Card offering receipt scan or upload
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("🧾", fontSize = 18.sp)
                                Text(
                                    text = "Scan or Upload Receipt",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "Snap a picture to automatically fill merchant, amount, and itemize groceries or fuel.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { launchCamera() },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Take Photo", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = { launchGallery() },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Gallery", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "No Receipt Needed",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Switch(
                                    checked = noReceiptNeeded,
                                    onCheckedChange = { noReceiptNeeded = it }
                                )
                            }
                        }
                    }
                }
            }

            // 6A. Collapsible Link to Bill or Debt (Optional)
            val obligationExpanded = showObligationSection || selectedLinkedBill != null || selectedLinkedDebt != null
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showObligationSection = !obligationExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("🏷️", fontSize = 18.sp)
                            Column {
                                Text(
                                    text = "Link to Bill or Debt",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = selectedLinkedBill?.name
                                        ?: selectedLinkedDebt?.name
                                        ?: "Optional — auto-updates balance & marks paid",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = if (obligationExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (obligationExpanded) "Collapse" else "Expand"
                        )
                    }

                    AnimatedVisibility(visible = obligationExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Obligation type selector: None, Bill, Debt
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedLinkedType == null,
                                    onClick = {
                                        selectedLinkedType = null
                                        selectedLinkedBill = null
                                        selectedLinkedDebt = null
                                    },
                                    label = { Text("None", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selectedLinkedType == ObligationType.BILL,
                                    onClick = {
                                        selectedLinkedType = ObligationType.BILL
                                        selectedLinkedDebt = null
                                    },
                                    label = { Text("Bill", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selectedLinkedType == ObligationType.DEBT,
                                    onClick = {
                                        selectedLinkedType = ObligationType.DEBT
                                        selectedLinkedBill = null
                                    },
                                    label = { Text("Debt", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (selectedLinkedType == ObligationType.BILL) {
                                if (bills.isEmpty()) {
                                    Text(
                                        "No bills registered.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        "Select Bill:",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(bills) { bill ->
                                            val isSelected = selectedLinkedBill?.id == bill.id
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    if (isSelected) {
                                                        selectedLinkedBill = null
                                                    } else {
                                                        selectedLinkedBill = bill
                                                        if (merchantText.isBlank()) merchantText = bill.name
                                                        if (amountText.isBlank()) amountText = String.format(Locale.US, "%.2f", bill.amount)
                                                        selectedCategory = bill.category
                                                        isDiscretionary = false
                                                        noReceiptNeeded = true
                                                    }
                                                },
                                                label = {
                                                    Text(
                                                        "${bill.name} (${currencyFormat.format(bill.amount)})",
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            } else if (selectedLinkedType == ObligationType.DEBT) {
                                if (debts.isEmpty()) {
                                    Text(
                                        "No debts registered.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        "Select Debt:",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(debts) { debt ->
                                            val isSelected = selectedLinkedDebt?.id == debt.id
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    if (isSelected) {
                                                        selectedLinkedDebt = null
                                                    } else {
                                                        selectedLinkedDebt = debt
                                                        if (merchantText.isBlank()) merchantText = debt.name
                                                        if (amountText.isBlank()) amountText = String.format(Locale.US, "%.2f", debt.minimumPayment)
                                                        selectedCategory = if (debt.type == DebtType.CREDIT_CARD) "Debt Payment" else "Debts"
                                                        isDiscretionary = false
                                                        noReceiptNeeded = true
                                                    }
                                                },
                                                label = {
                                                    Text(
                                                        "${debt.name} (Min: ${currencyFormat.format(debt.minimumPayment)})",
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            if (selectedLinkedBill != null || selectedLinkedDebt != null) {
                                OutlinedTextField(
                                    value = obligationFeeText,
                                    onValueChange = { input ->
                                        if (input.isEmpty() || input.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                            obligationFeeText = input
                                        }
                                    },
                                    label = { Text("Processing / Convenience Fee $ (Optional)") },
                                    placeholder = { Text("e.g. 17.50 (logged separately under Fees)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // 6B. Collapsible Work Travel Reimbursement (auto-expanded when initialIsReimbursable == true)
            if (selectedType == TransactionType.DEBIT) {
                val travelExpanded = showTravelSection || isReimbursable
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isReimbursable) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTravelSection = !travelExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Work Travel Reimbursement",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = if (isReimbursable) "Active — excluded from personal Safe-to-Spend" else "Optional — tag refundable work expenses",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (travelExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (travelExpanded) "Collapse" else "Expand"
                            )
                        }

                        AnimatedVisibility(visible = travelExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Refundable Work Expense?",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            text = "Logs under Work Travel reimbursements.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Switch(
                                        checked = isReimbursable,
                                        onCheckedChange = { checked ->
                                            isReimbursable = checked
                                            if (checked) isDiscretionary = false
                                        }
                                    )
                                }

                                if (isReimbursable) {
                                    Text(
                                        text = "Travel Expense Category",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(listOf("Gas", "Airfare", "Laundry", "Hotel", "Meals", "Work Travel")) { travelCat ->
                                            FilterChip(
                                                selected = selectedCategory.equals(travelCat, ignoreCase = true) ||
                                                    (travelCat == "Gas" && selectedCategory.equals("Gas & Fuel", ignoreCase = true)),
                                                onClick = { selectedCategory = travelCat },
                                                label = { Text(travelCat, maxLines = 1, softWrap = false) }
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = tripNameText,
                                        onValueChange = { tripNameText = it },
                                        label = { Text("Deployment / Trip Name") },
                                        placeholder = { Text("e.g. Chicago Conf (defaults to Work Trip)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (availableTripNames.isNotEmpty()) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(availableTripNames) { trip ->
                                                FilterChip(
                                                    selected = tripNameText.trim().equals(trip, ignoreCase = true),
                                                    onClick = { tripNameText = trip },
                                                    label = { Text(trip, maxLines = 1, softWrap = false) }
                                                )
                                            }
                                        }
                                    }
                                    OutlinedTextField(
                                        value = yardNumberText,
                                        onValueChange = { yardNumberText = it },
                                        label = { Text("Yard Number") },
                                        placeholder = { Text("Required to expense, e.g. 412") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (availableYardNumbers.isNotEmpty()) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(availableYardNumbers) { yard ->
                                                FilterChip(
                                                    selected = yardNumberText.trim().equals(yard, ignoreCase = true),
                                                    onClick = { yardNumberText = yard },
                                                    label = { Text("Yard #$yard", maxLines = 1, softWrap = false) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6C. Collapsible Notes Section
            val notesExpanded = showNotesSection || notesText.isNotBlank()
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showNotesSection = !notesExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Notes (Optional)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            if (!notesExpanded) {
                                Text(
                                    text = "Tap to add a memo or extra details",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (notesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (notesExpanded) "Collapse" else "Expand"
                        )
                    }
                    AnimatedVisibility(visible = notesExpanded) {
                        OutlinedTextField(
                            value = notesText,
                            onValueChange = { notesText = it },
                            label = { Text("Notes") },
                            placeholder = { Text("Add any extra details...") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Save Button
            Button(
                onClick = { submitTransaction() },
                enabled = isValid && !isScanning,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = if (pendingReceiptUri != null) "Save Transaction & Receipt" else "Save Transaction",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }

    // Material 3 DatePickerDialog for backdating expenses or income.
    if (showDatePicker) {
        val initialUtcMillis = DateTimeUtils.toStartOfDayMillis(
            LocalDate.ofEpochDay(selectedEpochDay),
            ZoneId.of("UTC")
        )
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            selectedEpochDay = DateTimeUtils.toLocalDate(millis, ZoneId.of("UTC")).toEpochDay()
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    // Zoom Dialog for Receipt Image Preview
    if (showZoomImage && pendingReceiptUri != null) {
        Dialog(
            onDismissRequest = { showZoomImage = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = pendingReceiptUri,
                        contentDescription = "Zoomed Receipt",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    IconButton(
                        onClick = { showZoomImage = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }
    }
}
