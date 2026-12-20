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
            CurrencyRate(currencyCode: "TWD", displayName: "新台币", symbol: "NT$", rateToCny: 0.22, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "SGD", displayName: "新加坡元", symbol: "S$", rateToCny: 5.38, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "AUD", displayName: "澳元", symbol: "A$", rateToCny: 4.72, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "CAD", displayName: "加元", symbol: "C$", rateToCny: 5.20, updatedAtEpochMs: nowEpochMs),
            CurrencyRate(currencyCode: "KRW", displayName: "韩元", symbol: "₩", rateToCny: 0.0052, updatedAtEpochMs: nowEpochMs)
        ]
    }

    public static func symbol(for currencyCode: String, rates: [String: CurrencyRate] = [:]) -> String {
        if let rate = rates[currencyCode] {
            return rate.symbol
        }
        switch currencyCode.uppercased() {
        case "CNY": return "¥"
        case "USD": return "$"
        case "HKD": return "HK$"
        case "JPY": return "JP¥"
        case "EUR": return "€"
        case "GBP": return "£"
        default: return currencyCode
        }
    }

    public static func convertCents(
        amountCents: Int64,
        fromCurrency: String,
        toCurrency: String = defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> Int64 {
        if fromCurrency == toCurrency { return amountCents }
        let fromRate = rates[fromCurrency]?.rateToCny ?? 1.0
        let toRate = rates[toCurrency]?.rateToCny ?? 1.0
        guard toRate > 0 else { return amountCents }
        let converted = Double(amountCents) * (fromRate / toRate)
        return Int64(converted.rounded())
    }
}
