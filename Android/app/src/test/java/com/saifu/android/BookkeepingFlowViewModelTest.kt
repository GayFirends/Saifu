package com.saifu.android

import com.saifu.android.system.AppLockController
import com.saifu.android.system.AttachmentStorage
import com.saifu.android.system.WebDavSyncClient
import com.saifu.android.ui.viewmodel.AddEditTransactionViewModel
import com.saifu.android.ui.viewmodel.BillImportViewModel
import com.saifu.android.ui.viewmodel.BudgetViewModel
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
import com.saifu.domain.model.Account
import com.saifu.domain.model.AppLanguage
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.BudgetAlertLevel
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SplitMethod
import com.saifu.domain.model.Tag
import com.saifu.domain.model.ThemeMode
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.model.WebDavConfig
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.seed.DefaultSeedData
import com.saifu.domain.usecase.BalanceDeltaCalculator
import com.saifu.domain.usecase.BudgetCycleCalculator
import com.saifu.domain.usecase.InstallmentCalculator
import com.saifu.domain.usecase.RecurringScheduleCalculator
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.PinSecurityHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class BookkeepingFlowViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepo: FakeSaifuRepository
    private lateinit var fakePrefs: FakeSaifuPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepo = FakeSaifuRepository()
        fakePrefs = FakeSaifuPreferences()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `full add edit delete transaction flow updates account balances and supports calculator input`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.upsertAccount(fakeRepo.getAccountById(1L)!!.copy(balanceCents = 100_000L, initialBalanceCents = 100_000L))
        fakeRepo.upsertAccount(fakeRepo.getAccountById(2L)!!.copy(balanceCents = 50_000L, initialBalanceCents = 50_000L))

        val vm = AddEditTransactionViewModel(
            repository = fakeRepo,
            editTransactionId = null,
            presetType = TransactionType.EXPENSE,
            presetDateEpochMs = 1_797_681_600_000L
        )
        advanceUntilIdle()

        // Type expression 18.5+6.5 (= 25.00)
        "18".forEach { vm.onDigit(it) }
        vm.onDecimal()
        vm.onDigit('5')
        vm.onOperator('+')
        vm.onDigit('6')
        vm.onDecimal()
        vm.onDigit('5')
        vm.setNote("团队午餐")
        assertTrue(vm.uiState.value.hasPendingOperator)
        assertEquals(2500L, vm.uiState.value.evaluatedCents)

        var savedCalled = false
        vm.save(continueAdding = true) { savedCalled = true }
        advanceUntilIdle()

        assertTrue(savedCalled)
        assertEquals("", vm.uiState.value.amountExpression) // cleared for next entry
        assertEquals(97_500L, fakeRepo.getAccountById(1L)!!.balanceCents)

        // Now edit that saved transaction into a transfer of ¥200 from account 1 to account 2
        val createdId = fakeRepo.transactions.value.first().id
        val editVm = AddEditTransactionViewModel(
            repository = fakeRepo,
            editTransactionId = createdId,
            presetType = null,
            presetDateEpochMs = null
        )
        advanceUntilIdle()
        assertEquals("25", editVm.uiState.value.amountExpression)

        editVm.selectType(TransactionType.TRANSFER)
        editVm.onClear()
        "200".forEach { editVm.onDigit(it) }
        editVm.selectAccount(1L)
        editVm.selectToAccount(2L)
        editVm.save(continueAdding = false) {}
        advanceUntilIdle()

        // Account 1: reverted +2500 -> 100_000, then -20_000 -> 80_000
        // Account 2: +20_000 -> 70_000
        assertEquals(80_000L, fakeRepo.getAccountById(1L)!!.balanceCents)
        assertEquals(70_000L, fakeRepo.getAccountById(2L)!!.balanceCents)

        // Delete transaction -> balances return to 100_000 and 50_000
        editVm.delete {}
        advanceUntilIdle()
        assertEquals(100_000L, fakeRepo.getAccountById(1L)!!.balanceCents)
        assertEquals(50_000L, fakeRepo.getAccountById(2L)!!.balanceCents)
    }

    @Test
    fun `rejects non-positive amount expression with clear validation message`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        val vm = AddEditTransactionViewModel(fakeRepo, null, TransactionType.EXPENSE, 1_797_681_600_000L)
        advanceUntilIdle()

        vm.onDigit('5')
        vm.onOperator('-')
        "10".forEach { vm.onDigit(it) }

        var saved = false
        vm.save(continueAdding = false) { saved = true }
        advanceUntilIdle()

        assertEquals(false, saved)
        assertNotNull(vm.uiState.value.errorMessage)
        assertTrue(fakeRepo.transactions.value.isEmpty())
    }

    @Test
    fun `budget viewModel reacts to expenses and triggers warning and exceeded levels`() = runTest {
        fakeRepo.ensureDefaultSeedData(System.currentTimeMillis())
        val budgetVm = BudgetViewModel(fakeRepo, fakePrefs, zoneId = ZoneOffset.UTC)
        val collectJob = launch { budgetVm.uiState.collect {} }
        advanceUntilIdle()

        budgetVm.saveBudget(null, 100_000L) // ¥1,000 total budget
        advanceUntilIdle()

        val nowMs = System.currentTimeMillis()
        fakeRepo.addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 85_000L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = nowMs
            )
        )
        advanceUntilIdle()
        assertEquals(BudgetAlertLevel.WARNING, budgetVm.uiState.value.totalBudgetProgress?.alertLevel)

        fakeRepo.addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 20_000L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = nowMs
            )
        )
        advanceUntilIdle()
        assertEquals(BudgetAlertLevel.EXCEEDED, budgetVm.uiState.value.totalBudgetProgress?.alertLevel)
        assertEquals(-5_000L, budgetVm.uiState.value.totalBudgetProgress?.remainingCents)

        collectJob.cancel()
    }

    @Test
    fun `payday budget cycle scopes budget spending while keeping ledger on natural months and carries over`() = runTest {
        val zone = ZoneOffset.UTC
        val fixedToday = LocalDate.of(2026, 12, 20)
        fun epochAt(date: LocalDate): Long = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        fakeRepo.ensureDefaultSeedData(epochAt(fixedToday))
        fakePrefs.setBudgetStartDay(15)

        // Dec 2 rent (falls in 11/15 - 12/14 budget cycle, but inside Dec natural month)
        fakeRepo.addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 250_000L,
                categoryId = 4L,
                accountId = 3L,
                occurredAtEpochMs = epochAt(LocalDate.of(2026, 12, 2)),
                note = "房租"
            )
        )
        // Dec 18 food (falls in 12/15 - 1/14 budget cycle AND Dec natural month)
        fakeRepo.addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 30_000L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = epochAt(LocalDate.of(2026, 12, 18)),
                note = "晚餐"
            )
        )
        // Seed total budget ¥5,000 starting from 2026-11
        fakeRepo.upsertBudget(Budget(yearMonth = "2026-11", categoryId = null, limitCents = 500_000L))

        val ledgerVm = LedgerViewModel(fakeRepo, fakePrefs, zoneId = zone, todayProvider = { fixedToday })
        val budgetVm = BudgetViewModel(fakeRepo, fakePrefs, zoneId = zone, todayProvider = { fixedToday })
        val ledgerJob = launch { ledgerVm.uiState.collect {} }
        val budgetJob = launch { budgetVm.uiState.collect {} }
        advanceUntilIdle()

        // LedgerViewModel: natural-month summary includes both Dec 2 and Dec 18 (¥2,800),
        // while embedded budget bar tracks payday period 12/15 - 1/14 (¥300 spent)
        assertEquals(280_000L, ledgerVm.uiState.value.summary.totalExpenseCents)
        assertEquals(LocalDate.of(2026, 12, 15), ledgerVm.uiState.value.budgetPeriod.startDate)
        assertEquals(LocalDate.of(2027, 1, 14), ledgerVm.uiState.value.budgetPeriod.endDateInclusive)
        assertEquals(30_000L, ledgerVm.uiState.value.totalBudgetProgress?.spentCents)
        assertTrue(ledgerVm.uiState.value.totalBudgetProgress?.isInherited == true)

        // BudgetViewModel active cycle (2026-12: 12/15 - 1/14)
        assertEquals("2026-12", budgetVm.uiState.value.budgetPeriod.periodKey)
        assertEquals(30_000L, budgetVm.uiState.value.totalBudgetProgress?.spentCents)
        assertEquals(26, budgetVm.uiState.value.remainingDaysInPeriod)

        // Previous cycle (2026-11: 11/15 - 12/14) contains Dec 2 rent
        budgetVm.previousPeriod()
        advanceUntilIdle()
        assertEquals("2026-11", budgetVm.uiState.value.budgetPeriod.periodKey)
        assertEquals(250_000L, budgetVm.uiState.value.totalBudgetProgress?.spentCents)
        assertFalse(budgetVm.uiState.value.totalBudgetProgress?.isInherited == true)

        // Jump to next future cycle (2027-01: 1/15 - 2/14): automatically carries over ¥5,000
        budgetVm.nextPeriod()
        budgetVm.nextPeriod()
        advanceUntilIdle()
        assertEquals("2027-01", budgetVm.uiState.value.budgetPeriod.periodKey)
        assertEquals(500_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)
        assertTrue(budgetVm.uiState.value.totalBudgetProgress?.isInherited == true)

        // Override 2027-01 to ¥6,000, then reset override back to inherited ¥5,000
        budgetVm.saveBudget(null, 600_000L)
        advanceUntilIdle()
        assertEquals(600_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)
        assertFalse(budgetVm.uiState.value.totalBudgetProgress?.isInherited == true)
        assertEquals(500_000L, budgetVm.uiState.value.totalBudgetProgress?.inheritedFallbackLimitCents)

        budgetVm.resetBudgetOverride(null)
        advanceUntilIdle()
        assertEquals(500_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)
        assertTrue(budgetVm.uiState.value.totalBudgetProgress?.isInherited == true)

        // Clear budget from 2027-01 onward -> 2027-01 has no budget, but 2026-12 remains intact
        budgetVm.clearBudget(null)
        advanceUntilIdle()
        assertNull(budgetVm.uiState.value.totalBudgetProgress)

        budgetVm.previousPeriod()
        advanceUntilIdle()
        assertEquals("2026-12", budgetVm.uiState.value.budgetPeriod.periodKey)
        assertEquals(500_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)

        ledgerJob.cancel()
        budgetJob.cancel()
    }

    @Test
    fun `settings viewModel backs up and restores budgetStartDay`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakePrefs.setBudgetStartDay(10)

        val settingsVm = SettingsViewModel(fakeRepo, fakePrefs)
        val rawJson = settingsVm.generateJsonBackup()

        fakePrefs.setBudgetStartDay(1)
        assertEquals(1, fakePrefs.budgetStartDay.first())

        val result = settingsVm.restoreJsonBackup(rawJson)
        assertTrue(result.isSuccess)
        assertEquals(10, fakePrefs.budgetStartDay.first())
    }

    @Test
    fun `search viewModel filters by query and type`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.addTransaction(
            Transaction(type = TransactionType.EXPENSE, amountCents = 3200L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = 1_000L, note = "兰州拉面")
        )
        fakeRepo.addTransaction(
            Transaction(type = TransactionType.INCOME, amountCents = 500_000L, categoryId = 101L, accountId = 3L, occurredAtEpochMs = 2_000L, note = "月度奖金")
        )

        val searchVm = SearchViewModel(fakeRepo)
        val job = launch { searchVm.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(2, searchVm.uiState.value.results.size)

        searchVm.setQuery("拉面")
        advanceUntilIdle()
        assertEquals(1, searchVm.uiState.value.results.size)
        assertEquals(3200L, searchVm.uiState.value.summary.totalExpenseCents)
        job.cancel()
    }

    // -----------------------------------------------------------------------
    // Phase 2 ViewModel & AppLock Flow Tests
    // -----------------------------------------------------------------------

    @Test
    fun `recurring viewModel creates rule and executes due occurrences atomically`() = runTest {
        val zone = ZoneOffset.UTC
        val fixedToday = LocalDate.of(2026, 12, 20)
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.upsertAccount(fakeRepo.getAccountById(3L)!!.copy(balanceCents = 1_000_000L))

        val vm = RecurringTransactionsViewModel(fakeRepo, zoneId = zone, todayProvider = { fixedToday })
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.saveRule(
            existing = null,
            name = "每月房租",
            type = TransactionType.EXPENSE,
            amountCents = 300_000L,
            categoryId = 4L,
            accountId = 3L,
            toAccountId = null,
            note = "自动扣租",
            tagIds = emptyList(),
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            dayOfMonth = 15,
            dayOfWeek = null,
            startDateIso = "2026-11-15",
            endDateIso = null,
            isEnabled = true
        )
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.rules.size)

        // Two due dates: 2026-11-15 and 2026-12-15
        vm.runDueRulesNow()
        advanceUntilIdle()

        assertEquals(2, fakeRepo.transactions.value.size)
        assertEquals(400_000L, fakeRepo.getAccountById(3L)!!.balanceCents)
        assertEquals("2027-01-15", fakeRepo.recurringRules.value.single().nextRunDateIso)
        job.cancel()
    }

    @Test
    fun `reimbursement viewModel settles pending expense and updates account balance`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.upsertAccount(fakeRepo.getAccountById(1L)!!.copy(balanceCents = 100_000L))
        fakeRepo.upsertAccount(fakeRepo.getAccountById(3L)!!.copy(balanceCents = 500_000L))

        val expenseId = fakeRepo.addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 45_000L,
                categoryId = 2L,
                accountId = 1L,
                occurredAtEpochMs = 10_000L,
                note = "出差高铁",
                reimbursementStatus = ReimbursementStatus.PENDING
            )
        )
        assertEquals(55_000L, fakeRepo.getAccountById(1L)!!.balanceCents)

        val vm = ReimbursementViewModel(fakeRepo)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.pendingItems.size)
        assertEquals(45_000L, vm.uiState.value.summary.pendingTotalCents)

        vm.reimburseSingle(
            expenseId = expenseId,
            targetAccountId = 3L,
            amountCents = 45_000L,
            occurredAtEpochMs = 20_000L,
            note = "公司打款报销"
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value.pendingItems.isEmpty())
        assertEquals(1, vm.uiState.value.reimbursedItems.size)
        assertEquals(545_000L, fakeRepo.getAccountById(3L)!!.balanceCents)
        assertEquals(ReimbursementStatus.REIMBURSED, fakeRepo.getTransactionById(expenseId)!!.reimbursementStatus)
        job.cancel()
    }

    @Test
    fun `installments viewModel posts period and supports early principal settlement`() = runTest {
        val zone = ZoneOffset.UTC
        val fixedToday = LocalDate.of(2026, 12, 20)
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.upsertAccount(fakeRepo.getAccountById(4L)!!.copy(balanceCents = 0L))

        val vm = InstallmentsViewModel(fakeRepo, zoneId = zone, todayProvider = { fixedToday })
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.savePlan(
            existing = null,
            name = "相机分期",
            accountId = 4L,
            categoryId = 3L,
            totalPrincipalCents = 100_000L,
            totalPeriods = 3,
            feePerPeriodCents = 500L,
            startDateIso = "2026-12-20",
            autoPost = false,
            note = ""
        )
        advanceUntilIdle()
        val planId = vm.uiState.value.plans.single().plan.id

        // Period 1: principal 33334 + fee 500 = 33834
        vm.postNextPeriod(planId)
        advanceUntilIdle()
        assertEquals(-33_834L, fakeRepo.getAccountById(4L)!!.balanceCents)
        assertEquals(1, vm.uiState.value.plans.single().plan.completedPeriods)

        // Early settle remaining principal: 66666 (no future fees)
        vm.settleEarly(planId)
        advanceUntilIdle()
        assertEquals(-100_500L, fakeRepo.getAccountById(4L)!!.balanceCents)
        assertEquals(InstallmentStatus.COMPLETED, vm.uiState.value.plans.single().plan.status)
        job.cancel()
    }

    @Test
    fun `security viewModel manages PIN lifecycle and AppLockController enforces cold start and suppression`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        val vm = SecurityAndRemindersViewModel(fakeRepo, fakePrefs)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        // Invalid PIN rejected
        assertNotNull(vm.enableAppLock("12"))
        // Valid PIN enabled
        assertNull(vm.enableAppLock("2580"))
        advanceUntilIdle()

        assertTrue(vm.uiState.value.appLockEnabled)
        assertTrue(PinSecurityHelper.verifyPin("2580", vm.uiState.value.pinHash))

        // Change PIN requires correct old PIN
        assertNotNull(vm.changePin("0000", "1357"))
        assertNull(vm.changePin("2580", "1357"))
        advanceUntilIdle()
        assertTrue(PinSecurityHelper.verifyPin("1357", vm.uiState.value.pinHash))

        // AppLockController cold start locks when enabled, unlock clears, suppressNextAutoLock skips lock
        val lockController = AppLockController()
        lockController.handleColdStartIfNeeded(lockEnabled = true, hasPin = true)
        assertTrue(lockController.isLocked.value)

        lockController.unlock()
        assertFalse(lockController.isLocked.value)

        lockController.suppressNextAutoLock()
        lockController.onActivityStopped()
        lockController.onActivityStarted(lockEnabled = true, hasPin = true)
        assertFalse(lockController.isLocked.value)

        // Disable requires correct current PIN
        assertNotNull(vm.disableAppLock("2580"))
        assertNull(vm.disableAppLock("1357"))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.appLockEnabled)
        assertNull(vm.uiState.value.pinHash)
        job.cancel()
    }

    @Test
    fun `phase5 savings goals viewmodel tracks manual contributions, rollback, and linked accounts`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.upsertAccount(fakeRepo.getAccountById(1L)!!.copy(balanceCents = 800_000L, initialBalanceCents = 800_000L))

        val vm = SavingsGoalsViewModel(
            repository = fakeRepo,
            preferences = fakePrefs,
            todayProvider = { LocalDate.of(2026, 1, 15) }
        )
        val job = backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()

        // Create manual goal
        vm.saveGoal(
            existing = null,
            name = "日本旅行基金",
            iconKey = "travel",
            colorHex = "#0F766E",
            targetAmountCents = 1_000_000L,
            initialSavedCents = 200_000L,
            currencyCode = "CNY",
            linkedAccountId = null,
            targetDateIso = "2026-11-15",
            monthlyPlanCents = 100_000L,
            note = "机票与酒店"
        )
        // Create account-linked goal
        vm.saveGoal(
            existing = null,
            name = "应急备用金",
            iconKey = "savings",
            colorHex = "#0284C7",
            targetAmountCents = 1_000_000L,
            initialSavedCents = 0L,
            currencyCode = "CNY",
            linkedAccountId = 1L,
            targetDateIso = null,
            monthlyPlanCents = 0L,
            note = ""
        )
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.activeGoals.size)
        val manualGoal = vm.uiState.value.activeGoals.first { it.goal.name == "日本旅行基金" }
        val linkedGoal = vm.uiState.value.activeGoals.first { it.goal.name == "应急备用金" }
        assertEquals(200_000L, manualGoal.effectiveSavedCents)
        assertEquals(800_000L, linkedGoal.effectiveSavedCents)
        assertTrue(linkedGoal.isLinkedToAccount)

        // Deposit 3000 yuan into manual goal
        vm.recordContribution(manualGoal.goal.id, 300_000L, "年终奖存入")
        advanceUntilIdle()
        val afterDeposit = vm.uiState.value.activeGoals.first { it.goal.id == manualGoal.goal.id }
        assertEquals(500_000L, afterDeposit.effectiveSavedCents)
        assertEquals(0.5f, afterDeposit.progressRatio, 0.001f)

        // Delete contribution rolls back saved amount
        val contribId = vm.uiState.value.contributionsByGoalId[manualGoal.goal.id]!!.first().id
        vm.deleteContribution(contribId)
        advanceUntilIdle()
        val afterRollback = vm.uiState.value.activeGoals.first { it.goal.id == manualGoal.goal.id }
        assertEquals(200_000L, afterRollback.effectiveSavedCents)
        job.cancel()
    }

    @Test
    fun `phase5 shared ledger AA split and one-tap settlement zeroes member balances`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        val sharedLedgerId = fakeRepo.upsertLedger(
            Ledger(
                name = "家庭共享账本",
                baseCurrencyCode = "CNY",
                isShared = true,
                sharedRoomCode = "family-demo"
            )
        )
        fakePrefs.setActiveLedgerId(sharedLedgerId)

        val sharedVm = SharedLedgerViewModel(sharedLedgerId, fakeRepo, fakePrefs)
        val job = backgroundScope.launch { sharedVm.uiState.collect {} }
        advanceUntilIdle()

        sharedVm.addOrUpdateMember(null, "Alice", "#0F766E", isOwner = true)
        sharedVm.addOrUpdateMember(null, "Bob", "#2563EB", isOwner = false)
        advanceUntilIdle()
        assertEquals(2, sharedVm.uiState.value.activeMembers.size)
        val alice = sharedVm.uiState.value.activeMembers.first { it.name == "Alice" }
        val bob = sharedVm.uiState.value.activeMembers.first { it.name == "Bob" }

        // Save an equal-split shared expense via AddEditTransactionViewModel
        val addVm = AddEditTransactionViewModel(
            repository = fakeRepo,
            editTransactionId = null,
            presetType = TransactionType.EXPENSE,
            presetDateEpochMs = null,
            activeLedgerId = sharedLedgerId
        )
        advanceUntilIdle()
        assertTrue(addVm.uiState.value.isSharedLedger)
        addVm.onDigit('2')
        addVm.onDigit('0')
        addVm.onDigit('0')
        addVm.setSharedSplits(
            paidByMemberId = alice.id,
            splitMethod = SplitMethod.EQUAL,
            splits = listOf(TransactionSplit(alice.id, 0L), TransactionSplit(bob.id, 0L))
        )
        var saved = false
        addVm.save(continueAdding = false) { saved = true }
        advanceUntilIdle()
        assertTrue(saved)

        // Bob owes Alice 100.00 (10_000 cents)
        assertEquals(1, sharedVm.uiState.value.settlements.size)
        val transfer = sharedVm.uiState.value.settlements.first()
        assertEquals(bob.id, transfer.fromMember.id)
        assertEquals(alice.id, transfer.toMember.id)
        assertEquals(10_000L, transfer.amountCents)

        // One-tap settlement zeroes out settlements WITHOUT altering personal account balances
        val balancesBefore = fakeRepo.accounts.value.associate { it.id to it.balanceCents }
        sharedVm.recordSettlement(transfer)
        advanceUntilIdle()
        assertTrue(sharedVm.uiState.value.settlements.isEmpty())
        assertTrue(sharedVm.uiState.value.balances.all { it.netBalanceCents == 0L })
        assertEquals(balancesBefore, fakeRepo.accounts.value.associate { it.id to it.balanceCents })
        job.cancel()
    }

    @Test
    fun `budgets isolate across ledgers and convert multi-currency expenses into ledger base currency`() = runTest {
        val zone = ZoneOffset.UTC
        val fixedToday = LocalDate.of(2026, 12, 15)
        val noonMs = fixedToday.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        fakeRepo.ensureDefaultSeedData(noonMs)
        fakeRepo.upsertCurrencyRate(CurrencyRate("USD", "美元", "$", rateToCny = 7.2))

        val tripLedgerId = fakeRepo.upsertLedger(
            Ledger(name = "美国出差", baseCurrencyCode = "CNY", sortOrder = 2)
        )

        val budgetVm = BudgetViewModel(fakeRepo, fakePrefs, zoneId = zone, todayProvider = { fixedToday })
        val ledgerVm = LedgerViewModel(fakeRepo, fakePrefs, zoneId = zone, todayProvider = { fixedToday })
        val budgetJob = backgroundScope.launch { budgetVm.uiState.collect {} }
        val ledgerJob = backgroundScope.launch { ledgerVm.uiState.collect {} }
        advanceUntilIdle()

        // Default ledger (1) gets ¥1,000 budget and ¥100 CNY expense
        budgetVm.saveBudget(null, 100_000L)
        fakeRepo.addTransaction(
            Transaction(
                ledgerId = 1L,
                type = TransactionType.EXPENSE,
                amountCents = 10_000L,
                currencyCode = "CNY",
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = noonMs
            )
        )
        advanceUntilIdle()
        assertEquals(100_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)
        assertEquals(10_000L, budgetVm.uiState.value.totalBudgetProgress?.spentCents)

        // Switch to Trip ledger: must NOT inherit Ledger 1's budget or spending
        fakePrefs.setActiveLedgerId(tripLedgerId)
        advanceUntilIdle()
        assertNull(budgetVm.uiState.value.totalBudgetProgress)
        assertNull(ledgerVm.uiState.value.totalBudgetProgress)

        // Set ¥2,000 budget on Trip ledger and add $100 USD expense (= ¥720)
        budgetVm.saveBudget(null, 200_000L)
        fakeRepo.addTransaction(
            Transaction(
                ledgerId = tripLedgerId,
                type = TransactionType.EXPENSE,
                amountCents = 10_000L,
                currencyCode = "USD",
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = noonMs
            )
        )
        advanceUntilIdle()
        assertEquals(200_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)
        assertEquals(72_000L, budgetVm.uiState.value.totalBudgetProgress?.spentCents)
        assertEquals(72_000L, ledgerVm.uiState.value.totalBudgetProgress?.spentCents)
        assertEquals(72_000L, ledgerVm.uiState.value.summary.totalExpenseCents)

        // Clearing Trip ledger budget must leave Default ledger budget intact
        budgetVm.clearBudget(null)
        advanceUntilIdle()
        assertNull(budgetVm.uiState.value.totalBudgetProgress)

        fakePrefs.setActiveLedgerId(1L)
        advanceUntilIdle()
        assertEquals(100_000L, budgetVm.uiState.value.totalBudgetProgress?.budget?.limitCents)
        assertEquals(10_000L, budgetVm.uiState.value.totalBudgetProgress?.spentCents)

        budgetJob.cancel()
        ledgerJob.cancel()
    }

    @Test
    fun `recurring rules and installment plans inherit active ledger id when created`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        val secondLedgerId = fakeRepo.upsertLedger(Ledger(name = "副业账本", sortOrder = 2))
        fakePrefs.setActiveLedgerId(secondLedgerId)

        val recurringVm = RecurringTransactionsViewModel(
            repository = fakeRepo,
            zoneId = ZoneOffset.UTC,
            todayProvider = { LocalDate.of(2026, 12, 1) },
            preferences = fakePrefs
        )
        val installmentVm = InstallmentsViewModel(
            repository = fakeRepo,
            zoneId = ZoneOffset.UTC,
            todayProvider = { LocalDate.of(2026, 12, 1) },
            preferences = fakePrefs
        )

        recurringVm.saveRule(
            existing = null,
            name = "云服务器月租",
            type = TransactionType.EXPENSE,
            amountCents = 9_900L,
            categoryId = 1L,
            accountId = 1L,
            toAccountId = null,
            note = "",
            tagIds = emptyList(),
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            dayOfMonth = 1,
            dayOfWeek = null,
            startDateIso = "2026-12-01",
            endDateIso = null,
            isEnabled = true
        )
        installmentVm.savePlan(
            existing = null,
            name = "开发机分期",
            accountId = 1L,
            categoryId = 1L,
            totalPrincipalCents = 1_200_000L,
            totalPeriods = 12,
            feePerPeriodCents = 0L,
            startDateIso = "2026-12-01",
            autoPost = true,
            note = ""
        )
        advanceUntilIdle()

        assertEquals(secondLedgerId, fakeRepo.recurringRules.value.single().ledgerId)
        assertEquals(secondLedgerId, fakeRepo.installmentPlans.value.single().ledgerId)
    }

    @Test
    fun `webdav url builder encodes spaces CJK and special characters and attachment hash rejects traversal`() {
        val cfg = WebDavConfig(
            serverUrl = "https://dav.example.com/dav/",
            remoteFolder = "Saifu 备份/2026 #1"
        )
        val built = WebDavSyncClient.buildDavUrl(
            config = cfg,
            extraSegments = listOf("attachments", "a".repeat(64) + ".jpg.enc"),
            trailingSlash = false
        ).toString()
        assertTrue(built.contains("Saifu%20"))
        assertTrue(built.contains("2026%20%231"))
        assertTrue(built.endsWith("/attachments/${"a".repeat(64)}.jpg.enc"))

        val validHash = "0123456789abcdef".repeat(4)
        assertEquals(validHash, AttachmentStorage.normalizeValidatedHash(validHash.uppercase()))
        assertNull(AttachmentStorage.normalizeValidatedHash("../etc/passwd"))
        assertNull(AttachmentStorage.normalizeValidatedHash("not-a-sha256"))
        assertNull(AttachmentStorage.normalizeValidatedHash("a".repeat(63)))
    }

    @Test
    fun `phase5 settings viewmodel supports E2EE json backup round-trip and language switch`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        fakeRepo.upsertSavingsGoal(
            SavingsGoal(name = "买车基金", targetAmountCents = 10_000_000L, savedAmountCents = 250_000L)
        )
        val settingsVm = SettingsViewModel(fakeRepo, fakePrefs)
        val langJob = backgroundScope.launch { settingsVm.appLanguage.collect {} }
        advanceUntilIdle()

        settingsVm.setAppLanguage(AppLanguage.JA)
        advanceUntilIdle()
        assertEquals(AppLanguage.JA, settingsVm.appLanguage.value)

        // Export encrypted backup
        val encrypted = settingsVm.generateJsonBackup("my-strong-passphrase")
        assertTrue(settingsVm.isEncryptedBackupPayload(encrypted))
        assertFalse(encrypted.contains("买车基金"))

        // Wrong passphrase fails
        val wrongResult = settingsVm.restoreJsonBackup(encrypted, "wrong-passphrase")
        assertTrue(wrongResult.isFailure)

        // Clear local goals and restore with correct passphrase
        fakeRepo.savingsGoals.value = emptyList()
        val okResult = settingsVm.restoreJsonBackup(encrypted, "my-strong-passphrase")
        assertTrue(okResult.isSuccess)
        assertEquals(1, fakeRepo.savingsGoals.value.size)
        assertEquals("买车基金", fakeRepo.savingsGoals.value.first().name)
        langJob.cancel()
    }

    @Test
    fun `app lock controller uses monotonic clock for grace window and enforces escalating PIN lockout`() {
        var fakeElapsedMs = 1_000L
        val controller = AppLockController(elapsedRealtimeProvider = { fakeElapsedMs })

        controller.handleColdStartIfNeeded(lockEnabled = true, hasPin = true)
        assertTrue(controller.isLocked.value)

        // Escalating PIN brute-force throttling: 4 failures -> 0s, 5th -> 30s, 10th -> 120s, 15th -> 300s
        repeat(4) { assertEquals(0L, controller.recordPinFailure()) }
        assertEquals(0L, controller.remainingLockoutSeconds())
        assertEquals(30L, controller.recordPinFailure())
        assertEquals(30L, controller.remainingLockoutSeconds())
        fakeElapsedMs += 30_000L
        assertEquals(0L, controller.remainingLockoutSeconds())

        repeat(4) { controller.recordPinFailure() } // attempts 6..9
        assertEquals(120L, controller.recordPinFailure()) // 10th
        assertEquals(120L, controller.remainingLockoutSeconds())
        fakeElapsedMs += 120_000L
        assertEquals(0L, controller.remainingLockoutSeconds())

        repeat(4) { controller.recordPinFailure() } // attempts 11..14
        assertEquals(300L, controller.recordPinFailure()) // 15th
        assertEquals(300L, controller.remainingLockoutSeconds())

        // Unlock resets failed attempts & lockout
        controller.unlock()
        assertFalse(controller.isLocked.value)
        assertEquals(0, controller.failedAttemptsCount())
        assertEquals(0L, controller.remainingLockoutSeconds())

        // Monotonic background grace period (< 10s stays unlocked, >= 10s relocks)
        controller.onActivityStopped()
        fakeElapsedMs += 5_000L
        controller.onActivityStarted(lockEnabled = true, hasPin = true)
        assertFalse(controller.isLocked.value)

        controller.onActivityStopped()
        fakeElapsedMs += 10_000L
        controller.onActivityStarted(lockEnabled = true, hasPin = true)
        assertTrue(controller.isLocked.value)
    }

    @Test
    fun `AddEditTransactionViewModel preserves archived category and account on edit and clears stale shared splits on type switch`() = runTest {
        fakeRepo.ensureDefaultSeedData(1_000L)
        val archivedCatId = fakeRepo.upsertCategory(
            Category(
                name = "旧差旅分类",
                type = com.saifu.domain.model.CategoryType.EXPENSE,
                iconKey = "briefcase",
                colorHex = "#64748B",
                isArchived = true
            )
        )
        val archivedAccId = fakeRepo.upsertAccount(
            Account(name = "旧银行卡", type = com.saifu.domain.model.AccountType.DEBIT_CARD, balanceCents = 50_000L, isArchived = true)
        )
        val txId = fakeRepo.addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 12_300L,
                categoryId = archivedCatId,
                accountId = archivedAccId,
                occurredAtEpochMs = 1_797_681_600_000L,
                note = "历史账单"
            )
        )

        val editVm = AddEditTransactionViewModel(
            repository = fakeRepo,
            editTransactionId = txId,
            presetType = null,
            presetDateEpochMs = null
        )
        val collectJob = backgroundScope.launch { editVm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(archivedCatId, editVm.uiState.value.selectedCategoryId)
        assertEquals(archivedAccId, editVm.uiState.value.selectedAccountId)
        assertTrue(editVm.uiState.value.activeCategories.any { it.id == archivedCatId })
        assertTrue(editVm.uiState.value.activeAccounts.any { it.id == archivedAccId })
        collectJob.cancel()

        // Shared ledger stale splits test: switching EXPENSE -> INCOME clears splits & paidByMemberId
        val sharedLedgerId = fakeRepo.upsertLedger(Ledger(name = "室友账本", isShared = true))
        val m1 = fakeRepo.upsertLedgerMember(LedgerMember(ledgerId = sharedLedgerId, name = "Alice", isOwner = true))
        val m2 = fakeRepo.upsertLedgerMember(LedgerMember(ledgerId = sharedLedgerId, name = "Bob"))

        val addVm = AddEditTransactionViewModel(
            repository = fakeRepo,
            editTransactionId = null,
            presetType = TransactionType.EXPENSE,
            presetDateEpochMs = 1_797_681_600_000L,
            activeLedgerId = sharedLedgerId
        )
        val addJob = backgroundScope.launch { addVm.uiState.collect {} }
        advanceUntilIdle()

        "100".forEach { addVm.onDigit(it) }
        addVm.setSharedSplits(
            paidByMemberId = m1,
            splitMethod = SplitMethod.EXACT,
            splits = listOf(TransactionSplit(m1, 6_000L), TransactionSplit(m2, 4_000L))
        )
        assertEquals(2, addVm.uiState.value.splits.size)

        addVm.selectType(TransactionType.INCOME)
        assertTrue(addVm.uiState.value.splits.isEmpty())
        assertNull(addVm.uiState.value.paidByMemberId)
        assertNull(addVm.uiState.value.splitMethod)

        var saved = false
        addVm.save(continueAdding = false) { saved = true }
        advanceUntilIdle()
        assertTrue(saved)
        val savedIncome = fakeRepo.transactions.value.last()
        assertEquals(TransactionType.INCOME, savedIncome.type)
        assertTrue(savedIncome.splits.isEmpty())
        assertNull(savedIncome.paidByMemberId)
        addJob.cancel()
    }
}

