package com.example.data

import com.example.domain.PackConverter
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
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

class InventoryRepository(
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

    fun observeProducts(businessId: String): Flow<List<Product>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/products"
        emitAll(
            db.collection("businesses").document(businessId).collection("products")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Product::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeBatches(businessId: String): Flow<List<Batch>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/batches"
        emitAll(
            db.collection("businesses").document(businessId).collection("batches")
                .snapshots()
                .map { snap ->
                    snap.toObjects(Batch::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(compareBy<Batch> { it.expiryEpochMillis == 0L }.thenBy { it.expiryEpochMillis })
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeStockMovements(businessId: String): Flow<List<StockMovement>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/stock_movements"
        emitAll(
            db.collection("businesses").document(businessId).collection("stock_movements")
                .snapshots()
                .map { snap ->
                    snap.toObjects(StockMovement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    suspend fun createProduct(
        businessId: String,
        sku: String,
        barcode: String,
        name: String,
        description: String,
        category: String,
        unit: String,
        purchaseCostMinor: Long,
        sellingPriceMinor: Long,
        minStockLevel: Long,
        taxExempt: Boolean,
        actorRole: MemberRole,
        taxCategory: String = if (taxExempt) "EXEMPT" else "STANDARD",
        customTaxRateBps: Long = 0L,
        packUnit: String = "",
        unitsPerPack: Long = 0L
    ): Result<String> {
        val ref = db.collection("businesses").document(businessId).collection("products").document()
        return try {
            val uid = requireUserId()
            require(sku.trim().isNotEmpty()) { "SKU is required." }
            require(name.trim().isNotEmpty()) { "Product name is required." }
            require(purchaseCostMinor >= 0L && sellingPriceMinor >= 0L) { "Prices cannot be negative." }
            val cleanPackUnit = packUnit.trim()
            PackConverter.validatePackConfig(cleanPackUnit, unitsPerPack)
            val resolvedCategory = taxCategory.trim().uppercase().ifBlank { if (taxExempt) "EXEMPT" else "STANDARD" }
            val nowTs = FieldValue.serverTimestamp()
            val payload = mapOf(
                "businessId" to businessId,
                "sku" to sku.trim().uppercase().take(64),
                "barcode" to barcode.trim().take(64),
                "name" to name.trim().take(140),
                "description" to description.trim().take(500),
                "category" to category.trim().ifBlank { "General" }.take(80),
                "unit" to unit.trim().ifBlank { "case" }.take(24),
                "packUnit" to cleanPackUnit,
                "unitsPerPack" to unitsPerPack,
                "purchaseCostMinor" to purchaseCostMinor,
                "sellingPriceMinor" to sellingPriceMinor,
                "minStockLevel" to minStockLevel.coerceAtLeast(0L),
                "currentStock" to 0L, // Stock MUST enter via ledger movements!
                "lastMovementId" to "",
                "taxCategory" to resolvedCategory.take(40),
                "customTaxRateBps" to customTaxRateBps.coerceIn(0L, 10000L),
                "taxExempt" to (resolvedCategory == "EXEMPT" || taxExempt),
                "imageUrl" to "",
                "archived" to false,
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
                    action = "PRODUCT_CREATED",
                    entityType = "PRODUCT",
                    entityId = ref.id,
                    summary = "Created product ${name.trim()} (${sku.trim().uppercase()})"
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

    suspend fun updateProduct(
        businessId: String,
        product: Product,
        sku: String,
        barcode: String,
        name: String,
        description: String,
        category: String,
        unit: String,
        purchaseCostMinor: Long,
        sellingPriceMinor: Long,
        minStockLevel: Long,
        taxExempt: Boolean,
        archived: Boolean,
        actorRole: MemberRole,
        taxCategory: String = if (taxExempt) "EXEMPT" else "STANDARD",
        customTaxRateBps: Long = 0L,
        packUnit: String = product.packUnit,
        unitsPerPack: Long = product.unitsPerPack
    ): Result<Unit> {
        val ref = db.collection("businesses").document(businessId).collection("products").document(product.id)
        return try {
            val uid = requireUserId()
            require(sku.trim().isNotEmpty() && name.trim().isNotEmpty()) { "SKU and Name are required." }
            val cleanPackUnit = packUnit.trim()
            PackConverter.validatePackConfig(cleanPackUnit, unitsPerPack)
            val resolvedCategory = taxCategory.trim().uppercase().ifBlank { if (taxExempt) "EXEMPT" else "STANDARD" }
            val nowTs = FieldValue.serverTimestamp()
            val updates = mapOf(
                "sku" to sku.trim().uppercase().take(64),
                "barcode" to barcode.trim().take(64),
                "name" to name.trim().take(140),
                "description" to description.trim().take(500),
                "category" to category.trim().ifBlank { "General" }.take(80),
                "unit" to unit.trim().ifBlank { "case" }.take(24),
                "packUnit" to cleanPackUnit,
                "unitsPerPack" to unitsPerPack,
                "purchaseCostMinor" to purchaseCostMinor.coerceAtLeast(0L),
                "sellingPriceMinor" to sellingPriceMinor.coerceAtLeast(0L),
                "minStockLevel" to minStockLevel.coerceAtLeast(0L),
                "taxCategory" to resolvedCategory.take(40),
                "customTaxRateBps" to customTaxRateBps.coerceIn(0L, 10000L),
                "taxExempt" to (resolvedCategory == "EXEMPT" || taxExempt),
                "archived" to archived,
                "updatedAt" to nowTs
            )
            val auditRef = db.collection("businesses").document(businessId).collection("audit_logs").document()
            val batch = db.batch()
            batch.update(ref, updates)
            batch.set(
                auditRef,
                buildAuditMap(
                    businessId = businessId,
                    uid = uid,
                    role = actorRole,
                    action = if (archived) "PRODUCT_ARCHIVED" else "PRODUCT_UPDATED",
                    entityType = "PRODUCT",
                    entityId = product.id,
                    summary = "Updated product ${name.trim()} (${sku.trim().uppercase()})",
                    beforeSummary = "Price=${product.sellingPriceMinor}, Archived=${product.archived}",
                    afterSummary = "Price=$sellingPriceMinor, Archived=$archived"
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

    /**
     * Atomically receives stock into a new Batch, appends a RECEIVE StockMovement ledger entry,
     * and updates Product.currentStock inside a single Firestore transaction.
     */
    suspend fun receiveStockBatch(
        businessId: String,
        product: Product,
        batchNumber: String,
        quantity: Long,
        unitCostMinor: Long,
        manufacturingEpochMillis: Long,
        expiryEpochMillis: Long,
        supplierId: String = "",
        purchaseOrderId: String = "",
        reason: String = "Stock received",
        actorRole: MemberRole
    ): Result<String> {
        val bizRef = db.collection("businesses").document(businessId)
        val productRef = bizRef.collection("products").document(product.id)
        val batchRef = bizRef.collection("batches").document()
        val movementRef = bizRef.collection("stock_movements").document()
        val auditRef = bizRef.collection("audit_logs").document()
        return try {
            val uid = requireUserId()
            require(quantity > 0L) { "Received quantity must be greater than zero." }
            val cleanBatchNo = batchNumber.trim().ifBlank { "B-${System.currentTimeMillis() % 100000}" }.take(64)

            db.runTransaction { tx ->
                val prodSnap = tx.get(productRef)
                val currentStock = prodSnap.getLong("currentStock") ?: 0L
                val newStock = currentStock + quantity
                val nowTs = FieldValue.serverTimestamp()

                val isAlreadyExpired = expiryEpochMillis > 0L && expiryEpochMillis <= System.currentTimeMillis()
                tx.set(
                    batchRef,
                    mapOf(
                        "businessId" to businessId,
                        "productId" to product.id,
                        "productName" to product.name.take(140),
                        "batchNumber" to cleanBatchNo,
                        "manufacturingEpochMillis" to manufacturingEpochMillis.coerceAtLeast(0L),
                        "expiryEpochMillis" to expiryEpochMillis.coerceAtLeast(0L),
                        "receivedQty" to quantity,
                        "remainingQty" to quantity,
                        "unitCostMinor" to unitCostMinor.coerceAtLeast(0L),
                        "supplierId" to supplierId.take(128),
                        "purchaseOrderId" to purchaseOrderId.take(128),
                        "status" to if (isAlreadyExpired) "EXPIRED" else "ACTIVE",
                        "createdByUid" to uid,
                        "createdAt" to nowTs,
                        "updatedAt" to nowTs
                    )
                )
                tx.set(
                    movementRef,
                    mapOf(
                        "businessId" to businessId,
                        "productId" to product.id,
                        "productName" to product.name.take(140),
                        "batchId" to batchRef.id,
                        "batchNumber" to cleanBatchNo,
                        "movementType" to "RECEIVE",
                        "quantityDelta" to quantity,
                        "balanceAfter" to newStock,
                        "unitCostMinor" to unitCostMinor.coerceAtLeast(0L),
                        "referenceType" to if (purchaseOrderId.isNotBlank()) "PURCHASE_ORDER" else "STOCK_RECEIPT",
                        "referenceId" to purchaseOrderId.ifBlank { batchRef.id },
                        "reason" to reason.trim().ifBlank { "Stock received" }.take(300),
                        "actorUid" to uid,
                        "actorName" to actorName().take(120),
                        "createdAt" to nowTs
                    )
                )
                tx.update(
                    productRef,
                    mapOf("currentStock" to newStock, "lastMovementId" to movementRef.id, "updatedAt" to nowTs)
                )
                tx.set(
                    auditRef,
                    buildAuditMap(
                        businessId = businessId,
                        uid = uid,
                        role = actorRole,
                        action = "STOCK_RECEIVED",
                        entityType = "BATCH",
                        entityId = batchRef.id,
                        summary = "Received +$quantity ${product.unit} of ${product.name} (Batch $cleanBatchNo)",
                        beforeSummary = "Stock=$currentStock",
                        afterSummary = "Stock=$newStock",
                        referenceId = product.id
                    )
                )
            }.await()

            Result.success(batchRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, batchRef.path)
            Result.failure(e)
        }
    }

    /**
     * Atomic batch-specific stock adjustment or expired stock removal with mandatory reason.
     */
    suspend fun adjustBatchStock(
        businessId: String,
        product: Product,
        batch: Batch,
        quantityDelta: Long,
        movementType: String, // "ADJUSTMENT" or "EXPIRED_REMOVAL"
        reason: String,
        actorRole: MemberRole
    ): Result<Unit> {
        val bizRef = db.collection("businesses").document(businessId)
        val productRef = bizRef.collection("products").document(product.id)
        val batchRef = bizRef.collection("batches").document(batch.id)
        val movementRef = bizRef.collection("stock_movements").document()
        val auditRef = bizRef.collection("audit_logs").document()
        return try {
            val uid = requireUserId()
            require(quantityDelta != 0L) { "Adjustment delta cannot be zero." }
            require(reason.trim().length >= 3) { "A mandatory adjustment reason (at least 3 characters) is required." }

            db.runTransaction { tx ->
                val prodSnap = tx.get(productRef)
                val batchSnap = tx.get(batchRef)
                val curProdStock = prodSnap.getLong("currentStock") ?: 0L
                val curBatchRem = batchSnap.getLong("remainingQty") ?: 0L
                val newBatchRem = curBatchRem + quantityDelta
                val newProdStock = curProdStock + quantityDelta
                require(newBatchRem >= 0L && newProdStock >= 0L) {
                    "Adjustment cannot reduce stock below zero."
                }
                val nowTs = FieldValue.serverTimestamp()
                val newBatchStatus = when {
                    movementType == "EXPIRED_REMOVAL" && newBatchRem == 0L -> "EXPIRED"
                    newBatchRem == 0L -> "DEPLETED"
                    else -> batchSnap.getString("status") ?: "ACTIVE"
                }

                tx.update(
                    batchRef,
                    mapOf(
                        "remainingQty" to newBatchRem,
                        "status" to newBatchStatus,
                        "updatedAt" to nowTs
                    )
                )
                tx.update(
                    productRef,
                    mapOf("currentStock" to newProdStock, "lastMovementId" to movementRef.id, "updatedAt" to nowTs)
                )
                tx.set(
                    movementRef,
                    mapOf(
                        "businessId" to businessId,
                        "productId" to product.id,
                        "productName" to product.name.take(140),
                        "batchId" to batch.id,
                        "batchNumber" to batch.batchNumber.take(64),
                        "movementType" to movementType,
                        "quantityDelta" to quantityDelta,
                        "balanceAfter" to newProdStock,
                        "unitCostMinor" to batch.unitCostMinor,
                        "referenceType" to movementType,
                        "referenceId" to batch.id,
                        "reason" to reason.trim().take(300),
                        "actorUid" to uid,
                        "actorName" to actorName().take(120),
                        "createdAt" to nowTs
                    )
                )
                tx.set(
                    auditRef,
                    buildAuditMap(
                        businessId = businessId,
                        uid = uid,
                        role = actorRole,
                        action = movementType,
                        entityType = "BATCH",
                        entityId = batch.id,
                        summary = "$movementType ($quantityDelta) on ${product.name} [${batch.batchNumber}]: ${reason.trim()}",
                        beforeSummary = "Batch=$curBatchRem, Product=$curProdStock",
                        afterSummary = "Batch=$newBatchRem, Product=$newProdStock",
                        referenceId = product.id
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, batchRef.path)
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
