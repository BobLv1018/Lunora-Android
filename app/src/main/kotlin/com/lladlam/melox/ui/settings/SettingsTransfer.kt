package com.lladlam.melox.ui.settings

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.lladlam.melox.BuildConfig
import com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy
import com.lladlam.melox.core.audio.MusicQualityPreferences
import com.lladlam.melox.core.audio.MusicQualityRuntime
import com.lladlam.melox.playback.MeloXPlaybackModePreferences
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only change keys in the confirmed preview. commit() can fail after updating memory,
 * so include the failing store itself when restoring previous values. */
internal fun applySettingsChanges(
    changes: Map<ConfigGroup, Map<String, Any>>,
    read: (ConfigGroup) -> Map<String, *>,
    commit: (ConfigGroup, Map<String, Any?>) -> Boolean,
) {
    val undo = mutableListOf<Pair<ConfigGroup, Map<String, Any?>>>()
    try {
        for ((group, values) in changes) {
            if (values.isEmpty()) continue
            val previous = read(group)
            val delta = values.filter { (key, value) -> previous[key] != value }
            if (delta.isEmpty()) continue
            undo += group to delta.keys.associateWith { previous[it] }
            if (!commit(group, delta)) throw IOException("Cannot save preferences")
        }
    } catch (failure: Exception) {
        for ((group, values) in undo.asReversed()) {
            runCatching { check(commit(group, values)) }.onFailure { failure.addSuppressed(it) }
        }
        throw failure
    }
}

internal object SettingsTransfer {
    private val lock = Mutex()

    private fun Context.store(group: ConfigGroup) = when (group) {
        ConfigGroup.Preferences -> MeloXSettingsPreferences.prefs(this)
        ConfigGroup.Modes -> MeloXPlaybackModePreferences.preferences(this)
        ConfigGroup.Quality -> MusicQualityPreferences.preferences(this)
        ConfigGroup.Network -> MeloXNetworkQualityPolicy.preferences(this)
    }

    suspend fun export(app: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val document = lock.withLock {
            SettingsDocument.export(BuildConfig.APPLICATION_ID, BuildConfig.VERSION_NAME) { app.store(it).all }
        }
        val contents = document.bytes()
        val stream = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        stream.use { it.write(contents) }
        document.count
    }

    suspend fun preview(app: Context, uri: Uri): SettingsDocument = withContext(Dispatchers.IO) {
        val stream = app.contentResolver.openInputStream(uri) ?: throw IOException()
        stream.use { SettingsDocument.read(it) }
    }

    suspend fun restore(app: Context, document: SettingsDocument) = lock.withLock {
        // After confirmation the entire write and runtime refresh must survive a UI reconfiguration.
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                val changes = document.groups.toMutableMap()
                val ui = changes.getValue(ConfigGroup.Preferences)
                if (MeloXSettingsPreferences.KEY_PLAYER_TRANSITION_DURATION_MS in ui) {
                    changes[ConfigGroup.Preferences] =
                        ui + (MeloXSettingsPreferences.KEY_PLAYER_TRANSITION_DURATION_MIGRATED_V3 to true)
                }
                applySettingsChanges(changes, { app.store(it).all }) { group, values ->
                    app.store(group).write(values)
                }
            }
            withContext(Dispatchers.Main.immediate) {
                MeloXPlaybackModePreferences.initialize(app)
                MusicQualityRuntime.selected = MusicQualityPreferences.read(app)
                MeloXSettingsRuntime.initialize(app, force = true)
            }
        }
    }

    private fun SharedPreferences.write(values: Map<String, Any?>): Boolean {
        val target = edit()
        for ((key, value) in values) {
            when (value) {
                null -> target.remove(key)
                is Boolean -> target.putBoolean(key, value)
                is String -> target.putString(key, value)
                is Float -> target.putFloat(key, value)
                is Int -> target.putInt(key, value)
                is Long -> target.putLong(key, value)
                else -> error("Unsupported preference type")
            }
        }
        return target.commit()
    }
}
