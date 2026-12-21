import Foundation
import SwiftUI

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

/// Local receipt image attachment storage under Documents/attachments/.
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
        let filename = "\(UUID().uuidString.lowercased()).jpg"
        let dest = dir.appendingPathComponent(filename)
        do {
            try compressed.write(to: dest, options: .atomic)
            return filename
        } catch {
            return nil
        }
    }

    static func resolveURL(for storedPath: String) -> URL? {
        if storedPath.hasPrefix("/") {
            return URL(fileURLWithPath: storedPath)
        }
        return attachmentsDirectory?.appendingPathComponent(storedPath)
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
