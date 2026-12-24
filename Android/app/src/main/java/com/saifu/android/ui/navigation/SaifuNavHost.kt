package com.saifu.android.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.LocalSaifuColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.saifu.android.di.AppContainer
import com.saifu.android.system.SaifuWorkScheduler
import com.saifu.android.ui.screens.AddEditTransactionScreen
import com.saifu.android.ui.screens.AssetsScreen
import com.saifu.android.ui.screens.AutoBookkeepingScreen
import com.saifu.android.ui.screens.BillImportScreen
import com.saifu.android.ui.screens.BudgetScreen
import com.saifu.android.ui.screens.CalendarScreen
import com.saifu.android.ui.screens.CategoryManagementScreen
import com.saifu.android.ui.screens.CurrencyManagementScreen
import com.saifu.android.ui.screens.InstallmentsScreen
import com.saifu.android.ui.screens.LedgerManagementScreen
import com.saifu.android.ui.screens.LedgerScreen
import com.saifu.android.ui.screens.RecurringTransactionsScreen
import com.saifu.android.ui.screens.ReimbursementScreen
import com.saifu.android.ui.screens.SavingsGoalsScreen
import com.saifu.android.ui.screens.SearchScreen
import com.saifu.android.ui.screens.SecurityAndRemindersScreen
import com.saifu.android.ui.screens.SettingsScreen
import com.saifu.android.ui.screens.SharedLedgerScreen
import com.saifu.android.ui.screens.StatisticsScreen
import com.saifu.android.ui.screens.TagManagementScreen
import com.saifu.android.ui.screens.WebDavSyncScreen
import com.saifu.android.ui.theme.SaifuI18n
import com.saifu.android.ui.viewmodel.AddEditTransactionViewModel
import com.saifu.android.ui.viewmodel.AssetsViewModel
import com.saifu.android.ui.viewmodel.AutoBookkeepingViewModel
import com.saifu.android.ui.viewmodel.BillImportViewModel
import com.saifu.android.ui.viewmodel.BudgetViewModel
import com.saifu.android.ui.viewmodel.CategoryManagementViewModel
import com.saifu.android.ui.viewmodel.CurrencyManagementViewModel
import com.saifu.android.ui.viewmodel.InstallmentsViewModel
import com.saifu.android.ui.viewmodel.LedgerManagementViewModel
import com.saifu.android.ui.viewmodel.LedgerViewModel
import com.saifu.android.ui.viewmodel.RecurringTransactionsViewModel
import com.saifu.android.ui.viewmodel.ReimbursementViewModel
import com.saifu.android.ui.viewmodel.SavingsGoalsViewModel
import com.saifu.android.ui.viewmodel.SearchViewModel
import com.saifu.android.ui.viewmodel.SecurityAndRemindersViewModel
import com.saifu.android.ui.viewmodel.SettingsViewModel
import com.saifu.android.ui.viewmodel.SharedLedgerViewModel
import com.saifu.android.ui.viewmodel.StatisticsViewModel
import com.saifu.android.ui.viewmodel.TagManagementViewModel
import com.saifu.android.ui.viewmodel.WebDavSyncViewModel
import com.saifu.android.ui.viewmodel.viewModelFactory
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import java.time.YearMonth

private object Routes {
    const val LEDGER = "ledger"
    const val STATISTICS = "statistics"
    const val ASSETS = "assets"
    const val SETTINGS = "settings"

    const val ADD_EDIT = "add_edit?txId={txId}&type={type}&dateMs={dateMs}&mode={mode}"
    const val CALENDAR = "calendar"
    const val SEARCH = "search"
    const val BUDGET = "budget?anchor={anchor}"
    const val CATEGORIES = "categories"

    // Phase 2 routes
    const val TAGS = "tags"
    const val RECURRING = "recurring"
    const val REIMBURSEMENTS = "reimbursements"
    const val INSTALLMENTS = "installments"
    const val SECURITY_REMINDERS = "security_reminders"

    // Phase 3 routes
    const val LEDGERS = "ledgers"
    const val CURRENCIES = "currencies"
    const val BILL_IMPORT = "bill_import"
    const val WEBDAV_SYNC = "webdav_sync"

    // Phase 4 routes
    const val AUTO_BOOKKEEPING = "auto_bookkeeping"

    // Phase 5 routes
    const val SAVINGS_GOALS = "savings_goals"
    const val SHARED_LEDGER = "shared_ledger/{ledgerId}"

    fun sharedLedger(ledgerId: Long): String = "shared_ledger/$ledgerId"

    fun budget(anchor: String? = null): String {
        return "budget?anchor=${anchor.orEmpty()}"
    }

