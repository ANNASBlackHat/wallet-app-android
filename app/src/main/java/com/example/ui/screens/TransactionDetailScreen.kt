package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.example.capture.LocationCaptureHelper
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AppCategories
import com.example.data.Expense
import com.example.data.ExpenseSource
import com.example.data.ExpenseStatus
import com.example.data.ExpenseType
import com.example.data.WibTime
import com.example.ui.components.CategoryChipRow
import com.google.firebase.Timestamp
import java.util.Date
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransactionDetailScreen(
    existingExpense: Expense?,
    onBack: () -> Unit,
    onSave: (Expense, Boolean) -> Unit,
    onDelete: (Expense) -> Unit,
    onAlwaysUseCategoryForMerchant: (Expense, String) -> Unit,
    onMakeRuleFromExpense: (Expense) -> Unit,
    onSplitExpense: (Expense, List<Triple<String, Double, String>>) -> Unit
) {
    val isNew = existingExpense == null
    var amountText by remember(existingExpense?.id) {
        mutableStateOf(
            if (existingExpense != null && existingExpense.amount > 0.0) {
                existingExpense.amount.toLong().toString()
            } else ""
        )
    }
    var merchant by remember(existingExpense?.id) {
        mutableStateOf(existingExpense?.merchant.orEmpty())
    }
    var name by remember(existingExpense?.id) {
        mutableStateOf(existingExpense?.name.orEmpty())
    }
    var category by remember(existingExpense?.id) {
        mutableStateOf(existingExpense?.category ?: "Groceries")
    }
    var description by remember(existingExpense?.id) {
        mutableStateOf(existingExpense?.description.orEmpty())
    }
    var type by remember(existingExpense?.id) {
        mutableStateOf(existingExpense?.resolvedType ?: ExpenseType.EXPENSE)
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showSplitDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "New transaction" else "Transaction detail") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!isNew && existingExpense != null) {
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("detail_delete_icon")
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Delete transaction",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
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
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Amount (IDR)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_amount_input")
                )

                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("Merchant") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_merchant_input")
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_name_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Category", style = MaterialTheme.typography.titleSmall)
                    CategoryChipRow(
                        categories = AppCategories.defaultCategories,
                        selectedCategory = category,
                        onSelect = { category = it }
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Type", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ExpenseType.entries.forEach { t ->
                            FilterChip(
                                selected = type == t,
                                onClick = { type = t },
                                label = { Text(t.label) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description / Notes") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_description_input")
                )

                if (existingExpense != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Capture metadata", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = "Time: ${WibTime.formatDateTimeWib(existingExpense.epochMillis)}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "Source: ${existingExpense.resolvedSource.wireValue}" +
                                    (existingExpense.paymentApp?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (existingExpense.captureId != null) {
                                Text(
                                    text = "Capture ID: ${existingExpense.captureId}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (existingExpense.location != null) {
                                val context = LocalContext.current
                                val lat = existingExpense.location.latitude
                                val lng = existingExpense.location.longitude
                                var resolvedAddress by remember(lat, lng) { mutableStateOf<String?>(null) }
                                LaunchedEffect(lat, lng) {
                                    resolvedAddress = LocationCaptureHelper.reverseGeocodeAddress(context, lat, lng)
                                }
                                Text(
                                    text = if (resolvedAddress != null) {
                                        "Location: $resolvedAddress"
                                    } else {
                                        String.format(
                                            java.util.Locale.US,
                                            "Location: %.5f, %.5f",
                                            lat,
                                            lng
                                        )
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (resolvedAddress != null) {
                                    Text(
                                        text = String.format(
                                            java.util.Locale.US,
                                            "Coordinates: %.5f, %.5f",
                                            lat,
                                            lng
                                        ),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val amt = amountText.toDoubleOrNull() ?: 0.0
                        val nowMs = existingExpense?.epochMillis ?: System.currentTimeMillis()
                        val updated = (existingExpense ?: Expense(
                            id = UUID.randomUUID().toString(),
                            date = Timestamp(Date(nowMs)),
                            yearMonth = WibTime.yearMonth(nowMs),
                            day = WibTime.dayOfMonth(nowMs).toLong(),
                            source = ExpenseSource.MANUAL.wireValue
                        )).copy(
                            amount = amt,
                            merchant = merchant.ifBlank { null },
                            name = name.ifBlank { merchant.ifBlank { "Transaction" } },
                            category = category,
                            description = description,
                            type = type.wireValue,
                            status = ExpenseStatus.CONFIRMED.wireValue
                        )
                        onSave(updated, isNew)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("detail_save_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Save changes")
                }

                if (existingExpense != null) {
                    OutlinedButton(
                        onClick = { onAlwaysUseCategoryForMerchant(existingExpense, category) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("always_use_category_button")
                    ) {
                        Text("Always use \"$category\" for this merchant")
                    }

                    OutlinedButton(
                        onClick = { onMakeRuleFromExpense(existingExpense) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("make_rule_from_expense_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Make a rule from this")
                    }

                    if (existingExpense.amount > 0.0) {
                        OutlinedButton(
                            onClick = { showSplitDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("split_items_button")
                        ) {
                            Icon(Icons.Rounded.CallSplit, contentDescription = null)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Split into items")
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && existingExpense != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete transaction?") },
            text = { Text("This removes the entry and updates your monthly summary.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(existingExpense)
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showSplitDialog && existingExpense != null) {
        SplitItemsDialog(
            totalAmount = existingExpense.amount,
            defaultCategory = existingExpense.category,
            onDismiss = { showSplitDialog = false },
            onConfirmSplit = { rows ->
                showSplitDialog = false
                onSplitExpense(existingExpense, rows)
            }
        )
    }
}

@Composable
private fun SplitItemsDialog(
    totalAmount: Double,
    defaultCategory: String,
    onDismiss: () -> Unit,
    onConfirmSplit: (List<Triple<String, Double, String>>) -> Unit
) {
    val rows = remember {
        mutableStateListOf(
            Triple("Item 1", "", defaultCategory),
            Triple("Item 2", "", defaultCategory)
        )
    }
    val enteredTotal = rows.sumOf { it.second.toDoubleOrNull() ?: 0.0 }
    val diff = totalAmount - enteredTotal

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split ${WibTime.formatIdr(totalAmount)}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEachIndexed { idx, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = row.first,
                            onValueChange = { rows[idx] = row.copy(first = it) },
                            label = { Text("Item") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = row.second,
                            onValueChange = { rows[idx] = row.copy(second = it.filter { c -> c.isDigit() }) },
                            label = { Text("Rp") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }
                TextButton(onClick = { rows.add(Triple("Item ${rows.size + 1}", "", defaultCategory)) }) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Text("Add item")
                }
                if (kotlin.math.abs(diff) >= 1.0) {
                    Text(
                        text = "Auto Adjustment row: ${WibTime.formatIdr(diff.coerceAtLeast(0.0))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = rows.mapNotNull { (n, amtStr, cat) ->
                        val amt = amtStr.toDoubleOrNull() ?: return@mapNotNull null
                        if (amt > 0.0) Triple(n, amt, cat) else null
                    }
                    if (parsed.isNotEmpty()) {
                        onConfirmSplit(parsed)
                    }
                }
            ) { Text("Split & Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
