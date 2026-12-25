package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.CachedRuleDao
import com.example.data.local.CachedRuleEntity
import com.example.data.local.RawCaptureDao
import com.example.data.local.RawCaptureEntity
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.GeoPoint
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.max

data class MonthExpensesSnapshot(
    val items: List<ExpenseUiItem> = emptyList(),
    val isFromCache: Boolean = false,
    val hasPendingWrites: Boolean = false
)

data class SummarySnapshot(
    val summary: MonthlySummary? = null,
    val isFromCache: Boolean = false,
    val hasPendingWrites: Boolean = false
)

class WalletRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val rawCaptureDao: RawCaptureDao,
    private val cachedRuleDao: CachedRuleDao,
    private val preferencesStore: PreferencesStore
) {
    constructor(context: Context) : this(
        db = createConfiguredFirestore(context.applicationContext),
        auth = FirebaseAuth.getInstance(),
        rawCaptureDao = com.example.data.local.WalletLocalDatabase.getInstance(context).rawCaptureDao(),
        cachedRuleDao = com.example.data.local.WalletLocalDatabase.getInstance(context).cachedRuleDao(),
        preferencesStore = PreferencesStore(context.applicationContext)
    )

    private val walletIdMutex = Mutex()
    @Volatile
    private var inMemoryWallet: Pair<String, String>? = null

    private fun requireSignedIn() {
        if (auth.currentUser == null) {
            throw IllegalStateException("User must be signed in with Google before accessing Wallet data.")
        }
    }

    suspend fun resolveWalletIdOrNull(): String? {
        val user = auth.currentUser ?: return null
        val email = user.email?.takeIf { it.isNotBlank() } ?: return user.uid
        inMemoryWallet?.let { (cachedEmail, cachedId) ->
            if (cachedEmail == email) return cachedId
        }
        return walletIdMutex.withLock {
            inMemoryWallet?.let { (cachedEmail, cachedId) ->
                if (cachedEmail == email) return@withLock cachedId
            }
            preferencesStore.getCachedWalletId(email)?.let { cachedId ->
                inMemoryWallet = email to cachedId
                return@withLock cachedId
            }
            val snap = db.collection("wallet")
                .whereEqualTo("email", email)
                .get()
                .await()
            val resolvedId = if (!snap.isEmpty) {
                val primary = snap.documents.minByOrNull { doc ->
                    doc.getString("created_at") ?: "\uffff"
                } ?: snap.documents.first()
                primary.id
            } else {
                val newRef = db.collection("wallet").document()
                val isoNow = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(Date())
                newRef.set(
                    mapOf(
                        "email" to email,
                        "created_at" to isoNow
                    )
                ).await()
                newRef.id
            }
            preferencesStore.setCachedWalletId(email, resolvedId)
            inMemoryWallet = email to resolvedId
            resolvedId
        }
    }

    suspend fun resolveWalletId(): String =
        resolveWalletIdOrNull()
            ?: throw IllegalStateException("User must be signed in with Google before accessing Wallet data.")

    private fun walletDoc(walletId: String) = db.collection("wallet").document(walletId)

    fun observeExpensesForMonth(userId: String, yearMonth: String): Flow<MonthExpensesSnapshot> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/expenses"
        emitAll(
            walletDoc(userId).collection("expenses")
                .whereEqualTo("yearMonth", yearMonth)
                .orderBy("date", Query.Direction.DESCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val list = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.let { ExpenseUiItem(it, doc.metadata.hasPendingWrites()) }
                    }
                    if (!snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                        preferencesStore.updateLastSync()
                    }
                    MonthExpensesSnapshot(
                        items = list,
                        isFromCache = snapshot.metadata.isFromCache,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites()
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observePendingExpenses(userId: String): Flow<List<ExpenseUiItem>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/expenses"
        emitAll(
            walletDoc(userId).collection("expenses")
                .whereEqualTo("status", "pending")
                .orderBy("date", Query.Direction.DESCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.let { ExpenseUiItem(it, doc.metadata.hasPendingWrites()) }
                    }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeExpense(userId: String, expenseId: String): Flow<ExpenseUiItem?> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/expenses/$expenseId"
        emitAll(
            walletDoc(userId).collection("expenses").document(expenseId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { doc ->
                    doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.let { ExpenseUiItem(it, doc.metadata.hasPendingWrites()) }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.GET, path)
                    throw error
                }
        )
    }

    fun observeSummary(userId: String, yearMonth: String): Flow<SummarySnapshot> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/summaries/$yearMonth"
        emitAll(
            walletDoc(userId).collection("summaries").document(yearMonth)
                .snapshots(MetadataChanges.INCLUDE)
                .map { doc ->
                    val summary = if (doc.exists()) parseSummaryDoc(doc) else null
                    SummarySnapshot(
                        summary = summary,
                        isFromCache = doc.metadata.isFromCache,
                        hasPendingWrites = doc.metadata.hasPendingWrites()
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.GET, path)
                    throw error
                }
        )
    }

    fun observeRules(userId: String): Flow<List<CaptureRule>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/rules"
        emitAll(
            walletDoc(userId).collection("rules")
                .orderBy("priority", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    val rules = snapshot.documents.map { CaptureRule.fromSnapshot(it) }
                    cacheRulesLocally(rules)
                    rules
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeMerchantMemory(userId: String): Flow<List<MerchantMemory>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/merchantMemory"
        emitAll(
            walletDoc(userId).collection("merchantMemory")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MerchantMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.count }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observePlaces(userId: String): Flow<List<SavedPlace>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/places"
        emitAll(
            walletDoc(userId).collection("places")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(SavedPlace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeFailedCaptures(userId: String): Flow<List<CaptureDocItem>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "wallet/$userId/captures"
        emitAll(
            walletDoc(userId).collection("captures")
                .whereEqualTo("status", "failed")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.map { doc ->
                        @Suppress("UNCHECKED_CAST")
                        val parsed = doc.get("parsed") as? Map<String, Any?>
                        CaptureDocItem(
                            id = doc.id,
                            sourcePackage = doc.getString("sourcePackage").orEmpty(),
                            rawTitle = doc.getString("rawTitle").orEmpty(),
                            rawText = doc.getString("rawText").orEmpty(),
                            status = doc.getString("status").orEmpty(),
                            parsedAmount = (parsed?.get("amount") as? Number)?.toDouble(),
                            parsedMerchant = parsed?.get("merchantRaw") as? String,
                            parsedType = parsed?.get("type") as? String,
                            parsedBy = doc.getString("parsedBy"),
                            postedAtMs = doc.getTimestamp("postedAt")?.toDate()?.time ?: 0L,
                            expenseId = doc.getString("expenseId")
                        )
                    }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(userId, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun getCachedRulesOfflineFirst(userId: String): List<CaptureRule> {
        val local = cachedRuleDao.getEnabledRules()
        if (local.isNotEmpty()) {
            return local.mapNotNull { deserializeRuleFromJson(it.jsonPayload) }
        }
        return try {
            val snap = walletDoc(userId).collection("rules").get(Source.CACHE).await()
            val rules = snap.documents.map { CaptureRule.fromSnapshot(it) }
            cacheRulesLocally(rules)
            rules
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun getMerchantMemory(userId: String, normalizedKey: String): MerchantMemory? {
        if (normalizedKey == "unknown" || normalizedKey.isBlank()) return null
        val ref = walletDoc(userId).collection("merchantMemory").document(normalizedKey)
        return try {
            val cached = try {
                ref.get(Source.CACHE).await()
            } catch (_: Exception) {
                ref.get().await()
            }
            if (cached.exists()) {
                cached.toObject(MerchantMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getCachedPlaces(userId: String): List<SavedPlace> {
        return try {
            val snap = try {
                walletDoc(userId).collection("places").get(Source.CACHE).await()
            } catch (_: Exception) {
                walletDoc(userId).collection("places").get().await()
            }
            snap.toObjects(SavedPlace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Stage 7 of capture pipeline: writes capture, expense, and monthly summary increments in one WriteBatch.
     * Does NOT block on server acknowledgment when offline.
     */
    suspend fun commitCapturedBatch(
        capture: RawCaptureEntity,
        captureStatus: String,
        parsedBy: String?,
        parsedAmount: Double?,
        parsedCurrency: String,
        parsedMerchantRaw: String?,
        parsedType: String?,
        parsedConfidence: Double,
        expense: Expense?,
        duplicateOf: String? = null
    ): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val path = "wallet/$uid/captures/${capture.id}"
        return try {
            val batch = db.batch()
            val capRef = walletDoc(uid).collection("captures").document(capture.id)

            val parsedMap = mutableMapOf<String, Any?>(
                "amount" to parsedAmount,
                "currency" to parsedCurrency,
                "merchantRaw" to parsedMerchantRaw,
                "type" to parsedType,
                "confidence" to parsedConfidence
            ).filterValues { it != null }

            val locationMap = if (capture.locationLat != null && capture.locationLng != null) {
                mapOf(
                    "lat" to capture.locationLat,
                    "lng" to capture.locationLng,
                    "accuracyM" to (capture.locationAccuracyM ?: 0f),
                    "ageMs" to (capture.locationAgeMs ?: 0L)
                )
            } else null

            @Suppress("UNCHECKED_CAST")
            val captureMap = mutableMapOf<String, Any?>(
                "sourcePackage" to capture.sourcePackage.take(200),
                "sbnKey" to capture.sbnKey.take(500),
                "rawTitle" to capture.title.take(500),
                "rawText" to capture.text.take(4000),
                "postedAt" to Timestamp(Date(capture.postedAt)),
                "createdAt" to FieldValue.serverTimestamp(),
                "parserVersion" to capture.parserVersion,
                "parsedBy" to parsedBy,
                "parsed" to parsedMap,
                "location" to locationMap,
                "status" to captureStatus,
                "expenseId" to expense?.id,
                "duplicateOf" to duplicateOf
            ).filterValues { it != null } as Map<String, Any>

            batch.set(capRef, captureMap)

            if (expense != null) {
                val expRef = walletDoc(uid).collection("expenses").document(expense.id)
                batch.set(expRef, expense.toWriteMap(includeServerTimestamp = true))

                if (expense.resolvedType == ExpenseType.EXPENSE && expense.amount > 0.0) {
                    applySummaryDelta(
                        batch = batch,
                        uid = uid,
                        yearMonth = expense.yearMonth,
                        amountDelta = expense.amount,
                        countDelta = 1L,
                        categoryDeltas = mapOf(expense.category to expense.amount)
                    )
                }
            }

            // Fire-and-forget commit queued locally immediately for offline resilience
            withTimeoutOrNull(5000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveManualOrEditedExpense(
        expense: Expense,
        isNew: Boolean
    ): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val expenseId = expense.id.ifBlank { UUID.randomUUID().toString() }
        val expRef = walletDoc(uid).collection("expenses").document(expenseId)
        return try {
            requireSignedIn()
            val oldExpense: Expense? = if (!isNew) {
                getExpenseCacheFirst(expRef)
            } else null

            val epochMs = expense.epochMillis
            val computedYm = WibTime.yearMonth(epochMs)
            val computedDay = WibTime.dayOfMonth(epochMs).toLong()
            val finalExpense = expense.copy(
                id = expenseId,
                yearMonth = computedYm,
                day = computedDay,
                paymentId = expense.paymentId ?: expenseId
            )

            val batch = db.batch()
            batch.set(expRef, finalExpense.toWriteMap(includeServerTimestamp = true))

            val oldCounted = oldExpense != null && oldExpense.resolvedType == ExpenseType.EXPENSE
            val newCounted = finalExpense.resolvedType == ExpenseType.EXPENSE

            if (oldCounted && newCounted && oldExpense!!.yearMonth == finalExpense.yearMonth) {
                val amountDelta = finalExpense.amount - oldExpense.amount
                val catDeltas = mutableMapOf<String, Double>()
                if (oldExpense.category == finalExpense.category) {
                    if (amountDelta != 0.0) catDeltas[finalExpense.category] = amountDelta
                } else {
                    catDeltas[oldExpense.category] = -oldExpense.amount
                    catDeltas[finalExpense.category] = finalExpense.amount
                }
                if (amountDelta != 0.0 || catDeltas.isNotEmpty()) {
                    applySummaryDelta(
                        batch = batch,
                        uid = uid,
                        yearMonth = finalExpense.yearMonth,
                        amountDelta = amountDelta,
                        countDelta = 0L,
                        categoryDeltas = catDeltas
                    )
                }
            } else {
                if (oldCounted && oldExpense != null) {
                    applySummaryDelta(
                        batch = batch,
                        uid = uid,
                        yearMonth = oldExpense.yearMonth,
                        amountDelta = -oldExpense.amount,
                        countDelta = -1L,
                        categoryDeltas = mapOf(oldExpense.category to -oldExpense.amount)
                    )
                }
                if (newCounted) {
                    applySummaryDelta(
                        batch = batch,
                        uid = uid,
                        yearMonth = finalExpense.yearMonth,
                        amountDelta = finalExpense.amount,
                        countDelta = 1L,
                        categoryDeltas = mapOf(finalExpense.category to finalExpense.amount)
                    )
                }
            }

            withTimeoutOrNull(5000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, expRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(expenseId: String): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val expRef = walletDoc(uid).collection("expenses").document(expenseId)
        return try {
            requireSignedIn()
            val oldExpense = getExpenseCacheFirst(expRef)
            val batch = db.batch()
            batch.delete(expRef)
            if (oldExpense != null && oldExpense.resolvedType == ExpenseType.EXPENSE) {
                applySummaryDelta(
                    batch = batch,
                    uid = uid,
                    yearMonth = oldExpense.yearMonth,
                    amountDelta = -oldExpense.amount,
                    countDelta = -1L,
                    categoryDeltas = mapOf(oldExpense.category to -oldExpense.amount)
                )
            }
            withTimeoutOrNull(5000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, expRef.path)
            Result.failure(e)
        }
    }

    suspend fun confirmExpenseCategory(
        expense: Expense,
        newCategory: String,
        learnMerchant: Boolean = true
    ): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val expRef = walletDoc(uid).collection("expenses").document(expense.id)
        return try {
            requireSignedIn()
            val batch = db.batch()
            val oldCategory = expense.category
            batch.update(
                expRef,
                mapOf(
                    "category" to newCategory.take(60),
                    "status" to ExpenseStatus.CONFIRMED.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            if (expense.resolvedType == ExpenseType.EXPENSE && oldCategory != newCategory && expense.amount > 0.0) {
                applySummaryDelta(
                    batch = batch,
                    uid = uid,
                    yearMonth = expense.yearMonth,
                    amountDelta = 0.0,
                    countDelta = 0L,
                    categoryDeltas = mapOf(
                        oldCategory to -expense.amount,
                        newCategory to expense.amount
                    )
                )
            }

            if (learnMerchant) {
                val merchantRaw = expense.merchant ?: expense.name
                val normalized = com.example.parser.MerchantNormalizer.normalize(merchantRaw)
                if (normalized.key != "unknown") {
                    val existingMem = getMerchantMemory(uid, normalized.key)
                    val newCount = (existingMem?.count ?: 0L) + 1L
                    val newMedian = if (existingMem == null) {
                        expense.amount
                    } else {
                        ((existingMem.medianAmount * existingMem.count) + expense.amount) / newCount
                    }
                    val memRef = walletDoc(uid).collection("merchantMemory").document(normalized.key)
                    batch.set(
                        memRef,
                        mapOf(
                            "displayName" to normalized.displayName.take(160),
                            "category" to newCategory.take(60),
                            "count" to newCount,
                            "lastAmount" to expense.amount,
                            "medianAmount" to newMedian,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            withTimeoutOrNull(5000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, expRef.path)
            Result.failure(e)
        }
    }

    suspend fun flipTransferToExpense(expense: Expense): Result<Unit> {
        val updated = expense.copy(
            type = ExpenseType.EXPENSE.wireValue,
            status = ExpenseStatus.CONFIRMED.wireValue
        )
        return saveManualOrEditedExpense(updated, isNew = false)
    }

    suspend fun markNotAnExpense(expense: Expense): Result<Unit> {
        val updated = expense.copy(
            type = ExpenseType.TRANSFER.wireValue,
            status = ExpenseStatus.CONFIRMED.wireValue
        )
        return saveManualOrEditedExpense(updated, isNew = false)
    }

    suspend fun splitExpenseIntoItems(
        original: Expense,
        items: List<Triple<String, Double, String>> // name, amount, category
    ): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        if (items.isEmpty()) return Result.failure(IllegalArgumentException("Provide at least one item"))
        val path = "wallet/$uid/expenses/${original.id}"
        return try {
            requireSignedIn()
            val batch = db.batch()
            val origRef = walletDoc(uid).collection("expenses").document(original.id)
            batch.delete(origRef)

            val paymentId = original.paymentId ?: original.id
            val allRows = items.toMutableList()
            val sumItems = items.sumOf { it.second }
            val diff = original.amount - sumItems
            if (kotlin.math.abs(diff) >= 1.0) {
                allRows.add(Triple("Adjustment", max(0.0, diff), original.category))
            }

            val catDeltas = mutableMapOf<String, Double>()
            if (original.resolvedType == ExpenseType.EXPENSE) {
                catDeltas[original.category] = (catDeltas[original.category] ?: 0.0) - original.amount
            }

            var newTotal = 0.0
            for ((itemName, itemAmt, itemCat) in allRows) {
                val newId = UUID.randomUUID().toString()
                val newRef = walletDoc(uid).collection("expenses").document(newId)
                val row = original.copy(
                    id = newId,
                    name = itemName.ifBlank { "Item" },
                    amount = itemAmt.coerceAtLeast(0.0),
                    category = itemCat,
                    paymentId = paymentId,
                    status = ExpenseStatus.CONFIRMED.wireValue
                )
                batch.set(newRef, row.toWriteMap(includeServerTimestamp = true))
                if (row.resolvedType == ExpenseType.EXPENSE) {
                    newTotal += row.amount
                    catDeltas[row.category] = (catDeltas[row.category] ?: 0.0) + row.amount
                }
            }

            if (original.resolvedType == ExpenseType.EXPENSE) {
                val countDelta = allRows.size.toLong() - 1L
                applySummaryDelta(
                    batch = batch,
                    uid = uid,
                    yearMonth = original.yearMonth,
                    amountDelta = newTotal - original.amount,
                    countDelta = countDelta,
                    categoryDeltas = catDeltas.filterValues { kotlin.math.abs(it) > 0.001 }
                )
            }

            withTimeoutOrNull(5000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun recomputeMonthSummary(yearMonth: String): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val path = "wallet/$uid/summaries/$yearMonth"
        return try {
            requireSignedIn()
            val snap = walletDoc(uid).collection("expenses")
                .whereEqualTo("yearMonth", yearMonth)
                .get()
                .await()

            var totalAmount = 0.0
            var count = 0L
            val breakdown = mutableMapOf<String, Double>()

            for (doc in snap.documents) {
                val exp = doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: continue
                if (exp.resolvedType == ExpenseType.EXPENSE) {
                    totalAmount += exp.amount
                    count += 1L
                    breakdown[exp.category] = (breakdown[exp.category] ?: 0.0) + exp.amount
                }
            }

            val elapsedDays = WibTime.elapsedDaysInMonth(yearMonth)
            val avgPerDay = totalAmount / elapsedDays.toDouble()

            walletDoc(uid).collection("summaries").document(yearMonth)
                .set(
                    mapOf(
                        "totalAmount" to totalAmount,
                        "categoryBreakdown" to breakdown,
                        "expenseCount" to count,
                        "avgPerDay" to avgPerDay,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveRule(rule: CaptureRule): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val isNew = rule.id.isBlank()
        val id = if (isNew) UUID.randomUUID().toString() else rule.id
        val ref = walletDoc(uid).collection("rules").document(id)
        return try {
            requireSignedIn()
            if (isNew) {
                ref.set(rule.copy(id = id).toCreateMap()).await()
            } else {
                ref.update(rule.toUpdateMap()).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun reorderRules(rulesInOrder: List<CaptureRule>): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        return try {
            requireSignedIn()
            val batch = db.batch()
            rulesInOrder.forEachIndexed { index, rule ->
                val ref = walletDoc(uid).collection("rules").document(rule.id)
                batch.update(ref, mapOf("priority" to index, "updatedAt" to FieldValue.serverTimestamp()))
            }
            withTimeoutOrNull(5000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "wallet/$uid/rules")
            Result.failure(e)
        }
    }

    suspend fun deleteRule(ruleId: String): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val ref = walletDoc(uid).collection("rules").document(ruleId)
        return try {
            requireSignedIn()
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun savePlace(place: SavedPlace): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val isNew = place.id.isBlank()
        val id = if (isNew) UUID.randomUUID().toString() else place.id
        val ref = walletDoc(uid).collection("places").document(id)
        return try {
            requireSignedIn()
            if (isNew) {
                ref.set(
                    mapOf(
                        "name" to place.name.take(120),
                        "lat" to place.lat,
                        "lng" to place.lng,
                        "radiusM" to place.radiusM.coerceIn(10.0, 50000.0),
                        "defaultCategory" to place.defaultCategory.take(60),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "name" to place.name.take(120),
                        "lat" to place.lat,
                        "lng" to place.lng,
                        "radiusM" to place.radiusM.coerceIn(10.0, 50000.0),
                        "defaultCategory" to place.defaultCategory.take(60),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun deletePlace(placeId: String): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val ref = walletDoc(uid).collection("places").document(placeId)
        return try {
            requireSignedIn()
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun updateMerchantMemoryCategory(key: String, displayName: String, category: String): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val ref = walletDoc(uid).collection("merchantMemory").document(key)
        return try {
            requireSignedIn()
            ref.update(
                mapOf(
                    "displayName" to displayName.take(160),
                    "category" to category.take(60),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun deleteMerchantMemory(key: String): Result<Unit> {
        val uid = resolveWalletIdOrNull()
            ?: return Result.failure(IllegalStateException("User not signed in"))
        val ref = walletDoc(uid).collection("merchantMemory").document(key)
        return try {
            requireSignedIn()
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun deleteAllRawCaptures(userId: String): Result<Unit> {
        return try {
            requireSignedIn()
            rawCaptureDao.deleteAll()
            val snap = walletDoc(userId).collection("captures").get().await()
            val chunks = snap.documents.chunked(400)
            for (chunk in chunks) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "wallet/$userId/captures")
            Result.failure(e)
        }
    }

    suspend fun prefetchRecentMonths(userId: String) {
        val nowYm = WibTime.yearMonth(System.currentTimeMillis())
        val prevYm = WibTime.previousYearMonth(nowYm)
        for (ym in listOf(nowYm, prevYm)) {
            try {
                walletDoc(userId).collection("expenses").whereEqualTo("yearMonth", ym).get().await()
                walletDoc(userId).collection("summaries").document(ym).get().await()
            } catch (e: Exception) {
                Log.w(TAG, "Prefetch skipped for $ym: ${e.message}")
            }
        }
        try {
            walletDoc(userId).collection("rules").get().await()
            walletDoc(userId).collection("places").get().await()
            walletDoc(userId).collection("merchantMemory").get().await()
            preferencesStore.updateLastSync()
        } catch (e: Exception) {
            Log.w(TAG, "Prefetch metadata skipped: ${e.message}")
        }
    }

    private suspend fun applySummaryDelta(
        batch: com.google.firebase.firestore.WriteBatch,
        uid: String,
        yearMonth: String,
        amountDelta: Double,
        countDelta: Long,
        categoryDeltas: Map<String, Double>
    ) {
        val sumRef = walletDoc(uid).collection("summaries").document(yearMonth)
        val cachedSummary = try {
            val snap = sumRef.get(Source.CACHE).await()
            if (snap.exists()) parseSummaryDoc(snap) else null
        } catch (_: Exception) {
            null
        }

        val currentTotal = cachedSummary?.totalAmount ?: 0.0
        val projectedTotal = max(0.0, currentTotal + amountDelta)
        val elapsedDays = WibTime.elapsedDaysInMonth(yearMonth).toDouble()
        val avgPerDay = projectedTotal / elapsedDays

        val breakdownPatch = mutableMapOf<String, Any>()
        categoryDeltas.forEach { (cat, delta) ->
            if (delta != 0.0) {
                breakdownPatch[cat] = FieldValue.increment(delta)
            }
        }

        val payload = mutableMapOf<String, Any>(
            "totalAmount" to FieldValue.increment(amountDelta),
            "expenseCount" to FieldValue.increment(countDelta),
            "avgPerDay" to avgPerDay,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (breakdownPatch.isNotEmpty()) {
            payload["categoryBreakdown"] = breakdownPatch
        } else if (cachedSummary == null) {
            payload["categoryBreakdown"] = emptyMap<String, Double>()
        }

        batch.set(sumRef, payload, SetOptions.merge())
    }

    private suspend fun getExpenseCacheFirst(ref: com.google.firebase.firestore.DocumentReference): Expense? {
        return try {
            val cached = ref.get(Source.CACHE).await()
            if (cached.exists()) {
                cached.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
        } catch (_: Exception) {
            try {
                val remote = ref.get().await()
                if (remote.exists()) {
                    remote.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun parseSummaryDoc(doc: DocumentSnapshot): MonthlySummary {
        @Suppress("UNCHECKED_CAST")
        val rawMap = doc.get("categoryBreakdown") as? Map<String, Any?> ?: emptyMap()
        val breakdown = rawMap.mapValues { (_, v) -> (v as? Number)?.toDouble() ?: 0.0 }
        return MonthlySummary(
            id = doc.id,
            totalAmount = (doc.get("totalAmount") as? Number)?.toDouble() ?: 0.0,
            categoryBreakdown = breakdown,
            expenseCount = (doc.get("expenseCount") as? Number)?.toLong() ?: 0L,
            avgPerDay = (doc.get("avgPerDay") as? Number)?.toDouble() ?: 0.0,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private suspend fun cacheRulesLocally(rules: List<CaptureRule>) {
        val entities = rules.map { rule ->
            CachedRuleEntity(
                id = rule.id,
                jsonPayload = serializeRuleToJson(rule),
                priority = rule.priority,
                enabled = rule.enabled
            )
        }
        cachedRuleDao.clearAll()
        cachedRuleDao.upsertAll(entities)
    }

    private fun serializeRuleToJson(rule: CaptureRule): String {
        val root = JSONObject()
        root.put("id", rule.id)
        root.put("name", rule.name)
        root.put("enabled", rule.enabled)
        root.put("priority", rule.priority)
        root.put("stop", rule.stop)
        val w = JSONObject()
        rule.whenConditions.merchantContains?.let { w.put("merchantContains", it) }
        rule.whenConditions.merchantEquals?.let { w.put("merchantEquals", it) }
        rule.whenConditions.packageName?.let { w.put("package", it) }
        rule.whenConditions.type?.let { w.put("type", it) }
        rule.whenConditions.amountEquals?.let { w.put("amountEquals", it) }
        rule.whenConditions.amountMin?.let { w.put("amountMin", it) }
        rule.whenConditions.amountMax?.let { w.put("amountMax", it) }
        rule.whenConditions.place?.let { p ->
            w.put("place", JSONObject().apply {
                put("lat", p.lat); put("lng", p.lng); put("radiusM", p.radiusM)
            })
        }
        rule.whenConditions.hours?.let { h ->
            w.put("hours", JSONObject().apply {
                put("from", h.from); put("to", h.to)
            })
        }
        rule.whenConditions.weekdays?.let { days ->
            w.put("weekdays", JSONArray(days))
        }
        root.put("when", w)

        val t = JSONObject()
        rule.thenActions.category?.let { t.put("category", it) }
        rule.thenActions.name?.let { t.put("name", it) }
        rule.thenActions.description?.let { t.put("description", it) }
        rule.thenActions.type?.let { t.put("type", it) }
        rule.thenActions.confirm?.let { t.put("confirm", it) }
        rule.thenActions.ignore?.let { t.put("ignore", it) }
        root.put("then", t)
        return root.toString()
    }

    private fun deserializeRuleFromJson(jsonStr: String): CaptureRule? {
        return try {
            val root = JSONObject(jsonStr)
            val w = root.optJSONObject("when")
            val t = root.optJSONObject("then")
            val placeObj = w?.optJSONObject("place")
            val hoursObj = w?.optJSONObject("hours")
            val daysArr = w?.optJSONArray("weekdays")
            val days = if (daysArr != null) {
                (0 until daysArr.length()).map { daysArr.getInt(it) }
            } else null

            CaptureRule(
                id = root.getString("id"),
                name = root.getString("name"),
                enabled = root.optBoolean("enabled", true),
                priority = root.optInt("priority", 100),
                stop = root.optBoolean("stop", false),
                whenConditions = RuleWhen(
                    merchantContains = w?.optString("merchantContains")?.takeIf { it.isNotEmpty() },
                    merchantEquals = w?.optString("merchantEquals")?.takeIf { it.isNotEmpty() },
                    packageName = w?.optString("package")?.takeIf { it.isNotEmpty() },
                    type = w?.optString("type")?.takeIf { it.isNotEmpty() },
                    amountEquals = if (w != null && w.has("amountEquals")) w.getDouble("amountEquals") else null,
                    amountMin = if (w != null && w.has("amountMin")) w.getDouble("amountMin") else null,
                    amountMax = if (w != null && w.has("amountMax")) w.getDouble("amountMax") else null,
                    place = placeObj?.let {
                        RulePlaceCondition(it.getDouble("lat"), it.getDouble("lng"), it.getDouble("radiusM"))
                    },
                    hours = hoursObj?.let {
                        RuleHoursCondition(it.getInt("from"), it.getInt("to"))
                    },
                    weekdays = days
                ),
                thenActions = RuleThen(
                    category = t?.optString("category")?.takeIf { it.isNotEmpty() },
                    name = t?.optString("name")?.takeIf { it.isNotEmpty() },
                    description = t?.optString("description")?.takeIf { it.isNotEmpty() },
                    type = t?.optString("type")?.takeIf { it.isNotEmpty() },
                    confirm = if (t != null && t.has("confirm")) t.getBoolean("confirm") else null,
                    ignore = if (t != null && t.has("ignore")) t.getBoolean("ignore") else null
                )
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun logStreamErrorIfAuthenticated(
        userId: String,
        error: Throwable,
        op: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val toLog = firestoreError ?: (error as? Exception)
        if (toLog != null && auth.currentUser != null) {
            handleFirestoreError(toLog, op, path)
        }
    }

    companion object {
        private const val TAG = "WalletRepository"

        fun createConfiguredFirestore(context: Context): FirebaseFirestore {
            val dbId = context.applicationContext.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            try {
                val settings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(
                        PersistentCacheSettings.newBuilder()
                            .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                            .build()
                    )
                    .build()
                firestore.firestoreSettings = settings
            } catch (_: IllegalStateException) {
                // Settings already configured on first access
            }
            return firestore
        }
    }
}
