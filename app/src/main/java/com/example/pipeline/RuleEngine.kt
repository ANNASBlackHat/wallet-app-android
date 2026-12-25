package com.example.pipeline

import com.example.data.CaptureRule
import com.example.data.ExpenseType
import com.example.data.WibTime
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class RuleEvaluationContext(
    val merchantRaw: String?,
    val normalizedMerchantKey: String,
    val sourcePackage: String,
    val type: ExpenseType,
    val amount: Double?,
    val lat: Double?,
    val lng: Double?,
    val postedAtMs: Long
)

data class RuleApplicationResult(
    val category: String? = null,
    val name: String? = null,
    val description: String? = null,
    val type: ExpenseType? = null,
    val confirm: Boolean = false,
    val ignore: Boolean = false,
    val matchedRuleIds: List<String> = emptyList()
)

object RuleEngine {
    fun matches(rule: CaptureRule, ctx: RuleEvaluationContext): Boolean {
        val w = rule.whenConditions
        val merchantText = "${ctx.merchantRaw.orEmpty()} ${ctx.normalizedMerchantKey}".lowercase(Locale.ROOT)

        w.merchantContains?.takeIf { it.isNotBlank() }?.let { needle ->
            if (!merchantText.contains(needle.lowercase(Locale.ROOT))) return false
        }
        w.merchantEquals?.takeIf { it.isNotBlank() }?.let { exact ->
            val target = exact.lowercase(Locale.ROOT)
            if (ctx.merchantRaw?.lowercase(Locale.ROOT) != target &&
                ctx.normalizedMerchantKey != target
            ) return false
        }
        w.packageName?.takeIf { it.isNotBlank() }?.let { pkg ->
            if (ctx.sourcePackage != pkg) return false
        }
        w.type?.takeIf { it.isNotBlank() }?.let { expectedType ->
            if (ctx.type.wireValue != expectedType) return false
        }
        w.amountEquals?.let { expected ->
            val amt = ctx.amount ?: return false
            if (kotlin.math.abs(amt - expected) > 0.5) return false
        }
        w.amountMin?.let { min ->
            val amt = ctx.amount ?: return false
            if (amt < min) return false
        }
        w.amountMax?.let { max ->
            val amt = ctx.amount ?: return false
            if (amt > max) return false
        }
        w.place?.let { place ->
            val lat = ctx.lat ?: return false
            val lng = ctx.lng ?: return false
            if (haversineMeters(lat, lng, place.lat, place.lng) > place.radiusM) return false
        }
        w.hours?.let { hours ->
            val hourWib = WibTime.hourOfDay(ctx.postedAtMs)
            val matchesHour = if (hours.from <= hours.to) {
                hourWib in hours.from..hours.to
            } else {
                hourWib >= hours.from || hourWib <= hours.to
            }
            if (!matchesHour) return false
        }
        w.weekdays?.takeIf { it.isNotEmpty() }?.let { allowedDays ->
            val day = WibTime.weekdayIso(ctx.postedAtMs)
            if (day !in allowedDays) return false
        }
        return true
    }

    fun evaluate(rules: List<CaptureRule>, ctx: RuleEvaluationContext): RuleApplicationResult {
        val sorted = rules.filter { it.enabled }.sortedBy { it.priority }
        var category: String? = null
        var name: String? = null
        var description: String? = null
        var type: ExpenseType? = null
        var confirm = false
        var ignore = false
        val matchedIds = mutableListOf<String>()

        for (rule in sorted) {
            if (!matches(rule, ctx)) continue
            matchedIds.add(rule.id)
            val then = rule.thenActions
            then.category?.takeIf { it.isNotBlank() }?.let { category = it }
            then.name?.takeIf { it.isNotBlank() }?.let { name = it }
            then.description?.takeIf { it.isNotBlank() }?.let { description = it }
            then.type?.takeIf { it.isNotBlank() }?.let { type = ExpenseType.fromWire(it) }
            if (then.confirm == true) confirm = true
            if (then.ignore == true) ignore = true
            if (rule.stop) break
        }

        return RuleApplicationResult(
            category = category,
            name = name,
            description = description,
            type = type,
            confirm = confirm,
            ignore = ignore,
            matchedRuleIds = matchedIds
        )
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusM = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * asin(sqrt(a))
        return earthRadiusM * c
    }
}
