package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.GeoPoint
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

object AppCategories {
    val defaultCategories = listOf(
        "Groceries",
        "Dining",
        "Coffee & Snacks",
        "Transport",
        "Shopping",
        "Bills & Utilities",
        "Grooming",
        "Health",
        "Entertainment",
        "Education",
        "Gifts & Charity",
        "Other",
        "Uncategorized"
    )
}

enum class ExpenseType(val wireValue: String, val label: String, val countsAsSpending: Boolean) {
    EXPENSE("expense", "Expense", true),
    TRANSFER("transfer", "Transfer", false),
    TOPUP("topup", "Top-up", false),
    INCOME("income", "Income", false),
    CASH_WITHDRAWAL("cash_withdrawal", "Cash Withdrawal", false);

    companion object {
        fun fromWire(raw: String?): ExpenseType =
            entries.firstOrNull { it.wireValue == raw } ?: EXPENSE
    }
}

enum class ExpenseStatus(val wireValue: String) {
    PENDING("pending"),
    CONFIRMED("confirmed");

    companion object {
        fun fromWire(raw: String?): ExpenseStatus =
            entries.firstOrNull { it.wireValue == raw } ?: CONFIRMED
    }
}

enum class ExpenseSource(val wireValue: String) {
    MANUAL("manual"),
    AI("ai"),
    NOTIF("notif");

    companion object {
        fun fromWire(raw: String?): ExpenseSource =
            entries.firstOrNull { it.wireValue == raw } ?: MANUAL
    }
}

@Keep
@IgnoreExtraProperties
data class Expense(
    @DocumentId val id: String = "",
    val category: String = "Uncategorized",
    val name: String = "",
    val quantity: Double = 1.0,
    val unit: String = "pcs",
    val amount: Double = 0.0,
    val description: String = "",
    val date: Timestamp? = null,
    val yearMonth: String = "",
    val day: Long = 1L,
    val type: String? = null,
    val status: String? = null,
    val source: String? = null,
    val merchant: String? = null,
    val paymentApp: String? = null,
    val paymentId: String? = null,
    val captureId: String? = null,
    val location: GeoPoint? = null,
    val receiptUrl: String? = null,
    val ruleId: String? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedType: ExpenseType get() = ExpenseType.fromWire(type)
    val resolvedStatus: ExpenseStatus get() = ExpenseStatus.fromWire(status)
    val resolvedSource: ExpenseSource get() = ExpenseSource.fromWire(source)
    val epochMillis: Long get() = date?.toDate()?.time ?: System.currentTimeMillis()

    fun toWriteMap(includeServerTimestamp: Boolean = true): Map<String, Any> {
        val base = mutableMapOf<String, Any?>(
            "category" to category.take(60),
            "name" to name.ifBlank { "Transaction" }.take(160),
            "quantity" to quantity.coerceAtLeast(0.01),
            "unit" to unit.ifBlank { "pcs" }.take(30),
            "amount" to amount.coerceAtLeast(0.0),
            "description" to description.take(1000),
            "date" to (date ?: Timestamp.now()),
            "yearMonth" to yearMonth,
            "day" to day.coerceIn(1L, 31L),
            "type" to resolvedType.wireValue,
            "status" to resolvedStatus.wireValue,
            "source" to resolvedSource.wireValue,
            "merchant" to merchant?.take(160),
            "paymentApp" to paymentApp?.take(80),
            "paymentId" to paymentId?.takeIf { it.isNotBlank() },
            "captureId" to captureId?.takeIf { it.isNotBlank() },
            "location" to location,
            "receiptUrl" to receiptUrl?.takeIf { it.isNotBlank() }?.take(500),
            "ruleId" to ruleId?.takeIf { it.isNotBlank() }
        )
        if (includeServerTimestamp) {
            base["updatedAt"] = FieldValue.serverTimestamp()
        }
        @Suppress("UNCHECKED_CAST")
        return base.filterValues { it != null } as Map<String, Any>
    }
}

