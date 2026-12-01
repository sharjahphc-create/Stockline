package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Batch
import com.example.data.Business
import com.example.data.Customer
import com.example.data.Delivery
import com.example.data.DeliveryCartLineInput
import com.example.data.PaymentMethod
import com.example.data.Product
import com.example.domain.BatchCandidate
import com.example.domain.FefoAllocationResult
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import com.example.domain.PackConverter
import com.example.domain.PdfDocumentGenerator
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MoneyText
import com.example.ui.components.MonoCodeText
import com.example.ui.components.SearchInputBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard
import java.util.UUID

@Composable
fun DeliveriesScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    openBuilderImmediately: Boolean = false,
    onConsumeQuickDeliveryFlag: () -> Unit = {}
) {
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    val now = System.currentTimeMillis()

    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") } // ALL, UNPAID, PARTIAL, PAID, REVERSED
    var onlyMine by remember(data.isAdminOrOwner) { mutableStateOf(!data.isAdminOrOwner) }
    var selectedDeliveryId by remember { mutableStateOf<String?>(null) }
    var showBuilder by remember { mutableStateOf(false) }

    LaunchedEffect(openBuilderImmediately) {
        if (openBuilderImmediately) {
            showBuilder = true
            onConsumeQuickDeliveryFlag()
        }
    }

    if (showBuilder) {
        BackHandler { showBuilder = false }
        NewDeliveryBuilderScreen(
            business = business,
            data = data,
            viewModel = viewModel,
            busy = busy,
            onBack = { showBuilder = false },
            onCommitDelivery = { customer, cartLines, notes, partial, idempotencyKey ->
                viewModel.createDelivery(
                    customer = customer,
                    cartLines = cartLines,
                    notes = notes,
                    partialDelivery = partial,
                    idempotencyKey = idempotencyKey,
                    onDone = { showBuilder = false }
                )
            }
        )
        return
    }

    val selectedDelivery = selectedDeliveryId?.let { id -> data.deliveries.firstOrNull { it.id == id } }
    if (selectedDelivery != null) {
        BackHandler { selectedDeliveryId = null }
        DeliveryDetailSubScreen(
            business = business,
            delivery = selectedDelivery,
            data = data,
            viewModel = viewModel,
            busy = busy,
            onBack = { selectedDeliveryId = null }
        )
        return
    }

    val filtered = remember(data.deliveries, search, statusFilter, onlyMine, viewModel.currentUserId) {
        val q = search.trim().lowercase()
        data.deliveries.filter { d ->
            val mineOk = !onlyMine || d.createdByUid == viewModel.currentUserId
            val matchQ = q.isEmpty() ||
                d.deliveryNumber.lowercase().contains(q) ||
                d.invoiceNumber.lowercase().contains(q) ||
                d.customerName.lowercase().contains(q) ||
                d.createdByName.lowercase().contains(q)
            val matchStatus = when (statusFilter) {
                "UNPAID" -> d.status != "REVERSED" && d.paymentStatus == "UNPAID"
                "PARTIAL" -> d.status != "REVERSED" && d.paymentStatus == "PARTIAL"
                "PAID" -> d.status != "REVERSED" && d.paymentStatus == "PAID"
                "REVERSED" -> d.status == "REVERSED"
                else -> true
            }
            mineOk && matchQ && matchStatus
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showBuilder = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("fab_new_delivery")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Create Delivery Note")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(stringResource(R.string.deliveries_title), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            stringResource(R.string.deliveries_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        text = "${filtered.size} notes",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            item {
                SearchInputBar(
                    query = search,
                    onQueryChange = { search = it },
                    placeholder = "Search delivery #, invoice #, or shop...",
                    testTag = "deliveries_search_input"
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (data.isAdminOrOwner) {
                        item {
                            FilterChip(
                                selected = !onlyMine,
                                onClick = { onlyMine = false },
                                label = { Text("All Team") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = onlyMine,
                                onClick = { onlyMine = true },
                                label = { Text("My Deliveries") }
                            )
                        }
                    } else {
                        item {
                            FilterChip(
                                selected = true,
                                onClick = {},
                                label = { Text("My Deliveries") }
                            )
                        }
                    }
                    val statuses = listOf("ALL" to "All", "UNPAID" to "Unpaid", "PARTIAL" to "Partial", "PAID" to "Paid", "REVERSED" to "Reversed")
                    items(statuses) { (key, label) ->
                        FilterChip(
                            selected = statusFilter == key,
                            onClick = { statusFilter = key },
                            label = { Text(label) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.LocalShipping,
                        title = "No delivery notes found",
                        subtitle = "Create a delivery note to deduct stock via FEFO and update customer accounts atomically.",
                        actionLabel = "New Delivery Note",
                        onAction = { showBuilder = true }
                    )
                }
            } else {
                items(filtered, key = { it.id }) { d ->
                    val isOverdue = d.status != "REVERSED" && d.balanceDueMinor > 0L && d.dueEpochMillis in 1..now
                    val (bg, fg, badgeLabel) = when {
                        d.status == "REVERSED" -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, "REVERSED")
                        isOverdue -> Triple(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, "OVERDUE")
                        d.paymentStatus == "PAID" -> Triple(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, "PAID")
                        d.paymentStatus == "PARTIAL" -> Triple(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, "PARTIAL")
                        else -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, "UNPAID")
                    }

                    StockCard(
                        onClick = { selectedDeliveryId = d.id },
                        modifier = Modifier.fillMaxWidth().testTag("delivery_card_${d.id}")
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(d.customerName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    MonoCodeText("${d.deliveryNumber} • ${d.invoiceNumber}")
                                }
                                StatusPill(badgeLabel, bg, fg)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${PdfDocumentGenerator.formatDate(d.deliveryEpochMillis, business.dateFormat)} • ${d.items.size} line(s) • By ${d.createdByName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    MoneyText(MoneyMath.formatMinor(d.totalMinor, sym))
                                    if (d.balanceDueMinor > 0L && d.status != "REVERSED") {
                                        Text(
                                            "Due ${MoneyMath.formatMinor(d.balanceDueMinor, sym)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class BuilderLineDraft(
    val id: String = UUID.randomUUID().toString(),
    val product: Product,
    val quantity: Long,
    val unitPriceMinor: Long,
    val discountBps: Int,
    val preferredBatchId: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewDeliveryBuilderScreen(
    business: Business,
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    onBack: () -> Unit,
    onCommitDelivery: (
        customer: Customer,
        cartLines: List<DeliveryCartLineInput>,
        notes: String,
        partialDelivery: Boolean,
        idempotencyKey: String
    ) -> Unit
) {
    val sym = business.currencySymbol
    val now = System.currentTimeMillis()
    val activeCustomers = remember(data.customers) { data.customers.filter { !it.archived } }
    val activeProducts = remember(data.products) { data.products.filter { !it.archived } }

    var selectedCustomer by remember(activeCustomers) { mutableStateOf(activeCustomers.firstOrNull()) }
    var customerExpanded by remember { mutableStateOf(false) }

    val draftLines = remember { mutableStateListOf<BuilderLineDraft>() }
    var notes by remember { mutableStateOf("") }
    var partialDelivery by remember { mutableStateOf(false) }
    var showAddLineDialog by remember { mutableStateOf(false) }
    var showDeliveryBarcodeScanner by remember { mutableStateOf(false) }
    val idempotencyKey = remember { UUID.randomUUID().toString() }

    val lineCalculations = remember(draftLines.toList(), business) {
        draftLines.map { line ->
            val customRate = if (line.product.customTaxRateBps > 0L) {
                line.product.customTaxRateBps.toInt()
            } else {
                business.customTaxRateBps.toInt()
            }
            MoneyMath.calculateLine(
                unitPriceMinor = line.unitPriceMinor,
                quantity = line.quantity,
                discountBps = line.discountBps,
                taxEnabled = business.taxEnabled,
                taxRateBps = business.taxRateBps.toInt(),
                taxInclusive = business.taxInclusive,
                taxExempt = line.product.taxExempt,
                taxCategory = line.product.parsedTaxCategory(),
                customTaxRateBps = customRate
            )
        }
    }
    val totals = remember(lineCalculations) { MoneyMath.aggregateLines(lineCalculations) }

    val fefoPreviews = remember(draftLines.toList(), data.batches, now) {
        draftLines.associate { line ->
            val candidates = data.batches
                .filter { it.productId == line.product.id }
                .map { b ->
                    BatchCandidate(
                        batchId = b.id,
                        batchNumber = b.batchNumber,
                        expiryEpochMillis = b.expiryEpochMillis,
                        remainingQty = b.remainingQty,
                        unitCostMinor = b.unitCostMinor,
                        status = b.status
                    )
                }
            line.id to FefoAllocator.allocate(candidates, line.quantity, now, line.preferredBatchId)
        }
    }

    val hasStockShortage = fefoPreviews.values.any { it is FefoAllocationResult.InsufficientStock }
    val projectedBalance = (selectedCustomer?.outstandingBalanceMinor ?: 0L) + totals.totalMinor
    val exceedsCreditLimit = selectedCustomer != null &&
        selectedCustomer!!.creditLimitMinor > 0L &&
        projectedBalance > selectedCustomer!!.creditLimitMinor

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("delivery_builder_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text("New Delivery Note", style = MaterialTheme.typography.headlineSmall)
                    Text("FEFO auto-allocation • Atomic stock & invoice ledger", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Select Customer / Shop", style = MaterialTheme.typography.titleMedium)
                    if (activeCustomers.isEmpty()) {
                        Text("No active shops available. Ask an Admin or Owner to add a customer first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    } else {
                        ExposedDropdownMenuBox(expanded = customerExpanded, onExpandedChange = { customerExpanded = it }) {
                            OutlinedTextField(
                                value = selectedCustomer?.let { "${it.name} (Bal: ${MoneyMath.formatMinor(it.outstandingBalanceMinor, sym)})" } ?: "Choose Shop",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Shop / Customer *") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = customerExpanded) },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth().testTag("delivery_customer_dropdown")
                            )
                            ExposedDropdownMenu(expanded = customerExpanded, onDismissRequest = { customerExpanded = false }) {
                                activeCustomers.forEach { c ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(c.name, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    "Balance ${MoneyMath.formatMinor(c.outstandingBalanceMinor, sym)} • Terms ${c.paymentTermsDays}d • Disc ${MoneyMath.formatBpsAsPercent(c.customDiscountBps.toInt())}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            selectedCustomer = c
                                            customerExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        if (exceedsCreditLimit && selectedCustomer != null) {
                            StatusPill(
                                text = "Credit Limit Warning: Projected ${MoneyMath.formatMinor(projectedBalance, sym)} exceeds ${MoneyMath.formatMinor(selectedCustomer!!.creditLimitMinor, sym)}",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "2. Products & FEFO Batches (${draftLines.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(
                        onClick = { showDeliveryBarcodeScanner = true },
                        modifier = Modifier.height(40.dp).testTag("delivery_scan_barcode_btn")
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.deliveries_scan_add), style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = { showAddLineDialog = true }) {
                        Text("+ Add Item")
                    }
                }
            }
        }

        if (draftLines.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.LocalShipping,
                    title = "No items added yet",
                    subtitle = "Scan a barcode or add products manually. Earliest-expiring valid batches are picked automatically.",
                    actionLabel = "Add Product Line",
                    onAction = { showAddLineDialog = true }
                )
            }
        } else {
            items(draftLines, key = { it.id }) { line ->
                val customRate = if (line.product.customTaxRateBps > 0L) {
                    line.product.customTaxRateBps.toInt()
                } else {
                    business.customTaxRateBps.toInt()
                }
                val calc = MoneyMath.calculateLine(
                    unitPriceMinor = line.unitPriceMinor,
                    quantity = line.quantity,
                    discountBps = line.discountBps,
                    taxEnabled = business.taxEnabled,
                    taxRateBps = business.taxRateBps.toInt(),
                    taxInclusive = business.taxInclusive,
                    taxExempt = line.product.taxExempt,
                    taxCategory = line.product.parsedTaxCategory(),
                    customTaxRateBps = customRate
                )
                val alloc = fefoPreviews[line.id]
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(line.product.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val qtyDisplay = PackConverter.formatStock(
                                    baseUnits = line.quantity,
                                    unitsPerPack = line.product.unitsPerPack,
                                    packName = line.product.packUnit,
                                    baseUnitName = line.product.unit
                                )
                                Text(
                                    "$qtyDisplay @ ${MoneyMath.formatMinor(line.unitPriceMinor, sym)}/${line.product.unit}" +
                                        if (line.discountBps > 0) " (${MoneyMath.formatBpsAsPercent(line.discountBps)} off)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            MoneyText(MoneyMath.formatMinor(calc.lineTotalMinor, sym))
                            IconButton(onClick = { draftLines.removeAll { it.id == line.id } }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Remove line", tint = MaterialTheme.colorScheme.error)
                            }
                        }

                        when (alloc) {
                            is FefoAllocationResult.Success -> {
                                val batchSummary = alloc.slices.joinToString(" + ") { s ->
                                    val exp = if (s.expiryEpochMillis > 0L) " exp ${PdfDocumentGenerator.formatDate(s.expiryEpochMillis)}" else ""
                                    "${s.batchNumber} (${s.quantity}$exp)"
                                }
                                MonoCodeText(
                                    code = if (line.preferredBatchId != null) "Override: $batchSummary" else "FEFO: $batchSummary",
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            is FefoAllocationResult.InsufficientStock -> {
                                val availDisplay = PackConverter.formatStock(
                                    baseUnits = alloc.sellableQty,
                                    unitsPerPack = line.product.unitsPerPack,
                                    packName = line.product.packUnit,
                                    baseUnitName = line.product.unit
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Insufficient sellable stock! Available: $availDisplay" +
                                            if (alloc.expiredSkippedQty > 0L) " (${alloc.expiredSkippedQty} expired blocked)" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            null -> Unit
                        }
                    }
                }
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("3. Delivery Summary", style = MaterialTheme.typography.titleMedium)
                    SummaryRow("Subtotal (Net)", MoneyMath.formatMinor(totals.subtotalMinor, sym))
                    if (totals.discountMinor > 0L) {
                        SummaryRow("Discount", "-${MoneyMath.formatMinor(totals.discountMinor, sym)}")
                    }
                    SummaryRow(
                        if (business.taxEnabled) "${business.taxName} (${MoneyMath.formatBpsAsPercent(business.taxRateBps.toInt())} ${if (business.taxInclusive) "Incl." else "Excl."})" else "Tax",
                        MoneyMath.formatMinor(totals.taxMinor, sym)
                    )
                    HorizontalDivider()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Total Invoice Amount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        MoneyText(MoneyMath.formatMinor(totals.totalMinor, sym), color = MaterialTheme.colorScheme.primary, large = true)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mark as Partial Delivery", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = partialDelivery, onCheckedChange = { partialDelivery = it })
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Delivery Notes / Driver Instructions") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            val cust = selectedCustomer ?: return@Button
                            onCommitDelivery(
                                cust,
                                draftLines.map {
                                    DeliveryCartLineInput(
                                        product = it.product,
                                        quantity = it.quantity,
                                        unitPriceMinor = it.unitPriceMinor,
                                        discountBps = it.discountBps,
                                        preferredBatchId = it.preferredBatchId
                                    )
                                },
                                notes,
                                partialDelivery,
                                idempotencyKey
                            )
                        },
                        enabled = !busy && selectedCustomer != null && draftLines.isNotEmpty() && !hasStockShortage,
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("commit_delivery_button")
                    ) {
                        Text(if (busy) "Committing Transaction..." else "Confirm Delivery & Deduct FEFO Stock")
                    }
                }
            }
        }
    }

    if (showAddLineDialog) {
        AddDeliveryLineDialog(
            products = activeProducts,
            batches = data.batches,
            defaultDiscountBps = (selectedCustomer?.customDiscountBps ?: 0L).toInt(),
            canOverrideBatch = data.isAdminOrOwner,
            currencySymbol = sym,
            onDismiss = { showAddLineDialog = false },
            onAdd = { draft ->
                draftLines.add(draft)
                showAddLineDialog = false
            }
        )
    }

    // FIX 7: CameraX + ML Kit barcode scan to add/increment a product in the delivery builder
    if (showDeliveryBarcodeScanner) {
        BarcodeScannerDialog(
            title = stringResource(R.string.scanner_title_delivery),
            subtitle = "Scan a product barcode or SKU to add 1 unit (or increment quantity if already in cart).",
            onBarcodeScanned = { code ->
                showDeliveryBarcodeScanner = false
                val matched = activeProducts.firstOrNull {
                    it.barcode.equals(code, ignoreCase = true) || it.sku.equals(code, ignoreCase = true)
                }
                if (matched != null) {
                    val existingIdx = draftLines.indexOfFirst { it.product.id == matched.id && it.preferredBatchId == null }
                    if (existingIdx >= 0) {
                        val existing = draftLines[existingIdx]
                        val newQty = existing.quantity + 1L
                        draftLines[existingIdx] = existing.copy(quantity = newQty)
                        val newDisplay = PackConverter.formatStock(
                            baseUnits = newQty,
                            unitsPerPack = matched.unitsPerPack,
                            packName = matched.packUnit,
                            baseUnitName = matched.unit
                        )
                        viewModel.showMessage("Incremented ${matched.name} to $newDisplay.")
                    } else {
                        draftLines.add(
                            BuilderLineDraft(
                                product = matched,
                                quantity = 1L,
                                unitPriceMinor = matched.sellingPriceMinor,
                                discountBps = (selectedCustomer?.customDiscountBps ?: 0L).toInt()
                            )
                        )
                        viewModel.showMessage("Added ${matched.name} (${matched.sku}) to delivery.")
                    }
                } else {
                    viewModel.showMessage("No active product matched barcode '$code'.", isError = true)
                }
            },
            onDismiss = { showDeliveryBarcodeScanner = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddDeliveryLineDialog(
    products: List<Product>,
    batches: List<Batch>,
    defaultDiscountBps: Int,
    canOverrideBatch: Boolean,
    currencySymbol: String,
    onDismiss: () -> Unit,
    onAdd: (BuilderLineDraft) -> Unit
) {
    val now = System.currentTimeMillis()
    var selectedProduct by remember(products) { mutableStateOf(products.firstOrNull()) }
    var productExpanded by remember { mutableStateOf(false) }
    var usePackUnit by remember(selectedProduct?.id) { mutableStateOf(false) }
    var qtyText by remember(selectedProduct?.id) { mutableStateOf("1") }
    var priceText by remember(selectedProduct) {
        mutableStateOf(selectedProduct?.let { MoneyMath.minorToEditableMajor(it.sellingPriceMinor) } ?: "0.00")
    }
    var discountText by remember { mutableStateOf((defaultDiscountBps / 100.0).toString().removeSuffix(".0")) }
    var preferredBatchId by remember(selectedProduct) { mutableStateOf<String?>(null) }
    var batchExpanded by remember { mutableStateOf(false) }

    val sellableBatches = remember(selectedProduct, batches, now) {
        val pid = selectedProduct?.id ?: return@remember emptyList()
        batches.filter { b ->
            b.productId == pid && FefoAllocator.isBatchSellable(
                BatchCandidate(b.id, b.batchNumber, b.expiryEpochMillis, b.remainingQty, b.unitCostMinor, b.status),
                now
            )
        }.sortedWith(compareBy<Batch> { it.expiryEpochMillis == 0L }.thenBy { it.expiryEpochMillis })
    }
    val totalSellable = sellableBatches.sumOf { it.remainingQty }

    val hasPack = selectedProduct?.hasPackUnit() == true
    val parsedEntry = remember(qtyText, usePackUnit, selectedProduct) {
        val prod = selectedProduct ?: return@remember Result.failure(IllegalStateException("none"))
        if (qtyText.isBlank()) {
            Result.failure(IllegalArgumentException("blank"))
        } else {
            runCatching {
                val whole = PackConverter.parseWholeNonNegativeLong(qtyText, allowBlankAsZero = false)
                require(whole > 0L) { "zero" }
                val base = if (prod.hasPackUnit() && usePackUnit) {
                    PackConverter.toBaseUnits(packs = whole, looseUnits = 0L, unitsPerPack = prod.unitsPerPack)
                } else {
                    whole
                }
                whole to base
            }
        }
    }
    val validBaseQty = parsedEntry.getOrNull()?.second
    val enteredCount = parsedEntry.getOrNull()?.first
    val showQtyError = selectedProduct != null && qtyText.isNotEmpty() && parsedEntry.isFailure
    val qtyErrorRes = when (parsedEntry.exceptionOrNull()) {
        is ArithmeticException -> R.string.pack_quantity_overflow
        else -> R.string.pack_positive_whole_required
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Delivery Line") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (products.isEmpty()) {
                    Text("No active products in catalog.")
                } else {
                    ExposedDropdownMenuBox(expanded = productExpanded, onExpandedChange = { productExpanded = it }) {
                        OutlinedTextField(
                            value = selectedProduct?.let { "${it.name} (${it.sku})" } ?: "",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Product *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = productExpanded) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = productExpanded, onDismissRequest = { productExpanded = false }) {
                            products.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} • ${MoneyMath.formatMinor(p.sellingPriceMinor, currencySymbol)}") },
                                    onClick = {
                                        selectedProduct = p
                                        priceText = MoneyMath.minorToEditableMajor(p.sellingPriceMinor)
                                        preferredBatchId = null
                                        productExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    val sellableFormatted = selectedProduct?.let { prod ->
                        PackConverter.formatStock(
                            baseUnits = totalSellable,
                            unitsPerPack = prod.unitsPerPack,
                            packName = prod.packUnit,
                            baseUnitName = prod.unit
                        )
                    } ?: totalSellable.toString()
                    Text(
                        "Sellable (unexpired) stock: $sellableFormatted",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (totalSellable > 0L) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    )

                    val prod = selectedProduct
                    if (prod != null && hasPack) {
                        Text(
                            text = stringResource(R.string.pack_unit_selector_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("delivery_unit_selector")
                        ) {
                            SegmentedButton(
                                selected = !usePackUnit,
                                onClick = { usePackUnit = false },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                            ) {
                                Text(prod.unit, maxLines = 1)
                            }
                            SegmentedButton(
                                selected = usePackUnit,
                                onClick = { usePackUnit = true },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                            ) {
                                Text("${prod.packUnit} (${prod.unitsPerPack})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    val activeUnitLabel = when {
                        prod == null -> ""
                        hasPack && usePackUnit -> prod.packUnit
                        else -> prod.unit
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it },
                            label = {
                                Text(
                                    if (activeUnitLabel.isNotBlank()) "Qty ($activeUnitLabel) *" else "Quantity *"
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            isError = showQtyError,
                            modifier = Modifier.weight(1f).testTag("delivery_line_qty_input")
                        )
                        OutlinedTextField(
                            value = discountText,
                            onValueChange = { discountText = it },
                            label = { Text("Disc %") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (showQtyError) {
                        Text(
                            text = stringResource(qtyErrorRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("delivery_line_qty_error")
                        )
                    } else if (prod != null && hasPack && usePackUnit && enteredCount != null && validBaseQty != null) {
                        Text(
                            text = stringResource(
                                R.string.pack_live_preview,
                                enteredCount,
                                PackConverter.pluralizeUnit(enteredCount, prod.packUnit),
                                validBaseQty,
                                PackConverter.pluralizeUnit(validBaseQty, prod.unit)
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.testTag("delivery_line_pack_preview")
                        )
                    }

                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        label = {
                            Text(
                                if (prod != null && hasPack) {
                                    stringResource(R.string.pack_delivery_price_hint, currencySymbol, prod.unit)
                                } else {
                                    "Unit Price ($currencySymbol)"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (canOverrideBatch && sellableBatches.isNotEmpty()) {
                        ExposedDropdownMenuBox(expanded = batchExpanded, onExpandedChange = { batchExpanded = it }) {
                            val selectedBatchLabel = preferredBatchId?.let { id ->
                                sellableBatches.firstOrNull { it.id == id }?.let { b ->
                                    val remText = prod?.let {
                                        PackConverter.formatStock(b.remainingQty, it.unitsPerPack, it.packUnit, it.unit)
                                    } ?: b.remainingQty.toString()
                                    "${b.batchNumber} ($remText left)"
                                }
                            } ?: "Auto FEFO (Earliest Expiry First)"
                            OutlinedTextField(
                                value = selectedBatchLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Batch Override (Owner/Admin)") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = batchExpanded) },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = batchExpanded, onDismissRequest = { batchExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Auto FEFO (Recommended)") },
                                    onClick = { preferredBatchId = null; batchExpanded = false }
                                )
                                sellableBatches.forEach { b ->
                                    val exp = if (b.expiryEpochMillis > 0L) PdfDocumentGenerator.formatDate(b.expiryEpochMillis) else "No expiry"
                                    val remText = prod?.let {
                                        PackConverter.formatStock(b.remainingQty, it.unitsPerPack, it.packUnit, it.unit)
                                    } ?: b.remainingQty.toString()
                                    DropdownMenuItem(
                                        text = { Text("${b.batchNumber} • $remText avail • Exp $exp") },
                                        onClick = { preferredBatchId = b.id; batchExpanded = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val prod = selectedProduct ?: return@Button
                    val qty = validBaseQty ?: return@Button
                    val price = MoneyMath.parseMajorToMinor(priceText) ?: prod.sellingPriceMinor
                    val disc = MoneyMath.parsePercentToBps(discountText) ?: 0
                    if (qty > 0L) {
                        onAdd(BuilderLineDraft(product = prod, quantity = qty, unitPriceMinor = price, discountBps = disc, preferredBatchId = preferredBatchId))
                    }
                },
                enabled = selectedProduct != null && (validBaseQty ?: 0L) > 0L,
                modifier = Modifier.testTag("confirm_add_delivery_line")
            ) {
                Text("Add Line")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DeliveryDetailSubScreen(
    business: Business,
    delivery: Delivery,
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val sym = MoneyMath.symbolFor(delivery.currencyCode)
    val customer = data.customers.firstOrNull { it.id == delivery.customerId }
    var showReverseDialog by remember { mutableStateOf(false) }
    var showPaymentDialog by remember { mutableStateOf(false) }
    var reverseReason by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to deliveries")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(delivery.customerName, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MonoCodeText("${delivery.deliveryNumber} • ${delivery.invoiceNumber}")
                }
                StatusPill(
                    text = if (delivery.status == "REVERSED") "REVERSED" else delivery.paymentStatus,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SummaryRow("Delivery Date", PdfDocumentGenerator.formatDate(delivery.deliveryEpochMillis, business.dateFormat))
                    SummaryRow("Due Date", PdfDocumentGenerator.formatDate(delivery.dueEpochMillis, business.dateFormat))
                    SummaryRow("Prepared By", delivery.createdByName)
                    SummaryRow("Subtotal (Net)", MoneyMath.formatMinor(delivery.subtotalMinor, sym))
                    if (delivery.discountMinor > 0L) SummaryRow("Discount", "-${MoneyMath.formatMinor(delivery.discountMinor, sym)}")
                    SummaryRow("${delivery.taxName} (${MoneyMath.formatBpsAsPercent(delivery.taxRateBps.toInt())})", MoneyMath.formatMinor(delivery.taxMinor, sym))
                    HorizontalDivider()
                    SummaryRow("Total Invoice", MoneyMath.formatMinor(delivery.totalMinor, sym))
                    SummaryRow("Paid", MoneyMath.formatMinor(delivery.paidAmountMinor, sym))
                    if (delivery.creditedAmountMinor > 0L) SummaryRow("Credited", "-${MoneyMath.formatMinor(delivery.creditedAmountMinor, sym)}")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Balance Due", style = MaterialTheme.typography.titleMedium)
                        MoneyText(
                            MoneyMath.formatMinor(delivery.balanceDueMinor, sym),
                            color = if (delivery.balanceDueMinor > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                            large = true
                        )
                    }
                    if (delivery.notes.isNotBlank()) {
                        Text("Notes: ${delivery.notes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (delivery.status == "REVERSED" && delivery.reversalReason.isNotBlank()) {
                        Text("Reversal Reason: ${delivery.reversalReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = {
                        val file = PdfDocumentGenerator.generateDeliveryOrInvoicePdf(context, business, delivery, asTaxInvoice = false)
                        PdfDocumentGenerator.shareFile(context, file, "application/pdf", "Share Delivery Note PDF")
                    },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("export_delivery_pdf_btn")
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delivery PDF")
                }
                FilledTonalButton(
                    onClick = {
                        val file = PdfDocumentGenerator.generateDeliveryOrInvoicePdf(context, business, delivery, asTaxInvoice = true)
                        PdfDocumentGenerator.shareFile(context, file, "application/pdf", "Share Tax Invoice PDF")
                    },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("export_invoice_pdf_btn")
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Invoice PDF")
                }
            }
        }

        if (delivery.status != "REVERSED" && delivery.balanceDueMinor > 0L && customer != null) {
            item {
                Button(
                    onClick = { showPaymentDialog = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("delivery_record_payment_btn")
                ) {
                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Record Payment for ${delivery.invoiceNumber}")
                }
            }
        }

        item { SectionHeader(title = "Delivered Items & Batches (${delivery.items.size})") }

        items(delivery.items) { line ->
            val lineProduct = data.products.firstOrNull { it.id == line.productId }
            val qtyDisplay = PackConverter.formatStock(
                baseUnits = line.quantity,
                unitsPerPack = lineProduct?.unitsPerPack ?: 0L,
                packName = lineProduct?.packUnit ?: "",
                baseUnitName = line.unit
            )
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(line.productName, style = MaterialTheme.typography.titleSmall)
                        MonoCodeText("Batch ${line.batchNumber} • Qty $qtyDisplay • Tax ${line.taxCategory} (${MoneyMath.formatBpsAsPercent(line.taxRateBps.toInt())})")
                        Text(
                            "Price ${MoneyMath.formatMinor(line.unitPriceMinor, sym)}" +
                                if (line.discountBps > 0L) " • Disc ${MoneyMath.formatBpsAsPercent(line.discountBps.toInt())}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    MoneyText(MoneyMath.formatMinor(line.lineTotalMinor, sym))
                }
            }
        }

        if (data.isAdminOrOwner && delivery.status != "REVERSED") {
            item {
                OutlinedButton(
                    onClick = { showReverseDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("reverse_delivery_btn")
                ) {
                    Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Reverse Delivery & Restore Stock (Audit Logged)")
                }
            }
        }
    }

    if (showReverseDialog) {
        AlertDialog(
            onDismissRequest = { showReverseDialog = false },
            title = { Text("Reverse ${delivery.deliveryNumber}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This restores exact batch quantities via the stock movement ledger, adjusts the customer balance, and writes an immutable audit log.")
                    OutlinedTextField(
                        value = reverseReason,
                        onValueChange = { reverseReason = it },
                        label = { Text("Mandatory Reversal Reason *") },
                        placeholder = { Text("e.g. Shop closed, goods returned undelivered") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.reverseDelivery(delivery, reverseReason) { showReverseDialog = false }
                    },
                    enabled = !busy && reverseReason.trim().length >= 3,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Reverse Delivery")
                }
            },
            dismissButton = { TextButton(onClick = { showReverseDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPaymentDialog && customer != null) {
        QuickDeliveryPaymentDialog(
            customer = customer,
            delivery = delivery,
            currencySymbol = sym,
            busy = busy,
            onDismiss = { showPaymentDialog = false },
            onSave = { amt, method, ref, notes ->
                viewModel.recordPayment(
                    customer = customer,
                    targetDelivery = delivery,
                    amountMinor = amt,
                    method = method,
                    reference = ref,
                    notes = notes,
                    idempotencyKey = UUID.randomUUID().toString(),
                    onDone = { showPaymentDialog = false }
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickDeliveryPaymentDialog(
    customer: Customer,
    delivery: Delivery,
    currencySymbol: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Long, PaymentMethod, String, String) -> Unit
) {
    var amountText by remember { mutableStateOf(MoneyMath.minorToEditableMajor(delivery.balanceDueMinor)) }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var methodExpanded by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Payment • ${delivery.invoiceNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Shop: ${customer.name} • Remaining: ${MoneyMath.formatMinor(delivery.balanceDueMinor, currencySymbol)}", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($currencySymbol) *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                ExposedDropdownMenuBox(expanded = methodExpanded, onExpandedChange = { methodExpanded = it }) {
                    OutlinedTextField(
                        value = method.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Payment Method") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = methodExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = methodExpanded, onDismissRequest = { methodExpanded = false }) {
                        PaymentMethod.entries.forEach { m ->
                            DropdownMenuItem(text = { Text(m.label) }, onClick = { method = m; methodExpanded = false })
                        }
                    }
                }
                OutlinedTextField(value = reference, onValueChange = { reference = it }, label = { Text("Receipt / Reference #") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = MoneyMath.parseMajorToMinor(amountText) ?: 0L
                    if (amt > 0L) onSave(amt, method, reference, notes)
                },
                enabled = !busy && (MoneyMath.parseMajorToMinor(amountText) ?: 0L) > 0L
            ) {
                Text("Save Payment")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
