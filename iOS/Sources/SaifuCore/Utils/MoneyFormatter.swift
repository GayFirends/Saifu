import Foundation

public enum MoneyFormatter {

    public static func formatCents(
        _ cents: Int64,
        currencySymbol: String = "¥",
        showPlus: Bool = false
    ) -> String {
        let sign: String
        if cents < 0 {
            sign = "-"
        } else if cents > 0 && showPlus {
            sign = "+"
        } else {
            sign = ""
        }
        let absVal = cents == Int64.min ? UInt64(Int64.max) + 1 : UInt64(abs(cents))
        let yuan = absVal / 100
        let fen = absVal % 100
        let yuanGrouped = groupThousands(yuan)
        let fenPadded = String(format: "%02llu", fen)
        return "\(sign)\(currencySymbol)\(yuanGrouped).\(fenPadded)"
    }

    public static func formatPlainYuan(_ cents: Int64) -> String {
        let sign = cents < 0 ? "-" : ""
        let absVal = cents == Int64.min ? UInt64(Int64.max) + 1 : UInt64(abs(cents))
        let yuan = absVal / 100
        let fen = absVal % 100
        return "\(sign)\(yuan).\(String(format: "%02llu", fen))"
    }

    public static func formatEditableYuan(_ cents: Int64) -> String {
        let absVal = cents == Int64.min ? UInt64(Int64.max) + 1 : UInt64(abs(cents))
        let yuan = absVal / 100
        let fen = absVal % 100
        if fen == 0 {
            return "\(yuan)"
        } else if fen % 10 == 0 {
            return "\(yuan).\(fen / 10)"
        } else {
            return "\(yuan).\(String(format: "%02llu", fen))"
        }
    }

    public static func formatCompact(_ cents: Int64) -> String {
        let sign = cents < 0 ? "-" : ""
        let absVal = abs(cents)
        if absVal >= 100_000_000 {
            let wan = Double(absVal) / 1_000_000.0
            return "\(sign)\(String(format: "%.1f", wan))万"
        } else if absVal >= 1_000_000 {
            let k = Double(absVal) / 100_000.0
            return "\(sign)\(String(format: "%.1f", k))k"
        } else if absVal % 100 == 0 {
            return "\(sign)\(absVal / 100)"
        } else {
            return "\(sign)\(absVal / 100).\(String(format: "%02lld", absVal % 100))"
        }
    }

    public static func parseYuanToCents(_ raw: String) -> Int64? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let negative = trimmed.hasPrefix("-")
        let unsigned: String
        if negative || trimmed.hasPrefix("+") {
            unsigned = String(trimmed.dropFirst())
        } else {
            unsigned = trimmed
        }
        guard !unsigned.isEmpty else { return nil }

        let parts = unsigned.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count <= 2 else { return nil }

        let intPartStr = String(parts[0])
        guard !intPartStr.isEmpty,
              intPartStr.allSatisfy({ $0.isASCII && $0.isNumber }),
              intPartStr.count <= 10 else {
            return nil
        }

        let fracPartStr = parts.count == 2 ? String(parts[1]) : ""
        guard fracPartStr.count <= 2,
              fracPartStr.allSatisfy({ $0.isASCII && $0.isNumber }) else {
            return nil
        }

        guard let yuan = Int64(intPartStr) else { return nil }
        let fen: Int64
        switch fracPartStr.count {
        case 0:
            fen = 0
        case 1:
            guard let d = Int64(fracPartStr) else { return nil }
            fen = d * 10
        case 2:
            guard let d = Int64(fracPartStr) else { return nil }
            fen = d
        default:
            return nil
        }

        let total = yuan * 100 + fen
        return negative ? -total : total
    }

    private static func groupThousands(_ value: UInt64) -> String {
        let str = String(value)
        guard str.count > 3 else { return str }
        var result = ""
        let firstGroup = str.count % 3
        let chars = Array(str)
        if firstGroup > 0 {
            result.append(contentsOf: chars[0..<firstGroup])
            result.append(",")
        }
        var idx = firstGroup
        while idx < chars.count {
            let end = min(idx + 3, chars.count)
            result.append(contentsOf: chars[idx..<end])
            idx = end
            if idx < chars.count {
                result.append(",")
            }
        }
        return result
    }
}