private class FakeSaifuRepository : SaifuRepository {
    val accounts = MutableStateFlow<List<Account>>(emptyList())
    val categories = MutableStateFlow<List<Category>>(emptyList())
    val tags = MutableStateFlow<List<Tag>>(emptyList())
    val transactions = MutableStateFlow<List<Transaction>>(emptyList())
    val budgets = MutableStateFlow<List<Budget>>(emptyList())
    val recurringRules = MutableStateFlow<List<RecurringRule>>(emptyList())
    val installmentPlans = MutableStateFlow<List<InstallmentPlan>>(emptyList())
    val savingsGoals = MutableStateFlow<List<SavingsGoal>>(emptyList())
    val savingsContributions = MutableStateFlow<List<SavingsContribution>>(emptyList())
    val ledgerMembers = MutableStateFlow<List<LedgerMember>>(emptyList())
    private var nextId = 1000L

    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> =
        accounts.map { list -> if (includeArchived) list else list.filter { !it.isArchived } }

    override fun observeCategories(includeArchived: Boolean): Flow<List<Category>> =
        categories.map { list -> if (includeArchived) list else list.filter { !it.isArchived } }

    override fun observeTags(includeArchived: Boolean): Flow<List<Tag>> =
        tags.map { list -> if (includeArchived) list else list.filter { !it.isArchived } }

