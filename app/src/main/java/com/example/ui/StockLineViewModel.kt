package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AuditLog
import com.example.data.BackupExportResult
import com.example.data.BackupRecord
import com.example.data.BackupRepository
import com.example.data.Batch
import com.example.data.Business
import com.example.data.BusinessLink
import com.example.data.BusinessMember
import com.example.data.BusinessRepository
import com.example.data.CreditNote
import com.example.data.Customer
import com.example.data.Delivery
import com.example.data.DeliveryCartLineInput
import com.example.data.InventoryRepository
import com.example.data.Invoice
import com.example.data.MemberRole
import com.example.data.MemberStatus
import com.example.data.OperationsRepository
import com.example.data.Payment
import com.example.data.PaymentAllocation
import com.example.data.PaymentMethod
import com.example.data.Product
import com.example.data.ProductReturn
import com.example.data.PurchaseOrder
import com.example.data.PurchaseOrderLineInput
import com.example.data.ReturnReasonType
import com.example.data.StockMovement
import com.example.data.Supplier
import com.example.data.UserProfile
import com.example.data.friendlyErrorMessage
import com.example.domain.PlannedInvoiceAllocation
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class WorkspaceData(
    val userProfile: UserProfile? = null,
    val businessLinks: List<BusinessLink> = emptyList(),
    val activeBusiness: Business? = null,
    val selfMember: BusinessMember? = null,
    val members: List<BusinessMember> = emptyList(),
    val products: List<Product> = emptyList(),
    val batches: List<Batch> = emptyList(),
    val stockMovements: List<StockMovement> = emptyList(),
    val customers: List<Customer> = emptyList(),
    val deliveries: List<Delivery> = emptyList(),
    val invoices: List<Invoice> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val paymentAllocations: List<PaymentAllocation> = emptyList(),
    val suppliers: List<Supplier> = emptyList(),
    val purchaseOrders: List<PurchaseOrder> = emptyList(),
    val returns: List<ProductReturn> = emptyList(),
    val creditNotes: List<CreditNote> = emptyList(),
    val auditLogs: List<AuditLog> = emptyList(),
    val backups: List<BackupRecord> = emptyList()
) {
    val currentRole: MemberRole get() = selfMember?.parsedRole() ?: MemberRole.USER
    val isActiveMember: Boolean get() = selfMember?.active() == true
    val isOwner: Boolean get() = isActiveMember && currentRole == MemberRole.OWNER
    val isAdminOrOwner: Boolean get() = isActiveMember && (currentRole == MemberRole.OWNER || currentRole == MemberRole.ADMIN)
}

