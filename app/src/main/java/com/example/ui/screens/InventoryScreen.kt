package com.example.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.Batch
import com.example.data.Product
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import com.example.domain.PdfDocumentGenerator
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MoneyText
import com.example.ui.components.MonoCodeText
import com.example.ui.components.SearchInputBar
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard

@Composable
fun InventoryScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean
) {
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    val now = System.currentTimeMillis()
    val dayMs = 86_400_000L

    var tabIndex by remember { mutableIntStateOf(0) } // 0=Products, 1=Batches, 2=Ledger
    var search by remember { mutableStateOf("") }
    var filterLowStock by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }

    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var showCreateProduct by remember { mutableStateOf(false) }
    var receiveTargetProduct by remember { mutableStateOf<Product?>(null) }
    var adjustTargetBatch by remember { mutableStateOf<Pair<Product, Batch>?>(null) }
    var showBarcodeLookup by remember { mutableStateOf(false) }

    val filteredProducts = remember(data.products, search, filterLowStock, showArchived) {
        data.products.filter { p ->
            (showArchived || !p.archived) &&
                (!filterLowStock || p.currentStock <= p.minStockLevel) &&
                (search.isBlank() ||
                    p.name.contains(search, ignoreCase = true) ||
                    p.sku.contains(search, ignoreCase = true) ||
                    p.barcode.contains(search, ignoreCase = true) ||
                    p.category.contains(search, ignoreCase = true))
        }
    }

    val filteredBatches = remember(data.batches, search) {
        data.batches.filter { b ->
            search.isBlank() ||
                b.productName.contains(search, ignoreCase = true) ||
                b.batchNumber.contains(search, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (data.isAdminOrOwner && tabIndex == 0) {
                FloatingActionButton(
                    onClick = { showCreateProduct = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_product_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add product")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .testTag("inventory_screen"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Products", "Batches", "Ledger").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = tabIndex == idx,
                        onClick = { tabIndex = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3)
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            SearchInputBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = if (tabIndex == 0) "Search name, SKU, barcode..." else "Search batch or product...",
                testTag = "inventory_search_input",
                trailingContent = {
                    IconButton(onClick = { showBarcodeLookup = true }) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan or enter barcode")
                    }
                }
            )

            if (tabIndex == 0) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = filterLowStock,
                            onClick = { filterLowStock = !filterLowStock },
                            label = { Text("Low Stock") }
                        )
                    }
                    if (data.isAdminOrOwner) {
                        item {
                            FilterChip(
                                selected = showArchived,
                                onClick = { showArchived = !showArchived },
                                label = { Text("Include Archived") }
                            )
                        }
                    }
                }
            }

            when (tabIndex) {
                0 -> {
                    if (filteredProducts.isEmpty()) {
                        EmptyStateCard(
                            icon = Icons.Outlined.Inventory2,
                            title = "No matching products",
                            subtitle = if (data.isAdminOrOwner) "Add products to your catalog, then receive batches to build ledger-verified stock." else "No products match your search.",
                            actionLabel = if (data.isAdminOrOwner) "Add Product" else null,
                            onAction = if (data.isAdminOrOwner) { { showCreateProduct = true } } else null
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            items(filteredProducts, key = { it.id }) { prod ->
                                val prodBatches = data.batches.filter { it.productId == prod.id && it.remainingQty > 0L }
                                val sellableQty = prodBatches.filter {
                                    it.status == "ACTIVE" && !FefoAllocator.isBatchExpired(it.expiryEpochMillis, now)
                                }.sumOf { it.remainingQty }
                                val isLow = sellableQty <= prod.minStockLevel

                                StockCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(prod.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    MonoCodeText(prod.sku, color = MaterialTheme.colorScheme.primary)
                                                    if (prod.barcode.isNotBlank()) MonoCodeText("• ${prod.barcode}")
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                MoneyText(MoneyMath.formatMinor(prod.sellingPriceMinor, sym))
                                                Text("per ${prod.unit}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                StatusPill(
                                                    text = "Sellable: $sellableQty ${prod.unit}",
                                                    containerColor = if (isLow) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                                    contentColor = if (isLow) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                if (prod.taxExempt) {
                                                    StatusPill("TAX EXEMPT", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (prod.archived) {
                                                    StatusPill("ARCHIVED", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                                }
                                            }
                                            if (data.isAdminOrOwner) {
                                                Row {
                                                    IconButton(onClick = { receiveTargetProduct = prod }) {
                                                        Icon(Icons.Outlined.AddBox, contentDescription = "Receive stock batch", tint = MaterialTheme.colorScheme.secondary)
                                                    }
                                                    IconButton(onClick = { editingProduct = prod }) {
                                                        Icon(Icons.Outlined.Edit, contentDescription = "Edit product")
                                                    }
                                                }
                                            }
                                        }
                                        if (data.isAdminOrOwner) {
                                            Text(
                                                "Cost: ${MoneyMath.formatMinor(prod.purchaseCostMinor, sym)} • Min Level: ${prod.minStockLevel} • Ledger Stock: ${prod.currentStock}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (filteredBatches.isEmpty()) {
                        EmptyStateCard(
                            icon = Icons.Outlined.Inventory2,
                            title = "No batches yet",
                            subtitle = "Receive stock on any product to create a FEFO-tracked batch."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            items(filteredBatches, key = { it.id }) { batch ->
                                val expired = FefoAllocator.isBatchExpired(batch.expiryEpochMillis, now)
                                val daysLeft = if (batch.expiryEpochMillis > 0L) ((batch.expiryEpochMillis - now) / dayMs) else null
                                val (pillLabel, pillBg, pillFg) = when {
                                    batch.remainingQty == 0L -> Triple("DEPLETED", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                                    expired || batch.status == "EXPIRED" -> Triple("EXPIRED • BLOCKED", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                    daysLeft != null && daysLeft <= 7 -> Triple("EXPIRES IN ${daysLeft}d", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                    daysLeft != null && daysLeft <= 15 -> Triple("EXPIRES IN ${daysLeft}d", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                    daysLeft != null && daysLeft <= 30 -> Triple("EXPIRES IN ${daysLeft}d", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                                    else -> Triple("FEFO ACTIVE", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                                }

                                StockCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(batch.productName, style = MaterialTheme.typography.titleSmall)
                                            MonoCodeText("Batch ${batch.batchNumber} • Exp: ${PdfDocumentGenerator.formatDate(batch.expiryEpochMillis)}")
                                            Text(
                                                "Remaining ${batch.remainingQty} of ${batch.receivedQty}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StatusPill(pillLabel, pillBg, pillFg)
                                            if (data.isAdminOrOwner && batch.remainingQty > 0L) {
                                                val parentProduct = data.products.firstOrNull { it.id == batch.productId }
                                                if (parentProduct != null) {
                                                    TextButton(onClick = { adjustTargetBatch = parentProduct to batch }) {
                                                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text("Adjust")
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

                2 -> {
                    if (data.stockMovements.isEmpty()) {
                        EmptyStateCard(
                            icon = Icons.Outlined.Inventory2,
                            title = "Stock ledger empty",
                            subtitle = "All stock receipts, deliveries, adjustments, and restocks appear here as an append-only ledger."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            items(data.stockMovements.take(100), key = { it.id }) { mov ->
                                val positive = mov.quantityDelta > 0L
                                StockCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(mov.productName, style = MaterialTheme.typography.titleSmall)
                                            MonoCodeText("${mov.movementType} • Batch ${mov.batchNumber.ifBlank { "—" }}")
                                            Text("${mov.reason} • by ${mov.actorName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = if (positive) "+${mov.quantityDelta}" else "${mov.quantityDelta}",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (positive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                            )
                                            MonoCodeText("Bal: ${mov.balanceAfter}")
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

    if (showCreateProduct || editingProduct != null) {
        ProductEditorDialog(
            existing = editingProduct,
            defaultUnit = business.defaultUnit,
            busy = busy,
            onDismiss = { showCreateProduct = false; editingProduct = null },
            onSave = { sku, barcode, name, desc, cat, unit, cost, price, minStock, exempt, archived ->
                val target = editingProduct
                if (target == null) {
                    viewModel.createProduct(sku, barcode, name, desc, cat, unit, cost, price, minStock, exempt) {
                        showCreateProduct = false
                    }
                } else {
                    viewModel.updateProduct(target, sku, barcode, name, desc, cat, unit, cost, price, minStock, exempt, archived) {
                        editingProduct = null
                    }
                }
            }
        )
    }

    receiveTargetProduct?.let { prod ->
        ReceiveBatchDialog(
            product = prod,
            busy = busy,
            onDismiss = { receiveTargetProduct = null },
            onConfirm = { batchNo, qty, cost, expiryDays, reason ->
                val nowMs = System.currentTimeMillis()
                val expiryMs = if (expiryDays > 0) nowMs + expiryDays * 86_400_000L else 0L
                viewModel.receiveStockBatch(prod, batchNo, qty, cost, nowMs, expiryMs, reason) {
                    receiveTargetProduct = null
                }
            }
        )
    }

    adjustTargetBatch?.let { (prod, batch) ->
        AdjustBatchDialog(
            product = prod,
            batch = batch,
            busy = busy,
            onDismiss = { adjustTargetBatch = null },
            onConfirm = { delta, movType, reason ->
                viewModel.adjustBatchStock(prod, batch, delta, movType, reason) {
                    adjustTargetBatch = null
                }
            }
        )
    }

    if (showBarcodeLookup) {
        var codeInput by remember { mutableStateOf("") }
        val matched = data.products.firstOrNull {
            codeInput.isNotBlank() && (it.barcode.equals(codeInput.trim(), true) || it.sku.equals(codeInput.trim(), true))
        }
        AlertDialog(
            onDismissRequest = { showBarcodeLookup = false },
            title = { Text("Barcode / SKU Scanner Lookup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Scan with a Bluetooth/USB warehouse barcode scanner or type a barcode/SKU below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        label = { Text("Barcode or SKU") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (matched != null) {
                        StockCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(matched.name, style = MaterialTheme.typography.titleSmall)
                                MonoCodeText("SKU: ${matched.sku} • Stock: ${matched.currentStock} ${matched.unit}")
                                MoneyText(MoneyMath.formatMinor(matched.sellingPriceMinor, sym))
                            }
                        }
                    } else if (codeInput.isNotBlank()) {
                        Text("No product matched '$codeInput'.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (matched != null) search = matched.sku
                    showBarcodeLookup = false
                }) { Text(if (matched != null) "Filter Product" else "Done") }
            }
        )
    }
}

@Composable
private fun ProductEditorDialog(
    existing: Product?,
    defaultUnit: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, Long, Long, Long, Boolean, Boolean) -> Unit
) {
    var sku by remember { mutableStateOf(existing?.sku ?: "") }
    var barcode by remember { mutableStateOf(existing?.barcode ?: "") }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "Beverages") }
    var unit by remember { mutableStateOf(existing?.unit ?: defaultUnit) }
    var costText by remember { mutableStateOf(existing?.let { MoneyMath.minorToEditableMajor(it.purchaseCostMinor) } ?: "") }
    var priceText by remember { mutableStateOf(existing?.let { MoneyMath.minorToEditableMajor(it.sellingPriceMinor) } ?: "") }
    var minStockText by remember { mutableStateOf(existing?.minStockLevel?.toString() ?: "10") }
    var taxExempt by remember { mutableStateOf(existing?.taxExempt ?: false) }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Product" else "Edit Product") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Product Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sku, onValueChange = { sku = it.uppercase() }, label = { Text("SKU *") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = barcode, onValueChange = { barcode = it }, label = { Text("Barcode") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = costText, onValueChange = { costText = it }, label = { Text("Purchase Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("Selling Price") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = minStockText, onValueChange = { minStockText = it }, label = { Text("Minimum Stock Level") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Tax Exempt Item", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = taxExempt, onCheckedChange = { taxExempt = it })
                }
                if (existing != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Archive Product", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = archived, onCheckedChange = { archived = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cost = MoneyMath.parseMajorToMinor(costText) ?: 0L
                    val price = MoneyMath.parseMajorToMinor(priceText) ?: 0L
                    val minStock = minStockText.toLongOrNull() ?: 0L
                    onSave(sku, barcode, name, desc, category, unit, cost, price, minStock, taxExempt, archived)
                },
                enabled = !busy && name.isNotBlank() && sku.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ReceiveBatchDialog(
    product: Product,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (batchNo: String, qty: Long, costMinor: Long, expiryDaysFromNow: Int, reason: String) -> Unit
) {
    var batchNo by remember { mutableStateOf("LOT-${(System.currentTimeMillis() % 10000)}") }
    var qtyText by remember { mutableStateOf("20") }
    var costText by remember { mutableStateOf(MoneyMath.minorToEditableMajor(product.purchaseCostMinor)) }
    var expiryDaysText by remember { mutableStateOf("90") }
    var reason by remember { mutableStateOf("Warehouse stock receipt") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receive Batch: ${product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = batchNo, onValueChange = { batchNo = it.uppercase() }, label = { Text("Batch Number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it }, label = { Text("Qty (${product.unit}) *") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = costText, onValueChange = { costText = it }, label = { Text("Unit Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = expiryDaysText,
                    onValueChange = { expiryDaysText = it },
                    label = { Text("Expires in Days (0 = non-perishable)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Receipt Reference / Note") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = qtyText.toLongOrNull() ?: 0L
                    val cost = MoneyMath.parseMajorToMinor(costText) ?: product.purchaseCostMinor
                    val expDays = expiryDaysText.toIntOrNull() ?: 0
                    if (qty > 0L) onConfirm(batchNo, qty, cost, expDays, reason)
                },
                enabled = !busy && (qtyText.toLongOrNull() ?: 0L) > 0L
            ) { Text("Receive Stock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AdjustBatchDialog(
    product: Product,
    batch: Batch,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (delta: Long, movType: String, reason: String) -> Unit
) {
    var deltaText by remember { mutableStateOf("-1") }
    var isExpiredRemoval by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Batch ${batch.batchNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Current batch remaining: ${batch.remainingQty} ${product.unit}", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Mark as Expired Stock Removal", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = isExpiredRemoval,
                        onCheckedChange = {
                            isExpiredRemoval = it
                            if (it) {
                                deltaText = "-${batch.remainingQty}"
                                if (reason.isBlank()) reason = "Expired batch write-off"
                            }
                        }
                    )
                }
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it },
                    label = { Text("Quantity Delta (e.g. -5 or +3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Mandatory Reason *") },
                    placeholder = { Text("Cycle count variance, damaged carton, expired...") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val delta = deltaText.toLongOrNull() ?: 0L
                    if (delta != 0L && reason.trim().length >= 3) {
                        onConfirm(delta, if (isExpiredRemoval) "EXPIRED_REMOVAL" else "ADJUSTMENT", reason)
                    }
                },
                enabled = !busy && (deltaText.toLongOrNull() ?: 0L) != 0L && reason.trim().length >= 3
            ) { Text("Commit Ledger") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
