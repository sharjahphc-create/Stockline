package com.example.domain

import com.example.data.Batch
import com.example.data.Product

enum class StockCountDiffKind {
    SHORTAGE,
    SURPLUS,
    NO_CHANGE
}

data class StockCountDiffLine(
    val productId: String,
    val productName: String,
    val sku: String,
    val unit: String,
    val systemQty: Long,
    val countedQty: Long,
    val difference: Long,
    val kind: StockCountDiffKind
)

data class StockCountSummary(
    val countedCount: Int,
    val differenceCount: Int,
    val differences: List<StockCountDiffLine>
)

data class ShortageBatchSlice(
    val batchId: String,
    val batchNumber: String,
    val expiryEpochMillis: Long,
    val deductQty: Long
)

sealed interface ShortagePlanResult {
    data class Ready(val slices: List<ShortageBatchSlice>) : ShortagePlanResult
    data class InsufficientBatchStock(
        val requestedShortage: Long,
        val availableInBatches: Long
    ) : ShortagePlanResult
}

/**
 * Pure domain calculations for Stock Count (stocktake).
 * Does not touch Firestore or modify FEFO delivery allocation logic.
 */
object StockCountCalculator {

    /**
     * Inserts or updates a product's counted quantity in the draft map so scanning or selecting
     * the same product again updates its existing line instead of duplicating it.
     */
    fun upsertEntry(
        entries: Map<String, Long>,
        productId: String,
        countedQty: Long
    ): Map<String, Long> {
        require(productId.isNotBlank()) { "Product ID is required." }
        require(countedQty >= 0L) { "Counted quantity cannot be negative." }
        return entries + (productId to countedQty)
    }

    /**
     * Computes stocktake differences for all counted products and returns only non-zero differences
     * for the Review screen along with the total counted and difference counts.
     */
    fun computeSummary(
        products: List<Product>,
        entries: Map<String, Long>
    ): StockCountSummary {
        val productById = products.associateBy { it.id }
        val differences = mutableListOf<StockCountDiffLine>()
        var validCounted = 0

        for ((productId, countedQty) in entries) {
            val product = productById[productId] ?: continue
            validCounted++
            val diff = countedQty - product.currentStock
            if (diff != 0L) {
                differences += StockCountDiffLine(
                    productId = product.id,
                    productName = product.name,
                    sku = product.sku,
                    unit = product.unit,
                    systemQty = product.currentStock,
                    countedQty = countedQty,
                    difference = diff,
                    kind = if (diff < 0L) StockCountDiffKind.SHORTAGE else StockCountDiffKind.SURPLUS
                )
            }
        }

        differences.sortBy { it.productName.lowercase() }
        return StockCountSummary(
            countedCount = validCounted,
            differenceCount = differences.size,
            differences = differences
        )
    }

    /**
     * Plans shortage deductions across a product's batches that have remaining stock,
     * ordered by earliest expiry date first (non-expiring batches with expiryEpochMillis == 0L last).
     * Never guesses if batch remaining stock is smaller than the shortage.
     */
    fun planShortageDeductions(
        productBatches: List<Batch>,
        shortageQty: Long
    ): ShortagePlanResult {
        require(shortageQty > 0L) { "Shortage quantity must be positive." }

        val candidates = productBatches
            .filter { it.remainingQty > 0L }
            .sortedWith(
                compareBy<Batch>(
                    { it.expiryEpochMillis <= 0L },
                    { if (it.expiryEpochMillis > 0L) it.expiryEpochMillis else Long.MAX_VALUE },
                    { it.batchNumber.lowercase() },
                    { it.id }
                )
            )

        val totalAvailable = candidates.sumOf { it.remainingQty }
        if (totalAvailable < shortageQty) {
            return ShortagePlanResult.InsufficientBatchStock(
                requestedShortage = shortageQty,
                availableInBatches = totalAvailable
            )
        }

        val slices = mutableListOf<ShortageBatchSlice>()
        var remainingToDeduct = shortageQty
        for (batch in candidates) {
            if (remainingToDeduct <= 0L) break
            val take = minOf(batch.remainingQty, remainingToDeduct)
            if (take > 0L) {
                slices += ShortageBatchSlice(
                    batchId = batch.id,
                    batchNumber = batch.batchNumber,
                    expiryEpochMillis = batch.expiryEpochMillis,
                    deductQty = take
                )
                remainingToDeduct -= take
            }
        }

        return ShortagePlanResult.Ready(slices)
    }
}
