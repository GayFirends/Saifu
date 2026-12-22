import Foundation
import SaifuCore

/// Local UserDefaults store for user-defined CSV column mapping templates.
enum CsvTemplateStore {
    private static let storageKey = "saifu_custom_csv_mapping_templates_v1"

    static func load() -> [CustomCsvMappingTemplate] {
        guard let data = UserDefaults.standard.data(forKey: storageKey),
              let decoded = try? JSONDecoder().decode([CustomCsvMappingTemplate].self, from: data) else {
            return []
        }
        return decoded
    }

    static func saveAll(_ templates: [CustomCsvMappingTemplate]) {
        if let data = try? JSONEncoder().encode(templates) {
            UserDefaults.standard.set(data, forKey: storageKey)
        }
    }

    @discardableResult
    static func upsert(_ template: CustomCsvMappingTemplate) -> [CustomCsvMappingTemplate] {
        var list = load()
        if let idx = list.firstIndex(where: { $0.id == template.id }) {
            list[idx] = template
        } else {
            list.insert(template, at: 0)
        }
        saveAll(list)
        return list
    }

    @discardableResult
    static func delete(id: String) -> [CustomCsvMappingTemplate] {
        var list = load()
        list.removeAll { $0.id == id }
        saveAll(list)
        return list
    }
}
