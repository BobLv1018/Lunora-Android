package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlin.math.roundToInt

internal fun nextLyricSize(scale: Float) = when {
    scale < 1f -> 1f
    scale < 1.12f -> 1.12f
    scale < 1.25f -> 1.25f
    else -> .85f
}

@Composable
internal fun QQQuickLyrics(modifier: Modifier, interact: () -> Unit) {
    val context = LocalContext.current
    val settings = MeloXSettingsRuntime
    @Composable fun option(label: String, enabled: Boolean, action: () -> Unit) {
        Text(label, fontSize = 12.sp, maxLines = 1, color = Color.White.copy(alpha = if (enabled) 1f else .72f),
            modifier = Modifier.clip(CircleShape)
                .background(Color.White.copy(alpha = if (enabled) .18f else 0f))
                .semantics { selected = enabled }
                .clickable { interact(); action() }.padding(horizontal = 12.dp, vertical = 7.dp))
    }
    Row(modifier.padding(start = 12.dp).clip(CircleShape).background(Color.Black.copy(alpha = .32f)).padding(2.dp)) {
        option("逐字", settings.lyricWordByWordEnabled) {
            MeloXSettingsPreferences.setBoolean(context, "lyrics_word_by_word", !settings.lyricWordByWordEnabled)
        }
        option("翻译", settings.showLyricTranslation) {
            MeloXSettingsPreferences.setBoolean(context, "lyrics_translation", !settings.showLyricTranslation)
        }
        option("字号 ${(settings.lyricFontScale * 100).roundToInt()}%", false) {
            MeloXSettingsPreferences.setFloat(context, "lyrics_font_scale", nextLyricSize(settings.lyricFontScale))
        }
    }
}
