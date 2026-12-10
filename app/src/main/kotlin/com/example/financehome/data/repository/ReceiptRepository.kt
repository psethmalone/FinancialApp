/**
 * WHAT THIS FILE IS:
 * This is the "Receipt Photo & Line-Item Scanner Manager" (a Repository). It saves receipt
 * photos safely inside the app's private `"receipts"` folder, runs Google ML Kit's on-device
 * text scanner (OCR) to read words off the photo, and saves the individual purchased items
 * (milk, bread, tax, etc.) into the Room database.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Camera and Photo Picker screens call `createReceiptCaptureFile` and
 *   `savePickedImageToInternalStorage` so photos stay accessible forever even after Android
 *   revokes temporary gallery permissions.
 * - Uses Google ML Kit `TextRecognition` + `ReceiptParser` to turn a photo into structured
 *   `ReceiptItem` rows stored via `ReceiptDao` and linked to a `Transaction` via `TransactionDao`.
 * - Travel screens call `rekeyReceiptItems` when a travel expense is later linked to a real
 *   bank transaction so itemized line items move cleanly to the permanent transaction ID.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Nothing user-facing here.
 * - LEAVE ALONE: `FileProvider` authority string (`"${context.packageName}.fileprovider"`),
 *   `receipts` subfolder name (which `DataBackupManager` also backs up), and ML Kit coroutine wrapper.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.financehome.data.local.CategorySpendTotal
import com.example.financehome.data.local.ReceiptDao
import com.example.financehome.data.local.TransactionDao
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.service.ParsedReceipt
import com.example.financehome.service.ReceiptParser
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Singleton Repository that manages receipt image files on disk, on-device OCR text scanning,
 * and itemized `ReceiptItem` rows in Room.
 */
