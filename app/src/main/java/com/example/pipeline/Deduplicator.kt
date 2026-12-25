package com.example.pipeline

import com.example.data.local.RawCaptureEntity
import kotlin.math.abs

sealed interface DedupeOutcome {
    data object Unique : DedupeOutcome
    data class ExactDuplicate(val keptCaptureId: String) : DedupeOutcome
    data class PossibleCrossAppDuplicate(val candidateCaptureId: String) : DedupeOutcome
}

object Deduplicator {
    private const val LAYER1_COOLDOWN_MS = 30_000L
    private const val LAYER2_COOLDOWN_MS = 120_000L

    fun evaluate(
        candidate: RawCaptureEntity,
        candidateAmount: Double?,
        candidateMerchant: String?,
        recentProcessed: List<RawCaptureEntity>
    ): DedupeOutcome {
        // Layer 1: same package & same sbnKey within 30s
        val layer1Match = recentProcessed.firstOrNull { existing ->
            existing.id != candidate.id &&
                existing.sourcePackage == candidate.sourcePackage &&
                existing.sbnKey.isNotBlank() &&
                existing.sbnKey == candidate.sbnKey &&
                abs(candidate.postedAt - existing.postedAt) <= LAYER1_COOLDOWN_MS
        }
        if (layer1Match != null) {
            return DedupeOutcome.ExactDuplicate(layer1Match.id)
        }

        // Layer 2: different package, same amount, within 2 minutes
        if (candidateAmount != null && candidateAmount > 0.0) {
            val layer2Match = recentProcessed.firstOrNull { existing ->
                existing.id != candidate.id &&
                    existing.sourcePackage != candidate.sourcePackage &&
                    existing.parsedAmount != null &&
                    abs(existing.parsedAmount - candidateAmount) < 0.01 &&
                    abs(candidate.postedAt - existing.postedAt) <= LAYER2_COOLDOWN_MS
            }
            if (layer2Match != null) {
                val existingMerchantSpecificity = layer2Match.parsedMerchant.orEmpty().length
                val candidateMerchantSpecificity = candidateMerchant.orEmpty().length
                // Flag as low-confidence merge in review queue rather than silently dropping real split purchases
                if (candidateMerchantSpecificity <= existingMerchantSpecificity) {
                    return DedupeOutcome.PossibleCrossAppDuplicate(layer2Match.id)
                }
            }
        }

        return DedupeOutcome.Unique
    }
}
