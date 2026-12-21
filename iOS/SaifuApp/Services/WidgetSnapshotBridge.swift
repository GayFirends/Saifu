import Foundation
import SaifuCore
#if canImport(WidgetKit)
import WidgetKit
#endif

/// Shared file bridge between the main Saifu app and the SaifuWidget extension.
/// Prefers the App Group container (`group.com.saifu.shared`) and falls back to Documents
/// so unsigned simulator/macOS builds still persist snapshots cleanly.
enum WidgetSnapshotBridge {
    static let appGroupId = "group.com.saifu.shared"
    static let fileName = "saifu_widget_snapshot.json"

    private static var containerURLs: [URL] {
        var urls: [URL] = []
        if let groupUrl = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroupId) {
            urls.append(groupUrl.appendingPathComponent(fileName))
        }
        if let docsUrl = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
            urls.append(docsUrl.appendingPathComponent(fileName))
        }
        return urls
    }

    static func write(_ snapshot: WidgetLedgerSnapshot) {
        let encoder = JSONEncoder()
        guard let data = try? encoder.encode(snapshot) else { return }
        for url in containerURLs {
            try? data.write(to: url, options: .atomic)
        }
        #if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }

    static func read() -> WidgetLedgerSnapshot {
        let decoder = JSONDecoder()
        for url in containerURLs {
            if let data = try? Data(contentsOf: url),
               let decoded = try? decoder.decode(WidgetLedgerSnapshot.self, from: data) {
                return decoded
            }
        }
        let nowYM = YearMonthKey.from(date: Date())
        return WidgetLedgerSnapshot(
            ledgerName: "日常账本",
            baseCurrencyCode: CurrencyConverter.defaultCurrency,
            currencySymbol: "¥",
            monthTitle: nowYM.displayTitle,
            monthlyExpenseCents: 0,
            monthlyIncomeCents: 0,
            monthlyBalanceCents: 0,
            pendingReimbursementCount: 0,
            updatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }
}
