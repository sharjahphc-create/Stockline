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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.Customer
import com.example.data.Delivery
import com.example.data.PaymentMethod
import com.example.domain.MoneyMath
import com.example.domain.PdfDocumentGenerator
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MoneyText
import com.example.ui.components.MonoCodeText
import com.example.ui.components.SearchInputBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard
import java.util.UUID

@Composable
fun ShopsScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    openPaymentDialogImmediately: Boolean = false,
    onConsumeQuickPaymentFlag: () -> Unit = {}
) {
    val context = LocalContext.current
    val business = data.activeBusiness ?: return
    val sym = business.currencySymbol
    val now = System.currentTimeMillis()

    var search by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL, DUE, OVERDUE, PAID
    var selectedCustomerId by remember { mutableStateOf<String?>(null) }
    var showCreateCustomer by remember { mutableStateOf(false) }
    var editingCustomer by remember { mutableStateOf<Customer?>(null) }
    var paymentTargetCustomer by remember { mutableStateOf<Customer?>(null) }
    var whatsAppTargetCustomer by remember { mutableStateOf<Customer?>(null) }

    if (openPaymentDialogImmediately && paymentTargetCustomer == null && data.customers.isNotEmpty()) {
        paymentTargetCustomer = data.customers.firstOrNull { !it.archived && it.outstandingBalanceMinor > 0L }
            ?: data.customers.firstOrNull { !it.archived }
        onConsumeQuickPaymentFlag()
    }

    val overdueByCustomer = remember(data.deliveries, now) {
        data.deliveries.filter { it.status != "REVERSED" && it.balanceDueMinor > 0L && it.dueEpochMillis < now }
            .groupBy { it.customerId }
    }

    val selectedCustomer = remember(data.customers, selectedCustomerId) {
        selectedCustomerId?.let { id -> data.customers.firstOrNull { it.id == id } }
    }

    if (selectedCustomer != null) {
        BackHandler { selectedCustomerId = null }
        ShopDetailView(
            customer = selectedCustomer,
            data = data,
            onBack = { selectedCustomerId = null },
            onEdit = { editingCustomer = selectedCustomer },
            onRecordPayment = { paymentTargetCustomer = selectedCustomer },
            onCall = { PdfDocumentGenerator.openDialer(context, selectedCustomer.phone) },
            onWhatsApp = { whatsAppTargetCustomer = selectedCustomer },
            onExportStatement = {
                val custDels = data.deliveries.filter { it.customerId == selectedCustomer.id }
                val custPays = data.payments.filter { it.customerId == selectedCustomer.id }
                val custCns = data.creditNotes.filter { it.customerId == selectedCustomer.id }
                val pdf = PdfDocumentGenerator.generateCustomerStatementPdf(
                    context, business, selectedCustomer, custDels, custPays, custCns
                )
                PdfDocumentGenerator.shareFile(context, pdf, "application/pdf", "Share Customer Statement PDF")
            }
        )
    } else {
        val filtered = remember(data.customers, search, filterMode, overdueByCustomer) {
            data.customers.filter { c ->
                !c.archived &&
                    (search.isBlank() ||
                        c.name.contains(search, true) ||
                        c.contactPerson.contains(search, true) ||
                        c.phone.contains(search, true)) &&
                    when (filterMode) {
                        "DUE" -> c.outstandingBalanceMinor > 0L
                        "OVERDUE" -> overdueByCustomer.containsKey(c.id)
                        "PAID" -> c.outstandingBalanceMinor == 0L
                        else -> true
                    }
            }
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            floatingActionButton = {
                if (data.isAdminOrOwner) {
                    FloatingActionButton(
                        onClick = { showCreateCustomer = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("add_shop_fab")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add shop")
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp)
                    .testTag("shops_screen"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                SearchInputBar(
                    query = search,
                    onQueryChange = { search = it },
                    placeholder = "Search shops, contacts, phones...",
                    testTag = "shops_search_input"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ALL" to "All Shops", "DUE" to "With Balance", "OVERDUE" to "Overdue", "PAID" to "Paid").forEach { (key, label) ->
                        item {
                            FilterChip(selected = filterMode == key, onClick = { filterMode = key }, label = { Text(label) })
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Outlined.Storefront,
                        title = "No shops found",
                        subtitle = "Add wholesale shops and customers to track receivables, credit limits, and statements.",
                        actionLabel = if (data.isAdminOrOwner) "Add Shop" else null,
                        onAction = if (data.isAdminOrOwner) { { showCreateCustomer = true } } else null
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(filtered, key = { it.id }) { shop ->
                            val isOverdue = overdueByCustomer.containsKey(shop.id)
                            val overLimit = shop.creditLimitMinor > 0L && shop.outstandingBalanceMinor >= shop.creditLimitMinor
                            val (statusText, statusBg, statusFg) = when {
                                isOverdue -> Triple("OVERDUE", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                shop.outstandingBalanceMinor > 0L -> Triple("DUE", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                else -> Triple("PAID", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                            }

                            StockCard(modifier = Modifier.fillMaxWidth(), onClick = { selectedCustomerId = shop.id }) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(shop.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${shop.contactPerson.ifBlank { "No contact" }} • ${shop.phone.ifBlank { "No phone" }}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            MoneyText(
                                                MoneyMath.formatMinor(shop.outstandingBalanceMinor, sym),
                                                color = if (shop.outstandingBalanceMinor > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                            )
                                            StatusPill(statusText, statusBg, statusFg)
                                        }
                                    }

                                    if (shop.creditLimitMinor > 0L) {
                                        val ratio = (shop.outstandingBalanceMinor.toFloat() / shop.creditLimitMinor.toFloat()).coerceIn(0f, 1f)
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(
                                                    if (overLimit) "Credit limit exceeded!" else "Credit Limit",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                MonoCodeText(MoneyMath.formatMinor(shop.creditLimitMinor, sym))
                                            }
                                            LinearProgressIndicator(
                                                progress = { ratio },
                                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                                color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { paymentTargetCustomer = shop },
                                            modifier = Modifier.weight(1f).height(40.dp)
                                        ) {
                                            Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Pay", style = MaterialTheme.typography.labelMedium)
                                        }
                                        OutlinedButton(
                                            onClick = { PdfDocumentGenerator.openDialer(context, shop.phone) },
                                            enabled = shop.phone.isNotBlank(),
                                            modifier = Modifier.height(40.dp)
                                        ) {
                                            Icon(Icons.Filled.Call, contentDescription = "Call customer", modifier = Modifier.size(16.dp))
                                        }
                                        OutlinedButton(
                                            onClick = { whatsAppTargetCustomer = shop },
                                            modifier = Modifier.height(40.dp)
                                        ) {
                                            Icon(Icons.Filled.Chat, contentDescription = "WhatsApp reminder", modifier = Modifier.size(16.dp))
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

    if (showCreateCustomer || editingCustomer != null) {
        CustomerEditorDialog(
            existing = editingCustomer,
            busy = busy,
            onDismiss = { showCreateCustomer = false; editingCustomer = null },
            onSave = { name, contact, phone, email, address, limit, discBps, terms, archived ->
                val target = editingCustomer
                if (target == null) {
                    viewModel.createCustomer(name, contact, phone, email, address, limit, discBps, terms) {
                        showCreateCustomer = false
                    }
                } else {
                    viewModel.updateCustomer(target, name, contact, phone, email, address, limit, discBps, terms, archived) {
                        editingCustomer = null
                    }
                }
            }
        )
    }

    paymentTargetCustomer?.let { shop ->
        val openInvoices = data.deliveries.filter {
            it.customerId == shop.id && it.status != "REVERSED" && it.balanceDueMinor > 0L
        }
        RecordPaymentDialog(
            customer = shop,
            currencySymbol = sym,
            openInvoices = openInvoices,
            busy = busy,
            onDismiss = { paymentTargetCustomer = null },
            onConfirm = { delivery, amountMinor, method, ref, notes ->
                viewModel.recordPayment(
                    customer = shop,
                    targetDelivery = delivery,
                    amountMinor = amountMinor,
                    method = method,
                    reference = ref,
                    notes = notes,
                    idempotencyKey = "pay_${UUID.randomUUID().toString().replace("-", "").take(14)}"
                ) { paymentTargetCustomer = null }
            }
        )
    }

    whatsAppTargetCustomer?.let { shop ->
        val openInvoices = data.deliveries.filter { it.customerId == shop.id && it.balanceDueMinor > 0L && it.status != "REVERSED" }
        val invList = openInvoices.joinToString(", ") { it.invoiceNumber }.ifBlank { "Account Balance" }
        val defaultMsg = "Hello ${shop.contactPerson.ifBlank { shop.name }}, friendly payment reminder from ${business.name}. Your current balance is ${MoneyMath.formatMinor(shop.outstandingBalanceMinor, sym)} ($invList). Thank you!"
        var message by remember(shop.id) { mutableStateOf(defaultMsg) }
        AlertDialog(
            onDismissRequest = { whatsAppTargetCustomer = null },
            title = { Text("WhatsApp Payment Reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recipient: ${shop.name} (${shop.phone.ifBlank { "No phone" }})", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Editable Message") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    PdfDocumentGenerator.openWhatsAppReminder(context, shop.phone, message)
                    whatsAppTargetCustomer = null
                }) { Text("Send on WhatsApp") }
            },
            dismissButton = { TextButton(onClick = { whatsAppTargetCustomer = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ShopDetailView(
    customer: Customer,
    data: WorkspaceData,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onRecordPayment: () -> Unit,
    onCall: () -> Unit,
    onWhatsApp: () -> Unit,
    onExportStatement: () -> Unit
) {
    val sym = data.activeBusiness?.currencySymbol ?: "₱"
    val invoices = data.deliveries.filter { it.customerId == customer.id }
    val payments = data.payments.filter { it.customerId == customer.id }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to shops")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(customer.name, style = MaterialTheme.typography.headlineSmall)
                    Text(customer.contactPerson.ifBlank { customer.phone }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (data.isAdminOrOwner) {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit shop")
                    }
                }
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Account Balance", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            MoneyText(MoneyMath.formatMinor(customer.outstandingBalanceMinor, sym), large = true, color = if (customer.outstandingBalanceMinor > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Credit Limit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            MoneyText(MoneyMath.formatMinor(customer.creditLimitMinor, sym))
                        }
                    }
                    if (customer.address.isNotBlank()) {
                        Text(customer.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (customer.customDiscountBps > 0L) {
                        StatusPill(
                            text = "Customer Discount: ${MoneyMath.formatBpsAsPercent(customer.customDiscountBps.toInt())} (${customer.priceTier})",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onRecordPayment, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Record Payment")
                        }
                        FilledTonalButton(onClick = onExportStatement, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = "PDF Statement", modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Statement")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onCall, enabled = customer.phone.isNotBlank(), modifier = Modifier.weight(1f).height(44.dp)) {
                            Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Call")
                        }
                        OutlinedButton(onClick = onWhatsApp, modifier = Modifier.weight(1f).height(44.dp)) {
                            Icon(Icons.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("WhatsApp Reminder")
                        }
                    }
                }
            }
        }

        item { SectionHeader("Invoices & Deliveries (${invoices.size})") }
        items(invoices, key = { it.id }) { inv ->
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        MonoCodeText("${inv.invoiceNumber} • ${PdfDocumentGenerator.formatDate(inv.deliveryEpochMillis)}")
                        Text("Total: ${MoneyMath.formatMinor(inv.totalMinor, sym)} • Paid: ${MoneyMath.formatMinor(inv.paidAmountMinor, sym)}", style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        MoneyText(MoneyMath.formatMinor(inv.balanceDueMinor, sym), color = if (inv.balanceDueMinor > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                        StatusPill(inv.paymentStatus, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item { SectionHeader("Payment History (${payments.size})") }
        items(payments, key = { it.id }) { pay ->
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("${PaymentMethod.fromRaw(pay.method).label} • ${pay.invoiceNumber}", style = MaterialTheme.typography.titleSmall)
                        Text("${PdfDocumentGenerator.formatDate(pay.paymentEpochMillis)} • Ref: ${pay.reference.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MoneyText(MoneyMath.formatMinor(pay.amountMinor, sym), color = MaterialTheme.colorScheme.secondary)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun CustomerEditorDialog(
    existing: Customer?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, Long, Long, Long, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var contact by remember { mutableStateOf(existing?.contactPerson ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var email by remember { mutableStateOf(existing?.email ?: "") }
    var address by remember { mutableStateOf(existing?.address ?: "") }
    var limitText by remember { mutableStateOf(existing?.let { MoneyMath.minorToEditableMajor(it.creditLimitMinor) } ?: "25000.00") }
    var discText by remember { mutableStateOf(existing?.let { (it.customDiscountBps / 100.0).toString().removeSuffix(".0") } ?: "0") }
    var termsText by remember { mutableStateOf(existing?.paymentTermsDays?.toString() ?: "15") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Shop / Customer" else "Edit Shop") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Shop Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contact, onValueChange = { contact = it }, label = { Text("Contact Person") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone / WhatsApp") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Delivery Address") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = limitText, onValueChange = { limitText = it }, label = { Text("Credit Limit") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = termsText, onValueChange = { termsText = it }, label = { Text("Terms (Days)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = discText, onValueChange = { discText = it }, label = { Text("Customer Discount (%)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (existing != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Archive Shop", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = archived, onCheckedChange = { archived = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val limit = MoneyMath.parseMajorToMinor(limitText) ?: 0L
                    val discBps = (MoneyMath.parsePercentToBps(discText) ?: 0).toLong()
                    val terms = termsText.toLongOrNull() ?: 15L
                    onSave(name, contact, phone, email, address, limit, discBps, terms, archived)
                },
                enabled = !busy && name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordPaymentDialog(
    customer: Customer,
    currencySymbol: String,
    openInvoices: List<Delivery>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Delivery?, Long, PaymentMethod, String, String) -> Unit
) {
    var selectedDelivery by remember { mutableStateOf(openInvoices.firstOrNull()) }
    var invExpanded by remember { mutableStateOf(false) }
    var amountText by remember {
        mutableStateOf(
            MoneyMath.minorToEditableMajor(
                selectedDelivery?.balanceDueMinor ?: customer.outstandingBalanceMinor
            )
        )
    }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var methodExpanded by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Payment: ${customer.name}") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Outstanding Balance: ${MoneyMath.formatMinor(customer.outstandingBalanceMinor, currencySymbol)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                ExposedDropdownMenuBox(expanded = invExpanded, onExpandedChange = { invExpanded = it }) {
                    OutlinedTextField(
                        value = selectedDelivery?.let { "${it.invoiceNumber} (Due ${MoneyMath.formatMinor(it.balanceDueMinor, currencySymbol)})" }
                            ?: "General Account Balance",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Allocate to Invoice") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = invExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = invExpanded, onDismissRequest = { invExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("General Account Balance") },
                            onClick = { selectedDelivery = null; invExpanded = false }
                        )
                        openInvoices.forEach { inv ->
                            DropdownMenuItem(
                                text = { Text("${inv.invoiceNumber} — Due ${MoneyMath.formatMinor(inv.balanceDueMinor, currencySymbol)}") },
                                onClick = {
                                    selectedDelivery = inv
                                    amountText = MoneyMath.minorToEditableMajor(inv.balanceDueMinor)
                                    invExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount Paid ($currencySymbol) — Partial Supported *") },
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
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = methodExpanded, onDismissRequest = { methodExpanded = false }) {
                        PaymentMethod.entries.forEach { m ->
                            DropdownMenuItem(text = { Text(m.label) }, onClick = { method = m; methodExpanded = false })
                        }
                    }
                }

                OutlinedTextField(value = reference, onValueChange = { reference = it }, label = { Text("Reference / Receipt #") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            val minor = MoneyMath.parseMajorToMinor(amountText) ?: 0L
            Button(
                onClick = { if (minor > 0L) onConfirm(selectedDelivery, minor, method, reference, notes) },
                enabled = !busy && minor > 0L
            ) { Text("Post Payment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