data class ExpenseUiItem(
    val expense: Expense,
    val hasPendingWrites: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class MonthlySummary(
    @DocumentId val id: String = "",
    val totalAmount: Double = 0.0,
    val categoryBreakdown: Map<String, Double> = emptyMap(),
    val expenseCount: Long = 0L,
    val avgPerDay: Double = 0.0,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MerchantMemory(
    @DocumentId val id: String = "",
    val displayName: String = "",
    val category: String = "Uncategorized",
    val count: Long = 1L,
    val lastAmount: Double = 0.0,
    val medianAmount: Double = 0.0,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class RulePlaceCondition(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val radiusM: Double = 100.0
)

data class RuleHoursCondition(
    val from: Int = 0,
    val to: Int = 23
)

data class RuleWhen(
    val merchantContains: String? = null,
    val merchantEquals: String? = null,
    val packageName: String? = null,
    val type: String? = null,
    val amountEquals: Double? = null,
    val amountMin: Double? = null,
    val amountMax: Double? = null,
    val place: RulePlaceCondition? = null,
    val hours: RuleHoursCondition? = null,
    val weekdays: List<Int>? = null
) {
    fun toFirestoreMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any?>(
            "merchantContains" to merchantContains?.takeIf { it.isNotBlank() },
            "merchantEquals" to merchantEquals?.takeIf { it.isNotBlank() },
            "package" to packageName?.takeIf { it.isNotBlank() },
            "type" to type?.takeIf { it.isNotBlank() },
            "amountEquals" to amountEquals,
            "amountMin" to amountMin,
            "amountMax" to amountMax,
            "place" to place?.let { mapOf("lat" to it.lat, "lng" to it.lng, "radiusM" to it.radiusM) },
            "hours" to hours?.let { mapOf("from" to it.from, "to" to it.to) },
            "weekdays" to weekdays?.takeIf { it.isNotEmpty() }
        )
        @Suppress("UNCHECKED_CAST")
        return map.filterValues { it != null } as Map<String, Any>
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(raw: Map<String, Any?>?): RuleWhen {
            if (raw == null) return RuleWhen()
            val placeRaw = raw["place"] as? Map<String, Any?>
            val hoursRaw = raw["hours"] as? Map<String, Any?>
            val weekdaysRaw = raw["weekdays"] as? List<*>
            return RuleWhen(
                merchantContains = raw["merchantContains"] as? String,
                merchantEquals = raw["merchantEquals"] as? String,
                packageName = raw["package"] as? String,
                type = raw["type"] as? String,
                amountEquals = (raw["amountEquals"] as? Number)?.toDouble(),
                amountMin = (raw["amountMin"] as? Number)?.toDouble(),
                amountMax = (raw["amountMax"] as? Number)?.toDouble(),
                place = placeRaw?.let {
                    RulePlaceCondition(
                        lat = (it["lat"] as? Number)?.toDouble() ?: 0.0,
                        lng = (it["lng"] as? Number)?.toDouble() ?: 0.0,
                        radiusM = (it["radiusM"] as? Number)?.toDouble() ?: 100.0
                    )
                },
                hours = hoursRaw?.let {
                    RuleHoursCondition(
                        from = (it["from"] as? Number)?.toInt() ?: 0,
                        to = (it["to"] as? Number)?.toInt() ?: 23
                    )
                },
                weekdays = weekdaysRaw?.mapNotNull { (it as? Number)?.toInt() }
            )
        }
    }
}

data class RuleThen(
    val category: String? = null,
    val name: String? = null,
    val description: String? = null,
    val type: String? = null,
    val confirm: Boolean? = null,
    val ignore: Boolean? = null
) {
    fun toFirestoreMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any?>(
            "category" to category?.takeIf { it.isNotBlank() },
            "name" to name?.takeIf { it.isNotBlank() },
            "description" to description?.takeIf { it.isNotBlank() },
            "type" to type?.takeIf { it.isNotBlank() },
            "confirm" to confirm,
            "ignore" to ignore
        )
        @Suppress("UNCHECKED_CAST")
        return map.filterValues { it != null } as Map<String, Any>
    }

    companion object {
        fun fromMap(raw: Map<String, Any?>?): RuleThen {
            if (raw == null) return RuleThen()
            return RuleThen(
                category = raw["category"] as? String,
                name = raw["name"] as? String,
                description = raw["description"] as? String,
                type = raw["type"] as? String,
                confirm = raw["confirm"] as? Boolean,
                ignore = raw["ignore"] as? Boolean
            )
        }
    }
}

data class CaptureRule(
    val id: String = "",
    val name: String = "",
    val enabled: Boolean = true,
    val priority: Int = 100,
    val stop: Boolean = false,
    val whenConditions: RuleWhen = RuleWhen(),
    val thenActions: RuleThen = RuleThen(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = mapOf(
        "name" to name.ifBlank { "Rule" }.take(120),
        "enabled" to enabled,
        "priority" to priority,
        "stop" to stop,
        "when" to whenConditions.toFirestoreMap(),
        "then" to thenActions.toFirestoreMap(),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun toUpdateMap(): Map<String, Any> = mapOf(
        "name" to name.ifBlank { "Rule" }.take(120),
        "enabled" to enabled,
        "priority" to priority,
        "stop" to stop,
        "when" to whenConditions.toFirestoreMap(),
        "then" to thenActions.toFirestoreMap(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromSnapshot(doc: DocumentSnapshot): CaptureRule {
            val data = doc.data ?: emptyMap()
            return CaptureRule(
                id = doc.id,
                name = data["name"] as? String ?: "",
                enabled = data["enabled"] as? Boolean ?: true,
                priority = (data["priority"] as? Number)?.toInt() ?: 100,
                stop = data["stop"] as? Boolean ?: false,
                whenConditions = RuleWhen.fromMap(data["when"] as? Map<String, Any?>),
                thenActions = RuleThen.fromMap(data["then"] as? Map<String, Any?>),
                createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class SavedPlace(
    @DocumentId val id: String = "",
    val name: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val radiusM: Double = 100.0,
    val defaultCategory: String = "Other",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CaptureDocItem(
    val id: String = "",
    val sourcePackage: String = "",
    val rawTitle: String = "",
    val rawText: String = "",
    val status: String = "",
    val parsedAmount: Double? = null,
    val parsedMerchant: String? = null,
    val parsedType: String? = null,
    val parsedBy: String? = null,
    val postedAtMs: Long = 0L,
    val expenseId: String? = null
)