    fun addEdit(
        txId: Long? = null,
        type: TransactionType? = null,
        dateMs: Long? = null,
        mode: String? = null
    ): String {
        val idPart = txId ?: -1L
        val typePart = type?.name ?: ""
        val datePart = dateMs ?: -1L
        val modePart = mode.orEmpty()
        return "add_edit?txId=$idPart&type=$typePart&dateMs=$datePart&mode=$modePart"
    }
}

private data class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val TopTabs = listOf(
    TopTab(Routes.LEDGER, "明细", Icons.AutoMirrored.Rounded.ReceiptLong),
    TopTab(Routes.STATISTICS, "统计", Icons.Rounded.BarChart),
    TopTab(Routes.ASSETS, "资产", Icons.Rounded.AccountBalanceWallet),
    TopTab(Routes.SETTINGS, "设置", Icons.Rounded.Settings)
)

@Composable
fun SaifuAppRoot(
    container: AppContainer,
    pendingQuickAddType: TransactionType? = null,
    onConsumeQuickAdd: () -> Unit = {},
    pendingOpenRoute: String? = null,
    onConsumeOpenRoute: () -> Unit = {}
) {
    val navController = rememberNavController()
    LaunchedEffect(pendingQuickAddType) {
        if (pendingQuickAddType != null) {
            navController.navigate(Routes.addEdit(type = pendingQuickAddType))
            onConsumeQuickAdd()
        }
    }
    LaunchedEffect(pendingOpenRoute) {
        if (!pendingOpenRoute.isNullOrBlank()) {
            navController.navigate(pendingOpenRoute) {
                launchSingleTop = true
            }
            onConsumeOpenRoute()
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopTabs.any { it.route == currentRoute }

    // Shared LedgerViewModel so Ledger and Calendar share the active month seamlessly
    val ledgerViewModel: LedgerViewModel = viewModel(
        factory = viewModelFactory {
            LedgerViewModel(container.repository, container.themePreferences)
        }
    )

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                val saifuColors = LocalSaifuColors.current
                val strings = SaifuI18n.strings
                Column {
                    HorizontalDivider(color = saifuColors.cardBorder, thickness = 1.dp)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        TopTabs.forEach { tab ->
                            val tabLabel = when (tab.route) {
                                Routes.LEDGER -> strings.tabLedger
                                Routes.STATISTICS -> strings.tabStats
                                Routes.ASSETS -> strings.tabAssets
                                Routes.SETTINGS -> strings.tabSettings
                                else -> tab.label
                            }
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tabLabel) },
                                label = { Text(tabLabel) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = saifuColors.subtleText,
                                    unselectedTextColor = saifuColors.subtleText
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.LEDGER,
            modifier = Modifier
                .padding(bottom = innerPadding.calculateBottomPadding())
                .consumeWindowInsets(innerPadding)
        ) {
            composable(Routes.LEDGER) {
                LedgerScreen(
                    viewModel = ledgerViewModel,
                    onAddTransaction = { navController.navigate(Routes.addEdit()) },
                    onEditTransaction = { id -> navController.navigate(Routes.addEdit(txId = id)) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onOpenCalendar = { navController.navigate(Routes.CALENDAR) },
                    onOpenBudget = { anchor -> navController.navigate(Routes.budget(anchor)) },
                    onOpenLedgers = { navController.navigate(Routes.LEDGERS) },
                    onQuickOcr = { navController.navigate(Routes.addEdit(mode = "ocr")) },
                    onQuickVoice = { navController.navigate(Routes.addEdit(mode = "voice")) }
                )
            }

            composable(Routes.STATISTICS) {
                val vm: StatisticsViewModel = viewModel(
                    factory = viewModelFactory {
                        StatisticsViewModel(container.repository, container.themePreferences)
                    }
                )
                StatisticsScreen(
                    viewModel = vm,
                    onEditTransaction = { id -> navController.navigate(Routes.addEdit(txId = id)) }
                )
            }

            composable(Routes.ASSETS) {
                val vm: AssetsViewModel = viewModel(
                    factory = viewModelFactory { AssetsViewModel(container.repository) }
                )
                AssetsScreen(
                    viewModel = vm,
                    onQuickTransfer = {
                        navController.navigate(Routes.addEdit(type = TransactionType.TRANSFER))
                    },
                    onOpenInstallments = { navController.navigate(Routes.INSTALLMENTS) },
                    onOpenReimbursements = { navController.navigate(Routes.REIMBURSEMENTS) },
                    onOpenSavingsGoals = { navController.navigate(Routes.SAVINGS_GOALS) }
                )
            }

            composable(Routes.SETTINGS) {
                val vm: SettingsViewModel = viewModel(
                    factory = viewModelFactory {
                        SettingsViewModel(container.repository, container.themePreferences)
                    }
                )
                val pendingAutoCaptures by container.autoBookkeepingStore.pendingCaptures.collectAsStateWithLifecycle()
                SettingsScreen(
                    viewModel = vm,
                    pendingAutoCaptureCount = pendingAutoCaptures.size,
                    onOpenBudget = { navController.navigate(Routes.budget()) },
                    onOpenCategories = { navController.navigate(Routes.CATEGORIES) },
                    onOpenTags = { navController.navigate(Routes.TAGS) },
                    onOpenRecurring = { navController.navigate(Routes.RECURRING) },
                    onOpenReimbursements = { navController.navigate(Routes.REIMBURSEMENTS) },
                    onOpenInstallments = { navController.navigate(Routes.INSTALLMENTS) },
                    onOpenSavingsGoals = { navController.navigate(Routes.SAVINGS_GOALS) },
                    onOpenSecurityAndReminders = { navController.navigate(Routes.SECURITY_REMINDERS) },
                    onOpenLedgers = { navController.navigate(Routes.LEDGERS) },
                    onOpenCurrencies = { navController.navigate(Routes.CURRENCIES) },
                    onOpenBillImport = { navController.navigate(Routes.BILL_IMPORT) },
                    onOpenWebDavSync = { navController.navigate(Routes.WEBDAV_SYNC) },
                    onOpenAutoBookkeeping = { navController.navigate(Routes.AUTO_BOOKKEEPING) },
                    onSuppressAutoLock = { container.appLockController.suppressNextAutoLock() }
                )
            }

            composable(
                route = Routes.ADD_EDIT,
                arguments = listOf(
                    navArgument("txId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("type") { type = NavType.StringType; defaultValue = "" },
                    navArgument("dateMs") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("mode") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                val rawId = entry.arguments?.getLong("txId") ?: -1L
                val rawType = entry.arguments?.getString("type").orEmpty()
                val rawDate = entry.arguments?.getLong("dateMs") ?: -1L
                val rawMode = entry.arguments?.getString("mode").orEmpty()
                val txId = rawId.takeIf { it > 0L }
                val presetType = rawType.takeIf { it.isNotEmpty() }?.let {
                    runCatching { TransactionType.valueOf(it) }.getOrNull()
                }
                val presetDate = rawDate.takeIf { it > 0L }

                val vm: AddEditTransactionViewModel = viewModel(
                    key = "add_edit_${rawId}_${rawType}_${rawDate}_${rawMode}",
                    factory = viewModelFactory {
                        AddEditTransactionViewModel(
                            repository = container.repository,
                            editTransactionId = txId,
                            presetType = presetType,
                            presetDateEpochMs = presetDate,
                            activeLedgerId = ledgerViewModel.uiState.value.activeLedger?.id
                                ?: Transaction.DEFAULT_LEDGER_ID
                        )
                    }
                )
                AddEditTransactionScreen(
                    viewModel = vm,
                    attachmentStorage = container.attachmentStorage,
                    receiptOcrService = container.receiptOcrService,
                    initialQuickMode = rawMode.takeIf { it.isNotBlank() },
                    onNavigateBack = { navController.popBackStack() },
                    onManageCategories = { navController.navigate(Routes.CATEGORIES) },
                    onSuppressAutoLock = { container.appLockController.suppressNextAutoLock() }
                )
            }

            composable(Routes.CALENDAR) {
                CalendarScreen(
                    viewModel = ledgerViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onEditTransaction = { id -> navController.navigate(Routes.addEdit(txId = id)) },
                    onAddOnDate = { epochMs -> navController.navigate(Routes.addEdit(dateMs = epochMs)) }
                )
            }

            composable(Routes.SEARCH) {
                val vm: SearchViewModel = viewModel(
                    factory = viewModelFactory {
                        SearchViewModel(container.repository, container.themePreferences)
                    }
                )
                SearchScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() },
                    onEditTransaction = { id -> navController.navigate(Routes.addEdit(txId = id)) }
                )
            }

            composable(
                route = Routes.BUDGET,
                arguments = listOf(
                    navArgument("anchor") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                val rawAnchor = entry.arguments?.getString("anchor").orEmpty()
                val initialAnchor = rawAnchor.takeIf { it.isNotBlank() }?.let {
                    runCatching { YearMonth.parse(it) }.getOrNull()
                }
                val vm: BudgetViewModel = viewModel(
                    key = "budget_$rawAnchor",
                    factory = viewModelFactory {
                        BudgetViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences,
                            initialAnchorMonth = initialAnchor
                        )
                    }
                )
                BudgetScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Routes.CATEGORIES) {
                val vm: CategoryManagementViewModel = viewModel(
                    factory = viewModelFactory { CategoryManagementViewModel(container.repository) }
                )
                CategoryManagementScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Phase 2 screens
            composable(Routes.TAGS) {
                val vm: TagManagementViewModel = viewModel(
                    factory = viewModelFactory { TagManagementViewModel(container.repository) }
                )
                TagManagementScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Routes.RECURRING) {
                val vm: RecurringTransactionsViewModel = viewModel(
                    factory = viewModelFactory {
                        RecurringTransactionsViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences
                        )
                    }
                )
                RecurringTransactionsScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Routes.REIMBURSEMENTS) {
                val vm: ReimbursementViewModel = viewModel(
                    factory = viewModelFactory { ReimbursementViewModel(container.repository) }
                )
                ReimbursementScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() },
                    onEditTransaction = { id -> navController.navigate(Routes.addEdit(txId = id)) }
                )
            }

            composable(Routes.INSTALLMENTS) {
                val vm: InstallmentsViewModel = viewModel(
                    factory = viewModelFactory {
                        InstallmentsViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences
                        )
                    }
                )
                InstallmentsScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Routes.SECURITY_REMINDERS) {
                val vm: SecurityAndRemindersViewModel = viewModel(
                    factory = viewModelFactory {
                        SecurityAndRemindersViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences
                        )
                    }
                )
                SecurityAndRemindersScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenAssets = {
                        navController.navigate(Routes.ASSETS) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onLockNow = { container.appLockController.lockNow() },
                    onSuppressAutoLock = { container.appLockController.suppressNextAutoLock() }
                )
            }

            composable(Routes.LEDGERS) {
                val vm: LedgerManagementViewModel = viewModel(
                    factory = viewModelFactory {
                        LedgerManagementViewModel(container.repository, container.themePreferences)
                    }
                )
                LedgerManagementScreen(
                    viewModel = vm,
                    onOpenSharedLedger = { ledgerId ->
                        navController.navigate(Routes.sharedLedger(ledgerId))
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.CURRENCIES) {
                val vm: CurrencyManagementViewModel = viewModel(
                    factory = viewModelFactory {
                        CurrencyManagementViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences,
                            onAutoRefreshScheduleChanged = { enabled ->
                                SaifuWorkScheduler.scheduleExchangeRateAutoRefresh(container.appContext, enabled)
                            }
                        )
                    }
                )
                CurrencyManagementScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.BILL_IMPORT) {
                val vm: BillImportViewModel = viewModel(
                    factory = viewModelFactory {
                        BillImportViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences,
                            templateStore = container.csvTemplateStore
                        )
                    }
                )
                BillImportScreen(
                    viewModel = vm,
                    receiptOcrService = container.receiptOcrService,
                    onSuppressAutoLock = { container.appLockController.suppressNextAutoLock() },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.WEBDAV_SYNC) {
                val vm: WebDavSyncViewModel = viewModel(
                    factory = viewModelFactory {
                        WebDavSyncViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences,
                            attachmentStorage = container.attachmentStorage
                        )
                    }
                )
                WebDavSyncScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.AUTO_BOOKKEEPING) {
                val vm: AutoBookkeepingViewModel = viewModel(
                    factory = viewModelFactory {
                        AutoBookkeepingViewModel(
                            repository = container.repository,
                            preferences = container.themePreferences,
                            store = container.autoBookkeepingStore
                        )
                    }
                )
                AutoBookkeepingScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onSuppressAutoLock = { container.appLockController.suppressNextAutoLock() }
                )
            }

            // Phase 5 screens
            composable(Routes.SAVINGS_GOALS) {
                val vm: SavingsGoalsViewModel = viewModel(
                    factory = viewModelFactory {
                        SavingsGoalsViewModel(container.repository, container.themePreferences)
                    }
                )
                SavingsGoalsScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.SHARED_LEDGER,
                arguments = listOf(navArgument("ledgerId") { type = NavType.LongType })
            ) { entry ->
                val targetLedgerId = entry.arguments?.getLong("ledgerId") ?: Transaction.DEFAULT_LEDGER_ID
                val vm: SharedLedgerViewModel = viewModel(
                    key = "shared_ledger_$targetLedgerId",
                    factory = viewModelFactory {
                        SharedLedgerViewModel(
                            ledgerId = targetLedgerId,
                            repository = container.repository,
                            preferences = container.themePreferences
                        )
                    }
                )
                SharedLedgerScreen(
                    viewModel = vm,
                    onOpenWebDavSettings = { navController.navigate(Routes.WEBDAV_SYNC) },
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
