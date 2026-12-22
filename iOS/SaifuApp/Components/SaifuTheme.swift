import SwiftUI
import UniformTypeIdentifiers

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

// MARK: - Cross-Platform Apple HIG Design Tokens

enum SaifuTheme {
    /// Brand identity: Deep Pine Teal (light) / Luminous Mint Teal (dark)
    static let brandPrimary = Color.adaptive(light: "#0D7A6F", dark: "#2DD4BF")
    static let expenseColor = Color.adaptive(light: "#D9304F", dark: "#FB7185")
    static let incomeColor = Color.adaptive(light: "#0E8A5F", dark: "#34D399")
    static let transferColor = Color.adaptive(light: "#2563EB", dark: "#60A5FA")
    static let warningColor = Color.adaptive(light: "#C27803", dark: "#FBBF24")

    // MARK: Semantic System Surfaces (iOS / iPadOS / macOS)

    static var windowBackground: Color {
        #if os(macOS)
        Color(nsColor: .windowBackgroundColor)
        #else
        Color(uiColor: .systemGroupedBackground)
        #endif
    }

    static var cardSurface: Color {
        #if os(macOS)
        Color(nsColor: .controlBackgroundColor)
        #else
        Color(uiColor: .secondarySystemGroupedBackground)
        #endif
    }

    static var elevatedSurface: Color {
        #if os(macOS)
        Color(nsColor: .textBackgroundColor)
        #else
        Color(uiColor: .systemBackground)
        #endif
    }

    static var controlFill: Color {
        #if os(macOS)
        Color(nsColor: .quaternaryLabelColor).opacity(0.45)
        #else
        Color(uiColor: .secondarySystemFill)
        #endif
    }

    static var subtleFill: Color {
        #if os(macOS)
        Color(nsColor: .quaternaryLabelColor).opacity(0.25)
        #else
        Color(uiColor: .tertiarySystemFill)
        #endif
    }

    static var separatorColor: Color {
        #if os(macOS)
        Color(nsColor: .separatorColor)
        #else
        Color(uiColor: .separator)
        #endif
    }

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
        case "ledger", "book": return "book.closed.fill"
        case "family": return "figure.2.and.child.holdinghands"
        case "business": return "briefcase.fill"
        case "heart": return "heart.fill"
        case "car": return "car.fill"
        case "pet": return "pawprint.fill"
        case "star": return "star.fill"
        case "savings", "piggy": return "banknote.fill"
        case "wishlist", "target", "goal": return "target"
        case "people", "shared": return "person.2.fill"
        case "laptop": return "laptopcomputer"
        case "home": return "house.fill"
        default: return "tag.fill"
        }
    }
}

// MARK: - Adaptive Color & Cross-Platform View Modifiers

extension Color {
    init(hex: String) {
        let (r, g, b) = Self.rgbComponents(hex: hex)
        self.init(.sRGB, red: r, green: g, blue: b, opacity: 1.0)
    }

    static func adaptive(light lightHex: String, dark darkHex: String) -> Color {
        let l = rgbComponents(hex: lightHex)
        let d = rgbComponents(hex: darkHex)
        #if canImport(UIKit)
        return Color(uiColor: UIColor { trait in
            let c = trait.userInterfaceStyle == .dark ? d : l
            return UIColor(red: c.0, green: c.1, blue: c.2, alpha: 1.0)
        })
        #elseif canImport(AppKit)
        return Color(nsColor: NSColor(name: nil) { appearance in
            let isDark = appearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
            let c = isDark ? d : l
            return NSColor(srgbRed: c.0, green: c.1, blue: c.2, alpha: 1.0)
        })
        #else
        return Color(.sRGB, red: l.0, green: l.1, blue: l.2, opacity: 1.0)
        #endif
    }

    private static func rgbComponents(hex: String) -> (Double, Double, Double) {
        let cleaned = hex.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
        var int: UInt64 = 0
        Scanner(string: cleaned).scanHexInt64(&int)
        if cleaned.count == 6 {
            return (
                Double((int >> 16) & 0xFF) / 255.0,
                Double((int >> 8) & 0xFF) / 255.0,
                Double(int & 0xFF) / 255.0
            )
        }
        return (13.0 / 255.0, 122.0 / 255.0, 111.0 / 255.0)
    }
}

extension View {
    @ViewBuilder
    func saifuGroupedListStyle() -> some View {
        #if os(iOS)
        self.listStyle(.insetGrouped)
        #else
        self.listStyle(.inset)
        #endif
    }

    @ViewBuilder
    func saifuInlineNavigationTitle() -> some View {
        #if os(iOS)
        self.navigationBarTitleDisplayMode(.inline)
        #else
        self
        #endif
    }

    @ViewBuilder
    func saifuDecimalKeyboard() -> some View {
        #if os(iOS)
        self.keyboardType(.decimalPad)
        #else
        self
        #endif
    }

    @ViewBuilder
    func saifuNumericPunctuationKeyboard() -> some View {
        #if os(iOS)
        self.keyboardType(.numbersAndPunctuation)
        #else
        self
        #endif
    }

    @ViewBuilder
    func saifuMacSheetFrame(width: CGFloat = 460, height: CGFloat = 620) -> some View {
        #if os(macOS)
        self.frame(minWidth: width, idealWidth: width + 40, minHeight: height, idealHeight: height + 20)
        #else
        self
        #endif
    }
}

// MARK: - Native FileDocument Types for .fileExporter / .fileImporter

struct SaifuTextDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json, .commaSeparatedText, .plainText] }

    var text: String

    init(text: String = "") {
        self.text = text
    }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents,
              let string = String(data: data, encoding: .utf8) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        self.text = string
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}
