package com.example.data

import com.example.domain.BatchCandidate
import com.example.domain.FefoAllocationResult
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import com.example.domain.PlannedInvoiceAllocation
import com.example.domain.TaxCategory
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

data class DeliveryCartLineInput(
    val product: Product,
    val quantity: Long,
    val unitPriceMinor: Long,
    val discountBps: Int,
    val preferredBatchId: String? = null
)

data class PurchaseOrderLineInput(
    val product: Product,
    val quantity: Long,
    val unitCostMinor: Long,
    val batchNumber: String,
    val expiryEpochMillis: Long
)

class OperationsRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun actorName(): String =
        auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore("@")
            ?: "Staff"

    // --- Real-time Observers ---

    fun observeCustomers(businessId: String): Flow<List<Customer>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/customers"
        emitAll(
            db.collection("businesses").document(businessId).collection("customers")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Customer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeDeliveries(businessId: String): Flow<List<Delivery>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/deliveries"
        emitAll(
            db.collection("businesses").document(businessId).collection("deliveries")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Delivery::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.deliveryEpochMillis }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observePayments(businessId: String): Flow<List<Payment>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/payments"
        emitAll(
            db.collection("businesses").document(businessId).collection("payments")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Payment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.paymentEpochMillis }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeInvoices(businessId: String): Flow<List<Invoice>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/invoices"
        emitAll(
            db.collection("businesses").document(businessId).collection("invoices")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Invoice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.issueEpochMillis }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observePaymentAllocations(businessId: String): Flow<List<PaymentAllocation>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/payment_allocations"
        emitAll(
            db.collection("businesses").document(businessId).collection("payment_allocations")
                .snapshots()
                .map { snap ->
                    snap.toObjects(PaymentAllocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeSuppliers(businessId: String): Flow<List<Supplier>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/suppliers"
        emitAll(
            db.collection("businesses").document(businessId).collection("suppliers")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Supplier::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observePurchaseOrders(businessId: String): Flow<List<PurchaseOrder>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/purchase_orders"
        emitAll(
            db.collection("businesses").document(businessId).collection("purchase_orders")
                .snapshots()
                .map { snap ->
                    snap.toObjects(PurchaseOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.orderEpochMillis }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeReturns(businessId: String): Flow<List<ProductReturn>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/returns"
        emitAll(
            db.collection("businesses").document(businessId).collection("returns")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ProductReturn::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeCreditNotes(businessId: String): Flow<List<CreditNote>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/credit_notes"
        emitAll(
            db.collection("businesses").document(businessId).collection("credit_notes")
                .snapshots()
                .map { snap ->
                    snap.toObjects(CreditNote::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    // --- Shops / Customers ---

    suspend fun createCustomer(
        businessId: String,
        name: String,
        contactPerson: String,
        phone: String,
        email: String,
        address: String,
        creditLimitMinor: Long,
        customDiscountBps: Long,
        paymentTermsDays: Long,
        actorRole: MemberRole
    ): Result<String> {
        val ref = db.collection("businesses").document(businessId).collection("customers").document()
        return try {
            val uid = requireUserId()
            require(name.trim().isNotEmpty()) { "Shop/Customer name is required." }
            val nowTs = FieldValue.serverTimestamp()
            val payload = mapOf(
                "businessId" to businessId,
                "name" to name.trim().take(140),
                "contactPerson" to contactPerson.trim().take(120),
                "phone" to phone.trim().take(40),
                "email" to email.trim().take(200),
                "address" to address.trim().take(300),
                "creditLimitMinor" to creditLimitMinor.coerceAtLeast(0L),
                "outstandingBalanceMinor" to 0L,
                "customDiscountBps" to customDiscountBps.coerceIn(0L, 10000L),
                "priceTier" to if (customDiscountBps > 0L) "PREFERRED" else "STANDARD",
                "paymentTermsDays" to paymentTermsDays.coerceIn(0L, 365L),
                "archived" to false,
                "lastActivityEpochMillis" to System.currentTimeMillis(),
                "createdByUid" to uid,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )
            val auditRef = db.collection("businesses").document(businessId).collection("audit_logs").document()
            val batch = db.batch()
            batch.set(ref, payload)
            batch.set(
                auditRef,
                buildAuditMap(
                    businessId = businessId,
                    uid = uid,
                    role = actorRole,
                    action = "CUSTOMER_CREATED",
                    entityType = "CUSTOMER",
                    entityId = ref.id,
                    summary = "Created shop '${name.trim()}'"
                )
            )
            batch.commit().await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun updateCustomer(
        businessId: String,
        customer: Customer,
        name: String,
        contactPerson: String,
        phone: String,
        email: String,
        address: String,
        creditLimitMinor: Long,
        customDiscountBps: Long,
        paymentTermsDays: Long,
        archived: Boolean,
        actorRole: MemberRole
    ): Result<Unit> {
        val ref = db.collection("businesses").document(businessId).collection("customers").document(customer.id)
        return try {
            val uid = requireUserId()
            require(name.trim().isNotEmpty()) { "Shop/Customer name is required." }
            val nowTs = FieldValue.serverTimestamp()
            val auditRef = db.collection("businesses").document(businessId).collection("audit_logs").document()
            val batch = db.batch()
            batch.update(
                ref,
                mapOf(
                    "name" to name.trim().take(140),
                    "contactPerson" to contactPerson.trim().take(120),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(200),
                    "address" to address.trim().take(300),
                    "creditLimitMinor" to creditLimitMinor.coerceAtLeast(0L),
                    "customDiscountBps" to customDiscountBps.coerceIn(0L, 10000L),
                    "priceTier" to if (customDiscountBps > 0L) "PREFERRED" else "STANDARD",
                    "paymentTermsDays" to paymentTermsDays.coerceIn(0L, 365L),
                    "archived" to archived,
                    "updatedAt" to nowTs
                )
            )
            batch.set(
                auditRef,
                buildAuditMap(
                    businessId = businessId,
                    uid = uid,
                    role = actorRole,
                    action = if (archived) "CUSTOMER_ARCHIVED" else "CUSTOMER_UPDATED",
                    entityType = "CUSTOMER",
                    entityId = customer.id,
                    summary = "Updated shop '${name.trim()}'"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    // --- Atomic FEFO Deliveries ---

    /**
     * Atomically creates a Delivery Note & Invoice:
     * 1. Verifies idempotency key to prevent duplicate stock deductions.
     * 2. Re-reads live batches & product stocks inside transaction.
     * 3. Runs FEFO allocation (strictly blocking expired batches & preventing over-delivery).
     * 4. Deducts batch remainingQty, updates product currentStock, appends DELIVERY stock_movements,
     *    updates customer outstandingBalanceMinor, increments business doc sequences, and appends audit_log.
     */
    suspend fun createAtomicDelivery(
        business: Business,
        customer: Customer,
        cartLines: List<DeliveryCartLineInput>,
        allBatchesSnapshot: List<Batch>,
        notes: String,
        partialDelivery: Boolean,
        idempotencyKey: String,
        actorRole: MemberRole
    ): Result<String> {
        val bizId = business.id
        val bizRef = db.collection("businesses").document(bizId)
        val deliveryRef = bizRef.collection("deliveries").document()
        val invoiceRef = bizRef.collection("invoices").document()
        val idemKey = idempotencyKey.trim().ifBlank { "del_${UUID.randomUUID().toString().replace("-", "").take(16)}" }
        val idemRef = bizRef.collection("idempotency_keys").document(idemKey)
        val customerRef = bizRef.collection("customers").document(customer.id)

        return try {
            val uid = requireUserId()
            require(cartLines.isNotEmpty()) { "Add at least one product to create a delivery." }
            require(cartLines.size <= 50) { "Maximum 50 line items per delivery note." }

            // Collect all relevant product refs and candidate batch refs for transactional reads
            val productIds = cartLines.map { it.product.id }.distinct()
            val productRefs = productIds.associateWith { bizRef.collection("products").document(it) }
            val candidateBatchesByProduct = productIds.associateWith { pid ->
                allBatchesSnapshot.filter { it.productId == pid && it.remainingQty > 0L }
            }
            val batchRefs = candidateBatchesByProduct.values.flatten()
                .distinctBy { it.id }
                .associate { it.id to bizRef.collection("batches").document(it.id) }

            val nowMillis = System.currentTimeMillis()
            val dueMillis = nowMillis + (customer.paymentTermsDays.coerceAtLeast(0L) * 86_400_000L)

            db.runTransaction { tx ->
                // 1. ALL READS FIRST (Firestore transaction requirement)
                val idemSnap = tx.get(idemRef)
                if (idemSnap.exists()) {
                    throw IllegalStateException("Duplicate submission prevented: this delivery was already recorded.")
                }

                val bizSnap = tx.get(bizRef)
                val custSnap = tx.get(customerRef)
                val prodSnaps = productRefs.mapValues { (_, ref) -> tx.get(ref) }
                val batchSnaps = batchRefs.mapValues { (_, ref) -> tx.get(ref) }

                val currentDeliverySeq = bizSnap.getLong("nextDeliverySeq") ?: business.nextDeliverySeq
                val currentInvoiceSeq = bizSnap.getLong("nextInvoiceSeq") ?: business.nextInvoiceSeq
                val deliveryNo = "${business.deliveryPrefix}-${currentDeliverySeq.toString().padStart(4, '0')}"
                val invoiceNo = "${business.invoicePrefix}-${currentInvoiceSeq.toString().padStart(4, '0')}"

                val liveProductStocks = prodSnaps.mapValues { (_, snap) -> snap.getLong("currentStock") ?: 0L }.toMutableMap()
                val liveBatchRemaining = batchSnaps.mapValues { (_, snap) -> snap.getLong("remainingQty") ?: 0L }.toMutableMap()

                // 2. Run FEFO Allocation & Exact BigDecimal Line Totals (FIX 9 per-line tax snapshot)
                val deliveryItems = mutableListOf<DeliveryLineItem>()
                val movementsToWrite = mutableListOf<Pair<DocumentReference, Map<String, Any>>>()
                val lastMovementByProduct = mutableMapOf<String, String>()
                val lineCalcs = mutableListOf<com.example.domain.LineCalculation>()
                var totalCogsMinor = 0L

                val taxEnabled = business.taxEnabled
                val taxRateBps = business.taxRateBps.toInt()
                val bizCustomTaxRateBps = business.customTaxRateBps.toInt()
                val taxInclusive = business.taxInclusive
                val nowTs = FieldValue.serverTimestamp()

                for (line in cartLines) {
                    require(line.quantity > 0L) { "Quantity for ${line.product.name} must be positive." }
                    val productBatches = candidateBatchesByProduct[line.product.id].orEmpty().map { b ->
                        BatchCandidate(
                            batchId = b.id,
                            batchNumber = b.batchNumber,
                            expiryEpochMillis = b.expiryEpochMillis,
                            remainingQty = liveBatchRemaining[b.id] ?: 0L,
                            unitCostMinor = b.unitCostMinor,
                            status = batchSnaps[b.id]?.getString("status") ?: b.status
                        )
                    }

                    val preferred = if (actorRole == MemberRole.OWNER || actorRole == MemberRole.ADMIN) {
                        line.preferredBatchId
                    } else {
                        null // Standard USER always uses strict automatic FEFO
                    }

                    val alloc = FefoAllocator.allocate(
                        batches = productBatches,
                        requestedQty = line.quantity,
                        nowEpochMillis = nowMillis,
                        preferredBatchId = preferred
                    )

                    when (alloc) {
                        is FefoAllocationResult.InsufficientStock -> {
                            val expiredNote = if (alloc.expiredSkippedQty > 0L) {
                                " (${alloc.expiredSkippedQty} expired units blocked from allocation)"
                            } else ""
                            throw IllegalStateException(
                                "Insufficient sellable stock for ${line.product.name}: requested ${alloc.requestedQty}, available ${alloc.sellableQty}$expiredNote."
                            )
                        }
                        is FefoAllocationResult.Success -> {
                            val prodTaxCategory = line.product.parsedTaxCategory()
                            for (slice in alloc.slices) {
                                val currentBatchQty = liveBatchRemaining[slice.batchId] ?: 0L
                                val newBatchQty = currentBatchQty - slice.quantity
                                require(newBatchQty >= 0L) { "Over-delivery prevented on batch ${slice.batchNumber}." }
                                liveBatchRemaining[slice.batchId] = newBatchQty

                                val currentProdQty = liveProductStocks[line.product.id] ?: 0L
                                val newProdQty = currentProdQty - slice.quantity
                                require(newProdQty >= 0L) { "Over-delivery prevented on product ${line.product.name}." }
                                liveProductStocks[line.product.id] = newProdQty

                                val calc = MoneyMath.calculateLine(
                                    unitPriceMinor = line.unitPriceMinor,
                                    quantity = slice.quantity,
                                    discountBps = line.discountBps,
                                    taxEnabled = taxEnabled,
                                    taxRateBps = taxRateBps,
                                    taxInclusive = taxInclusive,
                                    taxExempt = line.product.taxExempt,
                                    taxCategory = prodTaxCategory,
                                    customTaxRateBps = if (line.product.customTaxRateBps > 0L) line.product.customTaxRateBps.toInt() else bizCustomTaxRateBps
                                )
                                lineCalcs += calc
                                totalCogsMinor += slice.unitCostMinor * slice.quantity

                                deliveryItems += DeliveryLineItem(
                                    productId = line.product.id,
                                    productName = line.product.name,
                                    sku = line.product.sku,
                                    unit = line.product.unit,
                                    batchId = slice.batchId,
                                    batchNumber = slice.batchNumber,
                                    expiryEpochMillis = slice.expiryEpochMillis,
                                    quantity = slice.quantity,
                                    unitCostMinor = slice.unitCostMinor,
                                    unitPriceMinor = line.unitPriceMinor,
                                    discountBps = line.discountBps.toLong(),
                                    taxCategory = calc.appliedTaxCategory,
                                    taxRateBps = calc.appliedTaxRateBps.toLong(),
                                    taxExempt = calc.appliedTaxCategory == TaxCategory.EXEMPT.name,
                                    netBeforeTaxMinor = calc.netBeforeTaxMinor,
                                    taxMinor = calc.taxMinor,
                                    lineTotalMinor = calc.lineTotalMinor
                                )

                                val movRef = bizRef.collection("stock_movements").document()
                                lastMovementByProduct[line.product.id] = movRef.id
                                movementsToWrite += movRef to mapOf(
                                    "businessId" to bizId,
                                    "productId" to line.product.id,
                                    "productName" to line.product.name.take(140),
                                    "batchId" to slice.batchId,
                                    "batchNumber" to slice.batchNumber.take(64),
                                    "movementType" to "DELIVERY",
                                    "quantityDelta" to -slice.quantity,
                                    "balanceAfter" to newProdQty,
                                    "unitCostMinor" to slice.unitCostMinor,
                                    "referenceType" to "DELIVERY",
                                    "referenceId" to deliveryRef.id,
                                    "reason" to "Delivery $deliveryNo to ${customer.name}".take(300),
                                    "actorUid" to uid,
                                    "actorName" to actorName().take(120),
                                    "createdAt" to nowTs
                                )
                            }
                        }
                    }
                }

                val totals = MoneyMath.aggregateLines(lineCalcs)
                val oldBalance = custSnap.getLong("outstandingBalanceMinor") ?: customer.outstandingBalanceMinor
                val newBalance = oldBalance + totals.totalMinor
                val initialPayStatus = if (totals.totalMinor == 0L) "PAID" else "UNPAID"

                // 3. ALL WRITES ATOMICALLY
                tx.set(
                    idemRef,
                    mapOf(
                        "businessId" to bizId,
                        "operation" to "CREATE_DELIVERY",
                        "referenceId" to deliveryRef.id,
                        "actorUid" to uid,
                        "createdAt" to nowTs
                    )
                )

                // Update mutated batches
                for ((batchId, ref) in batchRefs) {
                    val original = batchSnaps[batchId]?.getLong("remainingQty") ?: 0L
                    val updated = liveBatchRemaining[batchId] ?: original
                    if (updated != original) {
                        tx.update(
                            ref,
                            mapOf(
                                "remainingQty" to updated,
                                "status" to if (updated == 0L) "DEPLETED" else "ACTIVE",
                                "updatedAt" to nowTs
                            )
                        )
                    }
                }

                // Append immutable stock movements
                for ((movRef, movMap) in movementsToWrite) {
                    tx.set(movRef, movMap)
                }

                // Update mutated products linked to the newly created stock movement (FIX 3)
                for ((pid, ref) in productRefs) {
                    val updated = liveProductStocks[pid] ?: 0L
                    val lastMovId = lastMovementByProduct[pid] ?: continue
                    tx.update(
                        ref,
                        mapOf(
                            "currentStock" to updated,
                            "lastMovementId" to lastMovId,
                            "updatedAt" to nowTs
                        )
                    )
                }

                // Create delivery note
                tx.set(
                    deliveryRef,
                    mapOf(
                        "businessId" to bizId,
                        "deliveryNumber" to deliveryNo,
                        "invoiceNumber" to invoiceNo,
                        "invoiceId" to invoiceRef.id,
                        "customerId" to customer.id,
                        "customerName" to customer.name.take(140),
                        "customerPhone" to customer.phone.take(40),
                        "customerAddress" to customer.address.take(300),
                        "deliveryEpochMillis" to nowMillis,
                        "dueEpochMillis" to dueMillis,
                        "status" to if (partialDelivery) "PARTIAL" else "DELIVERED",
                        "paymentStatus" to initialPayStatus,
                        "subtotalMinor" to totals.subtotalMinor,
                        "discountMinor" to totals.discountMinor,
                        "taxMinor" to totals.taxMinor,
                        "totalMinor" to totals.totalMinor,
                        "cogsMinor" to totalCogsMinor,
                        "paidAmountMinor" to 0L,
                        "creditedAmountMinor" to 0L,
                        "balanceDueMinor" to totals.totalMinor,
                        "taxName" to business.taxName.take(40),
                        "taxRateBps" to if (taxEnabled) business.taxRateBps else 0L,
                        "taxInclusive" to taxInclusive,
                        "currencyCode" to business.currencyCode.take(6),
                        "notes" to notes.trim().take(500),
                        "items" to deliveryItems.map { it.toMap() },
                        "idempotencyKey" to idemKey,
                        "createdByUid" to uid,
                        "createdByName" to actorName().take(120),
                        "createdAt" to nowTs,
                        "updatedAt" to nowTs
                    )
                )

                // Create separate Invoice record for multi-invoice payment allocation (FIX 6)
                tx.set(
                    invoiceRef,
                    mapOf(
                        "businessId" to bizId,
                        "invoiceNumber" to invoiceNo,
                        "deliveryId" to deliveryRef.id,
                        "deliveryNumber" to deliveryNo,
                        "customerId" to customer.id,
                        "customerName" to customer.name.take(140),
                        "issueEpochMillis" to nowMillis,
                        "dueEpochMillis" to dueMillis,
                        "status" to "OPEN",
                        "paymentStatus" to initialPayStatus,
                        "subtotalMinor" to totals.subtotalMinor,
                        "discountMinor" to totals.discountMinor,
                        "taxMinor" to totals.taxMinor,
                        "totalMinor" to totals.totalMinor,
                        "paidAmountMinor" to 0L,
                        "creditedAmountMinor" to 0L,
                        "balanceDueMinor" to totals.totalMinor,
                        "currencyCode" to business.currencyCode.take(6),
                        "createdByUid" to uid,
                        "createdAt" to nowTs,
                        "updatedAt" to nowTs
                    )
                )

                // Update customer receivable balance
                tx.update(
                    customerRef,
                    mapOf(
                        "outstandingBalanceMinor" to newBalance,
                        "lastActivityEpochMillis" to nowMillis,
                        "updatedAt" to nowTs
                    )
                )

                // Increment sequence counters
                tx.update(
                    bizRef,
                    mapOf(
                        "nextDeliverySeq" to (currentDeliverySeq + 1L),
                        "nextInvoiceSeq" to (currentInvoiceSeq + 1L),
                        "updatedAt" to nowTs
                    )
                )

                // Append audit log
                tx.set(
                    bizRef.collection("audit_logs").document(),
                    buildAuditMap(
                        businessId = bizId,
                        uid = uid,
                        role = actorRole,
                        action = "DELIVERY_CREATED",
                        entityType = "DELIVERY",
                        entityId = deliveryRef.id,
                        summary = "Created $deliveryNo / $invoiceNo for ${customer.name} (${MoneyMath.formatMinor(totals.totalMinor, business.currencySymbol)})",
                        beforeSummary = "CustomerBal=$oldBalance",
                        afterSummary = "CustomerBal=$newBalance, Items=${deliveryItems.size}",
                        referenceId = deliveryNo
                    )
                )
            }.await()

            Result.success(deliveryRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, deliveryRef.path)
            Result.failure(e)
        }
    }

    /**
     * Reverses a delivery (Owner/Admin only) without deleting historical records:
     * marks status = REVERSED, restores batches & product stock via REVERSAL stock movements,
     * and reduces customer balance by unpaid balanceDueMinor.
     */
    suspend fun reverseDelivery(
        businessId: String,
        delivery: Delivery,
        reason: String,
        actorRole: MemberRole
    ): Result<Unit> {
        val bizRef = db.collection("businesses").document(businessId)
        val deliveryRef = bizRef.collection("deliveries").document(delivery.id)
        val invoiceRef = delivery.invoiceId.takeIf { it.isNotBlank() }?.let { bizRef.collection("invoices").document(it) }
        val customerRef = bizRef.collection("customers").document(delivery.customerId)
        return try {
            val uid = requireUserId()
            require(reason.trim().length >= 3) { "Reversal reason is required." }
            require(delivery.status != "REVERSED") { "Delivery is already reversed." }

            val productRefs = delivery.items.map { it.productId }.distinct()
                .associateWith { bizRef.collection("products").document(it) }
            val batchRefs = delivery.items.map { it.batchId }.filter { it.isNotBlank() }.distinct()
                .associateWith { bizRef.collection("batches").document(it) }

            db.runTransaction { tx ->
                val delSnap = tx.get(deliveryRef)
                require(delSnap.getString("status") != "REVERSED") { "Already reversed." }
                val invSnap = invoiceRef?.let { tx.get(it) }
                val custSnap = tx.get(customerRef)
                val prodSnaps = productRefs.mapValues { (_, ref) -> tx.get(ref) }
                val batchSnaps = batchRefs.mapValues { (_, ref) -> tx.get(ref) }

                val prodStocks = prodSnaps.mapValues { (_, s) -> s.getLong("currentStock") ?: 0L }.toMutableMap()
                val batchRems = batchSnaps.mapValues { (_, s) -> s.getLong("remainingQty") ?: 0L }.toMutableMap()
                val lastMovementByProduct = mutableMapOf<String, String>()
                val nowTs = FieldValue.serverTimestamp()

                for (item in delivery.items) {
                    val newProdStock = (prodStocks[item.productId] ?: 0L) + item.quantity
                    prodStocks[item.productId] = newProdStock
                    if (item.batchId.isNotBlank() && batchRems.containsKey(item.batchId)) {
                        batchRems[item.batchId] = (batchRems[item.batchId] ?: 0L) + item.quantity
                    }
                    val movRef = bizRef.collection("stock_movements").document()
                    lastMovementByProduct[item.productId] = movRef.id
                    tx.set(
                        movRef,
                        mapOf(
                            "businessId" to businessId,
                            "productId" to item.productId,
                            "productName" to item.productName.take(140),
                            "batchId" to item.batchId.take(128),
                            "batchNumber" to item.batchNumber.take(64),
                            "movementType" to "REVERSAL",
                            "quantityDelta" to item.quantity,
                            "balanceAfter" to newProdStock,
                            "unitCostMinor" to item.unitCostMinor,
                            "referenceType" to "DELIVERY_REVERSAL",
                            "referenceId" to delivery.id,
                            "reason" to "Reversal of ${delivery.deliveryNumber}: ${reason.trim()}".take(300),
                            "actorUid" to uid,
                            "actorName" to actorName().take(120),
                            "createdAt" to nowTs
                        )
                    )
                }

                for ((pid, ref) in productRefs) {
                    val lastMovId = lastMovementByProduct[pid] ?: continue
                    tx.update(
                        ref,
                        mapOf(
                            "currentStock" to (prodStocks[pid] ?: 0L),
                            "lastMovementId" to lastMovId,
                            "updatedAt" to nowTs
                        )
                    )
                }
                for ((bid, ref) in batchRefs) {
                    val rem = batchRems[bid] ?: 0L
                    tx.update(ref, mapOf("remainingQty" to rem, "status" to if (rem > 0L) "ACTIVE" else "DEPLETED", "updatedAt" to nowTs))
                }

                val currentDue = delSnap.getLong("balanceDueMinor") ?: delivery.balanceDueMinor
                val oldCustBal = custSnap.getLong("outstandingBalanceMinor") ?: 0L
                val newCustBal = (oldCustBal - currentDue).coerceAtLeast(0L)

                tx.update(
                    deliveryRef,
                    mapOf(
                        "status" to "REVERSED",
                        "balanceDueMinor" to 0L,
                        "paymentStatus" to "CREDITED",
                        "reversedByUid" to uid,
                        "reversalReason" to reason.trim().take(300),
                        "updatedAt" to nowTs
                    )
                )
                if (invoiceRef != null && invSnap != null && invSnap.exists()) {
                    tx.update(
                        invoiceRef,
                        mapOf(
                            "status" to "REVERSED",
                            "balanceDueMinor" to 0L,
                            "paymentStatus" to "CREDITED",
                            "updatedAt" to nowTs
                        )
                    )
                }
                tx.update(
                    customerRef,
                    mapOf(
                        "outstandingBalanceMinor" to newCustBal,
                        "lastActivityEpochMillis" to System.currentTimeMillis(),
                        "updatedAt" to nowTs
                    )
                )
                tx.set(
                    bizRef.collection("audit_logs").document(),
                    buildAuditMap(
                        businessId = businessId,
                        uid = uid,
                        role = actorRole,
                        action = "DELIVERY_REVERSED",
                        entityType = "DELIVERY",
                        entityId = delivery.id,
                        summary = "Reversed ${delivery.deliveryNumber}: ${reason.trim()}",
                        beforeSummary = "Due=$currentDue, CustBal=$oldCustBal",
                        afterSummary = "Status=REVERSED, CustBal=$newCustBal",
                        referenceId = delivery.deliveryNumber
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, deliveryRef.path)
            Result.failure(e)
        }
    }

    // --- Atomic Customer Payments (Single & Multi-Invoice Allocation — FIX 6) ---

    suspend fun recordAtomicPayment(
        businessId: String,
        customer: Customer,
        targetDelivery: Delivery?,
        amountMinor: Long,
        method: PaymentMethod,
        reference: String,
        notes: String,
        idempotencyKey: String,
        actorRole: MemberRole
    ): Result<String> {
        val planned = if (targetDelivery != null && targetDelivery.balanceDueMinor > 0L) {
            val allocAmt = minOf(amountMinor, targetDelivery.balanceDueMinor)
            val remAfter = (targetDelivery.balanceDueMinor - allocAmt).coerceAtLeast(0L)
            listOf(
                PlannedInvoiceAllocation(
                    invoiceId = targetDelivery.invoiceId,
                    deliveryId = targetDelivery.id,
                    invoiceNumber = targetDelivery.invoiceNumber,
                    allocatedMinor = allocAmt,
                    remainingAfterMinor = remAfter,
                    resultingPaymentStatus = if (remAfter == 0L) "PAID" else "PARTIAL"
                )
            )
        } else {
            emptyList()
        }
        return recordMultiInvoicePayment(
            businessId = businessId,
            customer = customer,
            plannedAllocations = planned,
            totalAmountMinor = amountMinor,
            method = method,
            reference = reference,
            notes = notes,
            idempotencyKey = idempotencyKey,
            actorRole = actorRole
        )
    }

    /**
     * Atomically records a customer Payment and splits it across 0, 1, or many Invoices/Deliveries
     * via immutable PaymentAllocation documents, updating every Invoice, Delivery, and Customer
     * balance inside one Firestore transaction protected by an idempotency key.
     */
    suspend fun recordMultiInvoicePayment(
        businessId: String,
        customer: Customer,
        plannedAllocations: List<PlannedInvoiceAllocation>,
        totalAmountMinor: Long,
        method: PaymentMethod,
        reference: String,
        notes: String,
        idempotencyKey: String,
        actorRole: MemberRole
    ): Result<String> {
        val bizRef = db.collection("businesses").document(businessId)
        val paymentRef = bizRef.collection("payments").document()
        val customerRef = bizRef.collection("customers").document(customer.id)
        val idemKey = idempotencyKey.trim().ifBlank { "pay_${UUID.randomUUID().toString().replace("-", "").take(16)}" }
        val idemRef = bizRef.collection("idempotency_keys").document(idemKey)

        return try {
            val uid = requireUserId()
            require(totalAmountMinor > 0L) { "Payment amount must be greater than zero." }
            val positivePlans = plannedAllocations.filter { it.allocatedMinor > 0L }
            val plannedSum = positivePlans.sumOf { it.allocatedMinor }
            require(plannedSum <= totalAmountMinor) {
                "Allocated invoice total ($plannedSum) exceeds payment amount ($totalAmountMinor)."
            }
            val nowMillis = System.currentTimeMillis()

            val invoiceRefs = positivePlans.mapNotNull { it.invoiceId.takeIf(String::isNotBlank) }
                .distinct()
                .associateWith { bizRef.collection("invoices").document(it) }
            val deliveryRefs = positivePlans.mapNotNull { it.deliveryId.takeIf(String::isNotBlank) }
                .distinct()
                .associateWith { bizRef.collection("deliveries").document(it) }

            db.runTransaction { tx ->
                // 1. ALL READS FIRST
                if (tx.get(idemRef).exists()) {
                    throw IllegalStateException("Duplicate payment prevented.")
                }
                val custSnap = tx.get(customerRef)
                val invoiceSnaps = invoiceRefs.mapValues { (_, ref) -> tx.get(ref) }
                val deliverySnaps = deliveryRefs.mapValues { (_, ref) -> tx.get(ref) }

                val oldCustBal = custSnap.getLong("outstandingBalanceMinor") ?: customer.outstandingBalanceMinor
                val newCustBal = (oldCustBal - totalAmountMinor).coerceAtLeast(0L)
                val nowTs = FieldValue.serverTimestamp()

                // 2. Compute live bounded allocations so concurrent updates cannot over-allocate an invoice
                var totalAppliedMinor = 0L
                val appliedSummaries = mutableListOf<String>()

                tx.set(
                    idemRef,
                    mapOf(
                        "businessId" to businessId,
                        "operation" to "RECORD_PAYMENT",
                        "referenceId" to paymentRef.id,
                        "actorUid" to uid,
                        "createdAt" to nowTs
                    )
                )

                for (plan in positivePlans) {
                    val invRef = plan.invoiceId.takeIf(String::isNotBlank)?.let { invoiceRefs[it] }
                    val invSnap = plan.invoiceId.takeIf(String::isNotBlank)?.let { invoiceSnaps[it] }
                    val delRef = plan.deliveryId.takeIf(String::isNotBlank)?.let { deliveryRefs[it] }
                    val delSnap = plan.deliveryId.takeIf(String::isNotBlank)?.let { deliverySnaps[it] }

                    val liveDue = when {
                        invSnap != null && invSnap.exists() -> invSnap.getLong("balanceDueMinor") ?: 0L
                        delSnap != null && delSnap.exists() -> delSnap.getLong("balanceDueMinor") ?: 0L
                        else -> 0L
                    }
                    val applied = minOf(plan.allocatedMinor, liveDue)
                    if (applied <= 0L) continue
                    totalAppliedMinor += applied
                    appliedSummaries += "${plan.invoiceNumber}:$applied"

                    if (invRef != null && invSnap != null && invSnap.exists()) {
                        val curPaid = invSnap.getLong("paidAmountMinor") ?: 0L
                        val newPaid = curPaid + applied
                        val newDue = (liveDue - applied).coerceAtLeast(0L)
                        val newPayStatus = when {
                            newDue == 0L -> "PAID"
                            newPaid > 0L -> "PARTIAL"
                            else -> "UNPAID"
                        }
                        tx.update(
                            invRef,
                            mapOf(
                                "paidAmountMinor" to newPaid,
                                "balanceDueMinor" to newDue,
                                "paymentStatus" to newPayStatus,
                                "status" to if (newDue == 0L) "PAID" else "OPEN",
                                "updatedAt" to nowTs
                            )
                        )
                    }

                    if (delRef != null && delSnap != null && delSnap.exists() && delSnap.getString("status") != "REVERSED") {
                        val curPaid = delSnap.getLong("paidAmountMinor") ?: 0L
                        val curDelDue = delSnap.getLong("balanceDueMinor") ?: liveDue
                        val delApplied = minOf(applied, curDelDue)
                        val newPaid = curPaid + delApplied
                        val newDue = (curDelDue - delApplied).coerceAtLeast(0L)
                        val newPayStatus = when {
                            newDue == 0L -> "PAID"
                            newPaid > 0L -> "PARTIAL"
                            else -> "UNPAID"
                        }
                        tx.update(
                            delRef,
                            mapOf(
                                "paidAmountMinor" to newPaid,
                                "balanceDueMinor" to newDue,
                                "paymentStatus" to newPayStatus,
                                "updatedAt" to nowTs
                            )
                        )
                    }

                    // Write immutable PaymentAllocation row
                    tx.set(
                        bizRef.collection("payment_allocations").document(),
                        mapOf(
                            "businessId" to businessId,
                            "paymentId" to paymentRef.id,
                            "invoiceId" to plan.invoiceId.take(128),
                            "deliveryId" to plan.deliveryId.take(128),
                            "invoiceNumber" to plan.invoiceNumber.take(40),
                            "customerId" to customer.id,
                            "allocatedAmountMinor" to applied,
                            "actorUid" to uid,
                            "createdAt" to nowTs
                        )
                    )
                }

                val unallocatedMinor = (totalAmountMinor - totalAppliedMinor).coerceAtLeast(0L)
                val invoiceLabel = when {
                    appliedSummaries.isEmpty() -> "ACCOUNT"
                    appliedSummaries.size == 1 -> positivePlans.first().invoiceNumber
                    else -> "MULTI (${appliedSummaries.size})"
                }
                val primaryDeliveryId = if (positivePlans.size == 1) positivePlans.first().deliveryId else ""

                tx.update(
                    customerRef,
                    mapOf(
                        "outstandingBalanceMinor" to newCustBal,
                        "lastActivityEpochMillis" to nowMillis,
                        "updatedAt" to nowTs
                    )
                )

                tx.set(
                    paymentRef,
                    mapOf(
                        "businessId" to businessId,
                        "customerId" to customer.id,
                        "customerName" to customer.name.take(140),
                        "deliveryId" to primaryDeliveryId.take(128),
                        "invoiceNumber" to invoiceLabel.take(40),
                        "amountMinor" to totalAmountMinor,
                        "unallocatedMinor" to unallocatedMinor,
                        "method" to method.name,
                        "reference" to reference.trim().take(100),
                        "notes" to notes.trim().take(300),
                        "paymentEpochMillis" to nowMillis,
                        "status" to "POSTED",
                        "idempotencyKey" to idemKey,
                        "recordedByUid" to uid,
                        "recordedByName" to actorName().take(120),
                        "createdAt" to nowTs,
                        "updatedAt" to nowTs
                    )
                )

                tx.set(
                    bizRef.collection("audit_logs").document(),
                    buildAuditMap(
                        businessId = businessId,
                        uid = uid,
                        role = actorRole,
                        action = "PAYMENT_RECORDED",
                        entityType = "PAYMENT",
                        entityId = paymentRef.id,
                        summary = "Recorded ${method.label} payment of $totalAmountMinor minor units from ${customer.name} ($invoiceLabel)",
                        beforeSummary = "CustomerBal=$oldCustBal",
                        afterSummary = "CustomerBal=$newCustBal, Alloc=${appliedSummaries.joinToString("; ").ifBlank { "Account" }}, Unalloc=$unallocatedMinor",
                        referenceId = invoiceLabel
                    )
                )
            }.await()

            Result.success(paymentRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, paymentRef.path)
            Result.failure(e)
        }
    }

    // --- Suppliers & Purchase Orders ---

    suspend fun createSupplier(
        businessId: String,
        name: String,
        contactPerson: String,
        phone: String,
        email: String,
        address: String,
        actorRole: MemberRole
    ): Result<String> {
        val ref = db.collection("businesses").document(businessId).collection("suppliers").document()
        return try {
            val uid = requireUserId()
            require(name.trim().isNotEmpty()) { "Supplier name is required." }
            val nowTs = FieldValue.serverTimestamp()
            val batch = db.batch()
            batch.set(
                ref,
                mapOf(
                    "businessId" to businessId,
                    "name" to name.trim().take(140),
                    "contactPerson" to contactPerson.trim().take(120),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(200),
                    "address" to address.trim().take(300),
                    "totalPurchasedMinor" to 0L,
                    "totalPaidMinor" to 0L,
                    "archived" to false,
                    "createdByUid" to uid,
                    "createdAt" to nowTs,
                    "updatedAt" to nowTs
                )
            )
            batch.set(
                db.collection("businesses").document(businessId).collection("audit_logs").document(),
                buildAuditMap(
                    businessId = businessId,
                    uid = uid,
                    role = actorRole,
                    action = "SUPPLIER_CREATED",
                    entityType = "SUPPLIER",
                    entityId = ref.id,
                    summary = "Added supplier '${name.trim()}'"
                )
            )
            batch.commit().await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    /**
     * Atomically creates a Purchase Order and optionally receives goods immediately into Batches + Stock Movements.
     */
    suspend fun createAndReceivePurchaseOrder(
        business: Business,
        supplier: Supplier,
        lines: List<PurchaseOrderLineInput>,
        receiveImmediately: Boolean,
        paidMinor: Long,
        paymentMethod: String,
        paymentReference: String,
        notes: String,
        actorRole: MemberRole
    ): Result<String> {
        val bizId = business.id
        val bizRef = db.collection("businesses").document(bizId)
        val poRef = bizRef.collection("purchase_orders").document()
        val supplierRef = bizRef.collection("suppliers").document(supplier.id)

        return try {
            val uid = requireUserId()
            require(lines.isNotEmpty()) { "Add at least one item to the purchase order." }
            val productRefs = lines.map { it.product.id }.distinct()
                .associateWith { bizRef.collection("products").document(it) }
            val nowMillis = System.currentTimeMillis()

            db.runTransaction { tx ->
                val bizSnap = tx.get(bizRef)
                val supSnap = tx.get(supplierRef)
                val prodSnaps = productRefs.mapValues { (_, ref) -> tx.get(ref) }
                val prodStocks = prodSnaps.mapValues { (_, s) -> s.getLong("currentStock") ?: 0L }.toMutableMap()

                val seq = bizSnap.getLong("nextPoSeq") ?: business.nextPoSeq
                val poNumber = "${business.poPrefix}-${seq.toString().padStart(4, '0')}"
                val nowTs = FieldValue.serverTimestamp()

                val poLines = lines.map { line ->
                    PurchaseOrderLine(
                        productId = line.product.id,
                        productName = line.product.name,
                        sku = line.product.sku,
                        quantity = line.quantity,
                        unitCostMinor = line.unitCostMinor,
                        lineTotalMinor = line.unitCostMinor * line.quantity,
                        batchNumber = line.batchNumber.ifBlank { "PO-$poNumber" },
                        expiryEpochMillis = line.expiryEpochMillis
                    )
                }
                val totalCostMinor = poLines.sumOf { it.lineTotalMinor }

                if (receiveImmediately) {
                    val lastMovementByProduct = mutableMapOf<String, String>()
                    for (line in poLines) {
                        val batchRef = bizRef.collection("batches").document()
                        val movRef = bizRef.collection("stock_movements").document()
                        val newStock = (prodStocks[line.productId] ?: 0L) + line.quantity
                        prodStocks[line.productId] = newStock
                        lastMovementByProduct[line.productId] = movRef.id

                        tx.set(
                            batchRef,
                            mapOf(
                                "businessId" to bizId,
                                "productId" to line.productId,
                                "productName" to line.productName.take(140),
                                "batchNumber" to line.batchNumber.take(64),
                                "manufacturingEpochMillis" to nowMillis,
                                "expiryEpochMillis" to line.expiryEpochMillis.coerceAtLeast(0L),
                                "receivedQty" to line.quantity,
                                "remainingQty" to line.quantity,
                                "unitCostMinor" to line.unitCostMinor,
                                "supplierId" to supplier.id,
                                "purchaseOrderId" to poRef.id,
                                "status" to if (line.expiryEpochMillis in 1..nowMillis) "EXPIRED" else "ACTIVE",
                                "createdByUid" to uid,
                                "createdAt" to nowTs,
                                "updatedAt" to nowTs
                            )
                        )
                        tx.set(
                            movRef,
                            mapOf(
                                "businessId" to bizId,
                                "productId" to line.productId,
                                "productName" to line.productName.take(140),
                                "batchId" to batchRef.id,
                                "batchNumber" to line.batchNumber.take(64),
                                "movementType" to "RECEIVE",
                                "quantityDelta" to line.quantity,
                                "balanceAfter" to newStock,
                                "unitCostMinor" to line.unitCostMinor,
                                "referenceType" to "PURCHASE_ORDER",
                                "referenceId" to poRef.id,
                                "reason" to "Received PO $poNumber from ${supplier.name}".take(300),
                                "actorUid" to uid,
                                "actorName" to actorName().take(120),
                                "createdAt" to nowTs
                            )
                        )
                    }
                    for ((pid, ref) in productRefs) {
                        val lastMovId = lastMovementByProduct[pid] ?: continue
                        tx.update(
                            ref,
                            mapOf(
                                "currentStock" to (prodStocks[pid] ?: 0L),
                                "lastMovementId" to lastMovId,
                                "updatedAt" to nowTs
                            )
                        )
                    }
                }

                tx.set(
                    poRef,
                    mapOf(
                        "businessId" to bizId,
                        "poNumber" to poNumber,
                        "supplierId" to supplier.id,
                        "supplierName" to supplier.name.take(140),
                        "status" to if (receiveImmediately) "RECEIVED" else "ORDERED",
                        "totalCostMinor" to totalCostMinor,
                        "paidMinor" to paidMinor.coerceAtLeast(0L),
                        "paymentMethod" to paymentMethod.take(40),
                        "paymentReference" to paymentReference.take(100),
                        "notes" to notes.trim().take(500),
                        "items" to poLines.map { it.toMap() },
                        "orderEpochMillis" to nowMillis,
                        "receivedEpochMillis" to if (receiveImmediately) nowMillis else 0L,
                        "createdByUid" to uid,
                        "createdByName" to actorName().take(120),
                        "createdAt" to nowTs,
                        "updatedAt" to nowTs
                    )
                )

                val oldPurchased = supSnap.getLong("totalPurchasedMinor") ?: supplier.totalPurchasedMinor
                val oldPaid = supSnap.getLong("totalPaidMinor") ?: supplier.totalPaidMinor
                tx.update(
                    supplierRef,
                    mapOf(
                        "totalPurchasedMinor" to (oldPurchased + totalCostMinor),
                        "totalPaidMinor" to (oldPaid + paidMinor.coerceAtLeast(0L)),
                        "updatedAt" to nowTs
                    )
                )

                tx.update(bizRef, mapOf("nextPoSeq" to (seq + 1L), "updatedAt" to nowTs))
                tx.set(
                    bizRef.collection("audit_logs").document(),
                    buildAuditMap(
                        businessId = bizId,
                        uid = uid,
                        role = actorRole,
                        action = if (receiveImmediately) "PO_RECEIVED" else "PO_CREATED",
                        entityType = "PURCHASE_ORDER",
                        entityId = poRef.id,
                        summary = "${if (receiveImmediately) "Received" else "Created"} $poNumber from ${supplier.name}",
                        referenceId = poNumber
                    )
                )
            }.await()

            Result.success(poRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, poRef.path)
            Result.failure(e)
        }
    }

    // --- Returns & Credit Notes ---

    /**
     * Logs a customer return in PENDING_APPROVAL state so returns NEVER automatically re-enter
     * sellable stock unless explicitly approved by Owner/Admin.
     */
    suspend fun logProductReturn(
        businessId: String,
        customer: Customer,
        delivery: Delivery?,
        product: Product,
        batchId: String,
        batchNumber: String,
        quantity: Long,
        unitPriceMinor: Long,
        reasonType: ReturnReasonType,
        reasonNotes: String,
        actorRole: MemberRole
    ): Result<String> {
        val bizRef = db.collection("businesses").document(businessId)
        val returnRef = bizRef.collection("returns").document()
        return try {
            val uid = requireUserId()
            require(quantity > 0L) { "Return quantity must be positive." }
            val totalCreditMinor = unitPriceMinor * quantity
            val nowTs = FieldValue.serverTimestamp()
            val batch = db.batch()
            batch.set(
                returnRef,
                mapOf(
                    "businessId" to businessId,
                    "customerId" to customer.id,
                    "customerName" to customer.name.take(140),
                    "deliveryId" to (delivery?.id ?: ""),
                    "invoiceNumber" to (delivery?.invoiceNumber ?: ""),
                    "productId" to product.id,
                    "productName" to product.name.take(140),
                    "batchId" to batchId.take(128),
                    "batchNumber" to batchNumber.take(64),
                    "quantity" to quantity,
                    "unitPriceMinor" to unitPriceMinor.coerceAtLeast(0L),
                    "totalCreditMinor" to totalCreditMinor.coerceAtLeast(0L),
                    "reasonType" to reasonType.name,
                    "reasonNotes" to reasonNotes.trim().take(300),
                    "restockStatus" to "PENDING_APPROVAL",
                    "creditNoteId" to "",
                    "createdByUid" to uid,
                    "createdByName" to actorName().take(120),
                    "approvedByUid" to "",
                    "createdAt" to nowTs,
                    "updatedAt" to nowTs
                )
            )
            batch.set(
                bizRef.collection("audit_logs").document(),
                buildAuditMap(
                    businessId = businessId,
                    uid = uid,
                    role = actorRole,
                    action = "RETURN_LOGGED",
                    entityType = "RETURN",
                    entityId = returnRef.id,
                    summary = "Logged return of $quantity ${product.unit} ${product.name} (${reasonType.label}) from ${customer.name} — awaiting approval"
                )
            )
            batch.commit().await()
            Result.success(returnRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, returnRef.path)
            Result.failure(e)
        }
    }

    /**
     * Owner/Admin approves a pending return as either RESTOCKED (if suitable, not damaged/expired) or DISCARDED,
     * issues an immutable CreditNote, and automatically adjusts customer & invoice balances atomically.
     */
    suspend fun processReturnDecision(
        business: Business,
        productReturn: ProductReturn,
        approveRestock: Boolean,
        actorRole: MemberRole
    ): Result<String> {
        val bizId = business.id
        val bizRef = db.collection("businesses").document(bizId)
        val returnRef = bizRef.collection("returns").document(productReturn.id)
        val creditNoteRef = bizRef.collection("credit_notes").document()
        val customerRef = bizRef.collection("customers").document(productReturn.customerId)
        val deliveryRef = productReturn.deliveryId.takeIf { it.isNotBlank() }
            ?.let { bizRef.collection("deliveries").document(it) }
        val productRef = bizRef.collection("products").document(productReturn.productId)
        val batchRef = productReturn.batchId.takeIf { it.isNotBlank() }
            ?.let { bizRef.collection("batches").document(it) }

        return try {
            val uid = requireUserId()
            if (approveRestock && (productReturn.reasonType == ReturnReasonType.EXPIRED.name || productReturn.reasonType == ReturnReasonType.DAMAGED.name)) {
                return Result.failure(IllegalArgumentException("Damaged or expired returns cannot be restocked into sellable inventory."))
            }

            db.runTransaction { tx ->
                val retSnap = tx.get(returnRef)
                require(retSnap.getString("restockStatus") == "PENDING_APPROVAL") {
                    "This return has already been processed."
                }
                val bizSnap = tx.get(bizRef)
                val custSnap = tx.get(customerRef)
                val delSnap = deliveryRef?.let { tx.get(it) }
                val prodSnap = tx.get(productRef)
                val batchSnap = batchRef?.let { tx.get(it) }

                val nowTs = FieldValue.serverTimestamp()
                val cnSeq = bizSnap.getLong("nextCreditNoteSeq") ?: business.nextCreditNoteSeq
                val cnNumber = "${business.creditNotePrefix}-${cnSeq.toString().padStart(4, '0')}"

                val creditAmount = productReturn.totalCreditMinor.coerceAtLeast(1L)
                val oldCustBal = custSnap.getLong("outstandingBalanceMinor") ?: 0L
                val newCustBal = (oldCustBal - creditAmount).coerceAtLeast(0L)

                if (approveRestock) {
                    val curProdStock = prodSnap.getLong("currentStock") ?: 0L
                    val newProdStock = curProdStock + productReturn.quantity
                    val movRef = bizRef.collection("stock_movements").document()
                    tx.set(
                        movRef,
                        mapOf(
                            "businessId" to bizId,
                            "productId" to productReturn.productId,
                            "productName" to productReturn.productName.take(140),
                            "batchId" to productReturn.batchId.take(128),
                            "batchNumber" to productReturn.batchNumber.take(64),
                            "movementType" to "RETURN_RESTOCK",
                            "quantityDelta" to productReturn.quantity,
                            "balanceAfter" to newProdStock,
                            "unitCostMinor" to (prodSnap.getLong("purchaseCostMinor") ?: 0L),
                            "referenceType" to "RETURN",
                            "referenceId" to productReturn.id,
                            "reason" to "Approved restock ($cnNumber): ${productReturn.reasonNotes}".take(300),
                            "actorUid" to uid,
                            "actorName" to actorName().take(120),
                            "createdAt" to nowTs
                        )
                    )
                    tx.update(
                        productRef,
                        mapOf(
                            "currentStock" to newProdStock,
                            "lastMovementId" to movRef.id,
                            "updatedAt" to nowTs
                        )
                    )
                    if (batchRef != null && batchSnap != null && batchSnap.exists()) {
                        val curBatchRem = batchSnap.getLong("remainingQty") ?: 0L
                        tx.update(
                            batchRef,
                            mapOf(
                                "remainingQty" to (curBatchRem + productReturn.quantity),
                                "status" to "ACTIVE",
                                "updatedAt" to nowTs
                            )
                        )
                    }
                }

                // Issue immutable Credit Note
                tx.set(
                    creditNoteRef,
                    mapOf(
                        "businessId" to bizId,
                        "creditNoteNumber" to cnNumber,
                        "customerId" to productReturn.customerId,
                        "customerName" to productReturn.customerName.take(140),
                        "deliveryId" to productReturn.deliveryId,
                        "returnId" to productReturn.id,
                        "amountMinor" to creditAmount,
                        "reason" to "${ReturnReasonType.fromRaw(productReturn.reasonType).label}: ${productReturn.reasonNotes}".take(300),
                        "currencyCode" to business.currencyCode.take(6),
                        "issuedByUid" to uid,
                        "issuedByName" to actorName().take(120),
                        "createdAt" to nowTs
                    )
                )

                // Adjust delivery if linked
                if (deliveryRef != null && delSnap != null && delSnap.exists() && delSnap.getString("status") != "REVERSED") {
                    val curDue = delSnap.getLong("balanceDueMinor") ?: 0L
                    val curCredited = delSnap.getLong("creditedAmountMinor") ?: 0L
                    val applied = minOf(creditAmount, curDue)
                    val newDue = (curDue - applied).coerceAtLeast(0L)
                    tx.update(
                        deliveryRef,
                        mapOf(
                            "creditedAmountMinor" to (curCredited + applied),
                            "balanceDueMinor" to newDue,
                            "paymentStatus" to if (newDue == 0L) "CREDITED" else (delSnap.getString("paymentStatus") ?: "PARTIAL"),
                            "updatedAt" to nowTs
                        )
                    )
                }

                tx.update(
                    customerRef,
                    mapOf(
                        "outstandingBalanceMinor" to newCustBal,
                        "lastActivityEpochMillis" to System.currentTimeMillis(),
                        "updatedAt" to nowTs
                    )
                )
                tx.update(
                    returnRef,
                    mapOf(
                        "restockStatus" to if (approveRestock) "RESTOCKED" else "DISCARDED",
                        "creditNoteId" to creditNoteRef.id,
                        "approvedByUid" to uid,
                        "updatedAt" to nowTs
                    )
                )
                tx.update(bizRef, mapOf("nextCreditNoteSeq" to (cnSeq + 1L), "updatedAt" to nowTs))
                tx.set(
                    bizRef.collection("audit_logs").document(),
                    buildAuditMap(
                        businessId = bizId,
                        uid = uid,
                        role = actorRole,
                        action = if (approveRestock) "RETURN_RESTOCKED" else "RETURN_DISCARDED",
                        entityType = "CREDIT_NOTE",
                        entityId = creditNoteRef.id,
                        summary = "Issued $cnNumber (${MoneyMath.formatMinor(creditAmount, business.currencySymbol)}) & ${if (approveRestock) "restocked" else "discarded"} return",
                        beforeSummary = "CustomerBal=$oldCustBal",
                        afterSummary = "CustomerBal=$newCustBal",
                        referenceId = cnNumber
                    )
                )
            }.await()

            Result.success(creditNoteRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, returnRef.path)
            Result.failure(e)
        }
    }

    private fun buildAuditMap(
        businessId: String,
        uid: String,
        role: MemberRole,
        action: String,
        entityType: String,
        entityId: String,
        summary: String,
        beforeSummary: String = "",
        afterSummary: String = "",
        referenceId: String = ""
    ): Map<String, Any> = mapOf(
        "businessId" to businessId,
        "actorUid" to uid,
        "actorName" to actorName().take(120),
        "actorRole" to role.name,
        "action" to action.take(80),
        "entityType" to entityType.take(60),
        "entityId" to entityId.take(128),
        "summary" to summary.take(400),
        "beforeSummary" to beforeSummary.take(400),
        "afterSummary" to afterSummary.take(400),
        "referenceId" to referenceId.take(128),
        "createdAt" to FieldValue.serverTimestamp()
    )

    private fun logFlowError(error: Throwable, op: OperationType, path: String, expectedUid: String) {
        val firestoreErr = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreErr == null && error is CancellationException) return
        val toLog = firestoreErr ?: (error as? Exception) ?: return
        if (auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(toLog, op, path)
        }
    }
}
