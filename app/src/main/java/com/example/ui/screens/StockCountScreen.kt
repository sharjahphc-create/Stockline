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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.data.Product
import com.example.domain.PackConverter
import com.example.domain.PdfDocumentGenerator
import com.example.domain.ShortagePlanResult
import com.example.domain.StockCountCalculator
import com.example.domain.StockCountDiffKind
import com.example.domain.StockCountDiffLine
import com.example.ui.StockCountPostStatus
import com.example.ui.StockCountState
import com.example.ui.StockCountStep
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoCodeText
import com.example.ui.components.SearchInputBar
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard
import kotlin.math.abs

@Composable
fun StockCountScreen(
    data: WorkspaceData,
    state: StockCountState,
    viewModel: StockLineViewModel
) {
    BackHandler(enabled = true) {
        if (state.isPosting) return@BackHandler
        if (state.step == StockCountStep.REVIEW) {
            viewModel.setStockCountStep(StockCountStep.COUNT)
        } else {
            viewModel.closeStockCount()
        }
    }

    when (state.step) {
        StockCountStep.COUNT -> StockCountEntryStep(
            data = data,
            state = state,
            viewModel = viewModel
        )
        StockCountStep.REVIEW -> StockCountReviewStep(
            data = data,
            state = state,
            viewModel = viewModel
        )
    }
}

