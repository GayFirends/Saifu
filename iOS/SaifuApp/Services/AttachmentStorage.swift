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
    private static var attachmentsDirectory: URL? {
        guard let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return nil
        }
        let dir = docs.appendingPathComponent("attachments", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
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
        if trimmed.hasPrefix("/") {
            let direct = URL(fileURLWithPath: trimmed)
            if FileManager.default.fileExists(atPath: direct.path) {
                return direct
            }
        }
        let portableName = SnapshotMerger.normalizePortableAttachmentName(trimmed)
        return attachmentsDirectory?.appendingPathComponent(portableName)
    }

    static func hasLocalAttachment(hash: String) -> Bool {
        let lower = hash.lowercased()
        guard let url = attachmentsDirectory?.appendingPathComponent("\(lower).jpg") else { return false }
        return FileManager.default.fileExists(atPath: url.path)
    }

    static func readAttachmentData(hash: String) -> Data? {
        let lower = hash.lowercased()
        guard let url = attachmentsDirectory?.appendingPathComponent("\(lower).jpg") else { return nil }
        return try? Data(contentsOf: url)
    }

    @discardableResult
    static func saveDownloadedAttachment(hash: String, data: Data) -> Bool {
        let lower = hash.lowercased()
        guard let dir = attachmentsDirectory else { return false }
        let dest = dir.appendingPathComponent("\(lower).jpg")
        do {
            try data.write(to: dest, options: .atomic)
            return true
        } catch {
            return false
        }
    }

    /// Normalizes all transaction attachmentPaths to portable `<sha256>.jpg` names
    /// (migrating legacy UUID files on disk if present) and builds the Schema v4 attachment manifest.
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
        for existing in snapshot.attachments {
            let lower = existing.sha256.lowercased()
            if manifestByHash[lower] == nil {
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
        guard let nsImage = NSImage(data: data),
              let tiff = nsImage.tiffRepresentation,
              let bitmap = NSBitmapImageRep(data: tiff) else { return nil }
        return bitmap.representation(using: .jpeg, properties: [.compressionFactor: 0.78])
        #else
        return data
        #endif
    }
}
