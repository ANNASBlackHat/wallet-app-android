package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.capture.CaptureListenerService
import com.example.capture.LocationCaptureHelper
import com.example.data.AllowlistApp
import com.example.data.CaptureDocItem
import com.example.data.CaptureRule
import com.example.data.Expense
import com.example.data.ExpenseSource
import com.example.data.ExpenseStatus
import com.example.data.ExpenseType
import com.example.data.ExpenseUiItem
import com.example.data.MerchantMemory
import com.example.data.MonthlySummary
import com.example.data.PreferencesStore
import com.example.data.SavedPlace
import com.example.data.WalletRepository
import com.example.data.WibTime
import com.example.data.local.LocalCaptureStatus
import com.example.data.local.RawCaptureDao
import com.example.data.local.RawCaptureEntity
import com.example.data.local.SnifferDao
import com.example.data.local.SnifferEventEntity
import com.example.data.local.WalletLocalDatabase
import com.example.health.HealthChecker
import com.example.health.HealthSnapshot
import com.example.parser.CaptureParserRegistry
import com.example.parser.MerchantNormalizer
import com.example.parser.RawCaptureInput
import com.example.pipeline.CapturePipelineRunner
import com.example.pipeline.RuleEngine
import com.example.pipeline.RuleEvaluationContext
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Date
import java.util.UUID

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Success<T>(val data: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}

data class RuleTestMatch(
    val capture: RawCaptureEntity,
    val matched: Boolean,
    val summaryLine: String
)

data class WalletUiState(
    val selectedMonth: String = WibTime.yearMonth(System.currentTimeMillis()),
    val todayItems: List<ExpenseUiItem> = emptyList(),
    val todayTotalAmount: Double = 0.0,
    val todayCapturedCount: Int = 0,
    val pendingReviewItems: List<ExpenseUiItem> = emptyList(),
    val monthExpenses: List<ExpenseUiItem> = emptyList(),
    val currentSummary: MonthlySummary? = null,
    val previousSummary: MonthlySummary? = null,
    val rules: List<CaptureRule> = emptyList(),
    val places: List<SavedPlace> = emptyList(),
    val merchantMemories: List<MerchantMemory> = emptyList(),
    val failedCaptures: List<CaptureDocItem> = emptyList(),
    val snifferEvents: List<SnifferEventEntity> = emptyList(),
    val localOutboxPendingCount: Int = 0,
    val isOffline: Boolean = false,
    val hasPendingWrites: Boolean = false,
    val hasCachedData: Boolean = true,
    val currencyPrefix: String = "Rp",
    val rawRetentionDays: Int = 30,
    val allowlistApps: List<AllowlistApp> = emptyList(),
    val enabledPackages: Set<String> = emptySet(),
    val health: HealthSnapshot? = null,
    val setupBannerDismissed: Boolean = false,
    val errorMessage: String? = null
)

