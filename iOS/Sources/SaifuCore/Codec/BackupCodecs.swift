import Foundation

public enum CsvBackupCodec {
    private static let utf8Bom = "\u{FEFF}"

    public static func exportTransactionsCsv(
        transactions: [Transaction],
        categories: [Category],
        accounts: [Account],
        timeZone: TimeZone = .current,
        tags: [Tag] = []
    ) -> String {
        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let accountMap = Dictionary(accounts.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let tagMap = Dictionary(tags.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })

        let formatter = DateFormatter()
        formatter.dateFormat = "yyyy-MM-dd HH:mm"
        formatter.timeZone = timeZone
        formatter.locale = Locale(identifier: "en_US_POSIX")

        var lines: [String] = []
        lines.append("ID,日期时间,类型,分类,金额(元),账户,转入账户,币种,备注,标签,报销状态")

        for tx in transactions.sorted(by: { $0.occurredAtEpochMs > $1.occurredAtEpochMs }) {
            let date = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            let dt = formatter.string(from: date)
            let typeLabel: String
            switch tx.type {
            case .expense: typeLabel = "支出"
            case .income: typeLabel = "收入"
            case .transfer: typeLabel = "转账"
            case .refund: typeLabel = tx.isReimbursementInflow ? "报销入账" : "退款"
            }

            let catName: String
            if tx.type == .transfer {
                catName = "转账"
            } else if let catId = tx.categoryId, let cat = categoryMap[catId] {
                if let parentId = cat.parentId, let parent = categoryMap[parentId] {
                    catName = "\(parent.name)/\(cat.name)"
                } else {
                    catName = cat.name
                }
            } else {
                catName = "未分类"
            }

            let amountStr = MoneyFormatter.formatPlainYuan(tx.amountCents)
            let accName = accountMap[tx.accountId]?.name ?? ""
            let toAccName = tx.toAccountId.flatMap { accountMap[$0]?.name } ?? ""
            let tagNames = tx.tagIds.compactMap { tagMap[$0]?.name }.joined(separator: "|")
            let reimbLabel: String
            switch tx.reimbursementStatus {
            case .none: reimbLabel = ""
            case .pending: reimbLabel = "待报销"
            case .reimbursed: reimbLabel = "已报销"
            }

            let fields = [
                String(tx.id),
                dt,
                typeLabel,
                catName,
                amountStr,
                accName,
                toAccName,
                tx.currencyCode,
                tx.note,
                tagNames,
                reimbLabel
            ]
            lines.append(fields.map(escapeCsv).joined(separator: ","))
        }

        return utf8Bom + lines.joined(separator: "\n") + "\n"
    }

    public static func escapeCsv(_ field: String) -> String {
        let needsQuote = field.contains(",") || field.contains("\"") || field.contains("\n") || field.contains("\r")
        guard needsQuote else { return field }
        return "\"" + field.replacingOccurrences(of: "\"", with: "\"\"") + "\""
    }
}

public enum BackupCodecError: Error, LocalizedError {
    case unsupportedSchemaVersion(Int)
    case invalidUtf8

    public var errorDescription: String? {
        switch self {
        case .unsupportedSchemaVersion(let v):
            return "不支持的备份格式版本：v\(v)（当前支持 v1-v\(BackupSnapshot.currentSchemaVersion)）"
        case .invalidUtf8:
            return "备份文件编码无效（非 UTF-8）"
        }
    }
}

public enum JsonBackupCodec {

    public static func encode(_ snapshot: BackupSnapshot) throws -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        let data = try encoder.encode(snapshot)
        guard let str = String(data: data, encoding: .utf8) else {
            throw BackupCodecError.invalidUtf8
        }
        return str
    }

    public static func decode(_ rawJson: String) throws -> BackupSnapshot {
        guard let data = rawJson.data(using: .utf8) else {
            throw BackupCodecError.invalidUtf8
        }
        let decoder = JSONDecoder()
        let snapshot = try decoder.decode(BackupSnapshot.self, from: data)
        guard (1...BackupSnapshot.currentSchemaVersion).contains(snapshot.schemaVersion) else {
            throw BackupCodecError.unsupportedSchemaVersion(snapshot.schemaVersion)
        }
        return snapshot
    }
}
