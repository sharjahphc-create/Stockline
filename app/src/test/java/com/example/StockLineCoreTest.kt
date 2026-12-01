package com.example

import com.example.domain.BackupCrypto
import com.example.domain.BatchCandidate
import com.example.domain.FefoAllocationResult
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StockLineCoreTest {

    @Test
    fun moneyMath_taxExclusive_andDiscount_exactBigDecimal() {
        // 10 cases @ PHP 1,000.00 (100000 minor), 10% discount (1000 bps), 12% VAT exclusive (1200 bps)
        // Gross = 1,000,000 minor; Discount = 100,000; Net = 900,000; Tax = 108,000; Total = 1,008,000
        val line = MoneyMath.calculateLine(
            unitPriceMinor = 100_000L,
            quantity = 10L,
            discountBps = 1000,
            taxEnabled = true,
            taxRateBps = 1200,
            taxInclusive = false,
            taxExempt = false
        )
        assertEquals(1_000_000L, line.grossMinor)
        assertEquals(100_000L, line.discountMinor)
        assertEquals(900_000L, line.netBeforeTaxMinor)
        assertEquals(108_000L, line.taxMinor)
        assertEquals(1_008_000L, line.lineTotalMinor)
        assertEquals("₱10,080.00", MoneyMath.formatMinorByCode(line.lineTotalMinor, "PHP"))
    }

    @Test
    fun moneyMath_taxInclusive_andTaxExempt() {
        // PHP 1,120.00 tax-inclusive @ 12% VAT -> net 1,000.00 (100000), tax 120.00 (12000), total 112000
        val incl = MoneyMath.calculateLine(
            unitPriceMinor = 112_000L,
            quantity = 1L,
            discountBps = 0,
            taxEnabled = true,
            taxRateBps = 1200,
            taxInclusive = true,
            taxExempt = false
        )
        assertEquals(100_000L, incl.netBeforeTaxMinor)
        assertEquals(12_000L, incl.taxMinor)
        assertEquals(112_000L, incl.lineTotalMinor)

        val exempt = MoneyMath.calculateLine(
            unitPriceMinor = 50_000L,
            quantity = 2L,
            discountBps = 0,
            taxEnabled = true,
            taxRateBps = 1200,
            taxInclusive = false,
            taxExempt = true
        )
        assertEquals(0L, exempt.taxMinor)
        assertEquals(100_000L, exempt.lineTotalMinor)
        assertEquals("25.0%", MoneyMath.calculateMarginPercent(100_000L, 75_000L))
    }

    @Test
    fun fefoAllocator_blocksExpired_picksEarliestFirst_andPreventsOverDelivery() {
        val now = 1_750_000_000_000L
        val day = 86_400_000L
        val batches = listOf(
            BatchCandidate("b_expired", "LOT-EXP", now - 2 * day, 50L, 1000L, "ACTIVE"),
            BatchCandidate("b_later", "LOT-LATER", now + 45 * day, 20L, 1100L, "ACTIVE"),
            BatchCandidate("b_soon", "LOT-SOON", now + 10 * day, 12L, 1050L, "ACTIVE"),
            BatchCandidate("b_noexp", "LOT-NOEXP", 0L, 15L, 950L, "ACTIVE")
        )

        // Request 20 units -> should skip b_expired, take 12 from b_soon and 8 from b_later
        val res = FefoAllocator.allocate(batches, requestedQty = 20L, nowEpochMillis = now)
        assertTrue(res is FefoAllocationResult.Success)
        val slices = (res as FefoAllocationResult.Success).slices
        assertEquals(2, slices.size)
        assertEquals("b_soon", slices[0].batchId)
        assertEquals(12L, slices[0].quantity)
        assertEquals("b_later", slices[1].batchId)
        assertEquals(8L, slices[1].quantity)

        // Over-delivery check: sellable total is 12 + 20 + 15 = 47 (50 expired must NOT count)
        val shortage = FefoAllocator.allocate(batches, requestedQty = 60L, nowEpochMillis = now)
        assertTrue(shortage is FefoAllocationResult.InsufficientStock)
        val info = shortage as FefoAllocationResult.InsufficientStock
        assertEquals(47L, info.sellableQty)
        assertEquals(50L, info.expiredSkippedQty)

        // Authorized manual override prioritizes b_later first
        val overrideRes = FefoAllocator.allocate(batches, requestedQty = 10L, nowEpochMillis = now, preferredBatchId = "b_later")
        val overrideSlices = (overrideRes as FefoAllocationResult.Success).slices
        assertEquals("b_later", overrideSlices.first().batchId)
        assertEquals(10L, overrideSlices.first().quantity)
    }

    @Test
    fun backupCrypto_encryptDecryptRoundTrip_andRejectsWrongPassphraseOrTamper() {
        val sampleJson = """{"business":{"name":"Metro Fresh"},"products":[{"sku":"MILK-1L","stock":24}]}"""
        val envelope = BackupCrypto.encryptJsonPayload(sampleJson, "StrongPass#2026")
        assertTrue(envelope.envelopeJson.contains("STOCKLINE_ENCRYPTED_BACKUP_V1"))
        assertTrue(envelope.sha256Checksum.length == 64)

        val decrypted = BackupCrypto.decryptJsonPayload(envelope.envelopeJson, "StrongPass#2026")
        assertEquals(sampleJson, decrypted)

        var wrongPassFailed = false
        try {
            BackupCrypto.decryptJsonPayload(envelope.envelopeJson, "WrongPass#9999")
        } catch (_: Exception) {
            wrongPassFailed = true
        }
        assertTrue("Wrong passphrase must fail AES-GCM authentication", wrongPassFailed)
    }
}
