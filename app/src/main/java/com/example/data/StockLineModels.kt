package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class MemberRole {
    OWNER, ADMIN, USER;
    companion object {
        fun fromRaw(raw: String?): MemberRole =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: USER
    }
}

enum class MemberStatus {
    ACTIVE, DEACTIVATED;
    companion object {
        fun fromRaw(raw: String?): MemberStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DEACTIVATED
    }
}

enum class PaymentMethod(val label: String) {
    CASH("Cash"),
    BANK_TRANSFER("Bank Transfer"),
    CHECK("Check"),
    MOBILE_MONEY("Mobile Money"),
    CARD("Card");

    companion object {
        fun fromRaw(raw: String?): PaymentMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CASH
    }
}

enum class ReturnReasonType(val label: String) {
    DAMAGED("Damaged Goods"),
    EXPIRED("Expired Goods"),
    WRONG_ITEM("Wrong Item Delivered"),
    CUSTOMER_RETURN("Customer Return");

    companion object {
        fun fromRaw(raw: String?): ReturnReasonType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOMER_RETURN
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val activeBusinessId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BusinessLink(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val businessName: String = "",
    val role: String = MemberRole.USER.name,
    val currencyCode: String = "",
    val status: String = MemberStatus.ACTIVE.name,
    val demoWorkspace: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedRole(): MemberRole = MemberRole.fromRaw(role)
    fun active(): Boolean = MemberStatus.fromRaw(status) == MemberStatus.ACTIVE
}

@Keep
@IgnoreExtraProperties
data class InviteLookup(
    @DocumentId val code: String = "",
    val businessId: String = "",
    val businessName: String = "",
    val role: String = MemberRole.USER.name,
    val active: Boolean = true,
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Business(
    @DocumentId val id: String = "",
    val name: String = "",
    val ownerUid: String = "",
    val ownerEmail: String = "",
    val country: String = "",
    val currencyCode: String = "",
    val currencySymbol: String = "",
    val address: String = "",
    val phone: String = "",
    val email: String = "",
    val taxRegistrationNumber: String = "",
    val taxEnabled: Boolean = false,
    val taxName: String = "Tax",
    val taxRateBps: Long = 0L,
    val customTaxRateBps: Long = 0L,
    val taxInclusive: Boolean = false,
    val invoicePrefix: String = "INV",
    val deliveryPrefix: String = "DN",
    val creditNotePrefix: String = "CN",
    val poPrefix: String = "PO",
    val nextInvoiceSeq: Long = 1L,
    val nextDeliverySeq: Long = 1L,
    val nextCreditNoteSeq: Long = 1L,
    val nextPoSeq: Long = 1L,
    val dateFormat: String = "yyyy-MM-dd",
    val timeZone: String = "UTC",
    val language: String = "en",
    val defaultUnit: String = "case",
    val invoiceFooter: String = "Thank you for your business.",
    val status: String = "ACTIVE",
    val demoWorkspace: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BusinessMember(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val role: String = MemberRole.USER.name,
    val status: String = MemberStatus.ACTIVE.name,
    val createdByUid: String = "",
    val inviteCode: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedRole(): MemberRole = MemberRole.fromRaw(role)
    fun active(): Boolean = MemberStatus.fromRaw(status) == MemberStatus.ACTIVE
}

@Keep
@IgnoreExtraProperties
data class Product(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val sku: String = "",
    val barcode: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "",
    val unit: String = "case",
    val packUnit: String = "",
    val unitsPerPack: Long = 0L,
    val purchaseCostMinor: Long = 0L,
    val sellingPriceMinor: Long = 0L,
    val minStockLevel: Long = 10L,
    val currentStock: Long = 0L,
    val lastMovementId: String = "",
    val taxCategory: String = "STANDARD",
    val customTaxRateBps: Long = 0L,
    val taxExempt: Boolean = false,
    val imageUrl: String = "",
    val archived: Boolean = false,
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun hasPackUnit(): Boolean =
        packUnit.trim().isNotEmpty() &&
            packUnit.trim().length <= 30 &&
            unitsPerPack in 2L..10_000L

    fun toMap(): Map<String, Any> = mapOf(
        "businessId" to businessId,
        "sku" to sku,
        "barcode" to barcode,
        "name" to name,
        "description" to description,
        "category" to category,
        "unit" to unit,
        "packUnit" to packUnit,
        "unitsPerPack" to unitsPerPack,
        "purchaseCostMinor" to purchaseCostMinor,
        "sellingPriceMinor" to sellingPriceMinor,
        "minStockLevel" to minStockLevel,
        "currentStock" to currentStock,
        "lastMovementId" to lastMovementId,
        "taxCategory" to taxCategory,
        "customTaxRateBps" to customTaxRateBps,
        "taxExempt" to taxExempt,
        "imageUrl" to imageUrl,
        "archived" to archived,
        "createdByUid" to createdByUid
    )

    fun parsedTaxCategory(): com.example.domain.TaxCategory {
        val raw = com.example.domain.TaxCategory.fromRaw(taxCategory)
        return if (taxExempt && raw == com.example.domain.TaxCategory.STANDARD) {
            com.example.domain.TaxCategory.EXEMPT
        } else {
            raw
        }
    }

    companion object {
        fun fromMap(id: String = "", map: Map<String, Any?>): Product {
            val rawPackUnit = (map["packUnit"] as? String)?.trim().orEmpty().take(30)
            val rawUnitsPerPack = (map["unitsPerPack"] as? Number)?.toLong() ?: 0L
            val validPack = rawPackUnit.isNotEmpty() && rawUnitsPerPack in 2L..10_000L
            return Product(
                id = id.ifBlank { (map["id"] as? String).orEmpty() },
                businessId = (map["businessId"] as? String).orEmpty(),
                sku = (map["sku"] as? String).orEmpty(),
                barcode = (map["barcode"] as? String).orEmpty(),
                name = (map["name"] as? String).orEmpty(),
                description = (map["description"] as? String).orEmpty(),
                category = (map["category"] as? String).orEmpty(),
                unit = (map["unit"] as? String)?.takeIf { it.isNotBlank() } ?: "case",
                packUnit = if (validPack) rawPackUnit else "",
                unitsPerPack = if (validPack) rawUnitsPerPack else 0L,
                purchaseCostMinor = (map["purchaseCostMinor"] as? Number)?.toLong() ?: 0L,
                sellingPriceMinor = (map["sellingPriceMinor"] as? Number)?.toLong() ?: 0L,
                minStockLevel = (map["minStockLevel"] as? Number)?.toLong() ?: 10L,
                currentStock = (map["currentStock"] as? Number)?.toLong() ?: 0L,
                lastMovementId = (map["lastMovementId"] as? String).orEmpty(),
                taxCategory = (map["taxCategory"] as? String)?.takeIf { it.isNotBlank() } ?: "STANDARD",
                customTaxRateBps = (map["customTaxRateBps"] as? Number)?.toLong() ?: 0L,
                taxExempt = (map["taxExempt"] as? Boolean) ?: false,
                imageUrl = (map["imageUrl"] as? String).orEmpty(),
                archived = (map["archived"] as? Boolean) ?: false,
                createdByUid = (map["createdByUid"] as? String).orEmpty()
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class Batch(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val productId: String = "",
    val productName: String = "",
    val batchNumber: String = "",
    val manufacturingEpochMillis: Long = 0L,
    val expiryEpochMillis: Long = 0L,
    val receivedQty: Long = 0L,
    val remainingQty: Long = 0L,
    val unitCostMinor: Long = 0L,
    val supplierId: String = "",
    val purchaseOrderId: String = "",
    val status: String = "ACTIVE",
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StockMovement(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val productId: String = "",
    val productName: String = "",
    val batchId: String = "",
    val batchNumber: String = "",
    val movementType: String = "RECEIVE",
    val quantityDelta: Long = 0L,
    val balanceAfter: Long = 0L,
    val unitCostMinor: Long = 0L,
    val referenceType: String = "",
    val referenceId: String = "",
    val reason: String = "",
    val actorUid: String = "",
    val actorName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Customer(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val name: String = "",
    val contactPerson: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val creditLimitMinor: Long = 0L,
    val outstandingBalanceMinor: Long = 0L,
    val customDiscountBps: Long = 0L,
    val priceTier: String = "STANDARD",
    val paymentTermsDays: Long = 15L,
    val archived: Boolean = false,
    val lastActivityEpochMillis: Long = 0L,
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DeliveryLineItem(
    val productId: String = "",
    val productName: String = "",
    val sku: String = "",
    val unit: String = "unit",
    val batchId: String = "",
    val batchNumber: String = "",
    val expiryEpochMillis: Long = 0L,
    val quantity: Long = 0L,
    val unitCostMinor: Long = 0L,
    val unitPriceMinor: Long = 0L,
    val discountBps: Long = 0L,
    val taxCategory: String = "STANDARD",
    val taxRateBps: Long = 0L,
    val taxExempt: Boolean = false,
    val netBeforeTaxMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val lineTotalMinor: Long = 0L
) {
    fun toMap(): Map<String, Any> = mapOf(
        "productId" to productId,
        "productName" to productName,
        "sku" to sku,
        "unit" to unit,
        "batchId" to batchId,
        "batchNumber" to batchNumber,
        "expiryEpochMillis" to expiryEpochMillis,
        "quantity" to quantity,
        "unitCostMinor" to unitCostMinor,
        "unitPriceMinor" to unitPriceMinor,
        "discountBps" to discountBps,
        "taxCategory" to taxCategory,
        "taxRateBps" to taxRateBps,
        "taxExempt" to taxExempt,
        "netBeforeTaxMinor" to netBeforeTaxMinor,
        "taxMinor" to taxMinor,
        "lineTotalMinor" to lineTotalMinor
    )
}

@Keep
@IgnoreExtraProperties
data class Delivery(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val deliveryNumber: String = "",
    val invoiceNumber: String = "",
    val invoiceId: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val customerAddress: String = "",
    val deliveryEpochMillis: Long = 0L,
    val dueEpochMillis: Long = 0L,
    val status: String = "DELIVERED",
    val paymentStatus: String = "UNPAID",
    val subtotalMinor: Long = 0L,
    val discountMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val totalMinor: Long = 0L,
    val cogsMinor: Long = 0L,
    val paidAmountMinor: Long = 0L,
    val creditedAmountMinor: Long = 0L,
    val balanceDueMinor: Long = 0L,
    val taxName: String = "Tax",
    val taxRateBps: Long = 0L,
    val taxInclusive: Boolean = false,
    val currencyCode: String = "",
    val notes: String = "",
    val items: List<DeliveryLineItem> = emptyList(),
    val idempotencyKey: String = "",
    val createdByUid: String = "",
    val createdByName: String = "",
    val reversedByUid: String = "",
    val reversalReason: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Invoice(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val invoiceNumber: String = "",
    val deliveryId: String = "",
    val deliveryNumber: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val issueEpochMillis: Long = 0L,
    val dueEpochMillis: Long = 0L,
    val status: String = "ISSUED",
    val paymentStatus: String = "UNPAID",
    val subtotalMinor: Long = 0L,
    val discountMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val totalMinor: Long = 0L,
    val paidAmountMinor: Long = 0L,
    val creditedAmountMinor: Long = 0L,
    val balanceDueMinor: Long = 0L,
    val currencyCode: String = "",
    val taxName: String = "Tax",
    val taxRateBps: Long = 0L,
    val taxInclusive: Boolean = false,
    val items: List<DeliveryLineItem> = emptyList(),
    val createdByUid: String = "",
    val createdByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PaymentAllocation(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val paymentId: String = "",
    val invoiceId: String = "",
    val deliveryId: String = "",
    val invoiceNumber: String = "",
    val customerId: String = "",
    val allocatedMinor: Long = 0L,
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Payment(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val deliveryId: String = "",
    val invoiceNumber: String = "",
    val amountMinor: Long = 0L,
    val unallocatedMinor: Long = 0L,
    val method: String = PaymentMethod.CASH.name,
    val reference: String = "",
    val notes: String = "",
    val paymentEpochMillis: Long = 0L,
    val status: String = "POSTED",
    val idempotencyKey: String = "",
    val recordedByUid: String = "",
    val recordedByName: String = "",
    val reversedByUid: String = "",
    val reversalReason: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Supplier(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val name: String = "",
    val contactPerson: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val totalPurchasedMinor: Long = 0L,
    val totalPaidMinor: Long = 0L,
    val archived: Boolean = false,
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PurchaseOrderLine(
    val productId: String = "",
    val productName: String = "",
    val sku: String = "",
    val quantity: Long = 0L,
    val unitCostMinor: Long = 0L,
    val lineTotalMinor: Long = 0L,
    val batchNumber: String = "",
    val expiryEpochMillis: Long = 0L
) {
    fun toMap(): Map<String, Any> = mapOf(
        "productId" to productId,
        "productName" to productName,
        "sku" to sku,
        "quantity" to quantity,
        "unitCostMinor" to unitCostMinor,
        "lineTotalMinor" to lineTotalMinor,
        "batchNumber" to batchNumber,
        "expiryEpochMillis" to expiryEpochMillis
    )
}

@Keep
@IgnoreExtraProperties
data class PurchaseOrder(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val poNumber: String = "",
    val supplierId: String = "",
    val supplierName: String = "",
    val status: String = "ORDERED",
    val totalCostMinor: Long = 0L,
    val paidMinor: Long = 0L,
    val paymentMethod: String = "",
    val paymentReference: String = "",
    val notes: String = "",
    val items: List<PurchaseOrderLine> = emptyList(),
    val orderEpochMillis: Long = 0L,
    val receivedEpochMillis: Long = 0L,
    val createdByUid: String = "",
    val createdByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ProductReturn(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val deliveryId: String = "",
    val invoiceNumber: String = "",
    val productId: String = "",
    val productName: String = "",
    val batchId: String = "",
    val batchNumber: String = "",
    val quantity: Long = 0L,
    val unitPriceMinor: Long = 0L,
    val totalCreditMinor: Long = 0L,
    val reasonType: String = ReturnReasonType.DAMAGED.name,
    val reasonNotes: String = "",
    val restockStatus: String = "PENDING_APPROVAL",
    val creditNoteId: String = "",
    val createdByUid: String = "",
    val createdByName: String = "",
    val approvedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CreditNote(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val creditNoteNumber: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val deliveryId: String = "",
    val returnId: String = "",
    val amountMinor: Long = 0L,
    val reason: String = "",
    val currencyCode: String = "",
    val issuedByUid: String = "",
    val issuedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val actorUid: String = "",
    val actorName: String = "",
    val actorRole: String = MemberRole.USER.name,
    val action: String = "",
    val entityType: String = "",
    val entityId: String = "",
    val summary: String = "",
    val beforeSummary: String = "",
    val afterSummary: String = "",
    val referenceId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BackupRecord(
    @DocumentId val id: String = "",
    val businessId: String = "",
    val backupType: String = "MANUAL",
    val destination: String = "Manual Encrypted File (Device Storage)",
    val status: String = "VERIFIED",
    val encrypted: Boolean = true,
    val sha256Checksum: String = "",
    val recordCount: Long = 0L,
    val sizeBytes: Long = 0L,
    val notes: String = "",
    val createdByUid: String = "",
    val createdByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