@Singleton
class ReceiptRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val receiptDao: ReceiptDao,
    private val transactionDao: TransactionDao
) {

    // Helper that turns raw OCR text lines from a receipt photo into item names, prices, and categories.
    private val parser = ReceiptParser()

    /**
     * Creates a new temporary file in app internal storage for camera capture
     * and returns a FileProvider content URI that can be passed to Camera TakePicture intent.
     */
    fun createReceiptCaptureFile(): Pair<File, Uri> {
        val dir = File(context.filesDir, "receipts").apply { if (!exists()) mkdirs() }
        val file = File(dir, "receipt_${UUID.randomUUID()}.jpg")
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Pair(file, contentUri)
    }

    /**
     * Copies an external image URI (e.g. from photo picker or gallery) to app internal storage
     * to ensure permanent access without URI permission expiration.
     * Returns the persistent file URI as a string.
     */
    suspend fun savePickedImageToInternalStorage(sourceUri: Uri): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "receipts").apply { if (!exists()) mkdirs() }
        val destFile = File(dir, "receipt_${UUID.randomUUID()}.jpg")
        try {
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: throw IllegalStateException("Unable to open selected image stream")
            input.use { stream ->
                FileOutputStream(destFile).use { output ->
                    stream.copyTo(output)
                }
            }
            if (!destFile.exists() || destFile.length() == 0L) {
                throw IllegalStateException("Selected image file was empty")
            }
            destFile.toURI().toString()
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            throw e
        }
    }

    /**
     * Processes a receipt image using ML Kit on-device Text Recognition,
     * parses the text into itemized line items, and persists them to Room DB.
     * Also updates the parent transaction with receipt metadata.
     */
    suspend fun processAndAttachReceipt(
        imageUriString: String,
        transactionId: String
    ): ParsedReceipt = withContext(Dispatchers.IO) {
        // Step 1: Load the saved photo and run Google ML Kit on-device text recognition.
        val imageUri = Uri.parse(imageUriString)
        val inputImage = InputImage.fromFilePath(context, imageUri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        // `.awaitResult()` pauses this background coroutine until ML Kit finishes reading the photo.
        val visionText = recognizer.process(inputImage).awaitResult()
        // Step 2: Parse the recognized text lines into structured receipt items + totals.
        val parsed = parser.parse(visionText.text)

        // Convert parsed items to database entities
        val entities = parsed.items.map { parsedItem ->
            ReceiptItem(
                id = UUID.randomUUID().toString(),
                transactionId = transactionId,
                name = parsedItem.name,
                price = parsedItem.price,
                quantity = parsedItem.quantity,
                unitPrice = parsedItem.unitPrice,
                category = parsedItem.category,
                notes = parsedItem.rawLine
            )
        }

        // Persist items to Room
        receiptDao.deleteReceiptItemsForTransaction(transactionId)
        if (entities.isNotEmpty()) {
            receiptDao.insertReceiptItems(entities)
        }

        // Update transaction record
        val tx = transactionDao.getTransactionById(transactionId)
        if (tx != null) {
            val updatedTx = tx.copy(
                receiptImageUri = imageUriString,
                hasItemizedReceipt = entities.isNotEmpty()
            )
            transactionDao.updateTransaction(updatedTx)
        }

        parsed
    }

    /** Live stream of itemized receipt lines belonging to [transactionId]. */
    fun getReceiptItems(transactionId: String): Flow<List<ReceiptItem>> {
        return receiptDao.getReceiptItemsForTransaction(transactionId)
    }

    /** One-shot (`suspend`) list of itemized receipt lines for [transactionId]. */
    suspend fun getReceiptItemsSync(transactionId: String): List<ReceiptItem> {
        return receiptDao.getReceiptItemsForTransactionSync(transactionId)
    }

    /** Runs OCR + parsing on [imageUriString] WITHOUT saving anything to the database (used for quick previews). */
    suspend fun parseReceiptFromUri(imageUriString: String): ParsedReceipt = withContext(Dispatchers.IO) {
        val imageUri = Uri.parse(imageUriString)
        val inputImage = InputImage.fromFilePath(context, imageUri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val visionText = recognizer.process(inputImage).awaitResult()
        parser.parse(visionText.text)
    }

    /** Bulk-inserts a list of [ReceiptItem] rows into Room on an IO background thread. */
    suspend fun insertReceiptItems(items: List<ReceiptItem>) = withContext(Dispatchers.IO) {
        if (items.isNotEmpty()) {
            receiptDao.insertReceiptItems(items)
        }
    }

    /** Live stream of total spending grouped by itemized receipt category (e.g. Produce, Dairy). */
    fun getAllCategorySpends(): Flow<List<CategorySpendTotal>> {
        return receiptDao.getAllCategorySpends()
    }

    /** Adds a single manually entered [ReceiptItem] and flags its parent transaction as itemized. */
    suspend fun addReceiptItem(item: ReceiptItem) = withContext(Dispatchers.IO) {
        receiptDao.insertReceiptItem(item)
        val tx = transactionDao.getTransactionById(item.transactionId)
        if (tx != null && !tx.hasItemizedReceipt) {
            transactionDao.updateTransaction(tx.copy(hasItemizedReceipt = true))
        }
    }

    /** Saves edits to a single [ReceiptItem] (name, price, quantity, or category). */
    suspend fun updateReceiptItem(item: ReceiptItem) = withContext(Dispatchers.IO) {
        receiptDao.updateReceiptItem(item)
    }

    /** Deletes [item] and clears `hasItemizedReceipt` on the transaction if no items remain. */
    suspend fun deleteReceiptItem(item: ReceiptItem) = withContext(Dispatchers.IO) {
        receiptDao.deleteReceiptItem(item)
        val remaining = receiptDao.getReceiptItemsForTransactionSync(item.transactionId)
        if (remaining.isEmpty()) {
            val tx = transactionDao.getTransactionById(item.transactionId)
            if (tx != null && tx.hasItemizedReceipt) {
                transactionDao.updateTransaction(tx.copy(hasItemizedReceipt = false))
            }
        }
    }

    /**
     * Completely removes the receipt photo from disk, deletes all itemized lines for
     * [transactionId], and clears receipt fields on the parent transaction.
     */
    suspend fun removeReceipt(transactionId: String) = withContext(Dispatchers.IO) {
        val tx = transactionDao.getTransactionById(transactionId)
        tx?.receiptImageUri?.let { uriStr ->
            try {
                val uri = Uri.parse(uriStr)
                if (uri.scheme == "file") {
                    val file = File(uri.path ?: "")
                    if (file.exists()) file.delete()
                }
            } catch (_: Exception) {}
        }
        receiptDao.deleteReceiptItemsForTransaction(transactionId)
        if (tx != null) {
            transactionDao.updateTransaction(
                tx.copy(
                    receiptImageUri = null,
                    hasItemizedReceipt = false
                )
            )
        }
    }

    /**
     * Moves any stored itemized receipt lines from [fromTransactionKey] (e.g. a temporary travel key)
     * to a permanent bank [toTransactionKey] when linked.
     */
    suspend fun rekeyReceiptItems(fromTransactionKey: String, toTransactionKey: String) = withContext(Dispatchers.IO) {
        if (fromTransactionKey == toTransactionKey) return@withContext
        val existingItems = receiptDao.getReceiptItemsForTransactionSync(fromTransactionKey)
        if (existingItems.isNotEmpty()) {
            val moved = existingItems.map { it.copy(transactionId = toTransactionKey) }
            receiptDao.insertReceiptItems(moved)
            receiptDao.deleteReceiptItemsForTransaction(fromTransactionKey)
            val tx = transactionDao.getTransactionById(toTransactionKey)
            if (tx != null && !tx.hasItemizedReceipt) {
                transactionDao.updateTransaction(tx.copy(hasItemizedReceipt = true))
            }
        }
    }
}

/**
 * Await extension helper for Google Play Tasks using suspendCancellableCoroutine.
 */
private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exception ->
        if (cont.isActive) cont.resumeWithException(exception)
    }
}
