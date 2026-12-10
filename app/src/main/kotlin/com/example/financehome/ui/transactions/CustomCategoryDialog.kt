/**
 * WHAT THIS FILE IS:
 * Reusable pop-up dialog (`AddCustomCategoryDialog`) that lets the user create a brand-new
 * custom spending or income category with a name, an optional emoji icon, and a default
 * "Want (Discretionary)" vs. "Need (Essential)" preference.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Used in `TransactionsScreen`, `AddTransactionScreen`, `TransactionDetailSheet`,
 *   `SwipeCategorizeScreen`, `ManageRulesScreen`, and `DebtsDialogs` whenever the user
 *   taps "+ Custom" / "+ New Category".
 * - Saves directly through `CustomCategoryRepository` (via ViewModels) so newly added categories
 *   appear across every screen and backup immediately.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Button labels, helper hints, and emoji grid layout.
 * - Leave alone: Non-blank validation check and case-insensitive duplicate hint.
 */
package com.example.financehome.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.CategoryCatalog

/**
 * Modal popup dialog for adding a custom category anywhere a category selector appears.
 *
 * @param existingCategoryNames Used to warn if the typed name already exists (case-insensitive).
 * @param showDiscretionarySwitch Show the "Default to Want (Discretionary)" toggle (for transaction/rule screens).
 * @param onDismiss Closes the dialog without saving.
 * @param onConfirm Called with trimmed category `(name, emojiIcon, defaultIsDiscretionary)`.
 */
@Composable
fun AddCustomCategoryDialog(
    existingCategoryNames: List<String> = emptyList(),
    showDiscretionarySwitch: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (name: String, icon: String, defaultIsDiscretionary: Boolean) -> Unit
) {
    var nameText by remember { mutableStateOf("") }
    var selectedIcon by remember { mutableStateOf(CategoryCatalog.CATEGORY_EMOJI_PRESETS.first()) }
    var defaultIsDiscretionary by remember { mutableStateOf(false) }

    val cleanName = nameText.trim()
    val isDuplicate = remember(cleanName, existingCategoryNames) {
        cleanName.isNotEmpty() && existingCategoryNames.any { it.equals(cleanName, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Add Custom Category", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Category Name") },
                    placeholder = { Text("e.g. Pets, Side Hustle, Gifts, Coffee") },
                    singleLine = true,
                    supportingText = if (isDuplicate) {
                        {
                            Text(
                                "This category already exists — saving will select or update it.",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Icon Badge",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(CategoryCatalog.CATEGORY_EMOJI_PRESETS) { emoji ->
                        FilterChip(
                            selected = selectedIcon == emoji,
                            onClick = { selectedIcon = emoji },
                            label = { Text(emoji, fontSize = 16.sp) }
                        )
                    }
                }

                if (showDiscretionarySwitch) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Default to Want (Discretionary)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Applies when quick-sorting with Swipe Categorize",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = defaultIsDiscretionary,
                            onCheckedChange = { defaultIsDiscretionary = it }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (cleanName.isNotEmpty()) {
                        onConfirm(cleanName, selectedIcon, defaultIsDiscretionary)
                    }
                },
                enabled = cleanName.isNotEmpty()
            ) {
                Text("Add Category")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
