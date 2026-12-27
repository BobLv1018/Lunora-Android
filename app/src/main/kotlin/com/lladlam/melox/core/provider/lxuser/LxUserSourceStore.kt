package com.lladlam.melox.core.provider.lxuser

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Stores LX user-source metadata separately from the executable script body. */
object LxUserSourceStore {
    private const val PreferencesName = "melox_lx_user_sources"
    private const val KeyList = "list"
    private const val KeySelectedId = "selected_source_id"
    private const val MaxSources = 20
    internal const val MaxScriptBytes = 9_000_000L

    private val revision = MutableStateFlow(0L)
    val changes: StateFlow<Long> = revision

    fun list(context: Context): List<LxUserSourceRecord> {
        val raw = context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .getString(KeyList, null) ?: return emptyList()
        val json = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until json.length()) {
                val item = json.optJSONObject(index) ?: continue
                val id = item.optString("id")
                if (id.isBlank()) continue
                add(
                    LxUserSourceRecord(
                        id = id,
                        metadata = LxUserScriptMetadata(
                            name = item.optString("name").takeIf(String::isNotBlank),
                            version = item.optString("version").takeIf(String::isNotBlank),
                            author = item.optString("author").takeIf(String::isNotBlank),
                            description = item.optString("description").takeIf(String::isNotBlank),
                            homepage = item.optString("homepage").takeIf(String::isNotBlank),
                            expirationTime = item.optString("expirationTime").takeIf(String::isNotBlank),
                        ),
                    ),
                )
            }
        }
    }

    private const val KeyExclusive = "exclusive_search"

    fun catalog(context: Context, id: String): String? =
        context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE).getString("catalog_$id", null)

    fun setCatalog(context: Context, id: String, code: String) {
        context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE).edit()
            .putString("catalog_$id", code).apply()
        revision.value += 1L
    }

    fun exclusiveId(context: Context): String? =
        context.applicationContext.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .getString(KeyExclusive, null)?.takeIf { id -> list(context).any { it.id == id } }

    fun selectExclusive(context: Context, id: String?) {
        val prefs = context.applicationContext.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
        if (id == null && !prefs.contains(KeyExclusive)) return
        prefs.edit().putString(KeyExclusive, id).apply()
        if (id != null) setSelectedSourceId(context, id) else revision.value += 1L
    }

    fun selectedSourceId(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .getString(KeySelectedId, null)
            ?.takeIf(String::isNotBlank)

    fun activeRecord(context: Context): LxUserSourceRecord? {
        val records = list(context)
        if (records.isEmpty()) return null
        val selectedId = selectedSourceId(context)
        return records.firstOrNull { it.id == selectedId } ?: records.first()
    }

    fun orderedList(context: Context): List<LxUserSourceRecord> {
        val records = list(context)
        val selectedId = selectedSourceId(context) ?: return records
        val active = records.firstOrNull { it.id == selectedId } ?: return records
        return listOf(active) + records.filterNot { it.id == selectedId }
    }

    fun setSelectedSourceId(context: Context, id: String?) {
        val prefs = context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
        if (id.isNullOrBlank()) {
            prefs.edit().remove(KeySelectedId).apply()
        } else {
            prefs.edit().putString(KeySelectedId, id).apply()
        }
        revision.value += 1L
    }

    fun import(context: Context, script: String): LxUserSourceRecord {
        val normalizedScript = script.removePrefix("\uFEFF")
        require(normalizedScript.toByteArray(Charsets.UTF_8).size <= MaxScriptBytes) { "音乐源脚本过大（最大 9 MB）" }
        require(looksLikeLxMusicSource(normalizedScript)) { "不是有效的 LX Music 音乐源脚本" }
        val metadata = LxUserScriptMetadata.parse(normalizedScript)
        val id = "user_api_${System.currentTimeMillis()}_${(100..999).random()}"
        val record = LxUserSourceRecord(id, metadata)
        val app = context.applicationContext
        val dir = File(app.filesDir, "lx-user-sources").apply { mkdirs() }
        File(dir, "$id.js").writeText(normalizedScript, Charsets.UTF_8)
        LxUserRuntime.evict(id)
        val records = (list(app) + record).takeLast(MaxSources)
        saveList(app, records)
        app.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .edit().putString(KeySelectedId, record.id).apply()
        revision.value += 1L
        return record
    }

    fun script(context: Context, id: String): String? =
        File(File(context.applicationContext.filesDir, "lx-user-sources"), "$id.js")
            .takeIf(File::isFile)?.readText(Charsets.UTF_8)

    fun remove(context: Context, id: String) {
        val app = context.applicationContext
        File(File(app.filesDir, "lx-user-sources"), "$id.js").delete()
        LxUserRuntime.evict(id)
        val remaining = list(app).filterNot { it.id == id }
        if (exclusiveId(app) == id) selectExclusive(app, null)
        app.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE).edit().remove("catalog_$id").apply()
        saveList(app, remaining)
        if (selectedSourceId(app) == id) {
            val next = remaining.firstOrNull()?.id
            val editor = app.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE).edit()
            if (next == null) editor.remove(KeySelectedId) else editor.putString(KeySelectedId, next)
            editor.apply()
        }
        revision.value += 1L
    }

    private fun saveList(context: Context, records: List<LxUserSourceRecord>) {
        val json = JSONArray().apply {
            records.forEach { record ->
                put(JSONObject().apply {
                    put("id", record.id)
                    put("name", record.metadata.name.orEmpty())
                    put("version", record.metadata.version.orEmpty())
                    put("author", record.metadata.author.orEmpty())
                    put("description", record.metadata.description.orEmpty())
                    put("homepage", record.metadata.homepage.orEmpty())
                    put("expirationTime", record.metadata.expirationTime.orEmpty())
                })
            }
        }
        context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .edit().putString(KeyList, json.toString()).apply()
    }

    /** LX v5 sources are often obfuscated and encode public names as Unicode escapes. */
    internal fun looksLikeLxMusicSource(script: String): Boolean {
        val decoded = EscapedUnicode.replace(script) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
        val hasMetadata = decoded.contains("@name") && decoded.contains("@version")
        val hasRuntimeMarker = decoded.contains("globalThis") && (
            decoded.contains("lx") || decoded.contains("musicUrl") || decoded.contains("apiUrl")
        )
        return hasMetadata && hasRuntimeMarker
    }

    private val EscapedUnicode = Regex("\\\\u([0-9a-fA-F]{4})")
}

data class LxUserSourceRecord(
    val id: String,
    val metadata: LxUserScriptMetadata,
)
