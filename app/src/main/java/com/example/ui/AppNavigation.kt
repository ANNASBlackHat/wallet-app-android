package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.AuthScreen
import com.example.auth.signOutUser
import com.example.data.WalletRepository
import com.example.ui.screens.HealthScreen
import com.example.ui.screens.MonthScreen
import com.example.ui.screens.MoreScreen
import com.example.ui.screens.PlacesScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.screens.RuleEditorScreen
import com.example.ui.screens.RulesListScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupChecklistScreen
import com.example.ui.screens.TodayScreen
import com.example.ui.screens.TransactionDetailScreen
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

object WalletRoutes {
    const val TODAY = "today"
    const val REVIEW = "review"
    const val MONTH = "month"
    const val MORE = "more"
    const val DETAIL = "detail/{expenseId}"
    const val NEW_EXPENSE = "detail_new"
    const val RULES = "rules"
    const val RULE_EDITOR = "rule_editor?ruleId={ruleId}&fromExpenseId={fromExpenseId}"
    const val PLACES = "places"
    const val HEALTH = "health"
    const val SETUP = "setup"
    const val SETTINGS = "settings"

    fun detail(expenseId: String) = "detail/$expenseId"
    fun ruleEditor(ruleId: String? = null, fromExpenseId: String? = null): String {
        val r = ruleId.orEmpty()
        val e = fromExpenseId.orEmpty()
        return "rule_editor?ruleId=$r&fromExpenseId=$e"
    }
}

