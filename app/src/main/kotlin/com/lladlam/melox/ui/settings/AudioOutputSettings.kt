package com.lladlam.melox.ui.settings

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.playback.OutputMode
import com.lladlam.melox.playback.OutputStatus
import com.lladlam.melox.ui.glass.meloXContentSurface
import com.lladlam.melox.ui.theme.meloXAccent

@Composable
internal fun AudioOutputSettings() {
    val context = LocalContext.current
    var selection by remember {
        mutableStateOf(OutputMode.parse(MeloXSettingsPreferences.string(context, OutputMode.KEY, OutputMode.Track.name)))
    }
    val actual by OutputStatus.message.collectAsState()
    val accent = meloXAccent()
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(16.dp)
    Text("音频输出", fontSize = 14.sp, color = ink.copy(alpha = .65f), modifier = Modifier.padding(8.dp))
    Column(
        Modifier.fillMaxWidth().meloXContentSurface(RoundedCornerShape(24.dp))
            .selectableGroup().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (mode in OutputMode.entries) {
            val checked = selection == mode
            val supported = mode == OutputMode.Track || mode == OutputMode.OpenSL || Build.VERSION.SDK_INT >= 27
            Column(
                Modifier.fillMaxWidth().clip(shape)
                    .border(if (checked) 1.5.dp else 1.dp, if (checked) accent else ink.copy(alpha = .14f), shape)
                    .selectable(selected = checked, enabled = supported, role = Role.RadioButton) {
                        if (selection != mode) {
                            selection = mode
                            OutputStatus.message.value = ""
                            MeloXSettingsPreferences.setString(context, OutputMode.KEY, mode.name)
                        }
                    }.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    mode.title, color = if (checked) accent else ink.copy(alpha = if (supported) .94f else .40f),
                    fontSize = 17.sp, fontWeight = FontWeight.Medium,
                )
                Text(
                    if (supported) mode.description else "需要 Android 8.1 或更高版本",
                    fontSize = 13.sp, lineHeight = 19.sp, color = ink.copy(alpha = .65f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Text(
            if (actual.isBlank()) "切换时会短暂停顿，保留当前歌曲和进度。"
            else "当前输出  $actual",
            fontSize = 13.sp, color = ink.copy(alpha = .68f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
