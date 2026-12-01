package com.example.data

import android.util.Log
import com.example.domain.BackupCrypto
import com.example.domain.EncryptedBackupEnvelope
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
import org.json.JSONArray
import org.json.JSONObject

data class BackupExportResult(
    val recordId: String,
    val envelope: EncryptedBackupEnvelope,
    val recordCount: Int
)

class BackupRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google.")

    private fun actorName(): String =
        auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore("@")
            ?: "Owner"

    fun observeBackups(businessId: String): Flow<List<BackupRecord>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/backups"
        emitAll(
            db.collection("businesses").document(businessId).collection("backups")
                .snapshots()
                .map { snap ->
                    snap.toObjects(BackupRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreErr == null && error is CancellationException) throw error
                    val toLog = firestoreErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Builds a JSON snapshot of the business (excluding passwords/secrets),
     * encrypts it with AES-256-GCM using the Owner's passphrase, and records a manual backup log.
     * Note: This creates a manual encrypted file saved via the Android file picker — not an automatic Google Drive sync.
     */
    suspend fun createEncryptedBackup(
        business: Business,
        products: List<Product>,
        batches: List<Batch>,
        movements: List<StockMovement>,
        customers: List<Customer>,
        deliveries: List<Delivery>,
        invoices: List<Invoice> = emptyList(),
        payments: List<Payment>,
        paymentAllocations: List<PaymentAllocation> = emptyList(),
        suppliers: List<Supplier>,
        purchaseOrders: List<PurchaseOrder>,
        returns: List<ProductReturn>,
        creditNotes: List<CreditNote>,
        members: List<BusinessMember>,
        auditLogs: List<AuditLog>,
        passphrase: String,
        backupType: String = "MANUAL",
        destination: String = "Manual Encrypted File (Device Storage)"
    ): Result<BackupExportResult> {
        val bizRef = db.collection("businesses").document(business.id)
        val backupRef = bizRef.collection("backups").document()
        return try {
            val uid = requireUserId()
            val plainJson = buildBusinessSnapshotJson(
                business = business,
                products = products,
                batches = batches,
                movements = movements,
                customers = customers,
                deliveries = deliveries,
                invoices = invoices,
                payments = payments,
                paymentAllocations = paymentAllocations,
                suppliers = suppliers,
                purchaseOrders = purchaseOrders,
                returns = returns,
                creditNotes = creditNotes,
                members = members,
                auditLogs = auditLogs
            )
            val envelope = BackupCrypto.encryptJsonPayload(plainJson, passphrase)
            val totalRecords = 1 + products.size + batches.size + movements.size +
                customers.size + deliveries.size + invoices.size + payments.size +
                paymentAllocations.size + suppliers.size + purchaseOrders.size +
                returns.size + creditNotes.size + members.size + auditLogs.size

            val nowTs = FieldValue.serverTimestamp()
            val batch = db.batch()
            batch.set(
                backupRef,
                mapOf(
                    "businessId" to business.id,
                    "backupType" to backupType,
                    "destination" to destination.take(120),
                    "status" to "COMPLETED",
                    "encrypted" to true,
                    "sha256Checksum" to envelope.sha256Checksum.take(128),
                    "recordCount" to totalRecords.toLong(),
                    "sizeBytes" to envelope.sizeBytes,
                    "notes" to "Manual AES-256-GCM encrypted file export (${products.size} SKUs, ${customers.size} shops, ${deliveries.size} deliveries, ${invoices.size} invoices)".take(400),
                    "createdByUid" to uid,
                    "createdByName" to actorName().take(120),
                    "createdAt" to nowTs
                )
            )
            batch.set(
                bizRef.collection("audit_logs").document(),
                mapOf(
                    "businessId" to business.id,
                    "actorUid" to uid,
                    "actorName" to actorName().take(120),
                    "actorRole" to MemberRole.OWNER.name,
                    "action" to "BACKUP_EXPORTED",
                    "entityType" to "BACKUP",
                    "entityId" to backupRef.id,
                    "summary" to "Exported $backupType manual encrypted backup file ($totalRecords records, SHA-256: ${envelope.sha256Checksum.take(12)}...)",
                    "beforeSummary" to "",
                    "afterSummary" to "Size=${envelope.sizeBytes}B, Destination=${destination.take(80)}",
                    "referenceId" to backupRef.id,
                    "createdAt" to nowTs
                )
            )
            batch.commit().await()

            Result.success(BackupExportResult(backupRef.id, envelope, totalRecords))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, backupRef.path)
            Result.failure(e)
        }
    }

    /**
     * Decrypts and checksum-verifies an AES-256-GCM backup file, records a PRE_RESTORE audit marker
     * (NOTE: this marker is NOT a full copy of existing data), and restores BUSINESS SETTINGS ONLY
     * (name, country, currency, tax settings, contact info, invoice footer).
     *
     * Products, batches, stock movements, customers, invoices, deliveries, payments, returns,
     * credit notes, purchase orders, and member roles are NOT restored on-device because Firestore
     * rules keep ledgers append-only; full multi-collection restore requires the server-side
     * Owner-only Admin SDK Cloud Function (`restoreBusinessBackup`).
     */
    suspend fun verifyAndRestoreSettingsOnly(
        currentBusiness: Business,
        envelopeJson: String,
        passphrase: String
    ): Result<String> {
        val bizRef = db.collection("businesses").document(currentBusiness.id)
        return try {
            val uid = requireUserId()
            val plainJson = BackupCrypto.decryptJsonPayload(envelopeJson, passphrase)
            val root = JSONObject(plainJson)
            val bizJson = root.getJSONObject("business")

            val nowTs = FieldValue.serverTimestamp()
            val preRestoreRef = bizRef.collection("backups").document()
            val checksum = BackupCrypto.sha256Hex(plainJson.toByteArray(Charsets.UTF_8))

            val batch = db.batch()
            batch.set(
                preRestoreRef,
                mapOf(
                    "businessId" to currentBusiness.id,
                    "backupType" to "PRE_RESTORE",
                    "destination" to "Pre-Restore Audit Marker (Not a Data Copy)",
                    "status" to "COMPLETED",
                    "encrypted" to false,
                    "sha256Checksum" to checksum.take(128),
                    "recordCount" to 1L,
                    "sizeBytes" to plainJson.length.toLong(),
                    "notes" to "Audit marker recorded before restoring business settings only (not a copy of prior data)".take(400),
                    "createdByUid" to uid,
                    "createdByName" to actorName().take(120),
                    "createdAt" to nowTs
                )
            )
            batch.update(
                bizRef,
                mapOf(
                    "name" to bizJson.optString("name", currentBusiness.name).ifBlank { currentBusiness.name }.take(120),
                    "country" to bizJson.optString("country", currentBusiness.country).ifBlank { currentBusiness.country }.take(80),
                    "currencyCode" to bizJson.optString("currencyCode", currentBusiness.currencyCode).ifBlank { currentBusiness.currencyCode }.take(6),
                    "currencySymbol" to bizJson.optString("currencySymbol", currentBusiness.currencySymbol).ifBlank { currentBusiness.currencySymbol }.take(8),
                    "address" to bizJson.optString("address", currentBusiness.address).take(300),
                    "phone" to bizJson.optString("phone", currentBusiness.phone).take(40),
                    "taxName" to bizJson.optString("taxName", currentBusiness.taxName).take(40),
                    "taxRateBps" to bizJson.optLong("taxRateBps", currentBusiness.taxRateBps).coerceIn(0L, 10000L),
                    "customTaxRateBps" to bizJson.optLong("customTaxRateBps", currentBusiness.customTaxRateBps).coerceIn(0L, 10000L),
                    "taxEnabled" to bizJson.optBoolean("taxEnabled", currentBusiness.taxEnabled),
                    "taxInclusive" to bizJson.optBoolean("taxInclusive", currentBusiness.taxInclusive),
                    "timeZone" to bizJson.optString("timeZone", currentBusiness.timeZone).ifBlank { currentBusiness.timeZone }.take(64),
                    "invoiceFooter" to bizJson.optString("invoiceFooter", currentBusiness.invoiceFooter).take(300),
                    "updatedAt" to nowTs
                )
            )
            batch.set(
                bizRef.collection("audit_logs").document(),
                mapOf(
                    "businessId" to currentBusiness.id,
                    "actorUid" to uid,
                    "actorName" to actorName().take(120),
                    "actorRole" to MemberRole.OWNER.name,
                    "action" to "SETTINGS_RESTORED_FROM_FILE",
                    "entityType" to "BUSINESS",
                    "entityId" to currentBusiness.id,
                    "summary" to "Restored business settings ONLY from encrypted file (${bizJson.optString("name")}). Products, stock, customers, and transactions were not changed.",
                    "beforeSummary" to "PRE_RESTORE marker ${preRestoreRef.id} (marker only, not a data copy)",
                    "afterSummary" to "File checksum verified; settings updated",
                    "referenceId" to preRestoreRef.id,
                    "createdAt" to nowTs
                )
            )
            batch.commit().await()

            Result.success(
                "Business settings restored from encrypted file (${bizJson.optString("name")}). Products, stock, customers, and transactions were NOT changed. A PRE_RESTORE audit marker was logged."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, bizRef.path)
            Result.failure(e)
        }
    }

    /**
     * Records a local device-only WorkManager scheduled backup result or failure in the backups log.
     */
    suspend fun recordDeviceScheduledBackupResult(
        businessId: String,
        status: String,
        checksum: String,
        recordCount: Long,
        sizeBytes: Long,
        notes: String
    ): Result<Unit> {
        val bizRef = db.collection("businesses").document(businessId)
        val backupRef = bizRef.collection("backups").document()
        return try {
            val uid = requireUserId()
            val nowTs = FieldValue.serverTimestamp()
            backupRef.set(
                mapOf(
                    "businessId" to businessId,
                    "backupType" to "SCHEDULED",
                    "destination" to "On-Device Scheduled File (This Device Only)",
                    "status" to status,
                    "encrypted" to (status != "FAILED"),
                    "sha256Checksum" to checksum.ifBlank { "none" }.take(128),
                    "recordCount" to recordCount.coerceAtLeast(0L),
                    "sizeBytes" to sizeBytes.coerceAtLeast(0L),
                    "notes" to notes.take(400),
                    "createdByUid" to uid,
                    "createdByName" to actorName().take(120),
                    "createdAt" to nowTs
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, backupRef.path)
            Result.failure(e)
        }
    }

    fun buildBusinessSnapshotJson(
        business: Business,
        products: List<Product>,
        batches: List<Batch>,
        movements: List<StockMovement>,
        customers: List<Customer>,
        deliveries: List<Delivery>,
        invoices: List<Invoice> = emptyList(),
        payments: List<Payment>,
        paymentAllocations: List<PaymentAllocation> = emptyList(),
        suppliers: List<Supplier>,
        purchaseOrders: List<PurchaseOrder>,
        returns: List<ProductReturn>,
        creditNotes: List<CreditNote>,
        members: List<BusinessMember>,
        auditLogs: List<AuditLog>
    ): String {
        val root = JSONObject()
        root.put("exportedAtEpochMillis", System.currentTimeMillis())
        root.put("schemaVersion", 2)
        root.put(
            "business",
            JSONObject().apply {
                put("id", business.id)
                put("name", business.name)
                put("country", business.country)
                put("currencyCode", business.currencyCode)
                put("currencySymbol", business.currencySymbol)
                put("address", business.address)
                put("phone", business.phone)
                put("email", business.email)
                put("taxRegistrationNumber", business.taxRegistrationNumber)
                put("taxEnabled", business.taxEnabled)
                put("taxName", business.taxName)
                put("taxRateBps", business.taxRateBps)
                put("customTaxRateBps", business.customTaxRateBps)
                put("taxInclusive", business.taxInclusive)
                put("timeZone", business.timeZone)
                put("invoicePrefix", business.invoicePrefix)
                put("deliveryPrefix", business.deliveryPrefix)
                put("creditNotePrefix", business.creditNotePrefix)
                put("poPrefix", business.poPrefix)
                put("invoiceFooter", business.invoiceFooter)
            }
        )
        root.put("products", JSONArray(products.map { p ->
            JSONObject().apply {
                put("id", p.id); put("sku", p.sku); put("barcode", p.barcode); put("name", p.name)
                put("description", p.description); put("category", p.category); put("unit", p.unit)
                put("packUnit", p.packUnit); put("unitsPerPack", p.unitsPerPack)
                put("purchaseCostMinor", p.purchaseCostMinor); put("sellingPriceMinor", p.sellingPriceMinor)
                put("currentStock", p.currentStock); put("lastMovementId", p.lastMovementId)
                put("minStockLevel", p.minStockLevel); put("taxCategory", p.taxCategory)
                put("customTaxRateBps", p.customTaxRateBps); put("taxExempt", p.taxExempt); put("archived", p.archived)
            }
        }))
        root.put("batches", JSONArray(batches.map { b ->
            JSONObject().apply {
                put("id", b.id); put("productId", b.productId); put("productName", b.productName)
                put("batchNumber", b.batchNumber); put("expiryEpochMillis", b.expiryEpochMillis)
                put("receivedQty", b.receivedQty); put("remainingQty", b.remainingQty)
                put("unitCostMinor", b.unitCostMinor); put("status", b.status)
            }
        }))
        root.put("stockMovements", JSONArray(movements.map { m ->
            JSONObject().apply {
                put("id", m.id); put("productId", m.productId); put("productName", m.productName)
                put("batchId", m.batchId); put("batchNumber", m.batchNumber)
                put("movementType", m.movementType); put("quantityDelta", m.quantityDelta)
                put("balanceAfter", m.balanceAfter); put("reason", m.reason); put("actorUid", m.actorUid)
            }
        }))
        root.put("customers", JSONArray(customers.map { c ->
            JSONObject().apply {
                put("id", c.id); put("name", c.name); put("contactPerson", c.contactPerson); put("phone", c.phone)
                put("email", c.email); put("address", c.address); put("creditLimitMinor", c.creditLimitMinor)
                put("outstandingBalanceMinor", c.outstandingBalanceMinor); put("paymentTermsDays", c.paymentTermsDays)
                put("archived", c.archived)
            }
        }))
        root.put("deliveries", JSONArray(deliveries.map { d ->
            JSONObject().apply {
                put("id", d.id); put("deliveryNumber", d.deliveryNumber); put("invoiceNumber", d.invoiceNumber)
                put("invoiceId", d.invoiceId); put("customerId", d.customerId); put("customerName", d.customerName)
                put("status", d.status); put("paymentStatus", d.paymentStatus); put("totalMinor", d.totalMinor)
                put("paidAmountMinor", d.paidAmountMinor); put("balanceDueMinor", d.balanceDueMinor)
            }
        }))
        root.put("invoices", JSONArray(invoices.map { inv ->
            JSONObject().apply {
                put("id", inv.id); put("invoiceNumber", inv.invoiceNumber); put("deliveryId", inv.deliveryId)
                put("customerId", inv.customerId); put("customerName", inv.customerName); put("status", inv.status)
                put("paymentStatus", inv.paymentStatus); put("totalMinor", inv.totalMinor)
                put("paidAmountMinor", inv.paidAmountMinor); put("balanceDueMinor", inv.balanceDueMinor)
            }
        }))
        root.put("payments", JSONArray(payments.map { p ->
            JSONObject().apply {
                put("id", p.id); put("customerId", p.customerId); put("customerName", p.customerName)
                put("invoiceNumber", p.invoiceNumber); put("amountMinor", p.amountMinor)
                put("unallocatedMinor", p.unallocatedMinor); put("method", p.method); put("status", p.status)
            }
        }))
        root.put("paymentAllocations", JSONArray(paymentAllocations.map { a ->
            JSONObject().apply {
                put("id", a.id); put("paymentId", a.paymentId); put("invoiceId", a.invoiceId)
                put("deliveryId", a.deliveryId); put("invoiceNumber", a.invoiceNumber)
                put("customerId", a.customerId); put("allocatedMinor", a.allocatedMinor)
            }
        }))
        root.put("suppliers", JSONArray(suppliers.map { s ->
            JSONObject().apply {
                put("id", s.id); put("name", s.name); put("phone", s.phone)
                put("totalPurchasedMinor", s.totalPurchasedMinor); put("totalPaidMinor", s.totalPaidMinor)
            }
        }))
        root.put("purchaseOrders", JSONArray(purchaseOrders.map { po ->
            JSONObject().apply {
                put("id", po.id); put("poNumber", po.poNumber); put("supplierId", po.supplierId)
                put("supplierName", po.supplierName); put("status", po.status); put("totalCostMinor", po.totalCostMinor)
            }
        }))
        root.put("returns", JSONArray(returns.map { r ->
            JSONObject().apply {
                put("id", r.id); put("customerId", r.customerId); put("customerName", r.customerName)
                put("productId", r.productId); put("productName", r.productName)
                put("quantity", r.quantity); put("reasonType", r.reasonType); put("restockStatus", r.restockStatus)
            }
        }))
        root.put("creditNotes", JSONArray(creditNotes.map { cn ->
            JSONObject().apply {
                put("id", cn.id); put("creditNoteNumber", cn.creditNoteNumber)
                put("customerId", cn.customerId); put("customerName", cn.customerName)
                put("amountMinor", cn.amountMinor); put("reason", cn.reason)
            }
        }))
        root.put("memberRoles", JSONArray(members.map { m ->
            JSONObject().apply {
                put("userId", m.userId); put("displayName", m.displayName); put("role", m.role); put("status", m.status)
            }
        }))
        root.put("auditLogs", JSONArray(auditLogs.map { a ->
            JSONObject().apply {
                put("id", a.id); put("actorUid", a.actorUid); put("action", a.action); put("summary", a.summary)
            }
        }))
        return root.toString(2)
    }

    /**
     * Populates a clearly identified DEMO WORKSPACE with realistic wholesale distributor data
     * using UAE / AED / 5% VAT defaults (plus EXEMPT and ZERO_RATED items) and ledger-backed movements.
     */
    suspend fun seedDemoWorkspace(
        businessRepository: BusinessRepository,
        inventoryRepository: InventoryRepository,
        operationsRepository: OperationsRepository
    ): Result<String> {
        return try {
            val bizRes = businessRepository.createBusiness(
                name = "Gulf Horizon Distribution (DEMO)",
                country = "United Arab Emirates",
                currencyCode = "AED",
                taxEnabled = true,
                taxName = "VAT",
                taxRateBps = 500L,
                customTaxRateBps = 200L,
                taxInclusive = false,
                timeZone = "Asia/Dubai",
                address = "Warehouse 14, Al Quoz Industrial Area 3, Dubai",
                phone = "+971 4 555 2210",
                demoWorkspace = true
            )
            val bizId = bizRes.getOrElse { return Result.failure(it) }
            val now = System.currentTimeMillis()
            val day = 86_400_000L

            val pWaterId = inventoryRepository.createProduct(
                bizId, "BEV-101", "6291001010112", "Al Ain Spring Water 24x500ml",
                "Purified mineral water wholesale case", "Beverages", "case",
                1450L, 2100L, 25L, false, MemberRole.OWNER, taxCategory = "STANDARD"
            ).getOrThrow()

            val pMilkId = inventoryRepository.createProduct(
                bizId, "DRY-204", "6291002040243", "Oasis UHT Full Cream Milk 12x1L",
                "Shelf-stable whole dairy carton", "Dairy", "case",
                4800L, 6200L, 15L, false, MemberRole.OWNER, taxCategory = "STANDARD"
            ).getOrThrow()

            val pRiceId = inventoryRepository.createProduct(
                bizId, "GRN-309", "6291003090394", "Royal Basmati Rice 20kg Sack",
                "Export-grade fragrant rice (Zero-Rated)", "Dry Goods", "sack",
                8900L, 11200L, 20L, false, MemberRole.OWNER, taxCategory = "ZERO_RATED"
            ).getOrThrow()

            val pCoffeeId = inventoryRepository.createProduct(
                bizId, "BEV-412", "6291004120425", "Barista Arabica Cold Brew 12x250ml",
                "Ready-to-drink chilled coffee pack", "Beverages", "pack",
                3600L, 5100L, 18L, false, MemberRole.OWNER, taxCategory = "STANDARD"
            ).getOrThrow()

            val pOilId = inventoryRepository.createProduct(
                bizId, "PNT-518", "6291005180586", "Pure Canola Cooking Oil 4x5L",
                "Commercial kitchen bulk frying oil", "Pantry", "carton",
                9400L, 11800L, 12L, true, MemberRole.OWNER, taxCategory = "EXEMPT"
            ).getOrThrow()

            val pWater = Product(id = pWaterId, businessId = bizId, sku = "BEV-101", name = "Al Ain Spring Water 24x500ml", unit = "case", purchaseCostMinor = 1450L, sellingPriceMinor = 2100L, taxCategory = "STANDARD")
            val pMilk = Product(id = pMilkId, businessId = bizId, sku = "DRY-204", name = "Oasis UHT Full Cream Milk 12x1L", unit = "case", purchaseCostMinor = 4800L, sellingPriceMinor = 6200L, taxCategory = "STANDARD")
            val pRice = Product(id = pRiceId, businessId = bizId, sku = "GRN-309", name = "Royal Basmati Rice 20kg Sack", unit = "sack", purchaseCostMinor = 8900L, sellingPriceMinor = 11200L, taxCategory = "ZERO_RATED")
            val pCoffee = Product(id = pCoffeeId, businessId = bizId, sku = "BEV-412", name = "Barista Arabica Cold Brew 12x250ml", unit = "pack", purchaseCostMinor = 3600L, sellingPriceMinor = 5100L, taxCategory = "STANDARD")
            val pOil = Product(id = pOilId, businessId = bizId, sku = "PNT-518", name = "Pure Canola Cooking Oil 4x5L", unit = "carton", purchaseCostMinor = 9400L, sellingPriceMinor = 11800L, taxCategory = "EXEMPT", taxExempt = true)

            val bWater1 = inventoryRepository.receiveStockBatch(bizId, pWater, "WTR-26A", 45, 1450L, now - 20 * day, now + 180 * day, reason = "Demo opening stock", actorRole = MemberRole.OWNER).getOrThrow()
            val bMilkUrgent = inventoryRepository.receiveStockBatch(bizId, pMilk, "MLK-EXP5", 10, 4800L, now - 40 * day, now + 5 * day, reason = "Demo short-dated dairy lot", actorRole = MemberRole.OWNER).getOrThrow()
            val bMilkNext = inventoryRepository.receiveStockBatch(bizId, pMilk, "MLK-26B", 24, 4800L, now - 10 * day, now + 26 * day, reason = "Demo fresh dairy lot", actorRole = MemberRole.OWNER).getOrThrow()
            inventoryRepository.receiveStockBatch(bizId, pMilk, "MLK-OLD", 4, 4800L, now - 90 * day, now - 3 * day, reason = "Demo expired lot (FEFO blocked)", actorRole = MemberRole.OWNER).getOrThrow()
            val bRice = inventoryRepository.receiveStockBatch(bizId, pRice, "RCE-26C", 38, 8900L, now - 15 * day, now + 120 * day, reason = "Demo rice harvest lot", actorRole = MemberRole.OWNER).getOrThrow()
            val bCoffee = inventoryRepository.receiveStockBatch(bizId, pCoffee, "COF-12D", 11, 3600L, now - 12 * day, now + 12 * day, reason = "Demo cold brew lot (low stock & 15d alert)", actorRole = MemberRole.OWNER).getOrThrow()
            inventoryRepository.receiveStockBatch(bizId, pOil, "OIL-26E", 8, 9400L, now - 5 * day, now + 240 * day, reason = "Demo cooking oil lot (low stock)", actorRole = MemberRole.OWNER).getOrThrow()

            operationsRepository.createSupplier(
                bizId, "Emirates Beverage Bottlers LLC", "Tariq Al Mansoor", "+971 4 555 0192",
                "orders@emiratesbottlers.ae", "Jebel Ali Industrial Zone, Dubai", MemberRole.OWNER
            ).getOrThrow()
            operationsRepository.createSupplier(
                bizId, "Al Dhafra Dairy & Grains", "Nadia Haddad", "+971 2 442 8801",
                "supply@aldhafradairy.ae", "Mussafah Hub, Abu Dhabi", MemberRole.OWNER
            ).getOrThrow()

            val c1Id = operationsRepository.createCustomer(
                bizId, "Al Barsha Fresh Mart", "Layla Hassan", "+971501002001", "layla@albarshamart.ae",
                "Al Barsha 1, Dubai", 2500000L, 0L, 15L, MemberRole.OWNER
            ).getOrThrow()
            val c2Id = operationsRepository.createCustomer(
                bizId, "Marina Central Hypermarket", "Omar Al Suwaidi", "+971501002002", "purchasing@marinacentral.ae",
                "Dubai Marina Walk, Dubai", 5000000L, 300L, 15L, MemberRole.OWNER
            ).getOrThrow()
            val c3Id = operationsRepository.createCustomer(
                bizId, "DIFC Roastery & Bistro", "Reem Khalid", "+971501002003", "reem@difcroastery.ae",
                "Gate Village 4, DIFC, Dubai", 1500000L, 0L, 7L, MemberRole.OWNER
            ).getOrThrow()

            val demoBiz = Business(
                id = bizId, name = "Gulf Horizon Distribution (DEMO)", country = "United Arab Emirates",
                currencyCode = "AED", currencySymbol = "AED ", taxEnabled = true, taxName = "VAT",
                taxRateBps = 500L, customTaxRateBps = 200L, taxInclusive = false, timeZone = "Asia/Dubai",
                invoicePrefix = "INV", deliveryPrefix = "DN", nextInvoiceSeq = 1L, nextDeliverySeq = 1L
            )
            val allDemoBatches = listOf(
                Batch(id = bWater1, productId = pWaterId, batchNumber = "WTR-26A", expiryEpochMillis = now + 180 * day, remainingQty = 45, unitCostMinor = 1450L, status = "ACTIVE"),
                Batch(id = bMilkUrgent, productId = pMilkId, batchNumber = "MLK-EXP5", expiryEpochMillis = now + 5 * day, remainingQty = 10, unitCostMinor = 4800L, status = "ACTIVE"),
                Batch(id = bMilkNext, productId = pMilkId, batchNumber = "MLK-26B", expiryEpochMillis = now + 26 * day, remainingQty = 24, unitCostMinor = 4800L, status = "ACTIVE"),
                Batch(id = bRice, productId = pRiceId, batchNumber = "RCE-26C", expiryEpochMillis = now + 120 * day, remainingQty = 38, unitCostMinor = 8900L, status = "ACTIVE"),
                Batch(id = bCoffee, productId = pCoffeeId, batchNumber = "COF-12D", expiryEpochMillis = now + 12 * day, remainingQty = 11, unitCostMinor = 3600L, status = "ACTIVE")
            )

            val cust1 = Customer(id = c1Id, businessId = bizId, name = "Al Barsha Fresh Mart", phone = "+971501002001", address = "Al Barsha 1, Dubai", paymentTermsDays = 15L)
            val cust2 = Customer(id = c2Id, businessId = bizId, name = "Marina Central Hypermarket", phone = "+971501002002", address = "Dubai Marina Walk", paymentTermsDays = 15L)
            val cust3 = Customer(id = c3Id, businessId = bizId, name = "DIFC Roastery & Bistro", phone = "+971501002003", address = "Gate Village 4, DIFC", paymentTermsDays = 0L)

            operationsRepository.createAtomicDelivery(
                business = demoBiz,
                customer = cust1,
                cartLines = listOf(
                    DeliveryCartLineInput(pWater, 10, 2100L, 0),
                    DeliveryCartLineInput(pMilk, 5, 6200L, 0)
                ),
                allBatchesSnapshot = allDemoBatches,
                notes = "Morning route delivery — signed by Layla",
                partialDelivery = false,
                idempotencyKey = "demo_del_1_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            ).getOrThrow()

            operationsRepository.createAtomicDelivery(
                business = demoBiz.copy(nextDeliverySeq = 2L, nextInvoiceSeq = 2L),
                customer = cust1,
                cartLines = listOf(
                    DeliveryCartLineInput(pRice, 4, 11200L, 0)
                ),
                allBatchesSnapshot = allDemoBatches,
                notes = "Second delivery for multi-invoice payment testing",
                partialDelivery = false,
                idempotencyKey = "demo_del_2_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            ).getOrThrow()

            operationsRepository.createAtomicDelivery(
                business = demoBiz.copy(nextDeliverySeq = 3L, nextInvoiceSeq = 3L),
                customer = cust2,
                cartLines = listOf(
                    DeliveryCartLineInput(pWater, 15, 2100L, 300)
                ),
                allBatchesSnapshot = allDemoBatches.map {
                    if (it.id == bWater1) it.copy(remainingQty = 35) else it
                },
                notes = "Preferred 3% wholesale tier applied",
                partialDelivery = false,
                idempotencyKey = "demo_del_3_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            ).getOrThrow()

            operationsRepository.createAtomicDelivery(
                business = demoBiz.copy(nextDeliverySeq = 4L, nextInvoiceSeq = 4L),
                customer = cust3,
                cartLines = listOf(
                    DeliveryCartLineInput(pCoffee, 4, 5100L, 0)
                ),
                allBatchesSnapshot = allDemoBatches,
                notes = "COD delivery — follow-up required",
                partialDelivery = false,
                idempotencyKey = "demo_del_4_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            ).getOrThrow()

            Result.success(bizId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("BackupRepository", "Failed to seed demo workspace", e)
            Result.failure(e)
        }
    }
}
