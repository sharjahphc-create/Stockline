package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DeviceScheduleStatus
import com.example.data.DeviceScheduledBackupWorker
import com.example.data.ThemePreferences
import com.example.domain.MoneyMath
import com.example.domain.PdfDocumentGenerator
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.MonoCodeText
import com.example.ui.components.RoleBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@Composable
fun BackupSubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val business = data.activeBusiness ?: return
    val themePrefs = remember(context) { ThemePreferences(context.applicationContext) }
    val deviceSchedule by themePrefs.deviceBackupStatus.collectAsState(initial = DeviceScheduleStatus())

    var backupPassphrase by remember { mutableStateOf("") }
    var pendingSaveContent by remember { mutableStateOf<String?>(null) }
    var restoreEnvelopeJson by remember { mutableStateOf<String?>(null) }
    var restorePassphrase by remember { mutableStateOf("") }
    var showRestoreConfirm by remember { mutableStateOf(false) }

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val payload = pendingSaveContent
        pendingSaveContent = null
        if (uri != null && payload != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
                viewModel.showMessage("Manual backup file saved to the location chosen in the Android file picker.")
            } catch (e: Exception) {
                viewModel.showMessage("Could not write backup file: ${e.localizedMessage}", isError = true)
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!text.isNullOrBlank()) {
                    restoreEnvelopeJson = text
                    restorePassphrase = ""
                    showRestoreConfirm = true
                } else {
                    viewModel.showMessage("Selected backup file is empty.", isError = true)
                }
            } catch (e: Exception) {
                viewModel.showMessage("Could not read backup file: ${e.localizedMessage}", isError = true)
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                Column {
                    Text(stringResource(R.string.backups_title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.backups_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // FIX 1: Honest manual encrypted file backup & settings-only client restore card
        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.backups_manual_title), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        stringResource(R.string.backups_manual_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text(stringResource(R.string.backups_passphrase_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input")
                    )
                    Button(
                        onClick = {
                            viewModel.createEncryptedBackup(backupPassphrase) { result ->
                                pendingSaveContent = result.envelope.envelopeJson
                                val safeName = business.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                saveDocumentLauncher.launch("StockLine_${safeName}_${PdfDocumentGenerator.formatDate(System.currentTimeMillis())}.slbackup.json")
                            }
                        },
                        enabled = !busy && backupPassphrase.length >= 8,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_encrypted_backup_btn")
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(if (busy) R.string.backups_encrypting else R.string.backups_create_btn))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                pendingSaveContent = viewModel.buildPlainJsonSnapshot()
                                val safeName = business.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                saveDocumentLauncher.launch("StockLine_${safeName}_Export.json")
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.backups_json_export_btn), maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = { openDocumentLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).height(46.dp).testTag("restore_backup_btn")
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.backups_restore_settings_btn), maxLines = 1)
                        }
                    }
                }
            }
        }

        // FIX 5: WorkManager Periodic Encrypted Backup clearly labelled "Runs on this device only"
        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.backups_device_schedule_title), style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        text = "Runs on this device only",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        stringResource(R.string.backups_device_schedule_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val scheduleEnabledForBiz = deviceSchedule.enabled && deviceSchedule.businessId == business.id
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.backups_device_schedule_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = scheduleEnabledForBiz,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    themePrefs.setDeviceBackupSchedule(enabled, business.id)
                                    if (enabled) {
                                        DeviceScheduledBackupWorker.scheduleDaily(context.applicationContext, business.id)
                                        viewModel.showMessage("Daily encrypted backup scheduled (runs on this device only).")
                                    } else {
                                        DeviceScheduledBackupWorker.cancel(context.applicationContext)
                                        viewModel.showMessage("On-device daily backup paused.")
                                    }
                                }
                            },
                            modifier = Modifier.testTag("device_backup_schedule_switch")
                        )
                    }
                    Text(
                        "Status: ${deviceSchedule.lastStatus}" +
                            if (deviceSchedule.lastRunEpochMillis > 0L) " • ${PdfDocumentGenerator.formatDateTime(deviceSchedule.lastRunEpochMillis)}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            DeviceScheduledBackupWorker.runOnceNow(context.applicationContext, business.id)
                            viewModel.showMessage("Queued on-device encrypted backup (runs on this device only).")
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(46.dp).testTag("run_device_backup_now_btn")
                    ) {
                        Text(stringResource(R.string.backups_device_run_now))
                    }
                }
            }
        }

        item { SectionHeader(title = "Backup & Audit Marker History (${data.backups.size})") }

        items(data.backups, key = { it.id }) { rec ->
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MonoCodeText("${rec.backupType} • ${rec.status}")
                        StatusPill(
                            text = if (rec.encrypted) "AES-256-GCM" else "MARKER",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Text("${rec.recordCount} records • ${rec.sizeBytes / 1024} KB • ${rec.destination}", style = MaterialTheme.typography.bodySmall)
                    if (rec.notes.isNotBlank()) {
                        Text(rec.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MonoCodeText("SHA-256: ${rec.sha256Checksum.take(24)}…")
                    Text(
                        "By ${rec.createdByName} • ${PdfDocumentGenerator.formatDateTime((rec.createdAt?.seconds ?: 0L) * 1000L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showRestoreConfirm && restoreEnvelopeJson != null) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text(stringResource(R.string.backups_restore_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.backups_restore_dialog_desc))
                    OutlinedTextField(
                        value = restorePassphrase,
                        onValueChange = { restorePassphrase = it },
                        label = { Text(stringResource(R.string.backups_decryption_passphrase_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val env = restoreEnvelopeJson ?: return@Button
                        viewModel.restoreSettingsFromEncryptedFile(env, restorePassphrase)
                        showRestoreConfirm = false
                    },
                    enabled = !busy && restorePassphrase.length >= 8,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.backups_restore_confirm_btn)) }
            },
            dismissButton = { TextButton(onClick = { showRestoreConfirm = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndAccountSubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    onOpenWorkspaceSetup: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit
) {
    val business = data.activeBusiness ?: return

    var name by remember(business.id) { mutableStateOf(business.name) }
    var country by remember(business.id) { mutableStateOf(business.country) }
    var currencyCode by remember(business.id) { mutableStateOf(business.currencyCode) }
    var currencyExpanded by remember { mutableStateOf(false) }
    var address by remember(business.id) { mutableStateOf(business.address) }
    var phone by remember(business.id) { mutableStateOf(business.phone) }
    var email by remember(business.id) { mutableStateOf(business.email) }
    var taxReg by remember(business.id) { mutableStateOf(business.taxRegistrationNumber) }
    var taxEnabled by remember(business.id) { mutableStateOf(business.taxEnabled) }
    var taxName by remember(business.id) { mutableStateOf(business.taxName) }
    var taxRateText by remember(business.id) { mutableStateOf((business.taxRateBps / 100.0).toString().removeSuffix(".0")) }
    var customTaxRateText by remember(business.id) { mutableStateOf((business.customTaxRateBps / 100.0).toString().removeSuffix(".0")) }
    var taxInclusive by remember(business.id) { mutableStateOf(business.taxInclusive) }
    var invoicePrefix by remember(business.id) { mutableStateOf(business.invoicePrefix) }
    var deliveryPrefix by remember(business.id) { mutableStateOf(business.deliveryPrefix) }
    var creditNotePrefix by remember(business.id) { mutableStateOf(business.creditNotePrefix) }
    var poPrefix by remember(business.id) { mutableStateOf(business.poPrefix) }
    var dateFormat by remember(business.id) { mutableStateOf(business.dateFormat) }
    var timeZone by remember(business.id) { mutableStateOf(business.timeZone) }
    var defaultUnit by remember(business.id) { mutableStateOf(business.defaultUnit) }
    var invoiceFooter by remember(business.id) { mutableStateOf(business.invoiceFooter) }
    var showCloseDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                Text(
                    stringResource(if (data.isOwner) R.string.settings_title_owner else R.string.settings_title_user),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        }

        // Workspaces Switcher
        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.settings_workspaces), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = onOpenWorkspaceSetup) {
                            Icon(Icons.Filled.AddBusiness, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.settings_new_join_demo))
                        }
                    }
                    data.businessLinks.forEach { link ->
                        val isCurrent = link.businessId == business.id
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(link.businessName + if (link.demoWorkspace) " (DEMO)" else "", style = MaterialTheme.typography.titleSmall)
                                Text("${link.currencyCode} • ${link.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RoleBadge(link.parsedRole())
                            Spacer(modifier = Modifier.width(8.dp))
                            if (isCurrent) {
                                StatusPill("Active", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            } else if (link.active()) {
                                OutlinedButton(onClick = { viewModel.switchBusiness(link.businessId) }) { Text(stringResource(R.string.action_switch)) }
                            }
                        }
                    }
                }
            }
        }

        // Theme & Sync Honesty Card
        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_appearance_sync), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.settings_sync_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Owner-Only Business Settings Form
        if (data.isOwner) {
            item {
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.settings_business_config), style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Business Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                        ExposedDropdownMenuBox(expanded = currencyExpanded, onExpandedChange = { currencyExpanded = it }) {
                            val opt = MoneyMath.supportedCurrencies.firstOrNull { it.code == currencyCode }
                            OutlinedTextField(
                                value = opt?.let { "${it.code} (${it.symbol.trim()}) — ${it.name}" } ?: currencyCode,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.setup_currency_label)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = currencyExpanded) },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = currencyExpanded, onDismissRequest = { currencyExpanded = false }) {
                                MoneyMath.supportedCurrencies.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text("${option.code} (${option.symbol.trim()}) — ${option.name}") },
                                        onClick = { currencyCode = option.code; currencyExpanded = false }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = country, onValueChange = { country = it }, label = { Text("Country") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = defaultUnit, onValueChange = { defaultUnit = it }, label = { Text("Default Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = taxReg, onValueChange = { taxReg = it }, label = { Text("Tax Registration / TRN / VAT #") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Enable Tax", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = taxEnabled, onCheckedChange = { taxEnabled = it })
                        }
                        if (taxEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = taxName, onValueChange = { taxName = it }, label = { Text(stringResource(R.string.setup_tax_name_label)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = taxRateText, onValueChange = { taxRateText = it }, label = { Text(stringResource(R.string.setup_tax_rate_label)) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            OutlinedTextField(
                                value = customTaxRateText,
                                onValueChange = { customTaxRateText = it },
                                label = { Text(stringResource(R.string.setup_custom_tax_rate_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.setup_tax_inclusive), style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = taxInclusive, onCheckedChange = { taxInclusive = it })
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = deliveryPrefix, onValueChange = { deliveryPrefix = it }, label = { Text("Delivery Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = invoicePrefix, onValueChange = { invoicePrefix = it }, label = { Text("Invoice Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = creditNotePrefix, onValueChange = { creditNotePrefix = it }, label = { Text("Credit Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = poPrefix, onValueChange = { poPrefix = it }, label = { Text("PO Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = dateFormat, onValueChange = { dateFormat = it }, label = { Text("Date Format") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = timeZone, onValueChange = { timeZone = it }, label = { Text(stringResource(R.string.setup_timezone_label)) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = invoiceFooter, onValueChange = { invoiceFooter = it }, label = { Text("Invoice Footer") }, modifier = Modifier.fillMaxWidth())

                        Button(
                            onClick = {
                                val bps = (MoneyMath.parsePercentToBps(taxRateText) ?: business.taxRateBps.toInt()).toLong()
                                val customBps = (MoneyMath.parsePercentToBps(customTaxRateText) ?: business.customTaxRateBps.toInt()).toLong()
                                viewModel.saveBusinessSettings(
                                    name = name,
                                    country = country,
                                    currencyCode = currencyCode,
                                    address = address,
                                    phone = phone,
                                    email = email,
                                    taxRegistrationNumber = taxReg,
                                    taxEnabled = taxEnabled,
                                    taxName = taxName,
                                    taxRateBps = bps,
                                    customTaxRateBps = customBps,
                                    taxInclusive = taxInclusive,
                                    invoicePrefix = invoicePrefix,
                                    deliveryPrefix = deliveryPrefix,
                                    creditNotePrefix = creditNotePrefix,
                                    poPrefix = poPrefix,
                                    dateFormat = dateFormat,
                                    timeZone = timeZone,
                                    language = business.language,
                                    defaultUnit = defaultUnit,
                                    invoiceFooter = invoiceFooter
                                )
                            },
                            enabled = !busy && name.trim().length >= 2,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_business_settings_btn")
                        ) { Text(stringResource(R.string.settings_save_btn)) }

                        OutlinedButton(
                            onClick = { showCloseDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) { Text(stringResource(R.string.settings_close_btn)) }
                    }
                }
            }
        }

        // Sign Out
        item {
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("${stringResource(R.string.action_sign_out)} (${data.userProfile?.email ?: "Account"})")
            }
        }
    }

    if (showCloseDialog) {
        ConfirmDestructiveDialog(
            title = "Close ${business.name}?",
            message = "This marks the business workspace as CLOSED and logs the action in the immutable audit trail. Please export an encrypted backup first.",
            confirmLabel = "Mark Business Closed",
            onConfirm = {
                viewModel.closeBusiness { showCloseDialog = false }
            },
            onDismiss = { showCloseDialog = false }
        )
    }
}
