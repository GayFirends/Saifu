import Foundation
import Vision
import PDFKit
import CoreGraphics
import ImageIO

enum VisionReceiptOcrError: LocalizedError {
    case invalidImageData
    case unreadablePdf
    case noTextDetected

    var errorDescription: String? {
        switch self {
        case .invalidImageData:
            return "无法解析所选图片，请更换清晰的小票或账单截图重试。"
        case .unreadablePdf:
            return "无法打开该 PDF 文件，请确认文件未加密且未损坏。"
        case .noTextDetected:
            return "未在图片或文档中识别到可读文字。"
        }
    }
}

/// 100% on-device Apple Vision + PDFKit text extraction service.
/// Supports iOS 17+ and macOS 14+ without sending any data off-device.
enum VisionReceiptOcrService {

    /// Recognizes multi-line text from raw image data (JPEG/PNG/HEIC), respecting EXIF orientation.
    static func recognizeText(from imageData: Data) async throws -> String {
        try await Task.detached(priority: .userInitiated) {
            guard let source = CGImageSourceCreateWithData(imageData as CFData, nil),
                  let cgImage = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
                throw VisionReceiptOcrError.invalidImageData
            }
            let orientation = exifOrientation(from: source)
            return try performVisionOcr(cgImage: cgImage, orientation: orientation)
        }.value
    }

    /// Recognizes multi-line text from a `CGImage`.
    static func recognizeText(
        from cgImage: CGImage,
        orientation: CGImagePropertyOrientation = .up
    ) async throws -> String {
        try await Task.detached(priority: .userInitiated) {
            try performVisionOcr(cgImage: cgImage, orientation: orientation)
        }.value
    }

    /// Extracts text from a bank statement PDF on-device:
    /// uses fast native `PDFKit` text extraction first, and automatically falls back
    /// to rendering scanned/image-only pages and running Apple Vision OCR.
    static func extractPdfText(at url: URL, maxPages: Int = 20) async throws -> String {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }
        let pdfData = try Data(contentsOf: url)

        return try await Task.detached(priority: .userInitiated) {
            guard let document = PDFDocument(data: pdfData), document.pageCount > 0 else {
                throw VisionReceiptOcrError.unreadablePdf
            }
            let pageLimit = min(document.pageCount, max(maxPages, 1))
            var pageTexts: [String] = []

            for pageIndex in 0..<pageLimit {
                guard let page = document.page(at: pageIndex) else { continue }
                let nativeText = (page.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                let compactCount = nativeText.filter { !$0.isWhitespace && !$0.isNewline }.count
                let hasDigits = nativeText.contains(where: { $0.isNumber })

                if compactCount >= 24 && hasDigits {
                    pageTexts.append(nativeText)
                } else if let rendered = renderPdfPage(page, scale: 2.0) {
                    if let ocrText = try? performVisionOcr(cgImage: rendered, orientation: .up),
                       !ocrText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        pageTexts.append(ocrText)
                    } else if !nativeText.isEmpty {
                        pageTexts.append(nativeText)
                    }
                } else if !nativeText.isEmpty {
                    pageTexts.append(nativeText)
                }
            }

            let joined = pageTexts.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !joined.isEmpty else {
                throw VisionReceiptOcrError.noTextDetected
            }
            return joined
        }.value
    }

    // MARK: - Core Vision & CoreGraphics Helpers

    private static func performVisionOcr(
        cgImage: CGImage,
        orientation: CGImagePropertyOrientation
    ) throws -> String {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        request.recognitionLanguages = ["zh-Hans", "zh-Hant", "en-US"]

        let handler = VNImageRequestHandler(
            cgImage: cgImage,
            orientation: orientation,
            options: [:]
        )
        try handler.perform([request])

        guard let observations = request.results, !observations.isEmpty else {
            throw VisionReceiptOcrError.noTextDetected
        }

        // Vision coordinates have origin at bottom-left: sort top-to-bottom, grouping horizontal rows
        // so receipt items and bank PDF statement columns remain on the same line.
        struct TextBox {
            let text: String
            let rect: CGRect
        }

        let boxes: [TextBox] = observations.compactMap { obs in
            guard let candidate = obs.topCandidates(1).first else { return nil }
            let trimmed = candidate.string.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { return nil }
            return TextBox(text: trimmed, rect: obs.boundingBox)
        }
        guard !boxes.isEmpty else {
            throw VisionReceiptOcrError.noTextDetected
        }

        let sortedTopDown = boxes.sorted { lhs, rhs in
            if abs(lhs.rect.midY - rhs.rect.midY) > 0.008 {
                return lhs.rect.midY > rhs.rect.midY
            }
            return lhs.rect.minX < rhs.rect.minX
        }

        var rows: [[TextBox]] = []
        for box in sortedTopDown {
            if let lastRowIdx = rows.indices.last,
               let anchor = rows[lastRowIdx].first {
                let tolerance = max(anchor.rect.height, box.rect.height) * 0.55
                if abs(box.rect.midY - anchor.rect.midY) <= max(tolerance, 0.012) {
                    rows[lastRowIdx].append(box)
                    continue
                }
            }
            rows.append([box])
        }

        let lines = rows.map { row in
            row.sorted { $0.rect.minX < $1.rect.minX }
                .map(\.text)
                .joined(separator: " ")
        }
        return lines.joined(separator: "\n")
    }

    private static func exifOrientation(from source: CGImageSource) -> CGImagePropertyOrientation {
        guard let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let raw = props[kCGImagePropertyOrientation] as? UInt32,
              let orient = CGImagePropertyOrientation(rawValue: raw) else {
            return .up
        }
        return orient
    }

    private static func renderPdfPage(_ page: PDFPage, scale: CGFloat) -> CGImage? {
        let bounds = page.bounds(for: .mediaBox)
        guard bounds.width > 0, bounds.height > 0 else { return nil }

        let maxDimension: CGFloat = 2400
        let rawWidth = bounds.width * scale
        let rawHeight = bounds.height * scale
        let clampFactor = min(1.0, maxDimension / max(rawWidth, rawHeight))
        let effectiveScale = scale * clampFactor
        let pixelWidth = max(Int((bounds.width * effectiveScale).rounded()), 1)
        let pixelHeight = max(Int((bounds.height * effectiveScale).rounded()), 1)

        guard let colorSpace = CGColorSpace(name: CGColorSpace.sRGB),
              let ctx = CGContext(
                data: nil,
                width: pixelWidth,
                height: pixelHeight,
                bitsPerComponent: 8,
                bytesPerRow: 0,
                space: colorSpace,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              ) else {
            return nil
        }

        ctx.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
        ctx.fill(CGRect(x: 0, y: 0, width: pixelWidth, height: pixelHeight))
        ctx.scaleBy(x: effectiveScale, y: effectiveScale)
        ctx.translateBy(x: -bounds.origin.x, y: -bounds.origin.y)
        page.draw(with: .mediaBox, to: ctx)
        return ctx.makeImage()
    }
}
