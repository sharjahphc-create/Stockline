package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.attemptAutoSignIn
import com.example.data.onGoogleSignInClicked
import com.example.domain.CurrencyOption
import com.example.domain.MoneyMath
import com.example.ui.components.StockCard

@Composable
fun AuthScreen(onAuthSuccess: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = { /* Wait for interactive Google Sign-In */ },
            scope = scope,
            onAuthError = { msg -> errorMessage = msg }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_stockline_hero_1796108377698),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(20.dp)),
                    contentScale = ContentScale.Crop
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.img_stockline_icon_clean),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.height(20.dp))

                StockCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FeatureRow(
                            Icons.Outlined.Inventory2,
                            stringResource(R.string.auth_feature_fefo_title),
                            stringResource(R.string.auth_feature_fefo_desc)
                        )
                        FeatureRow(
                            Icons.Outlined.LocalShipping,
                            stringResource(R.string.auth_feature_atomic_title),
                            stringResource(R.string.auth_feature_atomic_desc)
                        )
                        FeatureRow(
                            Icons.Outlined.VerifiedUser,
                            stringResource(R.string.auth_feature_rbac_title),
                            stringResource(R.string.auth_feature_rbac_desc)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                Button(
                    onClick = {
                        errorMessage = null
                        isLoading = true
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                isLoading = false
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                errorMessage = msg
                            },
                            scope = scope,
                            onAuthCancelled = {
                                isLoading = false
                            }
                        )
                    },
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.auth_signing_in))
                    } else {
                        Text(
                            text = stringResource(R.string.auth_sign_in_google),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.auth_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FeatureRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceSetupScreen(
    userDisplayName: String,
    busy: Boolean,
    onCreateBusiness: (
        name: String,
        country: String,
        currencyCode: String,
        taxEnabled: Boolean,
        taxName: String,
        taxRateBps: Long,
        customTaxRateBps: Long,
        taxInclusive: Boolean,
        timeZone: String,
        address: String,
        phone: String
    ) -> Unit,
    onLaunchDemo: () -> Unit,
    onJoinInvite: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var mode by remember { mutableStateOf("CHOOSE") } // CHOOSE, CREATE, JOIN
    var bizName by remember { mutableStateOf("") }
    // FIX 9: No hardcoded Philippines / PHP / 12% VAT default. Owner selects their country first.
    var selectedCountryOption by remember { mutableStateOf<CurrencyOption?>(null) }
    var countryExpanded by remember { mutableStateOf(false) }
    var selectedCurrency by remember { mutableStateOf<CurrencyOption?>(null) }
    var currencyExpanded by remember { mutableStateOf(false) }
    var country by remember { mutableStateOf("") }
    var timeZone by remember { mutableStateOf("UTC") }
    var taxEnabled by remember { mutableStateOf(true) }
    var taxName by remember { mutableStateOf("VAT") }
    var taxRateText by remember { mutableStateOf("") }
    var customTaxRateText by remember { mutableStateOf("0") }
    var taxInclusive by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.setup_welcome, userDisplayName), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            stringResource(R.string.setup_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onSignOut) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = stringResource(R.string.action_sign_out), modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_sign_out))
                    }
                }

                when (mode) {
                    "CHOOSE" -> {
                        StockCard(onClick = { mode = "CREATE" }, modifier = Modifier.fillMaxWidth().testTag("setup_create_card")) {
                            Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.AddBusiness, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.setup_create_title), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(R.string.setup_create_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        StockCard(onClick = { mode = "JOIN" }, modifier = Modifier.fillMaxWidth().testTag("setup_join_card")) {
                            Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.setup_join_title), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(R.string.setup_join_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        StockCard(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Science, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(26.dp))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(stringResource(R.string.setup_demo_title), style = MaterialTheme.typography.titleMedium)
                                }
                                Text(
                                    stringResource(R.string.setup_demo_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(
                                    onClick = onLaunchDemo,
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("launch_demo_button")
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.setup_demo_seeding))
                                    } else {
                                        Text(stringResource(R.string.setup_demo_button))
                                    }
                                }
                            }
                        }
                    }

                    "CREATE" -> {
                        StockCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.setup_business_profile), style = MaterialTheme.typography.titleLarge)
                                OutlinedTextField(
                                    value = bizName,
                                    onValueChange = { bizName = it },
                                    label = { Text(stringResource(R.string.setup_business_name_label)) },
                                    placeholder = { Text(stringResource(R.string.setup_business_name_hint)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("create_business_name_input")
                                )

                                // FIX 9: Country-first selection that populates currency, tax rate, and timezone
                                ExposedDropdownMenuBox(
                                    expanded = countryExpanded,
                                    onExpandedChange = { countryExpanded = it }
                                ) {
                                    OutlinedTextField(
                                        value = selectedCountryOption?.let {
                                            "${it.defaultCountry} (${it.code} • ${it.defaultTaxName} ${MoneyMath.formatBpsAsPercent(it.defaultTaxRateBps)})"
                                        } ?: country.ifBlank { "" },
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text(stringResource(R.string.setup_country_label)) },
                                        placeholder = { Text(stringResource(R.string.setup_country_placeholder)) },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = countryExpanded) },
                                        modifier = Modifier
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                            .fillMaxWidth()
                                            .testTag("setup_country_dropdown")
                                    )
                                    ExposedDropdownMenu(expanded = countryExpanded, onDismissRequest = { countryExpanded = false }) {
                                        MoneyMath.supportedCurrencies.forEach { option ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text("${option.defaultCountry} — ${option.code} (${option.defaultTaxName} ${MoneyMath.formatBpsAsPercent(option.defaultTaxRateBps)})")
                                                },
                                                onClick = {
                                                    selectedCountryOption = option
                                                    selectedCurrency = option
                                                    country = option.defaultCountry
                                                    timeZone = option.defaultTimeZone
                                                    taxName = option.defaultTaxName
                                                    taxRateText = (option.defaultTaxRateBps / 100.0).toString().removeSuffix(".0")
                                                    countryExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }

                                ExposedDropdownMenuBox(
                                    expanded = currencyExpanded,
                                    onExpandedChange = { currencyExpanded = it }
                                ) {
                                    OutlinedTextField(
                                        value = selectedCurrency?.let { "${it.code} (${it.symbol.trim()}) — ${it.name}" } ?: "",
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text(stringResource(R.string.setup_currency_label)) },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = currencyExpanded) },
                                        modifier = Modifier
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                            .fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = currencyExpanded, onDismissRequest = { currencyExpanded = false }) {
                                        MoneyMath.supportedCurrencies.forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text("${option.code} (${option.symbol.trim()}) — ${option.name}") },
                                                onClick = {
                                                    selectedCurrency = option
                                                    currencyExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = timeZone,
                                    onValueChange = { timeZone = it },
                                    label = { Text(stringResource(R.string.setup_timezone_label)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(stringResource(R.string.setup_enable_tax), style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = taxEnabled, onCheckedChange = { taxEnabled = it })
                                }

                                if (taxEnabled) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = taxName,
                                            onValueChange = { taxName = it },
                                            label = { Text(stringResource(R.string.setup_tax_name_label)) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = taxRateText,
                                            onValueChange = { taxRateText = it },
                                            label = { Text(stringResource(R.string.setup_tax_rate_label)) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = customTaxRateText,
                                        onValueChange = { customTaxRateText = it },
                                        label = { Text(stringResource(R.string.setup_custom_tax_rate_label)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(stringResource(R.string.setup_tax_inclusive), style = MaterialTheme.typography.bodyMedium)
                                        Switch(checked = taxInclusive, onCheckedChange = { taxInclusive = it })
                                    }
                                }

                                OutlinedTextField(
                                    value = phone,
                                    onValueChange = { phone = it },
                                    label = { Text(stringResource(R.string.setup_phone_label)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = address,
                                    onValueChange = { address = it },
                                    label = { Text(stringResource(R.string.setup_address_label)) },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { mode = "CHOOSE" }, modifier = Modifier.weight(1f).height(48.dp)) {
                                        Text(stringResource(R.string.action_back))
                                    }
                                    Button(
                                        onClick = {
                                            val curr = selectedCurrency ?: return@Button
                                            val bps = (MoneyMath.parsePercentToBps(taxRateText) ?: curr.defaultTaxRateBps).toLong()
                                            val customBps = (MoneyMath.parsePercentToBps(customTaxRateText) ?: 0).toLong()
                                            onCreateBusiness(
                                                bizName,
                                                country.ifBlank { curr.defaultCountry },
                                                curr.code,
                                                taxEnabled,
                                                taxName,
                                                bps,
                                                customBps,
                                                taxInclusive,
                                                timeZone.ifBlank { curr.defaultTimeZone },
                                                address,
                                                phone
                                            )
                                        },
                                        enabled = !busy && bizName.trim().length >= 2 && selectedCurrency != null,
                                        modifier = Modifier.weight(1.4f).height(48.dp).testTag("create_business_submit")
                                    ) {
                                        Text(stringResource(if (busy) R.string.setup_creating else R.string.setup_create_submit))
                                    }
                                }
                            }
                        }
                    }

                    "JOIN" -> {
                        StockCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.setup_join_heading), style = MaterialTheme.typography.titleLarge)
                                Text(
                                    stringResource(R.string.setup_join_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = inviteCode,
                                    onValueChange = { inviteCode = it.uppercase() },
                                    label = { Text(stringResource(R.string.setup_invite_code_label)) },
                                    placeholder = { Text("e.g. SL-A4K9M2P7") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("join_invite_code_input")
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { mode = "CHOOSE" }, modifier = Modifier.weight(1f).height(48.dp)) {
                                        Text(stringResource(R.string.action_back))
                                    }
                                    Button(
                                        onClick = { onJoinInvite(inviteCode) },
                                        enabled = !busy && inviteCode.trim().length >= 4,
                                        modifier = Modifier.weight(1.4f).height(48.dp).testTag("join_business_submit")
                                    ) {
                                        Text(stringResource(if (busy) R.string.setup_joining else R.string.setup_join_submit))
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

@Composable
fun DeactivatedAccessScreen(
    businessName: String,
    onSignOut: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        StockCard(modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = stringResource(R.string.access_deactivated_title),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(44.dp)
                )
                Text(stringResource(R.string.access_deactivated_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.access_deactivated_desc, businessName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onSignOut,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(stringResource(R.string.action_sign_out))
                }
            }
        }
    }
}