    override fun observeAllTransactions(): Flow<List<Transaction>> = transactions

    override fun observeTransactionsInRange(startEpochMs: Long, endExclusiveEpochMs: Long): Flow<List<Transaction>> =
        transactions.map { list -> list.filter { it.occurredAtEpochMs in startEpochMs until endExclusiveEpochMs } }

    override fun observeBudgetsForMonth(yearMonth: String, ledgerId: Long): Flow<List<Budget>> =
        budgets.map { list -> list.filter { it.ledgerId == ledgerId && it.yearMonth == yearMonth } }

    override fun observeAllBudgets(): Flow<List<Budget>> = budgets

    override fun observeRecurringRules(): Flow<List<RecurringRule>> = recurringRules

    override fun observeInstallmentPlans(): Flow<List<InstallmentPlan>> = installmentPlans

    override suspend fun getTransactionById(id: Long): Transaction? = transactions.value.find { it.id == id }
    override suspend fun getAccountById(id: Long): Account? = accounts.value.find { it.id == id }
    override suspend fun getCategoryById(id: Long): Category? = categories.value.find { it.id == id }
    override suspend fun getLinkedRefunds(originalTransactionId: Long): List<Transaction> =
        transactions.value.filter { it.type == TransactionType.REFUND && it.relatedTransactionId == originalTransactionId }

