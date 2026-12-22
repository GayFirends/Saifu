import Foundation
import SaifuCore

enum ExchangeRateSyncError: LocalizedError {
    case httpError(String, Int)
    case emptyBody(String)
    case allProvidersFailed(String)

    var errorDescription: String? {
        switch self {
        case .httpError(let provider, let code):
            return "\(provider) 返回异常状态 (HTTP \(code))"
        case .emptyBody(let provider):
            return "\(provider) 返回空响应"
        case .allProvidersFailed(let detail):
            return "在线汇率刷新失败，已继续使用本地离线汇率（\(detail)）"
        }
    }
}

/// Live public no-key exchange rate client anchored to CNY, matching Android `ExchangeRateSyncClient`.
/// Primary: ExchangeRate-API Open Access (https://open.er-api.com/v6/latest/CNY)
/// Fallback: Frankfurter / ECB (https://api.frankfurter.app/latest?from=CNY)
enum ExchangeRateSyncClient {
    private struct Provider {
        let name: String
        let url: String
    }

    private static let providers: [Provider] = [
        Provider(name: "ExchangeRate-API", url: "https://open.er-api.com/v6/latest/CNY"),
        Provider(name: "Frankfurter (ECB)", url: "https://api.frankfurter.app/latest?from=CNY")
    ]

    private static let session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 10
        cfg.timeoutIntervalForResource = 15
        return URLSession(configuration: cfg)
    }()

    static func fetchAndMerge(
        existingRates: [CurrencyRate],
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) async throws -> ExchangeRateRefreshResult {
        var lastError: Error?

        for provider in providers {
            do {
                guard let url = URL(string: provider.url) else { continue }
                var req = URLRequest(url: url)
                req.httpMethod = "GET"
                req.setValue("Saifu-Apple/5.0", forHTTPHeaderField: "User-Agent")
                req.setValue("application/json", forHTTPHeaderField: "Accept")

                let (data, response) = try await session.data(for: req)
                guard let http = response as? HTTPURLResponse else {
                    throw ExchangeRateSyncError.emptyBody(provider.name)
                }
                guard (200...299).contains(http.statusCode) else {
                    throw ExchangeRateSyncError.httpError(provider.name, http.statusCode)
                }
                guard !data.isEmpty, let rawJson = String(data: data, encoding: .utf8) else {
                    throw ExchangeRateSyncError.emptyBody(provider.name)
                }

                return try ExchangeRateParser.parseAndMerge(
                    rawJson: rawJson,
                    existingRates: existingRates,
                    providerName: provider.name,
                    nowEpochMs: nowEpochMs
                )
            } catch {
                lastError = error
            }
        }

        throw ExchangeRateSyncError.allProvidersFailed(
            lastError?.localizedDescription ?? "网络不可用"
        )
    }
}
