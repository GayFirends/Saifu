import Foundation
import CryptoKit
import Testing
@testable import SaifuCore

@Suite("SaifuCore Domain Tests")
struct SaifuCoreTests {

    @Test("MoneyFormatter formats and parses cents accurately")
    func testMoneyFormatter() {
        #expect(MoneyFormatter.formatCents(0) == "¥0.00")
        #expect(MoneyFormatter.formatCents(123456) == "¥1,234.56")
        #expect(MoneyFormatter.formatCents(-5000) == "-¥50.00")
        #expect(MoneyFormatter.formatCents(5000, showPlus: true) == "+¥50.00")
        #expect(MoneyFormatter.formatEditableYuan(1200) == "12")
        #expect(MoneyFormatter.formatEditableYuan(1250) == "12.5")
        #expect(MoneyFormatter.formatEditableYuan(1255) == "12.55")
        #expect(MoneyFormatter.parseYuanToCents("12.34") == 1234)
        #expect(MoneyFormatter.parseYuanToCents("12.5") == 1250)
        #expect(MoneyFormatter.parseYuanToCents("12.345") == nil)
    }

    @Test("ExpressionEvaluator evaluates arithmetic expressions in integer cents")
    func testExpressionEvaluator() {
        #expect(ExpressionEvaluator.evaluateToCents("12.5+7.5") == 2000)
        #expect(ExpressionEvaluator.evaluateToCents("100-23.45+10") == 8655)
        #expect(ExpressionEvaluator.evaluateToCents("35.5+") == 3550)
        #expect(ExpressionEvaluator.hasPendingOperator("12+3") == true)
        #expect(ExpressionEvaluator.hasPendingOperator("12.5") == false)

        var expr = ""
        expr = ExpressionEvaluator.appendDigit(expr, digit: "1")
        expr = ExpressionEvaluator.appendDigit(expr, digit: "2")
        expr = ExpressionEvaluator.appendDecimalPoint(expr)
        expr = ExpressionEvaluator.appendDigit(expr, digit: "5")
        expr = ExpressionEvaluator.appendOperator(expr, op: "+")
        expr = ExpressionEvaluator.appendDigit(expr, digit: "7")
        expr = ExpressionEvaluator.appendDecimalPoint(expr)
        expr = ExpressionEvaluator.appendDigit(expr, digit: "5")
        #expect(ExpressionEvaluator.evaluateToDisplayString(expr) == "20")
    }

    @Test("SaifuDataStore maintains atomic account balances across insert, update, and delete")
    func testStoreAtomicBalanceLinkage() throws {
        let store = SaifuDataStore(storageURL: nil)
        let initialWechat = store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents
        let initialBank = store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents

        // 1. Add income to Bank (+1000.00)
        let income = try store.addTransaction(Transaction(
            type: .income,
            amountCents: 100_000,
            categoryId: 101,
            accountId: 3,
            occurredAtEpochMs: 1_700_000_000_000
        ))
        #expect(store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents == initialBank + 100_000)

        // 2. Transfer Bank -> WeChat (300.00)
        let transfer = try store.addTransaction(Transaction(
            type: .transfer,
            amountCents: 30_000,
            accountId: 3,
            toAccountId: 1,
            occurredAtEpochMs: 1_700_000_001_000
        ))
        #expect(store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents == initialBank + 70_000)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == initialWechat + 30_000)

        // 3. Update transfer amount to 200.00
        var edited = transfer
        edited.amountCents = 20_000
        try store.updateTransaction(edited)
        #expect(store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents == initialBank + 80_000)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == initialWechat + 20_000)

        // 4. Delete income and transfer -> balances return to initial
        try store.deleteTransaction(id: income.id)
        try store.deleteTransaction(id: transfer.id)
        #expect(store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents == initialBank)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == initialWechat)
    }

    @Test("BudgetCycleCalculator supports carryover and period clear markers")
    func testBudgetCarryoverAndClear() {
        let budgets = [
            Budget(id: 1, yearMonth: "2026-01", categoryId: nil, limitCents: 500_000, updatedAtEpochMs: 1),
            Budget(id: 2, yearMonth: "2026-01", categoryId: 1, limitCents: 100_000, updatedAtEpochMs: 1),
            Budget(id: 3, yearMonth: "2026-02", categoryId: 1, limitCents: 0, updatedAtEpochMs: 2)
        ]

        let febResolved = BudgetCycleCalculator.resolveEffectiveBudgets(allBudgets: budgets, targetPeriodKey: "2026-02")
        #expect(febResolved.count == 1)
        #expect(febResolved[0].effectiveBudget.categoryId == nil)
        #expect(febResolved[0].effectiveBudget.limitCents == 500_000)
        #expect(febResolved[0].isInherited == true)
        #expect(febResolved[0].sourceYearMonth == "2026-01")
    }

    @Test("JSON backup decodes Android v1 schema and round-trips v3 schema + CSV")
    func testJsonBackupRoundTripAndV1Compatibility() throws {
        let androidV1Json = """
        {
          "schemaVersion": 1,
          "appName": "Saifu",
          "exportedAtEpochMs": 1700000000000,
          "accounts": [
            { "id": 1, "name": "微信", "type": "DIGITAL_WALLET", "balanceCents": 12500 }
          ],
          "categories": [
            { "id": 1, "name": "餐饮", "type": "EXPENSE", "iconKey": "food", "colorHex": "#F97316" }
          ],
          "budgets": [
            { "id": 1, "yearMonth": "2026-12", "limitCents": 300000 }
          ],
          "transactions": [
            { "id": 1, "type": "EXPENSE", "amountCents": 3500, "categoryId": 1, "accountId": 1, "occurredAtEpochMs": 1700000000000, "note": "午饭,加蛋" }
          ]
        }
        """

        let decoded = try JsonBackupCodec.decode(androidV1Json)
        #expect(decoded.schemaVersion == 1)
        #expect(decoded.accounts.count == 1)
        #expect(decoded.transactions.first?.note == "午饭,加蛋")
        #expect(decoded.budgetStartDay == 1)

        let csv = CsvBackupCodec.exportTransactionsCsv(
            transactions: decoded.transactions,
            categories: decoded.categories,
            accounts: decoded.accounts
        )
        #expect(csv.hasPrefix("\u{FEFF}ID,日期时间,类型,分类,金额(元)"))
        #expect(csv.contains("\"午饭,加蛋\""))

        let store = SaifuDataStore(storageURL: nil)
        store.loadDemoData()
        let v3Json = try store.exportJson()
        let v3Decoded = try JsonBackupCodec.decode(v3Json)
        #expect(v3Decoded.schemaVersion == BackupSnapshot.currentSchemaVersion)
        #expect(v3Decoded.transactions.count == store.snapshot.transactions.count)
    }

    @Test("LedgerAnalytics computes monthly statistics and multi-dimensional search")
    func testStatisticsAndSearchFilter() {
        let demo = DefaultSeedData.createDemoSnapshot()
        let details = LedgerAnalytics.toDetails(
            transactions: demo.transactions,
            categories: demo.categories,
            accounts: demo.accounts
        )
        let filtered = LedgerAnalytics.filterDetails(details, filter: SearchFilter(query: "咖啡"))
        #expect(filtered.count == 1)
        #expect(filtered.first?.transaction.amountCents == 2_800)

        let ym = YearMonthKey.from(date: Date())
        let report = LedgerAnalytics.buildMonthlyStatistics(
            yearMonth: ym,
            type: .expense,
            transactions: demo.transactions,
            categories: demo.categories
        )
        #expect(report.totalAmountCents > 0)
        #expect(!report.categoryStats.isEmpty)
    }

    // MARK: - Phase 2 Tests

    @Test("PinSecurityHelper hashes and verifies 4-6 digit PINs with salt")
    func testPinSecurityHelper() {
        #expect(PinSecurityHelper.isValidPinFormat("1234") == true)
        #expect(PinSecurityHelper.isValidPinFormat("123456") == true)
        #expect(PinSecurityHelper.isValidPinFormat("123") == false)
        #expect(PinSecurityHelper.isValidPinFormat("12ab") == false)

        let hash = PinSecurityHelper.hashPin("2580")
        #expect(hash != nil)
        #expect(PinSecurityHelper.verifyPin("2580", storedHash: hash) == true)
        #expect(PinSecurityHelper.verifyPin("0000", storedHash: hash) == false)
    }

    @Test("RecurringScheduleCalculator handles catch-up batches and short-month clamping")
    func testRecurringCatchUp() throws {
        let store = SaifuDataStore(storageURL: nil)
        let rule = try store.upsertRecurringRule(RecurringRule(
            name: "每月房租",
            type: .expense,
            amountCents: 300_000,
            categoryId: 207,
            accountId: 3,
            frequency: .monthly,
            interval: 1,
            dayOfMonth: 31,
            startDateIso: "2026-01-31",
            nextRunDateIso: "2026-01-31"
        ))
        let batch = RecurringScheduleCalculator.computeDueBatch(
            rule: rule,
            today: CalendarDate(year: 2026, month: 3, day: 31)
        )
        #expect(batch.dueDates.map(\.isoString) == ["2026-01-31", "2026-02-28", "2026-03-31"])
        #expect(batch.nextRunDateAfterBatch?.isoString == "2026-04-30")

        let posted = store.processDueRecurringRules(today: CalendarDate(year: 2026, month: 2, day: 28))
        #expect(posted == 2)
        #expect(store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents == -600_000)
    }

    @Test("CreditCardCalculator calculates utilization, repayment countdown, and interest-free days")
    func testCreditCardCalculator() {
        let card = Account(
            id: 5,
            name: "招行信用卡",
            type: .creditCard,
            balanceCents: -500_000,
            creditLimitCents: 2_000_000,
            billingDay: 5,
            repaymentDay: 23,
            reminderEnabled: true,
            reminderDaysBefore: 3
        )
        let status = CreditCardCalculator.computeStatus(
            account: card,
            today: CalendarDate(year: 2026, month: 6, day: 21)
        )
        #expect(status.usedCreditCents == 500_000)
        #expect(status.availableCreditCents == 1_500_000)
        #expect(status.daysUntilRepayment == 2)
        #expect(status.shouldRemindToday == true)
        #expect(status.interestFreeDaysToday == 32) // Jun 21 -> Jul 5 bill -> Jul 23 due = 32 days
    }

    @Test("InstallmentCalculator distributes remainder to period 1 and settles early by remaining principal")
    func testInstallmentPlanLifecycle() throws {
        let store = SaifuDataStore(storageURL: nil)
        let plan = try store.upsertInstallmentPlan(InstallmentPlan(
            name: "iPad 分期",
            accountId: 5,
            categoryId: 206,
            totalPrincipalCents: 100_000, // ¥1000 / 3 -> 333.34 + 333.33 + 333.33
            totalPeriods: 3,
            feePerPeriodCents: 500,
            startDateIso: "2026-01-10",
            nextDueDateIso: "2026-01-10"
        ))
        #expect(InstallmentCalculator.periodPrincipalCents(plan: plan, periodNumber: 1) == 33_334)
        #expect(InstallmentCalculator.periodPrincipalCents(plan: plan, periodNumber: 2) == 33_333)
        #expect(InstallmentCalculator.periodPrincipalCents(plan: plan, periodNumber: 3) == 33_333)

        let p1 = try store.postNextInstallmentPeriod(planId: plan.id, date: CalendarDate(year: 2026, month: 1, day: 10))
        #expect(p1.amountCents == 33_834) // 33334 + 500 fee

        let early = try store.settleInstallmentEarly(planId: plan.id, date: CalendarDate(year: 2026, month: 2, day: 1))
        #expect(early.amountCents == 66_666) // remaining principal without future fees
        #expect(store.snapshot.installmentPlans.first(where: { $0.id == plan.id })?.status == .completed)
    }

