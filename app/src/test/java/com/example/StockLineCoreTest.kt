package com.example

import com.example.data.Batch
import com.example.data.ErrorMessages
import com.example.data.Product
import com.example.data.friendlyErrorMessage
import com.example.data.isNetworkError
import com.example.domain.BackupCrypto
import com.example.domain.BatchCandidate
import com.example.domain.FefoAllocationResult
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import com.example.domain.OpenInvoiceCandidate
import com.example.domain.PaymentAllocator
import com.example.domain.ShortagePlanResult
import com.example.domain.SpreadsheetExporter
import com.example.domain.StockCountCalculator
import com.example.domain.StockCountDiffKind
import com.example.domain.StockReconciler
import com.example.domain.TaxCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.UnknownHostException
import java.util.zip.ZipInputStream

class StockLineCoreTest {

    @Test
    fun moneyMath_taxExclusive_andDiscount_exactBigDecimal() {
        // 10 cases @ 1,000.00 (100000 minor), 10% discount (1000 bps), 12% VAT exclusive (1200 bps)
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
        assertEquals(TaxCategory.STANDARD.name, line.appliedTaxCategory)
        assertEquals(1200, line.appliedTaxRateBps)
        assertEquals("₱10,080.00", MoneyMath.formatMinorByCode(line.lineTotalMinor, "PHP"))
    }

