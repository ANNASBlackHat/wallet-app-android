package com.example.pipeline

import android.content.Context
import android.util.Log
import com.example.capture.NearbyPlace
import com.example.capture.NearbyPlaceResolver
import com.example.data.AppCategories
import com.example.data.Expense
import com.example.data.ExpenseSource
import com.example.data.ExpenseStatus
import com.example.data.ExpenseType
import com.example.data.PreferencesStore
import com.example.data.WalletRepository
import com.example.data.WibTime
import com.example.data.local.LocalCaptureStatus
import com.example.data.local.RawCaptureDao
import com.example.data.local.RawCaptureEntity
import com.example.notify.WalletNotificationManager
import com.example.parser.AiFallbackParser
import com.example.parser.CURRENT_PARSER_VERSION
import com.example.parser.CaptureParserRegistry
import com.example.parser.MerchantNormalizer
import com.example.parser.RawCaptureInput
import com.example.parser.TextNormalizer
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.GeoPoint
import java.util.Date
import java.util.UUID
import kotlin.math.max

class CapturePipelineRunner(
    private val context: Context,
    private val rawCaptureDao: RawCaptureDao,
    private val repository: WalletRepository,
    private val preferencesStore: PreferencesStore,
    private val parserRegistry: CaptureParserRegistry = CaptureParserRegistry(),
    private val aiFallbackParser: AiFallbackParser = AiFallbackParser(),
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    suspend fun processAllPending(): Int {
        val uid = repository.resolveWalletIdOrNull()
        if (uid == null) {
            val skipped = rawCaptureDao.getPendingNewCaptures().size
            Log.w(TAG, "processAllPending walletId=null skippedPending=$skipped result=no-wallet")
            return 0
        }
        val pendingRows = rawCaptureDao.getPendingNewCaptures()
        if (pendingRows.isEmpty()) {
            Log.d(TAG, "processAllPending walletId=$uid pendingCount=0 result=noop")
            return 0
        }
        Log.d(TAG, "processAllPending walletId=$uid pendingCount=${pendingRows.size}")

        val rules = repository.getCachedRulesOfflineFirst(uid)
        val savedPlaces = repository.getCachedPlaces(uid)
        var processedCount = 0

        for (capture in pendingRows) {
            processSingleCapture(uid, capture, rules, savedPlaces)
            processedCount++
        }

        // Prune local synced captures older than retention window (minimum 7 days per Tech Spec)
        val retentionDays = max(7, 7)
        val cutoff = System.currentTimeMillis() - retentionDays * 86_400_000L
        rawCaptureDao.pruneSyncedOlderThan(cutoff)
        Log.d(TAG, "processAllPending walletId=$uid processedCount=$processedCount result=done")
        return processedCount
    }

    suspend fun processSingleCapture(
        uid: String,
        capture: RawCaptureEntity,
        rules: List<com.example.data.CaptureRule>,
        savedPlaces: List<com.example.data.SavedPlace>
    ) {
        val captureId = capture.id
        Log.d(TAG, "capture start captureId=$captureId sourcePackage=${capture.sourcePackage} postedAt=${capture.postedAt}")
        val combinedText = TextNormalizer.combineAndCollapse(capture.title, capture.text)
        val input = RawCaptureInput(
            id = capture.id,
            sourcePackage = capture.sourcePackage,
            sbnKey = capture.sbnKey,
            title = capture.title,
            text = capture.text,
            postedAt = capture.postedAt
        )

        // Stage 3: Regex parse
        val regexResult = parserRegistry.parse(input)
        Log.d(
            TAG,
            "regex result captureId=$captureId parserId=${regexResult.parserId} amount=${regexResult.amount} " +
                "currency=${regexResult.currency} merchant=${regexResult.merchantRaw} " +
                "confidence=${regexResult.confidence} ambiguous=${regexResult.ambiguousAmount}"
        )
        var finalAmount = regexResult.amount
        var finalMerchantRaw = regexResult.merchantRaw
        var finalType = regexResult.type
        var finalConfidence = regexResult.confidence
        var parsedBy: String? = if (regexResult.parserId != "none") "regex" else null
        var aiCategoryGuess: String? = null

        val norm = MerchantNormalizer.normalize(finalMerchantRaw)
        val memory = repository.getMerchantMemory(uid, norm.key)

        // Resolve nearby POI (Google Places first, OSM Overpass fallback) when location is available
        // and we either lack a merchant name or don't have trusted merchant memory yet.
        val nearbyPlace: NearbyPlace? = if (
            capture.locationLat != null &&
            capture.locationLng != null &&
            (finalMerchantRaw.isNullOrBlank() || memory == null)
        ) {
            NearbyPlaceResolver.resolve(context, capture.locationLat, capture.locationLng)
        } else null
        val nearbyPlaceInfo = nearbyPlace?.let {
            val typeList = it.types.takeIf { t -> t.isNotEmpty() }?.joinToString(", ") ?: "unknown"
            "${it.name} (types: $typeList, source: ${it.source})"
        }
        val nearbyPlaceCategory = NearbyPlaceResolver.inferCategoryFromPlace(nearbyPlace)

        // Check if AI fallback is needed
        val needsAiFallback = regexResult.parserId == "none" ||
            regexResult.ambiguousAmount ||
            finalAmount == null ||
            (finalConfidence < 0.6 && memory == null)

        if (needsAiFallback) {
            val reason = listOf(
                if (regexResult.parserId == "none") "no-parser" else null,
                if (regexResult.ambiguousAmount) "ambiguous-amount" else null,
                if (finalAmount == null) "missing-amount" else null,
                if (finalConfidence < 0.6 && memory == null) "low-confidence" else null
            ).filterNotNull().joinToString("+")
            Log.d(TAG, "ai fallback triggered captureId=$captureId reason=$reason")
            val aiSuggestion = aiFallbackParser.parseNotification(
                notificationText = combinedText,
                postedAtMs = capture.postedAt,
                lat = capture.locationLat,
                lng = capture.locationLng,
                regexParsedAmount = if (!regexResult.ambiguousAmount) regexResult.amount else null,
                nearbyPlaceInfo = nearbyPlaceInfo
            )
            if (aiSuggestion != null) {
                Log.d(
                    TAG,
                    "ai suggestion captureId=$captureId amount=${aiSuggestion.amount} " +
                        "merchant=${aiSuggestion.merchant} type=${aiSuggestion.type} " +
                        "confidence=${aiSuggestion.confidence}"
                )
                if (finalAmount == null && aiSuggestion.amount != null) {
                    finalAmount = aiSuggestion.amount
                }
                if (finalMerchantRaw.isNullOrBlank() && !aiSuggestion.merchant.isNullOrBlank()) {
                    finalMerchantRaw = aiSuggestion.merchant
                }
                if (regexResult.parserId == "none") {
                    finalType = aiSuggestion.type
                }
                aiCategoryGuess = aiSuggestion.category
                finalConfidence = max(finalConfidence, aiSuggestion.confidence)
                parsedBy = "ai"
            } else {
                Log.w(TAG, "ai fallback empty captureId=$captureId")
            }
        }

        if (finalMerchantRaw.isNullOrBlank() && nearbyPlace != null) {
            finalMerchantRaw = nearbyPlace.name
        }

        val finalNorm = MerchantNormalizer.normalize(finalMerchantRaw)

        // If amount still could not be parsed -> failed capture + placeholder pending review item
        if (finalAmount == null) {
            val expenseId = UUID.randomUUID().toString()
            val ym = WibTime.yearMonth(capture.postedAt)
            val day = WibTime.dayOfMonth(capture.postedAt).toLong()
            val placeholderExpense = Expense(
                id = expenseId,
                category = "Uncategorized",
                name = "Couldn't read this",
                quantity = 1.0,
                unit = "pcs",
                amount = 0.0,
                description = combinedText.take(500),
                date = Timestamp(Date(capture.postedAt)),
                yearMonth = ym,
                day = day,
                type = finalType.wireValue,
                status = ExpenseStatus.PENDING.wireValue,
                source = ExpenseSource.NOTIF.wireValue,
                merchant = finalNorm.displayName,
                paymentApp = preferencesStore.appLabelForPackage(capture.sourcePackage),
                paymentId = expenseId,
                captureId = capture.id,
                location = if (capture.locationLat != null && capture.locationLng != null) {
                    GeoPoint(capture.locationLat, capture.locationLng)
                } else null
            )

            repository.commitCapturedBatch(
                capture = capture.copy(parserVersion = CURRENT_PARSER_VERSION),
                captureStatus = "failed",
                parsedBy = parsedBy,
                parsedAmount = null,
                parsedCurrency = regexResult.currency,
                parsedMerchantRaw = finalMerchantRaw,
                parsedType = finalType.wireValue,
                parsedConfidence = finalConfidence,
                expense = placeholderExpense
            )

            Log.w(TAG, "capture result captureId=$captureId status=failed amount=null parsedBy=$parsedBy")

            rawCaptureDao.upsert(
                capture.copy(
                    status = LocalCaptureStatus.FAILED,
                    lastError = "Unparsed amount",
                    parsedAmount = null,
                    parsedMerchant = finalMerchantRaw,
                    parsedType = finalType.wireValue,
                    parsedConfidence = finalConfidence,
                    parserId = regexResult.parserId,
                    parserVersion = CURRENT_PARSER_VERSION,
                    expenseId = expenseId
                )
            )
            return
        }

        // Stage 4: Two-layer deduplication
        val recentWindowStart = capture.postedAt - 120_000L
        val recentProcessed = rawCaptureDao.getRecentProcessedSince(recentWindowStart)
        val dedupe = Deduplicator.evaluate(capture, finalAmount, finalNorm.displayName, recentProcessed)

        if (dedupe is DedupeOutcome.ExactDuplicate) {
            Log.d(
                TAG,
                "capture result captureId=$captureId status=duplicate duplicateOf=${dedupe.keptCaptureId} " +
                    "amount=$finalAmount"
            )
            repository.commitCapturedBatch(
                capture = capture.copy(parserVersion = CURRENT_PARSER_VERSION),
                captureStatus = "duplicate",
                parsedBy = parsedBy,
                parsedAmount = finalAmount,
                parsedCurrency = regexResult.currency,
                parsedMerchantRaw = finalMerchantRaw,
                parsedType = finalType.wireValue,
                parsedConfidence = finalConfidence,
                expense = null,
                duplicateOf = dedupe.keptCaptureId
            )
            rawCaptureDao.upsert(
                capture.copy(
                    status = LocalCaptureStatus.DUPLICATE,
                    parsedAmount = finalAmount,
                    parsedMerchant = finalMerchantRaw,
                    parsedType = finalType.wireValue,
                    parsedConfidence = finalConfidence,
                    parserId = regexResult.parserId,
                    parserVersion = CURRENT_PARSER_VERSION,
                    duplicateOf = dedupe.keptCaptureId
                )
            )
            return
        }

        // Stage 5: Precedence (1. My rules, 2. Merchant memory, 3. AI guess, 4. Location heuristics, 5. Default)
        val ruleCtx = RuleEvaluationContext(
            merchantRaw = finalMerchantRaw,
            normalizedMerchantKey = finalNorm.key,
            sourcePackage = capture.sourcePackage,
            type = finalType,
            amount = finalAmount,
            lat = capture.locationLat,
            lng = capture.locationLng,
            postedAtMs = capture.postedAt
        )
        val ruleResult = RuleEngine.evaluate(rules, ruleCtx)

        if (ruleResult.ignore) {
            Log.d(TAG, "capture result captureId=$captureId status=ignored amount=$finalAmount")
            repository.commitCapturedBatch(
                capture = capture.copy(parserVersion = CURRENT_PARSER_VERSION),
                captureStatus = "ignored",
                parsedBy = parsedBy,
                parsedAmount = finalAmount,
                parsedCurrency = regexResult.currency,
                parsedMerchantRaw = finalMerchantRaw,
                parsedType = finalType.wireValue,
                parsedConfidence = finalConfidence,
                expense = null
            )
            rawCaptureDao.upsert(
                capture.copy(
                    status = LocalCaptureStatus.IGNORED,
                    parsedAmount = finalAmount,
                    parsedMerchant = finalMerchantRaw,
                    parsedType = finalType.wireValue,
                    parsedConfidence = finalConfidence,
                    parserId = regexResult.parserId,
                    parserVersion = CURRENT_PARSER_VERSION
                )
            )
            return
        }

        val resolvedMemory = if (finalNorm.key == norm.key) memory else repository.getMerchantMemory(uid, finalNorm.key)

        val placeMatchCategory = if (capture.locationLat != null && capture.locationLng != null) {
            savedPlaces.firstOrNull { place ->
                RuleEngine.haversineMeters(capture.locationLat, capture.locationLng, place.lat, place.lng) <= place.radiusM
            }?.defaultCategory
        } else null

        val chosenType = ruleResult.type ?: finalType
        val chosenCategory = ruleResult.category
            ?: resolvedMemory?.category
            ?: aiCategoryGuess
            ?: placeMatchCategory
            ?: nearbyPlaceCategory
            ?: "Uncategorized"

        val chosenName = ruleResult.name
            ?: finalNorm.displayName.takeIf { it != "Unknown" }
            ?: nearbyPlace?.name
            ?: "Payment"

        var chosenDescription = ruleResult.description.orEmpty()
        if (dedupe is DedupeOutcome.PossibleCrossAppDuplicate) {
            chosenDescription = if (chosenDescription.isBlank()) {
                "Possible duplicate of capture ${dedupe.candidateCaptureId.take(8)}"
            } else {
                "$chosenDescription · Possible duplicate"
            }
        }

        // Stage 6: Decide whether to auto-confirm or keep pending
        val memoryTrusted = resolvedMemory != null &&
            resolvedMemory.count >= 2L &&
            (resolvedMemory.medianAmount <= 0.0 || finalAmount <= resolvedMemory.medianAmount * 3.0)

        val autoConfirm = (dedupe !is DedupeOutcome.PossibleCrossAppDuplicate) &&
            (chosenType == ExpenseType.EXPENSE || ruleResult.confirm) &&
            (ruleResult.confirm || memoryTrusted)

        val finalStatus = if (autoConfirm) ExpenseStatus.CONFIRMED else ExpenseStatus.PENDING

        val expenseId = UUID.randomUUID().toString()
        val ym = WibTime.yearMonth(capture.postedAt)
        val day = WibTime.dayOfMonth(capture.postedAt).toLong()

        val expense = Expense(
            id = expenseId,
            category = if (chosenCategory in AppCategories.defaultCategories) chosenCategory else chosenCategory,
            name = chosenName,
            quantity = 1.0,
            unit = "pcs",
            amount = finalAmount,
            description = chosenDescription,
            date = Timestamp(Date(capture.postedAt)),
            yearMonth = ym,
            day = day,
            type = chosenType.wireValue,
            status = finalStatus.wireValue,
            source = ExpenseSource.NOTIF.wireValue,
            merchant = finalNorm.displayName,
            paymentApp = preferencesStore.appLabelForPackage(capture.sourcePackage),
            paymentId = expenseId,
            captureId = capture.id,
            location = if (capture.locationLat != null && capture.locationLng != null) {
                GeoPoint(capture.locationLat, capture.locationLng)
            } else null,
            ruleId = ruleResult.matchedRuleIds.firstOrNull()
        )

        // Stage 7: Atomic WriteBatch persist
        Log.d(
            TAG,
            "capture result captureId=$captureId status=linked expenseId=$expenseId " +
                "expenseStatus=${finalStatus.wireValue} amount=$finalAmount merchant=${finalNorm.displayName} " +
                "confidence=$finalConfidence parsedBy=$parsedBy"
        )
        repository.commitCapturedBatch(
            capture = capture.copy(parserVersion = CURRENT_PARSER_VERSION),
            captureStatus = "linked",
            parsedBy = parsedBy,
            parsedAmount = finalAmount,
            parsedCurrency = regexResult.currency,
            parsedMerchantRaw = finalMerchantRaw,
            parsedType = chosenType.wireValue,
            parsedConfidence = finalConfidence,
            expense = expense
        )

        rawCaptureDao.upsert(
            capture.copy(
                status = LocalCaptureStatus.SYNCED,
                parsedAmount = finalAmount,
                parsedMerchant = finalMerchantRaw,
                parsedType = chosenType.wireValue,
                parsedConfidence = finalConfidence,
                parserId = regexResult.parserId,
                parserVersion = CURRENT_PARSER_VERSION,
                expenseId = expenseId
            )
        )

        // Schedule delayed nudge (never at the register: >= 10 minutes after payment)
        if (finalStatus == ExpenseStatus.PENDING) {
            WalletNotificationManager.scheduleDelayedNudge(context, expense)
        }
    }

    companion object {
        private const val TAG = "CapturePipeline"
    }
}
