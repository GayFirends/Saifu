import Foundation

public enum ExchangeRateParseError: Error, LocalizedError {
    case invalidJson
    case apiErrorStatus(String)
    case missingRates
    case missingBaseCny
    case noMatchingCurrencies

    public var errorDescription: String? {
        switch self {
        case .invalidJson: return "汇率接口返回的数据不是有效的 JSON"
        case .apiErrorStatus(let s): return "汇率接口返回异常状态：\(s)"
        case .missingRates: return "汇率响应缺少 rates 字段"
        case .missingBaseCny: return "汇率响应缺少基准货币 CNY"
        case .noMatchingCurrencies: return "未能匹配到任何需要更新的币种汇率"
        }
    }
}

public enum ExchangeRateParser {

    public static func parseAndMerge(
        rawJson: String,
        existingRates: [CurrencyRate],
        providerName: String = "Online FX",
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> ExchangeRateRefreshResult {
        guard let data = rawJson.data(using: .utf8),
              let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw ExchangeRateParseError.invalidJson
        }

        if let resultStatus = root["result"] as? String,
           resultStatus.lowercased() != "success" {
            throw ExchangeRateParseError.apiErrorStatus(resultStatus)
        }

        let baseCode = ((root["base_code"] as? String) ?? (root["base"] as? String) ?? CurrencyConverter.defaultCurrency)
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .uppercased()
        let sourceDate = ((root["date"] as? String) ?? (root["time_last_update_utc"] as? String))?
            .trimmingCharacters(in: .whitespacesAndNewlines)

        guard let ratesDict = root["rates"] as? [String: Any] else {
            throw ExchangeRateParseError.missingRates
        }

        var apiRates: [String: Double] = [baseCode: 1.0]
        for (k, v) in ratesDict {
            if let num = v as? NSNumber, CFGetTypeID(num) != CFBooleanGetTypeID() {
                let d = num.doubleValue
                if d.isFinite && d > 0.0 {
                    apiRates[k.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()] = d
                }
            }
        }

        guard let cnyPerBase = apiRates[CurrencyConverter.defaultCurrency] else {
            throw ExchangeRateParseError.missingBaseCny
        }

        let seedList = existingRates.isEmpty
            ? CurrencyConverter.defaultCurrencies(nowEpochMs: nowEpochMs)
            : existingRates

        var updatedCount = 0
        let merged: [CurrencyRate] = seedList.map { existing in
            let code = existing.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if code == CurrencyConverter.defaultCurrency {
                return CurrencyRate(
                    currencyCode: code,
                    displayName: existing.displayName,
                    symbol: existing.symbol,
                    rateToCny: 1.0,
                    updatedAtEpochMs: nowEpochMs
                )
            }
            if let perBase = apiRates[code], perBase.isFinite && perBase > 0.0 {
                let rawRate = cnyPerBase / perBase
                if rawRate.isFinite && rawRate > 0.0 {
                    let rateToCny = (rawRate * 1_000_000.0).rounded() / 1_000_000.0
                    if rateToCny > 0.0 {
                        updatedCount += 1
                        return CurrencyRate(
                            currencyCode: code,
                            displayName: existing.displayName,
                            symbol: existing.symbol,
                            rateToCny: rateToCny,
                            updatedAtEpochMs: nowEpochMs
                        )
                    }
                }
            }
            return existing
        }

        guard updatedCount > 0 else {
            throw ExchangeRateParseError.noMatchingCurrencies
        }

        return ExchangeRateRefreshResult(
            providerName: providerName,
            updatedCount: updatedCount,
            mergedRates: merged,
            refreshedAtEpochMs: nowEpochMs,
            sourceDate: sourceDate
        )
    }
}