    override suspend fun addTransaction(transaction: Transaction): Long {
        val err = BalanceDeltaCalculator.validateTransaction(transaction)
        require(err == null) { err!! }
        val id = if (transaction.id == 0L) ++nextId else transaction.id
        val saved = transaction.copy(id = id)
        transactions.value = transactions.value + saved
        applyDeltas(BalanceDeltaCalculator.deltasForInsert(saved))
        return id
    }

    override suspend fun updateTransaction(transaction: Transaction) {
        val old = getTransactionById(transaction.id)!!
        val deltas = BalanceDeltaCalculator.deltasForUpdate(old, transaction)
        transactions.value = transactions.value.map { if (it.id == transaction.id) transaction else it }
        applyDeltas(deltas)
    }

    override suspend fun deleteTransaction(transactionId: Long) {
        val old = getTransactionById(transactionId) ?: return
        val linked = getLinkedRefunds(transactionId)
        for (child in linked) {
            transactions.value = transactions.value.filterNot { it.id == child.id }
            applyDeltas(BalanceDeltaCalculator.deltasForDelete(child))
        }
        transactions.value = transactions.value.filterNot { it.id == transactionId }
        applyDeltas(BalanceDeltaCalculator.deltasForDelete(old))
        if (old.isReimbursementInflow && old.relatedTransactionId != null) {
            val origId = old.relatedTransactionId!!
            val remainingReimb = getLinkedRefunds(origId).any { it.isReimbursementInflow }
            if (!remainingReimb) {
                transactions.value = transactions.value.map {
                    if (it.id == origId) it.copy(reimbursementStatus = ReimbursementStatus.PENDING) else it
                }
            }
        }
    }

