package com.example

import com.example.capture.NearbyPlace
import com.example.capture.NearbyPlaceResolver
import com.example.data.CaptureRule
import com.example.data.ExpenseType
import com.example.data.RuleThen
import com.example.data.RuleWhen
import com.example.data.WibTime
import com.example.data.local.RawCaptureEntity
import com.example.parser.AmountParser
import com.example.parser.CaptureParserRegistry
import com.example.parser.MerchantNormalizer
import com.example.parser.RawCaptureInput
import com.example.pipeline.DedupeOutcome
import com.example.pipeline.Deduplicator
import com.example.pipeline.RuleEngine
import com.example.pipeline.RuleEvaluationContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ParserAndPipelineTest {

    @Test
    fun amountParserHandlesAllSpecCases() {
        assertEquals(50415.0, AmountParser.parse("IDR 50,415.00").amount!!, 0.01)
        assertEquals(25000.0, AmountParser.parse("Rp25.000").amount!!, 0.01)
        assertEquals(1250000.0, AmountParser.parse("Rp 1.250.000").amount!!, 0.01)
        assertEquals(47500.0, AmountParser.parse("Rp 47.500,00").amount!!, 0.01)
        assertEquals(1250000.0, AmountParser.parse("IDR 1,250,000.00").amount!!, 0.01)

        val ambiguous = AmountParser.parse("Rp 12.5")
        assertTrue(ambiguous.ambiguous)
        assertNull(ambiguous.amount)
    }

    @Test
    fun myBcaAccountTransferFixtureParsesAsTransfer() {
        val registry = CaptureParserRegistry()
        val result = registry.parse(
            RawCaptureInput(
                id = "fix-1",
                sourcePackage = "com.bca.mybca.omni.android",
                sbnKey = "0|com.bca.mybca.omni.android|1|null|0",
                title = "myBCA",
                text = "You spent IDR 50,415.00 at account transfer",
                postedAt = 1_765_000_000_000L
            )
        )
        assertEquals("mybca", result.parserId)
        assertEquals(50415.0, result.amount!!, 0.01)
        assertEquals("account transfer", result.merchantRaw)
        assertEquals(ExpenseType.TRANSFER, result.type)
        assertTrue(result.confidence >= 0.8)
    }

    @Test
    fun merchantNormalizationStripsNoiseAndBranchCodes() {
        val norm = MerchantNormalizer.normalize("QRIS PT INDOMARET 1234 KEMANG!")
        assertEquals("indomaret-kemang", norm.key)
        assertEquals("Indomaret Kemang", norm.displayName)

        val empty = MerchantNormalizer.normalize("PT QRIS 9999")
        assertEquals("unknown", empty.key)
    }

    @Test
    fun wibTimeHandlesMidnightCrossingCorrectly() {
        // 2026-12-06 00:30:00 WIB = 2026-12-05 17:30:00 UTC
        val cal = Calendar.getInstance(WibTime.wibZone).apply {
            set(2026, Calendar.DECEMBER, 6, 0, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val ms = cal.timeInMillis
        assertEquals("2026-12", WibTime.yearMonth(ms))
        assertEquals(6, WibTime.dayOfMonth(ms))
        assertEquals(0, WibTime.hourOfDay(ms))
    }

    @Test
    fun deduplicatorCatchesLayer1AndLayer2() {
        val baseTime = 1_765_000_000_000L
        val kept = RawCaptureEntity(
            id = "c1",
            sourcePackage = "com.bca.mybca.omni.android",
            sbnKey = "key-1",
            title = "myBCA",
            text = "You spent IDR 47,500.00 at Indomaret",
            postedAt = baseTime,
            parsedAmount = 47500.0,
            parsedMerchant = "Indomaret"
        )
        val sameKeyWithin30s = kept.copy(id = "c2", postedAt = baseTime + 10_000L)
        assertTrue(
            Deduplicator.evaluate(sameKeyWithin30s, 47500.0, "Indomaret", listOf(kept))
                is DedupeOutcome.ExactDuplicate
        )

        val otherAppSameAmount = kept.copy(
            id = "c3",
            sourcePackage = "com.gojek.app",
            sbnKey = "key-other",
            postedAt = baseTime + 45_000L
        )
        assertTrue(
            Deduplicator.evaluate(otherAppSameAmount, 47500.0, "Shop", listOf(kept))
                is DedupeOutcome.PossibleCrossAppDuplicate
        )
    }

    @Test
    fun indonesianBcaQrisFormatsParseWithoutAiFallback() {
        val registry = CaptureParserRegistry()
        val postedAt = 1_765_000_000_000L

        val myBca = registry.parse(
            RawCaptureInput(
                id = "idn-1",
                sourcePackage = "com.bca.mybca.omni.android",
                sbnKey = "k-idn-1",
                title = "myBCA",
                text = "You spent IDR 25,000 at KOPI KENANGAN",
                postedAt = postedAt
            )
        )
        assertEquals("mybca", myBca.parserId)
        assertEquals(25000.0, myBca.amount!!, 0.01)
        assertEquals("KOPI KENANGAN", myBca.merchantRaw)
        assertEquals(ExpenseType.EXPENSE, myBca.type)
        assertTrue(myBca.confidence >= 0.6)
        assertFalse(myBca.ambiguousAmount)

        val qris = registry.parse(
            RawCaptureInput(
                id = "idn-2",
                sourcePackage = "com.android.shell",
                sbnKey = "k-idn-2",
                title = "myBCA",
                text = "Pembayaran QRIS Rp 35.000 di STARBUCKS",
                postedAt = postedAt
            )
        )
        assertEquals("generic_id", qris.parserId)
        assertEquals(35000.0, qris.amount!!, 0.01)
        assertEquals("STARBUCKS", qris.merchantRaw)
        assertEquals(ExpenseType.EXPENSE, qris.type)
        assertTrue(qris.confidence >= 0.6)
        assertFalse(qris.ambiguousAmount)

        val bcaMobile = registry.parse(
            RawCaptureInput(
                id = "idn-3",
                sourcePackage = "com.bca.mybca.omni.android",
                sbnKey = "k-idn-3",
                title = "BCA mobile",
                text = "Transaksi berhasil Rp15.000,00 ke WARUNG KOPI",
                postedAt = postedAt
            )
        )
        assertEquals("generic_id", bcaMobile.parserId)
        assertEquals(15000.0, bcaMobile.amount!!, 0.01)
        assertEquals("WARUNG KOPI", bcaMobile.merchantRaw)
        assertEquals(ExpenseType.EXPENSE, bcaMobile.type)
        assertTrue(bcaMobile.confidence >= 0.6)
        assertFalse(bcaMobile.ambiguousAmount)

        val promo = registry.parse(
            RawCaptureInput(
                id = "idn-4",
                sourcePackage = "com.android.shell",
                sbnKey = "k-idn-4",
                title = "BCA promo",
                text = "Promo cashback 50% hari ini",
                postedAt = postedAt
            )
        )
        assertEquals("none", promo.parserId)
        assertNull(promo.amount)
    }

    @Test
    fun ruleEngineAppliesPriorityAndStopFlag() {
        val r1 = CaptureRule(
            id = "r1",
            name = "Alfa Barbershop",
            enabled = true,
            priority = 1,
            stop = true,
            whenConditions = RuleWhen(merchantContains = "alfa barbershop"),
            thenActions = RuleThen(category = "Grooming", name = "Haircut", confirm = true)
        )
        val r2 = CaptureRule(
            id = "r2",
            name = "Fallback",
            enabled = true,
            priority = 2,
            stop = false,
            whenConditions = RuleWhen(merchantContains = "alfa"),
            thenActions = RuleThen(category = "Shopping", confirm = false)
        )
        val res = RuleEngine.evaluate(
            listOf(r2, r1),
            RuleEvaluationContext(
                merchantRaw = "QRIS Alfa Barbershop",
                normalizedMerchantKey = "alfa-barbershop",
                sourcePackage = "com.bca.mybca.omni.android",
                type = ExpenseType.EXPENSE,
                amount = 65000.0,
                lat = null,
                lng = null,
                postedAtMs = System.currentTimeMillis()
            )
        )
        assertEquals("Grooming", res.category)
        assertEquals("Haircut", res.name)
        assertTrue(res.confirm)
        assertFalse(res.ignore)
        assertEquals(listOf("r1"), res.matchedRuleIds)
    }

    @Test
    fun nearbyPlaceResolverInfersIndonesianDiningAndGroceries() {
        val mieAyam = NearbyPlace(
            name = "Mie Ayam Pak Budi",
            types = listOf("restaurant", "food"),
            source = "google"
        )
        assertEquals("Dining", NearbyPlaceResolver.inferCategoryFromPlace(mieAyam))

        val buahSegar = NearbyPlace(
            name = "Buah Segar Istimewa",
            types = listOf("greengrocer"),
            source = "osm"
        )
        assertEquals("Groceries", NearbyPlaceResolver.inferCategoryFromPlace(buahSegar))

        val buahByNameOnly = NearbyPlace(
            name = "Buah Segar Istimewa",
            types = emptyList(),
            source = "google"
        )
        assertEquals("Groceries", NearbyPlaceResolver.inferCategoryFromPlace(buahByNameOnly))

        val kopi = NearbyPlace(
            name = "Kopi Kenangan",
            types = listOf("cafe"),
            source = "osm"
        )
        assertEquals("Coffee & Snacks", NearbyPlaceResolver.inferCategoryFromPlace(kopi))
    }
}