@Composable
private fun StockCountEntryStep(
    data: WorkspaceData,
    state: StockCountState,
    viewModel: StockLineViewModel
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var selectedProductForCount by remember { mutableStateOf<Product?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val activeProducts = remember(data.products) {
        data.products.filter { !it.archived }.sortedBy { it.name.lowercase() }
    }
    val productById = remember(data.products) { data.products.associateBy { it.id } }

    val searchMatches = remember(activeProducts, search) {
        val q = search.trim()
        if (q.isEmpty()) emptyList()
        else activeProducts.filter { p ->
            p.name.contains(q, ignoreCase = true) ||
                p.sku.contains(q, ignoreCase = true) ||
                p.barcode.contains(q, ignoreCase = true)
        }
    }

    val draftProducts = remember(state.entries, productById) {
        state.entries.entries.mapNotNull { (productId, countedQty) ->
            val prod = productById[productId] ?: return@mapNotNull null
            prod to countedQty
        }.sortedBy { it.first.name.lowercase() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("stock_count_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(
                    onClick = { viewModel.closeStockCount() },
                    modifier = Modifier.testTag("stock_count_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.stock_count_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.stock_count_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { viewModel.setStockCountStep(StockCountStep.REVIEW) },
                enabled = draftProducts.isNotEmpty(),
                modifier = Modifier.testTag("stock_count_review_btn")
            ) {
                Text(stringResource(R.string.stock_count_review_btn, draftProducts.size))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { showScanner = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("stock_count_scan_btn")
            ) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.stock_count_scan_btn))
            }
            if (draftProducts.isNotEmpty()) {
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.testTag("stock_count_clear_btn")
                ) {
                    Text(stringResource(R.string.stock_count_clear_btn))
                }
            }
        }

        SearchInputBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = stringResource(R.string.stock_count_search_hint),
            testTag = "stock_count_search_input"
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (search.isNotBlank()) {
                item {
                    Text(
                        text = stringResource(R.string.stock_count_search_results),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (searchMatches.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.stock_count_no_barcode_match, search.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(searchMatches, key = { "search_${it.id}" }) { prod ->
                        val existingCount = state.entries[prod.id]
                        StockCard(
                            onClick = { selectedProductForCount = prod },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("stock_count_search_item_${prod.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(prod.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    MonoCodeText(prod.sku + if (prod.barcode.isNotBlank()) " • ${prod.barcode}" else "")
                                    val systemFormatted = PackConverter.formatStock(
                                        baseUnits = prod.currentStock,
                                        unitsPerPack = prod.unitsPerPack,
                                        packName = prod.packUnit,
                                        baseUnitName = prod.unit
                                    )
                                    Text(
                                        text = if (prod.hasPackUnit()) {
                                            "${stringResource(R.string.stock_count_system_qty, prod.currentStock, prod.unit)} ($systemFormatted)"
                                        } else {
                                            stringResource(R.string.stock_count_system_qty, prod.currentStock, prod.unit)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (existingCount != null) {
                                    StatusPill(
                                        text = stringResource(R.string.stock_count_counted_qty, existingCount, prod.unit),
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.stock_count_counted_section, draftProducts.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (draftProducts.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.Inventory2,
                        title = stringResource(R.string.stock_count_draft_empty_title),
                        subtitle = stringResource(R.string.stock_count_draft_empty_desc)
                    )
                }
            } else {
                items(draftProducts, key = { "draft_${it.first.id}" }) { (prod, countedQty) ->
                    val diff = countedQty - prod.currentStock
                    val diffText = when {
                        diff < 0L -> "$diff ${prod.unit}"
                        diff > 0L -> "+$diff ${prod.unit}"
                        else -> "0"
                    }
                    val (pillBg, pillFg) = when {
                        diff < 0L -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                        diff > 0L -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    StockCard(
                        onClick = { selectedProductForCount = prod },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stock_count_draft_item_${prod.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(prod.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                MonoCodeText(prod.sku)
                                Text(
                                    text = "${stringResource(R.string.stock_count_system_qty, prod.currentStock, prod.unit)} • ${stringResource(R.string.stock_count_counted_qty, countedQty, prod.unit)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (prod.hasPackUnit()) {
                                    Text(
                                        text = PackConverter.formatStock(
                                            baseUnits = countedQty,
                                            unitsPerPack = prod.unitsPerPack,
                                            packName = prod.packUnit,
                                            baseUnitName = prod.unit
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(text = diffText, containerColor = pillBg, contentColor = pillFg)
                                IconButton(onClick = { selectedProductForCount = prod }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = stringResource(R.string.stock_count_edit_cd)
                                    )
                                }
                                IconButton(onClick = { viewModel.removeStockCountLine(prod.id) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.stock_count_remove_cd)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showScanner) {
        BarcodeScannerDialog(
            title = stringResource(R.string.stock_count_scanner_title),
            subtitle = stringResource(R.string.stock_count_scanner_subtitle),
            onBarcodeScanned = { rawCode ->
                showScanner = false
                val code = rawCode.trim()
                val match = activeProducts.firstOrNull {
                    it.barcode.equals(code, ignoreCase = true) || it.sku.equals(code, ignoreCase = true)
                }
                if (match != null) {
                    selectedProductForCount = match
                } else {
                    viewModel.showMessage(
                        context.getString(R.string.stock_count_no_barcode_match, code),
                        isError = true
                    )
                }
            },
            onDismiss = { showScanner = false }
        )
    }

    selectedProductForCount?.let { target ->
        StockCountQuantityDialog(
            product = target,
            existingQty = state.entries[target.id],
            onSave = { qty ->
                viewModel.upsertStockCountLine(target.id, qty)
                selectedProductForCount = null
                search = ""
            },
            onDismiss = { selectedProductForCount = null }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.stock_count_clear_confirm_title)) },
            text = { Text(stringResource(R.string.stock_count_clear_confirm_body, draftProducts.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearStockCountDraft()
                        showClearConfirm = false
                    },
                    modifier = Modifier.testTag("stock_count_clear_confirm_btn")
                ) {
                    Text(stringResource(R.string.stock_count_clear_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun StockCountQuantityDialog(
    product: Product,
    existingQty: Long?,
    onSave: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val hasPack = product.hasPackUnit()
    val initialSplit = remember(product.id, existingQty) {
        if (hasPack && existingQty != null) {
            PackConverter.splitForDisplay(existingQty, product.unitsPerPack)
        } else null
    }

    var qtyText by remember(product.id, existingQty) {
        mutableStateOf(existingQty?.toString() ?: "")
    }
    var packsText by remember(product.id, existingQty) {
        mutableStateOf(initialSplit?.packs?.toString() ?: "")
    }
    var looseText by remember(product.id, existingQty) {
        mutableStateOf(initialSplit?.remainder?.toString() ?: "")
    }
    var showError by remember { mutableStateOf(false) }

    val parsedPackResult = remember(hasPack, packsText, looseText, product.unitsPerPack) {
        if (!hasPack) {
            Result.failure(IllegalStateException("no_pack"))
        } else if (packsText.isBlank() && looseText.isBlank()) {
            Result.failure(IllegalArgumentException("blank"))
        } else {
            runCatching {
                PackConverter.toBaseUnits(
                    packsInput = packsText,
                    looseUnitsInput = looseText,
                    unitsPerPack = product.unitsPerPack
                )
            }
        }
    }
    val packTotalBase = parsedPackResult.getOrNull()
    val packInputError = hasPack &&
        (showError || packsText.isNotEmpty() || looseText.isNotEmpty()) &&
        parsedPackResult.isFailure &&
        !(packsText.isBlank() && looseText.isBlank() && !showError)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stock_count_enter_qty_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(product.name, style = MaterialTheme.typography.titleMedium)
                MonoCodeText(product.sku)
                val systemBreakdown = if (hasPack) {
                    PackConverter.formatStock(
                        baseUnits = product.currentStock,
                        unitsPerPack = product.unitsPerPack,
                        packName = product.packUnit,
                        baseUnitName = product.unit
                    )
                } else null
                Text(
                    text = if (systemBreakdown != null) {
                        "${stringResource(R.string.stock_count_current_system_info, product.currentStock, product.unit)} ($systemBreakdown)"
                    } else {
                        stringResource(R.string.stock_count_current_system_info, product.currentStock, product.unit)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasPack) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = packsText,
                            onValueChange = { input ->
                                packsText = input
                                showError = false
                            },
                            label = { Text(stringResource(R.string.pack_input_packs_label, product.packUnit)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            isError = packInputError,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stock_count_packs_input")
                        )
                        OutlinedTextField(
                            value = looseText,
                            onValueChange = { input ->
                                looseText = input
                                showError = false
                            },
                            label = { Text(stringResource(R.string.pack_input_loose_label, product.unit)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            isError = packInputError,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stock_count_loose_input")
                        )
                    }
                    if (packInputError) {
                        val errRes = when (parsedPackResult.exceptionOrNull()) {
                            is ArithmeticException -> R.string.pack_quantity_overflow
                            else -> R.string.stock_count_pack_qty_invalid
                        }
                        Text(
                            text = stringResource(errRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("stock_count_pack_error")
                        )
                    } else if (packTotalBase != null) {
                        val breakdown = PackConverter.formatStock(
                            baseUnits = packTotalBase,
                            unitsPerPack = product.unitsPerPack,
                            packName = product.packUnit,
                            baseUnitName = product.unit
                        )
                        Text(
                            text = stringResource(
                                R.string.stock_count_pack_total_preview,
                                packTotalBase,
                                PackConverter.pluralizeUnit(packTotalBase, product.unit),
                                breakdown
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.testTag("stock_count_pack_preview")
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { input ->
                            qtyText = input
                            showError = false
                        },
                        label = { Text(stringResource(R.string.stock_count_counted_qty_label, product.unit)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = showError,
                        supportingText = if (showError) {
                            { Text(stringResource(R.string.stock_count_qty_invalid)) }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stock_count_qty_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (hasPack) {
                        val total = packTotalBase
                        if (total == null || total < 0L) {
                            showError = true
                        } else {
                            onSave(total)
                        }
                    } else {
                        val parsed = runCatching {
                            PackConverter.parseWholeNonNegativeLong(qtyText, allowBlankAsZero = false)
                        }.getOrNull()
                        if (parsed == null || parsed < 0L) {
                            showError = true
                        } else {
                            onSave(parsed)
                        }
                    }
                },
                modifier = Modifier.testTag("stock_count_save_qty_btn")
            ) {
                Text(
                    stringResource(
                        if (existingQty != null) R.string.stock_count_update_line else R.string.stock_count_save_line
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun StockCountReviewStep(
    data: WorkspaceData,
    state: StockCountState,
    viewModel: StockLineViewModel
) {
    val context = LocalContext.current
    var showPostConfirm by remember { mutableStateOf(false) }

    val liveSummary = remember(data.products, state.entries) {
        StockCountCalculator.computeSummary(data.products, state.entries)
    }

    // Keep posted/failed lines visible even after Firestore syncs updated currentStock.
    val reviewLines: List<StockCountDiffLine> = remember(liveSummary, state.lineStatuses, state.postedLineSnapshots) {
        val merged = linkedMapOf<String, StockCountDiffLine>()
        liveSummary.differences.forEach { line ->
            val status = state.lineStatuses[line.productId]
            merged[line.productId] = if (status == StockCountPostStatus.Posted) {
                state.postedLineSnapshots[line.productId] ?: line
            } else {
                line
            }
        }
        state.postedLineSnapshots.forEach { (productId, snapshot) ->
            if (state.lineStatuses.containsKey(productId) && !merged.containsKey(productId)) {
                merged[productId] = snapshot
            }
        }
        merged.values.sortedBy { it.productName.lowercase() }
    }

    val unpostedLiveDiffs = remember(liveSummary, state.lineStatuses) {
        liveSummary.differences.filter { state.lineStatuses[it.productId] != StockCountPostStatus.Posted }
    }
    val failedCount = remember(reviewLines, state.lineStatuses) {
        reviewLines.count { state.lineStatuses[it.productId] is StockCountPostStatus.Failed }
    }
    val allPosted = reviewLines.isNotEmpty() && unpostedLiveDiffs.isEmpty() && failedCount == 0

    val missingRequiredSurplusBatch = remember(unpostedLiveDiffs, data.batches, state.surplusTargetBatchIds) {
        unpostedLiveDiffs.any { line ->
            if (line.kind != StockCountDiffKind.SURPLUS) return@any false
            val productBatches = data.batches.filter { it.productId == line.productId }
            productBatches.isNotEmpty() && state.surplusTargetBatchIds[line.productId].isNullOrBlank()
        }
    }

    val countedTotal = maxOf(liveSummary.countedCount, state.entries.size)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("stock_count_review_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { viewModel.setStockCountStep(StockCountStep.COUNT) },
                enabled = !state.isPosting,
                modifier = Modifier.testTag("stock_count_review_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.stock_count_back_to_count)
                )
            }
            Text(
                text = stringResource(R.string.stock_count_review_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        StockCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("stock_count_summary_card"),
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.FactCheck,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.stock_count_review_summary, countedTotal, reviewLines.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!data.isAdminOrOwner) {
            StockCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stock_count_role_notice"),
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                borderColor = MaterialTheme.colorScheme.outline
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.stock_count_owner_admin_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (state.isPosting) {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val progress = if (state.totalToPost > 0) {
                        state.processedCount.toFloat() / state.totalToPost.toFloat()
                    } else 0f
                    Text(
                        text = stringResource(R.string.stock_count_posting_progress, state.processedCount, state.totalToPost),
                        style = MaterialTheme.typography.labelLarge
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (reviewLines.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.CheckCircle,
                title = stringResource(R.string.stock_count_no_differences_title),
                subtitle = stringResource(R.string.stock_count_no_differences_desc),
                actionLabel = stringResource(R.string.stock_count_back_to_count),
                onAction = { viewModel.setStockCountStep(StockCountStep.COUNT) }
            )
            Spacer(modifier = Modifier.weight(1f))
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(reviewLines, key = { it.productId }) { line ->
                    val product = data.products.firstOrNull { it.id == line.productId }
                    val productBatches = data.batches.filter { it.productId == line.productId }
                    StockCountReviewLineCard(
                        line = line,
                        product = product,
                        productBatches = productBatches,
                        selectedSurplusBatchId = state.surplusTargetBatchIds[line.productId],
                        status = state.lineStatuses[line.productId],
                        canEditBatchPicker = data.isAdminOrOwner && !state.isPosting,
                        onSelectSurplusBatch = { batchId ->
                            viewModel.selectSurplusTargetBatch(line.productId, batchId)
                        }
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider()
                    if (data.isAdminOrOwner && missingRequiredSurplusBatch) {
                        Text(
                            text = stringResource(R.string.stock_count_surplus_batch_required),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (allPosted) {
                        OutlinedButton(
                            onClick = { viewModel.clearStockCountDraft() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("stock_count_start_new_btn")
                        ) {
                            Text(stringResource(R.string.stock_count_start_new))
                        }
                    } else {
                        val buttonText = if (failedCount > 0 && unpostedLiveDiffs.isNotEmpty()) {
                            stringResource(R.string.stock_count_retry_failed_btn, unpostedLiveDiffs.size)
                        } else {
                            stringResource(R.string.stock_count_post_btn)
                        }
                        Button(
                            onClick = { showPostConfirm = true },
                            enabled = data.isAdminOrOwner &&
                                !state.isPosting &&
                                unpostedLiveDiffs.isNotEmpty() &&
                                !missingRequiredSurplusBatch,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("stock_count_post_btn")
                        ) {
                            Text(buttonText)
                        }
                    }
                }
            }
        }
    }

    if (showPostConfirm) {
        AlertDialog(
            onDismissRequest = { showPostConfirm = false },
            title = { Text(stringResource(R.string.stock_count_confirm_title)) },
            text = { Text(stringResource(R.string.stock_count_confirm_body, unpostedLiveDiffs.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        showPostConfirm = false
                        viewModel.postStockCountAdjustments(
                            reasonText = context.getString(R.string.stock_count_reason),
                            insufficientBatchFormatter = { req, avail ->
                                context.getString(R.string.stock_count_shortage_insufficient, req, avail)
                            },
                            noBatchesForSurplusMessage = context.getString(R.string.stock_count_surplus_no_batches),
                            selectSurplusBatchMessage = context.getString(R.string.stock_count_surplus_batch_required),
                            nothingToPostMessage = context.getString(R.string.stock_count_nothing_to_post),
                            allPostedFormatter = { count ->
                                context.getString(R.string.stock_count_all_posted_banner, count)
                            },
                            partialFailFormatter = { ok, fail ->
                                context.getString(R.string.stock_count_partial_failed_banner, ok, fail)
                            }
                        )
                    },
                    modifier = Modifier.testTag("stock_count_confirm_post_btn")
                ) {
                    Text(stringResource(R.string.stock_count_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPostConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StockCountReviewLineCard(
    line: StockCountDiffLine,
    product: Product?,
    productBatches: List<Batch>,
    selectedSurplusBatchId: String?,
    status: StockCountPostStatus?,
    canEditBatchPicker: Boolean,
    onSelectSurplusBatch: (String) -> Unit
) {
    val isShortage = line.kind == StockCountDiffKind.SHORTAGE
    val diffColor = if (isShortage) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
    val diffText = if (isShortage) "${line.difference} ${line.unit}" else "+${line.difference} ${line.unit}"
    val hasPack = product?.hasPackUnit() == true
    val diffPackBreakdown = if (hasPack && product != null) {
        val sign = if (isShortage) "-" else "+"
        val formattedAbs = PackConverter.formatStock(
            baseUnits = abs(line.difference),
            unitsPerPack = product.unitsPerPack,
            packName = product.packUnit,
            baseUnitName = product.unit
        )
        "$sign$formattedAbs"
    } else null
    val isPosted = status == StockCountPostStatus.Posted

    StockCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_count_review_item_${line.productId}"),
        borderColor = when (status) {
            is StockCountPostStatus.Failed -> MaterialTheme.colorScheme.error
            StockCountPostStatus.Posted -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.outlineVariant
        }
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(line.productName, style = MaterialTheme.typography.titleSmall)
                    MonoCodeText(line.sku)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = diffText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = diffColor
                    )
                    if (diffPackBreakdown != null) {
                        Text(
                            text = diffPackBreakdown,
                            style = MaterialTheme.typography.labelSmall,
                            color = diffColor
                        )
                    }
                    Text(
                        text = stringResource(
                            if (isShortage) R.string.stock_count_diff_shortage else R.string.stock_count_diff_surplus
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = diffColor
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.stock_count_system_qty, line.systemQty, line.unit),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasPack && product != null) {
                        Text(
                            text = PackConverter.formatStock(
                                baseUnits = line.systemQty,
                                unitsPerPack = product.unitsPerPack,
                                packName = product.packUnit,
                                baseUnitName = product.unit
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.stock_count_counted_qty, line.countedQty, line.unit),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    if (hasPack && product != null) {
                        Text(
                            text = PackConverter.formatStock(
                                baseUnits = line.countedQty,
                                unitsPerPack = product.unitsPerPack,
                                packName = product.packUnit,
                                baseUnitName = product.unit
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!isPosted) {
                if (isShortage) {
                    val plan = remember(productBatches, line.difference) {
                        StockCountCalculator.planShortageDeductions(productBatches, -line.difference)
                    }
                    when (plan) {
                        is ShortagePlanResult.Ready -> {
                            val planSummary = plan.slices.joinToString(", ") { "${it.batchNumber} (-${it.deductQty})" }
                            Text(
                                text = stringResource(R.string.stock_count_shortage_plan_prefix, planSummary),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        is ShortagePlanResult.InsufficientBatchStock -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(
                                        R.string.stock_count_shortage_insufficient,
                                        plan.requestedShortage,
                                        plan.availableInBatches
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                } else {
                    if (productBatches.isEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.stock_count_surplus_no_batches),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else if (canEditBatchPicker) {
                        val noExpiryLabel = stringResource(R.string.stock_count_no_expiry)
                        val sortedBatches = remember(productBatches) {
                            productBatches.sortedWith(
                                compareBy<Batch>(
                                    { it.expiryEpochMillis <= 0L },
                                    { if (it.expiryEpochMillis > 0L) it.expiryEpochMillis else Long.MAX_VALUE },
                                    { it.batchNumber.lowercase() }
                                )
                            )
                        }
                        var expanded by remember { mutableStateOf(false) }
                        val selectedBatch = sortedBatches.firstOrNull { it.id == selectedSurplusBatchId }
                        val selectedLabel = selectedBatch?.let { batch ->
                            val exp = if (batch.expiryEpochMillis > 0L) {
                                PdfDocumentGenerator.formatDate(batch.expiryEpochMillis)
                            } else noExpiryLabel
                            stringResource(R.string.stock_count_surplus_batch_option, batch.batchNumber, exp, batch.remainingQty)
                        } ?: ""

                        ExposedDropdownMenuBox(
                            expanded = expanded,
                            onExpandedChange = { expanded = !expanded }
                        ) {
                            OutlinedTextField(
                                value = selectedLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.stock_count_surplus_pick_batch)) },
                                placeholder = { Text(stringResource(R.string.stock_count_surplus_pick_placeholder)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("stock_count_surplus_batch_${line.productId}")
                            )
                            ExposedDropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                sortedBatches.forEach { batch ->
                                    val exp = if (batch.expiryEpochMillis > 0L) {
                                        PdfDocumentGenerator.formatDate(batch.expiryEpochMillis)
                                    } else noExpiryLabel
                                    val optionLabel = stringResource(
                                        R.string.stock_count_surplus_batch_option,
                                        batch.batchNumber,
                                        exp,
                                        batch.remainingQty
                                    )
                                    DropdownMenuItem(
                                        text = { Text(optionLabel) },
                                        onClick = {
                                            onSelectSurplusBatch(batch.id)
                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            status?.let { currentStatus ->
                when (currentStatus) {
                    StockCountPostStatus.Pending -> {
                        StatusPill(
                            text = stringResource(R.string.stock_count_status_pending),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StockCountPostStatus.Posting -> {
                        StatusPill(
                            text = stringResource(R.string.stock_count_status_posting),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    StockCountPostStatus.Posted -> {
                        StatusPill(
                            text = stringResource(R.string.stock_count_status_posted),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    is StockCountPostStatus.Failed -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.stock_count_status_failed, currentStatus.message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
