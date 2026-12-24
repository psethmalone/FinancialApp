/**
 * WHAT THIS FILE IS:
 * The pop-up bottom sheet (`TransactionDetailSheetHost` + `TransactionDetailSheet`) that opens whenever
 * you tap a transaction anywhere in the app. From here you can edit details, toggle Discretionary or
 * Refundable Work Expense status, tag/untag a Bill or Debt, attach/scan/zoom a receipt photo, and add,
 * edit, or delete itemized receipt items.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `TransactionDetailSheetHost` connects the sheet to `TransactionsViewModel`, watching live updates
 *   from Room (`uiState.transactions` and `getReceiptItems(...)`) and forwarding every button tap as a
 *   `TransactionsUiEvent`.
 * - Tagging a Bill/Debt or deleting the transaction routes through `TransactionsViewModel` ->
 *   `ObligationTransactionSyncHelper` so Bills and Debts stay synchronized.
 * - Changing details, reimbursement status, or receipt photos on a work expense routes through
 *   `TransactionsViewModel` -> `TravelRepository` so Travel Reimbursements stay synchronized.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: labels, helper descriptions, dialog button text, and card corner radii/padding.
 * - Leave alone: `TransactionDetailSheetHost`'s `TransactionsUiEvent` wiring, the receipt camera/gallery
 *   launchers, and `ReceiptDatePickerRow`'s timestamp conversion math.
 */
package com.example.financehome.ui.transactions

import android.app.DatePickerDialog
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.ReceiptItemCategory
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.ObligationType
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Smart "bridge" composable that plugs `TransactionDetailSheet` into `TransactionsViewModel`.
 * Using this host means Dashboard, Transactions, Receipts, and Swipe Categorize can all share
 * the exact same detail sheet without duplicating ViewModel wiring.
 */
@Composable
fun TransactionDetailSheetHost(
    transaction: Transaction?,
    viewModel: TransactionsViewModel,
    onDismiss: () -> Unit,
    onTransactionUpdated: (Transaction?) -> Unit,
    initialOpenReceiptCapture: Boolean = false,
    onClearReceiptCapture: () -> Unit = {}
) {
    if (transaction == null) return

    val uiState by viewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    // Look up the latest version of this transaction in `uiState.transactions` so edits/scans update live while open.
    val liveTransaction = remember(transaction, uiState.transactions) {
        uiState.transactions.find { it.id == transaction.id } ?: transaction
    }
    // Live list of itemized receipt rows (groceries, fuel, tax, etc.) stored for this transaction.
    val receiptItems by viewModel.getReceiptItems(liveTransaction.id)
        .collectAsState(initial = emptyList<ReceiptItem>())

    TransactionDetailSheet(
        transaction = liveTransaction,
        receiptItems = receiptItems,
        isScanning = uiState.isScanningReceipt,
        currencyFormat = currencyFormat,
        bills = uiState.bills,
        debts = uiState.debts,
        availableCategories = uiState.availableCategories,
        availableTripNames = uiState.availableTripNames,
        availableYardNumbers = uiState.availableYardNumbers,
        currentTripName = uiState.tripNameByTransactionId[liveTransaction.id],
        onAddCustomCategory = { name, icon, defaultDisc ->
            viewModel.onEvent(
                TransactionsUiEvent.AddCustomCategory(
                    name = name,
                    icon = icon,
                    defaultIsDiscretionary = defaultDisc
                )
            )
        },
        initialOpenReceiptCapture = initialOpenReceiptCapture,
        onClearReceiptCapture = onClearReceiptCapture,
        onDismiss = onDismiss,
        onUpdateCategory = { newCategory ->
            viewModel.onEvent(TransactionsUiEvent.UpdateTransactionCategory(liveTransaction, newCategory))
            onTransactionUpdated(liveTransaction.copy(category = newCategory))
        },
        onUpdateTransaction = { updatedTx ->
            viewModel.onEvent(TransactionsUiEvent.UpdateTransactionDetails(updatedTx))
            onTransactionUpdated(updatedTx)
        },
        onToggleDiscretionary = { isDiscretionary ->
            viewModel.onEvent(TransactionsUiEvent.ToggleDiscretionary(liveTransaction, isDiscretionary))
            onTransactionUpdated(
                liveTransaction.copy(
                    isReimbursable = liveTransaction.isReimbursable,
                    reimbursementStatus = liveTransaction.reimbursementStatus,
                    isDiscretionary = isDiscretionary
                )
            )
        },
        onToggleReimbursable = { isReimbursable ->
            viewModel.onEvent(TransactionsUiEvent.ToggleReimbursable(liveTransaction, isReimbursable))
            onTransactionUpdated(
                liveTransaction.copy(
                    isReimbursable = isReimbursable,
                    reimbursementStatus = if (isReimbursable) "PENDING" else "NONE",
                    isDiscretionary = if (isReimbursable) false else liveTransaction.isDiscretionary
                )
            )
        },
        onSetReimbursementStatus = { newStatus ->
            viewModel.onEvent(TransactionsUiEvent.SetReimbursementStatus(liveTransaction, newStatus))
            onTransactionUpdated(
                liveTransaction.copy(
                    isReimbursable = newStatus != "NONE",
                    reimbursementStatus = newStatus,
                    isDiscretionary = if (newStatus != "NONE") false else liveTransaction.isDiscretionary
                )
            )
        },
        onUpdateTravelMetadata = { tripName, yardNumber ->
            val cleanYard = yardNumber?.trim()?.ifEmpty { null }
            viewModel.onEvent(
                TransactionsUiEvent.UpdateTransactionTravelMetadata(
                    transaction = liveTransaction,
                    tripName = tripName,
                    yardNumber = cleanYard
                )
            )
            onTransactionUpdated(
                liveTransaction.copy(
                    isReimbursable = true,
                    reimbursementStatus = liveTransaction.reimbursementStatus.takeIf { it != "NONE" } ?: "PENDING",
                    isDiscretionary = false,
                    yardNumber = cleanYard
                )
            )
        },
        onDelete = {
            viewModel.onEvent(TransactionsUiEvent.DeleteTransaction(liveTransaction))
            onDismiss()
        },
        onCreateCaptureUri = { viewModel.createReceiptCaptureFile() },
        onSavePickedUri = { uri -> viewModel.savePickedImageToInternalStorage(uri) },
        onAttachReceipt = { uriStr ->
            viewModel.onEvent(TransactionsUiEvent.AttachReceipt(liveTransaction.id, uriStr))
        },
        onAddItem = { item -> viewModel.onEvent(TransactionsUiEvent.AddReceiptItem(item)) },
        onUpdateItem = { item -> viewModel.onEvent(TransactionsUiEvent.UpdateReceiptItem(item)) },
        onDeleteItem = { item -> viewModel.onEvent(TransactionsUiEvent.DeleteReceiptItem(item)) },
        onRemoveReceipt = { viewModel.onEvent(TransactionsUiEvent.RemoveReceipt(liveTransaction.id)) },
        onToggleNoReceipt = {
            val newNoReceipt = !liveTransaction.noReceiptNeeded
            viewModel.onEvent(TransactionsUiEvent.MarkNoReceiptNeeded(liveTransaction.id, newNoReceipt))
            onTransactionUpdated(liveTransaction.copy(noReceiptNeeded = newNoReceipt))
        },
        onLinkToBill = { billId, feeAmount ->
            viewModel.onEvent(TransactionsUiEvent.LinkTransactionToBill(liveTransaction.id, billId, feeAmount))
            onTransactionUpdated(
                liveTransaction.copy(
                    linkedBillId = billId,
                    linkedDebtId = null,
                    isDiscretionary = false,
                    noReceiptNeeded = true
                )
            )
        },
        onLinkToDebt = { debtId, amount, feeAmount ->
            viewModel.onEvent(TransactionsUiEvent.LinkTransactionToDebt(liveTransaction.id, debtId, amount, feeAmount))
            onTransactionUpdated(
                liveTransaction.copy(
                    linkedDebtId = debtId,
                    linkedBillId = null,
                    isDiscretionary = false,
                    noReceiptNeeded = true
                )
            )
        },
        onUnlinkObligation = {
            viewModel.onEvent(TransactionsUiEvent.UnlinkTransactionObligation(liveTransaction.id))
            onTransactionUpdated(
                liveTransaction.copy(
                    linkedBillId = null,
                    linkedDebtId = null
                )
            )
        }
    )
}

