package com.example.parser

data class AmountParseResult(
    val amount: Double?,
    val currency: String = "IDR",
    val ambiguous: Boolean = false
)

object AmountParser {
    private val currencyPrefixRegex = Regex("(?i)^\\s*(?:idr|rp\\.?)\\s*")
    private val validCharsRegex = Regex("^[0-9.,]+$")

    /**
     * Parses Indonesian and English currency strings per Parser Spec §2:
     * - Strips IDR / Rp / Rp. / RP
     * - If both '.' and ',', the last separator is the decimal separator
     * - If only one separator kind and exactly 3 digits follow the last one, treat as thousands
     *   (unless there's only 1-2 digits after a single '.', which is ambiguous e.g. "Rp 12.5")
     * - Drops .00 / ,00 decimals cleanly.
     */
    fun parse(rawAmountText: String): AmountParseResult {
        val trimmed = rawAmountText.trim()
        val hasIdr = trimmed.startsWith("idr", ignoreCase = true)
        val currency = if (hasIdr) "IDR" else "IDR"
        val cleaned = currencyPrefixRegex.replace(trimmed, "").trim()
        if (cleaned.isEmpty() || !validCharsRegex.matches(cleaned)) {
            return AmountParseResult(amount = null, currency = currency, ambiguous = false)
        }

        val hasDot = cleaned.contains('.')
        val hasComma = cleaned.contains(',')

        return when {
            !hasDot && !hasComma -> {
                AmountParseResult(cleaned.toDoubleOrNull(), currency, ambiguous = false)
            }
            hasDot && hasComma -> {
                val lastDot = cleaned.lastIndexOf('.')
                val lastComma = cleaned.lastIndexOf(',')
                val decSep = if (lastDot > lastComma) '.' else ','
                val thouSep = if (decSep == '.') ',' else '.'
                val normalized = cleaned.replace(thouSep.toString(), "").replace(decSep, '.')
                val value = normalized.toDoubleOrNull()
                AmountParseResult(dropZeroFraction(value), currency, ambiguous = value == null)
            }
            else -> {
                val sep = if (hasDot) '.' else ','
                val parts = cleaned.split(sep)
                if (parts.size > 2) {
                    // Multiple identical separators e.g. 1.250.000 or 1,250,000
                    val allAfterFirstAreThree = parts.drop(1).all { it.length == 3 }
                    if (!allAfterFirstAreThree) {
                        return AmountParseResult(null, currency, ambiguous = true)
                    }
                    val value = parts.joinToString("").toDoubleOrNull()
                    AmountParseResult(value, currency, ambiguous = false)
                } else {
                    val integerPart = parts[0]
                    val tail = parts[1]
                    when {
                        tail.length == 3 -> {
                            // Exactly 3 digits after single separator -> thousands separator (Rp25.000)
                            val value = (integerPart + tail).toDoubleOrNull()
                            AmountParseResult(value, currency, ambiguous = false)
                        }
                        tail == "00" -> {
                            // .00 or ,00 -> drop trailing zero decimals
                            val value = integerPart.toDoubleOrNull()
                            AmountParseResult(value, currency, ambiguous = false)
                        }
                        else -> {
                            // e.g. "Rp 12.5" -> ambiguous in Indonesian/English collision
                            AmountParseResult(null, currency, ambiguous = true)
                        }
                    }
                }
            }
        }
    }

    private fun dropZeroFraction(value: Double?): Double? {
        if (value == null) return null
        val asLong = value.toLong()
        return if (value == asLong.toDouble()) asLong.toDouble() else value
    }
}