    override suspend fun addRefundForExpense(
        originalTransactionId: Long,
        amountCents: Long,
        accountId: Long,
        occurredAtEpochMs: Long,
        note: String
    ): Long {
        val orig = requireNotNull(getTransactionById(originalTransactionId)) { "原支出不存在" }
        val existing = getLinkedRefunds(originalTransactionId)
        val err = BalanceDeltaCalculator.validateRefundOffset(orig, existing, amountCents)
        require(err == null) { err!! }
        return addTransaction(
            Transaction(
                type = TransactionType.REFUND,
                amountCents = amountCents,
                categoryId = orig.categoryId,
                accountId = accountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = note.ifBlank { "退款：${orig.note}".trimEnd('：') },
                relatedTransactionId = originalTransactionId,
                reimbursementStatus = ReimbursementStatus.NONE
            )
        )
    }

    override suspend fun markExpenseReimbursed(
        originalTransactionId: Long,
        targetAccountId: Long,
        reimbursedAmountCents: Long,
        occurredAtEpochMs: Long,
        note: String
    ): Long {
        val orig = requireNotNull(getTransactionById(originalTransactionId)) { "原支出不存在" }
        val existing = getLinkedRefunds(originalTransactionId)
        val err = BalanceDeltaCalculator.validateRefundOffset(orig, existing, reimbursedAmountCents)
        require(err == null) { err!! }
        val id = addTransaction(
            Transaction(
                type = TransactionType.REFUND,
                amountCents = reimbursedAmountCents,
                categoryId = orig.categoryId,
                accountId = targetAccountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = note.ifBlank { "报销入账：${orig.note}".trimEnd('：') },
                relatedTransactionId = originalTransactionId,
                reimbursementStatus = ReimbursementStatus.REIMBURSED
            )
        )
        transactions.value = transactions.value.map {
            if (it.id == originalTransactionId) it.copy(reimbursementStatus = ReimbursementStatus.REIMBURSED) else it
        }
        return id
    }

