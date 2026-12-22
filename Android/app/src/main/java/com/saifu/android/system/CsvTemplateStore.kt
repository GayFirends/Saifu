package com.saifu.android.system

import android.content.Context
import com.saifu.domain.model.CustomCsvMappingTemplate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Local persistent store for user-defined [CustomCsvMappingTemplate]s.
 */
class CsvTemplateStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _templates = MutableStateFlow(loadTemplates())
    val templates: StateFlow<List<CustomCsvMappingTemplate>> = _templates.asStateFlow()

    fun saveTemplate(template: CustomCsvMappingTemplate) {
        val current = _templates.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == template.id }
        if (existingIdx >= 0) {
            current[existingIdx] = template
        } else {
            current.add(0, template)
        }
        persist(current)
    }

    fun deleteTemplate(id: String) {
        val updated = _templates.value.filterNot { it.id == id }
        persist(updated)
    }

    private fun loadTemplates(): List<CustomCsvMappingTemplate> {
        val raw = prefs.getString(KEY_TEMPLATES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(CustomCsvMappingTemplate.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<CustomCsvMappingTemplate>) {
        val encoded = json.encodeToString(ListSerializer(CustomCsvMappingTemplate.serializer()), list)
        prefs.edit().putString(KEY_TEMPLATES, encoded).apply()
        _templates.value = list
    }

    companion object {
        private const val PREFS_NAME = "saifu_csv_templates"
        private const val KEY_TEMPLATES = "templates_json"
    }
}