sealed interface WalletUiEvent {
    data class ShowMessage(val text: String) : WalletUiEvent
    data class ShowUndoDelete(val deletedExpense: Expense) : WalletUiEvent
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WalletViewModel(
    private val appContext: Context,
    private val repository: WalletRepository,
    private val preferencesStore: PreferencesStore,
    private val rawCaptureDao: RawCaptureDao,
    private val snifferDao: SnifferDao,
    private val currentUserId: String
) : ViewModel() {

    private val _selectedMonth = MutableStateFlow(WibTime.yearMonth(System.currentTimeMillis()))
    private val _healthState = MutableStateFlow<HealthSnapshot?>(null)
    private val _events = MutableSharedFlow<WalletUiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private val currentWibMonth = WibTime.yearMonth(System.currentTimeMillis())

    private val todayMonthStream = repository.observeExpensesForMonth(currentUserId, currentWibMonth)
        .map<_, LoadState<com.example.data.MonthExpensesSnapshot>> { LoadState.Success(it) }
        .catch { emit(LoadState.Error(unwrapFirestoreError(it, "today expenses"))) }

    private val selectedMonthStream = _selectedMonth.flatMapLatest { ym ->
        repository.observeExpensesForMonth(currentUserId, ym)
            .map<_, LoadState<com.example.data.MonthExpensesSnapshot>> { LoadState.Success(it) }
            .catch { emit(LoadState.Error(unwrapFirestoreError(it, "month expenses"))) }
    }

    private val selectedSummaryStream = _selectedMonth.flatMapLatest { ym ->
        repository.observeSummary(currentUserId, ym)
            .map<_, LoadState<com.example.data.SummarySnapshot>> { LoadState.Success(it) }
            .catch { emit(LoadState.Error(unwrapFirestoreError(it, "summary"))) }
    }

    private val prevSummaryStream = _selectedMonth.flatMapLatest { ym ->
        val prevYm = WibTime.previousYearMonth(ym)
        repository.observeSummary(currentUserId, prevYm)
            .map<_, LoadState<com.example.data.SummarySnapshot>> { LoadState.Success(it) }
            .catch { emit(LoadState.Error(unwrapFirestoreError(it, "previous summary"))) }
    }

    private val pendingStream = repository.observePendingExpenses(currentUserId)
        .map<_, LoadState<List<ExpenseUiItem>>> { LoadState.Success(it) }
        .catch { emit(LoadState.Error(unwrapFirestoreError(it, "pending review"))) }

    private val rulesStream = repository.observeRules(currentUserId)
        .catch { Log.w(TAG, "Rules stream warning: ${it.message}") }
    private val placesStream = repository.observePlaces(currentUserId)
        .catch { Log.w(TAG, "Places stream warning: ${it.message}") }
    private val memoryStream = repository.observeMerchantMemory(currentUserId)
        .catch { Log.w(TAG, "Memory stream warning: ${it.message}") }
    private val failedCapturesStream = repository.observeFailedCaptures(currentUserId)
        .catch { Log.w(TAG, "Failed captures warning: ${it.message}") }

    private val prefsFlow = combine(
        preferencesStore.allowlistPackagesFlow,
        preferencesStore.rawRetentionDaysFlow,
        preferencesStore.currencyPrefixFlow,
        preferencesStore.setupBannerDismissedFlow,
        _healthState
    ) { allowlist, retention, prefix, bannerDismissed, health ->
        PrefsBundle(allowlist, retention, prefix, bannerDismissed, health)
    }

    private val metaStreamsFlow = combine(
        rulesStream,
        placesStream,
        memoryStream,
        failedCapturesStream,
        snifferDao.observeRecent()
    ) { rules, places, memory, failed, sniffer ->
        MetaBundle(rules, places, memory, failed, sniffer)
    }

    private val dataStreamsFlow = combine(
        _selectedMonth,
        todayMonthStream,
        selectedMonthStream,
        selectedSummaryStream,
        prevSummaryStream
    ) { ym, todaySt, monthSt, sumSt, prevSt ->
        DataBundle(ym, todaySt, monthSt, sumSt, prevSt)
    }

    val uiState: StateFlow<WalletUiState> = combine(
        dataStreamsFlow,
        pendingStream,
        metaStreamsFlow,
        prefsFlow,
        rawCaptureDao.observePendingQueueCount()
    ) { data, pendingSt, meta, prefs, outboxCount ->
        val nowMs = System.currentTimeMillis()
        val todaySnap = (data.todaySt as? LoadState.Success)?.data
        val monthSnap = (data.monthSt as? LoadState.Success)?.data
        val sumSnap = (data.sumSt as? LoadState.Success)?.data
        val prevSumSnap = (data.prevSt as? LoadState.Success)?.data
        val pendingList = (pendingSt as? LoadState.Success)?.data ?: emptyList()

        val todayItems = todaySnap?.items?.filter {
            WibTime.isSameWibDay(it.expense.epochMillis, nowMs)
        } ?: emptyList()

        val todayTotal = todayItems
            .filter { it.expense.resolvedType == ExpenseType.EXPENSE }
            .sumOf { it.expense.amount }

        val firstError = listOfNotNull(
            (data.todaySt as? LoadState.Error)?.message,
            (data.monthSt as? LoadState.Error)?.message,
            (pendingSt as? LoadState.Error)?.message
        ).firstOrNull()

        val offline = todaySnap?.isFromCache == true || monthSnap?.isFromCache == true
        val pendingWrites = (todaySnap?.hasPendingWrites == true) ||
            (monthSnap?.hasPendingWrites == true) ||
            (sumSnap?.hasPendingWrites == true)

        WalletUiState(
            selectedMonth = data.selectedMonth,
            todayItems = todayItems,
            todayTotalAmount = todayTotal,
            todayCapturedCount = todayItems.size,
            pendingReviewItems = pendingList,
            monthExpenses = monthSnap?.items ?: emptyList(),
            currentSummary = sumSnap?.summary,
            previousSummary = prevSumSnap?.summary,
            rules = meta.rules,
            places = meta.places,
            merchantMemories = meta.memories,
            failedCaptures = meta.failed,
            snifferEvents = meta.sniffer,
            localOutboxPendingCount = outboxCount,
            isOffline = offline,
            hasPendingWrites = pendingWrites,
            hasCachedData = !offline || (todaySnap?.items?.isNotEmpty() == true || monthSnap?.items?.isNotEmpty() == true),
            currencyPrefix = prefs.prefix,
            rawRetentionDays = prefs.retentionDays,
            allowlistApps = preferencesStore.bundledApps,
            enabledPackages = prefs.allowlist,
            health = prefs.health,
            setupBannerDismissed = prefs.bannerDismissed,
            errorMessage = firstError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = WalletUiState(allowlistApps = preferencesStore.bundledApps)
    )

    init {
        refreshHealth()
        viewModelScope.launch {
            repository.prefetchRecentMonths(currentUserId)
            reconcileCurrentMonthIfNeeded()
        }
    }

    fun refreshHealth() {
        viewModelScope.launch {
            val hb = preferencesStore.lastHeartbeatMsFlow.first()
            val sync = preferencesStore.lastSyncMsFlow.first()
            _healthState.value = HealthChecker.inspect(appContext, hb, sync)
        }
    }

    fun selectMonth(yearMonth: String) {
        _selectedMonth.value = yearMonth
    }

    fun dismissSetupBanner() {
        viewModelScope.launch { preferencesStore.setSetupBannerDismissed(true) }
    }

    fun confirmExpense(expense: Expense, category: String = expense.category) {
        viewModelScope.launch {
            val res = repository.confirmExpenseCategory(expense, category, learnMerchant = true)
            if (res.isFailure) {
                _events.emit(WalletUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to confirm"))
            } else {
                _events.emit(WalletUiEvent.ShowMessage("Saved as $category"))
            }
        }
    }

    fun deleteExpenseWithUndo(expense: Expense) {
        viewModelScope.launch {
            val res = repository.deleteExpense(expense.id)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowUndoDelete(expense))
            } else {
                _events.emit(WalletUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Delete failed"))
            }
        }
    }

    fun restoreDeletedExpense(expense: Expense) {
        viewModelScope.launch {
            repository.saveManualOrEditedExpense(expense, isNew = true)
        }
    }

    fun countTransferAsExpense(expense: Expense) {
        viewModelScope.launch {
            val res = repository.flipTransferToExpense(expense)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("Counted as expense"))
            }
        }
    }

