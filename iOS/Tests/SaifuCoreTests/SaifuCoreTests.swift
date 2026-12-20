import Foundation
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
}
