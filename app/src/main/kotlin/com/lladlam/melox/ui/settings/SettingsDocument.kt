package com.lladlam.melox.ui.settings

import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.json.JSONObject
import org.json.JSONTokener

/** A validated snapshot is also the preview. The URI is never read again after confirmation. */
internal class SettingsDocument private constructor(
    val source: String,
    val version: String,
    val groups: Map<ConfigGroup, Map<String, Any>>,
) {
    val count = groups.values.sumOf { it.size }

    fun bytes(): ByteArray {
        val json = JSONObject()
            .put("format", FORMAT).put("schema", SCHEMA)
            .put("package", source).put("version", version).put("count", count)
        groups.forEach { (store, entries) -> json.put(store.id, JSONObject(entries)) }
        return json.toString(2).toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_BYTES) }
    }

    companion object {
        const val MAX_BYTES = 128 * 1024
        private const val FORMAT = "Lunora.Settings"
        private const val SCHEMA = 1
        private val packages = setOf("com.luna.music", "com.kugou.android")
        private val versionPattern = Regex("[a-zA-Z0-9._+-]{1,48}")

        fun export(source: String, version: String, read: (ConfigGroup) -> Map<String, *>): SettingsDocument {
            require(source in packages && version.matches(versionPattern))
            val groups = ConfigGroup.entries.associateWith { store ->
                val values = mutableMapOf<String, Any>()
                for ((key, raw) in read(store)) {
                    val safe = PortableSettings.value(store, key, raw) ?: continue
                    // Local image files are deliberately not part of this configuration.
                    if (key == "player_background_mode" && safe == "CustomImage") continue
                    values[key] = safe
                }
                // These defaults may never have been written on a fresh installation.
                if (store == ConfigGroup.Preferences) {
                    values.putIfAbsent("page_appearance", MeloXPageAppearance.MeloX.name)
                    values.putIfAbsent("theme_mode", MeloXThemeMode.System.name)
                    values.putIfAbsent("bottom_tab_style", BottomTabStyle.Capsule.name)
                }
                values.toSortedMap()
            }
            return SettingsDocument(source, version, groups)
        }

        fun read(input: InputStream): SettingsDocument {
            val output = ByteArrayOutputStream()
            val block = ByteArray(4096)
            while (true) {
                val length = input.read(block)
                if (length < 0) break
                require(length > 0 && output.size() + length <= MAX_BYTES)
                output.write(block, 0, length)
            }
            val text = output.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
            // Only a root object and four flat groups are expected. Bound parser recursion
            // even on versions of Android where JSONTokener has no nesting limit.
            require(text.count { it == '{' || it == '[' } <= 32)
            val parser = JSONTokener(text)
            val json = parser.nextValue() as? JSONObject ?: throw IllegalArgumentException()
            require(parser.nextClean() == '\u0000' && '\u0000' !in text)
            require(json.opt("format") == FORMAT && json.opt("schema") == SCHEMA)
            val source = requireNotNull(json.opt("package") as? String)
            val version = requireNotNull(json.opt("version") as? String)
            require(source in packages && version.matches(versionPattern))
            val groups = ConfigGroup.entries.associateWith { store ->
                val obj = requireNotNull(json.optJSONObject(store.id))
                obj.keys().asSequence().associateWith { key ->
                    requireNotNull(PortableSettings.value(store, key, obj.opt(key)))
                }
            }
            val result = SettingsDocument(source, version, groups)
            require(result.count > 0 && json.opt("count") == result.count)
            require("page_appearance" in groups.getValue(ConfigGroup.Preferences))
            return result
        }
    }
}
