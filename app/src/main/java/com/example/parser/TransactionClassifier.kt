package com.example.parser

import com.example.data.ExpenseType
import java.util.Locale

data class ClassificationResult(
    val type: ExpenseType,
    val clearKeywordMatch: Boolean
)

object TransactionClassifier {
    private val transferKeywords = listOf("account transfer", "kirim uang", "transfer", "trf")
    private val topupKeywords = listOf("top up", "topup", "isi saldo")
    private val cashWithdrawalKeywords = listOf("tarik tunai", "cash withdrawal", "withdrawal", "atm")
    private val incomeKeywords = listOf("dana masuk", "received", "diterima", "terima", "masuk")

    fun classify(merchantRaw: String?, fullMessage: String): ClassificationResult {
        val haystack = "${merchantRaw.orEmpty()} $fullMessage".lowercase(Locale.ROOT)
        val merchantLower = merchantRaw.orEmpty().lowercase(Locale.ROOT)

        return when {
            topupKeywords.any { merchantLower.contains(it) || haystack.contains(it) } ->
                ClassificationResult(ExpenseType.TOPUP, true)
            cashWithdrawalKeywords.any { merchantLower.contains(it) || haystack.contains(it) } ->
                ClassificationResult(ExpenseType.CASH_WITHDRAWAL, true)
            transferKeywords.any { merchantLower.contains(it) || haystack.contains(it) } ->
                ClassificationResult(ExpenseType.TRANSFER, true)
            incomeKeywords.any { merchantLower.contains(it) || haystack.contains(it) } ->
                ClassificationResult(ExpenseType.INCOME, true)
            else ->
                ClassificationResult(ExpenseType.EXPENSE, false)
        }
    }
}