/**
 * The visual ModalBottomSheet for inspecting and editing a single transaction, its bill/debt link,
 * its work reimbursement status, and its attached receipt & itemized line items.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailSheet(
    transaction: Transaction,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onUpdateCategory: (String) -> Unit,
    onToggleDiscretionary: (Boolean) -> Unit,
    onDelete: () -> Unit,
    receiptItems: List<ReceiptItem> = emptyList(),
    isScanning: Boolean = false,
    bills: List<Bill> = emptyList(),
    debts: List<Debt> = emptyList(),
    onCreateCaptureUri: (() -> Pair<File, Uri>)? = null,
    onSavePickedUri: (suspend (Uri) -> String)? = null,
    onAttachReceipt: ((String) -> Unit)? = null,
    onAddItem: ((ReceiptItem) -> Unit)? = null,
    onUpdateItem: ((ReceiptItem) -> Unit)? = null,
    onDeleteItem: ((ReceiptItem) -> Unit)? = null,
    onRemoveReceipt: (() -> Unit)? = null,
    onToggleNoReceipt: (() -> Unit)? = null,
    onLinkToBill: ((String, Double) -> Unit)? = null,
    onLinkToDebt: ((String, Double, Double) -> Unit)? = null,
    onUnlinkObligation: (() -> Unit)? = null,
    onToggleReimbursable: ((Boolean) -> Unit)? = null,
    onSetReimbursementStatus: ((String) -> Unit)? = null,
    onUpdateTransaction: ((Transaction) -> Unit)? = null,
    initialOpenReceiptCapture: Boolean = false,
    onClearReceiptCapture: () -> Unit = {},
    availableCategories: List<String> = PREDEFINED_CATEGORIES,
    onAddCustomCategory: ((name: String, icon: String, defaultIsDiscretionary: Boolean) -> Unit)? = null,
    availableTripNames: List<String> = emptyList(),
    availableYardNumbers: List<String> = emptyList(),
    currentTripName: String? = null,
    onUpdateTravelMetadata: ((tripName: String, yardNumber: String?) -> Unit)? = null
) {
    // Temporary popup & inline-editor states kept while this sheet is open.
    var showZoomImage by remember { mutableStateOf(false) }
    var showAddItemDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var addCategoryFromEdit by remember { mutableStateOf(false) }
    var showEditDetails by remember(transaction.id) { mutableStateOf(false) }
    var editMerchant by remember(transaction.id, transaction.merchant) { mutableStateOf(transaction.merchant) }
    var editAmountText by remember(transaction.id, transaction.amount) {
        mutableStateOf(String.format(Locale.US, "%.2f", transaction.amount))
    }
    var editType by remember(transaction.id, transaction.type) { mutableStateOf(transaction.type) }
    var editCategory by remember(transaction.id, transaction.category) { mutableStateOf(transaction.category) }
    var editTimestampMillis by remember(transaction.id, transaction.timestampMillis) {
        mutableStateOf(transaction.timestampMillis)
    }
    var editYardNumber by remember(transaction.id, transaction.yardNumber) {
        mutableStateOf(transaction.yardNumber.orEmpty())
    }
    var editNotes by remember(transaction.id, transaction.notes) {
        mutableStateOf(transaction.notes.orEmpty())
    }
    val isWorkReimbursable = transaction.isReimbursable || transaction.reimbursementStatus != "NONE"
    var reimbTripNameText by remember(transaction.id) { mutableStateOf(currentTripName.orEmpty()) }
    var reimbYardNumberText by remember(transaction.id) { mutableStateOf(transaction.yardNumber.orEmpty()) }
    var userEditedTripName by remember(transaction.id) { mutableStateOf(false) }
    var userEditedYardNumber by remember(transaction.id) { mutableStateOf(false) }
    LaunchedEffect(transaction.id, currentTripName) {
        val incoming = currentTripName.orEmpty()
        if (!userEditedTripName && incoming.isNotBlank() && reimbTripNameText.isBlank()) {
            reimbTripNameText = incoming
        }
    }
    LaunchedEffect(transaction.id, transaction.yardNumber) {
        val incoming = transaction.yardNumber.orEmpty()
        if (!userEditedYardNumber && incoming.isNotBlank() && reimbYardNumberText.isBlank()) {
            reimbYardNumberText = incoming
        }
    }
    fun hasPendingTravelMetadataEdits(): Boolean {
        val persistedTrip = currentTripName?.trim().orEmpty()
        val editedTrip = reimbTripNameText.trim()
        val tripChanged = editedTrip.isNotBlank() && editedTrip != persistedTrip
        val persistedYard = transaction.yardNumber?.trim().orEmpty()
        val editedYard = reimbYardNumberText.trim()
        val yardChanged = editedYard != persistedYard
        return isWorkReimbursable && onUpdateTravelMetadata != null && (tripChanged || yardChanged)
    }
    // Save typed Trip / Yard changes automatically after the user pauses typing for 350ms.
    LaunchedEffect(isWorkReimbursable, reimbTripNameText, reimbYardNumberText, transaction.yardNumber, currentTripName) {
        if (hasPendingTravelMetadataEdits()) {
            kotlinx.coroutines.delay(350L)
            onUpdateTravelMetadata?.invoke(
                reimbTripNameText.trim().ifBlank { "Work Trip" },
                reimbYardNumberText.trim().ifEmpty { null }
            )
        }
    }
    val dismissWithFlush: () -> Unit = {
        if (hasPendingTravelMetadataEdits()) {
            onUpdateTravelMetadata?.invoke(
                reimbTripNameText.trim().ifBlank { "Work Trip" },
                reimbYardNumberText.trim().ifEmpty { null }
            )
        }
        onDismiss()
    }
    var editingItem by remember { mutableStateOf<ReceiptItem?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var tempCameraFileUri by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val dateFmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }
    val txDateText = remember(transaction.timestampMillis) {
        Instant.ofEpochMilli(transaction.timestampMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(dateFmt)
    }

    // Launches the Android camera and attaches the resulting photo (triggering OCR).
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && tempCameraFileUri != null) {
            onAttachReceipt?.invoke(tempCameraFileUri!!)
        }
    }

    // Launches the Android photo gallery and copies the chosen image into private app storage.
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && onSavePickedUri != null) {
            coroutineScope.launch {
                val localUri = onSavePickedUri(uri)
                onAttachReceipt?.invoke(localUri)
            }
        }
    }

    // Launches the system camera app safely, showing a toast if no camera app is available.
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

    // If the user opened this sheet specifically via a "Snap Receipt" button, auto-launch the camera once.
    LaunchedEffect(transaction.id, initialOpenReceiptCapture) {
        if (initialOpenReceiptCapture && onCreateCaptureUri != null) {
            onClearReceiptCapture()
            launchCamera()
        }
    }

    fun launchGallery() {
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    // Pre-compute category totals from the itemized receipt lines for the summary chips.
    val groceryTotal = receiptItems.filter { it.category == ReceiptItemCategory.GROCERY }.sumOf { it.price }
    val fuelItems = receiptItems.filter { it.category == ReceiptItemCategory.FUEL }
    val fuelTotal = fuelItems.sumOf { it.price }
    val householdTotal = receiptItems.filter { it.category == ReceiptItemCategory.HOUSEHOLD }.sumOf { it.price }
    val taxTotal = receiptItems.filter { it.category == ReceiptItemCategory.TAX }.sumOf { it.price }
    val otherTotal = receiptItems.filter {
        it.category != ReceiptItemCategory.GROCERY &&
            it.category != ReceiptItemCategory.FUEL &&
            it.category != ReceiptItemCategory.HOUSEHOLD &&
            it.category != ReceiptItemCategory.TAX
    }.sumOf { it.price }

    ModalBottomSheet(
        onDismissRequest = dismissWithFlush,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Transaction Details",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                )
                if (onUpdateTransaction != null) {
                    TextButton(onClick = { showEditDetails = !showEditDetails }) {
                        Icon(
                            imageVector = if (showEditDetails) Icons.Default.Close else Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (showEditDetails) "Close Edit" else "Edit Details")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = transaction.merchant,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            transaction.category,
                            txDateText,
                            transaction.yardNumber?.takeIf { it.isNotBlank() }?.let { "Yard #$it" }
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!transaction.notes.isNullOrBlank()) {
                        Text(
                            text = transaction.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = (if (transaction.type == TransactionType.DEBIT) "-" else "+") + currencyFormat.format(transaction.amount),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (transaction.type == TransactionType.DEBIT) ColorExpense else ColorIncome
                    ),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End
                )
            }

            // Action-First 3-pill Quick Strip: Receipt | Work Expense | Category
            var showCategoryQuickPicker by remember(transaction.id) { mutableStateOf(false) }
            val hasAttachedReceipt = !transaction.receiptImageUri.isNullOrBlank() || receiptItems.isNotEmpty()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = hasAttachedReceipt,
                    onClick = {
                        if (onCreateCaptureUri != null) {
                            launchCamera()
                        } else if (onSavePickedUri != null) {
                            launchGallery()
                        }
                    },
                    enabled = onCreateCaptureUri != null || onSavePickedUri != null,
                    leadingIcon = {
                        Icon(
                            imageVector = if (hasAttachedReceipt) Icons.Default.CheckCircle else Icons.Default.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = { Text(if (hasAttachedReceipt) "Receipt" else "Snap", maxLines = 1, softWrap = false) },
                    modifier = Modifier.weight(1f)
                )
                if (onToggleReimbursable != null && transaction.type == TransactionType.DEBIT) {
                    FilterChip(
                        selected = isWorkReimbursable,
                        onClick = { onToggleReimbursable(!isWorkReimbursable) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.FlightTakeoff,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        label = { Text("Work", maxLines = 1, softWrap = false) },
                        modifier = Modifier.weight(1f)
                    )
                }
                FilterChip(
                    selected = showCategoryQuickPicker,
                    onClick = { showCategoryQuickPicker = !showCategoryQuickPicker },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Category,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = {
                        Text(
                            transaction.category.ifBlank { "Category" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.weight(1.2f)
                )
            }
            AnimatedVisibility(visible = showCategoryQuickPicker) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(availableCategories) { cat ->
                        FilterChip(
                            selected = transaction.category == cat,
                            onClick = {
                                onUpdateCategory(cat)
                                showCategoryQuickPicker = false
                            },
                            label = { Text(cat) }
                        )
                    }
                    if (onAddCustomCategory != null) {
                        item {
                            AssistChip(
                                onClick = {
                                    addCategoryFromEdit = false
                                    showAddCategoryDialog = true
                                },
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

            if (showEditDetails && onUpdateTransaction != null) {
                val parsedAmount = editAmountText.toDoubleOrNull()
                val categoryOptions = remember(editCategory, transaction.isReimbursable, availableCategories) {
                    val base = if (transaction.isReimbursable) {
                        availableCategories + listOf("Gas", "Airfare", "Laundry", "Hotel", "Rental Car", "Meals", "Mileage", "Supplies", "Work Travel")
                    } else {
                        availableCategories
                    }
                    (base + editCategory).filter { it.isNotBlank() }.distinct()
                }
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = editMerchant,
                            onValueChange = { editMerchant = it },
                            label = { Text("Merchant / Payee") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editAmountText,
                            onValueChange = { editAmountText = it },
                            label = { Text("Amount ($)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = editType == TransactionType.DEBIT,
                                onClick = { editType = TransactionType.DEBIT },
                                label = { Text("Expense (Debit)", maxLines = 1, softWrap = false) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = editType == TransactionType.CREDIT,
                                onClick = { editType = TransactionType.CREDIT },
                                label = { Text("Income (Credit)", maxLines = 1, softWrap = false) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        ReceiptDatePickerRow(
                            timestampMillis = editTimestampMillis,
                            onTimestampChange = { editTimestampMillis = it }
                        )
                        Text("Category", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            categoryOptions.forEach { cat ->
                                FilterChip(
                                    selected = editCategory.equals(cat, ignoreCase = true),
                                    onClick = { editCategory = cat },
                                    label = { Text(cat) }
                                )
                            }
                            if (onAddCustomCategory != null) {
                                AssistChip(
                                    onClick = {
                                        addCategoryFromEdit = true
                                        showAddCategoryDialog = true
                                    },
                                    label = { Text("+ Custom") }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = editYardNumber,
                            onValueChange = { editYardNumber = it },
                            label = { Text("Yard Number (Optional)") },
                            placeholder = { Text("e.g. 412") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (availableYardNumbers.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(availableYardNumbers) { yard ->
                                    FilterChip(
                                        selected = editYardNumber.trim().equals(yard, ignoreCase = true),
                                        onClick = { editYardNumber = yard },
                                        label = { Text("Yard #$yard", maxLines = 1, softWrap = false) }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = editNotes,
                            onValueChange = { editNotes = it },
                            label = { Text("Notes (Optional)") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { showEditDetails = false }) { Text("Cancel") }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    val cleanAmt = parsedAmount ?: transaction.amount
                                    val cleanYard = editYardNumber.trim().ifEmpty { null }
                                    val updated = transaction.copy(
                                        merchant = editMerchant.trim().ifBlank { transaction.merchant },
                                        amount = maxOf(0.0, cleanAmt),
                                        type = editType,
                                        category = editCategory.trim().ifBlank { transaction.category },
                                        timestampMillis = editTimestampMillis,
                                        yardNumber = cleanYard,
                                        notes = editNotes.trim().ifEmpty { null }
                                    )
                                    reimbYardNumberText = cleanYard.orEmpty()
                                    userEditedYardNumber = false
                                    onUpdateTransaction(updated)
                                    showEditDetails = false
                                },
                                enabled = editMerchant.isNotBlank() && parsedAmount != null && parsedAmount >= 0.0
                            ) {
                                Text("Save Changes")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Discretionary Spending",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Qualifies for 'What if I invested' tracker (eating out, frivolous spends, non-obligations)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = transaction.isDiscretionary,
                    onCheckedChange = { onToggleDiscretionary(it) }
                )
            }

            if (onToggleReimbursable != null && transaction.type == TransactionType.DEBIT) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isWorkReimbursable) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Refundable Work Expense",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = if (isWorkReimbursable) {
                                        "Active — synced with Travel Vault & excluded from Safe-to-Spend"
                                    } else {
                                        "Syncs with Work Travel Reimbursements and excludes from personal Safe-to-Spend"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = isWorkReimbursable,
                                onCheckedChange = { onToggleReimbursable(it) }
                            )
                        }

                        AnimatedVisibility(visible = isWorkReimbursable) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (onSetReimbursementStatus != null) {
                                    val activeStatus = transaction.reimbursementStatus.takeIf { it != "NONE" } ?: "PENDING"
                                    Text(
                                        text = "Reimbursement Status",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(
                                            listOf(
                                                "PENDING" to "Pending Reimb.",
                                                "SUBMITTED" to "Submitted",
                                                "REIMBURSED" to "Reimbursed"
                                            )
                                        ) { (code, label) ->
                                            FilterChip(
                                                selected = activeStatus == code,
                                                onClick = { onSetReimbursementStatus(code) },
                                                label = { Text(label) }
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = "Travel Expense Category",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(listOf("Gas", "Airfare", "Laundry", "Hotel", "Meals", "Work Travel")) { travelCat ->
                                        FilterChip(
                                            selected = transaction.category.equals(travelCat, ignoreCase = true) ||
                                                (travelCat == "Gas" && transaction.category.equals("Gas & Fuel", ignoreCase = true)),
                                            onClick = { onUpdateCategory(travelCat) },
                                            label = { Text(travelCat, maxLines = 1, softWrap = false) }
                                        )
                                    }
                                }

                                if (onUpdateTravelMetadata != null) {
                                    OutlinedTextField(
                                        value = reimbTripNameText,
                                        onValueChange = {
                                            userEditedTripName = true
                                            reimbTripNameText = it
                                        },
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
                                                    selected = reimbTripNameText.trim().equals(trip, ignoreCase = true),
                                                    onClick = {
                                                        userEditedTripName = true
                                                        reimbTripNameText = trip
                                                        onUpdateTravelMetadata(
                                                            trip,
                                                            reimbYardNumberText.trim().ifEmpty { null }
                                                        )
                                                    },
                                                    label = { Text(trip, maxLines = 1, softWrap = false) }
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = reimbYardNumberText,
                                        onValueChange = {
                                            userEditedYardNumber = true
                                            reimbYardNumberText = it
                                        },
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
                                                    selected = reimbYardNumberText.trim().equals(yard, ignoreCase = true),
                                                    onClick = {
                                                        userEditedYardNumber = true
                                                        reimbYardNumberText = yard
                                                        editYardNumber = yard
                                                        onUpdateTravelMetadata(
                                                            reimbTripNameText.trim().ifBlank { "Work Trip" },
                                                            yard
                                                        )
                                                    },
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

            if (showAddCategoryDialog && onAddCustomCategory != null) {
                AddCustomCategoryDialog(
                    existingCategoryNames = availableCategories,
                    onDismiss = { showAddCategoryDialog = false },
                    onConfirm = { name, icon, defaultDisc ->
                        onAddCustomCategory(name, icon, defaultDisc)
                        if (addCategoryFromEdit) {
                            editCategory = name
                        } else {
                            onUpdateCategory(name)
                        }
                        showAddCategoryDialog = false
                    }
                )
            }

            HorizontalDivider()

            val hasObligationLink = transaction.linkedBillId != null || transaction.linkedDebtId != null
            var showObligationLinkSection by remember(transaction.id, hasObligationLink) {
                mutableStateOf(hasObligationLink)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showObligationLinkSection = !showObligationLinkSection }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Bill / Debt Obligation Link",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Icon(
                    imageVector = if (showObligationLinkSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (showObligationLinkSection) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showObligationLinkSection) {
                if (transaction.linkedBillId != null) {
                val linkedBill = bills.find { it.id == transaction.linkedBillId }
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Linked to Bill",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = linkedBill?.name ?: "Bill (${transaction.linkedBillId})",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        if (onUnlinkObligation != null) {
                            TextButton(onClick = onUnlinkObligation) {
                                Text("Unlink", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            } else if (transaction.linkedDebtId != null) {
                val linkedDebt = debts.find { it.id == transaction.linkedDebtId }
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Linked to Debt",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = linkedDebt?.name ?: "Debt (${transaction.linkedDebtId})",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        if (onUnlinkObligation != null) {
                            TextButton(onClick = onUnlinkObligation) {
                                Text("Unlink", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { showLinkDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tag to Bill or Debt", style = MaterialTheme.typography.labelLarge)
                }
            }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Receipt & Items",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (transaction.hasItemizedReceipt || receiptItems.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "${receiptItems.size} items",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { launchCamera() },
                        enabled = !isScanning && onCreateCaptureUri != null
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = "Take Photo")
                    }
                    IconButton(
                        onClick = { launchGallery() },
                        enabled = !isScanning && onSavePickedUri != null
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "Pick Photo")
                    }
                }
            }

            if (isScanning) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Scanning receipt with ML Kit...",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        Text(
                            text = "Extracting line items, fuel details, and calculating category breakdowns...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            if (transaction.receiptImageUri != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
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
                                model = transaction.receiptImageUri,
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
                            Text(
                                text = "Receipt Attached",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Tap thumbnail to inspect full receipt",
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
                                    onClick = { launchGallery() },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text("Gallery", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(
                                    onClick = { onRemoveReceipt?.invoke() },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text("Remove", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            } else if (!isScanning && receiptItems.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = if (transaction.noReceiptNeeded) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (transaction.noReceiptNeeded) "No receipt needed" else "No receipt attached",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = if (transaction.noReceiptNeeded) {
                                    "This transaction is excluded from missing receipt reminders."
                                } else {
                                    "Snap a picture or choose from gallery to itemize groceries, fuel, and expenses."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (onToggleNoReceipt != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = onToggleNoReceipt,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (transaction.noReceiptNeeded) Icons.Default.Check else Icons.Default.Block,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (transaction.noReceiptNeeded) "Require Receipt Again" else "Mark as No Receipt Needed",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (receiptItems.isNotEmpty()) {
                Text(
                    text = "Category Summary",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (groceryTotal > 0) {
                        item {
                            CategoryBreakdownChip(
                                emoji = "🛒",
                                label = "Groceries",
                                amount = currencyFormat.format(groceryTotal),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                textColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    if (fuelTotal > 0) {
                        val fuelSummaryDetail = fuelItems.firstOrNull { it.quantity > 1.0 && it.unitPrice != null }
                        val detailText = if (fuelSummaryDetail != null) {
                            "${fuelSummaryDetail.quantity} gal @ $${String.format(Locale.US, "%.3f", fuelSummaryDetail.unitPrice)}/gal"
                        } else null

                        item {
                            CategoryBreakdownChip(
                                emoji = "⛽",
                                label = "Fuel",
                                amount = currencyFormat.format(fuelTotal),
                                detail = detailText,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                textColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    if (householdTotal > 0) {
                        item {
                            CategoryBreakdownChip(
                                emoji = "🧻",
                                label = "Household",
                                amount = currencyFormat.format(householdTotal),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                textColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                    if (taxTotal > 0) {
                        item {
                            CategoryBreakdownChip(
                                emoji = "🧾",
                                label = "Tax",
                                amount = currencyFormat.format(taxTotal),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (otherTotal > 0) {
                        item {
                            CategoryBreakdownChip(
                                emoji = "📦",
                                label = "Other",
                                amount = currencyFormat.format(otherTotal),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Itemized Items (${receiptItems.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    TextButton(
                        onClick = { showAddItemDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Item", style = MaterialTheme.typography.labelSmall)
                    }
                }

                receiptItems.forEach { item ->
                    ReceiptItemRow(
                        item = item,
                        currencyFormat = currencyFormat,
                        onClick = { editingItem = item }
                    )
                }
            } else if (transaction.receiptImageUri != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Itemized Items",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    TextButton(
                        onClick = { showAddItemDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Item", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text(
                    text = "No line items detected automatically. You can add items manually using the button above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            if (!transaction.notes.isNullOrBlank()) {
                Text(
                    text = "Notes: ${transaction.notes}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Delete, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Delete Transaction")
            }
        }
    }

    // Confirmation dialog preventing accidental transaction deletions.
    if (showDeleteConfirm) {
        val formattedAmount = currencyFormat.format(transaction.amount)
        val rollbackHint = if (transaction.linkedBillId != null || transaction.linkedDebtId != null) {
            " Any linked bill or debt payment will also be rolled back."
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Transaction?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Remove \"${transaction.merchant}\" ($formattedAmount)? This cannot be undone.$rollbackHint")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showZoomImage && transaction.receiptImageUri != null) {
        Dialog(
            onDismissRequest = { showZoomImage = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = transaction.receiptImageUri,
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

    if (showAddItemDialog) {
        AddReceiptItemDialog(
            transactionId = transaction.id,
            onDismiss = { showAddItemDialog = false },
            onAdd = { newItem ->
                onAddItem?.invoke(newItem)
                showAddItemDialog = false
            }
        )
    }

    editingItem?.let { item ->
        EditReceiptItemDialog(
            item = item,
            onDismiss = { editingItem = null },
            onSave = { updated ->
                onUpdateItem?.invoke(updated)
                editingItem = null
            },
            onDelete = {
                onDeleteItem?.invoke(item)
                editingItem = null
            }
        )
    }

    if (showLinkDialog) {
        LinkObligationDialog(
            transactionAmount = transaction.amount,
            bills = bills,
            debts = debts,
            currencyFormat = currencyFormat,
            onLinkToBill = { billId, feeAmount ->
                onLinkToBill?.invoke(billId, feeAmount)
                showLinkDialog = false
            },
            onLinkToDebt = { debtId, amount, feeAmount ->
                onLinkToDebt?.invoke(debtId, amount, feeAmount)
                showLinkDialog = false
            },
            onDismiss = { showLinkDialog = false }
        )
    }
}

/**
 * Pop-up dialog letting the user pick an existing Bill or Debt to link to this transaction.
 * Selecting one notifies `TransactionsViewModel` -> `ObligationTransactionSyncHelper` to mark the bill paid
 * or reduce the debt balance automatically (splitting out any optional processing fee).
 */
