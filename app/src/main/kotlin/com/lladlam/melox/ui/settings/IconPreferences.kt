package com.lladlam.melox.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.MainActivity
import com.lladlam.melox.R
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.theme.*
import kotlinx.coroutines.*

@Composable
internal fun IconPreferences() {
    val context = LocalContext.current
    val current = brandIcon()
    val ink = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var requesting by remember { mutableStateOf(false) }
    Text("应用图标", modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        fontSize = 13.sp, color = ink.onSurfaceVariant)
    SettingsGlassGroup {
        Row(Modifier.fillMaxWidth().padding(8.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BrandIcon.entries.forEach { mode ->
                val selected = current == mode
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                        .background(if (selected) ink.primary.copy(alpha = .12f) else androidx.compose.ui.graphics.Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) {
                            if (!selected) MeloXSettingsPreferences.setString(context, ICON_PRESET, mode.name)
                        }.padding(bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MeloXBrandLogo(minOf(maxWidth, 78.dp), preset = mode)
                    }
                    Text(mode.title, color = if (selected) ink.primary else ink.onSurface, fontSize = 14.sp)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 26) {
            MeloXIosListRow(title = if (requesting) "正在准备图标…" else "添加原色图标到桌面", onClick = {
                if (!requesting) {
                    requesting = true
                    scope.launch {
                        try {
                            val accepted = withContext(Dispatchers.IO) { requestIcon(context, current) }
                            if (!accepted) Toast.makeText(context, "当前桌面不支持固定快捷方式", Toast.LENGTH_LONG).show()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: RuntimeException) {
                            Toast.makeText(context, "桌面拒绝了添加请求，请检查桌面快捷方式权限", Toast.LENGTH_LONG).show()
                        } finally {
                            requesting = false
                        }
                    }
                }
            })
        }
    }
    Text("选择应用内标志形状。桌面图标随系统裁切，电视可使用横幅。" +
        if (Build.VERSION.SDK_INT >= 26) "可单独添加原色快捷方式，桌面仍可能加上角标或应用图标包。" else "",
        fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        color = ink.onSurfaceVariant)
}

@RequiresApi(26)
private fun requestIcon(context: Context, preset: BrandIcon): Boolean {
    val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
    if (!manager.isRequestPinShortcutSupported) return false
    val size = minOf(manager.iconMaxWidth, manager.iconMaxHeight).coerceIn(48, 384)
    val presetIcon = if (preset == BrandIcon.System) Icon.createWithResource(context, R.mipmap.ic_launcher)
        else Icon.createWithBitmap(originalIcon(context, preset, size))
    val target = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_LAUNCHER)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
    }
    val shortcut = ShortcutInfo.Builder(context, "lunora.original.${preset.name}")
        .setShortLabel(context.getString(R.string.app_name))
        .setIcon(presetIcon)
        .setIntent(target)
        .build()
    return manager.requestPinShortcut(shortcut, null)
}

internal fun originalIcon(context: Context, preset: BrandIcon, edge: Int): Bitmap {
    val source = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    val art = requireNotNull(context.getDrawable(R.drawable.ic_launcher_foreground)).mutate()
    val inset = edge / 4
    art.setBounds(-inset, -inset, edge + inset, edge + inset)
    art.draw(Canvas(source))
    if (preset == BrandIcon.Square) return source
    val result = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    val radius = edge * if (preset == BrandIcon.Circle) .5f else .2f
    Canvas(result).drawRoundRect(0f, 0f, edge.toFloat(), edge.toFloat(), radius, radius, paint)
    source.recycle()
    return result
}