    private fun applyDeltas(deltas: Map<Long, Long>) {
        accounts.value = accounts.value.map { acc ->
            val d = deltas[acc.id] ?: 0L
            if (d == 0L) acc else acc.copy(balanceCents = acc.balanceCents + d)
        }
    }

    override suspend fun upsertAccount(account: Account): Long {
        val id = if (account.id == 0L) ++nextId else account.id
        val saved = account.copy(id = id)
        val exists = accounts.value.any { it.id == id }
        accounts.value = if (exists) accounts.value.map { if (it.id == id) saved else it } else accounts.value + saved
        return id
    }

    override suspend fun setAccountArchived(accountId: Long, archived: Boolean) {
        accounts.value = accounts.value.map { if (it.id == accountId) it.copy(isArchived = archived) else it }
    }

    override suspend fun upsertCategory(category: Category): Long {
        val id = if (category.id == 0L) ++nextId else category.id
        val saved = category.copy(id = id)
        val exists = categories.value.any { it.id == id }
        categories.value = if (exists) categories.value.map { if (it.id == id) saved else it } else categories.value + saved
        return id
    }

    override suspend fun setCategoryArchived(categoryId: Long, archived: Boolean) {
        categories.value = categories.value.map { if (it.id == categoryId) it.copy(isArchived = archived) else it }
    }

    override suspend fun upsertTag(tag: Tag): Long {
        val id = if (tag.id == 0L) ++nextId else tag.id
        val saved = tag.copy(id = id)
        val exists = tags.value.any { it.id == id }
        tags.value = if (exists) tags.value.map { if (it.id == id) saved else it } else tags.value + saved
        return id
    }

    override suspend fun setTagArchived(tagId: Long, archived: Boolean) {
        tags.value = tags.value.map { if (it.id == tagId) it.copy(isArchived = archived) else it }
    }

    override suspend fun upsertBudget(budget: Budget): Long {
        val existing = budgets.value.find {
            it.ledgerId == budget.ledgerId && it.yearMonth == budget.yearMonth && it.categoryId == budget.categoryId
        }
        val id = existing?.id ?: if (budget.id == 0L) ++nextId else budget.id
        val saved = budget.copy(id = id)
        budgets.value = if (existing != null) budgets.value.map { if (it.id == id) saved else it } else budgets.value + saved
        return id
    }

    override suspend fun deleteBudget(budgetId: Long) {
        budgets.value = budgets.value.filterNot { it.id == budgetId }
    }

    override suspend fun clearBudgetForPeriod(yearMonth: String, categoryId: Long?, ledgerId: Long) {
        val earlier = budgets.value
            .filter { it.ledgerId == ledgerId && it.categoryId == categoryId && it.yearMonth < yearMonth }
            .sortedBy { it.yearMonth }
            .lastOrNull()
        val existing = budgets.value.find {
            it.ledgerId == ledgerId && it.yearMonth == yearMonth && it.categoryId == categoryId
        }
        if (earlier != null && earlier.limitCents > 0L) {
            val tombstone = Budget(
                id = existing?.id ?: ++nextId,
                ledgerId = ledgerId,
                yearMonth = yearMonth,
                categoryId = categoryId,
                limitCents = 0L
            )
            budgets.value = if (existing != null) {
                budgets.value.map { if (it.id == tombstone.id) tombstone else it }
            } else {
                budgets.value + tombstone
            }
        } else {
            budgets.value = budgets.value.filterNot {
                it.ledgerId == ledgerId && it.yearMonth == yearMonth && it.categoryId == categoryId
            }
        }
    }

    override suspend fun resetBudgetOverride(yearMonth: String, categoryId: Long?, ledgerId: Long) {
        budgets.value = budgets.value.filterNot {
            it.ledgerId == ledgerId && it.yearMonth == yearMonth && it.categoryId == categoryId
        }
    }

    override suspend fun upsertRecurringRule(rule: RecurringRule): Long {
        val id = if (rule.id == 0L) ++nextId else rule.id
        val saved = rule.copy(id = id)
        val exists = recurringRules.value.any { it.id == id }
        recurringRules.value = if (exists) recurringRules.value.map { if (it.id == id) saved else it } else recurringRules.value + saved
        return id
    }

    override suspend fun setRecurringRuleEnabled(ruleId: Long, enabled: Boolean) {
        recurringRules.value = recurringRules.value.map { if (it.id == ruleId) it.copy(isEnabled = enabled) else it }
    }

    override suspend fun deleteRecurringRule(ruleId: Long) {
        recurringRules.value = recurringRules.value.filterNot { it.id == ruleId }
    }

    override suspend fun executeRecurringRuleNow(
        ruleId: Long,
        today: LocalDate,
        nowEpochMs: Long,
        zoneId: ZoneId
    ): Long? {
        val rule = recurringRules.value.find { it.id == ruleId } ?: return null
        val txId = addTransaction(
            Transaction(
                type = rule.type,
                amountCents = rule.amountCents,
                categoryId = rule.categoryId,
                accountId = rule.accountId,
                toAccountId = rule.toAccountId,
                occurredAtEpochMs = nowEpochMs,
                note = rule.note.ifBlank { rule.name },
                tagIds = rule.tagIds,
                recurringRuleId = rule.id
            )
        )
        recurringRules.value = recurringRules.value.map {
            if (it.id == ruleId) it.copy(lastRunDateIso = today.toString()) else it
        }
        return txId
    }