    fun markNotAnExpense(expense: Expense) {
        viewModelScope.launch {
            val res = repository.markNotAnExpense(expense)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("Marked as transfer (not counted)"))
            }
        }
    }

    fun saveExpense(expense: Expense, isNew: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.saveManualOrEditedExpense(expense, isNew)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("Transaction saved"))
                onDone()
            } else {
                _events.emit(WalletUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Save failed"))
            }
        }
    }

    fun splitExpense(original: Expense, items: List<Triple<String, Double, String>>, onDone: () -> Unit) {
        viewModelScope.launch {
            val res = repository.splitExpenseIntoItems(original, items)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("Split saved"))
                onDone()
            } else {
                _events.emit(WalletUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Split failed"))
            }
        }
    }

    fun recomputeMonth(yearMonth: String) {
        viewModelScope.launch {
            val res = repository.recomputeMonthSummary(yearMonth)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("Summary recomputed for $yearMonth"))
            } else {
                _events.emit(WalletUiEvent.ShowMessage("Recompute failed"))
            }
        }
    }

    fun saveRule(rule: CaptureRule, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.saveRule(rule)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("Rule saved"))
                onDone()
            } else {
                _events.emit(WalletUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Rule save failed"))
            }
        }
    }

    fun toggleRuleEnabled(rule: CaptureRule, enabled: Boolean) {
        viewModelScope.launch {
            repository.saveRule(rule.copy(enabled = enabled))
        }
    }

    fun moveRule(fromIndex: Int, toIndex: Int) {
        val current = uiState.value.rules.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        viewModelScope.launch {
            repository.reorderRules(current)
        }
    }

    fun deleteRule(ruleId: String) {
        viewModelScope.launch {
            repository.deleteRule(ruleId)
        }
    }

    suspend fun testRuleAgainstRecent50(rule: CaptureRule): List<RuleTestMatch> {
        val captures = rawCaptureDao.getLatestFifty()
        val registry = CaptureParserRegistry()
        return captures.map { cap ->
            val parsed = registry.parse(
                RawCaptureInput(cap.id, cap.sourcePackage, cap.sbnKey, cap.title, cap.text, cap.postedAt)
            )
            val norm = MerchantNormalizer.normalize(parsed.merchantRaw ?: cap.parsedMerchant)
            val ctx = RuleEvaluationContext(
                merchantRaw = parsed.merchantRaw ?: cap.parsedMerchant,
                normalizedMerchantKey = norm.key,
                sourcePackage = cap.sourcePackage,
                type = ExpenseType.fromWire(cap.parsedType ?: parsed.type.wireValue),
                amount = cap.parsedAmount ?: parsed.amount,
                lat = cap.locationLat,
                lng = cap.locationLng,
                postedAtMs = cap.postedAt
            )
            val matched = RuleEngine.matches(rule.copy(enabled = true), ctx)
            RuleTestMatch(
                capture = cap,
                matched = matched,
                summaryLine = "${norm.displayName} · ${WibTime.formatIdr(ctx.amount ?: 0.0)}"
            )
        }
    }

    fun savePlaceFromCurrentLocation(name: String, radiusM: Double, category: String) {
        viewModelScope.launch {
            val loc = LocationCaptureHelper.getOneShotLocation(appContext, 6_000L)
            val lat = loc?.lat ?: -6.2088
            val lng = loc?.lng ?: 106.8456
            val res = repository.savePlace(
                SavedPlace(name = name, lat = lat, lng = lng, radiusM = radiusM, defaultCategory = category)
            )
            if (res.isSuccess) {
                val locNote = if (loc != null) "using current GPS" else "default Jakarta pin (GPS unavailable)"
                _events.emit(WalletUiEvent.ShowMessage("Saved place \"$name\" ($locNote)"))
            }
        }
    }

    fun deletePlace(placeId: String) {
        viewModelScope.launch { repository.deletePlace(placeId) }
    }

    fun updateMerchantMemory(key: String, displayName: String, category: String) {
        viewModelScope.launch { repository.updateMerchantMemoryCategory(key, displayName, category) }
    }

    fun deleteMerchantMemory(key: String) {
        viewModelScope.launch { repository.deleteMerchantMemory(key) }
    }

    fun toggleAllowlistPackage(packageName: String, enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setPackageEnabled(packageName, enabled) }
    }

    fun setRawRetentionDays(days: Int) {
        viewModelScope.launch { preferencesStore.setRawRetentionDays(days) }
    }

    fun setCurrencyPrefix(prefix: String) {
        viewModelScope.launch { preferencesStore.setCurrencyPrefix(prefix) }
    }

    fun deleteAllRawCaptures() {
        viewModelScope.launch {
            val res = repository.deleteAllRawCaptures(currentUserId)
            if (res.isSuccess) {
                _events.emit(WalletUiEvent.ShowMessage("All raw captures deleted"))
            }
        }
    }

    fun retryCaptureSync() {
        CaptureListenerService.enqueueProcessing(appContext)
        viewModelScope.launch {
            val runner = CapturePipelineRunner(
                context = appContext,
                rawCaptureDao = rawCaptureDao,
                repository = repository,
                preferencesStore = preferencesStore
            )
            val count = runner.processAllPending()
            _events.emit(WalletUiEvent.ShowMessage("Processed $count queued captures"))
        }
    }

    fun simulateSampleCapture(title: String, text: String, pkg: String = "com.bca.mybca.omni.android") {
        viewModelScope.launch {
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            rawCaptureDao.insertIfAbsent(
                RawCaptureEntity(
                    id = id,
                    sourcePackage = pkg,
                    sbnKey = "0|$pkg|$now|sim|0",
                    title = title,
                    text = text,
                    postedAt = now,
                    status = LocalCaptureStatus.NEW
                )
            )
            val runner = CapturePipelineRunner(
                context = appContext,
                rawCaptureDao = rawCaptureDao,
                repository = repository,
                preferencesStore = preferencesStore
            )
            runner.processAllPending()
            _events.emit(WalletUiEvent.ShowMessage("Captured & processed sample notification"))
        }
    }

    private suspend fun reconcileCurrentMonthIfNeeded() {
        val ym = currentWibMonth
        val snap = uiState.value
        val sumCount = snap.currentSummary?.expenseCount ?: return
        val localCount = snap.monthExpenses.count { it.expense.resolvedType == ExpenseType.EXPENSE }.toLong()
        if (localCount > 0 && sumCount != localCount) {
            repository.recomputeMonthSummary(ym)
        }
    }

    private fun unwrapFirestoreError(error: Throwable, label: String): String {
        val fsError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (fsError == null && error is CancellationException) throw error
        val root = fsError ?: error
        Log.w(TAG, "Error observing $label", root)
        return root.message ?: "Failed to load $label"
    }

    private data class PrefsBundle(
        val allowlist: Set<String>,
        val retentionDays: Int,
        val prefix: String,
        val bannerDismissed: Boolean,
        val health: HealthSnapshot?
    )

    private data class MetaBundle(
        val rules: List<CaptureRule>,
        val places: List<SavedPlace>,
        val memories: List<MerchantMemory>,
        val failed: List<CaptureDocItem>,
        val sniffer: List<SnifferEventEntity>
    )

    private data class DataBundle(
        val selectedMonth: String,
        val todaySt: LoadState<com.example.data.MonthExpensesSnapshot>,
        val monthSt: LoadState<com.example.data.MonthExpensesSnapshot>,
        val sumSt: LoadState<com.example.data.SummarySnapshot>,
        val prevSt: LoadState<com.example.data.SummarySnapshot>
    )

    companion object {
        private const val TAG = "WalletViewModel"

        fun create(context: Context, userId: String): WalletViewModel {
            val appCtx = context.applicationContext
            val localDb = WalletLocalDatabase.getInstance(appCtx)
            val prefs = PreferencesStore(appCtx)
            val repo = WalletRepository(appCtx)
            return WalletViewModel(
                appContext = appCtx,
                repository = repo,
                preferencesStore = prefs,
                rawCaptureDao = localDb.rawCaptureDao(),
                snifferDao = localDb.snifferDao(),
                currentUserId = userId
            )
        }
    }
}
