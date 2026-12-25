package com.example.parser

import android.util.Log
import com.example.data.AppCategories
import com.example.data.ExpenseType
import com.example.data.WibTime
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class AiParseSuggestion(
    val amount: Double?,
    val merchant: String?,
    val type: ExpenseType,
    val category: String,
    val confidence: Double
)

class AiFallbackParser {
    private val responseSchema = Schema.obj(
        properties = mapOf(
            "amount" to Schema.double(description = "Numeric IDR transaction amount, or null if absent", nullable = true),
            "merchant" to Schema.string(description = "Cleaned merchant or recipient name", nullable = true),
            "type" to Schema.enumeration(
                values = listOf("expense", "transfer", "topup", "income", "cash_withdrawal"),
                description = "Transaction type"
            ),
            "category" to Schema.enumeration(
                values = AppCategories.defaultCategories,
                description = "Best matching spending category"
            ),
            "confidence" to Schema.double(description = "Confidence score between 0.0 and 1.0")
        ),
        optionalProperties = listOf("amount", "merchant")
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = this@AiFallbackParser.responseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    suspend fun parseNotification(
        notificationText: String,
        postedAtMs: Long,
        lat: Double?,
        lng: Double?,
        regexParsedAmount: Double?,
        nearbyPlaceInfo: String? = null
    ): AiParseSuggestion? {
        val coordText = if (lat != null && lng != null) "$lat, $lng" else "unavailable"
        val placeLine = nearbyPlaceInfo?.let { "\n            - Nearby place (GPS): $it" }.orEmpty()
        val prompt = """
            Extract structured transaction fields from this Indonesian bank/e-wallet notification.
            Rules:
            - Never invent an amount if none is present.
            - Transfers, top-ups, and ATM cash withdrawals are not expenses even if wording says "spent".
            - Notification text: $notificationText
            - Time (WIB): ${WibTime.formatDateTimeWib(postedAtMs)}
            - Coordinates: $coordText$placeLine
        """.trimIndent()

        return try {
            val rawJson = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (rawJson.isBlank()) return null
            val json = JSONObject(rawJson)
            val aiAmount = if (json.isNull("amount")) null else json.optDouble("amount").takeIf { !it.isNaN() && it >= 0.0 }
            // Never accept an AI amount that differs from a clean regex-parsed amount
            val finalAmount = when {
                regexParsedAmount != null -> regexParsedAmount
                else -> aiAmount
            }
            val merchant = if (json.isNull("merchant")) null else json.optString("merchant").trim().takeIf { it.isNotEmpty() }
            val type = ExpenseType.fromWire(json.optString("type", "expense"))
            val rawCategory = json.optString("category", "Uncategorized")
            val category = AppCategories.defaultCategories.firstOrNull { it == rawCategory } ?: "Uncategorized"
            val confidence = json.optDouble("confidence", 0.5).coerceIn(0.0, 1.0)

            AiParseSuggestion(
                amount = finalAmount,
                merchant = merchant,
                type = type,
                category = category,
                confidence = confidence
            )
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "AI fallback timed out; continuing offline-safe", e)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI fallback failed; continuing without blocking save", e)
            null
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary AI model transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private companion object {
        const val TAG = "AiFallbackParser"
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 35_000L
        val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }
}
