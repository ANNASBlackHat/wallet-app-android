package com.example.ui.screens

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppCategories
import com.example.data.Expense
import com.example.data.WibTime
import com.example.ui.WalletUiState
import com.example.ui.components.AmountText
import com.example.ui.components.CategoryChipRow
import com.example.ui.components.EmptyState
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SyncBadge
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    state: WalletUiState,
    onConfirmCategory: (Expense, String) -> Unit,
    onSaveEditedAmountAndConfirm: (Expense, Double, String) -> Unit,
    onOpenEdit: (String) -> Unit,
    onMarkNotExpense: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
    modifier: Modifier = Modifier
) {
    var showOtherPicker by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OfflineBanner(visible = state.isOffline)

            val pending = state.pendingReviewItems
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Review queue",
                    style = MaterialTheme.typography.headlineMedium
                )
                if (pending.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "${pending.size} left",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("review_remaining_badge")
                        )
                    }
                }
            }

            if (pending.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.CheckCircleOutline,
                    title = stringResource(R.string.empty_review),
                    subtitle = "New captures that need a quick decision will land here."
                )
            } else {
                val topItem = pending.first()
                val expense = topItem.expense
                var dragOffsetX by remember(expense.id) { mutableFloatStateOf(0f) }
                var manualAmountText by remember(expense.id) { mutableStateOf("") }
                val needsAmountEntry = expense.amount <= 0.0 && expense.name == "Couldn't read this"

                // Top 3 likely categories + Other
                val topSuggestions = remember(expense.id) {
                    val base = mutableListOf<String>()
                    if (expense.category != "Uncategorized") base.add(expense.category)
                    listOf("Groceries", "Dining", "Coffee & Snacks", "Transport", "Shopping").forEach { c ->
                        if (base.size < 3 && c !in base) base.add(c)
                    }
                    base + "Other"
                }

                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
                        .pointerInput(expense.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        dragOffsetX > 160f && !needsAmountEntry -> {
                                            onConfirmCategory(expense, expense.category)
                                        }
                                        dragOffsetX < -160f -> {
                                            onOpenEdit(expense.id)
                                        }
                                    }
                                    dragOffsetX = 0f
                                },
                                onDragCancel = { dragOffsetX = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragOffsetX += dragAmount
                                }
                            )
                        }
                        .testTag("review_top_card")
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = WibTime.formatDateTimeWib(expense.epochMillis),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SyncBadge(hasPendingWrites = topItem.hasPendingWrites)
                        }

                        if (needsAmountEntry) {
                            Text(
                                text = "Couldn't read this",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = expense.description.ifBlank { "No raw text available" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            OutlinedTextField(
                                value = manualAmountText,
                                onValueChange = { manualAmountText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Enter amount (IDR)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("unparsed_amount_input")
                            )
                        } else {
                            AmountText(
                                amount = expense.amount,
                                currencyPrefix = state.currencyPrefix,
                                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = expense.merchant?.takeIf { it.isNotBlank() } ?: expense.name,
                                style = MaterialTheme.typography.headlineSmall
                            )
                        }

                        if (expense.description.isNotBlank() && !needsAmountEntry) {
                            Text(
                                text = expense.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (expense.location != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocationOn,
                                        contentDescription = "Captured location",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    Text(
                                        text = String.format(
                                            java.util.Locale.US,
                                            "Captured near %.4f, %.4f",
                                            expense.location.latitude,
                                            expense.location.longitude
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "One tap to categorize (or swipe right to confirm)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CategoryChipRow(
                                categories = topSuggestions,
                                selectedCategory = expense.category,
                                onSelect = { chosen ->
                                    if (chosen == "Other") {
                                        showOtherPicker = true
                                    } else if (needsAmountEntry) {
                                        val parsedAmt = manualAmountText.toDoubleOrNull() ?: 0.0
                                        if (parsedAmt > 0.0) {
                                            onSaveEditedAmountAndConfirm(expense, parsedAmt, chosen)
                                        }
                                    } else {
                                        onConfirmCategory(expense, chosen)
                                    }
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (needsAmountEntry) {
                                        val parsedAmt = manualAmountText.toDoubleOrNull() ?: 0.0
                                        if (parsedAmt > 0.0) {
                                            onSaveEditedAmountAndConfirm(expense, parsedAmt, expense.category)
                                        }
                                    } else {
                                        onConfirmCategory(expense, expense.category)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("review_confirm_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Confirm ${expense.category}")
                            }

                            FilledTonalButton(
                                onClick = { onOpenEdit(expense.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("review_edit_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(
                                onClick = { onMarkNotExpense(expense) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("review_not_expense_button")
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Not an expense")
                            }
                            TextButton(
                                onClick = { onDelete(expense) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("review_delete_button")
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOtherPicker && state.pendingReviewItems.isNotEmpty()) {
        val current = state.pendingReviewItems.first().expense
        ModalBottomSheet(onDismissRequest = { showOtherPicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Choose category", style = MaterialTheme.typography.titleLarge)
                AppCategories.defaultCategories.forEach { cat ->
                    OutlinedButton(
                        onClick = {
                            showOtherPicker = false
                            onConfirmCategory(current, cat)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                    ) {
                        Text(cat)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
