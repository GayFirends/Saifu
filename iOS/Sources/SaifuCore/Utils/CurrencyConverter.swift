import Foundation

public enum CurrencyConverter {
    public static let defaultCurrency = "CNY"

    public static func defaultCurrencies(nowEpochMs: Int64 = 0) -> [CurrencyRate] {
        [
            CurrencyRate(currencyCode: "CNY", displayName: "人民币", symbol: "¥", rateToCny: 1.0, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "USD", displayName: "美元", symbol: "$", rateToCny: 7.25, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "HKD", displayName: "港币", symbol: "HK$", rateToCny: 0.93, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "JPY", displayName: "日元", symbol: "JP¥", rateToCny: 0.048, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "EUR", displayName: "欧元", symbol: "€", rateToCny: 7.85, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "GBP", displayName: "英镑", symbol: "£", rateToCny: 9.15, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "SGD", displayName: "新加坡元", symbol: "S$", rateToCny: 5.40, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "AUD", displayName: "澳元", symbol: "A$", rateToCny: 4.75, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "CAD", displayName: "加元", symbol: "C$", rateToCny: 5.20, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "KRW", displayName: "韩元", symbol: "₩", rateToCny: 0.0052, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "TWD", displayName: "新台币", symbol: "NT$", rateToCny: 0.225, updatedAtEpochMs: nowEpochMs)
        ]
    }

    private static let fallbackRateMap: [String: CurrencyRate] = {
        Dictionary(uniqueKeysWithValues: defaultCurrencies().map { ($0.currencyCode, $0) })
    }()

    public static func rateToCny(currencyCode: String, rates: [String: CurrencyRate] = [:]) -> Double {
        let code = currencyCode.uppercased()
        if code == defaultCurrency { return 1.0 }
        if let custom = rates[code]?.rateToCny, custom > 0 { return custom }
        if let fallback = fallbackRateMap[code]?.rateToCny, fallback > 0 { return fallback }
        return 1.0
    }

    public static func symbol(for currencyCode: String, rates: [String: CurrencyRate] = [:]) -> String {
        let code = currencyCode.uppercased()
        if let rate = rates[code] { return rate.symbol }
        if let fallback = fallbackRateMap[code] { return fallback.symbol }
        return "\(code) "
    }

    public static func convertCents(
        amountCents: Int64,
        fromCurrency: String,
        toCurrency: String = defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> Int64 {
        let from = fromCurrency.uppercased()
        let to = toCurrency.uppercased()
        if from == to || amountCents == 0 { return amountCents }
        let fromRate = rateToCny(currencyCode: from, rates: rates)
        let toRate = rateToCny(currencyCode: to, rates: rates)
        guard toRate > 0 else { return amountCents }
        let converted = Double(amountCents) * fromRate / toRate
        guard converted.isFinite else { return amountCents }
        return Int64(converted.rounded(.toNearestOrAwayFromZero))
    }

    public static func formatCents(
        _ amountCents: Int64,
        currencyCode: String = defaultCurrency,
        rates: [String: CurrencyRate] = [:],
        showPlus: Bool = false
    ) -> String {
        let sym = symbol(for: currencyCode, rates: rates)
        let isNeg = amountCents < 0
        let absVal: UInt64 = amountCents == Int64.min ? UInt64(Int64.max) + 1 : UInt64(abs(amountCents))
        let yuan = absVal / 100
        let fen = absVal % 100

        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.groupingSeparator = ","
        let wholeStr = formatter.string(from: NSNumber(value: yuan)) ?? "\(yuan)"
        let sign: String
        if isNeg {
            sign = "-"
        } else if showPlus && amountCents > 0 {
            sign = "+"
        } else {
            sign = ""
        }
        return "\(sign)\(sym)\(wholeStr).\(String(format: "%02llu", fen))"
    }
}
