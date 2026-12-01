package com.example.domain

data class OpenInvoiceCandidate(
    val invoiceId: String,
    val deliveryId: String,
    val invoiceNumber: String,
    val dueEpochMillis: Long,
    val balanceDueMinor: Long
)

data class PlannedInvoiceAllocation(
    val invoiceId: String,
    val deliveryId: String,
    val invoiceNumber: String,
    val allocatedMinor: Long,
    val remainingAfterMinor: Long,
    val resultingPaymentStatus: String
)

data class PaymentAllocationPlan(
    val totalPaymentMinor: Long,
    val totalAllocatedMinor: Long,
    val unallocatedCreditMinor: Long,
    val allocations: List<PlannedInvoiceAllocation>
)

/**
 * Pure payment allocation engine supporting partial payments and multi-invoice splitting.
 */
object PaymentAllocator {

    /**
     * Auto-allocates a single payment across open invoices ordered by earliest due date first (FIFO).
     */
    fun allocateOldestFirst(
        paymentAmountMinor: Long,
        openInvoices: List<OpenInvoiceCandidate>
    ): PaymentAllocationPlan {
        require(paymentAmountMinor > 0L) { "Payment amount must be greater than zero." }
        var remaining = paymentAmountMinor
        val sorted = openInvoices
            .filter { it.balanceDueMinor > 0L }
            .sortedWith(compareBy<OpenInvoiceCandidate> { it.dueEpochMillis == 0L }.thenBy { it.dueEpochMillis }.thenBy { it.invoiceNumber })

        val planned = mutableListOf<PlannedInvoiceAllocation>()
        for (inv in sorted) {
            if (remaining <= 0L) break
            val apply = minOf(remaining, inv.balanceDueMinor)
            val after = inv.balanceDueMinor - apply
            planned += PlannedInvoiceAllocation(
                invoiceId = inv.invoiceId,
                deliveryId = inv.deliveryId,
                invoiceNumber = inv.invoiceNumber,
                allocatedMinor = apply,
                remainingAfterMinor = after,
                resultingPaymentStatus = if (after == 0L) "PAID" else "PARTIAL"
            )
            remaining -= apply
        }

        val totalAllocated = planned.sumOf { it.allocatedMinor }
        return PaymentAllocationPlan(
            totalPaymentMinor = paymentAmountMinor,
            totalAllocatedMinor = totalAllocated,
            unallocatedCreditMinor = (paymentAmountMinor - totalAllocated).coerceAtLeast(0L),
            allocations = planned
        )
    }

    /**
     * Validates and builds an allocation plan from explicit per-invoice amounts selected by staff.
     */
    fun allocateExplicit(
        paymentAmountMinor: Long,
        openInvoices: List<OpenInvoiceCandidate>,
        requestedByInvoiceId: Map<String, Long>
    ): PaymentAllocationPlan {
        require(paymentAmountMinor > 0L) { "Payment amount must be greater than zero." }
        val byId = openInvoices.associateBy { it.invoiceId }
        val planned = mutableListOf<PlannedInvoiceAllocation>()
        var sumAllocated = 0L

        for ((invId, reqAmt) in requestedByInvoiceId) {
            if (reqAmt <= 0L) continue
            val inv = byId[invId] ?: throw IllegalArgumentException("Invoice $invId is not open for allocation.")
            require(reqAmt <= inv.balanceDueMinor) {
                "Allocation for ${inv.invoiceNumber} exceeds remaining balance (${inv.balanceDueMinor} minor units)."
            }
            sumAllocated += reqAmt
            val after = inv.balanceDueMinor - reqAmt
            planned += PlannedInvoiceAllocation(
                invoiceId = inv.invoiceId,
                deliveryId = inv.deliveryId,
                invoiceNumber = inv.invoiceNumber,
                allocatedMinor = reqAmt,
                remainingAfterMinor = after,
                resultingPaymentStatus = if (after == 0L) "PAID" else "PARTIAL"
            )
        }

        require(sumAllocated <= paymentAmountMinor) {
            "Total allocated amount ($sumAllocated) exceeds payment amount ($paymentAmountMinor)."
        }

        return PaymentAllocationPlan(
            totalPaymentMinor = paymentAmountMinor,
            totalAllocatedMinor = sumAllocated,
            unallocatedCreditMinor = (paymentAmountMinor - sumAllocated).coerceAtLeast(0L),
            allocations = planned
        )
    }
}
