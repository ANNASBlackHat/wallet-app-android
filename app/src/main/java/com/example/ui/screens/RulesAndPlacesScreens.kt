package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AppCategories
import com.example.data.CaptureRule
import com.example.data.Expense
import com.example.data.ExpenseType
import com.example.data.RuleHoursCondition
import com.example.data.RulePlaceCondition
import com.example.data.RuleThen
import com.example.data.RuleWhen
import com.example.data.SavedPlace
import com.example.ui.RuleTestMatch
import com.example.ui.WalletUiState
import com.example.ui.components.CategoryChipRow
import com.example.ui.components.EmptyState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesListScreen(
    state: WalletUiState,
    onBack: () -> Unit,
    onCreateRule: () -> Unit,
    onEditRule: (String) -> Unit,
    onToggleRule: (CaptureRule, Boolean) -> Unit,
    onMoveRule: (Int, Int) -> Unit,
    onDeleteRule: (String) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rules") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("rules_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateRule,
                modifier = Modifier.testTag("rules_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create rule")
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (state.rules.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.Rule,
                    title = "No rules yet",
                    subtitle = "Create a rule so recurring merchants or transfers categorize and confirm automatically."
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(state.rules, key = { _, r -> r.id }) { idx, rule ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onEditRule(rule.id) }
                                .testTag("rule_card_${rule.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column {
                                    IconButton(
                                        onClick = { onMoveRule(idx, idx - 1) },
                                        enabled = idx > 0
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { onMoveRule(idx, idx + 1) },
                                        enabled = idx < state.rules.lastIndex
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                                    }
                                }

                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = rule.name.ifBlank { "Untitled rule" },
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    val summary = buildString {
                                        rule.whenConditions.merchantContains?.let { append("Merchant contains \"$it\" ") }
                                        rule.whenConditions.amountEquals?.let { append("Amount = Rp ${it.toLong()} ") }
                                        rule.whenConditions.type?.let { append("Type = $it ") }
                                        append("→ ")
                                        rule.thenActions.category?.let { append(it) }
                                        if (rule.thenActions.confirm == true) append(" · auto-confirm")
                                        if (rule.thenActions.ignore == true) append(" · ignore")
                                    }
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { onToggleRule(rule, it) }
                                )

                                IconButton(onClick = { onDeleteRule(rule.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete rule")
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleEditorScreen(
    existingRule: CaptureRule?,
    prefillExpense: Expense?,
    savedPlaces: List<SavedPlace>,
    nextPriority: Int,
    onBack: () -> Unit,
    onSaveRule: (CaptureRule) -> Unit,
    onTestRule: suspend (CaptureRule) -> List<RuleTestMatch>
) {
    val scope = rememberCoroutineScope()
    var ruleName by remember(existingRule?.id, prefillExpense?.id) {
        mutableStateOf(
            existingRule?.name ?: prefillExpense?.merchant?.let { "Rule for $it" } ?: ""
        )
    }
    var merchantContains by remember(existingRule?.id, prefillExpense?.id) {
        mutableStateOf(
            existingRule?.whenConditions?.merchantContains ?: prefillExpense?.merchant.orEmpty()
        )
    }
    var amountEqualsText by remember(existingRule?.id) {
        mutableStateOf(existingRule?.whenConditions?.amountEquals?.toLong()?.toString().orEmpty())
    }
    var selectedWhenType by remember(existingRule?.id, prefillExpense?.id) {
        mutableStateOf(existingRule?.whenConditions?.type ?: prefillExpense?.type)
    }
    var selectedPlace by remember(existingRule?.id) {
        mutableStateOf<SavedPlace?>(null)
    }
    var placeRadiusM by remember(existingRule?.id) {
        mutableFloatStateOf(existingRule?.whenConditions?.place?.radiusM?.toFloat() ?: 80f)
    }
    var useCurrentPin by remember(existingRule?.id) {
        mutableStateOf(existingRule?.whenConditions?.place != null)
    }
    var hourFrom by remember(existingRule?.id) {
        mutableStateOf(existingRule?.whenConditions?.hours?.from?.toString().orEmpty())
    }
    var hourTo by remember(existingRule?.id) {
        mutableStateOf(existingRule?.whenConditions?.hours?.to?.toString().orEmpty())
    }
    var selectedWeekdays by remember(existingRule?.id) {
        mutableStateOf(existingRule?.whenConditions?.weekdays?.toSet() ?: emptySet())
    }

    var thenCategory by remember(existingRule?.id, prefillExpense?.id) {
        mutableStateOf(existingRule?.thenActions?.category ?: prefillExpense?.category ?: "Groceries")
    }
    var thenName by remember(existingRule?.id) {
        mutableStateOf(existingRule?.thenActions?.name.orEmpty())
    }
    var thenType by remember(existingRule?.id) {
        mutableStateOf(existingRule?.thenActions?.type)
    }
    var thenConfirm by remember(existingRule?.id) {
        mutableStateOf(existingRule?.thenActions?.confirm ?: true)
    }
    var thenIgnore by remember(existingRule?.id) {
        mutableStateOf(existingRule?.thenActions?.ignore ?: false)
    }
    var stopAfterMatch by remember(existingRule?.id) {
        mutableStateOf(existingRule?.stop ?: false)
    }

    var testResults by remember { mutableStateOf<List<RuleTestMatch>?>(null) }

    fun buildRule(): CaptureRule {
        val placeCond = when {
            selectedPlace != null -> RulePlaceCondition(
                selectedPlace!!.lat, selectedPlace!!.lng, placeRadiusM.toDouble()
            )
            useCurrentPin && prefillExpense?.location != null -> RulePlaceCondition(
                prefillExpense.location.latitude,
                prefillExpense.location.longitude,
                placeRadiusM.toDouble()
            )
            existingRule?.whenConditions?.place != null && useCurrentPin ->
                existingRule.whenConditions.place.copy(radiusM = placeRadiusM.toDouble())
            else -> null
        }

        val hFrom = hourFrom.toIntOrNull()
        val hTo = hourTo.toIntOrNull()
        val hoursCond = if (hFrom != null && hTo != null) {
            RuleHoursCondition(hFrom.coerceIn(0, 23), hTo.coerceIn(0, 23))
        } else null

        return CaptureRule(
            id = existingRule?.id.orEmpty(),
            name = ruleName.ifBlank { merchantContains.ifBlank { "Custom rule" } },
            enabled = existingRule?.enabled ?: true,
            priority = existingRule?.priority ?: nextPriority,
            stop = stopAfterMatch,
            whenConditions = RuleWhen(
                merchantContains = merchantContains.takeIf { it.isNotBlank() },
                type = selectedWhenType?.takeIf { it.isNotBlank() },
                amountEquals = amountEqualsText.toDoubleOrNull(),
                place = placeCond,
                hours = hoursCond,
                weekdays = selectedWeekdays.sorted().takeIf { it.isNotEmpty() }
            ),
            thenActions = RuleThen(
                category = thenCategory.takeIf { !thenIgnore },
                name = thenName.takeIf { it.isNotBlank() },
                type = thenType?.takeIf { it.isNotBlank() },
                confirm = thenConfirm,
                ignore = thenIgnore.takeIf { it }
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existingRule == null) "New rule" else "Edit rule") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
                    value = ruleName,
                    onValueChange = { ruleName = it },
                    label = { Text("Rule name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rule_name_input")
                )

                Text("WHEN", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

                OutlinedTextField(
                    value = merchantContains,
                    onValueChange = { merchantContains = it },
                    label = { Text("Merchant contains") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rule_merchant_input")
                )

                OutlinedTextField(
                    value = amountEqualsText,
                    onValueChange = { amountEqualsText = it.filter { c -> c.isDigit() } },
                    label = { Text("Exact amount (optional, IDR)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Transaction type filter (optional)", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedWhenType == null,
                        onClick = { selectedWhenType = null },
                        label = { Text("Any") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                    ExpenseType.entries.forEach { t ->
                        FilterChip(
                            selected = selectedWhenType == t.wireValue,
                            onClick = { selectedWhenType = t.wireValue },
                            label = { Text(t.label) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                if (savedPlaces.isNotEmpty() || prefillExpense?.location != null || existingRule?.whenConditions?.place != null) {
                    Text("At a place", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        savedPlaces.forEach { place ->
                            FilterChip(
                                selected = selectedPlace?.id == place.id,
                                onClick = {
                                    selectedPlace = if (selectedPlace?.id == place.id) null else place
                                    useCurrentPin = false
                                },
                                label = { Text(place.name) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                        if (prefillExpense?.location != null || existingRule?.whenConditions?.place != null) {
                            FilterChip(
                                selected = useCurrentPin,
                                onClick = {
                                    useCurrentPin = !useCurrentPin
                                    if (useCurrentPin) selectedPlace = null
                                },
                                label = { Text("Transaction GPS pin") },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                    if (selectedPlace != null || useCurrentPin) {
                        Text("Radius: ${placeRadiusM.roundToInt()} m", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = placeRadiusM,
                            onValueChange = { placeRadiusM = it },
                            valueRange = 20f..500f
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hourFrom,
                        onValueChange = { hourFrom = it.filter { c -> c.isDigit() } },
                        label = { Text("WIB hour from (0-23)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hourTo,
                        onValueChange = { hourTo = it.filter { c -> c.isDigit() } },
                        label = { Text("WIB hour to (0-23)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun").forEach { (d, label) ->
                        FilterChip(
                            selected = d in selectedWeekdays,
                            onClick = {
                                selectedWeekdays = if (d in selectedWeekdays) selectedWeekdays - d else selectedWeekdays + d
                            },
                            label = { Text(label) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                Text("THEN", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

                CategoryChipRow(
                    categories = AppCategories.defaultCategories,
                    selectedCategory = thenCategory,
                    onSelect = { thenCategory = it }
                )

                OutlinedTextField(
                    value = thenName,
                    onValueChange = { thenName = it },
                    label = { Text("Set display name (optional, e.g. Haircut)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Override type (optional)", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = thenType == null,
                        onClick = { thenType = null },
                        label = { Text("Keep parsed") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                    ExpenseType.entries.forEach { t ->
                        FilterChip(
                            selected = thenType == t.wireValue,
                            onClick = { thenType = t.wireValue },
                            label = { Text(t.label) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = thenConfirm, onCheckedChange = { thenConfirm = it })
                    Text("Confirm automatically (never ask me)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = thenIgnore, onCheckedChange = { thenIgnore = it })
                    Text("Ignore matching capture completely")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = stopAfterMatch, onCheckedChange = { stopAfterMatch = it })
                    Text("Stop evaluating lower-priority rules")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                testResults = onTestRule(buildRule())
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("rule_test_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Test (last 50)")
                    }

                    Button(
                        onClick = { onSaveRule(buildRule()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("rule_save_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null)
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Save rule")
                    }
                }
            }
        }
    }

    if (testResults != null) {
        val matched = testResults!!.filter { it.matched }
        AlertDialog(
            onDismissRequest = { testResults = null },
            title = { Text("Matched ${matched.size} of ${testResults!!.size} recent captures") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (matched.isEmpty()) {
                        Text("No recent captures matched these conditions.")
                    } else {
                        matched.take(20).forEach { m ->
                            Text("• ${m.summaryLine}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { testResults = null }) { Text("Done") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen(
    state: WalletUiState,
    onBack: () -> Unit,
    onSavePlaceFromGps: (String, Double, String) -> Unit,
    onDeletePlace: (String) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Saved places") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("places_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Save current place")
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (state.places.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.LocationOn,
                    title = "No saved places",
                    subtitle = "Save frequent spots like Office Parking or Barbershop to power location rules."
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.places, key = { it.id }) { place ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(place.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "${place.defaultCategory} · ${place.radiusM.roundToInt()} m radius",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeletePlace(place.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete place")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var radius by remember { mutableFloatStateOf(80f) }
        var category by remember { mutableStateOf("Transport") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Save current location") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Place name") },
                        singleLine = true
                    )
                    Text("Radius: ${radius.roundToInt()} m")
                    Slider(value = radius, onValueChange = { radius = it }, valueRange = 25f..300f)
                    CategoryChipRow(
                        categories = AppCategories.defaultCategories,
                        selectedCategory = category,
                        onSelect = { category = it }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank()) {
                            onSavePlaceFromGps(name.trim(), radius.toDouble(), category)
                            showAddDialog = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}
