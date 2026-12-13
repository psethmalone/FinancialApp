/**
 * WHAT THIS FILE IS:
 * The "Import Statement CSV" screen where you pick a bank or Cash App CSV file from your phone,
 * preview the newly detected transactions (seeing how many duplicates or blank rows were skipped),
 * and confirm importing them into the app.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Launches the Android system file picker (`ActivityResultContracts.GetContent`) and hands the
 *   selected file URI to `CsvImportViewModel.parseFile(...)`.
 * - Watches `viewModel.state` (`Idle`, `Parsing`, `Preview`, `Importing`, `Success`, `Error`) and
 *   `viewModel.parsedRows` to show the right step on screen.
 * - Tapping "Import All" calls `viewModel.confirmImport()`, saving every previewed row into Room.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: instructional text, button labels, card padding, and colors (`ColorExpense`/`ColorIncome`).
 * - Leave alone: `filePickerLauncher.launch(...)` and the `when (val s = state)` branch structure.
 */
package com.example.financehome.ui.csvimport

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.TransactionType
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat
import java.util.Locale

/**
 * Multi-step CSV import wizard screen driven by `CsvImportViewModel.state`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CsvImportScreen(
    viewModel: CsvImportViewModel,
    onBack: () -> Unit,
    onGoToTransactions: () -> Unit = onBack,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val parsedRows by viewModel.parsedRows.collectAsState()
    val selectedRowIndices by viewModel.selectedRowIndices.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    // System file picker: once the user picks a CSV file, immediately send it to the ViewModel to parse.
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.parseFile(context, uri)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Import Statement CSV", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Render a different UI for each stage of the import workflow.
            when (val s = state) {
                // Step 1: Ask the user to pick a CSV file.
                is CsvImportState.Idle -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.UploadFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "Upload Bank or Cash App Statement",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Supports Cash App CSV exports, Ally Bank statements, and standard checking/credit card CSV formats.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { filePickerLauncher.launch("text/*") },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.FileDownload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Select CSV File")
                            }
                        }
                    }
                }

                // Step 2: Spinner shown while the CSV is read and checked for duplicates in the background.
                is CsvImportState.Parsing -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text("Reading and parsing CSV rows...")
                        }
                    }
                }

                // Step 3: Show how many new rows were found, allow selecting/deselecting rows, and show auto-categorized chips.
                is CsvImportState.Preview -> {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Found ${s.totalRows} new transactions to import",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        if (s.duplicateCount > 0 || s.skippedRowCount > 0) {
                            Text(
                                text = listOfNotNull(
                                    s.duplicateCount.takeIf { it > 0 }?.let { "$it duplicate(s) skipped" },
                                    s.skippedRowCount.takeIf { it > 0 }?.let { "$it invalid/empty row(s) skipped" }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${selectedRowIndices.size} of ${parsedRows.size} selected",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { viewModel.selectAllRows() },
                                enabled = selectedRowIndices.size < parsedRows.size
                            ) {
                                Text("Select All")
                            }
                            TextButton(
                                onClick = { viewModel.deselectAllRows() },
                                enabled = selectedRowIndices.isNotEmpty()
                            ) {
                                Text("Deselect All")
                            }
                        }
                    }

                    // Scrollable preview of all non-duplicate rows ready to import.
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(parsedRows) { index, row ->
                            val isSelected = index in selectedRowIndices
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.toggleRowSelection(index) },
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { viewModel.toggleRowSelection(index) }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = row.merchant,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = row.dateText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = row.category,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = (if (row.type == TransactionType.DEBIT) "-" else "+") + currencyFormat.format(row.amount),
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = if (row.type == TransactionType.DEBIT) ColorExpense else ColorIncome
                                        ),
                                        modifier = Modifier.padding(end = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.reset() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = { viewModel.confirmImport() },
                            enabled = selectedRowIndices.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Import Selected (${selectedRowIndices.size})")
                        }
                    }
                }

                // Step 4: Spinner shown while writing the rows into the Room database.
                is CsvImportState.Importing -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text("Importing transactions into local database...")
                        }
                    }
                }

                // Step 5: Confirmation screen once all transactions are saved.
                is CsvImportState.Success -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = ColorIncome,
                                modifier = Modifier.size(64.dp)
                            )
                            Text(
                                text = "Successfully imported ${s.count} transactions!",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Button(onClick = {
                                viewModel.reset()
                                onGoToTransactions()
                            }) {
                                Text("Go to Transactions")
                            }
                        }
                    }
                }

                // Error fallback if the file was empty, unreadable, or contained only duplicates.
                is CsvImportState.Error -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Import Error", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(s.message, color = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = { viewModel.reset() }) {
                                Text("Try Again")
                            }
                        }
                    }
                }
            }
        }
    }
}
