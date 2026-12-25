package com.example.parser

import java.util.Locale

data class NormalizedMerchant(
    val key: String,
    val displayName: String
)

object MerchantNormalizer {
    private val noiseTokens = setOf("qris", "pt", "cv", "toko", "ud", "tbk")
    private val punctuationRegex = Regex("[^a-z0-9\\s]")
    private val multiSpaceRegex = Regex("\\s+")
    private val longDigitsRegex = Regex("^\\d{3,}$")

    fun normalize(raw: String?): NormalizedMerchant {
        if (raw.isNullOrBlank()) {
            return NormalizedMerchant(key = "unknown", displayName = "Unknown")
        }
        val lowered = raw.lowercase(Locale.ROOT)
        val noPunct = punctuationRegex.replace(lowered, " ")
        val tokens = multiSpaceRegex.split(noPunct.trim())
            .filter { token ->
                token.isNotBlank() &&
                    token !in noiseTokens &&
                    !longDigitsRegex.matches(token)
            }

        if (tokens.isEmpty()) {
            return NormalizedMerchant(key = "unknown", displayName = "Unknown")
        }

        val key = tokens.joinToString("-")
        val display = tokens.joinToString(" ") { token ->
            token.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        }
        return NormalizedMerchant(key = key, displayName = display)
    }
}
