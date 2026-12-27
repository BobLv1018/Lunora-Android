package com.lladlam.melox.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.glass.MeloXGlassToggle
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXSettingsDropdown
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun RecordPreferences() {
    val context = LocalContext.current
    val style = recordStyle()
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = "播放器布局",
            selected = MeloXSettingsRuntime.playerShell,
            items = listOf(MeloXPlayerShell.AppleMusic to "沉浸式", MeloXPlayerShell.Classic to "经典"),
            onSelected = { MeloXSettingsPreferences.setString(context, "player_shell", it.name) },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = "唱片样式", selected = style,
            items = RecordStyle.entries.map { it to it.title },
            onSelected = { MeloXSettingsPreferences.setString(context, RECORD_STYLE, it.name) },
            grouped = true,
        )
        if (style != RecordStyle.Cover) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RecordArtwork(null, Modifier.size(70.dp), playing = false, preview = true, style = style)
                Text(if (MeloXSettingsRuntime.reduceMotion || !MeloXSettingsRuntime.artworkMotionEnabled)
                    "当前已减少动态效果或关闭封面动画，唱片保持静止。"
                    else "播放时渐渐转动，暂停后缓缓停下。进入歌词页会自动收起外圈。",
                    modifier = Modifier.weight(1f).padding(start = 16.dp), fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val spin = booleanSetting(RECORD_SPIN, true)
            SceneSwitch("播放时旋转", RECORD_SPIN, spin)
            if (spin) {
                PreferenceFloatSlider(context, "旋转周期", RECORD_PERIOD, 22f, 8f..48f, 19) {
                    "${it.roundToInt()} 秒 / 圈"
                }
            }
        }
    }
}

@Composable
internal fun ScenePreferences() {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val defaultDark = isMeloXDarkTheme()
    var scene by rememberSaveable { mutableStateOf(BackgroundScene.Home) }
    var dark by rememberSaveable { mutableStateOf(defaultDark) }
    // Bind a picker result to the slot that requested it, including across recreation.
    var pickingScene by rememberSaveable { mutableStateOf<BackgroundScene?>(null) }
    var pickingDark by rememberSaveable { mutableStateOf(false) }
    val slot = sceneSlot(scene, dark)
    val name = stringSetting(slot.key)
    var busy by remember { mutableStateOf(false) }
    fun save(slotAtSelection: SceneSlot, uri: Uri?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                SceneGallery.replace(app, slotAtSelection, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(app, "背景保存失败，请检查空间或选择 18 MB 以内的图片", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val destination = pickingScene?.let { SceneSlot(it, pickingDark) }
        pickingScene = null
        if (uri != null && destination != null) save(destination, uri)
    }
    Text("分场景背景", modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SettingsGlassGroup {
        MeloXSettingsDropdown(title = "页面", selected = scene, grouped = true,
            items = BackgroundScene.entries.map { it to it.label }, onSelected = { scene = it })
        MeloXSettingsDropdown(title = "外观", selected = dark, grouped = true,
            items = listOf(false to "浅色", true to "深色"), onSelected = { dark = it })
        key(slot) {
            if (name.isNotEmpty()) {
                val whiteInk = dark || (scene == BackgroundScene.Player && MeloXSettingsRuntime.playerShell != MeloXPlayerShell.Classic)
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(136.dp)
                    .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center) {
                    SceneWallpaper(slot, name, preview = true)
                    Text(if (scene == BackgroundScene.Home) "音乐，正合此刻" else "Lunora",
                        fontSize = 22.sp, color = if (whiteInk) Color.White else Color.Black,
                        fontWeight = FontWeight.SemiBold)
                }
            }
            MeloXIosListRow(
                title = when {
                    busy -> "正在处理图片…"
                    name.isEmpty() -> "选择背景图片"
                    else -> "更换图片"
                },
                onClick = {
                    if (!busy && pickingScene == null) {
                    pickingScene = slot.scene
                    pickingDark = slot.dark
                    try {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } catch (_: android.content.ActivityNotFoundException) {
                        pickingScene = null
                        Toast.makeText(app, "设备没有可用的图片选择器", Toast.LENGTH_SHORT).show()
                    }
                }
                },
            )
            if (name.isNotEmpty()) {
                PreferenceFloatSlider(context, "图片不透明度", slot.opacity, 1f, 0f..1f, 19) { percent(it) }
                PreferenceFloatSlider(context, "遮罩强度", slot.mask, slot.defaultMask, 0f..1f, 19) { percent(it) }
                val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
                PreferenceFloatSlider(context, "背景模糊", slot.blur, slot.defaultBlur,
                    if (low) 0f..10f else 0f..32f, if (low) 9 else 15) { "${it.roundToInt()} dp" }
                if (android.os.Build.VERSION.SDK_INT >= 33 && !low) {
                    SceneSwitch("玻璃折射", slot.glass, booleanSetting(slot.glass, false))
                } else {
                    val hint = if (android.os.Build.VERSION.SDK_INT < 33) "背景实时折射需要 Android 13 或更高版本。"
                        else "当前性能档将背景模糊限制在 10 dp，暂停全屏折射。"
                    Text(hint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
                MeloXIosListRow(title = "恢复此场景默认背景", onClick = { save(slot, null) })
            }
        }
    }
    Text("每个页面的深浅色图片单独保存。未设置时沿用首页色彩或下方的播放器背景。", fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SceneSwitch(title: String, key: String, checked: Boolean) {
    val context = LocalContext.current
    MeloXIosListRow(
        title = title,
        trailing = {
            MeloXGlassToggle(checked = checked, onCheckedChange = {
                MeloXSettingsPreferences.setBoolean(context, key, it)
            })
        },
        showTopSeparator = true,
    )
}

private fun percent(value: Float) = "${(value * 100).roundToInt()}%"