@Composable
private fun LinkObligationDialog(
    transactionAmount: Double,
    bills: List<Bill>,
    debts: List<Debt>,
    currencyFormat: NumberFormat,
    onLinkToBill: (String, Double) -> Unit,
    onLinkToDebt: (String, Double, Double) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedType by remember { mutableStateOf(ObligationType.BILL) }
    var feeText by remember { mutableStateOf("") }
    val parsedFee = maxOf(0.0, feeText.toDoubleOrNull() ?: 0.0)
    val effectiveFee = if (parsedFee in 0.005..(transactionAmount - 0.01)) parsedFee else 0.0
    val netApplied = (transactionAmount - effectiveFee).coerceAtLeast(0.01)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tag to Bill or Debt", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Link this transaction to an existing Bill or Debt to mark it paid and update balances automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = feeText,
                    onValueChange = { feeText = it },
                    label = { Text("Fee Included $ (Optional)") },
                    placeholder = { Text("e.g. 17.50 (excluded from debt balance)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    supportingText = if (effectiveFee > 0.0) {
                        {
                            Text(
                                "Applies ${currencyFormat.format(netApplied)} to obligation + ${currencyFormat.format(effectiveFee)} fee",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedType == ObligationType.BILL,
                        onClick = { selectedType = ObligationType.BILL },
                        label = { Text("Bill", maxLines = 1, softWrap = false) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedType == ObligationType.DEBT,
                        onClick = { selectedType = ObligationType.DEBT },
                        label = { Text("Debt", maxLines = 1, softWrap = false) },
                        modifier = Modifier.weight(1f)
                    )
                }

                val isBill = selectedType == ObligationType.BILL
                val isEmpty = if (isBill) bills.isEmpty() else debts.isEmpty()
                if (isEmpty) {
                    Text(
                        text = if (isBill) "No bills found." else "No debts found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        if (isBill) {
                            bills.forEach { bill ->
                                ObligationChoiceRow(
                                    name = bill.name,
                                    amountText = currencyFormat.format(bill.amount),
                                    onClick = { onLinkToBill(bill.id, effectiveFee) }
                                )
                            }
                        } else {
                            debts.forEach { debt ->
                                ObligationChoiceRow(
                                    name = debt.name,
                                    amountText = currencyFormat.format(debt.currentBalance),
                                    onClick = { onLinkToDebt(debt.id, transactionAmount, effectiveFee) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/** Single tappable row inside `LinkObligationDialog` showing a bill/debt name on the left and its amount on the right. */
@Composable
private fun ObligationChoiceRow(
    name: String,
    amountText: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = name,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = amountText,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/** Small colored pill showing the total for one receipt item category (e.g. Groceries, Fuel, Household, Tax). */
@Composable
fun CategoryBreakdownChip(
    emoji: String,
    label: String,
    amount: String,
    detail: String? = null,
    color: Color,
    textColor: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color,
        contentColor = textColor
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(emoji, fontSize = 14.sp)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                )
            }
            Text(
                text = amount,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.8f)
                )
            }
        }
    }
}

/** Displays a single itemized line from a scanned receipt (tapping opens `EditReceiptItemDialog`). */
@Composable
fun ReceiptItemRow(
    item: ReceiptItem,
    currencyFormat: NumberFormat,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(text = item.category.emoji, fontSize = 20.sp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = item.category.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        if (item.quantity > 1.0 && item.unitPrice != null) {
                            Text(
                                text = "${item.quantity} @ ${currencyFormat.format(item.unitPrice)}/ea",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = currencyFormat.format(item.price),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End
            )
        }
    }
}

/** Pop-up dialog for manually adding a new itemized line item to an attached receipt. */
@Composable
fun AddReceiptItemDialog(
    transactionId: String,
    onDismiss: () -> Unit,
    onAdd: (ReceiptItem) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    var quantityText by remember { mutableStateOf("1.0") }
    var selectedCategory by remember { mutableStateOf(ReceiptItemCategory.GROCERY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Receipt Item", fontWeight = FontWeight.Bold) },
        text = {
            ReceiptItemFormFields(
                name = name,
                onNameChange = { name = it },
                priceText = priceText,
                onPriceChange = { priceText = it },
                quantityText = quantityText,
                onQuantityChange = { quantityText = it },
                quantityLabel = "Quantity (e.g. 1.0 or gallons)",
                selectedCategory = selectedCategory,
                onCategorySelect = { selectedCategory = it }
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val price = priceText.toDoubleOrNull() ?: 0.0
                    val qty = quantityText.toDoubleOrNull() ?: 1.0
                    val unitPrice = if (qty > 1.0) price / qty else null
                    onAdd(
                        ReceiptItem(
                            id = UUID.randomUUID().toString(),
                            transactionId = transactionId,
                            name = name.trim().ifEmpty { "Item" },
                            price = price,
                            quantity = qty,
                            unitPrice = unitPrice,
                            category = selectedCategory
                        )
                    )
                },
                enabled = name.isNotBlank() && (priceText.toDoubleOrNull() != null)
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Pop-up dialog for editing or deleting an existing itemized line item on a receipt. */
@Composable
fun EditReceiptItemDialog(
    item: ReceiptItem,
    onDismiss: () -> Unit,
    onSave: (ReceiptItem) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(item.name) }
    var priceText by remember { mutableStateOf(item.price.toString()) }
    var quantityText by remember { mutableStateOf(item.quantity.toString()) }
    var selectedCategory by remember { mutableStateOf(item.category) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Receipt Item", fontWeight = FontWeight.Bold) },
        text = {
            ReceiptItemFormFields(
                name = name,
                onNameChange = { name = it },
                priceText = priceText,
                onPriceChange = { priceText = it },
                quantityText = quantityText,
                onQuantityChange = { quantityText = it },
                quantityLabel = "Quantity",
                selectedCategory = selectedCategory,
                onCategorySelect = { selectedCategory = it }
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
                Button(
                    onClick = {
                        val price = priceText.toDoubleOrNull() ?: item.price
                        val qty = quantityText.toDoubleOrNull() ?: item.quantity
                        val unitPrice = if (qty > 1.0) price / qty else null
                        onSave(
                            item.copy(
                                name = name.trim().ifEmpty { item.name },
                                price = price,
                                quantity = qty,
                                unitPrice = unitPrice,
                                category = selectedCategory
                            )
                        )
                    },
                    enabled = name.isNotBlank() && (priceText.toDoubleOrNull() != null)
                ) {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Shared text inputs and category chips reused by both `AddReceiptItemDialog` and `EditReceiptItemDialog`. */
@Composable
private fun ReceiptItemFormFields(
    name: String,
    onNameChange: (String) -> Unit,
    priceText: String,
    onPriceChange: (String) -> Unit,
    quantityText: String,
    onQuantityChange: (String) -> Unit,
    quantityLabel: String,
    selectedCategory: ReceiptItemCategory,
    onCategorySelect: (ReceiptItemCategory) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("Item Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = priceText,
            onValueChange = onPriceChange,
            label = { Text("Total Price ($)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = quantityText,
            onValueChange = onQuantityChange,
            label = { Text(quantityLabel) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Category", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ReceiptItemCategory.values()) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { onCategorySelect(cat) },
                    label = { Text("${cat.emoji} ${cat.displayName}") }
                )
            }
        }
    }
}

/**
 * Shared date picker row with native calendar picker and 1-day step controls for editing receipt dates.
 */
@Composable
fun ReceiptDatePickerRow(
    timestampMillis: Long,
    onTimestampChange: (Long) -> Unit,
    label: String = "Receipt Date"
) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US) }
    val zdt = remember(timestampMillis, zone) {
        Instant.ofEpochMilli(timestampMillis).atZone(zone)
    }
    val currentDate = zdt.toLocalDate()
    val currentTime = zdt.toLocalTime()

    fun updateDate(targetDate: LocalDate) {
        onTimestampChange(targetDate.atTime(currentTime).atZone(zone).toInstant().toEpochMilli())
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { updateDate(currentDate.minusDays(1)) }) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous day")
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        DatePickerDialog(
                            context,
                            { _, year, monthZeroBased, dayOfMonth ->
                                updateDate(LocalDate.of(year, monthZeroBased + 1, dayOfMonth))
                            },
                            currentDate.year,
                            currentDate.monthValue - 1,
                            currentDate.dayOfMonth
                        ).show()
                    }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarToday,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currentDate.format(dateFmt),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
            IconButton(onClick = { updateDate(currentDate.plusDays(1)) }) {
                Icon(Icons.Default.ChevronRight, contentDescription = "Next day")
            }
        }
    }
}
