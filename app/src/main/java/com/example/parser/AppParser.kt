package com.example.parser

import com.example.data.ExpenseType

const val CURRENT_PARSER_VERSION = 1

data class RawCaptureInput(
    val id: String,
    val sourcePackage: String,
    val sbnKey: String,
    val title: String,
    val text: String,
    val postedAt: Long
)

data class ParseResult(
    val amount: Double?,
    val currency: String = "IDR",
    val merchantRaw: String?,
    val type: ExpenseType,
    val direction: String = "outgoing",
    val confidence: Double,
    val parserId: String,
    val ambiguousAmount: Boolean = false
)

interface AppParser {
    val parserId: String
    fun matches(capture: RawCaptureInput): Boolean
    fun parse(capture: RawCaptureInput): ParseResult
}

object TextNormalizer {
    private val multiSpace = Regex("\\s+")

    fun combineAndCollapse(title: String, text: String): String {
        val t = title.trim()
        val b = text.trim()
        val combined = when {
            t.isEmpty() -> b
            b.isEmpty() -> t
            b.startsWith(t, ignoreCase = true) -> b
            else -> "$t — $b"
        }
        return multiSpace.replace(combined, " ").trim()
    }
}

class MyBcaParser : AppParser {
    override val parserId: String = "mybca"

    private val pattern = Regex(
        "(?i)^\\s*(?:mybca\\s*[—\\-:]\\s*)?you spent\\s+(?<cur>idr|rp\\.?)\\s*(?<amt>[\\d.,]+)\\s+at\\s+(?<merchant>.+?)\\s*$"
    )

    override fun matches(capture: RawCaptureInput): Boolean {
        val bodyOnly = capture.text.trim()
        val combined = TextNormalizer.combineAndCollapse(capture.title, capture.text)
        return pattern.containsMatchIn(bodyOnly) || pattern.containsMatchIn(combined)
    }

    override fun parse(capture: RawCaptureInput): ParseResult {
        val bodyOnly = capture.text.trim()
        val combined = TextNormalizer.combineAndCollapse(capture.title, capture.text)
        val match = pattern.find(bodyOnly) ?: pattern.find(combined)
            ?: return ParseResult(
                amount = null,
                merchantRaw = null,
                type = ExpenseType.EXPENSE,
                confidence = 0.0,
                parserId = parserId
            )

        val rawAmt = match.groups["amt"]?.value.orEmpty()
        val merchantRaw = match.groups["merchant"]?.value?.trim()?.takeIf { it.isNotEmpty() }
        val amtResult = AmountParser.parse(rawAmt)
        val classification = TransactionClassifier.classify(merchantRaw, combined)
        val direction = if (classification.type == ExpenseType.INCOME) "incoming" else "outgoing"

        var confidence = 0.0
        if (amtResult.amount != null && !amtResult.ambiguous) confidence += 0.55
        if (!merchantRaw.isNullOrBlank()) confidence += 0.25
        if (classification.clearKeywordMatch || classification.type == ExpenseType.EXPENSE) confidence += 0.10

        return ParseResult(
            amount = amtResult.amount,
            currency = amtResult.currency,
            merchantRaw = merchantRaw,
            type = classification.type,
            direction = direction,
            confidence = confidence.coerceIn(0.0, 1.0),
            parserId = parserId,
            ambiguousAmount = amtResult.ambiguous
        )
    }
}

class GenericIndonesianBankParser : AppParser {
    override val parserId: String = "generic_id"

    private val amountPattern = Regex("(?i)(?:idr|rp\\.?)\\s*([\\d.,]+)")
    private val atMerchantPattern = Regex("(?i)\\b(?:at|di|ke|merchant)\\s+([A-Za-z0-9\\s.&'-]{2,50})")

    override fun matches(capture: RawCaptureInput): Boolean {
        val combined = TextNormalizer.combineAndCollapse(capture.title, capture.text)
        return amountPattern.containsMatchIn(combined)
    }

    override fun parse(capture: RawCaptureInput): ParseResult {
        val combined = TextNormalizer.combineAndCollapse(capture.title, capture.text)
        val amtMatch = amountPattern.find(combined)
        val rawAmt = amtMatch?.groupValues?.getOrNull(1).orEmpty()
        val amtResult = AmountParser.parse(rawAmt)
        val merchantMatch = atMerchantPattern.find(combined)
        val merchantRaw = merchantMatch?.groupValues?.getOrNull(1)?.trim()
        val classification = TransactionClassifier.classify(merchantRaw, combined)
        val direction = if (classification.type == ExpenseType.INCOME) "incoming" else "outgoing"

        var confidence = 0.0
        if (amtResult.amount != null && !amtResult.ambiguous) confidence += 0.45
        if (!merchantRaw.isNullOrBlank()) confidence += 0.20
        if (classification.clearKeywordMatch) confidence += 0.15

        return ParseResult(
            amount = amtResult.amount,
            currency = amtResult.currency,
            merchantRaw = merchantRaw,
            type = classification.type,
            direction = direction,
            confidence = confidence.coerceIn(0.0, 1.0),
            parserId = parserId,
            ambiguousAmount = amtResult.ambiguous
        )
    }
}

class CaptureParserRegistry(
    private val parsers: List<AppParser> = listOf(MyBcaParser(), GenericIndonesianBankParser())
) {
    fun parse(capture: RawCaptureInput): ParseResult {
        for (parser in parsers) {
            if (parser.matches(capture)) {
                val res = parser.parse(capture)
                if (res.amount != null || res.ambiguousAmount) {
                    return res
                }
            }
        }
        val combined = TextNormalizer.combineAndCollapse(capture.title, capture.text)
        val classification = TransactionClassifier.classify(null, combined)
        return ParseResult(
            amount = null,
            merchantRaw = null,
            type = classification.type,
            confidence = 0.0,
            parserId = "none"
        )
    }
}
