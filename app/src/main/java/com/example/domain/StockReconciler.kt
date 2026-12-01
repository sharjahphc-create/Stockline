package com.example.domain

import com.example.data.Batch
import com.example.data.Product

data class StockReconciliationItem(
    val productId: String,
    val sku: String,
    val productName: String,
    val recordedCurrentStock: Long,
    val sumOfBatchRemaining: Long,
    val sellableBatchRemaining: Long,
    val expiredOrQuarantinedRemaining: Long
) {
    val delta: Long get() = recordedCurrentStock - sumOfBatchRemaining
    val hasMismatch: Boolean get() = delta != 0L
}

data class StockReconciliationReport(
    val checkedProducts: Int,
    val mismatches: List<StockReconciliationItem>,
    val checkedAtEpochMillis: Long
) {
    val isHealthy: Boolean get() = mismatches.isEmpty()
}

/**
 * Pure reconciliation engine that compares each Product.currentStock against the sum of
 * remainingQty across its batches and flags any discrepancy for Owner/Admin review.
 */
object StockReconciler {
    fun reconcile(
        products: List<Product>,
        batches: List<Batch>,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): StockReconciliationReport {
        val batchesByProduct = batches.groupBy { it.productId }
        val items = products.filter { !it.archived }.map { product ->
            val productBatches = batchesByProduct[product.id].orEmpty()
            val totalRemaining = productBatches.sumOf { it.remainingQty.coerceAtLeast(0L) }
            val sellableRemaining = productBatches
                .filter { b ->
                    FefoAllocator.isBatchSellable(
                        BatchCandidate(
                            batchId = b.id,
                            batchNumber = b.batchNumber,
                            expiryEpochMillis = b.expiryEpochMillis,
                            remainingQty = b.remainingQty,
                            unitCostMinor = b.unitCostMinor,
                            status = b.status
                        ),
                        nowEpochMillis
                    )
                }
                .sumOf { it.remainingQty }
            StockReconciliationItem(
                productId = product.id,
                sku = product.sku,
                productName = product.name,
                recordedCurrentStock = product.currentStock,
                sumOfBatchRemaining = totalRemaining,
                sellableBatchRemaining = sellableRemaining,
                expiredOrQuarantinedRemaining = (totalRemaining - sellableRemaining).coerceAtLeast(0L)
            )
        }
        return StockReconciliationReport(
            checkedProducts = items.size,
            mismatches = items.filter { it.hasMismatch },
            checkedAtEpochMillis = nowEpochMillis
        )
    }
}