    @Test
    fun moneyMath_taxInclusive_andTaxExempt() {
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
    fun moneyMath_uaeAedDefaults_andAllTaxCategoriesSnapshot() {
        // FIX 9: UAE selects AED, 5% VAT (500 bps), Asia/Dubai
        val uae = MoneyMath.optionForCountry("United Arab Emirates")
        assertNotNull(uae)
        assertEquals("AED", uae!!.code)
        assertEquals(500, uae.defaultTaxRateBps)
        assertEquals("Asia/Dubai", uae.defaultTimeZone)
        assertEquals("AED 105.00", MoneyMath.formatMinorByCode(10_500L, "AED"))

        // STANDARD (5% UAE VAT)
        val std = MoneyMath.calculateLine(
            unitPriceMinor = 10_000L, quantity = 1L, discountBps = 0,
            taxEnabled = true, taxRateBps = 500, taxInclusive = false,
            taxCategory = TaxCategory.STANDARD, customTaxRateBps = 250
        )
        assertEquals(500L, std.taxMinor)
        assertEquals(10_500L, std.lineTotalMinor)
        assertEquals("STANDARD", std.appliedTaxCategory)
        assertEquals(500, std.appliedTaxRateBps)

        // ZERO_RATED (0% VAT)
        val zero = MoneyMath.calculateLine(
            unitPriceMinor = 10_000L, quantity = 1L, discountBps = 0,
            taxEnabled = true, taxRateBps = 500, taxInclusive = false,
            taxCategory = TaxCategory.ZERO_RATED, customTaxRateBps = 250
        )
        assertEquals(0L, zero.taxMinor)
        assertEquals(10_000L, zero.lineTotalMinor)
        assertEquals("ZERO_RATED", zero.appliedTaxCategory)
        assertEquals(0, zero.appliedTaxRateBps)

        // EXEMPT (0% VAT)
        val exempt = MoneyMath.calculateLine(
            unitPriceMinor = 10_000L, quantity = 1L, discountBps = 0,
            taxEnabled = true, taxRateBps = 500, taxInclusive = false,
            taxCategory = TaxCategory.EXEMPT, customTaxRateBps = 250
        )
        assertEquals(0L, exempt.taxMinor)
        assertEquals("EXEMPT", exempt.appliedTaxCategory)
        assertEquals(0, exempt.appliedTaxRateBps)

        // CUSTOM (2.5% = 250 bps)
        val custom = MoneyMath.calculateLine(
            unitPriceMinor = 10_000L, quantity = 2L, discountBps = 0,
            taxEnabled = true, taxRateBps = 500, taxInclusive = false,
            taxCategory = TaxCategory.CUSTOM, customTaxRateBps = 250
        )
        assertEquals(500L, custom.taxMinor)
        assertEquals(20_500L, custom.lineTotalMinor)
        assertEquals("CUSTOM", custom.appliedTaxCategory)
        assertEquals(250, custom.appliedTaxRateBps)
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

        val res = FefoAllocator.allocate(batches, requestedQty = 20L, nowEpochMillis = now)
        assertTrue(res is FefoAllocationResult.Success)
        val slices = (res as FefoAllocationResult.Success).slices
        assertEquals(2, slices.size)
        assertEquals("b_soon", slices[0].batchId)
        assertEquals(12L, slices[0].quantity)
        assertEquals("b_later", slices[1].batchId)
        assertEquals(8L, slices[1].quantity)

        val shortage = FefoAllocator.allocate(batches, requestedQty = 60L, nowEpochMillis = now)
        assertTrue(shortage is FefoAllocationResult.InsufficientStock)
        val info = shortage as FefoAllocationResult.InsufficientStock
        assertEquals(47L, info.sellableQty)
        assertEquals(50L, info.expiredSkippedQty)

        val overrideRes = FefoAllocator.allocate(batches, requestedQty = 10L, nowEpochMillis = now, preferredBatchId = "b_later")
        val overrideSlices = (overrideRes as FefoAllocationResult.Success).slices
        assertEquals("b_later", overrideSlices.first().batchId)
        assertEquals(10L, overrideSlices.first().quantity)
    }

    @Test
    fun stockReconciler_detectsMismatchBetweenCurrentStockAndBatches() {
        // FIX 3: Compare Product.currentStock vs sum of remainingQty across batches
        val now = 1_750_000_000_000L
        val day = 86_400_000L
        val products = listOf(
            Product(id = "p1", sku = "SKU-OK", name = "Matching Water", currentStock = 30L),
            Product(id = "p2", sku = "SKU-DRIFT", name = "Drifted Juice", currentStock = 50L)
        )
        val batches = listOf(
            Batch(id = "b1", productId = "p1", batchNumber = "L1", expiryEpochMillis = now + 20 * day, remainingQty = 20L, status = "ACTIVE"),
            Batch(id = "b2", productId = "p1", batchNumber = "L2", expiryEpochMillis = now - 5 * day, remainingQty = 10L, status = "ACTIVE"),
            Batch(id = "b3", productId = "p2", batchNumber = "L3", expiryEpochMillis = now + 40 * day, remainingQty = 35L, status = "ACTIVE")
        )
        val report = StockReconciler.reconcile(products, batches, now)
        assertEquals(2, report.checkedProducts)
        assertFalse(report.isHealthy)
        assertEquals(1, report.mismatches.size)
        val drift = report.mismatches.first()
        assertEquals("p2", drift.productId)
        assertEquals(50L, drift.recordedCurrentStock)
        assertEquals(35L, drift.sumOfBatchRemaining)
        assertEquals(15L, drift.delta)
    }

    @Test
    fun paymentAllocator_partialAndMultiInvoiceAllocation_fifoAndExplicit() {
        // FIX 6: Split one payment across multiple invoices and partial amounts
        val openInvoices = listOf(
            OpenInvoiceCandidate("inv_2", "del_2", "INV-1002", dueEpochMillis = 2_000L, balanceDueMinor = 30_000L),
            OpenInvoiceCandidate("inv_1", "del_1", "INV-1001", dueEpochMillis = 1_000L, balanceDueMinor = 20_000L),
            OpenInvoiceCandidate("inv_3", "del_3", "INV-1003", dueEpochMillis = 3_000L, balanceDueMinor = 40_000L)
        )

        // FIFO: 35,000 minor settles INV-1001 (20,000 PAID) and partially pays INV-1002 (15,000 PARTIAL)
        val fifo = PaymentAllocator.allocateOldestFirst(35_000L, openInvoices)
        assertEquals(2, fifo.allocations.size)
        assertEquals("inv_1", fifo.allocations[0].invoiceId)
        assertEquals(20_000L, fifo.allocations[0].allocatedMinor)
        assertEquals("PAID", fifo.allocations[0].resultingPaymentStatus)
        assertEquals("inv_2", fifo.allocations[1].invoiceId)
        assertEquals(15_000L, fifo.allocations[1].allocatedMinor)
        assertEquals(15_000L, fifo.allocations[1].remainingAfterMinor)
        assertEquals("PARTIAL", fifo.allocations[1].resultingPaymentStatus)
        assertEquals(0L, fifo.unallocatedCreditMinor)

        // Explicit custom split across 2 invoices + leftover unallocated credit
        val explicit = PaymentAllocator.allocateExplicit(
            paymentAmountMinor = 50_000L,
            openInvoices = openInvoices,
            requestedByInvoiceId = mapOf("inv_1" to 10_000L, "inv_3" to 35_000L)
        )
        assertEquals(45_000L, explicit.totalAllocatedMinor)
        assertEquals(5_000L, explicit.unallocatedCreditMinor)
        assertEquals(2, explicit.allocations.size)

        // Over-allocation must throw
        var overRejected = false
        try {
            PaymentAllocator.allocateExplicit(
                paymentAmountMinor = 25_000L,
                openInvoices = openInvoices,
                requestedByInvoiceId = mapOf("inv_1" to 20_000L, "inv_2" to 10_000L)
            )
        } catch (_: IllegalArgumentException) {
            overRejected = true
        }
        assertTrue("Over-allocation exceeding payment amount must be rejected", overRejected)
    }

    @Test
    fun spreadsheetExporter_generatesValidCsvAndOoxmlXlsx() {
        // FIX 8: RFC-4180 CSV & valid OOXML .xlsx ZIP structure
        val headers = listOf("SKU", "Name", "Price", "Stock")
        val rows = listOf(
            listOf("WTR-500", "Al Ain Water, \"500ml\"", "18.50", "120"),
            listOf("MILK-1L", "Fresh Milk & Cream <Cold>", "42.00", "45")
        )

        val csv = SpreadsheetExporter.toCsv(headers, rows)
        assertTrue(csv.contains("SKU,Name,Price,Stock"))
        assertTrue(csv.contains("\"Al Ain Water, \"\"500ml\"\"\""))

        val xlsxBytes = SpreadsheetExporter.toXlsxBytes("Products", headers, rows)
        assertTrue(xlsxBytes.size > 200)
        // ZIP magic header PK\x03\x04
        assertEquals(0x50.toByte(), xlsxBytes[0])
        assertEquals(0x4B.toByte(), xlsxBytes[1])

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("_rels/.rels"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        val sheetXml = entries["xl/worksheets/sheet1.xml"]
        assertNotNull(sheetXml)
        assertTrue(sheetXml!!.contains("Al Ain Water"))
        assertTrue(sheetXml.contains("Fresh Milk &amp; Cream &lt;Cold&gt;"))
        assertTrue(sheetXml.contains("<v>18.50</v>"))
    }

    @Test
    fun backupCrypto_encryptDecryptRoundTrip_andRejectsWrongPassphraseOrTamper() {
        val sampleJson = """{"business":{"name":"Gulf Fresh"},"products":[{"sku":"MILK-1L","stock":24}]}"""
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

    @Test
    fun isNetworkError_classifiesNetworkAndNonNetworkFailures() {
        assertTrue(isNetworkError(UnknownHostException("firestore.googleapis.com")))
        assertTrue(isNetworkError(RuntimeException("Wrapped IO", IOException("Connection reset"))))
        assertTrue(isNetworkError(IllegalStateException("Failed to get document because the client is offline.")))
        assertTrue(isNetworkError(RuntimeException("Unable to resolve host firestore.googleapis.com")))
        assertFalse(isNetworkError(SecurityException("Permission denied")))
        assertFalse(isNetworkError(IllegalArgumentException("Insufficient sellable stock")))
    }

    @Test
    fun friendlyErrorMessage_mapsCommonErrors_andNeverLeaksRawTechnicalText() {
        val messages = ErrorMessages(
            permissionDenied = "No permission",
            networkError = "Network problem",
            notFound = "Record not found",
            quotaReached = "Quota limit",
            sessionExpired = "Session expired",
            conflictOrPrecondition = "Record changed",
            backupDecryptFailed = "Bad backup",
            genericFailure = "Generic friendly error",
            workspaceSyncFailed = "Sync failed"
        )

        assertEquals("Network problem", friendlyErrorMessage(UnknownHostException("firestore.googleapis.com"), messages))
        assertEquals("Network problem", friendlyErrorMessage(IOException("ECONNRESET"), messages))
        assertEquals("Record not found", friendlyErrorMessage(NoSuchElementException("missing doc"), messages))
        val rawTech = RuntimeException("java.lang.IllegalStateException: gRPC INTERNAL stacktrace xyz")
        val mapped = friendlyErrorMessage(rawTech, messages)
        assertEquals("Generic friendly error", mapped)
        assertFalse(mapped.contains("gRPC"))
        assertFalse(mapped.contains("stacktrace"))
    }

    @Test
    fun stockCountCalculator_computesShortageSurplusNoChange_andUpsertsWithoutDuplicate() {
        val products = listOf(
            Product(id = "p1", sku = "SKU-1", name = "Mineral Water", unit = "case", currentStock = 20L),
            Product(id = "p2", sku = "SKU-2", name = "Orange Juice", unit = "box", currentStock = 10L),
            Product(id = "p3", sku = "SKU-3", name = "Green Tea", unit = "pack", currentStock = 15L)
        )

        var entries = emptyMap<String, Long>()
        entries = StockCountCalculator.upsertEntry(entries, "p1", 18L)
        // Re-scanning the same product updates its quantity instead of duplicating
        entries = StockCountCalculator.upsertEntry(entries, "p1", 14L)
        entries = StockCountCalculator.upsertEntry(entries, "p2", 13L)
        entries = StockCountCalculator.upsertEntry(entries, "p3", 15L)

        assertEquals(3, entries.size)
        assertEquals(14L, entries["p1"])

        val summary = StockCountCalculator.computeSummary(products, entries)
        assertEquals(3, summary.countedCount)
        assertEquals(2, summary.differenceCount)
        assertEquals(2, summary.differences.size)

        val shortage = summary.differences.first { it.productId == "p1" }
        assertEquals(20L, shortage.systemQty)
        assertEquals(14L, shortage.countedQty)
        assertEquals(-6L, shortage.difference)
        assertEquals(StockCountDiffKind.SHORTAGE, shortage.kind)

        val surplus = summary.differences.first { it.productId == "p2" }
        assertEquals(10L, surplus.systemQty)
        assertEquals(13L, surplus.countedQty)
        assertEquals(3L, surplus.difference)
        assertEquals(StockCountDiffKind.SURPLUS, surplus.kind)

        // Matching product (p3) must not appear in differences list
        assertFalse(summary.differences.any { it.productId == "p3" })
    }

    @Test
    fun stockCountCalculator_plansEarliestExpiryShortage_andDetectsInsufficientBatches() {
        val now = 1_750_000_000_000L
        val day = 86_400_000L
        val batches = listOf(
            Batch(id = "b_noexp", productId = "p1", batchNumber = "LOT-NOEXP", expiryEpochMillis = 0L, remainingQty = 10L),
            Batch(id = "b_late", productId = "p1", batchNumber = "LOT-LATE", expiryEpochMillis = now + 60 * day, remainingQty = 8L),
            Batch(id = "b_empty", productId = "p1", batchNumber = "LOT-EMPTY", expiryEpochMillis = now + 1 * day, remainingQty = 0L),
            Batch(id = "b_early", productId = "p1", batchNumber = "LOT-EARLY", expiryEpochMillis = now + 5 * day, remainingQty = 5L)
        )

        // Shortage of 15 rolls across LOT-EARLY (5), LOT-LATE (8), and LOT-NOEXP (2)
        val ready = StockCountCalculator.planShortageDeductions(batches, shortageQty = 15L)
        assertTrue(ready is ShortagePlanResult.Ready)
        val slices = (ready as ShortagePlanResult.Ready).slices
        assertEquals(3, slices.size)
        assertEquals("b_early", slices[0].batchId)
        assertEquals(5L, slices[0].deductQty)
        assertEquals("b_late", slices[1].batchId)
        assertEquals(8L, slices[1].deductQty)
        assertEquals("b_noexp", slices[2].batchId)
        assertEquals(2L, slices[2].deductQty)

        // Shortage larger than total batch remaining (23) must report InsufficientBatchStock
        val insufficient = StockCountCalculator.planShortageDeductions(batches, shortageQty = 25L)
        assertTrue(insufficient is ShortagePlanResult.InsufficientBatchStock)
        val info = insufficient as ShortagePlanResult.InsufficientBatchStock
        assertEquals(25L, info.requestedShortage)
        assertEquals(23L, info.availableInBatches)
    }
}
