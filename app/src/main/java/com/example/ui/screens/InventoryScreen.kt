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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.Batch
import com.example.data.Product
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import com.example.domain.PackConverter
import com.example.domain.PdfDocumentGenerator
import com.example.domain.StockReconciler
import com.example.domain.TaxCategory
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExpiryDateHelper
import com.example.ui.components.ExpiryDatePickerField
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
    val stockCountState by viewModel.stockCountState.collectAsStateWithLifecycle()
    if (stockCountState.isOpen) {
        StockCountScreen(
            data = data,
            state = stockCountState,
            viewModel = viewModel
        )
        return
    }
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
    var showBarcodeSearchScanner by remember { mutableStateOf(false) }
    var showBarcodeReceiveScanner by remember { mutableStateOf(false) }
    var showReconciliationDialog by remember { mutableStateOf(false) }

    // FIX 3: Reconcile Product.currentStock vs sum of remainingQty across batches for Owner/Admin
    val reconcileReport = remember(data.products, data.batches, now) {
        StockReconciler.reconcile(data.products, data.batches, now)
    }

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
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.inventory_add_product))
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
                val tabs = listOf(
                    stringResource(R.string.inventory_tab_products),
                    stringResource(R.string.inventory_tab_batches),
                    stringResource(R.string.inventory_tab_ledger)
                )
                tabs.forEachIndexed { idx, label ->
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
                placeholder = stringResource(
                    if (tabIndex == 0) R.string.inventory_search_products else R.string.inventory_search_batches
                ),
                testTag = "inventory_search_input",
                trailingContent = {
                    IconButton(
                        onClick = { showBarcodeSearchScanner = true },
                        modifier = Modifier.testTag("inventory_scan_search_btn")
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.scanner_title_search))
                    }
                }
            )

            // FIX 3: Prominent Stock Reconciliation mismatch alert for Owner/Admin
            if (data.isAdminOrOwner && !reconcileReport.isHealthy) {
                StockCard(
                    onClick = { showReconciliationDialog = true },
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    borderColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().testTag("stock_mismatch_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.inventory_reconcile_mismatch_banner, reconcileReport.mismatches.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (tabIndex == 0) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = filterLowStock,
                            onClick = { filterLowStock = !filterLowStock },
                            label = { Text(stringResource(R.string.inventory_filter_low_stock)) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = stockCountState.entries.isNotEmpty(),
                            onClick = { viewModel.openStockCount() },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Checklist,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(stringResource(R.string.stock_count_btn)) },
                            modifier = Modifier.testTag("inventory_stock_count_btn")
                        )
                    }
                    if (data.isAdminOrOwner) {
                        item {
                            FilterChip(
                                selected = showArchived,
                                onClick = { showArchived = !showArchived },
                                label = { Text(stringResource(R.string.inventory_filter_archived)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { showBarcodeReceiveScanner = true },
                                leadingIcon = { Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text(stringResource(R.string.inventory_scan_receive)) },
                                modifier = Modifier.testTag("inventory_scan_receive_chip")
                            )
                        }
                        item {
                            FilterChip(
                                selected = !reconcileReport.isHealthy,
                                onClick = { showReconciliationDialog = true },
                                leadingIcon = { Icon(Icons.Outlined.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text(stringResource(R.string.inventory_reconcile_btn)) },
                                modifier = Modifier.testTag("inventory_reconcile_chip")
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
                            actionLabel = if (data.isAdminOrOwner) stringResource(R.string.inventory_add_product) else null,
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
                                val taxCat = prod.parsedTaxCategory()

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
                                                val sellableDisplay = PackConverter.formatStock(
                                                    baseUnits = sellableQty,
                                                    unitsPerPack = prod.unitsPerPack,
                                                    packName = prod.packUnit,
                                                    baseUnitName = prod.unit
                                                )
                                                StatusPill(
                                                    text = "Sellable: $sellableDisplay",
                                                    containerColor = if (isLow) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                                    contentColor = if (isLow) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                if (taxCat != TaxCategory.STANDARD) {
                                                    val taxLabel = if (taxCat == TaxCategory.CUSTOM) {
                                                        val rate = if (prod.customTaxRateBps > 0L) prod.customTaxRateBps else business.customTaxRateBps
                                                        "TAX ${MoneyMath.formatBpsAsPercent(rate.toInt())}"
                                                    } else {
                                                        taxCat.name.replace("_", " ")
                                                    }
                                                    StatusPill(taxLabel, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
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
                                            val ledgerDisplay = PackConverter.formatStock(
                                                baseUnits = prod.currentStock,
                                                unitsPerPack = prod.unitsPerPack,
                                                packName = prod.packUnit,
                                                baseUnitName = prod.unit
                                            )
                                            Text(
                                                "Cost: ${MoneyMath.formatMinor(prod.purchaseCostMinor, sym)} • Min Level: ${prod.minStockLevel} • Ledger Stock: $ledgerDisplay",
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

                                val parentProduct = data.products.firstOrNull { it.id == batch.productId }
                                StockCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(batch.productName, style = MaterialTheme.typography.titleSmall)
                                            MonoCodeText("Batch ${batch.batchNumber} • Exp: ${PdfDocumentGenerator.formatDate(batch.expiryEpochMillis)}")
                                            val remainingText = if (parentProduct != null) {
                                                PackConverter.formatStock(
                                                    baseUnits = batch.remainingQty,
                                                    unitsPerPack = parentProduct.unitsPerPack,
                                                    packName = parentProduct.packUnit,
                                                    baseUnitName = parentProduct.unit
                                                )
                                            } else {
                                                batch.remainingQty.toString()
                                            }
                                            val receivedText = if (parentProduct != null) {
                                                PackConverter.formatStock(
                                                    baseUnits = batch.receivedQty,
                                                    unitsPerPack = parentProduct.unitsPerPack,
                                                    packName = parentProduct.packUnit,
                                                    baseUnitName = parentProduct.unit
                                                )
                                            } else {
                                                batch.receivedQty.toString()
                                            }
                                            Text(
                                                "Remaining $remainingText of $receivedText",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StatusPill(pillLabel, pillBg, pillFg)
                                            if (data.isAdminOrOwner && batch.remainingQty > 0L && parentProduct != null) {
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
            currencySymbol = sym,
            businessStandardRateBps = business.taxRateBps.toInt(),
            businessCustomRateBps = business.customTaxRateBps.toInt(),
            busy = busy,
            onDismiss = { showCreateProduct = false; editingProduct = null },
            onSave = { sku, barcode, name, desc, cat, unit, cost, price, minStock, taxCategory, customRateBps, archived, packUnit, unitsPerPack ->
                val target = editingProduct
                val isExempt = taxCategory == TaxCategory.EXEMPT
                if (target == null) {
                    viewModel.createProduct(
                        sku = sku,
                        barcode = barcode,
                        name = name,
                        description = desc,
                        category = cat,
                        unit = unit,
                        purchaseCostMinor = cost,
                        sellingPriceMinor = price,
                        minStockLevel = minStock,
                        taxExempt = isExempt,
                        taxCategory = taxCategory.name,
                        customTaxRateBps = customRateBps,
                        packUnit = packUnit,
                        unitsPerPack = unitsPerPack
                    ) {
                        showCreateProduct = false
                    }
                } else {
                    viewModel.updateProduct(
                        product = target,
                        sku = sku,
                        barcode = barcode,
                        name = name,
                        description = desc,
                        category = cat,
                        unit = unit,
                        purchaseCostMinor = cost,
                        sellingPriceMinor = price,
                        minStockLevel = minStock,
                        taxExempt = isExempt,
                        archived = archived,
                        taxCategory = taxCategory.name,
                        customTaxRateBps = customRateBps,
                        packUnit = packUnit,
                        unitsPerPack = unitsPerPack
                    ) {
                        editingProduct = null
                    }
                }
            }
        )
    }

    receiveTargetProduct?.let { prod ->
        ReceiveBatchDialog(
            product = prod,
            dateFormat = business.dateFormat,
            busy = busy,
            onDismiss = { receiveTargetProduct = null },
            onConfirm = { batchNo, qty, cost, expiryMs, reason ->
                val nowMs = System.currentTimeMillis()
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

    // FIX 7: CameraX + ML Kit barcode scanner for product search
    if (showBarcodeSearchScanner) {
        BarcodeScannerDialog(
            title = stringResource(R.string.scanner_title_search),
            subtitle = "Point the camera at a barcode, or use a Bluetooth/USB scanner or keyboard input.",
            onBarcodeScanned = { code ->
                showBarcodeSearchScanner = false
                search = code
                val matched = data.products.firstOrNull {
                    it.barcode.equals(code, ignoreCase = true) || it.sku.equals(code, ignoreCase = true)
                }
                if (matched != null) {
                    val matchedStock = PackConverter.formatStock(
                        baseUnits = matched.currentStock,
                        unitsPerPack = matched.unitsPerPack,
                        packName = matched.packUnit,
                        baseUnitName = matched.unit
                    )
                    viewModel.showMessage("Matched ${matched.name} (${matched.sku}) — stock: $matchedStock")
                } else {
                    viewModel.showMessage("No product matched barcode '$code'.", isError = true)
                }
            },
            onDismiss = { showBarcodeSearchScanner = false }
        )
    }

    // FIX 7: CameraX + ML Kit barcode scanner for stock receiving
    if (showBarcodeReceiveScanner) {
        BarcodeScannerDialog(
            title = stringResource(R.string.scanner_title_receive),
            subtitle = "Scan a product barcode to open batch receiving directly.",
            onBarcodeScanned = { code ->
                showBarcodeReceiveScanner = false
                val matched = data.products.firstOrNull {
                    !it.archived && (it.barcode.equals(code, ignoreCase = true) || it.sku.equals(code, ignoreCase = true))
                }
                if (matched != null) {
                    receiveTargetProduct = matched
                } else {
                    viewModel.showMessage("No active product found for barcode '$code'.", isError = true)
                }
            },
            onDismiss = { showBarcodeReceiveScanner = false }
        )
    }

    // FIX 3: Stock reconciliation report dialog for Owner/Admin
    if (showReconciliationDialog) {
        AlertDialog(
            onDismissRequest = { showReconciliationDialog = false },
            title = { Text(stringResource(R.string.inventory_reconcile_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (reconcileReport.isHealthy) {
                        Text(
                            stringResource(R.string.inventory_reconcile_ok, reconcileReport.checkedProducts),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    } else {
                        Text(
                            stringResource(R.string.inventory_reconcile_mismatch_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        reconcileReport.mismatches.forEach { item ->
                            StockCard(
                                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${item.productName} (${item.sku})", style = MaterialTheme.typography.titleSmall)
                                    MonoCodeText("Product.currentStock = ${item.recordedCurrentStock} | Batch Sum = ${item.sumOfBatchRemaining}")
                                    Text(
                                        "Variance: ${if (item.delta > 0) "+${item.delta}" else "${item.delta}"} • Sellable batches: ${item.sellableBatchRemaining}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showReconciliationDialog = false }) {
                    Text(stringResource(R.string.action_done))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductEditorDialog(
    existing: Product?,
    defaultUnit: String,
    currencySymbol: String,
    businessStandardRateBps: Int,
    businessCustomRateBps: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, Long, Long, Long, TaxCategory, Long, Boolean, String, Long) -> Unit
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
    var taxCategory by remember { mutableStateOf(existing?.parsedTaxCategory() ?: TaxCategory.STANDARD) }
    var taxExpanded by remember { mutableStateOf(false) }
    var customRateText by remember {
        mutableStateOf(
            existing?.customTaxRateBps?.takeIf { it > 0L }?.let { (it / 100.0).toString().removeSuffix(".0") } ?: ""
        )
    }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var soldInPacks by remember { mutableStateOf(existing?.hasPackUnit() ?: false) }
    var packUnit by remember { mutableStateOf(existing?.packUnit ?: "") }
    var unitsPerPackText by remember {
        mutableStateOf(existing?.unitsPerPack?.takeIf { it > 0L }?.toString() ?: "")
    }
    var showBarcodeScanner by remember { mutableStateOf(false) }

    val cleanPackUnit = packUnit.trim()
    val parsedUnitsPerPack = unitsPerPackText.trim().toLongOrNull()
    val packUnitNameErrorRes: Int? = if (!soldInPacks) {
        null
    } else when {
        cleanPackUnit.isEmpty() -> R.string.product_pack_both_or_neither
        cleanPackUnit.length > PackConverter.MAX_PACK_UNIT_LENGTH -> R.string.product_pack_unit_too_long
        else -> null
    }
    val unitsPerPackErrorRes: Int? = if (!soldInPacks) {
        null
    } else when {
        unitsPerPackText.isBlank() -> R.string.product_pack_both_or_neither
        parsedUnitsPerPack == null ||
            parsedUnitsPerPack !in PackConverter.MIN_UNITS_PER_PACK..PackConverter.MAX_UNITS_PER_PACK ->
            R.string.product_units_per_pack_range
        else -> null
    }
    val packConfigValid = !soldInPacks ||
        (packUnitNameErrorRes == null && unitsPerPackErrorRes == null &&
            PackConverter.isValidPackConfig(cleanPackUnit, parsedUnitsPerPack ?: 0L))

    val parsedSellingMinor = MoneyMath.parseMajorToMinor(priceText)
    val packPriceMinor = if (
        soldInPacks &&
        parsedUnitsPerPack != null &&
        parsedUnitsPerPack in PackConverter.MIN_UNITS_PER_PACK..PackConverter.MAX_UNITS_PER_PACK &&
        parsedSellingMinor != null &&
        parsedSellingMinor > 0L
    ) {
        runCatching { Math.multiplyExact(parsedSellingMinor, parsedUnitsPerPack) }.getOrNull()
    } else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.inventory_add_product else R.string.inventory_edit_product)) },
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
                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it },
                    label = { Text("Barcode") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showBarcodeScanner = true }) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.scanner_title_assign))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = costText, onValueChange = { costText = it }, label = { Text("Purchase Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("Selling Price") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = minStockText, onValueChange = { minStockText = it }, label = { Text("Minimum Stock Level") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())

                // FIX 9: Per-product TaxCategory selector (STANDARD, ZERO_RATED, EXEMPT, CUSTOM)
                ExposedDropdownMenuBox(expanded = taxExpanded, onExpandedChange = { taxExpanded = it }) {
                    val catDisplay = when (taxCategory) {
                        TaxCategory.STANDARD -> "${taxCategory.label} (${MoneyMath.formatBpsAsPercent(businessStandardRateBps)})"
                        TaxCategory.CUSTOM -> "${taxCategory.label} (default ${MoneyMath.formatBpsAsPercent(businessCustomRateBps)})"
                        else -> taxCategory.label
                    }
                    OutlinedTextField(
                        value = catDisplay,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.inventory_tax_category_label)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = taxExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = taxExpanded, onDismissRequest = { taxExpanded = false }) {
                        TaxCategory.entries.forEach { tc ->
                            DropdownMenuItem(
                                text = { Text(tc.label) },
                                onClick = { taxCategory = tc; taxExpanded = false }
                            )
                        }
                    }
                }

                if (taxCategory == TaxCategory.CUSTOM) {
                    OutlinedTextField(
                        value = customRateText,
                        onValueChange = { customRateText = it },
                        label = { Text(stringResource(R.string.inventory_custom_rate_label)) },
                        placeholder = { Text(MoneyMath.formatBpsAsPercent(businessCustomRateBps)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.product_sold_in_packs_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        if (soldInPacks) {
                            Text(
                                text = stringResource(
                                    R.string.product_sold_in_packs_hint,
                                    unit.trim().ifBlank { defaultUnit }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = soldInPacks,
                        onCheckedChange = { enabled ->
                            soldInPacks = enabled
                            if (!enabled) {
                                packUnit = ""
                                unitsPerPackText = ""
                            }
                        },
                        modifier = Modifier.testTag("product_sold_in_packs_switch")
                    )
                }

                if (soldInPacks) {
                    OutlinedTextField(
                        value = packUnit,
                        onValueChange = { packUnit = it.take(PackConverter.MAX_PACK_UNIT_LENGTH) },
                        label = { Text(stringResource(R.string.product_pack_unit_label)) },
                        singleLine = true,
                        isError = packUnitNameErrorRes != null,
                        supportingText = packUnitNameErrorRes?.let { errId ->
                            { Text(stringResource(errId)) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("product_pack_unit_input")
                    )
                    OutlinedTextField(
                        value = unitsPerPackText,
                        onValueChange = { unitsPerPackText = it },
                        label = { Text(stringResource(R.string.product_units_per_pack_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = unitsPerPackErrorRes != null,
                        supportingText = unitsPerPackErrorRes?.let { errId ->
                            { Text(stringResource(errId)) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("product_units_per_pack_input")
                    )
                    if (packPriceMinor != null && parsedSellingMinor != null && parsedUnitsPerPack != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("product_pack_price_preview")
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.product_pack_price_preview,
                                    MoneyMath.formatMinor(packPriceMinor, currencySymbol),
                                    MoneyMath.formatMinor(parsedSellingMinor, currencySymbol),
                                    parsedUnitsPerPack
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                    if (existing != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("product_pack_edit_warning")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(
                                        R.string.product_pack_edit_warning,
                                        unit.trim().ifBlank { existing.unit }
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                } else if (existing != null && existing.hasPackUnit()) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("product_pack_edit_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.product_pack_edit_warning,
                                    unit.trim().ifBlank { existing.unit }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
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
                    val customRate = if (taxCategory == TaxCategory.CUSTOM && customRateText.isNotBlank()) {
                        (MoneyMath.parsePercentToBps(customRateText) ?: 0).toLong()
                    } else 0L
                    val finalPackUnit = if (soldInPacks) cleanPackUnit else ""
                    val finalUnitsPerPack = if (soldInPacks) (parsedUnitsPerPack ?: 0L) else 0L
                    onSave(
                        sku, barcode, name, desc, category, unit, cost, price, minStock,
                        taxCategory, customRate, archived, finalPackUnit, finalUnitsPerPack
                    )
                },
                enabled = !busy && name.isNotBlank() && sku.isNotBlank() && packConfigValid,
                modifier = Modifier.testTag("save_product_btn")
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            title = stringResource(R.string.scanner_title_assign),
            onBarcodeScanned = { scanned ->
                barcode = scanned
                showBarcodeScanner = false
            },
            onDismiss = { showBarcodeScanner = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceiveBatchDialog(
    product: Product,
    dateFormat: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (batchNo: String, qty: Long, costMinor: Long, expiryEpochMillis: Long, reason: String) -> Unit
) {
    var batchNo by remember { mutableStateOf("LOT-${(System.currentTimeMillis() % 10000)}") }
    var usePackUnit by remember(product.id) { mutableStateOf(false) }
    var qtyText by remember(product.id) { mutableStateOf("20") }
    var costText by remember { mutableStateOf(MoneyMath.minorToEditableMajor(product.purchaseCostMinor)) }
    var expiryEpochMillis by remember(product.id) { mutableStateOf(ExpiryDateHelper.daysFromTodayEpoch(90)) }
    var reason by remember { mutableStateOf("Warehouse stock receipt") }

    val hasPack = product.hasPackUnit()
    val parsedEntry = remember(qtyText, usePackUnit, product.unitsPerPack) {
        if (qtyText.isBlank()) {
            Result.failure(IllegalArgumentException("blank"))
        } else {
            runCatching {
                val whole = PackConverter.parseWholeNonNegativeLong(qtyText, allowBlankAsZero = false)
                require(whole > 0L) { "zero" }
                val base = if (hasPack && usePackUnit) {
                    PackConverter.toBaseUnits(packs = whole, looseUnits = 0L, unitsPerPack = product.unitsPerPack)
                } else {
                    whole
                }
                whole to base
            }
        }
    }
    val validBaseQty = parsedEntry.getOrNull()?.second
    val enteredCount = parsedEntry.getOrNull()?.first
    val showQtyError = qtyText.isNotEmpty() && parsedEntry.isFailure
    val qtyErrorRes = when (parsedEntry.exceptionOrNull()) {
        is ArithmeticException -> R.string.pack_quantity_overflow
        else -> R.string.pack_positive_whole_required
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receive Batch: ${product.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = batchNo, onValueChange = { batchNo = it.uppercase() }, label = { Text("Batch Number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                if (hasPack) {
                    Text(
                        text = stringResource(R.string.pack_unit_selector_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("receive_unit_selector")
                    ) {
                        SegmentedButton(
                            selected = !usePackUnit,
                            onClick = { usePackUnit = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text(product.unit, maxLines = 1)
                        }
                        SegmentedButton(
                            selected = usePackUnit,
                            onClick = { usePackUnit = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text("${product.packUnit} (${product.unitsPerPack})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                val activeUnitLabel = if (hasPack && usePackUnit) product.packUnit else product.unit
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Qty ($activeUnitLabel) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = showQtyError,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("receive_qty_input")
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = {
                            Text(
                                if (hasPack) stringResource(R.string.pack_receive_cost_hint, product.unit)
                                else "Unit Cost"
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (showQtyError) {
                    Text(
                        text = stringResource(qtyErrorRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("receive_qty_error")
                    )
                } else if (hasPack && usePackUnit && enteredCount != null && validBaseQty != null) {
                    Text(
                        text = stringResource(
                            R.string.pack_live_preview,
                            enteredCount,
                            PackConverter.pluralizeUnit(enteredCount, product.packUnit),
                            validBaseQty,
                            PackConverter.pluralizeUnit(validBaseQty, product.unit)
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.testTag("receive_pack_preview")
                    )
                }

                ExpiryDatePickerField(
                    expiryEpochMillis = expiryEpochMillis,
                    onExpiryEpochMillisChange = { expiryEpochMillis = it },
                    dateFormat = dateFormat,
                    allowPastDates = false,
                    testTagPrefix = "receive_expiry_date"
                )
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Receipt Reference / Note") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = validBaseQty ?: return@Button
                    val cost = MoneyMath.parseMajorToMinor(costText) ?: product.purchaseCostMinor
                    if (qty > 0L) onConfirm(batchNo, qty, cost, expiryEpochMillis, reason)
                },
                enabled = !busy && (validBaseQty ?: 0L) > 0L && batchNo.isNotBlank(),
                modifier = Modifier.testTag("confirm_receive_batch_btn")
            ) { Text("Receive Stock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustBatchDialog(
    product: Product,
    batch: Batch,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (delta: Long, movType: String, reason: String) -> Unit
) {
    val hasPack = product.hasPackUnit()
    var isExpiredRemoval by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }

    // Non-pack state (existing signed delta behavior)
    var deltaText by remember { mutableStateOf("-1") }

    // Pack-enabled state: explicit Add/Remove direction + Base/Pack selector
    var isRemoval by remember(product.id) { mutableStateOf(true) }
    var usePackUnit by remember(product.id) { mutableStateOf(false) }
    var packAmountText by remember(product.id) { mutableStateOf("1") }

    val parsedPackSignedDelta: Result<Pair<Long, Long>> = remember(
        hasPack, isExpiredRemoval, isRemoval, usePackUnit, packAmountText, product.unitsPerPack
    ) {
        if (!hasPack || isExpiredRemoval) {
            Result.failure(IllegalStateException("unused"))
        } else if (packAmountText.isBlank()) {
            Result.failure(IllegalArgumentException("blank"))
        } else {
            runCatching {
                val whole = PackConverter.parseWholeNonNegativeLong(packAmountText, allowBlankAsZero = false)
                require(whole > 0L) { "zero" }
                val baseAbs = if (usePackUnit) {
                    PackConverter.toBaseUnits(packs = whole, looseUnits = 0L, unitsPerPack = product.unitsPerPack)
                } else {
                    whole
                }
                val signed = if (isRemoval) -baseAbs else baseAbs
                whole to signed
            }
        }
    }

    val effectiveDelta: Long? = when {
        isExpiredRemoval -> -batch.remainingQty
        hasPack -> parsedPackSignedDelta.getOrNull()?.second
        else -> deltaText.toLongOrNull()?.takeIf { it != 0L }
    }
    val showPackAmountError = hasPack && !isExpiredRemoval && packAmountText.isNotEmpty() && parsedPackSignedDelta.isFailure
    val packAmountErrorRes = when (parsedPackSignedDelta.exceptionOrNull()) {
        is ArithmeticException -> R.string.pack_quantity_overflow
        else -> R.string.pack_positive_whole_required
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Batch ${batch.batchNumber}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val remainingFormatted = PackConverter.formatStock(
                    baseUnits = batch.remainingQty,
                    unitsPerPack = product.unitsPerPack,
                    packName = product.packUnit,
                    baseUnitName = product.unit
                )
                Text("Current batch remaining: $remainingFormatted", style = MaterialTheme.typography.bodySmall)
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

                if (hasPack && !isExpiredRemoval) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = isRemoval,
                            onClick = { isRemoval = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text(stringResource(R.string.pack_adjust_remove), maxLines = 1)
                        }
                        SegmentedButton(
                            selected = !isRemoval,
                            onClick = { isRemoval = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text(stringResource(R.string.pack_adjust_add), maxLines = 1)
                        }
                    }

                    Text(
                        text = stringResource(R.string.pack_unit_selector_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adjust_unit_selector")
                    ) {
                        SegmentedButton(
                            selected = !usePackUnit,
                            onClick = { usePackUnit = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text(product.unit, maxLines = 1)
                        }
                        SegmentedButton(
                            selected = usePackUnit,
                            onClick = { usePackUnit = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text("${product.packUnit} (${product.unitsPerPack})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    val activeUnitLabel = if (usePackUnit) product.packUnit else product.unit
                    OutlinedTextField(
                        value = packAmountText,
                        onValueChange = { packAmountText = it },
                        label = { Text("Quantity ($activeUnitLabel) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = showPackAmountError,
                        supportingText = if (showPackAmountError) {
                            { Text(stringResource(packAmountErrorRes)) }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adjust_qty_input")
                    )

                    val enteredPair = parsedPackSignedDelta.getOrNull()
                    if (enteredPair != null) {
                        val (enteredCount, signedDelta) = enteredPair
                        val absBase = kotlin.math.abs(signedDelta)
                        if (usePackUnit) {
                            Text(
                                text = stringResource(
                                    R.string.pack_live_preview,
                                    enteredCount,
                                    PackConverter.pluralizeUnit(enteredCount, product.packUnit),
                                    absBase,
                                    PackConverter.pluralizeUnit(absBase, product.unit)
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.testTag("adjust_pack_preview")
                            )
                        }
                        val signedStr = if (signedDelta > 0L) "+$signedDelta" else "$signedDelta"
                        Text(
                            text = stringResource(
                                R.string.pack_adjust_delta_preview,
                                "$signedStr ${PackConverter.pluralizeUnit(absBase, product.unit)}"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = if (isExpiredRemoval) "-${batch.remainingQty}" else deltaText,
                        onValueChange = { deltaText = it },
                        enabled = !isExpiredRemoval,
                        label = { Text("Quantity Delta (e.g. -5 or +3)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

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
                    val delta = effectiveDelta ?: return@Button
                    if (delta != 0L && reason.trim().length >= 3) {
                        onConfirm(delta, if (isExpiredRemoval) "EXPIRED_REMOVAL" else "ADJUSTMENT", reason)
                    }
                },
                enabled = !busy && (effectiveDelta ?: 0L) != 0L && reason.trim().length >= 3,
                modifier = Modifier.testTag("confirm_adjust_batch_btn")
            ) { Text("Commit Ledger") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