private data class TopDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val topDestinations = listOf(
    TopDestination(WalletRoutes.TODAY, "Today", Icons.Rounded.Today, Icons.Outlined.Today),
    TopDestination(WalletRoutes.REVIEW, "Review", Icons.Rounded.Inbox, Icons.Outlined.Inbox),
    TopDestination(WalletRoutes.MONTH, "Month", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
    TopDestination(WalletRoutes.MORE, "More", Icons.Rounded.MoreHoriz, Icons.Outlined.MoreHoriz)
)

@Composable
fun AppNavigation(initialNavTarget: String? = null) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val context = LocalContext.current
        var resolvedWalletId by remember(user.uid, user.email) { mutableStateOf<String?>(null) }
        var resolveError by remember(user.uid, user.email) { mutableStateOf<String?>(null) }
        var retryTick by remember { mutableStateOf(0) }

        LaunchedEffect(user.uid, user.email, retryTick) {
            resolveError = null
            try {
                resolvedWalletId = WalletRepository(context).resolveWalletId()
            } catch (e: Exception) {
                resolveError = e.message ?: "Unable to load wallet"
            }
        }

        val walletId = resolvedWalletId
        when {
            walletId != null -> {
                key(walletId) {
                    AuthenticatedWalletShell(
                        currentUserId = walletId,
                        userEmail = user.email,
                        initialNavTarget = initialNavTarget
                    )
                }
            }
            resolveError != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Column(
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(text = resolveError ?: "Unable to load wallet")
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { retryTick++ }) {
                            Text("Retry")
                        }
                    }
                }
            }
            else -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedWalletShell(
    currentUserId: String,
    userEmail: String?,
    initialNavTarget: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val vm: WalletViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                WalletViewModel.create(context, currentUserId)
            }
        }
    )

    val state by vm.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(initialNavTarget) {
        if (!initialNavTarget.isNullOrBlank()) {
            navController.navigate(initialNavTarget) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is WalletUiEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.text)
                }
                is WalletUiEvent.ShowUndoDelete -> {
                    val result = snackbarHostState.showSnackbar(
                        message = "Transaction deleted",
                        actionLabel = "Undo",
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        vm.restoreDeletedExpense(event.deletedExpense)
                    }
                }
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomOrRail = currentRoute in topDestinations.map { it.route }
    val pendingCount = state.pendingReviewItems.size
    val showMoreWarningDot = state.health != null && !state.health!!.coreSetupDone

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showBottomOrRail && !isWideScreen) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        topDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        pendingCount = pendingCount,
                                        showMoreWarningDot = showMoreWarningDot
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showBottomOrRail && isWideScreen) {
                    NavigationRail {
                        topDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        pendingCount = pendingCount,
                                        showMoreWarningDot = showMoreWarningDot
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = WalletRoutes.TODAY
                    ) {
                        composable(WalletRoutes.TODAY) {
                            TodayScreen(
                                state = state,
                                onOpenReview = { navController.navigate(WalletRoutes.REVIEW) },
                                onOpenSetupChecklist = { navController.navigate(WalletRoutes.SETUP) },
                                onOpenTransaction = { id -> navController.navigate(WalletRoutes.detail(id)) },
                                onAddManualTransaction = { navController.navigate(WalletRoutes.NEW_EXPENSE) },
                                onConfirmExpense = { vm.confirmExpense(it) },
                                onDeleteExpense = { vm.deleteExpenseWithUndo(it) },
                                onCountAsExpense = { vm.countTransferAsExpense(it) }
                            )
                        }

                        composable(WalletRoutes.REVIEW) {
                            ReviewScreen(
                                state = state,
                                onConfirmCategory = { exp, cat -> vm.confirmExpense(exp, cat) },
                                onSaveEditedAmountAndConfirm = { exp, amt, cat ->
                                    vm.saveExpense(
                                        exp.copy(amount = amt, category = cat, status = "confirmed", name = exp.merchant ?: "Captured payment"),
                                        isNew = false
                                    )
                                },
                                onOpenEdit = { id -> navController.navigate(WalletRoutes.detail(id)) },
                                onMarkNotExpense = { vm.markNotAnExpense(it) },
                                onDelete = { vm.deleteExpenseWithUndo(it) }
                            )
                        }

                        composable(WalletRoutes.MONTH) {
                            MonthScreen(
                                state = state,
                                onSelectMonth = { vm.selectMonth(it) },
                                onRecomputeMonth = { vm.recomputeMonth(it) },
                                onOpenTransaction = { id -> navController.navigate(WalletRoutes.detail(id)) },
                                onCountAsExpense = { vm.countTransferAsExpense(it) }
                            )
                        }

                        composable(WalletRoutes.MORE) {
                            MoreScreen(
                                state = state,
                                userEmail = userEmail,
                                onOpenRules = { navController.navigate(WalletRoutes.RULES) },
                                onOpenPlaces = { navController.navigate(WalletRoutes.PLACES) },
                                onOpenHealth = { navController.navigate(WalletRoutes.HEALTH) },
                                onOpenSetup = { navController.navigate(WalletRoutes.SETUP) },
                                onOpenSettings = { navController.navigate(WalletRoutes.SETTINGS) }
                            )
                        }

                        composable(
                            route = WalletRoutes.DETAIL,
                            arguments = listOf(navArgument("expenseId") { type = NavType.StringType })
                        ) { entry ->
                            val expenseId = entry.arguments?.getString("expenseId").orEmpty()
                            val found = (state.todayItems + state.monthExpenses + state.pendingReviewItems)
                                .firstOrNull { it.expense.id == expenseId }?.expense
                            TransactionDetailScreen(
                                existingExpense = found,
                                onBack = { navController.popBackStack() },
                                onSave = { exp, isNew ->
                                    vm.saveExpense(exp, isNew) { navController.popBackStack() }
                                },
                                onDelete = { exp ->
                                    vm.deleteExpenseWithUndo(exp)
                                    navController.popBackStack()
                                },
                                onAlwaysUseCategoryForMerchant = { exp, cat ->
                                    vm.confirmExpense(exp, cat)
                                },
                                onMakeRuleFromExpense = { exp ->
                                    navController.navigate(WalletRoutes.ruleEditor(fromExpenseId = exp.id))
                                },
                                onSplitExpense = { exp, rows ->
                                    vm.splitExpense(exp, rows) { navController.popBackStack() }
                                }
                            )
                        }

                        composable(WalletRoutes.NEW_EXPENSE) {
                            TransactionDetailScreen(
                                existingExpense = null,
                                onBack = { navController.popBackStack() },
                                onSave = { exp, isNew ->
                                    vm.saveExpense(exp, isNew) { navController.popBackStack() }
                                },
                                onDelete = {},
                                onAlwaysUseCategoryForMerchant = { _, _ -> },
                                onMakeRuleFromExpense = {},
                                onSplitExpense = { _, _ -> }
                            )
                        }

                        composable(WalletRoutes.RULES) {
                            RulesListScreen(
                                state = state,
                                onBack = { navController.popBackStack() },
                                onCreateRule = { navController.navigate(WalletRoutes.ruleEditor()) },
                                onEditRule = { id -> navController.navigate(WalletRoutes.ruleEditor(ruleId = id)) },
                                onToggleRule = { rule, enabled -> vm.toggleRuleEnabled(rule, enabled) },
                                onMoveRule = { from, to -> vm.moveRule(from, to) },
                                onDeleteRule = { id -> vm.deleteRule(id) }
                            )
                        }

                        composable(
                            route = WalletRoutes.RULE_EDITOR,
                            arguments = listOf(
                                navArgument("ruleId") { type = NavType.StringType; defaultValue = "" },
                                navArgument("fromExpenseId") { type = NavType.StringType; defaultValue = "" }
                            )
                        ) { entry ->
                            val ruleId = entry.arguments?.getString("ruleId").orEmpty()
                            val fromExpId = entry.arguments?.getString("fromExpenseId").orEmpty()
                            val existingRule = state.rules.firstOrNull { it.id == ruleId }
                            val prefillExpense = (state.todayItems + state.monthExpenses + state.pendingReviewItems)
                                .firstOrNull { it.expense.id == fromExpId }?.expense
                            RuleEditorScreen(
                                existingRule = existingRule,
                                prefillExpense = prefillExpense,
                                savedPlaces = state.places,
                                nextPriority = state.rules.size,
                                onBack = { navController.popBackStack() },
                                onSaveRule = { rule ->
                                    vm.saveRule(rule) { navController.popBackStack() }
                                },
                                onTestRule = { rule -> vm.testRuleAgainstRecent50(rule) }
                            )
                        }

                        composable(WalletRoutes.PLACES) {
                            PlacesScreen(
                                state = state,
                                onBack = { navController.popBackStack() },
                                onSavePlaceFromGps = { name, radius, cat ->
                                    vm.savePlaceFromCurrentLocation(name, radius, cat)
                                },
                                onDeletePlace = { id -> vm.deletePlace(id) }
                            )
                        }

                        composable(WalletRoutes.HEALTH) {
                            HealthScreen(
                                state = state,
                                onBack = { navController.popBackStack() },
                                onRefreshHealth = { vm.refreshHealth() },
                                onRetrySync = { vm.retryCaptureSync() },
                                onAddPackageToAllowlist = { pkg -> vm.toggleAllowlistPackage(pkg, true) },
                                onSimulateCapture = { title, text, pkg -> vm.simulateSampleCapture(title, text, pkg) }
                            )
                        }

                        composable(WalletRoutes.SETUP) {
                            SetupChecklistScreen(
                                state = state,
                                userEmail = userEmail,
                                onBack = { navController.popBackStack() },
                                onRefreshHealth = { vm.refreshHealth() },
                                onTogglePackage = { pkg, enabled -> vm.toggleAllowlistPackage(pkg, enabled) }
                            )
                        }

                        composable(WalletRoutes.SETTINGS) {
                            SettingsScreen(
                                state = state,
                                onBack = { navController.popBackStack() },
                                onTogglePackage = { pkg, enabled -> vm.toggleAllowlistPackage(pkg, enabled) },
                                onRetentionChange = { days -> vm.setRawRetentionDays(days) },
                                onUpdateMemory = { key, name, cat -> vm.updateMerchantMemory(key, name, cat) },
                                onDeleteMemory = { key -> vm.deleteMerchantMemory(key) },
                                onDeleteAllRawCaptures = { vm.deleteAllRawCaptures() },
                                onSignOut = {
                                    signOutUser(credentialManager, scope)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationIcon(
    dest: TopDestination,
    selected: Boolean,
    pendingCount: Int,
    showMoreWarningDot: Boolean
) {
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    when (dest.route) {
        WalletRoutes.REVIEW if pendingCount > 0 -> {
            BadgedBox(badge = { Badge { Text(pendingCount.toString()) } }) {
                Icon(icon, contentDescription = dest.label)
            }
        }
        WalletRoutes.MORE if showMoreWarningDot -> {
            BadgedBox(badge = { Badge() }) {
                Icon(icon, contentDescription = dest.label)
            }
        }
        else -> Icon(icon, contentDescription = dest.label)
    }
}