    override suspend fun executeDueRecurringRules(
        today: LocalDate,
        nowEpochMs: Long,
        zoneId: ZoneId
    ): Int {
        var total = 0
        val updated = recurringRules.value.map { rule ->
            val batch = RecurringScheduleCalculator.computeDueBatch(rule, today)
            if (batch.dueDates.isEmpty() && !batch.shouldDisable) {
                rule
            } else {
                for (d in batch.dueDates) {
                    val ms = d.atTime(LocalTime.NOON).atZone(zoneId).toInstant().toEpochMilli()
                    addTransaction(
                        Transaction(
                            type = rule.type,
                            amountCents = rule.amountCents,
                            categoryId = rule.categoryId,
                            accountId = rule.accountId,
                            toAccountId = rule.toAccountId,
                            occurredAtEpochMs = ms,
                            note = rule.note.ifBlank { rule.name },
                            tagIds = rule.tagIds,
                            recurringRuleId = rule.id
                        )
                    )
                    total++
                }
                rule.copy(
                    lastRunDateIso = batch.dueDates.lastOrNull()?.toString() ?: rule.lastRunDateIso,
                    nextRunDateIso = batch.nextRunDateAfterBatch?.toString() ?: rule.nextRunDateIso,
                    isEnabled = if (batch.shouldDisable) false else rule.isEnabled
                )
            }
        }
        recurringRules.value = updated
        return total
    }

    override suspend fun upsertInstallmentPlan(plan: InstallmentPlan): Long {
        val id = if (plan.id == 0L) ++nextId else plan.id
        val saved = plan.copy(id = id)
        val exists = installmentPlans.value.any { it.id == id }
        installmentPlans.value = if (exists) installmentPlans.value.map { if (it.id == id) saved else it } else installmentPlans.value + saved
        return id
    }

    override suspend fun deleteInstallmentPlan(planId: Long) {
        installmentPlans.value = installmentPlans.value.filterNot { it.id == planId }
    }

    override suspend fun cancelInstallmentPlan(planId: Long) {
        installmentPlans.value = installmentPlans.value.map {
            if (it.id == planId) it.copy(status = InstallmentStatus.CANCELLED) else it
        }
    }

    override suspend fun postNextInstallmentPeriod(planId: Long, occurredAtEpochMs: Long): Long? {
        val plan = installmentPlans.value.find { it.id == planId } ?: return null
        val nextP = InstallmentCalculator.nextPeriodNumber(plan) ?: return null
        val amount = InstallmentCalculator.periodTotalCents(plan, nextP)
        val txId = addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = amount,
                categoryId = plan.categoryId,
                accountId = plan.accountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = "${plan.name}（第 $nextP/${plan.totalPeriods} 期）",
                installmentPlanId = plan.id
            )
        )
        val done = nextP >= plan.totalPeriods
        installmentPlans.value = installmentPlans.value.map {
            if (it.id == planId) {
                it.copy(
                    completedPeriods = nextP,
                    nextDueDateIso = if (done) it.nextDueDateIso else InstallmentCalculator.dueDateForPeriod(it.startDateIso, nextP + 1).toString(),
                    status = if (done) InstallmentStatus.COMPLETED else InstallmentStatus.ACTIVE
                )
            } else it
        }
        return txId
    }

    override suspend fun settleInstallmentPlanEarly(planId: Long, occurredAtEpochMs: Long): Long? {
        val plan = installmentPlans.value.find { it.id == planId } ?: return null
        val remPrincipal = InstallmentCalculator.remainingPrincipalCents(plan)
        if (remPrincipal <= 0L) return null
        val txId = addTransaction(
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = remPrincipal,
                categoryId = plan.categoryId,
                accountId = plan.accountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = "${plan.name}（提前结清）",
                installmentPlanId = plan.id
            )
        )
        installmentPlans.value = installmentPlans.value.map {
            if (it.id == planId) it.copy(completedPeriods = it.totalPeriods, status = InstallmentStatus.COMPLETED) else it
        }
        return txId
    }

    override suspend fun executeDueInstallments(today: LocalDate, nowEpochMs: Long, zoneId: ZoneId): Int {
        var count = 0
        for (plan in installmentPlans.value) {
            if (!plan.autoPost || plan.status != InstallmentStatus.ACTIVE) continue
            var current = plan
            while (current.status == InstallmentStatus.ACTIVE) {
                val due = LocalDate.parse(current.nextDueDateIso)
                if (due.isAfter(today)) break
                val ms = due.atTime(LocalTime.NOON).atZone(zoneId).toInstant().toEpochMilli()
                postNextInstallmentPeriod(current.id, ms) ?: break
                count++
                current = installmentPlans.value.find { it.id == current.id } ?: break
            }
        }
        return count
    }

    override suspend fun createBackupSnapshot(nowEpochMs: Long): BackupSnapshot = BackupSnapshot(
        schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
        exportedAtEpochMs = nowEpochMs,
        accounts = accounts.value,
        categories = categories.value,
        budgets = budgets.value,
        tags = tags.value,
        recurringRules = recurringRules.value,
        installmentPlans = installmentPlans.value,
        ledgers = ledgers.value,
        currencyRates = currencyRates.value,
        savingsGoals = savingsGoals.value,
        savingsContributions = savingsContributions.value,
        ledgerMembers = ledgerMembers.value,
        transactions = transactions.value
    )

    override suspend fun restoreBackupSnapshot(snapshot: BackupSnapshot) {
        accounts.value = snapshot.accounts
        categories.value = snapshot.categories
        budgets.value = snapshot.budgets
        tags.value = snapshot.tags
        recurringRules.value = snapshot.recurringRules
        installmentPlans.value = snapshot.installmentPlans
        ledgers.value = snapshot.ledgers.ifEmpty { DefaultSeedData.defaultLedgers(0L) }
        currencyRates.value = snapshot.currencyRates.ifEmpty { CurrencyConverter.defaultCurrencies() }
        savingsGoals.value = snapshot.savingsGoals
        savingsContributions.value = snapshot.savingsContributions
        ledgerMembers.value = snapshot.ledgerMembers
        transactions.value = snapshot.transactions
    }

    private val ledgers = MutableStateFlow(DefaultSeedData.defaultLedgers(0L))
    private val currencyRates = MutableStateFlow(CurrencyConverter.defaultCurrencies())

    override fun observeLedgers(includeArchived: Boolean): Flow<List<Ledger>> =
        ledgers.map { list -> if (includeArchived) list else list.filter { !it.isArchived } }

    override suspend fun upsertLedger(ledger: Ledger): Long {
        val id = if (ledger.id == 0L) ++nextId else ledger.id
        val saved = ledger.copy(id = id)
        val exists = ledgers.value.any { it.id == id }
        ledgers.value = if (exists) ledgers.value.map { if (it.id == id) saved else it } else ledgers.value + saved
        return id
    }

    override suspend fun setLedgerArchived(ledgerId: Long, archived: Boolean) {
        if (ledgerId == Transaction.DEFAULT_LEDGER_ID && archived) return
        ledgers.value = ledgers.value.map { if (it.id == ledgerId) it.copy(isArchived = archived) else it }
    }

    override fun observeCurrencyRates(): Flow<List<CurrencyRate>> = currencyRates

    override suspend fun upsertCurrencyRate(rate: CurrencyRate) {
        val code = rate.currencyCode.trim().uppercase()
        val saved = rate.copy(currencyCode = code)
        val exists = currencyRates.value.any { it.currencyCode == code }
        currencyRates.value = if (exists) currencyRates.value.map { if (it.currencyCode == code) saved else it } else currencyRates.value + saved
    }

    override suspend fun resetDefaultCurrencyRates(nowEpochMs: Long) {
        currencyRates.value = CurrencyConverter.defaultCurrencies(nowEpochMs)
    }

    override suspend fun importTransactionsBatch(transactionsToImport: List<Transaction>): Int {
        var count = 0
        for (tx in transactionsToImport) {
            addTransaction(tx)
            count++
        }
        return count
    }

    override suspend fun ensureDefaultSeedData(nowEpochMs: Long) {
        if (accounts.value.isEmpty()) accounts.value = DefaultSeedData.defaultAccounts(nowEpochMs)
        if (categories.value.isEmpty()) categories.value = DefaultSeedData.defaultCategories()
        if (tags.value.isEmpty()) tags.value = DefaultSeedData.defaultTags()
        if (ledgers.value.isEmpty()) ledgers.value = DefaultSeedData.defaultLedgers(nowEpochMs)
        if (currencyRates.value.isEmpty()) currencyRates.value = CurrencyConverter.defaultCurrencies(nowEpochMs)
    }

    override suspend fun loadDemoData(nowEpochMs: Long) {
        ensureDefaultSeedData(nowEpochMs)
    }

    override suspend fun clearAllTransactionsAndBudgets() {
        transactions.value = emptyList()
        budgets.value = emptyList()
        recurringRules.value = emptyList()
        installmentPlans.value = emptyList()
        savingsGoals.value = emptyList()
        savingsContributions.value = emptyList()
    }

    override fun observeSavingsGoals(includeArchived: Boolean): Flow<List<SavingsGoal>> =
        savingsGoals.map { list ->
            if (includeArchived) list else list.filter { it.status != SavingsGoalStatus.ARCHIVED }
        }

    override fun observeSavingsContributions(): Flow<List<SavingsContribution>> = savingsContributions

    override fun observeLedgerMembers(ledgerId: Long?, includeArchived: Boolean): Flow<List<LedgerMember>> =
        ledgerMembers.map { list ->
            list.filter { member ->
                (ledgerId == null || member.ledgerId == ledgerId) &&
                    (includeArchived || !member.isArchived)
            }
        }

    override suspend fun upsertSavingsGoal(goal: SavingsGoal): Long {
        val id = if (goal.id == 0L) ++nextId else goal.id
        val saved = goal.copy(id = id)
        val exists = savingsGoals.value.any { it.id == id }
        savingsGoals.value = if (exists) savingsGoals.value.map { if (it.id == id) saved else it } else savingsGoals.value + saved
        return id
    }

    override suspend fun deleteSavingsGoal(goalId: Long) {
        savingsGoals.value = savingsGoals.value.filterNot { it.id == goalId }
        savingsContributions.value = savingsContributions.value.filterNot { it.goalId == goalId }
    }

    override suspend fun addSavingsContribution(contribution: SavingsContribution): Long {
        val id = if (contribution.id == 0L) ++nextId else contribution.id
        val saved = contribution.copy(id = id)
        savingsContributions.value = savingsContributions.value + saved
        savingsGoals.value = savingsGoals.value.map { goal ->
            if (goal.id == saved.goalId && goal.linkedAccountId == null) {
                val nextSaved = (goal.savedAmountCents + saved.amountCents).coerceAtLeast(0L)
                val nextStatus = when {
                    goal.status == SavingsGoalStatus.ARCHIVED -> SavingsGoalStatus.ARCHIVED
                    nextSaved >= goal.targetAmountCents && goal.targetAmountCents > 0L -> SavingsGoalStatus.COMPLETED
                    else -> SavingsGoalStatus.ACTIVE
                }
                goal.copy(savedAmountCents = nextSaved, status = nextStatus)
            } else goal
        }
        return id
    }

    override suspend fun deleteSavingsContribution(contributionId: Long) {
        val target = savingsContributions.value.firstOrNull { it.id == contributionId } ?: return
        savingsContributions.value = savingsContributions.value.filterNot { it.id == contributionId }
        savingsGoals.value = savingsGoals.value.map { goal ->
            if (goal.id == target.goalId && goal.linkedAccountId == null) {
                val nextSaved = (goal.savedAmountCents - target.amountCents).coerceAtLeast(0L)
                val nextStatus = if (goal.status == SavingsGoalStatus.ARCHIVED) {
                    SavingsGoalStatus.ARCHIVED
                } else if (nextSaved >= goal.targetAmountCents && goal.targetAmountCents > 0L) {
                    SavingsGoalStatus.COMPLETED
                } else {
                    SavingsGoalStatus.ACTIVE
                }
                goal.copy(savedAmountCents = nextSaved, status = nextStatus)
            } else goal
        }
    }

    override suspend fun upsertLedgerMember(member: LedgerMember): Long {
        val id = if (member.id == 0L) ++nextId else member.id
        val saved = member.copy(id = id)
        val exists = ledgerMembers.value.any { it.id == id }
        ledgerMembers.value = if (exists) ledgerMembers.value.map { if (it.id == id) saved else it } else ledgerMembers.value + saved
        return id
    }

    override suspend fun archiveLedgerMember(memberId: Long, archived: Boolean) {
        ledgerMembers.value = ledgerMembers.value.map { if (it.id == memberId) it.copy(isArchived = archived) else it }
    }

    override suspend fun deleteLedgerMember(memberId: Long) {
        ledgerMembers.value = ledgerMembers.value.filterNot { it.id == memberId }
    }

    override suspend fun upsertCurrencyRatesBatch(rates: List<CurrencyRate>) {
        for (rate in rates) {
            upsertCurrencyRate(rate)
        }
    }
}

