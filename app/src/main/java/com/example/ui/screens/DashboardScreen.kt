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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.FefoAllocator
import com.example.domain.MoneyMath
import com.example.domain.PackConverter
import com.example.domain.PdfDocumentGenerator
import com.example.ui.WorkspaceData
import com.example.ui.components.CloudSyncStatusBadge
import com.example.ui.components.DemoWorkspaceBanner
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.MoneyText
import com.example.ui.components.MonoCodeText
import com.example.ui.components.RoleBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard

private enum class SalesPeriod(val label: String, val days: Int?) {
    D7("7 Days", 7),
    D30("30 Days", 30),
    D90("90 Days", 90),
    ALL("All Time", null)
}

@Composable
fun DashboardScreen(
    data: WorkspaceData,
    currentUserId: String,
    onNavigateInventory: () -> Unit,
    onNavigateShops: () -> Unit,
    onNavigateDeliveries: () -> Unit,
    onQuickNewDelivery: () -> Unit,
    onQuickRecordPayment: () -> Unit
) {
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    val now = System.currentTimeMillis()
    val dayMs = 86_400_000L

    var period by remember { mutableStateOf(SalesPeriod.D30) }

    val activeDeliveries = remember(data.deliveries) {
        data.deliveries.filter { it.status != "REVERSED" }
    }
    val periodDeliveries = remember(activeDeliveries, period, now) {
        val days = period.days
        if (days == null) activeDeliveries
        else activeDeliveries.filter { it.deliveryEpochMillis >= now - days * dayMs }
    }

    val totalReceivables = remember(data.customers) {
        data.customers.filterNot { it.archived }.sumOf { it.outstandingBalanceMinor }
    }
    val periodSalesMinor = remember(periodDeliveries) { periodDeliveries.sumOf { it.totalMinor } }
    val periodNetRevenue = remember(periodDeliveries) { periodDeliveries.sumOf { it.subtotalMinor } }
    val periodCogsMinor = remember(periodDeliveries) { periodDeliveries.sumOf { it.cogsMinor } }
    val grossProfitMinor = MoneyMath.calculateGrossProfitMinor(periodNetRevenue, periodCogsMinor)
    val marginPct = MoneyMath.calculateMarginPercent(periodNetRevenue, periodCogsMinor)

    val overdueDeliveries = remember(activeDeliveries, now) {
        activeDeliveries.filter { it.balanceDueMinor > 0L && it.dueEpochMillis < now }
    }
    val overdueTotalMinor = remember(overdueDeliveries) { overdueDeliveries.sumOf { it.balanceDueMinor } }

    val followUpShops = remember(data.customers, overdueDeliveries) {
        val overdueCustIds = overdueDeliveries.map { it.customerId }.toSet()
        data.customers.filter { c ->
            !c.archived && (c.id in overdueCustIds || (c.creditLimitMinor > 0L && c.outstandingBalanceMinor >= c.creditLimitMinor))
        }
    }

    val lowStockProducts = remember(data.products) {
        data.products.filter { !it.archived && it.currentStock <= it.minStockLevel }
    }

    val expiring7 = remember(data.batches, now) {
        data.batches.filter {
            it.remainingQty > 0L && it.expiryEpochMillis > now && it.expiryEpochMillis <= now + 7 * dayMs
        }
    }
    val expiring15 = remember(data.batches, now) {
        data.batches.filter {
            it.remainingQty > 0L && it.expiryEpochMillis > now + 7 * dayMs && it.expiryEpochMillis <= now + 15 * dayMs
        }
    }
    val expiring30 = remember(data.batches, now) {
        data.batches.filter {
            it.remainingQty > 0L && it.expiryEpochMillis > now + 15 * dayMs && it.expiryEpochMillis <= now + 30 * dayMs
        }
    }
    val expiredBatches = remember(data.batches, now) {
        data.batches.filter { it.remainingQty > 0L && FefoAllocator.isBatchExpired(it.expiryEpochMillis, now) }
    }

    val topProducts = remember(periodDeliveries) {
        periodDeliveries.flatMap { it.items }
            .groupBy { it.productName }
            .mapValues { (_, lines) -> Pair(lines.sumOf { it.quantity }, lines.sumOf { it.lineTotalMinor }) }
            .entries.sortedByDescending { it.value.second }
            .take(4)
    }

    val topCustomers = remember(periodDeliveries) {
        periodDeliveries.groupBy { it.customerName }
            .mapValues { (_, dels) -> dels.sumOf { it.totalMinor } }
            .entries.sortedByDescending { it.value }
            .take(4)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("dashboard_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = business.name,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            RoleBadge(data.currentRole)
                            CloudSyncStatusBadge()
                        }
                    }
                }
                if (business.demoWorkspace) {
                    DemoWorkspaceBanner()
                }
            }
        }

        // Fast Operational Action Bar (all active roles)
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onQuickNewDelivery,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("dashboard_new_delivery_btn")
                ) {
                    Icon(Icons.Filled.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.dashboard_new_delivery), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onQuickRecordPayment,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("dashboard_record_payment_btn")
                ) {
                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.dashboard_record_payment), maxLines = 1)
                }
            }
        }

        if (data.isAdminOrOwner) {
            // Selectable Sales Period Filter (Owner & Admin)
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SalesPeriod.entries) { p ->
                        FilterChip(
                            selected = period == p,
                            onClick = { period = p },
                            label = { Text(p.label) }
                        )
                    }
                }
            }

            // Executive Financial KPI Grid (Owner & Admin ONLY)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        KpiMetricCard(
                            title = stringResource(R.string.dashboard_receivables),
                            value = MoneyMath.formatMinor(totalReceivables, sym),
                            subtitle = "${data.customers.count { !it.archived && it.outstandingBalanceMinor > 0L }} shops owing",
                            icon = Icons.Outlined.AccountBalanceWallet,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                            onClick = onNavigateShops
                        )
                        KpiMetricCard(
                            title = "Sales (${period.label})",
                            value = MoneyMath.formatMinor(periodSalesMinor, sym),
                            subtitle = "${periodDeliveries.size} deliveries",
                            icon = Icons.Outlined.TrendingUp,
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                            onClick = onNavigateDeliveries
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        KpiMetricCard(
                            title = stringResource(R.string.dashboard_gross_profit),
                            value = MoneyMath.formatMinor(grossProfitMinor, sym),
                            subtitle = "Margin $marginPct",
                            icon = Icons.Outlined.TrendingUp,
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        KpiMetricCard(
                            title = stringResource(R.string.dashboard_overdue_payments),
                            value = MoneyMath.formatMinor(overdueTotalMinor, sym),
                            subtitle = "${overdueDeliveries.size} overdue invoices",
                            icon = Icons.Outlined.ReportProblem,
                            accentColor = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                            onClick = onNavigateShops
                        )
                    }
                }
            }
        } else {
            // Simplified Operational Dashboard for USER role (no confidential profit/receivables)
            item {
                val myDeliveries = activeDeliveries.filter { it.createdByUid == currentUserId }
                val myPayments = data.payments.filter { it.recordedByUid == currentUserId && it.status == "POSTED" }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiMetricCard(
                        title = stringResource(R.string.dashboard_my_deliveries),
                        value = myDeliveries.size.toString(),
                        subtitle = "Recorded by you",
                        icon = Icons.Outlined.LocalShipping,
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        onClick = onNavigateDeliveries
                    )
                    KpiMetricCard(
                        title = stringResource(R.string.dashboard_my_payments),
                        value = myPayments.size.toString(),
                        subtitle = "Collections logged",
                        icon = Icons.Outlined.AccountBalanceWallet,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f),
                        onClick = onNavigateShops
                    )
                }
            }
        }

        // Batch Expiry & Low Stock Operational Alerts
        item {
            SectionHeader(stringResource(R.string.dashboard_stock_watch), actionLabel = stringResource(R.string.nav_inventory), onAction = onNavigateInventory)
        }
        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ExpiryBucketChip("Expired", expiredBatches.size, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        ExpiryBucketChip("≤ 7d", expiring7.size, MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f), MaterialTheme.colorScheme.onErrorContainer)
                        ExpiryBucketChip("8–15d", expiring15.size, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                        ExpiryBucketChip("16–30d", expiring30.size, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    }

                    if (expiredBatches.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.EventBusy, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "${expiredBatches.size} expired batch(es) automatically blocked from FEFO delivery.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    if (lowStockProducts.isNotEmpty()) {
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Low Stock (${lowStockProducts.size} SKUs)", style = MaterialTheme.typography.titleSmall)
                        }
                        lowStockProducts.take(4).forEach { prod ->
                            val formattedCurrent = PackConverter.formatStock(
                                baseUnits = prod.currentStock,
                                unitsPerPack = prod.unitsPerPack,
                                packName = prod.packUnit,
                                baseUnitName = prod.unit
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(prod.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Spacer(modifier = Modifier.width(8.dp))
                                MonoCodeText("$formattedCurrent / min ${prod.minStockLevel}", color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }

        // Shops Requiring Follow-up (Owner/Admin)
        if (data.isAdminOrOwner && followUpShops.isNotEmpty()) {
            item {
                SectionHeader("Shops Requiring Follow-Up", actionLabel = "View Shops", onAction = onNavigateShops)
            }
            items(followUpShops.take(4), key = { it.id }) { shop ->
                val overLimit = shop.creditLimitMinor > 0L && shop.outstandingBalanceMinor >= shop.creditLimitMinor
                StockCard(modifier = Modifier.fillMaxWidth(), onClick = onNavigateShops) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(shop.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${shop.contactPerson.ifBlank { "No contact" }} • ${shop.phone.ifBlank { "No phone" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            MoneyText(MoneyMath.formatMinor(shop.outstandingBalanceMinor, sym), color = MaterialTheme.colorScheme.error)
                            StatusPill(
                                text = if (overLimit) "OVER LIMIT" else "OVERDUE",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        // Top Products & Top Customers (Owner/Admin)
        if (data.isAdminOrOwner && (topProducts.isNotEmpty() || topCustomers.isNotEmpty())) {
            item {
                SectionHeader("Top Performers (${period.label})")
            }
            item {
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (topProducts.isNotEmpty()) {
                            Text("Top-Selling Products", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            topProducts.forEach { (name, pair) ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    MonoCodeText("${pair.first} sold • ${MoneyMath.formatMinor(pair.second, sym)}")
                                }
                            }
                        }
                        if (topCustomers.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Top Customers", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            topCustomers.forEach { (name, total) ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    MoneyText(MoneyMath.formatMinor(total, sym))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recent Deliveries
        item {
            SectionHeader(
                title = stringResource(if (data.isAdminOrOwner) R.string.dashboard_recent_deliveries else R.string.dashboard_my_recent_deliveries),
                actionLabel = "See All",
                onAction = onNavigateDeliveries
            )
        }
        val visibleDeliveries = if (data.isAdminOrOwner) {
            data.deliveries.take(5)
        } else {
            data.deliveries.filter { it.createdByUid == currentUserId }.take(5)
        }
        if (visibleDeliveries.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.LocalShipping,
                    title = "No deliveries yet",
                    subtitle = "Create your first FEFO delivery note to track dispatch and receivables.",
                    actionLabel = "New Delivery",
                    onAction = onQuickNewDelivery
                )
            }
        } else {
            items(visibleDeliveries, key = { it.id }) { del ->
                StockCard(modifier = Modifier.fillMaxWidth(), onClick = onNavigateDeliveries) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                MonoCodeText(del.deliveryNumber, color = MaterialTheme.colorScheme.primary)
                                Text(del.customerName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                "${PdfDocumentGenerator.formatDate(del.deliveryEpochMillis)} • ${del.items.size} line(s) • by ${del.createdByName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            MoneyText(MoneyMath.formatMinor(del.totalMinor, sym))
                            StatusPill(
                                text = if (del.status == "REVERSED") "REVERSED" else del.paymentStatus,
                                containerColor = when (del.paymentStatus) {
                                    "PAID" -> MaterialTheme.colorScheme.secondaryContainer
                                    "PARTIAL" -> MaterialTheme.colorScheme.tertiaryContainer
                                    else -> MaterialTheme.colorScheme.errorContainer
                                },
                                contentColor = when (del.paymentStatus) {
                                    "PAID" -> MaterialTheme.colorScheme.onSecondaryContainer
                                    "PARTIAL" -> MaterialTheme.colorScheme.onTertiaryContainer
                                    else -> MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        }
                    }
                }
            }
        }

        // Recent Business Activity (Owner/Admin)
        if (data.isAdminOrOwner && data.auditLogs.isNotEmpty()) {
            item {
                SectionHeader(stringResource(R.string.dashboard_recent_activity))
            }
            items(data.auditLogs.take(4), key = { it.id }) { log ->
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(log.action.replace("_", " "), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            Text(log.actorName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(log.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun ExpiryBucketChip(label: String, count: Int, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        StatusPill(text = "$count", containerColor = bg, contentColor = fg)
        Spacer(modifier = Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
