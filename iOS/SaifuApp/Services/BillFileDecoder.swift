import Foundation
import CoreFoundation

/// Smart text decoder for WeChat Pay (UTF-8 / UTF-8 BOM) and Alipay (GB18030 / GBK) exported CSV files.
enum BillFileDecoder {

    enum DecoderError: LocalizedError {
        case cannotAccessFile
        case emptyFile

        var errorDescription: String? {
            switch self {
            case .cannotAccessFile: return "无法读取所选文件，请确认文件权限后重试"
            case .emptyFile: return "所选账单文件为空"
            }
        }
    }

    static func readFile(at url: URL) throws -> String {
        let accessed = url.startAccessingSecurityScopedResource()
        defer {
            if accessed {
                url.stopAccessingSecurityScopedResource()
            }
        }
        guard let data = try? Data(contentsOf: url) else {
            throw DecoderError.cannotAccessFile
        }
        guard !data.isEmpty else {
            throw DecoderError.emptyFile
        }
        return decodeSmart(data)
    }

    static func decodeSmart(_ data: Data) -> String {
        // 1. Explicit UTF-8 BOM (EF BB BF)
        if data.count >= 3, data[0] == 0xEF, data[1] == 0xBB, data[2] == 0xBF {
            let sliced = data.dropFirst(3)
            if let str = String(data: sliced, encoding: .utf8) {
                return str
            }
        }

        // 2. Explicit UTF-16 BOM
        if data.count >= 2,
           (data[0] == 0xFF && data[1] == 0xFE) || (data[0] == 0xFE && data[1] == 0xFF),
           let str = String(data: data, encoding: .utf16) {
            return str
        }

        // 3. Strict UTF-8 (Swift's String(data:encoding:.utf8) rejects invalid UTF-8 byte sequences)
        if let utf8 = String(data: data, encoding: .utf8), !utf8.contains("\u{FFFD}") {
            return utf8
        }

        // 4. GB18030 (strict superset of GBK & GB2312 — standard for Alipay CSV exports)
        let gb18030CF = CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)
        let gb18030NS = CFStringConvertEncodingToNSStringEncoding(gb18030CF)
        let gb18030Encoding = String.Encoding(rawValue: gb18030NS)
        if let gbText = String(data: data, encoding: gb18030Encoding) {
            return gbText
        }

        // 5. Fallback lossy UTF-8
        return String(decoding: data, as: UTF8.self)
    }
}
