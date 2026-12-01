package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.AndroidConnectivityObserver
import com.example.data.BackupRepository
import com.example.data.BusinessRepository
import com.example.data.ConnectivityObserver
import com.example.data.ErrorMessages
import com.example.data.InventoryRepository
import com.example.data.OperationsRepository
import com.example.data.ThemePreferences
import com.example.data.authStateFlow
import com.example.data.signOutSafely
import com.example.ui.StockLineViewModel
import com.example.ui.UiState
import com.example.ui.WorkspaceData
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DeactivatedAccessScreen
import com.example.ui.screens.DeliveriesScreen
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.MoreHubScreen
import com.example.ui.screens.ShopsScreen
import com.example.ui.screens.WorkspaceSetupScreen
import com.example.ui.theme.StockLineTheme
import com.example.ui.theme.ThemeMode
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val themePrefs = remember(context) { ThemePreferences(context.applicationContext) }
            val themeMode by themePrefs.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val scope = rememberCoroutineScope()

            StockLineTheme(themeMode = themeMode) {
                AppContent(
                    themeMode = themeMode,
                    onSetThemeMode = { newMode ->
                        scope.launch { themePrefs.setThemeMode(newMode) }
                    }
                )
            }
        }
    }
}

private enum class MainTab(
    @StringRes val adminLabelRes: Int,
    @StringRes val userLabelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    DASHBOARD(R.string.nav_dashboard, R.string.nav_home, Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    INVENTORY(R.string.nav_inventory, R.string.nav_stock, Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_inventory"),
    SHOPS(R.string.nav_shops, R.string.nav_shops, Icons.Filled.Storefront, Icons.Outlined.Storefront, "nav_shops"),
    DELIVERIES(R.string.nav_deliveries, R.string.nav_deliveries, Icons.Filled.LocalShipping, Icons.Outlined.LocalShipping, "nav_deliveries"),
    MORE(R.string.nav_more, R.string.nav_account, Icons.Filled.Menu, Icons.Outlined.Menu, "nav_more")
}

@Composable
private fun OfflineStatusBanner(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(),
        exit = shrinkVertically()
    ) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("offline_top_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = stringResource(R.string.cd_offline_status),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.offline_top_banner),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun AppContent(
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit
) {
    val context = LocalContext.current
    val connectivityObserver = remember(context) { AndroidConnectivityObserver(context.applicationContext) }
    val isOnline by connectivityObserver.isOnline.collectAsStateWithLifecycle(
        initialValue = connectivityObserver.isOnlineNow()
    )
    val authStateFlow = remember { Firebase.auth.authStateFlow() }
    val currentUser by authStateFlow.collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    Column(modifier = Modifier.fillMaxSize()) {
        OfflineStatusBanner(visible = !isOnline)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (currentUser == null) {
                AuthScreen(onAuthSuccess = { /* authStateFlow updates reactively */ })
            } else {
                val uid = currentUser!!.uid
                key(uid) {
                    StockLineAuthenticatedShell(
                        uid = uid,
                        displayName = currentUser?.displayName?.takeIf { it.isNotBlank() }
                            ?: currentUser?.email?.substringBefore("@")
                            ?: "User",
                        connectivityObserver = connectivityObserver,
                        isOnline = isOnline,
                        themeMode = themeMode,
                        onSetThemeMode = onSetThemeMode
                    )
                }
            }
        }
    }
}

@Composable
private fun StockLineAuthenticatedShell(
    uid: String,
    displayName: String,
    connectivityObserver: ConnectivityObserver,
    isOnline: Boolean,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: StockLineViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                StockLineViewModel(
                    businessRepo = BusinessRepository(db),
                    inventoryRepo = InventoryRepository(db),
                    operationsRepo = OperationsRepository(db),
                    backupRepo = BackupRepository(db),
                    connectivityObserver = connectivityObserver,
                    offlineActionMessage = app.getString(R.string.offline_action_blocked),
                    networkErrorActionMessage = app.getString(R.string.network_error_action_failed),
                    errorMessages = ErrorMessages.fromContext(app),
                    currentUserId = uid
                )
            }
        }
    )

    val uiState by viewModel.workspaceState.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var forceSetupOverlay by remember { mutableStateOf(false) }
    val retryLabel = stringResource(R.string.action_retry)

    LaunchedEffect(banner) {
        val msg = banner ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = msg.text,
            actionLabel = if (msg.retryAction != null) retryLabel else null,
            duration = if (msg.isError || msg.retryAction != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        viewModel.clearBanner()
        if (result == SnackbarResult.ActionPerformed) {
            msg.retryAction?.invoke()
        }
    }

    val performSignOut: () -> Unit = {
        signOutSafely(credentialManager, scope)
    }

    when (val state = uiState) {
        is UiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.syncing_workspace), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        is UiState.Error -> {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.unable_to_load_workspace), style = MaterialTheme.typography.titleLarge)
                    Text(state.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = performSignOut) { Text(stringResource(R.string.action_sign_out_retry)) }
                }
            }
        }
        is UiState.Success -> {
            val data = state.data
            val hasAnyBusiness = data.businessLinks.isNotEmpty()
            val activeLink = data.businessLinks.firstOrNull { it.businessId == data.activeBusiness?.id }
                ?: data.businessLinks.firstOrNull()

            when {
                !hasAnyBusiness || forceSetupOverlay -> {
                    if (forceSetupOverlay && hasAnyBusiness) {
                        BackHandler { forceSetupOverlay = false }
                    }
                    Scaffold(
                        snackbarHost = {
                            SnackbarHost(snackbarHostState) { snackbarData ->
                                Snackbar(snackbarData = snackbarData)
                            }
                        }
                    ) { _ ->
                        WorkspaceSetupScreen(
                            userDisplayName = data.userProfile?.displayName?.ifBlank { displayName } ?: displayName,
                            busy = busy,
                            onCreateBusiness = { name, country, curr, taxEn, taxName, taxBps, customTaxBps, taxInc, tz, addr, phone ->
                                viewModel.createBusiness(
                                    name = name,
                                    country = country,
                                    currencyCode = curr,
                                    taxEnabled = taxEn,
                                    taxName = taxName,
                                    taxRateBps = taxBps,
                                    customTaxRateBps = customTaxBps,
                                    taxInclusive = taxInc,
                                    timeZone = tz,
                                    address = addr,
                                    phone = phone
                                ) {
                                    forceSetupOverlay = false
                                }
                            },
                            onLaunchDemo = {
                                viewModel.launchDemoWorkspace { forceSetupOverlay = false }
                            },
                            onJoinInvite = { code ->
                                viewModel.joinByInviteCode(code) { forceSetupOverlay = false }
                            },
                            onSignOut = performSignOut
                        )
                    }
                }

                data.selfMember != null && !data.selfMember.active() -> {
                    DeactivatedAccessScreen(
                        businessName = activeLink?.businessName ?: "this business",
                        onSignOut = performSignOut
                    )
                }

                data.activeBusiness == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(stringResource(R.string.loading_business_ledger), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                else -> {
                    StockLineMainShell(
                        data = data,
                        viewModel = viewModel,
                        busy = busy,
                        isOnline = isOnline,
                        snackbarHostState = snackbarHostState,
                        themeMode = themeMode,
                        onSetThemeMode = onSetThemeMode,
                        onOpenWorkspaceSetup = { forceSetupOverlay = true },
                        onSignOut = performSignOut
                    )
                }
            }
        }
    }
}