    @Test("Refund and reimbursement offset original expense without inflating income")
    func testRefundAndReimbursement() throws {
        let store = SaifuDataStore(storageURL: nil)
        let expense = try store.addTransaction(Transaction(
            type: .expense,
            amountCents: 20_000,
            categoryId: 204,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_000_000,
            note: "出差打车",
            reimbursementStatus: .pending
        ))
        // Partial refund of ¥50
        _ = try store.recordRefund(
            originalExpenseId: expense.id,
            amountCents: 5_000,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_010_000
        )
        // Reimburse remaining ¥150 to Bank account
        let reimbursedCount = try store.reimburseExpenses(expenseIds: [expense.id], receiveAccountId: 3)
        #expect(reimbursedCount == 1)

        let summary = LedgerAnalytics.summarize(store.snapshot.transactions)
        #expect(summary.totalExpenseCents == 0)
        #expect(summary.totalIncomeCents == 0)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == -15_000)
        #expect(store.snapshot.accounts.first(where: { $0.id == 3 })!.balanceCents == 15_000)
    }

    // MARK: - Phase 3 Tests

    @Test("CurrencyConverter converts cross-currency cents and formats symbols accurately")
    func testCurrencyConverter() {
        let customRates = Dictionary(
            uniqueKeysWithValues: [
                CurrencyRate(currencyCode: "CNY", displayName: "人民币", symbol: "¥", rateToCny: 1.0),
                CurrencyRate(currencyCode: "USD", displayName: "美元", symbol: "$", rateToCny: 7.20),
                CurrencyRate(currencyCode: "JPY", displayName: "日元", symbol: "JP¥", rateToCny: 0.05)
            ].map { ($0.currencyCode, $0) }
        )

        // $10.00 -> ¥72.00
        #expect(CurrencyConverter.convertCents(amountCents: 1_000, fromCurrency: "USD", toCurrency: "CNY", rates: customRates) == 7_200)
        // $10.00 -> JP¥1,440.00
        #expect(CurrencyConverter.convertCents(amountCents: 1_000, fromCurrency: "USD", toCurrency: "JPY", rates: customRates) == 144_000)
        // Formatting
        #expect(CurrencyConverter.formatCents(123_456, currencyCode: "USD", rates: customRates) == "$1,234.56")
        #expect(CurrencyConverter.formatCents(5_000, currencyCode: "USD", rates: customRates, showPlus: true) == "+$50.00")
        #expect(CurrencyConverter.formatCents(-5_000, currencyCode: "HKD") == "-HK$50.00")
    }

    @Test("BillImportParser detects and parses WeChat Pay and Alipay CSVs with dedup and auto-categorization")
    func testBillImportParserWeChatAndAlipay() {
        let categories = DefaultSeedData.defaultCategories()

        let wechatCsv = """
        微信支付账单明细
        昵称：[测试用户]
        ----------------------微信支付账单明细列表--------------------
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
        2026-06-15 12:30:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥18.50,零钱,支付成功,4200001234567890,M001,/
        2026-06-15 18:00:00,微信红包,老王,红包,收入,¥100.00,零钱,已存入零钱,4200001234567891,M002,生日快乐
        2026-06-15 19:00:00,商户消费,某网店,T恤,支出,¥99.00,零钱,已全额退款,4200001234567892,M003,/
        2026-06-15 20:00:00,零钱通转入,零钱通,转入,/,¥500.00,招商银行,支付成功,4200001234567893,M004,/
        """

        let existingTxs = [
            Transaction(
                id: 99,
                type: .expense,
                amountCents: 1_850,
                categoryId: 1,
                accountId: 1,
                occurredAtEpochMs: 1_700_000_000_000,
                note: "已有",
                externalId: "wechat:4200001234567890"
            )
        ]

        let wxResult = BillImportParser.parseCsv(
            rawText: wechatCsv,
            categories: categories,
            existingTransactions: existingTxs
        )
        #expect(wxResult.source == .wechat)
        #expect(wxResult.items.count == 2)
        #expect(wxResult.skippedCount == 2) // 已全额退款 + 中性交易 "/"
        #expect(wxResult.duplicateCount == 1)
        let coffeeItem = wxResult.items.first { $0.externalId == "wechat:4200001234567890" }
        #expect(coffeeItem?.isDuplicate == true)
        #expect(coffeeItem?.amountCents == 1_850)
        #expect(coffeeItem?.suggestedCategoryId != nil) // Auto-categorized to 餐饮/咖啡

        let alipayCsv = """
        支付宝交易记录明细查询
        ------------------------------------------------------------------------------------
        交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
        2026-06-16 08:45:10,交通出行,滴滴出行,didi@alipay.com,快车车费,支出,32.50,余额宝,交易成功,202606162200140001,S001,
        2026-06-16 10:00:00,其他,某商家,shop@alipay.com,订单取消,支出,50.00,花呗,交易关闭,202606162200140002,S002,
        """

        let aliResult = BillImportParser.parseCsv(
            rawText: alipayCsv,
            categories: categories,
            existingTransactions: []
        )
        #expect(aliResult.source == .alipay)
        #expect(aliResult.items.count == 1)
        #expect(aliResult.skippedCount == 1)
        #expect(aliResult.items[0].amountCents == 3_250)
        #expect(aliResult.items[0].externalId == "alipay:202606162200140001")
    }

    @Test("SaifuDataStore supports multi-ledger isolation, currency CRUD, batch bill import, and v1 upgrade")
    func testPhase3StoreMultiLedgerCurrencyAndImport() throws {
        let store = SaifuDataStore(storageURL: nil)
        // Default ledger & currency rates seeded
        #expect(store.snapshot.ledgers.count == 1)
        #expect(store.snapshot.currencyRates.count == 11)

        // Cannot archive the only active ledger
        #expect(throws: SaifuStoreError.self) {
            try store.archiveLedger(id: 1)
        }

        // Create second USD ledger
        let travelLedger = try store.upsertLedger(Ledger(
            name: "美国旅行",
            iconKey: "travel",
            colorHex: "#0EA5E9",
            baseCurrencyCode: "USD",
            isDefault: false
        ))
        #expect(travelLedger.id == 2)
        #expect(travelLedger.baseCurrencyCode == "USD")

        // Ledger-scoped budgets do not collide
        store.upsertBudget(yearMonth: "2026-06", categoryId: nil, limitCents: 300_000, ledgerId: 1)
        store.upsertBudget(yearMonth: "2026-06", categoryId: nil, limitCents: 100_000, ledgerId: 2)
        #expect(store.snapshot.budgets.count == 2)