private class FakeSaifuPreferences : SaifuPreferences {
    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    private val _budgetStartDay = MutableStateFlow(1)
    private val _dailyReminderEnabled = MutableStateFlow(false)
    private val _dailyReminderHour = MutableStateFlow(21)
    private val _dailyReminderMinute = MutableStateFlow(0)
    private val _appLockEnabled = MutableStateFlow(false)
    private val _appLockPinHash = MutableStateFlow<String?>(null)
    private val _biometricUnlockEnabled = MutableStateFlow(false)
    private val _activeLedgerId = MutableStateFlow(Transaction.DEFAULT_LEDGER_ID)
    private val _webDavConfig = MutableStateFlow(WebDavConfig())
    private val _appLanguage = MutableStateFlow(AppLanguage.SYSTEM)
    private val _autoRefreshExchangeRates = MutableStateFlow(false)
    private val _lastExchangeRateRefreshEpochMs = MutableStateFlow<Long?>(null)

    override val themeMode: Flow<ThemeMode> = _themeMode
    override val budgetStartDay: Flow<Int> = _budgetStartDay
    override val dailyReminderEnabled: Flow<Boolean> = _dailyReminderEnabled
    override val dailyReminderHour: Flow<Int> = _dailyReminderHour
    override val dailyReminderMinute: Flow<Int> = _dailyReminderMinute
    override val appLockEnabled: Flow<Boolean> = _appLockEnabled
    override val appLockPinHash: Flow<String?> = _appLockPinHash
    override val biometricUnlockEnabled: Flow<Boolean> = _biometricUnlockEnabled
    override val activeLedgerId: Flow<Long> = _activeLedgerId
    override val webDavConfig: Flow<WebDavConfig> = _webDavConfig
    override val appLanguage: Flow<AppLanguage> = _appLanguage
    override val autoRefreshExchangeRates: Flow<Boolean> = _autoRefreshExchangeRates
    override val lastExchangeRateRefreshEpochMs: Flow<Long?> = _lastExchangeRateRefreshEpochMs

    override suspend fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
    }

    override suspend fun setBudgetStartDay(day: Int) {
        _budgetStartDay.value = BudgetCycleCalculator.normalizeStartDay(day)
    }

    override suspend fun setDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        _dailyReminderEnabled.value = enabled
        _dailyReminderHour.value = hour
        _dailyReminderMinute.value = minute
    }

    override suspend fun setAppLock(enabled: Boolean, pinHash: String?) {
        _appLockEnabled.value = enabled
        _appLockPinHash.value = pinHash
    }

    override suspend fun setBiometricUnlockEnabled(enabled: Boolean) {
        _biometricUnlockEnabled.value = enabled
    }

    override suspend fun setActiveLedgerId(ledgerId: Long) {
        _activeLedgerId.value = ledgerId
    }

    override suspend fun saveWebDavConfig(config: WebDavConfig) {
        _webDavConfig.value = config
    }

    override suspend fun updateWebDavLastSync(epochMs: Long) {
        _webDavConfig.value = _webDavConfig.value.copy(lastSyncEpochMs = epochMs)
    }

    override suspend fun setAppLanguage(language: AppLanguage) {
        _appLanguage.value = language
    }

    override suspend fun setAutoRefreshExchangeRates(enabled: Boolean) {
        _autoRefreshExchangeRates.value = enabled
    }

    override suspend fun updateLastExchangeRateRefresh(epochMs: Long) {
        _lastExchangeRateRefreshEpochMs.value = epochMs
    }
}
