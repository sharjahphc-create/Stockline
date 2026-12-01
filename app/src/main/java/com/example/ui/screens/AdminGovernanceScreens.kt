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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.BusinessMember
import com.example.data.MemberRole
import com.example.data.MemberStatus
import com.example.data.reauthenticateWithGoogle
import com.example.domain.PdfDocumentGenerator
import com.example.ui.StockLineViewModel
import com.example.ui.WorkspaceData
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoCodeText
import com.example.ui.components.RoleBadge
import com.example.ui.components.SearchInputBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StockCard

@Composable
fun EmployeesSubScreen(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val clipboard = LocalClipboardManager.current
    val lastInviteCode by viewModel.lastInviteCode.collectAsState()
    var deactivateTarget by remember { mutableStateOf<BusinessMember?>(null) }
    var transferTarget by remember { mutableStateOf<BusinessMember?>(null) }
    var transferConfirmText by remember { mutableStateOf("") }
    var reauthenticating by remember { mutableStateOf(false) }

    val activeAdmins = remember(data.members) {
        data.members.filter { it.parsedRole() == MemberRole.ADMIN && it.active() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                Column {
                    Text(stringResource(R.string.employees_title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.employees_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Invite Team Member", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (data.isOwner) "Generate a one-time workspace invite code for an Admin or operational User."
                        else "Admins can invite operational Users. Only the Primary Owner can appoint Admins.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { viewModel.generateInviteCode(MemberRole.USER) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("invite_user_btn")
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Invite USER")
                        }
                        if (data.isOwner) {
                            Button(
                                onClick = { viewModel.generateInviteCode(MemberRole.ADMIN) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("invite_admin_btn")
                            ) {
                                Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Invite ADMIN")
                            }
                        }
                    }

                    if (!lastInviteCode.isNullOrBlank()) {
                        StockCard(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Latest Invite Code", style = MaterialTheme.typography.labelSmall)
                                    Text(lastInviteCode!!, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(lastInviteCode!!))
                                    viewModel.showMessage("Invite code copied to clipboard.")
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy invite code")
                                }
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader(title = "Staff Directory (${data.members.size})") }

        items(data.members, key = { it.id }) { m ->
            val role = m.parsedRole()
            val isSelf = m.userId == viewModel.currentUserId
            val canManageTarget = !isSelf && role != MemberRole.OWNER && (data.isOwner || role == MemberRole.USER)

            StockCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (isSelf) "${m.displayName} (You)" else m.displayName,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(m.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RoleBadge(role)
                            StatusPill(
                                text = m.status,
                                containerColor = if (m.active()) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                                contentColor = if (m.active()) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                    if (canManageTarget) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (data.isOwner && m.active()) {
                                val nextRole = if (role == MemberRole.ADMIN) MemberRole.USER else MemberRole.ADMIN
                                OutlinedButton(
                                    onClick = { viewModel.updateMember(m, nextRole, MemberStatus.ACTIVE) },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (nextRole == MemberRole.ADMIN) "Make ADMIN" else "Set USER")
                                }
                            }
                            if (m.active()) {
                                OutlinedButton(
                                    onClick = { deactivateTarget = m },
                                    enabled = !busy,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Deactivate")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { viewModel.updateMember(m, role, MemberStatus.ACTIVE) },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Reactivate")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (data.isOwner) {
            item {
                StockCard(
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.SwapHoriz, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.ownership_transfer_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            stringResource(R.string.ownership_transfer_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (activeAdmins.isEmpty()) {
                            Text(
                                "Promote or invite an active Admin first to enable ownership transfer.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            activeAdmins.forEach { admin ->
                                OutlinedButton(
                                    onClick = {
                                        transferConfirmText = ""
                                        transferTarget = admin
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Transfer Ownership to ${admin.displayName}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deactivateTarget?.let { target ->
        ConfirmDestructiveDialog(
            title = "Deactivate ${target.displayName}?",
            message = "Access will be revoked immediately at the database level. Their historical deliveries, payments, and audit logs remain preserved.",
            confirmLabel = "Deactivate Immediately",
            onConfirm = {
                viewModel.updateMember(target, target.parsedRole(), MemberStatus.DEACTIVATED)
                deactivateTarget = null
            },
            onDismiss = { deactivateTarget = null }
        )
    }

    transferTarget?.let { admin ->
        val cancelledMsg = stringResource(R.string.ownership_transfer_cancelled)
        AlertDialog(
            onDismissRequest = { if (!reauthenticating) transferTarget = null },
            title = { Text(stringResource(R.string.ownership_transfer_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "You are transferring Primary Owner authority of ${data.activeBusiness?.name} to ${admin.displayName} (${admin.email}). You will become an ADMIN immediately."
                    )
                    Text(
                        stringResource(R.string.ownership_transfer_reauth_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = transferConfirmText,
                        onValueChange = { transferConfirmText = it },
                        label = { Text(stringResource(R.string.ownership_transfer_type_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("transfer_confirm_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        reauthenticating = true
                        reauthenticateWithGoogle(
                            context = context,
                            credentialManager = credentialManager,
                            onReauthSuccess = {
                                reauthenticating = false
                                viewModel.transferOwnership(admin) { transferTarget = null }
                            },
                            onReauthError = { err ->
                                reauthenticating = false
                                viewModel.showMessage(err, isError = true)
                            },
                            onReauthCancelled = {
                                reauthenticating = false
                                viewModel.showMessage(cancelledMsg, isError = true)
                            },
                            scope = scope
                        )
                    },
                    enabled = !busy && !reauthenticating && transferConfirmText.trim().equals("TRANSFER", ignoreCase = true),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_transfer_ownership_btn")
                ) {
                    Text(if (reauthenticating) "Verifying Google…" else stringResource(R.string.ownership_transfer_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!reauthenticating) transferTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun AuditLogSubScreen(data: WorkspaceData, onBack: () -> Unit) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(data.auditLogs, search) {
        val q = search.trim().lowercase()
        data.auditLogs.filter { a ->
            q.isEmpty() ||
                a.action.lowercase().contains(q) ||
                a.actorName.lowercase().contains(q) ||
                a.summary.lowercase().contains(q) ||
                a.entityType.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Column {
                    Text("Immutable Audit Trail", style = MaterialTheme.typography.headlineSmall)
                    Text("Append-only server-enforced log of sensitive actions", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            SearchInputBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = "Search action, staff name, or summary...",
                testTag = "audit_search_input"
            )
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.History,
                    title = "No audit events match",
                    subtitle = "All business creations, stock adjustments, deliveries, payments, role changes, and backups are logged here."
                )
            }
        } else {
            items(filtered, key = { it.id }) { log ->
                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MonoCodeText(log.action, color = MaterialTheme.colorScheme.primary)
                            Text(
                                PdfDocumentGenerator.formatDateTime((log.createdAt?.seconds ?: 0L) * 1000L),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(log.summary, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${log.actorName} (${log.actorRole}) • ${log.entityType}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (log.beforeSummary.isNotBlank() || log.afterSummary.isNotBlank()) {
                            Text(
                                "${log.beforeSummary.ifBlank { "—" }}  →  ${log.afterSummary.ifBlank { "—" }}",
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