data class BannerMessage(
    val text: String,
    val isError: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class StockLineViewModel(
    private val businessRepo: BusinessRepository,
    private val inventoryRepo: InventoryRepository,
    private val operationsRepo: OperationsRepository,
    private val backupRepo: BackupRepository,
    val currentUserId: String
) : ViewModel() {

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _banner = MutableStateFlow<BannerMessage?>(null)
    val banner: StateFlow<BannerMessage?> = _banner.asStateFlow()

    private val _lastInviteCode = MutableStateFlow<String?>(null)
    val lastInviteCode: StateFlow<String?> = _lastInviteCode.asStateFlow()

    private val _selectedBusinessIdOverride = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            businessRepo.ensureUserProfile()
        }
    }

    fun clearBanner() {
        _banner.value = null
    }

    fun showMessage(text: String, isError: Boolean = false) {
        _banner.value = BannerMessage(text, isError)
    }

    private fun <T> Flow<T>.safeCatch(fallback: T): Flow<T> = catch { error ->
        val firestoreErr = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreErr == null && error is CancellationException) throw error
        emit(fallback)
    }

    private val userProfileFlow: Flow<UserProfile?> =
        businessRepo.observeUserProfile(currentUserId).safeCatch(null)

    private val businessLinksFlow: Flow<List<BusinessLink>> =
        businessRepo.observeBusinessLinks(currentUserId).safeCatch(emptyList())

    private val activeBusinessIdFlow: Flow<String?> = combine(
        userProfileFlow,
        businessLinksFlow,
        _selectedBusinessIdOverride
    ) { profile, links, overrideId ->
        val candidate = overrideId?.takeIf { it.isNotBlank() }
            ?: profile?.activeBusinessId?.takeIf { it.isNotBlank() }
        if (candidate != null && links.any { it.businessId == candidate }) {
            candidate
        } else {
            links.firstOrNull { it.active() }?.businessId ?: links.firstOrNull()?.businessId
        }
    }

    private val selfMemberFlow: Flow<BusinessMember?> = activeBusinessIdFlow.flatMapLatest { bizId ->
        if (bizId.isNullOrBlank()) flowOf(null)
        else businessRepo.observeSelfMember(bizId, currentUserId).safeCatch(null)
    }

    private val activeBusinessFlow: Flow<Business?> = combine(activeBusinessIdFlow, selfMemberFlow) { bizId, member ->
        Pair(bizId, member)
    }.flatMapLatest { (bizId, member) ->
        if (bizId.isNullOrBlank() || member == null || !member.active()) flowOf(null)
        else businessRepo.observeBusiness(bizId).safeCatch(null)
    }

    private data class CoreOpsBundle(
        val products: List<Product> = emptyList(),
        val batches: List<Batch> = emptyList(),
        val stockMovements: List<StockMovement> = emptyList(),
        val customers: List<Customer> = emptyList(),
        val deliveries: List<Delivery> = emptyList(),
        val invoices: List<Invoice> = emptyList(),
        val payments: List<Payment> = emptyList(),
        val paymentAllocations: List<PaymentAllocation> = emptyList(),
        val returns: List<ProductReturn> = emptyList(),
        val creditNotes: List<CreditNote> = emptyList()
    )

    private val coreOpsFlow: Flow<CoreOpsBundle> = combine(activeBusinessIdFlow, selfMemberFlow) { bizId, member ->
        Pair(bizId, member)
    }.flatMapLatest { (bizId, member) ->
        if (bizId.isNullOrBlank() || member == null || !member.active()) {
            flowOf(CoreOpsBundle())
        } else {
            val invFlow = combine(
                inventoryRepo.observeProducts(bizId).safeCatch(emptyList()),
                inventoryRepo.observeBatches(bizId).safeCatch(emptyList()),
                inventoryRepo.observeStockMovements(bizId).safeCatch(emptyList())
            ) { prods, batches, moves -> Triple(prods, batches, moves) }

            val salesFlow = combine(
                operationsRepo.observeCustomers(bizId).safeCatch(emptyList()),
                operationsRepo.observeDeliveries(bizId).safeCatch(emptyList()),
                operationsRepo.observeInvoices(bizId).safeCatch(emptyList())
            ) { custs, dels, invs -> Triple(custs, dels, invs) }

            val payFlow = combine(
                operationsRepo.observePayments(bizId).safeCatch(emptyList()),
                operationsRepo.observePaymentAllocations(bizId).safeCatch(emptyList())
            ) { pays, allocs -> Pair(pays, allocs) }

            val retFlow = combine(
                operationsRepo.observeReturns(bizId).safeCatch(emptyList()),
                operationsRepo.observeCreditNotes(bizId).safeCatch(emptyList())
            ) { rets, cns -> Pair(rets, cns) }

            combine(invFlow, salesFlow, payFlow, retFlow) { inv, sales, pay, ret ->
                CoreOpsBundle(
                    products = inv.first,
                    batches = inv.second,
                    stockMovements = inv.third,
                    customers = sales.first,
                    deliveries = sales.second,
                    invoices = sales.third,
                    payments = pay.first,
                    paymentAllocations = pay.second,
                    returns = ret.first,
                    creditNotes = ret.second
                )
            }
        }
    }

    private data class PrivilegedBundle(
        val members: List<BusinessMember> = emptyList(),
        val suppliers: List<Supplier> = emptyList(),
        val purchaseOrders: List<PurchaseOrder> = emptyList(),
        val auditLogs: List<AuditLog> = emptyList(),
        val backups: List<BackupRecord> = emptyList()
    )

    private val privilegedFlow: Flow<PrivilegedBundle> = combine(activeBusinessIdFlow, selfMemberFlow) { bizId, member ->
        Pair(bizId, member)
    }.flatMapLatest { (bizId, member) ->
        if (bizId.isNullOrBlank() || member == null || !member.active()) {
            flowOf(PrivilegedBundle())
        } else {
            val role = member.parsedRole()
            if (role == MemberRole.USER) {
                flowOf(PrivilegedBundle())
            } else {
                val backupFlow = if (role == MemberRole.OWNER) {
                    backupRepo.observeBackups(bizId).safeCatch(emptyList())
                } else {
                    flowOf(emptyList())
                }
                combine(
                    businessRepo.observeMembers(bizId).safeCatch(emptyList()),
                    operationsRepo.observeSuppliers(bizId).safeCatch(emptyList()),
                    operationsRepo.observePurchaseOrders(bizId).safeCatch(emptyList()),
                    businessRepo.observeAuditLogs(bizId).safeCatch(emptyList()),
                    backupFlow
                ) { mems, sups, pos, audits, bkps ->
                    PrivilegedBundle(mems, sups, pos, audits, bkps)
                }
            }
        }
    }

    val workspaceState: StateFlow<UiState<WorkspaceData>> = combine(
        userProfileFlow,
        businessLinksFlow,
        activeBusinessFlow,
        selfMemberFlow,
        combine(coreOpsFlow, privilegedFlow) { c, p -> Pair(c, p) }
    ) { profile, links, business, selfMember, (core, priv) ->
        UiState.Success(
            WorkspaceData(
                userProfile = profile,
                businessLinks = links,
                activeBusiness = business,
                selfMember = selfMember,
                members = priv.members,
                products = core.products,
                batches = core.batches,
                stockMovements = core.stockMovements,
                customers = core.customers,
                deliveries = core.deliveries,
                invoices = core.invoices,
                payments = core.payments,
                paymentAllocations = core.paymentAllocations,
                suppliers = priv.suppliers,
                purchaseOrders = priv.purchaseOrders,
                returns = core.returns,
                creditNotes = core.creditNotes,
                auditLogs = priv.auditLogs,
                backups = priv.backups
            )
        ) as UiState<WorkspaceData>
    }.catch { error ->
        val firestoreErr = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreErr == null && error is CancellationException) throw error
        emit(UiState.Error(friendlyErrorMessage(firestoreErr ?: error, "Failed to sync workspace.")))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = UiState.Loading
    )

    private fun currentData(): WorkspaceData? = (workspaceState.value as? UiState.Success)?.data

    private fun launchMutation(
        successMessage: String? = null,
        onSuccess: (() -> Unit)? = null,
        block: suspend () -> Result<*>
    ) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val res = block()
                res.onSuccess {
                    if (successMessage != null) showMessage(successMessage, isError = false)
                    onSuccess?.invoke()
                }.onFailure { err ->
                    showMessage(friendlyErrorMessage(err), isError = true)
                }
            } finally {
                _busy.value = false
            }
        }
    }

    // --- Workspace & Auth Commands ---

    fun switchBusiness(businessId: String) {
        _selectedBusinessIdOverride.value = businessId
        viewModelScope.launch {
            businessRepo.setActiveBusiness(businessId)
        }
    }

    fun createBusiness(
        name: String,
        country: String,
        currencyCode: String,
        taxEnabled: Boolean,
        taxName: String,
        taxRateBps: Long,
        customTaxRateBps: Long = 0L,
        taxInclusive: Boolean,
        timeZone: String = "",
        address: String,
        phone: String,
        onCreated: () -> Unit = {}
    ) {
        launchMutation("Business '$name' created.", onCreated) {
            businessRepo.createBusiness(
                name = name,
                country = country,
                currencyCode = currencyCode,
                taxEnabled = taxEnabled,
                taxName = taxName,
                taxRateBps = taxRateBps,
                customTaxRateBps = customTaxRateBps,
                taxInclusive = taxInclusive,
                timeZone = timeZone,
                address = address,
                phone = phone,
                demoWorkspace = false
            ).onSuccess { newId -> _selectedBusinessIdOverride.value = newId }
        }
    }

    fun launchDemoWorkspace(onCreated: () -> Unit = {}) {
        launchMutation("Demo workspace ready with sample products, FEFO batches, shops, and invoices.", onCreated) {
            backupRepo.seedDemoWorkspace(businessRepo, inventoryRepo, operationsRepo)
                .onSuccess { newId -> _selectedBusinessIdOverride.value = newId }
        }
    }

    fun joinByInviteCode(code: String, onJoined: () -> Unit = {}) {
        launchMutation("Joined business workspace.", onJoined) {
            businessRepo.joinBusinessByInviteCode(code)
                .onSuccess { bizId -> _selectedBusinessIdOverride.value = bizId }
        }
    }

    // --- Inventory & Batch Commands ---

    fun createProduct(
        sku: String, barcode: String, name: String, description: String, category: String,
        unit: String, purchaseCostMinor: Long, sellingPriceMinor: Long, minStockLevel: Long,
        taxExempt: Boolean, taxCategory: String = if (taxExempt) "EXEMPT" else "STANDARD",
        customTaxRateBps: Long = 0L, onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Product '$name' created (0 stock — receive a batch to add stock).", onDone) {
            inventoryRepo.createProduct(
                businessId = bizId,
                sku = sku,
                barcode = barcode,
                name = name,
                description = description,
                category = category,
                unit = unit,
                purchaseCostMinor = purchaseCostMinor,
                sellingPriceMinor = sellingPriceMinor,
                minStockLevel = minStockLevel,
                taxExempt = taxExempt,
                actorRole = data.currentRole,
                taxCategory = taxCategory,
                customTaxRateBps = customTaxRateBps
            )
        }
    }

    fun updateProduct(
        product: Product, sku: String, barcode: String, name: String, description: String,
        category: String, unit: String, purchaseCostMinor: Long, sellingPriceMinor: Long,
        minStockLevel: Long, taxExempt: Boolean, archived: Boolean,
        taxCategory: String = if (taxExempt) "EXEMPT" else "STANDARD",
        customTaxRateBps: Long = 0L, onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation(if (archived) "Product archived." else "Product updated.", onDone) {
            inventoryRepo.updateProduct(
                businessId = bizId,
                product = product,
                sku = sku,
                barcode = barcode,
                name = name,
                description = description,
                category = category,
                unit = unit,
                purchaseCostMinor = purchaseCostMinor,
                sellingPriceMinor = sellingPriceMinor,
                minStockLevel = minStockLevel,
                taxExempt = taxExempt,
                archived = archived,
                actorRole = data.currentRole,
                taxCategory = taxCategory,
                customTaxRateBps = customTaxRateBps
            )
        }
    }

    fun receiveStockBatch(
        product: Product, batchNumber: String, quantity: Long, unitCostMinor: Long,
        mfgMillis: Long, expiryMillis: Long, reason: String, onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Received +$quantity ${product.unit} into batch $batchNumber.", onDone) {
            inventoryRepo.receiveStockBatch(
                bizId, product, batchNumber, quantity, unitCostMinor, mfgMillis, expiryMillis,
                reason = reason, actorRole = data.currentRole
            )
        }
    }

    fun adjustBatchStock(
        product: Product, batch: Batch, quantityDelta: Long, movementType: String,
        reason: String, onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Stock ledger updated (${if (quantityDelta > 0) "+$quantityDelta" else "$quantityDelta"}).", onDone) {
            inventoryRepo.adjustBatchStock(bizId, product, batch, quantityDelta, movementType, reason, data.currentRole)
        }
    }

    // --- Customers, Deliveries & Payments ---

    fun createCustomer(
        name: String, contactPerson: String, phone: String, email: String, address: String,
        creditLimitMinor: Long, customDiscountBps: Long, paymentTermsDays: Long, onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Shop '$name' added.", onDone) {
            operationsRepo.createCustomer(
                bizId, name, contactPerson, phone, email, address,
                creditLimitMinor, customDiscountBps, paymentTermsDays, data.currentRole
            )
        }
    }

    fun updateCustomer(
        customer: Customer, name: String, contactPerson: String, phone: String, email: String,
        address: String, creditLimitMinor: Long, customDiscountBps: Long, paymentTermsDays: Long,
        archived: Boolean, onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation(if (archived) "Shop archived." else "Shop updated.", onDone) {
            operationsRepo.updateCustomer(
                bizId, customer, name, contactPerson, phone, email, address,
                creditLimitMinor, customDiscountBps, paymentTermsDays, archived, data.currentRole
            )
        }
    }

    fun createDelivery(
        customer: Customer,
        cartLines: List<DeliveryCartLineInput>,
        notes: String,
        partialDelivery: Boolean,
        idempotencyKey: String,
        onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        launchMutation("Delivery & invoice committed atomically with FEFO batch deduction.", onDone) {
            operationsRepo.createAtomicDelivery(
                business = biz,
                customer = customer,
                cartLines = cartLines,
                allBatchesSnapshot = data.batches,
                notes = notes,
                partialDelivery = partialDelivery,
                idempotencyKey = idempotencyKey,
                actorRole = data.currentRole
            )
        }
    }

    fun reverseDelivery(delivery: Delivery, reason: String, onDone: () -> Unit = {}) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Delivery ${delivery.deliveryNumber} reversed & stock restored via ledger.", onDone) {
            operationsRepo.reverseDelivery(bizId, delivery, reason, data.currentRole)
        }
    }

    fun recordPayment(
        customer: Customer,
        targetDelivery: Delivery?,
        amountMinor: Long,
        method: PaymentMethod,
        reference: String,
        notes: String,
        idempotencyKey: String,
        onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Payment recorded and customer balance updated.", onDone) {
            operationsRepo.recordAtomicPayment(
                bizId, customer, targetDelivery, amountMinor, method, reference, notes, idempotencyKey, data.currentRole
            )
        }
    }

    fun recordMultiInvoicePayment(
        customer: Customer,
        plannedAllocations: List<PlannedInvoiceAllocation>,
        totalAmountMinor: Long,
        method: PaymentMethod,
        reference: String,
        notes: String,
        idempotencyKey: String,
        onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        val invCount = plannedAllocations.count { it.allocatedMinor > 0L }
        val msg = if (invCount > 1) {
            "Payment allocated across $invCount invoices and balance updated."
        } else {
            "Payment recorded and customer balance updated."
        }
        launchMutation(msg, onDone) {
            operationsRepo.recordMultiInvoicePayment(
                businessId = bizId,
                customer = customer,
                plannedAllocations = plannedAllocations,
                totalAmountMinor = totalAmountMinor,
                method = method,
                reference = reference,
                notes = notes,
                idempotencyKey = idempotencyKey,
                actorRole = data.currentRole
            )
        }
    }

    // --- Suppliers, Purchasing & Returns ---

    fun createSupplier(
        name: String, contactPerson: String, phone: String, email: String, address: String,
        onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Supplier '$name' created.", onDone) {
            operationsRepo.createSupplier(bizId, name, contactPerson, phone, email, address, data.currentRole)
        }
    }

    fun createPurchaseOrder(
        supplier: Supplier,
        lines: List<PurchaseOrderLineInput>,
        receiveImmediately: Boolean,
        paidMinor: Long,
        paymentMethod: String,
        paymentReference: String,
        notes: String,
        onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        launchMutation(
            if (receiveImmediately) "Purchase received into batches & stock ledger." else "Purchase order created.",
            onDone
        ) {
            operationsRepo.createAndReceivePurchaseOrder(
                biz, supplier, lines, receiveImmediately, paidMinor, paymentMethod, paymentReference, notes, data.currentRole
            )
        }
    }

    fun logProductReturn(
        customer: Customer,
        delivery: Delivery?,
        product: Product,
        batchId: String,
        batchNumber: String,
        quantity: Long,
        unitPriceMinor: Long,
        reasonType: ReturnReasonType,
        reasonNotes: String,
        onDone: () -> Unit = {}
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Return logged (awaiting Admin/Owner approval before any restock).", onDone) {
            operationsRepo.logProductReturn(
                bizId, customer, delivery, product, batchId, batchNumber,
                quantity, unitPriceMinor, reasonType, reasonNotes, data.currentRole
            )
        }
    }

    fun processReturnDecision(productReturn: ProductReturn, approveRestock: Boolean, onDone: () -> Unit = {}) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        launchMutation(
            if (approveRestock) "Return restocked & Credit Note issued." else "Return discarded & Credit Note issued.",
            onDone
        ) {
            operationsRepo.processReturnDecision(biz, productReturn, approveRestock, data.currentRole)
        }
    }

    // --- Employees, Ownership, Settings & Backups ---

    fun generateInviteCode(role: MemberRole) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        viewModelScope.launch {
            _busy.value = true
            try {
                businessRepo.createInviteCode(biz.id, biz.name, role, data.currentRole)
                    .onSuccess { code ->
                        _lastInviteCode.value = code
                        showMessage("Invite code $code generated for $role.")
                    }
                    .onFailure { showMessage(friendlyErrorMessage(it), isError = true) }
            } finally {
                _busy.value = false
            }
        }
    }

    fun updateMember(target: BusinessMember, newRole: MemberRole, newStatus: MemberStatus) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Updated ${target.displayName} (${newRole.name}, ${newStatus.name}).") {
            businessRepo.updateMemberRoleOrStatus(bizId, target, newRole, newStatus, data.currentRole)
        }
    }

    fun transferOwnership(targetAdmin: BusinessMember, onDone: () -> Unit = {}) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Primary ownership transferred to ${targetAdmin.displayName}.", onDone) {
            businessRepo.transferOwnership(bizId, targetAdmin)
        }
    }

    fun saveBusinessSettings(
        name: String, country: String, currencyCode: String, address: String, phone: String,
        email: String, taxRegistrationNumber: String, taxEnabled: Boolean, taxName: String,
        taxRateBps: Long, customTaxRateBps: Long = 0L, taxInclusive: Boolean,
        invoicePrefix: String, deliveryPrefix: String,
        creditNotePrefix: String, poPrefix: String, dateFormat: String, timeZone: String,
        language: String, defaultUnit: String, invoiceFooter: String
    ) {
        val data = currentData() ?: return
        val bizId = data.activeBusiness?.id ?: return
        launchMutation("Business settings saved.") {
            businessRepo.updateBusinessSettings(
                businessId = bizId,
                name = name,
                country = country,
                currencyCode = currencyCode,
                address = address,
                phone = phone,
                email = email,
                taxRegistrationNumber = taxRegistrationNumber,
                taxEnabled = taxEnabled,
                taxName = taxName,
                taxRateBps = taxRateBps,
                customTaxRateBps = customTaxRateBps,
                taxInclusive = taxInclusive,
                invoicePrefix = invoicePrefix,
                deliveryPrefix = deliveryPrefix,
                creditNotePrefix = creditNotePrefix,
                poPrefix = poPrefix,
                dateFormat = dateFormat,
                timeZone = timeZone,
                language = language,
                defaultUnit = defaultUnit,
                invoiceFooter = invoiceFooter
            )
        }
    }

    fun closeBusiness(onClosed: () -> Unit = {}) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        launchMutation("Business marked as CLOSED.", onClosed) {
            businessRepo.closeBusiness(biz.id, biz.name)
        }
    }

    fun createEncryptedBackup(passphrase: String, onEncryptedReady: (BackupExportResult) -> Unit) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        viewModelScope.launch {
            _busy.value = true
            try {
                backupRepo.createEncryptedBackup(
                    business = biz,
                    products = data.products,
                    batches = data.batches,
                    movements = data.stockMovements,
                    customers = data.customers,
                    deliveries = data.deliveries,
                    invoices = data.invoices,
                    payments = data.payments,
                    paymentAllocations = data.paymentAllocations,
                    suppliers = data.suppliers,
                    purchaseOrders = data.purchaseOrders,
                    returns = data.returns,
                    creditNotes = data.creditNotes,
                    members = data.members,
                    auditLogs = data.auditLogs,
                    passphrase = passphrase
                ).onSuccess { result ->
                    showMessage("Manual encrypted backup file ready (${result.recordCount} records). Save it using the Android file picker.")
                    onEncryptedReady(result)
                }.onFailure { err ->
                    showMessage(friendlyErrorMessage(err), isError = true)
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun restoreSettingsFromEncryptedFile(envelopeJson: String, passphrase: String) {
        val data = currentData() ?: return
        val biz = data.activeBusiness ?: return
        viewModelScope.launch {
            _busy.value = true
            try {
                backupRepo.verifyAndRestoreSettingsOnly(biz, envelopeJson, passphrase)
                    .onSuccess { msg -> showMessage(msg) }
                    .onFailure { err -> showMessage(friendlyErrorMessage(err, "Decryption or verification failed."), isError = true) }
            } finally {
                _busy.value = false
            }
        }
    }

    fun buildPlainJsonSnapshot(): String {
        val data = currentData() ?: return "{}"
        val biz = data.activeBusiness ?: return "{}"
        return backupRepo.buildBusinessSnapshotJson(
            business = biz,
            products = data.products,
            batches = data.batches,
            movements = data.stockMovements,
            customers = data.customers,
            deliveries = data.deliveries,
            invoices = data.invoices,
            payments = data.payments,
            paymentAllocations = data.paymentAllocations,
            suppliers = data.suppliers,
            purchaseOrders = data.purchaseOrders,
            returns = data.returns,
            creditNotes = data.creditNotes,
            members = data.members,
            auditLogs = data.auditLogs
        )
    }
}
