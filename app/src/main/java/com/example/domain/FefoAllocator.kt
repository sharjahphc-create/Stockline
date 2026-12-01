package com.example.domain

data class BatchCandidate(
    val batchId: String,
    val batchNumber: String,
    val expiryEpochMillis: Long, // 0L means non-expiring / no expiry date
    val remainingQty: Long,
    val unitCostMinor: Long,
    val status: String
)

data class BatchAllocationSlice(
    val batchId: String,
    val batchNumber: String,
    val quantity: Long,
    val expiryEpochMillis: Long,
    val unitCostMinor: Long
)

sealed interface FefoAllocationResult {
    data class Success(val slices: List<BatchAllocationSlice>) : FefoAllocationResult
    data class InsufficientStock(
        val requestedQty: Long,
        val sellableQty: Long,
        val expiredSkippedQty: Long
    ) : FefoAllocationResult
}

/**
 * Pure FEFO (First Expired, First Out) batch allocation engine.
 * Invariants:
 * 1. NEVER allocates expired batches (expiryEpochMillis in 1..nowEpochMillis) or QUARANTINED/EXPIRED batches.
 * 2. Allocates earliest expiry date first; non-expiring batches (expiryEpochMillis == 0L) come after dated batches.
 * 3. Supports authorized manual batch override (still strictly blocking expired batches).
 * 4. Prevents over-delivery when sellable stock < requested quantity.
 */
object FefoAllocator {

    fun isBatchExpired(expiryEpochMillis: Long, nowEpochMillis: Long): Boolean {
        return expiryEpochMillis > 0L && expiryEpochMillis <= nowEpochMillis
    }

    fun isBatchSellable(batch: BatchCandidate, nowEpochMillis: Long): Boolean {
        if (batch.remainingQty <= 0L) return false
        if (batch.status != "ACTIVE") return false
        if (isBatchExpired(batch.expiryEpochMillis, nowEpochMillis)) return false
        return true
    }

    fun allocate(
        batches: List<BatchCandidate>,
        requestedQty: Long,
        nowEpochMillis: Long,
        preferredBatchId: String? = null
    ): FefoAllocationResult {
        require(requestedQty > 0L) { "Requested quantity must be positive" }

        val expiredQty = batches
            .filter { it.remainingQty > 0L && (it.status == "EXPIRED" || isBatchExpired(it.expiryEpochMillis, nowEpochMillis)) }
            .sumOf { it.remainingQty }

        val sellable = batches.filter { isBatchSellable(it, nowEpochMillis) }
        val totalSellable = sellable.sumOf { it.remainingQty }

        if (totalSellable < requestedQty) {
            return FefoAllocationResult.InsufficientStock(
                requestedQty = requestedQty,
                sellableQty = totalSellable,
                expiredSkippedQty = expiredQty
            )
        }

        // Sort strictly by FEFO: dated batches ascending by expiry, then non-expiring batches (0L)
        val fefoSorted = sellable.sortedWith(
            compareBy<BatchCandidate> { it.expiryEpochMillis == 0L }
                .thenBy { it.expiryEpochMillis }
                .thenBy { it.batchNumber }
        )

        val ordered = if (!preferredBatchId.isNullOrBlank()) {
            val preferred = fefoSorted.firstOrNull { it.batchId == preferredBatchId }
            if (preferred != null) {
                listOf(preferred) + fefoSorted.filterNot { it.batchId == preferredBatchId }
            } else {
                fefoSorted
            }
        } else {
            fefoSorted
        }

        var remainingToPick = requestedQty
        val slices = mutableListOf<BatchAllocationSlice>()

        for (batch in ordered) {
            if (remainingToPick <= 0L) break
            val take = minOf(remainingToPick, batch.remainingQty)
            if (take > 0L) {
                slices += BatchAllocationSlice(
                    batchId = batch.batchId,
                    batchNumber = batch.batchNumber,
                    quantity = take,
                    expiryEpochMillis = batch.expiryEpochMillis,
                    unitCostMinor = batch.unitCostMinor
                )
                remainingToPick -= take
            }
        }

        return FefoAllocationResult.Success(slices)
    }
}
