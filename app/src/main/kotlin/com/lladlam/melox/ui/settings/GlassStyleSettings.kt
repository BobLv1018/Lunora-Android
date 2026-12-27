package com.lladlam.melox.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.theme.meloXAccent
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun GlassStyleSettings() {
    val activeDark = com.lladlam.melox.ui.theme.isMeloXDarkTheme()
    var dark by rememberSaveable(activeDark) { mutableStateOf(activeDark) }
    MeloXSettingsDropdown(
        title = "调节玻璃效果", selected = dark,
        items = listOf(false to "浅色模式", true to "深色模式"),
        onSelected = { dark = it }, grouped = true,
    )
    key(dark) { ProfileEditor(GlassAppearance.bank(dark), dark != activeDark) }
}

@Composable
private fun ProfileEditor(bank: GlassBank, previewOnly: Boolean) {
    val context = LocalContext.current
    if (previewOnly) Text("当前仅预览，切换到对应主题后自动应用", fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    val profile = bank.current
    val style = profile.style
    val accent = meloXAccent()
    val secondary = MaterialTheme.colorScheme.onSurface.copy(alpha = .64f)
    var expanded by rememberSaveable { mutableStateOf(false) }
    var preview by remember(profile, expanded) { mutableStateOf<GlassProfile?>(null) }
    val shown = preview ?: profile
    MeloXSettingsDropdown(
        title = "玻璃样式",
        selected = style,
        items = listOf(GlassStyle.Liquid to "液态玻璃", GlassStyle.Soft to "柔光玻璃"),
        onSelected = {
            preview = null
            bank.select(context, it)
        },
        grouped = true,
    )
    if (profile.soft) GlassPreview(shown)
    val status = when {
        MeloXSettingsRuntime.frostedGlassEnabled || LanyinMotionGlobal.tier.frostedFallback ->
            "省电或磨砂模式下暂停折射，已保留调节值"
        !profile.soft -> null
        systemGlassEnabled() -> "HyperOS 系统柔光玻璃"
        else -> "柔光玻璃 · 应用内渲染"
    }
    if (status != null) Text(status, color = secondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    if (!profile.soft) {
        LiquidStudio(profile, bank)
        return
    }
    key(style) {
        for (dial in GlassDial.entries) {
            if (dial.liquidOnly) continue
            if (!expanded && dial.ordinal >= GlassDial.SmallBlur.ordinal) break
            val value = shown[dial]
            val label = if (dial.step < 1f) String.format(Locale.ROOT, "%.2f", value) else value.roundToInt().toString()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(dial.title, fontSize = 14.sp)
                Text(label + dial.unit, color = secondary, fontSize = 14.sp)
            }
            MeloXLiquidSlider(
                value = profile[dial],
                valueRange = dial.min..dial.max,
                stepSize = dial.step,
                visibilityThreshold = .001f,
                contentDescription = dial.title,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                onTransientValueChange = { preview = profile.with(dial, it) },
                onValueChange = { bank.update(context, dial, it) },
                onValueChangeFinished = { preview = null },
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            if (expanded) "收起高级调节" else "高级调节",
            modifier = Modifier.clickable { expanded = !expanded }.padding(16.dp), color = accent, fontSize = 14.sp,
        )
        Text(
            "恢复默认值",
            modifier = Modifier.clickable {
                preview = null
                bank.reset(context)
            }.padding(16.dp), color = accent, fontSize = 14.sp,
        )
    }
}

@Composable
private fun GlassPreview(profile: GlassProfile) {
    val backdrop = rememberLayerBackdrop()
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            .height(104.dp).clip(RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize().layerBackdrop(backdrop)) {
            drawRect(Brush.linearGradient(listOf(Color(0xFF333571), Color(0xFFB48BE0), Color(0xFFFFA273))))
            drawCircle(Color(0xFF63DFEE), size.height * .62f, Offset(size.width * .16f, size.height))
            drawCircle(Color(0xFFFC4772), size.height * .76f, Offset(size.width * .78f, 0f))
            drawCircle(Color(0xFFFFDF95), size.height * .31f, Offset(size.width * .69f, size.height))
        }
        CompositionLocalProvider(LocalGlassPreview provides profile, LocalMeloXBackdrop provides backdrop) {
            Box(
                Modifier.fillMaxWidth(.76f).height(54.dp)
                    .meloXLiquidBottomBar(RoundedCornerShape(50), bottomLiquidGlassTint(), bottomGlassSurfaceColor(), systemCarrier = true),
                contentAlignment = Alignment.Center,
            ) {
                HyperOsGlassLayer()
                Text("Lunora  ♪", fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
