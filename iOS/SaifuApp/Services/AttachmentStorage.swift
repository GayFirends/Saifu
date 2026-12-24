import Foundation
import SwiftUI
import CryptoKit
import SaifuCore

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

/// Content-addressed receipt image attachment storage under Documents/attachments/.
/// Stores portable filenames `<sha256>.jpg` 1:1 compatible with Android's AttachmentStorage.
enum AttachmentStorage {
    private static var documentsDirectory: URL? {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
    }

    private static var attachmentsDirectory: URL? {
        guard let docs = documentsDirectory else {
            return nil
        }
        let dir = docs.appendingPathComponent("attachments", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func validatedSha256(_ raw: String) -> String? {
        let lower = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard lower.count == 64 else { return nil }
        for ch in lower.unicodeScalars {
            let v = ch.value
            let isHex = (v >= 48 && v <= 57) || (v >= 97 && v <= 102)
            if !isHex { return nil }
        }
        return lower
    }

    static func saveImageData(_ rawData: Data) -> String? {
        guard let dir = attachmentsDirectory else { return nil }
        let compressed = compressJpeg(rawData) ?? rawData
        let hash = sha256Hex(compressed)
        let filename = "\(hash).jpg"
        let dest = dir.appendingPathComponent(filename)
        if FileManager.default.fileExists(atPath: dest.path) {
            return filename
        }
        do {
            try compressed.write(to: dest, options: .atomic)
            return filename
        } catch {
            return nil
        }
    }

    static func resolveURL(for storedPath: String) -> URL? {
        let trimmed = storedPath.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        // Allow legacy absolute paths ONLY if they resolve inside our own Documents directory
        if trimmed.hasPrefix("/"), let docs = documentsDirectory {
            let canonicalDocs = docs.standardizedFileURL.resolvingSymlinksInPath().path
            let direct = URL(fileURLWithPath: trimmed).standardizedFileURL.resolvingSymlinksInPath()
            if direct.path.hasPrefix(canonicalDocs + "/") && FileManager.default.fileExists(atPath: direct.path) {
                return direct
            }
        }

        let portableName = SnapshotMerger.normalizePortableAttachmentName(trimmed)
        let safeFileName = (portableName as NSString).lastPathComponent
        guard !safeFileName.isEmpty,
              safeFileName != ".",
              safeFileName != "..",
              !safeFileName.contains("/"),
              !safeFileName.contains("\\"),
              let dir = attachmentsDirectory else {
            return nil
        }
        let candidate = dir.appendingPathComponent(safeFileName, isDirectory: false).standardizedFileURL
        let canonicalDir = dir.standardizedFileURL.path
        guard candidate.path.hasPrefix(canonicalDir + "/") else {
            return nil
        }
        return candidate
    }

    static func hasLocalAttachment(hash: String) -> Bool {
        guard let validHash = validatedSha256(hash),
              let url = attachmentsDirectory?.appendingPathComponent("\(validHash).jpg", isDirectory: false) else {
            return false
        }
        return FileManager.default.fileExists(atPath: url.path)
    }

    static func readAttachmentData(hash: String) -> Data? {
        guard let validHash = validatedSha256(hash),
              let url = attachmentsDirectory?.appendingPathComponent("\(validHash).jpg", isDirectory: false) else {
            return nil
        }
        return try? Data(contentsOf: url)
    }

    @discardableResult
    static func saveDownloadedAttachment(hash: String, data: Data) -> Bool {
        guard let validHash = validatedSha256(hash),
              let dir = attachmentsDirectory,
              !data.isEmpty else {
            return false
        }
        // Verify downloaded attachment bytes match expected SHA-256 content hash before writing
        let actualHash = sha256Hex(data)
        guard actualHash == validHash else {
            return false
        }
        let dest = dir.appendingPathComponent("\(validHash).jpg", isDirectory: false)
        do {
            try data.write(to: dest, options: .atomic)
            return true
        } catch {
            return false
        }
    }

    /// Normalizes all transaction attachmentPaths to portable `<sha256>.jpg` names
    /// (migrating legacy UUID files on disk if present) and builds the Schema v5 attachment manifest.
    static func prepareSnapshotWithAttachments(_ snapshot: BackupSnapshot) -> BackupSnapshot {
        guard let dir = attachmentsDirectory else { return snapshot }
        var manifestByHash: [String: AttachmentManifestItem] = [:]

        let normalizedTxs: [SaifuCore.Transaction] = snapshot.transactions.map { tx in
            guard !tx.attachmentPaths.isEmpty else { return tx }
            var copy = tx
            var newPaths: [String] = []
            for rawPath in tx.attachmentPaths {
                guard let url = resolveURL(for: rawPath),
                      let data = try? Data(contentsOf: url) else {
                    // Keep normalized reference even if file is awaiting download from cloud
                    newPaths.append(SnapshotMerger.normalizePortableAttachmentName(rawPath))
                    continue
                }
                let hash = SnapshotMerger.extractAttachmentHash(rawPath) ?? sha256Hex(data)
                let portableName = "\(hash).jpg"
                let canonicalURL = dir.appendingPathComponent(portableName)
                if !FileManager.default.fileExists(atPath: canonicalURL.path) {
                    try? data.write(to: canonicalURL, options: .atomic)
                }
                newPaths.append(portableName)

                let mtime = (try? FileManager.default.attributesOfItem(atPath: canonicalURL.path)[.modificationDate] as? Date)
                    .map { Int64($0.timeIntervalSince1970 * 1000) } ?? tx.updatedAtEpochMs
                manifestByHash[hash] = AttachmentManifestItem(
                    sha256: hash,
                    fileName: portableName,
                    sizeBytes: Int64(data.count),
                    updatedAtEpochMs: mtime
                )
            }
            copy.attachmentPaths = Array(NSOrderedSet(array: newPaths).compactMap { $0 as? String })
            return copy
        }

        // Preserve any already-known remote manifest items whose hashes are still referenced
        let referencedHashes = Set(
            normalizedTxs.flatMap(\.attachmentPaths).compactMap { SnapshotMerger.extractAttachmentHash($0) }
        )
        for existing in snapshot.attachments {
            let lower = existing.sha256.lowercased()
            if referencedHashes.contains(lower), manifestByHash[lower] == nil {
                manifestByHash[lower] = existing
            }
        }

        var copy = snapshot
        copy.schemaVersion = BackupSnapshot.currentSchemaVersion
        copy.transactions = normalizedTxs
        copy.attachments = manifestByHash.values.sorted { $0.sha256 < $1.sha256 }
        return copy
    }

    static func loadSwiftUIImage(for storedPath: String) -> Image? {
        guard let url = resolveURL(for: storedPath),
              let data = try? Data(contentsOf: url) else {
            return nil
        }
        #if canImport(UIKit)
        guard let uiImage = UIImage(data: data) else { return nil }
        return Image(uiImage: uiImage)
        #elseif canImport(AppKit)
        guard let nsImage = NSImage(data: data) else { return nil }
        return Image(nsImage: nsImage)
        #else
        return nil
        #endif
    }

    static func sha256Hex(_ data: Data) -> String {
        let digest = SHA256.hash(data: data)
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    private static func compressJpeg(_ data: Data) -> Data? {
        #if canImport(UIKit)
        guard let img = UIImage(data: data) else { return nil }
        let maxSide: CGFloat = 1440
        let scale = min(1.0, maxSide / max(img.size.width, img.size.height))
        if scale < 1.0 {
            let newSize = CGSize(width: img.size.width * scale, height: img.size.height * scale)
            let renderer = UIGraphicsImageRenderer(size: newSize)
            let resized = renderer.image { _ in
                img.draw(in: CGRect(origin: .zero, size: newSize))
            }
            return resized.jpegData(compressionQuality: 0.78)
        }
        return img.jpegData(compressionQuality: 0.78)
        #elseif canImport(AppKit)
        guard let nsImage = NSImage(data: data) else { return nil }
        let maxSide: CGFloat = 1440
        let origSize = nsImage.size
        guard origSize.width > 0 && origSize.height > 0 else { return nil }
        let scale = min(1.0, maxSide / max(origSize.width, origSize.height))
        let targetW = max(1, Int((origSize.width * scale).rounded()))
        let targetH = max(1, Int((origSize.height * scale).rounded()))
        guard let bitmap = NSBitmapImageRep(
            bitmapDataPlanes: nil,
            pixelsWide: targetW,
            pixelsHigh: targetH,
            bitsPerSample: 8,
            samplesPerPixel: 4,
            hasAlpha: true,
            isPlanar: false,
            colorSpaceName: .deviceRGB,
            bytesPerRow: 0,
            bitsPerPixel: 0
        ) else {
            return nil
        }
        bitmap.size = NSSize(width: targetW, height: targetH)
        NSGraphicsContext.saveGraphicsState()
        if let ctx = NSGraphicsContext(bitmapImageRep: bitmap) {
            NSGraphicsContext.current = ctx
            ctx.imageInterpolation = .high
            nsImage.draw(
                in: NSRect(x: 0, y: 0, width: targetW, height: targetH),
                from: .zero,
                operation: .copy,
                fraction: 1.0
            )
        }
        NSGraphicsContext.restoreGraphicsState()
        return bitmap.representation(using: .jpeg, properties: [.compressionFactor: 0.78])
        #else
        return data
        #endif
    }
}
