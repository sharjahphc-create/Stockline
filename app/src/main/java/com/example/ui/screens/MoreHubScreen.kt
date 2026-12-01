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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.AssignmentReturn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Factory
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Customer
import com.example.data.Delivery
import com.example.data.Product
import com.example.data.ProductReturn
import com.example.data.PurchaseOrderLineInput
import com.example.data.ReturnReasonType
import com.example.data.Supplier
import com.example.domain.MoneyMath
import com.example.domain.PdfDocumentGenerator
import com.example.domain.SpreadsheetExporter
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExpiryDateHelper
import com.example.ui.components.ExpiryDatePickerField
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.MoneyText
import com.example.ui.components.MonoCodeText
import com.example.ui.components.RoleBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard
import com.example.ui.theme.ThemeMode

private enum class MoreSection {
    HUB, REPORTS, SUPPLIERS, RETURNS, EMPLOYEES, AUDIT, BACKUPS, SETTINGS
}

@Composable
fun MoreHubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    onOpenWorkspaceSetup: () -> Unit,
    onSignOut: () -> Unit
) {
    val business = data.activeBusiness ?: return
    var activeSection by remember { mutableStateOf(MoreSection.HUB) }

    if (activeSection != MoreSection.HUB) {
        BackHandler { activeSection = MoreSection.HUB }
    }

    when (activeSection) {
        MoreSection.REPORTS -> if (data.isAdminOrOwner) {
            FinanceReportsSubScreen(data, viewModel, onBack = { activeSection = MoreSection.HUB })
        } else {
            activeSection = MoreSection.HUB
        }
        MoreSection.SUPPLIERS -> if (data.isAdminOrOwner) {
            SuppliersSubScreen(data, viewModel, busy, onBack = { activeSection = MoreSection.HUB })
        } else {
            activeSection = MoreSection.HUB
        }
        MoreSection.RETURNS -> ReturnsSubScreen(data, viewModel, busy, onBack = { activeSection = MoreSection.HUB })
        MoreSection.EMPLOYEES -> if (data.isAdminOrOwner) {
            EmployeesSubScreen(data, viewModel, busy, onBack = { activeSection = MoreSection.HUB })
        } else {
            activeSection = MoreSection.HUB
        }
        MoreSection.AUDIT -> if (data.isAdminOrOwner) {
            AuditLogSubScreen(data, onBack = { activeSection = MoreSection.HUB })
        } else {
            activeSection = MoreSection.HUB
        }
        MoreSection.BACKUPS -> if (data.isOwner) {
            BackupSubScreen(data, viewModel, busy, onBack = { activeSection = MoreSection.HUB })
        } else {
            activeSection = MoreSection.HUB
        }
        MoreSection.SETTINGS -> SettingsAndAccountSubScreen(
            data = data,
            viewModel = viewModel,
            busy = busy,
            themeMode = themeMode,
            onSetThemeMode = onSetThemeMode,
            onOpenWorkspaceSetup = onOpenWorkspaceSetup,
            onSignOut = onSignOut,
            onBack = { activeSection = MoreSection.HUB }
        )
        MoreSection.HUB -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                stringResource(if (data.isAdminOrOwner) R.string.more_title_admin else R.string.more_title_user),
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Text(business.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        RoleBadge(data.currentRole)
                    }
                }

                item {
                    MoreMenuCard(
                        icon = Icons.AutoMirrored.Filled.AssignmentReturn,
                        title = stringResource(R.string.more_returns_title),
                        subtitle = "${data.returns.count { it.restockStatus == "PENDING_APPROVAL" }} pending approval • ${data.creditNotes.size} credit notes",
                        testTag = "more_returns_card",
                        onClick = { activeSection = MoreSection.RETURNS }
                    )
                }

                if (data.isAdminOrOwner) {
                    item {
                        MoreMenuCard(
                            icon = Icons.Outlined.Assessment,
                            title = stringResource(R.string.more_reports_title),
                            subtitle = stringResource(R.string.more_reports_subtitle),
                            testTag = "more_reports_card",
                            onClick = { activeSection = MoreSection.REPORTS }
                        )
                    }
                    item {
                        MoreMenuCard(
                            icon = Icons.Outlined.Factory,
                            title = stringResource(R.string.more_suppliers_title),
                            subtitle = "${data.suppliers.size} suppliers • ${data.purchaseOrders.size} POs • Auto batch receiving",
                            testTag = "more_suppliers_card",
                            onClick = { activeSection = MoreSection.SUPPLIERS }
                        )
                    }
                    item {
                        MoreMenuCard(
                            icon = Icons.Outlined.Groups,
                            title = stringResource(R.string.more_employees_title),
                            subtitle = "${data.members.count { it.active() }} active staff • Invite codes & RBAC control",
                            testTag = "more_employees_card",
                            onClick = { activeSection = MoreSection.EMPLOYEES }
                        )
                    }
                    item {
                        MoreMenuCard(
                            icon = Icons.Outlined.History,
                            title = stringResource(R.string.more_audit_title),
                            subtitle = "${data.auditLogs.size} logged governance & inventory events",
                            testTag = "more_audit_card",
                            onClick = { activeSection = MoreSection.AUDIT }
                        )
                    }
                }

                if (data.isOwner) {
                    item {
                        MoreMenuCard(
                            icon = Icons.Outlined.Backup,
                            title = stringResource(R.string.more_backups_title),
                            subtitle = stringResource(R.string.more_backups_subtitle),
                            testTag = "more_backups_card",
                            onClick = { activeSection = MoreSection.BACKUPS }
                        )
                    }
                }

                item {
                    MoreMenuCard(
                        icon = Icons.Outlined.Settings,
                        title = stringResource(if (data.isOwner) R.string.more_settings_owner_title else R.string.more_settings_user_title),
                        subtitle = if (data.isOwner) "Currency (${business.currencyCode}), tax rules, prefixes, workspaces & theme" else "Switch workspace, theme preference & sign out",
                        testTag = "more_settings_card",
                        onClick = { activeSection = MoreSection.SETTINGS }
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreMenuCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    StockCard(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(testTag)) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun FinanceReportsSubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    val now = System.currentTimeMillis()
    var daysWindow by remember { mutableStateOf<Int?>(30) }

    val activeDeliveries = remember(data.deliveries, daysWindow) {
        val cutoff = daysWindow?.let { now - it * 86_400_000L } ?: 0L
        data.deliveries.filter { it.status != "REVERSED" && it.deliveryEpochMillis >= cutoff }
    }
    val revenueNet = activeDeliveries.sumOf { it.subtotalMinor }
    val grossSales = activeDeliveries.sumOf { it.totalMinor }
    val taxCollected = activeDeliveries.sumOf { it.taxMinor }
    val cogs = activeDeliveries.sumOf { it.cogsMinor }
    val grossProfit = MoneyMath.calculateGrossProfitMinor(revenueNet, cogs)
    val marginStr = MoneyMath.calculateMarginPercent(revenueNet, cogs)

    val allUnpaid = data.deliveries.filter { it.status != "REVERSED" && it.balanceDueMinor > 0L }
    val agingCurrent = allUnpaid.filter { it.dueEpochMillis <= 0L || it.dueEpochMillis >= now }.sumOf { it.balanceDueMinor }
    val aging1to30 = allUnpaid.filter { it.dueEpochMillis in (now - 30L * 86_400_000L) until now }.sumOf { it.balanceDueMinor }
    val aging31Plus = allUnpaid.filter { it.dueEpochMillis in 1L until (now - 30L * 86_400_000L) }.sumOf { it.balanceDueMinor }
    val inventoryValuation = data.batches.filter { it.status == "ACTIVE" && it.remainingQty > 0L }.sumOf { it.remainingQty * it.unitCostMinor }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text("Financial Reports", style = MaterialTheme.typography.headlineSmall)
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val periods = listOf(7 to "7 Days", 30 to "30 Days", 90 to "90 Days", null to "All Time")
                items(periods) { (d, label) ->
                    FilterChip(selected = daysWindow == d, onClick = { daysWindow = d }, label = { Text(label) })
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiMetricCard(
                    title = "Gross Sales",
                    value = MoneyMath.formatMinor(grossSales, sym),
                    subtitle = "${activeDeliveries.size} invoices",
                    icon = Icons.Outlined.Assessment,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = "Gross Profit",
                    value = MoneyMath.formatMinor(grossProfit, sym),
                    subtitle = "Margin $marginStr",
                    icon = Icons.Outlined.Assessment,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Profit, Tax & Stock Valuation", style = MaterialTheme.typography.titleMedium)
                    ReportLine("Net Revenue (Ex-Tax)", MoneyMath.formatMinor(revenueNet, sym))
                    ReportLine("Cost of Goods Sold (COGS)", MoneyMath.formatMinor(cogs, sym))
                    ReportLine("Gross Profit ($marginStr)", MoneyMath.formatMinor(grossProfit, sym))
                    ReportLine("${business.taxName} Collected", MoneyMath.formatMinor(taxCollected, sym))
                    ReportLine("Active Inventory Cost Value", MoneyMath.formatMinor(inventoryValuation, sym))
                }
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Receivables Aging", style = MaterialTheme.typography.titleMedium)
                    ReportLine("Current (Not yet due)", MoneyMath.formatMinor(agingCurrent, sym))
                    ReportLine("1 – 30 Days Overdue", MoneyMath.formatMinor(aging1to30, sym))
                    ReportLine("31+ Days Overdue", MoneyMath.formatMinor(aging31Plus, sym))
                }
            }
        }

        item {
            val xlsxMime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.exports_section_title), style = MaterialTheme.typography.titleMedium)

                    ExportDatasetRow(
                        label = "${stringResource(R.string.exports_products)} (${data.products.size})",
                        onCsv = {
                            val (h, r) = SpreadsheetExporter.productsTable(data.products)
                            val file = PdfDocumentGenerator.writeCsvExport(context, "StockLine_Products.csv", SpreadsheetExporter.toCsv(h, r))
                            PdfDocumentGenerator.shareFile(context, file, "text/csv", "Export Products CSV")
                        },
                        onXlsx = {
                            val (h, r) = SpreadsheetExporter.productsTable(data.products)
                            val file = PdfDocumentGenerator.writeBytesExport(context, "StockLine_Products.xlsx", SpreadsheetExporter.toXlsxBytes("Products", h, r))
                            PdfDocumentGenerator.shareFile(context, file, xlsxMime, "Export Products Excel")
                        }
                    )

                    ExportDatasetRow(
                        label = "${stringResource(R.string.exports_customers)} (${data.customers.size})",
                        onCsv = {
                            val (h, r) = SpreadsheetExporter.customersTable(data.customers)
                            val file = PdfDocumentGenerator.writeCsvExport(context, "StockLine_Customers.csv", SpreadsheetExporter.toCsv(h, r))
                            PdfDocumentGenerator.shareFile(context, file, "text/csv", "Export Customers CSV")
                        },
                        onXlsx = {
                            val (h, r) = SpreadsheetExporter.customersTable(data.customers)
                            val file = PdfDocumentGenerator.writeBytesExport(context, "StockLine_Customers.xlsx", SpreadsheetExporter.toXlsxBytes("Customers", h, r))
                            PdfDocumentGenerator.shareFile(context, file, xlsxMime, "Export Customers Excel")
                        }
                    )

                    ExportDatasetRow(
                        label = "${stringResource(R.string.exports_deliveries)} (${activeDeliveries.size})",
                        onCsv = {
                            val (h, r) = SpreadsheetExporter.deliveriesTable(activeDeliveries)
                            val file = PdfDocumentGenerator.writeCsvExport(context, "StockLine_Deliveries.csv", SpreadsheetExporter.toCsv(h, r))
                            PdfDocumentGenerator.shareFile(context, file, "text/csv", "Export Deliveries CSV")
                        },
                        onXlsx = {
                            val (h, r) = SpreadsheetExporter.deliveriesTable(activeDeliveries)
                            val file = PdfDocumentGenerator.writeBytesExport(context, "StockLine_Deliveries.xlsx", SpreadsheetExporter.toXlsxBytes("Deliveries", h, r))
                            PdfDocumentGenerator.shareFile(context, file, xlsxMime, "Export Deliveries Excel")
                        }
                    )

                    ExportDatasetRow(
                        label = "${stringResource(R.string.exports_payments)} (${data.payments.size})",
                        onCsv = {
                            val (h, r) = SpreadsheetExporter.paymentsTable(data.payments)
                            val file = PdfDocumentGenerator.writeCsvExport(context, "StockLine_Payments.csv", SpreadsheetExporter.toCsv(h, r))
                            PdfDocumentGenerator.shareFile(context, file, "text/csv", "Export Payments CSV")
                        },
                        onXlsx = {
                            val (h, r) = SpreadsheetExporter.paymentsTable(data.payments)
                            val file = PdfDocumentGenerator.writeBytesExport(context, "StockLine_Payments.xlsx", SpreadsheetExporter.toXlsxBytes("Payments", h, r))
                            PdfDocumentGenerator.shareFile(context, file, xlsxMime, "Export Payments Excel")
                        }
                    )

                    ExportDatasetRow(
                        label = "${stringResource(R.string.exports_movements)} (${data.stockMovements.size})",
                        onCsv = {
                            val (h, r) = SpreadsheetExporter.stockMovementsTable(data.stockMovements)
                            val file = PdfDocumentGenerator.writeCsvExport(context, "StockLine_StockMovements.csv", SpreadsheetExporter.toCsv(h, r))
                            PdfDocumentGenerator.shareFile(context, file, "text/csv", "Export Stock Movements CSV")
                        },
                        onXlsx = {
                            val (h, r) = SpreadsheetExporter.stockMovementsTable(data.stockMovements)
                            val file = PdfDocumentGenerator.writeBytesExport(context, "StockLine_StockMovements.xlsx", SpreadsheetExporter.toXlsxBytes("StockMovements", h, r))
                            PdfDocumentGenerator.shareFile(context, file, xlsxMime, "Export Stock Movements Excel")
                        }
                    )

                    if (data.isOwner) {
                        Button(
                            onClick = {
                                val json = viewModel.buildPlainJsonSnapshot()
                                val safeName = business.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                val file = PdfDocumentGenerator.writeCsvExport(context, "StockLine_${safeName}_FullExport.json", json)
                                PdfDocumentGenerator.shareFile(context, file, "application/json", "Export Full Business JSON")
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("export_owner_json_btn")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.exports_owner_json))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportDatasetRow(
    label: String,
    onCsv: () -> Unit,
    onXlsx: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onCsv, modifier = Modifier.height(40.dp)) {
                Text("CSV", style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(onClick = onXlsx, modifier = Modifier.height(40.dp)) {
                Text("XLSX", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ReportLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoneyText(value)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuppliersSubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    var showAddSupplier by remember { mutableStateOf(false) }
    var poSupplier by remember { mutableStateOf<Supplier?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    Text("Suppliers & Purchasing", style = MaterialTheme.typography.headlineSmall)
                }
                FilledTonalButton(onClick = { showAddSupplier = true }, modifier = Modifier.testTag("add_supplier_btn")) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Supplier")
                }
            }
        }

        item { SectionHeader(title = "Suppliers (${data.suppliers.size})") }

        if (data.suppliers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.Factory,
                    title = "No suppliers yet",
                    subtitle = "Add wholesale vendors to raise Purchase Orders and receive stock batches directly.",
                    actionLabel = "Add Supplier",
                    onAction = { showAddSupplier = true }
                )
            }
        } else {
            items(data.suppliers, key = { it.id }) { s ->
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium)
                                Text("${s.contactPerson} • ${s.phone}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Purchased", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                MoneyText(MoneyMath.formatMinor(s.totalPurchasedMinor, sym))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { poSupplier = s },
                                enabled = data.products.any { !it.archived },
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text("New Purchase Order")
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader(title = "Purchase Orders (${data.purchaseOrders.size})") }

        items(data.purchaseOrders, key = { it.id }) { po ->
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoCodeText("${po.poNumber} • ${po.status}")
                        Text(po.supplierName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${PdfDocumentGenerator.formatDate(po.orderEpochMillis)} • ${po.items.size} line(s) • Paid ${MoneyMath.formatMinor(po.paidMinor, sym)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        MoneyText(MoneyMath.formatMinor(po.totalCostMinor, sym))
                        IconButton(onClick = {
                            val file = PdfDocumentGenerator.generatePurchaseOrderPdf(context, business, po)
                            PdfDocumentGenerator.shareFile(context, file, "application/pdf", "Share Purchase Order PDF")
                        }) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = "Share PO PDF")
                        }
                    }
                }
            }
        }
    }

    if (showAddSupplier) {
        var name by remember { mutableStateOf("") }
        var contact by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddSupplier = false },
            title = { Text("Add Supplier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Supplier Name *") }, singleLine = true)
                    OutlinedTextField(value = contact, onValueChange = { contact = it }, label = { Text("Contact Person") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true)
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") })
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.createSupplier(name, contact, phone, email, address) { showAddSupplier = false } },
                    enabled = !busy && name.trim().length >= 2
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddSupplier = false }) { Text("Cancel") } }
        )
    }

    poSupplier?.let { sup ->
        CreatePurchaseOrderDialog(
            supplier = sup,
            products = data.products.filter { !it.archived },
            currencySymbol = sym,
            dateFormat = business.dateFormat,
            busy = busy,
            onDismiss = { poSupplier = null },
            onSave = { line, receiveNow, paidMinor, notes ->
                viewModel.createPurchaseOrder(
                    supplier = sup,
                    lines = listOf(line),
                    receiveImmediately = receiveNow,
                    paidMinor = paidMinor,
                    paymentMethod = "BANK_TRANSFER",
                    paymentReference = "",
                    notes = notes,
                    onDone = { poSupplier = null }
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreatePurchaseOrderDialog(
    supplier: Supplier,
    products: List<Product>,
    currencySymbol: String,
    dateFormat: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (PurchaseOrderLineInput, Boolean, Long, String) -> Unit
) {
    var selectedProduct by remember { mutableStateOf(products.firstOrNull()) }
    var expanded by remember { mutableStateOf(false) }
    var qtyText by remember { mutableStateOf("20") }
    var costText by remember(selectedProduct) { mutableStateOf(selectedProduct?.let { MoneyMath.minorToEditableMajor(it.purchaseCostMinor) } ?: "0.00") }
    var batchNum by remember { mutableStateOf("PO-B${(System.currentTimeMillis() / 1000) % 10000}") }
    var expiryEpochMillis by remember { mutableStateOf(ExpiryDateHelper.daysFromTodayEpoch(90)) }
    var receiveNow by remember { mutableStateOf(true) }
    var paidText by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PO • ${supplier.name}") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = selectedProduct?.name ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Product *") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        products.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = {
                                selectedProduct = p
                                costText = MoneyMath.minorToEditableMajor(p.purchaseCostMinor)
                                expanded = false
                            })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it }, label = { Text("Qty *") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = costText, onValueChange = { costText = it }, label = { Text("Cost ($currencySymbol)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = batchNum, onValueChange = { batchNum = it }, label = { Text("Batch #") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ExpiryDatePickerField(
                    expiryEpochMillis = expiryEpochMillis,
                    onExpiryEpochMillisChange = { expiryEpochMillis = it },
                    dateFormat = dateFormat,
                    allowPastDates = false,
                    testTagPrefix = "po_expiry_date"
                )
                OutlinedTextField(value = paidText, onValueChange = { paidText = it }, label = { Text("Supplier Payment Made ($currencySymbol)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Receive stock into batch now", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = receiveNow, onCheckedChange = { receiveNow = it })
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = selectedProduct ?: return@Button
                    val qty = qtyText.trim().toLongOrNull() ?: 0L
                    val cost = MoneyMath.parseMajorToMinor(costText) ?: p.purchaseCostMinor
                    val paid = MoneyMath.parseMajorToMinor(paidText) ?: 0L
                    if (qty > 0L) {
                        onSave(PurchaseOrderLineInput(p, qty, cost, batchNum, expiryEpochMillis), receiveNow, paid, notes)
                    }
                },
                enabled = !busy && selectedProduct != null && (qtyText.trim().toLongOrNull() ?: 0L) > 0L
            ) { Text(if (receiveNow) "Create & Receive" else "Create PO") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReturnsSubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    var showLogReturn by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    Text("Returns & Credit Notes", style = MaterialTheme.typography.headlineSmall)
                }
                FilledTonalButton(
                    onClick = { showLogReturn = true },
                    enabled = data.customers.isNotEmpty() && data.products.isNotEmpty(),
                    modifier = Modifier.testTag("log_return_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Log Return")
                }
            }
        }

        item { SectionHeader(title = "Product Returns (${data.returns.size})") }

        if (data.returns.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.AutoMirrored.Filled.AssignmentReturn,
                    title = "No returns logged",
                    subtitle = "Damaged and expired returns are quarantined and never automatically restocked."
                )
            }
        } else {
            items(data.returns, key = { it.id }) { ret ->
                val canRestock = ret.reasonType != ReturnReasonType.DAMAGED.name && ret.reasonType != ReturnReasonType.EXPIRED.name
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${ret.productName} × ${ret.quantity}", style = MaterialTheme.typography.titleMedium)
                                Text("${ret.customerName} • Reason: ${ReturnReasonType.fromRaw(ret.reasonType).label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (ret.reasonNotes.isNotBlank()) {
                                    Text(ret.reasonNotes, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                MoneyText(MoneyMath.formatMinor(ret.totalCreditMinor, sym))
                                StatusPill(
                                    text = ret.restockStatus,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                        if (data.isAdminOrOwner && ret.restockStatus == "PENDING_APPROVAL") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canRestock) {
                                    Button(
                                        onClick = { viewModel.processReturnDecision(ret, approveRestock = true) },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Restock & Credit") }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.processReturnDecision(ret, approveRestock = false) },
                                    enabled = !busy,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.weight(1f)
                                ) { Text("Discard & Credit") }
                            }
                        }
                    }
                }
            }
        }

        if (data.creditNotes.isNotEmpty()) {
            item { SectionHeader(title = "Issued Credit Notes (${data.creditNotes.size})") }
            items(data.creditNotes, key = { it.id }) { cn ->
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            MonoCodeText(cn.creditNoteNumber)
                            Text(cn.customerName, style = MaterialTheme.typography.titleSmall)
                            Text(cn.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MoneyText("-${MoneyMath.formatMinor(cn.amountMinor, sym)}", color = MaterialTheme.colorScheme.secondary)
                            IconButton(onClick = {
                                val file = PdfDocumentGenerator.generateCreditNotePdf(context, business, cn)
                                PdfDocumentGenerator.shareFile(context, file, "application/pdf", "Share Credit Note PDF")
                            }) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = "Share Credit Note PDF")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLogReturn) {
        LogReturnDialog(
            customers = data.customers.filter { !it.archived },
            products = data.products.filter { !it.archived },
            deliveries = data.deliveries.filter { it.status != "REVERSED" },
            currencySymbol = sym,
            busy = busy,
            onDismiss = { showLogReturn = false },
            onSubmit = { cust, del, prod, qty, priceMinor, reasonType, notes ->
                val batchId = del?.items?.firstOrNull { it.productId == prod.id }?.batchId ?: ""
                val batchNum = del?.items?.firstOrNull { it.productId == prod.id }?.batchNumber ?: ""
                viewModel.logProductReturn(cust, del, prod, batchId, batchNum, qty, priceMinor, reasonType, notes) {
                    showLogReturn = false
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogReturnDialog(
    customers: List<Customer>,
    products: List<Product>,
    deliveries: List<Delivery>,
    currencySymbol: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (Customer, Delivery?, Product, Long, Long, ReturnReasonType, String) -> Unit
) {
    var selectedCustomer by remember { mutableStateOf(customers.firstOrNull()) }
    var custExpanded by remember { mutableStateOf(false) }
    var selectedProduct by remember { mutableStateOf(products.firstOrNull()) }
    var prodExpanded by remember { mutableStateOf(false) }
    var reasonType by remember { mutableStateOf(ReturnReasonType.DAMAGED) }
    var reasonExpanded by remember { mutableStateOf(false) }
    var qtyText by remember { mutableStateOf("1") }
    var priceText by remember(selectedProduct) { mutableStateOf(selectedProduct?.let { MoneyMath.minorToEditableMajor(it.sellingPriceMinor) } ?: "0.00") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Product Return") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = custExpanded, onExpandedChange = { custExpanded = it }) {
                    OutlinedTextField(
                        value = selectedCustomer?.name ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Shop / Customer") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = custExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = custExpanded, onDismissRequest = { custExpanded = false }) {
                        customers.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, onClick = { selectedCustomer = c; custExpanded = false }) }
                    }
                }
                ExposedDropdownMenuBox(expanded = prodExpanded, onExpandedChange = { prodExpanded = it }) {
                    OutlinedTextField(
                        value = selectedProduct?.name ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Product") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = prodExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = prodExpanded, onDismissRequest = { prodExpanded = false }) {
                        products.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = {
                                selectedProduct = p
                                priceText = MoneyMath.minorToEditableMajor(p.sellingPriceMinor)
                                prodExpanded = false
                            })
                        }
                    }
                }
                ExposedDropdownMenuBox(expanded = reasonExpanded, onExpandedChange = { reasonExpanded = it }) {
                    OutlinedTextField(
                        value = reasonType.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Return Reason") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = reasonExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = reasonExpanded, onDismissRequest = { reasonExpanded = false }) {
                        ReturnReasonType.entries.forEach { r ->
                            DropdownMenuItem(text = { Text(r.label) }, onClick = { reasonType = r; reasonExpanded = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it }, label = { Text("Qty") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("Credit/Unit ($currencySymbol)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Condition / Notes") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cust = selectedCustomer ?: return@Button
                    val prod = selectedProduct ?: return@Button
                    val qty = qtyText.trim().toLongOrNull() ?: 0L
                    val price = MoneyMath.parseMajorToMinor(priceText) ?: prod.sellingPriceMinor
                    val latestDel = deliveries.firstOrNull { it.customerId == cust.id }
                    if (qty > 0L) onSubmit(cust, latestDel, prod, qty, price, reasonType, notes)
                },
                enabled = !busy && selectedCustomer != null && selectedProduct != null && (qtyText.trim().toLongOrNull() ?: 0L) > 0L
            ) { Text("Log Return") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
