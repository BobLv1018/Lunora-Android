package com.lladlam.melox.ui.settings

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** Observe writes from a settings screen, dialog or a different activity without polling. */
@Composable
internal fun <T> rememberSetting(key: String, read: (android.content.Context) -> T): T {
    val app = LocalContext.current.applicationContext
    val latest by rememberUpdatedState(read)
    var value by remember(app, key) { mutableStateOf(read(app)) }
    DisposableEffect(app, key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed == key) value = latest(app)
        }
        MeloXSettingsPreferences.registerChangeListener(app, listener)
        value = latest(app)
        onDispose { MeloXSettingsPreferences.unregisterChangeListener(app, listener) }
    }
    return value
}

@Composable
internal fun stringSetting(key: String, default: String = "") =
    rememberSetting(key) { MeloXSettingsPreferences.string(it, key, default) }

@Composable
internal fun booleanSetting(key: String, default: Boolean) =
    rememberSetting(key) { MeloXSettingsPreferences.boolean(it, key, default) }
