package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ExpenseType
import com.example.data.WibTime
import com.example.ui.WalletUiState
import com.example.ui.components.AmountText
import com.example.ui.components.OfflineBanner
import com.example.ui.components.TransactionRow
import com.example.ui.components.categoryColor
import java.util.Locale
import kotlin.math.max

@Composable
fun MonthScreen(
    state: WalletUiState,
    onSelectMonth: (String) -> Unit,
    onRecomputeMonth: (String) -> Unit,
    onOpenTransaction: (String) -> Unit,
    onCountAsExpense: (com.example.data.Expense) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val summary = state.currentSummary
    val prevSummary = state.previousSummary
    val totalAmount = summary?.totalAmount ?: 0.0
    val count = summary?.expenseCount ?: 0L
    val elapsedDays = WibTime.elapsedDaysInMonth(state.selectedMonth)
    val derivedAvgPerDay = totalAmount / elapsedDays.toDouble()

    val prevTotal = prevSummary?.totalAmount ?: 0.0
    val deltaPct = if (prevTotal > 0.0) ((totalAmount - prevTotal) / prevTotal) * 100.0 else null

    val breakdown = remember(summary) {
        (summary?.categoryBreakdown ?: emptyMap())
            .filterValues { it > 0.0 }
            .entries
            .sortedByDescending { it.value }
    }

    val dailyTotals = remember(state.monthExpenses, state.selectedMonth) {
        val daysInMonth = WibTime.daysInMonth(state.selectedMonth)
        val map = DoubleArray(daysInMonth + 1)
        state.monthExpenses.forEach { item ->
            if (item.expense.resolvedType == ExpenseType.EXPENSE) {
                val d = item.expense.day.toInt()
                if (d in 1..daysInMonth) {
                    map[d] += item.expense.amount
                }
            }
        }
        map
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { OfflineBanner(visible = state.isOffline) }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onSelectMonth(WibTime.previousYearMonth(state.selectedMonth)) },
                            modifier = Modifier.testTag("month_prev_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous month")
                        }
                        Text(
                            text = WibTime.formatMonthLabel(state.selectedMonth),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        IconButton(
                            onClick = { onSelectMonth(nextYearMonth(state.selectedMonth)) },
                            modifier = Modifier.testTag("month_next_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.testTag("month_overflow_button")
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Month options")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Recompute month") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onRecomputeMonth(state.selectedMonth)
                                }
                            )
                        }
                    }
                }
            }

            // Monthly Summary Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "TOTAL SPENDING",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AmountText(
                            amount = totalAmount,
                            currencyPrefix = state.currencyPrefix,
                            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$count expenses · avg ${WibTime.formatIdr(derivedAvgPerDay, state.currencyPrefix)}/day",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (deltaPct != null) {
                                val sign = if (deltaPct >= 0) "+" else ""
                                Text(
                                    text = String.format(Locale.US, "%s%.0f%% vs prev", sign, deltaPct),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (deltaPct > 10) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Daily Trend Canvas Chart
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Daily trend (WIB)", style = MaterialTheme.typography.titleMedium)
                        val barColor = MaterialTheme.colorScheme.primary
                        val trackColor = MaterialTheme.colorScheme.surfaceVariant
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                        ) {
                            val maxVal = max(1.0, dailyTotals.maxOrNull() ?: 1.0)
                            val countDays = (dailyTotals.size - 1).coerceAtLeast(1)
                            val slotWidth = size.width / countDays
                            val barWidth = (slotWidth * 0.62f).coerceAtLeast(3f)

                            for (day in 1..countDays) {
                                val x = (day - 1) * slotWidth + (slotWidth - barWidth) / 2f
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = Offset(x, 0f),
                                    size = Size(barWidth, size.height),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                                val ratio = (dailyTotals[day] / maxVal).toFloat().coerceIn(0f, 1f)
                                val h = size.height * ratio
                                if (h > 1f) {
                                    drawRoundRect(
                                        color = barColor,
                                        topLeft = Offset(x, size.height - h),
                                        size = Size(barWidth, h),
                                        cornerRadius = CornerRadius(4f, 4f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Category Breakdown
            if (breakdown.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Categories", style = MaterialTheme.typography.titleMedium)
                            val maxCat = max(1.0, totalAmount)
                            breakdown.forEach { (cat, amt) ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(cat, style = MaterialTheme.typography.bodyLarge)
                                        AmountText(
                                            amount = amt,
                                            currencyPrefix = state.currencyPrefix,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (amt / maxCat).toFloat().coerceIn(0f, 1f) },
                                        color = categoryColor(cat),
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "All transactions (${state.monthExpenses.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(state.monthExpenses, key = { it.expense.id }) { item ->
                TransactionRow(
                    item = item,
                    currencyPrefix = state.currencyPrefix,
                    onClick = { onOpenTransaction(item.expense.id) },
                    onCountAsExpense = { onCountAsExpense(item.expense) }
                )
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

private fun nextYearMonth(yearMonth: String): String {
    val parts = yearMonth.split("-")
    val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
    return if (m >= 12) {
        String.format(Locale.US, "%04d-01", y + 1)
    } else {
        String.format(Locale.US, "%04d-%02d", y, m + 1)
    }
}
