import SwiftUI

enum SaifuTheme {
    static let brandPrimary = Color(hex: "#0F766E")
    static let expenseColor = Color(hex: "#E11D48")
    static let incomeColor = Color(hex: "#059669")
    static let transferColor = Color(hex: "#2563EB")
    static let warningColor = Color(hex: "#D97706")

    /// 1:1 SF Symbols mapping for cross-platform `iconKey` shared with Android
    static func sfSymbol(for iconKey: String) -> String {
        switch iconKey {
        case "food": return "fork.knife"
        case "coffee": return "cup.and.saucer.fill"
        case "transport": return "tram.fill"
        case "shopping": return "bag.fill"
        case "daily": return "basket.fill"
        case "housing": return "house.fill"
        case "entertainment": return "gamecontroller.fill"
        case "medical": return "cross.case.fill"
        case "education": return "book.fill"
        case "phone": return "iphone"
        case "travel": return "airplane"
        case "gift": return "gift.fill"
        case "salary": return "banknote.fill"
        case "bonus": return "star.circle.fill"
        case "investment": return "chart.line.uptrend.xyaxis"
        case "parttime": return "briefcase.fill"
        case "redpacket": return "envelope.fill"
        case "wechat": return "message.fill"
        case "alipay": return "qrcode"
        case "bank": return "building.columns.fill"
        case "cash": return "yensign.circle.fill"
        case "credit_card": return "creditcard.fill"
        case "wallet": return "wallet.pass.fill"
        default: return "tag.fill"
        }
    }
}

extension Color {
    init(hex: String) {
        let cleaned = hex.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
        var int: UInt64 = 0
        Scanner(string: cleaned).scanHexInt64(&int)
        let r, g, b: UInt64
        if cleaned.count == 6 {
            (r, g, b) = ((int >> 16) & 0xFF, (int >> 8) & 0xFF, int & 0xFF)
        } else {
            (r, g, b) = (15, 118, 110)
        }
        self.init(
            .sRGB,
            red: Double(r) / 255.0,
            green: Double(g) / 255.0,
            blue: Double(b) / 255.0,
            opacity: 1.0
        )
    }
}