        // Currency CRUD
        _ = try store.upsertCurrencyRate(CurrencyRate(
            currencyCode: "THB",
            displayName: "泰铢",
            symbol: "฿",
            rateToCny: 0.21
        ))
        #expect(store.snapshot.currencyRates.contains(where: { $0.currencyCode == "THB" }))
        #expect(throws: SaifuStoreError.self) {
            try store.deleteCurrencyRate(code: "CNY")
        }
        try store.deleteCurrencyRate(code: "THB")
        #expect(!store.snapshot.currencyRates.contains(where: { $0.currencyCode == "THB" }))

        // Multi-currency LedgerAnalytics summary
        let ratesMap = Dictionary(uniqueKeysWithValues: store.snapshot.currencyRates.map { ($0.currencyCode, $0) })
        let mixedTxs = [
            Transaction(id: 1, ledgerId: 1, type: .expense, amountCents: 10_000, currencyCode: "CNY", categoryId: 1, accountId: 1, occurredAtEpochMs: 1_700_000_000_000),
            Transaction(id: 2, ledgerId: 1, type: .expense, amountCents: 1_000, currencyCode: "USD", categoryId: 1, accountId: 1, occurredAtEpochMs: 1_700_000_000_000)
        ]
        let cnySummary = LedgerAnalytics.summarize(mixedTxs, baseCurrencyCode: "CNY", rates: ratesMap)
        // ¥100.00 + $10.00 * 7.25 = ¥172.50 (17,250 cents)
        #expect(cnySummary.totalExpenseCents == 17_250)

        // Batch bill import atomically updates balance
        let initialBalance = store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents
        let items = [
            ImportedBillItem(
                externalId: "wechat:1001",
                source: .wechat,
                occurredAtEpochMs: 1_700_000_000_000,
                type: .expense,
                amountCents: 2_500,
                counterparty: "星巴克",
                description: "美式",
                paymentMethod: "零钱",
                suggestedCategoryId: 1,
                suggestedCategoryName: "餐饮",
                note: "星巴克 · 美式",
                isDuplicate: false
            ),
            ImportedBillItem(
                externalId: "wechat:1002",
                source: .wechat,
                occurredAtEpochMs: 1_700_000_010_000,
                type: .income,
                amountCents: 5_000,
                counterparty: "朋友",
                description: "AA餐费",
                paymentMethod: "零钱",
                suggestedCategoryId: 101,
                suggestedCategoryName: "其他收入",
                note: "朋友 · AA餐费",
                isDuplicate: false
            )
        ]
        let importedCount = try store.importBillItems(items, accountId: 1, ledgerId: travelLedger.id)
        #expect(importedCount == 2)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == initialBalance + 2_500)
        #expect(store.snapshot.transactions.filter { $0.ledgerId == travelLedger.id }.count == 2)

        // Restoring Android v1 backup auto-populates default ledger & currency rates
        let v1Json = """
        {"schemaVersion":1,"appName":"Saifu","exportedAtEpochMs":1700000000000,"accounts":[],"categories":[],"budgets":[],"transactions":[]}
        """
        try store.restoreFromJson(v1Json)
        #expect(!store.snapshot.ledgers.isEmpty)
        #expect(store.snapshot.ledgers.contains(where: { $0.isDefault }))
        #expect(!store.snapshot.currencyRates.isEmpty)
    }

    // MARK: - Phase 4 Tests

    @Test("SnapshotMerger resolves offline ID collision, tombstones, attachment diff, and Schema v4 JSON")
    func testPhase4SnapshotMergerAndSchemaV4() throws {
        let baseAccounts = [
            Account(id: 1, name: "微信", type: .digitalWallet, balanceCents: 100_000, initialBalanceCents: 100_000, createdAtEpochMs: 1000, updatedAtEpochMs: 1000),
            Account(id: 2, name: "支付宝", type: .digitalWallet, balanceCents: 50_000, initialBalanceCents: 50_000, createdAtEpochMs: 1000, updatedAtEpochMs: 1000)
        ]
        let categories = DefaultSeedData.defaultCategories()
        let localHash = String(repeating: "a", count: 64)
        let remoteHash = String(repeating: "b", count: 64)

        let local = BackupSnapshot(
            exportedAtEpochMs: 4000,
            accounts: [
                Account(id: 1, name: "微信", type: .digitalWallet, balanceCents: 97_000, initialBalanceCents: 100_000, createdAtEpochMs: 1000, updatedAtEpochMs: 1000),
                baseAccounts[1]
            ],
            categories: categories,
            budgets: [Budget(id: 1, yearMonth: "2026-12", categoryId: nil, limitCents: 300_000, updatedAtEpochMs: 2000)],
            transactions: [
                Transaction(
                    id: 10,
                    type: .expense,
                    amountCents: 3_000,
                    categoryId: 1,
                    accountId: 1,
                    occurredAtEpochMs: 2000,
                    note: "iOS 午饭",
                    createdAtEpochMs: 2001,
                    updatedAtEpochMs: 2001,
                    attachmentPaths: ["\(localHash).jpg"]
                ),
                Transaction(
                    id: 11,
                    type: .expense,
                    amountCents: 2_000,
                    categoryId: 1,
                    accountId: 2,
                    occurredAtEpochMs: 2100,
                    note: "将被远端删除",
                    createdAtEpochMs: 2100,
                    updatedAtEpochMs: 2100
                )
            ],
            attachments: [AttachmentManifestItem(sha256: localHash, fileName: "\(localHash).jpg", sizeBytes: 1024, updatedAtEpochMs: 2001)]
        )

        let remote = BackupSnapshot(
            exportedAtEpochMs: 4500,
            accounts: [
                Account(id: 1, name: "微信", type: .digitalWallet, balanceCents: 95_000, initialBalanceCents: 100_000, createdAtEpochMs: 1000, updatedAtEpochMs: 1000),
                baseAccounts[1]
            ],
            categories: categories,
            budgets: [Budget(id: 9, yearMonth: "2026-12", categoryId: nil, limitCents: 350_000, updatedAtEpochMs: 3500)],
            transactions: [
                Transaction(
                    id: 10,
                    type: .expense,
                    amountCents: 5_000,
                    categoryId: 1,
                    accountId: 1,
                    occurredAtEpochMs: 3000,
                    note: "Android 晚饭",
                    createdAtEpochMs: 3001,
                    updatedAtEpochMs: 3001,
                    attachmentPaths: ["/data/user/0/com.saifu.android/files/attachments/\(remoteHash).jpg"]
                )
            ],
            tombstones: [SyncTombstone(entityType: .transaction, entityKey: "11", deletedAtEpochMs: 3200)],
            attachments: [AttachmentManifestItem(sha256: remoteHash, fileName: "\(remoteHash).jpg", sizeBytes: 2048, updatedAtEpochMs: 3001)]
        )

        let result = SnapshotMerger.merge(local: local, remote: remote, nowEpochMs: 5000)
        #expect(result.mergedSnapshot.transactions.count == 2)
        #expect(result.summary.collisionReassignedCount == 1)
        #expect(result.summary.deletedByTombstoneCount == 1)
        #expect(result.summary.requiredUploadAttachmentHashes == [localHash])
        #expect(result.summary.requiredDownloadAttachmentHashes == [remoteHash])
        // Account 1 balance reconciled: 1000 - 30 - 50 = 920
        #expect(result.mergedSnapshot.accounts.first(where: { $0.id == 1 })?.balanceCents == 92_000)
        // Semantic budget merge prefers newer remote
        #expect(result.mergedSnapshot.budgets.count == 1)
        #expect(result.mergedSnapshot.budgets.first?.limitCents == 350_000)

        let encoded = try JsonBackupCodec.encode(result.mergedSnapshot)
        let decoded = try JsonBackupCodec.decode(encoded)
        #expect(decoded.schemaVersion == BackupSnapshot.currentSchemaVersion)
        #expect(decoded.tombstones.count == 1)
        #expect(decoded.attachments.count == 2)
    }

    @Test("QuickBookkeepingParser parses Shortcuts phrases and WeChat/Alipay notifications")
    func testPhase4QuickBookkeepingParser() {
        let categories = DefaultSeedData.defaultCategories()
        let accounts = DefaultSeedData.defaultAccounts(nowEpochMs: 1_700_000_000_000)

        let lunch = QuickBookkeepingParser.parseQuickPhrase(
            phrase: "午饭牛肉面 32.5 微信",
            categories: categories,
            accounts: accounts
        )
        #expect(lunch != nil)
        #expect(lunch?.type == TransactionType.expense)
        #expect(lunch?.amountCents == 3_250)
        #expect(lunch?.suggestedAccountId == 1)

        let wechatNotif = QuickBookkeepingParser.parsePaymentNotification(
            packageName: QuickBookkeepingParser.wechatPackage,
            title: "微信支付",
            text: "你向星巴克付款¥36.00元",
            categories: categories,
            accounts: accounts
        )
        #expect(wechatNotif?.amountCents == 3_600)
        #expect(wechatNotif?.type == TransactionType.expense)

        let ignored = QuickBookkeepingParser.parsePaymentNotification(
            packageName: QuickBookkeepingParser.alipayPackage,
            title: "支付宝",
            text: "验证码 123456 请勿泄露",
            categories: categories,
            accounts: accounts
        )
        #expect(ignored == nil)
    }

    @Test("SaifuDataStore records tombstones on deletion and converges across two stores via SnapshotMerger")
    func testPhase4StoreTombstoneAndBidirectionalMerge() throws {
        let storeA = SaifuDataStore(storageURL: nil)
        let tx1 = try storeA.addTransaction(Transaction(
            type: .expense,
            amountCents: 2_500,
            categoryId: 1,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_000_000,
            note: "A端原始账单"
        ))

        // Clone store A's snapshot into store B
        let storeB = SaifuDataStore(storageURL: nil)
        storeB.applyMergedSnapshot(storeA.snapshot)
        #expect(storeB.snapshot.transactions.count == 1)

        // Delete tx1 on store B (records tombstone) and add tx2 on store B
        try storeB.deleteTransaction(id: tx1.id)
        #expect(storeB.snapshot.tombstones.contains(where: { $0.entityType == .transaction && $0.entityKey == String(tx1.id) }))

        _ = try storeB.addTransaction(Transaction(
            type: .income,
            amountCents: 10_000,
            categoryId: 101,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_005_000,
            note: "B端新增收入"
        ))

        // Merge store A (still has tx1) with store B (deleted tx1, added tx2)
        let merged = SnapshotMerger.merge(local: storeA.snapshot, remote: storeB.snapshot)
        storeA.applyMergedSnapshot(merged.mergedSnapshot)

        #expect(storeA.snapshot.transactions.count == 1)
        #expect(storeA.snapshot.transactions.first?.note == "B端新增收入")
        #expect(merged.summary.deletedByTombstoneCount >= 1)
    }

    // MARK: - Phase 4.2 Tests

    @Test("Phase 4.2 QuickBookkeepingParser handles multi-currency, tags, transfers, installments, and dates")
    func testPhase42QuickPhraseNlpUpgrade() {
        let tz = TimeZone(identifier: "Asia/Shanghai")!
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        let nowDate = cal.date(from: DateComponents(year: 2026, month: 12, day: 22, hour: 14, minute: 30))!
        let nowMs = Int64(nowDate.timeIntervalSince1970 * 1000)

        let categories = DefaultSeedData.defaultCategories()
        let accounts = [
            Account(id: 1, name: "微信零钱", type: .digitalWallet, currencyCode: "CNY"),
            Account(id: 2, name: "支付宝", type: .digitalWallet, currencyCode: "CNY"),
            Account(id: 3, name: "招行储蓄卡", type: .debitCard, currencyCode: "CNY"),
            Account(id: 4, name: "招行信用卡", type: .creditCard, currencyCode: "CNY"),
            Account(id: 5, name: "现金", type: .cash, currencyCode: "CNY")
        ]
        let tags = [
            Tag(id: 10, name: "旅行"),
            Tag(id: 11, name: "报销"),
            Tag(id: 12, name: "数码")
        ]
        let rates = CurrencyConverter.defaultCurrencies(nowEpochMs: nowMs)

        let jpy = QuickBookkeepingParser.parseQuickPhrase(
            phrase: "昨天东京拉面 1500日元 招行信用卡 #旅行 #日本",
            categories: categories,
            accounts: accounts,
            source: .voiceInput,
            nowEpochMs: nowMs,
            tags: tags,
            currencyRates: rates,
            timeZone: tz
        )
        #expect(jpy != nil)
        #expect(jpy?.type == TransactionType.expense)
        #expect(jpy?.amountCents == 150_000)
        #expect(jpy?.currencyCode == "JPY")
        #expect(jpy?.suggestedAccountId == 4)
        #expect(jpy?.suggestedTagIds.contains(10) == true)
        #expect(jpy?.suggestedTagNames.contains("日本") == true)
        let parsedDate = Date(timeIntervalSince1970: TimeInterval(jpy!.occurredAtEpochMs!) / 1000.0)
        #expect(cal.component(.day, from: parsedDate) == 21)

        let transfer = QuickBookkeepingParser.parseQuickPhrase(
            phrase: "微信转招行储蓄卡 500",
            categories: categories,
            accounts: accounts,
            nowEpochMs: nowMs,
            tags: tags,
            timeZone: tz
        )
        #expect(transfer?.type == TransactionType.transfer)
        #expect(transfer?.amountCents == 50_000)
        #expect(transfer?.suggestedAccountId == 1)
        #expect(transfer?.suggestedToAccountId == 3)

        let repay = QuickBookkeepingParser.parseQuickPhrase(
            phrase: "招行储蓄卡还信用卡 3000",
            categories: categories,
            accounts: accounts,
            nowEpochMs: nowMs,
            tags: tags,
            timeZone: tz
        )
        #expect(repay?.type == TransactionType.transfer)
        #expect(repay?.amountCents == 300_000)
        #expect(repay?.suggestedAccountId == 3)
        #expect(repay?.suggestedToAccountId == 4)

        let installment = QuickBookkeepingParser.parseQuickPhrase(
            phrase: "3月15日 买笔记本 9600 招行信用卡 分12期 每期手续费15 #数码",
            categories: categories,
            accounts: accounts,
            source: .voiceInput,
            nowEpochMs: nowMs,
            tags: tags,
            currencyRates: rates,
            timeZone: tz
        )
        #expect(installment?.amountCents == 960_000)
        #expect(installment?.installmentPeriods == 12)
        #expect(installment?.installmentFeePerPeriodCents == 1_500)
        #expect(installment?.suggestedAccountId == 4)
        #expect(installment?.suggestedTagIds.contains(12) == true)

        let usd = QuickBookkeepingParser.parseQuickPhrase(
            phrase: "7-11 买咖啡 $4.50",
            categories: categories,
            accounts: accounts,
            nowEpochMs: nowMs,
            currencyRates: rates,
            timeZone: tz
        )
        #expect(usd?.currencyCode == "USD")
        #expect(usd?.amountCents == 450)
    }

    @Test("Phase 4.2 ReceiptOcrParser extracts paper receipt total, payment screenshot, USD, and refund")
    func testPhase42ReceiptOcrParser() {
        let tz = TimeZone(identifier: "Asia/Shanghai")!
        let categories = DefaultSeedData.defaultCategories()
        let accounts = [
            Account(id: 1, name: "微信零钱", type: .digitalWallet, currencyCode: "CNY"),
            Account(id: 2, name: "支付宝", type: .digitalWallet, currencyCode: "CNY")
        ]
        let rates = CurrencyConverter.defaultCurrencies(nowEpochMs: 1_700_000_000_000)

        let receipt = """
        欢迎光临
        盒马鲜生(望京店)
        时间：2026-12-20 18:32:10
        有机牛奶 x1 19.90
        进口牛排 68.00
        车厘子 45.00
        小计：132.90
        优惠立减：-12.00
        实付金额：¥120.90
        支付方式：微信支付
        找零：0.00
        订单号：20261220987654321
        """
        let result = ReceiptOcrParser.parse(
            rawText: receipt,
            categories: categories,
            accounts: accounts,
            currencyRates: rates,
            timeZone: tz
        )
        #expect(result != nil)
        #expect(result?.parsed.amountCents == 12_090)
        #expect(result?.parsed.type == TransactionType.expense)
        #expect(result?.merchant.contains("盒马鲜生") == true)
        #expect(result?.parsed.suggestedAccountId == 1)
        #expect((result?.lineItems.count ?? 0) >= 2)
        #expect(result?.occurredAtEpochMs != nil)

        let wechatShot = """
        账单详情
        瑞幸咖啡(国贸店)
        -18.90
        当前状态 支付成功
        支付时间 2026-12-21 09:15:00
        支付方式 微信零钱
        """
        let shot = ReceiptOcrParser.parse(rawText: wechatShot, categories: categories, accounts: accounts, timeZone: tz)
        #expect(shot?.parsed.amountCents == 1_890)
        #expect(shot?.merchant.contains("瑞幸咖啡") == true)

        let usdReceipt = """
        Blue Bottle Coffee
        2026-12-19 10:10
        Latte $5.75
        Subtotal $5.75
        Tax $0.50
        Grand Total $6.25
        """
        let usd = ReceiptOcrParser.parse(rawText: usdReceipt, categories: categories, accounts: accounts, currencyRates: rates, timeZone: tz)
        #expect(usd?.parsed.currencyCode == "USD")
        #expect(usd?.parsed.amountCents == 625)

        let refundShot = """
        账单详情
        商户名称：某电商平台
        退款成功
        +89.00
        支付宝余额
        """
        let refund = ReceiptOcrParser.parse(rawText: refundShot, categories: categories, accounts: accounts, timeZone: tz)
        #expect(refund?.parsed.type == TransactionType.refund)
        #expect(refund?.parsed.amountCents == 8_900)
    }

    @Test("Phase 4.2 LedgerAnalytics builds quarterly/range stats, annual heatmap, net worth rollback trend, and cash flow sankey")
    func testPhase42AdvancedAnalytics() {
        let tz = TimeZone(identifier: "Asia/Shanghai")!
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        func ms(_ y: Int, _ m: Int, _ d: Int) -> Int64 {
            let dt = cal.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
            return Int64(dt.timeIntervalSince1970 * 1000)
        }

        let categories = DefaultSeedData.defaultCategories()
        let rateMap = Dictionary(uniqueKeysWithValues: CurrencyConverter.defaultCurrencies().map { ($0.currencyCode, $0) })

        // Live balances at end of Dec 2026:
        // Acc 1 (CNY debit): started 100,000 (¥1000) -> +50,000 (Oct income) - 10,000 (Nov expense) - 5,000 (Dec expense) + 1,000 (Dec refund) = 136,000
        // Acc 2 (CNY credit): started 0 -> -20,000 (Nov expense) + 10,000 (Dec transfer from acc 1) = -10,000
        // Wait: if Dec transfer 10,000 from acc 1 -> acc 2:
        // Acc 1 live = 136,000 - 10,000 = 126,000; Acc 2 live = -10,000
        let testAccounts = [
            Account(id: 1, name: "储蓄卡", type: .debitCard, balanceCents: 126_000, currencyCode: "CNY", includeInNetWorth: true),
            Account(id: 2, name: "信用卡", type: .creditCard, balanceCents: -10_000, currencyCode: "CNY", includeInNetWorth: true)
        ]

        let txs: [Transaction] = [
            Transaction(id: 1, type: .income, amountCents: 50_000, currencyCode: "CNY", categoryId: 101, accountId: 1, occurredAtEpochMs: ms(2026, 10, 5), note: "工资"),
            Transaction(id: 2, type: .expense, amountCents: 10_000, currencyCode: "CNY", categoryId: 1, accountId: 1, occurredAtEpochMs: ms(2026, 11, 10), note: "聚餐"),
            Transaction(id: 3, type: .expense, amountCents: 20_000, currencyCode: "CNY", categoryId: 2, accountId: 2, occurredAtEpochMs: ms(2026, 11, 20), note: "机票"),
            Transaction(id: 4, type: .expense, amountCents: 5_000, currencyCode: "CNY", categoryId: 1, accountId: 1, occurredAtEpochMs: ms(2026, 12, 5), note: "火锅"),
            Transaction(id: 5, type: .refund, amountCents: 1_000, currencyCode: "CNY", categoryId: 1, accountId: 1, occurredAtEpochMs: ms(2026, 12, 5), note: "优惠退款", relatedTransactionId: 4),
            Transaction(id: 6, type: .transfer, amountCents: 10_000, currencyCode: "CNY", categoryId: nil, accountId: 1, toAccountId: 2, occurredAtEpochMs: ms(2026, 12, 15), note: "还信用卡")
        ]

        // 1. Quarterly statistics (Q4 2026: Oct-Dec)
        let q4 = LedgerAnalytics.buildQuarterlyStatistics(
            year: 2026,
            quarter: 4,
            type: .expense,
            transactions: txs,
            categories: categories,
            calendar: cal,
            baseCurrencyCode: "CNY",
            rates: rateMap
        )
        // Net expense = 10,000 + 20,000 + 5,000 - 1,000 = 34,000
        #expect(q4.totalAmountCents == 34_000)
        #expect(q4.trendBuckets.count == 3)
        #expect(q4.trendBuckets[0].amountCents == 0)
        #expect(q4.trendBuckets[1].amountCents == 30_000)
        #expect(q4.trendBuckets[2].amountCents == 4_000)

        // 2. Custom range statistics: <= 45d (daily), 46..180d (weekly), >180d (monthly)
        let shortRange = LedgerAnalytics.buildRangeStatistics(
            startDate: cal.date(from: DateComponents(year: 2026, month: 12, day: 1))!,
            endDateInclusive: cal.date(from: DateComponents(year: 2026, month: 12, day: 10))!,
            type: .expense,
            transactions: txs,
            categories: categories,
            calendar: cal
        )
        #expect(shortRange.trendBuckets.count == 10)
        #expect(shortRange.totalAmountCents == 4_000)

        let midRange = LedgerAnalytics.buildRangeStatistics(
            startDate: cal.date(from: DateComponents(year: 2026, month: 10, day: 1))!,
            endDateInclusive: cal.date(from: DateComponents(year: 2026, month: 12, day: 20))!,
            type: .expense,
            transactions: txs,
            categories: categories,
            calendar: cal
        )
        #expect(midRange.trendBuckets.count == 12) // 81 days -> ceil(81/7) = 12 weeks
        #expect(midRange.totalAmountCents == 34_000)

        let longRange = LedgerAnalytics.buildRangeStatistics(
            startDate: cal.date(from: DateComponents(year: 2026, month: 1, day: 1))!,
            endDateInclusive: cal.date(from: DateComponents(year: 2026, month: 12, day: 31))!,
            type: .expense,
            transactions: txs,
            categories: categories,
            calendar: cal
        )
        #expect(longRange.trendBuckets.count == 12)

        // 3. Annual heatmap
        let heatmap = LedgerAnalytics.buildAnnualHeatmap(year: 2026, transactions: txs, calendar: cal)
        #expect(heatmap.cells.count == 365)
        #expect(heatmap.totalExpenseCents == 34_000)
        #expect(heatmap.totalIncomeCents == 50_000)
        #expect(heatmap.maxDailyExpenseCents == 20_000)
        #expect(heatmap.activeDaysCount == 5)
        let dec5 = heatmap.cells.first(where: { $0.dateIso == "2026-12-05" })
        #expect(dec5?.expenseCents == 4_000)
        #expect((dec5?.expenseLevel ?? 0) >= 1)

        // 4. Historical Net Worth Trend (4 months: Sep, Oct, Nov, Dec 2026)
        let trend = LedgerAnalytics.buildNetWorthTrend(
            accounts: testAccounts,
            allTransactions: txs,
            endYearMonth: YearMonthKey(year: 2026, month: 12),
            monthsCount: 4,
            calendar: cal,
            baseCurrencyCode: "CNY",
            rates: rateMap
        )
        #expect(trend.count == 4)
        // Sep end (initial): acc1=100,000, acc2=0 -> NW=100,000
        #expect(trend[0].netWorthCents == 100_000)
        // Oct end (+50k income): acc1=150,000, acc2=0 -> NW=150,000
        #expect(trend[1].netWorthCents == 150_000)
        // Nov end (-10k acc1, -20k acc2): assets=140,000, liabilities=20,000 -> NW=120,000
        #expect(trend[2].assetsCents == 140_000)
        #expect(trend[2].liabilitiesCents == 20_000)
        #expect(trend[2].netWorthCents == 120_000)
        // Dec end (-4k net acc1, 10k transfer acc1->acc2): assets=126,000, liabilities=10,000 -> NW=116,000
        #expect(trend[3].assetsCents == 126_000)
        #expect(trend[3].liabilitiesCents == 10_000)
        #expect(trend[3].netWorthCents == 116_000)

        // 5. Cash Flow Sankey (Surplus case: 50k income, 34k expense -> 16k surplus)
        let sankey = LedgerAnalytics.buildCashFlowSankey(transactions: txs, categories: categories)
        #expect(sankey.totalIncomeCents == 50_000)
        #expect(sankey.totalExpenseCents == 34_000)
        #expect(sankey.netSurplusCents == 16_000)
        #expect(sankey.nodes.contains(where: { $0.id == "pool" && $0.amountCents == 50_000 }))
        #expect(sankey.nodes.contains(where: { $0.id == "out_surplus" && $0.amountCents == 16_000 }))

        // Deficit case: expense > income -> "in_deficit" node
        let deficitSankey = LedgerAnalytics.buildCashFlowSankey(
            transactions: Array(txs.dropFirst()), // drop the 50k income
            categories: categories
        )
        #expect(deficitSankey.nodes.contains(where: { $0.id == "in_deficit" && $0.amountCents == 34_000 }))
    }

    @Test("Phase 4.2 BillImportParser supports Apple Card CSV, Bank CSV, Bank PDF text, and Custom CSV templates")
    func testPhase42MultiPlatformBillImport() throws {
        let tz = TimeZone(identifier: "Asia/Shanghai")!
        let categories = DefaultSeedData.defaultCategories()

        // 1. Apple Card CSV (USD, skips Payment, handles Purchase & Credit)
        let appleCardCsv = """
        Transaction Date,Clearing Date,Description,Merchant,Category,Type,Amount (USD),Purchased By
        12/15/2026,12/16/2026,STARBUCKS STORE 123,Starbucks,Food & Drink,Purchase,6.50,Alice
        12/16/2026,12/16/2026,ACH DEPOSIT INTERNET TRANSFER,Apple Card Payment,Payment,Payment,-500.00,Alice
        12/18/2026,12/19/2026,APPLE STORE REFUND,Apple Store,Other,Credit,-12.00,Alice
        """
        let appleRes = BillImportParser.parseCsv(rawText: appleCardCsv, categories: categories, existingTransactions: [], timeZone: tz)
        #expect(appleRes.source == .appleCard)
        #expect(appleRes.items.count == 2)
        #expect(appleRes.skippedCount == 1)
        #expect(appleRes.items[0].type == TransactionType.expense)
        #expect(appleRes.items[0].amountCents == 650)
        #expect(appleRes.items[0].currencyCode == "USD")
        #expect(appleRes.items[1].type == TransactionType.income)
        #expect(appleRes.items[1].amountCents == 1_200)

        // 2. Bank CSV (split Debit / Credit columns + compact YYYYMMDD dates)
        let bankCsv = """
        招商银行交易流水明细
        交易日期,货币,交易摘要,对方户名,支出金额,收入金额,余额
        20261210,人民币,消费,山姆会员商店,328.50,,10500.00
        20261211,人民币,代发工资,某科技有限公司,,18000.00,28500.00
        """
        let bankRes = BillImportParser.parseCsv(rawText: bankCsv, categories: categories, existingTransactions: [], timeZone: tz)
        #expect(bankRes.source == .bankCsv)
        #expect(bankRes.items.count == 2)
        #expect(bankRes.items[0].type == TransactionType.expense)
        #expect(bankRes.items[0].amountCents == 32_850)
        #expect(bankRes.items[0].currencyCode == "CNY")
        #expect(bankRes.items[1].type == TransactionType.income)
        #expect(bankRes.items[1].amountCents == 1_800_000)

        // 3. Bank PDF extracted text (transaction amount vs trailing running balance)
        let pdfText = """
        中国工商银行历史明细清单
        起止日期：2026-12-01 至 2026-12-20
        2026-12-03 银联消费 美团外卖 -45.80 12345.20
        2026-12-05 代发薪资 工资入账 +15,000.00 27,345.20
        本期合计 支出 45.80 收入 15000.00
        """
        let pdfRes = BillImportParser.parseBankPdfText(rawText: pdfText, categories: categories, existingTransactions: [], timeZone: tz)
        #expect(pdfRes.source == .bankPdf)
        #expect(pdfRes.items.count == 2)
        #expect(pdfRes.items[0].type == TransactionType.expense)
        #expect(pdfRes.items[0].amountCents == 4_580)
        #expect(pdfRes.items[1].type == TransactionType.income)
        #expect(pdfRes.items[1].amountCents == 1_500_000)

        // 4. Custom CSV inspect + template parsing
        let customCsv = """
        # Exported from Travel App
        When,Place,Cost,Curr,Memo
        2026-12-18,Ichiran Ramen,-1800.00,JPY,Dinner
        2026-12-19,Tax Refund,350.00,JPY,Airport
        """
        let preview = BillImportParser.inspectCsvTable(rawText: customCsv)
        #expect(preview.headerRowIndex == 1)
        #expect(preview.headers.count == 5)
        #expect(preview.totalDataRows == 2)

        let template = CustomCsvMappingTemplate(
            id: "travel-jpy",
            name: "日本旅行模板",
            headerRowIndex: preview.headerRowIndex,
            dateColumnIndex: 0,
            amountColumnIndex: 2,
            counterpartyColumnIndex: 1,
            descriptionColumnIndex: 4,
            currencyColumnIndex: 3,
            defaultCurrencyCode: "JPY",
            positiveAmountIsExpense: false
        )
        let customRes = BillImportParser.parseWithCustomTemplate(
            rawText: customCsv,
            template: template,
            categories: categories,
            existingTransactions: [],
            timeZone: tz
        )
        #expect(customRes.source == .customCsv)
        #expect(customRes.items.count == 2)
        #expect(customRes.items[0].type == TransactionType.expense)
        #expect(customRes.items[0].amountCents == 180_000)
        #expect(customRes.items[0].currencyCode == "JPY")
        #expect(customRes.items[1].type == TransactionType.income)
        #expect(customRes.items[1].amountCents == 35_000)

        // Verify SaifuDataStore.importBillItems preserves item.currencyCode
        let store = SaifuDataStore(storageURL: nil)
        let imported = try store.importBillItems(appleRes.items, accountId: 1)
        #expect(imported == 2)
        #expect(store.snapshot.transactions.allSatisfy { $0.currencyCode == "USD" })
    }

    // MARK: - Phase 5 Tests

    @Test("Phase 5 SavingsGoalCalculator tracks linked accounts, completion dates, and multi-currency summary")
    func testPhase5SavingsGoalCalculator() {
        let today = CalendarDate(year: 2026, month: 1, day: 15)
        let rates = Dictionary(uniqueKeysWithValues: [
            CurrencyRate(currencyCode: "CNY", displayName: "人民币", symbol: "¥", rateToCny: 1.0),
            CurrencyRate(currencyCode: "USD", displayName: "美元", symbol: "$", rateToCny: 7.20)
        ].map { ($0.currencyCode, $0) })

        let accountsById: [Int64: Account] = [
            10: Account(id: 10, name: "美金储蓄卡", type: .debitCard, balanceCents: 100_000, currencyCode: "USD")
        ]

        let linkedGoal = SavingsGoal(
            id: 1,
            name: "旅行基金",
            targetAmountCents: 1_440_000,
            savedAmountCents: 0,
            currencyCode: "CNY",
            linkedAccountId: 10,
            targetDateIso: "2026-07-15",
            monthlyPlanCents: 150_000
        )
        let linkedProgress = SavingsGoalCalculator.computeProgress(
            goal: linkedGoal,
            accountsById: accountsById,
            contributions: [],
            rates: rates,
            today: today
        )
        #expect(linkedProgress.isLinkedToAccount == true)
        #expect(linkedProgress.effectiveSavedCents == 720_000)
        #expect(linkedProgress.remainingCents == 720_000)
        #expect(linkedProgress.estimatedCompletionDateIso == "2026-06-15")
        #expect(linkedProgress.isOnTrack == true)

        let manualGoal = SavingsGoal(
            id: 2,
            name: "相机心愿单",
            targetAmountCents: 100_000,
            savedAmountCents: 40_000,
            currencyCode: "USD",
            targetDateIso: "2026-03-15",
            monthlyPlanCents: 0
        )
        let recentMs = Int64(today.addingDays(-10).toDate(calendar: CalendarDate.gregorianUtc).timeIntervalSince1970 * 1000)
        let contribs = [SavingsContribution(id: 1, goalId: 2, amountCents: 30_000, occurredAtEpochMs: recentMs)]
        let manualProgress = SavingsGoalCalculator.computeProgress(
            goal: manualGoal,
            accountsById: accountsById,
            contributions: contribs,
            rates: rates,
            today: today,
            calendar: CalendarDate.gregorianUtc
        )
        #expect(manualProgress.estimatedCompletionDateIso == "2026-07-15")
        #expect(manualProgress.isOnTrack == false)

        let summary = SavingsGoalCalculator.computeSummary(
            progressList: [linkedProgress, manualProgress],
            rates: rates,
            baseCurrencyCode: "CNY"
        )
        #expect(summary.activeGoalCount == 2)
        #expect(summary.totalTargetCents == 2_160_000)
        #expect(summary.totalSavedCents == 1_008_000)
    }

    @Test("Phase 5 SharedLedgerCalculator splits, settles minimally, and merges isolated shared rooms")
    func testPhase5SharedLedgerCalculator() {
        let ledger = Ledger(id: 2, name: "家庭共享账本", baseCurrencyCode: "CNY", isShared: true, sharedRoomCode: "HOME-2026")
        let alice = LedgerMember(id: 1, ledgerId: 2, name: "Alice", isOwner: true, updatedAtEpochMs: 1000)
        let bob = LedgerMember(id: 2, ledgerId: 2, name: "Bob", updatedAtEpochMs: 1000)
        let carol = LedgerMember(id: 3, ledgerId: 2, name: "Carol", updatedAtEpochMs: 1000)
        let members = [alice, bob, carol]

        let equalSplits = SharedLedgerCalculator.buildEqualSplits(totalCents: 10_000, memberIds: [1, 2, 3])
        #expect(equalSplits.map(\.amountCents) == [3334, 3333, 3333])
        #expect(SharedLedgerCalculator.validateSplits(totalCents: 10_000, splits: equalSplits) == nil)

        let txs: [Transaction] = [
            Transaction(
                id: 100,
                ledgerId: 2,
                type: .expense,
                amountCents: 30_000,
                categoryId: 1,
                accountId: 1,
                occurredAtEpochMs: 2000,
                note: "家庭晚餐",
                paidByMemberId: 1,
                splitMethod: .equal,
                splits: SharedLedgerCalculator.buildEqualSplits(totalCents: 30_000, memberIds: [1, 2, 3])
            ),
            Transaction(
                id: 101,
                ledgerId: 2,
                type: .expense,
                amountCents: 6_000,
                categoryId: 1,
                accountId: 1,
                occurredAtEpochMs: 3000,
                note: "水果",
                paidByMemberId: 2,
                splitMethod: .equal,
                splits: SharedLedgerCalculator.buildEqualSplits(totalCents: 6_000, memberIds: [1, 2, 3])
            )
        ]

        let balances = SharedLedgerCalculator.computeMemberBalances(ledger: ledger, members: members, transactions: txs)
        #expect(balances.first(where: { $0.member.id == 1 })?.netBalanceCents == 18_000)
        #expect(balances.first(where: { $0.member.id == 2 })?.netBalanceCents == -6_000)
        #expect(balances.first(where: { $0.member.id == 3 })?.netBalanceCents == -12_000)

        let settlements = SharedLedgerCalculator.computeMinimalSettlements(balances: balances, currencyCode: "CNY")
        #expect(settlements.count == 2)
        #expect(settlements[0].fromMember.id == 3 && settlements[0].toMember.id == 1 && settlements[0].amountCents == 12_000)
        #expect(settlements[1].fromMember.id == 2 && settlements[1].toMember.id == 1 && settlements[1].amountCents == 6_000)

        // Shared room merge isolates private ledger 1
        let privateTx = Transaction(id: 1, ledgerId: 1, type: .expense, amountCents: 5_000, categoryId: 1, accountId: 1, occurredAtEpochMs: 1500, note: "私人消费")
        let localFull = BackupSnapshot(
            exportedAtEpochMs: 5000,
            accounts: DefaultSeedData.defaultAccounts(nowEpochMs: 1000),
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [privateTx, txs[0]],
            ledgers: DefaultSeedData.defaultLedgers(nowEpochMs: 1000) + [ledger],
            ledgerMembers: [alice, bob]
        )
        var remoteTx1 = txs[1]
        remoteTx1.createdAtEpochMs = 3000
        remoteTx1.updatedAtEpochMs = 3000
        let remoteRoom = BackupSnapshot(
            exportedAtEpochMs: 6000,
            accounts: [],
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [remoteTx1],
            ledgers: [ledger],
            ledgerMembers: [alice, bob, carol]
        )
        let merged = SharedLedgerCalculator.mergeSharedLedgerSnapshot(localFull: localFull, remoteRoom: remoteRoom, ledgerId: 2, nowEpochMs: 7000)
        #expect(merged.mergedSnapshot.transactions.contains(where: { $0.ledgerId == 1 && $0.note == "私人消费" }))
        #expect(merged.mergedSnapshot.transactions.filter { $0.ledgerId == 2 }.count == 2)
        #expect(merged.mergedSnapshot.ledgerMembers.filter { $0.ledgerId == 2 }.count == 3)
    }

    @Test("Phase 5 ExchangeRateParser supports open-er-api and frankfurter payloads while preserving custom rates")
    func testPhase5ExchangeRateParser() throws {
        let existing = CurrencyConverter.defaultCurrencies(nowEpochMs: 1000) + [
            CurrencyRate(currencyCode: "THB", displayName: "泰铢", symbol: "฿", rateToCny: 0.21, updatedAtEpochMs: 1000)
        ]

        let openEr = """
        {"result":"success","base_code":"CNY","time_last_update_utc":"Wed, 01 Apr 2026","rates":{"CNY":1,"USD":0.1388888889,"JPY":20.0}}
        """
        let erResult = try ExchangeRateParser.parseAndMerge(rawJson: openEr, existingRates: existing, providerName: "open.er-api.com", nowEpochMs: 5000)
        #expect(erResult.updatedCount == 2)
        #expect(abs((erResult.mergedRates.first(where: { $0.currencyCode == "USD" })?.rateToCny ?? 0) - 7.2) < 0.001)
        #expect(abs((erResult.mergedRates.first(where: { $0.currencyCode == "THB" })?.rateToCny ?? 0) - 0.21) < 0.0001)

        let frankfurter = """
        {"amount":1.0,"base":"EUR","date":"2026-04-01","rates":{"CNY":8.0,"USD":1.1}}
        """
        let ffResult = try ExchangeRateParser.parseAndMerge(rawJson: frankfurter, existingRates: existing, providerName: "frankfurter.app", nowEpochMs: 6000)
        #expect(ffResult.sourceDate == "2026-04-01")
        #expect(abs((ffResult.mergedRates.first(where: { $0.currencyCode == "EUR" })?.rateToCny ?? 0) - 8.0) < 0.0001)
    }

    @Test("Phase 5 SnapshotCryptoCodec matches Android JVM vector byte-for-byte and merges Schema v5")
    func testPhase5E2eeCryptoAndSchemaV5() throws {
        // 1. Exact Android JVM <-> Apple CryptoKit interoperability test vector
        let salt = Data((1...16).map { UInt8($0) })
        let nonce = Data((16..<28).map { UInt8($0) })
        let env = try SnapshotCryptoCodec.encryptBytesDeterministic(
            plaintext: Data("Saifu-Phase5-E2EE-Vector".utf8),
            passphrase: "saifu-interop-passphrase",
            salt: salt,
            nonce: nonce,
            iterations: 10_000,
            schemaVersion: 5,
            nowEpochMs: 1_700_000_000_000
        )
        #expect(env.saltBase64 == "AQIDBAUGBwgJCgsMDQ4PEA==")
        #expect(env.nonceBase64 == "EBESExQVFhcYGRob")
        #expect(env.ciphertextBase64 == "LRgSfqbKYwNcmlavXGXKLGUTIzqcN0b+")
        #expect(env.tagBase64 == "aO2j1Tx3MSEY7BnCrVD5tw==")

        // 2. Full snapshot E2EE round-trip + store CRUD for savings goals & members
        let store = SaifuDataStore(storageURL: nil)
        let goal = try store.upsertSavingsGoal(SavingsGoal(name: "旅行储备", targetAmountCents: 100_000, monthlyPlanCents: 20_000))
        _ = try store.addSavingsContribution(SavingsContribution(goalId: goal.id, amountCents: 30_000, occurredAtEpochMs: 2000))
        #expect(store.snapshot.savingsGoals.first(where: { $0.id == goal.id })?.savedAmountCents == 30_000)

        let member = try store.upsertLedgerMember(LedgerMember(ledgerId: 1, name: "伴侣"))
        #expect(store.snapshot.ledgerMembers.contains(where: { $0.id == member.id }))
        store.archiveLedgerMember(id: member.id, archived: true)
        #expect(store.snapshot.ledgerMembers.first(where: { $0.id == member.id })?.isArchived == true)
        store.archiveLedgerMember(id: member.id, archived: false)
        #expect(store.snapshot.ledgerMembers.first(where: { $0.id == member.id })?.isArchived == false)

        let encrypted = try store.exportJson(passphrase: "MySecretPass2026!")
        #expect(SnapshotCryptoCodec.isEncryptedEnvelope(encrypted) == true)
        #expect(!encrypted.contains("旅行储备"))

        let restoredStore = SaifuDataStore(storageURL: nil)
        try restoredStore.restoreFromJson(encrypted, passphrase: "MySecretPass2026!")
        #expect(restoredStore.snapshot.schemaVersion == 5)
        #expect(restoredStore.snapshot.savingsGoals.count == 1)
        #expect(restoredStore.snapshot.savingsContributions.count == 1)
        #expect(restoredStore.snapshot.ledgerMembers.count == 1)

        #expect(throws: Error.self) {
            try restoredStore.restoreFromJson(encrypted, passphrase: "wrong-password")
        }
        #expect(throws: Error.self) {
            try restoredStore.restoreFromJson(encrypted, passphrase: nil)
        }
    }

    @Test("P0 multi-currency balance deltas, zero-delta shared settlement, binary E2EE, and Schema v2 decoding")
    func testP0CurrencyDeltasBinaryE2eeAndSchemaV2() throws {
        let rates: [String: CurrencyRate] = [
            "CNY": CurrencyRate(currencyCode: "CNY", displayName: "人民币", symbol: "¥", rateToCny: 1.0),
            "USD": CurrencyRate(currencyCode: "USD", displayName: "美元", symbol: "$", rateToCny: 7.20)
        ]
        let accountsById: [Int64: Account] = [
            1: Account(id: 1, name: "人民币卡", type: .debitCard, balanceCents: 100_000, currencyCode: "CNY"),
            2: Account(id: 2, name: "美元卡", type: .debitCard, balanceCents: 10_000, currencyCode: "USD")
        ]

        let fxExpense = Transaction(id: 1, type: .expense, amountCents: 1_000, currencyCode: "USD", categoryId: 1, accountId: 1, occurredAtEpochMs: 1000)
        #expect(BalanceDeltaCalculator.deltasForInsert(fxExpense, accountsById: accountsById, rates: rates) == [1: -7_200])

        let fxTransfer = Transaction(id: 2, type: .transfer, amountCents: 1_000, currencyCode: "USD", accountId: 1, toAccountId: 2, occurredAtEpochMs: 1000)
        #expect(BalanceDeltaCalculator.deltasForInsert(fxTransfer, accountsById: accountsById, rates: rates) == [1: -7_200, 2: 1_000])

        let settlement = Transaction(
            id: 3,
            ledgerId: 2,
            type: .transfer,
            amountCents: 12_000,
            accountId: 1,
            toAccountId: 1,
            occurredAtEpochMs: 2000,
            note: "共享账本结算",
            paidByMemberId: 2,
            splits: [TransactionSplit(memberId: 1, amountCents: 12_000)]
        )
        #expect(BalanceDeltaCalculator.validateTransaction(settlement) == nil)
        #expect(BalanceDeltaCalculator.deltasForInsert(settlement, accountsById: accountsById, rates: rates).isEmpty)

        // Strict envelope detection ignores notes containing SAIFU_E2EE_V1
        let fakePlain = #"{"schemaVersion":5,"exportedAtEpochMs":1,"transactions":[{"note":"SAIFU_E2EE_V1"}]}"#
        #expect(SnapshotCryptoCodec.isEncryptedEnvelope(fakePlain) == false)

        // Binary E2EE round-trip for receipt attachments
        let jpeg = Data([0xFF, 0xD8, 0xFF, 0xE0, 1, 2, 3, 4])
        let enc = try SnapshotCryptoCodec.encryptBytes(jpeg, passphrase: "attach-pass")
        #expect(SnapshotCryptoCodec.isEncryptedBinary(enc) == true)
        #expect(SnapshotCryptoCodec.isEncryptedBinary(jpeg) == false)
        let dec = try SnapshotCryptoCodec.decryptBytes(enc, passphrase: "attach-pass")
        #expect(dec == jpeg)

        // Schema v2 JSON without ledgerId / optional fields on RecurringRule & InstallmentPlan must decode cleanly
        let schemaV2Json = """
        {
          "schemaVersion": 2,
          "exportedAtEpochMs": 1000,
          "accounts": [],
          "categories": [],
          "budgets": [],
          "transactions": [],
          "recurringRules": [
            {"id": 1, "name": "房租", "type": "EXPENSE", "amountCents": 300000, "accountId": 1, "startDateIso": "2026-01-01", "nextRunDateIso": "2026-02-01"}
          ],
          "installmentPlans": [
            {"id": 1, "name": "电脑", "accountId": 1, "categoryId": 1, "totalPrincipalCents": 600000, "totalPeriods": 6, "startDateIso": "2026-01-01", "nextDueDateIso": "2026-02-01"}
          ]
        }
        """
        let v2Decoded = try JsonBackupCodec.decode(schemaV2Json)
        #expect(v2Decoded.recurringRules.first?.ledgerId == 1)
        #expect(v2Decoded.installmentPlans.first?.ledgerId == 1)
    }

    @Test("P0 SnapshotMerger & SharedLedgerCalculator handle collisions, FK cascade, tombstones, and attachment GC")
    func testP0MergeCollisionAndSharedRoomIsolation() {
        let localAcc = Account(id: 10, name: "本地新卡", type: .debitCard, balanceCents: 10_000, createdAtEpochMs: 1000, updatedAtEpochMs: 1000)
        let remoteAcc = Account(id: 10, name: "远端新卡", type: .debitCard, balanceCents: 20_000, createdAtEpochMs: 2000, updatedAtEpochMs: 2000)
        let orphanHash = String(repeating: "a", count: 64)

        let local = BackupSnapshot(
            exportedAtEpochMs: 5000,
            accounts: DefaultSeedData.defaultAccounts(nowEpochMs: 500) + [localAcc],
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [
                Transaction(id: 1, type: .expense, amountCents: 1_000, categoryId: 1, accountId: 10, occurredAtEpochMs: 1000, note: "本地支出", createdAtEpochMs: 1000, updatedAtEpochMs: 1000)
            ],
            attachments: [
                AttachmentManifestItem(sha256: orphanHash, fileName: "\(orphanHash).jpg", sizeBytes: 123, updatedAtEpochMs: 1000)
            ],
            savingsGoals: [
                SavingsGoal(id: 1, name: "旅行", targetAmountCents: 100_000, savedAmountCents: 10_000, createdAtEpochMs: 1000, updatedAtEpochMs: 2000)
            ],
            savingsContributions: [
                SavingsContribution(id: 1, goalId: 1, amountCents: 10_000, occurredAtEpochMs: 1500, createdAtEpochMs: 1500, updatedAtEpochMs: 1500)
            ]
        )
        let remote = BackupSnapshot(
            exportedAtEpochMs: 6000,
            accounts: DefaultSeedData.defaultAccounts(nowEpochMs: 500) + [remoteAcc],
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [
                Transaction(id: 1, type: .expense, amountCents: 5_000, categoryId: 1, accountId: 10, occurredAtEpochMs: 2000, note: "远端支出", createdAtEpochMs: 2000, updatedAtEpochMs: 2000),
                Transaction(id: 2, type: .refund, amountCents: 1_000, categoryId: 1, accountId: 10, occurredAtEpochMs: 2500, note: "远端退款", createdAtEpochMs: 2500, updatedAtEpochMs: 2500, relatedTransactionId: 1)
            ],
            savingsGoals: [
                SavingsGoal(id: 1, name: "旅行", targetAmountCents: 100_000, savedAmountCents: 25_000, createdAtEpochMs: 1000, updatedAtEpochMs: 3000)
            ],
            savingsContributions: [
                SavingsContribution(id: 2, goalId: 1, amountCents: 25_000, occurredAtEpochMs: 3000, createdAtEpochMs: 3000, updatedAtEpochMs: 3000)
            ]
        )

        let merged = SnapshotMerger.merge(local: local, remote: remote, nowEpochMs: 7000).mergedSnapshot
        let remappedAcc = merged.accounts.first(where: { $0.name == "远端新卡" })
        #expect(remappedAcc != nil && remappedAcc!.id != 10)
        let remoteExp = merged.transactions.first(where: { $0.note == "远端支出" })
        let remoteRef = merged.transactions.first(where: { $0.note == "远端退款" })
        #expect(remoteExp != nil && remoteExp!.id != 1)
        #expect(remoteExp?.accountId == remappedAcc?.id)
        #expect(remoteRef?.relatedTransactionId == remoteExp?.id)
        #expect(merged.savingsGoals.first?.savedAmountCents == 35_000)
        #expect(merged.attachments.isEmpty)

        // Shared room tombstone isolation + collision remapping + account balance reconciliation
        let sharedLedger = Ledger(id: 2, name: "合租账本", baseCurrencyCode: "CNY", isShared: true, sharedRoomCode: "ROOM-99")
        let localFull = BackupSnapshot(
            exportedAtEpochMs: 5000,
            accounts: DefaultSeedData.defaultAccounts(nowEpochMs: 500),
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [
                Transaction(id: 1, ledgerId: 1, type: .expense, amountCents: 3_000, categoryId: 1, accountId: 1, occurredAtEpochMs: 1000, note: "私密记录", createdAtEpochMs: 1000, updatedAtEpochMs: 1000),
                Transaction(id: 50, ledgerId: 2, type: .expense, amountCents: 2_000, categoryId: 1, accountId: 1, occurredAtEpochMs: 2000, note: "本地共享", createdAtEpochMs: 2000, updatedAtEpochMs: 2000)
            ],
            ledgers: DefaultSeedData.defaultLedgers(nowEpochMs: 500) + [sharedLedger],
            tombstones: [
                SyncTombstone(entityType: .transaction, entityKey: "99", deletedAtEpochMs: 4000, ledgerId: 1),
                SyncTombstone(entityType: .transaction, entityKey: "88", deletedAtEpochMs: 4000, ledgerId: 2)
            ],
            ledgerMembers: [
                LedgerMember(id: 1, ledgerId: 2, name: "Alice", isOwner: true, createdAtEpochMs: 1000, updatedAtEpochMs: 1000)
            ]
        )
        let extracted = SharedLedgerCalculator.extractSharedLedgerSnapshot(fullSnapshot: localFull, ledgerId: 2, nowEpochMs: 5500)
        #expect(extracted.tombstones.count == 1 && extracted.tombstones.first?.entityKey == "88")

        let remoteRoom = BackupSnapshot(
            exportedAtEpochMs: 6000,
            accounts: [],
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [
                Transaction(
                    id: 50,
                    ledgerId: 2,
                    type: .expense,
                    amountCents: 4_000,
                    categoryId: 1,
                    accountId: 1,
                    occurredAtEpochMs: 3000,
                    note: "室友共享",
                    createdAtEpochMs: 3000,
                    updatedAtEpochMs: 3000,
                    paidByMemberId: 1,
                    splits: [TransactionSplit(memberId: 1, amountCents: 4_000)]
                )
            ],
            ledgers: [sharedLedger],
            tombstones: [SyncTombstone(entityType: .transaction, entityKey: "1", deletedAtEpochMs: 5000)],
            ledgerMembers: [LedgerMember(id: 1, ledgerId: 2, name: "Bob", createdAtEpochMs: 2500, updatedAtEpochMs: 2500)]
        )
        let roomMerged = SharedLedgerCalculator.mergeSharedLedgerSnapshot(localFull: localFull, remoteRoom: remoteRoom, ledgerId: 2, nowEpochMs: 7000).mergedSnapshot
        let hasPrivate = roomMerged.transactions.contains { $0.id == 1 && $0.ledgerId == 1 && $0.note == "私密记录" }
        #expect(hasPrivate)
        #expect(roomMerged.transactions.filter { $0.ledgerId == 2 }.count == 2)
        #expect(roomMerged.ledgerMembers.filter { $0.ledgerId == 2 }.count == 2)
        let bob = roomMerged.ledgerMembers.first(where: { $0.name == "Bob" })
        let bobTx = roomMerged.transactions.first(where: { $0.note == "室友共享" })
        #expect(bob != nil && bobTx?.paidByMemberId == bob?.id && bobTx?.splits.first?.memberId == bob?.id)
        let origBal = localFull.accounts.first(where: { $0.id == 1 })!.balanceCents
        let newBal = roomMerged.accounts.first(where: { $0.id == 1 })!.balanceCents
        #expect(newBal == origBal - 4_000)
    }

    // MARK: - Step 3 Security, Data Integrity & Sync Hardening Tests

    @Test("Step 3 PinSecurityHelper uses PBKDF2-HMAC-SHA256, flags rehash, and verifies legacy v1 hashes")
    func testStep3PinSecurityHelperPbkdf2AndLegacyCompat() {
        let hash = PinSecurityHelper.hashPin("2580")
        #expect(hash != nil)
        #expect(hash?.hasPrefix("pbkdf2_sha256:120000:") == true)
        #expect(PinSecurityHelper.needsRehash(hash) == false)
        #expect(PinSecurityHelper.verifyPin("2580", storedHash: hash) == true)
        #expect(PinSecurityHelper.verifyPin("0852", storedHash: hash) == false)

        // Legacy v1 format: "<saltHex>:<sha256(saltHex:pin)>"
        let legacySalt = "00112233445566778899aabbccddeeff"
        let legacyDigest = legacySha256Hex("\(legacySalt):2580")
        let legacyHash = "\(legacySalt):\(legacyDigest)"
        #expect(PinSecurityHelper.verifyPin("2580", storedHash: legacyHash) == true)
        #expect(PinSecurityHelper.verifyPin("9999", storedHash: legacyHash) == false)
        #expect(PinSecurityHelper.needsRehash(legacyHash) == true)
        #expect(PinSecurityHelper.needsRehash(nil) == false)
    }

    private func legacySha256Hex(_ input: String) -> String {
        let digest = SHA256.hash(data: Data(input.utf8))
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    @Test("Step 3 SaifuDataStore preserves corrupt startup file, suspends persistence, and recovers on restore")
    func testStep3StartupCorruptionPreservation() throws {
        let fm = FileManager.default
        let tempDir = fm.temporaryDirectory.appendingPathComponent("saifu-corrupt-test-\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: tempDir) }

        let fileUrl = tempDir.appendingPathComponent("saifu_v3.json")
        let corruptPayload = "{not valid json at all"
        try corruptPayload.write(to: fileUrl, atomically: true, encoding: .utf8)

        let store = SaifuDataStore(storageURL: fileUrl)
        #expect(store.loadError != nil)
        #expect(store.isPersistenceSuspendedDueToLoadError == true)

        // Verify timestamped corrupt backup copy was created
        let files = try fm.contentsOfDirectory(atPath: tempDir.path)
        let backupFile = files.first { $0.hasPrefix("saifu_v3.corrupt-") && $0.hasSuffix(".json") }
        #expect(backupFile != nil)
        if let backupFile {
            let backupContents = try String(contentsOf: tempDir.appendingPathComponent(backupFile), encoding: .utf8)
            #expect(backupContents == corruptPayload)
        }

        // Mutations while suspended must NOT overwrite the original corrupt file on disk
        _ = try store.addTransaction(Transaction(
            type: .expense,
            amountCents: 1_500,
            categoryId: 1,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_000_000,
            note: "suspended write"
        ))
        let stillCorrupt = try String(contentsOf: fileUrl, encoding: .utf8)
        #expect(stillCorrupt == corruptPayload)

        // Explicit restore lifts suspension and persists valid snapshot to disk
        let cleanJson = try JsonBackupCodec.encode(DefaultSeedData.createDemoSnapshot())
        try store.restoreFromJson(cleanJson)
        #expect(store.loadError == nil)
        #expect(store.isPersistenceSuspendedDueToLoadError == false)
        let persisted = try String(contentsOf: fileUrl, encoding: .utf8)
        #expect(persisted != corruptPayload)
        let reloaded = try JsonBackupCodec.decode(persisted)
        #expect(reloaded.transactions.count == store.snapshot.transactions.count)
    }

    @Test("Step 3 SaifuDataStore applies FX-aware balance deltas on insert, update, delete, and bill import")
    func testStep3StoreFxAwareBalanceDeltas() throws {
        let store = SaifuDataStore(storageURL: nil)
        _ = try store.upsertCurrencyRate(CurrencyRate(
            currencyCode: "USD",
            displayName: "美元",
            symbol: "$",
            rateToCny: 7.20
        ))
        let usdAcc = store.upsertAccount(Account(
            name: "美元储蓄卡",
            type: .debitCard,
            balanceCents: 0,
            currencyCode: "USD"
        ))
        let cnyInitial = store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents

        // 1. $10.00 USD expense paid from CNY account 1 -> -7,200 CNY cents
        var fxExp = try store.addTransaction(Transaction(
            type: .expense,
            amountCents: 1_000,
            currencyCode: "USD",
            categoryId: 1,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_000_000
        ))
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == cnyInitial - 7_200)

        // 2. Update to $20.00 USD -> -14,400 CNY cents total
        fxExp.amountCents = 2_000
        try store.updateTransaction(fxExp)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == cnyInitial - 14_400)

        // 3. Delete expense -> CNY balance restored
        try store.deleteTransaction(id: fxExp.id)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == cnyInitial)

        // 4. $10.00 USD transfer from CNY account 1 -> USD account -> -7,200 CNY, +1,000 USD
        _ = try store.addTransaction(Transaction(
            type: .transfer,
            amountCents: 1_000,
            currencyCode: "USD",
            accountId: 1,
            toAccountId: usdAcc.id,
            occurredAtEpochMs: 1_700_000_001_000
        ))
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == cnyInitial - 7_200)
        #expect(store.snapshot.accounts.first(where: { $0.id == usdAcc.id })!.balanceCents == 1_000)

        // 5. Bill import of $5.00 USD expense into CNY account 1 -> -3,600 CNY cents
        let beforeImport = store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents
        let item = ImportedBillItem(
            externalId: "applecard:fx-1",
            source: .appleCard,
            occurredAtEpochMs: 1_700_000_002_000,
            type: .expense,
            amountCents: 500,
            counterparty: "Blue Bottle",
            description: "Latte",
            paymentMethod: "Apple Card",
            suggestedCategoryId: 1,
            suggestedCategoryName: "餐饮",
            note: "Blue Bottle",
            isDuplicate: false,
            currencyCode: "USD"
        )
        let imported = try store.importBillItems([item], accountId: 1)
        #expect(imported == 1)
        #expect(store.snapshot.accounts.first(where: { $0.id == 1 })!.balanceCents == beforeImport - 3_600)
    }

    @Test("Step 3 SaifuDataStore enforces tombstone-aware IDs, ledger-scoped tombstones, and updatedAt bumps")
    func testStep3TombstoneScopedIdsAndUpdatedAt() throws {
        let store = SaifuDataStore(storageURL: nil)

        // Tombstone-aware ID allocation prevents reusing tombstoned IDs
        var seeded = store.snapshot
        seeded.tombstones.append(contentsOf: [
            SyncTombstone(entityType: .account, entityKey: "99", deletedAtEpochMs: 1_700_000_000_000),
            SyncTombstone(entityType: .tag, entityKey: "77", deletedAtEpochMs: 1_700_000_000_000),
            SyncTombstone(entityType: .category, entityKey: "400", deletedAtEpochMs: 1_700_000_000_000),
            SyncTombstone(entityType: .ledger, entityKey: "15", deletedAtEpochMs: 1_700_000_000_000),
            SyncTombstone(entityType: .budget, entityKey: "50", deletedAtEpochMs: 1_700_000_000_000)
        ])
        store.applyMergedSnapshot(seeded)

        let nextAcc = store.upsertAccount(Account(name: "新卡", type: .debitCard))
        #expect(nextAcc.id == 100)
        let nextTag = store.upsertTag(Tag(name: "新标签"))
        #expect(nextTag.id == 78)
        let nextCat = store.upsertCategory(Category(name: "新分类", type: .expense, iconKey: "tag", colorHex: "#0F766E"))
        #expect(nextCat.id == 401)
        store.upsertBudget(yearMonth: "2026-12", categoryId: nil, limitCents: 100_000, ledgerId: 1)
        #expect(store.snapshot.budgets.last?.id == 51)

        // Create second ledger (must skip tombstoned ID 15) and verify ledgerId is captured on tombstones
        let ledger2 = try store.upsertLedger(Ledger(name: "合租账本", baseCurrencyCode: "CNY", isShared: true, sharedRoomCode: "ROOM-2"))
        #expect(ledger2.id == 16)
        let tx = try store.addTransaction(Transaction(
            ledgerId: ledger2.id,
            type: .expense,
            amountCents: 3_000,
            categoryId: 1,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_000_000
        ))
        try store.deleteTransaction(id: tx.id)
        let txTomb = store.snapshot.tombstones.first { $0.entityType == .transaction && $0.entityKey == String(tx.id) }
        #expect(txTomb?.ledgerId == ledger2.id)

        let member = try store.upsertLedgerMember(LedgerMember(ledgerId: ledger2.id, name: "室友"))
        store.deleteLedgerMember(id: member.id)
        let memTomb = store.snapshot.tombstones.first { $0.entityType == .ledgerMember && $0.entityKey == String(member.id) }
        #expect(memTomb?.ledgerId == ledger2.id)

        let goal = try store.upsertSavingsGoal(SavingsGoal(ledgerId: ledger2.id, name: "合租押金", targetAmountCents: 50_000))
        let contrib = try store.addSavingsContribution(SavingsContribution(goalId: goal.id, amountCents: 10_000, occurredAtEpochMs: 1_700_000_000_000))
        store.deleteSavingsContribution(id: contrib.id)
        let contribTomb = store.snapshot.tombstones.first { $0.entityType == .savingsContribution && $0.entityKey == String(contrib.id) }
        #expect(contribTomb?.ledgerId == ledger2.id)

        // Verify updatedAtEpochMs bumps on recurring, installment, and ledger mutations
        var rule = try store.upsertRecurringRule(RecurringRule(
            ledgerId: ledger2.id,
            name: "宽带",
            type: .expense,
            amountCents: 10_000,
            categoryId: 1,
            accountId: 1,
            frequency: .monthly,
            interval: 1,
            dayOfMonth: 1,
            startDateIso: "2026-01-01",
            nextRunDateIso: "2026-01-01",
            updatedAtEpochMs: 1
        ))
        _ = try store.executeRecurringRuleNow(ruleId: rule.id, date: CalendarDate(year: 2026, month: 1, day: 1))
        rule = store.snapshot.recurringRules.first(where: { $0.id == rule.id })!
        #expect(rule.updatedAtEpochMs > 1)

        var plan = try store.upsertInstallmentPlan(InstallmentPlan(
            ledgerId: ledger2.id,
            name: "耳机分期",
            accountId: 5,
            categoryId: 1,
            totalPrincipalCents: 30_000,
            totalPeriods: 3,
            startDateIso: "2026-01-01",
            nextDueDateIso: "2026-01-01",
            updatedAtEpochMs: 1
        ))
        _ = try store.postNextInstallmentPeriod(planId: plan.id, date: CalendarDate(year: 2026, month: 1, day: 1))
        plan = store.snapshot.installmentPlans.first(where: { $0.id == plan.id })!
        #expect(plan.updatedAtEpochMs > 1)

        try store.archiveLedger(id: ledger2.id)
        #expect(store.snapshot.ledgers.first(where: { $0.id == ledger2.id })!.updatedAtEpochMs > ledger2.updatedAtEpochMs)
    }

    @Test("Step 3 SaifuDataStore enforces reimbursement atomicity/rollback and savings goal bounds/status")
    func testStep3ReimbursementRollbackAndSavingsConsistency() throws {
        let store = SaifuDataStore(storageURL: nil)

        // 1. Reimbursement validation rejects missing receiveAccountId without mutating expense status
        let exp = try store.addTransaction(Transaction(
            type: .expense,
            amountCents: 12_000,
            categoryId: 1,
            accountId: 1,
            occurredAtEpochMs: 1_700_000_000_000,
            note: "高铁票",
            reimbursementStatus: .pending
        ))
        #expect(throws: SaifuStoreError.self) {
            _ = try store.reimburseExpenses(expenseIds: [exp.id], receiveAccountId: 9999)
        }
        #expect(store.snapshot.transactions.first(where: { $0.id == exp.id })?.reimbursementStatus == .pending)

        // 2. Reimburse succeeds, and deleting the reimbursement inflow rolls expense back to .pending
        let count = try store.reimburseExpenses(expenseIds: [exp.id], receiveAccountId: 3)
        #expect(count == 1)
        #expect(store.snapshot.transactions.first(where: { $0.id == exp.id })?.reimbursementStatus == .reimbursed)
        let inflow = store.snapshot.transactions.first { $0.relatedTransactionId == exp.id && $0.isReimbursementInflow }
        #expect(inflow != nil)
        if let inflow {
            try store.deleteTransaction(id: inflow.id)
        }
        #expect(store.snapshot.transactions.first(where: { $0.id == exp.id })?.reimbursementStatus == .pending)

        // 3. Savings goal withdrawal bounds & status synchronization
        let goal = try store.upsertSavingsGoal(SavingsGoal(name: "应急金", targetAmountCents: 10_000))
        _ = try store.addSavingsContribution(SavingsContribution(goalId: goal.id, amountCents: 6_000, occurredAtEpochMs: 1_700_000_000_000))
        #expect(store.snapshot.savingsGoals.first(where: { $0.id == goal.id })?.status == .active)

        // Withdrawal exceeding saved amount must be rejected
        #expect(throws: SaifuStoreError.self) {
            _ = try store.addSavingsContribution(SavingsContribution(goalId: goal.id, amountCents: -7_000, occurredAtEpochMs: 1_700_000_001_000))
        }
        #expect(store.snapshot.savingsGoals.first(where: { $0.id == goal.id })?.savedAmountCents == 6_000)

        // Completing the goal flips status to .completed
        let c2 = try store.addSavingsContribution(SavingsContribution(goalId: goal.id, amountCents: 4_000, occurredAtEpochMs: 1_700_000_002_000))
        #expect(store.snapshot.savingsGoals.first(where: { $0.id == goal.id })?.status == .completed)

        // Deleting the contribution that pushed it over target reverts status to .active
        store.deleteSavingsContribution(id: c2.id)
        let revertedGoal = store.snapshot.savingsGoals.first(where: { $0.id == goal.id })!
        #expect(revertedGoal.savedAmountCents == 6_000)
        #expect(revertedGoal.status == .active)

        // Raising target on a completed goal via upsert reverts status to .active
        _ = try store.addSavingsContribution(SavingsContribution(goalId: goal.id, amountCents: 4_000, occurredAtEpochMs: 1_700_000_003_000))
        var completedGoal = store.snapshot.savingsGoals.first(where: { $0.id == goal.id })!
        #expect(completedGoal.status == .completed)
        completedGoal.targetAmountCents = 20_000
        let updatedGoal = try store.upsertSavingsGoal(completedGoal)
        #expect(updatedGoal.status == .active)
    }

    // MARK: - Step 1 Domain Medium Fixes & Cross-Platform Parity Tests

    @Test("Step 1 M1-M2 BillImportParser & QuickBookkeepingParser handle HK$, NaN, multiline CSV, DST noon, and DefaultSeedData categories")
    func testStep1BillImportAndQuickBookkeepingParity() {
        let categories = DefaultSeedData.defaultCategories()
        let accounts = DefaultSeedData.defaultAccounts(nowEpochMs: 0)
        let tz = TimeZone(identifier: "America/New_York")!

        let bankCsv = """
        transaction date,description,amount,currency
        2026-03-08,"Pacific Coffee
        Central Branch","-HK$120.50",HKD
        2026-03-09,"Corrupt NaN Row","NaN",USD
        2026-03-10,"Corrupt Inf Row","Infinity",USD
        """
        let res = BillImportParser.parseCsv(rawText: bankCsv, categories: categories, existingTransactions: [], timeZone: tz)
        #expect(res.errorMessage == nil)
        #expect(res.items.count == 1)
        #expect(res.skippedCount == 2)
        #expect(res.items[0].amountCents == 12_050)
        #expect(res.items[0].currencyCode == "HKD")
        // 2026-03-08 is US DST spring-forward day; date-only anchor must still be local 12:00 noon
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        let parsedDate = Date(timeIntervalSince1970: Double(res.items[0].occurredAtEpochMs) / 1000.0)
        #expect(cal.component(.hour, from: parsedDate) == 12)
        #expect(cal.component(.minute, from: parsedDate) == 0)

        let pdfText = """
        HSBC Hong Kong Statement
        2026-04-05 香港宽带月费 -HK$288.00
        """
        let pdfRes = BillImportParser.parseBankPdfText(rawText: pdfText, categories: categories, existingTransactions: [], timeZone: tz)
        #expect(pdfRes.items.count == 1)
        #expect(pdfRes.items[0].currencyCode == "HKD")
        #expect(pdfRes.items[0].amountCents == 28_800)
        #expect(pdfRes.items[0].suggestedCategoryName == "住房")

        let rentParsed = QuickBookkeepingParser.parseQuickPhrase(phrase: "房租 3200", categories: categories, accounts: accounts)
        #expect(rentParsed?.suggestedCategoryName == "住房")
        let studyParsed = QuickBookkeepingParser.parseQuickPhrase(phrase: "买书 88", categories: categories, accounts: accounts)
        #expect(studyParsed?.suggestedCategoryName == "学习")
    }

    @Test("Step 1 M3-M8 Installment safety & FX summary, Refund currency, FX bool rejection, OCR bounds, negative rounding, and attachment hash parity")
    func testStep1DomainParitySuite() throws {
        // M3: InstallmentCalculator corrupt bounds & FX-aware summarize
        let corruptZero = InstallmentPlan(
            id: 1, name: "Corrupt0", accountId: 1, categoryId: 1,
            totalPrincipalCents: 10_000, totalPeriods: 0, completedPeriods: 0,
            feePerPeriodCents: 100, startDateIso: "bad", nextDueDateIso: "bad", status: .active
        )
        let corruptNeg = InstallmentPlan(
            id: 2, name: "CorruptNeg", accountId: 1, categoryId: 1,
            totalPrincipalCents: 10_000, totalPeriods: 3, completedPeriods: -2,
            feePerPeriodCents: 0, startDateIso: "2026-04-01", nextDueDateIso: "2026-04-01", status: .active
        )
        #expect(InstallmentCalculator.periodPrincipalCents(plan: corruptZero, periodNumber: 1) == 0)
        #expect(InstallmentCalculator.remainingPrincipalCents(plan: corruptZero) == 0)
        #expect(InstallmentCalculator.nextPeriodNumber(plan: corruptZero) == nil)
        #expect(InstallmentCalculator.remainingPrincipalCents(plan: corruptNeg) == 10_000)
        #expect(InstallmentCalculator.nextPeriodNumber(plan: corruptNeg) == 1)

        let accountsById: [Int64: Account] = [
            1: Account(id: 1, name: "人民币卡", type: .creditCard, currencyCode: "CNY"),
            2: Account(id: 2, name: "美元卡", type: .creditCard, currencyCode: "USD")
        ]
        let usdRates: [String: CurrencyRate] = [
            "USD": CurrencyRate(currencyCode: "USD", displayName: "美元", symbol: "$", rateToCny: 7.20)
        ]
        let cnyPlan = InstallmentPlan(
            id: 10, name: "CNY Plan", accountId: 1, categoryId: 1,
            totalPrincipalCents: 60_000, totalPeriods: 6, completedPeriods: 0,
            feePerPeriodCents: 0, startDateIso: "2026-04-01", nextDueDateIso: "2026-04-01"
        )
        let usdPlan = InstallmentPlan(
            id: 11, name: "USD Plan", accountId: 2, categoryId: 1,
            totalPrincipalCents: 10_000, totalPeriods: 2, completedPeriods: 0,
            feePerPeriodCents: 0, startDateIso: "2026-04-01", nextDueDateIso: "2026-04-01"
        )
        let fxSummary = InstallmentCalculator.summarize(
            [cnyPlan, usdPlan],
            accountsById: accountsById,
            rates: usdRates,
            baseCurrencyCode: "CNY"
        )
        #expect(fxSummary.activePlanCount == 2)
        #expect(fxSummary.remainingPrincipalCents == 132_000)
        #expect(fxSummary.nextPeriodTotalCents == 46_000)

        // M4: BalanceDeltaCalculator validateRefundOffset formats currency properly
        let usdExp = Transaction(
            id: 10, type: .expense, amountCents: 5_000, currencyCode: "USD",
            categoryId: 1, accountId: 1, occurredAtEpochMs: 1_700_000_000_000
        )
        let refundErr = BalanceDeltaCalculator.validateRefundOffset(
            originalExpense: usdExp, existingOffsets: [], newOffsetAmountCents: 6_000
        )
        #expect(refundErr?.contains("$50.00") == true)

        // M5: ExchangeRateParser rejects JSON booleans
        let existingRates = CurrencyConverter.defaultCurrencies()
        let fxJson = """
        {"result":"success","base_code":"CNY","rates":{"CNY":1,"USD":0.14,"JPY":true,"EUR":false}}
        """
        let fxRes = try ExchangeRateParser.parseAndMerge(rawJson: fxJson, existingRates: existingRates, providerName: "test", nowEpochMs: 1000)
        #expect(fxRes.updatedCount == 1)
        let jpyRate = fxRes.mergedRates.first(where: { $0.currencyCode == "JPY" })!
        #expect(abs(jpyRate.rateToCny - 0.048) < 0.0001)

        // M6: ReceiptOcrParser handles € / £ integer totals and rejects invalid 25:99 rollover
        let cats = DefaultSeedData.defaultCategories()
        let accs = DefaultSeedData.defaultAccounts(nowEpochMs: 0)
        let eurText = "Boulangerie Paris\n€45\n2026-04-01 25:99"
        let eurOcr = ReceiptOcrParser.parse(rawText: eurText, categories: cats, accounts: accs, timeZone: TimeZone(secondsFromGMT: 0)!)
        #expect(eurOcr?.parsed.amountCents == 4_500)
        #expect(eurOcr?.parsed.currencyCode == "EUR")
        // Invalid 25:99 falls back to date-only 12:00 UTC instead of rolling over to next day
        var utcCal = Calendar(identifier: .gregorian)
        utcCal.timeZone = TimeZone(secondsFromGMT: 0)!
        if let ts = eurOcr?.occurredAtEpochMs {
            let dt = Date(timeIntervalSince1970: Double(ts) / 1000.0)
            #expect(utcCal.component(.day, from: dt) == 1)
            #expect(utcCal.component(.hour, from: dt) == 12)
        } else {
            Issue.record("Expected date-only fallback timestamp")
        }

        // M7: CurrencyConverter symmetric half-away-from-zero rounding
        let halfRates: [String: CurrencyRate] = [
            "USD": CurrencyRate(currencyCode: "USD", displayName: "美元", symbol: "$", rateToCny: 1.5)
        ]
        #expect(CurrencyConverter.convertCents(amountCents: 5, fromCurrency: "USD", toCurrency: "CNY", rates: halfRates) == 8)
        #expect(CurrencyConverter.convertCents(amountCents: -5, fromCurrency: "USD", toCurrency: "CNY", rates: halfRates) == -8)

        // M8: SnapshotMerger extractAttachmentHash parity
        let h = String(repeating: "a", count: 64)
        #expect(SnapshotMerger.extractAttachmentHash("\(h).jpg") == h)
        #expect(SnapshotMerger.extractAttachmentHash("\(h).jpg.enc") == h)
        #expect(SnapshotMerger.extractAttachmentHash("/var/mobile/attachments/\(h).jpg/") == h)
        #expect(SnapshotMerger.extractAttachmentHash("\(h).中文") == nil)
        #expect(SnapshotMerger.extractAttachmentHash("\(h).") == nil)
        #expect(SnapshotMerger.extractAttachmentHash("\(h).a.b.c") == nil)
    }
}
