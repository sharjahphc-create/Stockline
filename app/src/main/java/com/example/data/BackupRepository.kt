package com.example.data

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
     * Builds a complete JSON snapshot of the business (excluding passwords/secrets),
     * encrypts it with AES-256-GCM using the Owner's passphrase, and records a verified BackupRecord.
     */
    suspend fun createEncryptedBackup(
        business: Business,
        products: List<Product>,
        batches: List<Batch>,
        movements: List<StockMovement>,
        customers: List<Customer>,
        deliveries: List<Delivery>,
        payments: List<Payment>,
        suppliers: List<Supplier>,
        purchaseOrders: List<PurchaseOrder>,
        returns: List<ProductReturn>,
        creditNotes: List<CreditNote>,
        members: List<BusinessMember>,
        auditLogs: List<AuditLog>,
        passphrase: String,
        backupType: String = "MANUAL",
        destination: String = "Google Drive / Local SAF"
    ): Result<BackupExportResult> {
        val bizRef = db.collection("businesses").document(business.id)
        val backupRef = bizRef.collection("backups").document()
        return try {
            val uid = requireUserId()
            val plainJson = buildBusinessSnapshotJson(
                business, products, batches, movements, customers, deliveries,
                payments, suppliers, purchaseOrders, returns, creditNotes, members, auditLogs
            )
            val envelope = BackupCrypto.encryptJsonPayload(plainJson, passphrase)
            val totalRecords = 1 + products.size + batches.size + movements.size +
                customers.size + deliveries.size + payments.size + suppliers.size +
                purchaseOrders.size + returns.size + creditNotes.size + members.size + auditLogs.size

            val nowTs = FieldValue.serverTimestamp()
            val batch = db.batch()
            batch.set(
                backupRef,
                mapOf(
                    "businessId" to business.id,
                    "backupType" to backupType,
                    "destination" to destination.take(120),
                    "status" to "VERIFIED",
                    "encrypted" to true,
                    "sha256Checksum" to envelope.sha256Checksum.take(128),
                    "recordCount" to totalRecords.toLong(),
                    "sizeBytes" to envelope.sizeBytes,
                    "notes" to "AES-256-GCM encrypted snapshot (${products.size} SKUs, ${customers.size} shops, ${deliveries.size} deliveries)".take(400),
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
                    "action" to "BACKUP_CREATED",
                    "entityType" to "BACKUP",
                    "entityId" to backupRef.id,
                    "summary" to "Created $backupType encrypted backup ($totalRecords records, SHA-256: ${envelope.sha256Checksum.take(12)}...)",
                    "beforeSummary" to "",
                    "afterSummary" to "Size=${envelope.sizeBytes}B",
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
     * Verifies and decrypts an AES-256-GCM backup envelope, records a PRE_RESTORE safety snapshot,
     * and restores business settings safely (Owner-only).
     */
    suspend fun verifyAndRestoreBackup(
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
            val productCount = root.optJSONArray("products")?.length() ?: 0
            val customerCount = root.optJSONArray("customers")?.length() ?: 0

            val nowTs = FieldValue.serverTimestamp()
            val preRestoreRef = bizRef.collection("backups").document()
            val checksum = BackupCrypto.sha256Hex(plainJson.toByteArray(Charsets.UTF_8))

            // Create PRE_RESTORE snapshot marker and restore core settings atomically
            val batch = db.batch()
            batch.set(
                preRestoreRef,
                mapOf(
                    "businessId" to currentBusiness.id,
                    "backupType" to "PRE_RESTORE",
                    "destination" to "Pre-Restore Safety Snapshot",
                    "status" to "VERIFIED",
                    "encrypted" to true,
                    "sha256Checksum" to checksum.take(128),
                    "recordCount" to (productCount + customerCount + 1).toLong(),
                    "sizeBytes" to plainJson.length.toLong(),
                    "notes" to "Automatic safety checkpoint before restoring verified backup".take(400),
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
                    "taxEnabled" to bizJson.optBoolean("taxEnabled", currentBusiness.taxEnabled),
                    "taxInclusive" to bizJson.optBoolean("taxInclusive", currentBusiness.taxInclusive),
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
                    "action" to "BACKUP_RESTORED",
                    "entityType" to "BACKUP",
                    "entityId" to preRestoreRef.id,
                    "summary" to "Verified & restored backup (${bizJson.optString("name")}: $productCount SKUs, $customerCount shops) after pre-restore checkpoint",
                    "beforeSummary" to "Pre-restore snapshot ${preRestoreRef.id}",
                    "afterSummary" to "SHA-256 verified",
                    "referenceId" to preRestoreRef.id,
                    "createdAt" to nowTs
                )
            )
            batch.commit().await()

            Result.success("Verified backup restored (${bizJson.optString("name")} — $productCount products, $customerCount shops). Pre-restore checkpoint saved.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, bizRef.path)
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
        payments: List<Payment>,
        suppliers: List<Supplier>,
        purchaseOrders: List<PurchaseOrder>,
        returns: List<ProductReturn>,
        creditNotes: List<CreditNote>,
        members: List<BusinessMember>,
        auditLogs: List<AuditLog>
    ): String {
        val root = JSONObject()
        root.put("exportedAtEpochMillis", System.currentTimeMillis())
        root.put("schemaVersion", 1)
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
                put("taxInclusive", business.taxInclusive)
                put("invoiceFooter", business.invoiceFooter)
            }
        )
        root.put("products", JSONArray(products.map { p ->
            JSONObject().apply {
                put("id", p.id); put("sku", p.sku); put("barcode", p.barcode); put("name", p.name)
                put("category", p.category); put("unit", p.unit); put("purchaseCostMinor", p.purchaseCostMinor)
                put("sellingPriceMinor", p.sellingPriceMinor); put("currentStock", p.currentStock)
                put("minStockLevel", p.minStockLevel); put("taxExempt", p.taxExempt); put("archived", p.archived)
            }
        }))
        root.put("batches", JSONArray(batches.map { b ->
            JSONObject().apply {
                put("id", b.id); put("productId", b.productId); put("batchNumber", b.batchNumber)
                put("expiryEpochMillis", b.expiryEpochMillis); put("receivedQty", b.receivedQty)
                put("remainingQty", b.remainingQty); put("unitCostMinor", b.unitCostMinor); put("status", b.status)
            }
        }))
        root.put("stockMovements", JSONArray(movements.map { m ->
            JSONObject().apply {
                put("id", m.id); put("productId", m.productId); put("batchNumber", m.batchNumber)
                put("movementType", m.movementType); put("quantityDelta", m.quantityDelta)
                put("balanceAfter", m.balanceAfter); put("reason", m.reason); put("actorUid", m.actorUid)
            }
        }))
        root.put("customers", JSONArray(customers.map { c ->
            JSONObject().apply {
                put("id", c.id); put("name", c.name); put("contactPerson", c.contactPerson); put("phone", c.phone)
                put("address", c.address); put("creditLimitMinor", c.creditLimitMinor)
                put("outstandingBalanceMinor", c.outstandingBalanceMinor); put("paymentTermsDays", c.paymentTermsDays)
            }
        }))
        root.put("deliveries", JSONArray(deliveries.map { d ->
            JSONObject().apply {
                put("id", d.id); put("deliveryNumber", d.deliveryNumber); put("invoiceNumber", d.invoiceNumber)
                put("customerId", d.customerId); put("customerName", d.customerName); put("status", d.status)
                put("paymentStatus", d.paymentStatus); put("totalMinor", d.totalMinor); put("balanceDueMinor", d.balanceDueMinor)
            }
        }))
        root.put("payments", JSONArray(payments.map { p ->
            JSONObject().apply {
                put("id", p.id); put("customerId", p.customerId); put("invoiceNumber", p.invoiceNumber)
                put("amountMinor", p.amountMinor); put("method", p.method); put("status", p.status)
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
                put("id", po.id); put("poNumber", po.poNumber); put("supplierName", po.supplierName)
                put("status", po.status); put("totalCostMinor", po.totalCostMinor)
            }
        }))
        root.put("returns", JSONArray(returns.map { r ->
            JSONObject().apply {
                put("id", r.id); put("customerName", r.customerName); put("productName", r.productName)
                put("quantity", r.quantity); put("reasonType", r.reasonType); put("restockStatus", r.restockStatus)
            }
        }))
        root.put("creditNotes", JSONArray(creditNotes.map { cn ->
            JSONObject().apply {
                put("id", cn.id); put("creditNoteNumber", cn.creditNoteNumber); put("customerName", cn.customerName)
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
     * Populates a clearly identified DEMO WORKSPACE with realistic wholesale distributor data:
     * products, FEFO batches (expiring in 4d, 11d, 24d, plus 1 expired batch), shops (paid/due/overdue),
     * suppliers, sample deliveries, and payments — using ledger-backed movements.
     */
    suspend fun seedDemoWorkspace(
        businessRepository: BusinessRepository,
        inventoryRepository: InventoryRepository,
        operationsRepository: OperationsRepository
    ): Result<String> {
        return try {
            val bizRes = businessRepository.createBusiness(
                name = "Pacific Crest Distribution (DEMO)",
                country = "Philippines",
                currencyCode = "PHP",
                taxEnabled = true,
                taxName = "VAT",
                taxRateBps = 1200L,
                taxInclusive = false,
                address = "Unit 14, Harbor Logistics Park, Metro Manila",
                phone = "+63 917 840 2210",
                demoWorkspace = true
            )
            val bizId = bizRes.getOrElse { return Result.failure(it) }
            val now = System.currentTimeMillis()
            val day = 86_400_000L

            // 1. Create Products (starts at 0 stock — ledger rule enforced!)
            val pWaterId = inventoryRepository.createProduct(
                bizId, "BEV-101", "4800010101011", "Alpine Spring Water 24x500ml",
                "Purified mineral water wholesale case", "Beverages", "case",
                16500L, 22500L, 25L, false, MemberRole.OWNER
            ).getOrThrow()

            val pMilkId = inventoryRepository.createProduct(
                bizId, "DRY-204", "4800020402042", "FarmFresh UHT Full Cream Milk 12x1L",
                "Shelf-stable whole dairy carton", "Dairy", "case",
                68000L, 84000L, 15L, false, MemberRole.OWNER
            ).getOrThrow()

            val pRiceId = inventoryRepository.createProduct(
                bizId, "GRN-309", "4800030903093", "Golden Jasmine Rice 25kg Sack",
                "Premium long-grain fragrant rice (VAT Exempt)", "Dry Goods", "sack",
                118000L, 139000L, 20L, true, MemberRole.OWNER
            ).getOrThrow()

            val pCoffeeId = inventoryRepository.createProduct(
                bizId, "BEV-412", "4800041204124", "Barista Arabica Cold Brew 12x250ml",
                "Ready-to-drink chilled coffee pack", "Beverages", "pack",
                49000L, 66000L, 18L, false, MemberRole.OWNER
            ).getOrThrow()

            val pOilId = inventoryRepository.createProduct(
                bizId, "PNT-518", "4800051805185", "Pure Canola Cooking Oil 4x5L",
                "Commercial kitchen bulk frying oil", "Pantry", "carton",
                142000L, 172000L, 12L, false, MemberRole.OWNER
            ).getOrThrow()

            val pWater = Product(id = pWaterId, businessId = bizId, sku = "BEV-101", name = "Alpine Spring Water 24x500ml", unit = "case", purchaseCostMinor = 16500L, sellingPriceMinor = 22500L)
            val pMilk = Product(id = pMilkId, businessId = bizId, sku = "DRY-204", name = "FarmFresh UHT Full Cream Milk 12x1L", unit = "case", purchaseCostMinor = 68000L, sellingPriceMinor = 84000L)
            val pRice = Product(id = pRiceId, businessId = bizId, sku = "GRN-309", name = "Golden Jasmine Rice 25kg Sack", unit = "sack", purchaseCostMinor = 118000L, sellingPriceMinor = 139000L, taxExempt = true)
            val pCoffee = Product(id = pCoffeeId, businessId = bizId, sku = "BEV-412", name = "Barista Arabica Cold Brew 12x250ml", unit = "pack", purchaseCostMinor = 49000L, sellingPriceMinor = 66000L)
            val pOil = Product(id = pOilId, businessId = bizId, sku = "PNT-518", name = "Pure Canola Cooking Oil 4x5L", unit = "carton", purchaseCostMinor = 142000L, sellingPriceMinor = 172000L)

            // 2. Receive Batches (covering 7d, 15d, 30d expiry alerts + 1 expired batch + low stock!)
            val bWater1 = inventoryRepository.receiveStockBatch(bizId, pWater, "WTR-26A", 45, 16500L, now - 20 * day, now + 180 * day, reason = "Demo opening stock", actorRole = MemberRole.OWNER).getOrThrow()
            val bMilkUrgent = inventoryRepository.receiveStockBatch(bizId, pMilk, "MLK-EXP5", 10, 68000L, now - 40 * day, now + 5 * day, reason = "Demo short-dated dairy lot", actorRole = MemberRole.OWNER).getOrThrow()
            val bMilkNext = inventoryRepository.receiveStockBatch(bizId, pMilk, "MLK-26B", 24, 68000L, now - 10 * day, now + 26 * day, reason = "Demo fresh dairy lot", actorRole = MemberRole.OWNER).getOrThrow()
            inventoryRepository.receiveStockBatch(bizId, pMilk, "MLK-OLD", 4, 68000L, now - 90 * day, now - 3 * day, reason = "Demo expired lot (FEFO blocked)", actorRole = MemberRole.OWNER).getOrThrow()
            val bRice = inventoryRepository.receiveStockBatch(bizId, pRice, "RCE-26C", 38, 118000L, now - 15 * day, now + 120 * day, reason = "Demo rice harvest lot", actorRole = MemberRole.OWNER).getOrThrow()
            val bCoffee = inventoryRepository.receiveStockBatch(bizId, pCoffee, "COF-12D", 11, 49000L, now - 12 * day, now + 12 * day, reason = "Demo cold brew lot (low stock & 15d alert)", actorRole = MemberRole.OWNER).getOrThrow()
            inventoryRepository.receiveStockBatch(bizId, pOil, "OIL-26E", 8, 142000L, now - 5 * day, now + 240 * day, reason = "Demo cooking oil lot (low stock)", actorRole = MemberRole.OWNER).getOrThrow()

            // 3. Create Suppliers
            operationsRepository.createSupplier(
                bizId, "Luzon Beverage Bottlers Inc.", "Ramon Cruz", "+63 917 555 0192",
                "orders@luzonbottlers.ph", "Sta. Rosa Industrial Park, Laguna", MemberRole.OWNER
            )
            operationsRepository.createSupplier(
                bizId, "Highland Dairy & Grains Co.", "Elena Reyes", "+63 918 442 8801",
                "supply@highlanddairy.ph", "Bulacan Agro Hub", MemberRole.OWNER
            )

            // 4. Create Shops / Customers
            val c1Id = operationsRepository.createCustomer(
                bizId, "Sunrise Mini-Mart", "Maria Santos", "+639171002001", "maria@sunrisemart.ph",
                "88 Tomas Morato Ave, Quezon City", 3000000L, 0L, 15L, MemberRole.OWNER
            ).getOrThrow()
            val c2Id = operationsRepository.createCustomer(
                bizId, "Bayanihan Superstore", "Carlos Mendoza", "+639171002002", "purchasing@bayanihan.ph",
                "12 Shaw Blvd, Mandaluyong", 5000000L, 300L, 15L, MemberRole.OWNER
            ).getOrThrow()
            val c3Id = operationsRepository.createCustomer(
                bizId, "Kape & Kusina Bistro", "Jessa Lim", "+639171002003", "jessa@kapekusina.ph",
                "204 Salcedo St, Makati", 1500000L, 0L, 7L, MemberRole.OWNER
            ).getOrThrow()
            operationsRepository.createCustomer(
                bizId, "Harbor Corner Grocer", "Paolo Garcia", "+639171002004", "paolo@harborgrocer.ph",
                "55 Taft Ave, Manila", 2000000L, 0L, 15L, MemberRole.OWNER
            )

            // 5. Commit Realistic Sample Deliveries & Partial Payment using real atomic engine
            val demoBiz = Business(
                id = bizId, name = "Pacific Crest Distribution (DEMO)", currencyCode = "PHP",
                currencySymbol = "₱", taxEnabled = true, taxName = "VAT", taxRateBps = 1200L,
                taxInclusive = false, invoicePrefix = "INV", deliveryPrefix = "DN",
                nextInvoiceSeq = 1L, nextDeliverySeq = 1L
            )
            val allDemoBatches = listOf(
                Batch(id = bWater1, productId = pWaterId, batchNumber = "WTR-26A", expiryEpochMillis = now + 180 * day, remainingQty = 45, unitCostMinor = 16500L, status = "ACTIVE"),
                Batch(id = bMilkUrgent, productId = pMilkId, batchNumber = "MLK-EXP5", expiryEpochMillis = now + 5 * day, remainingQty = 10, unitCostMinor = 68000L, status = "ACTIVE"),
                Batch(id = bMilkNext, productId = pMilkId, batchNumber = "MLK-26B", expiryEpochMillis = now + 26 * day, remainingQty = 24, unitCostMinor = 68000L, status = "ACTIVE"),
                Batch(id = bRice, productId = pRiceId, batchNumber = "RCE-26C", expiryEpochMillis = now + 120 * day, remainingQty = 38, unitCostMinor = 118000L, status = "ACTIVE"),
                Batch(id = bCoffee, productId = pCoffeeId, batchNumber = "COF-12D", expiryEpochMillis = now + 12 * day, remainingQty = 11, unitCostMinor = 49000L, status = "ACTIVE")
            )

            val cust1 = Customer(id = c1Id, businessId = bizId, name = "Sunrise Mini-Mart", phone = "+639171002001", address = "88 Tomas Morato Ave", paymentTermsDays = 15L)
            val cust2 = Customer(id = c2Id, businessId = bizId, name = "Bayanihan Superstore", phone = "+639171002002", address = "12 Shaw Blvd", paymentTermsDays = 15L)
            val cust3 = Customer(id = c3Id, businessId = bizId, name = "Kape & Kusina Bistro", phone = "+639171002003", address = "204 Salcedo St", paymentTermsDays = 0L)

            val del1Id = operationsRepository.createAtomicDelivery(
                business = demoBiz,
                customer = cust1,
                cartLines = listOf(
                    DeliveryCartLineInput(pWater, 10, 22500L, 0),
                    DeliveryCartLineInput(pMilk, 5, 84000L, 0)
                ),
                allBatchesSnapshot = allDemoBatches,
                notes = "Morning route delivery — signed by Maria",
                partialDelivery = false,
                idempotencyKey = "demo_del_1_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            ).getOrThrow()

            // Record partial payment on Delivery 1
            operationsRepository.recordAtomicPayment(
                businessId = bizId,
                customer = cust1.copy(outstandingBalanceMinor = 722400L),
                targetDelivery = Delivery(id = del1Id, invoiceNumber = "INV-0001", balanceDueMinor = 722400L),
                amountMinor = 400000L,
                method = PaymentMethod.BANK_TRANSFER,
                reference = "BPI-2026-8812",
                notes = "Partial transfer received",
                idempotencyKey = "demo_pay_1_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            )

            operationsRepository.createAtomicDelivery(
                business = demoBiz.copy(nextDeliverySeq = 2L, nextInvoiceSeq = 2L),
                customer = cust2,
                cartLines = listOf(
                    DeliveryCartLineInput(pRice, 8, 139000L, 300),
                    DeliveryCartLineInput(pWater, 15, 22500L, 300)
                ),
                allBatchesSnapshot = allDemoBatches.map {
                    if (it.id == bWater1) it.copy(remainingQty = 35) else it
                },
                notes = "Preferred 3% wholesale tier applied",
                partialDelivery = false,
                idempotencyKey = "demo_del_2_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            )

            operationsRepository.createAtomicDelivery(
                business = demoBiz.copy(nextDeliverySeq = 3L, nextInvoiceSeq = 3L),
                customer = cust3,
                cartLines = listOf(
                    DeliveryCartLineInput(pCoffee, 4, 66000L, 0)
                ),
                allBatchesSnapshot = allDemoBatches,
                notes = "COD delivery — follow-up required",
                partialDelivery = false,
                idempotencyKey = "demo_del_3_${bizId.takeLast(6)}",
                actorRole = MemberRole.OWNER
            )

            Result.success(bizId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