@Composable
private fun StockLineMainShell(
    data: WorkspaceData,
    viewModel: StockLineViewModel,
    busy: Boolean,
    isOnline: Boolean,
    snackbarHostState: SnackbarHostState,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    onOpenWorkspaceSetup: () -> Unit,
    onSignOut: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(MainTab.DASHBOARD) }
    var openDeliveryBuilderFlag by remember { mutableStateOf(false) }
    var openQuickPaymentFlag by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = if (isOnline) {
                WindowInsets.safeDrawing
            } else {
                WindowInsets.safeDrawing.exclude(WindowInsets.statusBars)
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            val label = stringResource(if (data.isAdminOrOwner) tab.adminLabelRes else tab.userLabelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        MainTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            val label = stringResource(if (data.isAdminOrOwner) tab.adminLabelRes else tab.userLabelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (selectedTab) {
                        MainTab.DASHBOARD -> DashboardScreen(
                            data = data,
                            currentUserId = viewModel.currentUserId,
                            onNavigateInventory = { selectedTab = MainTab.INVENTORY },
                            onNavigateShops = { selectedTab = MainTab.SHOPS },
                            onNavigateDeliveries = { selectedTab = MainTab.DELIVERIES },
                            onQuickNewDelivery = {
                                openDeliveryBuilderFlag = true
                                selectedTab = MainTab.DELIVERIES
                            },
                            onQuickRecordPayment = {
                                openQuickPaymentFlag = true
                                selectedTab = MainTab.SHOPS
                            }
                        )
                        MainTab.INVENTORY -> InventoryScreen(
                            data = data,
                            viewModel = viewModel,
                            busy = busy
                        )
                        MainTab.SHOPS -> ShopsScreen(
                            data = data,
                            viewModel = viewModel,
                            busy = busy,
                            openPaymentDialogImmediately = openQuickPaymentFlag,
                            onConsumeQuickPaymentFlag = { openQuickPaymentFlag = false }
                        )
                        MainTab.DELIVERIES -> DeliveriesScreen(
                            data = data,
                            viewModel = viewModel,
                            busy = busy,
                            openBuilderImmediately = openDeliveryBuilderFlag,
                            onConsumeQuickDeliveryFlag = { openDeliveryBuilderFlag = false }
                        )
                        MainTab.MORE -> MoreHubScreen(
                            data = data,
                            viewModel = viewModel,
                            busy = busy,
                            themeMode = themeMode,
                            onSetThemeMode = onSetThemeMode,
                            onOpenWorkspaceSetup = onOpenWorkspaceSetup,
                            onSignOut = onSignOut
                        )
                    }
                }
            }
        }
    }
}
