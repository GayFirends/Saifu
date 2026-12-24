import Foundation
import UserNotifications
import SaifuCore

enum NotificationManager {
    private static let dailyReminderIdentifier = "com.saifu.daily_reminder"

    static func scheduleDailyReminder(enabled: Bool, hour: Int, minute: Int) async -> Bool {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [dailyReminderIdentifier])
        guard enabled else { return true }

        do {
            let granted = try await center.requestAuthorization(options: [.alert, .sound, .badge])
            guard granted else { return false }

            let content = UNMutableNotificationContent()
            content.title = "财簿记账提醒"
            content.body = "花 3 秒钟记录今日收支，让每笔消费清晰可见。"
            content.sound = .default

            var dateComponents = DateComponents()
            dateComponents.hour = hour
            dateComponents.minute = minute
            let trigger = UNCalendarNotificationTrigger(dateMatching: dateComponents, repeats: true)
            let request = UNNotificationRequest(identifier: dailyReminderIdentifier, content: content, trigger: trigger)
            try await center.add(request)
            return true
        } catch {
            return false
        }
    }

    static func scheduleCreditCardReminders(
        statuses: [CreditCardStatus],
        rates: [String: CurrencyRate] = [:]
    ) async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        let oldCardIds = pending.map(\.identifier).filter { $0.hasPrefix("com.saifu.cc_repay_") }
        center.removePendingNotificationRequests(withIdentifiers: oldCardIds)

        let toRemind = statuses.filter { $0.account.reminderEnabled && $0.account.repaymentDay != nil }
        guard !toRemind.isEmpty else { return }

        guard let granted = try? await center.requestAuthorization(options: [.alert, .sound]), granted else { return }

        for status in toRemind {
            guard let repayDate = status.nextRepaymentDate else { continue }
            let remindDate = repayDate.addingDays(-min(max(status.account.reminderDaysBefore, 0), 15))
            let content = UNMutableNotificationContent()
            content.title = "信用卡还款提醒"
            let amountText = CurrencyConverter.formatCents(
                status.usedCreditCents,
                currencyCode: status.account.currencyCode,
                rates: rates
            )
            content.body = "\(status.account.name)将于 \(repayDate.month)月\(repayDate.day)日到期还款，当前待还 \(amountText)。"
            content.sound = .default

            var comps = DateComponents()
            comps.year = remindDate.year
            comps.month = remindDate.month
            comps.day = remindDate.day
            comps.hour = 9
            comps.minute = 30
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            let req = UNNotificationRequest(
                identifier: "com.saifu.cc_repay_\(status.account.id)",
                content: content,
                trigger: trigger
            )
            try? await center.add(req)
        }
    }
}
